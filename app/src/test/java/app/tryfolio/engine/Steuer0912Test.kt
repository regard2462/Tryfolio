package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.i18n.Steuer0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

// Vorabpauschale (§ 18 InvStG), Quellensteuer nach der BZSt-Uebersicht und CSV der Buchungen mit Steuer.
class Steuer0912Test {

    private val SATZ = 0.26375

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
    private fun fonds(posten: List<Vorabpauschale.Posten>, p0: Double, p1: Double, a: Double = 0.0, tf: Double = 0.30, bz: Double = 3.20) =
        Vorabpauschale.fonds("X", "Fonds", posten, p0, p1, a, bz, tf)

    private val voll = listOf(Vorabpauschale.Posten(100.0))

    // ------------------------------------------------------------ Vorabpauschale

    @Test fun beispielZehntausendEuroMitTeilfreistellung() {
        val f = fonds(voll, 100.0, 110.0)
        assertEquals(10_000.0, f.wertAnfang, 1e-9)
        assertEquals(2.24, f.basisertragJeStueck, 1e-9)
        assertEquals(224.0, f.vorab, 1e-9)
        assertFalse(f.gedeckelt)
        assertEquals(156.80, f.steuerpflichtig, 1e-9)
        val g = Vorabpauschale.gesamt(listOf(f), SATZ, 0.0, 0.0, 1_000.0)
        assertEquals(156.80 * SATZ, g.steuer, 1e-9)
        assertTrue(g.reicht)
    }

    @Test fun wertzuwachsDeckeltDenBasisertrag() {
        // Zuwachs 0,50 je Anteil liegt unter dem Basisertrag von 2,24
        val f = fonds(voll, 100.0, 100.5)
        assertTrue(f.gedeckelt)
        assertEquals(50.0, f.vorab, 1e-9)
        // Kurs gefallen: nichts
        assertEquals(0.0, fonds(voll, 100.0, 90.0).vorab, 1e-9)
    }

    @Test fun ausschuettungenMindernUndHebenDenDeckel() {
        // 1,00 ausgeschuettet: Deckel 11, Basisertrag 2,24, Vorabpauschale 1,24
        assertEquals(124.0, fonds(voll, 100.0, 110.0, a = 1.0).vorab, 1e-9)
        // Ausschuettung ueber dem Basisertrag: keine Vorabpauschale
        assertEquals(0.0, fonds(voll, 100.0, 110.0, a = 3.0).vorab, 1e-9)
        // Deckel mit Ausschuettung: Kurs gleich, 1,00 ausgeschuettet, Basisertrag gedeckelt auf 1,00, Vorabpauschale 0
        assertEquals(0.0, fonds(voll, 100.0, 100.0, a = 1.0).vorab, 1e-9)
    }

    @Test fun unterjaehrigerKaufZwoelftelProMonat() {
        assertEquals(1.0, Vorabpauschale.monatsAnteil(0), 1e-9)
        assertEquals(1.0, Vorabpauschale.monatsAnteil(1), 1e-9)
        assertEquals(9.0 / 12.0, Vorabpauschale.monatsAnteil(4), 1e-9)
        assertEquals(1.0 / 12.0, Vorabpauschale.monatsAnteil(12), 1e-9)
        val f = fonds(listOf(Vorabpauschale.Posten(100.0, 4)), 100.0, 110.0)
        assertTrue(f.unterjaehrig)
        assertEquals(168.0, f.vorab, 1e-9)
        // Alter Posten und neuer Posten zusammen
        val g = fonds(listOf(Vorabpauschale.Posten(50.0, 0), Vorabpauschale.Posten(50.0, 7)), 100.0, 110.0)
        assertEquals(50 * 2.24 + 50 * 2.24 * 6.0 / 12.0, g.vorab, 1e-9)
    }

    @Test fun teilfreistellungFreibetragUndVerlusttopf() {
        val ohne = fonds(voll, 100.0, 110.0, tf = 0.0)
        assertEquals(224.0, ohne.steuerpflichtig, 1e-9)
        val misch = fonds(voll, 100.0, 110.0, tf = 0.15)
        assertEquals(224.0 * 0.85, misch.steuerpflichtig, 1e-9)
        val f = fonds(voll, 100.0, 110.0)
        // Freibetrag 100: 56,80 bleiben steuerpflichtig
        val g = Vorabpauschale.gesamt(listOf(f), SATZ, 0.0, 100.0, 5.0)
        assertEquals(56.80, g.nachAbzug, 1e-9)
        assertEquals(56.80 * SATZ, g.steuer, 1e-9)
        assertFalse(g.reicht)
        // Verlusttopf 50 zuerst, dann Freibetrag
        val h = Vorabpauschale.gesamt(listOf(f), SATZ, 50.0, 100.0, 100.0)
        assertEquals(6.80, h.nachAbzug, 1e-9)
        // Freibetrag deckt alles
        assertEquals(0.0, Vorabpauschale.gesamt(listOf(f), SATZ, 0.0, 1_000.0, 0.0).steuer, 1e-9)
    }

    @Test fun postenAusKaufpostenUndBestand() {
        val b = ZoneId.of("Europe/Berlin")
        val lots = listOf(Lot(10.0, 50.0, ms("2025-03-10T10:00:00Z")), Lot(5.0, 60.0, ms("2026-04-20T10:00:00Z")))
        val p = Vorabpauschale.posten(lots, 15.0, 0L, 2026, b)
        assertEquals(2, p.size)
        assertEquals(0, p[0].monat)
        assertEquals(4, p[1].monat)
        assertEquals(15.0, p.sumOf { it.stueck }, 1e-9)
        // Nach Teilverkauf: Bestand kleiner als die Summe der Posten, anteilig heruntergerechnet
        val q = Vorabpauschale.posten(lots, 7.5, 0L, 2026, b)
        assertEquals(7.5, q.sumOf { it.stueck }, 1e-9)
        // Ohne Posten: ein Kauf zum Zeitpunkt openedAt
        val r = Vorabpauschale.posten(emptyList(), 3.0, ms("2026-12-05T10:00:00Z"), 2026, b)
        assertEquals(12, r.single().monat)
        assertTrue(Vorabpauschale.posten(emptyList(), 0.0, 0L, 2026, b).isEmpty())
    }

    @Test fun kursAmJahresanfangAusKerzen() {
        val beginn = Vorabpauschale.jahrBeginn(2026)
        val k = listOf(
            Candle(beginn - 3 * 86_400_000L, 98.0, 99.0, 97.0, 98.5),
            Candle(beginn + 86_400_000L, 100.0, 101.0, 99.0, 100.5),
            Candle(beginn + 5 * 86_400_000L, 105.0, 111.0, 104.0, 110.0),
        )
        assertEquals(100.0 / 110.0, Vorabpauschale.verhaeltnisAnfang(k, beginn)!!, 1e-9)
        // Noch keine Kerze im Jahr: Schluss davor
        assertEquals(1.0, Vorabpauschale.verhaeltnisAnfang(k.take(1), beginn)!!, 1e-9)
        assertNull(Vorabpauschale.verhaeltnisAnfang(emptyList(), beginn))
    }

    @Test fun ausschuettungenDesJahresJeStueck() {
        val tx = listOf(
            Transaction("1", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 8.0, tax = 2.0, symbol = "AAA", key = "AAA"),
            Transaction("2", ms("2025-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 50.0, symbol = "AAA", key = "AAA"),
            Transaction("3", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 40.0, symbol = "BBB", key = "BBB"),
        )
        assertEquals(1.0, Vorabpauschale.ausschuettungJeStueck(tx, "AAA", 10.0, 2026), 1e-9)
        assertEquals(0.0, Vorabpauschale.ausschuettungJeStueck(tx, "AAA", 0.0, 2026), 1e-9)
    }

    @Test fun basiszinsAusDenSteuerwerten() {
        // 2026: 3,20 %, 2025: 2,53 %
        assertEquals(3.20, Steuerwerte.EINGEBAUT.jahre.getValue("2026").basiszins!!, 1e-9)
        assertEquals(2.53, Steuerwerte.EINGEBAUT.jahre.getValue("2025").basiszins!!, 1e-9)
    }

    // ------------------------------------------------------------ Quellensteuer

    private val datei = Quellensteuer.lesen(asset(Quellensteuer.DATEI))!!

    @Test fun dateiHatDieGaengigenLaenderMitQuelle() {
        val codes = listOf("US", "CH", "FR", "NL", "GB", "IE", "DK", "SE", "NO", "FI", "ES", "IT", "AT", "BE", "CA", "JP", "AU", "LU", "PT")
        for (c in codes) {
            val l = datei.laender[c]
            assertNotNull(c, l)
            assertTrue(c, l!!.seite in 1..29 && l.name(true).isNotBlank() && l.name(false).isNotBlank() && l.gesetzlichRoh.isNotBlank())
        }
        assertEquals("2026-01-01", datei.stand)
        assertTrue(datei.quelle.adresse.startsWith("https://www.bzst.de/"))
        assertEquals(datei, Quellensteuer.lesen(asset(Quellensteuer.DATEI)))
        // Kopie in daten/ ist gleich, sobald das Manifest gebaut ist
        val kopie = listOf("daten/quellensteuer.json", "../daten/quellensteuer.json").map { File(it) }.firstOrNull { it.exists() }
        if (kopie != null) assertEquals(asset(Quellensteuer.DATEI), kopie.readText(Charsets.UTF_8))
        val liste = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(liste.contains("\"quellensteuer.json\""))
    }

    @Test fun jederHinweisHatQuelleUndAdresse() {
        val mit = datei.laender.filter { it.value.hinweis.isNotBlank() || it.value.hinweisEn.isNotBlank() }
        assertTrue(mit.isNotEmpty())
        for ((c, l) in mit) {
            assertTrue(c, l.hinweis.isNotBlank() && l.hinweisEn.isNotBlank() && l.hinweisQuelle.isNotBlank() && l.hinweisAdresse.startsWith("https://"))
            assertTrue(c, l.hinweisAdresse.startsWith("https://www.bzst.de/") || l.hinweisAdresse.startsWith("https://www.estv.admin.ch/"))
        }
    }

    @Test fun rechnungAnrechenbarUndRueckforderbar() {
        val us = Quellensteuer.rechnen("US", 1_000.0, datei)
        assertEquals(300.0, us.einbehalten, 1e-9)
        assertEquals(150.0, us.angerechnet, 1e-9)
        assertEquals(150.0, us.rueckforderbar, 1e-9)
        val ch = Quellensteuer.rechnen("CH", 1_000.0, datei)
        assertEquals(350.0, ch.einbehalten, 1e-9)
        assertEquals(150.0, ch.angerechnet, 1e-9)
        assertEquals(200.0, ch.rueckforderbar, 1e-9)
        // Frankreich: gesetzlicher Satz entspricht dem anrechenbaren, nichts zurueckzuholen
        val fr = Quellensteuer.rechnen("FR", 1_000.0, datei)
        assertEquals(128.0, fr.einbehalten, 1e-9)
        assertEquals(128.0, fr.angerechnet, 1e-9)
        assertEquals(0.0, fr.rueckforderbar, 1e-9)
        // Norwegen: BZSt rechnet nichts an, die Erstattung greift ganz oder teilweise
        val no = Quellensteuer.rechnen("NO", 1_000.0, datei)
        assertEquals(0.0, no.angerechnet, 1e-9)
        assertEquals(250.0, no.rueckforderbar, 1e-9)
        assertTrue(datei.laender.getValue("NO").teilweise)
        // Grossbritannien: keine Quellensteuer
        assertEquals(0.0, Quellensteuer.rechnen("GB", 1_000.0, datei).einbehalten, 1e-9)
        // Staat ohne Eintrag und negative Dividende
        assertNull(Quellensteuer.rechnen("BR", 1_000.0, datei).land)
        assertEquals(0.0, Quellensteuer.rechnen("US", -5.0, datei).einbehalten, 1e-9)
        // Kleinschreibung
        assertNotNull(Quellensteuer.land("us", datei))
        // Nie mehr rueckforderbar als einbehalten
        for ((c, l) in datei.laender) assertTrue(c, l.rueckforderbar <= l.gesetzlich + 1e-9 && l.angerechnet <= l.gesetzlich + 1e-9)
    }

    @Test fun staatAusKatalogOderIsin() {
        assertEquals("US", Quellensteuer.staat("us", ""))
        assertEquals("CH", Quellensteuer.staat("", "CH0012005267"))
        assertEquals("", Quellensteuer.staat("", ""))
        assertEquals("", Quellensteuer.staat("", "12345"))
    }

    @Test fun kaputteDateiWirdAbgelehnt() {
        assertNull(Quellensteuer.lesen("kaputt"))
        assertNull(Quellensteuer.lesen("""{"laender":{"US":{"gesetzlich":300}}}"""))
        assertNull(Quellensteuer.lesen("""{"laender":{}}"""))
    }

    // ------------------------------------------------------------ CSV

    @Test fun csvDeutschMitBomSemikolonUndQuellensteuer() {
        val zone = ZoneId.of("Europe/Berlin")
        val konto = Account(
            transactions = listOf(
                Transaction("a", ms("2026-02-01T10:00:00Z"), TxType.BUY, "Apple", amount = -1_005.5, qty = 10.0, price = 100.5, symbol = "AAPL", key = "AAPL", fee = 1.0),
                Transaction("b", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "Apple", amount = 8.5, tax = 1.5, symbol = "AAPL", key = "AAPL", via = "IMPORT"),
                Transaction("c", ms("2026-03-02T10:00:00Z"), TxType.DIVIDEND, "SAP; Dividende", amount = 20.0, tax = 5.0, symbol = "SAP.DE", key = "SAP.DE", via = "IMPORT"),
                Transaction("d", ms("2026-03-03T10:00:00Z"), TxType.ALERT, "Alarm", symbol = "AAPL"),
                Transaction("e", ms("2026-03-04T10:00:00Z"), TxType.TAX, "Steuer", amount = -3.0, symbol = ""),
            ),
        )
        assertEquals(4, BuchungenCsv.anzahl(konto))
        val isin = { s: String -> when (s) { "AAPL" -> "US0378331005"; "SAP.DE" -> "DE0007164600"; else -> "" } }
        val csv = BuchungenCsv.csv(konto, isin, deutsch = true, zone = zone)
        assertTrue(csv.startsWith("﻿Datum;Art;Wert;ISIN;Bezeichnung;Stück;Kurs;Betrag;Gebühr;Steuer;Quellensteuer;Währung\r\n"))
        val z = csv.split("\r\n").filter { it.isNotBlank() }
        assertEquals(5, z.size)
        assertEquals("2026-02-01;Kauf;AAPL;US0378331005;Apple;10;100,5;-1005,5;1;;;EUR", z[1])
        // Auslandsdividende aus der Uebernahme: Steuer ist Quellensteuer
        assertEquals("2026-03-01;Dividende;AAPL;US0378331005;Apple;;;8,5;;1,5;1,5;EUR", z[2])
        // Deutsche ISIN: keine Quellensteuer, Feld mit Semikolon in Anfuehrungszeichen
        assertEquals("2026-03-02;Dividende;SAP.DE;DE0007164600;\"SAP; Dividende\";;;20;;5;;EUR", z[3])
        assertEquals("2026-03-04;Steuer;;;Steuer;;;-3;;3;;EUR", z[4])
        // Englisch: Komma, Punkt, ohne BOM
        val en = BuchungenCsv.csv(konto, isin, deutsch = false, zone = zone)
        assertTrue(en.startsWith("Date,Type,Symbol,ISIN,Description,Shares,Price,Amount,Fee,Tax,Withholding tax,Currency\r\n"))
        assertTrue(en.contains("2026-02-01,Buy,AAPL,US0378331005,Apple,10,100.5,-1005.5,1,,,EUR"))
    }

    @Test fun quellensteuerNurBeiUebernommenerAuslandsdividende() {
        val d = Transaction("x", 0L, TxType.DIVIDEND, "D", amount = 9.0, tax = 1.0, via = "IMPORT")
        assertEquals(1.0, BuchungenCsv.quellensteuer(d, "FR0000120271")!!, 1e-9)
        assertNull(BuchungenCsv.quellensteuer(d, "DE0007164600"))
        assertNull(BuchungenCsv.quellensteuer(d, ""))
        assertNull(BuchungenCsv.quellensteuer(d.copy(via = ""), "FR0000120271"))
        assertNull(BuchungenCsv.quellensteuer(d.copy(tax = 0.0), "FR0000120271"))
        assertNull(BuchungenCsv.quellensteuer(d.copy(type = TxType.BUY), "FR0000120271"))
    }

    // ------------------------------------------------------------ Texte

    @Test fun texteInBeidenSprachenGleichUndSauber() {
        assertEquals(Steuer0912Texte.schluessel(true), Steuer0912Texte.schluessel(false))
        for (k in Steuer0912Texte.schluessel(true)) {
            val de = Steuer0912Texte.text(true, k)!!
            val en = Steuer0912Texte.text(false, k)!!
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertFalse(k, listOf(de, en).any { ";" in it || "—" in it || "–" in it || "·" in it || "Einstand" in it })
        }
    }
}
