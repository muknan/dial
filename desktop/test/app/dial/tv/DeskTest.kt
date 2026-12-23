package app.dial.tv

import androidx.compose.ui.input.key.Key
import app.dial.tv.player.Status
import app.dial.tv.ui.Tab
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskTest {
    @Test fun `every page draws`() = Stage().use { s ->
        s.shot("home")
        for (t in listOf(Tab.LIVE, Tab.GUIDE, Tab.MOVIES, Tab.SHOWS, Tab.SETTINGS, Tab.SEARCH)) { s.ui { s.ui.go(t) }; s.pause(1200); s.shot(t.name.lowercase()) }
    }

    @Test fun `a channel plays`() = Stage().use { s ->
        s.ui { s.ui.go(Tab.LIVE) }; s.pause(800)
        println("focus: ${s.focus()}")
        s.press(Key.DirectionRight); s.until("the preview", 15_000) { s.play.status == Status.PLAYING }
        s.pause(800); s.shot("live-preview")
        s.press(Key.Enter); s.pause(900); assertTrue(s.ui { s.play.fullScreen }); s.shot("live-full")
        println(s.ui { s.app.engine.stats() })
    }
}
