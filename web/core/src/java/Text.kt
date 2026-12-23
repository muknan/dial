package java.text

object Normalizer {
    enum class Form { NFD, NFKC }
    fun normalize(s: CharSequence, f: Form): String = s.toString().asDynamic().normalize(f.name) as String
}
