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
    private val erw = NewsBezug.erweiterungen(eigene, bekannt)

    private fun aus(titel: String, text: String = "") = NewsBezug.ausschliessen(titel, text, eigene, erw)

    @Test fun schwesterfirmaFaelltWeg() {
        assertTrue(erw.any { it == "Nordlicht Energie" })
        assertTrue(aus("Nordlicht-Energie-Aktie: Wie wahrscheinlich sind 250 Euro?"))
        assertTrue(aus("Nordlicht Energie: 164 Milliarden Euro Auftragsbestand"))
        assertTrue(aus("Nordlicht Gesundheit hebt die Prognose an"))
    }

    @Test fun eigeneFirmaBleibt() {
        assertFalse(aus("Nordlicht hebt die Prognose an"))
        assertFalse(aus("Nordlicht und Nordlicht Energie vereinbaren Kooperation"))
        assertFalse(aus("Nordlicht AG: Quartalszahlen über den Erwartungen"))
    }

    @Test fun ortsnameFaelltWeg() {
        assertTrue(aus("Fight Night im Nordlicht Garden"))
        assertTrue(aus("Konzert in der Nordlicht-Arena abgesagt"))
        assertFalse(aus("Nordlicht baut neues Werk, Nordlicht Arena bleibt Thema"))
    }

    @Test fun kursseiteUndWerbung() {
        assertTrue(NewsBezug.kursseite("Quellgut Corporation Aktie (888452) - Kurs NYSE"))
        assertTrue(NewsBezug.kursseite("Quellgut Aktie (WKN 123456) - Kurs"))
        assertFalse(NewsBezug.kursseite("Quellgut-Aktie springt nach Zahlen um 8 Prozent"))
        assertTrue(NewsBezug.werbung("Als Neukunden der Musterbank holt ihr euch jetzt eine Gratisaktie von Nordlicht"))
        assertTrue(NewsBezug.werbung("Depot eröffnen und Gratisaktie sichern"))
        assertFalse(NewsBezug.werbung("Nordlicht gewinnt Neukunden in Asien"))
    }

    @Test fun sammelmeldungSteht_hinten() {
        assertEquals(1, NewsBezug.rang("Sternwerk: Neuer Auftrag | Quellgut: Wechsel | Nordlicht: Positive Catalyst Watch", eigene))
        assertEquals(1, NewsBezug.rang("Investor setzt gegen zehn Aktien", eigene))
        assertEquals(0, NewsBezug.rang("Nordlicht erhöht die Dividende", eigene))
    }

    @Test fun zusammenOrdnetNachRangUndZeit() {
        data class N(val t: String, val z: Long)
        val yahoo = listOf(N("A", 0), N("B", 50), N("Rand", 90))
        val google = listOf(N("a", 70), N("C", 10))
        val r = WertNachrichten.zusammen(yahoo, google, { it.t }, { it.z }, rang = { if (it.t == "Rand") 1 else 0 })
        assertEquals(listOf("a", "B", "C", "Rand"), r.map { it.t }.map { if (it == "A") "a" else it })
        assertEquals(70L, r.first().z)
    }

    @Test fun roemischeZiffern() {
        assertEquals("Weitz Partners III Opportunity Fund", RoemischeZiffern.korrigieren("Weitz Partners Iii Opportunity Fund"))
        assertEquals("Fund II und IV", RoemischeZiffern.korrigieren("Fund Ii und Iv"))
        assertEquals("Iiyama Viking", RoemischeZiffern.korrigieren("Iiyama Viking"))
    }

    @Test fun yahooBranchenAlleUebersetzt() {
        val alle = listOf(
            "Aluminum", "Coking Coal", "Silver", "Gambling", "Resorts & Casinos", "Thermal Coal", "Trucking", "Marine Shipping",
            "REIT - Specialty", "Utilities - Regulated Water", "Shell Companies", "Technology", "Industrials", "Consumer Cyclical",
            "Software - Infrastructure", "Aerospace & Defense", "Farm & Heavy Construction Machinery", "Railroads",
        )
        alle.forEach { assertTrue(it, Sectors.de.containsKey(it)) }
        assertEquals("Technologie", Sectors.de["Technology"])
    }
}
