package app.tryfolio.engine

import app.tryfolio.market.Rss
import kotlin.math.abs

// Faltet inhaltsgleiche oder stark aehnliche Schlagzeilen aus mehreren Feeds innerhalb eines
// Zeitfensters zu einer Hauptmeldung plus Liste weiterer Quellen zusammen.
object NewsFaltung084 {

    const val FENSTER_MS = 48L * 3_600_000L
    const val SCHWELLE = 0.55
    const val MIN_GEMEINSAM = 3

    data class Gefaltet(
        val haupt: Rss.Eintrag,
        val weitere: List<Rss.Eintrag> = emptyList(),
    )

    private val POSSESSIV = Regex("['\u2019]s\\b")
    private val TRENNER = Regex("[^\\p{L}\\p{Nd}]+")

    // Kurze Fuellwoerter auf Deutsch und Englisch, die keinen eigenstaendigen Themenkern tragen.
    // Laender- und Themenkuerzel wie "us", "eu", "uk", "ki", "ai" bleiben bewusst erhalten.
    private val STOPPWOERTER = setOf(
        // Deutsch
        "ab", "aber", "alle", "alles", "als", "am", "an", "ans", "auch", "auf", "aus",
        "bei", "beim", "berichtet", "bis", "da", "das", "dem", "den", "der", "des",
        "diese", "dieser", "dieses", "durch", "ein", "eine", "einem", "einen", "einer", "eines",
        "er", "es", "etwa", "fast", "fuer", "gegen", "gestern", "hat", "hatte", "hatten", "haben",
        "heute", "ihr", "ihre", "ihrer", "im", "immer", "in", "ins", "ist", "jetzt",
        "kann", "knapp", "koennen", "laut", "man", "mehr", "meldet", "mit", "morgen", "muss", "muessen",
        "nach", "neue", "neuen", "neuer", "neues", "nicht", "noch", "nur", "ob", "oder", "ohne",
        "rund", "sagt", "sagte", "schon", "sehr", "sein", "seine", "seiner", "seit", "sich", "sie", "sind",
        "so", "soll", "sollen", "trotz", "ueber", "um", "und", "unter", "vom", "von", "vor",
        "waehrend", "war", "waren", "was", "wegen", "wer", "werden", "wie", "wieder", "will", "wir", "wird",
        "wo", "wollen", "wurde", "wurden", "zu", "zum", "zur", "zwischen",
        // Englisch
        "about", "above", "after", "against", "ahead", "all", "also", "amid", "an", "and", "any", "are", "as", "at",
        "be", "been", "before", "being", "below", "between", "both", "but", "by",
        "can", "could", "do", "during", "each", "few", "for", "from",
        "had", "has", "have", "he", "her", "here", "him", "his", "how",
        "if", "in", "into", "is", "it", "its", "just",
        "may", "might", "more", "most", "must", "my",
        "new", "no", "nor", "not", "now", "of", "off", "on", "only", "onto", "or", "other", "our", "out", "over",
        "report", "reported", "reports",
        "said", "say", "says", "she", "should", "so", "some", "such",
        "than", "that", "the", "their", "them", "there", "these", "they", "this", "those", "through", "to", "too",
        "under", "up", "very",
        "was", "we", "were", "what", "when", "where", "which", "who", "whom", "why", "will", "with", "within", "without", "would",
        "yet", "you", "your",
    )

    // Generische Finanz-, Termin- und Vorlagenwoerter, die allein keine inhaltliche Dublette begruenden.
    private val VORLAGEN_WOERTER = setOf(
        "q1", "q2", "q3", "q4", "fy", "ytd", "yoy", "qoq", "mom",
        "am", "pm", "et", "est", "edt", "pt", "pst", "pdt", "ct", "cst", "gmt", "utc", "cet", "cest", "mez", "mesz",
        "quarter", "quarterly", "annual", "fiscal", "year", "month", "week", "today", "tomorrow", "yesterday",
        "quartal", "geschaeftsjahr", "jahr", "monat", "woche",
        "earnings", "conference", "call", "webcast", "transcript", "release", "results", "result",
        "financial", "financials", "guidance", "outlook", "update", "preview", "recap", "summary",
        "dividend", "dividends", "payout", "yield", "dividende",
        "price", "target", "rating", "reiterates", "maintains", "raises", "lowers", "initiates", "kursziel",
        "sec", "filing", "filings", "form", "8k", "10k", "10q", "6k", "20f", "13f", "13d", "13g",
        "shares", "share", "stock", "stocks", "equity", "equities", "aktie", "aktien",
        "announces", "announced", "announce", "files", "filed", "schedules", "scheduled", "hosts", "host",
        "set", "date", "time", "inc", "corp", "corporation", "ltd", "plc", "group", "holdings", "holding", "technologies", "company", "co",
        "ergebnisse", "zahlen", "quartalszahlen", "bericht", "telefonkonferenz", "hauptversammlung",
    )

    // Zerlegt eine Schlagzeile in normalisierte, aussagekraeftige Wort-Tokens.
    fun tokens(titel: String): Set<String> {
        val klein = titel.lowercase()
            .replace("\u00E4", "ae")
            .replace("\u00F6", "oe")
            .replace("\u00FC", "ue")
            .replace("\u00DF", "ss")
            .replace(POSSESSIV, "")
        val teile = TRENNER.split(klein)
        val ergebnis = LinkedHashSet<String>()
        for (w in teile) {
            if (w.length < 2) continue
            if (w in STOPPWOERTER) continue
            ergebnis.add(w)
        }
        return ergebnis
    }

    // Jaccard-Aehnlichkeit zweier Token-Mengen.
    fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var schnitt = 0
        val kleiner = if (a.size <= b.size) a else b
        val groesser = if (a.size <= b.size) b else a
        for (t in kleiner) if (t in groesser) schnitt++
        val vereinigung = a.size + b.size - schnitt
        return if (vereinigung == 0) 0.0 else schnitt.toDouble() / vereinigung.toDouble()
    }

    // Prueft, ob zwei Schlagzeilen als Dubletten derselben Meldung gelten.
    fun aehnlich(
        a: Rss.Eintrag,
        b: Rss.Eintrag,
        fensterMs: Long = FENSTER_MS,
        schwelle: Double = SCHWELLE,
        minGemeinsam: Int = MIN_GEMEINSAM,
    ): Boolean {
        if (gleicheQuelle(a, b)) return false
        if (!imZeitfenster(a.zeit, b.zeit, fensterMs)) return false
        val tokA = tokens(a.titel)
        val tokB = tokens(b.titel)
        return tokensAehnlich(tokA, kernTokens(tokA), tokB, kernTokens(tokB), schwelle, minGemeinsam)
    }

    private fun quelleNorm(e: Rss.Eintrag): String =
        e.herausgeber.ifBlank { e.quelle }.trim().lowercase().removePrefix("www.")

    private fun gleicheQuelle(a: Rss.Eintrag, b: Rss.Eintrag): Boolean {
        val qa = quelleNorm(a)
        val qb = quelleNorm(b)
        return qa.isNotEmpty() && qa == qb
    }

    private fun istZahl(w: String): Boolean = w.all { it.isDigit() }

    private fun kernTokens(tok: Set<String>): List<String> =
        tok.filter { it !in VORLAGEN_WOERTER && !istZahl(it) }

    private fun imZeitfenster(zeitA: Long, zeitB: Long, fensterMs: Long): Boolean {
        if (zeitA <= 0L && zeitB <= 0L) return true
        if (zeitA <= 0L || zeitB <= 0L) return false
        return abs(zeitA - zeitB) <= fensterMs
    }

    private fun tokensAehnlich(
        a: Set<String>,
        kernA: List<String>,
        b: Set<String>,
        kernB: List<String>,
        schwelle: Double,
        minGemeinsam: Int,
    ): Boolean {
        if (a.size < minGemeinsam || b.size < minGemeinsam) return false
        if (kernA.isEmpty() || kernB.isEmpty()) return false
        val kopfA = kernA.take(2)
        val kopfB = kernB.take(2)
        if (kernA.first() !in kopfB && kernB.first() !in kopfA) return false
        if (jaccard(kernA.toSet(), kernB.toSet()) < schwelle) return false
        var schnitt = 0
        val kleiner = if (a.size <= b.size) a else b
        val groesser = if (a.size <= b.size) b else a
        for (t in kleiner) if (t in groesser) schnitt++
        if (schnitt < minGemeinsam) return false
        val vereinigung = a.size + b.size - schnitt
        return vereinigung > 0 && schnitt.toDouble() / vereinigung.toDouble() >= schwelle
    }

    private class Gruppe(
        val repTokens: Set<String>,
        val repKern: List<String>,
        val quellen: MutableSet<String>,
        var referenzZeit: Long,
        val mitglieder: MutableList<Rss.Eintrag>,
    )

    // Faltet Dubletten in einer Nachrichtenliste zusammen. Die Reihenfolge der Hauptmeldungen folgt
    // der Eingabeliste (neueste zuerst).
    fun falten(
        liste: List<Rss.Eintrag>,
        fensterMs: Long = FENSTER_MS,
        schwelle: Double = SCHWELLE,
        minGemeinsam: Int = MIN_GEMEINSAM,
    ): List<Gefaltet> {
        if (liste.size <= 1) return liste.map { Gefaltet(it) }
        val gruppen = ArrayList<Gruppe>(liste.size)
        for (e in liste) {
            val tok = tokens(e.titel)
            val kern = kernTokens(tok)
            val q = quelleNorm(e)
            var zugeordnet = false
            if (tok.size >= minGemeinsam && kern.isNotEmpty()) {
                for (g in gruppen) {
                    if (q.isNotEmpty() && q in g.quellen) continue
                    if (imZeitfenster(g.referenzZeit, e.zeit, fensterMs) &&
                        tokensAehnlich(g.repTokens, g.repKern, tok, kern, schwelle, minGemeinsam)
                    ) {
                        g.mitglieder.add(e)
                        if (q.isNotEmpty()) g.quellen.add(q)
                        if (e.zeit > g.referenzZeit) g.referenzZeit = e.zeit
                        zugeordnet = true
                        break
                    }
                }
            }
            if (!zugeordnet) {
                val qs = mutableSetOf<String>()
                if (q.isNotEmpty()) qs.add(q)
                gruppen.add(Gruppe(tok, kern, qs, e.zeit, mutableListOf(e)))
            }
        }
        return gruppen.map { g ->
            if (g.mitglieder.size == 1) {
                Gefaltet(g.mitglieder[0])
            } else {
                val geordnet = g.mitglieder.sortedWith(HAUPT_VERGLEICH)
                Gefaltet(haupt = geordnet.first(), weitere = geordnet.drop(1))
            }
        }
    }

    private fun istWeiterleitung(link: String): Boolean =
        link.contains("://news.google.com/", ignoreCase = true)

    // Bevorzugt direkte Links vor Google-Weiterleitungen, dann neueste Zeit, dann Anriss vorhanden.
    private val HAUPT_VERGLEICH = Comparator<Rss.Eintrag> { a, b ->
        val aDirekt = if (istWeiterleitung(a.link)) 1 else 0
        val bDirekt = if (istWeiterleitung(b.link)) 1 else 0
        if (aDirekt != bDirekt) return@Comparator aDirekt - bDirekt
        if (a.zeit != b.zeit) return@Comparator b.zeit.compareTo(a.zeit)
        val aText = if (a.zusammenfassung.isNotBlank()) 0 else 1
        val bText = if (b.zusammenfassung.isNotBlank()) 0 else 1
        if (aText != bText) return@Comparator aText - bText
        val aQuelle = if (a.herausgeber.isNotBlank()) 0 else 1
        val bQuelle = if (b.herausgeber.isNotBlank()) 0 else 1
        aQuelle - bQuelle
    }
}
