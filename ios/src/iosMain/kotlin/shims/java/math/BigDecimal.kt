package java.math

/* Substitute for java.math.BigDecimal (decimal digits as text, without arithmetic operations) and RoundingMode. */

enum class RoundingMode { UP, DOWN, CEILING, FLOOR, HALF_UP, HALF_DOWN, HALF_EVEN, UNNECESSARY }

/**
 * Value = sign * digits * 10^-scale, as in Java. valueOf(Double) goes via Double.toString like Java
 * (shortest digit sequence that hits the value exactly), hence valueOf(0.1) = 0.1 and valueOf(100.0) = 100.0.
 */
class BigDecimal private constructor(
    /** -1, 0 or 1 */
    private val vz: Int,
    /** Digits of the magnitude without leading zeros; "0" for zero */
    private val ziffern: String,
    private val skala: Int,
) : Number(), Comparable<BigDecimal> {

    constructor(value: String) : this(readFrom(value))
    constructor(value: Int) : this(decimalFromLong(value.toLong(), 0))
    constructor(value: Long) : this(decimalFromLong(value, 0))

    /** Like Java: the exact decimal value of the binary number (new BigDecimal(0.1) has 55 decimal places). */
    constructor(value: Double) : this(exactDecimalOf(value))

    private constructor(b: BigDecimal) : this(b.vz, b.ziffern, b.skala)

    fun scale(): Int = skala
    fun signum(): Int = vz
    fun precision(): Int = ziffern.length

    fun negate(): BigDecimal = if (vz == 0) this else BigDecimal(-vz, ziffern, skala)
    fun abs(): BigDecimal = if (vz < 0) negate() else this

    fun setScale(newScale: Int): BigDecimal = setScale(newScale, RoundingMode.UNNECESSARY)

    fun setScale(newScale: Int, roundingMode: RoundingMode): BigDecimal {
        if (newScale == skala) return this
        if (newScale > skala) {
            if (vz == 0) return BigDecimal(0, "0", newScale)
            return BigDecimal(vz, ziffern + "0".repeat(newScale - skala), newScale)
        }
        val weg = skala - newScale
        val behalten: String
        val gestrichen: String
        if (ziffern.length > weg) {
            behalten = ziffern.substring(0, ziffern.length - weg)
            gestrichen = ziffern.substring(ziffern.length - weg)
        } else {
            behalten = "0"
            gestrichen = ziffern.padStart(weg, '0')
        }
        val rest = gestrichen.any { it != '0' }
        val vergleichHalb = when {
            gestrichen[0] > '5' -> 1
            gestrichen[0] < '5' -> -1
            gestrichen.substring(1).any { it != '0' } -> 1
            else -> 0
        }
        val positiv = vz > 0
        val aufrunden = rest && when (roundingMode) {
            RoundingMode.UP -> true
            RoundingMode.DOWN -> false
            RoundingMode.CEILING -> positiv
            RoundingMode.FLOOR -> !positiv
            RoundingMode.HALF_UP -> vergleichHalb >= 0
            RoundingMode.HALF_DOWN -> vergleichHalb > 0
            RoundingMode.HALF_EVEN -> vergleichHalb > 0 || (vergleichHalb == 0 && (behalten.last() - '0') % 2 == 1)
            RoundingMode.UNNECESSARY -> throw ArithmeticException("Rounding necessary")
        }
        val neu = withoutLeadingZeros(if (aufrunden) incrementDigits(behalten) else behalten)
        return BigDecimal(if (neu == "0") 0 else vz, neu, newScale)
    }

    /** Like Java 8+: zero becomes 0 with scale 0. */
    fun stripTrailingZeros(): BigDecimal {
        if (vz == 0) return ZERO
        val ohne = ziffern.trimEnd('0')
        return if (ohne.length == ziffern.length) this else BigDecimal(vz, ohne, skala - (ziffern.length - ohne.length))
    }

    fun toPlainString(): String {
        val sb = StringBuilder()
        if (vz < 0) sb.append('-')
        when {
            skala == 0 -> sb.append(ziffern)
            skala < 0 -> if (vz == 0) sb.append('0') else sb.append(ziffern).append("0".repeat(-skala))
            ziffern.length > skala -> sb.append(ziffern, 0, ziffern.length - skala).append('.').append(ziffern, ziffern.length - skala, ziffern.length)
            else -> sb.append("0.").append("0".repeat(skala - ziffern.length)).append(ziffern)
        }
        return sb.toString()
    }

    /** Like Java: scientific if the scale is negative or the exponent would be below -6. */
    override fun toString(): String {
        val angepasst = -skala.toLong() + (ziffern.length - 1)
        if (skala >= 0 && angepasst >= -6) return toPlainString()
        val sb = StringBuilder()
        if (vz < 0) sb.append('-')
        sb.append(ziffern[0])
        if (ziffern.length > 1) sb.append('.').append(ziffern, 1, ziffern.length)
        sb.append('E')
        if (angepasst >= 0) sb.append('+')
        sb.append(angepasst)
        return sb.toString()
    }

    fun toEngineeringString(): String = toString()

    override fun toDouble(): Double = toString().toDouble()
    override fun toFloat(): Float = toDouble().toFloat()
    override fun toLong(): Long = setScale(0, RoundingMode.DOWN).let { g -> if (g.vz == 0) 0L else (g.vz * (g.ziffern.toLongOrNull() ?: g.ziffern.takeLast(18).toLong())) }
    override fun toInt(): Int = toLong().toInt()
    override fun toShort(): Short = toLong().toShort()
    override fun toByte(): Byte = toLong().toByte()

    fun longValueExact(): Long {
        val g = stripTrailingZeros()
        if (g.skala > 0) throw ArithmeticException("Rounding necessary")
        return g.toPlainString().toLongOrNull() ?: throw ArithmeticException("Overflow")
    }

    fun intValueExact(): Int {
        val l = longValueExact()
        if (l < Int.MIN_VALUE || l > Int.MAX_VALUE) throw ArithmeticException("Overflow")
        return l.toInt()
    }

    override fun compareTo(other: BigDecimal): Int {
        if (vz != other.vz) return vz.compareTo(other.vz)
        if (vz == 0) return 0
        val s = maxOf(skala, other.skala)
        val a = ziffern + "0".repeat(s - skala)
        val b = other.ziffern + "0".repeat(s - other.skala)
        val betrag = if (a.length != b.length) a.length.compareTo(b.length) else a.compareTo(b).let { if (it < 0) -1 else if (it > 0) 1 else 0 }
        return betrag * vz
    }

    /** Like Java: equal only with equal value and equal scale (2.0 != 2.00). */
    override fun equals(other: Any?): Boolean = other is BigDecimal && other.vz == vz && other.ziffern == ziffern && other.skala == skala

    override fun hashCode(): Int = 31 * (vz * ziffern.hashCode()) + skala

    fun max(other: BigDecimal): BigDecimal = if (compareTo(other) >= 0) this else other
    fun min(other: BigDecimal): BigDecimal = if (compareTo(other) <= 0) this else other

    companion object {
        val ZERO = BigDecimal(0, "0", 0)
        val ONE = BigDecimal(1, "1", 0)
        val TWO = BigDecimal(1, "2", 0)
        val TEN = BigDecimal(1, "10", 0)

        const val ROUND_UP = 0
        const val ROUND_DOWN = 1
        const val ROUND_CEILING = 2
        const val ROUND_FLOOR = 3
        const val ROUND_HALF_UP = 4
        const val ROUND_HALF_DOWN = 5
        const val ROUND_HALF_EVEN = 6
        const val ROUND_UNNECESSARY = 7

        /** Digits of start * basis^n as text (base 2 or 5), in steps over blocks of 10^9. */
        private fun multiplyByPower(start: Long, basis: Int, n: Int): String {
            val bloecke = ArrayList<Long>().also { it.add(start % 1_000_000_000L); if (start >= 1_000_000_000L) it.add(start / 1_000_000_000L) }
            var rest = n
            while (rest > 0) {
                val schritt = minOf(rest, if (basis == 5) 13 else 29)
                var faktor = 1L
                repeat(schritt) { faktor *= basis }
                var uebertrag = 0L
                for (i in bloecke.indices) {
                    val v = bloecke[i] * faktor + uebertrag
                    bloecke[i] = v % 1_000_000_000L
                    uebertrag = v / 1_000_000_000L
                }
                while (uebertrag > 0) { bloecke.add(uebertrag % 1_000_000_000L); uebertrag /= 1_000_000_000L }
                rest -= schritt
            }
            val sb = StringBuilder(bloecke.last().toString())
            for (i in bloecke.size - 2 downTo 0) sb.append(bloecke[i].toString().padStart(9, '0'))
            return sb.toString()
        }

        private fun exactDecimalOf(d: Double): BigDecimal {
            if (d.isNaN() || d.isInfinite()) throw NumberFormatException("Infinite or NaN")
            if (d == 0.0) return BigDecimal(0, "0", 0)
            val bits = d.toRawBits()
            val ausdruck = ((bits ushr 52) and 0x7ffL).toInt()
            var sig = bits and 0xfffffffffffffL
            var exp = if (ausdruck == 0) -1074 else { sig = sig or (1L shl 52); ausdruck - 1075 }
            while (sig and 1L == 0L) { sig = sig shr 1; exp++ }
            val vz = if (bits < 0) -1 else 1
            return if (exp < 0) BigDecimal(vz, withoutLeadingZeros(multiplyByPower(sig, 5, -exp)), -exp)
            else BigDecimal(vz, withoutLeadingZeros(multiplyByPower(sig, 2, exp)), 0)
        }

        private fun withoutLeadingZeros(s: String): String = s.trimStart('0').ifEmpty { "0" }

        private fun incrementDigits(s: String): String {
            val z = s.toCharArray()
            var i = z.size - 1
            while (i >= 0) {
                if (z[i] == '9') { z[i] = '0'; i-- } else { z[i] = z[i] + 1; return z.concatToString() }
            }
            return "1" + z.concatToString()
        }

        private fun decimalFromLong(v: Long, skala: Int): BigDecimal {
            if (v == 0L) return BigDecimal(0, "0", skala)
            val text = if (v == Long.MIN_VALUE) "9223372036854775808" else kotlin.math.abs(v).toString()
            return BigDecimal(if (v < 0) -1 else 1, text, skala)
        }

        /** Java notation: [+-]digits[.digits][(e|E)[+-]digits]. */
        private fun readFrom(text: String): BigDecimal {
            val m = Regex("([+-]?)([0-9]*)(?:\\.([0-9]*))?(?:[eE]([+-]?[0-9]+))?").matchEntire(text)
            val ganz = m?.groupValues?.get(2).orEmpty()
            val bruch = m?.groupValues?.get(3).orEmpty()
            if (m == null || (ganz.isEmpty() && bruch.isEmpty())) throw NumberFormatException("Character array is missing \"exponent\" mark 'e' or 'E'.")
            val exp = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: throw NumberFormatException("Exponent overflow.") } ?: 0
            val roh = withoutLeadingZeros(ganz + bruch)
            val skala = bruch.length - exp
            val negativ = m.groupValues[1] == "-"
            val vz = when {
                roh == "0" -> 0
                negativ -> -1
                else -> 1
            }
            return BigDecimal(vz, roh, skala)
        }

        fun valueOf(unscaledVal: Long): BigDecimal = decimalFromLong(unscaledVal, 0)
        fun valueOf(unscaledVal: Long, scale: Int): BigDecimal = decimalFromLong(unscaledVal, scale)

        /** Like Java: new BigDecimal(Double.toString(d)). */
        fun valueOf(`val`: Double): BigDecimal {
            if (`val`.isNaN() || `val`.isInfinite()) throw NumberFormatException("Infinite or NaN")
            val negativ = `val` < 0
            if (`val` == 0.0) return BigDecimal(0, "0", 1)
            // shortest digits and exponent: value = 0.D * 10^dezExp
            val (d, exp10) = shortestDigits(kotlin.math.abs(`val`))
            val dezExp = exp10 + d.length
            val vz = if (negativ) -1 else 1
            return if (dezExp in -2..7) {
                // Java writes it plainly: at least one decimal place
                val ganz = if (dezExp > 0) (if (dezExp >= d.length) d + "0".repeat(dezExp - d.length) else d.substring(0, dezExp)) else "0"
                var bruch = if (dezExp > 0) (if (dezExp >= d.length) "" else d.substring(dezExp)) else "0".repeat(-dezExp) + d
                if (bruch.isEmpty()) bruch = "0"
                BigDecimal(vz, withoutLeadingZeros(ganz + bruch), bruch.length)
            } else {
                // scientific: d.ddd E (dezExp - 1)
                val rest = if (d.length > 1) d.substring(1) else "0"
                BigDecimal(vz, withoutLeadingZeros(d.substring(0, 1) + rest), rest.length - (dezExp - 1))
            }
        }

        /** Digits without trailing zeros and power-of-ten exponent, so that value = digits * 10^exp (from Double.toString, shortest digit sequence as in Java). */
        private fun shortestDigits(x: Double): Pair<String, Int> {
            val s = x.toString()
            val eStelle = s.indexOfFirst { it == 'e' || it == 'E' }
            val mantisse = if (eStelle >= 0) s.substring(0, eStelle) else s
            var exp = if (eStelle >= 0) s.substring(eStelle + 1).removePrefix("+").toInt() else 0
            val punkt = mantisse.indexOf('.')
            var ziffern = if (punkt >= 0) mantisse.removeRange(punkt, punkt + 1) else mantisse
            if (punkt >= 0) exp -= mantisse.length - punkt - 1
            ziffern = ziffern.trimStart('0')
            val ohne = ziffern.trimEnd('0')
            exp += ziffern.length - ohne.length
            return ohne to exp
        }
    }
}
