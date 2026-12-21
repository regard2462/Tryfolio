package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Backup
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.TaxState
import app.tryfolio.data.TxType
import app.tryfolio.market.Symbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Security type on the position, time of the takeover on the booking, skipped savings plan dates.
class DepotArtTest {

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private fun at(date: String, hour: Int = 12): Long = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at("2026-03-04")

    @Test fun alteDateiOhneNeueFelderBleibtLesbar() {
        val text = """{"app":"troetenrepublik","format":1,"account":{"cash":10.0,
            "positions":[{"key":"A","name":"A","symbol":"A","qty":1.0,"avgPrice":2.0,"openedAt":5}],
            "transactions":[{"id":"t","ts":1,"type":"BUY","title":"A","qty":1.0,"price":2.0,"symbol":"A"}]}}"""
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload.account
        assertEquals("", p.positions.single().art)
        assertEquals(0L, p.transactions.single().importedAt)
        // and the new field is preserved when saving and reading
        val neu = Account(cash = 1.0, positions = listOf(Position("B", "B", "B", 1.0, 1.0, 1L, art = "ETF")))
        val zurueck = (Backup.parse(Backup.export(neu, app.tryfolio.data.Settings(), now)) as Backup.Outcome.Ok).payload.account
        assertEquals("ETF", zurueck.positions.single().art)
    }

    @Test fun etfAusDerSucheBekommtTeilfreistellungUndKeinenAktienTopf() {
        Symbols.merkeArt("ZZETFA.XX", AssetType.ETF)
        val kauf = Trading.buy(Account(cash = 10_000.0), "ZZETFA.XX", "MSCI World UCITS", "ZZETFA.XX", 10.0, 100.0, now = at("2025-01-02"), fee = 0.0)
        val pos = kauf.account.positions.single()
        assertEquals("ETF", pos.art)
        assertEquals(Tax.Kind.GENERAL, Trading.taxKind(pos))
        // Profit 1,000, of which 30 percent exempt: 700 taxable, 184.6 euros of tax (without allowance)
        val konto = kauf.account.copy(tax = TaxState(year = 2026))
        val verkauf = Trading.sell(konto, "ZZETFA.XX", 10.0, 200.0, now, fee = 0.0, allowance = 0.0)
        val tax = verkauf.account.transactions.single { it.type == TxType.SELL }.tax
        assertTrue("Steuer $tax", tax in 184.0..185.0)
    }

    @Test fun gespeicherteArtGiltAuchOhneHinweis() {
        // The type is on the position: also after a restart without catalog and search
        val pos = Position("ZZETFB.XX", "ETF", "ZZETFB.XX", 1.0, 1.0, 1L, art = "ETF")
        assertEquals(AssetType.ETF, Trading.artOf(pos))
        assertEquals(0.30, Trading.teilfreistellung(pos.symbol, "MSCI World", Trading.artOf(pos)), 1e-9)
    }

    @Test fun artWirdEinmaligNachbestimmtUndGemerkt() {
        val ohne = Position("ZZNEU.XX", "N", "ZZNEU.XX", 1.0, 1.0, 1L)
        val konto = Account(positions = listOf(ohne, Position("ZZKRYP.XX", "K", "ZZKRYP.XX", 1.0, 1.0, 1L, art = "CRYPTO")))
        // Without catalog and hint it stays empty
        assertEquals("", Trading.artNachbestimmen(konto).positions.first().art)
        // The stored type is remembered for orders and trading hours
        assertEquals(AssetType.CRYPTO, Symbols.typeOf("ZZKRYP.XX"))
        // As soon as the price response states the type, it is saved
        Symbols.merkeArt("ZZNEU.XX", AssetType.ETF)
        assertEquals("ETF", Trading.artNachbestimmen(konto).positions.first().art)
    }

    @Test fun uebernahmeNachDemSplitWirdNichtVervielfacht() {
        val tag = 86_400_000L
        val d0 = LocalDate.of(2026, 5, 4).toEpochDay() * tag
        val d1 = d0 + tag
        // 10 shares bought in the app, after the 10:1 split 5 shares (today's units) taken over with an old purchase date
        val gekauft = Trading.buy(Account(cash = 100_000.0), "ZZSPLIT", "S", "ZZSPLIT", 10.0, 50.0, now = d0 + 3_600_000L, fee = 0.0).account
        val konto = Trading.importPosition(gekauft, "ZZSPLIT", "S", 5.0, 5.0, d0 + 7_200_000L, now = d1 + 36_000_000L).account
        assertEquals(15.0, konto.positions.single().qty, 1e-9)
        val nach = Splits.anwenden(konto, "ZZSPLIT", "S", Splits.Split(d1, 10.0, 1.0), "sp")
        // 10 old shares times 10, plus the 5 new ones
        assertEquals(105.0, nach.positions.single().qty, 1e-9)
    }

    @Test fun uebersprungeneSparplanTermineStehenImVerlauf() {
        val plan = SavingsPlan("p", "SAP.DE", "SAP", 100.0, 2, lastRun = at("2026-01-02", 9), createdAt = at("2026-01-01"))
        val jetzt = at("2026-04-20")
        // February, March and April were due: one is bought, two remain
        assertEquals(2, Trading.verpassteTermine(plan, jetzt))
        val q = mapOf("SAP.DE" to Quote("SAP.DE", price = 100.0, prevClose = 100.0, updatedAt = jetzt))
        val acc = Trading.runPlans(Account(cash = 10_000.0, plans = listOf(plan)), q, jetzt)
        val vermerk = acc.transactions.single { it.type == TxType.PLAN }
        assertEquals("PLAN_SKIPPED", vermerk.tag)
        assertEquals(2.0, vermerk.extra, 1e-9)
        // A regular date leaves no note
        val regulaer = plan.copy(lastRun = at("2026-04-02", 9))
        assertEquals(0, Trading.verpassteTermine(regulaer, at("2026-05-02", 10)))
    }
}
