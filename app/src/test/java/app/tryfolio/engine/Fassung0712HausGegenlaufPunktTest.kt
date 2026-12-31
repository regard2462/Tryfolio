package app.tryfolio.engine

import app.tryfolio.engine.HausGegenlauf.Quelle
import app.tryfolio.i18n.Gegenlauf0712Texte
import app.tryfolio.market.Daten
import app.tryfolio.market.Haus13f
import app.tryfolio.ui.bullBearPointText
import java.io.ByteArrayInputStream
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Scale, texts, reading the holdings table and fetch with storage for the reconciliation of house against own holdings.
class Fassung0712HausGegenlaufPunktTest {

    private fun ms(s: String) = LocalDate.parse(s).toEpochDay() * 86_400_000L
    private val jetzt = ms("2026-12-08")

    private fun caseOf(kauft: Boolean, haus: String = "Goldman Sachs", prozent: Double? = -38.0, stichtag: String = "2026-09-30") =
        HausGegenlauf.Fall(haus, kauft, if (kauft) "Buy" else "Sell", ms("2026-08-12"), stichtag, prozent, if (kauft) -2e9 else 2e9, Quelle.EDGAR)

    // ---- Scale

    @Test
    fun balanceGetsOnePointPerSideWithModerateWeight() {
        val f = BullBear.Fakten(hausGegenlauf = listOf(caseOf(true), caseOf(true, "Barclays"), caseOf(false, "UBS")))
        val punkte = BullBear.evaluate(f, emptyList(), jetzt)
        val bear = punkte.single { it.kennzahl == BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN }
        val bull = punkte.single { it.kennzahl == BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN }
        assertEquals(BullBear.Seite.BEAR, bear.seite)
        assertEquals(BullBear.Seite.BULL, bull.seite)
        assertEquals(2, bear.faelle.size)
        assertEquals(1.0, bear.gewicht, 1e-9)
        assertEquals(0.75, bull.gewicht, 1e-9)
    }

    @Test
    fun noPointWithoutFinding() {
        val punkte = BullBear.evaluate(BullBear.Fakten(), emptyList(), jetzt)
        assertTrue(punkte.none { it.kennzahl == BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN || it.kennzahl == BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN })
    }

    @Test
    fun oneFirmShiftsBalanceOnlySlightly() {
        val basis = listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM), BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.SCHULDEN))
        val ohne = BullBear.balanceScale(basis)!!
        val mit = BullBear.balanceScale(basis + BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN, faktor = HausGegenlauf.factorOf(1), faelle = listOf(caseOf(true))))!!
        assertTrue(mit.wert < ohne.wert)
        assertTrue(ohne.wert - mit.wert < 25)
    }

    // ---- Texts

    @Test
    fun textsEqualInBothLanguages() {
        assertEquals(Gegenlauf0712Texte.keyOf(true), Gegenlauf0712Texte.keyOf(false))
        for (k in Gegenlauf0712Texte.keyOf(true)) {
            assertTrue(k, Gegenlauf0712Texte.text(true, k, "a", "b", "c", "d").isNotBlank())
            assertTrue(k, Gegenlauf0712Texte.text(false, k, "a", "b", "c", "d").isNotBlank())
        }
    }

    @Test
    fun explanationNamesLimitOfStatement() {
        for (de in listOf(true, false)) for (k in listOf("HAUS_GEGENLAUF_KAUFEN", "HAUS_GEGENLAUF_VERKAUFEN")) {
            val t = Gegenlauf0712Texte.reasonText(de, k)
            assertTrue(t, t.contains("13F"))
            assertTrue(t, if (de) t.contains("Kundendepots") && t.contains("Market-Making") && t.contains("Research ist davon getrennt") else t.contains("client accounts") && t.contains("market making") && t.contains("Research is kept apart"))
        }
        assertEquals("", Gegenlauf0712Texte.reasonText(true, "WACHSTUM"))
    }

    @Test
    fun pointTextNamesFirmDateQuarterAndChange() {
        val pt = BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN, faelle = listOf(caseOf(true), caseOf(true, "Barclays")))
        val de = bullBearPointText(pt, "USD", app.tryfolio.i18n.De) { "$it" }
        assertTrue(de, de.startsWith("Goldman Sachs empfiehlt Kaufen ("))
        assertTrue(de, de.contains("Q3 2026") && de.contains("38") && de.contains("verringert") && de.endsWith("(und ein weiteres Haus)"))
        val en = bullBearPointText(pt, "USD", app.tryfolio.i18n.En) { "$it" }
        assertTrue(en, en.startsWith("Goldman Sachs recommends buying (") && en.contains("Q3 2026") && en.contains("38"))
        val aus = BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN, faelle = listOf(caseOf(true, prozent = -100.0)))
        val ausText = bullBearPointText(aus, "USD", app.tryfolio.i18n.De) { "$it" }
        assertTrue(ausText, ausText.contains("ganz abgegeben") || ausText.contains("alles verkauft"))
        val neu = BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN, faelle = listOf(caseOf(false, prozent = null)))
        val t = bullBearPointText(neu, "USD", app.tryfolio.i18n.De) { "$it" }
        assertTrue(t, t.contains("empfiehlt Verkaufen") && t.contains("aufgebaut"))
    }

    // ---- Quarters to changes

    @Test
    fun changesOnlyFromConsecutiveQuarters() {
        val q = listOf(
            HausGegenlauf.QuartalSumme("2026-03-31", 13_000, 100.0), HausGegenlauf.QuartalSumme("2026-06-30", 13_500, 60.0),
            HausGegenlauf.QuartalSumme("2026-12-31", 13_500, 10.0),
        )
        val a = HausGegenlauf.changesOf(q) { 50.0 }
        // Q2 against Q1 yes, December has no previous quarter (September is missing)
        assertEquals(listOf("2026-06-30"), a.map { it.stichtag })
        assertEquals(-40.0, a[0].prozent!!, 1e-9)
        assertEquals(Quelle.EDGAR, a[0].quelle)
    }

    @Test
    fun incompleteFilingOfAdjacentQuarterIsUnusable() {
        // JPMorgan: 378 rows in one, 34 064 in the other quarter
        val q = listOf(HausGegenlauf.QuartalSumme("2026-03-31", 378, 0.0), HausGegenlauf.QuartalSumme("2026-06-30", 34_064, 228e6))
        assertTrue(HausGegenlauf.changesOf(q) { 280.0 }.isEmpty())
    }

    @Test
    fun noHoldingInBothQuartersSaysNothing() {
        val q = listOf(HausGegenlauf.QuartalSumme("2026-03-31", 1000, 0.0), HausGegenlauf.QuartalSumme("2026-06-30", 1000, 0.0))
        assertTrue(HausGegenlauf.changesOf(q) { 100.0 }.isEmpty())
    }

    @Test
    fun exitIsRecordedAsMinusHundred() {
        val q = listOf(HausGegenlauf.QuartalSumme("2026-06-30", 1000, 5e6), HausGegenlauf.QuartalSumme("2026-09-30", 1000, 0.0))
        val a = HausGegenlauf.changesOf(q) { 100.0 }.single()
        assertEquals(-100.0, a.prozent!!, 1e-9)
        val u = listOf(verdictBuy("Citigroup", "2026-08-20"))
        val f = HausGegenlauf.counterMoveCases(u, listOf(HausGegenlauf.Bestand("Citigroup", listOf(a))), jetzt)
        assertTrue(f.single().ausgestiegen)
    }

    private fun verdictBuy(haus: String, tag: String) = Analystenbilanz.Urteil(haus, ms(tag), "Buy", "", "main")

    @Test
    fun holderListChangeBecomesQuarterlyChange() {
        // Yahoo: 12.5 million shares, minus 20 % compared with the previous quarter: previously 15.625 million
        val b = HausGegenlauf.caseFromHolder("Goldman Sachs Group, Inc.", ms("2026-09-30"), 12.5e6, 12.5e6 * 200.0, -20.0, Quelle.YAHOO)!!
        val a = b.aenderungen.single()
        assertEquals("2026-09-30", a.stichtag)
        assertEquals(15.625e6, a.vorher, 1e-3)
        assertEquals(200.0, a.kurs, 1e-9)
        assertNull(HausGegenlauf.caseFromHolder("X", ms("2026-09-30"), 1e6, 1e8, null, Quelle.YAHOO))
        assertNull(HausGegenlauf.caseFromHolder("X", ms("2026-09-30"), 1e6, 1e8, -100.0, Quelle.YAHOO))
        assertNull(HausGegenlauf.caseFromHolder("X", ms("2026-09-30"), 0.0, 1e8, -30.0, Quelle.YAHOO))
        // Yahoo reporting date on the day of the filing instead of the quarter end: applies to the quarter it lies in
        assertEquals("2026-09-30", HausGegenlauf.caseFromHolder("X", ms("2026-09-29"), 1e6, 1e8, -30.0, Quelle.YAHOO)!!.aenderungen.single().stichtag)
    }

    @Test
    fun yahooChangeOnlyForLastQuarter() {
        // The rating from July belongs to Q3 and Q4. The Yahoo change for Q3 counts, for Q4 (not yet reported) there is none.
        val u = listOf(verdictBuy("Morgan Stanley", "2026-07-12"))
        val q3 = HausGegenlauf.caseFromHolder("Morgan Stanley", ms("2026-09-30"), 8e6, 8e6 * 150.0, -30.0, Quelle.YAHOO)!!
        assertEquals(1, HausGegenlauf.counterMoveCases(u, listOf(q3), jetzt).size)
        // Rating from November: Q4 is not yet reported, Q3 is the previous quarter of the rating and does not count
        val spaet = listOf(verdictBuy("Morgan Stanley", "2026-11-12"))
        assertTrue(HausGegenlauf.counterMoveCases(spaet, listOf(q3), jetzt).isEmpty())
    }

    // ---- Reading the holdings table

    private fun xml(vararg zeilen: String, ende: Boolean = true, praefix: String = "") =
        ("<?xml version=\"1.0\"?><${praefix}informationTable xmlns=\"http://www.sec.gov/edgar/document/thirteenf/informationtable\">" +
            zeilen.joinToString("\n") +
            (if (ende) "</${praefix}informationTable>\n" else ""))

    private fun positionOrValue(cusip: String, stueck: String, art: String = "SH", putCall: String? = null, p: String = "") =
        "<${p}infoTable><${p}nameOfIssuer><![CDATA[Apple Inc]]></${p}nameOfIssuer><${p}cusip>$cusip</${p}cusip><${p}value>1000</${p}value>" +
            "<${p}shrsOrPrnAmt><${p}sshPrnamt>$stueck</${p}sshPrnamt><${p}sshPrnamtType>$art</${p}sshPrnamtType></${p}shrsOrPrnAmt>" +
            (putCall?.let { "<${p}putCall>$it</${p}putCall>" } ?: "") + "</${p}infoTable>"

    @Test
    fun tableCountsOnlySharesOfRequestedCusip() {
        val x = xml(
            positionOrValue("037833100", "1000"), positionOrValue("037833100", "500"), positionOrValue("037833100", "700", putCall = "Call"), positionOrValue("037833100", "900", art = "PRN"),
            positionOrValue("67066G104", "40"), positionOrValue("999999999", "5"),
        )
        val t = Haus13f.readFrom(ByteArrayInputStream(x.toByteArray()), setOf("037833100", "67066G104"))
        assertEquals(6, t.zeilen)
        assertTrue(t.vollstaendig)
        assertEquals(1500.0, t.positionen["037833100"]!!, 0.0)
        assertEquals(40.0, t.positionen["67066G104"]!!, 0.0)
        assertFalse("999999999" in t.positionen)
    }

    @Test
    fun tableWithNamespacePrefixAndTruncatedEnd() {
        val mit = Haus13f.readFrom(ByteArrayInputStream(xml(positionOrValue("037833100", "10", p = "ns1:"), praefix = "ns1:").toByteArray()), setOf("037833100"))
        assertEquals(10.0, mit.positionen["037833100"]!!, 0.0)
        assertTrue(mit.vollstaendig)
        val ab = Haus13f.readFrom(ByteArrayInputStream(xml(positionOrValue("037833100", "10"), positionOrValue("037833100", "20"), ende = false).toByteArray()), setOf("037833100"))
        assertFalse(ab.vollstaendig)
        // an empty response is not complete
        assertFalse(Haus13f.readFrom(ByteArrayInputStream(ByteArray(0)), setOf("x")).vollstaendig)
    }

    @Test
    fun largeTableFileInSmallChunks() {
        val sb = StringBuilder("<informationTable>")
        repeat(20_000) { sb.append(positionOrValue(if (it % 1000 == 0) "037833100" else "00000%04d".format(it % 9999), "1")) }
        sb.append("</informationTable>")
        val t = Haus13f.readFrom(ByteArrayInputStream(sb.toString().toByteArray()), setOf("037833100"))
        assertEquals(20_000, t.zeilen)
        assertEquals(20.0, t.positionen["037833100"]!!, 0.0)
        assertTrue(t.vollstaendig)
    }

    @Test
    fun cusipsToTickersAlsoForShareClasses() {
        val z = mapOf("037833100" to "AAPL", "037833101" to "AAPL", "084670702" to "BRK-B", "67066G104" to "NVDA")
        assertEquals(setOf("037833100", "037833101"), Haus13f.cusips(z, "AAPL"))
        assertEquals(setOf("084670702"), Haus13f.cusips(z, "BRK.B"))
        assertEquals(setOf("084670702"), Haus13f.cusips(z, "BRK/B"))
        assertTrue(Haus13f.cusips(z, "SAP.DE").isEmpty())
        assertTrue(Haus13f.cusips(z, "").isEmpty())
    }

    // ---- Fetch with storage

    private class Speicher : Haus13f.Ablage {
        val m = HashMap<String, String>()
        override fun readFrom(schluessel: String) = m[schluessel]
        override fun writeOut(schluessel: String, text: String) { m[schluessel] = text }
    }

    private val subs = "{\"name\":\"GOLDMAN SACHS GROUP INC\",\"filings\":{\"recent\":{" +
        "\"form\":[\"13F-HR\",\"4\",\"13F-HR\"],\"accessionNumber\":[\"0000886982-26-000300\",\"0000886982-26-000299\",\"0000886982-26-000200\"]," +
        "\"reportDate\":[\"2026-09-30\",\"\",\"2026-06-30\"],\"filingDate\":[\"2026-11-12\",\"2026-11-01\",\"2026-08-13\"]}}}"
    private val index = "{\"directory\":{\"item\":[{\"name\":\"primary_doc.xml\",\"size\":\"900\"},{\"name\":\"infotable.xml\",\"size\":\"2000\"}]}}"

    private fun testFetcher(sp: Speicher, adressen: MutableList<String>, status: Int = 200, tabelle: (String) -> String = { xml(positionOrValue("037833100", "100")) }): Haus13f {
        val h = Haus13f(
            holen = { url, _ ->
                adressen += url
                when {
                    status != 200 -> Daten.Abruf(status, null)
                    url.contains("submissions") -> Daten.Abruf(200, subs)
                    url.endsWith("index.json") -> Daten.Abruf(200, index)
                    else -> Daten.Abruf(404, null)
                }
            },
            strom = { url, lesen -> adressen += url; lesen(ByteArrayInputStream(tabelle(url).toByteArray())) },
            ablage = sp, takt = Datenstand13f.Takt(0L), warten = {}, jetzt = { jetzt },
        )
        return h
    }

    @Test
    fun fetchReadsOnceAndStores() {
        val sp = Speicher()
        val adr = ArrayList<String>()
        val h = testFetcher(sp, adr)
        val haus = HausListe.findMatch("Goldman Sachs")!!
        val q = runBlocking { h.quartale(haus, setOf("2026-06-30", "2026-09-30"), setOf("037833100")) }!!
        assertEquals(listOf("2026-06-30", "2026-09-30"), q.map { it.stichtag })
        assertEquals(100.0, q[1].positionen["037833100"]!!, 0.0)
        assertEquals(2, h.neuGeholt)
        assertTrue(adr.any { it.contains("data.sec.gov/submissions/CIK0000886982.json") })
        assertTrue(adr.any { it.contains("/Archives/edgar/data/886982/000088698226000300/infotable.xml") })
        // second call with a new fetcher: everything from storage, no fetch
        val adr2 = ArrayList<String>()
        val h2 = testFetcher(sp, adr2)
        val q2 = runBlocking { h2.quartale(haus, setOf("2026-06-30", "2026-09-30"), setOf("037833100")) }!!
        assertEquals(2, q2.size)
        assertTrue(adr2.toString(), adr2.isEmpty())
        assertEquals(0, h2.neuGeholt)
    }

    @Test
    fun differentRequestedSetReadsAgain() {
        val sp = Speicher()
        val haus = HausListe.findMatch("Goldman Sachs")!!
        runBlocking { testFetcher(sp, ArrayList()).quartale(haus, setOf("2026-09-30"), setOf("037833100")) }
        val adr = ArrayList<String>()
        val h = testFetcher(sp, adr)
        runBlocking { h.quartale(haus, setOf("2026-09-30"), setOf("037833100", "67066G104")) }
        assertEquals(1, h.neuGeholt)
    }

    @Test
    fun atMostThatManyNewTables() {
        val sp = Speicher()
        val h = testFetcher(sp, ArrayList())
        val q = runBlocking { h.quartale(HausListe.findMatch("Goldman Sachs")!!, setOf("2026-06-30", "2026-09-30"), setOf("037833100"), maxNeu = 1) }!!
        assertEquals(1, q.size)
        assertEquals("2026-09-30", q[0].stichtag)
    }

    @Test
    fun referenceDateWithoutFilingIsMissing() {
        val h = testFetcher(Speicher(), ArrayList())
        val q = runBlocking { h.quartale(HausListe.findMatch("Goldman Sachs")!!, setOf("2026-03-31", "2026-09-30"), setOf("037833100")) }!!
        assertEquals(listOf("2026-09-30"), q.map { it.stichtag })
    }

    @Test
    fun truncatedTableIsNotStored() {
        val sp = Speicher()
        val h = testFetcher(sp, ArrayList(), tabelle = { xml(positionOrValue("037833100", "100"), ende = false) })
        val q = runBlocking { h.quartale(HausListe.findMatch("Goldman Sachs")!!, setOf("2026-09-30"), setOf("037833100")) }!!
        assertTrue(q.isEmpty())
        assertTrue(sp.m.keys.none { it.startsWith("q-") })
    }

    @Test
    fun blockEndsRunWithoutBypass() {
        val adr = ArrayList<String>()
        val h = testFetcher(Speicher(), adr, status = 403)
        val q = runBlocking { h.quartale(HausListe.findMatch("Goldman Sachs")!!, setOf("2026-09-30"), setOf("037833100")) }
        assertNull(q)
        assertEquals(Haus13f.Lage.GESPERRT, h.lage)
        // only the one fetch of the filing list, then nothing more
        assertEquals(1, adr.size)
    }

    @Test
    fun tooLargeTableIsSkipped() {
        val h = testFetcher(Speicher(), ArrayList())
        h.maxBytes = 1_000
        val q = runBlocking { h.quartale(HausListe.findMatch("Goldman Sachs")!!, setOf("2026-09-30"), setOf("037833100")) }!!
        assertTrue(q.isEmpty())
        assertNotNull(h)
    }
}
