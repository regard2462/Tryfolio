package app.tryfolio.engine

import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.Optionsrechner.Bein
import app.tryfolio.engine.Optionsrechner.Vorlage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

// Pure calculation around the options calculator: expectation per template, free expiry date (contracts from the
// neighboring dates), profit range for the key statement and the plan for the portfolio (warrant per bought option,
// sold option per sold one, stock leg).
object OptionsrechnerPlan {

    private const val TAG_S = 86_400L
    private const val JAHR_S = 365.0 * TAG_S
    private val zone = java.time.ZoneId.of("Europe/Berlin")

    // ------------------------------------------------------------ Expectation

    enum class Erwartung { STEIGT, FAELLT, SEITWAERTS, BEWEGUNG, ABSICHERN }

    // Each template belongs to exactly one expectation, EIGENE to none.
    fun expectationOf(v: Vorlage): Erwartung? = when (v) {
        Vorlage.LONG_CALL, Vorlage.BULL_CALL_SPREAD, Vorlage.CASH_SECURED_PUT -> Erwartung.STEIGT
        Vorlage.LONG_PUT, Vorlage.BEAR_PUT_SPREAD -> Erwartung.FAELLT
        Vorlage.COVERED_CALL, Vorlage.IRON_CONDOR, Vorlage.BUTTERFLY -> Erwartung.SEITWAERTS
        Vorlage.STRADDLE, Vorlage.STRANGLE -> Erwartung.BEWEGUNG
        Vorlage.COLLAR, Vorlage.SCHUTZ_PUT -> Erwartung.ABSICHERN
        Vorlage.EIGENE -> null
    }

    fun matchingTemplates(e: Erwartung): List<Vorlage> = Vorlage.entries.filter { expectationOf(it) == e }

    // ------------------------------------------------------------ Start with a sold option

    // Prefill from a row „Optionen verkaufen“: the call on held shares or the put with money set aside
    // for this strike and expiry (seconds).
    data class Start(val call: Boolean, val strike: Double, val verfall: Long)

    fun initialTemplate(s: Start): Vorlage = if (s.call) Vorlage.COVERED_CALL else Vorlage.CASH_SECURED_PUT

    fun initialLegs(s: Start): List<Optionsrechner.Leg> =
        if (s.call) listOf(Optionsrechner.Leg(Art.AKTIE, 1, 0.0), Optionsrechner.Leg(Art.CALL, -1, s.strike))
        else listOf(Optionsrechner.Leg(Art.PUT, -1, s.strike))

    // The start only applies if the chain carries the contract.
    fun isStartValid(s: Start?, kontrakte: List<Kontrakt>): Boolean =
        s != null && kontrakte.any { it.verfall == s.verfall && it.call == s.call && it.strike == s.strike }

    // ------------------------------------------------------------ Free expiry date

    // Expiry dates that are not over yet (seconds, ascending).
    fun eventsOf(kontrakte: List<Kontrakt>, gelistet: List<Long>, jetztS: Long): List<Long> =
        (kontrakte.map { it.verfall } + gelistet).filter { it > jetztS - TAG_S / 2 }.distinct().sorted()

    // Implied volatility of a strike for a date between two dates: the variance (volatility
    // squared times term) is connected linearly over time. Outside the dates the nearest applies.
    // null if the strike has no volatility in any date.
    fun freeIv(kontrakte: List<Kontrakt>, call: Boolean, strike: Double, verfall: Long, jetztS: Long): Double? {
        val ks = kontrakte.filter { it.call == call && it.strike == strike && it.iv in Optionsrechner.IV_MIN..5.0 && it.verfall > jetztS }
            .groupBy { it.verfall }.map { (v, l) -> v to l.map { it.iv }.average() }
        if (ks.isEmpty()) return null
        val unten = ks.filter { it.first <= verfall }.maxByOrNull { it.first }
        val oben = ks.filter { it.first > verfall }.minByOrNull { it.first }
        if (unten != null && oben != null) {
            val t1 = (unten.first - jetztS) / JAHR_S
            val t2 = (oben.first - jetztS) / JAHR_S
            val t = max((verfall - jetztS) / JAHR_S, 1.0 / 365.0)
            val w1 = unten.second * unten.second * t1
            val w2 = oben.second * oben.second * t2
            val w = w1 + (w2 - w1) * (t - t1) / (t2 - t1)
            return sqrt(max(w, 1e-12) / t)
        }
        return (unten ?: oben ?: ks.minBy { abs(it.first - verfall) }).second
    }

    // Contracts for a date without an exchange date: strikes from the nearest date, volatility per strike
    // from freeIv, price per Black-Scholes (last price). Empty without dates.
    fun freeOnes(kurs: Double, kontrakte: List<Kontrakt>, verfall: Long, jetztS: Long): List<Kontrakt> {
        val gelistet = kontrakte.map { it.verfall }.filter { it > jetztS }.distinct()
        val nah = gelistet.minByOrNull { abs(it - verfall) } ?: return emptyList()
        val basis = kontrakte.filter { it.verfall == nah }
        val ersatz = Optionsrechner.atmImpliedVolatility(kurs, kontrakte, nah) ?: 0.30
        val t = max(Optionsrechner.daysOf(verfall, jetztS), 0) / 365.0
        return basis.map { it.call to it.strike }.distinct().mapNotNull { (call, strike) ->
            val iv = freeIv(kontrakte, call, strike, verfall, jetztS) ?: ersatz
            val preis = Pricing.blackScholes(kurs, strike, t, iv, call).price
            if (preis <= 0.0) null else Kontrakt(call, strike, verfall, preis, 0.0, 0.0, 0L, 0L, iv)
        }
    }

    // Earliest and latest selectable days for an own date (seconds, midnight UTC): from tomorrow to the
    // latest listed date plus two years.
    fun dateBounds(termine: List<Long>, jetztS: Long): Pair<Long, Long> {
        val morgen = (jetztS / TAG_S + 1) * TAG_S
        val letzter = termine.maxOrNull() ?: jetztS
        return morgen to (letzter / TAG_S + 730) * TAG_S
    }

    // ------------------------------------------------------------ Key statement

    sealed interface Gewinn {
        data class Ueber(val a: Double) : Gewinn
        data class Unter(val a: Double) : Gewinn
        data class Zwischen(val a: Double, val b: Double) : Gewinn
        data class Ausserhalb(val a: Double, val b: Double) : Gewinn
        data object Immer : Gewinn
        data object Nie : Gewinn
    }

    // Price ranges at expiry in which the strategy is in profit.
    fun profitRange(beine: List<Bein>, roots: List<Double> = Optionsrechner.breakEven(beine)): Gewinn {
        val punkte = listOf(0.0) + roots
        val positiv = ArrayList<Pair<Double, Double?>>()
        for (i in punkte.indices) {
            val von = punkte[i]
            val bis = punkte.getOrNull(i + 1)
            val probe = if (bis == null) max(von * 1.5, von + 1.0) else (von + bis) / 2
            if (Optionsrechner.profitAtExpiry(beine, probe) > 1e-9) {
                val letzt = positiv.lastOrNull()
                if (letzt != null && letzt.second == von) positiv[positiv.size - 1] = letzt.first to bis else positiv += von to bis
            }
        }
        return when {
            positiv.isEmpty() -> Gewinn.Nie
            positiv.size == 1 -> {
                val (von, bis) = positiv[0]
                when {
                    von <= 0.0 && bis == null -> Gewinn.Immer
                    von <= 0.0 -> Gewinn.Unter(bis!!)
                    bis == null -> Gewinn.Ueber(von)
                    else -> Gewinn.Zwischen(von, bis)
                }
            }
            else -> {
                val a = positiv[0]
                val b = positiv.last()
                if (a.first <= 0.0 && b.second == null) Gewinn.Ausserhalb(a.second!!, b.first) else Gewinn.Zwischen(a.first, a.second ?: b.first)
            }
        }
    }

    // ------------------------------------------------------------ Purchase

    // One part of the strategy for the portfolio: stueck are shares or options (contracts times 100), sold negative.
    data class Teil(val art: Art, val stueck: Int, val strike: Double, val verfall: Long, val iv: Double, val preis: Double) {
        val verkauft: Boolean get() = stueck < 0
    }

    sealed interface Plan {
        data object Keiner : Plan
        // Sold shares: the portfolio does not handle short sales.
        data object Leerverkauf : Plan
        data class Kaufbar(val teile: List<Teil>) : Plan
    }

    const val STUECK_JE_KONTRAKT = 100

    // Time (ms) until which the warrant is traded: 17:30 on the expiry day.
    fun syncProcedure(verfall: Long): Long =
        java.time.LocalDate.ofEpochDay(verfall / TAG_S).atTime(17, 30).atZone(zone).toInstant().toEpochMilli()

    // Volatility at which the formula hits the price of the contract (bisection). null if price of the underlying, price or
    // remaining term are missing or the price is below the intrinsic value or above the underlying price.
    internal fun matchingVolatility(teil: Teil, spot: Double, jahre: Double): Double? {
        if (!(spot > 0.0) || !(teil.preis > 0.0) || !(jahre > 0.0)) return null
        val call = teil.art == Art.CALL
        fun priceFor(v: Double) = Pricing.blackScholes(spot, teil.strike, jahre, v, call).price
        var lo = 0.01
        var hi = 5.0
        if (priceFor(lo) > teil.preis || priceFor(hi) < teil.preis) return null
        repeat(60) {
            val m = (lo + hi) / 2
            if (priceFor(m) < teil.preis) lo = m else hi = m
        }
        return (lo + hi) / 2
    }

    // Plan of the strategy. None: no price, no contract, expiry past or currency not matching.
    // Short sale: sold shares. Sold options are created by the portfolio as writer positions (StillhalterDepot
    // checks the cover on creation).
    fun planOf(beine: List<Bein>?, verfall: Long, jetztMs: Long, waehrungPasst: Boolean): Plan {
        if (beine.isNullOrEmpty() || !waehrungPasst) return Plan.Keiner
        if (syncProcedure(verfall) <= jetztMs) return Plan.Keiner
        if (beine.any { it.art != Art.AKTIE && !(it.preis > 0.0) }) return Plan.Keiner
        if (beine.any { it.art == Art.AKTIE && it.menge < 0 }) return Plan.Leerverkauf
        return Plan.Kaufbar(beine.map { Teil(it.art, it.menge * STUECK_JE_KONTRAKT, it.strike, verfall, it.iv, it.preis) })
    }

    // Group for the legs created together: short and unique per point in time.
    fun groupFor(jetztMs: Long): String = "G" + jetztMs.toString(36).uppercase()

    // Parts that form a group: more than one option or a sold one. A single bought option goes through
    // the buy side of the warrant.
    fun isGrouped(teile: List<Teil>): Boolean = teile.count { it.art != Art.AKTIE } > 1 || teile.any { it.art != Art.AKTIE && it.verkauft }

    // Warrant for a bought option or sold option: same underlying, strike and expiry,
    // volatility of the contract, ratio 1 (one unit per share, 100 per contract).
    // spot: price of the underlying at which the calculator computed. With it the volatility is chosen so that the
    // warrant starts at the price of the contract and the buy side shows the same stake as the calculator.
    // gruppe: legs of a strategy created together carry it in product and ID, so that they stay recognizable as their own
    // positions; sold options additionally have their own ID.
    fun warrantFrom(symbol: String, name: String, ccy: String, teil: Teil, jetztMs: Long, spot: Double = 0.0, gruppe: String = ""): Derivative {
        val kind = if (teil.art == Art.CALL) DerivativeKind.CALL else DerivativeKind.PUT
        val expiry = syncProcedure(teil.verfall)
        val vol = matchingVolatility(teil, spot, (expiry - jetztMs) / (JAHR_S * 1000.0)) ?: teil.iv
        val zusatz = gruppe + if (teil.verkauft) "V" else ""
        return Derivative(
            id = Derivatives.idOf(kind, symbol, teil.strike, expiry, 1.0, zusatz),
            underlying = symbol, underlyingName = name, kind = kind,
            strike = teil.strike, ratio = 1.0, expiry = expiry, vol = vol,
            createdAt = jetztMs, ccy = ccy, issuer = Derivatives.HOUSE,
            verkauft = teil.verkauft, gruppe = gruppe, ivKontrakt = true,
        )
    }
}
