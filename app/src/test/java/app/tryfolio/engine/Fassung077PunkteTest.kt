package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

// Contributions to the index move are given in points, not in percent.
class Fassung077PunkteTest {
    @After
    fun navigateBack() {
        I18n.lang = Lang.DE
    }

    @Test fun germanWithNonBreakingSpace() {
        I18n.lang = Lang.DE
        assertEquals("+0,19 Pkt.", Fmt.signedPoints(0.19))
        assertEquals("−0,10 Pkt.", Fmt.signedPoints(-0.104))
    }

    @Test fun inEnglish() {
        I18n.lang = Lang.EN
        assertEquals("+0.19 pts", Fmt.signedPoints(0.19))
        assertEquals("−0.10 pts", Fmt.signedPoints(-0.104))
    }

    @Test fun zeroWithoutSign() {
        I18n.lang = Lang.DE
        assertEquals("0,00 Pkt.", Fmt.signedPoints(0.001))
        assertEquals("0,00 Pkt.", Fmt.signedPoints(-0.001))
    }

    @Test fun noPercentSign() {
        I18n.lang = Lang.DE
        assertFalse(Fmt.signedPoints(1.5).contains("%"))
    }
}
