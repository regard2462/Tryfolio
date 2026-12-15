package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// [0.90] Verkaufserloes, realisierter Gewinn, Einzahlungen, Auszahlungen und Dividenden in der Anzeigewaehrung mit dem Wechselkurs
// des jeweiligen Tages. Die App bucht in Euro; Steuer und FIFO bleiben in Euro. Nur die Anzeige in einer Fremdwaehrung rechnet so:
//   realisierter Gewinn = Erloes mal Kurs am Verkaufstag minus Kaufwert mal Kurs am Kauftag, je verkauftem Posten.
// Alle Kurse kommen aus KaufTagKurs.kursFuerKauf (eine Zuordnung zum Handelstag). Fehlt Datum oder Verlauf, gilt der Kurs von heute.
//
// Alle Werte hier sind Euro-Aequivalente zum Kurs von heute: Anzeigewert geteilt durch den heutigen Kurs. Die Oberflaeche formatiert
// sie wie bisher mit Fmt.money, das mit dem Kurs von heute zurueckrechnet. So bleiben alle Anzeigewege unveraendert.
object VerkaufTagKurs {

    // Ein Verkauf: Erloes und Kaufwert der verkauften Posten (Euro-Aequivalente zum Kurs von heute).
    data class Verkauf(val erloes: Double, val kosten: Double) {
        val realisiert: Double get() = erloes - kosten
    }

    // Einzahlungen, uebernommene Bestaende und Auszahlungen als Euro-Aequivalente zum Kurs von heute.
    data class Zahlungen(val eingezahlt: Double, val uebernommen: Double, val ausgezahlt: Double)

    // Buchungen des Kontos; die Oberflaeche setzt sie (immer der aktuelle Stand). Ohne Quelle gilt der Kurs von heute.
    @Volatile var quelle: () -> List<Transaction> = { emptyList() }

    private class Zwischen(val liste: List<Transaction>, val waehrung: String, val heute: Double, val stand: Int, val karte: Map<String, Verkauf>)
    @Volatile private var zwischen: Zwischen? = null

    private fun tol(v: Double) = maxOf(0.02, kotlin.math.abs(v) * 1e-4)

    // Die Verkaeufe der Buchungsliste. Die Posten werden aus den Kaeufen nachgespielt (Reihenfolge der Zeit, Splits, die
    // Kostenbasis-Methode, die zu den gebuchten Kosten passt). Passt kein Verlauf zu den gebuchten Kosten (Buchungen gekuerzt,
    // Zusammenfuehrung), hat der Verkauf keinen Eintrag und zaehlt mit dem Kurs von heute.
    fun rechnen(txs: List<Transaction>, waehrung: String, heute: Double): Map<String, Verkauf> {
        if (waehrung == "EUR" || waehrung.isEmpty() || !heute.isFinite() || heute <= 0.0 || !KaufTagKurs.hat(waehrung)) return emptyMap()
        val aus = HashMap<String, Verkauf>()
        val bestand = HashMap<String, List<Lot>>()
        for (t in txs.sortedBy { it.ts }) {
            if (t.derivative != null) continue
            val k = t.posKey
            when {
                t.type == TxType.BUY && t.qty > 0.0 && t.price > 0.0 && t.qty.isFinite() && t.price.isFinite() ->
                    bestand[k] = (bestand[k].orEmpty() + Lot(t.qty, t.price, t.ts)).sortedBy { it.ts }
                t.type == TxType.SPLIT && t.extra > 0.0 && t.extra.isFinite() ->
                    bestand[k] = Posten.split(bestand[k].orEmpty(), t.extra, t.ts)
                t.type == TxType.SELL && t.qty > 0.0 && t.price > 0.0 && t.qty.isFinite() && t.price.isFinite() -> {
                    val lots = bestand[k].orEmpty()
                    val erloes = t.qty * t.price
                    val gebucht = erloes - t.realized
                    var treffer: Posten.Abgang? = null
                    for (m in KostenbasisMethode.entries) {
                        val ab = Posten.abgang(lots, t.qty, m)
                        if (kotlin.math.abs(ab.kosten - gebucht) <= tol(gebucht)) { treffer = ab; break }
                    }
                    val ab = treffer ?: Posten.abgang(lots, t.qty, KostenbasisMethode.FIFO)
                    bestand[k] = ab.rest
                    if (treffer != null) aus[t.id] = verkauf(t.ts, erloes, treffer.teile, waehrung, heute)
                }
            }
        }
        return aus
    }

    // Erloes mit dem Kurs vom Verkaufstag, Kaufwert je Posten mit dem Kurs von dessen Kauftag; Ergebnis als Euro-Aequivalent.
    fun verkauf(ts: Long, erloes: Double, teile: List<Lot>, waehrung: String, heute: Double): Verkauf {
        val e = erloes * KaufTagKurs.kursFuerKauf(waehrung, ts, heute)
        val c = teile.sumOf { it.qty * it.price * KaufTagKurs.kursFuerKauf(waehrung, it.ts, heute) }
        return Verkauf(e / heute, c / heute)
    }

    // Vorschau eines Verkaufs jetzt (noch nicht gebucht): Posten laut Kostenbasis, Erloes mit dem Kurs von heute. Null, wenn die
    // Posten nicht zu den Kosten passen oder die Anzeige in Euro steht.
    fun vorschau(teile: List<Lot>, erloes: Double, kosten: Double, ts: Long): Verkauf? {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR" || !KaufTagKurs.hat(w) || !heute.isFinite() || heute <= 0.0) return null
        if (teile.isEmpty() || kotlin.math.abs(teile.sumOf { it.qty * it.price } - kosten) > tol(kosten)) return null
        return verkauf(ts, erloes, teile, w, heute)
    }

    // Vorschau eines Verkaufs der Position jetzt: Posten laut Kostenbasis-Methode, Buchung tx aus Trading.sell.
    fun vorschau(pos: app.tryfolio.data.Position, tx: Transaction, methode: KostenbasisMethode): Verkauf? {
        val erloes = tx.qty * tx.price
        val ab = Posten.abgang(Posten.von(pos), tx.qty, methode)
        return vorschau(ab.teile, erloes, erloes - tx.realized, tx.ts)
    }

    private fun karte(): Map<String, Verkauf> {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR") return emptyMap()
        val liste = quelle()
        val z = zwischen
        val stand = KaufTagKurs.stand
        if (z != null && z.liste === liste && z.waehrung == w && z.heute == heute && z.stand == stand) return z.karte
        val k = rechnen(liste, w, heute)
        zwischen = Zwischen(liste, w, heute, stand, k)
        return k
    }

    // Realisierter Gewinn einer Buchung (Euro-Aequivalent zum Kurs von heute); ohne Eintrag der gebuchte Wert.
    fun realisiert(tx: Transaction): Double = karte()[tx.id]?.realisiert ?: tx.realized

    // Verkaufserloes (Stueck mal Preis) wie realisiert; ohne Eintrag der Euro-Wert.
    fun erloes(tx: Transaction): Double = karte()[tx.id]?.erloes ?: (tx.qty * tx.price)

    // Kaufwert der verkauften Posten; ohne Eintrag Erloes minus Gewinn, wie in der Buchung.
    fun kosten(tx: Transaction): Double? = karte()[tx.id]?.kosten

    // Unterschied zum gebuchten Euro-Ergebnis (Waehrungseffekt), fuer die Steuer-Uebersicht.
    fun effekt(tx: Transaction): Double = realisiert(tx) - tx.realized

    // Faktor eines Buchungstags: Kurs am Tag ts durch Kurs von heute. Ein Euro-Betrag mal dieser Faktor ist das Euro-Aequivalent zum
    // Kurs von heute, das Fmt.money mit dem Kurs von heute zurueckrechnet, so dass die Anzeige den Betrag mal Kurs vom Buchungstag zeigt.
    // 1 in der Euro-Anzeige, ohne Verlauf oder ohne Datum. Alle Anzeigen gebuchter Betraege nehmen diesen einen Faktor.
    fun faktorAm(ts: Long): Double {
        val (w, heute) = KaufTagKurs.anzeige()
        return faktorAm(w, heute, ts)
    }

    fun faktorAm(waehrung: String, heute: Double, ts: Long): Double {
        if (waehrung == "EUR" || !KaufTagKurs.hat(waehrung) || !heute.isFinite() || heute <= 0.0) return 1.0
        return (KaufTagKurs.kursFuerKauf(waehrung, ts, heute) / heute).takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    }

    // Dividende: Faktor, mit dem der Euro-Betrag zum Kurs vom Gutschrifttag statt von heute angezeigt wird.
    fun dividendenFaktor(tx: Transaction): Double = faktorAm(tx.ts)

    // Gebuchter Euro-Betrag einer Buchung als Euro-Aequivalent zum Kurs vom Buchungstag.
    fun betrag(tx: Transaction, euro: Double): Double = euro * faktorAm(tx.ts)

    // Einzahlungen und Auszahlungen mit dem Kurs vom Buchungstag. Was nicht in den Buchungen steht (gekuerzt, Zusammenfuehrung,
    // Import ohne Buchungen), zaehlt mit dem Kurs von heute. Passen die Buchungen nicht zu den Summen, gilt alles mit heute.
    fun zahlungen(txs: List<Transaction>, eingezahlt: Double, uebernommen: Double, ausgezahlt: Double, waehrung: String, heute: Double): Zahlungen {
        val euro = Zahlungen(eingezahlt, uebernommen, ausgezahlt)
        if (waehrung == "EUR" || !KaufTagKurs.hat(waehrung) || !heute.isFinite() || heute <= 0.0) return euro
        fun f(ts: Long) = KaufTagKurs.kursFuerKauf(waehrung, ts, heute) / heute
        var dBuch = 0.0; var dEq = 0.0
        var uBuch = 0.0; var uEq = 0.0
        var aBuch = 0.0; var aEq = 0.0
        for (t in txs) {
            when {
                t.type == TxType.DEPOSIT && t.amount > 0.0 -> { dBuch += t.amount; dEq += t.amount * f(t.ts) }
                t.type == TxType.WITHDRAWAL && t.amount < 0.0 -> { aBuch -= t.amount; aEq -= t.amount * f(t.ts) }
                t.type == TxType.BUY && t.tag == "TRANSFER_IN" && t.qty > 0.0 && t.price > 0.0 -> { val c = t.qty * t.price; uBuch += c; uEq += c * f(t.ts) }
            }
        }
        fun teil(gesamt: Double, buch: Double, eq: Double): Double =
            if (!eq.isFinite() || buch > gesamt + tol(gesamt)) gesamt else eq + (gesamt - buch).coerceAtLeast(0.0)
        return Zahlungen(teil(eingezahlt, dBuch, dEq), teil(uebernommen, uBuch, uEq), teil(ausgezahlt, aBuch, aEq))
    }

    private class ZwZahlen(val liste: List<Transaction>, val d: Double, val u: Double, val a: Double, val w: String, val heute: Double, val stand: Int, val z: Zahlungen)
    @Volatile private var zwZahlen: ZwZahlen? = null

    // Wie zahlungen, mit der Anzeigewaehrung von KaufTagKurs; zwischengespeichert fuer dieselbe Liste und denselben Stand.
    fun zahlungen(txs: List<Transaction>, eingezahlt: Double, uebernommen: Double, ausgezahlt: Double): Zahlungen {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR") return Zahlungen(eingezahlt, uebernommen, ausgezahlt)
        val s = KaufTagKurs.stand
        val c = zwZahlen
        if (c != null && c.liste === txs && c.d == eingezahlt && c.u == uebernommen && c.a == ausgezahlt && c.w == w && c.heute == heute && c.stand == s) return c.z
        val z = zahlungen(txs, eingezahlt, uebernommen, ausgezahlt, w, heute)
        zwZahlen = ZwZahlen(txs, eingezahlt, uebernommen, ausgezahlt, w, heute, s, z)
        return z
    }

    fun zahlungen(konto: Account): Zahlungen = zahlungen(konto.transactions, konto.deposited, konto.transferredIn, konto.withdrawn)

    // Gewinne des Jahres in der Steuer-Uebersicht: gebuchter Euro-Stand der Gewinnzeile, die nur Gewinne summiert (Verluste gehen
    // in den Verlusttopf), und je Verkauf der Unterschied zwischen dem Gewinn in der Anzeigewaehrung (Kurs des Verkaufstags minus
    // Kurs der Kauftage) und dem gebuchten. Ein Verkauf mit Gewinn in Euro und Verlust in Dollar zaehlt in Dollar nicht mit, und
    // umgekehrt. filter waehlt die Verkaeufe, die die Zeile zaehlt (Deutschland: Aktien, andere Laender: alle Verkaeufe).
    fun gewinneAnzeige(gebucht: Double, txs: List<Transaction>, filter: (Transaction) -> Boolean): Double =
        gebucht + txs.filter { it.type == TxType.SELL && it.derivative == null && filter(it) }
            .sumOf { maxOf(realisiert(it), 0.0) - maxOf(it.realized, 0.0) }

    // Verlusttopf in der Anzeigewaehrung: gebuchter Euro-Stand, dazu je Verkauf des Jahres der Unterschied zwischen dem Ergebnis in der
    // Anzeigewaehrung und dem gebuchten. Die Verkaeufe laufen in Zeitfolge durch denselben Topf wie in Tax: ein Verlust fuellt ihn, ein
    // Gewinn leert ihn bis null. Der Anfangsstand (Vortrag aus frueheren Jahren) folgt aus dem gebuchten Stand. In Euro gleich.
    fun topfAnzeige(gebucht: Double, txs: List<Transaction>, filter: (Transaction) -> Boolean): Double {
        val s = txs.filter { it.type == TxType.SELL && it.derivative == null && filter(it) }.sortedBy { it.ts }
        if (s.isEmpty() || s.all { realisiert(it) == it.realized }) return gebucht
        fun lauf(p0: Double, w: (Transaction) -> Double): Double {
            var p = p0
            for (t in s) { val v = w(t); p = if (v < 0.0) p - v else p - minOf(p, v) }
            return p
        }
        val p0 = maxOf(0.0, gebucht - lauf(0.0) { it.realized })
        return maxOf(0.0, gebucht + lauf(p0) { realisiert(it) } - lauf(p0) { it.realized })
    }

    // Deutschland: Topf der Aktien (Aktienverkaeufe des Jahres) und der uebrigen Verkaeufe.
    fun aktientopfAnzeige(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        topfAnzeige(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) == app.tryfolio.data.AssetType.STOCK }

    fun sonstigertopfAnzeige(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        topfAnzeige(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) != app.tryfolio.data.AssetType.STOCK }

    // Deutschland: nur Aktien des Jahres.
    fun aktiengewinneAnzeige(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        gewinneAnzeige(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) == app.tryfolio.data.AssetType.STOCK }

    // Ertraege des Jahres (Dividenden, Zinsen): gebuchter Stand mal der mit dem Brutto gewichtete mittlere Faktor der Gutschrifttage.
    fun ertraegeAnzeige(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double {
        var brutto = 0.0; var gewichtet = 0.0
        for (t in txs) {
            if ((t.type != TxType.DIVIDEND && t.type != TxType.INTEREST) || !imJahr(t.ts)) continue
            val b = t.amount + t.tax
            if (b <= 0.0 || !b.isFinite()) continue
            brutto += b; gewichtet += b * faktorAm(t.ts)
        }
        return if (brutto > 0.0) gebucht * (gewichtet / brutto) else gebucht
    }

    // Einbehaltene Steuern der Buchungen des Jahres, jede mit dem Kurs ihres Tages.
    fun steuernAnzeige(txs: List<Transaction>, imJahr: (Long) -> Boolean): Double = txs.filter { imJahr(it.ts) }.sumOf { it.tax * faktorAm(it.ts) }
}
