package app.tryfolio.engine

// View per watchlist (0.88): which metric is on the right, how the securities are arranged and by which kind they are sorted.
// Stored as one text in the settings: per list "kennung:kennzahl:layout:sortierung", separated by semicolons.
// The ID is the fixed ID of the list (Watchliste.id), not its position: so the view sticks to the list when another
// list is deleted. Older states carry the position (digits only), they move to the ID with migrieren.
// The order itself is in the list (Watchlisten.setze).
object WatchAnsicht {
    // STANDARD follows the metric switch in the list; the others fix the metric.
    enum class Kennzahl { STANDARD, TAG_PROZENT, TAG_BETRAG, BOERSENWERT }

    enum class Layout { LISTE, KARTEN }

    // sortierung: name of the sort mode of the UI (for example MANUAL for „Eigene Reihenfolge“ (own order)); empty = default
    data class Eintrag(val kennzahl: Kennzahl = Kennzahl.STANDARD, val layout: Layout = Layout.LISTE, val sortierung: String = "") {
        val vorgabe: Boolean get() = kennzahl == Kennzahl.STANDARD && layout == Layout.LISTE && sortierung.isEmpty()
    }

    fun readFrom(text: String): Map<String, Eintrag> = text.split(';').mapNotNull { z ->
        val t = z.split(':')
        val k = t.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val kz = Kennzahl.values().getOrNull(t.getOrNull(1)?.toIntOrNull() ?: 0) ?: Kennzahl.STANDARD
        val l = Layout.values().getOrNull(t.getOrNull(2)?.toIntOrNull() ?: 0) ?: Layout.LISTE
        val s = t.getOrNull(3).orEmpty().takeIf { s -> s.all { it.isLetterOrDigit() || it == '_' } }.orEmpty()
        k to Eintrag(kz, l, s)
    }.toMap()

    fun encodeText(m: Map<String, Eintrag>): String =
        m.filterValues { !it.vorgabe }.toSortedMap().entries.joinToString(";") {
            it.key + ":" + it.value.kennzahl.ordinal + ":" + it.value.layout.ordinal + (if (it.value.sortierung.isEmpty()) "" else ":" + it.value.sortierung)
        }

    // View of the list with this ID; without ID or without entry the default
    fun von(text: String, kennung: String): Eintrag = if (kennung.isBlank()) Eintrag() else readFrom(text)[kennung] ?: Eintrag()

    fun setTo(text: String, kennung: String, neu: Eintrag): String =
        if (kennung.isBlank()) text else encodeText(readFrom(text) + (kennung to neu))

    // Remove the entry of a deleted list; the others stay unchanged
    fun removeEntry(text: String, kennung: String): String = encodeText(readFrom(text) - kennung)

    // Whether the text still carries entries with the position instead of the ID
    fun hasOldEntries(text: String): Boolean = readFrom(text).keys.any { k -> k.all { it.isDigit() } }

    // Switch entries with the list's position to its ID (kennungen in the order of the lists); positions without a list
    // or without ID are dropped, an already existing entry with ID wins
    fun migrate(text: String, kennungen: List<String>): String {
        val alle = readFrom(text)
        val neu = LinkedHashMap<String, Eintrag>()
        alle.forEach { (k, e) -> if (!k.all { it.isDigit() }) neu[k] = e }
        alle.forEach { (k, e) ->
            if (k.all { it.isDigit() }) k.toIntOrNull()?.let { kennungen.getOrNull(it) }?.takeIf { it.isNotBlank() && it !in neu }?.let { neu[it] = e }
        }
        return encodeText(neu)
    }

    // New order after dragging: the symbol at vonIndex moves to position groupByIndex (both in the list), otherwise unchanged
    fun shiftSignals(liste: List<String>, von: Int, nach: Int): List<String> {
        if (von !in liste.indices || nach !in liste.indices || von == nach) return liste
        val m = liste.toMutableList()
        m.add(nach, m.removeAt(von))
        return m
    }
}
