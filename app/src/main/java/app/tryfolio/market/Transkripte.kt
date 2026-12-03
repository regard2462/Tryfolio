package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.82] Protokoll der Telefonkonferenz zu den Quartalszahlen aus einer Anlage der 8-K (Punkt 2.02), die vorbereitete Aussagen
// enthaelt (Prepared Remarks, Transkript, CFO Commentary). Gelesen wird der Wortlaut, gegliedert nach Sprechern, ohne Urteil und
// ohne Zusammenfassung. Die Pressemitteilung selbst (Anlage 99.1) gilt nicht als Protokoll. Ohne passende Anlage bleibt das Ergebnis leer.
// Aeltere Quartale kommen aus dem Transkriptpaket (TranskripteHf), das der Nutzer auf Knopfdruck laedt; juengere Protokolle kommen
// von der SEC.
object Transkripte {
    const val MAX_SICHTBAR = 40
    const val QUELLE_SEC = "sec"
    private const val MAX_TEXT = 400_000

    enum class Teil { VORBEREITET, FRAGEN }

    // sprecher leer: Absatz ohne erkennbaren Sprecher
    class Absatz(val sprecher: String, val rolle: String, val text: String, val teil: Teil)

    // quelle: Schluessel der Herkunft, "sec" (Anlage zur 8-K); weitere Quellen tragen ihren eigenen Schluessel
    class Protokoll(val datum: String, val absaetze: List<Absatz>, val quelle: String = QUELLE_SEC) {
        val hatFragen: Boolean get() = absaetze.any { it.teil == Teil.FRAGEN }
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Dateiname der Anlage mit vorbereiteten Aussagen aus dem Verzeichnis der Einreichung; null ohne. Die Pressemitteilung (99.1) zaehlt nicht.
    internal fun anlage(verzeichnis: String): String? = runCatching {
        val namen = json.parseToJsonElement(verzeichnis).jsonObject["directory"]?.jsonObject?.get("item")?.jsonArray
            ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.orEmpty()
            .filter { it.endsWith(".htm", true) || it.endsWith(".html", true) }
            .filter { n -> !Regex("(?i)(index|^R\\d+\\.htm|^[a-z]+-\\d{8}\\.htm$|presentation|slides|deck)").containsMatchIn(n) }
        namen.firstOrNull { Regex("(?i)(remarks|transcript|script|commentary|prepared)").containsMatchIn(it) }
            ?: namen.firstOrNull { Regex("(?i)ex-?99[-_.]?[2-9]").containsMatchIn(it) }
    }.getOrNull()

    private val SEKTION_FRAGEN = Regex("(?i)^(question[- ]and[- ]answer( session)?|questions? (and|&) answers?( session)?|q\\s?&\\s?a( session)?)\\W*$")
    private val SEKTION_VORBEREITET = Regex("(?i)^(prepared remarks|(management'?s? )?prepared (remarks|statements?)|management remarks)\\W*$")
    private val OPERATOR_FRAGEN = Regex("(?i)(question-and-answer|first question|take (your|our) questions|open (up )?the (line|call)|for questions)")
    private val ROLLE = Regex("(?i)\\b(chief|officer|ceo|cfo|coo|cto|cio|president|vice|chair(man|woman|person)?|director|head|treasurer|controller|investor relations|ir|analyst|founder|partner|managing|senior|executive|secretary|svp|evp|vp|principal|strategist|associate|general manager)\\b")
    private val KONFERENZ = Regex("(?i)(prepared remarks|transcript|conference call|earnings call|commentary|script)")
    private val VORBEREITET_HINWEIS = Regex("(?i)(prepared remarks|transcript|script|commentary)")
    private val SEITE = Regex("(?i)^(page\\s+)?\\d{1,3}$|^copyright\\b.*|^\\u00a9.*")
    private val KEIN_NAME = setOf(
        "note", "notes", "safe", "harbor", "statements", "looking", "results", "revenue", "highlights", "outlook", "guidance", "forward",
        "financial", "operating", "business", "summary", "total", "table", "source", "important", "disclaimer", "contacts", "contact",
    )
    private val TRENNER = Regex("\\s+(?:--|\u2014|\u2013|-)\\s+")

    private fun grossWort(w: String) = w.firstOrNull()?.isUpperCase() == true
    private val TEILCHEN = setOf("de", "van", "von", "da", "del", "la", "le", "der", "den", "di", "bin", "al", "el")

    // Eigenname: ein bis fuenf Woerter, gross geschrieben (Partikel wie van erlaubt), ohne Ziffern und Satzzeichen ausser Punkt, Bindestrich, Apostroph
    private fun istName(s: String): Boolean {
        val w = s.trim().split(Regex("\\s+"))
        if (w.size !in 1..5 || s.length > 45) return false
        if (!Regex("^[\\p{L}.'\u2019\\-]+( [\\p{L}.'\u2019\\-]+)*$").matches(s.trim())) return false
        return w.all { grossWort(it) || it in TEILCHEN } && grossWort(w.first()) && grossWort(w.last()) && w.none { it.lowercase().trim('.') in KEIN_NAME }
    }

    // Kopfzeile eines Sprechers: "Name - Rolle", "Name, Rolle", "Name (Rolle)" oder nur der Name; Paar aus Name und Rolle, sonst null
    private fun kopf(zeile: String, bekannt: Set<String>, fragen: Boolean): Pair<String, String>? {
        val s = zeile.trim().trimEnd(':').trim()
        if (s.isEmpty() || s.length > 110 || s.endsWith(".") || s.endsWith("?") || s.endsWith("!")) return null
        if (s.equals("Operator", true)) return "Operator" to ""
        TRENNER.find(s)?.let { m ->
            val n = s.substring(0, m.range.first).trim(); val r = s.substring(m.range.last + 1).trim()
            if (istName(n) && r.length in 2..90 && !r.endsWith(".") && (ROLLE.containsMatchIn(r) || (fragen && n.contains(' ') && r.none { it.isDigit() }))) return n to r
        }
        Regex("^(.+?),\\s+(.+)$").find(s)?.let { m ->
            val n = m.groupValues[1].trim(); val r = m.groupValues[2].trim()
            if (istName(n) && n.contains(' ') && ROLLE.containsMatchIn(r) && r.length <= 90) return n to r
        }
        Regex("^(.+?)\\s*\\((.+)\\)$").find(s)?.let { m ->
            val n = m.groupValues[1].trim(); val r = m.groupValues[2].trim()
            if (istName(n) && n.contains(' ') && ROLLE.containsMatchIn(r)) return n to r
        }
        if (s.lowercase() in bekannt && istName(s)) return s to ""
        return null
    }

    // Absaetze aus dem Klartext (eine Zeile je Block): je Sprecherwechsel ein Absatz, Abschnittsueberschriften teilen in vorbereitete
    // Aussagen und Fragerunde. Zeilen vor dem ersten erkennbaren Sprecher bleiben je Zeile ein Absatz ohne Sprecher.
    internal fun absaetze(text: String): List<Absatz> {
        val aus = ArrayList<Absatz>()
        var teil = Teil.VORBEREITET
        var sprecher = ""; var rolle = ""
        val puffer = ArrayList<String>()
        val bekannt = HashMap<String, Pair<String, String>>()
        fun merken(n: String, r: String) { if (r.isNotEmpty()) bekannt[n.lowercase()] = n to r else if (bekannt[n.lowercase()] == null) bekannt[n.lowercase()] = n to "" }
        fun ende() {
            if (puffer.isEmpty()) return
            val t = puffer.joinToString("\n")
            aus += Absatz(sprecher, rolle, t, teil)
            puffer.clear()
            if (sprecher.equals("Operator", true) && teil == Teil.VORBEREITET && OPERATOR_FRAGEN.containsMatchIn(t) && aus.any { it.sprecher.isNotEmpty() && !it.sprecher.equals("Operator", true) }) teil = Teil.FRAGEN
        }
        for (roh in text.lines()) {
            val z = roh.trim()
            if (z.isEmpty() || SEITE.matches(z)) continue
            if (z.length <= 60 && SEKTION_FRAGEN.matches(z)) { ende(); teil = Teil.FRAGEN; sprecher = ""; rolle = ""; continue }
            if (z.length <= 60 && SEKTION_VORBEREITET.matches(z)) { ende(); teil = Teil.VORBEREITET; sprecher = ""; rolle = ""; continue }
            val namen = bekannt.keys
            // Kopfzeile allein
            val allein = kopf(z, namen, teil == Teil.FRAGEN)
            if (allein != null) {
                ende()
                val b = bekannt[allein.first.lowercase()]
                sprecher = allein.first; rolle = allein.second.ifEmpty { b?.second.orEmpty() }
                merken(sprecher, rolle)
                continue
            }
            // Name: Text in einer Zeile
            val dp = z.indexOf(": ")
            if (dp in 3..70) {
                val k = kopf(z.substring(0, dp), namen, teil == Teil.FRAGEN) ?: z.substring(0, dp).takeIf { istName(it) && it.contains(' ') && it.split(' ').size <= 3 }?.let { it to "" }
                if (k != null) {
                    ende()
                    val b = bekannt[k.first.lowercase()]
                    sprecher = k.first; rolle = k.second.ifEmpty { b?.second.orEmpty() }
                    merken(sprecher, rolle)
                    puffer += z.substring(dp + 2).trim()
                    continue
                }
            }
            if (sprecher.isEmpty()) { puffer += z; ende() } else puffer += z
        }
        ende()
        return aus.filter { it.text.isNotBlank() }
    }

    // Protokoll aus der Anlage (HTML); null, wenn sie kein Protokoll ist: zu kurz, ohne Hinweis auf Konferenz oder Aussagen,
    // oder weder Sprecher noch ausdrueckliche vorbereitete Aussagen erkennbar
    fun lesen(html: String, datum: String): Protokoll? {
        val text = Investorenbriefe.htmlText(html).take(MAX_TEXT)
        if (text.length < 1500) return null
        val kopf = text.take(6000)
        if (!KONFERENZ.containsMatchIn(kopf)) return null
        val a = absaetze(text)
        if (a.size < 3) return null
        val sprecherZahl = a.map { it.sprecher }.filter { it.isNotEmpty() }.distinct().size
        if (sprecherZahl < 1 && !VORBEREITET_HINWEIS.containsMatchIn(kopf)) return null
        return Protokoll(datum, a)
    }

    // Weitere Quellen vor der SEC (z. B. ein Datensatz mit Transkripten), von der jeweiligen Fassung angemeldet. Die erste mit Treffer gilt.
    fun interface TranskriptQuelle { suspend fun lesen(symbol: String): Protokoll? }

    val weitereQuellen: MutableList<TranskriptQuelle> = java.util.concurrent.CopyOnWriteArrayList()

    // Auswahl: das erste Protokoll mit Absaetzen aus den vorrangigen Quellen, es sei denn, das der SEC ist mehr als sieben Tage juenger
    // (das Quartal fehlt dann im Datensatz). Die SEC meldet den Tag der Einreichung, der Datensatz den der Konferenz, daher die Toleranz.
    fun waehlen(vorrang: List<Protokoll?>, sec: Protokoll?): Protokoll? {
        val erstes = vorrang.firstOrNull { it != null && it.absaetze.isNotEmpty() }
        val s = sec?.takeIf { it.absaetze.isNotEmpty() }
        if (erstes == null) return s
        if (s == null) return erstes
        val ts = Politik.tag(s.datum); val te = Politik.tag(erstes.datum)
        return if (ts > 0 && te > 0 && ts - te > 7L * 24 * 3600 * 1000) s else erstes
    }

    // Ersten Absaetze bis zur Grenze; weiter nur mit "Mehr" (je Klick eine weitere Seite)
    fun sichtbar(absaetze: List<Absatz>, bis: Int = MAX_SICHTBAR): List<Absatz> = absaetze.take(bis.coerceAtLeast(0))
}
