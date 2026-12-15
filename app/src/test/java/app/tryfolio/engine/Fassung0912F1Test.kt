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

// 09.12.: Nachbesserungen nach der Pruefrunde (Export mit Nutzerdaten, Wettuntertitel, Abgleich, Huelle, Quellensteuer USA)
class Fassung0912F1Test {
    private val t0 = 1_760_000_000_000L
    private val tag = 86_400_000L

    // 1. Datei-Export rund mit Finder-Filter (der Export ruft Backup.export mit den gesammelten Nutzerdaten auf)
    @Test fun dateiExportRundMitFinderFilter() {
        val f = GespeicherterFilter("f1", "Mein Filter", "ALLE", FinderFilterDaten(land = "US", mindest = 60.0), erstellt = 5L)
        val nutzer = Backup.Nutzerdaten(finderFilter = listOf(f), copyGefolgt = "Person A")
        val text = Backup.export(Trading.fresh(now = t0), Settings(), now = t0 + 1, nutzerdaten = nutzer)
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload
        assertEquals(listOf(f), p.nutzerdaten.finderFilter)
        assertEquals("Person A", p.nutzerdaten.copyGefolgt)
        // auch verschluesselt
        val h = BackupHuelle.verschluesseln(text, "geheim-123", runden = 20_000)!!
        val k = (BackupHuelle.oeffnen(h, "geheim-123") as BackupHuelle.Ergebnis.Klartext).text
        assertEquals(listOf(f), (Backup.parse(k) as Backup.Outcome.Ok).payload.nutzerdaten.finderFilter)
    }

    // 3. Wettuntertitel: neues Format (zwei Leerzeichen) und altes (" Mittelpunkt ")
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

    // 6. Zwei Sparplaene auf dasselbe Papier am selben Tag mit verschiedenen Betraegen sind zwei Buchungen, derselbe Plan zaehlt einmal
    @Test fun sparplaeneGleicherTagVerschiedeneBetraege() {
        val basis = Trading.fresh(now = t0)
        val plaene = listOf(SavingsPlan("p1", "AAPL", "Apple", 100.0, 2, createdAt = t0), SavingsPlan("p2", "AAPL", "Apple", 50.0, 2, createdAt = t0))
        val a0 = basis.copy(plans = plaene)
        val a = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag, fee = 0.0, via = "PLAN").account
        // Anderes Geraet: derselbe 100-Euro-Kauf (anderer Zeitpunkt, andere Kennung) und dazu der 50-Euro-Kauf des zweiten Plans
        val b1 = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag + 3_600_000L, fee = 0.0, via = "PLAN").account
        val b = Trading.buy(b1, "AAPL", "Apple", "AAPL", 0.5, 100.0, null, t0 + tag + 3_700_000L, fee = 0.0, via = "PLAN").account
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(1.5, e.positions.first { it.symbol == "AAPL" }.qty, 1e-9)
        assertEquals(2, e.transactions.count { it.via == "PLAN" && it.type == TxType.BUY })
    }

    // 11. Beschaedigte Datei ist etwas anderes als eine leere
    @Test fun filterDateiLesefehlerUnterschiedlichVonLeer() {
        assertEquals(emptyList<GespeicherterFilter>(), FinderFilterJson.lesenGeprueft(""))
        assertEquals(emptyList<GespeicherterFilter>(), FinderFilterJson.lesenGeprueft("[]"))
        assertNull(FinderFilterJson.lesenGeprueft("{kaputt"))
        assertNull(FinderFilterJson.lesenGeprueft("{\"a\":1}"))
        val f = GespeicherterFilter("f1", "A", "ALLE", FinderFilterDaten(land = "US"), erstellt = 1L)
        assertEquals(listOf(f), FinderFilterJson.lesenGeprueft(FinderFilterJson.schreiben(listOf(f))))
    }

    // 8. Neue Dateien mit 600000 Runden, aeltere mit gespeicherter Rundenzahl bleiben lesbar
    @Test fun huelleNeueRundenAlteDateienLesbar() {
        assertEquals(600_000, BackupHuelle.RUNDEN)
        val alt = BackupHuelle.verschluesseln("inhalt", "passwort1", runden = 310_000)!!
        assertTrue(alt.contains("\"runden\": 310000"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("inhalt"), BackupHuelle.oeffnen(alt, "passwort1"))
        // Gemerkter Schluessel (Abgleich) gilt nur fuer dasselbe Passwort
        val a = BackupHuelle.verschluesseln("x", "passwort1", runden = 20_000, festesSalz = true)!!
        val b = BackupHuelle.verschluesseln("x", "anderes-pw", runden = 20_000, festesSalz = true)!!
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(a, "passwort1"))
        assertEquals(BackupHuelle.Ergebnis.FalschesPasswort, BackupHuelle.oeffnen(a, "anderes-pw"))
        assertEquals(BackupHuelle.Ergebnis.Klartext("x"), BackupHuelle.oeffnen(b, "anderes-pw"))
        BackupHuelle.vergessen()
    }

    // 5. Kennzahl der Einstellungen: Sprache und Steuer-ID zaehlen nicht, alles andere schon
    @Test fun einstellungsKennzahlOhneSteuerIdUndSprache() {
        val p = Backup.portabel(Settings())
        assertEquals(einstellungsKennzahlVon(p), einstellungsKennzahlVon(p.copy(taxId = "12345", language = "EN")))
        assertFalse(einstellungsKennzahlVon(p) == einstellungsKennzahlVon(p.copy(allowance = 100.0)))
        assertEquals("", Backup.portabel(Settings(taxId = "99")).taxId)
    }

    // 9. Quellensteuer USA: mit W-8BEN 15 % einbehalten, nichts rueckforderbar; ohne 30 % und 15 Punkte rueckforderbar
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
        // Ein Staat ohne Formular bleibt unveraendert
        assertEquals(200.0, Quellensteuer.rechnen("CH", 1000.0, d, mitFormular = true).rueckforderbar, 1e-9)
        // Die gebuendelte Datei traegt die Quelle
        val echt = runCatching { Quellensteuer.lesen(app.tryfolio.market.Daten.text(Quellensteuer.DATEI)) }.getOrNull()
        val usEcht = echt?.laender?.get("US")
        if (usEcht != null) {
            assertTrue(usEcht.w8ben)
            assertTrue(usEcht.w8benQuelle.contains("W-8BEN") && usEcht.w8benAdresse.startsWith("https://www.irs.gov/"))
        }
    }

    // 10. Namen mit Doppelleerzeichen
    @Test fun namenOhneDoppelleerzeichen() {
        assertEquals("Foo Bar Inc", KlammerUmbruch.einLeerzeichen("Foo  Bar   Inc"))
        assertEquals("Foo Bar", KlammerUmbruch.einLeerzeichen("Foo Bar"))
    }
}
