package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.WatchMeta
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import app.tryfolio.data.Watchliste

// Several named watchlists (since 0.76). The first list is in the account under ersteListe (the old storage place
// of the single watchlist), all others under weitereListen. Account.watchlist is the union of all lists.
object Watchlisten {

    const val MAX_NAME = 30

    private fun validated(a: Account, i: Int): Boolean = i in 0 until 1 + a.weitereListen.size

    // List i with new symbols.
    fun setValueOf(a: Account, i: Int, symbole: List<String>): Account = when {
        !validated(a, i) -> a
        i == 0 -> a.copy(ersteListe = symbole)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(symbole = symbole) else l })
    }

    // List i with new weights (percent per symbol); empty deletes them.
    fun setWeights(a: Account, i: Int, gewichte: Map<String, Double>): Account = when {
        !validated(a, i) -> a
        i == 0 -> a.copy(ersteListeGewichte = gewichte)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(gewichte = gewichte) else l })
    }

    // Weights for the symbols of a list, normalised to 100 percent. Only symbols of the list with weight above zero count,
    // without such a weight the map stays empty (equally weighted).
    fun normalizeWeights(symbole: List<String>, gewichte: Map<String, Double>): Map<String, Double> {
        val ok = symbole.distinct().filter { s -> gewichte[s]?.let { it > 0.0 && it.isFinite() } == true }
        val summe = ok.sumOf { gewichte.getValue(it) }
        if (ok.isEmpty() || !(summe > 0.0)) return emptyMap()
        return ok.associateWith { gewichte.getValue(it) / summe * 100.0 }
    }

    // Shares (sum 1) of all symbols of the list, empty = equally weighted. A security without weight (added later)
    // counts with the mean of the others.
    fun sharesOf(symbole: List<String>, gewichte: Map<String, Double>): Map<String, Double> {
        val liste = symbole.distinct()
        val n = normalizeWeights(liste, gewichte)
        if (n.isEmpty()) return emptyMap()
        val mittel = n.values.average()
        val roh = liste.associateWith { n[it] ?: mittel }
        val summe = roh.values.sum()
        return roh.mapValues { it.value / summe }
    }

    // Amount per symbol for the analysis as a portfolio: total n times jeWert, distributed by weight, equal without weights.
    fun amountsOf(symbole: List<String>, gewichte: Map<String, Double>, jeWert: Double = 1000.0): Map<String, Double> {
        val liste = symbole.distinct()
        if (liste.isEmpty()) return emptyMap()
        val a = sharesOf(liste, gewichte)
        return if (a.isEmpty()) liste.associateWith { jeWert } else a.mapValues { it.value * jeWert * liste.size }
    }

    // Positions of another person (symbol, value or share) as a list with weights in percent: only positions with symbol
    // and value above zero, duplicate symbols combined, largest first, at most hoechstens, sum 100.
    fun weightsFromPositions(positionen: List<Pair<String?, Double>>, hoechstens: Int = 20): List<Pair<String, Double>> {
        val summen = LinkedHashMap<String, Double>()
        positionen.forEach { (s, w) ->
            val sym = s?.trim().orEmpty()
            if (sym.isNotEmpty() && w > 0.0 && w.isFinite()) summen[sym] = (summen[sym] ?: 0.0) + w
        }
        val oben = summen.entries.sortedByDescending { it.value }.take(hoechstens.coerceAtLeast(1))
        val gesamt = oben.sumOf { it.value }
        if (oben.isEmpty() || !(gesamt > 0.0)) return emptyList()
        return oben.map { it.key to it.value / gesamt * 100.0 }
    }

    // Indices of the lists on which the symbol is.
    fun listsContaining(a: Account, symbol: String): Set<Int> =
        a.watchlisten.mapIndexedNotNull { i, l -> if (symbol in l.symbole || l.hebel.any { it.id == symbol }) i else null }.toSet()

    // New empty list at the end; without a name none.
    fun createNew(a: Account, name: String): Account {
        val n = name.trim().take(MAX_NAME)
        if (n.isEmpty()) return a
        return a.copy(weitereListen = a.weitereListen + Watchliste(n, id = newDeviceId()))
    }

    // Fixed ID of a list: stays the same when renaming, moving and deleting other lists
    fun newDeviceId(): String = Trading.newId("wl", System.currentTimeMillis())

    // Every list without an ID gets one; without a missing ID the account stays as it is
    fun assignIds(a: Account): Account {
        if (a.watchlisten.all { it.id.isNotBlank() }) return a
        return a.copy(
            ersteListeId = a.ersteListeId.ifBlank { newDeviceId() },
            weitereListen = a.weitereListen.map { if (it.id.isBlank()) it.copy(id = newDeviceId()) else it },
        )
    }

    fun renameEntry(a: Account, i: Int, name: String): Account {
        val n = name.trim().take(MAX_NAME)
        if (n.isEmpty() || !validated(a, i)) return a
        return if (i == 0) a.copy(ersteListeName = n)
        else a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(name = n) else l })
    }

    // The last list always stays. If the first is deleted, the next moves into its place.
    fun deleteItem(a: Account, i: Int): Account {
        if (a.weitereListen.isEmpty() || !validated(a, i)) return a
        if (i == 0) {
            val n = a.weitereListen.first()
            return a.copy(ersteListe = n.symbole, ersteListeName = n.name, ersteListeGewichte = n.gewichte, ersteListeHebel = n.hebel, ersteListeId = n.id, weitereListen = a.weitereListen.drop(1))
        }
        return a.copy(weitereListen = a.weitereListen.filterIndexed { k, _ -> k != i - 1 })
    }

    // The symbol is afterwards on exactly the lists from wahl. Reference price as with simple adding.
    fun pickFrom(a: Account, symbol: String, price: Double, now: Long, wahl: Set<Int>): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            val drin = symbol in r.watchlisten[i].symbole
            if (i in wahl && !drin) r = Trading.watch(r, symbol, price, now, i)
            else if (i !in wahl && drin) r = Trading.unwatch(r, symbol, i)
        }
        return r
    }

    // Merge two states: first lists united, further lists of the same name united, the rest added.
    fun mergeAccounts(alt: Account, neu: Account): Account {
        val weitere = alt.weitereListen.toMutableList()
        neu.weitereListen.forEach { n ->
            val k = weitere.indexOfFirst { it.name.equals(n.name, ignoreCase = true) }
            if (k < 0) weitere += n
            else weitere[k] = weitere[k].copy(
                symbole = (weitere[k].symbole + n.symbole).distinct(),
                hebel = (weitere[k].hebel + n.hebel).distinctBy { it.id },
                gewichte = weitere[k].gewichte + n.gewichte.filterKeys { it !in weitere[k].gewichte },
            )
        }
        return alt.copy(
            ersteListe = (alt.ersteListe + neu.ersteListe).distinct(),
            ersteListeGewichte = alt.ersteListeGewichte + neu.ersteListeGewichte.filterKeys { it !in alt.ersteListeGewichte },
            ersteListeName = alt.ersteListeName.ifBlank { neu.ersteListeName },
            ersteListeHebel = (alt.ersteListeHebel + neu.ersteListeHebel).distinctBy { it.id },
            ersteListeId = alt.ersteListeId.ifBlank { neu.ersteListeId },
            weitereListen = weitere,
        )
    }

    // ------------------------------------------------------------ Leveraged products (0.84)
    // Calls, puts and knock-outs can be watched. Factor certificates cannot: their price depends on the path (daily state), and
    // that is only rolled forward for products in the portfolio.
    fun isWatchable(d: Derivative): Boolean = !d.kind.isFactor

    private fun setListLeverage(a: Account, i: Int, hebel: List<Derivative>): Account = when {
        !validated(a, i) -> a
        i == 0 -> a.copy(ersteListeHebel = hebel)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(hebel = hebel) else l })
    }

    fun isDerivativeWatched(a: Account, id: String): Boolean = a.watchlisten.any { l -> l.hebel.any { it.id == id } }

    fun findLeverageProduct(a: Account, id: String): Derivative? = a.watchlisten.firstNotNullOfOrNull { l -> l.hebel.firstOrNull { it.id == id } }

    // Put on list liste. The reference price (price of the product in euros) is in watchMeta as for stocks, under the ID.
    fun addLeverageProduct(a: Account, d: Derivative, preis: Double, now: Long, liste: Int = 0): Account {
        if (!isWatchable(d)) return a
        val l = liste.coerceIn(0, a.weitereListen.size)
        val ziel = a.watchlisten[l].hebel
        if (ziel.any { it.id == d.id }) return a
        val alt = a.watchMeta[d.id]
        val meta = if (isDerivativeWatched(a, d.id)) a.watchMeta else if (preis > 0) {
            a.watchMeta + (d.id to WatchMeta(now, preis, firstAddedAt = alt?.ersterZeitpunkt ?: now, firstPrice = alt?.ersterKurs ?: preis))
        } else a.watchMeta
        // A product that already stands as knocked out on another list keeps this state
        val stand = findLeverageProduct(a, d.id) ?: d
        return setListLeverage(a, l, ziel + stand).copy(watchMeta = meta)
    }

    // Remove from list liste or, without one given, from all lists. The entry in watchMeta stays as for stocks.
    fun removeLeverageProduct(a: Account, id: String, liste: Int? = null): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            if (liste != null && liste != i) continue
            r = setListLeverage(r, i, r.watchlisten[i].hebel.filter { it.id != id })
        }
        return r
    }

    // The product is afterwards on exactly the lists from wahl.
    fun chooseDerivativeLists(a: Account, d: Derivative, preis: Double, now: Long, wahl: Set<Int>): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            val drin = r.watchlisten[i].hebel.any { it.id == d.id }
            if (i in wahl && !drin) r = addLeverageProduct(r, d, preis, now, i)
            else if (i !in wahl && drin) r = removeLeverageProduct(r, d.id, i)
        }
        return r
    }

    // Knock-out of watched products: if the current price of the underlying touches the threshold, the product stays knocked out
    // (with residual value), even if the price recovers. Returns the same account if nothing changes. Daily extremes
    // do not count here, only the last fresh price.
    fun maintainLeverageProducts(a: Account, quotes: Map<String, app.tryfolio.data.Quote>, now: Long): Account {
        fun createNew(d: Derivative): Derivative {
            if (!d.kind.isKnockout || d.isKnockedOut) return d
            val q = quotes[d.underlying]?.takeIf { Trading.isQuoteFresh(it, now) } ?: return d
            return if (Pricing.isKnockedOut(d, q.price, q.fx)) d.copy(knockedOutAt = now, restwert = Pricing.residualValue(d, q.price, q.fx)) else d
        }
        var geaendert = false
        val l0 = a.ersteListeHebel.map { d -> createNew(d).also { if (it !== d) geaendert = true } }
        val weitere = a.weitereListen.map { l ->
            val h = l.hebel.map { d -> createNew(d).also { if (it !== d) geaendert = true } }
            if (h == l.hebel) l else l.copy(hebel = h)
        }
        return if (!geaendert) a else a.copy(ersteListeHebel = l0, weitereListen = weitere)
    }

    // Stock split of the underlying: strike, threshold and ratio move along, as for products in the portfolio. Only applies
    // if the product was watched before the split. Returns the same account if nothing is affected.
    fun splitLeverageProducts(a: Account, symbol: String, r: Double, splitTag: Long): Account {
        fun createNew(d: Derivative): Derivative =
            if (d.underlying != symbol || (a.watchMeta[d.id]?.addedAt ?: Long.MAX_VALUE) >= splitTag) d
            else d.copy(strike = d.strike / r, barrier = d.barrier / r, ratio = d.ratio / r)
        var geaendert = false
        val l0 = a.ersteListeHebel.map { d -> createNew(d).also { if (it != d) geaendert = true } }
        val weitere = a.weitereListen.map { l ->
            val h = l.hebel.map { d -> createNew(d).also { if (it != d) geaendert = true } }
            if (h == l.hebel) l else l.copy(hebel = h)
        }
        return if (!geaendert) a else a.copy(ersteListeHebel = l0, weitereListen = weitere)
    }

    // Price of a watched product like a security price: price in euros, previous-day price from the previous-day price of the underlying.
    // Knocked out: residual value without daily change. Null without a price of the underlying.
    fun leverageQuote(d: Derivative, quotes: Map<String, app.tryfolio.data.Quote>, now: Long, rate: Double, name: String): app.tryfolio.data.Quote? {
        val u = quotes[d.underlying]
        val spot = u?.price ?: 0.0
        if (!d.isKnockedOut && !(spot > 0.0 && spot.isFinite())) return null
        val preis = Trading.priceOf(d.id, d.underlying, d, quotes, now, rate)
        if (!(preis > 0.0)) return null
        val vor = if (d.isKnockedOut || u == null || !(u.prevClose > 0.0)) 0.0 else Pricing.price(d, u.prevClose, now, u.fx, rate)
        return app.tryfolio.data.Quote(symbol = d.id, name = name, price = preis, prevClose = vor, updatedAt = u?.updatedAt ?: 0L)
    }

    // Expired warrant; it stays on the list for another VERFALL_SITZUNGEN trading days (with a note) and is then removed.
    fun isLeverageExpired(d: Derivative, now: Long): Boolean = d.kind.isOption && d.expiry in 1..now

    const val VERFALL_SITZUNGEN = 3

    // Trading days (Monday to Friday) after the expiry day up to and including today, in the exchange's time
    fun sessionsSinceExpiry(expiry: Long, now: Long): Int {
        val zone = app.tryfolio.engine.MarketHours.zone
        val von = java.time.Instant.ofEpochMilli(expiry).atZone(zone).toLocalDate()
        val bis = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        var n = 0
        var t = von.plusDays(1)
        while (!t.isAfter(bis)) {
            if (t.dayOfWeek != java.time.DayOfWeek.SATURDAY && t.dayOfWeek != java.time.DayOfWeek.SUNDAY) n++
            t = t.plusDays(1)
        }
        return n
    }

    // How many trading days the expired warrant still stays on the list; null if it has not expired
    fun sessionsUntilRemoval(d: Derivative, now: Long): Int? =
        if (!isLeverageExpired(d, now)) null else (VERFALL_SITZUNGEN - sessionsSinceExpiry(d.expiry, now)).coerceAtLeast(0)

    // Removes expired warrants whose grace period is over from all lists. Returns the same account if there is nothing to do.
    fun removeExpired(a: Account, now: Long): Account {
        val weg = a.hebelAlle.filter { sessionsUntilRemoval(it, now) == 0 }.map { it.id }.distinct()
        return weg.fold(a) { acc, id -> removeLeverageProduct(acc, id) }
    }
}
