package app.tryfolio.engine

import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Fundamental data: exports from FMP and EODHD (JSON, CSV), adapters with own key against a stand-in for the network, effect
// on the profile. The response shapes tested come from the providers' documentation, a fetch with a real key is not part
// of the tests.
class Import084FundamentalTest {
    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun liveProbe(name: String) = fileOf("src/test/resources/import/fundamental/$name", "../app/src/test/resources/import/fundamental/$name").readBytes()
    private fun asset(name: String) = fileOf("src/main/assets/$name", "../app/src/main/assets/$name")
    private fun dayOf(j: Int, m: Int, d: Int) = LocalDate.of(j, m, d).toEpochDay()

    @Before fun prepareFor() {
        ImportKern.schemaLeser = { asset(it).readText() }
        ImportFundamental.adapterLeser = { asset(it).readText() }
    }

    @After fun cleanUp() {
        EigeneImporte.setUp(null)
    }

    @Test fun fmpResponsesAreMappedToYearsAndQuarters() {
        val guv = ImportFundamental.fundamentalsFromJson(liveProbe("fmp_income_annual_SAPDE.json").decodeToString())!!
        assertEquals("FMP", guv.quelle)
        assertEquals("EUR", guv.waehrung)
        assertEquals(3, guv.perioden.size)
        assertTrue(guv.perioden.all { it.jahr })
        assertEquals(dayOf(2023, 12, 31), guv.perioden.first().ende)
        val j25 = guv.perioden.last()
        assertEquals(36800e6, j25.w.getValue("umsatz"), 1.0)
        assertEquals(7600e6, j25.w.getValue("betrieb"), 1.0)
        assertEquals(5.05, j25.w.getValue("eps"), 1e-9)
        val q = ImportFundamental.fundamentalsFromJson(liveProbe("fmp_income_quarter_SAPDE.json").decodeToString())!!
        assertEquals(4, q.perioden.size)
        assertTrue(q.perioden.none { it.jahr })
        assertEquals(1600e6, q.perioden.first().w.getValue("gewinn"), 1.0)
    }

    @Test fun eodhdFullResponseYieldsAllStatementsInOnePeriod() {
        val e = ImportFundamental.fundamentalsFromJson(liveProbe("eodhd_fundamentals_SAPDE.json").decodeToString())!!
        assertEquals("EODHD", e.quelle)
        assertEquals(3, e.perioden.count { it.jahr })
        assertEquals(4, e.perioden.count { !it.jahr })
        val j25 = e.perioden.first { it.jahr && it.ende == dayOf(2025, 12, 31) }.w
        assertEquals(36800e6, j25.getValue("umsatz"), 1.0)
        assertEquals(68000e6, j25.getValue("aktiva"), 1.0)
        assertEquals(8000e6, j25.getValue("schulden"), 1.0)
        assertEquals(7000e6, j25.getValue("fcf"), 1.0)
        // The same numbers as in the FMP response
        val f = ImportFundamental.fundamentalsFromJson(liveProbe("fmp_income_annual_SAPDE.json").decodeToString())!!.perioden.last().w
        for (k in listOf("umsatz", "brutto", "betrieb", "gewinn", "ebitda")) assertEquals(k, f.getValue(k), j25.getValue(k), 1.0)
        assertNull(ImportFundamental.fundamentalsFromJson("{\"foo\": 1}"))
        assertNull(ImportFundamental.fundamentalsFromJson("kein json"))
        assertNull(ImportFundamental.fundamentalsFromJson("[]"))
    }

    @Test fun csvExportWithGermanColumnsAndErrorRow() {
        val v = ImportFundamental.previewOf(ImportKern.tableOf(liveProbe("fundamentals_export_de.csv")))!!
        val e = ImportFundamental.parseFundamentalCsv(v)
        assertEquals(3, e.daten.perioden.size)
        assertTrue(e.daten.perioden.all { it.jahr })
        assertEquals(36800.0, e.daten.perioden.last().w.getValue("umsatz"), 1e-6)
        assertEquals(5.05, e.daten.perioden.last().w.getValue("eps"), 1e-9)
        assertEquals(listOf(5 to "zahl"), e.fehler.map { it.zeile to it.grund })
    }

    // ------------------------------------------------------------ Adapters

    @Test fun adaptersAreDeclarativeAndPutKeyAtUrlEnd() {
        val fmp = ImportFundamental.fundamentalAdapter("fmp")
        val ep = fmp.endpunkte.first { it.art == "guv" }
        val a = ImportFundamental.addressFrom(fmp, ep, ep.ausgaben.first { it.jahr }, "SAP.DE", "KEY+1")
        assertEquals("https://financialmodelingprep.com/stable/income-statement?symbol=SAP.DE&period=annual&limit=12&apikey=KEY%2B1", a)
        val eod = ImportFundamental.fundamentalAdapter("eodhd")
        assertEquals("SAP.XETRA", ImportFundamental.providerSymbol(eod, "SAP.DE"))
        assertEquals("AAPL.US", ImportFundamental.providerSymbol(eod, "AAPL"))
        assertEquals("SAP.DE", ImportFundamental.providerSymbol(fmp, "SAP.DE"))
        val ep2 = eod.endpunkte.first { it.art == "bilanz" }
        assertEquals("https://eodhd.com/api/fundamentals/SAP.XETRA?filter=Financials::Balance_Sheet&fmt=json&api_token=abc", ImportFundamental.addressFrom(eod, ep2, ep2.ausgaben.first(), "SAP.XETRA", "abc"))
    }

    private fun fakeFmpNetwork(urls: MutableList<String>) = ImportFundamental.Transport { url ->
        urls += url
        val datei = when {
            "income-statement" in url && "period=annual" in url -> "fmp_income_annual_SAPDE.json"
            "income-statement" in url -> "fmp_income_quarter_SAPDE.json"
            "balance-sheet" in url && "period=annual" in url -> "fmp_balance_annual_SAPDE.json"
            "cash-flow" in url && "period=annual" in url -> "fmp_cashflow_annual_SAPDE.json"
            else -> null
        }
        ImportFundamental.Antwort(200, datei?.let { liveProbe(it).decodeToString() } ?: "[]")
    }

    @Test fun fmpFetchWithFakeNetworkGetsSixResponses() {
        val urls = ArrayList<String>()
        val r = runBlocking { ImportFundamental.fetchData(ImportFundamental.fundamentalAdapter("fmp"), "SAP.DE", "GEHEIM123", fakeFmpNetwork(urls)) }
        assertEquals(6, urls.size)
        assertTrue(urls.all { it.startsWith("https://financialmodelingprep.com/stable/") && it.endsWith("apikey=GEHEIM123") })
        val f = (r as ImportFundamental.Abruf.Ok).fund
        assertEquals("SAP.DE", f.symbol)
        assertEquals("EUR", f.waehrung)
        assertEquals(3, f.perioden.count { it.jahr })
        assertEquals(4, f.perioden.count { !it.jahr })
        val j25 = f.perioden.first { it.jahr && it.ende == dayOf(2025, 12, 31) }.w
        assertEquals(36800e6, j25.getValue("umsatz"), 1.0)
        assertEquals(40000e6, j25.getValue("eigenkapital"), 1.0)
        assertEquals(8100e6, j25.getValue("cfbetrieb"), 1.0)
        assertFalse(r.toString().contains("GEHEIM123"))
        assertFalse(ImportFundamental.encodeText(f).contains("GEHEIM123"))
    }

    @Test fun eodhdFetchGetsYearsAndQuartersWithOneCallPerArea() {
        val urls = ArrayList<String>()
        val gesamt = liveProbe("eodhd_fundamentals_SAPDE.json").decodeToString()
        val fin = (kotlinx.serialization.json.Json.parseToJsonElement(gesamt) as JsonObject)["Financials"]!!.jsonObject
        val netz = ImportFundamental.Transport { url ->
            urls += url
            val art = Regex("filter=Financials::([A-Za-z_]+)").find(url)!!.groupValues[1]
            ImportFundamental.Antwort(200, fin[art].toString())
        }
        val r = runBlocking { ImportFundamental.fetchData(ImportFundamental.fundamentalAdapter("eodhd"), "SAP.DE", "TOKEN9", netz) }
        assertEquals(3, urls.size)
        assertTrue(urls.all { it.contains("SAP.XETRA") && it.endsWith("api_token=TOKEN9") })
        val f = (r as ImportFundamental.Abruf.Ok).fund
        assertEquals(3, f.perioden.count { it.jahr })
        assertEquals(4, f.perioden.count { !it.jahr })
        assertEquals(68000e6, f.perioden.first { it.jahr && it.ende == dayOf(2025, 12, 31) }.w.getValue("aktiva"), 1.0)
    }

    @Test fun networkErrorsAreReportedWithoutKey() {
        val fmp = ImportFundamental.fundamentalAdapter("fmp")
        fun kindFor(code: Int, text: String?) = (runBlocking { ImportFundamental.fetchData(fmp, "SAP.DE", "GEHEIM", { ImportFundamental.Antwort(code, text) }) } as ImportFundamental.Abruf.Fehler).art
        assertEquals("schluessel", kindFor(401, "{\"Error Message\":\"Invalid API KEY. GEHEIM\"}"))
        assertEquals("schluessel", kindFor(403, null))
        assertEquals("limit", kindFor(429, null))
        assertEquals("netz", kindFor(0, null))
        assertEquals("antwort", kindFor(500, "x"))
        assertEquals("antwort", kindFor(200, "kein json"))
        assertEquals("leer", kindFor(200, "[]"))
        val ohne = runBlocking { ImportFundamental.fetchData(fmp, "SAP.DE", "  ", { ImportFundamental.Antwort(200, "[]") }) } as ImportFundamental.Abruf.Fehler
        assertEquals("schluessel", ohne.art)
        val eod = runBlocking { ImportFundamental.fetchData(ImportFundamental.fundamentalAdapter("eodhd"), "^GSPC", "K", { ImportFundamental.Antwort(200, "{}") }) } as ImportFundamental.Abruf.Fehler
        assertEquals("symbol", eod.art)
    }

    // ------------------------------------------------------------ Storing and effect

    @Test fun importSupplementsProfileAndVanishesOnDelete() {
        val ordner = kotlin.io.path.createTempDirectory("b36fund").toFile()
        try {
            EigeneImporte.setUp(ordner)
            val yahoo = MarketApi.Profile(sector = "Technology", description = "Beschreibung", revenue = 1.0, trailingPe = 31.5)
            assertSame(yahoo, ImportFundamental.applyTo("SAP.DE", yahoo))
            assertNull(ImportFundamental.applyTo("SAP.DE", null))
            for (n in listOf("fmp_income_annual_SAPDE.json", "fmp_income_quarter_SAPDE.json", "fmp_balance_annual_SAPDE.json", "fmp_cashflow_annual_SAPDE.json")) {
                val s = ImportFormate.openResource(ImportFormate.FUNDAMENTAL, n, liveProbe(n))!!
                val m = s.modelOf()
                assertTrue(n, m.bereit)
                assertEquals(n, "FMP", m.erkannt)
                assertEquals("EUR", m.parameter.first { it.id == "waehrung" }.wert)
                s.parameter("symbol", "SAP.DE")
                assertTrue(n, s.persist() > 0)
            }
            assertEquals(1, EigeneImporte.entriesOfKind(EigeneImporte.Art.FUNDAMENTAL).size)
            val p = ImportFundamental.applyTo("SAP.DE", yahoo)!!
            // Own numbers take precedence, the rest of the price source stays
            assertEquals(36800e6, p.revenue, 1.0)
            assertEquals(5900e6, p.netIncome, 1.0)
            assertEquals(68000e6, p.totalAssets, 1.0)
            assertEquals(7000e6, p.freeCashflow, 1.0)
            assertEquals("EUR", p.financialCurrency)
            assertEquals(3, p.yearly.size)
            assertEquals(4, p.quarterly.size)
            assertEquals("2025", p.yearly.last().label)
            assertEquals(36800e6, p.yearly.last().revenue, 1.0)
            assertEquals(7600e6, p.yearly.last().operatingIncome, 1.0)
            assertEquals("2025-12-31", p.quarterly.last().label)
            assertEquals("Technology", p.sector)
            assertEquals(31.5, p.trailingPe, 1e-9)
            // Without a profile from the price source, one is created from the own numbers
            assertEquals(3, ImportFundamental.applyTo("SAP.DE", null)!!.yearly.size)
            // Other symbol stays untouched
            assertSame(yahoo, ImportFundamental.applyTo("SIE.DE", yahoo))
            // Restart and delete
            EigeneImporte.setUp(ordner)
            assertNotNull(ImportFundamental.loadFrom("SAP.DE"))
            EigeneImporte.deleteItem(EigeneImporte.Art.FUNDAMENTAL, "fund-SAP.DE")
            assertSame(yahoo, ImportFundamental.applyTo("SAP.DE", yahoo))
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun csvAndEodhdFileViaSessions() {
        val ordner = kotlin.io.path.createTempDirectory("b36fund2").toFile()
        try {
            EigeneImporte.setUp(ordner)
            val e = ImportFormate.openResource(ImportFormate.FUNDAMENTAL, "SAP_eodhd.json", liveProbe("eodhd_fundamentals_SAPDE.json"))!!
            assertEquals("EODHD", e.modelOf().erkannt)
            e.parameter("symbol", "SAP.DE")
            assertEquals(7, e.persist())
            val c = ImportFormate.openResource(ImportFormate.FUNDAMENTAL, "SAP_export.csv", liveProbe("fundamentals_export_de.csv"))!!
            val mc = c.modelOf()
            assertTrue(mc.bereit)
            assertEquals(1, mc.fehlerGesamt)
            assertTrue(mc.felder.first { it.id == "umsatz" }.spalte >= 0)
            c.parameter("symbol", "SAP.DE")
            assertEquals(3, c.persist())
            // The CSV is in millions and overwrites only its own fields per period: annual revenue comes from the CSV
            val f = ImportFundamental.loadFrom("SAP.DE")!!
            assertEquals(36800.0, f.perioden.first { it.jahr && it.ende == dayOf(2025, 12, 31) }.w.getValue("umsatz"), 1e-6)
            assertEquals(68000e6, f.perioden.first { it.jahr && it.ende == dayOf(2025, 12, 31) }.w.getValue("aktiva"), 1.0)
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun detectionOfFundamentalFiles() {
        assertEquals(ImportFormate.FUNDAMENTAL, ImportFormate.recognize("a.json", liveProbe("fmp_income_annual_SAPDE.json")))
        assertEquals(ImportFormate.FUNDAMENTAL, ImportFormate.recognize("a.csv", liveProbe("fundamentals_export_de.csv")))
        assertNull(ImportFormate.openResource(ImportFormate.FUNDAMENTAL, "x.json", "{\"a\":1}".toByteArray()))
    }
}
