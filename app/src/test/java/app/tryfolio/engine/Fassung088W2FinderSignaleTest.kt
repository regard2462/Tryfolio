package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Pruefung
import app.tryfolio.market.AchtK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Signal clustering as a cross filter in the stock finder (templates 44 and 45) and the sources buyback, new shares and NT 10-K of the flag.
class Fassung088W2FinderSignaleTest {
    private val jetzt = 1_800_000_000_000L

    private fun daten(
        insider: Int?, note: Double?, leer: Double? = null, leerTrend: Double? = null, rueckkauf: Double? = null, boersenwert: Double = 2e9,
    ) = Aktienfinder.Daten(
        "A", "A", boersenwert = boersenwert, insider = insider, note = note, leer = leer, mitDetails = true,
        werte = listOfNotNull(leerTrend?.let { Feld.LEER_TREND to it }, rueckkauf?.let { Feld.RUECKKAUF_BETRAG to it }).toMap(),
    )

    private fun qualityCheck(vorlage: String, d: Aktienfinder.Daten): Pruefung {
        val v = FinderVorlagen.templateOf(vorlage)!!
        return FinderRaster.verify(listOf(d), v.grenzen, v, jetzt).getValue(d.symbol)
    }

    @Test fun templatesPresentWithConsecutiveNumber() {
        assertEquals(44, FinderVorlagen.templateOf("SIGNALE_DAFUER")!!.nummer)
        assertEquals(45, FinderVorlagen.templateOf("SIGNALE_DAGEGEN")!!.nummer)
        assertEquals(FinderVorlagen.VORLAGEN.size, FinderVorlagen.VORLAGEN.map { it.nummer }.distinct().size)
    }

    @Test fun proNeedsThreeOfFourSources() {
        // Four of four: insider buying, falling short sales, buyback 1.5 % of market value, analysts say buy
        assertEquals(Pruefung.JA, qualityCheck("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 3e7)))
        // Three of four are enough
        assertEquals(Pruefung.JA, qualityCheck("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 1e6)))
        // Two of four are not
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAFUER", daten(40, 3.5, leerTrend = -10.0, rueckkauf = 1e6)))
    }

    @Test fun proChecksThresholdsAtTheLimit() {
        // Buyback exactly 1 % of market value, insiders exactly 30, rating exactly 2.0
        assertEquals(Pruefung.JA, qualityCheck("SIGNALE_DAFUER", daten(30, 2.0, rueckkauf = 2e7)))
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAFUER", daten(29, 2.1, rueckkauf = 2e7)))
    }

    @Test fun proWithMarketCapBelowLimitIsDropped() {
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 3e6, boersenwert = 1e8)))
    }

    @Test fun conNeedsAllThreeSources() {
        assertEquals(Pruefung.JA, qualityCheck("SIGNALE_DAGEGEN", daten(-40, 3.2, leer = 12.0)))
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAGEGEN", daten(-40, 3.2, leer = 5.0)))
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAGEGEN", daten(-20, 3.2, leer = 12.0)))
        assertEquals(Pruefung.NEIN, qualityCheck("SIGNALE_DAGEGEN", daten(-40, 2.5, leer = 12.0)))
    }

    @Test fun usOnlyAndMarkedIncomplete() {
        for (id in listOf("SIGNALE_DAFUER", "SIGNALE_DAGEGEN")) {
            val v = FinderVorlagen.templateOf(id)!!
            assertTrue(v.nurUs)
            assertTrue(v.unvollstaendig)
        }
    }

    @Test fun shortTrendIsSingleFetchField() {
        assertEquals(FinderVorlagen.Stufe.EINZEL, Feld.LEER_TREND.stufe)
        assertEquals(-10.0, FinderVorlagen.valueFor(daten(1, 1.0, leerTrend = -10.0), Feld.LEER_TREND)!!, 1e-9)
        assertNull(FinderVorlagen.valueFor(daten(1, 1.0), Feld.LEER_TREND))
    }

    // ---- sources of the flag

    private val heute = LocalDate.of(2026, 12, 8).toEpochDay()

    private fun w(art: AchtK.Art, tag: String, detail: AchtK.Detail? = null) = AchtK.Warnzeichen(art, tag, AchtK.Rolle.KEINE, "0001-$tag", "a.htm", detail)

    @Test fun eightKSignalsSplitIntoWarningsAndCapital() {
        val l = SignalHaeufung.eightKSignals(
            listOf(
                w(AchtK.Art.INSOLVENZ, "2026-11-20"),
                w(AchtK.Art.VERSPAETET, "2026-11-25"),
                w(AchtK.Art.AKTIENANGEBOT, "2026-11-28"),
                w(AchtK.Art.SHELF, "2026-11-29"),
                w(AchtK.Art.PRUEFER, "2026-11-30"),
                w(AchtK.Art.MITARBEITERAKTIEN, "2026-11-30"),
                w(AchtK.Art.INSOLVENZ, "kaputt"),
            ),
        )
        assertEquals(2, l.count { it.gruppe == SignalHaeufung.Gruppe.WARNZEICHEN })
        assertEquals(2, l.count { it.gruppe == SignalHaeufung.Gruppe.KAPITAL })
        assertTrue(l.all { it.richtung == -1 })
        assertEquals(4, l.size)
    }

    @Test fun buybackAndFallingShortInterestCountFor() {
        assertNotNull(SignalHaeufung.buybackSignal(0.01, heute))
        assertNull(SignalHaeufung.buybackSignal(0.0099, heute))
        assertNull(SignalHaeufung.buybackSignal(Double.NaN, heute))
        val l = listOfNotNull(
            SignalHaeufung.buybackSignal(0.02, heute), SignalHaeufung.shortInterestSignal(1, true, heute),
            SignalHaeufung.ratingChangeSignal(2, 0, heute),
        )
        val h = SignalHaeufung.calculateIt(l, heute)!!
        assertEquals(1, h.richtung)
        assertEquals(3, h.quellen)
        assertTrue(h.teile.all { it.aktuell })
    }

    @Test fun conWithNtFilingNewSharesAndInsiders() {
        val achtk = SignalHaeufung.eightKSignals(
            listOf(w(AchtK.Art.VERSPAETET, "2026-12-01"), w(AchtK.Art.AKTIENANGEBOT, "2026-11-30")),
        )
        val ins = SignalHaeufung.Signal(SignalHaeufung.Gruppe.INSIDER, -1, heute - 3)
        val h = SignalHaeufung.calculateIt(achtk + ins, heute)!!
        assertEquals(-1, h.richtung)
        assertEquals(setOf(SignalHaeufung.Gruppe.WARNZEICHEN, SignalHaeufung.Gruppe.KAPITAL, SignalHaeufung.Gruppe.INSIDER), h.teile.map { it.gruppe }.toSet())
    }
}
