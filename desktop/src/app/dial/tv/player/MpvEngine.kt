package app.dial.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dial.tv.device.Device
import app.dial.tv.device.Journal
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.json.JSONArray
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt

@Suppress("FunctionName")
private interface Mpv : Library {
    fun interface Update : Callback { fun call(data: Pointer?) }
    fun mpv_create(): Pointer?
    fun mpv_initialize(h: Pointer): Int
    fun mpv_set_option_string(h: Pointer, name: String, value: String): Int
    fun mpv_command_async(h: Pointer, id: Long, args: Array<String?>): Int
    fun mpv_get_property_string(h: Pointer, name: String): Pointer?
    fun mpv_free(p: Pointer?)
    fun mpv_observe_property(h: Pointer, id: Long, name: String, format: Int): Int
    fun mpv_request_log_messages(h: Pointer, level: String): Int
    fun mpv_wait_event(h: Pointer, seconds: Double): Pointer
    fun mpv_terminate_destroy(h: Pointer)
    fun mpv_render_context_create(to: PointerByReference, h: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(c: Pointer, f: Update, data: Pointer?)
    fun mpv_render_context_update(c: Pointer): Long
    fun mpv_render_context_render(c: Pointer, params: Pointer): Int
    fun mpv_render_context_free(c: Pointer)
}

/** Plays with mpv, which reads nearly every format there is. Its pictures are drawn like any other, so controls can sit on top. */
class MpvEngine(private val scope: CoroutineScope) : Engine {
    override var events: Engine.Events? = null
    private val lib = System.getProperty("compose.application.resources.dir").let { d -> if (d != null) NativeLibrary.addSearchPath("libmpv-2", d) }.let { Native.load("libmpv-2", Mpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")) }
    private val h: Pointer = checkNotNull(lib.mpv_create()) { "mpv didn't start" }
    private val seen = ConcurrentHashMap<String, String>()
    @Volatile private var closing = false

    /** The newest picture, and the size the screen wants it in. */
    var frame: Image? by mutableStateOf(null); private set
    @Volatile private var wanted = 0 to 0
    private val wake = LinkedBlockingQueue<Unit>(1)

    // What was asked for last, so news about an earlier stream is ignored.
    @Volatile private var url = ""
    @Volatile private var entry = -1L
    @Volatile private var code = 0
    @Volatile private var shown = false
    /** Playing, but nobody has been told, because its first picture is still being drawn. */
    @Volatile private var unseen = false
    private var live = false
    private var captions = false

    init {
        for ((k, v) in listOf(
            "config" to "no", "terminal" to "no", "vo" to "libmpv", "idle" to "yes", "ytdl" to "no", "osc" to "no", "osd-level" to "0", "input-default-bindings" to "no", "load-scripts" to "no",
            "hwdec" to "auto-copy", "deinterlace" to "auto", "keepaspect" to "no", "audio-client-name" to "Dial", "user-agent" to "Dial/${Device.version} (Windows)", "network-timeout" to "12",
            "cache" to "yes", "demuxer-max-bytes" to "96MiB", "demuxer-max-back-bytes" to "32MiB", "demuxer-readahead-secs" to "20", "cache-pause-wait" to "2", "alang" to "en", "slang" to "en", "sid" to "no",
            "sub-font" to "Segoe UI", "sub-font-size" to "44", "sub-border-size" to "0", "sub-back-color" to "#99000000", "sub-border-style" to "background-box",
        )) lib.mpv_set_option_string(h, k, v).let { if (it < 0) Journal.w("mpv doesn't take $k") }
        check(lib.mpv_initialize(h) >= 0) { "mpv didn't start" }
        lib.mpv_request_log_messages(h, "error")
        for (p in listOf("time-pos", "duration", "demuxer-cache-duration", "pause", "paused-for-cache", "dwidth", "dheight", "track-list", "frame-drop-count")) lib.mpv_observe_property(h, 0, p, STRING)
        thread(name = "mpv events", isDaemon = true) { listen() }
        thread(name = "mpv pictures", isDaemon = true) { draw() }
    }

    private fun command(vararg a: String) { lib.mpv_command_async(h, 0, arrayOf(*a, null)) }
    private fun set(name: String, v: String) = command("set", name, v)
    private fun get(name: String): String? { val p = lib.mpv_get_property_string(h, name) ?: return null; return p.getString(0, "UTF-8").also { lib.mpv_free(p) } }
    private fun tell(f: Engine.Events.() -> Unit) { val about = url; scope.launch { if (about == url) events?.f() } }

    private fun listen() {
        while (!closing) {
            val e = lib.mpv_wait_event(h, 1.0); val data = e.getPointer(16)
            when (e.getInt(0)) {
                1 -> return
                2 -> { val text = data.getPointer(16).getString(0, "UTF-8"); httpError.find(text)?.let { code = it.groupValues[1].toInt() } }
                6 -> { entry = if (get("path") == url && url.isNotEmpty()) data.getLong(0) else -1L }
                7 -> if (data.getLong(8) == entry) when (data.getInt(0)) {
                    0 -> tell { ended() }
                    4 -> { val c = code; val error = data.getInt(4); entry = -1; Journal.w("The stream stopped: mpv $error, server answer $c"); tell { failed(Failure(c, decoder = error == -16, missing = c == 404 || error == -17)) } }
                }
                21 -> if (!shown && entry >= 0) {
                    shown = true; val (w, t) = wanted
                    if (w < 8 || t < 8 || list().none { it.type == "video" && it.selected }) tell { buffering(false); firstFrame() } else { unseen = true; wake.offer(Unit) }
                }
                22 -> changed(data.getPointer(0).getString(0), if (data.getInt(8) == STRING) data.getPointer(16).getPointer(0).getString(0, "UTF-8") else null)
            }
        }
    }

    private fun changed(name: String, v: String?) {
        if (v == null) seen.remove(name) else seen[name] = v
        when (name) {
            "pause" -> tell { playing(v != "yes") }
            "paused-for-cache" -> if (shown) tell { buffering(v == "yes") }
            "dwidth", "dheight" -> { val w = num("dwidth").toInt(); val t = num("dheight").toInt(); if (w > 0 && t > 0) tell { size(w, t) } }
            "track-list" -> tell { tracksChanged() }
        }
    }
    private fun num(k: String) = seen[k]?.toDoubleOrNull() ?: 0.0

    // ---- Pictures ----

    fun wants(width: Int, height: Int) { if (wanted != width to height) { wanted = width to height; wake.offer(Unit) } }

    private fun draw() {
        fun params(vararg p: Pair<Int, Pointer?>) = Memory(16L * (p.size + 1)).apply { clear(); p.forEachIndexed { i, (k, v) -> setInt(16L * i, k); setPointer(16L * i + 8, v) } }
        fun words(s: String) = Memory(s.length + 1L).apply { setString(0, s) }
        val sw = words("sw"); val to = PointerByReference()
        if (lib.mpv_render_context_create(to, h, params(1 to sw)) < 0) return Journal.w("mpv can't draw")
        val ctx = to.value; val update = Mpv.Update { wake.offer(Unit) }
        lib.mpv_render_context_set_update_callback(ctx, update, null)
        val size = Memory(8); val stride = Memory(8); val format = words("rgb0"); var last = 0 to 0
        while (!closing) {
            wake.poll(500, TimeUnit.MILLISECONDS)
            val (w, t) = wanted
            val fresh = lib.mpv_render_context_update(ctx) and 1L != 0L
            if (w < 8 || t < 8 || !shown || (!fresh && !unseen && last == wanted)) continue
            // Rows on 64-byte steps are what mpv draws fastest.
            val row = (w * 4 + 63) / 64 * 64
            // Every picture gets room of its own: the screen may still be showing the last one while this one is drawn.
            val room = Bitmap(); if (!room.allocPixels(ImageInfo(w, t, ColorType.RGB_888X, ColorAlphaType.OPAQUE), row)) { room.close(); continue }
            val at = Pointer(checkNotNull(room.peekPixels()).use { it.addr })
            size.setInt(0, w); size.setInt(4, t); stride.setLong(0, row.toLong())
            if (lib.mpv_render_context_render(ctx, params(17 to size, 18 to format, 19 to stride, 20 to at)) < 0) { room.close(); continue }
            last = w to t
            val image = room.use { Image.makeFromBitmap(it.setImmutable()) }
            val first = unseen; unseen = false; val about = url
            scope.launch {
                if (this@MpvEngine.url != about) return@launch image.close() // drawn just before another one was asked for
                val old = frame; frame = image; old?.close()
                if (first) events?.run { buffering(false); firstFrame() }
            }
        }
        lib.mpv_render_context_set_update_callback(ctx, update, null); lib.mpv_render_context_free(ctx)
    }

    // ---- What the app asks for ----

    override fun open(url: String, startAt: Long, live: Boolean) {
        this.url = url; this.live = live; entry = -1; code = 0; shown = false; unseen = false; seen.clear()
        set("pause", "no"); set("aid", "auto"); set("sid", if (captions) "auto" else "no")
        command("loadfile", url, "replace", "-1", if (startAt > 0) "start=${startAt / 1000.0}" else "start=none")
    }
    override fun stop() { url = ""; entry = -1; shown = false; command("stop"); frame?.close(); frame = null }
    /** Live TV carries on from now, not from where it was paused. */
    override fun play() { if (live) open(url, 0, true) else set("pause", "no") }
    override fun pause() = set("pause", "yes")
    override fun seekTo(ms: Long) = command("seek", "${ms / 1000.0}", "absolute")
    override fun volume(v: Float) = set("volume", "${(v * 100).roundToInt()}")
    override fun speed(v: Float) = set("speed", "$v")
    override val position: Long get() = (num("time-pos") * 1000).toLong()
    override val duration: Long get() = (num("duration") * 1000).toLong()
    override val buffered: Long get() = (num("demuxer-cache-duration") * 1000).toLong()

    /** Captions on by default, and how far up the picture they sit (in hundredths) while the controls cover its bottom. */
    fun captions(on: Boolean) { captions = on; if (url.isNotEmpty()) set("sid", if (on) "auto" else "no") }
    fun lift(percent: Int) = set("sub-pos", "${(100 - percent).coerceIn(30, 100)}")

    private class Entry(val type: String, val id: String, val language: String, val title: String, val channels: Int, val codec: String, val selected: Boolean)
    private fun list() = seen["track-list"]?.let { s ->
        runCatching { JSONArray(s) }.getOrNull()?.let { a -> List(a.length()) { a.getJSONObject(it) } }?.map { Entry(it.optString("type"), it.optString("id"), it.optString("lang"), it.optString("title"), it.optInt("demux-channel-count"), it.optString("codec"), it.optBoolean("selected")) }
    }.orEmpty()

    override fun tracks(text: Boolean): List<Track> = list().filter { it.type == if (text) "sub" else "audio" }.map { Track(it.id, name(it, text), it.selected) }
        .let { l -> l.mapIndexed { n, t -> if (l.count { it.label == t.label } > 1) t.copy(label = "${t.label} ${n + 1}") else t } }
    private fun name(t: Entry, text: Boolean): String {
        val language = t.language.takeIf { it.isNotEmpty() && it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
        val extra = if (text) "" else when (t.channels) { 6 -> "5.1"; 8 -> "7.1"; 2 -> "Stereo"; 1 -> "Mono"; else -> "" }
        return listOf(t.title.ifEmpty { language ?: if (text) "Captions" else "Sound" }, extra).filter { it.isNotEmpty() }.joinToString(", ")
    }
    override fun choose(text: Boolean, id: String?) = set(if (text) "sid" else "aid", id ?: "no")

    override fun stats(): List<Pair<String, String>> {
        val fps = (get("estimated-vf-fps") ?: get("container-fps"))?.toDoubleOrNull()?.takeIf { it > 0 }?.let { " at %.0f fps".format(it) }.orEmpty()
        val sound = list().firstOrNull { it.type == "audio" && it.selected }
        return listOf(
            "Picture" to if (num("dwidth") == 0.0) "None yet" else "${num("dwidth").toInt()} × ${num("dheight").toInt()}$fps",
            "Video format" to (list().firstOrNull { it.type == "video" && it.selected }?.codec?.let(::formatName) ?: "None yet"),
            "Sound format" to (sound?.let { "${formatName(it.codec)}, ${when (it.channels) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${it.channels} channels" }}" } ?: "None yet"),
            "Decoded by" to if (get("hwdec-current").let { it == null || it == "no" }) "Processor" else "Graphics card",
            "Ready ahead" to "%.1f s".format(buffered / 1000f),
            "Frames missed" to (seen["frame-drop-count"] ?: "0"),
        )
    }

    override fun release() { closing = true; wake.offer(Unit); thread(isDaemon = true) { Thread.sleep(700); lib.mpv_terminate_destroy(h) } }

    private companion object { const val STRING = 1; val httpError = Regex("HTTP error (\\d{3})") }
}

/** The names people know these formats by. */
private fun formatName(codec: String) = when (codec) {
    "h264" -> "H.264"; "hevc" -> "H.265"; "av1" -> "AV1"; "mpeg2video" -> "MPEG-2"; "aac" -> "AAC"; "ac3" -> "Dolby Digital"; "eac3" -> "Dolby Digital Plus"
    "mp2", "mp3" -> "MPEG audio"; "dts" -> "DTS"; "truehd" -> "Dolby TrueHD"; else -> codec.uppercase()
}
