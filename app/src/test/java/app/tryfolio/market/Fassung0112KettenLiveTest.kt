package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import app.tryfolio.engine.Quellenwahl

// Chains of prices, histories, crypto, currencies and news (main source and fallback paths). Procedure and switches: KettenLiveBasis.
class Fassung0112KettenLiveTest : KettenLiveBasis() {

    // ------------------------------------------------------------ Price, history and extras at Yahoo

    @Test fun priceQuoteOf() {
        assumeTrue(activeOnes("kurs"))
        for (s in listOf("AAPL", "SAP.DE", "NOVO-B.CO", "EUNL.DE", "SPY", "^GSPC", "GC=F", "BTC-USD", "EURUSD=X")) {
            liveProbe("kurs", "yahoo-chart $s") { priceQuoteOf(api.chartQuote(s)) }
        }
        liveProbe("kurs", "yahoo-batch AAPL SAP.DE NOVO-B.CO") {
            val m = api.quotesBatchOnly(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (m.size < 3) throw Unplausibel("nur ${m.keys}")
            m.values.joinToString("; ") { priceQuoteOf(it) }
        }
        // Fallback host: query1 delivers 503, query2 must answer
        liveProbe("kurs", "yahoo-Ersatzhost query2 (query1 erzwungen 503) AAPL") {
            withForced(setOf("query1.finance.yahoo.com")) { runBlocking { priceQuoteOf(api.chartQuote("AAPL")) } }
        }
        liveProbe("kurs", "yahoo-Kette quotes AAPL SAP.DE NOVO-B.CO") {
            val m = api.quotes(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (m.size < 3) throw Unplausibel("nur ${m.keys}")
            m.values.joinToString("; ") { priceQuoteOf(it) }
        }
        liveProbe("kurs", "yahoo-candles AAPL 1y 1d") { seriesOf(api.candles("AAPL", "1y", "1d"), 200) }
        liveProbe("kurs", "yahoo-candles SAP.DE 1mo 1d") { seriesOf(api.candles("SAP.DE", "1mo", "1d"), 15) }
        liveProbe("kurs", "yahoo-candles AAPL max 1wk (ganze Geschichte seit 1980)") {
            val s = api.candles("AAPL", "max", "1wk")
            if (s.candles.first().t > 0L + 400L * 86_400_000L * 30) throw Unplausibel("Start ${timeOf(s.candles.first().t)}")
            seriesOf(s, 2000)
        }
        liveProbe("kurs", "yahoo-candles NOVO-B.CO 5y 1wk") { seriesOf(api.candles("NOVO-B.CO", "5y", "1wk"), 200) }
        liveProbe("kurs", "yahoo-candles AAPL 1d 5m (Intraday)") { seriesOf(api.candles("AAPL", "5d", "5m"), 50) }
        liveProbe("kurs", "yahoo-candlesBetween EUNL.DE") {
            val bis = System.currentTimeMillis() / 1000
            seriesOf(api.candlesBetween("EUNL.DE", bis - 120 * 86_400L, bis, "1d"), 40)
        }
        liveProbe("kurs", "yahoo-Dividenden AAPL 1y") {
            val d = api.dividends("AAPL", "1y")
            if (d.isEmpty()) throw Unplausibel("keine")
            "${d.size} Ex-Tage, letzter ${timeOf(d.last().exDate)} ${d.last().amount}"
        }
        liveProbe("kurs", "yahoo-Dividenden SAP.DE gesamt") {
            val d = api.allDividends("SAP.DE", System.currentTimeMillis() / 1000)
            if (d.size < 5) throw Unplausibel("${d.size}")
            "${d.size} Ex-Tage, letzter ${timeOf(d.last().exDate)} ${d.last().amount}"
        }
        liveProbe("kurs", "yahoo-Splits NVDA 10y") {
            val s = api.splits("NVDA", "10y")
            if (s.isNullOrEmpty()) throw Unplausibel("keine")
            "${s.size} Splits, letzter ${timeOf(s.last().t)} ${s.last().text}"
        }
        liveProbe("kurs", "yahoo-Kennzahlen AAPL SAP.DE NOVO-B.CO") {
            val k = api.metricsFor(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (k.size < 3 || k.values.any { it.isEmpty() }) throw Unplausibel("nur ${k.mapValues { it.value.size }}")
            k.entries.joinToString("; ") { (s, m) -> "$s KGV ${m["trailingPE"]}" }
        }
        liveProbe("kurs", "yahoo-Analysten AAPL") { api.analystSituation("AAPL")?.let { "ok $it".take(120) } }
        liveProbe("kurs", "yahoo-Halter AAPL") { api.holdersOf("AAPL")?.let { "ok" } }
        liveProbe("kurs", "yahoo-Profil AAPL") { api.profile("AAPL")?.let { "ok ${it.industry} ${it.sector}" } }
        liveProbe("kurs", "yahoo-Profil NOVO-B.CO") { api.profile("NOVO-B.CO")?.let { "ok ${it.industry} ${it.sector}" } }
        liveProbe("kurs", "yahoo-Profil SAP.DE") { api.profile("SAP.DE")?.let { "ok ${it.industry} ${it.sector}" } }
        liveProbe("kurs", "yahoo-ETF-Bestand SPY") { api.etfHoldings("SPY")?.let { "ok ${it.positionen.size} Positionen" } }
        liveProbe("kurs", "yahoo-ETF-Bestand EUNL.DE") { api.etfHoldings("EUNL.DE")?.let { "ok ${it.positionen.size} Positionen" } }
        liveProbe("kurs", "yahoo-Optionskette AAPL") {
            val o = api.optionChain("AAPL", 2) ?: throw Unplausibel("keine Kette")
            "Kurs ${o.first}, ${o.second.size} Kontrakte"
        }
        liveProbe("kurs", "yahoo-Trend US") { api.trending("US").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        liveProbe("kurs", "yahoo-Screener day_gainers") { api.screener("day_gainers").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        liveProbe("kurs", "yahoo-Aehnliche AAPL") { api.similarStocks("AAPL").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        liveProbe("kurs", "yahoo-Branche") { api.sectorRawJson("technology", false)?.let { "ok ${it.length} Zeichen" } }
    }

    // ------------------------------------------------------------ Fallback paths behind Yahoo (Yahoo switched off)

    @Test fun fallbackFor() {
        assumeTrue(activeOnes("ersatz"))
        // Without an entered contact address the app does not fetch from the SEC: this chain checks the fallback paths without SEC (sec: own chain)
        Browserkennung.secKontakt = ""
        // cboe off: the chain should run without this stage
        withSourceOff(setOf("yahoo", "cboe")) {
            // Quellenwahl.setzen switches Yahoo off: no fetch to yahoo.com, the chain asks the next stage
            liveProbe("ersatz", "ohne Yahoo: Kurs AAPL (US-Aktie, Rangfolge Finnhub Massive Tiingo Twelve, alle mit Schluessel)") { priceQuoteOf(api.quotes(listOf("AAPL"))["AAPL"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs SAP.DE (EU-Aktie, Rangfolge Yahoo, Eigene Datei)") { priceQuoteOf(api.quotes(listOf("SAP.DE"))["SAP.DE"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs NOVO-B.CO (EU-Aktie)") { priceQuoteOf(api.quotes(listOf("NOVO-B.CO"))["NOVO-B.CO"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs SPY (ETF USA)") { priceQuoteOf(api.quotes(listOf("SPY"))["SPY"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs EUNL.DE (ETF Europa)") { priceQuoteOf(api.quotes(listOf("EUNL.DE"))["EUNL.DE"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs ^GSPC (Index)") { priceQuoteOf(api.quotes(listOf("^GSPC"))["^GSPC"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs GC=F (Rohstoff)") { priceQuoteOf(api.quotes(listOf("GC=F"))["GC=F"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs BTC-USD (Kraken, dann Binance)") { priceQuoteOf(api.quotes(listOf("BTC-USD"))["BTC-USD"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs BTC-EUR (Kraken, dann Binance)") { priceQuoteOf(api.quotes(listOf("BTC-EUR"))["BTC-EUR"]) }
            liveProbe("ersatz", "ohne Yahoo: Kurs EURUSD=X (EZB, dann Frankfurter)") { priceQuoteOf(api.quotes(listOf("EURUSD=X"))["EURUSD=X"], 8) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf AAPL 1y 1d") { seriesOf(api.candles("AAPL", "1y", "1d"), 200) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf SAP.DE 1y 1d") { seriesOf(api.candles("SAP.DE", "1y", "1d"), 200) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf BTC-USD 1mo 1d (Kraken)") { seriesOf(api.candles("BTC-USD", "1mo", "1d"), 20) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf BTC-EUR 1y 1d (Kraken, Binance)") { seriesOf(api.candles("BTC-EUR", "1y", "1d"), 200) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf BTC-USD 5d 15m Intraday") { seriesOf(api.candles("BTC-USD", "5d", "15m"), 100) }
            liveProbe("ersatz", "ohne Yahoo: Verlauf EURUSD=X 1mo 1d (Frankfurter)") { seriesOf(api.candles("EURUSD=X", "1mo", "1d"), 15, 8) }
            liveProbe("ersatz", "ohne Yahoo: Dividenden AAPL (Massive, Tiingo mit Schluessel)") {
                api.dividends("AAPL", "1y").takeIf { it.isNotEmpty() }?.let { "${it.size}" }
            }
            liveProbe("ersatz", "ohne Yahoo: Splits NVDA (Tiingo mit Schluessel)") { api.splits("NVDA", "10y")?.takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
            liveProbe("ersatz", "ohne Yahoo: Suche bitcoin (CoinGecko)") {
                val h = api.search("bitcoin")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
            liveProbe("ersatz", "ohne Yahoo: Suche sap (Katalog)") {
                val h = api.search("sap")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
        }
    }


    // ------------------------------------------------------------ Moscow Exchange and archive state

    @Test fun moex() {
        assumeTrue(activeOnes("moex"))
        Browserkennung.secKontakt = ""
        liveProbe("moex", "MOEX Kurs SBER (iss.moex.com)") { priceQuoteOf(api.externalQuotes(listOf("MOEX:SBER"))["MOEX:SBER"]) }
        liveProbe("moex", "MOEX Verlauf SBER 1mo 1d", 400) { seriesOf(api.candles("MOEX:SBER", "1mo", "1d"), 10) }
        liveProbe("moex", "MOEX Suche Sberbank", 400) {
            val h = api.search("Sberbank")
            h.firstOrNull { it.symbol.startsWith("MOEX:") }?.let { "${h.size} Treffer, ${it.symbol}" }
        }
        liveProbe("moex", "MOEX erzwungen 503 -> Archivstand ueber Yahoo SBER.ME", 400) {
            withForced(setOf("iss.moex.com")) { runBlocking { priceQuoteOf(api.externalQuotes(listOf("MOEX:SBER"))["MOEX:SBER"], 10) } }
        }
    }

    // ------------------------------------------------------------ Crypto without key, each provider separately

    @Test fun cryptoOf() {
        assumeTrue(activeOnes("krypto"))
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { u, k -> api.buildRequest(u, k) }
        for (a in KryptoFreiKurse.Anbieter.values()) {
            // Own source with exactly one stage, so that the provider is not covered by another stage
            val q = KryptoFreiQuelle(listOf(KryptoFreiStufe(a, abruf)))
            val paare = if ("USD" in a.waehrungen) listOf("BTC-USD", "ETH-EUR") else listOf("BTC-EUR", "ETH-EUR")
            for (p in paare) {
                liveProbe("krypto", "${a.anzeige} Kurs $p") { priceQuoteOf(q.pricesOf(listOf(p))[p], 1) }
                liveProbe("krypto", "${a.anzeige} Verlauf $p 1mo 1d") { seriesOf(q.candlesFor(p, "1mo", "1d"), 20, 2) }
            }
            liveProbe("krypto", "${a.anzeige} Intraday BTC-EUR 5d 15m") { seriesOf(q.candlesFor("BTC-EUR", "5d", "15m"), 100, 1) }
        }
        // The app's chain (Kraken before Binance), both switched on
        liveProbe("krypto", "Kette freiKrypto BTC-EUR") { priceQuoteOf(api.freiKrypto.pricesOf(listOf("BTC-EUR"))["BTC-EUR"], 1) }
        // Fallback path: Kraken forced 503, Binance must take over
        liveProbe("krypto", "Kette freiKrypto BTC-EUR, Kraken erzwungen 503 -> Binance") {
            withForced(setOf("api.kraken.com")) { runBlocking { priceQuoteOf(KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { KryptoFreiStufe(it, abruf) }).pricesOf(listOf("BTC-EUR"))["BTC-EUR"], 1) } }
        }
        liveProbe("krypto", "Kette freiKrypto BTC-USD, Kraken erzwungen 503 (Binance fuehrt kein USD)") {
            withForced(setOf("api.kraken.com")) { runBlocking { priceQuoteOf(KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { KryptoFreiStufe(it, abruf) }).pricesOf(listOf("BTC-USD"))["BTC-USD"], 1) } }
        }
        liveProbe("krypto", "CoinGecko Suche bitcoin") {
            val a = api.buildRequest(SecRueckfall.COINGECKO_SUCHE + "bitcoin")
            if (!a.ok) throw Unplausibel("HTTP ${a.code}")
            val t = SecRueckfall.coinSearchHits(SecRueckfall.parseCoinSearch(a.text.orEmpty()))
            if (t.isEmpty()) throw Unplausibel("keine Treffer")
            "${t.size}: ${t.take(3).map { it.symbol }}"
        }
    }

    // ------------------------------------------------------------ Currencies

    @Test fun forexRates() {
        assumeTrue(activeOnes("devisen"))
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { u, k -> api.buildRequest(u, k) }
        val ezb = EzbQuelle(abruf)
        val frankfurter = FrankfurterQuelle(abruf)
        liveProbe("devisen", "EZB Referenzkurse (Tabelle)") {
            val m = ezb.exchangeRates()
            if (m.size < 20) throw Unplausibel("${m.size} Waehrungen")
            "${m.size} Waehrungen, USD ${m["USD"]}, CHF ${m["CHF"]}"
        }
        liveProbe("devisen", "EZB Kurs EURUSD=X") { priceQuoteOf(ezb.pricesOf(listOf("EURUSD=X"))["EURUSD=X"], 6) }
        liveProbe("devisen", "Frankfurter Kurs EURUSD=X") { priceQuoteOf(frankfurter.pricesOf(listOf("EURUSD=X"))["EURUSD=X"], 6) }
        liveProbe("devisen", "Frankfurter Verlauf EURUSD=X 1y 1d") { seriesOf(frankfurter.candlesFor("EURUSD=X", "1y", "1d"), 200, 6) }
        liveProbe("devisen", "Frankfurter Kurs USDCHF=X (Kreuz)") { priceQuoteOf(frankfurter.pricesOf(listOf("USDCHF=X"))["USDCHF=X"], 6) }
        liveProbe("devisen", "Frankfurter Wechselkurse") {
            val m = frankfurter.exchangeRates()
            if (m.size < 20) throw Unplausibel("${m.size}")
            "${m.size} Waehrungen"
        }
        liveProbe("devisen", "Yahoo EURUSD=X chart") { priceQuoteOf(api.chartQuote("EURUSD=X"), 6) }
        liveProbe("devisen", "EZB Frankfurter Ersatz: EZB erzwungen 503 -> Kette ohne Yahoo (Frankfurter)") {
            newRun()
            withForced(setOf("ecb.europa.eu")) {
                Quellenwahl.setTo(setOf("yahoo"))
                try { runBlocking { priceQuoteOf(api.quotes(listOf("EURUSD=X"))["EURUSD=X"], 6) } } finally { Quellenwahl.setTo(emptySet()) }
            }
        }
        liveProbe("devisen", "EZB Einlagesatz (data-api.ecb.europa.eu)") { api.ecbDepositRate()?.let { "${it.ratePct}% seit ${it.since}" } }
    }

    // ------------------------------------------------------------ Commodities: EIA spot and World Bank Pink Sheet

    @Test fun eia() {
        assumeTrue(activeOnes("eia"))
        // Spot prices with about one week delay: up to 14 days old counts as current
        for (s in listOf("CL=F", "BZ=F", "NG=F")) {
            liveProbe("eia", "EIA Spot Kurs $s", 180) {
                val q = api.eia.pricesOf(listOf(s))[s]
                if (q != null && q.exchange != EiaSpotKurse.NAME) throw Unplausibel("Quelle ${q.exchange}")
                priceQuoteOf(q, 14)
            }
        }
        liveProbe("eia", "EIA Spot Verlauf BZ=F 1y 1d", 180) { seriesOf(api.eia.candlesFor("BZ=F", "1y", "1d"), 200, 14) }
        liveProbe("eia", "EIA Spot schweigt fuer GC=F (kein Abruf)") {
            val von = prot.eintraege.size
            if (api.eia.pricesOf(listOf("GC=F", "AAPL")).isNotEmpty() || prot.eintraege.size != von) throw Unplausibel("Antwort oder Abruf")
            "ok, kein Abruf"
        }
        // Yahoo forced off: the chain must arrive at the EIA
        liveProbe("eia", "ohne Yahoo: Kurs CL=F (EIA Spot)", 240) {
            withForced(setOf("query1.finance.yahoo.com", "query2.finance.yahoo.com")) {
                val q = runBlocking { api.quotes(listOf("CL=F"))["CL=F"] }
                if (q?.exchange != EiaSpotKurse.NAME) throw Unplausibel("Quelle ${q?.exchange}")
                priceQuoteOf(q, 14)
            }
        }
    }

    @Test fun pinksheet() {
        assumeTrue(activeOnes("pinksheet"))
        // Monthly average: the last month may lie back up to 70 days (publication on the second business day of the following month)
        for (s in listOf("GC=F", "HG=F", "KC=F", "ZW=F")) {
            liveProbe("pinksheet", "Pink Sheet Monatsverlauf $s 5y 1mo", 240) { seriesOf(api.pinkSheet.candlesFor(s, "5y", "1mo"), 40, 70) }
        }
        liveProbe("pinksheet", "Pink Sheet schweigt fuer CL=F und Tagesverlauf") {
            if (api.pinkSheet.candlesFor("CL=F", "5y", "1mo").candles.isNotEmpty() || api.pinkSheet.candlesFor("GC=F", "1y", "1d").candles.isNotEmpty()) throw Unplausibel("Antwort")
            "ok"
        }
    }

    // ------------------------------------------------------------ Bundesbank: term structure of federal securities

    // Chain: Marktkurven.bundesbankUrl (BBSIS, Svensson term structure, daily values, CSV) via the app's ordinary fetch,
    // like AppState.zinskurven; evaluation via Marktkurven.bundesbankCurves. A check page (redirect to a challenge) counts
    // as blocked: the run no longer asks the domain afterwards and the finding is "gesperrt" (blocked).
    @Test fun bundesbank() {
        assumeTrue(activeOnes("bundesbank"))
        liveProbe("bundesbank", "Zinsstruktur Bundeswertpapiere BBSIS (14 Tage, alle Laufzeiten)", 180) {
            val ab = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(14).toString()
            val a = runBlocking { api.buildRequest(app.tryfolio.engine.Marktkurven.bundesbankUrl(ab), mapOf("Accept" to "text/csv")) }
            val text = a.text.orEmpty()
            if (text.trimStart().startsWith("<") || a.code == 303) throw Unplausibel("Pruefseite statt Daten")
            if (!a.ok) throw Unplausibel("HTTP ${a.code}")
            val kurven = app.tryfolio.engine.Marktkurven.bundesbankCurves(text)
            if (kurven.isEmpty()) throw Unplausibel("keine Kurve gelesen")
            val l = kurven.last()
            if (l.punkte.size < 6) throw Unplausibel("nur ${l.punkte.size} Laufzeiten")
            val zehn = l.punkte.minByOrNull { kotlin.math.abs(it.tage - 3_650) }?.let { "10J ${it.wert}" }.orEmpty()
            val alter = (System.currentTimeMillis() / 86_400_000L) - l.tag
            val beleg = "${kurven.size} Tage, letzte ${timeOf(l.tag * 86_400_000L)}, ${l.punkte.size} Laufzeiten, $zehn"
            if (alter > 10) throw Veraltet(beleg)
            beleg
        }
    }

    // ------------------------------------------------------------ News

    @Test fun news() {
        assumeTrue(activeOnes("news"))
        liveProbe("news", "yahoo-RSS AAPL en") { api.news("AAPL", "en").takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${timeOf(it.first().published)}" } }
        liveProbe("news", "yahoo-RSS SAP.DE de") { api.news("SAP.DE", "de").takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${timeOf(it.first().published)}" } }
        liveProbe("news", "Google News AAPL en") {
            val b = api.feedBytes(Rss.googleNewsSearchUrl("\"Apple\"", false)) ?: throw Unplausibel("keine Antwort")
            val l = Rss.readFrom(Rss.text(b), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)
            l.takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${timeOf(it.maxOf { e -> e.zeit })}" }
        }
        liveProbe("news", "Google News SAP de") {
            val b = api.feedBytes(Rss.googleNewsSearchUrl("\"SAP\"", true)) ?: throw Unplausibel("keine Antwort")
            val l = Rss.readFrom(Rss.text(b), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)
            l.takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${timeOf(it.maxOf { e -> e.zeit })}" }
        }
    }

    // ------------------------------------------------------------ Fallback paths via the SEC (random address @example.org as in the app)

    @Test fun sec() {
        assumeTrue(activeOnes("sec"))
        withSourceOff(setOf("yahoo")) {
            liveProbe("sec", "ohne Yahoo: Suche apple (SEC-Kuerzelliste)") {
                val h = api.search("apple")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
            liveProbe("sec", "ohne Yahoo: Kennzahlen AAPL (SEC-Abschluesse)") {
                val k = api.secRueckfall.signalTally("AAPL", 200.0) ?: throw Unplausibel("keine Rechnung")
                "ok $k".take(140)
            }
            liveProbe("sec", "ohne Yahoo: Nachrichten AAPL (SEC 8-K)") {
                val n = api.secRueckfall.parseEightKFeed("AAPL", false)
                if (n.isEmpty()) throw Unplausibel("keine")
                "${n.size}: ${n.first().title} ${timeOf(n.first().published)}"
            }
            liveProbe("sec", "ohne Yahoo: Trend (CoinGecko, Wikipedia)") {
                val t = api.secRueckfall.trend("en")
                if (t.isEmpty()) throw Unplausibel("keine")
                "${t.size}: ${t.take(5)}"
            }
        }
        liveProbe("sec", "SEC 8-K AAPL (Ersatz hinter Yahoo, ohne Abschalter)") {
            val n = api.secRueckfall.parseEightKFeed("AAPL", false)
            n.takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.first().title} ${timeOf(it.first().published)}" }
        }
    }
}
