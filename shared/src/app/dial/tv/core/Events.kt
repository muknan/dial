package app.dial.tv.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** One game or show on an event channel. [starts] is 0 when the provider gives no time; [empty] means nothing to show: a blank slot, or it's over. */
data class Event(val title: String, val slot: String, val empty: Boolean, val starts: Long = 0)

/** Takes event names apart. Every service writes them its own way, with the date, the league and the slot number in a different place. */
object Events {
    private val i = RegexOption.IGNORE_CASE
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val MONTH = "Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec"
    private const val ZONE = "ET|EST|EDT|CT|CST|CDT|MT|MST|MDT|PT|PST|PDT|AT|AST|ADT|UK|GMT|BST"

    private val stamp = Regex("\\(?\\s*(?:start:\\s*)?(2\\d{3})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2})(?::\\d{2})?\\s*\\)?", i)
    private val stop = Regex("\\bstop:\\s*\\S+\\s+\\S+", i)
    private val atDate = Regex("\\s@\\s*($MONTH)[a-z]*\\.?\\s+(\\d{1,2}),?\\s+(\\d{1,2}):(\\d{2})\\s*([AP]M)?\\s*(?:-\\s*([^:]*?))?\\s*(?::\\s*(.*))?$", i)
    private val weekday = Regex("[\\s|/,-]*\\b(Sun|Mon|Tue|Wed|Thu|Fri|Sat)[a-z]*\\.?,?\\s*(?:(\\d{1,2})(?:st|nd|rd|th)?)?\\s*($MONTH)?[a-z]*\\.?\\s*(?:(\\d{1,2})(?:st|nd|rd|th)?)?,?(?:\\s*20\\d\\d)?\\s+(\\d{1,2})[:.](\\d{2})\\s*([AP]M)?\\s*($ZONE)?\\s*$", i)
    private val slashDate = Regex("\\s*-?\\s*\\b(\\d{2})/(\\d{2}) (\\d{2}):(\\d{2})\\s*$")
    private val timeOnly = Regex("\\s*(?:@|-|\\|)?\\s*\\b(\\d{1,2})(?::(\\d{2}))?\\s*([AP])\\.?M\\.?\\s*\\(?($ZONE)?\\)?\\s*$", i)
    private val timeFirst = Regex("^(\\d{1,2})(?::(\\d{2}))?\\s*([AP])M\\s+(?=\\S)", i)
    private val shortSlot = Regex("^\\w{2,8}\\s*\\|\\s*\\d{1,3}\\s*-\\s*\\d{1,2}(?::\\d{2})?[ap]m\\s", i)
    /** "UEFA | 01 - Ajax vs Getafe 8:00 PM": a league, a slot, then a match with its time. */
    private val numberedMatch = Regex("^\\w{2,8}\\s*\\|\\s*\\d{1,3}\\s*-\\s*.+ vs?\\.? .+\\d\\s*[AP]M\\b", i)
    private val dayTime = Regex(":\\s*(\\d{2})/(\\d{2}) (\\d{1,2}):(\\d{2})([ap]m),\\s*(.+)$", i)
    private val slotBefore = Regex("^\\d{1,3}\\s*-\\s*(?=\\d{1,2}(?::\\d{2})?[ap]m\\s)", i)
    private val isoDay = Regex("2\\d{3}-\\d{2}-\\d{2}")
    private val clock = Regex("(\\d{1,2}):(\\d{2})\\s*(?:\\(?(GMT|UTC)\\)?)?", i)

    private val over = Regex("end(ed)?|finished|game replays?|replays?|event ended", i)
    private val noise = Regex("next|live|live now|upcoming|all|today|tonight", i)
    private val nothing = Regex("no (live |scheduled |upcoming )?event|no stream|off ?air|not live|coming soon|no games?|event ended|\\binfo$", i)
    private val service = Regex("PRIME-[A-Z]{2}")
    private val slotThen = Regex("^(.{0,40}?\\b\\D{0,12}\\d{1,4})(?:\\s*HD)?(?:\\s*\\(D\\))?\\s*(?:[:►▶]|\\s-\\s|\\s–\\s)\\s*(.*)$")
    private val slotAlone = Regex("^\\(?([A-Za-z][A-Za-z0-9+.' ]{0,24}?\\s?\\(?[A-Za-z0-9+]*\\s*\\d{1,4})\\)?(?:\\s*HD)?(?:\\s*\\(D\\))?$")
    private val bracketSlot = Regex("^\\(([A-Za-z0-9+ ]{1,16})\\)\\s*(.*)$")
    private val league = Regex("^([\\p{L}0-9][\\p{L}0-9+&.'’/() -]{1,34}?):\\s+(.*\\S\\s(?:vs?\\.?|at|@|-)\\s\\S.*)$", i)
    private val part = Regex("\\b(day|round|ronde|game|match|matchday|week|stage|test|heat|run|leg|final|week)\\s*\\d+$", i)
    private val tail = Regex("\\s+(?:[-_]\\s*)?#\\s?\\d+\\s*$|\\s+\\d{6,}\\s*$|[\\s*]+$")
    private val versus = Regex("\\s(?:vs?\\.?|@|at)\\s", i)
    private val season = Regex("^(.+\\s(?:vs?\\.?|@)\\s.+?)(?:\\s*•[^-]*)?\\s+-\\s+([^-]+?)\\s+20\\d\\d/\\d{2,4}$", i)
    private val before = Regex("^([^:]{3,60}?)\\s+-\\s+(.+\\s(?:vs?\\.?|@)\\s.+)$", i)
    private val twice = Regex("^(.{3,}?)\\s+-\\s+\\1$")
    private val livePrefix = Regex("^\\s*(?:live|new)\\s*[:-]\\s*", i)

    /** True when a name carries a date or an event's layout, whatever category it sits in. */
    fun looksLikeOne(raw: String): Boolean {
        if (':' !in raw && '|' !in raw) return false
        return stamp.containsMatchIn(raw) || atDate.containsMatchIn(raw) || weekday.containsMatchIn(raw) || slashDate.containsMatchIn(raw) || shortSlot.containsMatchIn(raw) || numberedMatch.containsMatchIn(raw) || dayTime.containsMatchIn(raw) || (raw.startsWith("Next |") || raw.startsWith("Live |") || raw.startsWith("End |"))
    }

    /** ":SEC+ 92", "FLSP 243:" or "AFL TV: No scheduled event": a slot with nothing in it. */
    fun blank(raw: String): Boolean { val s = raw.trim(); return s.startsWith(":") || s.endsWith(":") || vacant.containsMatchIn(s) }
    private val vacant = Regex("no (?:live |scheduled |upcoming )?event\\b", i)

    private fun homeOf(place: String?): ZoneId = ZoneId.of(if (place == "UK") "Europe/London" else "America/Toronto")
    private fun zoneNamed(z: String, home: ZoneId): ZoneId = when (z.uppercase().take(1).ifEmpty { "?" }) {
        "E" -> ZoneId.of("America/Toronto"); "C" -> ZoneId.of("America/Chicago"); "M" -> ZoneId.of("America/Denver"); "P" -> ZoneId.of("America/Los_Angeles"); "A" -> ZoneId.of("America/Halifax")
        "U", "G", "B" -> ZoneId.of("Europe/London"); else -> home
    }
    private fun time(h: String, m: String, half: String): LocalTime? {
        var hour = h.toIntOrNull() ?: return null
        if (half.startsWith("p", true) && hour < 12) hour += 12 else if (half.startsWith("a", true) && hour == 12) hour = 0
        val min = m.ifEmpty { "0" }.toInt()
        return if (hour in 0..23 && min in 0..59) LocalTime.of(hour, min) else null
    }
    private fun date(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
    private fun monthOf(s: String) = months.indexOf(s.lowercase().take(3)) + 1

    fun read(raw: String, place: String? = null, zone: ZoneId = ZoneId.systemDefault(), now: ZonedDateTime = ZonedDateTime.now(zone)): Event {
        val none = Event("", "", true)
        if (nothing.containsMatchIn(raw.trim())) return none
        val home = homeOf(place)
        val today = now.withZoneSameInstant(home).toLocalDate()
        // A day without its year, or a weekday without its month, means the one nearest to now; an old listing left behind matches none.
        fun near(wd: DayOfWeek?, month: Int, day: Int): LocalDate? = (-1L..21L).map(today::plusDays).firstOrNull { (wd == null || it.dayOfWeek == wd) && (month == 0 || it.monthValue == month) && (day == 0 || it.dayOfMonth == day) }

        var s = Names.splitTag(Names.mend(raw)).second.trim()
        var starts: ZonedDateTime? = null; var ended = false; var slot = ""; var dated = false
        val notes = ArrayList<String>()

        stamp.find(s)?.let { m ->
            val (y, mo, d, h, mi) = m.destructured
            dated = true
            if (y.toInt() >= 2090) return none
            starts = date(y.toInt(), mo.toInt(), d.toInt())?.let { day -> time(h, mi, "")?.let { day.atTime(it).atZone(home) } }
            s = stop.replace(s.replace(stamp, " "), " ").trim()
        }
        dayTime.find(s)?.let { m ->
            val (d, mo, h, mi, half, what) = m.destructured
            val day = near(null, mo.toInt(), d.toInt()) ?: return none
            dated = true; starts = time(h, mi, half)?.let { day.atTime(it).atZone(home) }
            slot = s.substring(0, m.range.first); s = what
        }
        atDate.find(s)?.let { m ->
            val (mo, d, h, mi, half, series, at) = m.destructured
            if (series.isNotBlank()) notes += series.trim()
            dated = true
            val day = near(null, monthOf(mo), d.toInt()); val t = time(h, mi, if (h.toInt() > 12) "" else half)
            if (day == null) ended = true else if (t != null) starts = day.atTime(t).atZone(home)
            slot = at.trim(); s = s.substring(0, m.range.first).trim()
        }

        var isoDate: LocalDate? = null; var clockAt: LocalTime? = null; var clockZone = home
        val parts = ArrayList<String>()
        for (x in s.split('|').map { it.trim() }.filter { it.isNotEmpty() }) when {
            over.matches(x) -> ended = true
            noise.matches(x) -> {}
            isoDay.matches(x) -> isoDate = runCatching { LocalDate.parse(x) }.getOrNull()
            '|' in s && clock.matches(x) -> clock.find(x)!!.let { m -> clockAt = time(m.groupValues[1], m.groupValues[2], ""); if (m.groupValues[3].isNotEmpty()) clockZone = ZoneId.of("UTC") }
            service.matches(x) -> slot = "Prime Video"
            x.length <= 3 && parts.isNotEmpty() && Places.find(x) != null -> {}
            else -> parts += x
        }
        if (ended) return none
        clockAt?.let { t -> dated = true; starts = (isoDate ?: now.withZoneSameInstant(clockZone).toLocalDate()).atTime(t).atZone(clockZone) }
        if (parts.isEmpty()) return none

        for (n in parts.indices) {
            val x = parts[n]
            val m = weekday.find(x) ?: continue
            val (wd, d1, mo, d2, h, mi) = m.destructured
            dated = true
            val day = near(DayOfWeek.entries.first { it.name.startsWith(wd.uppercase().take(3)) }, if (mo.isEmpty()) 0 else monthOf(mo), d1.ifEmpty { d2 }.ifEmpty { "0" }.toInt())
            val t = time(h, mi, m.groupValues[7])
            if (day == null) return none
            if (t != null) starts = day.atTime(t).atZone(zoneNamed(m.groupValues[8], home))
            parts[n] = x.substring(0, m.range.first).trim()
        }
        parts.removeAll { it.isBlank() }
        if (parts.isEmpty()) return none

        // What's left is a slot number, the event, and its league, in that order.
        var title: String
        val first = parts.removeAt(0)
        val b = bracketSlot.find(first); val a = slotAlone.find(first)
        val then = slotThen.find(first)?.takeIf { !part.containsMatchIn(it.groupValues[1].substringAfterLast(':')) && ':' !in it.groupValues[1] }
        when {
            then != null -> { if (slot.isEmpty()) slot = then.groupValues[1]; title = then.groupValues[2].trim() }
            b != null && (b.groupValues[2].isNotBlank() || parts.isNotEmpty()) -> { if (slot.isEmpty()) slot = b.groupValues[1]; title = b.groupValues[2].trim() }
            a != null && (parts.isNotEmpty() || dated) -> { if (slot.isEmpty()) slot = a.groupValues[1]; title = "" }
            parts.isNotEmpty() && first.length <= 8 && first == first.uppercase() && ' ' !in first -> { notes += first; title = "" }
            else -> title = first
        }
        if (title.isNotEmpty() && title.length <= 5 && title == title.uppercase() && parts.isNotEmpty()) { notes += title; title = "" }
        if (title.isEmpty() && parts.isNotEmpty()) title = parts.removeAt(0)
        notes += parts

        slashDate.find(title)?.let { m ->
            val (x, y, h, mi) = m.destructured; dated = true
            val day = near(null, x.toInt(), y.toInt()) ?: near(null, y.toInt(), x.toInt()) ?: return none
            starts = time(h, mi, "")?.let { day.atTime(it).atZone(home) }; title = title.substring(0, m.range.first)
        }
        if (starts == null) timeOnly.find(title)?.let { m ->
            val (h, mi, half, z) = m.destructured; val at = zoneNamed(z, home)
            time(h, mi, if (h.toInt() > 12) "" else half)?.let { starts = now.withZoneSameInstant(at).toLocalDate().atTime(it).atZone(at); title = title.substring(0, m.range.first) }
        }
        title = title.replace(slotBefore, "")
        if (starts == null) timeFirst.find(title)?.let { m ->
            val (h, mi, half) = m.destructured
            time(h, mi, half)?.let { starts = today.atTime(it).atZone(home); title = title.substring(m.range.last + 1) }
        }
        title = title.replace(livePrefix, "").replace(" _ ", " – ")
        // "Final | France vs. Germany": the teams are the event, the round is a note.
        if (!versus.containsMatchIn(title)) notes.indexOfFirst { versus.containsMatchIn(it) }.let { n -> if (n >= 0) { val t = title; title = notes[n]; notes[n] = t } }
        season.find(title)?.let { m -> notes.add(0, m.groupValues[2].trim()); title = m.groupValues[1] }
        before.find(title)?.let { m -> if (!versus.containsMatchIn(m.groupValues[1])) { notes.add(0, m.groupValues[1].trim()); title = m.groupValues[2] } }
        twice.find(title)?.let { title = it.groupValues[1] }
        league.find(title)?.let { m -> notes.add(0, m.groupValues[1].trim()); title = m.groupValues[2] }
        repeat(2) { title = title.replace(tail, "") }
        title = Names.localTimes(title, zone, now)
        // "NO @ TB, JAX @ HOU" is a list of team codes, not shouting.
        if (title.split(' ', ',').none { it.length > 4 }) title = title.trim() else { val ranked = title.startsWith("#"); title = Names.words(title).let { if (ranked && !it.startsWith("#")) "#$it" else it } }
        val from = service(slot)
        if (title.length < 3) { if (dated || from.isEmpty() || from.last().isDigit() || blank(raw)) return none; title = from }
        if (starts?.let { now.toInstant().isAfter(it.toInstant().plusMillis(LASTS)) } == true) return none
        val under = (notes.map(Names::words).filter { it.length > 1 && !it.equals(title, true) && !it.equals("all", true) && !(from.startsWith("$it ", true)) }.take(1) + from).filter { it.isNotEmpty() && it != title }.distinct()
        return Event(title, under.joinToString("  ·  "), false, starts?.toInstant()?.toEpochMilli() ?: 0)
    }

    private val between = Regex("\\s(?:vs?\\.?|@|at|-|–)\\s", i)
    private val ranked = Regex("#\\d+ ")
    /** The same game under two spellings: "Philadelphia @ Boston" and "Philadelphia vs. Boston". */
    fun same(title: String): String = Names.fold(title.replace(ranked, "").replace(between, " "))

    /** How long after its start an event is still worth listing. */
    const val LASTS = 4 * 3600_000L

    private val slotParts = Regex("^(.*?)\\s*0*(\\d*)$")
    private val inCountry = Regex("\\s(CA|US|UK|USA)$", i)
    private val called = mapOf("prime" to "Prime Video", "sn+" to "Sportsnet+", "hbo" to "HBO Max", "p+" to "Paramount+", "dazn" to "DAZN", "btn+" to "Big Ten+", "stan" to "Stan Sport", "d+" to "Disney+", "nbc sports" to "NBC Sports", "champ" to "Championship", "ncaab w" to "Women’s college basketball", "pay per view" to "Pay-per-view", "flsp" to "FloSports", "tc+" to "Tennis Channel+", "max" to "HBO Max")
    private val bracketed = Regex("^.*\\(([A-Za-z+]{2,8})\\)\\s*(\\d+)$")

    /** "PRIME CA 13" → "Prime Video 13", "SN+ 061" → "Sportsnet+ 61". */
    private fun service(slot: String): String {
        val s = slot.trim(' ', ':', '(', ')').replace(bracketed, "$1 $2").ifEmpty { return "" }
        val (name, n) = slotParts.find(s)!!.destructured
        val base = name.replace(inCountry, "").trim()
        return (Names.words(called[base.lowercase()] ?: base) + if (n.isEmpty()) "" else " $n").trim()
    }
}
