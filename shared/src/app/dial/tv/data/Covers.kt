package app.dial.tv.data

import app.dial.tv.device.Journal
import app.dial.tv.core.Channel
import app.dial.tv.core.Names
import app.dial.tv.core.OnTv
import app.dial.tv.core.Topic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** What's known about a programme: its picture and, when the viewer's own library has it, the movie or show itself. */
data class Cover(val poster: String = "", val title: Title? = null) { val empty get() = poster.isEmpty() }

/** A channel and what's on it, with the picture found for it. */
data class NowItem(val channel: Channel, val programme: Programme?, val cover: Cover = NONE) { companion object { val NONE = Cover() } }

/**
 * Finds the right picture for what's on: the guide's own, then the same movie or show in the viewer's library, then a public TV database.
 * A wrong picture is worse than none, so anything that could be two different titles is left without one.
 */
class Covers(private val db: Db, private val http: OkHttpClient, private val web: String, private val webOn: () -> Boolean, private val clock: () -> Long) {
    private val known = ConcurrentHashMap<String, Cover>()
    private val oneAtATime = Mutex()

    private fun id(c: Channel, p: Programme) = "${p.title}|${film(c, p)}|${c.topic == Topic.SPORTS}|${p.picture}"
    /** Sports channels fill whole evenings with talk that shares a name with some film, so there only the guide's word counts. */
    private fun film(c: Channel, p: Programme) = if (c.topic == Topic.SPORTS) OnTv.saysFilm(p.title) else isFilm(p)
    fun had(c: Channel, p: Programme): Cover? = known[id(c, p)]
    fun forget() = known.clear()

    /** Only what this TV already knows; quick enough for hundreds of channels. Call it off the main thread. */
    fun quick(c: Channel, p: Programme): Cover {
        val id = id(c, p)
        known[id]?.let { return it }
        val title = own(p, film(c, p))
        if (known.size > 4000) known.clear()
        return Cover(p.picture.ifEmpty { title?.poster.orEmpty() }, title).also { known[id] = it }
    }

    suspend fun find(c: Channel, p: Programme): Cover = withContext(Dispatchers.IO) {
        val here = quick(c, p)
        if (!here.empty || web.isEmpty() || !webOn() || film(c, p) || c.isEvent || c.topic in setOf(Topic.SPORTS, Topic.NEWS, Topic.ADULT, Topic.LOOPS) || !named(p.title)) return@withContext here
        val name = OnTv.read(p.title).first; val key = Names.fold(name)
        if (key.length < 4) return@withContext here
        val saved = db.cover(key)
        val url = if (saved != null && clock() - saved.second < (if (saved.first.isEmpty()) 14 else 90) * 86_400_000L) saved.first else oneAtATime.withLock {
            // The database asks for no more than two questions a second.
            try { ask(name, key).also { db.saveCover(key, it, clock()); delay(550) } } catch (e: CancellationException) { throw e } catch (e: Exception) { Journal.d("No picture: ${e.message}"); delay(550); return@withLock "" }
        }
        Cover(url).also { known[id(c, p)] = it }
    }

    private fun ask(name: String, key: String): String {
        val url = web.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("search/shows")?.addQueryParameter("q", name)?.build() ?: return ""
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("answer ${r.code}")
            val a = JSONArray(r.body.string())
            val same = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("show") }.filter { Names.fold(it.optString("name")) == key }
            // The same name in two countries ("The Office", "Ghosts"): the North American one is what these channels carry.
            fun country(o: org.json.JSONObject) = (o.optJSONObject("network") ?: o.optJSONObject("webChannel"))?.optJSONObject("country")?.optString("code").orEmpty()
            val best = same.minByOrNull { o -> listOf("CA", "US", "GB", "").indexOf(country(o)).let { if (it < 0) 9 else it } } ?: return ""
            return best.optJSONObject("image")?.let { it.optString("original").ifEmpty { it.optString("medium") } }.orEmpty()
        }
    }

    private fun own(p: Programme, film: Boolean): Title? {
        if (!named(p.title)) return null
        val (name, written) = OnTv.read(p.title)
        val year = if (written > 0) written else OnTv.yearIn(p.about)
        val all = db.titlesNamed(Names.fold(name)).ifEmpty { return null }
        val want = if (film) Kind.MOVIE else Kind.SHOW
        if (year > 0) return all.firstOrNull { it.year == year && it.kind == want } ?: all.firstOrNull { it.year == year } ?: all.filter { it.kind == want && abs(it.year - year) <= 1 }.singleOrNull()
        return all.filter { it.kind == want }.singleOrNull()
    }

    companion object {
        /** Over an hour and ten, or the guide says so. */
        fun isFilm(p: Programme) = p.stop - p.start >= 70 * 60_000L || OnTv.saysFilm(p.title)
        fun named(title: String) = OnTv.named(title)
    }
}
