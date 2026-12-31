package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Names of the vault entries that are deleted at start.
class Fassung593TresorBereinigungTest {
    @Test fun vaultNamesPerKind() {
        val alpaca = TresorBereinigung.vaultNames("ALPACA")
        assertEquals(TresorBereinigung.ARTEN.getValue("ALPACA").size, alpaca.size)
        TresorBereinigung.ARTEN.getValue("ALPACA").forEach { feld ->
            assertTrue(alpaca.contains("broker_alpaca_$feld"))
        }
        val comdirect = TresorBereinigung.vaultNames("COMDIRECT")
        listOf("clientId", "clientSecret", "zugang", "pin").forEach { feld ->
            assertTrue(comdirect.contains("broker_comdirect_$feld"))
        }
        val ibkr = TresorBereinigung.vaultNames("IBKR")
        assertTrue(ibkr.contains("broker_ibkr_adresse"))
        assertTrue(ibkr.contains("broker_ibkr_zertifikat"))
    }

    @Test fun unknownKindIsEmpty() {
        assertTrue(TresorBereinigung.vaultNames("UNBEKANNT").isEmpty())
    }

    @Test fun allWithoutDuplicates() {
        val alle = TresorBereinigung.allVaultNames()
        assertEquals(alle.size, alle.toSet().size)
        TresorBereinigung.ARTEN.keys.forEach { art ->
            TresorBereinigung.vaultNames(art).forEach { name -> assertTrue(alle.contains(name)) }
        }
    }

    @Test fun schemaPrefix() {
        TresorBereinigung.allVaultNames().forEach { name ->
            assertTrue(name.startsWith("broker_"))
            assertTrue(name.drop("broker_".length).contains('_'))
        }
    }
}
