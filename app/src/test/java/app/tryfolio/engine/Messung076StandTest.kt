package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.Rss
import app.tryfolio.market.SerieCodec
import app.tryfolio.market.SichereStandDatei
import app.tryfolio.market.StandSpeicher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// Timing of the stored state on cold start (new instances on files written by an earlier run).
// The network times are in the report (curl, 11.11.2026), because the test process gets no connection. Runs
// only with the environment variable MESSUNG_Q76I=<Ausgabedatei>.
class Messung076StandTest {
    private fun <T> timeOf(f: () -> T): Pair<T, Double> { val t0 = System.nanoTime(); val r = f(); return r to (System.nanoTime() - t0) / 1_000_000.0 }

    private fun seriesFor(n: Int) = Series(List(n) { Candle(1_700_000_000_000L + it * 120_000L, 100.0 + it * 0.013, 101.2 + it * 0.013, 99.1 + it * 0.013, 100.37 + it * 0.013, 1_234_567.0 + it) }, 1_700_000_000_000L, 1_700_000_000_000L + n * 120_000L)

    @Test fun measureUp() {
        val ziel = System.getenv("MESSUNG_Q76I")
        assumeTrue(!ziel.isNullOrBlank())
        val dir = File(System.getProperty("java.io.tmpdir"), "tmp-messung-" + System.nanoTime()).also { it.mkdirs() }
        val out = StringBuilder()
        fun z(s: String) { out.appendLine(s) }
        val punkte = mapOf(Range.D1 to 195, Range.W1 to 170, Range.M1 to 300, Range.M3 to 63, Range.M6 to 126, Range.Y1 to 252, Range.MAX to 520)
        // Preparation like an earlier run of the app: 40 securities, all seven periods
        val kerzen = StandSpeicher(List(8) { SichereStandDatei(File(dir, "kerzen$it.txt")) })
        val jetzt = System.currentTimeMillis()
        for (s in 1..40) for ((r, n) in punkte) kerzen.writeOut("SYM$s|${r.name}", SerieCodec.encodeText(seriesFor(n)), jetzt - 3_600_000L)
        kerzen.backUp()
        val j = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }
        val news = List(400) { Rss.Eintrag("Titel $it der Schlagzeile mit etwas Laenge", "https://example.com/artikel/$it", jetzt - it * 60_000L, "Zusammenfassung ".repeat(12), "example.com", "Feed", setOf(Rss.Kategorie.MAERKTE), setOf("a")) }
        val nd = StandSpeicher(listOf(SichereStandDatei(File(dir, "news.txt"))))
        nd.writeOut("alle", j.encodeToString(news), jetzt - 3_600_000L); nd.backUp()
        runBlocking {
            val (repo, tStart) = timeOf { MarketRepository(MarketApi(), CoroutineScope(Job()), null, dir) }
            z("Repository-Start mit Stand\t${"%.1f".format(tStart)} ms")
            for ((r, n) in punkte) {
                val (g, t) = timeOf { runBlocking { repo.storedSeries("SYM7", r) } }
                z("Chart ${r.name} aus Stand, kalt (${g?.wert?.candles?.size} von $n Punkten)\t${"%.1f".format(t)} ms")
            }
            val (_, tZweit) = timeOf { runBlocking { repo.storedSeries("SYM8", Range.MAX) } }
            z("Chart MAX aus Stand, anderer Wert (gleiche Datei meist schon gelesen)\t${"%.1f".format(tZweit)} ms")
            val nr = NewsRepository(MarketApi(), standDatei = SichereStandDatei(File(dir, "news.txt")))
            val (_, tNews) = timeOf { runBlocking { nr.restoreFromState() } }
            z("News-Liste aus Stand, kalt (${nr.stand.value.eintraege.size} Meldungen)\t${"%.1f".format(tNews)} ms")
            z("Dateien\t${dir.listFiles()!!.sumOf { it.length() } / 1024} KiB auf der Platte in ${dir.listFiles()!!.size} Dateien (40 Werte x 7 Zeitraeume plus 400 Meldungen)")
        }
        File(ziel).writeText(out.toString())
    }
}
