package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft

// Common reader for the EU-wide standard form under Art. 19 MAR (since 5.91): sections 1 to 4 with name,
// function, issuer, LEI, instrument and identifier, type of transaction, prices and volumes, totals, date and place.
// The labels come in English, German, Italian, Czech, Hungarian, Danish or bilingual. The
// text comes from PDFs (PdfText.linesByPosition, table cells separated by tabs) or from HTML. Besides that
// the short form of the Nordic and Baltic announcements („Name: …“, „Transaction date: …“, „Volume: …; Unit
// price: …“). Purchase and sale only count without plan, option, allotment or gift; everything else is Sonstiges.
object MarFormular {
    // Filing that the form comes from: identifier, link, day of publication and values for missing fields.
    data class Meldung(val id: String, val link: String = "", val publiziert: String = "", val firma: String = "", val isin: String = "", val code: String = "")

    // Lines of a PDF filing by position; if position yields nothing, the text in stream order.
    fun pdfLines(pdf: ByteArray): List<String> = PdfText.linesByPosition(pdf).ifEmpty { PdfText.linesFor(pdf) }

    // Visible text of a page as lines, table cells of one row separated by tabs.
    fun htmlToLines(html: String): List<String> {
        var s = html.replace(Regex("(?is)<(script|style|head)\\b.*?</\\1>"), " ")
        s = s.replace(Regex("(?i)</t[dh]\\s*>"), "\t")
        s = s.replace(Regex("(?i)<(br|/p|/tr|/div|/li|/h\\d|/table)\\b[^>]*>"), "\n")
        s = InsiderQuellen.entitiesOf(s.replace(Regex("<[^>]+>"), " "))
        return s.split('\n').map { z ->
            z.split('\t').map { it.replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\t")
        }.filter { it.isNotEmpty() }
    }

    // Is the text a form under Art. 19 MAR (template or short form)?
    fun isMarForm(zeilen: List<String>): Boolean = isAbbreviated(zeilen) || zeilen.count { z -> FELDER.any { (f, r) -> f in setOf("ABS1", "ABS4", "ART", "PREISE", "DATUM") && r.containsMatchIn(withoutFieldMarker(z.substringBefore('\t'))) } } >= 3

    // Transactions of all forms in the text.
    fun readFrom(zeilen: List<String>, m: Meldung): List<Geschaeft> = runCatching { if (isAbbreviated(zeilen)) isShortForm(zeilen, m) else templateOf(zeilen, m) }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Words

    // Label as a pattern that tolerates stray spaces between letters („Na me“, „Aggreg ated“).
    private fun patternOf(vararg texte: String): Regex = Regex("^(?:" + texte.joinToString("|") { t ->
        t.map { c -> if (c == ' ') "\\s*" else Regex.escape(c.toString()) + "\\s?" }.joinToString("")
    } + ")(?:\\s?\\(?\\d{1,2}\\)?(?![\\d.,/-]))?(?![\\p{L}])", RegexOption.IGNORE_CASE)

    // Sections and fields of the template in the order of checking (longer labels first).
    private val FELDER: List<Pair<String, Regex>> = listOf(
        "ABS1" to patternOf("details of the person discharging", "details of the pdmr", "details of pdmr", "dati relativi alla persona", "angaben zu den personen", "angaben zu der person",
            "a vezetői feladatokat ellátó", "vezetői feladatokat ellátó", "údaje o osobě", "oplysninger om personen",
            "informacija apie vadovaujamas pareigas", "ziņas par personu", "informācija par personu", "upplýsingar um einstaklinginn", "coordonnées de la personne"),
        "ABS2" to patternOf("reason for the notification", "reason for notification", "motivo della notifica", "grund der meldung", "az értesítés indoka", "důvod oznámení", "årsag til underretningen", "pranešimo priežastis", "paziņojuma iemesls", "paziņojums iemesls", "ástæða tilkynningar", "motif de la notification"),
        "ABS3" to patternOf("details of the issuer", "dati relativi all'emittente", "angaben zum emittenten", "a kibocsátóra", "údaje o emitentovi", "oplysninger om udstederen", "oplysninger om udsteder",
            "informacija apie emitentą", "ziņas par emitentu", "informācija par emitentu", "upplýsingar um útgefanda", "coordonnées de l'émetteur", "coordonnées de l’émetteur"),
        "ABS4" to patternOf("details of the transaction(s)", "details of the transactions", "details of the transaction", "dati relativi all'operazione", "angaben zum geschäft", "angaben zu den geschäften",
            "az ügylet(ek) részletei", "az ügyletek részletei", "údaje o obchodu", "údaje o obchodech", "údaje o transakci", "oplysninger om transaktionen", "oplysninger om transaktion",
            "išsami informacija apie sandorį", "ziņas par darījumu", "upplýsingar um viðskiptin", "détails de la transaction", "détail de la transaction"),
        "BESCHREIBUNG" to patternOf("description of the financial instrument", "description of the financial", "description of the instrument", "description of the", "descrizione dello strumento",
            "beschreibung des finanzinstruments", "beschreibung des finanzinstrument", "a pénzügyi eszköz leírása", "pénzügyi eszköz leírása", "popis finančního nástroje", "beskrivelse af det finansielle instrument", "beskrivelse af",
            "finansinės priemonės rūšis", "finansinės priemonės aprašymas", "finanšu instrumenta apraksts", "lýsing á fjármálagerningnum", "description de l'instrument financier", "description de l’instrument financier"),
        "KENNUNG" to patternOf("identification code", "codice di identificazione", "kennung", "azonosító kód", "identifikační kód", "identifikationskode", "isin-code", "isin code", "identifikavimo kodas", "identifikācijas kods", "auðkenniskóði", "code d'identification", "code d’identification"),
        "ART" to patternOf("nature of the transaction", "nature of transaction", "natura dell'operazione", "art des geschäfts", "art des geschäftes", "az ügylet jellege", "povaha obchodu", "povaha transakce",
            "transaktionens art", "arten af transaktionen", "nature of the", "sandorio pobūdis", "darījuma raksturojums", "eðli viðskiptanna", "nature de la transaction"),
        "PREISE" to patternOf("price(s) and volume(s)", "price(s) and volume", "price(s) and volumes", "prices and volumes", "price and volume", "prezzo/i e volume/i", "prezzo/i e volume", "preis(e) und volumen",
            "ár(ak) és volumen(ek)", "cena (ceny) a objem (objemy)", "cena (ceny) a objem", "pris(er) og mængde(r)", "pris(er) og volumen", "price(s) and", "prices and",
            "kaina ir apimtis", "cena(-as) un apjoms(-i)", "cena (-as) un apjoms (-i)", "verð og magn", "prix et volume(s)", "prix et volume", "prix et volumes"),
        "SUMME" to patternOf("aggregated information", "aggregate information", "aggregated", "informazioni aggregate", "aggregierte informationen", "összesített információ", "souhrnné informace", "aggregerede oplysninger",
            "apibendrinta informacija", "apkopota informācija", "apkopotā informācija", "verð - samanteknar upplýsingar", "samanlagt magn", "informations agrégées"),
        "DATUM" to patternOf("date of the transaction", "date of transaction", "data dell'operazione", "datum des geschäfts", "az ügylet dátuma", "datum obchodu", "datum transakce", "dato for transaktionen", "date of the", "sandorio data", "darījuma datums", "viðskiptadagur", "date de la transaction"),
        "ORT" to patternOf("place of the transaction", "place of transaction", "luogo dell'operazione", "ort des geschäfts", "az ügylet helye", "místo obchodu", "místo transakce", "sted for transaktionen", "place of the", "sandorio vieta", "darījuma vieta", "staður viðskiptanna", "lieu de la transaction"),
        "MELDUNG" to patternOf("initial notification", "notifica iniziale", "erstmeldung", "első értesítés", "první oznámení", "første underretning", "pirminis pranešimas", "sākotnējais paziņojums", "upphafleg tilkynning", "notification initiale"),
        "POSITION" to patternOf("position", "posizione", "pozíció", "stellung", "funkce", "postavení", "stilling", "pareigos", "amats", "staða", "fonction / poste", "fonction/poste", "fonction"),
        "LEI" to patternOf("lei", "auðkenni lögaðila"),
        "NACHNAME" to patternOf("cognome/last name", "cognome", "last name", "surname", "family name", "nachname", "příjmení", "efternavn"),
        "NAME" to patternOf("nome/first name", "first name", "full name", "name", "nome", "név", "jméno", "navn", "vorname", "pavadinimas", "vardas", "vārds, uzvārds", "vārds,uzvārds", "nosaukums", "nafn útgefanda", "nafn", "nom", "denominazione"),
    )

    // Words that labels consist of; a piece made only of such words is no value.
    private val VOKABEL = ("transaction transactions transaktion transaktionen instrument instruments type of the financial identification code nature price prices volume volumes " +
        "aggregated aggregate information date place amendment initial notification details person discharging managerial responsibilities status " +
        "position issuer name description and average total la il lo del dei al alla nosaukums uzvārds vārds statuss amats statusas titill tipo di dello strumento finanziario natura operazione prezzo prezzi volumi aggregate informazioni data luogo " +
        "codice identificazione descrizione per i e a modifica notifica iniziale posizione qualifica nome first last emittente " +
        "art des geschäfts preis preise volumen ort datum kennung beschreibung finanzinstruments " +
        "ár ak árak és volumen ek összesített információ az ügylet jellege dátuma helye pénzügyi eszköz leírása eszköz típusa azonosító kód " +
        "cena ceny objem objemy povaha obchodu datum místo popis nástroje souhrnné informace " +
        "pris priser mængde mængder s an by surname isin units operation qualifica occupata denominazione fisiche giuridiche persone persona for natural legal persons " +
        "le che esercitano esercita funzioni funzione amministrazione controllo o direzione strettamente associate associata indicare riguarda una se applicabile " +
        "nominativo ruolo reason motivo della notifica").split(' ').filter { it.isNotEmpty() }.toSet()

    // Enumerations before a label („a)“, „4.“, „c)8“, „—“) and footnote digits before text; numbers like
    // „10.3786“ or „2026-10-21“ stay.
    private fun withoutFieldMarker(s: String): String =
        s.trim().replace(app.tryfolio.engine.Muster.re("^(?:(?:[a-hA-H]\\s?\\)|\\(?[a-hA-H]\\)|\\d{1,2}\\s?[.)](?!\\d)|\\d(?=\\s|$)|\\d{1,2}(?=\\s+\\p{L})|[-—–•·]+(?=\\s|\\p{L}|$))\\s*)+"), "").trim()

    private val KURZ = setOf("per", "le", "o", "e", "i", "a", "di", "an", "by", "s", "che", "se", "una", "for", "and", "the", "of", "ak", "ek", "az", "és")

    // Rest after a label without leading label words, punctuation and footnote digits
    // („/ Identification codeIT0003132476“ becomes „IT0003132476“, „Qualifica/Position - Status(1) - CFO“ becomes „CFO“).
    private fun withoutLabel(rest: String): String {
        // Wording of the company Novo Nordisk: „Name of the Board member/Executive/Associated Person“
        var t = rest.trim().replace(Regex("(?i)^of the board member\\s*/\\s*executive\\s*/\\s*associated(?:\\s+person)?"), "").trim()
        while (true) {
            val m = app.tryfolio.engine.Muster.re("^(?:[/:;,.()\\[\\]\\-–—•]+|\\(?\\d{1,2}\\)?(?![\\d.,/-])|\\(s\\)|([\\p{L}]+))\\s*").find(t) ?: break
            val wort = m.groupValues[1]
            if (wort.isNotEmpty()) {
                // A value glued to a label word („codeIT0003132476“): only split off the word
                val klein = wort.lowercase()
                val vokabel = VOKABEL.firstOrNull { klein.startsWith(it) && it.length >= 3 && (klein == it || t.length > it.length && t[it.length].isUpperCase()) }
                // Short words („Per“, „Le“, „di“) only before a further label word, otherwise they could belong to the name
                val naechstes = t.substring(m.range.last + 1).substringBefore(' ').lowercase().trim { !it.isLetter() }
                if (klein in VOKABEL && (klein !in KURZ || (naechstes in VOKABEL && naechstes !in KURZ))) { t = t.substring(m.range.last + 1); continue }
                if (vokabel != null) { t = t.substring(vokabel.length); continue }
                break
            }
            if (m.value.isEmpty()) break
            t = t.substring(m.range.last + 1)
        }
        return t.trim()
    }

    private fun isVocabularyOnly(s: String): Boolean {
        val w = s.lowercase().replace(Regex("\\(\\d+\\)|\\(s\\)|\\(e\\)|/i\\b|\\(er\\)|\\(ek\\)|\\(ak\\)"), " ").split(app.tryfolio.engine.Muster.re("[^\\p{L}]+")).filter { it.isNotEmpty() }
        if (w.isEmpty()) return !Regex("\\d").containsMatchIn(s) && !Regex("(?i)n/?a").containsMatchIn(s)
        if (Regex("\\d{3}|\\d[.,]\\d").containsMatchIn(s)) return false
        return w.all { it in VOKABEL }
    }

    // ------------------------------------------------------------ Template

    private class Feld(val art: String, val zeile: Int) {
        val werte = ArrayList<Pair<Int, String>>()   // Line and piece
        val roh = StringBuilder()                     // Label and values (for the order of the columns)
        fun text() = werte.joinToString(" ") { it.second }.replace(Regex("\\s+"), " ").trim()
        fun linesFor(): List<List<String>> = werte.groupBy { it.first }.toSortedMap().values.map { l -> l.map { it.second } }
    }

    // Fields in the order of the text; values of a field are all pieces up to the next label.
    private fun fieldsOf(zeilen: List<String>): List<Feld> {
        val aus = ArrayList<Feld>()
        var akt: Feld? = null
        for ((i, z) in zeilen.withIndex()) {
            for (stueckRoh in z.split('\t')) {
                val stueck = stueckRoh.trim()
                if (stueck.isEmpty()) continue
                val ohne = withoutFieldMarker(stueck)
                if (ohne.isEmpty()) continue
                val treffer = FELDER.firstNotNullOfOrNull { (f, r) -> r.find(ohne)?.let { f to it } }
                // A label only counts at the start of a piece; its rest („Identification codeIT0003132476“) is a value
                if (treffer != null && !(treffer.first in setOf("NAME", "POSITION", "LEI", "NACHNAME") && akt?.art == treffer.first && akt.werte.isEmpty() && akt.zeile == i)) {
                    val f = Feld(treffer.first, i)
                    aus += f
                    akt = f
                    f.roh.append(ohne).append(' ')
                    val rest = withoutLabel(ohne.substring(treffer.second.range.last + 1))
                    if (rest.isNotEmpty() && !isVocabularyOnly(rest)) f.werte += i to rest
                    continue
                }
                val f = akt ?: continue
                f.roh.append(stueck).append(' ')
                if (!isVocabularyOnly(ohne)) f.werte += i to stueck.replace(Regex("^\\(\\d\\)\\s*"), "")
            }
        }
        // Centered values are sometimes one line above their label: an empty field takes the
        // last value of the previous field if it is in the line directly before and the previous field still has others
        for (k in 1 until aus.size) {
            val f = aus[k]
            val vor = aus[k - 1]
            val text = setOf("NAME", "POSITION", "LEI", "BESCHREIBUNG", "KENNUNG", "ART", "DATUM", "ORT")
            if (f.werte.isEmpty() && f.art in text && vor.art in text && vor.werte.map { it.first }.distinct().size >= 2 && vor.werte.last().first in (f.zeile - 1)..f.zeile)
                f.werte += vor.werte.removeAt(vor.werte.lastIndex)
        }
        return aus
    }

    private val LEI_FORM = Regex("[A-Z0-9]{18}[0-9]{2}")
    private val TAUSENDER_LUECKE = Regex("(\\d) ([.,]\\d{3})(?![\\d.,])")

    // Remains of the label „Name of the Board member/Executive/Associated Person“ wrapped over two lines (Novo
    // Nordisk): „of the Board“ before the name and „member/Executive/Associated Person“ after it
    private val NAME_BEZEICHNUNG_REST = Regex("(?i)^of the board\\b|\\bmember\\s*/\\s*executive\\s*/\\s*associated(?:\\s+person)?\\b")

    // Statement about the type of transaction in the text („Sale of shares“, „Purchase of shares“).
    private val NATUR_IM_TEXT = Regex("(?i)\\b(?:sale|disposal|purchase|acquisition|exercise|grant|allotment|subscription|gift|transfer)\\b[ \\p{L}-]{0,40}")

    // Start of a function statement in the value of the name field („Martin Holst Lange Executive Vice President, R&D“).
    private val ROLLE_IM_NAMEN = Regex("\\s(?=(?:Executive Vice|Senior Vice|Vice President|Chief |Chair|Board |Member of|President\\b|Director\\b|CEO\\b|CFO\\b|CSO\\b|COO\\b|CTO\\b|EVP\\b|SVP\\b))")

    private class Block {
        var beschreibung = ""; var kennung = ""; var art = ""; var datum = ""; var ort = ""
        var preise: Feld? = null
        val summen = ArrayList<Feld>()
        var text = StringBuilder()
    }

    private fun templateOf(zeilen: List<String>, m: Meldung): List<Geschaeft> {
        // Close up spaces before a thousands group from PDF splitting („22 ,000“) again
        val felder = fieldsOf(zeilen.map { it.replace(Char(0xA0), ' ').replace(TAUSENDER_LUECKE, "$1$2") })
        // Forms: every section 1 after a section 4 (or a name after transaction details) starts a new one
        val formulare = ArrayList<MutableList<Feld>>()
        var gesehen4 = false
        for (f in felder) {
            val neu = formulare.isEmpty() || (f.art == "ABS1" && gesehen4) || (f.art == "NAME" && gesehen4 && formulare.last().none { it.art == "ABS1" } && formulare.last().any { it.art == "DATUM" })
            if (neu) { formulare += mutableListOf<Feld>(); gesehen4 = false }
            if (f.art in setOf("ABS4", "ART", "PREISE", "DATUM")) gesehen4 = true
            formulare.last() += f
        }
        val aus = ArrayList<Geschaeft>()
        for (form in formulare) aus += formOf(form, m)
        return aus
    }

    private fun formOf(form: List<Feld>, m: Meldung): List<Geschaeft> {
        // Section of a field: the last seen section header; without a header the order of the fields counts
        var abschnitt = 1
        var person = ""; var nachname = ""; var funktion = ""; var emittent = ""; var grund = ""
        val bloecke = ArrayList<Block>()
        fun block(): Block = bloecke.lastOrNull() ?: Block().also { bloecke += it }
        for (f in form) {
            when (f.art) {
                "ABS1" -> abschnitt = 1
                "ABS2" -> { abschnitt = 2; grund = f.text() }
                "ABS3" -> abschnitt = 3
                "ABS4" -> { abschnitt = 4; if (bloecke.isEmpty() || bloecke.last().art.isNotEmpty() || bloecke.last().datum.isNotEmpty()) bloecke += Block() }
                "NAME" -> {
                    val t = NAME_BEZEICHNUNG_REST.replace(f.text(), " ").replace(Regex("\\s+"), " ").trim()
                    // A value like an LEI belongs to the line below (offset columns), not to the name
                    // Without a word starting with a capital it is a remainder of the label („of the“ from „Name of the Board member“)
                    if (t.isEmpty() || LEI_FORM.matches(t) || !app.tryfolio.engine.Muster.re("(^|\\s)\\p{Lu}").containsMatchIn(t)) Unit
                    else if (abschnitt <= 2 && person.isEmpty()) person = t
                    else if (abschnitt == 3 || (person.isNotEmpty() && emittent.isEmpty() && abschnitt != 2)) { if (emittent.isEmpty()) emittent = t; abschnitt = 3 }
                }
                "NACHNAME" -> if (abschnitt <= 2 && nachname.isEmpty()) nachname = f.text()
                "POSITION" -> { if (funktion.isEmpty()) funktion = f.text(); abschnitt = maxOf(abschnitt, 2) }
                "LEI" -> abschnitt = maxOf(abschnitt, 3)
                "BESCHREIBUNG" -> {
                    abschnitt = 4
                    if (bloecke.isEmpty() || bloecke.last().art.isNotEmpty()) bloecke += Block()
                    block().beschreibung = f.text()
                }
                "KENNUNG" -> { abschnitt = 4; if (block().kennung.isEmpty()) block().kennung = f.text() }
                "ART" -> { abschnitt = 4; if (block().art.isNotEmpty()) bloecke += Block(); block().art = f.text().ifEmpty { " " } }
                "PREISE" -> { abschnitt = 4; block().preise = f }
                "SUMME" -> { abschnitt = 4; block().summen += f }
                "DATUM" -> { abschnitt = 4; block().datum = f.text() }
                "ORT" -> { abschnitt = 4; block().ort = f.text() }
            }
            if (abschnitt == 4) block().text.append(f.roh).append(' ')
        }
        // Offset columns (Novo Nordisk): the person's function follows their name
        val gesamt = "$person $nachname".trim()
        val rolleAb = ROLLE_IM_NAMEN.find(gesamt)?.range?.first?.takeIf { it > 3 }
        if (rolleAb != null) grund = gesamt.substring(rolleAb).trim() + " " + grund
        val name = name(if (rolleAb != null) gesamt.substring(0, rolleAb) else gesamt)
        if (name.isEmpty()) return emptyList()
        val funktionText = "$grund $funktion".replace(Regex("(?i)^(?:-\\s*)?"), "").replace(Regex("\\s+"), " ").trim()
        val nahe = Regex("(?i)closely (associated|related|connected)|strettamente (associat|legat)|persona collegata|eng verbunden|szoros kapcsolatban|úzce spojen|osoba blízká|nærtstående|nærstående|related party|glaudžiai susij|cieši saistīt|nákomin|lähedalt seotud").containsMatchIn(funktionText)
        val fuer = app.tryfolio.engine.Muster.re("(?i)(?:closely (?:associated|related|connected) (?:to|with)|strettamente (?:associat[oa]|legat[oa]) (?:a|con)|szoros kapcsolatban áll)\\s*(?:mr\\.?|mrs\\.?|ms\\.?|dott\\.?|sig\\.?)?\\s*([\\p{Lu}][\\p{L}'’.-]+(?:\\s+[\\p{Lu}][\\p{L}'’.-]+){1,3})")
            .find(funktionText)?.groupValues?.get(1)?.trim().orEmpty()
        val rolle = InsiderQuellen.roleOf(inEnglish(funktionText), nahe)
        val aus = ArrayList<Geschaeft>()
        var isinVorher = ""
        var beschreibungVorher = ""
        for (b in bloecke) {
            val blockText = b.text.toString()
            val isin = isinInText(b.kennung).ifEmpty { isinInText(b.beschreibung) }.ifEmpty { isinInText(blockText) }.ifEmpty { isinVorher }.ifEmpty { m.isin }
            if (isin.isNotEmpty()) isinVorher = isin
            val beschreibung = b.beschreibung.ifBlank { beschreibungVorher }
            if (beschreibung.isNotBlank()) beschreibungVorher = beschreibung
            // A date long before publication (plan start, birthday) is not that of the transaction
            val datum = dateOf(b.datum).ifEmpty { dateOf(blockText) }
                .takeIf { d -> m.publiziert.length != 10 || d >= java.time.LocalDate.parse(m.publiziert).minusDays(400).toString() }.orEmpty()
            val (n, preis, w) = amountsOf(b, isin)
            if (datum.isEmpty() || n <= 0) continue
            // If the type of transaction is not next to its label (offset columns), the first statement about it in the section's text applies
            val natur = b.art.ifBlank { NATUR_IM_TEXT.find(blockText)?.value.orEmpty() }
            val aktie = isShareClassTitle(beschreibung) || (!isNotStock(beschreibung) && Regex("(?i)\\bshares?\\b|\\bazioni\\b|\\bakci[eí]\\b|részvény|\\baktie").containsMatchIn(natur))
            val art = if (!aktie) "S" else kindFor(natur, blockText)
            val wert = if (art == "S") 0.0 else n * preis
            aus += Geschaeft(
                e = emittent.ifBlank { m.firma }.let { shortForm(it) }, isin = isin, p = name, fuer = fuer, r = rolle, t = funktionText.take(160),
                i = if (aktie) "Aktie" else beschreibung.take(60), art = art, d = datum, v = m.publiziert,
                n = n, preis = if (art == "S") 0.0 else preis, wert = wert, w = w.ifEmpty { currencyForIsin(isin) },
                o = b.ort.replace('\u2014', '-').take(80), id = m.id, q = m.link, c = m.code,
            )
        }
        return aus
    }

    // ------------------------------------------------------------ Prices and quantities

    private val ZAHL = Regex("(?<![\\p{L}\\d])(?:[A-Z]{3}\\s?|[€$£]\\s?)?\\d[\\d.,' ]*\\d(?:\\s?(?:[A-Z]{3}|€|%))?|(?<![\\p{L}\\d.,])\\d(?![\\d.,])(?:\\s?(?:[A-Z]{3}|€))?")
    private val DATUMSMUSTER = Regex("\\b\\d{4}\\s?-\\s?\\d{1,2}\\s?-\\s?\\d{1,2}\\b|\\b\\d{1,2}\\s?[./]\\s?\\d{1,2}\\s?[./]\\s?\\d{2,4}\\b|\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b|\\b\\d{4}\\.\\s?\\d{1,2}\\.\\s?\\d{1,2}\\.?")

    // Number with currency; pence for London prices in pence („512.3p“, „GBX 512.3“).
    private class Token(val roh: String, val waehrung: String, val pence: Boolean = false) {
        val ziffern = roh.replace(Regex("[^0-9.,]"), "")
        val prozent = roh.contains('%')
    }

    // Numbers of a piece without dates, times and footnotes („(6)“).
    private fun titleTokens(s: String): List<Token> {
        val t = s.replace(Regex("\\(\\d\\)"), " ").replace(DATUMSMUSTER, " ")
            // broken numbers („105 .095 ,01112“)
            .replace(Regex("(?<=\\d) ?([.,]) ?(?=\\d)"), "$1")
        return ZAHL.findAll(t).flatMap { r ->
            // A space separates columns, except in thousands groups („1 000“)
            val pence = r.value.contains("GBX") || app.tryfolio.engine.Muster.re("^\\s?(?:p|pence)(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(t.substring(r.range.last + 1))
            val w = if (pence) "GBP" else Regex("[A-Z]{3}|€").find(r.value)?.value?.replace("€", "EUR").orEmpty()
            r.value.trim().split(Regex(" (?!\\d{3}(?!\\d))")).mapNotNull { x -> x.trim().takeIf { Regex("\\d").containsMatchIn(it) }?.let { Token(it, w, pence) } }
        }.toList()
    }

    // Decimal comma in the text: „27,1500“, „1.891.898,40“, „339,23“; dot with „339.23“, „1,891,898.40“.
    private fun usesDecimalComma(texte: List<String>): Boolean? {
        var komma = 0; var punkt = 0
        for (t in texte) {
            komma += Regex("\\d\\.\\d{3},\\d|(?<![\\d.,])\\d+,\\d{1,2}(?![\\d.,])|\\d,\\d{4,}(?![\\d.,])").findAll(t).count()
            punkt += Regex("\\d,\\d{3}\\.\\d|(?<![\\d.,])\\d+\\.\\d{1,2}(?![\\d.,])|\\d\\.\\d{4,}(?![\\d.,])").findAll(t).count()
        }
        return when { komma > punkt -> true; punkt > komma -> false; else -> null }
    }

    private fun valueFor(z: String, komma: Boolean?, ganz: Boolean = false): Double? {
        var s = z.replace(Regex("[^0-9.,]"), "")
        if (s.isEmpty()) return null
        if (ganz) return s.replace(Regex("[.,](?=\\d{3}(?!\\d))"), "").replace(",", ".").toDoubleOrNull()
        val k = s.lastIndexOf(','); val p = s.lastIndexOf('.')
        s = when {
            k >= 0 && p >= 0 -> if (k > p) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            k >= 0 -> if (komma == true || s.count { it == ',' } == 1 && s.length - k - 1 != 3) s.replace(',', '.') else s.replace(",", "")
            p >= 0 && s.count { it == '.' } > 1 -> s.replace(".", "")
            p >= 0 && komma == true && s.length - p - 1 == 3 -> s.replace(".", "")
            else -> s
        }
        return s.toDoubleOrNull()
    }

    // Share count, average price and currency of a transaction: pairs of price and quantity in c), checked against d).
    private fun amountsOf(b: Block, isin: String): Triple<Double, Double, String> {
        val pv = b.preise?.linesFor().orEmpty()
        val sz = b.summen.flatMap { it.linesFor() }
        val alles = (pv + sz).flatten()
        val komma = usesDecimalComma(alles)
        // Column order from the headings: quantity first if „Volume“ is before „Price“
        val kopf = (b.preise?.roh?.toString().orEmpty()).lowercase()
        val iv = Regex("volum|mængde|objem|menge").find(kopf)?.range?.first ?: Int.MAX_VALUE
        val ip = Regex("pri[cs]e|prezz|preis|\\bár|cena|pris").find(kopf)?.range?.first ?: Int.MAX_VALUE
        val mengeZuerst = iv < ip
        val waehrung = (if (pv.flatten().flatMap { titleTokens(it) }.any { it.pence }) "GBP" else null) ?: alles.firstNotNullOfOrNull { s -> Regex("\\b(EUR|DKK|ISK|SEK|NOK|CZK|HUF|PLN|USD|GBP|CHF|RON|BGN)\\b|€").find(s)?.value?.replace("€", "EUR") }.orEmpty()
        fun looksLikePrice(t: Token) = t.waehrung.isNotEmpty() || Regex("[.,]\\d{1,2}$|[.,]\\d{4,}$").containsMatchIn(t.ziffern)
        val paare = ArrayList<Pair<Token, Token>>()
        val einzeln = ArrayList<Token>()
        for (z in pv) {
            val t = z.flatMap { titleTokens(it) }.filter { !it.prozent || Regex("(?i)%").containsMatchIn(kopf) }
            when {
                t.size == 2 -> {
                    val (a, c) = t
                    paare += when {
                        looksLikePrice(a) && !looksLikePrice(c) -> a to c
                        looksLikePrice(c) && !looksLikePrice(a) -> c to a
                        mengeZuerst -> c to a
                        else -> a to c
                    }
                }
                t.size == 1 -> einzeln += t[0]
            }
        }
        // Single numbers below each other: alternating price and quantity, or first all prices, then all quantities
        if (paare.isEmpty() && einzeln.size >= 2) {
            val p = einzeln.filter { looksLikePrice(it) }; val v = einzeln.filter { !looksLikePrice(it) }
            if (p.size == v.size) paare += p.zip(v)
            else einzeln.chunked(2).filter { it.size == 2 }.forEach { (a, c) -> paare += if (mengeZuerst) c to a else a to c }
        }
        // Quantities with a thousands dot („5.000“) indicate a decimal comma in the prices („10,400“), with a thousands comma the reverse
        val kommaPreis = komma ?: when {
            paare.any { Regex("\\d\\.\\d{3}(?!\\d)").containsMatchIn(it.second.ziffern) && !it.second.ziffern.contains(',') } -> true
            paare.any { Regex("\\d,\\d{3}(?!\\d)").containsMatchIn(it.second.ziffern) && !it.second.ziffern.contains('.') } -> false
            else -> null
        }
        var n = 0.0; var summe = 0.0
        for ((p, v) in paare) {
            val menge = valueFor(v.roh, komma, ganz = true) ?: continue
            val preis = (valueFor(p.roh, kommaPreis) ?: 0.0).let { if (p.pence) it / 100 else it }
            if (menge <= 0) continue
            n += menge; summe += menge * preis
        }
        // Summary section: quantity and amount. If it names the quantity from c), the pairs apply; otherwise it applies, and the amount
        // is average price or total amount, depending on which is closer to the average of the pairs (without pairs:
        // total amount if it would be implausibly high as price per share)
        val st = sz.flatten().flatMap { titleTokens(it) }.filter { !it.prozent }
        if (st.isNotEmpty()) {
            val mitN = n > 0 && st.any { t -> (valueFor(t.roh, komma, ganz = true) ?: -1.0).let { kotlin.math.abs(it - n) <= maxOf(0.5, n * 0.001) } }
            val v = st.firstOrNull { !looksLikePrice(it) }
            val vN = v?.let { valueFor(it.roh, komma, ganz = true) } ?: 0.0
            if (!mitN && v != null && vN > 0) {
                val x = st.firstOrNull { it !== v }?.let { valueFor(it.roh, kommaPreis) } ?: 0.0
                val schnitt = if (n > 0) summe / n else 0.0
                val preisS = when {
                    x <= 0 -> schnitt
                    schnitt > 0 -> if (kotlin.math.abs(x / vN - schnitt) < kotlin.math.abs(x - schnitt)) x / vN else x
                    x > 20_000 && x > vN -> x / vN
                    else -> x
                }
                n = vN
                summe = preisS * vN
            }
        }
        val preis = if (n > 0) summe / n else 0.0
        val w = waehrung.ifEmpty { currencyForIsin(isin) }
        // Implausible prices (shifted columns) count as unreadable
        val glaubhaft = preis > 0 && preis < 1_000_000 && n * preis < 2e10
        return Triple(n, if (glaubhaft) preis else 0.0, w)
    }

    // ------------------------------------------------------------ Concepts

    // Map foreign-language terms to English ones so that the rules from InsiderQuellen apply.
    private val BEGRIFFE = listOf(
        "acquisto|acquisizione" to "purchase", "compravendita" to "purchase", "cessione|vendita|alienazione|cession" to "sale", "achat" to "purchase", "souscription" to "subscription", "attribution gratuite|attribution" to "grant", "sottoscrizione" to "subscription", "assegnazione|attribuzione" to "grant",
        "esercizio" to "exercise", "gratuit[aoie]" to "free", "piano" to "plan", "nákup" to "purchase", "nabytí" to "acquisition", "prodej" to "sale", "pozbytí|zcizení" to "disposal",
        "úpis" to "subscription", "opce|opcí" to "option", "vételi|vétel|vásárlás" to "purchase", "eladási|eladás|értékesítés" to "sale", "jegyzés" to "subscription", "opció" to "option",
        "juttatás" to "grant", "erwerb" to "acquisition", "veräußerung" to "disposal", "verkauf" to "sale", "kauf" to "purchase", "zeichnung" to "subscription", "zuteilung" to "grant", "ausübung" to "exercise",
        "køb|købt" to "purchase", "salg|solgt" to "sale", "tildeling" to "grant", "udnyttelse" to "exercise", "hankinta" to "acquisition", "luovutus" to "disposal", "merkintä" to "subscription",
        "förvärv" to "acquisition", "avyttring" to "disposal", "teckning" to "subscription",
        "pirkimas|pirkimo|įsigijimas|pirkšana|iegāde|kaup|ost" to "purchase", "pardavimas|pardavimo|perleidimas|pārdošana|atsavināšana|sala|müük" to "sale",
        "parakstīšanās|pasirašymas|märkimine" to "subscription",
        "valdybos narys|valdes loceklis|juhatuse liige" to "management board", "generalinis direktorius|valdes priekšsēdētājs|forstjóri|juhatuse esimees" to "chief executive",
        "stebėtojų taryb\\w*|padomes\\s+\\w+|nõukogu\\s+\\w+" to "supervisory", "stjórnarformaður" to "chairman", "stjórnarmaður" to "board member",
        "amministratore delegato|direttore generale" to "chief executive", "presidente" to "chairman", "vice ?presidente" to "board member", "consigliere|amministratore" to "board member",
        "sindaco|collegio sindacale" to "supervisory", "dirigente con responsabilità strategiche|dirigente" to "manager", "předseda představenstva|generální ředitel" to "chief executive",
        "finanční ředitel" to "chief financial", "člen představenstva" to "management board", "dozorčí rad[ay]" to "supervisory", "vezérigazgató" to "chief executive",
        "gazdasági igazgató|pénzügyi igazgató" to "chief financial", "igazgatóság" to "board member", "felügyelőbizottság" to "supervisory", "vorstand\\p{L}*|\\p{L}*vorstands\\p{L}*" to "management board",
        "aufsichtsrat\\p{L}*|\\p{L}*aufsichtsrats\\p{L}*" to "supervisory", "adm\\. direktør|administrerende direktør" to "chief executive", "bestyrelse" to "board member", "direktion" to "management board",
        "toimitusjohtaja" to "chief executive", "talousjohtaja" to "chief financial", "hallitu[sk]" to "board member", "verkställande direktör" to "chief executive", "styrelse" to "board member",
    ).map { (a, b) -> Regex("(?i)(?<![\\p{L}])(?:$a)(?![\\p{L}])") to b }

    fun inEnglish(s: String): String = BEGRIFFE.fold(s.lowercase()) { t, (r, e) -> r.replace(t, e) }

    // Bonds, options, funds and the like by the description.
    private val KEINE_AKTIE = Regex("obbligazion|bond|kötvény|dluhopis|obligation|obligacij|obligācij|skuldabréf|võlakiri|notes\\b|warrant|opzion|opció|opce|option|diritt|derivat|certificat|fondo|fund|\\bunits?\\b|bevis|optioner|strumento di debito|debt instrument")

    private fun isNotStock(beschreibung: String) = KEINE_AKTIE.containsMatchIn(beschreibung.lowercase())

    // Share by the description of the instrument, in all languages of the template.
    fun isShareClassTitle(beschreibung: String): Boolean {
        val s = beschreibung.lowercase()
        if (isNotStock(s)) return false
        return Regex("share|azion[ei]|akci[eí]|részvény|aktie|aktier|osake|stock|equity|ordinary|depositary|\\bsdr\\b|\\bgdr\\b|\\badr\\b|action|akcij|aktsia|hlutabréf").containsMatchIn(s) || InsiderQuellen.isShareClassTitle(s)
    }

    // Type of transaction: purchase or sale only without plan, option, allotment, gift or inheritance; the question under
    // Art. 19(6)(e) (link to share option programmes) only counts with the answer yes.
    fun kindFor(natur: String, umfeld: String = ""): String {
        val frage = app.tryfolio.engine.Muster.re("(?is)(a norma dell'articolo 19|pursuant to article 19\\s*\\(?6\\)?|gemäß artikel 19|az 596/2014/eu rendelet 19).{0,400}?(programme|programma|programm|program)\\b\\s*([\\p{L}]*)")
        val antwort = frage.find(umfeld)?.groupValues?.get(3)?.lowercase().orEmpty()
        if (antwort in setOf("si", "sì", "yes", "ja", "igen", "ano")) return "S"
        // A sale into a buyback programme of the company remains a sale
        val t = inEnglish(frage.replace(natur, " ")).lowercase().replace(Regex("buy[- ]?back program\\w*|share repurchase program\\w*|tilbagekøbsprogram\\w*"), "rkp")
        if (Regex("gift|donation|dono|donazione|schenkung|ajándék|darování|\\bdar\\b|gave|inherit|eredità|successione|erbschaft|öröklés|dědictví|arv\\b|pledge|pegno|zálog|zástav|lending|prestito|conversion|conversione|split|bonus|dividend|scrip").containsMatchIn(t)) return "S"
        if (Regex("option|stock option|warrant|vesting|incentive|share-based|matching|performance|restricted|\\bplan\\b|program|exercise|grant|award|allotment|subscription|free|receipt").containsMatchIn(t)) return "S"
        return InsiderQuellen.kindFor(t)
    }

    // Check digit of an ISIN (Luhn over the digit sequence, letters A=10 to Z=35).
    fun isValidIsin(isin: String): Boolean {
        if (!Regex("^[A-Z]{2}[A-Z0-9]{9}\\d$").matches(isin)) return false
        val ziffern = isin.map { if (it.isDigit()) it.toString() else (it - 'A' + 10).toString() }.joinToString("")
        var summe = 0
        for ((k, c) in ziffern.reversed().withIndex()) {
            var d = c - '0'
            if (k % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
            summe += d
        }
        return summe % 10 == 0
    }

    // First valid ISIN in the text, also glued on („Identification codeIT0003132476“) or with spaces („XS 3503273719“).
    fun isinInText(s: String): String {
        val t = s.uppercase().replace(Regex("\\b([A-Z]{2}) (\\d{10})\\b"), "$1$2")
        for (i in 0..t.length - 12) {
            if (i + 12 < t.length && t[i + 12].isLetterOrDigit()) continue
            val k = t.substring(i, i + 12)
            if (isValidIsin(k) && k.count { it.isDigit() } >= 5) return k
        }
        return ""
    }

    // Date as YYYY-MM-DD; also with broken digits („202 6 -1 0 -23“) and Hungarian („2026.10.20.“).
    fun dateOf(s: String): String {
        val t = s.replace(Char(0xA0), ' ')
        Regex("(\\d{4})\\.\\s?(\\d{1,2})\\.\\s?(\\d{1,2})").find(t)?.let { m ->
            return "%s-%02d-%02d".format(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt()).takeIf { isPlausible(it) }.orEmpty()
        }
        InsiderQuellen.dayOf(t).takeIf { isPlausible(it) }?.let { return it }
        val dicht = t.replace(Regex("(?<=\\d)\\s+(?=[\\d./-])|(?<=[./-])\\s+(?=\\d)"), "")
        return InsiderQuellen.dayOf(dicht).takeIf { isPlausible(it) }.orEmpty()
    }

    private fun isPlausible(d: String) = d.length == 10 && d >= "2000-01-01" && d <= java.time.LocalDate.now().plusDays(2).toString() &&
        runCatching { java.time.LocalDate.parse(d) }.isSuccess

    // Name without additions („(purchase via …)“), for companies without seat and register.
    private fun name(s: String): String {
        var t = s.replace(Regex("\\s+"), " ").replace(Regex("\\([^)]*\\)"), " ").replace(Regex("\\s+"), " ").trim().trim(',', ';', ':', '-')
        if (t.length > 50) t = t.substringBefore(", ").substringBefore(" having ").trim()
        // „Last name, first name“ from the short form
        app.tryfolio.engine.Muster.re("^([\\p{L}'’-]+(?: [\\p{L}'’-]+)?), ([\\p{L}'’-]+(?: [\\p{L}'’-]+)?)$").find(t)?.let { m ->
            if (!Regex("(?i)\\b(a/s|as|ab|oy|oyj|sia|uab|ltd|plc|s\\.?p\\.?a|gmbh|ag|se|nv|bv|inc)\\b").containsMatchIn(t)) t = "${m.groupValues[2]} ${m.groupValues[1]}"
        }
        return InsiderQuellen.wholeNumber(t).take(80)
    }

    private fun shortForm(s: String) = s.replace(Regex("\\s+"), " ").replace(Regex("\\s*\\((?:trading symbol|ticker)[^)]*\\)", RegexOption.IGNORE_CASE), "").trim().take(80)

    // Currency by the country of the ISIN if the filing names none.
    fun currencyForIsin(isin: String) = when (isin.take(2)) {
        "DK" -> "DKK"; "IS" -> "ISK"; "CZ" -> "CZK"; "HU" -> "HUF"; "SE" -> "SEK"; "NO" -> "NOK"; "PL" -> "PLN"; "GB" -> "GBP"; "CH" -> "CHF"; "LI" -> "CHF"; "RO" -> "RON"; "US" -> "USD"
        else -> "EUR"
    }

    // ------------------------------------------------------------ Short form (Nasdaq Nordic and Baltic)

    private val K_NAME = Regex("(?i)^(?:name|nimi|namn|nam|nimi/nimetus)\\s*:\\s*(.+)$")
    private val K_POSITION = Regex("(?i)^(?:position|asema|befattning|ametikoht)\\s*:\\s*(.+)$")
    private val K_EMITTENT = Regex("(?i)^(?:issuer|liikkeeseenlaskija|emittent)\\s*:\\s*(.+)$")
    private val K_DATUM = Regex("(?i)^(?:transaction date|date of (?:the )?transaction|liiketoimen päivämäärä|transaktionsdatum|transaktionens datum|tehingu kuupäev)\\s*:\\s*(.+)$")
    private val K_ORT = Regex("(?i)^(?:venue|place of (?:the )?transaction|kauppapaikka|handelsplats|tehingu koht)\\s*:\\s*(.+)$|^(outside a trading venue|kauppapaikan ulkopuolella|utanför en handelsplats)$")
    private val K_TYP = Regex("(?i)^(?:instrument type|instrumenttityyppi|instrumentin tyyppi|typ av instrument|instrument typ|instrumenttyp|instrument)\\s*:\\s*(.+)$")
    private val K_ISIN = Regex("(?i)^isin\\s*:\\s*([A-Z]{2}[A-Z0-9]{9}\\d)")
    private val K_ART = Regex("(?i)^(?:nature of (?:the )?transaction|liiketoimen luonne|transaktionens art|transaktionens karaktär|tehingu olemus)\\s*:\\s*(.+)$")
    private val K_MENGE = Regex("(?i)(?:volume|volyymi|volym|kogus)\\s*:\\s*([\\d][\\d ,.]*)")
    private const val K_PREISWORT = "unit price|yksikköhinta|enhetspris|volume[- ]weighted average price|average price|keskihinta|volymvägt genomsnittspris|medelpris|keskmine hind|hind|price"
    private val K_SUMME = Regex("(?i)^(?:aggregated transactions|liiketoimien yhdistetyt tiedot|aggregerade transaktioner|aggregerad information)")
    private val K_TRENNER = Regex("^[-_=–—]{8,}$")
    // Start of a reporting person; „Person … in Issuer“ (for closely associated persons) introduces the manager after it
    private val K_PERSON = Regex("(?i)^person subject to the notification|^ilmoitusvelvollinen|^den anmälningsskyldiga|^anmälningsskyldig|^person discharging managerial responsibilities\\s*/\\s*person closely associated")
    private val K_FUEHRUNG = Regex("(?i)person discharging managerial responsibilities|johtotehtävissä toimiva henkilö|person i ledande ställning")

    fun isAbbreviated(zeilen: List<String>): Boolean = zeilen.any { K_DATUM.containsMatchIn(it.trim()) } && zeilen.any { K_MENGE.containsMatchIn(it) }

    // Sections between separator lines; details on the person and issuer remain valid until new ones come. A
    // section with several dates contains one transaction per date.
    private fun isShortForm(zeilen: List<String>, m: Meldung): List<Geschaeft> {
        val z = zeilen.flatMap { it.split('\t') }.map { it.trim() }.filter { it.isNotEmpty() }
        val abschnitte = ArrayList<MutableList<String>>().apply { add(mutableListOf()) }
        for (s in z) if (K_TRENNER.matches(s)) abschnitte += mutableListOf<String>() else abschnitte.last() += s
        val aus = ArrayList<Geschaeft>()
        // Decimal comma by the whole announcement („7,3“ also decides about „7,485“)
        val komma = usesDecimalComma(z)
        var person = ""; var funktion = ""; var fuer = ""; var fuerFunktion = ""; var emittent = ""; var isinAlle = ""; var typAlle = ""
        for (a in abschnitte) {
            var inFuehrung = false
            for (s in a) {
                when {
                    K_PERSON.containsMatchIn(s) -> { person = ""; funktion = ""; fuer = ""; fuerFunktion = ""; inFuehrung = false }
                    K_FUEHRUNG.containsMatchIn(s) && K_NAME.find(s) == null -> inFuehrung = true
                    K_NAME.find(s) != null -> { val v = K_NAME.find(s)!!.groupValues[1].trim(); if (inFuehrung) { if (fuer.isEmpty()) fuer = v } else { person = v; funktion = "" } }
                    K_POSITION.find(s) != null -> { val v = K_POSITION.find(s)!!.groupValues[1].trim(); if (inFuehrung) { if (fuerFunktion.isEmpty()) fuerFunktion = v } else funktion = v }
                    K_EMITTENT.find(s) != null -> emittent = K_EMITTENT.find(s)!!.groupValues[1].trim()
                }
            }
            val daten = a.indices.filter { K_DATUM.containsMatchIn(a[it]) }
            if (daten.isEmpty()) {
                // Details before the first transaction (issuer, ISIN, instrument) apply to all
                a.firstNotNullOfOrNull { K_ISIN.find(it)?.groupValues?.get(1) }?.let { isinAlle = it }
                a.firstNotNullOfOrNull { K_TYP.find(it)?.groupValues?.get(1) }?.let { typAlle = it }
                continue
            }
            val teile = if (daten.size == 1) listOf(a.toList()) else daten.mapIndexed { k, i -> a.subList(if (k == 0) 0 else i, daten.getOrNull(k + 1) ?: a.size) }
            for (block in teile) parseShortFormTrade(block, m, person, funktion, fuer, fuerFunktion, emittent, isinAlle, typAlle, komma)?.let { aus += it }
        }
        return aus
    }

    private fun parseShortFormTrade(block: List<String>, m: Meldung, person: String, funktion: String, fuer: String, fuerFunktion: String, emittent: String, isinAlle: String, typAlle: String, kommaText: Boolean?): Geschaeft? {
        val tag = block.firstNotNullOfOrNull { K_DATUM.find(it)?.groupValues?.get(1) }?.let { dateOf(it) }.orEmpty()
        val ort = block.firstNotNullOfOrNull { b -> K_ORT.find(b)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } }.orEmpty()
        val typ = block.firstNotNullOfOrNull { K_TYP.find(it)?.groupValues?.get(1) } ?: typAlle
        val isin = block.firstNotNullOfOrNull { K_ISIN.find(it)?.groupValues?.get(1) } ?: isinAlle.ifEmpty { m.isin }
        val natur = block.firstNotNullOfOrNull { K_ART.find(it)?.groupValues?.get(1) }.orEmpty()
        // Individual transactions and the total; the total applies if present
        val summeAb = block.indexOfFirst { K_SUMME.containsMatchIn(it) }
        val komma = usesDecimalComma(block) ?: kommaText
        fun pairsOf(l: List<String>): List<Pair<Double, Double?>> =
            Regex("(?i)(?:volume|volyymi|volym|kogus)\\s*:\\s*([\\d][\\d ,.]*\\d|\\d)[;,]?\\s*(?:\\(?\\d\\)?\\s*:?\\s*)?(?:$K_PREISWORT)\\s*:\\s*(?:[A-Z]{3}\\s?|€\\s?)?([\\d][\\d ,.]*\\d|\\d|n/a)")
                .findAll(l.joinToString(" ")).mapNotNull { r ->
                    val v = valueFor(r.groupValues[1].replace(" ", ""), null, ganz = true) ?: return@mapNotNull null
                    v to r.groupValues[2].takeIf { !it.equals("n/a", true) }?.let { valueFor(it.replace(" ", ""), komma) }
                }.toList()
        val einzeln = pairsOf(if (summeAb >= 0) block.subList(0, summeAb) else block)
        val summe = if (summeAb >= 0) pairsOf(block.subList(summeAb, block.size)) else emptyList()
        val liste = summe.ifEmpty { einzeln }
        val n = liste.sumOf { it.first }
        val betrag = liste.sumOf { it.first * (it.second ?: 0.0) }
        val w = Regex("(?i)(?:$K_PREISWORT)\\s*:\\s*(?:([A-Z]{3})\\s?)?[\\d][\\d ,.]*\\s*([A-Z]{3}(?![\\p{L}])|€)?").findAll(block.joinToString(" "))
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] }.replace("€", "EUR") }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val aktie = typ.isBlank() || isShareClassTitle(inEnglish(typ)) || Regex("(?i)osake|aktie").containsMatchIn(typ)
        val art = if (!aktie) "S" else kindFor(natur)
        val nahe = Regex("(?i)closely associated|lähipiiri|närstående|lähedalt seotud|legal entity related|related to").containsMatchIn(funktion)
        if (tag.isEmpty() || n <= 0 || person.isBlank()) return null
        // For closely associated persons without an own section the manager is in the function („related to Priit Vaikmaa, board member“)
        val fuerName = fuer.ifBlank { app.tryfolio.engine.Muster.re("(?i)related to\\s+([\\p{Lu}][\\p{L}'’-]+(?:\\s+[\\p{Lu}][\\p{L}'’-]+){1,3})").find(funktion)?.groupValues?.get(1).orEmpty() }
        return Geschaeft(
            e = shortForm(emittent.ifBlank { m.firma }), isin = isin, p = name(person), fuer = if (nahe) name(fuerName) else "",
            r = InsiderQuellen.roleOf(inEnglish(if (nahe) "$funktion $fuerFunktion" else funktion), nahe), t = (if (nahe && fuerFunktion.isNotBlank()) "$funktion, $fuerFunktion" else funktion).take(160),
            i = if (aktie) "Aktie" else typ.take(60), art = art, d = tag, v = m.publiziert, n = n,
            preis = if (art == "S" || n <= 0) 0.0 else betrag / n, wert = if (art == "S") 0.0 else betrag,
            w = w.ifEmpty { currencyForIsin(isin) }, o = ort.replace('\u2014', '-').take(80), id = m.id, q = m.link, c = m.code,
        )
    }
}
