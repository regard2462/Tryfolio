package app.tryfolio.engine

import app.tryfolio.engine.Radar.Art
import app.tryfolio.engine.Radar.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: early detection „Radar“ with weights by type and age, damping of well-known securities and the detectors.
class Fassung592RadarTest {

    private val heute = 20_000L

    @Test fun noveltyHalvesAfterHalfLife() {
        assertEquals(1.0, Radar.novelty(0, 3.0), 1e-9)
        assertEquals(0.5, Radar.novelty(3, 3.0), 1e-9)
        assertEquals(0.25, Radar.novelty(42, 21.0), 1e-9)
        // Future (time zones) counts as today
        assertEquals(1.0, Radar.novelty(-1, 3.0), 1e-9)
    }

    @Test fun severalKindsCountMore() {
        val eine = Radar.assess(listOf(Signal("A", Art.VOLUMEN, heute, 0.6)), heute).single()
        val zwei = Radar.assess(listOf(Signal("A", Art.VOLUMEN, heute, 0.6), Signal("A", Art.ERWAEHNUNGEN, heute, 0.6)), heute).single()
        assertEquals(2, zwei.arten)
        assertTrue(zwei.punkte > eine.punkte * 1.5)
        // Further signals of the same type count only a third
        val doppelt = Radar.assess(listOf(Signal("A", Art.VOLUMEN, heute, 0.6), Signal("A", Art.VOLUMEN, heute - 1, 0.6)), heute).single()
        assertTrue(doppelt.punkte < zwei.punkte)
        assertTrue(doppelt.punkte > eine.punkte)
        assertTrue(zwei.punkte in 0.0..100.0)
    }

    @Test fun oldDroppedAndNewTakesPrecedence() {
        val l = Radar.assess(
            listOf(
                Signal("ALT", Art.INSIDER_GRUPPE, heute - 60, 1.0),
                Signal("NEU", Art.INSIDER_GRUPPE, heute - 2, 1.0),
                Signal("WEG", Art.INSIDER_GRUPPE, heute - 120, 1.0),
                Signal("NULL", Art.VOLUMEN, heute, 0.0),
            ),
            heute,
        )
        assertEquals(listOf("NEU", "ALT"), l.map { it.symbol })
        assertEquals(heute - 2, l.first().neuester)
    }

    @Test fun knownStocksDamped() {
        val s = listOf(Signal("GME", Art.ERWAEHNUNGEN, heute, 1.0), Signal("XYZ", Art.ERWAEHNUNGEN, heute, 1.0))
        val l = Radar.assess(s, heute, bekannt = setOf("GME"))
        assertEquals("XYZ", l.first().symbol)
        assertTrue(l.last().bekannt)
        assertFalse(l.first().bekannt)
    }

    @Test fun mentionScore() {
        // Too few mentions or no increase
        assertNull(Radar.mentionScore(10, 2))
        assertNull(Radar.mentionScore(40, 35))
        assertNull(Radar.mentionScore(40, null))
        val stark = Radar.mentionScore(200, 20)!!
        val maessig = Radar.mentionScore(40, 20)!!
        assertTrue(stark > maessig)
        assertTrue(stark <= 1.0 && maessig >= 0.15)
        // With history the average of the week before counts instead of the previous day
        assertNull(Radar.mentionScore(60, 10, listOf(50, 55, 60, 58, 52, 60)))
        assertNotNull(Radar.mentionScore(60, 50, listOf(5, 6, 4, 5, 6, 60)))
    }

    @Test fun volumeAndWikipedia() {
        assertNull(Radar.volumeScore(200.0, 100.0))
        assertNull(Radar.volumeScore(500.0, 0.0))
        assertEquals(0.1, Radar.volumeScore(250.0, 100.0)!!, 1e-9)
        assertEquals(1.0, Radar.volumeScore(900.0, 100.0)!!, 1e-9)
        assertNull(Radar.wikipediaOf(30.0))
        assertEquals(0.5, Radar.wikipediaOf(150.0)!!, 1e-9)
        assertEquals(1.0, Radar.wikipediaOf(900.0)!!, 1e-9)
    }

    @Test fun insiderGroupAndSinglePurchase() {
        val r = InsiderTrend.Rolle.AUFSICHT
        val gruppe = Radar.insider(
            "A",
            listOf(
                Radar.InsiderKauf("Eins", r, 50_000.0, heute - 20),
                Radar.InsiderKauf("Zwei", r, 80_000.0, heute - 10),
                Radar.InsiderKauf("Drei", InsiderTrend.Rolle.SPITZE, 1_000_000.0, heute - 5),
            ),
        )
        assertEquals(1, gruppe.size)
        assertEquals(Art.INSIDER_GRUPPE, gruppe[0].art)
        assertEquals(3.0, gruppe[0].zahl, 1e-9)
        assertEquals(1_130_000.0, gruppe[0].zahl2, 1e-9)
        assertEquals(heute - 5, gruppe[0].tag)
        // Three buyers, but more than 30 days apart: only the large purchase of top management
        val einzeln = Radar.insider(
            "B",
            listOf(
                Radar.InsiderKauf("Eins", r, 50_000.0, heute - 80),
                Radar.InsiderKauf("Zwei", r, 80_000.0, heute - 40),
                Radar.InsiderKauf("Chef", InsiderTrend.Rolle.SPITZE, 500_000.0, heute - 2),
            ),
        )
        assertEquals(listOf(Art.INSIDER_KAUF), einzeln.map { it.art })
        assertEquals("Chef", einzeln[0].text)
        // Small purchases of the supervisory board alone give nothing
        assertTrue(Radar.insider("C", listOf(Radar.InsiderKauf("Eins", r, 500_000.0, heute))).isEmpty())
    }

    @Test fun politicsShareholderOptionsForecast() {
        val p = Radar.politicsSignal("NVDA", Art.KONGRESS, listOf(Triple("Anna", 8_000.0, heute - 3), Triple("Ben", 32_500.0, heute - 1), Triple("Anna", 8_000.0, heute - 2)))!!
        assertEquals(2.0, p.zahl, 1e-9)
        assertEquals(48_500.0, p.zahl2, 1e-9)
        assertEquals(heute - 1, p.tag)
        assertEquals("", p.text)
        assertEquals("Ben", Radar.politicsSignal("X", Art.REGIERUNG, listOf(Triple("Ben", 1_000.0, heute)))!!.text)
        assertNull(Radar.politicsSignal("X", Art.KONGRESS, emptyList()))

        assertTrue(Radar.majorHolderSignal("A", heute, 9.8, "Fonds").staerke > Radar.majorHolderSignal("A", heute, null, "Fonds").staerke)

        val k = Optionsanalyse.Kontrakt(true, 100.0, 0L, 2.0, 1.9, 2.0, 5_000, 1_000, 0.5)
        val call = Optionsanalyse.Auffaellig(k, 1_000_000.0, 5.0, Optionsanalyse.Seite.KAUF, 30.0)
        val put = call.copy(kontrakt = k.copy(call = false))
        val verkauft = call.copy(seite = Optionsanalyse.Seite.VERKAUF)
        assertNotNull(Radar.optionsOf("A", heute, listOf(call, put)))
        assertNull(Radar.optionsOf("A", heute, listOf(put, verkauft)))
        assertEquals(1.0, Radar.optionsOf("A", heute, listOf(call))!!.zahl, 1e-9)

        assertNull(Radar.forecastOf("A", heute, 5_000.0, "x"))
        assertTrue(Radar.forecastOf("A", heute, 1_000_000.0, "x")!!.staerke > Radar.forecastOf("A", heute, 20_000.0, "x")!!.staerke)
    }

    @Test fun titleNamesCompany() {
        assertTrue(Radar.mentions("Will Nvidia be the largest company by end of 2026?", "NVIDIA"))
        assertTrue(Radar.mentions("Tesla deliveries above 500k in Q4?", "Tesla Inc."))
        assertFalse(Radar.mentions("Will Nvidia...?", "Intel"))
        // Short names and parts of other words do not count
        assertFalse(Radar.mentions("Will SAP...", "SAP"))
        assertFalse(Radar.mentions("Applebee's closes stores", "Apple"))
        assertTrue(Radar.mentions("Apple announces...", "Apple"))
    }
}
