package app.dial.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import app.dial.tv.core.Channel
import app.dial.tv.core.Names
import app.dial.tv.core.Pack
import app.dial.tv.core.Places
import app.dial.tv.core.Quality
import app.dial.tv.core.Topic
import app.dial.tv.data.Episode
import app.dial.tv.data.Kind
import app.dial.tv.data.Library
import app.dial.tv.data.Programme
import app.dial.tv.data.Progress
import app.dial.tv.data.ProviderError
import app.dial.tv.data.Shelf
import app.dial.tv.data.Title
import app.dial.tv.player.Item
import app.dial.tv.player.Playback
import app.dial.tv.player.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalUi = staticCompositionLocalOf<Ui> { error("no Ui") }

enum class Tab(val label: String) { SEARCH("Search"), HOME("Home"), LIVE("Live TV"), GUIDE("Guide"), MOVIES("Movies"), SHOWS("Shows"), SETTINGS("Settings") }

sealed interface Page {
    data class Details(val title: Title) : Page
    data class Wall(val kind: Kind, val shelf: Shelf?) : Page
    data object Favourites : Page
    data object Remote : Page
}

class Choice(val label: String, val detail: String = "", val chosen: Boolean = false, val danger: Boolean = false, val icon: ImageVector? = null, val stay: Boolean = false, val act: () -> Unit)

/** The one panel used for every menu, picker and question. [start] is the row focus lands on. */
class Panel(val title: String, val say: String = "", val choices: List<Choice>, val start: Int = choices.indexOfFirst { it.chosen }.coerceAtLeast(0), val closesIn: Long = 0, val pin: ((String) -> String?)? = null)

val Channel.shown: String get() = name
/** The second line of a channel: for an event, when it is and where it's from. */
fun Channel.under(now: Long): String = if (isEvent) facts(whenIs(this, now), slot) else slot
/** What stands in for a missing logo: an event's slot ("NHL PPV 01") says more than the teams' initials. */
val Channel.mark: String get() = if (isEvent && slot.isNotEmpty()) slot else name

/** A row in the left column of Live TV and the guide. */
data class Group(val id: String, val label: String, val section: String = "")

/** Where the viewer is and what they can do from there. Outlives any one screen so coming back lands on the same spot. */
class Ui(val lib: Library, val play: Playback, val scope: CoroutineScope, val openLink: (String) -> Boolean = { false }, val homeAddress: () -> String? = { null }) {
    var tab by mutableStateOf(if (lib.prefs.startOnLastChannel) Tab.LIVE else Tab.HOME)
    val pages = mutableStateListOf<Page>()
    var panel: Panel? by mutableStateOf(null); private set
    var notice: String? by mutableStateOf(null); private set
    var preview: Rect? by mutableStateOf(null)
    /** How much of the bottom of the picture the player's bar covers, in pixels. */
    var bar by mutableStateOf(0)
    /** Asks the page to take focus back at the spot it remembers. */
    var refocus by mutableStateOf(0)
    /** The side menu is open. */
    var menu by mutableStateOf(false)
    /** Home is scrolled away from its top row. */
    var deep = false
    /** Asks Home to go back to its top. */
    var toTop by mutableStateOf(0); private set
    /** Goes up each time the app comes back on screen, and [visit] each time it starts over. */
    var awake by mutableStateOf(0); private set
    var visit by mutableStateOf(0); private set
    private var noticeId = 0
    /** What had focus before a panel opened, so closing it puts you back there. Null sends you to the page's own spot. */
    var returnTo: FocusRequester? = null
    /** From the moment a panel closes until focus is back: what Android focuses in between isn't where the viewer was. */
    var closing = false

    // Remembered places, so Back never drops the viewer at the top of a list.
    var group by mutableStateOf("")
    val channelIn = mutableStateMapOf<String, String>()
    /** The channel on the big card on Home; it stays put while the viewer is looking at it. */
    var pick by mutableStateOf("")
    var inChannels by mutableStateOf(false)
    /** How far each page was scrolled when it was left. */
    val places = HashMap<String, Pair<Int, Int>>()
    var window: Screen? = null
    val spot = HashMap<String, String>()
    var query by mutableStateOf("")
    /** The last answers and what was asked, so coming back from one shows them at once. */
    internal var found by mutableStateOf<Results?>(null)
    internal var asked by mutableStateOf("")

    /** What Up and Down step through in full screen: the list the channel was opened from. */
    var zap: List<String> by mutableStateOf(emptyList()); private set
    var before: String? = null; private set

    fun hush() { notice = null }
    fun say(text: String) { val id = ++noticeId; notice = text; scope.launch { delay(4200); if (noticeId == id) notice = null } }
    fun ask(p: Panel?) {
        val shut = p == null && panel != null
        panel = p
        // Focus goes back before the panel leaves the screen, or Android hands it to the side menu for a moment.
        if (shut) { closing = true; runCatching { returnTo?.requestFocus() } }
    }

    fun go(t: Tab) { if (t != tab || pages.isNotEmpty()) { pages.lastOrNull()?.let(::closed); pages.clear(); if (t != Tab.LIVE) leaveVideo(); tab = t } }
    fun open(p: Page) { leaveVideo(); pages += p }
    /** The app is on screen again. After a long time away it opens as new: nobody remembers which menu they left open two days ago. */
    fun returned(away: Long) {
        if (away > 30 * 60_000L && !play.fullScreen) {
            panel = null; notice = null; pages.clear(); if (lib.signedIn) welcome(); spot.clear(); places.clear(); pick = ""; inChannels = false; query = ""; found = null; asked = ""; deep = false
            if (play.item != null) play.stop()
            tab = if (lib.prefs.startOnLastChannel) Tab.LIVE else Tab.HOME; visit++
        }
        awake++; refocus++
    }
    private fun leaveVideo() { if (!play.fullScreen && play.item != null) play.stop() }

    /** The first time in: pick a few channels, then one look at the remote. Each comes back until it has been closed once. */
    fun welcome() {
        val p = lib.prefs
        if (!p.seenRemote && byRemote) pages += Page.Remote
        if (!p.seenPick && lib.favs.isEmpty() && lib.prefs.packs.isEmpty()) pages += Page.Favourites
    }

    private fun closed(p: Page) { if (p == Page.Remote) lib.prefs.seenRemote = true; if (p == Page.Favourites) lib.prefs.seenPick = true }

    /** True when Back did something inside the app. */
    fun back(): Boolean {
        when {
            panel != null -> ask(null)
            play.fullScreen -> exitFull()
            menu -> { menu = false; refocus++ }
            pages.isNotEmpty() -> closed(pages.removeAt(pages.lastIndex))
            tab == Tab.LIVE && inChannels -> inChannels = false
            tab != Tab.HOME -> go(Tab.HOME)
            deep -> { deep = false; toTop++ }
            else -> return false
        }
        return true
    }

    fun exitFull() {
        val c = play.channel
        // Autoplay may have moved on: the show's page opens at the episode that was on last.
        (play.item as? Item.Show)?.let { val k = "details:${it.title.key}"; if (k in spot) spot[k] = "${it.index}" }
        play.full(false)
        if (tab == Tab.LIVE && pages.isEmpty() && c != null && play.isLive) {
            // Surfing in full screen may have moved on: the list follows, and the picture carries on in the corner.
            if (c.key in channelsIn(group).map { it.key }) channelIn[group] = c.key
            inChannels = true
            if (!lib.prefs.preview) play.stop()
        } else play.stop()
    }

    // ---- Live ----

    fun groups(): List<Group> {
        val v = lib.visible
        val out = ArrayList<Group>()
        out += Group("fav", "Favourites"); for (p in lib.chosen) out += Group("pack:${p.id}", p.name); if (lib.recents.isNotEmpty()) out += Group("recent", "Recently watched")
        val topics = v.map { it.topic }.toSet()
        for (t in Topic.entries) if (t in topics) out += Group("topic:${t.name}", t.label)
        for (p in lib.prefs.places) if (v.any { it.place == p }) out += Group("place:$p", if (p == Places.ANY) "Everything else" else Places.named(p), "Countries")
        return out
    }

    fun channelsIn(id: String): List<Channel> = when {
        id == "fav" -> lib.favs.mapNotNull(lib.byKey::get)
        id == "recent" -> lib.recents.mapNotNull(lib.byKey::get)
        id.startsWith("pack:") -> lib.packs.firstOrNull { it.id == id.substring(5) }?.channels.orEmpty()
        id == "topic:EVENTS" -> { val t = lib.clock(); lib.visible.filter { it.isEvent }.sortedWith(compareBy({ if (it.liveAt(t)) 0 else if (it.starts > 0) 1 else 2 }, { it.starts })) }
        // "Local" means here: another country's town stations are under that country.
        id == "topic:LOCAL" -> lib.visible.filter { it.topic == Topic.LOCAL }.let { l -> l.filter { it.place == lib.prefs.places.firstOrNull() }.ifEmpty { l } }
        id.startsWith("topic:") -> lib.visible.filter { it.topic.name == id.substring(6) }
        id.startsWith("place:") -> lib.visible.filter { it.place == id.substring(6) }
        else -> lib.visible
    }

    /** Favourites once there are some, or the first ready-made list; until then, the stations from around here. */
    fun firstGroup(): String = if (lib.favs.isNotEmpty()) "fav" else groups().let { g -> (g.firstOrNull { it.id.startsWith("pack:") } ?: g.firstOrNull { it.id == "topic:LOCAL" } ?: g.firstOrNull { it.id.startsWith("topic:") } ?: g.first()).id }

    fun watch(c: Channel, from: List<Channel> = emptyList()) {
        remember(c)
        zap = from.map { it.key }.ifEmpty { lib.visible.filter { it.topic == c.topic }.map { it.key } }.let { if (c.key in it) it else listOf(c.key) + it }
        play.live(c); play.full(true)
    }
    private fun remember(next: Channel) { val now = play.channel?.key; if (play.fullScreen && now != null && now != next.key) before = now }

    fun step(by: Int) {
        if (zap.isEmpty()) return
        val i = zap.indexOf(play.channel?.key).coerceAtLeast(0)
        // Skips channels hidden or removed since the list was opened.
        for (n in 1..zap.size) lib.byKey[zap[Math.floorMod(i + by * n, zap.size)]]?.takeIf { it.key !in lib.hidden }?.let { remember(it); play.live(it, settle = 350); return }
    }
    fun switchTo(c: Channel) { remember(c); if (c.key !in zap) zap = lib.visible.map { it.key }; play.live(c) }
    fun lastChannel() { val c = before?.let(lib.byKey::get) ?: lib.recents.getOrNull(1)?.let(lib.byKey::get); if (c == null) say("No earlier channel yet.") else switchTo(c) }
    fun byNumber(n: Int) { val c = lib.numbered(n); if (c == null) say("There's no channel $n.") else switchTo(c) }

    /** What's in a ready-made list, and what can be done with it. */
    fun packMenu(p: Pack) {
        val on = p.id in lib.prefs.packs; val gone = lib.prefs.packsOut.filter { it.startsWith(p.id + "/") }
        ask(Panel(p.name, p.channels.joinToString(", ") { it.name }, buildList {
            add(Choice(if (on) "Take it off Home and Live TV" else "Show it on Home and in Live TV", icon = if (on) Icons2.Hide else Icons2.Check) { lib.togglePack(p) })
            if (p.channels.any { !lib.isFav(it) }) add(Choice("Make them all favourites", count(p.channels.size, "channel") + " in one go", icon = Icons2.Star) { lib.favAll(p); say("All of ${p.name} is in your favourites.") })
            if (gone.isNotEmpty()) add(Choice("Put back what was taken out", count(gone.size, "channel"), icon = Icons2.Restart) { lib.prefs.packsOut -= gone.toSet(); say("${p.name} is complete again.") })
        }))
    }
    private fun takeOut(id: String, c: Channel) {
        val name = lib.packs.firstOrNull { it.id == id }?.name ?: return
        lib.takeOut(id, c, true)
        ask(Panel("${c.name} is out of $name", "It's still in every other list.", listOf(Choice("Done") {}, Choice("Undo") { lib.takeOut(id, c, false) }), closesIn = 8000))
    }

    /** [from] is the list it was opened in: "fav", "pack:ca.sports"… */
    fun channelMenu(c: Channel, from: String = "") {
        val fav = lib.isFav(c); val inFavs = from == "fav"
        ask(Panel(c.name, facts(Places.named(c.place), count(c.sources.size, "stream")), buildList {
            add(Choice(if (fav) "Remove from favourites" else "Add to favourites", icon = if (fav) Icons2.StarOff else Icons2.Star) { lib.toggleFav(c); say(if (fav) "${c.name} is no longer a favourite." else "${c.name} is now a favourite.") })
            if (inFavs && lib.favs.size > 1) add(Choice("Move in favourites", "Place it higher or lower", icon = Icons2.Move, stay = true) { moveFav(c) })
            if (from.startsWith("pack:")) lib.packs.firstOrNull { it.id == from.substring(5) }?.let { p -> add(Choice("Take out of ${p.name}", icon = Icons2.Hide, stay = true) { takeOut(p.id, c) }) }
            if (c.sources.size > 1) add(Choice("Choose a stream", streamNow(c), icon = Icons2.Streams, stay = true) { streams(c) })
            lib.nowOn(c)?.let { p -> if (lib.replayDays(c) > 0) add(Choice("Start over", p.title, icon = Icons2.Restart) { zapTo(c); play.catchUp(c, p); play.full(true) }) }
            add(Choice("Hide this channel", icon = Icons2.Hide, stay = true) { hide(c) })
        }))
    }
    private fun zapTo(c: Channel) { zap = listOf(c.key) }
    private fun hide(c: Channel) {
        lib.hide(c.key, true)
        ask(Panel("${c.name} is hidden", "It won't show in any list. You can bring hidden channels back in Settings.", listOf(Choice("Done") {}, Choice("Undo") { lib.hide(c.key, false) }), closesIn = 8000))
    }
    private fun moveFav(c: Channel, at: Int = 1) {
        val i = lib.favs.indexOf(c.key) + 1
        ask(Panel("Move ${c.name}", "Now number $i of ${lib.favs.size} in your favourites.", listOf(
            Choice("Move up", stay = true) { lib.moveFav(c, -1); moveFav(c, 0) }, Choice("Move down", stay = true) { lib.moveFav(c, 1); moveFav(c, 1) }, Choice("Done") {}), start = at))
    }

    private fun streamNow(c: Channel) = if (lib.pinnedSource(c) == null) "Automatic: ${describe(lib.ranked(c)[0])}" else describe(lib.ranked(c)[0])
    fun describe(s: app.dial.tv.core.Source): String {
        val failed = lib.clock() - s.failedAt < 6 * 3600_000L
        return facts(Quality.label(s.height).ifEmpty { "Quality unknown" } + if (s.quality.fps >= 50) " ${s.quality.fps} fps" else "", if (s.measured > 0) "checked" else null, if (failed) "didn't work earlier" else null)
    }
    fun streams(c: Channel) {
        val pinned = lib.pinnedSource(c); val playing = play.channel?.key == c.key
        fun use(id: Int?) { if (playing && play.isLive) play.useStream(id) else lib.pin(c, id) }
        ask(Panel("Streams for ${c.name}", "Automatic uses the best one that works and moves on if it stops.",
            listOf(Choice("Automatic", chosen = pinned == null) { use(null) }) + lib.ranked(c).map { s ->
                Choice(describe(s), Names.plain(Names.splitTag(s.rawName).second) + if (playing && play.currentStream == s.streamId) "  ·  playing now" else "", chosen = pinned == s.streamId) { use(s.streamId) }
            }))
    }

    /** What OK does on a programme in the guide, for past, present and future. */
    fun programme(c: Channel, p: Programme, from: List<Channel>) {
        val now = lib.clock()
        val live = now in p.start until p.stop; val days = lib.replayDays(c); val replay = days > 0 && p.start < now && now - p.start < days * 86_400_000L
        if (live && !replay) return watch(c, from)
        val on = lib.hasReminder(c, p)
        scope.launch { val about = lib.story(p); ask(Panel(p.title, facts(c.name, day(p.start, now), span(p.start, p.stop)) + if (about.isNotEmpty()) "\n\n$about" else "", buildList {
            if (live) add(Choice("Watch live", icon = Icons2.Play) { watch(c, from) })
            if (replay) add(Choice(if (live) "Start from the beginning" else "Watch from the start", icon = Icons2.Restart) { zapTo(c); play.catchUp(c, p); play.full(true) })
            if (p.start > now) add(Choice(if (on) "Cancel the reminder" else "Remind me when it starts", if (on) "" else "While Dial is open", icon = Icons2.Bell) { lib.toggleReminder(c, p); say(if (on) "Reminder cancelled." else "You'll see a reminder here at ${clock(p.start)}.") })
            if (!live) add(Choice("Go to ${c.name}", "Live now", icon = Icons2.Live) { watch(c, from) })
        }, start = 0)) }
    }

    // ---- Movies and shows ----

    private suspend fun <T> io(f: suspend () -> T): T = withContext(Dispatchers.IO) { f() }

    fun playMovie(t: Title, startAt: Long = 0, copy: Int? = null) = scope.launch {
        val ranked = Playback.rankCopies(io { lib.db.sources(Kind.MOVIE, t.key) }, lib.prefs.titlePlaces, lib.prefs.maxHeight)
        if (ranked.isEmpty()) return@launch say("${t.name} is no longer available.")
        play.movie(t, if (copy == null) ranked else ranked.filter { it.id == copy } + ranked.filter { it.id != copy }, startAt); play.full(true)
    }
    fun playEpisode(t: Title, all: List<Episode>, i: Int, startAt: Long = 0) { play.episode(t, all, i, startAt); play.full(true) }

    /** Picks up where it stopped; a finished episode moves on to the next one. */
    fun resume(p: Progress) = scope.launch {
        val t = io { lib.db.title(p.kind, p.titleKey) } ?: return@launch say("${p.name} is no longer available.")
        if (p.kind == Kind.MOVIE) { playMovie(t, p.position, p.streamId); return@launch }
        val copies = io { lib.db.sources(Kind.SHOW, t.key) }
        val eps = try { episodes(Playback.rankCopies(copies, lib.prefs.titlePlaces, lib.prefs.maxHeight).map { it.id }) } catch (e: ProviderError) { return@launch say(e.say) }
        val i = eps.indexOfFirst { it.id == p.streamId }.takeIf { it >= 0 } ?: eps.indexOfFirst { it.season == p.season && it.number == p.episode }
        when { i < 0 -> open(Page.Details(t)); p.done && i + 1 < eps.size -> playEpisode(t, eps, i + 1); else -> playEpisode(t, eps, i, if (p.done) 0 else p.position) }
    }
    /** The first copy of a show that actually has episodes. */
    suspend fun episodes(ids: List<Int>): List<Episode> { for (id in ids) { val e = lib.api!!.show(id).episodes; if (e.isNotEmpty()) return e }; return emptyList() }

    fun titleMenu(t: Title) { val fav = lib.isFav(t); ask(Panel(t.name, facts(if (t.year > 0) "${t.year}" else null, Quality.label(t.height)), listOf(
        Choice("Open", icon = Icons2.Play) { open(Page.Details(t)) },
        Choice(if (fav) "Remove from My list" else "Add to My list", icon = if (fav) Icons2.StarOff else Icons2.Star) { lib.toggleFav(t); say(if (fav) "Removed from My list." else "${t.name} is in My list.") }))) }
    fun progressMenu(p: Progress) = ask(Panel(p.name, p.label, listOf(Choice("Carry on watching", icon = Icons2.Play) { resume(p) }, Choice("Remove from Continue watching", icon = Icons2.Hide) { lib.forget(p); say("${p.name} was removed. It will start from the beginning next time.") })))

    val nothingPlaying: Boolean get() = play.item == null || play.status == Status.IDLE
    val showingVod: Boolean get() = play.item !is Item.Live && play.item != null
}
