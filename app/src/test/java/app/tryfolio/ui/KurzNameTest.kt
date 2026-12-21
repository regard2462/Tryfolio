package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KurzNameTest {
    @Test
    fun fundsOf() {
        assertEquals("Vanguard FTSE All-World", shortFundName("Vanguard FTSE All-World UCITS ETF USD Acc"))
        assertEquals("Sprott Junior Copper Miners", shortFundName("Sprott Junior Copper Miners UCITS ETF"))
        assertEquals("Gold Miners", shortFundName("Gold Miners USD (Acc)"))
        assertEquals("iShares Core MSCI World", shortFundName("iShares Core MSCI World UCITS ETF USD (Acc)"))
        assertEquals("Xtrackers MSCI World", shortFundName("Xtrackers MSCI World UCITS ETF 1C"))
    }

    @Test
    fun companiesOf() {
        assertEquals("Novo Nordisk A/S", shortFundName("Novo Nordisk A/S"))
        assertEquals("Alphabet Inc.", shortFundName("Alphabet Inc."))
        assertEquals("Alphamin Resources Corp.", shortFundName("Alphamin Resources Corp."))
    }

    @Test
    fun variantsLongestFirst() {
        // Only whole names: legal form and fund extras are dropped, no word of the name and no letter
        assertEquals(listOf("Nebius Group N.V.", "Nebius Group", "Nebius"), nameAbbreviations("Nebius Group N.V."))
        assertEquals(listOf("Sprott Junior Copper Miners UCITS ETF", "Sprott Junior Copper Miners"), nameAbbreviations("Sprott Junior Copper Miners UCITS ETF"))
        assertEquals("Alphabet", nameAbbreviations("Alphabet Inc. Class A").last())
        assertEquals(listOf("Bank of America Corp", "Bank of America"), nameAbbreviations("Bank of America Corp"))
        assertEquals("Procter & Gamble", nameAbbreviations("Procter & Gamble Co").last())
        assertEquals(listOf("Nornickel"), nameAbbreviations("Nornickel"))
        assertEquals(listOf("Moscow Exchange"), nameAbbreviations("Moscow Exchange"))
    }
}
