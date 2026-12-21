package java.time.zone

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.floorDiv
import java.time.jsVersatzSekunden

open class ZoneRulesException(message: String?, cause: Throwable? = null) : DateTimeException(message, cause)

/**
 * Substitute for java.time.zone.ZoneRules. Fixed offsets or an IANA zone whose offset is delivered by
 * NSTimeZone. Per calendar day (UTC) the offset is determined once and remembered; if it changes on a day,
 * the second of the change is searched for. Assumption: at most one change per day.
 */
class ZoneRules private constructor(private val fest: ZoneOffset?, private val zone: String?) {

    /** Offset before and after a change on a day; [wechsel] = first second with [nachher], otherwise Long.MIN_VALUE. */
    private class Tag(val vorher: Int, val wechsel: Long, val nachher: Int)

    private val tage = java.util.concurrent.ConcurrentHashMap<Long, Tag>()
    private val tagesBeginn = java.util.concurrent.ConcurrentHashMap<Long, Int>()

    private fun jsOffsetSeconds(sekunde: Long): Int {
        val ms = (sekunde.coerceIn(-8_640_000_000_000L, 8_640_000_000_000L) * 1000L).toDouble()
        return jsVersatzSekunden(zone!!, ms)
    }

    private fun offsetAtDayStart(tag: Long): Int = tagesBeginn.getOrPut(tag) { jsOffsetSeconds(tag * 86_400L) }

    private fun dayOf(tag: Long): Tag = tage.getOrPut(tag) {
        val a = offsetAtDayStart(tag)
        val b = offsetAtDayStart(tag + 1)
        if (a == b) Tag(a, Long.MIN_VALUE, a)
        else Tag(a, transitionBetween(tag * 86_400L, (tag + 1) * 86_400L, a), b)
    }

    /** Offset in seconds at the epoch second [sekunde]. */
    internal fun moveTextPosition(sekunde: Long): Int {
        fest?.let { return it.totalSeconds }
        val t = dayOf(floorDiv(sekunde, 86_400L))
        return if (t.wechsel == Long.MIN_VALUE || sekunde < t.wechsel) t.vorher else t.nachher
    }

    /**
     * First second in (lo, hi] whose offset is no longer [vorher] (bisection); lo still has [vorher].
     */
    internal fun transitionBetween(lo: Long, hi: Long, vorher: Int): Long {
        if (fest != null) return hi
        var a = lo
        var b = hi
        while (b - a > 1) {
            val mitte = a + (b - a) / 2
            if (jsOffsetSeconds(mitte) == vorher) a = mitte else b = mitte
        }
        return b
    }

    /** Valid offsets for a local time (seconds since 1970 as if it were UTC). */
    internal class Lage(val gueltig: List<Int>, val vorher: Int, val nachher: Int)

    internal fun situationOf(lokal: Long): Lage {
        fest?.let { return Lage(listOf(it.totalSeconds), it.totalSeconds, it.totalSeconds) }
        val vorher = moveTextPosition(lokal - 86_400L)
        val nachher = moveTextPosition(lokal + 86_400L)
        if (vorher == nachher) {
            val v = moveTextPosition(lokal - vorher)
            return if (v == vorher) Lage(listOf(vorher), vorher, nachher) else Lage(listOf(v), v, v)
        }
        val gueltig = listOf(vorher, nachher).filter { moveTextPosition(lokal - it) == it }
        return Lage(gueltig, vorher, nachher)
    }

    fun isFixedOffset(): Boolean = fest != null

    fun getOffset(instant: Instant): ZoneOffset = fest ?: ZoneOffset.ofTotalSeconds(moveTextPosition(instant.epochSecond))

    /** Offset for a local time; in a gap the offset before it, in an overlap the earlier one (like Java). */
    fun getOffset(localDateTime: LocalDateTime): ZoneOffset {
        if (fest != null) return fest
        val l = situationOf(localDateTime.toEpochSecond(ZoneOffset.UTC))
        return ZoneOffset.ofTotalSeconds(if (l.gueltig.isEmpty()) l.vorher else l.gueltig[0])
    }

    fun getValidOffsets(localDateTime: LocalDateTime): List<ZoneOffset> {
        if (fest != null) return listOf(fest)
        return situationOf(localDateTime.toEpochSecond(ZoneOffset.UTC)).gueltig.map { ZoneOffset.ofTotalSeconds(it) }
    }

    fun isValidOffset(localDateTime: LocalDateTime, offset: ZoneOffset): Boolean = offset in getValidOffsets(localDateTime)

    /** Does [instant] have a different offset from standard time (winter) of that year? Roughly: comparison with January and July. */
    fun isDaylightSavings(instant: Instant): Boolean {
        if (fest != null) return false
        val jahr = instant.atZone(ZoneOffset.UTC).year
        val januar = moveTextPosition(java.time.LocalDate.of(jahr, 1, 15).toEpochDay() * 86_400L)
        val juli = moveTextPosition(java.time.LocalDate.of(jahr, 7, 15).toEpochDay() * 86_400L)
        return moveTextPosition(instant.epochSecond) > minOf(januar, juli)
    }

    fun getStandardOffset(instant: Instant): ZoneOffset {
        if (fest != null) return fest
        val jahr = instant.atZone(ZoneOffset.UTC).year
        val januar = moveTextPosition(java.time.LocalDate.of(jahr, 1, 15).toEpochDay() * 86_400L)
        val juli = moveTextPosition(java.time.LocalDate.of(jahr, 7, 15).toEpochDay() * 86_400L)
        return ZoneOffset.ofTotalSeconds(minOf(januar, juli))
    }

    override fun equals(other: Any?): Boolean = other is ZoneRules && other.fest == fest && other.zone == zone
    override fun hashCode(): Int = (fest?.hashCode() ?: 0) * 31 + (zone?.hashCode() ?: 0)
    override fun toString(): String = if (fest != null) "ZoneRules[currentStandardOffset=$fest]" else "ZoneRules[$zone]"

    companion object {
        fun of(offset: ZoneOffset): ZoneRules = ZoneRules(offset, null)
        internal fun intl(zone: String): ZoneRules = ZoneRules(null, zone)
    }
}
