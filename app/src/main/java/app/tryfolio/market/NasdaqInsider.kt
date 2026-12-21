package app.tryfolio.market

import app.tryfolio.engine.Luecke
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

// Insider transactions per US stock from the filings that Nasdaq lists on its page: key-free fallback
// when the stored SEC state (SecInsider) is outdated and no contact address for the SEC is
// entered. As with the SEC, only purchases and sales on the exchange are counted (Buy, Sell and the plan versions
// Automatic Buy and Automatic Sell); grants, exercises, gifts and off-exchange dispositions do not
// count. Pure reading and merging logic, testable without network.
object NasdaqInsider {
    // Rows per fetch; the response also states the total number.
    const val LIMIT = 100

    // Stored for three hours
    const val HALTBAR_MS = 3 * 3_600_000L

    // Days before the date of the SEC data from which Nasdaq rows count: the date is the day of the filing, the transaction
    // is one to two trading days before that.
    private const val PUFFER_TAGE = 3L

    // Prefix of the ID (instead of an Accession Number), so that a later arriving SEC filing replaces the row.
    const val KENNUNG = "nq-"

    fun addressFrom(symbol: String) =
        "https://api.nasdaq.com/api/company/" + symbol.trim().lowercase() + "/insider-trades?limit=$LIMIT&type=ALL&sortColumn=lastDate&sortOrder=DESC"

    // Nasdaq only handles pure letters and digits as symbols for this endpoint (no classes like BRK-B, no exchange suffixes).
    fun isFetchable(symbol: String): Boolean = symbol.isNotBlank() && symbol.length <= 6 && symbol.all { it in 'A'..'Z' || it in 'a'..'z' }

    // One row of the table (purchase or sale on the exchange).
    data class Zeile(
        val person: String, val beziehung: String, val tag: String, val kauf: Boolean, val automatisch: Boolean, val direkt: Boolean,
        val stueck: Double, val preis: Double, val gehalten: Double?,
    )

    // zeilen: only purchases and sales on the exchange with price; gelesen: rows of the response in total; gesamt: number of
    // filings according to the response; aeltester: day of the oldest row read (YYYY-MM-DD, empty without rows).
    class Antwort(val zeilen: List<Zeile>, val gelesen: Int, val gesamt: Int, val aeltester: String) {
        val gekuerzt: Boolean get() = gesamt > gelesen
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.content?.trim().orEmpty()

    // Number like "1,366,000" or "$219.72"; null for text without digits
    internal fun numberFrom(s: String): Double? = s.replace(",", "").replace("$", "").trim().toDoubleOrNull()

    // Day "9/21/2026" or "11/04/2026" as YYYY-MM-DD
    internal fun dayOf(s: String): String = NasdaqKalender.dateOf(s)?.toString().orEmpty()

    // null for an unreadable response or a missing table; a table without rows is a valid, empty response.
    fun readFrom(text: String): Antwort? = runCatching {
        val wurzel = json.parseToJsonElement(text).obj() ?: return null
        val tabelle = wurzel["data"].obj()?.get("transactionTable").obj() ?: return null
        val zeilen = (tabelle["table"].obj()?.get("rows") as? JsonArray) ?: return null
        val roh = zeilen.mapNotNull { it.obj() }
        val gesamt = numberFrom(tabelle["totalRecords"].text())?.toInt() ?: roh.size
        val aeltester = roh.map { dayOf(it["lastDate"].text()) }.filter { it.isNotEmpty() }.minOrNull().orEmpty()
        val gelesen = roh.mapNotNull { z ->
            val art = z["transactionType"].text().lowercase()
            val kauf = art == "buy" || art == "automatic buy"
            if (!kauf && art != "sell" && art != "automatic sell") return@mapNotNull null
            val stueck = numberFrom(z["sharesTraded"].text())?.takeIf { it > 0 } ?: return@mapNotNull null
            // Without a price in the filing (mixed prices, footnote) the amount cannot be given: no row
            val preis = numberFrom(z["lastPrice"].text())?.takeIf { it > 0 } ?: return@mapNotNull null
            val t = dayOf(z["lastDate"].text()).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val person = z["insider"].text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Zeile(
                person, z["relation"].text(), t, kauf, art.startsWith("automatic"), !z["ownType"].text().equals("Indirect", true),
                stueck, preis, numberFrom(z["sharesHeld"].text()),
            )
        }
        Antwort(gelesen, roh.size, gesamt, aeltester)
    }.getOrNull()

    // "STEVENS MARK A" as "Mark A Stevens" (like the names of the SEC records in the app); numerals of name suffixes stay uppercase.
    internal fun name(roh: String): String = SecInsider.displayNameOf(roh.trim().split(Regex("\\s+")).joinToString(" ") { w ->
        if (w.uppercase() in setOf("II", "III", "IV")) w.uppercase()
        else w.split("-").joinToString("-") { t -> t.split("'").joinToString("'") { u -> u.lowercase().replaceFirstChar { it.uppercase() } } }
    })

    // Key for comparing persons: lowercase without punctuation and multiple spaces.
    fun personKey(name: String): String = name.lowercase().filter { it.isLetterOrDigit() || it == ' ' }.trim().replace(Regex("\\s+"), " ")

    // From this day (YYYY-MM-DD) Nasdaq rows count: a few days before the date of the SEC data, or in case of a gap before its
    // start. Empty without a readable date (then everything counts).
    fun fromDay(stand: String, luecke: Luecke.Spanne?): String =
        runCatching { LocalDate.parse(luecke?.takeIf { !it.leer }?.von ?: stand).minusDays(PUFFER_TAGE).toString() }.getOrDefault("")

    class Ergebnis(val geschaefte: List<SecInsider.Geschaeft>, val lueckeVon: String, val lueckeBis: String)

    // Combine rows per person, day and direction into one transaction (like SecInsider.form4 per filing):
    // units and amount over all rows, holdings afterwards and units for the share only from directly held rows. With
    // several direct rows on one day, the smallest holding applies after sales, the largest after purchases.
    // name/cik: company from the existing filings. Only days after ab. If the response does not reach back to ab (more
    // filings than rows), the span from ab to the oldest row remains as a gap.
    fun evaluate(a: Antwort, symbol: String, firma: String, cik: String, ab: String): Ergebnis {
        val k = symbol.trim().uppercase()
        val liste = a.zeilen.filter { it.tag > ab }.groupBy { Triple(personKey(it.person), it.tag, it.kauf) }.map { (_, z) ->
            val erste = z.first()
            val n = z.sumOf { it.stueck }
            val wert = z.sumOf { it.stueck * it.preis }
            val direkt = z.filter { it.direkt }
            val bestaende = direkt.mapNotNull { it.gehalten }
            val beziehung = z.map { it.beziehung }.firstOrNull { it.isNotBlank() }.orEmpty()
            val rolle = SecInsider.roleOf(beziehung.contains("director", true), beziehung.contains("officer", true), beziehung)
            SecInsider.Geschaeft(
                a = KENNUNG + k + "-" + erste.tag + "-" + personKey(erste.person).replace(' ', '_'),
                k = k, e = firma.ifBlank { k }, c = cik, p = name(erste.person), r = rolle, t = "", kauf = erste.kauf, d = erste.tag,
                n = n, preis = if (n > 0) wert / n else 0.0, wert = wert,
                nach = if (erste.kauf) bestaende.maxOrNull() else bestaende.minOrNull(),
                plan = !erste.kauf && z.any { it.automatisch }, nd = direkt.sumOf { it.stueck },
            )
        }.sortedByDescending { it.d }
        val luecke = a.gekuerzt && a.aeltester.isNotEmpty() && a.aeltester > ab && ab.isNotEmpty()
        return Ergebnis(liste, if (luecke) ab else "", if (luecke) a.aeltester else "")
    }
}
