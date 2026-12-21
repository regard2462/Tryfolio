package app.tryfolio.plattform

import app.tryfolio.data.TresorLesen
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Vault: entry name as AAD, old entries without AAD, key protection with takeover of the plaintext file.
class TresorDesktopTest {
    // Reversible substitute for DPAPI
    private class Umkehr : Tresor.Schluesselschutz {
        var kaputt = false
        override fun protect(klar: ByteArray): ByteArray {
            check(!kaputt) { "kaputt" }
            return klar.map { (it.toInt() xor 0x5a).toByte() }.toByteArray() + byteArrayOf(1)
        }
        override fun openResource(geschuetzt: ByteArray): ByteArray =
            geschuetzt.copyOf(geschuetzt.size - 1).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    }

    private val vorher = Tresor.schluesselSchutz
    private lateinit var dir: File
    private val tresor get() = File(dir, "tresor")

    @Before fun an() {
        dir = Files.createTempDirectory("tresor-test").toFile()
        Plattform.init(dir)
        Tresor.resetState(null)
    }

    @After fun ab() {
        Tresor.resetState(vorher)
        dir.deleteRecursively()
    }

    private fun valueFor(name: String) = (Tresor.readFrom(name) as? TresorLesen.Wert)?.text

    // File in the structure of version 0.75: no AAD
    private fun legacyFile(name: String, schluessel: ByteArray, wert: String) {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(schluessel, "AES"), GCMParameterSpec(128, iv))
        File(tresor, "$name.bin").writeBytes(iv + c.doFinal(wert.toByteArray()))
    }

    @Test fun writeAndReadBack() {
        Tresor.writeOut("schluessel_a", "geheim")
        assertEquals("geheim", valueFor("schluessel_a"))
        Tresor.writeOut("schluessel_a", null)
        assertEquals(TresorLesen.Leer, Tresor.readFrom("schluessel_a"))
    }

    @Test fun entryIsBoundToItsName() {
        Tresor.writeOut("schluessel_a", "geheim")
        Tresor.writeOut("schluessel_b", "anders")
        File(tresor, "schluessel_a.bin").copyTo(File(tresor, "schluessel_b.bin"), overwrite = true)
        assertEquals(TresorLesen.Fehler, Tresor.readFrom("schluessel_b"))
        assertEquals("geheim", valueFor("schluessel_a"))
    }

    @Test fun oldEntryWithoutAadReadAndRewritten() {
        Tresor.writeOut("schluessel_a", "x")
        val schluessel = File(tresor, "schluessel").readBytes()
        legacyFile("schluessel_alt", schluessel, "alt-wert")
        val vorherBytes = File(tresor, "schluessel_alt.bin").readBytes()
        assertEquals("alt-wert", valueFor("schluessel_alt"))
        val danach = File(tresor, "schluessel_alt.bin").readBytes()
        assertFalse(vorherBytes.contentEquals(danach))
        // Now with AAD: no longer readable under another name, still readable under its own
        assertFalse(Tresor.decrypt(SecretKeySpec(schluessel, "AES"), "schluessel_alt", danach).second)
        assertEquals("alt-wert", valueFor("schluessel_alt"))
        assertEquals("x", valueFor("schluessel_a"))
    }

    @Test fun newEntryCarriesAad() {
        Tresor.writeOut("schluessel_a", "geheim")
        val k = SecretKeySpec(File(tresor, "schluessel").readBytes(), "AES")
        val b = File(tresor, "schluessel_a.bin").readBytes()
        val (w, ohne) = Tresor.decrypt(k, "schluessel_a", b)
        assertEquals("geheim", w); assertFalse(ohne)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, b.copyOfRange(0, 12)))
        assertTrue(runCatching { c.doFinal(b.copyOfRange(12, b.size)) }.isFailure)
    }

    @Test fun plainTextKeyMigratedProtectedAndDeleted() {
        Tresor.writeOut("schluessel_a", "geheim")
        val klar = File(tresor, "schluessel").readBytes()
        assertEquals(32, klar.size)
        // Restart with protection
        Tresor.resetState(Umkehr())
        assertEquals("geheim", valueFor("schluessel_a"))
        assertFalse(File(tresor, "schluessel").exists())
        assertTrue(File(tresor, "schluessel.dpapi").exists())
        assertFalse(File(tresor, "schluessel.dpapi").readBytes().copyOf(32).contentEquals(klar))
        // Restart once more: the key comes from the protected file
        Tresor.resetState(Umkehr())
        assertEquals("geheim", valueFor("schluessel_a"))
        Tresor.writeOut("schluessel_b", "zwei")
        assertEquals("zwei", valueFor("schluessel_b"))
    }

    @Test fun plainTextFileStaysIfProtectionFails() {
        Tresor.writeOut("schluessel_a", "geheim")
        Tresor.resetState(Umkehr().apply { kaputt = true })
        assertEquals("geheim", valueFor("schluessel_a"))
        assertTrue(File(tresor, "schluessel").exists())
        assertFalse(File(tresor, "schluessel.dpapi").exists())
    }

    @Test fun newKeyWithProtectionStoredOnlyProtected() {
        Tresor.resetState(Umkehr())
        Tresor.writeOut("schluessel_a", "geheim")
        assertFalse(File(tresor, "schluessel").exists())
        assertTrue(File(tresor, "schluessel.dpapi").exists())
        Tresor.resetState(Umkehr())
        assertEquals("geheim", valueFor("schluessel_a"))
    }

    @Test fun realDpapiOnWindows() {
        assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        Tresor.resetState(vorher)
        Tresor.writeOut("schluessel_a", "geheim")
        assertFalse(File(tresor, "schluessel").exists())
        val datei = File(tresor, "schluessel.dpapi").readBytes()
        assertTrue(datei.size > 32)
        Tresor.resetState(vorher)
        assertEquals("geheim", valueFor("schluessel_a"))
        assertArrayEquals(datei, File(tresor, "schluessel.dpapi").readBytes())
    }
}
