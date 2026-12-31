package app.tryfolio.engine

import app.tryfolio.market.InsiderBehoerde
import app.tryfolio.market.InsiderQuellen
import app.tryfolio.market.InsiderWelt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Taiwan: advance notifications of share sales by insiders (TWSE OpenAPI t187ap12_L). The response is shortened, structure
// and values come from a real fetch of 14.11.2026.
class Fassung080InsiderTaiwanTest {
    private val antwort = """[
      {"出表日期":"1151113","公司代號":"2610","公司名稱":"華航","申報人身分":"法人董事代表人本人","姓名":"黃世惠",
       "預定轉讓方式及股數-轉讓方式":" 一般交易(每日得轉讓股數限制)","預定轉讓方式及股數-轉讓股數":" 69009","每日於盤中交易最大得轉讓股數":"6174988","受讓人":"",
       "目前持有股數-自有持股":"69770","目前持有股數-保留運用決定權信託股數":"0","預定轉讓總股數-自有持股":"69009","預定轉讓總股數-保留運用決定權信託股數":"0",
       "預定轉讓後持股-自有持股":"761","預定轉讓後持股-保留運用決定權信託股數":"0","有效轉讓期間":"1151116~1151215"},
      {"出表日期":"1151113","公司代號":"2820","公司名稱":"華票","申報人身分":"大股東本人","姓名":"寶佳資產管理股份有限公司",
       "預定轉讓方式及股數-轉讓方式":" 一般交易(每日得轉讓股數限制)","預定轉讓方式及股數-轉讓股數":" 4000000","每日於盤中交易最大得轉讓股數":"1372960","受讓人":"",
       "目前持有股數-自有持股":"137430000","目前持有股數-保留運用決定權信託股數":"0","預定轉讓總股數-自有持股":"4000000","預定轉讓總股數-保留運用決定權信託股數":"0",
       "預定轉讓後持股-自有持股":"133430000","預定轉讓後持股-保留運用決定權信託股數":"0","有效轉讓期間":"1151116~1151215"}]"""

    @Test fun dateInMinguoCalendar() {
        assertEquals("2026-11-13", InsiderWelt.parseTaiwanDate("1151113"))
        assertEquals("", InsiderWelt.parseTaiwanDate(""))
        assertEquals("", InsiderWelt.parseTaiwanDate("20261113"))
    }

    @Test fun parsesInsiderDeclarations() {
        val a = InsiderWelt.parseTaiwanTrades(antwort, "2610")
        assertEquals(1, a.size)
        val g = a[0]
        assertEquals("華航", g.e)
        assertEquals("黃世惠", g.p)
        assertEquals("A", g.r)
        assertEquals("V", g.art)
        assertEquals("2026-11-13", g.d)
        assertEquals(69009.0, g.n, 0.0)
        assertEquals("761", g.o)
        assertEquals("TWD", g.w)
        assertEquals("2610", g.c)
        val b = InsiderWelt.parseTaiwanTrades(antwort, "2820").single()
        assertEquals("N", b.r)
        assertEquals(4_000_000.0, b.n, 0.0)
        // Stock without a notification, empty and broken responses
        assertTrue(InsiderWelt.parseTaiwanTrades(antwort, "2330").isEmpty())
        assertTrue(InsiderWelt.parseTaiwanTrades("[]", "2610").isEmpty())
        assertTrue(InsiderWelt.parseTaiwanTrades("kein json", "2610").isEmpty())
    }

    @Test fun assignmentAndFetch() = runBlocking {
        assertEquals("TW" to "2610", InsiderWelt.exchangeOf("2610.TW"))
        assertNull(InsiderWelt.exchangeOf("6488.TWO"))
        assertTrue("TW" in InsiderBehoerde.JE_AKTIE)
        assertEquals(listOf("TW" to "2610"), InsiderWelt.candidatesFor("2610.TW", "TW0002610003", "TW", ""))
        val netz = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = if (url == InsiderWelt.TWSE_VORAB) antwort else null
            override suspend fun bytes(url: String): ByteArray? = null
        }
        val r = InsiderWelt.fetchCountryTrades(netz, "TW", "2610", "TW0002610003", "China Airlines", java.time.LocalDate.of(2026, 11, 14))
        assertNotNull(r)
        assertEquals("TW", r!!.first)
        assertEquals(1, r.second.size)
        val tot = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = null
            override suspend fun bytes(url: String): ByteArray? = null
        }
        assertNull(InsiderWelt.fetchCountryTrades(tot, "TW", "2610", "", "", java.time.LocalDate.of(2026, 11, 14)))
    }
}
