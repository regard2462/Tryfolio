package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

// Runde 26 (Befund 1): Rendite, Dividende je Aktie und Ausschuettungsquote entstehen aus derselben Dividende; das laufende Jahr steht als Balken
// im Diagramm, kleine Betraege mit drei Nachkommastellen.
class Fassung081R26BerichtDividendeTest {

    private fun ev(jahr: Int, monat: Int, betrag: Double) =
        MarketEvent(java.time.LocalDate.of(jahr, monat, 15).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(), betrag)

    private fun MarketEvent(ms: Long, b: Double) = app.tryfolio.market.MarketApi.DividendEvent(ms, b)

    // Nvidia-Muster: vier Jahre mit 0,04 und im laufenden Jahr eine Erhoehung auf 0,25 je Quartal (Werte in Euro, Kurs 0,8 Euro je Dollar)
    private fun daten(): ExportDaten {
        val jetzt = java.time.LocalDate.of(2026, 11, 22).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val evt = listOf(ev(2024, 6, 0.01 * 0.8), ev(2024, 9, 0.01 * 0.8), ev(2024, 12, 0.01 * 0.8), ev(2025, 3, 0.01 * 0.8), ev(2025, 6, 0.01 * 0.8), ev(2025, 9, 0.01 * 0.8), ev(2025, 12, 0.01 * 0.8),
            ev(2026, 3, 0.01 * 0.8), ev(2026, 6, 0.25 * 0.8), ev(2026, 9, 0.25 * 0.8))
        val w = DividendenUeberblick.werte(evt, 0.0, 4.0, 0L, 0L, 100.0, now = jetzt, zone = ZoneId.of("UTC"))!!
        return ExportDaten(
            symbol = "NVDA", name = "NVIDIA", waehrung = "USD", kurs = 125.53, stand = "22.11.2026 12:00", eurJeEinheit = 0.8,
            jahreWaehrung = "USD", multiplikatoren = ExportDaten.Multiplikatoren(kgv = 13.5, gewinnJeAktie = 9.31),
            dividende = w,
        )
    }

    @Test fun laufendesJahrStehtImUeberblick() {
        val w = daten().dividende!!
        assertNotNull(w.laufend)
        assertEquals(2026, w.laufend!!.first)
        assertEquals(0.01 * 0.8 + 0.5 * 0.8, w.laufend!!.second, 1e-9)
        assertNull(DividendenUeberblick.werte(emptyList(), 0.0, 0.0, 0L, 0L, 1.0, now = 0L)?.laufend)
    }

    @Test fun renditeUndQuoteKommenAusDerselbenDividende() {
        val d = daten()
        val a = ExportBericht.divAnzeige(d)!!
        assertEquals("USD", a.waehrung)
        // je Aktie der letzten 12 Monate in Dollar: 0,01 (Dez 2025 und Maerz 2026) plus zweimal 0,25 = 0,52
        assertEquals(0.52, a.jeAktie!!, 1e-9)
        assertEquals(a.jeAktie!! / 125.53 * 100.0, a.rendite!!, 1e-9)
        assertEquals(a.jeAktie!! / 9.31 * 100.0, a.quote!!, 1e-9)
        assertTrue(a.sprung)
        // ohne gemeinsame Waehrung bleiben die Werte der Quelle
        val fremd = ExportDaten(
            symbol = "X", name = "X", waehrung = "USD", kurs = 100.0, jahreWaehrung = "GBP", multiplikatoren = ExportDaten.Multiplikatoren(gewinnJeAktie = 5.0),
            dividende = DividendenUeberblick.Werte(1.5, 1.2, 5.0, 30.0, null, null, emptyList()),
        )
        val f = ExportBericht.divAnzeige(fremd)!!
        assertEquals(1.5, f.rendite!!, 1e-9)
        assertEquals(30.0, f.quote!!, 1e-9)
        assertFalse(f.sprung)
    }

    @Test fun balkenMitDreiNachkommastellenUndLaufendemJahr() {
        val d = daten()
        for (de in listOf(true, false)) {
            val seiten = ExportBericht.bericht(d, de)
            val t = seiten.flatMap { it.befehle.filterIsInstance<SeitenText>() }.map { it.text }
            assertTrue(t.contains(if (de) "0,040" else "0.040"))
            assertTrue(t.contains("2026*"))
            assertTrue(t.contains(ExportTexte.text(de, "div.jahre", listOf("USD"))))
            // Rendite und Dividende je Aktie aus einer Zahl
            assertTrue(t.contains(if (de) "0,41 %" else "0.41%"))
            assertTrue(t.contains(if (de) "0,52 USD" else "0.52 USD"))
        }
    }

    @Test fun diagrammStehtDirektUnterDerTabelleAufDerselbenSeite() {
        val d = daten()
        val seiten = ExportBericht.bericht(d, true)
        val seite = seiten.drop(1).first { s -> s.befehle.filterIsInstance<SeitenText>().any { it.text == ExportTexte.text(true, "kap.dividende") } }
        val t = seite.befehle.filterIsInstance<SeitenText>()
        val ueberschrift = t.first { it.text == ExportTexte.text(true, "div.jahre", listOf("USD")) }
        val tabelle = t.first { it.text == ExportTexte.text(true, "div.rendite") }
        val balken = t.first { it.text == "2026*" }
        assertTrue(tabelle.y < ueberschrift.y && ueberschrift.y < balken.y)
    }
}
