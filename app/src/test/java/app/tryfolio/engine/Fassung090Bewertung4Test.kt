package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.i18n.Bewertung090Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// 0.90 packages 4 and 5: SBC switch, forward P/E, Total Payout, Weiss, NNWC, normalized earnings, 10-Cap, payback, Lao Tang, Sticker Price, PR ratio,
// expected return, Rule of X, franchise value, percentile today and the router. Every calculation is re-checked by hand, the steps are in the KDoc of the function.
class Fassung090Bewertung4Test {

    private fun dayOf(iso: String) = Historie078.dayToMillis(Historie078.dateOf(iso)!!)

    private val zykliker = LynchTyp.Ergebnis(LynchTyp.Typ.ZYKLIKER, LynchTyp.Grund.BRANCHE, null, null, 0.0, null, null)

    // Cost of equity: risk-free 5 plus 5 times beta 1 equals 10 percent
    private fun turnOn(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 20.0, kgv: Double? = 10.0, aktien: Double = 100.0, rf: Double = 5.0, beta: Double? = 1.0,
        gattung: Gattung = Gattung.NORMAL, sektor: String = "", branche: String = "", kurse: List<Candle> = emptyList(),
        ausschuettung: Double = 0.0, dividendenrendite: Double = 0.0, rendite5J: Double = 0.0, dividendeJeAktie: Double? = null, ekRendite: Double? = null,
        lynch: LynchTyp.Ergebnis? = null, kgvErwartet: Double? = null, wachstumErwartet: Double? = null, sbcModus: Int = Aktienverguetung.AUTO,
        dividendenJahre: Int? = null, basen: List<Historie078.Basis> = emptyList(), sec: Boolean = false, umsatzTtm: Double? = null,
        kasse: Double? = null, schulden: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden, ekRendite = ekRendite,
        buchwertJeAktie = null, dividendenrendite = dividendenrendite, ausschuettung = ausschuettung, dividendenrendite5J = rendite5J, beta = beta, risikofrei = rf,
        anleihezins = null, lynch = lynch, kursHistorie = kurse, sektor = sektor, branche = branche, dividendeJeAktie = dividendeJeAktie, umsatzTtm = umsatzTtm,
        ebitdaBasen = basen, ebitdaBasenSec = sec, kgvErwartet = kgvErwartet, wachstumErwartet = wachstumErwartet, sbcModus = sbcModus, dividendenJahre = dividendenJahre,
    )

    // Four years with EPS 2 (200 with 100 shares), the price is at 15 times at every reference date: median P/E 15
    private val enden4 = listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
    private fun fourYears(extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = enden4.map { extra(Qualitaet.Jahr(it, nettogewinn = 200.0, aktien = 100.0, umsatz = 2000.0)) }
    private fun prices15() = enden4.map { Candle(dayOf(it), 0.0, 0.0, 0.0, 30.0) }

    // ---------------------------------------------------------------- SBC

    @Test fun sbcAutomaticSubtractsOnlyAboveFivePercentOfCashFlow() {
        fun j(sbc: Double?) = listOf(Qualitaet.Jahr("2025-12-31", cashflow = 1000.0, aktienVerguetung = sbc))
        // 80 of 1000 equals 8 percent: on. 30 equals 3 percent: off. Without data: off
        assertTrue(Aktienverguetung.shouldDeductSbc(j(80.0), Aktienverguetung.AUTO))
        assertFalse(Aktienverguetung.shouldDeductSbc(j(30.0), Aktienverguetung.AUTO))
        assertFalse(Aktienverguetung.shouldDeductSbc(j(null), Aktienverguetung.AUTO))
        // Always and never apply if the data is there
        assertTrue(Aktienverguetung.shouldDeductSbc(j(30.0), Aktienverguetung.IMMER))
        assertFalse(Aktienverguetung.shouldDeductSbc(j(80.0), Aktienverguetung.NIE))
        assertFalse(Aktienverguetung.shouldDeductSbc(j(null), Aktienverguetung.IMMER))
        assertEquals(8.0, Aktienverguetung.cashflowShare(j(80.0).first())!!, 1e-12)
    }

    @Test fun sbcLowersDcfAndAssumptionLineShowsIt() {
        // Free cash flow 1000 with 100 shares (10 per share), SBC 100 (10 percent of cash flow 1000): basis 9 per share instead of 10
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
            Qualitaet.Jahr(it, nettogewinn = 800.0, freierCashflow = 1000.0, cashflow = 1000.0, aktien = 100.0, aktienVerguetung = 100.0)
        }
        val mit = Bewertungsmodelle.dcf(turnOn(j))
        val ohne = Bewertungsmodelle.dcf(turnOn(j, sbcModus = Aktienverguetung.NIE))
        assertEquals(9.0, mit.annahmen.first { it.art == Bewertungsmodelle.Art.CASHFLOW_JE_AKTIE }.wert, 1e-9)
        assertEquals(10.0, ohne.annahmen.first { it.art == Bewertungsmodelle.Art.CASHFLOW_JE_AKTIE }.wert, 1e-9)
        // The value is linear in the basis: 90 percent
        assertEquals(0.9, mit.wertJeAktie!! / ohne.wertJeAktie!!, 1e-9)
        // Assumption row: SBC 10 percent of cash flow before deduction (100 of 1000)
        assertEquals(10.0, mit.annahmen.first { it.art == Bewertungsmodelle.Art.SBC_ABZUG }.wert, 1e-9)
        assertTrue(ohne.annahmen.none { it.art == Bewertungsmodelle.Art.SBC_ABZUG })
        // The FCF yield model deducts it too
        val fy = Bewertungsmodelle085.fcfYieldValuation(turnOn(j))
        assertNotNull(fy.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.SBC_ABZUG })
        assertTrue(fy.wertJeAktie!! < Bewertungsmodelle085.fcfYieldValuation(turnOn(j, sbcModus = Aktienverguetung.NIE)).wertJeAktie!!)
    }

    @Test fun yahooSbcAndNetBuybackFieldsAreRead() {
        fun seriesOf(typ: String, wert: Double) = """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"2025-12-31","reportedValue":{"raw":$wert}}]}"""
        val text = """{"timeseries":{"result":[${seriesOf("annualStockBasedCompensation", 12863.0)},${seriesOf("annualNetCommonStockIssuance", -90711.0)},${seriesOf("annualNetIncome", 1000.0)}]}}"""
        val j = Qualitaet.readFrom(text).single()
        assertEquals(12863.0, j.aktienVerguetung!!, 1e-9)
        // Net issuance minus 90711 means net buyback plus 90711
        assertEquals(90711.0, j.nettoRueckkauf!!, 1e-9)
        // Without NetCommonStockIssuance: buyback minus issuance
        val t2 = """{"timeseries":{"result":[${seriesOf("annualRepurchaseOfCapitalStock", -1795.0)},${seriesOf("annualIssuanceOfCapitalStock", 747.0)}]}}"""
        assertEquals(1795.0 - 747.0, Qualitaet.readFrom(t2).single().nettoRueckkauf!!, 1e-9)
        assertNull(Qualitaet.readFrom("""{"timeseries":{"result":[${seriesOf("annualNetIncome", 5.0)}]}}""").single().aktienVerguetung)
    }

    // ---------------------------------------------------------------- forward P/E

    @Test fun forwardPeByHand() {
        // Price 100, expected P/E 20 (earnings 5), median P/E 15, earnings of the years unchanged (usual growth 0): value 5 times 15 equals 75. Before, the expected
        // earnings cancelled out and the model repeated the P/E history (30)
        val e = turnOn(fourYears(), kurs = 100.0, kgv = 50.0, kurse = prices15(), kgvErwartet = 20.0)
        val r = Bewertungsmodelle090Paket4.forwardPeModel(e)
        assertTrue(r.anwendbar)
        assertEquals(75.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.zaehlt)
        // Usual growth 10 %: the median belongs to earnings already made, on expected earnings it is 15 / 1.10 = 13.64, value 68.18
        val growing = listOf(200.0, 220.0, 242.0, 266.2).mapIndexed { i, n -> Qualitaet.Jahr(enden4[i], nettogewinn = n, aktien = 100.0, umsatz = 2000.0) }
        val prices = growing.map { Candle(dayOf(it.ende), 0.0, 0.0, 0.0, 15.0 * it.nettogewinn!! / 100.0) }
        assertEquals(75.0 / 1.1, Bewertungsmodelle090Paket4.forwardPeModel(turnOn(growing, kurs = 100.0, kgv = 50.0, kurse = prices, kgvErwartet = 20.0)).wertJeAktie!!, 1e-6)
        // Without expected P/E or without price history no value
        assertEquals(Bewertungsmodelle085.Grund.KEIN_ERWARTETER_GEWINN, Bewertungsmodelle090Paket4.forwardPeModel(turnOn(fourYears(), kurse = prices15())).grund)
        assertFalse(Bewertungsmodelle090Paket4.forwardPeModel(turnOn(fourYears(), kgvErwartet = 20.0)).anwendbar)
        // REIT: off
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.forwardPeModel(turnOn(fourYears(), gattung = Gattung.REIT, kurse = prices15(), kgvErwartet = 20.0)).grund)
    }

    // ---------------------------------------------------------------- Total Payout

    private fun totalPayoutYears(rueck: Double?) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(it, nettogewinn = 600.0, aktien = 100.0, nettoRueckkauf = rueck)
    }

    @Test fun totalPayoutByHandAndReplacesGordon() {
        // Dividend 1.0, net buyback 200 equals 2.0 per share, EPS 6 (ratio 50 percent), cost 10 percent, g equals 0: 3.0 times 1 divided by 0.10 equals 30
        val e = turnOn(totalPayoutYears(200.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7)
        val r = Bewertungsmodelle090Paket4.totalPayout(e)
        assertTrue(r.anwendbar)
        assertEquals(30.0, r.wertJeAktie!!, 1e-9)
        // Buybacks 2.0 exceed the dividend 1.0: counts
        assertTrue(r.zaehlt)
        // In the overall evaluation it replaces Gordon, the H-model becomes a secondary value
        val st = Bewertungsmodelle085.allOf(e)
        assertTrue(st.modelle.first { it.modell == Bewertungsmodelle085.Modell.TOTAL_PAYOUT }.zaehlt)
        assertTrue(Bewertungsmodelle.Modell.GORDON in Bewertungsmodelle085.replacedModels(st, Gattung.NORMAL))
        st.modelle.firstOrNull { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL && it.anwendbar }?.let { assertTrue(it.nebenwert) }
        // Buyback 50 equals 0.5 per share, below the dividend: secondary value, Gordon stays
        val klein = Bewertungsmodelle090Paket4.totalPayout(turnOn(totalPayoutYears(50.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7))
        assertEquals(1.5 / 0.10, klein.wertJeAktie!!, 1e-9)
        assertTrue(klein.nebenwert)
        assertFalse(klein.zaehlt)
        assertTrue(Bewertungsmodelle.Modell.GORDON !in Bewertungsmodelle085.replacedModels(Bewertungsmodelle085.allOf(turnOn(totalPayoutYears(50.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7)), Gattung.NORMAL))
        // No net buybacks or no data: no value
        assertEquals(Bewertungsmodelle085.Grund.KEINE_RUECKKAEUFE, Bewertungsmodelle090Paket4.totalPayout(turnOn(totalPayoutYears(-20.0), dividendeJeAktie = 1.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.totalPayout(turnOn(totalPayoutYears(null), dividendeJeAktie = 1.0)).grund)
        // Payout above 120 percent of earnings: no value (earnings 6, payout 1 plus 7)
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, Bewertungsmodelle090Paket4.totalPayout(turnOn(totalPayoutYears(700.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0)).grund)
    }

    // ---------------------------------------------------------------- Weiss

    @Test fun weissByHand() {
        // Dividend 3.0, average yield 3 percent: 3.0 divided by 0.03 equals 100
        val e = turnOn(fourYears(), dividendeJeAktie = 3.0, dividendenrendite = 3.0, rendite5J = 3.0, dividendenJahre = 7, ausschuettung = 50.0)
        val r = Bewertungsmodelle090Paket4.weissModel(e)
        assertEquals(100.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertFalse(r.zaehlt)
        // Fewer than five consecutive years, payout from 80 percent, no data on the years: no value
        assertEquals(Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle090Paket4.weissModel(turnOn(fourYears(), dividendeJeAktie = 3.0, rendite5J = 3.0, dividendenJahre = 4, ausschuettung = 50.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, Bewertungsmodelle090Paket4.weissModel(turnOn(fourYears(), dividendeJeAktie = 3.0, rendite5J = 3.0, dividendenJahre = 9, ausschuettung = 85.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.weissModel(turnOn(fourYears(), dividendeJeAktie = 3.0, rendite5J = 3.0, ausschuettung = 50.0)).grund)
    }

    @Test fun consecutiveDividendYears() {
        fun ms(iso: String) = java.time.LocalDate.parse(iso).toEpochDay() * 86_400_000L
        val jetzt = ms("2026-12-15")
        // Ex-dates 2021, 2022, 2023, 2025, 2026: 2026 and 2025 count, 2024 is missing
        assertEquals(2, Bewertungsmodelle090Paket4.consecutiveYears(listOf("2021-03-01", "2022-03-01", "2023-03-01", "2025-03-01", "2026-03-01").map { ms(it) }, jetzt))
        // No ex-date yet in the current year: counting starts in the previous year
        assertEquals(3, Bewertungsmodelle090Paket4.consecutiveYears(listOf("2023-03-01", "2024-03-01", "2025-03-01").map { ms(it) }, jetzt))
        assertEquals(0, Bewertungsmodelle090Paket4.consecutiveYears(emptyList(), jetzt))
        assertEquals(0, Bewertungsmodelle090Paket4.consecutiveYears(listOf(ms("2020-03-01")), jetzt))
    }

    // ---------------------------------------------------------------- NNWC

    @Test fun nnwcByHand() {
        // Cash 100, receivables 200 (75 percent equals 150), inventories 100 (50 percent equals 50), liabilities 250: 50, with 10 shares 5
        val j = listOf(Qualitaet.Jahr("2025-12-31", kasse = 100.0, forderungen = 200.0, vorraete = 100.0, verbindlichkeiten = 250.0, aktien = 10.0))
        val r = Bewertungsmodelle090Paket4.nnwc(turnOn(j, aktien = 10.0))
        assertEquals(5.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Without inventories (service providers) they count as zero: (100 plus 150 minus 250) divided by 10 equals 0, not a positive value
        assertFalse(Bewertungsmodelle090Paket4.nnwc(turnOn(listOf(j.first().copy(vorraete = null)), aktien = 10.0)).anwendbar)
        // Without receivables no value
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.nnwc(turnOn(listOf(j.first().copy(forderungen = null)), aktien = 10.0)).grund)
        // Bank: off
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.nnwc(turnOn(j, aktien = 10.0, gattung = Gattung.BANK)).grund)
    }

    // ---------------------------------------------------------------- normalized earnings

    // Seven reference dates one year apart, revenue 1000, net margin 2, 4, ... 14 percent with 100 shares
    private fun secBases(): List<Historie078.Basis> = (0 until 7).map { i ->
        val tag = Historie078.dateOf("2019-12-31")!! + i * 365L
        Historie078.Basis(tag, (2.0 + 2.0 * i) * 1000.0 / 100.0 / 100.0, 1000.0, 100.0, 250.0, 100.0, 500.0, 100.0)
    }

    @Test fun normalizedEarningsByHand() {
        // Median of the margins 8 percent, revenue 1000 with 100 shares (10 per share): earnings 0.8, times median P/E 15 equals 12
        val e = turnOn(fourYears(), kurs = 30.0, kgv = 15.0, kurse = prices15(), lynch = zykliker, basen = secBases(), sec = true, umsatzTtm = 1000.0)
        assertEquals(listOf(2.0, 4.0, 6.0, 8.0, 10.0, 12.0, 14.0).sorted(), Bewertungsmodelle090Paket4.netMargins(e)!!.sorted().map { Math.round(it * 1e6) / 1e6 })
        val r = Bewertungsmodelle090Paket4.normalizedEarnings(e)
        assertEquals(0.8 * 15.0, r.wertJeAktie!!, 1e-9)
        // Counts for cyclicals: counterweight to the P/E models on today's earnings
        assertTrue(r.zaehlt)
        // Only six reference dates: no value (never zero)
        val sechs = turnOn(fourYears(), kurs = 30.0, kgv = 15.0, kurse = prices15(), lynch = zykliker, basen = secBases().drop(1), sec = true, umsatzTtm = 1000.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN, Bewertungsmodelle090Paket4.normalizedEarnings(sechs).grund)
        // Yahoo alone has four years: no value
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN, Bewertungsmodelle090Paket4.normalizedEarnings(turnOn(fourYears(), kurse = prices15(), lynch = zykliker)).grund)
        // Mature companies and banks do not calculate it
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.normalizedEarnings(turnOn(fourYears(), basen = secBases(), sec = true)).grund)
        // Seven annual statements (without SEC) are enough too
        val sieben = (0 until 7).map { i -> Qualitaet.Jahr("${2019 + i}-12-31", nettogewinn = (20.0 + 20.0 * i), umsatz = 1000.0, aktien = 100.0) }
        val kurse = sieben.map { Candle(dayOf(it.ende), 0.0, 0.0, 0.0, 12.0 * it.nettogewinn!! / 100.0) }
        val ausJahren = Bewertungsmodelle090Paket4.normalizedEarnings(turnOn(sieben, kurs = 30.0, kgv = 15.0, kurse = kurse, lynch = zykliker, umsatzTtm = 1000.0))
        assertEquals(0.8 * 12.0, ausJahren.wertJeAktie!!, 1e-9)
    }

    // ---------------------------------------------------------------- 10-Cap, payback, Lao Tang

    @Test fun tenCapByHand() {
        // Revenue 1000 to 1100, fixed assets 500 to 550 (share 0.5): growth capex 0.5 times 100 equals 50. Capex 60: maintenance 10. Earnings 100, depreciation 40: Owner Earnings 130
        val j = listOf(
            Qualitaet.Jahr("2024-12-31", umsatz = 1000.0, sachanlagen = 500.0, aktien = 100.0),
            Qualitaet.Jahr("2025-12-31", umsatz = 1100.0, sachanlagen = 550.0, nettogewinn = 100.0, abschreibungen = 40.0, capex = -60.0, aktien = 100.0),
        )
        val r = Bewertungsmodelle090Paket4.tenCap(turnOn(j))
        // 130 divided by 100 shares equals 1.3 per share, divided by 10 percent equals 13
        assertEquals(13.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.tenCap(turnOn(listOf(j.first()))).grund)
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.tenCap(turnOn(j, gattung = Gattung.BANK)).grund)
    }

    private fun fcfYears(fcf: Double = 1000.0, extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        extra(Qualitaet.Jahr(it, nettogewinn = 500.0, freierCashflow = fcf, cashflow = fcf, aktien = 100.0, bilanzsumme = 1000.0))
    }

    @Test fun paybackEightYears() {
        // FCF 10 per share without growth: 8 times 10 equals 80
        val r = Bewertungsmodelle090Paket4.paybackTime(turnOn(fcfYears()))
        assertEquals(80.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // With growth 10 percent: 10 times sum 1.1^t for t equals 1 to 8 equals 125.795
        val hand = 10.0 * (1..8).sumOf { 1.1.pow(it) }
        assertEquals(125.795, hand, 1e-3)
        // Negative cash flow: no value
        assertEquals(Bewertungsmodelle085.Grund.KEIN_CASHFLOW, Bewertungsmodelle090Paket4.paybackTime(turnOn(fcfYears(-1000.0))).grund)
    }

    @Test fun laoTangByHand() {
        // FCF 10 per share, g equals 0, safe rate 4 percent: target value 10 divided by 0.04 equals 250, buy 125. Earnings 5 (price 20 divided by P/E 4): sell min(375, 250) equals 250
        val e = turnOn(fcfYears(), rf = 4.0, kurs = 20.0, kgv = 4.0)
        val r = Bewertungsmodelle090Paket4.laoTang(e)
        assertEquals(250.0, r.wertJeAktie!!, 1e-9)
        assertEquals(125.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert, 1e-9)
        assertEquals(250.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.VERKAUFSGRENZE }.wert, 1e-9)
        assertTrue(r.nebenwert)
        // High debt (financial debt 500 of total assets 1000 equals 50 percent): minus 30 percent equals 175
        val schuldig = turnOn(fcfYears(extra = { it.copy(gesamtschulden = 500.0) }), rf = 4.0, kurs = 20.0, kgv = 4.0)
        assertEquals(175.0, Bewertungsmodelle090Paket4.laoTang(schuldig).wertJeAktie!!, 1e-9)
        // Interest below 1 percent: at least 1 percent in the denominator (10 divided by 0.01 equals 1000)
        assertEquals(1000.0, Bewertungsmodelle090Paket4.laoTang(turnOn(fcfYears(), rf = 0.3, beta = 0.6, kurs = 20.0, kgv = 4.0)).annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert * 2.0, 1e-9)
    }

    // ---------------------------------------------------------------- Sticker Price, PR ratio

    @Test fun stickerPriceByHand() {
        val hand = 2.0 * 1.1.pow(10) * 20.0 / 1.15.pow(10)
        assertEquals(25.645, hand, 0.001)
        // Equity grows 10 percent a year (reference dates one year apart), analysts expect 12: g is the smaller one, i.e. the equity growth
        val j = enden4.mapIndexed { i, d -> Qualitaet.Jahr(d, nettogewinn = 200.0, aktien = 100.0, eigenkapitalStamm = 1000.0 * 1.1.pow(i)) }
        val e = turnOn(j, kurs = 40.0, kgv = 20.0, kurse = prices15(), wachstumErwartet = 12.0)
        val r = Bewertungsmodelle090Paket4.stickerPrice(e)
        val g = r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert
        assertEquals(10.0, g, 0.05)
        // Future P/E: the smaller of 2 times g equals 20 and the average P/E 15
        assertEquals(minOf(2.0 * g, 15.0), r.annahmen.first { it.art == Bewertungsmodelle085.Art.KGV_ZUKUNFT }.wert, 1e-9)
        val erwartet = 2.0 * (1.0 + g / 100.0).pow(10) * minOf(2.0 * g, 15.0) / 1.15.pow(10)
        assertEquals(erwartet, r.wertJeAktie!!, 1e-9)
        assertEquals(erwartet / 2.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert, 1e-9)
        assertTrue(r.nebenwert)
        // Estimate below equity growth wins: 6 percent
        assertEquals(6.0, Bewertungsmodelle090Paket4.stickerPrice(turnOn(j, kurs = 40.0, kgv = 20.0, kurse = prices15(), wachstumErwartet = 6.0)).annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-9)
        // Without an equity series no value
        assertEquals(Bewertungsmodelle085.Grund.KEIN_WACHSTUM, Bewertungsmodelle090Paket4.stickerPrice(turnOn(fourYears(), kurs = 40.0, kgv = 20.0, kurse = prices15(), wachstumErwartet = 6.0)).grund)
    }

    @Test fun prRatioByHand() {
        fun pr(ausschuettung: Double) = Bewertungsmodelle090Paket4.prRatio(
            turnOn(fourYears(), kurs = 50.0, kgv = 10.0, ekRendite = 20.0, ausschuettung = ausschuettung, dividendenrendite = 3.0, rendite5J = 3.0),
        )
        // Earnings 5, return 20 percent, payout 60 percent: N equals 1, value 5 times 100 times 0.20 equals 100
        assertEquals(100.0, pr(60.0).wertJeAktie!!, 1e-9)
        // 40 percent: N equals 0.5 divided by 0.4 equals 1.25, value 80. 20 percent: N equals 2, value 50
        assertEquals(80.0, pr(40.0).wertJeAktie!!, 1e-9)
        assertEquals(50.0, pr(20.0).wertJeAktie!!, 1e-9)
        assertEquals(1.0, Bewertungsmodelle090Paket4.prFactorN(0.5), 1e-12)
        assertEquals(2.0, Bewertungsmodelle090Paket4.prFactorN(0.25), 1e-12)
        assertTrue(pr(60.0).nebenwert)
        // Payout above 90 percent, no dividend, cyclicals: no value
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, pr(95.0).grund)
        assertEquals(Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle090Paket4.prRatio(turnOn(fourYears(), ekRendite = 20.0, ausschuettung = 60.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.prRatio(
            turnOn(fourYears(), lynch = zykliker, ekRendite = 20.0, ausschuettung = 60.0, dividendenrendite = 3.0, rendite5J = 3.0),
        ).grund)
    }

    // ---------------------------------------------------------------- Rows without a range value

    @Test fun expectedReturnUsesFairValueCalculation() {
        // Earnings 2 (price 40 divided by P/E 20), growth 10 percent (analysts), sale at median P/E 15 after five years, no dividend:
        // final price 2 times 1.1^5 times 15 equals 48.3153, divided by 40 equals 1.20788, to the power of 0.2 minus 1 equals 3.849 percent
        val e = turnOn(fourYears(), kurs = 40.0, kgv = 20.0, kurse = prices15(), wachstumErwartet = 10.0)
        val r = Bewertungsmodelle090Paket4.expectedReturn(e)!!
        assertEquals(((2.0 * 1.1.pow(5) * 15.0 / 40.0).pow(0.2) - 1.0) * 100.0, r.rendite, 1e-6)
        assertEquals(3.849, r.rendite, 0.001)
        assertTrue(r.analysten)
        assertEquals(10.0, r.wachstum, 1e-12)
        // With dividend (2.5 percent) the return is higher, without price history there is nothing
        assertTrue(Bewertungsmodelle090Paket4.expectedReturn(turnOn(fourYears(), kurs = 40.0, kgv = 20.0, kurse = prices15(), wachstumErwartet = 10.0, dividendenrendite = 2.5))!!.rendite > r.rendite)
        assertNull(Bewertungsmodelle090Paket4.expectedReturn(turnOn(fourYears(), kurs = 40.0, kgv = 20.0, wachstumErwartet = 10.0)))
        // REIT: no row
        assertNull(Bewertungsmodelle090Paket4.expectedReturn(turnOn(fourYears(), gattung = Gattung.REIT, kurse = prices15(), wachstumErwartet = 10.0)))
    }

    @Test fun ruleOfXOnlyForSoftwareWithFreeCashFlow() {
        // Revenue 100 to 120 (growth 20 percent), free cash flow 26.4 (margin 22 percent): 2 times 20 plus 22 equals 62
        val j = listOf(
            Qualitaet.Jahr("2024-12-31", umsatz = 100.0, aktien = 10.0),
            Qualitaet.Jahr("2025-12-31", umsatz = 120.0, freierCashflow = 26.4, aktien = 10.0),
        )
        val x = Bewertungsmodelle090Paket4.ruleOfX(turnOn(j, sektor = "Technology", branche = "Software - Application"))!!
        assertEquals(62.0, x.punktzahl, 1e-9)
        assertEquals(2.0, x.multiplikator, 1e-12)
        // The Rule of 40 is next to it: 20 plus 22 equals 42
        assertEquals(42.0, Bewertungsmodelle085.ruleOf40(turnOn(j, sektor = "Technology", branche = "Software - Application"))!!.punktzahl, 1e-9)
        // Not software: no row (Apple)
        assertNull(Bewertungsmodelle090Paket4.ruleOfX(turnOn(j, sektor = "Technology", branche = "Consumer Electronics")))
    }

    @Test fun franchiseValueIsEpvMinusRoughArv() {
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
            Qualitaet.Jahr(it, umsatz = 1000.0, ebit = 150.0, steuersatz = 0.2, aktien = 100.0, sachBuchwert = 500.0, bilanzsumme = 800.0, verbindlichkeiten = 300.0)
        }
        val e = turnOn(j, kasse = 100.0, schulden = 0.0)
        val f = Bewertungsmodelle090Paket4.franchise(e)!!
        assertEquals(Bewertungsmodelle.earningsPowerValue(e).wertJeAktie!!, f.epv, 1e-9)
        // ARV rough: tangible book value 500 divided by 100 shares
        assertEquals(5.0, f.arv, 1e-9)
        assertEquals(f.epv - 5.0, f.franchise, 1e-9)
        // Banks have no earnings value and no row
        assertNull(Bewertungsmodelle090Paket4.franchise(turnOn(j, kasse = 100.0, gattung = Gattung.BANK)))
    }

    @Test fun todaysPercentileOnlyFromEightDates() {
        // Ten reference dates 1 to 10, today 3.5: three below, rank 4 of 11, (4 minus 1) divided by (11 minus 1) equals 30 percent
        val p = Historie078.percentileToday((1..10).map { it.toDouble() }, 3.5)!!
        assertEquals(30.0, p.wert, 1e-9)
        assertEquals(10, p.n)
        // Today below everything: 0, above everything: 100
        assertEquals(0.0, Historie078.percentileToday((1..10).map { it.toDouble() }, 0.5)!!.wert, 1e-9)
        assertEquals(100.0, Historie078.percentileToday((1..10).map { it.toDouble() }, 11.0)!!.wert, 1e-9)
        // Seven reference dates: no value (Yahoo with four even less so)
        assertNull(Historie078.percentileToday((1..7).map { it.toDouble() }, 3.5))
        assertNotNull(Historie078.percentileToday((1..8).map { it.toDouble() }, 3.5))
    }

    // ---------------------------------------------------------------- router

    @Test fun routerKnowsEveryModelAndMatchesEnums() {
        val namen = Bewertungsrouter.NAMEN
        Bewertungsmodelle.Modell.entries.forEach { assertTrue("fehlt im Router: $it", it.name in namen) }
        Bewertungsmodelle085.Modell.entries.forEach { assertTrue("fehlt im Router: $it", it.name in namen) }
        // A model listed as secondary value (gesamt equals false) is ZAEHLT in no category and vice versa
        Bewertungsrouter.Typ.entries.forEach { t ->
            Bewertungsmodelle.Modell.entries.forEach { m ->
                val r = Bewertungsrouter.roleOf(t, m.name)
                if (r == Bewertungsrouter.Rolle.ZAEHLT) assertTrue("$m bei $t", m.gesamt)
                if (r == Bewertungsrouter.Rolle.NEBENWERT) assertFalse("$m bei $t", m.gesamt)
            }
            Bewertungsmodelle085.Modell.entries.forEach { m ->
                val r = Bewertungsrouter.roleOf(t, m.name)
                if (r == Bewertungsrouter.Rolle.ZAEHLT) assertTrue("$m bei $t", m.gesamt)
                if (r == Bewertungsrouter.Rolle.NEBENWERT) assertFalse("$m bei $t", m.gesamt)
            }
        }
    }

    @Test fun routerKeepsShareClassRulesOfBaseModels() {
        // Until now: banks only Gordon, Residual, Lynch, P/E history. REITs only DCF, Gordon, Residual. Everything else normal.
        val bank = setOf(Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL, Bewertungsmodelle.Modell.LYNCH, Bewertungsmodelle.Modell.KGV_HISTORIE)
        val reit = setOf(Bewertungsmodelle.Modell.DCF, Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL)
        Bewertungsmodelle.Modell.entries.forEach { m ->
            assertEquals("Bank $m", m in bank, Bewertungsmodelle.fitsTo(Gattung.BANK, m))
            assertEquals("REIT $m", m in reit, Bewertungsmodelle.fitsTo(Gattung.REIT, m))
            assertTrue("Normal $m", Bewertungsmodelle.fitsTo(Gattung.NORMAL, m))
            // Insurers like banks
            assertEquals(Bewertungsrouter.roleOf(Bewertungsrouter.Typ.BANK, m.name), Bewertungsrouter.roleOf(Bewertungsrouter.Typ.VERSICHERER, m.name))
        }
        // Graham number, EV models and net-net never for banks and insurers
        listOf(Bewertungsrouter.Typ.BANK, Bewertungsrouter.Typ.VERSICHERER).forEach { t ->
            listOf("GRAHAM_ZAHL", "GRAHAM_FORMEL", "NETNET", "NNWC", "EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "EVA", "FCF_YIELD", "EPV", "ZEHN_CAP", "PAYBACK_ZEIT", "LAO_TANG").forEach {
                assertEquals("$it bei $t", Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(t, it))
            }
        }
        // Previous roles of the additional models
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.BANK, "EXCESS_RETURN"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIFE, "EXCESS_RETURN"))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIT, "REIT_AFFO"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIFE, "REIT_AFFO"))
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.SOFTWARE, "RULE_OF_40_EV_UMSATZ"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIFE, "RULE_OF_40_EV_UMSATZ"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIT, "RANKIA"))
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIT, "BAZIN"))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIFE, "EV_EBITDA_HISTORIE"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.BANK, "EV_EBITDA_HISTORIE"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.roleOf(Bewertungsrouter.Typ.REIFE, "GIBT_ES_NICHT"))
    }

    @Test fun routerDetectsTheTypes() {
        fun t(gattung: Gattung = Gattung.NORMAL, sektor: String = "", branche: String = "", lynch: LynchTyp.Ergebnis? = null) = Bewertungsrouter.companyType(turnOn(fourYears(), gattung = gattung, sektor = sektor, branche = branche, lynch = lynch))
        assertEquals(Bewertungsrouter.Typ.BANK, t(Gattung.BANK, branche = "Banks - Diversified"))
        assertEquals(Bewertungsrouter.Typ.VERSICHERER, t(Gattung.BANK, branche = "Insurance - Property & Casualty"))
        assertEquals(Bewertungsrouter.Typ.REIT, t(Gattung.REIT))
        assertEquals(Bewertungsrouter.Typ.SOFTWARE, t(sektor = "Technology", branche = "Software - Infrastructure"))
        assertEquals(Bewertungsrouter.Typ.ZYKLIKER, t(lynch = zykliker))
        assertEquals(Bewertungsrouter.Typ.REIFE, t(sektor = "Consumer Defensive", branche = "Beverages - Non-Alcoholic"))
        // Software takes precedence over cyclicals
        assertEquals(Bewertungsrouter.Typ.SOFTWARE, t(sektor = "Technology", branche = "Software - Application", lynch = zykliker))
    }

    @Test fun everyOverallEvaluationFunctionFollowsRouter() {
        // Bank: in the overall evaluation only Gordon/Total Payout/Excess Return/forward P/E etc. count, never EV or Graham models
        val bank = turnOn(
            listOf("2023-12-31", "2024-12-31", "2025-12-31").map { Qualitaet.Jahr(it, nettogewinn = 15.0, bilanzsumme = 1100.0, verbindlichkeiten = 1000.0, aktien = 1.0, kasse = 50.0, forderungen = 10.0) },
            gattung = Gattung.BANK, aktien = 1.0, kurs = 100.0, kgv = 10.0, branche = "Banks - Diversified",
        )
        val st = Bewertungsmodelle085.allOf(bank)
        st.modelle.forEach { r ->
            if (Bewertungsrouter.roleOf(bank, r.modell) == Bewertungsrouter.Rolle.AUS) {
                assertFalse("${r.modell} bei Bank", r.anwendbar)
                // The Rule of 40 reports as before "nur fuer Software und SaaS" (only for software and SaaS)
                assertEquals(if (r.modell == Bewertungsmodelle085.Modell.RULE_OF_40_EV_UMSATZ) Bewertungsmodelle085.Grund.KEIN_SAAS else Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, r.grund)
            }
        }
        Bewertungsmodelle.allOf(bank).forEach { r -> if (!Bewertungsrouter.fitsTo(bank, r.modell)) assertFalse(r.anwendbar) }
    }

    @Test fun textsForAllNewModelsKindsAndReasonsInBothLanguages() {
        val neu = listOf(
            Bewertungsmodelle085.Modell.FORWARD_KGV, Bewertungsmodelle085.Modell.TOTAL_PAYOUT, Bewertungsmodelle085.Modell.WEISS, Bewertungsmodelle085.Modell.NNWC,
            Bewertungsmodelle085.Modell.NORMALISIERTER_GEWINN, Bewertungsmodelle085.Modell.ZEHN_CAP, Bewertungsmodelle085.Modell.PAYBACK_ZEIT,
            Bewertungsmodelle085.Modell.LAO_TANG, Bewertungsmodelle085.Modell.STICKER_PREIS, Bewertungsmodelle085.Modell.PR_RATIO,
        )
        for (de in listOf(true, false)) {
            neu.forEach { m ->
                listOf("m.", "e.", "r.", "q.").forEach { p -> assertTrue("$p${m.name} $de", Bewertung090Texte.text(de, p + m.name).isNotBlank()) }
                if (!m.gesamt) assertTrue("ni.${m.name} $de", Bewertung090Texte.text(de, "ni." + m.name).isNotBlank() || m == Bewertungsmodelle085.Modell.TOTAL_PAYOUT)
            }
            listOf("SBC_ABZUG", "GEWINN_ERWARTET", "KGV_ERWARTET", "RUECKKAUF_JE_AKTIE", "RENDITE_5J", "AUSSCHUETTUNG", "MARGE_MEDIAN", "OWNER_EARNINGS_JE_AKTIE", "FCF_JE_AKTIE",
                "KAUFGRENZE", "VERKAUFSGRENZE", "ABSCHLAG_SCHULDEN", "KGV_ZUKUNFT", "FAKTOR_N", "NNWC_JE_AKTIE").forEach { assertTrue("a.$it $de", Bewertung090Texte.text(de, "a.$it").isNotBlank()) }
            listOf("KEIN_ERWARTETER_GEWINN", "KEINE_RUECKKAEUFE", "AUSSCHUETTUNG_AUSSERHALB", "KEIN_WACHSTUM", "ZU_WENIG_JAHRE_SIEBEN").forEach { assertTrue("g.$it $de", Bewertung090Texte.text(de, "g.$it").isNotBlank()) }
            listOf("re", "rx", "fv", "pz").forEach { p -> listOf("titel", "info").forEach { assertTrue("$p.$it $de", Bewertung090Texte.text(de, "$p.$it").isNotBlank()) } }
            assertTrue(Bewertung090Texte.text(de, "ersetzt.GORDON").isNotBlank())
        }
        // Both languages have the same keys
        assertEquals(Bewertung090Texte.keyOf(true), Bewertung090Texte.keyOf(false))
    }
}
