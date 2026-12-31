package app.tryfolio.market

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

// 0.79 rule check part 7: no em dash in news titles, texts without semicolon and without false alarm.
class Fassung079TitelTest {
    @Test fun emDashBecomesMiddleDot() {
        assertEquals("ATYM Aktienkurs und Chart  LSE:ATYM", Rss.cleanFeedTitle("ATYM Aktienkurs und Chart — LSE:ATYM"))
        assertEquals("–", Rss.cleanFeedTitle("—"))
        assertEquals("Kurs 5–7", Rss.cleanFeedTitle("Kurs 5—7"))
    }

    @Test fun guideWithoutIntroAndPills() {
        for (s in listOf(De, En)) {
            assertEquals("", s.guideAllesText)
            assertFalse(s.guideFeatures(true, true).joinToString { it.second }.contains("Pillen"))
            for ((_, t) in s.guideFeatures(true, true)) assertFalse(t, t.contains(';'))
        }
    }

    @Test fun termsAreConsistent() {
        assertEquals("Median", De.vbMedian)
        assertEquals("Median", En.vbMedian)
        assertFalse(De.nyRecord("30", 8, 9, 2, 1968).contains("Fehlalarm"))
        assertFalse(En.nyRecord("30", 8, 9, 2, 1968).contains("false alarm"))
    }
}
