package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Factor decomposition of the portfolio (0.78): linear regression of the portfolio's monthly excess return on the factors market,
// size, value, quality and momentum, over the whole period and rolling. The app loads the factor returns at
// runtime (market/FaktorAbruf.kt); only reading the files and the calculation are here.
// Months are encoded as year * 12 + (month - 1), returns as a fraction (0.01 = 1 %).
object Faktorzerlegung {

    enum class Faktor { MARKT, GROESSE, WERT, QUALITAET, MOMENTUM }

    // minimum number of common months for a regression with five factors (twelve degrees of freedom)
    const val MIN_MONATE = 18
    // window of the rolling regression and minimum series length for it
    const val FENSTER = 24
    const val ROLLEND_AB = 36
    // share of the portfolio that the securities with prices must at least cover in a month
    const val MIN_ABDECKUNG = 0.8

    private const val TAG = 86_400_000L

    fun monthOf(jahr: Int, monat: Int): Int = jahr * 12 + (monat - 1)
    fun monthOf(ms: Long): Int = LocalDate.ofEpochDay(Math.floorDiv(ms, TAG)).let { monthOf(it.year, it.monthValue) }
    fun yearOfMonthIndex(m: Int): Int = m.floorDiv(12)
    fun monthOfMonthIndex(m: Int): Int = m.mod(12) + 1

    // factor returns per month; zins is the monthly interest rate subtracted from the portfolio return (null: not known).
    class Faktordaten(val faktoren: Map<Faktor, Map<Int, Double>>, val zins: Map<Int, Double>) {
        val bis: Int? get() = faktoren.values.mapNotNull { it.keys.maxOrNull() }.minOrNull()
        fun isFactorDataComplete(): Boolean = Faktor.entries.all { !faktoren[it].isNullOrEmpty() }
    }

    // ------------------------------------------------------------ Reading files

    // monthly table of the Fama/French files: lines „JJJJMM, Wert, Wert ...“ in percent up to the annual table. Yields per
    // column name (header row, e.g. Mkt-RF, SMB, HML, RMW, CMA, RF, Mom) the returns per month. Missing values (-99.99) are absent.
    fun parseFrenchData(text: String): Map<String, Map<Int, Double>> {
        val aus = LinkedHashMap<String, HashMap<Int, Double>>()
        var kopf: List<String>? = null
        for (roh in text.lineSequence()) {
            val zeile = roh.trim()
            if (zeile.startsWith("Annual", ignoreCase = true)) break
            val teile = zeile.split(',').map { it.trim() }
            if (teile.size < 2) continue
            if (teile[0].isEmpty()) {
                // the header row starts with a comma
                if (kopf == null) kopf = teile.drop(1)
                continue
            }
            val k = kopf ?: continue
            if (teile[0].length != 6 || !teile[0].all { it.isDigit() }) continue
            val m = monthOf(teile[0].take(4).toInt(), teile[0].drop(4).toInt())
            for (i in 1 until teile.size) {
                val name = k.getOrNull(i - 1)?.takeIf { it.isNotEmpty() } ?: continue
                val v = teile[i].toDoubleOrNull() ?: continue
                if (v <= -99.0) continue
                aus.getOrPut(name) { HashMap() }[m] = v / 100.0
            }
        }
        return aus
    }

    // five factors and momentum from the two Fama/French files; quality there is profitability (RMW).
    fun factorsFromFrench(fuenf: String, momentum: String): Faktordaten? {
        val f = parseFrenchData(fuenf)
        val mom = parseFrenchData(momentum).entries.firstOrNull { it.key.equals("Mom", ignoreCase = true) }?.value
        val d = Faktordaten(
            mapOf(
                Faktor.MARKT to f["Mkt-RF"].orEmpty(), Faktor.GROESSE to f["SMB"].orEmpty(), Faktor.WERT to f["HML"].orEmpty(),
                Faktor.QUALITAET to f["RMW"].orEmpty(), Faktor.MOMENTUM to mom.orEmpty(),
            ),
            f["RF"].orEmpty(),
        )
        return d.takeIf { it.isFactorDataComplete() && it.zins.isNotEmpty() }
    }

    // files with the columns name, date (YYYY-MM-DD) and ret (fraction): per name the returns per month.
    fun parseJkpData(text: String): Map<String, Map<Int, Double>> {
        val zeilen = text.lineSequence().iterator()
        if (!zeilen.hasNext()) return emptyMap()
        val kopf = zeilen.next().trim().split(',').map { it.trim().lowercase() }
        val iName = kopf.indexOf("name")
        val iDatum = kopf.indexOf("date")
        val iRet = kopf.indexOf("ret")
        if (iName < 0 || iDatum < 0 || iRet < 0) return emptyMap()
        val aus = LinkedHashMap<String, HashMap<Int, Double>>()
        while (zeilen.hasNext()) {
            val t = zeilen.next().split(',')
            if (t.size <= maxOf(iName, iDatum, iRet)) continue
            val d = t[iDatum].trim()
            val jahr = d.take(4).toIntOrNull() ?: continue
            val mon = d.drop(5).take(2).toIntOrNull()?.takeIf { it in 1..12 } ?: continue
            val v = t[iRet].trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            aus.getOrPut(t[iName].trim().lowercase()) { HashMap() }[monthOf(jahr, mon)] = v
        }
        return aus
    }

    // market (excess return) and the themes size, value, quality, momentum; the interest rate comes from outside.
    fun factorsFromJkp(markt: String, themen: String, zins: Map<Int, Double>): Faktordaten? {
        val m = parseJkpData(markt)["mkt"].orEmpty()
        val t = parseJkpData(themen)
        val d = Faktordaten(
            mapOf(
                Faktor.MARKT to m, Faktor.GROESSE to t["size"].orEmpty(), Faktor.WERT to t["value"].orEmpty(),
                Faktor.QUALITAET to t["quality"].orEmpty(), Faktor.MOMENTUM to t["momentum"].orEmpty(),
            ),
            zins,
        )
        return d.takeIf { it.isFactorDataComplete() && zins.isNotEmpty() }
    }

    // ------------------------------------------------------------ Portfolio returns

    // returns per calendar month from daily prices (last price of the month against that of the previous month). wechsel: rate of the
    // trading currency in the target currency over time; the price is converted with the last exchange rate up to its day.
    // The current, still open month (from jetzt) does not count.
    fun monthlyReturns(kurse: List<Pair<Long, Double>>, wechsel: List<Pair<Long, Double>>? = null, jetzt: Long = Long.MAX_VALUE): Map<Int, Double> {
        val k = kurse.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        if (k.size < 2) return emptyMap()
        val w = wechsel?.filter { it.second.isFinite() && it.second > 0 }?.sortedBy { it.first }
        if (w != null && w.isEmpty()) return emptyMap()
        var wi = 0
        val schluss = LinkedHashMap<Int, Double>()
        for ((t, v) in k) {
            var wert = v
            if (w != null) {
                while (wi + 1 < w.size && w[wi + 1].first <= t + TAG) wi++
                if (w[wi].first > t + TAG) continue
                wert *= w[wi].second
            }
            schluss[monthOf(t)] = wert
        }
        val offen = if (jetzt == Long.MAX_VALUE) null else monthOf(jetzt)
        val aus = LinkedHashMap<Int, Double>()
        for ((m, v) in schluss) {
            if (m == offen) continue
            val vor = schluss[m - 1] ?: continue
            aus[m] = v / vor - 1
        }
        return aus
    }

    class Bestand(val gewicht: Double, val renditen: Map<Int, Double>)

    // monthly returns of the portfolio in today's composition: weighted sum of the securities with prices in the month, related to their
    // weights. Months in which less than MIN_ABDECKUNG of the portfolio has prices are missing. Result: return and
    // covered share per month.
    fun portfolioMonths(bestand: List<Bestand>, mindest: Double = MIN_ABDECKUNG): Map<Int, Pair<Double, Double>> {
        val summe = bestand.sumOf { max(0.0, it.gewicht) }
        if (summe <= 0) return emptyMap()
        val monate = bestand.flatMap { it.renditen.keys }.distinct().sorted()
        val aus = LinkedHashMap<Int, Pair<Double, Double>>()
        for (m in monate) {
            var g = 0.0
            var r = 0.0
            for (b in bestand) {
                val x = b.renditen[m] ?: continue
                val w = max(0.0, b.gewicht)
                g += w; r += w * x
            }
            if (g <= 0 || g / summe < mindest) continue
            aus[m] = (r / g) to (g / summe)
        }
        return aus
    }

    // ------------------------------------------------------------ Regression

    // least squares with intercept. koeffizienten[0] is the intercept, then one per column of x;
    // fehler are the corresponding standard errors. null if the columns are linearly dependent or observations are missing.
    class Regression(val koeffizienten: DoubleArray, val fehler: DoubleArray, val r2: Double, val n: Int) {
        val freiheitsgrade: Int get() = n - koeffizienten.size
    }

    fun regression(y: DoubleArray, x: List<DoubleArray>): Regression? {
        val n = y.size
        val k = x.size + 1
        if (n <= k || x.any { it.size != n }) return null
        fun columnOf(j: Int, i: Int): Double = if (j == 0) 1.0 else x[j - 1][i]
        // normal equations (X'X) b = X'y, solved with Gauss-Jordan including the inverse
        val a = Array(k) { DoubleArray(2 * k) }
        val xty = DoubleArray(k)
        for (p in 0 until k) {
            for (q in 0 until k) { var s = 0.0; for (i in 0 until n) s += columnOf(p, i) * columnOf(q, i); a[p][q] = s }
            a[p][k + p] = 1.0
            var s = 0.0; for (i in 0 until n) s += columnOf(p, i) * y[i]; xty[p] = s
        }
        val groesse = (0 until k).maxOf { abs(a[it][it]) }
        for (p in 0 until k) {
            var best = p
            for (z in p + 1 until k) if (abs(a[z][p]) > abs(a[best][p])) best = z
            if (abs(a[best][p]) < 1e-12 * max(1.0, groesse)) return null
            val tausch = a[p]; a[p] = a[best]; a[best] = tausch
            val teiler = a[p][p]
            for (q in 0 until 2 * k) a[p][q] /= teiler
            for (z in 0 until k) {
                if (z == p) continue
                val f = a[z][p]
                if (f == 0.0) continue
                for (q in 0 until 2 * k) a[z][q] -= f * a[p][q]
            }
        }
        val b = DoubleArray(k) { p -> (0 until k).sumOf { q -> a[p][k + q] * xty[q] } }
        val mittel = y.average()
        var rest = 0.0
        var gesamt = 0.0
        for (i in 0 until n) {
            var schaetzung = 0.0
            for (p in 0 until k) schaetzung += b[p] * columnOf(p, i)
            rest += (y[i] - schaetzung).pow(2)
            gesamt += (y[i] - mittel).pow(2)
        }
        if (gesamt <= 1e-18) return null
        val varianz = rest / (n - k)
        val fehler = DoubleArray(k) { p -> sqrt(max(0.0, varianz * a[p][k + p])) }
        return Regression(b, fehler, (1 - rest / gesamt).coerceIn(0.0, 1.0), n)
    }

    // two-sided 95 % value of the t distribution (approximation via the normal distribution, accurate to two
    // places from five degrees of freedom).
    fun tValue95(freiheitsgrade: Int): Double {
        val z = 1.959964
        val d = max(1, freiheitsgrade).toDouble()
        return z + (z.pow(3) + z) / (4 * d) + (5 * z.pow(5) + 16 * z.pow(3) + 3 * z) / (96 * d * d) +
            (3 * z.pow(7) + 19 * z.pow(5) + 17 * z.pow(3) - 15 * z) / (384 * d * d * d)
    }

    // loading of a factor with 95 % range; beitragJahr: loading times mean factor return, annualized.
    data class Ladung(val faktor: Faktor, val wert: Double, val fehler: Double, val von: Double, val bis: Double, val beitragJahr: Double) {
        val belegt: Boolean get() = von > 0 || bis < 0
    }

    // alphaJahr: unexplained return per year (intercept times twelve) with 95 % range. zinsJahr and
    // renditeJahr: mean interest rate and mean portfolio return in the period, annualized (sum of the months).
    data class Ergebnis(
        val ladungen: List<Ladung>, val alphaJahr: Double, val alphaVon: Double, val alphaBis: Double, val r2: Double,
        val monate: Int, val von: Int, val bis: Int, val zinsJahr: Double, val renditeJahr: Double,
    ) {
        val alphaBelegt: Boolean get() = alphaVon > 0 || alphaBis < 0
        fun factorLoading(f: Faktor): Ladung? = ladungen.firstOrNull { it.faktor == f }
    }

    // regression over the common months of portfolio and factors, at most the last monateMax. depot: return
    // of the portfolio per month (not excess return). null with fewer than MIN_MONATE common months.
    fun splitApart(depot: Map<Int, Double>, daten: Faktordaten, monateMax: Int = Int.MAX_VALUE, mindest: Int = MIN_MONATE): Ergebnis? {
        val gemeinsam = commonMonths(depot, daten).takeLast(monateMax)
        return calculateIt(depot, daten, gemeinsam, mindest)
    }

    fun commonMonths(depot: Map<Int, Double>, daten: Faktordaten): List<Int> =
        depot.keys.filter { m -> m in daten.zins && Faktor.entries.all { f -> daten.faktoren[f]?.containsKey(m) == true } }.sorted()

    private fun calculateIt(depot: Map<Int, Double>, daten: Faktordaten, monate: List<Int>, mindest: Int): Ergebnis? {
        if (monate.size < mindest) return null
        val y = DoubleArray(monate.size) { depot.getValue(monate[it]) - daten.zins.getValue(monate[it]) }
        val x = Faktor.entries.map { f -> DoubleArray(monate.size) { daten.faktoren.getValue(f).getValue(monate[it]) } }
        val r = regression(y, x) ?: return null
        val t = tValue95(r.freiheitsgrade)
        val ladungen = Faktor.entries.mapIndexed { i, f ->
            val b = r.koeffizienten[i + 1]
            val se = r.fehler[i + 1]
            Ladung(f, b, se, b - t * se, b + t * se, b * x[i].average() * 12)
        }
        val a = r.koeffizienten[0] * 12
        val se = r.fehler[0] * 12
        return Ergebnis(
            ladungen, a, a - t * se, a + t * se, r.r2, monate.size, monate.first(), monate.last(),
            monate.map { daten.zins.getValue(it) }.average() * 12, monate.map { depot.getValue(it) }.average() * 12,
        )
    }

    // rolling regression: per end month the loadings over the last fenster months. Empty below ROLLEND_AB months.
    fun rollingLoadings(depot: Map<Int, Double>, daten: Faktordaten, monateMax: Int = Int.MAX_VALUE, fenster: Int = FENSTER): List<Pair<Int, Ergebnis>> {
        val gemeinsam = commonMonths(depot, daten).takeLast(monateMax)
        if (gemeinsam.size < max(ROLLEND_AB, fenster + 1)) return emptyList()
        return (fenster..gemeinsam.size).mapNotNull { ende ->
            calculateIt(depot, daten, gemeinsam.subList(ende - fenster, ende), fenster)?.let { gemeinsam[ende - 1] to it }
        }
    }
}
