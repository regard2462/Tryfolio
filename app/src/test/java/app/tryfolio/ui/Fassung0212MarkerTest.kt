package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.InsiderAnzeige
import app.tryfolio.engine.Signale
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Marker0212Texte
import app.tryfolio.market.SecInsider
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: Marker der Wertpapierseite. Das Fenster der Insider-Zeile reicht immer bis heute, ein aelterer Stand der Daten wird
// genannt, Namen und Funktionen der SEC stehen einheitlich da.
class Fassung0212MarkerTest {

    @After fun zurueck() { I18n.lang = Lang.DE }

    private fun g(person: String, kauf: Boolean, tageHer: Long, wert: Double, titel: String = "Chief Executive Officer"): SecInsider.Geschaeft {
        val tag = Uhr.heute().minusDays(tageHer).toString()
        return SecInsider.Geschaeft(a = "0001-$person-$tag", k = "XYZ", e = "Xyz Corp", p = person, r = "S", t = titel, kauf = kauf, d = tag, f = tag, n = 100.0, preis = wert / 100, wert = wert)
    }

    // Erfundene Meldungen: eine Verkaufsmeldung 120 Tage alt, eine 30 Tage alt. Der gespeicherte Stand der Daten liegt zwei Monate zurueck.
    private val liste = listOf(g("Muster Erika", false, 120, 5_000_000.0), g("Beispiel Hans", false, 30, 1_000_000.0))
    private val altDatei = SecInsider.Datei(stand = Uhr.heute().minusDays(62).toString(), geschaefte = liste)

    @Test fun fensterEndetHeuteAuchBeiAltemStand() {
        val f = signalFenster()
        assertEquals(Uhr.heute().toString(), f.bis)
        assertEquals(Uhr.heute().minusDays(90).toString(), f.ab)
    }

    @Test fun insiderZaehltNurDieLetzten90Tage() {
        val e = signalInsider(altDatei, null, emptyMap(), emptyMap(), "XYZ", "")
        assertNotNull(e)
        assertEquals(1, e!!.verkaeufer)
        assertEquals(1_000_000.0, e.verkaufBetrag, 0.001)
        assertEquals(0.0, e.kaufBetrag, 0.001)
    }

    @Test fun nurAelterePassiertKeineZeileMitZahlAberVorhanden() {
        val nurAlt = SecInsider.Datei(stand = Uhr.heute().toString(), geschaefte = listOf(g("Muster Erika", false, 120, 5_000_000.0)))
        assertNull(signalInsider(nurAlt, null, emptyMap(), emptyMap(), "XYZ", ""))
        assertTrue(signalInsiderVorhanden(nurAlt, null, emptyMap(), emptyMap(), "XYZ", ""))
        assertFalse(signalInsiderVorhanden(nurAlt, null, emptyMap(), emptyMap(), "ABC", ""))
    }

    @Test fun staendeInDerZeile() {
        val heute = LocalDate.of(2026, 12, 2)
        assertNull(Signale.veralteterStand("2026-12-02", heute))
        assertNull(Signale.veralteterStand("2026-11-28", heute))
        assertEquals("2026-11-27", Signale.veralteterStand("2026-11-27", heute))
        assertEquals("2026-10-01", Signale.veralteterStand("2026-10-01", heute))
        assertNull(Signale.veralteterStand("", heute))
        assertNull(Signale.veralteterStand(null, heute))
        assertEquals(altDatei.stand, signalDatenBis(altDatei, null, emptyMap(), "XYZ", ""))
        assertNull(signalDatenBis(altDatei.copy(stand = Uhr.heute().toString()), null, emptyMap(), "XYZ", ""))
    }

    @Test fun nameStehtEinmalInAnzeigeform() {
        // Die Meldungen tragen den Namen nach dem Lesen schon als „Vorname Mitte Nachname“; die Anzeige dreht ihn nicht noch einmal
        assertEquals("Erika M. Muster", InsiderAnzeige.person("Erika M Muster"))
        assertEquals("Hans Beispiel", InsiderAnzeige.person("Hans Beispiel"))
        assertEquals("Erika M. Muster Jr", InsiderAnzeige.person("Erika M Muster Jr"))
        assertEquals("Muster Holding Inc", InsiderAnzeige.person("Muster Holding Inc"))
        assertEquals("Erika Muster", SecInsider.anzeigeName("MUSTER ERIKA"))
    }

    @Test fun funktionenVollstaendigUndUebersetzt() {
        // Das Feld der SEC fasst 30 Zeichen
        val abgeschnitten = "EVP, Chief Human Resources Off"
        assertEquals(30, abgeschnitten.length)
        assertEquals("EVP, Chief Human Resources Officer", InsiderAnzeige.vervollstaendigt(abgeschnitten))
        assertEquals("Chief Financial Officer", InsiderAnzeige.vervollstaendigt("Chief Financial Officer"))
        assertEquals("SVP, Marketing", InsiderAnzeige.vervollstaendigt("SVP,  Marketing"))
        // Mehrdeutiges Ende (Operating oder Operations) bleibt, wie es ist
        assertEquals("SVP, Chief Technology and Op", InsiderAnzeige.vervollstaendigt("SVP, Chief Technology and Op"))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", InsiderAnzeige.titel("SVP, GC and Government Affairs", false))
        assertEquals("Senior Vice President, Chefjurist und Regierungsbeziehungen", InsiderAnzeige.titel("SVP, GC and Government Affairs", true))
        assertEquals("Senior Vice President, Chief Financial Officer", InsiderAnzeige.titel("Senior Vice President,  CFO", false))
        assertEquals("Chief Operating Officer", InsiderAnzeige.titel("COO", false))
    }

    @Test fun deutscheTitelNachbesserung() {
        assertEquals("Mitglied des Verwaltungsrats", InsiderAnzeige.titel("Director", true))
        assertEquals("Mitglied des Verwaltungsrats, Großaktionär ab 10 %", InsiderAnzeige.titel("Director, 10% Owner", true))
        assertEquals("Senior Vice President, Chefjurist und Regierungsbeziehungen", InsiderAnzeige.titel("SVP, GC and Government Affairs", true))
        assertEquals("Mitglied des Verwaltungsrats", InsiderAnzeige.titelOderRolle("", "Director", true))
        assertEquals("Director", InsiderAnzeige.titelOderRolle("", "Director", false))
        assertEquals("Führungskraft", InsiderAnzeige.titelOderRolle("", "Führungskraft", true))
        // Englisch bleibt unveraendert
        assertEquals("Director", InsiderAnzeige.titel("Director", false))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", InsiderAnzeige.titel("SVP, GC and Government Affairs", false))
        I18n.lang = Lang.DE
        assertEquals("Plan nach 10b5-1", Marker0212Texte.t("insider.plan"))
        I18n.lang = Lang.EN
        assertEquals("10b5-1 plan", Marker0212Texte.t("insider.plan"))
    }

    @Test fun texteInBeidenSprachen() {
        assertEquals(Marker0212Texte.schluessel(true), Marker0212Texte.schluessel(false))
        I18n.lang = Lang.DE
        assertEquals("Keine Meldungen", Marker0212Texte.t("insider.keine"))
        assertEquals("Mehr: 2 neutral", Marker0212Texte.t("briefe.mehr", "2 neutral"))
        I18n.lang = Lang.EN
        assertEquals("No filings", Marker0212Texte.t("insider.keine"))
    }
}
