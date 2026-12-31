package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.log10

// Option analysis from the freely available option chain, state of the last trading day, open interest from the previous day.
// Without an order book one can only estimate whether it was bought or sold, from the last price near ask or bid.
object Optionsanalyse {

    // verfall in seconds as with Yahoo, iv as a fraction (0.38 = 38 %). handel: time of the last trade in
    // seconds, 0 if the source does not name it.
    data class Kontrakt(
        val call: Boolean,
        val strike: Double,
        val verfall: Long,
        val letzter: Double,
        val geld: Double,
        val brief: Double,
        val umsatz: Long,
        val offen: Long,
        val iv: Double,
        val handel: Long = 0L,
    ) {
        val mitte: Double get() = if (geld > 0 && brief > 0) (geld + brief) / 2 else letzter
    }

    // Volume of calls and puts on the day of the latest trade; tag: its time in ms, 0 if unknown.
    data class Umsatz(val calls: Long, val puts: Long, val tag: Long) {
        val gesamt: Long get() = calls + puts
        val putCall: Double? get() = if (calls > 0) puts.toDouble() / calls else null
    }

    // This many expiries count for the option volume (long/short bar and put/call).
    const val UMSATZ_VERFAELLE = 6

    // Minimum volume (contracts, calls plus puts) for a statement about the share of calls and puts: below that
    // a few contracts decide the percentages. For open interest (instead of daily volume) the threshold is higher.
    const val MIN_UMSATZ = 100L
    const val MIN_OFFEN = 500L

    fun hasEnoughTrading(gesamt: Long, offen: Boolean = false): Boolean = gesamt >= if (offen) MIN_OFFEN else MIN_UMSATZ
    private const val UMSATZ_TAG_MS = 18 * 3_600_000L

    // One calculation for the long/short bar and the put/call ratio. posten: call or put, volume, time of the
    // last trade in ms. Only the day of the latest trade counts, older contracts still carry the volume
    // of an earlier day; if the source names no time, all count.
    fun dailyOptionVolume(posten: List<Triple<Boolean, Long, Long>>): Umsatz {
        val (heute, juengster) = onLatestDay(posten, { it.second }, { it.third })
        return Umsatz(heute.filter { it.first }.sumOf { it.second }, heute.filter { !it.first }.sumOf { it.second }, juengster)
    }

    // The rule behind it, also for the premium by side: only items with volume, of those the ones of the day of the latest
    // trade (zeit in ms); without a known time all count. Returns the items and the latest time.
    fun <T> onLatestDay(posten: List<T>, umsatz: (T) -> Long, zeit: (T) -> Long): Pair<List<T>, Long> {
        val mit = posten.filter { umsatz(it) > 0 }
        val juengster = mit.maxOfOrNull { zeit(it) } ?: 0L
        val heute = if (juengster <= 0L) mit else mit.filter { zeit(it) > 0 && juengster - zeit(it) < UMSATZ_TAG_MS }
        return heute to juengster
    }

    // Option volume of a chain over the contracts not yet expired.
    fun revenueOf(kontrakte: List<Kontrakt>, jetztS: Long = System.currentTimeMillis() / 1000): Umsatz =
        dailyOptionVolume(kontrakte.filter { it.verfall > jetztS - TAG_S }.map { Triple(it.call, it.umsatz, it.handel * 1000L) })

    // Basic rule for unusual options (signals, card „Optionen“, tool): volume at least as high as the
    // open interest, expiry in at most 60 days, traded premium from 50,000 dollars. The minimum volume is set
    // by the respective place.
    const val AUFFAELLIG_VERHAELTNIS = 1.0
    const val AUFFAELLIG_TAGE = 60
    const val AUFFAELLIG_PRAEMIE = 50_000.0

    // Traded premium of the day in dollars: volume times mid times 100 shares per contract.
    fun premiumOf(k: Kontrakt): Double = k.umsatz * k.mitte * 100

    fun isNotable(k: Kontrakt, jetztS: Long): Boolean =
        k.umsatz > 0 && k.verfall - jetztS <= AUFFAELLIG_TAGE * TAG_S &&
            k.umsatz.toDouble() / maxOf(k.offen, 1L) >= AUFFAELLIG_VERHAELTNIS && premiumOf(k) >= AUFFAELLIG_PRAEMIE

    // [0.90] Deep in the money: call with strike below 70 % of the price, put with strike above 130 %. Such contracts shortly before
    // expiry often stand for dividend arbitrage, rollovers or hedges by traders, rarely for a directional bet.
    const val TIEF_IM_GELD_CALL = 0.70
    const val TIEF_IM_GELD_PUT = 1.30

    fun isDeepInTheMoney(call: Boolean, strike: Double, kurs: Double): Boolean =
        kurs.isFinite() && kurs > 0.0 && strike.isFinite() && strike > 0.0 &&
            (if (call) strike < kurs * TIEF_IM_GELD_CALL else strike > kurs * TIEF_IM_GELD_PUT)

    enum class Seite { KAUF, VERKAUF, UNKLAR }

    data class Auffaellig(val kontrakt: Kontrakt, val praemie: Double, val verhaeltnis: Double, val seite: Seite, val punkte: Double)

    data class Ergebnis(
        val pcrUmsatz: Double?,
        val pcrOffen: Double?,
        val maxPain: Double?,
        val maxPainVerfall: Long?,
        val bewegung: Double?,
        val bewegungVerfall: Long?,
        // Implied volatility for 30 days, interpolated between the expiries (OptionsVola.iv30)
        val iv30: Double?,
        val auffaellig: List<Auffaellig>,
        // Calls plus puts in daily volume, basis of pcrUmsatz (below MIN_UMSATZ the ratio says little)
        val umsatzGesamt: Long = 0L,
    )

    private const val TAG_S = 86_400L

    // Writers (5.94): what writing a call on held shares (covered call) or a put with
    // money set aside (cash-secured put) earns until expiry. praemie is the bid price at which one can
    // sell. rendite: premium per amount employed (price for calls, strike for puts), jahr the same annualized.
    // ausgeuebt: for calls the return if the share is delivered at the strike. schwelle: price at
    // expiry from which one is left without profit (price or strike minus premium). wahrscheinlich: chance of exercise at
    // expiry per Black-Scholes with the implied volatility of the contract; null without a usable volatility.
    data class StillhalterZeile(
        val strike: Double, val praemie: Double, val rendite: Double, val jahr: Double,
        val ausgeuebt: Double?, val schwelle: Double, val wahrscheinlich: Double?,
    ) {
        // Chance that the option expires worthless: counterpart to exercise
        val wertlos: Double? get() = wahrscheinlich?.let { 1.0 - it }
    }

    data class Stillhalter(val verfall: Long, val tage: Int, val calls: List<StillhalterZeile>, val puts: List<StillhalterZeile>)

    // Expiry: the next one between 25 and 50 days (usual for writers), otherwise the first from 14 days. Per side
    // up to four out-of-the-money strikes, at most 15 % from the price, with bid price.
    fun optionWritersCard(kurs: Double, kontrakte: List<Kontrakt>, jetztS: Long = System.currentTimeMillis() / 1000, zins: Double = Pricing.RATE): Stillhalter? {
        if (kurs <= 0) return null
        val verfaelle = kontrakte.map { it.verfall }.filter { it > jetztS }.distinct().sorted()
        fun daysOf(v: Long) = ((v - jetztS) / TAG_S).toInt()
        val verfall = verfaelle.firstOrNull { daysOf(it) in 25..50 } ?: verfaelle.firstOrNull { daysOf(it) >= 14 } ?: return null
        val t = daysOf(verfall).coerceAtLeast(1)
        val jahre = t / 365.0
        fun exerciseChance(k: Kontrakt): Double? = exerciseProbability(kurs, k.strike, k.iv, k.call, jahre, zins)
        val am = kontrakte.filter { it.verfall == verfall && it.geld > 0 }
        val calls = am.filter { it.call && it.strike > kurs && it.strike <= kurs * 1.15 }.sortedBy { it.strike }.take(4).map { k ->
            val r = k.geld / kurs
            StillhalterZeile(k.strike, k.geld, r, r * 365 / t, (k.strike - kurs + k.geld) / kurs, kurs - k.geld, exerciseChance(k))
        }
        val puts = am.filter { !it.call && it.strike < kurs && it.strike >= kurs * 0.85 }.sortedByDescending { it.strike }.take(4).map { k ->
            val r = k.geld / k.strike
            StillhalterZeile(k.strike, k.geld, r, r * 365 / t, null, k.strike - k.geld, exerciseChance(k))
        }
        if (calls.isEmpty() && puts.isEmpty()) return null
        return Stillhalter(verfall, t, calls, puts)
    }

    // Chance of exercise at expiry per Black-Scholes (N(d2)), null without a usable volatility.
    fun exerciseProbability(kurs: Double, strike: Double, iv: Double, call: Boolean, jahre: Double, zins: Double = Pricing.RATE): Double? {
        if (!(iv > 0.01 && iv < 5) || kurs <= 0 || strike <= 0 || jahre <= 0) return null
        val sig = iv * kotlin.math.sqrt(jahre)
        val d2 = (kotlin.math.ln(kurs / strike) + (zins - iv * iv / 2) * jahre) / sig
        return if (call) Pricing.normCdf(d2) else Pricing.normCdf(-d2)
    }

    // Max pain: strike at which the intrinsic value of all calls and puts together is smallest.
    fun maxPain(kontrakte: List<Kontrakt>): Double? {
        val strikes = kontrakte.map { it.strike }.distinct().sorted()
        if (strikes.size < 3 || kontrakte.all { it.offen == 0L }) return null
        return strikes.minByOrNull { s ->
            kontrakte.sumOf { k -> k.offen * if (k.call) maxOf(0.0, s - k.strike) else maxOf(0.0, k.strike - s) }
        }
    }

    // Chain without open interest: outside US trading hours the source reports it at times as 0. Then
    // volume against open interest says nothing. Applies if fewer than one third of the traded contracts name any.
    fun hasNoOpenInterest(kontrakte: List<Kontrakt>): Boolean {
        val gehandelt = kontrakte.filter { it.umsatz > 0 }
        return gehandelt.isNotEmpty() && gehandelt.count { it.offen > 0 } * 3 < gehandelt.size
    }

    // Last price at the ask means bought, at the bid sold, otherwise unclear.
    fun pageFor(k: Kontrakt): Seite {
        if (k.geld <= 0 || k.brief <= 0 || k.brief < k.geld) return Seite.UNKLAR
        val spanne = k.brief - k.geld
        return when {
            k.letzter >= k.brief - 0.1 * spanne -> Seite.KAUF
            k.letzter <= k.geld + 0.1 * spanne -> Seite.VERKAUF
            else -> Seite.UNKLAR
        }
    }

    fun evaluate(kurs: Double, kontrakte: List<Kontrakt>, jetztS: Long = System.currentTimeMillis() / 1000): Ergebnis {
        val gueltig = kontrakte.filter { it.verfall > jetztS - TAG_S }
        val calls = gueltig.filter { it.call }
        val puts = gueltig.filter { !it.call }
        val co = calls.sumOf { it.offen }
        val po = puts.sumOf { it.offen }
        val termine = gueltig.map { it.verfall }.distinct().sorted()
        val naechster = termine.firstOrNull { it - jetztS >= 2 * TAG_S } ?: termine.firstOrNull()
        val amNaechsten = gueltig.filter { it.verfall == naechster }
        // At-the-money straddle: call and put with the strike closest to the price.
        val atm = amNaechsten.map { it.strike }.distinct().minByOrNull { abs(it - kurs) }
        val bewegung = atm?.let { s ->
            val c = amNaechsten.firstOrNull { it.call && it.strike == s }?.mitte
            val p = amNaechsten.firstOrNull { !it.call && it.strike == s }?.mitte
            if (c != null && p != null && c > 0 && p > 0) c + p else null
        }
        // One implied volatility for the card, the volatility block and the price range: IV30 interpolated
        val iv = if (kurs > 0) OptionsVola.iv30(OptionsVola.structureData(kurs, gueltig, jetztS).map { it.second }) else null
        // Unusual by the basic rule; the minimum volume here depends on the usual volume of the chain.
        val umsaetze = gueltig.map { it.umsatz }.filter { it > 0 }.sorted()
        val median = if (umsaetze.isEmpty()) 0L else umsaetze[umsaetze.size / 2]
        val schwelle = maxOf(200L, minOf(500L, median * 5))
        val auffaellig = (if (hasNoOpenInterest(gueltig)) emptyList() else gueltig).filter { it.umsatz >= schwelle && isNotable(it, jetztS) }.map { k ->
            val praemie = premiumOf(k)
            val r = k.umsatz.toDouble() / maxOf(k.offen, 1L)
            val abstand = if (kurs > 0) abs(k.strike / kurs - 1) else 0.0
            Auffaellig(k, praemie, r, pageFor(k), log10(praemie) * minOf(r, 10.0) * (1 + abstand))
        }.sortedByDescending { it.punkte }.take(3)
        return Ergebnis(
            pcrUmsatz = revenueOf(gueltig, jetztS).putCall,
            pcrOffen = if (co > 0) po.toDouble() / co else null,
            maxPain = maxPain(amNaechsten),
            maxPainVerfall = naechster,
            bewegung = bewegung,
            bewegungVerfall = naechster,
            iv30 = iv,
            auffaellig = auffaellig,
            umsatzGesamt = revenueOf(gueltig, jetztS).gesamt,
        )
    }
}
