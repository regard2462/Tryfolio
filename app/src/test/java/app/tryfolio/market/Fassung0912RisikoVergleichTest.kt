package app.tryfolio.market

import app.tryfolio.i18n.Risiko0912Texte
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.2026 (Agent H): risk factors compared with the previous year (10-K, Item 1A). Small text samples and invented fetches.
class Fassung0912RisikoVergleichTest {

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(8)
    private fun p(text: String) = "<div>$text</div>"
    private fun boldText(text: String) = "<div><span style=\"font-weight:700\">$text</span></div>"
    private fun riskOf(titel: String) = "<div><span style=\"font-weight:700\">$titel</span><span> $fuell</span></div>"

    // Report with Item 1A; mitEnde false: the text breaks off in the middle of the section (read truncated)
    private fun reportOf(risiken: List<String>, mitEnde: Boolean = true): String = buildString {
        append("<html><body>")
        append(p("Table of Contents"))
        append("<table><tr><td>Item 1.</td><td>Business</td><td>4</td></tr><tr><td>Item 1A.</td><td>Risk Factors</td><td>12</td></tr>")
        append("<tr><td>Item 1B.</td><td>Unresolved Staff Comments</td><td>20</td></tr></table>")
        append(boldText("Item 1. Business"))
        append(p(fuell))
        append(boldText("Item 1A. Risk Factors"))
        append(boldText("Risks Related to Our Business"))
        for (r in risiken) append(riskOf(r))
        if (mitEnde) {
            append(boldText("Item 1B. Unresolved Staff Comments"))
            append(p("None."))
        }
        append("</body></html>")
    }

    private val alt = listOf(
        "Export controls could limit our sales to China and other markets around the world.",
        "Our results depend on a small number of customers for most of our revenue.",
        "We rely on third parties for the supply and manufacturing of our products.",
        "Our operating results may fluctuate significantly from quarter to quarter.",
        "Cyberattacks and security incidents could disrupt our business and harm our reputation.",
        "We are subject to evolving privacy laws that could increase our costs of compliance.",
    )

    private val neu = listOf(
        // reworded
        "Export controls could significantly limit our sales to China and other markets.",
        "Our results depend on a small number of customers for most of our annual revenue.",
        "We rely on third parties for the supply and manufacturing of our products and components.",
        "Our operating results may fluctuate significantly from quarter to quarter.",
        "Cyberattacks and security incidents could disrupt our business and harm our reputation.",
        // new (replaces the data protection row)
        "Our use of artificial intelligence features exposes us to new legal and ethical risks.",
    )

    @Test fun rephrasedHeadingsCountAsEqual() {
        val v = RisikoVergleich.compareWith(neu, alt)
        assertEquals(5, v.gleich)
        assertEquals(listOf("Our use of artificial intelligence features exposes us to new legal and ethical risks."), v.neu)
        assertEquals(listOf("We are subject to evolving privacy laws that could increase our costs of compliance."), v.gestrichen)
    }

    @Test fun yearsAndFillerWordsDoNotInterfere() {
        val a = RisikoVergleich.wordList("We may be subject to tariffs in 2025.")
        val b = RisikoVergleich.wordList("We may be subject to tariffs in 2026.")
        assertEquals(a, b)
        assertTrue(RisikoVergleich.isSimilar(a, b) >= 1.0)
    }

    @Test fun differentRisksAreNotMatched() {
        val v = RisikoVergleich.compareWith(listOf("Natural disasters could damage our manufacturing facilities in Taiwan."), listOf("Changes in tax law could raise our effective tax rate significantly."))
        assertEquals(0, v.gleich)
        assertEquals(1, v.neu.size)
        assertEquals(1, v.gestrichen.size)
    }

    @Test fun everyHeadingIsMatchedOnlyOnce() {
        val v = RisikoVergleich.compareWith(
            listOf("Our supply chain could be disrupted by shortages of components.", "Our supply chain could be disrupted by shortages of components and labor."),
            listOf("Our supply chain could be disrupted by shortages of components."),
        )
        assertEquals(1, v.gleich)
        assertEquals(1, v.neu.size)
        assertTrue(v.gestrichen.isEmpty())
    }

    @Test fun riskListReadsHeadingsAndDetectsSectionEnd() {
        val voll = BerichtText.riskList(reportOf(alt))
        assertNotNull(voll)
        assertEquals(alt, voll!!.ueberschriften)
        assertTrue(voll.vollstaendig)
        // Without the following heading (Item 1B) the section is truncated
        val gekappt = BerichtText.riskList(reportOf(alt, mitEnde = false))
        assertNotNull(gekappt)
        assertFalse(gekappt!!.vollstaendig)
        assertNull(BerichtText.riskList("<html><body><div>Nothing here</div></body></html>"))
    }

    private fun listOfItems(l: List<String>, voll: Boolean = true) = BerichtText.Risikoliste(l, voll)

    @Test fun evaluationReportsNewAndRemoved() {
        val e = RisikoVergleich.evaluate(listOfItems(neu), listOfItems(alt), "2026-02-14", "2025-02-13", "0001-26-000001", 5L)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(1, e.neu.size)
        assertEquals(1, e.gestrichen.size)
        assertEquals(5, e.gleich)
        assertEquals("2026-02-14", e.eingangNeu)
        assertEquals("2025-02-13", e.eingangAlt)
    }

    @Test fun noComparisonWithoutSolidBasis() {
        fun kindFor(n: BerichtText.Risikoliste?, a: BerichtText.Risikoliste?) = RisikoVergleich.evaluate(n, a, "2026-02-14", "2025-02-13", "x", 0L).art
        // Section truncated: otherwise risks that only lie beyond the cut would show as removed
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(listOfItems(neu, voll = false), listOfItems(alt)))
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(listOfItems(neu), listOfItems(alt, voll = false)))
        // Too few headings (the company no longer sets them in bold)
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(listOfItems(neu.take(2)), listOfItems(alt)))
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(null, listOfItems(alt)))
        // Hardly any overlap (new structure): nothing is reported as new or removed
        val ganzAnders = (1..6).map { "Entirely different heading number $it about ${listOf("oil", "gas", "wind", "solar", "coal", "hydro")[it - 1]} exposure of the group." }
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(listOfItems(ganzAnders), listOfItems(alt)))
        // Count differs by more than a factor of two and a half
        val viele = alt + (1..20).map { "Another distinct risk statement number $it regarding ${listOf("fx", "rates", "labor", "fraud", "fire", "flood", "war", "audit", "debt", "ip", "tax", "law", "cost", "chips", "ships", "trucks", "rail", "air", "sea", "land")[it - 1]} matters." }
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, kindFor(listOfItems(viele), listOfItems(alt)))
    }

    private fun submissionsStub(vararg e: Triple<String, String, String>, dateien: List<String> = emptyList()): String {
        fun arr(f: (Triple<String, String, String>) -> String) = e.joinToString(",") { "\"${f(it)}\"" }
        return """{"filings":{"recent":{"form":[${arr { it.first }}],"accessionNumber":[${arr { it.second }}],"filingDate":[${arr { it.third }}],"primaryDocument":[${arr { "d-" + it.second + ".htm" }}]},
            "files":[${dateien.joinToString(",") { "{\"name\":\"$it\"}" }}]}}"""
    }

    @Test fun reportsOnlyTheTenKWithoutAmendments() {
        val l = RisikoVergleich.parseReports(submissionsStub(Triple("10-Q", "q1", "2026-05-01"), Triple("10-K/A", "a1", "2026-03-01"), Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13")))
        assertEquals(listOf("k26", "k25"), l.map { it.acc })
        assertEquals("d-k26.htm", l[0].datei)
    }

    @Test fun previousYearMustBeAboutOneYearBack() {
        val l = RisikoVergleich.parseReports(submissionsStub(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13"), Triple("10-K", "k23", "2023-02-10")))
        assertEquals("k25", RisikoVergleich.previousYear(l[0], l)?.acc)
        // One year is missing: the next older report is three years old and does not count as previous year
        val luecke = RisikoVergleich.parseReports(submissionsStub(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k23", "2023-02-10")))
        assertNull(RisikoVergleich.previousYear(luecke[0], luecke))
    }

    @Test fun olderFilesAndColumnsWithoutWrapper() {
        val s = submissionsStub(Triple("10-K", "k26", "2026-02-14"), dateien = listOf("CIK0000000001-submissions-001.json", "../../etc/passwd"))
        assertEquals(listOf("CIK0000000001-submissions-001.json"), RisikoVergleich.olderFilingFiles(s))
        val alteDatei = """{"form":["10-K","8-K"],"accessionNumber":["k25","e1"],"filingDate":["2025-02-13","2025-01-01"],"primaryDocument":["a.htm","b.htm"]}"""
        assertEquals(listOf("k25"), RisikoVergleich.parseOlderReports(alteDatei).map { it.acc })
    }

    // ------------------------------------------------------------ Fetch with invented network

    private class Speicher : FirmenSpeicher {
        val d = HashMap<String, String>()
        override fun readFrom(name: String) = d[name]
        override fun writeOut(name: String, text: String) { d[name] = text }
    }

    private class Netz(val antworten: Map<String, String?>) : RisikoAbruf {
        val aufrufe = ArrayList<String>()
        override suspend fun sec(url: String): String? { aufrufe += url; return antworten[url] }
        override suspend fun reportOf(url: String): String? { aufrufe += url; return antworten[url] }
    }

    private val cik = "0000000042"
    private val subsUrl = SecBericht.submissionsUrl(cik)
    private fun url(acc: String) = SecBericht.filingArchiveUrl(cik, acc, "d-$acc.htm")
    private val zweiBerichte = submissionsStub(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13"))

    private fun fetchRun(netz: Netz, sp: Speicher = Speicher(), uhr: () -> Long = { 1_000L }) = RisikoVergleichAbruf(netz, sp, uhr) { }

    @Test fun fetchComparesAndRemembersState() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to reportOf(neu), url("k25") to reportOf(alt)))
        val sp = Speicher()
        val a = fetchRun(netz, sp)
        assertNull(a.storedValue("ACME"))
        val e = a.loadFrom("ACME", cik, true)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(1, e.neu.size)
        assertEquals(3, netz.aufrufe.size)
        // Within a week no further fetch, not even after a restart (from the file)
        a.loadFrom("ACME", cik, true)
        val b = fetchRun(netz, sp)
        assertEquals(1, b.storedValue("ACME")!!.neu.size)
        b.loadFrom("ACME", cik, true)
        assertEquals(3, netz.aufrufe.size)
    }

    @Test fun afterAWeekOnlyListingRereadIfReportUnchanged() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to reportOf(neu), url("k25") to reportOf(alt)))
        val sp = Speicher()
        var t = 1_000L
        val a = fetchRun(netz, sp) { t }
        a.loadFrom("ACME", cik, true)
        t += RisikoVergleichAbruf.WOCHE_MS + 1
        val e = a.loadFrom("ACME", cik, true)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(4, netz.aufrufe.size)
        assertEquals(subsUrl, netz.aufrufe.last())
        assertEquals(t, e.abgerufen)
    }

    @Test fun networkErrorIsNotSaved() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to reportOf(neu)))
        val sp = Speicher()
        val a = fetchRun(netz, sp)
        assertEquals(RisikoVergleich.Status.FEHLER, a.loadFrom("ACME", cik, true).art)
        assertNull(a.storedValue("ACME"))
        assertTrue(sp.d.isEmpty())
        // If the SEC does not answer (403, 429), there is no state either
        assertEquals(RisikoVergleich.Status.FEHLER, fetchRun(Netz(emptyMap())).loadFrom("ACME", cik, true).art)
    }

    @Test fun noFetchWithoutContactNoComparisonWithoutPreviousYear() = runBlocking {
        val netz = Netz(emptyMap())
        assertEquals(RisikoVergleich.Status.OHNE_KONTAKT, fetchRun(netz).loadFrom("ACME", cik, false).art)
        assertTrue(netz.aufrufe.isEmpty())
        val einer = Netz(mapOf(subsUrl to submissionsStub(Triple("10-K", "k26", "2026-02-14"))))
        assertEquals(RisikoVergleich.Status.KEIN_VORJAHR, fetchRun(einer).loadFrom("ACME", cik, true).art)
        val keiner = Netz(mapOf(subsUrl to submissionsStub(Triple("20-F", "f1", "2026-02-14"))))
        assertEquals(RisikoVergleich.Status.KEIN_10K, fetchRun(keiner).loadFrom("ACME", cik, true).art)
    }

    @Test fun previousYearFromFileWithOlderFilings() = runBlocking {
        val mitDatei = submissionsStub(Triple("10-K", "k26", "2026-02-14"), dateien = listOf("CIK0000000042-submissions-001.json"))
        val alteDatei = """{"form":["10-K"],"accessionNumber":["k25"],"filingDate":["2025-02-13"],"primaryDocument":["d-k25.htm"]}"""
        val netz = Netz(mapOf(subsUrl to mitDatei, "https://data.sec.gov/submissions/CIK0000000042-submissions-001.json" to alteDatei, url("k26") to reportOf(neu), url("k25") to reportOf(alt)))
        assertEquals(RisikoVergleich.Status.OK, fetchRun(netz).loadFrom("ACME", cik, true).art)
    }

    @Test fun textsAreEqualInBothLanguages() {
        assertEquals(Risiko0912Texte.keyOf(true), Risiko0912Texte.keyOf(false))
        assertEquals("1 neu, 2 gestrichen", Risiko0912Texte.text(true, "rv.zahl", "1", "2"))
        assertEquals("1 new, 2 removed", Risiko0912Texte.text(false, "rv.zahl", "1", "2"))
    }
}
