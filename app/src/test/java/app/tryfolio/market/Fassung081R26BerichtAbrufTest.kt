package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Runde 26: Abruf der Texte aus dem 10-K (nur oeffentliche SEC-Seiten, Zwischenspeicher je Woche, Fehler werden nicht gemerkt), ohne Netz.
class Fassung081R26BerichtAbrufTest {
    private class Netz : FirmenAbruf {
        val texte = HashMap<String, String>()
        var instanz: ByteArray = ByteArray(0)
        val abrufe = ArrayList<String>()

        override suspend fun sec(url: String): String? { abrufe += url; return texte[url] }
        override suspend fun secStrom(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe += url; return lesen(instanz.inputStream()) }
        override suspend fun gleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        val dateien = HashMap<String, String>()
        override fun lesen(name: String): String? = dateien[name]
        override fun schreiben(name: String, text: String) { dateien[name] = text }
    }

    private val tag = 86_400_000L
    private var uhr = 1_000_000_000_000L
    private fun dienst(netz: Netz) = Firmenberichte(netz, Platte(), { uhr }, { })

    private val acc = "0001045810-26-000021"
    private val dokument = SecBericht.archivAdresse("1045810", acc, "nvda-20260125.htm")

    private fun einreichungen(form: String) =
        """{"filings":{"recent":{"form":["$form"],"accessionNumber":["$acc"],"filingDate":["2026-02-25"],"reportDate":["2026-01-25"],"isXBRL":[1],"primaryDocument":["nvda-20260125.htm"],"size":[3000]}}}"""

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(20)
    private val html = "<html><body><div><b>Item 1. Business</b></div><div>NVIDIA designs and sells chips for data centers worldwide. Revenue comes from products and services and from software subscriptions sold to large enterprise customers.</div><div>$fuell</div>" +
        "<div><b>Item 1A. Risk Factors</b></div>" +
        "<div><b>Export controls could limit our sales to China and other markets.</b> $fuell</div>" +
        "<div><b>Our results depend on a small number of customers for most of our revenue.</b> $fuell</div>" +
        "<div><b>Item 1B. Unresolved Staff Comments</b></div><div>None.</div></body></html>"

    private fun vorbereiten(netz: Netz, form: String = "10-K") {
        netz.texte[SecFormen.KUERZEL] = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"}}"""
        netz.texte[SecBericht.submissionsAdresse("1045810")] = einreichungen(form)
        netz.texte[SecBericht.verzeichnisAdresse("1045810", acc)] = """{"directory":{"item":[{"name":"nvda-20260125_htm.xml","size":"1685733"}]}}"""
        netz.instanz = javaClass.classLoader!!.getResourceAsStream("sec/nvidia.xml")!!.readBytes()
    }

    @Test(timeout = 20_000)
    fun lestAusDemJuengstenZehnKUndMerktDasErgebnis() = runBlocking {
        val netz = Netz(); vorbereiten(netz); netz.texte[dokument] = html
        val d = dienst(netz)
        // Ohne gespeicherten Stand der Firma (CIK) und ohne Kontakt kein Abruf
        assertNull(d.firmentext("NVDA", true))
        assertNull(d.firmentext("NVDA", false))
        assertTrue(netz.abrufe.isEmpty())
        d.laden("NVDA", "NVIDIA", true)
        val vorher = netz.abrufe.size
        val f = d.firmentext("NVDA", true)
        assertNotNull(f)
        assertEquals("10-K", f!!.form)
        assertEquals("2026-02-25", f.eingang)
        assertTrue(f.geschaeft[0].startsWith("NVIDIA designs and sells chips"))
        assertEquals(2, f.risiken.size)
        // Einreichungsliste und Dokument, nur oeffentliche Archivadressen der SEC
        assertEquals(vorher + 2, netz.abrufe.size)
        assertTrue(netz.abrufe.drop(vorher).all { it.startsWith("https://data.sec.gov/") || it.startsWith("https://www.sec.gov/Archives/") })
        assertEquals(dokument, netz.abrufe.last())
        // Innerhalb einer Woche kein weiterer Abruf, danach wieder
        d.firmentext("NVDA", true)
        assertEquals(vorher + 2, netz.abrufe.size)
        uhr += 8 * tag
        d.firmentext("NVDA", true)
        assertEquals(vorher + 4, netz.abrufe.size)
    }

    @Test(timeout = 20_000)
    fun einFehlerBeimAbrufWirdNichtGemerkt() = runBlocking {
        val netz = Netz(); vorbereiten(netz)
        val d = dienst(netz)
        d.laden("NVDA", "NVIDIA", true)
        // Das Dokument fehlt (403, 429 oder Netzfehler): kein Ergebnis, nicht gemerkt
        assertNull(d.firmentext("NVDA", true))
        netz.texte[dokument] = html
        assertNotNull(d.firmentext("NVDA", true))
    }

    @Test(timeout = 20_000)
    fun andereFormenAlsZehnKLiefernNichts() = runBlocking {
        val netz = Netz(); vorbereiten(netz, form = "20-F"); netz.texte[dokument] = html
        val d = dienst(netz)
        d.laden("NVDA", "NVIDIA", true)
        val davor = netz.abrufe.count { it == dokument }
        assertNull(d.firmentext("NVDA", true))
        // Das Dokument wird fuer andere Formen nicht noch einmal gelesen
        assertEquals(davor, netz.abrufe.count { it == dokument })
    }
}
