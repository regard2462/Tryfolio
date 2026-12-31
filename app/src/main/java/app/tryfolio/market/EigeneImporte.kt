package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

// Storage of the imported files (ETF holdings, bonds, transcripts, fundamentals, option chains,
// intraday series). One file per import in the app's folder importe/<art>/, plus the list of entries. Everything stays on the
// device, deleting removes the file. stand counts up with every change, so that the readers' caches expire.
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

    // name: display name, kennung: symbol or ticker to which the import belongs, anzahl: rows, zeitraum: text like "2026-11-20" or "von bis"
    class Eintrag(val art: String, val id: String, val name: String, val kennung: String, val anzahl: Int, val zeitraum: String)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val liste = LinkedHashMap<String, Eintrag>()
    private val _eintraege = MutableStateFlow<List<Eintrag>>(emptyList())
    private val _stand = MutableStateFlow(0)

    val eintraege: StateFlow<List<Eintrag>> = _eintraege

    // Counter that increases with every save and delete
    val stand: StateFlow<Int> = _stand

    private const val INDEX = "liste.txt"

    private fun key(art: String, id: String) = "$art/$id"

    private fun fileNameFor(id: String) = id.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c.toString() else "~" + c.code.toString(16) }.joinToString("") + ".dat"

    private fun fileOf(dir: File, art: String, id: String) = File(File(dir, art), fileNameFor(id))

    fun setUp(dir: File?) {
        synchronized(sperre) {
            ordner = dir
            liste.clear()
            if (dir != null) runCatching {
                val text = SichereDatei(File(dir, INDEX)).readFrom().decodeToString()
                for (z in text.split('\n')) {
                    val p = z.split('\t')
                    if (p.size < 6) continue
                    val a = p[0]
                    if (a !in Art.alle) continue
                    val n = p[4].toIntOrNull() ?: continue
                    if (fileOf(dir, a, p[1]).exists()) liste[key(a, p[1])] = Eintrag(a, p[1], p[2], p[3], n, p[5])
                }
            }
            reportIt()
        }
    }

    private fun reportIt() {
        _eintraege.value = liste.values.sortedWith(compareBy({ Art.alle.indexOf(it.art) }, { it.name.lowercase() }))
        _stand.value = _stand.value + 1
    }

    private fun writeImportIndex(dir: File) {
        val b = StringBuilder()
        for (e in liste.values) b.append(e.art).append('\t').append(e.id).append('\t').append(sanitized(e.name)).append('\t')
            .append(sanitized(e.kennung)).append('\t').append(e.anzahl).append('\t').append(sanitized(e.zeitraum)).append('\n')
        SichereDatei(File(dir, INDEX)).writeOut(b.toString().encodeToByteArray())
    }

    private fun sanitized(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Saves or replaces an import; false if there is no folder or writing fails
    fun persist(art: String, id: String, name: String, kennung: String, anzahl: Int, zeitraum: String, nutzlast: String): Boolean {
        synchronized(sperre) {
            val dir = ordner ?: return false
            if (art !in Art.alle || id.isBlank()) return false
            if (runCatching { SichereDatei(fileOf(dir, art, id)).writeOut(nutzlast.encodeToByteArray()) }.isFailure) return false
            liste[key(art, id)] = Eintrag(art, id, name, kennung, anzahl, zeitraum)
            runCatching { writeImportIndex(dir) }
            reportIt()
            return true
        }
    }

    fun readFrom(art: String, id: String): String? = synchronized(sperre) {
        val dir = ordner ?: return null
        if (key(art, id) !in liste) return null
        runCatching { SichereDatei(fileOf(dir, art, id)).readFrom().decodeToString() }.getOrNull()
    }

    fun entriesOfKind(art: String): List<Eintrag> = _eintraege.value.filter { it.art == art }

    fun deleteItem(art: String, id: String) {
        synchronized(sperre) {
            val dir = ordner ?: return
            if (liste.remove(key(art, id)) == null) return
            runCatching { fileOf(dir, art, id).delete() }
            runCatching { writeImportIndex(dir) }
            reportIt()
        }
    }

    fun deleteAllOfKind(art: String) {
        entriesOfKind(art).forEach { deleteItem(it.art, it.id) }
    }
}
