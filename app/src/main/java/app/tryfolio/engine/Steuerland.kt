package app.tryfolio.engine

import app.tryfolio.data.Lot
import app.tryfolio.data.TaxState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

// Tax per country of residence (0.80). Germany is still calculated by Tax with steuerwerte.json, all other countries by this model
// from steuerlaender.json (data bundle, per year and country with source and state). A country without an entry gets the
// generic model with 25 % and its own rate.
// Calculation: a gain is weighted with the share for its holding period (tax base), offset first against the loss pot, then against
// the country's allowance, the rest is charged at the country's rate. The tax state remains the TaxState of the
// account: lossPotStocks and lossPotGeneral are the loss carryforward, allowanceStocks and allowanceGeneral the used-up
// allowance on price gains and on dividends and interest, taxedStocks and taxedGeneral the taxed base of the year.
object Steuerland {

    // Flat taxation of wealth (Box 3 in the Netherlands): return and rate in percent, allowance in euros.
    // Only displayed, not booked.
    @Serializable
    data class Pauschal(val rendite: Double = 0.0, val satz: Double = 0.0, val freibetrag: Double = 0.0)

    // A country in one year. Rates in percent. kurs applies after the period (or without one), kursKurz up to the period
    // (months). nachFrist: share of the gains in percent that is still taxable after the period. kursAnteil and
    // ertragAnteil: share that enters taxation (Canada 50, Norway 172, Finland dividends 85).
    @Serializable
    data class Eintrag(
        val kurs: Double = 0.0,
        val kursKurz: Double? = null,
        val frist: Int? = null,
        val nachFrist: Double = 100.0,
        val kursAnteil: Double = 100.0,
        val ertrag: Double = 0.0,
        val ertragAnteil: Double = 100.0,
        val fbKurs: Double = 0.0,
        val fbErtrag: Double = 0.0,
        val fbW: String = "EUR",
        // Losses into the following year; without carryforward they lapse at the turn of the year
        val vortrag: Boolean = true,
        // Losses from price gains also reduce dividends and interest
        val verlustErtrag: Boolean = false,
        // Share of a loss in percent that is deductible (Sweden 70)
        val verlustAnteil: Double = 100.0,
        val kryptoSatz: Double? = null,
        // Months after which crypto is tax-free
        val kryptoFrist: Int? = null,
        // KURS, ERTRAG or BEIDE: which rates depend on income and can be entered by the user
        val variabel: String = "",
        // Foreign withholding tax is credited
        val qst: Boolean = false,
        // Advance tax in percent that comes back later (Switzerland)
        val vorab: Double? = null,
        // The broker or paying agent withholds the tax
        val broker: Boolean = false,
        val begriff: String = "",
        // [0.80] Currencies (own currency holdings) and CFDs; null = not covered, the standard model applies (like price gains).
        // devArt: KURS, ERTRAG or FREI. devFrist: months after which gains are tax-free. devFreigrenze: annual limit
        // of all currency gains in fbW up to which nothing is due. devAusnahme: gain per trade in fbW up to which nothing is due.
        val devArt: String? = null,
        val devFrist: Int? = null,
        val devFreigrenze: Double = 0.0,
        val devAusnahme: Double = 0.0,
        // cfdArt: TERMIN (forward transaction) or KURS (price gain). cfdVerlustBeschraenkt: losses only against CFD gains
        // and without refund (carryforward).
        val cfdArt: String? = null,
        val cfdVerlustBeschraenkt: Boolean = false,
        // Own rate in percent per class where the country taxes it differently from price gains (Korea CFDs 10 with price gain 0);
        // replaces the price rate including period and share. null: as above.
        val devSatz: Double? = null,
        val cfdSatz: Double? = null,
        val anleiheKursSatz: Double? = null,
        // Coupon with its own rate instead of the income rate including share (Italy 12.5 for government bonds of the white list)
        val anleiheKuponSatz: Double? = null,
        // Start of the tax year
        val beginnM: Int = 1,
        val beginnT: Int = 1,
        val pauschal: Pauschal? = null,
        // Government bonds (optional, without it like interest and price gains): coupon ERTRAG or FREI, price gain KURS or FREI,
        // accrued interest paid deductible as negative income; issuers (country codes) whose coupons or price gains are exempt.
        val anleiheKupon: String = "ERTRAG",
        val anleiheKurs: String = "KURS",
        val anleiheStueckzinsenAbzug: Boolean = true,
        val anleiheKuponFrei: List<String> = emptyList(),
        val anleiheKursFrei: List<String> = emptyList(),
        // voll: rates and allowances officially documented, teil: individual items not officially documented, nein: generic
        val belegt: String = "nein",
        val quelle: List<String> = emptyList(),
        val stand: String = "",
        val de: String = "",
        val en: String = "",
    )

    @Serializable
    data class Datei(val v: Int = 1, val stand: String = "", val jahre: Map<String, Map<String, Eintrag>> = emptyMap())

    const val DATEI = "steuerlaender.json"

    private val GENERISCH = Eintrag(kurs = 25.0, ertrag = 25.0, variabel = "BEIDE", belegt = "nein")

    // A country with the values that currently apply (own rate included).
    class Regel internal constructor(val code: String, val e: Eintrag, val generisch: Boolean, val eigen: Double?) {
        val istDe: Boolean get() = code == "DE"
        private val bKurs = e.variabel == "KURS" || e.variabel == "BEIDE"
        private val bErtrag = e.variabel == "ERTRAG" || e.variabel == "BEIDE"
        // Rate on price gains in percent (holding period after the period), without share
        val kurs: Double = if (eigen != null && bKurs) eigen else e.kurs
        val kursKurz: Double? = e.kursKurz?.let { if (eigen != null && bKurs) max(it, eigen) else it }
        val ertrag: Double = if (eigen != null && bErtrag) eigen else e.ertrag
        // Effective rate as a fraction of the gain
        val kursSatz: Double get() = kurs * e.kursAnteil / 10_000.0
        val ertragSatz: Double get() = ertrag * e.ertragAnteil / 10_000.0
        // Effective rate of long-term gains (after the period), e.g. for withdrawal planning
        val kursSatzLang: Double get() = kursSatz * (if (e.frist != null) e.nachFrist / 100.0 else 1.0)
        val eigenerSatzMoeglich: Boolean get() = e.variabel.isNotEmpty() && !istDe
        fun noteFor(deutsch: Boolean): String = (if (deutsch) e.de else e.en)
        val begriff: String get() = e.begriff
    }

    enum class Art { KURS, ERTRAG }

    // Government bonds: coupon or price gain tax-free? aussteller is the country code of the issuer (DE, US, EU).
    // Germany is calculated by Tax, there both are taxable.
    fun isBondCouponExempt(r: Regel, aussteller: String): Boolean = !r.istDe && (r.e.anleiheKupon == "FREI" || aussteller in r.e.anleiheKuponFrei)
    fun isBondPriceGainExempt(r: Regel, aussteller: String): Boolean = !r.istDe && (r.e.anleiheKurs == "FREI" || aussteller in r.e.anleiheKursFrei)
    fun deductsAccruedInterest(r: Regel): Boolean = r.istDe || r.e.anleiheStueckzinsenAbzug

    // Rule with a class's own rate instead of the price rate (without period, full share); Germany and null unchanged.
    fun withTaxRate(r: Regel, satz: Double?): Regel =
        if (satz == null || r.istDe) r else Regel(r.code, r.e.copy(kurs = satz, kursKurz = null, frist = null, kursAnteil = 100.0, variabel = ""), r.generisch, null)

    // The same for income (interest)
    fun withIncomeRate(r: Regel, satz: Double?): Regel =
        if (satz == null || r.istDe) r else Regel(r.code, r.e.copy(ertrag = satz, ertragAnteil = 100.0, variabel = ""), r.generisch, null)

    // Germany as a rule: Tax calculates it itself, the values here are meaningless.
    val DE: Regel = Regel("DE", Eintrag(belegt = "voll"), false, null)

    // File and selection

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.jahre.isNotEmpty() && d.jahre.all { (j, m) -> j.toIntOrNull() != null && m.all { (c, e) -> c.length == 2 && validated(e) } } }

    private val json = Json { ignoreUnknownKeys = true }

    private fun validated(e: Eintrag): Boolean {
        fun r(v: Double?, bis: Double) = v == null || (v.isFinite() && v in 0.0..bis)
        return r(e.kurs, 100.0) && r(e.kursKurz, 100.0) && r(e.nachFrist, 100.0) && r(e.kursAnteil, 300.0) && r(e.ertrag, 100.0) &&
            r(e.ertragAnteil, 300.0) && r(e.fbKurs, 1e9) && r(e.fbErtrag, 1e9) && r(e.verlustAnteil, 100.0) && r(e.kryptoSatz, 100.0) &&
            r(e.vorab, 100.0) && (e.frist == null || e.frist in 0..600) && (e.kryptoFrist == null || e.kryptoFrist in 0..600) &&
            e.beginnM in 1..12 && e.beginnT in 1..31 && e.variabel in setOf("", "KURS", "ERTRAG", "BEIDE") &&
            e.belegt in setOf("voll", "teil", "nein") && e.anleiheKupon in setOf("ERTRAG", "FREI") && e.anleiheKurs in setOf("KURS", "FREI") &&
            (e.devArt == null || e.devArt in setOf("KURS", "ERTRAG", "FREI")) && (e.devFrist == null || e.devFrist in 0..600) &&
            r(e.devFreigrenze, 1e9) && r(e.devAusnahme, 1e9) && (e.cfdArt == null || e.cfdArt in setOf("TERMIN", "KURS")) &&
            r(e.devSatz, 100.0) && r(e.cfdSatz, 100.0) && r(e.anleiheKursSatz, 100.0) && r(e.anleiheKuponSatz, 100.0) &&
            (e.pauschal?.let { r(it.rendite, 100.0) && r(it.satz, 100.0) && r(it.freibetrag, 1e9) } ?: true)
    }

    @Volatile private var datei: Datei? = null
    private val geladen: Datei by lazy {
        runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() ?: Datei()
    }
    val daten: Datei get() = datei ?: geladen

    // For tests only: set the file (null: the bundled one)
    internal fun setTo(d: Datei?) { datei = d; zwischen = null }

    // Entry of a country: the year itself, otherwise the latest before it, otherwise the oldest with the country; null without an entry.
    fun entryFor(code: String, jahr: Int, d: Datei = daten): Pair<Int, Eintrag>? {
        val mit = d.jahre.mapNotNull { (k, v) -> k.toIntOrNull()?.let { j -> v[code]?.let { j to it } } }.sortedBy { it.first }
        return mit.lastOrNull { it.first <= jahr } ?: mit.firstOrNull()
    }

    // Year from which the country's entry for the current year is only estimated (no entry for exactly this year)
    fun isEstimated(code: String, jahr: Int, d: Datei = daten): Boolean = entryFor(code, jahr, d)?.first != jahr

    fun ruleOf(code: String, eigen: Double? = null, jahr: Int = Uhr.heute().year, d: Datei = daten): Regel {
        if (code == "DE") return DE
        val e = entryFor(code, jahr, d)?.second
        return Regel(code, e ?: GENERISCH, e == null, eigen?.takeIf { it.isFinite() && it in 0.0..100.0 })
    }

    // User's country and own rate (negative or NaN: none of their own), set from the settings.
    @Volatile private var land = "DE"
    @Volatile private var eigenerSatz: Double? = null
    @Volatile private var zwischen: Regel? = null
    @Volatile private var zwischenJahr = 0

    fun einstellen(code: String, eigen: Double) {
        land = code.ifBlank { "DE" }
        eigenerSatz = eigen.takeIf { it.isFinite() && it >= 0.0 }
        zwischen = null
    }

    // The user's rule; cached within the same calendar year.
    fun activeOnes(): Regel {
        val jahr = Uhr.heute().year
        val z = zwischen
        if (z != null && zwischenJahr == jahr) return z
        return ruleOf(land, eigenerSatz, jahr).also { zwischenJahr = jahr; zwischen = it }
    }

    // Units of the currency per euro, 0 = unknown. The app plugs in the exchange rates here.
    @Volatile var fx: (String) -> Double = { if (it == "EUR") 1.0 else 0.0 }

    // Allowance in euros; without an exchange rate 0 (no allowance instead of an invented rate).
    fun amountInEuro(betrag: Double, waehrung: String): Double {
        if (betrag <= 0.0) return 0.0
        if (waehrung == "EUR") return betrag
        val k = fx(waehrung)
        return if (k.isFinite() && k > 0.0) betrag / k else 0.0
    }

    fun taxAllowanceFor(r: Regel, art: Art): Double = amountInEuro(if (art == Art.KURS) r.e.fbKurs else r.e.fbErtrag, r.e.fbW)

    // Currency of the foreign exchange limits (devFreigrenze, devAusnahme): fbW where the data names it, otherwise the currency of the
    // country. Without this rule "200" of the USA, "2.000" of Denmark and "50.000" of Czechia counted as euros.
    fun allowanceCurrency(r: Regel): String = if (r.e.fbW != "EUR") r.e.fbW else Regionen.countryOf(r.code).waehrung

    // Tax year: if it starts after January 1, the calendar year of the start counts (United Kingdom: 2026 from April 6, 2026).
    fun yearOfMonthIndex(ts: Long, r: Regel = activeOnes()): Int {
        val z = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.of("Europe/Berlin"))
        val vorBeginn = z.monthValue < r.e.beginnM || (z.monthValue == r.e.beginnM && z.dayOfMonth < r.e.beginnT)
        return if (vorBeginn) z.year - 1 else z.year
    }

    // At the turn of the year allowance and sums are zeroed, without carryforward also the loss pots.
    fun rollTaxYear(state: TaxState, jahr: Int, r: Regel): TaxState = TaxState(
        year = jahr,
        lossPotStocks = if (r.e.vortrag) state.lossPotStocks else 0.0,
        lossPotGeneral = if (r.e.vortrag) state.lossPotGeneral else 0.0,
    )

    private fun roundCents(v: Double) = kotlin.math.round(v * 100.0) / 100.0

    // Books an income or loss. anteil weights a gain by holding period (1 = full rate).
    fun apply(state: TaxState, amount: Double, art: Art, now: Long, r: Regel, anteil: Double = 1.0): Tax.Result {
        var s = Tax.forYear(state, now, r)
        if (!amount.isFinite() || amount == 0.0) return Tax.Result(s, 0.0, amount)
        if (amount < 0) return bookLoss(s, -amount, r)
        var basis = amount * (if (anteil.isFinite()) max(0.0, anteil) else 1.0)
        if (art == Art.KURS || r.e.verlustErtrag) {
            val a = min(s.lossPotStocks, basis)
            s = s.copy(lossPotStocks = s.lossPotStocks - a); basis -= a
            val b = min(s.lossPotGeneral, basis)
            s = s.copy(lossPotGeneral = s.lossPotGeneral - b); basis -= b
        }
        val frei = max(0.0, taxAllowanceFor(r, art) - if (art == Art.KURS) s.allowanceStocks else s.allowanceGeneral)
        val fb = min(frei, basis)
        if (fb > 0.0) {
            s = if (art == Art.KURS) s.copy(allowanceUsed = s.allowanceUsed + fb, allowanceStocks = s.allowanceStocks + fb)
            else s.copy(allowanceUsed = s.allowanceUsed + fb, allowanceGeneral = s.allowanceGeneral + fb)
            basis -= fb
        }
        val tax = roundCents(basis * if (art == Art.KURS) r.kursSatz else r.ertragSatz)
        s = if (art == Art.KURS) s.copy(gainsStocks = s.gainsStocks + amount, taxedStocks = s.taxedStocks + basis, taxPaid = s.taxPaid + tax)
        else s.copy(gainsGeneral = s.gainsGeneral + amount, taxedGeneral = s.taxedGeneral + basis, taxPaid = s.taxPaid + tax)
        return Tax.Result(s, tax, amount - tax)
    }

    // A loss first reduces the year's taxed gains (tax comes back), with offsetting against income
    // those too, the rest goes into the pot.
    private fun bookLoss(start: TaxState, loss: Double, r: Regel): Tax.Result {
        var s = start
        var rest = loss * r.e.verlustAnteil / 100.0
        val u = min(rest, s.taxedStocks)
        s = s.copy(taxedStocks = s.taxedStocks - u); rest -= u
        var ue = 0.0
        if (r.e.verlustErtrag) {
            ue = min(rest, s.taxedGeneral)
            s = s.copy(taxedGeneral = s.taxedGeneral - ue); rest -= ue
        }
        val erstattung = min(max(0.0, s.taxPaid), roundCents(u * r.kursSatz + ue * r.ertragSatz))
        s = s.copy(taxPaid = s.taxPaid - erstattung)
        if (rest > 0.0) s = s.copy(lossPotStocks = s.lossPotStocks + rest)
        return Tax.Result(s, -erstattung, -loss + erstattung)
    }

    // Held longer than monate months: sold after the anniversary of the purchase.
    internal fun isHeldLonger(kauf: Long, verkauf: Long, monate: Int): Boolean {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val ende = java.time.Instant.ofEpochMilli(kauf).atZone(zone).toLocalDate().plusMonths(monate.toLong())
        return java.time.Instant.ofEpochMilli(verkauf).atZone(zone).toLocalDate().isAfter(ende)
    }

    // Weight of a sale by holding period: tax base divided by the gain. Every used lot counts with its
    // rate in proportion to the country's main rate (kurs): US gains up to 12 months at 37 to 20, Australian ones after
    // 12 months at half, crypto with its own rate or tax-free after the period.
    fun saleShare(teile: List<Lot>, preis: Double, gebuehr: Double, gewinn: Double, krypto: Boolean, now: Long, r: Regel): Double {
        val haupt = r.kursSatz
        if (haupt <= 0.0 || gewinn <= 0.0 || teile.isEmpty()) return 1.0
        val menge = teile.sumOf { it.qty }
        if (menge <= 0.0) return 1.0
        val eigenKrypto = krypto && (r.e.kryptoSatz != null || r.e.kryptoFrist != null)
        var summe = 0.0
        var basis = 0.0
        for (l in teile) {
            val g = l.qty * (preis - l.price) - l.fee - gebuehr * l.qty / menge
            val satz = if (eigenKrypto) {
                val b = r.e.kryptoSatz?.let { it * r.e.kursAnteil / 10_000.0 } ?: haupt
                if (r.e.kryptoFrist != null && isHeldLonger(l.ts, now, r.e.kryptoFrist)) 0.0 else b
            } else if (r.e.frist != null) {
                if (isHeldLonger(l.ts, now, r.e.frist)) haupt * r.e.nachFrist / 100.0
                else (r.kursKurz?.let { it * r.e.kursAnteil / 10_000.0 } ?: haupt)
            } else haupt
            summe += g
            basis += g * satz / haupt
        }
        return if (summe > 0.0) max(0.0, basis / summe) else 1.0
    }

    // Annual flat tax on wealth (Box 3) in euros, for display only; 0 without flat taxation.
    fun flatWealthTax(r: Regel, vermoegen: Double): Double {
        val p = r.e.pauschal ?: return 0.0
        if (!vermoegen.isFinite()) return 0.0
        return max(0.0, vermoegen - p.freibetrag) * p.rendite / 100.0 * p.satz / 100.0
    }
}
