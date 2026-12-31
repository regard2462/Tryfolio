package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.86] Keyword search in the SEC filings of a company (EDGAR full-text search, filings since 2001). The fetch is
// undocumented: the SEC describes only its web interface. So matchFor() reads only what is certain to be there, and returns null
// for any other form of the response. The UI then shows an empty list and offers the web interface of the full-text search.
object Primaerquellen {
    const val ZEITRAUM_JAHRE = 5
    const val MAX_TREFFER = 40
    const val SEITE_TREFFER = 10
    const val MAX_STICHWORT = 80

    class Treffer(val formular: String, val datum: String, val titel: String, val adresse: String, val ausschnitt: String = "")

    // gesamt: number of hits according to the response (can be higher than the number delivered)
    class Seite(val treffer: List<Treffer>, val gesamt: Int)

    enum class Status { OK, OHNE_KONTAKT, GESPERRT, ZU_VIELE, FEHLER }

    class Ergebnis(val status: Status, val code: Int = 0, val seite: Seite? = null)

    private val json = Json { ignoreUnknownKeys = true }
    private val ACCESSION = Regex("^\\d{10}-\\d{2}-\\d{6}$")
    private val DATEINAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}$")
    private val DATUM = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    // CIK with ten digits; null for anything that is not a number of up to ten digits
    fun cik10(cik: String?): String? =
        cik?.trim()?.trimStart('0')?.takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c in '0'..'9' } }?.padStart(10, '0')

    // Search word without quotation marks and double spaces, at most MAX_STICHWORT characters; empty for empty input
    fun toSearchKeyword(roh: String): String =
        roh.replace('"', ' ').replace(Regex("\\s+"), " ").trim().take(MAX_STICHWORT).trim()

    // Fetch of the full-text search (JSON) for a company in the period ab to bis (YYYY-MM-DD); null without a valid CIK or without search word
    fun searchUrl(cik: String?, suchwort: String, ab: String, bis: String, enc: (String) -> String): String? {
        val c = cik10(cik) ?: return null
        val s = toSearchKeyword(suchwort).ifEmpty { return null }
        return "https://efts.sec.gov/LATEST/search-index?q=" + enc("\"$s\"") + "&ciks=$c&dateRange=custom&startdt=$ab&enddt=$bis"
    }

    // The same search in the SEC's web interface (to open in the browser)
    fun secSearchWebUrl(cik: String?, suchwort: String, ab: String, bis: String, enc: (String) -> String): String? {
        val c = cik10(cik) ?: return null
        val s = toSearchKeyword(suchwort)
        return "https://www.sec.gov/edgar/search/#/" + (if (s.isEmpty()) "" else "q=" + enc("\"$s\"") + "&") + "dateRange=custom&ciks=$c&startdt=$ab&enddt=$bis"
    }

    // Address of the submission in the SEC's archive
    fun fileUrlFromPage(cik: String, accession: String, datei: String): String? {
        val c = cik10(cik)?.trimStart('0') ?: return null
        if (!ACCESSION.matches(accession) || !DATEINAME.matches(datei)) return null
        return "https://www.sec.gov/Archives/edgar/data/$c/${accession.replace("-", "")}/$datei"
    }

    // Response of the full-text search: hits with form, date, title and address, newest first, at most MAX_TREFFER. Entries without
    // form, date or accession number are dropped. null if the response does not have the expected form (then the list stays empty).
    fun matchFor(antwort: String, cik: String): Seite? = runCatching {
        val hits = json.parseToJsonElement(antwort).jsonObject["hits"]?.jsonObject ?: return@runCatching null
        val liste = hits["hits"] as? JsonArray ?: return@runCatching null
        val gesamt = ((hits["total"] as? JsonObject)?.get("value") as? JsonPrimitive)?.intOrNull ?: liste.size
        val aus = liste.mapNotNull { entryFor(it as? JsonObject, cik) }
            .distinctBy { it.adresse }
            .sortedByDescending { it.datum }
            .take(MAX_TREFFER)
        Seite(aus, maxOf(gesamt, aus.size))
    }.getOrNull()

    private fun entryFor(h: JsonObject?, cik: String): Treffer? {
        val q = h?.get("_source") as? JsonObject ?: return null
        val id = (h["_id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val accession = text(q, "adsh").ifEmpty { id.substringBefore(':') }
        val datei = id.substringAfter(':', "")
        val formular = text(q, "form").ifEmpty { text(q, "file_type") }.ifEmpty { ((q["root_forms"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty() }
        val datum = text(q, "file_date")
        if (formular.isEmpty() || !DATUM.matches(datum)) return null
        val adresse = fileUrlFromPage(cik, accession, datei) ?: return null
        val titel = text(q, "file_description").ifEmpty { datei }
        return Treffer(formular, datum, titel, adresse, candleWindow(h))
    }

    private fun text(o: JsonObject, k: String): String = (o[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    // Highlighted text excerpt, only if the response delivers it (field highlight); without markup, at most 200 characters
    private fun candleWindow(h: JsonObject): String {
        val hl = h["highlight"] as? JsonObject ?: return ""
        val roh = hl.values.firstNotNullOfOrNull { v -> (v as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } } } ?: return ""
        return roh.replace(Regex("<[^>]*>"), "").replace(Regex("\\s+"), " ").trim().take(200)
    }
}
