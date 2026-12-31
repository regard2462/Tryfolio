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

// Import of option chains (CSV and Parquet) and of intraday series (CSV) with their effect on archive and chart.
class Import084OptionenIntradayTest {
    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun liveProbe(ordner: String, name: String) =
        fileOf("src/test/resources/import/$ordner/$name", "../app/src/test/resources/import/$ordner/$name").readBytes()

    private fun asset(name: String) = fileOf("src/main/assets/$name", "../app/src/main/assets/$name")

    @Before fun prepareFor() {
        ImportKern.schemaLeser = { asset(it).readText() }
        ParquetKompression.zstd = null
    }

    @After fun cleanUp() {
        EigeneImporte.setUp(null)
    }

    private fun dayOf(j: Int, m: Int, d: Int) = LocalDate.of(j, m, d).toEpochDay()

    private fun optionsOf(ordner: String, name: String, standard: String = ""): ImportKern.Ergebnis<ImportOptionen.Gelesen> {
        val t = ImportKern.tableOf(liveProbe(ordner, name))
        return ImportOptionen.readFrom(ImportOptionen.previewOf(t)!!, standard)
    }

    // ------------------------------------------------------------ Option chains as CSV

    @Test fun cboeEndOfDayWithBidAskImpliedVolatilityAndOpenInterest() {
        val t = ImportKern.tableOf(liveProbe("optionen", "cboe_eod_AAPL.csv"))
        val v = ImportOptionen.previewOf(t)!!
        assertEquals("Cboe", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.readFrom(v, "")
        assertTrue(e.fehler.isEmpty())
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        assertEquals(listOf(dayOf(2026, 11, 20), dayOf(2026, 11, 19)), a.tage)
        assertEquals(240.1, a.kurse.getValue(dayOf(2026, 11, 20)), 1e-9)
        val k = a.kontrakte.first { it.tag == dayOf(2026, 11, 19) && it.verfall == dayOf(2026, 12, 18) && it.strike == 240.0 && it.call }
        assertTrue(k.bid > 0 && k.ask > k.bid)
        assertTrue(k.iv in 0.2..0.4)
        assertTrue(k.offen > 1000)
        assertEquals(20, a.chainOf(dayOf(2026, 11, 19)).count { it.call } + a.chainOf(dayOf(2026, 11, 19)).count { !it.call } - 0)
    }

    @Test fun oratsCallAndPutInOneRowWithUsDate() {
        val v = ImportOptionen.previewOf(ImportKern.tableOf(liveProbe("optionen", "orats_strikes_AAPL.csv")))!!
        assertEquals("ORATS", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.readFrom(v, "")
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        assertEquals(20, a.kontrakte.count { it.call })
        assertEquals(dayOf(2026, 12, 18), a.kontrakte.first().verfall)
        assertEquals(238.4, a.kurse.getValue(dayOf(2026, 11, 19)), 1e-9)
        // The numbers match the Cboe file of the same chains
        val cboe = optionsOf("optionen", "cboe_eod_AAPL.csv").daten.archive.getValue("AAPL")
        val c = cboe.kontrakte.associateBy { it.keyOf() }
        for (k in a.kontrakte) {
            val x = c.getValue(k.keyOf())
            assertEquals(x.bid, k.bid, 1e-9)
            assertEquals(x.ask, k.ask, 1e-9)
            assertEquals(x.offen, k.offen)
            assertEquals(x.iv, k.iv, 1e-9)
        }
    }

    @Test fun databentoWithOccContractSymbolAndNanoseconds() {
        val v = ImportOptionen.previewOf(ImportKern.tableOf(liveProbe("optionen", "databento_ohlcv_AAPL.csv")))!!
        assertEquals("Databento", v.zuordnung.voreinstellung?.name)
        val e = ImportOptionen.readFrom(v, "")
        val a = e.daten.archive.getValue("AAPL")
        assertEquals(40, a.kontrakte.size)
        val k = a.kontrakte.first { it.verfall == dayOf(2027, 1, 15) && it.strike == 250.0 && !it.call && it.tag == dayOf(2026, 11, 20) }
        assertTrue(k.letzter > 0 && k.volumen > 0)
        assertEquals(dayOf(2026, 11, 20), ImportOptionen.dayFromDate("${dayOf(2026, 11, 20) * 86_400L}000000000"))
        assertEquals(dayOf(2026, 11, 20), ImportOptionen.dayFromDate("${dayOf(2026, 11, 20) * 86_400L}"))
        assertEquals(dayOf(2026, 11, 20), ImportOptionen.dayFromDate("20261120"))
        val occ = ImportOptionen.parseOcc("AAPL  261218C00200000")!!
        assertEquals("AAPL", occ.first)
        assertEquals(dayOf(2026, 12, 18), occ.second)
        assertEquals(true to 200.0, occ.third)
        assertEquals(false to 12.5, ImportOptionen.parseOcc("O:SPY261231P00012500")!!.third)
        assertNull(ImportOptionen.parseOcc("kein symbol"))
    }

    @Test fun brokenRowsWithReasonAndUnderlyingFromFileName() {
        val text = "date,symbol,strike,expiration,type,bid,ask\n2026-11-20,,240,2026-12-18,C,1.0,1.2\nxx,,240,2026-12-18,C,1.0,1.2\n2026-11-20,,0,2026-12-18,C,1,2\n2026-11-20,,250,2026-12-18,X,1,2\n"
        val v = ImportOptionen.previewOf(ImportKern.tableOf(text.toByteArray()))!!
        val e = ImportOptionen.readFrom(v, "ZZZ.US")
        assertEquals(1, e.daten.archive.getValue("ZZZ").kontrakte.size)
        assertEquals(listOf(3 to "datum", 4 to "zahl", 5 to "feld"), e.fehler.map { it.zeile to it.grund })
        assertTrue(ImportOptionen.readFrom(v, "").daten.archive.isEmpty())
    }

    // ------------------------------------------------------------ Parquet

    @Test fun parquetReadsSnappyPlainGzipAndDeltaLikeCsv() {
        val csv = ImportKern.tableOf(liveProbe("optionen", "databento_ohlcv_AAPL.csv"))
        val soll = ImportOptionen.readFrom(ImportOptionen.previewOf(csv)!!, "").daten.archive.getValue("AAPL").kontrakte.associateBy { it.keyOf() }
        for (n in listOf("snappy", "plain", "gzip_v2", "delta")) {
            val p = ImportParquet.readFrom(liveProbe("optionen", "databento_AAPL_$n.parquet"))
            assertEquals(n, 40, p.zeilen.size)
            assertEquals(listOf("ts_event", "rtype", "instrument_id", "close", "volume", "symbol", "bid_px_00", "ask_px_00"), p.kopf)
            assertEquals(n, "2026-11-19T00:00:00Z", p.zeilen[0][0])
            assertEquals(n, "AAPL  261218C00220000", p.zeilen[0][5])
            val t = ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',')
            val e = ImportOptionen.readFrom(ImportOptionen.previewOf(t)!!, "")
            val a = e.daten.archive.getValue("AAPL")
            assertEquals(n, 40, a.kontrakte.size)
            for (k in a.kontrakte) {
                val x = soll.getValue(k.keyOf())
                assertEquals(n, x.letzter, k.letzter, 1e-9)
                assertEquals(n, x.volumen, k.volumen)
            }
            // Bid and ask with null values: every seventh ask row is empty
            assertTrue(n, a.kontrakte.any { it.bid > 0 && it.ask == 0.0 })
            assertTrue(n, a.kontrakte.any { it.bid > 0 && it.ask > 0 })
        }
    }

    @Test fun parquetWithDateColumnsAndSeveralRowGroups() {
        val p = ImportParquet.readFrom(liveProbe("optionen", "orats_AAPL_snappy.parquet"))
        assertEquals(20, p.zeilen.size)
        assertEquals("2026-11-19", p.zeilen[0][p.kopf.indexOf("trade_date")])
        assertEquals("2026-12-18", p.zeilen[0][p.kopf.indexOf("expirDate")])
        val t = ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',')
        val v = ImportOptionen.previewOf(t)!!
        assertEquals("ORATS", v.zuordnung.voreinstellung?.name)
        assertEquals(40, ImportOptionen.readFrom(v, "").daten.archive.getValue("AAPL").kontrakte.size)
    }

    @Test fun parquetWithZstdReportsWhatIsMissingAndReadsWithHook() {
        val b = liveProbe("optionen", "databento_AAPL_zstd.parquet")
        val f = runCatching { ImportParquet.readFrom(b) }.exceptionOrNull() as ParquetFehler
        assertEquals("kompression", f.art)
        assertEquals("ZSTD", f.detail)
        assertNull(ImportFormate.openResource(ImportFormate.OPTIONEN, "x.parquet", b))
        assertEquals("pq.kompression" to "ZSTD", ImportFormate.fehlerGrund)
        // Broken and foreign files
        assertEquals("kein-parquet", (runCatching { ImportParquet.readFrom("PAR1 kaputt PAR1 nicht wirklich".toByteArray()) }.exceptionOrNull() as ParquetFehler).art)
        val abgeschnitten = liveProbe("optionen", "databento_AAPL_snappy.parquet").copyOf(500)
        assertTrue(runCatching { ImportParquet.readFrom(abgeschnitten) }.isFailure)
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.recognize("a.parquet", liveProbe("optionen", "databento_AAPL_snappy.parquet")))
    }

    @Test fun snappyUnpacksLiteralsAndOverlappingCopies() {
        // "abcabcabc" as Snappy: length 9, literal "abc", copy of length 6 with offset 3 (copy 2: 6 bytes, offset 3)
        val b = byteArrayOf(9, (2 shl 2).toByte(), 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), ((6 - 1) shl 2 or 2).toByte(), 3, 0)
        assertEquals("abcabcabc", ImportParquet.snappy(b).decodeToString())
    }

    // ------------------------------------------------------------ Storing and archive

    @Test fun saveMergeAndDeleteChains() {
        val ordner = kotlin.io.path.createTempDirectory("b36opt").toFile()
        try {
            EigeneImporte.setUp(ordner)
            assertNull(ImportOptionen.optionArchive("AAPL"))
            val s = ImportFormate.openResource(ImportFormate.OPTIONEN, "AAPL_chain.csv", liveProbe("optionen", "cboe_eod_AAPL.csv"))!!
            val m = s.modelOf()
            assertTrue(m.bereit)
            assertEquals("Cboe", m.erkannt)
            assertTrue(m.felder.first { it.id == "strike" }.spalte >= 0)
            assertEquals(40, s.persist())
            val a = ImportOptionen.optionArchive("AAPL")!!
            assertEquals(40, a.kontrakte.size)
            assertNotNull(ImportOptionen.optionArchive("aapl.us"))
            assertTrue(ImportOptionen.hasEntry("AAPL"))
            assertNotNull(ImportOptionen.putCall(a.chainOf(a.tage.first())))
            val iv = ImportOptionen.atTheMoneyIv(a.chainOf(a.tage.first()), 240.1)!!
            assertTrue(iv in 0.25..0.35)
            // ORATS file of the same chains: same keys, nothing duplicated
            val s2 = ImportFormate.openResource(ImportFormate.OPTIONEN, "AAPL_orats.csv", liveProbe("optionen", "orats_strikes_AAPL.csv"))!!
            s2.persist()
            assertEquals(40, ImportOptionen.optionArchive("AAPL")!!.kontrakte.size)
            // A file without open interest and without volatility (Databento) does not delete them again
            ImportFormate.openResource(ImportFormate.OPTIONEN, "AAPL_db.csv", liveProbe("optionen", "databento_ohlcv_AAPL.csv"))!!.persist()
            val k = ImportOptionen.optionArchive("AAPL")!!.kontrakte.first { it.tag == dayOf(2026, 11, 20) && it.verfall == dayOf(2026, 12, 18) && it.strike == 240.0 && it.call }
            assertTrue(k.offen > 1000 && k.iv > 0.2 && k.bid > 0 && k.ask > k.bid)
            assertEquals(40, ImportOptionen.optionArchive("AAPL")!!.kontrakte.size)
            // After a restart everything is there, after deleting it is gone
            EigeneImporte.setUp(ordner)
            assertEquals(40, ImportOptionen.optionArchive("AAPL")!!.kontrakte.size)
            EigeneImporte.deleteItem(EigeneImporte.Art.OPTIONEN, "opt-AAPL")
            assertNull(ImportOptionen.optionArchive("AAPL"))
            assertFalse(ImportOptionen.hasEntry("AAPL"))
        } finally {
            ordner.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ Intraday

    private val ny = ZoneId.of("America/New_York")
    private fun ms(j: Int, m: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(j, m, d, h, mi, 0, 0, ny).toInstant().toEpochMilli()

    private fun intraday(name: String, zone: ZoneId = ny): ImportKern.Ergebnis<ImportIntraday.Gelesen> {
        val v = ImportIntraday.previewOf(ImportKern.tableOf(liveProbe("intraday", name)))!!
        return ImportIntraday.readFrom(v, zone)
    }

    @Test fun firstRateWithoutHeaderInNewYorkTime() {
        val v = ImportIntraday.previewOf(ImportKern.tableOf(liveProbe("intraday", "AAPL_1min_firstrate.txt")))!!
        assertTrue(v.kopflos)
        assertEquals("FirstRate", v.zuordnung.voreinstellung?.name)
        val e = ImportIntraday.readFrom(v, ny)
        assertTrue(e.fehler.isEmpty())
        assertEquals(780, e.daten.kerzen.size)
        assertEquals(60, e.daten.abstandS)
        assertFalse(e.daten.ticks)
        assertEquals(ms(2026, 11, 19, 9, 30), e.daten.kerzen.first().t)
        assertEquals(ms(2026, 11, 20, 15, 59), e.daten.kerzen.last().t)
        // 09:30 New York in November is 14:30 UTC
        assertEquals(ZonedDateTime.of(2026, 11, 19, 14, 30, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli(), e.daten.kerzen.first().t)
    }

    @Test fun tradingViewEpochAndIsoOffsetAreSameSeries() {
        val minute = intraday("AAPL_1min_firstrate.txt").daten.kerzen
        val epoche = intraday("AAPL_5min_tradingview.csv", ZoneId.of("UTC")).daten
        assertEquals(156, epoche.kerzen.size)
        assertEquals(300, epoche.abstandS)
        assertEquals(minute.first().t, epoche.kerzen.first().t)
        assertEquals(minute.last().close, epoche.kerzen.last().close, 1e-9)
        assertEquals(minute.sumOf { it.volume }, epoche.kerzen.sumOf { it.volume }, 1e-6)
        // ISO with offset, semicolon and decimal comma; the file's time zone does not matter because of the offset
        val iso = intraday("AAPL_15min_tradingview_iso_de.csv", ZoneId.of("Asia/Tokyo")).daten
        assertEquals(52, iso.kerzen.size)
        assertEquals(900, iso.abstandS)
        assertEquals(minute.first().t, iso.kerzen.first().t)
        assertEquals(minute.last().close, iso.kerzen.last().close, 1e-9)
        assertEquals(minute.first().open, iso.kerzen.first().open, 1e-9)
    }

    @Test fun ticksBecomeMinuteCandlesAndBrokenRowsReported() {
        val e = intraday("AAPL_ticks_firstrate.txt")
        assertTrue(e.daten.ticks)
        assertEquals(1, e.fehler.size)
        assertEquals(101, e.fehler[0].zeile)
        assertEquals("zahl", e.fehler[0].grund)
        assertEquals(60, e.daten.abstandS)
        val zeilen = liveProbe("intraday", "AAPL_ticks_firstrate.txt").decodeToString().lines().filter { it.isNotBlank() && !it.contains("kaputt") }
        assertEquals(zeilen.sumOf { it.split(',')[2].toDouble() }, e.daten.kerzen.sumOf { it.volume }, 1e-6)
        assertTrue(e.daten.kerzen.size in 2..6)
        for (k in e.daten.kerzen) assertTrue(k.low <= k.open && k.low <= k.close && k.high >= k.open && k.high >= k.close)
        assertEquals(ms(2026, 11, 20, 9, 30), e.daten.kerzen.first().t)
    }

    @Test fun timestampsInAllSpellings() {
        val utc = ZoneId.of("UTC")
        val soll = ms(2026, 11, 20, 9, 30)
        assertEquals(soll, ImportIntraday.parseTimeMillis("2026-11-20T09:30:00-05:00", utc, false))
        assertEquals(soll, ImportIntraday.parseTimeMillis("2026-11-20 09:30:00", ny, false))
        assertEquals(soll, ImportIntraday.parseTimeMillis("20.11.2026 09:30", ny, true))
        assertEquals(soll, ImportIntraday.parseTimeMillis("11/20/2026 09:30:00", ny, false))
        assertEquals(soll, ImportIntraday.parseTimeMillis("2026-11-20T14:30:00Z", ny, false))
        assertEquals(soll, ImportIntraday.parseTimeMillis((soll / 1000).toString(), ny, false))
        assertEquals(soll, ImportIntraday.parseTimeMillis(soll.toString(), ny, false))
        assertEquals(soll + 123, ImportIntraday.parseTimeMillis("2026-11-20 09:30:00.123", ny, false))
        assertNull(ImportIntraday.parseTimeMillis("gestern", ny, false))
        assertNull(ImportIntraday.parseTimeMillis("2026-11-20 25:00:00", ny, false))
    }

    @Test fun seriesInChartFromLastFileDayAndGoneAfterDelete() {
        val ordner = kotlin.io.path.createTempDirectory("b36intra").toFile()
        try {
            EigeneImporte.setUp(ordner)
            assertNull(ImportIntraday.seriesFor("AAPL", Range.D1))
            val s = ImportFormate.openResource(ImportFormate.INTRADAY, "AAPL_1min_firstrate.txt", liveProbe("intraday", "AAPL_1min_firstrate.txt"))!!
            val m = s.modelOf()
            assertTrue(m.bereit)
            assertEquals("FirstRate", m.erkannt)
            assertEquals("AAPL", m.parameter.first { it.id == "symbol" }.wert)
            assertEquals("America/New_York", m.parameter.first { it.id == "zone" }.wert)
            assertEquals("USD", m.parameter.first { it.id == "waehrung" }.wert)
            s.parameter("zone", "Nirgendwo/Stadt")
            assertFalse(s.modelOf().bereit)
            s.parameter("zone", "America/New_York")
            assertEquals(780, s.persist())
            assertTrue(ImportIntraday.hasEntry("AAPL"))
            val info = ImportIntraday.info("AAPL")!!
            assertEquals(780, info.anzahl)
            // 1T: only the last day of the file (20.11.), condensed to 2 minutes
            val (d1, w) = ImportIntraday.seriesFor("AAPL", Range.D1)!!
            assertEquals("USD", w)
            assertEquals(195, d1.candles.size)
            assertEquals(ms(2026, 11, 20, 9, 30), d1.candles.first().t)
            assertEquals(ms(2026, 11, 20, 15, 58), d1.candles.last().t)
            // 1W: both days to 15 minutes, 1M: 30 minutes
            assertEquals(52, ImportIntraday.seriesFor("AAPL", Range.W1)!!.first.candles.size)
            assertEquals(26, ImportIntraday.seriesFor("AAPL", Range.M1)!!.first.candles.size)
            // Condensing keeps open, high, low, close and volume
            val roh = intraday("AAPL_1min_firstrate.txt").daten.kerzen.filter { it.t >= ms(2026, 11, 20, 9, 30) }
            val z = d1.candles.first()
            assertEquals(roh[0].open, z.open, 1e-9)
            assertEquals(roh[1].close, z.close, 1e-9)
            assertEquals(maxOf(roh[0].high, roh[1].high), z.high, 1e-9)
            assertEquals(roh[0].volume + roh[1].volume, z.volume, 1e-9)
            // No series for periods with daily candles
            assertNull(ImportIntraday.seriesFor("AAPL", Range.M3))
            // Restart and delete
            EigeneImporte.setUp(ordner)
            assertEquals(195, ImportIntraday.seriesFor("AAPL", Range.D1)!!.first.candles.size)
            EigeneImporte.deleteItem(EigeneImporte.Art.INTRADAY, "intra-AAPL")
            assertNull(ImportIntraday.seriesFor("AAPL", Range.D1))
            assertFalse(ImportIntraday.hasEntry("AAPL"))
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun dailyValuesGoIntoOwnPriceFiles() {
        val ordner = kotlin.io.path.createTempDirectory("b36tag").toFile()
        val kurse = kotlin.io.path.createTempDirectory("b36kurse").toFile()
        try {
            EigeneImporte.setUp(ordner)
            EigeneKurse.setUp(kurse)
            val csv = "time,open,high,low,close,Volume\n2026-11-17 16:00:00,100,101,99,100.5,1000\n2026-11-18 16:00:00,100.5,102,100,101.5,1200\n2026-11-19 16:00:00,101.5,103,101,102.5,900\n"
            val s = ImportFormate.openResource(ImportFormate.INTRADAY, "ZZZ_daily.csv", csv.toByteArray())!!
            assertTrue(s.modelOf().summe.any { it.contains("Kursdateien") })
            assertEquals(3, s.persist())
            assertTrue(EigeneKurse.hasEntry("ZZZ"))
            assertEquals(3, EigeneKurse.seriesOf("ZZZ").size)
            assertFalse(ImportIntraday.hasEntry("ZZZ"))
        } finally {
            EigeneKurse.setUp(null)
            ordner.deleteRecursively(); kurse.deleteRecursively()
        }
    }

    @Test fun formatDetectionForOptionsAndIntraday() {
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.recognize("x.csv", liveProbe("optionen", "cboe_eod_AAPL.csv")))
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.recognize("x.csv", liveProbe("optionen", "orats_strikes_AAPL.csv")))
        assertEquals(ImportFormate.OPTIONEN, ImportFormate.recognize("x.csv", liveProbe("optionen", "databento_ohlcv_AAPL.csv")))
        assertEquals(ImportFormate.INTRADAY, ImportFormate.recognize("x.csv", liveProbe("intraday", "AAPL_5min_tradingview.csv")))
        assertEquals(ImportFormate.INTRADAY, ImportFormate.recognize("x.txt", liveProbe("intraday", "AAPL_1min_firstrate.txt")))
    }
}
