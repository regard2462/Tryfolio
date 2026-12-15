package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import app.tryfolio.engine.Quellenwahl

// Ketten der Kurse, Verlaeufe, Krypto, Devisen und Nachrichten (Hauptquelle und Ersatzwege). Ablauf und Schalter: KettenLiveBasis.
class Fassung0112KettenLiveTest : KettenLiveBasis() {

    // ------------------------------------------------------------ Kurs, Verlauf und Beiwerk bei Yahoo

    @Test fun kurs() {
        assumeTrue(aktiv("kurs"))
        for (s in listOf("AAPL", "SAP.DE", "NOVO-B.CO", "EUNL.DE", "SPY", "^GSPC", "GC=F", "BTC-USD", "EURUSD=X")) {
            probe("kurs", "yahoo-chart $s") { kurs(api.chartQuote(s)) }
        }
        probe("kurs", "yahoo-batch AAPL SAP.DE NOVO-B.CO") {
            val m = api.quotesBatchOnly(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (m.size < 3) throw Unplausibel("nur ${m.keys}")
            m.values.joinToString("; ") { kurs(it) }
        }
        // Ersatzhost: query1 liefert 503, query2 muss antworten
        probe("kurs", "yahoo-Ersatzhost query2 (query1 erzwungen 503) AAPL") {
            mitErzwungen(setOf("query1.finance.yahoo.com")) { runBlocking { kurs(api.chartQuote("AAPL")) } }
        }
        probe("kurs", "yahoo-Kette quotes AAPL SAP.DE NOVO-B.CO") {
            val m = api.quotes(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (m.size < 3) throw Unplausibel("nur ${m.keys}")
            m.values.joinToString("; ") { kurs(it) }
        }
        probe("kurs", "yahoo-candles AAPL 1y 1d") { reihe(api.candles("AAPL", "1y", "1d"), 200) }
        probe("kurs", "yahoo-candles SAP.DE 1mo 1d") { reihe(api.candles("SAP.DE", "1mo", "1d"), 15) }
        probe("kurs", "yahoo-candles AAPL max 1wk (ganze Geschichte seit 1980)") {
            val s = api.candles("AAPL", "max", "1wk")
            if (s.candles.first().t > 0L + 400L * 86_400_000L * 30) throw Unplausibel("Start ${zeit(s.candles.first().t)}")
            reihe(s, 2000)
        }
        probe("kurs", "yahoo-candles NOVO-B.CO 5y 1wk") { reihe(api.candles("NOVO-B.CO", "5y", "1wk"), 200) }
        probe("kurs", "yahoo-candles AAPL 1d 5m (Intraday)") { reihe(api.candles("AAPL", "5d", "5m"), 50) }
        probe("kurs", "yahoo-candlesBetween EUNL.DE") {
            val bis = System.currentTimeMillis() / 1000
            reihe(api.candlesBetween("EUNL.DE", bis - 120 * 86_400L, bis, "1d"), 40)
        }
        probe("kurs", "yahoo-Dividenden AAPL 1y") {
            val d = api.dividends("AAPL", "1y")
            if (d.isEmpty()) throw Unplausibel("keine")
            "${d.size} Ex-Tage, letzter ${zeit(d.last().exDate)} ${d.last().amount}"
        }
        probe("kurs", "yahoo-Dividenden SAP.DE gesamt") {
            val d = api.dividendsGesamt("SAP.DE", System.currentTimeMillis() / 1000)
            if (d.size < 5) throw Unplausibel("${d.size}")
            "${d.size} Ex-Tage, letzter ${zeit(d.last().exDate)} ${d.last().amount}"
        }
        probe("kurs", "yahoo-Splits NVDA 10y") {
            val s = api.splits("NVDA", "10y")
            if (s.isNullOrEmpty()) throw Unplausibel("keine")
            "${s.size} Splits, letzter ${zeit(s.last().t)} ${s.last().text}"
        }
        probe("kurs", "yahoo-Kennzahlen AAPL SAP.DE NOVO-B.CO") {
            val k = api.kennzahlen(listOf("AAPL", "SAP.DE", "NOVO-B.CO"))
            if (k.size < 3 || k.values.any { it.isEmpty() }) throw Unplausibel("nur ${k.mapValues { it.value.size }}")
            k.entries.joinToString("; ") { (s, m) -> "$s KGV ${m["trailingPE"]}" }
        }
        probe("kurs", "yahoo-Analysten AAPL") { api.analysten("AAPL")?.let { "ok $it".take(120) } }
        probe("kurs", "yahoo-Halter AAPL") { api.halter("AAPL")?.let { "ok" } }
        probe("kurs", "yahoo-Profil AAPL") { api.profile("AAPL")?.let { "ok ${it.industry} ${it.sector}" } }
        probe("kurs", "yahoo-Profil NOVO-B.CO") { api.profile("NOVO-B.CO")?.let { "ok ${it.industry} ${it.sector}" } }
        probe("kurs", "yahoo-Profil SAP.DE") { api.profile("SAP.DE")?.let { "ok ${it.industry} ${it.sector}" } }
        probe("kurs", "yahoo-ETF-Bestand SPY") { api.etfBestand("SPY")?.let { "ok ${it.positionen.size} Positionen" } }
        probe("kurs", "yahoo-ETF-Bestand EUNL.DE") { api.etfBestand("EUNL.DE")?.let { "ok ${it.positionen.size} Positionen" } }
        probe("kurs", "yahoo-Optionskette AAPL") {
            val o = api.optionskette("AAPL", 2) ?: throw Unplausibel("keine Kette")
            "Kurs ${o.first}, ${o.second.size} Kontrakte"
        }
        probe("kurs", "yahoo-Trend US") { api.trending("US").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        probe("kurs", "yahoo-Screener day_gainers") { api.screener("day_gainers").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        probe("kurs", "yahoo-Aehnliche AAPL") { api.aehnliche("AAPL").takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.take(3)}" } }
        probe("kurs", "yahoo-Branche") { api.brancheRoh("technology", false)?.let { "ok ${it.length} Zeichen" } }
    }

    // ------------------------------------------------------------ Ersatzwege hinter Yahoo (Yahoo abgeschaltet)

    @Test fun ersatz() {
        assumeTrue(aktiv("ersatz"))
        // Ohne eingetragene Kontaktadresse ruft die App die SEC nicht ab: diese Kette prueft die Ersatzwege ohne SEC (sec: eigene Kette)
        Browserkennung.secKontakt = ""
        // cboe aus: die Kette soll ohne diese Stufe laufen
        mitAus(setOf("yahoo", "cboe")) {
            // Quellenwahl.setzen schaltet Yahoo ab: kein Abruf an yahoo.com, die Kette fragt die naechste Stufe
            probe("ersatz", "ohne Yahoo: Kurs AAPL (US-Aktie, Rangfolge Finnhub Massive Tiingo Twelve, alle mit Schluessel)") { kurs(api.quotes(listOf("AAPL"))["AAPL"]) }
            probe("ersatz", "ohne Yahoo: Kurs SAP.DE (EU-Aktie, Rangfolge Yahoo, Eigene Datei)") { kurs(api.quotes(listOf("SAP.DE"))["SAP.DE"]) }
            probe("ersatz", "ohne Yahoo: Kurs NOVO-B.CO (EU-Aktie)") { kurs(api.quotes(listOf("NOVO-B.CO"))["NOVO-B.CO"]) }
            probe("ersatz", "ohne Yahoo: Kurs SPY (ETF USA)") { kurs(api.quotes(listOf("SPY"))["SPY"]) }
            probe("ersatz", "ohne Yahoo: Kurs EUNL.DE (ETF Europa)") { kurs(api.quotes(listOf("EUNL.DE"))["EUNL.DE"]) }
            probe("ersatz", "ohne Yahoo: Kurs ^GSPC (Index)") { kurs(api.quotes(listOf("^GSPC"))["^GSPC"]) }
            probe("ersatz", "ohne Yahoo: Kurs GC=F (Rohstoff)") { kurs(api.quotes(listOf("GC=F"))["GC=F"]) }
            probe("ersatz", "ohne Yahoo: Kurs BTC-USD (Kraken, dann Binance)") { kurs(api.quotes(listOf("BTC-USD"))["BTC-USD"]) }
            probe("ersatz", "ohne Yahoo: Kurs BTC-EUR (Kraken, dann Binance)") { kurs(api.quotes(listOf("BTC-EUR"))["BTC-EUR"]) }
            probe("ersatz", "ohne Yahoo: Kurs EURUSD=X (EZB, dann Frankfurter)") { kurs(api.quotes(listOf("EURUSD=X"))["EURUSD=X"], 8) }
            probe("ersatz", "ohne Yahoo: Verlauf AAPL 1y 1d") { reihe(api.candles("AAPL", "1y", "1d"), 200) }
            probe("ersatz", "ohne Yahoo: Verlauf SAP.DE 1y 1d") { reihe(api.candles("SAP.DE", "1y", "1d"), 200) }
            probe("ersatz", "ohne Yahoo: Verlauf BTC-USD 1mo 1d (Kraken)") { reihe(api.candles("BTC-USD", "1mo", "1d"), 20) }
            probe("ersatz", "ohne Yahoo: Verlauf BTC-EUR 1y 1d (Kraken, Binance)") { reihe(api.candles("BTC-EUR", "1y", "1d"), 200) }
            probe("ersatz", "ohne Yahoo: Verlauf BTC-USD 5d 15m Intraday") { reihe(api.candles("BTC-USD", "5d", "15m"), 100) }
            probe("ersatz", "ohne Yahoo: Verlauf EURUSD=X 1mo 1d (Frankfurter)") { reihe(api.candles("EURUSD=X", "1mo", "1d"), 15, 8) }
            probe("ersatz", "ohne Yahoo: Dividenden AAPL (Massive, Tiingo mit Schluessel)") {
                api.dividends("AAPL", "1y").takeIf { it.isNotEmpty() }?.let { "${it.size}" }
            }
            probe("ersatz", "ohne Yahoo: Splits NVDA (Tiingo mit Schluessel)") { api.splits("NVDA", "10y")?.takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
            probe("ersatz", "ohne Yahoo: Suche bitcoin (CoinGecko)") {
                val h = api.search("bitcoin")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
            probe("ersatz", "ohne Yahoo: Suche sap (Katalog)") {
                val h = api.search("sap")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
        }
    }


    // ------------------------------------------------------------ Moskauer Boerse und Archivstand

    @Test fun moex() {
        assumeTrue(aktiv("moex"))
        Browserkennung.secKontakt = ""
        probe("moex", "MOEX Kurs SBER (iss.moex.com)") { kurs(api.externeKurse(listOf("MOEX:SBER"))["MOEX:SBER"]) }
        probe("moex", "MOEX Verlauf SBER 1mo 1d", 400) { reihe(api.candles("MOEX:SBER", "1mo", "1d"), 10) }
        probe("moex", "MOEX Suche Sberbank", 400) {
            val h = api.search("Sberbank")
            h.firstOrNull { it.symbol.startsWith("MOEX:") }?.let { "${h.size} Treffer, ${it.symbol}" }
        }
        probe("moex", "MOEX erzwungen 503 -> Archivstand ueber Yahoo SBER.ME", 400) {
            mitErzwungen(setOf("iss.moex.com")) { runBlocking { kurs(api.externeKurse(listOf("MOEX:SBER"))["MOEX:SBER"], 10) } }
        }
    }

    // ------------------------------------------------------------ Krypto ohne Schluessel, je Anbieter einzeln

    @Test fun krypto() {
        assumeTrue(aktiv("krypto"))
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { u, k -> api.anfrage(u, k) }
        for (a in KryptoFreiKurse.Anbieter.values()) {
            // Eigene Quelle mit genau einer Stufe, damit der Anbieter nicht von einer anderen Stufe vertreten wird
            val q = KryptoFreiQuelle(listOf(KryptoFreiStufe(a, abruf)))
            val paare = if ("USD" in a.waehrungen) listOf("BTC-USD", "ETH-EUR") else listOf("BTC-EUR", "ETH-EUR")
            for (p in paare) {
                probe("krypto", "${a.anzeige} Kurs $p") { kurs(q.kurse(listOf(p))[p], 1) }
                probe("krypto", "${a.anzeige} Verlauf $p 1mo 1d") { reihe(q.kerzen(p, "1mo", "1d"), 20, 2) }
            }
            probe("krypto", "${a.anzeige} Intraday BTC-EUR 5d 15m") { reihe(q.kerzen("BTC-EUR", "5d", "15m"), 100, 1) }
        }
        // Die Kette der App (Kraken vor Binance), beide eingeschaltet
        probe("krypto", "Kette freiKrypto BTC-EUR") { kurs(api.freiKrypto.kurse(listOf("BTC-EUR"))["BTC-EUR"], 1) }
        // Ersatzweg: Kraken erzwungen 503, Binance muss uebernehmen
        probe("krypto", "Kette freiKrypto BTC-EUR, Kraken erzwungen 503 -> Binance") {
            mitErzwungen(setOf("api.kraken.com")) { runBlocking { kurs(KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { KryptoFreiStufe(it, abruf) }).kurse(listOf("BTC-EUR"))["BTC-EUR"], 1) } }
        }
        probe("krypto", "Kette freiKrypto BTC-USD, Kraken erzwungen 503 (Binance fuehrt kein USD)") {
            mitErzwungen(setOf("api.kraken.com")) { runBlocking { kurs(KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { KryptoFreiStufe(it, abruf) }).kurse(listOf("BTC-USD"))["BTC-USD"], 1) } }
        }
        probe("krypto", "CoinGecko Suche bitcoin") {
            val a = api.anfrage(SecRueckfall.COINGECKO_SUCHE + "bitcoin")
            if (!a.ok) throw Unplausibel("HTTP ${a.code}")
            val t = SecRueckfall.coinTreffer(SecRueckfall.coinSuche(a.text.orEmpty()))
            if (t.isEmpty()) throw Unplausibel("keine Treffer")
            "${t.size}: ${t.take(3).map { it.symbol }}"
        }
    }

    // ------------------------------------------------------------ Devisen

    @Test fun devisen() {
        assumeTrue(aktiv("devisen"))
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { u, k -> api.anfrage(u, k) }
        val ezb = EzbQuelle(abruf)
        val frankfurter = FrankfurterQuelle(abruf)
        probe("devisen", "EZB Referenzkurse (Tabelle)") {
            val m = ezb.wechselkurse()
            if (m.size < 20) throw Unplausibel("${m.size} Waehrungen")
            "${m.size} Waehrungen, USD ${m["USD"]}, CHF ${m["CHF"]}"
        }
        probe("devisen", "EZB Kurs EURUSD=X") { kurs(ezb.kurse(listOf("EURUSD=X"))["EURUSD=X"], 6) }
        probe("devisen", "Frankfurter Kurs EURUSD=X") { kurs(frankfurter.kurse(listOf("EURUSD=X"))["EURUSD=X"], 6) }
        probe("devisen", "Frankfurter Verlauf EURUSD=X 1y 1d") { reihe(frankfurter.kerzen("EURUSD=X", "1y", "1d"), 200, 6) }
        probe("devisen", "Frankfurter Kurs USDCHF=X (Kreuz)") { kurs(frankfurter.kurse(listOf("USDCHF=X"))["USDCHF=X"], 6) }
        probe("devisen", "Frankfurter Wechselkurse") {
            val m = frankfurter.wechselkurse()
            if (m.size < 20) throw Unplausibel("${m.size}")
            "${m.size} Waehrungen"
        }
        probe("devisen", "Yahoo EURUSD=X chart") { kurs(api.chartQuote("EURUSD=X"), 6) }
        probe("devisen", "EZB Frankfurter Ersatz: EZB erzwungen 503 -> Kette ohne Yahoo (Frankfurter)") {
            neuerLauf()
            mitErzwungen(setOf("ecb.europa.eu")) {
                Quellenwahl.setzen(setOf("yahoo"))
                try { runBlocking { kurs(api.quotes(listOf("EURUSD=X"))["EURUSD=X"], 6) } } finally { Quellenwahl.setzen(emptySet()) }
            }
        }
        probe("devisen", "EZB Einlagesatz (data-api.ecb.europa.eu)") { api.ecbDepositRate()?.let { "${it.ratePct}% seit ${it.since}" } }
    }

    // ------------------------------------------------------------ Rohstoffe: EIA Spot und Pink Sheet der Weltbank

    @Test fun eia() {
        assumeTrue(aktiv("eia"))
        // Spotpreise mit rund einer Woche Verzug: bis 14 Tage alt gilt als aktuell
        for (s in listOf("CL=F", "BZ=F", "NG=F")) {
            probe("eia", "EIA Spot Kurs $s", 180) {
                val q = api.eia.kurse(listOf(s))[s]
                if (q != null && q.exchange != EiaSpotKurse.NAME) throw Unplausibel("Quelle ${q.exchange}")
                kurs(q, 14)
            }
        }
        probe("eia", "EIA Spot Verlauf BZ=F 1y 1d", 180) { reihe(api.eia.kerzen("BZ=F", "1y", "1d"), 200, 14) }
        probe("eia", "EIA Spot schweigt fuer GC=F (kein Abruf)") {
            val von = prot.eintraege.size
            if (api.eia.kurse(listOf("GC=F", "AAPL")).isNotEmpty() || prot.eintraege.size != von) throw Unplausibel("Antwort oder Abruf")
            "ok, kein Abruf"
        }
        // Yahoo erzwungen aus: die Kette muss bei der EIA ankommen
        probe("eia", "ohne Yahoo: Kurs CL=F (EIA Spot)", 240) {
            mitErzwungen(setOf("query1.finance.yahoo.com", "query2.finance.yahoo.com")) {
                val q = runBlocking { api.quotes(listOf("CL=F"))["CL=F"] }
                if (q?.exchange != EiaSpotKurse.NAME) throw Unplausibel("Quelle ${q?.exchange}")
                kurs(q, 14)
            }
        }
    }

    @Test fun pinksheet() {
        assumeTrue(aktiv("pinksheet"))
        // Monatsmittel: der letzte Monat darf bis zu 70 Tage zurueckliegen (Veroeffentlichung am zweiten Werktag des Folgemonats)
        for (s in listOf("GC=F", "HG=F", "KC=F", "ZW=F")) {
            probe("pinksheet", "Pink Sheet Monatsverlauf $s 5y 1mo", 240) { reihe(api.pinkSheet.kerzen(s, "5y", "1mo"), 40, 70) }
        }
        probe("pinksheet", "Pink Sheet schweigt fuer CL=F und Tagesverlauf") {
            if (api.pinkSheet.kerzen("CL=F", "5y", "1mo").candles.isNotEmpty() || api.pinkSheet.kerzen("GC=F", "1y", "1d").candles.isNotEmpty()) throw Unplausibel("Antwort")
            "ok"
        }
    }

    // ------------------------------------------------------------ Bundesbank: Zinsstruktur der Bundeswertpapiere

    // Kette: Marktkurven.bundesbankAdresse (BBSIS, Svensson-Zinsstruktur, Tageswerte, CSV) ueber den gewoehnlichen Abruf der App,
    // wie AppState.zinskurven; Auswertung ueber Marktkurven.bundesbankKurven. Eine Pruefseite (Umleitung auf eine Challenge) zaehlt
    // als gesperrt: der Lauf fragt die Domain danach nicht mehr und der Befund lautet "gesperrt".
    @Test fun bundesbank() {
        assumeTrue(aktiv("bundesbank"))
        probe("bundesbank", "Zinsstruktur Bundeswertpapiere BBSIS (14 Tage, alle Laufzeiten)", 180) {
            val ab = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(14).toString()
            val a = runBlocking { api.anfrage(app.tryfolio.engine.Marktkurven.bundesbankAdresse(ab), mapOf("Accept" to "text/csv")) }
            val text = a.text.orEmpty()
            if (text.trimStart().startsWith("<") || a.code == 303) throw Unplausibel("Pruefseite statt Daten")
            if (!a.ok) throw Unplausibel("HTTP ${a.code}")
            val kurven = app.tryfolio.engine.Marktkurven.bundesbankKurven(text)
            if (kurven.isEmpty()) throw Unplausibel("keine Kurve gelesen")
            val l = kurven.last()
            if (l.punkte.size < 6) throw Unplausibel("nur ${l.punkte.size} Laufzeiten")
            val zehn = l.punkte.minByOrNull { kotlin.math.abs(it.tage - 3_650) }?.let { "10J ${it.wert}" }.orEmpty()
            val alter = (System.currentTimeMillis() / 86_400_000L) - l.tag
            val beleg = "${kurven.size} Tage, letzte ${zeit(l.tag * 86_400_000L)}, ${l.punkte.size} Laufzeiten, $zehn"
            if (alter > 10) throw Veraltet(beleg)
            beleg
        }
    }

    // ------------------------------------------------------------ Nachrichten

    @Test fun news() {
        assumeTrue(aktiv("news"))
        probe("news", "yahoo-RSS AAPL en") { api.news("AAPL", "en").takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${zeit(it.first().published)}" } }
        probe("news", "yahoo-RSS SAP.DE de") { api.news("SAP.DE", "de").takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${zeit(it.first().published)}" } }
        probe("news", "Google News AAPL en") {
            val b = api.feedBytes(Rss.googleSuche("\"Apple\"", false)) ?: throw Unplausibel("keine Antwort")
            val l = Rss.lesen(Rss.text(b), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)
            l.takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${zeit(it.maxOf { e -> e.zeit })}" }
        }
        probe("news", "Google News SAP de") {
            val b = api.feedBytes(Rss.googleSuche("\"SAP\"", true)) ?: throw Unplausibel("keine Antwort")
            val l = Rss.lesen(Rss.text(b), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)
            l.takeIf { it.isNotEmpty() }?.let { "${it.size}, neueste ${zeit(it.maxOf { e -> e.zeit })}" }
        }
    }

    // ------------------------------------------------------------ Ersatzwege ueber die SEC (Zufallsadresse @example.org wie in der App)

    @Test fun sec() {
        assumeTrue(aktiv("sec"))
        mitAus(setOf("yahoo")) {
            probe("sec", "ohne Yahoo: Suche apple (SEC-Kuerzelliste)") {
                val h = api.search("apple")
                if (h.isEmpty()) throw Unplausibel("keine Treffer")
                "${h.size}: ${h.take(3).map { it.symbol }}"
            }
            probe("sec", "ohne Yahoo: Kennzahlen AAPL (SEC-Abschluesse)") {
                val k = api.secRueckfall.rechnung("AAPL", 200.0) ?: throw Unplausibel("keine Rechnung")
                "ok $k".take(140)
            }
            probe("sec", "ohne Yahoo: Nachrichten AAPL (SEC 8-K)") {
                val n = api.secRueckfall.achtK("AAPL", false)
                if (n.isEmpty()) throw Unplausibel("keine")
                "${n.size}: ${n.first().title} ${zeit(n.first().published)}"
            }
            probe("sec", "ohne Yahoo: Trend (CoinGecko, Wikipedia)") {
                val t = api.secRueckfall.trend("en")
                if (t.isEmpty()) throw Unplausibel("keine")
                "${t.size}: ${t.take(5)}"
            }
        }
        probe("sec", "SEC 8-K AAPL (Ersatz hinter Yahoo, ohne Abschalter)") {
            val n = api.secRueckfall.achtK("AAPL", false)
            n.takeIf { it.isNotEmpty() }?.let { "${it.size}: ${it.first().title} ${zeit(it.first().published)}" }
        }
    }
}
