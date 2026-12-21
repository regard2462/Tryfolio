package app.tryfolio.ui

import app.tryfolio.engine.DatumKuerzel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: month abbreviations in the date field of the events, without image (the image is shown by Fassung0112EreignisseDatumBildTest).
class Fassung0112EreignisseDatumTest {

    @Test fun deutscheKuerzel() {
        assertEquals(listOf("JAN", "FEB", "MÄR", "APR", "MAI", "JUN", "JUL", "AUG", "SEP", "OKT", "NOV", "DEZ"), DatumKuerzel.alle(true))
    }

    @Test fun englischeKuerzel() {
        assertEquals(listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"), DatumKuerzel.alle(false))
    }

    @Test fun jedesKuerzelHatDreiBuchstabenOhnePunkt() {
        for (de in listOf(true, false)) for (k in DatumKuerzel.alle(de)) {
            assertEquals(k, 3, k.length)
            assertTrue(k, k.all { it.isLetter() && it.isUpperCase() })
        }
    }

    @Test fun monatsnummerWaehltDasKuerzel() {
        assertEquals("MÄR", DatumKuerzel.monat(3, true))
        assertEquals("MAR", DatumKuerzel.monat(3, false))
        assertEquals("DEZ", DatumKuerzel.monat(12, true))
        assertEquals("DEC", DatumKuerzel.monat(12, false))
        assertEquals("JAN", DatumKuerzel.monat(1, true))
    }
}
