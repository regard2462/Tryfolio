package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Individual corrected calculations: half-year reports, advance lump-sum tax after a partial sale, Altman units, ETF costs after a split.
class RechenkernKorrekturenTest {
    private val tag = 86_400_000L

    private fun p(ende: Long) = ImportFundamental.Periode(ende, false, mapOf("umsatz" to 10.0))

    @Test fun twelveMonthsFromQuartersOrHalfYears() {
        val quartale = listOf(0L, 91L, 182L, 274L, 365L).map { p(it) }
        assertEquals(listOf(91L, 182L, 274L, 365L), ImportFundamental.trailingTwelveMonths(quartale)!!.map { it.ende })
        // Half-year reports: two, not four (otherwise doubled revenue)
        val halb = listOf(0L, 182L, 365L, 547L).map { p(it) }
        assertEquals(listOf(365L, 547L), ImportFundamental.trailingTwelveMonths(halb)!!.map { it.ende })
        // Gap in the quarters: no total
        assertNull(ImportFundamental.trailingTwelveMonths(listOf(0L, 91L, 365L, 456L).map { p(it) }))
        assertNull(ImportFundamental.trailingTwelveMonths(listOf(p(0L))))
    }

    @Test fun distributionPerShareAfterPartialSale() {
        val ts = java.time.Instant.parse("2026-03-01T10:00:00Z").toEpochMilli()
        val tx = listOf(Transaction("1", ts, TxType.DIVIDEND, "D", amount = 150.0, qty = 100.0, symbol = "ETF", key = "ETF"))
        assertEquals(1.5, Vorabpauschale.distributionPerShare(tx, "ETF", 50.0, 2026), 1e-9)
    }

    @Test fun quarterlyEarningsFiguresKeepTheirUnit() {
        val q = Qualitaet.Quartal("2025-09-30", bilanzsumme = 79_100.0, verbindlichkeiten = 40_000.0, umlaufvermoegen = 20_000.0, kurzfristSchulden = 15_000.0, gewinnruecklagen = 30_000.0, ebitTtm = 9e9, umsatzTtm = 36e9)
        val j = Qualitaet.Jahr("2024", bilanzsumme = 79_100.0, umsatz = 34e9, quartal = q)
        val neu = Qualitaet.unitCorrected(listOf(j)).single().quartal!!
        assertEquals(79.1e9, neu.bilanzsumme, 1.0)
        assertEquals(9e9, neu.ebitTtm!!, 1.0)
        assertEquals(36e9, neu.umsatzTtm!!, 1.0)
    }

    @Test fun etfCostsContinueAfterSplit() {
        val t0 = java.time.Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()
        fun tx(id: String, t: Long, typ: TxType, qty: Double, preis: Double, extra: Double = 0.0) =
            Transaction(id, t0 + t * tag, typ, "ETF", qty = qty, price = preis, symbol = "ETF", key = "ETF", via = "IMPORT", extra = extra)
        val txs = listOf(tx("1", 0, TxType.BUY, 10.0, 1000.0), tx("2", 100, TxType.SPLIT, 100.0, 0.0, 10.0), tx("3", 200, TxType.SELL, 20.0, 100.0))
        val e = Kostenverlauf.calculateIt(txs, 0.0, 0.0, mapOf("ETF" to 0.2), mapOf("ETF" to 8_000.0), t0 + 365 * tag)
        // 200 days at 10,000, then 165 days at 8,000, TER 0.2 %
        assertEquals((10_000.0 * 200 + 8_000.0 * 165) * 0.002 / 365.25, e.fonds, 1e-6)
    }
}
