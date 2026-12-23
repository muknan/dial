package app.dial.tv

import app.dial.tv.data.AndroidSql
import app.dial.tv.data.AndroidStore
import androidx.test.core.app.ApplicationProvider
import app.dial.tv.data.Programme
import app.dial.tv.core.Region
import app.dial.tv.core.Topic
import app.dial.tv.data.Db
import app.dial.tv.data.Kind
import app.dial.tv.data.Library
import app.dial.tv.data.Login
import app.dial.tv.data.Prefs
import app.dial.tv.data.ProviderError
import app.dial.tv.data.Sort
import app.dial.tv.data.Vault
import app.dial.tv.data.Xmltv
import app.dial.tv.data.Xtream
import app.dial.tv.player.Engine
import app.dial.tv.player.Failure
import app.dial.tv.player.Item
import app.dial.tv.player.Playback
import app.dial.tv.player.Status
import app.dial.tv.player.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.TimeZone

/** Android's secure key store doesn't exist off-device, so tests keep the sign-in as it is. */
object PlainVault : Vault { override fun seal(text: String) = text; override fun open(sealed: String): String? = sealed }

class FakeEngine : Engine {
    override var events: Engine.Events? = null
    val opened = ArrayList<String>()
    val resumed = ArrayList<Long>()
    override var position = 0L
    override var duration = 0L
    override val buffered = 12_000L
    var loud = 1f
    var sounds = listOf(Track("0:0", "English, 5.1", true), Track("0:1", "French, Stereo", false))
    var captions = listOf(Track("1:0", "English", false))
    override fun open(url: String, startAt: Long, live: Boolean) { opened += url; resumed += startAt; position = startAt }
    override fun stop() {}
    override fun play() {}
    override fun pause() {}
    override fun seekTo(ms: Long) { position = ms }
    override fun volume(v: Float) { loud = v }
    override fun speed(v: Float) {}
    override fun tracks(text: Boolean) = if (text) captions else sounds
    override fun choose(text: Boolean, id: String?) { if (text) captions = captions.map { it.copy(selected = it.id == id) } else sounds = sounds.map { it.copy(selected = it.id == id) }; events?.tracksChanged() }
    override fun stats() = listOf("Picture" to "1920 × 1080 at 60 fps", "Video format" to "AVC", "Sound format" to "AC3, 6 channels", "Ready ahead" to "12.0 s", "Frames missed" to "0")
    override fun release() {}
    fun works(h: Int = 1080) { events?.size(h * 16 / 9, h); events?.firstFrame() }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryTest {
    private val provider = FakeProvider().start()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var lib: Library
    private var clock = provider.now

    private fun library(): Library { val c = ApplicationProvider.getApplicationContext<android.app.Application>(); return Library(Prefs(AndroidStore(c), PlainVault), Db(AndroidSql(c)), OkHttpClient(), scope) { clock } }

    @Before fun setUp() { TimeZone.setDefault(TimeZone.getTimeZone("America/Halifax")); lib = library() }
    @After fun tearDown() { scope.cancel(); lib.db.close(); provider.stop() }

    private suspend fun ready() {
        lib.signIn(Login.parse(provider.url, "mary", "secret")!!)
        lib.prefs.places = listOf("CA", "US", "UK"); lib.prefs.region = Region.ATLANTIC
        lib.load(); lib.refresh()
        withTimeout(20_000) { while (lib.prefs.guideAt == 0L) delay(20) }
    }
    private fun named(n: String) = lib.channels.single { it.name == n }

    @Test fun `sign in explains what went wrong`() = runBlocking {
        try { lib.signIn(Login(provider.url, "mary", "wrong")); fail("accepted a bad password") } catch (e: ProviderError) { assertEquals("That username or password isn't right.", e.say); assertTrue(e.signIn) }
        assertNull("a refused sign-in must not be remembered", lib.prefs.login)
        val l = Login.parse("${provider.url}/get.php?username=mary&password=secret&type=m3u_plus", "", "")!!
        assertEquals("a pasted link carries the whole sign-in", Login(provider.url, "mary", "secret"), l)
        assertEquals("http://tv.example.com:8080", Login.parse(" tv.example.com:8080/ ", "a", "b")!!.server)
        lib.signIn(l); assertEquals(1, lib.prefs.connections)
    }

    @Test fun `the country question counts every country but adult`() = runBlocking {
        lib.signIn(Login(provider.url, "mary", "secret"))
        val c = lib.countries()
        assertEquals("Canada", c.first().name)
        assertTrue(c.any { it.code == "FR" && it.channels == 2 })
        assertTrue(c.none { it.code == "XXX" })
    }

    @Test fun `one row per channel, halifax first, best stream first`() = runBlocking {
        ready()
        assertEquals(lib.channels.map { it.place + it.name }.distinct().size, lib.channels.size)
        assertEquals(listOf("CBC Halifax", "CTV Atlantic", "Global Halifax", "CTV 2 Atlantic"), lib.channels.take(4).map { it.name })
        val sports = lib.channels.filter { it.topic == Topic.SPORTS && it.place == "CA" }.map { it.name }
        assertEquals(listOf("TSN 1", "TSN 2", "TSN 3", "TSN 4", "TSN 5", "Sportsnet East", "Sportsnet Ontario", "Sportsnet 1", "Sportsnet 360"), sports.take(9))
        assertEquals(3, named("CBC Halifax").sources.size)
        assertEquals(1080, lib.ranked(named("CBC Halifax"))[0].quality.height)
        assertEquals(2160, lib.ranked(named("Sportsnet East"))[0].quality.height)
        assertEquals("the copy in the event category joins its channel", 4, named("Sportsnet Ontario").sources.size)
        assertTrue(lib.channels.none { it.name.contains("#") || it.place == "FR" || it.place == "XXX" })
    }

    @Test fun `events show in halifax time and empty slots vanish`() = runBlocking {
        ready()
        val e = lib.channels.filter { it.isEvent }
        assertEquals(listOf("Canadiens vs Bruins 20:00", "Senators vs Maple Leafs 20:00", "Oilers vs Flames 23:00"), e.map { "${it.name} ${java.time.Instant.ofEpochMilli(it.starts).atZone(java.time.ZoneId.of("America/Halifax")).toLocalTime()}" })
    }

    @Test fun `guide, sport now and follows`() = runBlocking {
        ready()
        assertEquals("NHL Hockey: Canadiens at Bruins", lib.nowOn(named("TSN 1"))?.title)
        assertTrue(lib.sportNow().mapNotNull { it.programme?.title }.contains("NHL Hockey: Senators at Maple Leafs"))
        val m = lib.matches("Canadiens")
        assertEquals(listOf("Canadiens vs Bruins", "TSN 1"), m.map { it.channel.name })
        val noGuide = named("HBO East")
        assertNull(lib.nowOn(noGuide)); lib.fillGuide(noGuide)
        assertEquals("Short guide show 1", lib.nowOn(noGuide)?.title)
    }

    @Test fun `what's on gets the right picture or none`() = runBlocking {
        ready()
        val web = mockwebserver3.MockWebServer(); var asked = 0
        web.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse {
                asked++
                fun show(name: String, country: String, file: String) = """{"show":{"name":"$name","network":{"country":{"code":"$country"}},"image":{"original":"https://p.test/$file.jpg"}}}"""
                return mockwebserver3.MockResponse.Builder().code(200).body("[${show("Coastguards", "CA", "near-miss")},${show("Coast Guard", "AU", "far")},${show("Coast Guard", "CA", "right")}]").build()
            }
        }
        web.start()
        var on = true
        val covers = app.dial.tv.data.Covers(lib.db, OkHttpClient(), web.url("/").toString(), { on }, { clock })
        val hour = 3_600_000L
        fun p(title: String, hours: Int = 1, about: String = "", picture: String = "") = app.dial.tv.data.Programme("x", 0, hours * hour, title, about, picture = picture)
        val tide = lib.db.findTitles(Kind.MOVIE, "The Long Tide")[0]; val lobster = lib.db.findTitles(Kind.SHOW, "Lobster Season")[0]
        val c = named("HGTV")
        assertEquals(tide.poster, covers.quick(c, p("Late Movie: The Long Tide")).poster)
        assertEquals(tide.poster, covers.quick(c, p("The Long Tide (2025)", 2)).poster)
        assertEquals("another film with the same name", "", covers.quick(c, p("The Long Tide (1987)", 2)).poster)
        assertEquals("the year is only in the description", "", covers.quick(c, p("The Long Tide", 2, "(1987) A keeper loses his light.")).poster)
        assertEquals("a half-hour of that name isn't the film", "", covers.quick(c, p("The Long Tide")).poster)
        assertEquals(lobster.poster, covers.quick(c, p("Lobster Season")).poster)
        assertFalse("a Sunday church programme, not the science series", app.dial.tv.data.Covers.named("Tomorrow's World")); assertTrue(app.dial.tv.data.Covers.named("Tomorrowland"))
        assertEquals("the guide's own picture wins", "https://g.test/a.jpg", covers.quick(c, p("Lobster Season", picture = "https://g.test/a.jpg")).poster)
        val sports = named("TSN 4")
        assertEquals("two hours of talk on a sports channel, not the film of that name", "", covers.quick(sports, p("The Long Tide", 2)).poster)
        covers.forget(); assertEquals("the same two hours anywhere else", tide.poster, covers.quick(c, p("The Long Tide", 2)).poster)
        assertEquals("unless the guide calls it one", tide.poster, covers.quick(sports, p("Movie: The Long Tide", 2)).poster)
        assertEquals("same name, nearest country", "https://p.test/right.jpg", covers.find(c, p("Coast Guard")).poster)
        assertEquals("", covers.find(c, p("Coast Guard: Alaska")).poster); assertEquals(2, asked)
        covers.forget(); covers.find(c, p("Coast Guard")); covers.find(c, p("Coast Guard: Alaska")); assertEquals("answers are kept, misses too", 2, asked)
        covers.find(named("TSN 1"), p("SportsCentre")); covers.find(c, p("Paid Programming")); on = false; covers.find(c, p("Another Show")); assertEquals("nothing needless is looked up", 2, asked)
        web.close()
    }

    @Test fun `what's on now fills home`() = runBlocking {
        ready(); lib.lookAround()
        val on = lib.onNow!!
        assertTrue(on.picks.isNotEmpty() && on.picks.map { it.programme!!.title }.distinct().size == on.picks.size)
        assertTrue(on.movies.isNotEmpty() && on.movies.all { it.programme!!.title == "Late Movie: The Long Tide" && it.cover.title?.name == "The Long Tide" })
        assertTrue("a live event is a game", on.sports.any { it.channel.isEvent && it.channel.name == "Canadiens vs Bruins" })
        assertTrue("one that starts later isn't", on.sports.none { it.channel.name == "Oilers vs Flames" })
        clock += 5 * 3_600_000; assertTrue("finished events leave every list", lib.visible.none { it.name == "Canadiens vs Bruins" })
    }

    @Test fun `games are games`() {
        for (t in listOf("NHL Hockey: Canadiens at Bruins", "Arsenal v Chelsea", "College Football", "UFC 311: Prelims", "World Juniors: Canada vs. Sweden", "Formula 1 Grand Prix")) assertTrue(t, app.dial.tv.core.Games.isOne(t))
        for (t in listOf("Baseball's Seasons", "SportsCentre", "NHL on the Fly", "Hockey Central", "Classic Curling: 2009 Brier", "The Golf Show", "Breakfast at Wimbledon Highlights")) assertFalse(t, app.dial.tv.core.Games.isOne(t))
    }

    @Test fun `not working moves on, says so and comes round again`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        val c = named("CBC Halifax"); val first = lib.ranked(c)[0].streamId; lib.pin(c, first)
        p.live(c); t.runCurrent(); engine.works(); t.runCurrent()
        p.notWorking(); t.runCurrent()
        assertFalse(engine.opened.last().endsWith("/$first.ts")); assertEquals("Trying stream 2 of 3. Press again if it's still not right.", p.notice)
        assertNull("a stream that failed the viewer is no longer their choice", lib.pinnedSource(c)); assertTrue(lib.ranked(c)[0].streamId != first)
        p.notWorking(); t.runCurrent(); p.notWorking(); t.runCurrent(); assertTrue(engine.opened.last().endsWith("/$first.ts")); assertTrue(p.notice!!.startsWith("That was the last stream"))
        p.live(named("HGTV")); t.runCurrent(); engine.works(); val n = engine.opened.size; p.notWorking(); t.runCurrent(); assertEquals("the only stream is opened again", engine.opened[n - 1], engine.opened[n])
        p.stop(); t.cancel()
    }

    @Test fun `movies merge copies and folded shelves`() = runBlocking {
        ready()
        val t = lib.db.findTitles(Kind.MOVIE, "harbour")
        assertEquals(listOf("Harbour Lights"), t.map { it.name }); assertEquals(2160, t[0].height)
        assertEquals(3, lib.db.sources(Kind.MOVIE, t[0].key).size)
        val shelves = lib.movieShelves.map { it.name }
        assertEquals(1, shelves.count { it == "Kids" }); assertEquals("New Releases", shelves[0])
        assertTrue(shelves.toString(), "Netflix" in shelves && shelves.none { it.contains("Adult", true) })
        assertEquals("one Kids film, not two", 1, lib.db.titles(Kind.MOVIE, lib.movieShelves.single { it.name == "Kids" }.id, Sort.NEWEST, 50).size)
        assertTrue(lib.hasShows)
        assertEquals(16, lib.api!!.show(7000).episodes.size)
    }

    @Test fun `movies that don't come are said to be missing and asked for again, an empty answer keeps the last ones`() = runBlocking {
        suspend fun wait(a: app.dial.tv.data.Arrival) = withTimeout(20_000) { while (lib.arrival(Kind.MOVIE) != a || lib.sync != null) delay(20) }
        provider.movieList = "fail"; ready()
        assertEquals(app.dial.tv.data.Arrival.MISSED, lib.arrival(Kind.MOVIE)); assertEquals(app.dial.tv.data.Arrival.HERE, lib.arrival(Kind.SHOW))
        val live = provider.asked.count { it == "get_live_streams" }
        provider.movieList = ""; lib.getMissed(); wait(app.dial.tv.data.Arrival.HERE)
        assertTrue(lib.prefs.missed.isEmpty()); assertEquals("only what was missing is asked for", live, provider.asked.count { it == "get_live_streams" })
        val n = lib.db.count(Kind.MOVIE); provider.movieList = "empty"; lib.refresh()
        assertEquals(n, lib.db.count(Kind.MOVIE)); assertEquals(app.dial.tv.data.Arrival.HERE, lib.arrival(Kind.MOVIE)); assertTrue("and asked for again", Kind.MOVIE in lib.prefs.missed)
    }

    @Test fun `titles are found without accents, and other countries' films come last`() = runBlocking {
        ready()
        assertEquals("the letters on screen have no accents", listOf("Unité 9"), lib.db.findTitles(Kind.MOVIE, "unite 9").map { it.name })
        assertEquals("Harbour Lights", lib.db.findTitles(Kind.MOVIE, "harbour light").single().name); assertEquals("The Long Tide", lib.db.findTitles(Kind.MOVIE, "the long").first().name)
        val all = lib.db.titles(Kind.MOVIE, null, Sort.NEWEST, 500).map { it.name }
        assertEquals("the newest film from a shelf for viewers elsewhere", "Uzak Deniz", all.last()); assertEquals("Harbour Lights", all.first())
        assertEquals("New Release and New Releases are one shelf", 1, lib.movieShelves.count { it.name.startsWith("New Release") })
    }

    @Test fun `favourites survive a rename, an empty answer keeps the list`() = runBlocking {
        ready()
        lib.toggleFav(named("Showcase")); delay(300)
        named("Showcase").let { lib.hide(it.key, true); lib.pin(it, it.sources.last().streamId) }; delay(300)
        val i = provider.channels.indexOfFirst { it.name == "CA| SHOWCASE HD" }
        provider.channels.forEachIndexed { n, c -> if (c.name.contains("SHOWCASE")) provider.channels[n] = FakeProvider.Ch(c.id, "CA| SHOWCASE DRAMA HD", c.cat, c.epg) }
        assertTrue(i >= 0)
        lib.refresh()
        assertEquals("Showcase Drama", lib.byKey[lib.favs.single()]?.name)
        assertEquals("what was hidden stays hidden", lib.favs.toSet(), lib.hidden); assertNotNull("and keeps its chosen stream", lib.pinnedSource(lib.byKey[lib.favs.single()]!!))
        val before = lib.channels.size
        provider.emptyLive = true
        try { lib.refresh(); fail("an empty list replaced a good one") } catch (_: ProviderError) {}
        assertEquals(before, lib.channels.size)
        val again = library(); again.load()
        assertEquals("everything is there on the next start", before, again.channels.size); assertEquals(1, again.favs.size)
    }

    @Test fun `a dead stream falls through to the next best and is remembered`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine()
        val p = Playback(lib, engine, t)
        val cbc = named("CBC Halifax"); val order = lib.ranked(cbc).map { it.streamId }
        p.live(cbc); t.runCurrent()
        assertTrue(engine.opened.last().endsWith("/${order[0]}.ts"))
        engine.events!!.failed(Failure(404)); t.runCurrent()
        assertTrue(engine.opened.last().endsWith("/${order[1]}.ts")); assertNotNull(p.notice)
        engine.works(540); t.runCurrent(); assertEquals(Status.PLAYING, p.status)
        assertEquals("the failed stream is no longer first", order[1], lib.ranked(cbc)[0].streamId)
        assertEquals("the real height replaces the claimed one", 540, lib.byKey[cbc.key]!!.sources.single { it.streamId == order[1] }.measured)
        // Silence counts as failure too.
        p.live(named("TSN 1")); t.runCurrent(); val n = engine.opened.size
        t.advanceTimeBy(12_500); t.runCurrent(); assertEquals(n + 1, engine.opened.size)
        p.stop(); t.cancel()
    }

    @Test fun `every stream dead says so once, and a drop reconnects`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        p.live(named("CNN")); t.runCurrent()
        repeat(2) { engine.events!!.failed(Failure(500)); t.runCurrent() }
        assertEquals(Status.FAILED, p.status); assertEquals("None of this channel's 2 streams are working right now.", p.problem)
        p.tryAgain(); t.runCurrent(); engine.works(); val n = engine.opened.size
        engine.events!!.ended(); t.advanceTimeBy(1000); t.runCurrent()
        assertEquals("a drop reopens the same stream", engine.opened[n - 1], engine.opened[n])
        // Fast channel surfing opens only where it stops.
        val before = engine.opened.size
        for (c in lib.channels.take(6)) { p.live(c, settle = 300); t.advanceTimeBy(100) }
        t.advanceTimeBy(400); t.runCurrent(); assertEquals(before + 1, engine.opened.size)
        p.stop(); t.cancel()
    }

    @Test fun `a refusal just after another channel is asked again, and never blamed on the stream`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        val cbc = named("CBC Halifax"); val best = lib.ranked(cbc)[0].streamId
        p.live(named("CNN")); t.runCurrent(); engine.works(); t.runCurrent()
        // The plan allows one stream, and the provider still counts CNN for a moment.
        p.live(cbc); t.runCurrent()
        repeat(2) { engine.events!!.failed(Failure(403)); t.advanceTimeBy(3_000); t.runCurrent() }
        assertTrue("the same stream again", engine.opened.takeLast(3).all { it.endsWith("/$best.ts") }); assertNull(p.notice)
        engine.works(); t.runCurrent(); assertEquals(Status.PLAYING, p.status)
        // Refused with nothing closed lately: someone else is watching. No waiting, and no stream is to blame.
        p.stop(); clock += 60_000; p.live(cbc); t.runCurrent(); val n = engine.opened.size
        while (p.status != Status.FAILED) { engine.events!!.failed(Failure(403)); t.runCurrent() }
        assertEquals(n + lib.ranked(cbc).size - 1, engine.opened.size)
        assertTrue(lib.byKey[cbc.key]!!.sources.all { it.failedAt == 0L }); p.stop(); t.cancel()
    }

    @Test fun `offline never blames the stream`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t) { false }
        val c = named("CNN"); p.live(c); t.runCurrent(); engine.events!!.failed(Failure()); t.runCurrent()
        assertEquals("The TV isn't connected to the internet.", p.problem)
        assertTrue(lib.byKey[c.key]!!.sources.all { it.failedAt == 0L }); t.cancel()
    }

    @Test fun `episodes remember their place and roll on`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        val show = lib.db.titles(Kind.SHOW, null, Sort.NEWEST, 1)[0]; val eps = runBlocking { lib.api!!.show(7000).episodes }
        p.episode(show, eps, 0); t.runCurrent(); engine.duration = 2_640_000; engine.works(); engine.position = 900_000
        p.stop(); t.runCurrent(); Thread.sleep(300); t.runCurrent()
        val saved = lib.db.progress(Kind.SHOW, show.key).single(); assertEquals(900_000, saved.position); assertEquals(1, saved.episode)
        p.episode(show, eps, 0, saved.position); t.runCurrent(); assertEquals(900_000L, engine.resumed.last()); engine.works()
        engine.events!!.ended(); t.runCurrent(); assertEquals(1, (p.item as Item.Show).index)
        p.stop(); t.cancel()
    }

    @Test fun `a channel with nothing to replay stops promising it for a week`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        val c = named("CBC Halifax"); val show = Programme("cbht.ca", lib.clock() - 7_200_000, lib.clock() - 3_600_000, "Land and Sea", "")
        val recorded = c.sources.count { it.archiveDays > 0 }; assertEquals(3, lib.replayDays(c))
        // No answer at all says nothing about the recordings.
        p.catchUp(c, show); t.runCurrent(); repeat(recorded) { engine.events!!.failed(Failure()); t.runCurrent() }
        assertEquals("This programme can't be replayed right now.", p.problem); assertEquals(3, lib.replayDays(c))
        p.tryAgain(); t.runCurrent(); repeat(recorded) { engine.events!!.failed(Failure(missing = true)); t.runCurrent() }
        assertEquals("Your provider has no recording of this programme.", p.problem); assertEquals(0, lib.replayDays(c)); assertEquals(2, lib.replayDays(named("TSN 1")))
        assertEquals("a replay isn't held against the live streams", 0L, lib.byKey[c.key]!!.sources.maxOf { it.failedAt })
        p.tryAgain(); t.runCurrent(); engine.works(); t.runCurrent(); assertEquals("one that plays after all is offered again", 3, lib.replayDays(c))
        p.stop(); t.cancel()
        val old = c.sources.filter { it.archiveDays > 0 }; old.forEach { lib.replayed(it.streamId, false) }; assertEquals(0, lib.replayDays(c))
        lib.prefs.replayMarks = old.associate { it.streamId to lib.clock() - 169 * 3_600_000L }; assertEquals(3, lib.replayDays(c))
        // Three Canadian channels with nothing speak for the rest, until one plays.
        fun ask(name: String, worked: Boolean) = named(name).sources.filter { it.archiveDays > 0 }.forEach { lib.replayed(it.streamId, worked) }
        ask("CBC Halifax", false); ask("TSN 1", false); assertEquals(2, lib.replayDays(named("TSN 3")))
        ask("TSN 2", false); assertEquals(0, lib.replayDays(named("TSN 3")))
        ask("TSN 4", true); assertEquals(2, lib.replayDays(named("TSN 3"))); assertEquals(2, lib.replayDays(named("TSN 4"))); assertEquals(0, lib.replayDays(named("TSN 1")))
    }

    @Test fun `starting over a programme that's still on carries on until it's live`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t)
        val c = named("TSN 1"); val start = clock / 60_000 * 60_000 - 45 * 60_000; val game = Programme("tsn1.ca", start, start + 180 * 60_000, "Senators at Bruins", "")
        fun asked() = engine.opened.last().substringAfter("/secret/").substringBefore("/")
        p.catchUp(c, game); t.runCurrent(); engine.works(); assertEquals("45", asked())
        clock += 45 * 60_000 + 20_000; engine.events!!.ended(); t.runCurrent(); engine.works()
        assertEquals("the part recorded meanwhile", "45", asked()); assertEquals(45 * 60_000L, (p.item as Item.CatchUp).before)
        clock += 2 * 60_000; engine.events!!.ended(); t.runCurrent(); assertEquals("2", asked())
        repeat(p.otherStreams) { engine.events!!.failed(Failure(404)); t.runCurrent() }
        assertTrue("nothing further yet: live, not an error", p.isLive); assertEquals(c.key, p.channel!!.key); assertEquals("You're all caught up. This is live.", p.notice); assertEquals(2, lib.replayDays(c))
        // A finished programme simply ends.
        p.catchUp(c, game.copy(start = start - 3_600_000, stop = start)); t.runCurrent(); engine.works(); assertEquals("60", asked()); engine.events!!.ended(); t.runCurrent(); assertEquals(Status.IDLE, p.status)
        // Less than a minute in, starting over is the live channel.
        p.catchUp(c, game.copy(start = clock - 20_000)); t.runCurrent(); assertTrue(p.isLive)
        p.stop(); t.cancel()
    }

    @Test fun `skipping in a replay asks for the minute instead of downloading up to it`() {
        runBlocking { ready() }
        val t = TestScope(StandardTestDispatcher()); val engine = FakeEngine(); val p = Playback(lib, engine, t); val m = 60_000L
        val c = named("TSN 1"); val start = clock / m * m - 45 * m; val game = Programme("tsn1.ca", start, start + 180 * m, "Senators at Bruins", "")
        fun asked() = engine.opened.last().substringAfter("/secret/").substringBefore("/")
        fun before() = (p.item as Item.CatchUp).before / m
        p.catchUp(c, game); t.runCurrent(); engine.works(); t.runCurrent(); assertEquals(45 * m, p.duration)
        p.seek(5_000); assertEquals("already downloaded: no new request", 1, engine.opened.size); assertEquals(5_000L, engine.position)
        p.seek(20 * m + 10_000); t.runCurrent(); assertEquals("24", asked()); assertEquals(21, before()); assertEquals(21 * m, p.position); assertEquals(45 * m, p.duration)
        engine.works(); t.runCurrent(); engine.position = 30_000; t.advanceTimeBy(300); t.runCurrent(); assertEquals("time counts from the programme's start", 21 * m + 30_000, p.position)
        p.seek(21 * m); t.runCurrent(); assertEquals(21, before()); engine.works(); t.runCurrent(); p.seek(10 * m + 50_000); t.runCurrent(); assertEquals("35", asked()); assertEquals(10, before())
        // A break partway through picks up at the minute it stopped, not from the beginning.
        engine.works(); t.runCurrent(); engine.position = 5 * m + 20_000; t.advanceTimeBy(300); t.runCurrent(); engine.events!!.failed(Failure()); t.advanceTimeBy(500); t.runCurrent(); assertEquals(15, before()); assertEquals("30", asked()); assertEquals(0L, engine.resumed.last())
        engine.works(); t.runCurrent(); p.seek(p.duration); t.runCurrent(); assertTrue("skipping to the end of what's recorded is live", p.isLive)
        p.catchUp(c, game.copy(start = start - 60 * m, stop = start)); t.runCurrent(); engine.works(); t.runCurrent(); p.seek(60 * m); t.runCurrent(); assertEquals("the last minute of a finished one", 59, before())
        p.stop(); t.cancel()
    }

    @Test fun `catch-up asks in the server's own time`() = runBlocking {
        ready()
        val start = Instant.parse("2026-07-01T22:00:00Z").toEpochMilli()
        assertEquals("${provider.url}/timeshift/mary/secret/60/2026-07-01:23-00/1005.ts", lib.api!!.catchUpUrl(1005, start, start + 3_600_000, "Europe/London"))
    }

    @Test fun `the server's own clock beats the zone it names`() = runBlocking {
        ready(); assertEquals("Europe/London", lib.prefs.zone)
        // Some servers name one zone, say Cairo, while their clock and recordings run on UTC.
        val stamp = Instant.parse("2026-07-01T13:54:39Z").epochSecond
        assertEquals("Z", Xtream.serverZone("Africa/Cairo", "2026-07-01 13:54:39", stamp))
        assertEquals("-04:00", Xtream.serverZone("UTC", "2026-07-01 09:54:41", stamp))
        assertEquals("a zone that agrees keeps its summer time", "America/Toronto", Xtream.serverZone("America/Toronto", "2026-07-01 09:54:38", stamp))
        assertEquals("+05:30", Xtream.serverZone("", "2026-07-01 19:24:39", stamp))
        assertEquals("Europe/London", Xtream.serverZone("Europe/London", "", stamp)); assertEquals("Europe/London", Xtream.serverZone("Europe/London", "2026-07-01 13:54:39", 0))
        val start = Instant.parse("2026-07-01T13:00:00Z").toEpochMilli()
        assertTrue(lib.api!!.catchUpUrl(1005, start, start + 3_600_000, "Z").endsWith("/60/2026-07-01:13-00/1005.ts"))
    }

    @Test fun `guide times honour their offset`() {
        fun iso(s: String) = Instant.ofEpochMilli(Xmltv.time(s)).toString()
        assertEquals("2026-12-20T00:00:00Z", iso("20261219200000 -0400"))
        assertEquals("2026-02-28T23:30:00Z", iso("20260301010000 +0130"))
        assertEquals("2024-02-29T12:00:00Z", iso("20240229120000"))
        assertEquals(0, Xmltv.time("garbage")); assertFalse(Xmltv.time("202612192000") == 0L)
    }
}
