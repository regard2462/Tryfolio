package java.time

import java.time.temporal.Temporal

/** Substitute for java.time.Duration: seconds and nanoseconds (0 to 999,999,999), normalised towards the smaller value as in the JDK. */
class Duration private constructor(val seconds: Long, val nano: Int) : Comparable<Duration> {

    fun isZero(): Boolean = seconds == 0L && nano == 0
    fun isNegative(): Boolean = seconds < 0
    fun toSeconds(): Long = seconds
    fun toMillis(): Long = seconds * 1000L + nano / 1_000_000
    fun toNanos(): Long = seconds * 1_000_000_000L + nano
    fun toMinutes(): Long = seconds / 60
    fun toHours(): Long = seconds / 3600
    fun toDays(): Long = seconds / 86_400
    fun toMillisPart(): Int = nano / 1_000_000
    fun toSecondsPart(): Int = (seconds % 60).toInt()
    fun toMinutesPart(): Int = (toMinutes() % 60).toInt()
    fun toHoursPart(): Int = (toHours() % 24).toInt()

    fun plus(other: Duration): Duration = ofSecondsAndNanos(seconds + other.seconds, nano.toLong() + other.nano)
    fun minusSign(other: Duration): Duration = ofSecondsAndNanos(seconds - other.seconds, nano.toLong() - other.nano)
    fun plusSeconds(s: Long): Duration = ofSecondsAndNanos(seconds + s, nano.toLong())
    fun plusMillis(ms: Long): Duration = ofSecondsAndNanos(seconds + ms.floorDiv(1000L), nano + ms.mod(1000L) * 1_000_000L)
    fun plusMinutes(m: Long): Duration = plusSeconds(m * 60)
    fun plusHours(h: Long): Duration = plusSeconds(h * 3600)
    fun plusDays(d: Long): Duration = plusSeconds(d * 86_400)
    fun negated(): Duration = ofSecondsAndNanos(-seconds, -nano.toLong())
    fun abs(): Duration = if (isNegative()) negated() else this

    override fun compareTo(other: Duration): Int {
        val c = seconds.compareTo(other.seconds)
        return if (c != 0) c else nano - other.nano
    }

    override fun equals(other: Any?): Boolean = other is Duration && other.seconds == seconds && other.nano == nano
    override fun hashCode(): Int = (seconds xor (seconds ushr 32)).toInt() + 51 * nano

    override fun toString(): String {
        if (isZero()) return "PT0S"
        var gesamt = seconds
        if (seconds < 0 && nano > 0) gesamt++
        val stunden = gesamt / 3600
        val minuten = ((gesamt % 3600) / 60).toInt()
        val sek = (gesamt % 60).toInt()
        val sb = StringBuilder("PT")
        if (stunden != 0L) sb.append(stunden).append('H')
        if (minuten != 0) sb.append(minuten).append('M')
        if (sek == 0 && nano == 0 && sb.length > 2) return sb.toString()
        if (seconds < 0 && nano > 0) {
            if (sek == 0) sb.append("-0") else sb.append(sek)
        } else {
            sb.append(sek)
        }
        if (nano > 0) {
            val start = sb.length
            if (seconds < 0) sb.append(2 * 1_000_000_000L - nano) else sb.append(nano + 1_000_000_000L)
            while (sb[sb.length - 1] == '0') sb.setLength(sb.length - 1)
            sb[start] = '.'
        }
        sb.append('S')
        return sb.toString()
    }

    companion object {
        val ZERO = Duration(0, 0)

        private fun ofSecondsAndNanos(sekunden: Long, nanos: Long): Duration {
            val s = sekunden + nanos.floorDiv(1_000_000_000L)
            val n = nanos.mod(1_000_000_000L).toInt()
            return if (s == 0L && n == 0) ZERO else Duration(s, n)
        }

        fun ofDays(days: Long): Duration = ofSecondsAndNanos(days * 86_400, 0)
        fun ofHours(hours: Long): Duration = ofSecondsAndNanos(hours * 3600, 0)
        fun ofMinutes(minutes: Long): Duration = ofSecondsAndNanos(minutes * 60, 0)
        fun ofSeconds(seconds: Long): Duration = ofSecondsAndNanos(seconds, 0)
        fun ofSeconds(seconds: Long, nanoAdjustment: Long): Duration = ofSecondsAndNanos(seconds, nanoAdjustment)
        fun ofMillis(millis: Long): Duration = ofSecondsAndNanos(millis.floorDiv(1000L), millis.mod(1000L) * 1_000_000L)
        fun ofNanos(nanos: Long): Duration = ofSecondsAndNanos(0, nanos)

        /** Instant, LocalDateTime and ZonedDateTime; for local times without a zone, as in the JDK, only with the same type on both sides. */
        fun between(startInclusive: Temporal, endExclusive: Temporal): Duration {
            val a = instantOf(startInclusive)
            val b = instantOf(endExclusive)
            return ofSecondsAndNanos(b.first - a.first, (b.second - a.second).toLong())
        }

        private fun instantOf(t: Temporal): Pair<Long, Int> = when (t) {
            is Instant -> t.epochSecond to t.nano
            is ZonedDateTime -> t.toInstant().let { it.epochSecond to it.nano }
            is LocalDateTime -> t.toInstant(ZoneOffset.UTC).let { it.epochSecond to it.nano }
            else -> throw DateTimeException("Unsupported temporal: $t")
        }
    }
}
