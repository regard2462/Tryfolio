package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// IPOs (5.94): announced, filed, priced and withdrawn offerings. Since 5.95 mainly
// from the Nasdaq calendar (NasdaqKalender.parseIpoStudy, key-free), supplemented with the user's key by
// Finnhub. Finnhub allows display for the user themselves, not redistribution; the app shows the data only on
// the device. Without both, the prospectuses from the SEC's daily index remain (SecIpo).
object IpoKalender {

    // The key goes as a header (FinnhubKurse.kopf), never into the address
    fun finnhubIpoUrl(von: LocalDate, bis: LocalDate) =
        "https://finnhub.io/api/v1/calendar/ipo?from=$von&to=$bis"
    const val SEITE = "https://finnhub.io/docs/api/ipo-calendar"

    // A company's prospectuses at the SEC for humans (without contact address only as a link).
    fun edgarPageUrl(cik: String) = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=$cik&type=&dateb=&owner=include&count=40"

    // SEC full-text search for the company name in prospectuses, for offerings without a known CIK.
    fun edgarSearchUrl(name: String) = "https://www.sec.gov/edgar/search/#/q=" +
        java.net.URLEncoder.encode("\"" + name.trim() + "\"", "UTF-8").replace("+", "%20") + "&forms=S-1,F-1,424B4"

    // SEC company search by name (Atom), for offerings without a ticker.
    fun companySearchUrl(name: String) = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&company=" +
        java.net.URLEncoder.encode(name.trim(), "UTF-8") + "&type=&dateb=&owner=include&count=10&output=atom"

    private val SUCHE_CIK = Regex("<cik>\\s*(\\d+)\\s*</cik>")
    private val SUCHE_NAME = Regex("<conformed-name>([^<]+)</conformed-name>")

    // CIK from the company search response: only if it names exactly one company and its name matches (gleich: comparison
    // of two company names). With several hits the response names no names, then null.
    fun cikFromSearch(atom: String, gleich: (String) -> Boolean): String? {
        val name = SUCHE_NAME.findAllSparingly(atom).map { it.groupValues[1].trim() }.toList().singleOrNull() ?: return null
        if (!gleich(name.replace("&amp;", "&"))) return null
        return SUCHE_CIK.findAllSparingly(atom).map { it.groupValues[1].trimStart('0') }.distinct().toList().singleOrNull()?.takeIf { it.isNotEmpty() }
    }

    enum class Status { ANGEKUENDIGT, EINGEREICHT, PREIS, ZURUECK }

    // An offering in the calendar. deal: key from the name, preis: text of the source (single price or range
    // „14.00-16.00“), volumen in dollars, tag: day since 1970 (expected, filed, priced or withdrawn).
    data class Angebot(
        val deal: String,
        val symbol: String?,
        val name: String,
        val boerse: String?,
        val preis: String?,
        val aktien: Long?,
        val volumen: Double?,
        val tag: Long?,
        val status: Status,
    ) {
        // Shell company: name with „Acquisition“, units with five-character ticker ending in U (also filed, still
        // without price) or four-character ticker ending in U at 10 dollars
        val spac: Boolean get() = Regex("(?i)\\bacquisitions?\\b|\\bSPAC\\b|\\bblank[ -]check\\b").containsMatchIn(name) ||
            symbol?.let { it.length >= 5 && it.endsWith("U") } == true ||
            (symbol?.let { it.length == 4 && it.endsWith("U") } == true && preisZahl == 10.0)

        // Midpoint of the range or the single price
        val preisZahl: Double? get() = preis?.split('-', '–')?.mapNotNull { numberFrom(it) }?.takeIf { it.isNotEmpty() }?.average()
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun numberFrom(s: String): Double? = s.replace(Regex("[$,\\s]"), "").removeSuffix("USD").toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() && it != "--" }
    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

    private fun status(s: String?): Status? = when (s?.lowercase()) {
        "expected" -> Status.ANGEKUENDIGT
        "filed" -> Status.EINGEREICHT
        "priced" -> Status.PREIS
        "withdrawn" -> Status.ZURUECK
        else -> null
    }

    // Response of /calendar/ipo; null if it is not readable (error message, block), empty without entries.
    fun parseFinnhubIpos(text: String): List<Angebot>? = runCatching {
        val o = json.parseToJsonElement(text).obj() ?: return null
        if (!o.containsKey("ipoCalendar")) return null
        val zeilen = (o["ipoCalendar"] as? JsonArray).orEmpty().mapNotNull { it.obj() }
        joinTogether(zeilen.mapNotNull { z ->
            val name = z["name"].text() ?: return@mapNotNull null
            val st = status(z["status"].text()) ?: return@mapNotNull null
            Angebot(
                deal = name.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim(),
                symbol = z["symbol"].text()?.uppercase(),
                name = name,
                boerse = z["exchange"].text(),
                preis = z["price"].text(),
                aktien = z["numberOfShares"].text()?.let(::numberFrom)?.toLong()?.takeIf { it > 0 },
                volumen = z["totalSharesValue"].text()?.let(::numberFrom)?.takeIf { it > 0 },
                tag = z["date"].text()?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() },
                status = st,
            )
        })
    }.getOrNull()

    // The volume matches shares times price (midpoint of the range): if the source deviates by more than five percent, the calculation applies (873).
    fun consistentOffer(a: Angebot): Angebot {
        val p = a.preisZahl ?: return a
        val n = a.aktien ?: return a
        val v = a.volumen ?: return a
        val rechnung = n * p
        return if (rechnung.isFinite() && rechnung > 0 && kotlin.math.abs(v / rechnung - 1.0) > 0.05) a.copy(volumen = rechnung) else a
    }

    // Per offering the newest state (priced before withdrawn before announced before filed).
    fun joinTogether(liste: List<Angebot>): List<Angebot> {
        val rang = mapOf(Status.PREIS to 3, Status.ZURUECK to 2, Status.ANGEKUENDIGT to 1, Status.EINGEREICHT to 0)
        return liste.groupBy { it.deal }.values.map { g ->
            consistentOffer(g.maxWith(compareBy<Angebot> { rang.getValue(it.status) }.thenBy { it.tag ?: 0L }))
        }
    }

    // ------------------------------------------------------------ Prospectuses at the SEC

    // A filing: form, day (YYYY-MM-DD) and link to the document.
    data class Dokument(val formular: String, val tag: String, val link: String)

    // Forms around the IPO: prospectus and amendments, final prospectus, effectiveness, withdrawal.
    val FORMULARE = setOf("S-1", "S-1/A", "F-1", "F-1/A", "424B4", "424B1", "EFFECT", "RW", "S-1MEF")

    fun submissionsUrlFor(cik: String) = "https://data.sec.gov/submissions/CIK" + cik.padStart(10, '0') + ".json"

    fun parseIpoDocuments(cik: String, text: String): List<Dokument> = runCatching {
        val r = json.parseToJsonElement(text).obj()?.get("filings").obj()?.get("recent").obj() ?: return emptyList()
        fun columnOf(k: String) = (r[k] as? JsonArray).orEmpty().map { it.text().orEmpty() }
        val form = columnOf("form")
        val tag = columnOf("filingDate")
        val nr = columnOf("accessionNumber")
        val datei = columnOf("primaryDocument")
        form.indices.mapNotNull { i ->
            val f = form[i]
            if (f !in FORMULARE) return@mapNotNull null
            val n = nr.getOrNull(i)?.replace("-", "")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val d = datei.getOrNull(i).orEmpty()
            val link = if (d.isEmpty()) "https://www.sec.gov/Archives/edgar/data/$cik/$n/" else "https://www.sec.gov/Archives/edgar/data/$cik/$n/$d"
            Dokument(f, tag.getOrNull(i).orEmpty(), link)
        }.sortedByDescending { it.tag }
    }.getOrDefault(emptyList())
}
