package app.dial.tv.core

import java.util.Locale

/** A local network station, however the provider wrote it: "CBS 8 (WKBT) La Crosse", "WI | La Crosse | CBS WKBT" and "CBS 8 [LA CROSSE]" are one station. */
data class Station(val network: String, val number: String = "", val city: String = "", val state: String = "", val call: String = "") {
    /** "CBS 8 La Crosse, WI"; without a town, its call sign tells it apart. */
    val name: String get() = buildString {
        append(network); if (number.isNotEmpty()) append(' ').append(number)
        if (city.isNotEmpty()) { append(' ').append(city); if (state.isNotEmpty()) append(", ").append(state) } else if (call.isNotEmpty()) append(' ').append(call)
    }
    val spot: String get() = "${Names.fold(network)}@${Names.fold(city)}"
    /** A second programme on the same transmitter ("KMVT-D2") is another channel with another network's logo. */
    val main: Boolean get() = '-' !in call
}

object Stations {
    private val states = ("AL AK AZ AR CA CO CT DE FL GA HI ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY DC PR").split(' ').toSet()
    private val spelled = ("Alabama AL|Alaska AK|Arizona AZ|Arkansas AR|California CA|Colorado CO|Connecticut CT|Delaware DE|Florida FL|Georgia GA|Hawaii HI|Idaho ID|Illinois IL|Indiana IN|Iowa IA|Kansas KS|Kentucky KY|Louisiana LA|Maine ME|Maryland MD|Massachusetts MA|Michigan MI|Minnesota MN|Mississippi MS|Missouri MO|Montana MT|Nebraska NE|Nevada NV|New Hampshire NH|New Jersey NJ|New Mexico NM|New York NY|North Carolina NC|North Dakota ND|Ohio OH|Oklahoma OK|Oregon OR|Pennsylvania PA|Rhode Island RI|South Carolina SC|South Dakota SD|Tennessee TN|Texas TX|Utah UT|Vermont VT|Virginia VA|West Virginia WV|Wisconsin WI|Wyoming WY")
        .split('|').map { it.dropLast(3) to it.takeLast(2) }.sortedByDescending { it.first.length }
    private const val NETS = "ABC|CBS|NBC|FOX|CW|PBS KIDS|PBS|MYTV|MY|ION|TELEMUNDO|UNIVISION"
    private const val CALL = "([KW][A-Z]{2,3})(?:-?(DT\\d?|D\\d|LD\\d?|LP|CD|CA|TV|HD))?"
    private val i = RegexOption.IGNORE_CASE
    private val piped = Regex("^\\s*([A-Z]{2})\\s*\\|\\s*([^|]{2,40}?)\\s*\\|\\s*([^|]+)$")
    private val named = Regex("^(?:([A-Za-z .]{3,24}?)\\s+)?($NETS)\\b\\s*(\\d{1,2})?\\s+$CALL\\b.*$")
    private val ownName = Regex("^([A-Za-z][A-Za-z0-9 .&'+-]{1,24}?)\\s+$CALL$")
    private val bracketed = Regex("^(?:USA\\s+)?($NETS)\\s*(\\d{1,2})?\\s*\\(\\s*(?:$CALL|#)\\s*\\)\\s*(.*)$", i)
    private val numbered = Regex("^(?:USA\\s+)?(ABC|CBS|NBC|FOX|CW|PBS)\\s+(\\d{1,2})\\s+([A-Za-z][A-Za-z.' -]{2,30})$", i)

    private fun net(s: String) = when (val u = s.uppercase(Locale.ROOT)) { "FOX" -> "Fox"; "PBS KIDS" -> "PBS Kids"; "MY", "MYTV" -> "MyTV"; "ION" -> "Ion"; "TELEMUNDO" -> "Telemundo"; "UNIVISION" -> "Univision"; else -> u }
    private fun call(base: String, tail: String) = if (base.isEmpty()) "" else base.uppercase(Locale.ROOT) + tail.uppercase(Locale.ROOT).let { t -> if (t.length > 1 && t.last() in '2'..'9') "-D${t.last()}" else "" }
    private fun town(s: String) = s.trim(' ', ',', '-').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> if (w.length > 1 && w.uppercase() == w || w[0].isLowerCase()) w.lowercase().split('-').joinToString("-") { p -> p.replaceFirstChar { it.titlecase(Locale.ROOT) } } else w }

    /** "CA | Eureka | CBS KVIQ": here CA is California, not Canada. */
    fun piped(raw: String): Station? {
        if (raw.count { it == '|' } != 2) return null
        val (state, place, rest) = piped.find(raw)?.destructured ?: return null
        if (state !in states) return null
        val m = named.find(rest.trim())
        if (m == null) { // a station with a name of its own: "Utah 16 KUPX"
            val (own, base, tail) = ownName.find(rest.trim())?.destructured ?: return null
            return Station(Names.words(own), "", town(place), state, call(base, tail))
        }
        val (more, n, number, base, tail) = m.destructured
        return Station(net(n), number, town(if (more.isBlank()) place else "$place $more"), state, call(base, tail))
    }

    /** [text] is a name with its tag and quality words already gone. */
    fun read(text: String): Station? {
        if (text.none { it.isDigit() || it == '(' }) return null
        bracketed.find(text)?.let { m ->
            val (n, number, base, tail, where) = m.destructured
            var city = where.trim(); var state = ""
            spelled.firstOrNull { city.endsWith(" ${it.first}", true) }?.let { state = it.second; city = city.dropLast(it.first.length + 1).trim(' ', ',') }
            if (state.isEmpty()) city.split(' ').let { w -> if (w.size > 1 && w[0].uppercase() in states && (w[0] == w[0].uppercase()) && w[0].length == 2) { state = w[0]; city = city.substring(3) } else if (w.size > 1 && w.last() in states) { state = w.last(); city = city.dropLast(3) } }
            return Station(net(n), number, town(city), state, call(base, tail))
        }
        numbered.find(text)?.let { m -> val (n, number, where) = m.destructured; return Station(net(n), number, town(where)) }
        return null
    }
}
