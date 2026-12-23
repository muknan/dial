package app.dial.tv

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.WindowPosition
import app.dial.tv.device.FullScreen
import app.dial.tv.device.NearClock
import app.dial.tv.device.OnlyOne
import app.dial.tv.device.darkFrame
import app.dial.tv.device.darkInside
import app.dial.tv.device.lastPlace
import app.dial.tv.device.mark
import java.awt.Dimension
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.dial.tv.ui.Screen
import app.dial.tv.ui.Pointing
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.dial.tv.core.Logos
import app.dial.tv.data.Db
import app.dial.tv.data.FileStore
import app.dial.tv.data.JdbcSql
import app.dial.tv.data.Library
import app.dial.tv.data.Prefs
import app.dial.tv.data.WindowsVault
import app.dial.tv.device.BackKeys
import app.dial.tv.device.Device
import app.dial.tv.device.Held
import app.dial.tv.player.MpvEngine
import app.dial.tv.player.Playback
import app.dial.tv.player.Status
import app.dial.tv.setup.PhoneSetup
import app.dial.tv.ui.App
import app.dial.tv.ui.Ui
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.sun.jna.Library as Native32
import com.sun.jna.Native
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import java.awt.Desktop
import java.io.File
import java.net.NetworkInterface
import java.net.URI
import java.util.concurrent.TimeUnit

private interface Kernel32 : Native32 { fun SetThreadExecutionState(flags: Int): Int }

/** Builds the app's parts once. Everything it keeps is in one folder. */
class DialPc(val home: File, clock: () -> Long = System::currentTimeMillis, picturesFrom: String = "https://api.tvmaze.com/") {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", "Dial/${Device.version} (Windows)").build()) }.build()
    val store = FileStore(File(home, "settings.json"))
    val library = Library(Prefs(store, WindowsVault), Db(JdbcSql(File(home, "dial.db"))), http, scope, picturesFrom = picturesFrom, clock = clock)
    val engine = MpvEngine(scope)
    val playback = Playback(library, engine, scope, ::online)
    val ui = Ui(library, playback, scope, openLink = { runCatching { Desktop.getDesktop().browse(URI(it)) }.isSuccess }, homeAddress = PhoneSetup::homeAddress)

    private fun online() = runCatching { NetworkInterface.getNetworkInterfaces().asSequence().any { it.isUp && !it.isLoopback && it.inetAddresses.hasMoreElements() } }.getOrDefault(true)

    fun pictures(context: coil3.PlatformContext): ImageLoader {
        val pictures = http.newBuilder().dispatcher(Dispatcher().apply { maxRequests = 12; maxRequestsPerHost = 6 }).readTimeout(15, TimeUnit.SECONDS).build()
        return ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { pictures })) }
            .diskCache { DiskCache.Builder().directory(File(home, "pictures").toOkioPath()).maxSizeBytes(250L shl 20).build() }.crossfade(180).build()
    }
}

/** The moving picture. mpv draws it at exactly this size, captions included. */
@Composable
private fun Picture(engine: MpvEngine, modifier: Modifier) = Canvas(modifier.onSizeChanged { engine.wants(it.width, it.height) }) {
    val f = engine.frame ?: return@Canvas
    drawIntoCanvas { it.nativeCanvas.drawImageRect(f, Rect.makeWH(f.width.toFloat(), f.height.toFloat()), Rect.makeWH(size.width, size.height), FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), null, true) }
}

/** The whole window's contents, and what its keys do. The window itself only knows how to go full screen. */
class Desk(private val app: DialPc, private val isWide: () -> Boolean, private val setWide: (Boolean) -> Unit) {
    init { app.ui.window = object : Screen { override val wide get() = isWide(); override fun wide(on: Boolean) = setWide(on) } }
    private val arrows = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Tab)
    fun before(e: KeyEvent): Boolean {
        if (e.type == KeyEventType.KeyDown) Held.down(e.key) else if (e.type == KeyEventType.KeyUp) Held.up()
        if (e.type == KeyEventType.KeyDown && e.key in arrows) Pointing.on = false
        if (e.type != KeyEventType.KeyDown || !Held.first) return false
        return when (e.key) { Key.F11 -> { setWide(!isWide()); true }; else -> false }
    }
    fun after(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || e.key != Key.Escape || !Held.first) return false
        back(); return true
    }

    /** Esc, and the mouse's own back button. A window that fills the screen gets its size back before the picture closes. */
    private fun back() {
        val ui = app.ui
        if (ui.panel != null) ui.back() else if (BackKeys.press()) Unit else if (ui.play.fullScreen && isWide()) setWide(false) else if (!ui.back() && isWide()) setWide(false)
    }

    /** Notices whether the mouse or the keys are in use, before anything else sees the event. */
    @OptIn(ExperimentalComposeUiApi::class)
    private val watching = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            var at = Offset.Unspecified
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial); val to = e.changes.first().position
                if (e.type == PointerEventType.Press || e.type == PointerEventType.Scroll || e.type == PointerEventType.Move && at != Offset.Unspecified && to != at) Pointing.on = true
                if (e.type == PointerEventType.Press && e.button == PointerButton.Back) { e.changes.forEach { it.consume() }; back() }
                at = to
            }
        }
    }

    @Composable
    fun Content(width: Int, height: Int, screen: Float = 1f) {
        val ui = app.ui; val play = app.playback
        // The screens were drawn for a television 960 units wide. A desk is closer than a couch, so more fits, and past a point a bigger window shows more instead of everything larger.
        val scale = minOf(width / 1180f, height / 664f).coerceIn(0.6f, 1.3f * screen)
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) { Box(watching) { App(ui) { m -> Picture(app.engine, m) } } }
        LaunchedEffect(app.library.prefs.captions) { app.engine.captions(app.library.prefs.captions) }
        LaunchedEffect(ui.bar, height) { app.engine.lift(if (height > 0) ui.bar * 100 / height else 0) }
        LaunchedEffect(Unit) {
            val kernel = Native.load("kernel32", Kernel32::class.java)
            snapshotFlow { play.status in setOf(Status.OPENING, Status.PLAYING, Status.WAITING) && !play.paused }.collectLatest { on -> while (on) { kernel.SetThreadExecutionState(3); delay(30_000) } }
        }
    }
}

fun main() {
    val home = System.getProperty("dial.home")?.let(::File) ?: File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "Dial")
    val only = OnlyOne(home)
    if (!only.first) return only.callOther()
    Logos.source = { Thread.currentThread().contextClassLoader.getResourceAsStream("logos.txt")!!.bufferedReader() }
    window(DialPc(home), only)
}

fun window(app: DialPc, only: OnlyOne) {
    SingletonImageLoader.setSafe(app::pictures)
    application {
        val was = remember { lastPlace(app.store.text("window")) }
        val window = rememberWindowState(if (app.store.bool("windowMax") == true) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = if (was == null) WindowPosition(Alignment.Center) else WindowPosition(was.x.dp, was.y.dp), size = if (was == null) DpSize(1280.dp, 780.dp) else DpSize(was.width.dp, was.height.dp))
        var open by remember { mutableStateOf(true) }; var wide by remember { mutableStateOf<FullScreen?>(null) }; var shut by remember { mutableStateOf(0L) }
        val desk = remember { Desk(app, { wide?.on == true }) { wide?.set(it) } }
        val prefs = app.library.prefs
        fun reopen() { val away = System.currentTimeMillis() - shut; if (!open) { open = true; app.ui.returned(away) }; window.isMinimized = false; wide?.front() }
        lateinit var clock: NearClock
        // Gone at once for the viewer; the place in a movie is still being written down.
        fun quit() { open = false; clock.hide(); app.playback.stop(); app.scope.launch { delay(500); app.engine.release(); exitApplication() } }
        clock = remember { NearClock(::reopen, ::quit) }
        /** Closing stops what's playing, so the provider's stream is free, and leaves Dial beside the clock. */
        fun close() {
            wide?.set(false)
            if (!prefs.staysOpen || !clock.show()) return quit()
            app.playback.stop(); app.ui.ask(null); open = false; shut = System.currentTimeMillis()
            if (app.store.bool("toldNearClock") != true) { app.store.put("toldNearClock", true); clock.say("Dial is still on", "Click its icon near the clock to open it. Right-click the icon to quit.") }
        }
        // With the window closed, a reminder shows up where Windows shows its own.
        LaunchedEffect(Unit) { snapshotFlow { app.ui.panel?.takeIf { it.closesIn > 0 && !open } }.collectLatest { p -> if (p != null) clock.say(p.title, p.say) } }
        LaunchedEffect(open) { if (open) clock.hide() }
        Window(::close, window, visible = open, title = "Dial", onPreviewKeyEvent = desk::before, onKeyEvent = desk::after) {
            remember { wide = FullScreen(this.window); this.window.apply { minimumSize = Dimension(900, 580); iconImages = listOf(16, 20, 24, 32, 48, 64, 128, 256).map(::mark); darkInside(this) } }
            LaunchedEffect(Unit) { darkFrame(this@Window.window); darkInside(this@Window.window) }
            LaunchedEffect(Unit) { while (true) { delay(600); if (withContext(Dispatchers.IO) { only.called() }) reopen() } }
            LaunchedEffect(Unit) {
                snapshotFlow { Triple(window.placement, window.position, window.size) }.drop(1).collectLatest { (how, at, size) ->
                    delay(600)
                    if (wide?.on == true || !open) return@collectLatest
                    app.store.put("windowMax", how == WindowPlacement.Maximized)
                    if (how == WindowPlacement.Floating && at.isSpecified && !window.isMinimized) app.store.put("window", listOf(at.x, at.y, size.width, size.height).joinToString(",") { "${it.value.toInt()}" })
                }
            }
            val px = LocalWindowInfo.current.containerSize
            desk.Content(px.width, px.height, LocalDensity.current.density)
        }
    }
}
