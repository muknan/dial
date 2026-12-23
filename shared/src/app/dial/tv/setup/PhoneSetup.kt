package app.dial.tv.setup

import androidx.compose.ui.graphics.ImageBitmap
import app.dial.tv.device.imageOf
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * A one-page website on the TV, open only while the sign-in screen is showing, so the details can be pasted on a phone.
 * The address carries a random code: without it every request is refused.
 */
class PhoneSetup(private val scope: CoroutineScope, private val submit: suspend (server: String, user: String, pass: String) -> String?) {
    private val code = SecureRandom().let { r -> String(CharArray(6) { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }) }
    private var socket: ServerSocket? = null
    private var job: Job? = null
    private var refused = 0

    /** Starts listening and returns the address to open, or null when the TV has no home-network address. */
    fun start(host: String? = homeAddress()): String? {
        if (host == null) return null
        // Only on the home network's address, so nothing else the TV is connected to can reach it.
        val s = runCatching { ServerSocket(0, 8, InetAddress.getByName(host)) }.getOrNull() ?: return null
        socket = s
        // Each connection on its own: phone browsers open a spare one first and leave it idle.
        job = scope.launch(Dispatchers.IO) { while (!s.isClosed) try { val c = s.accept(); scope.launch(Dispatchers.IO) { runCatching { c.use(::answer) } } } catch (_: Exception) { } }
        return "http://$host:${s.localPort}/$code"
    }

    fun stop() { socket?.close(); socket = null; job?.cancel() }

    private fun answer(c: Socket) {
        c.soTimeout = 5000
        val input = c.getInputStream().buffered()
        val (method, path) = line(input).split(' ').let { it[0] to it.getOrElse(1) { "" } }
        var length = 0
        while (true) { val h = line(input); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        if (path != "/$code") { if (++refused > 30) stop(); return reply(c, "404 Not Found", "Not found") }
        if (method != "POST") return reply(c, "200 OK", page(form("", "", null)))
        val body = ByteArray(length.coerceIn(0, 8192)); var n = 0
        while (n < body.size) { val r = input.read(body, n, body.size - n); if (r < 0) break; n += r }
        val f = String(body, 0, n).split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8").trim() }
        val problem = runBlocking { submit(f["server"].orEmpty(), f["user"].orEmpty(), f["pass"].orEmpty()) }
        reply(c, "200 OK", page(if (problem == null) "<h1>Signed in</h1><p>You can put your phone down. The rest is on the TV.</p>" else form(f["server"].orEmpty(), f["user"].orEmpty(), problem)))
    }

    private fun line(i: InputStream): String { val b = StringBuilder(); while (b.length < 4096) { val c = i.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }; return b.toString() }
    private fun reply(c: Socket, status: String, html: String) {
        val b = html.toByteArray()
        c.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
    }

    private fun safe(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
    private fun form(server: String, user: String, problem: String?) = """
        <h1>Sign in on your TV</h1>
        <p>Paste the details from your provider. If they sent one long link, paste it in the first box and leave the rest empty.</p>
        ${if (problem != null) "<p class=bad role=alert>${safe(problem)}</p>" else ""}
        <form method=post onsubmit="b.disabled=true;b.textContent='Signing in…'">
        <label>Server address or link<input name=server value="${safe(server)}" required autocapitalize=none autocorrect=off spellcheck=false inputmode=url placeholder="http://example.com:8080"></label>
        <label>Username<input name=user value="${safe(user)}" autocapitalize=none autocorrect=off spellcheck=false></label>
        <label>Password<input name=pass type=password autocapitalize=none></label>
        <button id=b>Sign in</button></form>"""

    private fun page(body: String) = """<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>Dial</title><style>
        body{margin:0;background:#0c0e12;color:#f4f1ea;font:17px/1.5 system-ui,sans-serif}main{max-width:26rem;margin:auto;padding:2rem 1.25rem}h1{font-size:1.6rem;line-height:1.2;margin:0 0 .5rem}p{color:#b6b4ae;margin:0 0 1.25rem}
        label{display:block;margin:0 0 1rem;font-weight:600}input{box-sizing:border-box;width:100%;margin-top:.35rem;padding:.8rem;border:1px solid #3a3e47;border-radius:10px;background:#171a20;color:inherit;font:inherit}
        button{width:100%;padding:.9rem;border:0;border-radius:10px;background:#f4f1ea;color:#0c0e12;font:600 1.05rem system-ui}button:disabled{opacity:.6}.bad{color:#ff9a85}input:focus,button:focus{outline:3px solid #ff6a4d;outline-offset:2px}</style><main>$body</main></html>"""

    companion object {
        fun homeAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.asSequence() }
                .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()

        fun qr(text: String, size: Int = 512): ImageBitmap {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
            val px = IntArray(size * size) { if (m.get(it % size, it / size)) 0xFF0C0E12.toInt() else 0xFFF4F1EA.toInt() }
            return imageOf(px, size, size)
        }
    }
}
