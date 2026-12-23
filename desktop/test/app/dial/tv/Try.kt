package app.dial.tv

import app.dial.tv.core.Region
import app.dial.tv.data.Login
import app.dial.tv.device.TrayMenu
import app.dial.tv.device.OnlyOne
import kotlinx.coroutines.launch
import java.io.File
import javax.swing.SwingUtilities

/** Starts the packaged program on a pretend provider with invented channels: program, clips folder, seconds. */
fun main(args: Array<String>) {
    val provider = FakeProvider(System.currentTimeMillis()).apply { clip = File(args[1], "wide.ts"); film = File(args[1], "film.mkv") }.start()
    val home = kotlin.io.path.createTempDirectory("dial-try").toFile()
    app.dial.tv.core.Logos.source = { DialPc::class.java.classLoader.getResourceAsStream("logos.txt")!!.bufferedReader() }
    val app = DialPc(home)
    SwingUtilities.invokeAndWait { app.scope.launch {
        app.library.signIn(Login.parse(provider.url, "mary", "secret")!!)
        app.library.prefs.apply { places = listOf("CA", "US", "UK"); region = Region.ATLANTIC; seenRemote = true; seenPick = true; volume = 0 }
        app.library.load(); app.library.refresh()
    } }
    val end = System.currentTimeMillis() + 30_000
    while (app.library.prefs.guideAt == 0L && System.currentTimeMillis() < end) Thread.sleep(50)
    if (args[0] == "tray") { trayMenu(File(args[1]).parentFile); Runtime.getRuntime().halt(0) }
    if (args[0] == "screen") { screen(app, home, File(args[1]).parentFile); provider.stop(); Runtime.getRuntime().halt(0) }
    if (args[0] == "inside") { inside(app, home, File(args[1]).parentFile); provider.stop(); Runtime.getRuntime().halt(0) }
    app.engine.release(); app.library.db.close()
    val p = ProcessBuilder(args[0]).apply { environment()["JAVA_TOOL_OPTIONS"] = "-Ddial.home=${home.path.replace('\\', '/')}"; redirectErrorStream(true); redirectOutput(File(args[1], "try.log")) }.start()
    println("PID ${p.pid()}"); System.out.flush()
    p.waitFor(args[2].toLong(), java.util.concurrent.TimeUnit.SECONDS)
    p.descendants().forEach { it.destroy() }; p.destroy(); Thread.sleep(800)
    provider.stop(); home.deleteRecursively()
    Runtime.getRuntime().halt(0)
}

/** The real window in this process, clicked through its own events so nobody's mouse is touched. Says what playing costs. */
private fun inside(app: DialPc, home: File, out: File) {
    kotlin.concurrent.thread { window(app, OnlyOne(home)) }
    fun win() = java.awt.Window.getWindows().firstOrNull { it.isShowing } as? java.awt.Frame
    while (win() == null) Thread.sleep(100)
    val w = win()!!; Thread.sleep(5000)
    fun click(x: Float, y: Float) = SwingUtilities.invokeAndWait {
        val i = w.insets; val px = i.left + ((w.width - i.left - i.right) * x).toInt(); val py = i.top + ((w.height - i.top - i.bottom) * y).toInt()
        val c = w.findComponentAt(px, py); val at = SwingUtilities.convertPoint(w, px, py, c)
        for (e in listOf(java.awt.event.MouseEvent.MOUSE_MOVED, java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED)) c.dispatchEvent(java.awt.event.MouseEvent(c, e, System.currentTimeMillis(), if (e == java.awt.event.MouseEvent.MOUSE_PRESSED) java.awt.event.InputEvent.BUTTON1_DOWN_MASK else 0, at.x, at.y, 1, false, if (e == java.awt.event.MouseEvent.MOUSE_MOVED) 0 else 1))
    }
    val me = ProcessHandle.current(); fun cpu() = me.info().totalCpuDuration().get().toMillis()
    fun say(name: String) {
        val c = cpu(); val t = System.nanoTime(); val dropped = app.engine.stats().last().second.toInt(); val seen = HashSet<Int>(); var last: Any? = null
        while (System.nanoTime() - t < 5_000_000_000) { val f = app.engine.frame; if (f !== last) { last = f; seen += System.identityHashCode(f) }; Thread.sleep(2) }
        println("%-10s %.2f cores, %.0f pictures a second, %s missed, %s".format(name, (cpu() - c) / 5000.0, seen.size / 5.0, app.engine.stats().last().second.toInt() - dropped, app.engine.stats().take(4).joinToString { it.second }))
        ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", File(out, "shot.ps1").path, "${me.pid()}", File(out, "in-$name.png").path).inheritIO().start().waitFor()
    }
    say("idle")
    click(.041f, .41f); Thread.sleep(1000); click(.114f, .182f); Thread.sleep(800); click(.39f, .08f); Thread.sleep(4000); say("corner")
    click(.838f, .222f); Thread.sleep(4500); say("window")
    SwingUtilities.invokeAndWait { w.extendedState = java.awt.Frame.MAXIMIZED_BOTH }; Thread.sleep(2000); say("whole")
    app.engine.release()
}

/** Full screen and back, from a normal window and from a maximised one, as Windows itself sees it. */
private fun screen(app: DialPc, home: File, out: File) {
    kotlin.concurrent.thread { window(app, OnlyOne(home)) }
    fun win() = java.awt.Window.getWindows().firstOrNull { it.isShowing } as? java.awt.Frame
    while (win() == null) Thread.sleep(100)
    val w = win()!!; Thread.sleep(3000)
    fun say(label: String) = ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", File(out, "winstate.ps1").path, "${ProcessHandle.current().pid()}", label).inheritIO().start().waitFor()
    fun wide() { SwingUtilities.invokeAndWait { app.ui.window!!.let { it.wide(!it.wide) } }; Thread.sleep(1200) }
    fun shot(name: String) = ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", File(out, "shot.ps1").path, "${ProcessHandle.current().pid()}", File(out, "$name.png").path).inheritIO().start().waitFor()
    say("window"); wide(); say("full screen from a window"); wide(); say("back")
    SwingUtilities.invokeAndWait { w.extendedState = java.awt.Frame.MAXIMIZED_BOTH }; Thread.sleep(1200); say("maximised"); wide(); say("full screen from maximised"); shot("full"); wide(); shot("maxed"); say("back to maximised")
    wide(); say("full screen again")
    SwingUtilities.invokeAndWait { w.dispatchEvent(java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING)) }; Thread.sleep(1500); say("closed")
    val tray = java.awt.SystemTray.getSystemTray().trayIcons; println("near the clock: rect ${tray.size} icon, window showing ${w.isShowing}")
    trayMenu(out)
    SwingUtilities.invokeAndWait { tray.first().actionListeners.first().actionPerformed(java.awt.event.ActionEvent(tray.first(), 0, "")) }; Thread.sleep(1500); say("opened again")
    println("rect: icons now ${java.awt.SystemTray.getSystemTray().trayIcons.size}, saved maximised ${app.store.bool("windowMax")}, size ${app.store.text("window")}")
    app.engine.release()
}

/** The menu beside the clock exactly as Windows shows it, in the style the real app runs in: a small piece of the real screen. */
private fun trayMenu(out: File) {
    SwingUtilities.invokeAndWait { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    lateinit var m: TrayMenu; val b = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
    SwingUtilities.invokeAndWait { m = TrayMenu(listOf("Open Dial" to {}, "Quit Dial" to {})); m.show(java.awt.Point(b.width - 420, b.height - 20)); m.window.dispatchEvent(java.awt.event.KeyEvent(m.window, java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.CHAR_UNDEFINED)) }
    Thread.sleep(700); val r = m.window.bounds.apply { grow(6, 6) }
    val shot = java.awt.Robot().createMultiResolutionScreenCapture(r).resolutionVariants.last() as java.awt.image.BufferedImage
    javax.imageio.ImageIO.write(shot, "png", File(out, "tray-menu.png")); println("tray menu ${m.window.bounds}, picture ${shot.width}x${shot.height}"); SwingUtilities.invokeAndWait { m.window.dispose() }
}
