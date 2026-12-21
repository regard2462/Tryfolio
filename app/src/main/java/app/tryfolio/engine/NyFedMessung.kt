package app.tryfolio.engine

import app.tryfolio.engine.RezessionNyFed.FENSTER
import app.tryfolio.engine.RezessionNyFed.Reihe
import app.tryfolio.engine.RezessionNyFed.VORLAUF

// Recession probability of the New York Fed as input of the overall outlook [0.78]: direction for stocks from the
// current value and the measured strength. Measured against the slumps of the S&P 500 from 20 % (highs from the
// warning review) and against the recessions of the NBER: an event counts as a hit if the value, as one saw it,
// was above the threshold at least once in the twelve months before its month. The base rate is the share of all
// months for which the same holds; the lead of the hit rate over it gives the level (AusblickStaerke).
object NyFedMessung {

    const val SCHLUESSEL = "nyfed"

    // grund: base rate as fraction (0 to 1). abJahr: year of the first counted event.
    data class Messung(val schwelle: Double, val treffer: Int, val von: Int, val grund: Double, val abJahr: Int)

    // Was the observed value above the threshold at least once in the FENSTER months before month k? null if values
    // are missing from the window.
    fun zeigte(r: Reihe, k: Int, schwelle: Double): Boolean? {
        var ueber = false
        for (i in k - FENSTER until k) {
            val v = r.wert(i + VORLAUF) ?: return null
            if (v > schwelle) ueber = true
        }
        return ueber
    }

    // Share of the months with a full window before which the value was above the threshold; null without such a month.
    fun grundquote(r: Reihe, schwelle: Double): Double? {
        var n = 0
        var ja = 0
        for (k in r.von..r.bis - VORLAUF + 1) {
            val z = zeigte(r, k, schwelle) ?: continue
            n++
            if (z) ja++
        }
        return if (n == 0) null else ja.toDouble() / n
    }

    private fun messen(r: Reihe, monate: List<Int>, schwelle: Double): Messung? {
        val grund = grundquote(r, schwelle) ?: return null
        var treffer = 0
        var von = 0
        var erstes = Int.MAX_VALUE
        for (k in monate) {
            val z = zeigte(r, k, schwelle) ?: continue
            von++
            erstes = minOf(erstes, k)
            if (z) treffer++
        }
        return if (von == 0) null else Messung(schwelle, treffer, von, grund, RezessionNyFed.jahr(erstes))
    }

    // Against slumps of an index: hochs are the days of the highs (days since 1970).
    fun einbrueche(r: Reihe, hochs: List<Int>, schwelle: Double = RezessionNyFed.SCHWELLE): Messung? =
        messen(r, hochs.map { val d = java.time.LocalDate.ofEpochDay(it.toLong()); RezessionNyFed.monat(d.year, d.monthValue) }, schwelle)

    // Against the recessions of the NBER (month of the start)
    fun rezessionen(r: Reihe, schwelle: Double = RezessionNyFed.SCHWELLE): Messung? = messen(r, r.nber.map { it.first }, schwelle)

    // Highs of the slumps from 20 % of an index in the warning review
    fun hochs(warn: WarnRueckblick.Datei?, index: String = "sp500"): List<Int> =
        warn?.indizes?.firstOrNull { it.id == index }?.ereignisse.orEmpty().filter { it.stufe == 20 }.map { it.hoch }

    // Direction for stocks: above the threshold of the measurement the value speaks against stocks. Below it stays neutral, because
    // only the warning is measured.
    fun lage(wert: Double, schwelle: Double = RezessionNyFed.SCHWELLE): Tendenz.Lage =
        Tendenz.Lage(if (wert > schwelle) Tendenz.Richtung.BEARISH else Tendenz.Richtung.NEUTRAL, Tendenz.AKTIEN)
}
