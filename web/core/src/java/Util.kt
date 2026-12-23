package java.util

class Locale private constructor() { companion object { val ROOT = Locale(); val ENGLISH = ROOT } }
class TimeZone private constructor(val id: String) { companion object { fun getDefault() = TimeZone(java.time.ZoneId.systemDefault().id) } }
class Optional<T : Any> private constructor(private val v: T?) { fun orElse(o: T?): T? = v ?: o; companion object { fun <T : Any> ofNullable(v: T?) = Optional(v) } }
