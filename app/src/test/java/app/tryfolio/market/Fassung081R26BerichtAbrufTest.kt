package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Round 26: fetch of the texts from the 10-K (only public SEC pages, cache per week, errors are not remembered), without network.
class Fassung081R26BerichtAbrufTest {
    private class Netz : FirmenAbruf {
        val texte = HashMap<String, String>()
        var instanz: ByteArray = ByteArray(0)
        val abrufe = ArrayList<String>()

        override suspend fun sec(url: String): String? { abrufe += url; return texte[url] }
        override suspend fun secStream(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe += url; return lesen(instanz.inputStream()) }
        override suspend fun fetchGleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        val dateien = HashMap<String, String>()
        override fun readFrom(name: String): String? = dateien[name]
        override fun writeOut(name: String, text: String) { dateien[name] = text }
    }

    private val tag = 86_400_000L
    private var uhr = 1_000_000_000_000L
    private fun filingService(netz: Netz) = Firmenberichte(netz, Platte(), { uhr }, { })

    private val acc = "0001045810-26-000021"
    private val dokument = SecBericht.filingArchiveUrl("1045810", acc, "nvda-20260125.htm")

    private fun filingsOf(form: String) =
        """{"filings":{"recent":{"form":["$form"],"accessionNumber":["$acc"],"filingDate":["2026-02-25"],"reportDate":["2026-01-25"],"isXBRL":[1],"primaryDocument":["nvda-20260125.htm"],"size":[3000]}}}"""

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(20)
    private val html = "<html><body><div><b>Item 1. Business</b></div><div>NVIDIA designs and sells chips for data centers worldwide. Revenue comes from products and services and from software subscriptions sold to large enterprise customers.</div><div>$fuell</div>" +
        "<div><b>Item 1A. Risk Factors</b></div>" +
        "<div><b>Export controls could limit our sales to China and other markets.</b> $fuell</div>" +
        "<div><b>Our results depend on a small number of customers for most of our revenue.</b> $fuell</div>" +
        "<div><b>Item 1B. Unresolved Staff Comments</b></div><div>None.</div></body></html>"

    private fun prepareFor(netz: Netz, form: String = "10-K") {
        netz.texte[SecFormen.KUERZEL] = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"}}"""
        netz.texte[SecBericht.submissionsUrl("1045810")] = filingsOf(form)
        netz.texte[SecBericht.filingDirectoryUrl("1045810", acc)] = """{"directory":{"item":[{"name":"nvda-20260125_htm.xml","size":"1685733"}]}}"""
        netz.instanz = javaClass.classLoader!!.getResourceAsStream("sec/nvidia.xml")!!.readBytes()
    }

    @Test(timeout = 20_000)
    fun readsFromLatestTenKAndCachesResult() = runBlocking {
        val netz = Netz(); prepareFor(netz); netz.texte[dokument] = html
        val d = filingService(netz)
        // Without stored state of the company (CIK) and without contact no fetch
        assertNull(d.companyText("NVDA", true))
        assertNull(d.companyText("NVDA", false))
        assertTrue(netz.abrufe.isEmpty())
        d.loadFrom("NVDA", "NVIDIA", true)
        val vorher = netz.abrufe.size
        val f = d.companyText("NVDA", true)
        assertNotNull(f)
        assertEquals("10-K", f!!.form)
        assertEquals("2026-02-25", f.eingang)
        assertTrue(f.geschaeft[0].startsWith("NVIDIA designs and sells chips"))
        assertEquals(2, f.risiken.size)
        // List of submissions and document, only public archive addresses of the SEC
        assertEquals(vorher + 2, netz.abrufe.size)
        assertTrue(netz.abrufe.drop(vorher).all { it.startsWith("https://data.sec.gov/") || it.startsWith("https://www.sec.gov/Archives/") })
        assertEquals(dokument, netz.abrufe.last())
        // Within a week no further fetch, afterwards again
        d.companyText("NVDA", true)
        assertEquals(vorher + 2, netz.abrufe.size)
        uhr += 8 * tag
        d.companyText("NVDA", true)
        assertEquals(vorher + 4, netz.abrufe.size)
    }

    @Test(timeout = 20_000)
    fun fetchErrorIsNotCached() = runBlocking {
        val netz = Netz(); prepareFor(netz)
        val d = filingService(netz)
        d.loadFrom("NVDA", "NVIDIA", true)
        // The document is missing (403, 429 or network error): no result, not remembered
        assertNull(d.companyText("NVDA", true))
        netz.texte[dokument] = html
        assertNotNull(d.companyText("NVDA", true))
    }

    @Test(timeout = 20_000)
    fun formsOtherThanTenKYieldNothing() = runBlocking {
        val netz = Netz(); prepareFor(netz, form = "20-F"); netz.texte[dokument] = html
        val d = filingService(netz)
        d.loadFrom("NVDA", "NVIDIA", true)
        val davor = netz.abrufe.count { it == dokument }
        assertNull(d.companyText("NVDA", true))
        // The document is not read again for other forms
        assertEquals(davor, netz.abrufe.count { it == dokument })
    }
}
