package app.tryfolio.engine

import app.tryfolio.market.Kongress
import app.tryfolio.market.MarFormular
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.94: corrections to insider and Congress data from the expert review.
class Fassung594InsiderTest {

    private fun zeile(code: String, stueck: Int, preis: Double, nach: Int, form: String) = """
        <nonDerivativeTransaction>
            <transactionDate><value>2026-09-15</value></transactionDate>
            <transactionCoding><transactionCode>$code</transactionCode></transactionCoding>
            <transactionAmounts><transactionShares><value>$stueck</value></transactionShares><transactionPricePerShare><value>$preis</value></transactionPricePerShare></transactionAmounts>
            <postTransactionAmounts><sharesOwnedFollowingTransaction><value>$nach</value></sharesOwnedFollowingTransaction></postTransactionAmounts>
            <ownershipNature><directOrIndirectOwnership><value>$form</value></directOrIndirectOwnership></ownershipNature>
        </nonDerivativeTransaction>"""

    private fun messageOf(eigner: String, zeilen: String) = """<?xml version="1.0"?>
<ownershipDocument>
    <issuer><issuerCik>0000000001</issuerCik><issuerName>EXAMPLE CORP</issuerName><issuerTradingSymbol>EXM</issuerTradingSymbol></issuer>
    $eigner
    <nonDerivativeTable>$zeilen</nonDerivativeTable>
</ownershipDocument>"""

    private fun ownersTable(name: String, director: Int, officer: Int, titel: String) = """
    <reportingOwner>
        <reportingOwnerId><rptOwnerName>$name</rptOwnerName></reportingOwnerId>
        <reportingOwnerRelationship><isDirector>$director</isDirector><isOfficer>$officer</isOfficer><officerTitle>$titel</officerTitle></reportingOwnerRelationship>
    </reportingOwner>"""

    @Test fun holdingAfterwardsOnlyFromDirectRows() {
        val xml = messageOf(ownersTable("Doe Jane", 0, 1, "Chief Executive Officer"),
            zeile("P", 1000, 10.0, 5000, "D") + zeile("P", 500, 10.0, 200000, "I"))
        val g = SecInsider.parseForm4(xml, "0000000001-26-000001").single()
        assertEquals(1500.0, g.n, 1e-9)
        assertEquals(15000.0, g.wert, 1e-9)
        assertEquals(5000.0, g.nach!!, 1e-9)
        // Share of the direct holding: 1,000 of 5,000
        assertEquals(0.2, g.anteil!!, 1e-9)
        assertEquals(4000.0, g.vor!!, 1e-9)
    }

    @Test fun vicePresidentsAreNotTopManagement() {
        assertEquals("F", SecInsider.roleOf(director = false, officer = true, titel = "Executive Vice President"))
        assertEquals("F", SecInsider.roleOf(director = false, officer = true, titel = "SVP, Controller"))
        assertEquals("A", SecInsider.roleOf(director = true, officer = false, titel = "Vice Chairman"))
        assertEquals("S", SecInsider.roleOf(director = false, officer = true, titel = "President"))
        assertEquals("S", SecInsider.roleOf(director = false, officer = true, titel = "EVP and Chief Financial Officer"))
        assertEquals("S", SecInsider.roleOf(director = true, officer = false, titel = "Chairman of the Board"))
    }

    @Test fun jointFilingTakesNameOfHighestRole() {
        val xml = messageOf(ownersTable("Example Fund LP", 0, 0, "") + ownersTable("Roe Richard", 1, 0, ""), zeile("S", 100, 20.0, 900, "D"))
        val g = SecInsider.parseForm4(xml, "0000000001-26-000002").single()
        assertEquals("Richard Roe", g.p)
        assertEquals("A", g.r)
    }

    private fun businessOf(wert: String, typ: String, art: Kongress.Art, von: Long, bis: Long?) =
        Kongress.Geschaeft("", wert, "EXM", typ, art, 1_000L, 2_000L, von, bis)

    @Test fun boughtPutsDoNotCountAsPurchase() {
        val p = Kongress.itemOf(listOf(
            businessOf("Example Corp - Put Options", "OP", Kongress.Art.KAUF, 15_001, 50_000),
            businessOf("Example Corp - Call Options", "OP", Kongress.Art.KAUF, 1_001, 15_000),
        )).single()
        assertEquals(8_000.5, p.kaeufe, 1e-9)
    }

    @Test fun publicFromFiling() {
        val g = businessOf("Example Corp", "ST", Kongress.Art.KAUF, 1_001, 15_000)
        assertEquals(2_000L, g.oeffentlich)
        assertEquals(5_000L, g.copy(eingereicht = 5_000L).oeffentlich)
    }

    @Test fun currencyForLiechtensteinAndRomania() {
        assertEquals("CHF", MarFormular.currencyForIsin("LI0315487269"))
        assertEquals("RON", MarFormular.currencyForIsin("ROSNPPACNOR9"))
        assertTrue(MarFormular.currencyForIsin("BG1100003166") == "EUR")
    }
}
