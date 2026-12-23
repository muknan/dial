package app.dial.tv.data

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One connection writes, a few read beside it. A null [file] keeps everything in memory, on the one connection. */
class JdbcSql(private val file: File?) : Sql {
    private val lock = ReentrantLock()
    private fun connect(): Connection = DriverManager.getConnection(if (file == null) "jdbc:sqlite::memory:" else "jdbc:sqlite:${file.absolutePath}").also { c ->
        c.createStatement().use { it.execute("PRAGMA busy_timeout=8000"); it.execute("PRAGMA synchronous=NORMAL") }
    }
    private val writer: Connection = run {
        file?.parentFile?.mkdirs()
        connect().also { c ->
            c.createStatement().use { if (file != null) it.execute("PRAGMA journal_mode=WAL") }
            val from = c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } }
            if (from < Schema.VERSION) {
                c.autoCommit = false
                c.createStatement().use { s -> (if (from == 0) Schema.create else Schema.upgrade(from)).forEach(s::execute); s.execute("PRAGMA user_version=${Schema.VERSION}") }
                c.commit(); c.autoCommit = true
            }
        }
    }
    private val readers = ArrayBlockingQueue<Connection>(4).also { if (file != null) repeat(4) { _ -> it += connect() } }

    private class At(val r: ResultSet) : Sql.Row {
        override fun text(i: Int): String = r.getString(i + 1) ?: ""
        override fun int(i: Int) = r.getInt(i + 1)
        override fun long(i: Int) = r.getLong(i + 1)
        override fun real(i: Int) = r.getFloat(i + 1)
    }
    private fun PreparedStatement.fill(a: Array<out Any>) { for (i in a.indices) when (val v = a[i]) { is Int -> setInt(i + 1, v); is Long -> setLong(i + 1, v); else -> setString(i + 1, v.toString()) } }

    override fun <T> all(text: String, args: List<String>, row: (Sql.Row) -> T): List<T> {
        fun ask(c: Connection): List<T> = c.prepareStatement(text).use { s ->
            s.fill(args.toTypedArray())
            s.executeQuery().use { r -> val at = At(r); val out = ArrayList<T>(); while (r.next()) out += row(at); out }
        }
        // Inside a change, a question must see what the change has done so far.
        if (file == null || lock.isHeldByCurrentThread) return lock.withLock { ask(writer) }
        val c = readers.take()
        return try { ask(c) } finally { readers.put(c) }
    }
    override fun run(text: String, vararg a: Any) = lock.withLock { writer.prepareStatement(text).use { s -> s.fill(a); s.execute() }; Unit }
    private val open = ArrayList<PreparedStatement>()
    override fun prepare(text: String): Sql.Insert {
        val s = writer.prepareStatement(text).also { open += it }
        return Sql.Insert { a -> s.fill(a); s.executeUpdate() }
    }
    override fun tx(block: () -> Unit) = lock.withLock {
        writer.autoCommit = false
        try { block(); writer.commit() } catch (e: Throwable) { writer.rollback(); throw e } finally { open.forEach { it.close() }; open.clear(); writer.autoCommit = true }
    }
    override fun close() { lock.withLock { readers.forEach { it.close() }; writer.close() } }
}
