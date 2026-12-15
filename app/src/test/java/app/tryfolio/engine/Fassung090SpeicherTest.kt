package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, siebte Runde: Regex ohne Speicherspitze bei grossen Texten. Kotlins findAll und replace mit Umformung legen je Treffer einen
// Matcher an, und auf Android kopiert jeder Matcher den ganzen Text. Die Stellen mit grossen Texten nutzen findAllSparsam und
// replaceSparsam (ein Matcher ab REGEX_GROSSER_TEXT Zeichen). Jeder Test rechnet dieselbe Eingabe mit dem alten Weg (Grenze unendlich,
// also Regex.findAll) und dem neuen Weg (Grenze null, also immer ein Matcher) und vergleicht. Alle Texte und Zahlen sind erfunden.
class Fassung090SpeicherTest {
    private fun <T> beide(f: () -> T): Pair<T, T> {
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

    private fun <T> gleich(f: () -> T): T {
        val (alt, neu) = beide(f)
        assertEquals(alt, neu)
        return neu
    }

    private fun gross(): String {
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

    private fun treffer(m: MatchResult) = listOf(m.value, m.range, m.groupValues, m.groups.map { it?.value to it?.range })

    // ---------------------------------------------------------------- die Hilfsfunktionen selbst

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

    @Test fun findAllSparsamLiefertDieselbenTrefferWieFindAll() {
        val text = gross()
        assertTrue(text.length > REGEX_GROSSER_TEXT)
        for (re in muster) {
            val soll = re.findAll(text).map(::treffer).toList()
            val ist = re.findAllSparsam(text).map(::treffer).toList()
            assertEquals("Muster ${re.pattern}", soll, ist)
            assertTrue(re.pattern, ist.isNotEmpty())
        }
    }

    @Test fun mitStartstelleUndMehrfachemDurchlaufUndNachfolger() {
        val text = gross()
        val re = Regex("<td>([^<]*)</td>")
        for (start in listOf(0, 1, 500, text.length - 3, text.length)) {
            assertEquals(re.findAll(text, start).map(::treffer).toList(), re.findAllSparsam(text, start).map(::treffer).toList())
        }
        val folge = re.findAllSparsam(text)
        assertEquals(folge.count(), folge.count())
        assertEquals(folge.toList().size, re.findAll(text).count())
        // next() liefert den Nachfolger wie bei findAll
        val a = re.findAll(text).first().next()!!
        val b = folge.first().next()!!
        assertEquals(treffer(a), treffer(b))
        // die Treffer bleiben lesbar, auch wenn die Folge schon weiter ist
        val alle = folge.toList()
        assertEquals(alle.map { it.groupValues[1] }, re.findAll(text).map { it.groupValues[1] }.toList())
        // ausserhalb des Textes: derselbe Fehler
        val fehler = runCatching { re.findAllSparsam(text, text.length + 1).toList() }.exceptionOrNull()
        assertTrue(fehler is IndexOutOfBoundsException)
        // ein anderer Textstrom (StringBuilder) liefert dasselbe
        assertEquals(re.findAll(text).count(), re.findAllSparsam(StringBuilder(text)).count())
    }

    @Test fun kleineTexteLaufenUeberFindAll() {
        val klein = "a 1,5 EUR b 2 0 obj"
        for (re in muster) assertEquals(re.findAll(klein).map(::treffer).toList(), re.findAllSparsam(klein).map(::treffer).toList())
        assertEquals(40_000, REGEX_GROSSER_TEXT)
    }

    @Test fun replaceSparsamGibtDasselbeWieReplace() {
        val text = gross()
        for (re in muster) {
            val soll = re.replace(text) { "<" + it.value.length + ">" }
            assertEquals(re.pattern, soll, re.replaceSparsam(text) { "<" + it.value.length + ">" })
            assertEquals(re.pattern, soll, text.replaceSparsam(re) { "<" + it.value.length + ">" })
        }
        // kein Treffer, Treffer am Ende, ganzer Text ein Treffer
        val re = Regex("zzz")
        assertEquals(text, re.replaceSparsam(text) { "x" })
        assertEquals("xx", Regex(".+").replaceSparsam("a".repeat(50_000)) { "xx" })
        val ende = "b".repeat(50_000) + "END"
        assertEquals(Regex("END").replace(ende) { "e" }, Regex("END").replaceSparsam(ende) { "e" })
        assertEquals(Regex("b*").replace(ende) { "|" }, Regex("b*").replaceSparsam(ende) { "|" })
    }

    // ---------------------------------------------------------------- umgestellte Stellen: alter und neuer Weg

    private val zeilenXml = (1..40).joinToString("") { i ->
        "<tr class=\"x\"><td>Wert $i</td><td>${i * 1.5}</td><td><a href=\"/f/$i.pdf\">Datei</a></td></tr>\n"
    }

    @Test fun tr1LiestTabellenZeilenGleich() {
        val html = "<html><body><h1>Titel</h1><p>Vorspann &amp; Text</p><table>$zeilenXml</table><div>Ende<br>Zeile</div><table><tr><td>a</td><td>b</td></tr></table></body></html>"
        val z = gleich { app.tryfolio.market.Tr1.zeilen(html) }
        assertTrue(z.size > 40)
    }

    @Test fun investegateLiestMeldungGleich() {
        val html = "<html><body><template shadowrootmode=\"open\"><h1 id=\"main-title\">Meldung A</h1><p>Erster Absatz</p><table>$zeilenXml" +
            "<tr><td>x<table><tr><td>innen</td></tr></table>y</td><td>z</td></tr></table><p>Schluss</p></template></body></html>"
        val b = gleich { app.tryfolio.market.Investegate.meldungLesen(html) }
        assertTrue(b != null)
    }

    @Test fun pdfTextLiestDieBelegeGleich() {
        val ordner = listOf("src/test/resources/import/commerz", "../app/src/test/resources/import/commerz").map { File(it) }.first { it.isDirectory }
        val dateien = ordner.listFiles { f -> f.name.endsWith(".pdf") }!!.sortedBy { it.name }
        assertTrue(dateien.isNotEmpty())
        for (d in dateien) {
            val bytes = d.readBytes()
            val z = gleich { app.tryfolio.market.PdfText.zeilen(bytes) }
            assertTrue(d.name, z.isNotEmpty())
            gleich { app.tryfolio.market.PdfText.zeilenNachLage(bytes) }
        }
    }

    @Test fun prospektStromWirdGleichVerdichtet() {
        val fuell = (1..800).joinToString("") { "<p>Fuelltext Nummer $it ohne Bedeutung.</p>\n" }
        val html = "<html><body>$fuell<p><b>PRINCIPAL SHAREHOLDERS</b></p><p>beneficial ownership before this offering</p>" +
            "<table><tr><td>Name of Beneficial Owner</td><td>Shares</td><td>Percent Before Offering</td><td>Percent After Offering</td></tr>" +
            "<tr><td>Entities affiliated with Alpha Capital(1)</td><td>4,000,000</td><td>40.0%</td><td>30.0%</td></tr></table>" +
            "<p>Lock-up agreements. Our officers and directors agreed not to sell for 180 days after the date of this prospectus.</p>$fuell</body></html>"
        val kurz = gleich { IpoProspekt.verdichten(ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)), block = 20_000, rueck = 8_000) }
        assertTrue(kurz.contains("PRINCIPAL SHAREHOLDERS"))
        gleich { IpoProspekt.lesen(html).eigner }
        gleich { IpoProspekt.lesen(html).sperrfristTage }
    }

    @Test fun zahlenUndEntitaetenInGrossenTextenGleich() {
        val text = gross()
        val z = gleich { BrokerPdfFormate.deutscheZahlen(text) }
        assertTrue(z.contains("1.234,56 EUR"))
        gleich { BrokerPdfFormate.englischNachDeutsch(text) }
        val ent = "Tom &amp; Jerry &#8364; &#x20AC; &lt;b&gt; &nbsp;Text &bogus; ".repeat(2000)
        val e = gleich { Investorenbriefe.entitaeten(ent) }
        assertFalse(e.contains("&#8364;"))
        gleich { app.tryfolio.engine.KonfliktWiki.klartext("<p>$ent</p><b>fett</b>") }
        gleich { app.tryfolio.market.NetzWiki.klartext("<p>$ent</p><br/>Zeile") }
    }

    @Test fun nportPositionenGleich() {
        val pos = (1..60).joinToString("") { i ->
            "<invstOrSec><name>Firma $i AG</name><title>Firma $i AG</title><cusip>12345${1000 + i}</cusip><identifiers><isin value=\"US12345${1000 + i}8\"/></identifiers>" +
                "<balance>100.0</balance><units>NS</units><curCd>USD</curCd><valUSD>${i * 1000}.0</valUSD><pctVal>${i / 10.0}</pctVal><payoffProfile>Long</payoffProfile><assetCat>EC</assetCat></invstOrSec>\n"
        }
        val xml = "<edgarSubmission><formData><genInfo><seriesName>Test ETF</seriesName><seriesId>S000000001</seriesId><repPdDate>2026-06-30</repPdDate></genInfo>" +
            "<invstOrSecs>$pos</invstOrSecs></formData></edgarSubmission>"
        val e = gleich {
            app.tryfolio.engine.NportBestand.lesen(xml)!!.let { r ->
                listOf(r.fonds, r.serie, r.stand, r.verliehen, r.positionen.map { listOf(it.name, it.isin, it.cusip, it.anteil, it.wertUsd) })
            }
        }
        assertEquals(5, e.size)
        assertEquals(60, (e[4] as List<*>).size)
    }

    @Test fun form4GeschaefteGleich() {
        fun zeile(i: Int) = "<nonDerivativeTransaction><transactionDate><value>2026-09-${10 + i % 15}</value></transactionDate>" +
            "<transactionCoding><transactionCode>${if (i % 2 == 0) "P" else "S"}</transactionCode></transactionCoding>" +
            "<transactionAmounts><transactionShares><value>${100 * i}</value></transactionShares><transactionPricePerShare><value>${10 + i}.5</value></transactionPricePerShare></transactionAmounts>" +
            "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>${5000 + i}</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
            "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction>\n"
        val xml = "<?xml version=\"1.0\"?><ownershipDocument><issuer><issuerCik>0000000001</issuerCik><issuerName>EXAMPLE CORP</issuerName><issuerTradingSymbol>EXM</issuerTradingSymbol></issuer>" +
            "<reportingOwner><reportingOwnerId><rptOwnerName>Doe Jane</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isDirector>0</isDirector><isOfficer>1</isOfficer><officerTitle>CEO</officerTitle></reportingOwnerRelationship></reportingOwner>" +
            "<nonDerivativeTable>${(1..30).joinToString("") { zeile(it) }}</nonDerivativeTable></ownershipDocument>"
        val g = gleich { app.tryfolio.market.SecInsider.form4(xml, "0000000001-26-000001") }
        assertTrue(g.isNotEmpty())
    }

    @Test fun jahresberichtMitMarkenGleich() {
        val text = (1..50).joinToString("\n") { "\u0001AuditorName\u0002KPMG LLP $it\u0003 Absatz $it des Berichts, in dem going concern nicht vorkommt." } +
            "\nReport of Independent Registered Public Accounting Firm\n/s/ KPMG LLP\nWe have served as the Company's auditor since 2004.\n"
        val b = gleich { app.tryfolio.market.Jahresbericht.pruefer(text) }
        assertTrue(b.toString().isNotEmpty())
    }
}
