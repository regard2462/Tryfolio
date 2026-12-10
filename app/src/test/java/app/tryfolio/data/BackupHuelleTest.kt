package app.tryfolio.data

import app.tryfolio.engine.Trading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.: verschluesselte Huelle um die Sicherung. Rund, falsches Passwort, veraenderte Datei, alte Sicherungen bleiben lesbar.
class BackupHuelleTest {
    private val schnell = 20_000

    private fun sicherung(): String = Backup.export(
        Trading.fresh(now = 1_700_000_000_000L).let { Trading.buy(it, "AAPL", "Apple", "AAPL", 3.0, 100.0, null, 1_700_000_100_000L).account },
        Settings(), now = 1_700_000_200_000L,
        nutzerdaten = Backup.Nutzerdaten(copyGefolgt = "Person A\nPerson B"),
    )

    @Test fun verUndEntschluesselnRund() {
        val klar = sicherung()
        val h = BackupHuelle.verschluesseln(klar, "geheim-123", runden = schnell)!!
        assertTrue(BackupHuelle.istVerschluesselt(h))
        val e = BackupHuelle.oeffnen(h, "geheim-123")
        assertEquals(BackupHuelle.Ergebnis.Klartext(klar), e)
        // Die Huelle verraet weder Passwort noch Inhalt
        assertFalse(h.contains("AAPL"))
        assertFalse(h.contains("geheim-123"))
        assertTrue(h.contains("PBKDF2-HMAC-SHA256") && h.contains("AES-256-GCM"))
        // Der Klartext bleibt eine gueltige Sicherung
        assertTrue(Backup.parse((e as BackupHuelle.Ergebnis.Klartext).text) is Backup.Outcome.Ok)
    }

    @Test fun vorgabeRundenWerdenGeschrieben() {
        val h = BackupHuelle.verschluesseln("x", "passwort1")!!
        assertTrue(h.contains("\"runden\": ${BackupHuelle.RUNDEN}"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(h, "passwort1"))
    }

    @Test fun falschesPasswortWirdGemeldet() {
        val h = BackupHuelle.verschluesseln(sicherung(), "richtig-1", runden = schnell)!!
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.oeffnen(h, "falsch-12"))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.oeffnen(h, ""))
    }

    @Test fun veraenderteDateiWirdErkannt() {
        val h = BackupHuelle.verschluesseln(sicherung(), "richtig-1", runden = schnell)!!
        val u = BackupHuelle.Umschlag.serializer().let { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(it, h) }
        // Ein Byte im Chiffrat kippen
        val b = kotlin.io.encoding.Base64.Default.decode(u.chiffrat)
        b[5] = (b[5].toInt() xor 1).toByte()
        val kaputt = h.replace(u.chiffrat, kotlin.io.encoding.Base64.Default.encode(b))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.oeffnen(kaputt, "richtig-1"))
        // Unlesbare Huelle
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.oeffnen(h.replace(u.salz, "%%%"), "richtig-1"))
    }

    @Test fun rundenVonAussenSindBegrenzt() {
        val h = BackupHuelle.verschluesseln("x", "passwort1", runden = schnell)!!
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.oeffnen(h.replace("\"runden\": $schnell", "\"runden\": 900000000"), "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.oeffnen(h.replace("\"runden\": $schnell", "\"runden\": 5"), "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.Beschaedigt, BackupHuelle.oeffnen(h.replace("\"version\": 1", "\"version\": 7"), "passwort1"))
    }

    @Test fun jeDateiEigenesSalzUndEigenerNonce() {
        val a = BackupHuelle.verschluesseln("x", "passwort1", runden = schnell)!!
        val b = BackupHuelle.verschluesseln("x", "passwort1", runden = schnell)!!
        assertTrue(a != b)
        // Festes Salz im Abgleich: gleiches Salz, aber neuer Nonce
        val c = BackupHuelle.verschluesseln("x", "passwort1", runden = schnell, festesSalz = true)!!
        val d = BackupHuelle.verschluesseln("x", "passwort1", runden = schnell, festesSalz = true)!!
        assertTrue(c != d)
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(d, "passwort1"))
    }

    @Test fun unverschluesselteSicherungWirdNichtAlsHuelleErkannt() {
        assertFalse(BackupHuelle.istVerschluesselt(sicherung()))
        assertFalse(BackupHuelle.istVerschluesselt("kein json"))
        assertFalse(BackupHuelle.istVerschluesselt("{\"app\":\"tryfolio\",\"huelle\":\"anders\"}"))
        assertFalse(BackupHuelle.istVerschluesselt("Datum;Betrag\n1;2"))
    }

    @Test fun alteSicherungenBleibenLesbar() {
        // Format 1 ohne die neuen Felder (nutzerdaten, geraetId) und ohne weitere Depots
        val konto = Backup.export(Trading.fresh(now = 1_600_000_000_000L), Settings(), now = 1_600_000_100_000L)
        val j = kotlinx.serialization.json.Json.parseToJsonElement(konto) as kotlinx.serialization.json.JsonObject
        val alt = kotlinx.serialization.json.JsonObject(j.filterKeys { it !in setOf("nutzerdaten", "geraetId", "geraetName") } + ("format" to kotlinx.serialization.json.JsonPrimitive(1))).toString()
        val p = (Backup.parse(alt) as Backup.Outcome.Ok).payload
        assertEquals(Backup.FORMAT_VERSION, p.format)
        assertTrue(p.nutzerdaten.finderAlarme.isEmpty() && p.nutzerdaten.eigeneImporte.isEmpty())
        assertEquals("", p.geraetId)
        // Und die Datei mit der frueheren Kennung
        val frueh = konto.replace("\"app\": \"tryfolio\"", "\"app\": \"troetenrepublik\"")
        assertNotNull((Backup.parse(frueh) as? Backup.Outcome.Ok))
    }

    @Test fun nutzerdatenKommenZurueck() {
        val p = (Backup.parse(sicherung()) as Backup.Outcome.Ok).payload
        assertEquals("Person A\nPerson B", p.nutzerdaten.copyGefolgt)
        assertNull(null)
    }

    @Test fun finderFilterGehenMitDurchDieHuelle() {
        val f = app.tryfolio.GespeicherterFilter("f1", "Mein Filter", "ALLE", app.tryfolio.FinderFilterDaten(land = "US", mindest = 60.0), erstellt = 5L)
        val klar = Backup.export(Trading.fresh(now = 1_700_000_000_000L), Settings(), now = 1_700_000_200_000L, nutzerdaten = Backup.Nutzerdaten(finderFilter = listOf(f)))
        val h = BackupHuelle.verschluesseln(klar, "geheim-123", runden = schnell)!!
        val p = (Backup.parse((BackupHuelle.oeffnen(h, "geheim-123") as BackupHuelle.Ergebnis.Klartext).text) as Backup.Outcome.Ok).payload
        assertEquals(listOf(f), p.nutzerdaten.finderFilter)
        // Alte Sicherung ohne das Feld bleibt lesbar
        val alt = klar.lines().filterNot { it.contains("\"finderFilter\"") }
        assertTrue(p.nutzerdaten.finderAlarme.isEmpty())
        assertTrue(alt.size < klar.lines().size)
    }
}
