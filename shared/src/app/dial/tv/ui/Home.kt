package app.dial.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.core.Topic
import app.dial.tv.data.Kind
import app.dial.tv.data.Match
import app.dial.tv.data.NowItem
import app.dial.tv.data.Sort
import app.dial.tv.data.Title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A titled row of cards; [hero] is one wide thing in place of the row. */
private class Strip(val id: String, val title: String, val keys: List<String>, val hero: (@Composable (FocusRequester, () -> Unit) -> Unit)? = null, val card: @Composable (Int, FocusRequester?, () -> Unit) -> Unit = { _, _, _ -> })

/** A stack of titled rows that remembers where you were in each one, and where on the page. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Strips(page: String, strips: List<Strip>, header: @Composable () -> Unit) {
    val ui = LocalUi.current; val refocus = LocalRefocus.current; val focus = remember { FocusRequester() }
    val saved = ui.spot[page]?.split('\n')
    val row = strips.firstOrNull { it.id == saved?.get(0) } ?: strips.firstOrNull()
    var lastRow by remember { mutableStateOf(row?.id) }
    val spots = remember { mutableStateMapOf<String, String>().also { m -> saved?.let { if (it.size == 2) m[it[0]] = it[1] } } }
    val kept = remember { Pointing.on && page in ui.places }; val down = rememberPlace(page)
    // The row you were on can go (the last game ended, the last favourite was removed): carry on from the top one.
    val gone = strips.none { it.id == lastRow }
    if (gone && strips.isNotEmpty()) lastRow = strips[0].id
    LaunchedEffect(refocus, strips.isEmpty(), lastRow.takeIf { gone }) { if (ui.panel == null && strips.isNotEmpty()) { val i = strips.indexOfFirst { it.id == lastRow }; if (i > 0 && !kept) down.show(i + 1); focus.grab() } }
    val lead = with(LocalDensity.current) { 20.dp.toPx() }
    // Far enough down for the row above to keep its name.
    val rest = with(LocalDensity.current) { 227.dp.toPx() }
    val pivot = remember(rest) { Pivot(0f, rest, down).also { it.top = strips.firstOrNull { s -> s.id == lastRow }?.hero != null } }
    // Back, further down: to the top first, and only then out of the app.
    val asked = remember { ui.toTop }
    LaunchedEffect(ui.toTop) {
        if (ui.toTop == asked || strips.isEmpty()) return@LaunchedEffect
        ui.spot.remove(page); lastRow = strips[0].id; pivot.top = strips[0].hero != null
        down.scrollToItem(0); withFrameNanos { }; focus.grab()
    }
    fun on(s: Strip) { lastRow = s.id; ui.deep = s.id != strips.firstOrNull()?.id }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
        LazyColumn(Modifier.fillMaxSize(), down, contentPadding = PaddingValues(bottom = 60.dp)) {
            item("top") { header() }
            itemsIndexed(strips, { _, s -> s.id }) { _, s ->
                val at = s.keys.indexOf(spots[s.id]).coerceAtLeast(0)
                val entry = remember { FocusRequester() }
                if (s.hero != null) s.hero(if (s.id == lastRow) focus else entry) { pivot.top = true; on(s); ui.spot[page] = "${s.id}\n" }
                else Column {
                    Txt(s.title, Modifier.padding(start = 20.dp, top = 22.dp, bottom = 12.dp), Type.heading)
                    Pivoted(0f, lead) {
                        SideRow(Modifier.fillMaxWidth().focusProperties { onEnter = { runCatching { entry.requestFocus() } } }.focusGroup(), rememberLazyListState((at - 1).coerceAtLeast(0)), contentPadding = PaddingValues(start = 20.dp, end = edgeX), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            itemsIndexed(s.keys, { _, k -> k }) { i, k -> s.card(i, if (i == at) (if (s.id == lastRow) focus else entry) else null) { pivot.top = false; spots[s.id] = k; on(s); ui.spot[page] = "${s.id}\n$k" } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomePage() {
    val ui = LocalUi.current; val lib = ui.lib
    LaunchedEffect(lib.now / 180_000, lib.guideVersion, lib.channels, lib.hidden, lib.titlesVersion) { lib.lookAround() }
    val follows = remember { mutableStateMapOf<String, List<Match>>() }
    LaunchedEffect(lib.follows, lib.guideVersion, lib.channels) { for (w in lib.follows) follows[w] = lib.matches(w) }
    var fresh by remember { mutableStateOf<Pair<List<Title>, List<Title>>>(emptyList<Title>() to emptyList()) }
    LaunchedEffect(lib.titlesVersion) { fresh = withContext(Dispatchers.IO) { newest(ui, Kind.MOVIE) to newest(ui, Kind.SHOW) } }

    fun channels(id: String, title: String, list: List<Channel>) = Strip(id, title, list.map { it.key }) { i, f, on -> list.getOrNull(i)?.let { c -> NowCard(c, lib.nowOn(c), f, on, lead = false, from = id) { ui.watch(c, list) } } }
    fun items(id: String, title: String, all: List<NowItem>): Strip? {
        val list = all.filter { x -> x.channel.key !in lib.hidden && if (x.programme == null) !x.channel.over(lib.now) else lib.now < x.programme.stop }.distinctBy { it.channel.key + it.programme?.start }
        return if (list.isEmpty()) null else Strip(id, title, list.map { it.channel.key + it.programme?.start }) { i, f, on ->
            list.getOrNull(i)?.let { x -> val p = x.programme; NowCard(x.channel, p, f, on) { if (p == null || lib.clock() >= p.start) ui.watch(x.channel, list.map { it.channel }.distinct()) else ui.programme(x.channel, p, listOf(x.channel)) } }
        }
    }
    fun titles(id: String, title: String, list: List<Title>) = Strip(id, title, list.map { it.kind.name + it.key }) { i, f, on -> list.getOrNull(i)?.let { t -> Poster(t, f, on) } }

    val on = lib.onNow
    val strips = buildList {
        val picks = on?.picks.orEmpty().filter { it.channel.key !in lib.hidden }.let { l -> l.filter { it.programme == null || lib.now < it.programme.stop }.ifEmpty { l } }
        if (picks.isNotEmpty()) add(Strip("now", "", emptyList(), hero = { f, seen -> Featured(picks, f, seen) }))
        val c = lib.continuing
        if (c.isNotEmpty()) add(Strip("continue", "Continue watching", c.map { it.kind.name + it.titleKey }) { i, f, seen ->
            c.getOrNull(i)?.let { p -> PictureCard(p.poster, p.name, 132.dp, 198.dp, { ui.resume(p) }, under = if (p.kind == Kind.SHOW) "Season ${p.season}, ep. ${p.episode}" else "${runtime(((p.duration - p.position) / 60_000).toInt())} left", progress = if (p.done) 0f else p.fraction, focus = f, onLong = { ui.progressMenu(p) }, onFocus = { if (it) seen() }) }
        })
        val favs = lib.favs.mapNotNull(lib.byKey::get)
        if (favs.isNotEmpty()) add(channels("fav", "Your channels", favs))
        for (p in lib.chosen) add(channels("pack:${p.id}", p.name, p.channels))
        if (favs.isEmpty() && lib.chosen.isEmpty()) {
            val near = lib.visible.filter { it.topic == Topic.LOCAL && it.inRegion }.ifEmpty { lib.visible.take(12) }
            if (near.isNotEmpty()) add(Strip("near", if (near[0].inRegion) "Stations near you" else "Start here", listOf("pick") + near.map { it.key }) { i, f, seen ->
                if (i == 0) PickCard(f, seen) else near.getOrNull(i - 1)?.let { x -> NowCard(x, lib.nowOn(x), f, seen, lead = false) { ui.watch(x, near) } }
            })
        }
        for (w in lib.follows) follows[w]?.let { l -> items("follow:$w", w, l.map { NowItem(it.channel, it.programme) }) }?.let(::add)
        items("movies-now", "Movies on now", on?.movies.orEmpty())?.let(::add)
        items("games", "Games on now", on?.sports.orEmpty())?.let(::add)
        items("kids", "For the kids", on?.kids.orEmpty())?.let(::add)
        val recent = lib.recents.mapNotNull(lib.byKey::get).filter { it.key !in lib.hidden }
        if (recent.size > 1) add(channels("recent", "Recently watched", recent))
        if (lib.favTitles.isNotEmpty()) add(titles("list", "My list", lib.favTitles))
        if (fresh.first.isNotEmpty()) add(titles("movies", "New movies", fresh.first))
        if (fresh.second.isNotEmpty()) add(titles("shows", "New shows", fresh.second))
    }
    Strips("home", strips) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = edgeX, top = edgeY), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val t = at(lib.now)
            Txt(if (t.hour in 5..11) "Good morning" else if (t.hour in 12..16) "Good afternoon" else "Good evening", style = Type.display)
            StatusLine()
        }
    }
}

/** Stands at the front of the row until there are favourites. */
@Composable
private fun PickCard(focus: FocusRequester?, onFocus: () -> Unit) {
    val ui = LocalUi.current
    Pressable({ ui.open(Page.Favourites) }, Modifier.size(216.dp, 118.dp), rest = Ink.raised, focus = focus, grow = 1.04f, label = "Pick your channels", onFocus = { if (it) onFocus() }) { focused ->
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Glyph(Icons2.Star, size = 22.dp, tint = if (focused) Ink.page else Ink.live)
            Spacer(Modifier.weight(1f))
            Txt("Pick your channels", style = Type.item)
            Soft("Ready-made lists, or one by one.", Modifier.padding(top = 2.dp), lines = 2)
        }
    }
}

internal fun newest(ui: Ui, k: Kind): List<Title> {
    val shelf = (if (k == Kind.MOVIE) ui.lib.movieShelves else ui.lib.showShelves).firstOrNull { it.name.contains("new release", true) }
    return ui.lib.db.titles(k, shelf?.id, Sort.NEWEST, 24)
}

@Composable
fun Poster(t: Title, focus: FocusRequester?, onFocus: () -> Unit, width: Dp = 132.dp) {
    val ui = LocalUi.current
    PictureCard(t.poster, t.name, width, width * 1.5f, { ui.open(Page.Details(t)) }, under = facts(if (t.year > 0) "${t.year}" else null, if (t.height >= 2160) "4K" else null), focus = focus, onLong = { ui.titleMenu(t) }, onFocus = { if (it) onFocus() })
}
