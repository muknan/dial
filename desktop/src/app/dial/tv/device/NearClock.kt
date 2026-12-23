package app.dial.tv.device

import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Point
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.Window
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BaseMultiResolutionImage
import javax.swing.JComponent
import javax.swing.JDialog

/** Dial's icon beside the clock: there while the window is closed, so Dial opens at once and reminders still come. */
class NearClock(private val open: () -> Unit, private val quit: () -> Unit) {
    private val icon by lazy {
        TrayIcon(BaseMultiResolutionImage(*listOf(16, 20, 24, 28, 32, 48).map(::mark).toTypedArray()), "Dial").apply {
            isImageAutoSize = true
            addActionListener { open() } // a click on what it says
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) open() }
                override fun mouseReleased(e: MouseEvent) { if (e.button == MouseEvent.BUTTON3) menu() }
            })
        }
    }

    /** False where there is no such place, so closing the window has to quit. */
    fun show(): Boolean = SystemTray.isSupported() && runCatching { SystemTray.getSystemTray().run { if (icon !in trayIcons) add(icon) } }.onFailure { Journal.w("No icon near the clock", it) }.isSuccess
    fun hide() { if (SystemTray.isSupported()) SystemTray.getSystemTray().run { if (icon in trayIcons) remove(icon) } }
    fun say(title: String, text: String) = icon.displayMessage(title, text, TrayIcon.MessageType.NONE)

    private fun menu() = TrayMenu(listOf("Open Dial" to open, "Quit Dial" to quit)).show(MouseInfo.getPointerInfo().location)
}

/** The icon's menu, drawn by Dial from edge to edge. Java's own is small and blurry, and its Swing one gets a thick white frame from Windows' style. */
class TrayMenu(private val choices: List<Pair<String, () -> Unit>>) {
    private var on = -1
    private val list = object : JComponent() {
        override fun getPreferredSize() = Dimension(ACROSS, choices.size * ROW + 2 * PAD)
        override fun paintComponent(g: Graphics) {
            g as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            g.color = SHEET; g.fillRect(0, 0, width, height); g.font = Font("Segoe UI", Font.PLAIN, 14); val f = g.fontMetrics
            choices.forEachIndexed { i, (label, _) ->
                val top = PAD + i * ROW
                if (i == on) { g.color = LIT; g.fillRoundRect(PAD, top, width - 2 * PAD, ROW, 10, 10) }
                g.color = PAPER; g.drawString(label, PAD + 12, top + (ROW - f.height) / 2 + f.ascent)
            }
        }
    }
    internal val window = JDialog().apply {
        isUndecorated = true; isAlwaysOnTop = true; isResizable = false; type = Window.Type.UTILITY
        background = SHEET; rootPane.border = null; contentPane = list; pack()
    }

    init {
        fun light(i: Int) { if (i != on) { on = i; list.repaint() } }
        fun at(e: MouseEvent) = ((e.y - PAD).floorDiv(ROW)).takeIf { it in choices.indices } ?: -1
        fun take(i: Int) { val act = choices.getOrNull(i)?.second ?: return; window.dispose(); act() }
        val mouse = object : MouseAdapter() {
            override fun mouseMoved(e: MouseEvent) = light(at(e)); override fun mouseDragged(e: MouseEvent) = light(at(e)); override fun mouseExited(e: MouseEvent) = light(-1)
            override fun mouseReleased(e: MouseEvent) { if (list.contains(e.point)) take(at(e)) }
        }
        list.addMouseListener(mouse); list.addMouseMotionListener(mouse)
        window.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) { when (e.keyCode) {
                KeyEvent.VK_ESCAPE -> window.dispose(); KeyEvent.VK_ENTER, KeyEvent.VK_SPACE -> take(on)
                KeyEvent.VK_DOWN -> light((on + 1) % choices.size); KeyEvent.VK_UP -> light(if (on <= 0) choices.lastIndex else on - 1)
            } }
        })
        window.addWindowFocusListener(object : WindowAdapter() { override fun windowLostFocus(e: WindowEvent) { window.dispose() } })
    }

    /** Just above the pointer, and always whole on its screen. */
    fun show(at: Point) {
        val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration }.firstOrNull { it.bounds.contains(at) } ?: window.graphicsConfiguration
        val edge = Toolkit.getDefaultToolkit().getScreenInsets(screen); val b = screen.bounds
        window.setLocation(at.x.coerceIn(b.x + edge.left + GAP, maxOf(b.x + edge.left + GAP, b.x + b.width - edge.right - window.width - GAP)),
            (at.y - window.height - GAP).coerceIn(b.y + edge.top + GAP, maxOf(b.y + edge.top + GAP, b.y + b.height - edge.bottom - window.height - GAP)))
        roundFrame(window, LIT); window.isVisible = true; window.toFront(); window.requestFocus()
    }

    private companion object { const val ACROSS = 188; const val ROW = 36; const val PAD = 5; const val GAP = 8; val SHEET = Color(0x14171D); val LIT = Color(0x2B303A); val PAPER = Color(0xF4F1EA) }
}
