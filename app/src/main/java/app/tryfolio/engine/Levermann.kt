package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

// Levermann points (0.78): checklist after Susan Levermann with 13 criteria, each +1, 0 or −1 point. Threshold of the method: 4 points
// for large stocks, 7 for medium and small ones. Financial stocks (banks, insurers, financial services) without
// EBIT margin and with a lower threshold for the equity ratio. A criterion without a value does not count. Pure calculation.
//
// Deviations from the original, because the app only loads these values:
//  - P/E: the current P/E (earnings of the last twelve months), alternatively the forward one.
//  - P/E as five-year average: price divided by the mean EPS of the last up to five fiscal years
//    (GewinnSchnitt), without the estimates for the current and the next year.
//  - Analyst opinion: average grade from 1 (strong buy) to 5 (strong sell). The thresholds of the three-level
//    scale (from 2.5 and up to 1.5) correspond to 4.0 and 2.0 on the five-level one.
//  - Earnings revisions: EPS estimate for the current quarter today against 30 days ago.
object Levermann {

    enum class Kriterium {
        EK_RENDITE, EBIT_MARGE, EK_QUOTE, KGV, KGV_SCHNITT, ANALYSTEN, ZAHLEN, REVISIONEN, KURS6, KURS12, MOMENTUM, UMKEHR, GEWINNWACHSTUM,
    }

    enum class Groesse { GROSS, MITTEL_KLEIN }

    // From this market capitalisation in euros a stock counts as large.
    const val GROSS_AB = 5e9

    const val KAUF_GROSS = 4
    const val KAUF_MITTEL_KLEIN = 7

    // Thresholds per criterion: above gut a point, below schlecht a point deducted (percent or P/E).
    const val EK_RENDITE_GUT = 20.0
    const val EK_RENDITE_SCHLECHT = 10.0
    const val EBIT_MARGE_GUT = 12.0
    const val EBIT_MARGE_SCHLECHT = 6.0
    const val EK_QUOTE_GUT = 25.0
    const val EK_QUOTE_SCHLECHT = 15.0
    const val EK_QUOTE_FINANZ_GUT = 10.0
    const val EK_QUOTE_FINANZ_SCHLECHT = 5.0
    const val KGV_GUT = 12.0
    const val KGV_SCHLECHT = 16.0
    // Average grade 1 to 5: as a contrary indicator a bad grade gives the point
    const val NOTE_KAUFEN = 2.0
    const val NOTE_VERKAUFEN = 4.0
    // Up to this many analysts the grade applies without reversal for medium and small stocks
    const val WENIG_ANALYSTEN = 5
    // Price on the day of the quarterly figures against the index, in percentage points
    const val ZAHLEN_SCHWELLE = 1.0
    // Earnings revision, price against 6 and 12 months, earnings growth: percent
    const val SCHWELLE = 5.0
    // The reaction to the figures only counts if it is at most this many days back
    const val ZAHLEN_MAX_TAGE = 120L

    // Everything in percent, null without a value. kgv: 0 or negative means loss. note: 1 to 5. zahlen: price on the day of the
    // last quarterly figures minus index in percentage points. revision: earnings estimate against 30 days ago.
    // umkehr: price minus index per month for the last three completed months. boersenwert in euros.
    data class Eingabe(
        val ekRendite: Double? = null,
        val ebitMarge: Double? = null,
        val ekQuote: Double? = null,
        val kgv: Double? = null,
        val kgvSchnitt: Double? = null,
        val note: Double? = null,
        val analysten: Int = 0,
        val zahlen: Double? = null,
        val revision: Double? = null,
        val kurs6: Double? = null,
        val kurs12: Double? = null,
        val umkehr: List<Double>? = null,
        val gewinnwachstum: Double? = null,
        val boersenwert: Double? = null,
        val finanzwert: Boolean = false,
    )

    // punkte null: no value, the criterion does not count. wert: the number behind the point, where there is one.
    data class Zeile(val kriterium: Kriterium, val punkte: Int?, val wert: Double? = null)

    // moeglich: number of criteria (13, for financial stocks 12); bewertet: of those with a value. kaufAb and kauf are null
    // if the market capitalisation is missing. kauf only applies to the rated criteria.
    data class Ergebnis(
        val punkte: Int, val bewertet: Int, val moeglich: Int, val groesse: Groesse?, val kaufAb: Int?, val zeilen: List<Zeile>,
    ) {
        // If criteria are missing, a verdict only applies if it would be the same with every assignment of the missing criteria; else null
        val kauf: Boolean? get() = kaufAb?.let { ab -> Runde12.fixedVerdict(punkte, moeglich - bewertet) { it >= ab } }
        val vollstaendig: Boolean get() = bewertet >= moeglich
    }

    fun sizeFor(boersenwert: Double?): Groesse? = when {
        boersenwert == null || !boersenwert.isFinite() || boersenwert <= 0 -> null
        boersenwert >= GROSS_AB -> Groesse.GROSS
        else -> Groesse.MITTEL_KLEIN
    }

    // +1 above gut, −1 below schlecht, else 0.
    private fun highOf(v: Double?, gut: Double, schlecht: Double): Int? = v?.takeIf { it.isFinite() }?.let { if (it > gut) 1 else if (it < schlecht) -1 else 0 }

    // P/E: below 12 a point, above 16 or with a loss a point deducted.
    fun pePoints(kgv: Double?): Int? = kgv?.takeIf { it.isFinite() }?.let { if (it <= 0 || it > KGV_SCHLECHT) -1 else if (it < KGV_GUT) 1 else 0 }

    // Analyst opinion as a contrary indicator: sell recommendations give the point, buy recommendations the deduction. For
    // medium and small stocks with at most five analysts the grade applies without reversal.
    fun analystPoints(note: Double?, analysten: Int, groesse: Groesse?): Int? {
        if (note == null || !note.isFinite() || note < 1.0 || note > 5.0 || analysten <= 0 || groesse == null) return null
        val gegen = if (note >= NOTE_VERKAUFEN) 1 else if (note <= NOTE_KAUFEN) -1 else 0
        return if (groesse == Groesse.MITTEL_KLEIN && analysten <= WENIG_ANALYSTEN) -gegen else gegen
    }

    // Price momentum rising: the half year gives a point and the year none (trend turns upwards), conversely a deduction.
    fun momentumPoints(p6: Int?, p12: Int?): Int? {
        if (p6 == null || p12 == null) return null
        return if (p6 == 1 && p12 <= 0) 1 else if (p6 == -1 && p12 >= 0) -1 else 0
    }

    // Three-month reversal, large stocks only: weaker than the index in each of the three months a point, stronger in each
    // a deduction. Medium and small stocks get 0.
    fun reversalPoints(monate: List<Double>?, groesse: Groesse?): Int? {
        if (groesse == null) return null
        if (groesse == Groesse.MITTEL_KLEIN) return 0
        if (monate == null || monate.size != 3 || monate.any { !it.isFinite() }) return null
        return if (monate.all { it < 0 }) 1 else if (monate.all { it > 0 }) -1 else 0
    }

    fun computeFrom(e: Eingabe): Ergebnis {
        val g = sizeFor(e.boersenwert)
        val p6 = highOf(e.kurs6, SCHWELLE, -SCHWELLE)
        val p12 = highOf(e.kurs12, SCHWELLE, -SCHWELLE)
        val zeilen = buildList {
            add(Zeile(Kriterium.EK_RENDITE, highOf(e.ekRendite, EK_RENDITE_GUT, EK_RENDITE_SCHLECHT), e.ekRendite))
            if (!e.finanzwert) add(Zeile(Kriterium.EBIT_MARGE, highOf(e.ebitMarge, EBIT_MARGE_GUT, EBIT_MARGE_SCHLECHT), e.ebitMarge))
            add(Zeile(
                Kriterium.EK_QUOTE,
                if (e.finanzwert) highOf(e.ekQuote, EK_QUOTE_FINANZ_GUT, EK_QUOTE_FINANZ_SCHLECHT) else highOf(e.ekQuote, EK_QUOTE_GUT, EK_QUOTE_SCHLECHT),
                e.ekQuote,
            ))
            add(Zeile(Kriterium.KGV, pePoints(e.kgv), e.kgv))
            add(Zeile(Kriterium.KGV_SCHNITT, pePoints(e.kgvSchnitt), e.kgvSchnitt))
            add(Zeile(Kriterium.ANALYSTEN, analystPoints(e.note, e.analysten, g), e.note))
            add(Zeile(Kriterium.ZAHLEN, highOf(e.zahlen, ZAHLEN_SCHWELLE, -ZAHLEN_SCHWELLE), e.zahlen))
            add(Zeile(Kriterium.REVISIONEN, highOf(e.revision, SCHWELLE, -SCHWELLE), e.revision))
            add(Zeile(Kriterium.KURS6, p6, e.kurs6))
            add(Zeile(Kriterium.KURS12, p12, e.kurs12))
            add(Zeile(Kriterium.MOMENTUM, momentumPoints(p6, p12)))
            add(Zeile(Kriterium.UMKEHR, reversalPoints(e.umkehr, g)))
            add(Zeile(Kriterium.GEWINNWACHSTUM, highOf(e.gewinnwachstum, SCHWELLE, -SCHWELLE), e.gewinnwachstum))
        }
        val kaufAb = when (g) { Groesse.GROSS -> KAUF_GROSS; Groesse.MITTEL_KLEIN -> KAUF_MITTEL_KLEIN; null -> null }
        return Ergebnis(zeilen.sumOf { it.punkte ?: 0 }, zeilen.count { it.punkte != null }, zeilen.size, g, kaufAb, zeilen)
    }

    // Traffic light of the core line (app display): green from the buy threshold, red with a negative sum, otherwise yellow.
    // With missing criteria only a verdict that they cannot change: never a more favourable verdict because data is missing.
    fun trafficLightOf(e: Ergebnis): Bewertungsblick.Ampel? {
        if (e.bewertet == 0) return null
        return Runde12.fixedVerdict(e.punkte, e.moeglich - e.bewertet) { p ->
            when {
                e.kaufAb != null && p >= e.kaufAb -> Bewertungsblick.Ampel.GRUEN
                p < 0 -> Bewertungsblick.Ampel.ROT
                else -> Bewertungsblick.Ampel.GELB
            }
        }
    }

    // ---------------------------------------------------------------- Price measures from daily prices (oldest first)

    // Change of the last closing price against the close monate months ago in percent; null if the series does not reach
    // back that far (the comparison price may be at most ten days older than the reference date).
    fun priceReaction(kerzen: List<Candle>, monate: Int): Double? {
        fun dayFrom(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneOffset.UTC).toLocalDate()
        val letzte = kerzen.lastOrNull { it.close > 0 } ?: return null
        val stichtag = dayFrom(letzte.t).minusMonths(monate.toLong()).toEpochDay()
        val alt = kerzen.lastOrNull { it.close > 0 && dayFrom(it.t).toEpochDay() <= stichtag } ?: return null
        if (stichtag - dayFrom(alt.t).toEpochDay() > 10) return null
        return (letzte.close / alt.close - 1.0) * 100.0
    }

    // Last closing price per calendar month (UTC), key year times 12 plus month.
    private fun monthEnds(kerzen: List<Candle>): Map<Int, Double> {
        val aus = LinkedHashMap<Int, Double>()
        for (k in kerzen) {
            if (!(k.close > 0)) continue
            val d = Instant.ofEpochMilli(k.t).atZone(ZoneOffset.UTC).toLocalDate()
            aus[d.year * 12 + d.monthValue - 1] = k.close
        }
        return aus
    }

    // Price minus index in percentage points for the last three completed calendar months, oldest first. The
    // current month is that of the last price. null if the price of stock or index is missing at one of the four month ends.
    fun reversalMonths(aktie: List<Candle>, index: List<Candle>): List<Double>? {
        val a = monthEnds(aktie)
        val i = monthEnds(index)
        val jetzt = a.keys.maxOrNull() ?: return null
        return (3 downTo 1).map { n ->
            val m = jetzt - n
            val a0 = a[m - 1] ?: return null
            val a1 = a[m] ?: return null
            val i0 = i[m - 1] ?: return null
            val i1 = i[m] ?: return null
            (a1 / a0 - 1.0) * 100.0 - (i1 / i0 - 1.0) * 100.0
        }
    }

    // Price step of the stock on the reaction day minus step of the index on the same day, in percentage points. tag: trading day of the
    // reaction (days since 1970 in zone), schritt: price step of the stock in percent. null if the index has no
    // price on that day.
    fun earningsVersusIndex(schritt: Double, tag: Long, index: List<Candle>, zone: ZoneId): Double? {
        fun dayFrom(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
        val i = index.indexOfLast { dayFrom(it.t) <= tag }
        if (i < 1) return null
        // The index may be quoted on the reaction day or the trading day before (holiday at the other exchange)
        if (tag - dayFrom(index[i].t) > 1) return null
        val vor = index[i - 1].close
        val nach = index[i].close
        if (!(vor > 0) || !(nach > 0) || !schritt.isFinite()) return null
        return schritt - (nach / vor - 1.0) * 100.0
    }

    // Change of an estimate in percent, relative to the absolute value of the old value; null without an old value.
    fun revisionPercent(jetzt: Double?, vorher: Double?): Double? =
        if (jetzt != null && vorher != null && jetzt.isFinite() && vorher.isFinite() && vorher != 0.0) (jetzt - vorher) / abs(vorher) * 100.0 else null
}
