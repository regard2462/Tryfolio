package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.max

// Einnahmen, Ausgaben und Investments eines Zeitraums als Baum, den die Oberflaeche Stufe fuer Stufe aufklappt.
object Statistics {

    // Knoten im Baum: Kennung fuer die Beschriftung, Betrag, Kinder. symbol fuehrt zur Wertpapierseite.
    data class Node(
        val id: String,
        val amount: Double,
        val children: List<Node> = emptyList(),
        val symbol: String = "",
        val name: String = "",
        val count: Int = 0,
    )

    sealed class Period {
        data class Month(val ym: YearMonth) : Period()
        data class Year(val year: Int) : Period()
        object All : Period()
    }

    fun inPeriod(ts: Long, p: Period, zone: ZoneId = ZoneId.systemDefault()): Boolean = when (p) {
        is Period.All -> true
        is Period.Year -> Instant.ofEpochMilli(ts).atZone(zone).year == p.year
        is Period.Month -> YearMonth.from(Instant.ofEpochMilli(ts).atZone(zone)) == p.ym
    }

    // Vorheriger Zeitraum gleicher Laenge, fuer den Vergleich.
    fun previous(p: Period): Period? = when (p) {
        is Period.All -> null
        is Period.Year -> Period.Year(p.year - 1)
        is Period.Month -> Period.Month(p.ym.minusMonths(1))
    }

    // Verfuegbare Monate: vom ersten Buchungsmonat bis heute, hoechstens 24.
    fun months(transactions: List<Transaction>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<YearMonth> {
        val current = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
        val first = transactions.minOfOrNull { it.ts }?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) } ?: current
        val out = mutableListOf<YearMonth>()
        var m = current
        while (m >= first && out.size < 24) { out += m; m = m.minusMonths(1) }
        return out.reversed()
    }

    // INCOME: SALES je Wertpapier, DEPOSITS, EARNINGS (DIVIDENDS und INTEREST), REFUNDS
    // EXPENSES: FEES, TAXES, WITHDRAWALS
    // INVESTMENTS: PURCHASES und PLANS je Wertpapier
    fun tree(transactions: List<Transaction>, period: Period, zone: ZoneId = ZoneId.systemDefault()): Node {
        // [0.90] In einer Fremdwaehrung zaehlt jede Buchung mit dem Kurs ihres Tages (VerkaufTagKurs.faktorAm); Euro-Anzeige unveraendert.
        val txs = transactions.filter { inPeriod(it.ts, period, zone) }.map { t ->
            val k = VerkaufTagKurs.faktorAm(t.ts)
            if (k == 1.0) t else t.copy(amount = t.amount * k, tax = t.tax * k)
        }

        fun bySecurity(id: String, list: List<Transaction>, amountOf: (Transaction) -> Double): Node {
            val groups = list.groupBy { it.symbol.ifBlank { it.title } }
            val children = groups.map { (sym, l) ->
                Node("SEC:$sym", l.sumOf(amountOf), symbol = l.first().symbol, name = l.first().title, count = l.size)
            }.filter { it.amount > 0 }.sortedByDescending { it.amount }
            return Node(id, children.sumOf { it.amount }, children, count = list.size)
        }

        val sales = bySecurity("SALES", txs.filter { it.type == TxType.SELL }) { it.amount + it.tax }
        val deposits = txs.filter { it.type == TxType.DEPOSIT }.let { Node("DEPOSITS", it.sumOf { t -> t.amount }, count = it.size) }
        val dividends = bySecurity("DIVIDENDS", txs.filter { it.type == TxType.DIVIDEND }) { it.amount + it.tax }
        val interest = txs.filter { it.type == TxType.INTEREST }.let { Node("INTEREST", it.sumOf { t -> t.amount + t.tax }, count = it.size) }
        val earnings = Node("EARNINGS", dividends.amount + interest.amount, listOf(dividends, interest).filter { it.amount > 0 }, count = dividends.count + interest.count)
        // Rueckzahlungen vor Steuern wie die Verkaeufe; die Steuer steht unter TAXES (eine Erstattung kuerzt sie dort).
        val refunds = bySecurity("REFUNDS", txs.filter { (it.type == TxType.KNOCKOUT || it.type == TxType.EXPIRY) && it.amount + it.tax > 0 }) { it.amount + it.tax }
        // Steuer: gezahlte Steuer unter den Ausgaben, Erstattungen unter den Einnahmen; so bleibt kein Posten negativ
        val taxRefunds = Node("TAX_REFUNDS", txs.sumOf { max(0.0, -it.tax) }, count = txs.count { it.tax < 0 })
        val income = Node("INCOME", sales.amount + deposits.amount + earnings.amount + refunds.amount + taxRefunds.amount,
            listOf(sales, deposits, earnings, refunds, taxRefunds).filter { it.amount > 0 })

        val fees = txs.filter { it.type == TxType.FEE }.let { Node("FEES", -it.sumOf { t -> t.amount }, count = it.size) }
        val taxes = Node("TAXES", txs.sumOf { max(0.0, it.tax) }, count = txs.count { it.tax > 0 })
        val withdrawals = txs.filter { it.type == TxType.WITHDRAWAL }.let { Node("WITHDRAWALS", -it.sumOf { t -> t.amount }, count = it.size) }
        val expenses = Node("EXPENSES", fees.amount + taxes.amount + withdrawals.amount, listOf(fees, taxes, withdrawals).filter { it.amount > 0 })

        // Uebernommene Positionen sind kein Geldfluss und zaehlen hier nicht mit. Rueckkauf und Ausgleich verkaufter
        // Optionen bei Verfall zaehlen wie Kaeufe, vor Steuern (eine Erstattung steht unter den Einnahmen).
        val buys = txs.filter { it.type == TxType.BUY && it.tag != "TRANSFER_IN" } +
            txs.filter { it.type == TxType.EXPIRY && it.verkaufteOption && it.amount + it.tax < 0 }
        val plans = bySecurity("PLANS", buys.filter { it.via == "PLAN" || it.subtitle.startsWith("Sparplan") }) { -(it.amount + it.tax) }
        val purchases = bySecurity("PURCHASES", buys.filter { !(it.via == "PLAN" || it.subtitle.startsWith("Sparplan")) }) { -(it.amount + it.tax) }
        val investments = Node("INVESTMENTS", purchases.amount + plans.amount, listOf(purchases, plans).filter { it.amount > 0 })

        return Node("ROOT", income.amount + expenses.amount + investments.amount, listOf(income, expenses, investments).filter { it.amount > 0 })
    }

    fun net(root: Node): Double =
        (root.children.firstOrNull { it.id == "INCOME" }?.amount ?: 0.0) -
            (root.children.firstOrNull { it.id == "EXPENSES" }?.amount ?: 0.0) -
            (root.children.firstOrNull { it.id == "INVESTMENTS" }?.amount ?: 0.0)

    // Sparquote in Prozent der Einnahmen.
    fun investRate(root: Node): Double {
        val income = root.children.firstOrNull { it.id == "INCOME" }?.amount ?: 0.0
        val inv = root.children.firstOrNull { it.id == "INVESTMENTS" }?.amount ?: 0.0
        return if (income > 0) inv / income * 100.0 else 0.0
    }

    fun find(root: Node, id: String): Node? {
        if (root.id == id) return root
        for (c in root.children) find(c, id)?.let { return it }
        return null
    }

    // Kreispackung: die groesste Blase in die Mitte, die uebrigen auf einer Spirale an die erste freie Stelle.
    // Die Flaeche ist proportional zum Betrag, mit Mindestradius fuer die Beschriftung.
    // Ergebnis in Einheiten, die der Aufrufer auf seine Flaeche skaliert.
    data class Bubble(val node: Node, val x: Double, val y: Double, val r: Double)

    // reihenfolge: Kennungen der vorigen Packung (in deren Platzierungsfolge). Bekannte Kennungen werden zuerst und in
    // dieser Folge gelegt, neue danach nach Betrag. So bleibt die Lage beim Zeitraumwechsel aehnlich und die
    // Kreise gleiten kurz statt zu springen. Ohne Angabe gilt: groesste Blase in die Mitte.
    fun pack(nodes: List<Node>, minR: Double = 0.22, maxR: Double = 1.0, reihenfolge: List<String> = emptyList()): List<Bubble> {
        val nachBetrag = nodes.filter { it.amount > 0 }.sortedByDescending { it.amount }
        if (nachBetrag.isEmpty()) return emptyList()
        val maxAmount = nachBetrag.first().amount
        val rang = reihenfolge.withIndex().associate { (i, id) -> id to i }
        val sorted = if (rang.isEmpty()) nachBetrag else nachBetrag.sortedBy { rang[it.id] ?: Int.MAX_VALUE }
        val radii = sorted.map { n -> (Math.sqrt(n.amount / maxAmount) * maxR).coerceAtLeast(minR) }
        val placed = mutableListOf<Bubble>()
        placed += Bubble(sorted[0], 0.0, 0.0, radii[0])
        for (i in 1 until sorted.size) {
            val r = radii[i]
            var best: Bubble? = null
            var angle = 0.0
            var dist = 0.0
            while (best == null && dist < 20) {
                val x = Math.cos(angle) * dist
                val y = Math.sin(angle) * dist
                val free = placed.all { b -> Math.hypot(b.x - x, b.y - y) >= b.r + r + 0.03 }
                if (free) best = Bubble(sorted[i], x, y, r)
                angle += 0.25
                dist += 0.012
            }
            placed += best ?: Bubble(sorted[i], dist, 0.0, r)
        }
        // Schwerpunkt in den Ursprung
        val cx = placed.sumOf { it.x } / placed.size
        val cy = placed.sumOf { it.y } / placed.size
        return placed.map { it.copy(x = it.x - cx, y = it.y - cy) }
    }

    // Zeitraumwechsel per Wischen: richtung +1 = naechster, -1 = vorheriger Zeitraum. An den Raendern bleibt der Index.
    // Seit 0.84 sind mehrere Schritte moeglich (langer Wisch), der Index bleibt zwischen erstem und letztem Zeitraum.
    fun wechsel(index: Int, richtung: Int, anzahl: Int): Int =
        if (anzahl <= 0) 0 else (index + richtung).coerceIn(0, anzahl - 1)

    // Stand der Wischgeste: gezeigter Zeitraum und Rest des Versatzes (zwischen -1 und 1).
    data class Zug(val index: Int, val versatz: Double)

    // Wischen ueber mehrere Zeitraeume (0.84): Erreicht der Versatz 1 (oder -1), rueckt der Zeitraum mitten in der
    // Geste um einen weiter und der Rest des Versatzes bleibt. Am ersten und letzten Zeitraum bleibt der Versatz in
    // Richtung Rand bei null.
    fun ziehen(index: Int, versatz: Double, anzahl: Int): Zug {
        if (anzahl <= 0) return Zug(0, 0.0)
        var i = index.coerceIn(0, anzahl - 1)
        var v = versatz
        while (v >= 1.0 && i < anzahl - 1) { i++; v -= 1.0 }
        while (v <= -1.0 && i > 0) { i--; v += 1.0 }
        if (v > 0 && i >= anzahl - 1) v = 0.0
        if (v < 0 && i <= 0) v = 0.0
        return Zug(i, v)
    }

    // Beim Loslassen: Zahl der Zeitraeume, die mit Strecke und Schwung noch dazukommen (positiv = vorwaerts), so
    // dass die Bewegung am naechsten Zeitraum einrastet. Ab 0,3 des naechsten Wegs zaehlt er mit, am Rand wird gekappt.
    fun wischSchritte(versatz: Double, tempo: Double, index: Int, anzahl: Int): Int {
        if (anzahl <= 0) return 0
        val p = versatz + tempo * 0.12
        val a = Math.abs(p)
        val ganz = Math.floor(a).toInt()
        val n = ganz + if (a - ganz >= 0.3) 1 else 0
        val s = if (p >= 0) n else -n
        return wechsel(index, s, anzahl) - index
    }

    // Umschlieszendes Rechteck einer Packung in Packungseinheiten
    data class Huelle(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
        val breite: Double get() = (maxX - minX).coerceAtLeast(0.1)
        val hoehe: Double get() = (maxY - minY).coerceAtLeast(0.1)
        val mitteX: Double get() = (minX + maxX) / 2
        val mitteY: Double get() = (minY + maxY) / 2
    }

    fun huelle(b: List<Bubble>): Huelle? =
        if (b.isEmpty()) null else Huelle(b.minOf { it.x - it.r }, b.maxOf { it.x + it.r }, b.minOf { it.y - it.r }, b.maxOf { it.y + it.r })

    fun mische(a: Huelle, b: Huelle, t: Double) = Huelle(
        a.minX + (b.minX - a.minX) * t, a.maxX + (b.maxX - a.maxX) * t,
        a.minY + (b.minY - a.minY) * t, a.maxY + (b.maxY - a.maxY) * t,
    )

    // Zuordnung alter und neuer Kreise ueber die Kennung: von und nach gesetzt = gleitet, nur nach = waechst aus 0,
    // nur von = schrumpft auf 0 und faellt weg. Neue und bleibende stehen vor den wegfallenden.
    data class Uebergang(val id: String, val von: Bubble?, val nach: Bubble?) {
        // Zustand bei Fortschritt t (0 = alt, 1 = neu); Radius nie negativ, auch wenn eine Feder ueberschwingt
        fun bei(t: Double): Bubble {
            val a = von; val b = nach
            return when {
                a != null && b != null -> Bubble(b.node, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, (a.r + (b.r - a.r) * t).coerceAtLeast(0.0))
                b != null -> Bubble(b.node, b.x, b.y, (b.r * t).coerceAtLeast(0.0))
                else -> Bubble(a!!.node, a.x, a.y, (a.r * (1 - t)).coerceAtLeast(0.0))
            }
        }
    }

    // Zwischenstand beim Wischen (0.81): basis ist der Kreis im gezeigten Zeitraum, ziel der gleiche Kreis im
    // Nachbarzeitraum, s der Anteil der Wischstrecke (0 bis 1). Beide da: Lage und Radius gehen ineinander ueber.
    // Nur ziel: waechst aus null. Nur basis: schrumpft auf null. Keiner von beiden: null.
    fun versetzt(basis: Bubble?, ziel: Bubble?, s: Double): Bubble? {
        val k = s.coerceIn(0.0, 1.0)
        return when {
            basis != null && ziel != null ->
                Bubble(ziel.node, basis.x + (ziel.x - basis.x) * k, basis.y + (ziel.y - basis.y) * k, (basis.r + (ziel.r - basis.r) * k).coerceAtLeast(0.0))
            ziel != null -> Bubble(ziel.node, ziel.x, ziel.y, ziel.r * k)
            basis != null -> Bubble(basis.node, basis.x, basis.y, basis.r * (1 - k))
            else -> null
        }
    }

    // Versatz der Wischgeste als Anteil der Breite: positiv = Richtung naechster Zeitraum, negativ = vorheriger.
    // Ohne Nachbar auf dieser Seite bleibt der Versatz bei null.
    fun begrenzt(versatz: Double, hatVorigen: Boolean, hatNaechsten: Boolean): Double = when {
        versatz > 0 -> if (hatNaechsten) versatz.coerceAtMost(1.0) else 0.0
        versatz < 0 -> if (hatVorigen) versatz.coerceAtLeast(-1.0) else 0.0
        else -> 0.0
    }

    // Wohin die Bewegung beim Loslassen laeuft: +1 naechster, -1 vorheriger Zeitraum, 0 zurueck. Wie bei einem Pager
    // zaehlt Strecke plus ein Stueck Schwung (tempo in Breiten pro Sekunde, positiv = Richtung naechster); ab einem
    // Drittel des Wegs wird gewechselt.
    fun wischZiel(versatz: Double, tempo: Double, hatVorigen: Boolean, hatNaechsten: Boolean): Int {
        val projiziert = versatz + tempo * 0.12
        return when {
            projiziert >= 0.3 && hatNaechsten -> 1
            projiziert <= -0.3 && hatVorigen -> -1
            else -> 0
        }
    }

    fun uebergang(alt: List<Bubble>, neu: List<Bubble>): List<Uebergang> {
        val altNachId = alt.associateBy { it.node.id }
        val neuIds = neu.mapTo(HashSet()) { it.node.id }
        return neu.map { Uebergang(it.node.id, altNachId[it.node.id], it) } +
            alt.filter { it.node.id !in neuIds }.map { Uebergang(it.node.id, it, null) }
    }
}

