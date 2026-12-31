package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.i18n.Runde12Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqAbruf
import app.tryfolio.market.NasdaqAbrufe
import app.tryfolio.market.Symbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// round 12: outage test without network and with Yahoo disabled. Every order path trades only at a current price, empty displays
// state their reason, missing data never makes a verdict more favorable.
class Fassung081Runde12Test {

    private val jetzt = LocalDate.parse("2026-03-04").atTime(12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
    private fun priceQuoteOf(preis: Double, alterMs: Long, symbol: String = "UBER") = Quote(symbol, price = preis, updatedAt = jetzt - alterMs)

    // ------------------------------------------------------------ 1. trading price: one rule, every order path

    @Test fun ruleLivesInOnePlaceAndSkipsCachedPrices() {
        assertEquals(300_000L, Runde12.HANDEL_MAX_ALTER_MS)
        assertFalse(Runde12.isTradableQuote(null, jetzt))
        assertTrue(Runde12.isTradableQuote(priceQuoteOf(69.45, 10_000L), jetzt))
        assertTrue(Runde12.isTradableQuote(priceQuoteOf(69.45, 300_000L), jetzt))
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(69.45, 301_000L), jetzt))
        // remembered price of the last start: updatedAt lies hours back or is missing
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(69.45, 3 * 3_600_000L), jetzt))
        assertFalse(Runde12.isTradableQuote(Quote("UBER", price = 69.45), jetzt))
        assertFalse(Runde12.isTradableQuote(priceQuoteOf(0.0, 1_000L), jetzt))
        // Trading.isQuoteFresh is the same rule
        for (alter in listOf(0L, 299_999L, 300_000L, 300_001L, 9_999_999L)) {
            assertEquals(Trading.isQuoteFresh(priceQuoteOf(10.0, alter), jetzt), Runde12.isTradableQuote(priceQuoteOf(10.0, alter), jetzt))
        }
    }

    @Test fun ticketPriceWithoutCurrentPriceIsNull() {
        assertEquals(6.96, Runde12.ticketPrice(priceQuoteOf(69.45, 1_000L), jetzt, 6.96), 1e-9)
        assertEquals(0.0, Runde12.ticketPrice(priceQuoteOf(69.45, 600_000L), jetzt, 6.96), 1e-9)
        assertEquals(0.0, Runde12.ticketPrice(null, jetzt, 6.96), 1e-9)
    }

    private val schein = Derivative(id = "mf1", underlying = "UBER", underlyingName = "Uber", kind = DerivativeKind.KO_LONG, strike = 60.0, barrier = 60.0)

    private fun order(art: OrderType, seite: Side, limit: Double, produkt: Derivative? = null, id: String = "o1") =
        Order(id, produkt?.id ?: "UBER", "Uber", "UBER", seite, art, 1.0, limit, createdAt = jetzt - 3_600_000L, derivative = produkt)

    private fun accountOf(o: Order) = Trading.placeOrder(Account(cash = 100_000.0), o)

    @Test fun stockLimitOrderNotTriggeredWithoutCurrentPrice() {
        val a = accountOf(order(OrderType.LIMIT, Side.BUY, 1_000.0))
        val alt = Trading.runOrders(a, mapOf("UBER" to priceQuoteOf(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertTrue(alt.transactions.none { it.type == TxType.BUY })
        val frisch = Trading.runOrders(a, mapOf("UBER" to priceQuoteOf(69.45, 1_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.FILLED, frisch.orders.single().status)
    }

    @Test fun derivativeLimitOrderNotTriggeredWithoutUnderlyingPrice() {
        val a = accountOf(order(OrderType.LIMIT, Side.BUY, 1_000.0, schein))
        val alt = Trading.runOrders(a, mapOf("UBER" to priceQuoteOf(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertTrue(alt.positions.isEmpty())
        val ohne = Trading.runOrders(a, emptyMap(), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, ohne.orders.single().status)
        val frisch = Trading.runOrders(a, mapOf("UBER" to priceQuoteOf(69.45, 1_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.FILLED, frisch.orders.single().status)
    }

    @Test fun stopOrderNotTriggeredWithoutCurrentPrice() {
        val pos = app.tryfolio.data.Position("UBER", "Uber", "UBER", 10.0, 50.0, jetzt - 86_400_000L)
        val a = Trading.placeOrder(Account(cash = 1_000.0, positions = listOf(pos)), order(OrderType.STOP, Side.SELL, 80.0))
        val alt = Trading.runOrders(a, mapOf("UBER" to priceQuoteOf(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertEquals(10.0, alt.positions.single().qty, 1e-9)
    }

    @Test fun savingsPlanDoesNotRunWithoutCurrentPrice() {
        val tag = LocalDate.parse("2026-03-16").atTime(12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val plan = SavingsPlan("p", "UBER", "Uber", 100.0, 2, createdAt = LocalDate.parse("2026-02-01").atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli())
        val konto = Account(cash = 500.0, plans = listOf(plan))
        val alt = Trading.runPlans(konto, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = tag - 3_600_000L)), tag)
        assertTrue(alt.transactions.none { it.type == TxType.BUY })
        assertEquals(0, alt.plans.single().executions)
        val frisch = Trading.runPlans(konto, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = tag - 1_000L)), tag)
        assertEquals(1, frisch.plans.single().executions)
    }

    // ------------------------------------------------------------ 2, 3. reasons instead of empty displays

    @Test fun reasonNamesNetworkFirstThenDisabledPrimarySource() {
        assertEquals(Runde12.Grund.NETZ, Runde12.groundFor(ohneVerbindung = true, hauptquelleAus = true))
        assertEquals(Runde12.Grund.NETZ, Runde12.groundFor(true, false))
        assertEquals(Runde12.Grund.QUELLE_AUS, Runde12.groundFor(false, true))
        assertEquals(Runde12.Grund.UNBEKANNT, Runde12.groundFor(false, false))
    }

    @Test fun disabledYahooIsNoLongerPrimaryInHeader() {
        val stufen = listOf(Quellenrang.Q.YAHOO, Quellenrang.Q.FINNHUB, Quellenrang.Q.MASSIVE)
        assertEquals(Quellenrang.Q.YAHOO, Runde12.primarySource(stufen) { true })
        assertEquals(Quellenrang.Q.FINNHUB, Runde12.primarySource(stufen) { it != Quellenrang.Q.YAHOO })
        assertNull(Runde12.primarySource(stufen) { false })
    }

    @Test fun disabledYahooBlocksAllYahooUrlsAtHttpLevel() {
        // the interception of the sources aborts every fetch to these hosts; therefore portfolio and pages do not go past it to Yahoo
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.sourceKeyForHost("query1.finance.yahoo.com"))
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.sourceKeyForHost("query2.finance.yahoo.com"))
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.sourceKeyForHost("fc.yahoo.com"))
        val vorher = Quellenwahl.ausFlow.value
        try {
            Quellenwahl.setTo(setOf(Quellenrang.Q.YAHOO))
            assertFalse(Quellenwahl.allowed(Quellenrang.Q.YAHOO))
            assertTrue(Quellenwahl.isMainSourceOff())
        } finally {
            Quellenwahl.setTo(vorher)
        }
    }

    @Test fun stockFinderAbortsWithYahooOffOrOffline() {
        assertTrue(Runde12.shouldAbortMetrics(sammelLeer = true, ohneVerbindung = true, yahooAus = false, anzahl = 5, ergaenzungMax = 20))
        assertTrue(Runde12.shouldAbortMetrics(true, false, true, 100, 20))
        // small lists (security page) keep the supplement from other sources
        assertFalse(Runde12.shouldAbortMetrics(true, false, true, 5, 20))
        assertFalse(Runde12.shouldAbortMetrics(false, true, true, 100, 20))
        assertFalse(Runde12.shouldAbortMetrics(true, false, false, 100, 20))
    }

    @Test fun loadingIndicatorDoesNotLastForever() {
        assertFalse(Runde12.isDeadlineExpired(1_000L, 1_000L + 19_999L))
        assertTrue(Runde12.isDeadlineExpired(1_000L, 1_000L + Runde12.LADEFRIST_MS))
        assertTrue(Runde12.isDeadlineExpired(5_000L, 1_000L))
    }

    @Test fun tilesWithoutReferencePriceAreCounted() {
        assertEquals(2, Runde12.unchangedCount(listOf(1.0, null, -0.5, null)))
        assertEquals(0, Runde12.unchangedCount(emptyList()))
    }

    // ------------------------------------------------------------ 6. type from remembered master data

    @Test fun cachedShareClassSurvivesOffline() {
        assertEquals("art|ZZETF", Runde12.assetTypeKey("ZZETF"))
        val gelesen = Runde12.parseAssetType("art|ZZETF", "ETF")
        assertEquals("ZZETF" to AssetType.ETF, gelesen)
        assertNull(Runde12.parseAssetType("ZZETF", "ETF"))
        assertNull(Runde12.parseAssetType("art|ZZETF", "Unsinn"))
        assertNull(Runde12.parseAssetType("art|", "ETF"))
        // read in at startup: the ETF is an ETF without a fetch and not a stock
        gelesen?.let { (s, a) -> Symbols.rememberAssetType(s, a) }
        assertEquals(AssetType.ETF, Symbols.typeOf("ZZETF"))
        assertEquals(AssetType.STOCK, Symbols.typeOf("ZZAKTIE"))
    }

    // ------------------------------------------------------------ 5. ratings with missing data

    @Test fun firmVerdictOnlyIfMissingCriteriaCannotChangeIt() {
        val stufe = { p: Int -> if (p >= 4) "kauf" else if (p < 0) "minus" else "mitte" }
        assertEquals("kauf", Runde12.fixedVerdict(4, 0, stufe))
        assertNull(Runde12.fixedVerdict(1, 3, stufe))
        assertEquals("kauf", Runde12.fixedVerdict(9, 3, stufe))
        assertEquals("minus", Runde12.fixedVerdict(-9, 3, stufe))
        // property: a fixed verdict is the same in every outcome, so never more favorable than with all data
        for (p in -13..13) for (f in 0..13) {
            val u = Runde12.fixedVerdict(p, f, stufe)
            if (u != null) {
                assertEquals(u, stufe(p - f)); assertEquals(u, stufe(p + f))
            }
        }
    }

    private fun fullValue() = Levermann.Eingabe(
        ekRendite = 25.0, ebitMarge = 15.0, ekQuote = 30.0, kgv = 10.0, kgvSchnitt = 10.0, note = 3.0, analysten = 10, zahlen = 2.0,
        revision = 6.0, kurs6 = 6.0, kurs12 = 6.0, umkehr = listOf(-1.0, -1.0, -1.0), gewinnwachstum = 10.0, boersenwert = 10e9,
    )

    @Test fun levermannWithAllDataJudgesAsBefore() {
        val e = Levermann.computeFrom(fullValue())
        assertTrue(e.vollstaendig)
        assertEquals(Bewertungsblick.Ampel.GRUEN, Levermann.trafficLightOf(e))
        assertEquals(true, e.kauf)
    }

    @Test fun levermannWithPartialDataGivesNoBetterVerdict() {
        // outage test: without network metrics and price series are missing, the available ones give +4 of 13
        val e = Levermann.computeFrom(Levermann.Eingabe(ekRendite = 25.0, kgv = 10.0, kurs6 = 6.0, kurs12 = 6.0, boersenwert = 10e9))
        assertFalse(e.vollstaendig)
        assertTrue(e.bewertet < e.moeglich)
        assertEquals(13, e.moeglich)
        assertEquals(4, e.punkte)
        // no "Eher kaufend" (leaning buy) and no yellow rating from the few numbers: no verdict
        assertNull(Levermann.trafficLightOf(e))
        assertNull(e.kauf)
    }

    @Test fun levermannWithMissingDataKeepsFirmVerdict() {
        // two criteria are missing, even with two minus points the threshold would be reached
        val e = Levermann.computeFrom(fullValue().copy(zahlen = null, revision = null))
        assertFalse(e.vollstaendig)
        assertEquals(Bewertungsblick.Ampel.GRUEN, Levermann.trafficLightOf(e))
        // without all data: no rating
        assertNull(Levermann.trafficLightOf(Levermann.computeFrom(Levermann.Eingabe())))
    }

    private fun piotroskiFixture(vararg p: Boolean?) = Qualitaet.Piotroski(
        "2025", "2024", p.mapIndexed { i, b -> Qualitaet.Pruefung(Qualitaet.Punkt.entries[i], b) },
    )

    @Test fun piotroskiLevelNeedsSolidBasis() {
        // all nine checked: as before
        assertEquals(Qualitaet.Stufe.STARK, Qualitaet.levelOf(piotroskiFixture(true, true, true, true, true, true, true, false, false)))
        assertEquals(Qualitaet.Stufe.SCHWACH, Qualitaet.levelOf(piotroskiFixture(true, true, true, false, false, false, false, false, false)))
        // six checked, six met: with the three missing it would be 6 to 9 points, so medium or strong
        assertNull(Qualitaet.levelOf(piotroskiFixture(true, true, true, true, true, true, null, null, null)))
        // eight checked, seven met: strong in every outcome
        assertEquals(Qualitaet.Stufe.STARK, Qualitaet.levelOf(piotroskiFixture(true, true, true, true, true, true, true, false, null)))
        // below six checked no level
        assertNull(Qualitaet.levelOf(piotroskiFixture(true, true, true, true, true, null, null, null, null)))
    }

    @Test fun balanceFromLittleDataCarriesACaveat() {
        val eins = BullBear.balanceScale(listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM)))
        assertNotNull(eins)
        assertEquals(1, eins!!.anzahl)
        assertTrue(eins.duenn)
        val drei = BullBear.balanceScale(List(3) { BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM) })
        assertFalse(drei!!.duenn)
        // scales without point score (commodities) get no reservation
        assertFalse(BullBear.Waage(10, BullBear.Stufe.AUSGEWOGEN, 1.0, 0.5).duenn)
    }

    // ------------------------------------------------------------ Nasdaq pause after network return

    @Test fun networkRecoveryReachesAllNasdaqFetchers() = kotlinx.coroutines.runBlocking {
        val zeit = 1_000_000L
        val kalender = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        val kette = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kalender.fetchOrGet("a", { 60_000L }) { it }
        kette.fetchOrGet("b", { 60_000L }) { it }
        assertTrue(kalender.isPaused())
        assertTrue(kette.isPaused())
        NasdaqAbrufe.onNetworkRestored()
        assertFalse(kalender.isPaused())
        assertFalse(kette.isPaused())
        // a rejection stays
        val abgelehnt = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(429, null) }, uhr = { zeit }, abstandMs = 0)
        abgelehnt.fetchOrGet("c", { 60_000L }) { it }
        NasdaqAbrufe.onNetworkRestored()
        assertTrue(abgelehnt.isPaused())
    }

    @Test fun optionChainDoesNotTreatOfflineAsLongPauseError() = kotlinx.coroutines.runBlocking {
        // the Nasdaq chain uses the same fetcher: code 0 pauses only ten seconds and does not count as an error
        var zeit = 1_000_000L
        val kette = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kette.fetchOrGet("kette", { 60_000L }) { it }
        assertTrue(kette.isPaused())
        zeit += 10_001L
        assertFalse(kette.isPaused())
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsHaveBothLanguagesWithSameKeys() {
        assertEquals(Runde12Texte.keyOf(true), Runde12Texte.keyOf(false))
        for (s in Runde12Texte.keyOf(true)) {
            val de = Runde12Texte.text(true, s, "A", "B")
            val en = Runde12Texte.text(false, s, "A", "B")
            assertTrue(s, de.isNotBlank() && en.isNotBlank())
            // no dashes, no questions
            for (t in listOf(de, en)) {
                assertFalse(s, t.contains('–') || t.contains('—') || t.contains(" - "))
                assertFalse(s, t.contains('?'))
                assertFalse(s, t.contains("{0}") || t.contains("{1}"))
            }
        }
    }

    @Test fun textPlaceholdersAreFilled() {
        assertEquals("Unvollständig: 3 von 13 Kriterien", Runde12Texte.text(true, "lev.unvoll", "3", "13"))
        assertEquals("Incomplete: 3 of 13 criteria", Runde12Texte.text(false, "lev.unvoll", "3", "13"))
        assertEquals("Ohne aktuellen Kurs kann nicht gehandelt werden. Yahoo Finance ist abgeschaltet.", Runde12Texte.text(true, "han.aus", "Yahoo Finance"))
    }
}
