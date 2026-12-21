package app.tryfolio.engine

import app.tryfolio.AktienfinderSpeicher
import app.tryfolio.FinderLauf
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Grenze
import app.tryfolio.engine.FinderVorlagen.Pruefung
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.Runde24Texte
import app.tryfolio.ui.finderWatchlistText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.83] targeted checks of the B3 findings 1 to 5 in the stock finder.
class Fassung083BefundeAktienfinderTest {

    private fun daten(symbol: String, mitDetails: Boolean = false, leer: Double? = null, kurs: Double = 10.0) =
        Aktienfinder.Daten(
            symbol = symbol,
            name = symbol,
            land = "US",
            kgv = 12.0,
            boersenwert = 2e9,
            leer = leer,
            mitDetails = mitDetails,
            werte = mapOf(Feld.KURS to kurs),
        )

    // finding 1: with an active preset/limit, OFFEN stocks do not appear in treffer, only in offen.
    @Test
    fun vorlagenfilterTrenntSichereTrefferVonOffenenWerten() {
        val bewertet = Aktienfinder.bewerten(
            listOf(
                daten("OFFEN_A", kurs = 50.0, mitDetails = false),
                daten("JA_A", kurs = 15.0, mitDetails = true, leer = 25.0),
                daten("NEIN_A", kurs = 15.0, mitDetails = true, leer = 5.0),
                daten("OFFEN_B", kurs = 40.0, mitDetails = false),
            ),
        )
        val filter = Aktienfinder.Filter(grenzen = listOf(Grenze(Feld.KURS, 5.0), Grenze(Feld.LEER, 20.0)), vorlage = "LEER_TEST")
        val auswahl = Aktienfinder.auswahlGeprueft(bewertet, filter, Aktienfinder.Sortierung.NachFeld(Feld.KURS))

        assertEquals(listOf("JA_A"), auswahl.treffer.map { it.symbol })
        assertEquals(listOf("OFFEN_A", "OFFEN_B"), auswahl.offen.map { it.symbol })
        assertEquals(Pruefung.JA, auswahl.pruefung["JA_A"])
        assertEquals(Pruefung.OFFEN, auswahl.pruefung["OFFEN_A"])
        assertEquals(Pruefung.NEIN, auswahl.pruefung["NEIN_A"])
        // backward compatibility: liste still contains JA before OFFEN
        assertEquals(listOf("JA_A", "OFFEN_A", "OFFEN_B"), auswahl.liste.map { it.symbol })
    }

    // finding 1 (edge case): without preset/limits treffer contains all stocks, offen is empty.
    @Test
    fun ohneGrenzenSindAlleWerteTreffer() {
        val bewertet = Aktienfinder.bewerten(listOf(daten("A"), daten("B")))
        val auswahl = Aktienfinder.auswahlGeprueft(bewertet, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt)
        assertEquals(auswahl.liste.map { it.symbol }, auswahl.treffer.map { it.symbol })
        assertTrue(auswahl.offen.isEmpty())
    }

    // finding 3: FinderLauf.uebernehmen resets ohneAntwort as soon as data is taken over.
    @Test
    fun uebernehmenSetztOhneAntwortZurueck() {
        val altZustand = FinderLauf.zustand.value
        val altU = AktienfinderSpeicher.universum
        val altD = AktienfinderSpeicher.daten
        val altZ = AktienfinderSpeicher.zeit
        try {
            val probe = listOf(daten("AAPL", mitDetails = true))
            // case A: switch to a market with stored data
            FinderLauf.zustand.value = FinderLauf.Zustand(universum = "DAX", daten = emptyList(), stand = 10L, ohneAntwort = true)
            AktienfinderSpeicher.universum = "SP500"
            AktienfinderSpeicher.daten = probe
            AktienfinderSpeicher.zeit = 100L

            FinderLauf.uebernehmen("SP500")
            assertEquals("SP500", FinderLauf.zustand.value.universum)
            assertEquals(100L, FinderLauf.zustand.value.stand)
            assertFalse(FinderLauf.zustand.value.ohneAntwort)

            // case B: same market got a newer status in memory
            FinderLauf.zustand.value = FinderLauf.Zustand(universum = "SP500", daten = probe, stand = 100L, ohneAntwort = true)
            AktienfinderSpeicher.zeit = 200L
            FinderLauf.uebernehmen("SP500")
            assertEquals(200L, FinderLauf.zustand.value.stand)
            assertFalse(FinderLauf.zustand.value.ohneAntwort)
        } finally {
            FinderLauf.zustand.value = altZustand
            AktienfinderSpeicher.universum = altU
            AktienfinderSpeicher.daten = altD
            AktienfinderSpeicher.zeit = altZ
        }
    }

    // finding 4: review text refers to the card below (DE and EN).
    @Test
    fun rueckblickTextVerweistAufKarteDarunter() {
        val de = De.afRueckblickText("2012", "2025", 500, "+12,0 %", "+10,0 %", "+11,0 %", "60 %")
        assertTrue(de.contains("die Karte darunter"))
        assertFalse(de.contains("die Karte darüber"))

        val en = En.afRueckblickText("2012", "2025", 500, "+12.0%", "+10.0%", "+11.0%", "60%")
        assertTrue(en.contains("the card below"))
        assertFalse(en.contains("the card above"))
    }

    // finding 5: watchlist button and name state the actual number when there are fewer than 20 hits.
    @Test
    fun watchlistKnopfNenntTatsaechlicheTrefferzahl() {
        val knopfDe = Runde24Texte.text(deutsch = true, "tw.knopf")
        val knopfEn = Runde24Texte.text(deutsch = false, "tw.knopf")
        assertEquals("Top 7 als Watchlist anlegen", finderWatchlistText(knopfDe, 7))
        assertEquals("Top 20 als Watchlist anlegen", finderWatchlistText(knopfDe, 25))
        assertEquals("Save top 7 as watchlist", finderWatchlistText(knopfEn, 7))
        assertEquals("Save top 20 as watchlist", finderWatchlistText(knopfEn, 20))

        // a date with day 20 must not be changed by the replacement
        val nameMit20 = Runde24Texte.text(deutsch = true, "tw.name", "20.11.")
        assertEquals("Top 7 20.11.", finderWatchlistText(nameMit20, 7))
        assertEquals("Top 20 20.11.", finderWatchlistText(nameMit20, 20))
    }
}
