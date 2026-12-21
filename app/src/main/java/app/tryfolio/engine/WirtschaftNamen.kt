package app.tryfolio.engine

// German names of common economic events (the source delivers English labels). Only clearly recognizable
// metrics are translated, every other label stays as the source names it.
object WirtschaftNamen {
    private class Regel(val muster: Regex, val deutsch: String)

    private fun r(m: String, d: String) = Regel(Regex("""\b$m\b""", RegexOption.IGNORE_CASE), d)

    // Order: specific names before general ones ("Core CPI" before "CPI")
    private val REGELN: List<Regel> = listOf(
        r("Average Earnings ex Bonus", "Durchschnittsverdienst ohne Boni"), r("Average Earnings incl Bonus", "Durchschnittsverdienst mit Boni"),
        r("Average Hourly Earnings", "Durchschnittlicher Stundenlohn"), r("Claimant Count Change", "Änderung der Arbeitslosenanträge"),
        r("ZEW Economic Sentiment", "ZEW-Konjunkturerwartungen"), r("Nonfarm Payrolls", "Beschäftigung außerhalb der Landwirtschaft"),
        r("Initial Jobless Claims", "Erstanträge auf Arbeitslosenhilfe"), r("Continuing Jobless Claims", "Fortlaufende Anträge auf Arbeitslosenhilfe"),
        r("Unemployment Rate", "Arbeitslosenquote"), r("Core CPI", "Kernverbraucherpreise (Core CPI)"), r("Core PCE Price Index", "Kern-PCE-Preisindex"),
        r("PCE Price Index", "PCE-Preisindex"), r("Core PPI", "Kernerzeugerpreise (Core PPI)"), r("PPI", "Erzeugerpreise (PPI)"),
        r("CPI", "Verbraucherpreise (CPI)"), r("Inflation Rate", "Inflationsrate"), r("Retail Sales", "Einzelhandelsumsatz"),
        r("GDP Growth Rate", "BIP-Wachstum"), r("GDP", "BIP"), r("Industrial Production", "Industrieproduktion"),
        r("Manufacturing Production", "Industrieproduktion"), r("Trade Balance", "Handelsbilanz"), r("Balance of Trade", "Handelsbilanz"),
        r("Current Account", "Leistungsbilanz"), r("Housing Starts", "Baubeginne"), r("Building Permits", "Baugenehmigungen"),
        r("Existing Home Sales", "Verkäufe bestehender Häuser"), r("New Home Sales", "Neubauverkäufe"), r("Pending Home Sales", "Anstehende Hausverkäufe"),
        r("Durable Goods Orders", "Aufträge für langlebige Güter"), r("Factory Orders", "Auftragseingang der Industrie"),
        r("Consumer Confidence", "Verbrauchervertrauen"), r("Consumer Sentiment", "Verbraucherstimmung"), r("Business Confidence", "Geschäftsklima"),
        r("Manufacturing PMI", "Einkaufsmanagerindex Industrie (PMI)"), r("Services PMI", "Einkaufsmanagerindex Dienstleistungen (PMI)"),
        r("Composite PMI", "Einkaufsmanagerindex gesamt (PMI)"), r("ISM Manufacturing PMI", "ISM-Einkaufsmanagerindex Industrie"),
        r("ISM Services PMI", "ISM-Einkaufsmanagerindex Dienstleistungen"), r("Interest Rate Decision", "Zinsentscheid"),
        r("FOMC Minutes", "Protokoll der Fed-Sitzung (FOMC)"), r("Crude Oil Inventories", "Rohöllagerbestände"),
        r("Michigan Consumer Sentiment", "Verbraucherstimmung Michigan"), r("Wage Growth", "Lohnwachstum"),
    )

    private val SUFFIXE: List<Pair<Regex, String>> = listOf(
        Regex("""\b(MoM|m/m)\b""", RegexOption.IGNORE_CASE) to "zum Vormonat",
        Regex("""\b(YoY|y/y)\b""", RegexOption.IGNORE_CASE) to "zum Vorjahr",
        Regex("""\b(QoQ|q/q)\b""", RegexOption.IGNORE_CASE) to "zum Vorquartal",
        Regex("""\bPrel(iminary)?\b""", RegexOption.IGNORE_CASE) to "vorläufig",
        Regex("""\bFinal\b""", RegexOption.IGNORE_CASE) to "endgültig",
        Regex("""\bFlash\b""", RegexOption.IGNORE_CASE) to "Erstschätzung",
    )

    // German name; unknown names remain unchanged
    fun inGerman(name: String): String {
        val treffer = REGELN.firstOrNull { it.muster.containsMatchIn(name) } ?: return name
        var t = treffer.muster.replace(name, treffer.deutsch)
        for ((m, d) in SUFFIXE) t = m.replace(t, d)
        return t.replace(Regex("\\s+"), " ").trim()
    }
}
