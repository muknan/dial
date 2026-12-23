package app.dial.tv.data

import app.dial.tv.device.Device
import java.util.Base64
import com.google.gson.stream.JsonReader
import com.google.gson.Strictness
import com.google.gson.stream.JsonToken
import app.dial.tv.core.RawChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

data class Login(val server: String, val user: String, val pass: String) {
    override fun toString() = "Login(hidden)" // never let a log line carry the password

    companion object {
        /** Accepts "host:port", a full address, or a whole get.php / player_api.php link with the sign-in inside. */
        fun parse(server: String, user: String, pass: String): Login? {
            val typed = server.trim().ifEmpty { return null }
            val url = (if ("://" in typed) typed else "http://$typed").toHttpUrlOrNull() ?: return null
            val u = url.queryParameter("username") ?: user.trim()
            val p = url.queryParameter("password") ?: pass.trim()
            val path = url.encodedPath.substringBeforeLast('/').trimEnd('/')
            val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
            return Login("${url.scheme}://${url.host}$port$path", u, p)
        }
    }
}

data class Account(val status: String, val expires: Long, val maxConnections: Int, val activeConnections: Int, val zone: String, val formats: List<String>)

enum class Kind(val categories: String, val list: String) {
    LIVE("get_live_categories", "get_live_streams"),
    MOVIE("get_vod_categories", "get_vod_streams"),
    SHOW("get_series_categories", "get_series"),
}

data class RawTitle(
    val id: Int, val name: String, val categories: List<String>, val poster: String, val rating: Float, val added: Long,
    val ext: String, val year: Int, val plot: String, val genre: String, val backdrop: String, val cast: String,
)

data class MovieInfo(val plot: String, val cast: String, val director: String, val genre: String, val backdrop: String, val minutes: Int, val rating: Float, val year: Int, val trailer: String)
data class Episode(val id: Int, val season: Int, val number: Int, val title: String, val ext: String, val plot: String, val image: String, val minutes: Int)
data class ShowInfo(val plot: String, val cast: String, val genre: String, val backdrop: String, val rating: Float, val year: Int, val trailer: String, val episodes: List<Episode>)
data class Programme(val epgId: String, val start: Long, val stop: Long, val title: String, val about: String = "", val episode: String = "", val picture: String = "")

/** Every way a provider can let us down, in words for the person on the couch. */
class ProviderError(val say: String, val signIn: Boolean = false, cause: Throwable? = null) : IOException(say, cause)

class Xtream(private val http: OkHttpClient, val login: Login) {
    private fun api(vararg q: Pair<String, String>, page: String = "player_api.php"): HttpUrl {
        val b = "${login.server}/$page".toHttpUrlOrNull()?.newBuilder() ?: throw ProviderError("That server address doesn't look right.", signIn = true)
        b.addQueryParameter("username", login.user).addQueryParameter("password", login.pass)
        q.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private suspend fun <T> open(url: HttpUrl, use: suspend (InputStream) -> T): T = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.code == 401 || r.code == 403) throw ProviderError("Your provider refused the sign-in. Check the username and password.", signIn = true)
                if (r.code == 404) throw ProviderError("No Xtream service was found at that address.", signIn = true)
                if (!r.isSuccessful) throw ProviderError("Your provider's server had a problem (error ${r.code}). Try again in a few minutes.")
                use(r.body.byteStream())
            }
        } catch (e: ProviderError) { throw e
        } catch (e: UnknownHostException) { throw ProviderError("Couldn't find that server. Check the address and the ${Device.kind}'s internet connection.", cause = e)
        } catch (e: SocketTimeoutException) { throw ProviderError("Your provider's server took too long to answer. Try again in a few minutes.", cause = e)
        } catch (e: JSONException) { throw ProviderError("That server answered, but not like an Xtream service. Check the address.", cause = e)
        } catch (e: IllegalStateException) { throw ProviderError("Your provider sent something unreadable. Try again in a few minutes.", cause = e)
        } catch (e: IOException) { throw ProviderError("Couldn't reach your provider. Check the ${Device.kind}'s internet connection.", cause = e) }
    }

    private suspend fun text(url: HttpUrl) = open(url) { it.reader().readText() }

    suspend fun account(): Account {
        val body = text(api())
        if (body.isBlank()) throw ProviderError("Your provider refused the sign-in. Check the username and password.", signIn = true)
        val o = try { JSONObject(body) } catch (e: JSONException) { throw ProviderError("That server answered, but not like an Xtream service. Check the address.", signIn = true, cause = e) }
        val u = o.optJSONObject("user_info") ?: throw ProviderError("That server answered, but not like an Xtream service. Check the address.", signIn = true)
        if (u.opt("auth")?.toString() == "0") throw ProviderError("That username or password isn't right.", signIn = true)
        val status = u.optString("status", "Active")
        val exp = u.opt("exp_date")?.toString()?.toLongOrNull()?.times(1000) ?: 0
        if (status.equals("Expired", true) || exp in 1 until System.currentTimeMillis()) throw ProviderError("Your subscription has expired. Renew it with your provider, then try again.", signIn = true)
        if (status.equals("Banned", true) || status.equals("Disabled", true)) throw ProviderError("Your provider has switched this account off. Contact them to sort it out.", signIn = true)
        val formats = u.optJSONArray("allowed_output_formats")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        return Account(status, exp, u.opt("max_connections")?.toString()?.toIntOrNull() ?: 0, u.opt("active_cons")?.toString()?.toIntOrNull() ?: 0,
            o.optJSONObject("server_info")?.let { serverZone(it.optString("timezone"), it.optString("time_now"), it.opt("timestamp_now")?.toString()?.toLongOrNull() ?: 0) }.orEmpty(), formats)
    }

    suspend fun categories(kind: Kind): List<Pair<String, String>> = open(api("action" to kind.categories)) { s ->
        val out = ArrayList<Pair<String, String>>()
        rows(s.reader(), setOf("category_id", "category_name")) { f -> out += f.str("category_id") to f.str("category_name") }
        out
    }

    /** Streams the list row by row: some providers send 50 MB here, too much to hold as text on a TV. */
    suspend fun channels(each: (RawChannel) -> Unit) = open(api("action" to Kind.LIVE.list)) { s ->
        rows(s.reader(), channelFields) { f ->
            val id = f.int("stream_id")
            if (id != 0) each(RawChannel(id, f.str("name"), f.str("category_id"), f.int("num"), f.str("stream_icon"), f.str("epg_channel_id").trim().lowercase(), if (f.int("tv_archive") == 1) f.int("tv_archive_duration").coerceAtLeast(1) else 0))
        }
    }

    suspend fun titles(kind: Kind, each: (RawTitle) -> Unit) = open(api("action" to kind.list)) { s ->
        rows(s.reader(), titleFields) { f ->
            val id = if (kind == Kind.MOVIE) f.int("stream_id") else f.int("series_id")
            val one = f.str("category_id"); val many = f.str("category_ids")
            val cats = if (many.isEmpty() || many == one) listOf(one).filter { it.isNotEmpty() } else (many.split(',') + one).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (id != 0) each(RawTitle(id, f.str("name"), cats, f.str("stream_icon").ifEmpty { f.str("cover") }, f.str("rating").toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                f.str("added").ifEmpty { f.str("last_modified") }.toLongOrNull() ?: 0, f.str("container_extension").ifEmpty { "mp4" },
                year(f.str("year").ifEmpty { f.str("releaseDate").ifEmpty { f.str("release_date") } }),
                f.str("plot"), f.str("genre"), f.str("backdrop_path").substringBefore(','), f.str("cast")))
        }
    }

    suspend fun movie(id: Int): MovieInfo {
        val o = JSONObject(text(api("action" to "get_vod_info", "vod_id" to "$id"))).optJSONObject("info") ?: JSONObject()
        return MovieInfo(o.words("plot", "description"), o.words("cast", "actors"), o.words("director"), o.words("genre"), o.picture("backdrop_path").ifEmpty { o.words("cover_big", "movie_image") },
            minutes(o), o.words("rating").toFloatOrNull() ?: 0f, year(o.words("releasedate", "release_date", "releaseDate")), trailer(o.words("youtube_trailer")))
    }

    suspend fun show(id: Int): ShowInfo {
        val o = JSONObject(text(api("action" to "get_series_info", "series_id" to "$id")))
        val info = o.optJSONObject("info") ?: JSONObject()
        val eps = ArrayList<Episode>()
        fun take(season: Int?, a: JSONArray) {
            for (i in 0 until a.length()) {
                val e = a.optJSONObject(i) ?: continue
                val x = e.optJSONObject("info") ?: JSONObject()
                val sid = e.opt("id")?.toString()?.toIntOrNull() ?: continue
                eps += Episode(sid, e.opt("season")?.toString()?.toIntOrNull() ?: season ?: 1, e.opt("episode_num")?.toString()?.toIntOrNull() ?: (i + 1), e.words("title"),
                    e.words("container_extension").ifEmpty { "mp4" }, x.words("plot", "overview"), x.words("movie_image", "cover_big"), minutes(x))
            }
        }
        when (val e = o.opt("episodes")) {
            is JSONObject -> e.keys().forEach { k -> e.optJSONArray(k)?.let { take(k.toIntOrNull(), it) } }
            is JSONArray -> for (i in 0 until e.length()) e.optJSONArray(i)?.let { take(null, it) }
        }
        return ShowInfo(info.words("plot"), info.words("cast"), info.words("genre"), info.picture("backdrop_path").ifEmpty { info.words("cover") }, info.words("rating").toFloatOrNull() ?: 0f,
            year(info.words("releaseDate", "release_date")), trailer(info.words("youtube_trailer")), eps.sortedWith(compareBy({ if (it.season == 0) 999 else it.season }, { it.number })))
    }

    suspend fun shortGuide(streamId: Int, epgId: String, limit: Int = 8): List<Programme> {
        val a = JSONObject(text(api("action" to "get_short_epg", "stream_id" to "$streamId", "limit" to "$limit"))).optJSONArray("epg_listings") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val p = a.optJSONObject(i) ?: return@mapNotNull null
            val start = p.words("start_timestamp").toLongOrNull() ?: return@mapNotNull null
            val stop = p.words("stop_timestamp", "end_timestamp").toLongOrNull() ?: return@mapNotNull null
            Programme(epgId, start * 1000, stop * 1000, plain(p.words("title")), plain(p.words("description")))
        }
    }

    suspend fun guide(read: suspend (InputStream) -> Unit) = open(api(page = "xmltv.php")) { read(it) }

    fun liveUrl(streamId: Int, hls: Boolean = false) = path("live", "$streamId.${if (hls) "m3u8" else "ts"}")
    fun movieUrl(id: Int, ext: String) = path("movie", "$id.$ext")
    fun episodeUrl(id: Int, ext: String) = path("series", "$id.$ext")

    /** Catch-up addresses use the server's own clock, whatever the viewer's time zone. */
    fun catchUpUrl(streamId: Int, start: Long, stop: Long, zone: String): String {
        val z = runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.of("UTC"))
        val at = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm").withZone(z).format(Instant.ofEpochMilli(start))
        return path("timeshift", null, "${((stop - start) / 60_000).coerceAtLeast(1)}", at, "$streamId.ts")
    }

    companion object {
        private val wall = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        /** The zone the server's clock really runs on. Some name a zone an hour off the time they keep, and a replay is looked up by that time, so the time wins. */
        fun serverZone(named: String, timeNow: String, stamp: Long): String {
            val shown = runCatching { LocalDateTime.parse(timeNow.trim(), wall).toEpochSecond(ZoneOffset.UTC) }.getOrNull() ?: return named
            val quarters = ((shown - stamp) / 900.0).roundToInt()
            if (stamp <= 0 || abs(quarters) > 56) return named
            val real = ZoneOffset.ofTotalSeconds(quarters * 900)
            return if (runCatching { ZoneId.of(named).rules.getOffset(Instant.ofEpochSecond(stamp)) }.getOrNull() == real) named else real.id
        }
    }

    private fun path(kind: String, file: String?, vararg more: String): String {
        val b = login.server.toHttpUrlOrNull()!!.newBuilder().addPathSegment(kind).addPathSegment(login.user).addPathSegment(login.pass)
        file?.let(b::addPathSegment); more.forEach(b::addPathSegment)
        return b.build().toString()
    }

    // ---- Tolerant readers: the same field arrives as "12", 12, null, [] or {} depending on the panel ----

    private class Fields { val map = HashMap<String, String>(); fun str(k: String) = map[k].orEmpty(); fun int(k: String) = map[k]?.let { if (it.isEmpty()) 0 else it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() } ?: 0 }
    private val channelFields = setOf("stream_id", "name", "category_id", "num", "stream_icon", "epg_channel_id", "tv_archive", "tv_archive_duration")
    private val titleFields = setOf("stream_id", "series_id", "name", "category_id", "category_ids", "stream_icon", "cover", "rating", "added", "last_modified", "container_extension",
        "year", "releaseDate", "release_date", "plot", "genre", "backdrop_path", "cast")

    private suspend fun rows(reader: Reader, wanted: Set<String>, each: (Fields) -> Unit) {
        val ctx = kotlin.coroutines.coroutineContext
        JsonReader(reader.buffered(1 shl 16)).use { r ->
            r.strictness = Strictness.LENIENT
            if (r.peek() == JsonToken.BEGIN_OBJECT) { r.skipValue(); return }
            r.beginArray()
            val f = Fields(); var n = 0
            while (r.hasNext()) {
                if (++n % 500 == 0) ctx.ensureActive()
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                f.map.clear(); r.beginObject()
                while (r.hasNext()) { val k = r.nextName(); if (k in wanted) f.map[k] = value(r) else r.skipValue() }
                r.endObject(); each(f)
            }
        }
    }

    private fun value(r: JsonReader): String = when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString().trim()
        JsonToken.BOOLEAN -> if (r.nextBoolean()) "1" else "0"
        JsonToken.BEGIN_ARRAY -> { val parts = ArrayList<String>(); r.beginArray(); while (r.hasNext()) parts += value(r); r.endArray(); parts.filter { it.isNotEmpty() }.joinToString(",") }
        JsonToken.NULL -> { r.nextNull(); "" }
        else -> { r.skipValue(); "" }
    }

    private fun JSONObject.words(vararg keys: String): String = keys.firstNotNullOfOrNull { k -> opt(k)?.takeIf { it != JSONObject.NULL && it !is JSONArray && it !is JSONObject }?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" } }.orEmpty()
    private fun JSONObject.picture(k: String): String = when (val v = opt(k)) { is JSONArray -> v.optString(0).takeIf { it != "null" }.orEmpty(); is String -> v; else -> "" }
    private fun minutes(o: JSONObject) = (o.words("duration_secs").toIntOrNull()?.div(60) ?: 0).takeIf { it > 0 } ?: o.words("episode_run_time", "runtime").toIntOrNull()
        ?: o.words("duration").split(':').mapNotNull { it.toIntOrNull() }.let { if (it.size >= 2) it[0] * 60 + it[1] else 0 }
    private val yearIn = Regex("(19|20)\\d{2}")
    private fun year(s: String) = if (s.length < 4) 0 else yearIn.find(s)?.value?.toInt() ?: 0
    private fun trailer(s: String) = Regex("[\\w-]{11}").findAll(s).lastOrNull()?.value.orEmpty()
    private fun plain(s: String) = runCatching { String(Base64.getMimeDecoder().decode(s)).takeIf { t -> '\uFFFD' !in t } }.getOrNull()?.trim() ?: s
}
