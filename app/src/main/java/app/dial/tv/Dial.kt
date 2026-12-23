package app.dial.tv

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.view.SurfaceView
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import app.dial.tv.core.Logos
import app.dial.tv.core.Places
import app.dial.tv.core.Topic
import app.dial.tv.data.AndroidSql
import app.dial.tv.data.AndroidStore
import app.dial.tv.data.Db
import app.dial.tv.data.KeystoreVault
import app.dial.tv.data.Library
import app.dial.tv.data.Prefs
import app.dial.tv.player.Engine
import app.dial.tv.player.ExoEngine
import app.dial.tv.player.Playback
import app.dial.tv.player.Status
import app.dial.tv.setup.PhoneSetup
import app.dial.tv.setup.TvHome
import app.dial.tv.ui.App
import app.dial.tv.ui.Ui
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Builds the app's parts once; tests swap in their own. */
open class DialApp : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", "Dial/${BuildConfig.VERSION_NAME} (Android TV)").build()) }.build()
    }
    open val library: Library by lazy { Library(Prefs(AndroidStore(this), KeystoreVault), Db(AndroidSql(this)), http, scope, picturesFrom = "https://api.tvmaze.com/") }
    override fun onCreate() { super.onCreate(); Logos.source = { assets.open("logos.txt").bufferedReader() } }
    open fun engine(c: Context): Engine = ExoEngine(c, http)
    open fun online(): Boolean {
        val m = getSystemService(ConnectivityManager::class.java)
        return m.getNetworkCapabilities(m.activeNetwork ?: return false)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    /** Puts the viewer's channels and half-watched titles on the TV's own home screen. Nothing adult ever goes there. */
    open suspend fun showOnTvHome() = withContext(Dispatchers.IO) {
        val favs = (library.favs.mapNotNull(library.byKey::get) + library.chosen.flatMap { it.channels }).distinctBy { it.key }.filter { it.topic != Topic.ADULT && it.place != Places.ADULT }
        val halfway = library.continuing.filter { p -> library.db.sources(p.kind, p.titleKey).none { it.place == Places.ADULT } }
        TvHome.update(this@DialApp, library.prefs.onTvHome && library.signedIn, favs, { c -> library.nowOn(c)?.title.orEmpty() }, halfway)
    }

    open fun homeAddress(): String? = PhoneSetup.homeAddress()

    /** The moving picture with its captions, which move up by [lift] pixels while the player's bar is under them. */
    @OptIn(UnstableApi::class)
    @Composable
    open fun Picture(engine: Engine, modifier: Modifier, lift: Int) = AndroidView({ c ->
        FrameLayout(c).apply {
            val fill = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            val surface = SurfaceView(c); val words = SubtitleView(c)
            words.setStyle(CaptionStyleCompat(Color.WHITE, 0x99000000.toInt(), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null))
            words.setFractionalTextSize(0.05f)
            addView(surface, fill); addView(words, fill); (engine as ExoEngine).attach(surface, words)
            isFocusable = false; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }, modifier) { v ->
        val words = v.getChildAt(1); val own = words.height * SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
        words.animate().translationY(-(lift - own).coerceAtLeast(0f)).setDuration(150)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        // Logos often sit on slow or dead servers: keep them from crowding out everything else.
        val pictures = http.newBuilder().dispatcher(Dispatcher().apply { maxRequests = 12; maxRequestsPerHost = 6 }).readTimeout(15, TimeUnit.SECONDS).build()
        return ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { pictures })) }
            .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("pictures")).maxSizeBytes(250L shl 20).build() }.crossfade(180).build()
    }
}

class MainActivity : ComponentActivity() {
    lateinit var ui: Ui; private set
    private lateinit var playback: Playback
    private lateinit var engine: Engine
    private var resumeLive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as DialApp
        engine = app.engine(this)
        playback = Playback(app.library, engine, app.scope, app::online)
        ui = Ui(app.library, playback, app.scope, openLink = ::openLink, homeAddress = app::homeAddress)
        if (savedInstanceState == null) follow(intent.data)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!ui.back()) { playback.stop(); finish() } }
        })
        setContent {
            App(ui) { m -> app.Picture(engine, m, ui.bar) }
            val lib = app.library
            LaunchedEffect(lib.loaded, lib.favs, lib.prefs.packs, lib.prefs.packsOut, lib.continuing, lib.guideVersion, lib.prefs.onTvHome, lib.signedIn) { if (lib.loaded) { delay(3000); app.showOnTvHome() } }
            LaunchedEffect(app.library.prefs.captions) { (engine as? ExoEngine)?.preferences("en", app.library.prefs.captions) }
            LaunchedEffect(Unit) {
                snapshotFlow { playback.status in setOf(Status.OPENING, Status.PLAYING, Status.WAITING) && !playback.paused }.collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    /** Opened from the TV's home screen: straight to the channel, or back to where the movie was. */
    private fun follow(link: Uri?) {
        if (link?.scheme != "dial") return
        val lib = ui.lib; val at = link.pathSegments
        ui.scope.launch {
            snapshotFlow { lib.loaded }.first { it }
            when (link.host) {
                "channel" -> lib.byKey[at.getOrNull(0)]?.let { c -> ui.watch(c, lib.favs.mapNotNull(lib.byKey::get)) } ?: ui.say("That channel is no longer available.")
                "resume" -> lib.continuing.firstOrNull { it.kind.name == at.getOrNull(0) && it.titleKey == at.getOrNull(1) }?.let { ui.resume(it) }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (intent.data?.scheme == "dial") last = null; follow(intent.data) }

    private fun openLink(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess

    /** Leaving the app frees the provider's one allowed stream; coming back picks the channel up again. */
    override fun onStop() {
        super.onStop(); leftAt = ui.lib.clock()
        resumeLive = playback.isLive && playback.fullScreen
        if (playback.isLive) { val c = playback.channel; playback.stop(); if (resumeLive) last = c } else if (playback.item != null && !playback.paused) playback.togglePause()
    }
    private var last: app.dial.tv.core.Channel? = null
    private var leftAt = 0L
    private var returned = false
    override fun onStart() {
        super.onStart(); last?.let { playback.live(it); playback.full(true) }; last = null
        if (leftAt > 0) { returned = true; ui.returned(ui.lib.clock() - leftAt) }
    }
    /** Android hands focus to the side menu when the window comes back; the page takes it again. */
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has && returned) { returned = false; ui.refocus++ } }
    override fun onDestroy() { playback.stop(); engine.release(); super.onDestroy() }
}
