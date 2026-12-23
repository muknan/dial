package app.dial.tv.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class AndroidSql(context: Context, name: String? = "dial.db") : SQLiteOpenHelper(context, name, null, Schema.VERSION), Sql {
    init { setWriteAheadLoggingEnabled(name != null) }
    override fun onCreate(d: SQLiteDatabase) = Schema.create.forEach(d::execSQL)
    override fun onUpgrade(d: SQLiteDatabase, from: Int, to: Int) = Schema.upgrade(from).forEach(d::execSQL)

    private class At(val c: Cursor) : Sql.Row {
        override fun text(i: Int): String = c.getString(i) ?: ""
        override fun int(i: Int) = c.getInt(i)
        override fun long(i: Int) = c.getLong(i)
        override fun real(i: Int) = c.getFloat(i)
    }
    override fun <T> all(text: String, args: List<String>, row: (Sql.Row) -> T): List<T> = readableDatabase.rawQuery(text, args.toTypedArray()).use { c ->
        val at = At(c); val out = ArrayList<T>(c.count); while (c.moveToNext()) out += row(at); out
    }
    override fun run(text: String, vararg a: Any) = writableDatabase.execSQL(text, a)
    override fun prepare(text: String): Sql.Insert {
        val s = writableDatabase.compileStatement(text)
        return Sql.Insert { a ->
            for (i in a.indices) when (val v = a[i]) { is Long -> s.bindLong(i + 1, v); is Int -> s.bindLong(i + 1, v.toLong()); else -> s.bindString(i + 1, v.toString()) }
            s.executeInsert()
        }
    }
    override fun tx(block: () -> Unit) {
        val d = writableDatabase
        d.beginTransaction()
        try { block(); d.setTransactionSuccessful() } finally { d.endTransaction() }
    }
}
