package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.data.ValuedPosition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

// [0.90] Kaufwert in der Anzeigewaehrung mit dem Wechselkurs vom Kauftag.
class Fassung090KauftagKursTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun kerze(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Tag 0 bis 10: 1,05 am Tag 0 bis 4, 1,10 ab Tag 5 bis 9, 1,15 am Tag 10 (heute)
    private val verlauf = (0L..10L).map { kerze(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    private fun position(vararg lots: Lot, qty: Double = lots.sumOf { it.qty }, avg: Double = lots.sumOf { it.qty * it.price } / qty) =
        Position(key = "SAP.DE", name = "SAP", symbol = "SAP.DE", qty = qty, avgPrice = avg, openedAt = lots.first().ts, lots = lots.toList())

    @After fun zurueck() = KaufTagKurs.leeren()

    private fun usdAnzeige() {
        KaufTagKurs.setzen("USD", verlauf)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
    }

    @Test fun euroAktieInDollarNimmtKursVomKauftag() {
        usdAnzeige()
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0, prevPrice = 100.0)
        // Kaufwert in Dollar: 10 x 100 x 1,05; Kurs heute 1,15
        assertEquals(1050.0, vp.invested * 1.15, 1e-6)
        // Aktie unveraendert bei 100 Euro: in Dollar 1150 gegen 1050 gekauft, Ergebnis +100 Dollar (+9,52 %), nicht 0
        assertEquals(100.0, vp.profit * 1.15, 1e-6)
        assertEquals(100.0 / 1050.0 * 100.0, vp.profitPct, 1e-6)
    }

    @Test fun ohneVerlaufGiltDerKursVonHeute() {
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0, prevPrice = 100.0)
        assertEquals(1000.0, vp.invested, 1e-9)
        assertEquals(0.0, vp.profit, 1e-9)
    }

    @Test fun euroAnzeigeUnveraendert() {
        KaufTagKurs.setzen("USD", verlauf)
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        assertEquals(1.0, KaufTagKurs.faktor(p), 0.0)
        assertEquals(1000.0, ValuedPosition(p, 100.0, 100.0).invested, 1e-9)
    }

    @Test fun dollarAktieInDollarBleibtBeimDollarKaufpreis() {
        usdAnzeige()
        // 100 Dollar je Stueck bei 1,05 Dollar je Euro gekauft: in Euro gebucht 95,238
        val p = position(Lot(10.0, 100.0 / 1.05, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0 / 1.15, prevPrice = 100.0 / 1.15)
        assertEquals(1000.0, vp.invested * 1.15, 1e-6)
        // Kurs in Dollar unveraendert: Ergebnis 0
        assertEquals(0.0, vp.profit * 1.15, 1e-6)
    }

    @Test fun mehrereKaeufeJeKaufUmgerechnet() {
        usdAnzeige()
        val p = position(Lot(10.0, 100.0, t0 + 1 * tag), Lot(5.0, 120.0, t0 + 7 * tag))
        // 10 x 100 x 1,05 + 5 x 120 x 1,10
        assertEquals(1050.0 + 660.0, KaufTagKurs.kaufwertInAnzeige(p.lots, Portfolioverlaufkarte(), 1.15), 1e-6)
        assertEquals(1710.0, ValuedPosition(p, 110.0, 110.0).invested * 1.15, 1e-6)
    }

    @Test fun wochenendeNimmtLetztenHandelstagDavor() {
        // Tage 0 bis 3 und 5 bis 10: Tag 4 fehlt, am Tag 4 gilt der Kurs von Tag 3
        val luecke = verlauf.filter { it.t != t0 + 4 * tag }.map { if (it.t == t0 + 3 * tag) it.copy(close = 1.02) else it }
        val karte = app.tryfolio.market.Portfolioverlauf.karte(luecke)
        assertEquals(1.02, KaufTagKurs.kursAm(karte, t0 + 4 * tag + 3_600_000L)!!, 1e-12)
    }

    @Test fun kaufHeuteUndVorDerReiheUndOhneZeit() {
        val karte = app.tryfolio.market.Portfolioverlauf.karte(verlauf)
        // Kauf am letzten Tag der Reihe: Kurs von heute, kein Faktor
        assertEquals(1.0, KaufTagKurs.faktor(listOf(Lot(1.0, 100.0, t0 + 10 * tag + 1000)), karte, 1.15), 1e-12)
        // Kauf vor Beginn der Reihe: erster Kurs
        assertEquals(1.05 / 1.15, KaufTagKurs.faktor(listOf(Lot(1.0, 100.0, t0 - 400 * tag)), karte, 1.15), 1e-12)
        // Kauf ohne Zeitpunkt (aeltere Staende): Kurs von heute
        assertEquals(1.0, KaufTagKurs.faktor(listOf(Lot(1.0, 100.0, 0L)), karte, 1.15), 1e-12)
        // kaputter Kurs von heute: keine Aenderung
        assertEquals(1.0, KaufTagKurs.faktor(listOf(Lot(1.0, 100.0, t0)), karte, 0.0), 1e-12)
    }

    @Test fun ohneLotsGiltDerEinstandAlsEinKauf() {
        usdAnzeige()
        val p = Position(key = "A", name = "A", symbol = "A", qty = 4.0, avgPrice = 50.0, openedAt = t0 + 6 * tag)
        assertEquals(4 * 50.0 * 1.10, ValuedPosition(p, 50.0, 50.0).invested * 1.15, 1e-6)
    }

    private fun Portfolioverlaufkarte() = app.tryfolio.market.Portfolioverlauf.karte(verlauf)
}
