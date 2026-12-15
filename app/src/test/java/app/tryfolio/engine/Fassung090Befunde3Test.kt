package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.ui.InsiderNetzStand
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, dritte Runde: Mindestzahl vier Modelle fuer ein Urteil, Yahoo-Pfad der Baender (Gewinn je Aktie aus dem Gewinn, Grossenordnung bei MSFT, SAP, ASML, Toyota),
// SEC-Reihe mit nachhinkendem Gewinn (Exxon), Branchenphase in Stuecken zu 20, Insider-Netzstand vor Waage und Insiderzeile.
class Fassung090Befunde3Test {

    // ---------------------------------------------------------------- 1. Mindestzahl vier Modelle

    @Test fun einUrteilBrauchtMindestensVierModelle() {
        assertEquals(4, Bewertungsmodelle.SPANNE_MIN_MODELLE)
        // eine einzige Zahl fuer Seite, Dossier, Finder und Hinweise
        assertEquals(Bewertungsmodelle.SPANNE_MIN_MODELLE, Widerspruch.MIN_MODELLE_URTEIL)
        assertTrue(Runde17x.tragfaehig(4))
        assertFalse(Runde17x.tragfaehig(3))
        // Allianz: drei Modelle (Gordon 636,94, Excess Return 713, Lynch 741,55) alle ueber dem Kurs 488: frueher "Unterbewertet", jetzt keine Einordnung
        assertNull(Bewertungsmodelle.gesamt(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55)))
        // mit einem vierten Modell steht das Urteil wieder
        val vier = Bewertungsmodelle.gesamt(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55, 448.85))
        assertNotNull(vier)
        assertEquals(4, vier!!.anzahl)
        assertNotNull(vier.einstufung)
    }

    @Test fun medianNurAlsInformationBeiZuWenigenModellen() {
        // drei Werte: Median 713 steht nur zur Information, ohne Einordnung
        assertEquals(713.0, Bewertungsmodelle.infoMedian(listOf(741.55, 636.94, 713.0))!!, 1e-9)
        // zwei Werte: Mittel der beiden (Deutsche Bank: Gordon 25,06, Excess Return 50,39)
        assertEquals((25.06 + 50.39) / 2.0, Bewertungsmodelle.infoMedian(listOf(50.39, 25.06))!!, 1e-9)
        // ein Wert ist kein Median; ab vier Werten gilt die Einordnung, nicht die Information
        assertNull(Bewertungsmodelle.infoMedian(listOf(10.0)))
        assertNull(Bewertungsmodelle.infoMedian(listOf(10.0, 20.0, 30.0, 40.0)))
        assertNull(Bewertungsmodelle.infoMedian(emptyList()))
    }

    @Test fun unsicherheitsstufeKenntKeineDreiMehr() {
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.unsicherheit(4))
        assertNull(Bewertungsmodelle085.unsicherheit(3))
    }

    @Test fun finderOhneUrteilBeiDreiModellen() {
        // Der Finder liest dieselbe Funktion: ohne Gesamt keine Marge, keine Modellzahl
        val b = FinderScores.bewertung(null, Bewertungsmodelle.gesamt(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55)))
        assertNull(b)
    }

    // ---------------------------------------------------------------- 2. Yahoo-Pfad der Baender

    private fun reihe(typ: String, vararg punkte: Pair<String, Double>): String =
        """{"meta":{"type":["$typ"]},"$typ":[""" + punkte.joinToString(",") { """{"asOfDate":"${it.first}","reportedValue":{"raw":${it.second}}}""" } + "]}"

    private fun antwort(vararg reihen: String) = """{"timeseries":{"result":[""" + reihen.joinToString(",") + "]}}"

    // MSFT mit den Rohwerten von Yahoo vom 15.12.2026 (ohne Gewinn je Aktie): Umsatz 346,445 Mrd., Gewinn 142,631 Mrd., Aktien 7,427 Mrd., Eigenkapital 470,509 Mrd.
    private val msft = antwort(
        reihe("trailingOperatingRevenue", "2025-06-30" to 281.724e9, "2026-09-30" to 346.445e9),
        reihe("annualOperatingRevenue", "2025-06-30" to 281.724e9, "2026-06-30" to 331.839e9),
        reihe("trailingNetIncomeCommonStockholders", "2025-06-30" to 101.832e9, "2026-09-30" to 142.631e9),
        reihe("annualNetIncomeCommonStockholders", "2025-06-30" to 101.832e9, "2026-06-30" to 133.749e9),
        reihe("quarterlyOrdinarySharesNumber", "2025-06-30" to 7.434158655e9, "2026-06-30" to 7.428434704e9, "2026-09-30" to 7.427e9),
        reihe("quarterlyStockholdersEquity", "2026-06-30" to 442.387e9, "2026-09-30" to 470.509e9),
        reihe("trailingOperatingCashFlow", "2026-09-30" to 195.878e9),
        reihe("quarterlyTotalDebt", "2026-09-30" to 57.2e9),
        reihe("quarterlyCashCashEquivalentsAndShortTermInvestments", "2026-09-30" to 64.294e9),
        reihe("trailingEBIT", "2026-09-30" to 180.809e9),
        reihe("trailingDepreciationAndAmortization", "2026-09-30" to 42.131e9),
    )

    @Test fun yahooPfadMsftLiefertEinKgvUndKeineZweiundzwanzigfachZuNiedrigenVielfachen() {
        val basen = Historie078.basenYahoo(Historie078.yahooReihen(msft))
        val b = basen.last()
        // Gewinn je Aktie aus Gewinn durch Aktien: 142,631 Mrd. durch 7,427 Mrd. gleich 19,20 (SEC: 19,15)
        assertEquals(19.2, b.eps!!, 0.01)
        val kurs = 429.33
        assertEquals(22.36, Historie078.vielfach(Historie078.Art.KGV, b, kurs)!!, 0.05)
        // Kennzahlenseite: KUV 9,2, KBV 6,8, KCV 16,2 (Kurs mal Aktien durch die TTM-Werte), nicht 0,4 / 0,3 / 0,8
        assertEquals(9.2, Historie078.vielfach(Historie078.Art.KUV, b, kurs)!!, 0.1)
        assertEquals(6.8, Historie078.vielfach(Historie078.Art.KBV, b, kurs)!!, 0.1)
        assertEquals(16.3, Historie078.vielfach(Historie078.Art.KCV, b, kurs)!!, 0.1)
        assertEquals(14.2, Historie078.vielfach(Historie078.Art.EV_EBITDA, b, kurs)!!, 0.3)
    }

    @Test fun yahooPfadGroessenordnungBeiAnderenBoersenUndWaehrungen() {
        // Letzte Stichtage der Rohdaten vom 15.12.2026: Umsatz und Aktienzahl in der Berichtswaehrung, Kurs in der Handelswaehrung (gleiche Waehrung)
        fun kuv(umsatz: Double, aktien: Double, kurs: Double) =
            Historie078.vielfach(Historie078.Art.KUV, Historie078.Basis(0L, null, umsatz, null, null, aktien, null, null), kurs)!!
        assertEquals(5.40, kuv(3.9387e10, 1.154204232e9, 184.30), 0.01)       // SAP.DE, Euro
        assertEquals(11.63, kuv(3.94735e10, 3.85417742e8, 1191.40), 0.01)      // ASML.AS, Euro
        assertEquals(0.76, kuv(5.3016662e13, 1.1778247313e10, 3429.0), 0.01)    // 7203.T, Yen (Umsatz in Yen, Kurs in Yen)
    }

    @Test fun epsAusGewinnOhneAktienzahlOderBeiVerlustKeinPunkt() {
        val r = Historie078.yahooReihen(antwort(reihe("trailingNetIncome", "2026-09-30" to 1.0e9, "2025-09-30" to -2.0e9)))
        val aktien = listOf(Historie078.Punkt(Historie078.datum("2026-09-30")!!, 1.0e9))
        val eps = Historie078.epsAusGewinn(r, aktien)
        assertEquals(1, eps.size)
        assertEquals(1.0, eps.single().wert, 1e-9)
        assertTrue(Historie078.epsAusGewinn(r, emptyList()).isEmpty())
        // Liefert Yahoo selbst einen Gewinn je Aktie, gilt er
        val mit = Historie078.basenYahoo(
            Historie078.yahooReihen(antwort(reihe("trailingDilutedEPS", "2026-09-30" to 7.5), reihe("trailingNetIncome", "2026-09-30" to 1.0e9), reihe("quarterlyOrdinarySharesNumber", "2026-09-30" to 1.0e9))),
        )
        assertEquals(7.5, mit.single().eps!!, 1e-9)
    }

    // ---------------------------------------------------------------- 3. Realty Income: AFFO je Aktie

    private fun reitEingabe(jahre: List<Qualitaet.Jahr>, aktienHeute: Double) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.REIT, kurs = 59.17, kgv = 40.5, verlust = false, jahre = jahre, aktien = aktienHeute, kasse = null, schulden = null, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 5.5, ausschuettung = 0.0, dividendenrendite5J = 5.1, beta = 0.8, risikofrei = 4.3,
        anleihezins = null, lynch = null, branche = "REIT - Retail",
    )

    @Test fun affoJeAktieNimmtJedesJahrMitSeinerAktienzahl() {
        // Realty Income, Rohwerte von Yahoo (15.12.2026): Gewinn plus Abschreibungen je Jahr, Aktien am Jahresende (Kapitalerhoehungen: 660 auf 934 Millionen)
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 869.408e6, abschreibungen = 1670.389e6, aktien = 660.300195e6),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 872.309e6, abschreibungen = 1895.177e6, aktien = 752.46e6),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 860.772e6, abschreibungen = 2395.644e6, aktien = 891.511e6),
            Qualitaet.Jahr("2025-12-31", nettogewinn = 1058.59e6, abschreibungen = 2524.2e6, aktien = 933.975e6),
        )
        val e = reitEingabe(jahre, aktienHeute = 951e6)
        val r = Bewertungsmodelle085.reitAffo(e)
        val basis = r.annahmen.first { it.art == Bewertungsmodelle085.Art.AFFO_JE_AKTIE }.wert
        // Ohne Erhaltungs-CapEx gilt 85 % des FFO: je Jahr durch die Aktien dieses Jahres (3,13 / 3,11 / 3,26), Mittel der letzten drei Jahre
        assertEquals(3.164, basis, 0.001)
        // Eigenrechnung des Pruefers: Mittel der Gesamtwerte durch die Aktien von heute (951 Millionen): 2,86, weil die spaeteren Kapitalerhoehungen rueckwirkend verduennen
        val summen = jahre.takeLast(3).map { (it.nettogewinn!! + it.abschreibungen!!) * 0.85 }
        val pruefer = summen.average() / 951e6
        assertEquals(2.862, pruefer, 0.001)
        assertTrue(basis > pruefer * 1.10)
        // FFO je Aktie 2022 bis 2025: 3,85 auf 3,84, also kein Wachstum (Gesamtwert +12 % im Jahr): Wachstum 0
        assertEquals(0.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-9)
        // Wert je Aktie nach der Formel (fuenf Jahre g, fuenf Jahre Abklingen auf 2 %, ewig 2 %) mit dem Satz des Modells: 45,7 bei 8,3 %; der Pruefer kommt auf 41 bis 47
        val k = Kapitalkosten.satz(e).eigenkapital
        fun wert(b: Double, g: Double, rr: Double, gt: Double = 2.0): Double {
            var cf = b; var summe = 0.0
            for (t in 1..10) { val w = if (t <= 5) g else g + (gt - g) * (t - 5) / 5; cf *= 1 + w / 100; summe += cf / Math.pow(1 + rr / 100, t.toDouble()) }
            return summe + cf * (1 + gt / 100) / ((rr - gt) / 100) / Math.pow(1 + rr / 100, 10.0)
        }
        assertEquals(wert(basis, 0.0, k), r.wertJeAktie!!, 0.01)
        assertEquals(8.3, k, 0.001)
        assertTrue(r.wertJeAktie!! in 41.0..48.0)
    }

    // ---------------------------------------------------------------- 4. Exxon: SEC-Reihe trotz nachhinkendem Gewinn

    @Test fun secReiheMitNachhinkendemGewinnBleibtTauglich() {
        // Exxon am 15.12.2026: SEC-Gewinn je Aktie 5,94 (bis 31.03.), Seite 9,72 (bis 30.09.), Kurs 151,23: KGV SEC 25,5 gegen Seite 15,56, Verhaeltnis 1,64 (knapp unter 1,67);
        // bei etwas hoeherem Kurs oder Gewinn lag es darueber, die Karte fiel auf die vier Jahre aus Yahoo zurueck
        val sec = listOf(Historie078.Basis(1L, 5.94, 3.34e11, null, null, 4.14e9, null, null))
        val seite = 15.56
        val kgvSec = 151.23 / 5.94
        assertTrue(Historie078.adsStimmig(kgvSec, seite))
        val hoeher = kgvSec * 1.06
        assertFalse(Historie078.adsStimmig(hoeher, seite))
        // Aktienzahl der Seite 4,2 Mrd.: gleiche Einheit, die SEC-Reihe zaehlt trotz des Abstands
        assertTrue(Historie078.quelleTauglich(hoeher, seite, sec, 4.2e9, sec = true))
        // Hinterlegungsschein: Seite zaehlt 5,19 Mrd. Scheine, die Reihe 25,9 Mrd. Stammaktien, und das KGV liegt fuenfmal darueber: keine taugliche Quelle
        val ads = listOf(Historie078.Basis(1L, 2.0, 3.0e12, null, null, 25.9e9, null, null))
        assertFalse(Historie078.quelleTauglich(5.0 * 20.0, 20.0, ads, 5.19e9, sec = true))
        // Die Ausnahme gilt nur fuer SEC-Reihen, nicht fuer Yahoo (dessen Gewinn kommt jetzt aus Gewinn durch Aktien je Stammaktie)
        assertFalse(Historie078.quelleTauglich(hoeher, seite, sec, 4.2e9, sec = false))
        // ohne Aktienzahl der Seite gilt allein das KGV
        assertFalse(Historie078.quelleTauglich(hoeher, seite, sec, null, sec = true))
        assertFalse(Historie078.aktienStimmig(emptyList(), 4.2e9))
    }

    @Test fun exxonSecReiheAusHoldingUndVorgaengerin() {
        // Seit 2026 fuehrt das Kuerzel XOM in der SEC-Liste zur ExxonMobil Holdings Corp (CIK 2115436, nur junge Berichte); die Geschichte steht bei Exxon Mobil Corp (CIK 34088)
        val kuerzel = """{"0":{"cik_str":2115436,"ticker":"XOM","title":"ExxonMobil Holdings Corp"}}"""
        assertEquals("2115436", app.tryfolio.market.SecFormen.cikAusKuerzeln(kuerzel, "XOM"))
        assertEquals(listOf("34088"), app.tryfolio.market.SecFormen.VORGAENGER["XOM"])
        fun tag(iso: String) = Historie078.datum(iso)!!
        fun q(von: String, bis: String, w: Double, filed: String) = Historie078.Fakt(tag(von), tag(bis), w, tag(filed))
        val holding = listOf(q("2026-07-01", "2026-09-30", 9.9, "2026-11-02"), q("2026-01-01", "2026-03-31", 1.0, "2026-05-04"))
        val vorgaengerin = listOf(q("2025-10-01", "2025-12-31", 1.7, "2026-02-18"), q("2026-01-01", "2026-03-31", 0.5, "2026-05-04"), q("2025-07-01", "2025-09-30", 1.76, "2025-11-03"))
        val z = Historie078.faktenAusCiks(listOf(holding, vorgaengerin))
        // vier Perioden, aufsteigend; die doppelte Periode (Q1 2026) hat den Wert der Holding
        assertEquals(4, z.size)
        assertEquals(listOf("2025-09-30", "2025-12-31", "2026-03-31", "2026-09-30"), z.map { java.time.LocalDate.ofEpochDay(it.ende).toString() })
        assertEquals(1.0, z.first { it.ende == tag("2026-03-31") }.wert, 1e-9)
        // eine einzelne Liste bleibt unveraendert
        assertEquals(holding, Historie078.faktenAusCiks(listOf(holding)))
    }

    // ---------------------------------------------------------------- 5. Branchenphase in Stuecken zu 20

    @Test fun abfrageInStueckenZuZwanzig() {
        val symbole = (1..21).map { "S$it" }
        val stuecke = MarketApi.abfrageStuecke(symbole)
        assertEquals(listOf(20, 1), stuecke.map { it.size })
        assertEquals(symbole, stuecke.flatten())
        assertTrue(MarketApi.abfrageStuecke(emptyList()).isEmpty())
        // die USA-Liste der Branchenphase hat 21 Eintraege, keiner geht verloren
        assertEquals(Branchenphase.USA.size, MarketApi.abfrageStuecke(Branchenphase.USA.map { it.symbol }).sumOf { it.size })
    }

    // ---------------------------------------------------------------- 6. Insider-Netzstand vor Waage und Insiderzeile

    @Test fun insiderNetzStandSchnellerAbrufUndFristFallbackEinmalJeWert() = runBlocking {
        InsiderNetzStand.vergessen()
        var aufrufe = 0
        // Netzantwort innerhalb der Frist
        assertFalse(InsiderNetzStand.bereit("AAPL|"))
        assertTrue(InsiderNetzStand.sichern("AAPL|", frist = 500L) { aufrufe++ })
        assertTrue(InsiderNetzStand.bereit("AAPL|"))
        // zweiter Aufruf holt nicht noch einmal
        assertTrue(InsiderNetzStand.sichern("AAPL|", frist = 500L) { aufrufe++ })
        assertEquals(1, aufrufe)
        // Netz zu langsam: nach der Frist gilt der Geraetestand, der Wert ist als erledigt vermerkt (kein spaeteres Springen)
        var lang = 0
        assertFalse(InsiderNetzStand.sichern("ZZZ|", frist = 50L) { lang++; delay(2_000L) })
        assertTrue(InsiderNetzStand.bereit("ZZZ|"))
        assertTrue(InsiderNetzStand.sichern("ZZZ|", frist = 50L) { lang++ })
        assertEquals(1, lang)
        InsiderNetzStand.vergessen()
    }

    @Test fun insiderFristIstAchtSekunden() {
        assertEquals(8_000L, app.tryfolio.ui.INSIDER_FRIST_MS)
    }
}
