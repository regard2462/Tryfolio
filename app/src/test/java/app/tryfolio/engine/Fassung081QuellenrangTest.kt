package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Quellenrang.Bedingung
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Klasse
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.QuellenrangTexte
import app.tryfolio.market.EigeneKurse
import app.tryfolio.market.EzbKurse
import app.tryfolio.market.FinnhubKurse
import app.tryfolio.market.FrankfurterKurse
import app.tryfolio.market.KursQuelle
import app.tryfolio.market.KursQuellenKette
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MassiveKurse
import app.tryfolio.market.Quellen
import app.tryfolio.market.Schaltbar
import app.tryfolio.market.Symbolabbild
import app.tryfolio.market.TiingoKurse
import app.tryfolio.market.TwelveDataKurse
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Rangfolge der Datenquellen: Liste vollstaendig, Ketten im Code folgen der Liste, abgeschaltete Quellen werden uebersprungen,
// Frankfurter Alias, Sperre des Quellenbuendels schlaegt den Schalter des Nutzers.
class Fassung081QuellenrangTest {

    @Before
    fun vorher() { zuruecksetzen() }

    @After
    fun nachher() { zuruecksetzen() }

    private fun zuruecksetzen() {
        Quellenwahl.setzen(emptySet())
        // Quellen mit Zustimmungspflicht: hier sind alle zugestimmt, die Sperre ohne Zustimmung prueft Fassung084QuellenZustimmungTest
        Quellenwahl.zustimmungSetzen(Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet())
        Quellen.fuerTest(null)
        Symbolabbild.leeren()
        Quellenstand.zuruecksetzen()
        QuellenrangZusatz.testEinhaenge = null
        QuellenrangZusatz.testQuellen = null
    }

    // Quelle mit Aufzeichnung der Abrufe
    private class Fake(val antwort: Map<String, Quote> = emptyMap()) : KursQuelle {
        val gefragt = ArrayList<String>()
        override val praefix = ""
        override val waehrung = ""
        override suspend fun kurse(kennungen: List<String>): Map<String, Quote> { gefragt += kennungen; return antwort.filterKeys { it in kennungen } }
        override suspend fun kerzen(kennung: String, range: String, interval: String): Series { gefragt += kennung; return Series(emptyList()) }
        override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())
        override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
    }

    private fun quote(s: String, preis: Double = 10.0, boerse: String = "") = Quote(symbol = s, price = preis, exchange = boerse)

    // ------------------------------------------------------------ Liste vollstaendig

    // Wo eine Datenart gilt (alles andere ist leer)
    private val GILT: Map<Datenart, Set<Klasse>> = mapOf(
        Datenart.KURS to Klasse.values().toSet(),
        Datenart.HISTORIE_TAGE to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.HISTORIE_INTRADAY to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.SUCHE to Klasse.values().toSet(),
        Datenart.PROFIL to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.ABSCHLUESSE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.DIVIDENDEN to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.SPLITS to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.ETF_BESTAND to setOf(Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.OPTIONSKETTE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.INDEX),
        Datenart.TERMINE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.ANALYSTEN to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.NACHRICHTEN to Klasse.values().toSet() - Klasse.ANLEIHE,
    )

    @Test
    fun listeIstFuerJedeKombinationVollstaendig() {
        assertEquals(Datenart.values().toSet(), GILT.keys)
        for (art in Datenart.values()) for (k in Klasse.values()) {
            assertEquals("$art $k", k in GILT.getValue(art), Quellenrang.gilt(art, k))
        }
    }

    @Test
    fun jedeStufeKenntIhreQuelleUndDieHauptquelleStehtVorn() {
        for (art in Datenart.values()) for (k in Klasse.values()) {
            val liste = Quellenrang.rangfolge(art, k)
            for (st in liste) assertNotNull("$art $k ${st.quelle}", Quellenrang.quelle(st.quelle))
            if (liste.isEmpty() || k == Klasse.ANLEIHE) continue
            // Vor der Hauptquelle stehen hoechstens der Katalog der App (Suche) und der Sonderabruf einer Boerse
            val vorn = liste.first { it.quelle != Q.LOKAL && it.bedingung != Bedingung.SONDERQUELLE }
            assertEquals("$art $k", Q.YAHOO, vorn.quelle)
        }
    }

    @Test
    fun bedingungenFolgenAusDemZugang() {
        for (art in Datenart.values()) for (k in Klasse.values()) for (st in Quellenrang.rangfolge(art, k)) {
            val q = Quellenrang.quelle(st.quelle)!!
            if (q.zugang == Quellenrang.Zugang.SCHLUESSEL) assertEquals(Bedingung.MIT_SCHLUESSEL, st.bedingung)
            if (q.zugang == Quellenrang.Zugang.KONTAKT) assertEquals(Bedingung.MIT_KONTAKT, st.bedingung)
        }
    }

    @Test
    fun keineQuelleDoppeltInEinerKette() {
        for (art in Datenart.values()) {
            for (k in Klasse.values()) {
                val l = Quellenrang.rangfolge(art, k).map { it.quelle }
                assertEquals("$art $k", l.size, l.distinct().size)
            }
            val kette = Quellenrang.kette(art, strikt = true)
            assertEquals(art.name, kette.size, kette.distinct().size)
            // Die Reihenfolge jeder Klasse bleibt in der gemeinsamen Kette erhalten
            for (k in Klasse.values()) {
                val l = Quellenrang.rangfolge(art, k).filter { it.bedingung.inKette }.map { it.quelle }
                assertEquals("$art $k", l, kette.filter { it in l })
            }
        }
    }

    @Test
    fun alleGenutztenQuellenStehenInDerListe() {
        val genutzt = Datenart.values().flatMap { Quellenrang.quellenVon(it) }.toSet()
        for (k in listOf(Q.YAHOO, Q.KRAKEN, Q.BINANCE, Q.EZB, Q.FRANKFURTER, Q.EIGENE, Q.SEC, Q.COINGECKO, Q.FINNHUB, Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.NASDAQ)) {
            assertTrue(k, k in genutzt)
        }
    }

    @Test
    fun klasseEinesWerts() {
        assertEquals(Klasse.US_AKTIE, Quellenrang.klasse("AAPL", AssetType.STOCK))
        assertEquals(Klasse.US_AKTIE, Quellenrang.klasse("BRK-B", AssetType.STOCK))
        assertEquals(Klasse.EU_AKTIE, Quellenrang.klasse("SAP.DE", AssetType.STOCK))
        assertEquals(Klasse.EU_AKTIE, Quellenrang.klasse("SAP.F", AssetType.STOCK))
        assertEquals(Klasse.WELT_AKTIE, Quellenrang.klasse("7203.T", AssetType.STOCK))
        assertEquals(Klasse.WELT_AKTIE, Quellenrang.klasse("MOEX:GAZP", AssetType.STOCK))
        assertEquals(Klasse.ETF_USA, Quellenrang.klasse("SPY", AssetType.ETF))
        assertEquals(Klasse.ETF_EUROPA, Quellenrang.klasse("VWCE.DE", AssetType.ETF))
        assertEquals(Klasse.INDEX, Quellenrang.klasse("^GSPC", AssetType.INDEX))
        assertEquals(Klasse.KRYPTO, Quellenrang.klasse("BTC-USD", AssetType.CRYPTO))
        assertEquals(Klasse.DEVISEN, Quellenrang.klasse("EURUSD=X", AssetType.CURRENCY))
        assertEquals(Klasse.ROHSTOFF, Quellenrang.klasse("GC=F", AssetType.COMMODITY))
        assertEquals(Klasse.ANLEIHE, Quellenrang.klasse("BOND:US:10Y", AssetType.BOND))
    }

    // ------------------------------------------------------------ Ketten im Code folgen der Liste

    @Test
    fun ketteImCodeFolgtDerListe() {
        val api = MarketApi()
        assertEquals(Quellenrang.kette(Datenart.KURS), api.ketteSchluessel(Datenart.KURS))
        assertEquals(Quellenrang.kette(Datenart.HISTORIE_TAGE), api.ketteSchluessel(Datenart.HISTORIE_TAGE))
        // Intraday nutzt dieselbe Kette: seine Quellen stehen in derselben Reihenfolge darin
        val tage = api.ketteSchluessel(Datenart.HISTORIE_INTRADAY)
        assertEquals(Quellenrang.kette(Datenart.HISTORIE_INTRADAY), tage.filter { it in Quellenrang.kette(Datenart.HISTORIE_INTRADAY) })
        // Hauptquelle zuerst, eigene Kursdatei zuletzt
        assertEquals(Q.YAHOO, api.ketteSchluessel(Datenart.KURS).first())
        assertEquals(Q.EIGENE, api.ketteSchluessel(Datenart.KURS).last())
        // Jede Klasse sieht die Quellen in der Reihenfolge ihrer Liste
        for (art in listOf(Datenart.KURS, Datenart.HISTORIE_TAGE)) for (k in Klasse.values()) {
            val soll = Quellenrang.rangfolge(art, k).filter { it.bedingung.inKette }.map { it.quelle }
            val kette = api.ketteSchluessel(art)
            assertEquals("$art $k", soll, kette.filter { it in soll })
        }
    }

    private fun wurzel(): File =
        listOf("src/main/java/app/tryfolio", "../app/src/main/java/app/tryfolio").map { File(it) }.first { it.isDirectory }

    private val MARKE = Regex("// rang:([a-z_]+):([a-z]+)")

    // Reihenfolge der Markierungen im Code (nach den Dateien, in denen eine Datenart steht)
    private fun marken(art: Datenart, dateien: List<String>): List<String> =
        dateien.flatMap { f ->
            File(wurzel(), f).readLines().mapNotNull { z -> MARKE.find(z)?.takeIf { it.groupValues[1] == art.name.lowercase() }?.groupValues?.get(2) }
        }

    @Test
    fun markierungenImCodeFolgenDerListe() {
        val dateien = mapOf(
            Datenart.SUCHE to listOf("market/MarketApi.kt"),
            Datenart.PROFIL to listOf("AppState.kt"),
            Datenart.ABSCHLUESSE to listOf("AppState.kt"),
            Datenart.DIVIDENDEN to listOf("market/MarketApi.kt"),
            Datenart.SPLITS to listOf("market/MarketApi.kt"),
            Datenart.ETF_BESTAND to listOf("AppState.kt"),
            Datenart.OPTIONSKETTE to listOf("market/MarketRepository.kt"),
            Datenart.TERMINE to listOf("AppState.kt"),
            Datenart.ANALYSTEN to listOf("AnalystenAbruf.kt"),
            Datenart.NACHRICHTEN to listOf("AppState.kt"),
        )
        // Der Katalog der App steht in der Oberflaeche, nicht in diesen Dateien
        val ohneMarke = setOf(Q.LOKAL)
        for ((art, f) in dateien) {
            assertEquals(art.name, Quellenrang.kette(art).filter { it !in ohneMarke }, marken(art, f))
        }
    }

    @Test
    fun optionsdatenLaufUeberEineKette() {
        // Alle Stellen mit Optionsdaten rufen market.optionskette; nur dort fragt der Code die Kette von Yahoo
        val treffer = wurzel().walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.readLines().any { it.contains("api.optionskette(") && !it.trimStart().startsWith("//") } }
            .map { it.name }.toList()
        assertEquals(listOf("MarketRepository.kt"), treffer)
    }

    // ------------------------------------------------------------ Abschalter

    @Test
    fun abgeschalteteQuelleWirdUebergangen() = runBlocking {
        val a = Fake(mapOf("AAPL" to quote("AAPL")))
        val b = Fake(mapOf("AAPL" to quote("AAPL", 11.0, "Finnhub")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), a, false), Schaltbar(listOf(Q.FINNHUB), b)), listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.KURS)
        Quellenwahl.setzen(setOf(Q.YAHOO))
        // Auch die Hauptquelle wird uebersprungen, ohne zu fragen
        assertEquals(11.0, kette.kurse(listOf("AAPL")).getValue("AAPL").price, 0.0)
        assertTrue(a.gefragt.isEmpty())
        assertEquals(listOf("AAPL"), b.gefragt)
        assertEquals(Q.FINNHUB, kette.zuletztSchluessel)
        // Wieder an: die Hauptquelle antwortet zuerst
        Quellenwahl.setzen(emptySet())
        assertEquals(10.0, kette.kurse(listOf("AAPL")).getValue("AAPL").price, 0.0)
        assertEquals(Q.YAHOO, kette.zuletztSchluessel)
    }

    @Test
    fun alleQuellenAusLiefertNichtsUndFragtNichts() = runBlocking {
        val a = Fake(mapOf("AAPL" to quote("AAPL")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), a, false)))
        Quellenwahl.setzen(setOf(Q.YAHOO))
        assertTrue(kette.kurse(listOf("AAPL")).isEmpty())
        assertTrue(kette.kerzen("AAPL", "1y", "1d").candles.isEmpty())
        assertTrue(a.gefragt.isEmpty())
    }

    @Test
    fun echteKetteMitAbgeschalteterHauptquelleFragtNichtImNetz() = runBlocking {
        // Ohne Schluessel sind alle Ersatzquellen fuer eine US-Aktie still; mit Yahoo aus bleibt nichts uebrig
        Quellenwahl.setzen(setOf(Q.YAHOO))
        assertTrue(MarketApi().quotes(listOf("AAPL")).isEmpty())
    }

    @Test
    fun schalterEinerQuelleLaesstDieAnderenUnberuehrt() {
        Quellenwahl.setzen(setOf(Q.BINANCE))
        assertFalse(Quellenwahl.erlaubt(Q.BINANCE))
        assertTrue(Quellenwahl.erlaubt(Q.FRANKFURTER))
        assertTrue(Quellenwahl.erlaubt(Q.YAHOO))
        // Der Katalog der App ist nicht abschaltbar
        Quellenwahl.setzen(setOf(Q.LOKAL))
        assertTrue(Quellenwahl.erlaubt(Q.LOKAL))
        assertEquals(setOf(Q.BINANCE), Quellenwahl.umgeschaltet(emptySet(), Q.BINANCE, an = false))
        assertEquals(emptySet<String>(), Quellenwahl.umgeschaltet(setOf(Q.BINANCE), Q.BINANCE, an = true))
        assertEquals(emptySet<String>(), Quellenwahl.umgeschaltet(emptySet(), Q.LOKAL, an = false))
        assertEquals(setOf("a", "b"), Quellenwahl.lesen(Quellenwahl.text(setOf("b", "a"))))
    }

    @Test
    fun hostEinerAbgeschaltetenQuelleWirdErkannt() {
        assertEquals(Q.YAHOO, Quellenwahl.quelleZuHost("query1.finance.yahoo.com"))
        assertEquals(Q.FINNHUB, Quellenwahl.quelleZuHost("finnhub.io"))
        assertEquals(Q.KRAKEN, Quellenwahl.quelleZuHost("api.kraken.com"))
        assertNull(Quellenwahl.quelleZuHost("example.org"))
        // Die EZB hat keinen Host-Schalter: ihre Zinsdaten laufen weiter, nur die Kursstufe wird uebersprungen
        assertNull(Quellenwahl.quelleZuHost("data-api.ecb.europa.eu"))
    }

    @Test
    fun sperreDesBuendelsSchlaegtDenSchalterDesNutzers() {
        val gesperrt = Quellenbuendel.EINGEBAUT.copy(quellen = Quellenbuendel.EINGEBAUT.quellen + ("kursfrei" to Quellenbuendel.Quelle(aus = true)))
        Quellen.fuerTest(gesperrt)
        // Der Nutzer hat nichts abgeschaltet, trotzdem wird Binance nicht gefragt
        assertTrue(Quellenwahl.vomBuendelGesperrt(Q.BINANCE))
        assertFalse(Quellenwahl.erlaubt(Q.BINANCE))
        assertFalse(Quellenwahl.einschaltbar(Q.BINANCE))
        // Auch Frankfurter gehoert zu diesem Eintrag, Yahoo nicht
        assertFalse(Quellenwahl.erlaubt(Q.FRANKFURTER))
        assertTrue(Quellenwahl.erlaubt(Q.YAHOO))
        assertTrue(Quellenwahl.einschaltbar(Q.YAHOO))
        // Die Schalterzeile zeigt den Zustand "vom Herausgeber gesperrt"
        val z = Quellenrang.zustand(Quellenrang.quelle(Q.BINANCE)!!, aus = false, buendelAus = Quellenwahl.vomBuendelGesperrt(Q.BINANCE), hatZugang = true, pausiertBis = 0, letzte = 0, jetzt = 1_000)
        assertEquals(Quellenrang.Zustand.AusBuendel, z)
        // Ein Schalter des Nutzers allein ergibt nach Aufheben der Sperre wieder die Wahl des Nutzers
        Quellen.fuerTest(null)
        assertTrue(Quellenwahl.erlaubt(Q.BINANCE))
    }

    @Test
    fun gesperrteQuelleInDerKetteBleibtStill() = runBlocking {
        Quellen.fuerTest(Quellenbuendel.EINGEBAUT.copy(quellen = Quellenbuendel.EINGEBAUT.quellen + ("kursfrei" to Quellenbuendel.Quelle(aus = true))))
        val f = Fake(mapOf("BTC-USD" to quote("BTC-USD")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.KRAKEN, Q.BINANCE), f)))
        assertTrue(kette.kurse(listOf("BTC-USD")).isEmpty())
        assertTrue(f.gefragt.isEmpty())
    }

    // ------------------------------------------------------------ Frankfurter Alias

    @Test
    fun aliasBekommtDasKanonischeSymbol() = runBlocking {
        // Xetra-Wert unter dem Frankfurter Alias: Yahoo fragt SAP.F, die Rueckfallquellen SAP.DE
        Symbolabbild.merken("SAP.F", "SAP.DE")
        val yahoo = Fake()
        val ersatz = Fake(mapOf("SAP.DE" to quote("SAP.DE", 150.0, "Finnhub")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), yahoo, false), Schaltbar(listOf(Q.FINNHUB), ersatz, true)))
        val r = kette.kurse(listOf("SAP.F"))
        assertEquals(listOf("SAP.F"), yahoo.gefragt)
        assertEquals(listOf("SAP.DE"), ersatz.gefragt)
        // Die Antwort laeuft unter dem angefragten Symbol zurueck
        assertEquals(150.0, r.getValue("SAP.F").price, 0.0)
        assertEquals("SAP.F", r.getValue("SAP.F").symbol)
        // Kerzen: ebenfalls kanonisch
        kette.kerzen("SAP.F", "1y", "1d")
        assertEquals(listOf("SAP.DE", "SAP.DE"), ersatz.gefragt)
    }

    @Test
    fun aliasAbbildMitIsinUndRueckkehr() {
        Symbolabbild.merken("SAP.F", "SAP.DE")
        val a = Symbolabbild.von("SAP.F")
        assertEquals("SAP.F", a.daten)
        assertEquals("SAP.DE", a.kanonisch)
        // Ohne Zuordnung ist das Symbol sein eigenes kanonisches
        assertEquals("AAPL", Symbolabbild.kanonisch("AAPL"))
        // Wird der Alias verworfen (Frankfurt nicht mehr aktiv), fragt jede Quelle wieder das Symbol selbst
        Symbolabbild.vergessen("SAP.F")
        assertEquals("SAP.F", Symbolabbild.kanonisch("SAP.F"))
        Symbolabbild.merken("SAP.F", "SAP.F")
        assertEquals("SAP.F", Symbolabbild.kanonisch("SAP.F"))
    }

    // ------------------------------------------------------------ Stand und Quelle

    @Test
    fun zuletztAntwortetWirdGefuehrt() = runBlocking {
        val leer = Fake()
        val voll = Fake(mapOf("AAPL" to quote("AAPL", 5.0)))
        val kette = KursQuellenKette(listOf(leer, voll), listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.KURS)
        assertNull(kette.zuletztSchluessel)
        kette.kurse(listOf("AAPL"))
        assertEquals(1, kette.zuletztAntwortete)
        assertEquals(Q.FINNHUB, kette.zuletztSchluessel)
        assertTrue(Quellenstand.zuletzt(Datenart.KURS, Q.FINNHUB) > 0)
        assertEquals(0L, Quellenstand.zuletzt(Datenart.KURS, Q.YAHOO))
        assertTrue(Quellenstand.zuletztIrgendwo(Q.FINNHUB) > 0)
    }

    @Test
    fun kerzenTragenDieDatenartDesAbstands() = runBlocking {
        val q = object : KursQuelle by Fake() {
            override suspend fun kerzen(kennung: String, range: String, interval: String) = Series(listOf(Candle(1L, 1.0, 1.0, 1.0, 1.0)))
        }
        val kette = KursQuellenKette(listOf(q), listOf(listOf(Q.KRAKEN)), Datenart.HISTORIE_TAGE)
        kette.kerzen("BTC-USD", "1d", "5m")
        kette.kerzen("BTC-USD", "1y", "1d")
        assertTrue(Quellenstand.zuletzt(Datenart.HISTORIE_INTRADAY, Q.KRAKEN) > 0)
        assertTrue(Quellenstand.zuletzt(Datenart.HISTORIE_TAGE, Q.KRAKEN) > 0)
    }

    @Test
    fun zustandEinerQuelle() {
        val finnhub = Quellenrang.quelle(Q.FINNHUB)!!
        val yahoo = Quellenrang.quelle(Q.YAHOO)!!
        val sec = Quellenrang.quelle(Q.SEC)!!
        val jetzt = 10_000_000L
        assertEquals(Quellenrang.Zustand.KeinSchluessel, Quellenrang.zustand(finnhub, false, false, false, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.KeinKontakt, Quellenrang.zustand(sec, false, false, false, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.AusNutzer, Quellenrang.zustand(yahoo, true, false, true, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.AusBuendel, Quellenrang.zustand(yahoo, true, true, true, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.Ruht(jetzt + 1), Quellenrang.zustand(yahoo, false, false, true, jetzt + 1, jetzt - 5, jetzt))
        assertEquals(Quellenrang.Zustand.Antwortet(120_000), Quellenrang.zustand(yahoo, false, false, true, 0, jetzt - 120_000, jetzt))
        assertEquals(Quellenrang.Zustand.NochNicht, Quellenrang.zustand(yahoo, false, false, true, 0, 0, jetzt))
        // Eine abgelaufene Pause zaehlt nicht mehr
        assertEquals(Quellenrang.Zustand.Antwortet(10), Quellenrang.zustand(yahoo, false, false, true, jetzt - 1, jetzt - 10, jetzt))
    }

    @Test
    fun quelleZuAnzeigeFuerDieNamenImKurs() {
        for (n in listOf(MassiveKurse.NAME, TiingoKurse.NAME, TwelveDataKurse.NAME, FinnhubKurse.NAME, FrankfurterKurse.NAME, EzbKurse.NAME, EigeneKurse.NAME, "Kraken", "Binance")) {
            assertNotNull(n, Quellenrang.quelleZuAnzeige(n))
        }
        assertNull(Quellenrang.quelleZuAnzeige(""))
        assertNull(Quellenrang.quelleZuAnzeige("NasdaqGS"))
        assertEquals(Q.EZB, Quellenrang.quelleZuAnzeige(EzbKurse.NAME)!!.schluessel)
        assertEquals(Q.EIGENE, Quellenrang.quelleZuAnzeige(EigeneKurse.NAME)!!.schluessel)
        // Nur Schlusskurse bekommen den Hinweis im Ticket
        assertNotNull(Quellenrang.schlusskursQuelle(MassiveKurse.NAME))
        assertNotNull(Quellenrang.schlusskursQuelle(EigeneKurse.NAME))
        assertNotNull(Quellenrang.schlusskursQuelle(EzbKurse.NAME))
        assertNull(Quellenrang.schlusskursQuelle(FinnhubKurse.NAME))
        assertNull(Quellenrang.schlusskursQuelle("Kraken"))
        assertNull(Quellenrang.schlusskursQuelle("NasdaqGS"))
    }

    // ------------------------------------------------------------ Zusatzquellen

    @Test
    fun zusatzquellenHaengenOhneEingriffInDieListeEin() {
        val vorher = Quellenrang.kette(Datenart.KURS)
        QuellenrangZusatz.testQuellen = listOf(Quellenrang.Quelle("test", "Testquelle", hosts = listOf("test.example")))
        QuellenrangZusatz.testEinhaenge = listOf(
            QuellenrangZusatz.Einhang(Datenart.KURS, setOf(Klasse.US_AKTIE), Quellenrang.Stufe("test"), hinter = Q.YAHOO),
            QuellenrangZusatz.Einhang(Datenart.KURS, setOf(Klasse.EU_AKTIE), Quellenrang.Stufe("test")),
        )
        assertEquals(listOf(Q.YAHOO, "test", Q.FINNHUB), Quellenrang.rangfolge(Datenart.KURS, Klasse.US_AKTIE).map { it.quelle }.take(3))
        // Ohne Angabe steht die Zusatzquelle vor der eigenen Kursdatei
        assertEquals(listOf(Q.YAHOO, "test", Q.EIGENE), Quellenrang.rangfolge(Datenart.KURS, Klasse.EU_AKTIE).map { it.quelle })
        assertTrue(Quellenrang.kette(Datenart.KURS, strikt = true).contains("test"))
        assertEquals(Q.YAHOO, Quellenrang.kette(Datenart.KURS).first())
        // Keine Doppelung bei erneutem Einhaengen
        assertEquals(1, Quellenrang.rangfolge(Datenart.KURS, Klasse.US_AKTIE).count { it.quelle == "test" })
        QuellenrangZusatz.testEinhaenge = null
        QuellenrangZusatz.testQuellen = null
        assertEquals(vorher, Quellenrang.kette(Datenart.KURS))
    }

    // ------------------------------------------------------------ Kennzahlen aus derselben Fuellung

    @Test
    fun kennzahlenLueckenWerdenGefuellt() {
        val k = KennzahlLuecken
        assertTrue(k.luecke(null))
        assertTrue(k.luecke(mapOf("trailingPE" to 20.0)))
        assertFalse(k.luecke(mapOf("trailingPE" to 20.0, "priceToBook" to 3.0)))
        // Vorhandene Werte bleiben, leere kommen aus dem Profil
        val m = k.ergaenzt(mapOf("trailingPE" to 20.0), 99.0, 3.0, 4.5, 2.0)
        assertEquals(20.0, m.getValue("trailingPE"), 0.0)
        assertEquals(3.0, m.getValue("priceToBook"), 0.0)
        assertEquals(4.5, m.getValue("epsTrailingTwelveMonths"), 0.0)
        assertEquals(0.02, m.getValue("trailingAnnualDividendYield"), 1e-12)
        // Leere Profilwerte erzeugen keine Felder
        assertTrue(k.ergaenzt(null, 0.0, 0.0, 0.0, 0.0).isEmpty())
        assertEquals(20, k.HOECHSTENS)
    }

    // ------------------------------------------------------------ Texte

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(QuellenrangTexte.schluessel(true), QuellenrangTexte.schluessel(false))
        for (de in listOf(true, false)) {
            for (a in Datenart.values()) assertTrue("$a $de", QuellenrangTexte.datenart(a, de).isNotBlank())
            for (k in Klasse.values()) assertTrue("$k $de", QuellenrangTexte.klasse(k, de).isNotBlank())
            for (b in Bedingung.values()) if (b != Bedingung.IMMER) assertTrue("$b $de", QuellenrangTexte.bedingung(b, de).isNotBlank())
            for (q in Quellenrang.QUELLEN) assertTrue(q.schluessel, q.anzeige(de).isNotBlank())
            for (k in QuellenrangTexte.schluessel(de)) {
                val t = QuellenrangTexte.text(de, k)
                assertFalse("$k $de", t.contains('—') || t.contains('–') || t.contains("..."))
            }
        }
        val z = QuellenrangTexte.zustand(Quellenrang.Zustand.Ruht(1L), { "x" }, { "14:30" }, true)
        assertEquals("ruht bis 14:30 nach Fehler", z)
        assertEquals("zuletzt geantwortet vor 2 Min.", QuellenrangTexte.zustand(Quellenrang.Zustand.Antwortet(120_000), { "vor 2 Min." }, { "" }, true))
        assertEquals("kein Schlüssel hinterlegt", QuellenrangTexte.zustand(Quellenrang.Zustand.KeinSchluessel, { "" }, { "" }, true))
    }

    @Test
    fun yahooZeigtDieTatsaechlichenErsatzquellen() {
        val namen = QuellenrangTexte.ersatzListe(true)
        for (n in listOf("Kraken", "Binance", "EZB", "Frankfurter")) assertTrue(n, n in namen)
        for (n in listOf("Finnhub", "Massive", "Tiingo", "Twelve Data")) assertTrue(n, namen.any { it.startsWith(n) && it.contains("Schlüssel") })
        assertEquals("Kraken", namen.first())
    }
}
