package app.tryfolio.data

import app.tryfolio.engine.Trading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

// [30.11.] Savings plans of the non-active portfolios run in the background exactly once, an unreadable portfolio stays untouched and is reported.
class Fassung3011DepotTest {
    private fun folderOf() = File.createTempFile("depot3011", "").also { it.delete(); it.mkdirs() }
    private fun at(date: String, hour: Int = 12): Long = LocalDate.parse(date).atTime(hour, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()

    @Test fun savingsPlanOfInactivePortfolioRunsOnce() = runBlocking {
        val dir = folderOf()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, sc)
        store.replace(Account(cash = 1000.0))
        delay(150)
        val zweit = store.createPortfolio("Zweit", 5000.0, wechseln = false)!!
        val plan = SavingsPlan("p", "SAP.DE", "SAP", 100.0, 2, lastRun = at("2026-01-02", 9), createdAt = at("2026-01-01"))
        val jetzt = at("2026-04-20")
        assertTrue(store.putPortfolio(zweit.id, "Zweit", Account(cash = 5000.0, plans = listOf(plan))))
        val q = mapOf("SAP.DE" to Quote("SAP.DE", price = 100.0, prevClose = 100.0, updatedAt = jetzt))
        val symbole = store.updateOtherPortfolios { Trading.runPlans(it, q, jetzt) }
        assertEquals(setOf("SAP.DE"), symbole)
        fun secondTestAccount() = store.allAccounts().first { it.first.id == zweit.id }.second
        assertEquals(1, secondTestAccount().plans.single().executions)
        assertEquals(1, secondTestAccount().positions.size)
        // A second run buys nothing more: the date is done
        store.updateOtherPortfolios { Trading.runPlans(it, q, jetzt + 60_000L) }
        assertEquals(1, secondTestAccount().plans.single().executions)
        // The active portfolio stays untouched
        assertEquals(1000.0, store.account.value.cash, 1e-9)
        sc.cancel()
    }

    @Test fun depositOfInactivePortfolioRunsBeforeSavingsPlan() = runBlocking {
        val dir = folderOf()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, sc)
        store.replace(Account(cash = 1000.0))
        delay(150)
        val zweit = store.createPortfolio("Zweit", 0.0, wechseln = false)!!
        val plan = SavingsPlan("p", "SAP.DE", "SAP", 100.0, 2, lastRun = at("2026-03-02", 9), createdAt = at("2026-01-01"))
        val einzahl = app.tryfolio.engine.Einzahlplaene.createNew(500.0, 2, at("2026-03-05"))
        val jetzt = at("2026-04-20")
        assertTrue(store.putPortfolio(zweit.id, "Zweit", Account(cash = 0.0, plans = listOf(plan), einzahlplan = einzahl)))
        val q = mapOf("SAP.DE" to Quote("SAP.DE", price = 100.0, prevClose = 100.0, updatedAt = jetzt))
        store.updateOtherPortfolios { Trading.runBackgroundPlans(it, q, jetzt) }
        val k = store.allAccounts().first { it.first.id == zweit.id }.second
        assertEquals(1, k.einzahlplan!!.ausfuehrungen)
        assertEquals(500.0, k.deposited, 1e-9)
        assertEquals(1, k.plans.single().executions)
        assertEquals(1, k.positions.size)
        assertTrue(k.transactions.none { it.tag == "PLAN_FAILED" })
        // The tick on the same day books neither a second deposit nor a second buy
        store.updateOtherPortfolios { Trading.runBackgroundPlans(it, q, jetzt + 60_000L) }
        val k2 = store.allAccounts().first { it.first.id == zweit.id }.second
        assertEquals(1, k2.einzahlplan!!.ausfuehrungen)
        assertEquals(1, k2.plans.single().executions)
        sc.cancel()
    }

    @Test fun unfundedPlanInInactivePortfolioBooksOneFailurePerDate() = runBlocking {
        val dir = folderOf()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, sc)
        store.replace(Account(cash = 1000.0))
        delay(150)
        val zweit = store.createPortfolio("Zweit", 0.0, wechseln = false)!!
        val plan = SavingsPlan("p", "SAP.DE", "SAP", 100.0, 2, lastRun = at("2026-03-02", 9), createdAt = at("2026-01-01"))
        assertTrue(store.putPortfolio(zweit.id, "Zweit", Account(cash = 0.0, plans = listOf(plan))))
        fun quote(t: Long) = mapOf("SAP.DE" to Quote("SAP.DE", price = 100.0, prevClose = 100.0, updatedAt = t))
        fun failedExecutions() = store.allAccounts().first { it.first.id == zweit.id }.second.transactions.count { it.tag == "PLAN_FAILED" }
        for (tag in listOf("2026-04-20", "2026-04-21", "2026-04-22")) {
            val t = at(tag)
            store.updateOtherPortfolios { Trading.runBackgroundPlans(it, quote(t), t) }
        }
        assertEquals(1, failedExecutions())
        // If funds arrive, the plan runs and the failure is settled
        val t = at("2026-04-23")
        assertTrue(store.putPortfolio(zweit.id, "Zweit", store.allAccounts().first { it.first.id == zweit.id }.second.copy(cash = 300.0)))
        store.updateOtherPortfolios { Trading.runBackgroundPlans(it, quote(t), t) }
        val k = store.allAccounts().first { it.first.id == zweit.id }.second
        assertEquals(1, k.plans.single().executions)
        assertEquals(0L, k.plans.single().lastFailed)
        sc.cancel()
    }

    @Test fun unreadablePortfolioStaysUntouchedAndIsReported() = runBlocking {
        val dir = folderOf()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, sc)
        store.replace(Account(cash = 1000.0))
        delay(150)
        val zweit = store.createPortfolio("Zweit", 5000.0, wechseln = false)!!
        val datei = DepotVerwaltung085.portfolioFileFor(dir, zweit.id)
        datei.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val (konten, unlesbar) = store.allAccountsChecked()
        assertEquals(listOf("Zweit"), unlesbar)
        assertEquals(1, konten.size)
        val symbole = store.updateOtherPortfolios { it.copy(cash = 0.0) }
        assertTrue(symbole.isEmpty())
        assertEquals(listOf<Byte>(1, 2, 3, 4, 5), datei.readBytes().toList())
        sc.cancel()
    }
}
