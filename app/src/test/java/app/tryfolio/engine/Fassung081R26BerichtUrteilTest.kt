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

    private fun modelsOf(vararg w: Double) = w.mapIndexed { i, v -> ExportDaten.ModellZeile("M$i", "$v USD", "", "", v) }

    private fun basisOf(modelle: List<ExportDaten.ModellZeile>, kurs: Double = 125.0, kurve: List<Double> = List(250) { 100.0 + it * 0.1 }): ExportDaten = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = kurs, stand = "22.11.2026 12:00", kurve = kurve,
        kurveZeit = List(kurve.size) { 1_760_000_000_000L + it * 86_400_000L },
        modelle = modelle,
        urteil = ExportDaten.Urteil("Kaufen", 200.0, 0.37, "Bewertung unter dem Modellwert", "Methode", stufe = Bewertungsmodelle.Einstufung.KAUFEN, grund = "Warum Kaufen: Marge +37 %, nötig sind +21 %.", anzahl = modelle.size),
    )

    private fun textsOf(d: ExportDaten, de: Boolean = true) = ExportBericht.shortOverview(d, de).first().befehle.filterIsInstance<SeitenText>().map { it.text }

    @Test fun dispersionAboveFiveWeakensTheVerdict() {
        val breit = basisOf(modelsOf(36.94, 100.0, 200.0, 454.33))
        // [0.90] from four values on Q3 divided by Q1: Q1 = 36.94 + 0.75 * (100 - 36.94), Q3 = 200 + 0.25 * (454.33 - 200)
        assertEquals((200.0 + 0.25 * (454.33 - 200.0)) / (36.94 + 0.75 * (100.0 - 36.94)), ExportBericht.dispersionOf(breit)!!, 1e-9)
        assertTrue(ExportBericht.isInconsistent(breit))
        assertEquals("Uneinheitlich", ExportBericht.ratingDisplay(breit, true))
        assertEquals("Mixed", ExportBericht.ratingDisplay(breit, false))
        for (de in listOf(true, false)) {
            val t = textsOf(breit, de)
            assertTrue(t.contains(ExportTexte.text(de, "urteil.uneinheitlich")))
            assertFalse(t.contains("Kaufen"))
            assertTrue(t.any { it.contains(ExportTexte.text(de, "urteil.hinweis")) })
        }
        // exactly 5-fold and below, the rating of the rules stays
        val schmal = basisOf(modelsOf(40.0, 100.0, 200.0))
        assertFalse(ExportBericht.isInconsistent(schmal))
        assertEquals("Kaufen", ExportBericht.ratingDisplay(schmal, true))
        assertTrue(textsOf(schmal).contains("Kaufen"))
        // only positive values count, without two values no spread
        assertEquals(3.0, ExportBericht.dispersionOf(basisOf(modelsOf(-5.0, 10.0, 30.0)))!!, 1e-9)
        assertNull(ExportBericht.dispersionOf(basisOf(modelsOf(10.0))))
    }

    @Test fun noAdviceNoteAtMostTwiceOnSummary() {
        for (de in listOf(true, false)) {
            val k = textsOf(basisOf(modelsOf(40.0, 100.0, 200.0)), de)
            val wort = if (de) "Keine Anlageberatung" else "Not investment advice"
            assertTrue(k.count { it.contains(wort) } in 1..2)
        }
    }

    private fun analystData(kurs: Double, tief: Double, kurve: List<Double>) = ExportDaten(
        symbol = "TST", name = "T", waehrung = "USD", kurs = kurs, kurve = kurve, kurveZeit = List(kurve.size) { 1_760_000_000_000L + it * 86_400_000L },
        analysten = ExportDaten.Analysten(20, 2.0, tief, 240.0, 300.0),
    )

    @Test fun targetsMayBeOutdated() {
        val flach = List(120) { 125.0 }
        // price below the lowest target
        assertTrue(ExportBericht.areTargetsStale(analystData(125.0, 160.0, flach)))
        // price above the lowest target, no decline
        assertFalse(ExportBericht.areTargetsStale(analystData(125.0, 100.0, flach)))
        // decline in the last month by more than 15 %
        val fall = List(90) { 150.0 } + List(31) { 150.0 - it * 1.2 }
        val d = analystData(fall.last(), 100.0, fall)
        assertTrue(ExportBericht.monthlyDecline(d)!! < -0.15)
        assertTrue(ExportBericht.areTargetsStale(d))
        // a decline of 10 % is not enough
        val sanft = List(90) { 150.0 } + List(31) { 150.0 - it * 0.5 }
        assertFalse(ExportBericht.areTargetsStale(analystData(sanft.last(), 100.0, sanft)))
        for (de in listOf(true, false)) assertTrue(textsOf(analystData(125.0, 160.0, flach), de).contains(ExportTexte.text(de, "an.veraltet")))
        assertFalse(textsOf(analystData(125.0, 100.0, flach)).contains(ExportTexte.text(true, "an.veraltet")))
    }

    private fun pointOf(dafuer: Boolean, g: Double, text: String, schluessel: String = "") = ExportDaten.WaagePunkt(dafuer, g, text, schluessel)

    @Test fun listOnPageOneFollowsTheBalance() {
        val waage = ExportDaten.WaageDaten(
            10,
            listOf(
                pointOf(true, 1.5, "Pro A"), pointOf(true, 1.0, "Pro B"), pointOf(true, 2.0, "Pro C"), pointOf(true, 0.5, "Pro D"), pointOf(true, 3.0, "Pro E"),
                pointOf(false, 0.5, "Kontra A"), pointOf(false, 2.0, "Kontra B"),
            ),
        )
        // price 48 % below the high: the ongoing decline is added as a counterargument
        val kurve = List(200) { 250.0 } + List(51) { 250.0 - it * 2.4 }
        val d = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = kurve.last(), kurve = kurve, waage = waage)
        val s = ExportSchnellblick.calculate(d, true)
        assertEquals(listOf("Pro E", "Pro C", "Pro A", "Pro B"), s.pro)
        assertEquals(3, s.kontra.size)
        assertEquals("Kontra B", s.kontra[0])
        assertTrue(s.kontra.contains(ExportTexte.text(true, "pk.kursrueckgang", listOf("48 %"))))
        // if the scale already names the decline, it does not appear twice
        val mitRueckgang = ExportDaten.WaageDaten(10, waage.punkte + pointOf(false, 1.0, "Kurs 48 % unter dem Jahreshoch", "WEIT_UNTER_HOCH"))
        val s2 = ExportSchnellblick.calculate(ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = kurve.last(), kurve = kurve, waage = mitRueckgang), true)
        assertEquals(3, s2.kontra.size)
        assertFalse(s2.kontra.contains(ExportTexte.text(true, "pk.kursrueckgang", listOf("48 %"))))
        // no strong decline: only the points of the scale
        val ruhig = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = 100.0, kurve = List(250) { 100.0 + it * 0.1 }, waage = waage)
        assertEquals(2, ExportSchnellblick.calculate(ruhig, true).kontra.size)
        assertNotNull(ExportBericht.declineFromHigh(d))
        assertTrue(ExportBericht.declineFromHigh(d)!! <= ExportBericht.RUECKGANG_STARK)
    }

    @Test fun insiderCountNamesPeopleFilingsAndLargest() {
        val zeilen = (1..6).map { ExportDaten.InsiderZeile("2026-0$it-10", if (it <= 4) "Anna Alt" else "Ben Neu", "CEO", false, if (it == 1) 1.5e9 else 1e6, "USD") }
        val d = ExportDaten(symbol = "T", name = "T", insider = zeilen)
        val z = ExportBericht.insiderCounts(d, true)
        assertEquals(6, z.meldungenVerkauf)
        assertEquals(2, z.personenVerkauf)
        assertEquals(0, z.meldungenKauf)
        assertTrue(z.groessterVerkauf.startsWith("1,5") && z.groessterVerkauf.endsWith(" USD"))
        assertEquals("1 Meldung", ExportBericht.filingCountText(1, true))
        assertEquals("31 Meldungen", ExportBericht.filingCountText(31, true))
        assertEquals("11 Personen", ExportBericht.personCountText(11, true))
        assertEquals("1 person", ExportBericht.personCountText(1, false))
        val k = ExportSchnellblick.calculate(d, true).kontra
        assertEquals(1, k.size)
        assertTrue(k[0].contains("6 Meldungen") && k[0].contains("2 Personen") && k[0].contains("größter Verkäufer 1,50 Mrd. USD"))
    }
}
