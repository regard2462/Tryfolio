package app.tryfolio.engine

import app.tryfolio.engine.GleicheFirma.Eintrag
import app.tryfolio.market.Zweitnotiz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung594GleicheFirmaTest {
    @Test
    fun twoListingsOfOneCompany() {
        // Home and US listing with known country
        assertTrue(GleicheFirma.isSameAs(Eintrag("000660.KS", "SK Hynix", "KR", 610.0), Eintrag("SKHY", "SK hynix Inc. - American Depositary Shares", "KR", 150.0)))
        // ADR without catalog country: same name and almost the same euro price
        assertTrue(GleicheFirma.isSameAs(Eintrag("NOVO-B.CO", "Novo Nordisk (B)", "DK", 41.2), Eintrag("NVO", "Novo Nordisk A/S", null, 41.9)))
        // Share classes
        assertTrue(GleicheFirma.isSameAs(Eintrag("GOOGL", "Alphabet (A)", "US", 250.0), Eintrag("GOOG", "Alphabet Inc. Class C", "US", 251.0)))
    }

    @Test
    fun otherSameNamedStay() {
        // Other name
        assertFalse(GleicheFirma.isSameAs(Eintrag("NOVO-B.CO", "Novo Nordisk (B)", "DK", 41.0), Eintrag("NSIS-B.CO", "Novonesis (B)", "DK", 41.0)))
        // Same name, different countries
        assertFalse(GleicheFirma.isSameAs(Eintrag("CON.DE", "Continental", "DE", 70.0), Eintrag("CTL", "Continental", "US", 70.0)))
        // Same name, country unknown, price far apart
        assertFalse(GleicheFirma.isSameAs(Eintrag("ABC.L", "Atlas", null, 12.0), Eintrag("ATL", "Atlas", null, 30.0)))
        // Without price and without country no guess
        assertFalse(GleicheFirma.isSameAs(Eintrag("X1", "Atlas", null, null), Eintrag("X2", "Atlas", null, null)))
    }

    @Test
    fun groupsAndHome() {
        val l = listOf(
            Eintrag("SKHY", "SK hynix", "KR", 150.0),
            Eintrag("AAPL", "Apple", "US", 230.0),
            Eintrag("000660.KS", "SK Hynix", "KR", 610.0),
        )
        assertEquals(listOf(listOf(0, 2), listOf(1)), GleicheFirma.groupsOf(l))
        assertFalse(GleicheFirma.isHomeListing(l[0]))
        assertTrue(GleicheFirma.isHomeListing(l[2]))
    }
}

class Fassung594LeerUndUsTest {
    @Test
    fun emptyLevels() {
        assertEquals(0, Bewertungsblick.shortInterestLevel(2.0, true))
        assertEquals(2, Bewertungsblick.shortInterestLevel(12.0, true))
        assertEquals(3, Bewertungsblick.shortInterestLevel(25.0, true))
        assertEquals(1, Bewertungsblick.shortInterestLevel(1.5, false))
        assertEquals(3, Bewertungsblick.shortInterestLevel(6.0, false))
    }

    @Test
    fun usListingByName() {
        val k = listOf(
            Zweitnotiz.Kandidat("SAP.DE", "GER", 230.0, "SAP SE"),
            Zweitnotiz.Kandidat("SAPGF", "PNK", 230.0, "SAP SE"),
            Zweitnotiz.Kandidat("SAP", "NYQ", 270.0, "SAP SE"),
        )
        assertEquals("SAP", Zweitnotiz.pickUsListing("SAP", k))
        // Foreign company with a similar beginning does not count
        assertNull(Zweitnotiz.pickUsListing("Siemens", listOf(Zweitnotiz.Kandidat("SIEB", "NMS", 3.0, "Siebert Financial Corp."))))
    }
}

class Fassung594ErsatzPreisTest {
    @Test
    fun monthlyYearOnYear() {
        val t = { j: Int, m: Int -> java.time.LocalDate.of(j, m, 1).toEpochDay() }
        val r = Eingepreist.monthlyYearOnYear(listOf(t(2024, 1) to 100.0, t(2024, 2) to 50.0, t(2025, 1) to 110.0, t(2025, 3) to 70.0))
        assertEquals(1, r.size)
        assertEquals(10.0, r[0].second, 1e-9)
    }

    @Test
    fun lateMonthlyDataWithGap() {
        // Signal two months old, market current: with the gap of the fallback sources there is an estimate
        val x = (0 until 200).map { it * 30L to (it % 7).toDouble() }
        val y = (0 until 1206).map { it * 5L to ((it * 5L / 30) % 7).toDouble() * 2 + (it % 3) * 0.1 }
        assertNull(Fruehindikatoren.classificationFromSeries(x, y, 1, saison = false))
        assertTrue(Fruehindikatoren.classificationFromSeries(x, y, 1, saison = false, abstand = Fruehindikatoren.ERSATZ_ABSTAND) != null)
    }
}

class Fassung594WsbTest {
    private fun w(t: String, p: Double, k: Int) = Stimmungsbarometer.WsbWert(t, p > 0, p, k)

    @Test
    fun cleaned() {
        val namen = mapOf("GOOG" to "Alphabet Inc. Class C", "GOOGL" to "Alphabet (A)", "NVDA" to "NVIDIA", "FOX" to "Fox Corp (B)")
        val r = Stimmungsbarometer.cleanedWsb(
            listOf(w("AI", -0.03, 126), w("NVDA", 0.27, 13), w("GOOG", 0.148, 7), w("GOOGL", -0.001, 10), w("FOXA", 0.2, 30)),
        ) { namen[it] }
        // Word out, Alphabet once with weighted score, FOXA without catalog name stays alone
        assertEquals(listOf("FOXA", "GOOGL", "NVDA"), r.map { it.ticker })
        val g = r.first { it.ticker == "GOOGL" }
        assertEquals(17, g.kommentare)
        assertEquals((7 * 0.148 - 10 * 0.001) / 17, g.punkte, 1e-9)
        assertFalse(Stimmungsbarometer.isWsbClear(g))
        // Under 10 comments never clear
        assertFalse(Stimmungsbarometer.isWsbClearlyRising(w("X", 0.5, 9)))
    }

    @Test
    fun nullIsNeutral() {
        val r = Stimmungsbarometer.parseWsb("""[{"ticker":"PLTR","sentiment":"Bearish","sentiment_score":0.0,"no_of_comments":40}]""")
        assertFalse(r.single().steigend)
        assertFalse(Stimmungsbarometer.isWsbClearlyFalling(r.single()))
    }
}

class Fassung594FeedTest {
    @Test
    fun relativeLinks() {
        val xml = "<rss><channel><item><title>Sind Sie ein Leistungsträger?</title><link>/de/diw_01.c.1023905.de/publikationen/a.html</link>" +
            "<pubDate>Mon, 02 Nov 2026 10:00:00 +0200</pubDate></item></channel></rss>"
        val e = app.tryfolio.market.Rss.readFrom(xml, "DIW", app.tryfolio.market.Rss.Kategorie.entries.first(), basis = "https://www.diw.de/de/rss_publications.xml")
        assertEquals("https://www.diw.de/de/diw_01.c.1023905.de/publikationen/a.html", e.single().link)
        // Absolute links stay
        assertEquals("https://x.org/a", app.tryfolio.market.Rss.absoluteUrl("https://x.org/a", "https://www.diw.de/feed.xml"))
    }
}

class Fassung594BankTest {
    @Test
    fun priceToBookAgainstReturnOnEquity() {
        // ROE 14 % with cost of capital of 10 %: reasonable (14 − 2) / (10 − 2) = 1.5
        val b = Bewertungsblick.bankValuation(1.2, 14.0, kapitalkosten = 10.0)!!
        assertEquals(1.5, b.angemessen!!, 1e-9)
        assertEquals(Bewertungsblick.Ampel.GRUEN, b.ampel)
        assertEquals(Bewertungsblick.Ampel.GELB, Bewertungsblick.bankValuation(1.8, 14.0, kapitalkosten = 10.0)!!.ampel)
        assertEquals(Bewertungsblick.Ampel.ROT, Bewertungsblick.bankValuation(2.5, 14.0, kapitalkosten = 10.0)!!.ampel)
        // [0.90] Without a passed rate the central rate applies (fallback interest 2 % plus 5 % times beta 1, i.e. the floor 7 %): (14 − 2) / (7 − 2) = 2.4
        val ohneSatz = Bewertungsblick.bankValuation(1.2, 14.0)!!
        assertEquals(2.4, ohneSatz.angemessen!!, 1e-9)
        assertEquals(7.0, ohneSatz.kapitalkosten, 1e-9)
        // Return below growth: no reasonable P/B
        assertNull(Bewertungsblick.bankValuation(0.5, 1.0)!!.angemessen)
        assertTrue(Bewertungsblick.isBalanceSheetBusiness("Banks - Regional"))
        assertTrue(Bewertungsblick.isBalanceSheetBusiness("Insurance - Life"))
        assertFalse(Bewertungsblick.isBalanceSheetBusiness("Asset Management"))
    }

    @Test
    fun bankBalanceSheet() {
        assertEquals(Bewertungsblick.Ampel.GRUEN, Bewertungsblick.bankBalanceSheet(1.2, 9.0)!!.ampel)
        assertEquals(Bewertungsblick.Ampel.ROT, Bewertungsblick.bankBalanceSheet(1.2, 4.0)!!.ampel)
        assertEquals(Bewertungsblick.Ampel.GELB, Bewertungsblick.bankBalanceSheet(0.7, null)!!.ampel)
        assertEquals(6.0, Bewertungsblick.equityRatio(100.0, 94.0)!!, 1e-9)
        assertNull(Bewertungsblick.bankBalanceSheet(null, null))
    }
}
