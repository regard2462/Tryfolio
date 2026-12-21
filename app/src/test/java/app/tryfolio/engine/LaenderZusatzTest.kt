package app.tryfolio.engine

import app.tryfolio.engine.LaenderZusatz.Gruppe
import app.tryfolio.engine.LaenderZusatz.Kennzahl
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Country sheet, section More (Mehr): reading the bundled files, holidays, rows and texts.
class LaenderZusatzTest {
    private fun seriesOf(kennung: String, vararg w: Triple<String, Int, Double>) =
        Weltbank.Reihe(kennung, 0L, w.associate { it.first to Weltbank.Wert(it.second, it.third) })

    @Test
    fun parseTrade() {
        val text = """{"l":{"ARG":{"j":2024,"w":7.97e10,"g":[["agr",511],["son",142],["fzg",98],["brs",95],["che",41],["edl",34]],"p":[["BRA",171],["USA",81],["CHL",80],["CHN",75],["IND",49],["VNM",41]]},"XXX":{"j":2024,"g":[]}}}"""
        val h = LaenderZusatz.parseTrade(text)
        assertEquals(1, h.size)
        val a = h.getValue("ARG")
        assertEquals(2024, a.jahr)
        assertEquals(5, a.gueter.size)
        assertEquals(LaenderZusatz.Warengruppe.AGRAR, a.gueter[0].first)
        assertEquals(511, a.gueter[0].second)
        assertEquals("BRA" to 171, a.partner[0])
        assertEquals(5, a.partner.size)
        assertTrue(LaenderZusatz.parseTrade("kaputt").isEmpty())
    }

    @Test
    fun parseCountryFacts() {
        val text = """{"l":{"CH":{"f":41291,"s":[["German","Deutsch"],["French","Französisch"]],"z":["Europe/Zurich"],"m":42.9},"ZA":{"f":1221037,"s":[["Tswana","Setswana"],["Zulu","isiZulu"],11],"z":["Africa/Johannesburg"]}}}"""
        val s = LaenderZusatz.parseCountryFacts(text)
        val ch = s.getValue("CH")
        assertEquals(41291.0, ch.flaeche!!, 0.0)
        assertEquals("Französisch", ch.sprachen[1].second)
        assertEquals(0, ch.weitere)
        assertEquals(42.9, ch.medianalter!!, 0.0)
        val za = s.getValue("ZA")
        assertEquals(2, za.sprachen.size)
        assertEquals(9, za.weitere)
        assertNull(za.medianalter)
    }

    @Test
    fun timeZones() {
        // January 2026: Zurich UTC+1, India UTC+5:30, New York UTC-5
        val jan = java.time.Instant.parse("2026-01-15T12:00:00Z").toEpochMilli()
        val v = LaenderZusatz.zoneOffsets(listOf("Europe/Zurich", "Asia/Kolkata", "America/New_York", "Gibt/Es/Nicht", "Europe/Berlin"), jan)
        assertEquals(listOf(-18000, 3600, 19800), v)
        assertEquals("UTC−5", LaenderZusatz.utcText(-18000))
        assertEquals("UTC+1", LaenderZusatz.utcText(3600))
        assertEquals("UTC+5:30", LaenderZusatz.utcText(19800))
        assertEquals("UTC", LaenderZusatz.utcText(0))
    }

    @Test
    fun holidayList() {
        val text = """[{"date":"2026-12-08","localName":"Mariä Empfängnis","name":"Immaculate Conception","countryCode":"CH","fixed":false,"global":false,"counties":["CH-UR"],"launchYear":null,"types":["Public"]},{"date":"2026-12-25","localName":"Weihnachten","name":"Christmas Day","countryCode":"CH","fixed":false,"global":true,"counties":null,"launchYear":null,"types":["Public"]},{"date":"2026-12-26","localName":"Stephanstag","name":"St. Stephen's Day","countryCode":"CH","fixed":false,"global":true,"counties":null,"launchYear":null,"types":["Public"]},{"date":"2027-01-01","localName":"Neujahr","name":"New Year's Day","countryCode":"CH","fixed":true,"global":true,"counties":null,"launchYear":null,"types":["Public"]},{"date":"2027-01-02","localName":"Berchtoldstag","name":"Berchtold's Day","countryCode":"CH","fixed":true,"global":true,"counties":null,"launchYear":null,"types":["Public"]},{"date":"2026-11-01","localName":"Alt","name":"Past","countryCode":"CH","global":true,"types":["Public"]},{"date":"2026-12-24","localName":"Bank","name":"Bank Day","countryCode":"CH","global":true,"types":["Bank"]}]"""
        val f = LaenderZusatz.holidayList(text, LocalDate.of(2026, 11, 6))
        assertEquals(3, f.size)
        assertEquals(LocalDate.of(2026, 12, 25), f[0].datum)
        assertEquals("Christmas Day", LaenderZusatz.holidayName(f[0], "CH", false))
        assertEquals("Weihnachten", LaenderZusatz.holidayName(f[0], "CH", true))
        assertEquals("Weihnachtstag", LaenderZusatz.holidayName(f[0], "FR", true))
        assertEquals("Christmas Day", LaenderZusatz.holidayName(f[0], "FR", false))
        assertTrue(LaenderZusatz.holidayList("[]", LocalDate.of(2026, 11, 6)).isEmpty())
        assertTrue(LaenderZusatz.holidayList("{}", LocalDate.of(2026, 11, 6)).isEmpty())
    }

    @Test
    fun rowsAndYear() {
        val reihen = mapOf(
            "SP.DYN.LE00.IN" to seriesOf("SP.DYN.LE00.IN", Triple("CHE", 2024, 84.0), Triple("DEU", 2024, 81.2)),
            "SP.URB.TOTL.IN.ZS" to seriesOf("SP.URB.TOTL.IN.ZS", Triple("CHE", 2025, 74.0)),
            "SI.POV.DDAY" to seriesOf("SI.POV.DDAY", Triple("CHE", 2021, 0.5)),
            "SE.ADT.LITR.ZS" to seriesOf("SE.ADT.LITR.ZS", Triple("CHE", 2005, 99.0)),
            "SP.POP.GROW" to seriesOf("SP.POP.GROW", Triple("CHE", 2025, 0.8), Triple("DEU", 2022, -0.1)),
            LaenderZusatz.REISE_ANTEIL to seriesOf(LaenderZusatz.REISE_ANTEIL, Triple("CHE", 2025, 20.0)),
            LaenderZusatz.DIENST_EXPORT to seriesOf(LaenderZusatz.DIENST_EXPORT, Triple("CHE", 2025, 100.0)),
            LaenderZusatz.GESAMT_EXPORT to seriesOf(LaenderZusatz.GESAMT_EXPORT, Triple("CHE", 2025, 400.0)),
        )
        val z = LaenderZusatz.linesFor(Gruppe.GESELLSCHAFT, "CHE", reihen, 42.9, 2026)
        val nach = z.associateBy { it.kennzahl }
        assertEquals(84.0, nach.getValue(Kennzahl.LEBENSERWARTUNG).wert, 0.0)
        assertFalse(nach.getValue(Kennzahl.LEBENSERWARTUNG).mitJahr)
        assertTrue(nach.getValue(Kennzahl.ARMUT).mitJahr)
        assertNull(nach[Kennzahl.ALPHA])
        assertNull(nach[Kennzahl.ERWERB])
        assertFalse(nach.getValue(Kennzahl.MEDIANALTER).mitJahr)
        assertEquals(Kennzahl.LEBENSERWARTUNG, z.first().kennzahl)
        // Germany: growth from 2022 lies behind the latest year of the series (2025)
        assertTrue(LaenderZusatz.linesFor(Gruppe.GESELLSCHAFT, "DEU", reihen, null, 2026).first { it.kennzahl == Kennzahl.WACHSTUM }.mitJahr)
        val staat = LaenderZusatz.linesFor(Gruppe.STAAT, "CHE", reihen, null, 2026)
        assertEquals(5.0, staat.single { it.kennzahl == Kennzahl.TOURISMUS }.wert, 1e-9)
        // Years differ: no tourism ratio
        val schief = reihen + (LaenderZusatz.GESAMT_EXPORT to seriesOf(LaenderZusatz.GESAMT_EXPORT, Triple("CHE", 2024, 400.0)))
        assertNull(LaenderZusatz.tourism("CHE", schief))
    }

    @Test
    fun headlineList() {
        val m = listOf(
            LaenderZusatz.Meldung("Alt", "https://a.example/1", 100, "A"),
            LaenderZusatz.Meldung("Neu", "https://a.example/2", 300, "B"),
            LaenderZusatz.Meldung("neu ", "https://a.example/3", 200, "C"),
            LaenderZusatz.Meldung("Ohne Link", "", 400, "D"),
        )
        val n = LaenderZusatz.latestNews(m, 5)
        assertEquals(listOf("Neu", "Alt"), n.map { it.titel })
        val s = LaenderZusatz.serializeCountryNews(LaenderZusatz.Meldungen(5L, n))
        assertEquals(2, LaenderZusatz.parseCountryNews(s)!!.liste.size)
        assertNull(LaenderZusatz.parseCountryNews("x"))
        assertEquals("\"Deutschland\" Wirtschaft", LaenderZusatz.searchTerm("Deutschland", true))
        assertEquals("\"Germany\" economy", LaenderZusatz.searchTerm("Germany", false))
        assertTrue(LaenderZusatz.validated(0, 29 * 60_000L, LaenderZusatz.MELDUNGEN_MS))
        assertFalse(LaenderZusatz.validated(0, 31 * 60_000L, LaenderZusatz.MELDUNGEN_MS))
    }

    @Test
    fun textsAreComplete() {
        for (s in listOf(De, En)) {
            for (k in Kennzahl.entries) {
                assertTrue("Label ${k.name}", s.globusMoreLabel(k).isNotBlank() && s.globusMoreLabel(k) != k.name)
                assertTrue("Info ${k.name}", s.globusMoreInfo(k).length > 60)
                assertFalse("Gedankenstrich ${k.name}", s.globusMoreInfo(k).contains('–') || s.globusMoreInfo(k).contains('—'))
            }
            for (g in LaenderZusatz.Warengruppe.entries) {
                assertTrue(s.globusMoreGroup(g) != g.name)
                assertNotNull(s.globusMoreGroupInfo(g, 2024))
                assertEquals(g, LaenderZusatz.Warengruppe.von(g.kuerzel))
            }
        }
        assertTrue(LaenderZusatz.KENNUNGEN.contains("SP.DYN.LE00.IN"))
        assertEquals(LaenderZusatz.KENNUNGEN.size, LaenderZusatz.KENNUNGEN.distinct().size)
    }
}
