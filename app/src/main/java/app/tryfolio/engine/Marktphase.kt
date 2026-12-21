package app.tryfolio.engine

// Bull or bear market (since 5.9) by the usual rule of thumb: a bear market begins when an index closes 20 %
// below its last high, and ends when it is 20 % above its low; then a
// bull market begins. Falls of 10 to 20 % within a bull market count as a correction. Plus the 200-day line and
// the last crossing of the 50-day and 200-day lines (golden cross upward, death cross downward).
object Marktphase {
    // Key and Yahoo symbol; MSCI World via the ETF URTH.
    val INDIZES = listOf(
        "sp500" to "^GSPC", "nasdaq" to "^NDX", "world" to "URTH", "dax" to "^GDAXI",
        "stoxx" to "^STOXX50E", "nikkei" to "^N225", "bitcoin" to "BTC-USD",
    )

    enum class Art { BULLE, BAER }

    data class Phase(
        val schluessel: String,
        val art: Art,
        // Start of the phase: the low before a bull market, the high before a bear market (milliseconds).
        val seit: Long,
        // Distance to the highest close of the whole series (ten years, usually the record high), in percent, at most 0.
        val vomHoch: Double,
        // Distance to the low of the phase (bear) or the low before the rise (bull), in percent.
        val vomTief: Double,
        val korrektur: Boolean,
        // Price relative to the 200-day line in percent; null if the series is too short.
        val zur200: Double?,
        // Last crossing of the 50-day and 200-day lines: true golden cross, false death cross; null without a crossing.
        val golden: Boolean?,
        val kreuzSeit: Long?,
        // Threshold at which the phase flips: 80 % of the high (bull) or 120 % of the low (bear).
        val schwelle: Double,
        val verlauf: List<Pair<Long, Double>>,
        // „Highest (lowest) level since …“ of the last closing price in the whole loaded series (since 0.78)
        val standSeit: StandSeit.Ergebnis? = null,
    )

    fun phase(schluessel: String, kurse: List<Pair<Long, Double>>): Phase? {
        if (kurse.size < 60) return null
        var art = Art.BULLE
        var hoch = kurse.first(); var tief = kurse.first()
        var seit = kurse.first().first
        // Reference points of the current phase: high before a bear market, low before a bull market
        var hochVorher = hoch; var tiefVorher = tief; var baerGesehen = false
        for (k in kurse) {
            if (art == Art.BULLE) {
                if (k.second > hoch.second) hoch = k
                if (k.second <= hoch.second * 0.8) {
                    art = Art.BAER; seit = hoch.first; hochVorher = hoch; tief = k; baerGesehen = true
                }
            } else {
                if (k.second < tief.second) tief = k
                if (k.second >= tief.second * 1.2) {
                    art = Art.BULLE; seit = tief.first; tiefVorher = tief; hoch = k
                }
            }
        }
        val letzter = kurse.last().second
        val vomPhasenhoch = (letzter / (if (art == Art.BULLE) hoch.second else hochVorher.second) - 1) * 100
        val vomHoch = (letzter / kurse.maxOf { it.second } - 1) * 100
        // Without a bear market in the series there is no low before the rise: then the lowest end of the series counts
        val tiefBezug = if (art == Art.BULLE && !baerGesehen) kurse.minOf { it.second } else if (art == Art.BULLE) tiefVorher.second else tief.second
        val vomTief = (letzter / tiefBezug - 1) * 100
        fun averageFor(n: Int, bis: Int) = if (bis + 1 >= n) kurse.subList(bis + 1 - n, bis + 1).sumOf { it.second } / n else null
        val zur200 = averageFor(200, kurse.lastIndex)?.let { (letzter / it - 1) * 100 }
        // Last crossing of the 50-day and 200-day lines
        var golden: Boolean? = null
        var kreuz: Long? = null
        var vorher: Boolean? = null
        for (i in 199 until kurse.size) {
            val oben = averageFor(50, i)!! > averageFor(200, i)!!
            if (vorher != null && oben != vorher) { golden = oben; kreuz = kurse[i].first }
            vorher = oben
        }
        if (golden == null && vorher != null) golden = vorher
        return Phase(
            schluessel, art, seit, minOf(0.0, vomHoch), vomTief, art == Art.BULLE && vomPhasenhoch <= -10, zur200, golden, kreuz,
            if (art == Art.BULLE) hoch.second * 0.8 else tief.second * 1.2, kurse.takeLast(520),
            standSeit = StandSeit.verify(kurse),
        )
    }
}
