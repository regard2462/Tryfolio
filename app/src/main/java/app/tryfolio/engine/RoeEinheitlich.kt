package app.tryfolio.engine

// [3011] One calculation of return on equity (ROE) for the whole app: annual earnings of the last fiscal year divided by the
// equity of the last annual balance sheet (in percent), the same calculation as the DuPont decomposition (net margin x asset turnover x
// financial leverage). The data source's trailing twelve month return serves only as fallback when there is no statement or the
// equity is not positive. Pure calculation without network.
object RoeEinheitlich {

    // Percent or null without a usable statement.
    fun roeFromStatement(jahresgewinn: Double, eigenkapital: Double): Double? {
        if (!jahresgewinn.isFinite() || !eigenkapital.isFinite() || eigenkapital <= 0.0) return null
        if (jahresgewinn == 0.0) return null
        return (jahresgewinn / eigenkapital * 100.0).takeIf { it.isFinite() }
    }

    // Statement value, otherwise the source's fallback (percent, 0 means not available).
    // If the statement value differs by more than tenfold or in sign from the source's return, earnings and
    // equity are presumably in different currencies (depositary receipts): then the source's return applies.
    fun percentOf(jahresgewinn: Double, eigenkapital: Double, rueckfallProzent: Double): Double {
        val a = roeFromStatement(jahresgewinn, eigenkapital) ?: return rueckfallProzent
        if (rueckfallProzent != 0.0 && rueckfallProzent.isFinite()) {
            val q = a / rueckfallProzent
            if (q < 0.1 || q > 10.0) return rueckfallProzent
        }
        return a
    }
}
