package app.tryfolio.engine

import app.tryfolio.engine.HeatmapGruppenName.Form
import app.tryfolio.engine.HeatmapGruppenName.Kandidat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung077HeatmapGruppennamenTest {
    private val kopf = 16f
    private val rand = 8f
    private fun k(f: Form, breite: Float, zeilen: Int = 1) = Kandidat(f, 10f, breite, 12f * zeilen, zeilen, f)

    // full 120 wide, short 60 wide, two lines 70 wide
    private fun sequenceOf() = sequenceOf(k(Form.VOLL, 120f), k(Form.KURZ, 60f), k(Form.ZWEIZEILIG, 70f, 2))

    @Test fun fullWhenItFits() {
        assertEquals(Form.VOLL, HeatmapGruppenName.pickFrom(sequenceOf(), 140f, 60f, rand, kopf)?.form)
    }

    @Test fun shortWhenFullIsTooWide() {
        assertEquals(Form.KURZ, HeatmapGruppenName.pickFrom(sequenceOf(), 80f, 60f, rand, kopf)?.form)
    }

    @Test fun twoLinesOnlyForTallGroup() {
        val flach = sequenceOf(k(Form.VOLL, 120f), k(Form.ZWEIZEILIG, 70f, 2))
        assertEquals(Form.ZWEIZEILIG, HeatmapGruppenName.pickFrom(flach, 80f, 90f, rand, kopf)?.form)
        assertNull(HeatmapGruppenName.pickFrom(flach, 80f, 60f, rand, kopf))
    }

    @Test fun onlyFromZoomWhenNothingFits() {
        assertNull(HeatmapGruppenName.pickFrom(sequenceOf(), 40f, 200f, rand, kopf))
        // the same group, zoomed twice as large: now the short form
        assertEquals(Form.KURZ, HeatmapGruppenName.pickFrom(sequenceOf(), 40f * 2f, 200f * 2f, rand, kopf)?.form)
        // fourfold: the full name
        assertEquals(Form.VOLL, HeatmapGruppenName.pickFrom(sequenceOf(), 40f * 4f, 200f * 4f, rand, kopf)?.form)
    }

    @Test fun tooLowOrTooNarrowGivesNothing() {
        assertNull(HeatmapGruppenName.pickFrom(sequenceOf(), 300f, 40f, rand, kopf))
        assertNull(HeatmapGruppenName.pickFrom(sequenceOf(), 30f, 300f, rand, kopf))
    }

    @Test fun shortOnlyWhenDifferent() {
        assertTrue(HeatmapGruppenName.needsShortName("Banken & Finanzen", "Banken"))
        assertFalse(HeatmapGruppenName.needsShortName("Fahrzeuge", "Fahrzeuge"))
        assertFalse(HeatmapGruppenName.needsShortName("Fahrzeuge", ""))
    }
}
