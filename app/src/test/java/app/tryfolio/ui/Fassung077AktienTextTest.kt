package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

// Share counts in the balance sheet view (0.77): two values that would look equal when rounded are shown in millions with one unit.
class Fassung077AktienTextTest {
    @Test
    fun unitAppearsOnce() {
        val jetzt = shareCountText(1_801_511_485.0, 1_800_000_000.0)
        val vorher = shareCountText(1_800_000_000.0, 1_801_511_485.0)
        for (t in listOf(jetzt, vorher)) {
            // Number, non-breaking space, unit: no second number from the short form of one million
            assertEquals(2, t.split(' ', (0x00A0).toChar()).size)
            assertFalse(t, t.contains("1,00") || t.contains("1.00 "))
        }
        assertFalse(jetzt == vorher)
    }
}
