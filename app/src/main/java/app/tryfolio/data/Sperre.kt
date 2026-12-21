package app.tryfolio.data

import app.tryfolio.plattform.Krypto
import app.tryfolio.plattform.SichereDatei
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

// App lock. The portfolio data is encrypted with a random data key (256 bit). This key is here,
// wrapped with AES-256-GCM under a key from PIN or password (PBKDF2-HMAC-SHA256, RUNDEN rounds).
// PIN or password are not stored anywhere. Without sperre.json the app is not locked.
@OptIn(ExperimentalEncodingApi::class)
class Sperre(dir: File) {

    @Serializable
    private data class Inhalt(
        @SerialName("v") val v: Int = 1, @SerialName("art") val art: String, @SerialName("salz") val salz: String, @SerialName("runden") val runden: Int, @SerialName("schluessel") val schluessel: String,
        // Failed attempts since the last success and end of the waiting time (ms).
        @SerialName("fehlversuche") val fehlversuche: Int = 0, @SerialName("wartenBis") val wartenBis: Long = 0L,
    )

    companion object {
        // Costs a fraction of a second when unlocking and makes guessing expensive.
        const val RUNDEN = 310_000
        const val PIN = "pin"
        const val PASSWORT = "passwort"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val pfad = File(dir, "sperre.json")
    private val datei = SichereDatei(pfad)
    // Second copy: without the wrapped data key the encrypted portfolios are lost. It applies if sperre.json
    // is damaged or missing.
    private val kopiePfad = File(dir, "sperre.kopie.json")
    private val kopie = SichereDatei(kopiePfad)

    @Volatile private var inhalt: Inhalt? = readFrom(pfad, datei) ?: readFrom(kopiePfad, kopie)

    private fun readFrom(pfad: File, datei: SichereDatei): Inhalt? =
        if (!pfad.exists()) null else runCatching { json.decodeFromString<Inhalt>(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()

    // A copy with an old secret must not stay lying around: if writing fails, it is deleted
    private fun writeLockCopy(i: Inhalt) {
        val bytes = json.encodeToString(Inhalt.serializer(), i).toByteArray(Charsets.UTF_8)
        runCatching { kopie.writeOut(bytes) }.onFailure { runCatching { kopiePfad.delete() } }
    }

    val aktiv: Boolean get() = inhalt != null

    // PIN or PASSWORT; null without lock.
    val art: String? get() = inhalt?.art

    // null on a wrong secret. Computes noticeably, do not call on the UI thread.
    fun openResource(geheimnis: String): ByteArray? {
        val i = inhalt ?: return null
        val kek = Krypto.deriveFrom(geheimnis, Base64.decode(i.salz), i.runden)
        val k = Krypto.decrypt(kek, Base64.decode(i.schluessel))?.takeIf { it.size == 32 }
        // Locks from earlier do not have a copy yet
        if (k != null && !kopiePfad.exists()) writeLockCopy(i)
        return k
    }

    // Set up or change: wraps the data key anew.
    fun setTo(geheimnis: String, art: String, datenschluessel: ByteArray) {
        val salz = Krypto.randomValue(16)
        val kek = Krypto.deriveFrom(geheimnis, salz, RUNDEN)
        val neu = Inhalt(1, art, Base64.encode(salz), RUNDEN, Base64.encode(Krypto.encrypt(kek, datenschluessel)))
        datei.writeOut(json.encodeToString(Inhalt.serializer(), neu).toByteArray(Charsets.UTF_8))
        inhalt = neu
        writeLockCopy(neu)
    }

    val fehlversuche: Int get() = inhalt?.fehlversuche ?: 0
    val wartenBis: Long get() = inhalt?.wartenBis ?: 0L

    // Record failed attempts and waiting time, so that they survive a restart.
    fun recordFailedAttempts(anzahl: Int, wartenBis: Long) {
        val i = inhalt ?: return
        if (i.fehlversuche == anzahl && i.wartenBis == wartenBis) return
        val neu = i.copy(fehlversuche = anzahl, wartenBis = wartenBis)
        runCatching { datei.writeOut(json.encodeToString(Inhalt.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        inhalt = neu
    }

    fun removeEntry() {
        runCatching { pfad.delete() }
        runCatching { kopiePfad.delete() }
        inhalt = null
    }
}
