package app.tryfolio.engine

// The overall picture of a stock: the strongest points for and against (balance, BullBear), the largest risk, and how good the data are. Selects and orders only;
// the points and their weights come from the balance. It says what is known, not what to do.
object StockOverview {

    const val MAX_POINTS = 3

    // point: a point of the balance; PRICE: the growth in the price asks for much more than the market offers (MarketEnvironment)
    class Risk(val point: BullBear.Punkt?) { val price: Boolean get() = point == null }

    // What the picture is based on
    enum class Basis { MODELS, BALANCE, MARKET, GROWTH }
    enum class DataLevel { GOOD, MEDIUM, THIN }

    class Overview(val pro: List<BullBear.Punkt>, val contra: List<BullBear.Punkt>, val risk: Risk?, val level: DataLevel, val missing: List<Basis>)

    // Points that can cost the owner a large part of the money for good, worst first. They come before the price and before heavier but harmless points.
    private val SEVERE = listOf(
        BullBear.Thema.PLEITE.name, BullBear.Kennzahl.WARNZEICHEN.name, BullBear.Thema.BILANZ.name, BullBear.Kennzahl.BILANZ_GEFAEHRDET.name,
        BullBear.Kennzahl.BILANZ_AUFFAELLIG.name, BullBear.Kennzahl.VERLUST.name, BullBear.Kennzahl.CASHFLOW_NEGATIV.name, BullBear.Kennzahl.VERWAESSERUNG_VERTRAG.name,
        BullBear.Kennzahl.SCHULDEN.name,
    )

    fun of(points: List<BullBear.Punkt>, demand: MarketEnvironment.Demand?, available: Set<Basis>): Overview {
        val pro = points.filter { it.seite == BullBear.Seite.BULL }.sortedByDescending { it.gewicht }
        val contra = points.filter { it.seite == BullBear.Seite.BEAR }.sortedByDescending { it.gewicht }
        val severe = SEVERE.firstNotNullOfOrNull { key -> contra.firstOrNull { it.schluessel == key } }
        val risk = when {
            severe != null -> Risk(severe)
            demand == MarketEnvironment.Demand.MUCH_MORE -> Risk(null)
            else -> contra.firstOrNull()?.let(::Risk)
        }
        val missing = Basis.entries.filter { it !in available }
        val level = when {
            missing.isEmpty() -> DataLevel.GOOD
            missing.size <= 2 && Basis.BALANCE in available -> DataLevel.MEDIUM
            else -> DataLevel.THIN
        }
        // The largest risk has its own row and is not repeated among the counterpoints
        return Overview(pro.take(MAX_POINTS), contra.filter { it !== risk?.point }.take(MAX_POINTS), risk, level, missing)
    }
}
