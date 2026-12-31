package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// Nasdaq Nordic and Baltic (since 5.95): ad-hoc disclosures on executives' own-account transactions (Managers
// Transactions) via Nasdaq's news interface. Denmark, Finland and Iceland run through
// one group, the Baltic exchanges through the other. Only addresses and pure readers, the fetches run
// later via MarketApi.anfrage; releaseTime is in Europe/Berlin, the query in CET.
object NasdaqNordic {

    val LAENDER = setOf("DK", "FI", "IS", "EE", "LV", "LT")

    // Iceland runs through the same group as Denmark and Finland.
    fun groupFor(land: String): String? = when (land.trim().uppercase()) {
        "DK", "FI", "IS" -> "NordicMainMarkets"
        "EE", "LV", "LT" -> "BalticMainMarkets"
        else -> null
    }

    private val RECHTSFORMEN = setOf("a/s", "as", "oyj", "abp", "oy", "hf", "ab", "asa", "plc", "a", "b", "(publ)")
    private val PAARE = setOf("class a", "class b", "ser. a", "ser. b")

    // Company name without legal form and share class at the end, removed repeatedly and trimmed; never empty (then
    // the trimmed original name).
    // Leading legal forms of Baltic companies („AB Ignitis grupe“, „AS PRFoods“)
    private val VORNE = setOf("ab", "as", "uab", "sia", "aas", "jsc", "akciju", "aktsiaselts")

    fun searchName(name: String): String {
        // Additions in parentheses („Kesko (B)“, „Lumo Kodit (Kojamo)“) are not part of the name at Nasdaq
        val ohneKlammer = name.replace(Regex("\\([^)]*\\)"), " ")
        val worte = ohneKlammer.split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        while (worte.size > 1 && worte.first().trimEnd(',', '.').lowercase() in VORNE) worte.removeAt(0)
        var weiter = true
        while (weiter && worte.isNotEmpty()) {
            weiter = false
            val letzte = worte.last().trimEnd(',', '.')
            if (letzte.isEmpty()) { worte.removeAt(worte.size - 1); weiter = true; continue }
            worte[worte.size - 1] = letzte
            if (letzte.lowercase() in RECHTSFORMEN && worte.size > 1) {
                worte.removeAt(worte.size - 1); weiter = true; continue
            }
            if (worte.size > 2) {
                val paar = (worte[worte.size - 2] + " " + letzte).lowercase()
                if (paar in PAARE) { worte.removeAt(worte.size - 1); worte.removeAt(worte.size - 1); weiter = true }
            }
        }
        val aus = worte.joinToString(" ").trim()
        return aus.ifEmpty { name.trim() }
    }

    // UTF-8 percent encoding with spaces as %20; unreserved characters stay.
    private fun encodeSymbol(s: String): String {
        val hex = "0123456789ABCDEF"
        val aus = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c in 0x30..0x39 || c in 0x41..0x5A || c in 0x61..0x7A || c == 0x2D || c == 0x2E || c == 0x5F || c == 0x7E)
                aus.append(c.toChar())
            else aus.append('%').append(hex[c ushr 4]).append(hex[c and 15])
        }
        return aus.toString()
    }

    // Query of a period with free-text search for the company name; null if the country has no group.
    fun addressFrom(land: String, name: String, von: LocalDate, bis: LocalDate, anzahl: Int = 20): String? {
        val g = groupFor(land) ?: return null
        val suche = encodeSymbol(searchName(name))
        return "https://api.news.eu.nasdaq.com/news/query.action?type=json&showAttachments=true&showCnsSpecific=true" +
            "&showCompany=true&countResults=false&market=&cnscategory=Managers%27%20Transactions&fromDate=$von&toDate=$bis" +
            "&globalGroup=exchangeNotice&globalName=$g&displayLanguage=en&language=&timeZone=CET" +
            "&dateMask=yyyy-MM-dd+HH%3Amm%3Ass&dir=DESC&limit=$anzahl&start=0&freeText=$suche&company="
    }

    // A filing with time in milliseconds and attachments as pairs of file name and URL.
    data class Meldung(val zeit: Long, val firma: String, val titel: String, val markt: String, val link: String, val anhaenge: List<Pair<String, String>>)

    // JSON of the interface: results.item[] or a plain list; null for a parser error or missing
    // list, only a valid empty array yields an empty list. Only https links are taken over.
    fun readFrom(jsonText: String): List<Meldung>? = try {
        val wurzel = Json.parseToJsonElement(jsonText)
        val items = wurzel as? JsonArray
            ?: ((wurzel as? JsonObject)?.get("results") as? JsonObject)?.get("item") as? JsonArray
            ?: return null
        items.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val titel = (o["headline"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val firma = (o["company"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (titel.isEmpty() || firma.isEmpty()) return@mapNotNull null
            Meldung(
                zeit = parseTimestamp((o["releaseTime"] as? JsonPrimitive)?.content),
                firma = firma,
                titel = titel,
                markt = (o["market"] as? JsonPrimitive)?.content.orEmpty(),
                link = (o["messageUrl"] as? JsonPrimitive)?.content.orEmpty().takeIf { it.startsWith("https://") }.orEmpty(),
                anhaenge = (o["attachment"] as? JsonArray).orEmpty().mapNotNull { a ->
                    val x = a as? JsonObject ?: return@mapNotNull null
                    val datei = (x["fileName"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    val url = (x["attachmentUrl"] as? JsonPrimitive)?.content.orEmpty()
                    if (datei.isNotEmpty() && url.startsWith("https://")) datei to url else null
                },
            )
        }
    } catch (_: Exception) { null }

    // releaseTime like "2026-11-03 14:30:00" is in Europe/Berlin; 0 for an unreadable value.
    private fun parseTimestamp(s: String?): Long {
        val m = s?.trim()?.let { Regex("(\\d{4})-(\\d{2})-(\\d{2}) (\\d{2}):(\\d{2}):(\\d{2})").matchEntire(it) } ?: return 0L
        return runCatching {
            LocalDateTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].toInt())
                .atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    // Does the filing belong to this company: search names equal, or one starts with the other plus a space.
    fun fitsTo(m: Meldung, name: String): Boolean {
        // Without accents, otherwise „Ignitis grupė“ and „Ignitis grupe“ read as different
        val a = InsiderWelt.name(InsiderEuropa.stripAccents(searchName(m.firma)))
        val b = InsiderWelt.name(InsiderEuropa.stripAccents(searchName(name)))
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.startsWith("$b ") || b.startsWith("$a ")
    }
}
