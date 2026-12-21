package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

// Creates the tradable leveraged products for an underlying.
// Strikes and barriers are in the trading currency of the underlying.
object Derivatives {

    const val MIN_LEVERAGE = 1
    // At leverage 1000 the barrier is still 0.08 % away from the price.
    const val MAX_CUSTOM_LEVERAGE = 1000
    const val MAX_LEVERAGE = 200

    const val MIN_FACTOR = 2
    const val MAX_FACTOR = 20

    // Standard products from leverage 2, at leverage 1 the strike would be at zero. Custom leverage may be from 1.
    val LEVERAGES: List<Double> = (2..MAX_LEVERAGE).map { it.toDouble() }
    val FACTORS: List<Double> = (MIN_FACTOR..MAX_FACTOR).map { it.toDouble() }

    // The app issues all leveraged products itself as the only issuer, modelled on real issuers.
    const val HOUSE = "Tryfolio"

    // Second issuer name of stored products
    private const val HOUSE_ALT = "Trötenrepublik"

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")

    fun clampLeverage(v: Double): Double = v.coerceIn(MIN_LEVERAGE.toDouble(), MAX_CUSTOM_LEVERAGE.toDouble())

    fun defaultVol(type: AssetType): Double = when (type) {
        AssetType.CRYPTO -> 0.65
        AssetType.INDEX -> 0.18
        AssetType.ETF -> 0.20
        AssetType.STOCK -> 0.35
        AssetType.COMMODITY -> 0.28
        AssetType.CURRENCY -> 0.09
        AssetType.BOND -> 0.05
    }

    // Ratio such that the product price is roughly between 0,50 EUR and 20 EUR.
    fun ratioFor(innerValue: Double): Double {
        if (innerValue <= 0) return 1.0
        val target = 5.0
        val raw = innerValue / target
        if (raw <= 0) return 1.0
        val exp = floor(log10(raw))
        val mantissa = raw / 10.0.pow(exp)
        // Only ratios 1, 2 and 5. Steps of ten alone would make the price jump tenfold between
        // neighboring leverages.
        val nice = when {
            mantissa < 1.5 -> 1.0
            mantissa < 3.5 -> 2.0
            mantissa < 7.5 -> 5.0
            else -> 10.0
        }
        return (nice * 10.0.pow(exp)).coerceIn(0.001, 10_000.0)
    }

    private fun round(v: Double, digits: Int): Double {
        val f = 10.0.pow(digits)
        return kotlin.math.round(v * f) / f
    }

    private fun digitsFor(spot: Double): Int = when {
        spot >= 1000 -> 1
        spot >= 100 -> 2
        spot >= 10 -> 2
        spot >= 1 -> 3
        else -> 4
    }

    // Between leverage n and n+1 there are only spot / (n * (n+1)) price units.
    // Too coarse rounding would let neighboring leverages fall on the same strike.
    private fun strikeDigits(spot: Double, lev: Double): Int {
        val gap = spot / (lev * (lev + 1.0))
        val needed = if (gap > 0) ceil(-log10(gap)).toInt() + 1 else 4
        return needed.coerceIn(digitsFor(spot), 8)
    }

    // Knock-outs

    fun knockouts(
        symbol: String,
        name: String,
        spot: Double,
        ccy: String,
        long: Boolean,
        levels: List<Double> = LEVERAGES,
        now: Long = System.currentTimeMillis(),
    ): List<Derivative> {
        if (spot <= 0) return emptyList()
        return levels.map { knockout(symbol, name, spot, ccy, long, it, now) }.distinctBy { it.id }
    }

    // Knock-out for a freely chosen leverage. spot is the price in the trading currency ccy.
    fun knockout(
        symbol: String,
        name: String,
        spot: Double,
        ccy: String,
        long: Boolean,
        leverage: Double,
        now: Long = System.currentTimeMillis(),
    ): Derivative {
        val lev = round(clampLeverage(leverage), 2)
        val dig = strikeDigits(spot, lev)
        // Leverage = spot / (spot - strike), so strike = spot * (1 -+ 1/leverage).
        // At least 1.05, otherwise the strike would be at zero for leverages near 1.
        val eff = max(lev, 1.05)
        val strike = if (long) spot * (1.0 - 1.0 / eff) else spot * (1.0 + 1.0 / eff)
        val s = round(strike, dig)
        // The barrier is just short of the strike. The buffer shrinks with the leverage,
        // otherwise at high leverage it would be further from the price than the strike.
        val buffer = (0.005 / lev * 5.0).coerceIn(0.0002, 0.005)
        val barrier = round(if (long) s * (1.0 + buffer) else s * (1.0 - buffer), dig)
        val inner = if (long) spot - s else s - spot
        val ratio = ratioFor(inner)
        val kind = if (long) DerivativeKind.KO_LONG else DerivativeKind.KO_SHORT
        return Derivative(
            id = idOf(kind, symbol, s, 0L, ratio, tag = fmtFactor(lev)),
            underlying = symbol,
            underlyingName = name,
            kind = kind,
            strike = s,
            barrier = barrier,
            ratio = ratio,
            createdAt = now,
            ccy = ccy,
            issuer = HOUSE,
            nominalLeverage = lev,
        )
    }

    // Factor products

    fun factors(
        symbol: String,
        name: String,
        spot: Double,
        levels: List<Double> = FACTORS,
        now: Long = System.currentTimeMillis(),
        // Previous day's close in euros: factor certificates count as issued at 100 on the previous day and today stand off by
        // the leverage times the daily movement. 0 = freshly issued at 100.
        vortag: Double = 0.0,
    ): List<Derivative> {
        if (spot <= 0) return emptyList()
        return levels.flatMap { f -> listOf(f.coerceIn(1.0, MAX_FACTOR.toDouble()), -f.coerceIn(1.0, MAX_FACTOR.toDouble())) }
            .map { f -> factor(symbol, name, spot, f, now, vortag) }
            .distinctBy { it.id }
    }

    // A positive factor is long, a negative one short. Quoted in EUR.
    fun factor(
        symbol: String,
        name: String,
        spot: Double,
        factor: Double,
        now: Long = System.currentTimeMillis(),
        vortag: Double = 0.0,
    ): Derivative {
        val kind = if (factor > 0) DerivativeKind.FACTOR_LONG else DerivativeKind.FACTOR_SHORT
        // State today: 100 times leverage on the return since the previous day's close (with reset as in the running price)
        val stand = if (vortag > 0.0 && spot > 0.0) 100.0 * Pricing.leverageOf(factor, spot / vortag - 1.0) else 100.0
        return Derivative(
            id = idOf(kind, symbol, abs(factor), 0L, 1.0),
            underlying = symbol,
            underlyingName = name,
            kind = kind,
            factor = factor,
            ratio = 1.0,
            factorPrice = stand,   // Issue price 100 in EUR, carried forward with the movement since the previous day
            factorRef = spot,
            createdAt = now,
            ccy = "EUR",
            issuer = HOUSE,
            nominalLeverage = abs(factor),
        )
    }

    // Warrants

    // Expiries: short terms in the first weeks, then the third Friday of each month for two years.
    // [0.75] Only trading days in Frankfurt (Boersenzeiten.isGermanHoliday): if a Friday falls on a holiday (Good Friday,
    // Christmas, New Year's Eve), the product expires on the trading day before, as on Eurex.
    fun expiries(now: Long = System.currentTimeMillis()): List<Long> {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val out = linkedSetOf<LocalDate>()
        var d = today.plusDays(2)
        // Every trading day of the next three weeks, then every Friday up to week eight.
        while (d <= today.plusWeeks(3)) { if (isExchangeDay(d)) out += d; d = d.plusDays(1) }
        var f = today.with(TemporalAdjusters.next(DayOfWeek.FRIDAY))
        while (f <= today.plusWeeks(8)) { lastExchangeDay(f).takeIf { it > today }?.let { out += it }; f = f.plusWeeks(1) }
        var m = today.withDayOfMonth(1)
        repeat(26) {
            val third = lastExchangeDay(m.with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY)))
            if (third > today.plusWeeks(1)) out += third
            m = m.plusMonths(1)
        }
        return out.sorted().map { it.atTime(17, 30).atZone(zone).toInstant().toEpochMilli() }
    }

    private fun isExchangeDay(d: LocalDate): Boolean =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && !Boersenzeiten.isGermanHoliday(d)

    // The day itself if there is trading on it, otherwise the trading day before.
    private fun lastExchangeDay(d: LocalDate): LocalDate {
        var x = d
        while (!isExchangeDay(x)) x = x.minusDays(1)
        return x
    }

    // spot in trading currency.
    fun strikeStep(spot: Double): Double = when {
        spot >= 5000 -> 100.0
        spot >= 2000 -> 50.0
        spot >= 500 -> 10.0
        spot >= 200 -> 5.0
        spot >= 50 -> 2.5
        spot >= 20 -> 1.0
        spot >= 5 -> 0.5
        spot >= 1 -> 0.1
        else -> 0.01
    }

    // Strikes from about half to two and a half times the price.
    fun strikes(spot: Double): List<Double> {
        if (spot <= 0) return emptyList()
        val step = strikeStep(spot)
        val lo = floor(spot * 0.5 / step) * step
        val hi = ceil(spot * 2.5 / step) * step
        val out = mutableListOf<Double>()
        var k = max(step, lo)
        while (k <= hi + 1e-9) { out += round(k, 4); k += step }
        return out
    }

    // One warrant per strike and expiry. The implied volatility follows a smile around the historical one.
    // spot in trading currency ccy.
    fun warrants(
        symbol: String,
        name: String,
        spot: Double,
        ccy: String,
        vol: Double,
        call: Boolean,
        now: Long = System.currentTimeMillis(),
    ): List<Derivative> {
        if (spot <= 0) return emptyList()
        val kind = if (call) DerivativeKind.CALL else DerivativeKind.PUT
        val result = ArrayList<Derivative>(3000)
        val ks = strikes(spot)
        val exps = expiries(now)
        val dig = digitsFor(spot)
        for ((ei, expiry) in exps.withIndex()) {
            // Short terms have a tighter strike grid.
            val short = ei < 15
            for ((ki, strike) in ks.withIndex()) {
                if (short && abs(strike / spot - 1.0) > 0.35) continue
                if (!short && ki % 2 == 1 && abs(strike / spot - 1.0) > 0.6) continue
                val v = Pricing.smileVol(vol, spot, strike, call)
                // Ratio by price level so that the warrant price stays manageable.
                val ratio = if (spot >= 1000) 100.0 else if (spot >= 30) 10.0 else 1.0
                result += Derivative(
                    id = idOf(kind, symbol, round(strike, dig), expiry, ratio),
                    underlying = symbol,
                    underlyingName = name,
                    kind = kind,
                    strike = round(strike, dig),
                    ratio = ratio,
                    expiry = expiry,
                    vol = round(v, 4),
                    createdAt = now,
                    ccy = ccy,
                    issuer = HOUSE,
                )
            }
        }
        return result
    }

    // Warrant with exactly this strike and expiry, as a counterpart to an option reported in copy trading.
    // verfallTag is midnight UTC, trading goes until 17:30.
    fun warrantFor(
        symbol: String,
        name: String,
        spot: Double,
        ccy: String,
        vol: Double,
        call: Boolean,
        strike: Double,
        verfallTag: Long,
        now: Long = System.currentTimeMillis(),
    ): Derivative {
        val kind = if (call) DerivativeKind.CALL else DerivativeKind.PUT
        val tag = java.time.Instant.ofEpochMilli(verfallTag).atZone(java.time.ZoneOffset.UTC).toLocalDate()
        val expiry = tag.atTime(17, 30).atZone(zone).toInstant().toEpochMilli()
        val ratio = if (spot >= 1000) 100.0 else if (spot >= 30) 10.0 else 1.0
        val k = round(strike, maxOf(2, digitsFor(spot)))
        return Derivative(
            id = idOf(kind, symbol, k, expiry, ratio),
            underlying = symbol,
            underlyingName = name,
            kind = kind,
            strike = k,
            ratio = ratio,
            expiry = expiry,
            vol = round(Pricing.smileVol(vol, spot, k, call), 4),
            createdAt = now,
            ccy = ccy,
            issuer = HOUSE,
        )
    }

    // Identifiers and names

    // Marker of the app's identifiers: "ZZ" is not a country prefix, "TRY" stands for Tryfolio. So they are ISIN-shaped
    // (12 characters, check digit per ISO 6166), but clearly artificial and never to be confused with a real security.
    const val ISIN_PRAEFIX = "ZZTRY"

    // ISIN from the product identifier, stable for the same product. Structure: ZZTRY, 6 characters from the product identifier, check digit.
    fun isin(id: String): String {
        val alphabet = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        // FNV-1a over the characters, then mixed, so that similar identifiers also lie far apart
        var h = -0x340d631b7bdddcdbL
        for (c in id) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
        h = h xor (h ushr 32); h *= -0x61c8864680b583ebL; h = h xor (h ushr 29)
        var v = java.lang.Long.remainderUnsigned(h, 1_544_804_416L)
        val body = CharArray(6)
        for (k in 5 downTo 0) { body[k] = alphabet[(v % alphabet.length).toInt()]; v /= alphabet.length }
        val core = ISIN_PRAEFIX + String(body)
        return core + checkDigit(core)
    }

    // Is s the identifier of a leveraged product (Art|Basiswert|...), as idOf builds it, and not a security symbol?
    fun isDerivativeId(s: String): Boolean = DerivativeKind.entries.any { s.startsWith(it.name + "|") }

    // Does the string belong to the app's identifiers (ZZTRY, 12 characters)?
    fun isAppIsin(s: String): Boolean = s.length == 12 && s.startsWith(ISIN_PRAEFIX)

    // Check digit per ISO 6166: letters to numbers, then Luhn.
    private fun checkDigit(core: String): Int {
        val digits = StringBuilder()
        for (c in core) {
            if (c.isDigit()) digits.append(c) else digits.append(c.uppercaseChar() - 'A' + 10)
        }
        var sum = 0
        var double = true
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return (10 - sum % 10) % 10
    }

    // Volatility of a warrant from the model (volatility of the underlying with smile) instead of from the price
    // of a traded contract. Warrants from the options calculator carry the volatility of their contract.
    fun usesModelVol(d: Derivative): Boolean = !(d.ivKontrakt || d.verkauft || d.gruppe.isNotEmpty())

    // Price of the underlying at expiry from which the warrant is in profit: strike plus (call) or minus (put) the
    // price paid per share. preis in euros per unit: the cost basis if a position exists, otherwise the current price.
    fun breakEvenPrice(d: Derivative, preis: Double, fx: Double): Double {
        val jeAktie = preis * d.ratio / (if (fx > 0) fx else 1.0)
        return if (d.kind == DerivativeKind.CALL) d.strike + jeAktie else d.strike - jeAktie
    }

    fun issuer(d: Derivative): String = d.issuer.takeUnless { it.isBlank() || it == HOUSE_ALT } ?: HOUSE

    fun isinFor(d: Derivative): String = d.eigeneIsin.ifBlank { isin(d.id) }

    // Names are the same in both languages.
    fun strategy(d: Derivative): String = when (d.kind) {
        DerivativeKind.KO_LONG, DerivativeKind.FACTOR_LONG -> "Long"
        DerivativeKind.KO_SHORT, DerivativeKind.FACTOR_SHORT -> "Short"
        DerivativeKind.CALL -> "Call"
        DerivativeKind.PUT -> "Put"
    }

    fun idOf(
        kind: DerivativeKind,
        symbol: String,
        level: Double,
        expiry: Long,
        ratio: Double,
        tag: String = "",
    ): String {
        val lvl = kotlin.math.round(level * 10000).toLong()
        val rt = kotlin.math.round(ratio * 1000).toLong()
        val exp = if (expiry > 0) expiry / 86_400_000L else 0L
        val base = "$kind|$symbol|$lvl|$exp|$rt"
        return if (tag.isBlank()) base else "$base|$tag"
    }

    // Display name by direction and barrier in the trading currency, e.g. "Long 17,07 $" or "Long Faktor 5x".
    fun label(d: Derivative, locale: java.util.Locale = java.util.Locale.GERMANY): String = when (d.kind) {
        DerivativeKind.KO_LONG -> "Long ${money(d.barrier, d.ccy, locale)}"
        DerivativeKind.KO_SHORT -> "Short ${money(d.barrier, d.ccy, locale)}"
        DerivativeKind.FACTOR_LONG -> "Long Faktor ${fmtFactor(d.factor)}x"
        DerivativeKind.FACTOR_SHORT -> "Short Faktor ${fmtFactor(abs(d.factor))}x"
        DerivativeKind.CALL -> "Call ${money(d.strike, d.ccy, locale)}"
        DerivativeKind.PUT -> "Put ${money(d.strike, d.ccy, locale)}"
    }

    fun fmtFactor(f: Double): String =
        if (f == ceil(f)) f.toInt().toString() else String.format(java.util.Locale.ROOT, "%.2f", f).trimEnd('0').trimEnd('.')

    // Detect subunits from the raw value first: Yahoo reports pence as „GBp“, which in uppercase would be „GBP“.
    fun currencySymbol(ccy: String): String = when (ccy) {
        "GBp", "GBX", "GBP." -> "p"; "USd", "USX" -> "¢"; "ILA" -> "ag."; "ZAc", "ZAC" -> "c"
        else -> currencySymbolMajor(ccy)
    }

    private fun currencySymbolMajor(ccy: String): String = when (ccy.uppercase()) {
        "EUR" -> "€"; "USD" -> "$"; "GBP" -> "£"; "CHF" -> "CHF"; "JPY" -> "¥"
        "DKK" -> "kr"; "SEK" -> "kr"; "NOK" -> "kr"; "CAD" -> "C$"; "AUD" -> "A$"; "HKD" -> "HK$"
        else -> ccy
    }

    fun money(v: Double, ccy: String, locale: java.util.Locale = java.util.Locale.GERMANY): String {
        val digits = when {
            abs(v) >= 1 -> 2
            abs(v) >= 0.01 -> 4
            else -> 6
        }
        val num = String.format(locale, "%,.${digits}f", v)
        val sym = currencySymbol(ccy)
        return if (locale.language == "de") "$num $sym" else if (sym.length == 1) "$sym$num" else "$num $sym"
    }

    fun tradable(d: Derivative, now: Long): Boolean =
        !d.isKnockedOut && (d.expiry <= 0L || d.expiry > now) && !(d.kind.isOption && d.expiry > 0 && d.expiry - now < 0)

    fun isWarrant(d: Derivative): Boolean = d.kind.isOption
    fun isTurbo(d: Derivative): Boolean = d.kind.isKnockout
    fun isFactorCert(d: Derivative): Boolean = d.kind.isFactor
}
