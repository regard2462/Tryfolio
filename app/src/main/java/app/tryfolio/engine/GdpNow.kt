package app.tryfolio.engine

import java.time.LocalDate

// GDPNow of the Federal Reserve Bank of Atlanta (0.78): running estimate of US growth in the current quarter,
// annualized. The series is protected by copyright and requires naming the source; it is only
// fetched by the user and not shipped. The series has one value per quarter (the latest estimate);
// the course within the quarter comes from the states of the series on earlier days (ALFRED).
object GdpNow {

    const val REIHE = "GDPNOW"
    const val SEITE = "https://fred.stlouisfed.org/series/GDPNOW"

    // this many states per fetch
    const val SPALTEN = 12

    // states of the series on the named days in one file: per day a column „GDPNOW_JJJJMMTT“.
    fun addressFrom(tage: List<LocalDate>): String =
        "https://alfred.stlouisfed.org/graph/alfredgraph.csv?id=" + tage.joinToString(",") { REIHE } + "&vintage_date=" + tage.joinToString(",")

    // the last twelve days (for the day of the latest change) and before that twelve weekly states (one quarter).
    fun nearTermDays(heute: LocalDate): List<LocalDate> = (0 until SPALTEN).map { heute.minusDays(it.toLong()) }.reversed()
    fun farTermDays(heute: LocalDate): List<LocalDate> = (2 until 2 + SPALTEN).map { heute.minusWeeks(it.toLong()) }.reversed()

    // quartal: first day of the estimated quarter (day since 1970). wert: latest estimate in percent.
    // stand: earliest fetched day since which this value applies. verlauf: estimate per fetched day.
    // vorquartal: last estimate for the quarter before.
    data class Stand(
        val quartal: Long, val wert: Double, val stand: Long, val verlauf: List<Pair<Long, Double>>, val vorquartal: Double?,
        val quelle: Quelle = Quelle.FRED,
    ) {
        val jahr: Int get() = LocalDate.ofEpochDay(quartal).year
        val nummer: Int get() = (LocalDate.ofEpochDay(quartal).monthValue - 1) / 3 + 1
    }

    // where the state comes from: table of the Atlanta Fed or the series at FRED
    enum class Quelle { ATLANTA, FRED }

    private val SPALTE = Regex("^" + REIHE + "_(\\d{4})(\\d{2})(\\d{2})$")

    // one file: quarter -> (day of the state -> value). Empty fields are missing.
    private fun tableOf(csv: String): Map<Long, Map<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',')?.map { it.trim() } ?: return emptyMap()
        val tage = kopf.map { k ->
            SPALTE.matchEntire(k)?.let { m -> runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()).toEpochDay() }.getOrNull() }
        }
        if (tage.none { it != null }) return emptyMap()
        val aus = HashMap<Long, Map<Long, Double>>()
        for (z in zeilen.drop(1)) {
            val f = z.split(',')
            val quartal = runCatching { LocalDate.parse(f[0].trim()).toEpochDay() }.getOrNull() ?: continue
            val werte = HashMap<Long, Double>()
            for (i in 1 until f.size) {
                val tag = tage.getOrNull(i) ?: continue
                val w = f[i].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > -100 && it < 100 } ?: continue
                werte[tag] = w
            }
            if (werte.isNotEmpty()) aus[quartal] = werte
        }
        return aus
    }

    // from one or more files: the latest quarter with a value and its course. null without a readable value.
    fun readFrom(dateien: List<String>): Stand? {
        val alle = HashMap<Long, HashMap<Long, Double>>()
        for (d in dateien) for ((q, w) in tableOf(d)) alle.getOrPut(q) { HashMap() }.putAll(w)
        val quartal = alle.keys.maxOrNull() ?: return null
        val verlauf = alle.getValue(quartal).toList().sortedBy { it.first }
        val wert = verlauf.last().second
        val stand = verlauf.asReversed().takeWhile { it.second == wert }.last().first
        val davor = LocalDate.ofEpochDay(quartal).minusMonths(3).toEpochDay()
        val vorquartal = alle[davor]?.maxByOrNull { it.key }?.value
        return Stand(quartal, wert, stand, verlauf, vorquartal)
    }

    // 0 shrinking, 1 hardly growing (below 1 %), 2 growing
    fun levelOf(wert: Double): Int = if (wert < 0) 0 else if (wert < 1) 1 else 2
}
