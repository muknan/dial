package app.dial.tv.device

import androidx.compose.ui.Modifier
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.BoxScope
import android.content.Intent
import android.graphics.Bitmap
import android.speech.RecognizerIntent
import android.util.Log
import android.util.Xml
import android.view.KeyEvent.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.platform.LocalContext
import app.dial.tv.BuildConfig
import coil3.request.ImageRequest
import coil3.request.allowHardware
import org.xmlpull.v1.XmlPullParser

/** The parts of the app that differ from one device to the next: this is Android's side. */
object Device {
    val hands = Hands.REMOTE
    const val kind = "TV"
    const val version = BuildConfig.VERSION_NAME
}

object Journal {
    fun d(text: String) { Log.d("Dial", text) }
    fun i(text: String) { Log.i("Dial", text) }
    fun w(text: String, e: Throwable? = null) { Log.w("Dial", text, e) }
}

fun newPullParser(): XmlPullParser = Xml.newPullParser()

fun imageOf(pixels: IntArray, width: Int, height: Int): ImageBitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

/** The app looks at a logo's colours, which it can't do with a picture kept in graphics memory. */
fun ImageRequest.Builder.readable() = allowHardware(false)

fun coil3.BitmapImage.argb(x: Int, y: Int): Int = bitmap.getPixel(x, y)

@Composable
fun OnBack(enabled: Boolean = true, act: () -> Unit) = BackHandler(enabled, act)

/** Starts voice search, or null when the device has none. */
@Composable
fun rememberVoice(prompt: String, heard: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val ask = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, prompt) }
    val can = remember { ask.resolveActivity(context.packageManager) != null }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(heard) }
    return if (can) ({ listen.launch(ask) }) else null
}

/** The first event of a press, not one repeated while the key is held. */
val KeyEvent.first: Boolean get() = nativeKeyEvent.repeatCount == 0
val KeyEvent.held: Boolean get() = nativeKeyEvent.isLongPress || nativeKeyEvent.eventTime - nativeKeyEvent.downTime >= 450
/** The letter or digit on the key; the zero character when it has none. */
val KeyEvent.typed: Char get() = nativeKeyEvent.unicodeChar.toChar()
/** What a key means while something plays: on a keyboard, letters count too. */
val KeyEvent.shortcut: Press get() = press
val KeyEvent.press: Press get() = when (key.nativeKeyCode) {
    KEYCODE_DPAD_UP -> Press.UP
    KEYCODE_DPAD_DOWN -> Press.DOWN
    KEYCODE_DPAD_LEFT -> Press.LEFT
    KEYCODE_DPAD_RIGHT -> Press.RIGHT
    KEYCODE_DPAD_CENTER, KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER, KEYCODE_BUTTON_A -> Press.OK
    KEYCODE_MENU, KEYCODE_CAPTIONS -> Press.MENU
    KEYCODE_INFO -> Press.INFO
    KEYCODE_CHANNEL_UP, KEYCODE_PAGE_UP -> Press.CHANNEL_UP
    KEYCODE_CHANNEL_DOWN, KEYCODE_PAGE_DOWN -> Press.CHANNEL_DOWN
    KEYCODE_LAST_CHANNEL -> Press.LAST_CHANNEL
    KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_SPACE -> Press.PLAY_PAUSE
    KEYCODE_MEDIA_PLAY -> Press.PLAY
    KEYCODE_MEDIA_PAUSE -> Press.PAUSE
    KEYCODE_MEDIA_STOP -> Press.STOP
    KEYCODE_MEDIA_FAST_FORWARD -> Press.FORWARD
    KEYCODE_MEDIA_REWIND -> Press.REWIND
    KEYCODE_MEDIA_NEXT -> Press.NEXT
    KEYCODE_MEDIA_PREVIOUS -> Press.PREVIOUS
    in KEYCODE_0..KEYCODE_9 -> Press.DIGIT
    KEYCODE_DEL -> Press.ERASE
    else -> Press.OTHER
}

/** A mark beside a long list showing how far down it is; a remote has no use for one. */
@Composable fun BoxScope.Scroller(state: LazyListState) {}
@Composable fun BoxScope.Scroller(state: LazyGridState) {}
fun Modifier.hideCursor(on: Boolean): Modifier = this
