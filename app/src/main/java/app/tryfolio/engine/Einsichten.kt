package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor

// [0.88] Insights as sentences on the security page: from numbers the app already computes, up to six short
// sentences arise (position in the 52-week range, P/E against its own median, operating leverage, record of earnings surprises,
// largest segment). Pure computation without network and without java.*; the caller passes finished numbers and a formatter.
// Each insight names the case (key of the sentence in i18n/Einsichten0812Texte), the inserted values as text and the
// calculation behind it, which appears on tapping. If a basis is missing, the sentence is missing; nothing is estimated.
object Einsichten {

    enum class Art { LAGE_52, KGV_EIGEN, HEBEL, BILANZ, SEGMENT }

    // Insight: fall together with art gives the text key "<art>.<fall>"; args go into the sentence, rechnung into the explanation.
    class Einsicht(val art: Art, val fall: String, val args: List<String>, val rechnung: List<String>, val werte: List<Double> = emptyList())

    interface Format {
        fun pct(v: Double, stellen: Int): String
        fun numberFrom(v: Double, stellen: Int): String
        fun priceFor(v: Double): String
        fun compacted(v: Double): String
    }

    // ------------------------------------------------------------ Thresholds

    // Up to this distance below the 52-week high the price counts as near the high
    const val NAH_HOCH = 0.02

    // Up to this distance above the 52-week low the price counts as near the low
    const val NAH_TIEF = 0.05

    // A price further than this factor outside the 52-week range does not fit it (other currency or data error)
    const val KURS_TOLERANZ = 1.5

    // Distance to the own median from which the P/E counts as above or below average
    const val KGV_ABSTAND = 0.10

    // A revenue change smaller than this (fraction) makes the leverage quotient unusable
    const val MIN_UMSATZWANDEL = 0.02

    // Leverage from this value: earnings grow (or fall) considerably more strongly than revenue; below HEBEL_GLEICH they lag behind
    const val HEBEL_HOCH = 1.5
    const val HEBEL_GLEICH = 0.8

    // Minimum number of quarters with an estimate for the record, the last ANZAHL_QUARTALE are evaluated
    const val MIN_QUARTALE = 3
    const val ANZAHL_QUARTALE = 4

    // From this share of revenue the largest segment counts as the focus
    const val SEGMENT_STARK = 0.60

    const val MAX_SAETZE = 6

    // ------------------------------------------------------------ Inputs

    class Lage(val preis: Double, val hoch: Double, val tief: Double)

    // heute, median: multiple (P/E); vonTag and bisTag: days since 1970 of the series the median comes from; n: number of reference dates
    class KgvSchnitt(val heute: Double, val median: Double, val vonTag: Long, val bisTag: Long, val n: Int)

    // Two fiscal years: new and old, with label (e.g. "2025"), revenue and operating profit in the reporting currency
    class JahrePaar(val labelNeu: String, val labelAlt: String, val umsatzNeu: Double, val umsatzAlt: Double, val ergNeu: Double, val ergAlt: Double)

    // actual and expected per quarter, oldest first
    class Quartale(val paare: List<Pair<Double, Double>>)

    // Segments (name, share of revenue as a fraction 0 to 1) of the annual report with fiscal year
    class Segmente(val anteile: List<Pair<String, Double>>, val jahr: Int)

    // ------------------------------------------------------------ Computation

    // Fraction as a percentage without sign; below 10 percent with one decimal place
    internal fun percentOf(f: Format, anteil: Double): String {
        val p = abs(anteil) * 100.0
        return f.pct(p, if (p < 10.0) 1 else 0)
    }

    fun situationOf(e: Lage?, f: Format): Einsicht? {
        if (e == null || !(e.preis > 0.0 && e.hoch > 0.0 && e.tief > 0.0) || e.hoch < e.tief) return null
        if (e.preis > e.hoch * KURS_TOLERANZ || e.preis < e.tief / KURS_TOLERANZ) return null
        val zumHoch = e.preis / e.hoch - 1.0
        val zumTief = e.preis / e.tief - 1.0
        val lage = if (e.hoch > e.tief) ((e.preis - e.tief) / (e.hoch - e.tief)).coerceIn(0.0, 1.0) else 1.0
        val rechnung = listOf(f.priceFor(e.preis), f.priceFor(e.hoch), f.priceFor(e.tief), f.pct(zumHoch * 100.0, 1), f.pct(zumTief * 100.0, 1), f.pct(lage * 100.0, 0))
        val werte = listOf(zumHoch, zumTief, lage)
        val fall = when {
            e.preis >= e.hoch -> "amHoch"
            zumHoch >= -NAH_HOCH -> "hoch"
            e.preis <= e.tief -> "amTief"
            zumTief <= NAH_TIEF -> "tief"
            lage >= 2.0 / 3.0 -> "mitteO"
            lage <= 1.0 / 3.0 -> "mitteU"
            else -> "mitteM"
        }
        val args = when (fall) {
            "amHoch", "amTief" -> emptyList()
            "tief" -> listOf(percentOf(f, zumTief))
            else -> listOf(percentOf(f, zumHoch))
        }
        return Einsicht(Art.LAGE_52, fall, args, rechnung, werte)
    }

    // Year from days since 1970
    internal fun yearFromDay(tag: Long): Int = 1970 + floor(tag / 365.2425).toInt()

    fun priceEarningsOrNull(e: KgvSchnitt?, f: Format): Einsicht? {
        if (e == null || !(e.heute > 0.0 && e.median > 0.0) || e.n <= 0) return null
        val abstand = e.heute / e.median - 1.0
        val fall = when {
            abstand >= KGV_ABSTAND -> "ueber"
            abstand <= -KGV_ABSTAND -> "unter"
            else -> "gleich"
        }
        val jahr = yearFromDay(e.vonTag).toString()
        val args = listOf(f.numberFrom(e.heute, 1), percentOf(f, abstand), f.numberFrom(e.median, 1), jahr)
        val rechnung = listOf(f.numberFrom(e.heute, 1), f.pct(abstand * 100.0, 1), f.numberFrom(e.median, 1), jahr, e.n.toString())
        return Einsicht(Art.KGV_EIGEN, fall, args, rechnung, listOf(abstand))
    }

    fun leverageOf(e: JahrePaar?, f: Format): Einsicht? {
        if (e == null || !(e.umsatzNeu > 0.0 && e.umsatzAlt > 0.0 && e.ergNeu > 0.0 && e.ergAlt > 0.0)) return null
        if (!(e.ergNeu.isFinite() && e.umsatzNeu.isFinite())) return null
        val wu = e.umsatzNeu / e.umsatzAlt - 1.0
        val we = e.ergNeu / e.ergAlt - 1.0
        if (abs(wu) < MIN_UMSATZWANDEL) return null
        val h = we / wu
        val fall = if (wu > 0.0) {
            when {
                we < 0.0 -> "schwachMinus"
                h >= HEBEL_HOCH -> "hoch"
                h >= HEBEL_GLEICH -> "gleich"
                else -> "schwachPlus"
            }
        } else {
            when {
                we >= 0.0 -> "abwaertsPlus"
                h >= HEBEL_HOCH -> "abwaerts"
                else -> "abwaertsMild"
            }
        }
        val args = listOf(percentOf(f, wu), percentOf(f, we), f.numberFrom(h, 1))
        val rechnung = listOf(
            e.labelNeu, e.labelAlt, f.compacted(e.umsatzNeu), f.compacted(e.umsatzAlt), f.compacted(e.ergNeu), f.compacted(e.ergAlt),
            f.pct(wu * 100.0, 1), f.pct(we * 100.0, 1), f.numberFrom(h, 1),
        )
        return Einsicht(Art.HEBEL, fall, args, rechnung, listOf(wu, we, h))
    }

    fun balanceOf(e: Quartale?, f: Format): Einsicht? {
        if (e == null) return null
        val brauchbar = e.paare.filter { Gewinnueberraschung.isComparable(it.first, it.second) && Gewinnueberraschung.deviationFromEstimate(it.first, it.second) != null }
        val b = Gewinnueberraschung.balanceOf(brauchbar, ANZAHL_QUARTALE)
        if (b.gezaehlt < MIN_QUARTALE) return null
        val rahmen = b.gezaehlt - b.uebertroffen - b.verfehlt
        val fall = when {
            b.uebertroffen == b.gezaehlt -> "alle"
            b.verfehlt == b.gezaehlt -> "keine"
            rahmen == b.gezaehlt -> "rahmen"
            else -> "gemischt"
        }
        val args = listOf(b.gezaehlt.toString(), b.uebertroffen.toString(), b.verfehlt.toString())
        val rechnung = listOf(f.pct(Gewinnueberraschung.SCHWELLE, 0), b.gezaehlt.toString(), b.uebertroffen.toString(), b.verfehlt.toString(), rahmen.toString())
        return Einsicht(Art.BILANZ, fall, args, rechnung, listOf(b.uebertroffen.toDouble(), b.verfehlt.toDouble(), b.gezaehlt.toDouble()))
    }

    fun segmentInsight(e: Segmente?, f: Format): Einsicht? {
        if (e == null) return null
        val s = e.anteile.filter { it.second.isFinite() && it.second > 0.0 && it.first.isNotBlank() }.sortedByDescending { it.second }
        if (s.size < 2) return null
        val vorn = s[0]
        val fall = if (vorn.second >= SEGMENT_STARK) "stark" else "vorn"
        val args = listOf(vorn.first, percentOf(f, vorn.second))
        val rechnung = listOf(e.jahr.toString(), s[1].first, percentOf(f, s[1].second), percentOf(f, SEGMENT_STARK))
        return Einsicht(Art.SEGMENT, fall, args, rechnung, listOf(vorn.second, s[1].second))
    }

    // All insights in fixed order, at most MAX_SAETZE
    fun allOf(lage: Lage?, kgv: KgvSchnitt?, hebel: JahrePaar?, bilanz: Quartale?, segment: Segmente?, f: Format): List<Einsicht> =
        listOfNotNull(situationOf(lage, f), priceEarningsOrNull(kgv, f), leverageOf(hebel, f), balanceOf(bilanz, f), segmentInsight(segment, f)).take(MAX_SAETZE)
}
