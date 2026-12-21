package app.tryfolio.plattform

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// Encryption of the app lock: AES-256-GCM (encrypts and detects every change) and PBKDF2 with
// HMAC-SHA256 to turn a PIN or password into a key. Java cryptography only, without any further library.
// Counterpart on Android under the same name; there is none in the browser.
object Krypto {
    val verfuegbar: Boolean = true

    private val zufallsquelle = SecureRandom()

    fun zufall(n: Int): ByteArray = ByteArray(n).also { zufallsquelle.nextBytes(it) }

    // 32-byte key from geheimnis and salz with runden rounds of PBKDF2-HMAC-SHA256.
    fun ableiten(geheimnis: String, salz: ByteArray, runden: Int): ByteArray {
        val spec = PBEKeySpec(geheimnis.toCharArray(), salz, runden, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // AES-256-GCM: 12 bytes of random initialisation value, followed by ciphertext and checksum.
    fun verschluesseln(schluessel: ByteArray, klar: ByteArray): ByteArray {
        val iv = zufall(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(schluessel, "AES"), GCMParameterSpec(128, iv))
        return iv + c.doFinal(klar)
    }

    // Counterpart of verschluesseln; null with a wrong key or altered data.
    fun entschluesseln(schluessel: ByteArray, daten: ByteArray): ByteArray? = runCatching {
        if (daten.size < 12 + 16) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(schluessel, "AES"), GCMParameterSpec(128, daten, 0, 12))
        c.doFinal(daten, 12, daten.size - 12)
    }.getOrNull()
}
