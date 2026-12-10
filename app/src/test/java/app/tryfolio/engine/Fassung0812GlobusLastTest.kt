package app.tryfolio.engine

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Speicherlast der Laenderkarten beim ersten Oeffnen (08.12.2026): neue Leser fuer IWF-Zahlen und FRED-Tabellen, gemeinsame Rechnung
// des Gesamtbilds. Jeder umgebaute Weg wird mit dem alten verglichen (gleiches Ergebnis) und die Allokation je Thread gemessen.
class Fassung0812GlobusLastTest {

    // Allokation des aufrufenden Threads in Byte; ueber Reflection, weil die Testbibliothek java.lang.management nicht kennt (die Laufzeit schon)
    private fun belegt(block: () -> Unit): Long {
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val abfrage = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val id = Thread.currentThread().id
        repeat(2) { block() }
        val vorher = abfrage.invoke(bean, id) as Long
        block()
        return (abfrage.invoke(bean, id) as Long) - vorher
    }

    private fun mb(x: Long) = "%.1f MB".format(x / 1048576.0)

    // Antwort des IWF in der Groesse des echten Abrufs: 11 Kennungen, rund 240 Eintraege (Laender, Gruppen, Welt), Jahre 1980 bis 2031
    private fun antwort(zufall: Random, mitLuecken: Boolean = true): Pair<String, Set<String>> {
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

    @Test fun iwfAbrufGleichWieBaum() {
        val (text, gueltig) = antwort(Random(1))
        val alt = Imf.lesenBaum(text, 77L, gueltig)
        val neu = Imf.lesen(text, 77L, gueltig)
        assertNotNull(alt); assertNotNull(neu)
        assertEquals(alt, neu)
        assertEquals(neu, alt)
        // Kosovo und Westjordanland sind umbenannt, Gruppen fallen weg, die Welt bleibt, vor 2000 steht nichts
        assertTrue(neu!!.werte[Imf.WACHSTUM]!!.containsKey("KOS"))
        assertTrue(neu.werte[Imf.WACHSTUM]!!.containsKey(Imf.WELT))
        assertTrue(!neu.werte[Imf.WACHSTUM]!!.containsKey("EURO"))
        assertTrue(neu.werte.values.all { l -> l.values.all { r -> r.keys.all { it >= Imf.ERSTES_JAHR } } })
        assertTrue(!neu.werte.containsKey("ZUSATZ_X"))
    }

    @Test fun iwfGespeichertGleichWieBaum() {
        val (text, gueltig) = antwort(Random(2))
        val d = Imf.lesen(text, 5L, gueltig)!!
        val gespeichert = Imf.schreiben(d)
        val alt = Imf.lesenGespeichertBaum(gespeichert)
        val neu = Imf.lesenGespeichert(gespeichert)
        assertNotNull(alt); assertNotNull(neu)
        assertEquals(alt, neu)
        assertEquals(neu, alt)
        // Reihen lassen sich lesen wie eine Map
        val r = neu!!.werte[Imf.WACHSTUM]!!["DEU"]!!
        assertEquals(alt!!.werte[Imf.WACHSTUM]!!["DEU"]!!.keys.sorted(), r.keys.sorted())
        assertEquals(r.size, r.entries.size)
        for ((j, w) in r) assertEquals(w, r[j])
        assertNull(r[1999])
        assertTrue(!r.containsKey(1999))
        // Mit Leerraum, anderer Reihenfolge und Fremdfeldern
        val frei = "{ \"stand\" : ${Imf.STAND} , \"unbekannt\": {\"a\":[1,2,{\"b\":null}]}, \"werte\": {\"NGDP_RPCH\" : {\"DEU\" : {\"2024\" : 1.5, \"2025\":-0.25}}}, \"abgerufen\" : 12 }"
        val f = Imf.lesenGespeichert(frei)!!
        assertEquals(Imf.lesenGespeichertBaum(frei), f)
        assertEquals(12L, f.abgerufen)
        assertEquals(1.5, f.werte[Imf.WACHSTUM]!!["DEU"]!![2024]!!, 0.0)
    }

    @Test fun iwfFremdesFormatNimmtDenAltenWeg() {
        val gueltig = setOf("DEU")
        // Schluessel mit Maskierung: der schnelle Leser versteht ihn nicht, das Ergebnis kommt vom alten Weg
        val maskiert = "{\"values\":{\"NGDP_RPCH\":{\"DE\\u0055\":{\"2025\":1.0}}}}"
        assertEquals(Imf.lesenBaum(maskiert, 1L, setOf("DEU")), Imf.lesen(maskiert, 1L, setOf("DEU")))
        assertNull(Imf.lesen("<HTML>Access Denied</HTML>", 0L, gueltig))
        assertNull(Imf.lesen("{\"values\":{}}", 0L, gueltig))
        assertNull(Imf.lesen("{\"values\":{\"NGDP_RPCH\":{\"XXX\":{\"2026\":1.0}}}}", 0L, gueltig))
        assertNull(Imf.lesen("{\"values\":{\"NGDP_RPCH\":{\"DEU\":{\"2026\":1.0}}", 0L, gueltig))
        assertNull(Imf.lesen("", 0L, gueltig))
        // gespeichert mit gefuelltem Ersatz: alter Weg, Ersatz bleibt erhalten
        val mitErsatz = "{\"abgerufen\":1,\"werte\":{\"NGDP_RPCH\":{\"DEU\":{\"2025\":1.0}}},\"stand\":${Imf.STAND},\"ersatz\":{\"LUR\":{\"DEU\":{\"jahr\":2024,\"wert\":3.1,\"quelle\":\"WB\"}}}}"
        val e = Imf.lesenGespeichert(mitErsatz)!!
        assertEquals(3.1, e.ersatz["LUR"]!!["DEU"]!!.wert, 0.0)
        assertNull(Imf.lesenGespeichert("kein json"))
        assertNull(Imf.lesenGespeichert("{\"werte\":{\"NGDP_RPCH\":{\"DEU\":{\"2025\":null}}}}"))
    }

    @Test fun iwfZahlenParsenWieDouble() {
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
        val neu = Imf.lesen(text, 1L, setOf("DEU"))!!.werte[Imf.WACHSTUM]!!["DEU"]!!
        for ((i, z) in zahlen.withIndex()) assertEquals(z, z.toDouble(), neu[2000 + i]!!, 0.0)
    }

    @Test fun iwfAllokationSinkt() {
        val (text, gueltig) = antwort(Random(4))
        val baum = belegt { Imf.lesenBaum(text, 1L, gueltig) }
        val strom = belegt { Imf.lesen(text, 1L, gueltig) }
        val gespeichert = Imf.schreiben(Imf.lesen(text, 1L, gueltig)!!)
        val gBaum = belegt { Imf.lesenGespeichertBaum(gespeichert) }
        val gStrom = belegt { Imf.lesenGespeichert(gespeichert) }
        println("IWF Abruf (${text.length / 1024} KB Text): Baum ${mb(baum)}, Strom ${mb(strom)}; gespeichert (${gespeichert.length / 1024} KB): Baum ${mb(gBaum)}, Strom ${mb(gStrom)}")
        assertTrue("Abruf: $baum gegen $strom", strom * 3 < baum)
        assertTrue("gespeichert: $gBaum gegen $gStrom", gStrom * 3 < gBaum)
    }

    // ------------------------------------------------------------------ FRED-Tabellen

    private fun fredAlt(csv: String): List<Pair<Long, Double>> =
        csv.lineSequence().drop(1).mapNotNull { z ->
            val f = z.split(',')
            val t = runCatching { LocalDate.parse(f.getOrNull(0)?.trim().orEmpty()).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            t to w
        }.distinctBy { it.first }.sortedBy { it.first }.toList()

    @Test fun fredLesenGleichWieAlt() {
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
        for (f in faelle) assertEquals(f, fredAlt(f), Fruehindikatoren.fredLesen(f))
        val zufall = Random(5)
        repeat(200) {
            val sb = StringBuilder("DATE,VALUE\n")
            repeat(zufall.nextInt(60)) {
                val tag = LocalDate.of(2020, 1, 1).plusDays(zufall.nextLong(0, 400))
                sb.append(if (zufall.nextInt(15) == 0) "x$tag" else tag.toString()).append(',')
                    .append(if (zufall.nextInt(10) == 0) "." else "%.2f".format(java.util.Locale.ROOT, zufall.nextDouble() * 9)).append(if (zufall.nextBoolean()) "\n" else "\r\n")
            }
            val csv = sb.toString()
            assertEquals(csv, fredAlt(csv), Fruehindikatoren.fredLesen(csv))
        }
    }

    private fun fredTabelle(tage: Int): String =
        "observation_date,BAMLH0A0HYM2\n" + (0 until tage).joinToString("\n") { LocalDate.of(2022, 1, 1).plusDays(it.toLong()) .toString() + "," + "%.2f".format(java.util.Locale.ROOT, 3 + (it % 90) / 10.0) }

    @Test fun fredLesenAllokationSinkt() {
        val csv = fredTabelle(750)
        val alt = belegt { fredAlt(csv) }
        val neu = belegt { Fruehindikatoren.fredLesen(csv) }
        println("FRED-Tabelle 750 Tage: alt ${mb(alt)}, neu ${mb(neu)}")
        assertTrue("$alt gegen $neu", neu * 2 < alt)
    }

    // ------------------------------------------------------------------ US-Finanzministerium

    // Die fruehere Fassung von BrokerExport.zeit: drei Muster je Aufruf neu uebersetzt
    private fun zeitAlt(datum: String, uhrzeit: String = ""): Long {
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
        // Tage seit 1970 wie BrokerExport.tage (prueft nicht, ob der Tag im Monat vorkommt)
        val y = if (m <= 2) j - 1 else j
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + t - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val tage = era * 146_097L + doe - 719_468L
        return tage * 86_400_000L + ms - vms
    }

    // Die fruehere Fassung von Fruehwarnung.treasuryLesen
    private fun treasuryAlt(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"').lowercase() }
        val i3 = kopf.indexOf("3 mo"); val i10 = kopf.indexOf("10 yr")
        if (i3 < 0 || i10 < 0) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val d = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").matchEntire(f.getOrNull(0)?.trim()?.trim('"').orEmpty()) ?: return@mapNotNull null
            val t = zeitAlt("${d.groupValues[3]}-${d.groupValues[1]}-${d.groupValues[2]}")
            val a = f.getOrNull(i3)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            val b = f.getOrNull(i10)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            t to (b - a)
        }.sortedBy { it.first }
    }

    private fun treasuryTabelle(jahr: Int): String =
        "Date,1 Mo,2 Mo,3 Mo,4 Mo,6 Mo,1 Yr,2 Yr,3 Yr,5 Yr,7 Yr,10 Yr,20 Yr,30 Yr\n" +
            (0 until 250).joinToString("\n") { i ->
                val d = LocalDate.of(jahr, 1, 1).plusDays(i.toLong() * 3 / 2)
                "%02d/%02d/%d".format(d.monthValue, d.dayOfMonth, d.year) + "," + (1..13).joinToString(",") { "%.2f".format(java.util.Locale.ROOT, 3.0 + (i + it) % 17 / 10.0) }
            }

    @Test fun zeitGleichWieAlt() {
        val faelle = listOf(
            "2025-01-31", "31.01.2025", "31-01-2025", "31/01/2025", "2025-1-3", "2025-01-31T08:53:13+02:00", "2025-01-31T08:53:13Z",
            "2025-01-31 08:53", "2025-01-31T08:53:13.123-05:30", "13/13/2025", "2025-13-01", "kein Datum", "", "  2025-06-30  ", "2025-12-31T23:59:59+00:00",
        )
        for (f in faelle) assertEquals(f, zeitAlt(f), BrokerExport.zeit(f))
        assertEquals(zeitAlt("2025-01-31", "10:15:30"), BrokerExport.zeit("2025-01-31", "10:15:30"))
    }

    @Test fun treasuryLesenLiefertDieReihe() {
        val csv = treasuryTabelle(2025)
        val reihe = Fruehwarnung.treasuryLesen(csv)
        assertEquals(250, reihe.size)
        assertEquals(treasuryAlt(csv), reihe)
        assertTrue(reihe.zipWithNext().all { (a, b) -> a.first < b.first })
        val z = csv.lines()[1].split(',')
        assertEquals(z[11].toDouble() - z[3].toDouble(), reihe.first().second, 1e-9)
    }

    @Test fun treasuryRandfaelle() {
        val kopf = "Date,1 Mo,3 Mo,10 Yr\n"
        val csv = kopf + listOf(
            "01/05/2025,4.1,4.2,4.5", "02/30/2025,1,2,3", "13/01/2025,1,2,3", "01/32/2025,1,2,3", "1/5/2025,1,2,3", "\"01/06/2025\",4.0,4.1,4.6",
            "01/07/2025,4.0,x,4.6", "01/08/2025,4.0,4.1", "01/09/2025", "", "02/29/2024,1,2,5", "02/29/2025,1,2,5", "03/01/2025 ,1, 2 , 3 ", "12/31/2025,1,2,3,4,5",
        ).joinToString("\n")
        assertEquals(treasuryAlt(csv), Fruehwarnung.treasuryLesen(csv))
        assertEquals(emptyList<Pair<Long, Double>>(), Fruehwarnung.treasuryLesen("Date,1 Mo\n01/05/2025,1"))
        assertEquals(emptyList<Pair<Long, Double>>(), Fruehwarnung.treasuryLesen(""))
    }

    @Test fun treasuryAllokationSinkt() {
        val csv = treasuryTabelle(2025)
        val alt = belegt { repeat(3) { treasuryAlt(csv) } }
        val neu = belegt { repeat(3) { Fruehwarnung.treasuryLesen(csv) } }
        println("US-Finanzministerium, drei Tabellen zu 250 Zeilen: alt ${mb(alt)}, neu ${mb(neu)}")
        assertTrue("$alt gegen $neu", neu * 2 < alt)
    }

    // ------------------------------------------------------------------ Gesamtbild

    @Test fun gesamtPunkteWieRangliste() {
        val (text, gueltig) = antwort(Random(6), mitLuecken = true)
        val d = Imf.lesen(text, 1L, gueltig)!!
        val zusatz = mapOf(
            "DEU" to GlobusGesamt.zusatz(81.0, mapOf("PV" to 70.0, "GE" to 90.0, "RL" to 92.0), 0, 0, 0, 1),
            "AAA" to GlobusGesamt.zusatz(60.0, emptyMap(), 2, 3, 1, 4),
        )
        val codes = GlobusGesamt.laender(d) + zusatz.keys + setOf("NIX", "ZZZ")
        for (jahr in listOf(2019, 2024, 2026)) {
            val rang = GlobusGesamt.rangliste(d, codes, jahr, zusatz).associate { it.code to it.wert }
            for (c in codes) assertEquals("$c $jahr", GlobusGesamt.rechnen(d, c, jahr, zusatz[c])?.punkte, rang[c])
        }
    }

    @Test fun gesamtZweimalRechnenKostetMehrAlsEinmal() {
        val (text, gueltig) = antwort(Random(7))
        val d = Imf.lesen(text, 1L, gueltig)!!
        val codes = GlobusGesamt.laender(d)
        val einmal = belegt { GlobusGesamt.rangliste(d, codes, 2026, emptyMap()) }
        val zweimal = belegt { GlobusGesamt.rangliste(d, codes, 2026, emptyMap()); codes.forEach { GlobusGesamt.rechnen(d, it, 2026, null)?.punkte } }
        println("Gesamtbild fuer ${codes.size} Laender: einmal ${mb(einmal)}, wie bisher Rangliste und Ebene getrennt ${mb(zweimal)}")
        assertTrue(zweimal > einmal * 3 / 2)
    }
}
