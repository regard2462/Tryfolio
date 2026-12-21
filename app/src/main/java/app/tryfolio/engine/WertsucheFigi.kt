package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Map ISIN and WKN to Yahoo tickers via the free identifier mapping of OpenFIGI (without registration) [0.73].
// Yahoo finds most ISINs itself, but no WKNs and some ISINs not at all; here there is only reading and computing.
object WertsucheFigi {

    // A listing from the response: ticker of the exchange, its ID (Bloomberg) and type.
    data class Eintrag(val ticker: String, val boerse: String, val name: String, val art: String)

    // Body of the request for an identifier; idTyp is ID_ISIN or ID_WERTPAPIER (WKN).
    fun buildRequest(wkn: Boolean, kennung: String): String =
        "[{\"idType\":\"" + (if (wkn) "ID_WERTPAPIER" else "ID_ISIN") + "\",\"idValue\":\"" + kennung.filter { it.isLetterOrDigit() } + "\"}]"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Listings of the first query; empty on errors, warnings („No identifier found“) and an unreadable response.
    fun readFrom(antwort: String): List<Eintrag> {
        val wurzel = runCatching { json.parseToJsonElement(antwort).jsonArray }.getOrNull() ?: return emptyList()
        val daten = (wurzel.firstOrNull() as? JsonObject)?.get("data") as? JsonArray ?: return emptyList()
        return daten.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun fieldOf(k: String) = o[k]?.runCatching { jsonPrimitive.contentOrNull }?.getOrNull().orEmpty()
            val t = fieldOf("ticker")
            val b = fieldOf("exchCode")
            if (t.isEmpty() || b.isEmpty()) null else Eintrag(t, b, fieldOf("name"), fieldOf("securityType"))
        }
    }

    // Exchanges (Bloomberg ID) and the suffix of the Yahoo ticker; US venues have none.
    private val ZUSATZ = mapOf(
        "US" to "", "UN" to "", "UW" to "", "UQ" to "", "UA" to "", "UR" to "", "UP" to "", "UV" to "", "UF" to "",
        "GY" to ".DE", "GR" to ".DE", "GF" to ".F", "GS" to ".SG", "GM" to ".MU", "GH" to ".HM", "GD" to ".DU", "GB" to ".BE", "GI" to ".HA",
        "LN" to ".L", "FP" to ".PA", "NA" to ".AS", "BB" to ".BR", "IM" to ".MI", "SM" to ".MC", "PL" to ".LS",
        "SW" to ".SW", "SE" to ".SW", "AV" to ".VI", "SS" to ".ST", "DC" to ".CO", "NO" to ".OL", "FH" to ".HE", "ID" to ".IR",
        "PW" to ".WA", "CT" to ".TO", "CV" to ".V", "AU" to ".AX", "NZ" to ".NZ", "JT" to ".T", "HK" to ".HK", "KS" to ".KS",
        "TT" to ".TW", "SP" to ".SI", "IN" to ".NS", "IB" to ".BO", "BZ" to ".SA", "MM" to ".MX", "SJ" to ".JO", "TI" to ".IS",
    )

    // Yahoo ticker for an entry, null for exchanges without a mapping (quotes in a foreign currency, trading platforms).
    fun yahooTicker(e: Eintrag): String? {
        val z = ZUSATZ[e.boerse] ?: return null
        var t = e.ticker.trim().uppercase().replace('/', '-').replace(' ', '-')
        if (t.isEmpty()) return null
        if (z == ".HK" && t.all { it.isDigit() }) t = t.padStart(4, '0')
        return t + z
    }

    // Candidates for confirmation at Yahoo: the user's home exchange first, then the main exchange of the ISIN country,
    // then US, then the others in the order of the response. Without duplicates, at most max.
    fun candidatesFor(eintraege: List<Eintrag>, kennung: String, land: String, max: Int = 5): List<String> {
        val heimat = Wertsuche.homeSuffix(land)
        val haupt = if (kennung.length >= 2 && kennung[0].isLetter()) Wertsuche.homeSuffix(kennung.substring(0, 2)) else null
        val alle = eintraege.mapNotNull { yahooTicker(it) }.distinct()
        fun rankOf(s: String): Int {
            val z = Wertsuche.extrasOf(s)
            return when {
                heimat != null && z == heimat -> 0
                haupt != null && z == haupt -> 1
                z.isEmpty() -> 2
                else -> 3
            }
        }
        return alle.sortedBy { rankOf(it) }.take(max)
    }
}
