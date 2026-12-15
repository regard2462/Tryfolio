package app.tryfolio.engine

import app.tryfolio.market.Catalog

// Bestaende eines ETFs als Grundmenge des Aktienfinders. Reine Rechnung ohne Netz und ohne Oberflaeche: Kennung der Grundmenge,
// Auswahl und Zuruecksetzen, Abbildung der Positionen auf Katalogkuerzel. Das Laden der Bestandsliste steht in FinderEtfLauf.kt.
object FinderEtf {

    // Die Grundmenge heisst im Finder wie ein Markt (Code). ETFs tragen dieses Praefix vor dem Kuerzel des Fonds.
    const val PRAEFIX = "ETF:"

    fun code(symbol: String): String = PRAEFIX + symbol.trim()

    fun istEtf(code: String?): Boolean = code != null && code.startsWith(PRAEFIX) && code.length > PRAEFIX.length

    fun symbolVon(code: String?): String? = code?.takeIf { istEtf(it) }?.substring(PRAEFIX.length)

    // Gewaehlter ETF mit dem Markt, zu dem der Chip zurueckfuehrt.
    data class Etf(val symbol: String, val name: String, val vorher: String)

    // Neue Wahl: der Markt davor bleibt gemerkt, auch wenn von einem ETF zu einem anderen gewechselt wird.
    fun waehlen(aktuell: String, aktuellerEtf: Etf?, symbol: String, name: String): Etf {
        val s = symbol.trim()
        return Etf(s, name.ifBlank { s }, aktuellerEtf?.vorher ?: aktuell.takeUnless { istEtf(it) || it.isBlank() } ?: "ALLE")
    }

    // Markt nach dem Entfernen des Chips.
    fun zuruecksetzen(e: Etf): String = e.vorher.takeUnless { istEtf(it) || it.isBlank() } ?: "ALLE"

    // Eine Position ohne Bewertung: kein Kuerzel mit Kennzahlen gefunden. anteil in Prozent des ETFs.
    class Fehlt(val name: String, val isin: String, val anteil: Double)

    // aktien: bewertbare Titel (Katalog oder Kuerzel einer Quelle), anteile in Prozent je Kuerzel, fehlend: Titel ohne Kuerzel,
    // ausKatalog: wie viele der aktien im Katalog stehen.
    class Abbildung(val aktien: List<Catalog.Stock>, val anteile: Map<String, Double>, val fehlend: List<Fehlt>, val ausKatalog: Int) {
        val fehlAnteil: Double get() = fehlend.sumOf { it.anteil }
        val gesamt: Int get() = aktien.size + fehlend.size
    }

    // Katalogaktie zu einem Kuerzel; auch die Schreibweise mit Punkt oder Bindestrich (BRK-B, BRK.B).
    private fun imKatalog(katalog: Map<String, Catalog.Stock>, symbol: String): Catalog.Stock? =
        katalog[symbol] ?: katalog[symbol.uppercase()] ?: katalog[symbol.replace('-', '.')] ?: katalog[symbol.replace('.', '-')]

    // Sitzland aus den ersten zwei Zeichen einer ISIN; leer ohne gueltige ISIN oder bei Sammelkennungen.
    internal fun landAusIsin(isin: String): String {
        val a = isin.trim().uppercase()
        if (a.length != 12 || !a[0].isLetter() || !a[1].isLetter()) return ""
        val land = a.take(2)
        return if (land == "XS" || land == "EU" || land == "QS") "" else land
    }

    // Positionen eines ETFs (Komponenten der Heatmap, Anteil 0 bis 1) auf bewertbare Titel abbilden. Mit Kuerzel im Katalog gilt die
    // Katalogaktie, mit einem anderen Kuerzel (aus der ISIN aufgeloest) eine Aktie ohne Katalogangaben, ohne Kuerzel steht der Titel in
    // fehlend. Mehrere Positionen mit demselben Kuerzel (Gattungen, Doppelnotierungen) zaehlen mit ihrem Gesamtanteil. Reihenfolge nach Anteil.
    fun abbilden(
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
                fehlend[schluessel] = Fehlt(alt?.name ?: anzeigeName(p.name), alt?.isin ?: p.isin, (alt?.anteil ?: 0.0) + prozent)
                continue
            }
            val treffer = imKatalog(katalog, symbol)
            val stock = treffer ?: Catalog.Stock(symbol, anzeigeName(p.name).ifBlank { symbol }, landAusIsin(p.isin), "", emptyList(), waehrung(symbol))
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

    // Rechtsformen und Woerter in der Schreibweise, die sie in Firmennamen haben (Schluessel in Grossbuchstaben)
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

    // Bekannte Kuerzel von Firmennamen, die in Grossbuchstaben bleiben
    private val KUERZEL = setOf(
        "ASML", "BASF", "HSBC", "TSMC", "IBM", "AMD", "SAP", "BMW", "UBS", "NXP", "ABB", "AIG", "BNP", "CVS", "CME", "ING", "KKR", "NTT",
        "SAIC", "SK", "TJX", "UPS", "VF", "ADP", "AES", "BP", "CBRE", "DTE", "EOG", "FMC", "HCA", "IQVIA", "LKQ", "MSCI", "PNC", "PPG", "PTC",
        "RTX", "TE", "TD", "RBC", "KBC", "OMV", "SGS", "STMICROELECTRONICS", "AXA", "EDP", "ENI", "RWE", "SSE", "ITV", "BT", "WPP",
    )

    // Name eines Titels fuer die Anzeige: Die SEC-Meldungen (N-PORT) schreiben Namen in Grossbuchstaben. Ein Name, der mindestens einen
    // Kleinbuchstaben enthaelt, bleibt unveraendert (Yahoo, Katalog). Sonst steht jedes Wort mit grossem Anfangsbuchstaben, Rechtsformen
    // in ihrer Schreibweise (Inc, PLC, AG, NV, SA, ASA, GmbH), Verbindungswoerter klein (of, and, de), bekannte Kuerzel (IBM, BASF) und
    // Woerter mit Ziffern oder &, / unveraendert. Nie ein Zeichen entfernt oder hinzugefuegt.
    fun anzeigeName(name: String): String {
        val n = name.trim()
        if (n.isEmpty() || n.any { it.isLowerCase() }) return n
        val teile = n.split(' ')
        return teile.mapIndexed { i, wort -> wortSchreiben(wort, i == 0) }.joinToString(" ")
    }

    private fun wortSchreiben(wort: String, erstes: Boolean): String {
        if (wort.isEmpty()) return wort
        // Satzzeichen vorn und hinten bleiben, gesucht wird mit dem Kern ("INC." und "(THE)")
        val von = wort.indexOfFirst { it.isLetterOrDigit() }
        if (von < 0) return wort
        val bis = wort.indexOfLast { it.isLetterOrDigit() } + 1
        val kern = wort.substring(von, bis)
        val schreib = when {
            kern.any { it.isDigit() } || kern.contains('&') || kern.contains('/') -> kern
            kern.contains('-') -> kern.split('-').joinToString("-") { teilSchreiben(it, false) }
            else -> teilSchreiben(kern, erstes)
        }
        return wort.substring(0, von) + schreib + wort.substring(bis)
    }

    private fun teilSchreiben(t: String, erstes: Boolean): String {
        if (t.isEmpty()) return t
        val gross = t.uppercase()
        if (gross in KUERZEL) return gross
        val sonder = SCHREIBWEISE[gross]
        if (sonder != null) return if (erstes && sonder[0].isLowerCase()) sonder.replaceFirstChar { it.uppercase() } else sonder
        // Kurze Woerter ohne Vokal oder mit hoechstens zwei Buchstaben sind Kuerzel (BNP, LG)
        if (gross.length <= 3 && gross.none { it in "AEIOUY" }) return gross
        if (gross.length <= 2) return gross
        // Apostroph: Anfangsbuchstabe nur vorn (MCDONALD'S wird Mcdonald's)
        return gross.substring(0, 1) + gross.substring(1).lowercase()
    }

    // Ob die Positionen aus einer Anleihenliste stammen (Anleihen-ETF): dann gibt es keine Aktien zu bewerten.
    fun nurAnleihen(positionen: List<Komponenten.Komponente>): Boolean = NportBestand.anleihenListe(positionen.map { it.name })
}
