package app.dial.tv.core

/** A ready-made list: the best-known channels of one kind, in the order people expect them. */
class Pack(val id: String, val name: String, val channels: List<Channel>)

/**
 * The line-ups behind the ready-made lists. A provider never has every channel named here, and a list shows only what it
 * does have; "A~B" means the first of the two that exists. Each channel is looked for in the list's own country first.
 */
object Packs {
    private class Recipe(val id: String, val name: String, val places: List<String>, names: String) { val wants = names.split('|').map { w -> w.split('~').map(Names::fold) } }
    private val ca = listOf("CA"); private val us = listOf("US", "CA"); private val fr = listOf(Places.QUEBEC, "CA"); private val uk = listOf("UK")

    private val recipes = listOf(
        Recipe("ca.local", "Local TV", ca, "Citytv Toronto~Citytv|CHCH|Yes TV|APTN"),
        Recipe("ca.sports", "Sports (CA)", ca, "TSN 1|TSN 2|TSN 3|TSN 4|TSN 5|Sportsnet East|Sportsnet Ontario|Sportsnet 1|Sportsnet 360|Sportsnet West|Sportsnet Pacific|Sportsnet World|NFL Network|NBA TV|MLB Network|Golf Channel|OneSoccer|beIN Sports|Fight Network"),
        Recipe("ca.movies", "Movies (CA)", ca, "Crave 1|Crave 2|Crave 3|Crave 4|HBO 1|HBO 2|Starz 1|Starz 2|Hollywood Suite 70s|Hollywood Suite 80s|Hollywood Suite 90s|Hollywood Suite 00s|Super Channel Fuse|Super Channel Heart & Home|Super Channel Vault|AMC|TCM|MovieTime|Silver Screen Classics"),
        Recipe("ca.shows", "TV shows (CA)", ca, "Showcase|W Network|CTV Drama|CTV Comedy|CTV Sci-Fi|USA Network|Bravo|FX|FXX|A&E|E!|Slice|Paramount Network|Lifetime|OWN|DTOUR|DejaView|Adult Swim|Much"),
        Recipe("ca.kids", "Kids (CA)", ca, "Treehouse|YTV|Disney Channel|Disney Jr|Disney XD|Cartoon Network|Nickelodeon|Teletoon~Tele Toon East|WildBrainTV|Boomerang~Boomerang Network"),
        Recipe("ca.news", "News (CA)", ca, "CBC News Network|CTV News|Global News National~Global News|CP24|The Weather Network|BNN Bloomberg|CNN|BBC World News~BBC News|Fox News|MS NOW~MSNBC|CNBC|CPAC"),
        Recipe("ca.home", "Home and food (CA)", ca, "HGTV|Food Network|Flavour Network|Home Network|TLC|Cooking Channel|DIY|Cottage Life|Makeful|Gusto"),
        Recipe("ca.docs", "Documentaries (CA)", ca, "Discovery|History|National Geographic|Nat Geo Wild|Animal Planet|History 2|Smithsonian|Love Nature|BBC Earth|Documentary|Discovery Science|Crime + Investigation|Investigation Discovery~Discovery Id"),
        Recipe("ca.french", "French (CA)", fr, "ICI Télé~ICI Radio Canada Moncton|TVA~TVA Montreal|Noovo~Noovo Montreal (CFJP-TV)|Télé-Québec|RDS|RDS 2|TVA Sports|TVA Sports 2|ICI RDI|LCN|Super Écran 1|Canal D|Canal Vie|Z Télé|Unis TV|TFO|Télétoon|Yoopa"),
        // Boston's stations are the American ones Atlantic Canada has always had on cable.
        Recipe("us.networks", "Big networks (US)", us, "ABC 5 Boston~WCVB ABC Boston~ABC Boston~ABC|CBS Boston~CBS 4 Boston~CBS|NBC 10 Boston Ma~NBC Boston~NBC|Fox 25 Boston~Fox Boston~Fox|PBS Boston~PBS|CW 56 Boston~CW|TNT|TBS|USA Network|Comedy Central|Syfy"),
        Recipe("us.sports", "Sports (US)", us, "ESPN|ESPN 2|Fox Sports 1|Fox Sports 2|NFL Network|NFL RedZone|NHL Network|NBA TV|MLB Network|NESN|CBS Sports|NBC Sports Boston|Golf Channel|Tennis~Tennis Channel|ESPNU|ESPN News|Big Ten Network|SEC Network|ACC Network"),
        Recipe("us.movies", "Movies (US)", us, "HBO (East)~HBO East~HBO|HBO 2 East~HBO 2|HBO Comedy|HBO Signature|Showtime|Showtime 2|Starz|Starz Cinema|Cinemax|Cinemax Action Max~Actionmax|AMC|FX Movies|TCM|Hallmark Channel|Hallmark Movies Mysteries~Hallmark Mystery|Lifetime Movie Network|Sony Movies"),
        Recipe("uk.tv", "Big channels (UK)", uk, "BBC 1|BBC 2|ITV 1~ITV|Channel 4|Channel 5|ITV 2|ITV 3|ITV 4|BBC 3|BBC 4|E4|Film4|Dave|Sky Atlantic|Sky Max|Sky News|BBC News"),
        Recipe("uk.sports", "Sports (UK)", uk, "Sky Sports Main Event|Sky Sports Premier League|Sky Sports Football|Sky Sports Cricket|Sky Sports Golf|Sky Sports F1|Sky Sports Action|Sky Sports News|TNT Sports 1|TNT Sports 2|TNT Sports 3|TNT Sports 4"),
    )
    private const val FEWEST = 3

    /** The lists worth offering to someone who chose [places]: in that order, and only those with a few channels in them. [out] holds "list/channel" for what the viewer took out. */
    fun of(places: List<String>, channels: List<Channel>, hidden: Set<String>, out: Set<String>): List<Pack> {
        val byKey = HashMap<String, Channel>(channels.size * 2)
        for (c in channels) if (!c.isEvent && c.topic != Topic.ADULT && c.key !in hidden) byKey[c.key] = c
        return places.flatMap { p -> recipes.filter { it.id.startsWith(p, true) } }.mapNotNull { r ->
            val near = if (r.id == "ca.local") channels.filter { it.inRegion && it.topic == Topic.LOCAL && it.key in byKey }.take(8) else emptyList()
            val found = (near + r.wants.mapNotNull { w -> w.firstNotNullOfOrNull { n -> r.places.firstNotNullOfOrNull { byKey["$it:$n"] } } }).distinctBy { it.key }
            if (found.size < FEWEST) null else Pack(r.id, r.name, found.filter { "${r.id}/${it.key}" !in out })
        }
    }
}
