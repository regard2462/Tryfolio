package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.Qualitaet
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.BewertungModelleAnzeige
import app.tryfolio.ui.ModellLage
import app.tryfolio.ui.ModellStand
import app.tryfolio.ui.SeitenMerker
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Test

/*
 * Abschnitt „Bewertungsmodelle“ (BewertungModelleAbschnitt.kt) mit einem Beispielergebnis einer erfundenen Firma in Dollar.
 * Die Zahlen sind fest, gerechnet wird mit denselben Funktionen wie in der App (Bewertungsmodelle.alle und erweitert).
 * Zwei Bilder je Variante: zugeklappt (Kernzeile) und aufgeklappt (alle Modelle).
 */
class ModelleBildTest : BildTestBasis() {

    // Feste Zeiten: Stand des Kurses und Zeitpunkt der Berechnung (die Zeile am Ende des Abschnitts nennt beide)
    private val KURSZEIT = java.time.Instant.parse("2026-03-04T20:00:00Z").toEpochMilli()
    private val JETZT = java.time.Instant.parse("2026-03-05T08:15:00Z").toEpochMilli()

    // Erfundene Firma: 1.000 Mio. Aktien, Kurs 100 Dollar, Gewinn je Aktie etwa 6 Dollar (Zahlen in Millionen Dollar)
    private fun jahr(j: Int, f: Double) = Qualitaet.Jahr(
        ende = "$j-12-31", waehrung = "USD", nettogewinn = 4000.0 * f, bilanzsumme = 60000.0 * f, aktien = 1000.0,
        umsatz = 30000.0 * f, ebit = 5200.0 * f, steuersatz = 0.21, freierCashflow = 4300.0 * f, gewinnJeAktie = 4.0 * f,
        verbindlichkeiten = 24000.0 * f, umlaufvermoegen = 21000.0 * f, gesamtschulden = 11000.0, kasse = 8000.0 * f,
        cashflow = 5200.0 * f, capex = 900.0 * f, bruttogewinn = 15000.0 * f, betriebskapital = 9000.0 * f, gewinnruecklagen = 25000.0 * f,
    )

    private val jahre = listOf(1.0, 1.08, 1.18, 1.27, 1.40, 1.52).mapIndexed { i, f -> jahr(2019 + i, f) }

    private val profil = MarketApi.Profile(
        financialCurrency = "USD", sector = "Technology", industry = "Software - Application", country = "United States",
        recommendation = "hold", analystCount = 23, eps = 6.08, trailingPe = 16.4, returnOnEquity = 16.0, beta = 1.1,
        dividendYield = 1.2, totalCash = 12000.0, totalDebt = 11000.0,
    )

    private val quote = Quote(
        symbol = "BSP", name = "Beispiel AG", price = 100.0, nativePrice = 100.0, currency = "USD", nativeCurrency = "USD",
        peRatio = 16.4, marketCap = 100_000.0, updatedAt = KURSZEIT,
    )

    private fun stand(): ModellStand {
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 16.4, verlust = false, jahre = jahre, aktien = 1000.0,
            kasse = 12000.0, schulden = 11000.0, ekRendite = 16.0, buchwertJeAktie = 54.7, dividendenrendite = 1.2, ausschuettung = 30.0,
            dividendenrendite5J = 1.1, beta = 1.1, risikofrei = 2.5, anleihezins = 4.2, lynch = null,
            sektor = "Technology", branche = "Software - Application", brancheKgv = 22.0,
        )
        val erg = Bewertungsmodelle.alle(e)
        val erw = Bewertungsmodelle.erweitert(e)
        val ges = Bewertungsmodelle085.gesamtMitErweiterung(erg, erw, e.gattung, e.kurs, null, false)
        return ModellStand(ModellLage(e, "USD"), erg, ges, null, jahre, erw)
    }

    @org.junit.Before
    fun standPruefen() {
        // Ohne Gesamtwert gibt es keine Beispielzeilen: dann waere das Bild nutzlos
        org.junit.Assert.assertNotNull("Beispielergebnis ohne Gesamtwert", stand().gesamt)
    }

    @Test
    fun modelleZugeklappt() {
        val st = stand()
        val befunde = ArrayList<String>()
        aufnehmen("modelle_zu", befunde = befunde) { Column { BewertungModelleAnzeige(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), null, emptyMap(), JETZT) {} } }
        barrierefreiAbschliessen("BildModelleZu", listOf("modelle_zu"), befunde)
    }

    @Test
    fun modelleAufgeklappt() {
        val st = stand()
        // Der Merker der Seite haelt den Zustand „aufgeklappt“ des Abschnitts (Schluessel wie in firmaOffen)
        val merker = SeitenMerker().also { it.zustand("kern/modelle") { false }.value = true }
        val befunde = ArrayList<String>()
        aufnehmen("modelle_auf", befunde = befunde) { Column { BewertungModelleAnzeige(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), merker, emptyMap(), JETZT) {} } }
        barrierefreiAbschliessen("BildModelleAuf", listOf("modelle_auf"), befunde)
    }
    // Ueberschrift „Bewertung nach Modellen“ bei Schriftgroesse 2,0: gleiche Groesse wie die uebrigen Abschnittsueberschriften, kein Umbruch in Werten
    @Test
    fun modelleZuSchrift200() {
        val st = stand()
        val v = listOf(app.tryfolio.bild.Variante(app.tryfolio.data.Lang.DE, true, 2.0f), app.tryfolio.bild.Variante(app.tryfolio.data.Lang.EN, false, 2.0f))
        val befunde = ArrayList<String>()
        aufnehmen("modelle_zu_200", varianten = v, befunde = befunde) { Column { BewertungModelleAnzeige(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), null, emptyMap(), JETZT) {} } }
    }
}
