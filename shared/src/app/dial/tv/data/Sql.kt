package app.dial.tv.data

/** The few things [Db] needs from a device's own SQLite. */
interface Sql : AutoCloseable {
    interface Row { fun text(i: Int): String; fun int(i: Int): Int; fun long(i: Int): Long; fun real(i: Int): Float }
    fun interface Insert { fun run(vararg a: Any) }
    fun <T> all(text: String, args: List<String>, row: (Row) -> T): List<T>
    fun run(text: String, vararg a: Any)
    /** For a statement run thousands of times inside one [tx]. */
    fun prepare(text: String): Insert
    fun tx(block: () -> Unit)
}

object Schema {
    const val VERSION = 3
    val create: List<String> = """
        CREATE TABLE channel(key TEXT PRIMARY KEY, name TEXT, place TEXT, topic TEXT, logo TEXT, epg TEXT, number INTEGER, slot TEXT, region INTEGER, starts INTEGER DEFAULT 0);
        CREATE TABLE source(stream INTEGER PRIMARY KEY, channel TEXT, raw TEXT, height INTEGER, fps INTEGER, flags INTEGER, epg TEXT, archive INTEGER);
        CREATE INDEX source_channel ON source(channel);
        CREATE TABLE title(kind TEXT, key TEXT, name TEXT, sort TEXT, year INTEGER, poster TEXT, rating REAL, added INTEGER, height INTEGER, plot TEXT, genre TEXT, backdrop TEXT, credits TEXT, near INTEGER DEFAULT 1, PRIMARY KEY(kind, key));
        CREATE INDEX title_added ON title(kind, added);
        CREATE INDEX title_near ON title(kind, near, added);
        CREATE INDEX title_sort ON title(kind, sort);
        CREATE TABLE title_source(kind TEXT, id INTEGER, key TEXT, ext TEXT, height INTEGER, fps INTEGER, flags INTEGER, place TEXT, raw TEXT, PRIMARY KEY(kind, id));
        CREATE INDEX title_source_key ON title_source(kind, key);
        CREATE TABLE shelf(kind TEXT, id TEXT, name TEXT, place TEXT, pos INTEGER, count INTEGER, PRIMARY KEY(kind, id));
        CREATE TABLE shelf_title(kind TEXT, shelf TEXT, key TEXT, PRIMARY KEY(kind, shelf, key)) WITHOUT ROWID;
        CREATE INDEX shelf_by_title ON shelf_title(kind, key);
        CREATE TABLE programme(epg TEXT, start INTEGER, stop INTEGER, title TEXT, about TEXT, episode TEXT DEFAULT '', picture TEXT DEFAULT '', PRIMARY KEY(epg, start)) WITHOUT ROWID;
        CREATE INDEX programme_time ON programme(start);
        CREATE TABLE fav(kind TEXT, key TEXT, pos INTEGER, stream INTEGER, PRIMARY KEY(kind, key));
        CREATE TABLE hidden(key TEXT PRIMARY KEY);
        CREATE TABLE recent(key TEXT PRIMARY KEY, at INTEGER, stream INTEGER);
        CREATE TABLE health(stream INTEGER PRIMARY KEY, height INTEGER, failed INTEGER);
        CREATE TABLE pinned(key TEXT PRIMARY KEY, stream INTEGER);
        CREATE TABLE progress(stream INTEGER, kind TEXT, title TEXT, ext TEXT, name TEXT, poster TEXT, season INTEGER, episode INTEGER, label TEXT, position INTEGER, duration INTEGER, at INTEGER, PRIMARY KEY(kind, stream));
        CREATE INDEX progress_title ON progress(kind, title);
        CREATE TABLE follow(word TEXT PRIMARY KEY);
        CREATE TABLE cover(name TEXT PRIMARY KEY, url TEXT, at INTEGER);
        CREATE TABLE reminder(channel TEXT, name TEXT, title TEXT, start INTEGER, stop INTEGER, PRIMARY KEY(channel, start))
    """.split(';').map { it.trim() }.filter { it.isNotEmpty() }

    fun upgrade(from: Int): List<String> = buildList {
        if (from < 2) addAll(listOf("ALTER TABLE channel ADD COLUMN starts INTEGER DEFAULT 0", "ALTER TABLE programme ADD COLUMN episode TEXT DEFAULT ''", "ALTER TABLE programme ADD COLUMN picture TEXT DEFAULT ''", "CREATE TABLE cover(name TEXT PRIMARY KEY, url TEXT, at INTEGER)"))
        if (from < 3) addAll(listOf("ALTER TABLE title ADD COLUMN near INTEGER DEFAULT 1", "CREATE INDEX title_near ON title(kind, near, added)"))
    }
}
