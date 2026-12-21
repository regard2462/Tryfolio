package app.tryfolio.market

import app.tryfolio.engine.FinderTop20
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.DatenschutzTexte
import app.tryfolio.i18n.PrognoseQuellenTexte
import app.tryfolio.ui.euInsiderLink
import app.tryfolio.ui.sourceLogoUrls
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Offline check of the legal rework (0.85): related parties (NL + authority link),
// press/logos/isHeadlineOnly, GGL note, Kraken Futures consent, no 403 retry switching,
// privacy texts, documentation and FinderTop20 without index series qs/qm.
class Fassung085RechtNachbesserungTest {

    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }

    @Test
    fun nlNameInFieldTMaskedAndAuthorityLinkSuppressed() {
        val angehoerig = EuInsider.Geschaeft(
            e = "Euronext N.V.",
            isin = "NL0006294274",
            p = "Caron M.",
            fuer = "Caron M.",
            t = "Maëlys Caron",
            d = "2026-09-24",
            q = "https://www.afm.nl/en/sector/registers/details?id=123",
        )
        val umgestellt = Nahestehend.eu("NL", angehoerig)
        assertEquals(Nahestehend.PLATZHALTER, umgestellt.p)
        assertEquals("", umgestellt.t)
        assertEquals(32, umgestellt.pk.length)
        assertFalse(umgestellt.pk.contains("caron", ignoreCase = true))
        assertNull(euInsiderLink(umgestellt))

        // Own filings of an executive with a real function stay unchanged and clickable
        val eigen = EuInsider.Geschaeft(
            e = "Beispiel N.V.",
            isin = "NL0000000001",
            p = "Bomhard S.",
            fuer = "Bomhard S.",
            t = "Non-Executive Director",
            d = "2026-09-24",
            q = "https://www.afm.nl/en/sector/registers/details?id=456",
        )
        val unveraendert = Nahestehend.eu("NL", eigen)
        assertEquals("Bomhard S.", unveraendert.p)
        assertEquals("Non-Executive Director", unveraendert.t)
        assertEquals(eigen.q, euInsiderLink(unveraendert))
    }

    @Test
    fun headlineOnlyViewOnlyAndLogoBlockForPress() {
        val google = "https://news.google.com/rss/articles/CBMiTest"
        for (quelle in listOf(
            "FAZ - Frankfurter Allgemeine Zeitung",
            "FAZ - Frankfurter Allgemeine Zeitung  Google News",
            "F.A.Z.+",
            "FAZ+",
            "DER SPIEGEL",
            "SPIEGEL Wirtschaft",
            "SPIEGEL+",
            "manager magazin",
            "manager-magazin",
            "11FREUNDE",
            "11 Freunde",
        )) {
            assertTrue("isHeadlineOnly fuer $quelle", Rss.isHeadlineOnly(google, quelle))
            val e = Rss.Eintrag(
                titel = "Test",
                link = google,
                zeit = 1_000L,
                zusammenfassung = "Anriss",
                herausgeber = quelle.substringBefore("  "),
                quelle = "Google News",
            )
            assertTrue("isViewOnly fuer $quelle", Rss.isViewOnly(e))
            assertEquals("", Rss.stripTeaser(e).zusammenfassung)
            assertTrue("validCachedNews schliesst $quelle aus", Rss.validCachedNews(listOf(e), 2_000L).isEmpty())
        }
        for (ok in listOf("Tagesspiegel", "Der Tagesspiegel", "Fazit Verlag", "Fazer", "Handelsblatt")) {
            assertFalse("nicht fälschlich getroffen: $ok", Rss.isHeadlineOnly(google, ok))
        }

        // No logos/favicons for derStandard.at and isHeadlineOnly hosts
        for (domain in listOf(
            "derstandard.at", "www.derstandard.at", "derstandard.de",
            "spiegel.de", "www.spiegel.de", "faz.net", "www.faz.net",
            "manager-magazin.de", "11freunde.de",
        )) {
            assertTrue(domain, Rss.hasNoSourceLogo(domain))
            assertTrue(domain, sourceLogoUrls(domain).isEmpty())
        }
        assertFalse(Rss.hasNoSourceLogo("handelsblatt.com"))
        assertTrue(sourceLogoUrls("handelsblatt.com").isNotEmpty())
    }

    @Test
    fun gglNoteGermanEnglishAndInReadme() {
        val de = PrognoseQuellenTexte.text(true, "ggl.hinweis")
        val en = PrognoseQuellenTexte.text(false, "ggl.hinweis")
        assertTrue(de.contains("GGL") && de.contains("Polymarket") && de.contains("Kalshi"))
        assertTrue(en.contains("GGL") && en.contains("Polymarket") && en.contains("Kalshi"))
        assertFalse(de.contains('—') || de.contains(';'))
        assertFalse(en.contains('—') || en.contains(';'))

        val readme = fileOf("../README.md", "README.md").readText(Charsets.UTF_8)
        assertTrue(readme.contains("GGL"))
        assertTrue(readme.contains("JODI"))
        assertTrue(readme.contains("Art. 6(1)(f) GDPR") && readme.contains("sections 15 and 16"))
        assertFalse(File("../BERICHT.md").exists() || File("BERICHT.md").exists())

        val notice = fileOf("../NOTICE", "NOTICE").readText(Charsets.UTF_8)
        assertTrue(notice.contains("Joint Organisations Data Initiative"))
    }

    @Test
    fun krakenFuturesDependsOnKrakenConsent() {
        assertEquals(Quellenrang.Q.KRAKEN, Quellenwahl.sourceKeyForHost("futures.kraken.com"))
        assertEquals(Quellenrang.Q.KRAKEN, Quellenwahl.sourceKeyForHost("api.kraken.com"))
        val altZugestimmt = Quellenwahl.zugestimmtFlow.value
        try {
            Quellenwahl.setConsents(altZugestimmt - Quellenrang.Q.KRAKEN)
            assertFalse(Quellenwahl.allowed(Quellenrang.Q.KRAKEN))
            Quellenwahl.setConsents(altZugestimmt + Quellenrang.Q.KRAKEN)
            assertTrue(Quellenwahl.allowed(Quellenrang.Q.KRAKEN))
        } finally {
            Quellenwahl.setConsents(altZugestimmt)
        }
    }

    @Test
    fun http403NotRetriedWithOtherUserAgent() {
        var zaehler = 0
        val abfang = Interceptor { chain ->
            zaehler++
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden")
                .body("denied".toResponseBody("text/plain".toMediaType()))
                .build()
        }
        val api = MarketApi(pruefAbfang = abfang)
        val antwort = runBlocking { api.buildRequest("https://example.invalid/test-403") }
        assertEquals(403, antwort.code)
        assertEquals("Genau ein Versuch bei HTTP 403 (kein Retry-Header-Wechsel)", 1, zaehler)
    }

    @Test
    fun privacyTextsNameOpenFigiAndLogosConsistently() {
        val de = DatenschutzTexte.text(true, "abrufe.b")
        val en = DatenschutzTexte.text(false, "abrufe.b")
        assertTrue(de.contains("OpenFIGI") && de.contains("Broker-PDF-Import") && de.contains("Wikimedia Commons") && de.contains("derStandard.at"))
        assertTrue(en.contains("OpenFIGI") && en.contains("broker PDFs") && en.contains("Wikimedia Commons") && en.contains("derStandard.at"))
    }

    @Test
    fun finderTop20WithoutPricesAssetsContainNoQsOrQm() {
        val s = FinderTop20.Stichtag(
            t = "2025-01-31", kauf = "2025-02-03", ph = "C", soll = 500, gem = 450, bew = 440, ana = 95,
            dat = listOf(90, 80, 95, 100), k = listOf("AAA"), p = listOf(700), b = listOf(70, 80, 50, 65),
            ik = listOf(100.0), ks = 1000.0, km = 100.0, r = listOf(0.2, 0.1, 0.05, 0.12),
            qp = listOf(1100, 1250), qs = listOf(1050, 1200), qm = listOf(1040, 1180),
        )
        val kopf = FinderTop20.Kopf(
            stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18",
            gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
            vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"),
            kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85),
        )
        val bereinigt = FinderTop20.withoutPrices(FinderTop20.Datei(kopf, listOf(s)))
        assertTrue(bereinigt.stichtage.single().qs.isEmpty())
        assertTrue(bereinigt.stichtage.single().qm.isEmpty())
        assertEquals(listOf(1100, 1250), bereinigt.stichtage.single().qp)
        val geschrieben = FinderTop20.writeOut(bereinigt)
        assertFalse(geschrieben.contains("\"qs\""))
        assertFalse(geschrieben.contains("\"qm\""))
        assertEquals(bereinigt, FinderTop20.readFrom(geschrieben))

        val assetText = fileOf("src/main/assets/indikatoren/finder_top20.json", "../app/src/main/assets/indikatoren/finder_top20.json").readText(Charsets.UTF_8)
        assertFalse(assetText.contains("\"qs\""))
        assertFalse(assetText.contains("\"qm\""))
        val d = FinderTop20.readFrom(assetText)
        assertNotNull(d)
        assertTrue(d!!.stichtage.all { it.qs.isEmpty() && it.qm.isEmpty() && it.qp.isNotEmpty() })
    }
}
