package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Rule „Zielvolatilitaet“ of the strategy test (0.78): always invested, but with a varying size. The share of the
// portfolio value is target volatility divided by measured volatility of the last n trading days (annualized), at most
// the cap. In a calm market the position is large, in a turbulent one small. The idea follows Moreira and Muir (2017,
// „Volatility-Managed Portfolios“); there a calm market is leveraged, here it stops at 100 %.
// As with all rules the target is set at the daily close, trading is at the open of the next trading day,
// with spread per side and order fee. An adjustment is made only when the share deviates from the target by more than BAND;
// otherwise tiny daily orders would eat up the result.
// Parameters of the rule (StrategieLabor.Regel): a = target volatility in percent per year, b = cap in percent,
// n = trading days of the measurement.
object Zielvolatilitaet {

    const val HANDELSTAGE = 252

    // Gap between share and target from which trading occurs (0.1 = 10 percentage points)
    const val BAND = 0.10

    // Volatility of the last n daily returns up to each day's close, annualized (0.2 = 20 %); null as long as
    // there are fewer than n returns.
    fun fluctuationOf(schluss: List<Double>, n: Int): List<Double?> {
        val aus = ArrayList<Double?>(schluss.size)
        if (n < 2) return schluss.map { null }
        val r = DoubleArray(schluss.size)
        for (i in 1 until schluss.size) r[i] = if (schluss[i - 1] > 0) schluss[i] / schluss[i - 1] - 1.0 else 0.0
        for (i in schluss.indices) {
            if (i < n) { aus += null; continue }
            var summe = 0.0
            for (k in i - n + 1..i) summe += r[k]
            val mittel = summe / n
            var quadrate = 0.0
            for (k in i - n + 1..i) quadrate += (r[k] - mittel) * (r[k] - mittel)
            aus += sqrt(quadrate / (n - 1)) * sqrt(HANDELSTAGE.toDouble())
        }
        return aus
    }

    // Target for the share of the portfolio value (0 to deckel) from target volatility and measured volatility; 0 without a measurement,
    // the cap without volatility.
    fun shareOf(ziel: Double, gemessen: Double?, deckel: Double): Double = when {
        gemessen == null || !gemessen.isFinite() || ziel <= 0 || deckel <= 0 -> 0.0
        gemessen <= 0 -> deckel
        else -> (ziel / gemessen).coerceIn(0.0, deckel)
    }

    // Target after the close of each day
    fun sharesOf(schluss: List<Double>, r: StrategieLabor.Regel): DoubleArray {
        val s = fluctuationOf(schluss, r.n)
        return DoubleArray(schluss.size) { shareOf(r.a / 100.0, s[it], r.b / 100.0) }
    }

    // Plays the rule through in the range von (inclusive) to bis (exclusive) with fresh starting capital. On
    // day i the target from the previous day's close applies. trades counts the orders (purchases and sales), imMarkt is the
    // mean share of the portfolio value at the daily close. There are no hits and trades: the position is never fully
    // closed. With leicht=true verlauf and renditen stay empty.
    fun simulate(
        d: StrategieLabor.Daten, r: StrategieLabor.Regel, von: Int, bis: Int, kosten: StrategieLabor.Kosten,
        start: Double = StrategieLabor.START, leicht: Boolean = false, band: Double = BAND,
    ): StrategieLabor.Ergebnis? {
        if (von < 0 || bis > d.schluss.size || bis - von < 2) return null
        val vorgabe = sharesOf(d.schluss, r)
        var bar = start
        var stueck = 0.0
        var orders = 0
        var summeAnteil = 0.0
        val werte = if (leicht) null else DoubleArray(bis - von)
        val renditen = if (leicht) null else ArrayList<Double>(bis - von)
        var wert = start
        var hoechst = start
        var rueckgang = 0.0
        var vorher = start
        var anzahl = 0
        var mittel = 0.0
        var summeQuadrate = 0.0
        for (i in von until bis) {
            val soll = if (i == 0) vorgabe[0] else vorgabe[i - 1]
            val p = d.openingPrice(i)
            val gesamt = bar + stueck * p
            if (p > 0 && gesamt > 0) {
                val ist = stueck * p / gesamt
                // First purchase and full exit without a band, otherwise only from that gap
                val handeln = abs(soll - ist) > band || (stueck == 0.0 && soll > 0) || (soll == 0.0 && stueck > 0)
                if (handeln) {
                    val betrag = soll * gesamt - stueck * p
                    val brief = Pricing.ask(p, kosten.spreadBps)
                    if (betrag > kosten.gebuehr && brief > 0) {
                        val geld = minOf(betrag, bar)
                        if (geld > kosten.gebuehr) {
                            stueck += (geld - kosten.gebuehr) / brief
                            bar -= geld
                            orders++
                        }
                    } else if (betrag < 0 && stueck > 0) {
                        val ab = minOf(stueck, -betrag / p)
                        bar += ab * Pricing.bid(p, kosten.spreadBps) - kosten.gebuehr
                        stueck -= ab
                        if (stueck < 1e-12) stueck = 0.0
                        orders++
                    }
                }
            }
            wert = bar + stueck * d.schluss[i]
            if (wert > 0) summeAnteil += stueck * d.schluss[i] / wert
            werte?.set(i - von, wert)
            hoechst = max(hoechst, wert)
            if (hoechst > 0) rueckgang = max(rueckgang, 1.0 - wert / hoechst)
            val x = if (vorher > 0) wert / vorher - 1.0 else 0.0
            renditen?.add(x)
            vorher = wert
            anzahl++
            val abstand = x - mittel
            mittel += abstand / anzahl
            summeQuadrate += abstand * (x - mittel)
        }
        val jahre = (d.kerzen[bis - 1].t - d.kerzen[von].t) / (365.25 * 86_400_000.0)
        val renditeJahr = if (jahre < 0.25) null else if (wert <= 0) -1.0 else (wert / start).pow(1.0 / jahre) - 1.0
        val abweichung = if (anzahl > 1) sqrt(summeQuadrate / (anzahl - 1)) else 0.0
        return StrategieLabor.Ergebnis(
            endwert = wert,
            renditeJahr = renditeJahr,
            maxRueckgang = rueckgang,
            trades = orders,
            treffer = null,
            imMarkt = summeAnteil / (bis - von),
            verlauf = if (werte == null) emptyList() else (von until bis).map { d.kerzen[it].t to werte[it - von] },
            renditen = renditen ?: emptyList(),
            sharpe = if (anzahl < 2 || abweichung < 1e-12) 0.0 else mittel / abweichung,
            jahre = jahre,
        )
    }
}
