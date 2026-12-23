package app.dial.tv.device

import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.MouseInfo
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BaseMultiResolutionImage
import javax.swing.BorderFactory
import javax.swing.JDialog
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.plaf.basic.BasicMenuItemUI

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

    /** The menu in Dial's own colours. The one Java offers is small, white and blurry on a sharp screen. */
    internal fun choices(): JPopupMenu = JPopupMenu().apply {
        background = SHEET; border = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), BorderFactory.createEmptyBorder(5, 5, 5, 5))
        for ((label, act) in listOf("Open Dial" to open, "Quit Dial" to quit)) add(JMenuItem(label).apply {
            setUI(object : BasicMenuItemUI() {
                override fun installDefaults() { super.installDefaults(); selectionBackground = LINE; selectionForeground = PAPER }
                override fun paintBackground(g: Graphics, item: JMenuItem, colour: Color) { val was = g.color; g.color = if (item.model.isArmed) LINE else SHEET; g.fillRect(0, 0, item.width, item.height); g.color = was }
            })
            background = SHEET; foreground = PAPER; isOpaque = true; font = Font("Segoe UI", Font.PLAIN, 13); border = BorderFactory.createEmptyBorder(0, 10, 0, 10)
            preferredSize = Dimension(170, 32); addActionListener { act() }
        })
    }

    private fun menu() {
        val at = MouseInfo.getPointerInfo().location
        // A menu needs a window to belong to, or a click elsewhere wouldn't close it.
        val owner = JDialog().apply { isUndecorated = true; setSize(1, 1); location = at; isAlwaysOnTop = true; type = java.awt.Window.Type.UTILITY }
        val menu = choices()
        menu.addPopupMenuListener(object : javax.swing.event.PopupMenuListener {
            override fun popupMenuWillBecomeVisible(e: javax.swing.event.PopupMenuEvent) = Unit
            override fun popupMenuWillBecomeInvisible(e: javax.swing.event.PopupMenuEvent) { owner.dispose() }
            override fun popupMenuCanceled(e: javax.swing.event.PopupMenuEvent) = Unit
        })
        owner.addWindowFocusListener(object : WindowAdapter() { override fun windowLostFocus(e: WindowEvent) { menu.isVisible = false } })
        owner.isVisible = true; owner.toFront(); menu.show(owner, 0, -menu.preferredSize.height)
    }

    private companion object { val SHEET = Color(0x14171D); val LINE = Color(0x2B303A); val PAPER = Color(0xF4F1EA) }
}
