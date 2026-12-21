package app.tryfolio.engine

import app.tryfolio.GespeicherterFilter
import app.tryfolio.FinderFilterDaten
import app.tryfolio.FinderFilterJson
import app.tryfolio.data.Backup
import app.tryfolio.data.BackupHuelle
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Settings
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.einstellungsKennzahlVon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.: rework after the review round (export with user data, bet subtitle, sync, shell, US withholding tax)
class Fassung0912F1Test {
    private val t0 = 1_760_000_000_000L
    private val tag = 86_400_000L

    // 1. file export round trip with finder filter (the export calls Backup.export with the collected user data)
    @Test fun dateiExportRundMitFinderFilter() {
        val f = GespeicherterFilter("f1", "Mein Filter", "ALLE", FinderFilterDaten(land = "US", mindest = 60.0), erstellt = 5L)
        val nutzer = Backup.Nutzerdaten(finderFilter = listOf(f), copyGefolgt = "Person A")
        val text = Backup.export(Trading.fresh(now = t0), Settings(), now = t0 + 1, nutzerdaten = nutzer)
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload
        assertEquals(listOf(f), p.nutzerdaten.finderFilter)
        assertEquals("Person A", p.nutzerdaten.copyGefolgt)
        // encrypted too
        val h = BackupHuelle.verschluesseln(text, "geheim-123", runden = 20_000)!!
        val k = (BackupHuelle.oeffnen(h, "geheim-123") as BackupHuelle.Ergebnis.Klartext).text
        assertEquals(listOf(f), (Backup.parse(k) as Backup.Outcome.Ok).payload.nutzerdaten.finderFilter)
    }

    // 3. bet subtitle: new format (two spaces) and old one (" Mittelpunkt ")
    @Test fun wettUntertitelBeideTrenner() {
        val alt = "Wird es regnen?" + " · " + "Ja"
        val neu = "Wird es regnen?  Ja"
        assertEquals(listOf("Wird es regnen?", "Ja"), Wetten.untertitelTeile(alt))
        assertEquals(listOf("Wird es regnen?", "Ja"), Wetten.untertitelTeile(neu))
        assertEquals(listOf("Nur Frage"), Wetten.untertitelTeile("Nur Frage"))
        fun tx(id: String, sub: String) = Transaction(id = id, ts = t0, type = TxType.BET, title = "T", subtitle = sub, amount = -5.0, key = "pm:w1", tag = "BET_BUY")
        val b = Wetten.buchungen(listOf(tx("a", alt), tx("b", neu)))
        assertEquals(listOf("Ja", "Ja"), b.map { it.seite })
    }

    // 6. Two savings plans for the same security on the same day with different amounts are two bookings, the same plan counts once
    @Test fun sparplaeneGleicherTagVerschiedeneBetraege() {
        val basis = Trading.fresh(now = t0)
        val plaene = listOf(SavingsPlan("p1", "AAPL", "Apple", 100.0, 2, createdAt = t0), SavingsPlan("p2", "AAPL", "Apple", 50.0, 2, createdAt = t0))
        val a0 = basis.copy(plans = plaene)
        val a = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag, fee = 0.0, via = "PLAN").account
        // Other device: the same 100-euro purchase (different time, different ID) plus the 50-euro purchase of the second plan
        val b1 = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag + 3_600_000L, fee = 0.0, via = "PLAN").account
        val b = Trading.buy(b1, "AAPL", "Apple", "AAPL", 0.5, 100.0, null, t0 + tag + 3_700_000L, fee = 0.0, via = "PLAN").account
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(1.5, e.positions.first { it.symbol == "AAPL" }.qty, 1e-9)
        assertEquals(2, e.transactions.count { it.via == "PLAN" && it.type == TxType.BUY })
    }

    // 11. A damaged file is something different from an empty one
    @Test fun filterDateiLesefehlerUnterschiedlichVonLeer() {
        assertEquals(emptyList<GespeicherterFilter>(), FinderFilterJson.lesenGeprueft(""))
        assertEquals(emptyList<GespeicherterFilter>(), FinderFilterJson.lesenGeprueft("[]"))
        assertNull(FinderFilterJson.lesenGeprueft("{kaputt"))
        assertNull(FinderFilterJson.lesenGeprueft("{\"a\":1}"))
        val f = GespeicherterFilter("f1", "A", "ALLE", FinderFilterDaten(land = "US"), erstellt = 1L)
        assertEquals(listOf(f), FinderFilterJson.lesenGeprueft(FinderFilterJson.schreiben(listOf(f))))
    }

    // 8. New files with 600000 rounds, older ones with a stored round count stay readable
    @Test fun huelleNeueRundenAlteDateienLesbar() {
        assertEquals(600_000, BackupHuelle.RUNDEN)
        val alt = BackupHuelle.verschluesseln("inhalt", "passwort1", runden = 310_000)!!
        assertTrue(alt.contains("\"runden\": 310000"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("inhalt"), BackupHuelle.oeffnen(alt, "passwort1"))
        // Remembered key (sync) only applies to the same password
        val a = BackupHuelle.verschluesseln("x", "passwort1", runden = 20_000, festesSalz = true)!!
        val b = BackupHuelle.verschluesseln("x", "anderes-pw", runden = 20_000, festesSalz = true)!!
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(a, "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.oeffnen(a, "anderes-pw"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(b, "anderes-pw"))
        BackupHuelle.vergessen()
    }

    // 5. metric of the settings: language and tax ID do not count, everything else does
    @Test fun einstellungsKennzahlOhneSteuerIdUndSprache() {
        val p = Backup.portabel(Settings())
        assertEquals(einstellungsKennzahlVon(p), einstellungsKennzahlVon(p.copy(taxId = "12345", language = "EN")))
        assertFalse(einstellungsKennzahlVon(p) == einstellungsKennzahlVon(p.copy(allowance = 100.0)))
        assertEquals("", Backup.portabel(Settings(taxId = "99")).taxId)
    }

    // 9. US withholding tax: with W-8BEN 15 % withheld, nothing reclaimable; without it 30 % and 15 points reclaimable
    @Test fun quellensteuerUsaMitUndOhneW8ben() {
        val us = Quellensteuer.Land(gesetzlich = 30.0, dba = 15.0, anrechenbar = 15.0, w8ben = true)
        val ch = Quellensteuer.Land(gesetzlich = 35.0, dba = 15.0, anrechenbar = 15.0)
        val d = Quellensteuer.Datei(laender = mapOf("US" to us, "CH" to ch))
        val mit = Quellensteuer.rechnen("US", 1000.0, d, mitFormular = true)
        assertEquals(150.0, mit.einbehalten, 1e-9)
        assertEquals(150.0, mit.angerechnet, 1e-9)
        assertEquals(0.0, mit.rueckforderbar, 1e-9)
        val ohne = Quellensteuer.rechnen("US", 1000.0, d, mitFormular = false)
        assertEquals(300.0, ohne.einbehalten, 1e-9)
        assertEquals(150.0, ohne.rueckforderbar, 1e-9)
        // A state without a form stays unchanged
        assertEquals(200.0, Quellensteuer.rechnen("CH", 1000.0, d, mitFormular = true).rueckforderbar, 1e-9)
        // The bundled file carries the source
        val echt = runCatching { Quellensteuer.lesen(app.tryfolio.market.Daten.text(Quellensteuer.DATEI)) }.getOrNull()
        val usEcht = echt?.laender?.get("US")
        if (usEcht != null) {
            assertTrue(usEcht.w8ben)
            assertTrue(usEcht.w8benQuelle.contains("W-8BEN") && usEcht.w8benAdresse.startsWith("https://www.irs.gov/"))
        }
    }

    // 10. names with double spaces
    @Test fun namenOhneDoppelleerzeichen() {
        assertEquals("Foo Bar Inc", KlammerUmbruch.einLeerzeichen("Foo  Bar   Inc"))
        assertEquals("Foo Bar", KlammerUmbruch.einLeerzeichen("Foo Bar"))
    }
}
