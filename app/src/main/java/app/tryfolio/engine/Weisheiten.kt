package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Market wisdoms (0.81): old rules, checked against the long daily series of the S&P 500 (from 1928). Each card carries a
// verdict (true, it depends, not true), the metrics for it and the bars of the chart. The computation happens here; the
// shipped file assets/indikatoren/weisheiten.json carries only the results (built with
// gradlew :desktop:weisheiten -Pdaten=<Ordner mit y_gspc.csv>). The app computes diversification itself from the
// annual series of the market history (diversifikation).
// Verdict for calendar patterns: the difference counts as clear (true) if it is more than twice its statistical
// fluctuation (standard error), as a tendency (it depends) from once that. Below that the data show no advantage.
object Weisheiten {

    const val DATEI = "indikatoren/weisheiten.json"

    // OFFEN: cannot be checked with open data (the card says what is missing)
    enum class Urteil { STIMMT, HAENGT_AB, STIMMT_NICHT, OFFEN }

    // RENDITE: columns around the zero line (green above, red below zero), ANTEIL: horizontal bars from zero to the largest
    // value, PUNKTE: one dot per value of the series, green from zero, otherwise red, KEINE: no chart (cards that cannot be checked)
    enum class Art { RENDITE, ANTEIL, PUNKTE, KEINE }

    enum class Gruppe { RISIKO, HANDELN, KALENDER, ZYKLEN, MAKRO, STILE, KURIOS, FAUST }

    // Order of the cards within each group
    val GRUPPEN: List<Pair<Gruppe, List<String>>> = listOf(
        Gruppe.RISIKO to listOf("EINBAHN", "ZEITHEILT", "ZEIT", "DIVERS", "KRISE"),
        Gruppe.HANDELN to listOf("DIP", "MESSER", "KANONEN", "ATH", "TREND", "GOLDEN", "STOP", "GEWINNE", "HINHER", "VIXKAUF", "GERUECHT", "ZINSENTSCHEID"),
        Gruppe.KALENDER to listOf(
            "SELLMAY", "SEPTEMBER", "OKTOBER", "JANUAR", "BAROMETER", "ERSTERTAG", "FUENFTAGE", "SANTA", "MONATSWECHSEL", "MONTAG",
            "FREITAG13", "FEIERTAG", "HEXEN", "PRAESI", "MIDTERM",
        ),
        Gruppe.ZYKLEN to listOf("HAUSSE", "NAEHRT", "MEANREV", "TRENDENDE", "PESSIMISMUS", "REZVORWEG"),
        Gruppe.MAKRO to listOf("FED", "ZINSKURVE", "SHILLER"),
        Gruppe.STILE to listOf("KLEIN", "WERT", "MOMENTUM", "DOGS"),
        Gruppe.KURIOS to listOf("SUPERBOWL", "ROCKLAENGE"),
        Gruppe.FAUST to listOf(
            "F72", "FALTER", "F4PROZENT", "F6040", "FREBAL", "F5PROZENT", "NOTGROSCHEN", "KOSTEN30", "SPARPLAN", "STOP8", "RISIKO1",
            "VERLUST50", "RULE20", "PEG", "RULE40", "DIVZINS", "BUFFETT",
        ),
    )

    val IDS: List<String> = GRUPPEN.flatMap { it.second }

    // Cards that the app computes itself on opening from the annual series of the market history (laufzeit, diversifikation);
    // they are not in the card file
    val LAUFZEIT_IDS: List<String> = listOf("EINBAHN", "DIVERS", "FALTER", "F4PROZENT", "F6040", "FREBAL")

    // Cards that cannot be checked (verdict OFFEN), without numbers
    val OFFEN_IDS: List<String> = listOf("GERUECHT", "ZINSENTSCHEID", "DOGS", "ROCKLAENGE", "PEG", "RULE40")

    // Additional series besides the daily series of the S&P 500 (files from tools/daten/weisheiten_holen.py and warnrueckblick/holen.py);
    // days since 1970. If a series is missing, the cards that need it are dropped.
    class Zeitreihe(val tage: LongArray, val werte: DoubleArray)

    class Extra(
        val vix: Zeitreihe? = null, val irx: Zeitreihe? = null, val tnx: Zeitreihe? = null, val w5000: Zeitreihe? = null,
        val bip: Zeitreihe? = null, val cape: Zeitreihe? = null, val shillerKurs: Zeitreihe? = null,
        val shillerDividende: Zeitreihe? = null, val shillerZins: Zeitreihe? = null, val shillerGewinn: Zeitreihe? = null,
        val cpi: Zeitreihe? = null, val smb: Zeitreihe? = null, val hml: Zeitreihe? = null, val mom: Zeitreihe? = null,
    )

    // US recessions according to the NBER (Business Cycle Dating Committee): year and month of the peak, year and month of the trough
    val NBER: List<IntArray> = listOf(
        intArrayOf(1929, 8, 1933, 3), intArrayOf(1937, 5, 1938, 6), intArrayOf(1945, 2, 1945, 10), intArrayOf(1948, 11, 1949, 10),
        intArrayOf(1953, 7, 1954, 5), intArrayOf(1957, 8, 1958, 4), intArrayOf(1960, 4, 1961, 2), intArrayOf(1969, 12, 1970, 11),
        intArrayOf(1973, 11, 1975, 3), intArrayOf(1980, 1, 1980, 7), intArrayOf(1981, 7, 1982, 11), intArrayOf(1990, 7, 1991, 3),
        intArrayOf(2001, 3, 2001, 11), intArrayOf(2007, 12, 2009, 6), intArrayOf(2020, 2, 2020, 4),
    )

    // Winners of Super Bowls I to LIX: year of the game and 1 for NFC or a club of the pre-merger NFL of 1970, 0 for AFC or AFL
    val SUPERBOWL: List<Pair<Int, Int>> = listOf(
        1967 to 1, 1968 to 1, 1969 to 0, 1970 to 0, 1971 to 1, 1972 to 1, 1973 to 0, 1974 to 0, 1975 to 1, 1976 to 1, 1977 to 0,
        1978 to 1, 1979 to 1, 1980 to 1, 1981 to 0, 1982 to 1, 1983 to 1, 1984 to 0, 1985 to 1, 1986 to 1, 1987 to 1, 1988 to 1,
        1989 to 1, 1990 to 1, 1991 to 1, 1992 to 1, 1993 to 1, 1994 to 1, 1995 to 1, 1996 to 1, 1997 to 1, 1998 to 0, 1999 to 0,
        2000 to 1, 2001 to 0, 2002 to 0, 2003 to 1, 2004 to 0, 2005 to 0, 2006 to 1, 2007 to 1, 2008 to 1, 2009 to 1, 2010 to 1,
        2011 to 1, 2012 to 1, 2013 to 0, 2014 to 1, 2015 to 0, 2016 to 0, 2017 to 0, 2018 to 1, 2019 to 0, 2020 to 0, 2021 to 1,
        2022 to 1, 2023 to 0, 2024 to 0, 2025 to 1,
    )

    // k: suffix of the text key of the label (b0, b1 ...), w: value, f: format of the value (see Karte.f),
    // ton: color for ANTEIL (down, up, bezug, otherwise neutral)
    @Serializable
    data class Balken(val k: String, val w: Double, val f: String = "s1", val ton: String = "")

    // z: metrics inserted into the texts of the card, in the order of the placeholders {0}, {1} ...;
    // f: format per metric, comma-separated (n0 n1 number, p0 p1 p2 percent, s0 s1 s2 percent with sign, y year).
    // reihe: values of the dot chart, von, bis: years of the evaluation.
    @Serializable
    data class Karte(
        val id: String, val urteil: Urteil, val art: Art, val z: List<Double>, val f: String,
        val balken: List<Balken> = emptyList(), val reihe: List<Double> = emptyList(), val von: Int = 0, val bis: Int = 0,
    )

    @Serializable
    data class Datei(val stand: String, val karten: List<Karte>)

    // Cost per round trip in percent and switches per year for the calculation on "Hin und her macht Taschen leer" (assumption)
    const val WECHSEL_KOSTEN = 0.25
    const val WECHSEL_ZAHL = 12

    // Events of the "Kanonen" card: wars and crises with their start (day of the event)
    val KANONEN_TAGE: List<LocalDate> = listOf(
        LocalDate.of(1939, 9, 1), LocalDate.of(1941, 12, 7), LocalDate.of(1950, 6, 25), LocalDate.of(1962, 10, 16),
        LocalDate.of(1973, 10, 6), LocalDate.of(1990, 8, 2), LocalDate.of(1991, 1, 17), LocalDate.of(2001, 9, 11),
        LocalDate.of(2003, 3, 20), LocalDate.of(2022, 2, 24), LocalDate.of(2023, 10, 7),
    )

    // Helpers

    private fun dateOf(tag: Long): LocalDate = LocalDate.ofEpochDay(tag)

    private fun roundValue(v: Double, stellen: Int = 3): Double {
        val f = 10.0.pow(stellen)
        return Math.round(v * f) / f
    }

    internal fun meanOf(x: List<Double>): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size

    // Sample standard deviation
    internal fun deviationFromEstimate(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val m = meanOf(x)
        return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
    }

    // Share of values that satisfy the condition, in percent
    private fun shareOf(x: List<Double>, ok: (Double) -> Boolean): Double = if (x.isEmpty()) 0.0 else 100.0 * x.count(ok) / x.size

    // Distance of the mean from a fixed comparison value in standard errors
    internal fun tStatisticOneSample(werte: List<Double>, vergleich: Double): Double {
        val s = deviationFromEstimate(werte)
        return if (werte.size < 2 || s <= 0.0) 0.0 else (meanOf(werte) - vergleich) / (s / sqrt(werte.size.toDouble()))
    }

    // Distance between two means in standard errors (Welch)
    internal fun tStatisticTwoSample(a: List<Double>, b: List<Double>): Double {
        if (a.size < 2 || b.size < 2) return 0.0
        val se = sqrt(deviationFromEstimate(a).pow(2) / a.size + deviationFromEstimate(b).pow(2) / b.size)
        return if (se <= 0.0) 0.0 else (meanOf(a) - meanOf(b)) / se
    }

    // Clear from two standard errors, a tendency from one
    internal fun verdictFromT(t: Double): Urteil = if (t >= 2.0) Urteil.STIMMT else if (t >= 1.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT

    // First index with tage[i] >= tag
    internal fun firstIndexFrom(tage: LongArray, tag: Long): Int {
        var lo = 0
        var hi = tage.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (tage[m] < tag) lo = m + 1 else hi = m
        }
        return lo
    }

    // Return in percent from day i to the first close `dazu` days later; null if the series already ends there
    internal fun forwardReturn(tage: LongArray, kurs: DoubleArray, i: Int, dazu: Int): Double? {
        val j = firstIndexFrom(tage, tage[i] + dazu)
        return if (j >= tage.size) null else (kurs[j] / kurs[i] - 1.0) * 100.0
    }

    // High up to and including the day
    internal fun topDailyMovers(kurs: DoubleArray): DoubleArray {
        val s = DoubleArray(kurs.size)
        var m = 0.0
        for (i in kurs.indices) { if (kurs[i] > m) m = kurs[i]; s[i] = m }
        return s
    }

    // Largest drawdown of a history in percent (negative)
    internal fun largestDrawdown(werte: DoubleArray): Double {
        if (werte.isEmpty()) return 0.0
        var spitze = werte[0]
        var m = 0.0
        for (v in werte) {
            if (v > spitze) spitze = v
            val d = v / spitze - 1.0
            if (d < m) m = d
        }
        return m * 100.0
    }

    // Bull and bear markets by the 20 percent rule: a bear market begins when the index closes 20 % below its high
    // (confirmed) and ends when it closes 20 % above the lowest level since then (wende). Index of the high (hoch) and
    // the low (tief) of the bear market; the bull market runs from the low of the previous bear market (start) to the high.
    internal class Baisse(val hoch: Int, val bestaetigt: Int, val tief: Int, val wende: Int)
    internal class Hausse(val start: Int, val hoch: Int)
    internal class Phasen(val baissen: List<Baisse>, val haussen: List<Hausse>)

    internal fun phasesOf(kurs: DoubleArray, schwelle: Double = 0.2): Phasen {
        val baissen = ArrayList<Baisse>()
        val haussen = ArrayList<Hausse>()
        if (kurs.size < 2) return Phasen(baissen, haussen)
        var hausse = true
        var ext = 0
        var start = 0
        var hoch = 0
        var best = 0
        for (i in 1 until kurs.size) {
            if (hausse) {
                if (kurs[i] > kurs[ext]) ext = i
                else if (kurs[i] <= kurs[ext] * (1.0 - schwelle)) {
                    haussen.add(Hausse(start, ext))
                    hoch = ext
                    best = i
                    hausse = false
                    ext = i
                }
            } else {
                if (kurs[i] < kurs[ext]) ext = i
                else if (kurs[i] >= kurs[ext] * (1.0 + schwelle)) {
                    baissen.add(Baisse(hoch, best, ext, i))
                    start = ext
                    hausse = true
                    ext = i
                }
            }
        }
        return Phasen(baissen, haussen)
    }

    // Return per year in percent
    private fun perYear(ende: Double, anfang: Double, jahre: Double): Double = ((ende / anfang).pow(1.0 / jahre) - 1.0) * 100.0

    // Cards

    private fun cardOf(
        id: String, urteil: Urteil, art: Art, z: List<Double>, f: String, balken: List<Balken> = emptyList(),
        reihe: List<Double> = emptyList(), von: Int = 0, bis: Int = 0,
    ): Karte = Karte(id, urteil, art, z.map { roundValue(it) }, f, balken.map { it.copy(w = roundValue(it.w)) }, reihe.map { roundValue(it, 1) }, von, bis)

    // One-way street card from the daily series of the index (days since 1970, closing prices); the app computes it itself on opening,
    // because the file contains no annual returns of an index
    fun oneWayHorizonCard(tage: LongArray, kurs: DoubleArray): Karte? {
        if (tage.size != kurs.size || kurs.size < 1000) return null
        return oneWayCard(tage, kurs, Kursmuster.calendarYearReturns(Kursmuster.monthEndValues(tage, kurs)))
    }

    private fun oneWayCard(tage: LongArray, kurs: DoubleArray, jahre: List<Pair<Int, Double>>): Karte? {
        if (jahre.size < 20) return null
        // Lowest level during the year against the highest close up to then, starting with the previous year's close
        val tiefe = HashMap<Int, Double>()
        var jahr = Int.MIN_VALUE
        var spitze = 0.0
        for (i in tage.indices) {
            val y = dateOf(tage[i]).year
            if (y != jahr) { jahr = y; spitze = if (i > 0) kurs[i - 1] else kurs[i] }
            if (kurs[i] > spitze) spitze = kurs[i]
            val d = kurs[i] / spitze - 1.0
            if (d < (tiefe[y] ?: 0.0)) tiefe[y] = d
        }
        val renditen = jahre.map { it.second }
        val verlust = renditen.count { it < 0.0 }
        val mit10 = jahre.count { (tiefe[it.first] ?: 0.0) <= -0.10 }
        val teil = verlust.toDouble() / jahre.size
        val urteil = if (teil >= 0.2) Urteil.STIMMT else if (teil >= 0.1) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "EINBAHN", urteil, Art.PUNKTE, listOf(verlust.toDouble(), jahre.size.toDouble(), mit10.toDouble(), renditen.min(), renditen.max()),
            "n0,n0,n0,s0,s0", reihe = renditen.map { if (it < 0.0) minOf(it, -0.1) else it }, von = jahre.first().first, bis = jahre.last().first,
        )
    }

    private fun timeHealsCard(enden: List<Pair<Int, Double>>): Karte? {
        val v = enden.map { it.second }
        val horizonte = listOf(1, 5, 10, 20)
        if (v.size < 12 * 20 + 12) return null
        val anteile = horizonte.map { h ->
            val w = (0 until v.size - 12 * h).map { v[it + 12 * h] / v[it] - 1.0 }
            shareOf(w) { it < 0.0 }
        }
        val urteil = if (anteile[2] <= anteile[0] / 2) Urteil.STIMMT else if (anteile[2] < anteile[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "ZEITHEILT", urteil, Art.ANTEIL, anteile, "p0,p0,p0,p0",
            horizonte.indices.map { Balken("b$it", anteile[it], "p0", "down") }, von = enden.first().first / 12, bis = enden.last().first / 12,
        )
    }

    private fun timeOf(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        if (n < 1000) return null
        val r = DoubleArray(n - 1) { kurs[it + 1] / kurs[it] - 1.0 }
        val jahre = (tage[n - 1] - tage[0]) / 365.25
        val ordnung = r.indices.sortedBy { r[it] }
        fun yieldOf(ohne: Set<Int>): Double {
            var f = 1.0
            for (i in r.indices) if (i !in ohne) f *= 1.0 + r[i]
            return (f.pow(1.0 / jahre) - 1.0) * 100.0
        }
        val beste10 = ordnung.takeLast(10)
        val halten = yieldOf(emptySet())
        val ohne10 = yieldOf(beste10.toSet())
        val ohne30 = yieldOf(ordnung.takeLast(30).toSet())
        val ohneSchlechte = yieldOf(ordnung.take(10).toSet())
        // Best days whose previous day was in a phase more than 20 % below the high
        val sp = topDailyMovers(kurs)
        val inBaisse = beste10.count { kurs[it] / sp[it] - 1.0 <= -0.2 }
        val urteil = if (halten - ohne10 >= 0.5) Urteil.STIMMT else Urteil.HAENGT_AB
        return cardOf(
            "ZEIT", urteil, Art.RENDITE, listOf(halten, ohne10, ohne30, ohneSchlechte, inBaisse.toDouble(), jahre), "s1,s1,s1,s1,n0,n0",
            listOf(Balken("b0", halten), Balken("b1", ohne10), Balken("b2", ohne30), Balken("b3", ohneSchlechte)),
            von = dateOf(tage[0]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Mean return of a calendar month against the average of the other months; richtung 1: the month should be stronger,
    // -1: weaker
    private fun monthCard(id: String, monat: Int, richtung: Int, monate: List<Pair<Int, Double>>): Karte? {
        val dieser = monate.filter { it.first % 12 == monat }.map { it.second }
        val rest = monate.filter { it.first % 12 != monat }.map { it.second }
        if (dieser.size < 20 || rest.isEmpty()) return null
        val m = meanOf(dieser)
        val rm = meanOf(rest)
        val urteil = verdictFromT(richtung * tStatisticOneSample(dieser, rm))
        return cardOf(
            id, urteil, Art.RENDITE, listOf(m, shareOf(dieser) { it > 0.0 }, dieser.size.toDouble(), rm), "s1,p0,n0,s1",
            listOf(Balken("b0", m), Balken("b1", rm)), von = monate.first().first / 12, bis = monate.last().first / 12,
        )
    }

    private fun widgetBarometerKey(enden: List<Pair<Int, Double>>): Karte? {
        val kurs = enden.toMap()
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for ((m, dezember) in enden) {
            if (m % 12 != 11) continue
            val jan = kurs[m + 1] ?: continue
            val dez = kurs[m + 12] ?: continue
            val rest = (dez / jan - 1.0) * 100.0
            if (jan / dezember > 1.0) hoch.add(rest) else tief.add(rest)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        val urteil = verdictFromT(tStatisticTwoSample(hoch, tief))
        return cardOf(
            "BAROMETER", urteil, Art.RENDITE,
            listOf(meanOf(hoch), shareOf(hoch) { it > 0.0 }, hoch.size.toDouble(), meanOf(tief), shareOf(tief) { it > 0.0 }, tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", meanOf(hoch)), Balken("b1", meanOf(tief))),
            von = enden.first().first / 12 + 1, bis = enden.last().first / 12,
        )
    }

    // Last five trading days of December and first two of January against an arbitrary window of seven trading days
    private fun santaRallyCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        if (n < 1000) return null
        val dez = HashMap<Int, MutableList<Int>>()
        val jan = HashMap<Int, MutableList<Int>>()
        for (i in tage.indices) {
            val d = dateOf(tage[i])
            if (d.monthValue == 12) dez.getOrPut(d.year) { ArrayList() }.add(i)
            else if (d.monthValue == 1) jan.getOrPut(d.year) { ArrayList() }.add(i)
        }
        val santa = ArrayList<Double>()
        for (y in dez.keys.sorted()) {
            val d = dez[y] ?: continue
            val j = jan[y + 1] ?: continue
            if (d.size < 6 || j.size < 2) continue
            santa.add((kurs[j[1]] / kurs[d[d.size - 6]] - 1.0) * 100.0)
        }
        if (santa.size < 20) return null
        val fenster = (0 until n - 7).map { (kurs[it + 7] / kurs[it] - 1.0) * 100.0 }
        val tm = meanOf(fenster)
        val urteil = verdictFromT(tStatisticOneSample(santa, tm))
        return cardOf(
            "SANTA", urteil, Art.RENDITE,
            listOf(meanOf(santa), shareOf(santa) { it > 0.0 }, santa.size.toDouble(), tm, shareOf(fenster) { it > 0.0 }), "s1,p0,n0,s1,p0",
            listOf(Balken("b0", meanOf(santa)), Balken("b1", tm)), von = dez.keys.min(), bis = dez.keys.max() + 1,
        )
    }

    // Monday against the other weekdays, until 1989 and since 1990 (from 1953, since the exchange closes on Saturdays)
    private fun mondayOf(tage: LongArray, kurs: DoubleArray): Karte? {
        val frueh = ArrayList<Double>()
        val fruehRest = ArrayList<Double>()
        val spaet = ArrayList<Double>()
        val spaetRest = ArrayList<Double>()
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d = dateOf(tage[i])
            val w = d.dayOfWeek.value
            if (w > 5) continue
            val r = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            val alt = d.year < 1990
            if (w == 1) (if (alt) frueh else spaet).add(r) else (if (alt) fruehRest else spaetRest).add(r)
        }
        if (frueh.size < 200 || spaet.size < 200) return null
        val tF = tStatisticOneSample(frueh, meanOf(fruehRest))
        val tS = tStatisticOneSample(spaet, meanOf(spaetRest))
        val urteil = if (tF <= -2.0 && tS <= -2.0) Urteil.STIMMT else if (tF > -1.0 && tS > -1.0) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return cardOf(
            "MONTAG", urteil, Art.RENDITE,
            listOf(meanOf(frueh), meanOf(fruehRest), meanOf(spaet), meanOf(spaetRest), frueh.size.toDouble(), spaet.size.toDouble()), "s2,s2,s2,s2,n0,n0",
            listOf(Balken("b0", meanOf(frueh), "s2"), Balken("b1", meanOf(fruehRest), "s2"), Balken("b2", meanOf(spaet), "s2"), Balken("b3", meanOf(spaetRest), "s2")),
            von = 1953, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Year 1 to 4 after a US election; year 3 (the year before the next election) against all others
    private fun presidentCycleCard(jahre: List<Pair<Int, Double>>): Karte? {
        if (jahre.size < 40) return null
        val je = (1..4).map { z -> jahre.filter { Kursmuster.cycleYear(it.first) == z }.map { it.second } }
        if (je.any { it.size < 5 }) return null
        val rest = je[0] + je[1] + je[3]
        val mittelwerte = je.map { meanOf(it) }
        val urteil = if (mittelwerte[2] < mittelwerte.max()) Urteil.STIMMT_NICHT else verdictFromT(tStatisticTwoSample(je[2], rest))
        return cardOf(
            "PRAESI", urteil, Art.RENDITE,
            mittelwerte + listOf(je[2].count { it > 0.0 }.toDouble(), je[2].size.toDouble(), meanOf(rest)), "s1,s1,s1,s1,n0,n0,s1",
            mittelwerte.indices.map { Balken("b$it", mittelwerte[it]) }, von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Mean and share of the twelve-month returns over all days
    internal class Alle(val mittel: Double, val plus: Double)

    internal fun everyTwelveMonths(tage: LongArray, kurs: DoubleArray): Alle {
        val w = kurs.indices.mapNotNull { forwardReturn(tage, kurs, it, 365) }
        return Alle(meanOf(w), shareOf(w) { it > 0.0 })
    }

    // From the start of the year wait for a drawdown of 10 % below the high (at most one year, the money earns no interest)
    // versus buying immediately, each valued five years after the start
    private fun buyTheDipCard(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val sp = topDailyMovers(kurs)
        val sofort = ArrayList<Double>()
        val warten = ArrayList<Double>()
        var kam = 0
        var gewinnt = 0
        var jahr = dateOf(tage[0]).year + 1
        while (true) {
            val i0 = firstIndexFrom(tage, LocalDate.of(jahr, 1, 1).toEpochDay())
            if (i0 >= n) break
            val ende = firstIndexFrom(tage, tage[i0] + 5 * 365)
            if (ende >= n) break
            val grenze = tage[i0] + 365
            var kauf = -1
            var i = i0
            while (i < n && tage[i] <= grenze) {
                if (kurs[i] <= 0.9 * sp[i]) { kauf = i; break }
                i++
            }
            if (kauf >= 0) kam++ else kauf = firstIndexFrom(tage, grenze)
            val s = (kurs[ende] / kurs[i0] - 1.0) * 100.0
            val w = (kurs[ende] / kurs[kauf] - 1.0) * 100.0
            sofort.add(s)
            warten.add(w)
            if (w > s) gewinnt++
            jahr++
        }
        if (sofort.size < 20) return null
        // Twelve months after the first close 10 % below the high (re-armed only after a new high)
        val nachRueckgang = ArrayList<Double>()
        var scharf = true
        for (i in 1 until n) {
            if (kurs[i] >= sp[i]) scharf = true
            else if (scharf && kurs[i] <= 0.9 * sp[i]) {
                scharf = false
                forwardReturn(tage, kurs, i, 365)?.let { nachRueckgang.add(it) }
            }
        }
        val anteilGewinnt = gewinnt.toDouble() / sofort.size
        val urteil = if (anteilGewinnt >= 0.6) Urteil.STIMMT else if (anteilGewinnt <= 0.4) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return cardOf(
            "DIP", urteil, Art.RENDITE,
            listOf(
                gewinnt.toDouble(), sofort.size.toDouble(), meanOf(sofort), meanOf(warten), kam.toDouble(), meanOf(nachRueckgang),
                shareOf(nachRueckgang) { it > 0.0 }, alle.mittel, nachRueckgang.size.toDouble(),
            ),
            "n0,n0,s1,s1,n0,s1,p0,s1,n0", listOf(Balken("b0", meanOf(sofort)), Balken("b1", meanOf(warten))),
            von = dateOf(tage[0]).year + 1, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Buying in a 20 % drawdown versus buying after the trend reversal (20 % above the low), each twelve months after
    private fun fallingKnifeCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val baissen = phasesOf(kurs).baissen
        if (baissen.size < 5) return null
        val a = baissen.mapNotNull { forwardReturn(tage, kurs, it.bestaetigt, 365) }
        val b = baissen.mapNotNull { forwardReturn(tage, kurs, it.wende, 365) }
        if (a.size < 5 || b.size < 5) return null
        val weiter = meanOf(baissen.map { (kurs[it.tief] / kurs[it.bestaetigt] - 1.0) * 100.0 })
        val ma = meanOf(a)
        val mb = meanOf(b)
        val urteil = if (mb - ma >= 3.0 && weiter <= -10.0) Urteil.STIMMT else if (ma >= mb) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return cardOf(
            "MESSER", urteil, Art.RENDITE, listOf(ma, shareOf(a) { it > 0.0 }, mb, shareOf(b) { it > 0.0 }, weiter, baissen.size.toDouble()), "s1,p0,s1,p0,s0,n0",
            listOf(Balken("b0", ma), Balken("b1", mb)), von = dateOf(tage[baissen.first().hoch]).year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Entry at the first close from the day of the event; return after 1, 3, 6 and 12 months
    private fun cannonsCard(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val tageDazu = listOf(30, 91, 182, 365)
        val einstiege = KANONEN_TAGE.map { firstIndexFrom(tage, it.toEpochDay()) }.filter { it > 0 && it < kurs.size }
        val je = tageDazu.map { d -> einstiege.mapNotNull { forwardReturn(tage, kurs, it, d) } }
        if (je.any { it.size < 5 }) return null
        val m = je.map { meanOf(it) }
        val plus12 = shareOf(je[3]) { it > 0.0 }
        val urteil = if (plus12 >= 70.0 && m[3] > alle.mittel) Urteil.STIMMT else if (m[3] > 0.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "KANONEN", urteil, Art.RENDITE, m + listOf(plus12, je[3].size.toDouble(), alle.mittel, einstiege.size.toDouble()), "s1,s1,s1,s1,p0,n0,s1,n0",
            m.indices.map { Balken("b$it", m[it]) }, von = KANONEN_TAGE.first().year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Twelve months after a close at a record high against twelve months after an arbitrary day
    private fun recordHighCard(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val sp = topDailyMovers(kurs)
        val nach = ArrayList<Double>()
        var tageHoch = 0
        for (i in 1 until kurs.size) {
            if (kurs[i] < sp[i]) continue
            tageHoch++
            forwardReturn(tage, kurs, i, 365)?.let { nach.add(it) }
        }
        if (nach.size < 100) return null
        val m = meanOf(nach)
        val urteil = if (m >= alle.mittel - 1.0) Urteil.STIMMT_NICHT else if (m < alle.mittel - 3.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return cardOf(
            "ATH", urteil, Art.RENDITE, listOf(m, shareOf(nach) { it > 0.0 }, alle.mittel, alle.plus, tageHoch.toDouble()), "s1,p0,s1,p0,n0",
            listOf(Balken("b0", m), Balken("b1", alle.mittel)), von = dateOf(tage[0]).year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Result of a trading rule versus holding over the same period: return per year and largest drawdown in percent,
    // switches per year, first year
    internal class Lauf(val rendite: Double, val rueckgang: Double, val wechsel: Double, val halten: Double, val haltenRueckgang: Double, val ab: Int)

    // Invested only if the close is above the mean of the last `fenster` closing prices (signal from the previous day), otherwise cash without interest
    internal fun trend(tage: LongArray, kurs: DoubleArray, fenster: Int = 200): Lauf? {
        val n = kurs.size
        if (n < fenster + 250) return null
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        val start = fenster - 1
        var drin = false
        var wechsel = 0
        var f = 1.0
        val verlauf = DoubleArray(n - start)
        verlauf[0] = 1.0
        for (i in start until n - 1) {
            val mittelwert = (summe[i + 1] - summe[i + 1 - fenster]) / fenster
            val signal = kurs[i] > mittelwert
            if (signal != drin) { wechsel++; drin = signal }
            if (drin) f *= kurs[i + 1] / kurs[i]
            verlauf[i - start + 1] = f
        }
        val jahre = (tage[n - 1] - tage[start]) / 365.25
        return Lauf(
            perYear(f, 1.0, jahre), largestDrawdown(verlauf), wechsel / jahre, perYear(kurs[n - 1], kurs[start], jahre),
            largestDrawdown(kurs.copyOfRange(start, n)), dateOf(tage[start]).year,
        )
    }

    // Sell when the close is `abstand` below the highest close since entry, re-enter when it is `abstand`
    // above the lowest close since then; in between cash without interest
    internal fun suggestedStop(tage: LongArray, kurs: DoubleArray, abstand: Double = 0.10): Lauf? {
        val n = kurs.size
        if (n < 500) return null
        var drin = true
        var spitze = kurs[0]
        var tief = 0.0
        var wechsel = 0
        var f = 1.0
        val verlauf = DoubleArray(n)
        verlauf[0] = 1.0
        for (i in 1 until n) {
            if (drin) {
                f *= kurs[i] / kurs[i - 1]
                if (kurs[i] > spitze) spitze = kurs[i]
                if (kurs[i] <= spitze * (1.0 - abstand)) { drin = false; tief = kurs[i]; wechsel++ }
            } else {
                if (kurs[i] < tief) tief = kurs[i]
                if (kurs[i] >= tief * (1.0 + abstand)) { drin = true; spitze = kurs[i]; wechsel++ }
            }
            verlauf[i] = f
        }
        val jahre = (tage[n - 1] - tage[0]) / 365.25
        return Lauf(perYear(f, 1.0, jahre), largestDrawdown(verlauf), wechsel / jahre, perYear(kurs[n - 1], kurs[0], jahre), largestDrawdown(kurs), dateOf(tage[0]).year)
    }

    // Verdict on a trading rule: true if it earns at least as much as holding and keeps the drawdown smaller,
    // it depends if it only lowers the drawdown significantly (by a third)
    internal fun verdictByRule(l: Lauf): Urteil = when {
        l.rendite >= l.halten && l.rueckgang > l.haltenRueckgang -> Urteil.STIMMT
        abs(l.rueckgang) <= 0.7 * abs(l.haltenRueckgang) -> Urteil.HAENGT_AB
        else -> Urteil.STIMMT_NICHT
    }

    private fun ruleCard(id: String, l: Lauf, bis: Int, wechselFormat: String = "n0"): Karte = cardOf(
        id, verdictByRule(l), Art.RENDITE, listOf(l.rendite, l.halten, l.rueckgang, l.haltenRueckgang, l.wechsel, l.ab.toDouble()), "s1,s1,s0,s0,$wechselFormat,y",
        listOf(Balken("b0", l.rendite), Balken("b1", l.halten)), von = l.ab, bis = bis,
    )

    // Return per year after costs with `wechsel` round trips per year
    fun afterCosts(rendite: Double, kostenProzent: Double, wechsel: Int): Double = ((1.0 + rendite / 100.0) * (1.0 - kostenProzent / 100.0).pow(wechsel) - 1.0) * 100.0

    private fun whipsawCard(tage: LongArray, kurs: DoubleArray): Karte {
        val n = kurs.size
        val rendite = perYear(kurs[n - 1], kurs[0], (tage[n - 1] - tage[0]) / 365.25)
        val m = MarktSchlagen
        val rest = afterCosts(rendite, WECHSEL_KOSTEN, WECHSEL_ZAHL)
        val urteil = if (m.HAUSHALTE_VIEL.wert <= m.HAUSHALTE_MARKT.wert - 2.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return cardOf(
            "HINHER", urteil, Art.ANTEIL,
            listOf(rendite, WECHSEL_KOSTEN, WECHSEL_ZAHL.toDouble(), rest, m.HAUSHALTE_MARKT.wert, m.HAUSHALTE_SCHNITT.wert, m.HAUSHALTE_VIEL.wert), "s1,p2,n0,s1,p1,p1,p1",
            listOf(Balken("b0", m.HAUSHALTE_MARKT.wert, "p1", "bezug"), Balken("b1", m.HAUSHALTE_SCHNITT.wert, "p1", "neutral"), Balken("b2", m.HAUSHALTE_VIEL.wert, "p1", "down")),
            von = dateOf(tage[0]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    private fun bullMarketCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val p = phasesOf(kurs)
        // The first bull market starts with the series, not at a low
        val haussen = p.haussen.drop(1)
        if (haussen.size < 3 || p.baissen.size < 3) return null
        val hJahre = meanOf(haussen.map { (tage[it.hoch] - tage[it.start]) / 365.25 })
        val hGewinn = meanOf(haussen.map { (kurs[it.hoch] / kurs[it.start] - 1.0) * 100.0 })
        val bMonate = meanOf(p.baissen.map { (tage[it.tief] - tage[it.hoch]) / 30.44 })
        val bVerlust = meanOf(p.baissen.map { (kurs[it.tief] / kurs[it.hoch] - 1.0) * 100.0 })
        // Pace per month in log percent
        val tempoHausse = ln(1.0 + hGewinn / 100.0) / (hJahre * 12.0)
        val tempoBaisse = abs(ln(1.0 + bVerlust / 100.0)) / bMonate
        val urteil = if (tempoBaisse >= 1.5 * tempoHausse) Urteil.STIMMT else if (tempoBaisse > tempoHausse) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "HAUSSE", urteil, Art.RENDITE, listOf(hJahre, hGewinn, bMonate, bVerlust, p.baissen.size.toDouble(), haussen.size.toDouble()), "n1,s0,n0,s0,n0,n0",
            listOf(Balken("b0", hGewinn, "s0"), Balken("b1", bVerlust, "s0")), von = dateOf(tage[0]).year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Following year after an up year versus after a down year
    private fun januaryBarometerCard(jahre: List<Pair<Int, Double>>): Karte? {
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for (i in 1 until jahre.size) {
            if (jahre[i].first != jahre[i - 1].first + 1) continue
            if (jahre[i - 1].second > 0.0) hoch.add(jahre[i].second) else tief.add(jahre[i].second)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        val urteil = verdictFromT(tStatisticTwoSample(hoch, tief))
        return cardOf(
            "NAEHRT", urteil, Art.RENDITE,
            listOf(meanOf(hoch), shareOf(hoch) { it > 0.0 }, hoch.size.toDouble(), meanOf(tief), shareOf(tief) { it > 0.0 }, tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", meanOf(hoch)), Balken("b1", meanOf(tief))),
            von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // ------------------------------------------------------------------------------------------------------------------
    // More wisdoms and rules of thumb (0.81), same definitions as tools/daten/weisheiten.py

    internal fun monthOfMonthIndex(tag: Long): Int {
        val d = dateOf(tag)
        return d.year * 12 + d.monthValue - 1
    }

    internal fun median(x: List<Double>): Double {
        if (x.isEmpty()) return 0.0
        val s = x.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    // t value of two means from periods that overlap k-fold (effective number: n / k)
    internal fun tStatisticOverlapAdjusted(a: List<Double>, b: List<Double>, k: Int): Double = tStatisticTwoSample(a, b) / sqrt(k.toDouble())

    private fun lastPerMonth(z: Zeitreihe): Map<Int, Double> {
        val m = LinkedHashMap<Int, Double>()
        for (i in z.tage.indices) m[monthOfMonthIndex(z.tage[i])] = z.werte[i]
        return m
    }

    private fun openOnes(id: String): Karte = Karte(id, Urteil.OFFEN, Art.KEINE, emptyList(), "")

    private fun positiveShare(x: List<Double>): Double = shareOf(x) { it > 0.0 }

    private fun turnOfMonthCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val mon = IntArray(n) { monthOfMonthIndex(tage[it]) }
        val innen = ArrayList<Double>()
        val aussen = ArrayList<Double>()
        var zaehl = 0
        var fenster = 0
        for (i in 0 until n) {
            zaehl = if (i == 0 || mon[i] != mon[i - 1]) 1 else zaehl + 1
            if (i == 0) continue
            val x = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            val letzter = i + 1 < n && mon[i + 1] != mon[i]
            if (letzter) fenster++
            (if (zaehl <= 3 || letzter) innen else aussen).add(x)
        }
        if (innen.size < 100 || aussen.size < 100) return null
        return cardOf(
            "MONATSWECHSEL", verdictFromT(tStatisticTwoSample(innen, aussen)), Art.RENDITE, listOf(meanOf(innen), meanOf(aussen), fenster.toDouble(), positiveShare(innen), positiveShare(aussen)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", meanOf(innen), "s2"), Balken("b1", meanOf(aussen), "s2")), von = dateOf(tage[1]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Day before a market holiday (exactly one weekday is dropped) against all other days from 1953
    private fun isHoliday(tage: LongArray, kurs: DoubleArray): Karte? {
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        val vor = ArrayList<Double>()
        val rest = ArrayList<Double>()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d0 = dateOf(tage[i])
            if (d0.dayOfWeek.value > 5) continue
            var hol = false
            if (i + 1 < kurs.size) {
                var fehlend = 0
                for (x in 1 until (tage[i + 1] - tage[i]).toInt()) if (d0.plusDays(x.toLong()).dayOfWeek.value <= 5) fehlend++
                hol = fehlend == 1
            }
            (if (hol) vor else rest).add((kurs[i] / kurs[i - 1] - 1.0) * 100.0)
        }
        if (vor.size < 100) return null
        return cardOf(
            "FEIERTAG", verdictFromT(tStatisticTwoSample(vor, rest)), Art.RENDITE, listOf(meanOf(vor), meanOf(rest), vor.size.toDouble(), positiveShare(vor), positiveShare(rest)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", meanOf(vor), "s2"), Balken("b1", meanOf(rest), "s2")), von = 1953, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    private fun fridayThirteenthCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        val f13 = ArrayList<Double>()
        val rest = ArrayList<Double>()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d0 = dateOf(tage[i])
            if (d0.dayOfWeek.value != 5) continue
            (if (d0.dayOfMonth == 13) f13 else rest).add((kurs[i] / kurs[i - 1] - 1.0) * 100.0)
        }
        if (f13.size < 50) return null
        return cardOf(
            "FREITAG13", verdictFromT(-tStatisticTwoSample(f13, rest)), Art.RENDITE, listOf(meanOf(f13), meanOf(rest), f13.size.toDouble(), positiveShare(f13), positiveShare(rest)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", meanOf(f13), "s2"), Balken("b1", meanOf(rest), "s2")), von = 1953, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Midterm election year (year 2 of the cycle) against the other years, plus the twelve months from the end of October of the midterm year
    private fun midtermCard(jahre: List<Pair<Int, Double>>, enden: List<Pair<Int, Double>>, alle: Alle): Karte? {
        val je = listOf(2, 1, 3, 4).map { z -> jahre.filter { Kursmuster.cycleYear(it.first) == z }.map { it.second } }
        val mid = je[0]
        val rest = je[1] + je[2] + je[3]
        if (mid.size < 10) return null
        val kurs = enden.toMap()
        val nach = ArrayList<Double>()
        for ((y, _) in jahre) {
            if (Kursmuster.cycleYear(y) != 2) continue
            val a = kurs[y * 12 + 9]
            val b = kurs[y * 12 + 21]
            if (a != null && b != null) nach.add((b / a - 1.0) * 100.0)
        }
        if (nach.size < 10) return null
        val urteil = if (meanOf(mid) >= meanOf(rest)) Urteil.STIMMT_NICHT else verdictFromT(-tStatisticTwoSample(mid, rest))
        return cardOf(
            "MIDTERM", urteil, Art.RENDITE,
            listOf(meanOf(mid), positiveShare(mid), mid.size.toDouble(), meanOf(rest), meanOf(nach), positiveShare(nach), nach.size.toDouble(), alle.mittel), "s1,p0,n0,s1,s1,p0,n0,s1",
            listOf(Balken("b0", meanOf(mid)), Balken("b1", meanOf(rest)), Balken("b2", meanOf(nach)), Balken("b3", alle.mittel)), von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Rest of the year after a gain or loss over the first `n` trading days
    private fun firstDayStats(tage: LongArray, kurs: DoubleArray, id: String, n: Int): Karte? {
        val erste = HashMap<Int, Int>()
        val letzte = HashMap<Int, Int>()
        for (i in tage.indices) {
            val y = dateOf(tage[i]).year
            if (y !in erste) erste[y] = i
            letzte[y] = i
        }
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for (y in erste.keys.sorted()) {
            val f = erste.getValue(y)
            if (f == 0 || (y + 1) !in erste) continue
            val e = f + n - 1
            val ende = letzte.getValue(y)
            if (e >= ende) continue
            val sig = kurs[e] / kurs[f - 1] - 1.0
            val rest = (kurs[ende] / kurs[e] - 1.0) * 100.0
            (if (sig > 0.0) hoch else tief).add(rest)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        return cardOf(
            id, verdictFromT(tStatisticTwoSample(hoch, tief)), Art.RENDITE, listOf(meanOf(hoch), positiveShare(hoch), hoch.size.toDouble(), meanOf(tief), positiveShare(tief), tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", meanOf(hoch)), Balken("b1", meanOf(tief))),
            von = erste.keys.min() + 1, bis = erste.keys.filter { (it + 1) in erste }.max(),
        )
    }

    private fun thirdFriday(jahr: Int, monat: Int): LocalDate {
        val d1 = LocalDate.of(jahr, monat, 1)
        val bis = (((4 - (d1.dayOfWeek.value - 1)) % 7) + 7) % 7
        return d1.plusDays((bis + 14).toLong())
    }

    // Major expiration day (third Friday in March, June, September, December) from 1990: size of the daily return against the other days
    private fun witchingCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val start = LocalDate.of(1990, 1, 1).toEpochDay()
        val menge = HashSet<Int>()
        for (jahr in 1990..dateOf(tage[n - 1]).year) for (monat in listOf(3, 6, 9, 12)) {
            val tag = thirdFriday(jahr, monat).toEpochDay()
            if (tag > tage[n - 1]) continue
            val i = firstIndexFrom(tage, tag)
            menge.add(if (i < n && tage[i] == tag) i else i - 1)
        }
        val hex = ArrayList<Double>()
        val rest = ArrayList<Double>()
        val hexS = ArrayList<Double>()
        for (i in 1 until n) {
            if (tage[i] < start) continue
            val x = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            if (i in menge) { hex.add(abs(x)); hexS.add(x) } else rest.add(abs(x))
        }
        if (hex.size < 40) return null
        return cardOf(
            "HEXEN", verdictFromT(tStatisticTwoSample(hex, rest)), Art.RENDITE, listOf(meanOf(hex), meanOf(rest), hex.size.toDouble(), meanOf(hexS), positiveShare(hexS)),
            "p2,p2,n0,s2,p0", listOf(Balken("b0", meanOf(hex), "p2"), Balken("b1", meanOf(rest), "p2")), von = 1990, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Golden cross (50-day line crosses the 200-day line from below) and death cross (from above): twelve months after
    private fun goldenCrossCard(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        fun sma(i: Int, w: Int) = (summe[i + 1] - summe[i + 1 - w]) / w
        val gold = ArrayList<Double>()
        val tod = ArrayList<Double>()
        for (i in 200 until n) {
            val vorher = sma(i - 1, 50) - sma(i - 1, 200)
            val jetzt = sma(i, 50) - sma(i, 200)
            if (vorher <= 0.0 && jetzt > 0.0) forwardReturn(tage, kurs, i, 365)?.let { gold.add(it) }
            else if (vorher >= 0.0 && jetzt < 0.0) forwardReturn(tage, kurs, i, 365)?.let { tod.add(it) }
        }
        if (gold.size < 8 || tod.size < 8) return null
        val mg = meanOf(gold)
        val md = meanOf(tod)
        val urteil = if (mg - md >= 3.0 && mg > alle.mittel) Urteil.STIMMT else if (mg <= md) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return cardOf(
            "GOLDEN", urteil, Art.RENDITE, listOf(mg, positiveShare(gold), gold.size.toDouble(), md, positiveShare(tod), tod.size.toDouble(), alle.mittel), "s1,p0,n0,s1,p0,n0,s1",
            listOf(Balken("b0", mg), Balken("b1", md), Balken("b2", alle.mittel)), von = dateOf(tage[199]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Profit taking: after 252 trading days with at least 25 % gain, 126 trading days uninvested (no interest)
    internal fun profitTakingCard(tage: LongArray, kurs: DoubleArray, fenster: Int = 252, schwelle: Double = 0.25, pause: Int = 126): Lauf? {
        val n = kurs.size
        if (n < fenster + 250) return null
        var f = 1.0
        val verlauf = ArrayList<Double>()
        verlauf.add(1.0)
        var zaehler = 0
        var wechsel = 0
        for (i in fenster until n - 1) {
            val aus: Boolean
            if (zaehler > 0) { zaehler--; aus = true }
            else if (kurs[i] / kurs[i - fenster] - 1.0 >= schwelle) { zaehler = pause - 1; wechsel++; aus = true }
            else aus = false
            if (!aus) f *= kurs[i + 1] / kurs[i]
            verlauf.add(f)
        }
        val jahre = (tage[n - 1] - tage[fenster]) / 365.25
        return Lauf(
            perYear(f, 1.0, jahre), largestDrawdown(verlauf.toDoubleArray()), wechsel / jahre, perYear(kurs[n - 1], kurs[fenster], jahre),
            largestDrawdown(kurs.copyOfRange(fenster, n)), dateOf(tage[fenster]).year,
        )
    }

    // Crisis = opportunity: recovery after drawdowns of at least 20 % up to the old high, plus the return from the low
    private fun crisisCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val baissen = phasesOf(kurs).baissen
        if (baissen.size < 5) return null
        val fall = ArrayList<Double>()
        val erh = ArrayList<Double>()
        val plus12 = ArrayList<Double>()
        val j5 = ArrayList<Double>()
        for (b in baissen) {
            fall.add((tage[b.tief] - tage[b.hoch]) / 30.44)
            for (x in b.tief + 1 until n) if (kurs[x] >= kurs[b.hoch]) { erh.add((tage[x] - tage[b.tief]) / 365.25); break }
            forwardReturn(tage, kurs, b.tief, 365)?.let { plus12.add(it) }
            forwardReturn(tage, kurs, b.tief, 5 * 365)?.let { j5.add(((1.0 + it / 100.0).pow(1.0 / 5.0) - 1.0) * 100.0) }
        }
        if (erh.size < 5 || plus12.size < 5 || j5.isEmpty()) return null
        val p12 = positiveShare(plus12)
        val urteil = if (p12 >= 80.0) Urteil.STIMMT else if (p12 >= 60.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "KRISE", urteil, Art.ANTEIL, listOf(baissen.size.toDouble(), meanOf(fall), meanOf(erh), erh.max(), meanOf(plus12), p12, meanOf(j5)), "n0,n0,n1,n1,s0,p0,s1",
            listOf(Balken("b0", meanOf(erh), "n1", "neutral"), Balken("b1", median(erh), "n1", "neutral"), Balken("b2", erh.max(), "n1", "down")),
            von = dateOf(tage[baissen.first().hoch]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Mean reversion: following year after a year with at least 25 % gain or 15 % loss
    private fun meanReversionCard(jahre: List<Pair<Int, Double>>): Karte? {
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        val alle = ArrayList<Double>()
        for (i in 1 until jahre.size) {
            if (jahre[i].first != jahre[i - 1].first + 1) continue
            alle.add(jahre[i].second)
            if (jahre[i - 1].second >= 25.0) hoch.add(jahre[i].second)
            else if (jahre[i - 1].second <= -15.0) tief.add(jahre[i].second)
        }
        if (hoch.size < 5 || tief.size < 5) return null
        val unten = meanOf(tief) >= meanOf(alle) + 3.0
        val oben = meanOf(hoch) <= meanOf(alle) - 3.0
        val urteil = if (unten && oben) Urteil.STIMMT else if (unten || oben) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "MEANREV", urteil, Art.RENDITE,
            listOf(meanOf(hoch), positiveShare(hoch), hoch.size.toDouble(), meanOf(tief), positiveShare(tief), tief.size.toDouble(), meanOf(alle), positiveShare(alle)), "s1,p0,n0,s1,p0,n0,s1,p0",
            listOf(Balken("b0", meanOf(hoch)), Balken("b1", meanOf(tief)), Balken("b2", meanOf(alle))), von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Overheating: first close more than 15 % above the 200-day average (re-armed below 5 %), then twelve months
    private fun trendEndCard(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        var scharf = true
        val drei = ArrayList<Double>()
        val zwoelf = ArrayList<Double>()
        val rueck = ArrayList<Double>()
        for (i in 199 until n) {
            val ueber = kurs[i] / ((summe[i + 1] - summe[i - 199]) / 200.0) - 1.0
            if (ueber < 0.05) scharf = true
            else if (ueber >= 0.15 && scharf) {
                scharf = false
                val v12 = forwardReturn(tage, kurs, i, 365) ?: continue
                val e = firstIndexFrom(tage, tage[i] + 365)
                zwoelf.add(v12)
                drei.add(forwardReturn(tage, kurs, i, 91) ?: 0.0)
                var tiefster = kurs[i]
                for (j in i..e) if (kurs[j] < tiefster) tiefster = kurs[j]
                rueck.add((tiefster / kurs[i] - 1.0) * 100.0)
            }
        }
        if (zwoelf.size < 8) return null
        val m12 = meanOf(zwoelf)
        val urteil = if (m12 <= alle.mittel - 3.0) Urteil.STIMMT else if (m12 >= alle.mittel - 1.0) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return cardOf(
            "TRENDENDE", urteil, Art.RENDITE, listOf(zwoelf.size.toDouble(), meanOf(drei), m12, positiveShare(zwoelf), meanOf(rueck), alle.mittel, 15.0), "n0,s1,s1,p0,s0,s1,n0",
            listOf(Balken("b0", m12), Balken("b1", alle.mittel)), von = dateOf(tage[199]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Valuation (Shiller P/E) at the lows and highs of the bear markets against all months
    private fun pessimismCard(tage: LongArray, kurs: DoubleArray, cape: Map<Int, Double>): Karte? {
        val baissen = phasesOf(kurs).baissen
        if (baissen.size < 5) return null
        val ersterM = monthOfMonthIndex(tage[0])
        val letzterM = monthOfMonthIndex(tage[kurs.size - 1])
        val alle = cape.filter { it.key in ersterM..letzterM }.values.toList()
        val tief = baissen.mapNotNull { cape[monthOfMonthIndex(tage[it.tief])] }
        val hoch = baissen.mapNotNull { cape[monthOfMonthIndex(tage[it.hoch])] }
        if (tief.size < 5 || hoch.size < 5 || alle.isEmpty()) return null
        val ma = meanOf(alle)
        val mt = meanOf(tief)
        val unter = shareOf(tief) { it < ma }
        val urteil = if (mt <= 0.85 * ma && unter >= 70.0) Urteil.STIMMT else if (mt < ma) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "PESSIMISMUS", urteil, Art.ANTEIL, listOf(mt, meanOf(hoch), ma, tief.size.toDouble(), unter), "n0,n0,n0,n0,p0",
            listOf(Balken("b0", mt, "n0", "up"), Balken("b1", ma, "n0", "neutral"), Balken("b2", meanOf(hoch), "n0", "down")),
            von = dateOf(tage[0]).year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // The market turns before the recession ends: months between the low of the index during the recession and its end
    private fun recessionPricedCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val leads = ArrayList<Double>()
        val ups = ArrayList<Double>()
        val nach = ArrayList<Double>()
        for (q in NBER) {
            val a = firstIndexFrom(tage, LocalDate.of(q[0], q[1], 1).toEpochDay())
            val ny = if (q[3] < 12) q[2] else q[2] + 1
            val nm = if (q[3] < 12) q[3] + 1 else 1
            val e = firstIndexFrom(tage, LocalDate.of(ny, nm, 1).toEpochDay())
            if (e >= kurs.size || e - a < 2) continue
            val tief = (a until e).minByOrNull { kurs[it] }!!
            leads.add(((q[2] * 12 + q[3] - 1) - monthOfMonthIndex(tage[tief])).toDouble())
            ups.add((kurs[e - 1] / kurs[tief] - 1.0) * 100.0)
            forwardReturn(tage, kurs, e - 1, 365)?.let { nach.add(it) }
        }
        if (leads.size < 8 || nach.isEmpty()) return null
        val voraus = shareOf(leads) { it >= 1.0 }
        val md = median(leads)
        val urteil = if (voraus >= 80.0 && md >= 3.0) Urteil.STIMMT else if (voraus >= 60.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "REZVORWEG", urteil, Art.PUNKTE, listOf(leads.size.toDouble(), meanOf(leads), voraus, md, meanOf(ups), meanOf(nach)), "n0,n1,p0,n1,s0,s1",
            reihe = leads, von = NBER.first()[0], bis = NBER.last()[2],
        )
    }

    // S&P 500 twelve months after every month end (month end against month end), in the order of the months
    private fun forwardTwelveMonths(enden: List<Pair<Int, Double>>): Map<Int, Double> {
        val kurs = enden.toMap()
        val aus = LinkedHashMap<Int, Double>()
        for ((m, v) in enden) { val b = kurs[m + 12]; if (b != null) aus[m] = (b / v - 1.0) * 100.0 }
        return aus
    }

    // Inverted yield curve (10-year yield below the three-month Treasury bill, month end): recession and prices
    private fun yieldCurveSignal(enden: List<Pair<Int, Double>>, irx: Zeitreihe, tnx: Zeitreihe): Karte? {
        val ir = lastPerMonth(irx)
        val tn = lastPerMonth(tnx)
        val f12 = forwardTwelveMonths(enden)
        val inv = ArrayList<Double>()
        val sonst = ArrayList<Double>()
        val monateInv = ArrayList<Int>()
        for ((m, v) in f12) {
            val a = ir[m] ?: continue
            val b = tn[m] ?: continue
            if (b - a < 0.0) { inv.add(v); monateInv.add(m) } else sonst.add(v)
        }
        if (inv.size < 24 || sonst.size < 24) return null
        val episoden = ArrayList<Int>()
        var letzter = -100
        for (m in monateInv) { if (m - letzter > 6) episoden.add(m); letzter = m }
        val mit = episoden.count { em -> NBER.any { val p = it[0] * 12 + it[1] - 1; em < p && p <= em + 24 } }
        val ab = meanOf(episoden.map { f12.getValue(it) })
        val t = -tStatisticOverlapAdjusted(inv, sonst, 12)
        val rezOk = episoden.size >= 5 && mit.toDouble() / episoden.size >= 0.8
        val kurseOk = t >= 1.0
        val urteil = if (rezOk && kurseOk) Urteil.STIMMT else if (rezOk || kurseOk) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "ZINSKURVE", urteil, Art.RENDITE, listOf(episoden.size.toDouble(), mit.toDouble(), meanOf(inv), positiveShare(inv), meanOf(sonst), inv.size.toDouble(), ab),
            "n0,n0,s1,p0,s1,n0,s1", listOf(Balken("b0", meanOf(inv)), Balken("b1", meanOf(sonst))), von = 1962, bis = enden.last().first / 12,
        )
    }

    // Don't fight the Fed: twelve months after a falling (at least 0.5 points in six months) versus a rising interest rate level
    private fun fightTheFedCard(enden: List<Pair<Int, Double>>, irx: Zeitreihe): Karte? {
        val ir = lastPerMonth(irx)
        val f12 = forwardTwelveMonths(enden)
        val senk = ArrayList<Double>()
        val erh = ArrayList<Double>()
        for ((m, v) in f12) {
            val a = ir[m] ?: continue
            val b = ir[m - 6] ?: continue
            val d = a - b
            if (d <= -0.5) senk.add(v) else if (d >= 0.5) erh.add(v)
        }
        if (senk.size < 24 || erh.size < 24) return null
        return cardOf(
            "FED", verdictFromT(tStatisticOverlapAdjusted(senk, erh, 12)), Art.RENDITE, listOf(meanOf(senk), positiveShare(senk), senk.size.toDouble(), meanOf(erh), positiveShare(erh), erh.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", meanOf(senk)), Balken("b1", meanOf(erh))), von = 1960, bis = enden.last().first / 12,
        )
    }

    // Total return series after Shiller: price plus one twelfth of the annual dividend per month
    private fun totalReturnIndex(kurs: Map<Int, Double>, div: Map<Int, Double>): Map<Int, Double> {
        val ms = kurs.keys.sorted()
        val aus = HashMap<Int, Double>()
        if (ms.isEmpty()) return aus
        aus[ms[0]] = 1.0
        for (i in 1 until ms.size) {
            val a = ms[i - 1]
            val b = ms[i]
            if (b != a + 1) continue
            val d = div[b] ?: continue
            aus[b] = aus.getValue(a) * (kurs.getValue(b) + d / 12.0) / kurs.getValue(a)
        }
        return aus
    }

    // Return per year of the next ten years from month m in percent
    private fun tenYearsEarlier(tr: Map<Int, Double>, m: Int): Double? {
        val a = tr[m] ?: return null
        val b = tr[m + 120] ?: return null
        return ((b / a).pow(1.0 / 10.0) - 1.0) * 100.0
    }

    // Shiller P/E in five equally sized groups and the return of the following ten years
    private fun shillerCard(cape: Map<Int, Double>, tr: Map<Int, Double>): Karte? {
        val paare = ArrayList<Pair<Double, Double>>()
        for (m in cape.keys.sorted()) { val v = tenYearsEarlier(tr, m); if (v != null) paare.add(cape.getValue(m) to v) }
        if (paare.size < 600) return null
        val sortiert = paare.sortedBy { it.first }
        val n = sortiert.size
        val mw = (0 until 5).map { q -> meanOf(sortiert.subList(n * q / 5, n * (q + 1) / 5).map { it.second }) }
        val urteil = if (mw[4] <= mw[0] - 4.0) Urteil.STIMMT else if (mw[4] < mw[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "SHILLER", urteil, Art.RENDITE, mw + listOf(n.toDouble(), sortiert[n / 5].first, sortiert[n * 4 / 5].first), "s1,s1,s1,s1,s1,n0,n0,n0",
            mw.indices.map { Balken("b$it", mw[it]) }, von = cape.keys.min() / 12, bis = cape.keys.filter { tenYearsEarlier(tr, it) != null }.max() / 12 + 10,
        )
    }

    // High VIX as a buying opportunity: first close from 30 (re-armed below 25), twelve months after against every day since 1990
    private fun vixBuyCard(tage: LongArray, kurs: DoubleArray, vix: Zeitreihe, alle12: Double): Karte? {
        var scharf = true
        val drei = ArrayList<Double>()
        val zwoelf = ArrayList<Double>()
        for (j in vix.tage.indices) {
            val w = vix.werte[j]
            val t = vix.tage[j]
            if (w < 25.0) scharf = true
            else if (w >= 30.0 && scharf) {
                scharf = false
                val i = firstIndexFrom(tage, t)
                if (i >= kurs.size || tage[i] != t) continue
                val v12 = forwardReturn(tage, kurs, i, 365) ?: continue
                zwoelf.add(v12)
                drei.add(forwardReturn(tage, kurs, i, 91) ?: 0.0)
            }
        }
        if (zwoelf.size < 8) return null
        val m12 = meanOf(zwoelf)
        val p12 = positiveShare(zwoelf)
        val urteil = if (m12 >= alle12 + 3.0 && p12 >= 75.0) Urteil.STIMMT else if (m12 > alle12) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "VIXKAUF", urteil, Art.RENDITE, listOf(zwoelf.size.toDouble(), meanOf(drei), m12, p12, alle12, zwoelf.min(), 30.0), "n0,s1,s1,p0,s1,s0,n0",
            listOf(Balken("b0", m12), Balken("b1", alle12)), von = dateOf(vix.tage[0]).year, bis = dateOf(tage[kurs.size - 1]).year,
        )
    }

    // Factor premium after Fama and French (monthly values in percent): per year (monthly mean times twelve) overall, until 1999 and since 2000
    private fun factorCard(id: String, z: Zeitreihe): Karte? {
        val ms = IntArray(z.tage.size) { monthOfMonthIndex(z.tage[it]) }
        val alle = z.werte.toList()
        val frueh = alle.filterIndexed { i, _ -> ms[i] / 12 < 2000 }
        val spaet = alle.filterIndexed { i, _ -> ms[i] / 12 >= 2000 }
        if (frueh.size < 120 || spaet.size < 120) return null
        val jeJahr = java.util.TreeMap<Int, MutableList<Double>>()
        for (i in ms.indices) jeJahr.getOrPut(ms[i] / 12) { ArrayList() }.add(alle[i])
        val jahre = ArrayList<Double>()
        for ((_, w) in jeJahr) if (w.size == 12) {
            var f = 1.0
            for (x in w) f *= 1.0 + x / 100.0
            jahre.add((f - 1.0) * 100.0)
        }
        val ta = tStatisticOneSample(alle, 0.0)
        val ts = tStatisticOneSample(spaet, 0.0)
        val urteil = if (ta >= 2.0 && ts >= 1.0) Urteil.STIMMT else if (ta >= 1.0 || ts >= 1.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            id, urteil, Art.RENDITE, listOf(meanOf(alle) * 12.0, meanOf(frueh) * 12.0, meanOf(spaet) * 12.0, positiveShare(jahre), jahre.size.toDouble(), jahre.min()), "s1,s1,s1,p0,n0,s0",
            listOf(Balken("b0", meanOf(alle) * 12.0), Balken("b1", meanOf(frueh) * 12.0), Balken("b2", meanOf(spaet) * 12.0)), von = ms.first() / 12, bis = ms.last() / 12,
        )
    }

    // Super Bowl indicator: calendar year of the S&P 500 by winner (joke correlation)
    private fun superbowlCard(jahre: List<Pair<Int, Double>>): Karte? {
        val ren = jahre.toMap()
        val nfc = SUPERBOWL.filter { it.second == 1 && it.first in ren }.map { ren.getValue(it.first) }
        val afc = SUPERBOWL.filter { it.second == 0 && it.first in ren }.map { ren.getValue(it.first) }
        if (nfc.size < 10 || afc.size < 10) return null
        val dabei = SUPERBOWL.filter { it.first in ren }
        val treffer = dabei.count { (ren.getValue(it.first) > 0.0) == (it.second == 1) }
        val n = nfc.size + afc.size
        val plusJahre = dabei.count { ren.getValue(it.first) > 0.0 }
        return cardOf(
            "SUPERBOWL", verdictFromT(tStatisticTwoSample(nfc, afc)), Art.RENDITE,
            listOf(meanOf(nfc), positiveShare(nfc), nfc.size.toDouble(), meanOf(afc), positiveShare(afc), afc.size.toDouble(), 100.0 * treffer / n, 100.0 * plusJahre / n), "s1,p0,n0,s1,p0,n0,p0,p0",
            listOf(Balken("b0", meanOf(nfc)), Balken("b1", meanOf(afc))), von = SUPERBOWL.first().first, bis = dabei.maxOf { it.first },
        )
    }

    // Rule of 72: exact doubling time against 72 divided by the interest rate
    private fun rule72Card(): Karte {
        fun exactDoublingYears(r: Double) = ln(2.0) / ln(1.0 + r / 100.0)
        val fehler = (0 until 19).maxOf { i -> val r = 3.0 + 0.5 * i; abs((72.0 / r) / exactDoublingYears(r) - 1.0) * 100.0 }
        return cardOf(
            "F72", if (fehler <= 3.0) Urteil.STIMMT else Urteil.HAENGT_AB, Art.ANTEIL, listOf(exactDoublingYears(3.0), exactDoublingYears(6.0), exactDoublingYears(9.0), exactDoublingYears(12.0), fehler), "n1,n1,n1,n1,p1",
            listOf(Balken("b0", exactDoublingYears(3.0), "n1", "neutral"), Balken("b1", exactDoublingYears(6.0), "n1", "neutral"), Balken("b2", exactDoublingYears(9.0), "n1", "neutral"), Balken("b3", exactDoublingYears(12.0), "n1", "neutral")),
        )
    }

    // Gain in percent needed after a loss of `a` percent
    internal fun requiredRecoveryGain(a: Double): Double = a / (100.0 - a) * 100.0

    // Never more than 5 percent in one stock: total loss and the gain of the other positions that offsets it
    private fun recoveryGainCard(): Karte = cardOf(
        "F5PROZENT", Urteil.STIMMT, Art.ANTEIL, listOf(requiredRecoveryGain(5.0), requiredRecoveryGain(10.0), requiredRecoveryGain(25.0), requiredRecoveryGain(50.0)), "p1,p1,p1,p0",
        listOf(Balken("b0", requiredRecoveryGain(5.0), "p1", "neutral"), Balken("b1", requiredRecoveryGain(10.0), "p1", "neutral"), Balken("b2", requiredRecoveryGain(25.0), "p1", "down")),
    )

    // Emergency fund: how often the index was in the red after three and after twelve months
    private fun emergencyFundCard(enden: List<Pair<Int, Double>>): Karte? {
        val m = enden.map { it.first }
        val v = enden.map { it.second }
        fun windowOf(h: Int) = (0 until v.size - h).filter { m[it + h] - m[it] == h }.map { (v[it + h] / v[it] - 1.0) * 100.0 }
        val w12 = windowOf(12)
        val w3 = windowOf(3)
        if (w12.size < 240) return null
        val n12 = shareOf(w12) { it < 0.0 }
        val urteil = if (n12 >= 15.0) Urteil.STIMMT else if (n12 >= 8.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        val p20 = shareOf(w12) { it <= -20.0 }
        val p3 = shareOf(w3) { it < 0.0 }
        return cardOf(
            "NOTGROSCHEN", urteil, Art.ANTEIL, listOf(n12, p20, w12.min(), p3, w3.min()), "p0,p0,s0,p0,s0",
            listOf(Balken("b0", p3, "p0", "down"), Balken("b1", n12, "p0", "down"), Balken("b2", p20, "p0", "down")), von = m.first() / 12, bis = m.last() / 12,
        )
    }

    // Costs of one percent over 30 years at the return of the index
    private fun costs30YearsCard(tage: LongArray, kurs: DoubleArray): Karte {
        val n = kurs.size
        val rend = perYear(kurs[n - 1], kurs[0], (tage[n - 1] - tage[0]) / 365.25)
        fun endOf(c: Double) = 1000.0 * (1.0 + (rend - c) / 100.0).pow(30.0)
        return cardOf(
            "KOSTEN30", Urteil.STIMMT, Art.ANTEIL, listOf(rend, endOf(0.0), endOf(0.2), endOf(1.0), endOf(2.0), (1.0 - endOf(1.0) / endOf(0.0)) * 100.0), "p1,n0,n0,n0,n0,p0",
            listOf(Balken("b0", endOf(0.0), "n0", "neutral"), Balken("b1", endOf(0.2), "n0", "neutral"), Balken("b2", endOf(1.0), "n0", "down"), Balken("b3", endOf(2.0), "n0", "down")),
            von = dateOf(tage[0]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Savings plan versus lump sum: twelve monthly installments against everything at once, each valued 36 months after the start
    private fun savingsPlanResult(enden: List<Pair<Int, Double>>): Karte? {
        val m = enden.map { it.first }
        val v = enden.map { it.second }
        val ein = ArrayList<Double>()
        val spar = ArrayList<Double>()
        for (s in 0 until v.size - 36) {
            if (m[s + 36] - m[s] != 36) continue
            val ende = v[s + 36]
            ein.add((ende / v[s] - 1.0) * 100.0)
            spar.add(((0 until 12).sumOf { ende / v[s + it] } / 12.0 - 1.0) * 100.0)
        }
        if (ein.size < 240) return null
        val vorn = (ein.indices.count { ein[it] > spar[it] }) * 100.0 / ein.size
        val urteil = if (vorn >= 60.0) Urteil.STIMMT_NICHT else if (vorn <= 40.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return cardOf(
            "SPARPLAN", urteil, Art.RENDITE, listOf(vorn, meanOf(ein), meanOf(spar), ein.min(), spar.min(), ein.size.toDouble()), "p0,s1,s1,s0,s0,n0",
            listOf(Balken("b0", meanOf(ein)), Balken("b1", meanOf(spar))), von = m.first() / 12, bis = m.last() / 12,
        )
    }

    // Probability that in n trials with loss probability q at least one streak of k losses occurs
    internal fun streakProbability(n: Int, q: Double, k: Int): Double {
        var z = DoubleArray(k)
        z[0] = 1.0
        var ende = 0.0
        repeat(n) {
            val neu = DoubleArray(k)
            for (s in 0 until k) {
                val p = z[s]
                if (p == 0.0) continue
                neu[0] += p * (1.0 - q)
                if (s + 1 >= k) ende += p * q else neu[s + 1] += p * q
            }
            z = neu
        }
        return ende
    }

    // 1 percent rule: remaining portfolio after ten losses in a row, typical longest losing streak at 100 trades and a 50 % hit rate
    private fun onePercentRiskCard(): Karte {
        fun rest(a: Double) = (1.0 - a / 100.0).pow(10.0) * 100.0
        val typ = (1 until 40).filter { streakProbability(100, 0.5, it) >= 0.5 }.max()
        return cardOf(
            "RISIKO1", Urteil.STIMMT, Art.ANTEIL, listOf(rest(1.0), rest(2.0), rest(5.0), typ.toDouble(), streakProbability(100, 0.5, 10) * 100.0), "p1,p1,p1,n0,p0",
            listOf(Balken("b0", rest(1.0), "p1", "up"), Balken("b1", rest(2.0), "p1", "neutral"), Balken("b2", rest(5.0), "p1", "down")),
        )
    }

    // A loss of 50 % needs a gain of 100 %; the largest drawdown of the index and the time to the old high
    private fun halvingLossCard(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        var sp = kurs[0]
        var spi = 0
        var best = 0.0
        var bp = 0
        var bt = 0
        for (i in 0 until n) {
            if (kurs[i] > sp) { sp = kurs[i]; spi = i }
            val d = kurs[i] / sp - 1.0
            if (d < best) { best = d; bp = spi; bt = i }
        }
        val j = (bt + 1 until n).firstOrNull { kurs[it] >= kurs[bp] } ?: return null
        return cardOf(
            "VERLUST50", Urteil.STIMMT, Art.ANTEIL,
            listOf(requiredRecoveryGain(10.0), requiredRecoveryGain(25.0), requiredRecoveryGain(50.0), requiredRecoveryGain(75.0), best * 100.0, (tage[j] - tage[bp]) / 365.25, dateOf(tage[bp]).year.toDouble()),
            "p0,p0,p0,p0,s0,n0,y",
            listOf(
                Balken("b0", requiredRecoveryGain(10.0), "p0", "neutral"), Balken("b1", requiredRecoveryGain(25.0), "p0", "neutral"),
                Balken("b2", requiredRecoveryGain(50.0), "p0", "down"), Balken("b3", requiredRecoveryGain(75.0), "p0", "down"),
            ),
            von = dateOf(tage[0]).year, bis = dateOf(tage[n - 1]).year,
        )
    }

    // Rule of 20: P/E plus inflation up to 20 versus above, return of the following ten years
    private fun rule20(tr: Map<Int, Double>, kurs: Map<Int, Double>, gewinn: Map<Int, Double>, cpi: Map<Int, Double>): Karte? {
        val unten = ArrayList<Double>()
        val oben = ArrayList<Double>()
        var letzter = 0
        for (m in kurs.keys.sorted()) {
            val v = tenYearsEarlier(tr, m) ?: continue
            val g = gewinn[m] ?: continue
            val c = cpi[m] ?: continue
            val c0 = cpi[m - 12] ?: continue
            if (g <= 0.0) continue
            val x = kurs.getValue(m) / g + (c / c0 - 1.0) * 100.0
            (if (x <= 20.0) unten else oben).add(v)
            letzter = m
        }
        if (unten.size < 120 || oben.size < 120) return null
        return cardOf(
            "RULE20", verdictFromT(tStatisticOverlapAdjusted(unten, oben, 120)), Art.RENDITE, listOf(meanOf(unten), meanOf(oben), 100.0 * unten.size / (unten.size + oben.size), unten.size.toDouble(), oben.size.toDouble()),
            "s1,s1,p0,n0,n0", listOf(Balken("b0", meanOf(unten)), Balken("b1", meanOf(oben))), von = 1914, bis = letzter / 12 + 10,
        )
    }

    // Dividend yield above the yield of ten-year government bonds: return of the following ten years
    private fun dividendVersusRateCard(tr: Map<Int, Double>, kurs: Map<Int, Double>, div: Map<Int, Double>, zins: Map<Int, Double>): Karte? {
        val mit = ArrayList<Double>()
        val ohne = ArrayList<Double>()
        var letzte = 0
        var gesamt = 0
        for (m in kurs.keys.sorted()) {
            val v = tenYearsEarlier(tr, m) ?: continue
            val d = div[m] ?: continue
            val z = zins[m] ?: continue
            gesamt++
            if (d / kurs.getValue(m) * 100.0 > z) { mit.add(v); letzte = m / 12 } else ohne.add(v)
        }
        if (mit.size < 120 || ohne.size < 120) return null
        var urteil = verdictFromT(tStatisticOverlapAdjusted(mit, ohne, 120))
        val bis = kurs.keys.filter { tenYearsEarlier(tr, it) != null }.max() / 12 + 10
        if (urteil == Urteil.STIMMT && letzte < bis - 30) urteil = Urteil.HAENGT_AB
        return cardOf(
            "DIVZINS", urteil, Art.RENDITE, listOf(100.0 * mit.size / gesamt, letzte.toDouble(), meanOf(mit), meanOf(ohne), mit.size.toDouble(), ohne.size.toDouble()), "p0,y,s1,s1,n0,n0",
            listOf(Balken("b0", meanOf(mit)), Balken("b1", meanOf(ohne))), von = kurs.keys.min() / 12, bis = bis,
        )
    }

    // Buffett indicator: market value (Wilshire 5000) divided by GDP in three tiers, return of the following five years
    private fun buffett(w5: Zeitreihe, bip: Zeitreihe): Karte? {
        val wm = lastPerMonth(w5)
        val quartale = bip.tage.indices.map { monthOfMonthIndex(bip.tage[it]) to bip.werte[it] }.sortedWith(compareBy({ it.first }, { it.second }))
        val ms = wm.keys.sorted()
        val stufen = listOf(ArrayList<Double>(), ArrayList<Double>(), ArrayList<Double>())
        for (m in ms) {
            val spaeter = wm[m + 60] ?: continue
            var g: Double? = null
            for ((qm, v) in quartale) { if (qm <= m) g = v else break }
            if (g == null) continue
            val ratio = wm.getValue(m) * 1000.0 / g * 100.0
            val fwd = ((spaeter / wm.getValue(m)).pow(1.0 / 5.0) - 1.0) * 100.0
            stufen[if (ratio < 100.0) 0 else if (ratio <= 150.0) 1 else 2].add(fwd)
        }
        if (stufen.any { it.size < 12 }) return null
        val mw = stufen.map { meanOf(it) }
        val t = tStatisticOverlapAdjusted(stufen[0], stufen[2], 60)
        val urteil = if (mw[2] <= mw[0] - 3.0 && t >= 2.0) Urteil.STIMMT else if (mw[2] < mw[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "BUFFETT", urteil, Art.RENDITE, mw + stufen.map { it.size.toDouble() }, "s1,s1,s1,n0,n0,n0",
            listOf(Balken("b0", mw[0]), Balken("b1", mw[1]), Balken("b2", mw[2])), von = ms.first() / 12, bis = ms.last() / 12,
        )
    }

    // All cards from the daily series (tage: days since 1970, ascending) in the order of the groups without diversification
    fun calculateIt(tage: LongArray, kurs: DoubleArray, extra: Extra = Extra()): List<Karte> {
        require(tage.size == kurs.size) { "Tage und Kurse verschieden lang" }
        if (kurs.size < 1000) return emptyList()
        val enden = Kursmuster.monthEndValues(tage, kurs)
        val monate = Kursmuster.monthReturns(enden)
        val jahre = Kursmuster.calendarYearReturns(enden)
        val alle = everyTwelveMonths(tage, kurs)
        val bis = dateOf(tage[kurs.size - 1]).year
        val halb = Halbjahr.calculateIt("sp500", tage, kurs)
        val trendLauf = trend(tage, kurs)
        val stoppLauf = suggestedStop(tage, kurs)
        val stopp8 = suggestedStop(tage, kurs, 0.08)
        val gewinnLauf = profitTakingCard(tage, kurs)
        val karten = ArrayList<Karte>()
        karten += listOfNotNull(
            timeHealsCard(enden),
            timeOf(tage, kurs),
            buyTheDipCard(tage, kurs, alle),
            fallingKnifeCard(tage, kurs),
            cannonsCard(tage, kurs, alle),
            recordHighCard(tage, kurs, alle),
            trendLauf?.let { ruleCard("TREND", it, bis) },
            stoppLauf?.let { ruleCard("STOP", it, bis) },
            whipsawCard(tage, kurs),
            halb?.let { sellInMayCard(it) },
            monthCard("SEPTEMBER", 8, -1, monate),
            monthCard("JANUAR", 0, 1, monate),
            widgetBarometerKey(enden),
            santaRallyCard(tage, kurs),
            mondayOf(tage, kurs),
            presidentCycleCard(jahre),
            bullMarketCard(tage, kurs),
            januaryBarometerCard(jahre),
            crisisCard(tage, kurs),
            goldenCrossCard(tage, kurs, alle),
            gewinnLauf?.let { ruleCard("GEWINNE", it, bis, "n1") },
            monthCard("OKTOBER", 9, -1, monate),
            firstDayStats(tage, kurs, "ERSTERTAG", 1),
            firstDayStats(tage, kurs, "FUENFTAGE", 5),
            turnOfMonthCard(tage, kurs),
            fridayThirteenthCard(tage, kurs),
            isHoliday(tage, kurs),
            witchingCard(tage, kurs),
            midtermCard(jahre, enden, alle),
            meanReversionCard(jahre),
            trendEndCard(tage, kurs, alle),
            superbowlCard(jahre),
            rule72Card(),
            recoveryGainCard(),
            emergencyFundCard(enden),
            costs30YearsCard(tage, kurs),
            savingsPlanResult(enden),
            stopp8?.let { ruleCard("STOP8", it, bis) },
            onePercentRiskCard(),
            halvingLossCard(tage, kurs),
            recessionPricedCard(tage, kurs),
        )
        karten += OFFEN_IDS.map { openOnes(it) }
        if (extra.irx != null && extra.tnx != null) yieldCurveSignal(enden, extra.irx, extra.tnx)?.let { karten += it }
        if (extra.irx != null) fightTheFedCard(enden, extra.irx)?.let { karten += it }
        extra.vix?.let { v ->
            val i90 = firstIndexFrom(tage, LocalDate.of(1990, 1, 2).toEpochDay())
            val w = (i90 until kurs.size).mapNotNull { forwardReturn(tage, kurs, it, 365) }
            vixBuyCard(tage, kurs, v, meanOf(w))?.let { karten += it }
        }
        extra.cape?.let { c ->
            val km = lastPerMonth(c)
            pessimismCard(tage, kurs, km)?.let { karten += it }
            val sk = extra.shillerKurs
            val sd = extra.shillerDividende
            if (sk != null && sd != null) {
                val skm = lastPerMonth(sk)
                val sdm = lastPerMonth(sd)
                val tr = totalReturnIndex(skm, sdm)
                shillerCard(km, tr)?.let { karten += it }
                if (extra.shillerGewinn != null && extra.cpi != null) {
                    rule20(tr, skm, lastPerMonth(extra.shillerGewinn), lastPerMonth(extra.cpi))?.let { karten += it }
                }
                if (extra.shillerZins != null) dividendVersusRateCard(tr, skm, sdm, lastPerMonth(extra.shillerZins))?.let { karten += it }
            }
        }
        if (extra.w5000 != null && extra.bip != null) buffett(extra.w5000, extra.bip)?.let { karten += it }
        extra.smb?.let { factorCard("KLEIN", it)?.let { k -> karten += k } }
        extra.hml?.let { factorCard("WERT", it)?.let { k -> karten += k } }
        extra.mom?.let { factorCard("MOMENTUM", it)?.let { k -> karten += k } }
        return IDS.mapNotNull { id -> karten.firstOrNull { it.id == id } }
    }

    // Sell in May: half-years of the S&P 500 from the half-year rule (engine/Halbjahr.kt)
    private fun sellInMayCard(h: Halbjahr.Index): Karte {
        val urteil = if (h.regelJahr >= h.haltenJahr) Urteil.STIMMT else if (h.winter.mittel > h.sommer.mittel) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "SELLMAY", urteil, Art.RENDITE,
            listOf(h.winter.mittel, h.sommer.mittel, h.winterVorn.toDouble(), h.jahre.toDouble(), h.regelJahr, h.haltenJahr), "s1,s1,n0,n0,s1,s1",
            listOf(Balken("b0", h.winter.mittel), Balken("b1", h.sommer.mittel)), von = h.vonJahr, bis = h.bisJahr,
        )
    }

    // Diversification from the real annual series of the market history: stocks only against 60 % stocks and 40 % bonds
    // over the common period; null if one of the series is missing
    fun diversificationCard(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>): Karte? {
        fun mix(name: String): LangeReihen.Ergebnis? {
            val v = LangeReihen.VORGABEN.firstOrNull { it.name == name } ?: return null
            return LangeReihen.assetMix(anlagen, v.sharesOf(LangeReihen.Anlage.AKTIEN_USA).filter { it.value > 0.0 })
        }
        val a0 = mix("A100") ?: return null
        val b0 = mix("A60") ?: return null
        val zu = LangeVergleich.trimCard(listOf(a0, b0)) ?: return null
        val a = zu[0]
        val b = zu[1]
        val da = a.rueckgang?.tiefe ?: return null
        val db = b.rueckgang?.tiefe ?: return null
        val urteil = verdictOnDiversification(a.rendite, da, b.rendite, db)
        return cardOf(
            "DIVERS", urteil, Art.RENDITE, listOf(a.rendite, da, b.rendite, db, a.von.toDouble(), a.bis.toDouble()), "s1,s0,s1,s0,y,y",
            listOf(Balken("b0", da, "s0"), Balken("b1", db, "s0")), von = a.von, bis = a.bis,
        )
    }

    // True if the mix lowers the largest drawdown by at least a fifth and costs at most two points of return
    // per year; not true if the drawdown does not become smaller
    fun verdictOnDiversification(renditeAktien: Double, rueckgangAktien: Double, renditeMix: Double, rueckgangMix: Double): Urteil = when {
        abs(rueckgangMix) <= 0.8 * abs(rueckgangAktien) && renditeMix >= renditeAktien - 2.0 -> Urteil.STIMMT
        abs(rueckgangMix) >= abs(rueckgangAktien) -> Urteil.STIMMT_NICHT
        else -> Urteil.HAENGT_AB
    }

    // Real annual returns of US stocks and bonds on the longest gapless block of common years
    internal class Gemeinsam(val von: Int, val aktien: DoubleArray, val anleihen: DoubleArray) {
        val bis: Int get() = von + aktien.size - 1
    }

    internal fun sharedPart(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>): Gemeinsam? {
        val a = anlagen[LangeReihen.Anlage.AKTIEN_USA] ?: return null
        val b = anlagen[LangeReihen.Anlage.ANLEIHEN] ?: return null
        val von = max(a.von, b.von)
        val bis = min(a.von + a.renditen.size - 1, b.von + b.renditen.size - 1)
        val x = ArrayList<Double>()
        val y = ArrayList<Double>()
        var start = -1
        for (j in von..bis) {
            val ra = a.valueFor(j)
            val rb = b.valueFor(j)
            if (ra == null || rb == null) {
                if (start >= 0) break else continue
            }
            if (start < 0) start = j
            x.add(ra)
            y.add(rb)
        }
        if (x.size < 40) return null
        return Gemeinsam(start, x.toDoubleArray(), y.toDoubleArray())
    }

    // 60/40: losing years and worst year against stocks only, plus years in which stocks and bonds fell together
    private fun sixtyFortyCard(g: Gemeinsam): Karte {
        val n = g.aktien.size
        val mix = DoubleArray(n) { 0.6 * g.aktien[it] + 0.4 * g.anleihen[it] }
        val verlA = shareOf(g.aktien.toList()) { it < 0.0 }
        val verlM = shareOf(mix.toList()) { it < 0.0 }
        val schlA = g.aktien.min() * 100.0
        val schlM = mix.min() * 100.0
        val beide = (0 until n).count { g.aktien[it] < 0.0 && g.anleihen[it] < 0.0 }
        val urteil = if (verlM <= 0.75 * verlA && schlM >= schlA + 10.0) Urteil.STIMMT else if (verlM < verlA) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "F6040", urteil, Art.ANTEIL, listOf(verlA, verlM, schlA, schlM, beide.toDouble(), n.toDouble(), g.von.toDouble(), g.bis.toDouble()), "p0,p0,s0,s0,n0,n0,y,y",
            listOf(Balken("b0", verlA, "p0", "down"), Balken("b1", verlM, "p0", "neutral")), von = g.von, bis = g.bis,
        )
    }

    // Rebalancing: 60/40 yearly, every five years and never reset (real)
    private fun rebalancingCard(g: Gemeinsam): Karte {
        val n = g.aktien.size
        fun runOnce(jede: Int): Pair<DoubleArray, Double> {
            var a = 0.6
            var b = 0.4
            val v = DoubleArray(n + 1)
            v[0] = 1.0
            var summe = 0.0
            for (i in 0 until n) {
                summe += a / (a + b)
                a *= 1.0 + g.aktien[i]
                b *= 1.0 + g.anleihen[i]
                v[i + 1] = a + b
                if (jede > 0 && (i + 1) % jede == 0) { val s = a + b; a = 0.6 * s; b = 0.4 * s }
            }
            return v to summe / n
        }
        val jaehrlich = runOnce(1)
        val fuenf = runOnce(5)
        val nie = runOnce(0)
        fun annualizedOfCurve(v: DoubleArray) = perYear(v[n], v[0], n.toDouble())
        val rj = annualizedOfCurve(jaehrlich.first)
        val rn = annualizedOfCurve(nie.first)
        val dj = largestDrawdown(jaehrlich.first)
        val dn = largestDrawdown(nie.first)
        val urteil = if (dj > dn && rj >= rn - 0.3) Urteil.STIMMT else if (dj > dn) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "FREBAL", urteil, Art.RENDITE, listOf(rj, annualizedOfCurve(fuenf.first), rn, dj, dn, nie.second * 100.0, g.von.toDouble(), g.bis.toDouble()), "s1,s1,s1,s0,s0,p0,y,y",
            listOf(Balken("b0", rj), Balken("b1", annualizedOfCurve(fuenf.first)), Balken("b2", rn)), von = g.von, bis = g.bis,
        )
    }

    private fun permilleValue(x: List<Double>): Double = x.sorted()[(x.size - 1) / 10]

    // 100 minus age: saving from 25 to 65 with one unit a year, stock share 100 minus age, against stocks only and 60/40 (real)
    private fun fallingKnifeFactorCard(g: Gemeinsam): Karte? {
        val laenge = 40
        val n = g.aktien.size
        if (n < laenge + 20) return null
        val glide = ArrayList<Double>()
        val akt = ArrayList<Double>()
        val mix = ArrayList<Double>()
        for (s in 0..n - laenge) {
            var wg = 0.0
            var wa = 0.0
            var wm = 0.0
            for (k in 0 until laenge) {
                val teil = (100 - (25 + k)) / 100.0
                val ra = g.aktien[s + k]
                val rb = g.anleihen[s + k]
                wg = (wg + 1.0) * (1.0 + teil * ra + (1.0 - teil) * rb)
                wa = (wa + 1.0) * (1.0 + ra)
                wm = (wm + 1.0) * (1.0 + 0.6 * ra + 0.4 * rb)
            }
            glide.add(wg / laenge)
            akt.add(wa / laenge)
            mix.add(wm / laenge)
        }
        val mg = median(glide)
        val ma = median(akt)
        val mm = median(mix)
        val pg = permilleValue(glide)
        val pa = permilleValue(akt)
        val pm = permilleValue(mix)
        val vorn = glide.indices.count { glide[it] > akt[it] } * 100.0 / glide.size
        val urteil = if (pg > pa && mg >= 0.75 * ma) Urteil.STIMMT else if (pg > pa) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return cardOf(
            "FALTER", urteil, Art.ANTEIL, listOf(mg, ma, mm, pg, pa, pm, vorn, glide.size.toDouble(), g.von.toDouble(), g.bis.toDouble()), "n1,n1,n1,n1,n1,n1,p0,n0,y,y",
            listOf(
                Balken("b0", mg, "n1", "neutral"), Balken("b1", ma, "n1", "neutral"), Balken("b2", mm, "n1", "neutral"),
                Balken("b3", pg, "n1", "down"), Balken("b4", pa, "n1", "down"), Balken("b5", pm, "n1", "down"),
            ),
            von = g.von, bis = g.bis,
        )
    }

    // 4 percent rule: share of the historical 30-year paths (USA, 60/40, real, without costs) in which the withdrawal lasts,
    // computed with the app's withdrawal plan
    private fun fourPercentCard(jst: HistorieJst.Datei): Karte? {
        val r = Entnahmeplan.seriesOf(jst, "USA") ?: return null
        fun planOf(rate: Double) = Entnahmeplan.Plan(100.0, rate, 30, 0.6, 0.0)
        fun sustainsRate(rate: Double): Double? = Entnahmeplan.historicalSimulation(r, planOf(rate))?.let { 100.0 * it.reicht / it.faelle }
        val a3 = sustainsRate(3.0) ?: return null
        val a4 = sustainsRate(4.0) ?: return null
        val a5 = sustainsRate(5.0) ?: return null
        val a6 = sustainsRate(6.0) ?: return null
        val e4 = Entnahmeplan.historicalSimulation(r, planOf(4.0)) ?: return null
        val sicher = Entnahmeplan.maxWithdrawal(r, planOf(4.0), 1.0) ?: return null
        val urteil = if (a4 >= 95.0) Urteil.STIMMT else if (a4 >= 80.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        fun toneOf(v: Double) = if (v >= 95.0) "up" else if (v >= 80.0) "neutral" else "down"
        return cardOf(
            "F4PROZENT", urteil, Art.ANTEIL, listOf(a3, a4, a5, a6, sicher, e4.faelle.toDouble(), e4.p50[30]), "p0,p0,p0,p0,p1,n0,p0",
            listOf(Balken("b0", a3, "p0", toneOf(a3)), Balken("b1", a4, "p0", toneOf(a4)), Balken("b2", a5, "p0", toneOf(a5)), Balken("b3", a6, "p0", toneOf(a6))),
            von = e4.ersterStart, bis = e4.letzterStart + 29,
        )
    }

    // Cards that the app computes itself from the annual series of the market history (LAUFZEIT_IDS), in any order
    fun durationOf(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>, jst: HistorieJst.Datei?): List<Karte> {
        val g = sharedPart(anlagen)
        return listOfNotNull(diversificationCard(anlagen), g?.let { fallingKnifeFactorCard(it) }, jst?.let { fourPercentCard(it) }, g?.let { sixtyFortyCard(it) }, g?.let { rebalancingCard(it) })
    }

    // State of the file: last full month of the series
    fun stateOf(tage: LongArray, kurs: DoubleArray): String {
        val letzter = Kursmuster.monthEndValues(tage, kurs).lastOrNull()?.first ?: return ""
        return "%04d-%02d".format(letzter / 12, letzter % 12 + 1)
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // The file is valid only if every card is known and metrics and formats match
    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d ->
            d.karten.isNotEmpty() && d.karten.all { k ->
                k.id in IDS && (if (k.f.isEmpty()) 0 else k.f.split(",").size) == k.z.size &&
                    (k.art == Art.KEINE || k.art == Art.PUNKTE && k.reihe.isNotEmpty() || k.art != Art.PUNKTE && k.balken.isNotEmpty())
            }
        }

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }
}
