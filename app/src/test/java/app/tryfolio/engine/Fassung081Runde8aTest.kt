package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.docs.Documents
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde8aTexte
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// round 8, part a (findings 860 to 919): texts of both languages, bond names without coupon, volume from shares times price,
// groups of currency pairs, stablecoins in the crypto lists, document amounts, deposits in the year, list messages.
class Fassung081Runde8aTest {

    // ------------------------------------------------------------ Texts

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde8aTexte.keyOf(true), Runde8aTexte.keyOf(false))
        for (k in Runde8aTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde8aTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
    }

    // ------------------------------------------------------------ bonds (860, 867, 868)

    @Test fun listNameWithoutCoupon() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, LocalDate.of(2026, 11, 18), 3500)
        assertEquals("Bundesanleihe 10 Jahre 2036", Anleihen.bondListName(a, true))
        assertEquals("German Federal Bond 10 years 2036", Anleihen.bondListName(a, false))
        // the name on the page keeps the coupon
        assertTrue(Anleihen.displayNameOf(a, true).contains("3,5"))
        // same bond with a different coupon: same list name
        assertEquals(Anleihen.bondListName(a, true), Anleihen.bondListName(a.copy(kuponMilli = 3400), true))
        assertNull(Runde8aLogik.readableIdentifier("BOND:US:2:20261118:4875"))
        assertEquals("AAPL", Runde8aLogik.readableIdentifier("AAPL"))
    }

    // ------------------------------------------------------------ IPOs (872, 873, 874, 875)

    private fun offerOf(preis: String?, aktien: Long?, volumen: Double?) =
        IpoKalender.Angebot("a", "ANT", "Acme", "NYSE", preis, aktien, volumen, null, IpoKalender.Status.ANGEKUENDIGT)

    @Test fun volumeComesFromSharesTimesPrice() {
        // 825 million shares at 74 dollars are 61.05 billion, not 74 billion
        val falsch = IpoKalender.consistentOffer(offerOf("74.00", 825_000_000L, 74_000_000_000.0))
        assertEquals(61_050_000_000.0, falsch.volumen!!, 1.0)
        // range: midpoint
        val spanne = IpoKalender.consistentOffer(offerOf("14.00-16.00", 10_000_000L, 1_000_000_000.0))
        assertEquals(150_000_000.0, spanne.volumen!!, 1.0)
        // a fitting source stays, also without shares or price
        assertEquals(168_888_880.0, IpoKalender.consistentOffer(offerOf("16.00", 10_555_555L, 168_888_880.0)).volumen!!, 1.0)
        assertEquals(5.0, IpoKalender.consistentOffer(offerOf("16.00", null, 5.0)).volumen!!, 0.0)
        assertEquals(5.0, IpoKalender.consistentOffer(offerOf(null, 100L, 5.0)).volumen!!, 0.0)
    }

    @Test fun headerNumberAndTabCountMatch() {
        assertEquals(75, IpoUebersicht.KOPF_TAGE)
        val heute = 20_000L
        fun createNew(tag: Long) = IpoKalender.Angebot("n$tag", null, "N$tag", null, null, null, null, tag, IpoKalender.Status.PREIS)
        val liste = listOf(createNew(heute - 30), createNew(heute - 60), createNew(heute - 75), createNew(heute - 76), createNew(heute + 1))
        // the tab shows all with a day from today minus 75 days on, the header counts the same ones
        assertEquals(4, IpoUebersicht.headerOf(liste, heute).gestartet)
    }

    @Test fun dateSentenceIsDropped() {
        val text = "Anthropic hat am 1. Juni 2026 vertraulich einen Prospektentwurf eingereicht; laut Wall Street Journal vom 18. September 2026 ist der Börsengang für November geplant, einen Termin hat das Unternehmen nicht bestätigt."
        assertEquals("Anthropic hat am 1. Juni 2026 vertraulich einen Prospektentwurf eingereicht.", Runde8aLogik.withoutDateSentence(text))
        assertEquals("Ohne Semikolon bleibt es.", Runde8aLogik.withoutDateSentence("Ohne Semikolon bleibt es."))
        val anderes = "Die Firma wächst; der Umsatz verdoppelte sich."
        assertEquals(anderes, Runde8aLogik.withoutDateSentence(anderes))
        val en = "Acme filed confidentially on 1 June 2026; according to a newspaper the IPO is planned for November, no date is confirmed."
        assertEquals("Acme filed confidentially on 1 June 2026.", Runde8aLogik.withoutDateSentence(en))
    }

    @Test fun secDocumentsWithoutReaderMode() {
        assertTrue(Rss.lacksReaderMode("https://www.sec.gov/Archives/edgar/data/1/2/s1.htm"))
    }

    // ------------------------------------------------------------ quarterly figures (876)

    @Test fun resultAndExpectationInSameUnit() {
        assertFalse(Gewinnueberraschung.isComparable(3.76, 1.07))
        assertTrue(Gewinnueberraschung.isComparable(0.58, 0.57))
        assertTrue(Gewinnueberraschung.isComparable(3.42, 3.94))
        // small amounts, even with a large factor, stay comparable
        assertTrue(Gewinnueberraschung.isComparable(0.30, 0.05))
        assertTrue(Gewinnueberraschung.isComparable(null, 1.0))
        assertTrue(Gewinnueberraschung.isComparable(-0.5, 2.0))
    }

    // ------------------------------------------------------------ economic dates (877)

    @Test fun sameNamedPriceIndicatorsGetMonthAndYear() {
        val namen = listOf("Consumer Price Index (CPI)", "Consumer Price Index (CPI)", "Retail Sales")
        val laender = listOf("United Kingdom", "United Kingdom", "United Kingdom")
        val minuten = listOf<Int?>(420, 420, 420)
        val werte = listOf(Runde8aLogik.numberFromText("3.6%"), Runde8aLogik.numberFromText("0.5%"), 1.0)
        assertEquals(listOf("JAHR", "MONAT", null), Runde8aLogik.periodSuffixes(namen, laender, minuten, werte))
        // single or without number: nothing
        assertEquals(listOf<String?>(null, null), Runde8aLogik.periodSuffixes(listOf("CPI", "CPI"), listOf("A", "B"), listOf(1, 1), listOf(1.0, 2.0)))
        assertEquals(listOf<String?>(null, null), Runde8aLogik.periodSuffixes(listOf("CPI", "CPI"), listOf("A", "A"), listOf(1, 1), listOf(null, 2.0)))
        assertEquals(-0.4, Runde8aLogik.numberFromText("−0.4%")!!, 1e-9)
        assertNull(Runde8aLogik.numberFromText(null))
    }

    // ------------------------------------------------------------ currencies (866) and crypto (871)

    @Test fun majorPairsAreTheDollarPairs() {
        for (s in listOf("EURUSD=X", "USDJPY=X", "GBPUSD=X", "USDCHF=X", "AUDUSD=X", "USDCAD=X", "NZDUSD=X")) assertEquals(s, "HAUPT", Suchgruppen.listGroup(s))
        assertEquals("NEBEN", Suchgruppen.listGroup("EURGBP=X"))
        assertEquals("NEBEN", Suchgruppen.listGroup("EURAUD=X"))
        assertEquals("NEBEN", Suchgruppen.listGroup("EURSEK=X"))
        assertEquals("SCHWELLEN", Suchgruppen.listGroup("EURIDR=X"))
        assertEquals("OHNE_EURO", Suchgruppen.listGroup("USDMXN=X"))
        // trading ranges stay with the old classification
        assertEquals("HAUPT", Suchgruppen.currencyGroup("EURAUD=X"))
        assertTrue(Suchgruppen.isPairWithCurrency("GBPUSD=X", "USD"))
        assertFalse(Suchgruppen.isPairWithCurrency("EURGBP=X", "USD"))
        assertFalse(Suchgruppen.isPairWithCurrency("EURUSD=X", ""))
    }

    @Test fun stablecoinsTopNoList() {
        val zeilen = listOf(
            Suchgruppen.KryptoZeile("BTC-EUR", "Bitcoin", kurs = 100.0, tag = -1.0, woche = -2.0, hoch52 = 200.0),
            Suchgruppen.KryptoZeile("USDT-EUR", "Tether", kurs = 0.9, tag = 0.2, woche = 1.1, hoch52 = 0.9),
            Suchgruppen.KryptoZeile("DOGE-EUR", "Dogecoin", kurs = 0.1, tag = 3.0, woche = 4.0, hoch52 = 0.2),
        )
        fun k(l: Suchgruppen.KryptoListe, w: Boolean = false, kat: String = "") = Suchgruppen.cryptoList(zeilen, l, w, kat).map { it.symbol.substringBefore('-') }
        assertEquals(listOf("DOGE"), k(Suchgruppen.KryptoListe.GEWINNER, true))
        assertEquals(listOf("DOGE", "BTC"), k(Suchgruppen.KryptoListe.HOCH).sortedBy { if (it == "DOGE") 0 else 1 })
        assertFalse(k(Suchgruppen.KryptoListe.HOCH).contains("USDT"))
        assertEquals(listOf("USDT"), k(Suchgruppen.KryptoListe.GEWINNER, true, "STABLECOIN"))
    }

    // ------------------------------------------------------------ savings plan (882, 883), inputs (894, 914)

    @Test fun depositsInTheYear() {
        assertEquals(52, Runde8aLogik.depositsPerYear(PlanInterval.WEEKLY))
        assertEquals(26, Runde8aLogik.depositsPerYear(PlanInterval.BIWEEKLY))
        assertEquals(12, Runde8aLogik.depositsPerYear(PlanInterval.MONTHLY))
        assertEquals(4, Runde8aLogik.depositsPerYear(PlanInterval.QUARTERLY))
    }

    @Test fun inputStartsAtCurrentValue() {
        assertEquals("25", Runde8aLogik.inputDefault(25.0))
        assertEquals("2,5", Runde8aLogik.inputDefault(2.5))
        assertEquals("20,25", Runde8aLogik.inputDefault(20.25))
        assertEquals("", Runde8aLogik.inputDefault(0.0))
        assertEquals("", Runde8aLogik.inputDefault(Double.NaN))
    }

    // ------------------------------------------------------------ watchlists (885), popular (886)

    @Test fun watchlistMessageNamesTheLists() {
        I18n.lang = Lang.DE
        val namen = listOf("Watchlist", "Zweite", "Dritte")
        val (dazu, weg) = Runde8aLogik.listMembershipChange(namen, setOf(0), setOf(0, 1))
        assertEquals(listOf("Zweite"), dazu)
        assertTrue(weg.isEmpty())
        assertEquals("Zu Zweite hinzugefügt", Runde8aLogik.watchChangeMessage(dazu, weg))
        val (d2, w2) = Runde8aLogik.listMembershipChange(namen, setOf(0, 1), emptySet())
        assertEquals("Von Watchlist, Zweite entfernt", Runde8aLogik.watchChangeMessage(d2, w2))
        assertEquals("Zu Dritte hinzugefügt. Von Watchlist entfernt", Runde8aLogik.watchChangeMessage(listOf("Dritte"), listOf("Watchlist")))
        assertNull(Runde8aLogik.watchChangeMessage(emptyList(), emptyList()))
    }

    @Test fun popularStocksForTheUs() {
        assertFalse(Runde8aLogik.isPopularForCountry("SAP.DE", "US"))
        assertTrue(Runde8aLogik.isPopularForCountry("SAP.DE", "DE"))
        assertTrue(Runde8aLogik.isPopularForCountry("AAPL", "US"))
    }

    // ------------------------------------------------------------ documents (892, 893, 898), review (903)

    @Test fun receiptAmountFromShownParts() {
        // market value 1,000.12 plus 1.10 gives exactly 1,001.22, even if the booked amount comes with a rounding remainder
        val tx = Transaction("x", 1L, TxType.BUY, "Anleihe", amount = -1000.1186, qty = 1.0, price = 1000.1186, fee = 1.10, tag = "BUY")
        assertEquals(-1001.22, Documents.visibleTotal(true, tx), 1e-9)
        // if the sum deviates by more than rounding, the booked amount applies
        val ab = Transaction("y", 1L, TxType.BUY, "X", amount = -500.0, qty = 1.0, price = 1000.0, fee = 1.10, tag = "BUY")
        assertEquals(-501.10, Documents.visibleTotal(true, ab), 1e-9)
    }

    @Test fun lineItemStatesDirection() {
        I18n.lang = Lang.DE
        val kauf = Transaction("a", 1L, TxType.BUY, "Intel", amount = -10.0, qty = 1.0, price = 10.0, tag = "BUY")
        val verkauf = Transaction("b", 1L, TxType.SELL, "Intel", amount = 10.0, qty = 1.0, price = 10.0, tag = "SELL")
        assertEquals("Kauf Intel", Documents.itemOf(kauf))
        assertEquals("Verkauf Intel", Documents.itemOf(verkauf))
        val einzahlung = Transaction("c", 1L, TxType.DEPOSIT, "Einzahlung", amount = 100.0, tag = "DEPOSIT")
        assertEquals("Einzahlung", Documents.itemOf(einzahlung))
    }

    @Test fun hiddenReceiptsShowNoAmounts() {
        val d = Documents.Document("Titel", "Sub", listOf("Kurswert" to "1.000,12 $", "Stück" to "2", "Nummer" to "AB12"))
        val v = Documents.maskedDocument(d, "$")
        assertEquals("•••• $", v.lines[0].second)
        assertEquals("2", v.lines[1].second)
        assertEquals("AB12", v.lines[2].second)
    }

    @Test fun duplicatedStartIsRemoved() {
        assertEquals("Konjunkturdaten schwächer als erwartet, Zinssenkungen wahrscheinlicher", Runde8aLogik.withoutDoubledStart("Konjunkturdaten: Konjunkturdaten schwächer als erwartet, Zinssenkungen wahrscheinlicher"))
        assertEquals("Konjunkturdaten: Zinsen steigen", Runde8aLogik.withoutDoubledStart("Konjunkturdaten: Zinsen steigen"))
        assertEquals("Ohne Doppelpunkt", Runde8aLogik.withoutDoubledStart("Ohne Doppelpunkt"))
    }
}
