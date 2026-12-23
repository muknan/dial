import app.dial.tv.core.*
import java.io.BufferedReader

/** The doors between the web app and the shared rules. Everything that crosses is a plain object. */

private fun obj(): dynamic = js("({})")
private fun make(f: (dynamic) -> Unit): dynamic { val o = obj(); f(o); return o }
private fun parsed(p: Parsed): dynamic = make { it.place = p.place; it.name = p.name; it.key = p.key; it.year = p.year; quality(it, p.quality) }
private fun quality(o: dynamic, q: Quality) { o.h = q.height; o.fps = q.fps; o.hevc = q.hevc; o.isRaw = q.raw; o.backup = q.backup }
private fun word(v: dynamic): String = if (v == null) "" else v.toString()

@JsExport fun logos(text: String) { Logos.source = { BufferedReader(text) } }
@JsExport fun fold(s: String): String = Names.fold(s)
@JsExport fun plain(s: String): String = Names.plain(s)
@JsExport fun placeName(code: String): String = if (code == Places.ANY) "Everything else" else Places.named(code)
@JsExport fun suggestedPlaces(): Array<String> = Places.suggested().toTypedArray()
@JsExport fun regions(): Array<dynamic> = Region.entries.map { r -> make { it.id = r.name; it.name = r.label } }.toTypedArray()
@JsExport fun ownRegion(): String = Region.of()?.name ?: ""
@JsExport fun topics(): Array<dynamic> = Topic.entries.map { t -> make { it.id = t.name; it.name = t.label } }.toTypedArray()
@JsExport fun unknownRank(): Int = Lineup.UNKNOWN
@JsExport fun eventLasts(): Double = Events.LASTS.toDouble()
@JsExport fun isGame(title: String): Boolean = Games.isOne(title)

private fun categories(c: dynamic): Map<String, Parsed> { val m = HashMap<String, Parsed>(); for (k in js("Object.keys")(c).unsafeCast<Array<String>>()) m[k] = Names.category(word(c[k])); return m }

/** How many entries each country has. [rows]: {name, cat}; [cats]: {id: name}. */
@JsExport fun tally(rows: Array<dynamic>, cats: dynamic): dynamic {
    val m = categories(cats); val n = obj()
    for (r in rows) { val name = word(r.name); if (Names.isDivider(name)) continue; val p = Merge.livePlace(m[word(r.cat)]?.place ?: Names.splitTag(name).first); n[p] = (n[p] ?: 0) + 1 }
    return n
}

/** The provider's whole live list as one row per channel. */
@JsExport fun channels(rows: Array<dynamic>, cats: dynamic, places: Array<String>, region: String, adult: Boolean, now: Double): Array<dynamic> {
    val raw = rows.map { r -> RawChannel((r.id as Number).toInt(), word(r.name), word(r.cat), (r.num as Number).toInt(), word(r.logo), word(r.epg), (r.days as Number).toInt()) }
    return Merge.channels(raw.asSequence(), categories(cats), places.toList(), Region.entries.firstOrNull { it.name == region }, adult, now.toLong()).map { c ->
        make { o ->
            o.key = c.key; o.name = c.name; o.place = c.place; o.topic = c.topic.name; o.logo = c.logo; o.epg = c.epgId; o.number = c.number; o.slot = c.slot; o.near = c.inRegion; o.starts = c.starts.toDouble()
            o.fold = Names.fold(c.name); o.rank = Lineup.rank("${c.place}:${Names.fold(c.name)}"); o.days = c.archiveDays
            o.sources = c.sources.map { s -> make { it.id = s.streamId; it.raw = s.rawName; quality(it, s.quality); it.days = s.archiveDays } }.toTypedArray()
        }
    }.toTypedArray()
}

/** The ready-made lists this provider can fill: {id, name, keys}. */
@JsExport fun packs(list: Array<dynamic>, places: Array<String>): Array<dynamic> {
    val all = list.map { c -> Channel(word(c.key), word(c.name), word(c.place), Topic.valueOf(word(c.topic)), "", "", emptyList(), inRegion = c.near == true) }
    return Packs.of(places.toList(), all, emptySet(), emptySet()).map { p -> make { it.id = p.id; it.name = p.name; it.keys = p.channels.map { c -> c.key }.toTypedArray() } }.toTypedArray()
}

/** Best first: the ids of [sources], each with what was learned about it (measured, failedAt). */
@JsExport fun rank(sources: Array<dynamic>, maxHeight: Int, pinned: Int, now: Double): Array<Int> =
    Picker.rank(sources.map { s -> Source((s.id as Number).toInt(), word(s.raw), Quality((s.h as Number).toInt(), (s.fps as Number).toInt(), s.hevc == true, s.isRaw == true, s.backup == true), measured = ((s.measured ?: 0) as Number).toInt(), failedAt = ((s.failedAt ?: 0) as Number).toLong()) }, maxHeight, pinned, now.toLong()).map { it.streamId }.toTypedArray()
@JsExport fun qualityName(height: Int): String = Quality.label(height)
/** A stream's own name without its country tag. */
@JsExport fun streamName(raw: String): String = Names.plain(Names.splitTag(raw).second)
@JsExport fun readName(raw: String, place: String?): dynamic = parsed(Names.title(raw, place))
@JsExport fun cinema(raw: String): Boolean = Names.filmedInCinema(raw)
@JsExport fun named(title: String): Boolean = OnTv.named(title)
@JsExport fun saysFilm(title: String): Boolean = OnTv.saysFilm(title)
@JsExport fun yearIn(about: String): Int = OnTv.yearIn(about)
@JsExport fun readTitle(title: String): dynamic { val (n, y) = OnTv.read(title); return make { it.name = n; it.year = y; it.fold = Names.fold(n) } }

private class Found(val parsed: Parsed, val raw: dynamic, val place: String, val shelves: List<String>)

/** Movies or shows as shelves and titles, one entry per title however many copies there are. [rows]: {id, name, cats, poster, rating, added, ext, year, plot, genre, wide, cast}. */
@JsExport fun titles(rows: Array<dynamic>, cats: Array<Array<String>>, places: Array<String>): dynamic {
    val rank = places.withIndex().associate { it.value to it.index }
    val mine = HashMap<String, Parsed>(); val order = ArrayList<Parsed>()
    for (c in cats) { val p = Names.category(c[1]).let { it.copy(place = it.place ?: Places.ANY) }; if (p.place in rank) { mine[c[0]] = p; order += p } }
    val ids = mine.mapValues { Shelves.id(it.value) }
    val found = LinkedHashMap<String, ArrayList<Found>>()
    for (r in rows) {
        val name = word(r.name); val all = (r.cats as Array<String>).filter { it in mine }
        if (all.isEmpty() || Names.isDivider(name)) continue
        val here = all.map { mine.getValue(it) }
        var p = Names.title(name, here[0].place); val year = (r.year as Number).toInt()
        if (p.year == 0 && year > 0) p = p.copy(year = year)
        p = p.copy(quality = here.fold(p.quality) { a, b -> a.or(b.quality) })
        if (p.name.isNotBlank()) found.getOrPut(titleKey(p)) { ArrayList(1) } += Found(p, r, p.place ?: Places.ANY, all.map { ids.getValue(it) }.distinct())
    }
    // A copy without a year joins the one title that has the same name with a year.
    val byName = found.keys.filter { ':' in it }.groupBy { it.substringBeforeLast(':') }
    for (k in found.keys.filter { ':' !in it }) byName[k]?.singleOrNull()?.let { full -> found.getValue(full) += found.remove(k)!! }

    val shelves = order.distinctBy { Shelves.id(it) }
    val twice = shelves.groupBy { it.name }.filterValues { it.size > 1 }.keys
    fun home(p: Parsed) = if (p.place == "EN") Places.ANY else p.place!!
    val named = shelves.map { p -> Triple(Shelves.id(p), if (home(p) != Places.ANY && (p.name in twice || p.name == "General")) "${p.name} (${Places.named(home(p))})" else p.name, home(p)) }
        .sortedWith(compareBy({ Shelves.rank(it.second) }, { rank[it.third] ?: 99 }))
    val far = named.filter { Shelves.elsewhere(it.second) }.mapTo(HashSet()) { it.first }

    val out = found.map { (_, list) ->
        val copies = list.sortedWith(compareBy<Found> { rank[it.place] ?: 99 }.thenByDescending { it.parsed.quality.height }); val lead = copies.first()
        fun pick(f: (dynamic) -> dynamic) = copies.firstNotNullOfOrNull { c -> word(f(c.raw)).takeIf { it.isNotBlank() } }.orEmpty()
        fun most(f: (dynamic) -> dynamic) = copies.maxOf { (f(it.raw) as Number).toDouble() }
        make { o ->
            o.key = copies.firstOrNull { it.parsed.year > 0 }?.let { titleKey(it.parsed) } ?: titleKey(lead.parsed); o.name = lead.parsed.name
            o.sort = lead.parsed.name.lowercase().removePrefix("the ").removePrefix("a ").trimStart { !it.isLetterOrDigit() }
            o.year = copies.maxOf { it.parsed.year }; o.h = copies.maxOf { it.parsed.quality.height }; o.rating = most { it.rating }; o.added = most { it.added }
            o.poster = pick { it.poster }; o.plot = pick { it.plot }; o.genre = pick { it.genre }; o.wide = pick { it.wide }; o.cast = pick { it.cast }
            o.near = !copies.all { c -> c.shelves.isNotEmpty() && c.shelves.all(far::contains) }; o.shelves = copies.flatMap { it.shelves }.distinct().toTypedArray()
            o.copies = copies.map { c -> make { it.id = c.raw.id; it.ext = c.raw.ext; it.place = c.place; it.raw = c.raw.name; quality(it, c.parsed.quality) } }.toTypedArray()
        }
    }
    return make { it.titles = out.toTypedArray(); it.shelves = named.map { n -> make { s -> s.id = n.first; s.name = n.second; s.place = n.third } }.toTypedArray() }
}
private fun titleKey(p: Parsed) = if (p.year > 0) "${p.key}:${p.year}" else p.key
