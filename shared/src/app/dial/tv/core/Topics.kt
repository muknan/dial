package app.dial.tv.core

import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** The dozen groups every provider category folds into, in the order they're listed. */
enum class Topic(val label: String) {
    LOCAL("Local stations"),
    SPORTS("Sports"),
    EVENTS("Live events"),
    NEWS("News"),
    ENTERTAINMENT("Entertainment"),
    MOVIES("Movie channels"),
    KIDS("Kids"),
    DOCS("Documentaries"),
    MUSIC("Music"),
    FAITH("Faith"),
    LOOPS("24/7 shows"),
    ADULT("Adult");

    companion object {
        private val i = RegexOption.IGNORE_CASE
        private val events = Regex("\\bppv\\b|\\bevents?\\b|evenment|\\breplays?\\b|pay per view|daily updated|friendlies", i)
        private val loops = Regex("24 ?[/hx] ?7|24h|best actors|top movies|series 24", i)
        /** "CTV Sudbury", "Citytv Toronto": a network and a town. */
        private val city = Regex("^(CBC|CTV 2|CTV|Global|Citytv|TVA|ICI|Noovo|Rogers TV|Rogers|CHCH|CHEK|NTV|TVO|Eastlink)(?= |$)(?! (drama|comedy|sci|nature|wild|life|speed|sports?|news|rdi|artv|east|west|ppv|fireplace|explora)\\b)", i)
        private val local = Regex("\\blocals?\\b", i)
        private val sports = Regex(
            "sports?\\b|\\bsn ?(1|one|360|east|west|ontario|pacific|world|now)|tsn|rds\\b|espn|\\b(nhl|nba|nfl|mlb|mls|wnba|milb|ohl|whl|qmjhl|ahl|cfl|chl|ufc|wwe|aew|f1|ncaa\\w*|epl|efl|afl|nrl|pga|btn|sec|ecb|pdc|spfl|uefa|ipl)\\b" +
                "|golf|tennis|cricket|rugby|soccer|football|futbol|hockey|basketball|baseball|boxing|racing|fight|motor|league|liga|ligue|bundesliga|serie a|dazn|bein|eurosport|willow|nesn|msg\\b|yes network|bally|fanduel|fubo|wrestling|darts|dirtvision|outdoor|fishing", i)
        private val news = Regex("news|\\bcnn|msnbc|cnbc|bloomberg|\\bbnn|cp ?24|weather|c-?span|newsmax|al jazeera|\\bcpac\\b|infos?\\b|\\brdi\\b|\\blcn\\b|newsworld|aaj tak|ndtv|republic", i)
        private val rdsInfo = Regex("\\brds\\s*infos?\\b", i) // sports news, in French
        private val kids = Regex("kids?z?\\b|cartoon|junior|\\bjr\\b|disney (channel|xd|jr)|nick(elodeon|toons| jr)?\\b|treehouse|\\bytv\\b|teletoon|boomerang|babytv|baby tv|family (jr|channel)|jeunesse|pbs kids|cbeebies|cbbc|pogo|toon", i)
        private val docs = Regex("docu|\\bdoc\\b|discovery|nat(ional)? ?geo|history|animal planet|science|smithsonian|investigation|crime|curiosity|decouverte|love nature|bbc earth|\\boasis\\b|cottage life", i)
        private val movies = Regex("movies?|cinema|\\bcine|box office|\\bhbo|showtime|starz|cinemax|\\btcm\\b|\\bamc\\b|hallmark|crave|super channel|hollywood suite|\\bmgm|silver screen|film", i)
        private val music = Regex("music|musique|\\bmtv\\b|\\bvh1\\b|\\bcmt\\b|stingray|vevo|radio|songs|\\bmuch\\b", i)
        private val faith = Regex("faith|church|gospel|\\bewtn\\b|daystar|islam|quran|qawwali|naat|vision tv|salt ?(&|and|\\+) ?light|miracle|religio", i)

        // The same few hundred category and channel names come up thousands of times.
        private val known = ConcurrentHashMap<String, Optional<Topic>>()
        private fun match(s: String): Topic? = known.getOrPut(s) { if (known.size > 20_000) known.clear(); Optional.ofNullable(read(s)) }.orElse(null)

        private fun read(s: String): Topic? = when {
            loops.containsMatchIn(s) -> LOOPS
            events.containsMatchIn(s) -> EVENTS
            local.containsMatchIn(s) -> LOCAL
            kids.containsMatchIn(s) -> KIDS
            rdsInfo.containsMatchIn(s) -> SPORTS
            news.containsMatchIn(s) -> NEWS
            sports.containsMatchIn(s) -> SPORTS
            faith.containsMatchIn(s) -> FAITH
            docs.containsMatchIn(s) -> DOCS
            movies.containsMatchIn(s) -> MOVIES
            music.containsMatchIn(s) -> MUSIC
            else -> null
        }

        private val mainFeed = Regex("^(ABC|CBS|NBC|Fox|PBS|CW)( East| West)?$", i)
        private val specialty = Regex("^CTV (life|drama|comedy|sci|nature|wild|speed)", i)
        private val nationalNews = Regex("^(CBC News Network|CTV News|CP ?24|Global News.*|(Global|CTV|CBC|Citytv) .*\\bnews)$", i)
        private val notice = Regex("(originals?|series?|premiere|on-demand) info$", i)
        private val actor = Regex("\\bjr\\.? movies$", i)
        /** Channels that providers keep putting on the wrong shelf. */
        private fun own(s: String): Topic? = when {
            mainFeed.matches(s) || specialty.containsMatchIn(s) || notice.containsMatchIn(s) -> ENTERTAINMENT
            nationalNews.matches(s) -> NEWS
            rdsInfo.containsMatchIn(s) -> SPORTS
            actor.containsMatchIn(s) -> MOVIES
            else -> null
        }

        /** A clear category decides; a vague one ("Canada SD", "Bell Canada") lets the channel's own name decide. */
        fun of(category: String, place: String?, channel: String): Topic {
            if (place == Places.ADULT) return ADULT
            val byCategory = match(category)
            if (byCategory == null || byCategory == LOCAL || byCategory == NEWS || byCategory == KIDS) own(channel)?.let { return it }
            if (byCategory != null) return byCategory
            return match(channel)?.takeIf { it != EVENTS && it != LOOPS } ?: if ((place == "CA" || place == Places.QUEBEC) && city.containsMatchIn(channel)) LOCAL else ENTERTAINMENT
        }
    }
}

/** The order people expect well-known channels in, so a list never opens on a random one. */
object Lineup {
    private val order: Map<String, Int> = run {
        val ca = "CBC Halifax|CTV Atlantic|CTV Atlantic Sydney|Global Halifax|CTV 2 Atlantic|Eastlink|CBC|CTV|Global|Citytv|CTV 2|CHCH|CBC Toronto|CTV Toronto|Global Toronto|Citytv Toronto|NTV|YES TV|OMNI 1|OMNI 2|APTN|TVO|" +
            "TSN 1|TSN 2|TSN 3|TSN 4|TSN 5|Sportsnet East|Sportsnet Ontario|Sportsnet 1|Sportsnet 360|Sportsnet World|Sportsnet West|Sportsnet Pacific|Sportsnet|RDS|RDS 2|RDS Info|TVA Sports|TVA Sports 2|" +
            "TSN 4K|Sportsnet 4K|Golf|NFL Network|NBA TV|MLB Network|WWE|Fight Network|" +
            "CBC News Network|CBC News|CTV News|Global News|CP24|Weather Network|BNN Bloomberg|CNN|CPAC|MSNBC|MS NOW|Fox News|BBC News|BBC World News|CNBC|CNN International|" +
            "Showcase|W Network|Slice|HGTV|Food Network|Flavour Network|Home Network|Bravo|CTV Drama|CTV Comedy|CTV Sci-Fi|CTV Life|CTV Nature|CTV Wild|USA Network|Oxygen|TLC|A&E|AMC|FX|FXX|E!|Much|MTV|DTOUR|DejaView|Lifetime|OWN|Paramount Network|Adult Swim|Rewind|" +
            "Crave 1|Crave 2|Crave 3|Crave 4|HBO 1|HBO 2|HBO|Starz 1|Starz 2|Hollywood Suite 70s|Hollywood Suite 80s|Hollywood Suite 90s|Hollywood Suite 00s|Super Channel Fuse|" +
            "Treehouse|YTV|Family|Family Jr|WildBrainTV|Disney|Disney Jr|Disney XD|Cartoon Network|Teletoon|Boomerang|Nickelodeon|" +
            "Discovery|History|History 2|National Geographic|Nat Geo Wild|Animal Planet|Investigation Discovery|Science|Smithsonian|Love Nature|Cottage Life|BBC Earth"
        val us = "ABC|CBS|NBC|Fox|PBS|CW|WCVB ABC Boston|WBZ CBS Boston|NBC Boston|Fox Boston|ESPN|ESPN 2|ESPNU|ESPN News|Fox Sports 1|Fox Sports 2|FS1|FS2|NFL Network|NFL RedZone|NHL Network|NBA TV|MLB Network|TNT|TBS|TruTV|USA Network|Golf|NESN|" +
            "CNN|Fox News|MSNBC|MS NOW|CNBC|HLN|Newsmax|Bloomberg|Weather|AMC|FX|FXX|Bravo|E!|A&E|TLC|HGTV|Food Network|Paramount Network|Comedy Central|Syfy|Lifetime|Hallmark|HBO|HBO 2|Showtime|Starz|Cinemax|" +
            "Disney|Nickelodeon|Cartoon Network|Discovery|History|National Geographic|Animal Planet"
        val uk = "BBC 1|BBC 2|ITV|ITV 1|Channel 4|Channel 5|ITV 2|ITV 3|ITV 4|BBC 3|BBC 4|Sky Sports Main Event|Sky Sports Premier League|Sky Sports Football|Sky Sports Cricket|Sky Sports Golf|Sky Sports F1|Sky Sports Action|Sky Sports Arena|Sky Sports News|" +
            "TNT Sports 1|TNT Sports 2|TNT Sports 3|TNT Sports 4|Sky News|BBC News|Sky Atlantic|Sky Max|Sky Cinema Premiere"
        buildMap { for ((c, list) in listOf("CA" to ca, "US" to us, "UK" to uk)) list.split('|').forEachIndexed { n, name -> putIfAbsent("$c:${Names.fold(name)}", n) } }
    }

    private val alike = mapOf("theweathernetwork" to "weathernetwork", "golfchannel" to "golf", "disneychannel" to "disney", "hallmarkchannel" to "hallmark")
    const val UNKNOWN = 900
    /** Where a channel belongs in its group; [key] is "place:folded name". */
    fun rank(key: String): Int = order[key] ?: alike[key.substringAfter(':')]?.let { order["${key.substringBefore(':')}:$it"] } ?: UNKNOWN

    private val seasonal = Regex("^(xmas|ambient|atmosphere)\\b| info$", RegexOption.IGNORE_CASE)
    /** Cable codes, "info" boards and fireplaces: kept, but after everything people look for. */
    fun last(name: String) = Names.isCode(name) || seasonal.containsMatchIn(name)

    private val numbered = Regex("^(.*?\\D)\\s*\\d{1,3}$")
    /** Long numbered rows ("MLB Extra Innings 1" to "14") are somewhere to look on game day; they go after the channels with names. */
    fun series(names: List<String>): Set<String> = names.mapNotNull { n -> numbered.find(n)?.let { it.groupValues[1].trim() to n } }.groupBy({ it.first }, { it.second }).filterValues { it.size >= 7 }.values.flatten().toSet()
}
