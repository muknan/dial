package app.dial.tv.core

import java.time.Instant
import java.time.ZoneId
import java.util.Optional
import java.util.stream.Collectors
import kotlin.math.abs

/** One row as the provider sends it. */
data class RawChannel(val streamId: Int, val name: String, val categoryId: String, val num: Int, val logo: String, val epgId: String, val archiveDays: Int)

/** One of the streams behind a channel. [measured] is the real picture height once it has played. */
data class Source(
    val streamId: Int, val rawName: String, val quality: Quality, val epgId: String = "", val archiveDays: Int = 0,
    val measured: Int = 0, val failedAt: Long = 0,
) {
    val height: Int get() = if (measured > 0) measured else quality.height
}

data class Channel(
    val key: String, val name: String, val place: String, val topic: Topic, val logo: String, val epgId: String,
    val sources: List<Source>, val number: Int = 0, val slot: String = "", val inRegion: Boolean = false, val starts: Long = 0,
) {
    val isEvent: Boolean get() = topic == Topic.EVENTS
    /** An event that began so long ago that it must be finished. */
    fun over(now: Long) = starts > 0 && now > starts + Events.LASTS
    fun liveAt(now: Long) = starts > 0 && now >= starts - 10 * 60_000L && !over(now)
    val archiveDays: Int get() = sources.maxOf { it.archiveDays }
}

object Picker {
    private const val FORGIVE_AFTER = 6 * 3600_000L

    fun score(s: Source, maxHeight: Int, now: Long): Int {
        val h = if (s.height == 0) 600 else s.height
        var score = if (maxHeight in 1 until h) 400 - h / 100 else h
        if (s.quality.fps >= 50) score += 60
        if (s.quality.raw) score += 10
        if (s.quality.hevc) score -= 5
        if (s.quality.backup) score -= 40
        if (now - s.failedAt < FORGIVE_AFTER) score -= 10_000
        return score
    }

    /** Best first: what to play, then what to fall back to. A stream the viewer pinned always leads. */
    fun rank(sources: List<Source>, maxHeight: Int = 0, pinned: Int? = null, now: Long = System.currentTimeMillis()): List<Source> =
        sources.sortedWith(compareByDescending<Source> { it.streamId == pinned }.thenByDescending { score(it, maxHeight, now) }.thenBy { it.streamId })
}

/** The same as mapNotNull, on every core the TV has. Order is kept. */
fun <A, B : Any> List<A>.spread(f: (A) -> B?): List<B> =
    if (size < 200) mapNotNull(f) else parallelStream().map { Optional.ofNullable(f(it)) }.collect(Collectors.toList()).mapNotNull { it.orElse(null) }

object Merge {
    private class Entry(val raw: RawChannel, val parsed: Parsed, val place: String, val topic: Topic, val source: Source) { var key = ""; var name = parsed.name; var station = parsed.station }

    /** A live list tagged "English" is the UK's. */
    fun livePlace(p: String?) = when (p) { null -> Places.ANY; "EN" -> "UK"; else -> p }

    /**
     * Folds a provider's whole live list into one row per channel.
     * [places] are the viewer's countries in order; everything else is left out.
     */
    fun channels(raw: Sequence<RawChannel>, categories: Map<String, Parsed>, places: List<String>, region: Region?, adult: Boolean = false, now: Long = System.currentTimeMillis()): List<Channel> {
        val wanted = places.withIndex().associate { it.value to it.index }
        fun read(r: RawChannel): Entry? {
            if (Names.isDivider(r.name) || Events.blank(r.name)) return null
            val cat = categories[r.categoryId]
            // Most of a list is other countries: settle that first, before the slow reading.
            val from = Names.placeOf(r.name, cat?.place)
            val place = when {
                cat?.place == Places.ADULT || from == Places.ADULT -> Places.ADULT
                cat?.place == Places.QUEBEC -> Places.QUEBEC
                else -> livePlace(from)
            }
            if (if (place == Places.ADULT) !adult else place !in wanted) return null
            val parsed = Names.channel(r.name, cat?.place)
            if (parsed.name.isBlank()) return null
            val topic = if (place != Places.ADULT && Events.looksLikeOne(r.name)) Topic.EVENTS else if (parsed.station != null) Topic.LOCAL else Topic.of(cat?.name.orEmpty(), place, parsed.name)
            val q = parsed.quality.or(cat?.quality ?: Quality())
            return Entry(r, parsed, place, topic, Source(r.streamId, r.name, q, r.epgId, r.archiveDays))
        }
        val entries = raw.toList().spread(::read)

        for (e in entries) e.key = "${e.place}:${Names.fold(e.parsed.name)}"
        joinStations(entries)
        val regular = entries.filter { it.topic != Topic.EVENTS }.groupByTo(LinkedHashMap()) { it.key }
        val out = ArrayList<Channel>()
        val games = HashMap<String, ArrayList<Channel>>()
        val zone = ZoneId.systemDefault(); val at = Instant.ofEpochMilli(now).atZone(zone)
        for (e in entries) if (e.topic == Topic.EVENTS) {
            // An event category can also carry an ordinary channel: that's one more copy of it, not an event.
            val home = regular[e.key]
            if (home != null) { home += e; continue }
            val ev = Events.read(e.raw.name, e.place, zone, at)
            if (ev.empty) continue
            val c = Channel("event:${e.raw.streamId}", ev.title, e.place, Topic.EVENTS, e.raw.logo, e.raw.epgId, listOf(e.source), slot = ev.slot, starts = ev.starts)
            // The same game on two services is one event with two streams.
            val same = games.getOrPut(Events.same(ev.title)) { ArrayList(1) }
            val i = if (ev.starts == 0L) -1 else same.indexOfFirst { it.starts > 0 && abs(it.starts - ev.starts) <= 45 * 60_000L }
            if (i < 0) same += c else same[i] = same[i].let { a ->
                val (lead, more) = if ((wanted[c.place] ?: 99) < (wanted[a.place] ?: 99)) c to a else a to c // his own country's listing leads
                lead.copy(sources = lead.sources + more.sources, starts = maxOf(a.starts, ev.starts))
            }
        }
        for ((key, group) in regular) {
            val copies = group.distinctBy { it.raw.streamId }
            val topic = copies.map { it.topic }.filter { it != Topic.EVENTS }.let { t ->
                (t.filter { it != Topic.ENTERTAINMENT && it != Topic.LOOPS }.ifEmpty { t }).groupingBy { it }.eachCount().maxBy { it.value }.key
            }
            val best = Picker.rank(copies.map { it.source }).first().streamId
            val lead = copies.first { it.raw.streamId == best }
            val epg = copies.map { it.raw.epgId }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
            val logo = lead.raw.logo.ifBlank { copies.firstOrNull { it.raw.logo.isNotBlank() }?.raw?.logo.orEmpty() }
            val name = lead.name
            val low = name.lowercase()
            val here = region != null && lead.place in setOf("CA", Places.QUEBEC) && region.words.containsMatchIn(low)
            out += Channel(key, name, lead.place, if (here && (topic == Topic.ENTERTAINMENT || topic == Topic.NEWS)) Topic.LOCAL else topic, logo, epg, copies.map { it.source }, inRegion = here)
        }
        games.values.forEach { out += it }
        // Logos last, once it's known which of the provider's pictures are stand-ins.
        val standIns = Logos.standIns(entries.asSequence().map { it.raw.logo to it.name })
        val station = regular.mapValues { it.value[0].station }
        val alike = regular.mapValues { (_, g) -> g.map { it.raw.logo }.firstOrNull { it.isNotBlank() && it !in standIns }.orEmpty() }
        val sydney = out.firstOrNull { it.key == "CA:ctvatlantic" }?.epgId.orEmpty()
        val dressed = out.spread { c ->
            val s = station[c.key]
            val logo = if (c.isEvent) c.slot.split("  ·  ").asReversed().firstNotNullOfOrNull { n -> Logos.family(n, c.place).ifEmpty { Logos.exact(n.trimEnd { it.isDigit() || it == ' ' }, c.place) }.ifEmpty { null } } ?: c.logo.takeIf { it !in standIns }.orEmpty()
                else {
                    // A town's station is often given another town's logo; its network's own is always right.
                    val own = alike[c.key].orEmpty(); val family = Logos.family(c.name, c.place, s)
                    Logos.exact(c.name, c.place, s).ifEmpty { if (c.topic == Topic.LOCAL && s == null) family.ifEmpty { own } else own.ifEmpty { family } }
                }
            // Sydney's CTV carries Halifax's schedule but is often listed without one.
            c.copy(logo = logo, epgId = if (c.epgId.isEmpty() && c.key == "CA:ctvatlanticsydney") sydney else c.epgId)
        }

        val num = entries.associate { it.raw.streamId to it.raw.num }
        val series = dressed.groupBy { it.place to it.topic }.values.flatMapTo(HashSet()) { l -> if (l[0].isEvent) emptySet() else Lineup.series(l.map { it.name }) }
        var n = 0
        return dressed.sortedWith(
            compareBy<Channel> { wanted[it.place] ?: Int.MAX_VALUE }
                .thenBy { if (it.topic == Topic.LOCAL && !it.inRegion) 1 else 0 }
                .thenBy { it.topic.ordinal }
                .thenBy { if (it.inRegion && it.topic == Topic.LOCAL) 0 else 1 }
                .thenBy { Lineup.rank("${it.place}:${Names.fold(it.name)}") }
                .thenBy { if (it.isEvent) (if (it.starts > 0) it.starts else Long.MAX_VALUE) else 0L }
                .thenBy { if (Lineup.last(it.name)) 2 else if (it.name in series) 1 else 0 }
                .thenBy { c -> c.sources.minOf { num[it.streamId] ?: Int.MAX_VALUE } }
                .thenBy { it.name }
        ).map { c -> if (c.isEvent) c else c.copy(number = ++n) } // events come and go all day; numbering them would shift everyone else's
    }

    /** Copies that name a station's town, its call sign or both become one station, named as fully as any of them allows. */
    private fun joinStations(entries: List<Entry>) {
        val all = entries.filter { it.station != null }
        val callAt = all.filter { it.station!!.call.isNotEmpty() && it.station!!.city.isNotEmpty() }.groupBy { it.station!!.spot }.mapValues { (_, l) -> l.map { it.station!!.call }.distinct().singleOrNull() }
        for (e in all) e.station!!.let { s -> if (s.call.isEmpty() && s.city.isNotEmpty()) callAt[s.spot]?.let { e.station = s.copy(call = it) } }
        for (g in all.groupBy { e -> e.place + e.station!!.let { if (it.call.isEmpty()) it.name else it.call } }.values) {
            fun best(f: (Station) -> String) = g.map { f(it.station!!) }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
            // The state has to be the one that town was written with: a market can span two ("Wichita Falls, TX" and "Lawton, OK").
            val city = best { it.city }; val state = best { if (it.city == city) it.state else "" }.ifEmpty { if (g.all { it.station!!.city == city || it.station!!.city.isEmpty() }) best { it.state } else "" }
            val one = Station(best { it.network }, best { it.number }, city, state, best { it.call })
            val key = "${g[0].place}:" + if (one.call.isEmpty()) Names.fold(one.name) else "station:${one.call.lowercase()}"
            for (e in g) { e.station = one; e.name = one.name; e.key = key }
        }
    }
}
