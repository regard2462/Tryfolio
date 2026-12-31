package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Watchliste
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung076WatchlistenListenTest {
    private val t = 1_000L

    @Test fun oldStateBecomesFirstList() {
        val json = """{"app":"troetenrepublik","format":2,"account":{"cash":10.0,"watchlist":["SAP.DE","AAPL"]}}"""
        val a = (Backup.parse(json) as Backup.Outcome.Ok).payload.account
        assertEquals(listOf("SAP.DE", "AAPL"), a.ersteListe)
        assertEquals(1, a.watchlisten.size)
        assertEquals(listOf("SAP.DE", "AAPL"), a.watchlist)
        assertTrue(a.weitereListen.isEmpty())
        // Round trip with further lists
        val b = Watchlisten.createNew(a, "Tech")
        val c = (Backup.parse(Backup.export(b, app.tryfolio.data.Settings())) as Backup.Outcome.Ok).payload.account
        assertEquals(b.watchlisten, c.watchlisten)
    }

    @Test fun addAndRemovePerList() {
        var a = Watchlisten.createNew(Account(ersteListe = listOf("SAP.DE")), "Tech")
        a = Trading.watch(a, "NVDA", 100.0, t, 1)
        assertEquals(listOf("SAP.DE"), a.watchlisten[0].symbole)
        assertEquals(listOf("NVDA"), a.watchlisten[1].symbole)
        // On both lists: the reference point stays that of the first addition
        a = Trading.watch(a, "NVDA", 200.0, t + 1, 0)
        assertEquals(setOf(0, 1), Watchlisten.listsContaining(a, "NVDA"))
        assertEquals(100.0, a.watchMeta["NVDA"]!!.price, 0.0)
        // Remove from one list only
        a = Trading.unwatch(a, "NVDA", 1)
        assertEquals(setOf(0), Watchlisten.listsContaining(a, "NVDA"))
        assertTrue("NVDA" in a.watchlist)
        // From all
        a = Trading.unwatch(a, "NVDA")
        assertTrue("NVDA" !in a.watchlist)
        // Selection sets exactly the chosen lists
        a = Watchlisten.pickFrom(a, "AAPL", 50.0, t, setOf(1))
        assertEquals(setOf(1), Watchlisten.listsContaining(a, "AAPL"))
        a = Watchlisten.pickFrom(a, "AAPL", 50.0, t, setOf(0))
        assertEquals(setOf(0), Watchlisten.listsContaining(a, "AAPL"))
    }

    @Test fun unionAndManagement() {
        var a = Account(ersteListe = listOf("A", "B"))
        a = Watchlisten.createNew(a, " Zwei ")
        a = Watchlisten.createNew(a, "")
        assertEquals(2, a.watchlisten.size)
        assertEquals("Zwei", a.watchlisten[1].name)
        a = Trading.watch(a, "B", 1.0, t, 1)
        a = Trading.watch(a, "C", 1.0, t, 1)
        assertEquals(listOf("A", "B", "C"), a.watchlist)
        a = Watchlisten.renameEntry(a, 0, "Eins")
        assertEquals("Eins", a.watchlisten[0].name)
        // Delete the first: the second moves up, the last cannot be deleted
        a = Watchlisten.deleteItem(a, 0)
        assertEquals(listOf("B", "C"), a.ersteListe)
        assertEquals("Zwei", a.ersteListeName)
        assertEquals(a, Watchlisten.deleteItem(a, 0))
        assertEquals(1, a.watchlisten.size)
    }

    @Test fun mergingUnitesLists() {
        val a = Account(ersteListe = listOf("X"), weitereListen = listOf(Watchliste("Tech", listOf("N"))))
        val b = Account(ersteListe = listOf("Y"), weitereListen = listOf(Watchliste("tech", listOf("M")), Watchliste("Neu", listOf("Q"))))
        val m = Watchlisten.mergeAccounts(a, b)
        assertEquals(listOf("X", "Y"), m.ersteListe)
        assertEquals(listOf(Watchliste("Tech", listOf("N", "M")), Watchliste("Neu", listOf("Q"))), m.weitereListen)
        assertEquals(listOf("X", "Y", "N", "M", "Q"), m.watchlist)
    }
}
