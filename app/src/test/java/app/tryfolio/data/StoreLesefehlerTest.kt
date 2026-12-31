package app.tryfolio.data

import app.tryfolio.engine.Trading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Damaged or briefly unreadable files in the data folder must not cost a portfolio.
class StoreLesefehlerTest {
    private val ordner = Files.createTempDirectory("lesefehler").toFile()
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun endOf() { bereich.cancel(); ordner.deleteRecursively() }

    private fun store() = Store(ordner, bereich)
    private val konto get() = File(ordner, "account.json")

    // A folder in place of the file: it exists, reading throws
    private fun makeUnreadable(): () -> Unit {
        val weg = File(ordner, "weg.json")
        assertTrue(konto.renameTo(weg) && konto.mkdir())
        return { assertTrue(konto.delete() && weg.renameTo(konto)) }
    }

    @Test fun brieflyUnreadableMainPortfolioIsNeverOverwritten() = runBlocking {
        store().apply { update { Trading.fresh(capital = 12345.0) }; backUp() }
        val freigeben = makeUnreadable()
        val s = store()
        assertEquals("LOAD_BLOCKED", s.error.value)
        assertTrue(s.gesperrt.value)
        assertFalse(s.schluesselVerloren)
        s.update { it.copy(cash = 1.0) }
        s.backUp()
        freigeben()
        // As soon as the file is readable again, the old account is there
        withTimeout(10_000L) { s.gesperrt.first { !it } }
        assertEquals(12345.0, s.account.value.cash, 0.0)
        assertNull(s.error.value)
        s.update { it.copy(cash = 12000.0) }
        s.backUp()
        assertEquals(12000.0, store().account.value.cash, 0.0)
    }

    @Test fun importWithUnreadableFileKeepsOldOne() = runBlocking {
        store().apply { update { Trading.fresh(capital = 12345.0) }; backUp() }
        makeUnreadable()
        val s = store()
        s.replace(Trading.fresh(capital = 777.0))
        s.backUp()
        assertEquals(777.0, store().account.value.cash, 0.0)
        assertTrue(ordner.list()!!.any { it.startsWith("account.unlesbar-") })
    }

    @Test fun damagedAccountIsReportedAndKeptAsCopy() = runBlocking {
        konto.writeText("{kaputt")
        val s = store()
        s.backUp()
        // The notification survives the next save
        assertEquals("LOAD_FAILED", s.error.value)
        assertEquals("{kaputt", ordner.listFiles()!!.first { it.name.startsWith("account.unlesbar-") }.readText())
    }

    @Test fun damagedDirectoryLosesNoExtraPortfolios() = runBlocking {
        store().apply { backUp(); assertTrue(createPortfolio("Zweit", 777.0) != null); backUp() }
        val verzeichnis = File(ordner, "depots.json")
        verzeichnis.writeText(verzeichnis.readText().take(20))
        val s = store()
        assertEquals(listOf("haupt", "zweit"), s.depotVerzeichnis.value.eintraege.map { it.id })
        assertTrue(s.switchPortfolio("zweit"))
        assertEquals(777.0, s.account.value.cash, 0.0)
        assertTrue(ordner.list()!!.any { it.startsWith("depots.unlesbar-") })
    }

    @Test fun damagedLockAppliesFromCopy() = runBlocking {
        val k = ByteArray(32) { 1 }
        store().apply { update { Trading.fresh(capital = 999.0) }; sperre.setTo("1234", Sperre.PIN, k); assertTrue(protect(k)) }
        File(ordner, "sperre.json").writeText("{")
        val s = store()
        assertTrue(s.sperre.aktiv)
        assertFalse(s.schluesselVerloren)
        assertTrue(s.unlockApp(s.sperre.openResource("1234")!!))
        assertEquals(999.0, s.account.value.cash, 0.0)
    }

    @Test fun afterPinChangeCopyAcceptsOnlyNewPin() {
        val s = Sperre(ordner)
        val k = ByteArray(32) { 1 }
        s.setTo("1234", Sperre.PIN, k)
        s.setTo("5678", Sperre.PIN, k)
        File(ordner, "sperre.json").writeText("{")
        val neu = Sperre(ordner)
        assertNull(neu.openResource("1234"))
        assertTrue(neu.openResource("5678") != null)
        neu.removeEntry()
        assertFalse(Sperre(ordner).aktiv)
    }

    @Test fun withoutLockAndCopyFreshStartRemains() = runBlocking {
        val k = ByteArray(32) { 1 }
        store().apply { sperre.setTo("1234", Sperre.PIN, k); assertTrue(protect(k)) }
        File(ordner, "sperre.json").writeText("{")
        File(ordner, "sperre.kopie.json").delete()
        val s = store()
        assertTrue(s.schluesselVerloren)
        s.discardStore()
        assertFalse(s.schluesselVerloren)
        assertFalse(s.gesperrt.value)
    }
}
