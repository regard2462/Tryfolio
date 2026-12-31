package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import java.time.ZoneId

// [0812, point 9] Price history after an earnings date: opening gap on the reaction day as well as the movement up to 7 and up to 30
// calendar days after the reaction day, each against the last close before the reaction. Pure calculation on daily candles.
// The reaction itself (Zahlenreaktion.reaktion) stays unchanged; only the consequence is added here.
object KursNachZahlen {

    // Movements in percent with sign; null if the time has not yet elapsed or the candles are missing.
    data class Folge(val tag7: Double?, val tag30: Double?, val luecke: Double?) {
        val leer: Boolean get() = tag7 == null && tag30 == null && luecke == null
    }

    const val TAGE_KURZ = 7
    const val TAGE_LANG = 30

    // Candles may end at most this many days before the target day (weekend, holiday), otherwise the price is missing.
    private const val LUECKE_MAX = 4
    private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

    private fun dayFrom(t: Long, zone: ZoneId): Long = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()

    // reaktionsTag: trading day of the reaction (days since 1970, like Zahlenreaktion.Reaktion.tag), jetztTag: today.
    // If the target day falls on a weekend or holiday, the last close before it counts.
    fun sequenceOf(kerzen: List<Candle>, reaktionsTag: Long, jetztTag: Long, zone: ZoneId = NEW_YORK): Folge? {
        if (kerzen.size < 2) return null
        val tage = kerzen.map { dayFrom(it.t, zone) }
        val b = tage.indexOfFirst { it >= reaktionsTag }
        if (b < 1 || tage[b] - reaktionsTag > 3) return null
        val basis = kerzen[b - 1].close
        if (!(basis > 0) || !basis.isFinite()) return null
        val oeffnung = kerzen[b].open
        val luecke = if (oeffnung > 0 && oeffnung.isFinite()) (oeffnung / basis - 1.0) * 100.0 else null
        fun nach(n: Int): Double? {
            val ziel = tage[b] + n
            if (ziel > jetztTag) return null
            val j = tage.indexOfLast { it <= ziel }
            if (j < b || ziel - tage[j] > LUECKE_MAX) return null
            val k = kerzen[j].close
            return if (k > 0 && k.isFinite()) (k / basis - 1.0) * 100.0 else null
        }
        return Folge(nach(TAGE_KURZ), nach(TAGE_LANG), luecke).takeIf { !it.leer }
    }
}
