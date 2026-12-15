package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// r29c (Prueferbefunde zu NVIDIA, Apple, ASR): Inhalt und Rechnung als reine Funktionen.
class Fassung082BerichtInhaltTest {

    private val jetzt = 1_795_000_000_000L // 18.11.2026

    // ------------------------------------------------------------ Veraltetes Quartal

    @Test fun quartalEndeAusBezeichnung() {
        // 4Q2017: letzter Tag 31.12.2017
        assertEquals(ExportAktuell.tagAusIso("2017-12-31"), QuartalFrische.endeTag("4Q2017"))
        assertEquals(ExportAktuell.tagAusIso("2026-09-30"), QuartalFrische.endeTag("3Q2026"))
        assertEquals(ExportAktuell.tagAusIso("2026-09-30"), QuartalFrische.endeTag("2026-09-30"))
        assertEquals(ExportAktuell.tagAusIso("2026-09-30"), QuartalFrische.endeTag("2026-09"))
        assertNull(QuartalFrische.endeTag("Q3 irgendwas"))
        assertNull(QuartalFrische.endeTag("5Q2026"))
        // Ende laut Anbieter geht vor der Bezeichnung
        assertEquals(1_700_000_000_000L / 86_400_000L, QuartalFrische.endeTag("4Q2017", 1_700_000_000_000L))
    }

    @Test fun quartalNachZweihundertTagenIstVeraltet() {
        val asr = MarketApi.FinPeriod("4Q2017", 0L, 824e6, 100e6)
        assertTrue(QuartalFrische.veraltet(asr, jetzt))
        assertTrue(QuartalFrische.veraltetReihe(listOf(MarketApi.FinPeriod("3Q2017", 0L, 800e6, 90e6), asr), jetzt))
        // 3. Quartal 2026 endet am 30.09.2026, 49 Tage vor dem Stichtag
        assertFalse(QuartalFrische.veraltet(MarketApi.FinPeriod("3Q2026", 0L, 1e9, 1e8), jetzt))
        // Grenze: 200 Tage nach Quartalsende zaehlt noch, 201 nicht
        val ende = ExportAktuell.tagAusIso("2026-03-31")!!
        assertFalse(QuartalFrische.veraltet(MarketApi.FinPeriod("1Q2026", 0L, 1.0, 1.0), (ende + 200) * 86_400_000L))
        assertTrue(QuartalFrische.veraltet(MarketApi.FinPeriod("1Q2026", 0L, 1.0, 1.0), (ende + 201) * 86_400_000L))
        // unlesbar oder leer: kein Beleg, nicht veraltet
        assertFalse(QuartalFrische.veraltet(MarketApi.FinPeriod("???", 0L, 1.0, 1.0), jetzt))
        assertFalse(QuartalFrische.veraltetReihe(emptyList(), jetzt))
    }

    private fun eingabe(q: MarketApi.FinPeriod?) = ExportAktuell.Eingabe(
        quartal = q, umsatzWachstum = 17.7, gewinnWachstum = 648.0, waehrung = "EUR", ausblick = null, erwartung = null,
        kurs = emptyList(), kursZeit = emptyList(), kursWaehrung = "EUR", nachrichten = emptyList(), jetztMs = jetzt, abruf = "18.11.2026",
    )

    @Test fun blockZeigtKeinVeraltetesQuartal() {
        for (de in listOf(true, false)) {
            val alt = ExportAktuell.berechnen(eingabe(MarketApi.FinPeriod("4Q2017", 0L, 824e6, 100e6)), de)!!
            // keine Betraege von 2017, nur die Veraenderung des Anbieters ohne Quartalsname, dazu der Hinweis
            assertEquals(2, alt.zeilen.size)
            assertTrue(alt.zeilen.none { it.first.contains("2017") || it.second.contains("824") })
            assertEquals(1, alt.absaetze.size)
            assertTrue(alt.absaetze[0].contains("2017"))
            val frisch = ExportAktuell.berechnen(eingabe(MarketApi.FinPeriod("3Q2026", 0L, 824e6, 100e6)), de)!!
            assertEquals(2, frisch.zeilen.size)
            assertTrue(frisch.zeilen[0].first.contains("2026"))
            assertTrue(frisch.zeilen[0].second.contains("17"))
            assertTrue(frisch.absaetze.isEmpty())
        }
    }

    @Test fun veraltetNachEndeLautAnbieter() {
        // ASR: Quartal laut Anbieter 30.06.2026, Grafik bis 4Q2017: die Veraenderung bleibt (141 Tage)
        assertFalse(QuartalFrische.veraltetMs(1_782_777_600_000L, jetzt))
        assertTrue(QuartalFrische.veraltetMs(1_700_000_000_000L - 300L * 86_400_000L, jetzt))
        assertFalse(QuartalFrische.veraltetMs(0L, jetzt))
    }

    // ------------------------------------------------------------ Urteil Uneinheitlich

    private fun uneinheitlichDaten(): ExportDaten {
        val m = listOf(36.94, 100.0, 200.0, 454.33).mapIndexed { i, v -> ExportDaten.ModellZeile("M$i", "$v USD", "", "", v) }
        return ExportDaten(
            symbol = "NVDA", name = "NVIDIA", waehrung = "USD", kurs = 125.0, modelle = m,
            urteil = ExportDaten.Urteil(
                "Kaufen", 200.0, 0.37, "Unterbewertet", "Methode", stufe = Bewertungsmodelle.Einstufung.KAUFEN, grund = "Warum Kaufen: Marge +37 %", anzahl = 4,
                grenzeKurz = "Unterbewertet heißt nicht, dass der Kurs steigt.", medianAussage = "Kaufen/Unterbewertet",
            ),
        )
    }

    @Test fun uneinheitlichNenntNurEinWort() {
        for (de in listOf(true, false)) {
            val d = uneinheitlichDaten()
            assertTrue(ExportBericht.uneinheitlich(d))
            val kurz = ExportBericht.kurzuebersicht(d, de).first().befehle.filterIsInstance<SeitenText>().map { it.text }
            val kein = if (de) "Unterbewertet" else "Undervalued"
            // Kopf und Einordnung sagen Uneinheitlich, die Einordnung des Medians steht nicht als Urteil da
            assertTrue(kurz.contains(ExportTexte.text(de, "urteil.uneinheitlich")))
            assertFalse(kurz.any { it.trim() == "Unterbewertet" })
            assertFalse(kurz.any { it.contains("Kaufen") && it.contains("Warum") })
            assertTrue(kein.isNotBlank())
            // der Satz zum Median steht genau einmal im Grund
            val grund = ExportBericht.grundAnzeige(d, de)
            assertTrue(grund.contains("Kaufen/Unterbewertet"))
            assertEquals(1, Regex("Kaufen/Unterbewertet").findAll(grund).count())
        }
    }

    // ------------------------------------------------------------ Zahlen

    private fun kerzen(vararg c: Double) = c.mapIndexed { i, v -> Candle(1_700_000_000_000L + i * 86_400_000L, v, v, v, v) }

    @Test fun renditeUndGrafikNutzenDieselbeReihe() {
        val k = kerzen(268.56, 300.0, 342.56)
        val r = ExportRechnung.renditeReihe(k)!!
        assertEquals(342.56 / 268.56 - 1.0, r, 1e-12)
        // Grafik "Start = 100" endet bei 100 mal (1 plus Rendite)
        assertEquals(100.0 * (1.0 + r), ExportRechnung.indexiert(k.map { it.close }, 3).last(), 1e-9)
        assertNull(ExportRechnung.renditeReihe(kerzen(1.0)))
        assertNull(ExportRechnung.renditeReihe(kerzen(0.0, 5.0)))
    }

    @Test fun amSchnittUnterFuenfHundertstelProzent() {
        assertTrue(ExportBericht.amSchnitt(0.0))
        assertTrue(ExportBericht.amSchnitt(-0.0004))
        assertFalse(ExportBericht.amSchnitt(-0.0006))
        assertFalse(ExportBericht.amSchnitt(0.01))
    }

    @Test fun eigenkapitalErklaerungNurBeiNiedrigerQuote() {
        fun daten(summe: Double, verb: Double, rueck: Double?) = ExportDaten(
            symbol = "X", name = "X", jahre = listOf(Qualitaet.Jahr("2026-01-31", bilanzsumme = summe, verbindlichkeiten = verb, rueckkauf = rueck)),
        )
        // NVIDIA: Eigenkapitalquote 76 %
        assertFalse(ExportBericht.rueckkaufErklaerung(daten(100.0, 24.0, 40.0)))
        // Apple: Quote 28 %, hohe Rueckkaeufe
        assertTrue(ExportBericht.rueckkaufErklaerung(daten(100.0, 72.0, 21.0)))
        assertFalse(ExportBericht.rueckkaufErklaerung(daten(100.0, 72.0, null)))
        assertFalse(ExportBericht.rueckkaufErklaerung(daten(100.0, 72.0, 0.0)))
    }

    @Test fun buchwertHinweisNurBeiAbweichung() {
        // NVIDIA: Buchwert 6,51 USD, KBV 11,3 bei Kurs 125,53: 11,11 USD je Aktie
        val h = ExportHilfen.buchwertHinweis(6.51, 125.53, 11.3, "2026", "USD", true)
        assertNotNull(h)
        assertTrue(h!!.contains("2026"))
        assertTrue(h.contains("11,3"))
        assertNull(ExportHilfen.buchwertHinweis(11.0, 125.53, 11.3, "2026", "USD", true))
        assertNull(ExportHilfen.buchwertHinweis(null, 125.53, 11.3, "2026", "USD", true))
        assertNull(ExportHilfen.buchwertHinweis(6.51, 125.53, 0.0, "2026", "USD", true))
        assertNotNull(ExportHilfen.buchwertHinweis(6.51, 125.53, 11.3, "2026", "USD", false))
    }

    // ------------------------------------------------------------ Banken und Versicherer im Bericht

    private fun alleTexte(d: ExportDaten, de: Boolean = true) =
        ExportBericht.bericht(d, de).flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }

    private fun jahre() = listOf("2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(
            it, umsatz = 13e9, nettogewinn = 5e8, cashflow = -1e9, freierCashflow = -1e9, capex = 3e7, zinsaufwand = 5e9, bilanzsumme = 150e9,
            verbindlichkeiten = 140e9, gesamtschulden = 9e9,
        )
    }

    @Test fun versichererZeigtKeineIndustriekennzahlenAlsWarnung() {
        val d = ExportDaten(symbol = "ASRNL.AS", name = "ASR", waehrung = "EUR", jahre = jahre(), sektor = "Financial Services", branche = "Insurance - Diversified")
        val t = alleTexte(d)
        assertTrue(t.contains(ExportTexte.text(true, "finanz.wenig")))
        assertFalse(t.contains(ExportTexte.text(true, "bilanz.cashflow")))
        assertFalse(t.contains(ExportTexte.text(true, "bilanz.zinsen")))
        assertFalse(t.any { it.contains("Mehr Barmittel als Schulden") })
        // gleiche Zahlen bei einer Industriefirma stehen als Tabelle da
        val i = alleTexte(ExportDaten(symbol = "X", name = "X", waehrung = "EUR", jahre = jahre(), sektor = "Industrials", branche = "Machinery"))
        assertTrue(i.contains(ExportTexte.text(true, "bilanz.cashflow")))
        assertFalse(i.contains(ExportTexte.text(true, "finanz.wenig")))
    }

    @Test fun organigrammErstAbDreiKaesten() {
        val k = OrgGrafik.Knoten("a", "ASR Nederland", art = OrgGrafik.KnotenArt.HERVOR)
        val g = OrgGrafik.Knoten("b", "Niederlande, 19 Töchter", art = OrgGrafik.KnotenArt.GRUPPE)
        assertFalse(ExportBericht.orgBrauchbar(OrgGrafik.Modell(listOf(k, g), emptyList())))
        assertFalse(ExportBericht.orgBrauchbar(OrgGrafik.Modell(listOf(k, g, OrgGrafik.Knoten("c", "Weitere 5", art = OrgGrafik.KnotenArt.WEITERE)), emptyList())))
        // zwei benannte Kaesten genuegen
        assertTrue(ExportBericht.orgBrauchbar(OrgGrafik.Modell(listOf(k, OrgGrafik.Knoten("c", "ASR Vitality")), emptyList())))
        assertFalse(ExportBericht.orgBrauchbar(OrgGrafik.Modell(emptyList(), emptyList())))
    }

    @Test fun texteInBeidenSprachenVorhanden() {
        val keys = listOf(
            "akt.veraltet", "urteil.medianErgaebe", "urteil.grenzeUneinheitlich", "markt.amSchnitt", "finanz.wenig",
            "bilanz.cashflowGruppe", "bilanz.pioAltmanGruppe", "bilanz.zinsAelter", "modelle.buchwertZeit", "lk.LEITUNG.insider", "gl.EigenkapitalrenditeRueckkauf",
        )
        for (k in keys) for (de in listOf(true, false)) assertTrue("$k $de", ExportTexte.text(de, k).isNotBlank())
    }

    @Test fun geschaeftsjahrEndeLautAnbieter() {
        // Apple: Tabelle 30.09.2026 (Monatsende), Anbieter 26.09.2026
        assertEquals("2026-09-26", ExportBericht.jahrEndeAnzeige("2026-09-26", "2026-09-30"))
        assertEquals("2026-09-30", ExportBericht.jahrEndeAnzeige("", "2026-09-30"))
        // weit entfernte Angabe (anderes Jahr) gilt nicht
        assertEquals("2026-09-30", ExportBericht.jahrEndeAnzeige("2025-09-26", "2026-09-30"))
    }

    @Test fun herleitungBeiUneinheitlichOhneEinstufungsWort() {
        val ergebnisse = listOf(
            Bewertungsmodelle.Modell.DCF to 36.94, Bewertungsmodelle.Modell.GRAHAM_ZAHL to 100.0,
            Bewertungsmodelle.Modell.EPV to 200.0, Bewertungsmodelle.Modell.GORDON to 454.33,
        ).map { (m, v) -> Bewertungsmodelle.Ergebnis(m, v, emptyList(), true, null) }
        val g = Bewertungsmodelle.gesamt(ergebnisse, 125.0, 39)!!
        fun herl(unein: Pair<Double, String>?, de: Boolean = true) = app.tryfolio.i18n.BewertungsmodelleTexte.herleitung(
            de, g, "150 USD", "125 USD", "Eher dafür", { it.toString() }, { it.toString() }, { ExportFormat.zahl(it, 1, de) }, uneinheitlich = unein,
        )
        for (de in listOf(true, false)) {
            val normal = herl(null, de)
            assertTrue(normal.any { it.startsWith(if (de) "Einstufung:" else "Rating:") })
            val un = herl(12.3 to "Kaufen/Unterbewertet", de)
            assertFalse(un.any { it.startsWith(if (de) "Einstufung:" else "Rating:") })
            assertFalse(un.any { it.contains(if (de) "Ohne Waage" else "Without the balance") })
            assertTrue(un.last().contains("Kaufen/Unterbewertet"))
            assertTrue(un.last().contains("12,3") || un.last().contains("12.3"))
        }
    }
}
