package app.tryfolio.engine

import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.Quartalsblick
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.StrukturAbruf
import app.tryfolio.market.StrukturNetz
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class Fassung083BefundeVerflechtungTest {

    // ------------------------------------------------------------ finding 9: 13G direction (issuerCik)

    @Test
    fun filing13ReadsIssuerCikAndChecksTarget() {
        val coreWeaveXml = """
            <edgarSubmission>
              <formData>
                <coverPageHeader>
                  <securitiesClassTitle>Class A Common Stock</securitiesClassTitle>
                  <issuerInfo>
                    <issuerCik>0001769628</issuerCik>
                    <issuerName>CoreWeave, Inc.</issuerName>
                  </issuerInfo>
                </coverPageHeader>
                <coverPageHeaderReportingPersonDetails>
                  <reportingPersonName>NVIDIA CORP</reportingPersonName>
                  <classPercent>11.5</classPercent>
                </coverPageHeaderReportingPersonDetails>
              </formData>
            </edgarSubmission>
        """.trimIndent()
        val mel = StrukturRegeln.parseSchedule13(coreWeaveXml)
        assertNotNull(mel)
        assertEquals("0001769628", mel!!.issuerCik)
        assertEquals("CoreWeave, Inc.", mel.issuerName)
        assertEquals("NVIDIA CORP", mel.name)
        assertEquals(11.5, mel.prozent, 1e-9)

        // a foreign issuer (CoreWeave) must not match for target Nvidia (1045810)
        assertFalse(StrukturRegeln.isSchedule13Match(mel, "0001045810"))
        assertFalse(StrukturRegeln.isSchedule13Match(mel, "1045810"))
        // for the real issuer CoreWeave it matches (with or without leading zeros)
        assertTrue(StrukturRegeln.isSchedule13Match(mel, "1769628"))
        assertTrue(StrukturRegeln.isSchedule13Match(mel, "0001769628"))
    }

    @Test
    fun structureFetchIgnoresOwn13GAboutOtherIssuers() = runBlocking {
        val nvdaCik = "0001045810"
        val coreWeaveAdsh = "0001045810-26-000010"
        val vanguardAdsh = "0000102909-26-000020"
        val efts13g = """
            {"hits":{"hits":[
              {"_source":{"ciks":["0001769628","0001045810"],"display_names":["CoreWeave, Inc. (CIK 0001769628)","NVIDIA CORP (CIK 0001045810)"],"adsh":"$coreWeaveAdsh","file_date":"2026-10-15"}},
              {"_source":{"ciks":["0001045810","0000102909"],"display_names":["NVIDIA CORP (CIK 0001045810)","VANGUARD GROUP INC (CIK 0000102909)"],"adsh":"$vanguardAdsh","file_date":"2026-09-30"}}
            ]}}
        """.trimIndent()
        val coreWeaveXml = "<x><issuerCik>0001769628</issuerCik><issuerName>CoreWeave, Inc.</issuerName><reportingPersonName>NVIDIA CORP</reportingPersonName><classPercent>11.5</classPercent></x>"
        val vanguardXml = "<x><issuerCik>0001045810</issuerCik><issuerName>NVIDIA CORP</issuerName><reportingPersonName>The Vanguard Group</reportingPersonName><classPercent>8.9</classPercent></x>"
        val submissions = """{"name":"NVIDIA CORP","filings":{"recent":{"form":[],"accessionNumber":[],"primaryDocument":[],"filingDate":[],"items":[]}}}"""
        val tickerList = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"}}"""

        val netz = object : StrukturNetz {
            override suspend fun sec(url: String): String? = when {
                "company_tickers.json" in url -> tickerList
                "submissions/CIK0001045810.json" in url -> submissions
                "SCHEDULE+13G" in url -> efts13g
                "SCHEDULE+13D" in url -> """{"hits":{"hits":[]}}"""
                coreWeaveAdsh.replace("-", "") in url -> coreWeaveXml
                vanguardAdsh.replace("-", "") in url -> vanguardXml
                else -> null
            }
            override suspend fun fetchSecUntil(url: String, max: Long, genug: (String) -> Boolean): String? = null
            override suspend fun fetchWikiPage(url: String): String? = null
        }
        val speicher = object : FirmenSpeicher {
            override fun readFrom(name: String): String? = null
            override fun writeOut(name: String, text: String) {}
        }
        val abruf = StrukturAbruf(netz, speicher, { 1_795_000_000_000L }, { })
        val erg = abruf.loadFrom("NVDA", "Nvidia", "US67066G1040", mitSec = true, sprache = "de")
        assertNotNull(erg)
        assertEquals(listOf("Vanguard Group Inc"), erg!!.halter.map { it.name })
        assertTrue(erg.halter.none { it.name.contains("CoreWeave", ignoreCase = true) })
        assertEquals(Struktur.Art.FONDS, erg.halter.first().art)
    }

    // ------------------------------------------------------------ finding 10: kanten.json customer name

    @Test
    fun nvidiaCustomerNodesInEdgesJsonWithoutCommaAfterNvidia() {
        val datei = listOf(
            File("src/main/assets/netz/kanten.json"),
            File("app/src/main/assets/netz/kanten.json"),
        ).firstOrNull { it.exists() } ?: return
        val inhalt = datei.readText()
        assertFalse(inhalt.contains("\"Nvidia, direkter Kunde A\""))
        assertFalse(inhalt.contains("\"Nvidia, direkter Kunde B\""))
        assertTrue(inhalt.contains("\"Direkter Kunde A (Nvidia)\""))
        assertTrue(inhalt.contains("\"Direkter Kunde B (Nvidia)\""))
        assertTrue(inhalt.contains("\"Direct customer A (Nvidia)\""))
        assertTrue(inhalt.contains("\"Direct customer B (Nvidia)\""))
    }

    // ------------------------------------------------------------ finding 11: Apple EPS & Nvidia quarter mix

    private fun yahooDataStub(
        quartalsende: String,
        terminMs: Long? = null,
        gewinnMittel: Double = 2.88,
        umsatzMittel: Double = 130_810_000_000.0,
        verlauf: List<Quartalsblick.Quartal> = listOf(
            Quartalsblick.Quartal("2025-12-31", 1.85, 1.80, 2.78),
            Quartalsblick.Quartal("2026-03-31", 1.95, 1.90, 2.63),
            Quartalsblick.Quartal("2026-06-30", 2.00, 1.94, 3.09),
            Quartalsblick.Quartal("2026-09-30", 2.10, 1.985, 5.79),
        ),
    ) = Quartalsblick.Daten(
        quartalsende = quartalsende,
        gewinn = Quartalsblick.Spanne(gewinnMittel, gewinnMittel - 0.1, gewinnMittel + 0.1, 35, 2.10, 37.1),
        umsatz = Quartalsblick.Spanne(umsatzMittel, umsatzMittel * 0.95, umsatzMittel * 1.05, 35, 90_000_000_000.0, 45.3),
        gewinnWaehrung = "USD",
        umsatzWaehrung = "USD",
        gewinnJetzt = gewinnMittel,
        gewinnVor7 = gewinnMittel,
        gewinnVor30 = gewinnMittel - 0.05,
        gewinnVor90 = gewinnMittel - 0.10,
        hoch30 = 10,
        runter30 = 1,
        verlauf = verlauf,
        termin = terminMs,
        terminBis = null,
        geschaetzt = null,
        konferenz = null,
        umsatzTief = null,
        umsatzHoch = null,
        umsatzMittel = null,
        gewinnTief = null,
        gewinnHoch = null,
        gewinnMittel = null,
    )

    @Test
    fun appleYahooHistoryNotOverwrittenByStaleCalendarEps() {
        val termin = Quartalszahlen.Termin(
            symbol = "AAPL",
            name = "Apple",
            tag = LocalDate.of(2026, 10, 29).toEpochDay(),
            zeit = Quartalszahlen.Zeit.NACH,
            epsErwartet = 1.98,
            eps = 2.05,
            abweichung = 3.54,
            quartal = "Sep/2026",
        )
        val ue = Quartalsueberblick.buildOverview(termin, yahooDataStub("2026-12-31"))
        // last Yahoo history entry stays 2.10 (+5.79 %), not overwritten with calendar EPS 2.05
        val letztes = ue.verlauf.last()
        assertEquals("2026-09-30", letztes.ende)
        assertEquals(2.10, letztes.ist!!, 1e-9)
        assertEquals(5.79, letztes.abweichung!!, 1e-9)
    }

    @Test
    fun nvidiaReportedQuarterMixesNoNextQuarterEstimate() {
        val tag = LocalDate.of(2026, 11, 17).toEpochDay()
        val terminNahe = ZonedDateTime.of(2026, 11, 19, 21, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val gemeldetTermin = Quartalszahlen.Termin(
            symbol = "NVDA",
            name = "Nvidia",
            tag = tag,
            zeit = Quartalszahlen.Zeit.NACH,
            epsErwartet = 2.55,
            eps = 2.68,
            quartal = "Oct/2026",
        )
        val folgeYahoo = yahooDataStub("2027-01-31", terminMs = terminNahe, gewinnMittel = 2.88, umsatzMittel = 130_810_000_000.0)

        // already reported (t.eps != null): Yahoo following quarter must not match
        assertFalse(Quartalsueberblick.fitsTo(gemeldetTermin, folgeYahoo))
        val ue = Quartalsueberblick.buildOverview(gemeldetTermin, folgeYahoo)
        assertTrue(ue.gewinn.none { it.quelle == Quartalsueberblick.Quelle.YAHOO })
        assertTrue(ue.umsatz.isEmpty())
        assertNull(ue.revision)

        // even without t.eps a different quarter end (Jan/2027 instead of Oct/2026) must not match
        val ungemeldet = gemeldetTermin.copy(eps = null)
        assertFalse(Quartalsueberblick.fitsTo(ungemeldet, folgeYahoo))
        // a fitting quarter end (Oct/2026), however, matches before the report
        assertTrue(Quartalsueberblick.fitsTo(ungemeldet, folgeYahoo.copy(quartalsende = "2026-10-31")))
    }

    // ------------------------------------------------------------ finding 13: holder classification

    @Test
    fun holderKindClassifiesPersonsAndPensionFundsCorrectly() {
        assertEquals(Struktur.Art.PERSON, StrukturRegeln.holderType("Dietmar Hopp", Runde9a.isCorporateEntity("Dietmar Hopp")))
        assertEquals(Struktur.Art.PERSON, StrukturRegeln.holderType("Hasso Plattner", Runde9a.isCorporateEntity("Hasso Plattner")))
        assertEquals(Struktur.Art.STAAT, StrukturRegeln.holderType("Staatlicher Pensionsfonds", Runde9a.isCorporateEntity("Staatlicher Pensionsfonds")))
        assertEquals(Struktur.Art.STAAT, StrukturRegeln.holderType("Norwegischer Staatsfonds", true))
        assertEquals(Struktur.Art.FONDS, StrukturRegeln.holderType("Pensionsfonds Nord", true))
        assertEquals(Struktur.Art.FONDS, StrukturRegeln.holderType("Northern Trust", true))
        assertEquals(Struktur.Art.STIFTUNG, StrukturRegeln.holderType("Hasso Plattner Stiftung", true))
        assertEquals(Struktur.Art.HOLDING, StrukturRegeln.holderType("Porsche SE", Runde9a.isCorporateEntity("Porsche SE")))
    }
}
