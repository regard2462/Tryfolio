package app.tryfolio.engine

import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Gezielte Tests fuer die bestaetigten AppState-, Markt- und Widget-Fixes (Nr. 2, 4b/4c, 7, 10, 11).
class Fassung084B11AppStateTest {

    private fun quelltext(relativ: String): String {
        val f = listOf(File("src/$relativ"), File("app/src/$relativ"), File("../app/src/$relativ")).first { it.exists() }
        return f.readText()
    }

    // --- Nr. 2: waehrungJeEuro bei Waehrungswechsel ---

    @Test
    fun waehrungswechselUebernimmtNeuenFxKursStattAltenKursZuBehalten() {
        val neu = AppState.waehrungJeEuroFuerWechsel(
            bisherigeWaehrung = "JPY",
            bisherigerKurs = 165.0,
            neueWaehrung = "CHF",
            fxKurse = mapOf("EUR" to 1.0, "CHF" to 0.94, "JPY" to 165.0),
        )
        assertEquals(0.94, neu, 1e-9)
    }

    @Test
    fun waehrungswechselOhneFxTabelleSetztWaehrungJeEuroAufNullStattAltenKurs() {
        val neu = AppState.waehrungJeEuroFuerWechsel(
            bisherigeWaehrung = "JPY",
            bisherigerKurs = 165.0,
            neueWaehrung = "CHF",
            fxKurse = mapOf("EUR" to 1.0),
        )
        assertEquals(0.0, neu, 1e-9)
    }

    @Test
    fun unveraenderteWaehrungOfflineBehaeltBisherigenKursAberEinrichtenErzwingtNeu() {
        val gleich = AppState.waehrungJeEuroFuerWechsel(
            bisherigeWaehrung = "CHF",
            bisherigerKurs = 0.94,
            neueWaehrung = "CHF",
            fxKurse = mapOf("EUR" to 1.0),
        )
        assertEquals(0.94, gleich, 1e-9)

        val neuEinrichten = AppState.waehrungJeEuroFuerWechsel(
            bisherigeWaehrung = "CHF",
            bisherigerKurs = 0.94,
            neueWaehrung = "CHF",
            fxKurse = mapOf("EUR" to 1.0),
            erzwingeNeu = true,
        )
        assertEquals(0.0, neuEinrichten, 1e-9)
    }

    // --- Nr. 10: profilUebernehmen rechnet Je-Aktie-Felder in Handelswaehrung um ---

    @Test
    fun profilUebernehmenOhneEigenRechnetDividendeKursUndMehrFelderMitFaktorUm() {
        val dkkProfil = MarketApi.Profile(
            financialCurrency = "DKK",
            targetPrice = 750.0,
            targetLow = 600.0,
            targetHigh = 900.0,
            recommendation = "buy",
            recommendationMean = 2.0,
            analystCount = 24,
            eps = 22.0,
            dividendRate = 11.4,
            currentPrice = 700.0,
            mehr = MarketApi.MehrKennzahlen(
                kurszielMedian = 740.0,
                buchwertJeAktie = 30.0,
                gewinnErwartet = 25.0,
            ),
        )
        val faktor = 0.134 // DKK -> EUR
        val uebernommen = AppState.profilUebernehmen(eigen = null, mp = dkkProfil, faktor = faktor)

        assertEquals(11.4 * faktor, uebernommen.dividendRate, 1e-9)
        assertEquals(700.0 * faktor, uebernommen.currentPrice, 1e-9)
        assertEquals(750.0 * faktor, uebernommen.targetPrice, 1e-9)
        assertEquals(600.0 * faktor, uebernommen.targetLow, 1e-9)
        assertEquals(900.0 * faktor, uebernommen.targetHigh, 1e-9)
        assertEquals(740.0 * faktor, uebernommen.mehr.kurszielMedian, 1e-9)
        assertEquals(30.0 * faktor, uebernommen.mehr.buchwertJeAktie, 1e-9)
        // Berichtswaehrungs-Felder bleiben in financialCurrency (DKK)
        assertEquals("DKK", uebernommen.financialCurrency)
        assertEquals(22.0, uebernommen.eps, 1e-9)
        assertEquals(25.0, uebernommen.mehr.gewinnErwartet, 1e-9)
    }

    @Test
    fun profilUebernehmenOhneFaktorLeertFremdwaehrungsFelderBeiEigenNull() {
        val dkkProfil = MarketApi.Profile(
            financialCurrency = "DKK",
            targetPrice = 750.0,
            analystCount = 24,
            dividendRate = 11.4,
            currentPrice = 700.0,
            mehr = MarketApi.MehrKennzahlen(kurszielMedian = 740.0, buchwertJeAktie = 30.0),
        )
        for (ungueltig in listOf(null, 0.0, -1.0, Double.NaN)) {
            val uebernommen = AppState.profilUebernehmen(eigen = null, mp = dkkProfil, faktor = ungueltig)
            assertEquals(0.0, uebernommen.dividendRate, 1e-9)
            assertEquals(0.0, uebernommen.currentPrice, 1e-9)
            assertEquals(0.0, uebernommen.targetPrice, 1e-9)
            assertEquals(0.0, uebernommen.mehr.kurszielMedian, 1e-9)
            assertEquals(0.0, uebernommen.mehr.buchwertJeAktie, 1e-9)
        }
    }

    @Test
    fun profilUebernehmenMitEigenBehaeltEigeneDividendeUndErgaenztUmgerechneteKursziele() {
        val eigen = MarketApi.Profile(dividendRate = 1.5, currentPrice = 95.0)
        val mp = MarketApi.Profile(
            targetPrice = 750.0,
            targetLow = 600.0,
            targetHigh = 900.0,
            recommendation = "buy",
            recommendationMean = 2.0,
            analystCount = 20,
            dividendRate = 11.4,
            mehr = MarketApi.MehrKennzahlen(kurszielMedian = 740.0),
        )
        val faktor = 0.134
        val uebernommen = AppState.profilUebernehmen(eigen = eigen, mp = mp, faktor = faktor)

        assertEquals(1.5, uebernommen.dividendRate, 1e-9)
        assertEquals(95.0, uebernommen.currentPrice, 1e-9)
        assertEquals(750.0 * faktor, uebernommen.targetPrice, 1e-9)
        assertEquals(740.0 * faktor, uebernommen.mehr.kurszielMedian, 1e-9)
    }

    // --- Nr. 11: MarketRepository.usdKurs laedt fehlenden US-Ticker nach ---

    @Test
    fun usdKursLaedtFehlendenUsTickerUeberNachladenStattNullOderEurUmrechnung() = runBlocking {
        val repo = MarketRepository(MarketApi(), CoroutineScope(Dispatchers.Unconfined))
        val angefragt = mutableListOf<String>()
        val kurs = repo.usdKurs("SAP.DE", "SAP") { t ->
            angefragt += t
            Quote(symbol = t, price = 210.0, nativePrice = 231.5, nativeCurrency = "USD")
        }
        assertEquals(listOf("SAP"), angefragt)
        assertEquals(231.5, kurs!!, 1e-9)
    }

    @Test
    fun usdKursLiefertNullWennNachladenKeinenUsdKursLiefertOderTickerLeerIst() = runBlocking {
        val repo = MarketRepository(MarketApi(), CoroutineScope(Dispatchers.Unconfined))
        val nichtUsd = repo.usdKurs("SAP.DE", "SAP") { t ->
            Quote(symbol = t, price = 210.0, nativePrice = 210.0, nativeCurrency = "EUR")
        }
        assertNull(nichtUsd)

        var aufgerufen = false
        val leer = repo.usdKurs("SAP.DE", "") {
            aufgerufen = true
            Quote(symbol = "SAP", nativePrice = 231.5, nativeCurrency = "USD")
        }
        assertNull(leer)
        assertFalse(aufgerufen)
    }

    // --- Nr. 4b/4c & Nr. 7: Vertragspruefungen fuer wikiCache und TryfolioWidget ---

    @Test
    fun wikiCacheIstConcurrentHashMapUndCachedKeineLeereAntwort() {
        val text = quelltext("main/java/app/tryfolio/AppState.kt")
        assertTrue(
            "wikiCache muss ConcurrentHashMap sein",
            text.contains("private val wikiCache = ConcurrentHashMap<String, Pair<Long, WikiInteresse?>>()"),
        )
        assertTrue(
            "Leere wikiAufrufe duerfen nicht 6 Stunden als null gecached werden",
            text.contains("market.wikiAufrufe(sprache, artikel) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null"),
        )
    }

    @Test
    fun tryfolioWidgetRendertNurAngeforderteIdsAsynchronMitGoAsync() {
        val text = quelltext("android/java/app/tryfolio/plattform/Widgets.kt")
        assertTrue("onUpdate braucht goAsync()", text.contains("val pending = goAsync()"))
        assertTrue("Widget-Hintergrund braucht Dispatchers.Default", text.contains("Dispatchers.Default"))
        assertTrue("goAsync braucht pending.finish() im finally", text.contains("pending.finish()"))
        assertTrue(
            "onUpdate zeichnet nur die angeforderten appWidgetIds dieser Klasse",
            text.contains("Widgets.zeichnen(appContext, klasse, ids)"),
        )
        assertTrue(
            "Widgets.zeichnen(c, klasse, appWidgetIds) muss vorhanden sein",
            text.contains("fun zeichnen(c: Context, klasse: Class<*>, appWidgetIds: IntArray)"),
        )
    }
}
