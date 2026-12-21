package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Costs of the portfolio per calendar year (0.81): order fees (booked fees, the same sum as in the balance of the
// performance), spread (estimated from the set spread and the amount of every purchase and sale) and ongoing
// costs of the ETFs (estimated, TER times holding over time). Transferred positions and closings by knock-out or
// expiry cost nothing.
object Kostenverlauf {

    data class Jahr(val jahr: Int, val order: Double, val spread: Double, val fonds: Double) {
        val summe: Double get() = order + spread + fonds
    }

    class Ergebnis(val jahre: List<Jahr>) {
        val order: Double get() = jahre.sumOf { it.order }
        val spread: Double get() = jahre.sumOf { it.spread }
        val fonds: Double get() = jahre.sumOf { it.fonds }
        val summe: Double get() = order + spread + fonds
    }

    private const val JAHR_MS = 365.25 * 86_400_000.0

    // A purchase or sale with an amount counts for the spread if it was not transferred.
    private fun isSpreadApplicable(t: Transaction) =
        (t.type == TxType.BUY || t.type == TxType.SELL) && t.qty > 0 && t.price > 0 && !t.via.startsWith("IMPORT")

    // spreadAktie, spreadDerivat: basis points of the whole spread (purchase at the ask, sale at the bid, half the spread each).
    // ter: ongoing costs in percent per year per symbol. aktuell: today's value per position key, for the last
    // section. The holding between two bookings is valued as quantity times last trade price.
    fun calculateIt(
        txs: List<Transaction>, spreadAktie: Double, spreadDerivat: Double, ter: Map<String, Double>,
        aktuell: Map<String, Double>, jetzt: Long, zone: ZoneId = ZoneId.of("UTC"),
    ): Ergebnis {
        fun yearFor(t: Long) = Instant.ofEpochMilli(t).atZone(zone).year
        val order = HashMap<Int, Double>()
        val spread = HashMap<Int, Double>()
        val fonds = HashMap<Int, Double>()
        for (t in txs) {
            if (t.type == TxType.FEE) order.merge(yearFor(t.ts), -t.amount, Double::plus)
            if (isSpreadApplicable(t)) {
                val bps = if (t.derivative != null) spreadDerivat else spreadAktie
                spread.merge(yearFor(t.ts), t.qty * t.price * bps / 20_000.0, Double::plus)
            }
        }
        // Ongoing costs: per fund the sections between the bookings, split at year boundaries
        for ((key, titel) in txs.filter { it.type == TxType.BUY || it.type == TxType.SELL || (it.type == TxType.SPLIT && it.extra > 0.0) }.groupBy { it.posKey }) {
            val symbol = titel.first().symbol.ifBlank { key }
            val satz = ter[symbol] ?: continue
            val buchungen = titel.sortedBy { it.ts }
            var menge = 0.0
            var wert = 0.0
            var von = buchungen.first().ts
            fun sectionOf(bis: Long) {
                if (wert <= 0 || bis <= von) return
                var a = von
                while (a < bis) {
                    val j = yearFor(a)
                    val ende = minOf(bis, java.time.LocalDate.of(j + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli())
                    fonds.merge(j, wert * satz / 100.0 * (ende - a) / JAHR_MS, Double::plus)
                    a = ende
                }
            }
            for (b in buchungen) {
                sectionOf(b.ts)
                // A split changes the number of units, not the value
                if (b.type == TxType.SPLIT) { menge *= b.extra; von = b.ts; continue }
                menge += b.bestandsDelta
                wert = if (menge > 1e-9) menge * b.price else 0.0
                von = b.ts
            }
            if (menge > 1e-9) { aktuell[key]?.takeIf { it > 0 }?.let { wert = it }; sectionOf(jetzt) }
        }
        val alle = (order.keys + spread.keys + fonds.keys).toSortedSet()
        return Ergebnis(alle.map { Jahr(it, order[it] ?: 0.0, spread[it] ?: 0.0, fonds[it] ?: 0.0) }.filter { abs(it.summe) > 0.005 })
    }
}
