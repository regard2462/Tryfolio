package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Rohstoffprofil.Quelle
import app.tryfolio.engine.Rohstoffprofil.Weg
import app.tryfolio.market.SecBericht
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.76] Commodities per company instead of per sector (commodity profile) with the real files from assets/welt.
class Fassung076RohstoffeFirmaTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private fun ids(w: Wertbild, sec: Rohstoffprofil.SecAngaben? = null) = Rohstoffprofil.forItem(index, w, sec).ids
    private fun matchFor(w: Wertbild, id: String, sec: Rohstoffprofil.SecAngaben? = null) = Rohstoffprofil.forItem(index, w, sec).treffer.first { it.id == id }

    private val nvidia = Wertbild("NVDA", "HALBLEITER", "US", "US")

    @Test(timeout = 20_000)
    fun nvidiaDoesNotManufactureItself() {
        val e = Rohstoffprofil.forItem(index, nvidia)
        assertEquals(listOf("SILIZIUM"), e.ids)
        assertTrue(e.fabless)
        assertEquals(Weg.FERTIGER, e.treffer.single().weg)
        // Helium, fluorspar, gallium and germanium arise at the foundry, not at NVIDIA
        assertTrue(listOf("HELIUM", "FLUSSSPAT", "GALLIUM", "GERMANIUM", "KUPFER").none { it in e.ids })
    }

    @Test(timeout = 20_000)
    fun fablessFromDescriptionAndGalliumViaFoundry() {
        val w = Wertbild("NAVI", "HALBLEITER", "US", "US", industrie = "Semiconductors",
            beschreibung = "Navitas is a fabless semiconductor company that designs gallium nitride power ICs for chargers.")
        val e = Rohstoffprofil.forItem(index, w)
        assertTrue(e.fabless)
        assertEquals(setOf("SILIZIUM", "GALLIUM"), e.ids.toSet())
        assertTrue(e.treffer.all { it.weg == Weg.FERTIGER && it.quelle == Quelle.BESCHREIBUNG })
        assertEquals("GAN", matchFor(w, "GALLIUM").verwendung)
    }

    @Test(timeout = 20_000)
    fun ownManufacturingShowsWafersGasesAndEtchChemicals() {
        for (s in listOf("INTC", "TSM", "MU")) {
            val e = Rohstoffprofil.forItem(index, Wertbild(s, "HALBLEITER", "US"))
            assertTrue(s, e.ids.containsAll(listOf("SILIZIUM", "HELIUM", "FLUSSSPAT")))
            assertFalse(s, "GALLIUM" in e.ids)
            assertEquals(s, Weg.EIGEN, e.treffer.first { it.id == "HELIUM" }.weg)
            assertFalse(s, e.fabless)
        }
    }

    @Test(timeout = 20_000)
    fun powerSemiconductorsNeedGallium() {
        val w = Wertbild("IFX.DE", "HALBLEITER", "DE")
        assertTrue("GALLIUM" in ids(w))
        assertEquals("GAN", matchFor(w, "GALLIUM").verwendung)
        assertEquals(Weg.EIGEN, matchFor(w, "GALLIUM").weg)
    }

    @Test(timeout = 20_000)
    fun batteryCarsAndCommoditiesPerDrivetrain() {
        val tesla = ids(Wertbild("TSLA", "FAHRZEUGE", "US"))
        assertTrue(tesla.containsAll(listOf("LITHIUM", "NICKEL", "GRAPHIT")))
        // No combustion engine, no catalytic converter
        assertFalse("PLATIN" in tesla)
        val byd = ids(Wertbild("1211.HK", "FAHRZEUGE", "CN"))
        assertTrue(byd.containsAll(listOf("LITHIUM", "GRAPHIT")))
        assertEquals(Weg.EIGEN, matchFor(Wertbild("1211.HK", "FAHRZEUGE", "CN"), "LITHIUM").weg)
        // Manufacturers with combustion engines keep platinum in the catalytic converter
        assertTrue("PLATIN" in ids(Wertbild("VOW3.DE", "FAHRZEUGE", "DE", industrie = "Auto Manufacturers")))
    }

    @Test(timeout = 20_000)
    fun umicoreAndRheinmetall() {
        val umicore = ids(Wertbild("UMI.BR", "CHEMIE", "BE"))
        assertTrue(umicore.containsAll(listOf("KOBALT", "NICKEL", "LITHIUM", "PLATIN")))
        assertEquals("KATHODE", matchFor(Wertbild("UMI.BR", "CHEMIE", "BE"), "KOBALT").verwendung)
        val rhm = ids(Wertbild("RHM.DE", "LUFTFAHRT", "DE"))
        assertTrue(rhm.containsAll(listOf("WOLFRAM", "KUPFER", "ANTIMON")))
        // No engine alloys of the aviation sector
        assertTrue(listOf("TITAN", "KOBALT").none { it in rhm })
    }

    @Test(timeout = 20_000)
    fun appleAndSecConflictMinerals() {
        val apple = Wertbild("AAPL", "COMPUTER", "US")
        val ohne = Rohstoffprofil.forItem(index, apple)
        assertTrue(ohne.ids.containsAll(listOf("ALUMINIUM", "LITHIUM", "SELTENE_ERDEN")))
        assertTrue(ohne.treffer.all { it.quelle == Quelle.FIRMA })
        val mit = Rohstoffprofil.forItem(index, apple, Rohstoffprofil.SecAngaben("2026-05-30"))
        assertTrue(mit.ids.containsAll(listOf("ZINN", "TANTAL", "WOLFRAM", "GOLD")))
        // Tungsten and gold are only named by the SEC; tin keeps its use from the business model
        assertEquals("KONFLIKT", matchFor(apple, "GOLD", Rohstoffprofil.SecAngaben("2026-05-30")).verwendung)
        assertEquals("LOT", matchFor(apple, "ZINN", Rohstoffprofil.SecAngaben("2026-05-30")).verwendung)
        assertEquals(Quelle.SEC, matchFor(apple, "ZINN", Rohstoffprofil.SecAngaben("2026-05-30")).quelle)
        assertEquals(Rohstoffprofil.SEC_SD, matchFor(apple, "ZINN", Rohstoffprofil.SecAngaben("2026-05-30")).sec)
        // Producers report payments to governments in Form SD, not conflict minerals in the product
        val miner = Wertbild("FCX", "BERGBAU", "US")
        assertEquals(listOf("KUPFER", "GOLD").toSet(), ids(miner, Rohstoffprofil.SecAngaben("2026-05-30")).toSet())
    }

    @Test(timeout = 20_000)
    fun banksHaveNoCommoditiesNotEvenViaDescription() {
        assertTrue(ids(Wertbild("JPM", "BANKEN", "US")).isEmpty())
        val goldhaendler = Wertbild("BANK", "BANKEN", "US", industrie = "Banks - Diversified",
            beschreibung = "The bank offers gold mining finance, precious metals production loans and sells jewelry vouchers.")
        assertTrue(ids(goldhaendler).isEmpty())
        // Even with Form SD a bank without commodities only stays empty if it reports none; a report counts
        assertTrue(ids(goldhaendler).isEmpty())
    }

    @Test(timeout = 20_000)
    fun utilitiesNeedCablesNotWafers() {
        val nee = Wertbild("ZZUTIL", "VERSORGER", "US", industrie = "Utilities - Regulated Electric")
        assertEquals(listOf("KUPFER", "ALUMINIUM"), ids(nee))
        assertTrue(Rohstoffprofil.forItem(index, nee).treffer.all { it.quelle == Quelle.INDUSTRIE })
        // Without a fine-grained industry: the sector's core instead of silicon and silver
        assertEquals(listOf("KUPFER", "ALUMINIUM"), ids(Wertbild("UNBEKANNT", "VERSORGER", "DE")))
        // Renewable utilities: wind magnets and solar modules
        assertTrue("SELTENE_ERDEN" in ids(Wertbild("ORSTED.CO", "VERSORGER", "DK", industrie = "Utilities - Renewable")))
        // Gas grids: nothing from the list
        assertTrue(ids(Wertbild("SRG.MI", "VERSORGER", "IT", industrie = "Utilities - Regulated Gas")).isEmpty())
    }

    @Test(timeout = 20_000)
    fun airlinesAreNotAircraftMakers() {
        assertTrue(ids(Wertbild("DAL", "VERKEHR", "US", industrie = "Airlines")).isEmpty())
        assertTrue(ids(Wertbild("BA", "LUFTFAHRT", "US")).containsAll(listOf("TITAN", "ALUMINIUM")))
        assertFalse("WOLFRAM" in ids(Wertbild("BA", "LUFTFAHRT", "US")))
    }

    @Test(timeout = 20_000)
    fun descriptionProvidesUseForUnknownCompanies() {
        val w = Wertbild("ZELLE", null, "DE", industrie = "Electrical Equipment & Parts",
            beschreibung = "The company manufactures lithium-ion battery cells and sells graphite anode materials and copper foil.")
        val e = Rohstoffprofil.forItem(index, w)
        assertEquals("AKKU", e.treffer.first { it.id == "LITHIUM" }.verwendung)
        assertEquals("ANODE", e.treffer.first { it.id == "GRAPHIT" }.verwendung)
        assertEquals(Quelle.BESCHREIBUNG, e.treffer.first { it.id == "LITHIUM" }.quelle)
        // The industry delivers KUPFER, the description refines it
        assertEquals(Quelle.BESCHREIBUNG, e.treffer.first { it.id == "KUPFER" }.quelle)
        assertEquals("KABEL", e.treffer.first { it.id == "KUPFER" }.verwendung)
        // Without a source passage no line: "Goldman" and "Goldstandard" are not gold
        val kein = Wertbild("X", null, "US", beschreibung = "Goldman style gold standard consulting for mining boards.")
        assertTrue(ids(kein).isEmpty())
    }

    @Test(timeout = 20_000)
    fun industryStaysFallbackAndIsMarkedSo() {
        val maschinen = Rohstoffprofil.forItem(index, Wertbild("UNBEKANNT", "MASCHINEN", "DE"))
        assertEquals(Einflussverzeichnis.commoditiesForSector(index, "MASCHINEN").map { it.id }, maschinen.ids)
        assertTrue(maschinen.treffer.all { it.quelle == Quelle.BRANCHE && it.verwendung != null })
        assertFalse(maschinen.firmenbezogen)
        assertEquals(listOf("SILIZIUM"), ids(Wertbild("CHIP", "HALBLEITER", "US")))
        assertTrue(ids(Wertbild("KLINIK", "GESUNDHEIT", "DE")).isEmpty())
        assertTrue(ids(Wertbild("OHNE", null, "US")).isEmpty())
    }

    @Test(timeout = 20_000)
    fun commoditySectionInAnnualReport() {
        val html = "<html><body><p>Item 1. Business</p><p>Raw materials</p><p>We purchase cobalt, nickel and <b>graphite</b> from suppliers " +
            "in Asia. Supplies of lithium carbonate are limited.</p><p>Seasonality</p><p>None.</p></body></html>"
        val roh = Rohstoffprofil.commoditiesFromAnnualReport(html)
        assertTrue(roh.containsAll(listOf("KOBALT", "NICKEL", "GRAPHIT", "LITHIUM")))
        // Commodities named outside the section do not count
        val sonst = "<p>Our founder collected copper coins.</p>" + "<p>filler</p>".repeat(200) + "<p>Raw materials: steel.</p>"
        assertFalse("KUPFER" in Rohstoffprofil.commoditiesFromAnnualReport(sonst))
        assertTrue(Rohstoffprofil.commoditiesFromAnnualReport("<p>No such section, we buy cobalt.</p>").isEmpty())
    }

    @Test(timeout = 20_000)
    fun secListReturnsFormSdAndMainDocument() {
        val json = """{"filings":{"recent":{"form":["10-K","SD","8-K","SD"],"accessionNumber":["0001-26-000010","0001-25-000020","0001-26-000030","0001-24-000040"],
            "filingDate":["2026-02-25","2025-05-30","2026-03-01","2024-05-31"],"primaryDocument":["nvda-20260125.htm","sd.htm","x.htm","y.htm"],"size":[7000000,1000,500,400]}}}"""
        assertEquals("2025-05-30", SecBericht.parseFormSdDate(json, 2026))
        // Older than two years does not count
        assertEquals("", SecBericht.parseFormSdDate(json, 2028))
        assertEquals("", SecBericht.parseFormSdDate("{}", 2026))
        val d = SecBericht.mainDocument(json, "0001-26-000010")
        assertNotNull(d)
        assertEquals("nvda-20260125.htm", d!!.datei)
        assertEquals(7_000_000L, d.groesse)
        assertNull(SecBericht.mainDocument(json, "gibt-es-nicht"))
    }

    @Test(timeout = 20_000)
    fun embargoAndExposureUseCompanyMapping() {
        val bestand = listOf(
            Bestand(nvidia, "NVIDIA", 0.3),
            Bestand(Wertbild("JPM", "BANKEN", "US"), "JPMorgan", 0.3),
            Bestand(Wertbild("IFX.DE", "HALBLEITER", "DE"), "Infineon", 0.2),
            Bestand(Wertbild("ZZUTIL", "VERSORGER", "US"), "Versorger ohne Kernkraft", 0.2),
        )
        val z = Szenarien.eventOf(Szenarien.Ereignis.EMBARGO, index, bestand, heute)
        val je = z.betroffen.associateBy { it.symbol }
        // NVIDIA: only silicon (China 85 percent) via the foundry; Infineon additionally gallium (China 99 percent)
        assertEquals(listOf("SILIZIUM"), je.getValue("NVDA").rohstoffe.map { it.id })
        assertTrue(je.getValue("IFX.DE").rohstoffe.map { it.id }.containsAll(listOf("SILIZIUM", "GALLIUM")))
        assertFalse("JPM" in je)
        // Utilities: copper and aluminum stay below the threshold
        assertFalse("ZZUTIL" in je)
        assertEquals(87.5, Einflussverzeichnis.sectorCommodityLink(index, nvidia)!!, 1e-9)
        assertNull(Einflussverzeichnis.sectorCommodityLink(index, Wertbild("JPM", "BANKEN", "US")))
        // The sector query remains for callers without a company
        assertEquals(37.5, Einflussverzeichnis.sectorCommodityLink(index, "HALBLEITER")!!, 1e-9)
    }

    @Test(timeout = 20_000)
    fun impactNetworkHitsStocksByProfileNotIndustry() {
        val nv = Einflussverzeichnis.referencesFor(index, nvidia, heute).map { it.groesse.id }
        assertTrue("rohstoff:SILIZIUM" in nv)
        assertFalse("rohstoff:GALLIUM" in nv)
        assertFalse("rohstoff:HELIUM" in nv)
        val ifx = Einflussverzeichnis.referencesFor(index, Wertbild("IFX.DE", "HALBLEITER", "DE"), heute).map { it.groesse.id }
        assertTrue("rohstoff:GALLIUM" in ifx)
        // Producer without a sector list: copper hits Freeport via the profile
        val fcx = Einflussverzeichnis.referencesFor(index, Wertbild("FCX", "BERGBAU", "US"), heute).map { it.groesse.id }
        assertTrue("rohstoff:KUPFER" in fcx)
        val depot = listOf(Bestand(nvidia, "NVIDIA", 0.5), Bestand(Wertbild("IFX.DE", "HALBLEITER", "DE"), "Infineon", 0.5))
        assertEquals(listOf("IFX.DE"), Einflussverzeichnis.affectsPortfolio(index, "rohstoff:GALLIUM", depot, heute).map { it.bestand.wert.symbol })
        assertEquals(Einflussverzeichnis.ZielArt.PROFIL, Einflussverzeichnis.affectsPortfolio(index, "rohstoff:GALLIUM", depot, heute).first().kante.ziel.art)
    }

    // Sample before (catalog sector) and after (company mapping without description) for the report
    @Test(timeout = 30_000)
    fun sampleBeforeAfter() {
        class P(val s: String, val b: String, val l: String, val industrie: String? = null)
        val proben = listOf(
            P("NVDA", "HALBLEITER", "US"), P("TSM", "HALBLEITER", "TW"), P("INTC", "HALBLEITER", "US"), P("IFX.DE", "HALBLEITER", "DE"),
            P("ASML.AS", "HALBLEITER", "NL"), P("QCOM", "HALBLEITER", "US"), P("AAPL", "COMPUTER", "US"), P("TSLA", "FAHRZEUGE", "US"),
            P("1211.HK", "FAHRZEUGE", "CN"), P("VOW3.DE", "FAHRZEUGE", "DE", "Auto Manufacturers"), P("7203.T", "FAHRZEUGE", "JP"),
            P("UMI.BR", "CHEMIE", "BE"), P("RHM.DE", "LUFTFAHRT", "DE"), P("BA", "LUFTFAHRT", "US"), P("RR.L", "LUFTFAHRT", "GB"),
            P("JPM", "BANKEN", "US"), P("NEE", "VERSORGER", "US", "Utilities - Regulated Electric"), P("RWE.DE", "VERSORGER", "DE"),
            P("DAL", "VERKEHR", "US", "Airlines"), P("HEI.DE", "BAU", "DE"), P("BHP", "BERGBAU", "AU"), P("FCX", "BERGBAU", "US"),
            P("ALB", "CHEMIE", "US"), P("SIE.DE", "ELEKTRO", "DE"), P("ENR.DE", "ELEKTRO", "DE"), P("VWS.CO", "ELEKTRO", "DK"),
            P("SHL.DE", "GESUNDHEIT", "DE"), P("UNH", "GESUNDHEIT", "US"), P("DTE.DE", "TELEKOM", "DE"), P("3750.HK", "ELEKTRO", "CN"),
            P("MOS", "CHEMIE", "US"), P("LIN", "CHEMIE", "IE"), P("CAT", "MASCHINEN", "US"), P("SAND.ST", "MASCHINEN", "SE"),
        )
        val zeilen = ArrayList<String>()
        zeilen += "| Wert | Land | Branche | vorher (Branche) | nachher (Unternehmen) |"
        zeilen += "|---|---|---|---|---|"
        fun shortForm(i: String) = i.lowercase().replaceFirstChar { it.uppercase() }
        for (p in proben) {
            val w = Wertbild(p.s, p.b, p.l, p.l, industrie = p.industrie)
            val vor = Einflussverzeichnis.commoditiesForSector(index, p.b).joinToString(", ") { shortForm(it.id) }.ifEmpty { "keine" }
            val nach = Rohstoffprofil.forItem(index, w).treffer.joinToString(", ") { t ->
                shortForm(t.id) + (t.weg?.let { " (" + when (it) { Weg.EIGEN -> "selbst"; Weg.ZULIEFERER -> "Zulieferer"; Weg.FERTIGER -> "Auftragsfertiger"; Weg.PRODUKT -> "Produkt" } + ")" } ?: "")
            }.ifEmpty { "keine" }
            zeilen += "| ${p.s} | ${p.l} | ${p.b} | $vor | $nach |"
            // Every line only names commodities of the file
            assertTrue(p.s, Rohstoffprofil.forItem(index, w).ids.all { it in index.rohstoffe })
        }
        assertTrue(proben.size >= 20)
        File("build").mkdirs()
        File("build/rohstoffprofil-vorher-nachher.md").writeText(zeilen.joinToString("\n"))
    }
}
