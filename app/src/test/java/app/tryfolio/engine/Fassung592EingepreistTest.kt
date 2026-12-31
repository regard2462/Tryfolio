package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import kotlin.math.sin

// Version 5.92: „Im Preis?“ (priced in?). Estimate from history, classification today, series for the estimate, futures curve,
// dated signals and the reader of the EIA futures tables, without network with small examples.
class Fassung592EingepreistTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // Deterministic noise between -1 and 1.
    private fun isOpinionNoise(i: Int) = sin(i * 12.9898 + 78.233) * 43758.5453 % 1.0

    // Weeks from 2010 with y = monthly pattern + steigung * x + staerke * noise.
    private fun pointsOf(n: Int, steigung: Double, staerke: Double, saison: Boolean = true): List<Eingepreist.Punkt> {
        val start = dayOf("2010-01-01")
        return (0 until n).map { i ->
            val t = start + 7L * i
            val x = 10 * sin(i / 9.0)
            val monat = LocalDate.ofEpochDay(t).monthValue
            val muster = if (saison) (if (monat in 6..8) 20.0 else -5.0) else 0.0
            Eingepreist.Punkt(t, x, muster + steigung * x + staerke * isOpinionNoise(i))
        }
    }

    // ------------------------------------------------------------ Estimation

    @Test fun estimationFindsSlopeAndMonthlyPattern() {
        val s = Eingepreist.estimateFromPoints(pointsOf(600, -1.0, 2.0), saison = true, vorzeichen = -1)!!
        assertEquals(-1.0, s.steigung, 0.05)
        assertTrue(s.r2 > 0.8)
        assertEquals(Eingepreist.Staerke.DEUTLICH, s.staerke)
        // Summer is 25 higher than winter
        assertEquals(25.0, s.expectedOnes(0.0, 7) - s.expectedOnes(0.0, 1), 0.5)
        assertEquals(600, s.n)
    }

    @Test fun withoutSeasonPatternWouldBeNoise() {
        // Without month axes x explains only a small part, because the summer pattern remains as residual
        val mit = Eingepreist.estimateFromPoints(pointsOf(600, -1.0, 2.0), saison = true, vorzeichen = -1)!!
        val ohne = Eingepreist.estimateFromPoints(pointsOf(600, -1.0, 2.0), saison = false, vorzeichen = -1)!!
        assertTrue(ohne.r2 < mit.r2)
    }

    @Test fun weakOrWrongRelationship() {
        assertEquals(Eingepreist.Staerke.KEINE, Eingepreist.estimateFromPoints(pointsOf(600, -0.1, 10.0), true, -1)!!.staerke)
        // Right strength, wrong direction: no relationship
        assertEquals(Eingepreist.Staerke.KEINE, Eingepreist.estimateFromPoints(pointsOf(600, 1.0, 2.0), true, -1)!!.staerke)
        assertEquals(Eingepreist.Staerke.DEUTLICH, Eingepreist.estimateFromPoints(pointsOf(600, 1.0, 2.0), true, 0)!!.staerke)
        assertEquals(Eingepreist.Staerke.SCHWACH, Eingepreist.strengthOf(0.2, -1.0, -1))
        assertEquals(Eingepreist.Staerke.MITTEL, Eingepreist.strengthOf(0.3, -1.0, -1))
        // Too few points
        assertNull(Eingepreist.estimateFromPoints(pointsOf(50, -1.0, 2.0), true, -1))
    }

    @Test fun outliersAreCapped() {
        // A few extreme weeks (like the negative oil price 2020) must not flip the slope
        val p = pointsOf(600, -1.0, 2.0, saison = false).mapIndexed { i, q -> if (i in 300..305) q.copy(x = 500.0, y = 900.0) else q }
        val s = Eingepreist.estimateFromPoints(p, saison = false, vorzeichen = -1)!!
        assertTrue(s.steigung < -0.5)
        assertNotEquals(Eingepreist.Staerke.KEINE, s.staerke)
        assertTrue(s.xMax < 500)
    }

    private fun assertNotEquals(a: Any, b: Any) = assertFalse(a == b)

    // ------------------------------------------------------------ Classification

    @Test fun classificationToday() {
        val s = Eingepreist.estimateFromPoints(pointsOf(600, -1.0, 2.0, saison = false), saison = false, vorzeichen = -1)!!
        val t = dayOf("2026-10-28")
        // Expected at x = -5: about +5. Market shows 5: fits, green
        val passt = Eingepreist.classify(s, -5.0, s.expectedOnes(-5.0, 10), t)
        assertEquals(Eingepreist.Urteil.PASST, passt.urteil)
        assertEquals(Fruehwarnung.Ampel.GRUEN, passt.ampel)
        assertEquals(50.0, passt.perzentil, 10.0)
        // Market clearly higher than usual: unusual, red
        val hoch = Eingepreist.classify(s, -5.0, s.expectedOnes(-5.0, 10) + 30, t)
        assertEquals(Eingepreist.Urteil.HOEHER, hoch.urteil)
        assertEquals(Fruehwarnung.Ampel.ROT, hoch.ampel)
        assertEquals(30.0, hoch.rest, 1e-9)
        // Somewhat lower: yellow
        val tief = Eingepreist.classify(s, -5.0, s.expectedOnes(-5.0, 10) + s.reste[s.reste.size / 10], t)
        assertEquals(Eingepreist.Urteil.TIEFER, tief.urteil)
        assertEquals(Fruehwarnung.Ampel.GELB, tief.ampel)
        // Without relationship no traffic light
        val keine = Eingepreist.classify(Eingepreist.estimateFromPoints(pointsOf(600, -0.1, 10.0), true, -1)!!, 0.0, 0.0, t)
        assertEquals(Eingepreist.Urteil.UNKLAR, keine.urteil)
        assertNull(keine.ampel)
    }

    // ------------------------------------------------------------ Series

    // Weekly series over seven years: 10 more every year.
    private fun inventorySeries(): List<Pair<Long, Double>> {
        val ende = LocalDate.parse("2026-10-23")
        return (0 until 7 * 52).map { w -> val d = ende.minusWeeks(w.toLong()); d.toEpochDay() to 400.0 + 10 * (d.year - 2019) }.reversed()
    }

    @Test fun deviationsLikeTheSignal() {
        val r = inventorySeries()
        val a = Eingepreist.deviationsFromAverage(r)
        assertEquals(Fruehindikatoren.storageOf(Fruehindikatoren.ROHOEL, r)!!.abweichung!!, a.last().second, 1e-9)
        // The first years do not have three previous years
        assertTrue(a.first().first >= dayOf("2022-10-01"))
        val p = Eingepreist.deviationsFromAverage(r, punkte = true)
        assertEquals(30.0, p.last().second, 1e-9)
    }

    @Test fun risesAndYearComparisonsLikeSignals() {
        val antraege = (0 until 120).map { i -> dayOf("2024-01-06") + 7L * i to 200_000.0 + 1_000.0 * (i % 30) }
        assertEquals(Fruehindikatoren.initialClaimsSignal(antraege)!!.abweichung!!, Eingepreist.increases(antraege).last().second, 1e-9)
        val tage = (0 until 800).map { i -> dayOf("2024-08-01") + i to 2_000_000.0 + 1_000.0 * i + 50_000.0 * ((i % 7) / 6) }
        assertEquals(Fruehindikatoren.airPassengerSignal(tage)!!.abweichung!!, Eingepreist.yearOverYearChanges(tage).last().second, 1e-9)
    }

    @Test fun priceAgainstAverageHighAndRelative() {
        val r = (0 until 120).map { i -> dayOf("2024-01-05") + 7L * i to if (i < 119) 100.0 else 110.0 }
        assertEquals((110.0 / (100.0 + 10.0 / 53) - 1) * 100, Eingepreist.versusAverage(r).last().second, 1e-9)
        val zins = (0 until 120).map { i -> dayOf("2024-01-05") + 7L * i to if (i == 80) 5.0 else 4.0 }
        assertEquals(-1.0, Eingepreist.belowHigh(zins).last().second, 1e-9)
        val a = (0 until 60).map { i -> dayOf("2024-01-05") + 7L * i to 100.0 * (1 + 0.01 * i) }
        val b = (0 until 60).map { i -> dayOf("2024-01-05") + 7L * i to 100.0 }
        assertEquals((1.59 / 1.07 - 1) * 100, Eingepreist.relativeToMean(a, b, 364).last().second, 1e-9)
    }

    @Test fun pairingTakesLastValueBefore() {
        val x = listOf(dayOf("2024-01-05") to 1.0, dayOf("2024-01-12") to 2.0)
        val y = listOf(dayOf("2024-01-04") to 10.0, dayOf("2024-01-11") to 20.0)
        val p = Eingepreist.pairSeries(x, y, 3)
        assertEquals(listOf(10.0, 20.0), p.map { it.y })
        assertTrue(Eingepreist.pairSeries(x, y, 0).isEmpty())
    }

    // ------------------------------------------------------------ Futures curve

    @Test fun contractsAndCurve() {
        val k = Eingepreist.futuresContracts("CL", "NYM", 2026, 11, 4)
        assertEquals(listOf("CLX26.NYM", "CLZ26.NYM", "CLF27.NYM", "CLG27.NYM"), k.map { it.symbol })
        val jetzt = 1_793_160_000_000L
        fun c(v: Double, t: Long = jetzt) = listOf(Candle(t, v, v, v, v))
        // November expired (last price a week old), then four fresh contracts
        val kerzen = mapOf(
            "CLX26.NYM" to c(99.0, jetzt - 7 * 86_400_000L), "CLZ26.NYM" to c(102.83), "CLF27.NYM" to c(101.06),
            "CLG27.NYM" to c(99.04), "CLH27.NYM" to c(96.83),
        )
        val kurve = Eingepreist.curveFor(Eingepreist.futuresContracts("CL", "NYM", 2026, 11, 5), kerzen)
        assertEquals(listOf("CLZ26.NYM", "CLF27.NYM", "CLG27.NYM", "CLH27.NYM"), kurve.map { it.first.symbol })
        // Backwardation: near contract more expensive, about 24 % a year
        assertEquals(kotlin.math.ln(102.83 / 96.83) * 400, Eingepreist.curveSpread(kurve)!!, 1e-9)
        assertNull(Eingepreist.curveSpread(kurve.take(3)))
        // Contango in gas in autumn: negative
        assertTrue(Eingepreist.spreadOf(2.8, 3.5, 3)!! < 0)
        assertNull(Eingepreist.spreadOf(-37.6, 20.0, 3))
    }

    @Test fun inventoryVsCurveEndToEnd() {
        // Stocks and spread over 20 years: tight stocks, steep curve
        val start = LocalDate.parse("2004-01-02")
        val lager = (0 until 20 * 52).map { w ->
            val d = start.plusWeeks(w.toLong())
            d.toEpochDay() to 400.0 + 30 * sin(w / 15.0)
        }
        val abw = Eingepreist.deviationsFromAverage(lager).toMap()
        val tabelle = lager.map { (t, _) ->
            val a = abw[t] ?: 0.0
            val spanne = -1.0 * a + 2 * isOpinionNoise(t.toInt())
            val f1 = 80.0
            t to doubleArrayOf(f1, f1, f1, f1 / kotlin.math.exp(spanne * 3 / 1200))
        }
        val heute = lager.last().first
        val kurve = (0 until 4).map { i -> Eingepreist.Kontrakt(2024, 1 + i, "CL") to 80.0 * (1 - 0.01 * i) }
        val ip = Fruehindikatoren.rankInPriceAndStorage(Fruehindikatoren.ROHOEL, lager, tabelle, kurve, heute)!!
        assertEquals(Fruehindikatoren.Mass.KURVE, ip.mass)
        assertEquals(-1.0, ip.einordnung.schaetzung.steigung, 0.1)
        assertEquals(Eingepreist.Staerke.DEUTLICH, ip.einordnung.schaetzung.staerke)
        assertEquals("CL", ip.markt)
    }

    // ------------------------------------------------------------ Dated signals

    private fun candlesFor(vararg werte: Double, ab: Long = dayOf("2026-01-05")): List<Candle> =
        werte.mapIndexed { i, v -> Candle((ab + i) * 86_400_000L, v, v, v, v) }

    @Test fun sinceSignalAgainstIndex() {
        val aktie = candlesFor(100.0, 105.0, 120.0)
        val index = candlesFor(100.0, 100.0, 102.0)
        val (mehr, tage) = Eingepreist.seit(aktie, index, dayOf("2026-01-05") * 86_400_000L + 3_600_000L)!!
        assertEquals(1.2 / 1.02 - 1, mehr, 1e-12)
        assertEquals(2, tage)
        // Without index the simple return
        assertEquals(0.2, Eingepreist.seit(aktie, null, dayOf("2026-01-05") * 86_400_000L)!!.first, 1e-12)
        assertNull(Eingepreist.seit(aktie, index, dayOf("2026-02-01") * 86_400_000L))
    }

    @Test fun runAndGuideValue() {
        val zeit = dayOf("2026-01-05") * 86_400_000L
        val idx = candlesFor(100.0, 100.0)
        // Without earlier cases reference value 10 %: 18 % run is a large part
        val gross = Eingepreist.priorRun(candlesFor(100.0, 118.0), idx, zeit, 1)!!
        assertEquals(Eingepreist.Lauf.GROSSTEIL, gross.lauf)
        assertEquals(Fruehwarnung.Ampel.GRUEN, gross.ampel)
        assertNull(gross.schnitt)
        assertEquals(Eingepreist.Lauf.TEIL, Eingepreist.priorRun(candlesFor(100.0, 105.0), idx, zeit, 1)!!.lauf)
        assertEquals(Eingepreist.Lauf.WENIG, Eingepreist.priorRun(candlesFor(100.0, 101.0), idx, zeit, 1)!!.lauf)
        assertEquals(Eingepreist.Lauf.GEGEN, Eingepreist.priorRun(candlesFor(100.0, 90.0), idx, zeit, 1)!!.lauf)
        // Downgrade: 9 % fallen counts in the signal direction
        assertEquals(Eingepreist.Lauf.GROSSTEIL, Eingepreist.priorRun(candlesFor(100.0, 91.0), idx, zeit, -1)!!.lauf)
        // With five earlier cases of 20 % on average: 10 % are only a part
        val frueher = listOf(0.2, 0.25, 0.15, 0.2, 0.2)
        val teil = Eingepreist.priorRun(candlesFor(100.0, 110.0), idx, zeit, 1, frueher)!!
        assertEquals(Eingepreist.Lauf.TEIL, teil.lauf)
        assertEquals(0.2, teil.schnitt!!, 1e-12)
        assertEquals(5, teil.n)
        // Earlier cases without lead
        val ohne = Eingepreist.priorRun(candlesFor(100.0, 104.0), idx, zeit, 1, listOf(0.01, -0.02, 0.0, -0.01, 0.01))!!
        assertEquals(Eingepreist.Lauf.OHNE_VORSPRUNG, ohne.lauf)
        assertNull(ohne.ampel)
    }

    @Test fun earlierSignalsAfterSixMonths() {
        val aktie = (0 until 300).map { i -> Candle((dayOf("2025-01-01") + i) * 86_400_000L, 0.0, 0.0, 0.0, 100.0 + i) }
        val zeiten = listOf(dayOf("2025-01-01") * 86_400_000L, dayOf("2025-01-01") * 86_400_000L + 3_600_000L, dayOf("2025-10-01") * 86_400_000L)
        // Same day counts once, the late signal does not have six months yet
        val f = Eingepreist.previousMoves(aktie, null, zeiten)
        assertEquals(1, f.size)
        assertEquals(226.0 / 100.0 - 1, f[0], 1e-12)
    }

    // ------------------------------------------------------------ sources and readers

    @Test fun urlsAndHosts() {
        for (u in listOf(Fruehindikatoren.EIA_FUTURES_OEL, Fruehindikatoren.EIA_FUTURES_GAS)) {
            assertEquals("fruehsignale", Quellenbuendel.sourceForHost(java.net.URI(u).host))
        }
        assertEquals("fruehsignale", Quellenbuendel.sourceForHost(java.net.URI(Fruehindikatoren.agsiRangeUrl(LocalDate.parse("2016-01-01"), LocalDate.parse("2026-10-28"), 2)).host))
        assertEquals("https://fred.stlouisfed.org/graph/fredgraph.csv?id=DGS2&cosd=1976-01-01", Fruehindikatoren.fredUrl(LocalDate.parse("1976-01-01"), "DGS2"))
        assertEquals(3, Fruehindikatoren.agsiPageCount("""{"last_page":3,"data":[]}"""))
        assertEquals(1, Fruehindikatoren.agsiPageCount("kein json"))
        assertEquals("ZS=F", Fruehindikatoren.grainKey("zs=f"))
        assertEquals("ZC=F", Fruehindikatoren.grainKey("CL=F"))
        assertEquals(listOf(Fruehindikatoren.DUERRE), Fruehindikatoren.relatedStocks(null, "", "ZS=F"))
    }

    // BIFF8 record: type, length, data
    private fun sentenceOrRate(typ: Int, daten: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + daten.size).order(ByteOrder.LITTLE_ENDIAN).putShort(typ.toShort()).putShort(daten.size.toShort()).put(daten).array()

    private fun le(n: Int, f: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
    private fun bof(art: Int) = sentenceOrRate(0x0809, le(16) { putShort(0x0600); putShort(art.toShort()) })
    private fun eof() = sentenceOrRate(0x000A, ByteArray(0))
    private fun numberFrom(z: Int, s: Int, v: Double) = sentenceOrRate(0x0203, le(14) { putShort(z.toShort()); putShort(s.toShort()); putShort(0); putDouble(v) })

    // OLE2 wrapper with a stream "Workbook" in normal 512-byte sectors (stream at least 4096 bytes).
    private fun ole(strom: ByteArray): ByteArray {
        val daten = strom.copyOf(((strom.size + 511) / 512) * 512)
        val n = daten.size / 512
        val kopf = le(512) {
            putInt(0xE011CFD0.toInt()); putInt(0xE11AB1A1.toInt())
            position(0x18); putShort(0x3E); putShort(3); putShort(0xFFFE.toShort()); putShort(9); putShort(6)
            position(0x2C); putInt(1); putInt(1); putInt(0); putInt(4096); putInt(-2); putInt(0); putInt(-2); putInt(0)
            putInt(0)
            for (k in 1 until 109) putInt(-1)
        }
        val fat = le(512) {
            putInt(-3); putInt(-2)
            for (k in 0 until n) putInt(if (k == n - 1) -2 else 3 + k)
            while (hasRemaining()) putInt(-1)
        }
        fun entryFor(name: String, typ: Int, start: Int, groesse: Int) = le(128) {
            val b = name.toByteArray(Charsets.UTF_16LE)
            put(b); position(64); putShort((b.size + 2).toShort()); put(typ.toByte())
            position(116); putInt(start); putInt(groesse)
        }
        val verzeichnis = entryFor("Root Entry", 5, -2, 0) + entryFor("Workbook", 2, 2, strom.size) + ByteArray(256)
        return kopf + fat + verzeichnis + daten
    }

    @Test fun eiaFuturesTable() {
        // Like PET_PRI_FUT_S1_W.xls: contents sheet, then crude oil with four contracts (the third is missing in one row)
        val buch = bof(0x0005) + eof() +
            bof(0x0010) + numberFrom(6, 4, 4.0) + eof() +
            bof(0x0010) + numberFrom(3, 0, 45_380.0) + numberFrom(3, 1, 82.02) + numberFrom(3, 2, 81.41) + numberFrom(3, 3, 80.77) + numberFrom(3, 4, 80.05) +
            numberFrom(4, 0, 45_387.0) + numberFrom(4, 1, 85.56) + numberFrom(4, 2, 84.71) + numberFrom(4, 4, 82.92) + eof() +
            bof(0x0010) + numberFrom(3, 0, 45_387.0) + numberFrom(3, 1, 2.763) + eof()
        val datei = ole(buch + ByteArray(4_300 - buch.size))
        val t = XlsLeser.tableOf(datei, 1)
        assertEquals(2, t.size)
        assertEquals(dayOf("2024-04-05"), t[1].first)
        assertEquals(85.56, t[1].second[0], 1e-12)
        assertTrue(t[1].second[2].isNaN())
        assertEquals(82.92, t[1].second[3], 1e-12)
        assertEquals(2, Eingepreist.spreadSeries(t).size)
        assertEquals(2.763, XlsLeser.tableOf(datei, 2)[0].second[0], 1e-12)
        assertTrue(XlsLeser.tableOf(datei, 9).isEmpty())
        // Too few rows for the plausibility check
        assertFalse(Fruehindikatoren.isFuturesContractPlausible(Fruehindikatoren.TERMIN.getValue(Fruehindikatoren.ROHOEL), t))
        val lang = (0 until 200).map { i -> (19_000L + 7 * i) to doubleArrayOf(80.0, 79.0, 78.0, 77.0) }
        assertTrue(Fruehindikatoren.isFuturesContractPlausible(Fruehindikatoren.TERMIN.getValue(Fruehindikatoren.ROHOEL), lang))
        assertFalse(Fruehindikatoren.isFuturesContractPlausible(Fruehindikatoren.TERMIN.getValue(Fruehindikatoren.BENZIN), lang))
    }
}
