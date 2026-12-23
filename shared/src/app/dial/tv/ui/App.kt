package app.dial.tv.ui

import app.dial.tv.device.Scroller
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.data.Arrival
import app.dial.tv.data.Kind
import app.dial.tv.data.Reminder
import app.dial.tv.player.Fit
import app.dial.tv.player.Status
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Screens re-take focus when this changes: the thing that had it is gone (a hidden channel, a closed panel). */
val LocalRefocus = androidx.compose.runtime.compositionLocalOf { 0 }
/** Under a mouse or finger the menu always shows its words, so nothing has to open or slide. */
val railWidth = if (byRemote) 76.dp else 92.dp

/** Waits for the target to be on screen, then focuses it. */
suspend fun FocusRequester.grab(): Boolean {
    repeat(300) { if (runCatching { requestFocus() }.getOrDefault(false)) return true; withFrameNanos { } }
    return false
}

/** Holds the focused item a third of the way in, so there's always something to see on both sides of it. */
@OptIn(ExperimentalFoundationApi::class)
class Pivot(private val at: Float, private val lead: Float = 0f, private val list: LazyListState? = null) : BringIntoViewSpec {
    /** While true, focus keeps the very top of the page in view instead: a title shouldn't scroll away because its Play button has focus. */
    var top = false
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
        // Whatever was clicked is already in view: move only as far as it takes to show all of it.
        Pointing.on -> if (offset < 0) offset else (offset + size - containerSize).coerceIn(0f, offset)
        !top || list == null -> offset - (containerSize * at + lead)
        list.firstVisibleItemIndex > 0 -> -containerSize
        else -> -list.firstVisibleItemScrollOffset.toFloat()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pivoted(at: Float, lead: Float = 0f, content: @Composable () -> Unit) = CompositionLocalProvider(LocalBringIntoViewSpec provides remember(at, lead) { Pivot(at, lead) }, content = content)

@Composable
fun App(ui: Ui, video: @Composable (Modifier) -> Unit) = CompositionLocalProvider(LocalUi provides ui, LocalDensity provides LocalDensity.current.let { if (ui.lib.prefs.largeText) Density(it.density * 1.12f, it.fontScale) else it }) {
    val lib = ui.lib
    LaunchedEffect(Unit) { if (!lib.loaded) lib.load() }
    LaunchedEffect(Unit) { lib.tick() }
    val content = remember { FocusRequester() }

    Box(Modifier.fillMaxSize().background(Ink.page)) {
        Video(ui, video)
        if (lib.loaded) CompositionLocalProvider(LocalRefocus provides ui.refocus) {
            Box(Modifier.fillMaxSize().focusRequester(content).focusGroup()) {
                when {
                    ui.play.fullScreen -> PlayerScreen()
                    !lib.signedIn || lib.channels.isEmpty() && lib.prefs.syncedAt == 0L -> Welcome()
                    else -> Main()
                }
            }
        }
        ui.panel?.let { p ->
            key(p) { PanelView(p) }
        }
        // The panel takes focus while it's up; when the last one closes, focus goes back to where it was.
        val open = ui.panel != null
        LaunchedEffect(open) { if (!open) { withFrameNanos { }; val back = runCatching { ui.returnTo?.requestFocus() == true }.getOrDefault(false); ui.closing = false; if (!back) ui.refocus++ } }
        Reminders(ui, lib.reminders)
        Toast(ui)
    }
}

/** One video surface for the whole app: the corner preview and full screen are the same picture, so opening one never reloads. */
@Composable
private fun Video(ui: Ui, video: @Composable (Modifier) -> Unit) {
    val play = ui.play; val r = ui.preview; val d = LocalDensity.current
    val place = when {
        play.fullScreen -> Modifier.fillMaxSize()
        r != null && play.item != null -> Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() })
        else -> Modifier.offset((-4).dp).size(2.dp)
    }
    BoxWithConstraints(place.clipToBounds().background(Color.Black), Alignment.Center) {
        val w = play.width.takeIf { it > 0 } ?: 16; val h = play.height.takeIf { it > 0 } ?: 9
        val tall = maxWidth / w * h
        val size = when (play.fit) {
            Fit.STRETCH -> maxWidth to maxHeight
            Fit.FIT -> if (tall <= maxHeight) maxWidth to tall else maxHeight / h * w to maxHeight
            Fit.ZOOM -> if (tall >= maxHeight) maxWidth to tall else maxHeight / h * w to maxHeight
        }
        video(Modifier.requiredSize(size.first, size.second))
    }
}

@Composable
private fun Main() {
    val ui = LocalUi.current
    remember { ui.welcome() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(start = railWidth).focusGroup()) {
            val page = ui.pages.lastOrNull()
            if (page != null) key(page) { when (page) { is Page.Details -> Details(page.title); is Page.Wall -> Wall(page.kind, page.shelf); Page.Favourites -> PickFavourites(); Page.Remote -> RemoteGuide() } }
            else key(ui.tab, ui.visit) {
                when (ui.tab) {
                    Tab.SEARCH -> SearchPage()
                    Tab.HOME -> HomePage()
                    Tab.LIVE -> LivePage()
                    Tab.GUIDE -> GuidePage()
                    Tab.MOVIES -> Shelves(app.dial.tv.data.Kind.MOVIE)
                    Tab.SHOWS -> Shelves(app.dial.tv.data.Kind.SHOW)
                    Tab.SETTINGS -> SettingsPage()
                }
            }
        }
        // The page steps back while the menu is open, so its words don't run into the menu's.
        val dim by animateFloatAsState(if (ui.menu && byRemote) 1f else 0f, tween(160), label = "dim")
        Box(Modifier.fillMaxSize().drawBehind { if (dim > 0f) drawRect(Brush.horizontalGradient(0f to Ink.page, .2f to Ink.page, .42f to Ink.page.copy(alpha = .86f), 1f to Ink.page.copy(alpha = .62f)), alpha = dim) })
        Rail(Modifier.align(Alignment.CenterStart))
        if (!byRemote && ui.pages.isNotEmpty()) Pressable({ ui.back() }, Modifier.padding(start = 14.dp, top = 20.dp).size(68.dp, 50.dp), label = "Back") {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Glyph(Icons2.Back, size = 21.dp); Txt("Back", Modifier.padding(top = 2.dp), Type.small, size = 11.sp) }
        }
    }
}

@Composable
private fun Rail(modifier: Modifier) {
    val ui = LocalUi.current; val lib = ui.lib
    val open = ui.menu && byRemote
    LeaveEffect { ui.menu = false }
    val width by animateDpAsState(if (open) 216.dp else railWidth, tween(160), label = "rail")
    val current = remember { FocusRequester() }
    val tabs = Tab.entries.filter { it == ui.tab || (it != Tab.MOVIES || lib.arrival(Kind.MOVIE) != Arrival.NONE) && (it != Tab.SHOWS || lib.arrival(Kind.SHOW) != Arrival.NONE) }
    Box(modifier.fillMaxHeight().width(width).then(if (open) Modifier else Modifier.background(Ink.page))) {
        Column(
            Modifier.fillMaxHeight().width(width).padding(start = if (byRemote) 22.dp else 14.dp, end = if (byRemote) 0.dp else 10.dp, top = edgeY, bottom = edgeY).onFocusChanged { ui.menu = it.hasFocus }
                .focusProperties { onEnter = { current.requestFocus() } }
                .onArrow(Key.DirectionRight) { ui.refocus++; true }.focusGroup(),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            for (t in tabs) {
                if (t == Tab.SETTINGS) Spacer(Modifier.height(16.dp))
                val here = t == ui.tab
                Pressable({ if (t == ui.tab && ui.pages.isEmpty()) ui.refocus++ else ui.go(t) }, Modifier.height(if (byRemote) 42.dp else 50.dp).fillMaxWidth(), focus = if (here) current else null, chosen = here, label = t.label) { focused ->
                    val tint = if (focused) Ink.page else if (here) Ink.text else if (byRemote) Ink.faint else Ink.soft
                    if (!byRemote) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Glyph(tabIcon(t), size = 21.dp, tint = tint); Txt(t.label, Modifier.padding(top = 2.dp), Type.small, tint, size = 11.sp, weight = FontWeight.Medium) }
                    else Row(Modifier.fillMaxSize().padding(start = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Glyph(tabIcon(t), size = 21.dp, tint = tint)
                        if (open) Txt(t.label, style = Type.item, color = if (focused) Ink.page else if (here) Ink.text else Ink.soft)
                    }
                    if (here && !focused) Box(Modifier.align(Alignment.CenterStart).size(3.dp, 18.dp).clip(RoundedCornerShape(2.dp)).background(Ink.live))
                }
            }
        }
    }
}

private fun tabIcon(t: Tab) = when (t) {
    Tab.SEARCH -> Icons2.Search; Tab.HOME -> Icons2.Home; Tab.LIVE -> Icons2.Live; Tab.GUIDE -> Icons2.Guide
    Tab.MOVIES -> Icons2.Movies; Tab.SHOWS -> Icons2.Shows; Tab.SETTINGS -> Icons2.Settings
}

/** Slides in from the right with a title, a plain line and big rows. Arrows can't wander out of it; Back closes it. */
@Composable
fun PanelView(p: Panel) {
    val ui = LocalUi.current
    val first = remember { FocusRequester() }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true; first.grab(); if (p.closesIn > 0) { delay(p.closesIn); if (ui.panel === p) ui.ask(null) } }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).then(if (byRemote) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { ui.ask(null) } }).focusProperties { onExit = { if (ui.panel === p) cancelFocusChange() } }.focusGroup(), Alignment.CenterEnd) {
        AnimatedVisibility(shown, enter = slideInHorizontally(tween(170)) { it / 5 } + fadeIn(tween(170))) {
            Column(Modifier.fillMaxHeight().width(380.dp).background(Ink.sheet).then(if (byRemote) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { } }).padding(start = 28.dp, end = edgeX - 12.dp, top = 40.dp)) {
                if (byRemote) Txt(p.title, style = Type.title, lines = 3)
                else Row(verticalAlignment = Alignment.Top) { Txt(p.title, Modifier.weight(1f).padding(top = 5.dp), Type.title, lines = 3); Round(Icons2.Close, "Close") { ui.ask(null) } }
                if (p.say.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Txt(p.say, style = Type.body, color = Ink.soft, lines = 11) }
                Spacer(Modifier.height(18.dp))
                if (p.pin != null) { PinPad(p.pin, first); return@Column }
                val state = rememberLazyListState((p.start - 3).coerceAtLeast(0))
                Box(Modifier.weight(1f)) { Scroller(state); LazyColumn(Modifier.offset(x = (-14).dp).width(344.dp), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(p.choices) { i, c ->
                        Pressable({ if (!c.stay) ui.ask(null); c.act() }, Modifier.fillMaxWidth(), focus = if (i == p.start) first else null, chosen = c.chosen) { focused ->
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                val tint = if (c.danger && !focused) Color(0xFFFF8B8B) else LocalInk.current
                                if (c.icon != null) Glyph(c.icon, tint = tint)
                                Column(Modifier.weight(1f)) { Txt(c.label, style = Type.item, color = tint, lines = 2); if (c.detail.isNotEmpty()) Soft(c.detail, lines = 2) }
                                if (c.chosen) Glyph(Icons2.Check, size = 18.dp, tint = if (focused) Ink.page else Ink.live)
                            }
                        }
                    }
                } }
            }
        }
    }
}

@Composable
private fun PinPad(check: (String) -> String?, first: FocusRequester) {
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    fun add(d: Int) { wrong = null; if (typed.length < 4) typed += d; if (typed.length == 4) { wrong = check(typed); typed = "" } }
    Row(Modifier.height(28.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { repeat(4) { Dot(if (it < typed.length) Ink.paper else Ink.line, 13.dp) } }
    Txt(wrong.orEmpty(), Modifier.padding(top = 8.dp, bottom = 14.dp), Type.small, Color(0xFFFF9A85), lines = 2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(-1, 0))) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in row) Pressable({ if (n < 0) typed = typed.dropLast(1) else add(n) }, Modifier.size(74.dp, 46.dp), rest = Ink.raised, focus = if (n == 5) first else null, label = if (n < 0) "Delete" else "$n") {
                if (n < 0) Glyph(Icons2.Delete, Modifier.align(Alignment.Center)) else Txt("$n", Modifier.align(Alignment.Center), Type.heading)
            }
        }
    }
}

@Composable
private fun Toast(ui: Ui) {
    val play = ui.play
    LaunchedEffect(play.notice) { play.notice?.let { ui.say(it); play.notice = null } }
    LaunchedEffect(play.status) { if (play.status == Status.FAILED) ui.hush() } // what failed is on screen; "trying the next one" no longer is
    var last by remember { mutableStateOf("") }
    ui.notice?.let { last = it }
    // In full screen the bottom belongs to the controls.
    val top = play.fullScreen
    Box(Modifier.fillMaxSize().padding(vertical = edgeY + 6.dp), if (top) Alignment.TopCenter else Alignment.BottomCenter) {
        AnimatedVisibility(ui.notice != null && ui.panel == null, enter = fadeIn() + slideInVertically { if (top) -it / 2 else it / 2 }, exit = fadeOut()) {
            Box(Modifier.clip(round).background(Ink.line).border(1.dp, Color(0xFF4A505D), round).padding(horizontal = 18.dp, vertical = 11.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Txt(last, style = Type.item, color = Ink.paper, lines = 2) }
        }
    }
}

/** A reminder comes up a minute before the start, wherever the viewer is. */
@Composable
private fun Reminders(ui: Ui, all: List<Reminder>) {
    val due = all.firstOrNull { ui.lib.now >= it.start - 60_000 && ui.lib.now < it.stop }
    LaunchedEffect(due) {
        if (due == null || ui.panel != null) return@LaunchedEffect
        val c = ui.lib.byKey[due.channelKey]
        if (c == null || ui.play.fullScreen && ui.play.channel?.key == c.key) { ui.lib.clearReminder(due); return@LaunchedEffect }
        ui.ask(Panel(due.title, if (ui.lib.now < due.start) "Starts at ${clock(due.start)} on ${due.channelName}." else "Started at ${clock(due.start)} on ${due.channelName}.",
            listOf(Choice("Watch now", icon = Icons2.Play) { ui.lib.clearReminder(due); ui.watch(c) }, Choice("Not now") { ui.lib.clearReminder(due) }), closesIn = 60_000))
    }
}

/** The line at the top right of every page: what's refreshing, or the time. */
@Composable
fun StatusLine(modifier: Modifier = Modifier) {
    val lib = LocalUi.current.lib
    Row(modifier.height(39.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val s = lib.sync
        if (s != null) Busy(s.say) else if (lib.readingGuide) Busy("Getting the guide…") else lib.problem?.let { Txt("Couldn't refresh. Showing the last lists.", style = Type.small, color = Ink.faint) }
        Txt(clock(lib.now), style = Type.number, size = 16.sp, weight = FontWeight.Medium, color = Ink.soft)
    }
}

@Composable
fun LeaveEffect(block: () -> Unit) = DisposableEffect(Unit) { onDispose(block) }
