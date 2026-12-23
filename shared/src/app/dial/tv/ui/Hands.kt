package app.dial.tv.ui

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dial.tv.device.Device
import app.dial.tv.device.Hands
import kotlinx.coroutines.launch

val byRemote = Device.hands == Hands.REMOTE
val byMouse = Device.hands == Hands.MOUSE

/** The mouse or a finger was used last, not keys: nothing lights up or scrolls by itself then. */
object Pointing { var on by mutableStateOf(!byRemote) }

/** The same instruction for whatever is in the viewer's hand. */
object Say {
    val press = if (byRemote) "Press OK" else if (byMouse) "Click" else "Tap"
    fun hold(what: String) = if (byRemote) "hold OK on $what" else if (byMouse) "right-click $what" else "hold $what"
    fun more(what: String) = hold(what).replaceFirstChar(Char::uppercase)
}

/** The window the app is in, on devices that have one. */
interface Screen { val wide: Boolean; fun wide(on: Boolean) }

/** Where a page was scrolled to, so coming back with the mouse finds it as it was left. */
@Composable
fun rememberPlace(id: String): LazyListState {
    val ui = LocalUi.current
    val state = remember(id) { ui.places[id]?.takeIf { Pointing.on }?.let { LazyListState(it.first, it.second) } ?: LazyListState() }
    LeaveEffect { ui.places[id] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    return state
}

/** A row that runs off the side. With a mouse, an arrow at either end moves it on by most of a screen. */
@Composable
fun SideRow(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, arrow: Dp = 40.dp, always: Boolean = false, content: LazyListScope.() -> Unit) {
    if (!byMouse) return LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, content = content)
    val hover = remember { MutableInteractionSource() }; val over by hover.collectIsHoveredAsState(); val scope = rememberCoroutineScope()
    fun move(way: Int) { scope.launch { state.animateScrollBy(way * state.layoutInfo.viewportSize.width * .8f) } }
    // Buttons keep clear of their arrows: those stand beside the row, and the row fades out where it goes on.
    if (always) return Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (state.canScrollBackward) Arrow(false, Modifier, arrow) { move(-1) }
        Box(Modifier.weight(1f).fading(state)) { LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, content = content) }
        if (state.canScrollForward) Arrow(true, Modifier, arrow) { move(1) }
    }
    Box(Modifier.fillMaxWidth().hoverable(hover)) {
        LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, content = content)
        if (over && state.canScrollBackward) Arrow(false, Modifier.align(Alignment.CenterStart).padding(start = 6.dp), arrow) { move(-1) }
        if (over && state.canScrollForward) Arrow(true, Modifier.align(Alignment.CenterEnd).padding(end = 14.dp), arrow) { move(1) }
    }
}

private fun Modifier.fading(state: LazyListState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent(); val w = 36.dp.toPx()
    if (state.canScrollBackward) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, w), Offset.Zero, Size(w, size.height), blendMode = BlendMode.DstIn)
    if (state.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - w, size.width), Offset(size.width - w, 0f), Size(w, size.height), blendMode = BlendMode.DstIn)
}

/** One under the other, as many as fit whole; the rest stay away instead of being cut through the middle. */
@Composable
fun Whole(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { all, c ->
    var y = 0; val fit = all.map { it.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)) }.takeWhile { y += it.height; y <= c.maxHeight }
    layout(c.maxWidth, fit.sumOf { it.height }.coerceIn(c.minHeight, c.maxHeight)) { var at = 0; for (p in fit) { p.placeRelative(0, at); at += p.height } }
}

@Composable
private fun Arrow(forward: Boolean, modifier: Modifier, size: Dp, act: () -> Unit) {
    val hover = remember { MutableInteractionSource() }; val over by hover.collectIsHoveredAsState(); val go by rememberUpdatedState(act)
    Box(modifier.size(size).clip(CircleShape).background(if (over) Ink.paper else Color(0xF01D2129)).border(1.dp, Color(0xFF4A505D), CircleShape).hoverable(hover)
        .pointerInput(Unit) { detectTapGestures { go() } }.semantics { contentDescription = if (forward) "More to the right" else "Back to the left" }, Alignment.Center) {
        Glyph(if (forward) Icons2.Later else Icons2.Earlier, size = size * .6f, tint = if (over) Ink.page else Ink.paper)
    }
}

/** A line that can be dragged or clicked: where a movie is, or how loud. */
@Composable
fun Slide(value: Float, label: String, modifier: Modifier = Modifier, height: Dp = 5.dp, color: Color = Ink.live, move: (Float) -> Unit) {
    val go by rememberUpdatedState(move); val hover = remember { MutableInteractionSource() }; val over by hover.collectIsHoveredAsState()
    BoxWithConstraints(modifier.height(26.dp).hoverable(hover).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(); down.consume()
            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
            go(at(down.position.x))
            while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; c.consume(); if (!c.pressed) break; go(at(c.position.x)) }
        }
    }.semantics { contentDescription = label }, Alignment.CenterStart) {
        Line(value, Modifier.fillMaxWidth(), if (over) height + 2.dp else height, color)
        Box(Modifier.offset(x = (maxWidth - 14.dp) * value.coerceIn(0f, 1f)).size(14.dp).clip(CircleShape).background(Ink.paper))
    }
}

/** Speaker and slider: a computer or phone has no remote to turn it up with. */
@Composable
fun Volume() {
    val play = LocalUi.current.play; val off = play.muted || play.volume == 0f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Round(if (off) Icons2.Mute else Icons2.Loud, if (off) "Sound on" else "Mute") { play.mute() }
        Slide(if (play.muted) 0f else play.volume, "Volume", Modifier.width(96.dp), 4.dp, Ink.paper) { play.loud(it) }
    }
}

/** A button that is only an icon, for the few everybody knows. */
@Composable
fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier, act: () -> Unit) =
    Pressable(act, modifier.size(40.dp), shape = CircleShape, label = label) { Glyph(icon, Modifier.align(Alignment.Center), 22.dp) }
