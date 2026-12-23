package app.dial.tv.player

import app.dial.tv.device.Device
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dial.tv.core.Channel
import app.dial.tv.core.Picker
import app.dial.tv.core.Quality
import app.dial.tv.data.Episode
import app.dial.tv.data.Kind
import app.dial.tv.data.Library
import app.dial.tv.data.Programme
import app.dial.tv.data.Progress
import app.dial.tv.data.Title
import app.dial.tv.data.TitleSource
import app.dial.tv.data.Xtream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the screen needs from a video player; the real one is [ExoEngine], tests use a fake. */
interface Engine {
    interface Events {
        fun firstFrame()
        fun buffering(on: Boolean)
        fun size(width: Int, height: Int)
        fun ended()
        fun failed(why: Failure)
        fun tracksChanged()
        fun playing(on: Boolean)
    }
    var events: Events?
    fun open(url: String, startAt: Long, live: Boolean)
    fun stop()
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    fun volume(v: Float)
    fun speed(v: Float)
    val position: Long
    val duration: Long
    val buffered: Long
    fun tracks(text: Boolean): List<Track>
    fun choose(text: Boolean, id: String?)
    fun stats(): List<Pair<String, String>>
    fun release()
}

data class Track(val id: String, val label: String, val selected: Boolean)

/** [code] is the server's answer, or 0 when it never answered. [missing]: it answered, but had no video to send. */
data class Failure(val code: Int = 0, val offline: Boolean = false, val decoder: Boolean = false, val missing: Boolean = code == 404)

sealed interface Item {
    data class Live(val channel: Channel) : Item
    /** A programme that is still on is recorded only up to now, so it plays in parts: this one is [from] to [until]. */
    data class CatchUp(val channel: Channel, val programme: Programme, val from: Long, val until: Long) : Item { val before: Long get() = from - programme.start }
    data class Movie(val title: Title, val sources: List<TitleSource>) : Item
    data class Show(val title: Title, val episodes: List<Episode>, val index: Int) : Item { val episode: Episode get() = episodes[index] }
}

private const val MINUTE = 60_000L

enum class Status { IDLE, OPENING, PLAYING, WAITING, FAILED }
enum class Fit(val label: String) { FIT("Fit"), ZOOM("Zoom to fill"), STRETCH("Stretch") }

class Playback(private val library: Library, val engine: Engine, private val scope: CoroutineScope, private val online: () -> Boolean = { true }) : Engine.Events {
    var item: Item? by mutableStateOf(null); private set
    var status by mutableStateOf(Status.IDLE); private set
    var problem: String? by mutableStateOf(null); private set
    /** A short line worth showing, like "Switched to another stream"; the screen clears it. */
    var notice: String? by mutableStateOf(null)
    var paused by mutableStateOf(false); private set
    var width by mutableIntStateOf(0); private set
    var height by mutableIntStateOf(0); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var trackVersion by mutableIntStateOf(0); private set
    var fit by mutableStateOf(Fit.FIT)
    var speed by mutableStateOf(1f); private set
    /** When the sleep timer stops playback; 0 is off. */
    var sleepAt by mutableLongStateOf(0L); private set
    var currentStream by mutableIntStateOf(0); private set
    var fullScreen by mutableStateOf(false); private set

    private class Candidate(val stream: Int, val url: String, val quality: Quality)
    private var queue: List<Candidate> = emptyList()
    private var at = 0
    private var reopened = 0
    private var started = false
    private var resumeAt = 0L
    /** When another stream was last closed. Providers go on counting it for a few seconds, and refuse the next one meanwhile. */
    private var hungUp = 0L
    private var waits = 0
    private var opening: Job? = null
    private var watchdog: Job? = null
    private var ticker: Job? = null

    init { engine.events = this }

    val channel: Channel? get() = when (val i = item) { is Item.Live -> i.channel; is Item.CatchUp -> i.channel; else -> null }
    val isLive: Boolean get() = item is Item.Live
    val otherStreams: Int get() = queue.size

    // ---- Opening things ----

    /** Shows the channel at once but waits a moment before connecting, so holding Up doesn't open ten streams. */
    fun live(c: Channel, settle: Long = 0) {
        if (isLive && channel?.key == c.key && status != Status.FAILED && status != Status.IDLE) return
        saveNow()
        val x = library.api ?: return
        begin(Item.Live(c), settle, 0) { library.ranked(c).map { Candidate(it.streamId, x.liveUrl(it.streamId, library.prefs.hls), it.quality) } }
    }

    fun catchUp(c: Channel, p: Programme, from: Long = p.start) {
        saveNow()
        val x = library.api ?: return
        val until = recorded(p)
        if (until < p.stop && until - from < MINUTE) return caughtUp(c)
        val i = Item.CatchUp(c, p, from, until)
        begin(i, 0, 0) { parts(x, i) }
        position = i.before; duration = until - p.start
    }
    private fun parts(x: Xtream, i: Item.CatchUp) = library.replaySources(i.channel).map { Candidate(it.streamId, x.catchUpUrl(it.streamId, i.from, i.until, library.prefs.zone), it.quality) }
    /** How far the recording of a programme goes: its end, or the last full minute while it's still on. */
    private fun recorded(p: Programme) = minOf(p.stop, library.clock() / MINUTE * MINUTE)
    /** Where this part starts inside the programme; [position] and [duration] count from the programme's start. */
    private val before: Long get() = (item as? Item.CatchUp)?.before ?: 0
    private fun caughtUp(c: Channel) { live(c); notice = "You're all caught up. This is live." }

    fun movie(t: Title, sources: List<TitleSource>, startAt: Long = 0) {
        saveNow()
        val x = library.api ?: return
        begin(Item.Movie(t, sources), 0, startAt) { sources.map { Candidate(it.id, x.movieUrl(it.id, it.ext), it.quality) } }
    }

    fun episode(t: Title, episodes: List<Episode>, index: Int, startAt: Long = 0) {
        saveNow()
        val x = library.api ?: return
        val e = episodes[index]
        begin(Item.Show(t, episodes, index), 0, startAt) { listOf(Candidate(e.id, x.episodeUrl(e.id, e.ext), Quality())) }
    }

    private fun begin(i: Item, settle: Long, startAt: Long, find: () -> List<Candidate>) {
        opening?.cancel(); watchdog?.cancel(); ticker?.cancel()
        if (item != null && (started || status == Status.OPENING)) hungUp = library.clock()
        started = false; waits = 0
        item = i; problem = null; status = Status.OPENING; paused = false
        width = 0; height = 0; position = startAt; duration = 0; resumeAt = startAt
        if (speed != 1f) { speed = 1f; engine.speed(1f) }
        if (settle > 0) engine.stop()
        opening = scope.launch {
            if (settle > 0) delay(settle)
            queue = find(); at = 0; reopened = 0
            if (queue.isEmpty()) fail("This isn't available to play.") else connect()
        }
    }

    private fun connect() {
        val c = queue[at]
        started = false; currentStream = c.stream
        status = Status.OPENING
        hear()
        engine.open(c.url, resumeAt, isLive)
        watch(if (isLive) 12_000 else 25_000)
    }

    /** Nothing on screen after [limit] means this stream is dead, even if the server never says so. */
    private fun watch(limit: Long) {
        watchdog?.cancel()
        watchdog = scope.launch { delay(limit); failed(Failure()) }
    }

    fun tryAgain() { if (queue.isEmpty()) return; at = 0; reopened = 0; problem = null; opening?.cancel(); opening = scope.launch { connect() } }

    /** "Not working?": moves to the next stream, or opens the only one again, and says which. */
    fun notWorking() {
        if (queue.isEmpty()) return
        opening?.cancel(); watchdog?.cancel(); problem = null; reopened = 0
        if (!isLive) resumeAt = maxOf(resumeAt, position - before)
        val what = if (isLive) "stream" else "copy"
        if (queue.size == 1) notice = "There's only one $what of this, so it's being opened again."
        else {
            if (isLive) { library.streamFailed(queue[at].stream); channel?.let { if (library.pinnedSource(it) == queue[at].stream) library.pin(it, null) } }
            at = (at + 1) % queue.size
            notice = if (at == 0) "That was the last $what. Starting again with the first." else "Trying $what ${at + 1} of ${queue.size}. Press again if it's still not right."
        }
        opening = scope.launch { connect() }
    }

    /** The viewer picked a particular stream: use it now and from now on. Null goes back to automatic. */
    fun useStream(stream: Int?) {
        val c = channel ?: return
        library.pin(c, stream)
        item = null
        live(c)
    }

    // ---- What the player reports ----

    override fun firstFrame() {
        started = true; waits = 0; watchdog?.cancel(); status = Status.PLAYING; problem = null
        if (height > 0) learned()
        if (item is Item.CatchUp) library.replayed(currentStream, true)
        ticker?.cancel()
        ticker = scope.launch {
            var n = 0
            while (isActive) {
                position = before + engine.position; duration = (item as? Item.CatchUp)?.programme?.let { recorded(it) - it.start } ?: engine.duration
                if (++n % 20 == 0) saveNow()
                if (n == 40) reopened = 0 // ten good seconds: forgive earlier hiccups
                if (n == 40 && fullScreen && isLive) channel?.let(library::watched)
                if (sleepAt in 1..library.clock()) { sleepAt = 0; stop(); notice = "Sleep timer ended. Good night."; break }
                delay(250)
            }
        }
    }

    private fun learned() { if (isLive && currentStream != 0) library.streamPlayed(currentStream, height) }

    override fun size(width: Int, height: Int) {
        if (height <= 0) return
        this.width = width; this.height = height
        if (started) learned()
    }

    override fun buffering(on: Boolean) {
        if (!started) return
        status = if (on) Status.WAITING else Status.PLAYING
        if (on) watch(if (isLive) 10_000 else 30_000) else watchdog?.cancel()
    }

    override fun playing(on: Boolean) { paused = started && !on && status == Status.PLAYING }

    override fun ended() {
        val i = item
        if (i is Item.Live) return hiccup()
        if (i is Item.CatchUp && i.until < i.programme.stop) return catchUp(i.channel, i.programme, i.until)
        position = engine.duration; saveNow(finished = true)
        if (i is Item.Show && i.index + 1 < i.episodes.size && library.prefs.autoNext) next() else { ticker?.cancel(); status = Status.IDLE; item = null; engine.stop() }
    }

    override fun failed(why: Failure) {
        watchdog?.cancel()
        if (item == null || queue.isEmpty()) return
        if (why.offline || !online()) return fail("The ${Device.kind} isn't connected to the internet.")
        if (!isLive) resumeAt = maxOf(resumeAt, position - before)
        // It was playing a moment ago: reconnect to the same stream before giving up on it.
        if (started && !why.decoder) return hiccup()
        val refused = why.code == 401 || why.code == 403 || why.code == 429 || why.code in 456..458
        // Turned away just after closing another stream: the provider may still be counting that one. Ask again before blaming this one.
        if (waits < 5 && (refused || why.code == 503 || why.code == 509) && library.clock() - hungUp < 12_000) {
            waits++; opening?.cancel(); opening = scope.launch { delay(500L + 400L * waits); connect() }
            return
        }
        if (isLive && !refused) library.streamFailed(queue[at].stream)
        (item as? Item.CatchUp)?.let { i ->
            // The first part played, so the recording has simply not got any further yet.
            if (why.missing && i.before > 0 && i.until < i.programme.stop && at + 1 >= queue.size) return caughtUp(i.channel)
            if (why.missing && i.before == 0L) library.replayed(queue[at].stream, false)
        }
        if (at + 1 < queue.size) {
            at++; reopened = 0
            notice = if (isLive) "That stream wasn't working, so this is the next best one." else "That copy wasn't working. Trying another."
            connect()
        } else fail(when {
            refused && library.prefs.connections in 1..2 -> "Your provider refused this stream. Your plan allows ${if (library.prefs.connections == 1) "one stream" else "${library.prefs.connections} streams"} at a time, so check nothing else is playing."
            why.decoder -> "This ${Device.kind} can't play the format of this stream."
            isLive && queue.size > 1 -> "None of this channel's ${queue.size} streams are working right now."
            isLive -> "This channel isn't working right now."
            item is Item.CatchUp && why.missing -> "Your provider has no recording of this programme."
            item is Item.CatchUp -> "This programme can't be replayed right now."
            else -> "This couldn't be played. Your provider's copy may be missing."
        })
    }

    private fun hiccup() {
        if (reopened >= 2) { started = false; reopened = 0; return failed(Failure()) }
        reopened++; hungUp = library.clock()
        status = Status.WAITING
        // Servers can't jump inside a recording: ask for one that starts at the minute it broke off.
        (item as? Item.CatchUp)?.let { i ->
            val from = i.programme.start + position / MINUTE * MINUTE; val x = library.api
            if (x != null && from > i.from && from < i.until) { val n = i.copy(from = from); item = n; queue = parts(x, n); at = at.coerceIn(0, (queue.size - 1).coerceAtLeast(0)); resumeAt = 0 }
        }
        opening?.cancel()
        opening = scope.launch { delay(400L * reopened); connect() }
    }

    private fun fail(say: String) { notice = null; ticker?.cancel(); watchdog?.cancel(); engine.stop(); problem = say; status = Status.FAILED }
    override fun tracksChanged() { trackVersion++ }

    // ---- Controls ----

    fun full(on: Boolean) {
        fullScreen = on
        hear()
        if (!on) fit = Fit.FIT
    }

    fun togglePause() { if (paused) { engine.play(); paused = false } else { engine.pause(); paused = true; saveNow() } }
    fun seek(to: Long) {
        if (isLive) return
        val t = to.coerceIn(0, (duration - 1000).coerceAtLeast(0)); val here = t - before
        (item as? Item.CatchUp)?.let { i ->
            if (!started || here !in engine.position..engine.position + engine.buffered) {
                // A recording is asked for by the minute: land on the next one going on, the one before going back.
                val minute = (if (t > position) t + MINUTE - 1 else t) / MINUTE * MINUTE
                return catchUp(i.channel, i.programme, (i.programme.start + minute).coerceAtMost(i.programme.stop - MINUTE).coerceAtLeast(i.programme.start))
            }
        }
        position = t; resumeAt = here; engine.seekTo(here)
    }
    /** How loud Dial itself is, where the device has no volume of its own to use. */
    var volume by mutableStateOf(library.prefs.volume / 100f); private set
    var muted by mutableStateOf(false); private set
    fun loud(v: Float) { volume = v.coerceIn(0f, 1f); muted = false; library.prefs.volume = Math.round(volume * 100); hear() }
    fun mute() { if (volume == 0f) loud(.5f) else { muted = !muted; hear() } }
    private fun hear() = engine.volume(if (!muted && (fullScreen || library.prefs.previewSound)) volume else 0f)

    fun playAt(v: Float) { speed = v; engine.speed(v) }
    fun sleepIn(minutes: Int) { sleepAt = if (minutes == 0) 0 else library.clock() + minutes * 60_000L }

    fun next() { (item as? Item.Show)?.let { if (it.index + 1 < it.episodes.size) episode(it.title, it.episodes, it.index + 1) } }
    fun previous() { (item as? Item.Show)?.let { if (it.index > 0) episode(it.title, it.episodes, it.index - 1) } }

    fun stop() {
        saveNow()
        if (item != null && (started || status == Status.OPENING)) hungUp = library.clock()
        opening?.cancel(); watchdog?.cancel(); ticker?.cancel()
        engine.stop(); item = null; queue = emptyList(); status = Status.IDLE; problem = null; paused = false; currentStream = 0
    }

    /** Where we are in a movie or episode, so it can be picked up later. The first half minute doesn't count. */
    private fun saveNow(finished: Boolean = false) {
        if (!started && !finished) return
        val d = engine.duration
        val pos = if (finished) d else engine.position
        if (d <= 0 || pos < 30_000) return
        val t = library.clock()
        val p = when (val i = item) {
            is Item.Movie -> i.sources.firstOrNull { it.id == currentStream }?.let { Progress(i.title.key, Kind.MOVIE, it.id, it.ext, i.title.name, i.title.poster, 0, 0, "", pos, d, t) }
            is Item.Show -> i.episode.let { Progress(i.title.key, Kind.SHOW, it.id, it.ext, i.title.name, i.title.poster, it.season, it.number, it.title, pos, d, t) }
            else -> null
        } ?: return
        scope.launch { library.saveProgress(p) }
    }

    companion object {
        /** Movie copies: the viewer's language first (already sorted), then the best picture their setting allows. */
        fun rankCopies(sources: List<TitleSource>, places: List<String>, maxHeight: Int): List<TitleSource> = sources.sortedWith(
            compareBy<TitleSource> { places.indexOf(it.place).let { i -> if (i < 0) 99 else i } }
                .thenBy { app.dial.tv.core.Names.filmedInCinema(it.rawName) }
                .thenByDescending { Picker.score(app.dial.tv.core.Source(it.id, it.rawName, it.quality), maxHeight, 0) })
    }
}
