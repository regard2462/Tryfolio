package app.tryfolio.engine

import app.tryfolio.i18n.Runde8cTexte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Strategien
import app.tryfolio.ui.Kategorie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 8c (Analytics, Werkzeuge, Aktienfinder): Texte beider Sprachen, Dividende und Eigenkapitalrendite bei Hinterlegungsscheinen,
// eine Firma nur einmal im Aktienfinder, Raster mit tiefstem Wert, Cent-Rundung im Optionsrechner, Stillhalter ohne Geldkurs.
class Fassung081Runde8cTest {

    // ------------------------------------------------------------ Texte

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde8cTexte.schluessel(true), Runde8cTexte.schluessel(false))
        for (k in Runde8cTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde8cTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
        assertEquals("", Runde8cTexte.text(true, "gibt.es.nicht"))
        assertEquals("Aus 1.000 $ wurden real", Runde8cTexte.text(true, "lang.ende.kurz", "1.000 $"))
    }

    // ------------------------------------------------------------ Aktienfinder: Dividende (1103)

    @Test fun dividendeNimmtFertigeRenditeUndVerwirftUnmoeglicheWerte() {
        // SK hynix: Yahoo-Anteil 194,39 ergab 19.439 %, die fertige Rendite der Quelle ist 0,09 %
        assertEquals(0.09, Runde8cLogik.dividendeProzent(194.39, 0.09)!!, 1e-9)
        assertNull(Runde8cLogik.dividendeProzent(194.39, null))
        // Vale 0,5366 als Anteil waere 53,66 %: unplausibel, ohne fertige Rendite unbekannt, mit ihr 8,09 %
        assertNull(Runde8cLogik.dividendeProzent(0.5366, null))
        assertEquals(8.09, Runde8cLogik.dividendeProzent(0.5366, 8.09)!!, 1e-9)
        // gewoehnlicher Wert bleibt
        assertEquals(3.2, Runde8cLogik.dividendeProzent(0.032, null)!!, 1e-9)
        assertEquals(0.0, Runde8cLogik.dividendeProzent(null, 0.0)!!, 1e-9)
        assertNull(Runde8cLogik.dividendeProzent(null, null))
        assertNull(Runde8cLogik.dividendeProzent(Double.NaN, Double.NaN))
    }

    // ------------------------------------------------------------ Aktienfinder: Eigenkapitalrendite (1211)

    @Test fun ekRenditeAusKennzahlenBeiAuslaendernBegrenzt() {
        // HDFC Bank: Gewinn und Buchwert in anderer Waehrung als der Kurs ergaben 61,7 %
        assertNull(Runde8cLogik.ekRenditeAusKennzahlen(61.7, 100.0, "IN"))
        assertEquals(11.0, Runde8cLogik.ekRenditeAusKennzahlen(11.0, 100.0, "IN")!!, 1e-9)
        // US-Werte mit hoher Rendite (Rueckkaeufe) bleiben
        assertEquals(150.0, Runde8cLogik.ekRenditeAusKennzahlen(15.0, 10.0, "US")!!, 1e-9)
        assertNull(Runde8cLogik.ekRenditeAusKennzahlen(5.0, 0.0, "DE"))
        assertNull(Runde8cLogik.ekRenditeAusKennzahlen(null, 10.0, "DE"))
    }

    // ------------------------------------------------------------ Aktienfinder: eine Firma (1110)

    @Test fun einFirmaMitHeimatUndUsKuerzelStehtEinmalDa() {
        val liste = listOf(
            Catalog.Stock(s = "AAPL", n = "Apple", c = "US"),
            Catalog.Stock(s = "000660.KS", n = "SK Hynix", c = "KR"),
            Catalog.Stock(s = "SKHY", n = "SK hynix", c = "KR"),
        )
        // beide haben Daten: die Heimatnotierung bleibt
        assertEquals(listOf("AAPL", "000660.KS"), Runde8cLogik.einzelneFirmen(liste) { true }.map { it.s })
        // nur die US-Notierung hat Daten: sie bleibt
        assertEquals(listOf("AAPL", "SKHY"), Runde8cLogik.einzelneFirmen(liste) { it != "000660.KS" }.map { it.s })
        // zwei US-Werte mit gleichem Namen und ohne Heimatkuerzel bleiben beide
        val zwei = listOf(Catalog.Stock(s = "GOOGL", n = "Alphabet Class A", c = "US"), Catalog.Stock(s = "GOOG", n = "Alphabet Class C", c = "US"))
        assertEquals(2, Runde8cLogik.einzelneFirmen(zwei) { true }.size)
    }

    // ------------------------------------------------------------ Raster (1307)

    @Test fun rasterMinBehaeltDenTiefstenWert() {
        val reihe = listOf(0L to 0.0, 10L to -0.1, 11L to -0.336, 12L to -0.2, 40L to -0.05, 100L to 0.0)
        val min = Runde8cLogik.rasterMin(reihe, 0L, 100L, 5)
        assertEquals(5, min.size)
        assertEquals(-0.336, min.min(), 1e-9)
        // die einfache Rasterung verliert den tiefsten Stand zwischen zwei Rasterpunkten
        val punkt = (0 until 5).map { i -> val t = 100L * i / 4; reihe.last { it.first <= t }.second }
        assertTrue(punkt.min() > -0.336)
    }

    // ------------------------------------------------------------ Anzeige: Stellen, Punkte, Euro-Text

    @Test fun betraegeUndPunkteWerdenAngezeigtWieSieZaehlen() {
        assertEquals(2, Runde8cLogik.stellenFuerBetrag(3.29))
        assertEquals(0, Runde8cLogik.stellenFuerBetrag(3.0))
        assertEquals(0, Runde8cLogik.stellenFuerBetrag(16.0004))
        // Mindestpunktzahl 70 laesst die angezeigte 70 (69,6) durch
        assertTrue(Runde8cLogik.punkteAngezeigt(69.6) >= 70.0)
        assertTrue(Runde8cLogik.punkteAngezeigt(69.4) < 70.0)
        val t = "Start mit 10.000 €, 0,10 % Spread, 1 € je Order. Tageskurse in Euro, Ausschüttungen"
        val dollar = Runde8cLogik.euroBetraege(t, "10.965 $", "1,10 $")
        assertTrue(dollar.contains("Start mit 10.965 $"))
        assertTrue(dollar.contains("1,10 $ je Order"))
        assertFalse(dollar.contains("10.000 €"))
        assertTrue(Runde8cLogik.euroBetraege("Start with €10,000, €1 per order", "$10,965", "$1.10").contains("$1.10 per order"))
    }

    // ------------------------------------------------------------ Optionsrechner: Cent und Stillhalter

    @Test fun centRundetPositivUndNegativGleich() {
        assertEquals(1277.5, Optionsrechner.cent(1277.495), 1e-9)
        assertEquals(-1277.5, Optionsrechner.cent(-1277.495), 1e-9)
        assertEquals(0.0, Optionsrechner.cent(0.0), 0.0)
    }

    @Test fun ivUnterMinimumWirdVerworfen() {
        val v = 1_700_000_000L + 200 * 86_400L
        val tief = listOf(
            Optionsanalyse.Kontrakt(call = true, strike = 100.0, verfall = v, letzter = 1.0, geld = 0.9, brief = 1.1, umsatz = 5L, offen = 5L, iv = 0.02),
            Optionsanalyse.Kontrakt(call = false, strike = 100.0, verfall = v, letzter = 1.0, geld = 0.9, brief = 1.1, umsatz = 5L, offen = 5L, iv = 0.02),
        )
        assertNull(Optionsrechner.ivAmGeld(100.0, tief, v))
        assertEquals(0.25, Optionsrechner.ivAmGeld(100.0, tief.map { it.copy(iv = 0.25) }, v)!!, 1e-9)
    }

    @Test fun stillhalterNimmtLetztenPreisOhneGeldkurs() {
        val jetzt = 1_700_000_000L
        val verfall = jetzt + 30 * 86_400L
        val kontrakte = listOf(
            Optionsanalyse.Kontrakt(call = true, strike = 105.0, verfall = verfall, letzter = 1.5, geld = 0.0, brief = 0.0, umsatz = 10L, offen = 10L, iv = 0.3),
            Optionsanalyse.Kontrakt(call = false, strike = 95.0, verfall = verfall, letzter = 1.4, geld = 0.0, brief = 0.0, umsatz = 10L, offen = 10L, iv = 0.3),
        )
        val e = StillhalterListe.waehlen(100.0, kontrakte, 5, 30, jetzt, null)
        assertNotNull(e.call)
        assertNotNull(e.put)
        assertEquals(1.5, e.call!!.praemie, 1e-9)
        assertEquals(1.4, e.put!!.praemie, 1e-9)
    }

    // ------------------------------------------------------------ Namen und Farben

    @Test fun vorlageHeisstNichtMehrWelt7030() {
        val s = Strategien.finde("siebzigdreissig")!!
        assertTrue(s.nameDe.contains("Schwellenländer"))
        assertTrue(s.nameEn.contains("emerging"))
    }

    @Test fun paletteHatFuerJedeMischungEineEigeneFarbe() {
        assertTrue(Kategorie.froh.size >= LangeReihen.VORGABEN.size)
        assertEquals(Kategorie.froh.size, Kategorie.froh.distinct().size)
    }
}
