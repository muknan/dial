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
    /** "MA" as "MASSACHUSETTS"; anything else as it is. */
    fun spelledOut(state: String) = spelled.firstOrNull { it.second == state }?.first?.uppercase(Locale.ROOT) ?: state
    private const val NETS = "PBS PLUS|ABC|CBS|NBC|FOX|CW|PBS KIDS|PBS|MYTV|MY|ION|TELEMUNDO|UNIVISION"
    private const val CALL = "([KW][A-Z]{2,3})(?:-?(DT\\d?|D\\d|LD\\d?|LP|CD\\d?|CA|TV|HD|\\d))?"
    private val i = RegexOption.IGNORE_CASE
    private val piped = Regex("^\\s*([A-Z]{2,3}(?:-[A-Z]{2})?)\\s*\\|\\s*([^|]{2,40}?)\\s*\\|\\s*([^|]+)$")
    private val named = Regex("^(?:([A-Za-z .]{3,24}?)\\s+)?($NETS)\\b\\s*(\\d{1,2})?\\s+$CALL(?:\\d{1,2})?\\b.*$")
    private val bare = Regex("^($NETS)$")
    private val ownName = Regex("^([A-Za-z][A-Za-z0-9 .&'+-]{1,24}?)\\s+$CALL$")
    private val bracketed = Regex("^(?:USA\\s+)?($NETS)\\s*(\\d{1,2})?\\s*\\(\\s*(?:$CALL(?:/[KW][A-Z]{2,3})?|#)\\s*\\)\\s*(.*)$", i)
    /** "NFL TEAMS: CBS Bills (WIVB) Buffalo NY" is Buffalo's CBS, whoever plays there. */
    private val team = Regex("^NFL TEAMS ?: ?($NETS) .*?\\(\\s*$CALL\\s*\\)\\s*(.+)$", i)
    /** "ABC -OK - Tulsa (KTUL)", "FOX Lubbock TX (KJTV)": the call sign last. */
    private val callLast = Regex("^($NETS)\\s*(?:-\\s*([A-Z]{2})\\s*-)?\\s*([A-Za-z][A-Za-z.' -]{2,30}?)\\s*\\(\\s*$CALL\\s*\\)$", i)
    private val cityLast = Regex("^($NETS)\\s*(\\d{1,2})?\\s+$CALL\\s*\\(([A-Za-z .]{3,30})\\)(?: US)?$")
    private val foxNet = Regex("^FOX NET ([A-Z][A-Za-z.' -]{3,30} [A-Z]{2})$", i)
    private val cityFirst = Regex("^([A-Z][A-Za-z .]{3,24}?) PBS \\(?$CALL\\)?$")
    private val numbered = Regex("^(?:USA\\s+)?(ABC|CBS|NBC|FOX|CW|PBS)\\s+(\\d{1,2})\\s+([A-Za-z][A-Za-z.' -]{2,30})$", i)

    private fun net(s: String) = when (val u = s.uppercase(Locale.ROOT)) { "FOX" -> "Fox"; "PBS PLUS" -> "PBS Plus"; "PBS KIDS" -> "PBS Kids"; "MY", "MYTV" -> "MyTV"; "ION" -> "Ion"; "TELEMUNDO" -> "Telemundo"; "UNIVISION" -> "Univision"; else -> u }
    /** Towns for stations a list names by call sign alone, which says nothing to anyone but an engineer. */
    private val towns = ("KOCO Oklahoma City OK|KSTP Minneapolis MN|KTNV Las Vegas NV|WABC New York NY|WMAR Baltimore MD|WMUR Manchester NH|WSB Atlanta GA|WNEP Scranton PA|KSNV Las Vegas NV|WBTS Boston MA|WLNY Long Island NY|WCTV Tallahassee FL|KTXA Dallas TX|" +
        "KSTW Seattle WA|KVCW Las Vegas NV|WKBD Detroit MI|WNUV Baltimore MD|WPCW Pittsburgh PA|WPSG Philadelphia PA|WUCW Minneapolis MN|KOCB Oklahoma City OK|WMYD Detroit MI|WTVS Detroit MI|KVCR San Bernardino CA|WMVS Milwaukee WI|KNPB Reno NV|" +
        "KLCS Los Angeles CA|WKPC Louisville KY|WRLK Columbia SC|KOCE Orange County CA|KOPB Portland OR|KSDK St. Louis MO|WPSD Paducah KY|KNSD San Diego CA").split('|').associate { it.substringBefore(' ') to (it.substringAfter(' ').dropLast(3) to it.takeLast(2)) }
    private val misspelt = mapOf("cincinatti" to "Cincinnati", "clevland" to "Cleveland", "columb" to "Columbus", "milwakee" to "Milwaukee", "charles" to "Lake Charles")

    /** Pulls a state off the end of a town ("WICHITA KS"), mends the spelling, and looks the town up when only the call sign is known. */
    private fun station(network: String, number: String, where: String, state: String, base: String, tail: String): Station {
        var city = where.trim(' ', ',', '-', '.'); var st = state.uppercase(Locale.ROOT)
        if (st.isEmpty()) spelled.firstOrNull { city.endsWith(" ${it.first}", true) }?.let { st = it.second; city = city.dropLast(it.first.length + 1).trim(' ', ',') }
        if (st.isEmpty() || city.endsWith(" $st", true)) city.split(' ').let { w ->
            if (w.size > 1 && w[0].length == 2 && w[0] in states && (w[0] != "LA" || city != city.uppercase())) { st = w[0]; city = city.substring(3) } else if (w.size > 1 && w.last() in states) { st = w.last(); city = city.dropLast(3) }
        }
        city = town(city.trim(' ', ',', '.')).let { misspelt[it.lowercase()] ?: it }
        if (city.isEmpty()) towns[base.uppercase(Locale.ROOT)]?.let { city = it.first; st = it.second }
        return Station(net(network), number, city, st, call(base, tail))
    }
    private fun call(base: String, tail: String) = if (base.isEmpty()) "" else base.uppercase(Locale.ROOT) + tail.uppercase(Locale.ROOT).let { t -> if (t.isNotEmpty() && t.last() in '2'..'9') "-D${t.last()}" else "" }
    private fun town(s: String) = s.trim(' ', ',', '-').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> if (w.length > 1 && w.uppercase() == w || w[0].isLowerCase()) w.lowercase().split('-').joinToString("-") { p -> p.replaceFirstChar { it.titlecase(Locale.ROOT) } } else w }

    /** "CA | Eureka | CBS KVIQ": here CA is California, not Canada. */
    fun piped(raw: String): Station? {
        if (raw.count { it == '|' } != 2) return null
        val (first, place, rest) = piped.find(raw)?.destructured ?: return null
        val network = net(first).takeIf { first in setOf("ABC", "CBS", "NBC", "FOX", "PBS") } // "ABC | Omaha | ABC KETV7"
        if (network == null && !first.split('-').all { it in states }) return null
        val state = if (network == null) first else ""
        bare.find(rest.trim())?.let { return Station(net(it.groupValues[1]), "", town(place), state) }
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
        foxNet.find(text)?.let { return station("FOX", "", it.groupValues[1], "", "", "") }
        if (text.none { it.isDigit() || it == '(' }) return cityFirst.find(text)?.let { m -> val (where, base, tail) = m.destructured; station("PBS", "", where, "", base, tail) }
        team.find(text)?.let { m -> val (n, base, tail, where) = m.destructured; return station(n, "", where, "", base, tail) }
        bracketed.find(text)?.let { m -> val (n, number, base, tail, where) = m.destructured; return station(n, number, where, "", base, tail) }
        callLast.find(text)?.let { m -> val (n, state, where, base, tail) = m.destructured; if (state.isEmpty() || state.uppercase() in states) return station(n, "", where, state, base, tail) }
        cityLast.find(text)?.let { m -> val (n, number, base, tail, where) = m.destructured; return station(n, number, where, "", base, tail) }
        cityFirst.find(text)?.let { m -> val (where, base, tail) = m.destructured; return station("PBS", "", where, "", base, tail) }
        numbered.find(text)?.let { m -> val (n, number, where) = m.destructured; return station(n, number, where, "", "", "") }
        return null
    }
}
