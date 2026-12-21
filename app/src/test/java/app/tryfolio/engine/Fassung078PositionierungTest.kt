package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Positioning on the futures markets with the whole CFTC archive: read the file, append new weeks, rank in
// history and „so stark netto long wie seit … nicht“ (most net long since …).
class Fassung078PositionierungTest {

    private val tag = 86_400_000L
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
    private fun ms(d: String) = LocalDate.parse(d).toEpochDay() * tag

    @Test fun archiveWithExceptionsToWeeklySpacing() {
        val a = Positionierung.parseArchive("""{"stand":"2020-01-28","maerkte":{"gold":{"code":"088691","ab":"2020-01-07","x":[[2,14]],"a":[100,-50,200]}}}""")
        assertEquals(listOf(ms("2020-01-07") to 10.0, ms("2020-01-14") to -5.0, ms("2020-01-28") to 20.0), a["gold"])
        assertTrue(Positionierung.parseArchive("kaputt").isEmpty())
    }

    // Excerpt of a response of the API (two markets, two weeks)
    private val antwort = """[
        {"cftc_contract_market_code":"088691","report_date_as_yyyy_mm_dd":"2026-11-03T00:00:00.000","open_interest_all":"400000","noncomm_positions_long_all":"250000","noncomm_positions_short_all":"50000"},
        {"cftc_contract_market_code":"13874A","report_date_as_yyyy_mm_dd":"2026-11-03T00:00:00.000","open_interest_all":"2000000","noncomm_positions_long_all":"300000","noncomm_positions_short_all":"500000"},
        {"cftc_contract_market_code":"088691","report_date_as_yyyy_mm_dd":"2026-11-10T00:00:00.000","open_interest_all":"500000","noncomm_positions_long_all":"300000","noncomm_positions_short_all":"50000"}
    ]"""

    @Test fun newWeeksPerMarket() {
        val m = Positionierung.parseMultiplePdfs(antwort)
        assertEquals(setOf("088691", "13874A"), m.keys)
        assertEquals(listOf(ms("2026-11-03"), ms("2026-11-10")), m.getValue("088691").map { it.tag })
        assertEquals(50.0, m.getValue("088691").last().anteil, 1e-9)
        assertEquals(-10.0, m.getValue("13874A").single().anteil, 1e-9)
        val adresse = Positionierung.urlSince(listOf("088691", "13874A"), LocalDate.parse("2026-11-03"))
        assertTrue(adresse.contains("%27088691%27,%2713874A%27"))
        assertTrue(adresse.contains("%272026-11-03%27"))
    }

    // Six years of weekly values: high of 40 on 03.01.2017, after that between 0 and 20
    private fun optionArchive(): List<Pair<Long, Double>> {
        val start = LocalDate.parse("2016-01-05")
        return (0 until 300).map { i ->
            val d = start.plusWeeks(i.toLong())
            val w = if (d == LocalDate.parse("2017-01-03")) 40.0 else (i % 21).toDouble()
            d.toEpochDay() * tag to w
        }
    }

    @Test fun rankAndSinceFromArchiveAndNewWeek() {
        val alt = optionArchive()
        val ende = alt.last().first
        val neu = listOf(Positionierung.Woche(ende + 7 * tag, 1000.0, 350.0, 50.0))
        val l = Positionierung.longPositioning("gold", alt, neu, ende + 10 * tag)
        assertNotNull(l)
        l!!
        assertEquals(30.0, l.anteil, 1e-9)
        assertEquals(301, l.lang.size)
        assertEquals(Positionierung.DREI_JAHRE, l.verlauf.size)
        // In three years the highest value
        assertEquals(100, l.index)
        // In the whole history only the week of 03.01.2017 was higher
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2017-01-03")), l.seit)
        assertEquals(Math.round(300 * 100.0 / 301).toInt(), l.rang)
        assertEquals(alt.first().first, l.ab)
    }

    @Test fun recordOnlyWithArchive() {
        val alt = optionArchive()
        val ende = alt.last().first
        val hoch = listOf(Positionierung.Woche(ende + 7 * tag, 1000.0, 600.0, 50.0))
        val l = Positionierung.longPositioning("gold", alt, hoch, ende + 10 * tag)!!
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, alt.first().first, rekord = true), l.seit)
        assertEquals(100, l.rang)
        // Without the archive (only weeks from the network): no rank, no record, no long series
        val nurNetz = alt.map { Positionierung.Woche(it.first, 1000.0, 500.0 + it.second * 10, 500.0) } + hoch
        val o = Positionierung.longPositioning("gold", emptyList(), nurNetz, ende + 10 * tag)!!
        assertNull(o.rang)
        assertNull(o.seit)
        assertTrue(o.lang.isEmpty())
    }

    @Test fun oldArchiveWithoutNewWeeksDoesNotCount() {
        val alt = optionArchive()
        val ende = alt.last().first
        assertNotNull(Positionierung.longPositioning("gold", alt, emptyList(), ende + 30 * tag))
        assertNull(Positionierung.longPositioning("gold", alt, emptyList(), ende + (Positionierung.ARCHIV_GUELTIG_TAGE + 1) * tag))
    }

    @Test fun bundledFileCoversAllMarkets() {
        val text = asset(Positionierung.ARCHIV).readText()
        val a = Positionierung.parseArchive(text)
        assertEquals(Positionierung.MAERKTE.map { it.first }.toSet(), a.keys)
        assertTrue(text.length < 300_000)
        for ((k, reihe) in a) {
            assertTrue(k, reihe.size >= 400)
            assertTrue(k, reihe.zipWithNext().all { (x, y) -> y.first > x.first })
            assertTrue(k, reihe.all { it.second in -100.0..100.0 })
        }
        assertEquals(1986, LocalDate.ofEpochDay(a.getValue("gold").first().first / tag).year)
        // The euro begins with its introduction
        assertEquals(1999, LocalDate.ofEpochDay(a.getValue("euro").first().first / tag).year)
        // Every „seit“ (since) statement agrees with a plain search
        for ((k, reihe) in a) {
            val l = Positionierung.longPositioning(k, reihe, emptyList(), reihe.last().first) ?: continue
            val s = l.seit ?: continue
            val v = reihe.last().second
            if (s.rekord) continue
            val zwischen = reihe.dropLast(1).filter { it.first > s.seit }
            if (s.art == StandSeit.Art.HOCH) assertTrue(k, zwischen.all { it.second <= v } && reihe.first { it.first == s.seit }.second >= v)
            else assertTrue(k, zwischen.all { it.second >= v } && reihe.first { it.first == s.seit }.second <= v)
            assertTrue(k, reihe.last().first - s.seit >= StandSeit.JAHR_MS)
        }
        assertTrue(Datenbuendel.SCHEMA.containsKey(Positionierung.ARCHIV))
        assertTrue(Positionierung.ARCHIV in Alter.listedFiles())
    }
}
