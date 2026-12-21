package app.tryfolio.engine

import app.tryfolio.data.TaxState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// hand-computed counter-checks of the formulas of the portfolio analysis. Expected values are written as numbers and come from an
// independent calculation (Python), not from the same formula as in the code.
class Fassung084DepotRechenpruefungTest {

    private val tag = 86_400_000L
    private val jahr = (365.25 * tag).toLong()

    // ------------------------------------------------------------ Sharpe and Sortino

    // 40 returns alternating +2 % and -1 %, one per calendar day. Mean 0.5 %, sample deviation with n-1.
    private fun wechselReihe(): List<Pair<Long, Double>> {
        var v = 100.0
        val aus = ArrayList<Pair<Long, Double>>()
        aus += 12 * 3_600_000L to v
        for (i in 0 until 40) {
            v *= if (i % 2 == 0) 1.02 else 0.99
            aus += (i + 1) * tag + 12 * 3_600_000L to v
        }
        return aus
    }

    @Test fun sharpeUndSortinoGegenHandrechnung() {
        val k = Risiko.kennzahlen(wechselReihe(), 0.0)!!
        assertEquals(365.25, k.proJahr, 1e-6)
        assertEquals(6.290369623480005, k.sharpe!!, 1e-6)
        // downside deviation divided by ALL 40 returns: 13.5139. Divided by the 20 loss periods it would be 9.5558.
        assertEquals(13.513881751739568, k.sortino!!, 1e-6)
        assertTrue(Math.abs(k.sortino!! - 9.55575742680819) > 1.0)
    }

    @Test fun sharpeUndSortinoMitRisikofreiemZins() {
        val k = Risiko.kennzahlen(wechselReihe(), 0.02)!!
        assertEquals(6.221481249780018, k.sharpe!!, 1e-6)
        assertEquals(13.293096753753357, k.sortino!!, 1e-6)
    }

    @Test fun sortinoOhneVerlustPeriodeIstNull() {
        var v = 100.0
        val reihe = (0..40).map { i -> val p = i * tag to v; v *= 1.01; p }
        val k = Risiko.kennzahlen(reihe, 0.0)!!
        assertNull(k.sortino)
    }

    // ------------------------------------------------------------ time-weighted, drawdown

    @Test fun rueckgangIstZeitgewichtetUndNichtNachEinzahlungen() {
        val werte = listOf(0L to 100.0, tag to 50.0, 2 * tag to 200.0, 3 * tag to 100.0)
        // 150 euros deposited at the third point: curve 1, 0.5, 0.5, 0.25
        val kurve = PortfolioTools.timeWeighted(werte, listOf(2 * tag to 150.0))
        assertEquals(listOf(0.0, -50.0, -50.0, -75.0), kurve.map { it.second })
        assertEquals(-75.0, Performanceanalyse.maxRueckgangProzent(werte, listOf(2 * tag to 150.0)), 1e-9)
    }

    @Test fun zeitgewichtetMitEinlageNachHandrechnung() {
        // 100, then 110, then 215.5 after 100 deposit: 1.1 times 215.5 / 210
        val kurve = PortfolioTools.timeWeighted(listOf(0L to 100.0, tag to 110.0, 2 * tag to 215.5), listOf(2 * tag to 100.0))
        assertEquals((1.1 * 215.5 / 210.0 - 1) * 100, kurve.last().second, 1e-9)
    }

    // ------------------------------------------------------------ internal rate

    @Test fun zinsfussMitMehrerenFluessen() {
        val flows = listOf(
            PortfolioTools.Flow(0L, 1000.0, ""), PortfolioTools.Flow(jahr, 500.0, ""),
            PortfolioTools.Flow(jahr + jahr / 2, -300.0, ""),
        )
        // final value at 7 % a year: 1000 * 1.07^2 + 500 * 1.07 - 300 * 1.07^0.5
        val endwert = 1000 * 1.07 * 1.07 + 500 * 1.07 - 300 * Math.sqrt(1.07)
        assertEquals(0.07, PortfolioTools.moneyWeighted(flows, endwert, 2 * jahr)!!, 1e-9)
        assertEquals(0.10, PortfolioTools.moneyWeighted(
            listOf(PortfolioTools.Flow(0L, 1000.0, ""), PortfolioTools.Flow(jahr, 1000.0, "")), 2310.0, 2 * jahr)!!, 1e-9)
    }

    @Test fun zinsfussMitZweiLoesungenLiefertNullStattEinerBeliebigen() {
        // +1000, -2300 after one year, +1320 after two years, final value 0: solutions 10 % and 20 %
        val flows = listOf(PortfolioTools.Flow(0L, 1000.0, ""), PortfolioTools.Flow(jahr, -2300.0, ""), PortfolioTools.Flow(2 * jahr, 1320.0, ""))
        assertNull(PortfolioTools.moneyWeighted(flows, 0.0, 2 * jahr))
    }

    // ------------------------------------------------------------ Tax

    private fun t(d: String) = java.time.LocalDate.parse(d).atTime(12, 0).atZone(java.time.ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()

    @Test fun aktienverlustMindertNurAktiengewinne() {
        val s0 = TaxState(year = 2026)
        val v = Tax.apply(s0, -1000.0, Tax.Kind.STOCK, 1000.0, t("2026-02-01"))
        assertEquals(1000.0, v.state.lossPotStocks, 1e-9)
        // stock gain 1500: pot 1000 gone, rest 500 lies within the allowance, no tax
        val g = Tax.apply(v.state, 1500.0, Tax.Kind.STOCK, 1000.0, t("2026-03-01"))
        assertEquals(0.0, g.tax, 1e-9)
        assertEquals(0.0, g.state.lossPotStocks, 1e-9)
        assertEquals(500.0, g.state.allowanceUsed, 1e-9)
        // dividend 700: allowance still has 500, 200 are taxable: 50.00 plus 2.75 solidarity surcharge
        val d = Tax.apply(g.state, 700.0, Tax.Kind.GENERAL, 1000.0, t("2026-04-01"))
        assertEquals(52.75, d.tax, 1e-9)
    }

    @Test fun aktienverlustTopfGiltNichtFuerDividenden() {
        val v = Tax.apply(TaxState(year = 2026), -1000.0, Tax.Kind.STOCK, 0.0, t("2026-02-01"))
        val d = Tax.apply(v.state, 600.0, Tax.Kind.GENERAL, 0.0, t("2026-03-01"))
        assertEquals(158.25, d.tax, 1e-9)
        assertEquals(1000.0, d.state.lossPotStocks, 1e-9)
    }

    @Test fun allgemeinerVerlustMindertAuchAktiengewinne() {
        val v = Tax.apply(TaxState(year = 2026), -400.0, Tax.Kind.GENERAL, 0.0, t("2026-02-01"))
        val g = Tax.apply(v.state, 1000.0, Tax.Kind.STOCK, 0.0, t("2026-03-01"))
        assertEquals(158.25, g.tax, 1e-9)
        assertEquals(0.0, g.state.lossPotGeneral, 1e-9)
    }

    @Test fun verlustTopfWandertInsNaechsteJahrMitAbrundungDesSoli() {
        val v = Tax.apply(TaxState(year = 2026), -500.0, Tax.Kind.STOCK, 0.0, t("2026-12-01"))
        val g = Tax.apply(v.state, 800.0, Tax.Kind.STOCK, 0.0, t("2027-02-01"))
        // 300 taxable: 75.00 and solidarity surcharge 4.125 rounded down to 4.12
        assertEquals(79.12, g.tax, 1e-9)
        assertEquals(2027, g.state.year)
    }

    // ------------------------------------------------------------ lots, reallocation

    @Test fun fifoKostenUeberZweiPosten() {
        val lots = listOf(app.tryfolio.data.Lot(10.0, 100.0, 1L), app.tryfolio.data.Lot(10.0, 120.0, 2L))
        val a = Posten.abgang(lots.reversed(), 15.0)
        assertEquals(1600.0, a.kosten, 1e-9)
        assertEquals(5.0, a.rest.single().qty, 1e-9)
        assertEquals(120.0, a.rest.single().price, 1e-9)
    }

    @Test fun umschichtenNachHandrechnung() {
        val werte = listOf("A" to 600.0, "B" to 400.0)
        val mit = PortfolioTools.rebalance(werte, listOf(50.0, 50.0), 0.0, true)
        assertEquals(listOf(-100.0, 100.0), mit.map { it.amount })
        // only buying more with 100 euros: target 550 each, only B is missing (150), the money is enough for 100
        val ohne = PortfolioTools.rebalance(werte, listOf(50.0, 50.0), 100.0, false)
        assertEquals(listOf(0.0, 100.0), ohne.map { it.amount })
        assertEquals(0.1, PortfolioTools.deviation(listOf(600.0, 400.0), listOf(50.0, 50.0)), 1e-12)
    }

    // ------------------------------------------------------------ leverage

    private fun reihe(vararg faktoren: Double): List<Pair<Long, Double>> {
        var p = 100.0
        val aus = ArrayList<Pair<Long, Double>>()
        aus += 12 * 3_600_000L to p
        faktoren.forEachIndexed { i, f -> p *= f; aus += (i + 1) * tag + 12 * 3_600_000L to p }
        return aus
    }

    @Test fun hebelPfadverlustTaeglichZurueckgesetzt() {
        val f = DoubleArray(20) { if (it % 2 == 0) 1.1 else 0.9 }
        val ohneKosten = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = 0.0)
        val e = HebelSimulator.rechnen(reihe(*f), 3.0, ohneKosten)!!
        // 10 pairs: index 0.99^10, leverage 3 per pair 1.3 * 0.7 = 0.91
        assertEquals(0.9043820750088044, e.endOhne, 1e-12)
        assertEquals(0.3894161181181076, e.endMit, 1e-12)
        assertEquals(0.3237301069083056, e.zerlegung.pfad, 1e-12)
        assertNull(e.totalverlustAm)
    }

    @Test fun hebelTotalverlustBleibtNull() {
        val f = DoubleArray(20) { if (it == 4) 0.6 else 1.01 }
        val ohneKosten = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = 0.0)
        val drei = HebelSimulator.rechnen(reihe(*f), 3.0, ohneKosten)!!
        assertNotNull(drei.totalverlustAm)
        assertEquals(0.0, drei.endMit, 0.0)
        assertEquals(1.0, drei.rueckgangMit, 1e-12)
        assertTrue(drei.mit.drop(5).all { it == 0.0 })
        val zwei = HebelSimulator.rechnen(reihe(*f), 2.0, ohneKosten)!!
        assertNull(zwei.totalverlustAm)
        assertTrue(zwei.endMit > 0.0)
    }

    // ------------------------------------------------------------ risk contribution, look-through, overlap

    @Test fun risikobeitragUndParitaetNachHandrechnung() {
        val cov = arrayOf(doubleArrayOf(0.04, 0.0), doubleArrayOf(0.0, 0.01))
        val a = Risikobeitrag.anteile(doubleArrayOf(0.5, 0.5), cov)!!
        assertEquals(0.8, a[0], 1e-12)
        assertEquals(0.2, a[1], 1e-12)
        val p = Risikobeitrag.risikoparitaet(cov)!!
        assertEquals(1.0 / 3.0, p[0], 1e-9)
        assertEquals(2.0 / 3.0, p[1], 1e-9)
    }

    @Test fun durchschauZaehltDirektUndUeberEtf() {
        val b = Durchschau.Bestand(listOf(Durchschau.Position("SAP", "SAP SE", 0.05)), emptyList(), 1.0, 0.0, 0.0)
        val w = Durchschau.wirkung(mapOf("ETF1" to 0.5, "SAP.DE" to 0.1), mapOf("ETF1" to b)).single()
        assertEquals(0.1, w.direkt, 1e-12)
        assertEquals(0.025, w.ueberEtfs, 1e-12)
        assertEquals(0.125, w.gesamt, 1e-12)
    }

    @Test fun ueberschneidungIstSummeDerKleineren() {
        val a = listOf(EtfOverlap084.Position("SAP", 0.5, symbol = "SAP.DE"), EtfOverlap084.Position("Alpha", 0.5, symbol = "ALP"))
        val b = listOf(EtfOverlap084.Position("SAP", 0.3, symbol = "SAP"), EtfOverlap084.Position("Beta", 0.7, symbol = "BET"))
        val e = EtfOverlap084.vergleichen(a, b)
        assertEquals(0.3, e.gewichteteUeberlappung, 1e-12)
        assertEquals(1, e.gemeinsamAnzahl)
    }

    // ------------------------------------------------------------ tickers from the name (Senate, House)

    @Test fun kuerzelAusDemNamenNurBeiAktien() {
        val k = app.tryfolio.market.Politik::kuerzelAusName
        assertEquals("ZURVY", k("Zurich Insurance Group Ltd Sponsored ADR (ZURVY)", "ST"))
        assertEquals("ACN", k("ACN - Accenture plc Class A Ordinary Shares (Ireland)", "ST"))
        assertEquals("BRK-B", k("BRK-B - Berkshire Hathaway Inc Class B", "ST"))
        assertEquals("SDZNY", k("SDZNY- Sandoz Group AG ADR", "ST"))
        assertEquals("SMCI", k("SMCI", "ST"))
        // options, bonds, funds and names without ticker stay without one
        assertNull(k("SMCI CALL", "ST"))
        assertNull(k("SMCI (SMCI)", "OP"))
        assertNull(k("Illinois St General Obligation Bond Rate/Coupon: 5", "MB"))
        assertNull(k("ROLLS-ROYCE HOLDINGS PLC ADR", "ST"))
        assertNull(k("Nestle ADR", "ST"))
        assertNull(k("Alibaba Group Holding Limited American Depositary Shares (ADR)", "ST"))
        assertNull(k("GS Managed Structured Note Strategy S&P 500 Linked Note", "ST"))
        assertNull(k("Meta Platforms Inc", "ST"))
    }

    // ------------------------------------------------------------ inflation adjustment with gap

    private fun preise(dezember: Double?): LangeReihen.Monatsreihe {
        val w = listOf<Double?>(100.0, 100.0, 101.0, 102.0, 103.0, 104.0, 105.0, 106.0, 107.0, 108.0, 109.0, null, 111.0, dezember)
        return LangeReihen.Monatsreihe(LangeReihen.monat(2024, 11), w)
    }

    private val konstant = LangeReihen.Monatsreihe(LangeReihen.monat(2024, 11), List(14) { 50.0 })

    @Test fun realMitFehlenderPreisangabeBleibtLueckeOhneNaN() {
        val r = LangeReihen.real(konstant, preise(112.0))
        assertEquals(56.0, r.werte[0]!!, 1e-12)
        assertNull(r.werte[11])
        assertEquals(50.0, r.werte[13]!!, 1e-12)
        assertTrue(r.werte.filterNotNull().none { it.isNaN() })
        // December against December: 50 / 56
        assertEquals(50.0 / 56.0 - 1.0, LangeReihen.jahresrenditen(r).getValue(2025), 1e-12)
    }

    @Test fun fehlenderDezemberErgibtKeineJahresrenditeStattNaN() {
        val r = LangeReihen.real(konstant, preise(null))
        assertTrue(LangeReihen.jahresrenditen(r).isEmpty())
    }

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)

    @Test fun ausgelieferteDateiTraegtDieLueckeUndRechnetOhneNaN() {
        val d = LangeReihen.lesen(asset("indikatoren/lange_reihen.json"))!!
        val cpi = d.reihen.getValue(LangeReihen.Reihe.PREISE)
        assertEquals(1, cpi.werte.count { it == null })
        assertNull(cpi.wert(LangeReihen.monat(2025, 10)))
        val gold = LangeReihen.real(d.reihen.getValue(LangeReihen.Reihe.GOLD), cpi)
        assertTrue(gold.werte.filterNotNull().none { it.isNaN() || it.isInfinite() })
        val je = LangeReihen.jahresrenditen(gold)
        assertTrue(je.values.none { it.isNaN() || it.isInfinite() })
        // the position of the gap (October 2025) touches no December
        assertTrue(je.containsKey(2025))
    }
}
