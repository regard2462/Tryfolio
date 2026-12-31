package app.tryfolio.plattform

import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Layout of a vault file: length of the initial value (1 byte), initial value, ciphertext with authentication tag. The entry name is
// bound to the ciphertext as additionally authenticated data (AAD), so a file cannot be imported under another
// name. Older files without AAD stay readable and are rewritten when read.
internal object TresorFormat {
    class Gelesen(val wert: String, val ohneAad: Boolean)

    fun encrypt(schluessel: SecretKey, name: String, wert: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, schluessel)
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        val iv = c.iv
        return byteArrayOf(iv.size.toByte()) + iv + c.doFinal(wert.toByteArray(Charsets.UTF_8))
    }

    fun decrypt(schluessel: SecretKey, name: String, b: ByteArray): Gelesen {
        val n = b[0].toInt()
        val spec = GCMParameterSpec(128, b.copyOfRange(1, 1 + n))
        val chiffrat = b.copyOfRange(1 + n, b.size)
        fun attemptParse(aad: ByteArray?): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, schluessel, spec)
            if (aad != null) c.updateAAD(aad)
            return c.doFinal(chiffrat).toString(Charsets.UTF_8)
        }
        return try {
            Gelesen(attemptParse(name.toByteArray(Charsets.UTF_8)), false)
        } catch (e: AEADBadTagException) {
            Gelesen(attemptParse(null), true)
        }
    }
}
