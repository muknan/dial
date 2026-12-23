package app.dial.tv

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
    val library = Library(Prefs(FileStore(File(home, "settings.json")), WindowsVault), Db(JdbcSql(File(home, "dial.db"))), http, scope, picturesFrom = picturesFrom, clock = clock)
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
class Desk(private val app: DialPc, private val isWide: () -> Boolean, private val wide: (Boolean) -> Unit) {
    fun before(e: KeyEvent): Boolean {
        if (e.type == KeyEventType.KeyDown) Held.down(e.key) else if (e.type == KeyEventType.KeyUp) Held.up()
        if (e.type != KeyEventType.KeyDown || !Held.first) return false
        return when (e.key) { Key.F11 -> { wide(!isWide()); true }; else -> false }
    }
    fun after(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || e.key != Key.Escape || !Held.first) return false
        if (BackKeys.press()) return true
        if (isWide()) wide(false) else app.ui.back()
        return true
    }

    @Composable
    fun Content(width: Int, height: Int) {
        val ui = app.ui; val play = app.playback
        // The screens were drawn for a television 960 units wide. A desk is closer than a couch, so more fits.
        val scale = minOf(width / 1180f, height / 664f).coerceAtLeast(0.6f)
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) { App(ui) { m -> Picture(app.engine, m) } }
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
    Logos.source = { Thread.currentThread().contextClassLoader.getResourceAsStream("logos.txt")!!.bufferedReader() }
    application {
        val app = remember { DialPc(home).also { a -> SingletonImageLoader.setSafe(a::pictures) } }
        val window = rememberWindowState(width = 1280.dp, height = 760.dp)
        var before by remember { mutableStateOf(WindowPlacement.Floating) }
        val desk = remember { Desk(app, { window.placement == WindowPlacement.Fullscreen }) { on -> if (on) { before = window.placement; window.placement = WindowPlacement.Fullscreen } else window.placement = before } }
        Window({ app.playback.stop(); app.engine.release(); exitApplication() }, window, title = "Dial", onPreviewKeyEvent = desk::before, onKeyEvent = desk::after) {
            val px = LocalWindowInfo.current.containerSize
            desk.Content(px.width, px.height)
        }
    }
}
