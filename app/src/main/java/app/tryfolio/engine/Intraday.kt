package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import kotlin.math.abs
import kotlin.random.Random

// Intraday review (0.78) on 5-minute candles of the last weeks, per security at the main venue.
// Part 1: opening range breakout. The range is high and low of the first minutes of the main session. The
// signal is the first completed candle with a close outside the range, the trade is at the open of the
// next candle, at most once a day. Exit at the stop, at the target (multiple of the risk) or ten minutes before
// market close. If a candle hits stop and target, the stop counts.
// Part 2: the rest of the day as a replay of past candles of the same time of day.
// All results are fractions of the stake after spread and order fee, the currency does not matter.
object Intraday {
    const val KERZE_MS = 300_000L
    private const val MIN_MS = 60_000L

    // Fixed stake per trade, the order fee is measured against it
    const val EINSATZ = StrategieLabor.START

    // Days with fewer candles do not count (trading halt, gap in the fetch)
    const val MIN_KERZEN = 12

    // The calculation starts from this many trading days
    const val MIN_TAGE = 10

    const val LAEUFE = 8_000

    // Neighbouring candles of the same time of day from which a return is drawn
    const val NACHBARN = 2

    // ------------------------------------------------------------ Trading venue and trading days

    // Main venue of a security with its trading hours; land is the code for the exchange holidays.
    class Platz(val land: String, val handel: Boersenzeiten.Handel)

    // Exchange country of further symbol suffixes, as far as Alarmarten.land does not know them
    private val ENDUNGEN = mapOf(
        "TO" to "CA", "V" to "CA", "MX" to "MX", "SA" to "BR", "BA" to "AR", "SN" to "CL", "IR" to "IE", "MI" to "IT", "MC" to "ES",
        "SW" to "CH", "VI" to "AT", "ST" to "SE", "CO" to "DK", "HE" to "FI", "OL" to "NO", "WA" to "PL", "PR" to "CZ", "BD" to "HU",
        "AT" to "GR", "IS" to "TR", "TA" to "IL", "SR" to "SA", "JO" to "ZA", "NS" to "IN", "BO" to "IN", "SS" to "CN", "SZ" to "CN",
        "HK" to "HK", "KS" to "KR", "KQ" to "KR", "TW" to "TW", "TWO" to "TW", "SI" to "SG", "KL" to "MY", "BK" to "TH", "JK" to "ID",
        "AX" to "AU", "NZ" to "NZ", "PS" to "PH", "VN" to "VN", "RO" to "RO", "TL" to "EE", "RG" to "LV", "VS" to "LT", "IC" to "IS", "QA" to "QA", "CA" to "EG",
    )

    // Main venue by the suffix of the symbol, without a suffix the US exchanges. null for indices, currencies, futures,
    // securities of other price sources and unknown suffixes.
    fun placeFor(symbol: String): Platz? {
        if (symbol.isBlank() || symbol.any { it == ':' || it == '^' || it == '=' }) return null
        val land = Alarmarten.countryOf(symbol).ifEmpty { ENDUNGEN[symbol.substringAfterLast('.').uppercase()] ?: return null }
        return Boersenzeiten.NACH_LAND[land]?.let { Platz(land, it) }
    }

    // A trading day: start and end of the main session and its candles in chronological order.
    class Tag(val offen: Long, val schluss: Long, val kerzen: List<Candle>) {
        val schritte: Int get() = ((schluss - offen) / KERZE_MS).toInt()
        fun stepThrough(k: Candle): Int = ((k.t - offen) / KERZE_MS).toInt()

        // Last candle that starts ten minutes before market close; the position is closed at its close. On a
        // shortened day without later candles the last one available.
        val letzte: Int get() = kerzen.indexOfLast { it.t + 2 * KERZE_MS <= schluss }
    }

    // Completed trading days from the candles: per calendar day at the venue the candles of the main session (with a
    // lunch break from the first open to the last close). Weekends, exchange holidays, the current day
    // and days with too few candles are dropped. Daylight saving time follows from the venue's time zone.
    fun daysOf(kerzen: List<Candle>, platz: Platz, jetzt: Long): List<Tag> {
        val zone = platz.handel.zone
        val gut = kerzen.filter { it.close.isFinite() && it.close > 0 && it.high >= it.low && it.low > 0 }
        return gut.groupBy { Instant.ofEpochMilli(it.t).atZone(zone).toLocalDate() }.entries.sortedBy { it.key }.mapNotNull { (datum, k) ->
            if (datum.dayOfWeek !in platz.handel.tage || Boersenzeiten.isHoliday(platz.land, datum)) return@mapNotNull null
            val sitzungen = platz.handel.sitzungenAm(datum).ifEmpty { return@mapNotNull null }
            val offen = datum.atTime(sitzungen.first().first).atZone(zone).toInstant().toEpochMilli()
            val schluss = datum.atTime(sitzungen.last().second).atZone(zone).toInstant().toEpochMilli()
            if (schluss > jetzt) return@mapNotNull null
            val drin = k.filter { it.t >= offen && it.t < schluss }.sortedBy { it.t }.distinctBy { it.t }
            if (drin.size < MIN_KERZEN) null else Tag(offen, schluss, drin)
        }
    }

    // ------------------------------------------------------------ Part 1: opening range breakout

    // GEGENSEITE: for long the range low, for short the range high
    enum class Stopp { MITTE, GEGENSEITE, PROZENT }

    data class Regel(
        val spanneMin: Int = 15,
        val stopp: Stopp = Stopp.MITTE,
        // Distance of the fixed stop from the entry as a fraction
        val stoppAnteil: Double = 0.005,
        // Target as a multiple of the risk
        val ziel: Double = 2.0,
        val short: Boolean = false,
        // Signals only until this many minutes before market close
        val bisVorSchlussMin: Int = 150,
        // Smallest distance between entry and stop as a fraction of the entry; below it the trade is dropped
        val mindestRisiko: Double = 0.001,
    )

    enum class Ende { ZIEL, STOPP, SCHLUSS }

    // r and ergebnis after costs: r in multiples of the risk, ergebnis as a fraction of the stake
    data class Geschaeft(
        val long: Boolean, val einstiegT: Long, val ausstiegT: Long, val einstieg: Double, val stopp: Double, val ziel: Double,
        val ausstieg: Double, val ende: Ende, val r: Double, val ergebnis: Double,
    )

    // Result of a trade as a fraction of the stake: buy at the ask, sell at the bid, the fee per order.
    fun afterCosts(long: Boolean, einstieg: Double, ausstieg: Double, kosten: StrategieLabor.Kosten): Double {
        val geb = kosten.gebuehr / EINSATZ
        return if (long) (1 - geb) * Pricing.bid(ausstieg, kosten.spreadBps) / Pricing.ask(einstieg, kosten.spreadBps) - geb - 1
        else (1 - geb) * (2 - Pricing.ask(ausstieg, kosten.spreadBps) / Pricing.bid(einstieg, kosten.spreadBps)) - geb - 1
    }

    // Required hit rate so that gains of ziel risks offset the losses of one risk each.
    fun requiredHitRate(ziel: Double): Double = 1.0 / (1.0 + ziel)

    // The trade of a day or null: no breakout in the time window, no candle after it or risk too small.
    fun breakoutTrade(tag: Tag, regel: Regel, kosten: StrategieLabor.Kosten): Geschaeft? {
        val k = tag.kerzen
        val endeSpanne = tag.offen + regel.spanneMin * MIN_MS
        val spanne = k.filter { it.t + KERZE_MS <= endeSpanne }.ifEmpty { return null }
        val hoch = spanne.maxOf { it.high }
        val tief = spanne.minOf { it.low }
        val letzte = tag.letzte
        val bis = tag.schluss - regel.bisVorSchlussMin * MIN_MS
        for (i in spanne.size until k.size) {
            if (k[i].t + KERZE_MS > bis) return null
            val long = when {
                k[i].close > hoch -> true
                regel.short && k[i].close < tief -> false
                else -> continue
            }
            // The trade is at the open of the next candle
            val e = i + 1
            if (e > letzte) return null
            val einstieg = k[e].open
            val stopp = when (regel.stopp) {
                Stopp.MITTE -> (hoch + tief) / 2
                Stopp.GEGENSEITE -> if (long) tief else hoch
                Stopp.PROZENT -> einstieg * (if (long) 1 - regel.stoppAnteil else 1 + regel.stoppAnteil)
            }
            val risiko = if (long) einstieg - stopp else stopp - einstieg
            if (risiko <= 0 || risiko / einstieg < regel.mindestRisiko) return null
            val ziel = if (long) einstieg + regel.ziel * risiko else einstieg - regel.ziel * risiko
            var ausstieg = k[letzte].close
            var ausstiegT = k[letzte].t + KERZE_MS
            var ende = Ende.SCHLUSS
            for (j in e..letzte) {
                val c = k[j]
                val amStopp = if (long) c.low <= stopp else c.high >= stopp
                val amZiel = if (long) c.high >= ziel else c.low <= ziel
                if (!amStopp && !amZiel) continue
                // Stop before target. If the candle already opens beyond the stop, the open applies.
                ende = if (amStopp) Ende.STOPP else Ende.ZIEL
                ausstieg = if (!amStopp) ziel else if (long) minOf(c.open, stopp) else maxOf(c.open, stopp)
                ausstiegT = c.t
                break
            }
            val ergebnis = afterCosts(long, einstieg, ausstieg, kosten)
            return Geschaeft(long, k[e].t, ausstiegT, einstieg, stopp, ziel, ausstieg, ende, ergebnis / (risiko / einstieg), ergebnis)
        }
        return null
    }

    class Ergebnis(
        val geschaefte: List<Geschaeft>, val tage: Int, val von: Long, val bis: Long,
        // Share of the trades with a gain after costs
        val trefferquote: Double,
        val mittelR: Double, val mittel: Double, val noetig: Double,
        // Sums as a fraction of the fixed stake: the rule, buying every morning and selling in the evening, buying once and holding
        val summe: Double, val morgensAbends: Double, val halten: Double,
    ) {
        val jahre: Double get() = (bis - von) / (365.0 * 86_400_000.0)
        val aussage: StrategieLabor.Aussage get() = StrategieLabor.statementOf(geschaefte.size, jahre)
    }

    // null with fewer than MIN_TAGE trading days.
    fun verify(tage: List<Tag>, regel: Regel, kosten: StrategieLabor.Kosten): Ergebnis? {
        if (tage.size < MIN_TAGE) return null
        val g = tage.mapNotNull { breakoutTrade(it, regel, kosten) }
        val morgens = tage.sumOf { afterCosts(true, it.kerzen.first().open, it.kerzen[it.letzte].close, kosten) }
        val halten = afterCosts(true, tage.first().kerzen.first().open, tage.last().let { it.kerzen[it.letzte].close }, kosten)
        return Ergebnis(
            g, tage.size, tage.first().offen, tage.last().schluss,
            if (g.isEmpty()) 0.0 else g.count { it.ergebnis > 0 } / g.size.toDouble(),
            if (g.isEmpty()) 0.0 else g.sumOf { it.r } / g.size, if (g.isEmpty()) 0.0 else g.sumOf { it.ergebnis } / g.size,
            requiredHitRate(regel.ziel), g.sumOf { it.ergebnis }, morgens, halten,
        )
    }

    // ------------------------------------------------------------ Part 2: the rest of the day

    // Quantiles of the fan
    val QUANTILE = doubleArrayOf(0.05, 0.25, 0.5, 0.75, 0.95)

    class Rest(
        val laeufe: Int, val tage: Int, val schritte: Int,
        val ziel: Double, val stopp: Double, val offen: Double,
        // Mean result after costs as a fraction of the stake and in multiples of the risk
        val mittel: Double, val mittelR: Double, val noetig: Double,
        // Per quantile the level after each step as a fraction of the entry (entry = 1), starting with the entry
        val faecher: List<DoubleArray>,
    )

    // Replays the rest of the trading day from candle abSchritt (counted from the open) for a buy with a stop
    // stoppAnteil below the entry and a target at zielVielfachen times the risk. Each step draws a past
    // candle of the same time of day (plus/minus NACHBARN candles) with high, low and close relative to the close before; the
    // stop is checked before the target. The position is closed ten minutes before the close as in part 1. The seed of the
    // random generator is fixed, equal inputs give equal results. null without enough days or without remaining time.
    fun rest(
        tage: List<Tag>, abSchritt: Int, stoppAnteil: Double, zielVielfach: Double, kosten: StrategieLabor.Kosten,
        laeufe: Int = LAEUFE, startwert: Long = 20_261_112L, abbruch: () -> Unit = {},
    ): Rest? {
        if (tage.size < MIN_TAGE || stoppAnteil <= 0 || zielVielfach <= 0 || laeufe < 1) return null
        // The last candle of the day is left out (flat ten minutes before close)
        val ende = tage.maxOf { it.schritte } - 1
        val ab = abSchritt.coerceAtLeast(0)
        if (ende - ab < 2) return null
        // Per time of day the past candles as high, low and close relative to the close before
        val hoch = Array(ende) { ArrayList<Double>() }
        val tief = Array(ende) { ArrayList<Double>() }
        val schluss = Array(ende) { ArrayList<Double>() }
        for (t in tage) {
            var davor = t.kerzen.first().open
            for (c in t.kerzen) {
                val s = t.stepThrough(c)
                if (s in 0 until ende && davor > 0) { hoch[s] += c.high / davor; tief[s] += c.low / davor; schluss[s] += c.close / davor }
                davor = c.close
            }
        }
        // Selection per step: time of day and neighbours as pairs (time of day, position)
        val wahl = Array(ende) { s ->
            val von = (s - NACHBARN).coerceAtLeast(0)
            val bis = (s + NACHBARN).coerceAtMost(ende - 1)
            val n = (von..bis).sumOf { schluss[it].size }
            val zeit = IntArray(n)
            val stelle = IntArray(n)
            var i = 0
            for (z in von..bis) for (j in schluss[z].indices) { zeit[i] = z; stelle[i] = j; i++ }
            zeit to stelle
        }
        val n = ende - ab
        val stoppKurs = 1 - stoppAnteil
        val zielKurs = 1 + zielVielfach * stoppAnteil
        val pfade = Array(n + 1) { FloatArray(laeufe) }
        val zufall = Random(startwert)
        var ziele = 0
        var stopps = 0
        var summe = 0.0
        for (l in 0 until laeufe) {
            if (l % 500 == 0) abbruch()
            var kurs = 1.0
            var fertig = false
            pfade[0][l] = 1f
            for (i in 0 until n) {
                if (!fertig) {
                    val (zeit, stelle) = wahl[ab + i]
                    if (zeit.isNotEmpty()) {
                        val z = zufall.nextInt(zeit.size)
                        val s = zeit[z]
                        val j = stelle[z]
                        if (kurs * tief[s][j] <= stoppKurs) {
                            // There are no opening gaps here, the stop applies at the stop price
                            kurs = stoppKurs; fertig = true; stopps++
                        } else if (kurs * hoch[s][j] >= zielKurs) {
                            kurs = zielKurs; fertig = true; ziele++
                        } else kurs *= schluss[s][j]
                    }
                }
                pfade[i + 1][l] = kurs.toFloat()
            }
            summe += afterCosts(true, 1.0, kurs, kosten)
        }
        val faecher = QUANTILE.map { DoubleArray(n + 1) }
        for (i in 0..n) {
            val sortiert = pfade[i].also { it.sort() }
            QUANTILE.forEachIndexed { q, anteil -> faecher[q][i] = sortiert[((laeufe - 1) * anteil).toInt()].toDouble() }
        }
        val mittel = summe / laeufe
        return Rest(
            laeufe, tage.size, n, ziele / laeufe.toDouble(), stopps / laeufe.toDouble(), (laeufe - ziele - stopps) / laeufe.toDouble(),
            mittel, mittel / stoppAnteil, requiredHitRate(zielVielfach), faecher,
        )
    }

    // Candle of the current time of day on the venue's latest trading schedule, counted from the open; null outside the session.
    fun currentStep(platz: Platz, jetzt: Long): Int? {
        val zone = platz.handel.zone
        val datum = Instant.ofEpochMilli(jetzt).atZone(zone).toLocalDate()
        if (datum.dayOfWeek !in platz.handel.tage || Boersenzeiten.isHoliday(platz.land, datum)) return null
        val sitzungen = platz.handel.sitzungenAm(datum).ifEmpty { return null }
        val offen = datum.atTime(sitzungen.first().first).atZone(zone).toInstant().toEpochMilli()
        val schluss = datum.atTime(sitzungen.last().second).atZone(zone).toInstant().toEpochMilli()
        return if (jetzt in offen until schluss) ((jetzt - offen) / KERZE_MS).toInt() else null
    }

    // An amount smaller than a hundredth of a percent counts as zero (for the colouring)
    fun signOf(v: Double): Int = if (abs(v) < 0.00005) 0 else if (v > 0) 1 else -1
}
