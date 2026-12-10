package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Takt aller SEC-Abrufe (SecTakt): hoechstens vier Starts je Sekunde, Pause nach Sperre, Reihe begrenzt. Ohne Netz, mit eigener Uhr.
class Fassung0812SecTaktTest {

    @Test fun zehnGleichzeitigeAbrufeStartenImAbstandVon250Ms() {
        val t = SecTakt.Takt()
        val waiten = (0 until 10).map { t.reservieren(1_000L) }
        assertEquals((0 until 10).map { it * 250L }, waiten)
    }

    @Test fun nieMehrAlsVierStartsJeSekunde() {
        val t = SecTakt.Takt()
        val starts = (0 until 40).map { 1_000L + t.reservieren(1_000L) }
        for (a in starts) assertTrue(starts.count { it >= a && it < a + 1_000L } <= 4)
    }

    @Test fun nachRuheDarfSofortGestartetWerden() {
        val t = SecTakt.Takt()
        assertEquals(0L, t.reservieren(0L))
        assertEquals(0L, t.reservieren(10_000L))
        assertEquals(250L, t.reservieren(10_000L))
    }

    @Test fun reiheIstBegrenzt() {
        val t = SecTakt.Takt(250L, 1_000L)
        val antworten = (0 until 8).map { t.reservieren(0L) }
        assertEquals(listOf(0L, 250L, 500L, 750L, 1_000L), antworten.take(5))
        assertEquals(SecTakt.VOLL, antworten[5])
        // Abgelehnte Plaetze verbrauchen nichts: spaeter geht es wieder
        assertEquals(0L, t.reservieren(5_000L))
    }

    @Test fun nachSperreRuhenAlleAbrufeZehnMinuten() {
        val t = SecTakt.Takt()
        t.reservieren(0L); t.reservieren(0L)
        t.ablehnung(1_000L)
        assertEquals(SecTakt.PAUSIERT, t.reservieren(1_001L))
        assertEquals(SecTakt.PAUSIERT, t.reservieren(1_000L + SecTakt.PAUSE_MS - 1))
        assertEquals(0L, t.reservieren(1_000L + SecTakt.PAUSE_MS))
    }

    @Test fun laengereSperreBleibtBestehen() {
        val t = SecTakt.Takt()
        t.ablehnung(0L, 30 * 60_000L)
        t.ablehnung(1_000L, 60_000L)
        assertEquals(30 * 60_000L, t.pauseBis())
    }

    @Test fun sperrseitenWerdenErkannt() {
        assertTrue(SecTakt.istSperre(429, null))
        assertTrue(SecTakt.istSperre(403, "<html>Request Rate Threshold Exceeded</html>"))
        assertTrue(SecTakt.istSperre(403, "Your Request Originates from an Undeclared Automated Tool"))
        assertTrue(SecTakt.istSperre(403, null))
        assertFalse(SecTakt.istSperre(403, "<Error><Code>AccessDenied</Code></Error>"))
        assertFalse(SecTakt.istSperre(404, "rate"))
    }

    // Eine Adresse ohne Datei antwortet mit 403 und der Fehlerseite des Dateispeichers (Tagesverzeichnis eines Tages ohne Veroeffentlichung):
    // keine Drosselung, die Quelle bleibt in Betrieb. Sperrseiten und 403 ohne Text pausieren die ganze Quelle weiter.
    @Test fun fehlendeDateiPausiertDieQuelleNicht() {
        val s3 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>AccessDenied</Code><Message>Access Denied</Message><RequestId>X1</RequestId></Error>"
        assertTrue(Quellen.fehlendeSecDatei(s3))
        assertFalse(Quellen.fehlendeSecDatei("<html>Request Rate Threshold Exceeded</html>"))
        assertFalse(Quellen.fehlendeSecDatei("Your Request Originates from an Undeclared Automated Tool"))
        assertFalse(Quellen.fehlendeSecDatei(""))
        assertFalse(Quellen.fehlendeSecDatei("<Error><Code>AccessDenied</Code><Message>Request Rate too high</Message></Error>"))
    }

    // Der Hinweis erscheint nur fuer Werte mit Berichten bei der SEC (US-Kuerzel ohne Boersenendung)
    @Test fun secHinweisNurFuerUsWerte() {
        assertTrue(SecHinweis.moeglich("AAPL"))
        assertTrue(SecHinweis.moeglich("BRK-B"))
        assertFalse(SecHinweis.moeglich("SAP.DE"))
        assertFalse(SecHinweis.moeglich("EURUSD=X"))
        assertFalse(SecHinweis.moeglich("^GSPC"))
        assertFalse(SecHinweis.moeglich("BOND:US:2:20261118:4875"))
        assertFalse(SecHinweis.moeglich(""))
    }

    @Test fun hostsDerSec() {
        for (h in listOf("www.sec.gov", "data.sec.gov", "efts.sec.gov", "sec.gov")) assertTrue(h, Browserkennung.istSec(h))
        assertFalse(Browserkennung.istSec("notsec.gov.example.com"))
    }
}
