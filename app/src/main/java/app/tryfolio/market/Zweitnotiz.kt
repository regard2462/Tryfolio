package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Ticks
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Secondary listing on a German trading venue for foreign stocks. Trading runs from 7:30 to 23:00, but Yahoo
// delivers prices from the home venue: Copenhagen, Brussels or Paris open at 9:00, New York at 15:30
// (pre-market from 10:00). Most of these stocks are also traded in Frankfurt, Munich or Stuttgart,
// there from 8:00 to 22:00. Outside the home venue's trading hours the newer price of the
// German listing therefore applies, and the day chart adds from it the time before the opening and after the close.
// While the home venue is trading, it alone counts (more volume, denser prices).
object Zweitnotiz {

    // German trading venues in the order in which they are taken (Yahoo's exchange suffix).
    val PLAETZE = listOf("FRA", "STU", "MUN", "BER", "DUS", "HAM", "HAN")

    // Largest deviation between German listing and home price (in EUR) for a listing to count as the same stock.
    const val GLEICH = 0.03

    // At most this far may a German price deviate from the last home price, otherwise it counts as a wrong price.
    const val AUSREISSER = 0.15

    // Only stocks that are not listed in Germany anyway need a secondary listing.
    fun needsSecondListing(symbol: String, type: AssetType): Boolean =
        type == AssetType.STOCK && !KursQuellen.isExternalSymbol(symbol) && !symbol.endsWith(".DE") && !symbol.endsWith(".F") &&
            !symbol.startsWith("^") && !symbol.contains('=') && !symbol.endsWith("-EUR") && !symbol.endsWith("-USD")

    // Search term from the name: like Firmenname.bereinigt (share class, listing suffix, par value and legal form
    // removed); applies everywhere the app searches by a name.
    fun searchTerm(name: String): String = Firmenname.cleaned(name)

    // Search terms for the search for the US listing: the cleaned name and, if it contains a comma,
    // additionally the part before it (Yahoo short names such as "Ericsson, Telefonab. L M ser. B" -> "Ericsson").
    fun usSearchTerms(name: String): List<String> = Firmenname.searchTerms(name)

    // Hit of the Yahoo search: symbol, exchange code, last price (in EUR at German venues).
    data class Kandidat(val symbol: String, val boerse: String, val preis: Double, val name: String = "")

    // US exchanges on which Yahoo carries options (for depositary receipts of foreign stocks). Yahoo delivers
    // the search partly with the codes NYSE, NAS, NASDAQ, AMEX, ARCA and BATS.
    val US_BOERSEN = setOf("NYQ", "NMS", "NGM", "NCM", "ASE", "PCX", "BTS", "NYSE", "NAS", "NASDAQ", "AMEX", "ARCA", "BATS")

    // Words that the US name may carry in addition (Toyota Motor, Sony Group, Banco Santander, Koninklijke Philips).
    private val ZUSATZ = setOf("group", "motor", "motors", "company", "banco", "koninklijke")

    // Words that only the home name carries, e.g. "Telefonaktiebolaget LM Ericsson" versus "Ericsson".
    private val HEIM_ZUSATZ = setOf("telefonaktiebolaget", "aktiebolaget", "lm", "koninklijke", "group", "holding", "motor")

    // US listing of the same company among the hits: a ticker without an exchange suffix on a US exchange whose
    // name contains the words of the search term in sequence and otherwise at most words from ZUSATZ, or conversely
    // the home name contains the words of the US name in sequence and otherwise at most words from HEIM_ZUSATZ. A mere
    // beginning of the name is not enough: „Puma Biotechnology“ is not PUMA SE, „Mitsubishi UFJ Financial Group“ not
    // the Mitsubishi Corporation.
    fun pickUsListing(begriff: String, kandidaten: List<Kandidat>): String? {
        val b = Firmenname.wordTokens(begriff)
        if (b.isEmpty()) return null
        fun fitsTo(name: String): Boolean {
            val n = Firmenname.wordTokens(name)
            if (n == b) return true
            if (Firmenname.endsWithInc(name)) return false
            if (n.size > b.size) return (0..n.size - b.size).any { i ->
                n.subList(i, i + b.size) == b && (n.subList(0, i) + n.subList(i + b.size, n.size)).all { it in ZUSATZ }
            }
            // Reversal: the home name carries the words of the US name and otherwise only words from HEIM_ZUSATZ;
            // a US name of mere single letters is not enough
            if (n.size < b.size && n.any { it.length >= 2 }) return (0..b.size - n.size).any { i ->
                b.subList(i, i + n.size) == n && (b.subList(0, i) + b.subList(i + n.size, b.size)).all { it in HEIM_ZUSATZ }
            }
            return false
        }
        return kandidaten.firstOrNull {
            it.boerse in US_BOERSEN && Regex("^[A-Z]{1,5}$").matches(it.symbol) && fitsTo(it.name)
        }?.symbol
    }

    // US search over all search terms: the ticker of the first matching listing, "" if all terms
    // were answered and none matches, null if a search stayed without a response (network error). The second
    // term is only asked if the first yielded nothing suitable; an empty hit list leads to the
    // next term.
    suspend fun searchUsListing(name: String, suche: suspend (String) -> List<Kandidat>?): String? {
        for (begriff in usSearchTerms(name)) {
            val treffer = suche(begriff) ?: return null
            pickUsListing(begriff, treffer)?.let { return it }
        }
        return ""
    }

    // Matching German listing for a home price heimatEur (in EUR): the first trading venue of the
    // order PLAETZE on which a listing deviates at most GLEICH from the home price; if there are
    // several there (e.g. common and preferred stock), the closest one. Depositary receipts with a different
    // ratio drop out this way (Umicore in Frankfurt: 5,10 EUR versus 21,10 EUR in Brussels).
    fun chooseListing(kandidaten: List<Kandidat>, heimatEur: Double): String? {
        if (!(heimatEur > 0)) return null
        for (platz in PLAETZE) {
            val passend = kandidaten
                .filter { it.boerse == platz && it.preis > 0 && abs(it.preis / heimatEur - 1.0) <= GLEICH }
                .minByOrNull { abs(it.preis / heimatEur - 1.0) }
            if (passend != null) return passend.symbol
        }
        return null
    }

    // This long a remembered mapping is valid. Frankfurt (.F) is the venue with the most trades and is valid for 30 days. Every
    // other venue (or none) is searched anew after one day: the mapping arose on a day on which Frankfurt
    // did not match because of an outdated last price, and a venue with four trades a day (Hanover, Hamburg)
    // produces a step in the day chart and a price from this morning.
    const val BEVORZUGT = ".F"
    const val FRIST_BEVORZUGT = 30L * 86_400_000L
    const val FRIST_SONST = 86_400_000L

    fun deadlineForListing(zweit: String): Long = if (zweit.endsWith(BEVORZUGT)) FRIST_BEVORZUGT else FRIST_SONST

    // A new search without a hit does not withdraw a remembered mapping: the worse venue is still better than none.
    fun keepPreviousListing(alt: String, gefunden: String): String = gefunden.ifEmpty { alt }

    // Price for display from home price heimat and price of the secondary listing zweit (both in EUR). If the
    // home venue is trading, it counts. Otherwise the secondary listing applies if its price is newer; the reference value of the
    // daily change (previous day's close at the home venue) stays.
    fun chooseValue(heimat: Quote, zweit: Quote?): Quote {
        if (zweit == null || heimat.isOpen) return heimat
        if (!zweit.price.isFinite() || zweit.price <= 0) return heimat
        if (zweit.marketTime <= heimat.marketTime + 60_000L) return heimat
        if (heimat.price > 0 && abs(zweit.price / heimat.price - 1.0) > AUSREISSER) return heimat
        val fx = heimat.fx
        return heimat.copy(
            price = zweit.price,
            nativePrice = if (fx > 0) zweit.price / fx else heimat.nativePrice,
            marketState = if (zweit.isOpen) "REGULAR" else heimat.marketState,
            marketTime = zweit.marketTime,
            secondaryExchange = zweit.exchange.ifBlank { zweit.symbol },
        ).withNewDayReference(heimat)
    }

    // [0.83] Before the opening without a pre-market price, the display shows the change of the last session (close against the close
    // before it). If a newer price from another venue replaces the price, the new trading day begins: the reference is the last regular
    // close (Friday), not the close before it (Thursday).
    fun Quote.withNewDayReference(vorher: Quote): Quote =
        if (vorher.letzteSitzung && vorher.regularPrice > 0.0) copy(prevClose = vorher.regularPrice * vorher.fx, letzteSitzung = false) else this

    // Frankfurt listing of a Xetra security: volume and daily range come from the main venue (Xetra), because Frankfurt trades
    // only a fraction (SAP: 2,500 versus 2 million shares a day). Price, time and reference remain those of the Frankfurt
    // listing; daily values missing there are supplemented by Xetra.
    fun withMainVenue(frankfurt: Quote, xetra: Quote?): Quote {
        if (xetra == null || xetra.nativeCurrency != frankfurt.nativeCurrency) return frankfurt
        return frankfurt.copy(
            volume = if (xetra.volume > 0) xetra.volume else frankfurt.volume,
            avgVolume10 = if (xetra.avgVolume10 > 0) xetra.avgVolume10 else frankfurt.avgVolume10,
            open = if (frankfurt.open > 0) frankfurt.open else xetra.open,
            dayHigh = if (frankfurt.dayHigh > 0) frankfurt.dayHigh else xetra.dayHigh,
            dayLow = if (frankfurt.dayLow > 0) frankfurt.dayLow else xetra.dayLow,
        )
    }

    // This much newer must a price of an equivalent listing be for it to replace the own one (five minutes).
    const val VERZUG = 5 * 60_000L

    // German venues whose prices Yahoo delivers with a delay (Xetra and regional exchanges).
    fun isDelayedSymbol(symbol: String): Boolean =
        listOf(".DE", ".F", ".SG", ".MU", ".BE", ".DU", ".HM", ".HA").any { symbol.endsWith(it) }

    // Newest price from equivalent listings of the same stock. Yahoo delivers Xetra and the German regional exchanges
    // 15 to 30 minutes delayed, Copenhagen or New York in real time. A different price applies only if it is
    // at least VERZUG newer and deviates at most AUSREISSER; the reference value of the daily change
    // (previous day's close of this listing) stays.
    fun freshestQuote(eigen: Quote, andere: List<Quote>): Quote {
        val bester = andere.filter {
            it.price.isFinite() && it.price > 0 && it.marketTime > eigen.marketTime + VERZUG &&
                (eigen.price <= 0 || abs(it.price / eigen.price - 1.0) <= AUSREISSER)
        }.maxByOrNull { it.marketTime } ?: return eigen
        val fx = eigen.fx
        return eigen.copy(
            price = bester.price,
            nativePrice = if (fx > 0) bester.price / fx else eigen.nativePrice,
            marketState = if (bester.isOpen) "REGULAR" else eigen.marketState,
            marketTime = bester.marketTime,
            secondaryExchange = bester.exchange.ifBlank { bester.symbol },
        ).withNewDayReference(eigen)
    }

    // Merge the day prices of home venue heimat and secondary listing zweit (both in EUR). The
    // secondary listing fills the time before the first and after the last home price of the same trading day.
    // If the trading day of the secondary listing is after that of the home venue (in the morning before its opening, Yahoo
    // then still delivers the previous day), the day chart shows the secondary listing alone.
    fun interpolateBounds(heimat: Series, zweit: Series, zone: ZoneId): Series {
        val h = heimat.candles
        val z = zweit.candles
        if (z.isEmpty()) return heimat
        if (h.isEmpty()) return zweit
        fun dayOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val tagHeimat = dayOf(h.first().t)
        val tagZweit = dayOf(z.last().t)
        // In the morning before the home venue opens, today's German history, as soon as it yields a line.
        // A single trade (e.g. at 8:05) does not replace the previous day, otherwise there would be no history.
        if (tagZweit.isAfter(tagHeimat)) return if (z.size >= 2) zweit else heimat
        if (tagZweit.isBefore(tagHeimat)) return heimat
        // [30.11.] Same level: if both series at the same times (prices at most five minutes apart) are on average more than NIVEAU
        // apart, it is not an equivalent listing or a wrong conversion rate; then the day shows only the home series instead of
        // drawing two levels alternately.
        val (verhaeltnis, paare) = priceLevelRatio(h, z)
        if (paare >= 3 && abs(verhaeltnis - 1.0) > NIVEAU) return heimat
        // The denser series leads: prices two minutes apart next to a venue with few trades a day produced density and
        // plateaus alternating (Novo Nordisk, 30.11.2026: Frankfurt as main series, Copenhagen only filled the first gap and the end).
        return if (isDenser(z, h)) fillSeriesGaps(zweit, heimat, zone, heimat, zweit) else fillSeriesGaps(heimat, zweit, zone, heimat, zweit)
    }

    // Spacing of two prices in the middle of the series (Long.MAX_VALUE with fewer than three prices).
    private fun medianCandleGap(k: List<Candle>): Long {
        if (k.size < 3) return Long.MAX_VALUE
        val a = (1 until k.size).map { k[it].t - k[it - 1].t }.sorted()
        return a[a.size / 2]
    }

    // The series z is markedly denser than h: at least ten prices, not fewer than h and in median spacing at most half.
    fun isDenser(z: List<Candle>, h: List<Candle>): Boolean =
        z.size >= 10 && z.size >= h.size && medianCandleGap(z) <= medianCandleGap(h) / 2

    // Highest mean deviation of two simultaneous series (1 %) for them to count as the same level. Measured (Novo Nordisk, 30.11.2026):
    // Copenhagen in euros against Frankfurt 0.10 %, New York in euros against Frankfurt 0.02 %.
    const val NIVEAU = 0.01

    // Deviation at the edge of a gap (price of the fill series against the neighbour in the main series) when there are no simultaneous prices: there
    // the price may also have moved.
    const val NIVEAU_RAND = 0.03

    // Deviation of the pre-prices (time before the first price of the leading series) from its first price: at most 1 %.
    const val NIVEAU_VORKURS = 0.01

    // Mean ratio z/h over all prices of z for which h has a price at most five minutes away, and their number.
    fun priceLevelRatio(h: List<Candle>, z: List<Candle>): Pair<Double, Int> {
        if (h.isEmpty() || z.isEmpty()) return 1.0 to 0
        val verhaeltnisse = ArrayList<Double>()
        for (c in z) {
            var lo = 0
            var hi = h.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (h[m].t < c.t) lo = m + 1 else hi = m }
            val nah = listOfNotNull(h.getOrNull(lo - 1), h.getOrNull(lo)).minByOrNull { abs(it.t - c.t) } ?: continue
            if (abs(nah.t - c.t) <= NIVEAU_NAH_MS && nah.close > 0 && c.close > 0) verhaeltnisse += c.close / nah.close
        }
        return (if (verhaeltnisse.isEmpty()) 1.0 else meanOf(verhaeltnisse)) to verhaeltnisse.size
    }

    private const val NIVEAU_NAH_MS = 5 * 60_000L

    // Fills the gaps of the leading series lead with the prices of the series fuell: time before the first and after the last price of lead
    // and trading gaps in between (Ticks.grenze). A fill price whose level at the edge of the gap deviates more than NIVEAU_RAND from the neighbour
    // stays out. Both trading windows (heimat and zweit) frame the axis.
    private fun fillSeriesGaps(lead: Series, fuell: Series, zone: ZoneId, heimat: Series, zweit: Series): Series {
        val h = lead.candles
        val z = fuell.candles
        fun dayOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        fun nearestValue(a: Double, b: Double) = a > 0 && b > 0 && abs(a / b - 1.0) <= NIVEAU_RAND
        val erster = h.first().t
        val letzter = h.last().t
        val tagLead = dayOf(erster)
        var davor = z.filter { it.t < erster - RAND_MS && dayOf(it.t) == tagLead }
        // [01.12.] Pre-prices only up to 1 % from the first price of the leading series: otherwise the chart starts with a plinth and jumps
        // vertically when the home exchange opens (Novo Nordisk: Frankfurt 36,8 versus Copenhagen 37,69). Then the day starts with the leading series.
        if (davor.isNotEmpty() && abs(davor.last().close / h.first().close - 1.0) > NIVEAU_VORKURS) davor = emptyList()
        var danach = z.filter { it.t > letzter + RAND_MS }
        if (danach.isNotEmpty() && !nearestValue(danach.first().close, h.last().close)) danach = emptyList()
        // Trading gaps in the middle of the home series (after-hours of the home venue: close at 18:02, next trade at 20:58 UTC, in between
        // the German venues keep trading) are filled by the German prices; while the home venue trades densely, it alone counts.
        // Without this the line drew a straight segment over three hours (Badger Meter, 28.11.2026).
        val innen = ArrayList<Candle>()
        val luecke = Ticks.limitOf(h.map { it.t })
        for (i in 1 until h.size) {
            val a = h[i - 1].t
            val b = h[i].t
            if (b - a > luecke) {
                val stueck = z.filter { it.t > a + RAND_MS && it.t < b - RAND_MS }
                if (stueck.isNotEmpty() && nearestValue(stueck.first().close, h[i - 1].close) && nearestValue(stueck.last().close, h[i].close)) innen += stueck
            }
        }
        if (davor.isEmpty() && danach.isEmpty() && innen.isEmpty()) return lead
        val kerzen: List<Candle> = davor + (if (innen.isEmpty()) h else (h + innen).sortedBy { it.t }) + danach
        // Trading windows: only those that fit their prices (at night Yahoo often already reports the next day for the
        // home venue); the prices themselves always lie in the window. If none fits: spread evenly.
        val fenster = listOf(heimat, zweit).filter { it.fensterPasst }
        if (fenster.isEmpty()) return Series(kerzen)
        val start = minOf(fenster.minOf { it.dayStart }, kerzen.first().t)
        val ende = maxOf(fenster.maxOf { it.dayEnd }, kerzen.last().t)
        return Series(kerzen, start, ende)
    }

    // Suffixes of the German trading venues at Yahoo: Xetra, Stuttgart, Frankfurt, Munich, Duesseldorf, Hamburg,
    // Hanover, Berlin. The code before it is the same at all venues.
    private val ENDUNGEN = listOf(".DE", ".SG", ".F", ".MU", ".DU", ".HM", ".HA", ".BE")

    // The same stock at the other German trading venues (0.77). At a single venue there are often only
    // two or three trades in the morning; together the venues yield a dense history of real prices.
    fun siblingListings(symbol: String): List<String> {
        val endung = ENDUNGEN.firstOrNull { symbol.endsWith(it) } ?: return emptyList()
        val stamm = symbol.removeSuffix(endung)
        if (stamm.isEmpty()) return emptyList()
        return ENDUNGEN.filter { it != endung }.map { stamm + it }
    }

    // If a venue's mean price deviates further from the main venue, it is not the same stock.
    const val PLATZ_GLEICH = 0.02

    // Single prices of a venue that break out by more than 0.5 % against both neighbours of the merged series and return immediately are
    // bid-ask jumps between venues (Frankfurt 156,2 between Stuttgart 154,9), not a price: they produced spikes in the day chart.
    const val PLATZ_SPITZE = 0.005

    // ... and only if predecessor and successor are at most 20 minutes apart.
    const val PLATZ_SPITZE_ABSTAND = 20 * 60_000L

    private fun meanOf(werte: List<Double>): Double {
        val s = werte.sorted()
        return if (s.isEmpty()) Double.NaN else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // [01.12.] A price of a venue that lies more than 1 % off the mean price of the other venues in the same time window (ten minutes
    // before and after, at least three prices) is dropped. Before the home venue opens, the German venues trade with
    // single trades: one venue still reports yesterday's closing price (Munich 37,42 versus Frankfurt 36,80), another a
    // wrong price (Stuttgart 36,28). The average per time step in vereine turned this into the first prices of the day far off the history
    // (Novo Nordisk, 01.12.2026). The comparison uses all prices of the other venues, including those that are dropped themselves.
    const val PLATZ_ABWEICHUNG = 0.01
    const val PLATZ_FENSTER_MS = 10 * 60_000L
    const val PLATZ_MIN_VERGLEICH = 3

    fun dropVenueOutliers(plaetze: List<List<Candle>>): List<List<Candle>> {
        if (plaetze.size < 2) return plaetze
        return plaetze.mapIndexed { i, kurse ->
            val behalten = kurse.filter { c ->
                val vergleich = ArrayList<Double>()
                for ((j, andere) in plaetze.withIndex()) {
                    if (j == i) continue
                    for (x in andere) if (abs(x.t - c.t) <= PLATZ_FENSTER_MS) vergleich += x.close
                }
                vergleich.size < PLATZ_MIN_VERGLEICH || abs(c.close / meanOf(vergleich) - 1.0) <= PLATZ_ABWEICHUNG
            }
            if (behalten.size == kurse.size) kurse else behalten
        }
    }

    // From this gap in the history of the main venue on, another venue fills the gap (30 minutes).
    const val PLATZ_LUECKE_MS = 30 * 60_000L

    // Prices of several trading venues of the same stock into one series. [01.12.] No longer averaged: exactly one venue counts per period, otherwise
    // jumps arise from alternating venues with different levels. The main venue of the series is haupt (the secondary listing, preferably Frankfurt),
    // as long as it has at least 60 % of the prices of the densest venue, otherwise the venue with the most prices. Other venues only fill
    // gaps of the main venue (before the first price, after the last, over PLATZ_LUECKE_MS), per gap the venue with the most prices in it and
    // only if its level at the edge of the gap matches the neighbour within PLATZ_ABWEICHUNG. A venue whose mean price deviates by more than
    // PLATZ_GLEICH from haupt stays out (without prices at the main venue, the venue with the most prices counts as reference).
    fun uniteCandles(haupt: List<Candle>, weitere: List<List<Candle>>): List<Candle> {
        fun plausibleValue(l: List<Candle>) = l.filter { it.close.isFinite() && it.close > 0 }
        val h = plausibleValue(haupt)
        val w = weitere.map { plausibleValue(it) }.filter { it.isNotEmpty() }
        if (w.isEmpty()) return h
        val bezug = meanOf((if (h.isNotEmpty()) h else w.maxByOrNull { it.size }!!).map { it.close })
        val passend = w.filter { abs(meanOf(it.map { c -> c.close }) / bezug - 1.0) <= PLATZ_GLEICH }
        if (passend.isEmpty()) return h
        val alle = dropVenueOutliers(listOf(h) + passend).map { l -> l.sortedBy { it.t } }
        val meiste = alle.maxOf { it.size }
        if (meiste == 0) return emptyList()
        val primaer = alle[0].takeIf { it.isNotEmpty() && it.size * 10 >= meiste * 6 } ?: alle.maxByOrNull { it.size }!!
        val rest = alle.filter { it !== primaer && it.isNotEmpty() }
        if (rest.isEmpty()) return primaer
        val luecken = ArrayList<Pair<Long, Long>>()
        luecken += Long.MIN_VALUE to primaer.first().t
        for (i in 1 until primaer.size) if (primaer[i].t - primaer[i - 1].t > PLATZ_LUECKE_MS) luecken += primaer[i - 1].t to primaer[i].t
        luecken += primaer.last().t to Long.MAX_VALUE
        val dazu = ArrayList<Candle>()
        for ((von, bis) in luecken) {
            val stueck = rest.map { l -> l.filter { it.t > von && it.t < bis } }.maxByOrNull { it.size } ?: continue
            if (stueck.isEmpty()) continue
            val davor = primaer.lastOrNull { it.t <= von }
            val danach = primaer.firstOrNull { it.t >= bis }
            fun fitsTo(a: Double, b: Candle?) = b == null || abs(a / b.close - 1.0) <= PLATZ_ABWEICHUNG
            if (fitsTo(stueck.first().close, davor) && fitsTo(stueck.last().close, danach)) dazu += stueck
        }
        return (primaer + dazu).sortedBy { it.t }.distinctBy { it.t }
    }

    // Distance to the home prices from which a price of the secondary listing counts as a time of its own (one minute).
    private const val RAND_MS = 60_000L
}
