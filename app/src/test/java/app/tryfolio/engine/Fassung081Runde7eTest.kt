package app.tryfolio.engine

import app.tryfolio.i18n.Runde7eTexte
import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.Markterwartung
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.Prognose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 7, second pass (markets, globe, country pages): texts of both languages, weights without rounding remainder,
// German questions of the prediction markets, outcomes, lock-up periods without fixed deadline, foreign scripts, seat as a place, names over time.
class Fassung081Runde7eTest {

    // ------------------------------------------------------------ Texts

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde7eTexte.schluessel(true), Runde7eTexte.schluessel(false))
        for (k in Runde7eTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde7eTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
    }

    // ------------------------------------------------------------ weights

    @Test fun ganzeProzentSummierenSichZuHundert() {
        // 16+16+13+13+11+9+7+4+4+4+4+2 gave a rounded 99
        val anteile = listOf(0.1578, 0.1573, 0.1346, 0.1291, 0.1075, 0.0875, 0.0725, 0.0409, 0.0401, 0.0391, 0.0385, 0.0251)
        val ganz = Runde7eLogik.ganzProzent(anteile)
        assertEquals(100, ganz.sum())
        assertEquals(anteile.size, ganz.size)
        // order and magnitude stay
        assertEquals(15, ganz[0])
        assertEquals(listOf(50, 50), Runde7eLogik.ganzProzent(listOf(0.5, 0.5)))
        assertTrue(Runde7eLogik.ganzProzent(emptyList()).isEmpty())
        assertEquals(listOf(0, 0), Runde7eLogik.ganzProzent(listOf(0.0, 0.0)))
    }

    // ------------------------------------------------------------ prediction markets

    @Test fun wiederkehrendeFragenAufDeutsch() {
        assertEquals("Fed-Entscheidung im Dezember?", PmRegeln.deutsch("Fed Decision in December?"))
        assertEquals("Erhöhung um 25 Basispunkte", PmRegeln.deutsch("25 bps increase"))
        assertEquals("Senkung um 50+ Basispunkte", PmRegeln.deutsch("50+ bps decrease"))
        assertEquals("Keine Änderung", PmRegeln.deutsch("No change"))
        assertEquals("Wie viele Zinssenkungen der Fed gibt es 2026?", PmRegeln.deutsch("How many Fed rate cuts in 2026?"))
        assertEquals("US-Rezession bis Ende 2026?", PmRegeln.deutsch("US recession by end of 2026?"))
        assertEquals("Über 4,5 %", PmRegeln.deutsch("Above 4.5%"))
        assertEquals("Unter 3 %", PmRegeln.deutsch("Below 3%"))
        assertEquals("↑ 90 $", PmRegeln.deutsch("↑ \$90"))
        assertEquals("Schiffsverkehr in der Straße von Hormus normalisiert sich bis zum 31. Dezember?", PmRegeln.deutsch("Strait of Hormuz traffic returns to normal by December 31?"))
        assertEquals("US-Invasion im Iran vor 2027?", PmRegeln.deutsch("Will the U.S. invade Iran before 2027?"))
        assertEquals("AP erklärt einen Sieger der Senatswahl in Alaska bis ...?", PmRegeln.deutsch("AP calls the Alaska Senate race by...?"))
        assertEquals("22. November", PmRegeln.deutsch("November 22"))
        // unknown stays untouched, never a mixed text
        assertNull(PmRegeln.deutsch("Will the Lakers win the title?"))
        assertNull(PmRegeln.deutsch(""))
    }

    private fun markt(titel: String, preis: Double, offen: Boolean = true) = Prognose.Markt(
        Prognose.Quelle.POLYMARKET, titel, titel, titel,
        listOf(Prognose.Seite("Yes", preis, preis, preis), Prognose.Seite("No", 1 - preis, 1 - preis, 1 - preis)),
        null, 1000.0, 0L, offen, gewinner = if (!offen) 0 else null, auszahlung = if (!offen) 1.0 else null,
    )

    private fun ereignis(titel: String, offen: List<Prognose.Markt>, erreicht: List<Prognose.Markt> = emptyList()) = Prognose.Ereignis(
        Prognose.Quelle.POLYMARKET, "x", titel, "", "", "", "", 1000.0, 0.0, 0L, offen, "", erreicht = erreicht,
    )

    @Test fun ausschliessendeAusgaengeSummierenSichZuHundert() {
        // buy and sell prices give 101 %
        val e = ereignis("Fed Decision in December?", listOf(markt("No change", 0.94), markt("25 bps decrease", 0.04), markt("25 bps increase", 0.03)))
        val a = Markterwartung.ausgaenge(e)
        assertEquals(3, a.size)
        assertEquals(100, a.sumOf { Math.round(it.second * 100).toInt() })
        // the evaluation (many outcomes) stays with the raw values
        assertEquals(0.94, Markterwartung.ausgaenge(e, 50).first { it.first == "No change" }.second, 1e-9)
    }

    @Test fun eingetreteneSchwelleStehtNichtNochOffenDa() {
        val offen = listOf(markt("↑ \$90", 0.34), markt("↑ \$110", 0.12), markt("↓ \$70", 0.2))
        val erreicht = listOf(markt("↑ \$90", 1.0, offen = false))
        val a = Markterwartung.ausgaenge(ereignis("What will WTI crude oil hit in November?", offen, erreicht))
        assertTrue(a.none { it.first == "↑ \$90" })
    }

    // ------------------------------------------------------------ IPOs

    private fun ipo(name: String, symbol: String, tag: Long, volumen: Double) =
        IpoKalender.Angebot(name.lowercase(), symbol, name, "NASDAQ", "10", null, volumen, tag, IpoKalender.Status.PREIS)

    @Test fun sperrfristenOhneFesteFristWerdenGenannt() {
        val heute = 20_400L
        val kandidaten = listOf(ipo("SpaceX", "SPCX", heute - 160, 9e9), ipo("Quantinuum", "QNT", heute - 150, 1e9), ipo("Klein", "KLN", heute - 100, 1e8))
        val gelesen = mapOf(
            IpoSperrfristen.schluessel(kandidaten[0]) to IpoSperrfristen.Gelesen(null, null, false, 1L),
            IpoSperrfristen.schluessel(kandidaten[1]) to IpoSperrfristen.Gelesen(180, 20.0, false, 1L),
        )
        // only read ones without deadline; unread ones are still missing
        assertEquals(listOf("SpaceX"), IpoSperrfristen.ohneFrist(kandidaten, gelesen))
        assertTrue(IpoSperrfristen.ohneFrist(kandidaten, emptyMap()).isEmpty())
    }

    // ------------------------------------------------------------ sentiment

    @Test fun kryptoBarometerKenntDasJahr() {
        val tag = 86_400L
        val daten = (0 until 400).joinToString(",") { """{"value":"${20 + it % 50}","value_classification":"Fear","timestamp":"${1_700_000_000L - it * tag}"}""" }
        val b = Stimmungsbarometer.kryptoLesen("""{"data":[$daten]}""")!!
        assertEquals((20 + 365 % 50).toDouble(), b.jahr!!, 1e-9)
    }

    @Test fun woerterAufWallstreetbetsGeltenNichtAlsKuerzel() {
        for (w in listOf("UK", "SE", "CC", "DC", "DOC", "HAS", "DEI", "COO", "RSI", "NYT", "CIA")) assertTrue(w, w in Stimmungsbarometer.WSB_WOERTER)
        assertFalse("NVDA" in Stimmungsbarometer.WSB_WOERTER)
        assertFalse("TSLA" in Stimmungsbarometer.WSB_WOERTER)
    }

    // ------------------------------------------------------------ trend history

    @Test fun tokenisiertesPapierUeberschreibtKeinenNamen() {
        val tag = 20_000L
        val a = Trendverlauf.eintragen(
            Trendverlauf.Archiv(), "all-stocks", tag,
            listOf(
                Trendverlauf.Messung("SPY", "SPDR S&P 500 ETF Trust", 10, null),
                Trendverlauf.Messung("SPY.X", "SPDR S&P 500 tokenized stock FTX", 3, null),
            ),
        )
        assertEquals("SPDR S&P 500 ETF Trust", a.namen["SPY"])
        // a pure crypto security gets its name
        val b = Trendverlauf.eintragen(a, "all-crypto", tag, listOf(Trendverlauf.Messung("BTC.X", "Bitcoin", 5, null)))
        assertEquals("Bitcoin", b.namen["BTC"])
        assertEquals("SPDR S&P 500 ETF Trust", b.namen["SPY"])
    }

    // ------------------------------------------------------------ economic dates, tendency, technology

    @Test fun minuszeichenStattBindestrichInTerminwerten() {
        assertEquals("−0,4 %", NasdaqKalender.wertText("-0.4%", true))
        assertEquals("0,6 %", NasdaqKalender.wertText("0.6%", true))
        assertEquals("−3", NasdaqKalender.wertText("-3", false))
        assertEquals("K", NasdaqKalender.wertText("K", true))
    }

    @Test fun containerfrachtNeutralWieDieAmpel() {
        // "kaum veraendert" (barely changed) up to 5 % per week: then no direction either
        assertEquals(Tendenz.Richtung.NEUTRAL, Tendenz.containerfracht(-3.0).richtung)
        assertEquals(Tendenz.Richtung.BEARISH, Tendenz.containerfracht(-6.0).richtung)
        assertEquals(Tendenz.Richtung.BULLISH, Tendenz.containerfracht(7.0).richtung)
    }

    @Test fun halbleiterUmsatzMitUnmoeglicherAenderungFaelltWeg() {
        val leer = List(12) { "" }
        val blatt = listOf(
            listOf("2025") + leer,
            listOf("Worldwide", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000"),
            listOf("2026") + leer,
            listOf("Worldwide", "100000000", "100000000", "100000000", "100000000", "100000000", "100000000", "100000000", "100000000", "100000000", "100000000", "", ""),
        )
        assertNull(WeitereQuellen.wstsAusBlaettern(mapOf("Monthly Data" to blatt)))
    }

    @Test fun halbleiterUmsatzMitMehrAlsVerdopplungBleibt() {
        // previous year 10 billion, now 25 billion: +150 %, like the WSTS file of September 2026 (78.5 billion to 196.3 billion)
        val leer = List(12) { "" }
        val blatt = listOf(
            listOf("2025") + leer,
            listOf("Worldwide", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000", "10000000"),
            listOf("2026") + leer,
            listOf("Worldwide", "25000000", "25000000", "25000000", "25000000", "25000000", "25000000", "25000000", "25000000", "25000000", "", "", ""),
        )
        val h = WeitereQuellen.wstsAusBlaettern(mapOf("Monthly Data" to blatt))!!
        assertEquals(9, h.monat)
        assertEquals(25.0, h.milliarden, 1e-9)
        assertEquals(150.0, h.vorjahr, 1e-9)
    }

    @Test fun fremdeSchriftenSindKeineSchlagzeilen() {
        assertTrue(Durchbrueche.fremdeSchrift("조선일보 양자컴퓨터 돌파"))
        assertTrue(Durchbrueche.fremdeSchrift("Прорыв в квантовых вычислениях"))
        assertTrue(Durchbrueche.fremdeSchrift("量子コンピュータ"))
        assertFalse(Durchbrueche.fremdeSchrift("Quantum computer breaks record"))
        assertFalse(Durchbrueche.fremdeSchrift("Größter Durchbruch bei Gentherapie, café"))
    }

    // ------------------------------------------------------------ company sheet, countries

    @Test fun sitzIstDerOrtWennEinGebaeudeAngegebenIst() {
        val antwort = """{"entities":{"Q1":{"claims":{
            "P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q11303"}}}}],
            "P131":[{"mainsnak":{"datavalue":{"value":{"id":"Q64"}}}}]}},
            "Q2":{"claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q515"}}}}],"P131":[{"mainsnak":{"datavalue":{"value":{"id":"Q64"}}}}]}}}}"""
        assertEquals("Q64", FirmaWikidata.sitzOrt(antwort, "Q1"))
        // a city stays as it is
        assertNull(FirmaWikidata.sitzOrt(antwort, "Q2"))
        assertNull(FirmaWikidata.sitzOrt("kaputt", "Q1"))
    }

    @Test fun einStaatIstKeineMuttergesellschaft() {
        val r = FirmaWikidata.Roh("Q1", 300_000L, 2025, 1994, "S", "E", "M", "")
        val a = FirmaWikidata.zusammen(r, mapOf("S" to "Berlin", "E" to "Deutschland", "M" to "Deutschland"))
        assertEquals("", a.mutter)
        assertEquals("Deutschland", a.eigentuemer)
        val b = FirmaWikidata.zusammen(r, mapOf("S" to "Berlin", "E" to "Staat", "M" to "Holding AG"))
        assertEquals("Holding AG", b.mutter)
    }

    @Test fun afghanistanNenntDariZuerst() {
        val l = listOf("Turkmen" to "Turkmenisch", "Pashayi" to "Pashai", "Pashto" to "Paschtu", "Uzbek" to "Usbekisch", "Arabic" to "Arabisch")
        val r = LaenderZusatz.hauptsprachenZuerst("AF", l).take(LaenderZusatz.MAX_SPRACHEN)
        assertEquals("Pashto", r[0].first)
        assertEquals("Dari", r[1].first)
        assertEquals(5, r.size)
        // other countries stay in the order of the source
        assertEquals(l, LaenderZusatz.hauptsprachenZuerst("CH", l))
    }

    @Test fun laosUndNamibiaHabenEineBoersenseite() {
        assertTrue(Boersenlinks.fuer("LA")!!.adresse.startsWith("https://"))
        assertTrue(Boersenlinks.fuer("NA")!!.adresse.startsWith("https://"))
        assertFalse(Boersenlinks.fuer("NA")!!.selbst)
    }
}
