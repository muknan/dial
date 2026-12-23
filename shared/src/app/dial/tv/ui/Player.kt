package app.dial.tv.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectTapGestures
import app.dial.tv.device.OnBack
import app.dial.tv.device.Press
import app.dial.tv.device.first
import app.dial.tv.device.shortcut
import app.dial.tv.device.hideCursor
import app.dial.tv.device.Scroller
import app.dial.tv.device.typed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.core.Quality
import app.dial.tv.player.Fit
import app.dial.tv.player.Item
import app.dial.tv.player.Status
import kotlinx.coroutines.delay

private enum class Over { NONE, BAR, CONTROLS, LIST }

/** Full screen. The picture is underneath; this is only what appears over it, and what the remote's keys do. */
@Composable
fun PlayerScreen() {
    val ui = LocalUi.current; val lib = ui.lib; val play = ui.play; val refocus = LocalRefocus.current
    val live = play.isLive
    var over by remember { mutableStateOf(Over.BAR) }
    var touch by remember { mutableIntStateOf(0) }
    var digits by remember { mutableStateOf("") }
    var stats by remember { mutableStateOf(false) }
    var seekTo by remember { mutableLongStateOf(-1L) }
    var seekRun by remember { mutableIntStateOf(0) }
    var pointed by remember { mutableStateOf(false) } // the controls are up because the mouse moved, not because of a key
    val stage = remember { FocusRequester() }; val controls = remember { FocusRequester() }; val listFocus = remember { FocusRequester() }
    val failed = play.status == Status.FAILED
    val last = (play.item as? Item.Show)?.let { it.index + 1 < it.episodes.size && play.duration > 60_000 && play.duration - play.position < 30_000 && lib.prefs.autoNext } == true

    LaunchedEffect(over, refocus, failed, last, pointed) {
        if (ui.panel != null) return@LaunchedEffect
        when { failed && over != Over.LIST -> controls.grab(); over == Over.CONTROLS && !pointed -> controls.grab(); over == Over.LIST -> listFocus.grab(); else -> stage.grab() }
    }
    LaunchedEffect(over, touch, play.status, play.paused) {
        if (over == Over.NONE || over == Over.LIST || play.paused || play.status != Status.PLAYING) return@LaunchedEffect
        delay(if (pointed) 3000 else if (over == Over.CONTROLS) 8000 else 4500); if (ui.panel == null) over = Over.NONE
    }
    LaunchedEffect(play.channel?.key, (play.item as? Item.Show)?.index) { if (over != Over.LIST) over = Over.BAR; seekTo = -1 }
    // The movie ended or the sleep timer ran out: nothing is left to watch here.
    LaunchedEffect(play.item == null) { if (play.item == null) ui.exitFull() }
    OnBack(ui.panel == null && (digits.isNotEmpty() || over == Over.LIST || over == Over.CONTROLS && !pointed)) { digits = ""; over = Over.NONE }
    LaunchedEffect(digits) { if (digits.isNotEmpty()) { delay(1600); digits.toIntOrNull()?.let(ui::byNumber); digits = "" } }
    LaunchedEffect(seekTo) { if (seekTo >= 0) { delay(450); play.seek(seekTo); seekTo = -1; seekRun = 0 } }
    LaunchedEffect(Unit) { if (!lib.prefs.seenPlayerHint && live && byRemote) { delay(1200); ui.say("Up and down change the channel. Left shows the list, OK shows more."); lib.prefs.seenPlayerHint = true } }

    fun nudge(dir: Int) {
        // Holding the key travels further each step; the stream only moves once, when you let go.
        val step = when { seekRun < 4 -> 10_000L; seekRun < 12 -> 30_000L; else -> 60_000L }
        seekRun++; seekTo = ((if (seekTo >= 0) seekTo else play.position) + dir * step).coerceIn(0, (play.duration - 2000).coerceAtLeast(0)); if (over == Over.NONE) over = Over.BAR
    }

    fun show() { if (over != Over.LIST) { over = Over.CONTROLS; pointed = true }; touch++ }
    val hands = if (byRemote) Modifier else Modifier.hideCursor(over == Over.NONE).pointerInput(Unit) {
        awaitPointerEventScope {
            var at = Offset.Unspecified
            while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val to = e.changes.first().position; if (e.type == PointerEventType.Press || e.type == PointerEventType.Move && at != Offset.Unspecified && to != at) show(); at = to }
        }
    }.pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll && e.changes.none { it.isConsumed }) { play.loud(play.volume - e.changes.first().scrollDelta.y * .05f); show() } } }
    }.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { ui.window?.let { it.wide(!it.wide) } }, onTap = { if (over == Over.LIST) over = Over.NONE else if (play.status != Status.FAILED && play.status != Status.OPENING) { play.togglePause(); show() } })
    }

    Box(Modifier.fillMaxSize().then(hands).onPreviewKeyEvent { e ->
        val k = e.shortcut; val down = e.type == KeyEventType.KeyDown; val first = e.first
        touch++
        if (pointed && down && k in setOf(Press.UP, Press.DOWN, Press.LEFT, Press.RIGHT, Press.OK, Press.MENU)) { pointed = false; if (over == Over.CONTROLS) over = Over.BAR }
        // Keys that mean the same thing whatever is showing.
        when (k) {
            Press.CHANNEL_UP -> { if (down && live) { over = Over.BAR; ui.step(1) }; return@onPreviewKeyEvent live }
            Press.CHANNEL_DOWN -> { if (down && live) { over = Over.BAR; ui.step(-1) }; return@onPreviewKeyEvent live }
            Press.LAST_CHANNEL -> { if (down && first) ui.lastChannel(); return@onPreviewKeyEvent true }
            Press.PLAY_PAUSE -> { if (down && first) { play.togglePause(); over = Over.BAR }; return@onPreviewKeyEvent true }
            Press.PLAY -> { if (down && play.paused) play.togglePause(); return@onPreviewKeyEvent true }
            Press.PAUSE -> { if (down && !play.paused) { play.togglePause(); over = Over.BAR }; return@onPreviewKeyEvent true }
            Press.STOP -> { if (down) ui.exitFull(); return@onPreviewKeyEvent true }
            Press.FORWARD -> { if (down && !live) nudge(1); return@onPreviewKeyEvent true }
            Press.REWIND -> { if (down && !live) nudge(-1); return@onPreviewKeyEvent true }
            Press.NEXT -> { if (down && first) if (live) ui.step(1) else play.next(); return@onPreviewKeyEvent true }
            Press.PREVIOUS -> { if (down && first) if (live) ui.step(-1) else play.previous(); return@onPreviewKeyEvent true }
            Press.MUTE -> { if (down && first) { play.mute(); show() }; return@onPreviewKeyEvent true }
            Press.WIDE -> { if (down && first) ui.window?.let { it.wide(!it.wide) }; return@onPreviewKeyEvent true }
            Press.INFO -> { if (down && first) over = if (over == Over.NONE) Over.BAR else Over.NONE; return@onPreviewKeyEvent true }
            Press.MENU -> { if (down && first) over = Over.CONTROLS; return@onPreviewKeyEvent true }
            Press.DIGIT -> if (live) { if (down && first && digits.length < 5) digits += e.typed; return@onPreviewKeyEvent true }
            else -> {}
        }
        // A channel that won't play is left the same way as any other.
        if (failed && live && over != Over.LIST && (k == Press.UP || k == Press.DOWN)) { if (down) { over = Over.BAR; ui.step(if (k == Press.UP) 1 else -1) }; return@onPreviewKeyEvent true }
        if (over == Over.CONTROLS || over == Over.LIST || failed) return@onPreviewKeyEvent false
        when (k) {
            Press.UP -> { if (down) if (live) { over = Over.BAR; ui.step(1) } else over = Over.CONTROLS; true }
            Press.DOWN -> { if (down) if (live) { over = Over.BAR; ui.step(-1) } else over = Over.CONTROLS; true }
            Press.LEFT -> { if (down) if (live) { if (first) over = Over.LIST } else nudge(-1); true }
            Press.RIGHT -> { if (down) if (live) over = Over.BAR else nudge(1); true }
            Press.OK -> {
                // On the key-up: the controls that appear must not also take this same press.
                if (!down) when {
                    digits.isNotEmpty() -> { digits.toIntOrNull()?.let(ui::byNumber); digits = "" }
                    last && over == Over.NONE -> play.next()
                    live -> over = Over.CONTROLS
                    else -> { play.togglePause(); over = Over.BAR }
                }
                true
            }
            else -> false
        }
    }) {
        Box(Modifier.size(1.dp).focusRequester(stage).focusable())
        if (play.status == Status.OPENING || play.status == Status.WAITING) Box(Modifier.align(Alignment.Center)) { Busy(if (play.status == Status.OPENING) "Opening…" else "Catching up…", Modifier.clip(round).background(Color(0xB3000000)).padding(horizontal = 18.dp, vertical = 12.dp)) }
        val shown = over == Over.BAR || over == Over.CONTROLS || failed; var tall by remember { mutableIntStateOf(0) }
        val fade = with(LocalDensity.current) { 78.dp.roundToPx() }
        LaunchedEffect(shown, tall) { ui.bar = if (shown) (tall - fade).coerceAtLeast(0) else 0 }
        LeaveEffect { ui.bar = 0 }
        AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(130)), exit = fadeOut(tween(220))) {
            Column(Modifier.fillMaxWidth().onSizeChanged { tall = it.height }.background(Brush.verticalGradient(0f to Color.Transparent, .15f to Color(0x380C0E12), .35f to Color(0xA80C0E12), .6f to Color(0xDB0C0E12), 1f to Color(0xF50C0E12))).padding(start = edgeX, end = edgeX, top = 90.dp, bottom = edgeY)) {
                if (failed) { Txt(play.problem.orEmpty(), Modifier.width(620.dp).padding(bottom = 14.dp), Type.title, lines = 3) }
                if (live) LiveBar(play.channel) else VodBar(seekTo) { seekTo = it; touch++ }
                if (over == Over.CONTROLS || failed) { Spacer(Modifier.height(18.dp)); Controls(controls, failed, stats, { stats = it }) { over = Over.LIST } }
            }
        }
        if (last && over == Over.NONE) NextUp()
        if (!byRemote) AnimatedVisibility(over == Over.CONTROLS && pointed || failed, Modifier.align(Alignment.TopStart).padding(start = edgeX - 12.dp, top = edgeY - 6.dp), enter = fadeIn(tween(130)), exit = fadeOut(tween(220))) { Btn("Back", { ui.exitFull() }, icon = Icons2.Back) }
        if (digits.isNotEmpty()) {
            val c = digits.toIntOrNull()?.let(lib::numbered)
            Column(Modifier.align(Alignment.TopEnd).padding(end = edgeX, top = edgeY).clip(round).background(Color(0xE60C0E12)).padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) { Txt(digits, style = Type.display); Txt(c?.name ?: "No channel", style = Type.small, color = Ink.soft) }
        }
        if (stats && over != Over.LIST) Stats(Modifier.align(Alignment.TopStart).padding(start = edgeX, top = edgeY + 52.dp)) // notices use the line above
        AnimatedVisibility(over == Over.LIST, enter = slideInHorizontally(tween(160)) { -it / 4 } + fadeIn(tween(160)), exit = slideOutHorizontally(tween(140)) { -it / 4 } + fadeOut(tween(140))) { Drawer(listFocus) { over = Over.NONE } }
    }
}

@Composable
private fun LiveBar(c: Channel?) {
    if (c == null) return
    val ui = LocalUi.current; val lib = ui.lib; val now = lib.nowOn(c); val next = lib.nextOn(c)
    LaunchedEffect(c.key) { delay(800); lib.fillGuide(c) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val cover = coverOf(c, now); val quality = Quality.label(if (ui.play.height > 0) ui.play.height else lib.ranked(c)[0].height); val number = "${c.number}".takeIf { c.number > 0 }
        if (!cover.empty) Art(cover.poster, now?.title.orEmpty(), Modifier.size(72.dp, 108.dp).clip(RoundedCornerShape(8.dp)), titled = false) else Logo(c.logo, c.mark, Modifier.size(116.dp, 70.dp), size = 16.sp, inset = 8.dp)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!cover.empty) Logo(c.logo, c.mark, Modifier.size(50.dp, 30.dp), size = 9.sp, inset = 3.dp)
                Txt(facts(number, if (c.isEvent) c.under(lib.now) else c.name.takeIf { now != null }, quality), style = Type.body, color = Ink.soft)
            }
            Txt(if (c.isEvent) c.shown else now?.title ?: c.name, Modifier.padding(top = 2.dp), Type.title)
            val more = now?.let { it.episode.ifEmpty { it.about.ifEmpty { cover.title?.plot.orEmpty() } } }.orEmpty()
            if (more.isNotEmpty()) Txt(more, Modifier.padding(top = 2.dp, end = 60.dp), Type.small, Ink.soft)
        }
        Column(horizontalAlignment = Alignment.End) { Txt(clock(lib.now), style = Type.number, size = 17.sp, weight = FontWeight.Medium); Sleeping() }
    }
    if (now != null && !c.isEvent) {
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Txt(clock(now.start), style = Type.number, color = Ink.soft); Line(through(now.start, now.stop, lib.now), Modifier.weight(1f), 4.dp); Txt(clock(now.stop), style = Type.number, color = Ink.soft) }
        if (next != null) Txt("Next at ${clock(next.start)}:  ${next.title}", Modifier.padding(top = 9.dp), Type.small, Ink.soft)
    }
}

@Composable
private fun VodBar(seekTo: Long, seek: (Long) -> Unit) {
    val ui = LocalUi.current; val play = ui.play
    val (title, under) = when (val i = play.item) {
        is Item.Movie -> i.title.name to facts(if (i.title.year > 0) "${i.title.year}" else null, Quality.label(play.height))
        is Item.Show -> i.title.name to facts("Season ${i.episode.season}, episode ${i.episode.number}", episodeName(i.episode.title, i.title.name), Quality.label(play.height))
        is Item.CatchUp -> i.programme.title to facts(i.channel.name, day(i.programme.start, ui.lib.now), span(i.programme.start, i.programme.stop))
        else -> "" to ""
    }
    // A programme still being recorded grows as it plays: don't promise when it ends.
    val part = (play.item as? Item.CatchUp)?.let { it.until < it.programme.stop } == true
    val poster = when (val i = play.item) { is Item.Movie -> i.title.poster; is Item.Show -> i.title.poster; is Item.CatchUp -> coverOf(i.channel, i.programme).poster; else -> "" }
    Row(verticalAlignment = Alignment.Bottom) {
        if (poster.isNotEmpty()) { Art(poster, title, Modifier.size(64.dp, 96.dp).clip(RoundedCornerShape(8.dp)), titled = false); Spacer(Modifier.width(18.dp)) }
        Column(Modifier.weight(1f)) { Txt(title, style = Type.title); Txt(under, Modifier.padding(top = 2.dp), Type.body, Ink.soft) }
        Column(horizontalAlignment = Alignment.End) { Txt(clock(ui.lib.now), Modifier.padding(bottom = 2.dp), Type.number, size = 17.sp, weight = FontWeight.Medium); if (play.duration > 0 && !part) Txt("Ends at ${clock(ui.lib.clock() + ((play.duration - play.position) / play.speed).toLong())}", style = Type.small, color = Ink.soft); Sleeping() }
    }
    val pos = if (seekTo >= 0) seekTo else play.position
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(if (play.paused) Icons2.Play else Icons2.Pause, size = 20.dp)
        Txt(timecode(pos), style = Type.number); if (!byRemote && play.duration > 0) Slide(pos.toFloat() / play.duration, "Where it is", Modifier.weight(1f), color = Ink.live) { seek((it * play.duration).toLong().coerceIn(0, (play.duration - 2000).coerceAtLeast(0))) } else Line(if (play.duration > 0) pos.toFloat() / play.duration else 0f, Modifier.weight(1f), 5.dp, if (seekTo >= 0) Ink.paper else Ink.live); Txt(if (play.duration > 0) timecode(play.duration) else "", style = Type.number, color = Ink.soft)
    }
}

/** Providers often repeat the show and episode number in the episode's own title; leave only the real name. */
fun episodeName(title: String, show: String): String {
    val t = title.replace(Regex("^.*?S\\d{1,2}\\s*[.: ]?E\\d{1,3}\\s*[-:.]*\\s*", RegexOption.IGNORE_CASE), "").trim()
    return if (t.equals(show, true) || t.matches(Regex("(?i)episode \\d+"))) "" else t
}

@Composable
private fun Sleeping() { val ui = LocalUi.current; if (ui.play.sleepAt > 0) Txt("Stops at ${clock(ui.play.sleepAt)}", Modifier.padding(top = 2.dp), Type.small, Ink.soft) }

private class Control(val label: String, val icon: ImageVector, val on: Boolean = false, val act: () -> Unit)

@Composable
private fun Controls(focus: FocusRequester, failed: Boolean, stats: Boolean, showStats: (Boolean) -> Unit, list: () -> Unit) {
    val ui = LocalUi.current; val play = ui.play; val lib = ui.lib; val c = play.channel
    play.trackVersion // redraw when sound and caption choices arrive
    val sounds = play.engine.tracks(false); val captions = play.engine.tracks(true)
    fun tracks(text: Boolean) = ui.ask(Panel(if (text) "Captions" else "Sound", choices = (if (text) listOf(Choice("Off", chosen = captions.none { it.selected }) { play.engine.choose(true, null) }) else emptyList()) +
        (if (text) captions else sounds).map { t -> Choice(t.label, chosen = t.selected) { play.engine.choose(text, t.id) } }))
    val all = buildList {
        if (failed && c != null && !play.isLive) add(Control("Back to live", Icons2.Live) { ui.watch(c) })
        if (failed) add(Control("Try again", Icons2.Restart) { play.tryAgain() })
        if (play.isLive && c != null) {
            if (!failed && !byRemote) add(Control(if (play.paused) "Play" else "Pause", if (play.paused) Icons2.Play else Icons2.Pause) { play.togglePause() })
            if (!failed) add(Control(if (lib.isFav(c)) "Favourite" else "Add favourite", if (lib.isFav(c)) Icons2.Star else Icons2.StarOff, lib.isFav(c)) { lib.toggleFav(c) })
            add(Control("Last channel", Icons2.Last) { ui.lastChannel() })
            add(Control("Channels", Icons2.Live) { list() })
            lib.nowOn(c)?.let { p -> if (lib.replayDays(c) > 0) add(Control("Start over", Icons2.Restart) { play.catchUp(c, p) }) }
            if (!failed) add(Control("Not working?", Icons2.Fix) { play.notWorking() })
            if (c.sources.size > 1) add(Control("Streams", Icons2.Streams, lib.pinnedSource(c) != null) { ui.streams(c) })
        } else if (!failed) {
            add(Control(if (play.paused) "Play" else "Pause", if (play.paused) Icons2.Play else Icons2.Pause) { play.togglePause() })
            (play.item as? Item.Show)?.let { if (it.index + 1 < it.episodes.size) add(Control("Next episode", Icons2.Next) { play.next() }); if (it.index > 0) add(Control("Previous", Icons2.Previous) { play.previous() }) }
            if (c != null) add(Control("Back to live", Icons2.Live) { ui.watch(c) })
            add(Control("Not working?", Icons2.Fix) { play.notWorking() })
        }
        if (!failed) {
            if (sounds.size > 1) add(Control("Sound", Icons2.Sound) { tracks(false) })
            if (captions.isNotEmpty()) add(Control("Captions", Icons2.Captions, captions.any { it.selected }) { tracks(true) })
            add(Control("Picture", Icons2.Picture, play.fit != Fit.FIT) { ui.ask(Panel("Picture", "Zoom removes black bars by trimming the edges.", Fit.entries.map { f -> Choice(f.label, chosen = play.fit == f) { play.fit = f } })) })
            if (!play.isLive) add(Control("Speed", Icons2.Speed, play.speed != 1f) { ui.ask(Panel("Speed", choices = listOf(.75f, 1f, 1.25f, 1.5f, 2f).map { v -> Choice(if (v == 1f) "Normal" else "$v×".replace(".0", ""), chosen = play.speed == v) { play.playAt(v) } })) })
            add(Control("Sleep timer", Icons2.Sleep, play.sleepAt > 0) { ui.ask(Panel("Sleep timer", if (play.sleepAt > 0) "Stops at ${clock(play.sleepAt)}." else "Stops the picture and sound by itself.", listOf(0, 15, 30, 45, 60, 90, 120).map { m ->
                Choice(if (m == 0) "Off" else runtime(m), chosen = m == 0 && play.sleepAt == 0L) { play.sleepIn(m); ui.say(if (m == 0) "Sleep timer is off." else "Stops at ${clock(play.sleepAt)}.") } })) })
            add(Control("Stream info", Icons2.Info, stats) { showStats(!stats) })
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Buttons(all, focus) }
        if (!byRemote) { Volume(); ui.window?.let { w -> Round(if (w.wide) Icons2.Narrow else Icons2.Wide, if (w.wide) "Leave full screen" else "Full screen") { w.wide(!w.wide) } } }
    }
}

@Composable
private fun Buttons(all: List<Control>, focus: FocusRequester) {
    SideRow(Modifier.fillMaxWidth().focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), arrow = 34.dp, always = true) {
        itemsIndexed(all, { _, x -> if (x.label.endsWith("avourite")) "fav" else if (x.label in setOf("Play", "Pause")) "play" else x.label }) { i, x -> Btn(x.label, x.act, icon = x.icon, focus = if (i == 0) focus else null, on = x.on) }
    }
}

@Composable
private fun BoxScope.NextUp() {
    val i = LocalUi.current.play.item as? Item.Show ?: return
    val e = i.episodes[i.index + 1]; val play = LocalUi.current.play
    Column(Modifier.align(Alignment.BottomEnd).padding(end = edgeX, bottom = edgeY).width(300.dp).clip(round).background(Color(0xF014171D)).then(if (byRemote) Modifier else Modifier.press { play.next() }).padding(16.dp)) {
        Txt("Next episode in ${((play.duration - play.position) / 1000).coerceAtLeast(0)} seconds", style = Type.small, color = Ink.soft)
        Txt(episodeName(e.title, i.title.name).ifEmpty { "Season ${e.season}, episode ${e.number}" }, Modifier.padding(vertical = 4.dp), Type.heading, lines = 2)
        Txt("${Say.press} to play it now", style = Type.small, color = Ink.soft)
    }
}

@Composable
private fun Stats(modifier: Modifier) {
    val ui = LocalUi.current; val play = ui.play
    var rows by remember { mutableStateOf(play.engine.stats()) }
    LaunchedEffect(Unit) { while (true) { rows = play.engine.stats(); delay(1000) } }
    Column(modifier.clip(round).background(Color(0xD90C0E12)).padding(horizontal = 18.dp, vertical = 13.dp), Arrangement.spacedBy(4.dp)) {
        for ((k, v) in rows + listOfNotNull(play.channel?.sources?.indexOfFirst { it.streamId == play.currentStream }?.takeIf { it >= 0 }?.let { "Stream" to app.dial.tv.core.Names.plain(play.channel!!.sources[it].rawName) })) Row { Txt(k, Modifier.width(112.dp), Type.small, Ink.faint); Txt(v, Modifier.width(240.dp), Type.small) }
    }
}

@Composable
private fun Drawer(focus: FocusRequester, close: () -> Unit) {
    val ui = LocalUi.current; val now = ui.play.channel?.key
    val list = remember(ui.zap) { ui.zap.mapNotNull(ui.lib.byKey::get).filter { it.key !in ui.lib.hidden } }
    val start = list.indexOfFirst { it.key == now }.coerceAtLeast(0)
    val state = rememberLazyListState((start - 3).coerceAtLeast(0))
    Pivoted(.4f) {
        LazyColumn(Modifier.fillMaxHeight().width(440.dp).background(Color(0xF20C0E12)).onArrow(androidx.compose.ui.input.key.Key.DirectionRight) { close(); true }.focusProperties { onExit = { cancelFocusChange() } }.focusGroup(), state,
            contentPadding = PaddingValues(start = edgeX - 12.dp, end = 16.dp, top = edgeY, bottom = edgeY), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(list, { _, c -> c.key }) { i, c -> ChannelRow(c, if (i == start) focus else null, playing = c.key == now) { close(); ui.switchTo(c) } }
        }
    }
}
