package app.dial.tv

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** An Xtream panel with invented content, in the naming style of a real one: tags, stars, tiny capitals, copies, empty slots, mixed types. */
class FakeProvider(val now: Long = 1_797_724_800_000L /* Sat 19 Dec 2026, 8:00 PM in Halifax */) {
    class Ch(val id: Int, val name: String, val cat: Int, val epg: String = "", val archive: Int = 0)

    val liveCats = linkedMapOf(
        1 to "|CA| ✪ LOCALS CH", 2 to "|CA| ✪ SPORT", 3 to "|CA| ✪ BELL TSN", 4 to "|CA| ✪ ENGLISH CH", 5 to "|CA| ✪ CANADA SD", 6 to "|CA| ✪ SPORTSNET PPV",
        7 to "|US| ✪ SPORTS", 8 to "|US| ✪ NEWS", 9 to "|US| ✪ ENTERTAINMENT", 10 to "|UK| ✪ UK ᵁᴴᴰ/ᴴᴰ", 11 to "|FR| ✪ TNT HD", 12 to "XXX | ✪ FOR ADULTS 2023",
        13 to "|CA| ✪ QUEBEC SPORT", 14 to "|US| ✪ BOX OFFICE 24/7", 15 to "|CA| ✪ PRIME TV 60 FPS", 16 to "|US| ✪ LOCAL - ABC",
    )
    val channels = CopyOnWriteArrayList<Ch>()
    val vodCats = linkedMapOf(
        101 to "|EN| ✪ New Releases", 102 to "|EN| ✪ ACTION", 103 to "|EN| ✪ COMEDY", 104 to "✪ ORIGINAL NETFLIX 4K  MULTI", 105 to "|EN| ✪ KIDS", 106 to "|EN| ✪ KIDS 4K",
        107 to "|FR| ✪ ACTION", 108 to "|EN| ✪ CHRISTMAS", 109 to "|EN| ✪ MOVIES 2025", 111 to "✪ TURKISH MOVIES", 112 to "|EN| ✪ NEW RELEASE", 110 to "XXX | ✪ FOR ADULTS Classic",
    )
    private val showCats = linkedMapOf(201 to "|EN| ✪ SERIES", 202 to "|EN| ✪ NETFLIX", 203 to "|EN| ✪ COMEDY")

    var password = "secret"
    /** How long the channel list takes to arrive, in milliseconds. */
    @Volatile var lag = 0L
    var emptyLive = false
    /** What asking for movies gives: them, "fail", or "empty". */
    @Volatile var movieList = ""
    /** Holds the movie list back until it is let go. */
    @Volatile var movieHold: java.util.concurrent.CountDownLatch? = null
    /** Files to send for channels and for movies; without them every stream is missing. */
    var clip: File? = null; var film: File? = null
    /** Streams that are always missing. */
    val dead = CopyOnWriteArrayList<Int>()
    var maxConnections = 1
    val asked = CopyOnWriteArrayList<String>()
    private val server = MockWebServer()
    val url: String get() = server.url("/").toString().trimEnd('/')

    init {
        var id = 1000
        fun add(cat: Int, vararg names: String, epg: String = "", archive: Int = 0) = names.forEach { channels += Ch(++id, it, cat, epg, archive) }
        add(1, "##### LOCALS #####")
        add(1, "CA| CBC VANCOUVER HD", epg = "cbcv.ca"); add(1, "CA| CTV TORONTO FHD", epg = "ctvt.ca")
        add(1, "CA| CBC HALIFAX HD", "CA| CBC HALIFAX FHD", epg = "cbht.ca", archive = 3); add(5, "CA| CBC HALIFAX SD", epg = "cbht.ca")
        add(1, "CA| CTV ATLANTIC ᶠᴴᴰ", epg = "cjch.ca"); add(1, "CA| GLOBAL MARITIMES HD", epg = "cihf.ca"); add(1, "CA| CTV TWO ATLANTIC HD", epg = "ctv2a.ca")
        for (n in 1..5) { add(3, "CA| TSN $n ᶠᴴᴰ", epg = "tsn$n.ca", archive = 2); add(2, "CA: TSN$n HD", epg = "tsn$n.ca"); add(5, "|CA| TSN $n SD", epg = "tsn$n.ca") }
        add(15, "CA| TSN 1 60FPS", epg = "tsn1.ca")
        for (s in listOf("ONTARIO", "EAST", "WEST", "PACIFIC", "ONE", "360", "WORLD")) { add(2, "CA| SPORTSNET $s FHD", epg = "sn$s.ca".lowercase()); add(2, "CA| SPORTSNET $s 4K", epg = "sn$s.ca".lowercase()); add(5, "CA| SN $s SD", epg = "sn$s.ca".lowercase()) }
        add(13, "CA| RDS HD", "CA| RDS 2 HD", "CA| TVA SPORTS FHD")
        add(4, "CA| SHOWCASE HD", "CA| SHOWCASE FHD", epg = "showcase.ca"); add(4, "CA| HGTV CANADA HD", epg = "hgtv.ca"); add(4, "CA| W NETWORK HD", epg = "w.ca"); add(4, "CA| CBC NEWS NETWORK FHD", epg = "cbcnn.ca")
        add(4, "CA| CTV NEWS CHANNEL HD", epg = "ctvnews.ca"); add(4, "CA| CP24 HD", epg = "cp24.ca"); add(4, "CA| THE WEATHER NETWORK HD", epg = "twn.ca"); add(4, "CA| TREEHOUSE HD", epg = "tree.ca"); add(4, "CA| YTV HD", epg = "ytv.ca")
        add(4, "CA| DISCOVERY CHANNEL HD", epg = "disc.ca"); add(4, "CA| HISTORY HD", epg = "hist.ca"); add(4, "CA| CRAVE 1 HD", epg = "crave1.ca"); add(4, "CA| MUCH MUSIC HD", epg = "much.ca"); add(4, "CA| FOOD NETWORK HD", epg = "food.ca"); add(4, "CA| SLICE HD", "CA| BRAVO HD", "CA| TLC HD", "CA| A&E HD", "CA| AMC HD", "CA| FX HD")
        add(6, "CA| NHL PPV 01: Canadiens vs Bruins @ 7:00 PM ET", "CA| NHL PPV 02: Senators vs Maple Leafs @ 7:00 PM ET", "CA| NHL PPV 03: Oilers vs Flames @ 10:00 PM ET", "CA| NHL PPV 04:", "CA| NHL PPV 05 | NO EVENT STREAMING", "CA| SPORTSNET ONTARIO HD")
        add(16, "US| WCVB ABC BOSTON HD", epg = "wcvb.us"); add(7, "US| ESPN FHD", "US| ESPN HD", epg = "espn.us"); add(7, "US| ESPN 2 HD", epg = "espn2.us"); add(7, "US| NFL NETWORK HD", epg = "nfln.us")
        add(8, "US| CNN FHD", "US| CNN HD", epg = "cnn.us"); add(8, "US| FOX NEWS HD", epg = "foxn.us"); add(9, "US| HBO EAST HD", "US| HBO WEST HD"); add(14, "US| FRIENDS 24/7", "US| SEINFELD 24/7")
        add(10, "UK| BBC ONE FHD", "UK| BBC ONE HD", epg = "bbc1.uk"); add(10, "UK| ITV HD", "UK| ITV +1 HD"); add(11, "FR| TF1 HD", "FR| M6 HD"); add(12, "XXX | CHANNEL 1")
    }

    private val movies = listOf(
        "EN - Harbour Lights (2026)" to listOf(101, 102), "EN - Harbour Lights (2026) 4K" to listOf(104), "|EN| Harbour Lights - 2026 [MULTI-SUB]" to listOf(102),
        "EN - The Long Tide (2025)" to listOf(102, 109), "EN - Paper Lanterns (2025)" to listOf(103, 109), "EN - Cabot Trail (2024)" to listOf(102), "EN - Snow on Main Street (2023)" to listOf(108),
        "EN - Little Fox Big Moon (2025) 4K" to listOf(106), "EN - Little Fox Big Moon (2025)" to listOf(105), "EN - Night Ferry (2022)" to listOf(102), "EN - Second Breakfast (2021)" to listOf(103),
        "EN - The Quiet Orchard (2026)" to listOf(101), "EN - Meridian (2026)" to listOf(101, 104), "EN - Copper Sky (2025)" to listOf(101, 102), "EN - Kitchen Party (2024)" to listOf(103), "EN - Wintering (2025)" to listOf(101, 103),
        "EN - The Salt Road and Other Very Long Journeys Home (2025)" to listOf(101), "FR - Le Film (2020)" to listOf(107), "XXX Clip" to listOf(110),
    ) + (1..60).map { "EN - Northern Story $it (${1990 + it % 35})" to listOf(if (it % 2 == 0) 102 else 103) } +
        listOf("EN - Unité 9 (2019)" to listOf(102), "EN - Quai Nord (2018)" to listOf(112), "Uzak Deniz (2026) esub" to listOf(111))
    private val shows = listOf("EN - Lobster Season (2024)" to listOf(201, 202), "EN - The Antigonish Files (2025)" to listOf(201), "EN - Two Doors Down (2023)" to listOf(203), "EN - Glasshouse (2022) 4K" to listOf(202)) + (1..20).map { "EN - Series Number $it (2020)" to listOf(201) } + listOf("EN - The Evening Report (2019)" to listOf(201), "EN - Coastal Weather & Marine Forecast (2018)" to listOf(201), "EN - Harbour Kitchen (2017)" to listOf(203))
    /** Every channel's name with its category, and every movie's and show's with its first one's country. */
    fun names() = channels.map { it.name to "${it.cat}" }
    fun titles() = movies.map { (n, c) -> n to app.dial.tv.core.Names.category(vodCats.getValue(c[0])).place } + shows.map { (n, c) -> n to app.dial.tv.core.Names.category(showCats.getValue(c[0])).place }
    fun posterUrl(i: Int) = "http://pictures.test/poster/$i.png"

    private fun j(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun cats(m: Map<Int, String>) = m.entries.joinToString(",", "[", "]") { """{"category_id":"${it.key}","category_name":${j(it.value)},"parent_id":0}""" }

    private fun live() = if (emptyLive) "[]" else channels.mapIndexed { i, c ->
        // Real panels mix numbers, strings and nulls for the same field.
        """{"num":${i + 1},"name":${j(c.name)},"stream_type":"live","stream_id":${if (i % 3 == 0) "\"${c.id}\"" else "${c.id}"},"stream_icon":${if (c.epg.isEmpty()) "null" else j("http://pictures.test/logo/${c.epg}.png")},"epg_channel_id":${if (c.epg.isEmpty()) "null" else j(c.epg)},"added":"1700000000","category_id":"${c.cat}","category_ids":[${c.cat}],"tv_archive":${if (c.archive > 0) 1 else 0},"tv_archive_duration":"${c.archive}","direct_source":""}"""
    }.joinToString(",", "[", "]")
    private fun vod() = movies.mapIndexed { i, (n, c) -> """{"num":${i + 1},"name":${j(n)},"stream_type":"movie","stream_id":${5000 + i},"stream_icon":${j(posterUrl(i))},"rating":"${6 + i % 4}.${i % 10}","added":"${if (111 in c) 1_790_500_000L else 1_790_000_000L - i * 1000}","category_id":"${c[0]}","category_ids":[${c.joinToString(",")}],"container_extension":"mkv"}""" }.joinToString(",", "[", "]")
    private fun series() = shows.mapIndexed { i, (n, c) -> """{"num":${i + 1},"name":${j(n)},"series_id":${7000 + i},"cover":${j(posterUrl(100 + i))},"plot":"Three generations of one family keep a wharf, a secret and a very old boat afloat. When the youngest comes back from the city with plans to sell, the oldest stops speaking, the boat stops starting, and the whole village takes sides in a quarrel that began long before any of them were born.","cast":"Invented Person, Someone Else","genre":"Drama","releaseDate":"2024-01-01","rating":"8.1","last_modified":"${1_790_000_000L - i * 1000}","backdrop_path":[${j(posterUrl(200 + i))}],"category_id":"${c[0]}","category_ids":[${c.joinToString(",")}]}""" }.joinToString(",", "[", "]")
    private fun seriesInfo() = """{"seasons":[],"info":{"plot":"Three generations of one family keep a wharf, a secret and a very old boat afloat. When the youngest comes back from the city with plans to sell, the oldest stops speaking, the boat stops starting, and the whole village takes sides in a quarrel that began long before any of them were born.","cast":"Invented Person, Someone Else","genre":"Drama","releaseDate":"2024-01-01","rating":"8.1","backdrop_path":[],"cover":${j(posterUrl(100))}},"episodes":{${(1..2).joinToString(",") { s -> "\"$s\":" + (1..8).joinToString(",", "[", "]") { e -> """{"id":"${9000 + s * 100 + e}","episode_num":$e,"title":"Lobster Season - S0${s}E0$e - ${listOf("Setting Day", "Cold Snap", "The Wharf Meeting", "Fog", "Hauling Back", "Bait Money", "Storm Watch", "Landing Day")[e - 1]}","container_extension":"mkv","season":$s,"info":{"duration_secs":2640,"plot":"The boats go out before dawn and not everyone agrees on where to set.","movie_image":${j(posterUrl(300 + e))}}}""" } }}}}"""
    private fun movieInfo() = """{"info":{"plot":"A ferry captain finds a light on the water that shouldn't be there, and follows it further than the charts go. What begins as one night away becomes a slow, strange winter among islands no map remembers, with a crew that trusts the captain a little less each day and a radio that only answers in a voice they all know. By spring they must choose between the way home and the reason they left.","cast":"Invented Person-Longsurname, Someone Else, Another Name, Alexandrina Featherstonehaugh, Bartholomew Montgomery, One More","director":"A Director","genre":"Science Fiction & Fantasy, Mystery, Drama","backdrop_path":[${j(posterUrl(400))}],"duration_secs":6840,"rating":"7.8","releasedate":"2026-03-01","youtube_trailer":"abcdefghijk"},"movie_data":{"stream_id":5000}}"""

    private val stamp = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    private fun guide(): String {
        val b = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><tv>")
        val base = now - now % 3_600_000
        val games = mapOf("tsn1.ca" to "NHL Hockey: Canadiens at Bruins", "tsn4.ca" to "NBA Basketball: Raptors vs Celtics", "sneast.ca" to "NHL Hockey: Senators at Maple Leafs", "espn.us" to "College Football: Bowl Game")
        for (e in channels.map { it.epg }.filter { it.isNotEmpty() }.distinct()) {
            val names = listOf("The Evening Report", "Harbour Kitchen", "Great Canadian Barns", "Late Movie: The Long Tide", "Coastal Weather & Marine Forecast")
            for (h in -30..40) {
                val long = h == 0 && e in games
                if (h in 1..2 && e in games) continue
                val s = base + h * 3_600_000L
                val title = if (long) games.getValue(e) else names[Math.floorMod(h + e.hashCode(), names.size)]
                b.append("<programme start=\"${stamp.format(Instant.ofEpochMilli(s))} +0000\" stop=\"${stamp.format(Instant.ofEpochMilli(s + if (long) 10_800_000 else 3_600_000))} +0000\" channel=\"${e.uppercase()}\"><title lang=\"en\">${title.replace("&", "&amp;")}</title><desc lang=\"en\">What happens next, told plainly and with a few surprises along the way. A storm keeps the harbour closed, a letter arrives forty years late, and nobody in town can agree on who should open it. Meanwhile the ferry crew finds that the lighthouse has been lit every night by someone who left long ago, and Margaret decides to row out and ask.</desc></programme>")
            }
        }
        return b.append("</tv>").toString()
    }
    private fun short(id: Int): String {
        fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
        val s = (now - now % 3_600_000) / 1000
        return (0..3).joinToString(",", "{\"epg_listings\":[", "]}") { """{"id":"$it","title":"${b64("Short guide show ${it + 1}")}","description":"${b64("From the short guide for $id")}","start_timestamp":"${s + it * 3600}","stop_timestamp":"${s + (it + 1) * 3600}"}""" }
    }

    fun start() = apply {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val u = request.url
                val action = u.queryParameter("action") ?: u.encodedPath.trim('/')
                asked += action
                val part = u.pathSegments
                if (part.size == 4 && part[1] == "mary" && part[2] == password) {
                    val f = if (part[0] == "live") clip else film; val id = part[3].substringBefore('.').toIntOrNull()
                    if (f == null || id in dead) return MockResponse.Builder().code(404).build()
                    // Movies are asked for in pieces, so skipping works.
                    val from = request.headers["Range"]?.substringAfter("bytes=")?.substringBefore('-')?.toLongOrNull()
                    val body = Buffer().apply { java.io.RandomAccessFile(f, "r").use { r -> r.seek(from ?: 0); val b = ByteArray((f.length() - (from ?: 0)).toInt()); r.readFully(b); write(b) } }
                    return MockResponse.Builder().code(if (from == null) 200 else 206).apply { if (part[0] != "live") { addHeader("Accept-Ranges", "bytes"); if (from != null) addHeader("Content-Range", "bytes $from-${f.length() - 1}/${f.length()}") } }.body(body).build()
                }
                fun ok(b: String) = MockResponse.Builder().code(200).body(b).build()
                if (u.queryParameter("username") != "mary" || u.queryParameter("password") != password) return ok("""{"user_info":{"auth":0}}""")
                return when (action) {
                    "player_api.php" -> ok("""{"user_info":{"username":"mary","auth":1,"status":"Active","exp_date":"1830000000","max_connections":"$maxConnections","active_cons":0,"allowed_output_formats":["m3u8","ts"]},"server_info":{"timezone":"Europe/London"}}""")
                    "get_live_categories" -> ok(cats(liveCats)); "get_live_streams" -> { Thread.sleep(lag); ok(live()) }
                    "get_vod_categories" -> ok(if (movieList == "empty") "[]" else cats(vodCats)); "get_vod_streams" -> { movieHold?.await(20, java.util.concurrent.TimeUnit.SECONDS); if (movieList == "fail") MockResponse.Builder().code(500).build() else ok(vod()) }
                    "get_series_categories" -> ok(cats(showCats)); "get_series" -> ok(series())
                    "get_series_info" -> ok(seriesInfo()); "get_vod_info" -> ok(movieInfo())
                    "get_short_epg" -> ok(short(u.queryParameter("stream_id")!!.toInt())); "xmltv.php" -> ok(guide())
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
    }
    fun stop() = server.close()
}
