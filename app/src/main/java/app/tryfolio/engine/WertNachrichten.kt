package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig

// Schlagzeilen zu einem Wert: Wertpapierseite, News-Reiter „Depot“ und das Depot-Widget holen sie ueber dieselbe
// Funktion (Yahoo nach Kuerzel, mit Namen dazu Google News). Hier stehen das Zusammenfuehren und die Staffelung.
object WertNachrichten {
    const val JE_WERT = 20

    // Abrufe, die zugleich laufen duerfen. Je Wert sind es zwei (Yahoo und Google).
    const val GLEICHZEITIG = 4

    // So viele Werte werden zusammen geholt, damit hoechstens GLEICHZEITIG Abrufe laufen.
    fun werteJeGruppe(gleichzeitig: Int = GLEICHZEITIG): Int = (gleichzeitig / 2).coerceAtLeast(1)

    // Neueste zuerst, gleiche Schlagzeile (ohne Gross- und Kleinschreibung) nur einmal; bei Gleichstand bleibt Yahoo.
    // Fehlt die Zeit bei einer Meldung, gilt die der gleichen Schlagzeile aus dem anderen Feed (dann steht die zeitlose Fassung nicht vorn).
    // rang: 0 = handelt von der Firma, groesser = Firma nur am Rand; solche Meldungen stehen hinter den anderen.
    fun <T> zusammen(yahoo: List<T>, google: List<T>, titel: (T) -> String, zeit: (T) -> Long, max: Int = JE_WERT, rang: (T) -> Int = { 0 }): List<T> {
        val alle = yahoo + google
        val besteZeit = HashMap<String, T>()
        for (n in alle) {
            val k = titel(n).trim().lowercase()
            val alt = besteZeit[k]
            if (alt == null || (zeit(alt) <= 0L && zeit(n) > 0L)) besteZeit[k] = n
        }
        val einmalig = alle.map { titel(it).trim().lowercase() }.distinct().map { besteZeit.getValue(it) }
        return einmalig.sortedWith(compareBy<T> { rang(it) }.thenByDescending { zeit(it) }).take(max)
    }

    // Ob eine Meldung den Wert nennt: Titel oder Text enthalten einen der Begriffe (Name ohne Rechtsform, Kuerzel mit "$" vorn,
    // siehe Wichtig.depotBegriffe). Ohne Begriffe gilt jede Meldung als zugehoerig.
    fun bezogen(titel: String, text: String, begriffe: List<String>): Boolean =
        begriffe.isEmpty() || begriffe.any { Wichtig.trifft(titel, it) || Wichtig.trifft(text, it) }

    // ---- [0.86] Firmenbezug bei mehrdeutigen Kurznamen ("Yamato" fuer Yamato Holdings: Anime, Trommelgruppe, Fussballer, Schlachtschiff)

    private val RECHTSFORM_STRIKT = Regex(
        "(?i)[,.]?\\s+(inc|corp|corporation|co|company|ag|se|plc|ltd|limited|n\\.?v|s\\.?a|kgaa|gmbh|class [a-c]|cl [a-c]|adr|etf|ucits)\\.?(?=[\\s,.]|$).*$",
    )

    // Name mit Zusaetzen wie Holdings, Group oder Motors, aber ohne Rechtsform: "Yamato Holdings Co., Ltd." -> "Yamato Holdings"
    fun vollerName(name: String): String =
        name.replace(Regex("\\(.*?\\)"), " ").replace(RECHTSFORM_STRIKT, "").trim().trimEnd(',', '.', ' ')
            .replace(Regex("(?i)^the\\s+"), "").replace(Regex("\\s+"), " ")

    private fun kernname(name: String): String = app.tryfolio.market.Firmenname.bereinigt(name)

    // Ein einzelnes Wort ohne Kuerzel-Gestalt (nicht SAP, BASF, ASML): kann Vorname, Ort, Werk oder Alltagswort sein
    fun mehrdeutigerKurzname(name: String): Boolean {
        val k = kernname(name)
        if (k.isBlank() || k.contains(' ')) return false
        return !(k.length >= 2 && k.all { it.isUpperCase() || it.isDigit() })
    }

    // Suchanfrage an Google News: der volle Name, wenn er mehr sagt als der Kurzname; sonst der Kurzname mit Firmenwoertern dabei
    fun googleAnfrage(name: String, deutsch: Boolean): String {
        val kern = kernname(name)
        if (kern.isBlank()) return ""
        if (!mehrdeutigerKurzname(name)) return "\"" + kern + "\""
        val voll = vollerName(name)
        if (voll.length > kern.length && voll.startsWith(kern, ignoreCase = true)) return "\"" + voll + "\""
        return "\"" + kern + "\" (" + (if (deutsch) "Aktie OR Konzern OR Unternehmen" else "stock OR shares OR company") + ")"
    }

    // Hinweise, dass es um Aktie und Konzern geht; stark: sie entscheiden auch gegen Unterhaltung und Sport im selben Titel
    private val FIRMA_STARK = Regex(
        "(?i)\\b(aktie|aktien|aktionär\\w*|umsatz|gewinn|quartal\\w*|ceo|cfo|konzern\\w*|börse\\w*|kursziel|dividende|stock|shares?|earnings|revenue|nasdaq|nyse|investor\\w*|anleger|analyst\\w*|kurs)\\b",
    )
    private val FIRMA_BREIT = Regex(
        "(?i)\\b(unternehmen|firma|hersteller|chef|vorstand|mitarbeiter\\w*|werk|standort\\w*|kunden|geschäft\\w*|markt|übernahme|rückruf|recall|streik\\w*|klage|lawsuit|deal|prognose|outlook|guidance|stellenabbau|layoffs|corp|corporation|inc|ltd|plc|group|gruppe|ag|se|company|ipo|upgrade|downgrade|ergebnis|results|sales|verkauf|absatz|auftrag|investition\\w*|milliarden|mio|mrd|billion|million|produkt\\w*|logistik|paket\\w*|fusion|merger|acquires?|acquisition|kooperation|partnerschaft|preise?|prices?)\\b",
    )
    private val NICHT_FIRMA = Regex(
        "(?i)\\b(anime|manga|trailer|poster|staffel|episode|folge|konzert\\w*|concert|oper|trommler\\w*|album|song|musical|museum|ausstellung|schlachtschiff\\w*|battleship|kriegsschiff\\w*|weltkrieg|fußball\\w*|fussball\\w*|bundesliga|transfermarkt|spieler\\w*|football|soccer|midfielder|striker|rezept\\w*|recipe|horoskop\\w*|horoscope|samurai|singer|sängerin|schauspieler\\w*|actor|actress|fruit|obst|rainforest|regenwald)\\b",
    )

    // Ob eine Meldung die Firma als Firma betrifft, wenn der Name ein mehrdeutiges Wort ist. Eine Meldung aus der Namenssuche muss den
    // vollen Namen, ein Kuerzel mit Kurszeichen oder das Wort mit Firmenkontext tragen; Unterhaltung, Sport und Kultur ohne starken
    // Firmenhinweis fallen immer weg. Kuerzel und mehrwortige Namen bleiben wie bisher.
    fun firmenmeldung(titel: String, text: String, name: String, symbol: String, ausSuche: Boolean): Boolean {
        if (!mehrdeutigerKurzname(name)) return true
        val t = "$titel $text"
        val stark = FIRMA_STARK.containsMatchIn(t)
        if (NICHT_FIRMA.containsMatchIn(titel) && !stark) return false
        if (!ausSuche) return true
        val kern = kernname(name)
        val voll = vollerName(name)
        if (voll.length > kern.length && Regex("(?i)\\b" + Regex.escape(voll) + "\\b").containsMatchIn(t)) return true
        val begriffe = Wichtig.depotBegriffe(listOf(name), listOf(symbol))
        if (begriffe.any { it.startsWith("$") && Wichtig.trifft(t, it) }) return true
        return begriffe.any { !it.startsWith("$") && Wichtig.trifft(titel, it) } && (stark || FIRMA_BREIT.containsMatchIn(t))
    }

    // Rohstoffe: Der Name ist ein Alltagswort und Teil vieler Firmen und Personen („Leon Gold“, „Cabral Gold“). Eine Meldung gehoert zum
    // Rohstoff, wenn sie ihn nennt (als Wort oder in einem Marktwort wie „Goldpreis“) UND vom Markt spricht (Preis, Kurs, Unze, Futures,
    // Fass, steigt, faellt ...); Meldungen ueber Minen- und Explorationsfirmen, Wein oder Werbung fallen weg. Gilt fuer jeden Rohstoff,
    // der Name kommt aus dem Katalog.
    private val MARKTWORT = Regex(
        "(?i)(preis|price|kurs|notier|unze|ounce|future|rally|rallye|rekord|record|barrel|tonne|bushel|opec|nachfrage|demand|angebot|supply|etf|" +
            "zentralbank|central bank|inflation|zins|dollar|steigt|steigen|faellt|fällt|fallen|sinkt|rises?|falls?|drops?|jumps?|surges?|slips?|gains?|climbs?|" +
            "slides?|sinks?|hoch|tief|crude|spot|bullion)"
    )
    private val FIRMENWORT = Regex("(?i)\\b(mining|resources|explorations?|minerals|winzer\\w*|weingut|winery|vineyard|drill\\w*|stock tips?|penny stock|aktie des tages)\\b")
    private val WORT = Regex("[\\p{L}]+")

    // Endungen, mit denen ein Rohstoffname ein Marktwort bildet: Goldpreis, Goldkurs, Ölpreise, Silberunze, Goldrally
    private val MARKTENDUNG = listOf("preis", "kurs", "notier", "unze", "rally", "rallye", "future", "etf", "nachfrage", "markt", "reserve")

    private fun nennt(text: String, begriff: String): Boolean {
        val b = begriff.lowercase()
        if (b.isBlank()) return false
        if (b.contains(' ')) return text.lowercase().contains(b)
        return WORT.findAll(text).any { m ->
            val w = m.value.lowercase()
            w == b || (w.startsWith(b) && MARKTENDUNG.any { w.substring(b.length).startsWith(it) })
        }
    }

    // Suchbegriffe je Rohstoff in beiden Sprachen (Meldungen stehen oft englisch); unbekannte Kennungen nehmen den Namen
    private val ROHSTOFF_BEGRIFFE = mapOf(
        "GC=F" to listOf("Gold"), "SI=F" to listOf("Silver", "Silber"), "HG=F" to listOf("Copper", "Kupfer"), "PL=F" to listOf("Platinum", "Platin"),
        "PA=F" to listOf("Palladium"), "CL=F" to listOf("Crude", "WTI", "Rohöl", "Öl", "Oil"), "BZ=F" to listOf("Brent", "Rohöl", "Öl", "Oil"),
        "NG=F" to listOf("Natural gas", "Erdgas"), "ZW=F" to listOf("Wheat", "Weizen"), "ZC=F" to listOf("Corn", "Mais"),
        "ZS=F" to listOf("Soybeans", "Sojabohnen", "Soja"), "KC=F" to listOf("Coffee", "Kaffee"), "CC=F" to listOf("Cocoa", "Kakao"),
        "SB=F" to listOf("Sugar", "Zucker"), "CT=F" to listOf("Cotton", "Baumwolle"),
    )

    fun rohstoffBegriffe(symbol: String, name: String): List<String> =
        (ROHSTOFF_BEGRIFFE[symbol.uppercase()].orEmpty() + name.substringBefore('(').trim()).filter { it.isNotBlank() }.distinct()

    fun rohstoffBezogen(titel: String, text: String, begriffe: List<String>): Boolean {
        if (begriffe.isEmpty()) return true
        val t = titel + " " + text
        if (begriffe.none { nennt(t, it) }) return false
        if (FIRMENWORT.containsMatchIn(titel)) return false
        return MARKTWORT.containsMatchIn(t)
    }

    // Feed, aus dem eine Schlagzeile stammt (fuer die Quellenangabe der Liste)
    fun quelle(link: String): String = if ("news.google." in link) "Google News" else "Yahoo Finance"

    // Schlagzeile zum Wert als Eintrag der Nachrichtenseite: fuer den Reiter „Depot“, das Blatt und das Merken.
    fun eintrag(n: MarketApi.NewsItem): Rss.Eintrag = Rss.Eintrag(
        titel = n.title, link = n.link, zeit = n.published, zusammenfassung = n.summary, herausgeber = n.source,
        quelle = quelle(n.link), kategorien = setOf(Rss.Kategorie.UNTERNEHMEN), zusammenfassungGekuerzt = n.summaryGekuerzt,
    )
}
