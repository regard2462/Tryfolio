package app.tryfolio.engine

import app.tryfolio.data.Candle

// Movement of the matching market price since the publication of a filing (0.68).
// Replaces the estimate "Im Preis?" (priced in?) when there is none from history.
object SeitMeldung {
    // MIT: moved in the direction of the filing, GEGEN: against it, KAUM: movement below the threshold, OFFEN: filing without a clear direction
    enum class Lauf { MIT, GEGEN, KAUM, OFFEN }

    // markt: ticker at Yahoo; ab: day of the filing (days since 1970); bewegung: fraction (0.012 = 1.2 %), with vergleich against this index;
    // tage: trading days since the filing; bewegung and lauf null: there has been no trading day since the filing
    data class Ergebnis(val markt: String, val ab: Long, val bewegung: Double?, val tage: Int, val lauf: Lauf?)

    const val SCHWELLE = 0.01

    private const val TAG_MS = 86_400_000L

    // Which market price matches the filing; null if none matches
    fun marketOf(schluessel: String, getreide: String? = null): String? = when (schluessel) {
        Fruehindikatoren.ROHOEL, Fruehindikatoren.CUSHING -> "CL=F"
        Fruehindikatoren.BENZIN -> "RB=F"
        Fruehindikatoren.DESTILLAT -> "HO=F"
        Fruehindikatoren.GAS_US -> "NG=F"
        Fruehindikatoren.GAS_EU -> Fruehindikatoren.TTF
        Fruehindikatoren.DUERRE -> Fruehindikatoren.grainKey(getreide)
        Fruehindikatoren.FLUGGAESTE -> Fruehindikatoren.AIRLINES
        else -> null
    }

    // Index used for comparison so that the overall market does not count as a signal
    fun comparisonOf(schluessel: String): String? =
        if (schluessel == Fruehindikatoren.FLUGGAESTE) Fruehindikatoren.BREITER_MARKT else null

    // Day of publication from the reference date.
    // Holidays can shift the filing by one day, the day is therefore approximate.
    fun filingDay(schluessel: String, stand: Long): Long = when (schluessel) {
        Fruehindikatoren.ROHOEL, Fruehindikatoren.BENZIN, Fruehindikatoren.DESTILLAT,
        Fruehindikatoren.CUSHING, Fruehindikatoren.SPR -> stand + 5
        Fruehindikatoren.GAS_US -> stand + 6
        Fruehindikatoren.ERSTANTRAEGE -> stand + 5
        Fruehindikatoren.DUERRE -> stand + 2
        else -> stand + 1
    }

    // Did the movement go in the direction of the filing?
    fun classify(bewegung: Double, richtung: Int, schwelle: Double = SCHWELLE): Lauf = when {
        richtung == 0 -> Lauf.OFFEN
        kotlin.math.abs(bewegung) < schwelle -> Lauf.KAUM
        (bewegung > 0) == (richtung > 0) -> Lauf.MIT
        else -> Lauf.GEGEN
    }

    // Base is the last close before the filing day, so that the reaction on the filing day counts
    fun calculate(markt: String, kurse: List<Candle>, index: List<Candle>?, ab: Long, richtung: Int): Ergebnis? {
        if (kurse.isEmpty()) return null
        var i = kurse.size - 1
        while (i >= 0 && kurse[i].t.floorDiv(TAG_MS) >= ab) i--
        if (i < 0) return null
        // No trading day yet on or after the filing day
        if (i == kurse.size - 1) return Ergebnis(markt, ab, null, 0, null)
        val (bewegung, tage) = Eingepreist.seit(kurse, index, kurse[i].t) ?: return null
        return Ergebnis(markt, ab, bewegung, tage, classify(bewegung, richtung))
    }
}
