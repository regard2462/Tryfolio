package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Market capitalizations of the Moscow Exchange from the ISS response (shortened).
class MoexTest {
    @Test
    fun readsMarketCapsAndSkipsEmpty() {
        val antwort = """{"marketdata":{"columns":["SECID","ISSUECAPITALIZATION"],"data":[["ABIO",4393247286.42],["AFLT",152749130080.3],["AIIQ",null],["XX",0]]}}"""
        val m = Moex.readFrom(antwort)
        assertEquals(2, m.size)
        assertEquals(152749130080.3, m.getValue("AFLT"), 0.0)
        assertTrue("AIIQ" !in m && "XX" !in m)
        assertTrue(Moex.readFrom("kaputt").isEmpty())
    }
}
