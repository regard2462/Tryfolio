package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import kotlin.math.abs

// Gains and return per security as in the per-security view of Portfolio Performance, also for sold securities.
// Computes on whole days: the period starts on the day of "von" (value at the end of the previous day) and ends with the day of "bis".
// Per security: total = value at the end - value at the start - purchases + sales + dividends - fees - taxes.
// Unassigned fees, account taxes and interest are in Sonstiges; together the two give the capital balance
// (Performanceanalyse.Bilanz.absolut).
object Wertpapierbilanz {

    data class Zeile(
        val key: String,
        val name: String,
        val symbol: String,
        val imDepot: Boolean,
        // Price gain from the sales in the period, before taxes and fees.
        val realisiert: Double,
        // Rest of the price gain: value increase of the shares without the purchases and sales.
        val unrealisiert: Double,
        // Before taxes.
        val dividenden: Double,
        val gebuehren: Double,
        val steuern: Double,
        val summe: Double,
        // Time-weighted return as a fraction, null without holdings in the period.
        val ttwror: Double?,
        // Internal rate of return as a fraction (per year, otherwise for the period), null without a unique solution.
        val izf: Double?,
    ) {
        val kursgewinn: Double get() = realisiert + unrealisiert
    }

    // What belongs to no security.
    data class Sonstiges(val zinsen: Double, val gebuehren: Double, val steuern: Double) {
        val summe: Double get() = zinsen - gebuehren - steuern
        val leer: Boolean get() = abs(zinsen) < 0.005 && abs(gebuehren) < 0.005 && abs(steuern) < 0.005
    }

    data class Ergebnis(val zeilen: List<Zeile>, val sonstiges: Sonstiges, val izfProJahr: Boolean) {
        val realisiert: Double get() = zeilen.sumOf { it.realisiert }
        val unrealisiert: Double get() = zeilen.sumOf { it.unrealisiert }
        val dividenden: Double get() = zeilen.sumOf { it.dividenden }
        val gebuehren: Double get() = zeilen.sumOf { it.gebuehren } + sonstiges.gebuehren
        val steuern: Double get() = zeilen.sumOf { it.steuern } + sonstiges.steuern
        // Equals the capital balance: value increase without deposits and withdrawals.
        val summe: Double get() = zeilen.sumOf { it.summe } + sonstiges.summe
    }

    private const val TAG = Depotzerlegung.TAG
    private const val JAHR = PortfolioTools.JAHR_MS.toDouble()

    private fun tradeOf(t: Transaction) = Depotzerlegung.affectsPortfolio(t.type) && t.qty > 0 && t.posKey.isNotBlank()

    // tage: Depotzerlegung.tage (ascending, with value per key), buchungen: all bookings of the account.
    fun calculate(
        tage: List<Depotzerlegung.Tag>,
        buchungen: List<Transaction>,
        namen: Map<String, String>,
        symbole: Map<String, String>,
        imDepot: Set<String>,
        von: Long,
        bis: Long,
        izfProJahr: Boolean = (Depotzerlegung.utcDayStart(bis) + TAG - Depotzerlegung.utcDayStart(von)) >= JAHR - 1e-3 * TAG,
        // [0.90] Rate on day ts divided by today's rate (VerkaufTagKurs.factorOn), 1 in the euro display. In a foreign currency,
        // purchases, sales, dividends, fees and taxes count at the rate of their day, the value at the start at that of the previous day and
        // that at the end at that of the end day (like Performanceanalyse.bilanz). Return in percent and internal rate of return still compute in euros.
        faktor: (Long) -> Double = VerkaufTagKurs::factorOn,
    ): Ergebnis {
        val vonTag = Depotzerlegung.utcDayStart(von)
        val bisTag = Depotzerlegung.utcDayStart(bis)
        val ende = bisTag + TAG - 1
        val txs = buchungen.filter { it.ts >= vonTag && it.ts <= ende }.sortedBy { it.ts }

        // Fees belong to the order at the same time; the symbol is in its note
        val handelJeZeit = txs.filter { tradeOf(it) }.groupBy { it.ts }
        val gebuehrZu = HashMap<String, Transaction>()
        var sonstigeGebuehren = 0.0
        for (f in txs) {
            if (f.type != TxType.FEE) continue
            val kandidaten = handelJeZeit[f.ts].orEmpty()
            val ziel = kandidaten.firstOrNull { f.note.isNotBlank() && (it.posKey == f.note || it.symbol == f.note) }
                ?: kandidaten.singleOrNull()?.takeIf { f.note.isNotBlank() }
            if (ziel == null) sonstigeGebuehren -= f.amount * faktor(f.ts) else gebuehrZu[f.id] = ziel
        }

        class Acc {
            var realisiert = 0.0
            var dividenden = 0.0
            var gebuehren = 0.0
            var steuern = 0.0
            var handelNetto = 0.0
            var beruehrt = false
            // Sold option: without invested capital there is no return in percent
            var verkauft = false
            // Flows per day: inflow (purchase including fee), outflow (sale after fee and tax, dividend after tax)
            val zu = HashMap<Long, Double>()
            val ab = HashMap<Long, Double>()
        }
        val je = LinkedHashMap<String, Acc>()
        fun acc(k: String) = je.getOrPut(k) { Acc() }
        var zinsen = 0.0
        var sonstigeSteuern = 0.0
        for (t in txs) {
            val tag = Depotzerlegung.utcDayStart(t.ts)
            when (t.type) {
                TxType.BUY, TxType.SELL, TxType.KNOCKOUT, TxType.EXPIRY -> {
                    if (!tradeOf(t)) continue
                    val a = acc(t.posKey)
                    a.beruehrt = true
                    if (t.verkaufteOption) a.verkauft = true
                    val wert = t.qty * t.price
                    val k = faktor(t.ts)
                    // Result and tax are in the closing bookings, for sold options also the tax
                    // on the premium in the sale to open
                    a.realisiert += VerkaufTagKurs.realizedVolatility(t)
                    a.steuern += t.tax * k
                    // Shares into the portfolio (purchase, buyback, settlement of a sold option) are inflows, shares out are outflows
                    if (t.bestandsDelta > 0) { a.zu[tag] = (a.zu[tag] ?: 0.0) + wert + t.tax; a.handelNetto += wert * k }
                    else {
                        a.handelNetto -= wert * k
                        a.ab[tag] = (a.ab[tag] ?: 0.0) + wert - t.tax
                    }
                }
                TxType.DIVIDEND -> {
                    val k = t.posKey
                    val fk = faktor(t.ts)
                    if (k.isBlank()) { zinsen += (t.amount + t.tax) * fk; sonstigeSteuern += t.tax * fk; continue }
                    val a = acc(k)
                    a.beruehrt = true
                    a.dividenden += (t.amount + t.tax) * fk
                    a.steuern += t.tax * fk
                    a.ab[tag] = (a.ab[tag] ?: 0.0) + t.amount
                }
                TxType.INTEREST -> { zinsen += (t.amount + t.tax) * faktor(t.ts); sonstigeSteuern += t.tax * faktor(t.ts) }
                TxType.TAX -> sonstigeSteuern -= t.amount * faktor(t.ts)
                TxType.FEE -> {
                    val ziel = gebuehrZu[t.id] ?: continue
                    val a = acc(ziel.posKey)
                    val g = -t.amount
                    a.gebuehren += g * faktor(t.ts)
                    if (ziel.bestandsDelta > 0) a.zu[tag] = (a.zu[tag] ?: 0.0) + g
                    else a.ab[tag] = (a.ab[tag] ?: 0.0) - g
                }
                else -> Unit
            }
        }

        // Values per day from the decomposition; the day before the period provides the start value
        val erster = tage.indexOfFirst { it.beginn >= vonTag }
        val letzter = tage.indexOfLast { it.beginn <= bisTag }
        val vorTag = tage.getOrNull(if (erster < 0) tage.size - 1 else erster - 1)
        val imZeitraum = if (erster in 0..letzter) tage.subList(erster, letzter + 1) else emptyList()
        val schluessel = LinkedHashSet<String>()
        schluessel += je.keys
        vorTag?.wert?.keys?.let { schluessel += it }
        imZeitraum.forEach { schluessel += it.wert.keys }

        val zeilen = ArrayList<Zeile>()
        for (k in schluessel) {
            val a = je[k]
            val anfang = vorTag?.wert?.get(k) ?: 0.0
            val schluss = (if (imZeitraum.isEmpty()) vorTag else imZeitraum.last())?.wert?.get(k) ?: 0.0
            val kursgewinn = schluss * faktor(ende) - anfang * faktor(vonTag - 1) - (a?.handelNetto ?: 0.0)
            val realisiert = a?.realisiert ?: 0.0
            val dividenden = a?.dividenden ?: 0.0
            val gebuehren = a?.gebuehren ?: 0.0
            val steuern = a?.steuern ?: 0.0
            val summe = kursgewinn + dividenden - gebuehren - steuern
            if (anfang == 0.0 && schluss == 0.0 && a?.beruehrt != true && abs(summe) < 0.005) continue

            // Time-weighted: inflows count at the start, outflows at the end of a day
            var index = 1.0
            var gehalten = false
            var vorher = anfang
            for (t in imZeitraum) {
                val w = t.wert[k] ?: 0.0
                val zu = a?.zu?.get(t.beginn) ?: 0.0
                val ab = a?.ab?.get(t.beginn) ?: 0.0
                val basis = vorher + zu
                if (basis > 1e-6) {
                    gehalten = true
                    val r = (w + ab) / basis - 1
                    if (r.isFinite()) index *= 1 + r
                }
                vorher = w
            }
            val ttwror = if (gehalten && a?.verkauft != true) index - 1 else null

            val fluesse = ArrayList<PortfolioTools.Flow>()
            if (anfang > 0) fluesse += PortfolioTools.Flow(vonTag, anfang, k)
            a?.zu?.forEach { (tag, v) -> if (v != 0.0) fluesse += PortfolioTools.Flow(tag + TAG / 2, v, k) }
            a?.ab?.forEach { (tag, v) -> if (v != 0.0) fluesse += PortfolioTools.Flow(tag + TAG / 2, -v, k) }
            val periode = (ende - vonTag).toDouble()
            val izf = if (fluesse.none { it.amount > 0 } || a?.verkauft == true) null
            else if (izfProJahr) PortfolioTools.moneyWeighted(fluesse, schluss, ende)
            else PortfolioTools.moneyWeighted(fluesse, schluss, ende, periode)

            zeilen += Zeile(
                key = k, name = namen[k] ?: k, symbol = symbole[k] ?: k, imDepot = k in imDepot,
                realisiert = realisiert, unrealisiert = kursgewinn - realisiert, dividenden = dividenden,
                gebuehren = gebuehren, steuern = steuern, summe = summe, ttwror = ttwror, izf = izf,
            )
        }
        return Ergebnis(zeilen.sortedByDescending { it.summe }, Sonstiges(zinsen, sonstigeGebuehren, sonstigeSteuern), izfProJahr)
    }
}
