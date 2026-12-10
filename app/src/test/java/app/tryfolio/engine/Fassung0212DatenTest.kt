package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// 0.86 Durchsicht 2: Gewinn der Seite aus den Jahresabschluessen, Rueckblick mit echtem Kaufkurs, Zweckgesellschaften, Sammellisten.
class Fassung0212DatenTest {
    private val zone = ZoneId.of("UTC")
    private fun tag(d: String) = LocalDate.parse(d).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun kerze(d: String, close: Double) = Candle(tag(d), close, close, close, close)
    private fun jahr(label: String, umsatz: Double, gewinn: Double) = MarketApi.FinPeriod(label, 0L, umsatz, gewinn)

    // ------------------------------------------------------------------ Gewinn der Seite

    @Test fun gewinnKommtAusDemJahresabschlussUndStimmtMitDemWachstumDesBerichts() {
        val p = MarketApi.Profile(
            financialCurrency = "EUR",
            yearly = listOf(jahr("2024", 30.0, 3.4), jahr("2025", 36.8, 8.14)),
        )
        val abschluss = listOf(
            Qualitaet.Jahr("2024-12-31", "EUR", nettogewinn = 3.13, umsatz = 30.0),
            Qualitaet.Jahr("2025-12-31", "EUR", nettogewinn = 7.16, umsatz = 36.8),
        )
        val r = ProfilPlausibel.jahreAbgeglichen(p, abschluss)
        assertEquals(7.16, r.yearly[1].earnings, 1e-9)
        assertEquals(3.13, r.yearly[0].earnings, 1e-9)
        val wachstum = (r.yearly[1].earnings / r.yearly[0].earnings - 1.0) * 100.0
        assertEquals(128.8, wachstum, 0.1)
        // Umsatz bleibt, er weicht nicht um ein Fuenftel ab
        assertEquals(36.8, r.yearly[1].revenue, 0.0)
    }

    @Test fun gleicherGewinnInZweiJahrenWirdDurchDenAbschlussGetrennt() {
        val p = MarketApi.Profile(
            financialCurrency = "JPY",
            yearly = listOf(jahr("2025", 45.0, 3.85), jahr("2026", 48.0, 3.85)),
        )
        val abschluss = listOf(
            Qualitaet.Jahr("2025-03-31", "JPY", nettogewinn = 4.77),
            Qualitaet.Jahr("2026-03-31", "JPY", nettogewinn = 3.85),
        )
        val r = ProfilPlausibel.jahreAbgeglichen(p, abschluss)
        val wachstum = (r.yearly[1].earnings / r.yearly[0].earnings - 1.0) * 100.0
        assertEquals(-19.3, wachstum, 0.1)
    }

    @Test fun kleineAbweichungUnterEinemProzentBleibtUndFremdeWaehrungAendertNichts() {
        val p = MarketApi.Profile(financialCurrency = "EUR", yearly = listOf(jahr("2025", 10.0, 5.0)))
        assertEquals(p, ProfilPlausibel.jahreAbgeglichen(p, listOf(Qualitaet.Jahr("2025-12-31", "EUR", nettogewinn = 5.02))))
        assertEquals(p, ProfilPlausibel.jahreAbgeglichen(p, listOf(Qualitaet.Jahr("2025-12-31", "USD", nettogewinn = 9.0))))
    }

    @Test fun fehlenderGewinnDesDiagrammsWirdErgaenzt() {
        val p = MarketApi.Profile(financialCurrency = "EUR", yearly = listOf(jahr("2024", 10.0, 0.0), jahr("2025", 10.0, 2.0)))
        val r = ProfilPlausibel.jahreAbgeglichen(p, listOf(Qualitaet.Jahr("2024-12-31", "EUR", nettogewinn = 1.5)))
        assertEquals(1.5, r.yearly[0].earnings, 1e-9)
        assertEquals(2.0, r.yearly[1].earnings, 1e-9)
    }

    // ------------------------------------------------------------------ Rueckblick

    @Test fun einmalanlageMitWiederanlageAbKaufTagHatEchtenKaufkurs() {
        // Dividende vor dem Kauf: die Reihe ab Beginn der Geschichte haette den Kaufkurs angehoben
        val d = listOf(kerze("2020-01-02", 100.0), kerze("2021-06-01", 100.0), kerze("2021-12-02", 100.0), kerze("2022-06-01", 100.0), kerze("2026-12-01", 150.0))
        val divs = listOf(
            MarketApi.DividendEvent(tag("2020-06-01"), 10.0),
            MarketApi.DividendEvent(tag("2022-03-01"), 5.0),
        )
        val ganz = Analysis.thesaurierend(d, divs)
        val ab = Analysis.thesaurierend(d.filter { it.t >= tag("2021-12-02") }, divs)
        val kauf = tag("2021-12-02")
        assertTrue(Analysis.closeFrom(ganz, kauf)!!.close > 100.0)
        val r = Analysis.lumpSum(ab, 1_000.0, kauf, priceNow = null, now = tag("2026-12-02"))!!
        assertEquals(100.0, r.start.close, 1e-9)
        assertEquals(10.0, r.units, 1e-9)
        // Wert heute: 10 Stueck plus wiederangelegte Dividende, mehr als Stueck mal Kurs
        assertTrue(r.value > 10.0 * 150.0)
    }

    @Test fun sparplanRechnetDenDurchschnittskursMitEchtenKursen() {
        val roh = listOf(kerze("2026-06-01", 100.0), kerze("2026-07-01", 50.0), kerze("2026-08-03", 100.0))
        // Gesamtrendite-Reihe: spaeter hoeher als der echte Kurs
        val ang = roh.map { it.copy(close = it.close * (if (it.t >= tag("2026-07-01")) 1.1 else 1.0)) }
        val r = Analysis.savingsPlan(ang, 100.0, tag("2026-06-01"), priceNow = null, now = tag("2026-08-10"), zone = zone, roh = roh)!!
        assertEquals(300.0, r.invested, 1e-9)
        // 1 + 2 + 1 echte Stuecke bei 300 Euro: durchschnittlich 75
        assertEquals(75.0, r.averageCost, 1e-9)
        assertEquals(4.0, r.kaufStueck, 1e-9)
    }

    @Test fun festerZeitraumBeginntAmTagesanfangUndNimmtTokioMit() {
        val jetzt = tag("2026-12-02") + 5 * 3_600_000L + 31 * 60_000L
        val beginn = RueckblickZeitraum.beginn(0L, jetzt, 1826, null)
        // 02.12.2021 0:00 UTC: die Tokioter Kerze vom 02.12. (0:00 UTC) liegt nicht davor
        assertEquals(tag("2021-12-02"), beginn)
        val tokio = listOf(kerze("2021-12-02", 20.0), kerze("2021-12-03", 21.0))
        assertEquals(tag("2021-12-02"), Analysis.closeFrom(tokio, beginn)!!.t)
    }

    // ------------------------------------------------------------------ Verflechtungen

    @Test fun zweckgesellschaftenFuerAnleihenWerdenErkannt() {
        assertTrue(NetzBasis.istZweckgesellschaft("Alpha Auto Loan Extended Note Trust 2026-1"))
        assertTrue(NetzBasis.istZweckgesellschaft("Beta UK 2 plc"))
        assertTrue(NetzBasis.istZweckgesellschaft("Gamma Lease Trust 2024-A"))
        assertTrue(NetzBasis.istZweckgesellschaft("Delta Credit Receivables LLC"))
        assertFalse(NetzBasis.istZweckgesellschaft("Alpha Motor Corporation"))
        assertFalse(NetzBasis.istZweckgesellschaft("Beta Financial Services Corp."))
        assertFalse(NetzBasis.istZweckgesellschaft("Gamma Trust Bank"))
    }

    @Test fun listeMitDenselbenFirmenAlsKundenUndLieferantenIstEineSammelliste() {
        val namen = (1..10).map { "Firma $it" }
        val beide = namen.map { Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, "") } + namen.map { Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, it, "") }
        assertTrue(Lieferketten.sammelliste(beide))
        // Nur wenige gleiche Namen, oder verschiedene Seiten: echte Beziehungen
        val kurz = namen.take(4).flatMap { listOf(Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, ""), Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, it, "")) }
        assertFalse(Lieferketten.sammelliste(kurz))
        val verschieden = namen.map { Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, "") } + listOf(Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, "Andere", ""))
        assertFalse(Lieferketten.sammelliste(verschieden))
    }
}
