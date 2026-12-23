package java.util.stream

class Stream<A>(private val l: List<A>) { fun <B> map(f: (A) -> B) = Stream(l.map(f)); fun collect(how: Any) = l }
object Collectors { fun toList(): Any = this }
