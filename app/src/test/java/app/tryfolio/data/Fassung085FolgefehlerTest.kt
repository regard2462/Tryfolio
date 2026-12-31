package app.tryfolio.data

import app.tryfolio.engine.DepotDurchschau085
import app.tryfolio.engine.KostenbasisMethode
import app.tryfolio.engine.NportBestand
import app.tryfolio.engine.SteuerOptimierer085
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

// Follow-up errors of the 0.85 expansion features: PIN for all portfolios, safe switches, backup with all portfolios,
// keys of the look-through, distribution of the allowance, dates of the savings plans.
class Fassung085FolgefehlerTest {
    private fun folderOf() = File.createTempFile("folge085", "").also { it.delete(); it.mkdirs() }
    private fun testStoreScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Test fun pinAppliesToAllPortfoliosAndForgettingDeletesExtraOnes() = runBlocking {
        val dir = folderOf()
        val sc = testStoreScope()
        val store = Store(dir, sc)
        store.replace(Account(cash = 1111.0))
        delay(150)
        val zweit = store.createPortfolio("Zweit", 2222.0, wechseln = true)!!
        val zweitDatei = DepotVerwaltung085.portfolioFileFor(dir, zweit.id)
        assertTrue(zweitDatei.readText().contains("2222"))
        val k = app.tryfolio.plattform.Krypto.randomValue(32)
        store.sperre.setTo("4711", Sperre.PIN, k)
        assertTrue(store.protect(k))
        // Main portfolio (not active) and second portfolio (active) are stored encrypted on disk
        assertFalse(File(dir, "account.json").readBytes().toString(Charsets.ISO_8859_1).contains("1111"))
        assertFalse(zweitDatei.readBytes().toString(Charsets.ISO_8859_1).contains("2222"))
        sc.cancel()

        // Restart: the active second portfolio is locked, after unlocking both portfolios can be read
        val sc2 = testStoreScope()
        val neu = Store(dir, sc2)
        assertTrue(neu.gesperrt.value)
        assertTrue(neu.unlockApp(neu.sperre.openResource("4711")!!))
        assertEquals(2222.0, neu.account.value.cash, 1e-9)
        assertTrue(neu.switchPortfolio(DepotVerwaltung085.HAUPT_ID))
        assertEquals(1111.0, neu.account.value.cash, 1e-9)
        val alle = neu.allAccounts()
        assertEquals(2, alle.size)
        assertEquals(DepotVerwaltung085.HAUPT_ID, alle[0].first.id)

        // Lock off: all portfolios in plaintext again
        assertTrue(neu.removeProtection())
        assertTrue(File(dir, "account.json").readText().contains("1111"))
        assertTrue(zweitDatei.readText().contains("2222"))

        // PIN forgotten: second portfolios are deliberately deleted, the directory starts with the main portfolio
        assertTrue(neu.protect(k))
        sc2.cancel()
        val sc3 = testStoreScope()
        val gesperrt = Store(dir, sc3)
        gesperrt.discardStore()
        assertEquals(1, gesperrt.depotVerzeichnis.value.eintraege.size)
        assertFalse(zweitDatei.exists())
        assertTrue(File(dir, "account.json").readText().startsWith("{"))
        sc3.cancel()
        dir.deleteRecursively()
        Unit
    }

    @Test fun switchAbortsOnReadErrorWithoutOverwritingWithEmpty() = runBlocking {
        val dir = folderOf()
        val sc = testStoreScope()
        val store = Store(dir, sc)
        store.replace(Account(cash = 10.0))
        delay(150)
        val e = store.createPortfolio("Zweit", 5.0, wechseln = false)!!
        // Read error: the file exists but is not an account
        DepotVerwaltung085.portfolioFileFor(dir, e.id).writeText("kaputt")
        assertFalse(store.switchPortfolio(e.id))
        assertEquals(DepotVerwaltung085.HAUPT_ID, store.depotVerzeichnis.value.aktiv)
        assertEquals(10.0, store.account.value.cash, 1e-9)
        assertEquals("kaputt", DepotVerwaltung085.portfolioFileFor(dir, e.id).readText())
        // Missing file: new, empty portfolio
        DepotVerwaltung085.portfolioFileFor(dir, e.id).delete()
        assertTrue(store.switchPortfolio(e.id))
        // Delete from the unreadable second portfolio back to the main portfolio: the main portfolio is kept
        assertTrue(store.deletePortfolio(e.id))
        assertEquals(10.0, store.account.value.cash, 1e-9)
        assertTrue(File(dir, "account.json").readText().contains("10"))
        sc.cancel()
        dir.deleteRecursively()
        Unit
    }

    @Test fun backupContainsAllPortfoliosAndOldBackupsStayReadable() = runBlocking {
        val dir = folderOf()
        val sc = testStoreScope()
        val store = Store(dir, sc)
        store.replace(Account(cash = 100.0))
        delay(150)
        store.createPortfolio("Echtes Depot", 250.0, wechseln = true)
        val alle = store.allAccounts()
        val haupt = alle.first { it.first.id == DepotVerwaltung085.HAUPT_ID }
        val weitere = alle.filter { it.first.id != DepotVerwaltung085.HAUPT_ID }.map { (e, k) -> Backup.DepotSicherung(e.id, e.name, k) }
        val text = Backup.export(haupt.second, Settings(), 1L, weitere = weitere, hauptName = haupt.first.name)
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload
        assertEquals(100.0, p.account.cash, 1e-9)
        assertEquals(1, p.weitereDepots.size)
        assertEquals("Echtes Depot", p.weitereDepots[0].name)
        assertEquals(250.0, p.weitereDepots[0].account.cash, 1e-9)

        // Restore into a fresh folder
        val dir2 = folderOf()
        val sc2 = testStoreScope()
        val ziel = Store(dir2, sc2)
        assertTrue(ziel.putPortfolio(DepotVerwaltung085.HAUPT_ID, p.hauptName, p.account))
        for (w in p.weitereDepots) assertTrue(ziel.putPortfolio(w.id, w.name, w.account))
        assertEquals(100.0, ziel.account.value.cash, 1e-9)
        assertEquals(2, ziel.depotVerzeichnis.value.eintraege.size)
        assertTrue(ziel.switchPortfolio(p.weitereDepots[0].id))
        assertEquals(250.0, ziel.account.value.cash, 1e-9)
        // nurNeu leaves an existing portfolio untouched
        assertTrue(ziel.putPortfolio(p.weitereDepots[0].id, "Anders", Account(cash = 1.0), nurNeu = true))
        assertEquals(250.0, ziel.account.value.cash, 1e-9)

        // Old backup: only one portfolio, no further ones
        val alt = Backup.export(Account(cash = 5.0), Settings(), 1L)
        val pa = (Backup.parse(alt) as Backup.Outcome.Ok).payload
        assertTrue(pa.weitereDepots.isEmpty())
        // An invalid further portfolio makes the backup invalid
        val schlecht = Backup.export(Account(cash = 5.0), Settings(), 1L, weitere = listOf(Backup.DepotSicherung("x", "X", Account(cash = -50.0))))
        assertTrue(Backup.parse(schlecht) is Backup.Outcome.Error)
        sc.cancel(); sc2.cancel()
        dir.deleteRecursively(); dir2.deleteRecursively()
        Unit
    }

    // ------------------------------------------------------------ Look-through

    private fun vp(sym: String, name: String, qty: Double, preis: Double) =
        ValuedPosition(Position(key = sym, name = name, symbol = sym, qty = qty, avgPrice = preis, openedAt = 1L), price = preis, prevPrice = preis)

    @Test fun lookThroughGivesDirectPositionAndEtfHoldingSameKey() {
        val pos = listOf(vp("AAPL", "Apple", 10.0, 100.0), vp("IWDA.AS", "World ETF", 10.0, 100.0))
        val best = mapOf(
            "IWDA.AS" to listOf(
                NportBestand.Position("Apple Inc", "", "US0378331005", "", 5.0, "EC", 0.0),
                NportBestand.Position("Anderer Wert", "", "US0000000001", "", 40.0, "EC", 0.0),
            ),
        )
        // Neither the stock's master data nor an entry per ISIN: only the name leads to the symbol
        val perName = DepotDurchschau085.calculate(pos, best, namenNachSymbol = mapOf("Apple Inc" to "AAPL"))
        assertEquals(1, perName.positionen.count { it.symbol == "AAPL" })
        assertEquals(2, perName.positionen.first { it.symbol == "AAPL" }.quellen.size)
        // Only the ISIN of the direct position from the app's master data
        val perIsin = DepotDurchschau085.calculate(pos, best, isinNachSymbol = mapOf("AAPL" to "US0378331005"))
        val apple = perIsin.positionen.first { it.isin == "US0378331005" }
        assertEquals(2, apple.quellen.size)
        // Top list: only 45 % of the ETF known, the rest stands as its own position
        val rest = perName.positionen.first { it.art == DepotDurchschau085.Art.REST }
        assertEquals(1000.0 * 0.55, rest.betragEur, 1e-6)
        assertEquals("SYM:AAPL", perName.klumpenWarnung!!.schluessel)
        // Countries: shares of the whole portfolio, without assignment the rest stands as other
        val mitLand = DepotDurchschau085.calculate(
            pos, best, stammNachSymbol = mapOf("AAPL" to DepotDurchschau085.Stamm("AAPL", "Apple", land = "USA")),
        )
        assertEquals(1000.0 * 0.5 / 1000.0 * 100.0, mitLand.laender.first { !it.istSonstige }.anteilPct, 1e-6)
        assertTrue(mitLand.laender.last().istSonstige)
        assertEquals(100.0, mitLand.laender.sumOf { it.anteilPct }, 1e-6)
    }

    @Test fun unresolvedWorldEtfIsNoConcentration() {
        val pos = listOf(vp("IWDA.AS", "World ETF", 10.0, 100.0).let { it.copy(position = it.position.copy(art = AssetType.ETF.name)) })
        val erg = DepotDurchschau085.calculate(pos, emptyMap())
        assertNull(erg.klumpenWarnung)
        assertEquals(DepotDurchschau085.Art.ETF_GANZ, erg.positionen[0].art)
        assertEquals(0.0, erg.top5Pct, 1e-9)
    }

    // ------------------------------------------------------------ Tax

    private val jetzt = LocalDate.of(2026, 11, 29).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

    private fun etf(sym: String, name: String, qty: Double, kauf: Double, kurs: Double) = ValuedPosition(
        Position(key = sym, name = name, symbol = sym, qty = qty, avgPrice = kauf, openedAt = 1L, lots = listOf(Lot(qty, kauf, 1L)), art = AssetType.ETF.name),
        price = kurs, prevPrice = kurs,
    )

    @Test fun allowanceIsSpreadAcrossSuggestionsAndOnlyWholeShares() {
        val a = etf("AAA.DE", "Welt Aktien ETF", 100.0, 100.0, 150.0)
        val b = etf("BBB.DE", "USA Aktien ETF", 100.0, 100.0, 150.0)
        val aktie = ValuedPosition(
            Position(key = "XYZ", name = "XYZ Corp", symbol = "XYZ", qty = 10.0, avgPrice = 100.0, openedAt = 1L, lots = listOf(Lot(10.0, 100.0, 1L)), art = AssetType.STOCK.name),
            price = 133.3, prevPrice = 133.3,
        )
        val erg = SteuerOptimierer085.calculate(Account(tax = TaxState(year = 2026)), listOf(a, b, aktie), 1000.0, KostenbasisMethode.FIFO, jetzt)
        val summe = erg.vorschlaege.sumOf { it.steuerpflichtigerGewinnEur }
        assertTrue("Summe $summe ueber dem Freibetrag", summe <= 1000.0 + 0.01)
        assertTrue(erg.vorschlaege.size >= 2)
        val s = erg.vorschlaege.first { it.symbol == "XYZ" }
        assertEquals(s.stueckVerkaufen, Math.floor(s.stueckVerkaufen), 1e-9)
        assertEquals(30, erg.vorschlaege.first { it.symbol == "AAA.DE" || it.symbol == "BBB.DE" }.teilfreistellungPct)
    }

    @Test fun partialExemptionFollowsFundType() {
        val renten = etf("EUNH.DE", "iShares Euro Govt Bond ETF", 100.0, 100.0, 110.0)
        val erg = SteuerOptimierer085.calculate(Account(tax = TaxState(year = 2026)), listOf(renten), 1000.0, KostenbasisMethode.FIFO, jetzt)
        val v = erg.vorschlaege.single()
        assertEquals(0, v.teilfreistellungPct)
        assertFalse(v.teilfreistellungAktiv)
        // 1000 EUR allowance, 10 EUR profit per unit without exemption: exactly 100 units
        assertEquals(100.0, v.stueckVerkaufen, 0.01)
    }
}
