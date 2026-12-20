package app.dial.tv.player

import android.content.Context
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.SubtitleView
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class ExoEngine(context: Context, http: OkHttpClient) : Engine, Player.Listener {
    override var events: Engine.Events? = null
    private var subtitles: SubtitleView? = null

    private val player: ExoPlayer = run {
        val client = http.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
        val source = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        val extractors = DefaultExtractorsFactory()
            // Broadcast streams often start without a full key frame; waiting for one makes channel changes slow or black.
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
            .setConstantBitrateSeekingEnabled(true)
        // The TV's own decoders first; the bundled one only for sound the TV can't decode (some AC-3, DTS, MP2).
        val renderers = DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true)
        // Start quickly, then build a deep buffer behind the picture.
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 60_000, 800, 2_500).build()
        ExoPlayer.Builder(context, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(source, extractors)).setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setWakeMode(C.WAKE_MODE_NETWORK).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(30_000).build()
            // This TV's panel judders when an app asks it for anything below 60 Hz.
            .apply { videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF; addListener(this@ExoEngine) }
    }
    private val session = MediaSession.Builder(context, player).build()

    fun attach(view: SurfaceView, captions: SubtitleView) { player.setVideoSurfaceView(view); subtitles = captions }
    fun preferences(audio: String, captions: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(audio).setPreferredTextLanguage(audio)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captions).build()
    }

    override fun open(url: String, startAt: Long, live: Boolean) {
        subtitles?.setCues(emptyList())
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
        player.setMediaItem(MediaItem.fromUri(url), if (startAt > 0) startAt else C.TIME_UNSET)
        player.prepare()
        player.play()
    }
    override fun stop() { player.stop(); player.clearMediaItems() }
    override fun play() { if (player.isCurrentMediaItemLive) player.seekToDefaultPosition(); player.play() }
    override fun pause() = player.pause()
    override fun seekTo(ms: Long) = player.seekTo(ms)
    override fun volume(v: Float) { player.volume = v }
    override fun speed(v: Float) = player.setPlaybackSpeed(v)
    override val position: Long get() = player.currentPosition
    override val duration: Long get() = player.duration.let { if (it == C.TIME_UNSET) 0 else it }
    override val buffered: Long get() = player.totalBufferedDuration

    override fun onRenderedFirstFrame() { events?.firstFrame() }
    override fun onVideoSizeChanged(s: VideoSize) { events?.size((s.width * s.pixelWidthHeightRatio).toInt(), s.height) }
    override fun onIsPlayingChanged(on: Boolean) { events?.playing(player.playWhenReady) }
    override fun onTracksChanged(tracks: Tracks) {
        events?.tracksChanged()
        // Radio and music channels never draw a frame; sound alone counts as working.
        if (tracks.groups.isNotEmpty() && tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO } && player.playbackState == Player.STATE_READY) events?.firstFrame()
    }
    override fun onCues(c: CueGroup) { subtitles?.setCues(c.cues) }
    override fun onPlaybackStateChanged(state: Int) {
        when (state) {
            Player.STATE_BUFFERING -> events?.buffering(true)
            Player.STATE_READY -> { events?.buffering(false); onTracksChanged(player.currentTracks) }
            Player.STATE_ENDED -> events?.ended()
        }
    }
    override fun onPlayerError(e: PlaybackException) {
        // Fell too far behind a live stream: jump back to live rather than calling it broken.
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { player.seekToDefaultPosition(); player.prepare(); return }
        val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        val code = http?.responseCode ?: 0
        events?.failed(Failure(code, decoder = e.errorCode in 4001..4999, missing = code == 404 || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
    }

    private val selectable get() = player.currentTracks.groups.withIndex()
    override fun tracks(text: Boolean): List<Track> {
        val type = if (text) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO
        return selectable.filter { it.value.type == type }.flatMap { (g, group) ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { i -> Track("$g:$i", name(group.getTrackFormat(i), text), group.isTrackSelected(i)) }
        }.let { l -> l.mapIndexed { n, t -> if (l.count { it.label == t.label } > 1) t.copy(label = "${t.label} ${n + 1}") else t } }
    }
    private fun name(f: Format, text: Boolean): String {
        val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
        val base = f.label ?: language ?: if (text) "Captions" else "Sound"
        val extra = if (text) "" else when (f.channelCount) { 6 -> "5.1"; 8 -> "7.1"; 2 -> "Stereo"; 1 -> "Mono"; else -> "" }
        return if (extra.isEmpty()) base else "$base, $extra"
    }
    override fun choose(text: Boolean, id: String?) {
        val type = if (text) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO
        val b = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, id == null)
        if (id != null) {
            val (g, t) = id.split(':').map { it.toInt() }
            player.currentTracks.groups.getOrNull(g)?.let { b.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, t)) }
        }
        player.trackSelectionParameters = b.build()
    }

    override fun stats(): List<Pair<String, String>> {
        val v = player.videoFormat; val a = player.audioFormat
        val rate = v?.frameRate?.takeIf { it > 0 }?.let { " at %.0f fps".format(it) }.orEmpty()
        return listOf(
            "Picture" to if (v == null) "None yet" else "${v.width} × ${v.height}$rate",
            "Video format" to (v?.sampleMimeType?.let(::formatName) ?: "None yet"),
            "Sound format" to (a?.let { "${formatName(it.sampleMimeType.orEmpty())}, ${when (it.channelCount) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${it.channelCount} channels" }}" } ?: "None yet"),
            "Ready ahead" to "%.1f s".format(buffered / 1000f),
            "Frames missed" to "${player.videoDecoderCounters?.droppedBufferCount ?: 0}",
        )
    }

    override fun release() { session.release(); player.release() }
}

/** The names people know these formats by. */
private fun formatName(mime: String) = when (val m = mime.substringAfter('/').lowercase()) {
    "avc" -> "H.264"; "hevc" -> "H.265"; "av01" -> "AV1"; "mpeg2", "mpeg2video" -> "MPEG-2"
    "mp4a-latm" -> "AAC"; "ac3" -> "Dolby Digital"; "eac3", "eac3-joc" -> "Dolby Digital Plus"; "mpeg", "mpeg-l2" -> "MPEG audio"
    "vnd.dts" -> "DTS"; "vnd.dts.hd" -> "DTS-HD"; "true-hd" -> "Dolby TrueHD"
    else -> m.uppercase()
}
