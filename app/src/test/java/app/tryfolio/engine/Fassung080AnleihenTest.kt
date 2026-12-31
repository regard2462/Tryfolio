package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Settings
import app.tryfolio.data.TxType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

// Government bonds as a position: price, accrued interest, coupons, redemption, rounding, adding to a position, backup.
class Fassung080AnleihenTest {

    @Before fun beforeState() { Steuerland.setTo(null); Steuerland.einstellen("DE", -1.0) }
    @After fun afterState() { Steuerland.setTo(null); Steuerland.einstellen("DE", -1.0) }

    private val tag0 = LocalDate.of(2026, 1, 1)
    private fun ms(d: LocalDate, stunde: Int = 12) = d.toEpochDay() * 86_400_000L + stunde * 3_600_000L
    private fun bondPosition(milli: Int = 3000, laufzeit: Int = 10, a: Anleihen.Aussteller = Anleihen.Aussteller.DE) = Anleihen.Anleihe(a, laufzeit, tag0, milli)

    // Account with a bond: buys on the issue day at par
    private fun kaufen(qty: Double, a: Anleihen.Anleihe): Account {
        val r = Trading.buy(Account(cash = 50_000.0), a.id, "Anleihe", a.id, qty, Anleihen.NENNWERT, now = ms(a.ausgabe))
        assertTrue(r.ok)
        return r.account
    }

    @Test fun priceAtCouponEqualYieldIsHundred() {
        assertEquals(100.0, Anleihen.priceFor(bondPosition(3000), tag0, 3.0).kurs, 1e-9)
        assertEquals(100.0, Anleihen.priceFor(bondPosition(4125, 10, Anleihen.Aussteller.US), tag0, 4.125).kurs, 1e-9)
        assertEquals(100.0, Anleihen.priceFor(bondPosition(2800, 30, Anleihen.Aussteller.EU), tag0, 2.8).kurs, 1e-9)
    }

    @Test fun priceFallsWithRisingYield() {
        val a = bondPosition(3000)
        val p3 = Anleihen.priceFor(a, tag0, 3.0).kurs
        val p4 = Anleihen.priceFor(a, tag0, 4.0).kurs
        val p2 = Anleihen.priceFor(a, tag0, 2.0).kurs
        assertTrue(p4 < p3 && p3 < p2)
        val stand = Anleihen.stateOf(a, tag0, Marktkurven.Kurve(0, listOf(Marktkurven.Punkt(365, 3.0), Marktkurven.Punkt(7300, 3.0))))
        assertTrue(stand.anstieg < 0 && stand.duration > 5.0)
    }

    @Test fun accruedInterestGrowsWithInterestDays() {
        val a = bondPosition(3000)
        val tag = LocalDate.of(2026, 7, 2)
        val p = Anleihen.priceFor(a, tag, 3.0)
        assertEquals(3.0 * 182.0 / 365.0, p.stueckzinsen, 1e-9)
        assertEquals(p.kurs + p.stueckzinsen, p.voll, 1e-12)
    }

    @Test fun couponIsCreditedOnDueDate() {
        val a = bondPosition(3000)
        val konto = kaufen(2.0, a)
        val vorher = konto.cash
        // Before the date nothing happens
        assertEquals(vorher, Anleihen.rollForward(konto, ms(a.kupons[0], 0) - 3_600_000L, 1.0, 1000.0).cash, 1e-9)
        val nachher = Anleihen.rollForward(konto, ms(a.kupons[0], 13), 1.0, 1000.0)
        val kupon = nachher.transactions.single { it.tag == "COUPON" }
        assertEquals(TxType.DIVIDEND, kupon.type)
        assertEquals(60.0, kupon.amount + kupon.tax, 1e-9)
        assertEquals(vorher + kupon.amount, nachher.cash, 1e-9)
        // A second run does not book again
        assertEquals(nachher.cash, Anleihen.rollForward(nachher, ms(a.kupons[0], 14), 1.0, 1000.0).cash, 1e-9)
    }

    @Test fun maturityRepaysAndClosesPosition() {
        val a = bondPosition(3000, 2)
        val konto = kaufen(3.0, a)
        val ende = Anleihen.rollForward(konto, ms(a.faelligkeit, 14), 1.0, 1000.0)
        assertTrue(ende.positions.isEmpty())
        assertEquals(2, ende.transactions.count { it.tag == "COUPON" })
        val rueck = ende.transactions.single { it.tag == "BOND_MATURITY" }
        assertEquals(TxType.EXPIRY, rueck.type)
        assertEquals(3000.0, rueck.amount + rueck.tax, 1e-6)
        assertEquals(3.0, rueck.qty, 1e-9)
    }

    @Test fun couponIsRoundedToStep() {
        val d = LocalDate.of(2026, 3, 1)
        assertEquals(2600, Anleihen.createNew(Anleihen.Aussteller.DE, 10, d, 2.5949).kuponMilli)
        assertEquals(4000, Anleihen.createNew(Anleihen.Aussteller.US, 10, d, 4.06).kuponMilli)
        assertEquals(4125, Anleihen.createNew(Anleihen.Aussteller.US, 10, d, 4.07).kuponMilli)
        assertEquals(0, Anleihen.createNew(Anleihen.Aussteller.EU, 5, d, -0.3).kuponMilli)
    }

    @Test fun sameDayRepurchaseIncreasesSameBond() {
        val a = Anleihen.createNew(Anleihen.Aussteller.DE, 10, tag0, 2.61)
        val b = Anleihen.createNew(Anleihen.Aussteller.DE, 10, tag0, 2.61)
        assertEquals(a.id, b.id)
        assertEquals(a, Anleihen.parse(a.id))
        var konto = kaufen(2.0, a)
        konto = Trading.buy(konto, b.id, "Anleihe", b.id, 3.0, Anleihen.NENNWERT, now = ms(tag0, 13)).account
        assertEquals(1, konto.positions.size)
        assertEquals(5.0, konto.positions.single().qty, 1e-9)
        assertNull(Anleihen.parse("BOND:XX:10:20260101:3000"))
        assertNull(Anleihen.parse("AAPL"))
    }

    @Test fun oldBackupLoadsAndBondsRoundTripUnchanged() {
        val alt = """{"app":"tryfolio","format":2,"account":{"cash":100.0}}"""
        assertTrue(Backup.parse(alt) is Backup.Outcome.Ok)
        val a = bondPosition(3000)
        val konto = Anleihen.rollForward(kaufen(2.0, a), ms(a.kupons[0], 13), 1.0, 1000.0)
        val text = Backup.export(konto, Settings())
        val ok = Backup.parse(text) as Backup.Outcome.Ok
        assertEquals(konto.positions, ok.payload.account.positions)
        assertEquals(1, ok.payload.account.transactions.count { it.tag == "COUPON" })
        assertNotNull(ok.payload.account.positions.single().key.let { Anleihen.parse(it) })
    }

    @Test fun taxFreeCouponByCountryRule() {
        val e = Steuerland.Eintrag(kurs = 25.0, ertrag = 25.0, anleiheKupon = "FREI", anleiheKursFrei = listOf("DE"))
        Steuerland.setTo(Steuerland.Datei(1, "", mapOf("2026" to mapOf("XX" to e))))
        Steuerland.einstellen("XX", -1.0)
        val a = bondPosition(3000)
        val nachher = Anleihen.rollForward(kaufen(2.0, a), ms(a.kupons[0], 13), 1.0, 0.0)
        val kupon = nachher.transactions.single { it.tag == "COUPON" }
        assertEquals(0.0, kupon.tax, 1e-9)
        assertEquals(60.0, kupon.amount, 1e-9)
        assertTrue(Steuerland.isBondPriceGainExempt(Steuerland.activeOnes(), "DE"))
        assertTrue(!Steuerland.isBondPriceGainExempt(Steuerland.activeOnes(), "US"))
    }
}
