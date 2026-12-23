package app.dial.tv.core

import java.io.BufferedReader

/**
 * The right logo for a channel. Providers put one stand-in picture (a company's logo, a flag) on hundreds of channels,
 * so a public logo collection is asked first, by name, and a provider's picture counts only when it isn't shared around.
 */
object Logos {
    private const val AT = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/"
    var source: () -> BufferedReader? = { null }
        set(v) { field = v; loaded = null }
    @Volatile private var loaded: Map<String, String>? = null
    private val paths: Map<String, String> get() = loaded ?: synchronized(this) {
        loaded ?: HashMap<String, String>(4096).also { m -> source()?.useLines { l -> for (x in l) { val at = x.indexOf('|'); if (at > 0) m[x.substring(0, at)] = x.substring(at + 1) } }; loaded = m }
    }

    private fun at(place: String, key: String): String? = paths["$place:$key"]?.let { "$AT$it.png" }
    private fun anywhere(place: String, key: String): String? = at(place, key) ?: at("CA", key) ?: at("US", key) ?: at("UK", key)

    /** Names that the collection files under another one. */
    private val other = mapOf(
        "bbc1" to "bbcone", "bbc2" to "bbctwo", "bbc3" to "bbcthree", "bbc4" to "bbcfour", "e" to "eentertainment", "own" to "oprahwinfreynetwork", "ztele" to "z", "discovery" to "discoverychannel", "espnnews" to "espnews", "fxmovies" to "fxmmoviechannel", "hallmarkmoviesmysteries" to "hallmarkmystery",
        "cbchalifax" to "call:cbht", "CA:ntv" to "ntvcjondt", "crimeplusinvestigation" to "crimeandinvestigation", "daystartv" to "daystar", "hopetv" to "hopechannel", "actionchannel" to "action", "cbcnews" to "cbcnewsnetwork", "fs1" to "foxsports1", "fs2" to "foxsports2", "sportsnet1" to "sportsnetone", "weather" to "theweathernetwork", "golf" to "golfchannel", "disney" to "disneychannel",
        "ctvdrama" to "ctvdramachannel", "ctvcomedy" to "ctvcomedychannel", "ctvscifi" to "ctvscifichannel", "ctvnature" to "ctvnaturechannel", "ctvwild" to "ctvwildchannel", "ctvlife" to "ctvlifechannel", "ctvspeed" to "ctvspeedchannel",
        "nflredzone" to "nflredzone", "cinepop" to "cinepop", "superecran" to "superecran1", "superchannelfuse" to "superchannelfusetv", "superchannelheartandhome" to "superchannelheartandhome", "superchannelvault" to "superchannelthevault",
        "bbcworldnews" to "bbcnews", "tcm" to "tcmmovies", "icirdi" to "icirdi", "rdi" to "icirdi", "familyjr" to "familyjr", "family" to "family", "history" to "historychannel", "history2" to "historychannel2", "crimeandinvestigation" to "crimeandinvestigation",
        "nickelodeon" to "nickelodeon", "lifetimemovies" to "lifetimemovienetwork", "hallmark" to "hallmarkchannel", "espnacc" to "accnetwork", "espnsec" to "secnetwork", "commonwealth" to "cbn", "animalplanet" to "animalplanet", "mlbextrainnings" to "mlbextrainnings",
    )

    /** Brands whose regional feeds and numbered slots carry the same logo. Longest first. */
    private val families = listOf(
        "Global" to "global", "CTV 2" to "ctv2", "CTV" to "ctv", "CBC" to "cbc", "Citytv" to "citytv", "OMNI" to "omnitelevision", "TVA Sports" to "tvasports", "TVA" to "tva", "ICI" to "icitele", "Sportsnet+" to "sportsnetsnnowplus", "Sportsnet" to "sportsnet",
        "TSN" to "tsn", "RDS" to "rds", "Crave" to "crave", "Super Channel" to "superchannel", "Super Écran" to "superecran1", "Super Ecran" to "superecran1", "YTV" to "ytv", "Showcase" to "showcase", "CP24" to "cp24", "CPAC" to "cpac", "BNN" to "bnnbloomberg",
        "NHL Centre Ice" to "nhlcentreice", "NBA TV" to "nbatv", "NBA League Pass" to "nbaleaguepass", "NFL Game Pass" to "nflgamepass",         "NBA" to "nbatv", "NHL" to "nhlnetwork", "MLB" to "mlbnetwork", "Big Ten+" to "bigtennetwork", "BTN" to "btn", "Tennis Channel" to "tennischannel", "FanDuel" to "fanduelsportsnetwork", "CHCH" to "chch", "Family" to "family", "Paramount+" to "paramountplus", "Disney+" to "disneyplus", "NBC Sports" to "nbcsports",
        "NFL RedZone" to "nflredzone", "NFL" to "nfl", "MLB Extra Innings" to "mlbextrainnings", "DAZN" to "dazn",
        "ESPN+" to "espnplus", "ESPN" to "espn", "Fox Sports" to "foxsports", "Fox News" to "foxnews", "Fox Business" to "foxbusiness", "beIN Sports" to "beinsports", "HBO Max" to "hbomax", "HBO" to "hbo", "Cinemax" to "cinemax", "Showtime" to "showtime", "Starz" to "starz",
        "Sky Sports" to "skysports", "TNT Sports" to "tntsports1", "Paramount Network" to "paramountnetwork", "Hallmark Channel" to "hallmarkchannel", "Telemundo" to "telemundo", "Univision" to "univision", "CNN" to "cnn", "MSNBC" to "msnbc", "CNBC" to "cnbc",
        "CBS News" to "cbsnews", "ABC News" to "abcnews", "NBC News" to "nbcnews", "BBC News" to "bbcnews", "ABC" to "abc", "CBS" to "cbs", "NBC" to "nbc", "Fox" to "fox", "PBS Kids" to "pbskids", "PBS" to "pbs", "CW" to "cw", "MyTV" to "mynetworktv", "Ion" to "ion",
        "Cartoon Network" to "cartoonnetwork", "Disney XD" to "disneyxd", "Disney Jr" to "disneyjunior", "Disney" to "disneychannel", "Discovery" to "discoverychannel", "AMC" to "amc", "Stingray" to "stingraymusic",
    ).sortedByDescending { it.first.length }

    /** American stations that Canadian cable carries under their own name. */
    private val called = mapOf("ktlalosangeles" to "ktla", "wpixnewyork" to "wpix", "wgnchicago" to "wgn", "cbsboston" to "wbz")
    private val brackets = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
    private val sides = Regex("\\b(east|west|hd|canada|english|french|toronto|alternate)\\b", RegexOption.IGNORE_CASE)

    /** A logo made for exactly this channel, or "". */
    fun exact(name: String, place: String, station: Station? = null): String {
        if (paths.isEmpty()) return ""
        if (station != null) return (if (station.main && station.call.isNotEmpty()) at(place, "call:" + station.call.lowercase()) else null).orEmpty()
        for (t in listOf(name, name.replace(brackets, " "), name.replace(brackets, " ").replace(sides, " ")).distinct()) {
            val k = Names.fold(t)
            if (k.length < 2 && k !in other) continue
            ((other["$place:$k"] ?: other[k])?.let { anywhere(place, it) } ?: anywhere(place, k) ?: at(place, k + "channel") ?: at(place, k + "network") ?: at(place, k + "tv") ?: at(place, "the$k") ?: (if (k.startsWith("the")) anywhere(place, k.drop(3)) ?: at(place, k.drop(3) + "channel") else null)
                ?: if (k.endsWith("tv")) at(place, k.dropLast(2)) else if (k.endsWith("network") || k.endsWith("channel")) at(place, k.dropLast(7)) else null)?.let { return it }
        }
        return ""
    }

    /** The brand's own logo, for a regional feed or a numbered slot of it. */
    fun family(name: String, place: String, station: Station? = null): String {
        called[Names.fold(name)]?.let { at("US", "call:$it")?.let { u -> return u } }
        val n = station?.network ?: name
        for ((brand, k) in families) if (n.startsWith(brand, true) && (n.length == brand.length || !n[brand.length].isLetter())) return anywhere(place, k).orEmpty()
        return ""
    }

    private val flag = Regex("flag|(^|[/_-])(canada|usa|uk|england|quebec|united[-_ ](states|kingdom))([-_]?\\d*)\\.(png|jpe?g|svg|webp)", RegexOption.IGNORE_CASE)

    /** The provider's pictures that can't be trusted: flags, and any picture worn by three or more different brands. */
    fun standIns(used: Sequence<Pair<String, String>>): Set<String> {
        val by = HashMap<String, HashSet<String>>()
        for ((url, name) in used) if (url.isNotBlank()) by.getOrPut(url) { HashSet(4) }.let { if (it.size < 3) it += Names.fold(if (name.endsWith(')')) name.substringAfterLast('(') else name.substringBefore(' ')).trimEnd { c -> c.isDigit() } }
        return by.filter { (url, brands) -> brands.size >= 3 || flag.containsMatchIn(url.substringAfterLast("://").substringBefore('?')) }.keys
    }
}
