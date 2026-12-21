package app.tryfolio.engine

import app.tryfolio.FinderOhneAntwort
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.FinderStand
import app.tryfolio.i18n.Runde4Texte
import app.tryfolio.market.EinmalHolen
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

// corrections after the fourth test round (0.81): fetch of cookie and crumb (no endless waiting), implausible model values,
// implausible insider filings, small calculations and texts.
class Fassung081Runde4Test {

    // ------------------------------------------------------------ finding 235: one fetch for all, without deadlock

    @Test fun einerHoltDieUebrigenWartenAufSeinErgebnis() = runBlocking {
        val aufrufe = AtomicInteger()
        val h = EinmalHolen<String> { aufrufe.incrementAndGet(); delay(150); "crumb" }
        val r = (1..20).map { async(Dispatchers.Default) { h.hole() } }.awaitAll()
        assertEquals(1, aufrufe.get())
        assertTrue(r.all { it == "crumb" })
        // no further fetch afterwards
        assertEquals("crumb", h.hole())
        assertEquals(1, aufrufe.get())
    }

    @Test fun fehlschlagGiltFuerAlleWartendenUndDerNaechsteVersuchtNeu() = runBlocking {
        val aufrufe = AtomicInteger()
        val h = EinmalHolen<String> { aufrufe.incrementAndGet(); delay(300); null }
        // ten calls during a hanging fetch: one attempt, not ten in a row of 300 ms each
        val t0 = System.currentTimeMillis()
        val r = (1..10).map { async(Dispatchers.Default) { h.hole() } }.awaitAll()
        val dauer = System.currentTimeMillis() - t0
        assertTrue(r.all { it == null })
        assertEquals(1, aufrufe.get())
        assertTrue("dauerte $dauer ms", dauer < 1500)
        // a call after the failure tries again
        assertNull(h.hole())
        assertEquals(2, aufrufe.get())
    }

    @Test fun abbruchDesHolendenGibtDieSperreFrei() = runBlocking {
        val n = AtomicInteger()
        val gestartet = CompletableDeferred<Unit>()
        val h = EinmalHolen<String> {
            if (n.incrementAndGet() == 1) { gestartet.complete(Unit); awaitCancellation() } else "ok"
        }
        val erster = launch(Dispatchers.Default) { h.hole() }
        gestartet.await()
        val zweiter = async(Dispatchers.Default) { h.hole() }
        delay(80)
        erster.cancelAndJoin()
        // the waiting one fetches itself; it does not stay in the queue forever
        assertEquals("ok", withTimeout(3_000) { zweiter.await() })
        assertEquals(2, n.get())
    }

    @Test fun verwerfenNurDenGeprueftenWert() = runBlocking {
        val h = EinmalHolen<String> { "neu" }
        assertEquals("neu", h.hole())
        h.verwerfen("alt")
        assertEquals("neu", h.wert)
        h.verwerfen("neu")
        assertNull(h.wert)
    }

    @Test fun finderOhneAntwortTraegtDenAltenStand() {
        assertTrue(FinderOhneAntwort().daten.isEmpty())
        assertTrue(FinderStand.ausfall(5, 0))
        assertFalse(FinderStand.ausfall(5, 1))
        assertFalse(FinderStand.ausfall(0, 0))
    }

    // ------------------------------------------------------------ finding 205: models with nonsensical result

    private fun eingabe(kurs: Double, kgv: Double, buchwert: Double, branche: Double?) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = kurs, kgv = kgv, verlust = false, jahre = emptyList(), aktien = null,
        kasse = null, schulden = null, ekRendite = null, buchwertJeAktie = buchwert, dividendenrendite = 0.0, ausschuettung = 0.0,
        dividendenrendite5J = 0.0, beta = null, risikofrei = 4.0, anleihezins = 4.5, lynch = null, brancheKgv = branche,
    )

    @Test fun teslaMitKgv225GibtKeinKurszielVon27Dollar() {
        // price 382 $, EPS about 1.70 $: Graham number and industry P/E lie far below a twentieth to a tenth of the price
        val erg = Bewertungsmodelle.alle(eingabe(382.0, 225.0, 21.0, 25.0))
        val graham = erg.first { it.modell == Bewertungsmodelle.Modell.GRAHAM_ZAHL }
        val branche = erg.first { it.modell == Bewertungsmodelle.Modell.KGV_BRANCHE }
        for (e in listOf(graham, branche)) {
            assertFalse(e.modell.name, e.anwendbar)
            assertNull(e.modell.name, e.wertJeAktie)
            assertEquals(Bewertungsmodelle.Grund.UNPLAUSIBEL, e.grund)
        }
        // none of it counts in median and rating
        assertTrue(Bewertungsmodelle.werte(erg).isEmpty())
        assertNull(Bewertungsmodelle.gesamt(erg, 382.0))
    }

    @Test fun gameStopBleibtMitSeinenWertenInDerSpanne() {
        // price 25.63 $, EPS 1 $: values around 15 $ lie at 0.6 times the price
        val erg = Bewertungsmodelle.alle(eingabe(25.63, 25.63, 10.0, 15.0))
        val g = Bewertungsmodelle.gesamt(erg, 25.63)
        // two models no longer carry a verdict (at least three)
        assertNull(g)
        assertEquals(2, Bewertungsmodelle.werte(erg).size)
        assertEquals(15.0, Bewertungsmodelle.werte(erg).average(), 0.5)
    }

    @Test fun plausibilitaetGrenzen() {
        assertFalse(Bewertungsmodelle.plausibel(7.21, 382.0))
        assertFalse(Bewertungsmodelle.plausibel(27.57, 382.0))
        assertTrue(Bewertungsmodelle.plausibel(18.26, 25.63))
        assertTrue(Bewertungsmodelle.plausibel(9.13, 25.63))
        // exactly five times still counts, above it does not
        assertTrue(Bewertungsmodelle.plausibel(500.0, 100.0))
        assertTrue(Bewertungsmodelle.plausibel(20.0, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(500.1, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(19.9, 100.0))
        // without price there is nothing to check; a value up to zero is never plausible
        assertTrue(Bewertungsmodelle.plausibel(5.0, null))
        assertFalse(Bewertungsmodelle.plausibel(0.0, 100.0))
    }

    @Test fun fairerWertDerWachstumsrechnungBeiKgv225IstUnplausibel() {
        // no earnings growth, P/E 225, target P/E 15 or 10: the value lies far below a fifth of the price
        for (ziel in listOf(15.0, 10.0)) {
            val fair = Bewertungsblick.fairerWert(382.0, 225.0, 0.0, ziel)
            assertNotNull(fair)
            assertFalse(Bewertungsmodelle.plausibel(fair!!, 382.0))
        }
        // a proper case stays
        val fair = Bewertungsblick.fairerWert(100.0, 20.0, 8.0, 15.0)
        assertTrue(Bewertungsmodelle.plausibel(fair!!, 100.0))
    }

    // ------------------------------------------------------------ finding 250: absurd insider sums

    private fun meldung(wert: Double, kauf: Boolean = true, k: String = "LONA") = SecInsider.Geschaeft(
        a = "a-$k-$wert-$kauf", k = k, e = "Firma $k", p = "Person", kauf = kauf, d = "2026-11-01", n = 1000.0, preis = wert / 1000.0, wert = wert,
    )

    @Test fun kaufUeberFuenfMilliardenZaehltNirgends() {
        val absurd = meldung(9.92e9)
        assertTrue(absurd.unplausibel)
        val firmen = SecInsider.firmen(listOf(absurd, meldung(50_000.0, k = "ABC")), "2026-10-01")
        assertEquals(listOf("ABC"), firmen.map { it.kuerzel })
        assertNull(SecInsider.trend(listOf(absurd), "2026-10-01"))
    }

    @Test fun summeUeberDemMarktwertIstUnplausibel() {
        // 3 billion dollars with 200 million market value; a purchase of 1 million with 500 million stays
        assertTrue(SecInsider.unplausibel(3e9, 2e8))
        assertFalse(SecInsider.unplausibel(1e6, 5e8))
        // without market value only the upper limit applies
        assertFalse(SecInsider.unplausibel(3e9, null))
        assertTrue(SecInsider.unplausibel(5.1e9, null))
        assertFalse(SecInsider.unplausibel(4.9e9, 0.0))
    }

    @Test fun geplanteVerkaeufeOhneUnplausibleBetraege() {
        val l = listOf(meldung(1e6, kauf = false).copy(plan = true), meldung(9e9, kauf = false).copy(plan = true))
        // the absurd sale does not distort the share of the plans
        assertEquals(1.0, Signale.planAnteil(l)!!, 1e-9)
    }

    // ------------------------------------------------------------ small calculations

    @Test fun trennpunktNurMitHandelszeiten() {
        assertEquals("Live", Runde4Logik.mitLive("", "Live"))
        assertEquals("Live", Runde4Logik.mitLive("  ", "Live"))
        assertEquals("Börse offen  Live", Runde4Logik.mitLive("Börse offen", "Live"))
        assertEquals("Börse offen", Runde4Logik.mitLive("Börse offen", ""))
    }

    @Test fun pencesindPfund() {
        assertEquals(12.5 to "GBP", Runde4Logik.pfund(1250.0, "GBX"))
        assertEquals(12.5 to "GBP", Runde4Logik.pfund(1250.0, "GBp"))
        assertEquals(27.04 to "EUR", Runde4Logik.pfund(27.04, "EUR"))
    }

    @Test fun anteileErgebenGenauHundert() {
        // sectors of the suggested portfolio from the test: 20 + 20 + 16 + 15 + 15 + 10 + 5 = 101
        val roh = listOf(0.20, 0.20, 0.16, 0.15, 0.15, 0.10, 0.05)
        val p = Runde4Logik.auf100(roh)
        assertEquals(100, p.sum())
        assertEquals(roh.size, p.size)
        // the order stays, the largest share stays the largest
        assertEquals(p.max(), p[0])
        assertEquals(listOf(0, 0), Runde4Logik.auf100(listOf(0.0, 0.0)))
        assertEquals(emptyList<Int>(), Runde4Logik.auf100(emptyList()))
        assertEquals(100, Runde4Logik.auf100(listOf(1.0, 1.0, 1.0)).sum())
    }

    // ------------------------------------------------------------ finding addendum 3: current price as provisional end point

    @Test fun laufenderKursNurBeiOffenerBoerseUndInMehrtagesZeitraeumen() {
        val min = 60_000L
        val start = 1_000_000_000_000L
        fun k(i: Int, c: Double) = Candle(start + i * 2 * min, c, c, c, c)
        val serie = Series(listOf(k(0, 100.0), k(1, 101.0), k(2, 102.0)), start - 60 * min, start + 600 * min)
        val t = start + 10 * min
        val q = Quote(symbol = "X", name = "X", price = 103.5, marketTime = t, updatedAt = t)
        assertEquals(4, LivePunkt.anhaengen(serie, q, t + 1000).size)
        // market closed: the series stays as it is
        assertEquals(3, LivePunkt.anhaengen(serie, q, t + 1000, offen = false).size)
        // the day's trading window is over: no point in the day chart, in multi-day periods there is (no daily window applies there)
        val spaet = Series(serie.candles, start - 60 * min, start + 3 * min)
        assertEquals(3, LivePunkt.anhaengen(spaet, q, t + 1000).size)
        val punkt = LivePunkt.anhaengen(spaet, q, t + 1000, mehrtaegig = true)
        assertEquals(4, punkt.size)
        assertEquals(103.5, punkt.last().close, 1e-9)
        // high and low of the display see the point: the high of the curve is now the current price
        assertEquals(103.5, punkt.maxOf { it.high }, 1e-9)
        // a price that is not newer than the last point changes nothing
        val alt = Quote(symbol = "X", name = "X", price = 99.0, marketTime = start, updatedAt = start)
        assertEquals(3, LivePunkt.anhaengen(serie, alt, t, mehrtaegig = true).size)
    }

    // ------------------------------------------------------------ Texts

    @Test fun texteInBeidenSprachen() {
        assertEquals(Runde4Texte.schluessel(true), Runde4Texte.schluessel(false))
        for (k in Runde4Texte.schluessel(true)) for (d in listOf(true, false)) {
            val text = Runde4Texte.text(d, k, "1", "2", "3")
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", ";", "…", "?").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }

    @Test fun tauschmeldungNenntBetragMengeUndKurs() {
        assertEquals("Getauscht: 909,58 € gegen 999,85 USD, Kurs 1,0992", Runde4Texte.text(true, "fx.getauscht", "909,58 €", "999,85 USD", "1,0992"))
        assertEquals("Swapped: 909.58 € for 999.85 USD, rate 1.0992", Runde4Texte.text(false, "fx.getauscht", "909.58 €", "999.85 USD", "1.0992"))
    }
}
