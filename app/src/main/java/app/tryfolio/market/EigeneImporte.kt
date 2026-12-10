package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

// Speicher der importierten Dateien (ETF-Bestaende, Anleihen, Transkripte, Fundamentaldaten, Optionsketten,
// Intraday-Reihen). Je Import eine Datei im Ordner importe/<art>/ der App, dazu die Liste der Eintraege. Alles bleibt auf dem
// Geraet, Loeschen entfernt die Datei. stand zaehlt bei jeder Aenderung hoch, damit Zwischenspeicher der Leser verfallen.
object EigeneImporte {
    object Art {
        const val ETF = "etf"
        const val ANLEIHEN = "anleihen"
        const val TRANSKRIPT = "transkript"
        const val FUNDAMENTAL = "fundamental"
        const val OPTIONEN = "optionen"
        const val INTRADAY = "intraday"
        val alle = listOf(ETF, ANLEIHEN, TRANSKRIPT, FUNDAMENTAL, OPTIONEN, INTRADAY)
    }

    // name: Anzeigename, kennung: Symbol oder Kuerzel, zu dem der Import gehoert, anzahl: Zeilen, zeitraum: Text wie "2026-11-20" oder "von bis"
    class Eintrag(val art: String, val id: String, val name: String, val kennung: String, val anzahl: Int, val zeitraum: String)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val liste = LinkedHashMap<String, Eintrag>()
    private val _eintraege = MutableStateFlow<List<Eintrag>>(emptyList())
    private val _stand = MutableStateFlow(0)

    val eintraege: StateFlow<List<Eintrag>> = _eintraege

    // Zaehler, der sich bei jedem Speichern und Loeschen erhoeht
    val stand: StateFlow<Int> = _stand

    private const val INDEX = "liste.txt"

    private fun key(art: String, id: String) = "$art/$id"

    private fun dateiname(id: String) = id.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c.toString() else "~" + c.code.toString(16) }.joinToString("") + ".dat"

    private fun datei(dir: File, art: String, id: String) = File(File(dir, art), dateiname(id))

    fun einrichten(dir: File?) {
        synchronized(sperre) {
            ordner = dir
            liste.clear()
            if (dir != null) runCatching {
                val text = SichereDatei(File(dir, INDEX)).lesen().decodeToString()
                for (z in text.split('\n')) {
                    val p = z.split('\t')
                    if (p.size < 6) continue
                    val a = p[0]
                    if (a !in Art.alle) continue
                    val n = p[4].toIntOrNull() ?: continue
                    if (datei(dir, a, p[1]).exists()) liste[key(a, p[1])] = Eintrag(a, p[1], p[2], p[3], n, p[5])
                }
            }
            melden()
        }
    }

    private fun melden() {
        _eintraege.value = liste.values.sortedWith(compareBy({ Art.alle.indexOf(it.art) }, { it.name.lowercase() }))
        _stand.value = _stand.value + 1
    }

    private fun indexSchreiben(dir: File) {
        val b = StringBuilder()
        for (e in liste.values) b.append(e.art).append('\t').append(e.id).append('\t').append(sauber(e.name)).append('\t')
            .append(sauber(e.kennung)).append('\t').append(e.anzahl).append('\t').append(sauber(e.zeitraum)).append('\n')
        SichereDatei(File(dir, INDEX)).schreiben(b.toString().encodeToByteArray())
    }

    private fun sauber(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Speichert oder ersetzt einen Import; false, wenn kein Ordner da ist oder das Schreiben scheitert
    fun speichern(art: String, id: String, name: String, kennung: String, anzahl: Int, zeitraum: String, nutzlast: String): Boolean {
        synchronized(sperre) {
            val dir = ordner ?: return false
            if (art !in Art.alle || id.isBlank()) return false
            if (runCatching { SichereDatei(datei(dir, art, id)).schreiben(nutzlast.encodeToByteArray()) }.isFailure) return false
            liste[key(art, id)] = Eintrag(art, id, name, kennung, anzahl, zeitraum)
            runCatching { indexSchreiben(dir) }
            melden()
            return true
        }
    }

    fun lesen(art: String, id: String): String? = synchronized(sperre) {
        val dir = ordner ?: return null
        if (key(art, id) !in liste) return null
        runCatching { SichereDatei(datei(dir, art, id)).lesen().decodeToString() }.getOrNull()
    }

    fun eintraegeDer(art: String): List<Eintrag> = _eintraege.value.filter { it.art == art }

    fun loeschen(art: String, id: String) {
        synchronized(sperre) {
            val dir = ordner ?: return
            if (liste.remove(key(art, id)) == null) return
            runCatching { datei(dir, art, id).delete() }
            runCatching { indexSchreiben(dir) }
            melden()
        }
    }

    fun alleLoeschen(art: String) {
        eintraegeDer(art).forEach { loeschen(it.art, it.id) }
    }
}
