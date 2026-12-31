package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Einflussverzeichnis.ZielArt
import app.tryfolio.market.Industry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Influence directory: the shipped files (assets/welt) and the reverse lookups.
class EinflussverzeichnisTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }

    private val nvidia = Wertbild("NVDA", "HALBLEITER", "US", "US")
    private val vw = Wertbild("VOW3.DE", "FAHRZEUGE", "DE", "DE")
    private val alphamin = Wertbild("AFM.V", "BERGBAU", "CD", "MU")

    @Test(timeout = 20_000)
    fun filesAreCompleteAndConsistent() {
        val i = index
        assertTrue(i.groessen.size > 60)
        assertTrue(i.stand > 0 && i.rohstoffStand > 0)
        for (k in i.kanten) {
            if (k.ziel.art == ZielArt.BRANCHE) assertTrue("Branche ${k.ziel.schluessel} (${k.groesse})", k.ziel.schluessel in Industry.STOCK_KEYS)
            if (k.ziel.art == ZielArt.LAND) assertEquals("Land ${k.ziel.schluessel} (${k.groesse})", 2, k.ziel.schluessel.length)
            assertTrue("Beleg ${k.groesse}", k.beleg.isNotBlank())
            assertTrue("Stand ${k.groesse}", k.stand > 0)
            assertNotNull(i.groessen[k.groesse])
        }
        // Maintained factors carry a date and an expiry, the expiry lies after the date
        for (g in i.groessen.values.filter { it.typ !in listOf(Einflussverzeichnis.Typ.ROHSTOFF) && it.ablauf > 0 }) {
            assertTrue(g.id, g.ablauf > g.stand)
        }
        // Programs and factors with names have it in German and English
        for (g in i.groessen.values.filter { it.typ == Einflussverzeichnis.Typ.PROGRAMM || it.typ == Einflussverzeichnis.Typ.ZINS }) {
            assertTrue(g.id, g.de.isNotBlank() && g.en.isNotBlank() && g.kurzDe.isNotBlank() && g.kurzEn.isNotBlank())
        }
    }

    @Test(timeout = 20_000)
    fun commodityDataIsPlausible() {
        val i = index
        assertEquals(27, i.rohstoffe.size)
        for (r in i.rohstoffe.values) {
            assertTrue(r.id, r.laender.sumOf { it.prozent } <= 100)
            assertTrue(r.id, r.laender.all { it.land.length == 2 })
            assertTrue(r.id, r.kapitel.isNotBlank())
        }
        // Sectors only refer to existing commodities
        for ((b, liste) in i.branchenRohstoffe) {
            assertTrue(b, b in Industry.STOCK_KEYS)
            for (id in liste) assertNotNull("$b: $id", i.rohstoffe[id])
        }
        assertEquals(100, i.rohstoffe.getValue("GALLIUM").konzentration)
        assertEquals(78, i.rohstoffe.getValue("LITHIUM").konzentration)
        assertEquals(100, i.rohstoffe.getValue("GERMANIUM").konzentration)
        assertEquals("CN", i.rohstoffe.getValue("SELTENE_ERDEN").laender.first().land)
        assertTrue(i.rohstoffe.getValue("KUPFER").kritisch)
        assertFalse(i.rohstoffe.getValue("GOLD").kritisch)
        assertEquals("KUPFER", Einflussverzeichnis.commodityForPrice(i, "HG=F")?.id)
        val chips = Einflussverzeichnis.commoditiesForSector(i, "HALBLEITER").map { it.id }
        assertTrue("SILIZIUM" in chips && "GALLIUM" in chips)
    }

    @Test(timeout = 20_000)
    fun existingListsFeedIndex() {
        val i = index
        val hormus = Engpaesse.STELLEN.first { it.id == "chokepoint6" }
        assertEquals(hormus.werte.toSet(), Einflussverzeichnis.valuesOf(i, "engpass:chokepoint6", heute).toSet())
        assertTrue("IR" in Einflussverzeichnis.countriesOf(i, "engpass:chokepoint6", heute))
        val taiwan = Spannungen.GEBIETE.first { it.id == "TWN" }
        assertTrue(Einflussverzeichnis.valuesOf(i, "spannung:TWN", heute).containsAll(taiwan.werte))
        assertTrue("TW" in Einflussverzeichnis.countriesOf(i, "spannung:TWN", heute))
        assertTrue(Einflussverzeichnis.valuesOf(i, "klima:enso", heute).containsAll(Enso.WERTE))
        // The file extends the places by sectors
        assertTrue("HALBLEITER" in Einflussverzeichnis.sectorsOf(i, "engpass:chokepoint11", heute))
        // All breakthrough topics are factors
        for (t in Durchbrueche.THEMEN) assertNotNull(t.id, i.groessen["durchbruch:" + t.id])
    }

    @Test(timeout = 20_000)
    fun semiconductorStockIsHitByRightFactors() {
        val ids = Einflussverzeichnis.referencesFor(index, nvidia, heute).map { it.groesse.id }
        assertTrue("halbleiter" in ids)
        assertTrue("programm:chips-us" in ids)
        assertTrue("programm:exportkontrolle" in ids)
        assertTrue("engpass:chokepoint11" in ids)
        assertTrue("spannung:TWN" in ids)
        assertTrue("durchbruch:ki" in ids)
        // An EU program does not hit a US security, an EU security is hit
        assertFalse("programm:chips-eu" in ids)
        assertTrue("programm:chips-eu" in Einflussverzeichnis.referencesFor(index, Wertbild("IFX.DE", "HALBLEITER", "DE", "DE"), heute).map { it.groesse.id })
        // The named security (CHIPS commitment) takes precedence over the sector and is reported
        val chips = Einflussverzeichnis.referencesFor(index, Wertbild("INTC", "HALBLEITER", "US"), heute).first { it.groesse.id == "programm:chips-us" }
        assertEquals(ZielArt.WERT, chips.kante.ziel.art)
        assertEquals(Art.GEMELDET, chips.kante.art)
    }

    @Test(timeout = 20_000)
    fun carMakersAndProducers() {
        val a = Einflussverzeichnis.referencesFor(index, vw, heute).map { it.groesse.id }
        assertTrue("programm:co2-flotte" in a)
        assertTrue("programm:zoelle-232" in a)
        assertTrue("china" in a)
        assertFalse("programm:ira" in a)
        assertFalse("programm:chips-us" in a)
        val b = Einflussverzeichnis.referencesFor(index, alphamin, heute).map { it.groesse.id }
        assertTrue("dollar" in b && "china" in b)
        assertFalse("programm:co2-flotte" in b)
        // A security without a sector only hits named securities
        val ohne = Einflussverzeichnis.referencesFor(index, Wertbild("XYZ", null, null), heute)
        assertTrue(ohne.isEmpty())
    }

    @Test(timeout = 20_000)
    fun expiredLinksDropOut() {
        val spaet = LocalDate.of(2030, 1, 1).toEpochDay()
        val ids = Einflussverzeichnis.referencesFor(index, nvidia, spaet).map { it.groesse.id }
        assertFalse("programm:chips-us" in ids)
        assertFalse("halbleiter" in ids)
        // Hand-curated lists without expiry stay (the Taiwan Strait chokepoint has an expiry in the file, the list of securities does not)
        assertTrue(Einflussverzeichnis.valuesOf(index, "engpass:chokepoint11", spaet).isNotEmpty())
    }

    @Test(timeout = 20_000)
    fun portfolioIsOrderedByShare() {
        val bestand = listOf(
            Bestand(vw, "Volkswagen", 0.30),
            Bestand(nvidia, "NVIDIA", 0.20),
            Bestand(Wertbild("TSM", "HALBLEITER", "TW", "TW"), "TSMC", 0.10),
            Bestand(Wertbild("MAERSK-B.CO", "VERKEHR", "DK", "DK"), "Maersk", 0.40),
        )
        val t = Einflussverzeichnis.affectsPortfolio(index, "engpass:chokepoint11", bestand, heute)
        // Taiwan Strait: Maersk, NVIDIA and TSMC (named), VW via the vehicle sector
        assertEquals(listOf("MAERSK-B.CO", "VOW3.DE", "NVDA", "TSM"), t.map { it.bestand.wert.symbol })
        // Named securities before the sector link
        assertEquals(ZielArt.WERT, t.first { it.bestand.wert.symbol == "TSM" }.kante.ziel.art)
        assertEquals(ZielArt.BRANCHE, t.first { it.bestand.wert.symbol == "VOW3.DE" }.kante.ziel.art)
        // Hormuz hits Maersk
        val h = Einflussverzeichnis.affectsPortfolio(index, "engpass:chokepoint6", bestand, heute).map { it.bestand.wert.symbol }
        assertTrue("MAERSK-B.CO" in h && "NVDA" !in h)
    }

    @Test(timeout = 20_000)
    fun alphaThreeToAlphaTwo() {
        assertEquals("TW", Einflussverzeichnis.alpha2("TWN"))
        assertEquals("IR", Einflussverzeichnis.alpha2("IRN"))
        // All littoral states and countries of the lists are mapped
        for (s in Engpaesse.STELLEN) for (a in s.anrainer) assertNotNull(a, Einflussverzeichnis.alpha2(a))
        for (g in Spannungen.GEBIETE) for (a in g.laender) assertNotNull(a, Einflussverzeichnis.alpha2(a))
    }

    @Test(timeout = 20_000)
    fun missingFilesGiveEmptyIndexWithLists() {
        val i = Einflussverzeichnis.buildIndex(null, null)
        assertTrue(i.rohstoffe.isEmpty())
        assertTrue(Einflussverzeichnis.valuesOf(i, "engpass:chokepoint6", heute).isNotEmpty())
        val kaputt = Einflussverzeichnis.buildIndex("{kein json", "[]")
        assertTrue(kaputt.rohstoffe.isEmpty())
    }
    @Test(timeout = 20_000)
    fun industryCommodityExposure() {
        val i = index
        // Semiconductors: gallium, germanium, silicon, helium and fluorspar come at least 80 % from three countries
        assertEquals(37.5, Einflussverzeichnis.sectorCommodityLink(i, "HALBLEITER")!!, 1e-9)
        assertNull(Einflussverzeichnis.sectorCommodityLink(i, "BANKEN"))
        assertNull(Einflussverzeichnis.sectorCommodityLink(i, null))
        assertNull(Einflussverzeichnis.sectorCommodityLink(i, "GIBT_ES_NICHT"))
        // Construction: iron ore 66 %, manganese 74 %, copper 48 %, aluminum 71 %, zinc 53 %: no high concentration
        assertEquals(100.0, Einflussverzeichnis.sectorCommodityLink(i, "BAU")!!, 1e-9)
    }

    @Test(timeout = 20_000)
    fun commodityExposureInFinderWithZeroWeight() {
        val ohne = Aktienfinder.assess(listOf(Aktienfinder.Daten("A", "A", kgv = 15.0)))
        val mit = Aktienfinder.assess(listOf(Aktienfinder.Daten("A", "A", kgv = 15.0, rohstoffPunkte = 10.0)))
        assertEquals(0, Aktienfinder.Bereich.WELT.gewicht)
        assertEquals(100, Aktienfinder.Bereich.entries.sumOf { it.gewicht })
        // Computed and shown, but without influence on the total score
        assertEquals(10.0, mit[0].bereiche[Aktienfinder.Bereich.WELT]!!, 1e-9)
        assertEquals(ohne[0].gesamt, mit[0].gesamt, 1e-9)
        assertNull(ohne[0].bereiche[Aktienfinder.Bereich.WELT])
    }
}
