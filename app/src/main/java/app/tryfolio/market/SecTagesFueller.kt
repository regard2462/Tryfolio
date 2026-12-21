package app.tryfolio.market

import app.tryfolio.engine.WeitereQuellen
import java.time.LocalDate

// Fills the days between the end of the last quarterly data set and yesterday with the Form 4 filings of all issuers: per day the
// SEC's daily index, per filing the directory and the XML file. Works in stages with a maximum number of filings
// and remembers the day and position in the daily index so that the next stage continues there. The fetches go through `holen`,
// which takes care of the pause between fetches and the app's identifier.
class SecTagesFueller(
    private val holen: suspend (String) -> MarketApi.Antwort,
    // false when the stage should end (app no longer visible)
    private val weiter: () -> Boolean = { true },
) {
    enum class Lage { WEITER, FERTIG, GESPERRT, FEHLER }

    // geschaefte: newly read; fertigBis: last day that the stage covered completely (null without one); tag and pos: where it continues.
    class Ergebnis(val geschaefte: List<SecInsider.Geschaeft>, val fertigBis: String?, val tag: String, val pos: Int, val lage: Lage)

    private var idxTag = ""
    private var idxEintraege: List<Pair<String, String>> = emptyList()

    private fun gesperrt(code: Int) = code == 403 || code == 429

    // Day without a response from the SEC (no connection, server error)
    private fun ausgefallen(code: Int) = code == 0 || code >= 500

    // Next trading day after tag.
    internal fun naechster(tag: LocalDate): LocalDate = generateSequence(tag.plusDays(1)) { it.plusDays(1) }.first { WeitereQuellen.usHandelstag(it) }

    // First trading day after the stored state (JJJJ-MM-TT).
    fun beginnNach(stand: String): String? = runCatching { naechster(LocalDate.parse(stand)).toString() }.getOrNull()

    suspend fun etappe(tag: String, pos: Int, gestern: LocalDate, bekannt: Set<String>, maxMeldungen: Int): Ergebnis {
        var tagNr = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return Ergebnis(emptyList(), null, tag, pos, Lage.FEHLER)
        var p = pos
        var gelesen = 0
        var fertigBis: String? = null
        val aus = ArrayList<SecInsider.Geschaeft>()
        fun ende(lage: Lage) = Ergebnis(aus, fertigBis, tagNr.toString(), p, lage)
        while (!tagNr.isAfter(gestern)) {
            if (!weiter()) return ende(Lage.WEITER)
            if (idxTag != tagNr.toString()) {
                val a = holen(SecInsider.tagesIndex(tagNr))
                when {
                    a.ok -> { idxEintraege = SecInsider.tagesIndexLesen(a.text.orEmpty()); idxTag = tagNr.toString() }
                    gesperrt(a.code) -> return ende(Lage.GESPERRT)
                    ausgefallen(a.code) -> return ende(Lage.FEHLER)
                    // If the index of the latest day is still missing, the app waits; an older day without a file had no filings
                    tagNr == gestern -> return ende(Lage.FERTIG)
                    else -> { idxEintraege = emptyList(); idxTag = tagNr.toString() }
                }
            }
            val eintraege = idxEintraege
            while (p < eintraege.size) {
                val (acc, cik) = eintraege[p]
                if (acc in bekannt) { p++; continue }
                if (gelesen >= maxMeldungen) return ende(Lage.WEITER)
                if (!weiter()) return ende(Lage.WEITER)
                val index = holen(SecInsider.verzeichnisAdresse(cik, acc))
                if (gesperrt(index.code)) return ende(Lage.GESPERRT)
                if (ausgefallen(index.code)) return ende(Lage.FEHLER)
                val datei = if (index.ok) SecInsider.xmlDatei(index.text.orEmpty()) else null
                if (datei != null) {
                    val xml = holen(SecInsider.archivAdresse(cik, acc, datei))
                    if (gesperrt(xml.code)) return ende(Lage.GESPERRT)
                    if (ausgefallen(xml.code)) return ende(Lage.FEHLER)
                    if (xml.ok) aus += SecInsider.form4(xml.text.orEmpty(), acc, tagNr.toString())
                }
                gelesen++
                p++
            }
            fertigBis = tagNr.toString()
            tagNr = naechster(tagNr)
            p = 0
            idxTag = ""
            idxEintraege = emptyList()
        }
        return ende(Lage.FERTIG)
    }
}
