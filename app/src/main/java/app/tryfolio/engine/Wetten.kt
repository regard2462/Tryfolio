package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Wette

// Practice bets on prediction markets. Bought at the ask price of the chosen side, sold at the
// bid price, settled at 1 euro per share for the right side (for partial payouts such as 50/50 with the
// payout amount). No fees, no tax; the bets count towards total wealth, not towards the portfolio.
// Repeated purchases of the same side of a market flow into one bet with an averaged cost basis.
object Wetten {
    const val MINDESTEINSATZ = 1.0

    enum class Fehler { BETRAG, KURS, GUTHABEN, UNBEKANNT, GESCHLOSSEN, KAUF_NETZ, MARKT_ZU }

    // Ask price for a purchase from the freshly fetched market: only if it is reachable and open, otherwise the error.
    // An old price from the list never counts, because a market that has since been resolved would otherwise be bought at its last
    // price and paid out immediately.
    fun quoteForPurchase(frisch: app.tryfolio.market.Prognose.Markt?, seite: Int): Pair<Double?, Fehler?> {
        if (frisch == null) return Pair(null, Fehler.KAUF_NETZ)
        if (!frisch.offen) return Pair(null, Fehler.MARKT_ZU)
        val kurs = frisch.seiten.getOrNull(seite)?.kauf ?: return Pair(null, Fehler.KURS)
        return Pair(kurs, null)
    }

    data class Ergebnis(val account: Account, val fehler: Fehler? = null, val wette: Wette? = null) {
        val ok: Boolean get() = fehler == null
    }

    // Shares for a stake at the price (per share, 0 to 1).
    fun sharesOf(betrag: Double, kurs: Double): Double = if (kurs > 0) betrag / kurs else 0.0

    // Buy: vorlage describes market and side (shares and cost basis are set here), betrag in euros,
    // kurs the ask price of the side.
    fun kaufen(account: Account, vorlage: Wette, betrag: Double, kurs: Double, jetzt: Long, txId: String): Ergebnis {
        if (!betrag.isFinite() || betrag < MINDESTEINSATZ) return Ergebnis(account, Fehler.BETRAG)
        if (!kurs.isFinite() || kurs <= 0.0 || kurs >= 1.0) return Ergebnis(account, Fehler.KURS)
        if (betrag > account.frei + 1e-9) return Ergebnis(account, Fehler.GUTHABEN)
        val neu = sharesOf(betrag, kurs)
        val vorhanden = account.wetten.firstOrNull { it.offen && it.quelle == vorlage.quelle && it.markt == vorlage.markt && it.seite == vorlage.seite }
        val wette = if (vorhanden != null) {
            val anteile = vorhanden.anteile + neu
            vorhanden.copy(anteile = anteile, einstand = (vorhanden.einsatz + betrag) / anteile, kurs = kurs, kursAm = jetzt)
        } else {
            vorlage.copy(anteile = neu, einstand = kurs, kurs = kurs, kursAm = jetzt, eroeffnet = jetzt, status = Wette.OFFEN)
        }
        val tx = Transaction(
            id = txId, ts = jetzt, type = TxType.BET, title = wette.titel, subtitle = "${wette.frage}  ${wette.seitenName}",
            amount = -betrag, qty = neu, price = kurs, key = "pm:${wette.id}", tag = "BET_BUY",
        )
        val wetten = if (vorhanden != null) account.wetten.map { if (it.id == vorhanden.id) wette else it } else account.wetten + wette
        return Ergebnis(account.copy(cash = account.cash - betrag, wetten = wetten, transactions = account.transactions + tx), wette = wette)
    }

    // Sell before resolution at the bid price kurs; all shares.
    fun verkaufen(account: Account, id: String, kurs: Double, jetzt: Long, txId: String): Ergebnis {
        val w = account.wetten.firstOrNull { it.id == id } ?: return Ergebnis(account, Fehler.UNBEKANNT)
        if (!w.offen) return Ergebnis(account, Fehler.GESCHLOSSEN)
        if (!kurs.isFinite() || kurs < 0.0 || kurs > 1.0) return Ergebnis(account, Fehler.KURS)
        val erloes = w.anteile * kurs
        val fertig = w.copy(status = Wette.VERKAUFT, kurs = kurs, kursAm = jetzt, geschlossen = jetzt, erloes = erloes)
        val tx = Transaction(
            id = txId, ts = jetzt, type = TxType.BET, title = w.titel, subtitle = "${w.frage}  ${w.seitenName}",
            amount = erloes, qty = w.anteile, price = kurs, key = "pm:${w.id}", tag = "BET_SELL", realized = erloes - w.einsatz,
        )
        return Ergebnis(
            account.copy(cash = account.cash + erloes, wetten = account.wetten.map { if (it.id == id) fertig else it }, transactions = account.transactions + tx),
            wette = fertig,
        )
    }

    // Resolve: auszahlungJeAnteil is what one share of the side bet on receives (1 = won, 0 = lost,
    // in between for a partial payout).
    fun resolveUrl(account: Account, id: String, auszahlungJeAnteil: Double, jetzt: Long, txId: String): Ergebnis {
        val w = account.wetten.firstOrNull { it.id == id } ?: return Ergebnis(account, Fehler.UNBEKANNT)
        if (!w.offen) return Ergebnis(account, Fehler.GESCHLOSSEN)
        val je = auszahlungJeAnteil.coerceIn(0.0, 1.0)
        val erloes = w.anteile * je
        val status = when {
            je >= 0.999 -> Wette.GEWONNEN
            je <= 0.001 -> Wette.VERLOREN
            else -> Wette.AUFGELOEST
        }
        val fertig = w.copy(status = status, kurs = je, kursAm = jetzt, geschlossen = jetzt, erloes = erloes)
        val tx = Transaction(
            id = txId, ts = jetzt, type = TxType.BET, title = w.titel, subtitle = "${w.frage}  ${w.seitenName}",
            amount = erloes, qty = w.anteile, price = je, key = "pm:${w.id}",
            tag = when (status) { Wette.GEWONNEN -> "BET_WIN"; Wette.VERLOREN -> "BET_LOSS"; else -> "BET_SETTLE" },
            realized = erloes - w.einsatz,
        )
        return Ergebnis(
            account.copy(cash = account.cash + erloes, wetten = account.wetten.map { if (it.id == id) fertig else it }, transactions = account.transactions + tx),
            wette = fertig,
        )
    }

    // Overview

    // Header of „Meine Wetten“: open bets at the current price, closed ones with proceeds or payout. gesamt
    // is the same result as at the end of the history.
    data class Uebersicht(
        val offen: Int,
        val einsatz: Double,
        val wert: Double,
        val abgeschlossen: Int,
        val ergebnisAbgeschlossen: Double,
    ) {
        val ergebnisOffen: Double get() = wert - einsatz
        val gesamt: Double get() = ergebnisOffen + ergebnisAbgeschlossen
    }

    // kurse the current prices of the open bets; if one is missing, the last known one applies.
    fun overviewOf(wetten: List<Wette>, kurse: Map<String, Double>): Uebersicht {
        val offen = wetten.filter { it.offen }
        val zu = wetten.filter { !it.offen }
        return Uebersicht(
            offen = offen.size,
            einsatz = offen.sumOf { it.einsatz },
            wert = offen.sumOf { it.anteile * (kurse[it.id] ?: it.kurs) },
            abgeschlossen = zu.size,
            ergebnisAbgeschlossen = zu.sumOf { it.erloes - it.einsatz },
        )
    }

    // History

    // Booking of a bet for marks in the history: purchase or closing (sale, win, loss, resolution).
    data class Buchung(val t: Long, val id: String, val tag: String, val betrag: Double, val titel: String, val seite: String) {
        val kauf: Boolean get() = tag == "BET_BUY"
    }

    // Subtitle of a bet booking into its parts (question, side): new ones separated by two spaces, bookings from older
    // versions by space, middle dot, space
    private val UNTERTITEL_TRENNER = Regex("  | \u00B7 ")
    fun subtitleParts(untertitel: String): List<String> = untertitel.split(UNTERTITEL_TRENNER)

    fun betBookings(transaktionen: List<Transaction>): List<Buchung> =
        transaktionen.filter { it.type == TxType.BET && it.key.startsWith("pm:") }.sortedBy { it.ts }
            .map { Buchung(it.ts, it.key.removePrefix("pm:"), it.tag, it.amount, it.title, subtitleParts(it.subtitle).last()) }

    // Result of all bets over time in euros: money staked and paid out up to the point in time plus the
    // value of the shares held at the price at that time. kurse per bet the price history of the side bet on (0 to 1);
    // if it is missing, the purchase price applies until then. aktuell the prices of now for the last point. Starts with the
    // first purchase; at most maxPunkte points (booking times are always kept).
    fun historyOf(
        transaktionen: List<Transaction>,
        kurse: Map<String, List<Pair<Long, Double>>>,
        aktuell: Map<String, Double>,
        jetzt: Long,
        maxPunkte: Int = 400,
    ): List<Pair<Long, Double>> {
        val tx = transaktionen.filter { it.type == TxType.BET && it.key.startsWith("pm:") }.sortedBy { it.ts }
        if (tx.isEmpty()) return emptyList()
        val start = tx.first().ts
        val buchungsZeiten = tx.map { it.ts }.toSortedSet()
        val kursZeiten = kurse.values.flatMap { l -> l.map { it.first } }.filter { it in (start + 1) until jetzt }.toSortedSet()
        // Thin out evenly over time; bookings and the last point stay
        val raster = if (kursZeiten.size + buchungsZeiten.size <= maxPunkte) kursZeiten.toList() else {
            val schritt = (jetzt - start).toDouble() / (maxPunkte - buchungsZeiten.size).coerceAtLeast(10)
            val aus = ArrayList<Long>()
            var naechste = start.toDouble()
            for (t in kursZeiten) if (t >= naechste) { aus += t; naechste = t + schritt }
            aus
        }
        val zeiten = (buchungsZeiten + raster + jetzt).toSortedSet().toList()
        val anteile = HashMap<String, Double>()
        val kaufkurs = HashMap<String, Double>()
        val verlaeufe = kurse.mapValues { (_, l) -> l.sortedBy { it.first } }
        var geld = 0.0
        var i = 0
        val aus = ArrayList<Pair<Long, Double>>(zeiten.size)
        fun priceOnDay(id: String, t: Long): Double {
            if (t >= jetzt) aktuell[id]?.let { return it }
            val l = verlaeufe[id]
            if (!l.isNullOrEmpty()) {
                var lo = 0
                var hi = l.size - 1
                if (l[0].first <= t) {
                    while (lo < hi) { val m = (lo + hi + 1) / 2; if (l[m].first <= t) lo = m else hi = m - 1 }
                    return l[lo].second
                }
            }
            return kaufkurs[id] ?: 0.0
        }
        for (t in zeiten) {
            while (i < tx.size && tx[i].ts <= t) {
                val b = tx[i++]
                val id = b.key.removePrefix("pm:")
                geld += b.amount
                if (b.tag == "BET_BUY") {
                    anteile[id] = (anteile[id] ?: 0.0) + b.qty
                    kaufkurs[id] = b.price
                } else {
                    anteile[id] = 0.0
                }
            }
            val wert = anteile.entries.sumOf { (id, n) -> if (n <= 0) 0.0 else n * priceOnDay(id, t) }
            aus += t to geld + wert
        }
        return aus
    }

    // Take over the last known prices (for saving), without a booking.
    fun setBetPrices(account: Account, kurse: Map<String, Double>, jetzt: Long): Account {
        if (kurse.isEmpty()) return account
        return account.copy(wetten = account.wetten.map { w -> kurse[w.id]?.takeIf { w.offen }?.let { w.copy(kurs = it, kursAm = jetzt) } ?: w })
    }
}
