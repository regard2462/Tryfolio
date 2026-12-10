package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import java.time.ZoneId

// [0812, Punkt 9] Kursverlauf nach einem Zahlentermin: Eroeffnungsluecke am Reaktionstag sowie die Bewegung bis 7 und bis 30
// Kalendertage nach dem Reaktionstag, jeweils gegen den letzten Schluss vor der Reaktion. Reine Rechnung auf Tageskerzen.
// Die Reaktion selbst (Zahlenreaktion.reaktion) bleibt unveraendert; hier kommt nur die Folge dazu.
object KursNachZahlen {

    // Bewegungen in Prozent mit Vorzeichen; null, wenn die Zeit noch nicht verstrichen ist oder die Kerzen fehlen.
    data class Folge(val tag7: Double?, val tag30: Double?, val luecke: Double?) {
        val leer: Boolean get() = tag7 == null && tag30 == null && luecke == null
    }

    const val TAGE_KURZ = 7
    const val TAGE_LANG = 30

    // Kerzen duerfen hoechstens so viele Tage vor dem Zieltag enden (Wochenende, Feiertag), sonst fehlt der Kurs.
    private const val LUECKE_MAX = 4
    private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

    private fun tagVon(t: Long, zone: ZoneId): Long = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()

    // reaktionsTag: Handelstag der Reaktion (Tage seit 1970, wie Zahlenreaktion.Reaktion.tag), jetztTag: heute.
    // Faellt der Zieltag auf ein Wochenende oder einen Feiertag, zaehlt der letzte Schluss davor.
    fun folge(kerzen: List<Candle>, reaktionsTag: Long, jetztTag: Long, zone: ZoneId = NEW_YORK): Folge? {
        if (kerzen.size < 2) return null
        val tage = kerzen.map { tagVon(it.t, zone) }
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
