package app.tryfolio.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Search history (0.68): securities opened from the search with counter and last timestamp.
object Suchverlauf {
    const val MAX_GESPEICHERT = 100
    const val MAX_ANGEZEIGT = 5
    const val MAX_AUFGEKLAPPT = 15
    const val ZULETZT_PLAETZE = 3
    private const val HALBWERT_TAGE = 30.0
    private const val TAG = 86_400_000L

    // A security in the history: symbol, display name, search count, last timestamp in milliseconds.
    data class Eintrag(val symbol: String, val name: String, val anzahl: Int, val zuletzt: Long)

    // Read stored text, per line "symbol\tname\tanzahl\tzuletzt"; faulty lines are skipped.
    fun readFrom(text: String): List<Eintrag> {
        val erg = mutableListOf<Eintrag>()
        for (zeile in text.split('\n')) {
            if (zeile.isBlank()) continue
            val teile = zeile.split('\t')
            if (teile.size < 4) continue
            val symbol = teile[0].trim()
            val anzahl = teile[2].trim().toIntOrNull() ?: continue
            val zuletzt = teile[3].trim().toLongOrNull() ?: continue
            if (symbol.isEmpty() || anzahl < 1) continue
            // With a duplicate symbol the first entry remains
            if (erg.any { it.symbol == symbol }) continue
            erg.add(Eintrag(symbol, teile[1].trim(), anzahl, zuletzt))
        }
        return erg
    }

    // Counterpart to lesen; tabs and line breaks in symbol and name become spaces.
    fun text(liste: List<Eintrag>): String {
        fun stripSeparators(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
        return liste.joinToString("\n") { stripSeparators(it.symbol) + "\t" + stripSeparators(it.name) + "\t" + it.anzahl + "\t" + it.zuletzt }
    }

    // Weight from search count and age, older searches count less because of the half-life.
    fun weightOf(e: Eintrag, jetzt: Long): Double {
        val alterTage = max(0L, jetzt - e.zuletzt) / TAG.toDouble()
        return e.anzahl * 0.5.pow(alterTage / HALBWERT_TAGE)
    }

    // Remember opening: increment an existing entry or create a new one, limit to MAX_GESPEICHERT.
    fun rememberIt(liste: List<Eintrag>, symbol: String, name: String, jetzt: Long): List<Eintrag> {
        val s = symbol.trim()
        if (s.isEmpty()) return liste
        val n = name.trim()
        val alt = liste.firstOrNull { it.symbol == s }
        val neu = if (alt == null) Eintrag(s, n, 1, jetzt) else alt.copy(anzahl = alt.anzahl + 1, zuletzt = jetzt, name = n.ifEmpty { alt.name })
        val ohne = liste.filter { it.symbol != s }
        var erg = ohne + neu
        if (erg.size > MAX_GESPEICHERT) {
            // The smallest weights drop out, on a tie the older one; the one just remembered stays
            val uebrig = ohne.sortedWith(compareBy({ weightOf(it, jetzt) }, { it.zuletzt })).drop(erg.size - MAX_GESPEICHERT)
            erg = uebrig + neu
        }
        return erg.sortedByDescending { it.zuletzt }
    }

    // With history switched off nothing is remembered.
    fun rememberUnlessOff(aus: Boolean, liste: List<Eintrag>, symbol: String, name: String, jetzt: Long): List<Eintrag> =
        if (aus) emptyList() else rememberIt(liste, symbol, name, jetzt)

    // Stored text after toggling: switched off nothing remains, switched on the text remains.
    fun historyAfterToggle(aus: Boolean, text: String): String = if (aus) "" else text

    // Delete the entry for this symbol.
    fun removeEntry(liste: List<Eintrag>, symbol: String): List<Eintrag> = liste.filter { it.symbol != symbol.trim() }

    // Display order: the most recent ZULETZT_PLAETZE first, remaining places by weight.
    fun sourcePriority(liste: List<Eintrag>, jetzt: Long, max: Int = MAX_ANGEZEIGT): List<Eintrag> {
        if (max <= 0 || liste.isEmpty()) return emptyList()
        val letzte = liste.sortedByDescending { it.zuletzt }.take(min(max, ZULETZT_PLAETZE))
        val letzteSymbole = letzte.map { it.symbol }.toSet()
        val rest = liste.filter { it.symbol !in letzteSymbole }
        val nachGewicht = rest.sortedWith(compareBy({ -weightOf(it, jetzt) }, { it.zuletzt })).take(max - letzte.size)
        return letzte + nachGewicht
    }
}
