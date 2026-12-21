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

// 0.86: markers of the security page. The window of the insider row always extends to today, an older state of the data is
// named, names and functions from the SEC are shown uniformly.
class Fassung0212MarkerTest {

    @After fun navigateBack() { I18n.lang = Lang.DE }

    private fun g(person: String, kauf: Boolean, tageHer: Long, wert: Double, titel: String = "Chief Executive Officer"): SecInsider.Geschaeft {
        val tag = Uhr.heute().minusDays(tageHer).toString()
        return SecInsider.Geschaeft(a = "0001-$person-$tag", k = "XYZ", e = "Xyz Corp", p = person, r = "S", t = titel, kauf = kauf, d = tag, f = tag, n = 100.0, preis = wert / 100, wert = wert)
    }

    // Invented filings: one sale filing 120 days old, one 30 days old. The stored state of the data is two months old.
    private val liste = listOf(g("Muster Erika", false, 120, 5_000_000.0), g("Beispiel Hans", false, 30, 1_000_000.0))
    private val altDatei = SecInsider.Datei(stand = Uhr.heute().minusDays(62).toString(), geschaefte = liste)

    @Test fun windowEndsTodayEvenWithOldState() {
        val f = currentSignalWindow()
        assertEquals(Uhr.heute().toString(), f.bis)
        assertEquals(Uhr.heute().minusDays(90).toString(), f.ab)
    }

    @Test fun insiderCountsOnlyLast90Days() {
        val e = insiderSignal(altDatei, null, emptyMap(), emptyMap(), "XYZ", "")
        assertNotNull(e)
        assertEquals(1, e!!.verkaeufer)
        assertEquals(1_000_000.0, e.verkaufBetrag, 0.001)
        assertEquals(0.0, e.kaufBetrag, 0.001)
    }

    @Test fun onlyOlderGivesNoCountLineButPresent() {
        val nurAlt = SecInsider.Datei(stand = Uhr.heute().toString(), geschaefte = listOf(g("Muster Erika", false, 120, 5_000_000.0)))
        assertNull(insiderSignal(nurAlt, null, emptyMap(), emptyMap(), "XYZ", ""))
        assertTrue(hasInsiderSignalData(nurAlt, null, emptyMap(), emptyMap(), "XYZ", ""))
        assertFalse(hasInsiderSignalData(nurAlt, null, emptyMap(), emptyMap(), "ABC", ""))
    }

    @Test fun datesInTheLine() {
        val heute = LocalDate.of(2026, 12, 2)
        assertNull(Signale.outdatedAsOf("2026-12-02", heute))
        assertNull(Signale.outdatedAsOf("2026-11-28", heute))
        assertEquals("2026-11-27", Signale.outdatedAsOf("2026-11-27", heute))
        assertEquals("2026-10-01", Signale.outdatedAsOf("2026-10-01", heute))
        assertNull(Signale.outdatedAsOf("", heute))
        assertNull(Signale.outdatedAsOf(null, heute))
        assertEquals(altDatei.stand, signalDataUntil(altDatei, null, emptyMap(), "XYZ", ""))
        assertNull(signalDataUntil(altDatei.copy(stand = Uhr.heute().toString()), null, emptyMap(), "XYZ", ""))
    }

    @Test fun nameAppearsOnceInDisplayForm() {
        // The filings already carry the name after reading as „Vorname Mitte Nachname“ (first middle last); the display does not turn it around again
        assertEquals("Erika M. Muster", InsiderAnzeige.personOf("Erika M Muster"))
        assertEquals("Hans Beispiel", InsiderAnzeige.personOf("Hans Beispiel"))
        assertEquals("Erika M. Muster Jr", InsiderAnzeige.personOf("Erika M Muster Jr"))
        assertEquals("Muster Holding Inc", InsiderAnzeige.personOf("Muster Holding Inc"))
        assertEquals("Erika Muster", SecInsider.displayNameOf("MUSTER ERIKA"))
    }

    @Test fun rolesCompleteAndTranslated() {
        // The SEC's field holds 30 characters
        val abgeschnitten = "EVP, Chief Human Resources Off"
        assertEquals(30, abgeschnitten.length)
        assertEquals("EVP, Chief Human Resources Officer", InsiderAnzeige.completedTitle(abgeschnitten))
        assertEquals("Chief Financial Officer", InsiderAnzeige.completedTitle("Chief Financial Officer"))
        assertEquals("SVP, Marketing", InsiderAnzeige.completedTitle("SVP,  Marketing"))
        // Ambiguous ending (Operating or Operations) stays as it is
        assertEquals("SVP, Chief Technology and Op", InsiderAnzeige.completedTitle("SVP, Chief Technology and Op"))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", InsiderAnzeige.titleOf("SVP, GC and Government Affairs", false))
        assertEquals("Senior Vice President, Chefjurist und Regierungsbeziehungen", InsiderAnzeige.titleOf("SVP, GC and Government Affairs", true))
        assertEquals("Senior Vice President, Chief Financial Officer", InsiderAnzeige.titleOf("Senior Vice President,  CFO", false))
        assertEquals("Chief Operating Officer", InsiderAnzeige.titleOf("COO", false))
    }

    @Test fun germanTitleRefinement() {
        assertEquals("Mitglied des Verwaltungsrats", InsiderAnzeige.titleOf("Director", true))
        assertEquals("Mitglied des Verwaltungsrats, Großaktionär ab 10 %", InsiderAnzeige.titleOf("Director, 10% Owner", true))
        assertEquals("Senior Vice President, Chefjurist und Regierungsbeziehungen", InsiderAnzeige.titleOf("SVP, GC and Government Affairs", true))
        assertEquals("Mitglied des Verwaltungsrats", InsiderAnzeige.titleOrRole("", "Director", true))
        assertEquals("Director", InsiderAnzeige.titleOrRole("", "Director", false))
        assertEquals("Führungskraft", InsiderAnzeige.titleOrRole("", "Führungskraft", true))
        // English stays unchanged
        assertEquals("Director", InsiderAnzeige.titleOf("Director", false))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", InsiderAnzeige.titleOf("SVP, GC and Government Affairs", false))
        I18n.lang = Lang.DE
        assertEquals("Plan nach 10b5-1", Marker0212Texte.t("insider.plan"))
        I18n.lang = Lang.EN
        assertEquals("10b5-1 plan", Marker0212Texte.t("insider.plan"))
    }

    @Test fun textsInBothLanguages() {
        assertEquals(Marker0212Texte.keyOf(true), Marker0212Texte.keyOf(false))
        I18n.lang = Lang.DE
        assertEquals("Keine Meldungen", Marker0212Texte.t("insider.keine"))
        assertEquals("Mehr: 2 neutral", Marker0212Texte.t("briefe.mehr", "2 neutral"))
        I18n.lang = Lang.EN
        assertEquals("No filings", Marker0212Texte.t("insider.keine"))
    }
}
