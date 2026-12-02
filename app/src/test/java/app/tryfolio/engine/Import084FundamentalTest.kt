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

// Fundamentaldaten: Exporte von FMP und EODHD (JSON, CSV), Adapter mit eigenem Schluessel gegen einen Ersatz fuer das Netz, Wirkung
// auf das Profil. Gepruefte Formen der Antworten stammen aus der Dokumentation der Anbieter, ein Abruf mit echtem Schluessel ist nicht Teil
// der Tests.
class Import084FundamentalTest {
    private fun datei(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun probe(name: String) = datei("src/test/resources/import/fundamental/$name", "../app/src/test/resources/import/fundamental/$name").readBytes()
    private fun asset(name: String) = datei("src/main/assets/$name", "../app/src/main/assets/$name")
    private fun tag(j: Int, m: Int, d: Int) = LocalDate.of(j, m, d).toEpochDay()

    @Before fun vorbereiten() {
        ImportKern.schemaLeser = { asset(it).readText() }
        ImportFundamental.adapterLeser = { asset(it).readText() }
    }

    @After fun aufraeumen() {
        EigeneImporte.einrichten(null)
    }

    @Test fun fmpAntwortenWerdenJahrenUndQuartalenZugeordnet() {
        val guv = ImportFundamental.ausJson(probe("fmp_income_annual_SAPDE.json").decodeToString())!!
        assertEquals("FMP", guv.quelle)
        assertEquals("EUR", guv.waehrung)
        assertEquals(3, guv.perioden.size)
        assertTrue(guv.perioden.all { it.jahr })
        assertEquals(tag(2023, 12, 31), guv.perioden.first().ende)
        val j25 = guv.perioden.last()
        assertEquals(36800e6, j25.w.getValue("umsatz"), 1.0)
        assertEquals(7600e6, j25.w.getValue("betrieb"), 1.0)
        assertEquals(5.05, j25.w.getValue("eps"), 1e-9)
        val q = ImportFundamental.ausJson(probe("fmp_income_quarter_SAPDE.json").decodeToString())!!
        assertEquals(4, q.perioden.size)
        assertTrue(q.perioden.none { it.jahr })
        assertEquals(1600e6, q.perioden.first().w.getValue("gewinn"), 1.0)
    }

    @Test fun eodhdGesamtantwortLiefertGuvBilanzUndCashflowInEinerPeriode() {
        val e = ImportFundamental.ausJson(probe("eodhd_fundamentals_SAPDE.json").decodeToString())!!
        assertEquals("EODHD", e.quelle)
        assertEquals(3, e.perioden.count { it.jahr })
        assertEquals(4, e.perioden.count { !it.jahr })
        val j25 = e.perioden.first { it.jahr && it.ende == tag(2025, 12, 31) }.w
        assertEquals(36800e6, j25.getValue("umsatz"), 1.0)
        assertEquals(68000e6, j25.getValue("aktiva"), 1.0)
        assertEquals(8000e6, j25.getValue("schulden"), 1.0)
        assertEquals(7000e6, j25.getValue("fcf"), 1.0)
        // Dieselben Zahlen wie in der FMP-Antwort
        val f = ImportFundamental.ausJson(probe("fmp_income_annual_SAPDE.json").decodeToString())!!.perioden.last().w
        for (k in listOf("umsatz", "brutto", "betrieb", "gewinn", "ebitda")) assertEquals(k, f.getValue(k), j25.getValue(k), 1.0)
        assertNull(ImportFundamental.ausJson("{\"foo\": 1}"))
        assertNull(ImportFundamental.ausJson("kein json"))
        assertNull(ImportFundamental.ausJson("[]"))
    }

    @Test fun csvExportMitDeutschenSpaltenUndFehlerzeile() {
        val v = ImportFundamental.vorschau(ImportKern.tabelle(probe("fundamentals_export_de.csv")))!!
        val e = ImportFundamental.lesenCsv(v)
        assertEquals(3, e.daten.perioden.size)
        assertTrue(e.daten.perioden.all { it.jahr })
        assertEquals(36800.0, e.daten.perioden.last().w.getValue("umsatz"), 1e-6)
        assertEquals(5.05, e.daten.perioden.last().w.getValue("eps"), 1e-9)
        assertEquals(listOf(5 to "zahl"), e.fehler.map { it.zeile to it.grund })
    }

    // ------------------------------------------------------------ Adapter

    @Test fun adapterSindDeklarativUndBauenDieAdresseMitSchluesselAmEnde() {
        val fmp = ImportFundamental.adapter("fmp")
        val ep = fmp.endpunkte.first { it.art == "guv" }
        val a = ImportFundamental.adresse(fmp, ep, ep.ausgaben.first { it.jahr }, "SAP.DE", "KEY+1")
        assertEquals("https://financialmodelingprep.com/stable/income-statement?symbol=SAP.DE&period=annual&limit=12&apikey=KEY%2B1", a)
        val eod = ImportFundamental.adapter("eodhd")
        assertEquals("SAP.XETRA", ImportFundamental.anbieterSymbol(eod, "SAP.DE"))
        assertEquals("AAPL.US", ImportFundamental.anbieterSymbol(eod, "AAPL"))
        assertEquals("SAP.DE", ImportFundamental.anbieterSymbol(fmp, "SAP.DE"))
        val ep2 = eod.endpunkte.first { it.art == "bilanz" }
        assertEquals("https://eodhd.com/api/fundamentals/SAP.XETRA?filter=Financials::Balance_Sheet&fmt=json&api_token=abc", ImportFundamental.adresse(eod, ep2, ep2.ausgaben.first(), "SAP.XETRA", "abc"))
    }

    private fun fmpNetz(urls: MutableList<String>) = ImportFundamental.Transport { url ->
        urls += url
        val datei = when {
            "income-statement" in url && "period=annual" in url -> "fmp_income_annual_SAPDE.json"
            "income-statement" in url -> "fmp_income_quarter_SAPDE.json"
            "balance-sheet" in url && "period=annual" in url -> "fmp_balance_annual_SAPDE.json"
            "cash-flow" in url && "period=annual" in url -> "fmp_cashflow_annual_SAPDE.json"
            else -> null
        }
        ImportFundamental.Antwort(200, datei?.let { probe(it).decodeToString() } ?: "[]")
    }

    @Test fun fmpAbrufMitErsatzNetzHolt6AntwortenUndSchluesselStehtNurInDerAdresse() {
        val urls = ArrayList<String>()
        val r = runBlocking { ImportFundamental.abrufen(ImportFundamental.adapter("fmp"), "SAP.DE", "GEHEIM123", fmpNetz(urls)) }
        assertEquals(6, urls.size)
        assertTrue(urls.all { it.startsWith("https://financialmodelingprep.com/stable/") && it.endsWith("apikey=GEHEIM123") })
        val f = (r as ImportFundamental.Abruf.Ok).fund
        assertEquals("SAP.DE", f.symbol)
        assertEquals("EUR", f.waehrung)
        assertEquals(3, f.perioden.count { it.jahr })
        assertEquals(4, f.perioden.count { !it.jahr })
        val j25 = f.perioden.first { it.jahr && it.ende == tag(2025, 12, 31) }.w
        assertEquals(36800e6, j25.getValue("umsatz"), 1.0)
        assertEquals(40000e6, j25.getValue("eigenkapital"), 1.0)
        assertEquals(8100e6, j25.getValue("cfbetrieb"), 1.0)
        assertFalse(r.toString().contains("GEHEIM123"))
        assertFalse(ImportFundamental.kodieren(f).contains("GEHEIM123"))
    }

    @Test fun eodhdAbrufHoltJahreUndQuartaleMitEinemAufrufJeBereich() {
        val urls = ArrayList<String>()
        val gesamt = probe("eodhd_fundamentals_SAPDE.json").decodeToString()
        val fin = (kotlinx.serialization.json.Json.parseToJsonElement(gesamt) as JsonObject)["Financials"]!!.jsonObject
        val netz = ImportFundamental.Transport { url ->
            urls += url
            val art = Regex("filter=Financials::([A-Za-z_]+)").find(url)!!.groupValues[1]
            ImportFundamental.Antwort(200, fin[art].toString())
        }
        val r = runBlocking { ImportFundamental.abrufen(ImportFundamental.adapter("eodhd"), "SAP.DE", "TOKEN9", netz) }
        assertEquals(3, urls.size)
        assertTrue(urls.all { it.contains("SAP.XETRA") && it.endsWith("api_token=TOKEN9") })
        val f = (r as ImportFundamental.Abruf.Ok).fund
        assertEquals(3, f.perioden.count { it.jahr })
        assertEquals(4, f.perioden.count { !it.jahr })
        assertEquals(68000e6, f.perioden.first { it.jahr && it.ende == tag(2025, 12, 31) }.w.getValue("aktiva"), 1.0)
    }

    @Test fun fehlerAmNetzWerdenOhneSchluesselGemeldet() {
        val fmp = ImportFundamental.adapter("fmp")
        fun art(code: Int, text: String?) = (runBlocking { ImportFundamental.abrufen(fmp, "SAP.DE", "GEHEIM", { ImportFundamental.Antwort(code, text) }) } as ImportFundamental.Abruf.Fehler).art
        assertEquals("schluessel", art(401, "{\"Error Message\":\"Invalid API KEY. GEHEIM\"}"))
        assertEquals("schluessel", art(403, null))
        assertEquals("limit", art(429, null))
        assertEquals("netz", art(0, null))
        assertEquals("antwort", art(500, "x"))
        assertEquals("antwort", art(200, "kein json"))
        assertEquals("leer", art(200, "[]"))
        val ohne = runBlocking { ImportFundamental.abrufen(fmp, "SAP.DE", "  ", { ImportFundamental.Antwort(200, "[]") }) } as ImportFundamental.Abruf.Fehler
        assertEquals("schluessel", ohne.art)
        val eod = runBlocking { ImportFundamental.abrufen(ImportFundamental.adapter("eodhd"), "^GSPC", "K", { ImportFundamental.Antwort(200, "{}") }) } as ImportFundamental.Abruf.Fehler
        assertEquals("symbol", eod.art)
    }

    // ------------------------------------------------------------ Speichern und Wirkung

    @Test fun importErgaenztDasProfilUndVerschwindetNachDemLoeschen() {
        val ordner = kotlin.io.path.createTempDirectory("b36fund").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            val yahoo = MarketApi.Profile(sector = "Technology", description = "Beschreibung", revenue = 1.0, trailingPe = 31.5)
            assertSame(yahoo, ImportFundamental.anwenden("SAP.DE", yahoo))
            assertNull(ImportFundamental.anwenden("SAP.DE", null))
            for (n in listOf("fmp_income_annual_SAPDE.json", "fmp_income_quarter_SAPDE.json", "fmp_balance_annual_SAPDE.json", "fmp_cashflow_annual_SAPDE.json")) {
                val s = ImportFormate.oeffnen(ImportFormate.FUNDAMENTAL, n, probe(n))!!
                val m = s.modell()
                assertTrue(n, m.bereit)
                assertEquals(n, "FMP", m.erkannt)
                assertEquals("EUR", m.parameter.first { it.id == "waehrung" }.wert)
                s.parameter("symbol", "SAP.DE")
                assertTrue(n, s.speichern() > 0)
            }
            assertEquals(1, EigeneImporte.eintraegeDer(EigeneImporte.Art.FUNDAMENTAL).size)
            val p = ImportFundamental.anwenden("SAP.DE", yahoo)!!
            // Eigene Zahlen gehen vor, der Rest der Kursquelle bleibt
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
            // Ohne Profil der Kursquelle entsteht eines aus den eigenen Zahlen
            assertEquals(3, ImportFundamental.anwenden("SAP.DE", null)!!.yearly.size)
            // Anderes Symbol bleibt unberuehrt
            assertSame(yahoo, ImportFundamental.anwenden("SIE.DE", yahoo))
            // Neustart und Loeschen
            EigeneImporte.einrichten(ordner)
            assertNotNull(ImportFundamental.laden("SAP.DE"))
            EigeneImporte.loeschen(EigeneImporte.Art.FUNDAMENTAL, "fund-SAP.DE")
            assertSame(yahoo, ImportFundamental.anwenden("SAP.DE", yahoo))
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun csvUndEodhdDateiUeberDieSitzungen() {
        val ordner = kotlin.io.path.createTempDirectory("b36fund2").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            val e = ImportFormate.oeffnen(ImportFormate.FUNDAMENTAL, "SAP_eodhd.json", probe("eodhd_fundamentals_SAPDE.json"))!!
            assertEquals("EODHD", e.modell().erkannt)
            e.parameter("symbol", "SAP.DE")
            assertEquals(7, e.speichern())
            val c = ImportFormate.oeffnen(ImportFormate.FUNDAMENTAL, "SAP_export.csv", probe("fundamentals_export_de.csv"))!!
            val mc = c.modell()
            assertTrue(mc.bereit)
            assertEquals(1, mc.fehlerGesamt)
            assertTrue(mc.felder.first { it.id == "umsatz" }.spalte >= 0)
            c.parameter("symbol", "SAP.DE")
            assertEquals(3, c.speichern())
            // Die CSV liegt in Millionen und ueberschreibt je Periode nur ihre Felder: Umsatz der Jahre kommt aus der CSV
            val f = ImportFundamental.laden("SAP.DE")!!
            assertEquals(36800.0, f.perioden.first { it.jahr && it.ende == tag(2025, 12, 31) }.w.getValue("umsatz"), 1e-6)
            assertEquals(68000e6, f.perioden.first { it.jahr && it.ende == tag(2025, 12, 31) }.w.getValue("aktiva"), 1.0)
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun erkennungVonFundamentaldateien() {
        assertEquals(ImportFormate.FUNDAMENTAL, ImportFormate.erkennen("a.json", probe("fmp_income_annual_SAPDE.json")))
        assertEquals(ImportFormate.FUNDAMENTAL, ImportFormate.erkennen("a.csv", probe("fundamentals_export_de.csv")))
        assertNull(ImportFormate.oeffnen(ImportFormate.FUNDAMENTAL, "x.json", "{\"a\":1}".toByteArray()))
    }
}
