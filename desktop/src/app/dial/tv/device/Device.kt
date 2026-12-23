package app.dial.tv.device

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.awt.Toolkit
import java.awt.Point
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import coil3.request.ImageRequest
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import java.awt.image.BufferedImage
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The parts of the app that differ from one device to the next: this is Windows' side. */
object Device {
    const val kind = "computer"
    val hands = Hands.MOUSE
    val version: String = System.getProperty("dial.version") ?: "dev"
}

object Journal {
    private fun line(level: Char, text: String) = System.err.println("${LocalTime.now().truncatedTo(ChronoUnit.MILLIS)} $level $text")
    fun d(text: String) = line('D', text)
    fun i(text: String) = line('I', text)
    fun w(text: String, e: Throwable? = null) = line('W', if (e == null) text else "$text: $e")
}

fun newPullParser(): XmlPullParser = KXmlParser()

fun imageOf(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, width, height, pixels, 0, width) }.toComposeImageBitmap()

fun ImageRequest.Builder.readable() = this

fun coil3.BitmapImage.argb(x: Int, y: Int): Int = bitmap.getColor(x, y)

/** Who gets Escape: the newest screen that asked for it. */
object BackKeys {
    private val waiting = ArrayList<() -> Boolean>()
    internal fun add(f: () -> Boolean) { waiting += f }
    internal fun remove(f: () -> Boolean) { waiting -= f }
    fun press(): Boolean = waiting.asReversed().toList().any { it() }
}

@Composable
fun OnBack(enabled: Boolean = true, act: () -> Unit) {
    val on by rememberUpdatedState(enabled); val now by rememberUpdatedState(act)
    DisposableEffect(Unit) { val f = { if (on) now(); on }; BackKeys.add(f); onDispose { BackKeys.remove(f) } }
}

@Composable
fun rememberVoice(prompt: String, heard: (String) -> Unit): (() -> Unit)? = null

/** Windows repeats key-downs while a key is held and doesn't say so; the window counts them here. */
object Held {
    private var key: Long? = null; private var since = 0L
    var first = true; private set
    val long: Boolean get() = !first && System.nanoTime() - since > 450_000_000
    fun down(k: Key) { first = key != k.keyCode; if (first) { key = k.keyCode; since = System.nanoTime() } }
    fun up() { key = null }
}

val KeyEvent.first: Boolean get() = Held.first
val KeyEvent.held: Boolean get() = Held.long
val KeyEvent.typed: Char get() = utf16CodePoint.let { if (it in 1..0xFFFE) it.toChar() else '\u0000' }
/** What a key means while something plays: letters count too, since there's nothing to type in. */
val KeyEvent.shortcut: Press get() = when (key) {
    Key.Spacebar, Key.K -> Press.PLAY_PAUSE
    Key.M -> Press.MUTE
    Key.F -> Press.WIDE
    Key.L -> Press.LAST_CHANNEL
    Key.I -> Press.INFO
    Key.C -> Press.MENU
    Key.N -> Press.NEXT
    Key.P -> Press.PREVIOUS
    else -> press
}
val KeyEvent.press: Press get() = when (key) {
    Key.DirectionUp -> Press.UP
    Key.DirectionDown -> Press.DOWN
    Key.DirectionLeft -> Press.LEFT
    Key.DirectionRight -> Press.RIGHT
    Key.Enter, Key.NumPadEnter -> Press.OK
    Key.Menu -> Press.MENU
    Key.PageUp -> Press.CHANNEL_UP
    Key.PageDown -> Press.CHANNEL_DOWN
    Key.MediaPlayPause -> Press.PLAY_PAUSE
    Key.MediaPlay -> Press.PLAY
    Key.MediaPause -> Press.PAUSE
    Key.MediaStop -> Press.STOP
    Key.MediaFastForward -> Press.FORWARD
    Key.MediaRewind -> Press.REWIND
    Key.MediaNext -> Press.NEXT
    Key.MediaPrevious -> Press.PREVIOUS
    Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
    Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9 -> Press.DIGIT
    Key.Backspace -> Press.ERASE
    else -> Press.OTHER
}

private val bar = ScrollbarStyle(48.dp, 8.dp, RoundedCornerShape(4.dp), 200, Color(0x33FFFFFF), Color(0x80FFFFFF))
/** A bar beside a long list, to see how far down it is and to drag. */
@Composable fun BoxScope.Scroller(state: LazyListState) { if (state.canScrollForward || state.canScrollBackward) VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp).offset(x = 10.dp).zIndex(1f), style = bar) }
@Composable fun BoxScope.Scroller(state: LazyGridState) { if (state.canScrollForward || state.canScrollBackward) VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp, horizontal = 8.dp).zIndex(1f), style = bar) }

private val none by lazy { PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none")) }
fun Modifier.hideCursor(on: Boolean): Modifier = if (on) pointerHoverIcon(none) else this
