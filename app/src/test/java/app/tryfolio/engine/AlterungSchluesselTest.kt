package app.tryfolio.engine

import app.tryfolio.market.Browserkennung
import app.tryfolio.market.Quellen
import app.tryfolio.engine.Quellenbuendel.Ergebnis
import app.tryfolio.engine.Quellenbuendel.Grund
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.time.LocalDate

// Main and replacement key, minimum version, targeted notes, browser identifier that moves along.
class AlterungSchluesselTest {

    private val sha512: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-512").digest(it) }
    private fun dayOf(s: String): Long = LocalDate.parse(s).toEpochDay() * 86_400_000L + 3_600_000L

    @After fun navigateBack() { Quellen.resetForTest(null); Uhr.advanceDays(0) }

    // Signatures from tools/quellen/signieren.py over this text: once with the main key, once with the replacement
    private val text = """{"version":9,"notices":[{"id":"ersatz-test","title":"T"}]}"""
    private val sigHaupt = "4b7e27ab1ba8e5f2fe7d80697941c08fe87f4805be962bde3c4d8c7718c71d2e181c18ec0bad577bec6dc3ec0d64ae8686b888e94a39b7a20bacf8f254fb930d"
    private val sigErsatz = "d563c01f6b99df66ac0ce1e617b4d6d6a9f9ce186e69fd735283f2c0aa9a9092e60c059962aaa5e8e6ae918acf7eb17f84fd8f02215df73996e62b358948d309"

    @Test fun bundleIsValidWithMainOrBackupKey() {
        assertEquals(2, Quellen.schluessel.size)
        assertTrue(Quellenbuendel.verify(text.toByteArray(), sigHaupt, Quellen.schluessel, 1, sha512) is Ergebnis.Angenommen)
        assertTrue(Quellenbuendel.verify(text.toByteArray(), sigErsatz, Quellen.schluessel, 1, sha512) is Ergebnis.Angenommen)
        // With only the replacement key: the main key's signature is not valid and vice versa
        val nurErsatz = listOf(Quellen.schluessel[1])
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify(text.toByteArray(), sigHaupt, nurErsatz, 1, sha512))
        assertTrue(Quellenbuendel.verify(text.toByteArray(), sigErsatz, nurErsatz, 1, sha512) is Ergebnis.Angenommen)
        // Different text, same signature
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify((text + " ").toByteArray(), sigErsatz, Quellen.schluessel, 1, sha512))
        // Unknown key
        val fremd = Ed25519.publicKeyOf(ByteArray(32) { 7 }, sha512)
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify(text.toByteArray(), sigErsatz, listOf(fremd), 1, sha512))
    }

    @Test fun bothKeysDiffer() {
        assertFalse(Quellen.SCHLUESSEL == Quellen.ERSATZ_SCHLUESSEL)
        assertEquals(64, Quellen.ERSATZ_SCHLUESSEL.length)
    }

    @Test fun bundleMinimumVersion() {
        val b = Quellenbuendel.readFrom("""{"version":3,"minApp":"1.0"}""")!!
        assertEquals("1.0", b.minApp)
        // The signature is checked first; here a check without the signature part via lesen + comparison
        assertTrue(app.tryfolio.market.Aktualisierung.isNewerVersion(b.minApp, "0.73"))
        assertFalse(app.tryfolio.market.Aktualisierung.isNewerVersion("0.73", "0.73"))
        assertEquals("", Quellenbuendel.readFrom("""{"version":3}""")!!.minApp)
    }

    @Test fun notesTargetedByVersion() {
        val b = Quellenbuendel.readFrom(
            """{"version":2,"notices":[{"id":"alt","title":"A","maxApp":"0.72"},{"id":"neu","title":"N","minApp":"0.80"},""" +
                """{"id":"mitte","title":"M","minApp":"0.70","maxApp":"0.75"},{"id":"alle","title":"X"}]}""",
        )!!
        val ids = b.hinweise.filter { it.appliesTo("0.73") }.map { it.id }
        assertEquals(listOf("mitte", "alle"), ids)
        assertEquals(listOf("alt", "alle"), b.hinweise.filter { it.appliesTo("0.60") }.map { it.id })
    }

    @Test fun chromeUserAgentAdvances() {
        assertEquals(154, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2026-11-09")))
        assertEquals(154, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2026-12-06")))
        assertEquals(155, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2026-12-07")))
        // after one, three and five years
        assertEquals(154 + 13, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2027-11-09")))
        assertEquals(154 + 39, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2029-11-09")))
        assertEquals(154 + 65, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2031-11-09")))
        assertEquals(154 + 65, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2040-01-01")))
        // Clock before the starting point or broken date
        assertEquals(154, Browserkennung.majorVersionFrom(154, "2026-11-09", dayOf("2020-01-01")))
        assertEquals(0, Browserkennung.majorVersionFrom(154, "kaputt", dayOf("2027-01-01")))
        assertTrue(Browserkennung.windows(dayOf("2029-11-09")).contains("Chrome/193.0.0.0"))
        assertTrue(Browserkennung.android(dayOf("2029-11-09")).contains("Chrome/193.0.0.0 Mobile Safari"))
        assertTrue(Browserkennung.ios(dayOf("2025-10-01")).contains("Version/26.0 Mobile"))
        assertTrue(Browserkennung.ios(dayOf("2026-03-01")).contains("Version/26.0 Mobile"))
        assertTrue(Browserkennung.ios(dayOf("2026-10-01")).contains("Version/27.0 Mobile"))
        assertTrue(Browserkennung.ios(dayOf("2029-10-01")).contains("Version/30.0 Mobile"))
    }

    @Test fun chromeUserAgentFromBundle() {
        // A newer starting point from the bundle wins, an older one does not
        val neu = Quellenbuendel.readFrom("""{"version":2,"browser":{"chrome":200,"ab":"2028-01-01"}}""")!!
        assertEquals(200, neu.browserChrome)
        Quellen.resetForTest(neu)
        assertEquals(200, Browserkennung.chromeMajorVersion(dayOf("2028-01-01")))
        assertEquals(207, Browserkennung.chromeMajorVersion(dayOf("2028-08-01")))
        val alt = Quellenbuendel.readFrom("""{"version":3,"browser":{"chrome":120,"ab":"2024-12-01"}}""")!!
        Quellen.resetForTest(alt)
        assertEquals(154, Browserkennung.chromeMajorVersion(dayOf("2026-11-09")))
        // Nonsense in the bundle is ignored
        val kaputt = Quellenbuendel.readFrom("""{"version":4,"browser":{"chrome":5,"ab":"gestern"}}""")!!
        assertEquals(0, kaputt.browserChrome)
        Quellen.resetForTest(kaputt)
        assertEquals(154, Browserkennung.chromeMajorVersion(dayOf("2026-11-09")))
    }

    @Test fun appUserAgentFollowsClock() {
        val vorher = Browserkennung.chromeMajorVersion()
        Uhr.advanceDays(1095)
        assertTrue(Browserkennung.chromeMajorVersion() >= vorher + 38)
        assertTrue(app.tryfolio.market.Ersatzabrufe.KENNUNG.contains("Chrome/${Browserkennung.chromeMajorVersion()}.0.0.0"))
    }
}
