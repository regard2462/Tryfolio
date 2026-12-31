package app.tryfolio.engine

import app.tryfolio.ui.NetzAnzeige
import org.junit.Test
import org.junit.Assert.assertEquals

class Fassung079NetzBetragTest {
    @Test
    fun amountsWithoutNeedlessDecimals() {
        assertEquals("30 Mrd. $", NetzAnzeige.shortForm("30,00 Mrd. $"))
        assertEquals("2,5 Mrd. $", NetzAnzeige.shortForm("2,50 Mrd. $"))
        assertEquals("$36bn", NetzAnzeige.shortForm("$36.00bn"))
        assertEquals("1,25 Mrd. $", NetzAnzeige.shortForm("1,25 Mrd. $"))
        assertEquals("1,000", NetzAnzeige.shortForm("1,000"))
    }
}
