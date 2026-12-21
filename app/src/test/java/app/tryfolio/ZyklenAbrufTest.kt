package app.tryfolio

import app.tryfolio.engine.Zyklen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Reader of the World Bank response for the defense ratios
class ZyklenAbrufTest {

    @Test
    fun worldBankResponseBecomesAnnualValues() {
        val text = """[{"page":1,"pages":1,"per_page":100,"total":3},[{"date":"2025","value":2.5},{"date":"2024","value":null},{"date":"2023","value":2.0}]]"""
        val r = ZyklenAbruf.parseWorldBank(text)
        // Missing values are dropped, oldest first, month number of January
        assertEquals(listOf(Zyklen.monthOf(2023, 1) to 2.0, Zyklen.monthOf(2025, 1) to 2.5), r)
    }

    @Test
    fun brokenResponseGivesEmptyList() {
        assertTrue(ZyklenAbruf.parseWorldBank("keine Daten").isEmpty())
        assertTrue(ZyklenAbruf.parseWorldBank("""[{"message":[{"id":"120"}]}]""").isEmpty())
    }

    @Test
    fun urlNamesCountryAndIndicator() {
        assertEquals(
            "https://api.worldbank.org/v2/country/WLD/indicator/MS.MIL.XPND.GD.ZS?format=json&per_page=100", ZyklenAbruf.worldBankUrl("WLD"),
        )
    }
}
