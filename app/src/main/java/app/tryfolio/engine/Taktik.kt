package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Catalog

// Tactical rules in the strategy test (0.78): the signal of a rule on a security other than the traded one, and a
// fallback security that is held instead of cash on „Signal aus“ (signal off). The calculation itself is in StrategieLabor
// (Daten.signal, Daten.ausweich); here the price series are brought onto common trading days.
object Taktik {

    private const val TAG_MS = 86_400_000L

    // The series cut down to the trading days that all have (calendar day in UTC), in chronological order. Per series and
    // day the last candle counts. All results have the same length; index i means the same day in each.
    fun sharedPart(reihen: List<List<Candle>>): List<List<Candle>> {
        if (reihen.isEmpty()) return emptyList()
        val jeTag = reihen.map { r -> HashMap<Long, Candle>(r.size * 2).also { m -> r.forEach { c -> m[c.t.floorDiv(TAG_MS)] = c } } }
        val kleinste = jeTag.minBy { it.size }
        val tage = kleinste.keys.filter { t -> jeTag.all { it.containsKey(t) } }.sorted()
        return jeTag.map { m -> tage.map { m.getValue(it) } }
    }

    // Traded security, signal security and fallback security on common trading days; signal and ausweich null without a choice.
    class Reihen(val handel: List<Candle>, val signal: List<Candle>?, val ausweich: List<Candle>?) {
        // Data for the first n common days (a custom period ends before the last candle).
        fun daten(n: Int = handel.size): StrategieLabor.Daten = StrategieLabor.Daten(
            handel.subList(0, n),
            signal = signal?.let { StrategieLabor.Daten(it.subList(0, n)) },
            ausweich = ausweich?.let { StrategieLabor.Daten(it.subList(0, n)) },
        )
    }

    fun seriesList(handel: List<Candle>, signal: List<Candle>?, ausweich: List<Candle>?): Reihen {
        val g = sharedPart(listOfNotNull(handel, signal, ausweich))
        var i = 1
        return Reihen(g[0], signal?.let { g[i++] }, ausweich?.let { g[i] })
    }

    private fun firstEtfMatch(etfs: List<Catalog.Etf>, art: String, region: String? = null, wort: String? = null): String? =
        etfs.firstOrNull { it.i == art && (region == null || it.r == region) && (wort == null || it.n.contains(wort, ignoreCase = true)) }?.s

    // Suggestions for the fallback security from the catalogue: money market, government bonds Europe and North America,
    // corporate bonds, gold; per group the first entry.
    fun fallbackSuggestions(etfs: List<Catalog.Etf>): List<String> = listOfNotNull(
        firstEtfMatch(etfs, "GELDMARKT"),
        firstEtfMatch(etfs, "STAATSANLEIHEN", "EUROPA"),
        firstEtfMatch(etfs, "STAATSANLEIHEN", "NORDAMERIKA"),
        firstEtfMatch(etfs, "UNTERNEHMENSANLEIHEN"),
        firstEtfMatch(etfs, "ROHSTOFFE", wort = "Gold"),
    ).distinct()

    // Small ETF selection for the rotation: per region the first broad equity ETF, plus government bonds and gold.
    fun rotationSelection(etfs: List<Catalog.Etf>): List<String> = (
        listOf("NORDAMERIKA", "EUROPA", "SCHWELLENLAENDER", "ASIEN_PAZIFIK").mapNotNull { firstEtfMatch(etfs, "SEKTORUEBERGREIFEND", it) } +
            listOfNotNull(firstEtfMatch(etfs, "STAATSANLEIHEN", "EUROPA"), firstEtfMatch(etfs, "ROHSTOFFE", wort = "Gold"))
        ).distinct()

    // Prefill of the rotation: portfolio, then watchlist, without duplicates; with fewer than two securities the ETF selection.
    fun defaultSelection(depot: List<String>, watchlist: List<String>, auswahl: List<String>): List<String> =
        (depot + watchlist).distinct().take(Rotation.MAX_WERTE).takeIf { it.size >= Rotation.MIN_WERTE } ?: auswahl.take(Rotation.MAX_WERTE)
}
