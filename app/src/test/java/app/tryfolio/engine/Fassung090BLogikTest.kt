package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.OrgInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Logic round 0.90 part B: German holiday names, fixed holidays for India and Myanmar, cleanup of India's market value,
// plausibility of the price series.
class Fassung090BLogikTest {

    private fun isHoliday(name: String) = LaenderZusatz.Feiertag(LocalDate.of(2026, 12, 25), name, name)

    @Test fun holidaysInGermanWithEnglishFallback() {
        assertEquals("Weihnachtstag", LaenderZusatz.holidayName(isHoliday("Christmas Day"), "US", true))
        assertEquals("Martin-Luther-King-Tag", LaenderZusatz.holidayName(isHoliday("Martin Luther King, Jr. Day"), "US", true))
        assertEquals("Neujahr", LaenderZusatz.holidayName(isHoliday("New Year's Day"), "BR", true))
        assertEquals("Neujahr", LaenderZusatz.holidayName(isHoliday("New Year’s Day"), "BR", true))
        assertEquals("Karfreitag", LaenderZusatz.holidayName(isHoliday("Good Friday"), "AR", true))
        // Unknown name stays English, English language stays English
        assertEquals("Day of Something Rare", LaenderZusatz.holidayName(isHoliday("Day of Something Rare"), "AR", true))
        assertEquals("Christmas Day", LaenderZusatz.holidayName(isHoliday("Christmas Day"), "US", false))
        // Local name for German-speaking countries
        assertEquals("Weihnachten", LaenderZusatz.holidayName(LaenderZusatz.Feiertag(LocalDate.of(2026, 12, 25), "Christmas Day", "Weihnachten"), "CH", true))
    }

    @Test fun holidaysWithDayAndTentativeDate() {
        assertEquals("Fest des Fastenbrechens (erster Tag, voraussichtlich)", FeiertagNamen.inGerman("Eid al-Fitr First Day (Tentative Date)"))
        assertEquals("Opferfest (zweiter Tag)", FeiertagNamen.inGerman("Eid al-Adha Second Day"))
        assertEquals("Neujahr (voraussichtlich)", FeiertagNamen.inGerman("New Year's Day (Tentative Date)"))
        assertEquals(null, FeiertagNamen.inGerman("Unbekannter Tag First Day"))
    }

    @Test fun fixedHolidaysForIndiaAndMyanmar() {
        // 2026 without an official list: only fixed dates, 2027 with official list (India: Ministry of Personnel, Myanmar: state gazette)
        val indien = FeiertagNamen.nextFestivals("IN", LocalDate.of(2026, 12, 15))
        assertEquals(listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 26), LocalDate.of(2027, 3, 10)), indien.map { it.datum })
        assertTrue(indien[0].fest && !indien[0].amtlich && indien[1].amtlich && !indien[1].fest)
        assertEquals("Tag der Republik", LaenderZusatz.holidayName(indien[1], "IN", true))
        assertEquals("Fest des Fastenbrechens", LaenderZusatz.holidayName(indien[2], "IN", true))
        val myanmar = FeiertagNamen.nextFestivals("MM", LocalDate.of(2026, 12, 26))
        assertEquals(listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 8)), myanmar.map { it.datum })
        // Today counts, countries without a list stay empty
        assertEquals(LocalDate.of(2026, 12, 25), FeiertagNamen.nextFestivals("IN", LocalDate.of(2026, 12, 25)).first().datum)
        assertTrue(FeiertagNamen.nextFestivals("DE", LocalDate.of(2026, 12, 15)).isEmpty())
        assertTrue(FeiertagNamen.hasFestivals("MM") && !FeiertagNamen.hasFestivals("US"))
        // From 2028 only fixed dates apply again
        assertTrue(FeiertagNamen.nextFestivals("IN", LocalDate.of(2028, 1, 2)).all { it.fest })
    }

    @Test fun officialIndia2027ListContainsGandhiAndDiwali() {
        val ganz = FeiertagNamen.nextFestivals("IN", LocalDate.of(2027, 1, 1), 40).filter { it.datum.year == 2027 }
        assertEquals(16, ganz.size)
        assertEquals(LocalDate.of(2027, 10, 2), ganz.first { it.lokal == "Gandhis Geburtstag" }.datum)
        assertEquals(LocalDate.of(2027, 10, 29), ganz.first { it.lokal == "Diwali" }.datum)
        assertEquals(LocalDate.of(2027, 3, 23), ganz.first { it.lokal == "Holi" }.datum)
    }

    @Test fun indiaMarketCapNotCountedTwice() {
        fun seriesOf(k: String) = Weltbank.Reihe(k, 0L, mapOf("IND" to Weltbank.Wert(2025, 10.0), "DEU" to Weltbank.Wert(2025, 10.0)))
        assertEquals(5.0, Weltbank.cleaned(seriesOf("CM.MKT.LCAP.CD")).werte.getValue("IND").wert, 1e-9)
        assertEquals(5.0, Weltbank.cleaned(seriesOf("CM.MKT.LCAP.GD.ZS")).werte.getValue("IND").wert, 1e-9)
        assertEquals(10.0, Weltbank.cleaned(seriesOf("CM.MKT.LCAP.CD")).werte.getValue("DEU").wert, 1e-9)
        assertFalse("IND" in Weltbank.cleaned(seriesOf("CM.MKT.LDOM.NO")).werte)
        assertTrue("DEU" in Weltbank.cleaned(seriesOf("CM.MKT.LDOM.NO")).werte)
        assertEquals(10.0, Weltbank.cleaned(seriesOf("NY.GDP.MKTP.CD")).werte.getValue("IND").wert, 1e-9)
    }

    private fun candlesFor(werte: List<Double>) = werte.mapIndexed { i, w -> Candle(i * 86_400_000L, w, w, w, w) }

    @Test fun priceSeriesWithOutlierIsImplausible() {
        val sauber = candlesFor(List(120) { 650.0 + it * 0.1 })
        assertTrue(LaenderMarkt.isPlausible(sauber))
        assertTrue(LaenderMarkt.isPlausible(candlesFor(List(120) { 100.0 * (1 + it / 60.0) })))
        val mitAusreisser = candlesFor(List(120) { if (it == 60) 63.0 else 650.0 })
        assertFalse(LaenderMarkt.isPlausible(mitAusreisser))
        assertTrue(LaenderMarkt.isPlausible(null))
        assertTrue(LaenderMarkt.isPlausible(candlesFor(listOf(1.0, 900.0))))
    }

    @Test fun partyWithAbbreviationFindsArticleWithout() {
        val a = OrgInfo.Anfrage("Christlich Demokratische Union (CDU)", OrgGrafik.InfoArt.INSTITUTION, "Deutschland", "Germany", landA2 = "DE")
        assertEquals("Christlich Demokratische Union", OrgInfo.withoutLegalSuffix(a.name))
        assertEquals("Max Muster", OrgInfo.withoutLegalSuffix("Max Muster"))
        assertEquals(listOf("Christlich Demokratische Union Deutschland", "Christlich Demokratische Union", "Christlich Demokratische Union (CDU)"), OrgInfo.searchTerms(a, "de"))
        val treffer = listOf(
            OrgInfo.Treffer("Christlich Demokratische Union Deutschlands", "Christlich_Demokratische_Union_Deutschlands", "Partei in Deutschland"),
            OrgInfo.Treffer("Christlich Demokratische Union", "Christlich_Demokratische_Union", "Begriffsklärung"),
        )
        assertEquals("Christlich Demokratische Union Deutschlands", OrgInfo.chooseValue(treffer.take(1), a, "de")?.titel)
    }
}
