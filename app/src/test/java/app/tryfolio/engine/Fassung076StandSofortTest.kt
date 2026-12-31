package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.SerieCodec
import app.tryfolio.market.SichereStandDatei
import app.tryfolio.market.StandDatei
import app.tryfolio.market.StandRegel
import app.tryfolio.market.StandSpeicher
import app.tryfolio.ui.ChartInhalt
import app.tryfolio.ui.chartContentState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.76: stored state that appears immediately and is replaced by fresh data in the background.
class Fassung076StandSofortTest {

    private class Speicherlos(var text: String? = null, var schreibfehler: Boolean = false, var lesefehler: Boolean = false) : StandDatei {
        var geschrieben = 0
        override fun readFrom(): String? { if (lesefehler) error("unlesbar"); return text }
        override fun writeOut(text: String) { if (schreibfehler) error("voll"); this.text = text; geschrieben++ }
    }

    private fun seriesFor(n: Int, t0: Long = 1_000L) = Series(List(n) { Candle(t0 + it * 60_000L, 10.0 + it, 11.0 + it, 9.0 + it, 10.5 + it, 100.0 + it) }, t0, t0 + n * 60_000L)

    // ---- Storage: writing, reading, evicting, damaged file

    @Test fun writeAndReadAfterRestart() {
        val d = Speicherlos()
        val a = StandSpeicher(listOf(d))
        a.writeOut("AAPL|Y1", "{\"x\":1}", 5_000L)
        assertEquals(StandSpeicher.Eintrag(5_000L, "{\"x\":1}"), a.readFrom("AAPL|Y1"))
        assertEquals(0, d.geschrieben)           // writing only happens at backUp()
        assertTrue(a.openOnes())
        assertEquals(1, a.backUp())
        assertFalse(a.openOnes())
        val b = StandSpeicher(listOf(d))          // new start
        assertEquals(StandSpeicher.Eintrag(5_000L, "{\"x\":1}"), b.readFrom("AAPL|Y1"))
        assertNull(b.readFrom("MSFT|Y1"))
    }

    @Test fun oldest_are_evicted_the_newest_stays() {
        val a = StandSpeicher(listOf(Speicherlos()), maxEintraege = 3)
        for (i in 1..5) a.writeOut("k$i", "w$i", i * 1000L)
        assertEquals(3, a.listEntries())
        assertNull(a.readFrom("k1")); assertNull(a.readFrom("k2"))
        assertNotNull(a.readFrom("k5"))
    }

    @Test fun sizeLimitEvictsOldest() {
        val a = StandSpeicher(listOf(Speicherlos()), maxZeichen = 400, maxEintraege = 100)
        for (i in 1..10) a.writeOut("k$i", "x".repeat(100), i * 1000L)
        assertTrue(a.signsOf() <= 400)
        assertNotNull(a.readFrom("k10"))
        assertNull(a.readFrom("k1"))
        // A single oversized entry stays as the newest one
        val b = StandSpeicher(listOf(Speicherlos()), maxZeichen = 50)
        b.writeOut("gross", "y".repeat(500), 1L)
        assertNotNull(b.readFrom("gross"))
    }

    @Test fun damagedFileDropsOnlyLineByLine() {
        val d = Speicherlos("müll ohne tabs\nA|Y1\t123\t{\"ok\":1}\nB|Y1\tabc\t{}\n\t5\tx\nC|Y1\t7\t\n\u0000\u0000")
        val a = StandSpeicher(listOf(d))
        assertEquals(StandSpeicher.Eintrag(123L, "{\"ok\":1}"), a.readFrom("A|Y1"))
        assertNull(a.readFrom("B|Y1")); assertNull(a.readFrom("C|Y1"))
        assertEquals(1, a.listEntries())
        // An unreadable file counts as empty and does not block writing
        val kaputt = StandSpeicher(listOf(Speicherlos(lesefehler = true)))
        assertNull(kaputt.readFrom("A"))
        kaputt.writeOut("A", "1", 1L)
        assertNotNull(kaputt.readFrom("A"))
    }

    @Test fun writeErrorLeavesFileOpen() {
        val d = Speicherlos(schreibfehler = true)
        val a = StandSpeicher(listOf(d))
        a.writeOut("k", "w", 1L)
        assertEquals(0, a.backUp())
        assertTrue(a.openOnes())
        d.schreibfehler = false
        assertEquals(1, a.backUp())
        assertFalse(a.openOnes())
    }

    @Test fun lineBreaksInValuesDoNotBreakFile() {
        val d = Speicherlos()
        val a = StandSpeicher(listOf(d))
        a.writeOut("a\tb", "zeile1\nzeile2\tx", 9L)
        a.backUp()
        val b = StandSpeicher(listOf(d))
        assertEquals(1, b.listEntries())
        assertEquals(9L, b.readFrom("a\tb")?.t)
    }

    @Test fun spreadOverSeveralFiles() {
        val ds = List(4) { Speicherlos() }
        val a = StandSpeicher(ds)
        for (i in 1..20) a.writeOut("SYM$i|D1", "w$i", i.toLong())
        a.backUp()
        assertTrue(ds.count { it.geschrieben > 0 } > 1)
        val b = StandSpeicher(ds)
        assertEquals(20, b.listEntries())
        assertEquals(20, b.allOf().size)
    }

    @Test fun seriesRoundTripAndDamage() {
        val s = seriesFor(30)
        assertEquals(s, SerieCodec.readFrom(SerieCodec.encodeText(s)))
        assertNull(SerieCodec.readFrom("{kaputt"))
        assertNull(SerieCodec.readFrom("""{"s":0,"e":0,"t":[1,2],"o":[1],"h":[1],"l":[1],"c":[1],"v":[1]}"""))
    }

    // ---- Rule: stored immediately, fresh on top

    @Test fun storedImmediatelyThenFresh() = runBlocking {
        val folge = mutableListOf<StandRegel.Anzeige<String>>()
        StandRegel.loadFrom(StandRegel.Gespeichert("alt", 1_000L, frisch = false), { 9_000L }, { "neu" }) { folge += it }
        assertEquals(2, folge.size)
        assertEquals("alt", folge[0].wert); assertTrue(folge[0].alt); assertTrue(folge[0].laedt); assertEquals(1_000L, folge[0].abgerufen)
        assertEquals("neu", folge[1].wert); assertFalse(folge[1].alt); assertFalse(folge[1].laedt); assertEquals(9_000L, folge[1].abgerufen)
    }

    @Test fun state_within_deadline_is_not_old_but_still_fetched() = runBlocking {
        var abgerufen = 0
        val folge = mutableListOf<StandRegel.Anzeige<String>>()
        StandRegel.loadFrom(StandRegel.Gespeichert("x", 1L, frisch = true), { 2L }, { abgerufen++; "y" }) { folge += it }
        assertEquals(1, abgerufen)
        assertFalse(folge[0].alt)
    }

    @Test fun errorCaseKeepsStateWithTimestamp() = runBlocking {
        val folge = mutableListOf<StandRegel.Anzeige<String>>()
        StandRegel.loadFrom(StandRegel.Gespeichert("alt", 1_000L, frisch = false), { 9_000L }, { null }) { folge += it }
        val ende = folge.last()
        assertEquals("alt", ende.wert); assertTrue(ende.alt); assertFalse(ende.laedt); assertEquals(1_000L, ende.abgerufen)
        // An exception in the fetch acts like no response
        val folge2 = mutableListOf<StandRegel.Anzeige<String>>()
        StandRegel.loadFrom(StandRegel.Gespeichert("alt", 1_000L, frisch = false), { 9_000L }, { error("Netz") }) { folge2 += it }
        assertTrue(folge2.last().alt)
        // Without a stored state and without a response nothing remains, not running
        val folge3 = mutableListOf<StandRegel.Anzeige<String>>()
        StandRegel.loadFrom<String>(null, { 9_000L }, { null }) { folge3 += it }
        assertNull(folge3.last().wert); assertFalse(folge3.last().laedt)
    }

    @Test fun cancellationIsNotSwallowed() {
        var gefangen = false
        try {
            runBlocking { StandRegel.loadFrom<String>(null, { 0L }, { throw CancellationException("weg") }) { } }
        } catch (e: CancellationException) { gefangen = true }
        assertTrue(gefangen)
    }

    @Test fun deadlineAndLabel() {
        assertTrue(StandRegel.freshOne(1_000L, 500L, 1_400L))
        assertFalse(StandRegel.freshOne(1_000L, 500L, 1_500L))
        assertFalse(StandRegel.freshOne(2_000L, 500L, 1_000L))   // Clock set back
        val zeit = { t: Long -> "Z$t" }; val dz = { t: Long -> "D$t" }; val tag = { t: Long -> (t / 100).toString() }
        assertEquals("Z150", StandRegel.captionFor(150L, 199L, zeit, dz, tag))
        assertEquals("D150", StandRegel.captionFor(150L, 250L, zeit, dz, tag))
    }

    // ---- Chart: placeholder while loading, „Kein Verlauf“ (no history) only after the fetch

    @Test fun chartLoadState() {
        assertEquals(ChartInhalt.PLATZHALTER, chartContentState(0, laedt = true))
        assertEquals(ChartInhalt.PLATZHALTER, chartContentState(1, laedt = true))
        assertEquals(ChartInhalt.KEIN_VERLAUF, chartContentState(0, laedt = false))
        assertEquals(ChartInhalt.CHART, chartContentState(2, laedt = true))
        assertEquals(ChartInhalt.CHART, chartContentState(50, laedt = false))
    }

    // ---- Repository: charts and prices from storage

    private fun tempStoreFile(): File = File(System.getProperty("java.io.tmpdir"), "tmp-" + System.nanoTime()).also { it.mkdirs() }

    private fun candleStore(dir: File) = StandSpeicher(List(8) { SichereStandDatei(File(dir, "kerzen$it.txt")) })

    @Test fun repositoryShowsStoredSeriesWithFreshOrOldState() = runBlocking {
        val dir = tempStoreFile()
        val jetzt = System.currentTimeMillis()
        val k = candleStore(dir)
        k.writeOut("SAP.DE|Y1", SerieCodec.encodeText(seriesFor(40)), jetzt - 60_000L)        // Deadline 15 minutes: fresh
        k.writeOut("SAP.DE|M3", SerieCodec.encodeText(seriesFor(40)), jetzt - 3_600_000L)     // older than the deadline: old
        k.writeOut("SAP.DE|D1", "{kaputt", jetzt)                                         // damaged: ignored
        k.backUp()
        val repo = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        val frisch = repo.storedSeries("SAP.DE", Range.Y1)
        assertNotNull(frisch); assertTrue(frisch!!.frisch); assertEquals(40, frisch.wert.candles.size)
        val alt = repo.storedSeries("SAP.DE", Range.M3)
        assertNotNull(alt); assertFalse(alt!!.frisch)
        assertNull(repo.storedSeries("SAP.DE", Range.D1))
        assertNull(repo.storedSeries("SAP.DE", Range.MAX))
        // Within the deadline series() needs no fetch; outside the deadline it is never returned as fresh
        assertEquals(40, repo.series("SAP.DE", Range.Y1).candles.size)
    }

    @Test fun storedPricesNeverAppearInQuotes() = runBlocking {
        val dir = tempStoreFile()
        val st = StandSpeicher(listOf(SichereStandDatei(File(dir, "kurse.txt"))))
        val q = Quote(symbol = "SAP.DE", name = "SAP", price = 150.0, prevClose = 148.0)
        st.writeOut("SAP.DE", Json { allowSpecialFloatingPointValues = true }.encodeToString(q), 12_345L)
        st.backUp()
        val repo = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        val alt = withTimeout(10_000) { repo.altKurse.first { it.isNotEmpty() } }
        assertEquals(150.0, alt["SAP.DE"]!!.quote.price, 0.0)
        assertEquals(12_345L, alt["SAP.DE"]!!.abgerufen)
        // Orders, buys, alarms and valuations read quotes: the stored price is not there
        assertTrue(repo.quotes.value.isEmpty())
        assertNull(repo.quotes.value["SAP.DE"])
    }

    @Test fun onlyDisplayReadsStoredPrices() {
        val wurzel = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory } ?: return
        val treffer = wurzel.walkTopDown().filter { it.isFile && it.extension == "kt" && it.readText().contains("altKurse") }.map { it.name }.toSet()
        // Allowed (since 0.80 also start page and portfolio valuation, the valuation of the watchlist): trading, orders and alarms do not belong to it.
        assertEquals(setOf("MarketRepository.kt", "InstrumentScreen.kt", "Sheets.kt", "HomeScreen.kt", "AppState.kt", "WatchlistAnalyse.kt"), treffer)
    }

    @Test fun dataStateSurvivesRestartWithDamage() {
        val dir = tempStoreFile()
        val a = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        a.storeData("profil|AAPL", "{\"x\":1}")
        a.storeData("news|AAPL", "[]")
        a.saveStateNow()
        val b = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        assertEquals("{\"x\":1}", b.storedData("profil|AAPL")?.wert)
        // Damaging files: no crash, entries are simply missing
        dir.listFiles()!!.forEach { it.writeBytes(byteArrayOf(0, 1, 2, 3, 10, 9, 9)) }
        val c = MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir)
        assertNull(c.storedData("profil|AAPL"))
    }

    @Test fun profileAndNewsAreSerializable() {
        val j = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }
        val p = MarketApi.Profile(description = "Text", targetPrice = 12.5, yearly = listOf(MarketApi.FinPeriod("2024", 1L, 2.0, 3.0)), beta = Double.NaN)
        val p2 = j.decodeFromString<MarketApi.Profile>(j.encodeToString(p))
        assertEquals("Text", p2.description); assertEquals(1, p2.yearly.size); assertTrue(p2.beta.isNaN())
        val n = listOf(MarketApi.NewsItem("Titel", "http://x", 5L, "Zusammenfassung", "Quelle"))
        assertEquals(n, j.decodeFromString<List<MarketApi.NewsItem>>(j.encodeToString(n)))
    }

    // ---- Restart: new instances on the same file read the state

    @Test fun restartReadsStateFromRealFile() {
        val datei = File(tempStoreFile(), "stand.txt")
        val a = StandSpeicher(listOf(SichereStandDatei(datei)))
        a.writeOut("k", "wert", 4_242L)
        a.backUp()
        assertTrue(datei.length() > 0)
        // Process ended: everything in memory is gone, only the file remains
        val b = StandSpeicher(listOf(SichereStandDatei(File(datei.path))))
        assertEquals(StandSpeicher.Eintrag(4_242L, "wert"), b.readFrom("k"))
    }

    private fun entryFor(titel: String, zeit: Long, quelle: String = "Feed A") =
        app.tryfolio.market.Rss.Eintrag(titel = titel, link = "http://x/$titel", zeit = zeit, quelle = quelle, absaetze = listOf("Volltext"))

    private fun writeNewsState(datei: File, liste: List<app.tryfolio.market.Rss.Eintrag>, t: Long) {
        val sp = StandSpeicher(listOf(SichereStandDatei(datei)))
        sp.writeOut("alle", Json.encodeToString(liste), t)
        sp.backUp()
    }

    @Test fun newsImmediatelyFromStateWithTimeAfterRestart() = runBlocking {
        val datei = File(tempStoreFile(), "news.txt")
        writeNewsState(datei, listOf(entryFor("Eins", 2_000L), entryFor("Zwei", 1_000L)), 777L)
        val repo = app.tryfolio.market.NewsRepository(MarketApi(), standDatei = SichereStandDatei(datei))
        assertTrue(repo.stand.value.eintraege.isEmpty())
        repo.restoreFromState()
        val st = repo.stand.value
        assertEquals(listOf("Eins", "Zwei"), st.eintraege.map { it.titel })
        assertTrue(st.gespeichert); assertEquals(777L, st.geladenAm)
        // Without a response of all feeds the state stays visible with its time and still counts as stored
        repo.loadFrom(app.tryfolio.market.NewsRepository.Auftrag(emptyList(), true))
        assertEquals(2, repo.stand.value.eintraege.size)
        assertTrue(repo.stand.value.gespeichert); assertEquals(777L, repo.stand.value.geladenAm); assertFalse(repo.stand.value.laedt)
    }

    @Test fun damagedOrMissingNewsStateStaysEmpty() = runBlocking {
        val d1 = File(tempStoreFile(), "n.txt")
        d1.writeText("alle	5	{kaputt")
        val r1 = app.tryfolio.market.NewsRepository(MarketApi(), standDatei = SichereStandDatei(d1))
        r1.restoreFromState()
        assertTrue(r1.stand.value.eintraege.isEmpty()); assertFalse(r1.stand.value.gespeichert)
        val r2 = app.tryfolio.market.NewsRepository(MarketApi(), standDatei = SichereStandDatei(File(tempStoreFile(), "gibtsnicht.txt")))
        r2.restoreFromState()
        assertTrue(r2.stand.value.eintraege.isEmpty())
        val r3 = app.tryfolio.market.NewsRepository(MarketApi())
        r3.restoreFromState()
        assertTrue(r3.stand.value.eintraege.isEmpty())
    }
}
