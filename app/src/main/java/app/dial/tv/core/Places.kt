package app.dial.tv.core

import java.util.TimeZone

/** A country or language group a provider tags its lists with, e.g. "|CA| ...". */
data class Place(val code: String, val name: String, val spoken: Boolean = false)

object Places {
    const val ANY = "ANY"
    const val ADULT = "XXX"
    const val QUEBEC = "QC"

    private val table: Map<String, Place> = buildMap {
        fun add(name: String, vararg codes: String, spoken: Boolean = false) {
            val place = Place(codes[0], name, spoken)
            codes.forEach { put(it, place) }
        }
        add("Canada", "CA", "CAN")
        add("Québec", QUEBEC, "QUE")
        add("United States", "US", "USA")
        add("United Kingdom", "UK", "GB")
        add("English", "EN", "ENG", spoken = true)
        add("India", "IN", "IND")
        add("Pakistan", "PK", "PAK")
        add("Asia", "AS", "ASIA")
        add("Australia", "AU", "AUS")
        add("New Zealand", "NZ")
        add("Ireland", "IE", "IRE")
        add("France", "FR", "FRA")
        add("Arabic", "AR", "ARA", spoken = true)
        add("Germany", "DE", "GER")
        add("Italy", "IT", "ITA")
        add("Spain", "ES", "ESP")
        add("Türkiye", "TR", "TUR")
        add("Africa", "AF", "AFR")
        add("Netherlands", "NL")
        add("Belgium", "BE")
        add("Luxembourg", "LU")
        add("Sweden", "SE", "SWE")
        add("Poland", "PL", "POL")
        add("Latin America", "LAT", "LATIN", "LA")
        add("Norway", "NO", "NOR")
        add("Greece", "GR", "GRE")
        add("Portugal", "PT", "POR")
        add("Ex-Yugoslavia", "EX", "EX-YU", "EXYU", "YU")
        add("Finland", "FI", "FIN")
        add("Albania", "AL", "ALB")
        add("Russia", "RU", "RUS")
        add("Iceland", "IC", "ISL", "IS")
        add("Philippines", "PH")
        add("Bulgaria", "BG")
        add("Austria", "AT")
        add("Switzerland", "CH", "SUI")
        add("Romania", "RO")
        add("Denmark", "DK", "DEN")
        add("Nordic", "SC", "NORDEC", "NORDIC", "SCAN")
        add("Iran", "IR")
        add("Kurdish", "KD", "KU", "KURD", spoken = true)
        add("Japan", "JP")
        add("Czechia", "CZ")
        add("Slovakia", "SK")
        add("Armenia", "AM")
        add("Taiwan", "TW")
        add("Mexico", "MX")
        add("Malta", "MA", "MT")
        add("China", "CN")
        add("Brazil", "BR")
        add("Vietnam", "VT", "VN")
        add("Venezuela", "VE")
        add("Ukraine", "UA", "UKR")
        add("Thailand", "TH")
        add("Suriname", "SR")
        add("Senegal", "SN")
        add("Slovenia", "SLO", "SI", "SL")
        add("Montenegro", "ME")
        add("Latvia", "LV")
        add("Lithuania", "LT")
        add("Korea", "KR", "KO")
        add("Israel", "ISR", "IL")
        add("Hungary", "HU")
        add("Europe", "EU")
        add("Estonia", "EST", "EE")
        add("Cyprus", "CY")
        add("Dominican Republic", "DO", "DOMINICAN")
        add("Haiti", "HT", "HAITI")
        add("Azerbaijan", "AZ")
        add("Somalia", "SO")
        add("Any language", ANY, "MULTI", spoken = true)
        add("Adult", ADULT, "18+", "+18", "ADULT")
    }

    fun find(tag: String): Place? = table[tag.trim().uppercase()]
    fun named(code: String): String = table[code]?.name ?: code

    /** What someone in this time zone most likely wants first; they can change it. */
    fun suggested(zone: TimeZone = TimeZone.getDefault()): List<String> = when {
        zone.id == "America/Montreal" -> listOf("CA", QUEBEC, "US")
        Region.of(zone) != null -> listOf("CA", "US", "UK")
        zone.id.startsWith("America/") -> listOf("US", "CA", "UK")
        zone.id == "Europe/London" -> listOf("UK", "US")
        zone.id.startsWith("Asia/Kolkata") || zone.id.startsWith("Asia/Calcutta") -> listOf("IN", "UK", "US")
        else -> listOf("US", "UK")
    }
}

/** A part of Canada, used to put the right local stations and regional sports feeds first. */
enum class Region(val label: String, val words: Regex) {
    ATLANTIC("Atlantic Canada", Regex("halifax|atlantic|maritime|nova scotia|sydney|cape breton|antigonish|moncton|saint john|fredericton|charlottetown|eastlink|cbht|cjch|cjcb|cihf|newfoundland|st\\.? john'?s|\\bntv\\b|sportsnet east|\\bsn east")),
    QUEBEC("Québec", Regex("montr[eé]al|qu[eé]bec|gatineau|sherbrooke|sportsnet east|\\bsn east")),
    ONTARIO("Ontario", Regex("toronto|ottawa|hamilton|london|windsor|kitchener|barrie|sudbury|ontario|thunder bay|\\bcp ?24\\b")),
    PRAIRIES("Prairies", Regex("winnipeg|regina|saskatoon|calgary|edmonton|alberta|manitoba|saskatchewan|sportsnet west|\\bsn west")),
    BC("British Columbia", Regex("vancouver|victoria|kelowna|\\bbc1?\\b|british columbia|pacific"));

    companion object {
        fun of(zone: TimeZone = TimeZone.getDefault()): Region? = when (zone.id) {
            "America/Halifax", "America/Glace_Bay", "America/Moncton", "America/St_Johns", "America/Goose_Bay", "Canada/Atlantic", "Canada/Newfoundland" -> ATLANTIC
            "America/Montreal" -> QUEBEC
            "America/Toronto", "America/Thunder_Bay", "Canada/Eastern" -> ONTARIO
            "America/Winnipeg", "America/Regina", "America/Edmonton", "Canada/Central", "Canada/Mountain" -> PRAIRIES
            "America/Vancouver", "Canada/Pacific" -> BC
            else -> null
        }
    }
}
