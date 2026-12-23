package app.dial.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import app.dial.tv.core.Logos
import app.dial.tv.core.Region
import app.dial.tv.data.Login
import coil3.SingletonImageLoader
import kotlinx.coroutines.launch
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.TimeZone
import javax.swing.SwingUtilities

/** The real Windows app drawn off-screen, with a pretend provider, a real mouse and keyboard, and real video. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class Stage(val width: Int = 1280, val height: Int = 720, signedIn: Boolean = true) : AutoCloseable {
    private val clips = System.getProperty("dial.clips")
    val provider = FakeProvider().apply { if (clips != null) { clip = File(clips, "clip.ts").takeIf { it.exists() }; film = File(clips, "film.mkv").takeIf { it.exists() } } }.start()
    private val home = kotlin.io.path.createTempDirectory("dial").toFile()
    private val began = System.currentTimeMillis()
    var skip = 0L
    val app: DialPc; private val scene: ImageComposeScene
    var wide = false; private set
    private val shots = File(System.getProperty("dial.shots") ?: "build/shots").apply { mkdirs() }
    val ui get() = app.ui; val lib get() = app.library; val play get() = app.playback

    init {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Halifax"))
        Logos.source = { Stage::class.java.classLoader.getResourceAsStream("logos.txt")!!.bufferedReader() }
        app = ui { DialPc(home, { provider.now + 20 * 60_000 + System.currentTimeMillis() - began + skip }, "") }
        SingletonImageLoader.setUnsafe(app::pictures)
        if (signedIn) {
            ui { app.scope.launch {
                lib.signIn(Login.parse(provider.url, "mary", "secret")!!)
                lib.prefs.places = listOf("CA", "US", "UK"); lib.prefs.region = Region.ATLANTIC; lib.prefs.seenPlayerHint = true; lib.prefs.seenRemote = true; lib.prefs.seenPick = true
                lib.load(); lib.refresh()
            } }
            until("the guide", 20_000, draw = false) { lib.prefs.guideAt != 0L }
        }
        val desk = Desk(app, { wide }) { wide = it }
        scene = ui { ImageComposeScene(width, height, Density(1f)) { Box(Modifier.fillMaxSize().onPreviewKeyEvent(desk::before).onKeyEvent(desk::after)) { desk.Content(width, height) } } }
        pause(1200)
    }

    fun <T> ui(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
    private fun frame() = ui { scene.render(System.nanoTime()) }
    fun pause(ms: Long = 350) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { frame().close(); Thread.sleep(12) } }
    fun until(what: String, ms: Long = 12_000, draw: Boolean = true, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ui(ok)) { if (draw) pause(60) else Thread.sleep(30); if (System.currentTimeMillis() > end) { if (draw) picture("FAILED-" + what.replace(' ', '-')); throw AssertionError("Waited too long for $what") } }
    }
    fun shot(name: String) {
        picture(name); if (ui { ui.panel != null }) return
        val bad = ui { scene.semanticsOwners.flatMap { crowded(it.unmergedRootSemanticsNode, 1f) } }; if (bad.isNotEmpty()) throw AssertionError("$name is crowded: ${bad.joinToString()}")
    }
    private fun picture(name: String) = frame().use { i -> File(shots, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) }

    /** Whether the screen is black around [at]. */
    fun black(at: Offset) = frame().use { i -> org.jetbrains.skia.Bitmap.makeFromImage(i).use { b -> (-40..40 step 10).all { d -> b.getColor(at.x.toInt() + d, at.y.toInt() + d / 2) and 0xFFFFFF == 0 } } }

    // ---- Keyboard and mouse ----
    private fun key(k: Key, t: KeyEventType, letter: Int) = ui { scene.sendKeyEvent(KeyEvent(k, t, letter)) }
    fun press(k: Key, times: Int = 1) = repeat(times) { key(k, KeyEventType.KeyDown, 0); key(k, KeyEventType.KeyUp, 0); pause(160) }
    fun type(s: String) = s.forEach { c -> val k = Key(java.awt.event.KeyEvent.getExtendedKeyCodeForChar(c.code)); key(k, KeyEventType.KeyDown, c.code)
        // The letter itself arrives as an event of its own, as it does from Windows.
        ui { scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, c.code, nativeEvent = java.awt.event.KeyEvent(java.awt.Label(), java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, c))) }
        key(k, KeyEventType.KeyUp, c.code); pause(40) }
    fun move(at: Offset) { ui { scene.sendPointerEvent(PointerEventType.Move, at) }; pause(120) }
    fun click(at: Offset, times: Int = 1) { move(at); repeat(times) { ui { scene.sendPointerEvent(PointerEventType.Press, at, button = androidx.compose.ui.input.pointer.PointerButton.Primary); }; Thread.sleep(20); ui { scene.sendPointerEvent(PointerEventType.Release, at, button = androidx.compose.ui.input.pointer.PointerButton.Primary) }; pause(60) }; pause(300) }
    fun rightClick(at: Offset) { move(at); ui { scene.sendPointerEvent(PointerEventType.Press, at, button = androidx.compose.ui.input.pointer.PointerButton.Secondary); scene.sendPointerEvent(PointerEventType.Release, at, button = androidx.compose.ui.input.pointer.PointerButton.Secondary) }; pause(350) }
    fun wheel(at: Offset, lines: Float, sideways: Boolean = false) { move(at); ui { scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = if (sideways) Offset(lines, 0f) else Offset(0f, lines)) }; pause(350) }

    // ---- Reading the screen ----
    private fun nodes(): List<SemanticsNode> = ui { val out = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { out += n; n.children.forEach(::go) }; scene.semanticsOwners.forEach { go(it.unmergedRootSemanticsNode) }; out }
    private fun words(n: SemanticsNode) = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" | ")
    fun find(text: String, nth: Int = 0): Offset = nodes().filter { text.lowercase() in words(it).lowercase() }.sortedBy { if (words(it) == text) 0 else 1 }.map { it.boundsInRoot }.filter { it.width > 0 && it.height > 0 }.getOrNull(nth)?.center ?: run { shot("FAILED-find"); throw AssertionError("“$text” isn't on screen") }
    fun has(text: String) = nodes().any { text.lowercase() in words(it).lowercase() && it.boundsInRoot.width > 0 }
    fun click(text: String, nth: Int = 0) = click(find(text, nth))
    private fun all(x: SemanticsNode): String = (listOf(words(x)) + x.children.map { all(it) }).filter { it.isNotEmpty() }.joinToString(" | ")
    /** The words of whatever the keyboard is on right now. */
    fun focus(): String {
        val n = nodes().lastOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.getOrNull(SemanticsProperties.IsTraversalGroup) != true } ?: return "nothing"
        return ui { all(n) }
    }

    override fun close() { runCatching { ui { play.stop(); app.engine.release(); scene.close() } }; Thread.sleep(900); runCatching { ui { lib.db.close() } }; provider.stop(); home.deleteRecursively() }
}
