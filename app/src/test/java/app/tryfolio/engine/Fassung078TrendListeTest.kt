package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung078TrendListeTest {

    private val jetzt = 1_794_000_000_000L

    private fun messageOf(thema: String, titel: String, zeit: Long = jetzt - 1000) = Durchbrueche.Meldung(thema, titel, "https://x/$titel", zeit, "Quelle")
    private fun block(id: String, neu: Int) = Durchbrueche.Block(Durchbrueche.topicOf(id)!!, List(neu) { messageOf(id, "$id$it") }, null, jetzt)
    private fun basket(schluessel: String, vararg werte: Double): Themenkoerbe.Ergebnis {
        val k = Themenkoerbe.KOERBE.first { it.schluessel == schluessel }
        return Themenkoerbe.evaluate(k, k.symbole.take(werte.size).mapIndexed { i, s -> s to werte[i] }.toMap())
    }

    private val alleKurse = Branchentrends.BRANCHEN.mapIndexed { i, b -> b.symbol to (i - 5).toDouble() }.toMap()
    private val alleKoerbe = Themenkoerbe.KOERBE.associate { it.schluessel to basket(it.schluessel, 1.0, -2.0, 3.0) }
    private val alleBloecke = Durchbrueche.THEMEN.map { block(it.id, 1) }

    @Test
    fun allElevenSp500SectorsAreListed() {
        // The sector table in Bewegungen has been dropped; its eleven SPDR ETFs are in industries and themes (periods 1T to 1J)
        val sektoren = listOf("XLK", "XLF", "XLV", "XLY", "XLC", "XLI", "XLP", "XLE", "XLU", "XLRE", "XLB")
        val fonds = TrendListe.EINTRAEGE.mapNotNull { it.fonds }
        sektoren.forEach { assertTrue(it, it in fonds) }
        assertEquals(sektoren.size, fonds.filter { it in sektoren }.size)
    }

    @Test
    fun everyIndustryBasketThemeExactlyOnce() {
        val e = TrendListe.EINTRAEGE
        assertEquals(Branchentrends.BRANCHEN.map { it.symbol }.sorted(), e.mapNotNull { it.branche }.sorted())
        assertEquals(Themenkoerbe.KOERBE.map { it.schluessel }.sorted(), e.mapNotNull { it.korb }.sorted())
        assertEquals(Durchbrueche.THEMEN.map { it.id }.sorted(), e.flatMap { it.durchbrueche }.sorted())
        assertEquals(e.size, e.map { it.id }.toSet().size)
        e.forEach { assertTrue(it.id, it.teile >= 1) }
        // Sum of the parts: nothing missing, nothing duplicated
        assertEquals(Branchentrends.BRANCHEN.size + Themenkoerbe.KOERBE.size + Durchbrueche.THEMEN.size, e.sumOf { it.teile })
    }

    @Test
    fun mergedPairs() {
        fun e(id: String) = TrendListe.entryFor(id)!!
        assertEquals(listOf("SMH", "HALBLEITER", "halbleiter"), e("halbleiter").let { listOf(it.branche, it.korb) + it.durchbrueche })
        assertEquals("KI" to listOf("ki"), e("ki").let { it.korb to it.durchbrueche })
        assertEquals("ITA" to "VERTEIDIGUNG", e("ruestung").let { it.branche to it.korb })
        assertEquals("WELTRAUM" to listOf("raumfahrt"), e("raumfahrt").let { it.korb to it.durchbrueche })
        assertEquals("ROBOTIK" to listOf("robotik"), e("robotik").let { it.korb to it.durchbrueche })
        assertEquals("KERNENERGIE" to listOf("fusion"), e("kernenergie").let { it.korb to it.durchbrueche })
        assertEquals("ICLN" to listOf("energie"), e("energie").let { it.branche to it.durchbrueche })
        assertEquals("PPH" to listOf("medizin"), e("pharma").let { it.branche to it.durchbrueche })
        assertEquals("XBI" to listOf("krebs", "genetik"), e("biotech").let { it.branche to it.durchbrueche })
        assertEquals("XLC" to listOf("kommunikation"), e("kommunikation").let { it.branche to it.durchbrueche })
        // Since 0.79 every row has a breakthrough theme; only rows without industry and basket have a part
        assertEquals(4, TrendListe.EINTRAEGE.count { it.teile == 1 })
        assertEquals(35, TrendListe.EINTRAEGE.size)
        assertEquals("biotech", TrendListe.entryForBreakthrough("genetik")?.id)
        assertNull(TrendListe.entryForBreakthrough("gibtesnicht"))
    }

    @Test
    fun everyThematicEtfOnExactlyOneRow() {
        val etfs = TrendListe.EINTRAEGE.mapNotNull { it.etf }
        assertEquals(etfs, TrendListe.THEMEN_ETFS)
        assertEquals(etfs.size, etfs.toSet().size)
        // No theme ETF is also an industry ETF, no row has both
        assertTrue(etfs.none { s -> Branchentrends.BRANCHEN.any { it.symbol == s } })
        assertTrue(TrendListe.EINTRAEGE.none { it.branche != null && it.etf != null })
        // Complete: every row has a fund, except the two without a suitable ETF
        assertEquals(listOf("abnehmen", "wasserstoff"), TrendListe.EINTRAEGE.filter { it.fonds == null }.map { it.id })
        assertEquals(
            mapOf("ki" to "AIQ", "cyber" to "CIBR", "quanten" to "QTUM", "spiele" to "ESPO", "robotik" to "BOTZ", "krypto" to "BLOK", "solar" to "TAN",
                "kernenergie" to "URA", "batterie" to "LIT", "raumfahrt" to "UFO", "materialien" to "XLB", "klima" to "MOO"),
            TrendListe.EINTRAEGE.filter { it.etf != null }.associate { it.id to it.etf!! },
        )
    }

    @Test
    fun thematicEtfYieldsPriceLikeAnIndustry() {
        val z = TrendListe.linesFor(alleKurse + mapOf("AIQ" to 4.5, "QTUM" to -1.0), alleKoerbe, alleBloecke)
        val ki = z.first { it.eintrag.id == "ki" }
        assertEquals("AIQ", ki.fonds)
        assertNull(ki.branche)
        assertEquals(4.5, ki.wert!!, 1e-9)
        // The basket's median then stands as its own item in the expanded part
        assertEquals(1.0, ki.korbMedian!!, 1e-9)
        val q = z.first { it.eintrag.id == "quanten" }
        assertEquals(-1.0, q.wert!!, 1e-9)
        assertTrue(!q.einTeil)
        // ETF without a price: no fund on the row, the basket's median is the number
        val c = z.first { it.eintrag.id == "cyber" }
        assertNull(c.fonds)
        assertEquals(1.0, c.wert!!, 1e-9)
        // Only the price of a theme ETF: the row is shown
        assertEquals("batterie", TrendListe.linesFor(mapOf("LIT" to 2.0), emptyMap(), emptyList()).single().eintrag.id)
        assertEquals("SMH", z.first { it.eintrag.id == "halbleiter" }.fonds)
    }

    @Test
    fun namesOf() {
        assertEquals("Halbleiter", TrendListe.name(TrendListe.entryFor("halbleiter")!!, true))
        assertEquals("Semiconductors", TrendListe.name(TrendListe.entryFor("halbleiter")!!, false))
        assertEquals("Kernenergie und Fusion", TrendListe.name(TrendListe.entryFor("kernenergie")!!, true))
        assertEquals("Nuclear energy and fusion", TrendListe.name(TrendListe.entryFor("kernenergie")!!, false))
        assertEquals("Künstliche Intelligenz", TrendListe.name(TrendListe.entryFor("ki")!!, true))
        // Row from a basket and a theme: name of the theme
        assertEquals("Cybersicherheit", TrendListe.name(TrendListe.entryFor("cyber")!!, true))
        assertEquals("Cybersecurity", TrendListe.name(TrendListe.entryFor("cyber")!!, false))
        // Every other row has a name in both languages
        TrendListe.EINTRAEGE.filter { it.branche != null || it.durchbrueche.isNotEmpty() }.forEach {
            assertTrue(it.id, !TrendListe.name(it, true).isNullOrBlank() && !TrendListe.name(it, false).isNullOrBlank())
        }
    }

    @Test
    fun withAllDataNoPartLostOrDoubled() {
        val z = TrendListe.linesFor(alleKurse, alleKoerbe, alleBloecke)
        assertEquals(TrendListe.EINTRAEGE.size, z.size)
        assertEquals(z.size, z.map { it.eintrag.id }.toSet().size)
        assertEquals(Branchentrends.BRANCHEN.map { it.symbol }.sorted(), z.mapNotNull { it.branche?.symbol }.sorted())
        assertEquals(Themenkoerbe.KOERBE.map { it.schluessel }.sorted(), z.mapNotNull { it.korb?.korb?.schluessel }.sorted())
        assertEquals(Durchbrueche.THEMEN.map { it.id }.sorted(), z.flatMap { r -> r.bloecke.map { it.thema.id } }.sorted())
    }

    @Test
    fun rowShowsBothSides() {
        val z = TrendListe.linesFor(alleKurse, alleKoerbe, alleBloecke)
        val h = z.first { it.eintrag.id == "halbleiter" }
        assertEquals(alleKurse["SMH"]!!, h.kurs!!, 1e-9)
        assertEquals(h.kurs!!, h.wert!!, 1e-9)
        assertEquals(1.0, h.korbMedian!!, 1e-9)
        assertEquals(2, h.korb!!.anzahlSteigend)
        assertEquals(1, h.neu)
        assertTrue(!h.einTeil)
        // Basket without industry: the median is the number of the row, not repeated below
        val ki = z.first { it.eintrag.id == "ki" }
        assertNull(ki.kurs)
        assertEquals(1.0, ki.wert!!, 1e-9)
        assertNull(ki.korbMedian)
        // Two themes in one row count together
        assertEquals(2, z.first { it.eintrag.id == "biotech" }.neu)
        assertTrue(!z.first { it.eintrag.id == "software" }.einTeil)
        assertTrue(z.first { it.eintrag.id == "quanten" }.einTeil)
    }

    @Test
    fun sortOrder() {
        val z = TrendListe.linesFor(alleKurse, alleKoerbe, listOf(block("quanten", 1), block("batterie", 3), block("klima", 0).let { Durchbrueche.Block(it.thema, emptyList(), Durchbrueche.ThemaInhalt("klima", r = listOf(Durchbrueche.Eintrag(j = "2020", de = "x", en = "x"))), jetzt) }))
        val mit = z.takeWhile { it.wert != null }
        val ohne = z.drop(mit.size)
        assertTrue(ohne.all { it.wert == null })
        assertEquals(mit.map { it.wert!! }.sortedDescending(), mit.map { it.wert!! })
        // Without a number: most new breakthroughs first, then the order of the table
        assertEquals(listOf("batterie", "quanten", "klima"), ohne.map { it.eintrag.id })
        // Themes without a block are missing (materialien), rows with another part stay without the part
        assertTrue(z.none { it.eintrag.id == "materialien" })
        assertTrue(z.first { it.eintrag.id == "halbleiter" }.bloecke.isEmpty())
    }

    @Test
    fun partsWithoutDataAreMissing() {
        // Prices only: rows without an industry are missing, baskets and themes hang on no row
        val nurKurse = TrendListe.linesFor(alleKurse, emptyMap(), emptyList())
        assertEquals(Branchentrends.BRANCHEN.size, nurKurse.size)
        assertTrue(nurKurse.all { it.korb == null && it.bloecke.isEmpty() && it.einTeil })
        // A basket without a single security with a price does not count
        val leer = Themenkoerbe.evaluate(Themenkoerbe.KOERBE.first { it.schluessel == "CYBER" }, emptyMap())
        assertTrue(TrendListe.linesFor(emptyMap(), mapOf("CYBER" to leer), emptyList()).isEmpty())
        // Industry without a price: the row stays with basket, without industry; the median is then the number of the row
        val r = TrendListe.linesFor(emptyMap(), mapOf("VERTEIDIGUNG" to basket("VERTEIDIGUNG", 2.0, 4.0)), emptyList()).single()
        assertEquals("ruestung", r.eintrag.id)
        assertNull(r.branche)
        assertEquals(3.0, r.wert!!, 1e-9)
        assertNotNull(TrendListe.name(r.eintrag, true))
        assertTrue(TrendListe.linesFor(emptyMap(), emptyMap(), emptyList()).isEmpty())
    }
}
