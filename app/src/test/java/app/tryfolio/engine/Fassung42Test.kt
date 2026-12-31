package app.tryfolio.engine

import app.tryfolio.data.DerivativeKind
import app.tryfolio.market.Briefquellen
import app.tryfolio.market.Personenbilder
import app.tryfolio.market.Rss
import app.tryfolio.market.TruthNews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Indicators with interpretation, letters, Trump in the news, photos, portfolio check for persons, warrants to options.
class Fassung42Test {

    private fun ms(iso: String) = LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun indicatorsAndInterpretation() {
        // Rising evenly: above both averages, RSI overbought, MACD above the signal line
        val werte = (0 until 260).map { 100.0 + it * 0.5 + it * it * 0.01 }
        val tage = werte.indices.map { 20_000L + it }
        val d = Indikatoren.interpretIndicators(tage, werte).associateBy { it.art }
        assertEquals("ueber", d.getValue("sma50").lage)
        assertEquals("ueber", d.getValue("sma200").lage)
        assertEquals("ueberkauft", d.getValue("rsi").lage)
        assertEquals("steigt", d.getValue("macd").lage)
        assertNotNull(d["bb"])
        // EMA starts with the simple average. Bollinger around a constant series has no width
        assertEquals(2.0, Indikatoren.ema(listOf(1.0, 2.0, 3.0), 3)[2]!!, 1e-9)
        val b = Indikatoren.bollinger(List(30) { 5.0 })
        assertEquals(5.0, b.oben.last()!!, 1e-9)
        assertEquals(5.0, b.unten.last()!!, 1e-9)
        // Golden cross: first falling, then strongly rising
        val kreuz = (0 until 250).map { 200.0 - it * 0.3 } + (0 until 70).map { 125.0 + it * 2.0 }
        val dk = Indikatoren.interpretIndicators(kreuz.indices.map { 20_000L + it }, kreuz).first { it.art == "sma200" }
        assertTrue("Golden Cross erkannt", dk.kreuzTag != null && dk.kreuzAuf)
        assertTrue(Indikatoren.interpretIndicators(listOf(1L, 2L), listOf(1.0, 2.0)).isEmpty())
    }

    @Test
    fun lettersFromOverviewPages() {
        val q = Rss.builtInSources(deutsch = true).first { it.schluessel == "brief-fairfax" }
        val html = """<a href="/files/Shareholders-Letter-2023.pdf">2023</a> <a href="https://www.fairfax.ca/files/Shareholders-Letter-2025.pdf">2025</a> <a href="/files/Shareholders-Letter-2024.pdf">2024</a>"""
        val e = Briefquellen.readFrom(html, q, deutsch = true).single()
        assertEquals("https://www.fairfax.ca/files/Shareholders-Letter-2025.pdf", e.link)
        assertEquals("Fairfax: Brief an die Aktionäre 2025", e.titel)
        assertTrue(Rss.Kategorie.BRIEFE in e.kategorien)
        val oak = Rss.builtInSources(deutsch = false).first { it.schluessel == "brief-oaktree" }
        val memos = """<time class="embedded-date d-block" datetime=">2026-09-22T07:00:00.0000000Z" pubdate title="x">Sep 22, 2026</time> <a class="oc-title-link" href="/insights/memo/shall-we">Shall We Repeal the Laws of Economics</a>"""
        val m = Briefquellen.readFrom(memos, oak, deutsch = false).single()
        assertEquals("https://www.oaktreecapital.com/insights/memo/shall-we", m.link)
        assertEquals("Memo: Shall We Repeal the Laws of Economics", m.titel)
        assertEquals(ms("2026-09-22") + 12 * 3_600_000L, m.zeit)
        assertEquals("A Catalyst for the AI Bubble Break", Briefquellen.titleFromPart("a-catalyst-for-the-ai-bubble-break"))
        assertEquals("36th Annual Graham & Dodd", Briefquellen.decodeText("36th%20Annual%20Graham%20%26%20Dodd"))
    }

    @Test
    fun trumpInTheNews() {
        assertEquals(listOf("zoelle"), TruthNews.topicsOf("We will put TARIFFS on everything!", emptyList()))
        assertTrue("geopolitik" in TruthNews.topicsOf("Iran launched missiles at Israel tonight.", emptyList()))
        assertTrue("firma:Nvidia" in TruthNews.topicsOf("Nvidia will build here, no tariffs for them!", listOf("Nvidia")))
        assertTrue(TruthNews.topicsOf("Happy Birthday to a great friend!", listOf("Nvidia")).isEmpty())
        // Only a weak topic or a voting recommendation with the usual points: not important
        assertTrue(TruthNews.topicsOf("The Radical Left attacks me every day.", emptyList()).isEmpty())
        assertTrue(TruthNews.topicsOf("He has my Complete and Total Endorsement: Strong Military, Lower Taxes, Growing Economy!", emptyList()).isEmpty())
        assertEquals("This is the first sentence of the post.", TruthNews.deriveHeadline("This is the first sentence of the post. And more text."))
        // Under All only important posts, no letters and blogs. In the Trump tab all
        val q = Rss.builtInSources(deutsch = true)
        val wichtig = Rss.Eintrag("Zoelle", "https://a/1", 1L, kategorien = setOf(Rss.Kategorie.TRUMP), quellen = setOf("truth"), themen = listOf("zoelle"))
        val privat = Rss.Eintrag("Geburtstag", "https://a/2", 1L, kategorien = setOf(Rss.Kategorie.TRUMP), quellen = setOf("truth"))
        val brief = Rss.Eintrag("Brief", "https://a/3", 0L, kategorien = setOf(Rss.Kategorie.BRIEFE), quellen = setOf("brief-fairfax"))
        val alle = listOf(wichtig, privat, brief)
        assertEquals(listOf(wichtig), Rss.filter(alle, Rss.Anbieter.ALLE, q))
        assertEquals(listOf(wichtig, privat), Rss.filter(alle, Rss.Anbieter.TRUMP, q))
        assertEquals(listOf(brief), Rss.filter(alle, Rss.Anbieter.BRIEFE, q))
        assertTrue(Rss.isReadableHere(q.first { it.schluessel == "marketwatch" }))
    }

    @Test
    fun photosWithSuffixAndDoubleNames() {
        assertEquals("McConnell", Personenbilder.withoutNameSuffix("McConnell, Jr."))
        assertEquals("Justice", Personenbilder.withoutNameSuffix("Justice, II"))
        assertEquals("Hagerty", Personenbilder.withoutNameSuffix("Hagerty, IV"))
        val b = Personenbilder(
            kongressFoto = "copytrading/kongress/{id}.jpg",
            haus = mapOf("MD06|mcclaindelaney" to "M001232"),
            senat = mapOf("husted|jon" to "H001104"),
        )
        val f = b.houseOf("Delaney", "MD06", "April McClain")
        assertEquals("asset:copytrading/kongress/M001232.jpg", f?.adresse)
        assertEquals("", f?.ersatz)
        assertEquals("asset:copytrading/kongress/H001104.jpg", b.senator("Husted", "Jon A")?.adresse)
    }

    @Test
    fun portfolioCheckForPeople() {
        val werte = listOf(
            DepotCheck.Wert("Apple", 50.0, DepotCheck.Art.AKTIE, "USD", "Technik", 10.0),
            DepotCheck.Wert("Apple (Optionen)", 30.0, DepotCheck.Art.DERIVAT, "USD", null, 0.0),
            DepotCheck.Wert("Microsoft", 30.0, DepotCheck.Art.AKTIE, "USD", "Technik", 5.0),
        )
        val b = DepotCheck.verify(werte, 0.0, 0.0, 0.0, 0, 0, heim = "USD", mitKonto = false).associateBy { it.regel }
        assertEquals(DepotCheck.Stufe.GUT, b.getValue(DepotCheck.Regel.WAEHRUNG).stufe)
        assertEquals(DepotCheck.Stufe.KRITISCH, b.getValue(DepotCheck.Regel.HEBEL).stufe)
        assertFalse(DepotCheck.Regel.RESERVE in b)
        assertFalse(DepotCheck.Regel.SPARPLAN in b)
        // Own portfolio: euro as home currency, with reserve. 80 of 110 in dollars; since 0.78 only above 95 % counts as
        // one-sided (before above 70 %), because funds count by the currencies of their countries
        val eigen = DepotCheck.verify(werte, 10.0, 0.0, 0.0, 0, 0).associateBy { it.regel }
        assertEquals(80.0 / 110.0, eigen.getValue(DepotCheck.Regel.WAEHRUNG).anteil, 1e-9)
        assertEquals(DepotCheck.Stufe.GUT, eigen.getValue(DepotCheck.Regel.WAEHRUNG).stufe)
        val nurDollar = DepotCheck.verify(werte.filter { it.art == DepotCheck.Art.AKTIE }, 10.0, 0.0, 0.0, 0, 0).associateBy { it.regel }
        assertEquals(DepotCheck.Stufe.ACHTUNG, nurDollar.getValue(DepotCheck.Regel.WAEHRUNG).stufe)
        assertTrue(DepotCheck.Regel.RESERVE in eigen)
    }

    @Test
    fun warrantForAReportedOption() {
        val d = Derivatives.warrantFor("BE", "Bloom Energy", 80.0, "USD", 0.6, call = true, strike = 100.0, verfallTag = ms("2027-06-17"))
        assertEquals(DerivativeKind.CALL, d.kind)
        assertEquals(100.0, d.strike, 1e-9)
        assertEquals("BE", d.underlying)
        assertEquals(LocalDate.parse("2027-06-17"), java.time.Instant.ofEpochMilli(d.expiry).atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate())
        // Same option, same ID, so that purchase and later sale hit the same product
        assertEquals(d.id, Derivatives.warrantFor("BE", "Bloom Energy", 85.0, "USD", 0.5, call = true, strike = 100.0, verfallTag = ms("2027-06-17")).id)
    }
}
