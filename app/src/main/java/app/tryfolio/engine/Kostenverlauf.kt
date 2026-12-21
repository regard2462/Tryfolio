package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Kosten des Depots je Kalenderjahr (0.81): Ordergebuehren (gebuchte Gebuehren, dieselbe Summe wie in der Bilanz der
// Performance), Spread (geschaetzt aus dem eingestellten Spread und dem Betrag jedes Kaufs und Verkaufs) und laufende
// Kosten der ETFs (geschaetzt, TER mal Bestand ueber die Zeit). Uebernommene Positionen und Abschluesse durch Knock-out oder
// Verfall kosten nichts.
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

    // Ein Kauf oder Verkauf mit Betrag zaehlt fuer den Spread, wenn er nicht uebernommen wurde.
    private fun spreadPflichtig(t: Transaction) =
        (t.type == TxType.BUY || t.type == TxType.SELL) && t.qty > 0 && t.price > 0 && !t.via.startsWith("IMPORT")

    // spreadAktie, spreadDerivat: Basispunkte des ganzen Spreads (Kauf zum Brief, Verkauf zum Geld, je die halbe Spanne).
    // ter: laufende Kosten in Prozent pro Jahr je Symbol. aktuell: heutiger Wert je Positionsschluessel, fuer den letzten
    // Abschnitt. Der Bestand zwischen zwei Buchungen gilt mit Menge mal letztem Handelspreis.
    fun rechnen(
        txs: List<Transaction>, spreadAktie: Double, spreadDerivat: Double, ter: Map<String, Double>,
        aktuell: Map<String, Double>, jetzt: Long, zone: ZoneId = ZoneId.of("UTC"),
    ): Ergebnis {
        fun jahr(t: Long) = Instant.ofEpochMilli(t).atZone(zone).year
        val order = HashMap<Int, Double>()
        val spread = HashMap<Int, Double>()
        val fonds = HashMap<Int, Double>()
        for (t in txs) {
            if (t.type == TxType.FEE) order.merge(jahr(t.ts), -t.amount, Double::plus)
            if (spreadPflichtig(t)) {
                val bps = if (t.derivative != null) spreadDerivat else spreadAktie
                spread.merge(jahr(t.ts), t.qty * t.price * bps / 20_000.0, Double::plus)
            }
        }
        // Laufende Kosten: je Fonds die Abschnitte zwischen den Buchungen, an Jahresgrenzen geteilt
        for ((key, titel) in txs.filter { it.type == TxType.BUY || it.type == TxType.SELL || (it.type == TxType.SPLIT && it.extra > 0.0) }.groupBy { it.posKey }) {
            val symbol = titel.first().symbol.ifBlank { key }
            val satz = ter[symbol] ?: continue
            val buchungen = titel.sortedBy { it.ts }
            var menge = 0.0
            var wert = 0.0
            var von = buchungen.first().ts
            fun abschnitt(bis: Long) {
                if (wert <= 0 || bis <= von) return
                var a = von
                while (a < bis) {
                    val j = jahr(a)
                    val ende = minOf(bis, java.time.LocalDate.of(j + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli())
                    fonds.merge(j, wert * satz / 100.0 * (ende - a) / JAHR_MS, Double::plus)
                    a = ende
                }
            }
            for (b in buchungen) {
                abschnitt(b.ts)
                // Ein Split aendert die Stueckzahl, nicht den Wert
                if (b.type == TxType.SPLIT) { menge *= b.extra; von = b.ts; continue }
                menge += b.bestandsDelta
                wert = if (menge > 1e-9) menge * b.price else 0.0
                von = b.ts
            }
            if (menge > 1e-9) { aktuell[key]?.takeIf { it > 0 }?.let { wert = it }; abschnitt(jetzt) }
        }
        val alle = (order.keys + spread.keys + fonds.keys).toSortedSet()
        return Ergebnis(alle.map { Jahr(it, order[it] ?: 0.0, spread[it] ?: 0.0, fonds[it] ?: 0.0) }.filter { abs(it.summe) > 0.005 })
    }
}
