package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.KursFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

// [0.90] The real path: typed price -> Fmt.kaufpreisAusEingabe -> Trading.importPosition -> ValuedPosition and KursFormat of the
// position page, with the real timestamps of the Yahoo daily candles of EURUSD=X (00:00 London = 23:00 UTC of the previous day in summer).
class Fassung090KaufpreisWegTest {
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()
    private fun kerze(stempel: String, kurs: Double) = Candle(ms(stempel), kurs, kurs, kurs, kurs)

    // Extract from pruef090/kauftag/eurusd10.json: timestamp (UTC) and close
    private val verlauf = listOf(
        kerze("2025-07-15T23:00:00Z", 1.1607391834259033), // Trading day Wed 16.07.
        kerze("2025-07-16T23:00:00Z", 1.1635754108428955), // Do 17.07.
        kerze("2025-07-17T23:00:00Z", 1.161548137664795),  // Fr 18.07.
        kerze("2025-07-20T23:00:00Z", 1.1630746126174927), // Mo 21.07.
        kerze("2025-07-21T23:00:00Z", 1.1694538593292236), // Di 22.07.
        kerze("2025-07-22T23:00:00Z", 1.1739156246185303), // Mi 23.07.
        kerze("2026-12-14T23:00:00Z", 1.0739),             // Di 15.12.
        kerze("2026-12-15T23:00:00Z", 1.0742),             // Wed 16.12. (today, running candle)
    )
    private val winter = listOf(
        kerze("2025-01-06T00:00:00Z", 1.0305347442626953),
        kerze("2025-01-07T00:00:00Z", 1.0386372804641724),
        kerze("2025-01-08T00:00:00Z", 1.034554123878479),
    ) + verlauf

    private val jetzt = ms("2026-12-16T09:00:00Z")
    // Purchase date as in the import screen: noon local time (Zurich, summer UTC+2)
    private val kauf = ms("2025-07-21T10:00:00Z")

    // Rate of the listing (nativePrice divided by price) deviates slightly from the dollar rate of the display, as in practice
    private val dollarAnzeige = 1.0739
    private val dollarNotierung = 1.0742

    @Before fun vorbereiten() {
        I18n.lang = Lang.EN
        Fmt.stufe = 0
        Fmt.basis = "USD"
        Fmt.basisJeEuro = dollarAnzeige
        Fmt.usdJeEuro = dollarAnzeige
        KaufTagKurs.setzen("USD", winter)
        KaufTagKurs.anzeige = { Fmt.anzeigeWaehrung to Fmt.anzeigeJeEuro }
    }

    @After fun zurueck() {
        KaufTagKurs.leeren()
        Fmt.stufe = 0; Fmt.usdJeEuro = 0.0; Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun buchen(eingabe: Double, zeit: Long, heute: Double, stueck: Double = 5.0) =
        Trading.importPosition(Trading.fresh(), "MSFT", "Microsoft", stueck, Fmt.kaufpreisAusEingabe(eingabe, zeit, heute), zeit, jetzt)
            .account.positions.single()

    @Test fun kerzeAmHandelstagGiltFuerDasKaufdatum() {
        // Monday 21.07.: candle with timestamp 20.07. 23:00 UTC, not that of Tuesday
        assertEquals(1.1630746126174927, KaufTagKurs.kursFuerKauf("USD", kauf, dollarAnzeige), 1e-12)
        // Tuesday 22.07. gets the candle with timestamp 21.07. 23:00
        assertEquals(1.1694538593292236, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-22T10:00:00Z"), dollarAnzeige), 1e-12)
        // Saturday and Sunday: close of Friday 18.07. (timestamp 17.07. 23:00)
        assertEquals(1.161548137664795, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-19T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.161548137664795, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-20T10:00:00Z"), dollarAnzeige), 1e-12)
    }

    @Test fun winterstempelBeiNullUhrBleibenAmGleichenTag() {
        assertEquals(1.0386372804641724, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-07T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.0305347442626953, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-06T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.0305347442626953, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-05T10:00:00Z"), dollarAnzeige), 1e-12) // Sunday: before series
    }

    @Test fun handelstagDerKerze() {
        assertEquals(java.time.LocalDate.of(2025, 7, 21).toEpochDay(), KaufTagKurs.handelstag(ms("2025-07-20T23:00:00Z")))
        assertEquals(java.time.LocalDate.of(2025, 1, 7).toEpochDay(), KaufTagKurs.handelstag(ms("2025-01-07T00:00:00Z")))
        // Exchanges with daily candles during the UTC day (US, 13:30 UTC) stay on the day
        assertEquals(java.time.LocalDate.of(2025, 7, 21).toEpochDay(), KaufTagKurs.handelstag(ms("2025-07-21T13:30:00Z")))
    }

    @Test fun msftMitNotierungswaehrungZeigtGenauDieEingabe() {
        // Display USD, MSFT listed in USD: the position detail calculates with the rate of the listing
        val nativ = KaufTagKurs.nativKurs("USD", "USD", dollarNotierung)
        assertEquals(dollarNotierung, nativ!!, 0.0)
        val p = buchen(510.05, kauf, nativ)
        val vp = ValuedPosition(p, price = 400.0, prevPrice = 400.0)
        val kf = KursFormat(null, null, 0.0, 0.0, dollarNotierung, "USD")
        assertEquals(dollarNotierung, kf.nativKurs!!, 0.0)
        // Average price as the position detail shows it (kaufFaktor with the rate of the listing)
        val avg = p.avgPrice * KaufTagKurs.faktor(p, "USD", kf.nativKurs!!) * kf.nativKurs!!
        assertEquals(510.05, avg, 1e-9)
        assertTrue(kf.preis(p.avgPrice * KaufTagKurs.faktor(p, "USD", kf.nativKurs!!)).contains("510.05"))
        // Booking in euros = input divided by rate of the trading day
        assertEquals(510.05 / 1.1630746126174927, p.avgPrice, 1e-9)
        // Purchase value of the portfolio list (Fmt.money with the rate of the display) = units times input
        assertEquals(5 * 510.05, Fmt.anzeige(vp.invested), 1e-6)
        assertEquals("$2,550.25", Fmt.money(vp.invested))
    }

    @Test fun andereWaehrungAlsNotierungZeigtGenauDieEingabe() {
        // Display USD, stock not listed in USD (no rate of the listing): rate of the display
        assertNull(KaufTagKurs.nativKurs("USD", "EUR", 1.0))
        assertNull(KaufTagKurs.nativKurs("EUR", "EUR", 1.0))
        val p = buchen(233.0, kauf, dollarAnzeige, 10.0)
        val vp = ValuedPosition(p, price = 200.0, prevPrice = 200.0)
        assertEquals(233.0, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarAnzeige) * dollarAnzeige, 1e-9)
        assertEquals(2330.0, Fmt.anzeige(vp.invested), 1e-6)
    }

    @Test fun kaufHeuteZeigtGenauDieEingabeMitNotierungskurs() {
        val heute = ms("2026-12-16T08:00:00Z")
        val p = buchen(428.05, heute, dollarNotierung)
        assertEquals(428.05, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarNotierung) * dollarNotierung, 1e-9)
    }

    @Test fun vorschlagUndZeileSindDieselbeZahl() {
        // Closing price in euros (intraday series converted with today's rate): 509.90 dollars
        val euro = 509.90 / dollarNotierung
        // Listing in the display currency: the real closing price in dollars, shared by the price field and the row
        val nativ = Fmt.kaufpreisZurEingabe(euro, kauf, dollarNotierung, nativ = true)
        assertEquals(509.90, nativ, 1e-9)
        // Booked and displayed: 509,90 again
        val p = buchen(nativ, kauf, dollarNotierung)
        assertEquals(509.90, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarNotierung) * dollarNotierung, 1e-9)
        // Euro stock in dollar display: euro price times rate of the trading day, booking returns the euro price
        val z = Fmt.kaufpreisZurEingabe(233.0, kauf, dollarAnzeige, nativ = false)
        assertEquals(233.0 * 1.1630746126174927, z, 1e-9)
        assertEquals(233.0, Fmt.kaufpreisAusEingabe(z, kauf, dollarAnzeige), 1e-9)
    }

    @Test fun euroAnzeigeBleibt() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 1.0; Fmt.stufe = 0
        // Display currency is now euro (level 0 = chosen currency)
        assertEquals(147.0, Fmt.kaufpreisAusEingabe(147.0, kauf), 0.0)
    }
}
