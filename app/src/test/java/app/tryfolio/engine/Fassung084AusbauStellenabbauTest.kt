package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Thema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.84: Stellenabbau ist ein eigenes Thema (halbes Gewicht), PERSONAL meint nur den Abgang an der Spitze, und Ausbau oder
// Neubau von Werken und Kapazitaeten zaehlt als Pluspunkt. Eine Schlagzeile kann beides ergeben (Umicore).
class Fassung084AusbauStellenabbauTest {
    private fun themen(t: String) = BullBear.themen(t).toSet()

    @Test(timeout = 5000)
    fun umicoreErgibtAusbauUndStellenabbau() {
        val t = themen("Umicore baut Recyclingwerk in Belgien aus und streicht Hunderte Stellen")
        assertEquals(setOf(Thema.AUSBAU, Thema.STELLENABBAU), t)
        assertFalse(Thema.PERSONAL in t)
    }

    @Test(timeout = 5000)
    fun jeSeiteEinPunktMitRichtigemGewicht() {
        val s = listOf(BullBear.Schlagzeile("Umicore baut Recyclingwerk in Belgien aus und streicht Hunderte Stellen", 0L, "u"))
        val punkte = BullBear.auswerten(BullBear.Fakten(), s, jetzt = 1_000_000L)
        val ausbau = punkte.first { it.thema == Thema.AUSBAU }
        val abbau = punkte.first { it.thema == Thema.STELLENABBAU }
        assertEquals(BullBear.Seite.BULL, ausbau.seite)
        assertEquals(1.0, ausbau.gewicht, 1e-9)
        assertEquals(BullBear.Seite.BEAR, abbau.seite)
        assertEquals(0.5, abbau.gewicht, 1e-9)
        assertTrue(punkte.none { it.thema == Thema.PERSONAL })
    }

    @Test(timeout = 5000)
    fun abgangAnDerSpitzeBleibtPersonal() {
        assertEquals(setOf(Thema.PERSONAL), themen("Goodyear Tire CEO Mark Stewart steps down as company continues turnaround plan"))
        assertEquals(setOf(Thema.PERSONAL), themen("Der Vorstandschef tritt zurück"))
        assertEquals(setOf(Thema.PERSONAL), themen("Konzern entlässt Vorstandschef"))
        assertFalse(Thema.STELLENABBAU in themen("CEO ousted after probe"))
    }

    @Test(timeout = 5000)
    fun stellenabbauAlleMuster() {
        listOf(
            "Intel to lay off thousands of workers",
            "Layoffs hit the software maker",
            "Bank announces job cuts in Europe",
            "Retailer cuts 2,000 jobs",
            "Siemens streicht 3000 Stellen",
            "Bosch plant Stellenabbau in Reutlingen",
            "Konzern entlässt 500 Mitarbeiter",
            "Massenentlassungen bei dem Autozulieferer",
        ).forEach {
            assertTrue(it, Thema.STELLENABBAU in themen(it))
            assertFalse(it, Thema.PERSONAL in themen(it))
        }
    }

    private val AUSBAU_JA = listOf(
        "Umicore baut Recyclingwerk in Belgien aus",
        "BASF baut neues Werk in China",
        "Siemens eröffnet neue Fabrik in Texas",
        "Tesla erweitert Gigafactory in Grünheide",
        "Infineon investiert fünf Milliarden Euro in neues Chipwerk in Dresden",
        "Konzern will Kapazitäten für Batteriezellen ausbauen",
        "Milliardeninvestition: Porsche bekommt neue Produktionsstätte",
        "Evonik: Werk in Marl wird ausgebaut",
        "TSMC expands plant in Arizona",
        "Honda to invest \$3 billion in new vehicle assembly plant in Ohio",
        "Micron plans to build new factory in New York",
        "Samsung opens new factory in Vietnam",
        "Amazon invests \$10 billion in data centers in North Carolina",
        "Intel increases production capacity for chips",
        "Novo Nordisk expands manufacturing capacity for obesity drug",
    )

    private val AUSBAU_NEIN = listOf(
        "Berkshire Hathaway invests \$10 billion in stocks",
        "Fonds investiert Milliarden in Aktien",
        "Regierung baut Stromnetz aus",
        "Deutschland will den Netzausbau beschleunigen",
        "Konzern baut Schulden ab",
        "Apple baut Vorsprung bei KI aus",
        "Stadt baut 500 neue Wohnungen für Mitarbeiter",
        "Nvidia expands lead in AI chips",
        "Lucid misses Wall Street’s earnings expectations, expands loan from Saudi Arabia fund",
        "Company expands credit facility to \$2 billion",
        "Intel delays plans to build plant in Ohio",
        "Starbucks opens new plant-based menu",
        "Meta erweitert sein Netzwerk an Partnern",
        "Konzern baut in Deutschland Kapazitäten ab",
        "Vodafone baut in Deutschland massiv Stellen ab",
        "Ford closes factory in Ohio",
        "Stocks open higher as Boeing plant strike ends",
        "New factory orders rise in October",
    )

    @Test(timeout = 5000)
    fun echteAusbauSchlagzeilen() {
        assertTrue(AUSBAU_JA.size >= 8)
        val falsch = AUSBAU_JA.filter { Thema.AUSBAU !in themen(it) }
        assertTrue("Nicht erkannt: $falsch", falsch.isEmpty())
    }

    @Test(timeout = 5000)
    fun keinAusbauBeiNegativbeispielen() {
        assertTrue(AUSBAU_NEIN.size >= 8)
        val falsch = AUSBAU_NEIN.filter { Thema.AUSBAU in themen(it) }
        assertTrue("Falsch erkannt: $falsch", falsch.isEmpty())
    }

    @Test(timeout = 5000)
    fun unbekannterGespeicherterNameBleibtLesbar() {
        // Gespeicherte Schluessel wie "PERSONAL" aus der Zeit vor 0.84 bleiben gueltige Themen
        assertEquals(Thema.PERSONAL, Thema.valueOf("PERSONAL"))
        assertEquals(BullBear.Seite.BEAR, Thema.STELLENABBAU.seite)
        assertEquals(BullBear.Seite.BULL, Thema.AUSBAU.seite)
    }
}
