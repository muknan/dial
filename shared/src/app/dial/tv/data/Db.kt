package app.dial.tv.data

import app.dial.tv.core.Channel
import app.dial.tv.core.Names
import app.dial.tv.core.Parsed
import app.dial.tv.core.Quality
import app.dial.tv.core.Source
import app.dial.tv.core.Topic

/** A movie or show as it appears on a shelf. */
data class Title(
    val kind: Kind, val key: String, val name: String, val year: Int, val poster: String, val rating: Float, val added: Long,
    val height: Int = 0, val plot: String = "", val genre: String = "", val backdrop: String = "", val cast: String = "",
)

data class TitleSource(val id: Int, val ext: String, val quality: Quality, val place: String, val rawName: String)
data class Shelf(val id: String, val name: String, val place: String, val count: Int)

/** Something half-watched. [titleKey] is the movie or the show it belongs to. */
data class Progress(
    val titleKey: String, val kind: Kind, val streamId: Int, val ext: String, val name: String, val poster: String,
    val season: Int, val episode: Int, val label: String, val position: Long, val duration: Long, val at: Long,
) {
    val done: Boolean get() = duration > 0 && position >= duration * 0.94
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

data class Reminder(val channelKey: String, val channelName: String, val title: String, val start: Long, val stop: Long)

enum class Sort(val label: String, val sql: String) {
    NEWEST("Newest first", "added DESC, sort"),
    RATED("Top rated", "rating DESC, year DESC, sort"),
    YEAR("Release year", "year DESC, added DESC, sort"),
    AZ("A to Z", "sort"),
}

class Db(private val sql: Sql) : AutoCloseable by sql {
    private class Ask(val sql: Sql, val text: String, val args: List<String>) { fun <T> all(row: (Sql.Row) -> T): List<T> = sql.all(text, args, row) }
    private fun q(text: String, vararg a: Any) = Ask(sql, text, a.map { it.toString() })
    private fun run(text: String, vararg a: Any) = sql.run(text, *a)
    private fun tx(block: () -> Unit) = sql.tx(block)

    private fun flags(x: Quality) = (if (x.hevc) 1 else 0) or (if (x.raw) 2 else 0) or (if (x.backup) 4 else 0)
    private fun quality(h: Int, fps: Int, f: Int) = Quality(h, fps, f and 1 != 0, f and 2 != 0, f and 4 != 0)

    // ---- Channels ----

    /** Saves the new list. What the viewer said about a channel follows it to its new name; the answer is which names became which. */
    fun replaceChannels(list: List<Channel>): Map<String, String> {
        val was = q("SELECT channel,stream FROM source").all { it.text(0) to it.int(1) }.groupBy({ it.first }, { it.second })
        val at = HashMap<Int, String>(); for (x in list) for (y in x.sources) at[y.streamId] = x.key
        val here = list.mapTo(HashSet()) { it.key }
        // Only to a name that is itself new: joining a channel that was already there must not hide that one too.
        val moved = was.filterKeys { it !in here }.mapNotNull { (k, streams) -> streams.firstNotNullOfOrNull { at[it] }?.takeIf { it !in was }?.let { k to it } }.toMap()
        save(list)
        tx { for ((from, to) in moved) { run("UPDATE OR IGNORE hidden SET key=? WHERE key=?", to, from); run("UPDATE OR IGNORE pinned SET key=? WHERE key=?", to, from); run("UPDATE OR IGNORE reminder SET channel=? WHERE channel=?", to, from) } }
        return moved
    }

    private fun save(list: List<Channel>) = tx {
        run("DELETE FROM channel"); run("DELETE FROM source")
        val c = sql.prepare("INSERT OR REPLACE INTO channel VALUES(?,?,?,?,?,?,?,?,?,?)")
        val s = sql.prepare("INSERT OR REPLACE INTO source VALUES(?,?,?,?,?,?,?,?)")
        for (x in list) {
            c.run(x.key, x.name, x.place, x.topic.name, x.logo, x.epgId, "${x.number}", x.slot, if (x.inRegion) "1" else "0", "${x.starts}")
            for (y in x.sources) {
                s.run("${y.streamId}", x.key, y.rawName, "${y.quality.height}", "${y.quality.fps}", "${flags(y.quality)}", y.epgId, "${y.archiveDays}")
            }
        }
        // A provider renaming a channel mustn't lose it as a favourite: follow the stream it was saved with.
        for (t in listOf("fav", "recent")) {
            val live = if (t == "fav") "kind='LIVE' AND " else ""
            run("UPDATE OR IGNORE $t SET key=(SELECT channel FROM source WHERE source.stream=$t.stream) WHERE ${live}key NOT IN (SELECT key FROM channel) AND stream IN (SELECT stream FROM source)")
        }
    }

    fun channels(): List<Channel> {
        val sources = q("SELECT s.channel,s.stream,s.raw,s.height,s.fps,s.flags,s.epg,s.archive,IFNULL(h.height,0),IFNULL(h.failed,0) FROM source s LEFT JOIN health h ON h.stream=s.stream").all {
            it.text(0) to Source(it.int(1), it.text(2), quality(it.int(3), it.int(4), it.int(5)), it.text(6), it.int(7), it.int(8), it.long(9))
        }.groupBy({ it.first }, { it.second })
        return q("SELECT key,name,place,topic,logo,epg,number,slot,region,starts FROM channel ORDER BY rowid").all { c ->
            sources[c.text(0)]?.let { Channel(c.text(0), c.text(1), c.text(2), Topic.valueOf(c.text(3)), c.text(4), c.text(5), it, c.int(6), c.text(7), c.int(8) == 1, c.long(9)) }
        }.filterNotNull()
    }

    fun measured(stream: Int, height: Int) = run("INSERT OR REPLACE INTO health VALUES(?,?,0)", stream, height)
    fun failed(stream: Int, at: Long) = run("INSERT OR REPLACE INTO health VALUES(?,IFNULL((SELECT height FROM health WHERE stream=?),0),?)", stream, stream, at)
    fun pinned(): Map<String, Int> = q("SELECT key,stream FROM pinned").all { it.text(0) to it.int(1) }.toMap()
    fun pin(key: String, stream: Int?) = if (stream == null) run("DELETE FROM pinned WHERE key=?", key) else run("INSERT OR REPLACE INTO pinned VALUES(?,?)", key, stream)

    // ---- The viewer's own lists ----

    fun favs(kind: Kind): List<String> = q("SELECT key FROM fav WHERE kind=? ORDER BY pos", kind.name).all { it.text(0) }
    fun addFav(kind: Kind, key: String, stream: Int) = run("INSERT OR IGNORE INTO fav VALUES(?,?,(SELECT IFNULL(MAX(pos),0)+1 FROM fav),?)", kind.name, key, stream)
    fun removeFav(kind: Kind, key: String) = run("DELETE FROM fav WHERE kind=? AND key=?", kind.name, key)
    fun orderFavs(kind: Kind, keys: List<String>) = tx { keys.forEachIndexed { i, k -> run("UPDATE fav SET pos=? WHERE kind=? AND key=?", i, kind.name, k) } }
    fun hidden(): Set<String> = q("SELECT key FROM hidden").all { it.text(0) }.toSet()
    fun hide(key: String, on: Boolean) = if (on) run("INSERT OR IGNORE INTO hidden VALUES(?)", key) else run("DELETE FROM hidden WHERE key=?", key)
    fun unhideAll() = run("DELETE FROM hidden")
    fun recents(): List<String> = q("SELECT key FROM recent ORDER BY at DESC LIMIT 20").all { it.text(0) }
    fun watched(key: String, stream: Int, at: Long) = run("INSERT OR REPLACE INTO recent VALUES(?,?,?)", key, at, stream)
    fun clearHistory() = tx { run("DELETE FROM recent"); run("DELETE FROM progress") }
    fun follows(): List<String> = q("SELECT word FROM follow ORDER BY word COLLATE NOCASE").all { it.text(0) }
    fun follow(word: String, on: Boolean) = if (on) run("INSERT OR IGNORE INTO follow VALUES(?)", word) else run("DELETE FROM follow WHERE word=?", word)
    fun reminders(now: Long): List<Reminder> = q("SELECT channel,name,title,start,stop FROM reminder WHERE stop>CAST(? AS INTEGER) ORDER BY start", now).all { Reminder(it.text(0), it.text(1), it.text(2), it.long(3), it.long(4)) }
    fun remind(r: Reminder, on: Boolean) = if (on) run("INSERT OR REPLACE INTO reminder VALUES(?,?,?,?,?)", r.channelKey, r.channelName, r.title, r.start, r.stop) else run("DELETE FROM reminder WHERE channel=? AND start=?", r.channelKey, r.start)

    // ---- Guide ----

    fun addProgrammes(list: List<Programme>) = tx {
        val s = sql.prepare("INSERT OR REPLACE INTO programme VALUES(?,?,?,?,?,?,?)")
        for (p in list) { s.run(p.epgId, p.start, p.stop, p.title, p.about, p.episode, p.picture) }
    }
    fun trimGuide(before: Long) = run("DELETE FROM programme WHERE stop<?", before)
    fun clearGuide() = run("DELETE FROM programme")
    private fun prog(c: Sql.Row) = Programme(c.text(0), c.long(1), c.long(2), c.text(3), c.text(4), c.text(5), c.text(6))
    // Times go into the SQL as numbers: bound as text they would compare as text and match nothing.
    fun programmes(from: Long, until: Long): Map<String, List<Programme>> = q("SELECT epg,start,stop,title,'',episode,picture FROM programme WHERE start<$until AND start>${from - 12 * 3600_000L} AND stop>$from ORDER BY start").all(::prog).groupBy { it.epgId }
    fun programmes(epg: String, from: Long, until: Long): List<Programme> = q("SELECT epg,start,stop,title,about,episode,picture FROM programme WHERE epg=? AND start<$until AND stop>$from ORDER BY start", epg).all(::prog)
    fun findProgrammes(word: String, from: Long, until: Long, limit: Int = 60): List<Programme> = q("SELECT epg,start,stop,title,about,episode,picture FROM programme WHERE stop>$from AND start<$until AND title LIKE ? ESCAPE '\\' ORDER BY start LIMIT $limit", "%${like(word)}%").all(::prog)

    // ---- Movies and shows ----

    class Found(val parsed: Parsed, val raw: RawTitle, val place: String, val shelves: List<String>)

    /** [far] are the shelves meant for viewers in other countries: a title found only there comes after the rest. */
    fun replaceTitles(kind: Kind, shelves: List<Shelf>, found: Collection<List<Found>>, far: Set<String> = emptySet()) = tx {
        val k = kind.name
        for (t in listOf("title", "title_source", "shelf", "shelf_title")) run("DELETE FROM $t WHERE kind=?", k)
        val t = sql.prepare("INSERT OR REPLACE INTO title VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
        val s = sql.prepare("INSERT OR REPLACE INTO title_source VALUES(?,?,?,?,?,?,?,?,?)")
        val st = sql.prepare("INSERT OR IGNORE INTO shelf_title VALUES(?,?,?)")
        for (copies in found) {
            val lead = copies.first()
            val key = copies.firstOrNull { it.parsed.year > 0 }?.let { titleKey(it.parsed) } ?: titleKey(lead.parsed)
            fun pick(f: (RawTitle) -> String) = copies.firstNotNullOfOrNull { f(it.raw).takeIf(String::isNotBlank) }.orEmpty()
            val sort = lead.parsed.name.lowercase().removePrefix("the ").removePrefix("a ").trimStart { !it.isLetterOrDigit() }
            t.run(k, key, lead.parsed.name, sort, "${copies.maxOf { it.parsed.year }}", pick { it.poster }, "${copies.maxOf { it.raw.rating }}", "${copies.maxOf { it.raw.added }}",
                "${copies.maxOf { it.parsed.quality.height }}", pick { it.plot }, pick { it.genre }, pick { it.backdrop }, pick { it.cast }, if (copies.all { c -> c.shelves.isNotEmpty() && c.shelves.all(far::contains) }) "0" else "1")
            for (c in copies) {
                s.run(k, "${c.raw.id}", key, c.raw.ext, "${c.parsed.quality.height}", "${c.parsed.quality.fps}", "${flags(c.parsed.quality)}", c.place, c.raw.name)
                for (id in c.shelves) { st.run(k, id, key) }
            }
        }
        shelves.forEachIndexed { i, x ->
            run("INSERT OR REPLACE INTO shelf(kind,id,name,place,pos,count) VALUES(?,?,?,?,?,0)", k, x.id, x.name, x.place, i)
        }
        run("UPDATE shelf SET count=(SELECT COUNT(*) FROM shelf_title st WHERE st.kind=shelf.kind AND st.shelf=shelf.id) WHERE kind=?", k)
    }

    private val cols = "t.kind,t.key,t.name,t.year,t.poster,t.rating,t.added,t.height,t.plot,t.genre,t.backdrop,t.credits"
    private fun title(c: Sql.Row) = Title(Kind.valueOf(c.text(0)), c.text(1), c.text(2), c.int(3), c.text(4), c.real(5), c.long(6), c.int(7), c.text(8), c.text(9), c.text(10), c.text(11))

    fun shelves(kind: Kind): List<Shelf> = q("SELECT id,name,place,count FROM shelf WHERE kind=? AND count>0 ORDER BY pos", kind.name).all { Shelf(it.text(0), it.text(1), it.text(2), it.int(3)) }
    fun titles(kind: Kind, shelf: String?, sort: Sort, limit: Int, offset: Int = 0): List<Title> =
        if (shelf == null) q("SELECT $cols FROM title t WHERE kind=? ORDER BY ${if (sort == Sort.AZ) "" else "near DESC, "}${sort.sql} LIMIT $limit OFFSET $offset", kind.name).all(::title)
        else q("SELECT $cols FROM shelf_title s JOIN title t ON t.kind=s.kind AND t.key=s.key WHERE s.kind=? AND s.shelf=? ORDER BY ${sort.sql} LIMIT $limit OFFSET $offset", kind.name, shelf).all(::title)
    fun count(kind: Kind): Int = q("SELECT COUNT(*) FROM title WHERE kind=?", kind.name).all { it.int(0) }.first()
    fun title(kind: Kind, key: String): Title? = q("SELECT $cols FROM title t WHERE kind=? AND key=?", kind.name, key).all(::title).firstOrNull()
    fun favTitles(): List<Title> = q("SELECT $cols FROM fav f JOIN title t ON t.kind=f.kind AND t.key=f.key ORDER BY f.pos DESC").all(::title)
    fun sources(kind: Kind, key: String): List<TitleSource> = q("SELECT id,ext,height,fps,flags,place,raw FROM title_source WHERE kind=? AND key=?", kind.name, key).all {
        TitleSource(it.int(0), it.text(1), quality(it.int(2), it.int(3), it.int(4)), it.text(5), it.text(6))
    }
    fun similar(t: Title): List<Title> = q(
        "SELECT $cols, COUNT(*) n FROM shelf_title a JOIN shelf_title b ON b.kind=a.kind AND b.shelf=a.shelf AND b.key<>a.key JOIN title t ON t.kind=b.kind AND t.key=b.key " +
            "WHERE a.kind=? AND a.key=? AND a.shelf IN (SELECT id FROM shelf WHERE kind=a.kind AND count<4000) GROUP BY b.key ORDER BY n DESC, ABS(t.year-${t.year}), t.rating DESC LIMIT 20", t.kind.name, t.key).all(::title)

    /** Titles with every word typed, those starting with it first. The letters on screen have no accents, so names are also compared without theirs. */
    fun findTitles(kind: Kind, text: String, limit: Int = 60): List<Title> {
        val words = text.lowercase().split(' ').filter { it.isNotBlank() }.take(6).ifEmpty { return emptyList() }
        val plain = words.map(Names::fold)
        // A key ends in the year, so a number typed alone is only looked for in the name.
        val where = plain.joinToString(" AND ") { if (it.any(Char::isLetter)) "(t.name LIKE ? ESCAPE '\\' OR t.key LIKE ?)" else "t.name LIKE ? ESCAPE '\\'" }
        val args = listOf(kind.name) + words.zip(plain).flatMap { (w, p) -> listOfNotNull("%${like(w)}%", "%$p%".takeIf { p.any(Char::isLetter) }) } + "${like(text.lowercase().trim().removePrefix("the "))}%" + "${Names.fold(text)}%"
        return q("SELECT $cols FROM title t WHERE kind=? AND $where ORDER BY (t.sort LIKE ? ESCAPE '\\' OR t.key LIKE ?) DESC, near DESC, rating DESC LIMIT $limit", *args.toTypedArray()).all(::title)
    }
    private fun like(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** Titles whose name is exactly this, whatever their year: [folded] is Names.fold of the name. */
    fun titlesNamed(folded: String): List<Title> = if (folded.isEmpty()) emptyList() else q("SELECT $cols FROM title t WHERE kind IN ('MOVIE','SHOW') AND (t.key=? OR (t.key>? AND t.key<?)) AND t.poster<>'' LIMIT 12", folded, "$folded:", "$folded;").all(::title)
    fun cover(name: String): Pair<String, Long>? = q("SELECT url,at FROM cover WHERE name=?", name).all { it.text(0) to it.long(1) }.firstOrNull()
    fun saveCover(name: String, url: String, at: Long) = run("INSERT OR REPLACE INTO cover VALUES(?,?,?)", name, url, at)

    // ---- Half-watched ----

    private fun progress(c: Sql.Row) = Progress(c.text(2), Kind.valueOf(c.text(1)), c.int(0), c.text(3), c.text(4), c.text(5), c.int(6), c.int(7), c.text(8), c.long(9), c.long(10), c.long(11))
    fun saveProgress(p: Progress) = run("INSERT OR REPLACE INTO progress VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", p.streamId, p.kind.name, p.titleKey, p.ext, p.name, p.poster, p.season, p.episode, p.label, p.position, p.duration, p.at)
    fun progress(kind: Kind, titleKey: String): List<Progress> = q("SELECT * FROM progress WHERE kind=? AND title=? ORDER BY at DESC", kind.name, titleKey).all(::progress)
    fun forget(kind: Kind, titleKey: String) = run("DELETE FROM progress WHERE kind=? AND title=?", kind.name, titleKey)

    /** The newest entry per title: what "Continue watching" shows. A finished movie drops off. */
    fun continuing(): List<Progress> = q("SELECT * FROM progress ORDER BY at DESC LIMIT 300").all(::progress).distinctBy { it.kind to it.titleKey }.filterNot { it.kind == Kind.MOVIE && it.done }.take(20)

    fun wipe() = tx { listOf("channel", "source", "title", "title_source", "shelf", "shelf_title", "programme", "fav", "hidden", "recent", "health", "pinned", "progress", "follow", "reminder", "cover").forEach { run("DELETE FROM $it") } }

    companion object {
        fun titleKey(p: Parsed) = if (p.year > 0) "${p.key}:${p.year}" else p.key
    }
}
