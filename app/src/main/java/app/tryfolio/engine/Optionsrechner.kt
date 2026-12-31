package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sqrt

// Options calculator: strategies with up to four legs from the option chain (Yahoo), payoff at expiry and at a
// date (Black-Scholes with the implied volatility of the leg), break-even, maximum profit and loss, chance of
// profit (lognormal), range of one standard deviation and the Greeks of the whole position.
// All amounts are per contract (100 shares). For the stock leg menge 1 stands for 100 shares.
object Optionsrechner {

    const val KONTRAKT = 100.0
    const val MAX_BEINE = 4
    private const val TAG_S = 86_400L

    // Smallest credible volatility of a contract. With a closed exchange Yahoo delivers for distant dates
    // values around 0.01 to 0.03; with them the protective put came out with delta 0, gamma, theta and vega 0 and chance 0 %.
    const val IV_MIN = 0.05

    enum class Vorlage {
        LONG_CALL, LONG_PUT, COVERED_CALL, CASH_SECURED_PUT, BULL_CALL_SPREAD, BEAR_PUT_SPREAD,
        STRADDLE, STRANGLE, IRON_CONDOR, BUTTERFLY, COLLAR, SCHUTZ_PUT, EIGENE,
    }

    // Protective put: term of at least half a year.
    const val SCHUTZ_PUT_TAGE = 182

    // Minimum term of a template in days, 0 without a requirement.
    fun minimumDays(v: Vorlage): Int = if (v == Vorlage.SCHUTZ_PUT) SCHUTZ_PUT_TAGE else 0

    // Expiry with which the template is set up: the selected one if it runs long enough, otherwise the first date
    // with the minimum term, without one the latest.
    fun expiryForTemplate(v: Vorlage, termine: List<Long>, verfall: Long, jetztS: Long): Long {
        val mind = minimumDays(v)
        if (mind <= 0 || daysOf(verfall, jetztS) >= mind) return verfall
        return termine.sorted().firstOrNull { daysOf(it, jetztS) >= mind } ?: termine.maxOrNull() ?: verfall
    }

    enum class Art { CALL, PUT, AKTIE }

    // menge: contracts, negative = sold. strike is meaningless for the stock leg (0).
    data class Leg(val art: Art, val menge: Int, val strike: Double)

    // A leg with price and volatility from the chain. preis is per share (cost basis price for the stock leg).
    data class Bein(val art: Art, val menge: Int, val strike: Double, val preis: Double, val iv: Double)

    // wert null: unlimited.
    data class Grenze(val wert: Double?)

    data class Ergebnis(
        val einsatz: Double,
        val breakEven: List<Double>,
        val maxGewinn: Grenze,
        val maxVerlust: Grenze,
        val chance: Double?,
        val band: Pair<Double, Double>?,
        val sigma: Double?,
    )

    data class Greeks(val delta: Double, val gamma: Double, val theta: Double, val vega: Double)

    data class Bewegung(val verfall: Long, val tage: Int, val betrag: Double, val prozent: Double, val von: Double, val bis: Double)

    // ------------------------------------------------------------ Chain

    fun expiryDates(kontrakte: List<Kontrakt>, jetztS: Long): List<Long> =
        kontrakte.map { it.verfall }.filter { it > jetztS - TAG_S / 2 }.distinct().sorted()

    fun daysOf(verfall: Long, jetztS: Long): Int = ((verfall - jetztS) / TAG_S).toInt().coerceAtLeast(0)

    // Days by the calendar (expiry date minus today's date, UTC): the expiry is at 0:00 of the day, the
    // time difference minus the hours of the current day gave one day too few (Nov. 20 on Nov. 18 at night "1 day"). For display.
    fun calendarDaysUntil(verfall: Long, jetztS: Long): Int = (verfall.floorDiv(TAG_S) - jetztS.floorDiv(TAG_S)).toInt().coerceAtLeast(0)

    fun strikes(kontrakte: List<Kontrakt>, verfall: Long, call: Boolean): List<Double> =
        kontrakte.filter { it.verfall == verfall && it.call == call }.map { it.strike }.distinct().sorted()

    fun nextOne(liste: List<Double>, ziel: Double): Double? = liste.minByOrNull { abs(it - ziel) }

    // At-the-money volatility of the expiry, mean of call and put at the strike near the price.
    fun atmImpliedVolatility(kurs: Double, kontrakte: List<Kontrakt>, verfall: Long): Double? {
        val am = kontrakte.filter { it.verfall == verfall }
        val s = am.map { it.strike }.distinct().minByOrNull { abs(it - kurs) } ?: return null
        return am.filter { it.strike == s && it.iv in IV_MIN..5.0 }.map { it.iv }.takeIf { it.isNotEmpty() }?.average()
    }

    private fun yearsOf(tage: Int) = max(tage, 0) / 365.0

    // Legs with prices: mid of bid and ask, otherwise last price, otherwise Black-Scholes with the volatility.
    // null if a strike is missing in the expiry or no price can be found.
    // q: dividend yield as a fraction, zins: risk-free rate as a fraction (only for the price without market price).
    fun strategyLegs(kurs: Double, kontrakte: List<Kontrakt>, verfall: Long, legs: List<Leg>, jetztS: Long, q: Double = 0.0, zins: Double = Pricing.RATE): List<Bein>? {
        if (legs.isEmpty()) return null
        val ersatz = atmImpliedVolatility(kurs, kontrakte, verfall) ?: 0.30
        val t = yearsOf(daysOf(verfall, jetztS))
        return legs.map { l ->
            if (l.art == Art.AKTIE) return@map Bein(Art.AKTIE, l.menge, 0.0, kurs, 0.0)
            val k = kontrakte.firstOrNull { it.verfall == verfall && it.call == (l.art == Art.CALL) && it.strike == l.strike } ?: return null
            val iv = k.iv.takeIf { it in IV_MIN..5.0 } ?: ersatz
            val preis = k.mitte.takeIf { it > 0 }
                ?: Pricing.blackScholes(kurs, k.strike, t, iv, k.call, zins, q).price.takeIf { it > 0 }
                ?: return null
            Bein(l.art, l.menge, l.strike, preis, iv)
        }
    }

    // ------------------------------------------------------------ Templates

    // Legs of a template. One step u is about 5 % of the price in strike increments. null if the chain has too few
    // strikes.
    fun templateOf(v: Vorlage, kurs: Double, kontrakte: List<Kontrakt>, verfall: Long): List<Leg>? {
        val calls = strikes(kontrakte, verfall, true)
        val puts = strikes(kontrakte, verfall, false)
        if (calls.isEmpty() || puts.isEmpty() || kurs <= 0) return null
        val abstaende = calls.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        val stufe = abstaende.getOrNull(abstaende.size / 2) ?: return null
        val u = max(1, round(kurs * 0.05 / stufe).toInt())
        fun choiceOf(liste: List<Double>, offset: Int): Double? {
            val i0 = liste.indexOf(nextOne(liste, kurs) ?: return null)
            return liste.getOrNull(i0 + offset)
        }
        fun c(menge: Int, offset: Int) = choiceOf(calls, offset)?.let { Leg(Art.CALL, menge, it) }
        fun p(menge: Int, offset: Int) = choiceOf(puts, offset)?.let { Leg(Art.PUT, menge, it) }
        val aktie = Leg(Art.AKTIE, 1, 0.0)
        val liste: List<Leg?> = when (v) {
            Vorlage.LONG_CALL -> listOf(c(1, 0))
            Vorlage.LONG_PUT -> listOf(p(1, 0))
            Vorlage.COVERED_CALL -> listOf(aktie, c(-1, u))
            Vorlage.CASH_SECURED_PUT -> listOf(p(-1, -u))
            Vorlage.BULL_CALL_SPREAD -> listOf(c(1, 0), c(-1, u))
            Vorlage.BEAR_PUT_SPREAD -> listOf(p(1, 0), p(-1, -u))
            Vorlage.STRADDLE -> listOf(c(1, 0), p(1, 0))
            Vorlage.STRANGLE -> listOf(c(1, u), p(1, -u))
            Vorlage.IRON_CONDOR -> listOf(p(1, -2 * u), p(-1, -u), c(-1, u), c(1, 2 * u))
            Vorlage.BUTTERFLY -> listOf(c(1, -u), c(-2, 0), c(1, u))
            Vorlage.COLLAR -> listOf(aktie, p(1, -u), c(-1, u))
            Vorlage.SCHUTZ_PUT -> listOf(aktie, p(1, -u))
            Vorlage.EIGENE -> return null
        }
        if (liste.any { it == null }) return null
        return liste.filterNotNull()
    }

    // ------------------------------------------------------------ Payoff

    // Profit or loss at expiry if the price is s.
    fun profitAtExpiry(beine: List<Bein>, s: Double): Double = beine.sumOf { b ->
        val innen = when (b.art) {
            Art.CALL -> max(0.0, s - b.strike)
            Art.PUT -> max(0.0, b.strike - s)
            Art.AKTIE -> s
        }
        b.menge * (innen - b.preis) * KONTRAKT
    }

    // Profit or loss at a date with restJahre until expiry (Black-Scholes with the volatility of the leg).
    fun profitOnDate(beine: List<Bein>, s: Double, restJahre: Double, zins: Double = Pricing.RATE, q: Double = 0.0): Double = beine.sumOf { b ->
        val wert = when (b.art) {
            Art.AKTIE -> s
            else -> Pricing.blackScholes(s, b.strike, restJahre, b.iv, b.art == Art.CALL, zins, q).price
        }
        b.menge * (wert - b.preis) * KONTRAKT
    }

    fun positionGreeks(beine: List<Bein>, s: Double, restJahre: Double, zins: Double = Pricing.RATE, q: Double = 0.0): Greeks {
        var d = 0.0; var g = 0.0; var th = 0.0; var ve = 0.0
        for (b in beine) {
            if (b.art == Art.AKTIE) { d += b.menge; continue }
            val x = Pricing.blackScholes(s, b.strike, restJahre, b.iv, b.art == Art.CALL, zins, q)
            d += b.menge * x.delta; g += b.menge * x.gamma; th += b.menge * x.theta; ve += b.menge * x.vega
        }
        return Greeks(d * KONTRAKT, g * KONTRAKT, th * KONTRAKT, ve * KONTRAKT)
    }

    // Zeros of the payoff at expiry. It is linear between the strikes, so exact.
    fun breakEven(beine: List<Bein>): List<Double> {
        val stuetzen = (listOf(0.0) + beine.filter { it.art != Art.AKTIE }.map { it.strike }).distinct().sorted()
        val ende = (stuetzen.last().coerceAtLeast(1.0)) * 50
        val punkte = stuetzen + ende
        val werte = punkte.map { profitAtExpiry(beine, it) }
        val roots = ArrayList<Double>()
        fun add(x: Double) { if (x > 0 && roots.none { abs(it - x) < 1e-6 * max(1.0, x) }) roots += x }
        for (i in 0 until punkte.size - 1) {
            val a = punkte[i]; val b = punkte[i + 1]; val va = werte[i]; val vb = werte[i + 1]
            if (abs(va) < 1e-9) add(a)
            else if (va * vb < 0) add(a + (b - a) * (-va) / (vb - va))
        }
        if (abs(werte.last()) < 1e-9) add(punkte.last())
        return roots.sorted()
    }

    // Rounded to cents, the same for positive and negative amounts (stake and maximum loss show the same number)
    internal fun roundCents(v: Double): Double = (if (v < 0) -1.0 else 1.0) * (Math.round(Math.abs(v) * 100 + 1e-6) / 100.0)

    fun boundsOf(beine: List<Bein>): Pair<Grenze, Grenze> {
        val stuetzen = (listOf(0.0) + beine.filter { it.art != Art.AKTIE }.map { it.strike }).distinct()
        val werte = stuetzen.map { profitAtExpiry(beine, it) }
        val hang = beine.sumOf { b -> if (b.art == Art.PUT) 0.0 else b.menge.toDouble() }
        // Rounded to cents like the stake: otherwise the same amount ends up one dollar off depending on floating point error
        val gewinn = if (hang > 0) Grenze(null) else Grenze(roundCents(werte.max()))
        val verlust = if (hang < 0) Grenze(null) else Grenze(roundCents(werte.min()))
        return gewinn to verlust
    }

    private fun distributionOf(x: Double, kurs: Double, t: Double, sigma: Double, zins: Double): Double {
        if (x <= 0) return 0.0
        return Pricing.normCdf((ln(x / kurs) - (zins - sigma * sigma / 2) * t) / (sigma * sqrt(t)))
    }

    // Chance of being in profit at expiry: price lognormal with sigma, drift equal to the rate.
    fun exerciseChance(beine: List<Bein>, kurs: Double, tage: Int, sigma: Double, roots: List<Double> = breakEven(beine), zins: Double = Pricing.RATE): Double {
        val t = max(tage.toDouble(), 0.5) / 365.0
        val grenzen = listOf(0.0) + roots
        var p = 0.0
        for (i in grenzen.indices) {
            val von = grenzen[i]
            val bis = grenzen.getOrNull(i + 1)
            val probe = if (bis == null) max(von * 1.5, von + 1.0) else (von + bis) / 2
            val punkt = if (bis == null && roots.isEmpty()) kurs else probe
            if (profitAtExpiry(beine, punkt) > 0) {
                p += (bis?.let { distributionOf(it, kurs, t, sigma, zins) } ?: 1.0) - distributionOf(von, kurs, t, sigma, zins)
            }
        }
        return p.coerceIn(0.0, 1.0)
    }

    fun band(kurs: Double, tage: Int, sigma: Double, zins: Double = Pricing.RATE): Pair<Double, Double> {
        val t = max(tage.toDouble(), 0.5) / 365.0
        val m = (zins - sigma * sigma / 2) * t
        val w = sigma * sqrt(t)
        return kurs * exp(m - w) to kurs * exp(m + w)
    }

    // zins: risk-free rate as a fraction, in the UI the one from the settings (like the page of a warrant).
    fun evaluate(beine: List<Bein>, kurs: Double, kontrakte: List<Kontrakt>, verfall: Long, jetztS: Long, zins: Double = Pricing.RATE): Ergebnis {
        val tg = daysOf(verfall, jetztS)
        val optionen = beine.filter { it.art != Art.AKTIE }
        val sigma = atmImpliedVolatility(kurs, kontrakte, verfall) ?: optionen.map { it.iv }.takeIf { it.isNotEmpty() }?.average()
        val roots = breakEven(beine)
        val (g, v) = boundsOf(beine)
        return Ergebnis(
            einsatz = roundCents(optionen.sumOf { it.menge * it.preis } * KONTRAKT),
            breakEven = roots,
            maxGewinn = g, maxVerlust = v,
            chance = sigma?.let { exerciseChance(beine, kurs, tg, it, roots, zins) },
            band = sigma?.let { band(kurs, tg, it, zins) },
            sigma = sigma,
        )
    }

    // Display range of the chart: span of the strikes and the standard deviation, with margin.
    fun rangeOf(beine: List<Bein>, kurs: Double, band: Pair<Double, Double>?): Pair<Double, Double> {
        val ks = beine.filter { it.art != Art.AKTIE }.map { it.strike } + kurs + listOfNotNull(band?.first, band?.second)
        val lo = ks.min(); val hi = ks.max()
        val rand = max((hi - lo) * 0.15, kurs * 0.04)
        return max(0.0, lo - rand) to hi + rand
    }

    // ------------------------------------------------------------ Expected move per expiry

    // At-the-money straddle per expiry: call and put at the strike near the price, both with a price.
    fun moversCard(kurs: Double, kontrakte: List<Kontrakt>, jetztS: Long): List<Bewegung> {
        if (kurs <= 0) return emptyList()
        return expiryDates(kontrakte, jetztS).mapNotNull { v ->
            val am = kontrakte.filter { it.verfall == v }
            val strike = am.map { it.strike }.distinct()
                .filter { s -> am.any { it.call && it.strike == s && it.mitte > 0 } && am.any { !it.call && it.strike == s && it.mitte > 0 } }
                .minByOrNull { abs(it - kurs) } ?: return@mapNotNull null
            val betrag = am.first { it.call && it.strike == strike }.mitte + am.first { !it.call && it.strike == strike }.mitte
            Bewegung(v, calendarDaysUntil(v, jetztS), betrag, betrag / kurs * 100, kurs - betrag, kurs + betrag)
        }
    }

    // n evenly spaced prices from lo to hi.
    fun pointsOf(lo: Double, hi: Double, n: Int): List<Double> = List(n) { lo + (hi - lo) * it / (n - 1).toDouble() }
}
