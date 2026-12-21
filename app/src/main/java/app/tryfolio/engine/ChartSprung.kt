package app.tryfolio.engine

// Jump from the indicator view into the extended chart (0.76): the chart opens in candle display on
// the range around a candlestick pattern and marks its candles. The jump is in the chart's route:
// chart/<Kuerzel>?muster=<Name>&von=<Tag>&bis=<Tag>, days as days since 1970 (first and last day of the pattern).
object ChartSprung {

    class Muster(val name: String, val vonTag: Long, val bisTag: Long)

    // The range must be longer than 100 days so that the chart fetches daily candles (Zeitraum.intervall).
    const val TAGE_DAVOR = 110L
    const val TAGE_DANACH = 10L

    fun patternRoute(kuerzel: String, m: Kerzenmuster.Marke): String = "chart/$kuerzel?muster=${m.muster}&von=${m.vonTag}&bis=${m.bisTag}"

    // Splits a chart route (with or without the "chart/" prefix) into symbol and pattern; without valid details the
    // pattern is null.
    fun readFrom(route: String): Pair<String, Muster?> {
        val r = route.removePrefix("chart/")
        val kuerzel = r.substringBefore('?')
        if (!r.contains('?')) return kuerzel to null
        val q = r.substringAfter('?').split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val name = q["muster"]?.takeIf { it in Kerzenmuster.MUSTER }
        val von = q["von"]?.toLongOrNull()
        val bis = q["bis"]?.toLongOrNull()
        return kuerzel to if (name != null && von != null && bis != null && von <= bis) Muster(name, von, bis) else null
    }

    // Range of the chart in days since 1970 (from, to).
    fun periodFor(m: Muster): Pair<Long, Long> = (m.vonTag - TAGE_DAVOR) to (m.bisTag + TAGE_DANACH)
}
