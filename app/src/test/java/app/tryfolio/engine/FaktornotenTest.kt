package app.tryfolio.engine

import app.tryfolio.engine.Faktornoten.Baustein
import app.tryfolio.engine.Faktornoten.Ebene
import app.tryfolio.engine.Faktornoten.Grund
import app.tryfolio.engine.Faktornoten.Kz
import app.tryfolio.engine.Faktornoten.Note
import app.tryfolio.i18n.FaktornotenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Faktornoten und Dividendennoten mit erfundenen Werten: Perzentil, Kehrwerte, Mindestzahl, Notenschwellen, Gruppenwahl,
// Kuerzung mit Toleranz, Dividende ohne Zahlung.
class FaktornotenTest {

    private fun zeile(
        symbol: String, branche: String = "SOFTWARE", sektor: String = "TECHNOLOGIE", werte: Map<Kz, Double>, finanz: Boolean = false, zahlt: Boolean = false,
    ) = Faktornoten.Zeile(symbol, branche, sektor, finanz, zahlt, werte)

    // Bewertung mit drei Kennzahlen (mindestens drei von sechs); Wert i steigt mit dem Namen
    private fun bewertung(v: Double) = mapOf(Kz.GEWINNRENDITE to v, Kz.GEWINNRENDITE_ERW to v, Kz.FCF_RENDITE to v)

    private fun gruppe(n: Int, branche: String = "SOFTWARE", sektor: String = "TECHNOLOGIE", ab: Int = 0) =
        (1..n).map { zeile("$branche$sektor${ab + it}", branche, sektor, bewertung((ab + it).toDouble())) }

    // ---------------------------------------------------------------- Perzentil

    @Test
    fun perzentilNachRangMinusEinHalb() {
        val s = DoubleArray(10) { it + 1.0 }
        assertEquals(95.0, Faktornoten.perzentil(10.0, s), 1e-9)
        assertEquals(5.0, Faktornoten.perzentil(1.0, s), 1e-9)
        assertEquals(55.0, Faktornoten.perzentil(6.0, s), 1e-9)
    }

    @Test
    fun perzentilGleicheWerteBekommenDenMittelrang() {
        val s = doubleArrayOf(1.0, 2.0, 2.0, 2.0, 3.0)
        assertEquals(50.0, Faktornoten.perzentil(2.0, s), 1e-9)
        // ohne Streuung steht jeder in der Mitte
        assertEquals(50.0, Faktornoten.perzentil(7.0, DoubleArray(10) { 7.0 }), 1e-9)
    }

    @Test
    fun perzentilKleinerIstBesserDreht() {
        val s = DoubleArray(10) { it + 1.0 }
        assertEquals(95.0, Faktornoten.perzentil(1.0, s, hoeherBesser = false), 1e-9)
        assertEquals(5.0, Faktornoten.perzentil(10.0, s, hoeherBesser = false), 1e-9)
    }

    // ---------------------------------------------------------------- Stufen

    @Test
    fun notenSchwellenGehoerenZurHoeherenStufe() {
        assertEquals(Note.A_PLUS, Faktornoten.note(92.0))
        assertEquals(Note.A, Faktornoten.note(91.99))
        assertEquals(Note.A, Faktornoten.note(84.0))
        assertEquals(Note.A_MINUS, Faktornoten.note(83.9))
        assertEquals(Note.B, Faktornoten.note(58.0))
        assertEquals(Note.C_MINUS, Faktornoten.note(24.0))
        assertEquals(Note.D_MINUS, Faktornoten.note(5.0))
        assertEquals(Note.F, Faktornoten.note(4.99))
        assertEquals(Note.F, Faktornoten.note(0.0))
        assertEquals(Note.A_PLUS, Faktornoten.note(100.0))
        assertEquals("A+", Note.A_PLUS.text)
        assertEquals("D-", Note.D_MINUS.text)
    }

    @Test
    fun besteUndSchlechtesteDerGruppeErreichenDieAussenstufen() {
        val alle = gruppe(20)
        val bester = alle.last()
        val schlechtester = alle.first()
        val oben = Faktornoten.bewerten(bester, alle, Baustein.BEWERTUNG)
        val unten = Faktornoten.bewerten(schlechtester, alle, Baustein.BEWERTUNG)
        assertEquals(Note.A_PLUS, oben.note)
        assertEquals(Note.F, unten.note)
        assertEquals(97.5, oben.perzentil!!, 1e-9)
        assertEquals(2.5, unten.perzentil!!, 1e-9)
    }

    @Test
    fun zweiterSchrittDehntDasKlumpendeMittel() {
        // Zwei gegenlaeufige Kennzahlen und eine gleichlaufende: das Mittel klumpt zwischen 34 und 66, das Endperzentil nutzt die ganze Spanne
        val alle = (1..20).map { i ->
            zeile("W$i", werte = mapOf(Kz.GEWINNRENDITE to i.toDouble(), Kz.GEWINNRENDITE_ERW to (21 - i).toDouble(), Kz.FCF_RENDITE to i.toDouble()))
        }
        val e = Faktornoten.bewerten(alle[9], alle, Baustein.BEWERTUNG)
        assertNotNull(e.note)
        assertEquals(3, e.kennzahlen.size)
        val ps = alle.map { Faktornoten.bewerten(it, alle, Baustein.BEWERTUNG).perzentil!! }
        assertTrue(ps.max() - ps.min() > 80.0)
    }

    // ---------------------------------------------------------------- Mindestzahl und Auffuellen

    @Test
    fun wenigerAlsDieHaelfteDerKennzahlenGibtKeineNote() {
        val alle = gruppe(20)
        val ziel = zeile("Z", werte = mapOf(Kz.GEWINNRENDITE to 5.0, Kz.GEWINNRENDITE_ERW to 6.0))
        val e = Faktornoten.bewerten(ziel, alle + ziel, Baustein.BEWERTUNG)
        assertNull(e.note)
        assertEquals(Grund.ZU_WENIG_KENNZAHLEN, e.grund)
        assertEquals(2, e.verfuegbar)
        assertEquals(6, e.moeglich)
        val drei = zeile("Z", werte = bewertung(5.0))
        assertNotNull(Faktornoten.bewerten(drei, alle + drei, Baustein.BEWERTUNG).note)
    }

    @Test
    fun fehlendeKennzahlenWerdenNieMitNullAufgefuellt() {
        // Die anderen haben alle drei Werte 10, der Wert Z nur zwei mit 10 und ein fehlendes: sein Mittel ist 50, nicht 33
        val andere = (1..15).map { i -> zeile("A$i", werte = bewertung(i.toDouble())) }
        val z = zeile("Z", werte = mapOf(Kz.GEWINNRENDITE to 8.0, Kz.GEWINNRENDITE_ERW to 8.0))
        val e = Faktornoten.bewerten(z, andere + z, Baustein.BEWERTUNG)
        // Z hat nur zwei der drei Kennzahlen im Vergleich: mindestens die Haelfte von sechs ist drei, also keine Note
        assertNull(e.note)
        val finanz = zeile("F", branche = "BANKEN", sektor = "FINANZEN", finanz = true, werte = mapOf(Kz.GEWINNRENDITE to 8.0, Kz.GEWINNRENDITE_ERW to 8.0))
        val banken = (1..15).map { i -> zeile("B$i", branche = "BANKEN", sektor = "FINANZEN", finanz = true, werte = mapOf(Kz.GEWINNRENDITE to i.toDouble(), Kz.GEWINNRENDITE_ERW to i.toDouble())) }
        // Fuer Finanzwerte reichen zwei von vier
        val f = Faktornoten.bewerten(finanz, banken + finanz, Baustein.BEWERTUNG)
        assertNotNull(f.note)
        assertEquals(2, f.kennzahlen.size)
    }

    // ---------------------------------------------------------------- Gruppenwahl

    @Test
    fun brancheMitZehnWertenGilt() {
        val alle = gruppe(10) + gruppe(30, "ELEKTRO", "TECHNOLOGIE", ab = 100)
        val e = Faktornoten.bewerten(alle[3], alle, Baustein.BEWERTUNG)
        assertEquals(Ebene.BRANCHE, e.gruppe!!.ebene)
        assertEquals("SOFTWARE", e.gruppe!!.schluessel)
        assertEquals(10, e.gruppe!!.groesse)
    }

    @Test
    fun zuKleineBrancheWeichtAufDenSektorAus() {
        val alle = gruppe(9) + gruppe(30, "ELEKTRO", "TECHNOLOGIE", ab = 100) + gruppe(30, "BANKEN", "FINANZEN", ab = 200)
        val e = Faktornoten.bewerten(alle[3], alle, Baustein.BEWERTUNG)
        assertEquals(Ebene.SEKTOR, e.gruppe!!.ebene)
        assertEquals("TECHNOLOGIE", e.gruppe!!.schluessel)
        assertEquals(39, e.gruppe!!.groesse)
    }

    @Test
    fun zuKleinerSektorWeichtAufDenMarktAus() {
        val alle = gruppe(5) + gruppe(4, "ELEKTRO", "TECHNOLOGIE", ab = 100) + gruppe(30, "BANKEN", "FINANZEN", ab = 200)
        val e = Faktornoten.bewerten(alle[3], alle, Baustein.BEWERTUNG)
        assertEquals(Ebene.MARKT, e.gruppe!!.ebene)
        assertEquals(39, e.gruppe!!.groesse)
    }

    @Test
    fun ohneZehnVergleichswerteKeineNote() {
        val alle = gruppe(6)
        val e = Faktornoten.bewerten(alle[2], alle, Baustein.BEWERTUNG)
        assertNull(e.note)
        assertEquals(Grund.ZU_WENIG_VERGLEICH, e.grund)
    }

    @Test
    fun werteOhneBrancheUndSektorSindImMarktOderOhneNote() {
        val andere = gruppe(30)
        val z = zeile("Z", branche = "", sektor = "", werte = bewertung(15.0))
        val e = Faktornoten.bewerten(z, andere + z, Baustein.BEWERTUNG)
        assertEquals(Ebene.MARKT, e.gruppe!!.ebene)
        assertEquals(31, e.gruppe!!.groesse)
    }

    @Test
    fun sektorAusKatalogBrancheOderQuelle() {
        assertEquals("TECHNOLOGIE", Faktornoten.sektorVon("HALBLEITER", ""))
        assertEquals("GESUNDHEIT", Faktornoten.sektorVon("PHARMA", "Industrials"))
        assertEquals("ENERGIE", Faktornoten.sektorVon("", "Energy"))
        assertEquals("", Faktornoten.sektorVon("", ""))
    }

    // ---------------------------------------------------------------- Kehrwerte und Daten

    private fun daten(symbol: String = "X", branche: String = "SOFTWARE", f: (Aktienfinder.Daten) -> Aktienfinder.Daten = { it }) =
        f(Aktienfinder.Daten(symbol = symbol, name = symbol, branche = branche))

    @Test
    fun gewinnrenditeIstDerKehrwertDesKgvUndVerlustIstSchlechtester() {
        val z = Faktornoten.zeile(daten { it.copy(kgv = 20.0, kgvErwartet = 12.5) })
        assertEquals(5.0, z.werte.getValue(Kz.GEWINNRENDITE), 1e-9)
        assertEquals(8.0, z.werte.getValue(Kz.GEWINNRENDITE_ERW), 1e-9)
        val verlust = Faktornoten.zeile(daten { it.copy(kgv = null, gewinn = -1.2, gewinnErwartet = -0.4) })
        assertEquals(Faktornoten.VERLUST_RENDITE, verlust.werte.getValue(Kz.GEWINNRENDITE), 0.0)
        assertEquals(Faktornoten.VERLUST_RENDITE, verlust.werte.getValue(Kz.GEWINNRENDITE_ERW), 0.0)
        assertTrue(verlust.werte.getValue(Kz.GEWINNRENDITE) < z.werte.getValue(Kz.GEWINNRENDITE))
        // Ohne Angabe fehlt der Wert statt zu zaehlen
        assertFalse(Faktornoten.zeile(daten()).werte.containsKey(Kz.GEWINNRENDITE))
    }

    @Test
    fun verhaeltnisseGehenAlsKehrwertEinUndDieAnzeigeRechnetZurueck() {
        val z = Faktornoten.zeile(daten { it.copy(evEbitda = 10.0, kuv = 4.0, peg = 2.0) })
        assertEquals(0.1, z.werte.getValue(Kz.EBITDA_RENDITE), 1e-9)
        assertEquals(0.25, z.werte.getValue(Kz.UMSATZ_RENDITE), 1e-9)
        assertEquals(0.5, z.werte.getValue(Kz.PEG_RENDITE), 1e-9)
        assertEquals(10.0, Kz.EBITDA_RENDITE.anzeige(0.1)!!, 1e-9)
        // Das guenstigere (kleinere) Verhaeltnis liegt im Rang vorn
        val alle = (1..12).map { i -> zeile("V$i", werte = mapOf(Kz.EBITDA_RENDITE to 1.0 / (i + 4), Kz.UMSATZ_RENDITE to 1.0 / (i + 1), Kz.PEG_RENDITE to 1.0 / (i + 2))) }
        val gut = Faktornoten.bewerten(alle.first(), alle, Baustein.BEWERTUNG)
        val teuer = Faktornoten.bewerten(alle.last(), alle, Baustein.BEWERTUNG)
        assertTrue(gut.perzentil!! > teuer.perzentil!!)
    }

    @Test
    fun finanzwerteBekommenDieKennzahlenFuerBanken() {
        val bank = Faktornoten.zeile(daten("B", "BANKEN") { it.copy(kgv = 10.0, kbv = 0.8) })
        assertTrue(bank.finanz)
        assertEquals(1.25, bank.werte.getValue(Kz.BUCHWERT_RENDITE), 1e-9)
        assertEquals(4, Baustein.BEWERTUNG.kennzahlen(true).size)
        assertEquals(6, Baustein.BEWERTUNG.kennzahlen(false).size)
        assertFalse(Faktornoten.zeile(daten()).finanz)
    }

    @Test
    fun negativesEigenkapitalIstSchlechtesterWertBeimBuchwertUndFehltBeiRoe() {
        val z = Faktornoten.zeile(daten { it.copy(kbv = null, buchwert = -3.0, eigenkapitalRendite = 80.0) })
        assertEquals(0.0, z.werte.getValue(Kz.BUCHWERT_RENDITE), 0.0)
        assertFalse(z.werte.containsKey(Kz.ROE))
    }

    // ---------------------------------------------------------------- Dividende

    private fun zahler(n: Int, branche: String = "NAHRUNG", sektor: String = "KONSUM_BASIS") = (1..n).map { i ->
        zeile(
            "D$i", branche, sektor, zahlt = true,
            werte = mapOf(
                Kz.FCF_PAYOUT to 90.0 - i, Kz.GEWINN_PAYOUT to 90.0 - i, Kz.DECKUNG to i.toDouble(), Kz.VERSCHULDUNG to 2.0 - i / 10.0, Kz.ZINSDECKUNG to i.toDouble(),
                Kz.DPS_CAGR3 to i.toDouble(), Kz.DPS_CAGR5 to i.toDouble(), Kz.AKTIONAERSRENDITE to 1.0 + i / 10.0,
                Kz.JAHRE_OHNE_KUERZUNG to i.toDouble(), Kz.KUERZUNGEN to (15 - i).toDouble(),
            ),
        )
    }

    @Test
    fun ohneDividendeKeineDividendennoten() {
        val ziel = zeile("N", zahlt = false, werte = bewertung(3.0))
        assertNull(Faktornoten.dividende(ziel, zahler(20) + ziel))
        val gesamt = Faktornoten.alle(ziel, zahler(20) + ziel)
        assertNull(gesamt.dividende)
        assertEquals(5, gesamt.faktoren.size)
    }

    @Test
    fun dividendennotenGeltenNurGegenZahler() {
        val z = zahler(20)
        val nichtzahler = (1..50).map { zeile("N$it", "NAHRUNG", "KONSUM_BASIS", werte = bewertung(it.toDouble())) }
        val d = Faktornoten.dividende(z.last(), z + nichtzahler)!!
        assertEquals(4, d.teile.size)
        assertTrue(d.teile.all { it.note != null })
        val sicher = d.teile.first { it.baustein == Baustein.DIV_SICHERHEIT }
        assertEquals(20, sicher.gruppe!!.groesse)
        assertEquals(Note.A_PLUS, sicher.note)
        val schlecht = Faktornoten.dividende(z.first(), z + nichtzahler)!!
        assertEquals(Note.F, schlecht.teile.first { it.baustein == Baustein.DIV_SICHERHEIT }.note)
    }

    @Test
    fun renditeZaehltNurBisZumPerzentil90() {
        val z = zahler(20)
        val e = Faktornoten.dividende(z.last(), z)!!.teile.first { it.baustein == Baustein.DIV_RENDITE }
        assertEquals(Faktornoten.DECKEL_RENDITE, e.perzentil!!, 1e-9)
        assertEquals(Note.A, e.note)
        assertEquals(Faktornoten.Hinweis.DECKEL, e.hinweis)
    }

    @Test
    fun dividendenfalleMindertDieRenditenote() {
        val basis = zahler(20)
        val ziel = zeile(
            "F", "NAHRUNG", "KONSUM_BASIS", zahlt = true,
            werte = basis.last().werte + mapOf(Kz.AKTIONAERSRENDITE to 9.0, Kz.GEWINN_PAYOUT to 140.0),
        )
        val d = Faktornoten.dividende(ziel, basis + ziel)!!
        assertTrue(d.falle)
        val r = d.teile.first { it.baustein == Baustein.DIV_RENDITE }
        assertEquals(Faktornoten.FALLE_PERZENTIL, r.perzentil!!, 1e-9)
        assertEquals(Faktornoten.Hinweis.FALLE, r.hinweis)
        assertEquals(Note.C_MINUS, r.note)
        // Hohe Rendite bei gedecktem Payout ist keine Falle
        val gedeckt = zeile("G", "NAHRUNG", "KONSUM_BASIS", zahlt = true, werte = ziel.werte + mapOf(Kz.GEWINN_PAYOUT to 60.0, Kz.FCF_PAYOUT to 70.0))
        assertFalse(Faktornoten.dividende(gedeckt, basis + gedeckt)!!.falle)
    }

    // ---------------------------------------------------------------- Dividendenhistorie

    private val TAG = 86_400_000L

    // Vierteljaehrliche Zahlungen ab 2020 mit je einem Betrag je Jahr; jahre: Betrag je Zahlung im Jahr 2020, 2021, ...
    private fun quartale(betraege: List<Double>): List<Pair<Long, Double>> {
        val start = 18_262L // 2020-01-01 in Tagen
        return betraege.flatMapIndexed { j, b -> (0 until 4).map { q -> (start + j * 365L + q * 91L) * TAG to b } }
    }

    // Zwanzig Tage nach der letzten Zahlung
    private fun jetzt(z: List<Pair<Long, Double>>) = (z.last().first / TAG + 20) * TAG

    @Test
    fun kuerzungBisZweiProzentIstKeineKuerzung() {
        val q1 = quartale(listOf(1.0, 1.0, 1.0, 1.0, 1.0))
        val ohne = Faktornoten.statistik(q1, jetzt(q1))!!
        assertEquals(0, ohne.kuerzungen)
        assertEquals(4, ohne.jahreOhneKuerzung)
        // 1,5 Prozent weniger: innerhalb der Toleranz
        val q2 = quartale(listOf(1.0, 1.0, 1.0, 1.0, 0.985))
        val klein = Faktornoten.statistik(q2, jetzt(q2))!!
        assertEquals(0, klein.kuerzungen)
        // 3 Prozent weniger: gekuerzt, und zwar im juengsten Jahr
        val q3 = quartale(listOf(1.0, 1.0, 1.0, 1.0, 0.97))
        val gekuerzt = Faktornoten.statistik(q3, jetzt(q3))!!
        assertEquals(1, gekuerzt.kuerzungen)
        assertEquals(0, gekuerzt.jahreOhneKuerzung)
    }

    @Test
    fun jahreSeitDerLetztenKuerzungUndWachstum() {
        // 2020 bis 2025: Kuerzung von 2021 auf 2022, danach steigend
        val q = quartale(listOf(1.0, 1.0, 0.8, 0.88, 0.968, 1.0648))
        val s = Faktornoten.statistik(q, jetzt(q))!!
        assertEquals(1, s.kuerzungen)
        assertEquals(3, s.jahreOhneKuerzung)
        assertEquals(0.10, s.cagr3!! / 100.0, 1e-6)
        assertNotNull(s.cagr5)
        assertEquals(6, s.jahresSummen.size)
        assertEquals(4.0, s.jahresSummen.first(), 1e-9)
    }

    @Test
    fun ausgesetzteZahlungZaehltAlsKuerzung() {
        // Drei Jahre Zahlung, danach seit zwei Jahren keine mehr
        val z = quartale(listOf(1.0, 1.0, 1.0))
        val s = Faktornoten.statistik(z, jetzt(z) + 700 * TAG)!!
        assertTrue(s.ausgesetzt)
        assertEquals(1, s.kuerzungen)
        assertEquals(0, s.jahreOhneKuerzung)
    }

    @Test
    fun verschobeneTermineErzeugenKeineScheinkuerzung() {
        // Jedes Jahr vier Zahlungen, aber im zweiten Jahr rutscht der Termin ueber den Jahreswechsel: Bloecke zu vier Zahlungen bleiben gleich
        val start = 18_262L
        val tage = listOf(start + 5, start + 96, start + 187, start + 278, start + 369, start + 460, start + 551, start + 642 - 3)
        val z = tage.map { it * TAG to 1.0 }
        val s = Faktornoten.statistik(z, (tage.last() + 10) * TAG)!!
        assertEquals(0, s.kuerzungen)
    }

    @Test
    fun zuWenigZahlungenGebenKeineStatistik() {
        assertNull(Faktornoten.statistik(emptyList(), 18_400L * TAG))
        assertNull(Faktornoten.statistik(listOf(18_300L * TAG to 1.0), 18_400L * TAG))
        // Weniger als zwei Jahresbloecke
        val eins = quartale(listOf(1.0))
        assertNull(Faktornoten.statistik(eins, jetzt(eins)))
    }

    // ---------------------------------------------------------------- Abschluesse und Schaetzungen

    @Test
    fun wachstumUndPayoutsAusDenJahren() {
        fun jahr(j: Int, umsatz: Double, gewinn: Double, eps: Double) = Qualitaet.Jahr(
            ende = "$j-12-31", umsatz = umsatz, nettogewinn = gewinn, gewinnJeAktie = eps, ebit = umsatz * 0.2,
            investiertesKapital = umsatz, steuersatz = 0.25, dividenden = gewinn * 0.5, freierCashflow = gewinn * 0.8,
            cashflow = gewinn * 1.5, capex = -gewinn * 0.5, zinsaufwand = umsatz * 0.02,
        )
        val jahre = listOf(jahr(2021, 100.0, 10.0, 1.0), jahr(2022, 110.0, 12.0, 1.2), jahr(2023, 121.0, 14.4, 1.44), jahr(2024, 133.1, 17.28, 1.728))
        val w = Faktornoten.ausJahren(jahre)
        assertEquals(10.0, w.getValue(Kz.UMSATZ_CAGR), 1e-6)
        assertEquals(20.0, w.getValue(Kz.EPS_CAGR), 1e-6)
        assertEquals(20.0, w.getValue(Kz.EBIT_MARGE), 1e-6)
        assertEquals(15.0, w.getValue(Kz.ROIC), 1e-6)
        assertEquals(50.0, w.getValue(Kz.GEWINN_PAYOUT), 1e-6)
        assertEquals(62.5, w.getValue(Kz.FCF_PAYOUT), 1e-6)
        // Cashflow 1,5 durch Capex 0,5 plus Dividende 0,5 des Gewinns
        assertEquals(1.5, w.getValue(Kz.DECKUNG), 1e-6)
        assertEquals(10.0, w.getValue(Kz.ZINSDECKUNG), 1e-6)
    }

    @Test
    fun verlustJahrMitDividendeIstSchlechtesterPayoutUndWachstumBrauchtPositiveWerte() {
        val j1 = Qualitaet.Jahr(ende = "2022-12-31", umsatz = 100.0, nettogewinn = -5.0, gewinnJeAktie = -0.5)
        val j2 = Qualitaet.Jahr(ende = "2023-12-31", umsatz = 90.0, nettogewinn = -4.0, gewinnJeAktie = -0.4, dividenden = 2.0)
        val j3 = Qualitaet.Jahr(ende = "2024-12-31", umsatz = 95.0, nettogewinn = -3.0, gewinnJeAktie = -0.3, dividenden = 2.0, freierCashflow = -1.0)
        val w = Faktornoten.ausJahren(listOf(j1, j2, j3))
        assertEquals(Faktornoten.SCHLECHTESTER_PAYOUT, w.getValue(Kz.GEWINN_PAYOUT), 0.0)
        assertEquals(Faktornoten.SCHLECHTESTER_PAYOUT, w.getValue(Kz.FCF_PAYOUT), 0.0)
        assertFalse(w.containsKey(Kz.EPS_CAGR))
        assertTrue(w.containsKey(Kz.UMSATZ_CAGR))
        assertTrue(Faktornoten.ausJahren(emptyList()).isEmpty())
    }

    @Test
    fun schaetzungsaenderungenAusDemMittelDerBeidenJahre() {
        val laufend = Revisionen.Eingabe("0y", analysten = 20, heute = 5.5, vor30 = 5.2, vor90 = 5.0, hoch30 = 8, runter30 = 2)
        val naechstes = Revisionen.Eingabe("+1y", analysten = 20, heute = 6.0, vor30 = 6.0, vor90 = 6.6, hoch30 = 2, runter30 = 6)
        val w = Faktornoten.revisionen(listOf(laufend, naechstes))
        // +10 Prozent und -9,0909 Prozent, Mittel
        assertEquals((10.0 - 100.0 * 0.6 / 6.6) / 2.0, w.getValue(Kz.REV_90), 1e-6)
        assertEquals((100.0 * 0.3 / 5.2 + 0.0) / 2.0, w.getValue(Kz.REV_30), 1e-6)
        assertEquals((30.0 + -20.0) / 2.0, w.getValue(Kz.REV_BREITE), 1e-6)
        // Ohne Angaben keine Werte, bei einer Schaetzung nahe null fehlt die Aenderung
        assertTrue(Faktornoten.revisionen(emptyList()).isEmpty())
        val nullnah = Faktornoten.revisionen(listOf(Revisionen.Eingabe("0y", heute = 0.3, vor90 = 0.0)))
        assertFalse(nullnah.containsKey(Kz.REV_90))
        // Eine kleiner werdende Verlustschaetzung gilt als Anstieg
        val verlust = Faktornoten.revisionen(listOf(Revisionen.Eingabe("0y", heute = -1.0, vor90 = -2.0)))
        assertEquals(50.0, verlust.getValue(Kz.REV_90), 1e-9)
    }

    // ---------------------------------------------------------------- Texte

    @Test
    fun alleTexteDaUndZweisprachig() {
        assertEquals(FaktornotenTexte.schluessel(true), FaktornotenTexte.schluessel(false))
        for (deutsch in listOf(true, false)) {
            Kz.entries.forEach { assertTrue("kz.${it.name}", FaktornotenTexte.text(deutsch, "kz." + it.name).isNotBlank()) }
            Baustein.entries.forEach { assertTrue("baustein.${it.name}", FaktornotenTexte.text(deutsch, "baustein." + it.name).isNotBlank()) }
            listOf("TECHNOLOGIE", "FINANZEN", "GESUNDHEIT", "INDUSTRIE", "KONSUM_ZYKLISCH", "KONSUM_BASIS", "ENERGIE", "GRUNDSTOFFE", "VERSORGER", "IMMOBILIEN", "KOMMUNIKATION")
                .forEach { assertTrue("sektor.$it", FaktornotenTexte.text(deutsch, "sektor.$it").isNotBlank()) }
            Faktornoten.Hinweis.entries.forEach { assertTrue(FaktornotenTexte.text(deutsch, "hinweis." + it.name).isNotBlank()) }
            Grund.entries.forEach { assertTrue(FaktornotenTexte.text(deutsch, "keine." + it.name, "1", "2").isNotBlank()) }
            Ebene.entries.forEach { assertTrue(FaktornotenTexte.text(deutsch, "gruppe." + it.name, "A", "3").isNotBlank()) }
        }
    }

    // ---------------------------------------------------------------- Gesamtnote

    private fun erg(b: Baustein, p: Double?) =
        Faktornoten.Ergebnis(b, p?.let { Faktornoten.note(it) }, p, null, emptyList(), 3, 6, if (p == null) Grund.ZU_WENIG_KENNZAHLEN else null)

    @Test
    fun gesamtnoteIstDasMittelDerPerzentileAufDerNotenskala() {
        val g = Faktornoten.Gesamt(
            listOf(erg(Baustein.BEWERTUNG, 80.0), erg(Baustein.WACHSTUM, 60.0), erg(Baustein.RENTABILITAET, 70.0), erg(Baustein.MOMENTUM, null), erg(Baustein.REVISIONEN, 50.0)),
            null,
        )
        val n = g.gesamtnote!!
        assertEquals(4, n.anzahl)
        assertEquals(65.0, n.perzentil, 1e-9)
        assertEquals(Note.B, n.note)
    }

    @Test
    fun gesamtnoteBrauchtMindestensDreiFaktoren() {
        val zwei = Faktornoten.Gesamt(listOf(erg(Baustein.BEWERTUNG, 90.0), erg(Baustein.WACHSTUM, 90.0), erg(Baustein.MOMENTUM, null)), null)
        assertNull(zwei.gesamtnote)
        val drei = Faktornoten.Gesamt(listOf(erg(Baustein.BEWERTUNG, 90.0), erg(Baustein.WACHSTUM, 90.0), erg(Baustein.MOMENTUM, 96.0)), null)
        assertEquals(Note.A_PLUS, drei.gesamtnote!!.note)
        assertNull(Faktornoten.Gesamt(emptyList(), null).gesamtnote)
    }

    @Test
    fun gesamtnoteZaehltDieDividendenNichtMit() {
        val faktoren = listOf(erg(Baustein.BEWERTUNG, 50.0), erg(Baustein.WACHSTUM, 50.0), erg(Baustein.MOMENTUM, 50.0))
        val div = Faktornoten.Dividende(listOf(erg(Baustein.DIV_RENDITE, 99.0), erg(Baustein.DIV_SICHERHEIT, 99.0)), false)
        val n = Faktornoten.Gesamt(faktoren, div).gesamtnote!!
        assertEquals(50.0, n.perzentil, 1e-9)
        assertEquals(3, n.anzahl)
    }

    @Test
    fun gesamtnoteTexteInBeidenSprachen() {
        for (k in listOf("gesamt", "gesamt.aus", "gesamt.erklaerung", "zeile.hint.gesamt", "keine.div.kurz")) {
            assertTrue(k, FaktornotenTexte.text(true, k, "3").isNotBlank())
            assertTrue(k, FaktornotenTexte.text(false, k, "3").isNotBlank())
        }
    }
}
