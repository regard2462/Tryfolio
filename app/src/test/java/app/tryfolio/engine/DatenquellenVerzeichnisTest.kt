package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Directory per data source: license, links and fallback are central in Quellenbuendel.ARTEN.
class DatenquellenVerzeichnisTest {

    @Test
    fun linksAreHttpsWithoutDuplicates() {
        for (a in Quellenbuendel.ARTEN) {
            assertTrue(a.id, a.bedingungen.all { it.startsWith("https://") })
            assertEquals(a.id, a.bedingungen.size, a.bedingungen.distinct().size)
        }
    }

    @Test
    fun everyLicenseAndOutageHasTextInBothLanguages() {
        for (a in Quellenbuendel.ARTEN) {
            for (s in listOf(De, En)) {
                assertTrue(a.id, s.dqLicense(a.lizenz).isNotBlank())
                assertTrue(a.id, s.dqOutage(a.ersatz, a.ersatzSchluessel).isNotBlank())
                assertFalse(a.id, s.dqOutage(a.ersatz, a.ersatzSchluessel).contains("—"))
            }
        }
    }

    @Test
    fun etfProvidersAreRegistered() {
        for ((id, host) in listOf("ishares" to "ishares.com", "spdr" to "ssga.com", "invesco" to "invesco.com", "amundi" to "amundietf.de")) {
            val a = Quellenbuendel.ARTEN.first { it.id == id }
            assertTrue(id, host in a.hosts)
            assertEquals(id, Quellenbuendel.Lizenz.ANBIETER, a.lizenz)
            assertEquals(id, 1, a.bedingungen.size)
            for (s in listOf(De, En)) assertTrue(id, s.dqName(id) != id)
        }
    }

    @Test
    fun fallbackKeyOnlyWithFallback() {
        for (a in Quellenbuendel.ARTEN) assertTrue(a.id, !a.ersatzSchluessel || a.ersatz.isNotEmpty())
    }
}
