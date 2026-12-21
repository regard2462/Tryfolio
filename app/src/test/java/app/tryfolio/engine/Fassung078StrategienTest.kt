package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Position
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Quote
import app.tryfolio.data.Side
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Validity
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Pruefung
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.StrategieTexte
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone

// 0.78: finder presets for setups, bell on a rule of the strategy test, stop distance from the ATR, evaluation of one's
// own trades and stop sale with a linked target.
class Fassung078StrategienTest {
    private val zone = java.time.ZoneId.of("Europe/Berlin")
    private var zoneVorher: TimeZone? = null
    private var zeitenVorher: MarketHours.Zeiten? = null
    private val tagMs = 86_400_000L

    @Before fun beforeThat() {
        zoneVorher = TimeZone.getDefault()
        zeitenVorher = MarketHours.zeiten
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        MarketHours.zeiten = MarketHours.DEUTSCHLAND
    }

    @After fun nach() {
        TimeZone.setDefault(zoneVorher)
        zeitenVorher?.let { MarketHours.zeiten = it }
    }

    // ------------------------------------------------------------ Finder presets

    private val jetzt = 1_800_000_000_000L

    private fun stockOf(
        symbol: String, jahr: Double? = null, linie200: Double? = null, boersenwert: Double? = 1e9, mitKerzen: Boolean = true,
        werte: Map<Feld, Double> = emptyMap(),
    ) = Aktienfinder.Daten(symbol, symbol, "US", jahr = jahr, linie200 = linie200, boersenwert = boersenwert, mitKerzen = mitKerzen, werte = werte)

    private fun v(id: String) = FinderVorlagen.templateOf(id)!!

    @Test fun pullbackInUptrend() {
        val g = v("RUECKSETZER").grenzen
        val trend = mapOf(Feld.VOLUMEN_SCHNITT to 1e6, Feld.SMA50_200 to 3.0)
        assertEquals(Pruefung.JA, FinderVorlagen.verify(stockOf("A", linie200 = 5.0, werte = trend + (Feld.RSI to 30.0)), g, jetzt))
        // RSI above 35, price below the 200-day line, 50- below 200-day line, too little volume
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("B", linie200 = 5.0, werte = trend + (Feld.RSI to 40.0)), g, jetzt))
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("C", linie200 = -1.0, werte = trend + (Feld.RSI to 30.0)), g, jetzt))
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("D", linie200 = 5.0, werte = mapOf(Feld.VOLUMEN_SCHNITT to 1e6, Feld.SMA50_200 to -2.0, Feld.RSI to 30.0)), g, jetzt))
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("E", linie200 = 5.0, werte = mapOf(Feld.VOLUMEN_SCHNITT to 1e5, Feld.SMA50_200 to 3.0, Feld.RSI to 30.0)), g, jetzt))
        // Without loaded candles the RSI is still open
        assertEquals(Pruefung.OFFEN, FinderVorlagen.verify(stockOf("F", linie200 = 5.0, mitKerzen = false, werte = trend), g, jetzt))
        assertEquals(Feld.RSI, v("RUECKSETZER").sortierung)
        assertTrue(v("RUECKSETZER").aufsteigend)
    }

    @Test fun nearTheHigh() {
        val g = v("NAH_AM_HOCH").grenzen
        fun w(abstand: Double) = mapOf(Feld.VOLUMEN_SCHNITT to 1e6, Feld.HOCH52 to abstand)
        assertEquals(Pruefung.JA, FinderVorlagen.verify(stockOf("A", werte = w(-3.0)), g, jetzt))
        assertEquals(Pruefung.JA, FinderVorlagen.verify(stockOf("B", werte = w(-5.0)), g, jetzt))
        assertEquals(Pruefung.JA, FinderVorlagen.verify(stockOf("C", werte = w(0.0)), g, jetzt))
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("D", werte = w(-8.0)), g, jetzt))
        assertEquals(Pruefung.NEIN, FinderVorlagen.verify(stockOf("E", boersenwert = 1e8, werte = w(-1.0)), g, jetzt))
        assertEquals(Feld.JAHR, v("NAH_AM_HOCH").sortierung)
        assertFalse(v("NAH_AM_HOCH").aufsteigend)
    }

    @Test fun strongestTwelveMonthsIsTheTopDecile() {
        val vorlage = v("STAERKSTE_12_MONATE")
        val liste = (1..20).map { stockOf("S$it", jahr = it * 5.0, werte = mapOf(Feld.VOLUMEN_SCHNITT to 1e6)) } +
            // High annual return, but too little volume
            stockOf("DUENN", jahr = 500.0, werte = mapOf(Feld.VOLUMEN_SCHNITT to 1e4))
        val p = FinderRaster.verify(liste, vorlage.grenzen, vorlage, jetzt)
        // 21 securities, a tenth are three: DUENN, S20 and S19 are in it, DUENN fails on volume
        assertEquals(setOf("S19", "S20"), p.filterValues { it == Pruefung.JA }.keys)
        assertEquals(Pruefung.NEIN, p["DUENN"])
        assertEquals(Pruefung.NEIN, p["S18"])
    }

    @Test fun newTemplatesWithTextsAndOwnNumber() {
        val ids = listOf("RUECKSETZER", "NAH_AM_HOCH", "STAERKSTE_12_MONATE")
        assertEquals(ids, FinderVorlagen.VORLAGEN.filter { it.nummer in 41..43 }.map { it.id })
        for (id in ids) for (s in listOf(De, En)) {
            assertTrue(id, s.afTemplate(id) != id)
            assertTrue(id, s.afTemplateIdea(id).isNotBlank())
            assertFalse(id, v(id).unvollstaendig)
            v(id).grenzen.forEach { assertTrue(it.feld.name, s.afField(it.feld.name).isNotBlank()) }
            listOf(s.afTemplate(id), s.afTemplateIdea(id)).forEach { t -> assertFalse(t, t.contains("—") || t.contains("–") || t.contains("…")) }
        }
        // The pullback is not the weak week: it requires the RSI
        assertTrue(v("RUECKSETZER").grenzen.any { it.feld == Feld.RSI })
        assertTrue(v("WOCHENTIEF").grenzen.none { it.feld == Feld.RSI })
    }

    // ------------------------------------------------------------ Bell on a rule

    private val heute = 20_500L

    private fun alarmFor(art: String, zustand: Int = 0, merk: String = "", gemeldet: Long = 0L) =
        PriceAlert("a1", "AAPL", "Apple", 0.0, above = true, createdAt = 1L, art = art, zustand = zustand, merk = merk, gemeldetAm = gemeldet)

    private val sma = StrategieLabor.Regel(StrategieLabor.Art.SMA, 200)
    private val smaArt = RegelGlocke.kindFor(sma)

    // Candles with a fixed close per day, from day 20,000
    private fun seriesOf(schluss: List<Double>) = schluss.mapIndexed { i, c -> Candle((20_000L + i) * tagMs, c, c, c, c) }

    @Test fun kindCarriesTheRule() {
        val regeln = StrategieLabor.REGELN
        // Every rule of the public list gets its own type and maps back
        assertEquals(regeln.size, regeln.map { RegelGlocke.kindFor(it) }.toSet().size)
        for (r in regeln) {
            val art = RegelGlocke.kindFor(r)
            assertTrue(RegelGlocke.isKindAlert(art))
            assertEquals(r, RegelGlocke.ruleOf(art))
            assertEquals(RegelGlocke.Teile(r.art.name, r.a, r.b, r.n), RegelGlocke.partsOf(art))
            assertEquals(!StrategieLabor.hasNoSignal(r), RegelGlocke.isRulePossible(r))
        }
        assertEquals("REGEL:SMA:200:0:0", smaArt)
        assertFalse(RegelGlocke.isKindAlert(Alarmarten.SCHNITT))
        assertNull(RegelGlocke.partsOf("REGEL:SMA:x:0:0"))
        assertNull(RegelGlocke.ruleOf("REGEL:GIBTESNICHT:1:2:3"))
    }

    @Test fun situationComesFromStrategyTest() {
        // 320 days rising: price above the 200-day line
        val steigend = seriesOf((0 until 320).map { 100.0 + it })
        val oben = RegelGlocke.situationOf(steigend, sma)!!
        assertTrue(oben.investiert)
        assertEquals(20_319L, oben.tag)
        // Then a crash below the line
        val gefallen = seriesOf((0 until 320).map { 100.0 + it } + 50.0)
        val unten = RegelGlocke.situationOf(gefallen, sma)!!
        assertFalse(unten.investiert)
        assertEquals(20_320L, unten.tag)
        // The same calculation as in the test, for every rule of the list
        for (r in StrategieLabor.REGELN) {
            assertEquals(r.toString(), StrategieLabor.targetOf(StrategieLabor.Daten(gefallen), r).last(), RegelGlocke.situationOf(gefallen, r)!!.investiert)
        }
        // Series too short
        assertNull(RegelGlocke.situationOf(steigend.take(RegelGlocke.MIN_KERZEN - 1), sma))
    }

    @Test fun switchReportsOnce() {
        // The first check only remembers the situation
        val erst = RegelGlocke.verify(alarmFor(smaArt), RegelGlocke.Lage(true, 100), heute)
        assertFalse(erst.gemeldet)
        assertEquals(1, erst.neu.zustand)
        assertEquals("100", erst.neu.merk)
        assertEquals(heute, erst.neu.gemeldetAm)
        // Same situation at the next close: nothing
        val gleich = RegelGlocke.verify(erst.neu, RegelGlocke.Lage(true, 101), heute + 1)
        assertFalse(gleich.gemeldet)
        assertEquals("101", gleich.neu.merk)
        // Change to not invested: sell signal
        val raus = RegelGlocke.verify(gleich.neu, RegelGlocke.Lage(false, 102), heute + 2)
        assertTrue(raus.gemeldet)
        assertEquals(RegelGlocke.TAG_VERKAUF, raus.tag)
        assertEquals(smaArt, raus.text)
        assertEquals(-1, raus.neu.zustand)
        // The same close checked once more: no second notification
        val nochmal = RegelGlocke.verify(raus.neu, RegelGlocke.Lage(false, 102), heute + 2)
        assertFalse(nochmal.gemeldet)
        // An older close with a different situation (delayed data) does not notify either
        assertFalse(RegelGlocke.verify(raus.neu, RegelGlocke.Lage(true, 101), heute + 2).gemeldet)
        // Change back: buy signal
        val rein = RegelGlocke.verify(raus.neu, RegelGlocke.Lage(true, 103), heute + 3)
        assertTrue(rein.gemeldet)
        assertEquals(RegelGlocke.TAG_KAUF, rein.tag)
        // Without data everything stays as it is
        val ohne = RegelGlocke.verify(rein.neu, null, heute + 4)
        assertFalse(ohne.gemeldet)
        assertEquals(rein.neu, ohne.neu)
    }

    @Test fun bellRunsInTheBellSystem() {
        val a = alarmFor(smaArt, zustand = 1, merk = "100", gemeldet = heute - 1)
        val daten = Alarmarten.Daten(100.0, 1000.0, null, null, null, emptyList(), heute, "US", true, regelLage = RegelGlocke.Lage(false, 101))
        val e = Alarmarten.verify(a, daten)
        assertTrue(e.gemeldet)
        // Entry with text in both languages
        val konto = Account(cash = 0.0, alerts = listOf(a))
        val (neu, gemeldet) = Trading.reportAlertKinds(konto, mapOf(a.id to e), mapOf("AAPL" to Quote("AAPL", price = 123.0)), 5L)
        assertEquals(1, gemeldet.size)
        assertEquals(-1, neu.alerts.single().zustand)
        val tx = neu.transactions.single()
        assertEquals(RegelGlocke.TAG_VERKAUF, tx.tag)
        assertTrue(tx.tag in Alarmarten.TEXT_TAGS)
        assertEquals("Verkaufssignal: 200-Tage-Linie  Kurs 123", De.alertNewText(tx.tag, tx.subtitle, "123"))
        assertEquals("Buy signal: 200-day line  price 123", En.alertNewText(RegelGlocke.TAG_KAUF, tx.subtitle, "123"))
        // Without a loaded situation (no fetch in this round) nothing notifies
        assertFalse(Alarmarten.verify(a, daten.copy(regelLage = null)).gemeldet)

        // In the security's bell: group signals, visible only if set, can be switched off
        assertEquals(Wertglocke.Gruppe.SIGNALE, Wertglocke.moodGroupOf(smaArt))
        val moeglich = Wertglocke.isRulePossible(AssetType.ETF, us = false, dividende = null)
        assertTrue(moeglich.none { smaArt in it.arten })
        val sichtbar = Wertglocke.isShown(moeglich, setOf(smaArt))
        assertEquals(listOf(smaArt), sichtbar.single { it.gruppe == Wertglocke.Gruppe.SIGNALE }.arten)
        assertEquals("Regel 200-Tage-Linie", De.bellKind(smaArt))
        assertEquals("Rule 200-day line", En.bellKindShort(smaArt))
        assertEquals("Regel 200-Tage-Linie", Wertglocke.summaryOf(listOf(a), { De.bellKindShort(it) }, { "" }, { "" }))
        val an = Wertglocke.toggleBellAlerts(emptyList(), "AAPL", listOf(smaArt), true) { art -> alarmFor(art) }
        assertEquals(smaArt, an.single().art)
        // Switching on again does not create a second one, switching off removes it
        assertEquals(1, Wertglocke.toggleBellAlerts(an, "AAPL", listOf(smaArt), true) { art -> alarmFor(art) }.size)
        assertTrue(Wertglocke.toggleBellAlerts(an, "AAPL", listOf(smaArt), false) { art -> alarmFor(art) }.isEmpty())
    }

    // ------------------------------------------------------------ ATR

    @Test fun atrByHand() {
        // Ranges 2, 2, 4: first average 8/3; then range 2: (8/3 * 2 + 2) / 3 = 22/9. Last close 13
        val k = listOf(
            Candle(1 * tagMs, 10.0, 11.0, 9.0, 10.0),
            Candle(2 * tagMs, 10.0, 12.0, 10.0, 11.0),
            Candle(3 * tagMs, 11.0, 15.0, 11.0, 14.0),
            Candle(4 * tagMs, 14.0, 14.0, 12.0, 13.0),
        )
        assertEquals(22.0 / 9.0 / 13.0 * 100.0, AtrAbstand.percentOf(k, 3)!!, 1e-9)
        // Too few candles for 20 days
        assertNull(AtrAbstand.percentOf(k))
        // 25 days with close 100 and range 2: ATR 2 %, two ATR 4 %, three ATR 6 %
        val gleich = (1..25).map { Candle(it * tagMs, 100.0, 101.0, 99.0, 100.0) }
        val atr = AtrAbstand.percentOf(gleich)!!
        assertEquals(2.0, atr, 1e-9)
        assertEquals(4.0, AtrAbstand.gapOf(atr, 2)!!, 1e-9)
        assertEquals(6.0, AtrAbstand.gapOf(atr, 3)!!, 1e-9)
        // Position size with this distance: 1 % of 10,000 risked, 4 per share, 25 shares, stop at 96
        val p = Analysis.positionSize(10_000.0, 100.0, 1.0, AtrAbstand.gapOf(atr, 2)!!, true)!!
        assertEquals(96.0, p.stopPrice, 1e-9)
        assertEquals(25.0, p.units, 1e-9)
        // A trailing order takes at most 50 %
        assertNull(AtrAbstand.gapOf(30.0, 2, AtrAbstand.MAX_PROZENT))
        assertEquals(50.0, AtrAbstand.gapOf(25.0, 2, AtrAbstand.MAX_PROZENT)!!, 1e-9)
        assertNull(AtrAbstand.gapOf(0.0, 2))
        assertNull(AtrAbstand.gapOf(60.0, 2))
        // Input for the number field
        assertEquals("4", AtrAbstand.inputFor(4.0))
        assertEquals("4,5", AtrAbstand.inputFor(4.5))
        assertEquals("12,34", AtrAbstand.inputFor(12.344))
        assertEquals("0,05", AtrAbstand.inputFor(0.05))
        // A trailing order with the prefilled distance is valid
        val o = Order("o", "T", "T", "T", Side.SELL, OrderType.TRAILING_STOP, 1.0, trailPct = AtrAbstand.gapOf(atr, 3)!!)
        assertNull(Trading.orderError(Trading.trailingStop(o, 100.0)))
    }

    // ------------------------------------------------------------ Evaluation of trades

    private fun purchaseOf(key: String, tag: Int) = Transaction("k-$key", tag * tagMs, TxType.BUY, key, qty = 10.0, price = 100.0, symbol = key, key = key, tag = "BUY")
    private fun saleOf(key: String, tag: Int, ergebnis: Double, via: String = "", typ: TxType = TxType.SELL) =
        Transaction("v-$key", tag * tagMs, typ, key, qty = 10.0, price = 100.0 + ergebnis / 10, symbol = key, key = key, realized = ergebnis, via = via, tag = "SELL")
    private fun alreadyHandled(key: String, tag: Int, art: OrderType) =
        Order("o-$key", key, key, key, Side.SELL, art, 10.0, 90.0, status = OrderStatus.FILLED, executedAt = tag * tagMs)

    @Test fun tradesByHoldingPeriodAndTrigger() {
        val txs = listOf("A", "B", "C", "D", "E", "F").map { purchaseOf(it, 0) } + listOf(
            saleOf("A", 3, 50.0),
            saleOf("B", 20, -30.0, via = "ORDER"),
            saleOf("C", 60, -20.0, via = "ORDER"),
            saleOf("D", 61, -10.0, via = "ORDER"),
            saleOf("E", 62, 5.0),
            saleOf("F", 63, -100.0, typ = TxType.KNOCKOUT),
            // Without a purchase in the bookings and without an order in the list
            saleOf("G", 64, 7.0, via = "ORDER"),
        )
        val orders = listOf(alreadyHandled("B", 20, OrderType.STOP), alreadyHandled("C", 60, OrderType.LIMIT), alreadyHandled("D", 61, OrderType.TRAILING_STOP))
        val a = Geschaeftsauswertung.evaluate(txs, orders)!!
        assertEquals(7, a.geschaefte.size)
        // Holding period per trade
        assertEquals(listOf(3.0, 20.0, 60.0, 61.0, 62.0, 63.0, null), a.geschaefte.map { it.tage })
        // Classes: under 1 week, up to 1 month, longer
        assertEquals(Geschaeftsauswertung.Gruppe(1, 1, 50.0), a.dauer[Geschaeftsauswertung.Dauer.WOCHE])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 0, -30.0), a.dauer[Geschaeftsauswertung.Dauer.MONAT])
        val lang = a.dauer.getValue(Geschaeftsauswertung.Dauer.LAENGER)
        assertEquals(4, lang.anzahl)
        assertEquals(1, lang.gewinne)
        assertEquals(-125.0, lang.summe, 1e-9)
        assertEquals(0.25, lang.trefferquote, 1e-9)
        // Triggers
        // Triggers in a fixed order
        assertEquals(Geschaeftsauswertung.Gruppe(2, 2, 55.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.HAND])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 0, -30.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.STOPP])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 0, -20.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.LIMIT])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 0, -10.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.TRAILING])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 1, 7.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.ORDER])
        assertEquals(Geschaeftsauswertung.Gruppe(1, 0, -100.0), a.ausloeser[Geschaeftsauswertung.Ausloeser.ENDE])
        assertEquals(Geschaeftsauswertung.Ausloeser.entries.toList(), a.ausloeser.keys.toList())
        // Longest losing streak: B, C, D
        assertEquals(3, a.verlustserie)
        assertEquals((3 + 20 + 60 + 61 + 62 + 63) / 6.0, a.mittelTage!!, 1e-9)
        // Same count as the sales record
        assertEquals(Verkaufsbilanz.evaluate(txs)!!.anzahl, a.geschaefte.size)
        // Below five trades no evaluation
        assertNull(Geschaeftsauswertung.evaluate(txs.filter { it.key in setOf("A", "B") }, orders))
    }

    @Test fun binBoundariesAndStreak() {

        assertEquals(Geschaeftsauswertung.Dauer.WOCHE, Geschaeftsauswertung.durationClass(0.0))
        assertEquals(Geschaeftsauswertung.Dauer.WOCHE, Geschaeftsauswertung.durationClass(6.99))
        assertEquals(Geschaeftsauswertung.Dauer.MONAT, Geschaeftsauswertung.durationClass(7.0))
        assertEquals(Geschaeftsauswertung.Dauer.MONAT, Geschaeftsauswertung.durationClass(31.0))
        assertEquals(Geschaeftsauswertung.Dauer.LAENGER, Geschaeftsauswertung.durationClass(31.01))
        assertEquals(0, Geschaeftsauswertung.losingStreak(listOf(5.0, 1.0)))
        assertEquals(2, Geschaeftsauswertung.losingStreak(listOf(-1.0, 5.0, -2.0, -3.0, 4.0, -1.0)))
        // A result of zero does not break the streak and does not count
        assertEquals(3, Geschaeftsauswertung.losingStreak(listOf(-1.0, -2.0, 0.0, -3.0)))
        assertEquals(0, Geschaeftsauswertung.losingStreak(emptyList()))
    }

    // ------------------------------------------------------------ Stop with target

    private fun timeOf(tag: String, stunde: Int, minute: Int = 0): Long =
        LocalDate.parse(tag).atTime(stunde, minute).atZone(zone).toInstant().toEpochMilli()

    private val aufgabe = timeOf("2026-03-02", 10)
    private val seit = timeOf("2026-03-02", 10, 1)
    private val spaeter = timeOf("2026-03-04", 12)

    private fun order(art: OrderType, marke: Double, id: String, stueck: Double = 10.0) =
        Order(id, "TEST", "Test", "TEST", Side.SELL, art, stueck, marke, createdAt = aufgabe, validity = Validity.GTC)

    private val stopp = order(OrderType.STOP, 90.0, "s")
    private val ziel = order(OrderType.LIMIT, 110.0, "z")
    private val bestand = Position("TEST", "Test", "TEST", 10.0, 100.0, aufgabe - tagMs)

    private fun pairAccount() = OrderPaar.createEntry(Account(cash = 1_000.0, positions = listOf(bestand), letzterLauf = seit), stopp, ziel)
    private fun Account.o(id: String) = orders.single { it.id == id }
    private fun priceQuoteOf(preis: Double, wann: Long) = mapOf("TEST" to Quote("TEST", price = preis, prevClose = 100.0, updatedAt = wann))

    @Test fun pairIsCreatedLinked() {
        val a = pairAccount()
        assertEquals(listOf("s", "z"), a.orders.map { it.id })
        assertEquals("z", a.o("s").paar)
        assertEquals("s", a.o("z").paar)
        assertEquals("z", OrderPaar.contagionPartners(a.orders, a.o("s"))!!.id)
        assertTrue(a.orders.all { it.status == OrderStatus.OPEN && it.expiresAt > 0 })
        // Target below the price or below the stop, different share count, wrong type: no pair
        assertNull(OrderPaar.fehler(stopp, ziel, 100.0))
        assertEquals(Err.INVALID_LIMIT, OrderPaar.fehler(stopp, ziel, 120.0))
        assertEquals(Err.INVALID_STOP, OrderPaar.fehler(stopp, ziel, 80.0))
        assertEquals(Err.INVALID_LIMIT, OrderPaar.fehler(stopp, order(OrderType.LIMIT, 85.0, "z")))
        assertEquals(Err.INVALID_QTY, OrderPaar.fehler(stopp, order(OrderType.LIMIT, 110.0, "z", stueck = 5.0)))
        assertEquals(Err.INVALID_LIMIT, OrderPaar.fehler(ziel, stopp))
        val leer = Account(cash = 1_000.0)
        assertEquals(leer, OrderPaar.createEntry(leer, stopp, order(OrderType.LIMIT, 85.0, "z")))
    }

    @Test fun targetCancelsStopInCurrentTick() {
        val a = Trading.runOrders(pairAccount(), priceQuoteOf(111.0, aufgabe + 60_000L), aufgabe + 60_000L, respectHours = false)
        assertEquals(OrderStatus.FILLED, a.o("z").status)
        assertEquals(OrderStatus.CANCELLED, a.o("s").status)
        assertEquals(OrderPaar.GRUND, a.o("s").reason)
        assertTrue(a.positions.isEmpty())
        assertEquals(1, a.transactions.count { it.type == TxType.SELL })
        // A later price below the stop triggers nothing any more
        val b = Trading.runOrders(a, priceQuoteOf(80.0, aufgabe + 120_000L), aufgabe + 120_000L, respectHours = false)
        assertEquals(a.orders, b.orders)
    }

    @Test fun stopCancelsTargetInCurrentTick() {
        val a = Trading.runOrders(pairAccount(), priceQuoteOf(89.0, aufgabe + 60_000L), aufgabe + 60_000L, respectHours = false)
        assertEquals(OrderStatus.FILLED, a.o("s").status)
        assertEquals(OrderStatus.CANCELLED, a.o("z").status)
        assertEquals(OrderPaar.GRUND, a.o("z").reason)
        assertEquals("Verknüpfte Order ausgeführt", De.reason(a.o("z").reason))
        assertEquals("Linked order executed", En.reason(a.o("z").reason))
        assertTrue(a.positions.isEmpty())
        // Between stop and target the pair stays open
        val offen = Trading.runOrders(pairAccount(), priceQuoteOf(100.0, aufgabe + 60_000L), aufgabe + 60_000L, respectHours = false)
        assertTrue(offen.orders.all { it.status == OrderStatus.OPEN })
    }

    private fun shouldRestoreScroll(a: Account, vararg k: Candle) = Nachholen.executePlan(a, seit, spaeter, mapOf("TEST" to Nachholen.Reihe(k.toList())))

    @Test fun catchUpStopBeforeTargetInSameCandle() {
        val t = timeOf("2026-03-02", 14, 5)
        // The candle reaches from 85 to 115: both marks lie within it, the stop counts
        val a = shouldRestoreScroll(pairAccount(), Candle(t, 100.0, 115.0, 85.0, 100.0))
        assertEquals(OrderStatus.FILLED, a.o("s").status)
        assertEquals(t, a.o("s").executedAt)
        assertEquals(OrderStatus.CANCELLED, a.o("z").status)
        assertEquals(OrderPaar.GRUND, a.o("z").reason)
        assertEquals(1, a.transactions.count { it.type == TxType.SELL })
        assertTrue(a.positions.isEmpty())
        // Even if the target comes before the stop in the list
        val gedreht = pairAccount().let { it.copy(orders = it.orders.reversed()) }
        val b = shouldRestoreScroll(gedreht, Candle(t, 100.0, 115.0, 85.0, 100.0))
        assertEquals(OrderStatus.FILLED, b.o("s").status)
        assertEquals(OrderStatus.CANCELLED, b.o("z").status)
    }

    @Test fun catchUpTargetCancelsStopAndViceVersa() {
        val t1 = timeOf("2026-03-02", 14, 5)
        val t2 = timeOf("2026-03-02", 14, 10)
        // First the target is reached, then the price falls below the stop: only the target is executed
        val a = shouldRestoreScroll(pairAccount(), Candle(t1, 100.0, 112.0, 99.0, 111.0), Candle(t2, 111.0, 111.0, 80.0, 82.0))
        assertEquals(OrderStatus.FILLED, a.o("z").status)
        assertEquals(110.0, a.o("z").executedPrice, 1.0)
        assertEquals(OrderStatus.CANCELLED, a.o("s").status)
        assertEquals(t1, a.o("s").executedAt)
        assertEquals(1, a.transactions.count { it.type == TxType.SELL })
        // First the stop, then the price rises above the target
        val b = shouldRestoreScroll(pairAccount(), Candle(t1, 100.0, 101.0, 88.0, 89.0), Candle(t2, 89.0, 120.0, 89.0, 118.0))
        assertEquals(OrderStatus.FILLED, b.o("s").status)
        assertEquals(OrderStatus.CANCELLED, b.o("z").status)
        assertEquals(1, b.transactions.count { it.type == TxType.SELL })
        // No mark reached: both stay open
        val c = shouldRestoreScroll(pairAccount(), Candle(t1, 100.0, 105.0, 95.0, 100.0))
        assertTrue(c.orders.all { it.status == OrderStatus.OPEN })
    }

    @Test fun singleOrdersStaySeparate() {
        // Stop and limit without a link: executing one leaves the other in place
        val konto = Trading.placeOrder(Trading.placeOrder(Account(cash = 1_000.0, positions = listOf(bestand.copy(qty = 20.0)), letzterLauf = seit), stopp), ziel)
        assertNull(OrderPaar.contagionPartners(konto.orders, konto.o("s")))
        val a = Trading.runOrders(konto, priceQuoteOf(111.0, aufgabe + 60_000L), aufgabe + 60_000L, respectHours = false)
        assertEquals(OrderStatus.FILLED, a.o("z").status)
        assertEquals(OrderStatus.OPEN, a.o("s").status)
        // If the user cancels one order of the pair, the other stays as a single order
        val storniert = Trading.cancelOrder(pairAccount(), "z", aufgabe + 1)
        assertNull(OrderPaar.contagionPartners(storniert.orders, storniert.o("s")))
        val b = Trading.runOrders(storniert, priceQuoteOf(89.0, aufgabe + 60_000L), aufgabe + 60_000L, respectHours = false)
        assertEquals(OrderStatus.FILLED, b.o("s").status)
        assertEquals(OrderStatus.CANCELLED, b.o("z").status)
        assertEquals("", b.o("z").reason)
    }

    @Test fun changedQuantityAppliesToBoth() {
        val r = Trading.modifyOrder(pairAccount(), "s", 4.0, 88.0, 0.0, Validity.GTC, aufgabe + 1)
        assertTrue(r.ok)
        assertEquals(4.0, r.account.o("s").qty, 1e-9)
        assertEquals(88.0, r.account.o("s").limitPrice, 1e-9)
        assertEquals(4.0, r.account.o("z").qty, 1e-9)
        assertEquals(110.0, r.account.o("z").limitPrice, 1e-9)
    }

    @Test fun oldStorageFormatStillLoads() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        // Order from an older version, without the field paar
        val alt = """{"id":"o1","key":"TEST","name":"Test","symbol":"TEST","side":"SELL","type":"STOP","qty":10.0,"limitPrice":90.0,"status":"OPEN","createdAt":5,"validity":"GTC","expiresAt":9}"""
        val o = json.decodeFromString(Order.serializer(), alt)
        assertEquals("", o.paar)
        assertEquals(OrderType.STOP, o.type)
        assertNull(OrderPaar.contagionPartners(listOf(o), o))
        // A pair survives saving and loading
        val konto = pairAccount()
        val wieder = json.decodeFromString(Account.serializer(), json.encodeToString(Account.serializer(), konto))
        assertEquals(konto.orders, wieder.orders)
        assertNotNull(OrderPaar.contagionPartners(wieder.orders, wieder.o("s")))
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsInBothLanguages() {
        assertEquals(StrategieTexte.keyOf(true), StrategieTexte.keyOf(false))
        for (k in StrategieTexte.keyOf(true)) for (s in listOf(De, En)) {
            val t = s.st(k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains("—") || t.contains("–") || t.contains("…") || t.contains("{"))
        }
        assertEquals("Stopp bei 2× Tagesspanne", De.st("atr.stopp", listOf("2")))
        assertEquals("", De.st("gibt.es.nicht"))
    }
}
