package app.tryfolio.engine

import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.market.Bafin
import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.SecInsider
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// Trading calendar: per day the closed positions with realised result and the dividends.
// A position is closed by every sale, also a partial sale, the redemption of a knock-out and the
// expiry of a warrant. The result is in the transaction, before fees and taxes. The stake is the
// cost value of the closed units, i.e. proceeds minus result. Daily result in percent: sum of results
// divided by sum of stakes. Knock-outs count on the day of the knock-out, not at the redemption two days later.
object TradeCalendar {

    // einsatz: cost value of the closed units.
    data class Trade(val tx: Transaction, val ts: Long, val einsatz: Double) {
        // [0.90] In a foreign currency at the rate of the sale and purchase day (VerkaufTagKurs), otherwise the booked euro result.
        val realisiert: Double get() = VerkaufTagKurs.realizedVolatility(tx)
        val prozent: Double get() = if (einsatz > 0) realisiert / einsatz * 100.0 else 0.0
    }

    // Received: from the transaction, net after taxes. Expected: according to the distribution schedule of the last twelve months,
    // on the payment date and with the estimated tax as in the dividend calendar (Dividendenerwartung).
    data class Dividende(
        val key: String,
        val name: String,
        val symbol: String,
        val ts: Long,
        val brutto: Double,
        val steuer: Double,
        val stueck: Double,
        val jeStueck: Double,
        val erwartet: Boolean,
    ) {
        val netto: Double get() = brutto - steuer
    }

    // Insider transaction of a held stock on the day of the transaction (calendar day from the filing, without time zone).
    // quelle: US (SEC), EU (registers of further countries), DE (BaFin); rolle: title verbatim, otherwise rolleCode of the source.
    data class Insider(
        val symbol: String,
        val name: String,
        val datum: LocalDate,
        val kauf: Boolean,
        val wert: Double,
        val waehrung: String,
        val person: String,
        val rolle: String,
        val rolleCode: String,
        val quelle: String,
    )

    // Held stock for assigning the insider transactions; us: US stock (SEC filings by ticker),
    // firmen: names of the company for registers that only give the name.
    data class Aktie(val symbol: String, val name: String, val isin: String, val us: Boolean, val firmen: List<String> = listOf(name))

    // Kinds of markers in order of their importance: at most three are on the tile, the first ones.
    // FEIERTAG has no marker, the day becomes pale. schluessel: name in the settings.
    enum class Art(val schluessel: String) {
        RUECKBLICK("rueckblick"), ZAHLEN("zahlen"), INSIDER("insider"), KONGRESS("kongress"), VERFALL("verfall"),
        EXDIV("exdiv"), DIV_ERHALTEN("div_erhalten"), DIV_ERWARTET("div_erwartet"), ANALYSTEN("analysten"),
        KAUF("kauf"), MAKRO("makro"), ANLEIHE("anleihe"), KUPON("kupon"), FEIERTAG("feiertag");

        companion object {
            fun kindFromKey(s: String): Art? = entries.firstOrNull { it.schluessel == s }

            // Hidden kinds from the settings text (keys separated by comma), unknown ones are dropped.
            fun readFrom(text: String): Set<Art> = text.split(',').mapNotNull { kindFromKey(it.trim()) }.toSet()

            // Settings text after switching a kind off or on.
            fun toggleKind(text: String, art: Art, an: Boolean): String {
                val aus = readFrom(text).let { if (an) it - art else it + art }
                return entries.filter { it in aus }.joinToString(",") { it.schluessel }
            }
        }
    }

    // Quarterly results of a held security: date, expectation (EPS) and, when past and delivered, the
    // result. geschaetzt: day only estimated.
    data class Zahlen(
        val symbol: String, val name: String, val datum: LocalDate, val geschaetzt: Boolean,
        val epsErwartet: Double? = null, val eps: Double? = null, val abweichung: Double? = null, val quartal: String? = null,
    )

    // Ex-dividend; erwartet: not yet occurred, from the dividend schedule.
    data class ExDiv(val symbol: String, val name: String, val datum: LocalDate, val erwartet: Boolean)

    // Buy or sell by a member of Congress of a held stock on the day of the transaction; haus: House of Representatives, otherwise Senate.
    data class Kongress(
        val symbol: String, val name: String, val datum: LocalDate, val kauf: Boolean, val betrag: Double, val person: String, val haus: Boolean,
    )

    // Upgrade or downgrade by an analyst firm of a held stock.
    data class Stufung(
        val symbol: String, val name: String, val datum: LocalDate, val hoch: Boolean, val haus: String, val von: String, val nach: String,
    )

    // Expiry day of one's own warrant or option; verkauft: sold option. basis: symbol of the underlying.
    data class Verfall(
        val basis: String, val produkt: String, val kennung: String, val datum: LocalDate, val verkauft: Boolean, val stueck: Double,
    )

    enum class MakroArt { FED, EZB, CPI, BOE, BOJ, SNB }

    // Grosser Wirtschaftstermin: Zinsentscheid Fed, EZB, Bank of England, Bank of Japan oder SNB, US-Inflation.
    data class Makro(val datum: LocalDate, val art: MakroArt, val termin: NasdaqKalender.Wirtschaftstermin)

    enum class AnleiheArt { FAELLIG, KUPON }

    // Date of a bond in the portfolio or on the watchlist: maturity (redemption) or next coupon. gehalten: in the portfolio.
    data class AnleiheTermin(val symbol: String, val datum: LocalDate, val art: AnleiheArt, val gehalten: Boolean)

    // All further markers of a day. kaeufe: buy transactions and savings plan executions.
    data class Zusatz(
        val zahlen: List<Zahlen> = emptyList(),
        val exDiv: List<ExDiv> = emptyList(),
        val kongress: List<Kongress> = emptyList(),
        val stufungen: List<Stufung> = emptyList(),
        val verfaelle: List<Verfall> = emptyList(),
        val makro: List<Makro> = emptyList(),
        val kaeufe: List<Transaction> = emptyList(),
        val anleihen: List<AnleiheTermin> = emptyList(),
    )

    data class Tag(
        val datum: LocalDate,
        val trades: List<Trade>,
        val dividenden: List<Dividende>,
        val insider: List<Insider> = emptyList(),
        val zusatz: Zusatz = Zusatz(),
    ) {
        // Kinds that have something on this day, in the order of Art (without FEIERTAG).
        fun kindsOf(rueckblick: Boolean): List<Art> = Art.entries.filter { a ->
            when (a) {
                Art.RUECKBLICK -> rueckblick
                Art.ZAHLEN -> zusatz.zahlen.isNotEmpty()
                Art.INSIDER -> insider.isNotEmpty()
                Art.KONGRESS -> zusatz.kongress.isNotEmpty()
                Art.VERFALL -> zusatz.verfaelle.isNotEmpty()
                Art.EXDIV -> zusatz.exDiv.isNotEmpty()
                Art.DIV_ERHALTEN -> dividenden.any { !it.erwartet }
                Art.DIV_ERWARTET -> dividenden.any { it.erwartet }
                Art.ANALYSTEN -> zusatz.stufungen.isNotEmpty()
                Art.KAUF -> zusatz.kaeufe.isNotEmpty()
                Art.MAKRO -> zusatz.makro.isNotEmpty()
                Art.ANLEIHE -> zusatz.anleihen.any { it.art == AnleiheArt.FAELLIG }
                Art.KUPON -> zusatz.anleihen.any { it.art == AnleiheArt.KUPON }
                Art.FEIERTAG -> false
            }
        }

        // Directions of a kind: (upwards, downwards); for kinds without direction (false, false).
        fun directionOf(art: Art): Pair<Boolean, Boolean> = when (art) {
            Art.INSIDER -> insider.any { it.kauf } to insider.any { !it.kauf }
            Art.KONGRESS -> zusatz.kongress.any { it.kauf } to zusatz.kongress.any { !it.kauf }
            Art.ANALYSTEN -> zusatz.stufungen.any { it.hoch } to zusatz.stufungen.any { !it.hoch }
            else -> false to false
        }

        val insiderKauf: Boolean get() = insider.any { it.kauf }
        val insiderVerkauf: Boolean get() = insider.any { !it.kauf }
        val realisiert: Double get() = trades.sumOf { it.realisiert }
        val einsatz: Double get() = trades.sumOf { it.einsatz }
        val prozent: Double get() = if (einsatz > 0) realisiert / einsatz * 100.0 else 0.0
        val gebuehren: Double get() = trades.sumOf { VerkaufTagKurs.amountFor(it.tx, it.tx.fee) }
        val steuern: Double get() = trades.sumOf { VerkaufTagKurs.amountFor(it.tx, it.tx.tax) }
        val dividendenErhalten: Double get() = dividenden.filter { !it.erwartet }.sumOf { it.netto }
        val dividendenErwartet: Double get() = dividenden.filter { it.erwartet }.sumOf { it.netto }
        val hatTrades: Boolean get() = trades.isNotEmpty()
    }

    data class Monat(
        val monat: YearMonth,
        val realisiert: Double,
        val trades: Int,
        val gewinne: Int,
        val verluste: Int,
        val dividendenErhalten: Double,
        val dividendenErwartet: Double,
    )

    // Also buyback and expiry of a sold option (0.77); its sale to open closes nothing.
    fun closesPosition(tx: Transaction): Boolean = Verkaufsbilanz.countsMetric(tx)

    // For a knock-out the knock-out itself counts, otherwise the transaction.
    fun tradeEnd(tx: Transaction): Long = if (tx.closedAt > 0L) tx.closedAt else tx.ts

    // For a sold option the stake is the premium received: buyback value plus result.
    fun asTrade(tx: Transaction): Trade {
        val wert = tx.qty * tx.price
        val kosten = if (tx.verkaufteOption) null else VerkaufTagKurs.saleCostValue(tx)
        return Trade(tx, tradeEnd(tx), (kosten ?: if (tx.verkaufteOption) wert + tx.realized else wert - tx.realized).coerceAtLeast(0.0))
    }

    // The transaction holds the amount after taxes, the tax next to it.
    fun dividendOf(tx: Transaction): Dividende =
        // [0.90] In a foreign currency at the rate of the credit day
        VerkaufTagKurs.dividendFactor(tx).let { f -> Dividende(tx.posKey, tx.title, tx.symbol, tx.ts, (tx.amount + tx.tax) * f, tx.tax * f, tx.qty, tx.price, erwartet = false) }

    // erwartet: upcoming dividends from the dividend calendar, they are on the expected payment date.
    fun daysOf(
        transactions: List<Transaction>, erwartet: List<Dividende>, zone: ZoneId, insider: List<Insider> = emptyList(),
        zusatz: Zusatz = Zusatz(),
    ): Map<LocalDate, Tag> {
        fun dayOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val trades = transactions.filter { closesPosition(it) }.map { asTrade(it) }.groupBy { dayOf(it.ts) }
        val dividenden = (transactions.filter { it.type == TxType.DIVIDEND }.map { dividendOf(it) } + erwartet).groupBy { dayOf(it.ts) }
        val insiderTage = insider.groupBy { it.datum }
        val kaeufe = zusatz.kaeufe.groupBy { dayOf(it.ts) }
        val zahlen = zusatz.zahlen.groupBy { it.datum }
        val exDiv = zusatz.exDiv.groupBy { it.datum }
        val kongress = zusatz.kongress.groupBy { it.datum }
        val stufungen = zusatz.stufungen.groupBy { it.datum }
        val verfaelle = zusatz.verfaelle.groupBy { it.datum }
        val makro = zusatz.makro.groupBy { it.datum }
        val anleihen = zusatz.anleihen.groupBy { it.datum }
        val alle = trades.keys + dividenden.keys + insiderTage.keys + kaeufe.keys + zahlen.keys + exDiv.keys + kongress.keys +
            stufungen.keys + verfaelle.keys + makro.keys + anleihen.keys
        return alle.associateWith { d ->
            Tag(
                d, trades[d].orEmpty().sortedBy { it.ts }, dividenden[d].orEmpty().sortedBy { it.ts }, insiderTage[d].orEmpty(),
                Zusatz(
                    zahlen[d].orEmpty(), exDiv[d].orEmpty(), kongress[d].orEmpty(), stufungen[d].orEmpty(), verfaelle[d].orEmpty(),
                    makro[d].orEmpty(), kaeufe[d].orEmpty().sortedBy { it.ts }, anleihen[d].orEmpty(),
                ),
            )
        }
    }

    // Maturity and next coupon of the bonds in the portfolio (gehalten) and on the watchlist (beobachtet), from today on, sorted by
    // day. A coupon on the maturity day is shown only as maturity. What is not a bond or already matured is dropped.
    fun bondSeries(gehalten: Collection<String>, beobachtet: Collection<String>, heute: LocalDate): List<AnleiheTermin> {
        val aus = ArrayList<AnleiheTermin>()
        for (symbol in (gehalten + beobachtet).distinct()) {
            val a = Anleihen.parse(symbol) ?: continue
            val imDepot = symbol in gehalten
            val ende = a.faelligkeit
            if (ende.isBefore(heute)) continue
            a.kupons.firstOrNull { !it.isBefore(heute) && it.isBefore(ende) }?.let { aus += AnleiheTermin(symbol, it, AnleiheArt.KUPON, imDepot) }
            aus += AnleiheTermin(symbol, ende, AnleiheArt.FAELLIG, imDepot)
        }
        return aus.sortedWith(compareBy({ it.datum }, { it.art }, { it.symbol }))
    }

    // Put macro dates of a month into the days afterwards (they only arrive while paging).
    fun withMacro(tage: Map<LocalDate, Tag>, makro: List<Makro>): Map<LocalDate, Tag> {
        if (makro.isEmpty()) return tage
        val neu = HashMap(tage)
        for ((d, l) in makro.groupBy { it.datum }) {
            val t = neu[d] ?: Tag(d, emptyList(), emptyList())
            neu[d] = t.copy(zusatz = t.zusatz.copy(makro = l))
        }
        return neu
    }

    // At most three markers of a tile: the most important of the kinds that are not hidden.
    fun marksOf(tag: Tag?, rueckblick: Boolean, aus: Set<Art>, hoechstens: Int = 3): List<Art> =
        (tag?.kindsOf(rueckblick) ?: if (rueckblick) listOf(Art.RUECKBLICK) else emptyList()).filter { it !in aus }.take(hoechstens)

    // Buy transaction or savings plan execution: no sale, no buyback of a sold option, no takeover.
    fun isPurchase(tx: Transaction): Boolean =
        tx.type == TxType.BUY && !closesPosition(tx) && tx.via != "IMPORT" && tx.tag != "TRANSFER_IN" && tx.qty > 0

    // Exchange holiday on a weekday: closed at all exchanges of the held securities (countries without rules do not count).
    fun isHoliday(datum: LocalDate, laender: Set<String>): Boolean {
        val l = laender.filter { it.isNotBlank() }
        if (l.isEmpty() || datum.dayOfWeek == java.time.DayOfWeek.SATURDAY || datum.dayOfWeek == java.time.DayOfWeek.SUNDAY) return false
        return l.all { Boersenzeiten.isHoliday(it, datum) }
    }

    // Quarterly results of the held securities: dates (Nasdaq, key providers, Yahoo) and earlier results.
    // gehalten: symbol to name. Dates of other securities are dropped; per security and day only one, the result takes precedence.
    fun numbersIn(
        termine: List<Quartalszahlen.Termin>,
        ueberraschungen: Map<String, List<NasdaqKalender.Ueberraschung>>,
        gehalten: Map<String, String>,
    ): List<Zahlen> {
        val aus = ArrayList<Zahlen>()
        for ((symbol, liste) in ueberraschungen) {
            val name = gehalten[symbol] ?: continue
            liste.forEach { u ->
                if (u.eps != null) aus += Zahlen(symbol, name, LocalDate.ofEpochDay(u.tag), false, u.erwartet, u.eps, u.prozent, u.quartal)
            }
        }
        termine.filter { it.symbol in gehalten }.forEach { t ->
            val d = LocalDate.ofEpochDay(t.tag)
            if (aus.none { it.symbol == t.symbol && it.datum == d }) {
                aus += Zahlen(t.symbol, gehalten.getValue(t.symbol), d, t.geschaetzt, t.epsErwartet, t.eps, t.abweichung, t.quartal)
            }
        }
        return aus.sortedWith(compareBy({ it.datum }, { it.symbol }))
    }

    private fun utcDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()

    // Ex-days: for each dividend received the last ex-day before the payment (at most 60 days before), plus the
    // expected ex-days from the dividend schedule. historie: ex-days (ms) per portfolio key.
    fun exDividendDays(
        erhalten: List<Dividende>,
        historie: Map<String, List<Long>>,
        erwartet: List<Triple<String, String, Long>>,
    ): List<ExDiv> {
        val aus = ArrayList<ExDiv>()
        for (d in erhalten.filter { !it.erwartet }) {
            val ex = historie[d.key].orEmpty().filter { it <= d.ts && d.ts - it <= 60L * 86_400_000L }.maxOrNull() ?: continue
            aus += ExDiv(d.symbol.ifBlank { d.key }, d.name, utcDate(ex), erwartet = false)
        }
        erwartet.forEach { (symbol, name, ex) -> if (ex > 0) aus += ExDiv(symbol, name, utcDate(ex), erwartet = true) }
        return aus.distinctBy { Triple(it.symbol, it.datum, it.erwartet) }.sortedWith(compareBy({ it.datum }, { it.symbol }))
    }

    // Buys and sales by members of Congress for held stocks, on the day of the transaction. gehalten: symbol to name.
    fun congressOf(handel: List<KongressAuswertung.Handel>, gehalten: Map<String, String>): List<Kongress> =
        handel.filter { it.symbol in gehalten }.map {
            Kongress(it.symbol, gehalten.getValue(it.symbol), utcDate(it.datum), it.kauf, it.betrag, it.name, it.gruppe == 'H')
        }.sortedWith(compareBy({ it.datum }, { it.symbol }, { it.person }))

    // Upgrades and downgrades of a security; reiterations and neutral initiations do not count (as Signale.stufungen).
    fun recentRatingChanges(symbol: String, name: String, urteile: List<Analystenbilanz.Urteil>, zone: ZoneId): List<Stufung> =
        urteile.mapNotNull { u ->
            val r = Analystenbilanz.directionOf(u) ?: return@mapNotNull null
            Stufung(symbol, name, Instant.ofEpochMilli(u.zeit).atZone(zone).toLocalDate(), r > 0, u.haus, u.von, u.nach)
        }.sortedWith(compareBy({ it.datum }, { it.haus }))

    // Expiry of own warrants and options (also sold ones) that are still in the portfolio and not knocked out.
    fun expiryDates(positionen: List<Position>, zone: ZoneId): List<Verfall> =
        positionen.mapNotNull { p ->
            val d = p.derivative ?: return@mapNotNull null
            if (p.isKnockedOut || d.expiry <= 0L || p.qty == 0.0) return@mapNotNull null
            Verfall(d.underlying, p.name, d.id, Instant.ofEpochMilli(d.expiry).atZone(zone).toLocalDate(), p.verkauft, kotlin.math.abs(p.qty))
        }.sortedWith(compareBy({ it.datum }, { it.produkt }))

    // Major economic dates: interest rate decision of the Fed and the ECB, US inflation (CPI); otherwise null.
    fun macroKind(t: NasdaqKalender.Wirtschaftstermin): MakroArt? {
        val n = t.name.lowercase()
        if ("minutes" in n || "speech" in n || "speaks" in n) return null
        return when {
            t.land == "United States" && "interest rate decision" in n -> MakroArt.FED
            t.land == "Euro Zone" && ("interest rate decision" in n || "main refinancing" in n || "deposit facility" in n) -> MakroArt.EZB
            t.land == "United Kingdom" && "interest rate decision" in n -> MakroArt.BOE
            t.land == "Japan" && "interest rate decision" in n -> MakroArt.BOJ
            t.land == "Switzerland" && "interest rate decision" in n -> MakroArt.SNB
            t.land == "United States" && (Regex("\\bcpi\\b").containsMatchIn(n) || "consumer price index" in n) -> MakroArt.CPI
            else -> null
        }
    }

    // Macro dates of a day from the list of the economic calendar; each kind and name only once.
    fun macroOf(termine: List<NasdaqKalender.Wirtschaftstermin>): List<Makro> =
        termine.mapNotNull { t -> macroKind(t)?.let { Makro(LocalDate.ofEpochDay(t.tag), it, t) } }
            .distinctBy { Triple(it.datum, it.art, it.termin.name) }
            .sortedWith(compareBy({ it.datum }, { it.art }, { it.termin.minute ?: 0 }))

    // Insider transactions of the held stocks, counted as in the insider section of the security page: SEC by ticker
    // (only US stocks), BaFin by ISIN or ticker, registers of further countries by ISIN, ID or company name.
    // Only real buys and sales. laender: stored states per country. Other stocks never occur.
    fun insiderForPortfolio(
        gehalten: List<Aktie>,
        sec: List<SecInsider.Geschaeft>,
        laender: Map<String, List<EuInsider.Geschaeft>>,
        bafin: List<Bafin.Geschaeft>,
    ): List<Insider> {
        val aus = ArrayList<Insider>()
        for (a in gehalten.distinctBy { it.symbol }) {
            if (a.us) sec.filter { it.k.equals(a.symbol, true) }.forEach { g ->
                dateOf(g.d)?.let { aus += Insider(a.symbol, a.name, it, g.kauf, g.wert, "USD", g.anzeigeName, g.t, g.r, "US") }
            }
            bafin.filter { (a.isin.isNotBlank() && it.isin == a.isin) || it.k == a.symbol }.filter { it.kauf || it.verkauf }.forEach { g ->
                dateOf(g.d)?.let { aus += Insider(a.symbol, a.name, it, g.kauf, g.vol ?: 0.0, g.w.ifBlank { "EUR" }, g.anzeigeName, g.r, "", "DE") }
            }
            chooseEuFilings(a, laender).filter { it.kauf || it.verkauf }.forEach { g ->
                dateOf(g.d)?.let { aus += Insider(a.symbol, a.name, it, g.kauf, g.wert, g.w, g.anzeigeName, g.t, g.r, "EU") }
            }
        }
        return aus.sortedWith(compareBy({ it.datum }, { it.symbol }, { it.person }))
    }

    // Register of a stock as on the security page: exchange with its own country (India, Hong Kong ...) via ID, ISIN
    // or name; otherwise the country with the most filings for this ISIN.
    fun chooseEuFilings(a: Aktie, laender: Map<String, List<EuInsider.Geschaeft>>): List<EuInsider.Geschaeft> {
        val ort = InsiderWelt.placeOffset(a.symbol, a.isin)
        if (ort != null) {
            val (land, code) = ort
            return laender[land].orEmpty().filter { g -> a.firmen.ifEmpty { listOf("") }.any { InsiderWelt.fitsTo(g, land, code, a.isin, it) } }
        }
        if (a.isin.isBlank()) return emptyList()
        val bestes = laender.values.maxByOrNull { l -> l.count { it.isin == a.isin } } ?: return emptyList()
        return bestes.filter { it.isin == a.isin }
    }

    private fun dateOf(iso: String): LocalDate? = runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()

    fun monthOf(tage: Map<LocalDate, Tag>, ym: YearMonth): Monat {
        val drin = tage.values.filter { YearMonth.from(it.datum) == ym }
        val alle = drin.flatMap { it.trades }
        return Monat(
            monat = ym,
            realisiert = alle.sumOf { it.realisiert },
            trades = alle.size,
            gewinne = alle.count { Verkaufsbilanz.profitOf(it.realisiert) },
            verluste = alle.count { Verkaufsbilanz.bookLoss(it.realisiert) },
            dividendenErhalten = drin.sumOf { it.dividendenErhalten },
            dividendenErwartet = drin.sumOf { it.dividendenErwartet },
        )
    }

    // Strength of the colouring, 0 to 1, relative to the largest amount of the month.
    // At least 0.25, so that every trading day stays visible.
    fun strengthOf(realisiert: Double, groesster: Double): Float {
        if (!(groesster > 0)) return 0.25f
        val anteil = (kotlin.math.abs(realisiert) / groesster).coerceIn(0.0, 1.0)
        return (0.25 + 0.75 * kotlin.math.sqrt(anteil)).toFloat()
    }

    // From the first month with transactions to the last with an expected dividend.
    fun spreadOf(transactions: List<Transaction>, erwartet: List<Dividende>, heute: YearMonth, zone: ZoneId): ClosedRange<YearMonth> {
        val erster = transactions.minOfOrNull { it.ts }?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) } ?: heute
        val letzter = erwartet.maxOfOrNull { it.ts }?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) } ?: heute
        // The fixed dates (central banks, CPI) reach up to their last month, at most twelve months ahead
        val termine = minOf(heute.plusMonths(12), KalenderTermine.ENDE)
        return minOf(erster, heute)..maxOf(letzter, heute, termine)
    }

    // Day of the first transaction (also of an import with transactions from the past); null without transactions.
    fun firstDayOfMonthIndex(transactions: List<Transaction>, zone: ZoneId): LocalDate? =
        transactions.filter { it.ts > 0 }.minOfOrNull { it.ts }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    // A review can be created for this day: weekday from the first transaction to yesterday.
    fun isReviewPossible(tag: LocalDate, erster: LocalDate?, heute: LocalDate): Boolean =
        erster != null && !tag.isBefore(erster) && tag.isBefore(heute) &&
            tag.dayOfWeek != java.time.DayOfWeek.SATURDAY && tag.dayOfWeek != java.time.DayOfWeek.SUNDAY
}
