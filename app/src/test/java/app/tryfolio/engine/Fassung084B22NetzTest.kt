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
import app.tryfolio.ui.netzKnoten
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

// Offline-Tests fuer B19 (deutlich unterscheidbare Farben in Statistik > Einnahmen und Eigentuemerstruktur)
// und B22 (Verflechtungsnetz bei jeder Aktie erreichbar, inkl. Basisnetz und klarem Grund bei Ausnahmen).
class Fassung084B22NetzTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val basisGraph: Netz.Graph by lazy { NetzTestHilfe.buendel.graph }
    private val katalog: Catalog.Data by lazy {
        json.decodeFromString(Catalog.Data.serializer(), NetzTestHilfe.asset("katalog.json").readText(Charsets.UTF_8))
    }
    private val gesamt13f: Gesamt13f.Datei? by lazy {
        Gesamt13f.lesen(NetzTestHilfe.asset(Gesamt13f.DATEI).readText(Charsets.UTF_8))
    }
    // Die App holt die Positionen der ETFs selbst; hier ein kleiner eigener Bestand fuer die Stichprobe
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

    // ------------------------------------------------------------ B22: Verflechtungsnetz fuer 20+ Aktien

    @Test
    fun stichprobeUeberZwanzigAktienHatNetzOderBasisnetz() {
        val stichprobe = listOf(
            // DE Large Caps
            "SAP.DE" to "SAP",
            "ALV.DE" to "Allianz",
            "RHM.DE" to "Rheinmetall",
            "BMW.DE" to "BMW",
            "IFX.DE" to "Infineon",
            // DE Nebenwerte (MDAX / SDAX)
            "1U1.DE" to "1&1",
            "AIXA.DE" to "Aixtron",
            "BC8.DE" to "Bechtle",
            "AFX.DE" to "Carl Zeiss Meditec",
            "DOU.DE" to "Douglas",
            // US Large & Mid Caps
            "AAPL" to "Apple",
            "NVDA" to "NVIDIA",
            "MSFT" to "Microsoft",
            "KO" to "Coca-Cola",
            "GME" to "GameStop",
            "O" to "Realty Income",
            // CH (Schweiz)
            "NESN.SW" to "Nestlé",
            "ABBN.SW" to "ABB",
            "ALC.SW" to "Alcon",
            // UK (Grossbritannien)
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
            val firma = netzKnoten(basisGraph, symbol, name)
            val erg = NetzBasis.ergaenzen(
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
            val kanten = erg.graph.kanten(firma.id)
            assertTrue("$symbol ($name) muss mindestens eine Kante haben", kanten.isNotEmpty())
            val ausschnitt = NetzAusschnitt.start(erg.graph, firma.id, NetzAusschnitt.ALLE, NetzTestHilfe.HEUTE)
            assertTrue("$symbol ($name) muss im Startausschnitt Nachbarn haben", ausschnitt.sichtbar.size >= 2)
            if (erg.istBasis) {
                basisAnzahl++
                assertTrue("$symbol ($name) als Basisnetz braucht mindestens eine Basis-Kante", kanten.any { NetzBasis.istBasisKante(it) })
            } else {
                direktAnzahl++
            }
        }
        assertTrue("Mindestens eine Aktie hat ein direktes Netz ($direktAnzahl)", direktAnzahl >= 1)
        assertTrue("Mindestens eine Aktie nutzt das Basisnetz ($basisAnzahl)", basisAnzahl >= 1)
    }

    @Test
    fun ausnahmenUndUnbekannteAktieLiefernKlarenGrund() {
        // ETF: kein Unternehmens-Verflechtungsnetz, klarer Grund
        val etfFirma = netzKnoten(basisGraph, "EUNL.DE", "iShares Core MSCI World")
        val etfErg = NetzBasis.ergaenzen(etfFirma, basisGraph, NetzTestHilfe.HEUTE, AssetType.ETF, katalog, gesamt13f, etfRueck, Symbols.all)
        assertEquals(NetzBasis.Status.NICHT_AKTIE, etfErg.status)
        assertFalse(etfErg.hatNetz)
        assertNotNull(etfErg.grundKey)
        assertTrue(NetzTexte.text(true, etfErg.grundKey!!).isNotBlank())
        assertTrue(NetzTexte.text(false, etfErg.grundKey!!).isNotBlank())

        // Krypto: kein Unternehmens-Verflechtungsnetz, klarer Grund
        val kryptoFirma = netzKnoten(basisGraph, "BTC-EUR", "Bitcoin")
        val kryptoErg = NetzBasis.ergaenzen(kryptoFirma, basisGraph, NetzTestHilfe.HEUTE, AssetType.CRYPTO, katalog, gesamt13f, etfRueck, Symbols.all)
        assertEquals(NetzBasis.Status.NICHT_AKTIE, kryptoErg.status)
        assertFalse(kryptoErg.hatNetz)

        // Voellig unbekannte Aktie ohne Strukturdaten: klarer Grund
        val unbekannt = Netz.Knoten("UNKNOWN_TINY_999", Netz.Typ.FIRMA, "Unbekannte Kleinaktie", symbole = listOf("UNKNOWN_TINY_999"))
        val leerErg = NetzBasis.ergaenzen(unbekannt, basisGraph, NetzTestHilfe.HEUTE, AssetType.STOCK, katalog, gesamt13f, etfRueck, emptyList())
        assertEquals(NetzBasis.Status.KEINE_DATEN, leerErg.status)
        assertFalse(leerErg.hatNetz)
        assertEquals("basis.keine.daten", leerErg.grundKey)
        assertTrue(NetzTexte.text(true, leerErg.grundKey!!).isNotBlank())
        assertTrue(NetzTexte.text(false, leerErg.grundKey!!).isNotBlank())
    }

    @Test
    fun basisnetzKennzeichnungIstZweisprachigUndRegelkonform() {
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

    // ------------------------------------------------------------ B19: Farben deutlich unterscheidbar

    private fun kontrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private fun rgbAbstand(a: Color, b: Color): Double =
        hypot(hypot((a.red - b.red).toDouble(), (a.green - b.green).toDouble()), (a.blue - b.blue).toDouble())

    private fun farbtonGrad(c: Color): Double {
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

    private fun farbtonAbstand(a: Color, b: Color): Double {
        val ha = farbtonGrad(a)
        val hb = farbtonGrad(b)
        if (ha < 0 || hb < 0) return 180.0
        val d = abs(ha - hb)
        return min(d, 360.0 - d)
    }

    @Test
    fun statistikEinnahmenFarbenSindDeutlichUnterscheidbarOhneRotGruen() {
        val signalGruen = Color(0xFF02CA50)
        val signalRot = Color(0xFFFF3D47)

        // Einzahlungen und Ertraege muessen sich stark unterscheiden (nicht beide Tuerkis)
        val einzahlungen = StatColors.forId("DEPOSITS", 0)
        val ertraege = StatColors.forId("EARNINGS", 1)
        assertTrue("Einzahlungen und Ertraege zu aehnlich (RGB ${rgbAbstand(einzahlungen, ertraege)})", rgbAbstand(einzahlungen, ertraege) >= 0.35)
        assertTrue("Einzahlungen und Ertraege zu aehnlicher Farbton (${farbtonAbstand(einzahlungen, ertraege)}°)", farbtonAbstand(einzahlungen, ertraege) >= 60.0)

        // Alle Kategorien in Einnahmen, Ertraege, Ausgaben, Investments und Hauptebene pruefen
        val gruppen = listOf(
            listOf("INCOME", "EXPENSES", "INVESTMENTS"),
            listOf("SALES", "DEPOSITS", "EARNINGS", "REFUNDS", "TAX_REFUNDS"),
            listOf("DIVIDENDS", "INTEREST"),
            listOf("FEES", "TAXES", "WITHDRAWALS"),
            listOf("PURCHASES", "PLANS"),
        )
        for (gruppe in gruppen) {
            val farben = gruppe.mapIndexed { i, id -> id to StatColors.forId(id, i) }
            // Keine Rot/Gruen-Signalfarben und guter Kontrast in Hell- und Dunkelmodus
            for ((id, c) in farben) {
                assertTrue("$id zu nah an Signal-Gruen", rgbAbstand(c, signalGruen) >= 0.30)
                assertTrue("$id zu nah an Signal-Rot", rgbAbstand(c, signalRot) >= 0.30)
                assertTrue("$id Kontrast auf Schwarz >= 3:1 (war ${kontrast(c, Color.Black)})", kontrast(c, Color.Black) >= 3.0f)
                assertTrue("$id Kontrast auf Weiss >= 3:1 (war ${kontrast(c, Color.White)})", kontrast(c, Color.White) >= 3.0f)
            }
            // Keine zwei benachbarten Kategorien in aehnlichem Ton
            for (i in 0 until farben.lastIndex) {
                val (idA, cA) = farben[i]
                val (idB, cB) = farben[i + 1]
                assertTrue("$idA und $idB zu aehnlich (RGB ${rgbAbstand(cA, cB)})", rgbAbstand(cA, cB) >= 0.25)
                assertTrue("$idA und $idB zu aehnlicher Farbton (${farbtonAbstand(cA, cB)}°)", farbtonAbstand(cA, cB) >= 40.0)
            }
        }
    }

    @Test
    fun eigentuemerBalkenFarbenSindInHellUndDunkelGutUnterscheidbar() {
        for (dunkel in listOf(true, false)) {
            val hintergrund = if (dunkel) Color.Black else Color.White
            val (inst, ins, rest) = AnteilsFarben.halterFarben(dunkel)
            val modus = if (dunkel) "Dunkelmodus" else "Hellmodus"
            assertTrue("$modus: Institutionen Kontrast >= 3:1", kontrast(inst, hintergrund) >= 3.0f)
            assertTrue("$modus: Insider Kontrast >= 3:1", kontrast(ins, hintergrund) >= 3.0f)
            assertTrue("$modus: Uebrige Kontrast >= 3:1", kontrast(rest, hintergrund) >= 3.0f)
            assertTrue("$modus: Institutionen vs Insider zu aehnlich", rgbAbstand(inst, ins) >= 0.25)
            assertTrue("$modus: Institutionen vs Insider Farbton >= 60°", farbtonAbstand(inst, ins) >= 60.0)
            assertTrue("$modus: Institutionen vs Uebrige zu aehnlich", rgbAbstand(inst, rest) >= 0.15)
            assertTrue("$modus: Insider vs Uebrige zu aehnlich", rgbAbstand(ins, rest) >= 0.15)
        }
    }
}
