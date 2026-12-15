package app.tryfolio.engine

// Bullen- oder Baerenmarkt je Branche (seit 0.84): dieselbe Regel wie bei den Indizes (Marktphase.phase), angewandt auf
// Branchen-ETFs. USA: die 18 Branchen-ETFs aus Branchentrends. Europa: die iShares-STOXX-Europe-600-Branchen-ETFs
// (Xetra, Yahoo-Endung .DE). Global: iShares-Global-Branchen-ETFs. Japan: NEXT-FUNDS-TOPIX-17-ETFs (Tokio, .T).
// Kanada: iShares-S&P/TSX-Capped-Branchen-ETFs (Toronto, .TO). Alle am 28.11.2026 mit Yahoo geprueft (zehn Jahre
// Tageskurse). Schluessel einer Region steht in REGIONEN; Abruf und Anzeige laufen ueber diese Liste.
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

    // US-Branchen aus den Branchentrends, im selben Aufbau wie Europa
    val USA = Branchentrends.BRANCHEN.map { Eintrag(it.symbol, it.de, it.en) }

    // Welt: iShares Global (USD, NYSE Arca und Nasdaq), Immobilien ueber den iShares Global REIT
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

    // Japan: die 17 Branchen des TOPIX-17 als NEXT-FUNDS-ETFs (Tokio, JPY)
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

    // Kanada: iShares S&P/TSX Capped (Toronto, CAD); Goldminen sind wie in den USA eine eigene Zeile neben den Grundstoffen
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

    // Regionen in Anzeigereihenfolge; der Schluessel ist stabil (Speicher, Abruf, Test)
    data class Region(val schluessel: String, val liste: List<Eintrag>)
    val REGIONEN = listOf(
        Region("global", GLOBAL), Region("usa", USA), Region("europa", EUROPA),
        Region("japan", JAPAN), Region("kanada", KANADA),
    )

    // Phasen fuer eine Liste: Schluessel ist das ETF-Symbol. Sortiert: Baer zuerst, dann Korrektur, dann Bulle,
    // innerhalb der Gruppen nach Abstand zum Hoch aufsteigend (tiefster zuerst).
    fun phasen(liste: List<Eintrag>, kurse: Map<String, List<Pair<Long, Double>>>): List<Marktphase.Phase> =
        sortiert(liste.mapNotNull { e -> kurse[e.symbol]?.let { Marktphase.phase(e.symbol, bereinigt(it)) } })

    // Fehlkurse raus: ein Kurs, der gegen den letzten behaltenen um mehr als das 2,5fache springt (oder unter 40 % faellt)
    // und dabei weniger als ein Fuenftel oder mehr als das Fuenffache des Mittelwerts (Median) der 21 Nachbarkurse
    // betraegt, ist ein Datenfehler (Yahoo lieferte bei 1629.T Ende Maerz 2026 zwei Tage lang 0,57 statt 288) und
    // wuerde sonst einen falschen Baerenmarkt und ein falsches Tief zeigen. Echte Einbrueche (-20 %) bleiben.
    fun bereinigt(kurse: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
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
        phasen.sortedWith(compareBy<Marktphase.Phase> { gruppe(it) }.thenBy { it.vomHoch })

    private fun gruppe(p: Marktphase.Phase) = when {
        p.art == Marktphase.Art.BAER -> 0
        p.korrektur -> 1
        else -> 2
    }

    fun name(liste: List<Eintrag>, symbol: String, englisch: Boolean): String =
        liste.firstOrNull { it.symbol == symbol }?.let { if (englisch) it.en else it.de } ?: symbol
}
