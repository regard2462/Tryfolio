package app.tryfolio.data

import app.tryfolio.engine.KaufTagKurs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Instruments

enum class AssetType {
    STOCK, ETF, CRYPTO, INDEX,
    // Commodity (future): only as underlying for derivatives and CFDs. Currency pair: tradable as a spot holding since 0.80
    // (devisenHandel), otherwise underlying for derivatives and CFDs.
    COMMODITY, CURRENCY,
    // Government bond issued by the app (engine/Anleihen.kt), identifier starts with BOND:
    BOND;

    val directlyTradable: Boolean get() = this == STOCK || this == ETF || this == CRYPTO

    // [0.80] Buying and selling via the trade sheet: stocks, ETFs, crypto and currencies. Savings plan, import and
    // intraday review stay with directlyTradable.
    val devisenHandel: Boolean get() = directlyTradable || this == CURRENCY
}

@Serializable
data class Instrument(
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("type") val type: AssetType = AssetType.STOCK,
    @SerialName("currency") val currency: String = "EUR",
    @SerialName("isin") val isin: String = "",
    @SerialName("sector") val sector: String = "",
    // Company domain, from which the site icon is loaded if need be.
    @SerialName("domain") val domain: String = "",
)

// Live price of an underlying. All prices are in EUR; the original price is in nativePrice.
@Serializable
data class Quote(
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String = "",
    @SerialName("price") val price: Double = 0.0,
    @SerialName("prevClose") val prevClose: Double = 0.0,
    @SerialName("open") val open: Double = 0.0,
    @SerialName("dayHigh") val dayHigh: Double = 0.0,
    @SerialName("dayLow") val dayLow: Double = 0.0,
    @SerialName("weekHigh52") val weekHigh52: Double = 0.0,
    @SerialName("weekLow52") val weekLow52: Double = 0.0,
    @SerialName("marketCap") val marketCap: Double = 0.0,
    @SerialName("peRatio") val peRatio: Double = 0.0,
    @SerialName("volume") val volume: Double = 0.0,
    // Average daily volume of the last ten trading days (units), if Yahoo delivers it.
    @SerialName("avgVolume10") val avgVolume10: Double = 0.0,
    @SerialName("currency") val currency: String = "EUR",
    // Trading currency at the exchange; the prices above are already in EUR.
    @SerialName("nativeCurrency") val nativeCurrency: String = "EUR",
    @SerialName("nativePrice") val nativePrice: Double = 0.0,
    @SerialName("exchange") val exchange: String = "",
    @SerialName("marketState") val marketState: String = "",
    @SerialName("updatedAt") val updatedAt: Long = 0L,
    // Last price of the regular session, if price comes from pre-market or after-hours trading.
    @SerialName("regularPrice") val regularPrice: Double = 0.0,
    // Close before the last regular session in trading currency, as the source reports it; 0 = unknown.
    @SerialName("schlussDavor") val schlussDavor: Double = 0.0,
    // Exchange time of the quote price in ms; 0 = unknown.
    @SerialName("marketTime") val marketTime: Long = 0L,
    // Trading venue of the German secondary listing, if price comes from there (see Zweitnotiz); otherwise empty.
    @SerialName("secondaryExchange") val secondaryExchange: String = "",
    // Metrics from the extended query
    @SerialName("eps") val eps: Double = 0.0,
    @SerialName("dividendYield") val dividendYield: Double = 0.0,
    @SerialName("enterpriseValue") val enterpriseValue: Double = 0.0,
    @SerialName("targetPrice") val targetPrice: Double = 0.0,
    @SerialName("recommendation") val recommendation: String = "",
    @SerialName("analystCount") val analystCount: Int = 0,
    @SerialName("revenue") val revenue: Double = 0.0,
    @SerialName("ebitda") val ebitda: Double = 0.0,
    @SerialName("netIncome") val netIncome: Double = 0.0,
    @SerialName("revenueGrowth") val revenueGrowth: Double = 0.0,
    @SerialName("earningsDate") val earningsDate: Long = 0L,
    @SerialName("description") val description: String = "",
    // Before the open without a pre-market price: prevClose is the close before that, the change that of the last session
    @SerialName("letzteSitzung") val letzteSitzung: Boolean = false,
    // Overnight price in trading currency and its time in ms, if the source delivers it; otherwise 0.
    @SerialName("overnightPrice") val overnightPrice: Double = 0.0,
    @SerialName("overnightTime") val overnightTime: Long = 0L,
    // Close of the regular session according to the source of the overnight price (Nasdaq), 0 = take the regular price of the fetch
    @SerialName("overnightBezug") val overnightBezug: Double = 0.0,
    // Expected earnings per share according to the quote fetch (epsForward), 0 = unknown; cross-check for implausible metrics
    @SerialName("epsErwartet") val epsErwartet: Double = 0.0,
) {
    val change: Double get() = if (prevClose > 0) price - prevClose else 0.0
    val changePct: Double get() = if (prevClose > 0) (price / prevClose - 1.0) * 100.0 else 0.0
    // Change for market overviews and lists of the largest movements. It is the same as in the watchlist and on the
    // security page (changePct), also before trading starts with a pre-market price. Only if the price is the last close itself
    // and the daily change is at zero, the last close against the close before applies.
    val sitzungPct: Double get() {
        val vor = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
        return if (vor && secondaryExchange.isEmpty() && schlussDavor > 0 && regularPrice > 0 && price == prevClose) (regularPrice / schlussDavor - 1.0) * 100.0 else changePct
    }
    // [0.77] Movement of today, as home page and security page show it; null if there is no price today yet (before
    // trading starts without a pre-market price, weekend, holiday, old price). Next to a news item the
    // movement of the last session must not appear: it reads like the consequence of the news, even if the security rises today.
    fun todayPct(jetzt: Long): Double? {
        if (prevClose <= 0 || !price.isFinite()) return null
        val vor = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
        // Before trading starts the reference is the last close: without a pre-market price there is no movement today yet
        if (vor && secondaryExchange.isEmpty() && (price == prevClose || letzteSitzung)) return null
        val zeit = marketTime.takeIf { it > 0 } ?: updatedAt
        if (zeit > 0 && jetzt - zeit > HEUTE_MS) return null
        return changePct
    }

    val isOpen: Boolean get() = marketState.equals("REGULAR", true)
    val isExtendedHours: Boolean get() = marketState.equals("PRE", true) || marketState.equals("POST", true)

    // EUR per unit of the trading currency, to value strikes in trading currency.
    val fx: Double get() = if (nativePrice > 0 && price > 0) price / nativePrice else 1.0
}

// A price counts as today's price at most this long (close in New York at 22:00 until the morning in Europe)
private const val HEUTE_MS = 10 * 3_600_000L

@Serializable
data class Candle(@SerialName("t") val t: Long, @SerialName("open") val open: Double, @SerialName("high") val high: Double, @SerialName("low") val low: Double, @SerialName("close") val close: Double, @SerialName("volume") val volume: Double = 0.0)

// Price series with the trading window of the day. dayStart and dayEnd span the time axis in the day chart
// (with pre-market and after-hours trading), so that the line ends where the day stands.
// platz: identifier of the venues from which a day chart was built (engine/ChartStart); empty for other periods and old states.
// nurLokal: no source has responded, the candles come solely from the recording on the device (do not remember as a whole series)
data class Series(val candles: List<Candle>, val dayStart: Long = 0L, val dayEnd: Long = 0L, val platz: String = "", val nurLokal: Boolean = false) {
    // true if trading window and prices overlap. After market close Yahoo sometimes already reports the
    // window of the next trading day while the prices are still from the last one.
    val fensterPasst: Boolean
        get() = dayStart > 0L && dayEnd > dayStart && candles.isNotEmpty() && candles.last().t >= dayStart && candles.first().t <= dayEnd
}

// Periods of the chart. Up to one month intraday prices are loaded, so that all trading hours are visible.
enum class Range(val yahooRange: String, val yahooInterval: String, val intraday: Boolean) {
    D1("1d", "2m", true),
    W1("5d", "15m", true),
    M1("1mo", "30m", true),
    M3("3mo", "1d", false),
    M6("6mo", "1d", false),
    Y1("1y", "1d", false),
    // „max“ fetches the whole listing history (MarketApi.candles); Yahoo otherwise delivers only quarterly values with range=max
    MAX("max", "1wk", false),
}

// Derivatives

enum class DerivativeKind {
    KO_LONG, KO_SHORT,          // Knock-out certificates (turbo)
    FACTOR_LONG, FACTOR_SHORT,  // Factor certificates (daily leverage)
    CALL, PUT,                  // Warrants
}

val DerivativeKind.isLong: Boolean
    get() = this == DerivativeKind.KO_LONG || this == DerivativeKind.FACTOR_LONG || this == DerivativeKind.CALL

val DerivativeKind.isKnockout: Boolean
    get() = this == DerivativeKind.KO_LONG || this == DerivativeKind.KO_SHORT

val DerivativeKind.isFactor: Boolean
    get() = this == DerivativeKind.FACTOR_LONG || this == DerivativeKind.FACTOR_SHORT

val DerivativeKind.isOption: Boolean
    get() = this == DerivativeKind.CALL || this == DerivativeKind.PUT

// Leveraged product on an underlying. Pricing calculates all prices from the live price of the underlying, there is no own
// market. Strike and barrier are, as with real products, in the trading currency (ccy).
@Serializable
data class Derivative(
    @SerialName("id") val id: String,
    @SerialName("underlying") val underlying: String,           // Symbol of the underlying
    @SerialName("underlyingName") val underlyingName: String,
    @SerialName("kind") val kind: DerivativeKind,
    @SerialName("strike") val strike: Double = 0.0,         // Strike (KO, warrant) in ccy
    @SerialName("barrier") val barrier: Double = 0.0,        // Knock-out barrier in ccy
    @SerialName("ratio") val ratio: Double = 1.0,          // Cover ratio: how many certificates = 1 underlying
    @SerialName("factor") val factor: Double = 0.0,         // Factor certificate: daily leverage (e.g. 3, -5)
    @SerialName("expiry") val expiry: Long = 0L,            // 0 = open end
    @SerialName("vol") val vol: Double = 0.30,           // implied volatility for warrants
    @SerialName("createdAt") val createdAt: Long = 0L,
    // Factor certificates are path-dependent: the last state is carried forward.
    @SerialName("factorPrice") val factorPrice: Double = 0.0,
    @SerialName("factorRef") val factorRef: Double = 0.0,
    // Day (days since 1970, UTC) of the last daily roll-forward of the factor certificate; 0 = not tracked yet.
    @SerialName("factorRefTag") val factorRefTag: Long = 0L,
    // Time of the knock-out; the product stays visible in the portfolio until redemption.
    @SerialName("knockedOutAt") val knockedOutAt: Long = 0L,
    // Residual value per unit in EUR after the knock-out (since 5.94), 0 = minimum value Pricing.KO_RESIDUAL.
    @SerialName("restwert") val restwert: Double = 0.0,
    // Currency of strike and barrier.
    @SerialName("ccy") val ccy: String = "EUR",
    // Issuer: for warrants one of the houses from the list, otherwise the house issuer.
    @SerialName("issuer") val issuer: String = "",
    // Nominal leverage at issue, freely selectable, also with decimals.
    @SerialName("nominalLeverage") val nominalLeverage: Double = 0.0,
    // [0.77] Sold option (option writing): the position is in the portfolio with a negative share count, its value is a
    // liability. Own identifier, so that a bought option with the same terms can exist beside it.
    @SerialName("verkauft") val verkauft: Boolean = false,
    // [0.77] Group of the legs opened together from the options calculator; empty = none.
    @SerialName("gruppe") val gruppe: String = "",
    // [0.78] vol comes from the price of an exchange-traded contract (options calculator), not from the volatility
    // of the underlying.
    @SerialName("ivKontrakt") val ivKontrakt: Boolean = false,
    // [0.88] Real ISIN of the issuer for a self-entered product (master data from the key information document), otherwise empty.
    // Old states do not know the field and load with an empty value.
    @SerialName("eigeneIsin") val eigeneIsin: String = "",
) {
    val isKnockedOut: Boolean get() = knockedOutAt > 0L
}

// Portfolio

// Purchase lot for tax by FIFO (since 5.94): units, price per unit in EUR, time of purchase, purchase fee.
@Serializable
data class Lot(@SerialName("qty") val qty: Double, @SerialName("price") val price: Double, @SerialName("ts") val ts: Long, @SerialName("fee") val fee: Double = 0.0)

// One position: either an underlying (key = symbol) or a derivative (key = its id).
@Serializable
data class Position(
    @SerialName("key") val key: String,
    @SerialName("name") val name: String,
    @SerialName("symbol") val symbol: String,               // Underlying symbol (identical to key for stocks)
    @SerialName("qty") val qty: Double,
    @SerialName("avgPrice") val avgPrice: Double,             // Cost basis per unit in EUR
    @SerialName("openedAt") val openedAt: Long,
    @SerialName("derivative") val derivative: Derivative? = null,
    // Time of takeover into the portfolio on import; 0 = bought in the app. Dividends only count from then on.
    @SerialName("importedAt") val importedAt: Long = 0L,
    // Purchase lots, oldest first; empty for positions from before 5.94 (then the cost basis counts as one lot).
    @SerialName("lots") val lots: List<Lot> = emptyList(),
    // Type of the security (AssetType) at purchase or takeover, if it was known; empty = unknown (older states).
    @SerialName("art") val art: String = "",
) {
    val invested: Double get() = qty * avgPrice

    // Stored type, otherwise null.
    val artOderNull: AssetType? get() = AssetType.entries.firstOrNull { it.name == art }
    val isDerivative: Boolean get() = derivative != null
    val isKnockedOut: Boolean get() = derivative?.isKnockedOut == true
    // [0.77] Sold option: qty is negative, avgPrice the premium received per unit.
    val verkauft: Boolean get() = derivative?.verkauft == true
}

// [0.77] Cover of sold options of a group: tied-up cash (highest possible payment at expiry in the
// currency of the strike, converted with fx) and tied-up stocks of the underlying for sold calls.
@Serializable
data class Bindung(
    @SerialName("gruppe") val gruppe: String,
    @SerialName("symbol") val symbol: String,
    // Highest payment at expiry in the trading currency of the strike.
    @SerialName("betrag") val betrag: Double = 0.0,
    // Euro per unit of the trading currency, updated with fresh rates.
    @SerialName("fx") val fx: Double = 1.0,
    // Tied-up stocks of the underlying; the group never ties up more than at opening.
    @SerialName("stueck") val stueck: Double = 0.0,
    // Expiry of the group (ms), for the display.
    @SerialName("bis") val bis: Long = 0L,
) {
    val cash: Double get() = betrag * fx
}

// Legacy: open CFD position from states before the removal of CFDs. Is closed out on the first run (engine/Cfd),
// the class stays, so that old states and backups are readable.
@Serializable
data class CfdPosition(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    // AssetType at opening (name), determines margin and spread
    @SerialName("art") val art: String = "",
    @SerialName("long") val long: Boolean = true,
    @SerialName("qty") val qty: Double,
    // Opening price including half the spread in trading currency
    @SerialName("openNative") val openNative: Double,
    @SerialName("ccy") val ccy: String = "EUR",
    // Nominal value at opening in EUR
    @SerialName("nominalOpen") val nominalOpen: Double = 0.0,
    // Tied-up margin in EUR and its rate in percent
    @SerialName("sicherheit") val sicherheit: Double = 0.0,
    @SerialName("satz") val satz: Double = 0.0,
    @SerialName("openedAt") val openedAt: Long = 0L,
    // Financing charged so far in EUR; a credit (short with high interest) is negative
    @SerialName("finanzierung") val finanzierung: Double = 0.0,
    // Day (days since 1970) up to which the financing is booked
    @SerialName("finTag") val finTag: Long = 0L,
)

// Which metric is shown on the right in the portfolio list. A tap on the number cycles in this
// order: daily trend relative, daily trend absolute, since purchase relative, since purchase absolute.
enum class Metric {
    TODAY_PCT, TODAY_ABS, SINCE_BUY_PCT, SINCE_BUY_ABS;

    val next: Metric get() = entries[(ordinal + 1) % entries.size]
    val isSinceBuy: Boolean get() = this == SINCE_BUY_PCT || this == SINCE_BUY_ABS
    val isAbsolute: Boolean get() = this == TODAY_ABS || this == SINCE_BUY_ABS
}

// Metric in the watchlist: daily trend, development since adding or since the first
// adding. The last exists only if a security was taken off the watchlist and added again;
// otherwise it would be the same number as „seit Hinzufuegen“.
enum class WatchMetric {
    TODAY_PCT, TODAY_ABS, SINCE_ADDED_PCT, SINCE_ADDED_ABS, SINCE_FIRST_PCT, SINCE_FIRST_ABS;

    val next: WatchMetric get() = next(true)

    // Next metric; without mitErstem the two „seit erstem Hinzufuegen“ are skipped.
    fun next(mitErstem: Boolean): WatchMetric {
        var n = entries[(ordinal + 1) % entries.size]
        if (!mitErstem && n.isSinceFirst) n = TODAY_PCT
        return n
    }

    val isSinceAdded: Boolean get() = this == SINCE_ADDED_PCT || this == SINCE_ADDED_ABS
    val isSinceFirst: Boolean get() = this == SINCE_FIRST_PCT || this == SINCE_FIRST_ABS
    val isAbsolute: Boolean get() = this == TODAY_ABS || this == SINCE_ADDED_ABS || this == SINCE_FIRST_ABS
}

// Price and time when a security came onto the watchlist. The entry is kept when removing. firstAddedAt
// and firstPrice apply to the first adding, addedAt and price to the last. If the first ones are missing, the
// last one also counts as the first.
@Serializable
data class WatchMeta(@SerialName("addedAt") val addedAt: Long, @SerialName("price") val price: Double, @SerialName("firstAddedAt") val firstAddedAt: Long = 0L, @SerialName("firstPrice") val firstPrice: Double = 0.0) {
    val ersterZeitpunkt: Long get() = if (firstAddedAt > 0L) firstAddedAt else addedAt
    val ersterKurs: Double get() = if (firstPrice > 0.0) firstPrice else price

    val wiederAufgenommen: Boolean get() = firstAddedAt > 0L && firstAddedAt < addedAt
}

// A named watchlist (since 0.76).
@Serializable
// gewichte (since 0.82, optional): symbol to share in percent, e.g. when importing a portfolio. Empty = equally weighted.
// hebel (since 0.84): watched leveraged products of this list with their full terms. They are deliberately not in symbole,
// because everything that reads symbols (prices, news, heatmap, analysis) shall see only real securities.
data class Watchliste(
    @SerialName("name") val name: String,
    @SerialName("symbole") val symbole: List<String> = emptyList(),
    @SerialName("gewichte") val gewichte: Map<String, Double> = emptyMap(),
    @SerialName("hebel") val hebel: List<Derivative> = emptyList(),
    // Fixed identifier of the list (since 0.88), to which its view in the settings is attached; empty until assigned.
    @SerialName("id") val id: String = "",
)

enum class Side { BUY, SELL }
enum class OrderType { MARKET, LIMIT, STOP, TRAILING_STOP }
enum class OrderStatus { OPEN, FILLED, CANCELLED, REJECTED, EXPIRED }

// Validity of a limit/stop order: until market close or 360 days.
enum class Validity { DAY, GTC }

@Serializable
data class Order(
    @SerialName("id") val id: String,
    @SerialName("key") val key: String,
    @SerialName("name") val name: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("side") val side: Side,
    @SerialName("type") val type: OrderType,
    @SerialName("qty") val qty: Double,
    // Limit or stop price; for trailing stops the trailed stop price.
    @SerialName("limitPrice") val limitPrice: Double = 0.0,
    @SerialName("status") val status: OrderStatus = OrderStatus.OPEN,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("executedAt") val executedAt: Long = 0L,
    @SerialName("executedPrice") val executedPrice: Double = 0.0,
    @SerialName("note") val note: String = "",
    @SerialName("derivative") val derivative: Derivative? = null,
    @SerialName("validity") val validity: Validity = Validity.GTC,
    // Time from which the order expires; 0 = derived from validity.
    @SerialName("expiresAt") val expiresAt: Long = 0L,
    // Trailing stop: distance in percent from the high (sale) or low (purchase).
    @SerialName("trailPct") val trailPct: Double = 0.0,
    // Trailing stop: high or low since placing the order.
    @SerialName("trailRef") val trailRef: Double = 0.0,
    // Machine-readable reason for cancellation/rejection, displayed localized.
    @SerialName("reason") val reason: String = "",
    // Since 0.78: identifier of the linked counter order (stop with profit target, see OrderPaar); empty = single order.
    @SerialName("paar") val paar: String = "",
    // Limit or stop price as it was in the display currency when placing, and that currency (identifier such as "USD"):
    // the order shows the same number as the confirmation, even if the exchange rate changes afterwards. 0 = not remembered.
    @SerialName("limitAnzeige") val limitAnzeige: Double = 0.0,
    @SerialName("limitWaehrung") val limitWaehrung: String = "",
)

enum class PlanInterval { WEEKLY, BIWEEKLY, MONTHLY, QUARTERLY }

// Savings plan with a fixed amount. dayOfMonth is the execution day (2 = start, 16 = middle of the month);
// biweekly plans run on the 2nd and 16th, weekly ones every seven days from createdAt.
@Serializable
data class SavingsPlan(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("amount") val amount: Double,
    @SerialName("dayOfMonth") val dayOfMonth: Int,
    @SerialName("lastRun") val lastRun: Long = 0L,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("interval") val interval: PlanInterval = PlanInterval.MONTHLY,
    @SerialName("paused") val paused: Boolean = false,
    // Sum of all executions.
    @SerialName("invested") val invested: Double = 0.0,
    @SerialName("executions") val executions: Int = 0,
    // Last failure (insufficient cash); 0 = none.
    @SerialName("lastFailed") val lastFailed: Long = 0L,
    // Time of execution in minutes after midnight (local time); -1 = on the execution day as soon as a price is there.
    @SerialName("uhrzeit") val uhrzeit: Int = -1,
)

// Maximum length of a note per security (characters).
const val NOTIZ_MAX = 2000

// Price alert: notifies as soon as the price crosses above or below the mark, and is then deleted.
@Serializable
data class PriceAlert(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("target") val target: Double,
    // true = alert when the price rises to or above the mark; false = to or below.
    @SerialName("above") val above: Boolean,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("referencePrice") val referencePrice: Double = 0.0,
    // Since 5.4: alert on the daily movement. If the value is greater than 0, the alert notifies as soon as the price moves by at
    // least this many percent on a trading day (up or down), at most once per day, and stays
    // in place; target and above then do not apply.
    @SerialName("tagesProzent") val tagesProzent: Double = 0.0,
    // Trading day (days since 1970 in exchange time) of the last notification of a daily alert.
    @SerialName("gemeldetAm") val gemeldetAm: Long = 0L,
    // Since 0.76: further kinds (see Alarmarten): SMA50, VOL2, EXDIV, INSIDER; empty = price mark or daily movement.
    // target and above then do not apply. zustand: side of the price relative to the average (1 above, -1 below, 0 unknown),
    // merk: last notified ex-date or last notified insider filing.
    @SerialName("art") val art: String = "",
    @SerialName("zustand") val zustand: Int = 0,
    @SerialName("merk") val merk: String = "",
    // Since 0.87: days before the date on which the reminder for earnings or ex-date fires (0 = on the day itself).
    @SerialName("vorlaufTage") val vorlaufTage: Int = 1,
    // Since 0.88: unusual movement (art SIGMA) notifies from tagesProzent percent and sigma times the usual daily volatility.
    @SerialName("sigma") val sigma: Double = 0.0,
    // Repetition of a daily alert (movement, sigma): 0 = once per trading day, otherwise again at the earliest after this many minutes,
    // if the movement has grown further since the last notification. letzteMeldung in ms.
    @SerialName("abkuehlMin") val abkuehlMin: Int = 0,
    @SerialName("letzteMeldung") val letzteMeldung: Long = 0L,
    // Paused from the notification until the user arms it again.
    @SerialName("pausiert") val pausiert: Boolean = false,
    // Also notifies during quiet hours, via the channel „zeitkritisch“.
    @SerialName("zeitkritisch") val zeitkritisch: Boolean = false,
    // Since 0.88: time at which a price mark has notified (0 = armed). It stays as „ausgeloest“ (triggered) and can be
    // armed again or deleted; until then it is no longer checked.
    @SerialName("ausgeloestAm") val ausgeloestAm: Long = 0L,
)

// CFD: only in old bookings (tags CFD_OPEN, CFD_CLOSE, CFD_FIN, CFD_LIQ); the value must stay, so that old states are readable.
enum class TxType { DEPOSIT, WITHDRAWAL, BUY, SELL, FEE, INTEREST, KNOCKOUT, EXPIRY, DIVIDEND, TAX, ALERT, PLAN, BET, SPLIT, CFD }

// Booking. The display generates title and second line from tag, via and key in the chosen language.
// Older bookings without these fields keep their texts in title and subtitle.
@Serializable
data class Transaction(
    @SerialName("id") val id: String,
    @SerialName("ts") val ts: Long,
    @SerialName("type") val type: TxType,
    @SerialName("title") val title: String,
    @SerialName("subtitle") val subtitle: String = "",
    // Effect on the settlement account: negative = outflow.
    @SerialName("amount") val amount: Double = 0.0,
    @SerialName("qty") val qty: Double = 0.0,
    @SerialName("price") val price: Double = 0.0,
    @SerialName("symbol") val symbol: String = "",
    // Withheld tax, already included in amount.
    @SerialName("tax") val tax: Double = 0.0,
    // Realized result on sales (before taxes).
    @SerialName("realized") val realized: Double = 0.0,
    // Free text of the user (trading journal).
    @SerialName("note") val note: String = "",
    // Fee belonging to this booking (informational only).
    @SerialName("fee") val fee: Double = 0.0,
    // Portfolio key (for derivatives the product identifier), otherwise like symbol.
    @SerialName("key") val key: String = "",
    // Kind of booking for the localized display: OPENING, DEPOSIT, WITHDRAWAL, FEE, INTEREST, KO_SETTLE, EXPIRY,
    // EXPIRY_WORTHLESS, DIVIDEND, ALERT_ABOVE, ALERT_BELOW, ALERT_MOVE, PLAN_FAILED, BUY, SELL, TRANSFER_IN (import),
    // since 0.77 SELL_OPEN, BUY_CLOSE, EXPIRY_SOLD, EXPIRY_SOLD_WORTHLESS (sold options).
    @SerialName("tag") val tag: String = "",
    // Trigger: "" (manual), PLAN (savings plan), IMPORT (taken-over position), ORDER (limit/stop).
    @SerialName("via") val via: String = "",
    // Additional value per kind, such as interest rate in percent or alert mark.
    @SerialName("extra") val extra: Double = 0.0,
    // End of the position if it lies before the booking: knock-out (redemption two days later) or expiry
    // of a warrant. 0 = like ts.
    @SerialName("closedAt") val closedAt: Long = 0L,
    // The product on purchase, sale, knock-out and expiry, so that it can still be valued in the portfolio history after the sale
    // for the holding period.
    @SerialName("derivative") val derivative: Derivative? = null,
    // Takeover: time at which the units came into the portfolio (ts carries the purchase date); 0 = no takeover or unknown.
    @SerialName("importedAt") val importedAt: Long = 0L,
) {
    val posKey: String get() = key.ifBlank { symbol }

    // [0.77] Booking for a sold option: SELL opens (tag SELL_OPEN), BUY buys back (BUY_CLOSE),
    // EXPIRY settles at expiry. qty is always positive.
    val verkaufteOption: Boolean get() = derivative?.verkauft == true

    // Effect on the holding in units: purchase plus, sale, knock-out and expiry minus. Sold options are in the portfolio with
    // a negative holding, their expiry brings it back to zero.
    val bestandsDelta: Double get() = when (type) {
        TxType.BUY -> qty
        TxType.SELL -> -qty
        TxType.KNOCKOUT, TxType.EXPIRY -> if (verkaufteOption) qty else -qty
        else -> 0.0
    }

    // Opens a position (purchase, sale of an option to open) or closes it (sale, buyback,
    // knock-out, expiry). The realized result is in the closing bookings.
    val eroeffnet: Boolean get() = (type == TxType.BUY && !verkaufteOption) || (type == TxType.SELL && verkaufteOption)
    val schliesst: Boolean get() = (type == TxType.SELL && !verkaufteOption) || (type == TxType.BUY && verkaufteOption) ||
        type == TxType.KNOCKOUT || type == TxType.EXPIRY
}

// Tax state of the current year: used tax allowance (Freistellungsauftrag), loss offset pools
// and withheld taxes. At the turn of the year allowance and tax sum are reset,
// the pools move into the new year.
@Serializable
data class TaxState(
    @SerialName("year") val year: Int = 0,
    @SerialName("allowanceUsed") val allowanceUsed: Double = 0.0,
    @SerialName("lossPotStocks") val lossPotStocks: Double = 0.0,
    @SerialName("lossPotGeneral") val lossPotGeneral: Double = 0.0,
    @SerialName("taxPaid") val taxPaid: Double = 0.0,
    @SerialName("gainsStocks") val gainsStocks: Double = 0.0,
    @SerialName("gainsGeneral") val gainsGeneral: Double = 0.0,
    // Since 5.94: taxed income and used allowance of the year per pool type, for the refund on losses.
    @SerialName("taxedStocks") val taxedStocks: Double = 0.0,
    @SerialName("taxedGeneral") val taxedGeneral: Double = 0.0,
    @SerialName("allowanceStocks") val allowanceStocks: Double = 0.0,
    @SerialName("allowanceGeneral") val allowanceGeneral: Double = 0.0,
    // Crypto result of the year from sales within one year (§ 23 EStG), without tax deduction.
    @SerialName("privateGains") val privateGains: Double = 0.0,
    // [0.80] Result of the year from sales of foreign currency within the period (§ 23 EStG), without tax deduction; in
    // countries with an exemption limit or exception per trade (Steuerland.Eintrag.devFreigrenze) the sum of all currency gains.
    @SerialName("devisenGains") val devisenGains: Double = 0.0,
)

@Serializable
data class Snapshot(
    @SerialName("ts") val ts: Long,
    @SerialName("value") val value: Double,
    // Nullable, because old entries only contain the total wealth.
    @SerialName("securities") val securities: Double? = null,
    @SerialName("profit") val profit: Double? = null,
)

@Serializable
data class Account(
    @SerialName("cash") val cash: Double = 0.0,
    @SerialName("deposited") val deposited: Double = 0.0,
    @SerialName("positions") val positions: List<Position> = emptyList(),
    @SerialName("orders") val orders: List<Order> = emptyList(),
    @SerialName("transactions") val transactions: List<Transaction> = emptyList(),
    @SerialName("history") val history: List<Snapshot> = emptyList(),
    // Since 0.76 several lists: the first keeps the old name „watchlist“ in storage, so that older states and
    // backups become the first list without detour. Name empty = default name. Read via watchlist (union).
    @SerialName("watchlist") val ersteListe: List<String> = emptyList(),
    @SerialName("ersteListeName") val ersteListeName: String = "",
    @SerialName("weitereListen") val weitereListen: List<Watchliste> = emptyList(),
    // Since 0.82: optional weights of the first list (percent per symbol). Old states and backups have none.
    @SerialName("ersteListeGewichte") val ersteListeGewichte: Map<String, Double> = emptyMap(),
    // Since 0.84: watched leveraged products of the first list (see Watchliste.hebel). Old states and backups have none.
    @SerialName("ersteListeHebel") val ersteListeHebel: List<Derivative> = emptyList(),
    // Since 0.88: fixed identifier of the first list (see Watchliste.id)
    @SerialName("ersteListeId") val ersteListeId: String = "",
    @SerialName("plans") val plans: List<SavingsPlan> = emptyList(),
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("lastMaintainDay") val lastMaintainDay: Long = 0L,
    // Since 0.78: time (ms) of the last cycle with fresh prices; 0 = none yet. After a longer pause
    // engine/Nachholen catches up orders and savings plans from here on.
    @SerialName("letzterLauf") val letzterLauf: Long = 0L,
    @SerialName("lastInterestDay") val lastInterestDay: Long = 0L,
    @SerialName("alerts") val alerts: List<PriceAlert> = emptyList(),
    @SerialName("tax") val tax: TaxState = TaxState(),
    // Interest accrued since the last credit (calculated daily, booked monthly).
    @SerialName("interestAccrued") val interestAccrued: Double = 0.0,
    @SerialName("withdrawn") val withdrawn: Double = 0.0,
    // Price and time per watchlist entry, for "seit Hinzufuegen".
    @SerialName("watchMeta") val watchMeta: Map<String, WatchMeta> = emptyMap(),
    // Cost basis value of all taken-over positions (import without cash flow).
    @SerialName("transferredIn") val transferredIn: Double = 0.0,
    // Practice bets on prediction markets, open and closed.
    @SerialName("wetten") val wetten: List<Wette> = emptyList(),
    // Own notes per security (symbol), since 5.4.
    @SerialName("notizen") val notizen: Map<String, String> = emptyMap(),
    // Since 5.91: investment thesis per security (symbol), the reason for purchase is in notizen.
    @SerialName("thesen") val thesen: Map<String, These> = emptyMap(),
    // Topics of the annual report the person has checked by hand, per security (symbol).
    @SerialName("ownChecks") val ownChecks: Map<String, List<OwnCheck>> = emptyMap(),
    // Since 5.91: own portfolio rules, checked as a warning on purchase.
    @SerialName("depotRegeln") val depotRegeln: DepotRegeln = DepotRegeln(),
    // Since 5.91: counters for the evaluation of theses and rules.
    @SerialName("theseZaehler") val theseZaehler: TheseZaehler = TheseZaehler(),
    // Since 5.91: monthly virtual deposit; null = none.
    @SerialName("einzahlplan") val einzahlplan: Einzahlplan? = null,
    // Since 5.92: own choice per security (symbol) whether dividends are reinvested; without an entry the setting applies.
    @SerialName("wiederanlage") val wiederanlage: Map<String, Boolean> = emptyMap(),
    // Since 0.73: own choice of country per stock (symbol, alpha-2 country code) for the country diversification of the portfolio; without
    // an entry the automatic assignment by activity applies.
    @SerialName("herkunftWahl") val herkunftWahl: Map<String, String> = emptyMap(),
    // Since 0.77: cover of sold options per group.
    @SerialName("bindungen") val bindungen: List<Bindung> = emptyList(),
    // Since 0.80: open CFDs. Old states and backups have none.
    @SerialName("cfds") val cfds: List<CfdPosition> = emptyList(),
) {
    // All lists in order; the first may carry an empty name (default name).
    val watchlisten: List<Watchliste> get() = listOf(Watchliste(ersteListeName, ersteListe, ersteListeGewichte, ersteListeHebel, ersteListeId)) + weitereListen

    // Union of all lists without duplicates: what is watched anywhere.
    val watchlist: List<String> get() = if (weitereListen.isEmpty()) ersteListe else (ersteListe + weitereListen.flatMap { it.symbole }).distinct()

    // All watched leveraged products without duplicates (a product can be on several lists).
    val hebelAlle: List<Derivative> get() = watchlisten.flatMap { it.hebel }.distinctBy { it.id }

    // Capital against which the result is measured: deposits plus cost basis value of imported positions.
    val capitalBase: Double get() = deposited + transferredIn

    // Cash that open buy orders already claim.
    val reserved: Double
        get() = orders.filter { it.status == OrderStatus.OPEN && it.side == Side.BUY }
            .sumOf { it.qty * it.limitPrice + 1.0 }

    // [0.77] Cash that sold options tie up; not available for purchases and withdrawals.
    val gebunden: Double get() = bindungen.sumOf { it.cash }

    // Free for purchases, bets and withdrawals: cash without reserve of open buy orders and without tied-up amounts.
    val frei: Double get() = cash - reserved - gebunden

    // Stocks of symbol that cover sold calls.
    fun boundShares(symbol: String): Double = bindungen.filter { it.symbol == symbol }.sumOf { it.stueck }
}

// A topic of the annual report (ReportReading.Topic by name) checked by hand: day of the tick and filing date of the report it was based on ("" if unknown)
@Serializable
data class OwnCheck(
    @SerialName("topic") val topic: String = "",
    @SerialName("day") val day: String = "",
    @SerialName("report") val report: String = "",
)

// Investment thesis for a security (since 5.91). The reason for purchase is in the security's note (Account.notizen), here
// are exit condition, upper limit and review date.
@Serializable
data class These(
    @SerialName("ausstieg") val ausstieg: String = "",
    // Maximum share of the position in the portfolio in percent; 0 = no limit.
    @SerialName("obergrenze") val obergrenze: Double = 0.0,
    // Next review date; 0 = none.
    @SerialName("pruefAm") val pruefAm: Long = 0L,
    @SerialName("seit") val seit: Long = 0L,
    // Time of the last reminder of the review date; 0 = none yet.
    @SerialName("gemeldetAm") val gemeldetAm: Long = 0L,
    // The reason for purchase that the thesis wrote into the security's note; on a cancelled order the app takes it out again.
    @SerialName("grund") val grund: String = "",
)

// Own portfolio rules (since 5.91). 0 or false = rule off. Shares in percent of the portfolio (securities and cash).
@Serializable
data class DepotRegeln(
    @SerialName("maxPosition") val maxPosition: Double = 0.0,
    @SerialName("keineHebel") val keineHebel: Boolean = false,
    @SerialName("minBargeld") val minBargeld: Double = 0.0,
    // Since 0.78 risk rules (engine/Risikoregeln): maximum loss per trade and per day in percent of the portfolio,
    // new trades per day, minimum reward-to-risk ratio.
    @SerialName("maxVerlustGeschaeft") val maxVerlustGeschaeft: Double = 0.0,
    @SerialName("maxVerlustTag") val maxVerlustTag: Double = 0.0,
    @SerialName("maxGeschaefteTag") val maxGeschaefteTag: Int = 0,
    @SerialName("minChanceRisiko") val minChanceRisiko: Double = 0.0,
) {
    val aktiv: Boolean get() = maxPosition > 0 || keineHebel || minBargeld > 0
    // Number of switched-on rules, for the key statement in the portfolio check (0.80)
    val anzahlAktiv: Int get() = listOf(
        maxPosition > 0, keineHebel, minBargeld > 0, maxVerlustGeschaeft > 0, maxVerlustTag > 0, maxGeschaefteTag > 0, minChanceRisiko > 0,
    ).count { it }
    val risikoAktiv: Boolean get() = maxVerlustGeschaeft > 0 || maxVerlustTag > 0 || maxGeschaefteTag > 0 || minChanceRisiko > 0
}

// Counters for the evaluation (since 5.91): purchases, of which with thesis, confirmed review dates, „Verkaufen erwaegen“ (consider selling)
// and purchases that violated an own rule.
@Serializable
data class TheseZaehler(
    @SerialName("kaeufe") val kaeufe: Int = 0,
    @SerialName("mitThese") val mitThese: Int = 0,
    @SerialName("bestaetigt") val bestaetigt: Int = 0,
    @SerialName("erwogen") val erwogen: Int = 0,
    @SerialName("regelbrueche") val regelbrueche: Int = 0,
)

// Monthly virtual deposit (since 5.91). tag is the day of the month (in short months the last one),
// letzterMonat the last booked month as year x 12 + month.
@Serializable
data class Einzahlplan(
    @SerialName("betrag") val betrag: Double,
    @SerialName("tag") val tag: Int,
    @SerialName("pausiert") val pausiert: Boolean = false,
    @SerialName("letzterMonat") val letzterMonat: Int = 0,
    @SerialName("erstellt") val erstellt: Long = 0L,
    @SerialName("ausfuehrungen") val ausfuehrungen: Int = 0,
    @SerialName("summe") val summe: Double = 0.0,
)

// Master data of a company from public sources (Wikidata/Wikipedia): ISIN, logo,
// website and the description in both languages. Loaded and stored once per symbol.
@Serializable
data class CompanyInfo(
    @SerialName("symbol") val symbol: String,
    @SerialName("isin") val isin: String = "",
    @SerialName("logoUrl") val logoUrl: String = "",
    @SerialName("website") val website: String = "",
    @SerialName("descriptionDe") val descriptionDe: String = "",
    @SerialName("descriptionEn") val descriptionEn: String = "",
    @SerialName("fetchedAt") val fetchedAt: Long = 0L,
    // true if the search found nothing; then it is not asked again constantly.
    @SerialName("missing") val missing: Boolean = false,
    // Addresses of the Wikipedia articles the descriptions come from; empty if there is none.
    @SerialName("articleDe") val articleDe: String = "",
    @SerialName("articleEn") val articleEn: String = "",
    // Time of the last edit of the articles (milliseconds), 0 without a value: date of the figures in the excerpt
    @SerialName("standDe") val standDe: Long = 0L,
    @SerialName("standEn") val standEn: Long = 0L,
)

// Practice bet on a prediction market: a market at Polymarket or Kalshi, one side (yes or no, or
// one of two teams). A share pays 1 euro if it occurs, the price is the probability.
@Serializable
data class Wette(
    @SerialName("id") val id: String,
    // POLYMARKET or KALSHI.
    @SerialName("quelle") val quelle: String,
    // Polymarket: identifier of the market; Kalshi: ticker of the market.
    @SerialName("markt") val markt: String,
    // Polymarket: slug of the event; Kalshi: ticker of the event.
    @SerialName("ereignis") val ereignis: String,
    @SerialName("titel") val titel: String,
    // Outcome or question of the market (for events with one market the question).
    @SerialName("frage") val frage: String,
    // 0 = first side (yes), 1 = second side (no).
    @SerialName("seite") val seite: Int,
    @SerialName("seitenName") val seitenName: String,
    @SerialName("anteile") val anteile: Double,
    // Average purchase price per share in euros (0 to 1).
    @SerialName("einstand") val einstand: Double,
    // Last known price of the side.
    @SerialName("kurs") val kurs: Double,
    @SerialName("kursAm") val kursAm: Long,
    @SerialName("eroeffnet") val eroeffnet: Long,
    @SerialName("ende") val ende: Long = 0L,
    // Polymarket: token of the side for the history.
    @SerialName("token") val token: String = "",
    // Kalshi: series for the history.
    @SerialName("serie") val serie: String = "",
    @SerialName("bild") val bild: String = "",
    @SerialName("status") val status: String = OFFEN,
    @SerialName("geschlossen") val geschlossen: Long = 0L,
    // Proceeds on sale or payout on resolution.
    @SerialName("erloes") val erloes: Double = 0.0,
) {
    val offen: Boolean get() = status == OFFEN
    val einsatz: Double get() = anteile * einstand
    val wert: Double get() = if (offen) anteile * kurs else 0.0

    companion object {
        const val OFFEN = "OFFEN"
        const val GEWONNEN = "GEWONNEN"
        const val VERLOREN = "VERLOREN"
        const val VERKAUFT = "VERKAUFT"
        // Resolved with a partial payout (such as 50/50).
        const val AUFGELOEST = "AUFGELOEST"
    }
}

// Valued portfolio, recalculated with current prices.
data class Valuation(
    val positions: List<ValuedPosition> = emptyList(),
    val cash: Double = 0.0,
    val deposited: Double = 0.0,
    // Current value of the open bets; counts toward total wealth, not toward securities.
    val wetten: Double = 0.0,
    // Sum of all withdrawals: money that left the portfolio does not reduce the result.
    val withdrawn: Double = 0.0,
    // Units sold today: their movement since the previous close and their value at its price.
    val verkauftHeute: Double = 0.0,
    val verkauftHeuteBasis: Double = 0.0,
    // [0.90] Bookings of the account and deposited sum (without taken-over holdings), so that deposits and withdrawals in a
    // foreign currency count at the rate of the booking day (engine/VerkaufTagKurs). Without bookings (others' portfolios, tests) the euro value counts.
    val buchungen: List<Transaction> = emptyList(),
    val eingezahlt: Double = 0.0,
) {
    val securities: Double get() = positions.sumOf { it.value }
    val total: Double get() = securities + cash + wetten
    val invested: Double get() = positions.sumOf { it.invested }
    // Result against the invested capital: total wealth plus withdrawn minus deposits.
    // [0.90] Euro equivalents at today's rate: in euro display equal to the booked sums, in a foreign currency at the rates of the booking days.
    private val zahlungen: app.tryfolio.engine.VerkaufTagKurs.Zahlungen? get() =
        if (buchungen.isEmpty()) null else app.tryfolio.engine.VerkaufTagKurs.expectedPayments(buchungen, eingezahlt, deposited - eingezahlt, withdrawn)
    val depositedAnzeige: Double get() = zahlungen?.let { it.eingezahlt + it.uebernommen } ?: deposited
    val withdrawnAnzeige: Double get() = zahlungen?.ausgezahlt ?: withdrawn
    val profit: Double get() = total + withdrawnAnzeige - depositedAnzeige
    val profitPct: Double get() = depositedAnzeige.let { if (it > 0) profit / it * 100.0 else 0.0 }
    val dayChange: Double get() = positions.sumOf { it.dayChange } + verkauftHeute
    val dayChangePct: Double
        get() {
            val base = positions.sumOf { it.dayBase } + verkauftHeuteBasis
            return if (base > 0) dayChange / base * 100.0 else 0.0
        }
}

data class ValuedPosition(
    val position: Position,
    val price: Double,
    val prevPrice: Double,
    // Start of today's trading day; units bought after that count from their purchase price. 0 = everything since the previous day.
    val dayStart: Long = 0L,
) {
    val key: String get() = position.key
    val qty: Double get() = position.qty
    val value: Double get() = qty * price
    // [0.90] Purchase value in euros, converted in the display currency at the rate of the purchase day (KaufTagKurs): times today's rate gives the
    // purchase value in the display currency, the result thus includes the currency effect. Euro, missing history: unchanged.
    val invested: Double get() = position.invested * KaufTagKurs.factorOf(position)
    // Sold options: value and invested are negative (liability and premium received), profit is
    // premium minus buyback value; percentages refer to the premium.
    val profit: Double get() = value - invested
    val profitPct: Double get() = if (invested != 0.0) profit / kotlin.math.abs(invested) * 100.0 else 0.0
    private val vorzeichen: Double get() = if (qty < 0) -1.0 else 1.0

    // Lots bought today, or for sold options sold today (units times price gives the base of these units),
    // units with the sign of the position. Imported lots (purchase time at most the time of takeover) do not count:
    // their price is the stated cost basis and not a price from today, their daily movement is measured from the previous close. Otherwise
    // for a purchase entered today the whole movement since the cost basis would be under "Heute".
    private val heuteGekauft: List<Lot>
        get() {
            if (dayStart <= 0L) return emptyList()
            val posten = position.lots.ifEmpty { listOf(Lot(position.qty, position.avgPrice, position.openedAt)) }
            var rest = kotlin.math.abs(qty)
            return posten.filter { it.ts >= dayStart && (position.importedAt <= 0L || it.ts > position.importedAt) }.mapNotNull { l ->
                val q = minOf(kotlin.math.abs(l.qty), rest)
                if (q <= 0.0) null else { rest -= q; Lot(q * vorzeichen, l.price, l.ts) }
            }
        }
    private val stueckHeute: Double get() = heuteGekauft.sumOf { it.qty }

    // Movement since the previous close; units bought today count from their purchase price.
    val dayChange: Double
        get() = if (prevPrice > 0) (qty - stueckHeute) * (price - prevPrice) + heuteGekauft.sumOf { it.qty * (price - it.price) } else 0.0

    // Value at the start of the day against which the daily movement is measured.
    val dayBase: Double
        get() = if (prevPrice > 0) (qty - stueckHeute) * prevPrice + heuteGekauft.sumOf { it.qty * it.price } else value
    // From the holder's point of view: if the price of a sold option rises, they lose. Measured like dayChange: units bought today
    // count from their purchase price, so that row and portfolio header show the same movement.
    val dayChangePct: Double
        get() {
            if (prevPrice <= 0) return 0.0
            val basis = kotlin.math.abs(dayBase)
            return if (basis > 0) dayChange / basis * 100.0 else vorzeichen * (price / prevPrice - 1.0) * 100.0
        }
}
