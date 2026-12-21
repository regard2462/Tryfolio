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
    fun c1GemeldeteBestaendeDerselbenPersonUndAktieWerdenSummiert() {
        val b = listOf(
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 3_000_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "QQQ", 3_000_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 175_000.5),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 32_500.5),
        )
        val spy = CopyUebersicht.positionen(emptyList(), b).first { it.symbol == "SPY" }
        assertEquals(3_207_501.5, spy.wert, 1e-6)
        assertEquals(1, spy.personen)
        assertEquals(3_207_501.5, spy.halter.single().wert, 1e-6)
    }

    @Test
    fun c1GemeldeterBestandErsetztWertAusGeschaeftenStattIhnZuAddieren() {
        val g = CopyUebersicht.Geschaeft("r:vance", "JD Vance", "SPY", true, 1_000_000L, 500.0)
        val b = listOf(
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 1_000.0),
            CopyUebersicht.Bestand("r:vance", "JD Vance", "SPY", 2_000.0),
        )
        assertEquals(3_000.0, CopyUebersicht.positionen(listOf(g), b).first().wert, 1e-6)
    }

    // ------------------------------------------------------------ V1

    @Test
    fun v1EtfBasiskanteTraegtKeinenKapitalanteil() {
        val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
        val etf = EtfRueckwaerts.Daten("2026-11-01", 10, mapOf("TESTX" to listOf(EtfRueckwaerts.Treffer("SPYX", "Beispiel-ETF", 6.8))))
        val erg = NetzBasis.ergaenzen(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, etf, emptyList())
        assertEquals(NetzBasis.Status.BASIS, erg.status)
        val kante = erg.graph.kanten(firma.id).single { it.rolle == "ETF" }
        assertNull("ETF-Gewicht ist kein Kapitalanteil", kante.umfang)
        assertTrue(erg.graph.kanten(firma.id).none { it.umfang?.bezug == Netz.Bezug.KAPITAL })
    }

    // ------------------------------------------------------------ E2

    private fun kerzenMitWechselRendite(n: Int): List<app.tryfolio.data.Candle> {
        var k = 100.0
        return (0 until n).map { i ->
            if (i > 0) k *= if (i % 2 == 0) 1.02 else 0.98
            app.tryfolio.data.Candle(i * 86_400_000L, k, k, k, k)
        }
    }

    @Test
    fun e2SchwankungImExportRechnetKryptoMit365UndEtfMit252Tagen() {
        val kerzen = kerzenMitWechselRendite(80)
        val etf = ExportRechnung.schwankungProzent(kerzen, krypto = false)!!
        val krypto = ExportRechnung.schwankungProzent(kerzen, krypto = true)!!
        assertEquals(krypto / etf, Math.sqrt(365.0 / 252.0), 1e-9)
        assertTrue(krypto > etf)
        assertNull(ExportRechnung.schwankungProzent(kerzenMitWechselRendite(20), krypto = true))
    }

    // ------------------------------------------------------------ V2

    @Test
    fun v2IndexUndBrancheZaehlenNichtAlsBeteiligung() {
        val st = katalog.aktien.first { it.x.isNotEmpty() && it.i.isNotBlank() }
        val firma = Netz.Knoten(st.s, Netz.Typ.FIRMA, st.n, symbole = listOf(st.s))
        val etf = EtfRueckwaerts.Daten("2026-11-01", 10, mapOf(st.s.uppercase() to listOf(EtfRueckwaerts.Treffer("SPYX", "Beispiel-ETF", 3.0))))
        val erg = NetzBasis.ergaenzen(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, etf, emptyList())
        assertEquals(NetzBasis.Status.BASIS, erg.status)
        val kap = erg.graph.kapital(firma.id)
        assertTrue("Index oder Branche vorhanden", kap.any { NetzBasis.istZugehoerigkeit(it) })
        val echte = NetzBasis.ohneZugehoerigkeit(kap)
        assertEquals(listOf("ETF"), echte.map { it.rolle })
        for (deutsch in listOf(true, false)) {
            val t = app.tryfolio.i18n.NetzTexte.text(deutsch, "zugehoerig")
            assertTrue(t.isNotBlank() && t != "zugehoerig")
        }
    }

    // ------------------------------------------------------------ V4

    @Test
    fun v4InterneQuellenDerBasiskantenSindKeineLinks() {
        assertTrue(NetzBasis.istIntern("intern:katalog"))
        assertFalse(NetzBasis.istIntern("https://www.sec.gov/data-research/sec-markets-data/form-13f-data-sets"))
        val st = katalog.aktien.first { it.x.isNotEmpty() && it.i.isNotBlank() }
        val firma = Netz.Knoten(st.s, Netz.Typ.FIRMA, st.n, symbole = listOf(st.s))
        val erg = NetzBasis.ergaenzen(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, null, null, emptyList())
        val intern = erg.graph.kanten(firma.id).filter { NetzBasis.istBasisKante(it) && it.quelle.url.startsWith("intern:") }
        assertTrue(intern.isNotEmpty())
        assertTrue(intern.all { NetzBasis.istIntern(it.quelle.url) })
    }

    // ------------------------------------------------------------ C2

    @Test
    fun c2ReineOptionswerteStehenNachDenAktienpositionen() {
        val bestaende = listOf(CopyUebersicht.Bestand("i:a", "A", "QQQ", 214e6))
        val opt = mapOf(
            "QQQ" to listOf(CopyUebersicht.OptionsBestand("QQQ", "call", 61.6e9, 3, emptyList())),
            "XLE" to listOf(CopyUebersicht.OptionsBestand("XLE", "call", 3.0e9, 2, emptyList())),
        )
        val l = CopyUebersicht.positionen(emptyList(), bestaende, optionen = opt)
        assertEquals(listOf("QQQ", "XLE"), l.map { it.symbol })
        // two pure option stocks are ordered among themselves by value
        val l2 = CopyUebersicht.positionen(
            emptyList(), bestaende,
            optionen = opt + ("XLK" to listOf(CopyUebersicht.OptionsBestand("XLK", "put", 5.0e9, 1, emptyList()))),
        )
        assertEquals(listOf("QQQ", "XLK", "XLE"), l2.map { it.symbol })
    }

    // ------------------------------------------------------------ C4

    private fun kongress(kauf: Boolean, tag: Long, betrag: Long, kuerzel: String = "SPY") = app.tryfolio.market.Kongress.Geschaeft(
        inhaber = "", wert = "", kuerzel = kuerzel, typ = "EF",
        art = if (kauf) app.tryfolio.market.Kongress.Art.KAUF else app.tryfolio.market.Kongress.Art.VERKAUF,
        datum = tag * 86_400_000L, gemeldet = tag * 86_400_000L, von = betrag, bis = betrag,
    )

    @Test
    fun c4VerkaufAusAltbestandVorKaufDruecktDenKaufNichtinsMinus() {
        val g = listOf(kongress(true, 200, 1_000_000), kongress(false, 100, 1_000_000))
        // chronological: sale (clamped to zero), then purchase, remains 1 million
        assertEquals(1_000_000.0, app.tryfolio.market.Portfolioverlauf.aktienNettoUsd(g), 1e-6)
        // purchase, then sale: zero
        val h = listOf(kongress(true, 100, 1_000_000), kongress(false, 200, 1_000_000))
        assertEquals(0.0, app.tryfolio.market.Portfolioverlauf.aktienNettoUsd(h), 1e-6)
        // on the same day the purchase counts first
        val i = listOf(kongress(false, 100, 400_000), kongress(true, 100, 1_000_000), kongress(true, 50, 100_000, "QQQ"))
        assertEquals(700_000.0, app.tryfolio.market.Portfolioverlauf.aktienNettoUsd(i), 1e-6)
    }

    // ------------------------------------------------------------ E5

    @Test
    fun e5VorzeichenNurBeiGerundetemWertUngleichNull() {
        assertEquals("0,0", ExportFormat.mitVorzeichen(0.04, 1, true))
        assertEquals("+0,1", ExportFormat.mitVorzeichen(0.06, 1, true))
        assertEquals("0,0", ExportFormat.mitVorzeichen(-0.04, 1, true))
        assertEquals("0.00", ExportFormat.mitVorzeichen(0.004, 2, false))
        assertEquals("-0.1", ExportFormat.mitVorzeichen(-0.06, 1, false))
        assertEquals("+12,5", ExportFormat.mitVorzeichen(12.5, 1, true))
        assertEquals("0,0 %", ExportFormat.prozent(0.03, 1, true, vorzeichen = true))
    }

    // ------------------------------------------------------------ V3

    private fun datei13f(symbol: String, halter: List<String>) = app.tryfolio.market.Gesamt13f.Datei(
        "2026-09-30", "2026-06-30", "2026-11-14", 5000, 5000, 100,
        mapOf(
            symbol to app.tryfolio.market.Gesamt13f.Wert(
                symbol, "Test AG", 100, 100, 0, 0, 0, 0, 1e9, 1e6, 1e6, 1e6, 0.0,
                halter.map { app.tryfolio.market.Gesamt13f.Halter(it, 1e5, 5e8, null) }, false,
            ),
        ),
    )

    @Test
    fun v3BekannterHalterAlsFondsOderFirmaBekommtKeinenZweitenKnotenUndKeineZweiteKante() {
        for (typ in listOf(Netz.Typ.FONDS, Netz.Typ.FIRMA)) {
            val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
            val halter = Netz.Knoten("halter:testx:vanguard-group", typ, "Vanguard Group")
            val direkt = NetzTestHilfe.kante(halter.id, Netz.Art.HAELT_ANTEIL, firma.id, Netz.Umfang(8.0, Netz.Einheit.PCT), herkunft = Netz.Herkunft.GEMELDET)
            val g = Netz.Graph(mapOf(firma.id to firma, halter.id to halter), listOf(direkt))
            val erg = NetzBasis.ergaenzen(firma, g, "2026-11-25", AssetType.STOCK, katalog, datei13f("TESTX", listOf("VANGUARD GROUP INC")), null, emptyList())
            val kanten = erg.graph.kanten(firma.id).filter { it.art == Netz.Art.HAELT_ANTEIL }
            assertEquals("$typ: genau eine Beteiligungskante", 1, kanten.size)
            assertEquals(direkt.id, kanten.single().id)
            assertEquals("$typ: kein zweiter Knoten", 2, erg.graph.knoten.size)
        }
    }

    @Test
    fun v3UnbekannterHalterWirdWeiterhinAlsBasisKnotenAngelegt() {
        val firma = Netz.Knoten("TESTX", Netz.Typ.FIRMA, "Test AG", symbole = listOf("TESTX"))
        val erg = NetzBasis.ergaenzen(firma, Netz.Graph(emptyMap(), emptyList()), "2026-11-25", AssetType.STOCK, katalog, datei13f("TESTX", listOf("VANGUARD GROUP INC")), null, emptyList())
        assertEquals(1, erg.graph.kanten(firma.id).count { it.art == Netz.Art.HAELT_ANTEIL })
        assertTrue(erg.graph.knoten.keys.any { it.startsWith("basis:halter:") })
    }

    // ------------------------------------------------------------ V6

    @Test
    fun v6AusschnittVerliertKnotenOhneEintragImNetzUndLeereSchritte() {
        val firma = NetzTestHilfe.knoten("F")
        val a = NetzTestHilfe.knoten("A")
        val b = NetzTestHilfe.knoten("B")
        val sammel = Netz.Knoten("basis:idx:SPX", Netz.Typ.SAMMEL, "S&P 500")
        val g0 = Netz.Graph(
            mapOf("F" to firma, "A" to a, "B" to b, sammel.id to sammel),
            listOf(NetzTestHilfe.kante("A", Netz.Art.LIEFERT, "F"), NetzTestHilfe.kante(sammel.id, Netz.Art.HAELT_ANTEIL, "F"), NetzTestHilfe.kante("B", Netz.Art.LIEFERT, sammel.id)),
        )
        val start = NetzAusschnitt.start(g0, "F", NetzAusschnitt.ALLE, "2026-11-25")
        val erweitert = start.erweitern(g0, sammel.id, NetzAusschnitt.ALLE, "2026-11-25")
        assertTrue("B kam ueber den Sammelknoten dazu", "B" in erweitert.sichtbar && erweitert.schritte.size == 1)
        val g1 = Netz.Graph(g0.knoten - sammel.id - "B", g0.kanten.filter { it.von == "A" })
        val bereinigt = erweitert.ohneFehlende(g1)
        assertTrue(bereinigt.sichtbar.all { it in g1.knoten })
        assertEquals(setOf("F", "A"), bereinigt.sichtbar)
        assertTrue(bereinigt.schritte.isEmpty())
        // nothing missing: the same excerpt
        assertTrue(start.ohneFehlende(g0) === start)
    }

    // ------------------------------------------------------------ V5

    @Test
    fun v5KarteZeigtNurKreislaeufeDurchDieFirma() {
        val g = NetzTestHilfe.netz(
            NetzTestHilfe.kante("O", Netz.Art.LIEFERT, "F"),
            NetzTestHilfe.kante("P", Netz.Art.LIEFERT, "F"),
            NetzTestHilfe.kante("O", Netz.Art.HAELT_ANTEIL, "P", NetzTestHilfe.usd(5.0)),
            NetzTestHilfe.kante("P", Netz.Art.KAUFT, "O", NetzTestHilfe.usd(2.0)),
        )
        val sichtbar = setOf("F", "O", "P")
        val heute = NetzTestHilfe.HEUTE
        assertEquals(0, NetzKreislauf.suche(g, "F", heute, sichtbar = sichtbar).size)
        val alle = NetzAussagen.ableiten(g, sichtbar, heute, "F")
        assertEquals(1, alle.count { it.typ == NetzAussagen.Typ.KREISLAUF })
        val karte = NetzAussagen.ableiten(g, sichtbar, heute, "F", kreiseNurMitFokus = true)
        assertEquals(0, karte.count { it.typ == NetzAussagen.Typ.KREISLAUF })
    }

    // ------------------------------------------------------------ C3

    @Test
    fun c3FremdesDepotRechnetUeberEuroPreisUndDollarkurs() {
        // 10,000 USD, price in London 500 GBp (nativePrice), 5.90 EUR, 1.08 USD per EUR
        val stueck = app.tryfolio.ui.FremdesDepotRechnung.stueck(10_000.0, 5.90, 500.0, "GBp", 1.08)!!
        assertEquals(10_000.0 / 1.08 / 5.90, stueck, 1e-9)
        assertEquals(1569.4, stueck, 0.1)
        assertEquals(5_000.0 / 1.08, app.tryfolio.ui.FremdesDepotRechnung.optionEur(5_000.0, 5.90, 500.0, "GBp", 1.08)!!, 1e-9)
        // US stock: same result as via the dollar rate (price 100 USD = 92.59 EUR at 1.08)
        val us = app.tryfolio.ui.FremdesDepotRechnung.stueck(10_000.0, 100.0 / 1.08, 100.0, "USD", 1.08)!!
        assertEquals(100.0, us, 1e-9)
        // dollar rate unknown: only with dollar listing the price of the trading currency, otherwise no number
        assertEquals(100.0, app.tryfolio.ui.FremdesDepotRechnung.stueck(10_000.0, 92.59, 100.0, "USD", 0.0)!!, 1e-9)
        assertNull(app.tryfolio.ui.FremdesDepotRechnung.stueck(10_000.0, 5.90, 500.0, "GBp", 0.0))
        assertNull(app.tryfolio.ui.FremdesDepotRechnung.optionEur(5_000.0, 5.90, 500.0, "GBp", 0.0))
    }

    // ------------------------------------------------------------ E4

    @Test
    fun e4FehlendeKartenZeileBrichtUmUndUeberschreitetDenRandNicht() {
        val namen = listOf("Bilanzstruktur", "Bilanzqualität", "Bewertung", "Analysten", "Dividende", "Insider", "Länderrisiko", "Konzern und Leitung", "Kennzahlen", "Balkenlisten", "Urteil", "Stimmung")
        val text = "Nicht auf dieser Seite: " + (namen + namen).joinToString(", ") + ". Mehr im Bericht."
        val zeilen = ExportBericht.kurzFehlt(text)
        assertTrue("mehrere Zeilen", zeilen.size >= 2)
        for (z in zeilen) assertTrue("Zeile passt: $z", ExportSchrift.breite(z, 7.2f) <= ExportBericht.INNEN + 0.5f)
        assertEquals(1, ExportBericht.kurzFehlt("Nicht auf dieser Seite: Insider. Mehr im Bericht.").size)
    }
}
