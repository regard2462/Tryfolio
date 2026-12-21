package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// Investor profile from the own trades (5.94): how long positions are held, how often sales end with a gain,
// whether gains carry the losses, whether losers are held longer than winners (disposition effect), how often
// one trades, how much of that is leveraged products and how often one averages down after losses. Purchases and sales
// are matched per portfolio key by FIFO; knock-out and expiry count as a sale at the residual value. The
// hit rate comes from the common counting rule (Verkaufsbilanz).
// Savings plans and transferred positions do not count for the frequency.
object Anlegerprofil {

    enum class Merkmal { HALTEDAUER, TREFFER, CHANCE_RISIKO, DISPOSITION, HAEUFIGKEIT, HEBEL, NACHKAUF }

    // wert and wert2 depending on the feature (days, share 0 to 1, ratio, percent), zahl a count.
    data class Befund(val merkmal: Merkmal, val stufe: DepotCheck.Stufe, val wert: Double, val wert2: Double = 0.0, val zahl: Int = 0)

    // A completed sale: result in percent of the cost basis and average holding period in days.
    data class Verkauf(val ts: Long, val prozent: Double, val tage: Double, val euro: Double = 0.0, val id: String = "")

    const val MIN_VERKAEUFE = Verkaufsbilanz.MIN_VERKAEUFE
    private const val TAG = 86_400_000L

    private class Posten(var stueck: Double, var preis: Double, val ts: Long)

    private fun isSaleType(t: TxType) = t == TxType.SELL || t == TxType.KNOCKOUT || t == TxType.EXPIRY

    // Opening and closing of a position; for sold options (0.77) the sale opens, buyback and expiry
    // close.
    private fun opensPosition(t: Transaction) = t.eroeffnet
    private fun closesPosition(t: Transaction) = t.schliesst

    fun derivativeOf(t: Transaction): Boolean = t.key.isNotBlank() && t.key != t.symbol

    // Completed sales by FIFO; sales without a known purchase are missing.
    fun salesOf(txs: List<Transaction>): List<Verkauf> {
        val offen = HashMap<String, ArrayDeque<Posten>>()
        val aus = ArrayList<Verkauf>()
        for (t in txs.sortedBy { it.ts }) {
            val k = t.key.ifBlank { t.symbol }
            // Split: open items into new share units (bookings stay in old units)
            if (t.type == TxType.SPLIT && t.extra > 0 && k.isNotBlank()) {
                offen[k]?.forEach { it.stueck *= t.extra; it.preis /= t.extra }
                continue
            }
            if (k.isBlank() || !(t.qty > 0)) continue
            when {
                opensPosition(t) -> offen.getOrPut(k) { ArrayDeque() }.addLast(Posten(t.qty, t.price, t.ts))
                closesPosition(t) -> {
                    val l = offen[k] ?: continue
                    var rest = t.qty
                    var einstand = 0.0
                    var tage = 0.0
                    var menge = 0.0
                    while (rest > 1e-9 && l.isNotEmpty()) {
                        val p = l.first()
                        val m = minOf(rest, p.stueck)
                        einstand += m * p.preis
                        tage += m * (maxOf(t.closedAt.takeIf { it > 0 } ?: t.ts, p.ts) - p.ts).toDouble() / TAG
                        menge += m
                        p.stueck -= m
                        rest -= m
                        if (p.stueck <= 1e-9) l.removeFirst()
                    }
                    // Sold option: the gain is the premium (einstand) minus buyback or settlement
                    val euro = if (t.verkaufteOption) einstand - menge * t.price else menge * t.price - einstand
                    if (menge > 0 && einstand > 0) aus += Verkauf(t.ts, euro / einstand * 100, tage / menge, euro, t.id)
                }
            }
        }
        return aus
    }

    private fun median(l: List<Double>): Double {
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // Empty with fewer than MIN_VERKAEUFE completed sales and without orders in the last year.
    fun evaluate(txs: List<Transaction>, jetzt: Long = System.currentTimeMillis()): List<Befund> {
        val aus = ArrayList<Befund>()
        val v = salesOf(txs)
        // Hit rate by the common counting rule (Verkaufsbilanz) as in the portfolio history: wert the rate, wert2 the
        // sales with a gain, zahl all sales with a result
        val treffer = Verkaufsbilanz.evaluate(txs)?.let { Befund(Merkmal.TREFFER, DepotCheck.Stufe.HINWEIS, it.trefferquote, it.gewinne.toDouble(), it.anzahl) }
        if (v.size < MIN_VERKAEUFE && treffer != null) aus += treffer
        if (v.size >= MIN_VERKAEUFE) {
            val tage = median(v.map { it.tage })
            aus += Befund(Merkmal.HALTEDAUER, if (tage < 7) DepotCheck.Stufe.ACHTUNG else DepotCheck.Stufe.HINWEIS, tage, zahl = v.size)
            val gewinner = v.filter { it.prozent > 0 }
            val verlierer = v.filter { it.prozent < 0 }
            if (treffer != null) aus += treffer
            if (gewinner.isNotEmpty() && verlierer.isNotEmpty()) {
                val plus = gewinner.map { it.prozent }.average()
                val minus = -verlierer.map { it.prozent }.average()
                val verhaeltnis = plus / minus
                // Expected result per sale in percent; whether trading has cost money is told by the sum in euros.
                val erwartung = v.map { it.prozent }.average()
                val saldo = v.sumOf { it.euro }
                aus += Befund(
                    Merkmal.CHANCE_RISIKO,
                    when { saldo < 0 -> DepotCheck.Stufe.KRITISCH; verhaeltnis < 1 -> DepotCheck.Stufe.ACHTUNG; else -> DepotCheck.Stufe.GUT },
                    verhaeltnis, erwartung,
                )
                if (gewinner.size >= 2 && verlierer.size >= 2) {
                    val tGewinn = median(gewinner.map { it.tage })
                    val tVerlust = median(verlierer.map { it.tage })
                    val lang = tVerlust >= 1.5 * tGewinn && verhaeltnis < 1
                    aus += Befund(Merkmal.DISPOSITION, if (lang) DepotCheck.Stufe.ACHTUNG else DepotCheck.Stufe.GUT, tVerlust, tGewinn)
                }
            }
        }
        // Frequency and leverage from the self-placed orders of the last twelve months
        val orders = txs.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.ts >= jetzt - 365 * TAG && it.via != "PLAN" && !it.via.startsWith("IMPORT") }
        if (orders.isNotEmpty()) {
            // Divided by the months since the first order, at most twelve, at least one
            val seit = maxOf(jetzt - 365 * TAG, orders.minOf { it.ts })
            val monate = (jetzt - seit) / (30.44 * TAG)
            val proMonat = orders.size / monate.coerceIn(1.0, 12.0)
            // Less than a month of history (building up the portfolio): the rate is not a habit: only a note, wert2 are the months
            aus += Befund(
                Merkmal.HAEUFIGKEIT,
                if (monate < 1.0) DepotCheck.Stufe.HINWEIS
                else when { proMonat > 20 -> DepotCheck.Stufe.KRITISCH; proMonat > 8 -> DepotCheck.Stufe.ACHTUNG; else -> DepotCheck.Stufe.GUT },
                proMonat, wert2 = monate, zahl = orders.size,
            )
            val volumen = orders.sumOf { it.qty * it.price }
            if (volumen > 0) {
                val hebel = orders.filter { derivativeOf(it) }.sumOf { it.qty * it.price } / volumen
                aus += Befund(
                    Merkmal.HEBEL,
                    when { hebel > 0.5 -> DepotCheck.Stufe.KRITISCH; hebel > 0.2 -> DepotCheck.Stufe.ACHTUNG; else -> DepotCheck.Stufe.GUT },
                    hebel,
                )
            }
        }
        // Averaging down: additional purchase more than 20 % below the previous cost basis of the same position (without savings plan)
        val nachkauf = averagedDownCount(txs)
        if (nachkauf > 0) aus += Befund(Merkmal.NACHKAUF, if (nachkauf >= 3) DepotCheck.Stufe.ACHTUNG else DepotCheck.Stufe.HINWEIS, 0.0, zahl = nachkauf)
        return aus
    }

    fun averagedDownCount(txs: List<Transaction>): Int {
        val bestand = HashMap<String, Pair<Double, Double>>()
        var n = 0
        for (t in txs.sortedBy { it.ts }) {
            val k = t.key.ifBlank { t.symbol }
            if (t.type == TxType.SPLIT && t.extra > 0 && k.isNotBlank()) {
                bestand[k]?.let { (s, c) -> bestand[k] = (s * t.extra) to c }
                continue
            }
            // Sold options are not averaged down
            if (k.isBlank() || !(t.qty > 0) || t.verkaufteOption) continue
            val (stueck, kosten) = bestand[k] ?: (0.0 to 0.0)
            when {
                t.type == TxType.BUY -> {
                    if (stueck > 1e-9 && t.via != "PLAN" && t.price < 0.8 * kosten / stueck) n++
                    bestand[k] = (stueck + t.qty) to (kosten + t.qty * t.price)
                }
                isSaleType(t.type) && stueck > 1e-9 -> {
                    val m = minOf(t.qty, stueck)
                    bestand[k] = (stueck - m) to (kosten * (1 - m / stueck))
                }
            }
        }
        return n
    }
}
