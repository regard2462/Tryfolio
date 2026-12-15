package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Rechenfehler aus der Pruefung durch einen externen Pruefer, je Fall von Hand gerechnet.
class Fassung082GeminiPruefungTest {

    private fun kerze(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private fun eingabe(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 5.0, aktien: Double? = 400.0, kurse: List<Candle> = emptyList(),
        splits: List<Splits.Split> = emptyList(), dividende: Double = 0.0, dividendeJeAktie: Double? = null, dividende5J: Double = 0.0,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.NORMAL, kurs = kurs, kgv = 20.0, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null,
        ekRendite = null, buchwertJeAktie = null, dividendenrendite = dividende, ausschuettung = 0.0, dividendenrendite5J = dividende5J,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, kursHistorie = kurse, splits = splits, dividendeJeAktie = dividendeJeAktie,
    )

    // Black-Scholes mit Dividendenrendite: s = k = 100, t = 1, vol 0,2, r 5 %, q 3 %.
    // d1 = (0 + (0,05 - 0,03 + 0,02) * 1) / 0,2 = 0,2, d2 = 0. Call = 100 * e^-0,03 * N(0,2) - 100 * e^-0,05 * 0,5 = 56,214 - 47,561 = 8,653.
    // Put-Call-Parität: Call - Put = 100 * e^-0,03 - 100 * e^-0,05 = 97,0446 - 95,1229 = 1,9216.
    @Test fun blackScholesMitDividende() {
        val c = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05, 0.03)
        val p = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, false, 0.05, 0.03)
        assertEquals(8.653, c.price, 0.01)
        assertEquals(1.92161, c.price - p.price, 1e-5)
        // Delta des Calls: e^-0,03 * N(0,2) = 0,9704 * 0,5793 = 0,5622
        assertEquals(0.5622, c.delta, 1e-3)
        // Ohne Dividende bleibt alles wie vorher
        val alt = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05)
        val null0 = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05, 0.0)
        assertEquals(alt.price, null0.price, 0.0)
        assertEquals(10.4506, alt.price, 1e-3)
        // Eine Dividende senkt den Call und hebt den Put
        assertTrue(c.price < alt.price)
        assertTrue(p.price > Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, false, 0.05).price)
    }

    // Der Kontraktfaktor 100 steckt in der Stueckzahl der Teile: ein Kontrakt zu 5,00 kostet 500,00.
    @Test fun kaufblattKontraktFaktor() {
        assertEquals(100, OptionsrechnerPlan.STUECK_JE_KONTRAKT)
        val plan = OptionsrechnerPlan.plan(
            listOf(Optionsrechner.Bein(Optionsrechner.Art.CALL, 1, 100.0, 5.0, 0.3)), 4_000_000_000L, 0L, true,
        ) as OptionsrechnerPlan.Plan.Kaufbar
        assertEquals(100, plan.teile.single().stueck)
        assertEquals(500.0, plan.teile.single().stueck * plan.teile.single().preis, 1e-9)
    }

    // Gordon: Dividende je Aktie 2,00, Kosten 7 %, Wachstum auf 4 % begrenzt: 2 * 1,04 / 0,03 = 69,33, unabhaengig vom Kurs.
    @Test fun gordonUnabhaengigVomKurs() {
        val jahre = listOf(
            Qualitaet.Jahr("2021-12-31", nettogewinn = 100.0), Qualitaet.Jahr("2022-12-31", nettogewinn = 110.0), Qualitaet.Jahr("2023-12-31", nettogewinn = 121.0),
        )
        val a = Bewertungsmodelle.gordon(eingabe(jahre, kurs = 100.0, dividende = 2.0, dividendeJeAktie = 2.0, dividende5J = 2.0))
        val b = Bewertungsmodelle.gordon(eingabe(jahre, kurs = 50.0, dividende = 4.0, dividendeJeAktie = 2.0, dividende5J = 2.0))
        assertEquals(69.333, a.wertJeAktie!!, 1e-3)
        assertEquals(a.wertJeAktie!!, b.wertJeAktie!!, 1e-9)
        // Ohne Angabe der Dividende je Aktie gilt wie bisher Kurs mal Rendite: 100 * 2 % = 2
        val c = Bewertungsmodelle.gordon(eingabe(jahre, kurs = 100.0, dividende = 2.0, dividende5J = 2.0))
        assertEquals(69.333, c.wertJeAktie!!, 1e-3)
    }

    // Split 4:1 nach dem letzten Abschluss. Abschluesse: 100 Aktien (unbereinigt), Kurse rueckwirkend umgerechnet auf 5, heute 400 Aktien.
    // KUV: Boersenwert in heutigen Aktien 5 * 400 = 2000 durch Umsatz 1000 = 2, Wert 2 * 1000 / 400 = 5. EV/EBIT: 2000 / 100 = 20, Wert 20 * 100 / 400 = 5.
    @Test fun historienMultiplesMitSplit() {
        val jahre = (2021..2023).map { Qualitaet.Jahr("$it-12-31", aktien = 100.0, umsatz = 1000.0, ebit = 100.0, gesamtschulden = 0.0, kasse = 0.0) }
        val kurse = (2021..2023).map { kerze("$it-12-31", 5.0) }
        val split = Splits.Split(LocalDate.parse("2024-06-03").toEpochDay() * 86_400_000L, 4.0, 1.0)
        val kuv = Bewertungsmodelle.kuvHistorie(eingabe(jahre, kurse = kurse, splits = listOf(split)))
        assertEquals(5.0, kuv.wertJeAktie!!, 1e-9)
        val ev = Bewertungsmodelle.evEbitHistorie(eingabe(jahre, kurse = kurse, splits = listOf(split)))
        assertEquals(5.0, ev.wertJeAktie!!, 1e-9)
        // Ohne bekannte Splits bleibt es beim Abbruch mit dem Grund SPLIT
        assertEquals(Grund.SPLIT, Bewertungsmodelle.kuvHistorie(eingabe(jahre, kurse = kurse)).grund)
        assertEquals(Grund.SPLIT, Bewertungsmodelle.evEbitHistorie(eingabe(jahre, kurse = kurse)).grund)
        // Ein Split, der die Zahlen nicht erklaert (2:1 statt 4:1), bleibt ungeklaert
        val falsch = Splits.Split(split.t, 2.0, 1.0)
        assertEquals(Grund.SPLIT, Bewertungsmodelle.kuvHistorie(eingabe(jahre, kurse = kurse, splits = listOf(falsch))).grund)
    }

    // Fairer Wert mit Dividenden: Gewinn 10, Kurs 100, Wachstum 0, zwei Jahre, KGV 10, Anspruch 10 %, Rendite 5 %: d = 5 je Jahr.
    // Fair = 100 / 1,21 + 5 / 1,1 + 5 / 1,21 = 82,6446 + 4,5455 + 4,1322 = 91,3223. Rendite: 5 / 1,05 + 105 / 1,05^2 = 100.
    @Test fun fairerWertMitDividende() {
        val f = Analysis.fairValue(10.0, 100.0, 0.0, 2, 10.0, 10.0, 5.0)!!
        assertEquals(91.3223, f.fair, 1e-3)
        assertEquals(5.0, f.impliedReturn, 1e-6)
        assertEquals(10.0, f.dividenden, 1e-9)
        // Ohne Dividende wie bisher: 100 / 1,21 = 82,6446, Rendite 0 %
        val o = Analysis.fairValue(10.0, 100.0, 0.0, 2, 10.0, 10.0)!!
        assertEquals(82.6446, o.fair, 1e-3)
        assertEquals(0.0, o.impliedReturn, 1e-9)
    }

    // Zinsdeckung: nur eine ausdrueckliche Null ist "kein Zinsaufwand", fehlende Angabe nicht.
    @Test fun zinsFrei() {
        assertTrue(Kapitalkennzahlen.zinsFrei(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = 0.0)))
        assertFalse(Kapitalkennzahlen.zinsFrei(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = null)))
        assertFalse(Kapitalkennzahlen.zinsFrei(Qualitaet.Jahr("2023-12-31", ebit = -5.0, zinsaufwand = 0.0)))
        assertNull(Kapitalkennzahlen.zinsdeckung(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = 0.0)))
        assertEquals(10.0, Kapitalkennzahlen.zinsdeckung(Qualitaet.Jahr("2023-12-31", ebit = 100.0, zinsaufwand = 10.0))!!, 1e-9)
    }

    // Backtest: zwei Werte zu 50/50, Wert B steigt nach 20 Tagen von 100 auf 200, monatlich umgeschichtet, Gebuehr 10 je Order.
    // Nach den Kosten bleibt weniger zum Anlegen: Summe der protokollierten Betraege ist minus die Kosten (vorher null).
    @Test fun backtestProtokollNachKosten() {
        val tag = PortfolioBacktest.TAG
        val von = LocalDate.parse("2023-01-01").toEpochDay()
        val a = (0..90).map { (von + it) * tag to 100.0 }
        val b = (0..90).map { (von + it) * tag to if (it < 20) 100.0 else 200.0 }
        val e = PortfolioBacktest.rechnen(
            PortfolioBacktest.Eingabe(listOf(a, b), listOf(0.5, 0.5), PortfolioBacktest.Regel(PortfolioBacktest.Takt.MONATLICH), kosten = PortfolioBacktest.Kosten(0.0, 10.0)),
        )!!
        val um = e.geschaefte.filter { it.umschichtung }
        assertTrue(um.isNotEmpty())
        assertEquals(-um.sumOf { it.kosten }, um.sumOf { it.betrag }, 1e-6)
    }
}
