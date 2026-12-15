package app.tryfolio.market

import app.tryfolio.engine.WeitereQuellen
import java.time.LocalDate

// Fuellt die Tage zwischen Ende des letzten Quartalsdatensatzes und gestern mit den Form-4-Meldungen aller Emittenten: je Tag das
// Tagesverzeichnis der SEC, je Meldung das Verzeichnis und die XML-Datei. Arbeitet in Etappen mit einer Hoechstzahl an Meldungen
// und merkt sich Tag und Stelle im Tagesverzeichnis, damit die naechste Etappe dort weitermacht. Die Abrufe laufen ueber `holen`,
// das die Pause zwischen den Abrufen und die Kennung der App uebernimmt.
class SecTagesFueller(
    private val holen: suspend (String) -> MarketApi.Antwort,
    // false, wenn die Etappe enden soll (App nicht mehr sichtbar)
    private val weiter: () -> Boolean = { true },
) {
    enum class Lage { WEITER, FERTIG, GESPERRT, FEHLER }

    // geschaefte: neu gelesene; fertigBis: letzter Tag, den die Etappe ganz erfasst hat (null ohne); tag und pos: wo es weitergeht.
    class Ergebnis(val geschaefte: List<SecInsider.Geschaeft>, val fertigBis: String?, val tag: String, val pos: Int, val lage: Lage)

    private var idxTag = ""
    private var idxEintraege: List<Pair<String, String>> = emptyList()

    private fun gesperrt(code: Int) = code == 403 || code == 429

    // Tag ohne Antwort der SEC (keine Verbindung, Serverfehler)
    private fun ausgefallen(code: Int) = code == 0 || code >= 500

    // Naechster Handelstag nach tag.
    internal fun naechster(tag: LocalDate): LocalDate = generateSequence(tag.plusDays(1)) { it.plusDays(1) }.first { WeitereQuellen.usHandelstag(it) }

    // Erster Handelstag nach dem Stand (JJJJ-MM-TT).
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
                    // Fehlt das Verzeichnis des juengsten Tages noch, wartet die App; ein aelterer Tag ohne Datei hatte keine Meldungen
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
