package app.tryfolio.engine

import app.tryfolio.data.Settings
import app.tryfolio.i18n.FehlerberichtTexte
import app.tryfolio.market.Quellen
import app.tryfolio.ui.EinstellungenSucheIndex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

// Fehlerbericht: Schwaerzung an erfundenen Beispieldaten, Ringpuffer, Dateiformat, Aufbau des Berichts und Vollstaendigkeit der
// geheimen Felder. Alle Werte sind erfunden.
class FehlerberichtTest {

    @Before @After
    fun leeren() = Fehlerprotokoll.zuruecksetzen()

    private fun nichtDrin(text: String, vararg verboten: String) {
        for (v in verboten) assertFalse("'$v' steht noch im Text: $text", text.contains(v, ignoreCase = true))
    }

    // ------------------------------------------------------------------ Schwaerzung

    @Test
    fun adresseMitSchluesselUndAbfrageverliertDieAbfrage() {
        val t = Schwaerzung.anwenden("GET https://api.example.com/v1/quote?symbol=ACME&apikey=abc123SECRET&token=zzz failed")
        nichtDrin(t, "abc123SECRET", "zzz", "ACME")
        assertTrue(t, t.contains("https://api.example.com/v1/quote?" + Schwaerzung.ENTFERNT))
    }

    @Test
    fun parameterOhneAdresseUndKopfzeilen() {
        val t = Schwaerzung.anwenden("retry with key=SuperGeheim99 and Authorization: Bearer abcdefgh12345678 plus x-api-key: k1k2k3k4")
        nichtDrin(t, "SuperGeheim99", "abcdefgh12345678", "k1k2k3k4")
    }

    @Test
    fun mailadresseUndZugangsdatenInDerAdresse() {
        val t = Schwaerzung.anwenden("contact max.mustermann@example.org via https://user:pw1234@host.example.net/path")
        nichtDrin(t, "max.mustermann", "example.org", "pw1234", "user:")
    }

    @Test
    fun pfadeMitBenutzernamen() {
        val t = Schwaerzung.anwenden(
            "open C:\\Users\\maxmuster\\AppData\\Roaming\\Tryfolio\\data.json and C:/Users/anna/Desktop/x.csv and /home/berta/.local/share/tryfolio " +
                "and /Users/carl/Library/Application Support/Tryfolio",
        )
        nichtDrin(t, "maxmuster", "anna", "berta", "carl")
        assertTrue(t, t.contains("C:\\Users\\" + "[user]\\AppData"))
        assertTrue(t, t.contains("/home/[user]/.local"))
    }

    @Test
    fun adressenVonRechnern() {
        val t = Schwaerzung.anwenden("connect 192.168.178.20 and 8.8.4.4 and 2001:0db8:85a3:0000:0000:8a2e:0370:7334 and ::1 and fe80::1ff:fe23:4567:890a")
        nichtDrin(t, "192.168.178.20", "8.8.4.4", "2001:0db8", "fe80", "4567:890a")
    }

    @Test
    fun langeTokenUndSchluessel() {
        val hex = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
        val b64 = "dGhpcyBpcyBhIHNlY3JldCB0b2tlbiB2YWx1ZTEyMw"
        val jwt = listOf("eyJhbGciOiJIUzI1NiJ9", "eyJzdWIiOiIxMjM0NTYifQ", "SflKxwRJSMeKKF2QT4fwpM").joinToString(".") // erfundenes Beispiel
        val t = Schwaerzung.anwenden("hash $hex token-ish $b64 jwt $jwt")
        nichtDrin(t, hex, b64, "eyJhbGci", "SflKxwRJ")
    }

    @Test
    fun betraegeFallenHeraus() {
        val t = Schwaerzung.anwenden("balance 12.345,67 EUR and \u20AC 1.234 and 99 USD")
        nichtDrin(t, "12.345", "1.234", "99 USD")
    }

    @Test
    fun gespeicherteZugaengeNamenUndEigeneRechnerFallenHeraus() {
        val s = Settings(keyFinnhub = "fh-key-0001", ownerName = "Max", polyAdresse = "https://poly.mein-server.example/api", secKontakt = "ich@example.org")
        val geheim = Schwaerzung.geheimnisse(FehlerberichtFassung.geheimeWerte(s) + listOf("Mein Depot 2", "Depot"))
        val t = Schwaerzung.anwenden("fh-key-0001 failed for Max at poly.mein-server.example in Mein Depot 2 maximal ok, Depot bleibt", geheim)
        nichtDrin(t, "fh-key-0001", "poly.mein-server.example", "Mein Depot 2")
        assertTrue("Max als Wort fehlt nicht, maximal bleibt: $t", t.contains("maximal"))
        assertFalse(t, Regex("\\bMax\\b").containsMatchIn(t))
        assertTrue("allgemeine Vorgabe Depot bleibt lesbar: $t", t.contains("Depot bleibt"))
    }

    @Test
    fun ausnahmeMeldungEntferntZitateUndKuerzt() {
        val t = Schwaerzung.ausnahmeMeldung("For input string: \"12345.67 ACME Holdings\" at user max@example.org " + "x".repeat(400))
        nichtDrin(t, "ACME", "12345", "max@")
        assertTrue(t.length <= 160)
    }

    @Test
    fun harmloserTextBleibtUnveraendert() {
        val frame = "ui.FehlerberichtScreenKt.FehlerberichtScreen(FehlerberichtScreen.kt:120)"
        val andere = listOf(
            frame, "market.Quellen\$abfang\$1.intercept(Quellen.kt:242)", "yahoo SERVER 503 SocketTimeoutException",
            "ComposableSingletons\$ProfileScreenKt\$lambda\$1234.invoke(ProfileScreen.kt:99)", "thread DefaultDispatcher-worker-3",
            "Index 5 out of bounds for length 3", "Created 2026-11-30 12:00:00", "backup NOT_READABLE", "rememberPortfolioImportLauncherInternalState",
        )
        for (a in andere) assertEquals(a, Schwaerzung.anwenden(a))
    }

    @Test
    fun versionMitVierTeilenStehtImKopfDesBerichts() {
        val b = Fehlerbericht.bauen(Fehlerbericht.Eingabe(0L, listOf("Java" to "17.0.8.1 Eclipse", "OS" to "Windows 11 10.0.26200 (amd64)"), emptyList(), emptyList()))
        assertTrue(b, b.contains("Java: 17.0.8.1 Eclipse"))
        assertTrue(b, b.contains("OS: Windows 11 10.0.26200 (amd64)"))
    }

    // ------------------------------------------------------------------ Ringpuffer und Datei

    @Test
    fun ringpufferBehaeltDieLetztenDreihundert() {
        for (i in 0 until 450) Fehlerprotokoll.melden("fetch", "src$i SERVER 503", jetzt = 1_000L + i)
        val l = Fehlerprotokoll.liste()
        assertEquals(Fehlerprotokoll.MAX_EINTRAEGE, l.size)
        assertEquals("src150 SERVER 503", l.first().meldung)
        assertEquals("src449 SERVER 503", l.last().meldung)
    }

    @Test
    fun wiederholungenWerdenZusammengefasst() {
        repeat(50) { Fehlerprotokoll.melden("fetch", "yahoo NETZ UnknownHostException", jetzt = 5_000L + it) }
        Fehlerprotokoll.melden("fetch", "fred SERVER 500", jetzt = 9_000L)
        val l = Fehlerprotokoll.liste()
        assertEquals(2, l.size)
        assertEquals(50, l[0].anzahl)
        assertEquals(5_000L, l[0].erst)
        assertEquals(5_049L, l[0].zeit)
    }

    @Test
    fun grosseEintraegeBegrenzenDieDateigroesse() {
        repeat(300) { Fehlerprotokoll.absturz("main", listOf(Fehlerprotokoll.Ursache("Boom", "m$it", (0 until 30).map { "a.b.C$it.m($it.kt:1)" }))) }
        val text = Fehlerprotokoll.text(Fehlerprotokoll.liste())
        assertTrue("Datei zu gross: ${text.length}", text.length < 260_000)
        assertTrue(Fehlerprotokoll.liste().size >= 20)
    }

    @Test
    fun protokollUeberlebtDenNeustart() {
        val ordner = Files.createTempDirectory("fehlerprotokoll-test").toFile()
        try {
            Fehlerprotokoll.starten(ordner)
            Fehlerprotokoll.melden("import", "backup NOT_READABLE", jetzt = 123_000L)
            Fehlerprotokoll.absturz("main", listOf(Fehlerprotokoll.Ursache("IllegalStateException", "kaputt", listOf("a.B.c(B.kt:1)", "a.B.d(B.kt:2)"))), jetzt = 124_000L)
            assertTrue(java.io.File(ordner, "fehlerprotokoll.txt").isFile)
            val vorher = Fehlerprotokoll.liste()
            Fehlerprotokoll.zuruecksetzen()
            assertTrue(Fehlerprotokoll.liste().isEmpty())
            Fehlerprotokoll.starten(ordner)
            assertEquals(vorher, Fehlerprotokoll.liste())
            assertTrue(Fehlerprotokoll.liste().last().meldung.contains("\n  a.B.c(B.kt:1)"))
            Fehlerprotokoll.leeren()
            assertFalse(java.io.File(ordner, "fehlerprotokoll.txt").exists())
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test
    fun absturzSchwaerztMeldungUndBehaeltStellen() {
        Fehlerprotokoll.absturz(
            "main",
            listOf(
                Fehlerprotokoll.Ursache("NumberFormatException", "For input string: \"1234.56\" for max@example.org", listOf("ui.Foo.bar(Foo.kt:7)")),
                Fehlerprotokoll.Ursache("IOException", "C:\\Users\\max\\x.json missing", listOf("data.Store.lesen(Store.kt:9)")),
            ),
            jetzt = 1L,
        )
        val m = Fehlerprotokoll.liste().single().meldung
        nichtDrin(m, "1234.56", "max@", "\\max\\")
        assertTrue(m, m.contains("NumberFormatException") && m.contains("ui.Foo.bar(Foo.kt:7)") && m.contains("caused by IOException"))
    }

    @Test
    fun meldungenSindVorDemSchreibenSchonGeschwaerzt() {
        Fehlerprotokoll.melden("fetch", "GET https://x.example.com/a?apikey=GEHEIM123 failed for ich@example.org", jetzt = 1L)
        val m = Fehlerprotokoll.liste().single().meldung
        nichtDrin(m, "GEHEIM123", "ich@")
    }

    // ------------------------------------------------------------------ Bericht

    @Test
    fun berichtEnthaeltKopfQuellenUndProtokollOhnePersoenliches() {
        val eintraege = listOf(
            Fehlerprotokoll.Eintrag(1_700_000_000_000L, 1_700_000_100_000L, "fetch", "yahoo SERVER 503", 4),
            Fehlerprotokoll.Eintrag(1_700_000_200_000L, 1_700_000_200_000L, "crash", "thread main\nIllegalStateException: boom\n  ui.Foo.bar(Foo.kt:7)", 1),
            Fehlerprotokoll.Eintrag(1_700_000_300_000L, 1_700_000_300_000L, "fetch", "x https://h.example.com/a?apikey=GEHEIM123 mein-server.example", 1),
        )
        val quellen = listOf(
            Fehlerbericht.Quellenzeile("Source A", "on", 1_700_000_050_000L, 0L, "", 0),
            Fehlerbericht.Quellenzeile("Source B", "off (no key)", 0L, 1_700_000_090_000L, "server", 503),
        )
        val b = Fehlerbericht.bauen(
            Fehlerbericht.Eingabe(1_700_000_400_000L, listOf("App" to "Tryfolio", "Version" to "0.85 (built 2026-11-24)"), quellen, eintraege, listOf("mein-server.example")),
        )
        assertTrue(b, b.startsWith("Tryfolio error report\nCreated: 2023-11-14 22:20:00 UTC\n"))
        assertTrue(b, b.contains("Source A: on, last reply 2023-11-14 22:14:10, last error none"))
        assertTrue(b, b.contains("Source B: off (no key), last reply none, last error 2023-11-14 22:14:50 server 503"))
        assertTrue(b, b.contains("Log (3 entries)"))
        assertTrue(b, b.contains("fetch  yahoo SERVER 503  (x4, first 2023-11-14 22:13:20)"))
        assertTrue(b, b.contains("\n    ui.Foo.bar(Foo.kt:7)\n"))
        nichtDrin(b, "GEHEIM123", "mein-server.example")
    }

    @Test
    fun fehlerartenSindEnglisch() {
        assertEquals(listOf("empty", "format", "blocked", "timeout", "network", "server", "off"), listOf("LEER", "FORM", "GESPERRT", "ZEIT", "NETZ", "SERVER", "AUS").map { Fehlerbericht.art(it) })
    }

    @Test
    fun leeresProtokollSagtEsKlar() {
        val b = Fehlerbericht.bauen(Fehlerbericht.Eingabe(0L, emptyList(), emptyList(), emptyList()))
        assertTrue(b, b.contains("Log (0 entries)\nNo errors logged."))
    }

    @Test
    fun zeitUndDateiname() {
        assertEquals("none", Fehlerbericht.zeit(0))
        assertEquals("2023-11-14 22:13:20", Fehlerbericht.zeit(1_700_000_000_000L))
        assertEquals("tryfolio-error-report-2023-11-14.txt", Fehlerbericht.dateiname(1_700_000_000_000L))
    }

    // ------------------------------------------------------------------ Felder der Einstellungen

    @Test
    fun jedesGeheimeFeldDerEinstellungenStehtInDerListe() {
        val felder = Settings::class.java.declaredFields.filter { it.type == String::class.java }.map { it.name }
        val geheim = Schwaerzung.geheimeFelder(felder)
        val fehlen = geheim.filter { it !in FehlerberichtFassung.FELDER }
        assertTrue("Felder der Einstellungen fehlen in FehlerberichtFassung: $fehlen", fehlen.isEmpty())
        val zuviel = FehlerberichtFassung.FELDER.filter { it !in felder }
        assertTrue("Unbekannte Felder in FehlerberichtFassung: $zuviel", zuviel.isEmpty())
    }

    @Test
    fun geheimeWerteDeckenAlleFelderAb() {
        val s = Settings(
            ownerName = "Anna Beispiel", taxId = "12345678901", keyGuardian = "g-0001", keyFinnhub = "f-0002", keyAlphaVantage = "a-0003", keyDeepl = "d-0004",
            keyFec = "e-0005", keyUspto = "u-0006", keyDol = "o-0007", keyAgsi = "s-0008", keyDart = "t-0009", keyEntsoe = "n-0010", keyMetaculus = "m-0011",
            polyAdresse = "https://p.example", secKontakt = "k@example.org", keyRedditId = "r-0012", keyRedditSecret = "r-0013", keyCourtListener = "c-0014",
            keyFinraId = "i-0015", keyFinraSecret = "i-0016", keyEodhd = "h-0017", keyFmp = "p-0018", keyMassive = "v-0019", keyTiingo = "w-0020",
            keyTwelveData = "x-0021", bskyHandle = "me.bsky.social", bskyAppPasswort = "b-0022", erklaererAdresse = "https://e.example", keyErklaerer = "y-0023",
            flexToken = "z-0024", flexAbfrage = "q-0025",
        )
        assertEquals(FehlerberichtFassung.FELDER.size, FehlerberichtFassung.geheimeWerte(s).size)
        assertTrue(FehlerberichtFassung.geheimeWerte(s).none { it.isBlank() })
    }

    // ------------------------------------------------------------------ Texte, Suche, Hilfen

    @Test
    fun texteHabenBeideSprachenMitGleichenSchluesseln() {
        assertEquals(FehlerberichtTexte.schluessel(true), FehlerberichtTexte.schluessel(false))
        for (k in FehlerberichtTexte.schluessel(true)) assertTrue(k, FehlerberichtTexte.text(true, k).isNotBlank() && FehlerberichtTexte.text(false, k).isNotBlank())
    }

    @Test
    fun einstellungssucheFindetDenFehlerbericht() {
        val liste = EinstellungenSucheIndex.eintraege(kursabruf = true, mitteilungen = true, bildschutz = true, widgets = true)
        for (eingabe in listOf("Fehlerbericht", "Fehler melden", "Protokoll", "Log", "Bug")) {
            assertTrue(eingabe, EinstellungenSucheIndex.treffer(eingabe, liste, true).any { it.id == "fehlerbericht" })
        }
        for (eingabe in listOf("error report", "bug", "log", "report")) {
            assertTrue(eingabe, EinstellungenSucheIndex.treffer(eingabe, liste, false).any { it.id == "fehlerbericht" })
        }
    }

    @Test
    fun hostImProtokollNurOeffentlich() {
        assertEquals("query1.finance.yahoo.com", Quellen.hostFuerProtokoll("query1.finance.yahoo.com"))
        assertEquals("[host]", Quellen.hostFuerProtokoll("192.168.1.5"))
        assertEquals("[host]", Quellen.hostFuerProtokoll("nas"))
        assertEquals("[host]", Quellen.hostFuerProtokoll("mein-pc.local"))
        assertEquals("[host]", Quellen.hostFuerProtokoll("[::1]"))
    }
}
