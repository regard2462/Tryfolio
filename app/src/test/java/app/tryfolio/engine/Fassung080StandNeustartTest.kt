package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.market.DepotKurveCodec
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.SichereStandDatei
import app.tryfolio.market.StandSpeicher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.80: after a restart the last state is shown immediately (prices, position values, portfolio curve).
class Fassung080StandNeustartTest {

    private fun temp(): File = File(System.getProperty("java.io.tmpdir"), "tmp-" + System.nanoTime()).also { it.mkdirs() }

    private fun kurve(n: Int, t0: Long = 1_000_000L) =
        Series(List(n) { Candle(t0 + it * 300_000L, 100.0 + it, 100.0 + it, 100.0 + it, 100.0 + it) }, t0, t0 + n * 300_000L)

    @Test fun codecRundlauf() {
        val s = kurve(50)
        val t = DepotKurveCodec.kodieren(s, "k1")
        val b = DepotKurveCodec.lesen(t, "k1")!!
        assertEquals(s.candles, b.candles)
        assertEquals(s.dayStart, b.dayStart)
        assertEquals(s.dayEnd, b.dayEnd)
    }

    @Test fun codecAndererBestandOderKaputtGiltNicht() {
        val t = DepotKurveCodec.kodieren(kurve(10), "k1")
        assertNull(DepotKurveCodec.lesen(t, "k2"))
        assertNull(DepotKurveCodec.lesen("k1~{kaputt", "k1"))
        assertNull(DepotKurveCodec.lesen("ohne tilde", "k1"))
        assertNull(DepotKurveCodec.lesen("k1~{\"s\":0,\"e\":0,\"t\":[1,2],\"c\":[1.0]}", "k1"))
        assertNull(DepotKurveCodec.lesen(DepotKurveCodec.kodieren(kurve(1), "k1"), "k1"))
    }

    @Test fun codecDuennAusBehaeltErstenUndLetztenPunkt() {
        val s = kurve(1500)
        val t = DepotKurveCodec.kodieren(s, "k")
        val b = DepotKurveCodec.lesen(t, "k")!!
        assertEquals(DepotKurveCodec.MAX_PUNKTE, b.candles.size)
        assertEquals(s.candles.first(), b.candles.first())
        assertEquals(s.candles.last(), b.candles.last())
        assertTrue(b.candles.zipWithNext().all { (x, y) -> y.t > x.t })
        // rough size: a good 30 characters per point
        assertTrue(t.length < 600 * 40)
    }

    @Test fun depotKurveUeberlebtNeustartNurFuerGleichenBestand() {
        val dir = temp()
        val a = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        a.depotKurveMerken(Range.D1, "bestand1", kurve(30))
        a.depotKurveMerken(Range.Y1, "bestand1", kurve(40))
        a.standJetztSichern()
        val b = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        assertEquals(30, b.depotKurveGespeichert(Range.D1, "bestand1")!!.candles.size)
        assertEquals(40, b.depotKurveGespeichert(Range.Y1, "bestand1")!!.candles.size)
        assertNull(b.depotKurveGespeichert(Range.M1, "bestand1"))
        assertNull(b.depotKurveGespeichert(Range.D1, "bestand2"))
    }

    @Test fun beschaedigteDepotKurveBleibtOhneFolgen() {
        val dir = temp()
        val a = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        a.depotKurveMerken(Range.D1, "x", kurve(30))
        a.standJetztSichern()
        dir.listFiles()!!.forEach { it.writeBytes(byteArrayOf(0, 1, 2, 3, 10, 9, 9)) }
        val b = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        assertNull(b.depotKurveGespeichert(Range.D1, "x"))
    }

    @Test fun ohneOrdnerBleibtEsImArbeitsspeicherUndStuerztNichtAb() {
        val r = MarketRepository(MarketApi(), CoroutineScope(Job()), null, null)
        r.depotKurveMerken(Range.D1, "x", kurve(5))
        assertNull(r.depotKurveGespeichert(Range.D1, "x"))
        r.beimPause()
    }

    @Test fun gespeicherterKursGibtPositionswertStattEinstand() = runBlocking {
        val dir = temp()
        val st = StandSpeicher(listOf(SichereStandDatei(File(dir, "kurse.txt"))))
        val q = Quote(symbol = "SAP.DE", name = "SAP", price = 150.0, prevClose = 140.0)
        st.schreiben("SAP.DE", Json { allowSpecialFloatingPointValues = true }.encodeToString(q), 12_345L)
        st.sichern()
        val repo = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        val alt = withTimeout(10_000) { repo.altKurse.first { it.isNotEmpty() } }
        val konto = Account(positions = listOf(Position("SAP.DE", "SAP", "SAP.DE", 10.0, 100.0, 1L)))
        // like AppState.valuation: fresh prices (none here) plus stored ones
        val kurse = repo.quotes.value + alt.mapValues { it.value.quote }
        val v = Trading.value(konto, kurse)
        assertEquals(1_500.0, v.positions[0].value, 1e-9)
        assertEquals(140.0, v.positions[0].prevPrice, 1e-9)
        assertTrue(v.dayChange != 0.0)
        // without a stored price only the cost basis would remain (old behavior)
        assertEquals(1_000.0, Trading.value(konto, emptyMap()).positions[0].value, 1e-9)
        // fresh prices stay without an entry in quotes
        assertNotNull(alt["SAP.DE"])
        assertTrue(repo.quotes.value.isEmpty())
    }
}
