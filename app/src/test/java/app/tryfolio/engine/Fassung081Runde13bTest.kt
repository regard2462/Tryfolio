package app.tryfolio.engine

import app.tryfolio.i18n.Runde13bTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 13, Teil b: unbrauchbare Gewinne der letzten zwoelf Monate, Faktorzerlegung, Mischung zurueckgerechnet, Namen mit Zahl in der Suche.
class Fassung081Runde13bTest {

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde13bTexte.schluessel(true), Runde13bTexte.schluessel(false))
        for (k in Runde13bTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde13bTexte.text(de, k, "21 %")
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
    }

    @Test fun gewinnGegenErwartungUnglaubwuerdigIstUnbrauchbar() {
        // Michelin: Gewinn 10,24 gegen erwartet 3,48, KGV 3,15
        assertTrue(Runde13b.trailingUnbrauchbar(10.24, 3.48, 3.15))
        // Gewinn doppelt so hoch wie erwartet, KGV 8: bleibt
        assertFalse(Runde13b.trailingUnbrauchbar(6.0, 3.0, 8.0))
        // Hoher Gewinn, aber normales KGV: bleibt
        assertFalse(Runde13b.trailingUnbrauchbar(10.0, 3.0, 12.0))
        assertFalse(Runde13b.trailingUnbrauchbar(null, 3.0, 3.0))
        assertFalse(Runde13b.trailingUnbrauchbar(-2.0, 3.0, 3.0))
    }

    @Test fun kennzahlenOhneUnbrauchbareFelder() {
        val k = mapOf(
            "trailingPE" to 3.15, "priceToBook" to 0.38, "epsTrailingTwelveMonths" to 10.24, "epsForward" to 3.48, "bookValue" to 83.9,
            "trailingAnnualDividendYield" to 0.139, "trailingAnnualDividendRate" to 4.5,
        )
        val b = Runde13b.kennzahlenBereinigt(k)
        assertFalse("trailingPE" in b || "priceToBook" in b || "epsTrailingTwelveMonths" in b || "bookValue" in b)
        assertFalse("trailingAnnualDividendYield" in b)
        assertTrue("epsForward" in b)
        // Normaler Wert bleibt unveraendert
        val gut = mapOf("trailingPE" to 12.0, "epsTrailingTwelveMonths" to 3.0, "epsForward" to 3.2, "trailingAnnualDividendYield" to 0.04)
        assertEquals(gut, Runde13b.kennzahlenBereinigt(gut))
        // Dividende unter dem erwarteten Gewinn bleibt auch bei unbrauchbarem Gewinn
        val teil = k + ("trailingAnnualDividendRate" to 1.4) + ("trailingAnnualDividendYield" to 0.045)
        assertTrue("trailingAnnualDividendYield" in Runde13b.kennzahlenBereinigt(teil))
    }

    @Test fun faktorZerlegungMitUnglaubwuerdigenLadungenZeigtKeineZahlen() {
        assertTrue(Runde13b.faktorUnbrauchbar(0.21, listOf(1.54, 9.33, 0.1, 0.2, 0.3), listOf(1.0, 12.0, 1.0, 1.0, 1.0)))
        assertTrue(Runde13b.faktorUnbrauchbar(0.1, listOf(1.0, 0.1), listOf(0.5, 0.5)))
        assertFalse(Runde13b.faktorUnbrauchbar(0.74, listOf(1.0, 0.19, 0.0, 0.1, 0.1), listOf(0.2, 0.3, 0.3, 0.3, 0.3)))
        // Zwischen einem Viertel und der Haelfte: nur der Hinweis, die Zahlen bleiben
        assertFalse(Runde13b.faktorUnbrauchbar(0.4, listOf(1.0, 0.5), listOf(0.5, 0.5)))
    }

    @Test fun mischungWirdAusHeutigenWertenZurueckgerechnet() {
        val tag = 86_400_000L
        val a = (0 until 100).map { it * tag to (100.0 + it) }
        val b = (0 until 100).map { it * tag to 50.0 }
        val reihe = Runde13b.mischungReihe(listOf(a, b), listOf(199.0 + 50.0 * 1.0, 50.0), 0L)
        assertEquals(100, reihe.size)
        // Stueckzahl A: (249 / 199) mal, B: 1 mal; Endwert gleich dem heutigen Gesamtwert 299
        assertEquals(249.0 + 50.0, reihe.last().second, 1e-6)
        // Eine Reihe allein ergibt keine Mischung
        assertTrue(Runde13b.mischungReihe(listOf(a), listOf(100.0), 0L).isEmpty())
    }

    @Test fun nameMitZahlIstKeineIsin() {
        assertEquals(Wertsuche.Art.TEXT, Wertsuche.auswerten("Nasdaq 100").art)
        assertEquals(Wertsuche.Art.TEXT, Wertsuche.auswerten("Stoxx 600").art)
        assertEquals(Wertsuche.Art.ISIN_TEIL, Wertsuche.auswerten("DE000716").art)
        assertEquals(Wertsuche.Art.ISIN_TEIL, Wertsuche.auswerten("US 86800U10").art)
        assertEquals(Wertsuche.Art.ISIN, Wertsuche.auswerten("DE 0007164600").art)
    }
}
