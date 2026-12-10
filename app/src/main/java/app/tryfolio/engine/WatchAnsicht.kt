package app.tryfolio.engine

// Ansicht je Watchlist (0.88): welche Kennzahl rechts steht, wie die Werte angeordnet sind und nach welcher Art sie sortiert sind.
// Gespeichert als ein Text in den Einstellungen: je Liste "kennung:kennzahl:layout:sortierung", getrennt durch Strichpunkt.
// Die Kennung ist die feste Kennung der Liste (Watchliste.id), nicht ihre Stelle: so haengt die Ansicht an der Liste, wenn eine
// andere Liste geloescht wird. Aeltere Staende tragen die Stelle (nur Ziffern), sie wandern mit migrieren auf die Kennung.
// Die Reihenfolge selbst steht in der Liste (Watchlisten.setze).
object WatchAnsicht {
    // STANDARD folgt dem Umschalter der Kennzahl in der Liste; die anderen setzen die Kennzahl fest.
    enum class Kennzahl { STANDARD, TAG_PROZENT, TAG_BETRAG, BOERSENWERT }

    enum class Layout { LISTE, KARTEN }

    // sortierung: Name der Sortierart der Oberflaeche (zum Beispiel MANUAL fuer „Eigene Reihenfolge“); leer = Standard
    data class Eintrag(val kennzahl: Kennzahl = Kennzahl.STANDARD, val layout: Layout = Layout.LISTE, val sortierung: String = "") {
        val vorgabe: Boolean get() = kennzahl == Kennzahl.STANDARD && layout == Layout.LISTE && sortierung.isEmpty()
    }

    fun lesen(text: String): Map<String, Eintrag> = text.split(';').mapNotNull { z ->
        val t = z.split(':')
        val k = t.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val kz = Kennzahl.values().getOrNull(t.getOrNull(1)?.toIntOrNull() ?: 0) ?: Kennzahl.STANDARD
        val l = Layout.values().getOrNull(t.getOrNull(2)?.toIntOrNull() ?: 0) ?: Layout.LISTE
        val s = t.getOrNull(3).orEmpty().takeIf { s -> s.all { it.isLetterOrDigit() || it == '_' } }.orEmpty()
        k to Eintrag(kz, l, s)
    }.toMap()

    fun kodieren(m: Map<String, Eintrag>): String =
        m.filterValues { !it.vorgabe }.toSortedMap().entries.joinToString(";") {
            it.key + ":" + it.value.kennzahl.ordinal + ":" + it.value.layout.ordinal + (if (it.value.sortierung.isEmpty()) "" else ":" + it.value.sortierung)
        }

    // Ansicht der Liste mit dieser Kennung; ohne Kennung oder ohne Eintrag die Vorgabe
    fun von(text: String, kennung: String): Eintrag = if (kennung.isBlank()) Eintrag() else lesen(text)[kennung] ?: Eintrag()

    fun setzen(text: String, kennung: String, neu: Eintrag): String =
        if (kennung.isBlank()) text else kodieren(lesen(text) + (kennung to neu))

    // Eintrag einer geloeschten Liste entfernen; die anderen bleiben unveraendert
    fun entfernen(text: String, kennung: String): String = kodieren(lesen(text) - kennung)

    // Ob der Text noch Eintraege mit der Stelle statt der Kennung traegt
    fun hatAlte(text: String): Boolean = lesen(text).keys.any { k -> k.all { it.isDigit() } }

    // Eintraege mit der Stelle der Liste auf deren Kennung umstellen (kennungen in der Reihenfolge der Listen); Stellen ohne Liste
    // oder ohne Kennung fallen weg, ein schon vorhandener Eintrag mit Kennung gewinnt
    fun migrieren(text: String, kennungen: List<String>): String {
        val alle = lesen(text)
        val neu = LinkedHashMap<String, Eintrag>()
        alle.forEach { (k, e) -> if (!k.all { it.isDigit() }) neu[k] = e }
        alle.forEach { (k, e) ->
            if (k.all { it.isDigit() }) k.toIntOrNull()?.let { kennungen.getOrNull(it) }?.takeIf { it.isNotBlank() && it !in neu }?.let { neu[it] = e }
        }
        return kodieren(neu)
    }

    // Neue Reihenfolge nach dem Ziehen: das Symbol von vonIndex rutscht an die Stelle nachIndex (beide in der Liste), sonst unveraendert
    fun verschieben(liste: List<String>, von: Int, nach: Int): List<String> {
        if (von !in liste.indices || nach !in liste.indices || von == nach) return liste
        val m = liste.toMutableList()
        m.add(nach, m.removeAt(von))
        return m
    }
}
