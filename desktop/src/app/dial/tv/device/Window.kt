package app.dial.tv.device

import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Line2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.io.RandomAccessFile

private interface Dwm : Library { fun DwmSetWindowAttribute(window: Pointer, what: Int, value: IntByReference, size: Int): Int }

/** Every layer of the window in the page's colour, or the part that's new flashes white while the window grows. */
fun darkInside(c: java.awt.Component) { c.background = Color(0x0C0E12); (c as? java.awt.Container)?.components?.forEach(::darkInside) }

/** The title bar in the page's own colour (older Windows: at least a dark one). */
fun darkFrame(w: ComposeWindow) {
    runCatching {
        val dwm = Native.load("dwmapi", Dwm::class.java); val h = Pointer(w.windowHandle)
        dwm.DwmSetWindowAttribute(h, 20, IntByReference(1), 4)
        dwm.DwmSetWindowAttribute(h, 35, IntByReference(0x120E0C), 4)
    }.onFailure { Journal.w("The title bar stays light", it) }
}

/** Windows 11's round corners and shadow, with a thin edge in [edge]'s colour, for a small window of our own. */
fun roundFrame(w: java.awt.Window, edge: Color) {
    runCatching {
        val dwm = Native.load("dwmapi", Dwm::class.java); val h = Native.getWindowPointer(w)
        dwm.DwmSetWindowAttribute(h, 33, IntByReference(2), 4)
        dwm.DwmSetWindowAttribute(h, 34, IntByReference(edge.blue shl 16 or (edge.green shl 8) or edge.red), 4)
    }.onFailure { Journal.w("Square corners", it) }
}

/** The dial: the same mark as on the TV, drawn at the size it's needed. */
fun mark(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { b ->
    val g = b.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    val s = size / 64.0; g.scale(s, s)
    g.color = Color(0x171B22); g.fill(RoundRectangle2D.Double(0.0, 0.0, 64.0, 64.0, 16.0, 16.0))
    g.stroke = BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.color = Color(0xF4F1EA); g.draw(Arc2D.Double(11.0, 11.5, 42.0, 42.0, -45.0, 270.0, Arc2D.OPEN))
    g.color = Color(0xFF6A4D); g.draw(Line2D.Double(32.0, 32.5, 42.0, 22.5))
    g.dispose()
}

/** Where the window was last, as long as that's still on a screen. */
fun lastPlace(text: String?): Rectangle? {
    val n = text?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 } ?: return null
    val r = Rectangle(n[0], n[1], n[2], n[3])
    val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
    return r.takeIf { screens.any { s -> s.intersection(Rectangle(r.x + 80, r.y, (r.width - 160).coerceAtLeast(1), 40)).let { it.width > 100 && it.height > 20 } } }
}

/** One Dial at a time: a second start only brings the first one forward. */
class OnlyOne(private val home: File) {
    private val call = File(home, "show")
    private val lock = home.mkdirs().let { RandomAccessFile(File(home, "running"), "rw").channel.tryLock() }
    val first: Boolean get() = lock != null
    fun callOther() { call.writeText("") }
    fun called(): Boolean = call.exists() && call.delete()
}
