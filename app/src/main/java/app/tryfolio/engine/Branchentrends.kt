package app.tryfolio.engine

import app.tryfolio.data.Candle

// Sector trends via US sector ETFs. US ETFs because there is a liquid one for almost every sector and the
// prices can be fetched freely; for the sector worldwide they are only approximate.
object Branchentrends {

    // Kind of sector for sector rotation: defensive (in demand when investors seek safety), cyclical (moves
    // with the economy), growth (technology, lives on future earnings), commodities, rate-sensitive.
    enum class Art { DEFENSIV, ZYKLISCH, WACHSTUM, ROHSTOFF, ZINS }

    data class Branche(val symbol: String, val de: String, val en: String, val art: Art = Art.ZYKLISCH)

    val BRANCHEN = listOf(
        Branche("XLK", "Technologie", "Technology", Art.WACHSTUM),
        Branche("SMH", "Halbleiter", "Semiconductors", Art.WACHSTUM),
        Branche("IGV", "Software", "Software", Art.WACHSTUM),
        Branche("XLC", "Kommunikation und Medien", "Communication services", Art.WACHSTUM),
        Branche("XLY", "Konsum (zyklisch)", "Consumer discretionary", Art.ZYKLISCH),
        Branche("XLP", "Basiskonsum", "Consumer staples", Art.DEFENSIV),
        Branche("XLV", "Gesundheit", "Health care", Art.DEFENSIV),
        Branche("PPH", "Pharma", "Pharmaceuticals", Art.DEFENSIV),
        Branche("XBI", "Biotechnologie", "Biotechnology", Art.WACHSTUM),
        Branche("IHI", "Medizintechnik", "Medical devices", Art.DEFENSIV),
        Branche("XLF", "Finanzen", "Financials", Art.ZYKLISCH),
        Branche("KBE", "Banken", "Banks", Art.ZYKLISCH),
        Branche("KIE", "Versicherungen", "Insurance", Art.DEFENSIV),
        Branche("XLE", "Öl und Gas", "Oil and gas", Art.ROHSTOFF),
        Branche("ICLN", "Saubere Energie", "Clean energy", Art.ZINS),
        Branche("XLU", "Versorger", "Utilities", Art.DEFENSIV),
        Branche("XLI", "Industrie", "Industrials", Art.ZYKLISCH),
        Branche("ITA", "Rüstung und Luftfahrt", "Aerospace and defense", Art.ZYKLISCH),
        Branche("XME", "Metalle und Bergbau", "Metals and mining", Art.ROHSTOFF),
        Branche("GDX", "Goldminen", "Gold miners", Art.ROHSTOFF),
        Branche("XLRE", "Immobilien", "Real estate", Art.ZINS),
    )

    // Periods in calendar days; 1 means since the second-to-last closing price. The prices reach back one year.
    val ZEITRAEUME = listOf(1, 7, 30, 91, 182, 365)

    private const val TAG = 86_400_000L

    // Change in percent over tage: from the last price that is at least that old to the latest. For one
    // day from the second-to-last to the last price. Null if the prices do not reach back that far.
    fun changeBetween(kurse: List<Candle>, tage: Int): Double? {
        val k = kurse.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        if (k.size < 2) return null
        val ende = k.last()
        val start = if (tage <= 1) k[k.size - 2] else {
            val ziel = ende.t - tage * TAG
            if (k.first().t > ziel + 3 * TAG) return null
            k.lastOrNull { it.t <= ziel } ?: k.first()
        }
        return (ende.close / start.close - 1) * 100
    }

    // Reference price of the change relative to the latest price (start price divided by end price). With it the
    // expanded history computes from the same price as the row's percentage. Null like veraenderung.
    fun benchmarkRatio(kurse: List<Candle>, tage: Int): Double? = changeBetween(kurse, tage)?.let { 1 / (1 + it / 100) }

    // How an amount would have developed in the sector: the price history over tage converted to start, oldest
    // first. Empty if the prices do not reach back that far (see veraenderung).
    fun portfolioOf(kurse: List<Candle>, tage: Int, start: Double = 1000.0): List<Pair<Long, Double>> {
        val k = kurse.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        if (k.size < 2) return emptyList()
        val ende = k.last()
        val ab = if (tage <= 1) k.size - 2 else {
            val ziel = ende.t - tage * TAG
            if (k.first().t > ziel + 3 * TAG) return emptyList()
            k.indexOfLast { it.t <= ziel }.coerceAtLeast(0)
        }
        val basis = k[ab].close
        return k.subList(ab, k.size).map { it.t to it.close / basis * start }
    }

    // Reason for a sector rotation, from the kind of sectors money flows into, and the environment.
    enum class Grund { SICHERHEIT, RISIKOFREUDE, INFLATION, ABSICHERUNG, ZINSSENKUNG, ZINSANSTIEG, UNKLAR }

    // nach: sectors that recently did clearly better than before (money flows in), aus: the clearly weaker ones.
    // staerke: strength per sector (symbol) in the last month against the average of all sectors in percentage points
    data class Rotation(val nach: List<Branche>, val aus: List<Branche>, val grund: Grund, val staerke: Map<String, Double> = emptyMap(), val schnitt: Double = Double.NaN)

    // Sector rotation: per sector the last month's return against the average of all sectors (relative strength) and
    // how much it has improved compared with the two months before. Money flows into the three sectors with the largest
    // improvement and positive strength, and out of the three weakest; below 1.5 percentage points it does not
    // count. vix and zins: change of the VIX (points) and of the yield of ten-year US bonds (percentage points)
    // over one month, null if unknown. Null without enough prices.
    fun computeRotation(kurse: Map<String, List<Candle>>, vix: Double? = null, zins: Double? = null): Rotation? {
        val werte = BRANCHEN.mapNotNull { b ->
            val k = kurse[b.symbol] ?: return@mapNotNull null
            val m1 = changeBetween(k, 30) ?: return@mapNotNull null
            val m3 = changeBetween(k, 91) ?: return@mapNotNull null
            Triple(b, m1, m3)
        }
        if (werte.size < 6) return null
        val s1 = werte.map { it.second }.average()
        val s3 = werte.map { it.third }.average()
        // Relative strength in the last month and improvement over the monthly average of the two months before
        val wechsel = werte.map { (b, m1, m3) ->
            val r1 = m1 - s1
            val r3 = m3 - s3
            Triple(b, r1, r1 - (r3 - r1) / 2)
        }
        val nach = wechsel.filter { it.second > 0 && it.third >= 1.5 }.sortedByDescending { it.third }.take(3).map { it.first }
        val aus = wechsel.filter { it.second < 0 && it.third <= -1.5 }.sortedBy { it.third }.take(3).map { it.first }
        val staerke = wechsel.associate { it.first.symbol to it.second }
        if (nach.isEmpty() && aus.isEmpty()) return Rotation(emptyList(), emptyList(), Grund.UNKLAR, staerke, s1)
        return Rotation(nach, aus, groundFor(nach, aus, vix, zins), staerke, s1)
    }

    // Heuristic for the why: where the money mostly flows to and from, plus VIX and interest rates.
    fun groundFor(nach: List<Branche>, aus: List<Branche>, vix: Double?, zins: Double?): Grund {
        fun shareOf(l: List<Branche>, vararg arten: Art) = if (l.isEmpty()) 0.0 else l.count { it.art in arten }.toDouble() / l.size
        val angst = (vix ?: 0.0) >= 2.0
        val zinsHoch = (zins ?: 0.0) >= 0.2
        val zinsRunter = (zins ?: 0.0) <= -0.2
        return when {
            nach.any { it.symbol == "GDX" } && angst -> Grund.ABSICHERUNG
            shareOf(nach, Art.DEFENSIV) >= 0.5 && shareOf(aus, Art.WACHSTUM, Art.ZYKLISCH, Art.ROHSTOFF) >= 0.5 -> Grund.SICHERHEIT
            shareOf(nach, Art.DEFENSIV) >= 0.5 && angst -> Grund.SICHERHEIT
            shareOf(nach, Art.ROHSTOFF) >= 0.5 -> if (angst) Grund.ABSICHERUNG else Grund.INFLATION
            shareOf(nach, Art.ZINS) >= 0.5 && !zinsHoch -> Grund.ZINSSENKUNG
            shareOf(nach, Art.ZINS, Art.DEFENSIV) >= 0.5 && zinsRunter -> Grund.ZINSSENKUNG
            nach.any { it.symbol == "KBE" || it.symbol == "KIE" } && zinsHoch -> Grund.ZINSANSTIEG
            shareOf(nach, Art.WACHSTUM, Art.ZYKLISCH) >= 0.5 && shareOf(aus, Art.DEFENSIV, Art.ZINS, Art.ROHSTOFF) >= 0.5 -> Grund.RISIKOFREUDE
            shareOf(nach, Art.WACHSTUM, Art.ZYKLISCH) >= 0.67 && !angst -> Grund.RISIKOFREUDE
            else -> Grund.UNKLAR
        }
    }
}
