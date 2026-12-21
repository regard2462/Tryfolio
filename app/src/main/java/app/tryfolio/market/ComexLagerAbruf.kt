package app.tryfolio.market

import app.tryfolio.engine.ComexLager
import app.tryfolio.plattform.SichereDatei
import java.io.File

// COMEX warehouse stocks. One Excel file (.xls) per metal, which the person downloads in the browser and opens with the
// app; it is read in engine/ComexLager.kt and stored per metal as a small text file in the app's folder, with
// one line per report day. The app fetches nothing from the exchange. A fetch of its own can call readIn(bytes) with the
// loaded bytes.
class ComexLagerAbruf(private val ordner: File) {

    private val sperre = Any()

    private fun fileOf(metall: String) = File(ordner, "$metall.txt")

    private fun storedValue(metall: String): List<ComexLager.Eintrag> {
        val f = fileOf(metall)
        if (!f.exists()) return emptyList()
        return runCatching { ComexLager.loadFrom(metall, SichereDatei(f).readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    // Reads a file chosen by the person and adds each metal section as a report day to its metal (a
    // day read again replaces the old one). Return value: number of metal sections stored, 0 if the file is not
    // recognized.
    fun readIn(bytes: ByteArray): Int = synchronized(sperre) {
        val neu = ComexLager.readFrom(bytes)
        if (neu.isEmpty()) return 0
        runCatching { ordner.mkdirs() }
        var n = 0
        for (e in neu) {
            val alle = ComexLager.mergeEntries(storedValue(e.metall), e)
            if (runCatching { SichereDatei(fileOf(e.metall)).writeOut(ComexLager.persist(alle).toByteArray(Charsets.UTF_8)) }.isSuccess) n++
        }
        n
    }

    // All stored days per metal, without an entry for metals without data.
    fun loadFrom(): Map<String, List<ComexLager.Eintrag>> = synchronized(sperre) {
        ComexLager.REIHENFOLGE.associateWith { storedValue(it) }.filterValues { it.isNotEmpty() }
    }
}
