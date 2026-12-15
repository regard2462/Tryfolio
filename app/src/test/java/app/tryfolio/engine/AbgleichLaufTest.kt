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

// 09.12.: Abgleich ueber einen Ordner mit zwei Geraeten, die sich nur ueber DateiOrdner sehen (wie auf dem Desktop):
// Dateinamen, Passwort, nur neuere Staende, Zusammenfuehren ohne Duplikate, Fehler im Status.
class AbgleichLaufTest {
    private val t0 = 1_760_000_000_000L

    private class Tresor : TresorSpeicher {
        val werte = HashMap<String, String>()
        override val verfuegbar = true
        override fun lesen(name: String): TresorLesen = werte[name]?.let { TresorLesen.Wert(it) } ?: TresorLesen.Leer
        override fun schreiben(name: String, wert: String?) { if (wert == null) werte.remove(name) else werte[name] = wert }
    }

    // Ein Geraet mit eigenem Konto im Speicher; Einarbeiten ueber AbgleichKonto wie im echten Geraet
    private class Geraet(var konto: Account, var gesperrt0: Boolean = false) : AbgleichGeraet {
        var einarbeitungen = 0
        var konflikte = emptyList<String>()
        override val gesperrt get() = gesperrt0
        override suspend fun stand(geraetId: String, geraetName: String): Backup.Payload =
            Backup.baue(konto, Settings(), companies = emptyMap(), geraetId = geraetId, geraetName = geraetName)
        override fun einstellungsKennzahl(p: Backup.Payload) = p.settings.hashCode()
        override suspend fun einarbeiten(fremd: Backup.Payload, einstellungen: Boolean, erstmals: Boolean): Einarbeitung {
            einarbeitungen++
            val neu = AbgleichKonto.abgleichen(konto, fremd.account) ?: run { konflikte = listOf("Hauptdepot"); return Einarbeitung(0, konflikte) }
            val geaendert = if (neu != konto) 1 else 0
            konto = neu
            return Einarbeitung(geaendert, emptyList())
        }
    }

    private fun tmp() = File.createTempFile("abgleich0912", "").also { it.delete(); it.mkdirs() }

    private fun lauf(g: Geraet, ordner: File, tresor: Tresor = Tresor(), name: String = "Test"): AbgleichLauf {
        val l = AbgleichLauf(g, SichereDatei(File(tmp(), "abgleich.json")), tresor, { v -> DateiOrdner(File(v)) }, { System.currentTimeMillis() })
        assertTrue(runBlocking { l.einrichten(ordner.absolutePath, ordner.name, "gemeinsam-pw", name) })
        return l
    }

    private fun kauf(a: Account, s: String, q: Double, p: Double, zeit: Long) = Trading.buy(a, s, s, s, q, p, null, zeit).account

    @Test fun dateinamenDerGeraete() {
        assertEquals("tryfolio-sync-ab12cd34ef.tfsync", AbgleichLauf.dateiname("ab12cd34ef"))
        assertEquals("ab12cd34ef", AbgleichLauf.geraetIdVon("tryfolio-sync-ab12cd34ef.tfsync"))
        // Nur diese Namen gehoeren dazu
        assertNull(AbgleichLauf.geraetIdVon("tryfolio-sync-ab12cd34ef.tfsync.neu"))
        assertNull(AbgleichLauf.geraetIdVon("tryfolio-depot-2026-12-09.json"))
        assertNull(AbgleichLauf.geraetIdVon("tryfolio-sync-AB.tfsync"))
        assertNull(AbgleichLauf.geraetIdVon("tryfolio-sync-ab12cd34ef.json"))
        assertNull(AbgleichLauf.geraetIdVon("tryfolio-sync-../x.tfsync"))
        assertEquals(10, AbgleichLauf.neueKennung().length)
    }

    @Test fun zweiGeraeteGleichenUeberDenOrdnerAb() = runBlocking {
        val ordner = tmp()
        val basis = Trading.fresh(now = t0)
        val a0 = kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        val a = Geraet(a0)
        val b = Geraet(kauf(basis, "MSFT", 2.0, 200.0, t0 + 2000))
        val la = lauf(a, ordner, name = "Handy")
        val lb = lauf(b, ordner, name = "Desktop")
        // Beide Geraete teilen ein Eroeffnungsguthaben: nur dann verbindet der Abgleich sie. Hier bauen beide auf demselben Stand auf.
        la.abgleichen()
        lb.abgleichen()
        la.abgleichen()
        val dateien = ordner.list()!!.sorted()
        assertEquals(2, dateien.size)
        assertTrue(dateien.all { AbgleichLauf.geraetIdVon(it) != null })
        for (g in listOf(a, b)) {
            assertEquals(1, g.konto.positions.count { it.symbol == "AAPL" })
            assertEquals(1, g.konto.positions.count { it.symbol == "MSFT" })
            assertEquals(1, g.konto.transactions.count { it.tag == "OPENING" })
            assertEquals(kauf(a0, "MSFT", 2.0, 200.0, t0 + 2000).cash, g.konto.cash, 1e-6)
        }
        assertNull(la.stand.value.fehler)
        assertEquals("Desktop", la.stand.value.letztesGeraet)
        assertEquals(1, la.stand.value.andere)
        assertTrue(la.stand.value.letzter > 0)
        // Die Datei enthaelt weder Namen noch Zahlen im Klartext
        val text = File(ordner, dateien.first()).readText()
        assertFalse(text.contains("AAPL") || text.contains("Handy") || text.contains("gemeinsam-pw"))
        assertTrue(BackupHuelle.istVerschluesselt(text))
    }

    @Test fun nurNeuereStaendeWerdenEingearbeitet() = runBlocking {
        val ordner = tmp()
        val basis = Trading.fresh(now = t0)
        val a = Geraet(kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000))
        val b = Geraet(basis)
        val la = lauf(a, ordner)
        val lb = lauf(b, ordner)
        la.abgleichen()
        lb.abgleichen()
        assertEquals(1, b.einarbeitungen)
        lb.abgleichen()
        lb.abgleichen()
        // Die Datei von A ist unveraendert: B arbeitet sie nicht noch einmal ein
        assertEquals(1, b.einarbeitungen)
        // A kauft dazu und schreibt: jetzt kommt sie wieder dran
        a.konto = kauf(a.konto, "MSFT", 1.0, 200.0, t0 + 9000)
        Thread.sleep(5)
        la.schreiben()
        lb.abgleichen()
        assertEquals(2, b.einarbeitungen)
        assertEquals(1.0, b.konto.positions.first { it.symbol == "MSFT" }.qty, 1e-9)
    }

    @Test fun unveraenderterStandErzeugtKeineNeueDatei() = runBlocking {
        val ordner = tmp()
        val a = Geraet(Trading.fresh(now = t0))
        val la = lauf(a, ordner)
        la.schreiben()
        val datei = ordner.listFiles()!!.single()
        val erst = datei.readText()
        Thread.sleep(5)
        la.schreiben()
        assertEquals(erst, datei.readText())
        // Fehlt die Datei, wird sie neu geschrieben
        datei.delete()
        la.schreiben()
        assertEquals(1, ordner.listFiles()!!.size)
    }

    @Test fun falschesPasswortWirdImStatusGemeldet() = runBlocking {
        val ordner = tmp()
        val a = Geraet(Trading.fresh(now = t0))
        val b = Geraet(Trading.fresh(now = t0))
        lauf(a, ordner).abgleichen()
        val lb = AbgleichLauf(b, SichereDatei(File(tmp(), "abgleich.json")), Tresor(), { v -> DateiOrdner(File(v)) })
        assertTrue(lb.einrichten(ordner.absolutePath, "x", "anderes-pw-1", "B"))
        lb.abgleichen()
        assertEquals(AbgleichFehler.Art.PASSWORT, lb.stand.value.fehler?.art)
        assertEquals(0, b.einarbeitungen)
        // Ein Schreiben allein loescht die Meldung nicht
        lb.schreiben()
        assertEquals(AbgleichFehler.Art.PASSWORT, lb.stand.value.fehler?.art)
    }

    @Test fun konfliktOhneGemeinsameBuchungWirdGemeldetUndNichtVerbucht() = runBlocking {
        val ordner = tmp()
        val a = Geraet(kauf(Trading.fresh(now = t0), "AAPL", 3.0, 100.0, t0 + 1000))
        val b = Geraet(kauf(Trading.fresh(now = t0 + 5), "MSFT", 2.0, 200.0, t0 + 2000))
        val vorher = b.konto
        lauf(a, ordner).abgleichen()
        val lb = lauf(b, ordner)
        lb.abgleichen()
        assertEquals(AbgleichFehler.Art.KONFLIKT, lb.stand.value.fehler?.art)
        assertEquals(vorher, b.konto)
    }

    @Test fun halbeDateiIstEinHinweisKeinFehlerAmDepot() = runBlocking {
        val ordner = tmp()
        val b = Geraet(Trading.fresh(now = t0))
        File(ordner, "tryfolio-sync-ab12cd34ef.tfsync").writeText("{\"app\":\"tryfolio\",\"huelle\":\"tryfolio-verschluesselt\",\"version\":1,\"salz\":\"AAAA")
        val lb = lauf(b, ordner)
        val vorher = b.konto
        lb.abgleichen()
        assertEquals(AbgleichFehler.Art.UNVOLLSTAENDIG, lb.stand.value.fehler?.art)
        assertEquals(vorher, b.konto)
        // Die eigene Datei wird trotzdem geschrieben
        assertEquals(2, ordner.list()!!.size)
    }

    @Test fun gesperrteAppLiestUndSchreibtNichts() = runBlocking {
        val ordner = tmp()
        val a = Geraet(Trading.fresh(now = t0), gesperrt0 = true)
        val la = lauf(a, ordner)
        la.abgleichen()
        assertEquals(AbgleichFehler.Art.GESPERRT, la.stand.value.fehler?.art)
        assertEquals(0, ordner.list()!!.size)
    }

    @Test fun passwortLiegtNurImTresorUndBeendenRaeumtAuf() = runBlocking {
        val ordner = tmp()
        val tresor = Tresor()
        val konfig = File(tmp(), "abgleich.json")
        val l = AbgleichLauf(Geraet(Trading.fresh(now = t0)), SichereDatei(konfig), tresor, { v -> DateiOrdner(File(v)) })
        assertFalse(l.einrichten(ordner.absolutePath, "x", "kurz", "A"))
        assertFalse(l.eingerichtet)
        assertTrue(l.einrichten(ordner.absolutePath, "x", "langes-pw-1", "A"))
        assertEquals("langes-pw-1", tresor.werte[AbgleichLauf.TRESOR_NAME])
        assertFalse(konfig.readText().contains("langes-pw-1"))
        l.beenden()
        assertNull(tresor.werte[AbgleichLauf.TRESOR_NAME])
        assertFalse(l.eingerichtet)
        // Die Kennung des Geraets bleibt
        assertNotNull(l.geraetKennung.takeIf { it.isNotBlank() })
    }

    @Test fun fehlenderOrdnerWirdGemeldet() = runBlocking {
        val g = Geraet(Trading.fresh(now = t0))
        val l = AbgleichLauf(g, SichereDatei(File(tmp(), "abgleich.json")), Tresor(), { null })
        assertTrue(l.einrichten("/gibt/es/nicht", "x", "langes-pw-1", "A"))
        l.abgleichen()
        assertEquals(AbgleichFehler.Art.ORDNER, l.stand.value.fehler?.art)
    }

    // Nur fuer die Sichtpruefung im Emulator: legt die Datei eines "Desktop"-Geraets mit einem Kauf ab (Umgebungsvariable G1_AUSGABE)
    @Test fun dateiFuerDenEmulator() = runBlocking {
        val ziel = System.getenv("G1_AUSGABE")?.takeIf { it.isNotBlank() } ?: return@runBlocking
        val ordner = File(ziel).also { it.mkdirs() }
        val basis = Trading.fresh(now = t0)
        val g = Geraet(kauf(basis, "MSFT", 2.0, 200.0, t0 + 2000))
        lauf(g, ordner, name = "Desktop-Test").schreiben()
    }
}
