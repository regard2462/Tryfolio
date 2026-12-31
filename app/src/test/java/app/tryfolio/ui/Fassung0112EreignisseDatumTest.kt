package app.tryfolio.ui

import app.tryfolio.engine.DatumKuerzel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: month abbreviations in the date field of the events, without image (the image is shown by Fassung0112EreignisseDatumBildTest).
class Fassung0112EreignisseDatumTest {

    @Test fun germanAbbreviations() {
        assertEquals(listOf("JAN", "FEB", "MÄR", "APR", "MAI", "JUN", "JUL", "AUG", "SEP", "OKT", "NOV", "DEZ"), DatumKuerzel.allOf(true))
    }

    @Test fun englishAbbreviations() {
        assertEquals(listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"), DatumKuerzel.allOf(false))
    }

    @Test fun everyAbbreviationHasThreeLettersWithoutDot() {
        for (de in listOf(true, false)) for (k in DatumKuerzel.allOf(de)) {
            assertEquals(k, 3, k.length)
            assertTrue(k, k.all { it.isLetter() && it.isUpperCase() })
        }
    }

    @Test fun monthNumberPicksTheAbbreviation() {
        assertEquals("MÄR", DatumKuerzel.monthOf(3, true))
        assertEquals("MAR", DatumKuerzel.monthOf(3, false))
        assertEquals("DEZ", DatumKuerzel.monthOf(12, true))
        assertEquals("DEC", DatumKuerzel.monthOf(12, false))
        assertEquals("JAN", DatumKuerzel.monthOf(1, true))
    }
}
