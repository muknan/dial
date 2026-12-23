package java.time

import java.time.format.DateTimeFormatter
import kotlin.js.Date

/** Just enough of Java's clock for the shared rules, on top of what every browser knows about time zones. */
private val clocks = HashMap<String, dynamic>()
private fun clock(zone: String): dynamic = clocks.getOrPut(zone) {
    val o: dynamic = js("({ hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric', second: 'numeric' })"); o.timeZone = zone
    js("(function (o) { return new Intl.DateTimeFormat('en-US', o) })")(o)
}
private val offsets = HashMap<String, Double>()
/** How far ahead of UTC a zone is at a moment, in milliseconds. Changes only ever happen on a quarter of an hour. */
private fun offset(zone: String, ms: Double): Double {
    if (zone == "UTC") return 0.0
    val quarter = kotlin.math.floor(ms / 900_000.0); if (offsets.size > 5000) offsets.clear()
    return offsets.getOrPut("$zone $quarter") {
        val at = quarter * 900_000.0; val p = HashMap<String, Int>()
        for (x in clock(zone).formatToParts(at).unsafeCast<Array<dynamic>>()) (x.value as String).toIntOrNull()?.let { v -> p[x.type as String] = v }
        Date.UTC(p["year"]!!, p["month"]!! - 1, p["day"]!!, p["hour"]!!, p["minute"]!!, p["second"]!!) - at
    }
}

class ZoneId private constructor(val id: String) {
    companion object {
        private val known = HashMap<String, ZoneId>()
        fun of(id: String): ZoneId = known.getOrPut(id) { clock(id); ZoneId(id) }
        fun systemDefault(): ZoneId = of(js("Intl.DateTimeFormat().resolvedOptions().timeZone") as String)
    }
}

class Instant private constructor(internal val ms: Double) {
    fun atZone(z: ZoneId) = ZonedDateTime(ms, z)
    fun toEpochMilli(): Long = ms.toLong()
    fun plusMillis(n: Long) = Instant(ms + n.toDouble())
    fun isAfter(o: Instant) = ms > o.ms
    companion object { fun ofEpochMilli(ms: Long) = Instant(ms.toDouble()); internal fun at(ms: Double) = Instant(ms) }
}

enum class DayOfWeek { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY }

class LocalTime private constructor(val hour: Int, val minute: Int) {
    companion object { fun of(h: Int, m: Int): LocalTime { require(h in 0..23 && m in 0..59); return LocalTime(h, m) } }
}

/** [at] is midnight of the day, as if the day were in UTC. */
class LocalDate internal constructor(internal val at: Double) {
    private val d = Date(at)
    val year get() = d.getUTCFullYear(); val monthValue get() = d.getUTCMonth() + 1; val dayOfMonth get() = d.getUTCDate()
    val dayOfWeek get() = DayOfWeek.entries[(d.getUTCDay() + 6) % 7]
    fun plusDays(n: Long) = LocalDate(at + n.toDouble() * 86_400_000.0)
    fun atTime(t: LocalTime) = LocalDateTime(at + (t.hour * 60 + t.minute) * 60_000.0)
    fun format(f: DateTimeFormatter) = f.write(at)
    companion object {
        fun of(y: Int, m: Int, d: Int): LocalDate { val x = LocalDate(Date.UTC(y, m - 1, d)); require(x.monthValue == m && x.dayOfMonth == d) { "No such day" }; return x }
        fun parse(s: String): LocalDate { val (y, m, d) = s.split('-').map { it.toInt() }; return of(y, m, d) }
        fun now(): LocalDate = Instant.at(Date.now()).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}

class LocalDateTime internal constructor(private val wall: Double) {
    fun atZone(z: ZoneId): ZonedDateTime { val a = wall - offset(z.id, wall); return ZonedDateTime(wall - offset(z.id, a), z) }
}

class ZonedDateTime internal constructor(private val ms: Double, private val zone: ZoneId) {
    private val wall get() = ms + offset(zone.id, ms)
    fun withZoneSameInstant(z: ZoneId) = ZonedDateTime(ms, z)
    fun toLocalDate() = LocalDate(kotlin.math.floor(wall / 86_400_000.0) * 86_400_000.0)
    fun toInstant() = Instant.at(ms)
    fun with(t: LocalTime) = toLocalDate().atTime(t).atZone(zone)
    fun format(f: DateTimeFormatter) = f.write(wall)
    companion object { fun now(z: ZoneId) = ZonedDateTime(Date.now(), z) }
}
