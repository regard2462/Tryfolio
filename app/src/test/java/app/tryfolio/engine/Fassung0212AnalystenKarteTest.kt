package app.tryfolio.engine

import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Analyst card: line 2 „59 Einschaetzungen · Kursziel …“, price target in the page's currency, distance with the same currency.
class Fassung0212AnalystenKarteTest {

    @Test fun line2Texts() {
        assertEquals("59 Einschätzungen", Runde2Texte.text(true, "an.zahl", "59"))
        assertEquals("1 Einschätzung", Runde2Texte.text(true, "an.zahl1"))
        assertEquals("Kursziel 394,33 $", Runde2Texte.text(true, "an.zielkurz", "394,33 $"))
        assertEquals("59 estimates", Runde2Texte.text(false, "an.zahl", "59"))
        assertEquals("1 estimate", Runde2Texte.text(false, "an.zahl1"))
        assertEquals("Target \$394.33", Runde2Texte.text(false, "an.zielkurz", "\$394.33"))
    }

    // Price target in dollars, page in euros: the target is in euros like price and models
    @Test fun priceTargetInPageCurrency() {
        val seite = SeitenWaehrung("EUR", mapOf("USD" to 1.25))
        val (wert, w) = seite.convertAmount(394.33, "USD")
        assertEquals("EUR", w)
        assertEquals(394.33 / 1.25, wert, 1e-9)
        // Page in dollars: no conversion
        assertEquals(394.33 to "USD", SeitenWaehrung("USD", mapOf("USD" to 1.25)).convertAmount(394.33, "USD"))
    }

    // The distance computes target and price in the same currency and is independent of the display currency
    @Test fun distanceIsCurrencyIndependent() {
        val prozent = AnalystenKarteText.distancePercent(394.33, 292.78)
        assertEquals(34.7, prozent, 0.05)
        val seite = SeitenWaehrung("EUR", mapOf("USD" to 1.25))
        val ziel = seite.convertAmount(394.33, "USD").first
        val kurs = seite.convertAmount(292.78, "USD").first
        assertEquals(prozent, AnalystenKarteText.distancePercent(ziel, kurs), 1e-9)
        assertEquals(-20.0, AnalystenKarteText.distancePercent(80.0, 100.0), 1e-9)
    }

    // Number and unit stay together (non-breaking space), words may wrap
    @Test fun numberAndUnitStayTogether() {
        val nb = " "
        assertEquals("34,7${nb}% bis zum Kursziel", AnalystenKarteText.keepTogether("34,7 % bis zum Kursziel"))
        assertEquals("Kursziel 394,33${nb}$", AnalystenKarteText.keepTogether("Kursziel 394,33 $"))
        assertEquals("Target \$394.33", AnalystenKarteText.keepTogether("Target \$394.33"))
    }

    // No arrow at the top right of the card; the card stays tappable and the card's lines are in the source code
    @Test fun cardWithoutArrowAndWithLine2() {
        val dir = listOf("src/main/java/app/tryfolio/ui", "app/src/main/java/app/tryfolio/ui", "../app/src/main/java/app/tryfolio/ui")
            .map { File(it) }.first { it.isDirectory }
        val quelle = File(dir, "AnalystenBlatt.kt").readText()
        val karte = quelle.substringAfter("internal fun AnalystCard(").substringBefore("// Row with data provider")
        assertFalse(karte.contains("ChevronRight"))
        assertTrue(karte.contains("clickable(onClick = onClick)"))
        assertTrue(karte.contains("an.zahl") && karte.contains("an.zielkurz"))
        // Price target in the page currency, no longer with its own currency change
        assertTrue(karte.contains("seite.priceFor("))
        assertFalse(karte.contains("switchCurrency"))
    }
}
