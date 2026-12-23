package app.dial.tv.data

import app.dial.tv.core.Channel
import app.dial.tv.core.Games
import app.dial.tv.core.Lineup
import app.dial.tv.core.Names
import app.dial.tv.core.Topic
import app.dial.tv.core.Places

/** What's worth watching this minute: a handful for the big card on Home, and the rows under it. */
class OnNow(val picks: List<NowItem>, val movies: List<NowItem>, val sports: List<NowItem>, val kids: List<NowItem>)

/** The well-known channels of the viewer's countries, their own area first: what most people would pick as favourites. */
fun wellKnown(lib: Library, most: Int = 60): List<Channel> {
    val v = lib.visible.filter { !it.isEvent && it.topic != Topic.ADULT && it.topic != Topic.LOOPS }
    val places = lib.prefs.places
    fun rank(c: Channel) = Lineup.rank("${c.place}:${Names.fold(c.name)}")
    val near = v.filter { it.inRegion && it.topic == Topic.LOCAL }
    val named = places.flatMapIndexed { i, p -> v.filter { it.place == p && rank(it) < Lineup.UNKNOWN }.sortedBy(::rank).take(if (i == 0) most * 2 / 3 else most / 4) }
    val known = (near + named).distinctBy { it.key }
    return (if (known.size >= 12) known else (known + v.filter { it.place == places.firstOrNull() || it.place == Places.ANY }).distinctBy { it.key }).distinctBy { Names.fold(it.name) }.take(most)
}

/** Runs off the main thread. Only looks at channels somebody here might know, so it stays quick with thousands of them. */
fun whatsOn(lib: Library): OnNow {
    val t = lib.clock()
    val visible = lib.visible
    val known = wellKnown(lib, 120)
    val knownAt = known.withIndex().associate { it.value.key to it.index }
    val chosen = lib.chosen; val listed = chosen.flatMap { it.channels }; val inLists = listed.mapTo(HashSet()) { it.key }
    val favs = lib.favs.toSet(); val recents = lib.recents.take(8).toSet()
    val first = lib.prefs.places.firstOrNull()
    fun item(c: Channel): NowItem? { val p = lib.nowOn(c, t) ?: return null; return if (p.title.isBlank()) null else NowItem(c, p, lib.covers.quick(c, p)) }
    fun left(x: NowItem) = x.programme!!.stop - t
    fun gone(x: NowItem) = (t - x.programme!!.start).toDouble() / (x.programme.stop - x.programme.start)

    fun score(x: NowItem): Double {
        val c = x.channel; val p = x.programme!!; val title = x.cover.title
        var s = 0.0
        if (c.key in favs) s += 45
        if (c.key in recents) s += 15
        if (c.key in inLists) s += 22
        if (c.inRegion) s += 12
        if (c.place == first) s += 10
        knownAt[c.key]?.let { s += 12 - it * 8.0 / 120 }
        if (title != null) s += 18 + title.rating
        else if (!x.cover.empty) s += 12
        if (c.topic == Topic.SPORTS && Games.isOne(p.title)) s += 24
        if (c.topic == Topic.NEWS) s -= 12
        if (c.topic == Topic.KIDS) s -= 8
        if (gone(x) < .25) s += 8
        if (gone(x) > .8) s -= 30
        return s
    }
    val mine = (lib.favs + lib.recents).mapNotNull(lib.byKey::get).filter { it.key !in lib.hidden && !it.isEvent && it.topic != Topic.ADULT }
    val picks = (mine + listed + known).distinctBy { it.key }.mapNotNull(::item).filter { Covers.named(it.programme!!.title) && left(it) > 8 * 60_000 }
        .sortedByDescending(::score).distinctBy { Names.fold(it.programme!!.title) }.take(8)

    val places = lib.prefs.places.take(3)
    val knownFirst = compareBy<Channel>({ knownAt[it.key] ?: 999 }, { places.indexOf(it.place).let { i -> if (i < 0) 9 else i } })
    val movies = visible.asSequence().filter { it.place in places && it.topic in setOf(Topic.MOVIES, Topic.ENTERTAINMENT, Topic.LOCAL, Topic.DOCS) }
        .filter { c -> lib.nowOn(c, t)?.let { Covers.isFilm(it) && it.stop - it.start <= 240 * 60_000L && it.stop - t > 20 * 60_000 && Covers.named(it.title) } == true }
        .sortedWith(knownFirst).distinctBy { Names.fold(lib.nowOn(it, t)!!.title) }.take(160).mapNotNull(::item)
        .filter { it.cover.title?.kind == Kind.MOVIE || it.channel.topic == Topic.MOVIES }
        .sortedBy { if (it.cover.title != null) 0 else if (!it.cover.empty) 1 else 2 }.take(20).toList()
    val kids = visible.filter { it.place in places && it.topic == Topic.KIDS }.sortedWith(knownFirst).mapNotNull(::item).filter { Covers.named(it.programme!!.title) }
        .distinctBy { Names.fold(it.programme!!.title) }.take(16)
    val sports = lib.sportNow().map { m -> NowItem(m.channel, m.programme, m.programme?.let { lib.covers.quick(m.channel, it) } ?: NowItem.NONE) }

    // Before the guide arrives there's still a channel to offer.
    val fallback = (mine + known).ifEmpty { visible }.distinctBy { it.key }.take(5).map { NowItem(it, lib.nowOn(it, t)) }
    return OnNow(picks.ifEmpty { fallback }, movies, sports, kids)
}
