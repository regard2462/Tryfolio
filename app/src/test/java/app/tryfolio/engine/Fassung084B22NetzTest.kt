package app.tryfolio.engine

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.tryfolio.data.AssetType
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.Symbols
import app.tryfolio.ui.AnteilsFarben
import app.tryfolio.ui.StatColors
import app.tryfolio.ui.networkNode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// offline tests for B19 (clearly distinguishable colors in Statistik > Einnahmen and ownership structure)
// and B22 (interconnection network reachable for every stock, including basic network and clear reason on exceptions).
class Fassung084B22NetzTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val basisGraph: Netz.Graph by lazy { NetzTestHilfe.buendel.graph }
    private val katalog: Catalog.Data by lazy {
        json.decodeFromString(Catalog.Data.serializer(), NetzTestHilfe.asset("katalog.json").readText(Charsets.UTF_8))
    }
    private val gesamt13f: Gesamt13f.Datei? by lazy {
        Gesamt13f.readFrom(NetzTestHilfe.asset(Gesamt13f.DATEI).readText(Charsets.UTF_8))
    }
    // the app fetches the positions of the ETFs itself; here a small own holding for the spot check
    private val etfRueck: EtfRueckwaerts.Daten? by lazy {
        val werte = listOf(
            "SAP.DE", "ALV.DE", "RHM.DE", "BMW.DE", "IFX.DE", "AAPL", "NVDA", "MSFT", "KO", "GME", "O", "NESN.SW", "ABBN.SW", "AZN.L", "BARC.L", "BP.L",
        )
        EtfRueckwaerts.aus(
            listOf(
                EtfRueckwaerts.Bestand("EUNL.DE", "iShares Core MSCI World", werte.mapIndexed { i, s -> s to 5.0 - i * 0.2 }),
                EtfRueckwaerts.Bestand("VWCE.DE", "Vanguard FTSE All-World", werte.map { it to 1.0 }),
            ),
            "2026-11-28",
        )
    }

    // ------------------------------------------------------------ B22: interconnection network for 20+ stocks

    @Test
    fun sampleOfTwentyStocksHasNetworkOrBaseNetwork() {
        val stichprobe = listOf(
            // DE large caps
            "SAP.DE" to "SAP",
            "ALV.DE" to "Allianz",
            "RHM.DE" to "Rheinmetall",
            "BMW.DE" to "BMW",
            "IFX.DE" to "Infineon",
            // DE mid and small caps (MDAX / SDAX)
            "1U1.DE" to "1&1",
            "AIXA.DE" to "Aixtron",
            "BC8.DE" to "Bechtle",
            "AFX.DE" to "Carl Zeiss Meditec",
            "DOU.DE" to "Douglas",
            // US large & mid caps
            "AAPL" to "Apple",
            "NVDA" to "NVIDIA",
            "MSFT" to "Microsoft",
            "KO" to "Coca-Cola",
            "GME" to "GameStop",
            "O" to "Realty Income",
            // CH (Switzerland)
            "NESN.SW" to "Nestlé",
            "ABBN.SW" to "ABB",
            "ALC.SW" to "Alcon",
            // UK (United Kingdom)
            "AZN.L" to "AstraZeneca",
            "BARC.L" to "Barclays",
            "BP.L" to "BP",
            // JP (Japan)
            "6857.T" to "Advantest",
            "6902.T" to "Denso",
            "9983.T" to "Fast Retailing",
        )
        assertTrue("Stichprobe muss mindestens 20 Aktien enthalten", stichprobe.size >= 20)

        var direktAnzahl = 0
        var basisAnzahl = 0
        for ((symbol, name) in stichprobe) {
            val firma = networkNode(basisGraph, symbol, name)
            val erg = NetzBasis.supplement(
                firma = firma,
                graph = basisGraph,
                stand = NetzTestHilfe.HEUTE,
                art = AssetType.STOCK,
                katalog = katalog,
                gesamt13f = gesamt13f,
                etfRueckwaerts = etfRueck,
                symbole = Symbols.all,
            )
            assertTrue("$symbol ($name) muss ein Netz liefern, war ${erg.status}", erg.hatNetz)
            val kanten = erg.graph.edgesOf(firma.id)
            assertTrue("$symbol ($name) muss mindestens eine Kante haben", kanten.isNotEmpty())
            val ausschnitt = NetzAusschnitt.start(erg.graph, firma.id, NetzAusschnitt.ALLE, NetzTestHilfe.HEUTE)
            assertTrue("$symbol ($name) muss im Startausschnitt Nachbarn haben", ausschnitt.sichtbar.size >= 2)
            if (erg.istBasis) {
                basisAnzahl++
                assertTrue("$symbol ($name) als Basisnetz braucht mindestens eine Basis-Kante", kanten.any { NetzBasis.isBaseEdge(it) })
            } else {
                direktAnzahl++
            }
        }
        assertTrue("Mindestens eine Aktie hat ein direktes Netz ($direktAnzahl)", direktAnzahl >= 1)
        assertTrue("Mindestens eine Aktie nutzt das Basisnetz ($basisAnzahl)", basisAnzahl >= 1)
    }

    @Test
    fun exceptionsAndUnknownStockGiveClearReason() {
        // ETF: no company interconnection network, clear reason
        val etfFirma = networkNode(basisGraph, "EUNL.DE", "iShares Core MSCI World")
        val etfErg = NetzBasis.supplement(etfFirma, basisGraph, NetzTestHilfe.HEUTE, AssetType.ETF, katalog, gesamt13f, etfRueck, Symbols.all)
        assertEquals(NetzBasis.Status.NICHT_AKTIE, etfErg.status)
        assertFalse(etfErg.hatNetz)
        assertNotNull(etfErg.grundKey)
        assertTrue(NetzTexte.text(true, etfErg.grundKey!!).isNotBlank())
        assertTrue(NetzTexte.text(false, etfErg.grundKey!!).isNotBlank())

        // crypto: no company interconnection network, clear reason
        val kryptoFirma = networkNode(basisGraph, "BTC-EUR", "Bitcoin")
        val kryptoErg = NetzBasis.supplement(kryptoFirma, basisGraph, NetzTestHilfe.HEUTE, AssetType.CRYPTO, katalog, gesamt13f, etfRueck, Symbols.all)
        assertEquals(NetzBasis.Status.NICHT_AKTIE, kryptoErg.status)
        assertFalse(kryptoErg.hatNetz)

        // completely unknown stock without structure data: clear reason
        val unbekannt = Netz.Knoten("UNKNOWN_TINY_999", Netz.Typ.FIRMA, "Unbekannte Kleinaktie", symbole = listOf("UNKNOWN_TINY_999"))
        val leerErg = NetzBasis.supplement(unbekannt, basisGraph, NetzTestHilfe.HEUTE, AssetType.STOCK, katalog, gesamt13f, etfRueck, emptyList())
        assertEquals(NetzBasis.Status.KEINE_DATEN, leerErg.status)
        assertFalse(leerErg.hatNetz)
        assertEquals("basis.keine.daten", leerErg.grundKey)
        assertTrue(NetzTexte.text(true, leerErg.grundKey!!).isNotBlank())
        assertTrue(NetzTexte.text(false, leerErg.grundKey!!).isNotBlank())
    }

    @Test
    fun baseNetworkLabelIsBilingualAndCompliant() {
        val de = NetzTexte.text(true, "basis.label")
        val en = NetzTexte.text(false, "basis.label")
        assertEquals("Basisnetz (weniger direkte Daten)", de)
        assertEquals("Base network (fewer direct links)", en)
        for (text in listOf(de, en, NetzTexte.text(true, "basis.hinweis"), NetzTexte.text(false, "basis.hinweis"), NetzTexte.text(true, "basis.keine.daten"), NetzTexte.text(false, "basis.keine.daten"))) {
            assertFalse("Kein (i) in: $text", text.contains("(i)"))
            assertFalse("Kein Gedankenstrich in: $text", text.contains('—') || text.contains('–'))
            assertFalse("Kein Semikolon in: $text", text.contains(';'))
        }
    }

    // ------------------------------------------------------------ B19: colors clearly distinguishable

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private fun rgbDistance(a: Color, b: Color): Double =
        hypot(hypot((a.red - b.red).toDouble(), (a.green - b.green).toDouble()), (a.blue - b.blue).toDouble())

    private fun hueDegrees(c: Color): Double {
        val r = c.red.toDouble()
        val g = c.green.toDouble()
        val b = c.blue.toDouble()
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val d = mx - mn
        if (d < 1e-4) return -1.0
        val h = when (mx) {
            r -> ((g - b) / d) % 6.0
            g -> (b - r) / d + 2.0
            else -> (r - g) / d + 4.0
        } * 60.0
        return if (h < 0) h + 360.0 else h
    }

    private fun hueDistance(a: Color, b: Color): Double {
        val ha = hueDegrees(a)
        val hb = hueDegrees(b)
        if (ha < 0 || hb < 0) return 180.0
        val d = abs(ha - hb)
        return min(d, 360.0 - d)
    }

    @Test
    fun incomeStatisticsColorsAreDistinctWithoutRedGreen() {
        val signalGruen = Color(0xFF02CA50)
        val signalRot = Color(0xFFFF3D47)

        // deposits and income must differ strongly (not both turquoise)
        val einzahlungen = StatColors.forId("DEPOSITS", 0)
        val ertraege = StatColors.forId("EARNINGS", 1)
        assertTrue("Einzahlungen und Ertraege zu aehnlich (RGB ${rgbDistance(einzahlungen, ertraege)})", rgbDistance(einzahlungen, ertraege) >= 0.35)
        assertTrue("Einzahlungen und Ertraege zu aehnlicher Farbton (${hueDistance(einzahlungen, ertraege)}°)", hueDistance(einzahlungen, ertraege) >= 60.0)

        // check all categories in Einnahmen, Ertraege, Ausgaben, Investments and main level
        val gruppen = listOf(
            listOf("INCOME", "EXPENSES", "INVESTMENTS"),
            listOf("SALES", "DEPOSITS", "EARNINGS", "REFUNDS", "TAX_REFUNDS"),
            listOf("DIVIDENDS", "INTEREST"),
            listOf("FEES", "TAXES", "WITHDRAWALS"),
            listOf("PURCHASES", "PLANS"),
        )
        for (gruppe in gruppen) {
            val farben = gruppe.mapIndexed { i, id -> id to StatColors.forId(id, i) }
            // no red/green signal colors and good contrast in light and dark mode
            for ((id, c) in farben) {
                assertTrue("$id zu nah an Signal-Gruen", rgbDistance(c, signalGruen) >= 0.30)
                assertTrue("$id zu nah an Signal-Rot", rgbDistance(c, signalRot) >= 0.30)
                assertTrue("$id Kontrast auf Schwarz >= 3:1 (war ${contrastRatio(c, Color.Black)})", contrastRatio(c, Color.Black) >= 3.0f)
                assertTrue("$id Kontrast auf Weiss >= 3:1 (war ${contrastRatio(c, Color.White)})", contrastRatio(c, Color.White) >= 3.0f)
            }
            // no two adjacent categories in a similar tone
            for (i in 0 until farben.lastIndex) {
                val (idA, cA) = farben[i]
                val (idB, cB) = farben[i + 1]
                assertTrue("$idA und $idB zu aehnlich (RGB ${rgbDistance(cA, cB)})", rgbDistance(cA, cB) >= 0.25)
                assertTrue("$idA und $idB zu aehnlicher Farbton (${hueDistance(cA, cB)}°)", hueDistance(cA, cB) >= 40.0)
            }
        }
    }

    @Test
    fun ownerBarColorsAreDistinctInLightAndDark() {
        for (dunkel in listOf(true, false)) {
            val hintergrund = if (dunkel) Color.Black else Color.White
            val (inst, ins, rest) = AnteilsFarben.holderColors(dunkel)
            val modus = if (dunkel) "Dunkelmodus" else "Hellmodus"
            assertTrue("$modus: Institutionen Kontrast >= 3:1", contrastRatio(inst, hintergrund) >= 3.0f)
            assertTrue("$modus: Insider Kontrast >= 3:1", contrastRatio(ins, hintergrund) >= 3.0f)
            assertTrue("$modus: Uebrige Kontrast >= 3:1", contrastRatio(rest, hintergrund) >= 3.0f)
            assertTrue("$modus: Institutionen vs Insider zu aehnlich", rgbDistance(inst, ins) >= 0.25)
            assertTrue("$modus: Institutionen vs Insider Farbton >= 60°", hueDistance(inst, ins) >= 60.0)
            assertTrue("$modus: Institutionen vs Uebrige zu aehnlich", rgbDistance(inst, rest) >= 0.15)
            assertTrue("$modus: Insider vs Uebrige zu aehnlich", rgbDistance(ins, rest) >= 0.15)
        }
    }
}
