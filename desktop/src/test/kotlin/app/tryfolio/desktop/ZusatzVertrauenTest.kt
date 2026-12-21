package app.tryfolio.desktop

import app.tryfolio.plattform.ZusatzVertrauen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

// 0.86: intermediate certificate only for hosts that do not send it (mcd.om). Network-free: the bundled certificate and the rules
// for when it is appended.
class ZusatzVertrauenTest {

    private val z = ZusatzVertrauen.parseCertificate(ZusatzVertrauen.DIGICERT_G2_TLS_2020_CA1)

    @Test fun certificateIsOfficialIntermediate() {
        assertEquals("CN=DigiCert Global G2 TLS RSA SHA256 2020 CA1,O=DigiCert Inc,C=US", z.subjectX500Principal.name)
        assertEquals("CN=DigiCert Global Root G2,OU=www.digicert.com,O=DigiCert Inc,C=US", z.issuerX500Principal.name)
        assertTrue("Zwischenzertifikat, kein Blatt", z.basicConstraints >= 0)
        val fp = MessageDigest.getInstance("SHA-256").digest(z.encoded).joinToString("") { "%02X".format(it) }
        assertEquals("C8025F9FC65FDFC95B3CA8CC7867B9A587B5277973957917463FC813D0B625A9", fp)
        z.checkValidity(java.util.Date(1_796_119_000_000L))
    }

    @Test fun sectigoIntermediateForDhaka() {
        val r36 = ZusatzVertrauen.parseCertificate(ZusatzVertrauen.SECTIGO_DV_R36)
        assertEquals("CN=Sectigo Public Server Authentication CA DV R36,O=Sectigo Limited,C=GB", r36.subjectX500Principal.name)
        assertTrue(r36.basicConstraints >= 0)
        val fp = MessageDigest.getInstance("SHA-256").digest(r36.encoded).joinToString("") { "%02X".format(it) }
        assertEquals("8C54C334B66BA4E426772AF4A3F9136C19A1AEC729FDB28C535C07A5A4EF22E0", fp)
        assertNotNull(ZusatzVertrauen.intermediateFor("old.dsebd.org"))
        assertNull(ZusatzVertrauen.intermediateFor("www.example.org"))
    }

    @Test fun globalsignIntermediateForFsma() {
        val z = ZusatzVertrauen.parseCertificate(ZusatzVertrauen.GLOBALSIGN_R46_OV_2025)
        assertEquals("CN=GlobalSign GCC R46 OV TLS CA 2025,O=GlobalSign nv-sa,C=BE", z.subjectX500Principal.name)
        assertTrue(z.basicConstraints >= 0)
        val fp = MessageDigest.getInstance("SHA-256").digest(z.encoded).joinToString("") { "%02X".format(it) }
        assertEquals("D160E2DE4E56CB10B66C1CB0ADCB79CF93C78DCD9DB30C20182202" + "62C04063F9", fp)
        assertNotNull(ZusatzVertrauen.intermediateFor("www.fsma.be"))
        assertNull(ZusatzVertrauen.intermediateFor("www.example.org"))
    }

    @Test fun onlyHostAndSubdomainsGetIt() {
        assertNotNull(ZusatzVertrauen.intermediateFor("www.mcd.om"))
        assertNotNull(ZusatzVertrauen.intermediateFor("MCD.OM"))
        assertNull(ZusatzVertrauen.intermediateFor("evilmcd.om"))
        assertNull(ZusatzVertrauen.intermediateFor("mcd.om.example.org"))
        assertNull(ZusatzVertrauen.intermediateFor("www.sec.gov"))
        assertNull(ZusatzVertrauen.intermediateFor(null))
    }

    @Test fun appendOnlyWhenIssuerMatches() {
        // A chain from the intermediate certificate itself (issuer: the root) gets nothing appended
        assertNull(ZusatzVertrauen.supplemented(arrayOf(z), "www.mcd.om"))
        assertNull(ZusatzVertrauen.supplemented(emptyArray(), "www.mcd.om"))
        // Never for another host
        assertNull(ZusatzVertrauen.supplemented(arrayOf(z), "www.example.org"))
        assertFalse(ZusatzVertrauen.ZWISCHEN.isEmpty())
    }
}
