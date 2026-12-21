package app.tryfolio.engine

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.tryfolio.data.Settings
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.TresorLesen
import app.tryfolio.data.TresorSpeicher
import app.tryfolio.engine.LogoDarstellung.Art
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.79: logos in colour or black and white, round or square, divider lines on or off (logic and settings).
class Fassung079LogoFarbeTest {

    private class LeererTresor : TresorSpeicher {
        override var verfuegbar = true
        override fun lesen(name: String): TresorLesen = TresorLesen.Leer
        override fun schreiben(name: String, wert: String?) {}
    }

    private class SpeicherStore : DataStore<Preferences> {
        private val stand = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = stand
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(stand.value).also { stand.value = it }
    }

    @Test fun vorgabenSindFarbigRundOhneLinien() {
        val s = Settings()
        assertTrue(s.logosFarbig); assertTrue(s.logoRund); assertFalse(s.trennlinien)
    }

    @Test fun einstellungenWerdenGespeichertUndGeladen() = runBlocking {
        val ds = SpeicherStore()
        val store = SettingsStore(ds, LeererTresor())
        assertTrue(store.flow.first().logosFarbig)
        store.update { it.copy(logosFarbig = false, logoRund = false, trennlinien = false) }
        val neu = SettingsStore(ds, LeererTresor()).flow.first()
        assertFalse(neu.logosFarbig); assertFalse(neu.logoRund); assertFalse(neu.trennlinien)
        store.update { it.copy(logosFarbig = true) }
        val wieder = SettingsStore(ds, LeererTresor()).flow.first()
        assertTrue(wieder.logosFarbig); assertFalse(wieder.logoRund); assertFalse(wieder.trennlinien)
    }

    @Test fun artJeKombination() {
        // Colour always stays unchanged
        for (fl in listOf(true, false)) for (fr in listOf(true, false)) {
            if (fl && fr) continue
            assertEquals(Art.ORIGINAL, LogoDarstellung.art(true, fl, fr))
        }
        // Black and white: own surface in greyscale, free-standing mark in one colour, unknown greyscale for now
        assertEquals(Art.GRAUSTUFEN, LogoDarstellung.art(false, eigeneFlaeche = true, frei = false))
        assertEquals(Art.EINFARBIG, LogoDarstellung.art(false, eigeneFlaeche = false, frei = true))
        assertEquals(Art.GRAUSTUFEN, LogoDarstellung.art(false, eigeneFlaeche = false, frei = false))
    }

    @Test fun flaecheHinterDunklemZeichenNurFarbigImDunklenModus() {
        assertTrue(LogoDarstellung.flaecheHinterDunklemZeichen(Art.ORIGINAL, dunkel = true))
        assertFalse(LogoDarstellung.flaecheHinterDunklemZeichen(Art.ORIGINAL, dunkel = false))
        assertFalse(LogoDarstellung.flaecheHinterDunklemZeichen(Art.EINFARBIG, dunkel = true))
        assertFalse(LogoDarstellung.flaecheHinterDunklemZeichen(Art.GRAUSTUFEN, dunkel = true))
    }

    @Test fun einfarbigFolgtDemErscheinungsbild() {
        // Text colour: black in the light, white in the dark, brown in the sepia design (the theme takes onSurface)
        assertEquals(0xFF000000.toInt(), Erscheinung.HELL_TEXT)
        assertTrue(Erscheinung.dunkel(app.tryfolio.data.Appearance.DARK, false))
        assertFalse(Erscheinung.dunkel(app.tryfolio.data.Appearance.SEPIA, true))
        assertTrue(Erscheinung.sepia(app.tryfolio.data.Appearance.SEPIA))
        assertTrue(Erscheinung.SEPIA_TEXT != Erscheinung.HELL_TEXT)
    }

    @Test fun formRundOderEckig() {
        assertEquals(0.5f, LogoDarstellung.eckenAnteil(true), 0f)
        assertEquals(0.22f, LogoDarstellung.eckenAnteil(false), 0f)
        // In the circle the mark sits smaller than in the square, on a surface likewise
        assertTrue(LogoDarstellung.zeichenAnteil(true, false) < LogoDarstellung.zeichenAnteil(false, false))
        assertTrue(LogoDarstellung.zeichenAnteil(true, true) < LogoDarstellung.zeichenAnteil(false, true))
        assertEquals(0.72f, LogoDarstellung.zeichenAnteil(true, false), 0f)
        assertEquals(1.14f, LogoDarstellung.FLAECHE_VERGROESSERUNG, 0f)
    }

    @Test fun trennlinienSichtbarkeit() {
        assertTrue(LogoDarstellung.linieSichtbar(true))
        assertFalse(LogoDarstellung.linieSichtbar(false))
    }

    @Test fun textePassenInBeideSprachen() {
        for (s in listOf(De, En)) {
            listOf(s.logos, s.logosFarbig, s.logosSchwarzWeiss, s.logoForm, s.logoRund, s.logoEckig, s.trennlinien, s.trennAn, s.trennAus).forEach {
                assertTrue(it.isNotBlank())
                listOf("—", "…").forEach { z -> assertFalse(it.contains(z)) }
            }
        }
        assertEquals("Schwarz-weiß", De.logosSchwarzWeiss)
        assertEquals("Black and white", En.logosSchwarzWeiss)
        assertEquals("Logo shape", En.logoForm)
        assertEquals("Dividers", En.trennlinien)
    }
}
