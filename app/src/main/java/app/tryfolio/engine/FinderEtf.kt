package app.tryfolio.engine

import app.tryfolio.market.Catalog

// Holdings of an ETF as the universe of the stock finder. Pure calculation without network and UI: ID of the universe,
// selection and reset, mapping of the positions onto catalog tickers. Loading the holdings list is in FinderEtfLauf.kt.
object FinderEtf {

    // In the finder the universe is named like a market (code). ETFs carry this prefix before the fund's ticker.
    const val PRAEFIX = "ETF:"

    fun code(symbol: String): String = PRAEFIX + symbol.trim()

    fun isEtf(code: String?): Boolean = code != null && code.startsWith(PRAEFIX) && code.length > PRAEFIX.length

    fun symbolFromCode(code: String?): String? = code?.takeIf { isEtf(it) }?.substring(PRAEFIX.length)

    // selected ETF with the market the chip leads back to.
    data class Etf(val symbol: String, val name: String, val vorher: String)

    // new choice: the market before stays remembered, even when switching from one ETF to another.
    fun pickFrom(aktuell: String, aktuellerEtf: Etf?, symbol: String, name: String): Etf {
        val s = symbol.trim()
        return Etf(s, name.ifBlank { s }, aktuellerEtf?.vorher ?: aktuell.takeUnless { isEtf(it) || it.isBlank() } ?: "ALLE")
    }

    // market after removing the chip.
    fun resetState(e: Etf): String = e.vorher.takeUnless { isEtf(it) || it.isBlank() } ?: "ALLE"

    // a position without valuation: no ticker with metrics found. anteil in percent of the ETF.
    class Fehlt(val name: String, val isin: String, val anteil: Double)

    // aktien: assessable titles (catalog or ticker of a source), shares in percent per ticker, fehlend: titles without ticker,
    // ausKatalog: how many of the aktien are in the catalog.
    class Abbildung(val aktien: List<Catalog.Stock>, val anteile: Map<String, Double>, val fehlend: List<Fehlt>, val ausKatalog: Int) {
        val fehlAnteil: Double get() = fehlend.sumOf { it.anteil }
        val gesamt: Int get() = aktien.size + fehlend.size
    }

    // catalog stock for a ticker; also the spelling with dot or hyphen (BRK-B, BRK.B).
    private fun catalogEntry(katalog: Map<String, Catalog.Stock>, symbol: String): Catalog.Stock? =
        katalog[symbol] ?: katalog[symbol.uppercase()] ?: katalog[symbol.replace('-', '.')] ?: katalog[symbol.replace('.', '-')]

    // country of domicile from the first two characters of an ISIN; empty without a valid ISIN or for collective IDs.
    internal fun countryFromIsin(isin: String): String {
        val a = isin.trim().uppercase()
        if (a.length != 12 || !a[0].isLetter() || !a[1].isLetter()) return ""
        val land = a.take(2)
        return if (land == "XS" || land == "EU" || land == "QS") "" else land
    }

    // Map the positions of an ETF (components of the heatmap, share 0 to 1) onto assessable titles. With a ticker in the catalog the
    // catalog stock applies, with another ticker (resolved from the ISIN) a stock without catalog data, without a ticker the title is in
    // fehlend. Several positions with the same ticker (share classes, dual listings) count with their total share. Ordered by share.
    fun mapHoldings(
        positionen: List<Komponenten.Komponente>,
        katalog: Map<String, Catalog.Stock>,
        waehrung: (String) -> String = { "" },
    ): Abbildung {
        val aktien = LinkedHashMap<String, Catalog.Stock>()
        val anteile = LinkedHashMap<String, Double>()
        val ausKatalog = HashSet<String>()
        val fehlend = LinkedHashMap<String, Fehlt>()
        for (p in positionen.filter { it.anteil.isFinite() && it.anteil > 0 }.sortedByDescending { it.anteil }) {
            val prozent = p.anteil * 100.0
            val symbol = p.symbol.trim()
            if (symbol.isEmpty()) {
                val schluessel = p.isin.ifBlank { p.name.trim().lowercase() }
                val alt = fehlend[schluessel]
                fehlend[schluessel] = Fehlt(alt?.name ?: displayNameOf(p.name), alt?.isin ?: p.isin, (alt?.anteil ?: 0.0) + prozent)
                continue
            }
            val treffer = catalogEntry(katalog, symbol)
            val stock = treffer ?: Catalog.Stock(symbol, displayNameOf(p.name).ifBlank { symbol }, countryFromIsin(p.isin), "", emptyList(), waehrung(symbol))
            val s = stock.s
            if (s !in aktien) aktien[s] = stock
            if (treffer != null) ausKatalog += s
            anteile[s] = (anteile[s] ?: 0.0) + prozent
        }
        return Abbildung(
            aktien.values.sortedByDescending { anteile[it.s] ?: 0.0 }, anteile,
            fehlend.values.sortedByDescending { it.anteil }, ausKatalog.size,
        )
    }

    // legal forms and words in the spelling they have in company names (keys in capitals)
    private val SCHREIBWEISE = mapOf(
        "INC" to "Inc", "CORP" to "Corp", "CO" to "Co", "LTD" to "Ltd", "LLC" to "LLC", "LP" to "LP", "LLP" to "LLP", "PLC" to "PLC",
        "AG" to "AG", "NV" to "NV", "SA" to "SA", "ASA" to "ASA", "SE" to "SE", "AB" to "AB", "OYJ" to "Oyj", "SPA" to "SpA",
        "SAB" to "SAB", "BV" to "BV", "KGAA" to "KGaA", "GMBH" to "GmbH", "SARL" to "SARL", "AS" to "AS", "APS" to "ApS",
        "HLDGS" to "Holdings", "HLDG" to "Holding", "INTL" to "International", "GRP" to "Group", "TECHNOLOGIES" to "Technologies",
        "ADR" to "ADR", "ETF" to "ETF", "USA" to "USA", "UK" to "UK", "US" to "US",
        "OF" to "of", "AND" to "and", "THE" to "the", "FOR" to "for", "DE" to "de", "DEL" to "del", "LA" to "la", "LE" to "le",
        "DU" to "du", "DES" to "des", "VAN" to "van", "VON" to "von", "DER" to "der", "DI" to "di", "EN" to "en", "ET" to "et",
        "NEW" to "New", "OIL" to "Oil", "AIR" to "Air", "ONE" to "One", "SUN" to "Sun", "SEA" to "Sea", "BIG" to "Big", "RED" to "Red",
        "TOP" to "Top", "ALL" to "All", "BAY" to "Bay", "GAS" to "Gas", "ICE" to "Ice", "KEY" to "Key", "LAB" to "Lab", "MAX" to "Max",
        "PRO" to "Pro", "RAY" to "Ray", "SKY" to "Sky", "TEN" to "Ten", "TWO" to "Two", "WEB" to "Web", "ZOO" to "Zoo", "OIL&GAS" to "Oil&Gas",
    )

    // known abbreviations of company names that stay in capitals
    private val KUERZEL = setOf(
        "ASML", "BASF", "HSBC", "TSMC", "IBM", "AMD", "SAP", "BMW", "UBS", "NXP", "ABB", "AIG", "BNP", "CVS", "CME", "ING", "KKR", "NTT",
        "SAIC", "SK", "TJX", "UPS", "VF", "ADP", "AES", "BP", "CBRE", "DTE", "EOG", "FMC", "HCA", "IQVIA", "LKQ", "MSCI", "PNC", "PPG", "PTC",
        "RTX", "TE", "TD", "RBC", "KBC", "OMV", "SGS", "STMICROELECTRONICS", "AXA", "EDP", "ENI", "RWE", "SSE", "ITV", "BT", "WPP",
    )

    // Name of a title for display: the SEC filings (N-PORT) write names in capitals. A name containing at least one
    // lowercase letter stays unchanged (Yahoo, catalog). Otherwise every word gets an initial capital, legal forms
    // their own spelling (Inc, PLC, AG, NV, SA, ASA, GmbH), connecting words lowercase (of, and, de), known abbreviations (IBM, BASF) and
    // words with digits or &, / unchanged. No character is ever removed or added.
    fun displayNameOf(name: String): String {
        val n = name.trim()
        if (n.isEmpty() || n.any { it.isLowerCase() }) return n
        val teile = n.split(' ')
        return teile.mapIndexed { i, wort -> capitalizeWord(wort, i == 0) }.joinToString(" ")
    }

    private fun capitalizeWord(wort: String, erstes: Boolean): String {
        if (wort.isEmpty()) return wort
        // punctuation at the front and back stays, the lookup uses the core ("INC." and "(THE)")
        val von = wort.indexOfFirst { it.isLetterOrDigit() }
        if (von < 0) return wort
        val bis = wort.indexOfLast { it.isLetterOrDigit() } + 1
        val kern = wort.substring(von, bis)
        val schreib = when {
            kern.any { it.isDigit() } || kern.contains('&') || kern.contains('/') -> kern
            kern.contains('-') -> kern.split('-').joinToString("-") { capitalizeNamePart(it, false) }
            else -> capitalizeNamePart(kern, erstes)
        }
        return wort.substring(0, von) + schreib + wort.substring(bis)
    }

    private fun capitalizeNamePart(t: String, erstes: Boolean): String {
        if (t.isEmpty()) return t
        val gross = t.uppercase()
        if (gross in KUERZEL) return gross
        val sonder = SCHREIBWEISE[gross]
        if (sonder != null) return if (erstes && sonder[0].isLowerCase()) sonder.replaceFirstChar { it.uppercase() } else sonder
        // short words without a vowel or with at most two letters are abbreviations (BNP, LG)
        if (gross.length <= 3 && gross.none { it in "AEIOUY" }) return gross
        if (gross.length <= 2) return gross
        // apostrophe: initial capital only at the front (MCDONALD'S becomes Mcdonald's)
        return gross.substring(0, 1) + gross.substring(1).lowercase()
    }

    // whether the positions come from a bond list (bond ETF): then there are no stocks to assess.
    fun isBondsOnly(positionen: List<Komponenten.Komponente>): Boolean = NportBestand.isBondList(positionen.map { it.name })
}
