package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Widerspruch.Art
import app.tryfolio.engine.Widerspruch.Grund
import app.tryfolio.engine.Widerspruch.Treiber
import app.tryfolio.i18n.Widerspruch081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Widersprueche auf der Wertpapierseite: Sondersituation, Ausreisserjahr, Grund der Finanzen-Zeile, Bilanz aus einer Logik,
// Altman je Branche, Mindestumsatz der Optionen, Texte in beiden Sprachen.
class Fassung081WiderspruchTest {

    private fun jahr(j: Int, netto: Double?, ebit: Double? = null, abschreibungen: Double? = null, bilanzsumme: Double? = null) =
        Qualitaet.Jahr(ende = "$j-12-31", nettogewinn = netto, ebit = ebit, abschreibungen = abschreibungen, bilanzsumme = bilanzsumme)

    private fun reihe(vararg gewinne: Double) = gewinne.mapIndexed { i, g -> jahr(2020 + i, g) }

    // ---------------------------------------------------------------- Sondersituation

    @Test fun verlustNachGewinnjahren() {
        // Gewinne 500, 520, 480, 450 und dann ein Verlust von 1500: Sondersituation mit Median 490 der Vorjahre
        val s = Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0, 450.0, -1500.0))
        assertNotNull(s)
        assertTrue(s!!.verlust)
        assertEquals(2024, s.jahr)
        assertEquals(490.0, s.median, 1e-9)
        assertEquals(1.0 + 1500.0 / 490.0, s.unterMedian, 1e-9)
        assertFalse(s.abschreibungen)
        assertFalse(s.betriebsgewinn)
    }

    @Test fun gewinneinbruchOhneVerlust() {
        val s = Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0, 450.0, 150.0))!!
        assertEquals(setOf(Art.EINBRUCH), s.arten)
        assertEquals(1.0 - 150.0 / 490.0, s.unterMedian, 1e-9)
        // knapp unter dem Median ist kein Einbruch
        assertNull(Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0, 450.0, 400.0)))
    }

    @Test fun normaleJahreUndZuWenigGewinnjahreSindKeineSondersituation() {
        assertNull(Widerspruch.sondersituation(reihe(100.0, 110.0, 120.0, 130.0)))
        // nur ein Gewinnjahr vor dem Verlust: das ist keine Sondersituation nach Gewinnjahren
        assertNull(Widerspruch.sondersituation(reihe(-50.0, -20.0, 80.0, -300.0)))
        // zu kurze Reihe
        assertNull(Widerspruch.sondersituation(reihe(100.0, -300.0)))
        // Verlustfirma, die immer Verlust macht
        assertNull(Widerspruch.sondersituation(reihe(-10.0, -20.0, -30.0, -40.0, -50.0)))
    }

    @Test fun grosseEinmalposten() {
        // Abschreibungen springen von 50 auf 400 (Bilanzsumme 5000, zwei Prozent sind 100), der Gewinn liegt unter dem Median
        val j = listOf(
            jahr(2020, 500.0, abschreibungen = 50.0, bilanzsumme = 5000.0), jahr(2021, 520.0, abschreibungen = 50.0, bilanzsumme = 5000.0),
            jahr(2022, 480.0, abschreibungen = 50.0, bilanzsumme = 5000.0), jahr(2023, 300.0, abschreibungen = 400.0, bilanzsumme = 5000.0),
        )
        val s = Widerspruch.sondersituation(j)!!
        assertTrue(Art.EINMALPOSTEN in s.arten)
        assertTrue(s.abschreibungen)
        // Verlust bei positivem Betriebsergebnis: Sonderposten unter dem Betriebsergebnis
        val b = Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0).dropLast(0) + jahr(2023, -100.0, ebit = 200.0))!!
        assertTrue(b.betriebsgewinn)
        assertTrue(b.verlust)
        // Kleine Abschreibungen im Verhaeltnis zur Bilanz zaehlen nicht
        val klein = listOf(
            jahr(2020, 500.0, abschreibungen = 5.0, bilanzsumme = 90000.0), jahr(2021, 520.0, abschreibungen = 5.0, bilanzsumme = 90000.0),
            jahr(2022, 480.0, abschreibungen = 5.0, bilanzsumme = 90000.0), jahr(2023, 300.0, abschreibungen = 20.0, bilanzsumme = 90000.0),
        )
        assertNull(Widerspruch.sondersituation(klein))
    }

    // ---------------------------------------------------------------- Ausreisserjahr, zwei Lesarten

    @Test fun ausreisserAmAnfangZeigtBeideLesarten() {
        // Verlustjahr am Anfang: mit ihm ist das Wachstum nicht berechenbar, ohne ihn 3,8 Prozent pro Jahr (500 auf 580 in vier Jahren)
        val l = Widerspruch.lesarten(reihe(-300.0, 500.0, 520.0, 540.0, 560.0, 580.0))!!
        assertEquals(2020, l.jahr)
        assertNull(l.mit)
        assertEquals(((580.0 / 500.0).let { Math.pow(it, 0.25) }) * 100.0 - 100.0, l.ohne!!, 1e-9)
        assertEquals(540.0, l.medianOhne, 1e-9)
    }

    @Test fun ausreisserAmEnde() {
        val l = Widerspruch.lesarten(reihe(500.0, 520.0, 480.0, 450.0, 470.0, -1500.0))!!
        assertEquals(2025, l.jahr)
        assertNull(l.mit)
        assertNotNull(l.ohne)
        assertTrue(l.ohne!! < 0)
    }

    @Test fun keinAusreisserKeineLesarten() {
        assertNull(Widerspruch.lesarten(reihe(100.0, 110.0, 121.0, 133.0, 146.0, 161.0)))
        // zwei Ausreisser: keine eindeutige Lesart
        assertNull(Widerspruch.lesarten(reihe(-300.0, 500.0, 520.0, 540.0, -400.0, 580.0)))
        assertNull(Widerspruch.lesarten(reihe(100.0, 120.0, 130.0)))
    }

    // ---------------------------------------------------------------- Finanzen-Zeile mit Grund

    @Test fun ausreisserSetztKeinRotesKreuz() {
        // Umsatz +2 Prozent, Gewinn von 450 auf minus 1500: ohne Sondersituation Rot mit Grund Verlust
        val rot = Widerspruch.urteil(2.0, -433.0, -1500.0, 450.0, sonder = false)!!
        assertEquals(Ampel.ROT, rot.ampel)
        assertEquals(listOf(Grund.VERLUST), rot.gruende)
        // mit Sondersituation Gelb, der Grund ist das Ausreisserjahr
        val gelb = Widerspruch.urteil(2.0, -433.0, -1500.0, 450.0, sonder = true)!!
        assertEquals(Ampel.GELB, gelb.ampel)
        assertEquals(listOf(Grund.AUSREISSER), gelb.gruende)
    }

    @Test fun fallenderUmsatzBleibtRotAuchBeiSondersituation() {
        val u = Widerspruch.urteil(-8.0, -433.0, -1500.0, 450.0, sonder = true)!!
        assertEquals(Ampel.ROT, u.ampel)
        assertTrue(Grund.UMSATZ_FAELLT in u.gruende)
        assertFalse(Grund.AUSREISSER in u.gruende)
    }

    @Test fun jedeAmpelAusserGruenNenntGrund() {
        val faelle = listOf(
            Triple(10.0, 5.0, "gruen"), Triple(2.0, 5.0, "gelb"), Triple(10.0, -5.0, "gelb"), Triple(-5.0, 5.0, "rot"),
            Triple(10.0, -30.0, "rot"), Triple(0.0, 0.0, "gelb"),
        )
        faelle.forEach { (u, g, erwartet) ->
            val x = Widerspruch.urteil(u, g, if (g < 0) 80.0 else 100.0, 100.0, sonder = false)!!
            val ampel = when (erwartet) { "gruen" -> Ampel.GRUEN; "gelb" -> Ampel.GELB; else -> Ampel.ROT }
            assertEquals("$u $g", ampel, x.ampel)
            if (x.ampel == Ampel.GRUEN) assertTrue(x.gruende.isEmpty()) else assertTrue("$u $g", x.gruende.isNotEmpty())
        }
        assertNull(Widerspruch.urteil(null, null, null, null, sonder = false))
    }

    // ---------------------------------------------------------------- Bilanz aus einer Logik

    private fun piotroski(erfuellt: Int, von: Int = 9) = Qualitaet.Piotroski(
        "2024-12-31", "2023-12-31",
        Qualitaet.Punkt.entries.take(von).mapIndexed { i, p -> Qualitaet.Pruefung(p, i < erfuellt) },
    )

    private fun altman(zone: Qualitaet.Zone) = Qualitaet.Altman(2.0, zone, 0.0, 0.0, 0.0, 0.0, 0.0)

    @Test fun bilanzZeileUndPiotroskiFolgenDerselbenLogik() {
        // Alle Kombinationen aus Piotroski-Stufe und Altman-Zone: die Zeile ist so, wie Bewertungsblick.bilanz sie rechnet,
        // und jeder Treiber stammt aus derselben Stufe wie die Karte
        listOf(9, 5, 1).forEach { punkte ->
            Qualitaet.Zone.entries.forEach { zone ->
                val f = piotroski(punkte)
                val z = altman(zone)
                val b = Bewertungsblick.bilanz(f, z)!!
                val lage = Widerspruch.bilanzLage(f, z, false)!!
                assertEquals(b.ampel, lage.ampel)
                val stufe = Qualitaet.stufe(f)!!
                assertTrue(lage.treiber.any { it.name == "PIOTROSKI_" + stufe.name })
                assertTrue(lage.treiber.any { it.name == "ALTMAN_" + zone.name })
                // Gruen ohne schlechten Treiber, Rot mit mindestens einem
                if (lage.ampel == Ampel.GRUEN) assertTrue(lage.treiber.none { it.gut == false })
                if (lage.ampel == Ampel.ROT) assertTrue(lage.treiber.any { it.gut == false })
            }
        }
    }

    @Test fun kritischeSchuldenHebenGruenAufGelbUndStehenInDerZeile() {
        val f = piotroski(9)
        val z = altman(Qualitaet.Zone.SICHER)
        assertEquals(Ampel.GRUEN, Widerspruch.bilanzLage(f, z, false)!!.ampel)
        val s = Widerspruch.bilanzLage(f, z, true)!!
        assertEquals(Ampel.GELB, s.ampel)
        assertTrue(Treiber.SCHULDEN_KRITISCH in s.treiber)
        // ein rotes Ergebnis bleibt rot
        assertEquals(Ampel.ROT, Widerspruch.bilanzLage(piotroski(1), z, true)!!.ampel)
        assertNull(Widerspruch.bilanzLage(null, null, true))
    }

    @Test fun piotroskiMitWenigPruefbarenPunktenIstNichtSchwach() {
        // Unter sechs pruefbaren Punkten gibt es keine Stufe: weder Treiber noch rote Ampel aus Piotroski
        val f = piotroski(2, von = 5)
        assertNull(Qualitaet.stufe(f))
        val l = Widerspruch.bilanzLage(f, altman(Qualitaet.Zone.SICHER), false)!!
        assertTrue(l.treiber.none { it.name.startsWith("PIOTROSKI") })
        assertEquals(Ampel.GRUEN, l.ampel)
    }

    // ---------------------------------------------------------------- Altman je Branche

    @Test fun altmanFassungJeBranche() {
        val g = Widerspruch::altmanGeltung
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Basic Materials", "Specialty Chemicals"))
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Industrials", "Specialty Industrial Machinery"))
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Consumer Cyclical", "Auto Manufacturers"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Cyclical", "Specialty Retail"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Defensive", "Grocery Stores"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Cyclical", "Auto & Truck Dealerships"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Industrials", "Industrial Distribution"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Communication Services", "Telecom Services"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Technology", "Software - Application"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Utilities", "Utilities - Regulated Electric"))
        // Finanzwerte und Immobilien gar nicht
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Financial Services", "Banks - Regional"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Financial Services", "Insurance - Life"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Real Estate", "REIT - Retail"))
    }

    @Test fun altmanZonenJeFassung() {
        // Z 2,0 ist bei der Industriefassung Grauzone, 1,5 gefaehrdet; bei Nicht-Industrie reicht 1,5 fuer die Grauzone
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.0, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Qualitaet.zone(1.5, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(1.5, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(3.0, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.5, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(2.7, Qualitaet.Fassung.ANDERE))
    }

    @Test fun altmanFuerFinanzwerteWirdNichtGerechnet() {
        val jahre = listOf(
            Qualitaet.Jahr(
                ende = "2024-12-31", bilanzsumme = 1000.0, verbindlichkeiten = 600.0, betriebskapital = 100.0, gewinnruecklagen = 200.0,
                ebit = 80.0, umsatz = 500.0,
            ),
        )
        assertNull(Bewertungsmodelle.pruefung(jahre, 900.0, "Financial Services", "Banks - Regional").altman)
        assertNull(Bewertungsmodelle.pruefung(jahre, 900.0, "Real Estate", "REIT - Retail").altman)
        val industrie = Bewertungsmodelle.pruefung(jahre, 900.0, "Industrials", "Specialty Industrial Machinery").altman
        assertEquals(Qualitaet.Fassung.HERSTELLER, industrie!!.fassung)
        val handel = Bewertungsmodelle.pruefung(jahre, 900.0, "Consumer Cyclical", "Specialty Retail").altman
        assertEquals(Qualitaet.Fassung.ANDERE, handel!!.fassung)
    }

    // ---------------------------------------------------------------- Optionsumsatz

    @Test fun optionsanteilErstAbMindestumsatz() {
        assertFalse(Optionsanalyse.genugHandel(Optionsanalyse.MIN_UMSATZ - 1))
        assertTrue(Optionsanalyse.genugHandel(Optionsanalyse.MIN_UMSATZ))
        // bei offenen Kontrakten liegt die Schwelle hoeher
        assertFalse(Optionsanalyse.genugHandel(Optionsanalyse.MIN_OFFEN - 1, offen = true))
        assertTrue(Optionsanalyse.genugHandel(Optionsanalyse.MIN_OFFEN, offen = true))
        assertFalse(Optionsanalyse.genugHandel(0))
    }

    @Test fun ergebnisMeldetGesamtumsatzDerKette() {
        val jetzt = 1_700_000_000L
        fun k(call: Boolean, umsatz: Long) = Optionsanalyse.Kontrakt(
            call = call, strike = 100.0, verfall = jetzt + 10 * 86_400L, letzter = 1.0, geld = 0.9, brief = 1.1, umsatz = umsatz, offen = 100L,
            iv = 0.3, handel = jetzt,
        )
        // 30 Calls und 20 Puts: das Verhaeltnis gibt es, der Umsatz reicht aber nicht fuer eine Aussage
        val duenn = Optionsanalyse.auswerten(100.0, listOf(k(true, 30), k(false, 20)), jetzt)
        assertEquals(50L, duenn.umsatzGesamt)
        assertNotNull(duenn.pcrUmsatz)
        assertFalse(Optionsanalyse.genugHandel(duenn.umsatzGesamt))
        val dick = Optionsanalyse.auswerten(100.0, listOf(k(true, 3000), k(false, 2000)), jetzt)
        assertEquals(5000L, dick.umsatzGesamt)
        assertTrue(Optionsanalyse.genugHandel(dick.umsatzGesamt))
    }

    // ---------------------------------------------------------------- Trennung von Modellen und Analysten, Texte

    @Test fun modelleUndAnalystenStehenGetrenntMitQuelle() {
        listOf(true, false).forEach { de ->
            val m = Widerspruch081Texte.text(de, "w.kern.modelle", "X")
            val a = Widerspruch081Texte.text(de, "w.kern.analysten", "Y")
            assertTrue(m.contains("X") && a.contains("Y"))
            assertTrue(m != a)
            assertTrue(Widerspruch081Texte.text(de, "w.modelle.n", "7", "12").contains("7"))
            assertTrue(Widerspruch081Texte.text(de, "w.an.n", "12").contains("12"))
            assertTrue(Widerspruch081Texte.text(de, "w.stufe").isNotBlank())
        }
        assertTrue(Widerspruch081Texte.text(true, "w.kern.modelle", "X").startsWith("Eigene Modelle"))
        assertTrue(Widerspruch081Texte.text(true, "w.kern.analysten", "Y").startsWith("Analysten"))
    }

    @Test fun sondersatzNenntJahrUndGrundInBeidenSprachen() {
        val verlust = Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0, 450.0, -1500.0))!!
        val einbruch = Widerspruch.sondersituation(reihe(500.0, 520.0, 480.0, 450.0, 150.0))!!
        listOf(true, false).forEach { de ->
            val a = Widerspruch081Texte.sondersatz(de, verlust, "406 %")
            assertTrue(a.contains("2024"))
            assertFalse(a.contains("{"))
            val b = Widerspruch081Texte.sondersatz(de, einbruch, "69 %")
            assertTrue(b.contains("2024") && b.contains("69 %"))
            assertFalse(b.contains("{"))
        }
        val abschr = Widerspruch.Sonder(setOf(Art.EINMALPOSTEN), 2024, 100.0, 400.0, 0.75, abschreibungen = true, betriebsgewinn = false)
        assertTrue(Widerspruch081Texte.sondersatz(true, abschr, "75 %").contains("Abschreibungen"))
        assertTrue(Widerspruch081Texte.sondersatz(false, abschr, "75 %").contains("write-downs"))
    }

    @Test fun textschluesselGleichInBeidenSprachenUndOhneGedankenstriche() {
        assertEquals(Widerspruch081Texte.schluessel(true), Widerspruch081Texte.schluessel(false))
        listOf(true, false).forEach { de ->
            Widerspruch081Texte.schluessel(de).forEach { k ->
                val t = Widerspruch081Texte.text(de, k, "a", "b", "c", "d")
                assertTrue(k, t.isNotBlank())
                assertFalse(k, t.contains('—') || t.contains('–') || t.contains(" - "))
                // das Wort der Oberflaeche heisst nicht „Signale“
                assertFalse(k, t.contains("Signal"))
            }
        }
        // Zeitraeume stehen in den Titeln
        assertTrue(Widerspruch081Texte.text(true, "z.bewertung").contains("12 Monate"))
        assertTrue(Widerspruch081Texte.text(true, "b.titel", "2024").contains("Geschäftsjahr 2024"))
        assertTrue(Widerspruch081Texte.text(false, "b.titel", "2024").contains("fiscal year 2024"))
        assertEquals("Zu wenig Handel für eine Aussage", Widerspruch081Texte.text(true, "o.zuWenig"))
    }
}
