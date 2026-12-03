package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Praesidialdokumente aus dem Federal Register [0.77]: Executive Orders, Proklamationen und Memoranden der letzten zwoelf
// Monate (offene Schnittstelle ohne Schluessel, ein Abruf mit allen Eintraegen). Die Schnittstelle liefert bei
// Praesidialdokumenten nur den Titel (Kurzfassung und Themen sind leer), deshalb ergibt sich ein Bezug zu Wertpapieren
// nur aus dem Titel: eine Firma aus dem Katalog mit mindestens zwei Namensteilen oder ein Erzeugnis, das eine feste
// Liste einer Branche zuordnet. Ohne sicheren Bezug steht das Dokument nur in der allgemeinen Liste.
object Praesidialdokumente {
    enum class Art(val code: String) { ERLASS("executive_order"), PROKLAMATION("proclamation"), MEMORANDUM("memorandum") }

    // tag: Tag der Unterzeichnung (JJJJ-MM-TT), sonst der Veroeffentlichung.
    data class Dokument(val nummer: String, val tag: String, val art: Art, val titel: String, val adresse: String, val kurzfassung: String = "")

    // variante 0: die ganze Abfrage mit eckigen Klammern; 1: dieselbe mit kodierten Klammern (manche Zwischenstellen zerlegen rohe
    // Klammern); 2: schlank, nur die Art "Presidential Document" ohne Filter auf die Unterart und mit kleinerer Seite, die Arten filtert das Lesen
    fun adresse(ab: String, variante: Int = 0): String {
        val basis = "https://www.federalregister.gov/api/v1/documents.json?"
        val felder = listOf("title", "document_number", "publication_date", "signing_date", "subtype", "html_url", "abstract")
        val roh = when (variante) {
            2 -> basis + "conditions[type][]=PRESDOCU&conditions[publication_date][gte]=$ab&per_page=500&order=newest" + felder.joinToString("") { "&fields[]=$it" }
            else -> basis + "conditions[type][]=PRESDOCU" +
                Art.entries.joinToString("") { "&conditions[presidential_document_type][]=" + it.code } +
                "&conditions[publication_date][gte]=$ab&per_page=1000&order=newest" + felder.joinToString("") { "&fields[]=$it" }
        }
        return if (variante == 1) roh.replace("[", "%5B").replace("]", "%5D") else roh
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun art(subtype: String): Art? = when (subtype) {
        "Executive Order" -> Art.ERLASS
        "Proclamation" -> Art.PROKLAMATION
        "Memorandum" -> Art.MEMORANDUM
        else -> null
    }

    // Neueste zuerst; Eintraege ohne Titel, Art oder Adresse entfallen. Nur Adressen des Federal Register zaehlen.
    fun lesen(text: String): List<Dokument> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val a = art(s("subtype")) ?: return@mapNotNull null
            val adr = s("html_url").takeIf { it.startsWith("https://www.federalregister.gov/") } ?: return@mapNotNull null
            val titel = s("title").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Dokument(s("document_number"), s("signing_date").ifBlank { s("publication_date") }, a, titel, adr, s("abstract").trim())
        }.sortedWith(compareByDescending<Dokument> { it.tag }.thenByDescending { it.nummer })
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Zuordnung

    // Erzeugnis im Titel, die betroffene Branche nach Yahoo-Branche (industrie) und, wo die Kategorie der App genau
    // dasselbe meint, nach Katalogkategorie (codes). Bergbau und Maschinen sind in der App zu grob und fehlen bewusst.
    class Thema(val id: String, val titel: Regex, val industrie: Regex, val codes: Set<String> = emptySet())

    private fun re(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    val THEMEN: List<Thema> = listOf(
        Thema("STAHL", re("\\bsteel\\b"), re("^steel$")),
        Thema("ALUMINIUM", re("\\baluminum\\b|\\baluminium\\b"), re("^aluminum$")),
        Thema("KUPFER", re("\\bcopper\\b"), re("^copper$")),
        Thema("HALBLEITER", re("\\bsemiconductors?\\b"), re("semiconductor"), setOf("HALBLEITER")),
        Thema("PHARMA", re("\\bpharmaceuticals?\\b"), re("^drug manufacturers"), setOf("PHARMA")),
        Thema("FLUGZEUGE", re("\\bcommercial aircraft\\b|\\bjet engines?\\b"), re("^aerospace & defense$"), setOf("LUFTFAHRT")),
        Thema("DROHNEN", re("\\bunmanned aircraft\\b"), re("^aerospace & defense$"), setOf("LUFTFAHRT")),
        Thema("SOLAR", re("\\bpolysilicon\\b"), re("^solar$")),
        Thema("HOLZ", re("\\btimber\\b|\\blumber\\b"), re("^lumber & wood production$"), setOf("FORST")),
        Thema("DUENGER", re("\\bfertilizers?\\b|\\bphosphate\\b|\\bglyphosate\\b"), re("^agricultural inputs$")),
        Thema("KOHLE", re("\\bcoal\\b"), re("^(thermal|coking) coal$")),
        Thema("OEL_GAS", re("\\boil\\b"), re("^oil & gas"), setOf("OEL_GAS")),
    )

    // Was im Titel (und in der Kurzfassung, falls vorhanden) genannt ist.
    fun themen(d: Dokument): List<Thema> {
        val text = d.titel + " " + d.kurzfassung
        return THEMEN.filter { it.titel.containsMatchIn(text) }
    }

    // Kleinbuchstaben, nur Buchstaben und Ziffern, Woerter einzeln, mit Leerzeichen an beiden Enden.
    // Ohne Regex von Hand: das Muster wurde je Aufruf neu uebersetzt und scheiterte auf knappem Speicher (3800).
    // Die Eingabe ist auf 4000 Zeichen begrenzt, Namen und Titel sind weit kuerzer.
    private const val NORM_MAX = 4000

    internal fun norm(s: String): String {
        val b = StringBuilder(minOf(s.length, NORM_MAX) + 2)
        b.append(' ')
        var luecke = true
        for (c in s.lowercase().take(NORM_MAX)) {
            if (c.isLetterOrDigit()) { b.append(c); luecke = false }
            else if (!luecke) { b.append(' '); luecke = true }
        }
        if (!luecke) b.append(' ')
        return b.toString()
    }

    // Firmen aus namen, deren Name mit mindestens zwei Woertern im Titel vorkommt. Einzelwort-Namen („Visa“, „Next“)
    // treffen auch gewoehnliche Woerter und zaehlen nicht.
    fun firmen(d: Dokument, namen: Collection<String>): List<String> = firmenVorbereitet(d, vorbereiten(namen))

    // Namen einmal normalisieren (nur mit mindestens zwei Woertern und acht Zeichen), nicht je Dokument neu.
    fun vorbereiten(namen: Collection<String>): List<Pair<String, String>> = namen.mapNotNull { n ->
        val k = norm(n)
        if (k.trim().split(' ').size >= 2 && k.trim().length >= 8) n to k else null
    }

    fun firmenVorbereitet(d: Dokument, vorbereitet: List<Pair<String, String>>): List<String> {
        val text = norm(d.titel + " " + d.kurzfassung)
        return vorbereitet.filter { text.contains(it.second) }.map { it.first }.distinct()
    }

    // Bezug eines Dokuments zu einem Wert: Firma im Titel oder Branche der Aktie laut Themen.
    class Bezug(val firma: Boolean, val themen: List<Thema>)

    fun bezug(d: Dokument, name: String, industrie: String, katalogCode: String): Bezug? {
        val firma = firmen(d, listOf(name)).isNotEmpty()
        val t = themen(d).filter { th ->
            if (industrie.isNotBlank()) th.industrie.containsMatchIn(industrie.trim()) else katalogCode in th.codes
        }
        return if (firma || t.isNotEmpty()) Bezug(firma, t) else null
    }

    // Dokumente der letzten zwoelf Monate (ab ist der erste gueltige Tag) mit Bezug zum Wert, neueste zuerst.
    fun fuerWert(liste: List<Dokument>, ab: String, name: String, industrie: String, katalogCode: String): List<Pair<Dokument, Bezug>> =
        liste.filter { it.tag >= ab }.mapNotNull { d -> bezug(d, name, industrie, katalogCode)?.let { d to it } }

    // ------------------------------------------------------------ Abruf

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    @Volatile private var stand: Pair<Long, List<Dokument>>? = null
    private const val GUELTIG_MS = 6 * 3_600_000L

    // Dokumente ab einem Tag (JJJJ-MM-TT), sechs Stunden im Speicher; null bei Netzfehlern.
    suspend fun laden(ab: String, jetzt: Long = System.currentTimeMillis()): List<Dokument>? = sperre.withLock {
        stand?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // Zweiter Versuch nach kurzer Pause: Beim ersten Oeffnen der Regierungsseite laufen die Abrufe der Meldungen zugleich, der
        // erste Abruf kam dabei oft nicht durch und die Zeile stand auf "nicht geladen", bis man neu versuchte (2510)
        var liste: List<Dokument> = emptyList()
        for (versuch in 0 until 3) {
            if (versuch > 0) kotlinx.coroutines.delay(1_500L * versuch)
            // Jeder Versuch nimmt eine andere Form der Anfrage: ein dauerhaft scheiternder Abruf gleicher Form wird nie besser
            val a = runCatching { api.anfrage(adresse(ab, versuch), max = 3_000_000) }.getOrNull()
            if (a == null || !a.ok) continue
            liste = lesen(a.text.orEmpty())
            if (liste.isNotEmpty()) break
        }
        if (liste.isEmpty()) return@withLock null
        stand = jetzt to liste
        liste
    }
}
