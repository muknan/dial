package app.dial.tv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.data.Cover
import app.dial.tv.data.Kind
import app.dial.tv.data.NowItem
import app.dial.tv.data.Programme
import kotlinx.coroutines.delay

/** The picture for a programme, looked for while its card is on screen. Never shows the last programme's picture for the next one. */
@Composable
fun coverOf(c: Channel?, p: Programme?): Cover {
    val lib = LocalUi.current.lib
    if (c == null || p == null || p.title.isEmpty()) return NowItem.NONE
    var cover by remember(p.title, p.start, lib.titlesVersion) { mutableStateOf(lib.covers.had(c, p) ?: NowItem.NONE) }
    LaunchedEffect(p.title, p.start, lib.titlesVersion) { if (cover.empty) { delay(120); cover = lib.covers.find(c, p) } }
    return cover
}

/**
 * A channel and what's on it: the programme's picture (or the channel's logo, large), the channel, and how far along it is.
 * [lead] decides which name is the big one: the programme on "on now" rows, the channel on rows of channels.
 */
@Composable
fun NowCard(c: Channel, p: Programme?, focus: FocusRequester?, onFocus: () -> Unit, lead: Boolean = true, width: Dp = 292.dp, from: String = "", onClick: () -> Unit) {
    val ui = LocalUi.current; val lib = ui.lib; val now = lib.now
    val cover = coverOf(c, p); val live = p == null || now in p.start until p.stop
    val what = if (c.isEvent) c.shown else p?.title.orEmpty()
    Pressable(onClick, Modifier.size(width, 118.dp), { ui.channelMenu(c, from) }, rest = Ink.sheet, focus = focus, grow = 1.04f, label = facts(c.shown, p?.title), onFocus = { if (it) onFocus() }) { focused ->
        Row(Modifier.fillMaxSize()) {
            if (!cover.empty) Art(cover.poster, p?.title.orEmpty(), Modifier.width(80.dp).fillMaxHeight(), titled = false)
            else Logo(c.logo, c.mark, Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp).width(86.dp).fillMaxHeight(), size = 15.sp)
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 13.dp, end = 13.dp, top = 11.dp, bottom = 12.dp)) {
                val big = if (lead || c.isEvent) what.ifEmpty { c.name } else c.name
                val small = if (c.isEvent) c.slot else if (big == c.name) what else c.name
                Txt(big, style = Type.item, lines = 2)
                if (small.isNotEmpty()) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    if (!cover.empty && c.logo.isNotEmpty() && small == c.name) Logo(c.logo, c.mark, Modifier.size(34.dp, 21.dp), size = 7.sp, inset = 2.dp)
                    Soft(small, lines = if (big.length < 20) 2 else 1)
                }
                Spacer(Modifier.weight(1f))
                if (c.isEvent) Soft(whenIs(c, now)) else if (p != null) {
                    if (live) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Line(through(p.start, p.stop, now), Modifier.weight(1f)); Soft("until ${clock(p.stop)}") }
                    else Soft("${day(p.start, now)} at ${clock(p.start)}")
                }
            }
        }
    }
}

/** "Live now", "Starts at 8:00 PM", "Friday at 1:00 PM". */
fun whenIs(c: Channel, now: Long): String = when { c.starts == 0L -> ""; c.liveAt(now) -> "Live now"; day(c.starts, now) == "Today" -> "Starts at ${clock(c.starts)}"; c.starts - now < 6 * 86_400_000L -> "${day(c.starts, now)} at ${clock(c.starts)}"; else -> "${date(c.starts).substringBefore(',')} at ${clock(c.starts)}" }

/** The big card at the top of Home: one good thing that's on this minute, and one press to watch it. */
@Composable
fun Featured(picks: List<NowItem>, focus: FocusRequester?, onFocus: () -> Unit) {
    val ui = LocalUi.current; val lib = ui.lib
    val i = picks.indexOfFirst { it.channel.key == ui.pick }.coerceAtLeast(0)
    val item = picks.getOrNull(i) ?: return
    val c = item.channel; val p = lib.nowOn(c) ?: item.programme?.takeIf { lib.now in it.start until it.stop }
    val found = coverOf(c, p); val cover = if (found.empty) item.cover.takeIf { item.programme == p } ?: found else found
    val title = cover.title
    LaunchedEffect(c.key) { if (ui.pick.isEmpty()) ui.pick = c.key }
    val watch = focus ?: remember { FocusRequester() }
    var wide by remember(title?.key) { mutableStateOf(title?.backdrop.orEmpty()) }
    var noWide by remember(title?.key) { mutableStateOf(false) } // the wide picture didn't load: the poster stands in
    LaunchedEffect(title?.key) { if (title != null && wide.isEmpty()) { delay(400); wide = lib.backdrop(title) } }
    val across = if (wide.isNotEmpty() && !noWide) 480.dp else 560.dp // a poster or a logo leaves the words more room than a wide picture
    Box(Modifier.padding(start = 20.dp, end = edgeX, top = 16.dp).fillMaxWidth().height(256.dp).clip(RoundedCornerShape(16.dp)).background(Ink.sheet).focusProperties { onEnter = { watch.requestFocus() } }.focusGroup()) {
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight()) {
            when {
                wide.isNotEmpty() && !noWide -> Box(Modifier.fillMaxHeight().aspectRatio(16f / 9)) { Art(wide, "", Modifier.fillMaxSize(), titled = false) { noWide = true }; Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.sheet, .45f to Color.Transparent))) }
                !cover.empty -> Art(cover.poster, "", Modifier.padding(16.dp).fillMaxHeight().aspectRatio(2f / 3).clip(round), titled = false)
                else -> Logo(c.logo, c.mark, Modifier.padding(end = 34.dp).align(Alignment.CenterEnd).size(210.dp, 124.dp), size = 26.sp, inset = 16.dp)
            }
        }
        Column(Modifier.fillMaxHeight().width(across).padding(start = 24.dp, top = 20.dp, bottom = 22.dp)) {
            Row(Modifier, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Logo(c.logo, c.mark, Modifier.size(48.dp, 29.dp), size = 9.sp, inset = 3.dp)
                Txt(facts(if (c.isEvent) c.slot else c.name, if (p != null || c.liveAt(lib.now)) "On now" else null), style = Type.item, color = Ink.soft)
            }
            Txt(if (c.isEvent) c.shown else p?.title ?: c.name, Modifier.padding(top = 9.dp), Type.display, lines = 2, size = if ((p?.title ?: c.shown).length > 34) 24.sp else 30.sp)
            if (p != null) Txt(facts("Until ${clock(p.stop)}", title?.takeIf { it.kind == Kind.MOVIE && it.year > 0 }?.year?.toString(), p.episode.ifEmpty { title?.genre?.split(',')?.take(2)?.joinToString(",").orEmpty() }), Modifier.padding(top = 5.dp), Type.body, Ink.soft)
            val about = p?.about.orEmpty().ifEmpty { title?.plot.orEmpty() }
            // As many whole lines as there is room for, and always a clear gap before the buttons.
            if (about.isNotEmpty()) Txt(about, Modifier.weight(1f).padding(top = 8.dp, bottom = 16.dp).width(across - 70.dp), Type.small, Ink.faint, lines = 3) else Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Watch", { ui.watch(c) }, icon = Icons2.Play, focus = watch, main = true, onFocus = { if (it) onFocus() })
                if (picks.size > 1) Btn("Something else", { ui.pick = picks[(i + 1) % picks.size].channel.key }, icon = Icons2.Next, onFocus = { if (it) onFocus() })
            }
        }
        if (p != null) Line(through(p.start, p.stop, lib.now), Modifier.align(Alignment.BottomStart).fillMaxWidth(), 3.dp, track = Color.Transparent)
    }
}
