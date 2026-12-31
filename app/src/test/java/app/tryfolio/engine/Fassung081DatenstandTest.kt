package app.tryfolio.engine

import app.tryfolio.i18n.DatenstandTexte
import app.tryfolio.market.Daten
import app.tryfolio.market.Edgar13f
import app.tryfolio.market.Investoren
import app.tryfolio.market.Pflege13f
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// data status and upkeep of the holdings: due date after the filing deadline, newer status wins, no SEC fetch without contact,
// staggering and daily limit, same figures on both paths (search and upkeep, app and script tools/sec/investoren_holen.py).
class Fassung081DatenstandTest {

    @After fun navigateBack() { Daten.resetForTest() }

    private fun ms(iso: String) = LocalDate.parse(iso).toEpochDay() * 86_400_000L
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("sec13f/$name")!!.readBytes().decodeToString()

    private fun positionOrValue(cusip: String, wert: Double, stueck: Double, art: String = "aktie") = Investoren.Position("X $cusip", null, cusip, wert, stueck, art)
    private fun quarterOf(stichtag: String, eingang: String, vararg p: Investoren.Position) = Investoren.Quartal(stichtag, eingang, p.sumOf { it.wert }, p.toList())
    private fun fundsOf(id: String, vararg q: Investoren.Quartal) = Investoren.Investor(id, "Name $id", "Firma $id", "0000000" + id.hashCode().toString().takeLast(3).padStart(3, '0'), "s", "s", q.toList())

    // ---------------------------------------------------------------- due date after the filing deadline

    @Test fun dueDateAfterFilingDeadline() {
        // 30.09. plus 45 days is 14.11.: before that Q2 applies, from that day Q3
        assertEquals(LocalDate.parse("2026-06-30"), Datenstand13f.dueReferenceDate(ms("2026-11-13")))
        assertEquals(LocalDate.parse("2026-09-30"), Datenstand13f.dueReferenceDate(ms("2026-11-14")))
        assertEquals(LocalDate.parse("2026-09-30"), Datenstand13f.dueReferenceDate(ms("2027-02-13")))
        assertEquals(LocalDate.parse("2026-12-31"), Datenstand13f.dueReferenceDate(ms("2027-02-14")))
        // Turn of the year
        assertEquals(LocalDate.parse("2025-09-30"), Datenstand13f.dueReferenceDate(ms("2026-02-13")))
        // the same rule as the note on the list
        assertEquals("Q3 2026" to 1, Runde10c.dueQuarters(listOf("2026-06-30", "2026-09-30"), ms("2026-11-18")))
        val faellig = LocalDate.parse("2026-09-30")
        assertTrue(Datenstand13f.isOutdated("2026-06-30", faellig))
        assertFalse(Datenstand13f.isOutdated("2026-09-30", faellig))
        assertFalse(Datenstand13f.isOutdated("2026-12-31", faellig))
        assertTrue(Datenstand13f.isOutdated(null, faellig))
        assertTrue(Datenstand13f.isOutdated("kaputt", faellig))
    }

    @Test fun nothingDueBeforeDeadline() {
        val liste = listOf(Datenstand13f.Fonds("a", "2026-06-30"), Datenstand13f.Fonds("b", "2026-06-30"))
        val heute = LocalDate.parse("2026-11-13")
        val p = Datenstand13f.planOf(liste, emptySet(), null, emptyMap(), heute, Datenstand13f.dueReferenceDate(ms(heute.toString())))
        assertTrue(p.alle.isEmpty())
        val nach = LocalDate.parse("2026-11-14")
        val p2 = Datenstand13f.planOf(liste, emptySet(), null, emptyMap(), nach, Datenstand13f.dueReferenceDate(ms(nach.toString())))
        assertEquals(listOf("a", "b"), p2.alle)
    }

    // ---------------------------------------------------------------- newer status wins

    @Test fun newerStateWins() {
        val q2 = quarterOf("2026-06-30", "2026-08-10", positionOrValue("111111111", 10.0, 1.0))
        val q3 = quarterOf("2026-09-30", "2026-11-10", positionOrValue("111111111", 20.0, 2.0))
        val buendel = fundsOf("a", q2)
        val selbst = fundsOf("a", q3).copy(name = "Anderer Name")
        // fetched by ourselves is newer: figures from there, name and texts from the bundle
        val j = Datenstand13f.newerInvestor(buendel, selbst)
        assertEquals("2026-09-30", j.aktuell?.stichtag)
        assertEquals("Name a", j.name)
        // bundle newer or equal: the signed bundle applies
        assertEquals(buendel.copy(), Datenstand13f.newerInvestor(buendel, fundsOf("a", q2.copy(eingereicht = "2026-08-20"))))
        val neuesBuendel = fundsOf("a", q3)
        assertEquals(neuesBuendel, Datenstand13f.newerInvestor(neuesBuendel, selbst.copy(name = neuesBuendel.name)))
        assertEquals(neuesBuendel, Datenstand13f.newerInvestor(neuesBuendel, fundsOf("a", q2)))
        assertEquals(buendel, Datenstand13f.newerInvestor(buendel, null))
    }

    @Test fun listAndCleanup() {
        val q2 = quarterOf("2026-06-30", "2026-08-10", positionOrValue("111111111", 10.0, 1.0))
        val q3 = quarterOf("2026-09-30", "2026-11-10", positionOrValue("111111111", 20.0, 2.0))
        val buendel = listOf(fundsOf("a", q2), fundsOf("b", q3))
        val selbst = mapOf("a" to fundsOf("a", q3), "b" to fundsOf("b", q3), "c" to fundsOf("c", q3))
        val liste = Datenstand13f.joinTogether(buendel, selbst)
        assertEquals(listOf("2026-09-30", "2026-09-30"), liste.map { it.aktuell?.stichtag })
        // b is already that new in the bundle, c is not in the bundle: both are dropped
        assertEquals(setOf("a"), Datenstand13f.tidyUp(buendel, selbst).keys)
    }

    // ---------------------------------------------------------------- no SEC fetch without contact

    @Test fun noContactNoUserAgent() {
        assertNull(SecInsider.identifierOf(""))
        assertNull(SecInsider.identifierOf("keine adresse"))
        assertNotNull(SecInsider.identifierOf("name@beispiel.de"))
    }

    // ---------------------------------------------------------------- staggering and daily limit

    @Test fun staggeringFollowedAndOpenedFirst() {
        val faellig = LocalDate.parse("2026-09-30")
        val heute = LocalDate.parse("2026-11-18")
        val liste = listOf(
            Datenstand13f.Fonds("neu", "2026-09-30"), Datenstand13f.Fonds("alt", "2026-03-31"), Datenstand13f.Fonds("mitte", "2026-06-30"),
            Datenstand13f.Fonds("folge", "2026-06-30"), Datenstand13f.Fonds("offen", "2026-06-30"), Datenstand13f.Fonds("scion", "2025-09-30"),
        )
        val p = Datenstand13f.planOf(liste, setOf("folge"), "offen", emptyMap(), heute, faellig)
        assertEquals(listOf("offen", "folge"), p.sofort)
        // the rest in the background, oldest status first; current and protected investors not at all
        assertEquals(listOf("alt", "mitte"), p.spaeter)
    }

    @Test fun dailyLimitPerInvestor() {
        val faellig = LocalDate.parse("2026-09-30")
        val heute = LocalDate.parse("2026-11-18")
        val liste = listOf(Datenstand13f.Fonds("a", "2026-06-30"), Datenstand13f.Fonds("b", "2026-06-30"), Datenstand13f.Fonds("c", "2026-06-30"))
        val geprueft = mapOf("a" to "2026-11-18", "b" to "2026-11-16", "c" to "2026-11-15")
        // already asked today: never again; followed: from the next day; otherwise only after three days
        val p = Datenstand13f.planOf(liste, setOf("b"), null, geprueft, heute, faellig)
        assertEquals(listOf("b"), p.sofort)
        assertEquals(listOf("c"), p.spaeter)
        val p2 = Datenstand13f.planOf(liste, emptySet(), null, geprueft, heute, faellig)
        assertEquals(listOf("c"), p2.alle)
        // "check now" button: the waiting time of the non-followed is dropped, the daily limit stays
        val p3 = Datenstand13f.planOf(liste, emptySet(), null, geprueft, heute, faellig, erzwingen = true)
        assertEquals(listOf("b", "c"), p3.alle)
        // twice on the same day: never
        val p4 = Datenstand13f.planOf(liste, emptySet(), "a", geprueft, heute, faellig, erzwingen = true)
        assertFalse("a" in p4.alle)
    }

    @Test fun atMostTwoFetchesPerSecond() {
        val takt = Datenstand13f.Takt()
        val waits = (1..5).map { takt.nextOne(1_000L) }
        assertEquals(listOf(0L, 500L, 1000L, 1500L, 2000L), waits)
        // whoever comes later waits only the remainder
        assertEquals(0L, takt.nextOne(10_000L))
        assertEquals(250L, takt.nextOne(10_250L))
    }

    @Test fun cacheFileRoundTrip() {
        val m = Datenstand13f.Merk(123L, mapOf("a" to "2026-11-18", "b" to "2026-11-17"))
        assertEquals(m, Datenstand13f.parseNotes(Datenstand13f.notesText(m)))
        assertEquals(Datenstand13f.Merk(0L, emptyMap()), Datenstand13f.parseNotes(null))
        assertEquals(Datenstand13f.Merk(0L, emptyMap()), Datenstand13f.parseNotes("muell\nohne gleich\n"))
    }

    // ---------------------------------------------------------------- fetch from the SEC with simulated responses

    private val kennungstest = "0000123456"

    private fun submissionsStub(vararg m: Triple<String, String, String>): String {
        fun l(f: (Triple<String, String, String>) -> String) = m.joinToString(",") { "\"" + f(it) + "\"" }
        return "{\"name\":\"EXAMPLE FUND LP\",\"filings\":{\"recent\":{\"form\":[${m.joinToString(",") { "\"13F-HR\"" }}]," +
            "\"accessionNumber\":[${l { it.first }}],\"reportDate\":[${l { it.second }}],\"filingDate\":[${l { it.third }}]}}}"
    }

    private class Netz(val antworten: MutableMap<String, Pair<Int, String?>>) {
        val urls = ArrayList<String>()
        val wartezeiten = ArrayList<Long>()
        suspend fun fetchOrGet(url: String, @Suppress("UNUSED_PARAMETER") max: Int): Daten.Abruf {
            urls += url
            val a = antworten[url] ?: return Daten.Abruf(404, null)
            return Daten.Abruf(a.first, a.second)
        }
    }

    private fun mockNetwork(vararg meldungen: Triple<String, String, String>, xml: String = res("probe_infotable.xml")): Netz {
        val n = Netz(mutableMapOf())
        n.antworten[Investoren.secUrl(kennungstest)] = 200 to submissionsStub(*meldungen)
        for (m in meldungen) {
            n.antworten[SecInsider.filingDirectoryUrl(kennungstest, m.first)] = 200 to "{\"directory\":{\"item\":[{\"name\":\"primary_doc.xml\"},{\"name\":\"infotable.xml\"}]}}"
            n.antworten[SecInsider.filingArchiveUrl(kennungstest, m.first, "infotable.xml")] = 200 to xml
        }
        return n
    }

    private fun maintenance(n: Netz) = Pflege13f(
        holen = n::fetchOrGet, kuerzel = { mapOf("111111111" to "EXA", "222222222" to "BSI")[it] },
        warten = { n.wartezeiten += it }, jetzt = { 5_000L },
    )

    private val q3 = Triple("0000123456-26-000003", "2026-09-30", "2026-11-10")
    private val q2 = Triple("0000123456-26-000002", "2026-06-30", "2026-08-10")

    @Test fun maintenanceFetchesOnlyWhatIsNewer() = runBlocking {
        val bisher = fundsOf("a", quarterOf("2026-06-30", "2026-08-10", positionOrValue("111111111", 5_800_000.0, 58_000.0)), quarterOf("2026-03-31", "2026-05-10", positionOrValue("111111111", 1.0, 1.0)))
            .copy(cik = kennungstest)
        val n = mockNetwork(q3, q2)
        val r = maintenance(n).refreshIt(bisher)
        assertTrue(r is Pflege13f.Ergebnis.Neu)
        val neu = (r as Pflege13f.Ergebnis.Neu).investor
        // two quarters: the new one and the newest so far; texts and identifiers stay
        assertEquals(listOf("2026-09-30", "2026-06-30"), neu.quartale.map { it.stichtag })
        assertEquals("Name a", neu.name)
        assertEquals(9_400_000.0, neu.aktuell!!.summe, 0.0)
        assertEquals(3, n.urls.size)
        // pace: at most two fetches per second
        assertEquals(listOf(500L, 1000L), n.wartezeiten)
        // nothing newer: one fetch, status stays
        val n2 = mockNetwork(q2)
        val r2 = maintenance(n2).refreshIt(bisher)
        assertTrue(r2 is Pflege13f.Ergebnis.Aktuell)
        assertEquals(1, n2.urls.size)
    }

    @Test fun protectedInvestorStays() = runBlocking {
        val n = mockNetwork(q3, q2)
        val scion = fundsOf("scion", quarterOf("2025-09-30", "2025-11-10", positionOrValue("111111111", 1.0, 1.0))).copy(cik = kennungstest)
        assertTrue(maintenance(n).refreshIt(scion) is Pflege13f.Ergebnis.Aktuell)
        assertEquals(0, n.urls.size)
    }

    @Test fun lockAndNoNetworkAbort() = runBlocking {
        val bisher = fundsOf("a", quarterOf("2026-06-30", "2026-08-10", positionOrValue("111111111", 1.0, 1.0))).copy(cik = kennungstest)
        val n429 = Netz(mutableMapOf(Investoren.secUrl(kennungstest) to (429 to null)))
        val r = maintenance(n429).refreshIt(bisher)
        assertEquals(Pflege13f.Lage.GESPERRT, (r as Pflege13f.Ergebnis.Misslungen).lage)
        val n403 = Netz(mutableMapOf(Investoren.secUrl(kennungstest) to (403 to null)))
        assertEquals(Pflege13f.Lage.GESPERRT, ((maintenance(n403).refreshIt(bisher)) as Pflege13f.Ergebnis.Misslungen).lage)
        val n0 = Netz(mutableMapOf(Investoren.secUrl(kennungstest) to (0 to null)))
        assertEquals(Pflege13f.Lage.KEIN_NETZ, ((maintenance(n0).refreshIt(bisher)) as Pflege13f.Ergebnis.Misslungen).lage)
        // it stays at one fetch: nothing is repeated or bypassed
        assertEquals(1, n429.urls.size)
        assertEquals(1, n0.urls.size)
    }

    @Test fun searchAndMaintenanceYieldSameFigures() = runBlocking {
        // path 1: search (new) reads both filings
        val suche = maintenance(mockNetwork(q3, q2)).createNew(kennungstest, "Vorgabe")!!
        // path 2: first only Q2 (like a bundled status), then upkeep with the new filing
        val nurQ2 = maintenance(mockNetwork(q2)).createNew(kennungstest, "Vorgabe")!!
        val pflegeErgebnis = maintenance(mockNetwork(q3, q2)).refreshIt(nurQ2) as Pflege13f.Ergebnis.Neu
        assertEquals(suche.quartale, pflegeErgebnis.investor.quartale)
        assertEquals(suche.cik, pflegeErgebnis.investor.cik)
    }

    // ---------------------------------------------------------------- same figures as the script

    @Test fun sampleFilingGivesSameFiguresAsScript() {
        val faelle = Json.parseToJsonElement(res("probe_faelle.json")).jsonObject
        val karte = faelle["kuerzel"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        val erwartet = Json.parseToJsonElement(res("probe_erwartet.json")) as JsonArray
        val json = Json { ignoreUnknownKeys = true }
        val faelleListe = faelle["faelle"]!!.jsonArray
        assertEquals(faelleListe.size, erwartet.size)
        for ((i, f) in faelleListe.withIndex()) {
            val o = f.jsonObject
            val referenz = json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Investoren.Position.serializer()), o["referenz"].toString())
            val stichtag = o["stichtag"]!!.jsonPrimitive.content
            val voll = Edgar13f.tableOf(res(o["xml"]!!.jsonPrimitive.content), stichtag, { karte[it] }, referenz)
            val q = Edgar13f.cappedQuarter(stichtag, o["eingang"]!!.jsonPrimitive.content, voll, o["grenze"]!!.jsonPrimitive.content.toInt())
            val soll = json.decodeFromString(Investoren.Quartal.serializer(), erwartet[i].jsonObject["quartal"].toString())
            assertEquals(o["name"]!!.jsonPrimitive.content, erwartet[i].jsonObject["name"]!!.jsonPrimitive.content)
            assertEquals("Fall " + o["name"], soll, q)
        }
    }

    @Test fun capPerInvestor() {
        assertEquals(50, Edgar13f.positionCap("dalio"))
        assertEquals(300, Edgar13f.positionCap("buffett"))
        assertEquals(300, Edgar13f.positionCap("x12345"))
    }

    // ---------------------------------------------------------------- groups

    @Test fun backgroundRunsWaitAfterStartup() {
        // price and chart have priority at startup
        assertTrue(Datenstand.START_VERZOEGERUNG_MS >= 10_000L)
    }

    @Test fun newerStateOverridesBundleOnlyIfNewer() {
        val dateien = listOf(
            Datenstand.Datei("copytrading/investoren.json", "2026-11-18", true), Datenstand.Datei("copytrading/gesamt13f.json", "2026-11-10", false),
            Datenstand.Datei("katalog.json", "2026-10-01", false), Datenstand.Datei("globus/laenderdaten.json", "2026-09-01", false),
        )
        val z = Datenstand.linesFor(dateien).associateBy { it.gruppe }
        assertEquals("2026-11-18", z.getValue(Datenstand.Gruppe.INVESTOREN).stand)
        assertEquals(Datenstand.Herkunft.AKTUALISIERT, z.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        assertEquals(Datenstand.Herkunft.MITGELIEFERT, z.getValue(Datenstand.Gruppe.KATALOG).herkunft)
        assertEquals(2, z.getValue(Datenstand.Gruppe.INVESTOREN).dateien)
        // fetched by ourselves but older than the bundle: the bundle applies
        val aelter = Datenstand.linesFor(dateien, mapOf(Datenstand.Gruppe.INVESTOREN to "2026-11-12")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.AKTUALISIERT, aelter.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        // fetched by ourselves and newer: own
        val juenger = Datenstand.linesFor(dateien, mapOf(Datenstand.Gruppe.INVESTOREN to "2026-11-20")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.SELBST, juenger.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        assertEquals("2026-11-20", juenger.getValue(Datenstand.Gruppe.INVESTOREN).stand)
        // insiders without a file in the bundle: bundled baseline as addition, self-fetched only if newer
        val ins = Datenstand.linesFor(dateien, mapOf(Datenstand.Gruppe.INSIDER to "2026-11-20"), mapOf(Datenstand.Gruppe.INSIDER to "2026-11-17")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.SELBST, ins.getValue(Datenstand.Gruppe.INSIDER).herkunft)
        val ins2 = Datenstand.linesFor(dateien, emptyMap(), mapOf(Datenstand.Gruppe.INSIDER to "2026-11-17")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.MITGELIEFERT, ins2.getValue(Datenstand.Gruppe.INSIDER).herkunft)
        assertEquals("2026-11-17", ins2.getValue(Datenstand.Gruppe.INSIDER).stand)
    }

    @Test fun everyMaintainedFileHasAGroup() {
        val wurzel = listOf(File("src/main/assets"), File("../app/src/main/assets")).first { it.exists() }
        val m = Json.parseToJsonElement(File(wurzel, "daten/manifest.json").readText()).jsonObject["dateien"]!!.jsonObject.keys
        assertTrue(m.size > 40)
        for (name in m) assertTrue("Gruppe fehlt: $name", Datenstand.groupFor(name) != Datenstand.Gruppe.WEITERE)
    }

    // ---------------------------------------------------------------- insiders in the background

    @Test fun insiderStocksOnlyThoseNotReadToday() {
        val kandidaten = listOf("aapl", "MSFT", "AAPL", " nvda ", "", "TSLA")
        val stand = mapOf("MSFT" to "2026-11-18", "TSLA" to "2026-11-10")
        assertEquals(listOf("AAPL", "NVDA", "TSLA"), Datenstand.insiderStocks(kandidaten, stand, "2026-11-18"))
        assertEquals(listOf("AAPL"), Datenstand.insiderStocks(kandidaten, stand, "2026-11-18", hoechstens = 1))
    }

    // ---------------------------------------------------------------- Texts

    @Test fun textsInBothLanguages() {
        assertEquals(DatenstandTexte.keyOf(true), DatenstandTexte.keyOf(false))
        for (de in listOf(true, false)) for (k in DatenstandTexte.keyOf(de)) {
            val t = DatenstandTexte.text(de, k, "a", "b", "c")
            assertTrue("leer: $k", t.isNotBlank())
            assertFalse("Gedankenstrich: $k", t.contains('—') || t.contains('–'))
        }
        for (g in Datenstand.Gruppe.values()) assertTrue(DatenstandTexte.keyOf(true).contains("g." + g.schluessel))
        for (h in Datenstand.Herkunft.values()) assertTrue(DatenstandTexte.keyOf(true).contains("h." + h.name))
    }
}
