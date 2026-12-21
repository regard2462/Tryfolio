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

// Beschaedigte oder kurz nicht lesbare Dateien im Datenordner duerfen kein Depot kosten.
class StoreLesefehlerTest {
    private val ordner = Files.createTempDirectory("lesefehler").toFile()
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun ende() { bereich.cancel(); ordner.deleteRecursively() }

    private fun store() = Store(ordner, bereich)
    private val konto get() = File(ordner, "account.json")

    // Ein Ordner an der Stelle der Datei: sie existiert, das Lesen wirft
    private fun unlesbarMachen(): () -> Unit {
        val weg = File(ordner, "weg.json")
        assertTrue(konto.renameTo(weg) && konto.mkdir())
        return { assertTrue(konto.delete() && weg.renameTo(konto)) }
    }

    @Test fun kurzNichtLesbaresHauptdepotWirdNieUeberschrieben() = runBlocking {
        store().apply { update { Trading.fresh(capital = 12345.0) }; sichern() }
        val freigeben = unlesbarMachen()
        val s = store()
        assertEquals("LOAD_BLOCKED", s.error.value)
        assertTrue(s.gesperrt.value)
        assertFalse(s.schluesselVerloren)
        s.update { it.copy(cash = 1.0) }
        s.sichern()
        freigeben()
        // Sobald die Datei wieder lesbar ist, ist das alte Konto da
        withTimeout(10_000L) { s.gesperrt.first { !it } }
        assertEquals(12345.0, s.account.value.cash, 0.0)
        assertNull(s.error.value)
        s.update { it.copy(cash = 12000.0) }
        s.sichern()
        assertEquals(12000.0, store().account.value.cash, 0.0)
    }

    @Test fun importBeiNichtLesbarerDateiBehaeltDieAlte() = runBlocking {
        store().apply { update { Trading.fresh(capital = 12345.0) }; sichern() }
        unlesbarMachen()
        val s = store()
        s.replace(Trading.fresh(capital = 777.0))
        s.sichern()
        assertEquals(777.0, store().account.value.cash, 0.0)
        assertTrue(ordner.list()!!.any { it.startsWith("account.unlesbar-") })
    }

    @Test fun beschaedigtesKontoMeldetSichUndBleibtAlsKopie() = runBlocking {
        konto.writeText("{kaputt")
        val s = store()
        s.sichern()
        // Die Meldung ueberdauert das naechste Speichern
        assertEquals("LOAD_FAILED", s.error.value)
        assertEquals("{kaputt", ordner.listFiles()!!.first { it.name.startsWith("account.unlesbar-") }.readText())
    }

    @Test fun beschaedigtesVerzeichnisVerliertKeineZweitdepots() = runBlocking {
        store().apply { sichern(); assertTrue(depotAnlegen("Zweit", 777.0) != null); sichern() }
        val verzeichnis = File(ordner, "depots.json")
        verzeichnis.writeText(verzeichnis.readText().take(20))
        val s = store()
        assertEquals(listOf("haupt", "zweit"), s.depotVerzeichnis.value.eintraege.map { it.id })
        assertTrue(s.depotWechseln("zweit"))
        assertEquals(777.0, s.account.value.cash, 0.0)
        assertTrue(ordner.list()!!.any { it.startsWith("depots.unlesbar-") })
    }

    @Test fun beschaedigteSperreGiltAusDerKopie() = runBlocking {
        val k = ByteArray(32) { 1 }
        store().apply { update { Trading.fresh(capital = 999.0) }; sperre.setzen("1234", Sperre.PIN, k); assertTrue(schuetzen(k)) }
        File(ordner, "sperre.json").writeText("{")
        val s = store()
        assertTrue(s.sperre.aktiv)
        assertFalse(s.schluesselVerloren)
        assertTrue(s.entsperren(s.sperre.oeffnen("1234")!!))
        assertEquals(999.0, s.account.value.cash, 0.0)
    }

    @Test fun nachGeaenderterPinGiltAuchInDerKopieNurDieNeue() {
        val s = Sperre(ordner)
        val k = ByteArray(32) { 1 }
        s.setzen("1234", Sperre.PIN, k)
        s.setzen("5678", Sperre.PIN, k)
        File(ordner, "sperre.json").writeText("{")
        val neu = Sperre(ordner)
        assertNull(neu.oeffnen("1234"))
        assertTrue(neu.oeffnen("5678") != null)
        neu.entfernen()
        assertFalse(Sperre(ordner).aktiv)
    }

    @Test fun ohneSperreUndKopieBleibtDerNeubeginn() = runBlocking {
        val k = ByteArray(32) { 1 }
        store().apply { sperre.setzen("1234", Sperre.PIN, k); assertTrue(schuetzen(k)) }
        File(ordner, "sperre.json").writeText("{")
        File(ordner, "sperre.kopie.json").delete()
        val s = store()
        assertTrue(s.schluesselVerloren)
        s.verwerfen()
        assertFalse(s.schluesselVerloren)
        assertFalse(s.gesperrt.value)
    }
}
