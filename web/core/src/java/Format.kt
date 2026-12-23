package java.time.format

import java.util.Locale
import kotlin.js.Date

class DateTimeFormatter private constructor(private val pattern: String) {
    /** [wall]: the time on the clock, as if it were UTC. */
    internal fun write(wall: Double): String {
        val d = Date(wall); val h = d.getUTCHours()
        return when (pattern) {
            "h:mm a" -> "${if (h % 12 == 0) 12 else h % 12}:${d.getUTCMinutes().toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
            "MMMM d, yyyy" -> "${months[d.getUTCMonth()]} ${d.getUTCDate()}, ${d.getUTCFullYear()}"
            else -> error("Not needed so far: $pattern")
        }
    }
    companion object {
        private val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        fun ofPattern(p: String, l: Locale) = DateTimeFormatter(p)
    }
}
