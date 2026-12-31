package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.market.Symbols
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToInt

// Government bonds as a position (0.80). The app issues them itself after the model of real bonds (like the leveraged products)
// and values them daily from the yield curves of Marktkurven (US Treasury, ECB AAA euro area, Bundesbank).
// One unit has 1,000 face value in the currency of the issuer. The identifier carries everything that makes up the bond:
// BOND:AUSSTELLER:LAUFZEIT:AUSGABETAG:KUPON (coupon in thousandths of a percent). A bond is created on purchase with the coupon of the
// curve of the day, the coupon interest days run from the purchase date; whoever buys again on the same day adds to the same one.
// The prices are the full price (price plus accrued interest), so that total wealth does not jump between the coupons.
object Anleihen {

    // Face value per unit in the currency of the issuer
    const val NENNWERT = 1000.0

    enum class Aussteller(
        val code: String,
        // Country code for the tax rules (exemption by issuer)
        val land: String,
        val waehrung: String,
        val laufzeiten: List<Int>,
        val zahlungenJeJahr: Int,
        // Spread between bid and ask in percentage points of face value; half per side
        val spanne: Double,
        // Coupon step in percentage points: US 1/8, otherwise 0.1
        val kuponSchritt: Double,
        val de: String,
        val en: String,
        // Daily curve (true) or monthly value of the yield of ten-year bonds (false, flat curve, only the ten-year issue)
        val taeglich: Boolean = true,
        // Face value per unit in the currency of the issuer (yen and forint in hundred thousands, so that a unit does not cost cents)
        val nennwert: Double = NENNWERT,
    ) {
        DE("DE", "DE", "EUR", listOf(2, 5, 7, 10, 15, 30), 1, 0.05, 0.1, "Bundesanleihe", "German Federal Bond"),
        US("US", "US", "USD", listOf(2, 3, 5, 7, 10, 20, 30), 2, 0.03, 0.125, "US Treasury", "US Treasury"),
        EU("EU", "EU", "EUR", listOf(2, 5, 10, 30), 1, 0.08, 0.1, "Euroraum-Staatsanleihe AAA", "Euro area government bond AAA"),

        // Daily curves of further central banks (0.82) and Swiss yield curve of the SNB (0.84); terms within the curve points
        GB("GB", "GB", "GBP", listOf(5, 10, 20), 2, 0.05, 0.125, "Britische Staatsanleihe (Gilt)", "UK government bond (Gilt)"),
        CA("CA", "CA", "CAD", listOf(2, 3, 5, 7, 10), 2, 0.05, 0.25, "Kanadische Staatsanleihe", "Canadian government bond"),
        JP("JP", "JP", "JPY", listOf(2, 5, 10, 20, 30), 2, 0.05, 0.1, "Japanische Staatsanleihe", "Japanese government bond", nennwert = 100_000.0),
        NO("NO", "NO", "NOK", listOf(3, 5, 7, 10), 1, 0.08, 0.25, "Norwegische Staatsanleihe", "Norwegian government bond"),
        CH("CH", "CH", "CHF", listOf(1, 2, 3, 4, 5, 7, 10, 20, 30), 1, 0.05, 0.1, "Schweizer Staatsanleihe (Eidgenosse)", "Swiss government bond"),

        // Monthly values of the ECB (yield of ten-year government bonds per country); names from the country name
        AT("AT", "AT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        BE("BE", "BE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        BG("BG", "BG", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        HR("HR", "HR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        CY("CY", "CY", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        EE("EE", "EE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        FI("FI", "FI", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        FR("FR", "FR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        GR("GR", "GR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        IE("IE", "IE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        IT("IT", "IT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LV("LV", "LV", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LT("LT", "LT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LU("LU", "LU", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        MT("MT", "MT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        NL("NL", "NL", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        PT("PT", "PT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        SK("SK", "SK", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        SI("SI", "SI", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        ES("ES", "ES", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        CZ("CZ", "CZ", "CZK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        DK("DK", "DK", "DKK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        HU("HU", "HU", "HUF", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false, nennwert = 100_000.0),
        PL("PL", "PL", "PLN", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        SE("SE", "SE", "SEK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false);

        // Country of the issuer (display name) for monthly values; daily curves carry their own name
        fun name(deutsch: Boolean): String {
            val fest = if (deutsch) de else en
            if (fest.isNotEmpty()) return fest
            val n = countryNameOf(deutsch)
            return if (deutsch) "Staatsanleihe $n" else "$n government bond"
        }

        // Country alone, for lists and labels
        fun countryNameOf(deutsch: Boolean): String =
            java.util.Locale("", land).getDisplayCountry(if (deutsch) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)

        // Group in the bond list: daily curves per country, all monthly values together
        val gruppe: String get() = if (taeglich) "BOND_$code" else GRUPPE_MONAT

        // Whether the issuer belongs since 0.82 (not one of the first three)
        val zusatz: Boolean get() = this != DE && this != US && this != EU
    }

    const val GRUPPE_MONAT = "BOND_MONAT"

    fun issuerByCode(code: String): Aussteller? = Aussteller.entries.firstOrNull { it.code == code }

    // A bond; kuponMilli is the coupon in thousandths of a percent (4.125 % = 4125)
    data class Anleihe(val aussteller: Aussteller, val laufzeit: Int, val ausgabe: LocalDate, val kuponMilli: Int) {
        val kupon: Double get() = kuponMilli / 1000.0
        val faelligkeit: LocalDate get() = ausgabe.plusYears(laufzeit.toLong())
        val id: String get() = Symbols.ANLEIHE_PRAEFIX + "${aussteller.code}:$laufzeit:${ausgabe.year}${"%02d".format(ausgabe.monthValue)}${"%02d".format(ausgabe.dayOfMonth)}:$kuponMilli"

        // Coupon dates: every year or half-yearly from the issue day, the last one is the maturity
        val kupons: List<LocalDate> get() {
            val monate = 12 / aussteller.zahlungenJeJahr
            return (1..laufzeit * aussteller.zahlungenJeJahr).map { ausgabe.plusMonths((it * monate).toLong()) }
        }
    }

    fun parse(id: String): Anleihe? {
        if (!Symbols.isBondSymbol(id)) return null
        val t = id.removePrefix(Symbols.ANLEIHE_PRAEFIX).split(':')
        if (t.size != 4) return null
        val a = issuerByCode(t[0]) ?: return null
        val laufzeit = t[1].toIntOrNull()?.takeIf { it in a.laufzeiten } ?: return null
        val tag = t[2].takeIf { it.length == 8 }?.let { runCatching { LocalDate.of(it.substring(0, 4).toInt(), it.substring(4, 6).toInt(), it.substring(6, 8).toInt()) }.getOrNull() } ?: return null
        val kupon = t[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return Anleihe(a, laufzeit, tag, kupon)
    }

    // Coupon from the yield: rounded to the step of the issuer, never below zero
    fun roundCoupon(rendite: Double, a: Aussteller): Double = (Math.round(rendite / a.kuponSchritt) * a.kuponSchritt).coerceAtLeast(0.0)

    fun createNew(a: Aussteller, laufzeit: Int, tag: LocalDate, rendite: Double): Anleihe =
        Anleihe(a, laufzeit, tag, (roundCoupon(rendite, a) * 1000.0).roundToInt())

    // Yield of the curve for the remaining term in percent: linear between the curve points, outside the first or last
    // value. The Bundesbank curve comes as interest rates of fixed terms, not as Svensson parameters, so the
    // interpolation applies there too.
    fun yieldOf(k: Marktkurven.Kurve, restTage: Int): Double {
        val p = k.punkte.sortedBy { it.tage }
        if (p.isEmpty()) return 0.0
        if (restTage <= p.first().tage) return p.first().wert
        if (restTage >= p.last().tage) return p.last().wert
        val hi = p.indexOfFirst { it.tage >= restTage }
        val a = p[hi - 1]
        val b = p[hi]
        return a.wert + (b.wert - a.wert) * (restTage - a.tage).toDouble() / (b.tage - a.tage)
    }

    // heute (days since 1970): for the issuers since 0.82 a curve that is too old counts as missing (daily curve 10 days, monthly value
    // 100 days from the first of the month), so that a stalled source does not fake prices
    fun curveFor(z: Marktkurven.Zinskurven?, a: Aussteller, heute: Long? = null): Marktkurven.Kurve? = when (a) {
        // If the daily curve of the Bundesbank is missing, the monthly value of the ten-year German government bond (ECB) applies as a flat curve
        Aussteller.DE -> z?.deutschland?.heute ?: z?.laender?.get("DE")?.takeUnless {
            heute != null && Marktkurven.isOutdated(it, heute, Marktkurven.ALTER_MONAT)
        }?.heute
        Aussteller.US -> z?.usa?.heute
        Aussteller.EU -> z?.euro?.heute
        else -> z?.laender?.get(a.code)?.takeUnless {
            heute != null && Marktkurven.isOutdated(it, heute, Marktkurven.maxCurveAge(a.code, a.taeglich))
        }?.heute
    }

    // Price in percent of face value: price (clean) and accrued interest. Present value of the remaining payments at the yield;
    // whole payment periods until maturity plus the fraction until the next coupon (interest days act/act in the
    // current period). With a coupon equal to the yield, the price on the issue day is exactly 100.
    class Preis(val kurs: Double, val stueckzinsen: Double) {
        val voll: Double get() = kurs + stueckzinsen
    }

    fun priceFor(a: Anleihe, tag: LocalDate, rendite: Double): Preis {
        val k = a.kupons
        val idx = k.indexOfFirst { it.isAfter(tag) }
        if (idx < 0) return Preis(100.0, 0.0)
        val f = a.aussteller.zahlungenJeJahr
        val vorher = if (idx == 0) a.ausgabe else k[idx - 1]
        val periode = ChronoUnit.DAYS.between(vorher, k[idx]).toDouble()
        val w = if (periode > 0) ChronoUnit.DAYS.between(tag, k[idx]).toDouble() / periode else 1.0
        val c = a.kupon / f
        val yp = rendite / 100.0 / f
        val n = k.size - idx
        var pv = 0.0
        for (j in 0 until n) pv += c / (1.0 + yp).pow(w + j)
        pv += 100.0 / (1.0 + yp).pow(w + n - 1)
        val auf = c * (1.0 - w)
        return Preis(pv - auf, auf)
    }

    // Everything about a bond on one day, for the detail page
    class Stand(
        val rendite: Double,
        val preis: Preis,
        val restTage: Int,
        // Modified duration: price change in percent per percentage point of yield
        val duration: Double,
        // Price change in percent if the yield rises by one percentage point
        val anstieg: Double,
        val naechsterKupon: LocalDate?,
        // Convexity in years squared (0.88): second derivative of the price with respect to the yield divided by the price
        val konvexitaet: Double = 0.0,
    )

    // Convexity from the price at yield minus, plus and equal to y (step 0.1 percentage points, yield as a decimal number):
    // (P(y+h) + P(y-h) - 2 P(y)) / (P(y) h^2)
    fun convexity(f: (Double) -> Double, y: Double): Double {
        val p = f(y)
        if (p <= 0) return 0.0
        val h = 0.1
        val dez = h / 100.0
        return (f(y + h) + f(y - h) - 2.0 * p) / (p * dez * dez)
    }

    // G-spread in percentage points (0.88): yield of the bond minus government yield of the same remaining term, linear on the curve.
    // Null without a curve or if the remaining term lies outside the curve points (no comparison by extrapolation).
    fun gSpread(rendite: Double, restTage: Int, kurve: Marktkurven.Kurve?): Double? {
        val p = kurve?.punkte?.sortedBy { it.tage } ?: return null
        if (p.size < 2 || restTage < p.first().tage || restTage > p.last().tage) return null
        return rendite - yieldOf(kurve, restTage)
    }

    // Government curve for the currency of a bond: identifier of the curve (for the name) and its latest curve; null without a fresh
    // curve. Euro against the Bundesbank curve (German government securities), the monthly values of the ECB are a flat line and do not count.
    fun governmentCurve(z: Marktkurven.Zinskurven?, waehrung: String, heute: Long): Pair<String, Marktkurven.Kurve>? {
        z ?: return null
        val (code, v) = when (waehrung.uppercase()) {
            "USD" -> "US" to z.usa
            "EUR" -> "DE" to z.deutschland
            "GBP" -> "GB" to z.laender["GB"]
            "CHF" -> "CH" to z.laender["CH"]
            "CAD" -> "CA" to z.laender["CA"]
            "JPY" -> "JP" to z.laender["JP"]
            "NOK" -> "NO" to z.laender["NO"]
            else -> return null
        }
        if (v == null || Marktkurven.isOutdated(v, heute, Marktkurven.ALTER_TAEGLICH)) return null
        return code to v.heute
    }

    fun stateOf(a: Anleihe, tag: LocalDate, k: Marktkurven.Kurve): Stand {
        val rest = ChronoUnit.DAYS.between(tag, a.faelligkeit).toInt().coerceAtLeast(0)
        val y = yieldOf(k, rest)
        val p = priceFor(a, tag, y)
        val auf = priceFor(a, tag, y + 0.01).voll
        val ab = priceFor(a, tag, y - 0.01).voll
        val dauer = if (p.voll > 0) (ab - auf) / (2.0 * p.voll * 0.0001) else 0.0
        val plus = if (p.voll > 0) (priceFor(a, tag, y + 1.0).voll / p.voll - 1.0) * 100.0 else 0.0
        val konvex = convexity({ r -> priceFor(a, tag, r).voll }, y)
        return Stand(y, p, rest, dauer, plus, a.kupons.firstOrNull { it.isAfter(tag) }, konvex)
    }

    // Euros per unit of the issuer's currency; usdJeEuro: dollars per euro (0 = unknown)
    fun eurosPerUnit(a: Aussteller, usdJeEuro: Double): Double = eurosPerUnit(a, mapOf("USD" to usdJeEuro))

    // With all rates: units of the foreign currency per euro (0 or missing = unknown)
    fun eurosPerUnit(a: Aussteller, fx: Map<String, Double>): Double =
        if (a.waehrung == "EUR") 1.0 else (fx[a.waehrung]?.takeIf { it > 0 && it.isFinite() }?.let { 1.0 / it } ?: 0.0)

    // Half spread in euros per unit; bid = mid minus, ask = mid plus
    fun halfSpread(a: Aussteller, euroJe: Double): Double = a.spanne / 100.0 * a.nennwert * euroJe / 2.0

    // Price for valuation and trading: full price per unit in euros; null without a curve or exchange rate
    fun quote(a: Anleihe, tag: LocalDate, z: Marktkurven.Zinskurven?, usdJeEuro: Double, jetzt: Long, deutsch: Boolean = true): Quote? =
        quote(a, tag, z, mapOf("USD" to usdJeEuro), jetzt, deutsch)

    fun quote(a: Anleihe, tag: LocalDate, z: Marktkurven.Zinskurven?, kurse: Map<String, Double>, jetzt: Long, deutsch: Boolean = true): Quote? {
        val k = curveFor(z, a.aussteller, tag.toEpochDay()) ?: return null
        val fx = eurosPerUnit(a.aussteller, kurse)
        if (fx <= 0) return null
        val p = stateOf(a, tag, k).preis.voll / 100.0 * a.aussteller.nennwert
        return Quote(
            symbol = a.id, name = displayNameOf(a, deutsch), price = p * fx, nativePrice = p, currency = "EUR",
            nativeCurrency = a.aussteller.waehrung, exchange = "TRYFOLIO", marketState = "REGULAR", updatedAt = jetzt, marketTime = jetzt,
        )
    }

    class Angebot(val anleihe: Anleihe, val rendite: Double)

    // Bonds issued today per issuer and term; issuers without a curve are missing
    fun offerOf(z: Marktkurven.Zinskurven?, tag: LocalDate): List<Angebot> = Aussteller.entries.flatMap { a ->
        val k = curveFor(z, a, tag.toEpochDay()) ?: return@flatMap emptyList()
        a.laufzeiten.map { l ->
            val y = yieldOf(k, l * 365)
            Angebot(createNew(a, l, tag, y), y)
        }
    }

    // Prices of all bonds in the portfolio and of today's issues, by identifier
    fun pricesOf(account: Account, z: Marktkurven.Zinskurven?, usdJeEuro: Double, jetzt: Long, deutsch: Boolean = true): Map<String, Quote> =
        pricesOf(account, z, mapOf("USD" to usdJeEuro), jetzt, deutsch)

    fun pricesOf(account: Account, z: Marktkurven.Zinskurven?, fx: Map<String, Double>, jetzt: Long, deutsch: Boolean = true): Map<String, Quote> {
        if (z == null) return emptyMap()
        val tag = heute(jetzt)
        val ids = LinkedHashSet<String>()
        account.positions.forEach { if (Symbols.isBondSymbol(it.symbol)) ids += it.symbol }
        offerOf(z, tag).forEach { ids += it.anleihe.id }
        val out = HashMap<String, Quote>()
        for (id in ids) {
            val a = parse(id) ?: continue
            quote(a, tag, z, fx, jetzt, deutsch)?.let { out[id] = it }
        }
        return out
    }

    fun heute(jetzt: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))

    fun hasBonds(account: Account): Boolean =
        account.positions.any { Symbols.isBondSymbol(it.symbol) } || account.transactions.any { Symbols.isBondSymbol(it.posKey) }

    // Names: „Bundesanleihe 10 Jahre 2,60 % 2036“
    fun displayNameOf(a: Anleihe, deutsch: Boolean): String =
        a.aussteller.name(deutsch) + " " + (if (deutsch) "${a.laufzeit} Jahre" else "${a.laufzeit} years") +
            " " + couponText(a.kuponMilli, deutsch) + " % " + a.faelligkeit.year

    fun displayNameOf(id: String, deutsch: Boolean): String? = parse(id)?.let { displayNameOf(it, deutsch) }

    // Name in lists without coupon: the coupon follows the yield of the day and changes when the curve is freshly loaded.
    // Yield and coupon are in the subline.
    fun bondListName(a: Anleihe, deutsch: Boolean): String =
        a.aussteller.name(deutsch) + " " + (if (deutsch) "${a.laufzeit} Jahre" else "${a.laufzeit} years") + " " + a.faelligkeit.year

    fun couponText(milli: Int, deutsch: Boolean): String {
        val s = String.format(java.util.Locale.ROOT, "%.3f", milli / 1000.0).let { if (it.endsWith("0")) it.dropLast(1) else it }
        return if (deutsch) s.replace('.', ',') else s
    }

    // Tax

    // Coupons and price gains go through Tax and Steuerland: coupon like interest (ERTRAG), sale gain including the
    // accrued interest in the price like a price gain. Per country with the bond fields of Steuerland (exempt by kind or issuer).
    // No withholding tax is incurred (US: portfolio interest exemption for foreigners). The holding period does not count.
    fun saleTax(state: TaxState, key: String, gewinn: Double, allowance: Double, now: Long): Tax.Result {
        val a = parse(key)
        val regel = Steuerland.activeOnes()
        if (a != null && Steuerland.isBondPriceGainExempt(regel, a.aussteller.land)) return Tax.Result(Tax.forYear(state, now, regel), 0.0, gewinn)
        return Tax.apply(state, gewinn, Tax.Kind.GENERAL, allowance, now, Steuerland.withTaxRate(regel, regel.e.anleiheKursSatz))
    }

    // Bookings

    private const val TAG_MS = 86_400_000L

    // Credit coupons up to today and repay due bonds at 100 %. The coupon goes to the holding on the eve of the
    // date, even if it has been sold in the meantime; every booking is created once (identifier with bond and date). If the
    // exchange rate is missing (US), the booking waits until the next run. Dollars are converted at today's rate.
    fun rollForward(account: Account, now: Long, usdJeEuro: Double, allowance: Double): Account =
        rollForward(account, now, mapOf("USD" to usdJeEuro), allowance)

    fun rollForward(account: Account, now: Long, fxKurse: Map<String, Double>, allowance: Double): Account {
        if (!hasBonds(account)) return account
        var acc = account
        val heute = heute(now)
        val bekannt = acc.transactions.asSequence().filter { it.type == TxType.DIVIDEND && it.tag == "COUPON" }.map { it.id }.toHashSet()
        val kennungen = LinkedHashSet<String>()
        account.positions.forEach { if (Symbols.isBondSymbol(it.key)) kennungen += it.key }
        account.transactions.forEach { if (Symbols.isBondSymbol(it.posKey)) kennungen += it.posKey }
        for (key in kennungen) {
            val a = parse(key) ?: continue
            val fx = eurosPerUnit(a.aussteller, fxKurse)
            if (fx <= 0) continue
            val regel = Steuerland.activeOnes()
            val frei = Steuerland.isBondCouponExempt(regel, a.aussteller.land)
            val jeStueck = a.aussteller.nennwert * a.kupon / 100.0 / a.aussteller.zahlungenJeJahr * fx
            for (d in a.kupons.filter { !it.isAfter(heute) }) {
                val id = "kup-$key-${d.toEpochDay()}"
                if (id in bekannt) continue
                val tagStart = d.toEpochDay() * TAG_MS
                val bestand = Trading.holdingsAt(acc, tagStart - 1)[key] ?: continue
                val qty = bestand.qty
                val brutto = Math.round(qty * jeStueck * 100.0) / 100.0
                bekannt += id
                if (brutto < 0.01) continue
                val ts = tagStart + TAG_MS / 2
                val wann = if (Tax.yearOf(ts) >= acc.tax.year) ts else now
                val steuer = if (frei) Tax.Result(acc.tax, 0.0, brutto) else Tax.apply(acc.tax, brutto, Tax.Kind.ERTRAG, allowance, wann, Steuerland.withIncomeRate(regel, regel.e.anleiheKuponSatz))
                val tx = Transaction(
                    id = id, ts = ts, type = TxType.DIVIDEND, title = bestand.name, amount = brutto - steuer.tax, qty = qty, price = jeStueck,
                    symbol = bestand.symbol, tax = steuer.tax, key = key, tag = "COUPON",
                )
                acc = acc.copy(cash = acc.cash + brutto - steuer.tax, tax = steuer.state, transactions = Trading.trimDown(acc.transactions + tx))
            }
            if (!a.faelligkeit.isAfter(heute)) {
                val aktuell = acc.positions.firstOrNull { it.key == key } ?: continue
                val ts = a.faelligkeit.toEpochDay() * TAG_MS + TAG_MS / 2
                val wann = if (Tax.yearOf(ts) >= acc.tax.year) ts else now
                val r = Trading.sell(acc, key, aktuell.qty, a.aussteller.nennwert * fx, now = wann, fee = 0.0, allowance = allowance)
                if (!r.ok) continue
                // The repayment is a maturity, not a sale
                val letzte = r.account.transactions.indexOfLast { it.type == TxType.SELL && it.key == key }
                acc = if (letzte < 0) r.account else r.account.copy(transactions = r.account.transactions.mapIndexed { i, t ->
                    if (i == letzte) t.copy(ts = ts, type = TxType.EXPIRY, tag = "BOND_MATURITY") else t
                })
            }
        }
        return acc
    }
}

private val ZEHN_LISTE = listOf(10)
