package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow

// Leverage simulator (0.78): what a daily reset leverage would have made of a price series. Model calculation,
// historical and hypothetical. The series is the total return (price with reinvested dividends, gesamtrendite), the
// product calculates in the trading currency with its interest rate; its value curve is converted day by day into the display currency
// (Annahmen.umrechnung), likewise without leverage. Per interval between two price days:
//   leveraged return = leverage x return - financing - costs
//   financing = ((leverage - 1) x rate + borrowed x surcharge) x calendar days / 360
//   costs     = expense ratio x calendar days / 365
// Borrowed is the money above one's own stake (leverage above 1) or the shares sold short (leverage below 0).
// Below leverage 1 part of the stake is held as cash and earns the interest, therefore the financing becomes negative there.
// If the value falls to zero or below on one day, it is lost and stays zero.
object HebelSimulator {
    private const val TAG = 86_400_000L
    const val ZINS_TAGE = 360.0
    const val KOSTEN_TAGE = 365.0
    private const val JAHR_TAGE = 365.25

    // Assumptions, marked as such in the display (percent per year)
    const val AUFSCHLAG_STANDARD = 0.5
    const val KOSTEN_STANDARD = 0.75
    // Interest rate without a rate series of the trading currency
    const val ZINS_ANNAHME = 3.0

    // Fewer price days give no result
    const val MIN_PUNKTE = 21

    val HEBEL = listOf(-3.0, -2.0, -1.0, 1.0, 2.0, 3.0, 4.0, 5.0)
    const val HEBEL_STANDARD = 2.0

    // Curve „Rendite je Hebel“ (return per leverage): the whole range without gaps, also between -1 and 1 (leverage 0 = interest only)
    const val KURVE_VON = -3.0
    const val KURVE_BIS = 5.0
    const val KURVE_SCHRITT = 0.25

    // zinsreihe: day since 1970 and interest rate in percent per year, ascending; empty = zinsFest applies throughout.
    // umrechnung: day since 1970 and value of one unit of the trading currency in the display currency (only the ratio between days
    // counts), ascending; empty = no conversion (trading currency equals display currency).
    class Annahmen(
        val aufschlag: Double = AUFSCHLAG_STANDARD, val kosten: Double = KOSTEN_STANDARD,
        val zinsreihe: List<Pair<Long, Double>> = emptyList(), val zinsFest: Double = ZINS_ANNAHME,
        val umrechnung: List<Pair<Long, Double>> = emptyList(),
    ) {
        private val tage: List<Long> = zinsreihe.map { it.first }
        private val fxTage: List<Long> = umrechnung.map { it.first }

        // Last value up to this day, before the start of the series its first; 1 without a series
        fun fxRateOn(tag: Long): Double {
            if (fxTage.isEmpty()) return 1.0
            val i = fxTage.binarySearch(tag).let { if (it >= 0) it else -it - 2 }
            return umrechnung[i.coerceAtLeast(0)].second
        }

        // Last interest rate up to this day, before the start of the series its first value
        fun interestRateOn(tag: Long): Double {
            if (tage.isEmpty()) return zinsFest
            val i = tage.binarySearch(tag).let { if (it >= 0) it else -it - 2 }
            return zinsreihe[i.coerceAtLeast(0)].second
        }
    }

    // Return per year, leverage times return (each geometric, i.e. with compounding), and what is deducted from it (shares, 0.1 = 10 points).
    // naiv - pfad - finanzierung - kosten = tatsaechlich holds exactly. An exchange rate effect is contained in the path item. Negative items increase the return
    // (interest on cash for short, path gain in a steady trend).
    class Zerlegung(val naiv: Double, val pfad: Double, val finanzierung: Double, val kosten: Double, val tatsaechlich: Double)

    class Ergebnis(
        val hebel: Double,
        // Points in time and both curves from 1.0
        val zeiten: LongArray, val ohne: DoubleArray, val mit: DoubleArray,
        val jahre: Double,
        // false below one year: then the returns are those of the period, not annualised
        val proJahr: Boolean,
        val renditeOhne: Double, val renditeMit: Double,
        // Largest decline from the high, positive (0.35 = 35 %)
        val rueckgangOhne: Double, val rueckgangMit: Double,
        // Point in time of the total loss or null
        val totalverlustAm: Long?,
        val zerlegung: Zerlegung,
        // Largest daily move against the leverage in the period, positive (loss for long, rise for short)
        val schlimmsterTag: Double,
        // Mean interest rate in the period, percent per year
        val zinsMittel: Double,
    ) {
        val endOhne: Double get() = ohne.last()
        val endMit: Double get() = mit.last()
    }

    private fun borrowedShare(hebel: Double): Double = maxOf(hebel - 1.0, 0.0) + maxOf(-hebel, 0.0)

    private fun dayOf(t: Long): Long = Math.floorDiv(t, TAG)

    // Total return from candles and dividends: the dividend (ex-date in ms, amount per share in the currency of the candles) is reinvested
    // on the ex-date, daily return = (price + dividend) / price of the previous day. The curve starts at the first price. A dividend
    // above half of the previous day's price counts as a source error and does not count. Without dividends the candles stay unchanged.
    // The calculation is in Gesamtrendite.reihe and applies to all tools with a return over time.
    fun totalReturnSeries(kerzen: List<Candle>, dividenden: List<Pair<Long, Double>>): List<Candle> = Gesamtrendite.seriesOf(kerzen, dividenden)

    // One price per calendar day, only positive prices, ascending
    internal fun pricesOf(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> =
        Risiko.dailyOnly(reihe.filter { it.second.isFinite() && it.second > 0.0 })

    // Curve from 1.0; the second value is the index of the total loss or -1.
    private fun runOnce(p: List<Pair<Long, Double>>, hebel: Double, a: Annahmen, mitFinanzierung: Boolean, mitKosten: Boolean): Pair<DoubleArray, Int> {
        val aus = DoubleArray(p.size)
        aus[0] = 1.0
        var wert = 1.0
        var verloren = -1
        val leihe = borrowedShare(hebel)
        for (i in 1 until p.size) {
            if (verloren < 0) {
                val tage = (dayOf(p[i].first) - dayOf(p[i - 1].first)).coerceAtLeast(1L).toDouble()
                val r = p[i].second / p[i - 1].second - 1.0
                val fin = if (mitFinanzierung) ((hebel - 1.0) * a.interestRateOn(dayOf(p[i - 1].first)) + leihe * a.aufschlag) / 100.0 * tage / ZINS_TAGE else 0.0
                val kost = if (mitKosten) a.kosten / 100.0 * tage / KOSTEN_TAGE else 0.0
                val faktor = 1.0 + hebel * r - fin - kost
                if (faktor <= 0.0) { wert = 0.0; verloren = i } else wert *= faktor
            }
            aus[i] = wert
        }
        return aus to verloren
    }

    // Curve in the display currency: value of the trading currency times the exchange rate of the day divided by that of the first day
    private fun fxConverted(w: DoubleArray, fx: DoubleArray): DoubleArray = DoubleArray(w.size) { w[it] * fx[it] / fx[0] }

    private fun fxSeries(p: List<Pair<Long, Double>>, a: Annahmen): DoubleArray = DoubleArray(p.size) { a.fxRateOn(dayOf(p[it].first)) }

    private fun yieldOf(end: Double, jahre: Double, proJahr: Boolean): Double =
        if (end <= 0.0) -1.0 else if (proJahr) end.pow(1.0 / jahre) - 1.0 else end - 1.0

    private fun declineOf(werte: DoubleArray): Double {
        var hoch = werte[0]
        var max = 0.0
        for (v in werte) {
            if (v > hoch) hoch = v
            if (hoch > 0.0) max = maxOf(max, 1.0 - v / hoch)
        }
        return max
    }

    // reihe: point in time (ms) and price. Null with fewer than MIN_PUNKTE price days.
    fun calculateIt(reihe: List<Pair<Long, Double>>, hebel: Double, a: Annahmen = Annahmen()): Ergebnis? {
        val p = pricesOf(reihe)
        if (p.size < MIN_PUNKTE || !hebel.isFinite()) return null
        val jahre = (p.last().first - p.first().first) / (JAHR_TAGE * TAG)
        if (!(jahre > 0.0)) return null
        val proJahr = jahre >= 1.0 - 1e-9
        val fx = fxSeries(p, a)
        val ohne = fxConverted(DoubleArray(p.size) { p[it].second / p[0].second }, fx)
        val (mitNativ, verloren) = runOnce(p, hebel, a, mitFinanzierung = true, mitKosten = true)
        val mit = fxConverted(mitNativ, fx)
        val fxEnde = fx.last() / fx[0]
        // Step by step: first only the leverage on the daily returns, then the financing, then the costs
        val nurHebel = yieldOf(runOnce(p, hebel, a, mitFinanzierung = false, mitKosten = false).first.last() * fxEnde, jahre, proJahr)
        val mitFin = yieldOf(runOnce(p, hebel, a, mitFinanzierung = true, mitKosten = false).first.last() * fxEnde, jahre, proJahr)
        val rOhne = yieldOf(ohne.last(), jahre, proJahr)
        val rMit = yieldOf(mit.last(), jahre, proJahr)
        val naiv = hebel * rOhne
        var schlimm = 0.0
        var zinsSumme = 0.0
        for (i in 1 until p.size) {
            val r = p[i].second / p[i - 1].second - 1.0
            schlimm = maxOf(schlimm, if (hebel >= 0.0) -r else r)
            zinsSumme += a.interestRateOn(dayOf(p[i - 1].first))
        }
        return Ergebnis(
            hebel = hebel, zeiten = LongArray(p.size) { p[it].first }, ohne = ohne, mit = mit, jahre = jahre, proJahr = proJahr,
            renditeOhne = rOhne, renditeMit = rMit, rueckgangOhne = declineOf(ohne), rueckgangMit = declineOf(mit),
            totalverlustAm = if (verloren >= 0) p[verloren].first else null,
            zerlegung = Zerlegung(naiv, naiv - nurHebel, nurHebel - mitFin, mitFin - rMit, rMit),
            schlimmsterTag = schlimm, zinsMittel = zinsSumme / (p.size - 1),
        )
    }

    // Return (per year from a length of one year) per leverage from KURVE_VON to KURVE_BIS without gaps in steps of KURVE_SCHRITT; empty if the series is too short.
    fun curveFor(reihe: List<Pair<Long, Double>>, a: Annahmen = Annahmen()): List<Pair<Double, Double>> {
        val p = pricesOf(reihe)
        if (p.size < MIN_PUNKTE) return emptyList()
        val jahre = (p.last().first - p.first().first) / (JAHR_TAGE * TAG)
        if (!(jahre > 0.0)) return emptyList()
        val proJahr = jahre >= 1.0 - 1e-9
        val schritte = ((KURVE_BIS - KURVE_VON) / KURVE_SCHRITT + 0.5).toInt()
        val fxEnde = a.fxRateOn(dayOf(p.last().first)) / a.fxRateOn(dayOf(p.first().first))
        return (0..schritte).map { k -> KURVE_VON + k * KURVE_SCHRITT }.map { h ->
            h to yieldOf(runOnce(p, h, a, mitFinanzierung = true, mitKosten = true).first.last() * fxEnde, jahre, proJahr)
        }
    }

    // ---- Same leverage in the big crises: high to low of the S&P 500 (PortfolioTools.CRASHES, the same windows for all securities),
    // calculated on the security's total return where its series covers the crisis, otherwise on that of the index. Historical and hypothetical.
    val KRISEN = listOf("DOTCOM", "FINANCIAL", "COVID", "RATES")

    // aus: false = prices of the security, true = prices of the index. Result: curve from 1.0 from the high to the low.
    class Krise(val schluessel: String, val von: Long, val bis: Long, val aus: Boolean, val ergebnis: Ergebnis)

    // Closing prices (total return) from the day of the high to the day of the low; null if the series does not cover the window.
    fun crisisSeries(kerzen: List<Candle>, von: Long, bis: Long): List<Pair<Long, Double>>? {
        if (PortfolioTools.windowReturn(kerzen, von, bis) == null) return null
        // Cut-off time of the days is 23:00 UTC, the candle of the day of the high lies less than a day before it
        return kerzen.filter { it.t > von - TAG && it.t <= bis }.map { it.t to it.close }.takeIf { it.size >= MIN_PUNKTE }
    }

    // a: interest rate and conversion of the security's trading currency; aIndex: the same for the index (dollar) where the security was not listed.
    fun crisisPeriods(wert: List<Candle>, index: List<Candle>, hebel: Double, a: Annahmen, aIndex: Annahmen = a): List<Krise> =
        KRISEN.mapNotNull { k ->
            val c = PortfolioTools.CRASHES.firstOrNull { it.key == k } ?: return@mapNotNull null
            val eigene = crisisSeries(wert, c.from, c.to)
            val reihe = eigene ?: crisisSeries(index, c.from, c.to) ?: return@mapNotNull null
            calculateIt(reihe, hebel, if (eigene == null) aIndex else a)?.let { Krise(k, c.from, c.to, eigene == null, it) }
        }

    // Leverage with the highest return of the curve: only a look back at this period.
    fun bestOf(kurve: List<Pair<Double, Double>>): Pair<Double, Double>? = kurve.maxByOrNull { it.second }

    // Daily move against the leverage from which the stake is lost in one day (1 / leverage, before interest and costs);
    // null for leverage 1 and between -1 and 1.
    fun totalLossThreshold(hebel: Double): Double? = if (hebel == 1.0 || abs(hebel) < 1.0) null else 1.0 / abs(hebel)

    // ---- Interest rate series of the trading currency: overnight rate where there is a freely usable one, otherwise the policy rate (BIS)

    // A series with its mention in the source appendix (text: key in HebelGrenzeTexte). fred: response in the format
    // „Datum,Wert“ with header line, otherwise CSV with the columns TIME_PERIOD and OBS_VALUE.
    class Zinsquelle(val schluessel: String, val text: String, val seite: String, val fred: Boolean, val adresse: (ab: Int) -> String) {
        fun trimDown(antwort: String): String? = if (fred) shortenFredCsv(antwort) else shortenRateCsv(antwort)
    }

    // What the fetch returns: the chained series and the sources it comes from
    class Zinsdaten(val reihe: List<Pair<Long, Double>>, val quellen: List<Zinsquelle>)

    // ECB reference rates per euro since the year ab, daily values; for the value curve in the display currency
    fun ecbRateSource(waehrung: String): Zinsquelle = Zinsquelle("ezb-kurs-$waehrung", "h.quelle.ezbkurs", EZB_KURS_SEITE, fred = false) { ab ->
        "https://data-api.ecb.europa.eu/service/data/EXR/D.$waehrung.EUR.SP00.A?startPeriod=$ab-01-01&detail=dataonly&format=csvdata"
    }
    const val EZB_KURS_SEITE = "https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html"

    // Overnight money in dollars: effective federal funds rate
    val DFF = Zinsquelle("fred-dff", "h.quelle.dff", "https://fred.stlouisfed.org/series/DFF", fred = true) { ab ->
        "https://fred.stlouisfed.org/graph/fredgraph.csv?id=DFF&cosd=$ab-01-01"
    }
    // Overnight money in euros until 2021 (discontinued), then the ECB's euro short-term rate (from October 2019)
    val EONIA = Zinsquelle("fred-eonia", "h.quelle.eonia", "https://fred.stlouisfed.org/series/EONIARATE", fred = true) { ab ->
        "https://fred.stlouisfed.org/graph/fredgraph.csv?id=EONIARATE&cosd=$ab-01-01"
    }
    val ESTR = Zinsquelle(
        "ezb-estr", "h.quelle.estr", "https://www.ecb.europa.eu/stats/financial_markets_and_interest_rates/euro_short-term_rate/html/index.en.html", fred = false,
    ) { ab -> "https://data-api.ecb.europa.eu/service/data/EST/B.EU000A2X2A25.WT?startPeriod=$ab-01-01&detail=dataonly&format=csvdata" }

    // Value of one unit of the trading currency in the display currency per day (Annahmen.umrechnung) from the series „Einheiten je Euro“
    // (units per euro) of both currencies (day since 1970, ascending; null for euro). Empty if both currencies are the same.
    fun conversionSeries(handel: List<Pair<Long, Double>>?, anzeige: List<Pair<Long, Double>>?): List<Pair<Long, Double>> {
        val tage = (handel.orEmpty().map { it.first } + anzeige.orEmpty().map { it.first }).distinct().sorted()
        if (tage.isEmpty()) return emptyList()
        fun je(r: List<Pair<Long, Double>>?, t: Long): Double {
            if (r.isNullOrEmpty()) return 1.0
            val i = r.binarySearchBy(t) { it.first }.let { if (it >= 0) it else -it - 2 }
            return r[i.coerceAtLeast(0)].second
        }
        return tage.map { t -> t to je(anzeige, t) / je(handel, t) }.filter { it.second.isFinite() && it.second > 0.0 }
    }

    // Overnight rate series of the currency in chronological order; a later one replaces the earlier one from its first day.
    fun overnightRateSources(waehrung: String): List<Zinsquelle> = when (ExchangeRates.majorCurrency(waehrung)) {
        "USD" -> listOf(DFF)
        "EUR" -> listOf(EONIA, ESTR)
        else -> emptyList()
    }

    // Policy rate of the currency area as a fallback and for all other currencies; null where the BIS has none.
    fun policyRateSource(waehrung: String): Zinsquelle? = interestRateArea(waehrung)?.let { g ->
        Zinsquelle("bis-verlauf-$g", "h.quelle.bis", BIS_SEITE, fred = false) { ab -> bisUrl(g, ab) }
    }

    // Series in chronological order into one: of the earlier one, what lies before the first day of the later one remains.
    fun chainSeries(reihen: List<List<Pair<Long, Double>>>): List<Pair<Long, Double>> {
        var aus = emptyList<Pair<Long, Double>>()
        for (r in reihen) {
            if (r.isEmpty()) continue
            val beginn = r.first().first
            aus = aus.filter { it.first < beginn } + r
        }
        return aus
    }

    // Storage form: „Tag,Zins“ (day, rate) per change of the rate; null without a value
    private fun shortForm(werte: List<Pair<Long, Double>>): String? {
        if (werte.isEmpty()) return null
        val aus = StringBuilder()
        var letzter: Double? = null
        for ((t, w) in werte.sortedBy { it.first }) {
            if (w != letzter) { aus.append(t).append(',').append(w).append('\n'); letzter = w }
        }
        return aus.toString().trimEnd()
    }

    // Response of FRED („observation_date,<Reihe>“, missing values as a dot) in the storage form
    fun shortenFredCsv(csv: String): String? = shortForm(Fruehindikatoren.parseFredSeries(csv))

    // Currency area of the BIS statistics for the trading currency; null where it has no policy rate.
    fun interestRateArea(waehrung: String): String? = when (ExchangeRates.majorCurrency(waehrung)) {
        "EUR" -> LaenderMarkt.EURORAUM
        "USD" -> "US"; "GBP" -> "GB"; "CHF" -> "CH"; "JPY" -> "JP"; "CAD" -> "CA"; "AUD" -> "AU"; "NZD" -> "NZ"
        "SEK" -> "SE"; "NOK" -> "NO"; "DKK" -> "DK"; "ISK" -> "IS"; "PLN" -> "PL"; "CZK" -> "CZ"; "HUF" -> "HU"; "RON" -> "RO"
        "HKD" -> "HK"; "CNY" -> "CN"; "INR" -> "IN"; "KRW" -> "KR"; "IDR" -> "ID"; "MYR" -> "MY"; "THB" -> "TH"; "PHP" -> "PH"
        "BRL" -> "BR"; "MXN" -> "MX"; "CLP" -> "CL"; "COP" -> "CO"; "PEN" -> "PE"
        "ZAR" -> "ZA"; "ILS" -> "IL"; "TRY" -> "TR"; "SAR" -> "SA"
        else -> null
    }

    const val BIS_SEITE = "https://data.bis.org/topics/CBPOL"

    // Daily values of a currency area since the year ab (CSV: FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE)
    fun bisUrl(gebiet: String, ab: Int): String =
        "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/D.$gebiet?startPeriod=$ab-01-01&detail=dataonly&format=csv"

    // Shrinks the response for storage to „Tag,Zins“ per change of the rate; null without a readable line.
    fun shortenRateCsv(csv: String): String? {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.size < 2) return null
        val kopf = zeilen[0].split(',').map { it.trim().trim('"') }
        val iTag = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iTag < 0 || iWert < 0) return null
        val werte = zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val t = runCatching { LocalDate.parse(f.getOrNull(iTag)?.trim()?.trim('"').orEmpty()).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            val w = f.getOrNull(iWert)?.trim()?.trim('"')?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            t to w
        }
        return shortForm(werte)
    }

    fun parseRates(text: String): List<Pair<Long, Double>> =
        text.lineSequence().mapNotNull { z ->
            val t = z.substringBefore(',').trim().toLongOrNull() ?: return@mapNotNull null
            val w = z.substringAfter(',', "").trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            t to w
        }.sortedBy { it.first }.toList()
}
