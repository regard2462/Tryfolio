package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBauAbschnitte
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.data.WidgetZeile
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.AchtK
import app.tryfolio.market.Praesidialdokumente
import app.tryfolio.ui.Fmt
import app.tryfolio.widgetSector
import app.tryfolio.widgetInsiderSimulation
import app.tryfolio.widgetConvergence
import app.tryfolio.widgetPresidential
import app.tryfolio.widgetRareInsiders
import app.tryfolio.widgetSuggestion
import app.tryfolio.widgetWarningFlags
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Widgets for the sections of 0.77: convergence, rare insider purchases, insider simulator, suggested portfolio, industry,
// warning signs, presidential documents. Card construction from fixed sample data, notes without data, layout (a long name
// falls back to the symbol or is dropped instead of wrapping), targets and defaults.
class Fassung077WidgetAbschnitteInsiderTest {

    @Before fun inGerman() { I18n.lang = Lang.DE }

    private fun dayOf(iso: String) = app.tryfolio.market.Politik.dayOf(iso)

    // ------------------------------------------------------------ Convergence

    private fun convergenceCard() = listOf(
        Konvergenz.Zeile("NVDA", "Nvidia", insider = 3, kongress = 2, fonds = 900),
        Konvergenz.Zeile("MSFT", "Microsoft", insider = 0, kongress = 4, fonds = 700),
        Konvergenz.Zeile("BRK-B", "Berkshire Hathaway Class B", insider = 2, kongress = 0, fonds = 300),
    )

    @Test fun convergenceCardWithData() {
        val k = widgetConvergence(convergenceCard(), "2026-11-10", 5L)
        assertEquals("Gleichzeitige Käufe", k.titel)
        assertEquals(3, k.zeilen.size)
        // Below the name the numbers per buying group, no bar; the number of groups on the right, because the list also knows two groups
        assertEquals("3/3", k.zeilen[0].wert)
        assertEquals("Insider 3  Kongress 2  Fonds 900", k.zeilen[0].unter)
        assertEquals("2/3", k.zeilen[1].wert)
        assertEquals("Kongress 4  Fonds 700", k.zeilen[1].unter)
        assertEquals("Insider 2  Fonds 300", k.zeilen[2].unter)
        assertTrue(k.zeilen.all { it.balken.isEmpty() })
        assertTrue(k.zeilen.all { it.einzeilig })
        // Symbol as a substitute when the name does not fit
        assertEquals(listOf("NVDA", "MSFT", "BRK-B"), k.zeilen.map { it.ersatz })
        assertEquals(Fmt.dayMonthNum(dayOf("2026-11-10")).let { "90 Tage bis $it" }, k.stand)
        assertEquals("copy-kv", k.ziel)
        assertEquals("copy-kv", WidgetZiel.verify(k.ziel))
        assertEquals(5L, k.am)
    }

    @Test fun convergenceTakesAtMostEightStocks() {
        val l = (1..12).map { Konvergenz.Zeile("S$it", "Firma $it", 1, 1, 0) }
        assertEquals(8, widgetConvergence(l, "2026-11-10", 1L).zeilen.size)
    }

    @Test fun convergenceWithoutTwoGroupsShowsNothingOnRight() {
        val l = listOf(Konvergenz.Zeile("NVDA", "Nvidia", 3, 2, 900), Konvergenz.Zeile("MSFT", "Microsoft", 1, 4, 700))
        val k = widgetConvergence(l, "2026-11-10", 1L)
        assertTrue(k.zeilen.all { it.wert.isEmpty() })
        assertEquals("Insider 3  Kongress 2  Fonds 900", k.zeilen[0].unter)
    }

    @Test fun convergenceWithoutDataHasNoRowsAndNote() {
        val k = widgetConvergence(emptyList(), "2026-11-10", 3L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Gerade keine Aktie mit zwei Gruppen", k.hinweis)
        assertEquals("", k.stand)
    }

    @Test fun convergenceInEnglish() {
        I18n.lang = Lang.EN
        val k = widgetConvergence(convergenceCard(), "2026-11-10", 1L)
        assertEquals("Simultaneous buys", k.titel)
        assertEquals("Insiders 3  Congress 2  Funds 900", k.zeilen[0].unter)
        assertTrue(k.stand.startsWith("90 days to "))
    }

    @Test fun longNameFallsBackToTickerInsteadOfWrapping() {
        val k = widgetConvergence(convergenceCard(), "2026-11-10", 1L)
        val schmal = WidgetKarten.trimCard(k, 140, 240)
        // "Berkshire Hathaway Class B" does not fit on one line: the symbol is shown, never a wrap
        assertTrue(schmal.zeilen.any { it.text == "BRK-B" })
        assertTrue(schmal.zeilen.none { it.text.startsWith("Berkshire") })
        val breit = WidgetKarten.trimCard(k, 360, 300)
        assertTrue(breit.zeilen.any { it.text.startsWith("Berkshire Hathaway") })
    }

    @Test fun clampedTextKeepsValueAndShowsAtMostRows() {
        val k = WidgetKarte("T", listOf(WidgetZeile("Ein sehr langer Name einer Firma mit vielen Woertern darin", "1,8 Mio. $", klemmen = 1)))
        val z = WidgetKarten.trimCard(k, 250, 200).zeilen
        assertEquals(1, z.size)
        assertEquals("1,8 Mio. $", z[0].wert)
    }

    @Test fun rowDropsWhenNeitherNameNorTickerFits() {
        val k = WidgetKarte("T", listOf(WidgetZeile("Berkshire Hathaway Class B", "3/3", einzeilig = true, ersatz = "BRK-B Berkshire Hathaway")))
        assertEquals(0, WidgetKarten.trimCard(k, 120, 200).zeilen.size)
    }

    // ------------------------------------------------------------ Rare insider purchases

    private fun rarityFindings() = listOf(
        InsiderSeltenheit.Fund("INTC", "Intel", InsiderSeltenheit.Art.ERSTER, "2026-10-20", 1_800_000.0, "2025-03-12", false, 426),
        InsiderSeltenheit.Fund("NKE", "Nike", InsiderSeltenheit.Art.GROESSTER, "2026-11-05", 900_000.0, "2024-05-02", false, 550, faktor = 3.3),
        InsiderSeltenheit.Fund("DIS", "Disney", InsiderSeltenheit.Art.WOCHE, "2026-11-02", 600_000.0, "2024-06-20", false, 700, zahl = 5),
        InsiderSeltenheit.Fund("ZZZ", "Neu in den Daten", InsiderSeltenheit.Art.ERSTER, "2026-10-01", 600_000.0, "2025-06-01", true, 400),
    )

    @Test fun rareCardWithData() {
        val k = widgetRareInsiders(rarityFindings(), "2026-11-10", 7L)
        assertEquals("Seltene Käufe", k.titel)
        // the newest first
        assertEquals(listOf("Nike", "Walt Disney", "Intel", "Neu in den Daten"), k.zeilen.map { it.text })
        assertEquals(Fmt.compactDollar(900_000.0), k.zeilen[0].wert)
        // the same short statements as in the app
        assertEquals("Größter Kauf, ${Fmt.num(3.3, 1)}× der bisherige Rekord", k.zeilen[0].unter)
        assertEquals("5 Käufer in einer Woche", k.zeilen[1].unter)
        assertEquals("Erster Kauf seit 14 Monaten", k.zeilen[2].unter)
        assertEquals("Erster Kauf in 13 Monaten", k.zeilen[3].unter)
        // the amount is always on the right, a long name is cut off within the row instead of being replaced or wrapped
        assertTrue(k.zeilen.all { it.klemmen == 1 && it.wert.isNotBlank() && it.ersatz.isEmpty() })
        assertTrue(k.stand.startsWith("30 Tage bis "))
        assertEquals("copytrading/VORSTAENDE", k.ziel)
    }

    @Test fun rareWithoutDataHasNote() {
        val k = widgetRareInsiders(emptyList(), "", 1L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Keine seltenen Käufe", k.hinweis)
        assertEquals("", k.stand)
    }

    @Test fun rareShowsAtMostEightRows() {
        val l = (1..12).map { InsiderSeltenheit.Fund("S$it", "Firma $it", InsiderSeltenheit.Art.ERSTER, "2026-11-0${it % 9 + 1}", 600_000.0, "2025-01-01", false, 400) }
        assertEquals(8, widgetRareInsiders(l, "2026-11-10", 1L).zeilen.size)
    }

    @Test fun longNameFadesAndAmountStays() {
        val lang = InsiderSeltenheit.Fund("X", "Bluerock Private Real Estate Fund Incorporated of America", InsiderSeltenheit.Art.ERSTER, "2026-11-05", 4_820_000.0, "2025-01-01", false, 400)
        val k = widgetRareInsiders(listOf(lang) + rarityFindings(), "2026-11-10", 1L)
        val z = WidgetKarten.trimCard(k, 250, 340)
        assertEquals(k.zeilen.size, z.zeilen.size)
        assertTrue(z.zeilen.all { it.wert.isNotBlank() && !it.gestapelt })
        assertTrue(z.mitUnter)
    }

    @Test fun heightDeterminesRowCount() {
        val k = widgetRareInsiders(rarityFindings() + (1..6).map { InsiderSeltenheit.Fund("S$it", "Firma $it", InsiderSeltenheit.Art.ERSTER, "2026-10-1$it", 600_000.0, "2025-01-01", false, 400) }, "2026-11-10", 1L)
        val klein = WidgetKarten.trimCard(k, 250, 150).zeilen.size
        val gross = WidgetKarten.trimCard(k, 250, 480).zeilen.size
        assertTrue(klein < gross)
        assertEquals(8, gross)
    }

    // ------------------------------------------------------------ Insider simulator

    private fun cluster(rendite: Double = 0.079, index: Double = 0.023) = WirktDas.Cluster(
        stand = "2026-11-10", ab = "2020-01-02", halten = 60, fenster = 10, mindest = 3, cluster = 160, ausgewertet = 148,
        rendite = rendite, index = index, median = 0.03, indexMedian = 0.02, treffer = 0.61,
        schlechtester = WirktDas.Extrem("AAA", "2022-01-03", -0.4), bester = WirktDas.Extrem("BBB", "2021-01-04", 1.1),
        jahre = listOf(WirktDas.ClusterJahr(2020, 10, 0.1, 0.05, 0.6)), kurve = listOf(listOf(0.0, 0.0, 0.0), listOf(60.0, 0.079, 0.023)),
    )

    @Test fun simulatorCardWithData() {
        val k = widgetInsiderSimulation(cluster(), 9L)
        assertEquals("Insider-Cluster-Käufe", k.titel)
        assertEquals(Fmt.signedPct(7.9, 1), k.haupt)
        assertEquals("Ø nach 60 Handelstagen", k.hauptUnter)
        // the big number stays neutral, the lead over the index carries the colour
        assertEquals(app.tryfolio.data.WidgetGrafik.NEUTRAL, k.hauptTon)
        assertEquals(6, k.zeilen.size)
        assertEquals("S&P 500", k.zeilen[0].text)
        assertEquals(Fmt.signedPct(2.3, 1), k.zeilen[0].wert)
        assertEquals("Vorsprung", k.zeilen[1].text)
        assertEquals("+5,6 Pkt.", k.zeilen[1].wert)
        assertEquals(true, k.zeilen[1].hoch)
        assertEquals(Fmt.pct(61.0, 0), k.zeilen[2].wert)
        assertEquals(listOf(0.61), k.zeilen[2].balken)
        assertEquals("148", k.zeilen[3].wert)
        assertEquals("seit 2020", k.zeilen[3].unter)
        assertEquals(Fmt.signedPct(3.0, 1), k.zeilen[4].wert)
        assertEquals("AAA", k.zeilen[5].unter)
        assertEquals(false, k.zeilen[5].hoch)
        assertEquals("148 Cluster seit 2020", k.stand)
        assertEquals("copy-wd", k.ziel)
        assertEquals("copy-wd", WidgetZiel.verify(k.ziel))
    }

    @Test fun behindIndexLeadIsRedAndBigNumberNeutral() {
        val k = widgetInsiderSimulation(cluster(rendite = 0.035, index = 0.051), 1L)
        assertEquals(app.tryfolio.data.WidgetGrafik.NEUTRAL, k.hauptTon)
        assertEquals(Fmt.signedPct(3.5, 1), k.haupt)
        assertEquals("−1,6 Pkt.", k.zeilen[1].wert)
        assertEquals(false, k.zeilen[1].hoch)
    }

    @Test fun simulatorWithoutDataHasNoteWithoutNumber() {
        val k = widgetInsiderSimulation(null, 4L)
        assertEquals("", k.haupt)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Keine Rückschau", k.hinweis)
    }

    @Test fun simulatorInEnglish() {
        I18n.lang = Lang.EN
        val k = widgetInsiderSimulation(cluster(), 1L)
        assertEquals("148 clusters since 2020", k.stand)
        assertEquals("Hit rate", k.zeilen[2].text)
        assertEquals("+5.6 pts", k.zeilen[1].wert)
    }

    @Test fun simulatorShowsNumberInNarrowWidgetsToo() {
        val k = widgetInsiderSimulation(cluster(), 1L)
        val z = WidgetKarten.trimCard(k, 250, 200)
        assertTrue(z.haupt)
        assertTrue(z.zeilen.isNotEmpty())
    }

    // ------------------------------------------------------------ Proposal portfolio and sector

    private fun resultFor(symbol: String, name: String, branche: String, punkte: Double) = Aktienfinder.Ergebnis(
        Aktienfinder.Daten(symbol, name, land = "US", branche = branche), punkte, emptyMap(), Aktienfinder.Einordnung.FAIR, emptyList(), 1.0, emptyMap(),
    )

    private fun portfolioOf(): Vorschlagsdepot.Depot {
        val l = listOf(
            resultFor("MSFT", "Microsoft", "SOFTWARE", 90.0), resultFor("V", "Visa", "BANKEN", 80.0), resultFor("COST", "Costco", "EINZELHANDEL", 75.0),
            resultFor("BRK-B", "Berkshire Hathaway Class B", "HOLDINGS", 70.0), resultFor("LLY", "Eli Lilly", "PHARMA", 66.0), resultFor("PG", "Procter & Gamble", "NAHRUNG", 64.0),
        )
        val w = listOf(0.08, 0.075, 0.07, 0.065, 0.06, 0.055)
        return Vorschlagsdepot.Depot(l.mapIndexed { i, e -> Vorschlagsdepot.Eintrag(e, Vorschlagsdepot.sectorBubble(e.daten.branche)!!, w[i], null) }, l.size)
    }

    @Test fun suggestionCardWithData() {
        val d = portfolioOf()
        val k = widgetSuggestion(d, 3L)
        assertEquals("Beispielaufteilung nach festen Regeln", k.titel)
        assertEquals(6, k.zeilen.size)
        assertEquals(listOf("Microsoft", "Visa", "Costco", "Berkshire Hathaway Class B", "Eli Lilly", "Procter & Gamble"), k.zeilen.map { it.text })
        assertEquals(Fmt.pct(d.eintraege[0].gewicht * 100, 1), k.zeilen[0].wert)
        // no bar, the sector in small print below
        assertTrue(k.zeilen.all { it.balken.isEmpty() })
        assertEquals(S.vsdSectorName("TECHNOLOGIE"), k.zeilen[0].unter)
        assertEquals(S.vsdSectorName("FINANZEN"), k.zeilen[1].unter)
        // Status line with the real numbers: six securities from five sectors
        assertEquals("6 Werte  5 Sektoren", k.stand)
        assertEquals("BRK-B", k.zeilen[3].ersatz)
        assertEquals("aktienfinder", k.ziel)
        assertEquals("aktienfinder", WidgetZiel.verify(k.ziel))
    }

    @Test fun suggestionWithoutCacheShowsNoteInsteadOfLoading() {
        val k = widgetSuggestion(null, 0L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Aktienfinder nicht geladen", k.hinweis)
        assertEquals("", k.stand)
        assertEquals(0L, k.am)
    }

    @Test fun suggestionWithLoadedFinderAndNoPositionsHasOtherNote() {
        val k = widgetSuggestion(Vorschlagsdepot.Depot(emptyList(), 0), 2L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Keine Aktie erfüllt die Bedingungen", k.hinweis)
    }

    private fun softwareStockFixtures() = listOf(
        resultFor("MSFT", "Microsoft", "SOFTWARE", 84.0), resultFor("ADBE", "Adobe", "SOFTWARE", 78.0), resultFor("ORCL", "Oracle", "SOFTWARE", 74.0),
        resultFor("CRM", "Salesforce", "SOFTWARE", 70.0), resultFor("INTU", "Intuit", "SOFTWARE", 66.0), resultFor("NOW", "ServiceNow", "SOFTWARE", 60.0),
    ) + (1..5).map { resultFor("B$it", "Bank $it", "BANKEN", 50.0 + it) } + listOf(resultFor("X1", "Einzelfirma", "BERGBAU", 99.0))

    @Test fun industryCardShowsBestStocksOfSelectedIndustry() {
        val k = widgetSector(softwareStockFixtures(), "SOFTWARE", 6L)
        assertEquals(S.industryName("SOFTWARE"), k.titel)
        assertEquals(listOf("Microsoft", "Adobe", "Oracle", "Salesforce", "Intuit", "ServiceNow"), k.zeilen.map { it.text })
        assertEquals("84", k.zeilen[0].wert)
        assertEquals(listOf(0.84), k.zeilen[0].balken)
        assertEquals("6 Werte", k.stand)
        assertTrue(k.zeilen.all { it.einzeilig })
        assertEquals("aktienfinder", k.ziel)
    }

    @Test fun industryWithoutChoiceShowsStrongest() {
        val k = widgetSector(softwareStockFixtures(), null, 1L)
        assertEquals(S.industryName("SOFTWARE"), k.titel)
        assertEquals("Microsoft", k.zeilen[0].text)
    }

    @Test fun industryWithTooFewStocksOrNoFinderHasNote() {
        val klein = widgetSector(softwareStockFixtures(), "BERGBAU", 1L)
        assertTrue(klein.zeilen.isEmpty())
        assertEquals("Zu wenige Werte in der Branche", klein.hinweis)
        assertEquals(S.industryName("BERGBAU"), klein.titel)
        val ohne = widgetSector(null, "SOFTWARE", 0L)
        assertTrue(ohne.zeilen.isEmpty())
        assertEquals("Aktienfinder nicht geladen", ohne.hinweis)
        assertEquals(0L, ohne.am)
    }

    @Test fun industryInEnglish() {
        I18n.lang = Lang.EN
        val k = widgetSector(softwareStockFixtures(), "SOFTWARE", 1L)
        assertEquals(S.fbrSecurities(6), k.stand)
        assertEquals("Internet & software", k.titel)
    }

    // ------------------------------------------------------------ Warning signs

    private fun contagionWarnings() = listOf(
        AchtK.Warnzeichen(AchtK.Art.FUEHRUNG, "2026-09-14", AchtK.Rolle.CEO, "0001-26-000001", "a.htm"),
        AchtK.Warnzeichen(AchtK.Art.PRUEFER, "2026-03-02", AchtK.Rolle.KEINE, "0001-26-000002", "b.htm"),
    )

    @Test fun warningSignCardWithData() {
        val k = widgetWarningFlags("TSLA", contagionWarnings(), "Stand 10:00", 8L)
        assertEquals("Warnzeichen  TSLA", k.titel)
        assertEquals("2", k.haupt)
        assertEquals("Warnzeichen, 24 Monate", k.hauptUnter)
        assertEquals(app.tryfolio.data.WidgetGrafik.GELB, k.hauptTon)
        // the newest with date
        assertEquals(1, k.zeilen.size)
        assertEquals("Abgang des CEO", k.zeilen[0].text)
        assertEquals(Fmt.date(dayOf("2026-09-14")), k.zeilen[0].wert)
        assertEquals("instrument/TSLA", k.ziel)
        assertEquals("instrument/TSLA", WidgetZiel.verify(k.ziel))
    }

    @Test fun severeWarningSignColorsNumberRed() {
        val l = contagionWarnings() + AchtK.Warnzeichen(AchtK.Art.KORREKTUR, "2026-01-05", AchtK.Rolle.KEINE, "0001-26-000003", "c.htm")
        val k = widgetWarningFlags("TSLA", l, "", 1L)
        assertEquals("3", k.haupt)
        assertEquals(app.tryfolio.data.WidgetGrafik.ROT, k.hauptTon)
        // the newest remains the one from September
        assertEquals("Abgang des CEO", k.zeilen[0].text)
        val juengstSchwer = widgetWarningFlags("TSLA", listOf(AchtK.Warnzeichen(AchtK.Art.INSOLVENZ, "2026-10-01", AchtK.Rolle.KEINE, "x", "d.htm")), "", 1L)
        assertEquals(false, juengstSchwer.zeilen[0].hoch)
    }

    @Test fun calmRowWithoutWarningSign() {
        val k = widgetWarningFlags("AAPL", emptyList(), "Stand 10:00", 2L)
        assertEquals("", k.haupt)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Keine Warnzeichen", k.hinweis)
        val z = WidgetKarten.trimCard(k, 200, 150)
        assertEquals("Keine Warnzeichen", z.hinweis)
    }

    @Test fun warningSignNotesWithoutNumber() {
        val k = WidgetKartenBauAbschnitte.warningFlagsNoteCard("SAP.DE", S.widgetWarnNurUs, 1L)
        assertEquals("Warnzeichen  SAP", k.titel)
        assertEquals("Nur US-Aktien", k.hinweis)
        assertEquals("", k.haupt)
        assertEquals("Kontaktadresse unter Zugänge fehlt", S.widgetWarnOhneKennung)
    }

    @Test fun warningSignsInEnglish() {
        I18n.lang = Lang.EN
        val k = widgetWarningFlags("TSLA", contagionWarnings(), "", 1L)
        assertEquals("Warning signs  TSLA", k.titel)
        assertEquals("CEO leaves", k.zeilen[0].text)
        assertEquals("No warning signs", widgetWarningFlags("TSLA", emptyList(), "", 1L).hinweis)
    }

    // ------------------------------------------------------------ Presidential documents

    private fun presidentialDocumentFixtures() = listOf(
        Praesidialdokumente.Dokument("2026-1", "2026-10-21", Praesidialdokumente.Art.MEMORANDUM, "Memorandum on Federal Hiring", "https://www.federalregister.gov/d/1"),
        Praesidialdokumente.Dokument("2026-4", "2026-11-04", Praesidialdokumente.Art.ERLASS, "Adjusting Imports of Steel into the United States", "https://www.federalregister.gov/d/4"),
        Praesidialdokumente.Dokument("2026-2", "2026-10-29", Praesidialdokumente.Art.PROKLAMATION, "National Day", "https://www.federalregister.gov/d/2"),
        Praesidialdokumente.Dokument("2026-0", "2026-09-01", Praesidialdokumente.Art.ERLASS, "Alt", "https://www.federalregister.gov/d/0"),
    )

    @Test fun presidentialCardShowsThreeLatest() {
        val k = widgetPresidential(presidentialDocumentFixtures(), "Stand 10:00", 5L)
        assertEquals("Präsidialdokumente", k.titel)
        assertEquals(listOf("Adjusting Imports of Steel into the United States", "National Day", "Memorandum on Federal Hiring", "Alt"), k.zeilen.map { it.text })
        // date and type in small print below, nothing on the right
        assertEquals(Fmt.dayMonthNum(dayOf("2026-11-04")) + "  Executive Order", k.zeilen[0].unter)
        assertEquals(Fmt.dayMonthNum(dayOf("2026-10-29")) + "  Proklamation", k.zeilen[1].unter)
        assertTrue(k.zeilen.all { it.wert.isEmpty() && it.klemmen == 2 && it.ersatz.isEmpty() })
        assertEquals("Stand 10:00", k.stand)
        assertEquals("copytrading/POLITIK/REGIERUNG", k.ziel)
        assertEquals(k.ziel, WidgetZiel.verify(k.ziel))
    }

    @Test fun longTitleStaysAndNoFallbackText() {
        val k = widgetPresidential(presidentialDocumentFixtures(), "", 1L)
        val z = WidgetKarten.trimCard(k, 250, 340)
        assertEquals(4, z.zeilen.size)
        assertEquals("Adjusting Imports of Steel into the United States", z.zeilen[0].text)
        assertTrue(z.zeilen.none { it.text.contains("…") })
        assertTrue(z.mitUnter)
    }

    @Test fun heightDeterminesDocumentCount() {
        val viele = (1..12).map { Praesidialdokumente.Dokument("n$it", "2026-10-${10 + it}", Praesidialdokumente.Art.PROKLAMATION, "Proclamation number $it of the year", "https://www.federalregister.gov/d/$it") }
        val k = widgetPresidential(viele, "", 1L)
        assertEquals(8, k.zeilen.size)
        assertTrue(WidgetKarten.trimCard(k, 250, 160).zeilen.size < WidgetKarten.trimCard(k, 250, 480).zeilen.size)
    }

    @Test fun presidentialWithoutDataHasNote() {
        val k = widgetPresidential(emptyList(), "Stand 10:00", 1L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("Keine Dokumente", k.hinweis)
        assertEquals("", k.stand)
    }

    // ------------------------------------------------------------ Types, targets, defaults

    @Test fun kindsAreAddableWithTitleAndTarget() {
        for (a in WidgetKarten.ARTEN_ABSCHNITTE) {
            assertTrue(a in WidgetKarten.ARTEN)
            assertTrue(a in WidgetKarten.ANLEGBAR)
            assertTrue(WidgetKarten.titleOf(a), WidgetKarten.titleOf(a).isNotBlank() && WidgetKarten.titleOf(a) != a)
            assertNotNull(a, WidgetKarten.targetOf(a).takeIf { it.isNotBlank() })
        }
        assertEquals(WidgetKarten.ARTEN.size, WidgetKarten.ARTEN.toSet().size)
        assertEquals("Gleichzeitige Käufe", WidgetKarten.titleOf(WidgetKarten.KONVERGENZ))
        assertEquals("Seltene Käufe", WidgetKarten.titleOf(WidgetKarten.INSIDERSELTEN))
        assertEquals("Beispielaufteilung nach festen Regeln", WidgetKarten.titleOf(WidgetKarten.VORSCHLAG))
        assertEquals("Präsidialdokumente", WidgetKarten.titleOf(WidgetKarten.PRAESIDIAL))
        // Targets the app accepts from outside
        assertEquals("copytrading/VORSTAENDE", WidgetKarten.targetOf(WidgetKarten.INSIDERSELTEN))
        for (a in listOf(WidgetKarten.KONVERGENZ, WidgetKarten.INSIDERSELTEN, WidgetKarten.INSIDERSIM, WidgetKarten.VORSCHLAG, WidgetKarten.BRANCHE, WidgetKarten.PRAESIDIAL)) {
            assertEquals(a, WidgetKarten.targetOf(a), WidgetZiel.verify(WidgetKarten.targetOf(a)))
        }
    }

    @Test fun longPressCreatesWidgetsWithChosenSpot() {
        assertEquals(WidgetKarten.KONVERGENZ, WidgetVorgabe.convergenceCard().art)
        assertEquals(WidgetKarten.INSIDERSELTEN, WidgetVorgabe.rareInsiderDefault().art)
        assertEquals(WidgetKarten.INSIDERSIM, WidgetVorgabe.insiderSimulatorDefault().art)
        assertEquals(WidgetKarten.VORSCHLAG, WidgetVorgabe.modelPortfolioDefault().art)
        assertEquals(WidgetKarten.PRAESIDIAL, WidgetVorgabe.presidentialCard().art)
        assertTrue(WidgetVorgabe.convergenceCard().einstellung.isEmpty())
        // Industry and warning signs carry their choice as a variant
        val b = WidgetVorgabe.sectorOf("OEL_GAS")!!
        assertEquals(WidgetKarten.BRANCHE, b.art)
        assertEquals("OEL_GAS", b.einstellung[WidgetVorgabe.VARIANTE])
        assertNull(WidgetVorgabe.sectorOf(FinderBranchen.SAMMEL))
        assertNull(WidgetVorgabe.sectorOf("kleinschrift"))
        val w = WidgetVorgabe.warningFlagsCard("BRK-B")!!
        assertEquals("BRK-B", w.einstellung[WidgetVorgabe.VARIANTE])
        assertNull(WidgetVorgabe.warningFlagsCard(""))
        assertNull(WidgetVorgabe.warningFlagsCard("a b"))
        assertEquals("branche:OEL_GAS", WidgetVorgabe.cardKeys(WidgetKarten.BRANCHE, "OEL_GAS"))
        assertEquals("warnzeichen:BRK-B", WidgetVorgabe.cardKeys(WidgetKarten.WARNZEICHEN, "BRK-B"))
        assertEquals("konvergenz", WidgetVorgabe.cardKeys(WidgetKarten.KONVERGENZ, "x"))
        assertEquals("branche", WidgetVorgabe.kindFor("branche:OEL_GAS"))
    }

    @Test fun cardSurvivesSavingWithFallback() {
        val json = Json { ignoreUnknownKeys = true }
        val k = widgetConvergence(convergenceCard(), "2026-11-10", 1L)
        val zurueck = json.decodeFromString(WidgetKarte.serializer(), json.encodeToString(WidgetKarte.serializer(), k))
        assertEquals(k, zurueck)
        assertEquals("NVDA", zurueck.zeilen[0].ersatz)
        // a stored card without the field remains readable
        val alt = json.decodeFromString(WidgetKarte.serializer(), """{"titel":"T","zeilen":[{"text":"A","wert":"1","einzeilig":true}]}""")
        assertFalse(alt.zeilen[0].ersatz.isNotEmpty())
    }
}
