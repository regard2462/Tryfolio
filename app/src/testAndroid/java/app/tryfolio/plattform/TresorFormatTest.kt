package app.tryfolio.plattform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Structure of the vault file on Android: entry name as AAD, old files without AAD remain readable.
class TresorFormatTest {
    private val k = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    private fun oldOne(wert: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k)
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(wert.toByteArray())
    }

    @Test fun roundTripWithAad() {
        val b = TresorFormat.encrypt(k, "schluessel_a", "geheim")
        val g = TresorFormat.decrypt(k, "schluessel_a", b)
        assertEquals("geheim", g.wert)
        assertFalse(g.ohneAad)
    }

    @Test fun otherNameIsRejected() {
        val b = TresorFormat.encrypt(k, "schluessel_a", "geheim")
        assertTrue(runCatching { TresorFormat.decrypt(k, "schluessel_b", b) }.exceptionOrNull() is AEADBadTagException)
    }

    @Test fun oldFileWithoutAadIsReadAndReported() {
        val g = TresorFormat.decrypt(k, "schluessel_a", oldOne("alt-wert"))
        assertEquals("alt-wert", g.wert)
        assertTrue(g.ohneAad)
        // Rewritten, it is bound
        val neu = TresorFormat.encrypt(k, "schluessel_a", g.wert)
        assertFalse(TresorFormat.decrypt(k, "schluessel_a", neu).ohneAad)
        assertTrue(runCatching { TresorFormat.decrypt(k, "schluessel_b", neu) }.isFailure)
    }

    @Test fun tamperedDataFails() {
        val b = TresorFormat.encrypt(k, "schluessel_a", "geheim")
        b[b.size - 1] = (b[b.size - 1].toInt() xor 1).toByte()
        assertTrue(runCatching { TresorFormat.decrypt(k, "schluessel_a", b) }.isFailure)
    }
}
