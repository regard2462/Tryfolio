package app.tryfolio.engine

import app.tryfolio.market.Firmenname
import app.tryfolio.market.Wichtig

// [0.86] Bezug einer Schlagzeile zur Firma auf der Wertpapierseite: Meldungen, die nur eine Schwesterfirma mit gleichem Namensanfang
// betreffen (Name plus weiteres Wort einer anderen bekannten Firma), Orts- und Veranstaltungsnamen (Name plus Arena, Garden, Stadion),
// Kursseiten ohne Nachricht und Werbung fallen weg. Meldungen, in denen die Firma nur am Rand vorkommt (Titel ohne Namen,
// Sammelmeldung mit mehreren Firmen), rutschen in der Liste nach unten. Alles gilt fuer jede Firma, die Namen kommen aus dem Katalog.
object NewsBezug {

    // Zusaetzliche Firmen, die der Katalog nicht immer fuehrt: Namenserweiterungen bekannter Konzerne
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

    private fun begriffRegex(b: String) = Regex("(?<![\\p{L}\\d])" + b.trim().split(Regex("\\s+")).joinToString("[\\s-]+") { Regex.escape(it) } + "(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)

    private fun eigeneNamen(eigene: List<String>) = eigene.filter { !it.startsWith("$") && it.length >= 3 }

    // Namen anderer Firmen, die mit einem der eigenen Namen beginnen und laenger sind (Katalog plus Zusatzliste)
    fun erweiterungen(eigene: List<String>, bekannt: Iterable<String>): List<String> {
        val namen = eigeneNamen(eigene)
        if (namen.isEmpty()) return emptyList()
        val eigeneKlein = namen.map { it.lowercase() }.toSet()
        val aus = LinkedHashSet<String>()
        for (roh in bekannt.asSequence() + BEKANNT_ZUSATZ.asSequence()) {
            val e = Firmenname.bereinigt(roh).trim()
            val el = e.lowercase()
            if (el in eigeneKlein) continue
            for (n in namen) {
                val nl = n.lowercase()
                if (el.length > nl.length + 1 && el.startsWith(nl) && (el[nl.length] == ' ' || el[nl.length] == '-')) { aus += e; break }
            }
        }
        return aus.sortedByDescending { it.length }
    }

    // Ob der Text die Firma nur als Teil einer Schwesterfirma oder eines Ortsnamens nennt, nie allein
    internal fun nurFremdeVorkommen(text: String, eigene: List<String>, erweiterungen: List<String>): Boolean {
        val namen = eigeneNamen(eigene)
        if (namen.isEmpty()) return false
        var rest = text
        for (e in erweiterungen) rest = begriffRegex(e).replace(rest, " ")
        var gesamt = 0
        var allein = 0
        for (n in namen) {
            for (m in begriffRegex(n).findAll(text)) gesamt++
            for (m in begriffRegex(n).findAll(rest)) {
                if (!ORT.containsMatchIn(rest.substring(m.range.last + 1))) allein++
            }
        }
        return gesamt > 0 && allein == 0
    }

    fun kursseite(titel: String): Boolean = KURSSEITE.any { it.containsMatchIn(titel.trim()) }

    fun werbung(titel: String): Boolean = WERBUNG.containsMatchIn(titel)

    // Meldung ausschliessen: Kursseite, Werbung, nur Schwesterfirma oder Ortsname. erw: erweiterungen(...) einmal je Wert gerechnet.
    fun ausschliessen(titel: String, text: String, eigene: List<String>, erw: List<String>): Boolean {
        if (kursseite(titel) || werbung(titel)) return true
        val namen = eigeneNamen(eigene)
        if (namen.isEmpty()) return false
        val imTitel = namen.any { begriffRegex(it).containsMatchIn(titel) }
        return nurFremdeVorkommen(if (imTitel) titel else text, eigene, erw)
    }

    // "Nordlicht | Sternwerk | Quellgut: ..." nennt mehrere Firmen in einer Meldung
    fun sammelmeldung(titel: String): Boolean = Regex("\\s\\|\\s").findAll(titel).count() >= 2

    // 0 = Meldung handelt von der Firma, 1 = Firma kommt nur am Rand vor (Titel ohne Namen, Sammelmeldung)
    fun rang(titel: String, eigene: List<String>): Int {
        if (sammelmeldung(titel)) return 1
        val namen = eigene.filter { it.length >= 3 }
        if (namen.isEmpty()) return 0
        return if (namen.any { Wichtig.trifft(titel, it) }) 0 else 1
    }
}
