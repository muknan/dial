package app.dial.tv

import app.dial.tv.core.Logos
import app.dial.tv.core.Merge
import app.dial.tv.core.Names
import app.dial.tv.core.OnTv
import app.dial.tv.core.Packs
import app.dial.tv.core.RawChannel
import app.dial.tv.core.Region
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.time.Instant

/** Writes what this device makes of the pretend provider's list, for the web app's check to compare itself with. */
class SameRulesTest {
    private val at = Instant.parse("2026-12-19T23:20:00Z").toEpochMilli()

    @Test fun `what the rules make of a whole list`() {
        val logos = File("../shared/assets/logos.txt"); Logos.source = { logos.bufferedReader() }
        val p = FakeProvider(); val cats = p.liveCats.entries.associate { "${it.key}" to it.value }
        val raw = p.names().mapIndexed { i, (n, c) -> RawChannel(1000 + i, n, c, i + 1, "http://pictures.test/${i % 40}.png", "", 0) }
        val parsed = cats.mapValues { Names.category(it.value) }; val places = listOf("CA", "US", "UK")
        val out = Merge.channels(raw.asSequence(), parsed, places, Region.ATLANTIC, true, at)
        val shows = p.titles().map { (n, k) -> Names.title(n, k).let { listOf(n, k, it.place, it.name, it.key, it.year, it.quality.height) } }
        val on = listOf("Movie: Dune (2021)", "NHL Hockey: Canadiens at Bruins", "Late Movie: The Long Tide", "Paid Programming", "Coronation Street ᴺᵉʷ", "The Office (NEW)")
        File(System.getProperty("dial.same") ?: return).apply { parentFile.mkdirs() }.writeText(JSONObject().apply {
            put("at", at); put("cats", JSONObject(cats)); put("places", JSONArray(places))
            put("rows", JSONArray(raw.map { JSONArray(listOf(it.streamId, it.name, it.categoryId, it.num, it.logo)) }))
            put("channels", JSONArray(out.map { c -> JSONArray(listOf(c.key, c.name, c.place, c.topic.name, c.logo, c.number, c.slot, c.inRegion, c.starts, c.sources.joinToString(",") { "${it.streamId}:${it.quality.height}:${it.quality.fps}" })) }))
            put("packs", JSONArray(Packs.of(places, out, emptySet(), emptySet()).map { JSONArray(listOf(it.id, it.name, it.channels.joinToString(",") { c -> c.key })) }))
            put("titles", JSONArray(shows.map { JSONArray(it) })); put("on", JSONArray(on.map { t -> OnTv.read(t).let { (n, y) -> JSONArray(listOf(t, n, y, OnTv.named(t), OnTv.saysFilm(t))) } }))
        }.toString()); Logos.source = { null }
    }
}
