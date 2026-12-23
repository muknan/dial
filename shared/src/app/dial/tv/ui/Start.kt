package app.dial.tv.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.core.Pack
import app.dial.tv.data.wellKnown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A screenful of channels most people here know: press OK on the ones you watch. Every press is saved at once. */
@Composable
fun PickFavourites() {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val first = remember { FocusRequester() }; val entry = remember { FocusRequester() }
    val packs = lib.packs; val chosen = lib.chosen; var spot by remember { mutableStateOf("") }
    val here = remember { FocusRequester() }; var last by remember { mutableStateOf("") } // where a closed menu puts you back
    val before = remember { lib.favs.mapNotNull(lib.byKey::get) }
    val all by produceState(emptyList<Channel>(), lib.channels) { value = withContext(Dispatchers.Default) { (before + wellKnown(lib)).distinctBy { it.key } } }
    LaunchedEffect(refocus, all.isEmpty()) { if (ui.panel == null && all.isNotEmpty()) (if (last.isEmpty()) first else here).grab() }
    val done = listOfNotNull(if (chosen.isEmpty()) null else count(chosen.size, "list"), if (lib.favs.isEmpty()) null else count(lib.favs.size, "channel"))
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY + 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Pick your channels", style = Type.display)
                Txt("${Say.press} ${if (byRemote) "to switch on a ready-made list" else "a ready-made list to switch it on"}, or pick single channels below it. What you choose comes first on Home and in Live TV.", Modifier.padding(top = 6.dp), Type.body, Ink.soft, lines = 2)
            }
            Btn(if (done.isEmpty()) "Skip for now" else "Done, ${done.joinToString(" and ")}", { ui.back() }, icon = if (done.isEmpty()) null else Icons2.Check, main = done.isNotEmpty())
        }
        Pivoted(.3f) {
            LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (packs.isNotEmpty()) {
                    item("lists", { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.Bottom) { Txt("Ready-made lists", style = Type.heading); Soft("${Say.more("one")} to see what's in it", Modifier.padding(bottom = 1.dp)) }
                            Pivoted(0f, with(LocalDensity.current) { 52.dp.toPx() }) {
                                SideRow(Modifier.fillMaxWidth().focusProperties { onEnter = { runCatching { entry.requestFocus() } } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = edgeX)) {
                                    itemsIndexed(packs, { _, p -> p.id }) { i, p -> PackCard(p, p.id in lib.prefs.packs, (if (i == 0) Modifier.focusRequester(first) else Modifier).then(if (p.id == last) Modifier.focusRequester(here) else Modifier), if (p.id == spot || spot.isEmpty() && i == 0) entry else null) { spot = p.id; last = p.id } }
                                }
                            }
                        }
                    }
                    item("singles", { GridItemSpan(maxLineSpan) }) { Txt("Single channels", Modifier.padding(top = 10.dp), Type.heading) }
                }
                itemsIndexed(all, { _, c -> c.key }) { i, c ->
                    val at = lib.favs.indexOf(c.key)
                    Pressable({ lib.toggleFav(c) }, Modifier.fillMaxWidth().height(106.dp).then(if (c.key == last) Modifier.focusRequester(here) else Modifier).then(if (at >= 0) Modifier.border(2.dp, Ink.live, round) else Modifier), rest = Ink.sheet, onLong = { ui.channelMenu(c) }, focus = if (i == 0 && packs.isEmpty()) first else null, chosen = at >= 0, label = c.name, onFocus = { if (it) last = c.key }) { focused ->
                        Logo(c.logo, c.mark, Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(84.dp, 48.dp), focused, 13.sp, 6.dp)
                        Txt(c.name, Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 11.dp), Type.item, size = 14.sp, align = TextAlign.Center)
                        if (at >= 0) Txt("${at + 1}", Modifier.align(Alignment.TopEnd).padding(9.dp), Type.number, if (focused) Ink.page else Ink.live, size = 16.sp, weight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Four logos that show the range of a list: one of each brand before a second one of any. */
private fun taste(p: Pack): List<Channel> = p.channels.filter { it.logo.isNotEmpty() }.ifEmpty { p.channels }.distinctBy { it.logo.ifEmpty { it.name } }
    .groupBy { it.name.substringBefore(' ') }.values.flatMap { brand -> brand.mapIndexed { n, c -> n to c } }.sortedBy { it.first }.map { it.second }.take(4)

/** One ready-made list: its name, a taste of what's in it, and whether it's on. */
@Composable
private fun PackCard(p: Pack, on: Boolean, modifier: Modifier, focus: FocusRequester?, onFocus: () -> Unit) {
    val ui = LocalUi.current
    Pressable({ ui.lib.togglePack(p) }, modifier.size(200.dp, 104.dp).then(if (on) Modifier.border(2.dp, Ink.live, round) else Modifier), { ui.packMenu(p) }, rest = Ink.sheet, focus = focus, chosen = on, label = "${p.name}, ${count(p.channels.size, "channel")}${if (on) ", on" else ""}", onFocus = { if (it) onFocus() }) { focused ->
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Txt(p.name, Modifier.weight(1f), Type.item, size = 15.sp)
                if (on) Glyph(Icons2.Check, size = 18.dp, tint = if (focused) Ink.page else Ink.live)
            }
            Soft(count(p.channels.size, "channel"), Modifier.padding(top = 1.dp))
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (c in taste(p)) Logo(c.logo, c.mark, Modifier.size(39.dp, 27.dp), focused, 8.sp, 3.dp) }
        }
    }
}

/** The remote, drawn, with a line from each button to what it does. Shown once, and from Settings whenever it's wanted. */
@Composable
fun RemoteGuide() {
    if (!byRemote) return Shortcuts()
    val ui = LocalUi.current; val refocus = LocalRefocus.current
    val done = remember { FocusRequester() }
    LaunchedEffect(refocus) { if (ui.panel == null) done.grab() }
    val keys = listOf(
        Triple(40.dp, "Arrows", "Move around. While you watch, up and down change the channel, and left opens the list."),
        Triple(112.dp, "OK", "Chooses what's lit up. Hold it on a channel or a movie for more, such as adding a favourite."),
        Triple(184.dp, "Home", "Leaves Dial. The picture and sound stop by themselves."),
        Triple(252.dp, "Back", "One step back. It also closes a channel you're watching."),
    )
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY + 6.dp)) {
        Txt("Four buttons do everything", style = Type.display)
        Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(312.dp)) {
            Canvas(Modifier.size(300.dp, 312.dp)) {
                fun p(x: Int, y: Int) = Offset(x.dp.toPx(), y.dp.toPx())
                drawRoundRect(Ink.raised, p(70, 0), Size(136.dp.toPx(), 312.dp.toPx()), CornerRadius(34.dp.toPx()))
                drawCircle(Ink.line, 50.dp.toPx(), p(138, 84))
                drawCircle(Ink.raised, 25.dp.toPx(), p(138, 84)); drawCircle(Ink.live, 21.dp.toPx(), p(138, 84))
                for ((x, y) in listOf(138 to 46, 138 to 122, 100 to 84, 176 to 84)) drawCircle(Ink.paper, 3.5.dp.toPx(), p(x, y))
                for (x in listOf(108, 168)) drawCircle(Ink.line, 17.dp.toPx(), p(x, 178))
                val pen = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                // Back: an arrow; Home: a little house.
                drawLine(Ink.paper, p(102, 178), p(114, 178), pen.width, StrokeCap.Round); drawLine(Ink.paper, p(102, 178), p(107, 173), pen.width, StrokeCap.Round); drawLine(Ink.paper, p(102, 178), p(107, 183), pen.width, StrokeCap.Round)
                drawLine(Ink.paper, p(160, 178), p(168, 171), pen.width, StrokeCap.Round); drawLine(Ink.paper, p(168, 171), p(176, 178), pen.width, StrokeCap.Round); drawRect(Ink.paper, p(163, 178), Size(10.dp.toPx(), 7.dp.toPx()))
                for (y in listOf(222, 252, 282)) for (x in listOf(108, 168)) drawCircle(Ink.line, 9.dp.toPx(), p(x, y))
                // From each button to its words.
                fun lead(vararg at: Pair<Int, Int>) = at.toList().zipWithNext { a, b -> drawLine(Ink.faint, p(a.first, a.second), p(b.first, b.second), 1.5.dp.toPx(), StrokeCap.Round) }
                lead(172 to 46, 226 to 52, 288 to 52)
                lead(159 to 88, 228 to 124, 288 to 124)
                lead(185 to 178, 214 to 178, 228 to 196, 288 to 196)
                lead(108 to 195, 108 to 204, 138 to 204, 138 to 264, 288 to 264)
            }
            for ((y, name, say) in keys) Column(Modifier.padding(start = 306.dp, top = y).fillMaxWidth()) {
                Txt(name, style = Type.heading)
                Txt(say, Modifier.padding(top = 2.dp), Type.body, Ink.soft, lines = 2)
            }
        }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Btn("Got it", { ui.back() }, icon = Icons2.Check, focus = done)
            Txt("This is in Settings if you want it again.", style = Type.small, color = Ink.faint)
        }
    }
}

/** The same page for a computer. */
@Composable
private fun Shortcuts() {
    val ui = LocalUi.current
    val mouse = listOf("Click" to "Opens it. In Live TV the first click plays a channel in the corner, the next one fills the window.", "Right-click" to "More for a channel, a movie or a list, such as adding a favourite.",
        "Wheel" to "Scrolls. While you watch, it changes the volume.", "Click the picture" to "Pauses, and plays again.", "Double-click it" to "Full screen, and back.")
    val keys = listOf("Arrows, Enter" to "Move around and open, as on a TV. While you watch live TV, up and down change the channel.", "Esc" to "One step back.", "Space" to "Pauses, and plays again.", "F or F11" to "Full screen, and back.",
        "M" to "Mutes.", "Page Up, Page Down" to "Next and previous channel.", "Numbers" to "Go straight to a channel.", "L" to "The channel you were on before.")
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY + 6.dp)) {
        Txt("Mouse and keyboard", style = Type.display)
        Row(Modifier.padding(top = 22.dp).weight(1f), Arrangement.spacedBy(48.dp)) {
            for ((title, list) in listOf("Mouse" to mouse, "Keyboard" to keys)) Column(Modifier.weight(1f), Arrangement.spacedBy(13.dp)) {
                Txt(title, style = Type.heading)
                for ((name, say) in list) Row { Txt(name, Modifier.width(150.dp), Type.body, weight = FontWeight.Medium); Txt(say, Modifier.weight(1f), Type.body, Ink.soft, lines = 3) }
            }
        }
        Btn("Got it", { ui.back() }, Modifier.padding(bottom = 32.dp), icon = Icons2.Check, main = true)
    }
}
