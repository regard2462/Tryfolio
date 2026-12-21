package app.tryfolio.engine

import app.tryfolio.market.Gesamt13f

// [0.88 wave 2] 13F crowding: how densely a security is held by the 13F filers. Pure calculation on the shipped file
// copytrading/gesamt13f.json (Gesamt13f), without network.
//
// Three numbers, each with its reference:
// - Occupancy: number of filers holding the security divided by all filers of the quarter.
// - Change: occupancy in the quarter minus occupancy in the previous quarter, in percentage points.
// - Concentration: share of the five largest holders in the reported holding value.
// The level is the rank in the file: the top 10 percent of securities are "dicht" (densely), the top 1 percent "sehr dicht" (very densely) held. Only
// securities with at least 50 holders are compared, without new listings and spin-offs (as in the rankings of the copytrading page).
// Limits: 13F only knows US securities and filers from 100 million dollars. Index houses almost always make up the largest five holders.
object Ueberfuellung13f {
    const val MIN_HALTER = 50
    const val DICHT_ANTEIL = 0.10
    const val SEHR_DICHT_ANTEIL = 0.01

    enum class Stufe { NORMAL, DICHT, SEHR_DICHT }

    // belegung: 0 to 1; vorher: occupancy in the previous quarter; rang: 1 = most densely held; von: number of securities compared (rang and
    // von null if the security itself is not comparable); konzentration: 0 to 1 or null without a holder list
    class Ergebnis(
        val halter: Int, val melder: Int, val belegung: Double, val vorher: Double?, val rang: Int?, val von: Int,
        val konzentration: Double?, val stufe: Stufe,
    ) {
        // Change of occupancy in percentage points; null without a previous quarter
        val aenderungPunkte: Double? get() = vorher?.let { (belegung - it) * 100.0 }
    }

    private fun isComparable(w: Gesamt13f.Wert) = !w.sonder && w.halter >= MIN_HALTER

    fun calculateIt(d: Gesamt13f.Datei?, w: Gesamt13f.Wert?): Ergebnis? {
        if (d == null || w == null || d.melder <= 0 || w.sonder || w.halter <= 0) return null
        val b = w.halter.toDouble() / d.melder
        val vor = if (d.melderVorher > 0 && w.halterVorher > 0) w.halterVorher.toDouble() / d.melderVorher else null
        val konz = if (w.wert > 0.0 && w.top.size >= 3) (w.top.sumOf { it.wert } / w.wert).coerceIn(0.0, 1.0) else null
        if (!isComparable(w)) return Ergebnis(w.halter, d.melder, b, vor, null, 0, konz, Stufe.NORMAL)
        val alle = d.werte.values.filter(::isComparable)
        val rang = 1 + alle.count { it.halter > w.halter }
        val anteil = rang.toDouble() / alle.size
        val stufe = when {
            anteil <= SEHR_DICHT_ANTEIL -> Stufe.SEHR_DICHT
            anteil <= DICHT_ANTEIL -> Stufe.DICHT
            else -> Stufe.NORMAL
        }
        return Ergebnis(w.halter, d.melder, b, vor, rang, alle.size, konz, stufe)
    }
}
