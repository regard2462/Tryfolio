package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

// Order backlog from the SEC's XBRL data (companyconcept, us-gaap:RevenueRemainingPerformanceObligation): the
// contractually committed revenue not yet recognized. State per quarter from 10-Q and 10-K, plus the last
// annual revenue for the multiple. The API delivers the share that becomes revenue within twelve months
// without a time axis (that is only in the document), so it is left out.
object Auftragsbestand {
    const val BEGRIFF = "RevenueRemainingPerformanceObligation"
    val UMSATZ_BEGRIFFE = listOf(
        "RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet",
    )

    private val FORMEN = setOf("10-K", "10-K/A", "10-Q", "10-Q/A", "20-F", "40-F")

    data class Punkt(val beginn: String, val ende: String, val wert: Double, val form: String, val eingang: String)

    // verlauf: the latest quarterly states, oldest first; vorjahr: state about a year before the current one
    data class Ergebnis(val aktuell: Punkt, val verlauf: List<Punkt>, val vorjahr: Punkt?, val umsatz: Double?, val umsatzJahr: Int?) {
        // Change compared with the previous year in percent
        val aenderung: Double? get() = vorjahr?.takeIf { it.wert > 0 }?.let { (aktuell.wert / it.wert - 1) * 100 }

        // Order backlog divided by annual revenue
        val faktor: Double? get() = umsatz?.takeIf { it > 0 }?.let { aktuell.wert / it }
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun addressFrom(cik: String, begriff: String): String =
        "https://data.sec.gov/api/xbrl/companyconcept/CIK" + cik.trimStart('0').padStart(10, '0') + "/us-gaap/$begriff.json"

    // Values of the answer in US dollars; empty on errors or another currency
    fun seriesOf(text: String): List<Punkt> = runCatching {
        json.parseToJsonElement(text).jsonObject["units"]!!.jsonObject["USD"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            Punkt(
                beginn = o["start"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ende = o["end"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                wert = o["val"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                form = o["form"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                eingang = o["filed"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    private fun dayOf(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    // One value per reference date (the last one filed), only from annual and quarterly reports, oldest first
    fun cumulativeLevels(punkte: List<Punkt>): List<Punkt> =
        punkte.filter { it.form in FORMEN }.groupBy { it.ende }.map { (_, g) -> g.maxBy { it.eingang } }.sortedBy { it.ende }

    // Annual revenue: the last full fiscal year (340 to 380 days) that ends at most 15 days after the reference date
    // and is not older than 400 days before it
    fun annualRevenue(punkte: List<Punkt>, stichtag: LocalDate): Punkt? =
        punkte.filter { it.form in FORMEN && it.beginn.isNotBlank() }.filter { p ->
            val b = dayOf(p.beginn) ?: return@filter false
            val e = dayOf(p.ende) ?: return@filter false
            val dauer = ChronoUnit.DAYS.between(b, e)
            val abstand = ChronoUnit.DAYS.between(e, stichtag)
            dauer in 340..380 && abstand in -15..400
        }.groupBy { it.ende }.map { (_, g) -> g.maxBy { it.eingang } }.maxByOrNull { it.ende }

    // Analysis; null without states, with value 0 or if the company has not reported the figure for more than 550 days.
    // umsatz: series of the first revenue concept that the company reports (empty if there is none)
    fun evaluate(bestand: List<Punkt>, umsatz: List<Punkt>, heute: LocalDate): Ergebnis? {
        val s = cumulativeLevels(bestand)
        val aktuell = s.lastOrNull() ?: return null
        val ende = dayOf(aktuell.ende) ?: return null
        if (aktuell.wert <= 0 || ChronoUnit.DAYS.between(ende, heute) > 550) return null
        val vorjahrZiel = ende.minusYears(1)
        val vorjahr = s.filter { it !== aktuell }.minByOrNull { p -> dayOf(p.ende)?.let { abs(ChronoUnit.DAYS.between(it, vorjahrZiel)) } ?: Long.MAX_VALUE }
            ?.takeIf { p -> dayOf(p.ende)?.let { abs(ChronoUnit.DAYS.between(it, vorjahrZiel)) <= 25 } == true }
        val verlauf = s.filter { p -> dayOf(p.ende)?.let { ChronoUnit.DAYS.between(it, ende) <= 800 } == true }.takeLast(9)
        val jahr = annualRevenue(umsatz, ende)
        return Ergebnis(aktuell, verlauf, vorjahr, jahr?.wert, jahr?.ende?.take(4)?.toIntOrNull())
    }

    private fun abs(v: Long) = if (v < 0) -v else v
}

// Fetch per company: first the order backlog (404: the company does not report it, then it ends), then the annual revenue via the
// first concept that delivers values. At most five small queries, results stay in memory for twelve hours, including
// „keine Daten“; network errors are not remembered.
object AuftragsbestandAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Auftragsbestand.Ergebnis?>>()
    private const val GUELTIG_MS = 12 * 3_600_000L

    private class Fehler : Exception()

    private suspend fun seriesOf(cik: String, begriff: String, kennung: String): List<Auftragsbestand.Punkt> {
        val a = FirmaSec.buildRequest(Auftragsbestand.addressFrom(cik, begriff), kennung, max = 1_000_000)
        return when {
            a.ok -> Auftragsbestand.seriesOf(a.text.orEmpty())
            a.code == 404 -> emptyList()
            else -> throw Fehler()
        }
    }

    suspend fun loadFrom(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis(), heute: LocalDate = LocalDate.now(java.time.ZoneOffset.UTC)): Auftragsbestand.Ergebnis? =
        sperre.withLock {
            val bekannt = speicher[cik]
            if (bekannt != null && jetzt - bekannt.first < GUELTIG_MS) return@withLock bekannt.second
            val ergebnis = try {
                val bestand = seriesOf(cik, Auftragsbestand.BEGRIFF, kennung)
                if (bestand.isEmpty()) null
                else {
                    var umsatz = emptyList<Auftragsbestand.Punkt>()
                    val ende = Auftragsbestand.cumulativeLevels(bestand).lastOrNull()?.ende?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    for (b in Auftragsbestand.UMSATZ_BEGRIFFE) {
                        val r = seriesOf(cik, b, kennung)
                        if (ende != null && Auftragsbestand.annualRevenue(r, ende) != null) { umsatz = r; break }
                    }
                    Auftragsbestand.evaluate(bestand, umsatz, heute)
                }
            } catch (e: Fehler) {
                return@withLock null
            } catch (e: FirmaSec.Gesperrt) {
                return@withLock null
            }
            speicher[cik] = jetzt to ergebnis
            ergebnis
        }
}
