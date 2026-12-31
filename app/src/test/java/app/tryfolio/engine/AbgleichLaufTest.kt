package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.BackupHuelle
import app.tryfolio.data.Settings
import app.tryfolio.data.TresorLesen
import app.tryfolio.data.TresorSpeicher
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// 09.12.: sync via a folder with two devices that only see each other via DateiOrdner (as on the desktop):
// file names, password, only newer states, merging without duplicates, errors in the status.
class AbgleichLaufTest {
    private val t0 = 1_760_000_000_000L

    private class Tresor : TresorSpeicher {
        val werte = HashMap<String, String>()
        override val verfuegbar = true
        override fun readFrom(name: String): TresorLesen = werte[name]?.let { TresorLesen.Wert(it) } ?: TresorLesen.Leer
        override fun writeOut(name: String, wert: String?) { if (wert == null) werte.remove(name) else werte[name] = wert }
    }

    // A device with its own account in memory; merging via AbgleichKonto as in the real device
    private class Geraet(var konto: Account, var gesperrt0: Boolean = false) : AbgleichGeraet {
        var einarbeitungen = 0
        var konflikte = emptyList<String>()
        override val gesperrt get() = gesperrt0
        override suspend fun stateOf(geraetId: String, geraetName: String): Backup.Payload =
            Backup.buildBackup(konto, Settings(), companies = emptyMap(), geraetId = geraetId, geraetName = geraetName)
        override fun settingsHash(p: Backup.Payload) = p.settings.hashCode()
        override suspend fun mergeForeignPayload(fremd: Backup.Payload, einstellungen: Boolean, erstmals: Boolean): Einarbeitung {
            einarbeitungen++
            val neu = AbgleichKonto.reconcile(konto, fremd.account) ?: run { konflikte = listOf("Hauptdepot"); return Einarbeitung(0, konflikte) }
            val geaendert = if (neu != konto) 1 else 0
            konto = neu
            return Einarbeitung(geaendert, emptyList())
        }
    }

    private fun syncTempFolder() = File.createTempFile("abgleich0912", "").also { it.delete(); it.mkdirs() }

    private fun runOnce(g: Geraet, ordner: File, tresor: Tresor = Tresor(), name: String = "Test"): AbgleichLauf {
        val l = AbgleichLauf(g, SichereDatei(File(syncTempFolder(), "abgleich.json")), tresor, { v -> DateiOrdner(File(v)) }, { System.currentTimeMillis() })
        assertTrue(runBlocking { l.setUp(ordner.absolutePath, ordner.name, "gemeinsam-pw", name) })
        return l
    }

    private fun purchaseOf(a: Account, s: String, q: Double, p: Double, zeit: Long) = Trading.buy(a, s, s, s, q, p, null, zeit).account

    @Test fun deviceFileNames() {
        assertEquals("tryfolio-sync-ab12cd34ef.tfsync", AbgleichLauf.fileNameFor("ab12cd34ef"))
        assertEquals("ab12cd34ef", AbgleichLauf.deviceIdFrom("tryfolio-sync-ab12cd34ef.tfsync"))
        // Only these names belong to it
        assertNull(AbgleichLauf.deviceIdFrom("tryfolio-sync-ab12cd34ef.tfsync.neu"))
        assertNull(AbgleichLauf.deviceIdFrom("tryfolio-depot-2026-12-09.json"))
        assertNull(AbgleichLauf.deviceIdFrom("tryfolio-sync-AB.tfsync"))
        assertNull(AbgleichLauf.deviceIdFrom("tryfolio-sync-ab12cd34ef.json"))
        assertNull(AbgleichLauf.deviceIdFrom("tryfolio-sync-../x.tfsync"))
        assertEquals(10, AbgleichLauf.newDeviceId().length)
    }

    @Test fun twoDevicesSyncViaFolder() = runBlocking {
        val ordner = syncTempFolder()
        val basis = Trading.fresh(now = t0)
        val a0 = purchaseOf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        val a = Geraet(a0)
        val b = Geraet(purchaseOf(basis, "MSFT", 2.0, 200.0, t0 + 2000))
        val la = runOnce(a, ordner, name = "Handy")
        val lb = runOnce(b, ordner, name = "Desktop")
        // Both devices share an opening balance: only then does the sync connect them. Here both build on the same state.
        la.reconcile()
        lb.reconcile()
        la.reconcile()
        val dateien = ordner.list()!!.sorted()
        assertEquals(2, dateien.size)
        assertTrue(dateien.all { AbgleichLauf.deviceIdFrom(it) != null })
        for (g in listOf(a, b)) {
            assertEquals(1, g.konto.positions.count { it.symbol == "AAPL" })
            assertEquals(1, g.konto.positions.count { it.symbol == "MSFT" })
            assertEquals(1, g.konto.transactions.count { it.tag == "OPENING" })
            assertEquals(purchaseOf(a0, "MSFT", 2.0, 200.0, t0 + 2000).cash, g.konto.cash, 1e-6)
        }
        assertNull(la.stand.value.fehler)
        assertEquals("Desktop", la.stand.value.letztesGeraet)
        assertEquals(1, la.stand.value.andere)
        assertTrue(la.stand.value.letzter > 0)
        // The file contains neither names nor numbers in plaintext
        val text = File(ordner, dateien.first()).readText()
        assertFalse(text.contains("AAPL") || text.contains("Handy") || text.contains("gemeinsam-pw"))
        assertTrue(BackupHuelle.isEncryptedText(text))
    }

    @Test fun onlyNewerStatesAreMerged() = runBlocking {
        val ordner = syncTempFolder()
        val basis = Trading.fresh(now = t0)
        val a = Geraet(purchaseOf(basis, "AAPL", 3.0, 100.0, t0 + 1000))
        val b = Geraet(basis)
        val la = runOnce(a, ordner)
        val lb = runOnce(b, ordner)
        la.reconcile()
        lb.reconcile()
        assertEquals(1, b.einarbeitungen)
        lb.reconcile()
        lb.reconcile()
        // A's file is unchanged: B does not merge it again
        assertEquals(1, b.einarbeitungen)
        // A buys more and writes: now it gets processed again
        a.konto = purchaseOf(a.konto, "MSFT", 1.0, 200.0, t0 + 9000)
        Thread.sleep(5)
        la.writeOut()
        lb.reconcile()
        assertEquals(2, b.einarbeitungen)
        assertEquals(1.0, b.konto.positions.first { it.symbol == "MSFT" }.qty, 1e-9)
    }

    @Test fun unchangedStateCreatesNoNewFile() = runBlocking {
        val ordner = syncTempFolder()
        val a = Geraet(Trading.fresh(now = t0))
        val la = runOnce(a, ordner)
        la.writeOut()
        val datei = ordner.listFiles()!!.single()
        val erst = datei.readText()
        Thread.sleep(5)
        la.writeOut()
        assertEquals(erst, datei.readText())
        // If the file is missing, it is written anew
        datei.delete()
        la.writeOut()
        assertEquals(1, ordner.listFiles()!!.size)
    }

    @Test fun wrongPasswordIsReportedInStatus() = runBlocking {
        val ordner = syncTempFolder()
        val a = Geraet(Trading.fresh(now = t0))
        val b = Geraet(Trading.fresh(now = t0))
        runOnce(a, ordner).reconcile()
        val lb = AbgleichLauf(b, SichereDatei(File(syncTempFolder(), "abgleich.json")), Tresor(), { v -> DateiOrdner(File(v)) })
        assertTrue(lb.setUp(ordner.absolutePath, "x", "anderes-pw-1", "B"))
        lb.reconcile()
        assertEquals(AbgleichFehler.Art.PASSWORT, lb.stand.value.fehler?.art)
        assertEquals(0, b.einarbeitungen)
        // Writing alone does not clear the message
        lb.writeOut()
        assertEquals(AbgleichFehler.Art.PASSWORT, lb.stand.value.fehler?.art)
    }

    @Test fun conflictWithoutCommonBookingIsReportedAndNotBooked() = runBlocking {
        val ordner = syncTempFolder()
        val a = Geraet(purchaseOf(Trading.fresh(now = t0), "AAPL", 3.0, 100.0, t0 + 1000))
        val b = Geraet(purchaseOf(Trading.fresh(now = t0 + 5), "MSFT", 2.0, 200.0, t0 + 2000))
        val vorher = b.konto
        runOnce(a, ordner).reconcile()
        val lb = runOnce(b, ordner)
        lb.reconcile()
        assertEquals(AbgleichFehler.Art.KONFLIKT, lb.stand.value.fehler?.art)
        assertEquals(vorher, b.konto)
    }

    @Test fun halfFileIsNoteNotPortfolioError() = runBlocking {
        val ordner = syncTempFolder()
        val b = Geraet(Trading.fresh(now = t0))
        File(ordner, "tryfolio-sync-ab12cd34ef.tfsync").writeText("{\"app\":\"tryfolio\",\"huelle\":\"tryfolio-verschluesselt\",\"version\":1,\"salz\":\"AAAA")
        val lb = runOnce(b, ordner)
        val vorher = b.konto
        lb.reconcile()
        assertEquals(AbgleichFehler.Art.UNVOLLSTAENDIG, lb.stand.value.fehler?.art)
        assertEquals(vorher, b.konto)
        // The own file is written anyway
        assertEquals(2, ordner.list()!!.size)
    }

    @Test fun lockedAppReadsAndWritesNothing() = runBlocking {
        val ordner = syncTempFolder()
        val a = Geraet(Trading.fresh(now = t0), gesperrt0 = true)
        val la = runOnce(a, ordner)
        la.reconcile()
        assertEquals(AbgleichFehler.Art.GESPERRT, la.stand.value.fehler?.art)
        assertEquals(0, ordner.list()!!.size)
    }

    @Test fun passwordLivesOnlyInVaultAndStoppingCleansUp() = runBlocking {
        val ordner = syncTempFolder()
        val tresor = Tresor()
        val konfig = File(syncTempFolder(), "abgleich.json")
        val l = AbgleichLauf(Geraet(Trading.fresh(now = t0)), SichereDatei(konfig), tresor, { v -> DateiOrdner(File(v)) })
        assertFalse(l.setUp(ordner.absolutePath, "x", "kurz", "A"))
        assertFalse(l.eingerichtet)
        assertTrue(l.setUp(ordner.absolutePath, "x", "langes-pw-1", "A"))
        assertEquals("langes-pw-1", tresor.werte[AbgleichLauf.TRESOR_NAME])
        assertFalse(konfig.readText().contains("langes-pw-1"))
        l.endIt()
        assertNull(tresor.werte[AbgleichLauf.TRESOR_NAME])
        assertFalse(l.eingerichtet)
        // The device's identifier stays
        assertNotNull(l.geraetKennung.takeIf { it.isNotBlank() })
    }

    @Test fun missingFolderIsReported() = runBlocking {
        val g = Geraet(Trading.fresh(now = t0))
        val l = AbgleichLauf(g, SichereDatei(File(syncTempFolder(), "abgleich.json")), Tresor(), { null })
        assertTrue(l.setUp("/gibt/es/nicht", "x", "langes-pw-1", "A"))
        l.reconcile()
        assertEquals(AbgleichFehler.Art.ORDNER, l.stand.value.fehler?.art)
    }

    // Only for the visual check in the emulator: stores the file of a "Desktop" device with one buy (environment variable G1_AUSGABE)
    @Test fun fileForEmulator() = runBlocking {
        val ziel = System.getenv("G1_AUSGABE")?.takeIf { it.isNotBlank() } ?: return@runBlocking
        val ordner = File(ziel).also { it.mkdirs() }
        val basis = Trading.fresh(now = t0)
        val g = Geraet(purchaseOf(basis, "MSFT", 2.0, 200.0, t0 + 2000))
        runOnce(g, ordner, name = "Desktop-Test").writeOut()
    }
}
