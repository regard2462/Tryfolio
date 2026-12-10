package app.tryfolio.engine

import app.tryfolio.FinderStand
import app.tryfolio.data.Quote
import app.tryfolio.i18n.NewsThemenTexte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.Investoren
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.ui.CopyRouten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 7b: Nachbesserungen aus der Nachpruefung (ETF-Heatmap, Bezugskurs, Optionen, Bewertung, Copytrading, Termine, Depot).
class Fassung081Runde7bTest {

    // A: Bewertung, Einschaetzungen im Ueberblick, Bewertung nach Modellen, Finanzen und Bilanz

    private fun aReihe(vararg g: Double) = g.mapIndexed { i, v -> Qualitaet.Jahr("${2020 + i}-12-31", nettogewinn = v) }

    @Test fun a_fehlenderGewinnIstKeinHundertProzentMinus() {
        // Ein Wert, der in den Daten fehlt, kommt als 0 an: keine Veraenderung, keine Aussage
        assertNull(Widerspruch.jahreswert(0.0))
        assertNull(Widerspruch.jahreswert(null))
        assertNull(Widerspruch.jahreswert(Double.NaN))
        assertEquals(5.0, Widerspruch.jahreswert(5.0)!!, 0.0)
        assertEquals(-3.0, Widerspruch.jahreswert(-3.0)!!, 0.0)
        assertNull(Bewertungsblick.veraenderung(Widerspruch.jahreswert(0.0), Widerspruch.jahreswert(920.0)))
        assertEquals(-100.0, Bewertungsblick.veraenderung(0.0, 920.0)!!, 1e-9)
        // Ohne Gewinnwert bleibt vom Urteil nur der Umsatz, kein Grund zum Gewinn
        val u = Widerspruch.urteil(-5.0, null, null, null, sonder = false)!!
        assertEquals(listOf(Widerspruch.Grund.UMSATZ_FAELLT), u.gruende)
    }

    @Test fun a_verlustKleinerOderGroesserStattGewinnwachstum() {
        assertEquals(Widerspruch.VerlustLage.KLEINER, Widerspruch.verlustLage(-3650.0, -4750.0))
        assertEquals(Widerspruch.VerlustLage.GROESSER, Widerspruch.verlustLage(-5000.0, -4750.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.verlustLage(100.0, -50.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.verlustLage(-50.0, 100.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.verlustLage(-50.0, -50.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.verlustLage(null, -50.0))
        // Die Prozentzahl bezieht sich auf den Betrag des Vorjahres: von -4,75 auf -3,65 Mrd. sind +23 %
        assertEquals(23.16, Bewertungsblick.veraenderung(-3650.0, -4750.0)!!, 0.01)
    }

    @Test fun a_ausreisserZwischenAnfangUndEndeHatEineZahl() {
        // Verlustjahr in der Mitte: beide Reihen beginnen und enden gleich, das Wachstum pro Jahr ist gleich
        val mitte = Widerspruch.lesarten(aReihe(500.0, 520.0, -1500.0, 540.0, 560.0, 580.0))!!
        assertEquals(2022, mitte.jahr)
        assertTrue(mitte.gleich)
        // Verlustjahr am Anfang: mit ihm nicht berechenbar, dann nicht gleich
        val anfang = Widerspruch.lesarten(aReihe(-300.0, 500.0, 520.0, 540.0, 560.0, 580.0))!!
        assertFalse(anfang.gleich)
    }

    @Test fun a_hinweiseNurWoSieEtwasSagen() {
        // Normalfall (Apple): nichts, und der Standardsatz zu Modellen und Analysten entfaellt
        val normal = aReihe(100.0, 110.0, 121.0, 133.0, 146.0, 161.0)
        val leer = Widerspruch.hinweise(Widerspruch.sondersituation(normal), Widerspruch.lesarten(normal), normal, 7, 39, verlust = false)
        assertTrue(leer.leer)
        assertFalse(Widerspruch.modAnSatz(null, leer))
        // Erholung nach Verlustjahr (Turnaround): Satz mit dem Verlustjahr
        val erholung = aReihe(500.0, 520.0, 540.0, 560.0, -1500.0, 420.0)
        assertNull(Widerspruch.sondersituation(erholung))
        val h = Widerspruch.hinweise(null, Widerspruch.lesarten(erholung), erholung, 6, 15, verlust = false)
        assertEquals(Widerspruch.Zusatz.ERHOLUNG, h.zusatz)
        assertEquals(2024, h.jahr)
        assertTrue(Widerspruch.modAnSatz(null, h))
        // Ausreisserjahr ohne Erholung (mitten in der Reihe, danach weiter Gewinn)
        val ausreisser = aReihe(500.0, 520.0, 1900.0, 540.0, 560.0, 580.0)
        val a = Widerspruch.hinweise(null, Widerspruch.lesarten(ausreisser), ausreisser, 6, 15, verlust = false)
        assertEquals(Widerspruch.Zusatz.AUSREISSER, a.zusatz)
        assertEquals(2022, a.jahr)
        // Sondersituation des letzten Jahres hat ihren eigenen Satz: kein zweiter Zusatz
        val einbruch = aReihe(500.0, 520.0, 480.0, 450.0, 150.0)
        val s = Widerspruch.sondersituation(einbruch)!!
        assertNull(Widerspruch.hinweise(s, Widerspruch.lesarten(einbruch), einbruch, 2, 15, verlust = false).zusatz)
        assertTrue(Widerspruch.modAnSatz(s, leer))
        // Verlustfirma ohne Modellzeile, Verlust ohne Modellzeile ist nur dort ein Satz
        assertTrue(Widerspruch.hinweise(null, null, null, null, 25, verlust = true).keineModelleVerlust)
        assertFalse(Widerspruch.hinweise(null, null, null, null, 25, verlust = false).keineModelleVerlust)
        assertFalse(Widerspruch.hinweise(null, null, null, 6, 25, verlust = true).keineModelleVerlust)
        // Duenne Basis: ein Analyst, zwei Modelle
        val duenn = Widerspruch.hinweise(null, null, null, 2, 1, verlust = false)
        assertEquals(2, duenn.duennModelle)
        assertEquals(1, duenn.duennAnalysten)
        val genug = Widerspruch.hinweise(null, null, null, Widerspruch.MIN_MODELLE_URTEIL, Widerspruch.MIN_ANALYSTEN, verlust = false)
        assertNull(genug.duennModelle)
        assertNull(genug.duennAnalysten)
        assertNull(Widerspruch.hinweise(null, null, null, 4, 0, verlust = false).duennAnalysten)
    }

    @Test fun a_sondersatzNenntDieZahlDerVorjahre() {
        val s = Widerspruch.sondersituation(aReihe(500.0, 520.0, 480.0, 450.0, 150.0))!!
        assertEquals(4, s.vorjahre)
        assertTrue(Widerspruch081Texte.sondersatz(true, s, "70 %").contains("Median der 4 Vorjahre"))
        assertTrue(Widerspruch081Texte.sondersatz(false, s, "70 %").contains("median of the 4 prior years"))
        // Der Satz sagt nicht mehr, Kennzahlen und Modelle mit dem letzten Gewinn zeigten den Einbruch nicht
        assertTrue(Widerspruch081Texte.sondersatz(true, s, "70 %").contains("Modelle mit dem letzten Jahr sehen den Einbruch"))
    }

    @Test fun a_schwellenSindSymmetrisch() {
        assertEquals(Bewertungsmodelle.KAUFEN_AB, -Bewertungsmodelle.VERKAUFEN_UNTER, 0.0)
        // Kurs 25 % unter dem Wert (Marge +25) und Kurs 25 % darueber (Marge -25) gehoeren je noch zur mittleren Stufe oder zur aeusseren
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.stufeFuer(25.0))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.stufeFuer(24.9))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.stufeFuer(-25.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.stufeFuer(-25.1))
        // Apple: Kurs 350,66 gegen Wert 318,63 (Marge -10 %) ist nicht mehr ueberbewertet
        val m = Bewertungsmodelle.margeJeModell(318.63, 350.66)!!
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 318.63, 350.66))
        assertTrue(m < 0 && m > Bewertungsmodelle.VERKAUFEN_UNTER)
    }

    @Test fun a_einordnungFolgtDerEinstufung() {
        fun erg(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
        // Median 24,6, Kurs 24 % darunter: Grundschwelle 25 gibt Halten (fair), die Waage +100 senkt auf 15 und gibt Kaufen
        val l = listOf(
            erg(Bewertungsmodelle.Modell.DCF, 24.0), erg(Bewertungsmodelle.Modell.GRAHAM_ZAHL, 24.4), erg(Bewertungsmodelle.Modell.EPV, 24.8),
            erg(Bewertungsmodelle.Modell.KGV_HISTORIE, 25.0),
        )
        val kurs = 24.6 * 0.76
        val ohne = Bewertungsmodelle.gesamt(l, kurs, null)!!
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, ohne.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, ohne.einordnung)
        val mit = Bewertungsmodelle.gesamt(l, kurs, 100)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, mit.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, mit.einordnung)
    }

    @Test fun a_ertragswertMitHohenSchuldenNenntEigenenGrund() {
        val j = (2021..2023).map { Qualitaet.Jahr("$it-12-31", umsatz = 1000.0, ebit = 100.0, steuersatz = 0.2) }
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = 0.0,
            schulden = 1_000_000.0, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0,
            dividendenrendite5J = 0.0, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
        )
        val r = Bewertungsmodelle.ertragswert(e)
        assertFalse(r.anwendbar)
        assertEquals(Bewertungsmodelle.Grund.EPV_NICHT_POSITIV, r.grund)
    }

    @Test fun a_schnittNachVerlustjahrIstKeineGewinnspitze() {
        fun schnitt(verlustjahr: Boolean, stetig: Boolean = false) =
            GewinnSchnitt.Ergebnis(40.0, 5.0, 5, 2025, 20.0, 300.0, GewinnSchnitt.Lage.UEBER, stetig, verlustjahr)
        // Gewinn weit ueber dem Schnitt, weil ein Verlustjahr den Schnitt drueckt: die Bewertung bleibt beim KGV der letzten zwoelf Monate
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(verlustjahr = true), zyklisch = false))
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(verlustjahr = false), zyklisch = false)!!, 0.0)
        // Zykliker behalten den Schnitt ueber den Zyklus
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(verlustjahr = true), zyklisch = true)!!, 0.0)
        // berechne erkennt das Verlustjahr in der Reihe
        val j = aReihe(500.0, 520.0, -1500.0, 540.0, 800.0).map { it.copy(aktien = 100.0) }
        val e = GewinnSchnitt.berechne(j, emptyList(), 100.0, 30.0)
        assertTrue(e!!.verlustjahr)
    }

    @Test fun a_einzelnerInsiderIstKeinKlaresBild() {
        assertEquals(InsiderTrend.Stufe.EHER_VERKAUFEND, SignalUeberblick.insiderStufe(InsiderTrend.Stufe.KLAR_VERKAUFEND, 1))
        assertEquals(InsiderTrend.Stufe.EHER_KAUFEND, SignalUeberblick.insiderStufe(InsiderTrend.Stufe.KLAR_KAUFEND, 1))
        assertEquals(InsiderTrend.Stufe.KLAR_VERKAUFEND, SignalUeberblick.insiderStufe(InsiderTrend.Stufe.KLAR_VERKAUFEND, 2))
        assertEquals(InsiderTrend.Stufe.GEMISCHT, SignalUeberblick.insiderStufe(InsiderTrend.Stufe.GEMISCHT, 1))
    }

    @Test fun a_texteVollstaendigOhneGedankenstriche() {
        val de = Runde7bTexte.schluessel(true).filter { it.startsWith("a.") }.toSet()
        val en = Runde7bTexte.schluessel(false).filter { it.startsWith("a.") }.toSet()
        assertEquals(de, en)
        assertTrue(de.isNotEmpty())
        for (deutsch in listOf(true, false)) for (k in de) {
            val t = Runde7bTexte.text(deutsch, k, "x", "y", "z")
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('—') || t.contains('–') || t.contains(" - "))
        }
        assertEquals("Verlust 23 % kleiner", Runde7bTexte.text(true, "a.verlust.kleiner", "23 %"))
        assertEquals("Loss 23 % smaller", Runde7bTexte.text(false, "a.verlust.kleiner", "23 %"))
    }

    // @@A-TESTS
    // B: News-Marken, Termine und Links, Kopfkurs des Erweiterten Charts

    @Test fun b_newsNameJeThemaUeberall() {
        for (th in NewsThemen.Thema.entries) for (de in listOf(true, false)) {
            assertEquals(NewsThemenTexte.marke(de, th), NewsThemenTexte.name(de, th))
        }
        assertEquals(NewsThemenTexte.marke(true, NewsThemen.Thema.CHIPS_KI), NewsThemenTexte.buendel(true))
        assertEquals(NewsThemenTexte.marke(false, NewsThemen.Thema.CHIPS_KI), NewsThemenTexte.buendel(false))
    }

    @Test fun b_newsChipsUndKiTrifftKiChipMeldungen() {
        assertTrue(NewsThemen.themen("Trump's New A.I. Chip Rules Rattle Southeast Asia").contains(NewsThemen.Thema.CHIPS_KI))
        assertTrue(NewsThemen.themen("Applied Optoelectronics verliert 8 % nach Kursziel-Senkung").contains(NewsThemen.Thema.CHIPS_KI))
        assertEquals(listOf(NewsThemen.Thema.CHIPS_KI), NewsThemen.themen("OpenAI launches new language model"))
    }

    @Test fun b_newsFirmennameAlleinIstKeineKiMeldung() {
        assertEquals(listOf(NewsThemen.Thema.FINANZIERUNG), NewsThemen.themen("Anthropic files for IPO at 300 billion valuation"))
        assertEquals(
            listOf(NewsThemen.Thema.FINANZIERUNG, NewsThemen.Thema.KRYPTO),
            NewsThemen.themen("Binance Wallet Sets Eight-Hour Anthropic IPO Token Window"),
        )
        // Auch mit KI-Wort im Anriss tritt Chips und KI hinter das Thema des Titels zurueck
        assertEquals(
            listOf(NewsThemen.Thema.FINANZIERUNG),
            NewsThemen.themen("Anthropic files for IPO", "The AI startup plans to list next year."),
        )
    }

    @Test fun b_ereignisLinkHttpWirdHttpsUndAlterIrRechnerFaelltWeg() {
        assertEquals("https://example.com/ir", EreignisLink.adresse("http://example.com/ir"))
        val l = EreignisLink.links("http://phx.corporate-ir.net/phoenix.zhtml?c=116466&p=irol-IRHome", "https://www.nvidia.com", "1045810")
        assertEquals(listOf(EreignisLink.Art.FIRMA, EreignisLink.Art.SEC), l.map { it.art })
        assertEquals("https://investor.example.com/ir", EreignisLink.links("http://investor.example.com/ir", null, null)[0].adresse)
        assertTrue(EreignisLink.links("http://phx.corporate-ir.net/x", null, null).isEmpty())
    }

    @Test fun b_vorbeiTerminMitVorliegendenZahlenIstNichtMehrAnstehend() {
        val tag = 20_400L
        val d = 86_400_000L
        val jetzt = tag * d + 6 * 3_600_000L
        val gestern = (tag - 1) * d + 22 * 3_600_000L
        // Quartal endete 17 Tage vor dem Termin: Zahlen liegen vor
        assertFalse(Zahlentermine.anstehend(gestern, jetzt, tag - 1, emptyList(), listOf(tag - 1 - 17)))
        // Vorquartal endete 109 Tage vorher: Zahlen des Termins fehlen noch
        assertTrue(Zahlentermine.anstehend(gestern, jetzt, tag - 1, emptyList(), listOf(tag - 1 - 109)))
        // Gemeldeter Tag der Veroeffentlichung
        assertFalse(Zahlentermine.anstehend(gestern, jetzt, tag - 1, listOf(tag - 1), emptyList()))
        // Ein Termin in der Zukunft bleibt anstehend
        assertTrue(Zahlentermine.anstehend(jetzt + 3_600_000L, jetzt, tag, listOf(tag), listOf(tag - 17)))
        // Mehr als einen Tag vorbei: wie bisher nicht mehr anstehend
        assertFalse(Zahlentermine.anstehend(jetzt - 2 * d, jetzt, tag - 2, emptyList(), emptyList()))
    }

    @Test fun b_zweiQuartaleAmSelbenTagSindEinTermin() {
        // Juni- und Septemberquartal, nur der Oktobertermin bekannt: der Termin gehoert zum Septemberquartal
        assertEquals(setOf(20_000L), Zahlentermine.verdraengt(listOf(20_000L, 20_092L), listOf(20_113L)))
        // Verschiedene Tage: nichts faellt weg
        assertTrue(Zahlentermine.verdraengt(listOf(20_000L, 20_092L), listOf(20_030L, 20_113L)).isEmpty())
    }

    @Test fun b_kopfKursDesChartsIstDerKursDerWertpapierseite() {
        val q = Quote(symbol = "X", price = 162.87, marketTime = 2_000L)
        val w = KopfKurs.waehle(q, 1_000L, 155.39)
        assertEquals(162.87, w!!.preis, 1e-9)
        assertEquals(2_000L, w.zeit)
        // Aelter als die letzte Kerze, ohne Kurs, Fehlkurs: die Kerze gilt
        assertNull(KopfKurs.waehle(q.copy(marketTime = 500L), 1_000L, 155.39))
        assertNull(KopfKurs.waehle(q.copy(price = 0.0), 1_000L, 155.39))
        assertNull(KopfKurs.waehle(q.copy(price = 300.0), 1_000L, 155.39))
        assertNull(KopfKurs.waehle(null, 1_000L, 155.39))
    }

    @Test fun b_vergleichZeichnenRechnetProzentAufKursZurueck() {
        assertEquals(91.4, ChartVergleich.ausProzent(-8.6, 100.0), 1e-9)
        assertEquals(5.0, ChartVergleich.ausProzent(5.0, 0.0), 1e-9)
        val z = listOf(Zeichnung(ChartZeichnungen.WAAGERECHT, 1L, 91.4))
        assertEquals(-8.6, ChartVergleich.inProzent(z, 100.0)[0].p1, 1e-9)
    }

    // @@B-TESTS
    // C: Copytrading (Investoren, Politik, Nachbilden, Strategien)

    private fun cPos(name: String, kuerzel: String?, wert: Double, art: String = "aktie") =
        Investoren.Position(name, kuerzel, name, wert, wert / 10, art)

    private fun cInv(summe: Double, positionen: List<Investoren.Position>, eingereicht: String = "2026-08-14") = Investoren.Investor(
        "x", "X", "X", "0000000001", "", "",
        listOf(Investoren.Quartal("2026-06-30", eingereicht, summe, positionen)),
    )

    @Test fun c_fondsnamenAusDer13fWerdenLesbar() {
        assertEquals("iShares Trust", CopyRouten.name(null, "ISHARES TR"))
        assertEquals("Global Payments INC", CopyRouten.name(null, "GLOBAL PMTS INC"))
        assertEquals("United Therapeutics Corp", CopyRouten.name(null, "UNITED THERAPEUTICS CORP DEL"))
        assertEquals("Mueller Industries INC", CopyRouten.name(null, "MUELLER INDUSTRIES INC"))
    }

    @Test fun c_optionenAusserhalbDesGesamtwertsHabenKeinenAnteil() {
        // Gesamtwert 100 = nur die Aktien; Put mit Nennwert 900 stuende sonst bei 900 %
        val inv = cInv(100.0, listOf(cPos("PUT", "PLTR", 900.0, "put"), cPos("A", "AAA", 60.0), cPos("B", "BBB", 40.0)))
        val z = Investoren.zeilen(inv) { _, _, _ -> 1.0 }
        assertEquals(1.0, z.sumOf { it.anteil }, 1e-9)
        val put = z.first { it.position.art == "put" }
        assertTrue(put.nennwert)
        assertEquals(0.0, put.anteil, 0.0)
        assertFalse(z.first { it.position.name == "A" }.nennwert)
        // Steht die Option im Gesamtwert (Summe aller Positionen), behaelt sie ihren Anteil
        val drin = Investoren.zeilen(cInv(1000.0, listOf(cPos("PUT", "PLTR", 100.0, "put"), cPos("A", "AAA", 900.0)))) { _, _, _ -> 1.0 }
        assertFalse(drin.any { it.nennwert })
        assertEquals(0.1, drin.first { it.position.art == "put" }.anteil, 1e-9)
    }

    @Test fun c_nichtHandelbarePositionenWerdenGenannt() {
        val inv = cInv(100.0, listOf(cPos("FONDS", null, 25.0), cPos("A", "AAA", 40.0), cPos("B", "BBB", 30.0), cPos("C", "CCC", 5.0)))
        // Mit zwei Werten steht der Fonds (25) hinter den beiden groessten (40, 30): nichts fehlt
        assertTrue(Investoren.nichtHandelbar(inv, 2).isEmpty())
        // Mit drei oder mehr Werten waere er dabei, ist aber nicht handelbar
        val f = Investoren.nichtHandelbar(inv, 3)
        assertEquals(listOf("FONDS"), f.map { it.first.name })
        assertEquals(0.25, f.first().second, 1e-9)
        // Gewichte bleiben auf die handelbaren Aktien verteilt
        assertEquals(listOf("AAA", "BBB", "CCC"), Investoren.gewichte(inv, 3).map { it.first })
        assertEquals(1.0, Investoren.gewichte(inv, 3).sumOf { it.second }, 1e-9)
    }

    @Test fun c_kappungUndVeralteteMeldungSindErkennbar() {
        fun q(n: Int) = Investoren.Quartal("2026-09-30", "2026-11-16", 1.0, List(n) { cPos("P$it", "K$it", 1.0) })
        assertTrue(Investoren.gekappt(q(Investoren.KAPPUNG)))
        assertFalse(Investoren.gekappt(q(Investoren.KAPPUNG - 1)))
        val heute = java.time.LocalDate.of(2026, 11, 18).toEpochDay() * 86_400_000L
        assertEquals("2025-11-03", Investoren.veraltetSeit(cInv(1.0, emptyList(), "2025-11-03"), heute))
        assertNull(Investoren.veraltetSeit(cInv(1.0, emptyList(), "2026-08-14"), heute))
    }

    @Test fun c_meldeAbstandIstDifferenzDerGezeigtenZahlen() {
        val a = Portfolioverlauf.MeldeAbstand(0L, 0.6474, 0.6106, 3.68)
        // 64,7 minus 61,1
        assertEquals(3.6, Portfolioverlauf.abstandGezeigt(a), 1e-9)
    }

    @Test fun c_anfangsbuchstabenDerInvestorenSindVerschieden() {
        val namen = listOf(
            "GAMCO (Mario Gabelli)", "Gotham (Joel Greenblatt)", "GMO (Jeremy Grantham)", "Glenn Greenberg", "Carl Icahn", "Citadel (Ken Griffin)",
        )
        val k = Initialen.eindeutig(namen)
        assertEquals(listOf("GA", "GO", "GM", "GG", "CAI", "CIT"), namen.map { k.getValue(it) })
        assertEquals(namen.size, k.values.toSet().size)
    }

    @Test fun c_texteSindInBeidenSprachenDa() {
        val de = Runde7bTexte.schluessel(true).filter { it.startsWith("c.") }.toSet()
        assertEquals(de, Runde7bTexte.schluessel(false).filter { it.startsWith("c.") }.toSet())
        assertTrue(de.isNotEmpty())
        assertEquals("2 holdings are missing, not tradable: X", Runde7bTexte.text(false, "c.fehltN", "2", "X"))
    }

    // @@C-TESTS
    // D: Depot, Handel, Aktienfinder, Depot-Check

    @Test fun d_finderTeilausfallIstKeinGesamtausfall() {
        // Marktwechsel: die meisten Werte haben frische Kennzahlen, einzelne antworten nie
        assertFalse(FinderStand.ausfall(3, 0, 517))
        // Nichts frisch und nichts erhalten: Ausfall
        assertTrue(FinderStand.ausfall(520, 0, 0))
        assertFalse(FinderStand.ausfall(520, 1, 0))
        assertFalse(FinderStand.ausfall(0, 0, 0))
    }

    @Test fun d_depotCheckKopfNenntAlleAmpeln() {
        val b = listOf(
            DepotCheck.Befund(DepotCheck.Regel.GROESSTE, DepotCheck.Stufe.KRITISCH),
            DepotCheck.Befund(DepotCheck.Regel.LAND, DepotCheck.Stufe.KRITISCH),
            DepotCheck.Befund(DepotCheck.Regel.BRANCHE, DepotCheck.Stufe.ACHTUNG),
            DepotCheck.Befund(DepotCheck.Regel.HEBEL, DepotCheck.Stufe.GUT),
            DepotCheck.Befund(DepotCheck.Regel.SPARPLAN, DepotCheck.Stufe.HINWEIS),
        )
        val z = DepotCheck.zaehlung(b)
        assertEquals(1, z.gut)
        assertEquals(4, z.bewertet)
        assertEquals(2, z.kritisch)
        assertEquals(1, z.achtung)
        assertEquals(1, z.hinweise)
        assertEquals(z.bewertet, z.gut + z.achtung + z.kritisch)
        assertEquals(b.size, z.bewertet + z.hinweise)
    }

    @Test fun d_waehrungspaarZaehltAlsFremdwaehrung() {
        // Heimat USD: das Paar EUR/USD zaehlt als Euro, also fremd; Heimat EUR: als Dollar, also fremd
        assertEquals("EUR", DepotStreuung.postenWaehrung("EURUSD=X", "USD", "USD"))
        assertEquals("USD", DepotStreuung.postenWaehrung("EURUSD=X", "USD", "EUR"))
        assertEquals("USD", DepotStreuung.postenWaehrung("EURUSD=X", "EUR", "CHF"))
        assertEquals("EUR", DepotStreuung.postenWaehrung("EUNL.DE", "EUR", "USD"))
        val werte = listOf(
            DepotCheck.Wert("Paar", 35.0, DepotCheck.Art.SONST, "USD", null, 0.0, symbol = "EURUSD=X"),
            DepotCheck.Wert("Aktie", 65.0, DepotCheck.Art.AKTIE, "USD", null, 0.0, symbol = "AAPL"),
        )
        assertEquals(0.35, DepotCheck.fremdwaehrung(werte, "USD"), 1e-9)
        assertEquals(1.0, DepotCheck.fremdwaehrung(werte, "EUR"), 1e-9)
    }

    // @@D-TESTS

    // E: ETF-Heatmap, Bezugskurs vor der Eroeffnung, Optionen, Seitenwisch

    private val katalog = listOf(
        app.tryfolio.market.Catalog.Stock("AMZN", "Amazon", "US"), app.tryfolio.market.Catalog.Stock("GOOGL", "Alphabet (A)", "US"),
        app.tryfolio.market.Catalog.Stock("GOOG", "Alphabet (C)", "US"), app.tryfolio.market.Catalog.Stock("LLY", "Eli Lilly", "US"),
        app.tryfolio.market.Catalog.Stock("XOM", "ExxonMobil", "US"), app.tryfolio.market.Catalog.Stock("BRK-B", "Berkshire Hathaway (B)", "US"),
        app.tryfolio.market.Catalog.Stock("AAPL", "Apple", "US"), app.tryfolio.market.Catalog.Stock("AAA", "Alpha Corp", "US"),
        app.tryfolio.market.Catalog.Stock("AAB", "Alpha Corp.", "US"),
    )

    @Test fun e_meldungsnamenTreffenDenKatalogOhneNetz() {
        val m = app.tryfolio.namenZuSymbolen(
            listOf(
                "AMAZON.COM INC", "ALPHABET INC-CL A", "ALPHABET INC-CL C", "ELI LILLY & CO", "EXXON MOBIL CORP", "BERKSHIRE HATHAWAY INC-CL B",
                "APPLE INC", "Alpha Corp", "Unbekannt Firma",
            ),
            katalog,
        )
        assertEquals("AMZN", m["AMAZON.COM INC"])
        assertEquals("GOOGL", m["ALPHABET INC-CL A"])
        assertEquals("GOOG", m["ALPHABET INC-CL C"])
        assertEquals("LLY", m["ELI LILLY & CO"])
        assertEquals("XOM", m["EXXON MOBIL CORP"])
        assertEquals("BRK-B", m["BERKSHIRE HATHAWAY INC-CL B"])
        assertEquals("AAPL", m["APPLE INC"])
        // Zwei gleiche Katalognamen ohne Gattung bleiben mehrdeutig, Unbekanntes bleibt ohne Kuerzel
        assertNull(m["Alpha Corp"])
        assertNull(m["Unbekannt Firma"])
    }

    @Test fun e_gattungImNamenUndImKatalog() {
        assertEquals("A", app.tryfolio.gattungImNamen("ALPHABET INC-CL A"))
        assertEquals("C", app.tryfolio.gattungImNamen("Alphabet Inc Class C"))
        assertNull(app.tryfolio.gattungImNamen("Amazon.com Inc"))
        assertEquals("B", app.tryfolio.gattungImKatalog("Berkshire Hathaway (B)"))
        assertNull(app.tryfolio.gattungImKatalog("Amazon"))
    }

    @Test fun e_zuordnungBleibtBeiGrossemKatalogSchnell() {
        // 500 Namen gegen 1.400 Katalogwerte: zuvor rund 700.000 Namenspaare mit je mehreren Bereinigungen
        val gross = (1..1400).map { app.tryfolio.market.Catalog.Stock("S$it", "Firma$it Holding", "US") } + katalog
        val namen = (1..500).map { "FIRMA$it HOLDING INC" } + "AMAZON.COM INC"
        val start = System.nanoTime()
        val m = app.tryfolio.namenZuSymbolen(namen, gross)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals("AMZN", m["AMAZON.COM INC"])
        assertEquals("S7", m["FIRMA7 HOLDING INC"])
        assertTrue("zu langsam: $ms ms", ms < 20_000)
    }

    @Test fun e_ohneVorboerslichenKursZaehltDieLetzteSitzung() {
        val versatz = 3_600_000L
        val letzter = 1_000_000_000_000L
        val nachts = letzter + 30 * 3_600_000L
        // Xetra nachts: Zustand PREPRE, kein vorboerslicher Kurs: Bezug ist der Schluss davor, nicht der letzte Kurs (sonst 0,00 %)
        assertEquals(129.975, Runde7Logik.bezugskurs(true, 127.08, 129.975, letzter, versatz, nachts, vorKurs = false), 1e-9)
        assertTrue(Runde7Logik.letzteSitzungAlsBezug(true, false, 129.975, letzter, versatz, nachts))
        // Mit vorboerslichem Kurs bleibt der letzte Schluss der Bezug, ohne Vorhandel ebenso der Schluss davor
        assertEquals(127.08, Runde7Logik.bezugskurs(true, 127.08, 129.975, letzter, versatz, nachts, vorKurs = true), 1e-9)
        assertFalse(Runde7Logik.letzteSitzungAlsBezug(true, true, 129.975, letzter, versatz, nachts))
        assertFalse(Runde7Logik.letzteSitzungAlsBezug(false, false, 129.975, letzter, versatz, nachts))
        // Die Aenderung der letzten Sitzung ist keine Bewegung von heute (Zahl neben einer Meldung)
        val q = app.tryfolio.data.Quote("EUNL.DE", price = 139.69, prevClose = 138.2, regularPrice = 139.69, marketState = "PREPRE", marketTime = nachts - 3_600_000L, letzteSitzung = true)
        assertNull(q.heutePct(nachts))
        assertEquals(139.69 / 138.2 * 100 - 100, q.changePct, 1e-9)
    }

    @Test fun e_verfallstageNachDemKalender() {
        val tag = 86_400L
        val nachts = 20_410 * tag + 3 * 3_600L
        assertEquals(0, Optionsrechner.kalenderTage(20_410 * tag, nachts))
        assertEquals(2, Optionsrechner.kalenderTage(20_412 * tag, nachts))
        assertEquals(7, Optionsrechner.kalenderTage(20_417 * tag, nachts))
        assertEquals(0, Optionsrechner.kalenderTage(20_400 * tag, nachts))
        assertEquals(1, Optionsrechner.tage(20_412 * tag, nachts))
    }

    @Test fun e_restkachelUndSonstigeBlattNennenRang() {
        assertEquals("203 Positionen ab Rang 301, zusammen 5,72 %", Runde7bTexte.text(true, "hm.sonstigeAb", "203", "301", "5,72 %"))
        assertEquals("473 holdings from rank 31, together 18,76%", Runde7bTexte.text(false, "hm.sonstigeAb", "473", "31", "18,76%"))
    }

    @Test fun texteInBeidenSprachenGleichUndOhneGedankenstrich() {
        assertEquals(Runde7bTexte.schluessel(true), Runde7bTexte.schluessel(false))
        assertTrue(Runde7bTexte.schluessel(true).isNotEmpty())
        for (k in Runde7bTexte.schluessel(true)) for (d in listOf(true, false)) {
            val text = Runde7bTexte.text(d, k, "1", "2", "3")
            assertTrue("$k ($d) leer", text.isNotBlank())
            assertFalse("$k ($d) mit Gedankenstrich", text.contains('—') || text.contains('–') || text.contains(" - "))
            assertFalse("$k ($d) mit Platzhalter", text.contains("{0}") || text.contains("{1}") || text.contains("{2}"))
        }
    }
}
