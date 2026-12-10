package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.i18n.Runde10aTexte
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

// Runde 10, Teil a: Datum vor 1970, Suchbegriffe, Alltagsnamen, Beschriftungsorte, Handelsplaetze, Sicherheitsmarge im Satz,
// thesaurierende ETFs, Anbietername in Quellenzeilen, Fondsnamen, Heatmap ohne Kurs, Rueckblick gegen den Markt.
class Fassung081Runde10aTest {

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde10aTexte.schluessel(true), Runde10aTexte.schluessel(false))
        for (k in Runde10aTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde10aTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
        assertEquals("Zuletzt 2024: 7,7 Mio. $", Runde10aTexte.text(true, "sg.zuletzt", "2024", "7,7 Mio. $"))
    }

    @Test fun datumVor1970BleibtEinKalendertag() {
        val ms = Runde10a.isoTagMittag("1968-07-18")
        assertNotNull(ms)
        assertTrue(ms!! < 0)
        val tag = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
        assertEquals("1968-07-18", tag)
        // in jeder Zeitzone derselbe Tag (Mittag UTC)
        assertEquals("1968-07-18", Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("America/Los_Angeles")).toLocalDate().toString())
        assertNull(Runde10a.isoTagMittag("Juli 1968"))
    }

    @Test fun kryptoBegriffeFindenNurMeldungenZumWert() {
        val b = Runde10a.kryptoBegriffe("Bitcoin USD", "BTC-USD")
        assertEquals(listOf("Bitcoin", "\$BTC"), b)
        assertFalse(b.any { Wichtig.trifft("Devisen: Eurokurs gefallen - EZB-Referenzkurs: 1,0968 US-Dollar", it) })
        assertTrue(b.any { Wichtig.trifft("Bitcoin fällt unter 60.000 Dollar", it) })
        assertEquals(listOf("Ethereum", "\$ETH"), Runde10a.kryptoBegriffe("Ethereum", "ETH-USD"))
    }

    @Test fun firmaMitAlltagsnamenBrauchtHinweisAufDasUnternehmen() {
        val begriffe = Wichtig.depotBegriffe(listOf("Whirlpool Corporation"), listOf("WHR"))
        assertTrue(begriffe.any { Wichtig.istAlltagsname(it) })
        assertFalse(WertNachrichten.bezogen("Kevin springt in den Whirlpool", "", begriffe))
        assertFalse(WertNachrichten.bezogen("Tiny House am See mit Whirlpool", "", begriffe))
        assertTrue(WertNachrichten.bezogen("Whirlpool Aktie springt nach Zahlen", "", begriffe))
        assertTrue(WertNachrichten.bezogen("Whirlpool Corporation hebt Prognose an", "", begriffe))
        // andere Namen bleiben unberuehrt
        assertFalse(Wichtig.istAlltagsname("SAP"))
    }

    @Test fun beschriftungenAmLinienendeUeberlagernSichNie() {
        // Enden dicht beieinander, ganz oben am Rand
        val (a, b) = Runde10a.beschriftungOrte(4f, 30f, 6f, 30f, 150f, 3f)
        assertTrue(a >= 0f && b >= 0f)
        assertTrue(kotlin.math.abs(a - b) >= 30f + 3f - 1e-3f)
        // ganz unten
        val (c, d) = Runde10a.beschriftungOrte(149f, 30f, 148f, 30f, 150f, 3f)
        assertTrue(maxOf(c, d) + 30f <= 150f + 1e-3f)
        assertTrue(kotlin.math.abs(c - d) >= 33f - 1e-3f)
        // weit auseinander bleibt mittig am Ende
        val (e, f) = Runde10a.beschriftungOrte(40f, 20f, 100f, 20f, 150f, 3f)
        assertEquals(30f, e, 1e-3f)
        assertEquals(90f, f, 1e-3f)
    }

    @Test fun handelsplatzMitAltemKursIstVeraltet() {
        val tag = 86_400_000L
        val jetzt = 1_800_000_000_000L
        assertTrue(Runde10a.veraltet(jetzt - 45 * tag, jetzt))
        assertFalse(Runde10a.veraltet(jetzt - 2 * tag, jetzt))
        assertFalse(Runde10a.veraltet(0L, jetzt))
    }

    @Test fun sicherheitsmargeWirdAufDenKursBezogen() {
        // Kurs 2,66 mal so hoch wie der Wert: Marge -166 %, der Wert liegt 62 % unter dem Kurs
        assertEquals(-0.624, Runde10a.wertGegenKurs(-1.66)!!, 0.001)
        // Marge 50 %: der Wert ist doppelt so hoch wie der Kurs
        assertEquals(1.0, Runde10a.wertGegenKurs(0.5)!!, 1e-9)
        assertNull(Runde10a.wertGegenKurs(1.0))
        // der Satz nennt nie mehr als 100 % unter dem Kurs
        for (m in listOf(-0.1, -1.0, -5.0, -50.0)) assertTrue(Runde10a.wertGegenKurs(m)!! > -1.0)
    }

    @Test fun thesaurierendeEtfsErkennt() {
        assertTrue(Runde10a.thesauriert("iShares Core S&P 500 UCITS ETF USD (Acc)"))
        assertTrue(Runde10a.thesauriert("Xtrackers MSCI World UCITS ETF 1C Accumulating"))
        assertTrue(Runde10a.thesauriert("DWS Top Dividende thesaurierend"))
        assertFalse(Runde10a.thesauriert("iShares Core S&P 500 UCITS ETF USD (Dist)"))
        assertFalse(Runde10a.thesauriert("SPDR S&P 500 ETF Trust"))
        assertFalse(Runde10a.thesauriert("Accenture"))
    }

    @Test fun quellennameOhneDenAnbieterDerUeberschrift() {
        assertEquals("Märkte", Runde10a.ohneAnbieter("tagesschau.de / Märkte", "tagesschau"))
        assertEquals("Unternehmen", Runde10a.ohneAnbieter("Yahoo Finance / Unternehmen", "Yahoo Finance"))
        assertEquals("Federal Reserve", Runde10a.ohneAnbieter("Federal Reserve", "Notenbanken"))
        assertEquals("CNBC / Märkte", Runde10a.ohneAnbieter("CNBC / Märkte", "Presse"))
    }

    @Test fun fondsnamenSchreibenAbkuerzungenAus() {
        assertEquals("Yieldmax MSTR Option Income Strategy", Runde10a.fondsAbkuerzungen("Yieldmax MSTR Opt Incm Strtgy"))
        assertEquals("YieldMax MSCI Option Inc Strategy", Runde10a.fondsAbkuerzungen("YieldMax MSCI Optn Inc Strg"))
        assertEquals("Apple Inc", Runde10a.fondsAbkuerzungen("Apple Inc"))
    }

    @Test fun heatmapOhneHandelHeuteIstKeinNullProzent() {
        val jetzt = 1_800_000_000_000L
        // Kurs genau auf dem Schluss, Boersenzeit unbekannt: kein Kurs
        assertNull(Runde10a.heatAenderung(Quote("TSLA", price = 400.0, prevClose = 400.0), jetzt))
        // Kurs von heute mit echter Bewegung
        assertEquals(1.0, Runde10a.heatAenderung(Quote("TSLA", price = 404.0, prevClose = 400.0, marketTime = jetzt - 600_000L), jetzt)!!, 1e-9)
        // heute gehandelt und wirklich unveraendert
        // Echter Handel (Umsatz, Hoch und Tief verschieden), Kurs genau am Schluss: 0,0 % ist eine Bewegung
        assertEquals(0.0, Runde10a.heatAenderung(Quote("X", price = 50.0, prevClose = 50.0, marketTime = jetzt - 600_000L, volume = 1000.0, dayHigh = 51.0, dayLow = 49.0), jetzt)!!, 1e-9)
        // Ohne Umsatz heute ist 0,0 % der Platzhalter
        assertNull(Runde10a.heatAenderung(Quote("X", price = 50.0, prevClose = 50.0, marketTime = jetzt - 600_000L), jetzt))
        assertNull(Runde10a.heatAenderung(null, jetzt))
        assertNull(Runde10a.heatAenderung(Quote("X", price = 50.0, prevClose = 0.0), jetzt))
    }

    @Test fun wertDerDeutlichStaerkerAlsDerMarktLief() {
        assertTrue(Runde10a.staerkerAlsMarkt(-3.6, -1.2))
        assertFalse(Runde10a.staerkerAlsMarkt(-1.5, -1.2))
        assertFalse(Runde10a.staerkerAlsMarkt(-2.2, -1.2))
    }

    @Test fun linienNamenGehoerenZuIhrenLinien() {
        assertEquals(listOf(0, 1, 2), Runde10a.untenNamen("adx")!!.map { it.first })
        assertEquals(listOf(0, 1), Runde10a.untenNamen("aroon")!!.map { it.first })
        assertEquals(4, Runde10a.kursNamen("ichimoku")!!.size)
        assertNull(Runde10a.untenNamen("rsi"))
        for ((_, e) in Runde10a.untenNamen("adx")!!) assertTrue(Runde10aTexte.text(true, e).isNotBlank())
        // Anzahl der Linien im Ergebnis deckt die benannten Nummern ab
        val kerzen = (0 until 80).map { i ->
            val c = 100.0 + i % 7 + i * 0.1
            app.tryfolio.data.Candle(i * 86_400_000L, c, c + 1, c - 1, c, 1000.0)
        }
        for (key in listOf("adx", "aroon", "macd", "stoch")) {
            val ind = ChartIndikatoren.Indikator.von(key)!!
            val erg = ChartIndikatoren.rechnen(ind, kerzen) { it / 86_400_000L }
            for ((k, _) in Runde10a.untenNamen(key)!!) assertTrue("$key $k", k < erg.linien.size)
        }
        val ich = ChartIndikatoren.rechnen(ChartIndikatoren.Indikator.ICHIMOKU, kerzen) { it / 86_400_000L }
        for ((k, _) in Runde10a.kursNamen("ichimoku")!!) assertTrue(k < ich.linien.size)
    }
}
