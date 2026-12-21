package app.tryfolio.engine

import app.tryfolio.i18n.Sectors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86 Relation of the headlines to the company: invented companies Nordlicht (parent) and Nordlicht Energie (sister), Sternwerk, Quellgut.
class Fassung0112NewsBezugTest {
    private val eigene = listOf("Nordlicht")
    private val bekannt = listOf("Nordlicht AG", "Nordlicht Energie AG", "Nordlicht Gesundheit SE", "Sternwerk Holding", "Quellgut Inc.")
    private val erw = NewsBezug.nameExtensions(eigene, bekannt)

    private fun aus(titel: String, text: String = "") = NewsBezug.shouldExclude(titel, text, eigene, erw)

    @Test fun sisterCompanyIsDropped() {
        assertTrue(erw.any { it == "Nordlicht Energie" })
        assertTrue(aus("Nordlicht-Energie-Aktie: Wie wahrscheinlich sind 250 Euro?"))
        assertTrue(aus("Nordlicht Energie: 164 Milliarden Euro Auftragsbestand"))
        assertTrue(aus("Nordlicht Gesundheit hebt die Prognose an"))
    }

    @Test fun ownCompanyStays() {
        assertFalse(aus("Nordlicht hebt die Prognose an"))
        assertFalse(aus("Nordlicht und Nordlicht Energie vereinbaren Kooperation"))
        assertFalse(aus("Nordlicht AG: Quartalszahlen über den Erwartungen"))
    }

    @Test fun placeNameIsDropped() {
        assertTrue(aus("Fight Night im Nordlicht Garden"))
        assertTrue(aus("Konzert in der Nordlicht-Arena abgesagt"))
        assertFalse(aus("Nordlicht baut neues Werk, Nordlicht Arena bleibt Thema"))
    }

    @Test fun quotePageAndAds() {
        assertTrue(NewsBezug.isQuotePage("Quellgut Corporation Aktie (888452) - Kurs NYSE"))
        assertTrue(NewsBezug.isQuotePage("Quellgut Aktie (WKN 123456) - Kurs"))
        assertFalse(NewsBezug.isQuotePage("Quellgut-Aktie springt nach Zahlen um 8 Prozent"))
        assertTrue(NewsBezug.advertisingDisclaimer("Als Neukunden der Musterbank holt ihr euch jetzt eine Gratisaktie von Nordlicht"))
        assertTrue(NewsBezug.advertisingDisclaimer("Depot eröffnen und Gratisaktie sichern"))
        assertFalse(NewsBezug.advertisingDisclaimer("Nordlicht gewinnt Neukunden in Asien"))
    }

    @Test fun roundupNewsGoesLast() {
        assertEquals(1, NewsBezug.rankOf("Sternwerk: Neuer Auftrag | Quellgut: Wechsel | Nordlicht: Positive Catalyst Watch", eigene))
        assertEquals(1, NewsBezug.rankOf("Investor setzt gegen zehn Aktien", eigene))
        assertEquals(0, NewsBezug.rankOf("Nordlicht erhöht die Dividende", eigene))
    }

    @Test fun combineOrdersByRankAndTime() {
        data class N(val t: String, val z: Long)
        val yahoo = listOf(N("A", 0), N("B", 50), N("Rand", 90))
        val google = listOf(N("a", 70), N("C", 10))
        val r = WertNachrichten.joinTogether(yahoo, google, { it.t }, { it.z }, rang = { if (it.t == "Rand") 1 else 0 })
        assertEquals(listOf("a", "B", "C", "Rand"), r.map { it.t }.map { if (it == "A") "a" else it })
        assertEquals(70L, r.first().z)
    }

    @Test fun romanNumerals() {
        assertEquals("Weitz Partners III Opportunity Fund", RoemischeZiffern.fixRomanNumerals("Weitz Partners Iii Opportunity Fund"))
        assertEquals("Fund II und IV", RoemischeZiffern.fixRomanNumerals("Fund Ii und Iv"))
        assertEquals("Iiyama Viking", RoemischeZiffern.fixRomanNumerals("Iiyama Viking"))
    }

    @Test fun allYahooIndustriesAreTranslated() {
        val alle = listOf(
            "Aluminum", "Coking Coal", "Silver", "Gambling", "Resorts & Casinos", "Thermal Coal", "Trucking", "Marine Shipping",
            "REIT - Specialty", "Utilities - Regulated Water", "Shell Companies", "Technology", "Industrials", "Consumer Cyclical",
            "Software - Infrastructure", "Aerospace & Defense", "Farm & Heavy Construction Machinery", "Railroads",
        )
        alle.forEach { assertTrue(it, Sectors.de.containsKey(it)) }
        assertEquals("Technologie", Sectors.de["Technology"])
    }
}
