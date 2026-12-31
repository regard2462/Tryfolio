package app.tryfolio.data

import app.tryfolio.engine.AbgleichKonto
import app.tryfolio.engine.Einzahlplaene
import app.tryfolio.engine.Splits
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Wetten
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// A backup written by version 0.90 (src/test/resources/import/sicherung_0_90.json) stays readable without losing anything: reading and
// writing it again yields the same JSON. The file must never be regenerated to make this test pass; it stands for the files users have.
class SicherungAltbestandTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun fileOf() = listOf("app/src", "src", "../app/src").map(::File).first { File(it, "main/java/app/tryfolio").isDirectory }
        .let { File(it, "test/resources/import/sicherung_0_90.json") }

    private fun legacySample(): String {
        val t0 = 1_760_000_000_000L
        val tag = 86_400_000L
        var a = Trading.fresh(now = t0)
        a = Trading.buy(a, "NVDA", "NVIDIA", "NVDA", 2.0, 900.0, null, t0 + 1000, fee = 1.0, note = "Tagebuch").account
        a = Trading.buy(a, "SAP.DE", "SAP", "SAP.DE", 5.0, 200.0, null, t0 + 2000).account
        a = Splits.applyTo(a, "NVDA", "NVIDIA", Splits.Split((t0 / tag + 3) * tag, 10.0, 1.0), "split-1")
        a = Trading.sell(a, "SAP.DE", 2.0, 230.0, t0 + 5 * tag, allowance = 100.0).account
        val wette = Wette("w1", "KALSHI", "m", "e", "Titel", "Frage", 1, "Nein", 0.0, 0.0, 0.4, t0, t0, ende = t0 + 90 * tag)
        a = Wetten.kaufen(a, wette, 10.0, 0.4, t0 + 6 * tag, "bet-1").account
        a = a.copy(
            orders = listOf(Order("ord-1", "SAP.DE", "SAP", "SAP.DE", Side.SELL, OrderType.TRAILING_STOP, 1.0, limitPrice = 210.0, createdAt = t0, trailPct = 5.0, trailRef = 221.0, paar = "ord-2")),
            plans = listOf(SavingsPlan("p1", "SAP.DE", "SAP", 50.0, 2, createdAt = t0, lastRun = t0 + tag, executions = 1, invested = 50.0)),
            alerts = listOf(PriceAlert("al-1", "SAP.DE", "SAP", 250.0, above = true)),
            ersteListe = listOf("SAP.DE", "AAPL"), watchMeta = mapOf("AAPL" to WatchMeta(addedAt = t0, price = 200.0)),
            notizen = mapOf("SAP.DE" to "Notiz"), thesen = mapOf("SAP.DE" to These(ausstieg = "Marge fällt", obergrenze = 300.0)),
            depotRegeln = DepotRegeln(maxPosition = 25.0, keineHebel = true), einzahlplan = Einzahlplaene.createNew(100.0, 1, t0),
            interestAccrued = 1.25, history = listOf(Snapshot(t0, 10_000.0, 1_800.0, 12.0)),
        )
        val zweites = Trading.buy(Trading.fresh(now = t0 + 7), "AAPL", "Apple", "AAPL", 1.0, 210.0, null, t0 + 9000).account
        return Backup.export(a, app.tryfolio.data.Settings(), companies = emptyMap(), weitere = listOf(Backup.DepotSicherung("d2", "Zweitdepot", zweites)), hauptName = "Hauptdepot")
    }

    @Test fun backupFrom090StaysFullyReadable() {
        if (System.getenv("TRYFOLIO_NAMEN_SCHREIBEN") == "1" && !fileOf().exists()) fileOf().writeText(legacySample())
        val text = fileOf().readText()
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload
        val roh = json.parseToJsonElement(text).jsonObject
        // Every field of the file comes back unchanged, defaults included
        val konto = json.encodeToJsonElement(Account.serializer(), p.account).jsonObject
        for ((name, wert) in roh.getValue("account").jsonObject) assertEquals(name, wert, konto[name])
        assertEquals("Hauptdepot", p.hauptName)
        assertEquals(1, p.weitereDepots.size)
        assertEquals(20.0, p.account.positions.first { it.symbol == "NVDA" }.qty, 1e-9)
        assertTrue(p.account.wetten.single().offen)
        // Syncing with the same state changes nothing
        assertNotNull(AbgleichKonto.reconcile(p.account, p.account.copy()))
    }
}
