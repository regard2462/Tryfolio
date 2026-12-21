package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Kennzahl
import app.tryfolio.engine.BullBear.Schlagzeile
import app.tryfolio.engine.BullBear.Seite
import app.tryfolio.engine.BullBear.Thema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.7: bull and bear case from headlines and metrics.
class Fassung57Test {
    private val jetzt = 1_792_800_000_000L

    @Test fun topicsFromHeadlines() {
        assertTrue(Thema.BILANZ in BullBear.topicsOf("Super Micro delays annual report after auditor resigns"))
        assertTrue(Thema.BILANZ in BullBear.topicsOf("Hindenburg short report accuses company of accounting manipulation"))
        assertTrue(Thema.ERMITTLUNG in BullBear.topicsOf("DOJ opens probe into Super Micro"))
        assertTrue(Thema.KLAGE in BullBear.topicsOf("Investors file class action lawsuit"))
        assertTrue(Thema.KI in BullBear.topicsOf("Super Micro shares jump on AI server demand"))
        assertTrue(Thema.WARNUNG in BullBear.topicsOf("Bayer senkt Prognose für 2026"))
        assertTrue(Thema.AUFSTUFUNG in BullBear.topicsOf("Goldman hebt Kursziel für SAP"))
        assertTrue(BullBear.topicsOf("Apple unveils new iPhone colors").isEmpty())
        // „sec“ only as a word of its own, not in „second“
        assertFalse(Thema.ERMITTLUNG in BullBear.topicsOf("Second quarter results due next week"))
    }

    @Test fun evidencePerTopicAndAgeLimit() {
        val tag = 86_400_000L
        val punkte = BullBear.evaluate(BullBear.Fakten(), listOf(
            Schlagzeile("Class action lawsuit filed", jetzt - tag, "1"),
            Schlagzeile("Second lawsuit filed by investors", jetzt - 2 * tag, "2"),
            Schlagzeile("Old lawsuit settled", jetzt - 100 * tag, "3"),
            Schlagzeile("Company beats estimates", jetzt - tag, "4"),
        ), jetzt)
        val klage = punkte.single { it.thema == Thema.KLAGE }
        assertEquals(Seite.BEAR, klage.seite)
        assertEquals(listOf("1", "2"), klage.belege.map { it.id })
        assertEquals(Seite.BULL, punkte.single { it.thema == Thema.ZAHLEN }.seite)
    }

    @Test fun metricsByThresholds() {
        val f = BullBear.Fakten(
            kurs = 100.0, kursziel = 130.0, empfehlung = 1.8, analysten = 20, umsatzWachstum = 0.25, gewinnMarge = -0.05,
            kasse = 5e8, schulden = 1e8, freierCashflow = -2e8, marktwert = 2e10, kgv = 120.0, kgvErwartet = 90.0, beta = 1.8,
            branche = "Technology", industrie = "Semiconductors", ergebnisse = listOf(1.0 to 0.9, 1.1 to 1.0, 1.2 to 1.0, 0.8 to 1.0), insider = -80,
        )
        val k = BullBear.evaluate(f, emptyList(), jetzt).mapNotNull { it.kennzahl }.toSet()
        assertTrue(Kennzahl.ANALYSTEN_POSITIV in k)
        assertTrue(Kennzahl.WACHSTUM in k)
        // Loss with a positive P/E (smaller than 5 %) contradicts itself, so a separate case checks the loss
        assertTrue(Kennzahl.NETTOKASSE in k)
        assertTrue(Kennzahl.CASHFLOW_NEGATIV in k)
        assertTrue(Kennzahl.UEBERTROFFEN in k)
        assertTrue(Kennzahl.GEWINNE_STEIGEN in k)
        assertTrue(Kennzahl.BEWERTUNG_HOCH in k)
        assertTrue(Kennzahl.SCHWANKUNG in k)
        // [RM-17] Semiconductors with growing revenue get no penalty for cyclical sectors
        assertFalse(Kennzahl.ZYKLISCH in k)
        assertTrue(Kennzahl.INSIDER_VERKAUFEN in k)
        assertFalse(Kennzahl.SCHULDEN in k)
        val verlust = BullBear.evaluate(f.copy(kgv = 0.0, kgvErwartet = 0.0), emptyList(), jetzt).mapNotNull { it.kennzahl }.toSet()
        assertTrue(Kennzahl.VERLUST in verlust)
    }

    @Test fun onlyHeadlinesAboutTheCompany() {
        val s = listOf(
            Schlagzeile("Supermicro raises outlook on AI demand", jetzt, "1"),
            Schlagzeile("Dell unveils new AI servers after Barclays downgrade", jetzt, "2"),
            Schlagzeile("SMCI shares jump", jetzt, "3"),
            Schlagzeile("Super Micro beats estimates", jetzt, "4"),
        )
        assertEquals(listOf("1", "3", "4"), BullBear.aboutCompany(s, "SMCI", listOf("super", "micro", "computer")).map { it.id })
        // Without matches all stay
        assertEquals(4, BullBear.aboutCompany(s, "XYZ", listOf("unbekannt")).size)
    }
}
