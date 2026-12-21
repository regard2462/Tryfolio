package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.82] Transcript of the earnings call on the quarterly figures from an exhibit of the 8-K (item 2.02) that contains prepared
// remarks (Prepared Remarks, transcript, CFO Commentary). The wording is read, structured by speaker, without judgement and
// without a summary. The press release itself (exhibit 99.1) does not count as a transcript. Without a suitable exhibit the result stays empty.
// Older quarters come from the transcript package (TranskripteHf), which the user loads at the push of a button; newer transcripts come
// from the SEC.
object Transkripte {
    const val MAX_SICHTBAR = 40
    const val QUELLE_SEC = "sec"
    private const val MAX_TEXT = 400_000

    enum class Teil { VORBEREITET, FRAGEN }

    // sprecher empty: paragraph without a recognisable speaker
    class Absatz(val sprecher: String, val rolle: String, val text: String, val teil: Teil)

    // quelle: key of the origin, "sec" (exhibit to the 8-K); further sources carry their own key
    class Protokoll(val datum: String, val absaetze: List<Absatz>, val quelle: String = QUELLE_SEC) {
        val hatFragen: Boolean get() = absaetze.any { it.teil == Teil.FRAGEN }
    }

    private val json = Json { ignoreUnknownKeys = true }

    // File name of the exhibit with prepared remarks from the filing's index; null without one. The press release (99.1) does not count.
    internal fun findExhibitFile(verzeichnis: String): String? = runCatching {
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

    private fun isCapitalizedWord(w: String) = w.firstOrNull()?.isUpperCase() == true
    private val TEILCHEN = setOf("de", "van", "von", "da", "del", "la", "le", "der", "den", "di", "bin", "al", "el")

    // Proper name: one to five words, capitalised (particles such as van allowed), without digits and punctuation except period, hyphen, apostrophe
    private fun looksLikeName(s: String): Boolean {
        val w = s.trim().split(Regex("\\s+"))
        if (w.size !in 1..5 || s.length > 45) return false
        if (!Regex("^[\\p{L}.'\u2019\\-]+( [\\p{L}.'\u2019\\-]+)*$").matches(s.trim())) return false
        return w.all { isCapitalizedWord(it) || it in TEILCHEN } && isCapitalizedWord(w.first()) && isCapitalizedWord(w.last()) && w.none { it.lowercase().trim('.') in KEIN_NAME }
    }

    // Header line of a speaker: "Name - Rolle", "Name, Rolle", "Name (Rolle)" or just the name; pair of name and role, otherwise null
    private fun headerOf(zeile: String, bekannt: Set<String>, fragen: Boolean): Pair<String, String>? {
        val s = zeile.trim().trimEnd(':').trim()
        if (s.isEmpty() || s.length > 110 || s.endsWith(".") || s.endsWith("?") || s.endsWith("!")) return null
        if (s.equals("Operator", true)) return "Operator" to ""
        TRENNER.find(s)?.let { m ->
            val n = s.substring(0, m.range.first).trim(); val r = s.substring(m.range.last + 1).trim()
            if (looksLikeName(n) && r.length in 2..90 && !r.endsWith(".") && (ROLLE.containsMatchIn(r) || (fragen && n.contains(' ') && r.none { it.isDigit() }))) return n to r
        }
        Regex("^(.+?),\\s+(.+)$").find(s)?.let { m ->
            val n = m.groupValues[1].trim(); val r = m.groupValues[2].trim()
            if (looksLikeName(n) && n.contains(' ') && ROLLE.containsMatchIn(r) && r.length <= 90) return n to r
        }
        Regex("^(.+?)\\s*\\((.+)\\)$").find(s)?.let { m ->
            val n = m.groupValues[1].trim(); val r = m.groupValues[2].trim()
            if (looksLikeName(n) && n.contains(' ') && ROLLE.containsMatchIn(r)) return n to r
        }
        if (s.lowercase() in bekannt && looksLikeName(s)) return s to ""
        return null
    }

    // Paragraphs from the plain text (one line per block): one paragraph per change of speaker, section headings split into prepared
    // remarks and Q&A. Lines before the first recognisable speaker stay one paragraph per line without a speaker.
    internal fun paragraphsOf(text: String): List<Absatz> {
        val aus = ArrayList<Absatz>()
        var teil = Teil.VORBEREITET
        var sprecher = ""; var rolle = ""
        val puffer = ArrayList<String>()
        val bekannt = HashMap<String, Pair<String, String>>()
        fun rememberIt(n: String, r: String) { if (r.isNotEmpty()) bekannt[n.lowercase()] = n to r else if (bekannt[n.lowercase()] == null) bekannt[n.lowercase()] = n to "" }
        fun endOf() {
            if (puffer.isEmpty()) return
            val t = puffer.joinToString("\n")
            aus += Absatz(sprecher, rolle, t, teil)
            puffer.clear()
            if (sprecher.equals("Operator", true) && teil == Teil.VORBEREITET && OPERATOR_FRAGEN.containsMatchIn(t) && aus.any { it.sprecher.isNotEmpty() && !it.sprecher.equals("Operator", true) }) teil = Teil.FRAGEN
        }
        for (roh in text.lines()) {
            val z = roh.trim()
            if (z.isEmpty() || SEITE.matches(z)) continue
            if (z.length <= 60 && SEKTION_FRAGEN.matches(z)) { endOf(); teil = Teil.FRAGEN; sprecher = ""; rolle = ""; continue }
            if (z.length <= 60 && SEKTION_VORBEREITET.matches(z)) { endOf(); teil = Teil.VORBEREITET; sprecher = ""; rolle = ""; continue }
            val namen = bekannt.keys
            // Header line alone
            val allein = headerOf(z, namen, teil == Teil.FRAGEN)
            if (allein != null) {
                endOf()
                val b = bekannt[allein.first.lowercase()]
                sprecher = allein.first; rolle = allein.second.ifEmpty { b?.second.orEmpty() }
                rememberIt(sprecher, rolle)
                continue
            }
            // Name: text in one line
            val dp = z.indexOf(": ")
            if (dp in 3..70) {
                val k = headerOf(z.substring(0, dp), namen, teil == Teil.FRAGEN) ?: z.substring(0, dp).takeIf { looksLikeName(it) && it.contains(' ') && it.split(' ').size <= 3 }?.let { it to "" }
                if (k != null) {
                    endOf()
                    val b = bekannt[k.first.lowercase()]
                    sprecher = k.first; rolle = k.second.ifEmpty { b?.second.orEmpty() }
                    rememberIt(sprecher, rolle)
                    puffer += z.substring(dp + 2).trim()
                    continue
                }
            }
            if (sprecher.isEmpty()) { puffer += z; endOf() } else puffer += z
        }
        endOf()
        return aus.filter { it.text.isNotBlank() }
    }

    // Transcript from the exhibit (HTML); null if it is not a transcript: too short, without a reference to a conference or remarks,
    // or neither speakers nor explicit prepared remarks recognisable
    fun readFrom(html: String, datum: String): Protokoll? {
        val text = Investorenbriefe.textFromHtml(html).take(MAX_TEXT)
        if (text.length < 1500) return null
        val kopf = text.take(6000)
        if (!KONFERENZ.containsMatchIn(kopf)) return null
        val a = paragraphsOf(text)
        if (a.size < 3) return null
        val sprecherZahl = a.map { it.sprecher }.filter { it.isNotEmpty() }.distinct().size
        if (sprecherZahl < 1 && !VORBEREITET_HINWEIS.containsMatchIn(kopf)) return null
        return Protokoll(datum, a)
    }

    // Further sources before the SEC (e.g. a dataset with transcripts), registered by the respective version. The first with a hit applies.
    fun interface TranskriptQuelle { suspend fun readFrom(symbol: String): Protokoll? }

    val weitereQuellen: MutableList<TranskriptQuelle> = java.util.concurrent.CopyOnWriteArrayList()

    // Selection: the first transcript with paragraphs from the preferred sources, unless the SEC's is more than seven days newer
    // (the quarter is then missing in the dataset). The SEC reports the day of filing, the dataset that of the conference, hence the tolerance.
    fun pickFrom(vorrang: List<Protokoll?>, sec: Protokoll?): Protokoll? {
        val erstes = vorrang.firstOrNull { it != null && it.absaetze.isNotEmpty() }
        val s = sec?.takeIf { it.absaetze.isNotEmpty() }
        if (erstes == null) return s
        if (s == null) return erstes
        val ts = Politik.dayOf(s.datum); val te = Politik.dayOf(erstes.datum)
        return if (ts > 0 && te > 0 && ts - te > 7L * 24 * 3600 * 1000) s else erstes
    }

    // First paragraphs up to the limit; further only with "Mehr" (one more page per click)
    fun isShown(absaetze: List<Absatz>, bis: Int = MAX_SICHTBAR): List<Absatz> = absaetze.take(bis.coerceAtLeast(0))
}
