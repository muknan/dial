package app.dial.tv.core

import java.time.LocalDate

/** Which shelf a movie category becomes, and where it stands. */
object Shelves {
    /** English and "any language" copies of a shelf are one shelf, and so are "New Release" and "New Releases". */
    fun id(p: Parsed) = "${if (p.place == "EN") Places.ANY else p.place}:${p.key.removeSuffix("s")}"

    private val yearIn = Regex("20\\d\\d")
    private val shelfGroups = listOf("new release|latest|box office", "christmas|xmas", "20\\d\\d", "netflix", "amazon|prime", "disney", "apple", "hbo|\\bmax\\b|crave", "hulu|paramount|peacock",
        "action", "comedy", "thriller|crime|myster", "drama", "horror", "sci", "romance", "kids|animat|family|cartoon", "docu").map { Regex(it, RegexOption.IGNORE_CASE) }
    /** Shelves for viewers in other countries stay, at the end. */
    private val foreign = Regex("nordic|dansk|danish|swed|norw|finn|suomi|turk|tabii|viaplay|south africa|showmax|arab|polsk|polish|german|deutsch|dutch|greek|albania|ex-?yu|balkan|roman|hungar|czech|israel|persian|somali", RegexOption.IGNORE_CASE)
    fun rank(name: String): Int {
        if (name.contains("replay", true)) return 999
        if (elsewhere(name)) return 700
        val i = shelfGroups.indexOfFirst { it.containsMatchIn(name) }
        val today = LocalDate.now()
        return when {
            i == 1 -> if (today.monthValue == 12) 10 else 998
            i == 2 -> 20 + (today.year - yearIn.findAll(name).maxOf { it.value.toInt() }).coerceIn(0, 40)
            i < 0 -> 500
            else -> i * 100 / 10 + if (i == 0) 0 else 60
        }
    }
    fun elsewhere(name: String) = foreign.containsMatchIn(name)
}

/** Whether a guide entry is a game being played, not a programme about one. */
object Games {
    private val i = RegexOption.IGNORE_CASE
    private val pair = Regex("\\S (vs?\\.?|@|at) \\S", i)
    private val sport = Regex("\\b(hockey|basketball|football|baseball|soccer|curling|tennis|golf|rugby|cricket|lacrosse|volleyball)\\s*$", i)
    private val meet = Regex("\\b(grand prix|qualifying|playoffs?|semi-?finals?|quarter-?finals?|world (cup|juniors|championships?)|ufc (\\d+|fight night)|wwe (raw|smackdown)|pga tour|monday night raw|smackdown|stanley cup|super bowl|grey cup|brier|scotties)\\b", i)
    private val notGame = Regex("sportscentre|central\\b|highlights?|classics?|replay|tonight|talk|\\bshow\\b|rewind|best of|countdown|recap|poker|pre-?game|post-?game|magazine|documentary|season in review|preview|encore", i)
    fun isOne(title: String) = (pair.containsMatchIn(title) || sport.containsMatchIn(title) || meet.containsMatchIn(title)) && !notGame.containsMatchIn(title)
}
