package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Punkt

// Earnings line in the price chart: EPS (diluted, trailing twelve months, otherwise annual values) times a P/E.
// The P/E is 15 or the security's own median. Pure calculation without UI. The earnings come from the existing
// reference dates (Historie078.Basis), the line is in the currency of the candles.
object Gewinnlinie {
    const val KGV_FEST = 15.0

    // largest gap between two reference dates across which the line still connects (annual values are about 365 days apart).
    const val MAX_LUECKE_TAGE = 400L

    // the choice is remembered in the text of the indicators (comma-separated keys), next to the actual indicators.
    const val SCHLUESSEL_FEST = "gewinn15"
    const val SCHLUESSEL_MEDIAN = "gewinnmedian"

    enum class Modus(val schluessel: String) { FEST(SCHLUESSEL_FEST), MEDIAN(SCHLUESSEL_MEDIAN) }

    enum class Grund { KEINE_DATEN, VERLUST, WAEHRUNG }

    // eps: EPS per reference date in the currency of the candles (ascending by day, also non-positive values), medianKgv:
    // median of the own P/E on the reference dates (null with too few reference dates), grund: why there is no line (otherwise null).
    class Daten(val eps: List<Punkt>, val medianKgv: Double?, val grund: Grund?) {
        val verfuegbar: Boolean get() = grund == null && eps.isNotEmpty()
    }

    fun emptyOne(grund: Grund) = Daten(emptyList(), null, grund)

    // line with the P/E it uses.
    class Ergebnis(val werte: List<Double?>, val kgv: Double)

    // chosen type from the keys of the indicator text; null = off.
    fun earningsLineMode(schluessel: Collection<String>): Modus? = when {
        SCHLUESSEL_MEDIAN in schluessel -> Modus.MEDIAN
        SCHLUESSEL_FEST in schluessel -> Modus.FEST
        else -> null
    }

    fun isEarningsLineKey(s: String) = s == SCHLUESSEL_FEST || s == SCHLUESSEL_MEDIAN

    // indicator text with the new choice: the other keys stay, the earnings line goes at the end.
    fun withLineMode(text: String, modus: Modus?): String =
        (text.split(',').map { it.trim() }.filter { it.isNotEmpty() && !isEarningsLineKey(it) } + listOfNotNull(modus?.schluessel)).joinToString(",")

    // indicator text without the earnings line, and the rest, when the indicators are rewritten.
    fun withoutEarningsLine(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() && !isEarningsLineKey(it) }

    fun priceEarningsOrNull(d: Daten, modus: Modus): Double? = when (modus) {
        Modus.FEST -> KGV_FEST
        Modus.MEDIAN -> d.medianKgv?.takeIf { it.isFinite() && it > 0 }
    }

    fun dayOf(zeitMs: Long): Long = zeitMs.floorDiv(86_400_000L)

    // EPS on a day: on the reference date itself its value, between two reference dates linear, after the last one equal to
    // the last value (up to the gap). Before the first reference date, in gaps that are too large and with a non-positive value at
    // one of the two ends null, the line breaks off there.
    fun epsOn(eps: List<Punkt>, tag: Long): Double? {
        var lo = 0
        var hi = eps.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (eps[m].tag <= tag) lo = m + 1 else hi = m
        }
        val i = lo - 1
        if (i < 0) return null
        val a = eps[i]
        if (!(a.wert > 0.0) || !a.wert.isFinite()) return null
        if (tag == a.tag) return a.wert
        val b = eps.getOrNull(i + 1)
        if (b == null) return if (tag - a.tag <= MAX_LUECKE_TAGE) a.wert else null
        val luecke = b.tag - a.tag
        if (luecke > MAX_LUECKE_TAGE || !(b.wert > 0.0) || !b.wert.isFinite()) return null
        return a.wert + (b.wert - a.wert) * (tag - a.tag).toDouble() / luecke
    }

    // line per candle (zeiten: times of the candles in milliseconds); null without data or without a chosen P/E.
    fun lineFor(d: Daten, modus: Modus, zeiten: List<Long>): Ergebnis? {
        if (!d.verfuegbar) return null
        val k = priceEarningsOrNull(d, modus) ?: return null
        val werte = zeiten.map { t -> epsOn(d.eps, dayOf(t))?.let { it * k } }
        return if (werte.any { it != null }) Ergebnis(werte, k) else null
    }

    // median of the own P/E on the reference dates (price from kurse in trading currency, faktor into the reporting currency); null if
    // fewer than Historie078.MINDEST_PUNKTE reference dates yield a meaningful P/E.
    fun medianPriceEarnings(basen: List<Historie078.Basis>, kurse: List<Candle>, faktor: Double): Double? {
        if (kurse.isEmpty()) return null
        val werte = Historie078.seriesOf(Historie078.Art.KGV, basen, kurse, faktor)
            .map { it.wert }.filter { it <= Historie078.upperCap(Historie078.Art.KGV) }.sorted()
        if (werte.size < Historie078.MINDEST_PUNKTE) return null
        return Historie078.percentileOf(werte, 0.5).takeIf { it > 0 }
    }

    // data from the reference dates. waehrungsFaktor: price in reporting currency per price in trading currency (Historie078.waehrungsFaktor),
    // null for different currencies. euroJeHandel: euros per unit of the trading currency with which the candles are converted.
    fun daten(basen: List<Historie078.Basis>, kurse: List<Candle>, waehrungsFaktor: Double?, euroJeHandel: Double?): Daten {
        if (waehrungsFaktor == null || !(waehrungsFaktor > 0.0)) return emptyOne(Grund.WAEHRUNG)
        if (euroJeHandel == null || !(euroJeHandel > 0.0) || !euroJeHandel.isFinite()) return emptyOne(Grund.KEINE_DATEN)
        val roh = basen.mapNotNull { b -> b.eps?.takeIf { it.isFinite() }?.let { Punkt(b.tag, it) } }.sortedBy { it.tag }
        if (roh.isEmpty()) return emptyOne(Grund.KEINE_DATEN)
        if (roh.none { it.wert > 0.0 }) return emptyOne(Grund.VERLUST)
        val eps = roh.map { Punkt(it.tag, it.wert / waehrungsFaktor * euroJeHandel) }
        return Daten(eps, medianPriceEarnings(basen, kurse, waehrungsFaktor), null)
    }
}
