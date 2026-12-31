package app.tryfolio.engine

// US twin of a European ETF: a US fund on the same or a very similar index. Its holdings list (N-PORT)
// replaces, as an approximation, the missing list of the European fund. Matching via the ISIN; the ticker only applies if no ISIN
// is known and the listing carries an exchange suffix ("VWCE.DE"). Pure computation without network.
object EtfZwillinge {

    // ticker: US ticker; gleicherIndex: the same index (differences only in net or gross return), otherwise a similar index
    class Zwilling(val ticker: String, val gleicherIndex: Boolean)

    private class Eintrag(val isin: String, val kuerzel: List<String>, val ticker: String, val gleich: Boolean)

    private val TABELLE = listOf(
        // S&P 500
        Eintrag("IE00B5BMR087", listOf("CSPX", "SXR8"), "IVV", true),
        Eintrag("IE00B3XXRP09", listOf("VUSA"), "VOO", true),
        // MSCI World, Emerging Markets IMI, Emerging Markets, ACWI
        Eintrag("IE00B4L5Y983", listOf("IWDA", "EUNL", "SWDA"), "URTH", true),
        Eintrag("IE00BFY0GT14", listOf("SPPW"), "URTH", true),
        Eintrag("IE00BKM4GZ66", listOf("EIMI"), "IEMG", true),
        Eintrag("IE00B0M63177", listOf("IEEM"), "EEM", true),
        Eintrag("IE00B6R52259", listOf("SSAC", "IUSQ"), "ACWI", true),
        // Nasdaq-100
        Eintrag("IE00B53SZB19", listOf("CNDX", "SXRV"), "QQQ", true),
        Eintrag("IE0032077012", listOf("EQQQ"), "QQQ", true),
        // S&P 500 Equal Weight
        Eintrag("IE00BLNMYC90", listOf("XDEW"), "RSP", true),
        Eintrag("IE000MLMNYS0", listOf("EWSP"), "RSP", true),
        Eintrag("IE00BNGJJT35", listOf("SPEQ"), "RSP", true),
        Eintrag("IE00BM8QRY62", listOf("SPES"), "RSP", true),
        // Russell 2000
        Eintrag("IE00BJ38QD84", listOf("R2US", "ZPRR"), "IWM", true),
        // Individual countries and regions
        Eintrag("IE00B02KXH56", listOf("IJPN"), "EWJ", true),
        Eintrag("IE00BJ5JPG56", listOf("ICHN"), "MCHI", true),
        Eintrag("IE00BZCQB185", listOf("NDIA"), "INDA", true),
        Eintrag("IE00B53L3W79", listOf("CSSX5E", "SXR7"), "FEZ", true),
        Eintrag("IE00B53L4350", listOf("CIND", "SXRU"), "DIA", true),
        Eintrag("IE00B3VVMM84", listOf("VFEM"), "SCHE", true),
        // Similar index: Korea with a different cap, Vanguard world indexes with and without small caps, Europe without small caps,
        // S&P 500 sectors with a different cap
        Eintrag("IE00B0M63391", listOf("IKOR"), "EWY", false),
        Eintrag("IE00B3RBWM25", listOf("VWRL"), "VT", false),
        Eintrag("IE00BK5BQT80", listOf("VWCE"), "VT", false),
        Eintrag("IE00B1YZSC51", listOf("IMEU"), "IEUR", false),
        Eintrag("IE00B3WJKG14", listOf("IUIT"), "XLK", false),
        Eintrag("IE00B43HR379", listOf("IUHC"), "XLV", false),
        Eintrag("IE00B4JNQZ49", listOf("IUFS"), "XLF", false),
        Eintrag("IE00B42NKQ00", listOf("IUES"), "XLE", false),
    )

    private val NACH_ISIN = TABELLE.associateBy { it.isin }
    private val NACH_KUERZEL = TABELLE.flatMap { e -> e.kuerzel.map { it to e } }.toMap()

    // Twin for an ISIN or, without ISIN, for the ticker of a listing with exchange suffix; null where there is none
    fun findMatch(isin: String, symbol: String): Zwilling? {
        val e = if (isin.isNotBlank()) NACH_ISIN[isin.trim().uppercase()]
        else symbol.substringBefore('.', "").takeIf { symbol.contains('.') }?.uppercase()?.let { NACH_KUERZEL[it] }
        return e?.let { Zwilling(it.ticker, it.gleich) }
    }

    // All rows of the table (ISIN, US ticker, same index), for checks
    internal fun linesFor(): List<Triple<String, String, Boolean>> = TABELLE.map { Triple(it.isin, it.ticker, it.gleich) }
}
