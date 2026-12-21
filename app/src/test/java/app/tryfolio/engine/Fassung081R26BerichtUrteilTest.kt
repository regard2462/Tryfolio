package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 26 (reviewer findings): spread of the models weakens the verdict, analyst targets carry the note "veraltet" (outdated), the list on
// page 1 follows the scale and names an ongoing strong price decline.
class Fassung081R26BerichtUrteilTest {

    private fun modelle(vararg w: Double) = w.mapIndexed { i, v -> ExportDaten.ModellZeile("M$i", "$v USD", "", "", v) }

    private fun basis(modelle: List<ExportDaten.ModellZeile>, kurs: Double = 125.0, kurve: List<Double> = List(250) { 100.0 + it * 0.1 }): ExportDaten = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = kurs, stand = "22.11.2026 12:00", kurve = kurve,
        kurveZeit = List(kurve.size) { 1_760_000_000_000L + it * 86_400_000L },
        modelle = modelle,
        urteil = ExportDaten.Urteil("Kaufen", 200.0, 0.37, "Bewertung unter dem Modellwert", "Methode", stufe = Bewertungsmodelle.Einstufung.KAUFEN, grund = "Warum Kaufen: Marge +37 %, nötig sind +21 %.", anzahl = modelle.size),
    )

    private fun texte(d: ExportDaten, de: Boolean = true) = ExportBericht.kurzuebersicht(d, de).first().befehle.filterIsInstance<SeitenText>().map { it.text }

    @Test fun streuungUeberFuenfSchwaechtDasUrteilAb() {
        val breit = basis(modelle(36.94, 100.0, 200.0, 454.33))
        // [0.90] from four values on Q3 divided by Q1: Q1 = 36.94 + 0.75 * (100 - 36.94), Q3 = 200 + 0.25 * (454.33 - 200)
        assertEquals((200.0 + 0.25 * (454.33 - 200.0)) / (36.94 + 0.75 * (100.0 - 36.94)), ExportBericht.streuung(breit)!!, 1e-9)
        assertTrue(ExportBericht.uneinheitlich(breit))
        assertEquals("Uneinheitlich", ExportBericht.einstufungAnzeige(breit, true))
        assertEquals("Mixed", ExportBericht.einstufungAnzeige(breit, false))
        for (de in listOf(true, false)) {
            val t = texte(breit, de)
            assertTrue(t.contains(ExportTexte.text(de, "urteil.uneinheitlich")))
            assertFalse(t.contains("Kaufen"))
            assertTrue(t.any { it.contains(ExportTexte.text(de, "urteil.hinweis")) })
        }
        // exactly 5-fold and below, the rating of the rules stays
        val schmal = basis(modelle(40.0, 100.0, 200.0))
        assertFalse(ExportBericht.uneinheitlich(schmal))
        assertEquals("Kaufen", ExportBericht.einstufungAnzeige(schmal, true))
        assertTrue(texte(schmal).contains("Kaufen"))
        // only positive values count, without two values no spread
        assertEquals(3.0, ExportBericht.streuung(basis(modelle(-5.0, 10.0, 30.0)))!!, 1e-9)
        assertNull(ExportBericht.streuung(basis(modelle(10.0))))
    }

    @Test fun keineAnlageberatungHoechstensZweimalAufDerKurzuebersicht() {
        for (de in listOf(true, false)) {
            val k = texte(basis(modelle(40.0, 100.0, 200.0)), de)
            val wort = if (de) "Keine Anlageberatung" else "Not investment advice"
            assertTrue(k.count { it.contains(wort) } in 1..2)
        }
    }

    private fun analystenDaten(kurs: Double, tief: Double, kurve: List<Double>) = ExportDaten(
        symbol = "TST", name = "T", waehrung = "USD", kurs = kurs, kurve = kurve, kurveZeit = List(kurve.size) { 1_760_000_000_000L + it * 86_400_000L },
        analysten = ExportDaten.Analysten(20, 2.0, tief, 240.0, 300.0),
    )

    @Test fun zieleKoennenVeraltetSein() {
        val flach = List(120) { 125.0 }
        // price below the lowest target
        assertTrue(ExportBericht.zieleVeraltet(analystenDaten(125.0, 160.0, flach)))
        // price above the lowest target, no decline
        assertFalse(ExportBericht.zieleVeraltet(analystenDaten(125.0, 100.0, flach)))
        // decline in the last month by more than 15 %
        val fall = List(90) { 150.0 } + List(31) { 150.0 - it * 1.2 }
        val d = analystenDaten(fall.last(), 100.0, fall)
        assertTrue(ExportBericht.monatsRueckgang(d)!! < -0.15)
        assertTrue(ExportBericht.zieleVeraltet(d))
        // a decline of 10 % is not enough
        val sanft = List(90) { 150.0 } + List(31) { 150.0 - it * 0.5 }
        assertFalse(ExportBericht.zieleVeraltet(analystenDaten(sanft.last(), 100.0, sanft)))
        for (de in listOf(true, false)) assertTrue(texte(analystenDaten(125.0, 160.0, flach), de).contains(ExportTexte.text(de, "an.veraltet")))
        assertFalse(texte(analystenDaten(125.0, 100.0, flach)).contains(ExportTexte.text(true, "an.veraltet")))
    }

    private fun punkt(dafuer: Boolean, g: Double, text: String, schluessel: String = "") = ExportDaten.WaagePunkt(dafuer, g, text, schluessel)

    @Test fun listeAufSeiteEinsFolgtDerWaage() {
        val waage = ExportDaten.WaageDaten(
            10,
            listOf(
                punkt(true, 1.5, "Pro A"), punkt(true, 1.0, "Pro B"), punkt(true, 2.0, "Pro C"), punkt(true, 0.5, "Pro D"), punkt(true, 3.0, "Pro E"),
                punkt(false, 0.5, "Kontra A"), punkt(false, 2.0, "Kontra B"),
            ),
        )
        // price 48 % below the high: the ongoing decline is added as a counterargument
        val kurve = List(200) { 250.0 } + List(51) { 250.0 - it * 2.4 }
        val d = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = kurve.last(), kurve = kurve, waage = waage)
        val s = ExportSchnellblick.berechnen(d, true)
        assertEquals(listOf("Pro E", "Pro C", "Pro A", "Pro B"), s.pro)
        assertEquals(3, s.kontra.size)
        assertEquals("Kontra B", s.kontra[0])
        assertTrue(s.kontra.contains(ExportTexte.text(true, "pk.kursrueckgang", listOf("48 %"))))
        // if the scale already names the decline, it does not appear twice
        val mitRueckgang = ExportDaten.WaageDaten(10, waage.punkte + punkt(false, 1.0, "Kurs 48 % unter dem Jahreshoch", "WEIT_UNTER_HOCH"))
        val s2 = ExportSchnellblick.berechnen(ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = kurve.last(), kurve = kurve, waage = mitRueckgang), true)
        assertEquals(3, s2.kontra.size)
        assertFalse(s2.kontra.contains(ExportTexte.text(true, "pk.kursrueckgang", listOf("48 %"))))
        // no strong decline: only the points of the scale
        val ruhig = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = 100.0, kurve = List(250) { 100.0 + it * 0.1 }, waage = waage)
        assertEquals(2, ExportSchnellblick.berechnen(ruhig, true).kontra.size)
        assertNotNull(ExportBericht.rueckgangVomHoch(d))
        assertTrue(ExportBericht.rueckgangVomHoch(d)!! <= ExportBericht.RUECKGANG_STARK)
    }

    @Test fun insiderZaehlungNenntPersonenMeldungenUndGroessten() {
        val zeilen = (1..6).map { ExportDaten.InsiderZeile("2026-0$it-10", if (it <= 4) "Anna Alt" else "Ben Neu", "CEO", false, if (it == 1) 1.5e9 else 1e6, "USD") }
        val d = ExportDaten(symbol = "T", name = "T", insider = zeilen)
        val z = ExportBericht.insiderZahlen(d, true)
        assertEquals(6, z.meldungenVerkauf)
        assertEquals(2, z.personenVerkauf)
        assertEquals(0, z.meldungenKauf)
        assertTrue(z.groessterVerkauf.startsWith("1,5") && z.groessterVerkauf.endsWith(" USD"))
        assertEquals("1 Meldung", ExportBericht.meldungenText(1, true))
        assertEquals("31 Meldungen", ExportBericht.meldungenText(31, true))
        assertEquals("11 Personen", ExportBericht.personenText(11, true))
        assertEquals("1 person", ExportBericht.personenText(1, false))
        val k = ExportSchnellblick.berechnen(d, true).kontra
        assertEquals(1, k.size)
        assertTrue(k[0].contains("6 Meldungen") && k[0].contains("2 Personen") && k[0].contains("größter Verkäufer 1,50 Mrd. USD"))
    }
}
