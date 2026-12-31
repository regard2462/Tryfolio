package app.tryfolio.engine

// Four-factor indicator after Gebert (0.78): four questions once a month, one point per yes.
// 1. Rate: the last change of the ECB deposit rate was a cut.
// 2. Inflation: the annual rate in the euro area (HICP) is below that of the same month of the previous year.
// 3. Dollar: the dollar is stronger against the euro than a year ago (one euro costs fewer dollars).
// 4. Season: the month is between November and April.
// From three yes „investiert“ (invested) applies, from three no „nicht investiert“ (not invested), at two to two the last signal stays.
// The reference date is the first day of the month; for inflation the latest month before it that is in the series counts.
// All days as day numbers since 1970.
object Vierer {

    const val ZINS = "zins"
    const val INFLATION = "inflation"
    const val DOLLAR = "dollar"
    const val SAISON = "saison"

    // ECB deposit rate per day (the same series as the interest of the settlement account), from 2015 for the direction
    // of the last change also in earlier months.
    const val ZINS_ADRESSE = "https://data-api.ecb.europa.eu/service/data/FM/D.U2.EUR.4F.KR.DFR.LEV?startPeriod=2015-01-01&format=csvdata&detail=dataonly"
    const val EURUSD = "EURUSD=X"
    const val EZB_SEITE = "https://data.ecb.europa.eu"

    private const val TAG = 86_400_000L

    // Day number of the first day of a month (monat 1 to 12).
    fun epochDayOfMonth(jahr: Int, monat: Int): Long {
        val y = if (monat <= 2) jahr - 1 else jahr
        val era = Math.floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * ((monat + 9) % 12) + 2) / 5
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    // Day number from „2019-09-18“; null for a different format.
    fun parseDayNumber(text: String): Long? {
        val t = text.trim().split('-')
        if (t.size != 3) return null
        val j = t[0].toIntOrNull() ?: return null
        val m = t[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val d = t[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        return epochDayOfMonth(j, m) + d - 1
    }

    // Steps of the deposit rate from the ECB's CSV (columns TIME_PERIOD and OBS_VALUE): the first value and every day
    // on which the rate changes, oldest first.
    fun parseRates(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lines().filter { it.isNotBlank() }
        if (zeilen.size < 2) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"') }
        val iZeit = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iZeit < 0 || iWert < 0) return emptyList()
        val alle = zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val t = f.getOrNull(iZeit)?.trim('"', ' ')?.let(::parseDayNumber) ?: return@mapNotNull null
            val w = f.getOrNull(iWert)?.trim('"', ' ')?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            t to w
        }.sortedBy { it.first }
        val aus = ArrayList<Pair<Long, Double>>()
        for (p in alle) if (aus.isEmpty() || aus.last().second != p.second) aus += p
        return aus
    }

    // Short form for storing: per line „Schluessel,Wert“.
    fun serializeSteps(stufen: List<Pair<Long, Double>>): String = stufen.joinToString("\n") { "${it.first},${it.second}" }

    fun parseSteps(text: String): List<Pair<Long, Double>> = text.lines().mapNotNull { z ->
        val f = z.split(',')
        val t = f.getOrNull(0)?.trim()?.toLongOrNull() ?: return@mapNotNull null
        val w = f.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
        t to w
    }

    fun serializeIndex(monate: List<Kaufkraft.Monat>): String = monate.joinToString("\n") { "${it.m},${it.w}" }

    // Price index per month, key year times twelve plus month minus one.
    fun parseEnsoIndex(text: String): Map<Int, Double> = text.lines().mapNotNull { z ->
        val f = z.split(',')
        val m = f.getOrNull(0)?.trim()?.split('-')?.takeIf { it.size == 2 } ?: return@mapNotNull null
        val j = m[0].toIntOrNull() ?: return@mapNotNull null
        val mo = m[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return@mapNotNull null
        val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        (j * 12 + mo - 1) to w
    }.toMap()

    fun index(monate: List<Kaufkraft.Monat>): Map<Int, Double> = parseEnsoIndex(serializeIndex(monate))

    // A question with answer. wert and vergleich: rate after and before the change in percent, annual rate of inflation
    // now and in the same month of the previous year in percent, dollars per euro now and a year ago, for the season the month.
    // stand: day of the rate change, first day of the inflation month, day of the exchange rate, reference date.
    data class Frage(val schluessel: String, val ja: Boolean, val wert: Double, val vergleich: Double, val stand: Long)

    enum class Signal { INVESTIERT, NICHT_INVESTIERT }

    // Result for a month. signal: null as long as there is no earlier signal at two to two. seitJahr and
    // seitMonat: month in which the signal last changed (0 without signal).
    data class Ergebnis(
        val jahr: Int, val monat: Int, val fragen: List<Frage>, val signal: Signal?, val seitJahr: Int, val seitMonat: Int,
    ) {
        val ja: Int get() = fragen.count { it.ja }
        val uebernommen: Boolean get() = ja == 2
    }

    // Signal from the number of yes: from three invested, at most one not invested, at two the previous one.
    fun signal(ja: Int, bisher: Signal?): Signal? = when {
        ja >= 3 -> Signal.INVESTIERT
        ja <= 1 -> Signal.NICHT_INVESTIERT
        else -> bisher
    }

    // Last price up to the day, at most ten days old.
    private fun priceUntil(kurse: List<Pair<Long, Double>>, tag: Long): Pair<Long, Double>? {
        var lo = 0
        var hi = kurse.size - 1
        var treffer = -1
        while (lo <= hi) {
            val mitte = (lo + hi) ushr 1
            if (kurse[mitte].first <= tag) { treffer = mitte; lo = mitte + 1 } else hi = mitte - 1
        }
        return kurse.getOrNull(treffer)?.takeIf { tag - it.first <= 10 && it.second > 0 }
    }

    // The four questions for a month; null if a quantity is missing.
    fun askModel(jahr: Int, monat: Int, stufen: List<Pair<Long, Double>>, index: Map<Int, Double>, kurse: List<Pair<Long, Double>>): List<Frage>? {
        val tag = epochDayOfMonth(jahr, monat)
        val i = stufen.indexOfLast { it.first <= tag }
        if (i < 1) return null
        val zins = Frage(ZINS, stufen[i].second < stufen[i - 1].second, stufen[i].second, stufen[i - 1].second, stufen[i].first)
        val k = jahr * 12 + monat - 1
        val mi = (k - 1 downTo k - 3).firstOrNull { index[it] != null && index[it - 12] != null && index[it - 24] != null } ?: return null
        val rate = (index.getValue(mi) / index.getValue(mi - 12) - 1) * 100
        val vorjahr = (index.getValue(mi - 12) / index.getValue(mi - 24) - 1) * 100
        val inflation = Frage(INFLATION, rate < vorjahr, rate, vorjahr, epochDayOfMonth(mi / 12, mi % 12 + 1))
        val jetzt = priceUntil(kurse, tag) ?: return null
        val alt = priceUntil(kurse, epochDayOfMonth(jahr - 1, monat)) ?: return null
        val dollar = Frage(DOLLAR, jetzt.second < alt.second, jetzt.second, alt.second, jetzt.first)
        val saison = Frage(SAISON, monat >= 11 || monat <= 4, monat.toDouble(), 0.0, tag)
        return listOf(zins, inflation, dollar, saison)
    }

    // How many months back the last clear signal is searched.
    const val RUECKBLICK = 180

    // Result for the month of the day heute. stufen: steps of the deposit rate, index: price index per month,
    // kurse: dollars per euro as (day, close), oldest first. The months before supply the signal that continues to apply at two to
    // two; months without complete data change nothing. Null if something is missing for the current month.
    fun calculateIt(stufen: List<Pair<Long, Double>>, index: Map<Int, Double>, kurse: List<Pair<Long, Double>>, heute: Long): Ergebnis? {
        val (j, m) = Fruehwarnung.yearAndMonth(heute * TAG)
        val ende = j * 12 + m - 1
        val sortiert = kurse.sortedBy { it.first }
        var signal: Signal? = null
        var seit = 0
        var letzte: List<Frage>? = null
        for (k in ende - RUECKBLICK..ende) {
            val f = askModel(k / 12, k % 12 + 1, stufen, index, sortiert)
            if (k == ende) letzte = f
            if (f == null) continue
            val neu = signal(f.count { it.ja }, signal)
            if (neu != signal) { signal = neu; seit = k }
        }
        val f = letzte ?: return null
        return Ergebnis(j, m, f, signal, if (signal == null) 0 else seit / 12, if (signal == null) 0 else seit % 12 + 1)
    }
}
