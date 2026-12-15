package app.tryfolio.engine

import app.tryfolio.engine.Einsichten.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

// Einsichten (engine/Einsichten.kt): Faelle, Schwellen und eingesetzte Werte, von Hand gerechnet.
class EinsichtenTest {

    // Einfacher Formatierer: Punkt als Dezimalzeichen, Prozent ohne Leerzeichen
    private val f = object : Einsichten.Format {
        override fun pct(v: Double, stellen: Int) = String.format(Locale.ROOT, "%.${stellen}f", v) + "%"
        override fun zahl(v: Double, stellen: Int) = String.format(Locale.ROOT, "%.${stellen}f", v)
        override fun preis(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        override fun kompakt(v: Double) = String.format(Locale.ROOT, "%.0f", v)
    }

    // ------------------------------------------------------------ Lage im 52-Wochen-Bereich

    @Test
    fun lageImOberenDrittel() {
        // 90 gegen Hoch 100 und Tief 60: Abstand zum Hoch 90/100-1 = -10 %, Lage (90-60)/(100-60) = 75 %
        val e = Einsichten.lage(Einsichten.Lage(90.0, 100.0, 60.0), f)!!
        assertEquals(Art.LAGE_52, e.art)
        assertEquals("mitteO", e.fall)
        // 90/100-1 liegt knapp unter 10 %, darum eine Nachkommastelle
        assertEquals(listOf("10.0%"), e.args)
        assertEquals(-0.10, e.werte[0], 1e-9)
        assertEquals(0.50, e.werte[1], 1e-9)
        assertEquals(0.75, e.werte[2], 1e-9)
        assertEquals("75%", e.rechnung[5])
    }

    @Test
    fun lageMittleresUndUnteresDrittel() {
        // Lage (80-60)/40 = 50 % und (70-60)/40 = 25 %
        assertEquals("mitteM", Einsichten.lage(Einsichten.Lage(80.0, 100.0, 60.0), f)!!.fall)
        assertEquals("mitteU", Einsichten.lage(Einsichten.Lage(70.0, 100.0, 60.0), f)!!.fall)
    }

    @Test
    fun lageNaheHochUndNaheTief() {
        // 99/100-1 = -1 %: nahe am Hoch, eine Nachkommastelle unter 10 %
        val h = Einsichten.lage(Einsichten.Lage(99.0, 100.0, 60.0), f)!!
        assertEquals("hoch", h.fall)
        assertEquals(listOf("1.0%"), h.args)
        // 62/60-1 = 3,33 %: nahe am Tief
        val t = Einsichten.lage(Einsichten.Lage(62.0, 100.0, 60.0), f)!!
        assertEquals("tief", t.fall)
        assertEquals(listOf("3.3%"), t.args)
    }

    @Test
    fun lageAmHochUndAmTief() {
        assertEquals("amHoch", Einsichten.lage(Einsichten.Lage(100.0, 100.0, 60.0), f)!!.fall)
        assertEquals("amHoch", Einsichten.lage(Einsichten.Lage(104.0, 100.0, 60.0), f)!!.fall)
        assertEquals("amTief", Einsichten.lage(Einsichten.Lage(60.0, 100.0, 60.0), f)!!.fall)
    }

    @Test
    fun lageOhneBrauchbareDatenFehlt() {
        assertNull(Einsichten.lage(null, f))
        assertNull(Einsichten.lage(Einsichten.Lage(0.0, 100.0, 60.0), f))
        assertNull(Einsichten.lage(Einsichten.Lage(90.0, 0.0, 60.0), f))
        // Hoch unter Tief: Datenfehler
        assertNull(Einsichten.lage(Einsichten.Lage(90.0, 50.0, 60.0), f))
        // 151 ist mehr als das 1,5-fache des Hochs 100: passt nicht zur Spanne (andere Waehrung)
        assertNull(Einsichten.lage(Einsichten.Lage(151.0, 100.0, 60.0), f))
        assertNotNull(Einsichten.lage(Einsichten.Lage(150.0, 100.0, 60.0), f))
    }

    // ------------------------------------------------------------ KGV gegen den eigenen Median

    @Test
    fun kgvUeberUnterUndNahe() {
        // 2019-01-01 ist Tag 17897 seit 1970
        val ueber = Einsichten.kgv(Einsichten.KgvSchnitt(30.0, 25.0, 17897L, 20800L, 400), f)!!
        assertEquals("ueber", ueber.fall)
        assertEquals(listOf("30.0", "20%", "25.0", "2019"), ueber.args)
        assertEquals(0.2, ueber.werte[0], 1e-9)
        assertEquals("unter", Einsichten.kgv(Einsichten.KgvSchnitt(20.0, 25.0, 17897L, 20800L, 400), f)!!.fall)
        // 26/25-1 = 4 %, unter der Schwelle von 10 %
        assertEquals("gleich", Einsichten.kgv(Einsichten.KgvSchnitt(26.0, 25.0, 17897L, 20800L, 400), f)!!.fall)
        // Genau 10 % zaehlt als darueber: 27,5/25-1 = 10 %
        assertEquals("ueber", Einsichten.kgv(Einsichten.KgvSchnitt(27.5, 25.0, 17897L, 20800L, 400), f)!!.fall)
    }

    @Test
    fun kgvOhneMedianFehlt() {
        assertNull(Einsichten.kgv(null, f))
        assertNull(Einsichten.kgv(Einsichten.KgvSchnitt(-5.0, 25.0, 17897L, 20800L, 400), f))
        assertNull(Einsichten.kgv(Einsichten.KgvSchnitt(30.0, 0.0, 17897L, 20800L, 400), f))
    }

    @Test
    fun jahrAusTagGrenzen() {
        assertEquals(1970, Einsichten.jahrAusTag(0L))
        assertEquals(2019, Einsichten.jahrAusTag(17897L))
        assertEquals(2018, Einsichten.jahrAusTag(17896L))
    }

    // ------------------------------------------------------------ Operativer Hebel

    private fun jahre(umsatzNeu: Double, ergNeu: Double, umsatzAlt: Double = 100.0, ergAlt: Double = 100.0) =
        Einsichten.JahrePaar("2025", "2024", umsatzNeu, umsatzAlt, ergNeu, ergAlt)

    @Test
    fun hebelHoch() {
        // Umsatz 108/100-1 = 8 %, Gewinn 121/100-1 = 21 %, Hebel 21/8 = 2,625 (gerundet 2,6)
        val e = Einsichten.hebel(jahre(108.0, 121.0), f)!!
        assertEquals("hoch", e.fall)
        assertEquals(listOf("8.0%", "21%", "2.6"), e.args)
        assertEquals("2025", e.rechnung[0])
        assertEquals("2024", e.rechnung[1])
    }

    @Test
    fun hebelGleichUndSchwach() {
        // Hebel 2/2 = 1
        assertEquals("gleich", Einsichten.hebel(jahre(102.0, 102.0), f)!!.fall)
        // Gewinn +0,5 % bei Umsatz +2 %: Hebel 0,25
        assertEquals("schwachPlus", Einsichten.hebel(jahre(102.0, 100.5), f)!!.fall)
        // Gewinn faellt bei steigendem Umsatz
        assertEquals("schwachMinus", Einsichten.hebel(jahre(105.0, 95.0), f)!!.fall)
    }

    @Test
    fun hebelBeiSinkendemUmsatz() {
        // Umsatz -5 %, Gewinn -15 %: Hebel 3 verstaerkt den Rueckgang
        assertEquals("abwaerts", Einsichten.hebel(jahre(95.0, 85.0), f)!!.fall)
        // Gewinn -3 %: Hebel 0,6
        assertEquals("abwaertsMild", Einsichten.hebel(jahre(95.0, 97.0), f)!!.fall)
        assertEquals("abwaertsPlus", Einsichten.hebel(jahre(95.0, 105.0), f)!!.fall)
    }

    @Test
    fun hebelOhneBrauchbareGrundlageFehlt() {
        assertNull(Einsichten.hebel(null, f))
        // Umsatzaenderung von 1 % ist unter der Schwelle von 2 %
        assertNull(Einsichten.hebel(jahre(101.0, 150.0), f))
        // Verlust im neuen oder alten Jahr
        assertNull(Einsichten.hebel(jahre(108.0, -5.0), f))
        assertNull(Einsichten.hebel(jahre(108.0, 120.0, ergAlt = -10.0), f))
        assertNull(Einsichten.hebel(jahre(108.0, 120.0, umsatzAlt = 0.0), f))
    }

    // ------------------------------------------------------------ Bilanz der Gewinnueberraschungen

    @Test
    fun bilanzGemischt() {
        // +10 % und +5 % uebertroffen, 0 % im Rahmen, -10 % verfehlt (Schwelle 2 %)
        val e = Einsichten.bilanz(Einsichten.Quartale(listOf(1.10 to 1.0, 1.05 to 1.0, 1.0 to 1.0, 0.90 to 1.0)), f)!!
        assertEquals("gemischt", e.fall)
        assertEquals(listOf("4", "2", "1"), e.args)
        assertEquals("2%", e.rechnung[0])
        assertEquals("1", e.rechnung[4])
    }

    @Test
    fun bilanzAlleKeineUndRahmen() {
        assertEquals("alle", Einsichten.bilanz(Einsichten.Quartale(listOf(1.10 to 1.0, 1.20 to 1.0, 1.30 to 1.0)), f)!!.fall)
        assertEquals("keine", Einsichten.bilanz(Einsichten.Quartale(listOf(0.5 to 1.0, 0.6 to 1.0, 0.7 to 1.0)), f)!!.fall)
        assertEquals("rahmen", Einsichten.bilanz(Einsichten.Quartale(listOf(1.01 to 1.0, 0.99 to 1.0, 1.0 to 1.0)), f)!!.fall)
    }

    @Test
    fun bilanzWertetNurDieLetztenVierUndBrauchtDrei() {
        // Das fuenfte Quartal von hinten (verfehlt) zaehlt nicht mit
        val e = Einsichten.bilanz(Einsichten.Quartale(listOf(0.5 to 1.0, 1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0)), f)!!
        assertEquals("alle", e.fall)
        assertEquals("4", e.args[0])
        assertNull(Einsichten.bilanz(Einsichten.Quartale(listOf(1.1 to 1.0, 1.1 to 1.0)), f))
        // Erwartung 0 ergibt keine Abweichung und zaehlt nicht
        assertNull(Einsichten.bilanz(Einsichten.Quartale(listOf(1.1 to 0.0, 1.1 to 0.0, 1.1 to 1.0)), f))
    }

    // ------------------------------------------------------------ Segment

    @Test
    fun segmentVornUndStark() {
        val vorn = Einsichten.segment(Einsichten.Segmente(listOf("Cloud" to 0.45, "Ads" to 0.55, "Other" to 0.10), 2025), f)!!
        assertEquals("vorn", vorn.fall)
        assertEquals(listOf("Ads", "55%"), vorn.args)
        assertEquals("Cloud", vorn.rechnung[1])
        assertEquals("2025", vorn.rechnung[0])
        // 0,60 ist genau die Schwelle
        val stark = Einsichten.segment(Einsichten.Segmente(listOf("A" to 0.60, "B" to 0.40), 2025), f)!!
        assertEquals("stark", stark.fall)
        assertEquals("60%", stark.rechnung[3])
    }

    @Test
    fun segmentBrauchtZweiBenannteSegmente() {
        assertNull(Einsichten.segment(null, f))
        assertNull(Einsichten.segment(Einsichten.Segmente(listOf("A" to 1.0), 2025), f))
        assertNull(Einsichten.segment(Einsichten.Segmente(listOf("A" to 0.7, " " to 0.3), 2025), f))
    }

    // ------------------------------------------------------------ Zusammenstellung

    @Test
    fun alleInFesterReihenfolge() {
        val l = Einsichten.alle(
            Einsichten.Lage(90.0, 100.0, 60.0), Einsichten.KgvSchnitt(30.0, 25.0, 17897L, 20800L, 400), jahre(108.0, 121.0),
            Einsichten.Quartale(listOf(1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0)), Einsichten.Segmente(listOf("A" to 0.7, "B" to 0.3), 2025), f,
        )
        assertEquals(listOf(Art.LAGE_52, Art.KGV_EIGEN, Art.HEBEL, Art.BILANZ, Art.SEGMENT), l.map { it.art })
        assertTrue(l.size <= Einsichten.MAX_SAETZE)
        assertTrue(Einsichten.alle(null, null, null, null, null, f).isEmpty())
    }
}
