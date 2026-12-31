package app.tryfolio.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// App lock: save the portfolio encrypted, read it again only with the correct PIN.
class SperreTest {
    private fun folderOf() = File.createTempFile("sperre", "").also { it.delete(); it.mkdirs() }

    @Test fun saveEncryptedAndUnlock() = runBlocking {
        val dir = folderOf()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, scope)
        store.replace(Account(cash = 1234.5, ersteListe = listOf("SAP.DE", "AAPL")))
        delay(200)
        val k = app.tryfolio.plattform.Krypto.randomValue(32)
        store.sperre.setTo("482913", Sperre.PIN, k)
        store.protect(k)
        // Nothing is left in plaintext on disk
        val roh = File(dir, "account.json").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(roh.contains("SAP.DE"))
        assertFalse(roh.contains("1234.5"))
        scope.cancel()

        // New start: locked, empty account, nothing is written
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val neu = Store(dir, scope2)
        assertTrue(neu.gesperrt.value)
        assertTrue(neu.sperre.aktiv)
        assertEquals(Sperre.PIN, neu.sperre.art)
        assertTrue(neu.account.value.watchlist.isEmpty())
        neu.update { it.copy(cash = 1.0) }
        delay(100)
        assertEquals(roh, File(dir, "account.json").readBytes().toString(Charsets.ISO_8859_1))

        assertNull(neu.sperre.openResource("000000"))
        val dek = neu.sperre.openResource("482913")
        assertNotNull(dek)
        assertTrue(neu.unlockApp(dek!!))
        assertFalse(neu.gesperrt.value)
        assertEquals(1234.5, neu.account.value.cash, 1e-9)
        assertEquals(listOf("SAP.DE", "AAPL"), neu.account.value.watchlist)

        // Change PIN: the same data key, wrapped anew
        neu.sperre.setTo("Langes Passwort 1", Sperre.PASSWORT, dek)
        assertNull(neu.sperre.openResource("482913"))
        assertTrue(neu.sperre.openResource("Langes Passwort 1")!!.contentEquals(dek))

        // Switch off: first write plaintext, then delete the lock
        neu.removeProtection()
        neu.sperre.removeEntry()
        assertTrue(File(dir, "account.json").readText().contains("SAP.DE"))
        assertFalse(File(dir, "sperre.json").exists())
        scope2.cancel()
        dir.deleteRecursively()
        Unit
    }

    @Test fun forgottenPinStartsOver() = runBlocking {
        val dir = folderOf()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store(dir, scope)
        store.replace(Account(cash = 99.0))
        val k = app.tryfolio.plattform.Krypto.randomValue(32)
        store.sperre.setTo("1111", Sperre.PIN, k)
        store.protect(k)
        val neu = Store(dir, scope)
        assertTrue(neu.gesperrt.value)
        neu.discardStore()
        neu.sperre.removeEntry()
        assertFalse(neu.gesperrt.value)
        assertFalse(neu.sperre.aktiv)
        assertTrue(File(dir, "account.json").readText().startsWith("{"))
        scope.cancel()
        dir.deleteRecursively()
        Unit
    }
}
