package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.i18n.Runde11Texte
import app.tryfolio.market.Jahresbericht
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// round 13, implementer A: trading rule with trailing page clock (2563), number of transactions in a person's history (2560),
// stock split only with a documented split (2518).
class Fassung081R13ATest {

    private fun priceQuoteOf(updatedAt: Long) = Quote(symbol = "AAPL", price = 350.0, updatedAt = updatedAt)

    @Test fun priceByPageClockCountsAsFresh() {
        val jetzt = 1_000_000_000L
        // fetch three seconds after the last tick of the page clock: age null, not invalid
        assertTrue(Runde12.isTradableQuote(priceQuoteOf(jetzt + 3_000L), jetzt))
        assertTrue(Runde12.isTradableQuote(priceQuoteOf(jetzt), jetzt))
    }

    @Test fun oldAndEmptyPriceStayLocked() {
        val jetzt = 1_000_000_000L
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(jetzt - Runde12.HANDEL_MAX_ALTER_MS - 1), jetzt))
        assertTrue(Runde12.isTradableQuote(priceQuoteOf(jetzt - Runde12.HANDEL_MAX_ALTER_MS), jetzt))
        assertFalse(Runde12.isTradableQuote(null, jetzt))
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(0L), jetzt))
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(jetzt).copy(price = 0.0), jetzt))
    }

    @Test fun exerciseIsNoReportedTrade() {
        val tag = 86_400_000L
        val handel = listOf(
            Portfolioverlauf.Handel(tag * 10, "AAA", "AAA", kauf = true, betrag = 1000.0, ganz = false, option = false),
            Portfolioverlauf.Handel(tag * 20, "AAA", "AAA", kauf = false, betrag = 1000.0, ganz = true, option = true, ausuebung = true),
            Portfolioverlauf.Handel(tag * 20, "AAA", "AAA", kauf = true, betrag = 500.0, ganz = false, option = false),
        )
        val kerzen = (0..40).map { Candle(it * tag, 10.0, 10.0, 10.0, 10.0 + it * 0.1) }
        val v = Portfolioverlauf.congressOf(handel, mapOf("AAA" to kerzen), tag * 40)!!
        assertEquals(3, v.handel.size)
        // two reported transactions: the entry of the exercise is not a separate one
        assertEquals(2, v.imVerlauf)
        assertEquals(0, v.ohneKurs)
    }

    @Test fun splitNamedOnlyWithDocumentedSplit() {
        SplitFaktoren.deleteItem()
        assertFalse(Runde11.isSplitDocumented("CABO"))
        SplitFaktoren.setTo("NVDA", listOf(Splits.Split(86_400_000L * 100, 10.0, 1.0)))
        assertTrue(Runde11.isSplitDocumented("NVDA"))
        // known, but without split
        SplitFaktoren.setTo("CABO", emptyList())
        assertFalse(Runde11.isSplitDocumented("CABO"))
        SplitFaktoren.deleteItem()
        assertTrue(Runde11Texte.t("nv.zeileOhne") != Runde11Texte.t("nv.zeile"))
    }

    @Test fun consentPageIsDetected() {
        val google = listOf(
            "Bevor Sie zu Google weitergehen",
            "Wir verwenden Cookies und Daten, um Zielgruppeninteraktionen und personalisierte Werbung zu ermöglichen. Alle akzeptieren Alle ablehnen",
        )
        assertTrue(Lesemodus.isConsentWall(google))
        assertTrue(Lesemodus.isConsentWall(listOf("Zielgruppeninteraktionen messen und personalisierte Werbung anzeigen, alles lang genug für einen Absatz.")))
        assertFalse(Lesemodus.isConsentWall(listOf("Die Raumsonde Voyager 1 hat einen Lichttag Abstand zur Erde erreicht.", "Das ist ein Rekord.")))
        assertFalse(Lesemodus.isConsentWall(emptyList()))
    }

    @Test fun sameStoryWithoutFillerWordInEnglish() {
        val en = "Voyager 1 spacecraft reaches one light-day milestone"
        val de = "Rekord in der Raumfahrt: Voyager 1 erreicht einen Lichttag"
        assertEquals("en", Durchbrueche.detectLanguage(en))
        assertEquals("de", Durchbrueche.detectLanguage(de))
        assertTrue(Durchbrueche.isSameStory(en, de))
    }

    @Test fun whirlpoolAsProductWordIsNoCompanyNews() {
        val begriffe = Wichtig.portfolioSearchTerms(listOf("Whirlpool Corporation"), listOf("WHR"))
        assertFalse(WertNachrichten.isRelatedTo("Amazon senkt Topseller-Whirlpool für 6 Personen um 67 € im Deal", "", begriffe))
        assertTrue(WertNachrichten.isRelatedTo("Whirlpool Aktie springt nach Zahlen", "", begriffe))
    }

    @Test fun subheadingIsNoCheckItem() {
        val l = Jahresbericht.camTitles(listOf("How We Addressed the Matter in Our Audit", "How We Addressed", "Revenue recognition for contracts"))
        assertEquals(listOf("Revenue recognition for contracts"), l)
    }

    @Test fun ceoFromFilingsIsTheOneWithPlainTitle() {
        val holthaus = Konzern.Person("Michelle Holthaus", rollen = listOf(Konzern.Rolle.CEO), titel = "CEO, Intel Products")
        val tan = Konzern.Person("Lip Bu Tan", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), titel = "Chief Executive Officer")
        assertTrue(Runde9a.isPureCeo("Chief Executive Officer"))
        assertFalse(Runde9a.isPureCeo("CEO, Intel Products"))
        assertFalse(Runde9a.isPureCeo("Interim Co-CEO"))
        val rein = Runde9a.cleanedSecCeo(listOf(holthaus, tan))
        assertEquals(listOf(Konzern.Rolle.OFFICER), rein[0].rollen)
        assertTrue(Konzern.Rolle.CEO in rein[1].rollen)
    }

    @Test fun departedManagementIsDroppedFromFilings() {
        fun g(p: String, r: String, t: String, d: String) = app.tryfolio.market.SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)
        val liste = listOf(
            g("Nina Neu", "S", "Chief Executive Officer", "2026-05-01"),
            g("Anton Alt", "A", "", "2024-09-01"),
            g("Jan Jung", "A", "", "2026-01-15"),
        )
        val namen = app.tryfolio.market.KonzernQuellen.managementFromFilings(liste, "XYZ").map { it.name }
        assertEquals(listOf("Nina Neu", "Jan Jung"), namen)
    }

    @Test fun secondShareClassesHaveFixedTickers() {
        assertEquals("GOOGL", NportBestand.shareClassSuffix("US02079K3059"))
        assertEquals("GOOG", NportBestand.shareClassSuffix("US02079K1079"))
        assertEquals(null, NportBestand.shareClassSuffix("US0378331005"))
    }

    @Test fun startAfterEndPushesTheEndAlong() {
        val (lo, hi) = Runde9a.dateRangeLimits(1_000L, 2_000L, true, 5_000L)
        assertEquals(5_000L, lo)
        assertEquals(5_000L, hi)
        val (lo2, hi2) = Runde9a.dateRangeLimits(3_000L, 4_000L, false, 1_000L)
        assertEquals(1_000L, lo2)
        assertEquals(1_000L, hi2)
    }

    @Test fun reviewUsesTheDailyChangeOfTheHomePage() {
        val pos = listOf(Tagesrueckblick.Position("AAA", "Aaa", 1_000.0, -13.0, emptyList()))
        val markt = listOf(Tagesrueckblick.Markt("SP500", -0.2))
        val ohne = Tagesrueckblick.buildOverview(1L, 1_000_000L, markt, pos, emptyList())
        val mit = Tagesrueckblick.buildOverview(1L, 1_000_000L, markt, pos, emptyList(), depotVorgabe = -5.0 to -0.5)
        assertEquals(-1.28, ohne.depotProzent!!, 0.01)
        assertEquals(-0.5, mit.depotProzent!!, 1e-9)
        assertEquals(-5.0, mit.depotAenderung, 1e-9)
    }

    // pending orders and savings plans never run against a remembered (fetch time 0) or too old price, only against a fresh one
    @Test fun pendingOrdersAndSavingsPlansOnlyWithFreshPrice() {
        val jetzt = 1_794_607_200_000L
        fun o(art: app.tryfolio.data.OrderType, seite: app.tryfolio.data.Side, limit: Double) =
            app.tryfolio.data.Order("o1", "UBER", "Uber", "UBER", seite, art, 1.0, limit, createdAt = jetzt - 3_600_000L)
        val konten = listOf(
            Trading.placeOrder(app.tryfolio.data.Account(cash = 100_000.0), o(app.tryfolio.data.OrderType.LIMIT, app.tryfolio.data.Side.BUY, 1_000.0)),
        )
        for (a in konten) {
            for (alter in listOf(0L, Runde12.HANDEL_MAX_ALTER_MS + 1_000L, 6 * 3_600_000L)) {
                val q = Quote("UBER", price = 69.45, updatedAt = if (alter == 0L) 0L else jetzt - alter)
                val r = Trading.runOrders(a, mapOf("UBER" to q), jetzt, respectHours = false)
                assertEquals(app.tryfolio.data.OrderStatus.OPEN, r.orders.single().status)
                assertTrue(r.transactions.none { it.type == app.tryfolio.data.TxType.BUY })
            }
            val frisch = Trading.runOrders(a, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = jetzt - 1_000L)), jetzt, respectHours = false)
            assertEquals(app.tryfolio.data.OrderStatus.FILLED, frisch.orders.single().status)
        }
        val tag = java.time.LocalDate.parse("2026-11-16").atStartOfDay(java.time.ZoneId.of("UTC")).toInstant().toEpochMilli() + 12 * 3_600_000L
        val plan = app.tryfolio.data.SavingsPlan("p", "UBER", "Uber", 100.0, 2, createdAt = tag - 200L * 86_400_000L)
        val konto = app.tryfolio.data.Account(cash = 500.0, plans = listOf(plan))
        val gemerkt = Trading.runPlans(konto, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = 0L)), tag)
        assertTrue(gemerkt.transactions.none { it.type == app.tryfolio.data.TxType.BUY })
    }
}
