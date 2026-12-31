package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Label below „Unter Einstiegskurs“ (below entry price): investors report as of the quarter's reporting date, Congress and government as of the buy date.
class Fassung077EinstiegBeschriftungTest {
    @After
    fun navigateBack() { I18n.lang = Lang.DE }

    @Test
    fun investorsShowQuarter() {
        I18n.lang = Lang.DE
        assertEquals("Quartal bis 30.06.2026  18,14 Mio. €", S.cuQuarterUpTo("30.06.2026", "18,14 Mio. €"))
        assertEquals("Kauf am 30.06.2026  18,14 Mio. €", S.cuBuyOn("30.06.2026", "18,14 Mio. €"))
        assertTrue(S.cuExplanation("EINSTIEG_INVESTOR").contains("Quartalsende"))
        assertFalse(S.cuExplanation("EINSTIEG_PERSON").contains("Quartalsende"))
        I18n.lang = Lang.EN
        assertEquals("Quarter to 06/30/2026  $18.14M", S.cuQuarterUpTo("06/30/2026", "$18.14M"))
        assertTrue(S.cuExplanation("EINSTIEG_INVESTOR").contains("end of the quarter"))
        assertFalse(S.cuExplanation("EINSTIEG_PERSON").contains("quarter"))
    }
}
