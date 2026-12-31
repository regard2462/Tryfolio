package app.tryfolio.market

import app.tryfolio.engine.KgvSchaetzung
import app.tryfolio.engine.Struktur
import app.tryfolio.i18n.RueckfallTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fallbacks behind Yahoo (SEC financial statements with own calculation, search, 8-K, holders from 13D and 13G, trends) and the estimated
// forward P/E. The files under resources/sec are shortened excerpts of real responses (SEC, CoinGecko, Wikimedia),
// without network fetch in the test.
class Fassung081RueckfallTest {
    private fun fileOf(name: String): String = javaClass.classLoader!!.getResourceAsStream("sec/$name")!!.readBytes().decodeToString()

    private val liste get() = SecRueckfall.companiesOf(fileOf("company_tickers_exchange_auszug.json"))

    // ---------------------------------------------------------------- Ticker list and search

    @Test
    fun readAndAssignTickerList() {
        val l = liste
        assertEquals(13, l.size)
        assertEquals(320193L, SecRueckfall.companyForSymbol(l, "AAPL")!!.cik)
        assertEquals(1067983L, SecRueckfall.companyForSymbol(l, "BRK-B")!!.cik)
        assertEquals("AAPL", SecRueckfall.companyForSymbol(l, "aapl")!!.ticker)
        // Tickers with exchange suffix, indices and unknown ones do not belong to the SEC list
        for (s in listOf("SAP.DE", "^GSPC", "BTC-USD", "ZZZZ", "")) assertNull(s, SecRueckfall.companyForSymbol(l, s))
        assertTrue(SecRueckfall.companiesOf("kein json").isEmpty())
    }

    @Test
    fun searchByNameAndTicker() {
        val l = liste
        assertEquals("NVDA", SecRueckfall.suche(l, "nvidia").first().symbol)
        assertEquals("Nvidia Corp", SecRueckfall.suche(l, "nvidia").first().name)
        assertEquals("AAPL", SecRueckfall.suche(l, "AAPL").first().symbol)
        assertEquals("AAPL", SecRueckfall.suche(l, "apple").first().symbol)
        assertEquals("EQUITY", SecRueckfall.suche(l, "apple").first().type)
        // Both share classes of Alphabet, the common stock of the list first
        assertEquals(listOf("GOOGL", "GOOG"), SecRueckfall.suche(l, "alphabet").map { it.symbol })
        assertTrue(SecRueckfall.suche(l, "a").isEmpty())
        assertTrue(SecRueckfall.suche(l, "zzzz").isEmpty())
        assertEquals(2, SecRueckfall.suche(l, "alphabet", hoechstens = 2).size)
    }

    // ---------------------------------------------------------------- Metrics from companyfacts

    @Test
    fun readFactsFromStatements() {
        val f = SecRueckfall.parseCompanyFacts(fileOf("companyfacts_auszug.json"))!!
        // "Revenues" ends in 2018, the newer concept applies
        assertEquals(478_834_000_000.0, f.umsatz!!, 1.0)
        assertEquals(132_175_000_000.0, f.nettoergebnis!!, 1.0)
        assertEquals(233_602_000_000.0, f.bruttogewinn!!, 1.0)
        assertEquals(158_063_000_000.0, f.betriebsergebnis!!, 1.0)
        assertEquals(8.98, f.gewinnJeAktie!!, 1e-9)
        assertEquals(112_093_000_000.0, f.eigenkapital!!, 1.0)
        assertEquals(14_532_182_000.0, f.aktien!!, 1.0)
        assertEquals(MassiveKurse.dayFromIso("2026-09-26")!!, f.stand)
        assertNull(SecRueckfall.parseCompanyFacts("kein json"))
        assertNull(SecRueckfall.parseCompanyFacts("""{"facts":{"us-gaap":{}}}"""))
    }

    @Test
    fun ownCalculationFromPriceAndStatement() {
        val f = SecRueckfall.parseCompanyFacts(fileOf("companyfacts_auszug.json"))!!
        val r = SecRueckfall.calculateIt(f, 200.0)
        assertEquals(200.0 / 8.98, r.kgv!!, 1e-9)
        assertEquals(200.0 * 14_532_182_000.0, r.boersenwert!!, 1.0)
        assertEquals(200.0 * 14_532_182_000.0 / 112_093_000_000.0, r.kbv!!, 1e-9)
        assertEquals(132_175.0 / 478_834.0 * 100.0, r.nettomarge!!, 1e-9)
        assertEquals(233_602.0 / 478_834.0 * 100.0, r.bruttomarge!!, 1e-9)
        assertEquals(112_093_000_000.0 / 14_532_182_000.0, r.buchwertJeAktie!!, 1e-9)
        // Without price there is neither P/E nor market capitalization, the margins stay
        val ohneKurs = SecRueckfall.calculateIt(f, 0.0)
        assertNull(ohneKurs.kgv); assertNull(ohneKurs.boersenwert); assertNull(ohneKurs.kbv)
        assertNotNull(ohneKurs.nettomarge)
        // Loss: no P/E
        val verlust = SecRueckfall.parseCompanyFacts(
            """{"facts":{"us-gaap":{"EarningsPerShareDiluted":{"units":{"USD/shares":[{"start":"2025-01-01","end":"2025-12-31","val":-1.5,"accn":"a","fy":2025,"fp":"FY","form":"10-K","filed":"2026-02-01"}]}},""" +
                """"NetIncomeLoss":{"units":{"USD":[{"start":"2025-01-01","end":"2025-12-31","val":-1000,"accn":"a","fy":2025,"fp":"FY","form":"10-K","filed":"2026-02-01"}]}}}}}""",
        )!!
        assertNull(SecRueckfall.calculateIt(verlust, 10.0).kgv)
        assertEquals(-1.5, verlust.gewinnJeAktie!!, 1e-9)
    }

    @Test
    fun twelveMonthsWithCurrentYear() {
        fun e(start: String, ende: String, wert: Double, form: String, filed: String) =
            """{"start":"$start","end":"$ende","val":$wert,"accn":"x-$ende","fy":2025,"fp":"X","form":"$form","filed":"$filed"}"""
        val text = """{"facts":{"us-gaap":{"NetIncomeLoss":{"units":{"USD":[""" + listOf(
            e("2023-10-01", "2024-09-30", 100.0, "10-K", "2024-11-01"),
            e("2023-10-01", "2024-03-31", 40.0, "10-Q", "2024-05-01"),
            e("2024-10-01", "2025-03-31", 60.0, "10-Q", "2025-05-01"),
            e("2025-01-01", "2025-03-31", 30.0, "10-Q", "2025-05-01"),
        ).joinToString(",") + """]}}}}}"""
        // Fiscal year 100 plus six months 60 minus the same six months of the previous year 40
        assertEquals(120.0, SecRueckfall.parseCompanyFacts(text)!!.nettoergebnis!!, 1e-9)
        // Without the previous-year period the fiscal year alone applies
        val ohneVorjahr = text.replace(e("2023-10-01", "2024-03-31", 40.0, "10-Q", "2024-05-01") + ",", "")
        assertEquals(100.0, SecRueckfall.parseCompanyFacts(ohneVorjahr)!!.nettoergebnis!!, 1e-9)
    }

    @Test
    fun shareCountWithSeveralClasses() {
        fun e(wert: Double, ende: String, konto: String) = SecRueckfall.Eintrag(null, MassiveKurse.dayFromIso(ende)!!, wert, "10-K", 0L, konto)
        // Same filing, three numbers: classes A, B and C count together
        assertEquals(60.0, SecRueckfall.shareCount(listOf(e(10.0, "2026-01-20", "a"), e(20.0, "2026-01-20", "a"), e(30.0, "2026-01-20", "a")))!!, 1e-9)
        // Older filing does not count
        assertEquals(10.0, SecRueckfall.shareCount(listOf(e(99.0, "2025-01-20", "b"), e(10.0, "2026-01-20", "a")))!!, 1e-9)
        assertNull(SecRueckfall.shareCount(emptyList()))
    }

    @Test
    fun onlyEmptyFieldsAreFilled() {
        val f = SecRueckfall.parseCompanyFacts(fileOf("companyfacts_auszug.json"))!!
        val r = SecRueckfall.calculateIt(f, 200.0)
        val yahoo = MarketApi.Profile(profitMargin = 15.0, revenue = 1.0e11, description = "Beschreibung")
        val p = SecRueckfall.supplement(yahoo, r)
        // What Yahoo delivers stays
        assertEquals(15.0, p.profitMargin, 0.0)
        assertEquals(1.0e11, p.revenue, 0.0)
        assertEquals("Beschreibung", p.description)
        // What is missing is calculated and marked with origin
        assertEquals(200.0 / 8.98, p.trailingPe, 1e-9)
        assertEquals(200.0 * 14_532_182_000.0, p.marketCap, 1.0)
        assertEquals("USD", p.financialCurrency)
        assertTrue(SecRueckfall.Feld.KGV in p.secFelder && SecRueckfall.Feld.BOERSENWERT in p.secFelder && SecRueckfall.Feld.KBV in p.secFelder)
        // A profile without empty fields stays unchanged
        val voll = yahoo.copy(
            trailingPe = 20.0, priceToBook = 3.0, marketCap = 1e12, eps = 5.0, netIncome = 1.0, equity = 1.0, grossMargin = 40.0, operatingMargin = 30.0,
            mehr = MarketApi.MehrKennzahlen(aktien = 1e9, buchwertJeAktie = 4.0),
        )
        assertEquals(voll, SecRueckfall.supplement(voll, r))
    }

    @Test
    fun fetchOnlyWhenYahooDeliversLittle() {
        assertEquals(6, SecRueckfall.emptyFieldCount(null))
        assertEquals(6, SecRueckfall.emptyFieldCount(MarketApi.Profile()))
        // If only the P/E is missing (loss), fetching the file of several MB is not worth it
        val fast = MarketApi.Profile(priceToBook = 2.0, profitMargin = 3.0, marketCap = 1e9, eps = -1.0, revenue = 1e8)
        assertEquals(1, SecRueckfall.emptyFieldCount(fast))
        assertTrue(SecRueckfall.emptyFieldCount(fast) < SecRueckfall.MIN_LEER)
        assertTrue(SecRueckfall.emptyFieldCount(MarketApi.Profile()) >= SecRueckfall.MIN_LEER)
    }

    // ---------------------------------------------------------------- 8-K

    @Test
    fun eightKAsNews() {
        val l = SecRueckfall.parseEightKFeed(fileOf("edgar_8k_auszug.atom"))
        // Four entries in the excerpt, the amendment 8-K/A does not count
        assertEquals(3, l.size)
        assertEquals(MassiveKurse.dayFromIso("2026-11-09")!!, l.first().tag)
        assertTrue(l.first().link.startsWith("https://www.sec.gov/Archives/edgar/data/320193/"))
        assertEquals("items 8.01 and 9.01", l.first().punkte)
        assertTrue(l.all { it.link.startsWith("https://www.sec.gov/") })
        assertEquals(2, SecRueckfall.parseEightKFeed(fileOf("edgar_8k_auszug.atom"), hoechstens = 2).size)
        assertTrue(SecRueckfall.parseEightKFeed("<feed></feed>").isEmpty())
        assertEquals("8-K-Meldung bei der SEC, Punkte 8.01 und 9.01", SecRueckfallTexte.eightKTitle(true, "items 8.01 and 9.01"))
        assertEquals("8-K filing with the SEC, items 8.01 and 9.01", SecRueckfallTexte.eightKTitle(false, "items 8.01 and 9.01"))
        assertEquals("8-K-Meldung bei der SEC, Punkte 2.02, 7.01 und 9.01", SecRueckfallTexte.eightKTitle(true, "items 2.02, 7.01 and 9.01"))
        assertEquals("8-K-Meldung bei der SEC", SecRueckfallTexte.eightKTitle(true, ""))
        assertEquals("8-K filing with the SEC, items 5.02", SecRueckfallTexte.eightKTitle(false, "item 5.02"))
    }

    // ---------------------------------------------------------------- Crypto and trends

    @Test
    fun coinSearchAndTrend() {
        val c = SecRueckfall.parseCoinSearch(fileOf("coingecko_suche_auszug.json"))
        assertEquals(4, c.size)
        val treffer = SecRueckfall.coinSearchHits(c)
        assertEquals("BTC-USD", treffer.first().symbol)
        assertEquals("Bitcoin", treffer.first().name)
        assertEquals("CRYPTOCURRENCY", treffer.first().type)
        val trend = SecRueckfall.parseCoinTrending(fileOf("coingecko_trend_auszug.json"))
        assertEquals(5, trend.size)
        assertEquals("BP-USD", SecRueckfall.coinSymbol(trend.first()))
        assertTrue(trend.mapNotNull { SecRueckfall.coinSymbol(it) }.contains("BTC-USD"))
        // Without rank or far back: no ticker; strange characters neither
        assertNull(SecRueckfall.coinSymbol(SecRueckfall.Coin("x", "X", "XY", null)))
        assertNull(SecRueckfall.coinSymbol(SecRueckfall.Coin("x", "X", "XY", 900)))
        assertNull(SecRueckfall.coinSymbol(SecRueckfall.Coin("x", "X", "A-B", 10)))
        assertTrue(SecRueckfall.parseCoinSearch("kein json").isEmpty())
    }

    @Test
    fun wikipediaTrendMapsCompanyArticlesToTickers() {
        val artikel = SecRueckfall.parseWikiTop(fileOf("wikimedia_top_auszug.json"))
        assertEquals("Main Page", artikel.first())
        assertTrue("Jensen Huang" in artikel)
        val l = liste
        val eigene = listOf("Main Page", "Special:Search", "List of highest-grossing films", "Apple Inc.", "Jensen Huang", "Nvidia", "Tesla, Inc.", "Alphabet Inc.", "Berkshire Hathaway", "Walmart (retailer)")
        // Order of the Wikipedia; Alphabet has two share classes, the one with the shortest ticker applies
        assertEquals(listOf("AAPL", "NVDA", "TSLA", "GOOG", "BRK-B", "WMT"), SecRueckfall.trendingTickers(eigene, l))
        assertEquals(2, SecRueckfall.trendingTickers(eigene, l, hoechstens = 2).size)
        assertTrue(SecRueckfall.trendingTickers(artikel, l).isEmpty())
        assertEquals(
            "https://wikimedia.org/api/rest_v1/metrics/pageviews/top/en.wikipedia/all-access/2026/11/15",
            SecRueckfall.wikiTopViewsUrl("en", MassiveKurse.dayFromIso("2026-11-15")!!),
        )
    }

    // ---------------------------------------------------------------- Holders from 13D and 13G

    @Test
    fun holdersFromFilingsWithoutDuplicatesAndWikidata() {
        val belege = listOf(
            Struktur.Beleg("SEC Schedule 13G, The Vanguard Group", "https://www.sec.gov/a", "2025-07-29"),
            Struktur.Beleg("SEC Schedule 13G, Vanguard Group Inc", "https://www.sec.gov/b", "2026-03-26"),
            Struktur.Beleg("Wikidata (CC0)", "https://www.wikidata.org", ""),
            Struktur.Beleg("SEC Schedule 13D, Beispiel Aktivist LP (2026-02-02)", "https://www.sec.gov/c", "2026-02-02"),
        )
        val e = Struktur.Ergebnis(
            firma = "Testfirma",
            halter = listOf(
                Struktur.Halter("The Vanguard Group", Struktur.Art.FONDS, kapital = 8.74, beleg = 0),
                Struktur.Halter("VANGUARD GROUP INC", Struktur.Art.FONDS, kapital = 7.31, beleg = 1),
                Struktur.Halter("Wikidata Eigner AG", Struktur.Art.HOLDING, kapital = 30.0, beleg = 2),
                Struktur.Halter("Beispiel Aktivist LP", Struktur.Art.FONDS, kapital = 5.4, aktivist = true, beleg = 3),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 50.0),
            ),
            belege = belege,
        )
        val d = Halter.holdersFromFilings(e)!!
        assertTrue(d.ausMeldungen)
        assertEquals(listOf("VANGUARD GROUP INC", "Beispiel Aktivist LP").sortedByDescending { if (it.startsWith("V")) 7.31 else 5.4 }, d.halter.map { it.name })
        // The newer filing applies, not the one with the larger stake
        assertEquals(7.31, d.halter.first().anteil, 1e-9)
        assertEquals(MassiveKurse.dayFromIso("2026-03-26")!! * 86_400_000L, d.halter.first().stichtag)
        assertNull(d.uebersicht)
        // Without SEC filings: nothing
        assertNull(Halter.holdersFromFilings(e.copy(halter = listOf(e.halter[2]))))
    }

    // ---------------------------------------------------------------- Texts

    @Test
    fun textsEquallyCompleteInBothLanguages() {
        assertEquals(RueckfallTexte.keyOf(true), RueckfallTexte.keyOf(false))
        for (k in RueckfallTexte.keyOf(true)) {
            val de = RueckfallTexte.allOf(true).getValue(k)
            val en = RueckfallTexte.allOf(false).getValue(k)
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            for (t in listOf(de, en)) assertFalse(k, t.contains('—') || t.contains('–') || t.contains(';') || t.contains('?'))
            val a = Regex("\\{\\d\\}").findAll(de).map { it.value }.toSet()
            val b = Regex("\\{\\d\\}").findAll(en).map { it.value }.toSet()
            assertEquals(k, a, b)
        }
        for (w in KgvSchaetzung.Weg.entries) assertTrue(w.name, "kgvS." + w.name in RueckfallTexte.keyOf(true))
    }

    // ---------------------------------------------------------------- Estimated forward P/E

    @Test
    fun peEstimateRoutesInOrder() {
        // 1. Analysts' EPS
        val a = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, gewinnErwartet = 5.0, wachstumJahr = 50.0))!!
        assertEquals(KgvSchaetzung.Weg.ANALYSTENGEWINN, a.weg)
        assertEquals(20.0, a.kgv, 1e-9)
        // 2. Analysts' growth: mean of current and next year
        val b = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, wachstumJahr = 10.0, wachstumFolgejahr = 20.0))!!
        assertEquals(KgvSchaetzung.Weg.ANALYSTENWACHSTUM, b.weg)
        assertEquals(15.0, b.wachstum!!, 1e-9)
        assertEquals(4.6, b.gewinnErwartet, 1e-9)
        assertEquals(100.0 / 4.6, b.kgv, 1e-9)
        assertFalse(b.gedeckelt)
        // 3. Trend of annual earnings: median of the rates, at least two rates
        val c = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, jahresGewinne = listOf(100.0, 110.0, 121.0, 133.1)))!!
        assertEquals(KgvSchaetzung.Weg.EIGENER_TREND, c.weg)
        assertEquals(10.0, c.wachstum!!, 1e-6)
        assertEquals(3, c.jahre)
        assertEquals(100.0 / 4.4, c.kgv, 1e-6)
        assertNull(KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, jahresGewinne = listOf(100.0, 120.0))))
        // 4. Revenue times margin, only with expected revenue growth
        val d = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 66.0, umsatz = 1000.0, umsatzWachstum = 10.0, nettomarge = 10.0, aktien = 50.0))!!
        assertEquals(KgvSchaetzung.Weg.UMSATZ_MARGE, d.weg)
        assertEquals(2.2, d.gewinnErwartet, 1e-9)
        assertEquals(30.0, d.kgv, 1e-9)
        assertNull(KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 66.0, umsatz = 1000.0, nettomarge = 10.0, aktien = 50.0)))
    }

    @Test
    fun peEstimateCapsLossAndLimits() {
        val gedeckelt = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, wachstumFolgejahr = 80.0))!!
        assertTrue(gedeckelt.gedeckelt)
        assertEquals(40.0, gedeckelt.wachstum!!, 1e-9)
        assertEquals(5.6, gedeckelt.gewinnErwartet, 1e-9)
        val unten = KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = 4.0, wachstumJahr = -90.0))!!
        assertEquals(-40.0, unten.wachstum!!, 1e-9)
        // Loss: no estimate
        assertNull(KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 100.0, gewinnJeAktie = -2.0, wachstumJahr = 10.0)))
        // No price, P/E too high: no estimate
        assertNull(KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 0.0, gewinnErwartet = 5.0)))
        assertNull(KgvSchaetzung.estimateFromPoints(KgvSchaetzung.Eingabe(kurs = 1000.0, gewinnErwartet = 1.0)))
        assertEquals(10.0, KgvSchaetzung.median(listOf(10.0, 30.0, 5.0)), 1e-9)
        assertEquals(20.0, KgvSchaetzung.median(listOf(10.0, 30.0)), 1e-9)
        // Years with a loss as previous year do not count as the base of a rate
        assertEquals(listOf(10.0), KgvSchaetzung.growthRates(listOf(-5.0, 100.0, 110.0)).map { Math.round(it).toDouble() })
    }
}
