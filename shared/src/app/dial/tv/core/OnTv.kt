package app.dial.tv.core

/** Reads the title of a guide entry: which film or show it means, or that it names none. */
object OnTv {
    private val lead = Regex("^\\s*(?:live|new|movie|late movie|film|cinema|premiere)\\s*[:|-]\\s*", RegexOption.IGNORE_CASE)
    private val tail = Regex("\\s*(?:\\((?:new|live|repeat|r|hd)\\)|\\s(?:NEW|LIVE))\\s*$")
    private val year = Regex("\\s*[(\\[]((?:19|20)\\d{2})[)\\]]\\s*$")
    private val inAbout = Regex("\\(((?:19|20)\\d{2})\\)")
    /** Titles that name no particular programme, and church programmes that share a name with a well-known show. */
    private val unnamed = Regex("paid prog|infomercial|to be announced|\\btba\\b|no (information|programme|program|data)|programming|sign ?off|off ?air|\\bnews(cast)?\\b|weather|^(movie|film|sports?|various)$|^(tomorrow'?s world|turning point.*|in touch.*|it is written|amazing facts.*|hour of power|key of david|day of discovery|daily mass|sunday mass)$|teleshopping|\\bvs?\\.? | at .+ at ", RegexOption.IGNORE_CASE)
    private val film = Regex("^\\s*(?:late )?(?:movie|film|cinema)\\s*[:|-]", RegexOption.IGNORE_CASE)

    /** "Movie: Dune (2021)" → "Dune", 2021. */
    fun read(title: String): Pair<String, Int> {
        var s = Names.plain(title).replace(lead, "").replace(tail, "")
        val y = year.find(s)?.also { s = s.substring(0, it.range.first) }?.groupValues?.get(1)?.toInt() ?: 0
        return s.trim() to y
    }
    fun yearIn(about: String): Int = inAbout.find(about)?.groupValues?.get(1)?.toInt() ?: 0
    fun saysFilm(title: String) = film.containsMatchIn(title)
    fun named(title: String) = !unnamed.containsMatchIn(title)
}
