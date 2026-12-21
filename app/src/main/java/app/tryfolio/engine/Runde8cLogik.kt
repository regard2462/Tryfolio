package app.tryfolio.engine

import app.tryfolio.market.Catalog
import kotlin.math.abs

// Pure calculation of the corrections from round 8c (analytics, tools, stock finder).
object Runde8cLogik {

    // Highest credible dividend yield in percent. Everything above comes from dividends in local currency against the
    // price of a depositary receipt in dollars (SK hynix 19.439 %, Vale 54 %) and counts as unknown.
    const val MAX_DIVIDENDE = 40.0

    // Dividend yield in percent for the stock finder: preferably the source's ready-made yield (percent, as on the
    // security page), otherwise that of the last twelve months (fraction). Implausibly high values are dropped (null).
    fun dividendeProzent(trailingAnteil: Double?, renditeProzent: Double?): Double? {
        val fertig = renditeProzent?.takeIf { it.isFinite() && it >= 0.0 }
        val letzte = trailingAnteil?.takeIf { it.isFinite() && it >= 0.0 }?.times(100.0)
        val wert = fertig ?: letzte ?: return null
        return wert.takeIf { it <= MAX_DIVIDENDE }
    }

    // Return on equity in percent from earnings and book value per share as long as the profile is missing. For securities outside the USA
    // (depositary receipts: earnings and book value in a different currency than the price) a value above 40 % counts as unusable.
    fun ekRenditeAusKennzahlen(gewinn: Double?, buchwert: Double?, land: String): Double? {
        if (gewinn == null || buchwert == null || !(buchwert > 0.0)) return null
        val r = gewinn / buchwert * 100.0
        if (!r.isFinite()) return null
        val ausland = land.isNotBlank() && land != "US"
        return if (ausland && abs(r) > 40.0) null else r
    }

    // A company with a home ticker (exchange suffix) and a US ticker enters the list only once: the home listing,
    // or the other one if only it has data. Otherwise SK hynix for instance counts twice in hits and suggested portfolio.
    fun einzelneFirmen(aktien: List<Catalog.Stock>, hatDaten: (String) -> Boolean): List<Catalog.Stock> {
        if (aktien.size < 2) return aktien
        val firmen = GleicheFirma.zusammenfuehren(aktien.map { GleicheFirma.Notierung(it.s, it.n, it.c.ifBlank { null }) })
        val weg = HashSet<String>()
        for (f in firmen) {
            if (f.mitglieder.size < 2) continue
            val m = f.mitglieder.map { aktien[it] }
            if (m.none { '.' in it.s } || m.none { '.' !in it.s }) continue
            val haupt = aktien[f.haupt]
            val reihe = listOf(haupt) + m.filter { it.s != haupt.s }
            val behalten = reihe.firstOrNull { hatDaten(it.s) } ?: haupt
            m.forEach { if (it.s != behalten.s) weg += it.s }
        }
        return if (weg.isEmpty()) aktien else aktien.filter { it.s !in weg }
    }

    // Values of a series at anzahl evenly spaced times between von and bis; per interval the lowest value
    // counts (for drawdown series: the lowest level is not lost in rasterization).
    fun rasterMin(reihe: List<Pair<Long, Double>>, von: Long, bis: Long, anzahl: Int): List<Double> {
        if (reihe.isEmpty() || anzahl < 2) return emptyList()
        var j = 0
        return (0 until anzahl).map { i ->
            val t = von + (bis - von) * i / (anzahl - 1)
            var m = reihe[j].second
            while (j + 1 < reihe.size && reihe[j + 1].first <= t) { j++; m = minOf(m, reihe[j].second) }
            m
        }
    }

    // Replace fixed euro amounts in the text of the strategy test (start 10.000 Euro, 1 Euro per order) with amounts in the display
    // currency; German and English notation. Daily prices stay in euros, the display converts.
    fun euroBetraege(t: String, start: String, order: String): String =
        t.replace("10.000 €", start).replace("€10,000", start)
            .replace("1 € je Order", "$order je Order").replace("€1 per order", "$order per order")
            .replace("Tageskurse in Euro,", "Tageskurse in Euro, angezeigt in deiner Währung,")
            .replace("Daily prices in euros,", "Daily prices in euros, shown in your currency,")

    // Number of places so that an amount in display currency is not rounded to "3 $" (3,29 $).
    fun stellenFuerBetrag(angezeigt: Double): Int = if (abs(angezeigt - Math.round(angezeigt)) < 0.005) 0 else 2

    // Display rounding of a score by which the minimum score also filters (a displayed 70 counts as 70).
    fun punkteAngezeigt(punkte: Double): Double = Math.round(punkte).toDouble()
}
