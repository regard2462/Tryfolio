package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.pow

// Factor grades A+ to F in industry comparison (valuation, growth, profitability, momentum, estimate changes) and
// dividend grades (safety, growth, yield, consistency). Pure calculation without network.
//
// Method per grade:
//  1. Group: the stock's industry if at least MIN_GRUPPE securities of the group supply the metrics, otherwise the sector,
//     otherwise the whole market (the list passed in). A grade has exactly one group.
//  2. Per metric the percentile within the group, p = (rank - 0.5) / n with mid-rank for equal values. Metrics where
//     smaller is better count with reversed rank; ratios with loss problems (P/E, P/S, EV/EBITDA, PEG,
//     P/B) enter as reciprocal (earnings yield instead of P/E), so a loss is automatically bad.
//  3. Group grade: mean of the available percentiles, at least half of the group's metrics, otherwise no grade.
//     Never filled with zero or the mean.
//  4. The mean clumps around 50. Therefore it is ranked again as a percentile among all securities of the group that have a mean, and only this
//     final percentile decides the level.
// The formulas (payout, free cash flow payout, cash flow coverage, shareholder yield, estimated growth) and the rank normalization are
// in the sections below; the license notes on the models for the calculation methods are in NOTICE.
object Faktornoten {

    // levels by final percentile. A value exactly on the threshold belongs to the higher level.
    enum class Note(val text: String, val ab: Double) {
        A_PLUS("A+", 92.0), A("A", 84.0), A_MINUS("A-", 76.0),
        B_PLUS("B+", 68.0), B("B", 58.0), B_MINUS("B-", 48.0),
        C_PLUS("C+", 40.0), C("C", 32.0), C_MINUS("C-", 24.0),
        D_PLUS("D+", 17.0), D("D", 10.0), D_MINUS("D-", 5.0),
        F("F", Double.NEGATIVE_INFINITY),
    }

    fun note(p: Double): Note = Note.entries.first { p >= it.ab }

    // minimum number of values in a group for it to count as a comparison.
    const val MIN_GRUPPE = 10

    // the yield counts only up to this percentile, so that extreme yields do not get an A+.
    const val DECKEL_RENDITE = 90.0

    // if a dividend trap is suspected, the yield grade is at most at this percentile (C-).
    const val FALLE_PERZENTIL = 30.0

    // a yield above twice the group median counts as conspicuous.
    const val FALLE_FAKTOR = 2.0

    // a dividend counts as cut if it is more than this fraction below the previous year (currency, rounding).
    const val KUERZUNG_TOLERANZ = 0.02

    // substitute value for „schlechter als jeder echte Wert“ (worse than any real value) for metrics where smaller is better (payout with a loss).
    const val SCHLECHTESTER_PAYOUT = 1000.0

    // substitute value for an earnings yield with a loss (below every real value).
    const val VERLUST_RENDITE = -100.0

    enum class Ebene { BRANCHE, SEKTOR, MARKT }

    enum class Einheit { PROZENT, FAKTOR, PUNKTE, JAHRE, ANZAHL }

    // hoeherBesser: if false, the smaller value counts as better. kehrwert: the stored value is the reciprocal of the
    // displayed ratio (earnings yield per price instead of P/E), the display converts back.
    enum class Kz(val hoeherBesser: Boolean, val einheit: Einheit, val kehrwert: Boolean = false) {
        GEWINNRENDITE(true, Einheit.PROZENT), GEWINNRENDITE_ERW(true, Einheit.PROZENT), FCF_RENDITE(true, Einheit.PROZENT),
        EBITDA_RENDITE(true, Einheit.FAKTOR, true), UMSATZ_RENDITE(true, Einheit.FAKTOR, true),
        PEG_RENDITE(true, Einheit.FAKTOR, true), BUCHWERT_RENDITE(true, Einheit.FAKTOR, true),
        UMSATZ_CAGR(true, Einheit.PROZENT), EPS_CAGR(true, Einheit.PROZENT), GEWINN_ERWARTET(true, Einheit.PROZENT),
        GEWINN_FOLGEJAHR(true, Einheit.PROZENT), UMSATZ_QUARTAL(true, Einheit.PROZENT),
        ROE(true, Einheit.PROZENT), ROA(true, Einheit.PROZENT), ROIC(true, Einheit.PROZENT), BRUTTOMARGE(true, Einheit.PROZENT),
        EBIT_MARGE(true, Einheit.PROZENT), NETTOMARGE(true, Einheit.PROZENT), FSCORE(true, Einheit.PUNKTE),
        // [0.90] Gross Profitability: gross profit per total assets in percent (Novy-Marx 2013)
        GROSS_PROFIT(true, Einheit.PROZENT),
        RENDITE_12M(true, Einheit.PROZENT), LINIE200(true, Einheit.PROZENT), LINIE50(true, Einheit.PROZENT), HOCH52(true, Einheit.PROZENT),
        REV_90(true, Einheit.PROZENT), REV_30(true, Einheit.PROZENT), REV_BREITE(true, Einheit.PROZENT),
        FCF_PAYOUT(false, Einheit.PROZENT), GEWINN_PAYOUT(false, Einheit.PROZENT), DECKUNG(true, Einheit.FAKTOR),
        VERSCHULDUNG(false, Einheit.FAKTOR), ZINSDECKUNG(true, Einheit.FAKTOR),
        DPS_CAGR3(true, Einheit.PROZENT), DPS_CAGR5(true, Einheit.PROZENT),
        AKTIONAERSRENDITE(true, Einheit.PROZENT),
        JAHRE_OHNE_KUERZUNG(true, Einheit.JAHRE), KUERZUNGEN(false, Einheit.ANZAHL);

        // value as the display states it (for reciprocals the ratio), null for null.
        fun displayOf(v: Double): Double? = if (kehrwert) (if (v > 0) 1.0 / v else null) else v
    }

    // one grade: its metrics for financials and otherwise, the cap for the percentile.
    enum class Baustein(val dividende: Boolean, val normal: List<Kz>, val finanz: List<Kz> = normal, val deckel: Double = 100.0) {
        BEWERTUNG(
            false,
            listOf(Kz.GEWINNRENDITE, Kz.GEWINNRENDITE_ERW, Kz.FCF_RENDITE, Kz.EBITDA_RENDITE, Kz.UMSATZ_RENDITE, Kz.PEG_RENDITE),
            listOf(Kz.GEWINNRENDITE, Kz.GEWINNRENDITE_ERW, Kz.BUCHWERT_RENDITE, Kz.PEG_RENDITE),
        ),
        WACHSTUM(false, listOf(Kz.UMSATZ_CAGR, Kz.EPS_CAGR, Kz.GEWINN_ERWARTET, Kz.GEWINN_FOLGEJAHR, Kz.UMSATZ_QUARTAL)),
        RENTABILITAET(
            false,
            listOf(Kz.ROE, Kz.ROIC, Kz.BRUTTOMARGE, Kz.EBIT_MARGE, Kz.NETTOMARGE, Kz.FSCORE, Kz.GROSS_PROFIT),
            listOf(Kz.ROE, Kz.ROA, Kz.NETTOMARGE),
        ),
        MOMENTUM(false, listOf(Kz.RENDITE_12M, Kz.LINIE200, Kz.LINIE50, Kz.HOCH52)),
        REVISIONEN(false, listOf(Kz.REV_90, Kz.REV_30, Kz.REV_BREITE)),
        DIV_SICHERHEIT(true, listOf(Kz.FCF_PAYOUT, Kz.GEWINN_PAYOUT, Kz.DECKUNG, Kz.VERSCHULDUNG, Kz.ZINSDECKUNG)),
        DIV_WACHSTUM(true, listOf(Kz.DPS_CAGR3, Kz.DPS_CAGR5)),
        DIV_RENDITE(true, listOf(Kz.AKTIONAERSRENDITE), deckel = DECKEL_RENDITE),
        DIV_BESTAENDIGKEIT(true, listOf(Kz.JAHRE_OHNE_KUERZUNG, Kz.KUERZUNGEN));

        fun metricsFor(istFinanz: Boolean): List<Kz> = if (istFinanz) finanz else normal

        // minimum number of available metrics: half, rounded up.
        // [0.90] Gross Profitability was added in 0.90 as the seventh profitability metric and raised the minimum from 3 to 4: it does not count, so no grade is lost
        fun minimumMetricCount(istFinanz: Boolean): Int = (metricsFor(istFinanz).count { it != Kz.GROSS_PROFIT } + 1) / 2
    }

    val FAKTOREN = listOf(Baustein.BEWERTUNG, Baustein.WACHSTUM, Baustein.RENTABILITAET, Baustein.MOMENTUM, Baustein.REVISIONEN)
    val DIVIDENDEN = listOf(Baustein.DIV_SICHERHEIT, Baustein.DIV_WACHSTUM, Baustein.DIV_RENDITE, Baustein.DIV_BESTAENDIGKEIT)

    // sectors from the catalog industries, for the second level. Keys for the display (FaktornotenTexte).
    private val SEKTOR_VON_BRANCHE = mapOf(
        "SOFTWARE" to "TECHNOLOGIE", "COMPUTER" to "TECHNOLOGIE", "HALBLEITER" to "TECHNOLOGIE", "ELEKTRO" to "TECHNOLOGIE",
        "BANKEN" to "FINANZEN", "VERSICHERUNG" to "FINANZEN", "HOLDINGS" to "FINANZEN",
        "GESUNDHEIT" to "GESUNDHEIT", "PHARMA" to "GESUNDHEIT", "BIOTECH" to "GESUNDHEIT",
        "MASCHINEN" to "INDUSTRIE", "BAU" to "INDUSTRIE", "VERKEHR" to "INDUSTRIE", "LUFTFAHRT" to "INDUSTRIE", "DIENSTLEISTUNGEN" to "INDUSTRIE",
        "EINZELHANDEL" to "KONSUM_ZYKLISCH", "FAHRZEUGE" to "KONSUM_ZYKLISCH", "GASTGEWERBE" to "KONSUM_ZYKLISCH", "TEXTIL" to "KONSUM_ZYKLISCH",
        "NAHRUNG" to "KONSUM_BASIS", "ALKOHOL_TABAK" to "KONSUM_BASIS", "HANDEL" to "KONSUM_BASIS", "KONSUM" to "KONSUM_BASIS",
        "OEL_GAS" to "ENERGIE",
        "CHEMIE" to "GRUNDSTOFFE", "BERGBAU" to "GRUNDSTOFFE", "FORST" to "GRUNDSTOFFE",
        "VERSORGER" to "VERSORGER", "UMWELT" to "VERSORGER",
        "IMMOBILIEN" to "IMMOBILIEN",
        "TELEKOM" to "KOMMUNIKATION", "MEDIEN" to "KOMMUNIKATION",
    )

    // sector names of the source (Yahoo) onto the same keys, for securities outside the catalog.
    private val SEKTOR_VON_QUELLE = mapOf(
        "technology" to "TECHNOLOGIE", "financial services" to "FINANZEN", "healthcare" to "GESUNDHEIT", "industrials" to "INDUSTRIE",
        "consumer cyclical" to "KONSUM_ZYKLISCH", "consumer defensive" to "KONSUM_BASIS", "energy" to "ENERGIE",
        "basic materials" to "GRUNDSTOFFE", "utilities" to "VERSORGER", "real estate" to "IMMOBILIEN", "communication services" to "KOMMUNIKATION",
    )

    // sector of a stock: first from the catalog industry, otherwise from the source's sector; empty if both are missing.
    fun sectorFor(branche: String, quellSektor: String): String =
        SEKTOR_VON_BRANCHE[branche] ?: SEKTOR_VON_QUELLE[quellSektor.trim().lowercase()].orEmpty()

    // a stock with its values (already in the metric's direction, reciprocals computed). Missing values are missing from the map.
    // finanz: banks and insurers (different metrics). zahlt: pays a dividend.
    class Zeile(
        val symbol: String, val branche: String, val sektor: String, val finanz: Boolean, val zahlt: Boolean, val werte: Map<Kz, Double>,
    )

    class KzWert(val kz: Kz, val wert: Double, val perzentil: Double, val n: Int)

    class Gruppe(val ebene: Ebene, val schluessel: String, val groesse: Int)

    enum class Grund { ZU_WENIG_KENNZAHLEN, ZU_WENIG_VERGLEICH }

    enum class Hinweis { DECKEL, FALLE }

    // note and perzentil are missing if grund is set. verfuegbar: the stock's metrics, moeglich: the grade's metrics.
    class Ergebnis(
        val baustein: Baustein, val note: Note?, val perzentil: Double?, val gruppe: Gruppe?, val kennzahlen: List<KzWert>,
        val verfuegbar: Int, val moeglich: Int, val grund: Grund?, val hinweis: Hinweis? = null,
    )

    // percentile of wert among the sorted values of the group (the value is one of them). Mid-rank for equal values;
    // with hoeherBesser=false the smaller value counts as better. Without spread (all equal) the result is 50.
    fun percentileOf(wert: Double, sortiert: DoubleArray, hoeherBesser: Boolean = true): Double {
        val n = sortiert.size
        if (n == 0) return 50.0
        val unter = lowerBoundIndex(sortiert, wert)
        val bis = upperBoundIndex(sortiert, wert)
        val gleich = bis - unter
        val schlechter = if (hoeherBesser) unter else n - bis
        return (schlechter + gleich / 2.0) / n * 100.0
    }

    private fun lowerBoundIndex(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] < x) lo = m + 1 else hi = m }
        return lo
    }

    private fun upperBoundIndex(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] <= x) lo = m + 1 else hi = m }
        return lo
    }

    // members of a level for the stock ziel; ziel is always included.
    internal fun peerMembers(ebene: Ebene, ziel: Zeile, alle: List<Zeile>): List<Zeile> {
        val l = when (ebene) {
            Ebene.BRANCHE -> if (ziel.branche.isBlank()) emptyList() else alle.filter { it.branche == ziel.branche }
            Ebene.SEKTOR -> if (ziel.sektor.isBlank()) emptyList() else alle.filter { it.sektor == ziel.sektor }
            Ebene.MARKT -> alle
        }
        return if (l.any { it.symbol == ziel.symbol }) l.map { if (it.symbol == ziel.symbol) ziel else it } else l + ziel
    }

    private fun keyOf(ebene: Ebene, ziel: Zeile): String = when (ebene) {
        Ebene.BRANCHE -> ziel.branche
        Ebene.SEKTOR -> ziel.sektor
        Ebene.MARKT -> ""
    }

    // one grade for the stock ziel against the list alle.
    fun assess(ziel: Zeile, alle: List<Zeile>, b: Baustein): Ergebnis {
        val liste = b.metricsFor(ziel.finanz)
        val moeglich = liste.size
        val mind = b.minimumMetricCount(ziel.finanz)
        val vorhanden = liste.filter { ziel.werte.containsKey(it) }
        if (vorhanden.size < mind) return Ergebnis(b, null, null, null, emptyList(), vorhanden.size, moeglich, Grund.ZU_WENIG_KENNZAHLEN)
        for (ebene in Ebene.entries) {
            val gruppe = peerMembers(ebene, ziel, alle)
            if (gruppe.size < MIN_GRUPPE) continue
            // sorted values per metric; only metrics with enough values in this group count
            val sortiert = HashMap<Kz, DoubleArray>()
            for (kz in vorhanden) {
                val w = gruppe.mapNotNull { it.werte[kz] }.toDoubleArray()
                if (w.size >= MIN_GRUPPE) { w.sort(); sortiert[kz] = w }
            }
            val nutzbar = vorhanden.filter { it in sortiert }
            if (nutzbar.size < mind) continue
            fun meanOf(z: Zeile): Double? {
                val ps = nutzbar.mapNotNull { kz -> z.werte[kz]?.let { percentileOf(it, sortiert.getValue(kz), kz.hoeherBesser) } }
                return if (ps.size >= mind) ps.average() else null
            }
            val kz = nutzbar.map { k ->
                val v = ziel.werte.getValue(k)
                KzWert(k, v, percentileOf(v, sortiert.getValue(k), k.hoeherBesser), sortiert.getValue(k).size)
            }
            val eigenes = ps(kz)
            val endperzentil: Double
            val n: Int
            if (nutzbar.size == 1) {
                // a single mean is already the percentile, a second step changes nothing
                endperzentil = kz.first().perzentil
                n = kz.first().n
            } else {
                val mittel = gruppe.mapNotNull { meanOf(it) }
                if (mittel.size < MIN_GRUPPE) continue
                val eig = eigenes ?: continue
                endperzentil = percentileOf(eig, mittel.sorted().toDoubleArray())
                n = mittel.size
            }
            val gedeckelt = endperzentil > b.deckel
            val p = minOf(endperzentil, b.deckel)
            return Ergebnis(
                b, note(p), p, Gruppe(ebene, keyOf(ebene, ziel), n), kz, vorhanden.size, moeglich, null,
                if (gedeckelt) Hinweis.DECKEL else null,
            )
        }
        return Ergebnis(b, null, null, null, emptyList(), vorhanden.size, moeglich, Grund.ZU_WENIG_VERGLEICH)
    }

    // mean of the percentiles of a list of metrics; null without entries.
    private fun ps(kz: List<KzWert>): Double? = kz.takeIf { it.isNotEmpty() }?.map { it.perzentil }?.average()

    // result of the dividend grades: the four partial grades and the note on a possible dividend trap.
    class Dividende(val teile: List<Ergebnis>, val falle: Boolean)

    // dividend grades; null if the stock pays no dividend. Only securities that pay a dividend serve as comparison.
    fun dividendOf(ziel: Zeile, alle: List<Zeile>): Dividende? {
        if (!ziel.zahlt) return null
        val zahler = alle.filter { it.zahlt || it.symbol == ziel.symbol }
        val teile = DIVIDENDEN.map { assess(ziel, zahler, it) }.toMutableList()
        val i = teile.indexOfFirst { it.baustein == Baustein.DIV_RENDITE }
        val r = teile[i]
        val rendite = ziel.werte[Kz.AKTIONAERSRENDITE]
        val gruppe = r.gruppe
        var falle = false
        if (rendite != null && gruppe != null && r.perzentil != null) {
            val m = peerMembers(gruppe.ebene, ziel, zahler).mapNotNull { it.werte[Kz.AKTIONAERSRENDITE] }.sorted()
            val median = if (m.isEmpty()) null else if (m.size % 2 == 1) m[m.size / 2] else (m[m.size / 2 - 1] + m[m.size / 2]) / 2.0
            val zuHoch = median != null && median > 0 && rendite > FALLE_FAKTOR * median
            val payout = (ziel.werte[Kz.GEWINN_PAYOUT] ?: 0.0) > 100.0 || (ziel.werte[Kz.FCF_PAYOUT] ?: 0.0) > 100.0
            falle = zuHoch && payout
            if (falle && r.perzentil > FALLE_PERZENTIL) {
                teile[i] = Ergebnis(r.baustein, note(FALLE_PERZENTIL), FALLE_PERZENTIL, r.gruppe, r.kennzahlen, r.verfuegbar, r.moeglich, null, Hinweis.FALLE)
            }
        }
        return Dividende(teile, falle)
    }

    // minimum number of factors with a grade for there to be an overall grade.
    const val MIN_GESAMT = 3

    // overall grade of the five factors: mean of the percentiles (equally weighted) on the same scale as the individual grades.
    class Gesamtnote(val note: Note, val perzentil: Double, val anzahl: Int)

    // the dividend parts do not count. Fewer than MIN_GESAMT factors with a value: no overall grade.
    fun overallGrade(faktoren: List<Ergebnis>): Gesamtnote? {
        val ps = faktoren.mapNotNull { it.perzentil }
        if (ps.size < MIN_GESAMT) return null
        val mittel = ps.average()
        return Gesamtnote(note(mittel), mittel, ps.size)
    }

    class Gesamt(val faktoren: List<Ergebnis>, val dividende: Dividende?) {
        val gesamtnote: Gesamtnote? get() = overallGrade(faktoren)
    }

    fun allOf(ziel: Zeile, liste: List<Zeile>): Gesamt = Gesamt(FAKTOREN.map { assess(ziel, liste, it) }, dividendOf(ziel, liste))

    // ------------------------------------------------------------------ Rows from the app's data

    private fun positionOrValue(v: Double?): Double? = v?.takeIf { it.isFinite() && it > 0 }

    // row from the stock finder's data. extra: values already computed from statements, estimates and the dividend history
    // (Daten.faktorWerte, extended by the dividend statistics).
    fun zeile(d: Aktienfinder.Daten, extra: Map<Kz, Double> = d.faktorWerte): Zeile {
        val w = HashMap<Kz, Double>()
        fun put(kz: Kz, v: Double?) { if (v != null && v.isFinite()) w[kz] = v }
        fun fieldOf(f: FinderVorlagen.Feld) = d.werte[f]?.takeIf { it.isFinite() }
        val finanz = !Aktienfinder.usesRevenueMultiples(d)

        // valuation. Loss: earnings yield below every real value instead of missing
        put(Kz.GEWINNRENDITE, positionOrValue(d.kgv)?.let { 100.0 / it } ?: d.gewinn?.takeIf { it <= 0.0 }?.let { VERLUST_RENDITE })
        put(Kz.GEWINNRENDITE_ERW, positionOrValue(d.kgvErwartet)?.let { 100.0 / it } ?: d.gewinnErwartet?.takeIf { it <= 0.0 }?.let { VERLUST_RENDITE })
        put(Kz.FCF_RENDITE, FinderVorlagen.valueFor(d, FinderVorlagen.Feld.FCF_RENDITE) ?: positionOrValue(fieldOf(FinderVorlagen.Feld.KFCF))?.let { 100.0 / it })
        put(Kz.EBITDA_RENDITE, positionOrValue(d.evEbitda)?.let { 1.0 / it })
        put(Kz.UMSATZ_RENDITE, positionOrValue(d.kuv ?: fieldOf(FinderVorlagen.Feld.KUV))?.let { 1.0 / it })
        put(Kz.PEG_RENDITE, positionOrValue(d.peg)?.let { 1.0 / it })
        // negative equity is worse than any real value
        put(Kz.BUCHWERT_RENDITE, if (d.kbv != null && d.kbv > 0) 1.0 / d.kbv else if (d.buchwert != null && d.buchwert <= 0.0) 0.0 else null)

        // Growth
        put(Kz.GEWINN_ERWARTET, Aktienfinder.growthOf(d.gewinn, d.gewinnErwartet))
        put(Kz.GEWINN_FOLGEJAHR, fieldOf(FinderVorlagen.Feld.GEWINN_FOLGEJAHR))
        put(Kz.UMSATZ_QUARTAL, fieldOf(FinderVorlagen.Feld.UMSATZ_QUARTAL))

        // profitability. ROE with negative equity is missing
        put(Kz.ROE, d.eigenkapitalRendite?.takeIf { d.buchwert == null || d.buchwert > 0.0 })
        put(Kz.ROA, fieldOf(FinderVorlagen.Feld.ROA))
        put(Kz.BRUTTOMARGE, fieldOf(FinderVorlagen.Feld.BRUTTOMARGE))
        put(Kz.NETTOMARGE, d.marge)
        put(Kz.FSCORE, d.fScore?.takeIf { it in 0.0..9.0 })

        // momentum: return over twelve months, distance to the lines, position relative to the 52-week high. The last month does not count separately.
        put(Kz.RENDITE_12M, d.jahr)
        put(Kz.LINIE200, d.linie200)
        put(Kz.LINIE50, fieldOf(FinderVorlagen.Feld.LINIE50))
        put(Kz.HOCH52, fieldOf(FinderVorlagen.Feld.HOCH52))

        // dividend
        val rendite = d.dividende?.takeIf { it.isFinite() && it > 0 }
        val zahlt = rendite != null
        if (zahlt) {
            put(Kz.AKTIONAERSRENDITE, rendite!! + (fieldOf(FinderVorlagen.Feld.RUECKKAUF_RENDITE)?.coerceAtLeast(0.0) ?: 0.0))
            val fcf = FinderVorlagen.valueFor(d, FinderVorlagen.Feld.FCF_RENDITE)
            put(Kz.FCF_PAYOUT, if (fcf == null) null else if (fcf <= 0.0) SCHLECHTESTER_PAYOUT else minOf(rendite / fcf * 100.0, SCHLECHTESTER_PAYOUT))
            val auszahlung = fieldOf(FinderVorlagen.Feld.AUSSCHUETTUNG)?.takeIf { it > 0.0 }
            put(Kz.GEWINN_PAYOUT, if (d.gewinn != null && d.gewinn <= 0.0) SCHLECHTESTER_PAYOUT else auszahlung?.let { minOf(it, SCHLECHTESTER_PAYOUT) })
            put(Kz.VERSCHULDUNG, d.verschuldung?.takeIf { it >= 0.0 && it.isFinite() })
        }
        // values computed from statements, estimates and dividend history; they take precedence over the approximations above
        for ((k, v) in extra) if (v.isFinite()) w[k] = v
        if (!zahlt) listOf(Kz.FCF_PAYOUT, Kz.GEWINN_PAYOUT, Kz.DECKUNG, Kz.VERSCHULDUNG, Kz.ZINSDECKUNG, Kz.DPS_CAGR3, Kz.DPS_CAGR5, Kz.AKTIONAERSRENDITE, Kz.JAHRE_OHNE_KUERZUNG, Kz.KUERZUNGEN).forEach { w.remove(it) }
        return Zeile(d.symbol, d.branche, sectorFor(d.branche, d.sektor), finanz, zahlt, w)
    }

    // ------------------------------------------------------------------ Values from annual financial statements

    private fun annualGrowth(a: Double?, b: Double?, jahre: Int): Double? {
        if (a == null || b == null || jahre <= 0 || !(a > 0.0) || !(b > 0.0)) return null
        return ((b / a).pow(1.0 / jahre) - 1.0) * 100.0
    }

    // metrics from the last fiscal years (oldest first, up to four): growth per year over the span (up to three
    // years), margin and return of the last year, payouts, coverage and interest coverage. All ratios are currency-free.
    fun metricsFromYears(jahre: List<Qualitaet.Jahr>): Map<Kz, Double> {
        val j = jahre.lastOrNull() ?: return emptyMap()
        val aus = HashMap<Kz, Double>()
        fun put(kz: Kz, v: Double?) { if (v != null && v.isFinite()) aus[kz] = v }
        val spanne = (jahre.size - 1).coerceAtMost(3)
        if (spanne >= 2) {
            val start = jahre[jahre.size - 1 - spanne]
            put(Kz.UMSATZ_CAGR, annualGrowth(start.umsatz, j.umsatz, spanne))
            put(Kz.EPS_CAGR, annualGrowth(start.gewinnJeAktie, j.gewinnJeAktie, spanne))
        }
        put(Kz.GROSS_PROFIT, Scores090.grossProfitability(j)?.times(100.0))
        val umsatz = j.umsatz?.takeIf { it > 0 }
        val ebit = j.ebit
        if (umsatz != null && ebit != null) put(Kz.EBIT_MARGE, ebit / umsatz * 100.0)
        val kapital = Kapitalkennzahlen.investedCapital(j)?.takeIf { it > 0 }
        val steuer = j.steuersatz?.takeIf { it in 0.0..0.6 }
        if (ebit != null && kapital != null && steuer != null) put(Kz.ROIC, ebit * (1.0 - steuer) / kapital * 100.0)
        val div = j.dividenden?.takeIf { it > 0 }
        if (div != null) {
            val gewinn = j.nettogewinn
            if (gewinn != null) put(Kz.GEWINN_PAYOUT, if (gewinn <= 0.0) SCHLECHTESTER_PAYOUT else minOf(div / gewinn * 100.0, SCHLECHTESTER_PAYOUT))
            val fcf = j.freierCashflowLaufend ?: j.freierCashflow
            if (fcf != null) put(Kz.FCF_PAYOUT, if (fcf <= 0.0) SCHLECHTESTER_PAYOUT else minOf(div / fcf * 100.0, SCHLECHTESTER_PAYOUT))
            val cf = j.cashflowLaufend ?: j.cashflow
            val capex = j.capex?.let { abs(it) }
            if (cf != null && capex != null && capex + div > 0) put(Kz.DECKUNG, cf / (capex + div))
            val zins = j.zinsaufwand?.let { abs(it) }?.takeIf { it > 0 }
            if (ebit != null && zins != null) put(Kz.ZINSDECKUNG, ebit / zins)
        }
        return aus
    }

    // ------------------------------------------------------------------ Estimate changes

    // change of the earnings estimate (EPS) over 90 and 30 days and breadth of the revisions of the last 30 days, averaged over
    // the current and next fiscal year. The denominator is the absolute value of the old estimate (a shrinking loss estimate
    // counts as an increase); with an old estimate near zero the value is missing. Breadth: (upward minus downward revisions) per analyst.
    fun revisionMetrics(eingaben: List<Revisionen.Eingabe>): Map<Kz, Double> {
        fun changeOf(heute: Double?, vorher: Double?): Double? {
            if (heute == null || vorher == null || !heute.isFinite() || !vorher.isFinite() || abs(vorher) < 0.01) return null
            return ((heute - vorher) / abs(vorher) * 100.0).coerceIn(-200.0, 200.0)
        }
        val perioden = eingaben.filter { it.periode == "0y" || it.periode == "+1y" }
        val r90 = perioden.mapNotNull { changeOf(it.heute, it.vor90) }
        val r30 = perioden.mapNotNull { changeOf(it.heute, it.vor30) }
        val breite = perioden.mapNotNull { e ->
            val an = e.analysten?.takeIf { it > 0 }
            val h = e.hoch30
            val r = e.runter30
            if (an == null || h == null || r == null) null else (h - r).toDouble() / an * 100.0
        }
        val aus = HashMap<Kz, Double>()
        if (r90.isNotEmpty()) aus[Kz.REV_90] = r90.average()
        if (r30.isNotEmpty()) aus[Kz.REV_30] = r30.average()
        if (breite.isNotEmpty()) aus[Kz.REV_BREITE] = breite.average()
        return aus
    }

    // ------------------------------------------------------------------ Dividend history

    // statistics from the payments: growth per year over 3 and 5 years, consecutive years without a cut, number of cuts in the
    // last ten years. jahresSummen: dividend per share per payment block, oldest first.
    class Statistik(
        val cagr3: Double?, val cagr5: Double?, val jahreOhneKuerzung: Int, val kuerzungen: Int, val jahresSummen: List<Double>, val ausgesetzt: Boolean,
    ) {
        fun valuesOf(): Map<Kz, Double> = buildMap {
            cagr3?.let { put(Kz.DPS_CAGR3, it) }
            cagr5?.let { put(Kz.DPS_CAGR5, it) }
            put(Kz.JAHRE_OHNE_KUERZUNG, jahreOhneKuerzung.toDouble())
            put(Kz.KUERZUNGEN, kuerzungen.toDouble())
        }
    }

    private const val TAG_MS = 86_400_000L

    // zahlungen: (ex-date in milliseconds, amount per share in one currency). A year is a block of as many consecutive
    // payments as the stock makes per year (from the median interval between payments). A calendar year with five instead of four
    // payments because of shifted dates would otherwise yield a false cut. Suspension of payment (gap of more than 1.6 times
    // the usual interval) and absence up to today count as a cut. At least two blocks, otherwise null.
    // Special dividends cannot be removed; they distort the year in which they fall.
    fun paymentStatistics(zahlungen: List<Pair<Long, Double>>, jetzt: Long): Statistik? {
        val z = zahlungen.filter { it.second > 0.0 && it.second.isFinite() }.sortedBy { it.first }
        if (z.size < 2) return null
        val abstaende = z.zipWithNext { a, b -> (b.first - a.first).toDouble() / TAG_MS }.takeLast(12).sorted()
        val mittel = abstaende[abstaende.size / 2].coerceAtLeast(1.0)
        val n = Math.round(365.0 / mittel).toInt().coerceIn(1, 12)
        val bloecke = ArrayList<Double>()
        var ende = z.size
        while (ende - n >= 0) { bloecke.add(z.subList(ende - n, ende).sumOf { it.second }); ende -= n }
        if (bloecke.size < 2) return null
        // bloecke[0] is the latest block
        val seit = (jetzt - z.last().first).toDouble() / TAG_MS
        val ausgesetzt = seit > maxOf(120.0, 1.6 * 365.0 / n)
        val gekuerzt = BooleanArray(bloecke.size - 1) { bloecke[it] < bloecke[it + 1] * (1.0 - KUERZUNG_TOLERANZ) }
        for (i in 0 until z.size - 1) {
            val luecke = (z[i + 1].first - z[i].first).toDouble() / TAG_MS
            if (luecke > 1.6 * mittel + 20.0) {
                val k = ((z.size - 1 - (i + 1)) / n).coerceAtMost(gekuerzt.size - 1)
                gekuerzt[k] = true
            }
        }
        if (ausgesetzt) gekuerzt[0] = true
        // contiguous runs of cuts count as one cut (a cut in the middle of a block falls into two comparisons)
        val zehn = gekuerzt.take(10)
        var kuerzungen = 0
        for (i in zehn.indices) if (zehn[i] && (i == 0 || !zehn[i - 1])) kuerzungen++
        val erste = gekuerzt.indexOfFirst { it }
        val ohne = if (erste < 0) gekuerzt.size else {
            // the end of the latest run is its oldest comparison: that is where the cut was
            var e = erste
            while (e + 1 < gekuerzt.size && gekuerzt[e + 1]) e++
            e
        }
        fun cagr(jahre: Int): Double? = if (bloecke.size > jahre) annualGrowth(bloecke[jahre], bloecke[0], jahre) else null
        return Statistik(cagr(3), cagr(5), ohne, kuerzungen, bloecke.reversed(), ausgesetzt)
    }
}
