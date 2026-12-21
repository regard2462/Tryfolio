package app.tryfolio.engine

import app.tryfolio.market.Investoren
import app.tryfolio.market.SecInsider
import java.time.LocalDate
import java.time.ZoneOffset

// Overview per group in copy trading (House of Representatives, Senate, government, investors, insiders): largest positions,
// most traded and securities below the entry price. All figures are estimates from the reported transactions:
// amount ranges count with their midpoint, investors with the reported holdings.
//
// Entry price: closing price on the day of the transaction, for several purchases by the same person the average of the prices,
// weighted by amount. If the source has the price itself (insiders, investors), that applies. Sales reduce the
// holding; after a complete sale the entry starts anew with the next purchase (see einstaende).
object CopyUebersicht {

    const val TAG = 86_400_000L

    // Selectable periods for most traded, in days.
    val ZEITRAEUME = listOf(30, 90, 365)

    // A purchase or sale. person is the key of the person (k:, n:, r:, o:, i: as for following), symbol the
    // ticker for Yahoo, betrag the midpoint of the range in dollars. preis: price per unit, if the source gives it.
    // gemeldet: day of the filing, in case the periods should run by it instead of by the transaction (investors).
    data class Geschaeft(
        val person: String,
        val name: String,
        val symbol: String,
        val kauf: Boolean,
        val datum: Long,
        val betrag: Double,
        val preis: Double? = null,
        val gemeldet: Long = 0L,
        // Holding before and after the transaction in units, if the source reports it (Form 4).
        val vor: Double? = null,
        val nach: Double? = null,
        // Documented cost basis per unit of a sale (exercise price of an option on the same day), if the source gives it.
        val einstand: Double? = null,
    ) {
        val stichtag: Long get() = if (gemeldet > 0) gemeldet else datum
    }

    // Reported holding of a person (value in dollars).
    data class Bestand(val person: String, val name: String, val symbol: String, val wert: Double)

    data class Halter(val person: String, val name: String, val wert: Double)

    // Reported call or put options on an underlying (from 13F holdings): type ("call" or "put"), total value in dollars, number of holders.
    data class OptionsBestand(val symbol: String, val art: String, val wert: Double, val personen: Int, val halter: List<Halter>)

    data class Position(
        val symbol: String,
        val wert: Double,
        val personen: Int,
        val halter: List<Halter>,
        val optionen: List<OptionsBestand> = emptyList(),
    )

    // Running total per person and stock: purchases add, sales subtract, never below zero (whoever sells shares
    // that were already in the portfolio before the data does not push later purchases into the negative).
    private fun holdingsByPerson(geschaefte: List<Geschaeft>): Map<Pair<String, String>, Pair<String, Double>> {
        val aus = HashMap<Pair<String, String>, Pair<String, Double>>()
        val sortiert = geschaefte.sortedWith(compareBy<Geschaeft> { it.datum }.thenByDescending { it.kauf })
        for (g in sortiert) {
            val k = g.person to g.symbol
            val alt = aus[k]?.second ?: 0.0
            val neu = if (g.kauf) alt + g.betrag else maxOf(0.0, alt - g.betrag)
            aus[k] = g.name to neu
        }
        return aus
    }

    // Largest positions of the group: per person the reported holding, otherwise the sum of purchases minus sales.
    // Sorted by total value; per stock the largest holders (at most haelter) and calls and puts as a subcategory.
    fun copyPositions(
        geschaefte: List<Geschaeft>,
        gemeldet: List<Bestand> = emptyList(),
        haelter: Int = 3,
        optionen: Map<String, List<OptionsBestand>> = emptyMap(),
    ): List<Position> {
        val wert = HashMap<Pair<String, String>, Pair<String, Double>>()
        for ((paar, eintrag) in holdingsByPerson(geschaefte)) if (eintrag.second > 0) wert[paar] = eintrag
        // Several reported entries of the same person and stock (e.g. several accounts) are bundled, the value from the
        // transactions is replaced by it, not added to it.
        val gebuendelt = LinkedHashMap<Pair<String, String>, Pair<String, Double>>()
        for (b in gemeldet) if (b.wert > 0) {
            val k = b.person to b.symbol
            gebuendelt[k] = b.name to ((gebuendelt[k]?.second ?: 0.0) + b.wert)
        }
        wert.putAll(gebuendelt)
        val nachSymbol = wert.entries.groupBy({ it.key.second }) { Halter(it.key.first, it.value.first, it.value.second) }
        val aus = ArrayList<Position>(nachSymbol.size + optionen.size)
        for ((s, l) in nachSymbol) {
            val sortiert = l.sortedByDescending { it.wert }
            aus += Position(s, l.sumOf { it.wert }, l.size, sortiert.take(haelter), optionen[s].orEmpty())
        }
        // Underlyings held only through calls or puts (without a share holding)
        for ((s, opts) in optionen) {
            if (s in nachSymbol || opts.isEmpty()) continue
            val personenZahl = opts.flatMap { it.halter }.map { it.person }.toSet().size.coerceAtLeast(opts.maxOf { it.personen })
            aus += Position(s, opts.sumOf { it.wert }, personenZahl, emptyList(), opts)
        }
        // Ranking by stock value; underlyings with options only (wert is the option value there, a different quantity) come after
        return aus.sortedWith(compareBy<Position> { it.halter.isEmpty() }.thenByDescending { it.wert })
    }

    data class Umsatz(
        val symbol: String,
        val kaeufe: Int,
        val verkaeufe: Int,
        val kaufVolumen: Double,
        val verkaufVolumen: Double,
        val personen: Int,
    ) {
        val anzahl: Int get() = kaeufe + verkaeufe
        val volumen: Double get() = kaufVolumen + verkaufVolumen
    }

    enum class Ordnung { ANZAHL, VOLUMEN }

    // Transactions of the last tage days per stock, purchases and sales separate.
    fun mostTraded(geschaefte: List<Geschaeft>, jetzt: Long, tage: Int, ordnung: Ordnung = Ordnung.ANZAHL): List<Umsatz> {
        val ab = jetzt - tage * TAG
        val l = geschaefte.filter { it.stichtag in ab..(jetzt + TAG) }.groupBy { it.symbol }.map { (s, g) ->
            val k = g.filter { it.kauf }
            val v = g.filterNot { it.kauf }
            Umsatz(s, k.size, v.size, k.sumOf { it.betrag }, v.sumOf { it.betrag }, g.map { it.person }.toSet().size)
        }
        return when (ordnung) {
            Ordnung.ANZAHL -> l.sortedWith(compareByDescending<Umsatz> { it.anzahl }.thenByDescending { it.volumen })
            Ordnung.VOLUMEN -> l.sortedWith(compareByDescending<Umsatz> { it.volumen }.thenByDescending { it.anzahl })
        }
    }

    // One person and one stock: weighted entry price, today's price and distance (-0,1 = 10 % below).
    data class Einstand(
        val person: String,
        val name: String,
        val symbol: String,
        val einstieg: Double,
        val aktuell: Double,
        val abstand: Double,
        val erstes: Long,
        val letztes: Long,
        val kaeufe: Int,
        val betrag: Double,
        // Sold share of what was bought since the last complete sale (0 to 1) and day of the last sale.
        val reduziert: Double = 0.0,
        val verkauftAm: Long = 0L,
        // Completely sold: einstieg is then the last entry price before the sale, betrag the purchase amount of the last
        // sold remainder, abstand today's price against this entry.
        val verkauft: Boolean = false,
        // Average sale price in today's share basis, if every sale filing states a price.
        val verkaufskurs: Double? = null,
        // At least one price could be checked neither against a closing price nor against split data (it applies as reported).
        val ungeprueft: Boolean = false,
    )

    // Held positions and the most recently completely sold ones (per person and stock the latest completed round).
    // ohneKauf: sales by persons without a prior purchase in the data (e.g. shares from grants), without entry price.
    data class Einstiege(val gehalten: List<Einstand>, val verkauft: List<Einstand>, val ohneKauf: List<Verkauf> = emptyList())

    // Sales by a person in a stock without a prior purchase: sum of the amounts, day of the last sale, average
    // sale price in today's share basis (only if every filing states a price), today's price against it (abstand),
    // and how far the reported holding fell from the first to the last sale (reduziert, 0 to 1; null
    // if the source does not report the holding at every sale).
    data class Verkauf(
        val person: String, val name: String, val symbol: String, val betrag: Double, val verkauftAm: Long, val verkaeufe: Int,
        val verkaufskurs: Double? = null, val aktuell: Double? = null, val abstand: Double? = null, val reduziert: Double? = null,
        // Reported holding after the last sale in today's share basis and the profit, if every sale has a documented
        // cost basis (exercise price); otherwise null.
        val restStueck: Double? = null, val gewinn: GeschaeftsBilanz.Gewinn? = null,
    )

    // Running holding of a person in a stock since the last complete sale.
    // betrag: purchase amount of the part still held; mitKurs: sum of amount times price; stueck: amount divided by price;
    // blind: purchases without price (count toward the holding, not toward the entry).
    private class Lauf(val name: String) {
        var betrag = 0.0
        var mitKurs = 0.0
        var stueck = 0.0
        var blind = 0.0
        var kaeufe = 0
        var erstes = 0L
        var letztes = 0L
        // All purchase amounts of the round, day of the last sale, sales with price (amount and units), sale without price
        var gekauft = 0.0
        var verkauftAm = 0L
        var vkBetrag = 0.0
        var vkStueck = 0.0
        var vkOhnePreis = false
        // Only for sales without a prior purchase: sum and number of sales, reported holding before the first and after the
        // last sale (today's share basis), sale without holding information
        var vkSumme = 0.0
        var vkAnzahl = 0
        var bestandVor: Double? = null
        var bestandNach: Double? = null
        var bestandFehlt = false
        // Sales with documented cost basis: units, sum of units times cost basis, sale without documentation
        var apStueck = 0.0
        var apSumme = 0.0
        var apFehlt = false
        // Purchases whose price could not be checked (no closing price, no split data): amount and amount times reported price.
        // They do not count toward the entry, but carry a line under "Kurs nicht vergleichbar" if the round otherwise has no entry.
        var rohBetrag = 0.0
        var rohMitKurs = 0.0

        val reduziert: Double get() = if (gekauft > 0) (1 - (betrag + blind) / gekauft).coerceIn(0.0, 1.0) else 0.0
        val verkaufskurs: Double? get() = if (!vkOhnePreis && vkStueck > 0) vkBetrag / vkStueck else null

        fun multiplyBy(f: Double) { betrag *= f; mitKurs *= f; stueck *= f; blind *= f }
    }

    // Outside this range (price of the filing divided by the adjusted closing price of the day) a price counts as unexplained.
    const val PREIS_MIN = 0.8
    const val PREIS_MAX = 1.25

    // Below this remainder a holding counts as completely sold (rounding of the reported unit counts).
    private const val REST = 1e-6

    // Per person and stock they still hold, the entry price. Transactions run in the order of the days (on the
    // same day purchases first): a purchase increases the holding, a sale reduces it proportionally, the entry of the rest
    // stays the same. Once everything is sold, the round ends: the stock then appears under sold (with the last
    // entry price), a later purchase starts anew, earlier purchases then no longer count. Sales without a prior purchase (holding from before the data) have no effect.
    // How much a sale takes away: with a price in the filing the unit count (amount divided by price) against the units
    // bought, without a price (amount ranges) the amount against the purchase amount of the rest.
    // kurs returns the closing price on the day (from Yahoo, converted to today's share basis); aktuell today's.
    // Purchases without price stay out of the entry. The price of a filing is in the unit of its day and
    // is converted to today's share basis with the splits afterwards (faktor: symbol, nach, bis).
    fun entryPrices(
        geschaefte: List<Geschaeft>, kurs: (String, Long) -> Double?, aktuell: (String) -> Double?,
        faktor: (String, Long, Long) -> Double = SplitFaktoren::factorBetween,
    ): List<Einstand> = entryPoints(geschaefte, kurs, aktuell, faktor).gehalten

    // Like einstaende, plus the completely sold positions. Partial sales are on the held position (reduziert).
    fun entryPoints(
        geschaefte: List<Geschaeft>, kurs: (String, Long) -> Double?, aktuell: (String) -> Double?,
        faktor: (String, Long, Long) -> Double = SplitFaktoren::factorBetween,
        verkaufAb: Long = 0L,
        splitBekannt: (String) -> Boolean = { true },
    ): Einstiege {
        val lauf = LinkedHashMap<Pair<String, String>, Lauf>()
        val zu = LinkedHashMap<Pair<String, String>, Lauf>()
        // Sales without a prior purchase (from verkaufAb). Per person and stock there is at most one entry in the end:
        // a later purchase supersedes this one, sales after a completed round count toward that round.
        val nur = LinkedHashMap<Pair<String, String>, Lauf>()
        for (g in geschaefte.sortedWith(compareBy<Geschaeft> { it.datum }.thenByDescending { it.kauf })) {
            if (g.betrag <= 0) continue
            val k = g.person to g.symbol
            val f = faktor(g.symbol, g.datum, Long.MAX_VALUE).takeIf { it > 0 && it.isFinite() } ?: 1.0
            // Reported price in today's share basis against the adjusted closing price of the day. If it deviates considerably despite
            // the known splits (split data missing or incomplete, e.g. after several reverse splits
            // or a ticker change), the closing price applies. The amount stays: it is real money, only the price is in
            // the old share basis; amount divided by closing price gives today's unit count. If the price cannot be checked
            // at all (no closing price and no split data), the transaction counts like one without a price.
            val roh = g.preis?.takeIf { it > 0 }?.let { it / f }
            val schluss = if (roh != null || g.kauf) kurs(g.symbol, g.datum)?.takeIf { it > 0 } else null
            val unerklaert = roh != null && schluss != null && (roh / schluss < PREIS_MIN || roh / schluss > PREIS_MAX)
            val preis = when {
                roh == null -> null
                unerklaert -> schluss
                schluss == null && !splitBekannt(g.symbol) -> null
                else -> roh
            }
            val ungeprueftHier = roh != null && preis == null
            val betrag = g.betrag
            if (g.kauf) {
                nur.remove(k)
                val l = lauf.getOrPut(k) { Lauf(g.name) }
                if (ungeprueftHier && roh != null) { l.rohBetrag += betrag; l.rohMitKurs += betrag * roh }
                val p = preis ?: schluss
                l.gekauft += betrag
                if (p == null) { l.blind += betrag; continue }
                if (l.kaeufe == 0) l.erstes = g.datum
                l.letztes = g.datum
                l.kaeufe++
                l.betrag += betrag
                l.mitKurs += betrag * p
                l.stueck += betrag / p
            } else {
                val l = lauf[k]
                if (l == null) {
                    val z = zu[k]
                    if (z != null) {
                        z.verkauftAm = g.datum
                        if (preis != null) { z.vkBetrag += betrag; z.vkStueck += betrag / preis } else z.vkOhnePreis = true
                    } else if (g.datum >= verkaufAb) {
                        val n = nur.getOrPut(k) { Lauf(g.name) }
                        n.verkauftAm = g.datum
                        n.vkSumme += betrag
                        n.vkAnzahl++
                        if (preis != null) { n.vkBetrag += betrag; n.vkStueck += betrag / preis } else n.vkOhnePreis = true
                        val ap = g.einstand?.takeIf { it > 0 }?.let { it / f }
                        if (preis != null && ap != null) { n.apStueck += betrag / preis; n.apSumme += betrag / preis * ap } else n.apFehlt = true
                        val vor = g.vor
                        val nach = g.nach
                        if (vor == null || nach == null || vor <= 0 || nach < 0) { n.bestandFehlt = true; n.bestandNach = null }
                        else { if (n.bestandVor == null) n.bestandVor = vor * f; n.bestandNach = nach * f }
                    }
                    continue
                }
                val anteil = if (preis != null && l.stueck > 0 && l.blind <= 0) betrag / preis / l.stueck else betrag / (l.betrag + l.blind)
                l.verkauftAm = g.datum
                if (preis != null) { l.vkBetrag += betrag; l.vkStueck += betrag / preis } else l.vkOhnePreis = true
                if (anteil >= 1 - REST) {
                    // Round ended: the state before the last sale stays as a sold position
                    lauf.remove(k)
                    zu[k] = l
                } else l.multiplyBy(1 - anteil)
            }
        }
        val heute = HashMap<String, Double?>()
        fun aus(k: Pair<String, String>, l: Lauf, verkauft: Boolean): Einstand? {
            // Without a checkable purchase but with reported prices: a cost basis with the reported price, marked as unchecked
            if ((l.kaeufe == 0 || l.betrag <= 0) && !verkauft && l.rohBetrag > 0) {
                val jetzt = heute.getOrPut(k.second) { aktuell(k.second) }?.takeIf { it > 0 } ?: return null
                val einstieg = l.rohMitKurs / l.rohBetrag
                return Einstand(
                    k.first, l.name, k.second, einstieg, jetzt, jetzt / einstieg - 1, l.erstes, l.letztes, 1, l.rohBetrag,
                    l.reduziert, l.verkauftAm, false, null, true,
                )
            }
            if (l.kaeufe == 0 || l.betrag <= 0) return null
            val jetzt = heute.getOrPut(k.second) { aktuell(k.second) }?.takeIf { it > 0 } ?: return null
            val einstieg = l.mitKurs / l.betrag
            return Einstand(
                k.first, l.name, k.second, einstieg, jetzt, jetzt / einstieg - 1, l.erstes, l.letztes, l.kaeufe, l.betrag,
                if (verkauft) 1.0 else l.reduziert, l.verkauftAm, verkauft, l.verkaufskurs,
            )
        }
        val ohneKauf = nur.map { (k, n) ->
            val vk = n.verkaufskurs
            val jetzt = heute.getOrPut(k.second) { aktuell(k.second) }?.takeIf { it > 0 }
            val vor = n.bestandVor
            val nach = n.bestandNach
            Verkauf(
                k.first, n.name, k.second, n.vkSumme, n.verkauftAm, n.vkAnzahl, vk, jetzt, if (vk != null && jetzt != null) jetzt / vk - 1 else null,
                if (n.bestandFehlt || vor == null || nach == null) null else (1 - nach / vor).coerceIn(0.0, 1.0),
                restStueck = if (n.bestandFehlt) null else nach,
                gewinn = if (!n.apFehlt && n.apStueck > 0 && vk != null) GeschaeftsBilanz.Gewinn(n.vkBetrag - n.apSumme, vk / (n.apSumme / n.apStueck) - 1) else null,
            )
        }
        return Einstiege(lauf.mapNotNull { (k, l) -> aus(k, l, false) }, zu.mapNotNull { (k, l) -> aus(k, l, true) }, ohneKauf)
    }

    // A stock that persons of the group have completely sold: average entry price of the sellers (weighted by
    // amount), today's price against it, day of the last sale. namen: the most recent sellers with their day.
    data class Ausstieg(
        val symbol: String, val einstieg: Double, val aktuell: Double, val abstand: Double, val personen: Int, val letzter: Long,
        val namen: List<Pair<String, Long>> = emptyList(),
    )

    // A stock that persons of the group have sold without a prior purchase: sum, persons, last sale, average
    // sale price (only if all sellers have it) and today's price against it. namen: the largest sellers
    // with amount and reported reduction of their holding.
    data class Abgabe(
        val symbol: String, val betrag: Double, val personen: Int, val letzter: Long, val verkaufskurs: Double?, val abstand: Double?,
        val namen: List<Triple<String, Double, Double?>> = emptyList(),
    )

    // Sales without a prior purchase per stock, largest sum first.
    fun disposals(l: List<Verkauf>): List<Abgabe> = l.groupBy { it.symbol }.map { (s, v) ->
        val betrag = v.sumOf { it.betrag }
        val stueck = if (v.all { (it.verkaufskurs ?: 0.0) > 0 }) v.sumOf { it.betrag / it.verkaufskurs!! } else 0.0
        val vk = if (stueck > 0) betrag / stueck else null
        val jetzt = v.firstNotNullOfOrNull { it.aktuell }
        Abgabe(
            s, betrag, v.map { it.person }.toSet().size, v.maxOf { it.verkauftAm }, vk, if (vk != null && jetzt != null) jetzt / vk - 1 else null,
            v.sortedByDescending { it.betrag }.take(3).map { Triple(it.name, it.betrag, it.reduziert) },
        )
    }.sortedByDescending { it.betrag }

    // Completely sold positions per stock, most recent sale first.
    fun exits(verkauft: List<Einstand>): List<Ausstieg> = verkauft.filter { it.verkauft }.groupBy { it.symbol }.mapNotNull { (s, l) ->
        val summe = l.sumOf { it.betrag }
        if (summe <= 0) return@mapNotNull null
        val ein = l.sumOf { it.betrag * it.einstieg } / summe
        val jetzt = l.first().aktuell
        val nachTag = l.sortedByDescending { it.verkauftAm }.distinctBy { it.person }
        Ausstieg(s, ein, jetzt, jetzt / ein - 1, nachTag.size, nachTag.first().verkauftAm, nachTag.take(3).map { it.name to it.verkauftAm })
    }.sortedByDescending { it.letzter }

    // An insider transaction from a register with its own currency (BaFin, further countries) for the entry calculation
    // of a stock. Only on-market purchases and sales with person, day and amount; the currency of the filing must be that of the
    // prices (kursWaehrung), otherwise the price could not be compared with the market price.
    fun insiderTrade(
        person: String, symbol: String, kauf: Boolean, verkauf: Boolean, tagIso: String, betrag: Double?, preis: Double?,
        waehrung: String, kursWaehrung: String, anzeigeName: String = person,
    ): Geschaeft? {
        if (kauf == verkauf || person.isBlank() || betrag == null || betrag <= 0) return null
        if (waehrung.isBlank() || waehrung != kursWaehrung) return null
        val t = dayOf(tagIso).takeIf { it > 0 } ?: return null
        return Geschaeft(person.trim().lowercase(), anzeigeName.trim(), symbol, kauf, t, betrag, preis?.takeIf { it > 0 })
    }

    // Only the stocks below the entry price, largest discount first. Purchases under one thousandth of all purchases of the
    // person are left out: for funds with thousands of positions, tiny items with outlier prices would otherwise be at the front.
    const val MIN_ANTEIL_EINSTIEG = 0.001
    fun belowEntry(e: List<Einstand>): List<Einstand> {
        val summe = e.groupBy { it.person }.mapValues { (_, l) -> l.sumOf { it.betrag } }
        return e.filter { !it.verkauft && it.abstand < 0 && it.betrag >= (summe[it.person] ?: 0.0) * MIN_ANTEIL_EINSTIEG }.sortedBy { it.abstand }
    }

    // A stock that trades below the group's average entry price.
    // namen: the largest buyers (by amount) with their own distance to the entry price and the sold share
    data class Abschlag(
        val symbol: String, val einstieg: Double, val aktuell: Double, val abstand: Double, val kaeufer: Int, val betrag: Double,
        val namen: List<Triple<String, Double, Double>> = emptyList(),
        // A price could not be checked: the line belongs under "Kurs nicht vergleichbar"
        val ungeprueft: Boolean = false,
    )

    // Average entry price of the group per stock: the entry prices of the persons, weighted by their
    // amount. The stocks below this average are shown, largest discount first.
    // Completely sold positions are not counted.
    // If a stock has cost bases with a checked price, only those count; otherwise it is listed with the reported prices and the
    // marking unchecked (Runde11.aufteilen puts it under "Kurs nicht vergleichbar").
    fun discounts(e: List<Einstand>): List<Abschlag> = e.filter { !it.verkauft }.groupBy { it.symbol }.mapNotNull { (s, alle) ->
        val l = alle.filter { !it.ungeprueft }.ifEmpty { alle }
        val summe = l.sumOf { it.betrag }
        if (summe <= 0) return@mapNotNull null
        val ein = l.sumOf { it.betrag * it.einstieg } / summe
        val jetzt = l.first().aktuell
        val abstand = jetzt / ein - 1
        if (abstand >= 0) null else Abschlag(
            s, ein, jetzt, abstand, l.map { it.person }.toSet().size, summe,
            l.sortedByDescending { it.betrag }.distinctBy { it.person }.take(3).map { Triple(it.name, it.abstand, it.reduziert) },
            ungeprueft = l.all { it.ungeprueft },
        )
    }.sortedBy { it.abstand }

    // Investors (13F): reported holdings of the last quarter and the change compared with the previous quarter as
    // purchases and sales. Price is the price at quarter end (value divided by units), periods run by the day of the
    // filing. Only stocks with a ticker.
    // Splits between the two reporting dates (faktor) convert the unit count of the previous quarter to the new share basis,
    // otherwise the jump would be a purchase.
    fun fromInvestors(
        liste: List<Investoren.Investor>, symbol: (String) -> String = { it },
        faktor: (String, Long, Long) -> Double = SplitFaktoren::factorBetween,
    ): Pair<List<Geschaeft>, List<Bestand>> {
        val trades = ArrayList<Geschaeft>()
        val bestand = ArrayList<Bestand>()
        for (inv in liste) {
            val q = inv.aktuell ?: continue
            val key = "i:" + inv.id
            fun stocksOf(qu: Investoren.Quartal?) = qu?.positionen.orEmpty().filter { it.art == "aktie" && !it.kuerzel.isNullOrBlank() && it.stueck > 0 && it.wert > 0 }
            val jetzt = stocksOf(q).groupBy { symbol(it.kuerzel!!) }.mapValues { (_, l) -> l.sumOf { it.stueck } to l.sumOf { it.wert } }
            jetzt.forEach { (s, v) -> bestand += Bestand(key, inv.name, s, v.second) }
            val vorQ = inv.vorher ?: continue
            val vorher = stocksOf(vorQ).groupBy { symbol(it.kuerzel!!) }.mapValues { (_, l) -> l.sumOf { it.stueck } to l.sumOf { it.wert } }
            val stichtag = dayOf(q.stichtag)
            val vorStichtag = dayOf(vorQ.stichtag)
            val gemeldet = dayOf(q.eingereicht)
            for (s in jetzt.keys + vorher.keys) {
                val n = jetzt[s]?.first ?: 0.0
                // Those who still hold the security have their prior holding counted in the share basis of the new reporting date
                val a = (vorher[s]?.first ?: 0.0) * (if (n > 0) faktor(s, vorStichtag, stichtag).takeIf { it > 0 && it.isFinite() } ?: 1.0 else 1.0)
                // Price at the reporting date, for sold securities that of the previous quarter
                val preis = jetzt[s]?.let { it.second / it.first } ?: vorher[s]?.let { it.second / it.first } ?: continue
                val delta = n - a
                if (Math.abs(delta) <= a * 0.005 || delta == 0.0) continue
                trades += Geschaeft(key, inv.name, s, delta > 0, stichtag, Math.abs(delta) * preis, preis, gemeldet)
            }
        }
        return trades to bestand
    }

    // Calls and puts of the investors (13F) per underlying, each with total value in dollars and largest holders.
    // Calls come before puts, within the same type by value descending.
    fun optionsFromInvestors(
        liste: List<Investoren.Investor>,
        symbol: (String) -> String = { it },
        haelter: Int = 3,
    ): Map<String, List<OptionsBestand>> {
        val nachArt = HashMap<Pair<String, String>, MutableMap<String, Pair<String, Double>>>()
        for (inv in liste) {
            val q = inv.aktuell ?: continue
            val personId = "i:" + inv.id
            for (pos in q.positionen) {
                if ((pos.art != "call" && pos.art != "put") || pos.kuerzel.isNullOrBlank() || pos.wert <= 0) continue
                val sym = symbol(pos.kuerzel)
                val halterKarte = nachArt.getOrPut(sym to pos.art) { HashMap() }
                val alt = halterKarte[personId]?.second ?: 0.0
                halterKarte[personId] = inv.name to (alt + pos.wert)
            }
        }
        return nachArt.entries.groupBy({ it.key.first }) { (paar, halterKarte) ->
            val sortiert = halterKarte.entries.map { (id, eintrag) -> Halter(id, eintrag.first, eintrag.second) }.sortedByDescending { it.wert }
            OptionsBestand(paar.first, paar.second, sortiert.sumOf { it.wert }, sortiert.size, sortiert.take(haelter))
        }.mapValues { (_, eintraege) ->
            eintraege.sortedWith(compareBy<OptionsBestand> { if (it.art == "call") 0 else 1 }.thenByDescending { it.wert })
        }
    }

    // Insiders on US exchanges (Form 4): purchases and sales with price; as holding the state after the last transaction
    // per person and stock, valued at its price.
    fun fromInsiders(liste: List<SecInsider.Geschaeft>, symbol: (String) -> String = { it }): Pair<List<Geschaeft>, List<Bestand>> {
        val trades = ArrayList<Geschaeft>()
        val bestand = HashMap<Pair<String, String>, Pair<String, Triple<String, Double, Double>>>()
        for (g in liste) {
            if (g.k.isBlank() || g.wert <= 0 || app.tryfolio.market.Nahestehend.isWarHeadline(g.p)) continue
            val s = symbol(g.k)
            val key = "s:" + g.p
            trades += Geschaeft(key, g.p, s, g.kauf, dayOf(g.d), g.wert, g.preis.takeIf { it > 0 }, vor = g.vor, nach = g.nach, einstand = g.ap)
            val nach = g.nach
            if (nach != null && nach > 0 && g.preis > 0) {
                val k = key to s
                // the latest transaction counts; on the same day the later one in the list
                val alt = bestand[k]
                if (alt == null || g.d >= alt.second.first) bestand[k] = g.p to Triple(g.d, nach, g.preis)
            }
        }
        val alle = bestand.map { (k, v) -> Bestand(k.first, v.first, k.second, v.second.second * v.second.third) }
        // Ownership chains (group, intermediate holding, subsidiary) report the same shares several times: per stock, of the
        // companies only the largest filing counts (round 9a, 2519)
        return trades to Runde9a.cleanedChain(alle, { it.symbol }, { it.name }, { it.wert })
    }

    fun dayOf(iso: String): Long = runCatching { LocalDate.parse(iso.trim()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)
}
