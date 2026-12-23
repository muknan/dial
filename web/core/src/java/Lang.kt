package app.dial.tv.core

import java.io.BufferedReader
import java.util.Locale
import java.util.stream.Stream

// What Kotlin adds on Java devices without being asked.
internal fun String.uppercase(l: Locale) = uppercase()
internal fun String.lowercase(l: Locale) = lowercase()
internal fun Char.titlecase(l: Locale) = titlecase()
internal object Character { const val MODIFIER_LETTER: Byte = 4; fun getType(c: Char) = if (c.category == CharCategory.MODIFIER_LETTER) 4 else 0 }
internal annotation class Volatile
internal inline fun <T> synchronized(lock: Any, f: () -> T) = f()
internal fun <K, V> MutableMap<K, V>.putIfAbsent(k: K, v: V) { if (k !in this) put(k, v) }
internal fun <A> List<A>.parallelStream() = Stream(this)
internal fun BufferedReader.useLines(f: (Sequence<String>) -> Unit) = f(text.lineSequence())
internal object System { fun currentTimeMillis(): Long = kotlin.js.Date.now().toLong() }
