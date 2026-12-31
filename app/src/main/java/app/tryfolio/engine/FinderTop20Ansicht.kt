package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

// Calculation behind the tab Rueckblick Top 20 in the stock finder: carry portfolios forward (state at the end of data from the file,
// recomputed with the app's price series), grid of years times months, color scale, key figures, lines and security rows of a reference
// date, normalize comparison series to the purchase day. All without network and without UI so that it can be tested. FinderTop20 reads the
// file itself.
object FinderTop20Ansicht {

    private const val TAG_MS = 86_400_000L

    // ratio to the purchase (1.0 equals purchase value) today: portfolio after costs, S&P 500 TR, MSCI World
    data class Heute(val depot: Double?, val spx: Double?, val msci: Double?) {
        val diff: Double? get() = if (depot == null || spx == null) null else depot - spx
    }

    // IDs whose price of today is needed: all securities with a final value and the two comparison lines
    fun allSymbols(d: FinderTop20.Datei): List<String> = (d.kopf.werte.keys + d.kopf.vergleich.values).toList()

    // state at the end of data from the file (the file contains no prices): ratio to the purchase from the returns up to the end of data
    private fun storedValue(s: FinderTop20.Stichtag) =
        Heute(s.r.getOrNull(0)?.plus(1.0), s.r.getOrNull(1)?.plus(1.0), s.r.getOrNull(2)?.plus(1.0))

    // all reference dates: state at the end of data from the file; if final values (only in memory) and prices of today exist, carried
    // forward with them (price per ID in trading currency, i.e. like the closing price of the final values). Without a price of the S&P 500 TR everything
    // stays at the state of the end of data so that portfolio and index are never of different age.
    fun heute(d: FinderTop20.Datei, kurse: Map<String, Double>): Map<String, Heute> {
        val kosten = d.kopf.kostenKauf / 10_000.0
        val spxSym = d.kopf.vergleich["spx"]
        val msciSym = d.kopf.vergleich["msci"]
        val live = isLiveValuation(d, kurse)
        val k = if (live) kurse else emptyMap()
        return d.stichtage.associate { s ->
            val g = storedValue(s)
            s.t to Heute(
                FinderTop20.portfolioToday(s, d.kopf.werte, d.kopf.bis, k, kosten) ?: g.depot,
                FinderTop20.benchmarkReturnToday(s.ks, d.kopf.vergleichEnde["spx"], spxSym?.let { k[it] }) ?: g.spx,
                FinderTop20.benchmarkReturnToday(s.km, d.kopf.vergleichEnde["msci"], msciSym?.let { k[it] }) ?: g.msci,
            )
        }
    }

    // true if heute() computes with today's prices (final values and S&P 500 TR final value in the file and a live price exist).
    fun isLiveValuation(d: FinderTop20.Datei, kurse: Map<String, Double>): Boolean {
        val spxSym = d.kopf.vergleich["spx"] ?: return false
        return d.kopf.werte.isNotEmpty() && d.kopf.vergleichEnde["spx"] != null && (kurse[spxSym] ?: 0.0) > 0.0
    }

    // end date of the returns per year: today (days since 1970) if the returns are computed with today's prices and that is after
    // the end of data, otherwise the end of data. The calculation uses years up to then, otherwise a return until today
    // (with live prices) would sit on the holding period up to the end of data.
    fun effectiveEnd(d: FinderTop20.Datei, kurse: Map<String, Double>, heuteTag: Long): String {
        val bisTag = LocalDate.parse(d.kopf.bis).toEpochDay()
        return if (isLiveValuation(d, kurse) && heuteTag > bisTag) LocalDate.ofEpochDay(heuteTag).toString() else d.kopf.bis
    }

    // ------------------------------------------------------------ Grid

    class Raster(val jahre: List<Int>, val zellen: Map<Pair<Int, Int>, FinderTop20.Stichtag>) {
        fun cellOf(jahr: Int, monat: Int): FinderTop20.Stichtag? = zellen[jahr to monat]
    }

    // reference date in row (year) and column (month 1 to 12) by the reference date itself (month end)
    fun returnGrid(st: List<FinderTop20.Stichtag>): Raster {
        val z = st.associateBy { LocalDate.parse(it.t).let { d -> d.year to d.monthValue } }
        val jahre = z.keys.map { it.first }.distinct().sorted()
        val voll = if (jahre.isEmpty()) emptyList() else (jahre.first()..jahre.last()).toList()
        return Raster(voll, z)
    }

    // ------------------------------------------------------------ Color scale

    // level from -1 (strong red) over 0 (neutral) to +1 (strong green) for the difference to the S&P 500 since purchase (fraction,
    // 1.0 equals 100 points). Compressed logarithmically because the differences range from -185 to +1300 points and a value such as
    // 50 points would otherwise vanish next to the large ones. Fully saturated from 300 points.
    fun colorStepSincePurchase(diff: Double?): Double {
        if (diff == null || !diff.isFinite()) return 0.0
        val k = 8.0
        val voll = 3.0
        return Math.copySign(min(1.0, ln(1.0 + abs(diff) * k) / ln(1.0 + voll * k)), diff)
    }

    // like colorStepSincePurchase for the difference per year (fraction): fully saturated at 8 points per year, slightly curved
    fun colorStepPerYear(diff: Double?): Double {
        if (diff == null || !diff.isFinite()) return 0.0
        val x = min(1.0, abs(diff) / 0.08)
        return Math.copySign(Math.pow(x, 0.8), diff)
    }

    // ------------------------------------------------------------ Metrics

    // difference per year (fraction) of a reference date, only from one year of holding period
    fun differencePerYear(s: FinderTop20.Stichtag, h: Heute, bis: String): Double? {
        val j = FinderTop20.yearsOf(s, bis)
        val a = FinderTop20.perYear(h.depot?.minus(1.0), j) ?: return null
        val b = FinderTop20.perYear(h.spx?.minus(1.0), j) ?: return null
        return a - b
    }

    data class Kern(val anzahl: Int, val schlagen: Int, val mittelProJahr: Double?, val anzahlProJahr: Int)

    // number of reference dates with both returns, of these ahead of the S&P 500, and mean difference per year (reference dates from one year)
    fun coreOf(st: List<FinderTop20.Stichtag>, heute: Map<String, Heute>, bis: String): Kern {
        val d = st.mapNotNull { s -> heute[s.t]?.diff }
        val pa = st.mapNotNull { s -> heute[s.t]?.let { differencePerYear(s, it, bis) } }
        return Kern(d.size, d.count { it > 0 }, pa.takeIf { it.isNotEmpty() }?.average(), pa.size)
    }

    // ------------------------------------------------------------ Lines of a reference date

    // noon UTC of the day so that the day stays the same in every time zone
    fun ms(tag: Long): Long = tag * TAG_MS + TAG_MS / 2

    // line 100 on the purchase day: quarterly points from the file (tenths of points), plus today's level if available
    fun lineFor(s: FinderTop20.Stichtag, bis: String, reihe: List<Int>, heute: Double?, jetztMs: Long): List<Pair<Long, Double>> {
        if (reihe.isEmpty()) return emptyList()
        val kauf = s.kaufTag
        val gi = FinderTop20.weeklyGrid(kauf, LocalDate.parse(bis).toEpochDay())
        val pkt = ArrayList<Pair<Long, Double>>()
        pkt += ms(kauf) to 100.0
        gi.zip(reihe).forEach { (g, v) -> pkt += ms(g) to v / 10.0 }
        if (heute != null && heute > 0 && jetztMs > pkt.last().first) pkt += jetztMs to heute * 100.0
        return pkt
    }

    // ------------------------------------------------------------ Security rows of a reference date

    // a security of the list: weight today (drift from 5 percent), return since purchase and difference to the S&P 500 (fractions). All
    // null if the security had no price on the purchase day (does not count).
    data class WertZeile(val symbol: String, val gewicht: Double?, val rendite: Double?, val differenz: Double?, val punkte: Double)

    // ratio per security today to the purchase (before costs), in the order of s.k, null without a price on the purchase day.
    // Handled as in FinderTop20.portfolioToday: securities that left keep their final value.
    fun priceRatios(s: FinderTop20.Stichtag, werte: Map<String, FinderTop20.Ende>, bis: String, kurse: Map<String, Double>): List<Double?> =
        s.k.indices.map { i ->
            val a = s.ik.getOrNull(i) ?: return@map null
            val e = werte[s.k[i]] ?: return@map null
            if (a <= 0 || e.kurs <= 0) return@map null
            val handelbar = LocalDate.parse(e.tag).toEpochDay() >= LocalDate.parse(bis).toEpochDay() - FinderRueckblick.KURS_ALTER_TAGE
            val f = kurse[s.k[i]]?.takeIf { handelbar && it > 0 && it.isFinite() }?.let { it / e.kurs } ?: 1.0
            e.ix * f / a
        }

    fun holdingRows(s: FinderTop20.Stichtag, werte: Map<String, FinderTop20.Ende>, bis: String, kurse: Map<String, Double>, spxVerhaeltnis: Double?): List<WertZeile> {
        val v = priceRatios(s, werte, bis, kurse)
        val summe = v.filterNotNull().sum()
        return s.k.indices.map { i ->
            val x = v[i]
            WertZeile(
                s.k[i], x?.let { if (summe > 0) it / summe else null }, x?.minus(1.0),
                if (x == null || spxVerhaeltnis == null) null else x - spxVerhaeltnis, s.p.getOrElse(i) { 0 } / 10.0,
            )
        }
    }

    // ------------------------------------------------------------ Recalculation from the app's price series

    // result of the recalculation of a reference date: ratio to the purchase up to the end of the series and the rows of the 20 securities;
    // ende: last day (days since 1970) of the S&P 500 TR series, otherwise the latest of all series
    class Laufzeit(val heute: Heute, val zeilen: List<WertZeile>, val ende: Long)

    // The file contains no prices. From the app's total return series (ID to series, time in ms, ascending) this computes
    // for one reference date: per security the ratio to the purchase (last point divided by point on the purchase day, at most
    // KURS_ALTER_TAGE old) for the rows, and the carrying forward from the end of data to the end of the series. The state at the end of data
    // remains the one from the file (returns up to the end of data, all securities including those that left); the portfolio is carried forward from it
    // with the rise of the available series, weighted by their value at the end of data. If a series is missing, only
    // its row is missing. null if there is no series.
    fun durationOf(d: FinderTop20.Datei, s: FinderTop20.Stichtag, reihen: Map<String, List<Pair<Long, Double>>?>): Laufzeit? {
        val kauf = s.kaufTag
        val bis = LocalDate.parse(d.kopf.bis).toEpochDay()
        // point of the series on the day or before, at most KURS_ALTER_TAGE old
        fun am(r: List<Pair<Long, Double>>, tag: Long): Double? {
            val i = r.indexOfLast { Math.floorDiv(it.first, TAG_MS) <= tag }
            if (i < 0 || tag - Math.floorDiv(r[i].first, TAG_MS) > FinderRueckblick.KURS_ALTER_TAGE) return null
            return r[i].second.takeIf { it > 0 && it.isFinite() }
        }
        class Lauf(val kauf: Double?, val bis: Double?, val ende: Double)
        fun runOnce(r: List<Pair<Long, Double>>?): Lauf? {
            if (r == null || r.size < 2) return null
            val e = r.last().second.takeIf { it > 0 && it.isFinite() } ?: return null
            return Lauf(am(r, kauf), am(r, bis), e)
        }
        val werte = s.k.map { runOnce(reihen[it]) }
        if (werte.all { it == null }) return null
        val verhaeltnis = werte.map { w -> w?.kauf?.let { w.ende / it } }
        val summe = verhaeltnis.filterNotNull().sum()
        // carrying forward from the end of data: sum of the ratios to the purchase at the end divided by that at the end of data (per security with both points)
        val mit = werte.filterNotNull().filter { it.kauf != null && it.bis != null }
        val zuwachsDepot = if (mit.isEmpty()) null else mit.sumOf { it.ende / it.kauf!! } / mit.sumOf { it.bis!! / it.kauf!! }
        val kosten = d.kopf.kostenKauf / 10_000.0
        val depot = s.r.getOrNull(0)?.let { (it + 1.0) * (zuwachsDepot ?: 1.0) }
            ?: verhaeltnis.filterNotNull().takeIf { it.isNotEmpty() }?.let { it.average() * (1.0 - kosten) }
        fun index(schluessel: String): Double? {
            val gespeichert = s.r.getOrNull(if (schluessel == "spx") 1 else 2)?.plus(1.0)
            val l = runOnce(d.kopf.vergleich[schluessel]?.let { reihen[it] }) ?: return gespeichert
            val zuwachs = l.bis?.let { l.ende / it }
            return if (gespeichert != null) gespeichert * (zuwachs ?: 1.0) else l.kauf?.let { l.ende / it }
        }
        val spx = index("spx")
        val zeilen = s.k.indices.map { i ->
            val x = verhaeltnis[i]
            WertZeile(
                s.k[i], x?.let { if (summe > 0) it / summe else null }, x?.minus(1.0),
                if (x == null || spx == null) null else x - spx, s.p.getOrElse(i) { 0 } / 10.0,
            )
        }
        val letzter = (d.kopf.vergleich["spx"]?.let { reihen[it] }?.lastOrNull() ?: s.k.mapNotNull { reihen[it]?.lastOrNull() }.maxByOrNull { it.first })?.first
        return Laufzeit(Heute(depot, spx, index("msci")), zeilen, Math.floorDiv(letzter ?: 0L, TAG_MS))
    }

    // ------------------------------------------------------------ Comparison series

    // Yahoo ID of the exchange rate series in US dollars per unit of the trading currency, null for US dollars. Pence (GBp, GBX)
    // go via the pound, the series is then only scaled, which has no consequences for returns.
    fun usdPairFor(waehrung: String): String? {
        val w = waehrung.trim()
        if (w.equals("USD", ignoreCase = true) || w.isEmpty()) return null
        if (w == "GBp" || w == "GBX") return "GBPUSD=X"
        return w.uppercase() + "USD=X"
    }

    // series in a foreign currency into US dollars: every point times the last exchange rate up to that day (before the first
    // rate the first one applies). Empty without exchange rates.
    fun toUsdSeries(reihe: List<Pair<Long, Double>>, fx: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        if (fx.isEmpty()) return emptyList()
        var j = 0
        return reihe.map { (t, v) ->
            while (j + 1 < fx.size && fx[j + 1].first <= t) j++
            t to v * fx[j].second
        }
    }

    // series at 100 on the purchase day (last point on that day or before, by UTC days like the candles) until the end. null if
    // it begins only well after the purchase day (toleranz days). At most maxPunkte points, the last one is kept.
    fun normalizeSeries(reihe: List<Pair<Long, Double>>, kaufTag: Long, toleranzTage: Int = 7, maxPunkte: Int = 1200): List<Pair<Long, Double>>? {
        if (reihe.isEmpty()) return null
        val kaufMs = ms(kaufTag)
        var i = reihe.indexOfLast { Math.floorDiv(it.first, TAG_MS) <= kaufTag }
        if (i < 0) {
            if (Math.floorDiv(reihe.first().first, TAG_MS) - kaufTag > toleranzTage) return null
            i = 0
        }
        val basis = reihe[i].second
        if (basis <= 0 || !basis.isFinite()) return null
        val rest = reihe.subList(i + 1, reihe.size)
        if (rest.isEmpty()) return null
        val schritt = maxOf(1, rest.size / maxPunkte)
        val aus = ArrayList<Pair<Long, Double>>()
        aus += kaufMs to 100.0
        rest.forEachIndexed { n, p -> if (n % schritt == 0 || n == rest.size - 1) aus += p.first to p.second / basis * 100.0 }
        return aus
    }

    // return (fraction) of a normalized series at the end
    fun finalReturn(norm: List<Pair<Long, Double>>?): Double? = norm?.lastOrNull()?.second?.let { it / 100.0 - 1.0 }
}
