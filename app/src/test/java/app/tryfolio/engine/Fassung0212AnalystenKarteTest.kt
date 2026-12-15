package app.tryfolio.engine

import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Analystenkarte: Zeile 2 „59 Einschaetzungen · Kursziel …“, Kursziel in der Waehrung der Seite, Abstand mit gleicher Waehrung.
class Fassung0212AnalystenKarteTest {

    @Test fun zeile2Texte() {
        assertEquals("59 Einschätzungen", Runde2Texte.text(true, "an.zahl", "59"))
        assertEquals("1 Einschätzung", Runde2Texte.text(true, "an.zahl1"))
        assertEquals("Kursziel 394,33 $", Runde2Texte.text(true, "an.zielkurz", "394,33 $"))
        assertEquals("59 estimates", Runde2Texte.text(false, "an.zahl", "59"))
        assertEquals("1 estimate", Runde2Texte.text(false, "an.zahl1"))
        assertEquals("Target \$394.33", Runde2Texte.text(false, "an.zielkurz", "\$394.33"))
    }

    // Kursziel in Dollar, Seite in Euro: das Ziel steht wie Kurs und Modelle in Euro
    @Test fun kurszielInWaehrungDerSeite() {
        val seite = SeitenWaehrung("EUR", mapOf("USD" to 1.25))
        val (wert, w) = seite.umrechnen(394.33, "USD")
        assertEquals("EUR", w)
        assertEquals(394.33 / 1.25, wert, 1e-9)
        // Seite in Dollar: keine Umrechnung
        assertEquals(394.33 to "USD", SeitenWaehrung("USD", mapOf("USD" to 1.25)).umrechnen(394.33, "USD"))
    }

    // Der Abstand rechnet Ziel und Kurs in derselben Waehrung und ist von der Anzeigewaehrung unabhaengig
    @Test fun abstandIstWaehrungsunabhaengig() {
        val prozent = AnalystenKarteText.abstandProzent(394.33, 292.78)
        assertEquals(34.7, prozent, 0.05)
        val seite = SeitenWaehrung("EUR", mapOf("USD" to 1.25))
        val ziel = seite.umrechnen(394.33, "USD").first
        val kurs = seite.umrechnen(292.78, "USD").first
        assertEquals(prozent, AnalystenKarteText.abstandProzent(ziel, kurs), 1e-9)
        assertEquals(-20.0, AnalystenKarteText.abstandProzent(80.0, 100.0), 1e-9)
    }

    // Zahl und Einheit bleiben zusammen (geschuetztes Leerzeichen), Woerter duerfen umbrechen
    @Test fun zahlUndEinheitBleibenZusammen() {
        val nb = " "
        assertEquals("34,7${nb}% bis zum Kursziel", AnalystenKarteText.zusammenhalten("34,7 % bis zum Kursziel"))
        assertEquals("Kursziel 394,33${nb}$", AnalystenKarteText.zusammenhalten("Kursziel 394,33 $"))
        assertEquals("Target \$394.33", AnalystenKarteText.zusammenhalten("Target \$394.33"))
    }

    // Kein Pfeil rechts oben in der Karte; die Karte bleibt antippbar und die Zeilen der Karte stehen im Quelltext
    @Test fun karteOhnePfeilUndMitZeile2() {
        val dir = listOf("src/main/java/app/tryfolio/ui", "app/src/main/java/app/tryfolio/ui", "../app/src/main/java/app/tryfolio/ui")
            .map { File(it) }.first { it.isDirectory }
        val quelle = File(dir, "AnalystenBlatt.kt").readText()
        val karte = quelle.substringAfter("internal fun AnalystenKarte(").substringBefore("// Zeile mit Datenanbieter")
        assertFalse(karte.contains("ChevronRight"))
        assertTrue(karte.contains("clickable(onClick = onClick)"))
        assertTrue(karte.contains("an.zahl") && karte.contains("an.zielkurz"))
        // Kursziel in der Seitenwaehrung, nicht mehr mit eigenem Waehrungswechsel
        assertTrue(karte.contains("seite.preis("))
        assertFalse(karte.contains("switchCurrency"))
    }
}
