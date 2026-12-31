package app.tryfolio.engine

import app.tryfolio.engine.HistorieJst.Art
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

// Withdrawal plan [0.78]: saving up to the target wealth and withdrawal across real return sequences. Everything real, i.e. in today's
// purchasing power. A series carries per period the real return of stocks and the safe asset (government bonds) and the
// inflation; today a period is one year (HistorieJst), with perJahr = 12 monthly series run through the same computation
// (then a path begins in every month). Withdrawals are at the start of the year, then the rest grows with the mix of
// both assets (rebalanced annually to the stock share) minus costs.
object Entnahmeplan {

    const val WELT = HistorieRechner.WELT
    const val MAX_JAHRE = 60

    // Block sampling: this many paths from blocks of BLOCK_JAHRE years, fixed random seed
    const val ZIEHUNGEN = 2_000
    const val MAX_ZIEHUNGEN = 5_000
    const val BLOCK_JAHRE = 5
    const val SAAT = 1871

    // Guardrails per Guyton and Klinger (2006): the withdrawal falls by SCHRITT when the withdrawal rate is more than BAND above
    // the initial one (not in the last OHNE_KUERZUNG years), and rises by SCHRITT when it is more than BAND below it.
    const val BAND = 0.20
    const val SCHRITT = 0.10
    const val OHNE_KUERZUNG = 15

    // Target wealth: the fixed withdrawal holds in this share of the paths
    const val ZIEL_ANTEIL = 0.95
    val ZIELQUOTEN = listOf(0.70, 0.80, 0.90, 0.95, 0.99)
    val BOOTSTRAP_BLOECKE = listOf(1, 5, 10)
    const val BASISERTRAG_FAKTOR = 0.70
    const val FLEXIBEL_UNTEN = 0.75
    const val FLEXIBEL_OBEN = 1.0

    // Start value of the stock share: the portfolio only follows if at least one fifth is in securities, otherwise 60 percent.
    // A portfolio that consists almost only of cash otherwise shows a bond plan as the preset.
    const val MIN_DEPOTANTEIL = 0.2
    const val START_AKTIENANTEIL = 60f

    // Window for saving up in years: the longest for which the series has enough starting points
    val HORIZONTE = listOf(60, 50, 40, 30)

    // zeit: running number of the period (year * perJahr + place in year), ascending; gaps are allowed.
    class Reihe(
        val kennung: String, val zeit: IntArray, val aktien: DoubleArray, val sicher: DoubleArray, val inflation: DoubleArray,
        val perJahr: Int = 1, val laender: Int = 1,
    ) {
        init { require(zeit.size == aktien.size && zeit.size == sicher.size && zeit.size == inflation.size && perJahr >= 1 && 12 % perJahr == 0) }
        fun yearFor(i: Int): Int = zeit[i] / perJahr
        val erstes: Int get() = yearFor(0)
        val letztes: Int get() = yearFor(zeit.size - 1)
    }

    // Series of a country (A3 of the source) or of the world from the annual returns: only years in which stocks, bonds and
    // inflation have a value. null below HistorieRechner.MIN_JAHRE such years.
    fun seriesOf(d: HistorieJst.Datei, kennung: String): Reihe? {
        fun basisOf(art: Art) = if (kennung == WELT) HistorieRechner.worldBasis(d, art) else HistorieRechner.countryOf(d, kennung, art)
        val a = basisOf(Art.AKTIEN) ?: return null
        val s = basisOf(Art.ANLEIHEN) ?: return null
        val i = basisOf(Art.INFLATION) ?: return null
        val sicher = s.jahre.indices.associate { s.jahre[it] to s.renditen[it] }
        val infl = i.jahre.indices.associate { i.jahre[it] to i.renditen[it] }
        val jahre = ArrayList<Int>()
        val ra = ArrayList<Double>(); val rs = ArrayList<Double>(); val ri = ArrayList<Double>()
        for (k in a.jahre.indices) {
            val j = a.jahre[k]
            val x = sicher[j] ?: continue
            val y = infl[j] ?: continue
            jahre += j; ra += a.renditen[k]; rs += x; ri += y
        }
        if (jahre.size < HistorieRechner.MIN_JAHRE) return null
        return Reihe(kennung, jahre.toIntArray(), ra.toDoubleArray(), rs.toDoubleArray(), ri.toDoubleArray(), 1, minOf(a.laender, s.laender, i.laender))
    }

    // Identifiers with a series: USA first, then the world, then the other countries by identifier
    fun countryIds(d: HistorieJst.Datei): List<String> {
        val alle = (listOf("USA", WELT) + d.laender.keys.sorted()).distinct()
        return alle.filter { seriesOf(d, it) != null }
    }

    // Returns and inflation per year of a path
    class Folge(val aktien: DoubleArray, val sicher: DoubleArray, val inflation: DoubleArray) {
        val jahre: Int get() = aktien.size
        fun reversedSequence() = Folge(aktien.reversedArray(), sicher.reversedArray(), inflation.reversedArray())
    }

    // Places from which `jahre` years follow without a gap
    fun starts(r: Reihe, jahre: Int): IntArray {
        val n = jahre * r.perJahr
        if (jahre < 1 || n > r.zeit.size) return IntArray(0)
        val aus = ArrayList<Int>()
        for (i in 0..r.zeit.size - n) if (r.zeit[i + n - 1] - r.zeit[i] == n - 1) aus += i
        return aus.toIntArray()
    }

    // The years from place start, each year chained from perJahr periods
    fun sequenceOf(r: Reihe, start: Int, jahre: Int): Folge {
        fun yearFor(q: DoubleArray, k: Int): Double {
            var w = 1.0
            for (i in 0 until r.perJahr) w *= 1.0 + q[start + k * r.perJahr + i]
            return w - 1.0
        }
        return Folge(DoubleArray(jahre) { yearFor(r.aktien, it) }, DoubleArray(jahre) { yearFor(r.sicher, it) }, DoubleArray(jahre) { yearFor(r.inflation, it) })
    }

    // Growth of the mix in one year after costs
    private fun growthOf(aktie: Double, sicher: Double, anteil: Double, kosten: Double): Double =
        max(0.0, (anteil * (1.0 + aktie) + (1.0 - anteil) * (1.0 + sicher)) * (1.0 - kosten))

    // Real return of the mix per year over the whole series (geometric mean, fraction), after costs and discount
    fun meanReturn(r: Reihe, aktienanteil: Double, kosten: Double, renditeAbschlag: Double = 0.0): Double {
        if (r.zeit.isEmpty()) return 0.0
        var summe = 0.0
        val abschlagPeriode = renditeAbschlag / r.perJahr
        for (i in r.zeit.indices) {
            val w = weightedGrowth(r.aktien[i] - abschlagPeriode, r.sicher[i], aktienanteil)
            if (w <= 0.0) return -1.0
            summe += ln(w)
        }
        return kotlin.math.exp(summe / r.zeit.size * r.perJahr) * (1.0 - kosten) - 1.0
    }

    private fun weightedGrowth(aktie: Double, sicher: Double, anteil: Double) = anteil * (1.0 + aktie) + (1.0 - anteil) * (1.0 + sicher)

    enum class Regel { FEST, PROZENT, LEITPLANKEN, RESTLAUFZEIT }

    // Simulation methods: historical start years, block bootstrap or parametric normal distribution (without external data)
    enum class Verfahren { HISTORISCH, BOOTSTRAP, NORMALVERTEILUNG }

    // Parametric assumptions for the lognormal distribution (real annual returns as mean, dispersion of the return, correlation stocks/safe, inflation)
    data class NormalParameter(
        val aktienRendite: Double = 0.055,
        val aktienStreuung: Double = 0.17,
        val sicherRendite: Double = 0.01,
        val sicherStreuung: Double = 0.07,
        val korrelation: Double = 0.10,
        val inflation: Double = 0.02,
    )

    // Estimate parameters from a historical series (arithmetic mean, sample dispersion, correlation)
    fun normalParametersFromSeries(r: Reihe): NormalParameter {
        val n = r.zeit.size
        if (n < 2) return NormalParameter()
        val jahr = r.perJahr.toDouble()
        val mA = r.aktien.average() * jahr
        val mS = r.sicher.average() * jahr
        val mI = r.inflation.average() * jahr
        var varA = 0.0
        var varS = 0.0
        var cov = 0.0
        val maP = r.aktien.average()
        val msP = r.sicher.average()
        for (i in 0 until n) {
            val da = r.aktien[i] - maP
            val ds = r.sicher[i] - msP
            varA += da * da
            varS += ds * ds
            cov += da * ds
        }
        val sdA = sqrt(varA / (n - 1) * jahr)
        val sdS = sqrt(varS / (n - 1) * jahr)
        val korr = if (varA > 0.0 && varS > 0.0) (cov / sqrt(varA * varS)).coerceIn(-0.99, 0.99) else 0.0
        return NormalParameter(mA, sdA, mS, sdS, korr, mI)
    }

    // Additional income in retirement (statutory pension, company pension, rent), real after tax per year from `abAlter`
    data class Einkunft(
        val name: String = "",
        val betragJahr: Double,
        val abAlter: Int,
        val inflationsangepasst: Boolean = true,
    )

    // German tax on the gain in the sold part. satz: flat withholding tax with solidarity surcharge as a fraction; teilfreistellung:
    // tax-free share of gains from equity funds; pauschbetrag per year in today's purchasing power; gewinnanteil: share
    // of the wealth at the start that is capital gain; kirchensteuer: 0, 0.08 or 0.09; vorabpauschale with basiszins.
    data class Steuer(
        val satz: Double,
        val teilfreistellung: Double,
        val pauschbetrag: Double,
        val gewinnanteil: Double,
        val kirchensteuer: Double = 0.0,
        val vorabpauschale: Boolean = false,
        val basiszins: Double = 0.0,
    ) {
        // Effective rate incl. church tax per § 32d Abs. 1 EStG; with kirchensteuer == 0 `satz` unchanged
        val gesamtSatz: Double
            get() = if (kirchensteuer <= 0.0) satz else {
                val est = 0.25 / (1.0 + 0.25 * kirchensteuer)
                est * (1.0 + 0.055 + kirchensteuer)
            }
    }

    // entnahme: amount in the first year after tax. untergrenze and obergrenze limit the fluctuating rules as a fraction
    // of the entnahme (0 and infinity: without limit). zins: real return with which RESTLAUFZEIT distributes the wealth.
    data class Plan(
        val vermoegen: Double, val entnahme: Double, val jahre: Int, val aktienanteil: Double, val kosten: Double,
        val regel: Regel = Regel.FEST, val untergrenze: Double = 0.0, val obergrenze: Double = Double.POSITIVE_INFINITY,
        val steuer: Steuer? = null, val zins: Double = 0.0,
        val einkuenfte: List<Einkunft> = emptyList(),
        val renditeAbschlag: Double = 0.0,
        val ausgabenRueckgang: Double = 0.0,
        val startAlter: Int = 65,
    )

    // Share of the wealth that an annuity due over n years at rate r pays out in the first year
    fun annuityFactor(r: Double, n: Int): Double {
        if (n <= 1) return 1.0
        if (kotlin.math.abs(r) < 1e-9) return 1.0 / n
        return r / (1.0 - (1.0 + r).pow(-n)) / (1.0 + r)
    }

    class Verkauf(val brutto: Double, val steuer: Double, val netto: Double)

    // Sale for a net amount from a holding with average cost basis: of the proceeds the share
    // (1 - einstand / wert) is gain, of it the partial exemption stays tax-free, from the rest `frei` (saver's allowance) is deducted.
    // If the holding is not enough, everything is sold and net is smaller than requested. Losses have no effect.
    fun saleOf(netto: Double, wert: Double, einstand: Double, satz: Double, teilfreistellung: Double, frei: Double): Verkauf {
        if (netto <= 0.0 || wert <= 0.0) return Verkauf(0.0, 0.0, 0.0)
        val k = max(0.0, 1.0 - einstand / wert) * (1.0 - teilfreistellung)
        fun taxOf(brutto: Double) = satz * max(0.0, brutto * k - frei)
        var brutto = if (netto * k <= frei) netto else (netto - satz * frei) / (1.0 - satz * k)
        if (brutto >= wert) brutto = wert
        val s = taxOf(brutto)
        return Verkauf(brutto, s, brutto - s)
    }

    // One path. vermoegen: state at the start of each year and at the end (jahre + 1 values); entnahmen: amount after tax per
    // year; leerIm: first year (from 0) in which the money was not enough for the withdrawal.
    class Lauf(val vermoegen: DoubleArray, val entnahmen: DoubleArray, val leerIm: Int?, val steuern: Double)

    fun runOnce(p: Plan, f: Folge): Lauf {
        val n = min(p.jahre, f.jahre)
        val verm = DoubleArray(n + 1)
        val ent = DoubleArray(n)
        var v = max(0.0, p.vermoegen)
        var einstand = p.steuer?.let { v * (1.0 - it.gewinnanteil.coerceIn(0.0, 1.0)) } ?: v
        val tf = (p.steuer?.teilfreistellung ?: 0.0) * p.aktienanteil
        // [RM-27] Income (pension, rent) in the year with age a, at cumulative inflation kum (nominal ones without adjustment lose)
        fun incomeAt(a: Int, kum: Double): Double {
            var e = 0.0
            for (ein in p.einkuenfte) {
                if (ein.betragJahr > 0.0 && a >= ein.abAlter) e += if (ein.inflationsangepasst) ein.betragJahr else ein.betragJahr / kum
            }
            return e
        }
        // The rate of the percentage rule only applies to the withdrawal from the portfolio. Initially it covers the part of the expenses that the
        // income at the start does not carry; income comes on top and does not flow into the rate.
        val depotBasis0 = max(0.0, p.entnahme - incomeAt(p.startAlter, 1.0))
        val quote0 = if (v > 0.0) (if (p.regel == Regel.PROZENT) depotBasis0 else p.entnahme) / v else 0.0
        var w = max(0.0, p.entnahme)
        val abschlag = p.renditeAbschlag.coerceAtLeast(0.0)
        val rueckgang = p.ausgabenRueckgang.coerceIn(0.0, 0.10)
        var kumInfl = 1.0
        var leer: Int? = null
        var steuern = 0.0
        verm[0] = v
        for (k in 0 until n) {
            val alter = p.startAlter + k
            val ausgabenFaktor = if (rueckgang > 0.0) (1.0 - rueckgang).pow(k) else 1.0
            var verbrauchterFrei = 0.0
            val st = p.steuer
            val effSatz = st?.gesamtSatz ?: 0.0
            val einkommen = incomeAt(alter, kumInfl)
            if (leer == null) {
                when (p.regel) {
                    Regel.FEST -> w = max(0.0, p.entnahme) * ausgabenFaktor
                    Regel.PROZENT -> w = boundsOf(quote0 * v, p, ausgabenFaktor, depotBasis0) + einkommen
                    Regel.RESTLAUFZEIT -> w = boundsOf(v * annuityFactor(p.zins, n - k), p, ausgabenFaktor)
                    Regel.LEITPLANKEN -> if (k > 0) {
                        if (rueckgang > 0.0) w *= 1.0 - rueckgang
                        if (v > 0.0) {
                            // No inflation adjustment after a year with a nominal loss if the rate is above the initial one
                            val infl = f.inflation[k - 1]
                            val nominal = growthOf(f.aktien[k - 1] - abschlag, f.sicher[k - 1], p.aktienanteil, p.kosten) * (1.0 + infl) - 1.0
                            if (nominal < 0.0 && infl > 0.0 && w / v > quote0) w /= 1.0 + infl
                            if (w / v > quote0 * (1.0 + BAND)) { if (k < n - OHNE_KUERZUNG) w *= 1.0 - SCHRITT }
                            else if (w / v < quote0 * (1.0 - BAND)) w *= 1.0 + SCHRITT
                        }
                    }
                }
                val bedarfDepot = max(0.0, w - einkommen)
                val verkauf = if (st == null) min(bedarfDepot, v).let { Verkauf(it, 0.0, it) } else saleOf(bedarfDepot, v, einstand, effSatz, tf, st.pauschbetrag)
                if (st != null && v > 0.0 && verkauf.brutto > 0.0) {
                    val gewinnImVerkauf = verkauf.brutto * max(0.0, 1.0 - einstand / v) * (1.0 - tf)
                    verbrauchterFrei = min(st.pauschbetrag, gewinnImVerkauf)
                }
                // For the rule by remaining term w itself is a part of the wealth (everything in the last year): less arrives after
                // tax, but the money has not run out. Empty there means: the lower limit was not reached.
                val sollGesamt = if (p.regel == Regel.RESTLAUFZEIT) p.untergrenze * p.entnahme * ausgabenFaktor else w
                val sollDepot = max(0.0, sollGesamt - einkommen)
                if (sollDepot > 0.0 && verkauf.netto < sollDepot - 1e-6) leer = k
                ent[k] = if (p.einkuenfte.isEmpty()) verkauf.netto else verkauf.netto + min(einkommen, w)
                steuern += verkauf.steuer
                if (v > 0.0) einstand *= 1.0 - verkauf.brutto / v
                v = max(0.0, v - verkauf.brutto)
                if (leer != null) { v = 0.0; einstand = 0.0 }
            } else if (p.einkuenfte.isNotEmpty() && einkommen > 0.0) {
                // Even after the portfolio is used up, running income (pensions) continues to flow up to the planned need
                ent[k] = min(einkommen, max(0.0, p.entnahme) * ausgabenFaktor)
            }
            val vNachEntnahme = v
            v *= growthOf(f.aktien[k] - abschlag, f.sicher[k], p.aktienanteil, p.kosten)
            // The cost basis is a fixed euro amount: in today's purchasing power it shrinks with inflation
            val inflFaktor = max(0.01, 1.0 + f.inflation[k])
            einstand /= inflFaktor
            if (st != null && st.vorabpauschale && st.basiszins > 0.0 && vNachEntnahme > 0.0 && v > 0.0) {
                val nominalGewinn = v - vNachEntnahme / inflFaktor
                if (nominalGewinn > 0.0) {
                    // Value at the start of the year like nominalGewinn in year-end euros (via inflFaktor), otherwise the base yield is in a different unit
                    val basisertrag = vNachEntnahme / inflFaktor * st.basiszins * BASISERTRAG_FAKTOR
                    val vorab = min(basisertrag, nominalGewinn)
                    val steuerpflichtig = vorab * (1.0 - tf)
                    val restFrei = max(0.0, st.pauschbetrag - verbrauchterFrei)
                    val vorabSteuer = effSatz * max(0.0, steuerpflichtig - restFrei)
                    if (vorabSteuer > 0.0) {
                        val bezahlt = min(v, vorabSteuer)
                        v -= bezahlt
                        steuern += bezahlt
                    }
                    // Vorabpauschale is credited at the later sale
                    einstand += vorab
                }
            }
            kumInfl *= inflFaktor
            verm[k + 1] = v
        }
        return Lauf(verm, ent, leer, steuern)
    }

    private fun boundsOf(w: Double, p: Plan, faktor: Double = 1.0, basis: Double = p.entnahme): Double {
        val unten = p.untergrenze * basis * faktor
        val oben = if (p.obergrenze.isFinite()) p.obergrenze * basis * faktor else Double.POSITIVE_INFINITY
        return max(0.0, if (oben < unten) unten else w.coerceIn(unten, oben))
    }

    private fun percentileOf(sortiert: DoubleArray, q: Double): Double {
        if (sortiert.isEmpty()) return 0.0
        val pos = q * (sortiert.size - 1)
        val i = floor(pos).toInt().coerceIn(0, sortiert.size - 1)
        val j = min(i + 1, sortiert.size - 1)
        return sortiert[i] + (sortiert[j] - sortiert[i]) * (pos - i)
    }

    // All historical paths of a plan. p10 to p90: wealth per year; entMitte and entTief: middle and tenth-worst
    // withdrawal per year; entMin: smallest withdrawal at all with start year and year in the path (from 1); entMedian: middle
    // withdrawal over all years of all paths. schlecht: the start with the earliest end, otherwise with the smallest remainder.
    class Ergebnis(
        val jahre: Int, val faelle: Int, val reicht: Int, val ersterStart: Int, val letzterStart: Int,
        val p10: DoubleArray, val p25: DoubleArray, val p50: DoubleArray, val p75: DoubleArray, val p90: DoubleArray,
        val entMitte: DoubleArray, val entTief: DoubleArray,
        val entMin: Double, val entMinStart: Int, val entMinJahr: Int, val entMedian: Double,
        val schlechtStart: Int, val schlechtPlatz: Int, val schlechtLeerIm: Int?, val schlechtEnde: Double,
        val steuerMitte: Double,
        val reichtJeJahr: DoubleArray = DoubleArray(0),
    ) {
        val anteil: Double get() = if (faelle > 0) reicht.toDouble() / faelle else 0.0
    }

    // Common evaluation over any sequences (historical, bootstrap or normal distribution)
    fun evaluate(
        folgen: List<Folge>,
        p: Plan,
        startJahre: IntArray? = null,
        startPlaetze: IntArray? = null,
        check: () -> Unit = {},
    ): Ergebnis? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE || folgen.isEmpty()) return null
        val n = folgen.size
        val laeufe = Array(n) { check(); runOnce(p, folgen[it]) }
        fun columnOf(k: Int, feld: (Lauf) -> DoubleArray) = DoubleArray(n) { feld(laeufe[it])[k] }.also { it.sort() }
        val p10 = DoubleArray(y + 1); val p25 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1)
        val p75 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val sp = columnOf(k) { it.vermoegen }
            p10[k] = percentileOf(sp, 0.10); p25[k] = percentileOf(sp, 0.25); p50[k] = percentileOf(sp, 0.50)
            p75[k] = percentileOf(sp, 0.75); p90[k] = percentileOf(sp, 0.90)
        }
        val entMitte = DoubleArray(y); val entTief = DoubleArray(y)
        val reichtJeJahr = DoubleArray(y)
        for (k in 0 until y) {
            val sp = columnOf(k) { it.entnahmen }
            entMitte[k] = percentileOf(sp, 0.50); entTief[k] = percentileOf(sp, 0.10)
            reichtJeJahr[k] = laeufe.count { it.leerIm == null || it.leerIm > k }.toDouble() / n
        }
        var minWert = Double.MAX_VALUE; var minLauf = 0; var minJahr = 0
        val alle = DoubleArray(n * y)
        for (i in 0 until n) for (k in 0 until y) {
            val e = laeufe[i].entnahmen[k]
            alle[i * y + k] = e
            if (e < minWert) { minWert = e; minLauf = i; minJahr = k }
        }
        alle.sort()
        val schlecht = (0 until n).minWithOrNull(compareBy<Int> { laeufe[it].leerIm ?: Int.MAX_VALUE }.thenBy { laeufe[it].vermoegen[y] })!!
        val steuern = DoubleArray(n) { laeufe[it].steuern }.also { it.sort() }
        fun startYearFor(idx: Int) = startJahre?.getOrNull(idx) ?: (idx + 1)
        fun startPlaceFor(idx: Int) = startPlaetze?.getOrNull(idx) ?: idx
        return Ergebnis(
            y, n, laeufe.count { it.leerIm == null }, startYearFor(0), startYearFor(n - 1),
            p10, p25, p50, p75, p90, entMitte, entTief,
            minWert, startYearFor(minLauf), minJahr + 1, percentileOf(alle, 0.50),
            startYearFor(schlecht), startPlaceFor(schlecht), laeufe[schlecht].leerIm, laeufe[schlecht].vermoegen[y],
            percentileOf(steuern, 0.50), reichtJeJahr,
        )
    }

    fun historicalSimulation(r: Reihe, p: Plan, check: () -> Unit = {}): Ergebnis? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE) return null
        val s = starts(r, y)
        if (s.size < HistorieRechner.MIN_FAELLE) return null
        val f = s.map { sequenceOf(r, it, y) }
        val jahre = IntArray(s.size) { r.yearFor(s[it]) }
        return evaluate(f, p, jahre, s, check)
    }

    // Block bootstrap sequences with selectable block length (e.g. 1, 5 or 10 years) and fixed random seed
    fun bootstrapSequences(r: Reihe, jahre: Int, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT): List<Folge> {
        if (jahre < 1 || jahre > MAX_JAHRE) return emptyList()
        val b = block.coerceIn(1, jahre)
        val s = starts(r, b)
        if (s.isEmpty()) return emptyList()
        val bloecke = s.map { sequenceOf(r, it, b) }
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        return List(anzahl) {
            val a = DoubleArray(jahre); val si = DoubleArray(jahre); val inf = DoubleArray(jahre)
            var k = 0
            while (k < jahre) {
                val bl = bloecke[zufall.nextInt(bloecke.size)]
                var i = 0
                while (i < b && k < jahre) { a[k] = bl.aktien[i]; si[k] = bl.sicher[i]; inf[k] = bl.inflation[i]; i++; k++ }
            }
            Folge(a, si, inf)
        }
    }

    fun bootstrap(r: Reihe, p: Plan, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT, check: () -> Unit = {}): Ergebnis? {
        val f = bootstrapSequences(r, p.jahre, verlaeufe, block, saat)
        return if (f.isEmpty()) null else evaluate(f, p, check = check)
    }

    // [RM-10] Lognormal annual return with given mean and given dispersion of the return (moment matching):
    // 1 + r = exp(mu + s * z) with s^2 = ln(1 + (streuung / (1 + mittel))^2) and mu = ln(1 + mittel) - s^2 / 2. Expectation and
    // dispersion of the return remain exactly the inputs, a loss is never greater than 100 %, an artificial floor is not needed.
    internal fun logSigma(mittel: Double, streuung: Double): Double {
        val m = max(0.05, 1.0 + mittel)
        return sqrt(ln(1.0 + (max(0.0, streuung) / m).let { it * it }))
    }

    internal fun logMean(mittel: Double, streuung: Double): Double {
        val s = logSigma(mittel, streuung)
        return ln(max(0.05, 1.0 + mittel)) - s * s / 2.0
    }

    // Parametric sequences from correlated randomness (Box-Muller), completely without external data; the returns are lognormally distributed (RM-10)
    fun normalSequences(jahre: Int, param: NormalParameter = NormalParameter(), verlaeufe: Int = ZIEHUNGEN, saat: Int = SAAT): List<Folge> {
        if (jahre < 1 || jahre > MAX_JAHRE) return emptyList()
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        val rho = param.korrelation.coerceIn(-0.99, 0.99)
        val rest = sqrt(max(0.0, 1.0 - rho * rho))
        fun normal(): Double {
            val u1 = max(1e-12, zufall.nextDouble())
            val u2 = zufall.nextDouble()
            return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
        }
        val sa = logSigma(param.aktienRendite, param.aktienStreuung)
        val ma = logMean(param.aktienRendite, param.aktienStreuung)
        val ss = logSigma(param.sicherRendite, param.sicherStreuung)
        val ms = logMean(param.sicherRendite, param.sicherStreuung)
        return List(anzahl) {
            val a = DoubleArray(jahre); val si = DoubleArray(jahre); val inf = DoubleArray(jahre)
            for (k in 0 until jahre) {
                val z1 = normal()
                val z2 = normal()
                val zs = rho * z1 + rest * z2
                a[k] = kotlin.math.exp(ma + sa * z1) - 1.0
                si[k] = kotlin.math.exp(ms + ss * zs) - 1.0
                inf[k] = max(-0.5, param.inflation)
            }
            Folge(a, si, inf)
        }
    }

    fun normalDistribution(p: Plan, param: NormalParameter = NormalParameter(), verlaeufe: Int = ZIEHUNGEN, saat: Int = SAAT, check: () -> Unit = {}): Ergebnis? {
        val f = normalSequences(p.jahre, param, verlaeufe, saat)
        return if (f.isEmpty()) null else evaluate(f, p, check = check)
    }

    fun sequencesFor(
        verfahren: Verfahren,
        r: Reihe?,
        jahre: Int,
        block: Int = BLOCK_JAHRE,
        normalParam: NormalParameter = NormalParameter(),
        verlaeufe: Int = ZIEHUNGEN,
        saat: Int = SAAT,
    ): List<Folge> = when (verfahren) {
        Verfahren.HISTORISCH -> if (r == null) emptyList() else starts(r, jahre).let { s ->
            if (s.size < HistorieRechner.MIN_FAELLE) emptyList() else s.map { sequenceOf(r, it, jahre) }
        }
        Verfahren.BOOTSTRAP -> if (r == null) emptyList() else bootstrapSequences(r, jahre, verlaeufe, block, saat)
        Verfahren.NORMALVERTEILUNG -> normalSequences(jahre, normalParam, verlaeufe, saat)
    }

    private fun setFollowing(r: Reihe, jahre: Int): List<Folge> = starts(r, jahre).map { sequenceOf(r, it, jahre) }

    private fun successShare(folgen: List<Folge>, p: Plan): Double =
        if (folgen.isEmpty()) 0.0 else folgen.count { runOnce(p, it).leerIm == null }.toDouble() / folgen.size

    // Highest withdrawal in the first year over any sequences
    fun maxWithdrawal(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): Double? {
        if (folgen.isEmpty() || p.jahre < 1 || p.jahre > MAX_JAHRE) return null
        val einkuenfteSumme = p.einkuenfte.sumOf { it.betragJahr.takeIf { b -> b > 0.0 && b.isFinite() } ?: 0.0 }
        val basisVermoegen = max(0.0, p.vermoegen)
        if (basisVermoegen <= 0.0 && einkuenfteSumme <= 0.0) return 0.0
        val pruefPlan = if (basisVermoegen <= 0.0) p.copy(vermoegen = 0.0, regel = Regel.FEST) else p
        var lo = 0.0
        // The withdrawal is the total expenditure: income helps carry it, the portfolio only has to supply the rest. The upper limit is
        // therefore wealth plus one year's income, not wealth alone.
        var hi = basisVermoegen + einkuenfteSumme
        repeat(34) {
            check()
            val mid = (lo + hi) / 2
            if (successShare(folgen, pruefPlan.copy(entnahme = mid)) >= anteil) lo = mid else hi = mid
        }
        return lo
    }

    // Highest withdrawal in the first year with which the money lasts in at least `anteil` of the historical paths.
    // null without enough paths.
    fun maxWithdrawal(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): Double? {
        val f = setFollowing(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return maxWithdrawal(f, p, anteil, check)
    }

    // Smallest wealth over any sequences
    fun targetWealth(folgen: List<Folge>, p: Plan, anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {}): Double? {
        if (folgen.isEmpty() || p.jahre < 1 || p.jahre > MAX_JAHRE) return null
        if (p.entnahme <= 0.0) return 0.0
        val fest = p.copy(regel = Regel.FEST)
        var lo = 0.0
        var hi = p.entnahme * 400.0
        if (successShare(folgen, fest.copy(vermoegen = hi)) < anteil) return null
        repeat(40) {
            check()
            val mid = (lo + hi) / 2
            if (successShare(folgen, fest.copy(vermoegen = mid)) >= anteil) hi = mid else lo = mid
        }
        return hi
    }

    // Smallest wealth with which the fixed withdrawal holds over p.jahre in at least `anteil` of the historical paths.
    // p.vermoegen does not count. null without enough paths or if even 400 times the withdrawal is not enough.
    fun targetWealth(r: Reihe, p: Plan, anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {}): Double? {
        val f = setFollowing(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return targetWealth(f, p, anteil, check)
    }

    // Comparison rigid (fixed amount) against flexible (75 to 100 % of the need) at the same target rate
    data class StarrGegenFlexibel(
        val starr: Double,
        val flexibel: Double,
        val unterschiedAnteil: Double,
        val flexibelMin: Double,
    )

    fun fixedVsFlexible(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): StarrGegenFlexibel? {
        if (folgen.isEmpty() || p.vermoegen <= 0.0) return null
        val pStarr = p.copy(regel = Regel.FEST, untergrenze = 0.0, obergrenze = Double.POSITIVE_INFINITY)
        val pFlex = p.copy(regel = Regel.PROZENT, untergrenze = FLEXIBEL_UNTEN, obergrenze = FLEXIBEL_OBEN)
        val starr = maxWithdrawal(folgen, pStarr, anteil, check) ?: return null
        val flex = maxWithdrawal(folgen, pFlex, anteil, check) ?: return null
        val ergFlex = evaluate(folgen, pFlex.copy(entnahme = flex), check = check)
        val diff = if (starr > 0.0) (flex - starr) / starr else 0.0
        return StarrGegenFlexibel(starr, flex, diff, ergFlex?.entMin ?: (flex * FLEXIBEL_UNTEN))
    }

    fun fixedVsFlexible(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): StarrGegenFlexibel? {
        val f = setFollowing(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return fixedVsFlexible(f, p, anteil, check)
    }

    // Strategy comparison side by side for the five rules with identical assumptions
    data class StrategieEintrag(
        val kennung: String,
        val regel: Regel,
        val untergrenze: Double,
        val obergrenze: Double,
        val hoechsteEntnahme: Double,
        val niedrigsteEntnahme: Double,
        val restMitte: Double,
        val restSchlecht: Double,
    )

    fun compareStrategies(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): List<StrategieEintrag> {
        if (folgen.isEmpty() || p.vermoegen <= 0.0 || p.jahre < 1 || p.jahre > MAX_JAHRE) return emptyList()
        data class Spez(val kennung: String, val regel: Regel, val unten: Double, val oben: Double, val sucheHoechste: Boolean)
        val liste = listOf(
            Spez("FEST", Regel.FEST, 0.0, Double.POSITIVE_INFINITY, true),
            Spez("PROZENT", Regel.PROZENT, 0.0, Double.POSITIVE_INFINITY, false),
            Spez("LEITPLANKEN", Regel.LEITPLANKEN, 0.0, Double.POSITIVE_INFINITY, true),
            Spez("RESTLAUFZEIT", Regel.RESTLAUFZEIT, 0.0, Double.POSITIVE_INFINITY, false),
            Spez("FLEXIBEL", Regel.PROZENT, FLEXIBEL_UNTEN, FLEXIBEL_OBEN, true),
        )
        return liste.mapNotNull { sp ->
            check()
            val basis = p.copy(regel = sp.regel, untergrenze = sp.unten, obergrenze = sp.oben)
            val startEnt = when {
                sp.sucheHoechste -> maxWithdrawal(folgen, basis, anteil, check) ?: return@mapNotNull null
                sp.regel == Regel.RESTLAUFZEIT -> p.vermoegen * annuityFactor(p.zins, p.jahre)
                else -> p.entnahme
            }
            val erg = evaluate(folgen, basis.copy(entnahme = startEnt), check = check) ?: return@mapNotNull null
            StrategieEintrag(
                sp.kennung, sp.regel, sp.unten, sp.oben,
                startEnt, erg.entMin, erg.p50[p.jahre], erg.schlechtEnde,
            )
        }
    }

    fun compareStrategies(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): List<StrategieEintrag> {
        val f = setFollowing(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return emptyList()
        return compareStrategies(f, p, anteil, check)
    }

    // Comparison of the three simulation methods for the same plan
    data class VerfahrenVergleich(
        val historisch: Double?,
        val bootstrap: Double?,
        val normalverteilung: Double?,
    )

    fun compareMethods(
        r: Reihe?,
        p: Plan,
        block: Int = BLOCK_JAHRE,
        normalParam: NormalParameter = r?.let(::normalParametersFromSeries) ?: NormalParameter(),
        verlaeufe: Int = 500,
        saat: Int = SAAT,
        check: () -> Unit = {},
    ): VerfahrenVergleich {
        val h = r?.let { historicalSimulation(it, p, check)?.anteil }
        val b = r?.let { bootstrap(it, p, verlaeufe, block, saat, check)?.anteil }
        val n = normalDistribution(p, normalParam, verlaeufe, saat, check)?.anteil
        return VerfahrenVergleich(h, b, n)
    }

    // Block sampling: paths from randomly drawn blocks of real years (BLOCK_JAHRE in one piece), with a fixed random
    // seed so that the same input gives the same result.
    class Ziehung(val verlaeufe: Int, val reicht: Int, val block: Int) {
        val anteil: Double get() = if (verlaeufe > 0) reicht.toDouble() / verlaeufe else 0.0
    }

    fun sampledRun(r: Reihe, p: Plan, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT, check: () -> Unit = {}): Ziehung? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE) return null
        val b = block.coerceIn(1, y)
        val s = starts(r, b)
        if (s.isEmpty()) return null
        val bloecke = s.map { sequenceOf(r, it, b) }
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        var reicht = 0
        val a = DoubleArray(y); val si = DoubleArray(y); val inf = DoubleArray(y)
        repeat(anzahl) {
            check()
            var k = 0
            while (k < y) {
                val bl = bloecke[zufall.nextInt(bloecke.size)]
                var i = 0
                while (i < b && k < y) { a[k] = bl.aktien[i]; si[k] = bl.sicher[i]; inf[k] = bl.inflation[i]; i++; k++ }
            }
            if (runOnce(p, Folge(a, si, inf)).leerIm == null) reicht++
        }
        return Ziehung(anzahl, reicht, b)
    }

    // Saving up to the target: per starting point one path over at most `horizont` years. The savings rate flows in at
    // month end and keeps its purchasing power. dauer: years to the target per path, NaN if not reached. min, max and
    // median over the paths; median is null if the majority does not reach the target in the window.
    // gewinnanteil: average share of capital gains in the wealth in the month of reaching it.
    class Ansparen(
        val ziel: Double, val horizont: Int, val faelle: Int, val erreicht: Int, val ersterStart: Int, val letzterStart: Int,
        val min: Double?, val max: Double?, val median: Double?, val schnellStart: Int?, val langsamStart: Int?,
        val gewinnanteil: Double?, val p10: DoubleArray, val p50: DoubleArray, val p90: DoubleArray,
    )

    fun accumulationPhase(
        r: Reihe, start: Double, einstand: Double, monatlich: Double, ziel: Double, aktienanteil: Double, kosten: Double,
        check: () -> Unit = {}, renditeAbschlag: Double = 0.0,
    ): Ansparen? {
        val horizont = HORIZONTE.firstOrNull { starts(r, it).size >= HistorieRechner.MIN_FAELLE } ?: return null
        val s = starts(r, horizont)
        val n = s.size
        val teile = 12 / r.perJahr
        val dauer = DoubleArray(n) { Double.NaN }
        val gewinn = ArrayList<Double>()
        val jeJahr = Array(horizont + 1) { DoubleArray(n) }
        val kostenTeil = (1.0 - kosten).pow(1.0 / 12.0)
        val abschlagPeriode = renditeAbschlag.coerceAtLeast(0.0) / r.perJahr
        for (p in 0 until n) {
            check()
            var v = max(0.0, start)
            var b = min(v, max(0.0, einstand))
            jeJahr[0][p] = v
            if (v >= ziel) { dauer[p] = 0.0; gewinn += if (v > 0) 1.0 - b / v else 0.0 }
            var monat = 0
            for (i in 0 until horizont * r.perJahr) {
                val q = s[p] + i
                val g = max(0.0, weightedGrowth(r.aktien[q] - abschlagPeriode, r.sicher[q], aktienanteil)).pow(1.0 / teile) * kostenTeil
                val infl = max(0.01, 1.0 + r.inflation[q]).pow(1.0 / teile)
                repeat(teile) {
                    monat++
                    v = v * g + monatlich
                    b = b / infl + monatlich
                    if (dauer[p].isNaN() && v >= ziel) { dauer[p] = monat / 12.0; gewinn += if (v > 0) max(0.0, 1.0 - b / v) else 0.0 }
                    if (monat % 12 == 0) jeJahr[monat / 12][p] = v
                }
            }
        }
        val mit = (0 until n).filter { !dauer[it].isNaN() }
        val sortiert = mit.map { dauer[it] }.sorted()
        val noetig = (n + 1) / 2
        val schnell = mit.minByOrNull { dauer[it] }
        val langsam = mit.maxByOrNull { dauer[it] }
        val p10 = DoubleArray(horizont + 1); val p50 = DoubleArray(horizont + 1); val p90 = DoubleArray(horizont + 1)
        for (k in 0..horizont) {
            val sp = jeJahr[k].sortedArray()
            p10[k] = percentileOf(sp, 0.10); p50[k] = percentileOf(sp, 0.50); p90[k] = percentileOf(sp, 0.90)
        }
        return Ansparen(
            ziel, horizont, n, mit.size, r.yearFor(s.first()), r.yearFor(s.last()),
            sortiert.firstOrNull(), sortiert.lastOrNull(), if (sortiert.size >= noetig) sortiert[noetig - 1] else null,
            schnell?.let { r.yearFor(s[it]) }, langsam?.let { r.yearFor(s[it]) },
            if (gewinn.isEmpty()) null else gewinn.sorted()[gewinn.size / 2], p10, p50, p90,
        )
    }

    // Target and path together: with tax, the target wealth depends on the gain share when reaching it, the gain share on the
    // path there. Three passes are enough, after that the target hardly changes. p carries withdrawal, duration, stock share,
    // costs and tax of the withdrawal period; p.vermoegen does not count.
    class Freiheit(val ziel: Double, val ansparen: Ansparen)

    fun financialFreedom(
        r: Reihe, start: Double, einstand: Double, monatlich: Double, p: Plan,
        anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {},
    ): Freiheit? {
        var steuer = p.steuer
        var aus: Freiheit? = null
        val durchgaenge = if (steuer == null) 1 else 3
        repeat(durchgaenge) {
            val ziel = targetWealth(r, p.copy(steuer = steuer), anteil = anteil, check = check) ?: return aus
            val weg = accumulationPhase(r, start, einstand, monatlich, ziel, p.aktienanteil, p.kosten, check, p.renditeAbschlag) ?: return aus
            aus = Freiheit(ziel, weg)
            steuer = steuer?.let { st -> st.copy(gewinnanteil = weg.gewinnanteil ?: st.gewinnanteil) }
        }
        return aus
    }

    // Target wealth for the display: rounded to 1,000 euros (from 10,000), below that to 100; the computation stays exact
    fun targetDisplay(v: Double): Double {
        val schritt = if (kotlin.math.abs(v) >= 10_000.0) 1_000.0 else 100.0
        return kotlin.math.round(v / schritt) * schritt
    }

    // Years rounded up, for displaying a duration
    fun fullYears(dauer: Double): Int = ceil(dauer - 1e-9).toInt().coerceAtLeast(0)

    class Quelle(val name: String, val url: String)

    // Works from which the withdrawal rules originate
    val QUELLEN = listOf(
        Quelle("William P. Bengen: Determining Withdrawal Rates Using Historical Data. Journal of Financial Planning (1994)", "https://www.financialplanningassociation.org/sites/default/files/2021-04/MAR04%20Determining%20Withdrawal%20Rates%20Using%20Historical%20Data.pdf"),
        Quelle("Philip L. Cooley, Carl M. Hubbard, Daniel T. Walz: Retirement Savings: Choosing a Withdrawal Rate That Is Sustainable. AAII Journal (1998)", "https://www.aaii.com/journal/article/retirement-savings-choosing-a-withdrawal-rate-that-is-sustainable"),
        Quelle("Jonathan T. Guyton, William J. Klinger: Decision Rules and Maximum Initial Withdrawal Rates. Journal of Financial Planning (2006)", "https://www.financialplanningassociation.org/sites/default/files/2021-11/2006%20-%20Guyton%20and%20Klinger%20-%20Decision%20Rules%20and%20SWR%20%281%29.PDF"),
    )
}
