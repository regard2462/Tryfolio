package app.tryfolio.market

import app.tryfolio.market.SecBericht.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Fetch, storage and renewal of the company details (SEC annual report, GLEIF group parent) without network and without waiting.
class Fassung074FirmenberichteTest {
    private fun resource(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("sec/$name.xml")!!.readBytes()

    private class Netz : FirmenAbruf {
        val texte = HashMap<String, String>()
        var instanz: ByteArray = ByteArray(0)
        val abrufe = ArrayList<String>()
        var ausfall = false

        override suspend fun sec(url: String): String? { abrufe += url; return if (ausfall) null else texte[url] }

        override suspend fun secStream(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? {
            abrufe += url
            return if (ausfall) null else lesen(instanz.inputStream())
        }

        override suspend fun fetchGleif(url: String): String? { abrufe += url; return if (ausfall) null else texte[url] }
    }

    private class Platte : FirmenSpeicher {
        val dateien = HashMap<String, String>()
        override fun readFrom(name: String): String? = dateien[name]
        override fun writeOut(name: String, text: String) { dateien[name] = text }
    }

    private val tag = 86_400_000L
    private var uhr = 1_000_000_000_000L
    private var pausen = 0

    private fun filingService(netz: Netz, platte: Platte = Platte()) = Firmenberichte(netz, platte, { uhr }, { pausen++ })

    private val kuerzel = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"}}"""
    private fun filingsOf(acc: String) = """{"filings":{"recent":{"form":["10-K"],"accessionNumber":["$acc"],"filingDate":["2026-02-25"],"reportDate":["2026-01-25"],"isXBRL":[1]}}}"""
    private fun investorDirectory(groesse: Long = 1_685_733L) = """{"directory":{"item":[{"name":"FilingSummary.xml","size":"52270"},{"name":"nvda-20260125_htm.xml","size":"$groesse"}]}}"""

    private fun nvidiaCase(netz: Netz, acc: String = "0001045810-26-000021", groesse: Long = 1_685_733L) {
        netz.texte[SecFormen.KUERZEL] = kuerzel
        netz.texte[SecBericht.submissionsUrl("1045810")] = filingsOf(acc)
        netz.texte[SecBericht.filingDirectoryUrl("1045810", acc)] = investorDirectory(groesse)
        netz.instanz = resource("nvidia")
    }

    @Test(timeout = 20_000)
    fun firstFetchReadsAndSavesReport() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val platte = Platte()
        val e = filingService(netz, platte).loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.OK, e.status)
        assertEquals(listOf("Compute And Networking", "Graphics"), e.bericht!!.segmente.map { it.n })
        // Ticker list, submissions, index, instance; there is a pause between the fetches
        assertEquals(4, netz.abrufe.size)
        assertEquals(3, pausen)
        assertTrue(platte.dateien.containsKey(Firmenberichte.SEC_DATEI))
        // A new service reads the state from the device
        val spaeter = filingService(netz, platte).loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.OK, spaeter.status)
        assertEquals(4, netz.abrufe.size)
    }

    @Test(timeout = 20_000)
    fun noFetchWithinAWeek() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val d = filingService(netz)
        d.loadFrom("NVDA", "NVIDIA", true)
        val n = netz.abrufe.size
        uhr += 6 * tag
        d.loadFrom("NVDA", "NVIDIA", true)
        assertEquals(n, netz.abrufe.size)
        assertEquals(Status.OK, d.storedValue("NVDA")!!.status)
        assertNull(d.storedValue("AAPL"))
    }

    @Test(timeout = 20_000)
    fun onlyListingAfterAWeekWithoutNewReport() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val d = filingService(netz)
        d.loadFrom("NVDA", "NVIDIA", true)
        netz.abrufe.clear()
        uhr += 8 * tag
        val e = d.loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.OK, e.status)
        assertEquals(listOf(SecBericht.submissionsUrl("1045810")), netz.abrufe)
        // The query is noted: one week of rest
        netz.abrufe.clear()
        uhr += 3 * tag
        d.loadFrom("NVDA", "NVIDIA", true)
        assertTrue(netz.abrufe.isEmpty())
    }

    @Test(timeout = 20_000)
    fun newReportIsRead() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val d = filingService(netz)
        d.loadFrom("NVDA", "NVIDIA", true)
        netz.abrufe.clear()
        uhr += 8 * tag
        nvidiaCase(netz, acc = "0001045810-27-000009")
        val e = d.loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.OK, e.status)
        assertEquals(3, netz.abrufe.size)
        assertTrue(netz.abrufe.last().contains("000104581027000009"))
    }

    @Test(timeout = 20_000)
    fun oversizedReportIsNotLoaded() = runBlocking {
        val netz = Netz(); nvidiaCase(netz, groesse = SecBericht.MAX_BYTES + 1)
        val e = filingService(netz).loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.ZU_GROSS, e.status)
        assertNull(e.bericht)
        assertTrue(netz.abrufe.none { it.endsWith("_htm.xml") })
    }

    @Test(timeout = 20_000)
    fun overrunWhileReadingCountsAsTooLarge() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        // Index states a small file, but the stream is larger than the limit
        netz.instanz = ByteArray((SecBericht.MAX_BYTES + 10).toInt()) { 'a'.code.toByte() }
        val e = filingService(netz).loadFrom("NVDA", "NVIDIA", true)
        assertEquals(Status.ZU_GROSS, e.status)
    }

    @Test(timeout = 20_000)
    fun companyWithoutSecReportStaysForAWeek() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val d = filingService(netz)
        val e = d.loadFrom("SIE.DE", "Siemens", true)
        assertEquals(Status.KEIN_SEC, e.status)
        val n = netz.abrufe.size
        d.loadFrom("SIE.DE", "Siemens", true)
        assertEquals(n, netz.abrufe.size)
        // The ticker list is not fetched again for further securities
        d.loadFrom("BMW.DE", "BMW", true)
        assertEquals(1, netz.abrufe.count { it == SecFormen.KUERZEL })
    }

    @Test(timeout = 20_000)
    fun networkErrorSavesNothing() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val platte = Platte()
        val d = filingService(netz, platte)
        netz.ausfall = true
        assertEquals(Status.FEHLER, d.loadFrom("NVDA", "NVIDIA", true).status)
        assertTrue(platte.dateien.isEmpty())
        netz.ausfall = false
        assertEquals(Status.OK, d.loadFrom("NVDA", "NVIDIA", true).status)
    }

    @Test(timeout = 20_000)
    fun onlyStoredStateWithoutContact() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        val d = filingService(netz)
        assertEquals(Status.OHNE_KONTAKT, d.loadFrom("NVDA", "NVIDIA", false).status)
        assertTrue(netz.abrufe.isEmpty())
        d.loadFrom("NVDA", "NVIDIA", true)
        uhr += 30 * tag
        netz.abrufe.clear()
        assertEquals(Status.OK, d.loadFrom("NVDA", "NVIDIA", false).status)
        assertTrue(netz.abrufe.isEmpty())
    }

    @Test(timeout = 20_000)
    fun withoutAnnualReportWithXbrl() = runBlocking {
        val netz = Netz(); nvidiaCase(netz)
        netz.texte[SecBericht.submissionsUrl("1045810")] = """{"filings":{"recent":{"form":["8-K"],"accessionNumber":["x"],"filingDate":["2026-01-01"]}}}"""
        assertEquals(Status.KEIN_BERICHT, filingService(netz).loadFrom("NVDA", "NVIDIA", true).status)
    }

    // ------------------------------------------------------------ Group parent

    private val eigen = """{"data":[{"type":"lei-records","id":"529900QBVWXMWANH7H45","attributes":{"lei":"529900QBVWXMWANH7H45","entity":{"legalName":{"name":"Siemens Healthineers AG","language":"de"},"legalAddress":{"country":"DE"}}},
        "relationships":{"direct-parent":{"links":{"lei-record":"https://api.gleif.org/api/v1/lei-records/529900QBVWXMWANH7H45/direct-parent"}},
        "ultimate-parent":{"links":{"lei-record":"https://api.gleif.org/api/v1/lei-records/529900QBVWXMWANH7H45/ultimate-parent"}}}}]}"""
    private val mutter = """{"data":{"type":"lei-records","id":"W38RGI023J3WT1HWRP32","attributes":{"lei":"W38RGI023J3WT1HWRP32","entity":{"legalName":{"name":"Siemens Aktiengesellschaft","language":"de"},"legalAddress":{"country":"DE"}}}}}"""
    private val ohneMutter = """{"data":[{"type":"lei-records","id":"549300S4KLFTLO7GSQ80","attributes":{"lei":"549300S4KLFTLO7GSQ80","entity":{"legalName":{"name":"NVIDIA CORPORATION","language":"en"},"legalAddress":{"country":"US"}}},
        "relationships":{"direct-parent":{"links":{"reporting-exception":"https://api.gleif.org/api/v1/lei-records/549300S4KLFTLO7GSQ80/direct-parent-reporting-exception"}},
        "ultimate-parent":{"links":{"reporting-exception":"https://api.gleif.org/api/v1/lei-records/549300S4KLFTLO7GSQ80/ultimate-parent-reporting-exception"}}}}]}"""
    private val up = "https://api.gleif.org/api/v1/lei-records/529900QBVWXMWANH7H45/ultimate-parent"

    @Test(timeout = 20_000)
    fun groupParentViaUltimateParent() = runBlocking {
        val netz = Netz()
        netz.texte[Gleif.leiSearchUrl("DE000SHL1006")] = eigen
        netz.texte[up] = mutter
        val platte = Platte()
        val m = filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1006")!!
        assertEquals("Siemens Aktiengesellschaft", m.name)
        assertEquals("DE", m.land)
        assertEquals(listOf(Gleif.leiSearchUrl("DE000SHL1006"), up), netz.abrufe)
        // From storage for one month, then anew
        netz.abrufe.clear()
        uhr += 29 * tag
        assertNotNull(filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1006"))
        assertTrue(netz.abrufe.isEmpty())
        uhr += 2 * tag
        filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1006")
        assertEquals(2, netz.abrufe.size)
    }

    @Test(timeout = 20_000)
    fun showNothingWithoutReportedParent() = runBlocking {
        val netz = Netz()
        netz.texte[Gleif.leiSearchUrl("US67066G1040")] = ohneMutter
        val d = filingService(netz)
        assertNull(d.parentOf("NVDA", "US67066G1040"))
        assertEquals(1, netz.abrufe.size)
        assertNull(d.parentOf("NVDA", "US67066G1040"))
        assertEquals(1, netz.abrufe.size)
        // Without ISIN there is no fetch
        assertNull(d.parentOf("XYZ", ""))
        assertEquals(1, netz.abrufe.size)
    }

    @Test(timeout = 20_000)
    fun sameNamedParentIsNotShown() {
        val a = Gleif.parseLeiRecord(eigen)!!
        assertNull(Gleif.parentCompanyFor(a, a))
        val gleichName = Gleif.parseLeiRecord(mutter.replace("Siemens Aktiengesellschaft", "SIEMENS HEALTHINEERS AG"))!!
        assertNull(Gleif.parentCompanyFor(a, gleichName))
        assertNull(Gleif.parentCompanyFor(a, null))
        assertNull(Gleif.parseLeiRecord("kein json"))
        assertNull(Gleif.parseLeiRecord("""{"data":[]}"""))
    }

    @Test(timeout = 20_000)
    fun gleifErrorKeepsState() = runBlocking {
        val netz = Netz()
        netz.texte[Gleif.leiSearchUrl("DE000SHL1006")] = eigen
        netz.texte[up] = mutter
        val platte = Platte()
        filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1006")
        uhr += 40 * tag
        netz.ausfall = true
        val m = filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1006")
        assertEquals("Siemens Aktiengesellschaft", m!!.name)
        // The state only applies to the same ISIN
        assertNull(filingService(netz, platte).parentOf("SHL.DE", "DE000SHL1007"))
    }
}
