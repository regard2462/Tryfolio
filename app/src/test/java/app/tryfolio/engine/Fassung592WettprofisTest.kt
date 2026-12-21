package app.tryfolio.engine

import app.tryfolio.market.Prognose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: large bets with more precise topics and 60 days, conspicuous bets of successful Polymarket traders.
// Wallets and amounts are made up.
class Fassung592WettprofisTest {
    private val a = "0x" + "a".repeat(40)
    private val b = "0x" + "b".repeat(40)
    private val c = "0x" + "c".repeat(40)
    private val jetzt = 1_800_000_000_000L
    private val stunde = 3_600_000L

    private fun betOf(wallet: String, betrag: Double, preis: Double, vorStunden: Int, thema: String = "politics", titel: String = "Wahl?", ausgang: String = "Yes", kauf: Boolean = true) =
        Prognose.GrosseWette(titel, ausgang, kauf, betrag, preis, jetzt - vorStunden * stunde, "ereignis", "", thema, wallet)

    @Test fun parseLeaderboard() {
        // Structure of the Data API v2 (since 5.94)
        val t = """{"data":[{"rank":1,"user_id":"${a.uppercase().replace("0X", "0x")}","volume":1000000,"pnl":250000.5},""" +
            """{"rank":2,"user_id":"kaputt","pnl":5},{"rank":3,"user_id":"$b","pnl":30000,"volume":10}],"pagination":{"next_cursor":null}}"""
        val l = Prognose.parseLeaderboard(t, "POLITICS", "ALL")
        assertEquals(2, l.size)
        assertEquals(a, l[0].wallet)
        assertEquals(1, l[0].rang)
        assertEquals(250_000.5, l[0].gewinn, 1e-9)
        assertEquals(3, l[1].rang)
        assertTrue(Prognose.leaderboardUrl("FINANCE", "MONTH").contains("category=FINANCE&timePeriod=MONTH&orderBy=PNL"))
        assertNull(Prognose.traderTradesUrl("0x123"))
        assertTrue(Prognose.traderTradesUrl(a)!!.contains("user=$a"))
    }

    @Test fun prosBestRank() {
        val p = Wettprofis.proTraders(
            listOf(
                Wettprofis.Platz(a, "POLITICS", "ALL", 12, 900_000.0, 0.0),
                Wettprofis.Platz(a, "FINANCE", "MONTH", 3, 60_000.0, 0.0),
                // Too little profit and sports do not count
                Wettprofis.Platz(b, "POLITICS", "MONTH", 1, 10_000.0, 0.0),
                Wettprofis.Platz(c, "SPORTS", "ALL", 1, 5_000_000.0, 0.0),
            ),
        )
        assertEquals(setOf(a), p.keys)
        assertEquals(3, p.getValue(a).rang)
        assertEquals("FINANCE", p.getValue(a).kategorie)
        assertEquals(900_000.0, p.getValue(a).gewinn, 1e-9)
        assertEquals(1.0, Wettprofis.Profi(a, "POLITICS", "ALL", 1, 1.0).gewicht, 1e-9)
        assertEquals(0.3, Wettprofis.Profi(a, "POLITICS", "ALL", 80, 1.0).gewicht, 1e-9)
    }

    @Test fun unusualBets() {
        val profis = mapOf(a to Wettprofis.Profi(a, "POLITICS", "ALL", 2, 1e6), b to Wettprofis.Profi(b, "ECONOMICS", "MONTH", 40, 1e5))
        val ab = jetzt - 24 * stunde
        val l = Wettprofis.isNotable(
            listOf(
                // Outsider in two parts: together $12,000 at a weighted 20 %
                betOf(a, 8_000.0, 0.2, 2), betOf(a, 4_000.0, 0.2, 1),
                // Sports does not count, not even for a pro
                betOf(a, 90_000.0, 0.1, 3, thema = "sports", titel = "Spiel?"),
                // Not a pro
                betOf(c, 200_000.0, 0.1, 3, titel = "Andere?"),
                // Sale and too old do not count
                betOf(b, 60_000.0, 0.5, 2, titel = "Zinsen?", kauf = false),
                betOf(b, 60_000.0, 0.5, 30, titel = "Alt?"),
                // Large, but favorite: reason GROSS
                betOf(b, 70_000.0, 0.8, 5, titel = "Zoll?"),
                // Small and favorite: no reason
                betOf(b, 6_000.0, 0.9, 5, titel = "Klein?"),
            ),
            profis, ab,
        )
        assertEquals(2, l.size)
        val aussen = l.single { it.wette.wallet == a }
        assertEquals(12_000.0, aussen.wette.betrag, 1e-9)
        assertEquals(0.2, aussen.wette.preis, 1e-9)
        assertEquals(listOf(Wettprofis.Grund.AUSSENSEITER), aussen.gruende)
        val gross = l.single { it.wette.wallet == b }
        assertEquals(listOf(Wettprofis.Grund.GROSS), gross.gruende)
        // Outsider of a better pro comes first
        assertEquals(a, l.first().wette.wallet)
    }

    @Test fun unusuallyLarge() {
        val profis = mapOf(a to Wettprofis.Profi(a, "FINANCE", "ALL", 5, 1e6))
        val l = Wettprofis.isNotable(
            listOf(
                betOf(a, 6_000.0, 0.6, 1, titel = "A?"), betOf(a, 7_000.0, 0.6, 1, titel = "B?"), betOf(a, 6_500.0, 0.6, 1, titel = "C?"),
                betOf(a, 30_000.0, 0.6, 1, titel = "D?"),
            ),
            profis, jetzt - 24 * stunde,
        )
        assertEquals("D?", l.single().wette.titel)
        assertEquals(listOf(Wettprofis.Grund.UNGEWOEHNLICH), l.single().gruende)
    }

    // Both sides of the same market (hedge) and nearly certain outcomes do not count.
    @Test fun hedgingAndFavorites() {
        val profis = mapOf(a to Wettprofis.Profi(a, "POLITICS", "MONTH", 1, 1e6), b to Wettprofis.Profi(b, "POLITICS", "MONTH", 2, 1e6))
        val l = Wettprofis.isNotable(
            listOf(
                betOf(a, 60_000.0, 0.4, 2, titel = "Wahl?", ausgang = "Yes"), betOf(a, 80_000.0, 0.55, 1, titel = "Wahl?", ausgang = "No"),
                betOf(b, 150_000.0, 0.95, 1, titel = "Zinsen?"),
                betOf(b, 60_000.0, 0.3, 1, titel = "Wahl?"),
            ),
            profis, jetzt - 24 * stunde,
        )
        assertEquals(listOf(b to "Wahl?"), l.map { it.wette.wallet to it.wette.titel })
        assertEquals(listOf(Wettprofis.Grund.AUSSENSEITER, Wettprofis.Grund.GROSS), l.single().gruende)
    }

    @Test fun rankingNames() {
        val t = """{"data":[{"rank":1,"user_id":"$a","pnl":90000,"volume":5,"user_name":"Flaznorp"},""" +
            """{"rank":2,"user_id":"$b","pnl":80000,"volume":5,"user_name":"${b}-1759935795465"},""" +
            """{"rank":3,"user_id":"$c","pnl":70000,"volume":5}]}"""
        val l = Prognose.parseLeaderboard(t, "POLITICS", "ALL")
        assertEquals(listOf("Flaznorp", "", ""), l.map { it.name })
        val p = Wettprofis.proTraders(l + Prognose.parseLeaderboard(t.replace("Flaznorp", "Anderer"), "FINANCE", "MONTH").map { it.copy(rang = it.rang + 10) })
        assertEquals("Flaznorp", p.getValue(a).name)
        assertEquals("", p.getValue(b).name)
    }

    @Test fun topicsAndPeriods() {
        assertEquals("fed", Prognose.topicOf(listOf("economy", "fed-rates")))
        assertEquals("middle-east", Prognose.topicOf(listOf("geopolitics", "iran")))
        assertEquals("sports", Prognose.topicOf(listOf("sports", "ai")))
        assertEquals("economy", Prognose.topicOf(listOf("economy", "inflation")))
        assertTrue(Prognose.THEMEN.map { it.schluessel }.containsAll(listOf("fed", "tariffs", "earnings", "ukraine", "ai", "weather", "mentions")))
        assertEquals(4, Prognose.WettZeit.entries.size)
        assertEquals(60 * 24, Prognose.WettZeit.ZWEI_MONATE.stunden)
        // Wallet only with a valid address
        val w = Prognose.parseLargeBets("""{"data":[{"proxy_wallet":"$a","side":"BUY","size":100,"price":0.5,"timestamp":1,"title":"T","outcome":"Yes","event_slug":"e"}]}""")
        assertEquals(a, w.single().wallet)
    }
}
