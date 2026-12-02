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

// Korrekturen nach der vierten Testrunde (0.81): Abruf von Cookie und crumb (kein Warten ohne Ende), unplausible Modellwerte,
// unplausible Insidermeldungen, kleine Rechnungen und Texte.
class Fassung081Runde4Test {

    // ------------------------------------------------------------ Befund 235: ein Abruf fuer alle, ohne Deadlock

    @Test fun einerHoltDieUebrigenWartenAufSeinErgebnis() = runBlocking {
        val aufrufe = AtomicInteger()
        val h = EinmalHolen<String> { aufrufe.incrementAndGet(); delay(150); "crumb" }
        val r = (1..20).map { async(Dispatchers.Default) { h.hole() } }.awaitAll()
        assertEquals(1, aufrufe.get())
        assertTrue(r.all { it == "crumb" })
        // Danach kein weiterer Abruf
        assertEquals("crumb", h.hole())
        assertEquals(1, aufrufe.get())
    }

    @Test fun fehlschlagGiltFuerAlleWartendenUndDerNaechsteVersuchtNeu() = runBlocking {
        val aufrufe = AtomicInteger()
        val h = EinmalHolen<String> { aufrufe.incrementAndGet(); delay(300); null }
        // Zehn Aufrufe waehrend eines haengenden Abrufs: ein Versuch, nicht zehn nacheinander mit je 300 ms
        val t0 = System.currentTimeMillis()
        val r = (1..10).map { async(Dispatchers.Default) { h.hole() } }.awaitAll()
        val dauer = System.currentTimeMillis() - t0
        assertTrue(r.all { it == null })
        assertEquals(1, aufrufe.get())
        assertTrue("dauerte $dauer ms", dauer < 1500)
        // Ein Aufruf nach dem Fehlschlag versucht es neu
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
        // Der Wartende holt selbst; er bleibt nicht fuer immer in der Schlange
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

    // ------------------------------------------------------------ Befund 205: Modelle mit unsinnigem Ergebnis

    private fun eingabe(kurs: Double, kgv: Double, buchwert: Double, branche: Double?) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = kurs, kgv = kgv, verlust = false, jahre = emptyList(), aktien = null,
        kasse = null, schulden = null, ekRendite = null, buchwertJeAktie = buchwert, dividendenrendite = 0.0, ausschuettung = 0.0,
        dividendenrendite5J = 0.0, beta = null, risikofrei = 4.0, anleihezins = 4.5, lynch = null, brancheKgv = branche,
    )

    @Test fun teslaMitKgv225GibtKeinKurszielVon27Dollar() {
        // Kurs 382 $, Gewinn je Aktie etwa 1,70 $: Graham-Zahl und Branchen-KGV liegen weit unter einem Zwanzigstel bis Zehntel des Kurses
        val erg = Bewertungsmodelle.alle(eingabe(382.0, 225.0, 21.0, 25.0))
        val graham = erg.first { it.modell == Bewertungsmodelle.Modell.GRAHAM_ZAHL }
        val branche = erg.first { it.modell == Bewertungsmodelle.Modell.KGV_BRANCHE }
        for (e in listOf(graham, branche)) {
            assertFalse(e.modell.name, e.anwendbar)
            assertNull(e.modell.name, e.wertJeAktie)
            assertEquals(Bewertungsmodelle.Grund.UNPLAUSIBEL, e.grund)
        }
        // Nichts davon zaehlt in Median und Einstufung
        assertTrue(Bewertungsmodelle.werte(erg).isEmpty())
        assertNull(Bewertungsmodelle.gesamt(erg, 382.0))
    }

    @Test fun gameStopBleibtMitSeinenWertenInDerSpanne() {
        // Kurs 25,63 $, Gewinn je Aktie 1 $: Werte um 15 $ liegen beim 0,6-Fachen des Kurses
        val erg = Bewertungsmodelle.alle(eingabe(25.63, 25.63, 10.0, 15.0))
        val g = Bewertungsmodelle.gesamt(erg, 25.63)
        // Zwei Modelle tragen kein Urteil mehr (mindestens drei)
        assertNull(g)
        assertEquals(2, Bewertungsmodelle.werte(erg).size)
        assertEquals(15.0, Bewertungsmodelle.werte(erg).average(), 0.5)
    }

    @Test fun plausibilitaetGrenzen() {
        assertFalse(Bewertungsmodelle.plausibel(7.21, 382.0))
        assertFalse(Bewertungsmodelle.plausibel(27.57, 382.0))
        assertTrue(Bewertungsmodelle.plausibel(18.26, 25.63))
        assertTrue(Bewertungsmodelle.plausibel(9.13, 25.63))
        // Genau das Fuenffache zaehlt noch, darueber nicht
        assertTrue(Bewertungsmodelle.plausibel(500.0, 100.0))
        assertTrue(Bewertungsmodelle.plausibel(20.0, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(500.1, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(19.9, 100.0))
        // Ohne Kurs gibt es nichts zu pruefen; ein Wert bis null ist nie plausibel
        assertTrue(Bewertungsmodelle.plausibel(5.0, null))
        assertFalse(Bewertungsmodelle.plausibel(0.0, 100.0))
    }

    @Test fun fairerWertDerWachstumsrechnungBeiKgv225IstUnplausibel() {
        // Kein Gewinnwachstum, KGV 225, Ziel-KGV 15 oder 10: der Wert liegt weit unter einem Fuenftel des Kurses
        for (ziel in listOf(15.0, 10.0)) {
            val fair = Bewertungsblick.fairerWert(382.0, 225.0, 0.0, ziel)
            assertNotNull(fair)
            assertFalse(Bewertungsmodelle.plausibel(fair!!, 382.0))
        }
        // Ein ordentlicher Fall bleibt stehen
        val fair = Bewertungsblick.fairerWert(100.0, 20.0, 8.0, 15.0)
        assertTrue(Bewertungsmodelle.plausibel(fair!!, 100.0))
    }

    // ------------------------------------------------------------ Befund 250: absurde Insidersummen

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
        // 3 Mrd. Dollar bei 200 Mio. Marktwert; ein Kauf von 1 Mio. bei 500 Mio. bleibt
        assertTrue(SecInsider.unplausibel(3e9, 2e8))
        assertFalse(SecInsider.unplausibel(1e6, 5e8))
        // Ohne Marktwert gilt nur die Obergrenze
        assertFalse(SecInsider.unplausibel(3e9, null))
        assertTrue(SecInsider.unplausibel(5.1e9, null))
        assertFalse(SecInsider.unplausibel(4.9e9, 0.0))
    }

    @Test fun geplanteVerkaeufeOhneUnplausibleBetraege() {
        val l = listOf(meldung(1e6, kauf = false).copy(plan = true), meldung(9e9, kauf = false).copy(plan = true))
        // Der absurde Verkauf verfaelscht den Anteil der Plaene nicht
        assertEquals(1.0, Signale.planAnteil(l)!!, 1e-9)
    }

    // ------------------------------------------------------------ Kleine Rechnungen

    @Test fun trennpunktNurMitHandelszeiten() {
        assertEquals("Live", Runde4Logik.mitLive("", "Live"))
        assertEquals("Live", Runde4Logik.mitLive("  ", "Live"))
        assertEquals("Börse offen · Live", Runde4Logik.mitLive("Börse offen", "Live"))
        assertEquals("Börse offen", Runde4Logik.mitLive("Börse offen", ""))
    }

    @Test fun pencesindPfund() {
        assertEquals(12.5 to "GBP", Runde4Logik.pfund(1250.0, "GBX"))
        assertEquals(12.5 to "GBP", Runde4Logik.pfund(1250.0, "GBp"))
        assertEquals(27.04 to "EUR", Runde4Logik.pfund(27.04, "EUR"))
    }

    @Test fun anteileErgebenGenauHundert() {
        // Sektoren des Vorschlagsdepots aus dem Test: 20 + 20 + 16 + 15 + 15 + 10 + 5 = 101
        val roh = listOf(0.20, 0.20, 0.16, 0.15, 0.15, 0.10, 0.05)
        val p = Runde4Logik.auf100(roh)
        assertEquals(100, p.sum())
        assertEquals(roh.size, p.size)
        // Die Reihenfolge bleibt, der groesste Anteil bleibt der groesste
        assertEquals(p.max(), p[0])
        assertEquals(listOf(0, 0), Runde4Logik.auf100(listOf(0.0, 0.0)))
        assertEquals(emptyList<Int>(), Runde4Logik.auf100(emptyList()))
        assertEquals(100, Runde4Logik.auf100(listOf(1.0, 1.0, 1.0)).sum())
    }

    // ------------------------------------------------------------ Befund Zusatz 3: laufender Kurs als vorlaeufiger Endpunkt

    @Test fun laufenderKursNurBeiOffenerBoerseUndInMehrtagesZeitraeumen() {
        val min = 60_000L
        val start = 1_000_000_000_000L
        fun k(i: Int, c: Double) = Candle(start + i * 2 * min, c, c, c, c)
        val serie = Series(listOf(k(0, 100.0), k(1, 101.0), k(2, 102.0)), start - 60 * min, start + 600 * min)
        val t = start + 10 * min
        val q = Quote(symbol = "X", name = "X", price = 103.5, marketTime = t, updatedAt = t)
        assertEquals(4, LivePunkt.anhaengen(serie, q, t + 1000).size)
        // Boerse zu: die Reihe bleibt, wie sie ist
        assertEquals(3, LivePunkt.anhaengen(serie, q, t + 1000, offen = false).size)
        // Handelsfenster des Tags vorbei: im Tageschart kein Punkt, in mehrtaegigen Zeitraeumen schon (dort gilt kein Fenster des Tags)
        val spaet = Series(serie.candles, start - 60 * min, start + 3 * min)
        assertEquals(3, LivePunkt.anhaengen(spaet, q, t + 1000).size)
        val punkt = LivePunkt.anhaengen(spaet, q, t + 1000, mehrtaegig = true)
        assertEquals(4, punkt.size)
        assertEquals(103.5, punkt.last().close, 1e-9)
        // Hoch und Tief der Anzeige sehen den Punkt: das Hoch der Kurve ist jetzt der laufende Kurs
        assertEquals(103.5, punkt.maxOf { it.high }, 1e-9)
        // Ein Kurs, der nicht neuer ist als der letzte Punkt, aendert nichts
        val alt = Quote(symbol = "X", name = "X", price = 99.0, marketTime = start, updatedAt = start)
        assertEquals(3, LivePunkt.anhaengen(serie, alt, t, mehrtaegig = true).size)
    }

    // ------------------------------------------------------------ Texte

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
