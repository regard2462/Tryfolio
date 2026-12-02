package app.tryfolio.engine

// US-Zwilling eines europaeischen ETFs: ein US-Fonds auf denselben oder einen sehr aehnlichen Index. Seine Bestandsliste (N-PORT)
// ersetzt als Naeherung die fehlende Liste des europaeischen Fonds. Zuordnung ueber die ISIN; das Kuerzel gilt nur, wenn keine ISIN
// bekannt ist und die Notierung eine Boersenendung traegt ("VWCE.DE"). Reine Rechnung ohne Netz.
object EtfZwillinge {

    // ticker: US-Kuerzel; gleicherIndex: derselbe Index (Unterschiede nur bei Net- oder Gross-Rendite), sonst ein aehnlicher Index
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
        // Einzelne Laender und Regionen
        Eintrag("IE00B02KXH56", listOf("IJPN"), "EWJ", true),
        Eintrag("IE00BJ5JPG56", listOf("ICHN"), "MCHI", true),
        Eintrag("IE00BZCQB185", listOf("NDIA"), "INDA", true),
        Eintrag("IE00B53L3W79", listOf("CSSX5E", "SXR7"), "FEZ", true),
        Eintrag("IE00B53L4350", listOf("CIND", "SXRU"), "DIA", true),
        Eintrag("IE00B3VVMM84", listOf("VFEM"), "SCHE", true),
        // Aehnlicher Index: Korea mit anderer Begrenzung, Vanguard-Weltindizes mit und ohne Nebenwerte, Europa ohne Nebenwerte,
        // S&P-500-Sektoren mit anderer Begrenzung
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

    // Zwilling zu ISIN oder, ohne ISIN, zum Kuerzel einer Notierung mit Boersenendung; null, wo es keinen gibt
    fun finde(isin: String, symbol: String): Zwilling? {
        val e = if (isin.isNotBlank()) NACH_ISIN[isin.trim().uppercase()]
        else symbol.substringBefore('.', "").takeIf { symbol.contains('.') }?.uppercase()?.let { NACH_KUERZEL[it] }
        return e?.let { Zwilling(it.ticker, it.gleich) }
    }

    // Alle Zeilen der Tabelle (ISIN, US-Kuerzel, gleicher Index), fuer Pruefungen
    internal fun zeilen(): List<Triple<String, String, Boolean>> = TABELLE.map { Triple(it.isin, it.ticker, it.gleich) }
}
