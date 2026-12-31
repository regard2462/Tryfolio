package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.market.Catalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// task B28 part 2: errors from the check of the findings on interconnections, copy trading and export.
class Fassung084B28bTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val katalog: Catalog.Data by lazy {
        json.decodeFromString(Catalog.Data.serializer(), NetzTestHilfe.asset("katalog.json").readText(Charsets.UTF_8))
    }

    // ------------------------------------------------------------ C1

    @Test
    fun c1ReportedHoldingsOfSamePersonAndStockAreSummed() {
        val b = listOf(
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 3_000_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "QQQ", 3_000_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 175_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 32_500.5),
        )
        val spy = CopyUebersicht.copyPositions(emptyList(), b).first { it.symbol == "SPY" }
        assertEquals(3_207_501.5, spy.wert, 1e-6)
        assertEquals(1, spy.personen)
        assertEquals(3_207_501.5, spy.halter.single().wert, 1e-6)
    }

    @Test
    fun c1ReportedHoldingReplacesTradeValueInsteadOfAdding() {
        val g = CopyUebersicht.Geschaeft("r:vance", "JD Vance", "SPY", true, 1_000_000L, 500.0)
        val b = listOf(
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 1_000.0),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 2_000.0),
        )
        assertEquals(3_000.0, CopyUebersicht.copyPositions(listOf(g), b).first().wert, 1e-6)
    }

    // ------------------------------------------------------------ V1

    @Test
    fun v1EtfBaseEdgeCarriesNoCapitalShare() {
        val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
        val etf = EtfRueckwaerts.Daten("2026-11-01", 10, mapOf("TESTX" to listOf(EtfRueckwaerts.Treffer("SPYX", "Beispiel-ETF", 6.8))))
        val erg = NetzBasis.supplement(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, etf, emptyList())
        assertEquals(NetzBasis.Status.BASIS, erg.status)
        val kante = erg.graph.edgesOf(firma.id).single { it.rolle == "ETF" }
        assertNull("ETF-Gewicht ist kein Kapitalanteil", kante.umfang)
        assertTrue(erg.graph.edgesOf(firma.id).none { it.umfang?.bezug == Netz.Bezug.KAPITAL })
    }

    // ------------------------------------------------------------ E2

    private fun candlesWithAlternatingReturn(n: Int): List<app.tryfolio.data.Candle> {
        var k = 100.0
        return (0 until n).map { i ->
            if (i > 0) k *= if (i % 2 == 0) 1.02 else 0.98
            app.tryfolio.data.Candle(i * 86_400_000L, k, k, k, k)
        }
    }

    @Test
    fun e2ExportVolatilityUses365ForCryptoAnd252ForEtf() {
        val kerzen = candlesWithAlternatingReturn(80)
        val etf = ExportRechnung.volatilityPercent(kerzen, krypto = false)!!
        val krypto = ExportRechnung.volatilityPercent(kerzen, krypto = true)!!
        assertEquals(krypto / etf, Math.sqrt(365.0 / 252.0), 1e-9)
        assertTrue(krypto > etf)
        assertNull(ExportRechnung.volatilityPercent(candlesWithAlternatingReturn(20), krypto = true))
    }

    // ------------------------------------------------------------ V2

    @Test
    fun v2IndexAndIndustryAreNoStake() {
        val st = katalog.aktien.first { it.x.isNotEmpty() && it.i.isNotBlank() }
        val firma = Netz.Knoten(st.s, Netz.Typ.FIRMA, st.n, symbole = listOf(st.s))
        val etf = EtfRueckwaerts.Daten("2026-11-01", 10, mapOf(st.s.uppercase() to listOf(EtfRueckwaerts.Treffer("SPYX", "Beispiel-ETF", 3.0))))
        val erg = NetzBasis.supplement(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, etf, emptyList())
        assertEquals(NetzBasis.Status.BASIS, erg.status)
        val kap = erg.graph.capitalEdges(firma.id)
        assertTrue("Index oder Branche vorhanden", kap.any { NetzBasis.isMembership(it) })
        val echte = NetzBasis.withoutMemberships(kap)
        assertEquals(listOf("ETF"), echte.map { it.rolle })
        for (deutsch in listOf(true, false)) {
            val t = app.tryfolio.i18n.NetzTexte.text(deutsch, "zugehoerig")
            assertTrue(t.isNotBlank() && t != "zugehoerig")
        }
    }

    // ------------------------------------------------------------ V4

    @Test
    fun v4InternalSourcesOfBaseEdgesAreNoLinks() {
        assertTrue(NetzBasis.isInternalUrl("intern:katalog"))
        assertFalse(NetzBasis.isInternalUrl("https://www.sec.gov/data-research/sec-markets-data/form-13f-data-sets"))
        val st = katalog.aktien.first { it.x.isNotEmpty() && it.i.isNotBlank() }
        val firma = Netz.Knoten(st.s, Netz.Typ.FIRMA, st.n, symbole = listOf(st.s))
        val erg = NetzBasis.supplement(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, null, emptyList())
        val intern = erg.graph.edgesOf(firma.id).filter { NetzBasis.isBaseEdge(it) && it.quelle.url.startsWith("intern:") }
        assertTrue(intern.isNotEmpty())
        assertTrue(intern.all { NetzBasis.isInternalUrl(it.quelle.url) })
    }

    // ------------------------------------------------------------ C2

    @Test
    fun c2PureOptionStocksFollowStockPositions() {
        val bestaende = listOf(CopyUebersicht.Bestand("i:a", "A", "QQQ", 214e6))
        val opt = mapOf(
            "QQQ" to listOf(CopyUebersicht.OptionsBestand("QQQ", "call", 61.6e9, 3, emptyList())),
            "XLE" to listOf(CopyUebersicht.OptionsBestand("XLE", "call", 3.0e9, 2, emptyList())),
        )
        val l = CopyUebersicht.copyPositions(emptyList(), bestaende, optionen = opt)
        assertEquals(listOf("QQQ", "XLE"), l.map { it.symbol })
        // two pure option stocks are ordered among themselves by value
        val l2 = CopyUebersicht.copyPositions(
            emptyList(), bestaende,
            optionen = opt + ("XLK" to listOf(CopyUebersicht.OptionsBestand("XLK", "put", 5.0e9, 1, emptyList()))),
        )
        assertEquals(listOf("QQQ", "XLK", "XLE"), l2.map { it.symbol })
    }

    // ------------------------------------------------------------ C4

    private fun congressOf(kauf: Boolean, tag: Long, betrag: Long, kuerzel: String = "SPY") = app.tryfolio.market.Kongress.Geschaeft(
        inhaber = "", wert = "", kuerzel = kuerzel, typ = "EF",
        art = if (kauf) app.tryfolio.market.Kongress.Art.KAUF else app.tryfolio.market.Kongress.Art.VERKAUF,
        datum = tag * 86_400_000L, gemeldet = tag * 86_400_000L, von = betrag, bis = betrag,
    )

    @Test
    fun c4SaleFromOldHoldingDoesNotPushPurchaseNegative() {
        val g = listOf(congressOf(true, 200, 1_000_000), congressOf(false, 100, 1_000_000))
        // chronological: sale (clamped to zero), then purchase, remains 1 million
        assertEquals(1_000_000.0, app.tryfolio.market.Portfolioverlauf.stockNetUsd(g), 1e-6)
        // purchase, then sale: zero
        val h = listOf(congressOf(true, 100, 1_000_000), congressOf(false, 200, 1_000_000))
        assertEquals(0.0, app.tryfolio.market.Portfolioverlauf.stockNetUsd(h), 1e-6)
        // on the same day the purchase counts first
        val i = listOf(congressOf(false, 100, 400_000), congressOf(true, 100, 1_000_000), congressOf(true, 50, 100_000, "QQQ"))
        assertEquals(700_000.0, app.tryfolio.market.Portfolioverlauf.stockNetUsd(i), 1e-6)
    }

    // ------------------------------------------------------------ E5

    @Test
    fun e5SignOnlyWhenRoundedValueNonZero() {
        assertEquals("0,0", ExportFormat.signedText(0.04, 1, true))
        assertEquals("+0,1", ExportFormat.signedText(0.06, 1, true))
        assertEquals("0,0", ExportFormat.signedText(-0.04, 1, true))
        assertEquals("0.00", ExportFormat.signedText(0.004, 2, false))
        assertEquals("-0.1", ExportFormat.signedText(-0.06, 1, false))
        assertEquals("+12,5", ExportFormat.signedText(12.5, 1, true))
        assertEquals("0,0 %", ExportFormat.percentOf(0.03, 1, true, vorzeichen = true))
    }

    // ------------------------------------------------------------ V3

    private fun file13f(symbol: String, halter: List<String>) = app.tryfolio.market.Gesamt13f.Datei(
        "2026-09-30", "2026-06-30", "2026-11-14", 5000, 5000, 100,
        mapOf(
            symbol to app.tryfolio.market.Gesamt13f.Wert(
                symbol, "Test AG", 100, 100, 0, 0, 0, 0, 1e9, 1e6, 1e6, 1e6, 0.0,
                halter.map { app.tryfolio.market.Gesamt13f.Halter(it, 1e5, 5e8, null) }, false,
            ),
        ),
    )

    @Test
    fun v3KnownHolderGetsNoSecondNodeOrEdge() {
        for (typ in listOf(Netz.Typ.FONDS, Netz.Typ.FIRMA)) {
            val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
            val halter = Netz.Knoten("halter:testx:vanguard-group", typ, "Vanguard Group")
            val direkt = NetzTestHilfe.edgeOf(halter.id, Netz.Art.HAELT_ANTEIL, firma.id, Netz.Umfang(8.0, Netz.Einheit.PCT), herkunft = Netz.Herkunft.GEMELDET)
            val g = Netz.Graph(mapOf(firma.id to firma, halter.id to halter), listOf(direkt))
            val erg = NetzBasis.supplement(firma, g, "2026-11-25", AssetType.STOCK, katalog, file13f("TESTX", listOf("VANGUARD GROUP INC")), null, emptyList())
            val kanten = erg.graph.edgesOf(firma.id).filter { it.art == Netz.Art.HAELT_ANTEIL }
            assertEquals("$typ: genau eine Beteiligungskante", 1, kanten.size)
            assertEquals(direkt.id, kanten.single().id)
            assertEquals("$typ: kein zweiter Knoten", 2, erg.graph.knoten.size)
        }
    }

    @Test
    fun v3UnknownHolderStillBecomesBaseNode() {
        val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
        val erg = NetzBasis.supplement(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, file13f("TESTX", listOf("VANGUARD GROUP INC")), null, emptyList())
        assertEquals(1, erg.graph.edgesOf(firma.id).count { it.art == Netz.Art.HAELT_ANTEIL })
        assertTrue(erg.graph.knoten.keys.any { it.startsWith("basis:halter:") })
    }

    // ------------------------------------------------------------ V6

    @Test
    fun v6ExcerptDropsUnlistedNodesAndEmptySteps() {
        val firma = NetzTestHilfe.nodeOf("F")
        val a = NetzTestHilfe.nodeOf("A")
        val b = NetzTestHilfe.nodeOf("B")
        val sammel = Netz.Knoten("basis:idx:SPX", Netz.Typ.SAMMEL, "S&P 500")
        val g0 = Netz.Graph(
            mapOf("F" to firma, "A" to a, "B" to b, sammel.id to sammel),
            listOf(NetzTestHilfe.edgeOf("A", Netz.Art.LIEFERT, "F"), NetzTestHilfe.edgeOf(sammel.id, Netz.Art.HAELT_ANTEIL, "F"), NetzTestHilfe.edgeOf("B", Netz.Art.LIEFERT, sammel.id)),
        )
        val start = NetzAusschnitt.start(g0, "F", NetzAusschnitt.ALLE, "2026-11-25")
        val erweitert = start.expandGraph(g0, sammel.id, NetzAusschnitt.ALLE, "2026-11-25")
        assertTrue("B kam ueber den Sammelknoten dazu", "B" in erweitert.sichtbar && erweitert.schritte.size == 1)
        val g1 = Netz.Graph(g0.knoten - sammel.id - "B", g0.kanten.filter { it.von == "A" })
        val bereinigt = erweitert.withoutMissingNodes(g1)
        assertTrue(bereinigt.sichtbar.all { it in g1.knoten })
        assertEquals(setOf("F", "A"), bereinigt.sichtbar)
        assertTrue(bereinigt.schritte.isEmpty())
        // nothing missing: the same excerpt
        assertTrue(start.withoutMissingNodes(g0) === start)
    }

    // ------------------------------------------------------------ V5

    @Test
    fun v5CardShowsOnlyCyclesThroughTheCompany() {
        val g = NetzTestHilfe.networkOf(
            NetzTestHilfe.edgeOf("O", Netz.Art.LIEFERT, "F"),
            NetzTestHilfe.edgeOf("P", Netz.Art.LIEFERT, "F"),
            NetzTestHilfe.edgeOf("O", Netz.Art.HAELT_ANTEIL, "P", NetzTestHilfe.usd(5.0)),
            NetzTestHilfe.edgeOf("P", Netz.Art.KAUFT, "O", NetzTestHilfe.usd(2.0)),
        )
        val sichtbar = setOf("F", "O", "P")
        val heute = NetzTestHilfe.HEUTE
        assertEquals(0, NetzKreislauf.suche(g, "F", heute, sichtbar = sichtbar).size)
        val alle = NetzAussagen.deriveFrom(g, sichtbar, heute, "F")
        assertEquals(1, alle.count { it.typ == NetzAussagen.Typ.KREISLAUF })
        val karte = NetzAussagen.deriveFrom(g, sichtbar, heute, "F", kreiseNurMitFokus = true)
        assertEquals(0, karte.count { it.typ == NetzAussagen.Typ.KREISLAUF })
    }

    // ------------------------------------------------------------ C3

    @Test
    fun c3ForeignPortfolioUsesEuroPriceAndDollarRate() {
        // 10,000 USD, price in London 500 GBp (nativePrice), 5.90 EUR, 1.08 USD per EUR
        val stueck = app.tryfolio.ui.FremdesDepotRechnung.piecesOf(10_000.0, 5.90, 500.0, "GBp", 1.08)!!
        assertEquals(10_000.0 / 1.08 / 5.90, stueck, 1e-9)
        assertEquals(1569.4, stueck, 0.1)
        assertEquals(5_000.0 / 1.08, app.tryfolio.ui.FremdesDepotRechnung.optionPriceEur(5_000.0, 5.90, 500.0, "GBp", 1.08)!!, 1e-9)
        // US stock: same result as via the dollar rate (price 100 USD = 92.59 EUR at 1.08)
        val us = app.tryfolio.ui.FremdesDepotRechnung.piecesOf(10_000.0, 100.0 / 1.08, 100.0, "USD", 1.08)!!
        assertEquals(100.0, us, 1e-9)
        // dollar rate unknown: only with dollar listing the price of the trading currency, otherwise no number
        assertEquals(100.0, app.tryfolio.ui.FremdesDepotRechnung.piecesOf(10_000.0, 92.59, 100.0, "USD", 0.0)!!, 1e-9)
        assertNull(app.tryfolio.ui.FremdesDepotRechnung.piecesOf(10_000.0, 5.90, 500.0, "GBp", 0.0))
        assertNull(app.tryfolio.ui.FremdesDepotRechnung.optionPriceEur(5_000.0, 5.90, 500.0, "GBp", 0.0))
    }

    // ------------------------------------------------------------ E4

    @Test
    fun e4MissingCardsLineWrapsWithinMargin() {
        val namen = listOf("Bilanzstruktur", "Bilanzqualität", "Bewertung", "Analysten", "Dividende", "Insider", "Länderrisiko", "Konzern und Leitung", "Kennzahlen", "Balkenlisten", "Urteil", "Stimmung")
        val text = "Nicht auf dieser Seite: " + (namen + namen).joinToString(", ") + ". Mehr im Bericht."
        val zeilen = ExportBericht.missingLines(text)
        assertTrue("mehrere Zeilen", zeilen.size >= 2)
        for (z in zeilen) assertTrue("Zeile passt: $z", ExportSchrift.breadthOf(z, 7.2f) <= ExportBericht.INNEN + 0.5f)
        assertEquals(1, ExportBericht.missingLines("Nicht auf dieser Seite: Insider. Mehr im Bericht.").size)
    }
}
