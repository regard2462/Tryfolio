package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// 0.84: A WKN from a Commerzbank receipt is mapped with home country DE, so that SAP (716460) lands on Xetra
// and not on the US over-the-counter market (SAPGF), even if the user is tax-resident in the USA.
class WknHandelsplatzTest {

    private val antwort = """[{"data":[
        {"figi":"A","name":"SAP SE","ticker":"SAP","exchCode":"SW","securityType":"Common Stock","marketSector":"Equity"},
        {"figi":"B","name":"SAP SE","ticker":"SAP","exchCode":"GR","securityType":"Common Stock","marketSector":"Equity"},
        {"figi":"C","name":"SAP SE","ticker":"SAPGF","exchCode":"US","securityType":"Common Stock","marketSector":"Equity"}
    ]}]"""

    @Test
    fun wknWithHomeDeGivesXetraFirst() {
        val e = WertsucheFigi.readFrom(antwort)
        assertEquals("SAP.DE", WertsucheFigi.candidatesFor(e, "716460", "DE").first())
    }
}
