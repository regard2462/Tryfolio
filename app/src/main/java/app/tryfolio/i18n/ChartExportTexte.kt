package app.tryfolio.i18n

// Texts of the chart image (extended chart as an image): legend of the candles and indicators, as-of date, units.
object ChartExportTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun alle(deutsch: Boolean): Map<String, String> = if (deutsch) DE else EN

    private val DE = mapOf(
        "letzter" to "Letzter Schlusskurs {0} vom {1}",
        "kerzen" to "Kerzen: grün = Schlusskurs über der Eröffnung, rot = darunter",
        "linie" to "Linie: Schlusskurse",
        "spaeter" to "Indikatoren brauchen erst genug Kurse und beginnen deshalb später als die Kerzen.",
        "vol.einheit" to "Stück",
        "vol.umsatz" to "Umsatz in {0}",
        "ind.sma20" to "Durchschnitt der letzten 20 Schlusskurse",
        "ind.sma50" to "Durchschnitt der letzten 50 Schlusskurse",
        "ind.sma200" to "Durchschnitt der letzten 200 Schlusskurse",
        "ind.ema20" to "gleitender Durchschnitt über 20 Kerzen, neuere Kurse zählen mehr",
        "ind.ema50" to "gleitender Durchschnitt über 50 Kerzen, neuere Kurse zählen mehr",
        "ind.bb" to "Mittelwert (mittlere Linie) und zwei Bänder im Abstand von zwei Standardabweichungen",
        "ind.keltner" to "Kanal um einen gleitenden Durchschnitt, Breite nach der Schwankung (ATR)",
        "ind.donchian" to "Kanal aus Höchst- und Tiefstkurs der letzten Kerzen",
        "ind.ichimoku" to "Wolke aus mehreren Linien für Trend und Unterstützung",
        "ind.sar" to "Punkte folgen dem Trend, ein Wechsel der Seite deutet auf Trendwende",
        "ind.trend" to "Trendlinie durch die Kurse",
        "ind.vwap" to "mit dem Handelsvolumen gewichteter Durchschnittskurs des Tages",
        "ind.volumen" to "Balken: gehandelte Stück je Kerze, grün bei steigendem, rot bei fallendem Kurs",
        "ind.volumenUmsatz" to "Balken: Handelsumsatz je Kerze, grün bei steigendem, rot bei fallendem Kurs",
        "ind.rsi" to "Stärke der letzten Kursbewegung von 0 bis 100, über 70 gilt als überkauft, unter 30 als überverkauft",
        "ind.macd" to "Abstand zweier gleitender Durchschnitte mit Signallinie",
        "ind.stoch" to "Lage des Kurses in der Spanne der letzten Kerzen von 0 bis 100",
        "ind.atr" to "durchschnittliche Schwankung je Kerze",
        "ind.obv" to "Summe des Volumens, steigend bei steigenden und fallend bei fallenden Kerzen",
        "ind.cci" to "Abstand des Kurses vom Durchschnitt in Schwankungseinheiten",
        "ind.williams" to "Lage des Kurses in der Spanne der letzten Kerzen, von 0 bis minus 100",
        "ind.mfi" to "wie der RSI, aber mit dem Volumen gewichtet, 0 bis 100",
        "ind.adx" to "Stärke des Trends von 0 bis 100, ohne Richtung",
        "ind.roc" to "Kursänderung gegenüber früheren Kerzen in Prozent",
        "ind.aroon" to "wie lange Hoch und Tief zurückliegen, 0 bis 100",
        "ind.cmf" to "Geldzufluss minus Geldabfluss, positiv bei Käuferdruck",
        "ind.squeeze" to "Verengung der Schwankung, oft vor einer größeren Bewegung",
    )

    private val EN = mapOf(
        "letzter" to "Last close {0} on {1}",
        "kerzen" to "Candles: green = close above the open, red = below",
        "linie" to "Line: closing prices",
        "spaeter" to "Indicators need enough prices first and therefore start later than the candles.",
        "vol.einheit" to "shares",
        "vol.umsatz" to "turnover in {0}",
        "ind.sma20" to "average of the last 20 closing prices",
        "ind.sma50" to "average of the last 50 closing prices",
        "ind.sma200" to "average of the last 200 closing prices",
        "ind.ema20" to "moving average over 20 candles, recent prices count more",
        "ind.ema50" to "moving average over 50 candles, recent prices count more",
        "ind.bb" to "mean (middle line) and two bands two standard deviations away",
        "ind.keltner" to "channel around a moving average, width by volatility (ATR)",
        "ind.donchian" to "channel from the highest and lowest price of recent candles",
        "ind.ichimoku" to "cloud of several lines for trend and support",
        "ind.sar" to "dots follow the trend, a switch of side hints at a reversal",
        "ind.trend" to "trend line through the prices",
        "ind.vwap" to "average price of the day weighted by trading volume",
        "ind.volumen" to "bars: shares traded per candle, green when the price rose, red when it fell",
        "ind.volumenUmsatz" to "bars: trading turnover per candle, green when the price rose, red when it fell",
        "ind.rsi" to "strength of the latest price moves from 0 to 100, above 70 counts as overbought, below 30 as oversold",
        "ind.macd" to "gap between two moving averages with a signal line",
        "ind.stoch" to "position of the price in the range of recent candles, 0 to 100",
        "ind.atr" to "average swing per candle",
        "ind.obv" to "running sum of volume, up on rising and down on falling candles",
        "ind.cci" to "distance of the price from its average in units of volatility",
        "ind.williams" to "position of the price in the range of recent candles, 0 to minus 100",
        "ind.mfi" to "like the RSI but weighted by volume, 0 to 100",
        "ind.adx" to "strength of the trend from 0 to 100, without direction",
        "ind.roc" to "price change against earlier candles in percent",
        "ind.aroon" to "how long ago the high and low were, 0 to 100",
        "ind.cmf" to "money inflow minus outflow, positive with buying pressure",
        "ind.squeeze" to "narrowing of volatility, often before a bigger move",
    )
}
