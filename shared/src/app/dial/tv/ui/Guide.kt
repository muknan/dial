package app.dial.tv.ui

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.data.Programme

private const val HALF = 30 * 60_000L
private const val SHOWN = 5 * HALF

/**
 * The time grid. One focus target with its own cursor rather than hundreds of small ones: it stays quick on a slow TV,
 * and the cursor keeps its place in time when you move between channels.
 */
@Composable
fun GuidePage() {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val groups = remember(lib.channels, lib.hidden, lib.recents.isEmpty(), lib.prefs.places, lib.chosen) { ui.groups().filter { it.id != "fav" || lib.favs.isNotEmpty() } }
    if (groups.none { it.id == ui.group }) ui.group = ui.firstGroup()
    val channels = remember(ui.group, lib.channels, lib.hidden) { ui.channelsIn(ui.group) }
    val start = lib.now - lib.now % HALF
    var row by remember(ui.group) { mutableIntStateOf(channels.indexOfFirst { it.key == ui.channelIn[ui.group] }.coerceAtLeast(0)) }
    var window by remember { mutableLongStateOf(start) }
    var cursor by remember { mutableLongStateOf(lib.now) }
    var data by remember { mutableStateOf<Map<String, List<Programme>>>(emptyMap()) }
    var loadedFrom by remember { mutableLongStateOf(0L) }
    var inGrid by remember { mutableStateOf(false) }
    var fits by remember { mutableIntStateOf(6) } // rows on screen
    var above by remember(ui.group) { mutableIntStateOf((row - 2).coerceAtLeast(0)) } // rows scrolled past
    val grid = remember { FocusRequester() }
    val version = lib.guideVersion

    LaunchedEffect(window / (12 * HALF), version) { val from = window - window % (12 * HALF) - 12 * HALF; data = lib.grid(from, from + 40 * HALF); loadedFrom = from }
    LaunchedEffect(refocus) { if (ui.panel == null) grid.grab() }
    val channel = channels.getOrNull(row)
    LaunchedEffect(channel?.key) { channel?.let { ui.channelIn[ui.group] = it.key; kotlinx.coroutines.delay(500); lib.fillGuide(it) } }

    /** What a channel shows across the window, with gaps filled so there is always something to land on. */
    fun line(c: Channel): List<Programme> {
        val from = window; val until = window + SHOWN; val id = lib.epg(c); val out = ArrayList<Programme>(); var t = from
        for (p in data[id].orEmpty()) { if (p.stop <= from || p.start >= until || p.stop <= t) continue; if (p.start > t) out += Programme(id, t, p.start, ""); out += p; t = p.stop }
        if (t < until) out += Programme(id, t, until, "")
        return out
    }
    val here = channel?.let { c -> line(c).firstOrNull { cursor >= it.start && cursor < it.stop } ?: line(c).first() }
    var story by remember { mutableStateOf<Pair<Programme, String>?>(null) }
    LaunchedEffect(here) { if (here != null && here.title.isNotEmpty()) { kotlinx.coroutines.delay(120); story = here to lib.story(here) } }
    val about = story?.takeIf { it.first == here }?.second.orEmpty()
    val oldest = start - (channels.maxOfOrNull { it.archiveDays } ?: 0).coerceAtMost(2) * 48 * HALF; val newest = start + 72 * 2 * HALF

    fun jump(to: Long) { window = (to - to % HALF).coerceIn(oldest, newest); cursor = to }
    fun move(dir: Int): Boolean {
        val c = channel ?: return false
        if (dir < 0) {
            val p = here ?: return false
            val t = maxOf(p.start, window) - 1
            if (t < start - lib.replayDays(c) * 48 * HALF) return false // nothing there to replay: on to the menu
            if (p.start <= window) { if (window <= oldest) return false; window -= HALF * 2 }
            cursor = line(c).lastOrNull { it.start <= t }?.let { maxOf(it.start, window) } ?: t
        } else {
            val t = here?.stop ?: return true
            if (t >= window + SHOWN - HALF) { if (window >= newest) return true; window += HALF * 2 }
            cursor = t.coerceAtMost(window + SHOWN - 1)
        }
        return true
    }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY)) {
        Row(Modifier.fillMaxWidth().height(82.dp), verticalAlignment = Alignment.Top) {
            val cover = coverOf(channel, here)
            if (!cover.empty) { Art(cover.poster, here?.title.orEmpty(), Modifier.size(49.dp, 74.dp).clip(RoundedCornerShape(6.dp)), titled = false); Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f)) {
                Txt(here?.title?.ifEmpty { null } ?: channel?.name ?: "Guide", style = Type.title)
                if (channel != null && here != null) Txt(facts(channel.name, if (here.title.isEmpty()) "No guide information" else "${day(here.start, lib.now)}, ${span(here.start, here.stop)}", here.episode, if (lib.replayDays(channel) > 0 && here.start < lib.now && here.title.isNotEmpty()) "Can be replayed" else null, if (lib.hasReminder(channel, here)) "Reminder set" else null), Modifier.padding(top = 3.dp), Type.body, Ink.soft)
                if (about.isNotEmpty()) Txt(about, Modifier.padding(top = 3.dp, end = 40.dp), Type.small, Ink.faint)
            }
            StatusLine()
        }
        val firstButton = remember { FocusRequester() }
        Row(Modifier.padding(bottom = 12.dp).focusProperties { onEnter = { firstButton.requestFocus() } }.focusGroup(), Arrangement.spacedBy(8.dp)) {
            val label = groups.firstOrNull { it.id == ui.group }?.label ?: "All channels"
            Btn(label, { ui.ask(Panel("Show", choices = groups.map { g -> Choice(g.label, chosen = g.id == ui.group) { ui.group = g.id; ui.returnTo = null } })) }, icon = Icons2.Live, focus = firstButton)
            Btn("Now", { jump(lib.now); grid.requestFocus() })
            val evening = at(lib.now).toLocalDate().atTime(19, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (lib.now < evening) Btn("Tonight", { jump(evening); grid.requestFocus() })
            Btn("Tomorrow evening", { jump(evening + 48 * HALF); grid.requestFocus() })
            if (!byRemote) {
                Round(Icons2.Earlier, "Earlier") { window = (window - 2 * HALF).coerceIn(oldest, newest); cursor = window }
                Round(Icons2.Later, "Later") { window = (window + 2 * HALF).coerceIn(oldest, newest); cursor = window }
            }
        }
        if (channels.isEmpty()) { Empty("Nothing to show", "Pick another group above.", Modifier.padding(top = 20.dp)); return@Column }

        BoxWithConstraints(
            Modifier.fillMaxSize().focusRequester(grid).onFocusChanged { inGrid = it.isFocused; if (inGrid && ui.panel == null && !ui.closing) ui.returnTo = grid }
                .press(onLong = if (byRemote) ({ channel?.let { ui.channelMenu(it) } }) else null, taps = byRemote) {
                    val c = channel ?: return@press
                    if (here == null || here.title.isEmpty()) { if (lib.now in (here?.start ?: 0) until (here?.stop ?: 0)) ui.watch(c, channels) else ui.say("There's no guide information for that time.") } else ui.programme(c, here, channels)
                }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionUp -> if (row > 0) { row--; true } else false
                        Key.DirectionDown -> { if (row < channels.size - 1) row++; true }
                        Key.ChannelUp, Key.PageUp -> { row = (row - fits).coerceAtLeast(0); true }
                        Key.ChannelDown, Key.PageDown -> { row = (row + fits).coerceAtMost(channels.size - 1); true }
                        Key.DirectionLeft -> move(-1)
                        Key.DirectionRight -> move(1)
                        else -> false
                    }
                }
                .semantics { contentDescription = facts(channel?.name, here?.title, here?.let { span(it.start, it.stop) }) }.focusable()
        ) {
            val names = 190.dp; val half = (maxWidth - names) / 5; val rowH = 49.dp
            val room = ((maxHeight - 24.dp) / 53.dp).toInt().coerceAtLeast(3); SideEffect { fits = room }
            fun x(t: Long) = half * ((t - window).toFloat() / HALF)
            for (i in 0 until 5) Txt(clock(window + i * HALF), Modifier.offset(names + half * i + 10.dp).width(half - 10.dp), Type.number, Ink.faint, size = 12.5.sp)
            // Keys carry the grid along with the cursor; under a mouse only the wheel moves it.
            val top = (if (Pointing.on) above else row - 2).coerceIn(0, (channels.size - room).coerceAtLeast(0))
            SideEffect { above = top }
            fun open(c: Channel, p: Programme) { if (p.title.isNotEmpty()) ui.programme(c, p, channels) else if (lib.now in p.start until p.stop) ui.watch(c, channels) else ui.say("There's no guide information for that time.") }
            val wheel = if (byRemote) Modifier else Modifier.pointerInput(ui.group) {
                awaitPointerEventScope {
                    var down = 0f; var side = 0f
                    while (true) {
                        val e = awaitPointerEvent(); if (e.type != PointerEventType.Scroll) continue
                        val d = e.changes.first().scrollDelta; val shift = e.keyboardModifiers.isShiftPressed
                        down += if (shift) 0f else d.y; side += if (shift) d.y + d.x else d.x
                        val r = down.toInt(); val t = side.toInt(); down -= r; side -= t
                        above = (above + r).coerceIn(0, (channels.size - fits).coerceAtLeast(0)); if (t != 0) window = (window + t * HALF).coerceIn(oldest, newest)
                        e.changes.forEach { it.consume() }
                    }
                }
            }
            Column(Modifier.padding(top = 24.dp).then(wheel), Arrangement.spacedBy(4.dp)) {
                for (i in top until minOf(top + room, channels.size)) {
                    val c = channels[i]
                    Row(Modifier.fillMaxWidth().height(rowH)) {
                        Row(Modifier.width(names - 6.dp).fillMaxHeight().then(if (byRemote) Modifier else Modifier.press({ ui.channelMenu(c) }) { ui.watch(c, channels) }), verticalAlignment = Alignment.CenterVertically) {
                            Logo(c.logo, c.mark, Modifier.size(54.dp, 34.dp)); Spacer(Modifier.width(10.dp))
                            Txt(c.name, style = Type.small, color = if (i == row) Ink.text else Ink.soft, weight = FontWeight.Medium, lines = 2)
                        }
                        Box(Modifier.padding(start = 6.dp).fillMaxSize().clipToBounds()) {
                            for (p in line(c)) {
                                val a = maxOf(p.start, window); val b = minOf(p.stop, window + SHOWN); val on = (inGrid || Pointing.on) && i == row && here != null && p.start == here.start && p.stop == here.stop
                                val live = lib.now in p.start until p.stop
                                Box(Modifier.offset(x(a)).width((x(b) - x(a) - 4.dp).coerceAtLeast(3.dp)).fillMaxHeight().clip(RoundedCornerShape(7.dp))
                                    .then(if (byRemote) Modifier else Modifier.pointerInput(c.key, p.start, a) { awaitPointerEventScope { while (true) if (awaitPointerEvent().type == PointerEventType.Enter && Pointing.on) { row = i; cursor = a } } }.press({ ui.channelMenu(c) }) { row = i; cursor = a; open(c, p) })
                                    .background(if (on) (if (Pointing.on) Ink.line else Ink.paper) else if (live) Ink.raised else Ink.sheet)) {
                                    // A sliver with "B…" in it says nothing; the line above the grid names it when you get there.
                                    if (x(b) - x(a) >= 48.dp) Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 10.dp)) {
                                        Txt(p.title.ifEmpty { "No information" }, style = Type.small, color = if (on && !Pointing.on) Ink.page else if (p.title.isEmpty()) Ink.faint else if (live) Ink.text else Ink.soft, weight = if (p.title.isEmpty()) FontWeight.Normal else FontWeight.Medium)
                                    }
                                    if (live && p.title.isNotEmpty()) Line(through(a, b, lib.now), Modifier.align(Alignment.BottomStart).fillMaxWidth(), 2.5.dp, track = androidx.compose.ui.graphics.Color.Transparent)
                                    if (lib.hasReminder(c, p)) Glyph(Icons2.Bell, Modifier.align(Alignment.TopEnd).padding(5.dp), 12.dp, if (on && !Pointing.on) Ink.page else Ink.live)
                                }
                            }
                        }
                    }
                }
            }
            if (lib.now in window until window + SHOWN) Box(Modifier.offset(names + x(lib.now)).padding(top = 16.dp).size(2.dp, 8.dp).background(Ink.live))
        }
    }
}
