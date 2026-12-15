package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 23: Ausblick des Managements aus der Quartalsmeldung (8-K, Punkt 2.02).
class Fassung081R23AusblickTest {
    @Test
    fun juengsteErgebnismeldungWaehltDieNeuesteMitPunkt202() {
        val liste = """{"filings":{"recent":{"form":["8-K","8-K","10-K","8-K"],"accessionNumber":["a-1","a-2","a-3","a-4"],
            "filingDate":["2026-08-26","2026-11-17","2026-02-25","2026-11-12"],"items":["2.02,9.01","2.02,9.01","","5.02,9.01"]}}}"""
        assertEquals("a-2" to "2026-11-17", Ausblick.juengsteErgebnismeldung(liste))
        assertNull(Ausblick.juengsteErgebnismeldung("""{"filings":{"recent":{"form":["10-K"],"accessionNumber":["x"],"filingDate":["2026-02-25"],"items":[""]}}}"""))
    }

    @Test
    fun pressemitteilungIstNichtDieAchtKSelbst() {
        val verz = """{"directory":{"item":[{"name":"0001045810-26-000088-index.html"},{"name":"nvda-20261117.htm"},{"name":"q3fy27cfocommentary.htm"},{"name":"q3fy27pr.htm"},{"name":"R1.htm"}]}}"""
        assertEquals("q3fy27pr.htm", Ausblick.pressemitteilung(verz))
        val ex = """{"directory":{"item":[{"name":"d123d8k.htm"},{"name":"d123dex991.htm"}]}}"""
        assertEquals("d123dex991.htm", Ausblick.pressemitteilung(ex))
    }

    @Test
    fun prognosesaetzeStehenImWortlautOhneUeberschrift() {
        val text = "Strong quarter. Outlook NVIDIA's outlook for the fourth quarter of fiscal 2027 is as follows: • Revenue is expected to be \$130.0 billion, plus or minus 3%. " +
            "• GAAP and non-GAAP gross margins are expected to be 74.8% and 75.0%, respectively, plus or minus 50 basis points. Forward-looking statements follow."
        val s = Ausblick.saetze(text)
        assertTrue(s.toString(), s.size >= 1)
        assertTrue(s[0].startsWith("NVIDIA's outlook"))
        assertTrue(s.any { it.contains("\$130.0 billion, plus or minus 3%") })
        assertTrue(s.none { it.startsWith("Outlook ") })
        assertTrue(s.toString(), s.none { it.contains("::") })
        // ohne Zahl oder ohne Abschnitt keine Treffer
        assertTrue(Ausblick.saetze("The outlook is bright and management is confident about the future of the business.").isEmpty())
        assertTrue(Ausblick.saetze("Revenue was high this quarter.").isEmpty())
    }
}
