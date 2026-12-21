package app.tryfolio.engine

import app.tryfolio.i18n.JodiWeltTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.tryfolio.market.JodiAbruf
import java.time.LocalDate

// JODI: stocks and production per country and month: read file, ranking, sum against previous year, texts, fetch and evaluation of the CSV.
class Fassung094JodiWeltTest {

    // 14 months from 2025-01 to 2026-02; A and B report everything, C stocks only in the last month
    private val text = """
        {"stand":"2026-04-10","quelle":"Test","ab":"2025-01","ist":"2026-02",
         "oel":{"laender":[
           {"c":"AA","en":"Alpha","de":"Alpha-Land","f":[100,100,100,100,100,100,100,100,100,100,100,100,120,120],"l":[1000,1000,1000,1000,1000,1000,1000,1000,1000,1000,1000,1000,1100,1200]},
           {"c":"BB","en":"Beta","f":[50,50,50,50,50,50,50,50,50,50,50,50,50,null],"l":[500,500,500,500,500,500,500,500,500,500,500,500,400,300]},
           {"c":"CC","en":"Gamma","f":[10,10,10,10,10,10,10,10,10,10,10,10,10,10],"l":[null,null,null,null,null,null,null,null,null,null,null,null,null,100]}]},
         "gas":{"laender":[{"c":"AA","en":"Alpha","f":[1,1,1,1,1,1,1,1,1,1,1,1,1,1],"l":[2,2,2,2,2,2,2,2,2,2,2,2,2,2]}]}}
    """.trimIndent()

    @Test fun dateiWirdGelesen() {
        val d = JodiWelt.lesen(text)!!
        assertEquals(14, d.monate)
        assertEquals(OelWelt.monat("2025-01"), d.abMonat)
        assertEquals("Alpha-Land", d.oel!!.laender[0].name(true))
        assertEquals("Beta", d.oel!!.laender[1].name(true))
        assertTrue(JodiWelt.hat(d.gas, lager = true))
    }

    @Test fun unpassendeDateienWerdenAbgelehnt() {
        assertNull(JodiWelt.lesen("kaputt"))
        // Series shorter than the months
        assertNull(JodiWelt.lesen(text.replace("\"f\":[10,10,10,10,10,10,10,10,10,10,10,10,10,10]", "\"f\":[10,10]")))
        // End before start
        assertNull(JodiWelt.lesen(text.replace("\"ist\":\"2026-02\"", "\"ist\":\"2024-02\"")))
        assertNull(JodiWelt.lesen(text.replace("\"stand\":\"2026-04-10\"", "\"stand\":\"x\"")))
    }

    @Test fun dateiOhneLaenderZeigtNichts() {
        val d = JodiWelt.lesen("{\"stand\":\"2026-11-14\",\"quelle\":\"x\",\"ab\":\"2000-01\",\"ist\":\"2000-01\"}")!!
        assertFalse(JodiWelt.hat(d.oel, false))
        assertFalse(JodiWelt.hat(d.gas, true))
    }

    @Test fun rangfolgeMitAnteilUndVorjahr() {
        val d = JodiWelt.lesen(text)!!
        // Stocks: all three report in the last month
        val l = JodiWelt.rang(d, d.oel!!, lager = true, mindestens = 3)!!
        assertEquals(OelWelt.monat("2026-02"), l.monat)
        assertEquals(1600.0, l.summe, 1e-9)
        assertEquals(listOf("AA", "BB", "CC"), l.eintraege.map { it.land.c })
        assertEquals(75.0, l.eintraege[0].anteil, 1e-9)
        assertEquals(20.0, l.eintraege[0].aenderung!!, 1e-9)
        assertEquals(-40.0, l.eintraege[1].aenderung!!, 1e-9)
        assertNull(l.eintraege[2].aenderung)
        // Production: BB is missing in the last month, with two countries the last month applies
        val f2 = JodiWelt.rang(d, d.oel!!, lager = false, mindestens = 2)!!
        assertEquals(OelWelt.monat("2026-02"), f2.monat)
        assertEquals(listOf("AA", "CC"), f2.eintraege.map { it.land.c })
        // with three required countries the month before applies, there with BB
        val f3 = JodiWelt.rang(d, d.oel!!, lager = false, mindestens = 3)!!
        assertEquals(OelWelt.monat("2026-01"), f3.monat)
        assertEquals(listOf("AA", "BB", "CC"), f3.eintraege.map { it.land.c })
        assertEquals(100.0, f3.spitze(3), 1e-9)
    }

    @Test fun kopfzahlUndWeitereLaenderPassenZusammen() {
        val laender = (1..14).joinToString(",") { """{"c":"L$it","en":"Land $it","f":[${(1..14).joinToString(",") { (20 - it).toString() }}],"l":[]}""" }
        val d = JodiWelt.lesen("""{"stand":"2026-04-10","ab":"2025-01","ist":"2026-02","oel":{"laender":[$laender]}}""")!!
        val r = JodiWelt.rang(d, d.oel!!, lager = false)!!
        assertEquals(14, r.eintraege.size)
        assertEquals(4, r.weitere(10).size)
        assertEquals(r.eintraege.size, 10 + r.weitere(10).size)
        // the row of the further countries says "Weitere" (further), not "Alle" (all), so that it does not contradict the head count
        assertTrue(JodiWeltTexte.text(true, "alleL").startsWith("Weitere"))
        assertTrue(JodiWeltTexte.text(false, "alleF").startsWith("More"))
    }

    @Test fun summeNurAusLaendernMitBeidenMonaten() {
        val d = JodiWelt.lesen(text)!!
        val m = OelWelt.monat("2026-02")!!
        // CC had no stocks a year ago and does not count: now 1200 + 300, a year ago 1000 + 500
        val s = JodiWelt.summeGegenVorjahr(d, d.oel!!, true, m)!!
        assertEquals(1500.0, s.jetzt, 1e-9)
        assertEquals(1500.0, s.vorjahr, 1e-9)
        assertEquals(2, s.laender)
        assertEquals(0.0, s.aenderung, 1e-9)
        // fewer than twelve months of lead: no sum
        assertNull(JodiWelt.summeGegenVorjahr(d, d.oel!!, true, OelWelt.monat("2025-06")!!))
    }

    @Test fun textePassenZusammen() {
        assertEquals(JodiWeltTexte.schluessel(true), JodiWeltTexte.schluessel(false))
        val k = JodiWeltTexte.schluessel(true)
        listOf("OEL", "GAS").forEach { t -> listOf("titel", "kern", "l", "f", "info", "quelle").forEach { assertTrue("$it.$t", "$it.$t" in k) } }
        listOf(true, false).forEach { de ->
            k.forEach { key ->
                val t = JodiWeltTexte.text(de, key)
                assertTrue(key, t.isNotEmpty())
                assertFalse(key, t.contains("—") || t.contains(" – "))
            }
        }
        assertEquals("Rohöllager von 40 Ländern, Mio. Barrel", JodiWeltTexte.text(true, "kern.OEL", listOf("40")))
        assertEquals("Gas stocks of 12 countries, bcm", JodiWeltTexte.text(false, "kern.GAS", listOf("12")))
    }

    // ------------------------------------------------------------ fetch and evaluation of the CSV

    private val kopf = "REF_AREA,TIME_PERIOD,ENERGY_PRODUCT,FLOW_BREAKDOWN,UNIT_MEASURE,OBS_VALUE,ASSESSMENT_CODE"
    private val codes = listOf("US", "SA", "CA", "CN", "MX", "BR", "AR", "CO", "VE", "EC", "PE", "GB", "DE", "FR", "IT", "ES", "NL", "NO", "DK", "PL", "AT", "CH")

    // Oil CSV: per country and month production (KBD) and stocks (KBBL); wert(code, monatIndex) gives the production
    private fun oelCsv(monate: List<String>, wert: (String, Int) -> String = { _, _ -> "100.0" }): String {
        val z = StringBuilder(kopf).append('\n')
        for (c in codes) monate.forEachIndexed { i, m ->
            z.append("$c,$m,CRUDEOIL,INDPROD,KBD,${wert(c, i)},1\n")
            z.append("$c,$m,CRUDEOIL,CLOSTLV,KBBL,${1000 + i},1\n")
            z.append("$c,$m,CRUDEOIL,CLOSTLV,KL,-,1\n")
            z.append("$c,$m,NGL,INDPROD,KBD,5,1\n")
        }
        return z.toString()
    }

    private val monate2025 = (1..12).map { "2025-%02d".format(it) }

    @Test fun csvWirdNachProduktFlussUndEinheitGelesen() {
        val roh = JodiAbruf.Roh()
        JodiAbruf.lesen(oelCsv(monate2025.take(3)), "oel", roh)
        assertEquals(codes.size, roh.laender.size)
        val us = roh.laender.getValue("US")
        assertEquals(setOf("f", "l"), us.keys)
        assertEquals(3, us.getValue("f").size)
        assertEquals(100.0, us.getValue("f")[OelWelt.monat("2025-02")!!]!!, 0.0)
        assertEquals(1001.0, us.getValue("l")[OelWelt.monat("2025-02")!!]!!, 0.0)
        // Missing values and other products are absent
        val leer = JodiAbruf.Roh()
        JodiAbruf.lesen("$kopf\nUS,2025-01,CRUDEOIL,INDPROD,KBD,x,1\nUS,2025-02,NGL,INDPROD,KBD,5,1\n", "oel", leer)
        assertTrue(leer.laender.isEmpty())
        // Without the columns of the header nothing remains
        val falsch = JodiAbruf.Roh()
        JodiAbruf.lesen("a,b,c\n1,2,3\n", "oel", falsch)
        assertTrue(falsch.laender.isEmpty())
    }

    @Test fun gasWirdInMilliardenKubikmeternGespeichert() {
        val z = StringBuilder(kopf).append('\n')
        for (c in codes) for (m in monate2025) {
            z.append("$c,$m,NATGAS,INDPROD,M3,2500.0,1\n")
            z.append("$c,$m,NATGAS,INDPROD,TJ,99999,1\n")
            z.append("$c,$m,NATGAS,CLOSTLV,M3,4000.5,1\n")
        }
        val roh = JodiAbruf.Roh()
        JodiAbruf.lesen(z.toString(), "gas", roh)
        val d = JodiAbruf.datei(null, roh, LocalDate.of(2026, 3, 1))!!
        assertNull(d.oel)
        val us = d.gas!!.laender.first { it.c == "US" }
        assertEquals(2.5, us.f.last()!!, 1e-9)
        assertEquals(4.0, us.l.last()!!, 1e-3)
    }

    @Test fun dateiHatFensterUndNamenUndWirdAlsDateiGelesen() {
        val roh = JodiAbruf.Roh()
        JodiAbruf.lesen(oelCsv(monate2025), "oel", roh)
        // An area without a name (group) does not go into the file
        JodiAbruf.lesen("$kopf\nOECD,2025-12,CRUDEOIL,INDPROD,KBD,500,1\n", "oel", roh)
        val d = JodiAbruf.datei(roh, null, LocalDate.of(2026, 1, 20))!!
        assertEquals("2026-01-20", d.stand)
        assertEquals("2025-12", d.ist)
        assertEquals("2024-01", d.ab)
        assertEquals(JodiAbruf.MONATE, d.monate)
        val laender = d.oel!!.laender
        assertEquals(codes.size, laender.size)
        assertFalse(laender.any { it.c == "OECD" })
        val us = laender.first { it.c == "US" }
        assertEquals("USA", us.de)
        assertEquals("United States", us.en)
        assertEquals(JodiAbruf.MONATE, us.f.size)
        assertEquals(JodiAbruf.MONATE, us.l.size)
        assertNull(us.f.first())
        assertEquals(100.0, us.f.last()!!, 0.0)
        // The interface: written from the file and read again
        val z = JodiWelt.lesen(JodiWelt.schreiben(d))!!
        assertEquals(d.ab, z.ab)
        assertEquals(laender.size, z.oel!!.laender.size)
        assertEquals(us.f, z.oel!!.laender.first { it.c == "US" }.f)
    }

    @Test fun zuWenigeMeldendeLaenderGebenKeineDatei() {
        val roh = JodiAbruf.Roh()
        JodiAbruf.lesen(oelCsv(monate2025).lines().filter { l -> l.startsWith("REF") || codes.take(5).any { l.startsWith("$it,") } }.joinToString("\n"), "oel", roh)
        assertNull(JodiAbruf.datei(roh, null, LocalDate.of(2026, 1, 20)))
        assertNull(JodiAbruf.datei(null, null, LocalDate.of(2026, 1, 20)))
    }

    @Test fun plausibilitaetVerwirftAusreisserNegativeUndUnpassendeEinheiten() {
        val roh = JodiAbruf.Roh()
        // US: a single month at ten times; SA: negative value; CA: real slump over two months stays
        val wert = { c: String, i: Int ->
            when {
                c == "US" && i == 5 -> "1000.0"
                c == "SA" && i == 7 -> "-3.0"
                c == "CA" && (i == 5 || i == 6) -> "20.0"
                else -> "100.0"
            }
        }
        JodiAbruf.lesen(oelCsv(monate2025, wert), "oel", roh)
        JodiAbruf.plausibel(roh)
        val m = { i: Int -> OelWelt.monat(monate2025[i])!! }
        assertNull(roh.laender.getValue("US").getValue("f")[m(5)])
        assertEquals(100.0, roh.laender.getValue("US").getValue("f")[m(4)]!!, 0.0)
        assertNull(roh.laender.getValue("SA").getValue("f")[m(7)])
        assertEquals(20.0, roh.laender.getValue("CA").getValue("f")[m(5)]!!, 0.0)
        assertEquals(20.0, roh.laender.getValue("CA").getValue("f")[m(6)]!!, 0.0)

        // Production per month (KBBL) against daily average (KBD): does not fit -> discarded; if KBD is missing -> from KBBL
        val e = JodiAbruf.Roh()
        JodiAbruf.lesen(
            "$kopf\nUS,2025-01,CRUDEOIL,INDPROD,KBD,100,1\nUS,2025-01,CRUDEOIL,INDPROD,KBBL,3100,1\n" +
                "US,2025-02,CRUDEOIL,INDPROD,KBD,100,1\nUS,2025-02,CRUDEOIL,INDPROD,KBBL,9000,1\n" +
                "DE,2025-01,CRUDEOIL,INDPROD,KBBL,620,1\n", "oel", e,
        )
        JodiAbruf.plausibel(e)
        assertEquals(100.0, e.laender.getValue("US").getValue("f")[OelWelt.monat("2025-01")!!]!!, 0.0)
        assertNull(e.laender.getValue("US").getValue("f")[OelWelt.monat("2025-02")!!])
        assertEquals(20.0, e.laender.getValue("DE").getValue("f")[OelWelt.monat("2025-01")!!]!!, 1e-9)
    }

    @Test fun neueWerteErsetzenGespeicherteUndLuckenBleiben() {
        val alt = JodiAbruf.Roh().also { JodiAbruf.lesen(oelCsv(monate2025) { _, _ -> "100.0" }, "oel", it) }
            .let { JodiAbruf.datei(it, null, LocalDate.of(2026, 1, 5))!! }
        val neuRoh = JodiAbruf.Roh().also {
            JodiAbruf.lesen(oelCsv(listOf("2026-01", "2026-02")) { c, i -> if (c == "US" && i == 1) "x" else "150.0" }, "oel", it)
        }
        val neu = JodiAbruf.datei(neuRoh, null, LocalDate.of(2026, 3, 5))!!
        val z = JodiAbruf.zusammen(alt, neu)
        assertEquals("2026-02", z.ist)
        assertEquals("2024-03", z.ab)
        assertEquals("2026-03-05", z.stand)
        val us = z.oel!!.laender.first { it.c == "US" }
        // December 2025 from the stored state, January and February from the new files
        assertEquals(100.0, us.f[us.f.size - 3]!!, 0.0)
        assertEquals(150.0, us.f[us.f.size - 2]!!, 0.0)
        // US reports nothing in February: value stays empty
        assertNull(us.f.last())
        assertEquals(150.0, z.oel!!.laender.first { it.c == "DE" }.f.last()!!, 0.0)
        // Without stored state the new file applies
        assertEquals(neu, JodiAbruf.zusammen(null, neu))
    }

    @Test fun adressenUndAusgabeNummer() {
        assertEquals(
            listOf(
                "https://www.jodidata.org/_resources/files/downloads/oil-data/annual-csv/primary/primaryyear2026.csv",
                "https://www.jodidata.org/_resources/files/downloads/oil-data/annual-csv/primary/2026.csv",
            ),
            JodiAbruf.oelAdressen(2026),
        )
        val liste = """{"publicationId":30,"files":[{"filename":"GAS_world_NewFormat.zip","format":"CSV","ignore":false}]}"""
        assertEquals(30, JodiAbruf.gasAusgabe(liste))
        assertNull(JodiAbruf.gasAusgabe("""{"publicationId":0,"files":[]}"""))
        assertNull(JodiAbruf.gasAusgabe("""{"publicationId":30,"files":[{"filename":"other.zip"}]}"""))
        assertEquals("https://www.jodidata.org/jodi-publisher/gas/30/GAS_world_NewFormat.zip", JodiAbruf.GAS_ZIP.format(30))
    }
}
