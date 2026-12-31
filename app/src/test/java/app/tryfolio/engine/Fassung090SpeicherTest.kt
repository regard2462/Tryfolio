package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, seventh round: regex without memory peak on large texts. Kotlin's findAll and replace with transformation create one
// Matcher per match, and on Android every Matcher copies the whole text. The places with large texts use findAllSparingly and
// replaceSparingly (one Matcher from REGEX_GROSSER_TEXT characters on). Every test runs the same input the old way (limit infinite,
// i.e. Regex.findAll) and the new way (limit zero, i.e. always one Matcher) and compares. All texts and numbers are made up.
class Fassung090SpeicherTest {
    private fun <T> bothRegex(f: () -> T): Pair<T, T> {
        val vorher = regexGrosserText
        try {
            regexGrosserText = Int.MAX_VALUE
            val alt = f()
            regexGrosserText = 0
            val neu = f()
            return alt to neu
        } finally {
            regexGrosserText = vorher
        }
    }

    private fun <T> isSameAs(f: () -> T): T {
        val (alt, neu) = bothRegex(f)
        assertEquals(alt, neu)
        return neu
    }

    private fun largeForm(): String {
        val b = StringBuilder()
        var i = 0
        while (b.length < 120_000) {
            b.append("<tr class=\"r$i\"><td>Zelle $i</td><td>").append(i * 7 % 13).append(",5 %</td></tr>\n")
            b.append("Text mit Ümläuten und 1.234,56 EUR, 2 103,60 EUR, 1,234.56 USD; Datum 3.4.2026 und 12 0 obj \n")
            if (i % 5 == 0) b.append("\n\n")
            i++
        }
        return b.toString()
    }

    private fun matchFor(m: MatchResult) = listOf(m.value, m.range, m.groupValues, m.groups.map { it?.value to it?.range })

    // ---------------------------------------------------------------- the helper functions themselves

    private val muster = listOf(
        Regex("<tr[^>]*>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL),
        Regex("<td>([^<]*)</td>"),
        Regex("(\\d+)\\s+(\\d+)\\s+obj\\b"),
        Regex("(\\d)|([a-z]+)"),
        Regex("a*"),
        Regex("(?<=,)\\d+"),
        Regex("EUR|usd", RegexOption.IGNORE_CASE),
        Regex("^Text.*$", RegexOption.MULTILINE),
        Regex("\\b\\d{1,2}\\.\\d{1,2}\\.\\d{4}\\b"),
        Regex(""),
    )

    @Test fun leanFindAllYieldsSameHitsAsFindAll() {
        val text = largeForm()
        assertTrue(text.length > REGEX_GROSSER_TEXT)
        for (re in muster) {
            val soll = re.findAll(text).map(::matchFor).toList()
            val ist = re.findAllSparingly(text).map(::matchFor).toList()
            assertEquals("Muster ${re.pattern}", soll, ist)
            assertTrue(re.pattern, ist.isNotEmpty())
        }
    }

    @Test fun withStartPositionRepeatedRunAndSuccessor() {
        val text = largeForm()
        val re = Regex("<td>([^<]*)</td>")
        for (start in listOf(0, 1, 500, text.length - 3, text.length)) {
            assertEquals(re.findAll(text, start).map(::matchFor).toList(), re.findAllSparingly(text, start).map(::matchFor).toList())
        }
        val folge = re.findAllSparingly(text)
        assertEquals(folge.count(), folge.count())
        assertEquals(folge.toList().size, re.findAll(text).count())
        // next() returns the successor as with findAll
        val a = re.findAll(text).first().next()!!
        val b = folge.first().next()!!
        assertEquals(matchFor(a), matchFor(b))
        // the matches stay readable even when the sequence has moved on
        val alle = folge.toList()
        assertEquals(alle.map { it.groupValues[1] }, re.findAll(text).map { it.groupValues[1] }.toList())
        // outside the text: the same error
        val fehler = runCatching { re.findAllSparingly(text, text.length + 1).toList() }.exceptionOrNull()
        assertTrue(fehler is IndexOutOfBoundsException)
        // a different character stream (StringBuilder) gives the same
        assertEquals(re.findAll(text).count(), re.findAllSparingly(StringBuilder(text)).count())
    }

    @Test fun smallTextsUseFindAll() {
        val klein = "a 1,5 EUR b 2 0 obj"
        for (re in muster) assertEquals(re.findAll(klein).map(::matchFor).toList(), re.findAllSparingly(klein).map(::matchFor).toList())
        assertEquals(40_000, REGEX_GROSSER_TEXT)
    }

    @Test fun leanReplaceEqualsReplace() {
        val text = largeForm()
        for (re in muster) {
            val soll = re.replace(text) { "<" + it.value.length + ">" }
            assertEquals(re.pattern, soll, re.replaceSparingly(text) { "<" + it.value.length + ">" })
            assertEquals(re.pattern, soll, text.replaceSparingly(re) { "<" + it.value.length + ">" })
        }
        // no match, match at the end, whole text one match
        val re = Regex("zzz")
        assertEquals(text, re.replaceSparingly(text) { "x" })
        assertEquals("xx", Regex(".+").replaceSparingly("a".repeat(50_000)) { "xx" })
        val ende = "b".repeat(50_000) + "END"
        assertEquals(Regex("END").replace(ende) { "e" }, Regex("END").replaceSparingly(ende) { "e" })
        assertEquals(Regex("b*").replace(ende) { "|" }, Regex("b*").replaceSparingly(ende) { "|" })
    }

    // ---------------------------------------------------------------- converted places: old and new way

    private val zeilenXml = (1..40).joinToString("") { i ->
        "<tr class=\"x\"><td>Wert $i</td><td>${i * 1.5}</td><td><a href=\"/f/$i.pdf\">Datei</a></td></tr>\n"
    }

    @Test fun tr1ReadsTableRowsAlike() {
        val html = "<html><body><h1>Titel</h1><p>Vorspann &amp; Text</p><table>$zeilenXml</table><div>Ende<br>Zeile</div><table><tr><td>a</td><td>b</td></tr></table></body></html>"
        val z = isSameAs { app.tryfolio.market.Tr1.linesFor(html) }
        assertTrue(z.size > 40)
    }

    @Test fun investegateReadsFilingAlike() {
        val html = "<html><body><template shadowrootmode=\"open\"><h1 id=\"main-title\">Meldung A</h1><p>Erster Absatz</p><table>$zeilenXml" +
            "<tr><td>x<table><tr><td>innen</td></tr></table>y</td><td>z</td></tr></table><p>Schluss</p></template></body></html>"
        val b = isSameAs { app.tryfolio.market.Investegate.parseDealingForm(html) }
        assertTrue(b != null)
    }

    @Test fun pdfTextReadsReceiptsAlike() {
        val ordner = listOf("src/test/resources/import/commerz", "../app/src/test/resources/import/commerz").map { File(it) }.first { it.isDirectory }
        val dateien = ordner.listFiles { f -> f.name.endsWith(".pdf") }!!.sortedBy { it.name }
        assertTrue(dateien.isNotEmpty())
        for (d in dateien) {
            val bytes = d.readBytes()
            val z = isSameAs { app.tryfolio.market.PdfText.linesFor(bytes) }
            assertTrue(d.name, z.isNotEmpty())
            isSameAs { app.tryfolio.market.PdfText.linesByPosition(bytes) }
        }
    }

    @Test fun prospectusStreamIsCompactedAlike() {
        val fuell = (1..800).joinToString("") { "<p>Fuelltext Nummer $it ohne Bedeutung.</p>\n" }
        val html = "<html><body>$fuell<p><b>PRINCIPAL SHAREHOLDERS</b></p><p>beneficial ownership before this offering</p>" +
            "<table><tr><td>Name of Beneficial Owner</td><td>Shares</td><td>Percent Before Offering</td><td>Percent After Offering</td></tr>" +
            "<tr><td>Entities affiliated with Alpha Capital(1)</td><td>4,000,000</td><td>40.0%</td><td>30.0%</td></tr></table>" +
            "<p>Lock-up agreements. Our officers and directors agreed not to sell for 180 days after the date of this prospectus.</p>$fuell</body></html>"
        val kurz = isSameAs { IpoProspekt.densify(ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)), block = 20_000, rueck = 8_000) }
        assertTrue(kurz.contains("PRINCIPAL SHAREHOLDERS"))
        isSameAs { IpoProspekt.readFrom(html).eigner }
        isSameAs { IpoProspekt.readFrom(html).sperrfristTage }
    }

    @Test fun numbersAndEntitiesInLargeTextsAlike() {
        val text = largeForm()
        val z = isSameAs { BrokerPdfFormate.germanNumbers(text) }
        assertTrue(z.contains("1.234,56 EUR"))
        isSameAs { BrokerPdfFormate.englishToGerman(text) }
        val ent = "Tom &amp; Jerry &#8364; &#x20AC; &lt;b&gt; &nbsp;Text &bogus; ".repeat(2000)
        val e = isSameAs { Investorenbriefe.entitiesOf(ent) }
        assertFalse(e.contains("&#8364;"))
        isSameAs { app.tryfolio.engine.KonfliktWiki.toPlainText("<p>$ent</p><b>fett</b>") }
        isSameAs { app.tryfolio.market.NetzWiki.toPlainText("<p>$ent</p><br/>Zeile") }
    }

    @Test fun nportPositionsAlike() {
        val pos = (1..60).joinToString("") { i ->
            "<invstOrSec><name>Firma $i AG</name><title>Firma $i AG</title><cusip>12345${1000 + i}</cusip><identifiers><isin value=\"US12345${1000 + i}8\"/></identifiers>" +
                "<balance>100.0</balance><units>NS</units><curCd>USD</curCd><valUSD>${i * 1000}.0</valUSD><pctVal>${i / 10.0}</pctVal><payoffProfile>Long</payoffProfile><assetCat>EC</assetCat></invstOrSec>\n"
        }
        val xml = "<edgarSubmission><formData><genInfo><seriesName>Test ETF</seriesName><seriesId>S000000001</seriesId><repPdDate>2026-06-30</repPdDate></genInfo>" +
            "<invstOrSecs>$pos</invstOrSecs></formData></edgarSubmission>"
        val e = isSameAs {
            app.tryfolio.engine.NportBestand.readFrom(xml)!!.let { r ->
                listOf(r.fonds, r.serie, r.stand, r.verliehen, r.positionen.map { listOf(it.name, it.isin, it.cusip, it.anteil, it.wertUsd) })
            }
        }
        assertEquals(5, e.size)
        assertEquals(60, (e[4] as List<*>).size)
    }

    @Test fun form4TradesAlike() {
        fun zeile(i: Int) = "<nonDerivativeTransaction><transactionDate><value>2026-09-${10 + i % 15}</value></transactionDate>" +
            "<transactionCoding><transactionCode>${if (i % 2 == 0) "P" else "S"}</transactionCode></transactionCoding>" +
            "<transactionAmounts><transactionShares><value>${100 * i}</value></transactionShares><transactionPricePerShare><value>${10 + i}.5</value></transactionPricePerShare></transactionAmounts>" +
            "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>${5000 + i}</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
            "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction>\n"
        val xml = "<?xml version=\"1.0\"?><ownershipDocument><issuer><issuerCik>0000000001</issuerCik><issuerName>EXAMPLE CORP</issuerName><issuerTradingSymbol>EXM</issuerTradingSymbol></issuer>" +
            "<reportingOwner><reportingOwnerId><rptOwnerName>Doe Jane</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isDirector>0</isDirector><isOfficer>1</isOfficer><officerTitle>CEO</officerTitle></reportingOwnerRelationship></reportingOwner>" +
            "<nonDerivativeTable>${(1..30).joinToString("") { zeile(it) }}</nonDerivativeTable></ownershipDocument>"
        val g = isSameAs { app.tryfolio.market.SecInsider.parseForm4(xml, "0000000001-26-000001") }
        assertTrue(g.isNotEmpty())
    }

    @Test fun annualReportWithBrandsAlike() {
        val text = (1..50).joinToString("\n") { "\u0001AuditorName\u0002KPMG LLP $it\u0003 Absatz $it des Berichts, in dem going concern nicht vorkommt." } +
            "\nReport of Independent Registered Public Accounting Firm\n/s/ KPMG LLP\nWe have served as the Company's auditor since 2004.\n"
        val b = isSameAs { app.tryfolio.market.Jahresbericht.parseAuditorChange(text) }
        assertTrue(b.toString().isNotEmpty())
    }
}
