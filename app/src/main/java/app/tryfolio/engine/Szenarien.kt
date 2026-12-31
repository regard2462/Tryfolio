package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Empfindlichkeit.Faktor
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// [Szenarien 0.74] "What if": worked examples for the portfolio from measured price sensitivities and the
// influence directory, with the overall market unchanged. A description of past price movements, not a forecast.
// Method:
// - Per position and factor (oil, copper, gold, interest rates, dollar) log returns over blocks of four calendar weeks (last
//   price per block, only consecutive blocks that have position, market and factor; for rates the change in points),
//   least-squares estimate of the position on intercept, market and factor, for securities in another currency
//   additionally on the exchange rate to the dollar. At least MIN_BLOECKE blocks.
// - Substantiated: |slope / standard error| >= SCHWELLE_T and the slopes of both halves have the same sign. Otherwise contribution 0.
// - Range of the slope: smallest to largest slope from the whole and both halves, each widened by two standard errors,
//   capped at zero.
// - Measured on nine price movements of oil, gold and copper since 2013 (estimate only from the six years before): direction
//   correct in 25 of 25 substantiated cases, movement of the position without market share within the range in 18 of 25. For rates,
//   dollar and volatility index the direction was right in only 25 of 29 cases: rates and dollar are shown without a number, what
//   remains are the positions with the past relationship and the dollar share.
// - Events (Taiwan, Hormuz, commodity embargo) have no number: only the affected positions from the directory.
object Szenarien {
    // Shock: preset in percent (value of the factor), with punkte in percentage points (rates); berechenbar: false only shows
    // the affected positions
    // min, max and schritt: limits and grid of the user's own value (slider), in percent resp. percentage points
    enum class Szenario(
        val faktor: Faktor, val stufen: List<Double>, val standard: Double, val punkte: Boolean = false, val berechenbar: Boolean = true,
        val min: Double = -60.0, val max: Double = 100.0, val schritt: Double = 5.0,
    ) {
        OEL(Faktor.OEL, listOf(-30.0, 30.0, 60.0), 30.0),
        ZINS(Faktor.ZINS10J, listOf(-1.0, 1.0, 2.0), 1.0, punkte = true, berechenbar = false, min = -3.0, max = 3.0, schritt = 1.0),
        DOLLAR(Faktor.DOLLAR, listOf(-20.0, -10.0, 10.0), -10.0, berechenbar = false, min = -30.0, max = 30.0),
        KUPFER(Faktor.KUPFER, listOf(-30.0, 30.0), 30.0),
        GOLD(Faktor.GOLD, listOf(-30.0, 30.0), 30.0),
    }

    // Own value within the limits of the scenario
    fun clampValue(s: Szenario, wert: Double): Double = if (wert.isFinite()) wert.coerceIn(s.min, s.max) else s.standard

    // Factors measured against (apart from the market)
    val GROESSEN: List<Faktor> = Szenario.entries.map { it.faktor }

    enum class Ereignis(val groessen: List<String>) {
        TAIWAN(listOf("engpass:chokepoint11", "engpass:chokepoint14", "spannung:TWN")),
        HORMUS(listOf("engpass:chokepoint6", "spannung:GOL")),
        EMBARGO(emptyList()),
    }

    const val MIN_BLOECKE = 40
    const val BLOCK_WOCHEN = 4L
    const val SCHWELLE_T = 3.0

    // Slope of a return per return of the factor (for rates per percentage point): whole period with standard error and
    // both halves
    class Steigung(val gesamt: Double, val se: Double, val haelften: Pair<Double, Double>) {
        // Limits of the slope: smallest and largest estimate, each widened by two standard errors, capped at zero
        val grenzen: Pair<Double, Double> get() {
            var lo = min(gesamt, min(haelften.first, haelften.second)) - 2.0 * se
            var hi = max(gesamt, max(haelften.first, haelften.second)) + 2.0 * se
            if (gesamt > 0.0) lo = max(lo, 0.0)
            if (gesamt < 0.0) hi = min(hi, 0.0)
            return lo to hi
        }
    }

    // Substantiated slopes of a security per factor; without an entry the relationship counts as not substantiated
    class Messung(val steigungen: Map<Faktor, Steigung>)

    private fun block(t: Long): Long = Math.floorDiv(Math.floorDiv(Tagesrueckblick.candleDay(t) + 3, 7L), BLOCK_WOCHEN)

    private fun blockPrices(k: List<Candle>): Map<Long, Double> {
        val m = HashMap<Long, Double>()
        for (c in k.sortedBy { it.t }) if (c.close > 0 && c.close.isFinite()) m[block(c.t)] = c.close
        return m
    }

    // Least squares on intercept and the series xs in the rows from bis to bis; returns: slope and
    // standard error of the last series, null with too few rows or a singular matrix
    private fun estimateFromPoints(y: DoubleArray, xs: List<DoubleArray>, von: Int, bis: Int): Pair<Double, Double>? {
        val n = bis - von
        val p = xs.size + 1
        if (n <= p + 10) return null
        fun x(j: Int, i: Int) = if (j == 0) 1.0 else xs[j - 1][i]
        val a = Array(p) { DoubleArray(p) }
        val b = DoubleArray(p)
        for (i in von until bis) {
            for (j in 0 until p) { b[j] += x(j, i) * y[i]; for (k in 0 until p) a[j][k] += x(j, i) * x(k, i) }
        }
        val inv = invertMatrix(a) ?: return null
        val beta = DoubleArray(p) { j -> (0 until p).sumOf { k -> inv[j][k] * b[k] } }
        var sse = 0.0
        for (i in von until bis) {
            var fit = 0.0
            for (j in 0 until p) fit += beta[j] * x(j, i)
            sse += (y[i] - fit) * (y[i] - fit)
        }
        val se = sqrt((sse / (n - p) * inv[p - 1][p - 1]).coerceAtLeast(0.0))
        return beta[p - 1] to se
    }

    private fun invertMatrix(m: Array<DoubleArray>): Array<DoubleArray>? {
        val n = m.size
        val a = Array(n) { i -> DoubleArray(2 * n) { j -> if (j < n) m[i][j] else if (j - n == i) 1.0 else 0.0 } }
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-14) return null
            val t = a[c]; a[c] = a[p]; a[p] = t
            val d = a[c][c]
            for (j in 0 until 2 * n) a[c][j] /= d
            for (r in 0 until n) if (r != c) {
                val f = a[r][c]
                if (f != 0.0) for (j in 0 until 2 * n) a[r][j] -= f * a[c][j]
            }
        }
        return Array(n) { i -> DoubleArray(n) { j -> a[i][n + j] } }
    }

    // Measurement of a security from daily candles: market and per factor; factors with fewer than MIN_BLOECKE common
    // blocks or without substantiation are missing in the result
    // wechselkurs: dollars per unit of the trading currency for securities not quoted in dollars. Market and factors
    // are quoted in dollars; without the exchange rate as a further series such a security would move with gold or oil just because of it.
    fun measureUp(wert: List<Candle>, markt: List<Candle>, groessen: Map<Faktor, List<Candle>>, wechselkurs: List<Candle>? = null): Messung {
        val w = blockPrices(wert)
        val m = blockPrices(markt)
        val fx = wechselkurs?.let { blockPrices(it) }
        val aus = LinkedHashMap<Faktor, Steigung>()
        for ((f, kerzen) in groessen) {
            val g = blockPrices(kerzen)
            val gemeinsam = w.keys.intersect(m.keys).intersect(g.keys).let { k -> if (fx != null) k.intersect(fx.keys) else k }.sorted()
            val zeilen = gemeinsam.zipWithNext().filter { it.second - it.first == 1L }
            if (zeilen.size < MIN_BLOECKE) continue
            fun yieldOf(r: Map<Long, Double>, diff: Boolean) = DoubleArray(zeilen.size) { i ->
                val a = r.getValue(zeilen[i].first); val b = r.getValue(zeilen[i].second)
                if (diff) b - a else ln(b / a)
            }
            val y = yieldOf(w, false)
            val xs = listOfNotNull(yieldOf(m, false), fx?.let { yieldOf(it, false) }, yieldOf(g, f.differenz))
            val n = zeilen.size
            val voll = estimateFromPoints(y, xs, 0, n) ?: continue
            val h1 = estimateFromPoints(y, xs, 0, n / 2) ?: continue
            val h2 = estimateFromPoints(y, xs, n / 2, n) ?: continue
            if (voll.second <= 0.0 || abs(voll.first / voll.second) < SCHWELLE_T) continue
            val vz = if (voll.first > 0) 1 else -1
            if ((if (h1.first > 0) 1 else -1) != vz || (if (h2.first > 0) 1 else -1) != vz) continue
            aus[f] = Steigung(voll.first, voll.second, h1.first to h2.first)
        }
        return Messung(aus)
    }

    // wert: market value of the position; messbar: false for derivatives and cash (not included); waehrung: shares per
    // currency (Waehrungsschock.verteilung)
    class Posten(
        val symbol: String, val name: String, val wert: Double, val messbar: Boolean = true,
        val waehrung: Map<String, Double> = emptyMap(),
    )

    // von and bis: contribution to the portfolio as a fraction (von <= bis); gewicht: share of the position in the portfolio
    class Beitrag(val posten: Posten, val gewicht: Double, val von: Double, val bis: Double) {
        val staerke: Double get() = max(abs(von), abs(bis))
    }

    // von and bis: change of the portfolio as a fraction; belegt: share of the portfolio with a substantiated relationship (0 to 1);
    // beitraege: only positions with an effect, largest first
    class Zeile(val szenario: Szenario, val schock: Double, val von: Double, val bis: Double, val belegt: Double, val beitraege: List<Beitrag>)

    private const val MIN_FAKTOR = 0.05

    // Change of the factor as input to the calculation: log return for percent, points for rates
    fun shockInput(s: Szenario, schock: Double): Double =
        if (s.punkte) schock else ln((1.0 + schock / 100.0).coerceAtLeast(MIN_FAKTOR))

    // Share of a position in dollars; if the dollar is the home currency, the share in other currencies
    fun dollarShare(verteilung: Map<String, Double>, heim: String): Double {
        val summe = verteilung.values.sum()
        if (summe <= 0.0) return 0.0
        val h = Waehrungsschock.code(heim)
        return if (h == "USD") Waehrungsschock.foreignShare(verteilung, h) else (verteilung["USD"] ?: 0.0) / summe
    }

    // Dollar scenario without a measured relationship (0.78): the pure conversion as in the currency shock in the crash test.
    // schockProzent: change of the dollar in percent. With a different home currency the dollar share
    // of each position changes by the shock; if the dollar is the home currency, the shares in other currencies change
    // by the opposite movement (Waehrungsschock.umrechnung). Result as a fraction of the portfolio, prices otherwise unchanged;
    // null without a position with an affected share.
    fun dollarConversionEffect(posten: List<Posten>, heim: String, schockProzent: Double): Double? {
        val summe = posten.sumOf { it.wert.coerceAtLeast(0.0) }
        if (summe <= 0.0) return null
        val f = schockProzent / 100.0
        val wirkung = if (Waehrungsschock.code(heim) == "USD") Waehrungsschock.conversionFactor(f) else f
        var anteil = 0.0
        for (p in posten) {
            if (!p.messbar) continue
            anteil += p.wert.coerceAtLeast(0.0) / summe * dollarShare(p.waehrung, heim)
        }
        return if (anteil < 0.0005) null else anteil * wirkung
    }

    // One row of the list: scenario with the chosen shock for the positions of the portfolio. Non-computable
    // scenarios yield an empty row (see betroffene).
    fun calculateIt(s: Szenario, schock: Double, posten: List<Posten>, messungen: Map<String, Messung>): Zeile {
        val summe = posten.sumOf { it.wert.coerceAtLeast(0.0) }
        if (summe <= 0.0 || !s.berechenbar) return Zeile(s, schock, 0.0, 0.0, 0.0, emptyList())
        val x = shockInput(s, schock)
        var von = 0.0
        var bis = 0.0
        var belegt = 0.0
        val beitraege = ArrayList<Beitrag>()
        for (p in posten) {
            val gewicht = p.wert.coerceAtLeast(0.0) / summe
            if (gewicht <= 0.0 || !p.messbar) continue
            val steigung = messungen[p.symbol]?.steigungen?.get(s.faktor) ?: continue
            val (sLo, sHi) = steigung.grenzen
            val e1 = exp(sLo * x) - 1.0
            val e2 = exp(sHi * x) - 1.0
            val lo = min(e1, e2)
            val hi = max(e1, e2)
            belegt += gewicht
            von += gewicht * lo
            bis += gewicht * hi
            beitraege += Beitrag(p, gewicht, gewicht * lo, gewicht * hi)
        }
        return Zeile(s, schock, von, bis, belegt, beitraege.sortedByDescending { it.staerke })
    }

    // Positions of a non-computable scenario: for rates those with a substantiated past relationship (direction), for the
    // dollar those with a dollar share (and, where measured, direction); largest portfolio share first
    fun affectedHoldings(s: Szenario, posten: List<Posten>, messungen: Map<String, Messung>, heim: String): EreignisZeile? {
        val summe = posten.sumOf { it.wert.coerceAtLeast(0.0) }
        if (s.berechenbar || summe <= 0.0) return null
        val aus = ArrayList<Betroffen>()
        for (p in posten) {
            val gewicht = p.wert.coerceAtLeast(0.0) / summe
            if (gewicht <= 0.0 || !p.messbar) continue
            val st = messungen[p.symbol]?.steigungen?.get(s.faktor)
            val richtung = if (st == null) 0 else if (st.gesamt > 0) 1 else -1
            val dollar = if (s == Szenario.DOLLAR) dollarShare(p.waehrung, heim) else 0.0
            if (st == null && dollar < 0.005) continue
            aus += Betroffen(p.symbol, p.name, gewicht, Einflussverzeichnis.Art.GEMESSEN, "", richtung = richtung, dollar = dollar)
        }
        return EreignisZeile(s.name, aus.sortedByDescending { it.gewicht })
    }

    // From-to pair for the display in the order of the examples (closer to zero first): -2 to -5, +2 to +5, -1 to +3
    fun displayOrder(von: Double, bis: Double): Pair<Double, Double> =
        if (bis <= 0.0) bis to von else von to bis

    // Affected position of an event; rohstoffe only for the embargo (commodities of the sector with high concentration)
    // richtung and dollar only for rates and dollar: past relationship (+1 with, -1 against, 0 none) and dollar share
    class Betroffen(
        val symbol: String, val name: String, val gewicht: Double, val art: Einflussverzeichnis.Art, val beleg: String,
        val rohstoffe: List<Einflussverzeichnis.Rohstoff> = emptyList(), val richtung: Int = 0, val dollar: Double = 0.0,
        // Source in English, empty where there is only the German one
        val belegEn: String = "",
    )

    // kennung: name of the event or of the non-computable scenario. [0.75] abgelaufen: classifications of the event
    // that hit positions only via expired connections (count, latest expiry in days since 1970); they
    // are missing in betroffen, the display names them. null if none.
    class EreignisZeile(val kennung: String, val betroffen: List<Betroffen>, val abgelaufen: Pair<Int, Long>? = null) {
        val anteil: Double get() = betroffen.sumOf { it.gewicht }
    }

    // Positions that an event hits; largest portfolio share first. Per position the strongest connection counts.
    fun eventOf(e: Ereignis, index: Einflussverzeichnis.Index, bestand: List<Bestand>, heute: Long): EreignisZeile {
        if (e == Ereignis.EMBARGO) return EreignisZeile(e.name, embargoAffected(index, bestand))
        val je = LinkedHashMap<String, Betroffen>()
        val rang = HashMap<String, Int>()
        for (id in e.groessen) for (t in Einflussverzeichnis.affectsPortfolio(index, id, bestand, heute)) {
            val s = t.bestand.wert.symbol
            val r = (if (t.kante.ziel.art == Einflussverzeichnis.ZielArt.WERT) 0 else 3) + t.kante.art.ordinal
            if (s in je && (rang[s] ?: 99) <= r) continue
            rang[s] = r
            je[s] = Betroffen(s, t.bestand.name, t.bestand.gewicht, t.kante.art, t.kante.beleg, belegEn = t.kante.belegEn)
        }
        val alt = Einflussverzeichnis.isExpired(index, bestand.map { it.wert }, heute) { it.groesse in e.groessen }
        return EreignisZeile(e.name, je.values.sortedByDescending { it.gewicht }, alt)
    }

    // Embargo on commodities: positions whose company needs commodities (commodity profile, otherwise the sector) for which the
    // three largest producing countries supply at least HOHE_KONZENTRATION percent (derived from USGS) or which are marked as
    // embargo-sensitive (uranium)
    private fun embargoAffected(index: Einflussverzeichnis.Index, bestand: List<Bestand>): List<Betroffen> {
        val aus = ArrayList<Betroffen>()
        for (b in bestand) {
            val knapp = Einflussverzeichnis.commoditiesForStock(index, b.wert).filter { (it.konzentration ?: 0) >= Einflussverzeichnis.HOHE_KONZENTRATION || it.embargo }
            if (knapp.isEmpty()) continue
            aus += Betroffen(b.wert.symbol, b.name, b.gewicht, Einflussverzeichnis.Art.ABGELEITET, (listOf(index.rohstoffQuelle) + knapp.mapNotNull { it.quelle }).distinct().joinToString(", "), knapp)
        }
        return aus.sortedByDescending { it.gewicht }
    }
}
