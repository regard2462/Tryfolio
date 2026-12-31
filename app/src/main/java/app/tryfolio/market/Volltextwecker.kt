package app.tryfolio.market

import app.tryfolio.data.PriceAlert
import app.tryfolio.engine.Alarmarten
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Sec0712Texte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

// Full-text alarm [0.88]: for a security the user sets keywords (e.g. "going concern" or "restatement"). The app asks the
// SEC full-text search (efts.sec.gov, the same as for the primary sources) for new filings of this issuer with the
// keyword and reports them via the bell of the security. Each keyword is an alert of type "FT:Stichwort" (as with the rules of the
// strategy test); merk holds the latest reported filing (day and identifier), gemeldetAm the trading day of the last check:
// per keyword at most one request per day, even if it failed. The notification appears with the marker of the headlines
// (ALERT_NEWS), its text is in the booking.
object Volltextwecker {
    const val VORSATZ = "FT:"
    const val TAG = "ALERT_NEWS"

    // Upper limits: keywords per security, length of a keyword
    const val MAX_JE_WERT = 5
    const val MIN_LAENGE = 3
    const val MAX_LAENGE = 40

    // Forms that the alarm does not report: filings by insiders and shareholders mention keywords only in passing.
    private val AUSGENOMMEN = setOf(
        "3", "3/A", "4", "4/A", "5", "5/A", "144", "SC 13G", "SC 13G/A", "SC 13D", "SC 13D/A",
        "SCHEDULE 13G", "SCHEDULE 13G/A", "SCHEDULE 13D", "SCHEDULE 13D/A",
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Keyword without control and quotation characters, single with spaces; null if too short or too long.
    fun cleaned(roh: String): String? {
        val t = roh.replace(Regex("[\\p{Cntrl}\"“”„«»]"), " ").replace(Regex("\\s+"), " ").trim()
        return t.takeIf { it.length in MIN_LAENGE..MAX_LAENGE }
    }

    fun kindFor(wort: String): String? = cleaned(wort)?.let { VORSATZ + it.lowercase() }

    fun isKindAlert(art: String): Boolean = art.startsWith(VORSATZ) && art.length >= VORSATZ.length + MIN_LAENGE

    fun wordFor(art: String): String? = if (isKindAlert(art)) art.removePrefix(VORSATZ) else null

    // Keywords of a security from its alerts
    fun wordTokens(alarme: List<PriceAlert>, symbol: String): List<String> =
        alarme.filter { it.symbol == symbol }.mapNotNull { wordFor(it.art) }.distinct().sorted()

    // ------------------------------------------------------------ Request and response

    private fun urlEncoded(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    // Search for the whole phrase in the filings of the issuer (cik) between ab and bis (JJJJ-MM-TT).
    fun addressFrom(cik: String, wort: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + urlEncoded("\"" + wort.replace("\"", "") + "\"") +
            "&ciks=" + cik.trimStart('0').padStart(10, '0') + "&dateRange=custom&startdt=$ab&enddt=$bis"

    // adsh: identifier of the filing; the search returns one hit per document (main document and exhibits), here one per filing.
    data class Treffer(val adsh: String, val tag: String, val form: String, val datei: String) {
        val schluessel: String get() = "$tag|$adsh"
    }

    // Hits of the response, the first per filing, newest first; without the forms of insiders and shareholders.
    fun matchFor(text: String): List<Treffer> = runCatching {
        val hits = json.parseToJsonElement(text).jsonObject["hits"]?.jsonObject?.get("hits")?.jsonArray ?: return emptyList()
        hits.mapNotNull { h ->
            val o = h.jsonObject
            val q = o["_source"]?.jsonObject ?: return@mapNotNull null
            val id = o["_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val adsh = q["adsh"]?.jsonPrimitive?.contentOrNull ?: id.substringBefore(':')
            val tag = q["file_date"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val form = (q["root_forms"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: q["form"]?.jsonPrimitive?.contentOrNull).orEmpty()
            if (adsh.isBlank() || tag.length != 10 || form.uppercase() in AUSGENOMMEN) return@mapNotNull null
            Treffer(adsh, tag, form, id.substringAfter(':', "").substringAfterLast('/'))
        }.distinctBy { it.adsh }.sortedByDescending { it.schluessel }
    }.getOrDefault(emptyList())

    // Start of the search: the day of the latest reported filing, otherwise the day on which the alert was set.
    fun fromDay(a: PriceAlert): String =
        a.merk.substringBefore('|').takeIf { it.length == 10 } ?: LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()

    // ------------------------------------------------------------ Check

    // Hits of the alert that are new: not before the day on which the alert was set, and after the last reported one.
    fun newEntries(a: PriceAlert, treffer: List<Treffer>): List<Treffer> {
        val seit = LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()
        return treffer.filter { it.tag >= seit && it.schluessel > a.merk }
    }

    // treffer: null = not queried today (do nothing); empty = queried without a new hit. Every query sets the trading day of the
    // check, so that it does not run again the same day.
    fun verify(a: PriceAlert, treffer: List<Treffer>?, heute: Long): Alarmarten.Ergebnis {
        if (treffer == null) return Alarmarten.Ergebnis(a, false)
        val geprueft = a.copy(gemeldetAm = heute)
        val neu = newEntries(a, treffer)
        if (neu.isEmpty()) return Alarmarten.Ergebnis(geprueft, false)
        val letzte = neu.maxBy { it.schluessel }
        val text = Sec0712Texte.t(if (neu.size == 1) "ft.meldung" else "ft.meldung.n", wordFor(a.art).orEmpty(), displayFormName(letzte.form), dayText(letzte.tag), neu.size.toString())
        return Alarmarten.Ergebnis(geprueft.copy(merk = letzte.schluessel), true, neu.size.toDouble(), TAG, text)
    }

    private fun displayFormName(form: String): String = form.trim().ifEmpty { "SEC" }

    private fun dayText(iso: String): String {
        val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
        val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
        return d.format(java.time.format.DateTimeFormatter.ofPattern(if (deutsch) "dd.MM.yyyy" else "d MMM yyyy", if (deutsch) java.util.Locale.GERMAN else java.util.Locale.ENGLISH))
    }
}
