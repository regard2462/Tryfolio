package app.tryfolio.market

import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Klasse
import app.tryfolio.engine.XlsLeser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate

// EIA spot prices as fallback behind Yahoo: mapping, addresses, daily values, price, weeks and months, cache
// and place in the ranking. The Excel file is invented and built in the test, no network.
class Fassung0112EiaSpotTest {

    // ------------------------------------------------------------ Building an Excel file (BIFF8 in OLE2)

    private fun sentenceOrRate(typ: Int, daten: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + daten.size).order(ByteOrder.LITTLE_ENDIAN).putShort(typ.toShort()).putShort(daten.size.toShort()).put(daten).array()

    private fun le(n: Int, f: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
    private fun bof(art: Int) = sentenceOrRate(0x0809, le(16) { putShort(0x0600); putShort(art.toShort()) })
    private fun eof() = sentenceOrRate(0x000A, ByteArray(0))
    private fun numberFrom(z: Int, s: Int, v: Double) = sentenceOrRate(0x0203, le(14) { putShort(z.toShort()); putShort(s.toShort()); putShort(0); putDouble(v) })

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

    private fun excelFixture(tag: String) = LocalDate.parse(tag).toEpochDay() + 25_569L

    // File with one contents sheet and the data sheet (date in column 0, price in column 1); rows as day and price
    private fun fileOf(zeilen: List<Pair<String, Double>>): ByteArray {
        var buch = bof(0x0005) + eof() + bof(0x0010) + numberFrom(3, 1, 7.0) + eof() + bof(0x0010)
        zeilen.forEachIndexed { i, (t, p) -> buch += numberFrom(3 + i, 0, excelFixture(t).toDouble()) + numberFrom(3 + i, 1, p) }
        buch += eof()
        return ole(buch + ByteArray(maxOf(0, 4_200 - buch.size)))
    }

    private val ZEILEN = listOf(
        "2026-11-16" to 80.0, "2026-11-17" to 81.0, "2026-11-18" to 82.5, "2026-11-19" to -5.0,
        "2026-11-20" to 83.0, "2026-11-23" to 84.0, "2026-11-24" to 86.0, "2026-12-01" to 90.0,
    )

    private fun dayOf(t: String) = LocalDate.parse(t).toEpochDay()

    // ------------------------------------------------------------ Mapping, addresses, daily values

    @Test fun seriesForTickers() {
        assertEquals("RWTCd", EiaSpotKurse.seriesOf("CL=F")?.datei)
        assertEquals("RBRTEd", EiaSpotKurse.seriesOf("bz=f")?.datei)
        assertEquals("ng", EiaSpotKurse.seriesOf("NG=F")?.pfad)
        for (s in listOf("GC=F", "AAPL", "HO=F", "", "CL", "SAP.DE")) assertNull(s, EiaSpotKurse.seriesOf(s))
    }

    @Test fun addressesOf() {
        assertEquals("https://www.eia.gov/dnav/pet/hist_xls/RWTCd.xls", EiaSpotKurse.addressFrom(EiaSpotKurse.seriesOf("CL=F")!!))
        assertEquals("https://www.eia.gov/dnav/pet/hist_xls/RBRTEd.xls", EiaSpotKurse.addressFrom(EiaSpotKurse.seriesOf("BZ=F")!!))
        assertEquals("https://www.eia.gov/dnav/ng/hist_xls/RNGWHHDd.xls", EiaSpotKurse.addressFrom(EiaSpotKurse.seriesOf("NG=F")!!))
    }

    @Test fun dailyValuesWithoutNegativeAndNull() {
        val k = EiaSpotKurse.candlesFor(listOf(5L to 2.0, 3L to 1.0, 4L to -37.0, 6L to 0.0, 7L to Double.NaN))
        assertEquals(listOf(3L, 5L), k.map { it.t / 86_400_000L })
        assertEquals(listOf(1.0, 2.0), k.map { it.close })
        assertTrue(k.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    @Test fun priceFromLastTwoDays() {
        val k = EiaSpotKurse.candlesFor(XlsLeser.seriesOf(fileOf(ZEILEN)))
        val jetzt = dayOf("2026-12-03") * 86_400_000L
        val q = EiaSpotKurse.quote("BZ=F", k, jetzt)!!
        assertEquals(90.0, q.price, 1e-9)
        assertEquals(86.0, q.prevClose, 1e-9)
        assertEquals("EIA Spot", q.exchange)
        assertEquals("CLOSED", q.marketState)
        assertEquals("USD", q.nativeCurrency)
        // Time of the price is the day of the value, not the fetch
        assertEquals(dayOf("2026-12-01") * 86_400_000L, q.marketTime)
        assertNull(EiaSpotKurse.quote("CL=F", emptyList(), jetzt))
    }

    // ------------------------------------------------------------ Source

    private class Netz(var bytes: ByteArray?) {
        var abrufe = 0
        val adressen = ArrayList<String>()
        suspend fun fetchOrGet(url: String): ByteArray? { abrufe++; adressen += url; return bytes }
    }

    @Test fun sourceAnswersOnlyForOilAndGas() = runBlocking {
        val netz = Netz(fileOf(ZEILEN))
        val q = EiaQuelle(netz::fetchOrGet) { dayOf("2026-12-03") * 86_400_000L }
        val m = q.pricesOf(listOf("CL=F", "AAPL", "GC=F", "NG=F"))
        assertEquals(setOf("CL=F", "NG=F"), m.keys)
        assertEquals(90.0, m.getValue("CL=F").price, 1e-9)
        // Two files, one request each; AAPL and GC=F fetch nothing
        assertEquals(listOf("RWTCd", "RNGWHHDd"), netz.adressen.map { it.substringAfterLast('/').removeSuffix(".xls") })
        assertTrue(q.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(2, netz.abrufe)
    }

    @Test fun fileIsKeptSixHours() = runBlocking {
        var jetzt = dayOf("2026-12-03") * 86_400_000L
        val netz = Netz(fileOf(ZEILEN))
        val q = EiaQuelle(netz::fetchOrGet) { jetzt }
        q.pricesOf(listOf("CL=F")); q.pricesOf(listOf("CL=F")); q.candlesFor("CL=F", "1mo", "1d")
        assertEquals(1, netz.abrufe)
        jetzt += 5 * 3_600_000L
        q.pricesOf(listOf("CL=F"))
        assertEquals(1, netz.abrufe)
        jetzt += 2 * 3_600_000L
        q.pricesOf(listOf("CL=F"))
        assertEquals(2, netz.abrufe)
    }

    @Test fun failureIsNotRetriedForHalfAnHour() = runBlocking {
        var jetzt = dayOf("2026-12-03") * 86_400_000L
        val netz = Netz(null)
        val q = EiaQuelle(netz::fetchOrGet) { jetzt }
        assertTrue(q.pricesOf(listOf("BZ=F")).isEmpty())
        assertTrue(q.pricesOf(listOf("BZ=F")).isEmpty())
        assertEquals(1, netz.abrufe)
        jetzt += 31 * 60_000L
        netz.bytes = fileOf(ZEILEN)
        assertEquals(90.0, q.pricesOf(listOf("BZ=F")).getValue("BZ=F").price, 1e-9)
        assertEquals(2, netz.abrufe)
    }

    @Test fun noExcelFileGivesEmpty() = runBlocking {
        val q = EiaQuelle(Netz("<html>Service unavailable</html>".toByteArray())::fetchOrGet) { 0L }
        assertTrue(q.pricesOf(listOf("CL=F")).isEmpty())
        assertTrue(q.candlesFor("CL=F", "1y", "1d").candles.isEmpty())
    }

    @Test fun candlesDaysWeeksMonths() = runBlocking {
        val q = EiaQuelle(Netz(fileOf(ZEILEN))::fetchOrGet) { dayOf("2026-12-03") * 86_400_000L }
        // The negative value of 19.11. is missing, seven daily values remain
        assertEquals(7, q.candlesFor("BZ=F", "max", "1d").candles.size)
        val wochen = q.candlesFor("BZ=F", "max", "1wk").candles
        assertEquals(3, wochen.size)
        assertEquals(83.0, wochen[0].close, 1e-9)
        val monate = q.candlesFor("BZ=F", "max", "1mo").candles
        assertEquals(listOf(86.0, 90.0), monate.map { it.close })
        val zwischen = q.candlesInRange("BZ=F", dayOf("2026-11-20") * 86_400_000L, dayOf("2026-11-24") * 86_400_000L, "1d").candles
        assertEquals(listOf(83.0, 84.0, 86.0), zwischen.map { it.close })
        // No intraday course
        assertTrue(q.candlesFor("BZ=F", "1d", "5m").candles.isEmpty())
        assertTrue(q.candlesFor("AAPL", "1y", "1d").candles.isEmpty())
    }

    // ------------------------------------------------------------ Ranking

    @Test fun placeInTheRanking() {
        val kurs = Quellenrang.sourcePriority(Datenart.KURS, Klasse.ROHSTOFF).map { it.quelle }
        assertEquals(listOf("yahoo", "eia", "eigene"), kurs)
        assertEquals(listOf("yahoo", "eia", "pinksheet", "eigene"), Quellenrang.sourcePriority(Datenart.HISTORIE_TAGE, Klasse.ROHSTOFF).map { it.quelle })
        // Other classes and the intraday band stay without EIA
        for (k in Klasse.values().filter { it != Klasse.ROHSTOFF }) {
            assertTrue(k.name, Quellenrang.sourcePriority(Datenart.KURS, k).none { it.quelle == "eia" })
        }
        assertTrue(Quellenrang.sourcePriority(Datenart.HISTORIE_INTRADAY, Klasse.ROHSTOFF).none { it.quelle == "eia" })
        val kette = Quellenrang.chainOf(Datenart.KURS, strikt = true)
        assertTrue(kette.indexOf("yahoo") < kette.indexOf("eia") && kette.indexOf("eia") < kette.indexOf("eigene"))
    }

    @Test fun shownAsEiaSpotWithCloseOnly() {
        assertEquals("eia", Quellenrang.sourceByDisplayName(EiaSpotKurse.NAME)?.schluessel)
        assertNotNull(Quellenrang.closingPriceSource(EiaSpotKurse.NAME))
        assertEquals("EIA spot", Quellenrang.name("eia", false))
    }
}
