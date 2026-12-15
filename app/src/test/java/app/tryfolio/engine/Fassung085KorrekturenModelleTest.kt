package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Aktienfinder.Kennzahl
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.GlobusGesamt.Bereich
import app.tryfolio.i18n.BewertungsmodelleTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Gordon erst ab sinnvoller Ausschuettung, EV/EBITDA und KUV nicht bei Finanzwerten, PV im Globus nur einmal, Zauberformel als Kennzahl.
class Fassung085KorrekturenModelleTest {

    private fun jahr(ende: String, netto: Double) = Qualitaet.Jahr(ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0)

    private fun gordon(ausschuettung: Double, gattung: Gattung = Gattung.NORMAL) = Bewertungsmodelle.gordon(
        Bewertungsmodelle.Eingabe(
            gattung = gattung, kurs = 100.0, kgv = 20.0, verlust = false,
            jahre = listOf(jahr("2021-12-31", 100.0), jahr("2022-12-31", 110.0), jahr("2023-12-31", 121.0)),
            aktien = 100.0, kasse = null, schulden = null, ekRendite = 10.0, buchwertJeAktie = null, dividendenrendite = 3.0,
            ausschuettung = ausschuettung, dividendenrendite5J = 2.5, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
            kursHistorie = emptyList(), brancheKgv = null,
        ),
    )

    @Test fun gordonErstAbVierteldesGewinns() {
        val zu = gordon(20.0)
        assertEquals(Grund.AUSSCHUETTUNG_NIEDRIG, zu.grund)
        assertNull(zu.wertJeAktie)
        // Grenze und unbekannte Quote rechnen mit
        assertNotNull(gordon(25.0).wertJeAktie)
        assertNotNull(gordon(50.0).wertJeAktie)
        assertNotNull(gordon(0.0).wertJeAktie)
        // REITs haben keine Gewinnquote
        assertNotNull(gordon(10.0, Gattung.REIT).wertJeAktie)
        // zu hohe Ausschuettung bleibt instabil
        assertEquals(Grund.DIVIDENDE_INSTABIL, gordon(95.0).grund)
        assertTrue(BewertungsmodelleTexte.text(true, "g.AUSSCHUETTUNG_NIEDRIG").isNotBlank())
        assertTrue(BewertungsmodelleTexte.text(false, "g.AUSSCHUETTUNG_NIEDRIG").isNotBlank())
    }

    private fun firma(symbol: String, branche: String = "BAU", sektor: String = "", industrie: String = "") =
        Daten(symbol, symbol, branche = branche, gewinn = 1.0, buchwert = 10.0, kuv = 2.0, evEbitda = 10.0, sektor = sektor, industrie = industrie)

    @Test fun umsatzMultiplesNichtBeiBankenUndVersicherern() {
        val liste = (1..6).map { firma("N$it") } + listOf(
            firma("KATALOG", branche = "BANKEN"), firma("VERS", branche = "VERSICHERUNG"),
            firma("QUELLE", branche = "", sektor = "Financial Services", industrie = "Banks - Regional"),
            firma("QUELLE2", branche = "SONSTIGE", sektor = "Financial Services", industrie = "Insurance - Life"),
        )
        val e = Aktienfinder.bewerten(liste).associateBy { it.symbol }
        assertTrue(Aktienfinder.mitUmsatzMultiples(liste.first()))
        assertTrue(Aktienfinder.mitUmsatzMultiples(firma("VERMOEGEN", sektor = "Financial Services", industrie = "Asset Management")))
        for (s in listOf("KATALOG", "VERS", "QUELLE", "QUELLE2")) {
            assertFalse(s, Aktienfinder.mitUmsatzMultiples(liste.first { it.symbol == s }))
            assertFalse(s, Kennzahl.KUV in e.getValue(s).kennzahlen)
            assertFalse(s, Kennzahl.EV_EBITDA in e.getValue(s).kennzahlen)
        }
        assertTrue(Kennzahl.KUV in e.getValue("N1").kennzahlen)
        assertTrue(Kennzahl.EV_EBITDA in e.getValue("N1").kennzahlen)
        // Die Deckung der Einzelabruf-Kennzahlen misst nur die Nichtfinanzwerte
        assertTrue(Kennzahl.KUV in Aktienfinder.zaehlende(liste))
    }

    @Test fun politischeStabilitaetNurEinmal() {
        val d = Imf.Datensatz(0L, mapOf(Imf.BIP_KOPF_KKP to mapOf("USA" to mapOf(2026 to 85000.0))), 3)
        fun sicherheit(wgi: Map<String, Double>) =
            GlobusGesamt.bereiche(d, "USA", 2026, GlobusGesamt.Zusatz(wgi = wgi, sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0))).first { it.bereich == Bereich.SICHERHEIT }
        // Mit drei WGI-Werten steckt PV schon in der Regierungsfuehrung: kein zweiter Abzug in der Sicherheit
        val voll = sicherheit(mapOf("PV" to 34.0, "GE" to 80.0, "RL" to 85.0))
        assertEquals(100.0, voll.punkte, 1e-9)
        assertEquals(listOf(GlobusGesamt.Art.KEINE_ABZUEGE), voll.zutaten.map { it.art })
        // Ohne Regierungsfuehrung (unter drei Werten) bleibt der Abzug der Sicherheit
        val duenn = sicherheit(mapOf("PV" to 34.0))
        assertEquals(92.0, duenn.punkte, 1e-9)
        assertEquals(8, GlobusGesamt.abzugVon(duenn.zutaten.first { it.art == GlobusGesamt.Art.WGI }))
    }

    @Test fun zauberformelAusAbschluss() {
        val jetzt = LocalDate.parse("2026-03-01").toEpochDay() * 86_400_000L
        val j = Qualitaet.Jahr(
            "2025-12-31", "USD", nettogewinn = 120.0, umsatz = 2000.0, bilanzsumme = 3000.0, umlaufvermoegen = 1500.0, kurzfristSchulden = 500.0,
            verbindlichkeiten = 900.0, ebit = 200.0, sachanlagen = 600.0, gesamtschulden = 400.0, kasse = 300.0,
        )
        // EBIT 200 durch Unternehmenswert 1200 + 400 - 300, und durch Nettoumlaufvermoegen 1000 minus ueberschuessige Kasse 300 (0.90) plus Sachanlagen 600
        val z = FinderRaster.zauberformel(listOf(j), 1200.0, jetzt)!!
        assertEquals(200.0 / 1300.0 * 100.0, z.first, 1e-9)
        assertEquals(200.0 / 1300.0 * 100.0, z.second, 1e-9)
        assertNull(FinderRaster.zauberformel(listOf(j), null, jetzt))
        assertNull(FinderRaster.zauberformel(listOf(j.copy(sachanlagen = null)), 1200.0, jetzt))
        assertNull(FinderRaster.zauberformel(emptyList(), 1200.0, jetzt))
    }
}
