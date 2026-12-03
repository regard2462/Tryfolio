package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.market.Symbols
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Steuer- und Freibetrag-Verkaufs-Simulator fuer deutsche Depots (0.85):
// Rechnet je Position im Plus anhand der echten Kaufposten (FIFO/LIFO/HIFO/DURCHSCHNITT) und der Teilfreistellung des Fonds
// (Trading.teilfreistellung: Aktienfonds 30 %, Mischfonds 15 %, Renten- und Rohstofffonds 0 %) aus, wie viele Anteile ohne
// 1 Cent Steuer verkauft werden koennen. Offener Sparer-Pauschbetrag und Verlusttoepfe werden der Reihe nach auf die Vorschlaege
// verteilt: Was ein Vorschlag verbraucht, steht dem naechsten nicht mehr zur Verfuegung. Nicht berücksichtigt sind Vorabpauschale
// und Kirchensteuer. In Deutschland gilt FIFO; die anderen Methoden sind eine Modellrechnung.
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
        // Teilfreistellung des Fonds in Prozent (0, 15 oder 30)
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

    // Anteil der Gewinne, der steuerpflichtig ist: 1 minus Teilfreistellung des Fonds
    private fun steuerpflichtFaktor(vp: ValuedPosition, typ: AssetType): Double =
        1.0 - Trading.teilfreistellung(vp.position.symbol, vp.position.name, typ)

    // Berechnet den steuerpflichtigen Gewinn bei Verkauf von `qty` Stueck einer Position zum aktuellen Stueckpreis `price`.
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

    // Bestimmt per Bisektion die maximale Stueckzahl (0..position.qty), deren steuerpflichtiger Gewinn
    // <= zielGewinnEur liegt (und > 0). Funktioniert exakt fuer FIFO, LIFO, HIFO und DURCHSCHNITT.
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

        // Bei FIFO/LIFO/HIFO kann die Gewinnfunktion nicht streng monoton sein, wenn einzelne Posten im Minus liegen.
        // Wir tasten zuerst in 64 Schritten den hoechsten Punkt <= zielGewinnEur ab und verfeinern danach per Bisektion.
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

    // Aktien nur in ganzen Stuecken: abrunden (mit kleiner Toleranz gegen die Rundung der Bisektion) und nachrechnen, dass der Gewinn
    // noch ins Ziel passt; sonst ein Stueck weniger.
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
        // Positionen im Plus: Aktien zuerst (nur sie koennen den Aktientopf nutzen), danach die uebrigen; je Gruppe der groesste Gewinn zuerst
        class Kandidat(val vp: ValuedPosition, val typ: AssetType, val istAktie: Boolean, val stVoll: Double)
        val kandidaten = ArrayList<Kandidat>()

        for (vp in aktiv) {
            val typ = assetTyp(vp)
            // Devisen und Krypto folgen eigenen Spekulationsfristen, nicht dem normalen Abgeltungsteuer-Topf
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

        // Die Toepfe werden der Reihe nach verbraucht: Aktientopf (nur Aktien), allgemeiner Topf, Freibetrag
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
            // Verbrauch: erst Aktientopf (nur Aktien), dann allgemeiner Topf, dann Freibetrag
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
