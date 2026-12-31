package app.tryfolio.engine

import app.tryfolio.market.Firmenname
import app.tryfolio.market.Wichtig

// [0.86] Relation of a headline to the company on the security page: reports that only concern a sister company with the same name start
// (name plus another word of another known company), place and event names (name plus Arena, Garden, Stadion),
// quote pages without news and advertising are dropped. Reports in which the company only appears marginally (title without name,
// roundup report with several companies) move down in the list. All of this applies to every company, the names come from the catalog.
object NewsBezug {

    // Additional companies the catalog does not always list: name extensions of known groups
    private val BEKANNT_ZUSATZ = listOf(
        "Siemens Energy", "Siemens Healthineers", "Siemens Gamesa", "Siemens Mobility", "Siemens Financial Services",
        "Daimler Truck", "Daimler Buses", "Toyota Industries", "Toyota Tsusho", "Toyota Motor Credit", "Bayer CropScience",
        "Porsche SE", "Porsche Automobil", "Apple Hospitality", "Meta Materials", "Samsung Biologics", "Samsung SDI", "Tata Steel", "Tata Motors",
    )

    private val ORT = Regex("^[\\s-]+(?:Arena|Garden|Stadion|Stadium|Dome|Halle|Center|Centre|Cup|Theater|Theatre)(?![\\p{L}\\d])")

    private val KURSSEITE = listOf(
        Regex("(?i)\\(\\s*(?:WKN[\\s:]*)?[A-Z0-9]{5,12}\\s*\\)\\s*[-–|:]\\s*(?:aktien)?(?:kurs|chart|realtime|quote|stock price)"),
        Regex("(?i)\\b(?:aktie|stock|shares?)\\b.*[-–|]\\s*(?:aktueller\\s+)?(?:aktien)?(?:kurs|kursverlauf|chart|realtime[- ]?kurs|quote)(?:\\s+[\\p{L}.&]+){0,3}\\s*$"),
        Regex("(?i)[-–|]\\s*(?:stock|share) (?:price|quote)s?\\b.{0,40}$"),
    )

    private val WERBUNG = Regex(
        "(?i)gratis[- ]?aktie|aktie geschenkt|aktie gratis|free (?:stock|share)s?\\b|sign[- ]?up bonus|welcome bonus|promo ?code|depotwechsel|" +
            "neukunden\\w*[^|]{0,60}(?:depot|broker|bank|prämie|bonus|gratis|geschenk)|(?:depot|broker|bank|prämie|bonus|gratis|geschenk)[^|]{0,60}neukunden",
    )

    private fun termRegex(b: String) = Regex("(?<![\\p{L}\\d])" + b.trim().split(Regex("\\s+")).joinToString("[\\s-]+") { Regex.escape(it) } + "(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)

    private fun ownNames(eigene: List<String>) = eigene.filter { !it.startsWith("$") && it.length >= 3 }

    // Names of other companies that begin with one of the own names and are longer (catalog plus additional list)
    fun nameExtensions(eigene: List<String>, bekannt: Iterable<String>): List<String> {
        val namen = ownNames(eigene)
        if (namen.isEmpty()) return emptyList()
        val eigeneKlein = namen.map { it.lowercase() }.toSet()
        val aus = LinkedHashSet<String>()
        for (roh in bekannt.asSequence() + BEKANNT_ZUSATZ.asSequence()) {
            val e = Firmenname.cleaned(roh).trim()
            val el = e.lowercase()
            if (el in eigeneKlein) continue
            for (n in namen) {
                val nl = n.lowercase()
                if (el.length > nl.length + 1 && el.startsWith(nl) && (el[nl.length] == ' ' || el[nl.length] == '-')) { aus += e; break }
            }
        }
        return aus.sortedByDescending { it.length }
    }

    // Whether the text names the company only as part of a sister company or place name, never alone
    internal fun hasOnlyForeignMentions(text: String, eigene: List<String>, erweiterungen: List<String>): Boolean {
        val namen = ownNames(eigene)
        if (namen.isEmpty()) return false
        var rest = text
        for (e in erweiterungen) rest = termRegex(e).replace(rest, " ")
        var gesamt = 0
        var allein = 0
        for (n in namen) {
            for (m in termRegex(n).findAll(text)) gesamt++
            for (m in termRegex(n).findAll(rest)) {
                if (!ORT.containsMatchIn(rest.substring(m.range.last + 1))) allein++
            }
        }
        return gesamt > 0 && allein == 0
    }

    fun isQuotePage(titel: String): Boolean = KURSSEITE.any { it.containsMatchIn(titel.trim()) }

    fun advertisingDisclaimer(titel: String): Boolean = WERBUNG.containsMatchIn(titel)

    // Exclude a report: quote page, advertising, only sister company or place name. erw: erweiterungen(...) computed once per security.
    fun shouldExclude(titel: String, text: String, eigene: List<String>, erw: List<String>): Boolean {
        if (isQuotePage(titel) || advertisingDisclaimer(titel)) return true
        val namen = ownNames(eigene)
        if (namen.isEmpty()) return false
        val imTitel = namen.any { termRegex(it).containsMatchIn(titel) }
        return hasOnlyForeignMentions(if (imTitel) titel else text, eigene, erw)
    }

    // "Nordlicht | Sternwerk | Quellgut: ..." names several companies in one report
    fun isRoundupHeadline(titel: String): Boolean = Regex("\\s\\|\\s").findAll(titel).count() >= 2

    // 0 = report is about the company, 1 = company appears only marginally (title without name, roundup report)
    fun rankOf(titel: String, eigene: List<String>): Int {
        if (isRoundupHeadline(titel)) return 1
        val namen = eigene.filter { it.length >= 3 }
        if (namen.isEmpty()) return 0
        return if (namen.any { Wichtig.isWordMatch(titel, it) }) 0 else 1
    }
}
