package app.tryfolio.engine

import kotlin.math.abs

// [0.83] Profit per segment, earnings quality and coverage of the distribution. Pure calculation without network and without java.*.
// Nothing is estimated: if an item is missing, the value is missing. Banks and insurers are not calculated by the caller
// (Qualitaet.ausgenommen), cash flow says nothing there.
object SegmentQualitaet {

    // ------------------------------------------------------------ Profit per segment

    class SegmentGewinn(val name: String, val umsatz: Double, val gewinn: Double)

    // marge: profit divided by revenue of the segment (null without revenue). anteil: profit divided by operating profit of the group
    // (null if that is not positive). A loss gives a negative margin and a negative share.
    class SegmentZeile(val name: String, val umsatz: Double, val gewinn: Double, val marge: Double?, val anteil: Double?)

    // zeilen: by profit descending. nichtZugeordnet: group profit minus sum of the segments (corporate costs, eliminations),
    // null if the sum works out. With the shares of the rows the share of nichtZugeordnet adds up to 100 %.
    class SegmentErgebnis(
        val zeilen: List<SegmentZeile>, val konzernGewinn: Double, val konzernMarge: Double?,
        val nichtZugeordnet: Double?, val nichtZugeordnetAnteil: Double?,
    )

    // A difference of up to 0.1 % of group profit counts as working out (rounding of the reported figures)
    const val TOLERANZ = 0.001

    // At least two segments: with a single one only the group margin appears twice. konzernUmsatz: revenue of the group.
    fun topSegments(segmente: List<SegmentGewinn>, konzernGewinn: Double?, konzernUmsatz: Double?): SegmentErgebnis? {
        if (konzernGewinn == null || !konzernGewinn.isFinite()) return null
        val gueltig = segmente.filter { it.gewinn.isFinite() && it.umsatz.isFinite() }
        if (gueltig.size < 2 || gueltig.size != segmente.size) return null
        fun shareOf(g: Double): Double? = if (konzernGewinn > 0.0) g / konzernGewinn else null
        val zeilen = gueltig.sortedByDescending { it.gewinn }.map {
            SegmentZeile(it.name, it.umsatz, it.gewinn, if (it.umsatz > 0.0) it.gewinn / it.umsatz else null, shareOf(it.gewinn))
        }
        val diff = konzernGewinn - zeilen.sumOf { it.gewinn }
        val offen = abs(diff) > TOLERANZ * abs(konzernGewinn)
        return SegmentErgebnis(
            zeilen, konzernGewinn, konzernUmsatz?.takeIf { it > 0.0 }?.let { konzernGewinn / it },
            if (offen) diff else null, if (offen) shareOf(diff) else null,
        )
    }

    // From the analysis of the annual report (empty without segment profits)
    fun topSegments(b: app.tryfolio.market.SecBericht.Auswertung): SegmentErgebnis? =
        if (b.segGewinne.isEmpty()) null else topSegments(b.segGewinne.map { SegmentGewinn(it.n, it.u, it.g) }, b.gewinnGesamt, b.gesamt)

    // ------------------------------------------------------------ Earnings quality

    // conversion: operating cash flow divided by net income (only with positive earnings). accruals: (net income minus operating
    // cash flow) divided by average total assets of year end and previous year end (only with an immediately preceding year).
    class EqJahr(val ende: String, val conversion: Double?, val accruals: Double?)

    // conversion: sum of operating cash flow divided by sum of net income of the years with both items (null for a sum up to zero).
    // accruals: value of the latest year for which it can be computed, with its year end (accrualsEnde).
    class Ertragsqualitaet(
        val jahre: List<EqJahr>, val conversion: Double?, val conversionJahre: Int, val conversionVon: String, val conversionBis: String,
        val accruals: Double?, val accrualsEnde: String,
    )

    const val MAX_JAHRE = 5
    const val CONVERSION_MAX = 10.0

    // Months since year 0 from "JJJJ-MM-TT"; -1 for an unreadable value
    private fun monthsOf(ende: String): Int {
        val j = ende.take(4).toIntOrNull() ?: return -1
        val m = ende.drop(5).take(2).toIntOrNull() ?: return -1
        return j * 12 + m
    }

    // Is b the fiscal year immediately after a (ten to fourteen months apart)?
    private fun isFollowingQuarter(a: String, b: String): Boolean {
        val x = monthsOf(a); val y = monthsOf(b)
        return x >= 0 && y >= 0 && (y - x) in 10..14
    }

    fun earningsQuality(alle: List<Qualitaet.Jahr>): Ertragsqualitaet? {
        val sortiert = alle.sortedBy { it.ende }
        val fenster = sortiert.takeLast(MAX_JAHRE)
        val jahre = fenster.map { j ->
            val i = sortiert.indexOf(j)
            val vor = if (i > 0 && isFollowingQuarter(sortiert[i - 1].ende, j.ende)) sortiert[i - 1] else null
            val ni = j.nettogewinn; val cf = j.cashflow
            val conv = if (ni != null && cf != null && ni > 0.0) cf / ni else null
            val a0 = vor?.bilanzsumme; val a1 = j.bilanzsumme
            val schnitt = if (a0 != null && a1 != null && a0 > 0.0 && a1 > 0.0) (a0 + a1) / 2.0 else null
            val acc = if (ni != null && cf != null && schnitt != null) (ni - cf) / schnitt else null
            EqJahr(j.ende, conv, acc)
        }
        val paare = fenster.filter { it.nettogewinn != null && it.cashflow != null }
        val sumNi = paare.sumOf { it.nettogewinn!! }
        val sumCf = paare.sumOf { it.cashflow!! }
        // [0.90] A sum of earnings near zero (BASF: 2.5 bn against 28.4 bn cash flow, 1,128 %) says nothing about the conversion: from tenfold on no figure
        val conv = if (paare.isNotEmpty() && sumNi > 0.0 && sumCf / sumNi <= CONVERSION_MAX) sumCf / sumNi else null
        val acc = jahre.lastOrNull { it.accruals != null }
        if (conv == null && acc == null) return null
        return Ertragsqualitaet(
            jahre, conv, paare.size, paare.firstOrNull()?.ende.orEmpty(), paare.lastOrNull()?.ende.orEmpty(),
            acc?.accruals, acc?.ende.orEmpty(),
        )
    }

    // ------------------------------------------------------------ Coverage of the distribution

    enum class Stufe { GUT, KNAPP, NICHT }

    // Limits of the ratio (distribution divided by free cash flow): up to GUT_BIS well covered, up to KNAPP_BIS tight, above that not covered
    const val GUT_BIS = 0.60
    const val KNAPP_BIS = 1.00

    fun levelOf(ausschuettung: Double, fcf: Double): Stufe {
        if (fcf <= 0.0) return Stufe.NICHT
        val q = ausschuettung / fcf
        return if (q <= GUT_BIS + 1e-12) Stufe.GUT else if (q <= KNAPP_BIS + 1e-12) Stufe.KNAPP else Stufe.NICHT
    }

    // quote: null for free cash flow up to zero
    class DeckungJahr(val ende: String, val dividenden: Double, val rueckkauf: Double, val fcf: Double, val quote: Double?, val stufe: Stufe) {
        val ausschuettung: Double get() = dividenden + rueckkauf
    }

    // jahre: years with distribution and free cash flow, oldest first (at most five). quote and stufe: sum of the distribution
    // divided by sum of the free cash flow of these years.
    class Deckung(val jahre: List<DeckungJahr>, val quote: Double?, val stufe: Stufe, val mitRueckkauf: Boolean)

    // A year counts if free cash flow (the source's value, otherwise operating cash flow minus capital expenditure) and at least one
    // distribution item are available and the distribution is positive. If one of the two items is missing, it counts as zero.
    fun cashCoverage(alle: List<Qualitaet.Jahr>): Deckung? {
        val jahre = alle.sortedBy { it.ende }.takeLast(MAX_JAHRE).mapNotNull { j ->
            if (j.dividenden == null && j.rueckkauf == null) return@mapNotNull null
            val fcf = Runde18.unleveredCashFlow(j.freierCashflow, j.cashflow, j.capex) ?: return@mapNotNull null
            val d = j.dividenden ?: 0.0
            val r = j.rueckkauf ?: 0.0
            if (d + r <= 0.0) return@mapNotNull null
            DeckungJahr(j.ende, d, r, fcf, if (fcf > 0.0) (d + r) / fcf else null, levelOf(d + r, fcf))
        }
        if (jahre.isEmpty()) return null
        val aus = jahre.sumOf { it.ausschuettung }
        val fcf = jahre.sumOf { it.fcf }
        return Deckung(jahre, if (fcf > 0.0) aus / fcf else null, levelOf(aus, fcf), jahre.any { it.rueckkauf > 0.0 })
    }
}
