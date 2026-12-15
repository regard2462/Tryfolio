package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// Abgleich zweier Staende desselben Depots von verschiedenen Geraeten (0.88). Baut auf Zusammenfuehren auf und faengt ab, was dort fuer
// den Abgleich falsch waere:
// - Zwei getrennt eingerichtete Depots haben je eine eigene Eroeffnungsbuchung, Zusammenfuehren wuerde beide Guthaben addieren.
//   Ein unberuehrtes Depot (nur Eroeffnungsbuchung, nichts gekauft) uebernimmt deshalb den Stand des anderen Geraets; haben beide
//   eigene Buchungen und keine gemeinsame, bleibt es bei einem Konflikt (kein Zusammenfuehren, null).
// - Ein Stand ohne eigene Buchungen oder mit nur bekannten Buchungen bringt nur Listen mit (Merkliste, Alarme, Notizen), nie Geld.
// - Was jedes Geraet selbst bucht, hat je Geraet eine andere Kennung: Zinsen eines Monats, Sparplan-Kaeufe eines Tages und die
//   monatliche Einzahlung. Solche Buchungen gelten nach Art, Monat bzw. Tag (bei Sparplan-Kaeufen mit Papier und Betrag in Cent) nur einmal.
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
        val aus = ArrayList<Transaction>()
        for (t in neu.transactions) {
            if (t.id in ids) { aus += t; continue }
            if (t.ts < grenze) continue
            if (schonGebucht(t, bekannt)) continue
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
        return ergebnis.copy(orders = orders, plans = plaene)
    }

    private fun spaeter(p: SavingsPlan, a: SavingsPlan?, b: SavingsPlan?): SavingsPlan =
        listOfNotNull(p, a, b).maxByOrNull { it.lastRun } ?: p
}
