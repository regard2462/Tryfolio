package app.tryfolio.engine

import app.tryfolio.engine.LangeReihen.Anlage
import app.tryfolio.engine.LangeReihen.Jahre
import app.tryfolio.i18n.LangeSichtTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Long view in the comparison: selection, common period, holding periods, scale and avoidance of the labels.
class Fassung078LangeSichtVergleichTest {
    private val namen = LangeReihen.VORGABEN.map { it.name }

    private val anlagen = mapOf(
        Anlage.AKTIEN_USA to Jahre(1900, List(40) { 0.04 + (it % 5) * 0.03 - 0.05 }),
        Anlage.ANLEIHEN to Jahre(1920, List(20) { 0.02 }),
    )

    private fun mix(aktien: Double, anleihen: Double) =
        LangeReihen.assetMix(anlagen, mapOf(Anlage.AKTIEN_USA to aktien, Anlage.ANLEIHEN to anleihen))

    // ------------------------------------------------------------ Selection

    @Test fun defaultAndParsing() {
        assertEquals(listOf("A100", "A60"), LangeVergleich.readFrom("", namen))
        assertEquals(listOf("A100", "A60"), LangeVergleich.readFrom("unbekannt", namen))
        assertEquals(listOf("A40", "A80"), LangeVergleich.readFrom("A40, A80", namen))
        assertEquals(listOf("A40"), LangeVergleich.readFrom("A40,A40", namen))
        // never more than MAX, the last named ones remain
        assertEquals(listOf("A80", "A60", "A40"), LangeVergleich.readFrom("A100,A80,A60,A40", namen))
        // without the default names (for example without gold) the first valid one applies
        assertEquals(listOf("A40"), LangeVergleich.standardSelection(listOf("A40", "A80")))
        assertEquals(listOf("A100"), LangeVergleich.standardSelection(listOf("A100", "A80")))
        assertEquals(emptyList<String>(), LangeVergleich.standardSelection(emptyList()))
    }

    @Test fun toggleIt() {
        val a = listOf("A100", "A60")
        assertEquals(listOf("A100", "A60", "A40"), LangeVergleich.toggleIt(a, "A40"))
        assertEquals(listOf("A60"), LangeVergleich.toggleIt(a, "A100"))
        // the last choice remains
        assertEquals(listOf("A60"), LangeVergleich.toggleIt(listOf("A60"), "A60"))
        // a fourth tap replaces the oldest choice
        assertEquals(listOf("A60", "A40", "A80"), LangeVergleich.toggleIt(listOf("A100", "A60", "A40"), "A80"))
        // writing and reading are reversible
        val l = listOf("A80", "GOLD10", "VIER")
        assertEquals(l, LangeVergleich.readFrom(LangeVergleich.writeOut(l), namen))
    }

    // ------------------------------------------------------------ Common period

    @Test fun trimCard() {
        val a100 = mix(1.0, 0.0)!!
        val a60 = mix(0.6, 0.4)!!
        assertEquals(1900, a100.von)
        assertEquals(1939, a100.bis)
        assertEquals(1920, a60.von)
        val z = LangeVergleich.trimCard(listOf(a100, a60))!!
        assertEquals(listOf(1920, 1920), z.map { it.von })
        assertEquals(listOf(1939, 1939), z.map { it.bis })
        assertEquals(listOf(21, 21), z.map { it.verlauf.size })
        assertEquals(1.0, z[0].verlauf[0], 0.0)
        // the layout recalculates from the common start
        var v = 1.0
        for (j in 1920..1939) v *= 1.0 + a100.renditen[j - 1900]
        assertEquals(v, z[0].verlauf.last(), 1e-9)
        // the narrower mix stays the same
        assertTrue(z[1] === a60)
        // a single mix stays unchanged
        assertTrue(LangeVergleich.trimCard(listOf(a100))!![0] === a100)
        assertNull(LangeVergleich.trimCard(emptyList()))
    }

    @Test fun clippingOutsideAndWithoutOverlap() {
        val a100 = mix(1.0, 0.0)!!
        assertNull(LangeReihen.trimmedResult(a100, 1890, 1900))
        assertNull(LangeReihen.trimmedResult(a100, 1930, 1920))
        assertNull(LangeReihen.trimmedResult(a100, 1930, 1950))
        val frueh = LangeReihen.resultFromReturns(1900, DoubleArray(5) { 0.03 })!!
        val spaet = LangeReihen.resultFromReturns(1950, DoubleArray(5) { 0.03 })!!
        assertNull(LangeVergleich.trimCard(listOf(frueh, spaet)))
        assertEquals(1904, frueh.bis)
        assertNull(LangeReihen.resultFromReturns(1900, DoubleArray(0)))
    }

    // ------------------------------------------------------------ Holding periods and table values

    @Test fun holdingPeriods() {
        val z = LangeVergleich.trimCard(listOf(mix(1.0, 0.0)!!, mix(0.6, 0.4)!!))!!
        // 20 years of layout: 30 years are missing for both
        assertEquals(listOf(1, 5, 10, 20), LangeVergleich.commonDurations(z))
        assertEquals(10, LangeVergleich.chooseDuration(listOf(1, 5, 10, 20), 10))
        assertEquals(10, LangeVergleich.chooseDuration(listOf(1, 5, 10, 20), 30))
        assertEquals(5, LangeVergleich.chooseDuration(listOf(1, 5), 30))
        assertNull(LangeVergleich.chooseDuration(emptyList(), 10))
        val h = LangeVergleich.holdingFor(z[0], 10)!!
        assertEquals(11, h.faelle)
        assertTrue(h.verlust in 0.0..1.0)
        assertNull(LangeVergleich.holdingFor(z[0], 30))
        // common durations without common periods do not exist for a shorter mix alone either
        val kurz = LangeReihen.resultFromReturns(1900, DoubleArray(6) { 0.01 })!!
        assertEquals(listOf(1, 5), LangeVergleich.commonDurations(listOf(kurz, z[0])))
    }

    @Test fun returnAndDrawdownAfterClipping() {
        val a100 = mix(1.0, 0.0)!!
        val z = LangeVergleich.trimCard(listOf(a100, mix(0.6, 0.4)!!))!!
        val erwartet = (Math.pow(z[0].verlauf.last(), 1.0 / 20) - 1.0) * 100.0
        assertEquals(erwartet, z[0].rendite, 1e-9)
        val r = z[0].rueckgang
        if (r != null) {
            assertTrue(r.hoch >= z[0].von - 1 && r.tief <= z[0].bis)
            val e = r.erholt
            if (e != null) assertEquals(e - r.hoch, r.jahreBisErholt!!)
        }
    }

    // ------------------------------------------------------------ Scale and avoidance

    @Test fun logScale() {
        val s = LangeVergleich.logScale(listOf(doubleArrayOf(1.0, 10.0), doubleArrayOf(1.0, 100.0)))!!
        assertEquals(0.0, s.n(1.0), 1e-12)
        assertEquals(1.0, s.n(100.0), 1e-12)
        assertEquals(0.5, s.n(10.0), 1e-12)
        assertNull(LangeVergleich.logScale(listOf(doubleArrayOf(1.0, 1.0))))
        assertNull(LangeVergleich.logScale(emptyList()))
        val rand = 0.1f
        assertEquals(0.1f, LangeVergleich.yFraction(1.0, rand), 1e-6f)
        assertEquals(0.9f, LangeVergleich.yFraction(0.0, rand), 1e-6f)
    }

    private fun checkFallback(mitten: List<Float>, hoehen: List<Float>, gesamt: Float) {
        val oben = LangeVergleich.avoidOverlap(mitten, hoehen, gesamt)
        assertEquals(mitten.size, oben.size)
        for (i in oben.indices) {
            assertTrue("innerhalb oben", oben[i] >= 0f)
            assertTrue("innerhalb unten", oben[i] + hoehen[i] <= gesamt + 1e-3f)
            for (j in oben.indices) if (i != j && mitten[i] < mitten[j]) {
                assertTrue("keine Ueberlappung", oben[i] + hoehen[i] <= oben[j] + 1e-3f)
            }
        }
    }

    @Test fun avoidOverlap() {
        // far apart: every label is centred on its line
        val frei = LangeVergleich.avoidOverlap(listOf(20f, 70f, 120f), listOf(20f, 20f, 20f), 140f)
        assertEquals(listOf(10f, 60f, 110f), frei)
        // close together, in any order
        checkFallback(listOf(60f, 62f, 64f), listOf(30f, 30f, 30f), 140f)
        checkFallback(listOf(64f, 60f, 62f), listOf(30f, 36f, 30f), 140f)
        // at the top and bottom edge
        checkFallback(listOf(2f, 3f, 4f), listOf(30f, 30f, 30f), 140f)
        checkFallback(listOf(138f, 139f, 140f), listOf(30f, 30f, 30f), 140f)
        // same position
        checkFallback(listOf(70f, 70f), listOf(30f, 30f), 140f)
        // the ranking of the lines remains: what lies higher is shown higher
        val o = LangeVergleich.avoidOverlap(listOf(100f, 95f, 98f), listOf(30f, 30f, 30f), 140f)
        assertTrue(o[1] < o[2] && o[2] < o[0])
        assertEquals(emptyList<Float>(), LangeVergleich.avoidOverlap(emptyList(), emptyList(), 140f))
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsOf() {
        assertEquals(LangeSichtTexte.keyOf(true), LangeSichtTexte.keyOf(false))
        for (k in listOf("leer.mehr", "t.erholt", "t.offen", "t.verlust", "t.zeitraum", "halte.kurz.mehr")) {
            assertTrue(k, k in LangeSichtTexte.keyOf(true))
            for (d in listOf(true, false)) {
                val t = LangeSichtTexte.text(d, k, listOf("1", "2", "3", "4"))
                assertTrue(k, t.isNotBlank() && !t.contains('{') && !t.contains('–') && !t.contains('—') && !t.contains('…'))
            }
        }
        assertEquals("10 Jahre: Anteil der Zeiträume mit realem Verlust, 60/40 4 %", LangeSichtTexte.text(true, "halte.kurz.mehr", listOf("10 Jahre", "60/40 4 %")))
        assertEquals("1915 to 1920", LangeSichtTexte.text(false, "t.zeitraum", listOf("1915", "1920")))
    }
}
