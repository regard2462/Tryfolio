package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 26: Sektor- und Branchenseiten von Yahoo.
class Fassung081R26BrancheTest {
    @Test
    fun schluesselFolgenYahoosSchreibweise() {
        assertEquals("technology", YahooBranche.schluessel("Technology"))
        assertEquals("financial-services", YahooBranche.schluessel("Financial Services"))
        assertEquals("software-infrastructure", YahooBranche.schluessel("Software - Infrastructure"))
        assertEquals("semiconductor-equipment-materials", YahooBranche.schluessel("Semiconductor Equipment & Materials"))
        assertEquals("oil-gas-ep", YahooBranche.schluessel("Oil & Gas E&P"))
        assertEquals("drug-manufacturers-general", YahooBranche.schluessel("Drug Manufacturers - General"))
        assertEquals("banks-diversified", YahooBranche.schluessel("Banks - Diversified"))
    }

    @Test
    fun blattWirdGelesen() {
        val body = """{"data":{"name":"Technology","topCompanies":[{"symbol":"AAPL","name":"Apple Inc.","marketWeight":{"raw":0.17,"fmt":"17%"}}],
            "industries":[{"name":"All Industries","marketWeight":{"raw":1.0}},{"key":"software-infrastructure","name":"Software - Infrastructure","marketWeight":{"raw":0.25}}],
            "topETFs":[{"symbol":"QQQ","name":"Invesco QQQ"}],"topMutualFunds":[]}}"""
        val b = YahooBranche.lesen(body)!!
        assertEquals("Technology", b.name)
        assertEquals(0.17, b.firmen[0].gewicht!!, 1e-9)
        assertEquals(1, b.unter.size)
        assertEquals("software-infrastructure", b.unter[0].schluessel)
        assertEquals("QQQ", b.etfs[0].symbol)
        assertTrue(b.fonds.isEmpty())
        assertNull(YahooBranche.lesen("""{"data":{}}"""))
        assertNull(YahooBranche.lesen("kein json"))
    }
}
