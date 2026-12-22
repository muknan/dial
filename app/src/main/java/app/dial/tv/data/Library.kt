package app.dial.tv.data

import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dial.tv.core.Channel
import app.dial.tv.core.Merge
import app.dial.tv.core.Names
import app.dial.tv.core.Pack
import app.dial.tv.core.Packs
import app.dial.tv.core.Parsed
import app.dial.tv.core.Picker
import app.dial.tv.core.Places
import app.dial.tv.core.Quality
import app.dial.tv.core.RawChannel
import app.dial.tv.core.Source
import app.dial.tv.core.Topic
import app.dial.tv.core.spread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.time.LocalDate
import kotlin.math.abs

/** What a refresh is doing right now, in words; null when idle. */
data class Sync(val say: String, val fraction: Float)
data class PlaceCount(val code: String, val name: String, val channels: Int)
data class Match(val channel: Channel, val programme: Programme?)

private const val HOUR = 3600_000L
private const val WEEK = 168 * HOUR
private const val BATCH = 2000
/** Goes up when an update reads the lists in a new way, so they're fetched again at once instead of half a day later. */
private const val LISTS = 10

/** Everything the screens show. Lives as long as the app; reads are Compose state, writes go to the database too. */
class Library(val prefs: Prefs, val db: Db, private val http: OkHttpClient, private val scope: CoroutineScope, picturesFrom: String = "", val clock: () -> Long = System::currentTimeMillis) {
    var api: Xtream? by mutableStateOf(prefs.login?.let { Xtream(http, it) }); private set
    var channels: List<Channel> by mutableStateOf(emptyList()); private set
    var byKey: Map<String, Channel> by mutableStateOf(emptyMap()); private set
    var loaded by mutableStateOf(false); private set
    var sync: Sync? by mutableStateOf(null); private set
    var problem: String? by mutableStateOf(null)
    var hidden: Set<String> by mutableStateOf(emptySet()); private set
    var favs: List<String> by mutableStateOf(emptyList()); private set
    var recents: List<String> by mutableStateOf(emptyList()); private set
    var favTitles: List<Title> by mutableStateOf(emptyList()); private set
    var continuing: List<Progress> by mutableStateOf(emptyList()); private set
    var follows: List<String> by mutableStateOf(emptyList()); private set
    var reminders: List<Reminder> by mutableStateOf(emptyList()); private set
    var movieShelves: List<Shelf> by mutableStateOf(emptyList()); private set
    var showShelves: List<Shelf> by mutableStateOf(emptyList()); private set

    /** Goes up when movies or shows change, so open shelves reload. */
    var titlesVersion by mutableIntStateOf(0); private set
    /** Goes up when the guide changes. */
    var guideVersion by mutableIntStateOf(0); private set
    var now by mutableLongStateOf(clock()); private set

    val covers = Covers(db, http, picturesFrom, { prefs.webPictures }, clock)
    /** The best of what's on this minute; null until it has been worked out once. */
    var onNow: OnNow? by mutableStateOf(null); private set

    /** Every ready-made list this provider can fill, and those the viewer switched on. */
    val packs: List<Pack> by derivedStateOf { Packs.of(prefs.places, channels, hidden, prefs.packsOut) }
    val chosen: List<Pack> get() = prefs.packs.mapNotNull { id -> packs.firstOrNull { it.id == id } }.filter { it.channels.isNotEmpty() }
    fun togglePack(p: Pack) { prefs.packs = if (p.id in prefs.packs) prefs.packs - p.id else prefs.packs + p.id }
    fun takeOut(pack: String, c: Channel, out: Boolean) { val k = "$pack/${c.key}"; prefs.packsOut = if (out) prefs.packsOut + k else prefs.packsOut - k }
    /** All of a list's channels become favourites, after the ones already there. */
    fun favAll(p: Pack) { for (c in p.channels) if (!isFav(c)) toggleFav(c) }

    private var pinned: Map<String, Int> by mutableStateOf(emptyMap())
    private var schedule: Map<String, List<Programme>> by mutableStateOf(emptyMap())
    private val refreshing = Mutex()
    private var guideJob: Job? = null
    private var retryAt = 0L
    private var liveAt = 0L

    val signedIn: Boolean get() = api != null && prefs.places.isNotEmpty()
    val hasMovies: Boolean get() = movieShelves.isNotEmpty()
    val hasShows: Boolean get() = showShelves.isNotEmpty()

    /** How long each part of a refresh takes, for the log. */
    private inline fun <T> timed(what: String, block: () -> T): T { val t = System.nanoTime(); return block().also { Log.i("Dial", "$what took ${(System.nanoTime() - t) / 1_000_000} ms") } }
    private suspend fun <T> io(block: suspend CoroutineScope.() -> T): T = withContext(Dispatchers.IO, block)
    private fun write(block: () -> Unit) { scope.launch { io { block() } } }

    suspend fun load() {
        val t = clock()
        favs = io { db.favs(Kind.LIVE) }
        recents = io { db.recents() }
        hidden = io { db.hidden() }
        pinned = io { db.pinned() }
        follows = io { db.follows() }
        reminders = io { db.reminders(t) }
        favTitles = io { db.favTitles() }
        continuing = io { db.continuing() }
        showChannels(io { db.channels() })
        loadShelves()
        loadSchedule()
        lookAround()
        loaded = true
    }

    /** Works out what's worth watching now. Quick: it only uses what's already on this TV. */
    suspend fun lookAround() { onNow = withContext(Dispatchers.Default) { timed("Looking at what's on") { whatsOn(this@Library) } } }

    private fun showChannels(c: List<Channel>) { byKey = c.associateBy { it.key }; channels = c }
    private suspend fun loadShelves() {
        movieShelves = io { db.shelves(Kind.MOVIE) }
        showShelves = io { db.shelves(Kind.SHOW) }
        favTitles = io { db.favTitles() }
        covers.forget()
        titlesVersion++
    }
    private suspend fun loadSchedule() {
        val t = clock()
        schedule = io { db.programmes(t - 60_000, t + 6 * HOUR) }
        now = t
        guideVersion++
    }

    /** Keeps "now" honest and the lists fresh while the app is open. */
    suspend fun tick() {
        var n = 0
        while (currentCoroutineContext().isActive) {
            now = clock()
            if (++n % 40 == 0) { loadSchedule(); reminders = io { db.reminders(clock()) } }
            if (signedIn && sync == null && (clock() - prefs.syncedAt > 12 * HOUR || prefs.listVersion < LISTS) && clock() > retryAt) refreshInBackground()
            delay(15_000)
        }
    }

    fun refreshInBackground() {
        retryAt = clock() + HOUR / 2
        scope.launch { try { refresh() } catch (e: ProviderError) { Log.w("Dial", "Refresh failed: ${e.say}") } }
    }

    // ---- Signing in ----

    suspend fun signIn(login: Login): Account {
        var l = login
        val a = try { Xtream(http, l).account() } catch (e: ProviderError) {
            // Typed without http(s) and plain http didn't answer: the same address over https is worth one try.
            if (e.signIn || !l.server.startsWith("http://")) throw e
            l = l.copy(server = l.server.replaceFirst("http://", "https://"))
            try { Xtream(http, l).account() } catch (_: ProviderError) { throw e }
        }
        prefs.login = l
        remember(a)
        api = Xtream(http, l)
        return a
    }

    private fun remember(a: Account) {
        prefs.zone = a.zone
        prefs.connections = a.maxConnections
        prefs.expires = a.expires
        prefs.hls = a.formats.isNotEmpty() && "ts" !in a.formats && "m3u8" in a.formats
    }

    // The country question has already downloaded the whole list once; the first refresh reuses it.
    private var rawCategories: Map<String, Parsed> = emptyMap()
    private var rawChannels: List<RawChannel> = emptyList()

    private fun tally(list: List<RawChannel>, cats: Map<String, Parsed>): Map<String, Int> {
        val n = HashMap<String, Int>()
        for (r in list) if (!Names.isDivider(r.name)) n.merge(Merge.livePlace(cats[r.categoryId]?.place ?: Names.splitTag(r.name).first), 1, Int::plus)
        return n
    }
    private fun counted(n: Map<String, Int>) = n.filterKeys { it != Places.ADULT }
        .map { PlaceCount(it.key, if (it.key == Places.ANY) "Everything else" else Places.named(it.key), it.value) }.sortedByDescending { it.channels }
    /** The countries as of the last refresh; empty when the list has never been counted. */
    fun knownCountries(): List<PlaceCount> = counted(prefs.placeCounts)
    /** The list read for the country question is only worth reusing right away. */
    fun dropList() { rawChannels = emptyList(); rawCategories = emptyMap() }

    /** Looks through the whole list once and says which countries it has, biggest first. */
    suspend fun countries(): List<PlaceCount> {
        val x = api ?: return emptyList()
        return io {
            val cats = x.categories(Kind.LIVE).associate { it.first to Names.category(it.second) }
            val list = ArrayList<RawChannel>()
            x.channels { list += it }
            rawCategories = cats; rawChannels = list
            tally(list, cats)
        }.let { if (it.isNotEmpty()) prefs.placeCounts = it; counted(it) }
    }

    suspend fun signOut() {
        guideJob?.cancel()
        io { db.wipe() }
        prefs.clear()
        api = null; dropList()
        load()
    }

    // ---- Refreshing ----

    /** Live first (seconds), then movies, shows and the guide; the app is usable as soon as live is in. */
    suspend fun refresh(onLive: () -> Unit = {}) = scope.async { refreshAll(onLive) }.await() // finishes even when the screen that asked has closed

    private suspend fun refreshAll(onLive: () -> Unit) {
        refreshing.withLock {
            val x = api ?: return
            problem = null
            try {
                sync = Sync("Sorting your channels…", .08f)
                if (rawChannels.isEmpty()) remember(x.account())
                refreshLive(x)
                onLive()
                sync = Sync("Getting movies…", .35f)
                optional { refreshTitles(x, Kind.MOVIE) }
                sync = Sync("Getting shows…", .7f)
                optional { refreshTitles(x, Kind.SHOW) }
                prefs.syncedAt = clock(); prefs.listVersion = LISTS
            } catch (e: ProviderError) {
                problem = e.say
                throw e
            } finally { sync = null }
        }
        refreshGuide()
    }

    /** Not every provider has movies or shows; that must not stop live TV from working. */
    private inline fun optional(block: () -> Unit) = try { block() } catch (e: ProviderError) { Log.w("Dial", "Part of the refresh failed: ${e.say}") }

    private suspend fun refreshLive(x: Xtream) {
        var places = emptyMap<String, Int>()
        val merged = io {
            val cats = rawCategories.ifEmpty { x.categories(Kind.LIVE).associate { it.first to Names.category(it.second) } }
            val raw = rawChannels.ifEmpty { timed("Reading the channel list") { ArrayList<RawChannel>().also { l -> x.channels { l += it } } } }
            dropList()
            places = tally(raw, cats)
            timed("Sorting ${raw.size} channels") { Merge.channels(raw.asSequence(), cats, prefs.places, prefs.region, prefs.adult, clock()) }
        }
        // An empty answer is a provider hiccup, not "you have no channels": keep what we had.
        if (merged.isEmpty() && channels.isNotEmpty()) throw ProviderError("Your provider sent an empty channel list, so the last one was kept.")
        if (places.isNotEmpty()) prefs.placeCounts = places
        val fresh = io { timed("Saving ${merged.size} channels") { db.replaceChannels(merged) }; timed("Opening the channels") { db.channels() } }
        favs = io { db.favs(Kind.LIVE) }
        recents = io { db.recents() }
        showChannels(fresh)
        lookAround()
        liveAt = clock()
    }

    /** Event names change through the day; opening Live events checks for new ones if the list is half an hour old. */
    fun freshenEvents() {
        val x = api ?: return
        if (sync != null || clock() - maxOf(liveAt, prefs.syncedAt) < HOUR / 2) return
        liveAt = clock()
        scope.launch {
            refreshing.withLock {
                sync = Sync("Checking for new events…", .5f)
                try { refreshLive(x) } catch (e: ProviderError) { Log.w("Dial", "Events: ${e.say}") } finally { sync = null }
            }
        }
    }

    private suspend fun refreshTitles(x: Xtream, kind: Kind) {
        io {
            val places = prefs.titlePlaces + if (prefs.adult) listOf(Places.ADULT) else emptyList()
            val rank = places.withIndex().associate { it.value to it.index }
            val cats = HashMap<String, Parsed>()
            val order = ArrayList<Parsed>()
            for ((id, raw) in x.categories(kind)) {
                val p = Names.category(raw).let { it.copy(place = it.place ?: Places.ANY) }
                if (p.place in rank) { cats[id] = p; order += p }
            }
            if (cats.isEmpty()) { db.replaceTitles(kind, emptyList(), emptyList()); return@io }

            val found = LinkedHashMap<String, ArrayList<Db.Found>>()
            val ids = cats.mapValues { shelfId(it.value) }
            val batch = ArrayList<RawTitle>(BATCH)
            fun read(r: RawTitle): Pair<String, Db.Found>? {
                if (Names.isDivider(r.name)) return null
                val mine = r.categories.mapNotNull { cats[it] }
                var p = Names.title(r.name, mine[0].place)
                if (p.year == 0 && r.year > 0) p = p.copy(year = r.year)
                p = p.copy(quality = mine.fold(p.quality) { a, b -> a.or(b.quality) })
                return if (p.name.isBlank()) null else Db.titleKey(p) to Db.Found(p, r, p.place ?: Places.ANY, r.categories.mapNotNull { ids[it] }.distinct())
            }
            fun sortBatch() { for ((k, f) in batch.spread(::read)) found.getOrPut(k) { ArrayList(1) } += f; batch.clear() }
            timed("Reading and sorting ${kind.name} titles") {
                x.titles(kind) { r -> if (r.categories.any { it in cats }) { batch += r; if (batch.size == BATCH) sortBatch() } }
                sortBatch()
            }
            if (found.isEmpty()) return@io
            // A copy without a year joins the one title that has the same name with a year.
            val byName = found.keys.filter { ':' in it }.groupBy { it.substringBeforeLast(':') }
            for (k in found.keys.filter { ':' !in it }) byName[k]?.singleOrNull()?.let { full -> found.getValue(full) += found.remove(k)!! }
            for (v in found.values) v.sortWith(compareBy<Db.Found> { rank[it.place] ?: 99 }.thenByDescending { it.parsed.quality.height })

            val shelves = order.distinctBy(::shelfId).map { Shelf(shelfId(it), it.name, if (it.place == "EN") Places.ANY else it.place!!, 0) }
            val twice = shelves.groupBy { it.name }.filterValues { it.size > 1 }.keys
            val named = shelves.map { if (it.place != Places.ANY && (it.name in twice || it.name == "General")) it.copy(name = "${it.name} (${Places.named(it.place)})") else it }
            timed("Saving ${found.size} titles") { db.replaceTitles(kind, named.sortedWith(compareBy({ shelfRank(it.name) }, { rank[it.place] ?: 99 })), found.values, named.filter { elsewhere.containsMatchIn(it.name) }.mapTo(HashSet()) { it.id }) }
        }
        loadShelves()
    }

    /** English and "any language" copies of a shelf are one shelf, and so are "New Release" and "New Releases". */
    private fun shelfId(p: Parsed) = "${if (p.place == "EN") Places.ANY else p.place}:${p.key.removeSuffix("s")}"

    private val yearIn = Regex("20\\d\\d")
    private val shelfGroups = listOf("new release|latest|box office", "christmas|xmas", "20\\d\\d", "netflix", "amazon|prime", "disney", "apple", "hbo|\\bmax\\b|crave", "hulu|paramount|peacock",
        "action", "comedy", "thriller|crime|myster", "drama", "horror", "sci", "romance", "kids|animat|family|cartoon", "docu").map { Regex(it, RegexOption.IGNORE_CASE) }
    /** Shelves for viewers in other countries stay, at the end. */
    private val elsewhere = Regex("nordic|dansk|danish|swed|norw|finn|suomi|turk|tabii|viaplay|south africa|showmax|arab|polsk|polish|german|deutsch|dutch|greek|albania|ex-?yu|balkan|roman|hungar|czech|israel|persian|somali", RegexOption.IGNORE_CASE)
    private fun shelfRank(name: String): Int {
        if (name.contains("replay", true)) return 999
        if (elsewhere.containsMatchIn(name)) return 700
        val i = shelfGroups.indexOfFirst { it.containsMatchIn(name) }
        val today = LocalDate.now()
        return when {
            i == 1 -> if (today.monthValue == 12) 10 else 998
            i == 2 -> 20 + (today.year - yearIn.findAll(name).maxOf { it.value.toInt() }).coerceIn(0, 40)
            i < 0 -> 500
            else -> i * 100 / 10 + if (i == 0) 0 else 60
        }
    }

    fun refreshGuide() {
        guideJob?.cancel()
        guideJob = scope.launch {
            readingGuide = prefs.guideAt == 0L
            try { readGuide() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Dial", "The guide couldn't be read: ${e.message}") } finally { readingGuide = false }
        }
    }

    /** True the first time, while there's no guide at all yet. Later reads happen quietly. */
    var readingGuide by mutableStateOf(false); private set

    private suspend fun readGuide() {
        val x = api ?: return
        val ids = HashSet<String>()
        for (c in channels) if (c.epgId.isNotEmpty()) ids += c.epgId
        if (ids.isEmpty()) return
        val from = clock() - 48 * HOUR
        val until = clock() + 72 * HOUR
        val batch = ArrayList<Programme>(2000)
        io {
            timed("Reading the guide for ${ids.size} channels") {
                x.guide { s ->
                    Xmltv.read(s, ids::contains, from, until, prefs.guideShift * 60_000L) { p ->
                        batch += p
                        if (batch.size >= 2000) { db.addProgrammes(batch); batch.clear() }
                    }
                }
            }
            db.addProgrammes(batch)
            db.trimGuide(from)
        }
        loadSchedule()
        prefs.guideAt = clock()
    }

    fun shiftGuide(minutes: Int) { prefs.guideShift = minutes; scope.launch { io { db.clearGuide() }; asked.clear(); loadSchedule(); refreshGuide() } }

    // ---- Now and next ----

    fun epg(c: Channel): String = c.epgId.ifEmpty { "stream:${c.sources[0].streamId}" }
    fun nowOn(c: Channel, at: Long = now): Programme? = schedule[epg(c)]?.firstOrNull { at >= it.start && at < it.stop }
    fun nextOn(c: Channel, at: Long = now): Programme? = schedule[epg(c)]?.firstOrNull { it.start > at }
    suspend fun day(c: Channel, from: Long, until: Long): List<Programme> = io { db.programmes(epg(c), from, until) }
    suspend fun grid(from: Long, until: Long): Map<String, List<Programme>> = io { db.programmes(from, until) }

    private val asked = HashMap<String, Long>()

    /** Fills the gap for a channel the big guide file doesn't cover. Once an hour per channel at most. */
    suspend fun fillGuide(c: Channel) {
        val x = api ?: return
        if (nowOn(c, clock()) != null || clock() - (asked[c.key] ?: 0) < HOUR) return
        asked[c.key] = clock()
        try {
            val p = x.shortGuide(c.sources[0].streamId, epg(c)).map { it.copy(start = it.start + prefs.guideShift * 60_000L, stop = it.stop + prefs.guideShift * 60_000L) }
            if (p.isNotEmpty()) { io { db.addProgrammes(p) }; loadSchedule() }
        } catch (e: ProviderError) { Log.d("Dial", "No short guide: ${e.say}") }
    }

    // ---- The viewer's choices ----

    /** Everything worth listing: not hidden, and not an event that has finished. */
    val visible: List<Channel> get() { val t = clock(); return channels.filter { it.key !in hidden && !it.over(t) } }
    fun ranked(c: Channel): List<Source> = Picker.rank((byKey[c.key] ?: c).sources, prefs.maxHeight, pinned[c.key], clock())
    private val replayMarks by derivedStateOf { prefs.replayMarks }
    /** Countries where three channels promised replays and had none, and not one has ever played. */
    private val noReplaysIn: Set<String> by derivedStateOf {
        val t = clock(); val marks = replayMarks.filterValues { t - abs(it) <= WEEK }
        if (marks.size < 3) emptySet() else channels.filter { c -> c.sources.any { it.streamId in marks } }.groupBy { it.place }
            .filterValues { l -> l.size >= 3 && l.none { c -> c.sources.any { (marks[it.streamId] ?: 0) < 0 } } }.keys
    }
    /** The streams worth asking for a replay. Providers promise replays on channels they never record, so one that had nothing isn't offered again for a week. */
    private fun replays(c: Channel): List<Source> {
        val t = clock(); val quiet = c.place in noReplaysIn
        return (byKey[c.key] ?: c).sources.filter { s -> val m = replayMarks[s.streamId] ?: 0; s.archiveDays > 0 && (m < 0 || !quiet && t - m > WEEK) }
    }
    fun replayDays(c: Channel): Int = replays(c).maxOfOrNull { it.archiveDays } ?: 0
    fun replaySources(c: Channel): List<Source> { val ok = replays(c).ifEmpty { c.sources.filter { it.archiveDays > 0 } }.mapTo(HashSet()) { it.streamId }; return ranked(c).filter { it.streamId in ok } }
    fun replayed(stream: Int, worked: Boolean) {
        val t = clock()
        prefs.replayMarks = prefs.replayMarks.filterValues { t - abs(it) <= WEEK } + (stream to if (worked) -t else t)
    }
    fun pinnedSource(c: Channel): Int? = pinned[c.key]
    fun pin(c: Channel, stream: Int?) { pinned = if (stream == null) pinned - c.key else pinned + (c.key to stream); write { db.pin(c.key, stream) } }

    fun numbered(n: Int): Channel? = if (n < 1) null else channels.firstOrNull { it.number == n }
    fun isFav(c: Channel) = c.key in favs
    fun toggleFav(c: Channel) {
        val on = !isFav(c)
        favs = if (on) favs + c.key else favs - c.key
        write { if (on) db.addFav(Kind.LIVE, c.key, c.sources[0].streamId) else db.removeFav(Kind.LIVE, c.key) }
    }
    fun moveFav(c: Channel, by: Int) {
        val l = favs.toMutableList()
        val i = l.indexOf(c.key)
        val j = (i + by).coerceIn(0, l.size - 1)
        if (i < 0 || i == j) return
        l.add(j, l.removeAt(i))
        favs = l
        write { db.orderFavs(Kind.LIVE, l) }
    }
    fun isFav(t: Title) = favTitles.any { it.key == t.key && it.kind == t.kind }
    fun toggleFav(t: Title) {
        val on = !isFav(t)
        favTitles = if (on) listOf(t) + favTitles else favTitles.filterNot { it.key == t.key && it.kind == t.kind }
        write { if (on) db.addFav(t.kind, t.key, 0) else db.removeFav(t.kind, t.key) }
    }
    fun hide(key: String, on: Boolean) { hidden = if (on) hidden + key else hidden - key; write { db.hide(key, on) } }
    fun unhideAll() { hidden = emptySet(); write { db.unhideAll() } }
    fun watched(c: Channel) { recents = (listOf(c.key) + (recents - c.key)).take(20); prefs.lastChannel = c.key; write { db.watched(c.key, c.sources[0].streamId, clock()) } }
    fun clearHistory() { recents = emptyList(); continuing = emptyList(); write { db.clearHistory() } }
    fun follow(word: String, on: Boolean) { follows = if (on) (follows + word).distinctBy { it.lowercase() }.sortedBy { it.lowercase() } else follows - word; write { db.follow(word, on) } }
    fun hasReminder(c: Channel, p: Programme) = reminders.any { it.channelKey == c.key && it.start == p.start }
    fun toggleReminder(c: Channel, p: Programme) {
        val r = Reminder(c.key, c.name, p.title, p.start, p.stop)
        val on = !hasReminder(c, p)
        reminders = if (on) (reminders + r).sortedBy { it.start } else reminders.filterNot { it.channelKey == c.key && it.start == p.start }
        write { db.remind(r, on) }
    }
    fun clearReminder(r: Reminder) { reminders = reminders - r; write { db.remind(r, false) } }

    fun streamPlayed(stream: Int, height: Int) { update(stream) { it.copy(measured = height, failedAt = 0) }; write { db.measured(stream, height) } }
    fun streamFailed(stream: Int) { val t = clock(); update(stream) { it.copy(failedAt = t) }; write { db.failed(stream, t) } }
    private fun update(stream: Int, f: (Source) -> Source) {
        val c = channels.firstOrNull { c -> c.sources.any { it.streamId == stream } } ?: return
        val n = c.copy(sources = c.sources.map { if (it.streamId == stream) f(it) else it })
        if (n == c) return
        byKey = byKey + (c.key to n)
        channels = channels.map { if (it.key == c.key) n else it }
    }

    suspend fun saveProgress(p: Progress) { io { db.saveProgress(p) }; continuing = io { db.continuing() } }
    fun forget(p: Progress) { continuing = continuing.filterNot { it.titleKey == p.titleKey && it.kind == p.kind }; write { db.forget(p.kind, p.titleKey) } }

    // ---- Finding things ----

    /** A followed team or show: event channels that name it and guide entries for it, soonest first. */
    suspend fun matches(word: String): List<Match> {
        val t = clock()
        val byEpg = visible.filter { it.epgId.isNotEmpty() && !it.isEvent }.groupBy { it.epgId }
        val shows = io { db.findProgrammes(word, t, t + 48 * HOUR) }
            .mapNotNull { p -> byEpg[p.epgId]?.firstOrNull()?.let { Match(it, p) } }
            .distinctBy { it.programme!!.title to it.programme.start }
        val events = visible.filter { it.isEvent && it.name.contains(word, true) }.map { Match(it, null) }
        return events + shows
    }

    fun findChannels(text: String): List<Channel> {
        val words = text.trim().split(' ').map(Names::fold).filter { it.isNotEmpty() }.ifEmpty { return emptyList() }
        val whole = Names.fold(text)
        return visible.mapNotNull { c ->
            val f = Names.fold(c.name)
            if (words.all { it in f }) c to (if (f == whole) 0 else if (f.startsWith(whole)) 1 else 2) else null
        }.sortedBy { it.second }.map { it.first }.take(60)
    }

    /** Games on right now: the viewer's own and best-known channels first, then event channels that are live. */
    fun sportNow(): List<Match> {
        val t = clock(); val v = visible
        val onChannels = v.asSequence().filter { it.topic == Topic.SPORTS }
            .mapNotNull { c -> nowOn(c, t)?.takeIf { isGame(it.title) }?.let { Match(c, it) } }.distinctBy { it.programme!!.title }.take(16).toList()
        return onChannels + v.filter { it.isEvent && it.liveAt(t) }.sortedBy { c -> prefs.places.indexOf(c.place).let { if (it < 0) 9 else it } }.take(24 - onChannels.size)
            .map { Match(it, null) }
    }

    /** The wide picture behind a movie or show. The provider only tells it one title at a time, so it's kept once known. */
    suspend fun backdrop(t: Title): String {
        if (t.backdrop.isNotEmpty()) return t.backdrop
        val x = api ?: return ""
        val key = "wide:${t.kind}:${t.key}"
        return io {
            db.cover(key)?.takeIf { clock() - it.second < 30 * 24 * HOUR }?.first ?: try {
                val id = db.sources(t.kind, t.key).firstOrNull()?.id ?: return@io ""
                val url = if (t.kind == Kind.MOVIE) x.movie(id).backdrop else x.show(id).backdrop
                // Without a wide picture the provider repeats the poster, which would be cut to a strip.
                (if (url.substringAfterLast('/') == t.poster.substringAfterLast('/')) "" else url).also { db.saveCover(key, it, clock()) }
            } catch (e: ProviderError) { Log.d("Dial", "No wide picture: ${e.say}"); "" }
        }
    }

    companion object {
        private val i = RegexOption.IGNORE_CASE
        private val pair = Regex("\\S (vs?\\.?|@|at) \\S", i)
        private val sport = Regex("\\b(hockey|basketball|football|baseball|soccer|curling|tennis|golf|rugby|cricket|lacrosse|volleyball)\\s*$", i)
        private val meet = Regex("\\b(grand prix|qualifying|playoffs?|semi-?finals?|quarter-?finals?|world (cup|juniors|championships?)|ufc (\\d+|fight night)|wwe (raw|smackdown)|pga tour|monday night raw|smackdown|stanley cup|super bowl|grey cup|brier|scotties)\\b", i)
        private val notGame = Regex("sportscentre|central\\b|highlights?|classics?|replay|tonight|talk|\\bshow\\b|rewind|best of|countdown|recap|poker|pre-?game|post-?game|magazine|documentary|season in review|preview|encore", i)
        fun isGame(title: String) = (pair.containsMatchIn(title) || sport.containsMatchIn(title) || meet.containsMatchIn(title)) && !notGame.containsMatchIn(title)
    }
}
