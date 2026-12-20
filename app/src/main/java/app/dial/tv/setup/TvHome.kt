package app.dial.tv.setup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.tv.TvContract
import android.media.tv.TvContract.PreviewPrograms
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import android.util.Log
import app.dial.tv.MainActivity
import app.dial.tv.R
import app.dial.tv.core.Channel
import app.dial.tv.data.Kind
import app.dial.tv.data.Progress

/**
 * Dial's places on the TV's own home screen: a row of the viewer's channels, and half-watched movies and shows in the TV's "continue" row.
 * The list is brought in line with what's wanted each time, so nothing is ever there twice.
 */
object TvHome {
    private const val ROW = "favourites"

    fun channelLink(key: String): Uri = Uri.Builder().scheme("dial").authority("channel").appendPath(key).build()
    fun resumeLink(p: Progress): Uri = Uri.Builder().scheme("dial").authority("resume").appendPath(p.kind.name).appendPath(p.titleKey).build()
    private fun open(c: Context, link: Uri) = Intent(Intent.ACTION_VIEW, link, c, MainActivity::class.java).toUri(Intent.URI_INTENT_SCHEME)

    /** The home screen fetches pictures itself and may refuse plain http. */
    private fun picture(c: Context, url: String) = if (url.startsWith("https://")) url else "android.resource://${c.packageName}/${R.drawable.banner}"

    fun update(c: Context, on: Boolean, channels: List<Channel>, nowOn: (Channel) -> String, halfway: List<Progress>) = try {
        channelRow(c, if (on) channels.take(12) else emptyList(), nowOn)
        watchNext(c, if (on) halfway.filter { !it.done }.take(6) else emptyList())
    } catch (e: Exception) { Log.w("Dial", "The TV's home screen couldn't be updated: $e"); Unit }

    private fun channelRow(c: Context, channels: List<Channel>, nowOn: (Channel) -> String) {
        val r = c.contentResolver
        var id = r.query(TvContract.Channels.CONTENT_URI, arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_ID), null, null, null)?.use { q ->
            var found = 0L; while (q.moveToNext()) if (q.getString(1) == ROW) found = q.getLong(0); found
        } ?: return
        if (channels.isEmpty()) { if (id != 0L) r.delete(TvContract.buildChannelUri(id), null, null); return }
        if (id == 0L) {
            val v = ContentValues().apply {
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, "Your channels")
                put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_ID, ROW)
                put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI, Intent(c, MainActivity::class.java).toUri(Intent.URI_INTENT_SCHEME))
            }
            id = ContentUris.parseId(r.insert(TvContract.Channels.CONTENT_URI, v) ?: return)
            val px = (80 * c.resources.displayMetrics.density).toInt()
            val icon = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b -> c.getDrawable(R.mipmap.ic_launcher)?.apply { setBounds(0, 0, px, px); draw(Canvas(b)) } }
            r.openOutputStream(TvContract.buildChannelLogoUri(id))?.use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            TvContract.requestChannelBrowsable(c, id)
        }
        sync(c, TvContract.buildPreviewProgramsUriForChannel(id), PreviewPrograms.CONTENT_URI, channels.withIndex().associate { (i, x) ->
            x.key to ContentValues().apply {
                put(PreviewPrograms.COLUMN_CHANNEL_ID, id)
                put(PreviewPrograms.COLUMN_TYPE, PreviewPrograms.TYPE_CHANNEL)
                put(PreviewPrograms.COLUMN_TITLE, x.name)
                put(PreviewPrograms.COLUMN_SHORT_DESCRIPTION, nowOn(x))
                put(PreviewPrograms.COLUMN_POSTER_ART_URI, picture(c, x.logo))
                put(PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, PreviewPrograms.ASPECT_RATIO_16_9)
                put(PreviewPrograms.COLUMN_INTENT_URI, open(c, channelLink(x.key)))
                put(PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, x.key)
                put(PreviewPrograms.COLUMN_LIVE, 1)
                put(PreviewPrograms.COLUMN_WEIGHT, 100 - i)
            }
        })
    }

    private fun watchNext(c: Context, halfway: List<Progress>) = sync(c, WatchNextPrograms.CONTENT_URI, WatchNextPrograms.CONTENT_URI, halfway.associate { p ->
        val key = "${p.kind}:${p.titleKey}"
        key to ContentValues().apply {
            put(WatchNextPrograms.COLUMN_TYPE, if (p.kind == Kind.MOVIE) WatchNextPrograms.TYPE_MOVIE else WatchNextPrograms.TYPE_TV_EPISODE)
            put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            put(WatchNextPrograms.COLUMN_TITLE, p.name)
            if (p.kind == Kind.SHOW) { put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, "${p.season}"); put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, "${p.episode}") }
            put(WatchNextPrograms.COLUMN_POSTER_ART_URI, picture(c, p.poster))
            put(WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, WatchNextPrograms.ASPECT_RATIO_2_3)
            put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, p.at)
            put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, p.position.toInt())
            put(WatchNextPrograms.COLUMN_DURATION_MILLIS, p.duration.toInt())
            put(WatchNextPrograms.COLUMN_INTENT_URI, open(c, resumeLink(p)))
            put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, key)
        }
    })

    /** Updates what's there, adds what's missing, removes what's no longer wanted. Something the viewer took off the home screen stays off. */
    private fun sync(c: Context, list: Uri, all: Uri, want: Map<String, ContentValues>) {
        val r = c.contentResolver; val there = HashMap<String, Long>()
        r.query(list, arrayOf(PreviewPrograms._ID, PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID), null, null, null)?.use { q -> while (q.moveToNext()) there[q.getString(1).orEmpty()] = q.getLong(0) }
        for ((key, id) in there) if (key !in want) r.delete(ContentUris.withAppendedId(all, id), null, null)
        for ((key, v) in want) there[key]?.let { r.update(ContentUris.withAppendedId(all, it), v, null, null) } ?: r.insert(all, v)
    }
}
