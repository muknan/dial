package app.dial.tv

import app.dial.tv.data.AndroidSql
import app.dial.tv.data.AndroidStore
import androidx.compose.ui.test.hasText
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import kotlin.concurrent.thread
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextReplacement
import app.dial.tv.core.Region
import app.dial.tv.data.Db
import app.dial.tv.data.Kind
import app.dial.tv.data.Library
import app.dial.tv.data.Login
import app.dial.tv.data.Prefs
import app.dial.tv.player.Engine
import app.dial.tv.player.Failure
import app.dial.tv.player.Status
import app.dial.tv.ui.Page
import app.dial.tv.ui.Tab
import app.dial.tv.ui.Ui
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.TimeZone

/** The real app with invented channels, drawn-up pictures and a pretend player. */
class TourApp : DialApp() {
    val engine = FakeEngine()
    var clock = FakeProvider().now + 20 * 60_000
    var connected = true
    override val library: Library by lazy { Library(Prefs(AndroidStore(this), PlainVault), Db(AndroidSql(this)), http, scope, clock = { clock }) }
    override fun engine(c: Context): Engine = engine
    override fun online() = connected
    override fun homeAddress() = "127.0.0.1"
    override suspend fun showOnTvHome() {}
    /** Bright at the bottom on purpose: the worst case for reading words over a picture. */
    @Composable override fun Picture(engine: Engine, modifier: Modifier, lift: Int) = Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF2E5E7E), Color(0xFF9CC4CF), Color(0xFFF2E3C2)))))

    override fun newImageLoader(context: Context) = ImageLoader.Builder(context).components {
        add(Interceptor { chain -> draw(chain) })
    }.build()

    private fun draw(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data.toString(); val n = url.hashCode()
        if (n % 7 == 0) return ErrorResult(null, chain.request, Exception("no such picture"))
        val logo = "/logo/" in url || "tv-logos" in url; val w = if (logo) 240 else 400; val h = if (logo) 130 else 600
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val hue = Math.floorMod(n, 360).toFloat()
        fun tone(s: Float, v: Float, turn: Float = 0f) = android.graphics.Color.HSVToColor(floatArrayOf((hue + turn) % 360, s, v))
        if (logo) c.drawRoundRect(20f, 35f, 220f, 95f, 20f, 20f, Paint().apply { color = tone(.65f, .85f) })
        else {
            c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 120f, 600f, tone(.45f, .75f), tone(.7f, .22f, 40f), Shader.TileMode.CLAMP) })
            c.drawCircle(270f, 190f, 80f, Paint().apply { color = tone(.25f, .95f, 30f); isAntiAlias = true })
        }
        return SuccessResult(b.asImage(), chain.request, DataSource.MEMORY)
    }
}

/**
 * Walks the whole app with a remote's keys, checks where each press lands and saves a picture of every screen.
 * Pictures go to the build folder's shots/.
 */
abstract class Tour {
    protected val provider = FakeProvider().start()
    protected val shots = File(System.getProperty("dial.shots") ?: "build/shots").apply { mkdirs() }
    protected val app get() = RuntimeEnvironment.getApplication() as TourApp
    protected val lib get() = app.library
    protected val engine get() = app.engine

    /** Each test says before the app opens whether someone is already signed in. */
    protected var before: suspend () -> Unit = {}
    @get:Rule(order = 0) val zone = object : ExternalResource() {
        override fun before() { TimeZone.setDefault(TimeZone.getTimeZone("America/Halifax")) }
    }
    @get:Rule(order = 1) val signIn = org.junit.rules.TestRule { base, d -> object : org.junit.runners.model.Statement() {
        override fun evaluate() { if (!d.methodName.startsWith("first")) seed(); base.evaluate() }
    } }
    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()
    protected val ui: Ui get() = compose.activity.ui
    protected val play get() = ui.play

    protected fun seed() {
        val lib = lib
        app.scope.launch {
            lib.signIn(Login.parse(provider.url, "mary", "secret")!!)
            lib.prefs.places = listOf("CA", "US", "UK"); lib.prefs.region = Region.ATLANTIC; lib.prefs.seenPlayerHint = true; lib.prefs.seenRemote = true; lib.prefs.seenPick = true
            lib.load(); lib.refresh()
        }
        val until = System.currentTimeMillis() + 20_000
        while (lib.prefs.guideAt == 0L) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10); check(System.currentTimeMillis() < until) { "the guide never arrived" } }
    }

    @After fun close() { provider.stop() }

    // ---- The remote ----

    protected fun pause(ms: Long = 450) {
        var left = ms
        while (left > 0) { compose.mainClock.advanceTimeBy(50); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(3); left -= 50 }
        compose.waitForIdle()
    }
    protected fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { pause(100); if (System.currentTimeMillis() > end) { shot("FAILED-" + what.replace(' ', '-')); throw AssertionError("never happened: $what (focus: ${focus()})") } } }
    protected fun send(code: Int, action: Int, repeat: Int = 0, down: Long, at: Long) = compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(down, at, action, code, repeat)) }
    protected fun press(vararg codes: Int) = codes.forEach { k -> val t = SystemClock.uptimeMillis(); send(k, KeyEvent.ACTION_DOWN, 0, t, t); send(k, KeyEvent.ACTION_UP, 0, t, t + 40); pause(200) }
    protected fun hold(k: Int, repeats: Int = 12) { val t = SystemClock.uptimeMillis(); send(k, KeyEvent.ACTION_DOWN, 0, t, t); for (i in 1..repeats) { send(k, KeyEvent.ACTION_DOWN, i, t, t + 400 + i * 50L); pause(50) }; send(k, KeyEvent.ACTION_UP, 0, t, t + 500 + repeats * 50L); pause(250) }
    protected val up = KeyEvent.KEYCODE_DPAD_UP; protected val down = KeyEvent.KEYCODE_DPAD_DOWN; protected val left = KeyEvent.KEYCODE_DPAD_LEFT; protected val right = KeyEvent.KEYCODE_DPAD_RIGHT
    protected val ok = KeyEvent.KEYCODE_DPAD_CENTER; protected val back = KeyEvent.KEYCODE_BACK

    /** The words of whatever the remote is on right now. */
    protected fun focus(): String = compose.onAllNodes(isFocused(), useUnmergedTree = false).fetchSemanticsNodes().lastOrNull { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) != true }?.config?.let { c ->
        (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" | ") } ?: "nothing"
    protected fun onScreen(t: String) = compose.onAllNodesWithText(t, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    protected fun expectFocus(words: String) = assertTrue("expected focus on “$words” but it's on “${focus()}”", words.lowercase() in focus().lowercase())
    protected fun expect(words: String) = assertTrue("“$words” isn't on screen", onScreen(words))
    protected fun shot(name: String) { pause(300); val b = compose.onRoot().captureToImage().asAndroidBitmap(); File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (name.startsWith("FAILED") || ui.panel != null || name.endsWith("menu")) return // the menu lies over the page on purpose
        val bad = crowded(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode(), compose.density.density); if (bad.isNotEmpty()) throw AssertionError("$name is crowded: ${bad.joinToString()}")
    }
    /** Presses until focus is on these words, so a tour doesn't depend on how many rows there are. */
    protected fun reach(words: String, key: Int, most: Int = 40) { repeat(most) { if (words.lowercase() in focus().lowercase()) return; press(key) }; shot("FAILED-reach"); throw AssertionError("“$words” can't be reached; stopped on “${focus()}”") }
    protected fun tab(t: Tab) { compose.runOnUiThread { ui.go(t) }; pause(700) }
    protected fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    protected fun away(minutes: Int) { compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); pause(); app.clock += minutes * 60_000L; compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); pause(600) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TourApp::class, qualifiers = "w960dp-h540dp-land-television-xhdpi-notouch-dpad")
class LiveTourTest : Tour() {
    @Test fun `home`() {
        val tsn = lib.channels.first { it.name == "TSN 4" }
        compose.runOnUiThread { for (n in listOf("CBC Halifax", "TSN 4", "CTV Atlantic", "Global Maritimes", "CBC News Network")) lib.channels.firstOrNull { it.name == n }?.let(lib::toggleFav); lib.watched(tsn); lib.watched(lib.channels[0]); lib.follow("Canadiens", true) }
        pause(900); shot("10-home"); expectFocus("Watch")
        press(right); expectFocus("Something else"); val was = ui.pick; press(ok); pause(); assertNotEquals("the big card moves on", was, ui.pick); expectFocus("Something else"); shot("10-something-else")
        press(left); expectFocus("Watch"); press(left); expectFocus("Home"); shot("15-menu"); press(right); expectFocus("Watch")
        press(down); expectFocus("CBC Halifax"); press(right, right); shot("11-home-along"); val card = focus()
        press(down); shot("12-home-teams"); press(down); shot("12-home-movies"); press(down); shot("13-home-lower"); press(down, down); shot("14-home-bottom"); press(down, down); shot("14-home-end")
        press(back); pause(); expectFocus("Watch"); assertFalse("Back from the bottom of Home goes to its top, not out of the app", compose.activity.isFinishing)
        press(left); expectFocus("Home"); press(back); pause(); expectFocus("Watch"); assertFalse("Back closes the menu first", compose.activity.isFinishing); press(down); expectFocus(card)
        press(up); expectFocus("Watch"); press(down, left, left); expectFocus("CBC Halifax")
        hold(ok); shot("16-channel-menu"); expectFocus("Remove from favourites")
        press(back); pause(); expectFocus("CBC Halifax")
        press(ok); assertTrue("OK opens the channel full screen", play.fullScreen)
        press(back); assertFalse(play.fullScreen); assertNull("leaving a channel opened from Home frees the stream", play.item); pause(); expectFocus("CBC Halifax")
    }

    @Test fun `live tv`() {
        tab(Tab.LIVE); shot("20-live"); expectFocus("Local stations")
        press(down); pause(); shot("21-live-sports"); expectFocus("Sports")
        press(right); pause(900); expectFocus("TSN 1"); compose.runOnUiThread { engine.works(1080) }; pause(); shot("22-live-preview")
        assertEquals(Status.PLAYING, play.status)
        press(down, down, down); pause(900); compose.runOnUiThread { engine.works(1080) }; expectFocus("TSN 4"); shot("23-live-moved")
        val opened = engine.opened.size
        press(ok); assertTrue(play.fullScreen); assertEquals("opening the previewed channel doesn't load it again", opened, engine.opened.size); assertEquals(1f, engine.loud)
        shot("24-full-bar"); press(up); pause(600); compose.runOnUiThread { engine.works(720) }; pause(); assertEquals("TSN 5", play.channel!!.name); shot("25-full-zapped")
        pause(5200); shot("26-full-clear"); press(ok); shot("27-controls"); expectFocus("Add favourite")
        press(ok); expectFocus("Favourite"); reach("Streams", right); press(ok); shot("28-streams"); expectFocus("Automatic")
        press(back); pause(); expectFocus("Streams"); press(left); expectFocus("Not working?"); val stream = play.currentStream; press(ok); pause(); assertNotEquals(stream, play.currentStream); shot("28-not-working"); compose.runOnUiThread { engine.works(720) }; pause()
        reach("Picture", right); press(ok); shot("29-picture"); press(back)
        pause(); reach("Sleep timer", right); press(ok, down, down, ok); pause(); assertTrue(play.sleepAt > 0); shot("30-sleep-set")
        reach("Stream info", right); press(ok); pause(); shot("31-stream-info")
        press(back); pause(); assertTrue("Back closes the controls first", play.fullScreen)
        press(left); pause(); shot("32-full-list"); expectFocus("TSN 5"); press(down, down, ok); pause(600); assertNotEquals("TSN 5", play.channel!!.name)
        press(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2); shot("33-number"); pause(1900); assertEquals(12, play.channel!!.number)
        compose.runOnUiThread { repeat(8) { engine.events?.failed(Failure(404)) } }; pause(); shot("34-failed"); assertEquals(Status.FAILED, play.status); expectFocus("Try again")
        press(ok); pause(); compose.runOnUiThread { engine.works() }; pause(); assertEquals(Status.PLAYING, play.status)
        val dead = play.channel!!.number; compose.runOnUiThread { repeat(8) { engine.events?.failed(Failure(404)) } }; pause(); expectFocus("Try again"); press(up); pause(700); assertNotEquals("a dead channel can be left with Up, like any other", dead, play.channel!!.number); press(down); pause(700); assertEquals(dead, play.channel!!.number); compose.runOnUiThread { engine.works() }; pause()
        press(back); pause(300); if (play.fullScreen) press(back); pause(900); assertFalse(play.fullScreen); shot("35-back-in-list")
        press(left); pause(); expectFocus("Sports"); press(left); pause(); expectFocus("Live TV"); press(right); pause(); expectFocus("Sports")
        // Hide the channel under the remote: focus has to land on a neighbour, not vanish.
        press(right); pause(); press(down, down); val gone = focus(); val next = ui.channelsIn(ui.group).let { l -> l[l.indexOfFirst { it.key == ui.channelIn[ui.group] } + 1].name }; hold(ok); reach("Hide this channel", down); press(ok); pause(); shot("36-hidden"); press(ok); pause(700)
        assertNotEquals(gone, focus()); expectFocus(next); shot("37-after-hide")
    }

    @Test fun `live tv, every list and the empty ones`() {
        tab(Tab.LIVE); reach("Favourites", up); pause(); shot("40-no-favourites"); press(ok); pause(700); assertEquals("an empty Favourites leads to picking some", Page.Favourites, ui.pages.lastOrNull()); press(back); pause(700); expectFocus("Favourites")
        for ((n, g) in listOf("Live events", "News", "Kids", "United Kingdom").withIndex()) { reach(g, down); pause(500); press(right); pause(800); shot("41-$n-${g.lowercase().replace(' ', '-')}"); press(left); pause() }
    }

    @Test fun `a ready-made list in live tv`() {
        compose.runOnUiThread { lib.togglePack(lib.packs.first { it.id == "ca.sports" }) }; tab(Tab.LIVE); pause(); expectFocus("Sports (CA)"); shot("45-list-in-live")
        press(right); pause(800); expectFocus("TSN 1"); press(down, down); pause(); expectFocus("TSN 3")
        hold(ok); pause(); reach("Take out of Sports (CA)", down); shot("46-list-take-out"); press(ok); pause(); shot("47-list-taken-out"); expect("TSN 3 is out of Sports (CA)"); press(ok); pause(); expectFocus("TSN")
        assertFalse(ui.channelsIn("pack:ca.sports").any { it.name == "TSN 3" }); assertTrue("it stays everywhere else", lib.visible.any { it.name == "TSN 3" })
        press(ok); pause(); val was = play.channel!!.name; press(up); pause(600); assertNotEquals(was, play.channel!!.name); assertTrue("channel up stays inside the list", play.channel!!.key in ui.channelsIn("pack:ca.sports").map { it.key }); press(back); pause()
    }

    @Test fun `guide`() {
        tab(Tab.LIVE); press(down); pause(); tab(Tab.GUIDE); until("the guide") { onScreen("TSN 1") }; pause(600); shot("50-guide"); expectFocus("TSN 1")
        press(down, down, down); pause(); shot("51-guide-down"); expectFocus("Raptors")
        press(right); pause(); shot("52-guide-later"); press(ok); pause(); shot("53-guide-programme"); expectFocus("Remind me"); press(ok); pause(); assertEquals(1, lib.reminders.size); shot("54-guide-reminder")
        press(left, left, left); pause(); shot("55-guide-earlier"); press(ok); pause(); shot("56-guide-replay"); expectFocus("Watch from the start"); press(ok); pause()
        compose.runOnUiThread { repeat(3) { engine.events?.failed(Failure(missing = true)) } }; pause(); shot("57-no-recording"); expect("no recording of this"); expectFocus("Back to live"); press(right); expectFocus("Try again"); press(ok); pause(); compose.runOnUiThread { engine.duration = 3_600_000; engine.works() }; pause(); assertTrue(play.fullScreen); shot("57-catch-up"); assertTrue(engine.opened.last(), "timeshift" in engine.opened.last())
        press(back); pause(300); if (play.fullScreen) press(back); pause(); expectFocus("TSN 4")
        press(up, up, up, up); pause(); expectFocus("Sports"); press(right); expectFocus("Now"); press(right); press(ok); pause(); shot("58-guide-evening")
        press(KeyEvent.KEYCODE_PAGE_DOWN); pause(); shot("59-guide-paged")
        // The reminder comes up wherever the viewer is.
        val r = lib.reminders.single(); compose.runOnUiThread { app.clock = r.start - 30_000 }; pause(31_000); shot("60-reminder"); expectFocus("Watch now"); press(ok); pause(); assertEquals(r.channelKey, play.channel!!.key); assertTrue(play.fullScreen)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TourApp::class, qualifiers = "w960dp-h540dp-land-television-xhdpi-notouch-dpad")
class TitlesTourTest : Tour() {
    @Test fun `movies`() {
        tab(Tab.MOVIES); pause(600); shot("70-movies"); expectFocus("All movies")
        press(down); pause(700); shot("71-movies-focused"); press(right, right, right); pause(700); val title = focus(); shot("72-movies-along")
        press(down); pause(600); shot("73-movies-next-shelf"); press(up); pause(); expectFocus(title)
        press(ok); pause(900); shot("74-movie"); expectFocus("Play"); assertTrue(ui.pages.last() is Page.Details)
        press(ok); pause(); compose.runOnUiThread { engine.duration = 6_840_000; engine.position = 2_500_000; engine.works(2160) }; pause(500); shot("75-movie-playing")
        press(right, right, right); shot("76-movie-seeking"); pause(700); assertEquals("three taps move the stream once, by 30 seconds", 2_530_000L, engine.position)
        press(ok); pause(); assertTrue(play.paused); shot("77-movie-paused"); press(down); pause(); expectFocus("Play"); shot("78-movie-controls")
        press(back); pause(); press(back); pause(700); assertFalse(play.fullScreen); shot("79-movie-resume"); expectFocus("Resume at 42:10")
        press(down); pause(700); shot("80-movie-similar"); press(back); pause(700); expectFocus(title)
        press(up); pause(); reach("All movies", left, 2); press(ok); pause(900); shot("81-wall"); press(down, down, down, down, down, right); pause(600); shot("82-wall-down"); val deep = focus(); press(ok); pause(800); press(back); pause(800); expectFocus(deep)
        press(back); pause(); tab(Tab.HOME); pause(700); shot("83-home-continue"); expect("Continue watching")
    }

    @Test fun `movies that didn't come say so and offer another try`() {
        provider.movieList = "fail"; tab(Tab.MOVIES); lib.db.replaceTitles(Kind.MOVIE, emptyList(), emptyList())
        compose.runOnUiThread { lib.refreshInBackground() }; until("it says so") { lib.sync == null && onScreen("Your movies didn't arrive") }; pause(600); shot("76-movies-missed"); expectFocus("Try again")
        val hold = java.util.concurrent.CountDownLatch(1); provider.movieHold = hold; provider.movieList = ""; press(ok); until("it tries again") { onScreen("Your movies are on the way") }; pause(300)
        press(ok); pause(300); assertEquals("a second press stays here", Tab.MOVIES, ui.tab); expectFocus("Trying again"); shot("76-movies-trying"); hold.countDown(); until("they came") { lib.hasMovies }; pause(900); expectFocus("All movies")
    }

    @Test fun `climbing back up never skips a shelf`() {
        tab(Tab.MOVIES); pause(600)
        val ids = lib.movieShelves.map { it.id }; fun here() = ids.indexOf(ui.spot["MOVIE"]!!.substringBefore('\n'))
        tab(Tab.HOME); compose.runOnUiThread { ui.spot["MOVIE"] = ids.last() }; tab(Tab.MOVIES); pause(700)
        assertEquals("the page opens on the last shelf", ids.lastIndex, here())
        for (want in ids.lastIndex - 1 downTo 0) { press(up); assertEquals("one press, one shelf: ${focus()}", want, here()) }
    }

    @Test fun `a shelf that leaves the list doesn't leave the remote stuck`() {
        tab(Tab.MOVIES); press(down, down); pause(); assertTrue("on the Christmas shelf: ${focus()}", ui.spot["MOVIE"]!!.contains("christma"))
        provider.vodCats.keys.filter { "CHRISTMAS" in provider.vodCats[it]!!.uppercase() }.forEach(provider.vodCats::remove)
        compose.runOnUiThread { lib.refreshInBackground() }; until("shelf-gone") { lib.movieShelves.none { "hristmas" in it.name } }; pause(900)
        assertFalse("the remote didn't slide into the side menu: ${focus()}", ui.menu); expectFocus("All movies")
        // The same when the page was left on it earlier: every page still takes the remote.
        for (t in Tab.entries) { compose.runOnUiThread { for (k in listOf("MOVIE", "SHOW", "HOME", "settings", "search")) ui.spot[k] = "gone\ngone" }; tab(t); assertNotEquals("$t", "nothing", focus()); assertFalse("$t: nothing on the page took the remote", ui.menu) }
    }

    @Test fun `shows`() {
        tab(Tab.SHOWS); pause(600); press(down); pause(700); shot("90-shows"); press(ok); pause(900); shot("91-show"); expectFocus("Play season 1, episode 1")
        press(down); pause(600); shot("92-season-button"); press(down); pause(600); shot("93-episodes"); press(right, right); pause(); shot("94-episodes-along"); press(ok); pause(); assertTrue(play.fullScreen)
        compose.runOnUiThread { engine.duration = 2_640_000; engine.position = 2_618_000; engine.works() }; pause(5200); shot("95-next-episode"); expect("Next episode in"); press(ok); pause(); app.clock += 60_000; expect("episode 4")
        compose.runOnUiThread { engine.position = 900_000; engine.works() }; pause(400); press(back); pause(900); shot("96-show-after"); assertFalse(play.fullScreen); expectFocus("Episode 4")
        assertEquals("the finished one counts and the next is where you are", 4, lib.continuing.single().episode)
        // The last episode ends: the viewer comes back to the show instead of a black screen.
        compose.runOnUiThread { ui.resume(lib.continuing.single().copy(episode = 8, season = 2, streamId = 9208, position = 0)) }; until("the last episode") { play.fullScreen }; pause()
        compose.runOnUiThread { engine.duration = 2_640_000; engine.position = 2_640_000; engine.works(); engine.events?.ended() }; pause(800); assertFalse(play.fullScreen); assertNotEquals("nothing", focus())
    }

    @Test fun `search and follow`() {
        tab(Tab.SEARCH); shot("100-search"); expectFocus("a")
        for (c in "hal") compose.runOnUiThread { ui.query += c }; until("answers") { onScreen("CBC Halifax") }; pause(); shot("101-search-results")
        compose.runOnUiThread { ui.query = "canadiens" }; until("games") { onScreen("On TV") }; pause(); shot("102-search-team"); reach("Follow", down); press(ok); pause(); assertEquals(listOf("Canadiens"), lib.follows); shot("103-following")
        compose.runOnUiThread { ui.query = "harbour" }; until("titles") { onScreen("Harbour Lights") }; pause(); press(right); pause(); shot("104-search-titles"); expectFocus("Harbour Kitchen"); press(down); pause(); shot("105-search-movies"); expectFocus("Harbour Lights"); press(left); pause()
        compose.runOnUiThread { ui.query = "zzzz" }; until("none") { onScreen("Nothing found") }; shot("106-search-none")
        // Watching an answer and coming back lands on that answer, and new answers start at the best match again.
        compose.runOnUiThread { ui.query = "tsn" }; until("channels") { onScreen("TSN 1") }; pause(); reach("TSN 1", right); press(right, right, right); pause(); expectFocus("TSN 4"); press(ok); until("it plays") { play.fullScreen }; pause()
        press(back); pause(300); if (play.fullScreen) press(back); pause(); shot("107-search-back"); expectFocus("TSN 4")
        press(left, left, left, left); pause(); compose.runOnUiThread { ui.query = "tsn 4" }; until("one answer") { ui.asked == "tsn 4" }; pause(); assertFalse(onScreen("TSN 1"))
        compose.runOnUiThread { ui.query = "tsn" }; until("wider answers") { ui.asked == "tsn" }; pause(); shot("108-search-again"); assertTrue("the best match is in view", onScreen("TSN 1"))
    }

    @Test fun `settings`() {
        tab(Tab.SETTINGS); shot("110-settings"); expectFocus("Countries"); reach("Your part of Canada", down); press(ok); pause(); shot("111-region"); expectFocus(Region.ATLANTIC.label); press(back); pause(); expectFocus("Your part of Canada")
        reach("Corner preview", down); press(ok); pause(); assertFalse(lib.prefs.preview); press(ok)
        reach("Guide times", down); pause(); shot("112-settings-middle"); press(ok); pause(); shot("113-guide-times"); press(back); pause()
        reach("Adult channels", down); press(ok); pause(); shot("114-pin"); expectFocus("5"); press(ok, ok, ok, ok); pause(); expect("Type it again"); press(ok, ok, ok, up, ok); pause(); expect("didn't match"); shot("115-pin-wrong"); assertFalse(lib.prefs.adult)
        press(down, ok, ok, ok, ok); pause(); assertTrue(lib.prefs.adult); until("sorted again") { lib.sync == null }
        reach("Dial ", down); pause(); shot("116-settings-end"); reach("Sign out", up); press(ok); pause(); shot("117-sign-out"); expectFocus("Cancel"); press(ok); pause()
        reach("Countries", up); provider.lag = 1500; press(ok); pause(); assertTrue("the countries are there at once: ${focus()}", "Save" in focus() && onScreen("United Kingdom")); provider.lag = 0; shot("118-countries-again"); press(back); pause(); expectFocus("Countries")
        press(back); pause(); assertEquals("Back from any page goes Home first", Tab.HOME, ui.tab)
        tab(Tab.SETTINGS); reach("Sign out", down); press(ok, down, ok); until("signed out") { lib.api == null }; pause(700); shot("119-signed-out"); expectFocus("Server address"); assertNull(lib.prefs.login); assertTrue(lib.channels.isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TourApp::class, qualifiers = "w960dp-h540dp-land-television-xhdpi-notouch-dpad")
class StartTourTest : Tour() {
    @Test fun `first run, from sign in to watching`() {
        pause(600); shot("01-sign-in"); expectFocus("Server address")
        fun field(i: Int, s: String) { val box = hasContentDescription(listOf("Server address", "Username", "Password")[i]); compose.onNode(box).requestFocus(); press(ok); compose.onNode(box).performTextReplacement(s) }
        assertEquals("no box is ready for typing before OK, or the TV keyboard covers the phone code", 0, compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        press(down, down, down); expectFocus("Sign in"); press(ok); pause()
        expect("Enter the server address"); shot("02-sign-in-missing")
        field(0, provider.url); field(1, "mary"); field(2, "wrong"); press(down, ok)
        until("a wrong password is explained") { onScreen("isn't right") }; shot("03-sign-in-wrong"); expectFocus("Sign in")
        field(2, "secret"); press(down, ok)
        until("the countries") { onScreen("Canada") }; until("the button has focus") { "Start watching" in focus() }; shot("04-countries")
        press(down, right); val added = focus(); press(ok); pause(); shot("05-countries-picked"); assertTrue(added, "United" in added)
        reach("Start watching", up); press(ok)
        until("the favourites page") { lib.signedIn && lib.channels.isNotEmpty() && onScreen("Pick your channels") && "Local TV" in focus() }; pause(600); shot("06-pick")
        assertEquals(Region.ATLANTIC, lib.prefs.region)
        press(right); expectFocus("Sports (CA)"); press(ok); pause(); shot("06-list-on"); expectFocus("Sports (CA), "); expectFocus(", on"); assertEquals(listOf("ca.sports"), lib.prefs.packs); expect("Done, 1 list")
        hold(ok); pause(); shot("06-list-menu"); expectFocus("Take it off Home"); press(back); pause(); expectFocus("Sports (CA)"); press(right); expectFocus("(CA)"); val next = focus(); press(left); expectFocus("Sports (CA)"); assertNotEquals(next, focus())
        press(down, right); val single = focus(); hold(ok); pause(); expectFocus("Add to favourites"); press(back); pause(); assertEquals("back on the same channel", single, focus()); press(left, up); expectFocus("Sports (CA)")
        press(down); expectFocus("CBC Halifax"); press(ok, right, ok, down, ok); pause(); shot("06-picked"); assertEquals(3, lib.favs.size); expect("Done, 1 list and 3 channels")
        press(ok); assertEquals("OK again takes it back", 2, lib.favs.size); press(ok)
        press(up, up); expectFocus("Sports (CA)")
        reach("Done", up); press(ok); pause(); expect("Four buttons do everything"); shot("06-remote"); expectFocus("Got it"); assertFalse("shown again until it has been closed", lib.prefs.seenRemote); press(ok); pause(700); assertTrue(lib.prefs.seenRemote && lib.prefs.seenPick); shot("06-first-home"); expectFocus("Watch"); expect("Your channels")
        press(down, down); expectFocus("TSN 1"); pause(); shot("06-first-home-list"); press(up, up); expectFocus("Watch")
        // The country screen is gone by now; the rest of the first load must carry on without it.
        assertTrue("the first load was cut off", lib.sync != null || lib.hasShows)
        until("movies, shows and the guide arrive") { lib.hasMovies && lib.hasShows && lib.nowOn(lib.channels.first { it.name == "CBC Halifax" }) != null }
        pause(600); shot("07-first-home-filled"); expectFocus("Watch")
    }

    @Test fun `first run, signed in from a phone`() {
        pause(600)
        until("the address for the phone is shown") { compose.onAllNodes(hasText("127.0.0.1:", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val at = compose.onAllNodes(hasText("127.0.0.1:", substring = true)).fetchSemanticsNodes().first().config[SemanticsProperties.Text].first().text
        fun ask(path: String, body: String? = null): Pair<Int, String> {
            var got: Pair<Int, String>? = null
            thread {
                val c = URI("http://$path").toURL().openConnection() as HttpURLConnection
                if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
                got = c.responseCode to (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
            }
            until("the phone gets an answer") { got != null }; return got!!
        }
        assertEquals("a guessed address must get nothing", 404, ask(at.substringBefore('/') + "/aaaaaa").first)
        // Phone browsers open a spare connection and leave it idle; the page must not wait for it.
        Socket("127.0.0.1", at.substringAfter(':').substringBefore('/').toInt()).use {
            val t = System.currentTimeMillis()
            assertTrue("Sign in on your TV" in ask(at).second)
            assertTrue("the page took ${System.currentTimeMillis() - t} ms", System.currentTimeMillis() - t < 3000)
        }
        assertTrue("isn't right" in ask(at, "server=${enc(provider.url)}&user=mary&pass=wrong").second)
        val link = "${provider.url}/get.php?username=mary&password=secret&type=m3u_plus&output=ts"
        assertTrue("Signed in" in ask(at, "server=${enc(link)}&user=&pass=").second)
        until("the TV moves on by itself") { onScreen("Which channels do you watch?") && "Start watching" in focus() }; shot("08-signed-in-by-phone")
    }

    @Test fun `larger text still fits`() {
        compose.runOnUiThread { lib.prefs.largeText = true; for (n in listOf("CBC Halifax", "TSN 4")) lib.toggleFav(lib.channels.first { it.name == n }) }
        pause(900); shot("130-large-home"); press(down, down); shot("131-large-home-down")
        tab(Tab.LIVE); press(right); pause(900); compose.runOnUiThread { engine.works() }; pause(); shot("132-large-live"); press(ok); pause(); press(ok); pause(); shot("133-large-player"); press(back, back); pause()
        tab(Tab.GUIDE); pause(600); shot("134-large-guide"); tab(Tab.MOVIES); pause(600); press(down); pause(600); shot("135-large-movies"); press(ok); pause(800); shot("136-large-movie")
        tab(Tab.SEARCH); pause(600); shot("137-large-search"); tab(Tab.SETTINGS); pause(); shot("138-large-settings"); reach("Larger text", down); shot("139-large-settings-middle")
        compose.runOnUiThread { ui.open(Page.Favourites) }; pause(800); shot("140-large-pick"); press(back); pause(); compose.runOnUiThread { ui.open(Page.Remote) }; pause(); shot("141-large-remote"); expectFocus("Got it"); press(ok); pause(); expectFocus("Larger text")
    }

    @Test fun `nothing is lost when the app is left and opened again`() {
        tab(Tab.LIVE); press(down, right); pause(900); press(ok); pause(); compose.runOnUiThread { engine.works() }; pause(); val c = play.channel!!.key
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); pause(); assertNull("the provider's only stream is freed", play.item)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); pause(600); assertEquals(c, play.channel?.key); assertTrue(play.fullScreen)
        // The corner preview comes back too.
        press(back); pause(300); if (play.fullScreen) press(back); pause(900); assertFalse(play.fullScreen); away(5); pause(900); assertEquals("the preview carries on", c, play.channel?.key); assertFalse(play.fullScreen)
        // After a long time away the app starts fresh instead of wherever it was left.
        tab(Tab.SETTINGS); press(down, down, down, left); away(120); pause(900); assertEquals(Tab.HOME, ui.tab); expectFocus("Watch"); press(down); assertNotEquals("Watch", focus())
        tab(Tab.LIVE); press(down, right); pause(900); press(ok); pause(); compose.runOnUiThread { engine.works() }; pause()
        app.connected = false; compose.runOnUiThread { engine.events?.failed(Failure(offline = true)) }; pause(); shot("120-offline"); expect("isn't connected")
        assertNotNull(Kind.LIVE)
    }
}
