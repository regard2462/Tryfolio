package app.tryfolio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Eingabegeld
import app.tryfolio.engine.Waehrungsfolge
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// Numbers and dates in the notation of the chosen language: German "1.234,56 €", "12,34 %",
// "22.09.2026"; English "€1,234.56", "12.34%", "22 Sep 2026".
// Display currency: money, price, signedMoney and compactMoney show the amounts in the chosen currency
// (basis, default euro); a tap switches on to US dollar and euro (stufen), converted at the current
// rate. Internally the app keeps money in euros. euro, priceEuro, signedEuro and compactEuro take a euro amount
// (booking, order, tax, receipt) and show it like money, price, signedMoney and compactMoney in the display currency.
// Only what is technically tied to a country's currency (tax-free allowance in euros) uses fixedEuro, fixedEuroPrice,
// fixedSignedEuro and fixedCompactEuro. Inputs are in the display currency (eingabeSymbol) and go back
// into euros via eurosFromInput.
object Fmt {
    private val loc: Locale get() = I18n.locale
    private val de: Boolean get() = loc.language == "de"

    // Decimal separator for input fields.
    val decimalSep: Char get() = if (de) ',' else '.'
    val groupSep: Char get() = if (de) '.' else ','

    // Rounds the number to digits places to zero (then no sign: not „−0,00 €“).
    private fun roundsToZero(v: Double, digits: Int): Boolean = v.isFinite() && Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L

    private fun withSymbol(num: String, symbol: String, negative: Boolean): String {
        val sign = if (negative) "−" else ""
        return if (de) "$sign$num $symbol" else if (symbol.length == 1) "$sign$symbol$num" else "$sign$num $symbol"
    }

    // Level of the display in stufen: 0 = chosen currency.
    var stufe by mutableStateOf(0)

    // US dollars per euro; 0 = no rate yet.
    var usdJeEuro by mutableStateOf(0.0)

    // Chosen currency of the display and its rate per euro (0 = none yet; until then euro).
    var basis by mutableStateOf("EUR")
    var basisJeEuro by mutableStateOf(0.0)

    // Own sequence on tapping (setting, since 5.92); empty = chosen currency, US dollar, euro, original currency.
    var folge by mutableStateOf<List<String>>(emptyList())

    // Rates of all loaded currencies per euro, for levels other than euro, dollar and the chosen currency.
    var kurse by mutableStateOf<Map<String, Double>>(emptyMap())

    // Order on tapping without the original currency, without duplicates. Default: chosen currency, US dollar, euro
    // (the app books in euros).
    val stufen: List<String> get() = Waehrungsfolge.levelsOf(folge, basis)

    // The original currency (home exchange, foreign filing) belongs to the sequence and comes after this many levels.
    val mitOriginal: Boolean get() = Waehrungsfolge.includesOriginal(folge, basis)
    val originalNach: Int get() = Waehrungsfolge.originalPosition(folge, basis)

    // Units of waehrung per euro; 0 = no rate.
    fun perEuro(waehrung: String): Double = when (waehrung) {
        "EUR" -> 1.0
        "USD" -> usdJeEuro
        basis -> basisJeEuro
        else -> kurse[waehrung]?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    }

    // [0.90] State of the exchange rate history for the purchase value (engine/KaufTagKurs): displays recompute as soon as it is loaded.
    var kaufkursStand by mutableStateOf(0)

    // Currency in which money and price currently show; if a rate is missing, the next one with a rate.
    val anzeigeWaehrung: String get() =
        stufen.getOrNull(stufe)?.takeIf { perEuro(it) > 0 } ?: basis.takeIf { perEuro(it) > 0 } ?: "EUR"

    // The currency currently displayed is not the chosen one.
    val altAktiv: Boolean get() = anzeigeWaehrung != (basis.takeIf { perEuro(it) > 0 } ?: "EUR")

    // The next level on tapping would be the chosen currency again.
    val letzteStufe: Boolean get() = stufe >= stufen.size - 1

    val inUsd: Boolean get() = anzeigeWaehrung == "USD"

    val anzeigeJeEuro: Double get() = perEuro(anzeigeWaehrung)

    val symbol: String get() = Derivatives.currencySymbol(anzeigeWaehrung)

    // Amount in euros in the display currency.
    fun displayOf(v: Double): Double = v * anzeigeJeEuro

    // An amount that rounds to zero gets no minus (-0,000000000001 does not become -0,00).
    private fun isNegativeRounded(v: Double, digits: Int): Boolean = v < 0 && Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) != 0L

    fun money(v: Double, digits: Int = 2): String {
        val a = displayOf(v)
        return withSymbol(String.format(loc, "%,.${digits}f", abs(a)), symbol, isNegativeRounded(a, digits))
    }

    // Amount that already exists in the currency with the symbol currency (home currency of a security).
    fun moneyIn(v: Double, currency: String, digits: Int = 2): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, isNegativeRounded(v, digits))

    // Euro amount (booking, order, tax, receipt) in the display currency.
    fun parseEuroAmount(v: Double, digits: Int = 2): String = money(v, digits)

    // [0.90] Booked euro amount of day ts in the display currency at that day's rate (VerkaufTagKurs.factorOn), not today's.
    // In euros and without history like euro.
    fun moneyAtTradeDay(v: Double, ts: Long, digits: Int = 2): String = money(v * app.tryfolio.engine.VerkaufTagKurs.factorOn(ts), digits)

    fun signedMoneyAtTradeDay(v: Double, ts: Long, digits: Int = 2): String = signedEuro(v * app.tryfolio.engine.VerkaufTagKurs.factorOn(ts), digits)

    // Price in euros (execution price, dividend per share) of day ts at that day's rate.
    fun priceAtTradeDay(v: Double, ts: Long): String = price(v * app.tryfolio.engine.VerkaufTagKurs.factorOn(ts))

    // Always in euros, independent of the display currency: only for amounts that technically apply in euros (tax-free allowance).
    fun fixedEuro(v: Double, digits: Int = 2): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), "€", isNegativeRounded(v, digits))

    // Currency symbol for input fields (display currency).
    val eingabeSymbol: String get() = symbol

    // Typed number with the symbol of the display currency (non-breaking space, the symbol never stands alone on the line).
    fun inputCurrencyText(zahl: String): String = withSymbol(zahl, symbol, false)

    // Typed amount in the display currency as a euro amount.
    fun eurosFromInput(v: Double): Double = Eingabegeld.amountInEuro(v, anzeigeJeEuro)

    // Euro amount as a number in the display currency (for prefilling input fields).
    fun eurosToInput(euro: Double): Double = Eingabegeld.toDisplayMoney(euro, anzeigeJeEuro)

    // [0.90] Purchase price of a dated purchase (import): typed in the display currency, booked in euros at the rate of the purchase day,
    // the same one with which the display computes the purchase value back (engine/KaufTagKurs). Without history today's rate.
    // heute: rate per euro that the security's display uses (KaufTagKurs.nativKurs, otherwise anzeigeJeEuro).
    fun purchasePriceFromInput(v: Double, kaufzeit: Long, heute: Double = anzeigeJeEuro): Double {
        kaufkursStand
        return app.tryfolio.engine.KaufTagKurs.inputToEuro(v, anzeigeWaehrung, heute, kaufzeit)
    }

    // Closing price (euros) of a purchase date as a number in the display currency (prefill of the price field), see KaufTagKurs.vorschlag.
    fun purchasePriceToInput(euro: Double, kaufzeit: Long, heute: Double = anzeigeJeEuro, nativ: Boolean = false): Double {
        kaufkursStand
        return app.tryfolio.engine.KaufTagKurs.suggestionFor(euro, anzeigeWaehrung, heute, kaufzeit, nativ)
    }

    // Round amount of a selection (quick choice, example): the same number in the display currency, without conversion.
    fun rounded(v: Double, digits: Int = 0): String = moneyIn(v, symbol, digits)

    // Without currency symbol.
    // Negative numbers carry the true minus sign (U+2212) like all other Fmt functions, not the hyphen.
    fun num(v: Double, digits: Int = 2): String {
        val null_ = roundsToZero(v, digits)
        return (if (!null_ && v < 0) "−" else "") + String.format(loc, "%,.${digits}f", if (null_) 0.0 else abs(v))
    }

    // Prices: small prices need more decimals. Without currency the price is in euros and is shown in the
    // display currency; with currency it is already in that currency (home exchange, metrics).
    fun price(v: Double, currency: String? = null): String =
        if (currency == null) priceIn(displayOf(v), symbol) else priceIn(v, currency)

    // Price in euros (order, alert, receipt) in the display currency; with a symbol other than currency the price is
    // already in that currency.
    fun priceEuro(v: Double, currency: String = "€"): String = if (currency == "€") price(v) else priceIn(v, currency)

    // Price always in euros.
    fun fixedEuroPrice(v: Double, currency: String = "€"): String = priceIn(v, currency)

    // Limit or stop price of an order in the display currency: the number typed when placing it, as long as the currency
    // is the same and it matches the stored price (at most 3 percent distance due to the exchange rate); otherwise from the euro price.
    fun limitInDisplayCurrency(o: app.tryfolio.data.Order): Double {
        if (o.limitAnzeige > 0 && o.limitWaehrung == anzeigeWaehrung && o.limitPrice > 0) {
            val euro = eurosFromInput(o.limitAnzeige)
            if (abs(euro / o.limitPrice - 1.0) < 0.03) return o.limitAnzeige
        }
        return eurosToInput(o.limitPrice)
    }

    fun limitPriceText(o: app.tryfolio.data.Order): String = priceIn(limitInDisplayCurrency(o), symbol)

    private fun priceIn(v: Double, currency: String): String {
        val digits = when {
            v == 0.0 -> 2
            abs(v) >= 1 -> 2
            abs(v) >= 0.01 -> 4
            else -> 6
        }
        return withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, v < 0 && !roundsToZero(v, digits))
    }

    private const val NBSP = " "

    // Exchange rate of a currency pair (units of the counter currency per base): not a money amount, therefore without the display's currency
    // symbol and with four to five places (fewer from 10), so that small movements remain visible.
    fun pairRateText(v: Double): String {
        if (!v.isFinite()) return "–"
        val digits = when {
            abs(v) >= 100 -> 2
            abs(v) >= 10 -> 3
            abs(v) >= 1 -> 4
            else -> 5
        }
        return String.format(loc, "%,.${digits}f", abs(v))
    }

    // Rate of a pair with unit: „1 € = 1,1005 USD“
    fun pairRateLine(v: Double, gegen: String): String = "1" + NBSP + "€ = " + pairRateText(v) + NBSP + gegen

    // Price per unit in euros (booking, order, mark) for the security symbol: for a currency pair the exchange rate
    // (reciprocal of the euro price per foreign currency), otherwise the price in the display currency.
    // ts > 0: the price of a booking of day ts, at that day's rate (an exchange rate pair stays as it is).
    fun exchangeRateText(symbol: String, euroJeEinheit: Double, abgeleitet: Boolean = false, ts: Long = 0L): String =
        if (!abgeleitet && app.tryfolio.engine.Devisen.isForexPair(symbol) && euroJeEinheit > 0.0) pairRateText(1.0 / euroJeEinheit)
        else if (ts > 0L) priceAtTradeDay(euroJeEinheit, ts) else priceEuro(euroJeEinheit)

    // Rate of a quote for lists and lines: currency pairs as exchange rate of the trading currency, everything else as price in the
    // display currency.
    fun quotePriceText(q: app.tryfolio.data.Quote): String =
        if (app.tryfolio.market.EzbKurse.pairOf(q.symbol) != null && q.nativePrice > 0) pairRateText(q.nativePrice)
        // An index level is points, not a money amount: without currency symbol and without conversion (round 8b, 932)
        else if (q.symbol.startsWith("^") && q.nativePrice > 0) num(q.nativePrice, 2)
        else price(q.price)

    // Price with a fixed number of decimals, for example an option premium with two instead of four places.
    fun priceWithDecimals(v: Double, currency: String, digits: Int): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, v < 0 && !roundsToZero(v, digits))

    // Amounts that round to zero without sign (not +0,00 € or −0,00 €)
    fun signedMoney(v: Double): String {
        val a = displayOf(v)
        return if (abs(a) < 0.005) money(0.0) else (if (a > 0) "+" else "") + money(v)
    }

    fun signedEuro(v: Double, digits: Int = 2): String {
        val a = displayOf(v)
        return if (Math.round(abs(a) * Math.pow(10.0, digits.toDouble())) == 0L) money(0.0, digits) else (if (a > 0) "+" else "") + money(v, digits)
    }

    fun fixedSignedEuro(v: Double, digits: Int = 2): String =
        if (Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L) fixedEuro(0.0, digits) else (if (v > 0) "+" else "") + fixedEuro(v, digits)

    // Fully formatted number with currency symbol at the position the language prescribes.
    fun textWithSymbol(text: String, symbol: String): String = withSymbol(text, symbol, false)

    // Dollar amount (filings from the USA, investors' portfolios, prediction markets) in the display currency:
    // value and symbol. Without an exchange rate it stays in dollars.
    fun fromDollar(v: Double): Pair<Double, String> {
        val usd = usdJeEuro
        if (anzeigeWaehrung == "USD" || usd <= 0) return v to "$"
        return v / usd * anzeigeJeEuro to symbol
    }

    // Dollar amount in short form in the display currency: "18,60 Mio. €" / "$20.10 m".
    fun compactDollar(v: Double): String {
        val (x, s) = fromDollar(v)
        return withSymbol(compact(abs(x)), s, x < 0)
    }

    // What rounds to zero gets no sign (no „−0,0 %“)
    fun signedPct(v: Double, digits: Int = 2): String {
        val null_ = Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L
        return (if (null_) "" else if (v > 0) "+" else "−") + pct(abs(v), digits)
    }

    // Contribution in percentage points of the reference: "+0,19 Pkt.", "-0.10 pts" (unit instead of percent sign, so that it
    // does not look like a price change).
    fun signedPoints(v: Double, digits: Int = 2): String {
        val null_ = Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L
        val zahl = String.format(loc, "%,.${digits}f", abs(v))
        return (if (null_) "" else if (v > 0) "+" else "−") + S.indexPoints(zahl)
    }

    // Negative values with true minus sign like num (axes of the yield curves otherwise showed a hyphen).
    fun pct(v: Double, digits: Int = 2): String = num(v, digits) + (if (de) " %" else "%")

    // Four decimals, below 1 three significant digits (0,000278 BTC stays 0,000278).
    fun qty(v: Double): String =
        if (abs(v - Math.round(v)) < 1e-9) Math.round(v).toString()
        else {
            val stellen = if (abs(v) >= 1.0) 4 else maxOf(4, 3 - Math.floor(Math.log10(abs(v))).toInt()).coerceAtMost(10)
            String.format(loc, "%,.${stellen}f", v).trimEnd('0').trimEnd(decimalSep)
        }

    fun compact(v: Double): String = when {
        abs(v) >= 1e12 -> String.format(loc, "%,.2f", v / 1e12) + (if (de) " Bio." else " tn")
        abs(v) >= 1e9 -> String.format(loc, "%,.2f", v / 1e9) + (if (de) " Mrd." else " bn")
        abs(v) >= 1e6 -> String.format(loc, "%,.2f", v / 1e6) + (if (de) " Mio." else " m")
        abs(v) >= 1e3 -> String.format(loc, "%,.1f", v / 1e3) + (if (de) " Tsd." else " k")
        else -> String.format(loc, "%,.0f", v)
    }

    // Compact money amount for bubbles: "78,8 Tsd. €" / "€78.8k".
    fun compactMoney(v: Double): String = compactIn(displayOf(v), symbol)

    fun compactEuro(v: Double): String = compactMoney(v)

    fun fixedCompactEuro(v: Double): String = compactIn(v, "€")

    private fun compactIn(v: Double, symbol: String): String {
        val a = abs(v)
        val (num, suffix) = when {
            a >= 1e9 -> String.format(loc, "%,.1f", a / 1e9) to (if (de) " Mrd." else "bn")
            a >= 1e6 -> String.format(loc, "%,.1f", a / 1e6) to (if (de) " Mio." else "m")
            a >= 1e4 -> String.format(loc, "%,.1f", a / 1e3) to (if (de) " Tsd." else "k")
            a >= 100 -> String.format(loc, "%,.0f", a) to ""
            else -> String.format(loc, "%,.2f", a) to ""
        }
        return withSymbol(num + suffix, symbol, v < 0)
    }

    private fun fmt(pattern: String) = DateTimeFormatter.ofPattern(pattern, loc)
    private fun at(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault())

    // Value for the filing of a further alert kind (Alarmarten): average, factor, last purchase day, value in dollars.
    fun alertExtra(tag: String, extra: Double): String = when (tag) {
        "ALERT_SMA_UP", "ALERT_SMA_DOWN", "ALERT_HIGH52", "ALERT_LOW52" -> priceEuro(extra)
        "ALERT_8K" -> num(extra, 0)
        "ALERT_VOLUME" -> num(extra, 1) + "×"
        "ALERT_EXDIV", "ALERT_EARNINGS" -> dayMonthNum(extra.toLong() * 86_400_000L + 43_200_000L)
        else -> compact(extra) + " $"
    }

    fun date(ts: Long): String = fmt(if (de) "dd.MM.yyyy" else "d MMM yyyy").format(at(ts))
    fun time(ts: Long): String = fmt("HH:mm").format(at(ts))
    fun dateTime(ts: Long): String = fmt(if (de) "dd.MM.yyyy, HH:mm" else "d MMM yyyy, HH:mm").format(at(ts))
    // [0.81] Date with time and indication of the time zone: for exchange trading in the exchange's local time, otherwise with the device's UTC offset
    fun timeWithZone(ts: Long, boerse: Boolean): String {
        val z = if (boerse) app.tryfolio.engine.MarketHours.zone else java.time.ZoneId.systemDefault()
        val zeit = fmt(if (de) "dd.MM.yyyy, HH:mm" else "d MMM yyyy, HH:mm").format(java.time.Instant.ofEpochMilli(ts).atZone(z))
        val zusatz = if (boerse) app.tryfolio.i18n.Rest081Texte.t("zeit.boerse")
            else app.tryfolio.engine.LaenderZusatz.utcText(z.rules.getOffset(java.time.Instant.ofEpochMilli(ts)).totalSeconds)
        return "$zeit ($zusatz)"
    }
    fun dayMonth(ts: Long): String = fmt(if (de) "dd. MMM" else "d MMM").format(at(ts))
    // Day and month as short as possible: "16.10." / "16 Oct".
    fun dayMonthNum(ts: Long): String = fmt(if (de) "dd.MM." else "d MMM").format(at(ts))
    // Like dayMonthNum, with year if the day is not in the current year.
    fun dayMonthNumWithYear(ts: Long, now: Long = System.currentTimeMillis()): String =
        if (at(ts).year == at(now).year) dayMonthNum(ts) else date(ts)
    fun dayOfMonth(ts: Long): String = fmt("dd").format(at(ts))
    fun monthShort(ts: Long): String = fmt("MMM").format(at(ts))
    fun monthYear(ym: YearMonth): String = ym.format(fmt("MMMM yyyy"))
    fun monthShortYear(ym: YearMonth): String = ym.format(fmt("MMM yy"))
    // Month chip: "Sept." in the current year, otherwise "Dez. 25".
    fun monthChip(ym: YearMonth, now: YearMonth = YearMonth.now()): String =
        if (ym.year == now.year) ym.format(fmt("MMM")) else ym.format(fmt("MMM yy"))
    fun weekdayDateTime(ts: Long): String = fmt(if (de) "EEEE, dd.MM.yyyy HH:mm" else "EEEE, d MMM yyyy HH:mm").format(at(ts))
    fun shortDate(ts: Long): String = fmt(if (de) "dd. MMM yy" else "d MMM yy").format(at(ts))

    // For the axis below the chart.
    fun axis(ts: Long, intraday: Boolean): String = if (intraday) time(ts) else dayMonth(ts)

    fun relative(ts: Long, now: Long = System.currentTimeMillis()): String {
        val d = now - ts
        return when {
            d < 60_000 -> S.justNow
            d < 3_600_000 -> S.minutesAgo(d / 60_000)
            d < 86_400_000 -> S.hoursAgo(d / 3_600_000)
            d < 7 * 86_400_000L -> S.daysAgo(d / 86_400_000L)
            else -> date(ts)
        }
    }

    // "in 3 Tagen", "morgen", "heute" (in 3 days, tomorrow, today) for dates.
    fun untilDay(ts: Long, now: Long = System.currentTimeMillis()): String {
        // Calendar days in local time (millisecond difference / 24 h turned tomorrow 01:00 into "heute" (today))
        val zone = java.time.ZoneId.systemDefault()
        fun dayOf(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
        val days = dayOf(ts) - dayOf(now)
        return if (days < 0) date(ts) else untilDays(days)
    }

    // Distance in calendar days as text: up to 45 days exactly in days, after that rounded to the nearest whole month
    // (58 days are „in 2 Monaten“ (in 2 months), never „in 1 Monat“).
    fun untilDays(days: Long): String = when {
        days <= 0L -> S.today.lowercase()
        days == 1L -> S.tomorrow.lowercase()
        days <= UNTIL_TAGE_MAX -> S.inDays(days)
        else -> S.inMonths((days / 30.4375).roundToLong().coerceAtLeast(2L))
    }

    const val UNTIL_TAGE_MAX = 45L
}

// Read an amount or number from an input field, in the notation of the chosen language (dezimal: decimal separator):
// German „1.000“ is a thousand, „1.000,50“ a thousand and fifty cents, English „1,000“ is a thousand. The other
// symbol alone with one or two places after it counts as decimal separator („1.5“, „2,50“), with exactly three places
// as thousands separator. Empty or unreadable inputs yield null.
fun parseAmountText(text: String, dezimal: Char = Fmt.decimalSep): Double? {
    val s = text.filter { !it.isWhitespace() && it != '\u00A0' }
    if (s.isEmpty() || s.any { it !in '0'..'9' && it != ',' && it != '.' }) return null
    val gruppe = if (dezimal == ',') '.' else ','
    val d = s.count { it == dezimal }
    val g = s.count { it == gruppe }
    val roh: String = when {
        d > 1 -> return null
        d == 1 -> {
            if (g > 0 && s.lastIndexOf(gruppe) > s.indexOf(dezimal)) return null
            s.replace(gruppe.toString(), "").replace(dezimal, '.')
        }
        g == 0 -> s
        g == 1 -> {
            val pos = s.indexOf(gruppe)
            val nach = s.length - pos - 1
            if (nach == 3 && pos in 1..3 && !s.startsWith("0$gruppe")) s.replace(gruppe.toString(), "") else s.replace(gruppe, '.')
        }
        else -> {
            val teile = s.split(gruppe)
            if (teile.first().length !in 1..3 || teile.drop(1).any { it.length != 3 }) return null
            teile.joinToString("")
        }
    }
    return roh.toDoubleOrNull()?.takeIf { it.isFinite() }
}
