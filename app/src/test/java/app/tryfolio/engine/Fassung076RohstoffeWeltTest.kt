package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.ui.fitsAsColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.76] Commodities: world volume, value and all countries with volume, share and value
class Fassung076RohstoffeWeltTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private fun rawForm(id: String) = index.rohstoffe.getValue(id)

    // With volumes, without price, without volumes
    private fun commodityFixture(laender: List<Pair<String, Double>>, rest: Double, preis: Double? = null) = Einflussverzeichnis.Rohstoff(
        "X", "X", "X", "x", emptyList(), false, false, null,
        mengen = Einflussverzeichnis.Mengen("t", 2024, laender.map { Einflussverzeichnis.LandMenge(it.first, it.second) }, rest, preis, 2024, "usgs"),
    )

    @Test(timeout = 20_000)
    fun countriesPlusRestIsWorldVolume() {
        val r = commodityFixture(listOf("CL" to 5000.0, "PE" to 2700.0, "CN" to 1800.0), 500.0)
        val a = Rohstoffmengen.quantityBreakdown(r)!!
        assertEquals(10000.0, a.welt, 1e-9)
        assertEquals(10000.0, a.zeilen.sumOf { it.menge }, 1e-9)
        assertEquals(100.0, a.zeilen.sumOf { it.anteil }, 1e-9)
        assertNull(a.zeilen.last().land)
        assertEquals(5.0, a.zeilen.last().anteil, 1e-9)
    }

    @Test(timeout = 20_000)
    fun valueIsVolumeTimesPriceInEveryRowAndTotal() {
        val r = commodityFixture(listOf("CL" to 5000.0, "PE" to 2500.0), 250.0, preis = 9000.0)
        val a = Rohstoffmengen.quantityBreakdown(r)!!
        assertEquals(5000.0 * 9000.0, a.zeilen[0].wert!!, 1e-6)
        assertEquals(250.0 * 9000.0, a.zeilen.last().wert!!, 1e-6)
        assertEquals(7750.0 * 9000.0, a.weltWert!!, 1e-6)
        assertEquals(a.weltWert!!, a.zeilen.sumOf { it.wert!! }, 1e-6)
        assertEquals(2024, a.preisJahr)
    }

    @Test(timeout = 20_000)
    fun noValueWithoutPrice() {
        val a = Rohstoffmengen.quantityBreakdown(commodityFixture(listOf("CN" to 100.0), 0.0))!!
        assertNull(a.weltWert)
        assertTrue(a.zeilen.all { it.wert == null })
        assertNull(Rohstoffmengen.valueFor(5.0, null))
    }

    @Test(timeout = 20_000)
    fun sortedByVolumeRestLast() {
        val a = Rohstoffmengen.quantityBreakdown(commodityFixture(listOf("A" to 10.0, "B" to 300.0, "C" to 20.0), 5000.0))!!
        assertEquals(listOf("B", "C", "A", null), a.zeilen.map { it.land })
        // Also the largest rest is at the end
        assertEquals(5000.0, a.zeilen.last().menge, 1e-9)
    }

    @Test(timeout = 20_000)
    fun unitsArePreserved() {
        for ((id, einheit) in listOf("GOLD" to "kg", "SILBER" to "kg", "PLATIN" to "kg", "GALLIUM" to "kg", "HELIUM" to "m3", "KUPFER" to "t", "LITHIUM" to "t")) {
            assertEquals(id, einheit, Rohstoffmengen.quantityBreakdown(rawForm(id))!!.einheit)
        }
    }

    @Test(timeout = 20_000)
    fun fileHasConsistentTotalsForAllCommoditiesWithVolumes() {
        val mit = index.rohstoffe.values.filter { it.mengen != null }
        assertTrue(mit.size >= 20)
        for (r in mit) {
            val a = Rohstoffmengen.quantityBreakdown(r)!!
            assertEquals(r.id, a.welt, a.zeilen.sumOf { it.menge }, 1e-6)
            assertEquals(r.id, 100.0, a.zeilen.sumOf { it.anteil }, 1e-6)
            // descending by volume, the rest only at the end
            val laender = a.zeilen.filter { it.land != null }
            assertEquals(r.id, laender.sortedByDescending { it.menge }.map { it.menge }, laender.map { it.menge })
            assertTrue(r.id, a.zeilen.dropLast(1).all { it.land != null })
            assertEquals(r.id, 2024, a.jahr)
            // Shares of the rows and the rounded shares of the list agree to one percent
            val erstes = r.laender.firstOrNull { it.prozent > 0 }
            if (erstes != null) assertEquals(r.id, erstes.land, laender.first().land)
        }
    }

    @Test(timeout = 20_000)
    fun allCountriesAreInTableNotJustFirstFive() {
        val gold = Rohstoffmengen.quantityBreakdown(rawForm("GOLD"))!!
        assertTrue(gold.zeilen.count { it.land != null } > 5)
        val phosphat = Rohstoffmengen.quantityBreakdown(rawForm("PHOSPHAT"))!!
        assertTrue(phosphat.zeilen.count { it.land != null } >= 20)
        assertTrue(rawForm("PHOSPHAT").laender.size <= 5)
    }

    @Test(timeout = 20_000)
    fun pricesMatchSources() {
        // Copper: Pink Sheet 2024, 9,142 dollars per tonne; gold per kilogram from 2,388 dollars per troy ounce
        assertEquals(9142.0, rawForm("KUPFER").mengen!!.preis!!, 0.5)
        assertEquals(2388.0 * 32.1507466, rawForm("GOLD").mengen!!.preis!!, 5.0)
        assertEquals("wb", rawForm("KUPFER").mengen!!.preisQuelle)
        // Copper: 23 million tonnes worldwide, Chile a good quarter according to the table
        val k = Rohstoffmengen.quantityBreakdown(rawForm("KUPFER"))!!
        assertEquals(23.0e6, k.welt, 0.5e6)
        assertEquals("CL", k.zeilen.first().land)
        assertTrue(k.zeilen.first().anteil in 22.0..26.0)
        assertEquals(k.welt * 9142.0, k.weltWert!!, k.welt * 1.0)
    }

    @Test(timeout = 20_000)
    fun commoditiesWithoutReliablePriceHaveVolumeButNoValue() {
        for (id in listOf("SELTENE_ERDEN", "GRAPHIT", "HELIUM", "FLUSSSPAT", "GERMANIUM")) {
            val a = Rohstoffmengen.quantityBreakdown(rawForm(id))!!
            assertNull(id, a.weltWert)
        }
    }

    @Test(timeout = 20_000)
    fun uraniumHasCountryAndCompanyVolumes() {
        val u = Rohstoffmengen.quantityBreakdown(rawForm("URAN"))!!
        assertEquals(60356.0, u.welt, 1.0)
        assertEquals("KZ", u.zeilen.first().land)
        assertNotNull(index.firmenMengen["CCJ"]?.get("URAN"))
        assertEquals(10193.0, index.firmenMengen.getValue("CCJ").getValue("URAN").menge, 0.5)
        assertEquals(2024, index.firmenMengen.getValue("KAP.L").getValue("URAN").jahr)
        // The card passes the volume on to the row
        val zeilen = Abhaengigkeiten.cardOf(index, Abhaengigkeiten.Eingabe(Wertbild("CCJ", "BERGBAU", "CA")), heute)
        val uran = zeilen.first { it.typ == Abhaengigkeiten.Zeilentyp.ROHSTOFF && it.schluessel == "URAN" }
        assertEquals(10193.0, uran.firmaMenge!!.menge, 0.5)
        val andere = Abhaengigkeiten.cardOf(index, Abhaengigkeiten.Eingabe(Wertbild("UEC", "BERGBAU", "US", industrie = "Uranium")), heute)
        assertNull(andere.first { it.typ == Abhaengigkeiten.Zeilentyp.ROHSTOFF && it.schluessel == "URAN" }.firmaMenge)
    }

    @Test(timeout = 20_000)
    fun oldDataWithoutNewFieldsStillWorks() {
        val alt = """{"v":1,"stand":"2026-11-10","jahr":2024,"quelle":"alt","rohstoffe":[{"id":"KUPFER","de":"Kupfer","en":"Copper","u":"copper","l":[{"c":"CL","p":23},{"c":"CD","p":14}],"k":1,"s":1,"kurs":"HG=F"}],"branchen":{"BAU":["KUPFER"]}}"""
        val i = Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), alt)
        val k = i.rohstoffe.getValue("KUPFER")
        assertNull(k.mengen)
        assertNull(Rohstoffmengen.quantityBreakdown(k))
        assertEquals(2, k.laender.size)
        assertEquals(37, k.konzentration)
        assertTrue(i.firmenMengen.isEmpty())
    }

    @Test(timeout = 20_000)
    fun concentrationAndEmbargoStayFromShares() {
        // The shares of the list stem from the same volumes: gallium almost entirely China, cobalt a good three quarters Congo
        assertTrue(rawForm("GALLIUM").laender.first { it.land == "CN" }.prozent >= 98)
        assertEquals("CD", rawForm("KOBALT").laender.first().land)
        assertTrue(rawForm("KOBALT").laender.first().prozent in 72..74)
        assertTrue(rawForm("URAN").embargo)
    }

    @Test(timeout = 20_000)
    fun tableChangesLayoutWhenNameHasTooLittleSpace() {
        // Number columns 190, name needs at least 110
        assertTrue(fitsAsColumns(320, 190, 110))
        assertFalse(fitsAsColumns(290, 190, 110))
        assertTrue(fitsAsColumns(300, 190, 110))
    }
}
