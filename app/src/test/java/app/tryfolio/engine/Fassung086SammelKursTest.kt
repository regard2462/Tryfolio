package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Sammelmitteilung "N neue Schlagzeilen": je Schlagzeile die Veraenderung heute des zugeordneten Werts
class Fassung086SammelKursTest {
    private val kuerzel = mapOf("Alpha Corp steigt" to "ALPH", "Beta AG faellt" to "BETA.DE", "Gamma flach" to "GAMM", "Delta ohne Kurs" to "DELT")
    private val prozent = mapOf("ALPH" to 1.84, "BETA.DE" to -2.06, "GAMM" to 0.0)

    private fun zeilen(titel: List<String>, de: Boolean) = Kursmeldung.schlagzeilen(titel, de, { kuerzel[it] }, { prozent[it] })

    @Test fun plusUndMinusDeutsch() {
        assertEquals(listOf("Alpha Corp steigt · ALPH +1,8 %", "Beta AG faellt · BETA −2,1 %"), zeilen(listOf("Alpha Corp steigt", "Beta AG faellt"), true))
    }

    @Test fun plusUndMinusEnglisch() {
        assertEquals(listOf("Alpha Corp steigt · ALPH +1.8%", "Beta AG faellt · BETA −2.1%"), zeilen(listOf("Alpha Corp steigt", "Beta AG faellt"), false))
    }

    @Test fun nullBekommtKeinVorzeichen() {
        assertEquals(listOf("Gamma flach · GAMM 0,0 %"), zeilen(listOf("Gamma flach"), true))
    }

    @Test fun fehlenderKursBleibtOhnePozent() {
        assertEquals(listOf("Delta ohne Kurs"), zeilen(listOf("Delta ohne Kurs"), true))
    }

    @Test fun ohneZuordnungNurTitel() {
        assertEquals(listOf("Allgemeine Marktmeldung"), zeilen(listOf("Allgemeine Marktmeldung"), false))
    }

    @Test fun nichtEndlicherKursBleibtOhnePozent() {
        assertEquals("Titel", Kursmeldung.schlagzeile("Titel", "ALPH", Double.NaN, true))
        assertEquals("Titel", Kursmeldung.schlagzeile("Titel", " ", 1.0, true))
    }

    @Test fun ersterZugeordneterWertGilt() {
        // Die Zuordnung liefert je Titel genau einen Wert (den ersten); ein zweiter genannter Wert erscheint nicht
        val z = Kursmeldung.schlagzeilen(listOf("Alpha und Beta"), true, { "ALPH" }, { prozent[it] })
        assertEquals(listOf("Alpha und Beta · ALPH +1,8 %"), z)
    }

    @Test fun langerTitelWirdGekuerztUndEndeBleibt() {
        val z = Kursmeldung.schlagzeile("Nvidia CEO Was Due to See Several Lawmakers Before the Hearing", "NVDA", 1.84, true)
        assertEquals("Nvidia CEO Was Due to See… · NVDA +1,8 %", z)
        assertTrue(z.length <= Kursmeldung.ZEILE_MAX)
    }

    @Test fun kurzeFassungFuerDieEingeklappteZeile() {
        val z = Kursmeldung.schlagzeile("Nvidia CEO Was Due to See Several Lawmakers Before the Hearing", "NVDA", 1.84, true, Kursmeldung.ZEILE_KURZ)
        assertEquals("Nvidia CEO Was… · NVDA +1,8 %", z)
        assertTrue(z.length <= Kursmeldung.ZEILE_KURZ)
    }

    @Test fun kurzerTitelBleibtGanz() {
        assertEquals("Kurz", Kursmeldung.kuerzen("Kurz", 10))
        assertEquals("Eins zwei…", Kursmeldung.kuerzen("Eins zwei drei vier", 12))
    }
}
