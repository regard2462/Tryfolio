package app.tryfolio.engine

import app.tryfolio.market.BerichtText
import app.tryfolio.market.Transkripte

// Excerpts from the annual report (10-K) and the transcript of the conference call that the explainer sends along with a question.
// Selection is local via keywords: words of the question (German questions also in English via a small word list) against
// the words of each passage, without a library and without network. Each passage carries a mark with source and part so that the answer
// can say where it comes from. The report is only available as an extract (business, segments, competition, risk headings).
object ErklaererAusschnitte {
    // Maximum number of characters of all excerpts of a message and per passage; the first message shares MAX_KONTEXT with the numbers
    const val MAX_AUSSCHNITTE = 4_500
    const val MAX_JE_STELLE = 900

    // Without a matching passage and without a question (first round) only the start of the description is there
    private const val MAX_UEBERBLICK = 1_200

    class Stelle(val marke: String, val text: String)

    // All passages in reading order: report (business, segments, competition, risks), then the transcript
    fun placesOf(firma: BerichtText.Firmentext?, protokoll: Transkripte.Protokoll?): List<Stelle> {
        val aus = ArrayList<Stelle>()
        if (firma != null) {
            val kopf = firma.form + (if (firma.eingang.isNotBlank()) " ${firma.eingang}" else "")
            firma.geschaeft.filter { it.isNotBlank() }.forEach { aus += Stelle("$kopf, Business", it.trim()) }
            firma.segmente.forEach { (n, t) -> if (t.isNotBlank()) aus += Stelle("$kopf, Segment $n", t.trim()) }
            if (firma.wettbewerbSatz.isNotBlank()) aus += Stelle("$kopf, Competition", firma.wettbewerbSatz.trim())
            else if (firma.wettbewerber.isNotEmpty()) aus += Stelle("$kopf, Competition", firma.wettbewerber.joinToString(", "))
            firma.risiken.filter { it.isNotBlank() }.forEach { aus += Stelle("$kopf, Risk factors", it.trim()) }
        }
        if (protokoll != null) {
            val kopf = "Earnings call" + (if (protokoll.datum.isNotBlank()) " ${protokoll.datum}" else "")
            protokoll.absaetze.forEach { a ->
                val teil = if (a.teil == Transkripte.Teil.VORBEREITET) "prepared remarks" else "Q&A"
                val wer = if (a.sprecher.isNotBlank()) ", ${a.sprecher}" else ""
                if (a.text.isNotBlank()) aus += Stelle("$kopf, $teil$wer", a.text.replace('\n', ' ').trim())
            }
        }
        return aus
    }

    // The passages best matching the question as text, per line "[Marke] Wortlaut", at most grenze characters. Empty without a hit;
    // for an empty question (first round) the start of the description.
    fun pickFrom(frage: String, stellen: List<Stelle>, grenze: Int = MAX_AUSSCHNITTE): String {
        if (stellen.isEmpty() || grenze <= 0) return ""
        val suche = searchStems(frage)
        if (suche.isEmpty()) {
            if (frage.isNotBlank()) return ""
            return linesFor(stellen.take(3), minOf(grenze, MAX_UEBERBLICK))
        }
        // A hit in the wording counts double, one only in the mark (source and part) single
        val bewertet = stellen.mapIndexedNotNull { i, s ->
            val imText = wordStems(s.text)
            val inMarke = wordStems(s.marke)
            val punkte = suche.sumOf { w -> (if (w in imText) 2 else if (w in inMarke) 1 else 0).toInt() }
            if (punkte == 0) null else Triple(i, punkte, s)
        }
        if (bewertet.isEmpty()) return ""
        // Only the passages with the best score, on a tie the earlier ones first; output is in reading order
        val beste = bewertet.maxOf { it.second }
        val gewaehlt = ArrayList<Triple<Int, Int, Stelle>>()
        var rest = grenze
        for (b in bewertet.filter { it.second == beste }.sortedWith(compareByDescending<Triple<Int, Int, Stelle>> { it.second }.thenBy { it.first })) {
            val laenge = zeile(b.third).length + 1
            if (laenge > rest) { if (gewaehlt.isEmpty()) gewaehlt += b; break }
            gewaehlt += b
            rest -= laenge
        }
        return linesFor(gewaehlt.sortedBy { it.first }.map { it.third }, grenze)
    }

    private fun zeile(s: Stelle): String = "[${s.marke}] " + s.text.take(MAX_JE_STELLE)

    private fun linesFor(l: List<Stelle>, grenze: Int): String = l.joinToString("\n") { zeile(it) }.take(grenze)

    // ------------------------------------------------------------ Words

    private val FUELL = setOf(
        "der", "die", "das", "den", "dem", "des", "ein", "eine", "einer", "einen", "und", "oder", "ist", "sind", "was", "wie", "wer",
        "wo", "warum", "wieso", "welche", "welcher", "welches", "hat", "haben", "wird", "werden", "gibt", "mit", "von", "vom", "zum",
        "zur", "fuer", "auf", "aus", "bei", "nach", "ueber", "sich", "auch", "nicht", "mir", "mich", "bitte", "sagt", "sagen", "the",
        "and", "are", "was", "what", "how", "why", "who", "which", "does", "did", "has", "have", "will", "for", "with", "from", "about",
        "this", "that", "these", "those", "its", "their", "they", "company", "firma", "unternehmen", "aktie",
    )

    // German word starts (without umlauts) to English terms of the reports
    private val UEBERSETZUNG: List<Pair<String, List<String>>> = listOf(
        "risik" to listOf("risk"), "gefahr" to listOf("risk", "threat"), "wettbewerb" to listOf("competition", "competitor", "compete"),
        "konkurr" to listOf("competition", "competitor"), "umsatz" to listOf("revenue", "sales"), "erloes" to listOf("revenue"),
        "gewinn" to listOf("earnings", "profit", "income"), "ergebnis" to listOf("results", "earnings"), "marge" to listOf("margin"),
        "ausblick" to listOf("outlook", "guidance", "expect"), "prognose" to listOf("outlook", "guidance", "forecast"),
        "geschaeft" to listOf("business"), "segment" to listOf("segment"), "sparte" to listOf("segment"), "produkt" to listOf("product"),
        "kunde" to listOf("customer"), "lieferant" to listOf("supplier"), "lieferkett" to listOf("supply", "chain"),
        "schulden" to listOf("debt"), "verschuld" to listOf("debt"), "kredit" to listOf("credit", "loan"), "zins" to listOf("interest", "rate"),
        "wachstum" to listOf("growth"), "kosten" to listOf("cost", "expense"), "ausgaben" to listOf("expense", "spending"),
        "investition" to listOf("investment", "capital"), "dividend" to listOf("dividend"), "rueckkauf" to listOf("repurchase", "buyback"),
        "aktienrueckkauf" to listOf("repurchase", "buyback"), "mitarbeiter" to listOf("employee"), "personal" to listOf("employee", "workforce"),
        "regulier" to listOf("regulation", "regulatory"), "gesetz" to listOf("law", "legal"), "klage" to listOf("litigation", "lawsuit"),
        "zoll" to listOf("tariff"), "zoelle" to listOf("tariff"), "waehrung" to listOf("currency", "foreign"), "inflation" to listOf("inflation"),
        "cyber" to listOf("cyber", "security"), "klima" to listOf("climate"), "uebernahme" to listOf("acquisition", "merger"),
        "kuenstliche" to listOf("artificial", "intelligence"), "nachfrage" to listOf("demand"), "preis" to listOf("price", "pricing"),
        "patent" to listOf("patent"), "lizenz" to listOf("license"), "steuer" to listOf("tax"), "bargeld" to listOf("cash"),
        "cashflow" to listOf("cash", "flow"), "quartal" to listOf("quarter"), "analyst" to listOf("analyst"), "frage" to listOf("question"),
    )

    private fun normal(t: String): String = t.lowercase().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")

    private fun wordList(t: String): List<String> =
        Regex("[a-z0-9]{3,}").findAll(normal(t)).map { it.value }.filter { it !in FUELL }.toList()

    // Word stem: plural s removed and shortened to six characters so that risk, risks and competitor, competition find each other
    private fun stemOf(w: String): String = (if (w.length > 3 && w.endsWith("s")) w.dropLast(1) else w).take(6)

    private fun wordStems(t: String): Set<String> = wordList(t).map(::stemOf).toSet()

    private fun searchStems(frage: String): Set<String> {
        val aus = LinkedHashSet<String>()
        for (w in wordList(frage)) {
            aus += stemOf(w)
            UEBERSETZUNG.firstOrNull { w.startsWith(it.first) }?.second?.forEach { e -> wordList(e).forEach { aus += stemOf(it) } }
        }
        return aus
    }
}
