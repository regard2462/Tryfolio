package app.tryfolio.engine

// Fallback for stocks from Hong Kong without US options [0.76]: the HKEX daily report on stock options (freely available,
// one CSV per trading day). The beginning of the file summarises turnover and open interest by calls and puts per
// underlying. A day's file appears after market close; there is none on weekends and holidays.
object HkexOptionen {

    // Number of calendar days from today that are tried backwards
    const val TAGE = 5

    // Minimum turnover (calls plus puts) from which the distribution is shown
    const val MINDESTUMSATZ = 10L

    private val SYMBOL = Regex("^0*([0-9]{1,5})\\.HK$")

    // Five-digit HKEX stock code for the Yahoo symbol (0700.HK becomes 00700); null for other symbols.
    fun code(yahooSymbol: String): String? {
        val m = SYMBOL.matchEntire(yahooSymbol.uppercase()) ?: return null
        return m.groupValues[1].padStart(5, '0')
    }

    // Address of the daily report, jahr four digits
    fun url(jahr: Int, monat: Int, tag: Int): String {
        fun z(n: Int) = if (n < 10) "0$n" else "$n"
        return "https://www.hkex.com.hk/eng/stat/dmstat/dayrpt/dqe${z(jahr % 100)}${z(monat)}${z(tag)}.csv"
    }

    // Turnover of the day as a pair (calls, puts) from the summary at the start of the file; null if the underlying
    // is missing there or the text is not a summary. The line reads "TCH,TENCENT HOLDINGS LTD,(00700),106948,70399,36549,...".
    fun readFrom(csv: String, code: String): Pair<Long, Long>? {
        val m = Regex("\\(" + code + "\\),([0-9]+),([0-9]+),([0-9]+)").find(csv) ?: return null
        val calls = m.groupValues[2].toLongOrNull() ?: return null
        val puts = m.groupValues[3].toLongOrNull() ?: return null
        return calls to puts
    }
}
