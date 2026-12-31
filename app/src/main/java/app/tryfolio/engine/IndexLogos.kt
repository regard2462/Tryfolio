package app.tryfolio.engine

// Logos of the indices (since 0.88). Order per index: the symbol of the index itself (Wikidata P154, Wikimedia Commons), otherwise
// the symbol of the index provider or the exchange, otherwise the flag of the country (display in InstrumentAvatar). All files
// are public domain according to Commons (Public domain, text logo, as of 08.12.2026, checked per file against the licence statement of Commons)
// and are loaded at runtime from Commons like the company logos, nothing lies in own repos.
internal object IndexLogos {

    enum class Art { INDEX, ANBIETER, FLAGGE }

    // Commons files (all public domain, the trademark remains property of its owner)
    private const val DAX = "DAX-logo.svg"
    private const val MDAX = "Deutsche Börse MDAX logo.svg"
    private const val SDAX = "SDAX-logo.svg"
    private const val TECDAX = "TecDAX-logo.svg"
    private const val FTSE100 = "FTSE 100 logo.svg"
    private const val FTSE = "FTSE Logo.svg"
    private const val SP500 = "Standard and Poor's 500 logo.svg"
    private const val SPDJI = "S&P Dow Jones Indices logo.svg"
    private const val DOW = "DowJonesIndex.svg"
    private const val NASDAQ = "NASDAQ Logo.svg"
    private const val BOVESPA = "Bovespa.svg"
    private const val IBEX = "Ibex35 logo.svg"
    private const val EURONEXT = "New Euronext logo.svg"
    private const val SIX = "SIX Group logo.svg"
    private const val JPX = "Japan Exchange Group logo.svg"

    class Eintrag(val art: Art, val datei: String?, val land: String)

    private fun i(datei: String, land: String) = Eintrag(Art.INDEX, datei, land)
    private fun a(datei: String, land: String) = Eintrag(Art.ANBIETER, datei, land)
    private fun f(land: String) = Eintrag(Art.FLAGGE, null, land)

    // Symbol (symbol of the price source) to the entry. Land: ISO code for the flag, "EU" for the EU flag, empty for worldwide.
    val TABELLE: Map<String, Eintrag> = mapOf(
        // USA
        "^GSPC" to i(SP500, "US"), "^SPX" to i(SP500, "US"), "^SP500TR" to i(SP500, "US"), "^DJI" to i(DOW, "US"), "^NDX" to i(NASDAQ, "US"),
        "^IXIC" to a(NASDAQ, "US"), "^SOX" to a(NASDAQ, "US"), "^RUT" to f("US"), "^W5000" to f("US"),
        "^VIX" to f("US"), "^VIX1D" to f("US"), "^VIX9D" to f("US"), "^VIX3M" to f("US"), "^VIX6M" to f("US"), "^VIX1Y" to f("US"),
        "^VVIX" to f("US"), "^MOVE" to f("US"), "^TNX" to f("US"), "^IRX" to f("US"),
        // Germany
        "^GDAXI" to i(DAX, "DE"), "^MDAXI" to i(MDAX, "DE"), "^SDAXI" to i(SDAX, "DE"), "^TECDAX" to i(TECDAX, "DE"),
        // Europe
        "^STOXX50E" to f("EU"), "^STOXX" to f("EU"), "^FTSE" to i(FTSE100, "GB"), "^FCHI" to a(EURONEXT, "FR"), "^SSMI" to a(SIX, "CH"),
        "^AEX" to a(EURONEXT, "NL"), "^BFX" to a(EURONEXT, "BE"), "PSI20.LS" to a(EURONEXT, "PT"), "^ISEQ" to a(EURONEXT, "IE"),
        "OBX.OL" to a(EURONEXT, "NO"), "OSEBX.OL" to a(EURONEXT, "NO"), "^ATX" to f("AT"), "^IBEX" to i(IBEX, "ES"),
        "FTSEMIB.MI" to i(FTSE, "IT"), "^OMX" to a(NASDAQ, "SE"), "^OMXS30" to a(NASDAQ, "SE"), "^OMXC25" to a(NASDAQ, "DK"),
        "^OMXH25" to a(NASDAQ, "FI"), "^OMXI15" to a(NASDAQ, "IS"), "^OMXTGI" to a(NASDAQ, "EE"), "^OMXRGI" to a(NASDAQ, "LV"),
        "^OMXVGI" to a(NASDAQ, "LT"), "WIG20.WA" to f("PL"), "FPXAA.PR" to f("CZ"), "^BUX.BD" to f("HU"), "^BET.RO" to f("RO"),
        "GD.AT" to f("GR"), "XU100.IS" to f("TR"),
        // Asia, Pacific
        "^N225" to a(JPX, "JP"), "^HSI" to f("HK"), "^KS11" to f("KR"), "^TWII" to f("TW"), "^STI" to f("SG"), "000001.SS" to f("CN"),
        "^BSESN" to f("IN"), "^NSEI" to f("IN"), "^JKSE" to f("ID"), "^SET.BK" to f("TH"), "^KLSE" to a(FTSE, "MY"),
        "PSEI.PS" to f("PH"), "^VNINDEX.VN" to f("VN"), "^AXJO" to a(SPDJI, "AU"), "^NZ50" to a(SPDJI, "NZ"),
        // Americas
        "^GSPTSE" to a(SPDJI, "CA"), "^MXX" to a(SPDJI, "MX"), "^BVSP" to i(BOVESPA, "BR"),
        // Middle East, Africa, country indices
        "^TA125.TA" to f("IL"), "^TASI.SR" to f("SA"), "^CASE30" to f("EG"), "DFMGI.AE" to f("AE"), "^GNRI.QA" to f("QA"),
        "^BKP.KW" to f("KW"), "^J203.JO" to a(FTSE, "ZA"), "N098.FGI" to a(FTSE, "NA"), "WICHL.FGI" to a(FTSE, "CL"),
        // MSCI: the symbol fills the tile with its blue area and gets cropped, therefore a flag per country, for the world index
        // (no country) the globe symbol
        "^990100-USD-STRD" to f(""), "^737809-COP-STRD" to f("CO"), "^105765-MAD-STRD" to f("MA"),
        "^940000-JOD-STRD" to f("JO"), "^133714-OMR-STRD" to f("OM"),
    )

    fun hasIndexLogo(symbol: String): Boolean = symbol in TABELLE

    // Address of the logo at Commons (as for the company logos via Special:FilePath), null without a logo file
    fun url(symbol: String): String? = TABELLE[symbol]?.datei?.let {
        "https://commons.wikimedia.org/wiki/Special:FilePath/" + java.net.URLEncoder.encode(it.replace(' ', '_'), "UTF-8") + "?width=256"
    }

    // Index without a country (for example MSCI World): instead of a flag the globe symbol is shown
    fun isWorldwide(symbol: String): Boolean = TABELLE[symbol]?.land?.isBlank() == true

    // Country of the flag (empty: no country), null for symbols outside the table
    fun countryOf(symbol: String): String? = TABELLE[symbol]?.land?.takeIf { it.isNotBlank() }
}
