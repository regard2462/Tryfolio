package app.tryfolio

import app.tryfolio.engine.Zyklen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Reader of the World Bank response for the defense ratios
class ZyklenAbrufTest {

    @Test
    fun weltbankAntwortWirdZuJahreswerten() {
        val text = """[{"page":1,"pages":1,"per_page":100,"total":3},[{"date":"2025","value":2.5},{"date":"2024","value":null},{"date":"2023","value":2.0}]]"""
        val r = ZyklenAbruf.weltbankLesen(text)
        // Missing values are dropped, oldest first, month number of January
        assertEquals(listOf(Zyklen.monat(2023, 1) to 2.0, Zyklen.monat(2025, 1) to 2.5), r)
    }

    @Test
    fun kaputteAntwortGibtLeereListe() {
        assertTrue(ZyklenAbruf.weltbankLesen("keine Daten").isEmpty())
        assertTrue(ZyklenAbruf.weltbankLesen("""[{"message":[{"id":"120"}]}]""").isEmpty())
    }

    @Test
    fun adresseNenntLandUndKennzahl() {
        assertEquals(
            "https://api.worldbank.org/v2/country/WLD/indicator/MS.MIL.XPND.GD.ZS?format=json&per_page=100", ZyklenAbruf.weltbankAdresse("WLD"),
        )
    }
}
