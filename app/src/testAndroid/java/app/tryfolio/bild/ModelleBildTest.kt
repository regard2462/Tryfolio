package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.Qualitaet
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.ValuationModelsView
import app.tryfolio.ui.ModellLage
import app.tryfolio.ui.ModellStand
import app.tryfolio.ui.SeitenMerker
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Test

/*
 * Section „Bewertungsmodelle“ (BewertungModelleAbschnitt.kt) with an example result of a made-up company in dollars.
 * The numbers are fixed, computed with the same functions as in the app (Bewertungsmodelle.alle and erweitert).
 * Two images per variant: collapsed (core line) and expanded (all models).
 */
class ModelleBildTest : BildTestBasis() {

    // Fixed times: price timestamp and time of the calculation (the line at the end of the section names both)
    private val KURSZEIT = java.time.Instant.parse("2026-03-04T20:00:00Z").toEpochMilli()
    private val JETZT = java.time.Instant.parse("2026-03-05T08:15:00Z").toEpochMilli()

    // Made-up company: 1,000 million shares, price 100 dollars, earnings per share about 6 dollars (figures in millions of dollars)
    private fun yearFor(j: Int, f: Double) = Qualitaet.Jahr(
        ende = "$j-12-31", waehrung = "USD", nettogewinn = 4000.0 * f, bilanzsumme = 60000.0 * f, aktien = 1000.0,
        umsatz = 30000.0 * f, ebit = 5200.0 * f, steuersatz = 0.21, freierCashflow = 4300.0 * f, gewinnJeAktie = 4.0 * f,
        verbindlichkeiten = 24000.0 * f, umlaufvermoegen = 21000.0 * f, gesamtschulden = 11000.0, kasse = 8000.0 * f,
        cashflow = 5200.0 * f, capex = 900.0 * f, bruttogewinn = 15000.0 * f, betriebskapital = 9000.0 * f, gewinnruecklagen = 25000.0 * f,
    )

    private val jahre = listOf(1.0, 1.08, 1.18, 1.27, 1.40, 1.52).mapIndexed { i, f -> yearFor(2019 + i, f) }

    private val profil = MarketApi.Profile(
        financialCurrency = "USD", sector = "Technology", industry = "Software - Application", country = "United States",
        recommendation = "hold", analystCount = 23, eps = 6.08, trailingPe = 16.4, returnOnEquity = 16.0, beta = 1.1,
        dividendYield = 1.2, totalCash = 12000.0, totalDebt = 11000.0,
    )

    private val quote = Quote(
        symbol = "BSP", name = "Beispiel AG", price = 100.0, nativePrice = 100.0, currency = "USD", nativeCurrency = "USD",
        peRatio = 16.4, marketCap = 100_000.0, updatedAt = KURSZEIT,
    )

    private fun stateOf(): ModellStand {
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 16.4, verlust = false, jahre = jahre, aktien = 1000.0,
            kasse = 12000.0, schulden = 11000.0, ekRendite = 16.0, buchwertJeAktie = 54.7, dividendenrendite = 1.2, ausschuettung = 30.0,
            dividendenrendite5J = 1.1, beta = 1.1, risikofrei = 2.5, anleihezins = 4.2, lynch = null,
            sektor = "Technology", branche = "Software - Application", brancheKgv = 22.0,
        )
        val erg = Bewertungsmodelle.allOf(e)
        val erw = Bewertungsmodelle.showsExtendedHours(e)
        val ges = Bewertungsmodelle085.totalWithExtensions(erg, erw, e.gattung, e.kurs, null, false)
        return ModellStand(ModellLage(e, "USD"), erg, ges, null, jahre, erw)
    }

    @org.junit.Before
    fun checkModelState() {
        // Without a total value there are no example rows: then the image would be useless
        org.junit.Assert.assertNotNull("Beispielergebnis ohne Gesamtwert", stateOf().gesamt)
    }

    @Test
    fun modelsCollapsed() {
        val st = stateOf()
        val befunde = ArrayList<String>()
        capture("modelle_zu", befunde = befunde) { Column { ValuationModelsView(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), null, emptyMap(), JETZT) {} } }
        finishAccessibilityRun("BildModelleZu", listOf("modelle_zu"), befunde)
    }

    @Test
    fun modelsExpanded() {
        val st = stateOf()
        // The page's memory holds the section's "expanded" state (key as in companySectionOpenState)
        val merker = SeitenMerker().also { it.zustand("kern/modelle") { false }.value = true }
        val befunde = ArrayList<String>()
        capture("modelle_auf", befunde = befunde) { Column { ValuationModelsView(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), merker, emptyMap(), JETZT) {} } }
        finishAccessibilityRun("BildModelleAuf", listOf("modelle_auf"), befunde)
    }
    // Heading „Bewertung nach Modellen“ at font scale 2.0: same size as the other section headings, no wrapping in values
    @Test
    fun modelsCollapsedAtFontScale200() {
        val st = stateOf()
        val v = listOf(app.tryfolio.bild.Variante(app.tryfolio.data.Lang.DE, true, 2.0f), app.tryfolio.bild.Variante(app.tryfolio.data.Lang.EN, false, 2.0f))
        val befunde = ArrayList<String>()
        capture("modelle_zu_200", varianten = v, befunde = befunde) { Column { ValuationModelsView(st, "BSP", quote, profil, SeitenWaehrung("USD", emptyMap()), null, emptyMap(), JETZT) {} } }
    }
}
