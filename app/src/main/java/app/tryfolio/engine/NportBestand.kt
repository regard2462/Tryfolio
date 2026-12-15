package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Vollstaendige Bestandsliste eines US-Fonds aus der Monatsmeldung N-PORT (Form NPORT-P) der SEC, wo Yahoo nur die zehn groessten
// Positionen nennt. Reine Rechnung ohne Netz: Antworten lesen, Positionen auswerten, Namen in Komponenten fuer die Heatmap umsetzen.
// Der Abruf steht in market/NportAbruf.kt.
object NportBestand {

    // anteil in Prozent des Fondsvermoegens (pctVal der Meldung), art: Kennung der Anlageklasse (EC Aktie, EP Vorzugsaktie, DBT Anleihe,
    // STIV Geldmarkt, DE Derivat und weitere), isin und cusip leer ohne Angabe
    data class Position(val name: String, val titel: String, val isin: String, val cusip: String, val anteil: Double, val art: String, val wertUsd: Double)

    // stand: Berichtstag der Meldung (JJJJ-MM-TT); fonds: Name der Serie
    // verliehen: Anteil (0 bis 1) der verliehenen Wertpapiere am Gesamtwert der Positionen (Wertpapierleihe, Item C.12 der Meldung); null ohne Angabe
    class Ergebnis(val fonds: String, val serie: String, val stand: String, val positionen: List<Position>, val verliehen: Double? = null)

    // [0.88 Welle 1] Wertpapierleihe je Position: "Ist ein Teil der Position verliehen" (isLoanByFund) und deren Wert (loanVal). Die Schreibweise in der
    // Meldung (Attribut oder Element) ist an keiner echten Datei geprueft, beide Formen werden gelesen; ohne Treffer bleibt der Wert leer.
    private val LEIHE_JA = Regex("isLoanByFund\\s*=\\s*\"Y\"|<isLoanByFund>\\s*Y\\s*</isLoanByFund>")
    private val LEIHE_WERT = Regex("loanVal\\s*=\\s*\"(-?[0-9.]+)\"|<loanVal>\\s*(-?[0-9.]+)\\s*</loanVal>")

    internal fun leihwert(position: String): Double {
        if (!LEIHE_JA.containsMatchIn(position)) return 0.0
        val m = LEIHE_WERT.find(position) ?: return 0.0
        return (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    private val POSITION = Regex("<invstOrSec>(.*?)</invstOrSec>", RegexOption.DOT_MATCHES_ALL)

    private fun feld(x: String, tag: String): String =
        Muster.re("<$tag>\\s*([^<]*?)\\s*</$tag>").find(x)?.groupValues?.get(1)?.let { text(it) }.orEmpty()

    private val ISIN = Regex("<isin\\s+value=\"([A-Z0-9]{12})\"")

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    // Positionen mit Gewicht einer Meldung; null, wenn es keine NPORT-Meldung ist oder keine Position lesbar war. Negative Gewichte
    // (Leerverkaeufe, Derivate) zaehlen nicht mit.
    fun lesen(xml: String): Ergebnis? {
        if (!xml.contains("<invstOrSec>") || !xml.contains("<seriesName>")) return null
        val positionen = POSITION.findAllSparsam(xml).mapNotNull { m ->
            val p = m.groupValues[1]
            val anteil = feld(p, "pctVal").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val name = feld(p, "name").ifBlank { feld(p, "title") }
            if (name.isBlank()) return@mapNotNull null
            val isin = ISIN.find(p)?.groupValues?.get(1).orEmpty()
            Position(name, feld(p, "title"), isin, feld(p, "cusip"), anteil, feld(p, "assetCat"), feld(p, "valUSD").toDoubleOrNull() ?: 0.0)
        }.toList()
        if (positionen.isEmpty()) return null
        val gesamt = positionen.sumOf { it.wertUsd.coerceAtLeast(0.0) }
        val verliehen = POSITION.findAllSparsam(xml).sumOf { leihwert(it.groupValues[1]) }
        val anteilLeihe = if (gesamt > 0.0 && verliehen > 0.0) (verliehen / gesamt).coerceAtMost(1.0) else null
        return Ergebnis(feld(xml, "seriesName"), feld(xml, "seriesId"), feld(xml, "repPdDate"), positionen, anteilLeihe)
    }

    // Aktien und Vorzugsaktien (Anlageklasse EC und EP) mit positivem Gewicht, groesste zuerst; nur sie bekommen eine eigene Kachel.
    fun aktien(e: Ergebnis): List<Position> =
        e.positionen.filter { it.art == "EC" || it.art == "EP" }.filter { it.anteil > 0.0 }.sortedByDescending { it.anteil }

    // Anteil (0 bis 1) der Positionen, die nicht einzeln gezeigt werden (Bargeld, Anleihen, Derivate, Rundungsrest): 100 Prozent minus die
    // Aktien, nie unter null
    fun restAnteil(e: Ergebnis): Double = (1.0 - aktien(e).sumOf { it.anteil } / 100.0).coerceIn(0.0, 1.0)

    // Komponenten der Heatmap. symbole: Kuerzel der App zur ISIN der Position, sonst zu ihrem Namen (leer, wo die App den Wert
    // nicht aufloesen kann); aenderung: Tagesaenderung je Kuerzel, null ohne Kurs. Das Gewicht ist ein Anteil (0 bis 1). Der Name
    // ist der aufgeraeumte Kurzname (anzeigeNamen), die ISIN bleibt fuer die spaetere Suche beim Antippen. Ohne Kuerzel bleibt das
    // Symbol leer.
    fun komponenten(e: Ergebnis, symbole: Map<String, String>, aenderung: Map<String, Double?>): List<Komponenten.Komponente> {
        val a = aktien(e)
        val namen = anzeigeNamen(a)
        // Namen, die mehrere Positionen tragen (Gattungen einer Firma): ein Treffer ueber den Namen waere fuer alle derselbe
        val doppelt = a.groupingBy { kurzname(it.name) }.eachCount().filterValues { it > 1 }.keys
        return a.mapIndexed { i, p ->
            val isin = isinDer(p)
            val s = kuerzelDer(p, isin, symbole, kurzname(p.name) in doppelt)
            Komponenten.Komponente(s, namen[i], p.anteil / 100.0, if (s.isBlank()) null else aenderung[s], isin)
        }
    }

    // ISIN der Position: die Angabe der Meldung, sonst aus der CUSIP (US-Wertpapiere: "US" + CUSIP + Pruefziffer).
    fun isinDer(p: Position): String = p.isin.ifBlank { isinAusCusip(p.cusip).orEmpty() }

    // ISIN aus einer CUSIP mit 9 Zeichen (Land "US"); null bei ungueltiger CUSIP. Pruefziffer nach Luhn ueber die in Ziffern
    // umgesetzten Zeichen (Buchstaben A bis Z werden 10 bis 35).
    fun isinAusCusip(cusip: String, land: String = "US"): String? {
        val c = cusip.trim().uppercase()
        if (c.length != 9 || c.all { it == '0' } || !c.all { it.isLetterOrDigit() && it.code < 128 }) return null
        val ziffern = StringBuilder()
        for (ch in land.uppercase() + c) {
            if (ch in '0'..'9') ziffern.append(ch) else if (ch in 'A'..'Z') ziffern.append(ch - 'A' + 10) else return null
        }
        var summe = 0
        var verdoppeln = true
        for (i in ziffern.length - 1 downTo 0) {
            var d = ziffern[i] - '0'
            if (verdoppeln) { d *= 2; if (d > 9) d -= 9 }
            summe += d
            verdoppeln = !verdoppeln
        }
        return land.uppercase() + c + ((10 - summe % 10) % 10)
    }

    // Gattungen einer Firma mit festem Kuerzel, nach Kurzname (klein, nur Buchstaben und Ziffern) und Buchstabe der Gattung. Gilt, wenn die
    // Meldung weder eine ISIN noch eine bekannte CUSIP nennt.
    private val GATTUNG_NAME = mapOf(
        "alphabet" to mapOf("A" to "GOOGL", "C" to "GOOG"),
        "berkshirehathaway" to mapOf("A" to "BRK-A", "B" to "BRK-B"),
        "fox" to mapOf("A" to "FOXA", "B" to "FOX"),
        "news" to mapOf("A" to "NWSA", "B" to "NWS"),
        "underarmour" to mapOf("A" to "UAA", "C" to "UA"),
        "brownforman" to mapOf("A" to "BF-A", "B" to "BF-B"),
        "lennar" to mapOf("A" to "LEN", "B" to "LEN-B"),
        "molsoncoors" to mapOf("B" to "TAP", "A" to "TAP-A"),
        "molsoncoorsbeverage" to mapOf("B" to "TAP", "A" to "TAP-A"),
        "paramountglobal" to mapOf("A" to "PARAA", "B" to "PARA"),
        "comcast" to mapOf("A" to "CMCSA"),
        "bioradlaboratories" to mapOf("A" to "BIO", "B" to "BIO-B"),
    )

    // Kuerzel einer Position: ISIN (Tabelle der Gattungen, dann Zuordnung der App), Gattung im Namen, sonst der Name, wenn ihn nur eine
    // Position traegt. Leer, wo die App den Wert nicht aufloesen kann.
    fun kuerzelDer(p: Position, isin: String, symbole: Map<String, String>, nameMehrfach: Boolean): String {
        if (isin.isNotBlank()) { symbole[isin]?.let { return it }; gattungsKuerzel(isin)?.let { return it } }
        gattungNachName(p)?.let { return it }
        return if (nameMehrfach) "" else symbole[p.name].orEmpty()
    }

    fun gattungNachName(p: Position): String? {
        val schluessel = kurzname(p.name).lowercase().filter { it.isLetterOrDigit() }
        val klasse = GATTUNG.find(p.titel)?.groupValues?.get(1)?.uppercase() ?: GATTUNG.find(p.name)?.groupValues?.get(1)?.uppercase() ?: return null
        return GATTUNG_NAME[schluessel]?.get(klasse)
    }

    // Rechtsformen und Gattungen am Ende eines Firmennamens (auch mehrfach hintereinander)
    private val RECHTSFORM = Regex(
        "[,\\s]+(& Co\\.?|Inc\\.?|Incorporated|Corp\\.?|Corporation|Co\\.?|Company|Ltd\\.?|Limited|plc|AG|SE|N\\.?V\\.?|S\\.?A\\.?|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|" +
            "Class [A-Z0-9]+ (?:Common )?Shares?|Common Shares?|Class [A-Z0-9]+|Cl\\.? [A-Z]|Registered Shares|Common Stock|Ordinary Shares?|Ord\\.?|ADR|Sponsored)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    private val BINDEWORT_ENDE = Regex("\\s+(?:and|und|&)$", RegexOption.IGNORE_CASE)

    // "Micron Technology, Inc." wird "Micron Technology", "Eli Lilly & Co" wird "Eli Lilly". Es faellt nur die Rechtsform am Ende weg.
    fun kurzname(name: String): String {
        // Ein haengender Strich der Quelle ("Netskope Inc Ordinary Shares -") faellt weg, sonst griffe keine Endung
        var n = name.trim().trimEnd('-', '–', ',', '&', ' ')
        // "Ivanhoe Electric Inc / Us", "Kgl Resources Ltd/australia": der Zusatz der Meldung nach dem Schraegstrich faellt weg
        Regex("^(.*?)\\s*/\\s*[A-Za-z. ]{2,14}$").find(n)?.groupValues?.get(1)?.takeIf { RECHTSFORM.containsMatchIn(it) }?.let { n = it.trim() }
        while (true) {
            // "Eli Lilly and Co": nach der Rechtsform bleibt das Bindewort stehen und faellt mit weg ("Eli Lilly")
            val ohne = n.replace(RECHTSFORM, "").trim().trimEnd(',', '&', ' ', '-', '–').replace(BINDEWORT_ENDE, "")
            if (ohne.isEmpty() || ohne == n) break
            n = ohne
        }
        return n.ifBlank { name.trim() }
    }

    // Zweitgattungen mit festem Kuerzel der Boerse: Die Suche nach der ISIN findet sie bei Yahoo nicht zuverlaessig (Alphabet A und C blieben
    // in der Heatmap grau, Runde 13). Nur Gattungen mit eindeutiger ISIN.
    private val GATTUNGEN = mapOf(
        "US02079K3059" to "GOOGL", "US02079K1079" to "GOOG", "US0846707026" to "BRK-B", "US0846701086" to "BRK-A",
        "US35137L1052" to "FOXA", "US35137L2043" to "FOX", "US65249B1098" to "NWSA", "US65249B2088" to "NWS",
        "US9043111072" to "UAA", "US9043112062" to "UA",
    )

    fun gattungsKuerzel(isin: String): String? = GATTUNGEN[isin.trim().uppercase()]

    private val GATTUNG = Regex("\\b(?:class|cl)\\.?\\s+([A-Z])\\b", RegexOption.IGNORE_CASE)

    // Anzeigenamen der Positionen (gleiche Reihenfolge): Kurzname; tragen mehrere Positionen denselben, hat jede ihre Gattung
    // dahinter ("Alphabet A", "Alphabet C"), sonst der Titel der Position.
    fun anzeigeNamen(ps: List<Position>): List<String> {
        val kurz = ps.map { kurzname(it.name) }
        val doppelt = kurz.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return ps.mapIndexed { i, p ->
            if (kurz[i] !in doppelt) kurz[i]
            else GATTUNG.find(p.titel)?.groupValues?.get(1)?.uppercase()?.let { kurz[i] + " " + it } ?: p.titel.ifBlank { kurz[i] }
        }
    }

    // Besteht die Liste aus Anleihen (Laufzeit "16/28", Kuerzel MTN oder FLR, eine ISIN statt eines Namens)? Dann gibt es weder Kurse
    // noch Kacheln, die etwas sagen: die Heatmap bleibt weg. Mindestens 60 Prozent der Namen muessen so aussehen.
    private val ANLEIHE_NAME = Regex("(?i)\\b\\d{2}/\\d{2}\\b|\\b(?:mtn|flr|bond|bonds|notes?|govt|bds|treasury)\\b|^[A-Z]{2}[A-Z0-9]{9}\\d$|\\d+(?:\\.\\d+)?\\s?%")

    fun anleihenListe(namen: List<String>): Boolean = namen.size >= 2 && namen.count { ANLEIHE_NAME.containsMatchIn(it.trim()) } * 5 >= namen.size * 3

    // Fuer die Anzeige: Komponenten der Heatmap, Berichtstag der Meldung (JJJJ-MM-TT)
    class Anzeige(val komponenten: List<Komponenten.Komponente>, val stand: String, val herkunft: EtfAnbieterBestand.Herkunft? = null, val verliehen: Double? = null)

    // ---------------------------------------------------------------- Fondsliste und Suche der Meldung

    class Serie(val cik: String, val serieId: String)

    // company_tickers_mf.json der SEC: {"fields":["cik","seriesId","classId","symbol"],"data":[[36405,"S000002839","C000092055","VOO"],...]}.
    // Kuerzel (gross) zu Registrant und Serie.
    fun serien(json: String): Map<String, Serie> {
        val aus = HashMap<String, Serie>()
        val zeile = Regex("\\[\\s*(\\d+)\\s*,\\s*\"(S\\d+)\"\\s*,\\s*\"C\\d+\"\\s*,\\s*\"([A-Za-z0-9.\\-]+)\"\\s*\\]")
        for (m in zeile.findAllSparsam(json)) aus.putIfAbsent(m.groupValues[3].uppercase(), Serie(m.groupValues[1], m.groupValues[2]))
        return aus
    }

    // Serie zu einem Kuerzel der App: nur Kuerzel ohne Boersenendung (US-Fonds), sonst null
    fun serieZu(serien: Map<String, Serie>, symbol: String): Serie? =
        if (symbol.contains('.') || symbol.contains('=') || symbol.contains('^') || symbol.contains(':')) null else serien[symbol.uppercase()]

    class Meldung(val nummer: String, val tag: String)

    // Neueste Einreichung vom Typ NPORT-P aus dem Atom-Feed der Serie (browse-edgar, output=atom); Berichtigungen (NPORT-P/A) zaehlen nicht
    fun neuesteMeldung(atom: String): Meldung? =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(atom).mapNotNull { m ->
            val z = m.groupValues[1]
            if (feld(z, "filing-type") != "NPORT-P") return@mapNotNull null
            val nummer = feld(z, "accession-number").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Meldung(nummer, feld(z, "filing-date"))
        }.maxByOrNull { it.tag }

    // ---------------------------------------------------------------- Suche ueber den Namen des Fonds

    // Fonds, die company_tickers_mf.json nicht fuehrt (etwa kleine Anbieter mit Serien in einem gemeinsamen Trust), stehen in der
    // Volltextsuche der SEC: Die Meldung nennt den Namen der Serie. Treffer sind Einreichungen, juengste zuerst.
    class Fundstelle(val cik: String, val nummer: String, val tag: String, val stand: String)

    private fun prozentKodiert(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            if ((c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code) append(c.toChar())
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    fun volltextAdresse(name: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + prozentKodiert("\"" + name.trim().replace("\"", "") + "\"") + "&forms=NPORT-P"

    private val suchJson = Json { ignoreUnknownKeys = true; isLenient = true }

    // Hauptdokumente (primary_doc.xml) der Meldungen aus der Antwort der Volltextsuche, neueste zuerst; Anlagen zaehlen nicht.
    fun fundstellen(antwort: String): List<Fundstelle> = runCatching {
        val hits = suchJson.parseToJsonElement(antwort).jsonObject["hits"]!!.jsonObject["hits"]!!.jsonArray
        hits.mapNotNull { h ->
            val o = h.jsonObject
            if (o["_id"]?.jsonPrimitive?.content?.endsWith("primary_doc.xml") != true) return@mapNotNull null
            val q = o["_source"]?.jsonObject ?: return@mapNotNull null
            val cik = q["ciks"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.trimStart('0').orEmpty()
            val nummer = q["adsh"]?.jsonPrimitive?.content.orEmpty()
            if (cik.isEmpty() || nummer.isEmpty()) return@mapNotNull null
            Fundstelle(cik, nummer, q["file_date"]?.jsonPrimitive?.content.orEmpty(), q["period_ending"]?.jsonPrimitive?.content.orEmpty())
        }.distinctBy { it.nummer }.sortedWith(compareByDescending<Fundstelle> { it.tag }.thenByDescending { it.stand })
    }.getOrDefault(emptyList())

    private val NAMENSBEIWERK = setOf("etf", "fund", "trust", "the", "shares", "index", "and")

    private fun namensWoerter(s: String): Set<String> =
        s.lowercase().replace("&", " and ").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ')
            .filter { it.isNotEmpty() && it !in NAMENSBEIWERK }.toSet()

    // Gleicher Fonds nach dem Namen: dieselben Woerter, ohne ETF, Fund, Trust und Satzzeichen, in beliebiger Reihenfolge. Genau gleich,
    // damit "Sprott Copper Miners ETF" nicht die Meldung von "Sprott Junior Copper Miners ETF" bekommt und die Suche keine Serie mit
    // aehnlichem Namen oder einen Fonds, der den Namen nur nennt, als Bestand uebernimmt.
    fun namePasst(gesucht: String, serie: String): Boolean {
        val a = namensWoerter(gesucht)
        return a.size >= 2 && a == namensWoerter(serie)
    }

    // Namen fuer die Suche: der ganze Name, dann ohne ETF oder Fund am Ende; ohne Namen keine Suche
    fun suchnamen(name: String): List<String> {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.length < 5) return emptyList()
        val kurz = n.replace(Regex("\\s+(ETF|Fund)$", RegexOption.IGNORE_CASE), "").trim()
        return listOf(n, kurz).filter { it.length >= 5 }.distinct()
    }

    // US-Kuerzel ohne Boersenendung; nur sie haben einen US-Fonds
    fun usKuerzel(symbol: String): Boolean = symbol.isNotBlank() && !symbol.contains('.') && !symbol.contains('=') && !symbol.contains('^') && !symbol.contains(':')

    fun feedAdresse(serieId: String): String =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=$serieId&type=NPORT-P&dateb=&owner=include&count=10&output=atom"

    fun dokumentAdresse(cik: String, nummer: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${nummer.replace("-", "")}/primary_doc.xml"

    const val LISTE_ADRESSE = "https://www.sec.gov/files/company_tickers_mf.json"
    const val QUELLE_NAME = "SEC EDGAR, Form N-PORT"
    const val QUELLE_SEITE = "https://www.sec.gov/edgar/search/"
}
