package app.tryfolio.engine

import app.tryfolio.data.Range
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.EigeneKurse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

// Import von Optionsketten (CSV und Parquet) und von Intraday-Reihen (CSV) mit ihrer Wirkung auf Archiv und Chart.
class Import084OptionenIntradayTest {
    private fun datei(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun probe(ordner: String, name: String) =
        datei("src/test/resources/import/$ordner/$name", "../app/src/test/resources/import/$ordner/$name").readBytes()

    private fun asset(name: String) = datei("src/main/assets/$name", "../app/src/main/assets/$name")

    @Before fun vorbereiten() {
        ImportKern.schemaLeser = { asset(it).readText() }
        ParquetKompression.zstd = null
    }

    @After fun aufraeumen() {
        EigeneImporte.einrichten(null)
    }

    private fun tag(j: Int, m: Int, d: Int) = LocalDate.of(j, m, d).toEpochDay()

    private fun optionen(ordner: String, name: String, standard: String = ""): ImportKern.Ergebnis<ImportOptionen.Gelesen> {
        val t = ImportKern.tabelle(probe(ordner, name))
        return ImportOptionen.lesen(ImportOptionen.vorschau(t)!!, standard)
    }

    // ------------------------------------------------------------ Optionsketten als CSV

    @Test fun cboeEndOfDayMitBidAskImpliedVolatilityUndOffenenKontrakten() {
        val t = ImportKern.tabelle(probe("optionen", "cboe_eod_AAPL.csv"))
        val v = ImportOptionen.vorschau(t)!!
        assertEquals("Cboe", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.lesen(v, "")
        assertTrue(e.fehler.isEmpty())
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        assertEquals(listOf(tag(2026, 11, 20), tag(2026, 11, 19)), a.tage)
        assertEquals(240.1, a.kurse.getValue(tag(2026, 11, 20)), 1e-9)
        val k = a.kontrakte.first { it.tag == tag(2026, 11, 19) && it.verfall == tag(2026, 12, 18) && it.strike == 240.0 && it.call }
        assertTrue(k.bid > 0 && k.ask > k.bid)
        assertTrue(k.iv in 0.2..0.4)
        assertTrue(k.offen > 1000)
        assertEquals(20, a.kette(tag(2026, 11, 19)).count { it.call } + a.kette(tag(2026, 11, 19)).count { !it.call } - 0)
    }

    @Test fun oratsCallUndPutInEinerZeileMitUsDatum() {
        val v = ImportOptionen.vorschau(ImportKern.tabelle(probe("optionen", "orats_strikes_AAPL.csv")))!!
        assertEquals("ORATS", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.lesen(v, "")
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        assertEquals(20, a.kontrakte.count { it.call })
        assertEquals(tag(2026, 12, 18), a.kontrakte.first().verfall)
        assertEquals(238.4, a.kurse.getValue(tag(2026, 11, 19)), 1e-9)
        // Die Zahlen decken sich mit der Cboe-Datei derselben Ketten
        val cboe = optionen("optionen", "cboe_eod_AAPL.csv").daten.archive.getValue("AAPL")
        val c = cboe.kontrakte.associateBy { it.schluessel() }
        for (k in a.kontrakte) {
            val x = c.getValue(k.schluessel())
            assertEquals(x.bid, k.bid, 1e-9)
            assertEquals(x.ask, k.ask, 1e-9)
            assertEquals(x.offen, k.offen)
            assertEquals(x.iv, k.iv, 1e-9)
        }
    }

    @Test fun databentoMitKontraktsymbolNachOccUndNanosekunden() {
        val v = ImportOptionen.vorschau(ImportKern.tabelle(probe("optionen", "databento_ohlcv_AAPL.csv")))!!
        assertEquals("Databento", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.lesen(v, "")
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        val k = a.kontrakte.first { it.verfall == tag(2027, 1, 15) && it.strike == 250.0 && !it.call && it.tag == tag(2026, 11, 20) }
        assertTrue(k.letzter > 0 && k.volumen > 0)
        assertEquals(tag(2026, 11, 20), ImportOptionen.datumTag("${tag(2026, 11, 20) * 86_400L}000000000"))
        assertEquals(tag(2026, 11, 20), ImportOptionen.datumTag("${tag(2026, 11, 20) * 86_400L}"))
        assertEquals(tag(2026, 11, 20), ImportOptionen.datumTag("20261120"))
        val occ = ImportOptionen.occ("AAPL  261218C00200000")!!
        assertEquals("AAPL", occ.first)
        assertEquals(tag(2026, 12, 18), occ.second)
        assertEquals(true to 200.0, occ.third)
        assertEquals(false to 12.5, ImportOptionen.occ("O:SPY261231P00012500")!!.third)
        assertNull(ImportOptionen.occ("kein symbol"))
    }

    @Test fun kaputteZeilenMitGrundUndOhneBasiswertGiltDerNameAusDemDateinamen() {
        val text = "date,symbol,strike,expiration,type,bid,ask\n2026-11-20,,240,2026-12-18,C,1.0,1.2\nxx,,240,2026-12-18,C,1.0,1.2\n2026-11-20,,0,2026-12-18,C,1,2\n2026-11-20,,250,2026-12-18,X,1,2\n"
        val v = ImportOptionen.vorschau(ImportKern.tabelle(text.toByteArray()))!!
        val e = ImportOptionen.lesen(v, "ZZZ.US")
        assertEquals(1, e.daten.archive.getValue("ZZZ").kontrakte.size)
        assertEquals(listOf(3 to "datum", 4 to "zahl", 5 to "feld"), e.fehler.map { it.zeile to it.grund })
        assertTrue(ImportOptionen.lesen(v, "").daten.archive.isEmpty())
    }

    // ------------------------------------------------------------ Parquet

    @Test fun parquetLiestSnappyPlainGzipUndDeltaGleichWieDieCsv() {
        val csv = ImportKern.tabelle(probe("optionen", "databento_ohlcv_AAPL.csv"))
        val soll = ImportOptionen.lesen(ImportOptionen.vorschau(csv)!!, "").daten.archive.getValue("AAPL").kontrakte.associateBy { it.schluessel() }
        for (n in listOf("snappy", "plain", "gzip_v2", "delta")) {
            val p = ImportParquet.lesen(probe("optionen", "databento_AAPL_$n.parquet"))
            assertEquals(n, 40, p.zeilen.size)
            assertEquals(listOf("ts_event", "rtype", "instrument_id", "close", "volume", "symbol", "bid_px_00", "ask_px_00"), p.kopf)
            assertEquals(n, "2026-11-19T00:00:00Z", p.zeilen[0][0])
            assertEquals(n, "AAPL  261218C00220000", p.zeilen[0][5])
            val t = ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',')
            val e = ImportOptionen.lesen(ImportOptionen.vorschau(t)!!, "")
            val a = e.daten.archive.getValue("AAPL")
            assertEquals(n, 40, a.kontrakte.size)
            for (k in a.kontrakte) {
                val x = soll.getValue(k.schluessel())
                assertEquals(n, x.letzter, k.letzter, 1e-9)
                assertEquals(n, x.volumen, k.volumen)
            }
            // Geld und Brief mit Nullwerten: jede siebte Briefzeile ist leer
            assertTrue(n, a.kontrakte.any { it.bid > 0 && it.ask == 0.0 })
            assertTrue(n, a.kontrakte.any { it.bid > 0 && it.ask > 0 })
        }
    }

    @Test fun parquetMitDatumsspaltenUndMehrerenZeilengruppen() {
        val p = ImportParquet.lesen(probe("optionen", "orats_AAPL_snappy.parquet"))
        assertEquals(20, p.zeilen.size)
        assertEquals("2026-11-19", p.zeilen[0][p.kopf.indexOf("trade_date")])
        assertEquals("2026-12-18", p.zeilen[0][p.kopf.indexOf("expirDate")])
        val t = ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',')
        val v = ImportOptionen.vorschau(t)!!
        assertEquals("ORATS", v.zuordnung.voreinstellung?.name)
        assertEquals(40, ImportOptionen.lesen(v, "").daten.archive.getValue("AAPL").kontrakte.size)
    }

    @Test fun parquetMitZstdMeldetKlarWasFehltUndLiestMitHaken() {
        val b = probe("optionen", "databento_AAPL_zstd.parquet")
        val f = runCatching { ImportParquet.lesen(b) }.exceptionOrNull() as ParquetFehler
        assertEquals("kompression", f.art)
        assertEquals("ZSTD", f.detail)
        assertNull(ImportFormate.oeffnen(ImportFormate.OPTIONEN, "x.parquet", b))
        assertEquals("pq.kompression" to "ZSTD", ImportFormate.fehlerGrund)
        // Kaputte und fremde Dateien
        assertEquals("kein-parquet", (runCatching { ImportParquet.lesen("PAR1 kaputt PAR1 nicht wirklich".toByteArray()) }.exceptionOrNull() as ParquetFehler).art)
        val abgeschnitten = probe("optionen", "databento_AAPL_snappy.parquet").copyOf(500)
        assertTrue(runCatching { ImportParquet.lesen(abgeschnitten) }.isFailure)
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.erkennen("a.parquet", probe("optionen", "databento_AAPL_snappy.parquet")))
    }

    @Test fun snappyEntpacktLiteraleUndUeberlappendeKopien() {
        // "abcabcabc" als Snappy: Laenge 9, Literal "abc", Kopie der Laenge 6 mit Abstand 3 (Kopie 2: 6 Byte, Abstand 3)
        val b = byteArrayOf(9, (2 shl 2).toByte(), 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), ((6 - 1) shl 2 or 2).toByte(), 3, 0)
        assertEquals("abcabcabc", ImportParquet.snappy(b).decodeToString())
    }

    // ------------------------------------------------------------ Speichern und Archiv

    @Test fun kettenSpeichernMischenUndLoeschen() {
        val ordner = kotlin.io.path.createTempDirectory("b36opt").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            assertNull(ImportOptionen.archiv("AAPL"))
            val s = ImportFormate.oeffnen(ImportFormate.OPTIONEN, "AAPL_chain.csv", probe("optionen", "cboe_eod_AAPL.csv"))!!
            val m = s.modell()
            assertTrue(m.bereit)
            assertEquals("Cboe", m.erkannt)
            assertTrue(m.felder.first { it.id == "strike" }.spalte >= 0)
            assertEquals(40, s.speichern())
            val a = ImportOptionen.archiv("AAPL")!!
            assertEquals(40, a.kontrakte.size)
            assertNotNull(ImportOptionen.archiv("aapl.us"))
            assertTrue(ImportOptionen.hat("AAPL"))
            assertNotNull(ImportOptionen.putCall(a.kette(a.tage.first())))
            val iv = ImportOptionen.ivNahAmGeld(a.kette(a.tage.first()), 240.1)!!
            assertTrue(iv in 0.25..0.35)
            // ORATS-Datei derselben Ketten: gleiche Schluessel, nichts doppelt
            val s2 = ImportFormate.oeffnen(ImportFormate.OPTIONEN, "AAPL_orats.csv", probe("optionen", "orats_strikes_AAPL.csv"))!!
            s2.speichern()
            assertEquals(40, ImportOptionen.archiv("AAPL")!!.kontrakte.size)
            // Eine Datei ohne offene Kontrakte und ohne Volatilitaet (Databento) loescht sie nicht wieder
            ImportFormate.oeffnen(ImportFormate.OPTIONEN, "AAPL_db.csv", probe("optionen", "databento_ohlcv_AAPL.csv"))!!.speichern()
            val k = ImportOptionen.archiv("AAPL")!!.kontrakte.first { it.tag == tag(2026, 11, 20) && it.verfall == tag(2026, 12, 18) && it.strike == 240.0 && it.call }
            assertTrue(k.offen > 1000 && k.iv > 0.2 && k.bid > 0 && k.ask > k.bid)
            assertEquals(40, ImportOptionen.archiv("AAPL")!!.kontrakte.size)
            // Nach einem Neustart ist alles da, nach dem Loeschen weg
            EigeneImporte.einrichten(ordner)
            assertEquals(40, ImportOptionen.archiv("AAPL")!!.kontrakte.size)
            EigeneImporte.loeschen(EigeneImporte.Art.OPTIONEN, "opt-AAPL")
            assertNull(ImportOptionen.archiv("AAPL"))
            assertFalse(ImportOptionen.hat("AAPL"))
        } finally {
            ordner.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ Intraday

    private val ny = ZoneId.of("America/New_York")
    private fun ms(j: Int, m: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(j, m, d, h, mi, 0, 0, ny).toInstant().toEpochMilli()

    private fun intraday(name: String, zone: ZoneId = ny): ImportKern.Ergebnis<ImportIntraday.Gelesen> {
        val v = ImportIntraday.vorschau(ImportKern.tabelle(probe("intraday", name)))!!
        return ImportIntraday.lesen(v, zone)
    }

    @Test fun firstRateOhneKopfzeileInNewYorkerZeit() {
        val v = ImportIntraday.vorschau(ImportKern.tabelle(probe("intraday", "AAPL_1min_firstrate.txt")))!!
        assertTrue(v.kopflos)
        assertEquals("FirstRate", v.zuordnung.voreinstellung?.name)
        val e = ImportIntraday.lesen(v, ny)
        assertTrue(e.fehler.isEmpty())
        assertEquals(780, e.daten.kerzen.size)
        assertEquals(60, e.daten.abstandS)
        assertFalse(e.daten.ticks)
        assertEquals(ms(2026, 11, 19, 9, 30), e.daten.kerzen.first().t)
        assertEquals(ms(2026, 11, 20, 15, 59), e.daten.kerzen.last().t)
        // 09:30 New York im November ist 14:30 UTC
        assertEquals(ZonedDateTime.of(2026, 11, 19, 14, 30, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli(), e.daten.kerzen.first().t)
    }

    @Test fun tradingViewMitEpocheUndMitIsoZeitUndVersatzSindDieselbeReihe() {
        val minute = intraday("AAPL_1min_firstrate.txt").daten.kerzen
        val epoche = intraday("AAPL_5min_tradingview.csv", ZoneId.of("UTC")).daten
        assertEquals(156, epoche.kerzen.size)
        assertEquals(300, epoche.abstandS)
        assertEquals(minute.first().t, epoche.kerzen.first().t)
        assertEquals(minute.last().close, epoche.kerzen.last().close, 1e-9)
        assertEquals(minute.sumOf { it.volume }, epoche.kerzen.sumOf { it.volume }, 1e-6)
        // ISO mit Versatz, Semikolon und Dezimalkomma; die Zeitzone der Datei spielt wegen des Versatzes keine Rolle
        val iso = intraday("AAPL_15min_tradingview_iso_de.csv", ZoneId.of("Asia/Tokyo")).daten
        assertEquals(52, iso.kerzen.size)
        assertEquals(900, iso.abstandS)
        assertEquals(minute.first().t, iso.kerzen.first().t)
        assertEquals(minute.last().close, iso.kerzen.last().close, 1e-9)
        assertEquals(minute.first().open, iso.kerzen.first().open, 1e-9)
    }

    @Test fun ticksWerdenMinutenkerzenUndKaputteZeilenWerdenGemeldet() {
        val e = intraday("AAPL_ticks_firstrate.txt")
        assertTrue(e.daten.ticks)
        assertEquals(1, e.fehler.size)
        assertEquals(101, e.fehler[0].zeile)
        assertEquals("zahl", e.fehler[0].grund)
        assertEquals(60, e.daten.abstandS)
        val zeilen = probe("intraday", "AAPL_ticks_firstrate.txt").decodeToString().lines().filter { it.isNotBlank() && !it.contains("kaputt") }
        assertEquals(zeilen.sumOf { it.split(',')[2].toDouble() }, e.daten.kerzen.sumOf { it.volume }, 1e-6)
        assertTrue(e.daten.kerzen.size in 2..6)
        for (k in e.daten.kerzen) assertTrue(k.low <= k.open && k.low <= k.close && k.high >= k.open && k.high >= k.close)
        assertEquals(ms(2026, 11, 20, 9, 30), e.daten.kerzen.first().t)
    }

    @Test fun zeitpunkteInAllenSchreibweisen() {
        val utc = ZoneId.of("UTC")
        val soll = ms(2026, 11, 20, 9, 30)
        assertEquals(soll, ImportIntraday.zeitMs("2026-11-20T09:30:00-05:00", utc, false))
        assertEquals(soll, ImportIntraday.zeitMs("2026-11-20 09:30:00", ny, false))
        assertEquals(soll, ImportIntraday.zeitMs("20.11.2026 09:30", ny, true))
        assertEquals(soll, ImportIntraday.zeitMs("11/20/2026 09:30:00", ny, false))
        assertEquals(soll, ImportIntraday.zeitMs("2026-11-20T14:30:00Z", ny, false))
        assertEquals(soll, ImportIntraday.zeitMs((soll / 1000).toString(), ny, false))
        assertEquals(soll, ImportIntraday.zeitMs(soll.toString(), ny, false))
        assertEquals(soll + 123, ImportIntraday.zeitMs("2026-11-20 09:30:00.123", ny, false))
        assertNull(ImportIntraday.zeitMs("gestern", ny, false))
        assertNull(ImportIntraday.zeitMs("2026-11-20 25:00:00", ny, false))
    }

    @Test fun reiheImChartAbDemLetztenTagDerDateiUndNachLoeschenWeg() {
        val ordner = kotlin.io.path.createTempDirectory("b36intra").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            assertNull(ImportIntraday.serie("AAPL", Range.D1))
            val s = ImportFormate.oeffnen(ImportFormate.INTRADAY, "AAPL_1min_firstrate.txt", probe("intraday", "AAPL_1min_firstrate.txt"))!!
            val m = s.modell()
            assertTrue(m.bereit)
            assertEquals("FirstRate", m.erkannt)
            assertEquals("AAPL", m.parameter.first { it.id == "symbol" }.wert)
            assertEquals("America/New_York", m.parameter.first { it.id == "zone" }.wert)
            assertEquals("USD", m.parameter.first { it.id == "waehrung" }.wert)
            s.parameter("zone", "Nirgendwo/Stadt")
            assertFalse(s.modell().bereit)
            s.parameter("zone", "America/New_York")
            assertEquals(780, s.speichern())
            assertTrue(ImportIntraday.hat("AAPL"))
            val info = ImportIntraday.info("AAPL")!!
            assertEquals(780, info.anzahl)
            // 1T: nur der letzte Tag der Datei (20.11.), auf 2 Minuten verdichtet
            val (d1, w) = ImportIntraday.serie("AAPL", Range.D1)!!
            assertEquals("USD", w)
            assertEquals(195, d1.candles.size)
            assertEquals(ms(2026, 11, 20, 9, 30), d1.candles.first().t)
            assertEquals(ms(2026, 11, 20, 15, 58), d1.candles.last().t)
            // 1W: beide Tage zu 15 Minuten, 1M: 30 Minuten
            assertEquals(52, ImportIntraday.serie("AAPL", Range.W1)!!.first.candles.size)
            assertEquals(26, ImportIntraday.serie("AAPL", Range.M1)!!.first.candles.size)
            // Verdichten behaelt Eroeffnung, Hoch, Tief, Schluss und Menge
            val roh = intraday("AAPL_1min_firstrate.txt").daten.kerzen.filter { it.t >= ms(2026, 11, 20, 9, 30) }
            val z = d1.candles.first()
            assertEquals(roh[0].open, z.open, 1e-9)
            assertEquals(roh[1].close, z.close, 1e-9)
            assertEquals(maxOf(roh[0].high, roh[1].high), z.high, 1e-9)
            assertEquals(roh[0].volume + roh[1].volume, z.volume, 1e-9)
            // Keine Reihe fuer Zeitraeume mit Tageskerzen
            assertNull(ImportIntraday.serie("AAPL", Range.M3))
            // Neustart und Loeschen
            EigeneImporte.einrichten(ordner)
            assertEquals(195, ImportIntraday.serie("AAPL", Range.D1)!!.first.candles.size)
            EigeneImporte.loeschen(EigeneImporte.Art.INTRADAY, "intra-AAPL")
            assertNull(ImportIntraday.serie("AAPL", Range.D1))
            assertFalse(ImportIntraday.hat("AAPL"))
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun tageswerteGehenInDieEigenenKursdateien() {
        val ordner = kotlin.io.path.createTempDirectory("b36tag").toFile()
        val kurse = kotlin.io.path.createTempDirectory("b36kurse").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            EigeneKurse.einrichten(kurse)
            val csv = "time,open,high,low,close,Volume\n2026-11-17 16:00:00,100,101,99,100.5,1000\n2026-11-18 16:00:00,100.5,102,100,101.5,1200\n2026-11-19 16:00:00,101.5,103,101,102.5,900\n"
            val s = ImportFormate.oeffnen(ImportFormate.INTRADAY, "ZZZ_daily.csv", csv.toByteArray())!!
            assertTrue(s.modell().summe.any { it.contains("Kursdateien") })
            assertEquals(3, s.speichern())
            assertTrue(EigeneKurse.hat("ZZZ"))
            assertEquals(3, EigeneKurse.reihe("ZZZ").size)
            assertFalse(ImportIntraday.hat("ZZZ"))
        } finally {
            EigeneKurse.einrichten(null)
            ordner.deleteRecursively(); kurse.deleteRecursively()
        }
    }

    @Test fun formatErkennungFuerOptionenUndIntraday() {
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.erkennen("x.csv", probe("optionen", "cboe_eod_AAPL.csv")))
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.erkennen("x.csv", probe("optionen", "orats_strikes_AAPL.csv")))
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.erkennen("x.csv", probe("optionen", "databento_ohlcv_AAPL.csv")))
        assertEquals(ImportFormate.INTRADAY, ImportFormate.erkennen("x.csv", probe("intraday", "AAPL_5min_tradingview.csv")))
        assertEquals(ImportFormate.INTRADAY, ImportFormate.erkennen("x.txt", probe("intraday", "AAPL_1min_firstrate.txt")))
    }
}
