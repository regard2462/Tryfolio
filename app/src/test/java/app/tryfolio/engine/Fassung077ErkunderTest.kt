package app.tryfolio.engine

import app.tryfolio.engine.Abhaengigkeiten.Eingabe
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Kernaussagen.Typ
import app.tryfolio.ui.shortCountryName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Dependencies (0.77): a commodity that a company itself explores or produces is not a dependency on the largest
// producing country. Plus the short country names for values in rows.
class Fassung077ErkunderTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 11).toEpochDay()

    private fun matchFor(w: Wertbild) = Rohstoffprofil.forItem(index, w).treffer.associateBy { it.id }
    private fun statementsOf(w: Wertbild) = Kernaussagen.deriveFrom(index, Abhaengigkeiten.cardOf(index, Eingabe(w), heute), null)

    private val erkunder = "Grizzly Discoveries Inc. engages in the acquisition, exploration, and development of mineral properties in Canada. " +
        "It explores for gold, silver, copper, cobalt, and other precious and base metal deposits."

    @Test(timeout = 20_000)
    fun explorerDoesNotDependOnProducingCountry() {
        // Independent of what the catalog calls the sector
        for (w in listOf(
            Wertbild("GZD.V", "ROHSTOFFE", "CA", "CA", industrie = "Other Industrial Metals & Mining", beschreibung = erkunder),
            Wertbild("GZD.V", "BERGBAU", "CA", "CA", beschreibung = erkunder),
            Wertbild("GZD.V", null, "CA", "CA", beschreibung = erkunder),
        )) {
            val t = matchFor(w)
            assertTrue("Kobalt fehlt bei ${w.branche}", "KOBALT" in t)
            assertEquals(Rohstoffprofil.ERKUNDUNG, t.getValue("KOBALT").verwendung)
            assertTrue(t.getValue("KOBALT").selbst)
            assertTrue(t.getValue("KUPFER").selbst)
            val a = statementsOf(w)
            val eigen = a.single { it.typ == Typ.FOERDERT }
            assertTrue("KOBALT" in eigen.liste.map { it.schluessel })
            assertTrue(eigen.liste.size <= Kernaussagen.MAX_EIGENE)
            // No statement about the Congo and no counting as a critical commodity
            assertTrue(a.none { it.typ == Typ.ROHSTOFFE && it.land == "CD" })
            assertTrue(a.none { it.typ == Typ.KRITISCH })
        }
    }

    @Test(timeout = 20_000)
    fun moreProducerDescriptions() {
        val texte = listOf(
            "The company is a junior mining company focused on cobalt and nickel projects in Ontario.",
            "An exploration-stage company that holds interests in mineral claims prospective for cobalt.",
            "Engages in the acquisition and exploration of mineral properties. Its flagship project hosts cobalt and copper.",
        )
        for (text in texte) {
            val t = matchFor(Wertbild("X.V", null, "CA", "CA", beschreibung = text))
            assertTrue(text, t.getValue("KOBALT").selbst)
        }
        // Producers with their own profile already counted as production and count the same
        assertTrue(matchFor(Wertbild("X.PROBE", "BERGBAU", "CA", "CA", beschreibung = "Operates a cobalt mine and a cobalt refinery.")).getValue("KOBALT").selbst)
    }

    @Test(timeout = 20_000)
    fun buyersStayDependent() {
        // A battery manufacturer buys cobalt: the dependency on the Congo remains
        val akku = Wertbild("AKKU", null, "US", "US", beschreibung = "The company makes cathode powders that contain cobalt.")
        val t = matchFor(akku)
        assertFalse(t.getValue("KOBALT").selbst)
        val a = statementsOf(akku)
        assertTrue(a.none { it.typ == Typ.FOERDERT })
        assertTrue(a.any { it.typ == Typ.ROHSTOFFE && it.land == "CD" && it.liste.any { p -> p.schluessel == "KOBALT" } })
        // A car maker likewise
        val auto = Wertbild("AUTO", "FAHRZEUGE", "DE", "DE")
        assertTrue(matchFor(auto).values.none { it.selbst })
        assertTrue(statementsOf(auto).none { it.typ == Typ.FOERDERT })
        // Mining suppliers are not producers
        val bagger = Wertbild("BAGGER", "MASCHINEN", "US", "US", beschreibung = "Manufactures excavators and haul trucks for mining companies and uses cobalt alloys.")
        assertFalse(matchFor(bagger).getValue("KOBALT").selbst)
    }

    @Test(timeout = 20_000)
    fun rowWithoutProducingCountryForOwnSearch() {
        val w = Wertbild("GZD.V", "BERGBAU", "CA", "CA", beschreibung = erkunder)
        val z = Abhaengigkeiten.cardOf(index, Eingabe(w), heute).filter { it.typ == Zeilentyp.ROHSTOFF }
        assertTrue(z.isNotEmpty())
        assertTrue(z.first { it.schluessel == "KOBALT" }.rohstoff!!.selbst)
    }

    // ---------------------------------------------------------------- every sector: role of the commodity
    private fun roleOf(w: Wertbild, id: String) = matchFor(w)[id]?.rolle

    @Test(timeout = 20_000)
    fun ownProductInEveryIndustry() {
        val faelle = listOf(
            // Chemicals: makes cobalt and nickel salts
            Wertbild("CHEM", "CHEMIE", "FI", "FI", beschreibung = "The company produces nickel, cobalt and copper chemicals for industrial customers.") to "KOBALT",
            // Recovery
            Wertbild("RECY", "UMWELT", "US", "US", beschreibung = "It operates plants for the recycling of lithium, cobalt and nickel from spent batteries.") to "KOBALT",
            // Royalty company
            Wertbild("ROY", "FINANZEN", "CA", "CA", beschreibung = "The company holds a portfolio of cobalt and nickel royalties and streams.") to "KOBALT",
            // Conglomerate with its own refinery
            Wertbild("KONZ", "MASCHINEN", "JP", "JP", beschreibung = "Its metals segment operates a cobalt refinery and sells electrolytic cobalt.") to "KOBALT",
            // Trading house with its own extraction
            Wertbild("HANDEL", null, "CH", "CH", beschreibung = "The group engages in the production and marketing of copper, cobalt, zinc and nickel.") to "KOBALT",
        )
        for ((w, id) in faelle) {
            assertEquals(w.symbol, Rohstoffprofil.Rolle.SELBST, roleOf(w, id))
            val a = statementsOf(w)
            assertTrue(w.symbol, a.any { it.typ == Typ.FOERDERT && it.liste.any { p -> p.schluessel == id } })
            assertTrue(w.symbol, a.none { it.typ == Typ.ROHSTOFFE && it.land == "CD" })
            // No demand: counts neither in the embargo scenario nor in the commodity tie
            assertTrue(w.symbol, Einflussverzeichnis.commoditiesForStock(index, w).none { it.id == id })
        }
        // Aluminum smelter: the figures measure smelter production, the company is itself a producer
        val alu = Wertbild("ALU", "ROHSTOFFE", "NO", "NO", industrie = "Aluminum")
        assertEquals(Rohstoffprofil.Rolle.SELBST, roleOf(alu, "ALUMINIUM"))
        assertTrue(statementsOf(alu).none { it.typ == Typ.ROHSTOFFE && it.liste.any { p -> p.schluessel == "ALUMINIUM" } })
        // Copper smelter: the figures measure the mines, the smelter buys concentrate and stays dependent
        val huette = matchFor(Wertbild("X.PROBE", null, "DE", "DE", beschreibung = "Operates blast furnaces and a steel mill."))
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, huette.getValue("EISENERZ").rolle)
    }

    @Test(timeout = 20_000)
    fun mereMentionIsNoDependency() {
        // Bank, fund, adviser: the commodity only occurs
        val texte = listOf(
            "The bank finances infrastructure and advises clients in the cobalt market.",
            "The fund invests in companies exposed to battery metals such as cobalt.",
            "Provides market research on cobalt prices to institutional clients.",
        )
        for (text in texte) {
            val w = Wertbild("NENN", "FINANZEN", "GB", "GB", beschreibung = text)
            assertEquals(text, Rohstoffprofil.Rolle.GENANNT, roleOf(w, "KOBALT"))
            val a = statementsOf(w)
            assertTrue(text, a.none { it.typ == Typ.ROHSTOFFE || it.typ == Typ.KRITISCH || it.typ == Typ.FOERDERT })
            assertTrue(Einflussverzeichnis.commoditiesForStock(index, w).isEmpty())
        }
    }

    @Test(timeout = 20_000)
    fun inputMaterialStaysDependency() {
        // Use known from the description
        val zelle = Wertbild("ZELLE", null, "KR", "KR", beschreibung = "The company manufactures lithium-ion battery cells for electric vehicles.")
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, roleOf(zelle, "LITHIUM"))
        // Use known from the sector, named in the description
        val auto = Wertbild("AUTO2", "FAHRZEUGE", "DE", "DE", beschreibung = "The group builds cars; battery materials include cobalt.")
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, roleOf(auto, "KOBALT"))
        // Named at the SEC in the commodity section
        val sec = Rohstoffprofil.forItem(index, Wertbild("SECX", "FINANZEN", "US", "US"), Rohstoffprofil.SecAngaben("", listOf("KOBALT"))).treffer.single()
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, sec.rolle)
        // A different product behind the commodity is not an own product
        assertFalse(Rohstoffprofil.isProduced("the company produces cobalt alloys.", 21..26))
        assertTrue(Rohstoffprofil.isUsedAsInput("the company produces cobalt alloys.", 21..26))
        assertTrue(Rohstoffprofil.isUsedAsInput("its raw materials include steel; it purchases nickel, cobalt and chromium.", 54..59))
        assertFalse(Rohstoffprofil.isUsedAsInput("advises clients in the cobalt market.", 23..28))
        val legierung = Wertbild("LEG", null, "US", "US", beschreibung = "The company produces cobalt alloys for turbine blades.")
        assertEquals(Rohstoffprofil.EINSATZSTOFF, matchFor(legierung).getValue("KOBALT").verwendung)
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, roleOf(legierung, "KOBALT"))
        assertFalse(Rohstoffprofil.isProduced("produces electric vehicles using cobalt.", 33..38))
        assertTrue(Rohstoffprofil.isProduced("the company produces nickel, cobalt and copper.", 29..34))
        assertTrue(Rohstoffprofil.isProduced("designs tools with steel and mines cobalt in ontario.", 35..40))
    }

    // ---------------------------------------------------------------- Findings of the sample (274 stocks, 11.11.2026)
    private val BERGBAU_INDUSTRIE = "Other Industrial Metals & Mining"

    @Test(timeout = 20_000)
    fun producersWithProductWords() {
        // Rare earth producer that also builds magnets
        val erden = matchFor(Wertbild("SE.PROBE", "BERGBAU", "US", "US", industrie = BERGBAU_INDUSTRIE, beschreibung = "Produces rare earth materials. It owns and operates a rare earth mine and manufactures NdFeB permanent magnets."))
        assertEquals(setOf("SELTENE_ERDEN"), erden.keys)
        assertTrue(erden.getValue("SELTENE_ERDEN").selbst)
        // Lithium producer that names its buyers
        val lithium = matchFor(Wertbild("LI.PROBE", null, "BR", "BR", industrie = BERGBAU_INDUSTRIE, beschreibung = "Engages in the exploration and development of lithium deposits in Brazil. It serves lithium-ion battery supply chain for electric vehicle industries."))
        assertEquals(setOf("LITHIUM"), lithium.keys)
        assertTrue(lithium.getValue("LITHIUM").selbst)
        // Explorer with a refinery: no commodities from the buyers' supply chain
        val raffinerie = matchFor(Wertbild("RA.PROBE", null, "CA", "CA", industrie = BERGBAU_INDUSTRIE, beschreibung = "Engages in the acquisition and exploration of resource properties. The company explores cobalt, copper, and silver deposits. It also operates a hydrometallurgical cobalt refinery for producing battery materials for the electric vehicle supply chain."))
        assertEquals(setOf("KOBALT", "KUPFER", "SILBER"), raffinerie.keys)
        assertTrue(raffinerie.values.all { it.selbst })
        // Mineral sands: titanium dioxide is its own product
        val sande = matchFor(Wertbild("MS.PROBE", null, "AU", "AU", industrie = BERGBAU_INDUSTRIE, beschreibung = "Engages in the mining and processing of mineral sands. It produces zircon and titanium dioxide products of rutile and ilmenite."))
        assertTrue(sande.getValue("TITAN").selbst)
        // Copper producer that describes the use of its metal
        val kupfer = matchFor(Wertbild("CU.PROBE", null, "CL", "CL", industrie = "Copper", beschreibung = "Mines copper, which is used in wind turbines, solar panels and electric motors."))
        assertEquals(setOf("KUPFER"), kupfer.keys)
        // A steel works is listed under mining in the catalog, but buys zinc
        val stahl = matchFor(Wertbild("ST.PROBE", "BERGBAU", "DE", "DE", industrie = "Steel", beschreibung = "Operates blast furnaces and produces galvanized sheet using zinc."))
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, stahl.getValue("ZINK").rolle)
        assertEquals(Rohstoffprofil.Rolle.EINSATZ, stahl.getValue("EISENERZ").rolle)
        // Data centers for cryptocurrencies are not mining
        assertFalse(Rohstoffprofil.isMiner(Wertbild("BT.PROBE", null, "US", "US"), "", "is a bitcoin mining company with copper busbars in its data centers."))
        // Phosphate from own mines
        assertTrue(matchFor(Wertbild("PH.PROBE", "CHEMIE", "US", "US", beschreibung = "Owns and operates phosphate rock mines and produces phosphate fertilizers.")).getValue("PHOSPHAT").selbst)
    }

    @Test(timeout = 20_000)
    fun productWordsWithoutManufacturer() {
        fun ids(text: String, industrie: String? = null) = matchFor(Wertbild("X.PROBE", null, "US", "US", industrie = industrie, beschreibung = text)).keys
        // A battery manufacturer is not a vehicle maker
        val zellen = ids("The company offers automotive batteries, which include lithium-ion battery cells and packs for use in electric vehicle batteries.")
        assertTrue("LITHIUM" in zellen)
        assertFalse("SELTENE_ERDEN" in zellen)
        // A vehicle maker stays
        assertTrue("SELTENE_ERDEN" in ids("Designs, manufactures and sells electric vehicles."))
        // Fiber-optic sensors in medical devices are not fiber-optic manufacturing
        assertFalse("GERMANIUM" in ids("Offers a pressure guidewire and fiber optic sensor solutions used in medical devices."))
        assertTrue("GERMANIUM" in ids("Manufactures optical fiber and fiber optic cables for telecom networks."))
        // Grid operator
        assertFalse("GOLD" in ids("The wholesale segment provides interconnection services and broadband access."))
        assertFalse("GOLD" in ids("Provides mobile connectivity solutions to communications service providers."))
        assertTrue("GOLD" in ids("Designs and manufactures electronic connectors and sensors."))
        // Carbonate and solid oxide cells need no platinum
        assertFalse("PLATIN" in ids("Engages in the production of high temperature fuel cells based on carbonate fuel cell technology."))
        assertTrue("PLATIN" in ids("Develops hydrogen fuel cells for heavy trucks."))
        // Lessors and airlines build nothing
        val vermieter = ids("The leasing segment owns, leases, manages, and sells aircraft and aircraft engines, including 47 commercial aircraft.")
        assertFalse("TITAN" in vermieter)
        assertFalse("NICKEL" in vermieter)
        assertFalse("TITAN" in ids("Operates a fleet of 300 commercial aircraft."))
        assertTrue("NICKEL" in ids("Designs and produces commercial and defense aircraft engines."))
        assertFalse("NICKEL" in ids("Sells tooling systems used in the manufacture of airframes, aero engines, trucks and automobiles."))
        // Paint manufacturer: the country figures for titanium measure titanium sponge and do not apply to pigment
        assertFalse("TITAN" in ids("Manufactures paints and coatings based on titanium dioxide pigments."))
    }

    @Test(timeout = 20_000)
    fun companiesOnlyWithOwnStatements() {
        // The statement names aluminum from the industry; the company's figure (lithium) is not in the list
        val w = Wertbild("QX.PROBE", "FAHRZEUGE", "US", "US", industrie = "Auto Parts", beschreibung = "Develops solid-state lithium-metal battery technology.")
        val a = statementsOf(w).firstOrNull { it.typ == Typ.ROHSTOFFE }
        if (a != null && a.liste.none { it.schluessel == "LITHIUM" }) assertFalse(a.firma)
    }

    private fun mit(industrie: String, text: String, branche: String? = null) =
        matchFor(Wertbild("X.PROBE", branche, "US", "US", industrie = industrie, beschreibung = text))

    @Test(timeout = 20_000)
    fun fertilizerMakerWithOwnMiningExtractsPhosphate() {
        val integriert = "Acme Ltd. provides crop inputs and services. The company operates through three segments: Retail, Potash, and Phosphate. " +
            "The Potash segment includes mining and processing of potash. The Phosphate segment manufactures and sells solid and liquid phosphate fertilizers, phosphate feed, and purified phosphoric acid."
        val t = mit("Agricultural Inputs", integriert).getValue("PHOSPHAT")
        assertTrue(t.selbst)
        assertEquals(Rohstoffprofil.ERZEUGUNG, t.verwendung)
        // Without own mining phosphate remains an input material
        val kauf = "Beta ASA produces nitrogen fertilizers and NPK compounds. The company sells phosphate fertilizers and crop nutrition products to farmers."
        assertFalse(mit("Agricultural Inputs", kauf).getValue("PHOSPHAT").selbst)
    }

    @Test(timeout = 20_000)
    fun processingFeedstockIsNoProduct() {
        val amg = "AMG Test N.V. develops, produces, and sells energy storage materials. The company extracts spodumene; and produces technical-grade lithium carbonate. " +
            "It also produces high-purity natural graphite, as well as antimony trioxide from base forms of antimony metal."
        val t = mit("Other Industrial Metals & Mining", amg)
        assertFalse("Antimon aus Zukauf", t.getValue("ANTIMON").selbst)
        assertTrue(t.getValue("ANTIMON").einsatz)
        assertTrue(t.getValue("LITHIUM").selbst)
        // Whoever mines the metal itself remains a producer
        val grube = "Gamma Corp. operates an antimony mine and produces antimony metal. It also makes antimony trioxide from antimony metal."
        assertTrue(mit("Other Industrial Metals & Mining", grube).getValue("ANTIMON").selbst)
    }

    @Test(timeout = 20_000)
    fun autoPartsSeparateDealersTireMakersAndSoftware() {
        val reifen = "Tyreco Corp. develops, manufactures, distributes, and sells tires and related products in the Americas. It operates 750 retail outlets."
        val haendler = "Partsmart, Inc. provides automotive aftermarket parts. The company offers batteries, brakes, belts and hoses, and wiper blades through its stores and online."
        val software = "Selfdrive Innovation, Inc. engages in the self-driving technology business. It focuses on developing a platform that brings self-driving hardware, software, and data services together."
        val bauteile = "Wireco Inc. designs and manufactures wiring harnesses and electrical components for vehicles."
        val r = mit("Auto Parts", reifen)
        assertEquals(setOf("EISENERZ", "ZINK"), r.keys)
        assertTrue(mit("Auto Parts", haendler).isEmpty())
        assertTrue(mit("Auto Parts", software).isEmpty())
        assertTrue("KUPFER" in mit("Auto Parts", bauteile))
        // Without a description the industry applies as before
        assertTrue("KUPFER" in mit("Auto Parts", ""))
    }

    @Test(timeout = 20_000)
    fun licenseHoldersDoNotExplore() {
        val texte = listOf(
            "Rollo Corp. operates as a royalty and stream company focused on precious metals. It also manages its portfolio of gold, silver, and copper interests.",
            "Strimo Ltd. operates as a precious metal streaming company. It explores for gold, silver, and cobalt deposits in Canada and Peru.",
            "Aurex Inc. acquires and manages precious metal streams, royalties, and related interests. The financing covers gold, silver, nickel, and lithium projects.",
        )
        for (text in texte) {
            val w = Wertbild("L.PROBE", null, "CA", "CA", industrie = "Gold", beschreibung = text)
            val t = matchFor(w)
            assertTrue(text, t.isNotEmpty())
            assertTrue(text, t.values.all { it.verwendung == Rohstoffprofil.LIZENZ && it.selbst })
            val a = statementsOf(w)
            assertEquals(text, 2.0, a.single { it.typ == Typ.FOERDERT }.zahl, 0.0)
            assertTrue(a.none { it.typ == Typ.ROHSTOFFE })
        }
        // Only named metals: the industry "Gold" delivers no line for it
        assertTrue("PLATIN" !in matchFor(Wertbild("L.PROBE", null, "CA", "CA", industrie = "Gold", beschreibung = texte[0])))
        // A mine paying royalties to licensors is not a royalty company, nor is "Upstream Corporation"
        val mine = Wertbild("M.PROBE", null, "CA", "CA", industrie = "Gold", beschreibung = "Digger Inc. operates a gold mine in Ontario and pays royalties to the land owner.")
        assertEquals(Rohstoffprofil.FOERDERUNG, matchFor(mine).getValue("GOLD").verwendung)
        val alu = Wertbild("U.PROBE", null, "US", "US", industrie = "Aluminum", beschreibung = "Smelt Inc. produces aluminum. It was formerly known as Smelt Upstream Corporation.")
        assertTrue(matchFor(alu).values.none { it.verwendung == Rohstoffprofil.LIZENZ })
    }

    @Test
    fun shortCountryNames() {
        assertEquals("DR Kongo", shortCountryName("Demokratische Republik Kongo"))
        assertEquals("USA", shortCountryName("Vereinigte Staaten"))
        assertEquals("DR Congo", shortCountryName("Democratic Republic of the Congo"))
        assertEquals("China", shortCountryName("China"))
    }
}
