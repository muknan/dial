package app.dial.tv.device

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer

private interface User32 : Library {
    fun GetWindowLongW(window: Pointer, what: Int): Int
    fun SetWindowLongW(window: Pointer, what: Int, value: Int): Int
    fun GetWindowPlacement(window: Pointer, place: Pointer): Boolean
    fun SetWindowPlacement(window: Pointer, place: Pointer): Boolean
    fun SetWindowPos(window: Pointer, after: Pointer?, x: Int, y: Int, width: Int, height: Int, flags: Int): Boolean
    fun MonitorFromWindow(window: Pointer, otherwise: Int): Pointer
    fun GetMonitorInfoW(monitor: Pointer, info: Pointer): Boolean
}

/**
 * Full screen the way Windows' own programs do it: the frame comes off and the window covers its whole screen, taskbar included.
 * The toolkit's version leaves the title bar and its buttons on top of the picture.
 */
class FullScreen(private val window: ComposeWindow) {
    private val api by lazy { Native.load("user32", User32::class.java) }
    private var before: Memory? = null
    var on by mutableStateOf(false); private set

    fun set(wide: Boolean) { if (wide != on) runCatching { if (wide) fill() else restore() }.onFailure { Journal.w("Full screen", it) } }

    fun front() { window.toFront(); window.requestFocus() }

    private fun fill() {
        val h = Pointer(window.windowHandle); val place = Memory(44).apply { clear(); setInt(0, 44) }; val info = Memory(40).apply { clear(); setInt(0, 40) }
        check(api.GetWindowPlacement(h, place) && api.GetMonitorInfoW(api.MonitorFromWindow(h, 2), info))
        before = place; on = true
        api.SetWindowLongW(h, STYLE, api.GetWindowLongW(h, STYLE) and FRAME.inv())
        val left = info.getInt(4); val top = info.getInt(8)
        api.SetWindowPos(h, null, left, top, info.getInt(12) - left, info.getInt(16) - top, FRAME_CHANGED or NO_OWNER_ORDER)
    }

    private fun restore() {
        val h = Pointer(window.windowHandle)
        api.SetWindowLongW(h, STYLE, api.GetWindowLongW(h, STYLE) or FRAME)
        before?.let { api.SetWindowPlacement(h, it) }
        api.SetWindowPos(h, null, 0, 0, 0, 0, FRAME_CHANGED or NO_OWNER_ORDER or NO_ORDER or NO_MOVE or NO_SIZE)
        before = null; on = false
    }

    private companion object {
        const val STYLE = -16
        /** Title bar, its three buttons and the edge that resizes. */
        const val FRAME = 0x00C00000 or 0x00040000 or 0x00080000 or 0x00020000 or 0x00010000
        const val NO_SIZE = 1; const val NO_MOVE = 2; const val NO_ORDER = 4; const val FRAME_CHANGED = 0x20; const val NO_OWNER_ORDER = 0x200
    }
}
