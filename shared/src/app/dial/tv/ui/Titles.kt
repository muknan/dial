package app.dial.tv.ui

import androidx.compose.runtime.snapshotFlow
import app.dial.tv.device.Scroller
import app.dial.tv.device.Device
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dial.tv.core.Places
import app.dial.tv.core.Quality
import app.dial.tv.data.Arrival
import app.dial.tv.data.Episode
import app.dial.tv.data.Kind
import app.dial.tv.data.MovieInfo
import app.dial.tv.data.Progress
import app.dial.tv.data.ProviderError
import app.dial.tv.data.ShowInfo
import app.dial.tv.data.Sort
import app.dial.tv.data.Title
import app.dial.tv.data.TitleSource
import app.dial.tv.player.Playback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Art fading into the page from the right, behind whatever is being read. */
@Composable
private fun Backdrop(url: String, modifier: Modifier = Modifier) = Crossfade(url, modifier, tween(350), label = "backdrop") { u ->
    Box(Modifier.fillMaxSize()) {
        if (u.isNotBlank()) {
            Art(u, "", Modifier.fillMaxSize(), titled = false)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.page, .75f to Color(0x330C0E12), 1f to Color(0x550C0E12))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xA60C0E12), .3f to Color(0x400C0E12), .6f to Color(0x550C0E12), 1f to Ink.page)))
        }
    }
}

/** The plain words for what providers call CAM or TS. */
private const val CINEMA = "Filmed in a cinema"

private fun meta(t: Title, minutes: Int = 0) = facts(if (t.year > 0) "${t.year}" else null, runtime(minutes), if (t.rating > 0) "Rated %.1f".format(t.rating) else null, if (t.height > 0) Quality.label(t.height) else null, t.genre.split(',', '/').take(3).joinToString(", ") { it.trim() })

/** Movies or shows: shelves of posters with the focused one described above them. */
@Composable
fun Shelves(kind: Kind) { val a = LocalUi.current.lib.arrival(kind); if (a == Arrival.HERE) Shelved(kind) else Unready(kind, a) }

/** Instead of the shelves while there are none: what's going on, and something to press. */
@Composable
private fun Unready(kind: Kind, a: Arrival) {
    val ui = LocalUi.current; val refocus = LocalRefocus.current; val focus = remember { FocusRequester() }
    val what = if (kind == Kind.MOVIE) "movies" else "shows"
    LaunchedEffect(refocus, a) { if (ui.panel == null) focus.grab() }
    Row(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY)) {
        Column(Modifier.weight(1f)) {
            Txt(if (kind == Kind.MOVIE) "Movies" else "Shows", style = Type.display)
            Empty(
                when (a) { Arrival.COMING -> "Your $what are on the way"; Arrival.MISSED -> "Your $what didn't arrive"; else -> "No $what here" },
                when (a) { Arrival.COMING -> "The first time can take a minute or two. Live TV is ready now."; Arrival.MISSED -> "Your provider didn't send them. Dial tries again by itself every few minutes."; else -> "Your provider has none for the countries you picked." },
                Modifier.padding(top = 40.dp),
            ) {
                // The same button stays in place while it tries: one that turned into another would take a press meant for the first.
                if (a == Arrival.MISSED || kind in ui.lib.prefs.missed) Btn(if (a == Arrival.COMING) "Trying again…" else "Try again", { ui.lib.getMissed() }, busy = a == Arrival.COMING, focus = focus) else Btn("Live TV", { ui.go(Tab.LIVE) }, icon = Icons2.Live, focus = focus)
            }
        }
        StatusLine()
    }
}

@Composable
private fun Shelved(kind: Kind) {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val shelves = if (kind == Kind.MOVIE) lib.movieShelves else lib.showShelves
    val page = kind.name; val focus = remember { FocusRequester() }
    val saved = ui.spot[page]?.split('\n')
    var shelfAt by remember { mutableStateOf(saved?.get(0) ?: "top") }
    var lost by remember { mutableIntStateOf(0) }
    // The shelf may have left the provider's list since (Christmas does, every January): the top of the page takes over.
    val gone = shelfAt != "top" && shelves.none { it.id == shelfAt }
    if (gone) shelfAt = "top"
    val spots = remember { mutableStateMapOf<String, String>().also { m -> saved?.let { m[it[0]] = it.getOrElse(1) { "" } } } }
    // Under a mouse the page keeps its own name: a header that changed and grew would push the shelves around.
    var focused by remember { mutableStateOf<Title?>(null) }; val lit = focused.takeIf { !Pointing.on }
    var settled by remember { mutableStateOf<Title?>(null) }
    LaunchedEffect(lit) { delay(250); settled = lit }
    val kept = remember { Pointing.on && page in ui.places }; val down = rememberPlace(page)
    // Every shelf is read when the page opens, nearest first: a shelf still empty when Up reaches it would be skipped.
    val rows = remember { mutableStateMapOf<String, List<Title>>() }
    LaunchedEffect(shelves, lib.titlesVersion) {
        val here = shelves.indexOfFirst { it.id == shelfAt }.coerceAtLeast(0)
        for ((_, s) in shelves.withIndex().sortedBy { abs(it.index - here) }) {
            val new = withContext(Dispatchers.IO) { lib.db.titles(kind, s.id, Sort.NEWEST, 30) }; val key = spots[s.id]
            // The poster the remote is on has left the shelf: its first one takes over.
            val left = s.id == shelfAt && !ui.menu && key != null && key != "more" && rows[s.id]?.any { it.key == key } == true && new.none { it.key == key }
            rows[s.id] = new; if (left) lost++
        }
    }
    val total by produceState(0, lib.titlesVersion) { value = withContext(Dispatchers.IO) { lib.db.count(kind) } }
    if (gone) SideEffect { lost++ }
    LaunchedEffect(refocus, lost) { if (ui.panel == null) { if (!kept || lost > 0) down.scrollToItem(shelves.indexOfFirst { it.id == shelfAt } + 1); focus.grab() } }
    val lead = with(LocalDensity.current) { 20.dp.toPx() }

    Box(Modifier.fillMaxSize()) {
        Backdrop(settled?.let { it.backdrop.ifBlank { it.poster } }.orEmpty(), Modifier.align(Alignment.TopEnd).width(600.dp).height(300.dp))
        Column(Modifier.fillMaxSize()) {
            // Room for a description only while there is one.
            val tall by animateDpAsState(if (Pointing.on || lit == null && shelfAt == "top") 118.dp else 176.dp, tween(220), label = "header")
            Row(Modifier.fillMaxWidth().height(tall).padding(start = 20.dp, end = edgeX, top = edgeY)) {
                val t = lit
                Column(Modifier.weight(1f)) {
                    Txt(t?.name ?: if (kind == Kind.MOVIE) "Movies" else "Shows", Modifier.width(560.dp), Type.display, lines = 2)
                    Txt(if (t == null) count(total, "title") + " across ${count(shelves.size, "shelf", "shelves")}" else meta(t), Modifier.padding(top = 5.dp), Type.body, Ink.soft)
                    if (t != null && t.plot.isNotBlank()) Txt(t.plot, Modifier.padding(top = 6.dp).width(520.dp), Type.small, Ink.soft, lines = 2)
                }
                StatusLine()
            }
            // The shelf's name stays in full view above its posters.
            Pivoted(0f, with(LocalDensity.current) { 42.dp.toPx() }) {
                LazyColumn(Modifier.fillMaxSize(), down, contentPadding = PaddingValues(bottom = 200.dp)) {
                    item("top") {
                        Row(Modifier.padding(start = 20.dp).focusGroup(), Arrangement.spacedBy(10.dp)) {
                            Btn(if (kind == Kind.MOVIE) "All movies" else "All shows", { ui.open(Page.Wall(kind, null)) }, icon = if (kind == Kind.MOVIE) Icons2.Movies else Icons2.Shows, focus = if (shelfAt == "top") focus else null, onFocus = { if (it) { focused = null; shelfAt = "top"; ui.spot[page] = "top" } })
                            Btn("Jump to a shelf", { ui.ask(Panel("Shelves", choices = shelves.map { s -> Choice(s.name, count(s.count, "title")) { shelfAt = s.id; spots.remove(s.id); ui.returnTo = null } })) }, icon = Icons2.Move, onFocus = { if (it) focused = null })
                        }
                    }
                    itemsIndexed(shelves, { _, s -> s.id }) { _, s ->
                        val entry = remember { FocusRequester() }
                        val list = rows[s.id]
                        val at = list?.indexOfFirst { it.key == spots[s.id] }?.let { if (it < 0 && spots[s.id] == "more") list.size else it }?.coerceAtLeast(0) ?: 0
                        Column {
                            Txt(s.name, Modifier.padding(start = 20.dp, top = 20.dp, bottom = 11.dp), Type.heading)
                            if (list == null) Box(Modifier.height(262.dp)) else Pivoted(0f, lead) {
                                SideRow(Modifier.fillMaxWidth().height(262.dp).focusProperties { onEnter = { runCatching { entry.requestFocus() } } }.focusGroup(), rememberLazyListState((at - 1).coerceAtLeast(0)), contentPadding = PaddingValues(start = 20.dp, end = edgeX), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    itemsIndexed(list, { _, t -> t.key }) { i, t -> Poster(t, if (i == at) (if (s.id == shelfAt) focus else entry) else null, { focused = t; shelfAt = s.id; spots[s.id] = t.key; ui.spot[page] = "${s.id}\n${t.key}" }) }
                                    if (s.count > list.size) item("more") {
                                        Pressable({ ui.open(Page.Wall(kind, s)) }, Modifier.size(132.dp, 198.dp), rest = Ink.sheet, focus = if (at == list.size) (if (s.id == shelfAt) focus else entry) else null, grow = 1.05f, onFocus = { if (it) { shelfAt = s.id; spots[s.id] = "more"; ui.spot[page] = "${s.id}\nmore" } }) {
                                            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Txt("See all", style = Type.item); Soft(count(s.count, "title")) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Every title on a shelf, or all of them, sorted the way you want. Loads as you go. */
@Composable
fun Wall(kind: Kind, shelf: app.dial.tv.data.Shelf?) {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val id = "wall:${kind.name}:${shelf?.id}"; val focus = remember { FocusRequester() }
    var sort by remember { mutableStateOf(Sort.entries.firstOrNull { it.name == ui.spot["$id:sort"] } ?: Sort.NEWEST) }
    val titles = remember { mutableStateListOf<Title>() }
    var seen by remember { mutableIntStateOf(0) }; var ended by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(ui.spot[id]) }
    val grid = rememberLazyGridState()
    val total by produceState(shelf?.count ?: 0) { if (shelf == null) value = withContext(Dispatchers.IO) { lib.db.count(kind) } }
    LaunchedEffect(sort, lib.titlesVersion) { titles.clear(); ended = false; seen = 0 }
    LaunchedEffect(seen, sort, titles.isEmpty()) {
        while (!ended && titles.size < seen + 60) { val more = withContext(Dispatchers.IO) { lib.db.titles(kind, shelf?.id, sort, 90, titles.size) }; val known = titles.mapTo(HashSet()) { it.key }; titles += more.filter { it.key !in known }; if (more.size < 90) ended = true }
        val want = target?.toIntOrNull() ?: 0
        if (want >= titles.size && !ended) seen = want
    }
    val at = (target?.toIntOrNull() ?: 0).coerceAtMost((titles.size - 1).coerceAtLeast(0))
    LaunchedEffect(refocus, titles.isNotEmpty()) { if (ui.panel == null && titles.isNotEmpty()) { if (grid.layoutInfo.visibleItemsInfo.none { it.index == at }) grid.scrollToItem(at); focus.grab() } }
    if (!byRemote) LaunchedEffect(grid) { snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it > seen) seen = it } }
    Column(Modifier.fillMaxSize().padding(top = edgeY)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = edgeX, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Txt(shelf?.name ?: if (kind == Kind.MOVIE) "All movies" else "All shows", style = Type.display); Txt(count(total, "title"), style = Type.body, color = Ink.soft) }
            Btn(sort.label, { ui.ask(Panel("Sort by", choices = Sort.entries.map { s -> Choice(s.label, chosen = s == sort) { sort = s; target = null; ui.spot.remove(id); ui.spot["$id:sort"] = s.name } })) }, icon = Icons2.Move)
            Spacer(Modifier.width(24.dp)); StatusLine()
        }
        // One row starts at the top edge, so no names are left over from the row above it.
        Pivoted(0f, with(LocalDensity.current) { 8.dp.toPx() }) {
            Box { LazyVerticalGrid(if (byRemote) GridCells.Fixed(5) else GridCells.Adaptive(138.dp), Modifier.fillMaxSize().focusGroup(), grid, PaddingValues(start = 20.dp, end = edgeX, top = 8.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                gridItems(titles, { _, t -> t.key }) { i, t -> Poster(t, if (i == at) focus else null, { target = "$i"; ui.spot[id] = "$i"; if (i > seen) seen = i }, 138.dp) }
            }; Scroller(grid) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Details(t: Title) {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val play = remember { FocusRequester() }; val epFocus = remember { FocusRequester() }
    var movie by remember { mutableStateOf<MovieInfo?>(null) }; var show by remember { mutableStateOf<ShowInfo?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }; var tries by remember { mutableIntStateOf(0) }
    var copies by remember { mutableStateOf<List<TitleSource>>(emptyList()) }
    var seen by remember { mutableStateOf<List<Progress>>(emptyList()) }
    val similar by produceState(emptyList<Title>()) { delay(200); value = withContext(Dispatchers.IO) { lib.db.similar(t) } }
    LaunchedEffect(lib.continuing) { seen = withContext(Dispatchers.IO) { lib.db.progress(t.kind, t.key) } }
    LaunchedEffect(tries) {
        problem = null
        copies = Playback.rankCopies(withContext(Dispatchers.IO) { lib.db.sources(t.kind, t.key) }, lib.prefs.titlePlaces, lib.prefs.maxHeight)
        try {
            if (t.kind == Kind.MOVIE) movie = copies.firstOrNull()?.let { lib.api!!.movie(it.id) }
            else for (c in copies) { val s = lib.api!!.show(c.id); show = s; if (s.episodes.isNotEmpty()) break }
        } catch (e: ProviderError) { problem = e.say }
    }
    val episodes = show?.episodes.orEmpty()
    val last = seen.firstOrNull()
    val next: Pair<Int, Long>? = remember(episodes, seen) {
        if (episodes.isEmpty()) null else {
            val i = last?.let { l -> episodes.indexOfFirst { it.id == l.streamId }.takeIf { it >= 0 } ?: episodes.indexOfFirst { it.season == l.season && it.number == l.episode } } ?: -1
            when { i < 0 -> 0 to 0L; last!!.done -> (if (i + 1 < episodes.size) i + 1 else 0) to 0L; else -> i to last.position }
        }
    }
    var season by remember { mutableIntStateOf(0) }
    LaunchedEffect(next?.first, episodes) { if (season == 0) next?.let { season = episodes[it.first].season } }
    val seasons = remember(episodes) { episodes.map { it.season }.distinct() }
    val ready = if (t.kind == Kind.MOVIE) copies.isNotEmpty() else episodes.isNotEmpty()
    var epSpot by remember { mutableIntStateOf(-1) }
    val down = rememberLazyListState(); val pivot = remember { Pivot(.3f, list = down) }
    LaunchedEffect(refocus, ready || problem != null) { if (ui.panel == null) { val s = ui.spot["details:${t.key}"]; if (s != null && epSpot < 0) epSpot = s.toInt(); if (epSpot >= 0 && episodes.isNotEmpty()) { season = episodes[epSpot].season; down.scrollToItem(1); epFocus.grab() } else play.grab() } }

    val info = movie; val plot = (info?.plot ?: show?.plot).orEmpty().ifBlank { t.plot }
    val lead = with(LocalDensity.current) { 20.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        Backdrop((info?.backdrop ?: show?.backdrop).orEmpty().ifBlank { t.backdrop.ifBlank { t.poster } }, Modifier.align(Alignment.TopEnd).width(720.dp).height(405.dp))
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
            LazyColumn(Modifier.fillMaxSize(), down, contentPadding = PaddingValues(bottom = 60.dp)) {
                item("head") {
                    Column(Modifier.padding(start = 20.dp, end = edgeX, top = 54.dp)) {
                        Txt(t.name, Modifier.width(560.dp), Type.display, lines = 3)
                        val genre = (info?.genre ?: show?.genre).orEmpty().ifBlank { t.genre }
                        Txt(facts(meta(t.copy(year = if (t.year > 0) t.year else info?.year ?: show?.year ?: 0, genre = genre, rating = if (t.rating > 0) t.rating else info?.rating ?: 0f), info?.minutes ?: 0), CINEMA.takeIf { copies.firstOrNull()?.let { app.dial.tv.core.Names.filmedInCinema(it.rawName) } == true }), Modifier.padding(top = 8.dp), Type.body, Ink.soft)
                        Box(Modifier.padding(top = 12.dp).width(540.dp).height(90.dp)) { Txt(plot, style = Type.body, color = Ink.text, lines = 4) }
                        val cast = (info?.cast ?: show?.cast).orEmpty().ifBlank { t.cast }
                        Box(Modifier.height(34.dp)) { if (cast.isNotBlank()) Txt("With ${cast.split(',').take(4).joinToString(", ") { it.trim() }}", Modifier.width(540.dp), Type.small, Ink.soft) }
                        if (problem != null) Txt(problem!!, Modifier.padding(bottom = 10.dp), Type.small, Color(0xFFFF9A85))
                        Row(Modifier.onFocusChanged { pivot.top = it.hasFocus }.focusGroup(), Arrangement.spacedBy(10.dp)) {
                            fun on(f: Boolean) { if (f) { epSpot = -1; ui.spot.remove("details:${t.key}") } }
                            when {
                                problem != null && !ready -> Btn("Try again", { tries++ }, icon = Icons2.Restart, focus = play)
                                !ready -> Btn(if (t.kind == Kind.SHOW && show != null) "No episodes yet" else "Loading…", {}, focus = play, busy = show == null)
                                t.kind == Kind.MOVIE -> {
                                    val mid = last != null && !last.done
                                    Btn(if (mid) "Resume at ${timecode(last.position)}" else "Play", { if (mid) ui.playMovie(t, last.position, last.streamId) else ui.playMovie(t) }, icon = Icons2.Play, focus = play, main = true, onFocus = ::on)
                                    if (mid) Btn("Start over", { ui.playMovie(t) }, icon = Icons2.Restart, onFocus = ::on)
                                }
                                else -> next?.let { (i, pos) -> val e = episodes[i]; Btn((if (last == null) "Play" else if (pos > 0) "Resume" else "Play") + " season ${e.season}, episode ${e.number}", { ui.playEpisode(t, episodes, i, pos) }, icon = Icons2.Play, focus = play, main = true, onFocus = ::on) }
                            }
                            val fav = lib.isFav(t)
                            Btn(if (fav) "In My list" else "Add to My list", { lib.toggleFav(t) }, icon = if (fav) Icons2.Star else Icons2.StarOff, on = fav, onFocus = ::on)
                            val trailer = (info?.trailer ?: show?.trailer).orEmpty()
                            if (trailer.isNotEmpty()) Btn("Trailer", { if (!ui.openLink("https://www.youtube.com/watch?v=$trailer")) ui.say(if (byRemote) "The YouTube app isn't available to play this trailer." else "The trailer couldn't be opened.") }, icon = Icons2.Trailer, onFocus = ::on)
                            if (t.kind == Kind.MOVIE && copies.size > 1) Btn("Versions", { ui.ask(Panel("Versions", "The best one for this ${Device.kind} is used unless you pick another.", copies.mapIndexed { n, c -> Choice(facts(Quality.label(c.quality.height).ifEmpty { "Standard" }, if (c.place == Places.ANY) null else Places.named(c.place), CINEMA.takeIf { app.dial.tv.core.Names.filmedInCinema(c.rawName) }), app.dial.tv.core.Names.plain(c.rawName), chosen = n == 0) { ui.playMovie(t, last?.takeIf { !it.done }?.position ?: 0, c.id) } })) }, icon = Icons2.Streams, onFocus = ::on)
                        }
                    }
                }
                if (episodes.isNotEmpty()) item("episodes") {
                    Column {
                        Row(Modifier.padding(start = 20.dp, top = 28.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Txt("Episodes", style = Type.heading)
                            if (seasons.size > 1) Btn(seasonName(season), { ui.ask(Panel("Season", choices = seasons.map { s -> Choice(seasonName(s), count(episodes.count { it.season == s }, "episode"), chosen = s == season) { season = s; epSpot = -1 } })) }, icon = Icons2.Move) else Txt(seasonName(season), style = Type.body, color = Ink.soft)
                        }
                        val list = episodes.withIndex().filter { it.value.season == season }
                        val start = list.indexOfFirst { it.index == (if (epSpot >= 0) epSpot else next?.first) }.coerceAtLeast(0)
                        androidx.compose.runtime.key(season) {
                            Pivoted(0f, lead) {
                                SideRow(Modifier.fillMaxWidth().focusProperties { onEnter = { runCatching { epFocus.requestFocus() } } }.focusGroup(), rememberLazyListState((start - 1).coerceAtLeast(0)), contentPadding = PaddingValues(start = 20.dp, end = edgeX), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    itemsIndexed(list, { _, e -> e.value.id }) { n, (i, e) -> EpisodeCard(t, e, seen.firstOrNull { it.streamId == e.id }, if (n == start) epFocus else null, { epSpot = i; ui.spot["details:${t.key}"] = "$i" }) { p -> ui.playEpisode(t, episodes, i, p) } }
                                }
                            }
                        }
                    }
                }
                if (similar.isNotEmpty()) item("similar") {
                    Column {
                        Txt("More like this", Modifier.padding(start = 20.dp, top = 28.dp, bottom = 12.dp), Type.heading)
                        Pivoted(0f, lead) { SideRow(Modifier.fillMaxWidth().focusGroup(), contentPadding = PaddingValues(start = 20.dp, end = edgeX), horizontalArrangement = Arrangement.spacedBy(16.dp)) { itemsIndexed(similar, { _, x -> x.key }) { _, x -> Poster(x, null, { epSpot = -1 }) } } }
                    }
                }
            }
        }
    }
}

private fun seasonName(s: Int) = if (s == 0) "Specials" else "Season $s"

@Composable
private fun EpisodeCard(t: Title, e: Episode, p: Progress?, focus: FocusRequester?, onFocus: () -> Unit, start: (Long) -> Unit) {
    var f by remember { mutableStateOf(false) }; val ui = LocalUi.current
    val name = episodeName(e.title, t.name).ifEmpty { "Episode ${e.number}" }
    Column(Modifier.width(232.dp)) {
        Pressable({ start(p?.takeIf { !it.done }?.position ?: 0) }, Modifier.size(232.dp, 130.dp), { if (p != null) ui.ask(Panel(name, choices = listOf(Choice("Play from the start", icon = Icons2.Restart) { start(0) }, Choice("Resume at ${timecode(p.position)}", icon = Icons2.Play) { start(p.position) }))) else start(0) }, focus = focus, grow = 1.04f, label = "Episode ${e.number}, $name", onFocus = { f = it; if (it) onFocus() }) { focused ->
            Art(e.image.ifBlank { t.backdrop }, name, Modifier.fillMaxSize().clip(round), titled = false)
            Box(Modifier.fillMaxWidth().fillMaxHeight(.5f).align(Alignment.BottomStart).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))))
            Txt(if (p?.done == true) "Watched" else runtime(e.minutes), Modifier.align(Alignment.BottomEnd).padding(10.dp), Type.small, Ink.paper)
            if (p != null && !p.done) Line(p.fraction, Modifier.align(Alignment.BottomStart).padding(10.dp).width(120.dp), track = Color(0x66FFFFFF))
            Box(Modifier.fillMaxSize().ring(focused))
        }
        Txt("${e.number}. $name", Modifier.padding(top = 9.dp), Type.small, if (f) Ink.text else Ink.soft, weight = FontWeight.Medium)
        Txt(e.plot, Modifier.padding(top = 2.dp).height(34.dp), Type.small, Ink.faint, lines = 2)
        Spacer(Modifier.height(2.dp))
    }
}
