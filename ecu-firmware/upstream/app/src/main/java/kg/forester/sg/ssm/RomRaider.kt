// Modified by SubiDash Light 2027-01-02, see carpulse-patches.json (rr-expr)
package kg.forester.sg.ssm

/** A RomRaider conversion: + - * / and brackets over x, numbers and other parameters (P12, [P9:kph]). */
class RrExpr private constructor(private val root: Node) {
    /** [ref] gives another parameter's value, in the given units or its first conversion. */
    fun eval(x: Double, ref: (String, String?) -> Double?): Double? = runCatching { root.v(x, ref) }.getOrNull()

    val refs: List<String> get() = mutableListOf<String>().also { root.collect(it) }

    /** The same formula of a raw value [k] times as large. */
    fun scaled(k: Double): RrExpr = RrExpr(Scaled(k, root))

    private sealed class Node {
        abstract fun v(x: Double, r: (String, String?) -> Double?): Double
        open fun collect(out: MutableList<String>) {}
    }
    private class Num(val n: Double) : Node() { override fun v(x: Double, r: (String, String?) -> Double?) = n }
    private class Scaled(val k: Double, val a: Node) : Node() {
        override fun v(x: Double, r: (String, String?) -> Double?) = a.v(x * k, r)
        override fun collect(out: MutableList<String>) = a.collect(out)
    }
    private object X : Node() { override fun v(x: Double, r: (String, String?) -> Double?) = x }
    private class Ref(val id: String, val units: String?) : Node() {
        override fun v(x: Double, r: (String, String?) -> Double?) = r(id, units) ?: throw IllegalStateException(id)
        override fun collect(out: MutableList<String>) { out += id }
    }
    private class Neg(val a: Node) : Node() {
        override fun v(x: Double, r: (String, String?) -> Double?) = -a.v(x, r)
        override fun collect(out: MutableList<String>) = a.collect(out)
    }
    private class Bin(val op: Char, val a: Node, val b: Node) : Node() {
        override fun v(x: Double, r: (String, String?) -> Double?): Double {
            val p = a.v(x, r); val q = b.v(x, r)
            return when (op) { '+' -> p + q; '-' -> p - q; '*' -> p * q; else -> p / q }
        }
        override fun collect(out: MutableList<String>) { a.collect(out); b.collect(out) }
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun peek(): Char? { ws(); return s.getOrNull(i) }
        fun sum(): Node {
            var n = prod()
            while (true) {
                val c = peek()
                if (c == '+' || c == '-') { i++; n = Bin(c, n, prod()) } else return n
            }
        }
        fun prod(): Node {
            var n = unary()
            while (true) {
                val c = peek()
                if (c == '*' || c == '/') { i++; n = Bin(c, n, unary()) } else return n
            }
        }
        fun unary(): Node = if (peek() == '-') { i++; Neg(unary()) } else if (peek() == '+') { i++; unary() } else atom()
        fun atom(): Node {
            val c = peek() ?: error("end")
            return when {
                c == '(' -> { i++; sum().also { if (peek() != ')') error(")"); i++ } }
                c == '[' -> {
                    val end = s.indexOf(']', i)
                    val body = s.substring(i + 1, end); i = end + 1
                    Ref(body.substringBefore(':').trim(), body.substringAfter(':', "").trim().ifEmpty { null })
                }
                c.isDigit() || c == '.' -> {
                    val st = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'E' || s[i] == 'e' ||
                            ((s[i] == '-' || s[i] == '+') && (s[i - 1] == 'E' || s[i - 1] == 'e')))) i++
                    Num(s.substring(st, i).toDouble())
                }
                // the Cyrillic х looks the same and is on the driver's keyboard
                c == 'x' || c == 'X' || c == 'х' || c == 'Х' -> { i++; X }
                c.isLetter() -> {
                    val st = i
                    while (i < s.length && s[i].isLetterOrDigit()) i++
                    Ref(s.substring(st, i), null)
                }
                else -> error("bad '$c'")
            }
        }
    }

    companion object {
        fun parse(s: String): RrExpr? = runCatching {
            val p = Parser(s.trim())
            val n = p.sum()
            if (p.peek() != null) error("trailing")
            RrExpr(n)
        }.getOrNull()
    }
}
