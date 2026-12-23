package app.dial.tv

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import app.dial.tv.player.Item
import app.dial.tv.player.Status
import app.dial.tv.ui.Page
import app.dial.tv.ui.Pointing
import app.dial.tv.ui.Tab
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Walks the Windows app with a mouse and a keyboard, and leaves a picture of every screen in shots/. */
class DeskTest {
    @Test fun `every page draws`() = Stage().use { s ->
        s.shot("home")
        for (t in listOf("Live TV", "Guide", "Movies", "Shows", "Settings", "Search")) { s.click(t); s.pause(900); s.shot(t.lowercase().replace(' ', '-')) }
        s.click("Settings"); s.pause(300); s.ui { s.ui.open(Page.Remote) }; s.pause(400); s.shot("shortcuts"); s.click("Back"); s.pause(300)
        assertTrue(s.ui { s.ui.pages.isEmpty() })
    }

    @Test fun `a channel plays in the corner, then fills the window, then comes back`() = Stage().use { s ->
        s.click("Live TV"); s.pause(500); s.click("Sports"); s.pause(600)
        assertNull("choosing a list must not start anything", s.ui { s.play.item })
        s.click("TSN 1"); s.until("the preview") { s.play.status == Status.PLAYING }
        assertFalse(s.ui { s.play.fullScreen }); s.pause(700); s.shot("live-playing")
        val at = s.find("TSN 1")
        s.click(at); s.pause(500); assertTrue("the second click fills the window", s.ui { s.play.fullScreen })
        s.move(Offset(600f, 300f)); s.move(Offset(620f, 310f)); s.pause(400); s.shot("player-live"); assertTrue(s.has("Add favourite"))
        s.pause(3600); assertFalse("the controls leave when the mouse rests", s.has("Add favourite")); s.shot("player-clean")
        // One click pauses, and not before it's clear it isn't a double one.
        s.click(Offset(600f, 300f)); s.pause(500); assertTrue(s.ui { s.play.paused }); s.click(Offset(600f, 300f)); s.until("playing again") { !s.play.paused && s.play.status == Status.PLAYING }
        s.wheel(Offset(600f, 300f), 4f); assertEquals(80, s.ui { s.lib.prefs.volume })
        s.press(Key.M); assertTrue(s.ui { s.play.muted })
        s.click(Offset(600f, 300f), times = 2); s.pause(400); assertTrue("a double click goes full screen", s.wide); assertFalse(s.ui { s.play.paused })
        s.press(Key.Escape); assertFalse(s.wide); assertTrue(s.ui { s.play.fullScreen })
        s.click("Channels"); s.pause(400); s.shot("player-list"); s.click(Offset(1000f, 300f)); s.pause(300)
        s.press(Key.Escape); s.pause(600); assertFalse(s.ui { s.play.fullScreen }); assertTrue(s.ui { s.play.isLive }); s.shot("live-back")
    }

    @Test fun `right click, the panel and its ways out`() = Stage().use { s ->
        s.rightClick(s.find("CTV Atlantic")); s.shot("menu"); assertTrue(s.has("Add to favourites"))
        s.click(Offset(300f, 500f)); assertNull(s.ui { s.ui.panel }); assertNull("a click beside the panel only closes it", s.ui { s.play.item })
        s.rightClick(s.find("CTV Atlantic")); s.click("Add to favourites"); s.pause(300)
        assertEquals(1, s.ui { s.lib.favs.size }); s.shot("home-favourite")
    }

    @Test fun `a movie by mouse, and back to the same spot`() = Stage().use { s ->
        s.click("Movies"); s.pause(900)
        s.move(s.find("New Releases")); s.wheel(Offset(640f, 600f), 6f); s.pause(700); s.shot("movies-down")
        val card = s.find("Snow on Main Street"); s.click(card); s.pause(900); s.shot("details"); assertTrue(s.ui { s.ui.pages.lastOrNull() is Page.Details })
        s.click("Play"); s.until("the movie", 15_000) { s.play.status == Status.PLAYING && s.play.duration > 100_000 }
        s.move(Offset(600f, 300f)); s.move(Offset(640f, 320f)); s.pause(300); s.shot("player-movie")
        s.click(s.find("Where it is")); s.until("the skip") { s.play.position in 70_000..85_000 && s.play.status == Status.PLAYING }; s.pause(400); s.shot("player-skipped")
        println("STATS ${s.ui { s.app.engine.stats() }}")
        s.click("Back"); s.pause(700); assertTrue(s.ui { s.play.item == null }); s.click("Back"); s.pause(900); s.shot("movies-back")
        assertEquals("the shelf is where it was", card.y, s.find("Snow on Main Street").y, 3f)
    }

    @Test fun `a picture on screen is never drawn over`() = Stage().use { s ->
        s.click("Movies"); s.pause(900); s.click(s.find("Snow on Main Street")); s.pause(700); s.click("Play")
        s.until("the movie", 15_000) { s.play.status == Status.PLAYING && s.app.engine.frame != null }; s.pause(400)
        // The screen is slow to come back for the next picture. The one it holds has to stay whole meanwhile.
        val (before, after) = s.ui {
            val held = s.app.engine.frame!!; fun bytes() = Bitmap.makeFromImage(held).use { it.readPixels()!! }
            bytes().also { Thread.sleep(400) } to bytes()
        }
        assertTrue("the held picture changed", before.contentEquals(after))
    }

    @Test fun `whatever is on, the card on Home has room for it`() = Stage().use { s ->
        var full = 0
        repeat(6) { n -> s.shot("card-$n"); if (s.has("Three generations")) full++; s.click("Something else"); s.pause(700) }
        assertTrue("no card had a description, so this proved nothing", full > 1)
    }

    @Test fun `the guide by mouse`() = Stage().use { s ->
        s.click("Guide"); s.pause(900); s.ui { s.ui.group = "place:CA" }; s.pause(700); s.shot("guide-canada")
        val name = s.find("CBC Halifax"); s.wheel(Offset(700f, 500f), 3f); s.pause(300); assertFalse("the wheel moves the rows", s.has("CBC Halifax").also { println("$name") })
        s.wheel(Offset(700f, 500f), -9f); s.click("Later"); s.pause(400); s.move(Offset(900f, 330f)); s.pause(200); s.shot("guide-later")
        s.click(Offset(900f, 330f)); s.pause(400); assertTrue("a later programme offers a reminder", s.has("Remind me")); assertTrue("and says what it is about", s.has("What happens next")); s.shot("guide-programme")
    }

    @Test fun `typing in search`() = Stage().use { s ->
        s.click("Search"); s.pause(500); s.type("tsn"); s.pause(1200); assertEquals("tsn", s.ui { s.ui.query }); s.shot("search-typed")
        s.press(Key.DirectionDown); s.pause(200); assertFalse(s.ui { Pointing.on }); s.shot("search-keys"); assertTrue(s.focus(), "tsn" in s.focus().lowercase())
    }

    @Test fun `signing in for the first time`() = Stage(signedIn = false).use { s ->
        s.shot("signin")
        s.type(s.provider.url); s.press(Key.Enter); s.type("mary"); s.press(Key.Enter); s.type("wrong"); s.press(Key.Enter); s.pause(1200); s.shot("signin-wrong"); assertNull(s.ui { s.lib.api })
        s.press(Key.Backspace, 5); s.type("secret"); s.click("Sign in"); s.until("the countries", 15_000) { s.lib.api != null }; s.pause(1500); s.shot("countries")
        s.click("Start watching"); s.until("the channels", 20_000) { s.lib.channels.isNotEmpty() && s.lib.prefs.syncedAt > 0 }; s.pause(1200); s.shot("pick"); assertTrue(s.has("Pick your channels"))
    }

    @Test fun `going from channel to channel never leaves a black picture`() = Stage().use { s ->
        s.click("Live TV"); s.pause(400); s.click("Sports"); s.pause(500)
        val picture = Offset(1070f, 160f); val dark = ArrayList<String>()
        for ((n, wait) in listOf(0L, 0L, 60L, 250L, 600L, 1200L, 0L, 120L).withIndex()) {
            s.click("TSN ${n % 4 + 1}")
            var since = 0L; val end = System.currentTimeMillis() + 900 + wait
            while (System.currentTimeMillis() < end) {
                if (s.ui { s.play.status == Status.PLAYING } && s.black(picture)) { if (since == 0L) since = System.currentTimeMillis() } else { if (since > 0) dark += "$n: ${System.currentTimeMillis() - since} ms"; since = 0 }
                Thread.sleep(8)
            }
            if (since > 0) dark += "$n: still black"
        }
        println("DARK $dark"); s.shot("switched"); assertTrue("$dark", dark.isEmpty())
    }

    @Test fun `a channel that is off the air says so and offers a way on`() = Stage().use { s ->
        s.click("Live TV"); s.pause(400); s.click("Sports"); s.pause(500)
        val c = s.ui { s.lib.channels.first { it.name == "TSN 2" } }; s.provider.dead += c.sources.map { it.streamId }
        s.click("TSN 2"); assertEquals("TSN 2", s.ui { s.play.channel?.name }); s.pause(900); assertEquals("the one clicked, not the first in the list", "TSN 2", s.ui { s.play.channel?.name }); assertTrue(s.focus(), "TSN 2" in s.focus())
        s.until("the bad news", 30_000) { s.play.status == Status.FAILED }; s.pause(400); s.shot("dead-corner")
        s.click("TSN 2"); s.pause(900); s.shot("dead-full"); assertTrue(s.has("Try again")); s.click("Back"); s.pause(500); assertFalse(s.ui { s.play.fullScreen })
        s.click("TSN 3"); s.until("another channel") { s.play.status == Status.PLAYING }
    }

    @Test fun `it fits small, tall and wide windows`() {
        for ((name, w, h) in listOf(Triple("small", 884, 541), Triple("tall", 1000, 1300), Triple("wide", 2560, 1000))) Stage(w, h).use { s ->
            s.shot("$name-home"); for (t in listOf("Live TV", "Guide", "Movies")) { s.click(t); s.pause(700); s.shot("$name-${t.lowercase().replace(' ', '-')}") }
        }
    }
}
