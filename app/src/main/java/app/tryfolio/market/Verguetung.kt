package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Executive compensation from the proxy filing (DEF 14A) [0.77]: the table „Pay versus Performance“ has since 2022 been
// in the filing as XBRL (taxonomy ecd) and comes via the individual query per concept at data.sec.gov
// (api/xbrl/companyconcept), around 1 KB per concept instead of the 5 MB complete file. Values that a company splits by person
// because of several CEOs in the year are not delivered by the API; such years are missing.
object Verguetung {
    const val CEO = "PeoTotalCompAmt"
    const val ZUGEFLOSSEN = "PeoActuallyPaidCompAmt"
    const val UEBRIGE = "NonPeoNeoAvgTotalCompAmt"
    const val RENDITE = "TotalShareholderRtnAmt"

    // One value of the series: fiscal year from beginn to ende (JJJJ-MM-TT), filing and day of its receipt.
    data class Punkt(val beginn: String, val ende: String, val wert: Double, val accn: String, val form: String, val eingang: String)

    // One fiscal year; rendite in percent (stock with dividends), null without a statement.
    data class Jahr(val jahr: Int, val ceo: Double?, val zugeflossen: Double?, val uebrige: Double?, val rendite: Double?)

    data class Ergebnis(val jahre: List<Jahr>) {
        val aktuell: Jahr get() = jahre.last()
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun adresse(cik: String, begriff: String): String =
        "https://data.sec.gov/api/xbrl/companyconcept/CIK" + cik.trimStart('0').padStart(10, '0') + "/ecd/$begriff.json"

    // Values of the response (unit USD), empty on errors.
    fun reihe(text: String): List<Punkt> = runCatching {
        val einheiten = json.parseToJsonElement(text).jsonObject["units"]!!.jsonObject.values.first().jsonArray
        einheiten.mapNotNull { e ->
            val o = e.jsonObject
            Punkt(
                beginn = o["start"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ende = o["end"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                wert = o["val"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                accn = o["accn"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                form = o["form"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                eingang = o["filed"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    // Only fiscal years of about one year (partial years and quarterly values are dropped).
    private fun jahreslang(p: Punkt): Boolean = runCatching {
        if (p.beginn.isBlank()) return true
        val tage = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(p.beginn), java.time.LocalDate.parse(p.ende))
        tage in 340..380
    }.getOrDefault(false)

    private fun endgueltig(p: Punkt) = if (p.form.startsWith("DEF")) 1 else 0

    // One value per fiscal year (end): the same number appears in several filings, the final and latest applies.
    fun jahresreihe(punkte: List<Punkt>): Map<String, Double> =
        punkte.filter(::jahreslang).groupBy { it.ende }
            .mapValues { (_, g) -> g.maxWith(compareBy<Punkt> { endgueltig(it) }.thenBy { it.eingang }).wert }

    // Return per fiscal year in percent. The series is the value of $100 invested at the beginning of the first year of a
    // filing; it is valid only within one filing. The latest final filing counts, the
    // first year is calculated against 100.
    fun renditen(punkte: List<Punkt>): Map<String, Double> {
        val gueltig = punkte.filter(::jahreslang)
        val meldung = gueltig.maxWithOrNull(compareBy<Punkt> { endgueltig(it) }.thenBy { it.eingang }.thenBy { it.accn })?.accn ?: return emptyMap()
        val reihe = gueltig.filter { it.accn == meldung }.sortedBy { it.ende }
        val aus = LinkedHashMap<String, Double>()
        var vorher = 100.0
        for (p in reihe) {
            if (vorher > 0 && p.wert >= 0) aus[p.ende] = (p.wert / vorher - 1) * 100
            vorher = p.wert
        }
        return aus
    }

    // Years with CEO compensation, the last five at most, oldest first. Without CEO values null.
    fun auswerten(ceo: List<Punkt>, zugeflossen: List<Punkt>, uebrige: List<Punkt>, rendite: List<Punkt>, hoechstens: Int = 5): Ergebnis? {
        val c = jahresreihe(ceo)
        if (c.isEmpty()) return null
        val z = jahresreihe(zugeflossen)
        val u = jahresreihe(uebrige)
        val r = renditen(rendite)
        val jahre = c.keys.sorted().takeLast(hoechstens).mapNotNull { ende ->
            val j = ende.take(4).toIntOrNull() ?: return@mapNotNull null
            Jahr(j, c[ende], z[ende], u[ende], r[ende])
        }
        return if (jahre.isEmpty()) null else Ergebnis(jahre)
    }
}
