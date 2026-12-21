package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Lot
import app.tryfolio.data.Order
import app.tryfolio.data.OrderType
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.Side
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

// minimal tests for the 9 engine and trading bugs confirmed in B12 (no. 1-8 and 10).
class Fassung084B11EngineTest {

    private val tag = 86_400_000L
    private fun ms(iso: String): Long = Instant.parse(iso).toEpochMilli()
    private fun tagMs(d: LocalDate, stunde: Int = 12): Long = d.toEpochDay() * tag + stunde * 3_600_000L

    @Before fun vorher() {
        Steuerland.setzen(null)
        Steuerland.einstellen("DE", -1.0)
    }

    @After fun nachher() {
        Steuerland.setzen(null)
        Steuerland.einstellen("DE", -1.0)
    }

    // no. 1: ERTRAG (interest/dividends/coupons) goes in DE into gainsGeneral and taxedGeneral
    @Test fun nr01ErtragInGainsUndTaxedGeneralErstattenBeiVerlust() {
        val zins = Tax.apply(TaxState(year = 2026), 1000.0, Tax.Kind.ERTRAG, 0.0, ms("2026-03-01T12:00:00Z"), Steuerland.DE)
        assertEquals(263.75, zins.tax, 1e-9)
        assertEquals(1000.0, zins.state.gainsGeneral, 1e-9)
        assertEquals(1000.0, zins.state.taxedGeneral, 1e-9)
        val verlust = Tax.apply(zins.state, -1000.0, Tax.Kind.GENERAL, 0.0, ms("2026-06-01T12:00:00Z"), Steuerland.DE)
        assertEquals(-263.75, verlust.tax, 1e-9)
        assertEquals(0.0, verlust.state.taxPaid, 1e-9)
        assertEquals(0.0, verlust.state.taxedGeneral, 1e-9)
        assertEquals(0.0, verlust.state.lossPotGeneral, 1e-9)
    }

    // no. 2: Tax.forYear does not go backwards; bond maturity from the previous year does not zero TaxState
    @Test fun nr02VorjahresFaelligkeitSetztTaxStateNichtZurueck() {
        val stand2027 = TaxState(year = 2027, taxPaid = 50.0, allowanceUsed = 200.0)
        val unveraendert = Tax.forYear(stand2027, ms("2026-12-20T12:00:00Z"), Steuerland.DE)
        assertEquals(stand2027, unveraendert)

        val b = Anleihen.Anleihe(Anleihen.Aussteller.DE, 2, LocalDate.of(2026, 1, 3), 4000)
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 2, LocalDate.of(2024, 12, 20), 3000)
        var acc = Account(cash = 10_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, b.id, "Bond B", b.id, 1.0, Anleihen.NENNWERT, now = tagMs(LocalDate.of(2026, 1, 3)), fee = 0.0).account
        acc = Trading.buy(acc, a.id, "Bond A", a.id, 1.0, Anleihen.NENNWERT, now = tagMs(LocalDate.of(2026, 6, 1)), fee = 0.0).account
        val res = Anleihen.fortschreiben(acc, ms("2027-01-05T12:00:00Z"), 1.0, 1000.0)
        assertEquals(2027, res.tax.year)
        // coupon B (40 EUR in 2027) and coupon A (30 EUR caught up in 2027) stay within the allowance
        assertEquals(70.0, res.tax.allowanceUsed, 1e-9)
        assertTrue(res.transactions.any { it.tag == "BOND_MATURITY" && it.key == a.id })
    }

    // no. 3: in-the-money credit spread can be closed via gruppeSchliessen (all or nothing)
    @Test fun nr03CreditSpreadImGeldSchliesstMitGegenbein() {
        val jetzt = ms("2026-06-01T10:00:00Z")
        val verfall = jetzt + 30 * tag
        val kurz = Derivative(
            id = Derivatives.idOf(DerivativeKind.PUT, "ACME", 500.0, verfall, 1.0, "G_ITMV"),
            underlying = "ACME", underlyingName = "Acme", kind = DerivativeKind.PUT, strike = 500.0, ratio = 1.0,
            expiry = verfall, vol = 0.3, createdAt = jetzt, ccy = "EUR", issuer = Derivatives.HOUSE, verkauft = true, gruppe = "G_ITM",
        )
        val lang = Derivative(
            id = Derivatives.idOf(DerivativeKind.PUT, "ACME", 490.0, verfall, 1.0, "G_ITM"),
            underlying = "ACME", underlyingName = "Acme", kind = DerivativeKind.PUT, strike = 490.0, ratio = 1.0,
            expiry = verfall, vol = 0.3, createdAt = jetzt, ccy = "EUR", issuer = Derivatives.HOUSE, verkauft = false, gruppe = "G_ITM",
        )
        val start = Account(
            cash = 1_000.0, deposited = 1_000.0,
            transactions = listOf(Transaction("e", jetzt - tag, TxType.DEPOSIT, "Einzahlung", amount = 1_000.0)),
        )
        val offen = StillhalterDepot.eroeffnen(
            start,
            listOf(
                StillhalterDepot.Bein(kurz.id, "Put 500", "ACME", -10.0, kurz, 12.0),
                StillhalterDepot.Bein(lang.id, "Put 490", "ACME", 10.0, lang, 7.0),
            ),
            "G_ITM", 1.0, jetzt, fee = 1.0, allowance = 1_000.0,
        )
        assertTrue(offen.ok)
        // buyback costs 2,000 EUR (> balance 1,048), counter leg brings 1,900 EUR -> net 102 EUR costs
        val zu = StillhalterDepot.gruppeSchliessen(
            offen.account, "G_ITM", { p -> if (p.verkauft) 200.0 else 190.0 }, jetzt + tag, fee = 1.0, allowance = 1_000.0,
        )
        assertTrue(zu.ok)
        assertTrue(zu.account.positions.isEmpty())
        assertTrue(zu.account.bindungen.isEmpty())
        assertEquals(946.0, zu.account.cash, 1e-9)
        // without sufficient balance even net, everything stays unchanged
        val knapp = offen.account.copy(cash = 50.0)
        val nein = StillhalterDepot.gruppeSchliessen(
            knapp, "G_ITM", { p -> if (p.verkauft) 200.0 else 190.0 }, jetzt + tag, fee = 1.0, allowance = 1_000.0,
        )
        assertFalse(nein.ok)
        assertEquals(Err.NOT_ENOUGH_CASH, nein.error)
        assertEquals(knapp, nein.account)
    }

    // no. 4: heuteVerkauft uses Devisen.eurJeVortag instead of raw prevClose for forex
    @Test fun nr04HeuteVerkauftBeiDevisenNutztEurJeVortag() {
        val gestern = ms("2026-06-14T10:00:00Z")
        val heute = ms("2026-06-15T10:00:00Z")
        val paar = "EURJPY=X"
        var acc = Account(cash = 10_000.0, deposited = 10_000.0)
        acc = Trading.buy(acc, paar, "EUR/JPY", paar, 100_000.0, 1.0 / 164.0, now = gestern, fee = 0.0).account
        acc = Trading.sell(acc, paar, 100_000.0, 1.0 / 165.0, now = heute, fee = 0.0).account
        val q = Quote(symbol = paar, price = 1.0, prevClose = 164.0 / 165.0, nativeCurrency = "JPY", nativePrice = 165.0, updatedAt = heute)
        val v = Trading.value(acc, mapOf(paar to q), heute)
        assertEquals(100_000.0 * (1.0 / 165.0 - 1.0 / 164.0), v.verkauftHeute, 1e-6)
        assertEquals(100_000.0 / 164.0, v.verkauftHeuteBasis, 1e-6)
    }

    // no. 5: knocked-out mini futures are valued at max(KO_RESIDUAL, restwert)
    @Test fun nr05AusgeknockterMiniFutureMitRestwertBewertet() {
        val jetzt = ms("2026-06-15T10:00:00Z")
        val d = Derivative(
            id = "ko-mini", underlying = "DAX", underlyingName = "DAX",
            kind = DerivativeKind.KO_LONG, strike = 18_000.0, barrier = 18_090.0, ratio = 100.0,
            knockedOutAt = jetzt, restwert = 0.90,
        )
        val acc = Account(cash = 100.0, positions = listOf(Position(d.id, "Mini Long", "DAX", 1000.0, 2.0, jetzt - tag, d)))
        val q = mapOf("DAX" to Quote("DAX", price = 18_050.0, prevClose = 18_100.0, updatedAt = jetzt))
        val v = Trading.value(acc, q, jetzt)
        assertEquals(0.90, v.positions.single().price, 1e-9)
        assertEquals(0.90, v.positions.single().prevPrice, 1e-9)
        assertEquals(900.0, v.positions.single().value, 1e-9)
        assertEquals(0.90, Trading.priceOf(d.id, "DAX", d, emptyMap(), jetzt), 1e-9)
    }

    // no. 6: forex exemption limit computes the annual sum as a whole (crossing upwards and downwards)
    @Test fun nr06DevisenFreigrenzeRechnetJahressummeAlsGanzes() {
        val jetzt = ms("2026-06-15T10:00:00Z")
        val teile = listOf(Lot(100.0, 0.8, ms("2026-02-01T10:00:00Z")))
        val lu = Steuerland.Regel("LU", Steuerland.Eintrag(kurs = 42.0, devArt = "KURS", devFreigrenze = 500.0), false, null)
        // +400 below limit, then +200 -> the whole 600 taxed (252 EUR)
        val r1 = DevisenSteuer.verkauf(TaxState(), teile, 1.0, 0.0, 400.0, 0.0, jetzt, lu)
        assertEquals(0.0, r1.tax, 1e-9)
        val r2 = DevisenSteuer.verkauf(r1.state, teile, 1.0, 0.0, 200.0, 0.0, jetzt, lu)
        assertEquals(252.0, r2.tax, 1e-9)
        assertEquals(252.0, r2.state.taxPaid, 1e-9)
        // then -400 -> sum 200 below limit -> full 252 EUR back
        val r3 = DevisenSteuer.verkauf(r2.state, teile, 1.0, 0.0, -400.0, 0.0, jetzt, lu)
        assertEquals(-252.0, r3.tax, 1e-9)
        assertEquals(0.0, r3.state.taxPaid, 1e-9)
        // first -400, then +1000 -> net sum 600 taxed (252 EUR)
        val v1 = DevisenSteuer.verkauf(TaxState(), teile, 1.0, 0.0, -400.0, 0.0, jetzt, lu)
        val v2 = DevisenSteuer.verkauf(v1.state, teile, 1.0, 0.0, 1000.0, 0.0, jetzt, lu)
        assertEquals(252.0, v2.tax, 1e-9)
    }

    // no. 7: bond coupon is not lost on a sale on the coupon day
    @Test fun nr07AnleiheKuponBeiVerkaufAmKupontagErhalten() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, LocalDate.of(2026, 1, 1), 4000)
        var acc = Account(cash = 10_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, a.id, "Bund", a.id, 1.0, Anleihen.NENNWERT, now = tagMs(LocalDate.of(2026, 1, 1)), fee = 0.0).account
        // sold completely early on the coupon day before fortschreiben ran
        acc = Trading.sell(acc, a.id, 1.0, Anleihen.NENNWERT, now = tagMs(LocalDate.of(2027, 1, 1), 8), fee = 0.0).account
        assertTrue(acc.positions.isEmpty())
        assertTrue(Anleihen.hatAnleihen(acc))
        val nach = Anleihen.fortschreiben(acc, tagMs(LocalDate.of(2027, 1, 1), 13), 1.0, 1000.0)
        val kupon = nach.transactions.single { it.tag == "COUPON" }
        assertEquals(1.0, kupon.qty, 1e-9)
        assertEquals(40.0, kupon.amount + kupon.tax, 1e-9)
    }

    // no. 8: bookDividends does not cancel the entitlement on repurchase or partial import after the ex-date
    @Test fun nr08DividendeNachWiederkaufUndTeilImportZwischenExUndZahltag() {
        val ex = ms("2026-02-10T08:00:00Z")
        val zahlung = ms("2026-02-15T12:00:00Z")
        // case 1: full sale after ex-date, then repurchase before pay date
        var a = Account(cash = 20_000.0, tax = TaxState(year = 2026))
        a = Trading.buy(a, "SAP.DE", "SAP", "SAP.DE", 100.0, 100.0, now = ms("2026-01-01T12:00:00Z"), fee = 0.0).account
        a = Trading.sell(a, "SAP.DE", 100.0, 100.0, now = ms("2026-02-11T12:00:00Z"), fee = 0.0).account
        a = Trading.buy(a, "SAP.DE", "SAP", "SAP.DE", 10.0, 100.0, now = ms("2026-02-12T12:00:00Z"), fee = 0.0).account
        val d1 = Trading.bookDividends(a, listOf(Trading.Dividend("SAP.DE", ex, 1.0)), zahlung).transactions.single { it.type == TxType.DIVIDEND }
        assertEquals(100.0, d1.qty, 1e-9)
        assertEquals(100.0, d1.amount + d1.tax, 1e-9)

        // case 2: partial import after ex-date into an existing position (only the old holding counts)
        var b = Account(cash = 20_000.0, tax = TaxState(year = 2026))
        b = Trading.buy(b, "SAP.DE", "SAP", "SAP.DE", 100.0, 100.0, now = ms("2026-01-01T12:00:00Z"), fee = 0.0).account
        b = Trading.importPosition(b, "SAP.DE", "SAP", 20.0, 95.0, purchasedAt = ms("2026-01-05T12:00:00Z"), now = ms("2026-02-12T12:00:00Z")).account
        val d2 = Trading.bookDividends(b, listOf(Trading.Dividend("SAP.DE", ex, 1.0)), zahlung).transactions.single { it.type == TxType.DIVIDEND }
        assertEquals(100.0, d2.qty, 1e-9)
        assertEquals(100.0, d2.amount + d2.tax, 1e-9)
    }

    // no. 10: dividendenWiederanlegen limits to acc.frei instead of acc.cash
    @Test fun nr10DividendenWiederanlegenNutztFreiesGuthaben() {
        val kauf = ms("2026-01-10T10:00:00Z")
        val ex = ms("2026-02-10T08:00:00Z")
        val jetzt = ms("2026-02-15T10:00:00Z")
        var acc = Account(cash = 20_000.0, deposited = 20_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, "SAP.DE", "SAP", "SAP.DE", 100.0, 100.0, now = kauf, fee = 0.0).account
        acc = Trading.bookDividends(acc, listOf(Trading.Dividend("SAP.DE", ex, 1.0)), jetzt, allowance = 1000.0, wiederanlageGlobal = true)
        // open buy order reserves 950 EUR (10 * 94.9 + 1 EUR fee) -> with cash 1,000, 50 EUR are free
        val order = Order("o1", "AAPL", "Apple", "AAPL", Side.BUY, OrderType.LIMIT, 10.0, limitPrice = 94.9, createdAt = kauf)
        acc = acc.copy(cash = 1_000.0, orders = listOf(order))
        assertEquals(50.0, acc.frei, 1e-9)
        val q = mapOf("SAP.DE" to Quote("SAP.DE", price = 100.0, updatedAt = jetzt))
        val res = Trading.dividendenWiederanlegen(acc, q, jetzt, Trading.Spread(stockBps = 0.0), global = true)
        val reinv = res.transactions.single { it.type == TxType.BUY && it.via == Trading.VIA_DIVIDENDE }
        assertEquals(50.0, -reinv.amount, 1e-6)
        assertEquals(950.0, res.cash, 1e-6)
        assertEquals(0.0, res.frei, 1e-6)
    }
}
