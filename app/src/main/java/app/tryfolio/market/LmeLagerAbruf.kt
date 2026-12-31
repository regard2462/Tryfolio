package app.tryfolio.market

import app.tryfolio.engine.LmeLager
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate

// Warehouse stocks of the LME. One Excel file per month, which the user downloads from the exchange's page and opens
// with the app; it is read in engine/LmeLager.kt and stored per month as a small text file in the app's folder.
// The app fetches nothing from the exchange. A further exchange gets its own reader and its own folder next to this one.
class LmeLagerAbruf(private val api: MarketApi, private val ordner: File, private val jetzt: () -> Long = { System.currentTimeMillis() }) {

    companion object {
        // Search back at most this many months: twelve files, plus one if the previous month is still missing
        const val SUCHE = LmeLager.MONATE + 1

        // The current month counts in addition to the twelve months before it
        const val GELADEN = LmeLager.MONATE + 1
    }

    private val sperre = Mutex()

    private fun fileOf(m: LmeLager.Monat) = File(ordner, "stocks-${m.schluessel}.txt")

    private fun storedValue(m: LmeLager.Monat): List<LmeLager.Tag>? {
        val f = fileOf(m)
        if (!f.exists()) return null
        return runCatching { LmeLager.loadFrom(SichereDatei(f).readFrom().toString(Charsets.UTF_8)) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    // Reads a monthly file chosen by the user, distributes the days to their months and adds them to what is stored
    // for the month (same days are replaced, other days of the month stay, even if the file only contains a
    // neighboring day of the month). Returns: number of trading days read, 0 if the file is not recognized.
    fun readIn(bytes: ByteArray): Int {
        val tage = LmeLager.readFrom(bytes)
        if (tage.isEmpty()) return 0
        val monate = tage.groupBy { LocalDate.ofEpochDay(it.tag).let { d -> LmeLager.Monat(d.year, d.monthValue) } }
        runCatching { ordner.mkdirs() }
        for ((m, t) in monate) runCatching {
            val gesamt = LmeLager.mergeEntries(storedValue(m).orEmpty(), t)
            SichereDatei(fileOf(m)).writeOut(LmeLager.persist(gesamt).toByteArray(Charsets.UTF_8))
        }
        return tage.size
    }

    // State after a fetch: days of all stored months and whether the server has refused access.
    class Ergebnis(val tage: List<LmeLager.Tag>, val gesperrt: Boolean)

    // Days from the stored files: the current month and up to twelve months before it, each day only once.
    suspend fun loadFrom(heute: LocalDate = LocalDate.now()): Ergebnis = sperre.withLock {
        val monate = listOf(LmeLager.Monat(heute.year, heute.monthValue)) + LmeLager.monthsOf(heute, SUCHE)
        val alle = monate.mapNotNull { storedValue(it) }.take(GELADEN)
        Ergebnis(LmeLager.mergeEntries(emptyList(), alle.flatten()), false)
    }
}
