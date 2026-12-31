package app.tryfolio.engine

import app.tryfolio.market.Rss

// Combined news notification ("19 neue Schlagzeilen", 19 new headlines): the headlines are kept under a short tag in the
// app's storage, the notification only carries this tag. Before, the IDs of all headlines were in the notification's target
// (at most 20) and the page looked for them in the feeds just loaded: if some were missing, the overview came
// late, incomplete or not at all. With the tag the sheet always shows all headlines of the notification.
object SammelMitteilung {
    // This many combined notifications remain retrievable (older notifications in the bar lose their list first)
    const val MAX_MITTEILUNGEN = 6
    // Upper limit per notification, only as protection against storage growing without bounds
    const val MAX_JE_MITTEILUNG = 500
    const val GUELTIG_MS = 14L * 24 * 3_600_000L

    private val MARKE = Regex("s[0-9a-z]{1,13}")

    fun isMarkerValid(marke: String): Boolean = MARKE.matches(marke)

    // New tag from the time; if it already exists in storage (two notifications in the same millisecond), a counter is added
    fun markOf(jetztMs: Long, text: String = ""): String {
        val vorhanden = markersIn(text)
        var m = "s" + jetztMs.toString(36)
        var n = 0
        while (m in vorhanden) { n++; m = "s" + jetztMs.toString(36) + n.toString(36) }
        return m
    }

    private fun markersIn(text: String): Set<String> = text.lines().mapNotNull { it.split('\t', limit = 3).takeIf { t -> t.size >= 3 }?.get(0) }.toSet()

    private fun withoutSeparators(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Lines "marke, angelegt, zeit, link, titel, quelle"; older and surplus notifications are dropped
    fun addLogEntry(text: String, marke: String, liste: List<Rss.Eintrag>, jetztMs: Long): String {
        val alt = text.lines().filter { it.isNotBlank() }.mapNotNull { z ->
            val t = z.split('\t')
            val angelegt = t.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (t.size < 6 || jetztMs - angelegt > GUELTIG_MS) null else t[0] to z
        }
        val marken = (alt.map { it.first }.distinct() + marke).takeLast(MAX_MITTEILUNGEN).toSet()
        val neu = liste.take(MAX_JE_MITTEILUNG).map { e ->
            listOf(marke, jetztMs.toString(), e.zeit.toString(), e.link, e.titel, e.quellenText).joinToString("\t") { withoutSeparators(it) }
        }
        return (alt.filter { it.first in marken && it.first != marke }.map { it.second } + neu).joinToString("\n")
    }

    // All headlines of the notification in the order in which they were stored (newest first as in the report)
    fun readFrom(text: String, marke: String): List<Rss.Eintrag> = text.lines().mapNotNull { z ->
        val t = z.split('\t')
        if (t.size < 6 || t[0] != marke || t[4].isBlank()) return@mapNotNull null
        Rss.Eintrag(titel = t[4], link = t[3], zeit = t[2].toLongOrNull() ?: 0L, quelle = t[5])
    }
}
