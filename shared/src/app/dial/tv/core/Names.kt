package app.dial.tv.core

import java.text.Normalizer
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a name claims about its picture. Claims are often wrong, so a measured height wins once a stream has played. */
data class Quality(val height: Int = 0, val fps: Int = 0, val hevc: Boolean = false, val raw: Boolean = false, val backup: Boolean = false) {
    val label: String get() = label(height)

    fun or(other: Quality) = Quality(
        if (height != 0) height else other.height, if (fps != 0) fps else other.fps,
        hevc || other.hevc, raw || other.raw, backup || other.backup,
    )

    companion object {
        fun label(height: Int) = when {
            height >= 4000 -> "8K"
            height >= 1500 -> "4K"
            height >= 900 -> "Full HD"
            height >= 650 -> "HD"
            height > 0 -> "SD"
            else -> ""
        }
    }
}

/** A provider's name taken apart. [key] is equal for every copy of the same channel or title. */
data class Parsed(val place: String?, val name: String, val quality: Quality, val key: String, val year: Int = 0, val station: Station? = null)

object Names {
    private val superscript = Regex("[\\u02B0-\\u02FF\\u1D2C-\\u1D6A\\u1D78\\u1D9B-\\u1DBF\\u2070-\\u209F\\u2C7C\\u2C7D\\u2E30]+")
    private val boxedTag = Regex("^\\s*[|\\[(┃│]\\s*(\\+?[\\p{L}\\d+-]{1,7})\\s*[|\\])┃│]\\s*")
    private val openTag = Regex("^\\s*([A-Z]{2,9}(?:-[A-Za-z]{1,2})?|\\+18|18\\+)(?:\\s*[|┃│:]|\\s+[-–]|(?<=\\b(?:CA|US|UK))\\s+(?=\\([^\\d)]))\\s*")
    private val ornament = Regex("[^\\p{L}\\p{M}\\p{N}&+'’.,\\-/:!?()#@%]")
    private val spaces = Regex("\\s+")
    private val emptyBrackets = Regex("\\(\\s*[A-Z]?\\s*\\)|\\[\\s*\\]")

    // ---- A list holds up to 100,000 names and a TV box reads patterns slowly, so plain letters take a short cut and a pattern runs only where it could match. ----

    private fun ascii(s: String): Boolean { for (c in s) if (c.code > 127) return false; return true }
    private const val KEPT = "&+'.,-/:!?()#@%"

    /** Ornaments become spaces, and runs of spaces become one. */
    private fun clean(s: String): String {
        val full = if (ascii(s)) s else s.replace(ornament, " ")
        val b = StringBuilder(full.length)
        for (c in full) {
            val keep = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in KEPT || (c.code > 127 && !c.isWhitespace())
            if (keep) b.append(c) else if (b.isEmpty() || b.last() != ' ') b.append(' ')
        }
        return b.toString()
    }

    private fun oneSpace(s: String): String {
        var gap = false
        for (c in s) { if (c.isWhitespace()) { if (gap || c != ' ') return s.replace(spaces, " "); gap = true } else gap = false }
        return s
    }

    private class Claim(val pattern: Regex, hints: String, val apply: (Quality, MatchResult) -> Quality) {
        private val hints = hints.split('|')
        fun possible(upper: String) = hints.any { it in upper }
    }

    private fun word(p: String) = Regex("(?<![\\p{L}\\p{N}])(?:$p)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private fun taller(q: Quality, h: Int) = if (h > q.height) q.copy(height = h) else q

    private val claims = listOf(
        Claim(word("8K|4320P"), "8K|4320") { q, _ -> taller(q, 4320) },
        Claim(word("UHD|U\\.H\\.D|4K\\+?|2160P|3840P|ULTRA HD"), "UHD|U.H.D|4K|2160|3840|ULTRA") { q, _ -> taller(q, 2160) },
        Claim(word("FHD|FULL ?HD|1080[PI]?"), "FHD|FULL|1080") { q, _ -> taller(q, 1080) },
        Claim(word("HDR(?:10)?\\+?|DOLBY VISION|DV"), "HDR|DOLBY|DV") { q, _ -> q },
        Claim(word("HD|720P"), "HD|720") { q, _ -> taller(q, 720) },
        Claim(word("SD|576[PI]|480[PI]|360P|LQ"), "SD|576|480|360|LQ") { q, _ -> if (q.height == 0) q.copy(height = 480) else q },
        Claim(word("HEVC|[HX][. ]?265"), "HEVC|265") { q, _ -> q.copy(hevc = true) },
        Claim(word("[HX][. ]?264|AVC|MPEG-?[24]"), "264|AVC|MPEG") { q, _ -> q },
        Claim(word("(\\d{2}) ?FPS"), "FPS") { q, m -> q.copy(fps = m.groupValues[1].toInt()) },
        Claim(word("RAW"), "RAW") { q, _ -> q.copy(raw = true) },
        Claim(word("BACKUP|BKP|BCK|ALT"), "BACKUP|BKP|BCK|ALT") { q, _ -> q.copy(backup = true) },
        Claim(word("VIP|MULTI[- ]?AUDIO"), "VIP|MULTI") { q, _ -> q },
    )

    // Lists pass through many hands: accents arrive doubly encoded, or not at all.
    private val scrambled = listOf("â€™" to "’", "â€˜" to "‘", "â€“" to "–", "â€”" to "—", "â€œ" to "“", "Ã©" to "é", "Ã¨" to "è", "Ãª" to "ê", "Ã±" to "ñ", "Ã³" to "ó", "Ã¡" to "á", "Ã­" to "í", "Ãº" to "ú", "Ã¼" to "ü", "Ã¶" to "ö", "Ã¤" to "ä", "Ã§" to "ç", "Ã " to "à")
    private val lost = listOf("\\bespa ol" to "Español", "\\bqu bec" to "Québec", "\\brivi re" to "Rivière", "\\bsuper {1,2}cran" to "Super Écran", "\\bfran ais" to "Français", "\\bplan te" to "Planète", "\\bz t l\\b" to "Z Télé")
        .map { (p, to) -> Triple(p.substringAfter("\\b").substringBefore(' ').substringBefore('{'), Regex(p, RegexOption.IGNORE_CASE), to) }
    private val enclosed = Regex("[\\u2460-\\u24FF\\uFFFD]")

    private val decade = Regex("\\b((?:19|20)?\\d0)S\\b")
    private val doctor = Regex("\\bDR\\.")
    private val whit = Regex("whit showtime", RegexOption.IGNORE_CASE)
    private val raisedCall = Regex("\\([KW][A-Z]*[\\u02B0-\\u02FF\\u1D2C-\\u1D6A]+[A-Z]*\\)")

    fun mend(raw: String): String {
        var s = raw
        if (!ascii(s)) { if ('â' in s || 'Ã' in s) for ((bad, good) in scrambled) s = s.replace(bad, good); s = s.replace(enclosed, "") }
        if ('`' in s) s = s.replace('`', '’')
        if ("whit showtime" in s.lowercase()) s = s.replace(whit, "With Showtime")
        if ("PlUSA" in s) s = s.replace("PlUSA", "Plus") // someone's search and replace, twice over
        if ('(' in s) s = s.replace(raisedCall) { plain(it.value) } // "(KˢᴰK)" is KSDK
        for ((hint, p, to) in lost) if (s.contains("$hint ", true)) s = s.replace(p, to)
        return s
    }

    /** A provider's own name with its tiny raised letters made normal: "TSN 5 ᶠᴴᴰ" reads "TSN 5 FHD". */
    fun plain(raw: String): String = buildString { for (c in raw.trim()) if (Character.getType(c) == Character.MODIFIER_LETTER.toInt()) append(Normalizer.normalize(c.toString(), Normalizer.Form.NFKC).uppercase()) else append(c) }

    private const val EDGE = "#=*_-~•●▬━═✦★☆▼▲►◄<>"

    /** Row used only to separate a list, e.g. "##### SPORTS #####" or "------". */
    fun isDivider(raw: String): Boolean {
        val s = raw.trim()
        if (s.none { it.isLetterOrDigit() }) return true
        fun edge(t: CharSequence) = t.asSequence().takeWhile { it in EDGE || it == ' ' }.count { it != ' ' } >= 2
        return s.length >= 2 && s[0] in EDGE && s[s.length - 1] in EDGE && edge(s) && edge(s.reversed())
    }

    /** Pulls leading "|CA|", "CA:", "EN - " tags off; returns the first known place and the rest. */
    fun splitTag(raw: String): Pair<String?, String> {
        var rest = raw
        var place: String? = null
        repeat(3) {
            val first = rest.firstOrNull { !it.isWhitespace() } ?: return place to rest
            val m = (when (first) {
                '|', '[', '(', '┃', '│' -> boxedTag
                in 'A'..'Z', '+', '1' -> openTag
                else -> null
            })?.find(rest) ?: return place to rest
            val tag = m.groupValues[1]
            val found = Places.find(tag) ?: if ('-' in tag) Places.find(tag.substringBefore('-')) else null
            val quality = found == null && tag.uppercase(Locale.ROOT).let { up -> claims.any { it.possible(up) && it.pattern.matches(tag) } }
            if (found == null && !quality) return place to rest
            if (place == null) place = found?.code
            // Keep a quality tag's claim: "|4K| Movie" must still read as 4K.
            rest = (if (quality) "$tag " else "") + rest.substring(m.range.last + 1)
            if (quality) return place to rest
        }
        return place to rest
    }

    /** The country a name belongs to, without reading the rest of it. */
    fun placeOf(raw: String, categoryPlace: String?): String? { if (Stations.piped(raw) != null) return "US"; val tag = splitTag(raw).first; return tag?.takeIf { it != Places.ANY } ?: categoryPlace ?: tag }

    private val looseColon = Regex(" +:(?= )")
    private fun tidy(s: String) = oneSpace(s).trim(' ', '-', ':', ',', '.', '/', '#', '–').trim()

    private fun strip(text: String): Pair<String, Quality> {
        var s = clean(if (ascii(text)) text else Normalizer.normalize(superscript.replace(text) { " " + it.value + " " }, Normalizer.Form.NFKC))
        var q = Quality()
        val upper = s.uppercase(Locale.ROOT)
        for (c in claims) if (c.possible(upper)) s = c.pattern.replace(s) { m -> q = c.apply(q, m); " " }
        if ('(' in s) s = s.replace(emptyBrackets, " ")
        if ('/' in s) s = s.replace(looseSlash, " ")
        return tidy(s) to q
    }

    private val looseSlash = Regex("\\s/\\s*(?=/|$)|^\\s*/\\s")
    private val marks = Regex("\\p{M}+")
    private val notKey = Regex("[^\\p{L}\\p{N}]+")

    /** Lower-case letters and digits only, accents gone, "+" spelled out so ESPN and ESPN+ (or +1 channels) stay apart. */
    fun fold(s: String): String {
        if (!ascii(s)) return Normalizer.normalize(s.replace("+", " plus ").replace("&", " and "), Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT).replace(notKey, "")
        val b = StringBuilder(s.length)
        for (c in s) when (c) {
            in 'a'..'z', in '0'..'9' -> b.append(c)
            in 'A'..'Z' -> b.append(c + 32)
            '+' -> b.append("plus")
            '&' -> b.append("and")
        }
        return b.toString()
    }

    // ---- Live channels ----

    private val wordNumbers = mapOf("one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5")
    private val bareSports = setOf("tsn", "sportsnet", "skysports", "dazn", "beinsports", "tntsports", "espn")

    private val atlanticStations: List<Pair<Regex, String>> = run {
        val ns = "halifax|nova scotia|maritimes?"
        listOf(
            Regex("\\bcbht\\b|\\bcbc\\b.*\\b($ns)\\b|\\b($ns)\\b.*\\bcbc\\b") to "CBC Halifax",
            Regex("\\bcjcb\\b|\\bctv\\b.*\\b(sydney|cape breton|antigonish)\\b") to "CTV Atlantic Sydney",
            Regex("\\bctv ?(2|two)\\b.*\\b($ns|atlantic)\\b|\\batlantic\\b.*\\bctv ?(2|two)\\b") to "CTV 2 Atlantic",
            Regex("\\bcjch\\b|\\bctv\\b.*\\b($ns|atlantic)\\b") to "CTV Atlantic",
            Regex("\\bctv\\b.*\\bmoncton\\b|\\batv moncton\\b") to "CTV Moncton",
            Regex("\\bcbc\\b.*\\bst\\.? john.?s\\b") to "CBC St. John's",
            Regex("\\bntv\\b.*\\bst\\.? john.?s\\b") to "NTV",
            Regex("\\bcihf\\b|\\bglobal\\b.*\\b($ns|atlantic)\\b") to "Global Halifax",
        )
    }

    private val leadingThe = Regex("^the\\s+", RegexOption.IGNORE_CASE)
    private val endChannel = Regex("\\s+channel$", RegexOption.IGNORE_CASE)
    private val shortSportsnet = Regex("^SN\\s*(?=(\\d|one\\b|east|west|ontario|pacific|world|now|360))", RegexOption.IGNORE_CASE)
    private val endCanada = Regex("\\s+\\(?(canada|ca|can)\\)?$", RegexOption.IGNORE_CASE)
    private val endUs = Regex("(?<=\\S{3})\\s+\\(?(usa|us)\\)?$", RegexOption.IGNORE_CASE)
    private val endUk = Regex("(?<=\\S{2})\\s+\\(?uk\\)?$", RegexOption.IGNORE_CASE)
    private val spelledNumber = Regex("\\b(sportsnet|tsn|ctv|bbc|itv|channel) (one|two|three|four|five)\\b", RegexOption.IGNORE_CASE)

    private fun canonical(name: String, place: String?): String {
        val low = name.lowercase(Locale.ROOT)
        if (place == "CA") atlanticStations.firstOrNull { it.first.containsMatchIn(low) }?.let { return it.second }
        var s = name
        if (place != null && s.length > place.length + 2 && s.startsWith("$place ") && !s.startsWith("US Open", true)) s = s.substring(place.length + 1).trim()
        known[fold(s)]?.let { return it }
        if (s.startsWith("24/7 ")) s = s.substring(5)
        s = s.replace(twice, "$1 ")
        known[fold(s)]?.let { return it }
        if (s.startsWith("MLB Teams", true)) s = s.replace(mlbTeam, "").replace(teamCode, "")
        if (s.startsWith("(")) league.find(s)?.let { m -> s = "${m.groupValues[2]} (${m.groupValues[1]})" }
        if (low.startsWith("the")) s = s.replace(leadingThe, "")
        if (low.endsWith("channel")) s = s.replace(endChannel, "")
        if (s.startsWith("sn", true)) s = s.replace(shortSportsnet, "Sportsnet ")
        if (place == "CA" || place == Places.QUEBEC) { s = s.replace(if (low.startsWith("bbc")) endCa else endCanada, ""); if (s.endsWith(')')) s = s.replace(canadianCall, ""); radioCanada.find(s)?.let { m -> s = "ICI Télé " + m.groupValues[1] }; if (low.endsWith(" news")) s = s.replace(globalNews) { m -> (if (s == s.uppercase(Locale.ROOT)) "GLOBAL NEWS " else "Global News ") + m.groupValues[1] } }
        if (place == "US") s = s.replace(endUs, "")
        if (place == "UK") s = s.replace(endUk, "")
        if (wordNumbers.keys.any { it in low }) s = s.replace(spelledNumber) {
            it.groupValues[1] + " " + wordNumbers[it.groupValues[2].lowercase()]
        }
        if (s.any { it.isDigit() }) s = s.replace(tightNumber, "$1 $2").replace(tnt, "TNT Sports $1").replace(oldCrave, "Crave $1")
        if (s.endsWith(')')) s = s.replace(clubCode, "$1").replace(side, " $1")
        if (s.endsWith(" W")) s = s.replace(westOnly, "$1 West")
        if (low.startsWith("spectrum news") && ('-' in s || '(' in s)) s = s.replace(spectrum) { m -> "${m.groupValues[1]} ${m.groupValues[3]}" + if (m.groupValues[2].isEmpty()) "" else ", " + Stations.spelledOut(m.groupValues[2]) }
        if (low.startsWith("city")) s = s.replace(cityTv, "Citytv")
        if ("jr" in low || "junior" in low) s = s.replace(junior, "$1 Jr")
        s = tidy(s).ifEmpty { name }
        return known[fold(s)] ?: s
    }

    /** "(AHL) Laval Rocket", "(OHL) Barrie Colts BAR": the team first, its league after it. */
    private val league = Regex("^\\(([A-Z]{2,5})\\) ([A-Za-z].*?)(?: [A-Z]{2,3})?$")
    private val mlbTeam = Regex("^MLB Teams ?: ?", RegexOption.IGNORE_CASE)
    /** "MLB Chicago Cubs (CHC)": the club alone. */
    private val clubCode = Regex("^MLB (?!N(?:etwork|ETWORK))([A-Z][A-Za-z. ]+) \\([A-Z]{2,3}\\)$")
    private val teamCode = Regex(" \\([A-Z]{2,3}\\)$")
    private val side = Regex(" ?\\((east|west)\\)$", RegexOption.IGNORE_CASE)
    private val westOnly = Regex("^(BET|MTV|VH1|CMT|TNT|TBS) W$")
    private val bein = Regex("^bein sports?(?= |$)", RegexOption.IGNORE_CASE)
    private val spectrum = Regex("^(Spectrum News(?: 1)?)(?= )[ -]*(?:\\(([A-Za-z ]+)\\))?[ -]*(.+)$", RegexOption.IGNORE_CASE)
    private val canadianCall = Regex(" ?\\(C[A-Z]{3}(?:-(?:TV|DT))?\\)$")
    private val radioCanada = Regex("^(?:ICI )?Radio[- ]Canada(?: T[ée]l[ée])? (.+)$", RegexOption.IGNORE_CASE)
    private val globalNews = Regex("^Global (.+) News$", RegexOption.IGNORE_CASE)
    private val endCa = Regex(" ca$", RegexOption.IGNORE_CASE)
    /** A cable company's own codes for its feeds ("ABCHV", "WPIXH(nb SJ)"). Nobody can read them, so they're left as they are and listed last. */
    private val code = Regex("^(?:(?:ABC|CBS|NBC|FOX|PBS|WGN|WPIX|GLB|ICI|UNIS)H[A-Z]{0,2}|CW11H|CHT2|GLHCA|EXPLH|METMH|OMNPC|SCHRT|SJCBC|UVAGT|WEANH|TVARH)(?: ?\\(.*\\))?$", RegexOption.IGNORE_CASE)
    fun isCode(name: String) = name.length < 16 && code.matches(name)
    private val tightNumber = Regex("\\b(TSN|RDS|CTV|ESPN|HBO|OMNI|PLUS)-?(\\d)(?=\\b)", RegexOption.IGNORE_CASE)
    private val tnt = Regex("^TNT Sport (\\d+)$", RegexOption.IGNORE_CASE)
    private val oldCrave = Regex("^TMN ?(\\d)E?(?: \\(.*\\))?$", RegexOption.IGNORE_CASE)
    /** "NFL | NFL Network": the shelf's name, then the channel's. */
    private val twice = Regex("^(NFL|NBA|NHL|MLB) +\\1 +", RegexOption.IGNORE_CASE)
    private val cityTv = Regex("^city ?(?:tv)?(?=\\s|$)", RegexOption.IGNORE_CASE)
    private val junior = Regex("\\b(disney|family|nick) (?:jr\\.?|junior)$", RegexOption.IGNORE_CASE)
    /** One station, one name: the long, the short and the misspelt forms of channels nearly every list carries. */
    private val known: Map<String, String> = buildMap {
        fun all(name: String, vararg others: String) { put(fold(name), name); for (o in others) put(fold(o), name) }
        all("CPAC", "Cable Public Affairs", "Cable Public Affairs Channel", "Cpac TV"); all("CPAC French", "Cable Public Affairs Channel French"); all("APTN", "Aboriginal Peoples Television Network"); all("CP24", "CP24 News Toronto", "CP 24")
        all("CTV News", "CTV News Network", "CTV News Channel"); all("CBC News Network", "CBC News", "CBC NN"); all("BNN Bloomberg", "BNN", "Business Bloomberg"); all("TCM", "Turner Classic Movies"); all("Treehouse", "Tree House", "Treehouse TV")
        all("Teletoon", "Tele Toon"); all("Nickelodeon", "Nick"); all("MS NOW", "Msnow", "MSNBC"); all("ESPNU", "ESPN U"); all("Fox Sports 1", "FS1", "FS 1", "Fox Sports 1 US"); all("Fox Sports 2", "FS2", "FS 2", "Fox Sports 2 US"); all("NFL RedZone", "NFL Red Zone", "RedZone", "NFL Red Zone (Only Available On Sunday)"); all("Télétoon"); all("A&E", "A and E", "A & E"); all("American Heroes", "AHC")
        all("Sportsnet 1", "Sportsnet One"); all("Golf Channel", "Golf", "Golf Network"); all("Investigation Discovery", "Discovery Id", "Id Investigation Discovery", "Id"); all("Crime + Investigation", "Crime Investigation", "Crime and Investigation"); all("Nat Geo Wild", "National Geographic Wild", "NatGeo Wild"); all("National Geographic", "Nat Geo", "NatGeo")
        all("OneSoccer", "One Soccer"); all("DTOUR"); all("DejaView", "Deja View"); all("OUTtv", "Out TV"); all("ONE", "One: Get Fit"); all("Cooking Channel", "Cooking"); all("The Weather Network", "Weather Network", "Weather"); all("Disney Channel", "Disney"); all("Hallmark Channel", "Hallmark"); all("GameTV", "Game TV"); all("Action Channel"); all("Télé-Québec", "Tele Quebec"); all("Super Écran", "Super Ecran"); for (n in 1..4) all("Super Écran $n", "Super Ecran $n"); all("ICI Télé", "ICI Tele", "Radio Canada"); all("ION", "Ion Television"); all("truTV"); all("YES TV"); all("YES Network"); all("CTV Sci-Fi", "CTV SciFi"); all("FloRacing"); all("E!", "E! Entertainment"); all("The Cowboy Channel", "Cowboy"); all("Peachtree TV", "Peach Tree", "Peachtree"); all("Commonwealth Broadcasting Network", "CBN Commonwealth Broadcasting Network", "CBN Commonweath Broadcasting Network")
        all("MTV"); all("T+E", "Travel + Escape", "Travel and Escape"); all("Makeful"); all("ICI RDI", "RDI"); all("Planète+"); all("KTLA Los Angeles", "KTLA", "KTLAH"); all("WPIX New York", "WPIX", "CW 11", "CW Pix 11"); all("WGN Chicago", "WGN"); all("MeteoMedia", "Meteo Media")
        all("Much", "Much Music", "MuchMusic"); all("Vision TV", "Vision"); all("Prise 2", "Prise2"); all("CMTV", "CM TV - TV Correio da Manh", "CM TV"); all("The TV NRI", "Thetvnri"); all("Ajj Di Awaz TV", "Ajjdiawaz TV"); all("MAVTV", "Mav TV"); all("KUSI San Diego", "San Diego, CA KUSI"); all("ET", "Entertainment Tonight")
        for (n in 1..3) all("C-SPAN $n", "CSPAN $n"); all("C-SPAN", "CSPAN"); all("La Rosa de Guadalupe"); all("Untold Stories of the ER"); all("PokerGO"); all("NICK en Español"); all("Nick Jr. en Español"); all("INSP"); all("FYI"); all("LiveNOW from FOX", "Live Now By Fox"); all("Sundance TV", "Sundance"); all("AccuWeather", "Accu Weather")
    }

    fun channel(raw: String, categoryPlace: String? = null): Parsed {
        Stations.piped(raw)?.let { return Parsed("US", it.name, Quality(), "US:${fold(it.name)}", station = it) }
        val (tag, rest) = splitTag(mend(raw))
        val place = tag?.takeIf { it != Places.ANY } ?: categoryPlace ?: tag
        val (text, q) = strip(rest)
        if (place == "CA" && isCode(text)) return Parsed(place, text.uppercase(Locale.ROOT), q, "$place:${fold(text)}")
        if (place == "US" || place == "CA" && '(' in text) Stations.read(text)?.takeIf { place == "US" || it.call.isNotEmpty() }?.let { return Parsed(place, it.name, q, "$place:${fold(it.name)}", station = it) }
        var name = canonical(text.ifEmpty { tidy(rest) }, place)
        // "TSN 4K" and "Sportsnet 4K" are their own event channels, not a better copy of one numbered feed.
        if (q.height >= 2160 && fold(name) in bareSports) name += " 4K"
        val shown = if (known[fold(name)] == name) name else pretty(if (name.none { it.isUpperCase() } || name.startsWith("bein", true)) name.uppercase(Locale.ROOT) else name).replace(bein, "beIN Sports").replace(decade, "$1s").replace(doctor, "Dr.")
        val key = "${place ?: Places.ANY}:${fold(shown)}"
        // "The Walking Dead" keeps its The; copies written without it are still the same channel.
        val full = if (text.startsWith("the ", true) && !shown.startsWith("the ", true) && known[fold(shown)] == null && Lineup.rank(key) == Lineup.UNKNOWN) "The $shown" + (if (text.endsWith(" channel", true) && !shown.endsWith(" channel", true)) " Channel" else "") else shown
        return Parsed(place, full, q, key)
    }

    // ---- Times inside names ----

    private val zoned = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*([AaPp])\\.?[Mm]\\.?\\s*\\(?(ET|EST|EDT|CT|CST|CDT|MT|MST|MDT|PT|PST|PDT|AT|AST|ADT|UK|GMT|BST)\\b\\)?")
    private val zoneOf = mapOf("E" to "America/Toronto", "C" to "America/Chicago", "M" to "America/Denver", "P" to "America/Los_Angeles", "A" to "America/Halifax")

    /** Rewrites times that name their zone ("7:00 PM ET") into the viewer's own time ("8:00 PM"). */
    fun localTimes(text: String, zone: ZoneId, now: ZonedDateTime = ZonedDateTime.now(zone)): String = zoned.replace(text) { m ->
        val (h, min, half, z) = m.destructured
        val hour = h.toInt()
        if (hour !in 1..12) return@replace m.value
        val from = ZoneId.of(if (z.uppercase() in setOf("UK", "GMT", "BST")) "Europe/London" else zoneOf.getValue(z.take(1).uppercase()))
        val at = now.withZoneSameInstant(from).with(LocalTime.of(hour % 12 + if (half.lowercase() == "p") 12 else 0, min.ifEmpty { "0" }.toInt()))
        at.withZoneSameInstant(zone).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    }

    // ---- Movies and shows ----

    /** "- 2026 CAM", "(2026) HDTS V2", "-TS- 2026": somebody pointed a camera at a cinema screen. */
    private const val CAMERA = "(?:HD ?)?(?:CAM(?:RIP)?|Cam|TS|TC|TELESYNC)"
    private val cameraLast = Regex("((?:19|20)\\d{2}[)\\]]?)\\s+$CAMERA(?:\\s+V\\d)?\\s*$")
    private val cameraFirst = Regex("\\s+-?\\s?$CAMERA\\s?-\\s*(?=(?:19|20)\\d{2}\\b)")
    private val subsLast = Regex("((?:19|20)\\d{2}[)\\]]?)\\s+E?-?SUBS?\\s*$")
    fun filmedInCinema(raw: String) = cameraLast.containsMatchIn(raw) || cameraFirst.containsMatchIn(raw)
    private val yearInBrackets = Regex("[(\\[]\\s*[-–]?\\s*((?:19|20)\\d{2})(?:\\s*[-–]\\s*(?:\\d{4})?)?\\s*[)\\]]+")
    private val yearAtEnd = Regex("(?<=\\S)\\s*[-–,]?\\s+((?:19|20)\\d{2})$")
    private val noteInBrackets = Regex("[(\\[][^)\\]]*(?:sub|dub|audio|multi|vost|lang|imax|extended|uncut|remaster|hindi|english|bluray|web|cam)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    /** Which service or region a copy came from, written in front ("NF - ", "NRC - "): not part of the title. */
    private val from = Regex("^\\s*(?:NRC|NF|DS|DST|DSTV|HBO|AP|AZ|AMZ|MX|VP|TB|ATV|DSNP|PRIME)\\s-\\s*")
    private val loud = Regex("^\\s*(?:8K|4K|UHD|FHD|HD)\\s+(?=\\S)", RegexOption.IGNORE_CASE)
    private val spoken = Regex("(?:_+|-{1,2})(?:eng|msub|sub|multi)\\s*$", RegexOption.IGNORE_CASE)
    private val fromAtEnd = Regex("\\)?\\s+(?:NF|AMZ|VP|MX|TB|DSNP|ATV|Multi)\\s*$")
    private val releaseYear = Regex("^(.+?)\\.((?:19|20)\\d{2})(?:\\.(?:19|20)\\d{2})?(?:\\.(?!\\d{2}\\.\\d{2}).*)?$")
    private val releaseTail = Regex("\\.(?:2160p|1080p|720p|WEB|BluRay|HDTV)\\b.*$", RegexOption.IGNORE_CASE)
    private val dayFirst = Regex("[\\s.]*(\\d{2})\\.(\\d{2})\\.((?:20)?\\d{2})\\.?$")
    private val yearFirst = Regex("[\\s.]*(20\\d{2})\\.(\\d{2})\\.(\\d{2})\\.?$")
    private val collection = Regex("\\s-\\s.*\\bCollection$")
    private val subbed = Regex("(?:\\s-)?\\s+(?:SUB|SUBBED|DUBBED|[eE]-?[sS][uU][bB][sS]?|[mM][sS][uU][bB][sS]?)$")
    private val initials = Regex("(?:^|[ ,])(?:\\p{L}\\.){1,}\\p{L}$")
    private val ripped = Regex("^(.+?\\s(?:19|20)\\d{2})\\s(?:2160p|1080p|720p)\\b.*$")
    private val shoutedTail = Regex("(?<=[)\\]])\\s+[A-Z]{3,}(?: [A-Z]{3,})+$")
    private val wweRaw = Regex("\\bWWE\\W+(?:Monday\\W+Night\\W+)?RAW\\b", RegexOption.IGNORE_CASE)
    private val leans = setOf("of", "to", "in", "class", "summer", "year")
    private val longDate = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    private fun dated(y: Int, m: Int, d: Int) = runCatching { java.time.LocalDate.of(if (y < 100) 2000 + y else y, m, d).format(longDate) }.getOrNull()

    fun title(raw: String, categoryPlace: String? = null): Parsed {
        var place: String? = null; var rest0 = mend(raw)
        for (n in 0 until 3) {
            val before = rest0
            if ('-' in rest0) from.find(rest0)?.let { if (it.value.startsWith("NRC") && place == null) place = "SC"; rest0 = rest0.substring(it.range.last + 1) }
            val (tag, r) = splitTag(rest0)
            if (tag != null && place == null) place = tag
            rest0 = r
            // A quality word between two tags ("EN -4K EN -4K Rumble") must not hide the second tag; the last one still counts as a claim.
            if (n < 2) loud.find(rest0)?.let { m -> val after = rest0.substring(m.range.last + 1); if (splitTag(after).first != null) rest0 = after }
            if (rest0 == before) break
        }
        if ('_' in rest0 || '-' in rest0) rest0 = rest0.replace(spoken, "")
        if (rest0.lastOrNull()?.isLetter() == true) rest0 = fromAtEnd.replace(rest0) { if (it.value.startsWith(")") && '(' in rest0) ")" else "" }
        var year = 0; var said = ""
        if ('.' in rest0) {
            val date = yearFirst.find(rest0)?.let { m -> val (y, mo, d) = m.destructured; dated(y.toInt(), mo.toInt(), d.toInt())?.let { it to m.range.first } }
                ?: dayFirst.find(rest0)?.let { m -> val (d, mo, y) = m.destructured; dated(y.toInt(), mo.toInt(), d.toInt())?.let { it to m.range.first } }
            if (date != null) { said = " – ${date.first}"; rest0 = rest0.substring(0, date.second) }
            if (' ' !in rest0.trim()) {
                if (date == null) releaseYear.find(rest0.trim())?.let { m -> year = m.groupValues[2].toInt(); rest0 = m.groupValues[1] }
                rest0 = rest0.replace(releaseTail, "").replace('.', ' ')
            }
        }
        if (rest0.lastOrNull()?.isDigit() != true) rest0 = rest0.replace(ripped, "$1").replace(subsLast, "$1")
        if (rest0.lastOrNull()?.isLetter() == true || rest0.getOrNull(rest0.length - 2) == 'V') rest0 = rest0.replace(cameraLast, "$1")
        if ('-' in rest0) rest0 = rest0.replace(cameraFirst, " - ")
        val brackets = '(' in rest0 || '[' in rest0
        if (brackets) rest0 = rest0.replace(shoutedTail, "")
        var rest = if (brackets) noteInBrackets.replace(rest0, " ") else rest0
        if (brackets) yearInBrackets.findAll(rest).lastOrNull()?.let { m -> year = m.groupValues[1].toInt(); rest = rest.substring(0, m.range.first) + " " + rest.substring(m.range.last + 1).let { if (collection.containsMatchIn(" $it")) "" else it } }
        var (text, q) = strip(rest)
        if (text.isNotEmpty() && text.last().isDigit()) yearAtEnd.find(text)?.let { m ->
            val y = m.groupValues[1].toInt(); val left = tidy(text.removeRange(m.range))
            if (year == 0 || y == year && left.substringAfterLast(' ').lowercase() !in leans) { year = y; text = left }
        }
        text = text.ifEmpty { tidy(rest0) }.replace(subbed, "")
        if (wweRaw.containsMatchIn(rest0)) text = text.replaceFirst("WWE", "WWE Raw") // here RAW is the show, not a quality
        if (initials.containsMatchIn(text)) text += "."
        if (" :" in text) text = text.replace(looseColon, ":")
        val shown = (if (text.any { it.isLowerCase() }) text else pretty(text)) + said
        return Parsed(place ?: categoryPlace, shown, q, fold(shown).ifEmpty { raw.trim() }, year)
    }

    // ---- Categories ----

    /** A category without its tag, ornaments, quality words and "B" copies: "|EN| ✪ KIDS 4K" → "Kids". */
    private val adultWords = Regex("\\bxxx\\b|\\badults?\\b|\\bporn|^\\s*\\+?18", RegexOption.IGNORE_CASE)
    private val quebecWord = Regex("qu[eé]bec", RegexOption.IGNORE_CASE)
    private val multiWord = Regex("\\bMULTI\\b")
    private val categoryNoise = Regex("\\bMULTI[- ]?SUBS?\\b|\\bMULTI\\b|^ORIGINAL\\b|\\bch(annels?|aines)?\\b", RegexOption.IGNORE_CASE)
    private val copyLetter = Regex("\\s[A-B]$")

    fun category(raw: String): Parsed {
        val (tag, rest) = splitTag(raw)
        val adult = adultWords.containsMatchIn(raw)
        val (text, q) = strip(rest)
        val place = when {
            adult -> Places.ADULT
            tag == "CA" && quebecWord.containsMatchIn(text) -> Places.QUEBEC
            tag == null && multiWord.containsMatchIn(text) -> Places.ANY
            else -> tag
        }
        val name = tidy(text.replace(categoryNoise, " ").replace(copyLetter, "").replace(spaces, " "))
        val shown = pretty(name).ifEmpty { if (q.height >= 2160) "4K" else "General" }
        return Parsed(place, shown, q, fold(shown))
    }

    // ---- Reading case ----

    private val keepUpper = setOf(
        "ABC", "AMC", "AMI", "APTN", "BBC", "BET", "BNN", "BTN", "CBC", "CBS", "CFL", "CHL", "CMT", "CNBC", "CNN", "CP24", "CTV", "DAZN", "DTV", "EPL",
        "ESPN", "EFL", "FIFA", "FX", "FXX", "HBO", "HGTV", "ICI", "IFC", "IPL", "ITV", "LCN", "MLB", "MLS", "MMA", "MTV", "NBA", "NBC", "NCAA", "NESN", "NFL",
        "NHL", "NTV", "OHL", "OMNI", "OLN", "OWN", "PBS", "PGA", "PPV", "PTC", "QMJHL", "RDS", "RDI", "RTE", "SEC", "SNY", "TBS", "TCM", "TFO", "TLC", "TMZ", "TNA",
        "TNT", "TSN", "TVA", "TVO", "UEFA", "UFC", "USA", "UK", "US", "VH1", "WHL", "WNBA", "WWE", "WFN", "YES", "YTV", "ZDF", "AXN", "AHL", "NRL", "AFL", "F1", "WWII", "II", "III", "IV",
        "CPAC", "AXS", "ACC", "MGM", "DW", "NY", "AHC", "KTLA", "WPIX", "WGN", "TLN", "GSN", "CGTN", "HLN", "HPITV", "TMN", "WBZ", "NCAAB", "NCAAF", "NCAAM", "NCAAW", "UHL", "CBN", "PEI", "BC", "UEFA", "ATP", "WTA", "PTT", "WRC", "IMSA", "NASCAR", "FA", "EFL", "NPC", "DP", "JJ", "BTN+", "ABCD", "HT",
        "CSPAN", "NYPD", "XITE", "EWTN", "GMA", "ANC", "TVI", "KUSI", "TUDN", "AEW", "TV", "DIY", "BBQ", "FBI", "CSI", "NCIS", "LA", "LOL", "UEFA", "ECB", "PDC",
    )
    private val small = setOf("of", "the", "and", "in", "on", "at", "to", "for", "vs", "a", "an", "de", "la", "le", "du", "et")
    private val special = mapOf(
        "BEIN" to "beIN", "TV5" to "TV5", "TVONE" to "TV One", "CITYTV" to "Citytv", "PPV" to "PPV", "VS" to "vs", "AM" to "AM", "PM" to "PM", "MCTV" to "MCTV",
        "ORIGENAL" to "Originals", "ORIGENALS" to "Originals", "HBOX" to "HBO", "MOVIS" to "Movies", "HOCKY" to "Hockey", "FOOTBBALL" to "Football", "DRAME" to "Drama",
        "CNNI" to "CNNI", "JR" to "Jr", "ST" to "St", "FT" to "Ft", "HPITV" to "HPItv", "FANDUAL" to "FanDuel", "DRAFTKINGS" to "DraftKings", "TRUTV" to "truTV", "HBOMAX" to "HBO Max", "MILB" to "MiLB", "REDZONE" to "RedZone", "NEWSNATION" to "NewsNation", "ACCUWEATHER" to "AccuWeather", "WEATHERNATION" to "WeatherNation", "ESPNEWS" to "ESPNews", "FANDUEL" to "FanDuel", "POKERGO" to "PokerGO", "TOONAVISION" to "Toon-A-Vision", "NASCAR" to "NASCAR", "QMJH" to "QMJHL", "ISTORY" to "History", "SOCAL" to "SoCal", "FILMRISE" to "FilmRise",
        "FIMRISE" to "FilmRise", "BLOOBMERG" to "Bloomberg", "CINEMAATIC" to "Cinematic", "SJARK" to "Shark", "THRILLHER" to "Thriller", "ALVINN" to "Alvin", "WIGNS" to "Wings",
    )

    /** Reads any name as words: ornaments gone, shouting calmed, quality words dropped. */
    fun words(s: String): String { val t = strip(s).first; return pretty(t.ifEmpty { tidy(s) }) }

    /** Providers shout. "SPORTSNET ONTARIO" → "Sportsnet Ontario", "ESPN NEWS" → "ESPN News"; mixed case is left alone. */
    fun pretty(s: String): String {
        val words = s.split(' ').filter { it.isNotEmpty() }
        val shouting = words.count { w -> w.any(Char::isLetter) && w == w.uppercase() } * 2 >= words.size
        return words.mapIndexed { i, w -> if (w == "A" && i > 0 && words[i - 1].lowercase() in lettered) w else prettyWord(w, i == 0, shouting) }.joinToString(" ")
    }

    private val lettered = setOf("serie", "ligue", "league", "group", "division", "liga", "series", "class")
    private val dotted = Regex("(?:\\p{L}\\.)+\\p{L}(?:'S)?")
    private val callSign = Regex("[CKW][A-Z]{2,3}(?:-[A-Z0-9]{1,3})?")

    private fun prettyWord(w: String, first: Boolean, shouting: Boolean): String {
        val up = w.uppercase(Locale.ROOT)
        val core = up.trim('(', ')', '+', '.', ',', ':', '!', '\'', '-')
        special[core]?.let { return up.replace(core, it) }
        if (core in keepUpper && (shouting || w == up)) return up
        if (w != up || core.none { it.isLetter() }) return w
        if ('&' in core && core.length <= 4 || w[0] == '(' && (callSign.matches(core) || core.length <= 3) || dotted.matches(core) && core.length > 2) return up
        if (!shouting) return w
        if (w.contains('-') || w.contains('/')) {
            val sep = if (w.contains('-')) '-' else '/'
            return w.split(sep).joinToString(sep.toString()) { prettyWord(it, true, true) }
        }
        if (core.any { it.isDigit() } || core.none { it in "AEIOUYÉÈÀÎÔÜÖÄ" } && core.length <= 5 && core.all { it.code < 0x250 }) return w
        val low = w.lowercase(Locale.ROOT)
        if (!first && low in small) return low
        val at = low.indexOfFirst { it.isLetter() }
        return low.substring(0, at) + low[at].titlecase(Locale.ROOT) + low.substring(at + 1)
    }
}
