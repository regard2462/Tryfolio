package app.tryfolio.engine

import app.tryfolio.ui.LogoSuche
import app.tryfolio.ui.Logos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// free additional sources for logos (0.86 rework): symbols in the head of the company page, fund providers, remembered finds.
// The page heads are shortened copies of real home pages, the addresses invented.
class Fassung086LogoSeiteTest {
    // page with apple-touch-icon and several sizes (WordPress pattern)
    private val seiteMitIkone = """
        <head><link rel="stylesheet" href="https://www.beispiel-bergbau.test/css/style.css" />
        <link rel="icon" href="https://www.beispiel-bergbau.test/up/favicon-32x32.png" sizes="32x32" />
        <link rel="icon" href="https://www.beispiel-bergbau.test/up/favicon-192x192.png" sizes="192x192" />
        <link rel="apple-touch-icon" href="https://www.beispiel-bergbau.test/up/favicon-180x180.png" /></head>
    """.trimIndent()

    // only a small ICO file (Novo Nordisk pattern): no usable logo
    private val seiteNurIco = """<head><link rel="icon" type="image/x-icon" href="/etc.clientlibs/favicon-v2.ico"/></head>"""

    @Test fun iconsLargestFirstAndOnlyOwnDomain() {
        val l = LogoSeite.pageIcons(seiteMitIkone, "https://www.beispiel-bergbau.test/")
        assertEquals(listOf(192, 180), l.map { it.kante })
        assertTrue(l.first().url.endsWith("favicon-192x192.png"))
    }

    @Test fun smallOrForeignIconsDoNotCount() {
        assertTrue(LogoSeite.pageIcons(seiteNurIco, "https://www.novo.test/").isEmpty())
        val fremd = """<link rel="apple-touch-icon" href="https://tracker.example/x.png">"""
        assertTrue(LogoSeite.pageIcons(fremd, "https://www.firma.test/").isEmpty())
        val http = """<link rel="apple-touch-icon" href="http://www.firma.test/x.png">"""
        assertTrue(LogoSeite.pageIcons(http, "https://www.firma.test/").isEmpty())
        val svg = """<link rel="icon" type="image/svg+xml" sizes="any" href="/logo.svg">"""
        assertTrue(LogoSeite.pageIcons(svg, "https://www.firma.test/").isEmpty())
    }

    @Test fun relativeUrlsAreResolved() {
        val l = LogoSeite.pageIcons("""<link rel='apple-touch-icon' href='/img/touch.png'>""", "https://www.firma.test/de/start")
        assertEquals("https://www.firma.test/img/touch.png", l.single().url)
        val q4 = LogoSeite.pageIcons("""<link rel="apple-touch-icon" href="//www.firma.test/t.png">""", "https://www.firma.test/")
        assertEquals("https://www.firma.test/t.png", q4.single().url)
    }

    @Test fun providerFromCatalogOrName() {
        // "Gold Miners USD (Acc)" does not name the provider, the catalog does
        assertNull(LogoSeite.fundProvider("Gold Miners USD (Acc)"))
        assertEquals("VanEck", LogoSeite.fundProvider("Gold Miners USD (Acc)", "VanEck")?.name)
        assertEquals("Vanguard", LogoSeite.fundProvider("Vanguard FTSE All-World UCITS ETF")?.name)
        assertEquals("Sprott", LogoSeite.fundProvider("Sprott Junior Copper Miners")?.name)
        assertEquals("SPDR", LogoSeite.fundProvider("State Street SPDR S&P 500")?.name)
        assertEquals("Amundi", LogoSeite.fundProvider("Lyxor Core MSCI World")?.name)
        assertNull(LogoSeite.fundProvider("Novo Nordisk A/S"))
        assertTrue(LogoSeite.fundProvider("Vanguard")!!.seite.startsWith("https://"))
    }

    @Test fun rootDomain() {
        assertEquals("novonordisk.com", LogoSeite.rootDomain("www.novonordisk.com"))
        assertEquals("firma.co.uk", LogoSeite.rootDomain("cdn.firma.co.uk"))
        assertEquals("abc.xyz", LogoSeite.rootDomain("abc.xyz"))
    }

    @Test fun cachedSearchStaysFresh() {
        val jetzt = 20_000L
        assertTrue(LogoSuche.freshOne("19990 https://a.test/i.png", jetzt))
        assertFalse(LogoSuche.freshOne("19000 https://a.test/i.png", jetzt))
        // without a find, one week applies
        assertTrue(LogoSuche.freshOne("19995", jetzt))
        assertFalse(LogoSuche.freshOne("19990", jetzt))
        assertFalse(LogoSuche.freshOne(null, jetzt))
    }

    // without consent to FMP a fund with a found provider source still gets a logo
    @Test fun foundSourcesGoIntoTheList() {
        val vorher = Logos.urlsFor("ZZZ1.DE", null, emptySet())
        assertTrue(vorher.none { it.contains("anbieter-test") })
        Logos.supplement("ZZZ1.DE", listOf("https://www.anbieter-test.example/apple-touch-icon.png"))
        val nachher = Logos.urlsFor("ZZZ1.DE", null, emptySet())
        assertNotNull(nachher.firstOrNull { it.contains("anbieter-test") })
    }

    // FMP logos remain a source with consent (nothing granted in advance); the question has two buttons in both languages
    @Test fun logoQuestionWithoutPreselection() {
        // [0.90] the state of the consents belongs to the process: other classes (Fassung081QuellenrangTest) leave all consents granted, and the test
        // failed depending on the order of the classes. Here the initial state without consent applies, afterwards the state the other classes expect.
        Quellenwahl.setConsents(emptySet())
        try {
            assertTrue(Quellenwahl.needsConsent(Quellenrang.Q.FMPLOGOS))
            assertTrue(Quellenwahl.lacksConsent(Quellenrang.Q.FMPLOGOS))
            for (k in listOf("logos.titel", "logos.text", "logos.hinweis", "logos.laden", "logos.nicht"))
                assertTrue(k, app.tryfolio.i18n.QuellenZustimmungTexte.t(k).isNotBlank() && app.tryfolio.i18n.QuellenZustimmungTexte.t(k) != k)
        } finally {
            Quellenwahl.setConsents(Quellenwahl.consentSources().map { it.schluessel }.toSet())
        }
    }

    // page with only a small ICO but a logo image in the header (Sprott pattern): the image of the own domain is taken
    @Test fun headerLogoInsteadOfSmallIco() {
        val html = """<link rel="shortcut icon" href="/Themes/Main/Assets/favicon.ico">
            <img src="/Themes/Main/Assets/images/icons/search-icon.svg" alt="Search">
            <img src="/Themes/Main/Assets/images/logo.svg" alt="Beispiel Logo">
            <img src="/Themes/Main/Assets/images/logo-white.svg" alt="">"""
        val seite = "https://beispiel-fonds.test/"
        assertTrue(LogoSeite.pageIcons(html, seite).isEmpty())
        assertEquals("https://beispiel-fonds.test/Themes/Main/Assets/images/logo.svg", LogoSeite.headerLogo(html, seite, listOf("beispiel"))?.url)
        // image of a partner or a foreign domain does not count
        assertNull(LogoSeite.headerLogo("""<img src="https://cdn.fremd.test/logo.png" alt="logo">""", seite))
        assertNull(LogoSeite.headerLogo("""<img src="/img/partner-logo.png" alt="logo">""", seite))
        assertNull(LogoSeite.headerLogo("""<img src="/img/logo.png" alt="Anderer Name">""", seite, listOf("beispiel")))
    }

    @Test fun importantProvidersAreCovered() {
        for (n in listOf("Global X Copper Miners", "WisdomTree Physical Gold", "Invesco QQQ", "Amundi MSCI World", "Xtrackers MSCI World",
            "HANetf Sprott Uranium", "L&G Cyber Security", "Franklin FTSE India", "First Trust Cloud", "ARK Innovation", "Sprott Junior Copper Miners"))
            assertNotNull(n, LogoSeite.fundProvider(n))
    }

    // search hits are not looked up (a refusal does not count as asked); after opening the page the stock is looked up
    @Test fun openedPageIsSearched() {
        val gesucht = mutableListOf<String>()
        Logos.sucher = { s, _ -> val ok = Logos.wasLogoOpened(s); if (ok) gesucht += s; ok }
        kotlinx.coroutines.runBlocking {
            Logos.searchLogoPages("ZZETF1.DE", "Beispiel ETF")
            assertTrue(gesucht.isEmpty())
            Logos.markLogoOpened("ZZETF1.DE")
            Logos.searchLogoPages("ZZETF1.DE", "Beispiel ETF")
            assertEquals(listOf("ZZETF1.DE"), gesucht)
            // once per session
            Logos.searchLogoPages("ZZETF1.DE", "Beispiel ETF")
            assertEquals(1, gesucht.size)
        }
        Logos.sucher = null
    }
}
