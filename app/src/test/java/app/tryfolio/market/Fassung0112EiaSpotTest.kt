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

// Spotpreise der EIA als Ersatz hinter Yahoo: Zuordnung, Adressen, Tageswerte, Kurs, Wochen und Monate, Zwischenspeicher
// und Platz in der Rangfolge. Die Excel-Datei ist erfunden und im Test aufgebaut, kein Netz.
class Fassung0112EiaSpotTest {

    // ------------------------------------------------------------ Excel-Datei (BIFF8 in OLE2) aufbauen

    private fun satz(typ: Int, daten: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + daten.size).order(ByteOrder.LITTLE_ENDIAN).putShort(typ.toShort()).putShort(daten.size.toShort()).put(daten).array()

    private fun le(n: Int, f: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
    private fun bof(art: Int) = satz(0x0809, le(16) { putShort(0x0600); putShort(art.toShort()) })
    private fun eof() = satz(0x000A, ByteArray(0))
    private fun zahl(z: Int, s: Int, v: Double) = satz(0x0203, le(14) { putShort(z.toShort()); putShort(s.toShort()); putShort(0); putDouble(v) })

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
        fun eintrag(name: String, typ: Int, start: Int, groesse: Int) = le(128) {
            val b = name.toByteArray(Charsets.UTF_16LE)
            put(b); position(64); putShort((b.size + 2).toShort()); put(typ.toByte())
            position(116); putInt(start); putInt(groesse)
        }
        val verzeichnis = eintrag("Root Entry", 5, -2, 0) + eintrag("Workbook", 2, 2, strom.size) + ByteArray(256)
        return kopf + fat + verzeichnis + daten
    }

    private fun excel(tag: String) = LocalDate.parse(tag).toEpochDay() + 25_569L

    // Datei mit einem Inhaltsblatt und dem Datenblatt (Datum in Spalte 0, Preis in Spalte 1); Zeilen als Tag und Preis
    private fun datei(zeilen: List<Pair<String, Double>>): ByteArray {
        var buch = bof(0x0005) + eof() + bof(0x0010) + zahl(3, 1, 7.0) + eof() + bof(0x0010)
        zeilen.forEachIndexed { i, (t, p) -> buch += zahl(3 + i, 0, excel(t).toDouble()) + zahl(3 + i, 1, p) }
        buch += eof()
        return ole(buch + ByteArray(maxOf(0, 4_200 - buch.size)))
    }

    private val ZEILEN = listOf(
        "2026-11-16" to 80.0, "2026-11-17" to 81.0, "2026-11-18" to 82.5, "2026-11-19" to -5.0,
        "2026-11-20" to 83.0, "2026-11-23" to 84.0, "2026-11-24" to 86.0, "2026-12-01" to 90.0,
    )

    private fun tag(t: String) = LocalDate.parse(t).toEpochDay()

    // ------------------------------------------------------------ Zuordnung, Adressen, Tageswerte

    @Test fun reihenZuKuerzeln() {
        assertEquals("RWTCd", EiaSpotKurse.reihe("CL=F")?.datei)
        assertEquals("RBRTEd", EiaSpotKurse.reihe("bz=f")?.datei)
        assertEquals("ng", EiaSpotKurse.reihe("NG=F")?.pfad)
        for (s in listOf("GC=F", "AAPL", "HO=F", "", "CL", "SAP.DE")) assertNull(s, EiaSpotKurse.reihe(s))
    }

    @Test fun adressen() {
        assertEquals("https://www.eia.gov/dnav/pet/hist_xls/RWTCd.xls", EiaSpotKurse.adresse(EiaSpotKurse.reihe("CL=F")!!))
        assertEquals("https://www.eia.gov/dnav/pet/hist_xls/RBRTEd.xls", EiaSpotKurse.adresse(EiaSpotKurse.reihe("BZ=F")!!))
        assertEquals("https://www.eia.gov/dnav/ng/hist_xls/RNGWHHDd.xls", EiaSpotKurse.adresse(EiaSpotKurse.reihe("NG=F")!!))
    }

    @Test fun tageswerteOhneNegativeUndNullWerte() {
        val k = EiaSpotKurse.kerzen(listOf(5L to 2.0, 3L to 1.0, 4L to -37.0, 6L to 0.0, 7L to Double.NaN))
        assertEquals(listOf(3L, 5L), k.map { it.t / 86_400_000L })
        assertEquals(listOf(1.0, 2.0), k.map { it.close })
        assertTrue(k.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    @Test fun kursAusDenLetztenZweiTagen() {
        val k = EiaSpotKurse.kerzen(XlsLeser.reihe(datei(ZEILEN)))
        val jetzt = tag("2026-12-03") * 86_400_000L
        val q = EiaSpotKurse.quote("BZ=F", k, jetzt)!!
        assertEquals(90.0, q.price, 1e-9)
        assertEquals(86.0, q.prevClose, 1e-9)
        assertEquals("EIA Spot", q.exchange)
        assertEquals("CLOSED", q.marketState)
        assertEquals("USD", q.nativeCurrency)
        // Zeit des Kurses ist der Tag des Werts, nicht der Abruf
        assertEquals(tag("2026-12-01") * 86_400_000L, q.marketTime)
        assertNull(EiaSpotKurse.quote("CL=F", emptyList(), jetzt))
    }

    // ------------------------------------------------------------ Quelle

    private class Netz(var bytes: ByteArray?) {
        var abrufe = 0
        val adressen = ArrayList<String>()
        suspend fun holen(url: String): ByteArray? { abrufe++; adressen += url; return bytes }
    }

    @Test fun quelleAntwortetNurFuerOelUndGas() = runBlocking {
        val netz = Netz(datei(ZEILEN))
        val q = EiaQuelle(netz::holen) { tag("2026-12-03") * 86_400_000L }
        val m = q.kurse(listOf("CL=F", "AAPL", "GC=F", "NG=F"))
        assertEquals(setOf("CL=F", "NG=F"), m.keys)
        assertEquals(90.0, m.getValue("CL=F").price, 1e-9)
        // Zwei Dateien, je eine Anfrage; AAPL und GC=F rufen nichts ab
        assertEquals(listOf("RWTCd", "RNGWHHDd"), netz.adressen.map { it.substringAfterLast('/').removeSuffix(".xls") })
        assertTrue(q.kurse(listOf("AAPL")).isEmpty())
        assertEquals(2, netz.abrufe)
    }

    @Test fun dateiWirdSechsStundenGehalten() = runBlocking {
        var jetzt = tag("2026-12-03") * 86_400_000L
        val netz = Netz(datei(ZEILEN))
        val q = EiaQuelle(netz::holen) { jetzt }
        q.kurse(listOf("CL=F")); q.kurse(listOf("CL=F")); q.kerzen("CL=F", "1mo", "1d")
        assertEquals(1, netz.abrufe)
        jetzt += 5 * 3_600_000L
        q.kurse(listOf("CL=F"))
        assertEquals(1, netz.abrufe)
        jetzt += 2 * 3_600_000L
        q.kurse(listOf("CL=F"))
        assertEquals(2, netz.abrufe)
    }

    @Test fun fehlschlagWirdEineHalbeStundeNichtWiederholt() = runBlocking {
        var jetzt = tag("2026-12-03") * 86_400_000L
        val netz = Netz(null)
        val q = EiaQuelle(netz::holen) { jetzt }
        assertTrue(q.kurse(listOf("BZ=F")).isEmpty())
        assertTrue(q.kurse(listOf("BZ=F")).isEmpty())
        assertEquals(1, netz.abrufe)
        jetzt += 31 * 60_000L
        netz.bytes = datei(ZEILEN)
        assertEquals(90.0, q.kurse(listOf("BZ=F")).getValue("BZ=F").price, 1e-9)
        assertEquals(2, netz.abrufe)
    }

    @Test fun keineExcelDateiGibtLeer() = runBlocking {
        val q = EiaQuelle(Netz("<html>Service unavailable</html>".toByteArray())::holen) { 0L }
        assertTrue(q.kurse(listOf("CL=F")).isEmpty())
        assertTrue(q.kerzen("CL=F", "1y", "1d").candles.isEmpty())
    }

    @Test fun kerzenTageWochenMonate() = runBlocking {
        val q = EiaQuelle(Netz(datei(ZEILEN))::holen) { tag("2026-12-03") * 86_400_000L }
        // Der negative Wert vom 19.11. fehlt, sieben Tageswerte bleiben
        assertEquals(7, q.kerzen("BZ=F", "max", "1d").candles.size)
        val wochen = q.kerzen("BZ=F", "max", "1wk").candles
        assertEquals(3, wochen.size)
        assertEquals(83.0, wochen[0].close, 1e-9)
        val monate = q.kerzen("BZ=F", "max", "1mo").candles
        assertEquals(listOf(86.0, 90.0), monate.map { it.close })
        val zwischen = q.kerzenZwischen("BZ=F", tag("2026-11-20") * 86_400_000L, tag("2026-11-24") * 86_400_000L, "1d").candles
        assertEquals(listOf(83.0, 84.0, 86.0), zwischen.map { it.close })
        // Kein Tagesablauf
        assertTrue(q.kerzen("BZ=F", "1d", "5m").candles.isEmpty())
        assertTrue(q.kerzen("AAPL", "1y", "1d").candles.isEmpty())
    }

    // ------------------------------------------------------------ Rangfolge

    @Test fun platzInDerRangfolge() {
        val kurs = Quellenrang.rangfolge(Datenart.KURS, Klasse.ROHSTOFF).map { it.quelle }
        assertEquals(listOf("yahoo", "eia", "eigene"), kurs)
        assertEquals(listOf("yahoo", "eia", "pinksheet", "eigene"), Quellenrang.rangfolge(Datenart.HISTORIE_TAGE, Klasse.ROHSTOFF).map { it.quelle })
        // Andere Klassen und das Tagesband bleiben ohne EIA
        for (k in Klasse.values().filter { it != Klasse.ROHSTOFF }) {
            assertTrue(k.name, Quellenrang.rangfolge(Datenart.KURS, k).none { it.quelle == "eia" })
        }
        assertTrue(Quellenrang.rangfolge(Datenart.HISTORIE_INTRADAY, Klasse.ROHSTOFF).none { it.quelle == "eia" })
        val kette = Quellenrang.kette(Datenart.KURS, strikt = true)
        assertTrue(kette.indexOf("yahoo") < kette.indexOf("eia") && kette.indexOf("eia") < kette.indexOf("eigene"))
    }

    @Test fun anzeigeAlsEiaSpotUndNurSchluss() {
        assertEquals("eia", Quellenrang.quelleZuAnzeige(EiaSpotKurse.NAME)?.schluessel)
        assertNotNull(Quellenrang.schlusskursQuelle(EiaSpotKurse.NAME))
        assertEquals("EIA spot", Quellenrang.name("eia", false))
    }
}
