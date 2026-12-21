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

// Error report: redaction on made-up sample data, ring buffer, file format, structure of the report and completeness of the
// secret fields. All values are made up.
class FehlerberichtTest {

    @Before @After
    fun clearAll() = Fehlerprotokoll.resetState()

    private fun assertAbsent(text: String, vararg verboten: String) {
        for (v in verboten) assertFalse("'$v' steht noch im Text: $text", text.contains(v, ignoreCase = true))
    }

    // ------------------------------------------------------------------ redaction

    @Test
    fun urlWithKeyAndQueryLosesQuery() {
        val t = Schwaerzung.applyTo("GET https://api.example.com/v1/quote?symbol=ACME&apikey=abc123SECRET&token=zzz failed")
        assertAbsent(t, "abc123SECRET", "zzz", "ACME")
        assertTrue(t, t.contains("https://api.example.com/v1/quote?" + Schwaerzung.ENTFERNT))
    }

    @Test
    fun parametersWithoutUrlAndHeaders() {
        val t = Schwaerzung.applyTo("retry with key=SuperGeheim99 and Authorization: Bearer abcdefgh12345678 plus x-api-key: k1k2k3k4")
        assertAbsent(t, "SuperGeheim99", "abcdefgh12345678", "k1k2k3k4")
    }

    @Test
    fun mailAddressAndCredentialsInUrl() {
        val t = Schwaerzung.applyTo("contact max.mustermann@example.org via https://user:pw1234@host.example.net/path")
        assertAbsent(t, "max.mustermann", "example.org", "pw1234", "user:")
    }

    @Test
    fun pathsWithUserNames() {
        val t = Schwaerzung.applyTo(
            "open C:\\Users\\maxmuster\\AppData\\Roaming\\Tryfolio\\data.json and C:/Users/anna/Desktop/x.csv and /home/berta/.local/share/tryfolio " +
                "and /Users/carl/Library/Application Support/Tryfolio",
        )
        assertAbsent(t, "maxmuster", "anna", "berta", "carl")
        assertTrue(t, t.contains("C:\\Users\\" + "[user]\\AppData"))
        assertTrue(t, t.contains("/home/[user]/.local"))
    }

    @Test
    fun hostAddresses() {
        val t = Schwaerzung.applyTo("connect 192.168.178.20 and 8.8.4.4 and 2001:0db8:85a3:0000:0000:8a2e:0370:7334 and ::1 and fe80::1ff:fe23:4567:890a")
        assertAbsent(t, "192.168.178.20", "8.8.4.4", "2001:0db8", "fe80", "4567:890a")
    }

    @Test
    fun longTokensAndKeys() {
        val hex = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
        val b64 = "dGhpcyBpcyBhIHNlY3JldCB0b2tlbiB2YWx1ZTEyMw"
        val jwt = listOf("eyJhbGciOiJIUzI1NiJ9", "eyJzdWIiOiIxMjM0NTYifQ", "SflKxwRJSMeKKF2QT4fwpM").joinToString(".") // made-up example
        val t = Schwaerzung.applyTo("hash $hex token-ish $b64 jwt $jwt")
        assertAbsent(t, hex, b64, "eyJhbGci", "SflKxwRJ")
    }

    @Test
    fun amountsAreStripped() {
        val t = Schwaerzung.applyTo("balance 12.345,67 EUR and \u20AC 1.234 and 99 USD")
        assertAbsent(t, "12.345", "1.234", "99 USD")
    }

    @Test
    fun storedCredentialsNamesAndOwnHostsAreStripped() {
        val s = Settings(keyFinnhub = "fh-key-0001", ownerName = "Max", polyAdresse = "https://poly.mein-server.example/api", secKontakt = "ich@example.org")
        val geheim = Schwaerzung.secretStrings(FehlerberichtFassung.secretValues(s) + listOf("Mein Depot 2", "Depot"))
        val t = Schwaerzung.applyTo("fh-key-0001 failed for Max at poly.mein-server.example in Mein Depot 2 maximal ok, Depot bleibt", geheim)
        assertAbsent(t, "fh-key-0001", "poly.mein-server.example", "Mein Depot 2")
        assertTrue("Max als Wort fehlt nicht, maximal bleibt: $t", t.contains("maximal"))
        assertFalse(t, Regex("\\bMax\\b").containsMatchIn(t))
        assertTrue("allgemeine Vorgabe Depot bleibt lesbar: $t", t.contains("Depot bleibt"))
    }

    @Test
    fun exceptionMessageRemovesQuotesAndTruncates() {
        val t = Schwaerzung.redactedExceptionMessage("For input string: \"12345.67 ACME Holdings\" at user max@example.org " + "x".repeat(400))
        assertAbsent(t, "ACME", "12345", "max@")
        assertTrue(t.length <= 160)
    }

    @Test
    fun harmlessTextUnchanged() {
        val frame = "ui.FehlerberichtScreenKt.ErrorReportScreen(FehlerberichtScreen.kt:120)"
        val andere = listOf(
            frame, "market.Quellen\$abfang\$1.intercept(Quellen.kt:242)", "yahoo SERVER 503 SocketTimeoutException",
            "ComposableSingletons\$ProfileScreenKt\$lambda\$1234.invoke(ProfileScreen.kt:99)", "thread DefaultDispatcher-worker-3",
            "Index 5 out of bounds for length 3", "Created 2026-11-30 12:00:00", "backup NOT_READABLE", "rememberPortfolioImportLauncherInternalState",
        )
        for (a in andere) assertEquals(a, Schwaerzung.applyTo(a))
    }

    @Test
    fun fourPartVersionIsInReportHeader() {
        val b = Fehlerbericht.buildFrom(Fehlerbericht.Eingabe(0L, listOf("Java" to "17.0.8.1 Eclipse", "OS" to "Windows 11 10.0.26200 (amd64)"), emptyList(), emptyList()))
        assertTrue(b, b.contains("Java: 17.0.8.1 Eclipse"))
        assertTrue(b, b.contains("OS: Windows 11 10.0.26200 (amd64)"))
    }

    // ------------------------------------------------------------------ ring buffer and file

    @Test
    fun ringBufferKeepsLastThreeHundred() {
        for (i in 0 until 450) Fehlerprotokoll.reportIt("fetch", "src$i SERVER 503", jetzt = 1_000L + i)
        val l = Fehlerprotokoll.listOfItems()
        assertEquals(Fehlerprotokoll.MAX_EINTRAEGE, l.size)
        assertEquals("src150 SERVER 503", l.first().meldung)
        assertEquals("src449 SERVER 503", l.last().meldung)
    }

    @Test
    fun repetitionsAreCombined() {
        repeat(50) { Fehlerprotokoll.reportIt("fetch", "yahoo NETZ UnknownHostException", jetzt = 5_000L + it) }
        Fehlerprotokoll.reportIt("fetch", "fred SERVER 500", jetzt = 9_000L)
        val l = Fehlerprotokoll.listOfItems()
        assertEquals(2, l.size)
        assertEquals(50, l[0].anzahl)
        assertEquals(5_000L, l[0].erst)
        assertEquals(5_049L, l[0].zeit)
    }

    @Test
    fun largeEntriesLimitFileSize() {
        repeat(300) { Fehlerprotokoll.logCrash("main", listOf(Fehlerprotokoll.Ursache("Boom", "m$it", (0 until 30).map { "a.b.C$it.m($it.kt:1)" }))) }
        val text = Fehlerprotokoll.text(Fehlerprotokoll.listOfItems())
        assertTrue("Datei zu gross: ${text.length}", text.length < 260_000)
        assertTrue(Fehlerprotokoll.listOfItems().size >= 20)
    }

    @Test
    fun logSurvivesRestart() {
        val ordner = Files.createTempDirectory("fehlerprotokoll-test").toFile()
        try {
            Fehlerprotokoll.startUp(ordner)
            Fehlerprotokoll.reportIt("import", "backup NOT_READABLE", jetzt = 123_000L)
            Fehlerprotokoll.logCrash("main", listOf(Fehlerprotokoll.Ursache("IllegalStateException", "kaputt", listOf("a.B.c(B.kt:1)", "a.B.d(B.kt:2)"))), jetzt = 124_000L)
            assertTrue(java.io.File(ordner, "fehlerprotokoll.txt").isFile)
            val vorher = Fehlerprotokoll.listOfItems()
            Fehlerprotokoll.resetState()
            assertTrue(Fehlerprotokoll.listOfItems().isEmpty())
            Fehlerprotokoll.startUp(ordner)
            assertEquals(vorher, Fehlerprotokoll.listOfItems())
            assertTrue(Fehlerprotokoll.listOfItems().last().meldung.contains("\n  a.B.c(B.kt:1)"))
            Fehlerprotokoll.clearAll()
            assertFalse(java.io.File(ordner, "fehlerprotokoll.txt").exists())
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test
    fun crashRedactsMessageAndKeepsLocations() {
        Fehlerprotokoll.logCrash(
            "main",
            listOf(
                Fehlerprotokoll.Ursache("NumberFormatException", "For input string: \"1234.56\" for max@example.org", listOf("ui.Foo.bar(Foo.kt:7)")),
                Fehlerprotokoll.Ursache("IOException", "C:\\Users\\max\\x.json missing", listOf("data.Store.readFrom(Store.kt:9)")),
            ),
            jetzt = 1L,
        )
        val m = Fehlerprotokoll.listOfItems().single().meldung
        assertAbsent(m, "1234.56", "max@", "\\max\\")
        assertTrue(m, m.contains("NumberFormatException") && m.contains("ui.Foo.bar(Foo.kt:7)") && m.contains("caused by IOException"))
    }

    @Test
    fun messagesAreRedactedBeforeWriting() {
        Fehlerprotokoll.reportIt("fetch", "GET https://x.example.com/a?apikey=GEHEIM123 failed for ich@example.org", jetzt = 1L)
        val m = Fehlerprotokoll.listOfItems().single().meldung
        assertAbsent(m, "GEHEIM123", "ich@")
    }

    // ------------------------------------------------------------------ report

    @Test
    fun reportContainsHeaderSourcesAndLogWithoutPersonalData() {
        val eintraege = listOf(
            Fehlerprotokoll.Eintrag(1_700_000_000_000L, 1_700_000_100_000L, "fetch", "yahoo SERVER 503", 4),
            Fehlerprotokoll.Eintrag(1_700_000_200_000L, 1_700_000_200_000L, "crash", "thread main\nIllegalStateException: boom\n  ui.Foo.bar(Foo.kt:7)", 1),
            Fehlerprotokoll.Eintrag(1_700_000_300_000L, 1_700_000_300_000L, "fetch", "x https://h.example.com/a?apikey=GEHEIM123 mein-server.example", 1),
        )
        val quellen = listOf(
            Fehlerbericht.Quellenzeile("Source A", "on", 1_700_000_050_000L, 0L, "", 0),
            Fehlerbericht.Quellenzeile("Source B", "off (no key)", 0L, 1_700_000_090_000L, "server", 503),
        )
        val b = Fehlerbericht.buildFrom(
            Fehlerbericht.Eingabe(1_700_000_400_000L, listOf("App" to "Tryfolio", "Version" to "0.85 (built 2026-11-24)"), quellen, eintraege, listOf("mein-server.example")),
        )
        assertTrue(b, b.startsWith("Tryfolio error report\nCreated: 2023-11-14 22:20:00 UTC\n"))
        assertTrue(b, b.contains("Source A: on, last reply 2023-11-14 22:14:10, last error none"))
        assertTrue(b, b.contains("Source B: off (no key), last reply none, last error 2023-11-14 22:14:50 server 503"))
        assertTrue(b, b.contains("Log (3 entries)"))
        assertTrue(b, b.contains("fetch  yahoo SERVER 503  (x4, first 2023-11-14 22:13:20)"))
        assertTrue(b, b.contains("\n    ui.Foo.bar(Foo.kt:7)\n"))
        assertAbsent(b, "GEHEIM123", "mein-server.example")
    }

    @Test
    fun errorKindsAreEnglish() {
        assertEquals(listOf("empty", "format", "blocked", "timeout", "network", "server", "off"), listOf("LEER", "FORM", "GESPERRT", "ZEIT", "NETZ", "SERVER", "AUS").map { Fehlerbericht.kindFor(it) })
    }

    @Test
    fun emptyLogSaysSo() {
        val b = Fehlerbericht.buildFrom(Fehlerbericht.Eingabe(0L, emptyList(), emptyList(), emptyList()))
        assertTrue(b, b.contains("Log (0 entries)\nNo errors logged."))
    }

    @Test
    fun timeAndFileName() {
        assertEquals("none", Fehlerbericht.timeOf(0))
        assertEquals("2023-11-14 22:13:20", Fehlerbericht.timeOf(1_700_000_000_000L))
        assertEquals("tryfolio-error-report-2023-11-14.txt", Fehlerbericht.fileNameFor(1_700_000_000_000L))
    }

    // ------------------------------------------------------------------ fields of the settings

    @Test
    fun everySecretSettingsFieldIsListed() {
        val felder = Settings::class.java.declaredFields.filter { it.type == String::class.java }.map { it.name }
        val geheim = Schwaerzung.secretFields(felder)
        val fehlen = geheim.filter { it !in FehlerberichtFassung.FELDER }
        assertTrue("Felder der Einstellungen fehlen in FehlerberichtFassung: $fehlen", fehlen.isEmpty())
        val zuviel = FehlerberichtFassung.FELDER.filter { it !in felder }
        assertTrue("Unbekannte Felder in FehlerberichtFassung: $zuviel", zuviel.isEmpty())
    }

    @Test
    fun secretValuesCoverAllFields() {
        val s = Settings(
            ownerName = "Anna Beispiel", taxId = "12345678901", keyGuardian = "g-0001", keyFinnhub = "f-0002", keyAlphaVantage = "a-0003", keyDeepl = "d-0004",
            keyFec = "e-0005", keyUspto = "u-0006", keyDol = "o-0007", keyAgsi = "s-0008", keyDart = "t-0009", keyEntsoe = "n-0010", keyMetaculus = "m-0011",
            polyAdresse = "https://p.example", secKontakt = "k@example.org", keyRedditId = "r-0012", keyRedditSecret = "r-0013", keyCourtListener = "c-0014",
            keyFinraId = "i-0015", keyFinraSecret = "i-0016", keyEodhd = "h-0017", keyFmp = "p-0018", keyMassive = "v-0019", keyTiingo = "w-0020",
            keyTwelveData = "x-0021", bskyHandle = "me.bsky.social", bskyAppPasswort = "b-0022", erklaererAdresse = "https://e.example", keyErklaerer = "y-0023",
            flexToken = "z-0024", flexAbfrage = "q-0025",
        )
        assertEquals(FehlerberichtFassung.FELDER.size, FehlerberichtFassung.secretValues(s).size)
        assertTrue(FehlerberichtFassung.secretValues(s).none { it.isBlank() })
    }

    // ------------------------------------------------------------------ texts, search, helpers

    @Test
    fun textsHaveBothLanguagesWithEqualKeys() {
        assertEquals(FehlerberichtTexte.keyOf(true), FehlerberichtTexte.keyOf(false))
        for (k in FehlerberichtTexte.keyOf(true)) assertTrue(k, FehlerberichtTexte.text(true, k).isNotBlank() && FehlerberichtTexte.text(false, k).isNotBlank())
    }

    @Test
    fun settingsSearchFindsErrorReport() {
        val liste = EinstellungenSucheIndex.listEntries(kursabruf = true, mitteilungen = true, bildschutz = true, widgets = true)
        for (eingabe in listOf("Fehlerbericht", "Fehler melden", "Protokoll", "Log", "Bug")) {
            assertTrue(eingabe, EinstellungenSucheIndex.matchFor(eingabe, liste, true).any { it.id == "fehlerbericht" })
        }
        for (eingabe in listOf("error report", "bug", "log", "report")) {
            assertTrue(eingabe, EinstellungenSucheIndex.matchFor(eingabe, liste, false).any { it.id == "fehlerbericht" })
        }
    }

    @Test
    fun onlyPublicHostsInLog() {
        assertEquals("query1.finance.yahoo.com", Quellen.hostForLog("query1.finance.yahoo.com"))
        assertEquals("[host]", Quellen.hostForLog("192.168.1.5"))
        assertEquals("[host]", Quellen.hostForLog("nas"))
        assertEquals("[host]", Quellen.hostForLog("mein-pc.local"))
        assertEquals("[host]", Quellen.hostForLog("[::1]"))
    }
}
