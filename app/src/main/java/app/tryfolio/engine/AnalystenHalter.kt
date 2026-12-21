package app.tryfolio.engine

import app.tryfolio.market.Halter

// Do the rating houses hold the stock themselves? (5.94) Matching of the analyst houses with the largest
// institutional holders (Halter, up to ten) via the core of the name: legal form and filler words are dropped, a
// few common short names are written out. A house matches if one core starts with the other. The institutions do not report
// the cost basis; therefore the price change since the reporting reference date is shown.
object AnalystenHalter {

    private val KURZ = listOf(
        Regex("\\bbofa\\b") to "bank of america",
        Regex("\\bj\\s?p\\s?morgan\\b") to "jpmorgan",
        Regex("\\bciti\\b") to "citigroup",
        Regex("\\bsocgen\\b") to "societe generale",
    )

    private val FUELL = setOf(
        "inc", "llc", "lp", "llp", "plc", "ag", "sa", "se", "nv", "co", "corp", "corporation", "group", "holdings", "holding",
        "securities", "capital", "markets", "the", "and", "company", "management", "advisors", "advisers", "ltd", "limited",
        "research", "global", "partners",
    )

    fun coreOf(name: String): String {
        var s = name.lowercase().replace(Regex("[.,&'()/-]"), " ").replace(Regex("\\s+"), " ").trim()
        for ((r, ersatz) in KURZ) s = s.replace(r, ersatz)
        return s.split(' ').filter { it.isNotBlank() && it !in FUELL }.joinToString(" ")
    }

    fun fittingOnes(haus: String, halter: List<Halter.Eintrag>): Halter.Eintrag? {
        val a = coreOf(haus)
        if (a.length < 3) return null
        return halter.firstOrNull { h ->
            val b = coreOf(h.name)
            b.length >= 3 && (a == b || b.startsWith("$a ") || a.startsWith("$b "))
        }
    }
}
