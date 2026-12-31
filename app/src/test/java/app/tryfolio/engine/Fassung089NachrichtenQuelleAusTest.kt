package app.tryfolio.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Current news per conflict (0.89): the headlines come from Google News, a source that requires consent. Without consent or
// with the source switched off the fetch ends immediately; the UI then shows the notice with a switch (ui/AktuelleNachrichten) instead of
// „Keine Schlagzeilen geladen“. Here the condition by which it decides that (Quellenwahl.erlaubt) and by which it redraws (ausFlow).
class Fassung089NachrichtenQuelleAusTest {
    private val g = Quellenrang.Q.GOOGLENEWS
    private var zugestimmtVorher: Set<String> = emptySet()
    private var ausVorher: Set<String> = emptySet()

    @Before
    fun rememberIt() {
        zugestimmtVorher = Quellenwahl.zugestimmtFlow.value
        ausVorher = Quellenwahl.ausFlow.value
        Quellenwahl.setTo(emptySet())
    }

    @After
    fun navigateBack() {
        Quellenwahl.setTo(emptySet())
        Quellenwahl.setConsents(zugestimmtVorher)
    }

    @Test
    fun googleNewsNeedsConsent() {
        assertTrue(Quellenwahl.needsConsent(g))
        assertTrue(Quellenrang.quelle(g)?.schaltbar == true)
    }

    @Test
    fun sourceOffWithNoticeWithoutConsent() {
        Quellenwahl.setConsents(emptySet())
        assertFalse(Quellenwahl.allowed(g))
        assertTrue(g in Quellenwahl.ausFlow.value)
    }

    @Test
    fun headlinesArriveWithConsent() {
        Quellenwahl.setConsents(setOf(g))
        assertTrue(Quellenwahl.allowed(g))
        assertFalse(g in Quellenwahl.ausFlow.value)
    }

    @Test
    fun userDisabledShowsNoticeAgain() {
        Quellenwahl.setConsents(setOf(g))
        Quellenwahl.setTo(setOf(g))
        assertFalse(Quellenwahl.allowed(g))
        assertTrue(g in Quellenwahl.ausFlow.value)
    }

    // The decision that all places share (Durchbrueche "Neu", bottleneck and tension sheet, countries, IPO, archive):
    // without consent or with the source switched off "abgeschaltet" with a switch, only with an allowed source "nicht geladen".
    @Test
    fun emptyWithoutConsentMeansDisabledNotUnloaded() {
        Quellenwahl.setConsents(emptySet())
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.googleNewsReason())
        assertTrue(QuelleLeer.isGoogleNewsOff())
    }

    @Test
    fun emptyWithConsentMeansNotLoaded() {
        Quellenwahl.setConsents(setOf(g))
        assertEquals(QuelleLeer.Grund.NICHT_GELADEN, QuelleLeer.googleNewsReason())
        assertFalse(QuelleLeer.isGoogleNewsOff())
    }

    @Test
    fun userDisabledMeansDisabled() {
        Quellenwahl.setConsents(setOf(g))
        Quellenwahl.setTo(setOf(g))
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.googleNewsReason())
    }

    @Test
    fun oneMissingSourceSufficesForDisabled() {
        Quellenwahl.setConsents(setOf(g))
        val yahoo = Quellenrang.Q.YAHOO
        assertEquals(QuelleLeer.Grund.NICHT_GELADEN, QuelleLeer.groundFor(listOf(g)))
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.groundFor(listOf(g, yahoo)))
    }
}
