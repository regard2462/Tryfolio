package app.tryfolio.engine

import app.tryfolio.ui.LogoSuche
import app.tryfolio.ui.Logos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Freie Zusatzquellen fuer Logos (0.86 Nachbesserung): Symbole im Kopf der Firmenseite, Fondsanbieter, gemerkte Funde.
// Die Seitenkoepfe sind gekuerzte Abbilder echter Startseiten, die Adressen erfunden.
class Fassung086LogoSeiteTest {
    // Seite mit apple-touch-icon und mehreren Groessen (WordPress-Muster)
    private val seiteMitIkone = """
        <head><link rel="stylesheet" href="https://www.beispiel-bergbau.test/css/style.css" />
        <link rel="icon" href="https://www.beispiel-bergbau.test/up/favicon-32x32.png" sizes="32x32" />
        <link rel="icon" href="https://www.beispiel-bergbau.test/up/favicon-192x192.png" sizes="192x192" />
        <link rel="apple-touch-icon" href="https://www.beispiel-bergbau.test/up/favicon-180x180.png" /></head>
    """.trimIndent()

    // Nur eine kleine ICO-Datei (Novo-Nordisk-Muster): kein brauchbares Logo
    private val seiteNurIco = """<head><link rel="icon" type="image/x-icon" href="/etc.clientlibs/favicon-v2.ico"/></head>"""

    @Test fun ikonenGroessteZuerstUndNurDieEigeneDomain() {
        val l = LogoSeite.ikonen(seiteMitIkone, "https://www.beispiel-bergbau.test/")
        assertEquals(listOf(192, 180), l.map { it.kante })
        assertTrue(l.first().url.endsWith("favicon-192x192.png"))
    }

    @Test fun kleineOderFremdeSymboleZaehlenNicht() {
        assertTrue(LogoSeite.ikonen(seiteNurIco, "https://www.novo.test/").isEmpty())
        val fremd = """<link rel="apple-touch-icon" href="https://tracker.example/x.png">"""
        assertTrue(LogoSeite.ikonen(fremd, "https://www.firma.test/").isEmpty())
        val http = """<link rel="apple-touch-icon" href="http://www.firma.test/x.png">"""
        assertTrue(LogoSeite.ikonen(http, "https://www.firma.test/").isEmpty())
        val svg = """<link rel="icon" type="image/svg+xml" sizes="any" href="/logo.svg">"""
        assertTrue(LogoSeite.ikonen(svg, "https://www.firma.test/").isEmpty())
    }

    @Test fun relativeAdressenWerdenAufgeloest() {
        val l = LogoSeite.ikonen("""<link rel='apple-touch-icon' href='/img/touch.png'>""", "https://www.firma.test/de/start")
        assertEquals("https://www.firma.test/img/touch.png", l.single().url)
        val q4 = LogoSeite.ikonen("""<link rel="apple-touch-icon" href="//www.firma.test/t.png">""", "https://www.firma.test/")
        assertEquals("https://www.firma.test/t.png", q4.single().url)
    }

    @Test fun anbieterAusKatalogOderNamen() {
        // "Gold Miners USD (Acc)" nennt den Anbieter nicht, der Katalog schon
        assertNull(LogoSeite.anbieter("Gold Miners USD (Acc)"))
        assertEquals("VanEck", LogoSeite.anbieter("Gold Miners USD (Acc)", "VanEck")?.name)
        assertEquals("Vanguard", LogoSeite.anbieter("Vanguard FTSE All-World UCITS ETF")?.name)
        assertEquals("Sprott", LogoSeite.anbieter("Sprott Junior Copper Miners")?.name)
        assertEquals("SPDR", LogoSeite.anbieter("State Street SPDR S&P 500")?.name)
        assertEquals("Amundi", LogoSeite.anbieter("Lyxor Core MSCI World")?.name)
        assertNull(LogoSeite.anbieter("Novo Nordisk A/S"))
        assertTrue(LogoSeite.anbieter("Vanguard")!!.seite.startsWith("https://"))
    }

    @Test fun stammDomain() {
        assertEquals("novonordisk.com", LogoSeite.stammDomain("www.novonordisk.com"))
        assertEquals("firma.co.uk", LogoSeite.stammDomain("cdn.firma.co.uk"))
        assertEquals("abc.xyz", LogoSeite.stammDomain("abc.xyz"))
    }

    @Test fun gemerkteSucheBleibtFrisch() {
        val jetzt = 20_000L
        assertTrue(LogoSuche.frisch("19990 https://a.test/i.png", jetzt))
        assertFalse(LogoSuche.frisch("19000 https://a.test/i.png", jetzt))
        // Ohne Fund gilt eine Woche
        assertTrue(LogoSuche.frisch("19995", jetzt))
        assertFalse(LogoSuche.frisch("19990", jetzt))
        assertFalse(LogoSuche.frisch(null, jetzt))
    }

    // Ohne Zustimmung zu FMP kommt ein Fonds mit gefundener Anbieterquelle trotzdem zu einem Logo
    @Test fun gefundeneQuellenGehenInDieListe() {
        val vorher = Logos.urlsFor("ZZZ1.DE", null, emptySet())
        assertTrue(vorher.none { it.contains("anbieter-test") })
        Logos.ergaenzen("ZZZ1.DE", listOf("https://www.anbieter-test.example/apple-touch-icon.png"))
        val nachher = Logos.urlsFor("ZZZ1.DE", null, emptySet())
        assertNotNull(nachher.firstOrNull { it.contains("anbieter-test") })
    }

    // FMP-Logos bleiben eine Quelle mit Zustimmung (nichts vorab erteilt); die Frage hat zwei Knoepfe in beiden Sprachen
    @Test fun logoFrageOhneVorauswahl() {
        // [0.90] Der Zustand der Zustimmungen gehoert dem Prozess: andere Klassen (Fassung081QuellenrangTest) lassen alle Zustimmungen erteilt zurueck, und der Test
        // scheiterte je nach Reihenfolge der Klassen. Hier gilt der Ausgangszustand ohne Zustimmung, danach der Zustand, den die anderen Klassen erwarten.
        Quellenwahl.zustimmungSetzen(emptySet())
        try {
            assertTrue(Quellenwahl.zustimmungNoetig(Quellenrang.Q.FMPLOGOS))
            assertTrue(Quellenwahl.ohneZustimmung(Quellenrang.Q.FMPLOGOS))
            for (k in listOf("logos.titel", "logos.text", "logos.hinweis", "logos.laden", "logos.nicht"))
                assertTrue(k, app.tryfolio.i18n.QuellenZustimmungTexte.t(k).isNotBlank() && app.tryfolio.i18n.QuellenZustimmungTexte.t(k) != k)
        } finally {
            Quellenwahl.zustimmungSetzen(Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet())
        }
    }

    // Seite nur mit kleiner ICO, aber einem Logo-Bild im Kopf (Sprott-Muster): das Bild der eigenen Domain wird genommen
    @Test fun kopfLogoStattKleinerIco() {
        val html = """<link rel="shortcut icon" href="/Themes/Main/Assets/favicon.ico">
            <img src="/Themes/Main/Assets/images/icons/search-icon.svg" alt="Search">
            <img src="/Themes/Main/Assets/images/logo.svg" alt="Beispiel Logo">
            <img src="/Themes/Main/Assets/images/logo-white.svg" alt="">"""
        val seite = "https://beispiel-fonds.test/"
        assertTrue(LogoSeite.ikonen(html, seite).isEmpty())
        assertEquals("https://beispiel-fonds.test/Themes/Main/Assets/images/logo.svg", LogoSeite.kopfLogo(html, seite, listOf("beispiel"))?.url)
        // Bild eines Partners oder einer fremden Domain zaehlt nicht
        assertNull(LogoSeite.kopfLogo("""<img src="https://cdn.fremd.test/logo.png" alt="logo">""", seite))
        assertNull(LogoSeite.kopfLogo("""<img src="/img/partner-logo.png" alt="logo">""", seite))
        assertNull(LogoSeite.kopfLogo("""<img src="/img/logo.png" alt="Anderer Name">""", seite, listOf("beispiel")))
    }

    @Test fun wichtigeAnbieterSindErfasst() {
        for (n in listOf("Global X Copper Miners", "WisdomTree Physical Gold", "Invesco QQQ", "Amundi MSCI World", "Xtrackers MSCI World",
            "HANetf Sprott Uranium", "L&G Cyber Security", "Franklin FTSE India", "First Trust Cloud", "ARK Innovation", "Sprott Junior Copper Miners"))
            assertNotNull(n, LogoSeite.anbieter(n))
    }

    // Suchtreffer werden nicht gesucht (Ablehnung zaehlt nicht als gefragt); nach dem Oeffnen der Seite wird der Wert gesucht
    @Test fun geoeffneteSeiteWirdGesucht() {
        val gesucht = mutableListOf<String>()
        Logos.sucher = { s, _ -> val ok = Logos.istGeoeffnet(s); if (ok) gesucht += s; ok }
        kotlinx.coroutines.runBlocking {
            Logos.seitenSuchen("ZZETF1.DE", "Beispiel ETF")
            assertTrue(gesucht.isEmpty())
            Logos.geoeffnet("ZZETF1.DE")
            Logos.seitenSuchen("ZZETF1.DE", "Beispiel ETF")
            assertEquals(listOf("ZZETF1.DE"), gesucht)
            // einmal je Sitzung
            Logos.seitenSuchen("ZZETF1.DE", "Beispiel ETF")
            assertEquals(1, gesucht.size)
        }
        Logos.sucher = null
    }
}
