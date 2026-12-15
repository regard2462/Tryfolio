package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte

// Reine Hilfen fuer den Export einer Aktie (ui/ExportAktie.kt): Namen und Funktionen der Leitung lesbar machen, Nachrichten
// aussortieren, das Boersenkuerzel bei der SEC zu einer auslaendischen Notierung finden, Zeitangaben mit Zeitzone.
object ExportHilfen {

    // ------------------------------------------------------------ Namen

    private val FIRMENWORTE = setOf(
        "inc", "llc", "lp", "llp", "corp", "corporation", "trust", "fund", "funds", "group", "ltd", "limited", "co", "company", "partners",
        "capital", "holdings", "holding", "management", "foundation", "bank", "ag", "se", "plc", "sa", "nv", "gmbh", "investments", "advisors",
    )
    private val NAMENSZUSATZ = setOf("jr", "sr", "ii", "iii", "iv")

    // Die SEC schreibt "Nachname Vorname Mittelname" ("Cook Timothy D"); daraus wird "Timothy D. Cook". Firmen und schon
    // lesbare Namen (Komma, Punkt) bleiben unveraendert.
    fun sekName(roh: String): String {
        if (app.tryfolio.market.Nahestehend.ist(roh)) return app.tryfolio.market.Nahestehend.anzeige(roh)
        val t = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (t.size < 2 || roh.contains(',')) return roh.trim()
        if (t.any { it.lowercase().trim('.') in FIRMENWORTE }) return roh.trim()
        val zusatz = t.last().takeIf { it.lowercase().trim('.') in NAMENSZUSATZ }
        val rest = if (zusatz != null) t.dropLast(1) else t
        if (rest.size < 2) return roh.trim()
        val nach = rest.first()
        val vor = rest.drop(1).joinToString(" ") { if (it.length == 1) "$it." else it }
        fun gross(w: String) = if (w.length > 1 && w == w.uppercase()) w.lowercase().replaceFirstChar { it.uppercase() } else w
        return gross(vor) + " " + gross(nach) + (if (zusatz != null) " " + zusatz.trimEnd('.').replaceFirstChar { it.uppercase() } + "." else "")
    }

    // Einheitliche Schreibweise eines Namens: Grossbuchstaben-Woerter (JEN) mit grossem Anfang, Initialen mit Punkt (F. statt F), Jr und Sr mit Punkt
    fun nameEinheitlich(roh: String): String {
        val roemisch = setOf("II", "III", "IV", "V")
        val teile = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return teile.joinToString(" ") { w ->
            val ohnePunkt = w.trimEnd('.')
            when {
                ohnePunkt.length == 1 && ohnePunkt[0].isLetter() -> ohnePunkt.uppercase() + "."
                ohnePunkt.lowercase() == "jr" || ohnePunkt.lowercase() == "sr" -> ohnePunkt.lowercase().replaceFirstChar { it.uppercase() } + "."
                ohnePunkt in roemisch -> ohnePunkt
                ohnePunkt.length > 1 && ohnePunkt.all { it.isLetter() } && ohnePunkt == ohnePunkt.uppercase() -> ohnePunkt.lowercase().replaceFirstChar { it.uppercase() } + w.substring(ohnePunkt.length)
                else -> w
            }
        }
    }

    // [0.84] Name einer Person in einheitlicher Schreibweise (Arthur D. Levinson, Jen Hsun Huang). Firmen (Rechtsform im Namen), Namen aus
    // einem Wort und Namen komplett in Grossbuchstaben (Kuerzel wie UBS) bleiben unveraendert.
    fun personName(roh: String): String {
        val t = roh.trim()
        val worte = t.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (worte.size < 2) return t
        if (worte.any { it.lowercase().trim('.') in FIRMENWORTE }) return t
        if (worte.all { w -> w.length > 1 && w.filter { it.isLetter() }.let { l -> l.isNotEmpty() && l == l.uppercase() } }) return t
        return nameEinheitlich(t)
    }

    // BaFin und Register anderer Laender schreiben "Nachname, Vorname": daraus wird "Vorname Nachname" wie bei den SEC-Namen; Firmen
    // (Rechtsform im Namen) und Namen ohne genau ein Komma bleiben
    fun nameNormal(roh: String): String {
        val t = roh.trim()
        val teile = t.split(',')
        if (teile.size != 2) return t
        val nach = teile[0].trim()
        val vor = teile[1].trim()
        if (nach.isEmpty() || vor.isEmpty() || nach.contains(' ')) return t
        if (t.split(Regex("[\\s,]+")).any { it.lowercase().trim('.') in FIRMENWORTE }) return t
        return "$vor $nach"
    }

    // Zusatz hinter dem Namen einer Quelle, damit ein Laie weiss, wofuer sie steht (nur wenn der Name allein steht)
    fun quelleKlartext(name: String, de: Boolean): String {
        if (name.contains('(')) return ""
        val k = name.lowercase()
        return when {
            k.startsWith("ucdp") -> if (de) " (Konfliktdaten der Universität Uppsala)" else " (conflict data of Uppsala University)"
            k.startsWith("gleif") -> if (de) " (Register der Rechtsträgerkennungen)" else " (register of legal entity identifiers)"
            k.startsWith("opensanctions") -> if (de) " (Sanktionslisten und Personenregister)" else " (sanctions lists and persons register)"
            else -> ""
        }
    }

    // Lizenzkuerzel mit Bedeutung
    fun lizenzKlartext(lizenz: String, de: Boolean): String {
        val regeln = listOf(
            "CC BY-NC 4.0" to (if (de) "nicht kommerziell, mit Namensnennung" else "non-commercial, with attribution"),
            "CC BY-SA 4.0" to (if (de) "mit Namensnennung, Weitergabe unter gleichen Bedingungen" else "with attribution, share alike"),
            "CC BY 4.0" to (if (de) "mit Namensnennung" else "with attribution"),
        )
        for ((k, v) in regeln) if (lizenz.contains(k) && !lizenz.contains("$k (")) return lizenz.replace(k, "$k ($v)")
        return lizenz
    }

    private class Ersatz(val muster: Regex, val text: String)

    private fun e(wort: String, text: String) = Ersatz(Regex("\\b" + wort + "\\b", RegexOption.IGNORE_CASE), text)

    private val TITEL_DE = listOf(
        e("chief executive officer", "CEO (Vorstandsvorsitz)"), e("chief financial officer", "CFO (Finanzchef)"),
        e("chief operating officer", "COO (Betriebschef)"), e("chief accounting officer", "Leiter Rechnungswesen"),
        e("principal accounting officer", "Leiter Rechnungswesen"), e("chief legal officer", "Chefjurist"), e("general counsel", "Chefjurist"),
        e("chief technology officer", "CTO (Technikchef)"), e("chief compliance officer", "Compliance-Chef"),
        e("executive chairman", "Executive Chair (Vorsitz mit operativer Rolle)"), e("executive chair", "Executive Chair (Vorsitz mit operativer Rolle)"),
        e("chairman of the board", "Vorsitzender des Verwaltungsrats"), e("chair of the board", "Vorsitzender des Verwaltungsrats"),
        e("chairman", "Vorsitzender"), e("senior vice president", "Senior Vice President"), e("svp", "Senior Vice President"),
        e("evp", "Executive Vice President"), e("vp", "Vice President"), e("gc", "Chefjurist"), e("director", "Verwaltungsrat"),
        e("officer", "Führungskraft"), e("and", "und"),
    )
    private val TITEL_EN = listOf(
        e("svp", "Senior Vice President"), e("evp", "Executive Vice President"), e("vp", "Vice President"), e("gc", "General Counsel"),
        e("clo", "Chief Legal Officer"), e("cao", "Chief Accounting Officer"), e("sec", "Secretary"),
    )

    // Funktion in der Sprache des Exports: Abkuerzungen ausgeschrieben, in der deutschen Fassung die gaengigen Titel auf Deutsch
    // [0.84] Hat die Quelle den Titel mitten im Satz abgeschnitten (endet auf "und", "and", "of", Komma), fallen die losen Endwoerter weg
    private val TITEL_VERBINDER = setOf("und", "and", "&", "of", "for", "the", "der", "die", "das", "für", "fuer", "von", "to", "at", "in", "de", "des", "du", "la", "le", "für", "sowie", "or", "oder")

    fun titelOhneAbbruch(roh: String): String {
        var s = roh.trim().trimEnd(',', ';', '-', '/', ' ')
        while (true) {
            val i = s.lastIndexOf(' ')
            val letztes = (if (i < 0) s else s.substring(i + 1)).trim(',', ';').lowercase()
            if (i < 0 || letztes !in TITEL_VERBINDER) break
            s = s.substring(0, i).trimEnd(',', ';', '-', '/', ' ')
        }
        return s
    }

    fun titel(rohText: String, de: Boolean): String {
        val roh = titelOhneAbbruch(rohText)
        // Deutsch wie in den Organigrammen (RollenTitel): Vorstandsvorsitzender, Finanzvorstand, Mitglied des Board
        if (de) return RollenTitel.deutsch(roh)
        var s = roh.trim()
        for (r in if (de) TITEL_DE else TITEL_EN) s = r.muster.replace(s, r.text)
        return s.replace(Regex("\\s+"), " ").trim().trim(',').trim()
    }

    // Namen ohne Doppelte (gleicher Name, gleiche Funktion)
    fun ohneDoppelte(leute: List<Pair<String, String>>): List<Pair<String, String>> =
        leute.distinctBy { it.first.lowercase().filter { c -> c.isLetter() } + "|" + it.second.lowercase() }

    // ------------------------------------------------------------ Nachrichten

    class Meldung(val titel: String, val quelle: String, val ms: Long, val text: String = "")

    class Auswahl(val behalten: List<Meldung>, val gesamt: Int)

    private val KURSSEITE = listOf(
        "aktienkurs", "aktie kurs", "kurs und verlauf", "kurse und charts", "kurse & charts", "stock price", "stock quote", "share price",
        " price chart", "kursdaten", "historische kurse", "realtime", "echtzeit", "kurs aktuell", "aktien kurs", "stock chart", "kurs, chart",
        "aktie |", "aktie - ",
    )
    private val ZUSATZ_ENDE = listOf("...hier anschauen", "... hier anschauen", "hier anschauen", "weiterlesen", "read more")
    private val FIRMENENDEN = setOf(
        "inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "ag", "se", "sa", "nv", "gmbh", "holdings", "holding", "group",
        "the", "de", "class", "a", "b", "c", "vz", "st", "aktie", "stock",
    )

    // Bekannte Marken, unter denen eine Firma in den Meldungen steht
    private val ALIAS = mapOf(
        "alphabet" to listOf("google", "youtube", "waymo"), "meta" to listOf("facebook", "instagram", "whatsapp"),
        "mercedes" to listOf("daimler"), "volkswagen" to listOf("vw", "audi", "porsche", "skoda"), "comcast" to listOf("nbcuniversal"),
    )

    // Firmennamen, die auch etwas anderes bedeuten: Woerter, die eine Meldung als Meldung ueber etwas anderes ausweisen (Michelin ist
    // auch ein Restaurantfuehrer, Apple eine Frucht, Orange eine Farbe). Gilt nur, wenn die Branche der Firma nicht dazu passt.
    private val ANDERE_BEDEUTUNG = mapOf(
        "michelin" to listOf("stern", "sterne", "star", "stars", "restaurant", "restaurants", "guide", "hotel", "hotels", "koch", "köche", "chef", "chefs", "küche", "kulinarik", "gastronomie", "gourmet", "bib", "dining", "culinary", "kulinarisch", "speisekarte", "menü"),
        "apple" to listOf("apfel", "äpfel", "obst", "ernte", "orchard", "cider", "fruit", "pie"),
        "orange" to listOf("frucht", "früchte", "saft", "juice", "fruit"),
    )
    // Branchen, in denen die andere Bedeutung die richtige waere
    private val GASTRO = listOf("restaurant", "hotel", "food", "beverage", "lodging", "leisure")

    private fun worte(t: String): List<String> = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    // Kernwort(e) des Firmennamens ohne Rechtsformen ("Hallador Energy Company" ergibt "hallador energy")
    internal fun kernWorte(name: String): List<String> = worte(name).filter { it !in FIRMENENDEN }

    private fun bereinigt(t: String): String {
        var s = t.trim()
        for (z in ZUSATZ_ENDE) if (s.lowercase().endsWith(z)) s = s.substring(0, s.length - z.length).trim().trimEnd('.', '-', '|', ',').trim()
        return s
    }

    // Eigenresearch einer Bank oder eines Brokers ueber fremde Werte ("Deutsche Bank Research stuft Sanofi auf Kaufen", "Deutsche Bank hebt Kursziel
    // fuer CCEP") gehoert nicht in die Nachrichten der Bank selbst, auch wenn ihr Name im Titel steht. Nur bei Banken und Brokern, und nur, wenn der Titel mit
    // dem Firmennamen als Urheber beginnt oder "<Firma> Research/Analyst" nennt und ein Research-Signal traegt. Eigene Meldungen ("hebt Gewinnziel", "Rating
    // der Bank") bleiben, weil nur Stufungen, Kursziele und Research als Signal zaehlen.
    private val RESEARCH_SIGNAL = Regex(
        "\\b(research|kursziel|kursziele|stuft|belässt|belaesst|price targets?|upgrades|downgrades|initiates coverage|maintains (buy|hold|sell)|top pick|reiterates (buy|hold|sell))\\b",
        RegexOption.IGNORE_CASE,
    )

    fun eigenResearchUeberFremde(titel: String, firma: String, branche: String): Boolean {
        val b = branche.lowercase()
        if (!(Bewertungsblick.bilanzgeschaeft(branche) || b.contains("capital markets") || b.contains("brokerage"))) return false
        val kern = kernWorte(firma).joinToString(" ")
        if (kern.isBlank() || !RESEARCH_SIGNAL.containsMatchIn(titel)) return false
        // Urheber ist die Firma nur, wenn gleich nach ihrem Namen das Research-Wort oder Verb folgt ("Deutsche Bank Research stuft ...", "Deutsche Bank hebt Kursziel
        // fuer ...", auch "Sanofi: Deutsche Bank hebt Kursziel"). "Deutsche Bank: JPMorgan hebt Kursziel" oder "Analysten stufen Deutsche Bank hoch" bleiben.
        val t = worte(titel).joinToString(" ")
        return Regex("(^| )" + Regex.escape(kern) + " (research|analysts?|stuft|belässt|belaesst|hebt|senkt|upgrades|downgrades|initiates|maintains|reiterates|raises|cuts|lowers)( |$)").containsMatchIn(t)
    }

    // Branche fuer die Anzeige: Yahoo fuehrt globale Grossbanken (G-SIB) unter "Banks - Regional" (Deutsche Bank, BNP Paribas, UBS ...). Dort gilt
    // "Banks - Diversified". Alle anderen Angaben bleiben unveraendert.
    private val GSIB = setOf(
        "DBK.DE", "DB", "BNP.PA", "GLE.PA", "ACA.PA", "SAN.MC", "SAN", "INGA.AS", "ING", "UBSG.SW", "UBS", "HSBA.L", "HSBC", "BARC.L", "BCS", "STAN.L",
        "UCG.MI", "JPM", "BAC", "C", "GS", "MS", "WFC", "BK", "STT",
    )

    fun branche(symbol: String, roh: String): String =
        if (symbol.uppercase() in GSIB && roh.equals("Banks - Regional", ignoreCase = true)) "Banks - Diversified" else roh

    // Behalten: Meldungen mit Bezug zur Firma (Name oder Kuerzel im Titel oder Text), keine Kursseiten, keine Doppelten (aehnlicher
    // Titel), nicht aelter als 180 Tage (wenn das Datum bekannt ist), neueste zuerst, hoechstens maxAnzahl.
    fun nachrichten(liste: List<Meldung>, name: String, symbol: String, jetztMs: Long, maxAnzahl: Int = 8, branche: String = ""): Auswahl {
        val kern = kernWorte(name)
        val andere = if (GASTRO.any { branche.lowercase().contains(it) }) emptyList() else kern.firstNotNullOfOrNull { ANDERE_BEDEUTUNG[it] }.orEmpty()
        val ticker = symbol.substringBefore('.').lowercase().filter { it.isLetterOrDigit() }.takeIf { it.length >= 3 && it.any { c -> c.isLetter() } }
        val erstes = kern.firstOrNull()
        fun bezug(m: Meldung): Boolean {
            val w = (worte(m.titel) + worte(m.text)).toSet()
            // Meldung ueber etwas anderes unter demselben Namen (Restaurantfuehrer, Frucht) zaehlt nicht
            if (andere.isNotEmpty() && worte(m.titel).any { it in andere }) return false
            if (kern.isNotEmpty() && kern.all { it in w }) return true
            if (kern.size >= 2 && erstes != null && erstes.length >= 5 && erstes in w) return true
            if (kern.size == 1 && kern[0] in w) return true
            if (erstes != null && ALIAS[erstes]?.any { it in w } == true) return true
            return ticker != null && ticker in w
        }
        fun kursseite(m: Meldung): Boolean {
            val l = m.titel.lowercase()
            if (KURSSEITE.any { l.contains(it) }) return true
            // Titel ist nur der Name mit "Aktie" oder dem Kuerzel
            val rest = worte(m.titel).filter { it !in kern && it !in FIRMENENDEN && it != ticker }
            return rest.isEmpty()
        }
        val sortiert = liste.sortedByDescending { it.ms }
        val aus = ArrayList<Meldung>()
        val gesehen = ArrayList<Set<String>>()
        for (m0 in sortiert) {
            val m = Meldung(bereinigt(m0.titel), m0.quelle, m0.ms, m0.text)
            // [0.82] Werbung, Memes und von der Quelle gekuerzte Titel kommen nicht in den Bericht (NachrichtenRegeln)
            if (m.titel.isBlank() || kursseite(m) || !bezug(m) || !NachrichtenRegeln.brauchbar(m.titel) || eigenResearchUeberFremde(m.titel, name, branche)) continue
            if (m.ms > 0L && jetztMs - m.ms > 180L * 86_400_000L) continue
            val w = worte(m.titel).toSet()
            if (gesehen.any { a -> a.isNotEmpty() && w.isNotEmpty() && a.intersect(w).size.toDouble() / a.union(w).size >= 0.55 }) continue
            gesehen += w
            aus += m
            if (aus.size >= maxOf(maxAnzahl, 40)) break
        }
        // Zahlenmeldungen (Quartal, Ergebnis, Ausblick) bekommen bis zu drei Plaetze, den Rest fuellen die neuesten
        return Auswahl(NachrichtenRegeln.auswaehlen(aus, maxAnzahl, jetztMs), liste.size)
    }

    // ------------------------------------------------------------ Rechenweg des Ertragswerts

    // Satz zum Ertragswert ohne Wachstum: Gewinn je Aktie durch Kapitalkosten (Prozent) ergibt eine Basis, der Rest zum Wert je Aktie ist Kasse minus
    // Finanzschulden je Aktie (negativ: Schulden ueber der Kasse). null ohne gueltige Kapitalkosten.
    fun ertragswertRechnung(gewinnJeAktie: Double, kapitalkosten: Double, wert: Double, waehrung: String, de: Boolean): String? {
        if (!(kapitalkosten > 0.0) || !gewinnJeAktie.isFinite() || !wert.isFinite()) return null
        val basis = gewinnJeAktie / (kapitalkosten / 100.0)
        val rest = wert - basis
        fun geld(x: Double) = ExportFormat.preis(x, de) + " " + waehrung
        return ExportTexte.text(
            de, if (rest >= 0.0) "modelle.epvPlus" else "modelle.epvMinus",
            listOf(geld(gewinnJeAktie), ExportFormat.prozent(kapitalkosten, 0, de), geld(basis), geld(kotlin.math.abs(rest)), geld(wert)),
        )
    }

    // Zeitbezug von Buchwert und KBV: Die Graham-Zahl rechnet mit dem Buchwert je Aktie des letzten Geschaeftsjahrs, das KBV des Anbieters
    // gehoert zu einem anderen Stand. Weichen beide um mehr als 10 % ab, nennt der Bericht das; sonst null.
    internal fun buchwertHinweis(buchwert: Double?, kurs: Double?, kbv: Double?, jahr: String?, waehrung: String, de: Boolean): String? {
        if (buchwert == null || kurs == null || kbv == null || !(buchwert > 0.0) || !(kurs > 0.0) || !(kbv > 0.0)) return null
        val impl = kurs / kbv
        if (!impl.isFinite() || kotlin.math.abs(impl / buchwert - 1.0) < 0.10) return null
        fun geld(x: Double) = ExportFormat.preis(x, de) + " " + waehrung
        return ExportTexte.text(de, "modelle.buchwertZeit", listOf(geld(buchwert), jahr.orEmpty(), ExportFormat.zahl(kbv, 1, de) + "\u00D7", geld(impl)))
    }

    // ------------------------------------------------------------ Fuehrungswechsel in Schlagzeilen

    private val WECHSEL_DIREKT = listOf(
        "\\bex-?(chef|ceo|vorstandschef|konzernchef|vorstandsvorsitzende[rn]?)\\b",
        "\\bformer (ceo|chief executive|chairman|cfo)\\b",
        "\\bneue[rn]? (ceo|chef|vorstandschef|konzernchef|finanzvorstand|vorstandsvorsitzende[rn]?)\\b",
        "\\bnew (ceo|chief executive|cfo)\\b",
        "\\b(names|named|appoints|appointed|hires|hired|picks|picked) (a |an |the )?(new )?(ceo|chief executive|cfo)\\b",
        "\\b(interim|acting) (ceo|chief executive)\\b",
        "\\b(übergangs|interims)-?(ceo|chef|vorstandschef)\\b",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val WECHSEL_AMT = Regex("\\b(ceo|chief executive|cfo|vorstandschefs?|vorstandsvorsitzende[rn]?|konzernchefs?|firmenchefs?|finanzvorstands?|firmengründer|gründer|founder|co-?founder)\\b", RegexOption.IGNORE_CASE)
    private val WECHSEL_WORT = Regex(
        "\\b(resign\\w*|steps? down|stepped down|quits?|retire\\w*|depart\\w*|exits?|ousted|ousts?|fired|sacked|removed|dismissed|replaced|forced out|pushed out|" +
            "successor|succession|rücktritt|rauswurf|abgang|abberufen\\w*|abgesetzt|entlassen|entlassung|nachfolger\\w*|tritt zurück|verlässt)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Ob eine Schlagzeile einen Wechsel an der Spitze meldet (Ruecktritt, Abgang, Ex-Chef, neuer Chef). Erweitert die Muster der Fuehrungsthemen der
    // Waage (BullBear.Thema.PERSONAL) um Ex-Chef und neuer Chef; Stellenabbau zaehlt dort getrennt als BullBear.Thema.STELLENABBAU.
    fun fuehrungswechsel(titel: String): Boolean =
        WECHSEL_DIREKT.any { it.containsMatchIn(titel) } || (WECHSEL_AMT.containsMatchIn(titel) && WECHSEL_WORT.containsMatchIn(titel))

    // ------------------------------------------------------------ SEC-Kuerzel einer auslaendischen Notierung

    private fun firmenKern(name: String): String = kernWorte(name).joinToString(" ")

    // Kuerzel, unter dem die SEC-Meldungen die Firma fuehren: das eigene, wenn es Meldungen dazu gibt, sonst bei einer US-ISIN und
    // einer Notierung mit Suffix (H7H.F, UBER.WA) das Kuerzel des Emittenten mit gleichem Namen. Sonst das eigene.
    fun sekKuerzel(symbol: String, isin: String, name: String, emittenten: List<Pair<String, String>>): String {
        if (emittenten.any { it.first.equals(symbol, true) }) return symbol
        if (!isin.startsWith("US") || !symbol.contains('.')) return symbol
        val kern = firmenKern(name)
        if (kern.isBlank()) return symbol
        return emittenten.firstOrNull { firmenKern(it.second) == kern }?.first ?: symbol
    }

    // ------------------------------------------------------------ Zeit

    // "UTC+1", "UTC", "UTC+5:30" aus dem Versatz in Sekunden
    fun zone(versatzSekunden: Int): String {
        if (versatzSekunden == 0) return "UTC"
        val vz = if (versatzSekunden > 0) "+" else "-"
        val a = kotlin.math.abs(versatzSekunden)
        val h = a / 3600
        val m = (a % 3600) / 60
        return "UTC" + vz + h + (if (m != 0) ":" + m.toString().padStart(2, '0') else "")
    }
}
