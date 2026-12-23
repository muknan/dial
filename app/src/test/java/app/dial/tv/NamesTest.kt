package app.dial.tv

import app.dial.tv.core.Event
import app.dial.tv.core.Events
import app.dial.tv.core.Logos
import app.dial.tv.core.Merge
import app.dial.tv.core.Names
import app.dial.tv.core.Channel
import app.dial.tv.core.Packs
import app.dial.tv.core.Places
import app.dial.tv.core.RawChannel
import app.dial.tv.core.Topic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class NamesTest {
    private fun key(s: String, place: String? = "CA") = Names.channel(s, place).key

    @Test fun `copies of one channel share a key`() {
        val same = listOf("|CA| TSN 1 ᶠᴴᴰ", "CA: TSN1 HD", "TSN 1 4K", "CA| ✪ TSN-1 HEVC", "[CA] TSN 1 RAW 60 FPS", "CA - TSN 1 (1080p) BACKUP", "|CA| TSN ONE SD")
        assertEquals(same.toString(), 1, same.map { key(it) }.toSet().size)
        assertEquals(key("CA| SN ONTARIO HD"), key("SPORTSNET ONTARIO"))
        assertEquals(key("The Weather Network"), key("CA: WEATHER NETWORK FHD"))
        assertEquals(key("DISCOVERY CHANNEL"), key("Discovery HD"))
    }

    @Test fun `a name said twice or two ways is one channel`() {
        assertEquals(Topic.SPORTS, Topic.of("Canada SD", "CA", "RDS Info")); assertEquals(Topic.NEWS, Topic.of("Canada SD", "CA", "ICI RDI"))
        assertEquals(key("US| FOX SPORTS 1 HD"), key("US-P| FS1 HD", "US")); assertNotEquals(key("US| FS1 HD"), key("US| FS2 HD"))
        assertEquals("NFL Network", Names.channel("NFL |  NFL NETWORK", "US").name)
        assertEquals("NBA TV", Names.channel("NBA |  NBA TV", "US").name)
    }

    @Test fun `a ready-made list holds what the provider has, in order, and nothing hidden`() {
        fun c(name: String, place: String = "CA", topic: Topic = Topic.SPORTS, here: Boolean = false) = Channel("$place:${Names.fold(name)}", name, place, topic, "", "", emptyList(), inRegion = here)
        val all = listOf(c("Sportsnet East"), c("TSN 2"), c("TSN 1"), c("ESPN", "US"), c("CBC Halifax", topic = Topic.LOCAL, here = true), c("CBC Vancouver", topic = Topic.LOCAL), c("CHCH", topic = Topic.LOCAL), c("APTN", topic = Topic.ENTERTAINMENT), c("CNN"), c("MS NOW"))
        fun of(hidden: Set<String> = emptySet(), out: Set<String> = emptySet(), vararg places: String = arrayOf("CA", "US")) = Packs.of(places.toList(), all, hidden, out).associate { p -> p.name to p.channels.map { it.name } }
        assertEquals(mapOf("Local TV" to listOf("CBC Halifax", "CHCH", "APTN"), "Sports (CA)" to listOf("TSN 1", "TSN 2", "Sportsnet East")), of())
        assertEquals("too few left to be worth a list", null, of(hidden = setOf("CA:tsn1"))["Sports (CA)"])
        assertEquals("one taken out by hand leaves the list standing", listOf("TSN 2", "Sportsnet East"), of(out = setOf("ca.sports/CA:tsn1"))["Sports (CA)"])
        assertEquals("only for the countries chosen", emptySet<String>(), of(places = arrayOf("US")).keys)
    }

    @Test fun `different channels stay apart`() {
        for ((a, b) in listOf("TSN 1" to "TSN 2", "SPORTSNET EAST" to "SPORTSNET WEST", "ITV" to "ITV +1", "ESPN" to "ESPN+", "CTV" to "CTV 2", "TSN 4K" to "TSN 4", "CBC Toronto" to "CBC Halifax", "FX" to "FXX"))
            assertNotEquals("$a / $b", key(a), key(b))
        assertNotEquals(key("FOX NEWS", "US"), key("FOX NEWS", "UK"))
    }

    @Test fun `quality is read from the name`() {
        assertEquals(2160, Names.channel("|CA| CBC ᵁᴴᴰ").quality.height)
        assertEquals(1080, Names.channel("CBC FHD").quality.height)
        assertEquals(720, Names.channel("CBC ᴴᴰ").quality.height)
        assertEquals(480, Names.channel("CBC SD").quality.height)
        assertEquals(60, Names.channel("CBC 60FPS HEVC").quality.fps)
        assertTrue(Names.channel("CBC HEVC").quality.hevc)
    }

    @Test fun `halifax stations are recognised however they are written`() {
        for (s in listOf("CBC HALIFAX FHD", "CBC NOVA SCOTIA (CBHT)", "CBHT HD")) assertEquals(s, "CBC Halifax", Names.channel(s, "CA").name)
        for (s in listOf("CTV ATLANTIC", "CTV HALIFAX HD", "CTV (CJCH) HALIFAX")) assertEquals(s, "CTV Atlantic", Names.channel(s, "CA").name)
        assertEquals("CTV 2 Atlantic", Names.channel("CTV TWO ATLANTIC", "CA").name)
        assertEquals("CTV Atlantic Sydney", Names.channel("CJCB CTV SYDNEY", "CA").name)
        for (s in listOf("GLOBAL HALIFAX", "GLOBAL MARITIMES FHD")) assertEquals(s, "Global Halifax", Names.channel(s, "CA").name)
    }

    @Test fun `names read like names`() {
        assertEquals("Sportsnet Ontario", Names.channel("|CA| ✪ SPORTSNET ONTARIO ᴴᴰ").name)
        assertEquals("CBC News Network", Names.channel("CA| CBC NEWS NETWORK").name)
        assertEquals("HGTV", Names.channel("CA| HGTV HD").name)
        assertEquals("beIN Sports 1", Names.channel("US| BEIN SPORTS 1").name)
        assertEquals("ESPN News", Names.channel("US| ESPN NEWS").name)
        for ((raw, want) in listOf("|CA| CPAC HD" to "CPAC", "US| A&E HD" to "A&E", "US| ESPN U HD (S)" to "ESPNU", "|US| NFL REDZONE HD" to "NFL RedZone", "|CA| CBC ST JOHN'S" to "CBC St. John's", "|CA| RDS2 HD" to "RDS 2", "|CA| Super  cran 1 HD" to "Super Écran 1",
            "US-P| Cartoon Rewind FHD" to "Cartoon Rewind", "CA (AHL) Laval Rocket" to "Laval Rocket (AHL)", "CA (OHL) Barrie Colts BAR" to "Barrie Colts (OHL)", "CA| THE WEATHER NETWORK" to "The Weather Network", "CA| T+E HD" to "T+E", "US| NBC 4 (KOB) Albuquerque New Mexico" to "NBC 4 Albuquerque, NM", "|CA| CITY TORONTO" to "Citytv Toronto", "|CA| DISNEY JUNIOR" to "Disney Jr", "|CA| NAT GEO WILD" to "Nat Geo Wild")) assertEquals(raw, want, Names.channel(raw, "CA").name)
    }

    @Test fun `every station reads as its network, its number and its town`() {
        for ((raw, want) in listOf(
            "|US| ABC -OK - Tulsa (KTUL)" to "ABC Tulsa, OK", "|US| NBC - TX - Midland (KWES)" to "NBC Midland, TX", "|US| FOX Lubbock TX (KJTV)" to "Fox Lubbock, TX",
            "|US| NFL TEAMS: CBS Bills (WIVB) Buffalo NY" to "CBS Buffalo, NY", "|US| FOX NET [ODESSA TX]" to "Fox Odessa, TX", "|US| NBC 3 ᴴᴰ [ERIE. PA]" to "NBC 3 Erie, PA", "|US| CBS 9 [WASHINGTON DC]" to "CBS 9 Washington, DC",
            "|US| NBC 5 (KˢᴰK) St. Louis ᴴᴰ" to "NBC 5 St. Louis", "|US| ABC (KOCO)" to "ABC Oklahoma City, OK", "TN-VA | Tri-Cities | FOX WEMT" to "Fox Tri-Cities, TN-VA", "NE | Omaha | PBS" to "PBS Omaha, NE", "ABC | Omaha | ABC KETV7" to "ABC Omaha",
            "|US| CBS 13 (WSVF-CD2) Harrisonburg ᴴᴰ" to "CBS 13 Harrisonburg", "|US| CBS 2 WCBS (New York) ᴴᴰ US" to "CBS 2 New York", "|US| NBC 4 (WCMH) Columbᴴᴰ" to "NBC 4 Columbus", "USA PBS PlUSA (KOCE)" to "PBS Plus Orange County, CA",
            "|US| FOX 8 (WVUE) New Orleans" to "Fox 8 New Orleans", "|US| CBS 5 ᴴᴰ [EAST]" to "CBS 5 East",
        )) assertEquals(raw, want, Names.channel(raw, "US").name)
    }

    @Test fun `what follows a name keeps its own style`() {
        for ((raw, shown) in listOf(
            "|CA| GLOBAL LETHBRIDGE NEWS" to "Global News Lethbridge", "|CA| Global BC News HD" to "Global News BC", "|US| BEIN SPORTS CONNECT 4" to "beIN Sports Connect 4", "|US| beIN SPORTS XTRA" to "beIN Sports Xtra",
            "|US| XITE 60S & 70S GROOVE" to "XITE 60s & 70s Groove", "|US| THE INCREDIBLE DR. POL" to "The Incredible Dr. Pol", "|US| THE BOB ROSS CHANNEL" to "The Bob Ross Channel", "|US| MLB NETWORK (SP)" to "MLB Network (SP)", "|US| PARAMOUNT+ WHIT SHOWTIME (EAST)" to "Paramount+ With Showtime East", "|US| THE WALKING DEAD" to "The Walking Dead",
        )) assertEquals(raw, shown, Names.channel(raw).name)
    }

    @Test fun `one brand is written one way`() {
        for ((raw, want) in listOf(
            "|CA| ICI Radio Canada Moncton" to "ICI Télé Moncton", "|CA| ICI RADIO-CANADA TÉLÉ OTTAWA HD" to "ICI Télé Ottawa", "|CA| Noovo Sherbrooke (CFKS-TV)" to "Noovo Sherbrooke", "|CA| BBC EARTH CA" to "BBC Earth", "|CA| BBC CANADA" to "BBC Canada", "|CA| Global Regina News" to "Global News Regina",
            "|CA| MSNBC HD" to "MS NOW", "|CA| YES TV HD" to "YES TV", "|CA| EWTN" to "EWTN", "|CA| MuchMusic" to "Much", "|CA| Vision" to "Vision TV", "|CA| ABCHV" to "ABCHV",
            "|US| MTV W" to "MTV West", "|US| CINEMAX (WEST)" to "Cinemax West", "|US| beIN SPORTS 4" to "beIN Sports 4", "|US| BEIN SPORT 1" to "beIN Sports 1", "MLB TEAMS : Chicago Cubs  (CHC) HD" to "Chicago Cubs", "MLB Chicago Cubs (CHC) (F)" to "Chicago Cubs", "|US| C-SPAN 2 HD" to "C-SPAN 2",
            "|US| SPECTRUM NEWS 1 - (KENTUCKY) - COVINGTON" to "Spectrum News 1 Covington, Kentucky", "|US| SPECTRUM NEWS 1 - (MA) WORCESTER" to "Spectrum News 1 Worcester, Massachusetts", "|US| Spectrum News 13" to "Spectrum News 13", "|US| SPECTRUM NEWS 1 - TOLEDO/LIMA" to "Spectrum News 1 Toledo/Lima",
            "|US| The Walking Dead HD" to "The Walking Dead", "|US| THE PRICE IS RIGHT FHD (S)" to "The Price Is Right", "|US| NYPD BLUE HD" to "NYPD Blue", "|US| FIMRISE SCI-FI" to "FilmRise Sci-Fi", "|US| NFL Red Zone (Only Available On Sunday)" to "NFL RedZone",
        )) assertEquals(raw, want, Names.channel(raw).name)
        assertEquals("with or without The, one channel", key("|US| The Walking Dead"), key("|US| WALKING DEAD HD"))
        assertEquals(key("|CA| Vision TV"), key("|CA| VISION")); assertEquals(key("|CA| MS NOW"), key("|CA| MSNBC HD"))
    }

    @Test fun `dividers are not channels`() {
        for (s in listOf("✦ ✦ ✦  SPORTS REPLAY ✦ ✦ ✦", "##### SPORTS #####", "------", "✦✦✦ CANADA ✦✦✦", "=== NEWS ===")) assertTrue(s, Names.isDivider(s))
        for (s in listOf("CBC", "A&E", "E!", "#1 Hits")) assertFalse(s, Names.isDivider(s))
    }

    private val halifax = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, halifax)
    private fun event(raw: String, place: String = "CA") = Events.read(raw, place, halifax, now)
    private fun at(h: Int, m: Int = 0, day: Int = 20) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, halifax).toInstant().toEpochMilli()

    @Test fun `events are read however the service writes them`() {
        for ((raw, want) in listOf(
            "|CA| NHL PPV 04: Canadiens vs Bruins @ 7:00 PM ET" to Event("Canadiens vs Bruins", "NHL PPV 4", false, at(20)),
            "NHL: Philadelphia vs Boston @ Dec 20 1:00 PM :Sportsnet+  13" to Event("Philadelphia vs Boston", "NHL  ·  Sportsnet+ 13", false, at(14)),
            "Next | 2026-12-20 | 14:00 (GMT) | Torino vs. Cagliari | Lega Serie A | CA" to Event("Torino vs. Cagliari", "Lega Serie A", false, at(10)),
            "Next | 20:12 (GMT) | Venezia vs. Monza | all | PRIME-CA" to Event("Venezia vs. Monza", "Prime Video", false, at(16, 12)),
            "CA (SN+ 020) | Anaheim @ Edmonton (2026-12-20 19:00:00)" to Event("Anaheim @ Edmonton", "Sportsnet+ 20", false, at(20)),
            "PRIME CA 13|  Brighton vs. Ipswich (2026-12-20 08:43:00)" to Event("Brighton vs. Ipswich", "Prime Video 13", false, at(9, 43)),
            "|US| Serie A: Atalanta vs Napoli @ Dec 20 2:00 PM :Paramount+  12" to Event("Atalanta vs Napoli", "Serie A  ·  Paramount+ 12", false, at(15)),
            "PRIME CA 28|  Final | France vs. Germany (2026-12-20 11:48:00)" to Event("France vs. Germany", "Final  ·  Prime Video 28", false, at(12, 48)),
            "P+ US 37|  English Football League - Millwall vs. Wolves (2026-12-22 11:50:00)" to Event("Millwall vs. Wolves", "English Football League  ·  Paramount+ 37", false, at(12, 50, 22)),
            "STAN 25|  4K • Chelsea v Aston Villa - Premier League Matchweek 16 2026/2027 (2026-12-21 14:50:42)" to Event("Chelsea v Aston Villa", "Premier League Matchweek 16  ·  Stan Sport 25", false, at(15, 50, 21)),
            "Next | 2026-12-20 | 18:00 (GMT) | NO @ TB, JAX @ HOU | NFL Game Pass | CA" to Event("NO @ TB, JAX @ HOU", "NFL Game Pass", false, at(14)),
            "Pay Per View 5 WWE Friday Night SmackDown 8PM" to Event("Pay Per View 5 WWE Friday Night SmackDown", "", false, at(21)),
            "NFL  | 12 - 4:05pm Jets at Cardinals" to Event("Jets at Cardinals", "NFL", false, at(17, 5)),
            "Clubber 10: Rathmore vs East Kerry | Sat 26th 2:00PM" to Event("Rathmore vs East Kerry", "Clubber 10", false, at(15, 0, 26)),
        )) assertEquals(raw, want, event(raw))
        assertEquals("a British service keeps British time", at(9, 50), event("STAN 24|  Nottingham Forest v Everton (2026-12-20 13:50:42)", "UK").starts)
    }

    @Test fun `finished, blank and placeholder events are dropped`() {
        for (s in listOf("CA| NHL PPV 05:", "CA| NHL PPV 06 | NO EVENT STREAMING", "CA (SN+ 061) |  (2098-12-31 08:00:36)", "(CA) (Dazn 015) | Leipzig vs. Stuttgart (2025-11-01 10:30:05)", "WHL TV 16: Round 2 - Game 2: POR @ EVT | GAME REPLAYS | Sat Apr 12th 9:05PM",
            "WHL 18: Portland @ Seattle - #583 | Sun 16th 2:05AM", "TC+ 5 (D): 01/11 1:00pm,Bopanna R / Ebden M - Koolhof W / Mektic N", "End | Dolphins vs. Packers | all | PRIME-CA", "Football Event 38ⓧ: No Scheduled Event", "Flo (FLSP) 10: 2023 WSF Grand Nationals - 02/12 13:00")) assertTrue(s, event(s).empty)
        assertTrue(Events.blank(":SEC+  92")); assertTrue(Events.blank("Flo (FLSP) 243:")); assertFalse(Events.blank("NBA TV"))
        assertEquals("Doors 7:30 PM", Names.localTimes("Doors 7:30 PM", halifax, now))
    }

    @Test fun `stations are one name whichever way they are written`() {
        val raw = listOf("|US| CBS 8 (WKBT) La Crosse ᴴᴰ", "WI | La Crosse | CBS WKBT", "|US| CBS 8 ᴴᴰ [LA CROSSE]", "CA | Eureka | CBS KVIQ", "|CA| CBC HALIFAX HD")
        val c = Merge.channels(raw.mapIndexed { i, n -> RawChannel(i + 1, n, "", i, "", "", 0) }.asSequence(), emptyMap(), listOf("CA", "US"), null)
        assertEquals(listOf("CBC Halifax", "CBS 8 La Crosse, WI", "CBS Eureka, CA"), c.map { it.name })
        assertEquals(3, c[1].sources.size)
        assertEquals("CA before a town means California", "US", c[2].place)
    }

    @Test fun `the collection's logo wins over a provider's wrong one`() {
        Logos.source = { "CA:family|canada/family-ca\nCA:familyjr|canada/family-jr-ca\nUS:eentertainment|united-states/e-entertainment-us".reader().buffered() }
        val c = Merge.channels(sequenceOf(RawChannel(1, "CA| FAMILY CHANNEL EAST HD", "", 1, "http://x.test/hbo-family.png", "", 0)), emptyMap(), listOf("CA"), null)
        assertEquals("e-entertainment-us.png", Logos.exact("E!", "CA").substringAfterLast('/')); assertEquals("", Logos.exact("W", "CA"))
        Logos.source = { null }
        assertEquals("family-ca.png", c[0].logo.substringAfterLast('/'))
    }

    @Test fun `a picture shared by many brands is nobody's logo`() {
        Logos.source = { "CA:tsn1|canada/tsn-1-ca\nCA:ctv|canada/ctv-ca\nUS:call:wkbt|united-states/us-local/cbs-8-wkbt-us\nUS:cbs|united-states/cbs-us".reader().buffered() }
        val bell = "http://x.test/images?q=bell"
        val raw = listOf("CA| TSN 1 HD" to bell, "CA| CTV ATLANTIC HD" to bell, "CA| SHOWCASE HD" to bell, "CA| SLICE HD" to "http://x.test/slice.png", "CA| BRAVO HD" to "http://x.test/canada-flag.png", "|US| CBS 8 (WKBT) La Crosse" to "", "|US| CBS 4 (WBZ) Boston" to "")
        val c = Merge.channels(raw.mapIndexed { i, (n, l) -> RawChannel(i + 1, n, "", i, l, "", 0) }.asSequence(), emptyMap(), listOf("CA", "US"), null).associate { it.name to it.logo.substringAfterLast('/') }
        Logos.source = { null }
        assertEquals(mapOf("TSN 1" to "tsn-1-ca.png", "CTV Atlantic" to "ctv-ca.png", "Showcase" to "", "Slice" to "slice.png", "Bravo" to "", "CBS 8 La Crosse, WI" to "", "CBS 4 Boston" to "cbs-us.png")
            .let { it - "CBS 8 La Crosse, WI" + ("CBS 8 La Crosse" to "cbs-8-wkbt-us.png") }, c)
    }

    @Test fun `titles lose what a provider glued on`() {
        for ((raw, want) in listOf("EN - Violent Night 2 - 2026 CAM" to ("Violent Night 2" to 2026), "EN - Avengers : Doomsday (2026) CAM V2" to ("Avengers: Doomsday" to 2026), "EN - Primate -TS- 2026" to ("Primate" to 2026),
            "EN - Dabbe - 2006 SUB" to ("Dabbe" to 2006), "AZ - Viduthalai: Part II (-2024)" to ("Viduthalai: Part II" to 2024), "EN - Cam (2018)" to ("Cam" to 2018),
            "Altı Üstü İstanbul esub" to ("Altı Üstü İstanbul" to 0), "Uzak Şehir ESUB (2024)" to ("Uzak Şehir" to 2024), "Uzak Deniz (2026) esub" to ("Uzak Deniz" to 2026))) assertEquals(raw, want, Names.title(raw).let { it.name to it.year })
        assertTrue(Names.filmedInCinema("EN - Violent Night 2 - 2026 CAM")); assertFalse(Names.filmedInCinema("EN - Cam (2018)")); assertFalse(Names.filmedInCinema("EN - Violent Night 2 - 2026"))
        for ((raw, want) in listOf("NRC - Occupation: Rainfall  (2021)" to ("Occupation: Rainfall" to 2021), "EN -4k If You Were the Last - 2024" to ("If You Were the Last" to 2024), "EN -4K EN -4K Rumble 4K (2021)" to ("Rumble" to 2021),
            "EN - Top Gun: Maverick - 2022_eng" to ("Top Gun: Maverick" to 2022), "Intimacy (2022)) NF" to ("Intimacy" to 2022), "AZ - Sonu.Ke.Titu.2018" to ("Sonu Ke Titu" to 2018), "CA - Christine.1983.1983.1080p.CRAV.WEB-DL.AAC2.0.H.264-NOGRP" to ("Christine" to 1983),
            "The Brave-eng" to ("The Brave" to 0), "WWE.RAW.2026.07.06" to ("WWE Raw – July 6, 2026" to 0), "Norway vs Senegal 22.06.2026" to ("Norway vs Senegal – June 22, 2026" to 0), "EN - Wrong Turn 2021 (2021)" to ("Wrong Turn" to 2021),
            "EN - Death to 2021 - 2021" to ("Death to 2021" to 2021), "EN - EN - David Copperfield (2019) - David Copperfield Collection" to ("David Copperfield" to 2019), "NRC - R.I.P.D. (2013)" to ("R.I.P.D." to 2013), "black-ish_eng" to ("black-ish" to 0)))
            assertEquals(raw, want, Names.title(raw).let { it.name to it.year })
    }

    @Test fun `movie copies share a key and keep the year`() {
        val a = Names.title("EN - The Matrix (1999) 4K")
        val b = Names.title("|EN| The Matrix - 1999 [MULTI-SUB]")
        assertEquals("The Matrix", a.name); assertEquals(1999, a.year)
        assertEquals(a.key to a.year, b.key to b.year)
        assertEquals(2160, a.quality.height)
        assertEquals(2160, Names.title("|4K| Dune (2021)").quality.height)
        assertEquals("Avengers: Doomsday", Names.title("EN - Avengers : Doomsday (2026)").name)
        assertEquals("1917" to 2019, Names.title("1917 (2019)").let { it.name to it.year })
        assertEquals("2012", Names.title("2012").name)
        assertEquals("Blade Runner 2049" to 2017, Names.title("EN| Blade Runner 2049 (2017)").let { it.name to it.year })
    }

    @Test fun `categories lose their decoration`() {
        assertEquals("Kids", Names.category("|EN| ✪ KIDS 4K").name)
        assertEquals("CA", Names.category("CA| ✪ BELL SPORT").place)
        assertEquals(Places.QUEBEC, Names.category("|CA| ✪ QUEBEC SPORT").place)
        assertEquals(Places.ADULT, Names.category("XXX | ✪ FOR ADULTS 2023").place)
        assertEquals(Places.ADULT, Names.category("|+18| ✪ CLIPS").place)
        assertEquals(Places.ANY, Names.category("✪ ORIGINAL NETFLIX 4K  MULTI").place)
    }

    @Test fun `topics come from the category, then the channel`() {
        fun t(c: String, n: String) = Names.category(c).let { Topic.of(it.name, it.place, n) }
        assertEquals(Topic.SPORTS, t("|CA| ✪ BELL TSN", "TSN 1"))
        assertEquals(Topic.EVENTS, t("|CA| ✪ OHL PPV", "OHL 1"))
        assertEquals(Topic.LOCAL, t("|CA| ✪ LOCALS CH", "CBC Halifax"))
        assertEquals(Topic.NEWS, t("|CA| ✪ CANADA SD", "CP24"))
        assertEquals(Topic.KIDS, t("|CA| ✪ BELL CANADA", "Treehouse"))
        assertEquals(Topic.ENTERTAINMENT, t("|CA| ✪ ENGLISH CH", "Showcase"))
        assertEquals(Topic.LOOPS, t("|US| ✪ BOX OFFICE 24/7", "Friends"))
        assertEquals("a national news channel is news, whatever shelf it came on", Topic.NEWS, t("|CA| ✪ LOCALS CH", "CBC News Network")); assertEquals(Topic.NEWS, t("|CA| ✪ LOCALS CH", "Global News Calgary"))
        assertEquals(Topic.LOCAL, t("|CA| ✪ CANADA SD", "ICI Télé Moncton")); assertEquals(Topic.LOCAL, t("|CA| ✪ CANADA SD", "Noovo Gatineau")); assertEquals(Topic.ENTERTAINMENT, t("|CA| ✪ LOCALS CH", "CTV Life"))
        assertEquals("a network's main feed isn't news", Topic.ENTERTAINMENT, t("|US| ✪ NEWS", "NBC")); assertEquals(Topic.SPORTS, t("|CA| ✪ NEWS", "RDS Info Sports")); assertEquals(Topic.ENTERTAINMENT, t("|US| ✪ NEWS", "Netflix Series info"))
    }

    /** Local check against a real provider's category names; the list never enters the project. */
    @Test fun `real category list folds down`() {
        val f = System.getProperty("dial.categories")?.let(::File)?.takeIf { it.exists() } ?: return
        val all = f.readLines().filter { it.isNotBlank() }
        val p = all.map { it to Names.category(it) }
        println("untagged: " + p.filter { it.second.place == null }.map { it.first })
        println("odd names: " + p.filter { it.second.name.any { c -> c == '|' || c == '✪' } }.map { it.second.name })
        for (c in listOf("CA", Places.QUEBEC, "US", "EN", "IN")) {
            println("== $c"); p.filter { it.second.place == c }.groupBy { Topic.of(it.second.name, c, "") }.toSortedMap().forEach { (t, l) -> println("  $t: " + l.joinToString(" · ") { it.second.name }) }
        }
    }
}
