package app.tryfolio.engine

import app.tryfolio.market.Rss

// Sammelmitteilung der Nachrichten ("19 neue Schlagzeilen"): die Schlagzeilen liegen unter einer kurzen Marke im
// Speicher der App, die Mitteilung traegt nur diese Marke. Vorher standen die Kennungen aller Schlagzeilen im Ziel der
// Mitteilung (hoechstens 20) und die Seite suchte sie in den gerade geladenen Feeds: fehlten einige, kam die Uebersicht
// spaet, unvollstaendig oder gar nicht. Mit der Marke zeigt das Blatt immer alle Schlagzeilen der Mitteilung.
object SammelMitteilung {
    // So viele Sammelmitteilungen bleiben abrufbar (aeltere Mitteilungen in der Leiste verlieren ihre Liste zuerst)
    const val MAX_MITTEILUNGEN = 6
    // Obergrenze je Mitteilung, nur als Schutz vor einem unbegrenzt wachsenden Speicher
    const val MAX_JE_MITTEILUNG = 500
    const val GUELTIG_MS = 14L * 24 * 3_600_000L

    private val MARKE = Regex("s[0-9a-z]{1,13}")

    fun markeGueltig(marke: String): Boolean = MARKE.matches(marke)

    // Neue Marke aus der Zeit; existiert sie schon im Speicher (zwei Mitteilungen in derselben Millisekunde), kommt ein Zaehler dazu
    fun marke(jetztMs: Long, text: String = ""): String {
        val vorhanden = markenIn(text)
        var m = "s" + jetztMs.toString(36)
        var n = 0
        while (m in vorhanden) { n++; m = "s" + jetztMs.toString(36) + n.toString(36) }
        return m
    }

    private fun markenIn(text: String): Set<String> = text.lines().mapNotNull { it.split('\t', limit = 3).takeIf { t -> t.size >= 3 }?.get(0) }.toSet()

    private fun ohneTrenner(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Zeilen "marke, angelegt, zeit, link, titel, quelle"; aeltere und uebrige Mitteilungen fallen weg
    fun hinzufuegen(text: String, marke: String, liste: List<Rss.Eintrag>, jetztMs: Long): String {
        val alt = text.lines().filter { it.isNotBlank() }.mapNotNull { z ->
            val t = z.split('\t')
            val angelegt = t.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (t.size < 6 || jetztMs - angelegt > GUELTIG_MS) null else t[0] to z
        }
        val marken = (alt.map { it.first }.distinct() + marke).takeLast(MAX_MITTEILUNGEN).toSet()
        val neu = liste.take(MAX_JE_MITTEILUNG).map { e ->
            listOf(marke, jetztMs.toString(), e.zeit.toString(), e.link, e.titel, e.quellenText).joinToString("\t") { ohneTrenner(it) }
        }
        return (alt.filter { it.first in marken && it.first != marke }.map { it.second } + neu).joinToString("\n")
    }

    // Alle Schlagzeilen der Mitteilung in der Reihenfolge, in der sie gespeichert wurden (neueste zuerst wie bei der Meldung)
    fun lesen(text: String, marke: String): List<Rss.Eintrag> = text.lines().mapNotNull { z ->
        val t = z.split('\t')
        if (t.size < 6 || t[0] != marke || t[4].isBlank()) return@mapNotNull null
        Rss.Eintrag(titel = t[4], link = t[3], zeit = t[2].toLongOrNull() ?: 0L, quelle = t[5])
    }
}
