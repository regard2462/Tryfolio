package app.tryfolio.engine

import app.tryfolio.data.Transaction

// One counting rule for one's own closed sales (0.78), used by the portfolio history, by the investor profile in the
// portfolio check and by the trading calendar: every transaction that closes a position counts (sale, partial sale,
// buyback of a sold option, knock-out, expiry), with its realised result in euros before fees and
// taxes. A result below half a cent is neither gain nor loss. Hit rate and profit factor are available from
// MIN_VERKAEUFE sales with a result.
object Verkaufsbilanz {

    const val MIN_VERKAEUFE = 5
    const val SCHWELLE = 0.005

    fun countsMetric(tx: Transaction): Boolean = tx.schliesst

    fun profitOf(realisiert: Double): Boolean = realisiert > SCHWELLE
    fun bookLoss(realisiert: Double): Boolean = realisiert < -SCHWELLE

    // Results of the counting transactions in euros. In a foreign currency as a euro equivalent of the result in that currency
    // (proceeds with the rate of the sale day minus purchase value with the rates of the purchase days, VerkaufTagKurs): sign, counting of
    // winners and losers and hit rate follow the displayed result.
    fun resultsOf(txs: List<Transaction>): List<Double> = txs.filter { countsMetric(it) }.map { VerkaufTagKurs.realizedVolatility(it) }

    // null below MIN_VERKAEUFE sales with a result.
    fun evaluate(txs: List<Transaction>): Risiko.Verkaeufe? = Risiko.salesOf(resultsOf(txs))
}
