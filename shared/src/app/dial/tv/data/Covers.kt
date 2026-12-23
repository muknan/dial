package app.dial.tv.data

import app.dial.tv.device.Journal
import app.dial.tv.core.Channel
import app.dial.tv.core.Names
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

    private fun id(p: Programme) = "${p.title}|${long(p)}|${p.picture}"
    private fun long(p: Programme) = isFilm(p)
    fun had(p: Programme): Cover? = known[id(p)]
    fun forget() = known.clear()

    /** Only what this TV already knows; quick enough for hundreds of channels. Call it off the main thread. */
    fun quick(p: Programme): Cover {
        known[id(p)]?.let { return it }
        val title = own(p)
        val c = Cover(p.picture.ifEmpty { title?.poster.orEmpty() }, title)
        if (known.size > 4000) known.clear()
        known[id(p)] = c
        return c
    }

    suspend fun find(c: Channel, p: Programme): Cover = withContext(Dispatchers.IO) {
        val here = quick(p)
        if (!here.empty || web.isEmpty() || !webOn() || long(p) || c.isEvent || c.topic in setOf(Topic.SPORTS, Topic.NEWS, Topic.ADULT, Topic.LOOPS) || unnamed.containsMatchIn(p.title)) return@withContext here
        val name = read(p.title).first; val key = Names.fold(name)
        if (key.length < 4) return@withContext here
        val saved = db.cover(key)
        val url = if (saved != null && clock() - saved.second < (if (saved.first.isEmpty()) 14 else 90) * 86_400_000L) saved.first else oneAtATime.withLock {
            // The database asks for no more than two questions a second.
            try { ask(name, key).also { db.saveCover(key, it, clock()); delay(550) } } catch (e: CancellationException) { throw e } catch (e: Exception) { Journal.d("No picture: ${e.message}"); delay(550); return@withLock "" }
        }
        Cover(url).also { known[id(p)] = it }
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

    private fun own(p: Programme): Title? {
        if (!named(p.title)) return null
        if (unnamed.containsMatchIn(p.title)) return null
        val (name, written) = read(p.title)
        val year = if (written > 0) written else inAbout.find(p.about)?.groupValues?.get(1)?.toInt() ?: 0
        val all = db.titlesNamed(Names.fold(name)).ifEmpty { return null }
        val want = if (long(p)) Kind.MOVIE else Kind.SHOW
        if (year > 0) return all.firstOrNull { it.year == year && it.kind == want } ?: all.firstOrNull { it.year == year } ?: all.filter { it.kind == want && abs(it.year - year) <= 1 }.singleOrNull()
        return all.filter { it.kind == want }.singleOrNull()
    }

    companion object {
        private val lead = Regex("^\\s*(?:live|new|movie|late movie|film|cinema|premiere)\\s*[:|-]\\s*", RegexOption.IGNORE_CASE)
        private val tail = Regex("\\s*(?:\\((?:new|live|repeat|r|hd)\\)|\\s(?:NEW|LIVE))\\s*$")
        private val year = Regex("\\s*[(\\[]((?:19|20)\\d{2})[)\\]]\\s*$")
        private val inAbout = Regex("\\(((?:19|20)\\d{2})\\)")
        /** Titles that name no particular programme, and church programmes that share a name with a well-known show. */
        private val unnamed = Regex("paid prog|infomercial|to be announced|\\btba\\b|no (information|programme|program|data)|programming|sign ?off|off ?air|\\bnews(cast)?\\b|weather|^(movie|film|sports?|various)$|^(tomorrow'?s world|turning point.*|in touch.*|it is written|amazing facts.*|hour of power|key of david|day of discovery|daily mass|sunday mass)$|teleshopping|\\bvs?\\.? | at .+ at ", RegexOption.IGNORE_CASE)

        /** "Movie: Dune (2021)" → "Dune", 2021. */
        fun read(title: String): Pair<String, Int> {
            var s = Names.plain(title).replace(lead, "").replace(tail, "")
            val y = year.find(s)?.also { s = s.substring(0, it.range.first) }?.groupValues?.get(1)?.toInt() ?: 0
            return s.trim() to y
        }
        private val saysFilm = Regex("^\\s*(?:late )?(?:movie|film|cinema)\\s*[:|-]", RegexOption.IGNORE_CASE)
        /** Over an hour and ten, or the guide says so. */
        fun isFilm(p: Programme) = p.stop - p.start >= 70 * 60_000L || saysFilm.containsMatchIn(p.title)
        fun named(title: String) = !unnamed.containsMatchIn(title)
    }
}
