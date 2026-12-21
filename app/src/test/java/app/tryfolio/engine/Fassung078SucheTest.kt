package app.tryfolio.engine

import app.tryfolio.engine.Suchgruppen.KryptoListe
import app.tryfolio.engine.Suchgruppen.KryptoZeile
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.market.Catalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Search: entry points indices, commodities, currencies and the lists of the crypto page; invented prices, offline.
class Fassung078SucheTest {

    private val katalog: Catalog.Data by lazy {
        val datei = listOf(File("src/main/assets/katalog.json"), File("app/src/main/assets/katalog.json"), File("../app/src/main/assets/katalog.json")).first { it.exists() }
        Json { ignoreUnknownKeys = true }.decodeFromString(Catalog.Data.serializer(), datei.readText())
    }

    private fun signalUnderlyings(klasse: String) = katalog.basiswerte.filter { it.k == klasse }.map { it.s }

    // ------------------------------------------------------------ Commodities

    @Test
    fun commodityGroups() {
        assertEquals("EDELMETALLE", Suchgruppen.commodityGroup("GC=F"))
        assertEquals("EDELMETALLE", Suchgruppen.commodityGroup("PA=F"))
        assertEquals("ENERGIE", Suchgruppen.commodityGroup("BZ=F"))
        assertEquals("ENERGIE", Suchgruppen.commodityGroup("ng=f"))
        assertEquals("INDUSTRIEMETALLE", Suchgruppen.commodityGroup("HG=F"))
        assertEquals("INDUSTRIEMETALLE", Suchgruppen.commodityGroup("ALI=F"))
        assertEquals("AGRAR", Suchgruppen.commodityGroup("KC=F"))
        assertEquals("AGRAR", Suchgruppen.commodityGroup("LE=F"))
        assertEquals("", Suchgruppen.commodityGroup("XX=F"))
        assertEquals("", Suchgruppen.commodityGroup("AAPL"))
    }

    @Test
    fun everyCommodityHasAGroup() {
        val alle = signalUnderlyings("ROHSTOFF") + Suchgruppen.ROHSTOFFE.map { it.symbol }
        assertTrue(alle.size >= 20)
        for (s in alle) assertTrue(s, Suchgruppen.commodityGroup(s) in Suchgruppen.ROHSTOFF_GRUPPEN)
        // Every group is filled
        for (g in Suchgruppen.ROHSTOFF_GRUPPEN) assertTrue(g, alle.any { Suchgruppen.commodityGroup(it) == g })
    }

    // ------------------------------------------------------------ Currencies

    @Test
    fun currencyGroups() {
        assertEquals("HAUPT", Suchgruppen.currencyGroup("EURUSD=X"))
        assertEquals("HAUPT", Suchgruppen.currencyGroup("EURJPY=X"))
        assertEquals("HAUPT", Suchgruppen.currencyGroup("GBPEUR=X"))
        assertEquals("NEBEN", Suchgruppen.currencyGroup("EURSEK=X"))
        assertEquals("NEBEN", Suchgruppen.currencyGroup("EURHKD=X"))
        assertEquals("SCHWELLEN", Suchgruppen.currencyGroup("EURTRY=X"))
        assertEquals("SCHWELLEN", Suchgruppen.currencyGroup("EURPLN=X"))
        assertEquals("OHNE_EURO", Suchgruppen.currencyGroup("USDJPY=X"))
        assertEquals("OHNE_EURO", Suchgruppen.currencyGroup("AUDUSD=X"))
        assertEquals("", Suchgruppen.currencyGroup("EURXXX=X"))
        assertEquals("", Suchgruppen.currencyGroup("EUR=X"))
    }

    @Test
    fun everyPairHasAGroup() {
        val alle = signalUnderlyings("WAEHRUNG") + Suchgruppen.WAEHRUNGEN.map { it.symbol }
        for (s in alle) assertTrue(s, Suchgruppen.currencyGroup(s) in Suchgruppen.WAEHRUNGS_GRUPPEN)
        for (g in Suchgruppen.WAEHRUNGS_GRUPPEN) assertTrue(g, alle.any { Suchgruppen.currencyGroup(it) == g })
        // The extra list names only pairs against the euro and no pair twice
        assertTrue(Suchgruppen.WAEHRUNGEN.all { it.symbol.startsWith("EUR") && it.symbol.endsWith("=X") && it.de == "EUR/" + it.waehrung })
        assertEquals(alle.size, alle.distinct().size)
    }

    // ------------------------------------------------------------ Indices

    @Test
    fun indexRegions() {
        assertEquals("DEUTSCHLAND", Suchgruppen.indexRegion("DE"))
        assertEquals("EUROPA", Suchgruppen.indexRegion("ES"))
        assertEquals("EUROPA", Suchgruppen.indexRegion("EU"))
        assertEquals("NORDAMERIKA", Suchgruppen.indexRegion("CA"))
        assertEquals("ASIEN_PAZIFIK", Suchgruppen.indexRegion("KR"))
        assertEquals("SCHWELLENLAENDER", Suchgruppen.indexRegion("BR"))
        // The catalogue's region applies, unless it is only „GLOBAL“
        assertEquals("EUROPA", Suchgruppen.indexRegion("", "EUROPA"))
        assertEquals("NORDAMERIKA", Suchgruppen.indexRegion("US", "GLOBAL"))
        assertEquals("GLOBAL", Suchgruppen.indexRegion(""))
    }

    @Test
    fun everyIndexHasARegionFromTheSelection() {
        for (u in katalog.basiswerte.filter { it.k == "INDEX" }) assertTrue(u.s, Suchgruppen.indexRegion(u.c, u.r) in Suchgruppen.REGIONEN)
        for (w in Suchgruppen.INDIZES) assertTrue(w.symbol, Suchgruppen.indexRegion(w.land) in Suchgruppen.REGIONEN)
        val alle = signalUnderlyings("INDEX") + Suchgruppen.INDIZES.map { it.symbol }
        assertEquals(alle.size, alle.distinct().size)
        assertTrue(alle.size >= 40)
    }

    // ------------------------------------------------------------ Crypto

    @Test
    fun cryptoCategories() {
        assertEquals("UNI", Suchgruppen.cryptoTicker("UNI7083-EUR"))
        assertEquals("BTC", Suchgruppen.cryptoTicker("btc-usd"))
        assertEquals("LAYER1", Suchgruppen.cryptoCategory("BTC-EUR"))
        assertEquals("LAYER1", Suchgruppen.cryptoCategory("ETH-USD"))
        assertEquals("ZAHLUNG", Suchgruppen.cryptoCategory("XRP-EUR"))
        assertEquals("STABLECOIN", Suchgruppen.cryptoCategory("USDT-EUR"))
        assertEquals("DEFI", Suchgruppen.cryptoCategory("UNI7083-EUR"))
        assertEquals("INFRASTRUKTUR", Suchgruppen.cryptoCategory("POL28321-EUR"))
        assertEquals("MEME", Suchgruppen.cryptoCategory("DOGE-EUR"))
        assertEquals("", Suchgruppen.cryptoCategory("ABC-EUR"))
        val alle = signalUnderlyings("KRYPTO") + Suchgruppen.KRYPTO.map { it.symbol }
        assertEquals(alle.size, alle.distinct().size)
        for (s in alle) assertTrue(s, Suchgruppen.cryptoCategory(s) in Suchgruppen.KRYPTO_KATEGORIEN)
        for (k in Suchgruppen.KRYPTO_KATEGORIEN) assertTrue(k, alle.any { Suchgruppen.cryptoCategory(it) == k })
    }

    private val zeilen = listOf(
        KryptoZeile("BTC-EUR", "Bitcoin", kurs = 60_000.0, tag = 1.0, woche = -4.0, marktwert = 1_200e9, umsatz = 20e9, hoch52 = 90_000.0),
        KryptoZeile("ETH-EUR", "Ethereum", kurs = 2_000.0, tag = -2.0, woche = 6.0, marktwert = 240e9, umsatz = 12e9, hoch52 = 4_000.0),
        KryptoZeile("USDT-EUR", "Tether", kurs = 0.9, tag = 0.0, woche = 0.1, marktwert = 150e9, umsatz = 40e9, hoch52 = 0.95),
        KryptoZeile("DOGE-EUR", "Dogecoin", kurs = 0.1, tag = 8.0, woche = -1.0, marktwert = 15e9, umsatz = 1e9, hoch52 = 0.1),
        KryptoZeile("LINK-EUR", "Chainlink"),
    )

    @Test
    fun listOrder() {
        fun tickerOf(l: KryptoListe, woche: Boolean = false, kategorie: String = "") = Suchgruppen.cryptoList(zeilen, l, woche, kategorie).map { it.symbol.substringBefore('-') }
        assertEquals(listOf("BTC", "ETH", "USDT", "DOGE"), tickerOf(KryptoListe.MARKTWERT))
        assertEquals(listOf("USDT", "BTC", "ETH", "DOGE"), tickerOf(KryptoListe.UMSATZ))
        // Winners only positive, losers only negative; unchanged is in neither of the two
        assertEquals(listOf("DOGE", "BTC"), tickerOf(KryptoListe.GEWINNER))
        assertEquals(listOf("ETH"), tickerOf(KryptoListe.VERLIERER))
        // Stablecoins head no winner, loser or distance list (Runde 8a), only their own category
        assertEquals(listOf("ETH"), tickerOf(KryptoListe.GEWINNER, woche = true))
        assertEquals(listOf("USDT"), tickerOf(KryptoListe.GEWINNER, woche = true, kategorie = "STABLECOIN"))
        assertEquals(listOf("BTC", "DOGE"), tickerOf(KryptoListe.VERLIERER, woche = true))
        // At the high first
        assertEquals(listOf("DOGE", "BTC", "ETH"), tickerOf(KryptoListe.HOCH))
        assertEquals(listOf("BTC", "ETH"), tickerOf(KryptoListe.MARKTWERT, kategorie = "LAYER1"))
        assertEquals(listOf("DOGE"), tickerOf(KryptoListe.GEWINNER, kategorie = "MEME"))
        assertTrue(tickerOf(KryptoListe.MARKTWERT, kategorie = "DEFI").isEmpty())
    }

    @Test
    fun distanceToHigh() {
        assertEquals(33.333, zeilen[0].unterHoch!!, 0.001)
        assertEquals(50.0, zeilen[1].unterHoch!!, 1e-9)
        assertEquals(0.0, zeilen[3].unterHoch!!, 1e-9)
        // A price above the reported high counts as at the high, without price or high there is no distance
        assertEquals(0.0, KryptoZeile("X-EUR", "X", kurs = 11.0, hoch52 = 10.0).unterHoch!!, 1e-9)
        assertNull(zeilen[4].unterHoch)
        assertNull(KryptoZeile("X-EUR", "X", kurs = 11.0).unterHoch)
    }

    @Test
    fun bitcoinDominance() {
        val a = Suchgruppen.bitcoinDominance(zeilen)!!
        assertEquals(1_200.0 / 1_605.0 * 100.0, a.first, 1e-9)
        assertEquals(4, a.second)
        // Without Bitcoin, without Bitcoin's market value or with too many gaps no number
        assertNull(Suchgruppen.bitcoinDominance(zeilen.drop(1)))
        assertNull(Suchgruppen.bitcoinDominance(listOf(zeilen[0].copy(marktwert = 0.0), zeilen[1])))
        assertNull(Suchgruppen.bitcoinDominance(zeilen + KryptoZeile("A-EUR", "A")))
        assertNull(Suchgruppen.bitcoinDominance(emptyList()))
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun everyGroupHasANameInBothLanguages() {
        val schluessel = Suchgruppen.ROHSTOFF_GRUPPEN + Suchgruppen.WAEHRUNGS_GRUPPEN + Suchgruppen.KRYPTO_KATEGORIEN
        assertEquals(schluessel.size, schluessel.distinct().size)
        for (k in schluessel) {
            assertNotEquals(k, De.suGroup(k))
            assertNotEquals(k, En.suGroup(k))
        }
        for (l in KryptoListe.entries) {
            assertNotEquals(l.name, De.kyList(l.name)); assertNotEquals(l.name, En.kyList(l.name))
            for (w in listOf(false, true)) { assertNotEquals(l.name, De.kyListTitle(l.name, w)); assertNotEquals(l.name, En.kyListTitle(l.name, w)) }
        }
    }
}
