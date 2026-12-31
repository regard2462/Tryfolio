package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.UsLiquiditaetTexte
import app.tryfolio.market.Symbols
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

// addendum 0.84: German auction and country names of the US liquidity card, real minus sign in percent values,
// English names of the catalog values (commodities, indices) with English UI.
class Fassung084NachtragTest {

    @After
    fun navigateBack() { I18n.lang = Lang.DE }

    @Test
    fun auctionsNamedInGerman() {
        assertEquals("T-Note 3 Jahre", UsLiquiditaetTexte.auctionName("3-Year", "Note", true))
        assertEquals("T-Bond 29 Jahre 10 Monate", UsLiquiditaetTexte.auctionName("29-Year 10-Month", "Bond", true))
        assertEquals("TIPS-Note 9 Jahre 10 Monate", UsLiquiditaetTexte.auctionName("9-Year 10-Month TIPS", "Note", true))
        assertEquals("T-Bill 1 Woche", UsLiquiditaetTexte.auctionName("1-Week", "Bill", true))
        assertEquals("T-Bill 13 Wochen", UsLiquiditaetTexte.auctionName("13-Week", "Bill", true))
        assertEquals("Cash Management Bill 42 Tage", UsLiquiditaetTexte.auctionName("42-Day", "CMB", true))
        // English keeps the Treasury's spelling, unknown stays unchanged
        assertEquals("9-Year 10-Month TIPS Note", UsLiquiditaetTexte.auctionName("9-Year 10-Month TIPS", "Note", false))
        assertEquals("Sonderform Note", UsLiquiditaetTexte.auctionName("Sonderform", "Note", true))
    }

    @Test
    fun creditorsInAppLanguage() {
        assertEquals("Großbritannien", UsLiquiditaetTexte.creditorCountry("United Kingdom", true))
        assertEquals("China (Festland)", UsLiquiditaetTexte.creditorCountry("China, Mainland", true))
        assertEquals("Belgien", UsLiquiditaetTexte.creditorCountry("Belgium", true))
        assertEquals("Kaimaninseln", UsLiquiditaetTexte.creditorCountry("Cayman Islands", true))
        assertEquals("Japan", UsLiquiditaetTexte.creditorCountry("Japan", true))
        assertEquals("Schweiz", UsLiquiditaetTexte.creditorCountry("Switzerland", true))
        assertEquals("Luxemburg", UsLiquiditaetTexte.creditorCountry("Luxembourg", true))
        assertEquals("Südkorea", UsLiquiditaetTexte.creditorCountry("Korea, South", true))
        assertEquals("China (mainland)", UsLiquiditaetTexte.creditorCountry("China, Mainland", false))
        assertEquals("Belgium", UsLiquiditaetTexte.creditorCountry("Belgium", false))
        // summary rows of the source remain
        assertEquals("All Other", UsLiquiditaetTexte.creditorCountry("All Other", true))
    }

    @Test
    fun percentWithRealMinus() {
        I18n.lang = Lang.DE
        assertEquals("−0,13 %", Fmt.pct(-0.13, 2))
        assertEquals("0,57 %", Fmt.pct(0.57, 2))
        assertEquals("0,00 %", Fmt.pct(-0.001, 2))
        I18n.lang = Lang.EN
        assertEquals("−0.13%", Fmt.pct(-0.13, 2))
        assertEquals("+1.50%", Fmt.signedPct(1.5, 2))
        assertEquals("−1.50%", Fmt.signedPct(-1.5, 2))
    }

    @Test
    fun auctionsFromTreasuryDirect() {
        val json = """
            [
              {"securityType":"Note","securityTerm":"7-Year","issueDate":"2026-11-30T00:00:00","bidToCoverRatio":"2.43","highYield":"4.708","inflationProtected":"No","type":"Note","offeringAmount":"44000000000"},
              {"securityType":"Note","securityTerm":"9-Year 8-Month","issueDate":"2026-11-30T00:00:00","bidToCoverRatio":"2.43","highYield":"2.903","inflationProtected":"Yes","type":"TIPS"},
              {"securityType":"Note","securityTerm":"1-Year 11-Month","issueDate":"2026-11-27T00:00:00","bidToCoverRatio":"2.87","highYield":"","type":"FRN"},
              {"securityType":"Bill","securityTerm":"13-Week","issueDate":"2026-11-28T00:00:00","bidToCoverRatio":"2.9","highInvestmentRate":"3.9","type":"Bill"},
              {"securityType":"Note","securityTerm":"5-Year","issueDate":"2026-12-01T00:00:00","bidToCoverRatio":"","highYield":"","type":"Note"},
              {"securityType":"Bond","securityTerm":"30-Year","issueDate":"2026-11-16T00:00:00","bidToCoverRatio":"2.36","highYield":"5.441","inflationProtected":"No","type":"Bond"}
            ]
        """.trimIndent()
        val a = app.tryfolio.market.UsLiquiditaetApi.parseAuctions(json)
        // only completed notes and bonds with yield, newest first; floaters without yield and bills are dropped
        assertEquals(listOf("7-Year", "9-Year 8-Month TIPS", "30-Year"), a.map { it.laufzeit })
        assertEquals("2026-11-30", a[0].ausgabeDatum)
        assertEquals(4.708, a[0].renditeProzent, 1e-9)
        assertEquals(44.0, a[0].volumenMrd!!, 1e-9)
        assertEquals("TIPS-Note 9 Jahre 8 Monate", UsLiquiditaetTexte.auctionName(a[1].laufzeit, a[1].typ, true))
    }

    @Test
    fun snbComparisonTakesNextDay() {
        val zeilen = listOf("2025-10-30", "2025-11-04", "2026-09-30", "2026-10-05", "2026-10-30").flatMap { d ->
            listOf("\"$d\";\"CHF\";\"1J\";\"0.1\"", "\"$d\";\"CHF\";\"10J\";\"0.5\"")
        }
        val csv = "\"CubeId\";\"rendeiduebd\"\n\n\"Date\";\"D0\";\"D1\";\"Value\"\n" + zeilen.joinToString("\n")
        val v = app.tryfolio.market.SnbZinskurveApi.parseSnbComparison(csv)!!
        assertEquals(java.time.LocalDate.of(2026, 10, 30).toEpochDay(), v.heute.tag)
        assertEquals(java.time.LocalDate.of(2026, 9, 30).toEpochDay(), v.monat!!.tag)
        assertEquals(java.time.LocalDate.of(2025, 10, 30).toEpochDay(), v.jahr!!.tag)
    }

    @Test
    fun catalogEntriesNamedInEnglish() {
        Symbols.register(
            listOf(Instrument("ZZTEST=F", "Erdgas Testwert", AssetType.COMMODITY, "USD")),
            mapOf("ZZTEST=F" to "Natural Gas Test"),
        )
        I18n.lang = Lang.DE
        assertEquals("Erdgas Testwert", Symbols.find("ZZTEST=F")!!.name)
        I18n.lang = Lang.EN
        assertEquals("Natural Gas Test", Symbols.find("ZZTEST=F")!!.name)
        assertEquals("Natural Gas Test", Symbols.allOf().first { it.symbol == "ZZTEST=F" }.name)
        assertEquals(AssetType.COMMODITY, Symbols.find("ZZTEST=F")!!.type)
    }

    // double-encoded entities in the feed (Nasdaq) appear as characters, simple ones as before
    @Test
    fun doublyEncodedEntities() {
        assertEquals("Apple Is Beating the \"Magnificent Seven\"", app.tryfolio.market.Rss.toPlainText("Apple Is Beating the &amp;quot;Magnificent Seven&amp;quot;"))
        assertEquals("AT&T \"Q3\"", app.tryfolio.market.Rss.toPlainText("AT&amp;T &quot;Q3&quot;"))
        assertEquals("fett", app.tryfolio.market.Rss.toPlainText("&lt;b&gt;fett&lt;/b&gt;"))
    }

    // Form 4 and the SEC search name persons "Nachname Vorname": displayed is "Vorname Nachname", companies stay
    @Test
    fun secNamesInDisplayForm() {
        val n = app.tryfolio.market.SecInsider::displayNameOf
        assertEquals("Elon Musk", n("Musk Elon"))
        assertEquals("Elon R Musk", n("MUSK ELON R"))
        assertEquals("Paul Wesley Weibel III", n("Weibel Paul Wesley III"))
        assertEquals("Intelligent Fanatics Capital Management LLC", n("Intelligent Fanatics Capital Management LLC"))
        assertEquals("Vanguard Group Inc", n("Vanguard Group Inc"))
        assertEquals("Musk", n("Musk"))
        // stored states without marker are converted once on reading, written ones not again
        val alt = app.tryfolio.market.SecInsider.Datei(geschaefte = listOf(
            app.tryfolio.market.SecInsider.Geschaeft(a = "1", k = "TSLA", e = "Tesla", p = "Musk Elon", kauf = true, d = "2025-09-12"),
        ))
        val ohneKennzeichen = kotlinx.serialization.json.Json.encodeToString(app.tryfolio.market.SecInsider.Datei.serializer(), alt)
        val gelesen = app.tryfolio.market.SecInsider.readFrom(ohneKennzeichen)!!
        assertEquals("Elon Musk", gelesen.geschaefte.single().p)
        val wieder = app.tryfolio.market.SecInsider.readFrom(app.tryfolio.market.SecInsider.writeOut(gelesen))!!
        assertEquals("Elon Musk", wieder.geschaefte.single().p)
    }
}
