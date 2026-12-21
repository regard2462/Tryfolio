package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Derivative
import app.tryfolio.data.Quote
import app.tryfolio.data.Settings
import app.tryfolio.i18n.Hebel084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// B40: artificial ISIN of the leveraged products (ZZTRY, check digit per ISO 6166) and leveraged products on the watchlist.
class Fassung084B40HebelWatchlistTest {

    private val now = 1_800_000_000_000L
    private fun quote(eur: Double, prev: Double = eur, at: Long = now) =
        Quote("NVDA", "NVIDIA", price = eur, prevClose = prev, nativeCurrency = "USD", nativePrice = eur / 0.85, updatedAt = at, marketState = "REGULAR")

    private fun call(): Derivative =
        Derivatives.warrants("NVDA", "NVIDIA", 200.0, "USD", 0.4, call = true, now = now).first { it.expiry > now + 60 * 86_400_000L }

    private fun ko(): Derivative = Derivatives.knockout("NVDA", "NVIDIA", 200.0, "USD", true, 5.0, now)

    // second, independent check digit: Luhn computed from the left, parity by the length of the digit sequence
    private fun luhnOk(isin: String): Boolean {
        val z = isin.map { if (it.isDigit()) it.toString() else (it - 'A' + 10).toString() }.joinToString("")
        var s = 0
        z.forEachIndexed { i, c ->
            var n = c - '0'
            if ((z.length - i) % 2 == 0) { n *= 2; if (n > 9) n -= 9 }
            s += n
        }
        return s % 10 == 0
    }

    @Test fun isinIsSyntheticButWellFormedWithValidCheckDigit() {
        val alle = Derivatives.warrants("NVDA", "NVIDIA", 200.0, "USD", 0.4, call = true, now = now) +
            Derivatives.warrants("NVDA", "NVIDIA", 200.0, "USD", 0.4, call = false, now = now) +
            Derivatives.knockouts("NVDA", "NVIDIA", 200.0, "USD", true, now = now) +
            Derivatives.knockouts("NVDA", "NVIDIA", 200.0, "USD", false, now = now)
        assertTrue(alle.size > 1000)
        val isins = alle.map { Derivatives.isinFor(it) }
        for (i in isins) {
            assertEquals(12, i.length)
            assertTrue(i, i.startsWith("ZZTRY"))
            assertTrue(i, i.all { it in '0'..'9' || it in 'A'..'Z' })
            assertTrue(i, Wertsuche.isCheckDigitValid(i))
            assertTrue(i, luhnOk(i))
            assertEquals(Wertsuche.Art.ISIN, Wertsuche.evaluate(i).art)
            assertTrue(Derivatives.isAppIsin(i))
        }
        // the same identifier gives the same ISIN, different products give different ones
        assertEquals(alle.map { it.id }.distinct().size, isins.distinct().size)
        assertEquals(Derivatives.isinFor(alle[0]), Derivatives.isin(alle[0].id))
    }

    @Test fun isinFixedCheckValues() {
        // expectation computed independently in Python (FNV-1a, mixing, base 34, Luhn)
        assertEquals("ZZTRYTMQKWN4", Derivatives.isin("CALL|AAPL|2000000|20442|10"))
        assertEquals("ZZTRY2N6K934", Derivatives.isin("KO_LONG|SAP.DE|1500000|0|1"))
        assertEquals("ZZTRYP808H62", Derivatives.isin("PUT|NVDA|1800000|20500|1"))
    }

    @Test fun checkDigitDetectsWrongAndRealIsin() {
        assertTrue(Wertsuche.isCheckDigitValid("US0378331005"))
        assertFalse(Wertsuche.isCheckDigitValid("US0378331006"))
        assertTrue(luhnOk("US0378331005") && !luhnOk("US0378331006"))
        val g = Derivatives.isin("CALL|AAPL|2000000|20442|10")
        val falsch = g.dropLast(1) + ((g.last() - '0' + 1) % 10)
        assertFalse(Wertsuche.isCheckDigitValid(falsch))
        assertEquals(Wertsuche.Art.ISIN_PRUEFZIFFER, Wertsuche.evaluate(falsch).art)
        assertFalse(Derivatives.isAppIsin("US0378331005"))
    }

    @Test fun recognizesLeverageIds() {
        assertTrue(Derivatives.isDerivativeId(call().id))
        assertTrue(Derivatives.isDerivativeId(ko().id))
        assertFalse(Derivatives.isDerivativeId("AAPL"))
        assertFalse(Derivatives.isDerivativeId("SAP.DE"))
    }

    @Test fun leverageProductsAreNotInSymbols() {
        val c = call()
        var a = Account(ersteListe = listOf("AAPL"))
        a = Watchlisten.addLeverageProduct(a, c, 1.5, now)
        assertTrue(Watchlisten.isDerivativeWatched(a, c.id))
        assertEquals(listOf("AAPL"), a.watchlist)
        assertEquals(listOf("AAPL"), a.watchlisten[0].symbole)
        assertEquals(listOf(c), a.watchlisten[0].hebel)
        assertEquals(1.5, a.watchMeta.getValue(c.id).price, 0.0)
        // adding twice changes nothing
        assertEquals(a, Watchlisten.addLeverageProduct(a, c, 2.0, now))
        a = Watchlisten.removeLeverageProduct(a, c.id)
        assertFalse(Watchlisten.isDerivativeWatched(a, c.id))
        assertTrue(a.watchlisten[0].hebel.isEmpty())
    }

    @Test fun factorCertificatesAreNotWatched() {
        val f = Derivatives.factors("NVDA", "NVIDIA", 200.0, now = now).first()
        assertFalse(Watchlisten.isWatchable(f))
        assertEquals(Account(), Watchlisten.addLeverageProduct(Account(), f, 1.0, now))
    }

    @Test fun selectDeleteMergeMultipleLists() {
        val c = call(); val k = ko()
        var a = Watchlisten.createNew(Account(), "Hebel")
        a = Watchlisten.chooseDerivativeLists(a, c, 1.0, now, setOf(0, 1))
        a = Watchlisten.chooseDerivativeLists(a, k, 1.0, now, setOf(1))
        assertEquals(setOf(0, 1), Watchlisten.listsContaining(a, c.id))
        assertEquals(setOf(1), Watchlisten.listsContaining(a, k.id))
        assertEquals(setOf(c.id, k.id), a.hebelAlle.map { it.id }.toSet())
        a = Watchlisten.chooseDerivativeLists(a, c, 1.0, now, setOf(1))
        assertEquals(setOf(1), Watchlisten.listsContaining(a, c.id))
        // delete the first list: the second moves up and brings its products with it
        val b = Watchlisten.deleteItem(a, 0)
        assertEquals(1, b.watchlisten.size)
        assertEquals(setOf(c.id, k.id), b.watchlisten[0].hebel.map { it.id }.toSet())
        val v = Watchlisten.mergeAccounts(Account(ersteListeHebel = listOf(c)), Account(ersteListeHebel = listOf(c, k)))
        assertEquals(listOf(c.id, k.id), v.ersteListeHebel.map { it.id })
    }

    @Test fun survivesBackupAndOldStatesLoad() {
        val c = call()
        var a = Watchlisten.createNew(Account(), "Zwei")
        a = Watchlisten.addLeverageProduct(a, c, 1.0, now, 0)
        a = Watchlisten.addLeverageProduct(a, ko(), 1.0, now, 1)
        val b = (Backup.parse(Backup.export(a, Settings())) as Backup.Outcome.Ok).payload.account
        assertEquals(a.watchlisten, b.watchlisten)
        val alt = """{"app":"troetenrepublik","format":2,"account":{"cash":10.0,"watchlist":["SAP.DE"]}}"""
        val c0 = (Backup.parse(alt) as Backup.Outcome.Ok).payload.account
        assertTrue(c0.ersteListeHebel.isEmpty() && c0.hebelAlle.isEmpty())
    }

    @Test fun priceAndDailyChangeOfProduct() {
        val c = call()
        val q = quote(170.0, prev = 160.0)
        val r = Watchlisten.leverageQuote(c, mapOf("NVDA" to q), now, 0.03, "NVIDIA Call")!!
        assertEquals(Pricing.price(c, q.price, now, q.fx, 0.03), r.price, 1e-9)
        assertEquals(Pricing.price(c, q.prevClose, now, q.fx, 0.03), r.prevClose, 1e-9)
        assertTrue(r.changePct > 0)
        assertNull(Watchlisten.leverageQuote(c, emptyMap(), now, 0.03, "x"))
    }

    @Test fun knockOutRemainsAfterRecovery() {
        val k = ko()
        var a = Watchlisten.addLeverageProduct(Account(), k, 1.0, now)
        // underlying falls below the barrier
        val tief = quote(k.barrier * 0.85 * 0.9)
        a = Watchlisten.maintainLeverageProducts(a, mapOf("NVDA" to tief), now)
        val d = a.watchlisten[0].hebel.single()
        assertTrue(d.isKnockedOut)
        // recovery: the product stays knocked out, the price is the residual value
        val hoch = quote(200.0 * 0.85)
        assertSame(a, Watchlisten.maintainLeverageProducts(a, mapOf("NVDA" to hoch), now + 1000))
        val r = Watchlisten.leverageQuote(d, mapOf("NVDA" to hoch), now, 0.03, "x")!!
        assertEquals(maxOf(Pricing.KO_RESIDUAL, d.restwert), r.price, 1e-12)
        assertEquals(0.0, r.prevClose, 0.0)
    }

    @Test fun noKnockOutWithoutFreshPrice() {
        val k = ko()
        val a = Watchlisten.addLeverageProduct(Account(), k, 1.0, now)
        val alt = quote(k.barrier * 0.5, at = now - 3 * 86_400_000L)
        assertSame(a, Watchlisten.maintainLeverageProducts(a, mapOf("NVDA" to alt), now))
    }

    @Test fun splitAdjustsWatchedProducts() {
        val c = call()
        val a = Watchlisten.addLeverageProduct(Account(), c, 1.0, now)
        val s = Watchlisten.splitLeverageProducts(a, "NVDA", 10.0, now + 86_400_000L).watchlisten[0].hebel.single()
        assertEquals(c.strike / 10.0, s.strike, 1e-9)
        assertEquals(c.ratio / 10.0, s.ratio, 1e-9)
        // a split before observing does not apply, nor does another underlying
        assertSame(a, Watchlisten.splitLeverageProducts(a, "NVDA", 10.0, now - 1))
        assertSame(a, Watchlisten.splitLeverageProducts(a, "AAPL", 10.0, now + 86_400_000L))
    }

    @Test fun expiredWarrant() {
        val c = call()
        assertFalse(Watchlisten.isLeverageExpired(c, now))
        assertTrue(Watchlisten.isLeverageExpired(c, c.expiry + 1))
        assertFalse(Watchlisten.isLeverageExpired(ko(), c.expiry + 1))
    }

    @Test fun textsInBothLanguagesWithoutDash() {
        assertEquals(Hebel084Texte.keyOf(true), Hebel084Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in Hebel084Texte.keyOf(de)) {
            val t = Hebel084Texte.text(de, k, "3")
            assertTrue(t.isNotBlank())
            assertTrue(k, !t.contains('–') && !t.contains('—') && !t.contains(';') && !t.contains("{0}"))
        }
    }
}
