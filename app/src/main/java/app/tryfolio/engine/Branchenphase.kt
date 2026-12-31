package app.tryfolio.engine

// Bull or bear market per sector (since 0.84): the same rule as for the indices (Marktphase.phase), applied to
// sector ETFs. USA: the 18 sector ETFs from Branchentrends. Europe: the iShares STOXX Europe 600 sector ETFs
// (Xetra, Yahoo suffix .DE). Global: iShares Global sector ETFs. Japan: NEXT FUNDS TOPIX-17 ETFs (Tokyo, .T).
// Canada: iShares S&P/TSX Capped sector ETFs (Toronto, .TO). All checked with Yahoo on 28.11.2026 (ten years of
// daily prices). The keys of a region are in REGIONEN; fetch and display run over this list.
object Branchenphase {
    data class Eintrag(val symbol: String, val de: String, val en: String)

    val EUROPA = listOf(
        Eintrag("EXV1.DE", "Banken", "Banks"),
        Eintrag("EXV2.DE", "Telekommunikation", "Telecommunications"),
        Eintrag("EXV3.DE", "Technologie", "Technology"),
        Eintrag("EXV4.DE", "Gesundheit", "Health care"),
        Eintrag("EXV5.DE", "Autos und Zulieferer", "Automobiles and parts"),
        Eintrag("EXV6.DE", "Grundstoffe", "Basic resources"),
        Eintrag("EXV7.DE", "Chemie", "Chemicals"),
        Eintrag("EXV8.DE", "Bau und Baustoffe", "Construction and materials"),
        Eintrag("EXV9.DE", "Reisen und Freizeit", "Travel and leisure"),
        Eintrag("EXH1.DE", "Öl und Gas", "Oil and gas"),
        Eintrag("EXH2.DE", "Finanzdienstleister", "Financial services"),
        Eintrag("EXH3.DE", "Nahrungsmittel und Getränke", "Food and beverage"),
        Eintrag("EXH4.DE", "Industriegüter", "Industrial goods and services"),
        Eintrag("EXH5.DE", "Versicherungen", "Insurance"),
        Eintrag("EXH6.DE", "Medien", "Media"),
        Eintrag("EXH7.DE", "Haushalts- und Körperpflege", "Personal and household goods"),
        Eintrag("EXH8.DE", "Einzelhandel", "Retail"),
        Eintrag("EXH9.DE", "Versorger", "Utilities"),
        Eintrag("EXI5.DE", "Immobilien", "Real estate"),
    )

    // US sectors from the sector trends, in the same structure as Europe
    val USA = Branchentrends.BRANCHEN.map { Eintrag(it.symbol, it.de, it.en) }

    // World: iShares Global (USD, NYSE Arca and Nasdaq), real estate via the iShares Global REIT
    val GLOBAL = listOf(
        Eintrag("IXN", "Technologie", "Technology"),
        Eintrag("IXJ", "Gesundheit", "Health care"),
        Eintrag("IXG", "Finanzen", "Financials"),
        Eintrag("IXC", "Öl und Gas", "Oil and gas"),
        Eintrag("IXP", "Kommunikation und Medien", "Communication services"),
        Eintrag("KXI", "Basiskonsum", "Consumer staples"),
        Eintrag("RXI", "Konsum (zyklisch)", "Consumer discretionary"),
        Eintrag("EXI", "Industrie", "Industrials"),
        Eintrag("MXI", "Grundstoffe", "Materials"),
        Eintrag("JXI", "Versorger", "Utilities"),
        Eintrag("REET", "Immobilien", "Real estate"),
    )

    // Japan: the 17 sectors of TOPIX-17 as NEXT FUNDS ETFs (Tokyo, JPY)
    val JAPAN = listOf(
        Eintrag("1617.T", "Nahrungsmittel", "Foods"),
        Eintrag("1618.T", "Energie", "Energy resources"),
        Eintrag("1619.T", "Bau und Baustoffe", "Construction and materials"),
        Eintrag("1620.T", "Rohstoffe und Chemie", "Raw materials and chemicals"),
        Eintrag("1621.T", "Pharma", "Pharmaceuticals"),
        Eintrag("1622.T", "Autos und Transportmittel", "Automobiles and transport equipment"),
        Eintrag("1623.T", "Stahl und Nichteisenmetalle", "Steel and nonferrous metals"),
        Eintrag("1624.T", "Maschinenbau", "Machinery"),
        Eintrag("1625.T", "Elektro und Präzisionsgeräte", "Electric appliances and precision instruments"),
        Eintrag("1626.T", "IT und Dienstleistungen", "IT and services"),
        Eintrag("1627.T", "Strom und Gas", "Electric power and gas"),
        Eintrag("1628.T", "Verkehr und Logistik", "Transportation and logistics"),
        Eintrag("1629.T", "Handelshäuser und Großhandel", "Trading and wholesale"),
        Eintrag("1630.T", "Einzelhandel", "Retail"),
        Eintrag("1631.T", "Banken", "Banks"),
        Eintrag("1632.T", "Finanzen ohne Banken", "Financials excluding banks"),
        Eintrag("1633.T", "Immobilien", "Real estate"),
    )

    // Canada: iShares S&P/TSX Capped (Toronto, CAD); gold mines are, as in the USA, a separate row next to materials
    val KANADA = listOf(
        Eintrag("XEG.TO", "Öl und Gas", "Oil and gas"),
        Eintrag("XFN.TO", "Finanzen", "Financials"),
        Eintrag("XIT.TO", "Technologie", "Technology"),
        Eintrag("XMA.TO", "Grundstoffe", "Materials"),
        Eintrag("XGD.TO", "Goldminen", "Gold miners"),
        Eintrag("XRE.TO", "Immobilien", "Real estate"),
        Eintrag("XUT.TO", "Versorger", "Utilities"),
        Eintrag("XST.TO", "Basiskonsum", "Consumer staples"),
        Eintrag("XHC.TO", "Gesundheit", "Health care"),
    )

    // Regions in display order; the key is stable (storage, fetch, test)
    data class Region(val schluessel: String, val liste: List<Eintrag>)
    val REGIONEN = listOf(
        Region("global", GLOBAL), Region("usa", USA), Region("europa", EUROPA),
        Region("japan", JAPAN), Region("kanada", KANADA),
    )

    // Phases for a list: the key is the ETF symbol. Sorted: bear first, then correction, then bull,
    // within the groups by distance from the high ascending (deepest first).
    fun phasesOf(liste: List<Eintrag>, kurse: Map<String, List<Pair<Long, Double>>>): List<Marktphase.Phase> =
        sortiert(liste.mapNotNull { e -> kurse[e.symbol]?.let { Marktphase.phase(e.symbol, cleaned(it)) } })

    // Bad prices out: a price that jumps by more than 2.5 times against the last kept one (or falls below 40 %)
    // and at the same time is less than a fifth or more than five times the median of the 21 neighboring prices
    // is a data error (at 1629.T at the end of March 2026 Yahoo delivered 0.57 instead of 288 for two days) and
    // would otherwise show a false bear market and a false low. Real crashes (-20 %) remain.
    fun cleaned(kurse: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        if (kurse.size < 3) return kurse
        val aus = ArrayList<Pair<Long, Double>>(kurse.size)
        for ((i, k) in kurse.withIndex()) {
            val vor = aus.lastOrNull()?.second
            if (vor != null && vor > 0 && (k.second / vor > 2.5 || k.second / vor < 0.4)) {
                val fenster = kurse.subList(maxOf(0, i - 10), minOf(kurse.size, i + 11)).map { it.second }.sorted()
                val median = fenster[fenster.size / 2]
                if (median > 0 && (k.second / median < 0.2 || k.second / median > 5.0)) continue
            }
            aus.add(k)
        }
        return aus
    }

    fun sortiert(phasen: List<Marktphase.Phase>): List<Marktphase.Phase> =
        phasen.sortedWith(compareBy<Marktphase.Phase> { groupFor(it) }.thenBy { it.vomHoch })

    private fun groupFor(p: Marktphase.Phase) = when {
        p.art == Marktphase.Art.BAER -> 0
        p.korrektur -> 1
        else -> 2
    }

    fun name(liste: List<Eintrag>, symbol: String, englisch: Boolean): String =
        liste.firstOrNull { it.symbol == symbol }?.let { if (englisch) it.en else it.de } ?: symbol
}
