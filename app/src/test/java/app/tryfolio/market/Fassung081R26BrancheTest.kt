package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Round 26: sector and industry pages of Yahoo.
class Fassung081R26BrancheTest {
    @Test
    fun keysFollowYahooSpelling() {
        assertEquals("technology", YahooBranche.keyOf("Technology"))
        assertEquals("financial-services", YahooBranche.keyOf("Financial Services"))
        assertEquals("software-infrastructure", YahooBranche.keyOf("Software - Infrastructure"))
        assertEquals("semiconductor-equipment-materials", YahooBranche.keyOf("Semiconductor Equipment & Materials"))
        assertEquals("oil-gas-ep", YahooBranche.keyOf("Oil & Gas E&P"))
        assertEquals("drug-manufacturers-general", YahooBranche.keyOf("Drug Manufacturers - General"))
        assertEquals("banks-diversified", YahooBranche.keyOf("Banks - Diversified"))
    }

    @Test
    fun sheetIsRead() {
        val body = """{"data":{"name":"Technology","topCompanies":[{"symbol":"AAPL","name":"Apple Inc.","marketWeight":{"raw":0.17,"fmt":"17%"}}],
            "industries":[{"name":"All Industries","marketWeight":{"raw":1.0}},{"key":"software-infrastructure","name":"Software - Infrastructure","marketWeight":{"raw":0.25}}],
            "topETFs":[{"symbol":"QQQ","name":"Invesco QQQ"}],"topMutualFunds":[]}}"""
        val b = YahooBranche.readFrom(body)!!
        assertEquals("Technology", b.name)
        assertEquals(0.17, b.firmen[0].gewicht!!, 1e-9)
        assertEquals(1, b.unter.size)
        assertEquals("software-infrastructure", b.unter[0].schluessel)
        assertEquals("QQQ", b.etfs[0].symbol)
        assertTrue(b.fonds.isEmpty())
        assertNull(YahooBranche.readFrom("""{"data":{}}"""))
        assertNull(YahooBranche.readFrom("kein json"))
    }
}
