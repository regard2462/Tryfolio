package app.tryfolio.engine

// Trading styles by holding period (0.78). The rules of the strategy test work with daily prices: buy and hold,
// position trading (trend following) and swing trading can be tested, day trading and scalping need prices
// within the day and therefore have no rule.
enum class Handelsstil(val testbar: Boolean) {
    BUY_AND_HOLD(true),
    POSITION(true),
    SWING(true),
    DAYTRADING(false),
    SCALPING(false);

    companion object {
        // Mean holding period in trading days: up to here swing trading (around six weeks)
        const val SWING_BIS = 30.0

        // Up to here position trading (one exchange year), above that buy and hold
        const val POSITION_BIS = 252.0

        // Style to which the rule belongs by its construction.
        // HALTEN: one buy, no sell. SMA, KREUZ, MACD, DONCHIAN, MOMENTUM: invested as long as the trend
        // holds (price above average, breakout above the high, close above that of one year ago).
        // RSI, BOLLINGER, RSI_KURZ: buy after a setback, sell after the recovery (one price swing).
        // RHYTHMUS: invested three weeks out of sixteen. MONATSWECHSEL: four trading days around the month end.
        // ZIELVOLA: permanently invested, only the position size changes with volatility.
        fun von(art: StrategieLabor.Art): Handelsstil = when (art) {
            StrategieLabor.Art.HALTEN, StrategieLabor.Art.ZIELVOLA -> BUY_AND_HOLD
            StrategieLabor.Art.SMA, StrategieLabor.Art.KREUZ, StrategieLabor.Art.MACD,
            StrategieLabor.Art.DONCHIAN, StrategieLabor.Art.MOMENTUM -> POSITION
            StrategieLabor.Art.RSI, StrategieLabor.Art.BOLLINGER, StrategieLabor.Art.RHYTHMUS,
            StrategieLabor.Art.RSI_KURZ, StrategieLabor.Art.MONATSWECHSEL -> SWING
        }

        // Style by the mean holding period per trade in trading days. Below one trading day it would be
        // day trading; with daily prices this only happens if a stop is triggered on the day of purchase.
        fun styleByHoldingPeriod(tage: Double): Handelsstil? = when {
            !tage.isFinite() || tage < 0 -> null
            tage < 1.0 -> DAYTRADING
            tage <= SWING_BIS -> SWING
            tage <= POSITION_BIS -> POSITION
            else -> BUY_AND_HOLD
        }

        // Style of a test result: buy and hold stays buy and hold, even over a short period. Otherwise
        // the measured mean holding period counts; without trades the style of the rule applies.
        fun von(art: StrategieLabor.Art, e: StrategieLabor.Ergebnis): Handelsstil {
            if (art == StrategieLabor.Art.HALTEN) return BUY_AND_HOLD
            val tage = StrategieLabor.metricsFor(e.geschaefte)?.haltedauer ?: return von(art)
            return styleByHoldingPeriod(tage) ?: von(art)
        }

        // Style of a monthly rotation: the measured mean holding period per security. Without trades position trading,
        // because a security stays in the portfolio at least until the next month end.
        fun computeRotation(e: StrategieLabor.Ergebnis): Handelsstil =
            StrategieLabor.metricsFor(e.geschaefte)?.haltedauer?.let { styleByHoldingPeriod(it) } ?: POSITION

        // Rules sorted by style, in the order of the styles; the order within each group stays.
        fun <T> groupsOf(liste: List<T>, art: (T) -> StrategieLabor.Art): List<Pair<Handelsstil, List<T>>> =
            entries.mapNotNull { s -> liste.filter { von(art(it)) == s }.takeIf { it.isNotEmpty() }?.let { s to it } }
    }
}
