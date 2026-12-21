package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.market.Symbols
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Tax and allowance sales simulator for German portfolios (0.85):
// calculates for each position in profit, from the real purchase lots (FIFO/LIFO/HIFO/DURCHSCHNITT) and the fund's partial exemption
// (Trading.teilfreistellung: equity funds 30 %, mixed funds 15 %, bond and commodity funds 0 %), how many units can be sold without
// 1 cent of tax. The open saver's allowance and loss pots are distributed among the suggestions one after
// another: what one suggestion uses up is no longer available to the next. Not considered are Vorabpauschale
// and church tax. In Germany FIFO applies; the other methods are a model calculation.
object SteuerOptimierer085 {

    data class Vorschlag(
        val symbol: String,
        val name: String,
        val typ: AssetType,
        val stueckVerkaufen: Double,
        val gesamtStueck: Double,
        val verkaufsWertEur: Double,
        val roherGewinnEur: Double,
        val steuerpflichtigerGewinnEur: Double,
        val teilfreistellungAktiv: Boolean,
        val nutztAktientopf: Boolean,
        // Partial exemption of the fund in percent (0, 15 or 30)
        val teilfreistellungPct: Int = 0,
    )

    data class VerlustKandidat(
        val symbol: String,
        val name: String,
        val typ: AssetType,
        val verlustEur: Double,
        val inAktientopf: Boolean,
    )

    data class Ergebnis(
        val offenerFreibetrag: Double,
        val offenerAktientopf: Double,
        val offenerAllgemeinerTopf: Double,
        val methode: KostenbasisMethode,
        val vorschlaege: List<Vorschlag>,
        val verlustKandidaten: List<VerlustKandidat>,
        val aktientopfOhneAktienWarnung: Boolean,
    )

    private fun assetTyp(vp: ValuedPosition): AssetType =
        vp.position.artOderNull ?: Symbols.typeOf(vp.position.symbol)

    // Share of the gains that is taxable: 1 minus the fund's partial exemption
    private fun steuerpflichtFaktor(vp: ValuedPosition, typ: AssetType): Double =
        1.0 - Trading.teilfreistellung(vp.position.symbol, vp.position.name, typ)

    // Calculates the taxable gain when selling `qty` units of a position at the current unit price `price`.
    fun steuerpflichtigerGewinn(
        vp: ValuedPosition,
        qty: Double,
        methode: KostenbasisMethode,
    ): Pair<Double, Double> {
        if (qty <= 1e-12 || vp.position.qty <= 1e-12 || vp.price <= 0.0) return 0.0 to 0.0
        val lots = Posten.von(vp.position)
        val abgang = Posten.abgang(lots, min(qty, vp.position.qty), methode)
        val erloes = min(qty, vp.position.qty) * vp.price
        val roh = erloes - abgang.kosten - abgang.gebuehren
        val faktor = steuerpflichtFaktor(vp, assetTyp(vp))
        return roh to (roh * faktor)
    }

    // Determines by bisection the maximum number of units (0..position.qty) whose taxable gain
    // is <= zielGewinnEur (and > 0). Works exactly for FIFO, LIFO, HIFO and DURCHSCHNITT.
    internal fun stueckFuerZielgewinn(
        vp: ValuedPosition,
        zielGewinnEur: Double,
        methode: KostenbasisMethode,
    ): Double {
        if (zielGewinnEur <= 0.01 || vp.position.qty <= 1e-9 || vp.price <= 0.0) return 0.0
        val maxQty = vp.position.qty
        val (_, vollSteuerpflichtig) = steuerpflichtigerGewinn(vp, maxQty, methode)
        if (vollSteuerpflichtig <= 0.01) return 0.0
        if (vollSteuerpflichtig <= zielGewinnEur) return maxQty

        // With FIFO/LIFO/HIFO the gain function may not be strictly monotonic if individual lots are at a loss.
        // We first probe in 64 steps for the highest point <= zielGewinnEur and then refine by bisection.
        var bestQty = 0.0
        val schritte = 64
        for (i in 1..schritte) {
            val q = maxQty * i / schritte
            val (_, st) = steuerpflichtigerGewinn(vp, q, methode)
            if (st in 0.01..zielGewinnEur) bestQty = q
        }
        var lo = bestQty
        var hi = min(maxQty, bestQty + maxQty / schritte)
        repeat(36) {
            val mid = (lo + hi) * 0.5
            val (_, st) = steuerpflichtigerGewinn(vp, mid, methode)
            if (st <= zielGewinnEur) lo = mid else hi = mid
        }
        return lo
    }

    // Stocks only in whole shares: round down (with a small tolerance against the rounding of the bisection) and recheck that the gain
    // still fits the target; otherwise one share less.
    private fun ganzeStuecke(vp: ValuedPosition, qty: Double, ziel: Double, methode: KostenbasisMethode): Double {
        var q = floor(qty + 1e-6)
        var versuche = 0
        while (q >= 1.0 && versuche < 64) {
            val (_, st) = steuerpflichtigerGewinn(vp, q, methode)
            if (st <= ziel + 0.005) return q
            q -= 1.0
            versuche++
        }
        return 0.0
    }

    fun berechnen(
        account: Account,
        positionen: List<ValuedPosition>,
        freibetragGesamt: Double,
        methode: KostenbasisMethode,
        now: Long = System.currentTimeMillis(),
    ): Ergebnis {
        val tax = Tax.forYear(account.tax, now, Steuerland.DE)
        val werte = Steuerwerte.fuer(tax.year)
        val offenFreibetrag = max(0.0, min(freibetragGesamt, werte.pauschbetragPaar) - tax.allowanceUsed)
        val offenAktien = max(0.0, tax.lossPotStocks)
        val offenAllg = max(0.0, tax.lossPotGeneral)

        val aktiv = positionen.filter {
            it.position.derivative == null && !it.position.verkauft && it.position.qty > 1e-9 && it.price > 0.0
        }

        val verluste = ArrayList<VerlustKandidat>()
        var hatAktienImPlus = false
        // Positions in profit: stocks first (only they can use the stock pot), then the others; per group the largest gain first
        class Kandidat(val vp: ValuedPosition, val typ: AssetType, val istAktie: Boolean, val stVoll: Double)
        val kandidaten = ArrayList<Kandidat>()

        for (vp in aktiv) {
            val typ = assetTyp(vp)
            // Currencies and crypto follow their own speculation periods, not the normal flat tax pot
            if (typ == AssetType.CRYPTO || typ == AssetType.CURRENCY) continue
            val istAktie = typ == AssetType.STOCK
            val (rohVoll, stVoll) = steuerpflichtigerGewinn(vp, vp.position.qty, methode)
            if (stVoll > 1.0) {
                if (istAktie) hatAktienImPlus = true
                kandidaten += Kandidat(vp, typ, istAktie, stVoll)
            } else if (rohVoll < -1.0) {
                verluste += VerlustKandidat(
                    symbol = vp.position.symbol,
                    name = vp.position.name,
                    typ = typ,
                    verlustEur = -rohVoll * steuerpflichtFaktor(vp, typ),
                    inAktientopf = istAktie,
                )
            }
        }

        // The pots are used up one after another: stock pot (stocks only), general pot, allowance
        var restAktien = offenAktien
        var restAllg = offenAllg
        var restFrei = offenFreibetrag
        val vorschlaege = ArrayList<Vorschlag>()
        val reihenfolge = kandidaten.sortedWith(compareByDescending<Kandidat> { it.istAktie }.thenByDescending { it.stVoll })
        for (k in reihenfolge) {
            val ziel = (if (k.istAktie) restAktien else 0.0) + restAllg + restFrei
            if (ziel <= 1.0) continue
            var qty = stueckFuerZielgewinn(k.vp, ziel, methode)
            if (k.istAktie) qty = ganzeStuecke(k.vp, qty, ziel, methode)
            if (qty <= 1e-6) continue
            val (roh, st) = steuerpflichtigerGewinn(k.vp, qty, methode)
            if (st <= 0.5) continue
            // Consumption: first stock pot (stocks only), then general pot, then allowance
            var offen = st
            var ausAktien = 0.0
            if (k.istAktie) { ausAktien = min(restAktien, offen); restAktien -= ausAktien; offen -= ausAktien }
            val ausAllg = min(restAllg, offen); restAllg -= ausAllg; offen -= ausAllg
            restFrei = max(0.0, restFrei - offen)
            val tfs = Trading.teilfreistellung(k.vp.position.symbol, k.vp.position.name, k.typ)
            vorschlaege += Vorschlag(
                symbol = k.vp.position.symbol,
                name = k.vp.position.name,
                typ = k.typ,
                stueckVerkaufen = qty,
                gesamtStueck = k.vp.position.qty,
                verkaufsWertEur = qty * k.vp.price,
                roherGewinnEur = roh,
                steuerpflichtigerGewinnEur = st,
                teilfreistellungAktiv = tfs > 0.0,
                nutztAktientopf = ausAktien > 0.0,
                teilfreistellungPct = Math.round(tfs * 100.0).toInt(),
            )
        }

        return Ergebnis(
            offenerFreibetrag = offenFreibetrag,
            offenerAktientopf = offenAktien,
            offenerAllgemeinerTopf = offenAllg,
            methode = methode,
            vorschlaege = vorschlaege.sortedByDescending { it.steuerpflichtigerGewinnEur },
            verlustKandidaten = verluste.sortedByDescending { it.verlustEur },
            aktientopfOhneAktienWarnung = offenAktien > 1.0 && !hatAktienImPlus,
        )
    }
}
