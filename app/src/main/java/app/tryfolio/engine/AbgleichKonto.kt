package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Wette

// Abgleich zweier Staende desselben Depots von verschiedenen Geraeten (0.88). Baut auf Zusammenfuehren auf und faengt ab, was dort fuer
// den Abgleich falsch waere:
// - Zwei getrennt eingerichtete Depots haben je eine eigene Eroeffnungsbuchung, Zusammenfuehren wuerde beide Guthaben addieren.
//   Ein unberuehrtes Depot (nur Eroeffnungsbuchung, nichts gekauft) uebernimmt deshalb den Stand des anderen Geraets; haben beide
//   eigene Buchungen und keine gemeinsame, bleibt es bei einem Konflikt (kein Zusammenfuehren, null).
// - Ein Stand ohne eigene Buchungen oder mit nur bekannten Buchungen bringt nur Listen mit (Merkliste, Alarme, Notizen), nie Geld.
// - Was jedes Geraet selbst bucht, hat je Geraet eine andere Kennung: Zinsen eines Monats, Sparplan-Kaeufe eines Tages und die
//   monatliche Einzahlung, ebenso das Ende einer Wette, Knock-out und Verfall eines Produkts, ein Aktiensplit und eine Order, die beide
//   Geraete ausgefuehrt haben. Solche Buchungen gelten nach Art, Monat bzw. Tag (bei Sparplan-Kaeufen mit Papier und Betrag in Cent) nur einmal.
// - Einzahlplan, aufgelaufene Zinsen, Wetten und Steuertoepfe folgen den uebernommenen Buchungen, sonst bucht dieses Geraet sie noch einmal.
// - Eine Order, die ein Geraet ausgefuehrt hat, bleibt auf dem anderen nicht offen; ein Sparplan uebernimmt den Stand mit dem
//   spaeteren letzten Lauf.
// Geloeschtes verschwindet beim Abgleich nicht (Vereinigung): eine gestrichene Merkliste oder ein geloeschtes Depot kehrt zurueck.
object AbgleichKonto {

    // Nur die Eroeffnungsbuchung, nichts gekauft, keine Orders, CFDs oder Wetten.
    fun unberuehrt(a: Account): Boolean =
        a.positions.isEmpty() && a.orders.isEmpty() && a.cfds.isEmpty() && a.wetten.isEmpty() &&
            a.transactions.all { it.tag == "OPENING" }

    private const val TAG_MS = 86_400_000L

    private fun monat(ts: Long): Long {
        val d = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneOffset.UTC)
        return d.year * 12L + d.monthValue
    }

    // Buchungen, die jedes Geraet selbst erzeugt: Art, Monat bzw. Tag und Wert. null: gewoehnliche Buchung (nur die Kennung zaehlt).
    private fun selbstGebucht(t: Transaction): String? = when {
        t.type == TxType.INTEREST -> "zins|" + monat(t.ts)
        t.via == "PLAN" && t.type == TxType.DEPOSIT -> "einz|" + monat(t.ts)
        // Mit dem Betrag in Cent: zwei Sparplaene auf dasselbe Papier am selben Tag mit verschiedenen Betraegen sind zwei Buchungen.
        // Der Tag steht zuletzt (schonGebucht prueft die Nachbartage).
        t.via == "PLAN" && t.type == TxType.BUY -> "plan|" + t.symbol + "|" + Math.round(kotlin.math.abs(t.amount) * 100.0) + "|" + (t.ts / TAG_MS)
        // Eine Wette endet einmal (verkauft, gewonnen, verloren, aufgeloest), ein Produkt ebenso
        t.type == TxType.BET && t.tag != "BET_BUY" && t.key.isNotBlank() -> "wette|" + t.key
        t.type == TxType.KNOCKOUT || t.type == TxType.EXPIRY -> "ende|" + t.posKey
        t.type == TxType.SPLIT -> "split|" + t.symbol + "|" + (t.ts / TAG_MS)
        else -> null
    }

    // Wie selbstGebucht, bei Sparplan-Kaeufen auch der Nachbartag (Zeitzonen)
    private fun schonGebucht(t: Transaction, bekannt: Set<String>): Boolean {
        val k = selbstGebucht(t) ?: return false
        if (k in bekannt) return true
        if (k.startsWith("plan|")) {
            val tag = k.substringAfterLast('|').toLong()
            val kopf = k.substringBeforeLast('|')
            return "$kopf|${tag - 1}" in bekannt || "$kopf|${tag + 1}" in bekannt
        }
        return false
    }

    // Die Buchungen des anderen Geraets ohne die, die hier schon (nach Kennung oder als selbst gebuchte) stehen.
    private fun fremdeBuchungen(alt: Account, neu: Account): List<Transaction> {
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val bekannt = alt.transactions.mapNotNull { selbstGebucht(it) }.toHashSet()
        // Am Rand der Begrenzung fehlen aelteste Buchungen: Was aelter als die aelteste hier bekannte ist, wurde dort gekuerzt, nicht neu gebucht
        val grenze = if (alt.transactions.size >= Trading.MAX_BUCHUNGEN) alt.transactions.minOf { it.ts } else Long.MIN_VALUE
        // Dieselbe Order auf beiden Geraeten ausgefuehrt: die Buchungen des anderen (Kauf oder Verkauf samt Gebuehr) zaehlen nicht dazu
        val hierAusgefuehrt = alt.orders.filter { it.status == OrderStatus.FILLED }.mapTo(HashSet()) { it.id }
        val doppelt = neu.orders.filter { it.status == OrderStatus.FILLED && it.id in hierAusgefuehrt }
        fun ausDoppelterOrder(t: Transaction) = doppelt.any { o ->
            t.ts == o.executedAt && (t.via == Trading.VIA_ORDER && t.posKey == o.key || t.type == TxType.FEE && t.note == o.symbol)
        }
        val aus = ArrayList<Transaction>()
        for (t in neu.transactions) {
            if (t.id in ids) { aus += t; continue }
            if (t.ts < grenze) continue
            if (schonGebucht(t, bekannt) || ausDoppelterOrder(t)) continue
            aus += t
        }
        return aus
    }

    // Stand von neu in das Depot alt einarbeiten. null: nicht verbindbar (keine gemeinsame Buchung, beide mit eigenen Buchungen).
    // Das Ergebnis ist gleich alt, wenn neu nichts Neues bringt.
    fun abgleichen(alt: Account, neu: Account): Account? {
        if (alt == neu) return alt
        val gefiltert = neu.copy(transactions = fremdeBuchungen(alt, neu))
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val gemeinsam = gefiltert.transactions.any { it.id in ids }
        val fremdNeu = gefiltert.transactions.any { it.id !in ids }
        val ergebnis: Account = when {
            // Nichts von dem anderen Geraet gebucht (leer oder alles schon hier): nur Listen
            neu.transactions.isEmpty() || !fremdNeu -> nurListen(alt, gefiltert)
            // Hier noch nichts: Geld, Bestand und Buchungen kommen von dort, Listen von beiden
            alt.transactions.isEmpty() -> nurListen(neu, alt.copy(transactions = emptyList())).let { it.copy(transactions = neu.transactions) }
            gemeinsam -> Zusammenfuehren.konten(alt, gefiltert)
            unberuehrt(neu) -> nurListen(alt, gefiltert)
            unberuehrt(alt) -> nurListen(neu, alt)
            else -> return null
        }
        return abgestimmt(ergebnis, alt, neu)
    }

    // Listen (Merkliste, Alarme, Notizen, Plaene ...) beider, Geld, Bestand, Verlauf und Buchungen von geld.
    // Zusammenfuehren.konten behandelt einen Stand, dessen Buchungen alle bekannt sind, genau so; dafuer bekommt es eine bekannte Buchung.
    private fun nurListen(geld: Account, andere: Account): Account {
        val bekannt = geld.transactions.firstOrNull()
            ?: return geld.copy(alerts = geld.alerts + andere.alerts.filter { a -> geld.alerts.none { it.id == a.id } })
        return Zusammenfuehren.konten(geld, andere.copy(transactions = listOf(bekannt)))
    }

    // Orders und Plaene beider Staende abstimmen (Zusammenfuehren behaelt bei gleicher Kennung den hiesigen Eintrag)
    private fun abgestimmt(ergebnis: Account, alt: Account, neu: Account): Account {
        val alle = alt.orders + neu.orders
        // Der Stand einer Order, der weiter ist: ausgefuehrt, storniert oder abgelaufen geht vor offen
        val orders = ergebnis.orders.map { o ->
            if (o.status != OrderStatus.OPEN) o
            else alle.firstOrNull { it.id == o.id && it.status != OrderStatus.OPEN } ?: o
        }
        val plaene = ergebnis.plans.map { p -> spaeter(p, neu.plans.firstOrNull { it.id == p.id }, alt.plans.firstOrNull { it.id == p.id }) }
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val fremd = neu.transactions.mapTo(HashSet()) { it.id }.let { von -> ergebnis.transactions.filter { it.id !in ids && it.id in von } }
        // Der Einzahlplan, der weiter ist: seine Monate stehen als Buchungen im Ergebnis
        val einzahlplan = listOfNotNull(ergebnis.einzahlplan, alt.einzahlplan, neu.einzahlplan).maxByOrNull { it.letzterMonat }
        // Zinsen, die das andere Geraet gutgeschrieben hat, sind hier nicht mehr offen
        val zinsenVonDort = fremd.any { it.type == TxType.INTEREST } && neu.lastInterestDay >= alt.lastInterestDay
        return ergebnis.copy(
            orders = orders, plans = plaene, einzahlplan = einzahlplan,
            wetten = ergebnis.wetten.map { w -> wette(w, alt, neu, fremd) },
            interestAccrued = if (zinsenVonDort) neu.interestAccrued else ergebnis.interestAccrued,
            lastInterestDay = if (zinsenVonDort) neu.lastInterestDay else ergebnis.lastInterestDay,
            tax = steuer(ergebnis, alt, neu, fremd),
        )
    }

    // Eine hier offene Wette: auf dem anderen Geraet beendet, gilt das Ende; dort aufgestockt, kommen die Anteile dazu
    private fun wette(w: Wette, alt: Account, neu: Account, fremd: List<Transaction>): Wette {
        if (!w.offen || alt.wetten.none { it.id == w.id }) return w
        val dort = neu.wetten.firstOrNull { it.id == w.id } ?: return w
        if (!dort.offen) return dort
        val dazu = fremd.filter { it.type == TxType.BET && it.tag == "BET_BUY" && it.key == "pm:" + w.id }
        val anteile = w.anteile + dazu.sumOf { it.qty }
        if (dazu.isEmpty() || anteile <= 0.0) return w
        return w.copy(anteile = anteile, einstand = (w.einsatz - dazu.sumOf { it.amount }) / anteile)
    }

    // Steuertoepfe lassen sich aus den Buchungen nicht genau nachrechnen. Hat nur ein Geraet versteuerte Buchungen, die das andere
    // nicht kennt, gilt sein Stand; bei beiden der des spaeteren Jahres, sonst der mit mehr solchen Buchungen.
    private fun steuer(ergebnis: Account, alt: Account, neu: Account, fremd: List<Transaction>): TaxState {
        fun versteuert(l: List<Transaction>) = l.count { it.realized != 0.0 || it.tax != 0.0 || it.type == TxType.DIVIDEND || it.type == TxType.INTEREST }
        val dort = versteuert(fremd)
        if (dort == 0) return ergebnis.tax
        val ids = neu.transactions.mapTo(HashSet()) { it.id }
        val hier = versteuert(alt.transactions.filter { it.id !in ids })
        return when {
            hier == 0 -> if (neu.tax.year >= alt.tax.year) neu.tax else alt.tax
            neu.tax.year != alt.tax.year -> if (neu.tax.year > alt.tax.year) neu.tax else alt.tax
            else -> if (dort > hier) neu.tax else alt.tax
        }
    }

    private fun spaeter(p: SavingsPlan, a: SavingsPlan?, b: SavingsPlan?): SavingsPlan =
        listOfNotNull(p, a, b).maxByOrNull { it.lastRun } ?: p
}
