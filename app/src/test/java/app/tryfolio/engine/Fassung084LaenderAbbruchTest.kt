package app.tryfolio.engine

import app.tryfolio.engine.Laender083.Gruppe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// B9 Befund 1: Die Struktur-Zeilen der Laenderseite (Boersenwert, Aktienhandel, Handelsoffenheit ...) erschienen nie. Ursache am
// Geraet belegt: Rollt der Abschnitt Wirtschaftsstruktur ins Bild und wieder hinaus, bricht der Abruf ab (LaunchedEffect endet). Der
// Abbruch wurde als Fehlschlag gezaehlt und sperrte die Reihe eine Stunde (weltbankFehlerAm), jeder neue Aufbau lieferte "kein Stand".
// Die Schulden-Gruppe stand weit oben im Blatt und wurde nie abgebrochen.
class Fassung084LaenderAbbruchTest {
    private val jetzt = 1_795_000_000_000L

    // gekuerzte, echte Antwort der Weltbank-API fuer NE.TRD.GNFS.ZS (Abruf vom 24.11.2026, mrnev=1)
    private fun antwort(): String =
        checkNotNull(javaClass.getResourceAsStream("/laender083/NE.TRD.GNFS.ZS.json")) { "Fixture fehlt" }.readBytes().toString(Charsets.UTF_8)

    @Test
    fun abbruchSperrtDieReiheNicht() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        val gestartet = CompletableDeferred<Unit>()
        val job: Job = launchHolen(fehlerAm, gestartet) { CompletableDeferred<String?>().await() }
        gestartet.await()
        job.cancelAndJoin()
        assertTrue("ein Abbruch ist kein Fehlschlag: $fehlerAm", fehlerAm.isEmpty())
        // naechster Aufbau des Abschnitts holt wieder und bekommt Zeilen
        val r = Weltbank.frisch("NE.TRD.GNFS.ZS", jetzt, fehlerAm, holen = { antwort() }, lesen = { Weltbank.lesen("NE.TRD.GNFS.ZS", it, jetzt) })
        assertNotNull(r)
        val z = Laender083.zeilen(Gruppe.STRUKTUR, "USA", mapOf("NE.TRD.GNFS.ZS" to r), 2026)
        assertEquals(1, z.size)
        assertEquals(Laender083.Kennzahl.HANDELSOFFENHEIT, z.single().kennzahl)
    }

    @Test
    fun abbruchWirdWeitergereicht() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        try {
            Weltbank.frisch("X", jetzt, fehlerAm, holen = { throw CancellationException("weg") }, lesen = { null })
            fail("Abbruch muss nach oben gehen")
        } catch (e: CancellationException) {
            assertTrue(fehlerAm.isEmpty())
        }
    }

    @Test
    fun ohneAntwortOderOhneLesbarenInhaltGiltAlsFehlschlag() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        assertNull(Weltbank.frisch("A", jetzt, fehlerAm, holen = { null }, lesen = { Weltbank.lesen("A", it, jetzt) }))
        assertNull(Weltbank.frisch("B", jetzt, fehlerAm, holen = { throw java.io.IOException("netz") }, lesen = { null }))
        assertNull(Weltbank.frisch("C", jetzt, fehlerAm, holen = { "kein json" }, lesen = { Weltbank.lesen("C", it, jetzt) }))
        assertEquals(setOf("A", "B", "C"), fehlerAm.keys)
        assertTrue(fehlerAm.values.all { it == jetzt })
    }

    private fun kotlinx.coroutines.CoroutineScope.launchHolen(
        fehlerAm: MutableMap<String, Long>, gestartet: CompletableDeferred<Unit>, holen: suspend () -> String?,
    ): Job = async {
        Weltbank.frisch("NE.TRD.GNFS.ZS", jetzt, fehlerAm, holen = { gestartet.complete(Unit); holen() }, lesen = { Weltbank.lesen("NE.TRD.GNFS.ZS", it, jetzt) })
        yield()
    }
}
