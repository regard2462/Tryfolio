package app.tryfolio.engine

// Fallback for stocks without US options [0.76]: stock options on Eurex (Germany, Switzerland and others). The
// product page for the ISIN names the product code, the Eurex snapshot report (text file, once a day with a
// new link) lists volume and open contracts by calls and puts per product. Here it is only read and computed.
object EurexOptionen {

    // Page with the links of the reports (the most recent is at the end)
    const val BERICHTE_SEITE = "https://www.eurex.com/ex-en/data/statistics/snapshot-summary-report"

    // The page is just under 150 KB, the links are in the last third
    const val SEITE_MAX = 300_000

    // The options part of the report is about 90 KB and is at the start
    const val BERICHT_MAX = 220_000

    // Product page for the stock's ISIN; only the start with the description is read.
    fun productUrl(isin: String): String = "https://www.eurex.com/ex-en/markets/productSearch/product!" + isin.filter { it.isLetterOrDigit() }
    const val PRODUKT_MAX = 8_000

    // Code of the standard stock option from the description of the product page ("Trade Nestle (NESN) on Eurex. ... ISIN CH0038863350.").
    // null if the page belongs to another ISIN or names no code.
    fun codeOfProduct(seite: String, isin: String): String? {
        val m = Regex("\\(([A-Z0-9]{2,6})\\) on Eurex[^\"]*?ISIN\\s+([A-Z0-9]{12})").find(seite) ?: return null
        return m.groupValues[1].takeIf { m.groupValues[2] == isin.uppercase() }
    }

    // Address of the most recent report from the reports page; null if none is linked.
    fun reportUrl(seite: String): String? =
        Regex("https://www\\.eurex\\.com/resource/blob/\\d+/[0-9a-f]+/data/sr(\\d{8})\\.txt").findAllSparingly(seite)
            .maxByOrNull { it.groupValues[1] }?.value

    private val ZEILE = Regex("^(\\S+)\\s+\\d+\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+\\d+\\s+\\d+\\s*$", RegexOption.MULTILINE)

    // All products of the options part: code to figures. Empty if the text is not a report.
    fun readFrom(bericht: String): Map<String, OptionsZahlen> {
        val start = bericht.indexOf("per Product (Options)")
        if (start < 0) return emptyMap()
        val ende = bericht.indexOf("SUM OF OPTIONS PRODUCTS", start).let { if (it < 0) bericht.length else it }
        val aus = HashMap<String, OptionsZahlen>()
        for (m in ZEILE.findAllSparingly(bericht.substring(start, ende))) {
            val g = m.groupValues
            aus[g[1]] = OptionsZahlen(g[2].toLong(), g[3].toLong(), g[4].toLong(), g[5].toLong())
        }
        return aus
    }
}
