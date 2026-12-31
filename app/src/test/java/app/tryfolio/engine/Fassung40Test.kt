package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Derivate
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Sonderleser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Derivatives in the reports and in the portfolio history, plus the readers for news without a readable page.
// All transactions and texts are made up, reproduced in the form of the real reports.
class Fassung40Test {

    private fun ms(iso: String) = LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun g(wert: String, typ: String, kuerzel: String? = "AAA", beschreibung: String = "", art: Kongress.Art = Kongress.Art.KAUF, datum: String = "2025-01-14") =
        Kongress.Geschaeft("SP", wert, kuerzel, typ, art, ms(datum), ms(datum), 250_001, 500_000, beschreibung)

    @Test
    fun detectsOptions() {
        // Senate: data in the name
        val senat = Derivate.aus(g("Beispiel Corp Common Stock Option Type: Call Strike price: \$75.00 Expires: 2026-08-21", "OP", "BSP"))!!
        assertEquals(Derivate.Art.CALL, senat.art)
        assertEquals(75.0, senat.strike!!, 1e-9)
        assertEquals(ms("2026-08-21"), senat.verfall)
        assertTrue(senat.bewertbar)
        val senatPut = Derivate.aus(g("Beispiel ETF Option Type: Put Strike price: \$45.00 Expires: 09/20/2024", "OP", "BSP"))!!
        assertEquals(Derivate.Art.PUT, senatPut.art)
        assertEquals(ms("2024-09-20"), senatPut.verfall)
        // House of Representatives: data in the description
        val haus = Derivate.aus(g("Beispiel Inc. - Class A Common Stock", "OP", beschreibung = "Purchased 20 call options with a strike price of \$150 and an expiration date of 1/15/27."))!!
        assertEquals(Derivate.Art.CALL, haus.art)
        assertEquals(150.0, haus.strike!!, 1e-9)
        assertEquals(ms("2027-01-15"), haus.verfall)
        assertEquals(20, haus.kontrakte)
        // without data: option, but cannot be valued
        val ohne = Derivate.aus(g("Beispiel Inc.", "OP", beschreibung = "Exercised options."))!!
        assertEquals(Derivate.Art.SONST, ohne.art)
        assertTrue(!ohne.bewertbar)
        // Paper report and OGE: data in the name, underlying from the name
        val papier = Derivate.aus(g("CALL/JNJ FLEX EURO PM @ 202.5 EXP 02/06/2026", "OP", kuerzel = null))!!
        assertEquals("JNJ", papier.basis)
        assertEquals(202.5, papier.strike!!, 1e-9)
        assertEquals(ms("2026-02-06"), papier.verfall)
        // structured products and callable bonds
        assertEquals(Derivate.Art.STRUKTUR, Derivate.aus(g("BEISPIEL BANK PLC LINKED TO BASKET OF INDICES", "OT", kuerzel = null))!!.art)
        assertNull(Derivate.aus(g("BEISPIEL CORP NTS 05.200% 092635 CALL@MW+20BP", "CS", kuerzel = null)))
        assertNull(Derivate.aus(g("Beispiel Inc. Common Stock", "ST")))
    }

    @Test
    fun blackScholes() {
        // Known value: S = K = 100, one year, 20 % volatility, 5 % interest -> call 10.45, put 5.57
        assertEquals(10.4506, Derivate.priceFor(true, 100.0, 100.0, 1.0, 0.2, 0.05), 1e-3)
        assertEquals(5.5735, Derivate.priceFor(false, 100.0, 100.0, 1.0, 0.2, 0.05), 1e-3)
        // at expiry the intrinsic value
        assertEquals(20.0, Derivate.priceFor(true, 120.0, 100.0, 0.0, 0.2), 1e-9)
        assertEquals(0.0, Derivate.priceFor(false, 120.0, 100.0, 0.0, 0.2), 1e-9)
        assertEquals(0.5, Derivate.normal(0.0), 1e-7)
    }

    @Test
    fun optionInTheHistory() {
        // Underlying rises in 40 trading days from 100 to 120; a call (strike 100) rises with leverage
        val tage = (0 until 60).map { LocalDate.parse("2025-01-01").plusDays(it.toLong()) }.filter { it.dayOfWeek.value <= 5 }
        val kerzen = tage.mapIndexed { i, d -> val c = 100.0 + 20.0 * i / (tage.size - 1); Candle(ms(d.toString()) + 14 * 3_600_000L, c, c, c, c) }
        val kauf = Kongress.Geschaeft("", "Beispiel Inc.", "AAA", "OP", Kongress.Art.KAUF, ms(tage[0].toString()), 0L, 1_001, 15_000,
            "Purchased 10 call options with a strike price of \$100 and an expiration date of 12/19/25.")
        val h = Portfolioverlauf.toPortfolioTrade(kauf)!!
        assertNotNull(h.derivat)
        assertTrue(h.position != h.kuerzel)
        val mitOption = Portfolioverlauf.congressOf(listOf(h), mapOf("AAA" to kerzen), ms(tage.last().toString()))!!
        val alsAktie = Portfolioverlauf.congressOf(listOf(h.copy(derivat = null)), mapOf("AAA" to kerzen), ms(tage.last().toString()))!!
        assertEquals(120.0, alsAktie.reihe.last().second, 1e-6)
        assertTrue("Call steigt staerker als der Basiswert: ${mitOption.reihe.last().second}", mitOption.reihe.last().second > 130.0)
        // in the holdings the option counts with the underlying
        assertEquals("AAA", mitOption.bestand.single().first)
        // Sub-branches of the current positions: next to the stock every option with strike and expiry on its own
        val aktie = Kongress.Geschaeft("", "Beispiel Inc.", "AAA", "ST", Kongress.Art.KAUF, ms(tage[0].toString()), 0L, 50_001, 100_000, "")
        val beides = Portfolioverlauf.congressOf(listOf(h, Portfolioverlauf.toPortfolioTrade(aktie)!!), mapOf("AAA" to kerzen), ms(tage.last().toString()))!!
        val w = beides.werte.single()
        assertEquals(2, w.teile.size)
        assertEquals(w.usd, w.teile.sumOf { it.usd }, 1e-6)
        assertEquals(w.optionUsd, w.teile.single { it.derivat != null }.usd, 1e-6)
        val call = w.teile.single { it.derivat != null }.derivat!!
        assertEquals(Derivate.Art.CALL, call.art)
        assertEquals(100.0, call.strike!!, 1e-9)
        assertEquals(ms("2025-12-19"), call.verfall)
        assertNull(call.kontrakte)
        assertEquals(120.0 / 100.0 * 75_000.5, w.teile.single { it.derivat == null }.usd, 1e-3)
        // Exercise: stock purchase with a description without spaces (that is how the PDF reader delivers it) closes the option
        val aus = Kongress.Geschaeft("", "Beispiel Inc.", "AAA", "ST", Kongress.Art.KAUF, ms(tage[30].toString()), 0L, 15_001, 50_000,
            "Exercised10calloptionspurchased1/1/25atastrikepriceof\$100withanexpirationdateof12/19/25.")
        val zwei = Portfolioverlauf.toPortfolioTrades(aus)
        assertEquals(2, zwei.size)
        assertEquals(h.position, zwei[0].position)
        assertTrue(!zwei[0].kauf && zwei[0].ganz)
        val danach = Portfolioverlauf.congressOf(listOf(h) + zwei, mapOf("AAA" to kerzen), ms(tage.last().toString()))!!
        assertEquals(0, danach.ohneBestand)
        assertEquals("AAA", danach.bestand.single().first)
        assertEquals(1.0, danach.bestand.single().second, 1e-9)
    }

    @Test
    fun descriptionInFilingText() {
        val zeilen = listOf(
            "SP", "Beispiel Inc. - Common Stock", "(BSP) [OP]", "P", "12/30/2025 12/30/2025", "\$250,001 -", "\$500,000",
            "Fʋʎʋʐʉ Sʖʃʖʗʕ: New",
            "Dʇʕʅʔʋʒʖʋʑʐ: Purchased 20 call options with a strike price of \$150 and an expiration date of",
            "1/15/27.",
            "SP", "Beispiel Inc. - Common Stock", "(BSP) [ST]", "S (partial)", "12/24/2025 12/24/2025", "\$1,000,001 -", "\$5,000,000",
        )
        val l = Kongress.tradesOf(zeilen)
        assertEquals(2, l.size)
        assertEquals("Purchased 20 call options with a strike price of \$150 and an expiration date of 1/15/27.", l[0].beschreibung)
        assertEquals("Beispiel Inc. - Common Stock", l[1].wert)
        assertEquals("", l[1].beschreibung)
        assertEquals(ms("2027-01-15"), Derivate.aus(l[0])!!.verfall)
    }

    @Test
    fun parsesPaperFilings() {
        val text = """{"format":1,"stand":"2026-10-17","meldungen":{
            "8220001":{"seiten":3,"unlesbar":2,"geschaefte":[
              {"i":"DC","w":"BEISPIEL RENTALS, INC. CMN","k":"BSP","t":"ST","a":"KAUF","d":"2026-02-06","g":"2026-03-02","v":15001,"b":50000},
              {"i":"","w":"CALL/BSP FLEX EURO PM @ 202.5 EXP 02/06/2026","k":"BSP","t":"OP","a":"TEILVERKAUF","d":"2026-02-06","v":1001,"b":15000},
              {"w":"ohne Datum","a":"KAUF","d":"","v":1001},
              {"w":"falsche Art","a":"X","d":"2026-02-06","v":1001}]},
            "8220002":{"seiten":2,"unlesbar":14,"grund":"handschriftlich","geschaefte":[]}}}"""
        val s = app.tryfolio.market.Papiermeldungen.readFrom(text)!!
        val g = s.tradesOf("8220001")!!
        assertEquals(2, g.size)
        assertEquals(Kongress.Art.KAUF, g[0].art)
        assertEquals(ms("2026-02-06"), g[0].datum)
        assertEquals(ms("2026-03-02"), g[0].gemeldet)
        assertEquals(32_500.5, g[0].mitte, 1e-9)
        assertEquals(Kongress.Art.TEILVERKAUF, g[1].art)
        assertEquals(202.5, Derivate.aus(g[1])!!.strike!!, 1e-9)
        assertEquals(2, s.unreadableCount("8220001"))
        assertTrue(s.containsAny("8220002"))
        assertEquals(0, s.tradesOf("8220002")!!.size)
        assertNull(s.tradesOf("9999"))
        assertNull(app.tryfolio.market.Papiermeldungen.readFrom("""{"format":2}"""))
    }

    @Test
    fun bundledPaperFilings() {
        val wurzel = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "app/build.gradle.kts").isFile }
        val s = app.tryfolio.market.Papiermeldungen.readFrom(java.io.File(wurzel, "app/src/main/assets/copytrading/papier.json").readText())!!
        assertEquals(121, s.meldungen.size) // 119 and the two reports by Wied from December 2024 (8220698, 8220714)
        val alle = s.meldungen.values.flatMap { it.first }
        assertTrue("Geschaefte: ${alle.size}", alle.size > 11_000)
        // all with a valid day; the app recognizes options with strike and expiry
        assertTrue(alle.all { it.datum > 0 })
        assertTrue(alle.count { Derivate.aus(it)?.bewertbar == true } > 100)
    }

    @Test
    fun newsWithoutReadablePage() {
        assertEquals(
            "https://ec.europa.eu/commission/presscorner/api/documents?reference=IP/26/2186&language=en",
            Sonderleser.euCasesUrl("https://ec.europa.eu/commission/presscorner/detail/en/ip_26_2186"),
        )
        assertNull(Sonderleser.euCasesUrl("https://www.tagesschau.de/wirtschaft/"))
        val json = """{"docuLanguageResource":{"title":"T","htmlContent":"<p>Die Kommission hat heute <a href=\"x\">Preise</a> vergeben.</p><ul><li>Ant&oacute;nio &amp; Co.</li></ul><p></p>"}}"""
        assertEquals(listOf("Die Kommission hat heute Preise vergeben.", "António & Co."), Sonderleser.parseEuText(json))
        val html = """<a href="/de/x.html">x</a><a href="https://andere.org/a.pdf">fremd</a><a href="/public/asset/rede.en.pdf">Rede</a>"""
        assertEquals("https://www.beispiel.ch/public/asset/rede.en.pdf", Sonderleser.pdfLink(html, "https://www.beispiel.ch/de/reden/1"))
        val absaetze = Sonderleser.pdfParagraphs(listOf("Die Lage", "der Wirtschaft", "1", "Die Preise steigen weiter. " + "Wort ".repeat(60).trim() + ".", "• Erstens", "ein Punkt."))
        assertEquals("Die Lage der Wirtschaft Die Preise steigen weiter. " + "Wort ".repeat(60).trim() + ".", absaetze[0])
        assertEquals("• Erstens ein Punkt.", absaetze[1])
    }
}
