package app.tryfolio.engine

// Fallback for stocks from Japan without US options [0.76]: daily prices of the stock options of the Osaka Exchange (JPX), a
// small CSV with all traded contracts. The link is in a JSON file that the JPX page itself
// reads in. Turnover only; open interest is there only as an Excel file. Japanese stock options are thinly
// traded, many securities stay below the minimum turnover.
object JpxOptionen {

    const val VERZEICHNIS_URL = "https://www.jpx.co.jp/automation/english/markets/derivatives/trading-volume/json/e_derivatives_market_data_eve.json"
    const val SERVER = "https://www.jpx.co.jp"
    const val VERZEICHNIS_MAX = 50_000
    const val DATEI_MAX = 600_000

    private val SYMBOL = Regex("^([0-9]{3}[0-9A-Z])\\.T$")

    // JPX securities code for the Yahoo symbol (7974.T becomes 7974); null for other symbols.
    fun code(yahooSymbol: String): String? = SYMBOL.matchEntire(yahooSymbol.uppercase())?.groupValues?.get(1)

    // Path of the price CSV from the directory; null if none is linked.
    fun filePath(verzeichnis: String): String? =
        Regex("\"File\"\\s*:\\s*\"([^\"]*individual_options_quotes\\.csv)\"").find(verzeichnis)?.groupValues?.get(1)

    private val MUSTER = Regex("^[0-9]+,([0-9]{3}[0-9A-Z]) OOP ([CP])[0-9]+-[0-9]+,")

    // Turnover per securities code as numbers (calls, puts); open interest is 0. The lines read
    // "32414797,7974 OOP C2612-9250,...,total volume,total value,count,date".
    fun readFrom(csv: String): Map<String, OptionsZahlen> {
        val zeilen = csv.lineSequence().iterator()
        if (!zeilen.hasNext()) return emptyMap()
        val kopf = zeilen.next().split(',').map { it.trim().lowercase() }
        val spalte = kopf.indexOf("total volume")
        if (spalte < 0) return emptyMap()
        val summen = HashMap<String, LongArray>()
        for (z in zeilen) {
            val m = MUSTER.find(z) ?: continue
            val v = z.split(',').getOrNull(spalte)?.trim()?.toLongOrNull() ?: continue
            val s = summen.getOrPut(m.groupValues[1]) { LongArray(2) }
            s[if (m.groupValues[2] == "C") 0 else 1] += v
        }
        return summen.mapValues { (_, s) -> OptionsZahlen(s[0], s[1], 0, 0) }
    }
}
