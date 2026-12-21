package app.tryfolio.data

import app.tryfolio.plattform.Krypto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

// Encrypted wrapper around the JSON text of a backup (0.88): AES-256-GCM, key from the password with PBKDF2-HMAC-SHA256.
// The wrapper is itself JSON and says how to open it; the password is nowhere in the file and never in a log.
// On iOS there is no encryption yet (Krypto.verfuegbar is false there): nothing is encrypted there and an
// encrypted file cannot be opened.
object BackupHuelle {
    const val KENNUNG = "tryfolio-verschluesselt"
    const val VERSION = 1
    // For new files (OWASP recommendation for PBKDF2-HMAC-SHA256); older files carry their round count and stay readable
    const val RUNDEN = 600_000

    // Limits for files from outside: a manipulated value must not make opening compute for minutes
    private const val RUNDEN_MIN = 10_000
    private const val RUNDEN_MAX = 2_000_000
    private const val SALZ_BYTES = 16
    private const val NONCE_BYTES = 12

    @Serializable
    data class Umschlag(
        @SerialName("app") val app: String = "tryfolio",
        @SerialName("huelle") val huelle: String = KENNUNG,
        @SerialName("version") val version: Int = VERSION,
        @SerialName("kdf") val kdf: String = "PBKDF2-HMAC-SHA256",
        @SerialName("runden") val runden: Int = RUNDEN,
        @SerialName("salz") val salz: String = "",
        @SerialName("verfahren") val verfahren: String = "AES-256-GCM",
        @SerialName("nonce") val nonce: String = "",
        // Ciphertext with checksum (GCM tag), Base64
        @SerialName("chiffrat") val chiffrat: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val b64 = Base64.Default

    sealed class Ergebnis {
        data class Klartext(val text: String) : Ergebnis()
        // Wrong password or altered file (GCM does not distinguish the two)
        data object FalschesPasswort : Ergebnis()
        // Structure of the wrapper unreadable or a newer version of the wrapper
        data object Beschaedigt : Ergebnis()
        // There is no encryption on this platform
        data object NichtVerfuegbar : Ergebnis()
    }

    val verfuegbar: Boolean get() = Krypto.verfuegbar

    // Light test before parsing: does the text look like a wrapper (JSON with identifier)?
    fun isEncryptedText(text: String): Boolean {
        val t = text.trimStart(Char(0xFEFF)).trimStart()
        if (!t.startsWith("{") || !t.contains(KENNUNG)) return false
        return readFrom(t) != null
    }

    private fun readFrom(text: String): Umschlag? =
        runCatching { json.decodeFromString(Umschlag.serializer(), text.trimStart(Char(0xFEFF))) }.getOrNull()?.takeIf { it.huelle == KENNUNG }

    // Key of the last derivation, only for sync (fixed salt per run): writing computes PBKDF2 only once per start.
    // The password itself never stays in memory; for recognizing it a fast derivation with a salt of this run is used.
    private class Abgeleitet(val erkennung: ByteArray, val salz: List<Byte>, val runden: Int, val schluessel: ByteArray)
    @Volatile private var zuletzt: Abgeleitet? = null
    private val erkennungsSalz: ByteArray by lazy { Krypto.randomValue(SALZ_BYTES) }
    private const val ERKENNUNG_RUNDEN = 1_000

    private fun passwordFingerprint(passwort: String): ByteArray = Krypto.deriveFrom(passwort, erkennungsSalz, ERKENNUNG_RUNDEN)

    // Forget the key (sync ended or password changed)
    fun forgetAll() { zuletzt = null }

    private fun keyOf(passwort: String, salz: ByteArray, runden: Int, merken: Boolean): ByteArray {
        val z = zuletzt
        if (z != null && z.runden == runden && z.salz == salz.toList() && z.erkennung.contentEquals(passwordFingerprint(passwort))) return z.schluessel
        val k = Krypto.deriveFrom(passwort, salz, runden)
        if (merken) zuletzt = Abgeleitet(passwordFingerprint(passwort), salz.toList(), runden, k)
        return k
    }

    // Salt that one run of the app reuses (the new nonce per file stays random); this way writing in sync computes PBKDF2
    // only once per start
    private val sitzungsSalz: ByteArray by lazy { Krypto.randomValue(SALZ_BYTES) }

    // Encrypts klartext with passwort. null if the platform cannot encrypt. festesSalz: use the salt of the run
    // (sync), otherwise a new one per file.
    fun encrypt(klartext: String, passwort: String, runden: Int = RUNDEN, festesSalz: Boolean = false): String? {
        if (!Krypto.verfuegbar) return null
        val salz = if (festesSalz) sitzungsSalz else Krypto.randomValue(SALZ_BYTES)
        val roh = Krypto.encrypt(keyOf(passwort, salz, runden, merken = festesSalz), klartext.encodeToByteArray())
        val u = Umschlag(
            runden = runden,
            salz = b64.encode(salz),
            nonce = b64.encode(roh.copyOfRange(0, NONCE_BYTES)),
            chiffrat = b64.encode(roh.copyOfRange(NONCE_BYTES, roh.size)),
        )
        return json.encodeToString(Umschlag.serializer(), u)
    }

    fun openResource(text: String, passwort: String): Ergebnis {
        val u = readFrom(text) ?: return Ergebnis.Beschaedigt
        if (u.version > VERSION || u.kdf != "PBKDF2-HMAC-SHA256" || u.verfahren != "AES-256-GCM") return Ergebnis.Beschaedigt
        if (u.runden !in RUNDEN_MIN..RUNDEN_MAX) return Ergebnis.Beschaedigt
        if (!Krypto.verfuegbar) return Ergebnis.NichtVerfuegbar
        val salz = runCatching { b64.decode(u.salz) }.getOrNull()?.takeIf { it.size in 8..64 } ?: return Ergebnis.Beschaedigt
        val nonce = runCatching { b64.decode(u.nonce) }.getOrNull()?.takeIf { it.size == NONCE_BYTES } ?: return Ergebnis.Beschaedigt
        val chiffrat = runCatching { b64.decode(u.chiffrat) }.getOrNull()?.takeIf { it.size >= 16 } ?: return Ergebnis.Beschaedigt
        val klar = Krypto.decrypt(keyOf(passwort, salz, u.runden, merken = false), nonce + chiffrat) ?: return Ergebnis.FalschesPasswort
        return Ergebnis.Klartext(klar.decodeToString())
    }
}
