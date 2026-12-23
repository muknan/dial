package app.dial.tv.data

import app.dial.tv.device.newPullParser
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Reads a guide file as a stream, keeping only the channels and hours we show: the whole file can be 200 MB. */
object Xmltv {
    fun read(input: InputStream, keep: (String) -> Boolean, from: Long, until: Long, shift: Long = 0, each: (Programme) -> Unit) {
        val buffered = BufferedInputStream(input, 1 shl 16)
        buffered.mark(4); val a = buffered.read(); val b = buffered.read(); buffered.reset()
        val p = newPullParser()
        p.setInput(if (a == 0x1f && b == 0x8b) GZIPInputStream(buffered, 1 shl 16) else buffered, null)
        while (true) {
            when (p.next()) {
                XmlPullParser.END_DOCUMENT -> return
                XmlPullParser.START_TAG -> if (p.name == "programme") {
                    val id = p.getAttributeValue(null, "channel")?.trim()?.lowercase().orEmpty()
                    if (!keep(id)) continue
                    val start = time(p.getAttributeValue(null, "start")) + shift
                    val stop = time(p.getAttributeValue(null, "stop")) + shift
                    if (stop <= from || start >= until || stop <= start) continue
                    var title = ""; var about = ""; var episode = ""; var picture = ""
                    while (!(p.next() == XmlPullParser.END_TAG && p.name == "programme")) {
                        if (p.eventType != XmlPullParser.START_TAG) { if (p.eventType == XmlPullParser.END_DOCUMENT) return; continue }
                        when (p.name) { "title" -> if (title.isEmpty()) title = p.nextText().trim(); "desc" -> if (about.isEmpty()) about = p.nextText().trim().take(600)
                            "sub-title" -> if (episode.isEmpty()) episode = p.nextText().trim().take(160); "icon" -> if (picture.isEmpty()) picture = p.getAttributeValue(null, "src")?.trim().orEmpty() }
                    }
                    if (title.isNotEmpty()) each(Programme(id, start, stop, title, about, episode, picture))
                }
            }
        }
    }

    /** "20261219180000 -0400" → epoch ms. No zone means UTC, as the format says. Hand-written: this runs a million times. */
    fun time(s: String?): Long {
        if (s == null || s.length < 12) return 0
        fun n(a: Int, b: Int): Int { var v = 0; for (i in a until b) { val d = s[i] - '0'; if (d !in 0..9) return 0; v = v * 10 + d }; return v }
        val y = n(0, 4); val m = n(4, 6); val d = n(6, 8)
        if (m !in 1..12) return 0
        val yy = if (m <= 2) y - 1 else y
        val era = yy / 400; val yoe = yy - era * 400; val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val days = era * 146097L + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468
        var t = days * 86400 + n(8, 10) * 3600 + n(10, 12) * 60 + if (s.length >= 14) n(12, 14) else 0
        val sign = s.indexOfAny(charArrayOf('+', '-'), 12)
        if (sign > 0 && s.length >= sign + 5) t -= (if (s[sign] == '-') -1 else 1) * (n(sign + 1, sign + 3) * 3600 + n(sign + 3, sign + 5) * 60)
        return t * 1000
    }
}
