package app.tryfolio.engine

import kotlin.math.roundToInt

// [Ausblick 0.77] Strength per signal in the outlook: how much impact a signal had in the past. It is measured
// from the bundled reviews of the app (TendenzRueckblick for inventories and drought, WarnRueckblick for
// initial claims and bubble signs), each as the lead of the hit rate over the base rate. Signals without a review
// (Polymarket, rate futures, fallback sources) get a set level from the source weight of Ausblickgesamt.
object AusblickStaerke {
    // Four levels, 0 means no lead measured.
    const val STUFEN = 4

    // Time spans of the trend review only count with at least this many non-overlapping cases.
    const val MIN_UNABHAENGIG = TendenzRueckblick.MIN_UNABHAENGIG

    // Crashes from 20 % in the warning review: below that no measurement, up to SICHER_EINBRUECHE at most level 2.
    const val MIN_EINBRUECHE = 5
    const val SICHER_EINBRUECHE = 10
    const val DECKEL = 2

    // Strongest source weight in Ausblickgesamt, corresponds to the top level for set values.
    const val GEWICHT_MAX = 1.2

    // gemessen: from a review of the app, otherwise set.
    data class Staerke(val stufe: Int, val gemessen: Boolean)

    // Lead of the hit rate (share, 0.05 = 5 percentage points) onto the four levels.
    fun levelOf(vorsprung: Double): Int = when {
        !(vorsprung > 0) -> 0
        vorsprung < 0.05 -> 1
        vorsprung < 0.15 -> 2
        vorsprung < 0.30 -> 3
        else -> 4
    }

    // Trend review: average lead (hit rate minus base rate) over all time spans of the group „alle“
    // with enough independent cases. Without evidence (no time span evidenced) at most level 2. null without a checked signal.
    fun strengthFromTendency(signale: List<TendenzRueckblick.Signal?>): Staerke? {
        val z = signale.filterNotNull().filter { it.status == TendenzRueckblick.GEPRUEFT }
            .flatMap { it.gruppen["alle"].orEmpty() }.filter { it.unabhaengig >= MIN_UNABHAENGIG }
        if (z.isEmpty()) return null
        val s = levelOf(z.map { it.treffer - it.grund }.average())
        return Staerke(if (z.any { it.belegt }) s else minOf(s, DECKEL), true)
    }

    // Warning review: share of the crashes from 20 % that the sign warned of in the year before, minus share of the
    // days with a warning. With fewer than ten crashes at most level 2, with fewer than five no measurement.
    fun strengthFromWarning(b: WarnRueckblick.Bilanz?): Staerke? {
        if (b == null || b.auswertbar < MIN_EINBRUECHE) return null
        val s = levelOf(b.treffer.toDouble() / b.auswertbar - b.zeitAnteil)
        return Staerke(if (b.auswertbar < SICHER_EINBRUECHE) minOf(s, DECKEL) else s, true)
    }

    // Own measurement against crashes: hit rate minus base rate (share), with the same limits for the number of cases as
    // in the warning review.
    fun strengthFromMeasurement(treffer: Int, von: Int, grund: Double): Staerke? {
        if (von < MIN_EINBRUECHE) return null
        val s = levelOf(treffer.toDouble() / von - grund)
        return Staerke(if (von < SICHER_EINBRUECHE) minOf(s, DECKEL) else s, true)
    }

    // Level from the set source weight (at least 1).
    fun fixedStrength(gewicht: Double): Staerke = Staerke((gewicht / GEWICHT_MAX * STUFEN).roundToInt().coerceIn(1, STUFEN), false)

    // Entry of the outlook (keys as in Ausblickgesamt). Inventories, air passengers and drought from the trend review (drought over
    // all grains), initial claims from the warning review of the S&P 500, the recession probability of the New York Fed
    // against the crashes of the S&P 500 (NyFedMessung), the rest set.
    fun strengthForSignal(
        schluessel: String, tendenz: TendenzRueckblick.Datei?, warn: WarnRueckblick.Datei?, nyFed: RezessionNyFed.Reihe? = null,
    ): Staerke {
        val gemessen = when (schluessel) {
            Fruehindikatoren.DUERRE -> strengthFromTendency(tendenz?.signale.orEmpty().filterKeys { it.startsWith(Fruehindikatoren.DUERRE + ":") }.values.toList())
            Fruehindikatoren.ROHOEL, Fruehindikatoren.CUSHING, Fruehindikatoren.BENZIN, Fruehindikatoren.DESTILLAT, Fruehindikatoren.GAS_US,
            Fruehindikatoren.GAS_EU, Fruehindikatoren.FLUGGAESTE ->
                strengthFromTendency(listOf(tendenz?.signale?.get(schluessel)))
            Fruehindikatoren.ERSTANTRAEGE -> strengthFromWarning(WarnRueckblick.balanceOf(warn, INDEX, WarnRueckblick.ERSTANTRAEGE))
            NyFedMessung.SCHLUESSEL ->
                nyFed?.let { NyFedMessung.marketDrawdowns(it, NyFedMessung.runningHighs(warn, INDEX)) }?.let { strengthFromMeasurement(it.treffer, it.von, it.grund) }
            else -> null
        }
        return gemessen ?: fixedStrength(Ausblickgesamt.quelle(schluessel).basis)
    }

    // Bubble signs (keys from Blasen): warning review of the S&P 500, the trend row is called „hitze“ there.
    fun strengthForBubble(schluessel: String, warn: WarnRueckblick.Datei?): Staerke {
        val id = when (schluessel) {
            Blasen.CAPE, Blasen.KGV, Blasen.BUFFETT, Blasen.PRAEMIE, Blasen.MARGIN -> schluessel
            Blasen.TREND -> WarnRueckblick.HITZE
            else -> null
        }
        return id?.let { strengthFromWarning(WarnRueckblick.balanceOf(warn, INDEX, it)) } ?: fixedStrength(Ausblickgesamt.quelle(schluessel).basis)
    }

    private const val INDEX = "sp500"
}
