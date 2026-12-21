package app.tryfolio.engine

import kotlin.math.abs

// Pros and cons for commodities (0.78): per commodity group a fixed list of drivers, each from a measurable quantity
// that the app already loads. A driver supports the price, weighs on it or is neutral; the thresholds are below as
// constants. A driver without a value is missing from the result, nothing is estimated or substituted.
//
// Driver, measured quantity, rule:
//   REALZINS       Yield of inflation-protected US bonds, 10 years (FRED DFII10). Change over 63 trading days (about
//                  three months): from -0,15 points supports, from +0,15 points weighs. Precious metals pay no interest.
//   INFLATION      Inflation expectation from bonds, 10 years (FRED T10YIE). Change over 63 trading days: from +0,10 points
//                  supports, from -0,10 points weighs.
//   DOLLAR         Dollar index (DX-Y.NYB). Change over 63 trading days: from -2 % supports, from +2 % weighs. Commodities
//                  are traded in dollars.
//   POSITIONIERUNG Net position of speculators (CFTC) as rank over three years (0 to 100): from 90 weighs (everyone is
//                  already in), up to 10 supports.
//   TREND          Price against the average of the last 200 trading days: from +2 % supports, from -2 % weighs.
//   SAISON         Current calendar month in the own price history (at least 10 years): positive in at least 65 % of years
//                  and positive on average supports, in at most 35 % and negative on average weighs.
//   LAGER          US stocks of the EIA against the five-year average of the same week: from -5 % supports, from +5 % weighs.
//   BOERSENLAGER   Stocks of the metal exchange against the previous month: from -10 % supports, from +10 % weighs.
//   TERMINKURVE    Spread from the nearest to the later contract, annualized: from +2 % (near delivery more expensive,
//                  backwardation) supports, from -10 % (steep contango) weighs.
//   ENSO           El Nino or La Nina according to NOAA with the typical price effect per commodity (Enso.WIRKUNG_*).
//   KONJUNKTUR     Recession probability of the New York Fed for the USA: from 30 % weighs, up to 10 % supports.
//   OPEC           Crude oil production of OPEC+ against the same month a year earlier (EIA): from +2 % weighs, from -2 % supports.
//   WELTLAGER      Commercial oil stocks of the OECD against the same month a year earlier (EIA): from +2 % weighs, from -2 % supports.
object RohstoffWaage {

    enum class Gruppe { EDELMETALL, ENERGIE, INDUSTRIEMETALL, AGRAR, KORB }

    enum class Treiber { REALZINS, INFLATION, DOLLAR, POSITIONIERUNG, TREND, SAISON, LAGER, BOERSENLAGER, TERMINKURVE, ENSO, KONJUNKTUR, OPEC, WELTLAGER }

    enum class Richtung { STUETZT, BELASTET, NEUTRAL }

    const val FENSTER_TAGE = 63
    const val REALZINS_PUNKTE = 0.15
    const val INFLATION_PUNKTE = 0.10
    const val DOLLAR_PROZENT = 2.0
    const val POSITION_HOCH = 90
    const val POSITION_TIEF = 10
    const val TREND_TAGE = 200
    const val TREND_PROZENT = 2.0
    const val SAISON_JAHRE = 10
    const val SAISON_STARK = 0.65
    const val SAISON_SCHWACH = 0.35
    const val LAGER_PROZENT = 5.0
    const val BOERSENLAGER_PROZENT = 10.0
    const val KURVE_BACKWARDATION = 2.0
    const val KURVE_CONTANGO = -10.0
    const val REZESSION_HOCH = 30.0
    const val REZESSION_TIEF = 10.0
    const val FOERDERUNG_PROZENT = 2.0

    // Group per commodity key from Rohstoffe.schluessel; null if the security is not a commodity with its own price
    // (funds of mining stocks).
    fun groupFor(schluessel: String): Gruppe? = when (schluessel) {
        "GOLD", "SILBER", "PLATIN", "PALLADIUM" -> Gruppe.EDELMETALL
        "OEL", "GAS" -> Gruppe.ENERGIE
        "KUPFER" -> Gruppe.INDUSTRIEMETALL
        "WEIZEN", "MAIS", "KAFFEE", "KAKAO", "ZUCKER" -> Gruppe.AGRAR
        "KORB" -> Gruppe.KORB
        else -> null
    }

    // Drivers per group in display order. Silver, platinum and palladium are also industrial metals: for them
    // the economy counts additionally.
    fun widgetDrivers(schluessel: String): List<Treiber> = when (groupFor(schluessel)) {
        Gruppe.EDELMETALL -> listOf(Treiber.REALZINS, Treiber.DOLLAR, Treiber.INFLATION, Treiber.POSITIONIERUNG, Treiber.TREND, Treiber.SAISON) +
            if (schluessel == "GOLD") emptyList() else listOf(Treiber.KONJUNKTUR)
        Gruppe.ENERGIE -> listOf(Treiber.LAGER, Treiber.TERMINKURVE) +
            (if (schluessel == "OEL") listOf(Treiber.OPEC, Treiber.WELTLAGER, Treiber.KONJUNKTUR) else listOf(Treiber.ENSO)) +
            listOf(Treiber.DOLLAR, Treiber.POSITIONIERUNG, Treiber.TREND, Treiber.SAISON)
        Gruppe.INDUSTRIEMETALL -> listOf(Treiber.BOERSENLAGER, Treiber.TERMINKURVE, Treiber.KONJUNKTUR, Treiber.DOLLAR, Treiber.POSITIONIERUNG, Treiber.TREND, Treiber.SAISON)
        Gruppe.AGRAR -> listOf(Treiber.ENSO, Treiber.DOLLAR, Treiber.POSITIONIERUNG, Treiber.TREND, Treiber.SAISON)
        Gruppe.KORB -> listOf(Treiber.DOLLAR, Treiber.TREND)
        null -> emptyList()
    }

    // Weight on the scale: 3 for the group's main driver, 2 for strong, 1 for weak drivers
    fun weightOf(schluessel: String, t: Treiber): Int = when (t) {
        Treiber.REALZINS -> if (schluessel == "GOLD") 3 else 2
        Treiber.LAGER, Treiber.BOERSENLAGER -> 3
        Treiber.DOLLAR, Treiber.POSITIONIERUNG, Treiber.TREND, Treiber.TERMINKURVE, Treiber.OPEC -> 2
        Treiber.ENSO -> if (groupFor(schluessel) == Gruppe.AGRAR) 2 else 1
        Treiber.INFLATION, Treiber.SAISON, Treiber.KONJUNKTUR, Treiber.WELTLAGER -> 1
    }

    // Key of the market in Positionierung.MAERKTE
    fun cotMarket(schluessel: String): String? = when (schluessel) {
        "GOLD" -> "gold"; "SILBER" -> "silber"; "PLATIN" -> "platin"; "PALLADIUM" -> "palladium"; "KUPFER" -> "kupfer"
        "OEL" -> "oel"; "GAS" -> "gas"; "WEIZEN" -> "weizen"; "MAIS" -> "mais"; "KAFFEE" -> "kaffee"; "KAKAO" -> "kakao"; "ZUCKER" -> "zucker"
        else -> null
    }

    // Key of the commodity in Enso.WIRKUNG_NINO and WIRKUNG_NINA
    fun ensoKey(schluessel: String): String? = when (schluessel) {
        "GAS" -> "erdgas"; "WEIZEN" -> "weizen"; "MAIS" -> "mais"; "KAFFEE" -> "kaffee"; "KAKAO" -> "kakao"; "ZUCKER" -> "zucker"
        else -> null
    }

    // Price effect of the current ENSO phase on the commodity: +1 rather higher, -1 rather lower, null without a known effect
    fun ensoEffect(schluessel: String, phase: Int): Int? {
        val k = ensoKey(schluessel) ?: return null
        val liste = if (phase > 0) Enso.WIRKUNG_NINO else if (phase < 0) Enso.WIRKUNG_NINA else return null
        return liste.firstOrNull { it.schluessel == k }?.richtung
    }

    // A measurement: value, comparison quantity (change, rank, share; different per driver) and state in milliseconds.
    class Messung(val wert: Double, val vergleich: Double, val stand: Long, val zusatz: Double? = null)

    // Everything the page has loaded; null or empty if the source returned nothing.
    class Eingaben(
        // Daily series as (day since 1970, value), oldest first
        val realzins: List<Pair<Long, Double>> = emptyList(),
        val inflation: List<Pair<Long, Double>> = emptyList(),
        val dollar: List<Pair<Long, Double>> = emptyList(),
        // Closing prices of the commodity itself, as long as available
        val kurse: List<Pair<Long, Double>> = emptyList(),
        // Rank of the net position over three years (0 to 100), share of open contracts in percent, state
        val positionRang: Int? = null, val positionAnteil: Double? = null, val positionStand: Long = 0L,
        // Deviation of US stocks from the five-year average in percent, state (day since 1970)
        val lagerAbweichung: Double? = null, val lagerTag: Long = 0L,
        // Change of the exchange stocks against the previous month in percent, stock level, state (day since 1970)
        val boersenlagerAenderung: Double? = null, val boersenlager: Double = 0.0, val boersenlagerTag: Long = 0L,
        // Annualized spread of the futures curve in percent (Eingepreist.spanne), state in milliseconds
        val kurvenSpanne: Double? = null, val kurveStand: Long = 0L,
        // ENSO: +1 El Nino, -1 La Nina, 0 neutral; latest index; state in milliseconds
        val ensoPhase: Int? = null, val ensoIndex: Double? = null, val ensoStand: Long = 0L,
        // Recession probability in percent and first day of its month in milliseconds
        val rezession: Double? = null, val rezessionStand: Long = 0L,
        // Crude oil of OPEC+ and stocks of the OECD: value, change against the same month a year earlier in percent, first day of the month in ms
        val opecPlus: Messung? = null, val oecdLager: Messung? = null,
        // Today's day since 1970 (for the calendar month of seasonality)
        val heute: Long = 0L,
    )

    // A point of the scale. wert and vergleich in the unit of the driver (see header), stand in milliseconds.
    data class Punkt(val treiber: Treiber, val richtung: Richtung, val wert: Double, val vergleich: Double, val stand: Long, val gewicht: Int, val zusatz: Double? = null)

    private const val TAG_MS = 86_400_000L

    // The value is rounded to six decimals so that calculation residue at the threshold decides nothing.
    private fun directionOf(wert: Double, stuetztAb: Double, belastetAb: Double, steigendStuetzt: Boolean): Richtung = roundedDirection(Math.round(wert * 1e6) / 1e6, stuetztAb, belastetAb, steigendStuetzt)

    private fun roundedDirection(v: Double, stuetztAb: Double, belastetAb: Double, steigendStuetzt: Boolean): Richtung = when {
        steigendStuetzt && v >= stuetztAb -> Richtung.STUETZT
        steigendStuetzt && v <= belastetAb -> Richtung.BELASTET
        !steigendStuetzt && v <= stuetztAb -> Richtung.STUETZT
        !steigendStuetzt && v >= belastetAb -> Richtung.BELASTET
        else -> Richtung.NEUTRAL
    }

    // Last value and the value tage entries before; null if the series is too short.
    internal fun versusEarlier(reihe: List<Pair<Long, Double>>, tage: Int = FENSTER_TAGE): Triple<Double, Double, Long>? {
        val r = reihe.filter { it.second.isFinite() }
        if (r.size <= tage) return null
        return Triple(r.last().second, r[r.size - 1 - tage].second, r.last().first)
    }

    // Distance of the last price to the average of the last 200 closing prices in percent; null with fewer prices.
    fun trendDistance(kurse: List<Pair<Long, Double>>): Triple<Double, Double, Long>? {
        val r = kurse.filter { it.second.isFinite() && it.second > 0 }
        if (r.size < TREND_TAGE) return null
        val schnitt = r.takeLast(TREND_TAGE).sumOf { it.second } / TREND_TAGE
        return Triple(r.last().second, (r.last().second / schnitt - 1) * 100, r.last().first)
    }

    // Calendar month of day heute in the price history: mean monthly return in percent, share of positive years,
    // number of years; null with fewer than SAISON_JAHRE.
    fun seasonalStats(kurse: List<Pair<Long, Double>>, heute: Long): Kursmuster.Wert? {
        val r = kurse.filter { it.second.isFinite() && it.second > 0 }
        if (r.size < 250) return null
        val enden = Kursmuster.monthEndValues(LongArray(r.size) { r[it].first }, DoubleArray(r.size) { r[it].second })
        val w = Kursmuster.seasonalStats(Kursmuster.monthReturns(enden))[java.time.LocalDate.ofEpochDay(heute).monthValue - 1]
        return w.takeIf { it.anzahl >= SAISON_JAHRE }
    }

    // The commodity's points in the order of widgetDrivers(); drivers without a measurement are missing.
    fun evaluate(schluessel: String, e: Eingaben): List<Punkt> = widgetDrivers(schluessel).mapNotNull { t ->
        val g = weightOf(schluessel, t)
        when (t) {
            Treiber.REALZINS -> versusEarlier(e.realzins)?.let { (jetzt, vor, tag) ->
                Punkt(t, directionOf(jetzt - vor, -REALZINS_PUNKTE, REALZINS_PUNKTE, steigendStuetzt = false), jetzt, jetzt - vor, tag * TAG_MS, g)
            }
            Treiber.INFLATION -> versusEarlier(e.inflation)?.let { (jetzt, vor, tag) ->
                Punkt(t, directionOf(jetzt - vor, INFLATION_PUNKTE, -INFLATION_PUNKTE, steigendStuetzt = true), jetzt, jetzt - vor, tag * TAG_MS, g)
            }
            Treiber.DOLLAR -> versusEarlier(e.dollar)?.takeIf { it.second > 0 }?.let { (jetzt, vor, tag) ->
                val p = (jetzt / vor - 1) * 100
                Punkt(t, directionOf(p, -DOLLAR_PROZENT, DOLLAR_PROZENT, steigendStuetzt = false), jetzt, p, tag * TAG_MS, g)
            }
            Treiber.POSITIONIERUNG -> e.positionRang?.let { rang ->
                val r = if (rang >= POSITION_HOCH) Richtung.BELASTET else if (rang <= POSITION_TIEF) Richtung.STUETZT else Richtung.NEUTRAL
                Punkt(t, r, e.positionAnteil ?: 0.0, rang.toDouble(), e.positionStand, g)
            }
            Treiber.TREND -> trendDistance(e.kurse)?.let { (kurs, abstand, tag) ->
                Punkt(t, directionOf(abstand, TREND_PROZENT, -TREND_PROZENT, steigendStuetzt = true), kurs, abstand, tag * TAG_MS, g)
            }
            Treiber.SAISON -> seasonalStats(e.kurse, e.heute)?.let { w ->
                val anteil = w.positiv.toDouble() / w.anzahl
                val r = when {
                    anteil >= SAISON_STARK && w.mittel > 0 -> Richtung.STUETZT
                    anteil <= SAISON_SCHWACH && w.mittel < 0 -> Richtung.BELASTET
                    else -> Richtung.NEUTRAL
                }
                Punkt(t, r, w.mittel, w.positiv.toDouble(), e.heute * TAG_MS, g, zusatz = w.anzahl.toDouble())
            }
            Treiber.LAGER -> e.lagerAbweichung?.let { a ->
                Punkt(t, directionOf(a, -LAGER_PROZENT, LAGER_PROZENT, steigendStuetzt = false), a, a, e.lagerTag * TAG_MS, g)
            }
            Treiber.BOERSENLAGER -> e.boersenlagerAenderung?.let { a ->
                Punkt(t, directionOf(a, -BOERSENLAGER_PROZENT, BOERSENLAGER_PROZENT, steigendStuetzt = false), e.boersenlager, a, e.boersenlagerTag * TAG_MS, g)
            }
            Treiber.TERMINKURVE -> e.kurvenSpanne?.let { s ->
                Punkt(t, directionOf(s, KURVE_BACKWARDATION, KURVE_CONTANGO, steigendStuetzt = true), s, s, e.kurveStand, g)
            }
            Treiber.ENSO -> e.ensoPhase?.let { phase ->
                val w = ensoEffect(schluessel, phase) ?: return@let null
                Punkt(t, if (w > 0) Richtung.STUETZT else Richtung.BELASTET, e.ensoIndex ?: 0.0, phase.toDouble(), e.ensoStand, g)
            }
            Treiber.KONJUNKTUR -> e.rezession?.let { p ->
                Punkt(t, directionOf(p, REZESSION_TIEF, REZESSION_HOCH, steigendStuetzt = false), p, p, e.rezessionStand, g)
            }
            Treiber.OPEC -> e.opecPlus?.let { m ->
                Punkt(t, directionOf(m.vergleich, -FOERDERUNG_PROZENT, FOERDERUNG_PROZENT, steigendStuetzt = false), m.wert, m.vergleich, m.stand, g)
            }
            Treiber.WELTLAGER -> e.oecdLager?.let { m ->
                Punkt(t, directionOf(m.vergleich, -FOERDERUNG_PROZENT, FOERDERUNG_PROZENT, steigendStuetzt = false), m.wert, m.vergleich, m.stand, g)
            }
        }
    }

    // Scale from the weights: +100 only supporting, -100 only weighing; null without a supporting or weighing point.
    // The levels are those of BullBear.
    fun balanceScale(punkte: List<Punkt>): BullBear.Waage? {
        val plus = punkte.filter { it.richtung == Richtung.STUETZT }.sumOf { it.gewicht }.toDouble()
        val minus = punkte.filter { it.richtung == Richtung.BELASTET }.sumOf { it.gewicht }.toDouble()
        if (plus + minus <= 0.0) return null
        val wert = Math.round((plus - minus) / (plus + minus) * 100).toInt()
        val stufe = when {
            wert <= -50 -> BullBear.Stufe.KLAR_DAGEGEN
            wert < -15 -> BullBear.Stufe.EHER_DAGEGEN
            wert <= 15 -> BullBear.Stufe.AUSGEWOGEN
            wert < 50 -> BullBear.Stufe.EHER_DAFUER
            else -> BullBear.Stufe.KLAR_DAFUER
        }
        return BullBear.Waage(wert, stufe, plus, minus)
    }

    // ------------------------------------------------------------ Signals from the price

    // Price signals that apply to every security with daily prices: trend, breakout, distance to high and low, volatility.
    // trend: distance to the 200-day line in percent (null with too few prices). hoch and tief: distance to the highest and
    // lowest close of the last 252 trading days in percent (hoch <= 0, tief >= 0). durchbruch: +1 if the last
    // close is above all of the 20 trading days before, -1 below, 0 otherwise. vola: volatility of the last 20 trading days
    // annualized in percent, volaJahr the same over 252 days.
    data class Kurssignale(val trend: Double?, val hoch: Double, val tief: Double, val durchbruch: Int, val vola: Double?, val volaJahr: Double?, val stand: Long)

    const val JAHR_TAGE = 252
    const val DURCHBRUCH_TAGE = 20

    private fun fluctuationOf(kurse: List<Double>): Double? {
        if (kurse.size < 3) return null
        val r = kurse.zipWithNext().mapNotNull { (a, b) -> if (a > 0 && b > 0) kotlin.math.ln(b / a) else null }
        if (r.size < 2) return null
        val m = r.average()
        val v = r.sumOf { (it - m) * (it - m) } / (r.size - 1)
        return kotlin.math.sqrt(v) * kotlin.math.sqrt(JAHR_TAGE.toDouble()) * 100
    }

    fun priceSignals(kurse: List<Pair<Long, Double>>): Kurssignale? {
        val r = kurse.filter { it.second.isFinite() && it.second > 0 }
        if (r.size < DURCHBRUCH_TAGE + 2) return null
        val letzter = r.last().second
        val jahr = r.takeLast(JAHR_TAGE).map { it.second }
        val davor = r.dropLast(1).takeLast(DURCHBRUCH_TAGE).map { it.second }
        val durchbruch = if (letzter > davor.max()) 1 else if (letzter < davor.min()) -1 else 0
        return Kurssignale(
            trend = trendDistance(r)?.second, hoch = (letzter / jahr.max() - 1) * 100, tief = (letzter / jahr.min() - 1) * 100,
            durchbruch = durchbruch, vola = fluctuationOf(r.takeLast(DURCHBRUCH_TAGE + 1).map { it.second }),
            volaJahr = if (r.size > JAHR_TAGE) fluctuationOf(jahr) else null, stand = r.last().first * TAG_MS,
        )
    }

    // Volatility recently clearly above (+1) or below (-1) that of the year, otherwise 0
    fun volatilityLevel(s: Kurssignale): Int {
        val kurz = s.vola ?: return 0
        val lang = s.volaJahr ?: return 0
        if (lang <= 0) return 0
        return if (kurz >= lang * 1.5) 1 else if (kurz <= lang * 0.67) -1 else 0
    }

    // Is the distance to the yearly high (or low) small enough to count as "at the high" (at most 2 %)?
    fun isAtHigh(s: Kurssignale): Boolean = abs(s.hoch) <= 2.0
    fun isAtLow(s: Kurssignale): Boolean = abs(s.tief) <= 2.0
}
