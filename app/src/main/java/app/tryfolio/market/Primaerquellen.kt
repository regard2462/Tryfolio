package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.86] Stichwortsuche in den SEC-Meldungen einer Firma (Volltextsuche von EDGAR, Meldungen seit 2001). Der Abruf ist
// undokumentiert: die SEC beschreibt nur ihre Weboberflaeche. Darum liest treffer() nur, was sicher da ist, und liefert bei
// anderer Form der Antwort null. Die Oberflaeche zeigt dann eine leere Liste und bietet die Weboberflaeche der Volltextsuche an.
object Primaerquellen {
    const val ZEITRAUM_JAHRE = 5
    const val MAX_TREFFER = 40
    const val SEITE_TREFFER = 10
    const val MAX_STICHWORT = 80

    class Treffer(val formular: String, val datum: String, val titel: String, val adresse: String, val ausschnitt: String = "")

    // gesamt: Zahl der Treffer laut Antwort (kann ueber der Zahl der gelieferten liegen)
    class Seite(val treffer: List<Treffer>, val gesamt: Int)

    enum class Status { OK, OHNE_KONTAKT, GESPERRT, ZU_VIELE, FEHLER }

    class Ergebnis(val status: Status, val code: Int = 0, val seite: Seite? = null)

    private val json = Json { ignoreUnknownKeys = true }
    private val ACCESSION = Regex("^\\d{10}-\\d{2}-\\d{6}$")
    private val DATEINAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}$")
    private val DATUM = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    // CIK mit zehn Stellen; null bei allem, was keine Zahl bis zehn Stellen ist
    fun cik10(cik: String?): String? =
        cik?.trim()?.trimStart('0')?.takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c in '0'..'9' } }?.padStart(10, '0')

    // Suchwort ohne Anfuehrungszeichen und doppelte Leerzeichen, hoechstens MAX_STICHWORT Zeichen; leer bei Leerem
    fun stichwort(roh: String): String =
        roh.replace('"', ' ').replace(Regex("\\s+"), " ").trim().take(MAX_STICHWORT).trim()

    // Abruf der Volltextsuche (JSON) fuer eine Firma im Zeitraum ab bis bis (JJJJ-MM-TT); null ohne gueltige CIK oder ohne Suchwort
    fun suchAdresse(cik: String?, suchwort: String, ab: String, bis: String, enc: (String) -> String): String? {
        val c = cik10(cik) ?: return null
        val s = stichwort(suchwort).ifEmpty { return null }
        return "https://efts.sec.gov/LATEST/search-index?q=" + enc("\"$s\"") + "&ciks=$c&dateRange=custom&startdt=$ab&enddt=$bis"
    }

    // Dieselbe Suche in der Weboberflaeche der SEC (zum Oeffnen im Browser)
    fun webAdresse(cik: String?, suchwort: String, ab: String, bis: String, enc: (String) -> String): String? {
        val c = cik10(cik) ?: return null
        val s = stichwort(suchwort)
        return "https://www.sec.gov/edgar/search/#/" + (if (s.isEmpty()) "" else "q=" + enc("\"$s\"") + "&") + "dateRange=custom&ciks=$c&startdt=$ab&enddt=$bis"
    }

    // Adresse der Einreichung im Archiv der SEC
    fun dateiAdresse(cik: String, accession: String, datei: String): String? {
        val c = cik10(cik)?.trimStart('0') ?: return null
        if (!ACCESSION.matches(accession) || !DATEINAME.matches(datei)) return null
        return "https://www.sec.gov/Archives/edgar/data/$c/${accession.replace("-", "")}/$datei"
    }

    // Antwort der Volltextsuche: Treffer mit Formular, Datum, Titel und Adresse, neueste zuerst, hoechstens MAX_TREFFER. Eintraege ohne
    // Formular, Datum oder Aktenzeichen fallen weg. null, wenn die Antwort nicht die erwartete Form hat (dann bleibt die Liste leer).
    fun treffer(antwort: String, cik: String): Seite? = runCatching {
        val hits = json.parseToJsonElement(antwort).jsonObject["hits"]?.jsonObject ?: return@runCatching null
        val liste = hits["hits"] as? JsonArray ?: return@runCatching null
        val gesamt = ((hits["total"] as? JsonObject)?.get("value") as? JsonPrimitive)?.intOrNull ?: liste.size
        val aus = liste.mapNotNull { eintrag(it as? JsonObject, cik) }
            .distinctBy { it.adresse }
            .sortedByDescending { it.datum }
            .take(MAX_TREFFER)
        Seite(aus, maxOf(gesamt, aus.size))
    }.getOrNull()

    private fun eintrag(h: JsonObject?, cik: String): Treffer? {
        val q = h?.get("_source") as? JsonObject ?: return null
        val id = (h["_id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val accession = text(q, "adsh").ifEmpty { id.substringBefore(':') }
        val datei = id.substringAfter(':', "")
        val formular = text(q, "form").ifEmpty { text(q, "file_type") }.ifEmpty { ((q["root_forms"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty() }
        val datum = text(q, "file_date")
        if (formular.isEmpty() || !DATUM.matches(datum)) return null
        val adresse = dateiAdresse(cik, accession, datei) ?: return null
        val titel = text(q, "file_description").ifEmpty { datei }
        return Treffer(formular, datum, titel, adresse, ausschnitt(h))
    }

    private fun text(o: JsonObject, k: String): String = (o[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    // Hervorgehobener Textausschnitt, nur wenn die Antwort ihn liefert (Feld highlight); ohne Markierungen, hoechstens 200 Zeichen
    private fun ausschnitt(h: JsonObject): String {
        val hl = h["highlight"] as? JsonObject ?: return ""
        val roh = hl.values.firstNotNullOfOrNull { v -> (v as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } } } ?: return ""
        return roh.replace(Regex("<[^>]*>"), "").replace(Regex("\\s+"), " ").trim().take(200)
    }
}
