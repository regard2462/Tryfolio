package app.tryfolio.engine

import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Methode zur Bestimmung der Anschaffungskosten bei Verkaeufen (Vorgabe: FIFO nach deutschem Steuerrecht).
enum class KostenbasisMethode { FIFO, LIFO, HIFO, DURCHSCHNITT }

// Kaufposten einer Position (seit 5.94). Standardmaessig wird nach FIFO verkauft, die zuerst gekauften Stueck gehen zuerst
// (§ 20 Abs. 4 Satz 7 EStG). Optional sind LIFO, HIFO und gewichteter Durchschnitt waehlbar.
object Posten {

    // Posten der Position, aelteste zuerst. Passen sie nicht zur Stueckzahl (etwa bei Positionen von vor 5.94),
    // gilt der Einstand als ein einziger Posten.
    fun von(p: Position): List<Lot> {
        val l = p.lots
        if (l.isNotEmpty() && abs(l.sumOf { it.qty } - p.qty) <= 1e-6 * max(1.0, p.qty)) return l.sortedBy { it.ts }
        return listOf(Lot(p.qty, p.avgPrice, p.openedAt))
    }

    // Ein Verkauf von qty Stueck: Anschaffungskosten und Kaufgebuehren der verbrauchten Teile, die Teile selbst und der Rest.
    data class Abgang(val kosten: Double, val gebuehren: Double, val teile: List<Lot>, val rest: List<Lot>)

    fun abgang(lots: List<Lot>, qty: Double, methode: KostenbasisMethode = KostenbasisMethode.FIFO): Abgang {
        val aktiv = lots.filter { it.qty > 1e-12 }
        if (aktiv.isEmpty() || qty <= 1e-12) return Abgang(0.0, 0.0, emptyList(), aktiv)
        if (methode == KostenbasisMethode.DURCHSCHNITT) {
            val gesamtQty = aktiv.sumOf { it.qty }
            val verkauft = min(qty, gesamtQty)
            val anteil = (verkauft / gesamtQty).coerceIn(0.0, 1.0)
            val schnitt = aktiv.sumOf { it.qty * it.price } / gesamtQty
            val kosten = verkauft * schnitt
            var gebuehren = 0.0
            val teile = ArrayList<Lot>(aktiv.size)
            val rest = ArrayList<Lot>(aktiv.size)
            for (l in aktiv) {
                val n = l.qty * anteil
                val f = l.fee * anteil
                gebuehren += f
                if (n > 1e-12) teile += Lot(n, schnitt, l.ts, f)
                val rQty = l.qty - n
                if (rQty > 1e-9) rest += Lot(rQty, schnitt, l.ts, l.fee - f)
            }
            return Abgang(kosten, gebuehren, teile, rest.sortedBy { it.ts })
        }
        val geordnet = when (methode) {
            // Aelteste zuerst, auch wenn die Eingabe nicht nach Zeit geordnet ist (stabil: gleiche Zeit behaelt die Reihenfolge)
            KostenbasisMethode.FIFO -> aktiv.sortedBy { it.ts }
            KostenbasisMethode.LIFO -> aktiv.withIndex()
                .sortedWith(compareByDescending<IndexedValue<Lot>> { it.value.ts }.thenByDescending { it.index })
                .map { it.value }
            KostenbasisMethode.HIFO -> aktiv.withIndex()
                .sortedWith(compareByDescending<IndexedValue<Lot>> { it.value.price }.thenBy { it.value.ts }.thenBy { it.index })
                .map { it.value }
            KostenbasisMethode.DURCHSCHNITT -> aktiv
        }
        var offen = qty
        var kosten = 0.0
        var gebuehren = 0.0
        val teile = ArrayList<Lot>()
        val rest = ArrayList<Lot>()
        for (l in geordnet) {
            if (l.qty <= 1e-12) continue
            if (offen <= 1e-12) { rest += l; continue }
            val n = min(offen, l.qty)
            val anteil = n / l.qty
            kosten += n * l.price
            gebuehren += l.fee * anteil
            teile += Lot(n, l.price, l.ts, l.fee * anteil)
            if (l.qty - n > 1e-9) rest += Lot(l.qty - n, l.price, l.ts, l.fee * (1.0 - anteil))
            offen -= n
        }
        val restGeordnet = if (methode == KostenbasisMethode.FIFO) rest else rest.sortedBy { it.ts }
        return Abgang(kosten, gebuehren, teile, restGeordnet)
    }

    // Schnitt je Stueck ohne Gebuehren, 0 ohne Bestand.
    fun einstand(lots: List<Lot>): Double {
        val n = lots.sumOf { it.qty }
        return if (n > 1e-12) lots.sumOf { it.qty * it.price } / n else 0.0
    }

    // Ein weiterer Posten, nach Kaufzeit eingeordnet.
    fun dazu(p: Position, neu: Lot): List<Lot> = (von(p) + neu).sortedBy { it.ts }

    // Zwei Bestaende derselben Aktie.
    fun zusammen(a: Position, b: Position): List<Lot> = (von(a) + von(b)).sortedBy { it.ts }

    // Split: Posten vor dem Stichtag in neuen Einheiten.
    fun split(lots: List<Lot>, r: Double, stichtag: Long): List<Lot> =
        lots.map { if (it.ts < stichtag) it.copy(qty = it.qty * r, price = it.price / r) else it }
}
