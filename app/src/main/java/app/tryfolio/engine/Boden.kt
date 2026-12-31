package app.tryfolio.engine

// Bottom signals (0.78), the counterpart of the bubble detector: metrics that came together at earlier lows of the
// stock market. Valuation low, yield spread of stocks over bonds high, index fallen sharply,
// volatility high. None names the day of the low; after large crashes they often stayed met for months.
// Data as for the bubble detector: P/E of the S&P 500 (SPY), yield of ten-year US bonds, S&P 500, VIX.
object Boden {

    const val KGV = "kgv"
    const val PRAEMIE = "praemie"
    const val RUECKGANG = "rueckgang"
    const val SCHWANKUNG = "schwankung"

    // Display order
    val ALLE = listOf(KGV, PRAEMIE, RUECKGANG, SCHWANKUNG)

    enum class Lage { ERFUELLT, NAHE, FERN }

    // zusatz: for the decline, the change over two years in percent.
    data class Zeichen(val schluessel: String, val wert: Double, val lage: Lage, val zusatz: Double? = null)

    // Thresholds: met and near per signal.
    const val KGV_ERFUELLT = 10.0
    const val KGV_NAHE = 14.0
    const val PRAEMIE_ERFUELLT = 5.0
    const val PRAEMIE_NAHE = 3.0
    const val JAHR_ERFUELLT = -30.0
    const val ZWEI_JAHRE_ERFUELLT = -33.0
    const val RUECKGANG_NAHE = -20.0
    const val VIX_ERFUELLT = 30.0
    const val VIX_NAHE = 20.0

    // Price-earnings ratio of the S&P 500: met below 10 (single digit at the lows of 1974 and 1982), near below 14.
    fun priceEarningsOrNull(pe: Double?): Zeichen? = pe?.takeIf { it.isFinite() && it > 0 }?.let {
        Zeichen(KGV, it, if (it < KGV_ERFUELLT) Lage.ERFUELLT else if (it < KGV_NAHE) Lage.NAHE else Lage.FERN)
    }

    // Earnings yield of stocks minus yield of ten-year US bonds in percentage points (Blasen.praemie): met from 5,
    // near from 3.
    fun premiumOf(punkte: Double?): Zeichen? = punkte?.takeIf { it.isFinite() }?.let {
        Zeichen(PRAEMIE, it, if (it >= PRAEMIE_ERFUELLT) Lage.ERFUELLT else if (it >= PRAEMIE_NAHE) Lage.NAHE else Lage.FERN)
    }

    // Change of the last price against the price tage days earlier in percent. kurse: (time in ms, close), oldest
    // first. Null if the series does not reach back that far (the comparison price may be at most ten days older).
    fun changeBetween(kurse: List<Pair<Long, Double>>, tage: Int): Double? {
        val letzter = kurse.lastOrNull()?.takeIf { it.second > 0 } ?: return null
        val ziel = letzter.first - tage * 86_400_000L
        val alt = kurse.lastOrNull { it.first <= ziel }?.takeIf { ziel - it.first <= 10 * 86_400_000L && it.second > 0 } ?: return null
        return (letzter.second / alt.second - 1) * 100
    }

    // Index decline: met with at least 30 % loss over twelve months or around a third over two years,
    // near from 20 % loss in one of the two periods. Null without the twelve-month value.
    fun declineOf(jahr: Double?, zweiJahre: Double?): Zeichen? {
        val a = jahr?.takeIf { it.isFinite() } ?: return null
        val b = zweiJahre?.takeIf { it.isFinite() }
        val lage = when {
            a <= JAHR_ERFUELLT || (b != null && b <= ZWEI_JAHRE_ERFUELLT) -> Lage.ERFUELLT
            a <= RUECKGANG_NAHE || (b != null && b <= RUECKGANG_NAHE) -> Lage.NAHE
            else -> Lage.FERN
        }
        return Zeichen(RUECKGANG, a, lage, b)
    }

    // Volatility: VIX met from 30, near from 20 (the same thresholds as the early warning sign).
    fun fluctuationOf(vix: Double?): Zeichen? = vix?.takeIf { it.isFinite() && it > 0 }?.let {
        Zeichen(SCHWANKUNG, it, if (it >= VIX_ERFUELLT) Lage.ERFUELLT else if (it >= VIX_NAHE) Lage.NAHE else Lage.FERN)
    }

    enum class Stufe { KEINE, EINZELNE, VIELE }

    const val MINDESTENS = 3

    // Overall picture: "many" from three met signals, "some" from one met or two near, otherwise none.
    // Null with fewer than three signals.
    fun overallOf(liste: List<Zeichen>): Stufe? {
        if (liste.size < MINDESTENS) return null
        val erfuellt = liste.count { it.lage == Lage.ERFUELLT }
        val nahe = liste.count { it.lage == Lage.NAHE }
        return when {
            erfuellt >= 3 -> Stufe.VIELE
            erfuellt >= 1 || nahe >= 2 -> Stufe.EINZELNE
            else -> Stufe.KEINE
        }
    }

    // Signals in display order from the loaded quantities; what is missing is missing.
    fun signsOf(pe: Double?, praemie: Double?, index: List<Pair<Long, Double>>, vix: Double?): List<Zeichen> = listOfNotNull(
        priceEarningsOrNull(pe), premiumOf(praemie), declineOf(changeBetween(index, 365), changeBetween(index, 730)), fluctuationOf(vix),
    )
}
