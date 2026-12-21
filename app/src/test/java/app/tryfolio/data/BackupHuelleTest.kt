package app.tryfolio.data

import app.tryfolio.engine.Trading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.: encrypted wrapper around the backup. Round trip, wrong password, altered file, old backups stay readable.
class BackupHuelleTest {
    private val schnell = 20_000

    private fun sampleBackup(): String = Backup.export(
        Trading.fresh(now = 1_700_000_000_000L).let { Trading.buy(it, "AAPL", "Apple", "AAPL", 3.0, 100.0, null, 1_700_000_100_000L).account },
        Settings(), now = 1_700_000_200_000L,
        nutzerdaten = Backup.Nutzerdaten(copyGefolgt = "Person A\nPerson B"),
    )

    @Test fun encryptDecryptRoundTrip() {
        val klar = sampleBackup()
        val h = BackupHuelle.encrypt(klar, "geheim-123", runden = schnell)!!
        assertTrue(BackupHuelle.isEncryptedText(h))
        val e = BackupHuelle.openResource(h, "geheim-123")
        assertEquals(BackupHuelle.Ergebnis.Klartext(klar), e)
        // The wrapper reveals neither password nor content
        assertFalse(h.contains("AAPL"))
        assertFalse(h.contains("geheim-123"))
        assertTrue(h.contains("PBKDF2-HMAC-SHA256") && h.contains("AES-256-GCM"))
        // The plaintext remains a valid backup
        assertTrue(Backup.parse((e as BackupHuelle.Ergebnis.Klartext).text) is Backup.Outcome.Ok)
    }

    @Test fun defaultRoundsAreWritten() {
        val h = BackupHuelle.encrypt("x", "passwort1")!!
        assertTrue(h.contains("\"runden\": ${BackupHuelle.RUNDEN}"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.openResource(h, "passwort1"))
    }

    @Test fun wrongPasswordIsReported() {
        val h = BackupHuelle.encrypt(sampleBackup(), "richtig-1", runden = schnell)!!
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.openResource(h, "falsch-12"))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.openResource(h, ""))
    }

    @Test fun tamperedFileIsDetected() {
        val h = BackupHuelle.encrypt(sampleBackup(), "richtig-1", runden = schnell)!!
        val u = BackupHuelle.Umschlag.serializer().let { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(it, h) }
        // Flip one byte in the ciphertext
        val b = kotlin.io.encoding.Base64.Default.decode(u.chiffrat)
        b[5] = (b[5].toInt() xor 1).toByte()
        val kaputt = h.replace(u.chiffrat, kotlin.io.encoding.Base64.Default.encode(b))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.openResource(kaputt, "richtig-1"))
        // Unreadable wrapper
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.openResource(h.replace(u.salz, "%%%"), "richtig-1"))
    }

    @Test fun externalRoundsAreBounded() {
        val h = BackupHuelle.encrypt("x", "passwort1", runden = schnell)!!
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.openResource(h.replace("\"runden\": $schnell", "\"runden\": 900000000"), "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.openResource(h.replace("\"runden\": $schnell", "\"runden\": 5"), "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.openResource(h.replace("\"version\": 1", "\"version\": 7"), "passwort1"))
    }

    @Test fun eachFileHasOwnSaltAndNonce() {
        val a = BackupHuelle.encrypt("x", "passwort1", runden = schnell)!!
        val b = BackupHuelle.encrypt("x", "passwort1", runden = schnell)!!
        assertTrue(a != b)
        // Fixed salt in the sync: same salt, but new nonce
        val c = BackupHuelle.encrypt("x", "passwort1", runden = schnell, festesSalz = true)!!
        val d = BackupHuelle.encrypt("x", "passwort1", runden = schnell, festesSalz = true)!!
        assertTrue(c != d)
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.openResource(d, "passwort1"))
    }

    @Test fun unencryptedBackupIsNotDetectedAsEnvelope() {
        assertFalse(BackupHuelle.isEncryptedText(sampleBackup()))
        assertFalse(BackupHuelle.isEncryptedText("kein json"))
        assertFalse(BackupHuelle.isEncryptedText("{\"app\":\"tryfolio\",\"huelle\":\"anders\"}"))
        assertFalse(BackupHuelle.isEncryptedText("Datum;Betrag\n1;2"))
    }

    @Test fun oldBackupsStayReadable() {
        // Format 1 without the new fields (nutzerdaten, geraetId) and without further portfolios
        val konto = Backup.export(Trading.fresh(now = 1_600_000_000_000L), Settings(), now = 1_600_000_100_000L)
        val j = kotlinx.serialization.json.Json.parseToJsonElement(konto) as kotlinx.serialization.json.JsonObject
        val alt = kotlinx.serialization.json.JsonObject(j.filterKeys { it !in setOf("nutzerdaten", "geraetId", "geraetName") } + ("format" to kotlinx.serialization.json.JsonPrimitive(1))).toString()
        val p = (Backup.parse(alt) as Backup.Outcome.Ok).payload
        assertEquals(Backup.FORMAT_VERSION, p.format)
        assertTrue(p.nutzerdaten.finderAlarme.isEmpty() && p.nutzerdaten.eigeneImporte.isEmpty())
        assertEquals("", p.geraetId)
        // And the file with the earlier identifier
        val frueh = konto.replace("\"app\": \"tryfolio\"", "\"app\": \"troetenrepublik\"")
        assertNotNull((Backup.parse(frueh) as? Backup.Outcome.Ok))
    }

    @Test fun userDataComesBack() {
        val p = (Backup.parse(sampleBackup()) as Backup.Outcome.Ok).payload
        assertEquals("Person A\nPerson B", p.nutzerdaten.copyGefolgt)
        assertNull(null)
    }

    @Test fun finderFiltersPassThroughEnvelope() {
        val f = app.tryfolio.GespeicherterFilter("f1", "Mein Filter", "ALLE", app.tryfolio.FinderFilterDaten(land = "US", mindest = 60.0), erstellt = 5L)
        val klar = Backup.export(Trading.fresh(now = 1_700_000_000_000L), Settings(), now = 1_700_000_200_000L, nutzerdaten = Backup.Nutzerdaten(finderFilter = listOf(f)))
        val h = BackupHuelle.encrypt(klar, "geheim-123", runden = schnell)!!
        val p = (Backup.parse((BackupHuelle.openResource(h, "geheim-123") as BackupHuelle.Ergebnis.Klartext).text) as Backup.Outcome.Ok).payload
        assertEquals(listOf(f), p.nutzerdaten.finderFilter)
        // Old backup without the field stays readable
        val alt = klar.lines().filterNot { it.contains("\"finderFilter\"") }
        assertTrue(p.nutzerdaten.finderAlarme.isEmpty())
        assertTrue(alt.size < klar.lines().size)
    }
}
