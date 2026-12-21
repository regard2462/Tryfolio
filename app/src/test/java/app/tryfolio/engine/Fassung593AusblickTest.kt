package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.market.Markterwartung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: thresholds of the outlook interpretation and the interpretation sentences for Polymarket topics and for the metrics of
// stocks and economic data in both languages.
class Fassung593AusblickTest {

    @Test
    fun rateDirection() {
        assertNull(Ausblickdeutung.rateDirection(null))
        assertEquals(-1, Ausblickdeutung.rateDirection(-2.0))
        assertEquals(-1, Ausblickdeutung.rateDirection(-0.75))
        assertEquals(0, Ausblickdeutung.rateDirection(-0.5))
        assertEquals(0, Ausblickdeutung.rateDirection(0.0))
        assertEquals(0, Ausblickdeutung.rateDirection(0.74))
        assertEquals(1, Ausblickdeutung.rateDirection(0.75))
    }

    @Test
    fun recessionLevel() {
        assertNull(Ausblickdeutung.recessionLevel(null))
        assertNull(Ausblickdeutung.recessionLevel(Double.NaN))
        assertEquals(0, Ausblickdeutung.recessionLevel(0.1))
        assertEquals(1, Ausblickdeutung.recessionLevel(0.25))
        assertEquals(1, Ausblickdeutung.recessionLevel(0.49))
        assertEquals(2, Ausblickdeutung.recessionLevel(0.5))
    }

    @Test
    fun meCasesForAllTopics() {
        for (t in Markterwartung.THEMEN) {
            assertTrue(t.schluessel, De.meIf(t.schluessel).isNotEmpty())
            assertTrue(t.schluessel, En.meIf(t.schluessel).isNotEmpty())
        }
        assertEquals("", De.meIf("xyz"))
        assertEquals("", En.meIf("xyz"))
    }

    @Test
    fun fiInterpretationForAllKeys() {
        for (k in listOf(
            Fruehindikatoren.ROHOEL, Fruehindikatoren.CUSHING, Fruehindikatoren.BENZIN, Fruehindikatoren.DESTILLAT,
            Fruehindikatoren.SPR, Fruehindikatoren.GAS_US, Fruehindikatoren.GAS_EU, Fruehindikatoren.ERSTANTRAEGE,
            Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE,
        )) {
            assertTrue(k, De.fiInterpretation(k).isNotEmpty())
            assertTrue(k, En.fiInterpretation(k).isNotEmpty())
        }
        assertEquals("", De.fiInterpretation("xyz"))
        assertEquals("", En.fiInterpretation("xyz"))
    }

    @Test
    fun meKeySentences() {
        assertEquals("", De.meCore(null, null))
        assertTrue(De.meCore(-1, 0).contains("senkungen", ignoreCase = true))
        assertTrue(De.meCore(-1, 0).contains("unwahrscheinlich"))
    }
}
