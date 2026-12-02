package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// 0.84: Eine WKN aus einem Commerzbank-Beleg wird mit Heimatland DE abgebildet, damit SAP (716460) an Xetra landet
// und nicht am US-Freiverkehr (SAPGF), auch wenn der Nutzer in den USA steuerpflichtig ist.
class WknHandelsplatzTest {

    private val antwort = """[{"data":[
        {"figi":"A","name":"SAP SE","ticker":"SAP","exchCode":"SW","securityType":"Common Stock","marketSector":"Equity"},
        {"figi":"B","name":"SAP SE","ticker":"SAP","exchCode":"GR","securityType":"Common Stock","marketSector":"Equity"},
        {"figi":"C","name":"SAP SE","ticker":"SAPGF","exchCode":"US","securityType":"Common Stock","marketSector":"Equity"}
    ]}]"""

    @Test
    fun wknMitHeimatDeGibtXetraZuerst() {
        val e = WertsucheFigi.lesen(antwort)
        assertEquals("SAP.DE", WertsucheFigi.kandidaten(e, "716460", "DE").first())
    }
}
