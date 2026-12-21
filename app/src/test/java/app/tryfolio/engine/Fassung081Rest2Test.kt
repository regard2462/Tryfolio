package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.FinderZufallTexte
import app.tryfolio.i18n.Rest2Texte
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.HintergrundThema
import app.tryfolio.ui.hochTiefAusKerzen
import app.tryfolio.ui.passtZuZiel
import app.tryfolio.ui.sprungZiele
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.81, second remainder round: high and low of the chart from high and low prices, „Nahe am Kurs“ with minimum proximity,
// plausibility limit of the valuation against its own history, minus sign in Fmt.num, texts (competitive advantage,
// Levermann, random portfolios, copy trading) in both languages and the Finanzwissen files (references, units, table of contents).
class Fassung081Rest2Test {

    @After
    fun zurueck() { I18n.lang = Lang.DE }

    // ------------------------------------------------------------ 127, 136: high and low from the candles

    private fun kerze(t: Long, hoch: Double, tief: Double, schluss: Double) = Candle(t, schluss, hoch, tief, schluss)

    @Test fun hochTiefNimmtHochUndTiefkurseDerKerzen() {
        val k = listOf(kerze(1, 26.0, 24.0, 25.0), kerze(2, 28.3, 25.0, 27.9), kerze(3, 27.0, 23.5, 24.5))
        val ht = hochTiefAusKerzen(k)!!
        assertEquals(1, ht.indexHoch)
        assertEquals(28.3, ht.hoch, 1e-12)
        assertEquals(2, ht.indexTief)
        assertEquals(23.5, ht.tief, 1e-12)
    }

    @Test fun hochTiefOhneHochkurseFaelltAufSchlusskurseZurueck() {
        // spark candles and sources without high and low: all four values equal the close
        val k = listOf(1.0, 2.0, 5.0, 3.0).mapIndexed { i, c -> Candle(i.toLong(), c, c, c, c) }
        val ht = hochTiefAusKerzen(k)!!
        assertEquals(2, ht.indexHoch)
        assertEquals(5.0, ht.hoch, 0.0)
        assertEquals(0, ht.indexTief)
        assertEquals(1.0, ht.tief, 0.0)
        // nonsensical values (high below the close, low above the close, NaN) do not count
        val kaputt = listOf(Candle(0, 10.0, 9.0, 11.0, 10.0), Candle(1, 10.0, Double.NaN, Double.NaN, 12.0), Candle(2, 10.0, 11.0, 9.5, 10.5))
        val h2 = hochTiefAusKerzen(kaputt)!!
        assertEquals(12.0, h2.hoch, 0.0)
        assertEquals(9.5, h2.tief, 0.0)
        assertNull(hochTiefAusKerzen(listOf(kerze(1, 4.0, 4.0, 4.0), kerze(2, 4.0, 4.0, 4.0))))
        assertNull(hochTiefAusKerzen(listOf(kerze(1, 4.0, 3.0, 3.5))))
    }

    // ------------------------------------------------------------ 156: near the price

    private data class Schein(val id: String, val strike: Double, val verfall: Long)

    @Test fun naheAmKursZeigtNurScheineInnerhalbDerMindestnaehe() {
        val liste = listOf(
            Schein("a485", 485.0, 3L) to 0.50, Schein("b390", 390.0, 3L) to 0.56, Schein("c377", 377.0, 3L) to 0.55,
            Schein("d360", 360.0, 3L) to 0.45, Schein("e150", 150.0, 3L) to 0.90,
        )
        val ids = DerivateListe.nahe(liste, 377.0, { it.strike }, { it.verfall }).map { it.first.id }
        // 485 lies 28.6 % above the price, 150 far below: both are missing
        assertEquals(listOf("c377", "b390", "d360"), ids)
        assertTrue(DerivateListe.istNahe(450.0, 377.0))
        assertFalse(DerivateListe.istNahe(485.0, 377.0))
        assertFalse(DerivateListe.istNahe(100.0, 0.0))
        assertFalse(DerivateListe.nurNachAbstand(liste, 377.0) { it.strike })
    }

    @Test fun ohneScheinInDerNaeheStehtDieListeNachAbstandUndDieUeberschriftSagtEs() {
        val fern = listOf(Schein("x", 485.0, 1L) to 0.5, Schein("y", 490.0, 1L) to 0.5, Schein("z", 560.0, 1L) to 0.4)
        val r = DerivateListe.nahe(fern, 377.0, { it.strike }, { it.verfall }).map { it.first.id }
        assertEquals(listOf("x", "y", "z"), r)
        assertTrue(DerivateListe.nurNachAbstand(fern, 377.0) { it.strike })
        assertFalse(DerivateListe.nurNachAbstand(emptyList<Pair<Schein, Double>>(), 377.0) { it.strike })
        val de = Rest2Texte.schluessel(true)
        assertTrue(app.tryfolio.i18n.Verstaendnis081Texte.schluessel(true).contains("dv.nachAbstand"))
        assertTrue(app.tryfolio.i18n.Verstaendnis081Texte.schluessel(false).contains("dv.nachAbstand"))
        assertTrue(de.isNotEmpty())
    }

    // ------------------------------------------------------------ 130a: plausibility limit

    @Test fun vielfacheUeberDerGrenzeSindNichtAussagekraeftig() {
        assertEquals(100.0, Historie078.obergrenze(Historie078.Art.EV_EBITDA), 0.0)
        assertEquals(200.0, Historie078.obergrenze(Historie078.Art.KGV), 0.0)
        assertFalse(Historie078.aussagekraeftig(Historie078.Art.EV_EBITDA, 320.7))
        assertTrue(Historie078.aussagekraeftig(Historie078.Art.EV_EBITDA, 24.1))
        assertTrue(Historie078.aussagekraeftig(Historie078.Art.KGV, 150.0))
        assertFalse(Historie078.aussagekraeftig(Historie078.Art.KGV, 450.0))
        assertFalse(Historie078.aussagekraeftig(Historie078.Art.KUV, Double.NaN))
        for (art in Historie078.Art.entries) for (de in listOf(true, false)) {
            val t = Rest2Texte.text(de, "hq.unp.${art.ordinal}", "100")
            assertTrue("$art $de", t.isNotBlank() && "100" in t && !t.contains("{0}"))
        }
    }

    // ------------------------------------------------------------ 169: minus sign

    @Test fun numTraegtDasEchteMinuszeichen() {
        I18n.lang = Lang.DE
        assertEquals("−0,45", Fmt.num(-0.45))
        assertEquals("−1.234,5", Fmt.num(-1234.5, 1))
        assertEquals("0,00", Fmt.num(-0.0001))
        assertEquals("12,30", Fmt.num(12.3))
        assertFalse(Fmt.num(-7.0, 0).contains('-'))
        I18n.lang = Lang.EN
        assertEquals("−1,234.5", Fmt.num(-1234.5, 1))
    }

    // ------------------------------------------------------------ 171, 132: texts

    @Test fun wettbewerbsvorteilStattMoat() {
        I18n.lang = Lang.DE
        assertEquals("Wettbewerbsvorteil\u00A0hoch", S.mmKurz("hoch"))
        assertEquals("Wettbewerbsvorteil", S.mmTitel)
        I18n.lang = Lang.EN
        assertEquals("Competitive advantage\u00A0high", S.mmKurz("high"))
        assertEquals("Competitive advantage", S.mmTitel)
    }

    @Test fun levermannNenntDenGrundOhneDurchschnittsKgv() {
        I18n.lang = Lang.DE
        assertTrue(S.levKurz("KGV_SCHNITT_KEINE", false).contains("drei Geschäftsjahre"))
        I18n.lang = Lang.EN
        assertTrue(S.levKurz("KGV_SCHNITT_KEINE", false).contains("three fiscal years"))
        assertEquals("", S.levKurz("KGV_SCHNITT", false))
    }

    // ------------------------------------------------------------ 172, 175: texts of the random portfolios and of copy trading

    @Test fun zufallsdepotsHabenEineIndexMarke() {
        for (de in listOf(true, false)) {
            val t = FinderZufallTexte.text(de, "indexMarke", listOf("S&P 500", "+12,9 %"))
            assertEquals("S&P 500 +12,9 %", t)
        }
    }

    @Test fun textDateiBeiderSprachenGleichUndOhneGedankenstrich() {
        assertEquals(Rest2Texte.schluessel(true), Rest2Texte.schluessel(false))
        assertTrue(Rest2Texte.schluessel(true).contains("cp.seitInfo"))
        for (k in Rest2Texte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Rest2Texte.text(de, k, "1", "2")
            assertTrue("$k $de leer", t.isNotBlank())
            assertFalse("$k $de Gedankenstrich", t.contains('—') || t.contains(" – "))
            assertFalse("$k $de Platzhalter", t.contains("{0}") || t.contains("{1}"))
        }
    }

    // ------------------------------------------------------------ Finanzwissen files

    private fun datei(pfad: String): File = listOf(
        File("src/main/assets/finanzwissen/$pfad"), File("app/src/main/assets/finanzwissen/$pfad"), File("../app/src/main/assets/finanzwissen/$pfad"),
    ).first { it.exists() }

    private fun text(pfad: String) = datei(pfad).readText(Charsets.UTF_8)

    @Test fun lektionenVerweisenNichtMehrAufModulnummern() {
        for (pfad in listOf("data/lektionen", "data/en/lektionen")) for (f in datei(pfad).listFiles()!!) {
            val t = f.readText(Charsets.UTF_8)
            assertFalse("${f.name} Modul-Nummer", Regex("""(Modul|[Mm]odule) \d+""").containsMatchIn(t))
        }
    }

    @Test fun diagrammeTragenEinheitenInBeidenSprachen() {
        for ((pfad, titel) in listOf(
            "data/lektionen/m19-l02.json" to "Wöchentliche US-Erstanträge auf Arbeitslosenhilfe",
            "data/en/lektionen/m19-l02.json" to "Weekly US initial claims for unemployment benefits",
            "data/lektionen/m19-l09.json" to "Shiller-CAPE des S&P 500 im historischen Vergleich",
            "data/en/lektionen/m19-l09.json" to "Shiller CAPE of the S&P 500 in historical comparison",
        )) {
            val t = text(pfad)
            val i = t.indexOf(titel)
            assertTrue("$pfad $titel", i >= 0)
            assertTrue("$pfad: Einheit fehlt", t.substring(i, minOf(t.length, i + titel.length + 60)).contains("yEinheit"))
        }
    }

    @Test fun auslandssteuerStehtNurInLektionSechs() {
        // the crediting of foreign tax belongs in „Quellensteuer und ausländische Broker“, not in the middle of „Verluste verrechnen“
        assertFalse(text("data/us/lektionen/m16-l04.json").contains("Anrechnung ausländischer Steuer"))
        assertFalse(text("data/en/us/lektionen/m16-l04.json").contains("Foreign tax credit"))
        assertTrue(text("data/us/lektionen/m16-l06.json").contains("Foreign Tax Credit"))
    }

    @Test fun sprungleisteSuchtSchluesselOhneLadeeintraege() {
        val ziele = sprungZiele()
        val struktur = ziele.first { it.thema == HintergrundThema.STRUKTUR }
        // the loaders without height stand before the sections: scrolling there would not be a jump
        assertFalse(passtZuZiel(struktur, "struktur-lader"))
        assertFalse(passtZuZiel(struktur, "konzern-lader"))
        assertTrue(passtZuZiel(struktur, "struktur-kern"))
        assertTrue(passtZuZiel(struktur, "konzern-titel"))
        val fuehrung = ziele.first { it.thema == HintergrundThema.FUEHRUNG }
        assertTrue(passtZuZiel(fuehrung, "insider-impreis"))
        assertTrue(passtZuZiel(fuehrung, "sec-eigen-kern"))
        assertTrue(passtZuZiel(fuehrung, "f144-kopf"))
        assertFalse(passtZuZiel(fuehrung, "f13-kern"))
        assertTrue(passtZuZiel(ziele.first { it.thema == HintergrundThema.HALTER }, "f13-kern"))
        val handelnde = ziele.first { it.thema == HintergrundThema.HANDELNDE }
        assertFalse(passtZuZiel(handelnde, "hintergrund-tor"))
        assertFalse(passtZuZiel(handelnde, "hintergrund-sprung"))
        assertFalse(passtZuZiel(handelnde, 5))
        // every identifier belongs to exactly one topic
        val ids = ziele.flatMap { it.ids }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(ziele.size, ziele.map { it.thema }.toSet().size)
    }

    @Test fun lektionKopfHatInhaltsuebersichtUndGlossarFensterWeiterfuehrendeLinks() {
        val ansichten = text("js/ansichten.js")
        assertTrue(ansichten.contains("inhaltsuebersicht") && ansichten.contains("querySelectorAll('h2')"))
        assertTrue(ansichten.contains("{0} Min. Lesezeit"))
        val app = text("js/app.js")
        assertTrue(app.contains("siehe-auch") && app.contains("weitere-lektionen"))
        val en = text("js/texte-en.js")
        for (k in listOf("\"Inhalt\":", "\"Weitere Lektionen zu diesem Begriff\":")) assertTrue(k, en.contains(k))
        assertNotNull(Regex("""\.inhalt-sprung""").find(text("css/app.css")))
    }

    @Test fun lektionDeutschlandKennzeichenBleibtFuerDieAktieAlsUnternehmensanteil() {
        // topic 6 lesson 1 has no US version: it stays marked as „Beschreibt Deutschland“ (describes Germany)
        assertFalse(datei("data/us/lektionen").listFiles()!!.any { it.name == "m06-l01.json" })
        assertTrue(text("data/kurs.json").contains("\"m06-l01\""))
    }
}
