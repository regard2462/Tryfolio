package app.tryfolio.engine

import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetGrafik
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.Fruehwarnung.Ampel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Long press on categories and the bubble risk widget (0.77): mapping of bar -> type and default, bubble level in the
// widget model, selection of dates, layout with main statement and graphic.
class Fassung077LangdruckBlasenWidgetTest {

    @Test fun marketTabsToKinds() {
        assertEquals(WidgetKarten.LAGE, WidgetVorgabe.marketsDefault("LAGE")!!.art)
        assertEquals(WidgetKarten.TRENDS, WidgetVorgabe.marketsDefault("TRENDS")!!.art)
        assertEquals(WidgetKarten.BEWEGUNGEN, WidgetVorgabe.marketsDefault("BEWEGUNGEN")!!.art)
        assertEquals(WidgetKarten.STIMMUNG, WidgetVorgabe.marketsDefault("STIMMUNG")!!.art)
        assertEquals(WidgetKarten.AUSBLICK, WidgetVorgabe.marketsDefault("AUSBLICK")!!.art)
        assertEquals(WidgetKarten.GLOBUS, WidgetVorgabe.marketsDefault("GLOBUS")!!.art)
        assertEquals("MARKT", WidgetVorgabe.marketsDefault("HEATMAP")!!.einstellung["heatmapQuelle"])
        assertNull(WidgetVorgabe.marketsDefault("unbekannt"))
    }

    @Test fun sectionsToKinds() {
        assertEquals(WidgetKarten.DURCHBRUECHE, WidgetVorgabe.sectionOf("durchbrueche")!!.art)
        assertEquals(WidgetKarten.FRUEHWARNUNG, WidgetVorgabe.sectionOf("fruehwarnung")!!.art)
        assertEquals(WidgetKarten.MARKTPHASE, WidgetVorgabe.sectionOf("marktphase")!!.art)
        assertEquals(WidgetKarten.BLASEN, WidgetVorgabe.sectionOf("blasen")!!.art)
    }

    @Test fun copyTradingTabsWithDefault() {
        fun v(r: String, t: String? = null) = WidgetVorgabe.copytrading(r, t).let { assertEquals(WidgetKarten.COPYTRADING, it.art); it.einstellung[WidgetVorgabe.VARIANTE] }
        assertEquals(WidgetVorgabe.COPY_POLITIK, v("POLITIK"))
        assertEquals(WidgetVorgabe.COPY_POLITIK, v("POLITIK", "KONGRESS"))
        assertEquals(WidgetVorgabe.COPY_SENAT, v("POLITIK", "SENAT"))
        assertEquals(WidgetVorgabe.COPY_REGIERUNG, v("POLITIK", "REGIERUNG"))
        assertEquals(WidgetVorgabe.COPY_VORSTAENDE, v("VORSTAENDE"))
        assertEquals(WidgetVorgabe.COPY_INVESTOREN, v("INVESTOREN"))
        assertEquals(WidgetVorgabe.COPY_STRATEGIEN, v("STRATEGIEN"))
        assertEquals(WidgetVorgabe.COPY_GEFOLGT, v("GEFOLGT"))
    }

    @Test fun newsTabsWithDefault() {
        assertEquals(WidgetDaten.NEWS_WICHTIG, WidgetVorgabe.news("WICHTIG").einstellung["news"])
        assertEquals(WidgetDaten.NEWS_ALLE, WidgetVorgabe.news("ALLE").einstellung["news"])
        assertEquals(WidgetDaten.NEWS_GEMERKT, WidgetVorgabe.news("GEMERKT").einstellung["news"])
        assertEquals("anbieter:TRUMP", WidgetVorgabe.news("TRUMP").einstellung["news"])
        assertEquals(WidgetDaten.newsFeed("abc"), WidgetVorgabe.news(null, "abc").einstellung["news"])
        assertEquals(WidgetKarten.NEWS, WidgetVorgabe.news("YAHOO").art)
    }

    @Test fun ordersPredictionStockFinderDates() {
        assertEquals(WidgetVorgabe.ORDERS_ORDERS, WidgetVorgabe.orders(0).einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetVorgabe.ORDERS_PLAENE, WidgetVorgabe.orders(1).einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.ORDERS, WidgetVorgabe.orders(1).art)
        for (r in listOf("POLYMARKET", "KALSHI", "GROSS", "WETTEN")) {
            val v = WidgetVorgabe.forecastOf(r)
            assertEquals(WidgetKarten.PROGNOSE, v.art)
            assertEquals(r.lowercase(), v.einstellung[WidgetVorgabe.VARIANTE])
        }
        assertEquals("SP500", WidgetVorgabe.stockFinderCard("SP500").einstellung[WidgetVorgabe.VARIANTE])
        assertEquals("ESTX50", WidgetVorgabe.stockFinderCard("ESTX50").einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.AKTIENFINDER, WidgetVorgabe.stockFinderCard("DAX").art)
        for (t in WidgetVorgabe.TERMINE) {
            assertEquals(WidgetKarten.TERMINE, WidgetVorgabe.eventsOf(t).art)
            assertEquals(t, WidgetVorgabe.eventsOf(t).einstellung[WidgetVorgabe.VARIANTE])
        }
    }

    @Test fun heatmapAndWatchlist() {
        val h = WidgetVorgabe.heatmapFor("SP500", 2)
        assertEquals(WidgetKarten.HEATMAP, h.art)
        assertEquals("SP500", h.einstellung["heatmapQuelle"])
        assertEquals("2", h.einstellung["heatmapZeit"])
        val w = WidgetVorgabe.watchlistDefault("Tech", listOf("AAPL", "MSFT", "AAPL"))
        assertEquals(WidgetKarten.WERTE, w.art)
        assertEquals("liste", w.einstellung["quelle"])
        assertEquals("AAPL,MSFT", w.einstellung["liste"])
        assertEquals("Tech", w.einstellung["name"])
    }

    @Test fun toolsToKinds() {
        assertEquals(WidgetKarten.PERFORMANCE, WidgetVorgabe.toolDefault("PERFORMANCE")!!.art)
        assertEquals(WidgetKarten.DEPOTCHECK, WidgetVorgabe.toolDefault("CHECK")!!.art)
        assertEquals(WidgetKarten.STREUUNG, WidgetVorgabe.toolDefault("DIVERSIFICATION")!!.art)
        assertEquals(WidgetKarten.UMSCHICHTEN, WidgetVorgabe.toolDefault("REBALANCE")!!.art)
        assertEquals(WidgetKarten.CRASHTEST, WidgetVorgabe.toolDefault("CRASH")!!.art)
        assertEquals(WidgetKarten.DIVIDENDEN, WidgetVorgabe.toolDefault("DIVIDENDS")!!.art)
        assertEquals(WidgetVorgabe.ORDERS_PLAENE, WidgetVorgabe.toolDefault("SPARPLAN")!!.einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.AKTIENFINDER, WidgetVorgabe.toolDefault("FINDER")!!.art)
        // Calculator and scenarios have no widget
        assertNull(WidgetVorgabe.toolDefault("WEALTH"))
        assertNull(WidgetVorgabe.toolDefault("WITHDRAWAL"))
        assertNull(WidgetVorgabe.toolDefault("SCENARIO"))
        assertEquals(WidgetKarten.DEPOT, WidgetVorgabe.portfolioHistoryDefault().art)
        assertEquals(WidgetDaten.ZEIT_JAHR, WidgetVorgabe.portfolioHistoryDefault().einstellung["zeitraum"])
    }

    @Test fun variantsOnlyForKnownKinds() {
        assertNull(WidgetVorgabe.validated(WidgetKarten.COPYTRADING, "unsinn"))
        assertNull(WidgetVorgabe.validated(WidgetKarten.BLASEN, "politik"))
        assertEquals("orders:plaene", WidgetVorgabe.cardKeys(WidgetKarten.ORDERS, "plaene"))
        assertEquals("orders", WidgetVorgabe.cardKeys(WidgetKarten.ORDERS, null))
        assertEquals("aktienfinder:DAX", WidgetVorgabe.cardKeys(WidgetKarten.AKTIENFINDER, "DAX"))
        assertEquals("aktienfinder", WidgetVorgabe.cardKeys(WidgetKarten.AKTIENFINDER, "kein universum"))
        assertEquals(WidgetKarten.ORDERS, WidgetVorgabe.kindFor("orders:plaene"))
        assertEquals("plaene", WidgetVorgabe.widgetVariant("orders:plaene"))
        assertNull(WidgetVorgabe.widgetVariant("orders"))
    }

    @Test fun allNewKindsAreAddableWithTargetAndTitle() {
        for (art in WidgetKarten.NEUE_ARTEN) {
            assertTrue(art in WidgetKarten.ANLEGBAR)
            assertTrue(art in WidgetKarten.ARTEN)
            val ziel = WidgetKarten.targetOf(art)
            assertTrue("Ziel $art", ziel.isNotBlank())
            assertNotNull("Ziel erlaubt $art", WidgetZiel.verify(ziel))
            assertTrue(WidgetKarten.titleOf(art).isNotBlank())
        }
        assertEquals("maerkte/ausblick/blasen", WidgetKarten.targetOf(WidgetKarten.BLASEN))
        for (t in listOf("discover/ipos", "discover/earnings", "discover/economy", "discover/dividends")) assertNotNull(WidgetZiel.verify(t))
        assertTrue(WidgetKarten.DEPOT in WidgetKarten.ANLEGBAR && WidgetKarten.DIVIDENDEN in WidgetKarten.ANLEGBAR)
    }

    // ------------------------------------------------------------ Bubble risk

    private fun indicatorFixture(k: String, w: Double, a: Ampel) = Blasen.Indikator(k, w, a)

    @Test fun bubbleLevelInWidgetModel() {
        val gering = listOf(indicatorFixture(Blasen.CAPE, 20.0, Ampel.GRUEN), indicatorFixture(Blasen.KGV, 15.0, Ampel.GRUEN), indicatorFixture(Blasen.TREND, 2.0, Ampel.GRUEN), indicatorFixture(Blasen.BREITE, 1.0, Ampel.GRUEN))
        val erhoeht = listOf(indicatorFixture(Blasen.CAPE, 38.0, Ampel.ROT), indicatorFixture(Blasen.KGV, 22.0, Ampel.GELB), indicatorFixture(Blasen.TREND, 2.0, Ampel.GRUEN), indicatorFixture(Blasen.BREITE, 1.0, Ampel.GRUEN))
        val hoch = listOf(indicatorFixture(Blasen.CAPE, 38.0, Ampel.ROT), indicatorFixture(Blasen.KGV, 30.0, Ampel.ROT), indicatorFixture(Blasen.TREND, 20.0, Ampel.ROT), indicatorFixture(Blasen.BREITE, 1.0, Ampel.GRUEN))
        for ((liste, stufe) in listOf(gering to Blasen.Stufe.GERING, erhoeht to Blasen.Stufe.ERHOEHT, hoch to Blasen.Stufe.HOCH)) {
            assertEquals(stufe, Blasen.overallOf(liste))
            val z = Blasen.tallyOf(liste)
            val k = WidgetKartenBau.bubbleSituation(
                stufe.ordinal, z.rot, z.gesamt, Blasen.shareOf(liste)!!,
                Blasen.strongestIndicators(liste, 3).map { WidgetKartenBau.Anzeichen(it.schluessel, it.wert.toString(), it.ampel == Ampel.ROT) },
                Blasen.GRENZE_ERHOEHT, Blasen.GRENZE_HOCH, "", 1L,
            )
            val farbe = listOf(WidgetGrafik.GRUEN, WidgetGrafik.GELB, WidgetGrafik.ROT)[stufe.ordinal]
            assertEquals(farbe, k.hauptTon)
            assertTrue(k.haupt.isNotBlank())
            assertEquals(WidgetGrafik.TACHO, k.grafik!!.art)
            assertEquals(3, k.grafik!!.ton.size)
            assertEquals(1.0, k.grafik!!.werte.sum(), 1e-9)
            assertEquals(Blasen.shareOf(liste)!!, k.grafik!!.marke, 1e-9)
            assertEquals("maerkte/ausblick/blasen", k.ziel)
        }
    }

    @Test fun bubbleShareAndPointerLieWithinLevel() {
        // The pointer sits in the section of the level: share against the thresholds
        val hoch = listOf(indicatorFixture(Blasen.CAPE, 38.0, Ampel.ROT), indicatorFixture(Blasen.KGV, 30.0, Ampel.ROT), indicatorFixture(Blasen.TREND, 20.0, Ampel.ROT))
        assertTrue(Blasen.shareOf(hoch)!! >= Blasen.GRENZE_HOCH)
        assertNull(Blasen.shareOf(hoch.take(2)))
        assertNull(Blasen.overallOf(hoch.take(2)))
    }

    @Test fun strongestSignsRedBeforeYellowByDistance() {
        val liste = listOf(
            indicatorFixture(Blasen.CAPE, 33.0, Ampel.ROT), indicatorFixture(Blasen.KGV, 22.0, Ampel.GELB), indicatorFixture(Blasen.BUFFETT, 200.0, Ampel.ROT),
            indicatorFixture(Blasen.TREND, 3.0, Ampel.GRUEN), indicatorFixture(Blasen.MARGIN, 50.0, Ampel.ROT), indicatorFixture(Blasen.PRAEMIE, 3.0, Ampel.GRUEN),
        )
        val st = Blasen.strongestIndicators(liste, 3).map { it.schluessel }
        // Buffett 200/150 = 1.33, margin 50/40 = 1.25, CAPE 33/30 = 1.1
        assertEquals(listOf(Blasen.BUFFETT, Blasen.MARGIN, Blasen.CAPE), st)
        // Fewer than three red: yellow fills up
        val zwei = listOf(indicatorFixture(Blasen.CAPE, 33.0, Ampel.ROT), indicatorFixture(Blasen.KGV, 22.0, Ampel.GELB), indicatorFixture(Blasen.TREND, 3.0, Ampel.GRUEN))
        assertEquals(listOf(Blasen.CAPE, Blasen.KGV), Blasen.strongestIndicators(zwei, 3).map { it.schluessel })
        // Neither red nor yellow: nothing
        assertTrue(Blasen.strongestIndicators(listOf(indicatorFixture(Blasen.CAPE, 15.0, Ampel.GRUEN), indicatorFixture(Blasen.KGV, 14.0, Ampel.GRUEN), indicatorFixture(Blasen.TREND, 1.0, Ampel.GRUEN)), 3).isEmpty())
    }

    // ------------------------------------------------------------ Dates

    @Test fun nextEventsOwnFirstOnSameDay() {
        val l = listOf(
            WidgetKartenBau.Termin("F", "6", "", false, 106), WidgetKartenBau.Termin("A", "1", "", false, 101),
            WidgetKartenBau.Termin("B", "1", "", true, 101), WidgetKartenBau.Termin("C", "2", "", false, 102),
            WidgetKartenBau.Termin("D", "3", "", false, 103), WidgetKartenBau.Termin("E", "5", "", true, 105),
        )
        val k = WidgetKartenBau.eventsOf(WidgetVorgabe.TERMIN_DIVIDENDEN, l, "", 1L)
        assertEquals(listOf("B", "A", "C", "D", "E", "F"), k.zeilen.map { it.text })
        assertEquals(true, k.zeilen[0].hoch)
        assertNull(k.zeilen[1].hoch)
        assertEquals("discover/dividends", k.ziel)
        assertEquals("discover/ipos", WidgetKartenBau.eventsOf(WidgetVorgabe.TERMIN_IPO, emptyList(), "", 1L).ziel)
        assertEquals("discover/economy", WidgetKartenBau.eventsOf(WidgetVorgabe.TERMIN_WIRTSCHAFT, emptyList(), "", 1L).ziel)
        assertEquals("discover/earnings", WidgetKartenBau.eventsOf(WidgetVorgabe.TERMIN_QUARTALE, emptyList(), "", 1L).ziel)
    }

    // ------------------------------------------------------------ Layout with main statement and graphic

    private fun bubbleCard() = WidgetKartenBau.bubbleSituation(
        1, 4, 12, 0.5,
        listOf(WidgetKartenBau.Anzeichen("Shiller-KGV", "38,2", true), WidgetKartenBau.Anzeichen("Buffett-Indikator", "189 %", true), WidgetKartenBau.Anzeichen("Konzentration", "36 %", true)),
        Blasen.GRENZE_ERHOEHT, Blasen.GRENZE_HOCH, "Stand 12:30", 1L,
    )

    @Test fun largeLayoutWithMainGraphicAndThreeRows() {
        val z = app.tryfolio.data.WidgetKarten.trimCard(bubbleCard(), 222, 290)
        assertTrue(z.haupt)
        assertTrue(z.grafikHoehe > 0)
        assertEquals(3, z.zeilen.size)
    }

    @Test fun smallLayoutShowsMainWithoutGraphicWhenNothingElseFits() {
        val z = app.tryfolio.data.WidgetKarten.trimCard(bubbleCard(), 146, 146)
        assertTrue(z.haupt)
        assertEquals(0, z.grafikHoehe)
        // Nothing is cut off: what is shown fits
        assertTrue(z.zeilen.size <= 1)
        assertFalse(z.hinweis.isNotBlank() && z.haupt)
    }

    @Test fun layoutWithoutMainWhenItDoesNotFit() {
        val k = bubbleCard().copy(haupt = "Ein sehr langes Wort wie Hauptaussagenzusammenfassung")
        val z = app.tryfolio.data.WidgetKarten.trimCard(k, 110, 200)
        assertFalse(z.haupt)
        assertEquals(0, z.grafikHoehe)
    }

    @Test fun orderVariantsShowOnlyTheirKind() {
        val o = listOf(WidgetKartenBau.Auftrag("SAP", "SAP", "Kauf", "230"))
        val p = listOf(WidgetKartenBau.Plan("MSCI", "100", 5L, "01.12."))
        assertEquals(2, WidgetKartenBau.orders(o, p, "", 0L).zeilen.size)
        assertEquals(1, WidgetKartenBau.orders(o, p, "", 0L, WidgetVorgabe.ORDERS_ORDERS).zeilen.size)
        assertEquals("MSCI", WidgetKartenBau.orders(o, p, "", 0L, WidgetVorgabe.ORDERS_PLAENE).zeilen.single().text)
        assertEquals("plans", WidgetKartenBau.orders(o, p, "", 0L, WidgetVorgabe.ORDERS_PLAENE).ziel)
    }

    @Test fun rebalanceAndCrashTestSetup() {
        val u = WidgetKartenBau.rebalanceCard(listOf(WidgetKartenBau.Abweichung("Aktien", 70.0, 60.0), WidgetKartenBau.Abweichung("Anleihen", 20.0, 30.0)), 1L)
        // too much in stocks: minus and red; too few bonds: plus and green
        assertEquals(false, u.zeilen.first { it.text == "Aktien" }.hoch)
        assertEquals(true, u.zeilen.first { it.text == "Anleihen" }.hoch)
        val c = WidgetKartenBau.crashTestCard(listOf(WidgetKartenBau.Krise("A", -0.2), WidgetKartenBau.Krise("B", -0.4)), 1L)
        assertEquals(WidgetGrafik.ROT, c.hauptTon)
        assertEquals(1, c.zeilen.size)
        assertEquals("A", c.zeilen[0].text)
    }
}
