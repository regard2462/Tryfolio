package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Long series for core asset classes [0.78].
//
// Monthly from indikatoren/lange_reihen.json (tools/daten/lange_reihen.py), all in US dollars:
//   US consumer prices from 1913 (Bureau of Labor Statistics), three-month Treasury bills from 1934 and yields of
//   constant-maturity government bonds of 5 and 10 years from 1953 (Federal Reserve, H.15), gold from 1960 (World Bank).
//   The file carries the values of the sources; histories with return are computed by this object. The bond series are model series,
//   because the source only states yields (method at bondMonthReturn). Interest rates and gold are monthly averages, not month-end closes.
// Annually from HistorieJst (from 1871): real returns of stocks, bonds and money market per country.
//
// A month is the number year * 12 + month - 1, a day the number of days since 1.1.1970.
object LangeReihen {

    const val DATEI = "indikatoren/lange_reihen.json"

    enum class Reihe(val schluessel: String, val quelle: String) {
        PREISE("cpi", "cpi"), SCHATZWECHSEL("tb3", "zins"), RENDITE_5("y5", "zins"), RENDITE_10("y10", "zins"), GOLD("gold", "gold"),
        ROHSTOFFE("comm", "rohstoffe"),
        // Exchange rates (Federal Reserve, H.10), monthly averages; evaluation in engine/WaehrungReihen.kt
        KURS_DEM("fx_dem", "kurse"), KURS_EUR("fx_eur", "kurse"), KURS_GBP("fx_gbp", "kurse"), KURS_JPY("fx_jpy", "kurse"),
        KURS_CHF("fx_chf", "kurse"), KURS_CAD("fx_cad", "kurse"),
    }

    fun monthOf(jahr: Int, monat: Int): Int = jahr * 12 + monat - 1
    fun yearFor(monat: Int): Int = floorDivided(monat.toLong(), 12L).toInt()

    // Integer division, rounded towards the smaller number
    private fun floorDivided(a: Long, b: Long): Long = if (a >= 0) a / b else -((-a + b - 1) / b)

    // Values per month from `ab`, null for a gap
    class Monatsreihe(val ab: Int, val werte: List<Double?>) {
        val bis: Int get() = ab + werte.size - 1
        fun valueFor(monat: Int): Double? = werte.getOrNull(monat - ab)
    }

    class Quelle(val name: String, val url: String, val reihe: String, val lizenz: String)

    class Datei(val stand: String, val reihen: Map<Reihe, Monatsreihe>, val quellen: Map<String, Quelle>) {
        fun quelle(r: Reihe): Quelle? = quellen[r.quelle]
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val quellen = HashMap<String, Quelle>()
        for ((k, v) in w["quellen"] as? JsonObject ?: return null) {
            val o = v.jsonObject
            fun fieldOf(n: String) = (o[n] as? JsonPrimitive)?.content.orEmpty()
            quellen[k] = Quelle(fieldOf("name"), fieldOf("url"), fieldOf("reihe"), fieldOf("lizenz"))
        }
        val r = w["r"] as? JsonObject ?: return null
        val reihen = HashMap<Reihe, Monatsreihe>()
        for (art in Reihe.entries) {
            val o = r[art.schluessel] as? JsonObject ?: continue
            val ab = (o["ab"] as? JsonPrimitive)?.content?.split("-")?.takeIf { it.size == 2 } ?: return null
            val werte = (o["w"] as? JsonArray)?.map { if (it is JsonNull) null else (it as? JsonPrimitive)?.doubleOrNull } ?: return null
            reihen[art] = Monatsreihe(monthOf(ab[0].toInt(), ab[1].toInt()), werte)
        }
        if (reihen.isEmpty() || reihen.keys.any { it.quelle !in quellen }) null else Datei(stand, reihen, quellen)
    }.getOrNull()

    // ------------------------------------------------------------ Monthly returns from interest rates

    // Return of a month with Treasury bills at discount rate d (percent per year, on 360 days): a bill with 91 days
    // costs 1 - d/100 * 91/360 and pays 1; spread over three months this gives the cube root per month.
    fun monthlyBillReturn(diskontPct: Double): Double {
        val kurs = 1.0 - diskontPct / 100.0 * 91.0 / 360.0
        return if (kurs <= 0.0) 0.0 else (1.0 / kurs).pow(1.0 / 3.0) - 1.0
    }

    // Price of a bond with a semi-annual coupon (kupon and rendite as a fraction per year) and the remaining term in years,
    // face value 1: present value of the coupons and the redemption with semi-annual compounding.
    fun bondPrice(kupon: Double, rendite: Double, jahre: Double): Double {
        if (rendite == 0.0) return 1.0 + kupon * jahre
        val abzins = (1.0 + rendite / 2.0).pow(-2.0 * jahre)
        return kupon / rendite * (1.0 - abzins) + abzins
    }

    // Return of a month with a constant-maturity bond (model): at the start of the month a bond is bought at face value,
    // its coupon is the previous month's yield. At the end of the month it has one month less to run and is valued at the new
    // yield. Return = coupon for one month + price change. Then it is swapped into a new bond.
    // Yields in percent per year.
    fun bondMonthReturn(renditeVorPct: Double, renditePct: Double, laufzeitJahre: Int): Double {
        val kupon = renditeVorPct / 100.0
        return kupon / 12.0 + bondPrice(kupon, renditePct / 100.0, laufzeitJahre - 1.0 / 12.0) - 1.0
    }

    // ------------------------------------------------------------ Histories with return (nominal, US dollars)

    // modell: computed from yields instead of measured from prices
    enum class Klasse(val modell: Boolean) { GELDMARKT(false), ANLEIHEN_5(true), ANLEIHEN_10(true), GOLD(false) }

    // History with return per month, 1 in the first month; ends before the first gap of the source. Gold is the price itself.
    fun historyOf(d: Datei, klasse: Klasse): Monatsreihe? = when (klasse) {
        Klasse.GOLD -> d.reihen[Reihe.GOLD]?.let { withoutGaps(it) }
        Klasse.GELDMARKT -> d.reihen[Reihe.SCHATZWECHSEL]?.let { r ->
            val z = withoutGaps(r)
            val aus = ArrayList<Double?>(z.werte.size + 1)
            var stand = 1.0
            aus += stand
            for (x in z.werte) { stand *= 1.0 + monthlyBillReturn(x!!); aus += stand }
            // Level at the end of the month; the first point lies one month before the first interest
            Monatsreihe(z.ab - 1, aus)
        }
        Klasse.ANLEIHEN_5 -> d.reihen[Reihe.RENDITE_5]?.let { bondSeries(it, 5) }
        Klasse.ANLEIHEN_10 -> d.reihen[Reihe.RENDITE_10]?.let { bondSeries(it, 10) }
    }

    private fun bondSeries(r: Monatsreihe, laufzeit: Int): Monatsreihe {
        val z = withoutGaps(r)
        val aus = ArrayList<Double?>(z.werte.size)
        var stand = 1.0
        aus += stand
        for (i in 1 until z.werte.size) { stand *= 1.0 + bondMonthReturn(z.werte[i - 1]!!, z.werte[i]!!, laufzeit); aus += stand }
        return Monatsreihe(z.ab, aus)
    }

    // The part from the first value up to before the first gap
    private fun withoutGaps(r: Monatsreihe): Monatsreihe {
        val erster = r.werte.indexOfFirst { it != null }
        if (erster < 0) return Monatsreihe(r.ab, emptyList())
        var ende = erster
        while (ende < r.werte.size && r.werte[ende] != null) ende++
        return Monatsreihe(r.ab + erster, r.werte.subList(erster, ende))
    }

    // ------------------------------------------------------------ Real and nominal

    // Purchasing power: every value divided by the price index of its month, referred to the price level in month `basis`
    // (without a value the last month with a price index). Months without a price index stay empty.
    fun realValue(r: Monatsreihe, preise: Monatsreihe, basis: Int? = null): Monatsreihe {
        val b = basis ?: (preise.ab + preise.werte.indexOfLast { it != null })
        val p0 = preise.valueFor(b) ?: return Monatsreihe(r.ab, r.werte.map { null })
        return Monatsreihe(r.ab, r.werte.mapIndexed { i, x -> val p = preise.valueFor(r.ab + i); if (x == null || p == null || p <= 0.0) null else x * p0 / p })
    }

    // Inverse of real: from purchasing power at the price level of `basis` back to the amount of the month
    fun nominalPercent(r: Monatsreihe, preise: Monatsreihe, basis: Int? = null): Monatsreihe {
        val b = basis ?: (preise.ab + preise.werte.indexOfLast { it != null })
        val p0 = preise.valueFor(b) ?: return Monatsreihe(r.ab, r.werte.map { null })
        return Monatsreihe(r.ab, r.werte.mapIndexed { i, x -> val p = preise.valueFor(r.ab + i); if (x == null || p == null || p0 <= 0.0) null else x * p / p0 })
    }

    // Return per calendar year (fraction): December against December of the previous year; years without both values are missing.
    fun annualReturns(r: Monatsreihe): Map<Int, Double> {
        val aus = LinkedHashMap<Int, Double>()
        for (j in yearFor(r.ab)..yearFor(r.bis)) {
            val a = r.valueFor(monthOf(j - 1, 12)) ?: continue
            val b = r.valueFor(monthOf(j, 12)) ?: continue
            if (a > 0.0) aus[j] = b / a - 1.0
        }
        return aus
    }

    // ------------------------------------------------------------ Chaining with real prices

    // Month of a day (days since 1.1.1970), Gregorian
    fun monthOfMonthIndex(tag: Long): Int {
        val z = tag + 719468
        val aera = floorDivided(z, 146097L)
        val doe = z - aera * 146097L
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val m = if (mp < 10) mp + 3 else mp - 9
        val j = yoe + aera * 400 + (if (m <= 2) 1 else 0)
        return monthOf(j.toInt(), m.toInt())
    }

    // Last day of a month as days since 1.1.1970
    fun lastDayOfMonthIndex(monat: Int): Long = firstDayOfMonthIndex(monat + 1) - 1

    private fun firstDayOfMonthIndex(monat: Int): Long {
        val jahr = yearFor(monat)
        val m = monat - jahr * 12 + 1
        val j = (if (m <= 2) jahr - 1 else jahr).toLong()
        val aera = floorDivided(j, 400L)
        val yoe = j - aera * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return aera * 146097 + doe - 719468
    }

    // Chained series: tage ascending. Up to echtAb (exclusive) monthly values of the long series on the last day of their
    // month, converted to the real price (times faktor); from echtAb the real daily prices unchanged.
    class Verkettet(val tage: LongArray, val werte: DoubleArray, val echtAb: Long, val faktor: Double) {
        fun isMeasured(i: Int): Boolean = tage[i] >= echtAb
        // Number of points from the long series
        val vorlauf: Int get() = tage.indexOfFirst { it >= echtAb }
    }

    // Long monthly series up to the start of real daily prices, then the real prices. It is attached at the last price of the first
    // month in which both have a value: there long series * faktor = real price. From the long series come only
    // the months before that without a gap; real prices before the attachment day are dropped (at most one month). null without a common
    // month. Both series must measure the same thing (both with or both without returns, both nominal or both real).
    fun chainSeries(lang: Monatsreihe, tage: LongArray, kurse: DoubleArray): Verkettet? {
        if (tage.isEmpty() || tage.size != kurse.size) return null
        var anker = -1
        var ankerMonat = 0
        var i = 0
        while (i < tage.size) {
            val m = monthOfMonthIndex(tage[i])
            var ende = i
            while (ende + 1 < tage.size && monthOfMonthIndex(tage[ende + 1]) == m) ende++
            val l = lang.valueFor(m)
            if (l != null && l > 0.0 && kurse[ende] > 0.0) { anker = ende; ankerMonat = m; break }
            i = ende + 1
        }
        if (anker < 0) return null
        val faktor = kurse[anker] / lang.valueFor(ankerMonat)!!
        var erster = ankerMonat
        while (lang.valueFor(erster - 1) != null) erster--
        val vor = ankerMonat - erster
        val n = vor + tage.size - anker
        val t = LongArray(n)
        val w = DoubleArray(n)
        for (k in 0 until vor) { t[k] = lastDayOfMonthIndex(erster + k); w[k] = lang.valueFor(erster + k)!! * faktor }
        for (k in anker until tage.size) { t[vor + k - anker] = tage[k]; w[vor + k - anker] = kurse[k] }
        return Verkettet(t, w, tage[anker], faktor)
    }

    // ------------------------------------------------------------ Long view: mixes in annual steps, real

    // ROHSTOFFE: price index plus money market rate (approximation of fully collateralised futures, without roll yield).
    // AKTIEN_KLEIN_WERT: small-cap value of the USA, only with loaded Fama/French data (kleinWert in anlagen).
    enum class Anlage { AKTIEN_USA, AKTIEN_WELT, ANLEIHEN, GELDMARKT, GOLD, ROHSTOFFE, AKTIEN_KLEIN_WERT }

    // World without USA: a year counts from this many countries with a value
    const val MIN_LAENDER = 8
    const val USA = "USA"

    // Real return per year (fraction) from `von`, null for a gap
    class Jahre(val von: Int, val renditen: List<Double?>) {
        fun valueFor(jahr: Int): Double? = renditen.getOrNull(jahr - von)
    }

    // Real annual returns per asset. Stocks USA, bonds and money market: USA from HistorieJst. Stocks world: mean of the
    // other countries with a value in the year (each in its own currency and with its own inflation), from MIN_LAENDER countries.
    // Gold: price in December against December of the previous year, computed in purchasing power with the US price index.
    // kleinWert: nominal annual returns (fraction) of US small-cap value stocks per calendar year, see parseSmallValue.
    fun assetClassYears(jst: HistorieJst.Datei, d: Datei?, kleinWert: Map<Int, Double>? = null): Map<Anlage, Jahre> {
        val aus = LinkedHashMap<Anlage, Jahre>()
        val usa = jst.laender[USA]
        fun yearsFromJst(art: HistorieJst.Art): Jahre? {
            val l = usa ?: return null
            return l.reihen[art]?.let { Jahre(l.von, it) }
        }
        yearsFromJst(HistorieJst.Art.AKTIEN)?.let { aus[Anlage.AKTIEN_USA] = it }
        val uebrige = jst.laender.values.filter { it.a3 != USA && it.reihen[HistorieJst.Art.AKTIEN] != null }
        if (uebrige.isNotEmpty()) {
            val von = uebrige.minOf { it.von }
            val welt = (von..jst.ende).map { j ->
                val werte = uebrige.mapNotNull { l -> l.reihen[HistorieJst.Art.AKTIEN]?.getOrNull(j - l.von) }
                if (werte.size < MIN_LAENDER) null else werte.average()
            }
            if (welt.any { it != null }) aus[Anlage.AKTIEN_WELT] = Jahre(von, welt)
        }
        yearsFromJst(HistorieJst.Art.ANLEIHEN)?.let { aus[Anlage.ANLEIHEN] = it }
        yearsFromJst(HistorieJst.Art.ZINS)?.let { aus[Anlage.GELDMARKT] = it }
        val gold = d?.reihen?.get(Reihe.GOLD)
        val preise = d?.reihen?.get(Reihe.PREISE)
        if (gold != null && preise != null) {
            val je = annualReturns(realValue(gold, preise))
            if (je.isNotEmpty()) {
                val von = je.keys.first()
                aus[Anlage.GOLD] = Jahre(von, (von..je.keys.last()).map { je[it] })
            }
        }
        commoditiesWithInterest(d)?.let { r ->
            val je = if (preise != null) annualReturns(realValue(r, preise)) else emptyMap()
            if (je.isNotEmpty()) {
                val von = je.keys.first()
                aus[Anlage.ROHSTOFFE] = Jahre(von, (von..je.keys.last()).map { je[it] })
            }
        }
        if (kleinWert != null && preise != null) {
            val je = realSmallValue(kleinWert, preise)
            if (je.isNotEmpty()) {
                val von = je.keys.min()
                aus[Anlage.AKTIEN_KLEIN_WERT] = Jahre(von, (von..je.keys.max()).map { je[it] })
            }
        }
        return aus
    }

    // Commodities approximated: per month the price change of the World Bank's total index (spot) plus the monthly return of
    // Treasury bills. Fully collateralised futures yield roughly that, the roll result is missing. Nominal, from the first
    // month in which both series have a value, up to before the first gap.
    fun commoditiesWithInterest(d: Datei?): Monatsreihe? {
        val dd = d ?: return null
        val preis = withoutGaps(dd.reihen[Reihe.ROHSTOFFE] ?: return null)
        val bills = dd.reihen[Reihe.SCHATZWECHSEL] ?: return null
        if (preis.werte.size < 2) return null
        val aus = ArrayList<Double?>()
        var stand = 1.0
        aus += stand
        for (i in 1 until preis.werte.size) {
            val z = bills.valueFor(preis.ab + i) ?: break
            stand *= 1.0 + (preis.werte[i]!! / preis.werte[i - 1]!! - 1.0) + monthlyBillReturn(z)
            aus += stand
        }
        return Monatsreihe(preis.ab, aus)
    }

    // Annual returns of the small-cap value stocks (SMALL HiBM, value-weighted) from the section „Average Value Weighted
    // Returns -- Annual“ of the Fama/French file 6_Portfolios_2x3 (year, return in percent), as fractions per year.
    fun parseSmallValue(csv: String): Map<Int, Double> {
        val aus = LinkedHashMap<Int, Double>()
        var spalte = -1
        var im = false
        for (roh in csv.lineSequence()) {
            val zeile = roh.trim()
            if (!im) {
                if (zeile.contains("Value Weighted Returns", ignoreCase = true) && zeile.contains("Annual", ignoreCase = true)) im = true
                continue
            }
            val teile = zeile.split(',').map { it.trim() }
            if (spalte < 0) {
                if (teile.size > 1 && teile[0].isEmpty()) spalte = teile.indexOfFirst { it.equals("SMALL HiBM", ignoreCase = true) }
                continue
            }
            val jahr = teile[0].takeIf { it.length == 4 && it.all { c -> c.isDigit() } }?.toInt()
            if (jahr == null) { if (aus.isNotEmpty()) break else continue }
            val v = teile.getOrNull(spalte)?.toDoubleOrNull() ?: continue
            if (v <= -99.0) continue
            aus[jahr] = v / 100.0
        }
        return aus
    }

    // Real annual returns from nominal ones: through the price change December against December of the previous year
    fun realSmallValue(nominal: Map<Int, Double>, preise: Monatsreihe): Map<Int, Double> {
        val aus = LinkedHashMap<Int, Double>()
        for ((j, n) in nominal.toSortedMap()) {
            val a = preise.valueFor(monthOf(j - 1, 12)) ?: continue
            val b = preise.valueFor(monthOf(j, 12)) ?: continue
            if (a > 0.0) aus[j] = (1.0 + n) * a / b - 1.0
        }
        return aus
    }

    // Deepest drawdown on year-end levels: tiefe in percent (negative), hoch = year at whose end the peak was,
    // tief = year of the trough, erholt = year at whose end the peak was reached again (null: not up to the end).
    class Rueckgang(val tiefe: Double, val hoch: Int, val tief: Int, val erholt: Int?) {
        val jahreBisErholt: Int? get() = erholt?.let { it - hoch }
    }

    // Distribution of the real return per year (percent) over all periods of `jahre` years; verlust: share of the periods
    // with a real loss (0 to 1).
    class Haltedauer(
        val jahre: Int, val faelle: Int, val min: Double, val q1: Double, val median: Double, val q3: Double, val max: Double, val verlust: Double,
    )

    // verlauf: real wealth, 1 at the end of the year before `von`, then one level per year (length = years + 1).
    // rendite: geometric mean per year in percent.
    class Ergebnis(
        val von: Int, val bis: Int, val renditen: DoubleArray, val verlauf: DoubleArray, val rendite: Double,
        val rueckgang: Rueckgang?, val haltedauern: List<Haltedauer>,
    )

    val HALTEDAUERN = listOf(1, 5, 10, 20, 30)

    // Mix with fixed shares (sum 1), reset to the shares at the end of every year, without costs and taxes.
    // Computed over the longest gapless run of years in which every chosen asset has a value and which
    // ends in the last common year. null without such years or with invalid shares.
    fun assetMix(anlagen: Map<Anlage, Jahre>, anteile: Map<Anlage, Double>, dauern: List<Int> = HALTEDAUERN): Ergebnis? {
        val teile = anteile.filter { it.value > 0.0 }
        val summe = teile.values.sum()
        if (teile.isEmpty() || summe <= 0.0 || teile.keys.any { it !in anlagen }) return null
        val reihen = teile.map { (a, w) -> anlagen.getValue(a) to w / summe }
        fun mix(j: Int): Double? {
            var r = 0.0
            for ((reihe, w) in reihen) r += w * (reihe.valueFor(j) ?: return null)
            return r
        }
        val spaetestes = reihen.minOf { it.first.von + it.first.renditen.size - 1 }
        val fruehestes = reihen.maxOf { it.first.von }
        var bis = spaetestes
        while (bis >= fruehestes && mix(bis) == null) bis--
        if (bis < fruehestes) return null
        var von = bis
        while (von - 1 >= fruehestes && mix(von - 1) != null) von--
        val r = DoubleArray(bis - von + 1) { mix(von + it)!! }
        return resultFromReturns(von, r, dauern)
    }

    // Result from the annual returns of the mix from the year `von` (fractions, not percent)
    fun resultFromReturns(von: Int, r: DoubleArray, dauern: List<Int> = HALTEDAUERN): Ergebnis? {
        if (r.isEmpty()) return null
        val verlauf = DoubleArray(r.size + 1)
        verlauf[0] = 1.0
        for (i in r.indices) verlauf[i + 1] = verlauf[i] * (1.0 + r[i])
        if (verlauf.last() <= 0.0) return null
        val rendite = (verlauf.last().pow(1.0 / r.size) - 1.0) * 100.0
        return Ergebnis(von, von + r.size - 1, r, verlauf, rendite, declineOf(verlauf, von), dauern.mapNotNull { holdingPeriodStats(verlauf, it) })
    }

    // Excerpt of a result from year `von` to year `bis` (both inclusive), recomputed; null outside
    fun trimmedResult(e: Ergebnis, von: Int, bis: Int, dauern: List<Int> = HALTEDAUERN): Ergebnis? {
        if (von > bis || von < e.von || bis > e.bis) return null
        if (von == e.von && bis == e.bis) return e
        return resultFromReturns(von, e.renditen.copyOfRange(von - e.von, bis - e.von + 1), dauern)
    }

    // verlauf[0] applies at the end of the year von - 1
    fun declineOf(verlauf: DoubleArray, von: Int): Rueckgang? {
        var hoch = 0
        var tiefe = 0.0
        var bestHoch = 0
        var bestTief = 0
        for (i in verlauf.indices) {
            if (verlauf[i] >= verlauf[hoch]) hoch = i
            val d = verlauf[i] / verlauf[hoch] - 1.0
            if (d < tiefe) { tiefe = d; bestHoch = hoch; bestTief = i }
        }
        if (tiefe >= 0.0) return null
        val erholt = (bestTief + 1 until verlauf.size).firstOrNull { verlauf[it] >= verlauf[bestHoch] }
        return Rueckgang(tiefe * 100.0, von - 1 + bestHoch, von - 1 + bestTief, erholt?.let { von - 1 + it })
    }

    fun holdingPeriodStats(verlauf: DoubleArray, jahre: Int): Haltedauer? {
        val n = verlauf.size - jahre
        if (jahre < 1 || n < 1) return null
        val werte = DoubleArray(n) { ((verlauf[it + jahre] / verlauf[it]).pow(1.0 / jahre) - 1.0) * 100.0 }
        werte.sort()
        return Haltedauer(
            jahre, n, werte.first(), quantileOfSorted(werte, 0.25), quantileOfSorted(werte, 0.5), quantileOfSorted(werte, 0.75), werte.last(),
            werte.count { it < 0.0 }.toDouble() / n,
        )
    }

    // Quantile of a sorted series, linear between the neighbours
    private fun quantileOfSorted(sortiert: DoubleArray, q: Double): Double {
        val pos = q * (sortiert.size - 1)
        val i = floor(pos).toInt().coerceIn(0, sortiert.size - 1)
        val j = min(i + 1, sortiert.size - 1)
        return sortiert[i] + (sortiert[j] - sortiert[i]) * (pos - i)
    }

    // Components of a preset; bonds are long US government bonds, money market is Treasury bills
    enum class Teil { AKTIEN, ANLEIHEN, GELDMARKT, GOLD, ROHSTOFFE, KLEIN_WERT }

    // Presets of the display: shares in percent (sum 100). naeherungen: keys of the approximations the display names behind
    // the info symbol (ROH: commodities with interest, MITTEL: medium bonds as a mix, KURZ: short bonds as
    // money market, KLEIN: small-cap value from the Fama/French data).
    class Vorgabe(val name: String, val prozent: Map<Teil, Double>, val naeherungen: List<String> = emptyList()) {
        constructor(name: String, aktien: Int, anleihen: Int, geldmarkt: Int, gold: Int) : this(
            name, mapOf(Teil.AKTIEN to aktien.toDouble(), Teil.ANLEIHEN to anleihen.toDouble(), Teil.GELDMARKT to geldmarkt.toDouble(), Teil.GOLD to gold.toDouble()),
        )

        val aktien: Int get() = (prozent[Teil.AKTIEN] ?: 0.0).roundToInt()
        val anleihen: Int get() = (prozent[Teil.ANLEIHEN] ?: 0.0).roundToInt()
        val geldmarkt: Int get() = (prozent[Teil.GELDMARKT] ?: 0.0).roundToInt()
        val gold: Int get() = (prozent[Teil.GOLD] ?: 0.0).roundToInt()

        fun sharesOf(aktien: Anlage): Map<Anlage, Double> {
            val aus = LinkedHashMap<Anlage, Double>()
            for (t in Teil.entries) {
                val w = prozent[t] ?: continue
                if (w <= 0.0) continue
                aus[when (t) {
                    Teil.AKTIEN -> aktien; Teil.ANLEIHEN -> Anlage.ANLEIHEN; Teil.GELDMARKT -> Anlage.GELDMARKT
                    Teil.GOLD -> Anlage.GOLD; Teil.ROHSTOFFE -> Anlage.ROHSTOFFE; Teil.KLEIN_WERT -> Anlage.AKTIEN_KLEIN_WERT
                }] = w / 100.0
            }
            return aus
        }
    }

    // All Weather: 30 % stocks, 40 % long and 15 % medium bonds, 7.5 % each of gold and commodities. Medium bonds do not exist as a
    // series and are represented half each by long bonds and money market.
    // Golden Butterfly: 20 % each of stocks, small-cap value, long bonds, short bonds (as money market) and gold.
    val VORGABEN = listOf(
        Vorgabe("A100", 100, 0, 0, 0), Vorgabe("A80", 80, 20, 0, 0), Vorgabe("A60", 60, 40, 0, 0), Vorgabe("A40", 40, 60, 0, 0),
        Vorgabe("GOLD10", 60, 30, 0, 10), Vorgabe("VIER", 25, 25, 25, 25),
        Vorgabe(
            "ALLWEATHER", mapOf(Teil.AKTIEN to 30.0, Teil.ANLEIHEN to 47.5, Teil.GELDMARKT to 7.5, Teil.GOLD to 7.5, Teil.ROHSTOFFE to 7.5),
            listOf("ROH", "MITTEL"),
        ),
        Vorgabe(
            "GOLDEN", mapOf(Teil.AKTIEN to 20.0, Teil.KLEIN_WERT to 20.0, Teil.ANLEIHEN to 20.0, Teil.GELDMARKT to 20.0, Teil.GOLD to 20.0),
            listOf("KURZ", "KLEIN"),
        ),
    )
}
