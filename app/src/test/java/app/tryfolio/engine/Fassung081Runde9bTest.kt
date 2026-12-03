package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde9bTexte
import app.tryfolio.market.KursQuelle
import app.tryfolio.market.KursQuellenKette
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Schaltbar
import app.tryfolio.ui.Fmt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Runde 9b (Analytics, Werkzeuge, Aktienfinder): Texte beider Sprachen, Dollarzeichen in den Werkzeugen, Quelle des Kursverlaufs im
// Bildexport, Marken und Indexvergleich des Depotverlaufs, Ergebnis in Prozent, Regel nach Restlaufzeit, Zielfelder und Geldregler.
class Fassung081Runde9bTest {
    // Yahoo ist ab 0.84 eine Quelle mit Zustimmungspflicht und gilt ohne Zustimmung als aus; die Kette fragt sie sonst nicht
    private val zustimmungVorher = Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet()
    @org.junit.Before fun zustimmungErteilen() { Quellenwahl.zustimmungSetzen(zustimmungVorher) }


    @After
    fun zurueck() {
        Fmt.stufe = 0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
        Runde9bLogik.verlaufQuellenLeeren()
        Quellenwahl.zustimmungSetzen(emptySet())
        Quellenstand.zuruecksetzen()
    }

    // ------------------------------------------------------------ Texte

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde9bTexte.schluessel(true), Runde9bTexte.schluessel(false))
        for (k in Runde9bTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde9bTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
        assertEquals("", Runde9bTexte.text(true, "gibt.es.nicht"))
        assertEquals("Trefferquote und Gewinnfaktor erscheinen ab 5 Verkäufen, bisher 3.", Runde9bTexte.text(true, "vk.ab", "5", "3"))
        assertEquals("Hit rate and profit factor appear from 5 sales, so far 3.", Runde9bTexte.text(false, "vk.ab", "5", "3"))
        // Jede Diversifizieren-Wahl und jede Richtung hat ihren Satz
        for (k in listOf("GLEICH", "RISIKO", "LAENDER", "BRANCHEN", "MAX5", "MAX10", "MAX20")) assertTrue(k, Runde9bTexte.text(true, "div.$k").isNotBlank())
        for (f in listOf("ZINS", "DOLLAR")) for (r in listOf("1", "-1")) assertTrue("$f $r", Runde9bTexte.text(true, "rich.$f.$r").isNotBlank())
    }

    // ------------------------------------------------------------ Dollarzeichen in den Werkzeugen (Zusatz 2)

    @Test fun preiseInDenWerkzeugenStehenMitDollarzeichen() {
        I18n.lang = Lang.DE
        assertEquals("141,30 $", Fmt.price(141.30, "$").replace(' ', ' '))
        assertEquals("1.234,50 $", Fmt.price(1234.5, "$").replace(' ', ' '))
        assertEquals("0,3500 $", Fmt.priceStellen(0.35, "$", 4).replace(' ', ' '))
        I18n.lang = Lang.EN
        assertEquals("$141.30", Fmt.price(141.30, "$"))
        // Die drei Werkzeuge rufen Fmt.price und Fmt.priceStellen mit dem Zeichen auf, nicht mit „USD“
        val ui = listOf("src/main/java/app/tryfolio/ui", "app/src/main/java/app/tryfolio/ui", "../app/src/main/java/app/tryfolio/ui").map { File(it) }.first { it.isDirectory }
        for (name in listOf("AuffaelligeTool.kt", "StillhalterTool.kt", "StufenTool.kt")) {
            val text = File(ui, name).readText()
            assertFalse("$name: Preis mit USD", Regex("""Fmt\.price(Stellen)?\([^)]*"USD"""").containsMatchIn(text))
            assertTrue("$name: Preis mit Dollarzeichen", text.contains("\"$\""))
        }
    }

    // ------------------------------------------------------------ Quelle des Kursverlaufs im Bildexport (Zusatz 3)

    @Test fun chartNenntDieQuelleDesVerlaufs() {
        // Ohne weitere Angabe die Hauptquelle
        assertEquals("Yahoo Finance", Runde9bLogik.chartQuelle(null, null, "AAPL", false, true))
        assertEquals("Yahoo Finance", Runde9bLogik.chartQuelle(null, "NasdaqGS", "AAPL", false, true))
        // Eine Ersatzquelle, die den Verlauf geliefert hat
        assertEquals("Finnhub", Runde9bLogik.chartQuelle(Q.FINNHUB, null, "AAPL", false, true))
        assertEquals("Twelve Data", Runde9bLogik.chartQuelle(Q.TWELVE, "Yahoo", "AAPL", false, false))
        // Krypto: die Quelle des Kurses (Quote.exchange), wenn die Stufe mehrere Anbieter hat
        assertEquals("Kraken", Runde9bLogik.chartQuelle(null, "Kraken", "BTC-EUR", false, true))
        // Boerse hinter dem Kuerzel
        assertEquals("Moskauer Börse", Runde9bLogik.chartQuelle(null, null, "MOEX:GAZP", false, true))
        assertEquals("Moscow Exchange", Runde9bLogik.chartQuelle(null, null, "MOEX:GAZP", false, false))
        // Eigene Kursdatei fuellt Luecken: steht dahinter
        assertEquals("Yahoo Finance, Eigene Kursdatei", Runde9bLogik.chartQuelle(Q.YAHOO, null, "AAPL", true, true))
        assertEquals("Yahoo Finance, Own price file", Runde9bLogik.chartQuelle(null, null, "AAPL", true, false))
        // Unbekannte Kennung: Rueckfall auf die Hauptquelle
        assertEquals("Yahoo Finance", Runde9bLogik.chartQuelle("gibtEsNicht", null, "AAPL", false, true))
    }

    @Test fun dieKetteMerktWelcheStufeDenVerlaufGeliefert() = runBlocking {
        class Stufe(val kerzen: List<Candle>) : KursQuelle {
            override val praefix = ""
            override val waehrung = ""
            override suspend fun kurse(kennungen: List<String>): Map<String, Quote> = emptyMap()
            override suspend fun kerzen(kennung: String, range: String, interval: String) = Series(kerzen)
            override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String) = Series(kerzen)
            override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()
            override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
            override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
            override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
        }
        val leer = Stufe(emptyList())
        val voll = Stufe(listOf(Candle(1L, 10.0, 11.0, 9.0, 10.5)))
        val kette = KursQuellenKette(
            listOf(Schaltbar(listOf(Q.YAHOO), leer, false), Schaltbar(listOf(Q.FINNHUB), voll)),
            listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.HISTORIE_TAGE,
        )
        Runde9bLogik.verlaufQuellenLeeren()
        assertNull(Runde9bLogik.verlaufQuelle("AAPL", false))
        assertEquals(1, kette.kerzen("AAPL", "1y", "1d").candles.size)
        assertEquals(Q.FINNHUB, Runde9bLogik.verlaufQuelle("AAPL", false))
        // Minutenkerzen sind eine andere Datenart und tragen die Quelle nicht
        assertNull(Runde9bLogik.verlaufQuelle("AAPL", true))
        // Liefert die erste Stufe, steht sie da
        val kette2 = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), voll, false)), listOf(listOf(Q.YAHOO)), Datenart.HISTORIE_TAGE)
        kette2.kerzenZwischen("MSFT", 0L, 10L, "1d")
        assertEquals(Q.YAHOO, Runde9bLogik.verlaufQuelle("MSFT", false))
        assertNotNull(Runde9bLogik.chartQuelle(Runde9bLogik.verlaufQuelle("MSFT", false), null, "MSFT", false, true))
    }

    // ------------------------------------------------------------ Depotverlauf: Marken und Tageszeile (1402, 1407)

    @Test fun markenJeViertelstundeInDenErstenTagenSonstJeTag() {
        val jetzt = 1_800_000_000_000L
        val a = jetzt - 3_600_000L
        // Zwei Geschaefte in derselben Viertelstunde: dieselbe Marke; eine halbe Stunde spaeter: eine andere
        assertEquals(Runde9bLogik.markenSlot(a, jetzt), Runde9bLogik.markenSlot(a + 60_000L, jetzt))
        assertTrue(Runde9bLogik.markenSlot(a, jetzt) != Runde9bLogik.markenSlot(a + 30 * 60_000L, jetzt))
        // Aeltere als sieben Tage: nach Tag zusammengefasst
        assertEquals(-1L, Runde9bLogik.markenSlot(jetzt - 8 * 86_400_000L, jetzt))
    }

    @Test fun markeVorDemErstenPunktStehtAufDemErstenPunkt() {
        val t0 = 1_000_000L
        val t1 = 5_000_000L
        assertEquals(2_000_000L, Runde9bLogik.markeZeit(2_000_000L, t0, t1))
        // Kauf um 14:30, erster Punkt der Kurve um 14:34
        assertEquals(t0, Runde9bLogik.markeZeit(t0 - 4 * 60_000L, t0, t1))
        // Mehr als zwei Stunden davor oder nach dem Ende: keine Marke
        assertNull(Runde9bLogik.markeZeit(t0 - 3 * 3_600_000L, t0, t1))
        assertNull(Runde9bLogik.markeZeit(t1 + 1L, t0, t1))
    }

    @Test fun tageszeileUnterscheidetTagMitKauf() {
        assertEquals("dv.tagKauf", Runde9bLogik.tagKopfSchluessel(500.0))
        assertEquals("dv.tagGanz", Runde9bLogik.tagKopfSchluessel(0.0))
        for (k in listOf("dv.tagKauf", "dv.tagGanz")) assertTrue(Runde9bTexte.text(true, k).startsWith("Ganzer Tag"))
    }

    // ------------------------------------------------------------ Indexvergleich (1403, 1409, 1415)

    @Test fun ergebnisInProzentGegenDasEingesetzteGeld() {
        // Werte des Testers: eingesetzt 7.334,42 $
        assertEquals(-0.56, Runde9bLogik.ergebnisProzent(7293.57, 7334.42)!!, 0.005)
        assertEquals(-0.16, Runde9bLogik.ergebnisProzent(7322.96, 7334.42)!!, 0.005)
        assertEquals(0.74, Runde9bLogik.ergebnisProzent(7388.81, 7334.42)!!, 0.005)
        assertEquals(0.04, Runde9bLogik.ergebnisProzent(7337.02, 7334.42)!!, 0.005)
        assertNull(Runde9bLogik.ergebnisProzent(100.0, 0.0))
        assertNull(Runde9bLogik.ergebnisProzent(Double.NaN, 100.0))
    }

    @Test fun zinsfussAufDieGanzeZeitRechnetSpaetesGeldHoch() {
        // Der Fehler vor 9b: 100 am Anfang, 900 nach zwei Dritteln der Zeit, am Ende 990 (ein Prozent Verlust). Der Zinsfuss auf die ganze
        // Zeit zeigt rund das Zweieinhalbfache; das Ergebnis gegen das eingesetzte Geld stimmt
        val t = 90L * 86_400_000L
        val flows = listOf(PortfolioTools.Flow(0L, 100.0, "A"), PortfolioTools.Flow(t * 2 / 3, 900.0, "A"))
        val irr = PortfolioTools.moneyWeighted(flows, 990.0, t, t.toDouble())!! * 100
        val einfach = Runde9bLogik.ergebnisProzent(990.0, 1000.0)!!
        assertEquals(-1.0, einfach, 1e-9)
        assertTrue("$irr", kotlin.math.abs(irr) > 2.0 * kotlin.math.abs(einfach))
    }

    @Test fun gleichstandIstWederVorNochHinterDemIndex() {
        assertTrue(Runde9bLogik.gleichauf(0.0))
        assertTrue(Runde9bLogik.gleichauf(0.04))
        assertTrue(Runde9bLogik.gleichauf(-0.04))
        assertFalse(Runde9bLogik.gleichauf(0.06))
        assertFalse(Runde9bLogik.gleichauf(-0.06))
    }

    @Test fun vergleichslinieReichtBisZumLaufendenKurs() {
        val jetzt = 1_000_000_000L
        val reihe = listOf((jetzt - 20 * 60_000L) to 100.0, (jetzt - 19 * 60_000L) to 101.0)
        // Offene Boerse, Kurs vor einer Minute: haengt an
        val neu = Runde9bLogik.reiheMitLivePunkt(reihe, 102.0, jetzt - 60_000L, jetzt, true)
        assertEquals(3, neu.size)
        assertEquals(102.0, neu.last().second, 0.0)
        // Boerse zu, kein Preis, Kurs aelter als die Reihe, Reihe weit zurueck, Fehlkurs: bleibt
        assertTrue(Runde9bLogik.reiheMitLivePunkt(reihe, 102.0, jetzt, jetzt, false) === reihe)
        assertTrue(Runde9bLogik.reiheMitLivePunkt(reihe, 0.0, jetzt, jetzt, true) === reihe)
        assertTrue(Runde9bLogik.reiheMitLivePunkt(reihe, 102.0, jetzt - 30 * 60_000L, jetzt, true) === reihe)
        assertTrue(Runde9bLogik.reiheMitLivePunkt(reihe, 102.0, jetzt + 3 * 3_600_000L, jetzt + 3 * 3_600_000L, true) === reihe)
        assertTrue(Runde9bLogik.reiheMitLivePunkt(reihe, 150.0, jetzt, jetzt, true) === reihe)
    }

    @Test fun feineKerzeGiltMitIhrerEroeffnung() {
        val c = Candle(1L, 100.0, 105.0, 99.0, 104.0)
        assertEquals(100.0, Runde9bLogik.kerzeAlsZeitpreis(c).close, 0.0)
        assertEquals(104.0, Runde9bLogik.kerzeAlsZeitpreis(Candle(1L, 0.0, 105.0, 99.0, 104.0)).close, 0.0)
    }

    // ------------------------------------------------------------ Analytics (1411, 1413)

    @Test fun rechenbeginnBeiJungemDepotOderFehlendenBuchungen() {
        val tag = 86_400_000L
        val jetzt = 100 * tag
        assertEquals(5L, Runde9bLogik.rechenBeginn(5L, jetzt - tag, jetzt))
        assertEquals(jetzt - tag, Runde9bLogik.rechenBeginn(null, jetzt - tag, jetzt))
        assertNull(Runde9bLogik.rechenBeginn(null, jetzt - 40 * tag, jetzt))
        assertNull(Runde9bLogik.rechenBeginn(null, 0L, jetzt))
    }

    @Test fun schwankungErstAbZwanzigTagen() {
        val tag = 86_400_000L
        assertFalse(Runde9bLogik.genugTage(0L, 40 * 60_000L))
        assertFalse(Runde9bLogik.genugTage(0L, 19 * tag))
        assertTrue(Runde9bLogik.genugTage(0L, 20 * tag))
    }

    @Test fun verkaufteOptionNenntBasiswertUndVerfall() {
        assertEquals("Verkauft · GameStop Put 24,50 $ · 04. Dez.", Runde9bLogik.optionsName("Verkauft", "GameStop", "Put 24,50 $", "04. Dez."))
        assertEquals("Verkauft · Put 24,50 $", Runde9bLogik.optionsName("Verkauft", null, "Put 24,50 $", null))
        assertEquals("Verkauft · Put 24,50 $", Runde9bLogik.optionsName("Verkauft", " ", "Put 24,50 $", ""))
    }

    @Test fun haltedauerUnterEinemTag() {
        assertTrue(Runde9bLogik.unterEinemTag(0.0))
        assertTrue(Runde9bLogik.unterEinemTag(0.4))
        assertFalse(Runde9bLogik.unterEinemTag(0.6))
        assertFalse(Runde9bLogik.unterEinemTag(3.0))
    }

    @Test fun ordersImAufbauDesDepotsSindNurEinHinweis() {
        val t0 = 1_700_000_000_000L
        fun tx(i: Int) = Transaction(id = "o$i", ts = t0 + i * 60_000L, type = TxType.BUY, title = "X", qty = 1.0, price = 10.0, symbol = "X", key = "X")
        val h = Anlegerprofil.auswerten((0 until 15).map { tx(it) }, t0 + 3_600_000L).first { it.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT }
        assertEquals(DepotCheck.Stufe.HINWEIS, h.stufe)
        assertEquals(15, h.zahl)
        assertTrue(h.wert2 < 1.0)
        // Nach zwei Monaten gilt die Rate wieder mit ihrer Ampel
        val spaeter = Anlegerprofil.auswerten((0 until 15).map { tx(it) }, t0 + 60L * 86_400_000L).first { it.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT }
        assertTrue(spaeter.wert2 >= 1.0)
        assertTrue(spaeter.stufe != DepotCheck.Stufe.HINWEIS)
    }

    // ------------------------------------------------------------ Umschichten, Zielfelder, Geldregler (1505, 1522)

    @Test fun zielfeldZeigtEineStelle() {
        assertEquals("6,6", Runde9bLogik.zahlEingabe(6.6000000000000005, ','))
        assertEquals("26,7", Runde9bLogik.zahlEingabe(26.65236051502146, ','))
        assertEquals("16,5", Runde9bLogik.zahlEingabe(16.480686695278973, ','))
        assertEquals("53.4", Runde9bLogik.zahlEingabe(53.400000000000006, '.'))
        assertEquals("10", Runde9bLogik.zahlEingabe(10.0, ','))
        assertEquals("10", Runde9bLogik.zahlEingabe(9.96, ','))
        assertEquals("", Runde9bLogik.zahlEingabe(Double.NaN, ','))
    }

    @Test fun testdepotBetragMitDezimalkomma() {
        assertEquals("1059,01", Runde9bLogik.betragText(1059.01, ','))
        assertEquals("1000", Runde9bLogik.betragText(1000.0, ','))
        assertEquals("504.25", Runde9bLogik.betragText(504.25, '.'))
        assertEquals("0,05", Runde9bLogik.betragText(0.05, ','))
    }

    @Test fun geldreglerRundenInDerAnzeigewaehrung() {
        assertEquals(100.0, Runde9bLogik.aufSchritt(98.0, 25.0), 0.0)
        assertEquals(125.0, Runde9bLogik.aufSchritt(113.0, 25.0), 0.0)
        assertEquals(7.5, Runde9bLogik.aufSchritt(7.5, 0.0), 0.0)
        // 100 $ in Euro und zurueck: der Regler steht wieder auf 100
        Fmt.stufe = 1
        Fmt.usdJeEuro = 1.0976
        assertTrue(Fmt.inUsd)
        val euro = Fmt.ausEingabe(100.0)
        assertEquals(100.0, Fmt.zurEingabe(euro), 1e-9)
        assertEquals("100 $", Fmt.rund(Fmt.zurEingabe(euro), 0).replace(' ', ' '))
    }

    // ------------------------------------------------------------ Fremdwaehrung, Faktoren (1512, 1520)

    @Test fun devisenpaarZaehltImCrashTestAlsFremdwaehrung() {
        // Heimat Dollar: das Paar EUR/USD ist ein Euro-Bestand, also ganz fremd
        val paar = Runde9bLogik.waehrungVerteilung("EURUSD=X", "USD", "USD") { null }
        assertEquals(1.0, Waehrungsschock.fremdanteil(paar, "USD"), 1e-9)
        // Eine Aktie in Dollar bleibt Heimat, ein Euro-Wert ist fremd
        assertEquals(0.0, Waehrungsschock.fremdanteil(Runde9bLogik.waehrungVerteilung("NVDA", "USD", "USD") { null }, "USD"), 1e-9)
        assertEquals(1.0, Waehrungsschock.fremdanteil(Runde9bLogik.waehrungVerteilung("NVD.DE", "EUR", "USD") { null }, "USD"), 1e-9)
    }

    @Test fun faktorenMitWenigErklaerungOderRiesigenLadungenSindUnsicher() {
        // USA 5J: 74 % erklaert, Ladungen zwischen -1 und +1
        assertFalse(Runde9bLogik.faktorUnsicher(0.74, listOf(1.15, 0.18, -0.69, 0.08, -0.10), listOf(0.4, 0.5, 0.6, 0.7, 0.5)))
        // Welt: 21 % erklaert, Groesse +9,16 mit Spanne von 12,8
        assertTrue(Runde9bLogik.faktorUnsicher(0.21, listOf(1.53, 9.16, 7.59, 2.99), listOf(3.5, 12.8, 9.0, 5.0)))
        assertTrue(Runde9bLogik.faktorUnsicher(0.8, listOf(0.5, 4.0), listOf(1.0, 1.0)))
        assertTrue(Runde9bLogik.faktorUnsicher(0.8, listOf(0.5, 1.0), listOf(1.0, 6.5)))
    }

    // ------------------------------------------------------------ Entnahmeplan: Regel nach Restlaufzeit (1523)

    @Test fun restlaufzeitMitSteuerLaeuftNichtLeer() {
        val steuer = Entnahmeplan.Steuer(satz = 0.26, teilfreistellung = 0.3, pauschbetrag = 0.0, gewinnanteil = 0.5)
        val plan = Entnahmeplan.Plan(100_000.0, 0.0, 4, 1.0, 0.0, Entnahmeplan.Regel.RESTLAUFZEIT, steuer = steuer)
        val folge = Entnahmeplan.Folge(DoubleArray(4), DoubleArray(4), DoubleArray(4))
        val l = Entnahmeplan.lauf(plan, folge)
        // Im letzten Jahr geht alles weg, nach Steuer kommt weniger an, das Geld ist aber nicht ausgegangen
        assertNull(l.leerIm)
        assertTrue(l.entnahmen.last() > 0.0)
        // Mit einer Untergrenze zaehlt sie: 50 % von 40.000 sind 20.000, die schwindende Rente reicht im letzten Jahr nicht mehr
        val knapp = Entnahmeplan.lauf(plan.copy(entnahme = 40_000.0, untergrenze = 0.5, vermoegen = 50_000.0, steuer = null), folge)
        assertNotNull(knapp.leerIm)
        // Feste Entnahme ohne Geld bleibt leer
        assertEquals(9, Entnahmeplan.lauf(Entnahmeplan.Plan(100.0, 11.0, 10, 1.0, 0.0), Entnahmeplan.Folge(DoubleArray(10), DoubleArray(10), DoubleArray(10))).leerIm)
    }
}
