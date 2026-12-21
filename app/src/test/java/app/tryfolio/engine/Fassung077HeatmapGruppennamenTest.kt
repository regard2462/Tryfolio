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
    private fun folge() = sequenceOf(k(Form.VOLL, 120f), k(Form.KURZ, 60f), k(Form.ZWEIZEILIG, 70f, 2))

    @Test fun vollWennEsPasst() {
        assertEquals(Form.VOLL, HeatmapGruppenName.waehlen(folge(), 140f, 60f, rand, kopf)?.form)
    }

    @Test fun kurzWennVollZuBreitIst() {
        assertEquals(Form.KURZ, HeatmapGruppenName.waehlen(folge(), 80f, 60f, rand, kopf)?.form)
    }

    @Test fun zweizeiligNurBeiHoherGruppe() {
        val flach = sequenceOf(k(Form.VOLL, 120f), k(Form.ZWEIZEILIG, 70f, 2))
        assertEquals(Form.ZWEIZEILIG, HeatmapGruppenName.waehlen(flach, 80f, 90f, rand, kopf)?.form)
        assertNull(HeatmapGruppenName.waehlen(flach, 80f, 60f, rand, kopf))
    }

    @Test fun erstAbZoomWennNichtsPasst() {
        assertNull(HeatmapGruppenName.waehlen(folge(), 40f, 200f, rand, kopf))
        // the same group, zoomed twice as large: now the short form
        assertEquals(Form.KURZ, HeatmapGruppenName.waehlen(folge(), 40f * 2f, 200f * 2f, rand, kopf)?.form)
        // fourfold: the full name
        assertEquals(Form.VOLL, HeatmapGruppenName.waehlen(folge(), 40f * 4f, 200f * 4f, rand, kopf)?.form)
    }

    @Test fun zuNiedrigOderZuSchmalGibtNichts() {
        assertNull(HeatmapGruppenName.waehlen(folge(), 300f, 40f, rand, kopf))
        assertNull(HeatmapGruppenName.waehlen(folge(), 30f, 300f, rand, kopf))
    }

    @Test fun kurzNurWennVerschieden() {
        assertTrue(HeatmapGruppenName.kurzNoetig("Banken & Finanzen", "Banken"))
        assertFalse(HeatmapGruppenName.kurzNoetig("Fahrzeuge", "Fahrzeuge"))
        assertFalse(HeatmapGruppenName.kurzNoetig("Fahrzeuge", ""))
    }
}
