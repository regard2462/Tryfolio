package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.exp
import kotlin.math.ln

// [0912] Crash-Test: Bewegung einer Position in einer historischen Krise mit Rangfolge der Quellen.
// 1. Eigener Kurs, wenn die Reihe die Krise abdeckt (Gesamtrendite).
// 2. Branchenersatz: der Sektor-ETF der Branche, wenn der Wert damals noch nicht notiert war und der ETF die Krise abdeckt.
//    Die Sektor-ETFs der Select Sector SPDR gibt es seit Ende 1998 (Immobilien seit 2015, Kommunikation seit 2018). Ob sie
//    eine Krise abdecken, entscheidet allein die Reihe (windowReturn), nicht eine Annahme.
// 3. Schaetzung: Beta zum S&P 500 hoch Marktbewegung.
// Jede Bewegung nennt ihre Art, damit die Anzeige den Ersatz kennzeichnen kann. Reine Rechnung ohne Netz.
object KrisenErsatz {

    enum class Art { EIGEN, BRANCHE, BETA }

    class Bewegung(val bewegung: Double, val art: Art, val ersatz: String? = null)

    // Sektorname (Yahoo, englisch, klein geschrieben) -> Sektor-ETF
    private val SEKTOR_ETF = mapOf(
        "technology" to "XLK",
        "financial services" to "XLF", "financial" to "XLF", "financials" to "XLF",
        "healthcare" to "XLV", "health care" to "XLV",
        "consumer cyclical" to "XLY", "consumer discretionary" to "XLY",
        "communication services" to "XLC", "communications" to "XLC",
        "industrials" to "XLI",
        "consumer defensive" to "XLP", "consumer staples" to "XLP",
        "energy" to "XLE",
        "utilities" to "XLU",
        "real estate" to "XLRE",
        "basic materials" to "XLB", "materials" to "XLB",
    )

    fun sektorEtf(sektor: String?): String? = sektor?.trim()?.lowercase()?.let { SEKTOR_ETF[it] }

    // Alle Sektor-ETFs, die als Ersatz in Frage kommen
    val ETFS: Set<String> = SEKTOR_ETF.values.toSet()

    fun eigen(symbol: String, crash: PortfolioTools.Crash, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>): Double? =
        PortfolioTools.windowReturn(daily[symbol].orEmpty(), crash.from, crash.to)
            ?: PortfolioTools.windowReturn(long[symbol].orEmpty(), crash.from, crash.to)

    // Fehlt dem Wert der eigene Kurs in mindestens einer der Krisen? Nur dann lohnt die Suche nach der Branche.
    fun hatLuecke(symbol: String, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>): Boolean =
        PortfolioTools.CRASHES.any { eigen(symbol, it, daily, long) == null }

    fun bewegung(
        symbol: String, crash: PortfolioTools.Crash, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>,
        etf: String?, refMove: Double, beta: Double,
    ): Bewegung {
        eigen(symbol, crash, daily, long)?.let { return Bewegung(it, Art.EIGEN) }
        if (etf != null && etf != symbol) eigen(etf, crash, daily, long)?.let { return Bewegung(it, Art.BRANCHE, etf) }
        val b = beta.coerceIn(0.0, 3.0)
        return Bewegung(exp(b * ln(1.0 + refMove)) - 1.0, Art.BETA)
    }
}
