package app.tryfolio.engine

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// memory load of the country maps on first opening (08.12.2026): new readers for IMF figures and FRED tables, shared computation
// of the overall picture. Each rebuilt path is compared with the old one (same result) and the allocation per thread is measured.
class Fassung0812GlobusLastTest {

    // allocation of the calling thread in bytes; via reflection because the test library does not know java.lang.management (the runtime does)
    private fun significantCoefficients(block: () -> Unit): Long {
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val abfrage = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val id = Thread.currentThread().id
        repeat(2) { block() }
        val vorher = abfrage.invoke(bean, id) as Long
        block()
        return (abfrage.invoke(bean, id) as Long) - vorher
    }

    private fun mb(x: Long) = "%.1f MB".format(x / 1048576.0)

    // IMF response the size of the real fetch: 11 identifiers, around 240 entries (countries, groups, world), years 1980 to 2031
    private fun answerFor(zufall: Random, mitLuecken: Boolean = true): Pair<String, Set<String>> {
        val codes = (0 until 200).map { i -> "" + ('A' + i / 26) + ('A' + i % 26) + ('A' + (i * 7) % 26) } + listOf("DEU", "USA", "UVK", "WBG")
        val gruppen = listOf("EURO", "WE", "ADVEC", "OEMETA", "WEOWORLD")
        val sb = StringBuilder("{\"values\":{")
        val kennungen = Imf.INDIKATOREN + "ZUSATZ_X"
        kennungen.forEachIndexed { ki, k ->
            if (ki > 0) sb.append(',')
            sb.append('"').append(k).append("\":{")
            (codes + gruppen).forEachIndexed { ci, c ->
                if (ci > 0) sb.append(',')
                sb.append('"').append(c).append("\":{")
                var erstes = true
                for (j in 1980..2031) {
                    if (mitLuecken && zufall.nextInt(40) == 0) continue
                    if (!erstes) sb.append(',')
                    erstes = false
                    sb.append('"').append(j).append("\":")
                    when {
                        mitLuecken && zufall.nextInt(500) == 0 -> sb.append("null")
                        mitLuecken && zufall.nextInt(500) == 1 -> sb.append("\"").append("%.1f".format(java.util.Locale.ROOT, zufall.nextDouble() * 10)).append("\"")
                        else -> sb.append("%.${1 + zufall.nextInt(3)}f".format(java.util.Locale.ROOT, (zufall.nextDouble() - 0.3) * 50.0))
                    }
                }
                sb.append('}')
            }
            sb.append('}')
        }
        sb.append("},\"api\":{\"version\":1,\"output-method\":\"json\"}}")
        return sb.toString() to (codes.toSet() + "KOS")
    }

    @Test fun imfFetchMatchesTree() {
        val (text, gueltig) = answerFor(Random(1))
        val alt = Imf.parseImfTree(text, 77L, gueltig)
        val neu = Imf.readFrom(text, 77L, gueltig)
        assertNotNull(alt); assertNotNull(neu)
        assertEquals(alt, neu)
        assertEquals(neu, alt)
        // Kosovo and West Bank are renamed, groups are dropped, the world stays, nothing before 2000
        assertTrue(neu!!.werte[Imf.WACHSTUM]!!.containsKey("KOS"))
        assertTrue(neu.werte[Imf.WACHSTUM]!!.containsKey(Imf.WELT))
        assertTrue(!neu.werte[Imf.WACHSTUM]!!.containsKey("EURO"))
        assertTrue(neu.werte.values.all { l -> l.values.all { r -> r.keys.all { it >= Imf.ERSTES_JAHR } } })
        assertTrue(!neu.werte.containsKey("ZUSATZ_X"))
    }

    @Test fun imfStoredMatchesTree() {
        val (text, gueltig) = answerFor(Random(2))
        val d = Imf.readFrom(text, 5L, gueltig)!!
        val gespeichert = Imf.writeOut(d)
        val alt = Imf.parseSavedImfTree(gespeichert)
        val neu = Imf.parseStoredState(gespeichert)
        assertNotNull(alt); assertNotNull(neu)
        assertEquals(alt, neu)
        assertEquals(neu, alt)
        // series can be read like a Map
        val r = neu!!.werte[Imf.WACHSTUM]!!["DEU"]!!
        assertEquals(alt!!.werte[Imf.WACHSTUM]!!["DEU"]!!.keys.sorted(), r.keys.sorted())
        assertEquals(r.size, r.entries.size)
        for ((j, w) in r) assertEquals(w, r[j])
        assertNull(r[1999])
        assertTrue(!r.containsKey(1999))
        // with whitespace, different order and foreign fields
        val frei = "{ \"stand\" : ${Imf.STAND} , \"unbekannt\": {\"a\":[1,2,{\"b\":null}]}, \"werte\": {\"NGDP_RPCH\" : {\"DEU\" : {\"2024\" : 1.5, \"2025\":-0.25}}}, \"abgerufen\" : 12 }"
        val f = Imf.parseStoredState(frei)!!
        assertEquals(Imf.parseSavedImfTree(frei), f)
        assertEquals(12L, f.abgerufen)
        assertEquals(1.5, f.werte[Imf.WACHSTUM]!!["DEU"]!![2024]!!, 0.0)
    }

    @Test fun imfForeignFormatTakesOldPath() {
        val gueltig = setOf("DEU")
        // key with escaping: the fast reader does not understand it, the result comes from the old path
        val maskiert = "{\"values\":{\"NGDP_RPCH\":{\"DE\\u0055\":{\"2025\":1.0}}}}"
        assertEquals(Imf.parseImfTree(maskiert, 1L, setOf("DEU")), Imf.readFrom(maskiert, 1L, setOf("DEU")))
        assertNull(Imf.readFrom("<HTML>Access Denied</HTML>", 0L, gueltig))
        assertNull(Imf.readFrom("{\"values\":{}}", 0L, gueltig))
        assertNull(Imf.readFrom("{\"values\":{\"NGDP_RPCH\":{\"XXX\":{\"2026\":1.0}}}}", 0L, gueltig))
        assertNull(Imf.readFrom("{\"values\":{\"NGDP_RPCH\":{\"DEU\":{\"2026\":1.0}}", 0L, gueltig))
        assertNull(Imf.readFrom("", 0L, gueltig))
        // stored with filled fallback: old path, fallback is kept
        val mitErsatz = "{\"abgerufen\":1,\"werte\":{\"NGDP_RPCH\":{\"DEU\":{\"2025\":1.0}}},\"stand\":${Imf.STAND},\"ersatz\":{\"LUR\":{\"DEU\":{\"jahr\":2024,\"wert\":3.1,\"quelle\":\"WB\"}}}}"
        val e = Imf.parseStoredState(mitErsatz)!!
        assertEquals(3.1, e.ersatz["LUR"]!!["DEU"]!!.wert, 0.0)
        assertNull(Imf.parseStoredState("kein json"))
        assertNull(Imf.parseStoredState("{\"werte\":{\"NGDP_RPCH\":{\"DEU\":{\"2025\":null}}}}"))
    }

    @Test fun imfNumbersParseLikeDouble() {
        val zufall = Random(3)
        val zahlen = (0 until 3000).map { i ->
            when (i % 6) {
                0 -> "%.1f".format(java.util.Locale.ROOT, (zufall.nextDouble() - 0.5) * 300)
                1 -> "%.3f".format(java.util.Locale.ROOT, zufall.nextDouble() * 1e5)
                2 -> zufall.nextInt(100000).toString()
                3 -> "%.12f".format(java.util.Locale.ROOT, zufall.nextDouble())
                4 -> "%.2e".format(java.util.Locale.ROOT, zufall.nextDouble() * 1e-3)
                else -> "-0." + zufall.nextInt(1000000).toString().padStart(6, '0')
            }
        } + listOf("0", "-0", "0.0", "1e5", "-1E-3", "123456789012345678", "0.1", "0.30000000000000004", "9999999999999.99")
        val text = "{\"values\":{\"NGDP_RPCH\":{\"DEU\":{" + zahlen.indices.joinToString(",") { "\"${2000 + it}\":${zahlen[it]}" } + "}}}}"
        val neu = Imf.readFrom(text, 1L, setOf("DEU"))!!.werte[Imf.WACHSTUM]!!["DEU"]!!
        for ((i, z) in zahlen.withIndex()) assertEquals(z, z.toDouble(), neu[2000 + i]!!, 0.0)
    }

    @Test fun imfAllocationDrops() {
        val (text, gueltig) = answerFor(Random(4))
        val baum = significantCoefficients { Imf.parseImfTree(text, 1L, gueltig) }
        val strom = significantCoefficients { Imf.readFrom(text, 1L, gueltig) }
        val gespeichert = Imf.writeOut(Imf.readFrom(text, 1L, gueltig)!!)
        val gBaum = significantCoefficients { Imf.parseSavedImfTree(gespeichert) }
        val gStrom = significantCoefficients { Imf.parseStoredState(gespeichert) }
        println("IWF Abruf (${text.length / 1024} KB Text): Baum ${mb(baum)}, Strom ${mb(strom)}; gespeichert (${gespeichert.length / 1024} KB): Baum ${mb(gBaum)}, Strom ${mb(gStrom)}")
        assertTrue("Abruf: $baum gegen $strom", strom * 3 < baum)
        assertTrue("gespeichert: $gBaum gegen $gStrom", gStrom * 3 < gBaum)
    }

    // ------------------------------------------------------------------ FRED tables

    private fun fredLegacyParse(csv: String): List<Pair<Long, Double>> =
        csv.lineSequence().drop(1).mapNotNull { z ->
            val f = z.split(',')
            val t = runCatching { LocalDate.parse(f.getOrNull(0)?.trim().orEmpty()).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            t to w
        }.distinctBy { it.first }.sortedBy { it.first }.toList()

    @Test fun fredParsingMatchesLegacy() {
        val faelle = listOf(
            "DATE,VALUE\n2024-01-01,1.5\n2024-01-02,.\n2024-01-03,2.5\n",
            "observation_date,BAMLH0A0HYM2\r\n2024-01-01,3.10\r\n2024-01-02,3.20\r\n\r\n2024-01-03,\r\n2024-01-04,NaN\r\n2024-01-05,3.3",
            "DATE,V\n2024-01-03,3\n2024-01-01,1\n2024-01-03,99\n2024-01-02,2\n",
            "DATE,V\n 2024-02-30 ,1\n2024-13-01,2\n2024-1-1,3\n+2024-01-05,4\n2024-01-06 , 6.5 ,x\n2024-01-07\n,5\n",
            "DATE,V\r2024-01-01,1\r2024-01-02,2\r",
            "nur eine Kopfzeile",
            "",
            "DATE,V\n\n\n\n2024-05-05,5.5\n\n",
            "DATE,V\n2024-01-01,Infinity\n2024-01-02,-1e400\n2024-01-03,1e2\n",
        )
        for (f in faelle) assertEquals(f, fredLegacyParse(f), Fruehindikatoren.parseFredSeries(f))
        val zufall = Random(5)
        repeat(200) {
            val sb = StringBuilder("DATE,VALUE\n")
            repeat(zufall.nextInt(60)) {
                val tag = LocalDate.of(2020, 1, 1).plusDays(zufall.nextLong(0, 400))
                sb.append(if (zufall.nextInt(15) == 0) "x$tag" else tag.toString()).append(',')
                    .append(if (zufall.nextInt(10) == 0) "." else "%.2f".format(java.util.Locale.ROOT, zufall.nextDouble() * 9)).append(if (zufall.nextBoolean()) "\n" else "\r\n")
            }
            val csv = sb.toString()
            assertEquals(csv, fredLegacyParse(csv), Fruehindikatoren.parseFredSeries(csv))
        }
    }

    private fun fredTable(tage: Int): String =
        "observation_date,BAMLH0A0HYM2\n" + (0 until tage).joinToString("\n") { LocalDate.of(2022, 1, 1).plusDays(it.toLong()) .toString() + "," + "%.2f".format(java.util.Locale.ROOT, 3 + (it % 90) / 10.0) }

    @Test fun fredParsingAllocationDrops() {
        val csv = fredTable(750)
        val alt = significantCoefficients { fredLegacyParse(csv) }
        val neu = significantCoefficients { Fruehindikatoren.parseFredSeries(csv) }
        println("FRED-Tabelle 750 Tage: alt ${mb(alt)}, neu ${mb(neu)}")
        assertTrue("$alt gegen $neu", neu * 2 < alt)
    }

    // ------------------------------------------------------------------ US Treasury

    // the earlier version of BrokerExport.zeit: three patterns recompiled on every call
    private fun legacyTimeParse(datum: String, uhrzeit: String = ""): Long {
        val s = datum.trim()
        val iso = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""").find(s)
        val eu = Regex("""^(\d{1,2})[./-](\d{1,2})[./-](\d{4})""").find(s)
        val (j, m, t) = when {
            iso != null -> iso.groupValues.drop(1).map { it.toInt() }
            eu != null -> eu.groupValues.drop(1).map { it.toInt() }.let { listOf(it[2], it[1], it[0]) }
            else -> return 0L
        }
        if (m !in 1..12 || t !in 1..31) return 0L
        val rest = s.substring((iso ?: eu)!!.range.last + 1) + " " + uhrzeit
        val u = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(rest)
        val ms = if (u == null) 12 * 3_600_000L else
            (u.groupValues[1].toLong() * 3600 + u.groupValues[2].toLong() * 60 + (u.groupValues[3].toLongOrNull() ?: 0L)) * 1000L
        val versatz = if (u == null) null else Regex("""^[0-9.,]*\s*([+-])(\d{2}):?(\d{2})""").find(rest.substring(u.range.last + 1))
        val vms = versatz?.let { v -> (v.groupValues[2].toLong() * 60 + v.groupValues[3].toLong()) * 60_000L * (if (v.groupValues[1] == "-") -1 else 1) } ?: 0L
        // days since 1970 like BrokerExport.tage (does not check whether the day exists in the month)
        val y = if (m <= 2) j - 1 else j
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + t - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val tage = era * 146_097L + doe - 719_468L
        return tage * 86_400_000L + ms - vms
    }

    // the earlier version of Fruehwarnung.parseTreasuryCsv
    private fun treasuryLegacyParse(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"').lowercase() }
        val i3 = kopf.indexOf("3 mo"); val i10 = kopf.indexOf("10 yr")
        if (i3 < 0 || i10 < 0) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val d = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").matchEntire(f.getOrNull(0)?.trim()?.trim('"').orEmpty()) ?: return@mapNotNull null
            val t = legacyTimeParse("${d.groupValues[3]}-${d.groupValues[1]}-${d.groupValues[2]}")
            val a = f.getOrNull(i3)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            val b = f.getOrNull(i10)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            t to (b - a)
        }.sortedBy { it.first }
    }

    private fun treasuryTable(jahr: Int): String =
        "Date,1 Mo,2 Mo,3 Mo,4 Mo,6 Mo,1 Yr,2 Yr,3 Yr,5 Yr,7 Yr,10 Yr,20 Yr,30 Yr\n" +
            (0 until 250).joinToString("\n") { i ->
                val d = LocalDate.of(jahr, 1, 1).plusDays(i.toLong() * 3 / 2)
                "%02d/%02d/%d".format(d.monthValue, d.dayOfMonth, d.year) + "," + (1..13).joinToString(",") { "%.2f".format(java.util.Locale.ROOT, 3.0 + (i + it) % 17 / 10.0) }
            }

    @Test fun timeMatchesLegacy() {
        val faelle = listOf(
            "2025-01-31", "31.01.2025", "31-01-2025", "31/01/2025", "2025-1-3", "2025-01-31T08:53:13+02:00", "2025-01-31T08:53:13Z",
            "2025-01-31 08:53", "2025-01-31T08:53:13.123-05:30", "13/13/2025", "2025-13-01", "kein Datum", "", "  2025-06-30  ", "2025-12-31T23:59:59+00:00",
        )
        for (f in faelle) assertEquals(f, legacyTimeParse(f), BrokerExport.timeOf(f))
        assertEquals(legacyTimeParse("2025-01-31", "10:15:30"), BrokerExport.timeOf("2025-01-31", "10:15:30"))
    }

    @Test fun treasuryParsingYieldsTheSeries() {
        val csv = treasuryTable(2025)
        val reihe = Fruehwarnung.parseTreasuryCsv(csv)
        assertEquals(250, reihe.size)
        assertEquals(treasuryLegacyParse(csv), reihe)
        assertTrue(reihe.zipWithNext().all { (a, b) -> a.first < b.first })
        val z = csv.lines()[1].split(',')
        assertEquals(z[11].toDouble() - z[3].toDouble(), reihe.first().second, 1e-9)
    }

    @Test fun treasuryEdgeCases() {
        val kopf = "Date,1 Mo,3 Mo,10 Yr\n"
        val csv = kopf + listOf(
            "01/05/2025,4.1,4.2,4.5", "02/30/2025,1,2,3", "13/01/2025,1,2,3", "01/32/2025,1,2,3", "1/5/2025,1,2,3", "\"01/06/2025\",4.0,4.1,4.6",
            "01/07/2025,4.0,x,4.6", "01/08/2025,4.0,4.1", "01/09/2025", "", "02/29/2024,1,2,5", "02/29/2025,1,2,5", "03/01/2025 ,1, 2 , 3 ", "12/31/2025,1,2,3,4,5",
        ).joinToString("\n")
        assertEquals(treasuryLegacyParse(csv), Fruehwarnung.parseTreasuryCsv(csv))
        assertEquals(emptyList<Pair<Long, Double>>(), Fruehwarnung.parseTreasuryCsv("Date,1 Mo\n01/05/2025,1"))
        assertEquals(emptyList<Pair<Long, Double>>(), Fruehwarnung.parseTreasuryCsv(""))
    }

    @Test fun treasuryAllocationDrops() {
        val csv = treasuryTable(2025)
        val alt = significantCoefficients { repeat(3) { treasuryLegacyParse(csv) } }
        val neu = significantCoefficients { repeat(3) { Fruehwarnung.parseTreasuryCsv(csv) } }
        println("US-Finanzministerium, drei Tabellen zu 250 Zeilen: alt ${mb(alt)}, neu ${mb(neu)}")
        assertTrue("$alt gegen $neu", neu * 2 < alt)
    }

    // ------------------------------------------------------------------ overall picture

    @Test fun totalPointsLikeRanking() {
        val (text, gueltig) = answerFor(Random(6), mitLuecken = true)
        val d = Imf.readFrom(text, 1L, gueltig)!!
        val zusatz = mapOf(
            "DEU" to GlobusGesamt.extrasOf(81.0, mapOf("PV" to 70.0, "GE" to 90.0, "RL" to 92.0), 0, 0, 0, 1),
            "AAA" to GlobusGesamt.extrasOf(60.0, emptyMap(), 2, 3, 1, 4),
        )
        val codes = GlobusGesamt.countriesOf(d) + zusatz.keys + setOf("NIX", "ZZZ")
        for (jahr in listOf(2019, 2024, 2026)) {
            val rang = GlobusGesamt.rankingOf(d, codes, jahr, zusatz).associate { it.code to it.wert }
            for (c in codes) assertEquals("$c $jahr", GlobusGesamt.calculateIt(d, c, jahr, zusatz[c])?.punkte, rang[c])
        }
    }

    @Test fun computingTotalTwiceCostsMoreThanOnce() {
        val (text, gueltig) = answerFor(Random(7))
        val d = Imf.readFrom(text, 1L, gueltig)!!
        val codes = GlobusGesamt.countriesOf(d)
        val einmal = significantCoefficients { GlobusGesamt.rankingOf(d, codes, 2026, emptyMap()) }
        val zweimal = significantCoefficients { GlobusGesamt.rankingOf(d, codes, 2026, emptyMap()); codes.forEach { GlobusGesamt.calculateIt(d, it, 2026, null)?.punkte } }
        println("Gesamtbild fuer ${codes.size} Laender: einmal ${mb(einmal)}, wie bisher Rangliste und Ebene getrennt ${mb(zweimal)}")
        assertTrue(zweimal > einmal * 3 / 2)
    }
}
