package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Tagesrueckblick.Bestand
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

// Review (Rueckblick) for past days, holdings from the bookings and the trading calendar after an import.
class RueckblickVergangenheitTest {

    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 10, 12).toEpochDay()   // Monday
    private fun um(tag: Long, stunde: Int = 12) = tag * 86_400_000L + stunde * 3_600_000L
    private fun candleAt(tag: Long, close: Double) = Candle(um(tag, 14), close, close, close, close)

    private fun bookingText(id: String, tag: Long, typ: TxType, qty: Double, symbol: String = "AAA") =
        Transaction(id, um(tag), typ, symbol, qty = qty, price = 100.0, symbol = symbol, key = symbol)

    @Test
    fun holdingsOnPastDayFromBookings() {
        val konto = Account(
            positions = listOf(Position("AAA", "Alpha", "AAA", 8.0, 100.0, um(start))),
            transactions = listOf(
                bookingText("1", start, TxType.BUY, 10.0),
                bookingText("2", start + 2, TxType.BUY, 5.0),
                bookingText("3", start + 4, TxType.SELL, 7.0),
            ),
        )
        fun piecesOf(tag: Long) = Tagesrueckblick.holdingsOnDay(konto, tag, zone).firstOrNull()?.stueck
        assertNull(piecesOf(start - 1))
        assertEquals(10.0, piecesOf(start)!!, 1e-9)
        assertEquals(10.0, piecesOf(start + 1)!!, 1e-9)
        assertEquals(15.0, piecesOf(start + 2)!!, 1e-9)
        assertEquals(15.0, piecesOf(start + 3)!!, 1e-9)
        assertEquals(8.0, piecesOf(start + 4)!!, 1e-9)
        assertEquals(8.0, piecesOf(start + 9)!!, 1e-9)
    }

    @Test
    fun stocksWithoutPriceDoNotCountInHoldings() {
        val konto = Account(
            positions = listOf(Position("AAA", "Alpha", "AAA", 1.0, 100.0, um(start))),
            transactions = listOf(
                bookingText("1", start, TxType.BUY, 1.0),
                bookingText("2", start, TxType.SELL, 3.0, symbol = "~DE000XX00001").copy(key = "DE000XX00001"),
            ),
        )
        assertEquals(listOf("AAA"), Tagesrueckblick.holdingsOnDay(konto, start, zone).map { it.symbol })
    }

    @Test
    fun reviewForPastDayWithFixedPrices() {
        val tag = start + 3
        val kurse = mapOf("AAA" to listOf(candleAt(tag - 2, 98.0), candleAt(tag - 1, 100.0), candleAt(tag, 110.0), candleAt(tag + 1, 90.0)))
        val dax = Tagesrueckblick.MAERKTE.first { it.first == "DAX" }.third
        val sp = Tagesrueckblick.MAERKTE.first { it.first == "SP500" }.third
        val sektor = Branchentrends.BRANCHEN.first().symbol
        val markt = mapOf(
            dax to listOf(candleAt(tag - 1, 200.0), candleAt(tag, 202.0)),
            // Holiday: no close on the day itself
            sp to listOf(candleAt(tag - 1, 5000.0), candleAt(tag + 1, 5100.0)),
            sektor to listOf(candleAt(tag - 1, 50.0), candleAt(tag, 49.0)),
        )
        val nachrichten = listOf(Rss.Eintrag("Alpha liefert Rekordzahlen", "https://x.example/a", um(tag, 15), quelle = "Feed"))
        val r = Tagesrueckblick.reviewForPastDay(tag, um(tag + 5), listOf(Bestand("AAA", "Alpha", 10.0)), kurse, markt, nachrichten, zone)!!
        assertTrue(r.nachtraeglich)
        assertEquals(tag, r.tag)
        assertEquals(1100.0, r.depotWert, 1e-9)
        assertEquals(100.0, r.depotAenderung, 1e-9)
        assertEquals(10.0, r.depotProzent!!, 1e-9)
        assertEquals(listOf("DAX"), r.markt.map { it.schluessel })
        assertEquals(1.0, r.markt.single().aenderung, 1e-9)
        assertEquals(listOf(sektor), r.branchen.map { it.schluessel })
        assertEquals("AAA", r.bewegungen.single().symbol)
        assertEquals(100.0, r.bewegungen.single().betrag, 1e-9)
    }

    @Test
    fun noChangeForStockWithoutCloseThatDay() {
        val tag = start + 1
        val kurse = mapOf("AAA" to listOf(candleAt(tag - 1, 100.0), candleAt(tag + 1, 120.0)))
        val r = Tagesrueckblick.reviewForPastDay(tag, um(tag + 5), listOf(Bestand("AAA", "Alpha", 2.0)), kurse, emptyMap(), zone = zone)!!
        assertEquals(200.0, r.depotWert, 1e-9)
        assertEquals(0.0, r.depotAenderung, 1e-9)
    }

    @Test
    fun noReviewWithoutPrices() {
        assertNull(Tagesrueckblick.reviewForPastDay(start, um(start + 5), listOf(Bestand("AAA", "Alpha", 2.0)), emptyMap(), emptyMap(), zone = zone))
        // Last price far too old: not quoted
        val alt = mapOf("AAA" to listOf(candleAt(start - 40, 100.0)))
        assertNull(Tagesrueckblick.reviewForPastDay(start, um(start + 5), listOf(Bestand("AAA", "Alpha", 2.0)), alt, emptyMap(), zone = zone))
    }

    @Test
    fun backfilledReviewsKeepNewerOnesAndStayBackwardCompatible() {
        val neu = Tagesrueckblick.Rueckblick(tag = start + 500, erstellt = 1L)
        val alt = Tagesrueckblick.Rueckblick(tag = start, erstellt = 2L, nachtraeglich = true)
        val a = Tagesrueckblick.enterInto(Tagesrueckblick.Archiv(listOf(neu)), alt)
        assertEquals(listOf(neu.tag), a.tage.map { it.tag })
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val ohneFeld = json.decodeFromString(Tagesrueckblick.Rueckblick.serializer(), "{\"tag\":5,\"erstellt\":1}")
        assertFalse(ohneFeld.nachtraeglich)
    }

    @Test
    fun periodReachesToTheDay() {
        val jetzt = um(start + 20)
        assertEquals("1mo", Tagesrueckblick.fetchRange(start, jetzt))
        assertEquals("1y", Tagesrueckblick.fetchRange(start - 200, jetzt))
        assertNull(Tagesrueckblick.fetchRange(start - 4000, jetzt))
    }

    // Import with bookings from the past

    private val kopf = "\"datetime\",\"date\",\"account_type\",\"category\",\"type\",\"asset_class\",\"name\",\"symbol\",\"shares\",\"price\",\"amount\",\"fee\",\"tax\",\"currency\",\"original_amount\",\"original_currency\",\"fx_rate\",\"description\",\"transaction_id\",\"counterparty_name\",\"counterparty_iban\",\"payment_reference\",\"mcc_code\""
    private fun z(t: String, kat: String, typ: String, name: String, sym: String, stueck: String, preis: String, betrag: String, id: String) =
        "\"$t\",\"${t.take(10)}\",\"DEFAULT\",\"$kat\",\"$typ\",\"STOCK\",\"$name\",\"$sym\",\"$stueck\",\"$preis\",\"$betrag\",\"\",\"\",\"EUR\",\"\",\"\",\"\",\"\",\"$id\",\"\",\"\",\"\",\"\""

    @Test
    fun calendarAfterImportStartsAtFirstBooking() {
        val datei = listOf(
            kopf,
            z("2025-01-02T09:00:00Z", "CASH", "TRANSFER_INSTANT_INBOUND", "", "", "", "", "1000.00", "a"),
            z("2025-01-03T10:00:00Z", "TRADING", "BUY", "Beispiel AG", "DE0000000001", "10.0", "50.0", "-500.00", "b"),
            z("2025-01-08T10:00:00Z", "TRADING", "SELL", "Beispiel AG", "DE0000000001", "-4.0", "60.0", "240.00", "c"),
            z("2025-01-20T10:00:00Z", "TRADING", "SELL", "Beispiel AG", "DE0000000001", "-2.0", "45.0", "90.00", "d"),
        ).joinToString("\n")
        val jetzt = LocalDate.of(2026, 11, 6).toEpochDay() * 86_400_000L
        val e = TradeRepublicImport.accountOf(TradeRepublicImport.readFrom(datei), mapOf("DE0000000001" to "BSP.DE"), Account(), jetzt)
        val buchungen = e.konto.transactions
        val tage = TradeCalendar.daysOf(buchungen.filter { TradeCalendar.closesPosition(it) }, emptyList(), zone)

        // The days are at the booking date, not the import day
        assertEquals(setOf(LocalDate.of(2025, 1, 8), LocalDate.of(2025, 1, 20)), tage.keys)
        assertEquals(40.0, tage.getValue(LocalDate.of(2025, 1, 8)).realisiert, 1e-9)
        assertEquals(20.0, tage.getValue(LocalDate.of(2025, 1, 8)).prozent, 1e-9)
        assertEquals(-10.0, tage.getValue(LocalDate.of(2025, 1, 20)).realisiert, 1e-9)
        assertEquals(YearMonth.of(2025, 1), TradeCalendar.spreadOf(buchungen, emptyList(), YearMonth.of(2026, 11), zone).start)

        // Reviews can be created from the first booking day, only on weekdays before today
        val erster = TradeCalendar.firstDayOfMonthIndex(buchungen, zone)
        assertEquals(LocalDate.of(2025, 1, 2), erster)
        val heute = LocalDate.of(2026, 11, 6)
        assertFalse(TradeCalendar.isReviewPossible(LocalDate.of(2025, 1, 1), erster, heute))
        assertTrue(TradeCalendar.isReviewPossible(LocalDate.of(2025, 1, 2), erster, heute))
        assertFalse(TradeCalendar.isReviewPossible(LocalDate.of(2025, 1, 4), erster, heute))
        assertTrue(TradeCalendar.isReviewPossible(LocalDate.of(2025, 1, 6), erster, heute))
        assertFalse(TradeCalendar.isReviewPossible(heute, erster, heute))
        assertFalse(TradeCalendar.isReviewPossible(heute.minusDays(1), null, heute))

        // Holdings before, between and after the sales
        assertEquals(10.0, Tagesrueckblick.holdingsOnDay(e.konto, LocalDate.of(2025, 1, 6).toEpochDay(), zone).single().stueck, 1e-9)
        assertEquals(6.0, Tagesrueckblick.holdingsOnDay(e.konto, LocalDate.of(2025, 1, 10).toEpochDay(), zone).single().stueck, 1e-9)
        assertEquals(4.0, Tagesrueckblick.holdingsOnDay(e.konto, LocalDate.of(2025, 1, 21).toEpochDay(), zone).single().stueck, 1e-9)
        assertTrue(Tagesrueckblick.holdingsOnDay(e.konto, LocalDate.of(2025, 1, 2).toEpochDay(), zone).isEmpty())
    }

    // Split 1:10 on 15.03.2024; the broker booked the 90 new shares, the buys before carry the old count.
    @Test
    fun holdingsBeforeSplitAreAdjusted() {
        val splitTag = LocalDate.of(2024, 3, 15).toEpochDay()
        val kauf = LocalDate.of(2024, 1, 10).toEpochDay()
        val konto = Account(
            positions = listOf(Position("AAA", "Alpha", "AAA", 100.0, 5.0, um(kauf))),
            transactions = listOf(
                bookingText("1", kauf, TxType.BUY, 10.0).copy(price = 50.0, via = "IMPORT_TR"),
                bookingText("2", splitTag, TxType.BUY, 90.0).copy(price = 0.0, tag = "CORPORATE", via = "IMPORT_TR"),
                bookingText("3", splitTag + 20, TxType.SELL, 20.0).copy(via = "IMPORT_TR"),
            ).sortedBy { it.ts }.let { it.dropLast(1) + it.last().copy() },
        )
        // Current holding 100 was set like this for the test so that after the sale it would be 80
        val heutig = konto.copy(positions = listOf(konto.positions.single().copy(qty = 80.0)))
        val split = mapOf("AAA" to listOf(Splits.Split(splitTag * 86_400_000L, 10.0, 1.0)))
        fun piecesOf(tag: Long, mit: Boolean) = Tagesrueckblick.holdingsOnDay(heutig, tag, zone, if (mit) split else emptyMap()).firstOrNull()?.stueck
        // Without split data as before: 10 shares before the split
        assertEquals(10.0, piecesOf(kauf + 5, false)!!, 1e-9)
        // With split data 100 shares in new units, the same before and after the split
        assertEquals(100.0, piecesOf(kauf + 5, true)!!, 1e-9)
        assertEquals(100.0, piecesOf(splitTag + 1, true)!!, 1e-9)
        assertEquals(80.0, piecesOf(splitTag + 25, true)!!, 1e-9)
        assertNull(piecesOf(kauf - 1, true))
        // An own SPLIT booking on the same day counts only once
        val gebucht = heutig.copy(transactions = heutig.transactions + Transaction("s", splitTag * 86_400_000L, TxType.SPLIT, "Alpha", symbol = "AAA", key = "AAA", extra = 10.0))
        assertEquals(100.0, Tagesrueckblick.holdingsOnDay(gebucht, kauf + 5, zone, split).single().stueck, 1e-9)
    }
}
