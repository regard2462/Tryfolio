package app.tryfolio.data

import app.tryfolio.plattform.Krypto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

// Verschluesselte Huelle um den JSON-Text einer Sicherung (0.88): AES-256-GCM, Schluessel aus dem Passwort mit PBKDF2-HMAC-SHA256.
// Die Huelle ist selbst JSON und sagt, wie sie zu oeffnen ist; das Passwort steht nirgends in der Datei und nie in einem Protokoll.
// Auf iOS gibt es noch keine Verschluesselung (Krypto.verfuegbar ist dort falsch): dort wird nichts verschluesselt und eine
// verschluesselte Datei laesst sich nicht oeffnen.
object BackupHuelle {
    const val KENNUNG = "tryfolio-verschluesselt"
    const val VERSION = 1
    // Fuer neue Dateien (OWASP-Empfehlung fuer PBKDF2-HMAC-SHA256); aeltere Dateien tragen ihre Rundenzahl und bleiben lesbar
    const val RUNDEN = 600_000

    // Grenzen fuer Dateien von aussen: ein manipulierter Wert darf das Oeffnen nicht minutenlang rechnen lassen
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
        // Chiffrat mit Pruefsumme (GCM-Tag), Base64
        @SerialName("chiffrat") val chiffrat: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val b64 = Base64.Default

    sealed class Ergebnis {
        data class Klartext(val text: String) : Ergebnis()
        // Falsches Passwort oder veraenderte Datei (GCM unterscheidet beides nicht)
        data object FalschesPasswort : Ergebnis()
        // Aufbau der Huelle unlesbar oder eine neuere Fassung der Huelle
        data object Beschaedigt : Ergebnis()
        // Auf dieser Plattform gibt es keine Verschluesselung
        data object NichtVerfuegbar : Ergebnis()
    }

    val verfuegbar: Boolean get() = Krypto.verfuegbar

    // Leichter Test vor dem Parsen: sieht der Text wie eine Huelle aus (JSON mit Kennung)?
    fun istVerschluesselt(text: String): Boolean {
        val t = text.trimStart(Char(0xFEFF)).trimStart()
        if (!t.startsWith("{") || !t.contains(KENNUNG)) return false
        return lesen(t) != null
    }

    private fun lesen(text: String): Umschlag? =
        runCatching { json.decodeFromString(Umschlag.serializer(), text.trimStart(Char(0xFEFF))) }.getOrNull()?.takeIf { it.huelle == KENNUNG }

    // Schluessel der letzten Ableitung, nur fuer den Abgleich (festes Salz je Lauf): das Schreiben rechnet PBKDF2 nur einmal je Start.
    // Das Passwort selbst bleibt nie im Speicher; zum Wiedererkennen dient eine schnelle Ableitung mit einem Salz dieses Laufs.
    private class Abgeleitet(val erkennung: ByteArray, val salz: List<Byte>, val runden: Int, val schluessel: ByteArray)
    @Volatile private var zuletzt: Abgeleitet? = null
    private val erkennungsSalz: ByteArray by lazy { Krypto.zufall(SALZ_BYTES) }
    private const val ERKENNUNG_RUNDEN = 1_000

    private fun erkennung(passwort: String): ByteArray = Krypto.ableiten(passwort, erkennungsSalz, ERKENNUNG_RUNDEN)

    // Schluessel vergessen (Abgleich beendet oder Passwort geaendert)
    fun vergessen() { zuletzt = null }

    private fun schluessel(passwort: String, salz: ByteArray, runden: Int, merken: Boolean): ByteArray {
        val z = zuletzt
        if (z != null && z.runden == runden && z.salz == salz.toList() && z.erkennung.contentEquals(erkennung(passwort))) return z.schluessel
        val k = Krypto.ableiten(passwort, salz, runden)
        if (merken) zuletzt = Abgeleitet(erkennung(passwort), salz.toList(), runden, k)
        return k
    }

    // Salz, das ein Lauf der App wiederverwendet (neuer Nonce je Datei bleibt zufaellig); so rechnet das Schreiben im Abgleich nur
    // einmal je Start PBKDF2
    private val sitzungsSalz: ByteArray by lazy { Krypto.zufall(SALZ_BYTES) }

    // Verschluesselt klartext mit passwort. null, wenn die Plattform nicht verschluesseln kann. festesSalz: das Salz des Laufs
    // verwenden (Abgleich), sonst ein neues je Datei.
    fun verschluesseln(klartext: String, passwort: String, runden: Int = RUNDEN, festesSalz: Boolean = false): String? {
        if (!Krypto.verfuegbar) return null
        val salz = if (festesSalz) sitzungsSalz else Krypto.zufall(SALZ_BYTES)
        val roh = Krypto.verschluesseln(schluessel(passwort, salz, runden, merken = festesSalz), klartext.encodeToByteArray())
        val u = Umschlag(
            runden = runden,
            salz = b64.encode(salz),
            nonce = b64.encode(roh.copyOfRange(0, NONCE_BYTES)),
            chiffrat = b64.encode(roh.copyOfRange(NONCE_BYTES, roh.size)),
        )
        return json.encodeToString(Umschlag.serializer(), u)
    }

    fun oeffnen(text: String, passwort: String): Ergebnis {
        val u = lesen(text) ?: return Ergebnis.Beschaedigt
        if (u.version > VERSION || u.kdf != "PBKDF2-HMAC-SHA256" || u.verfahren != "AES-256-GCM") return Ergebnis.Beschaedigt
        if (u.runden !in RUNDEN_MIN..RUNDEN_MAX) return Ergebnis.Beschaedigt
        if (!Krypto.verfuegbar) return Ergebnis.NichtVerfuegbar
        val salz = runCatching { b64.decode(u.salz) }.getOrNull()?.takeIf { it.size in 8..64 } ?: return Ergebnis.Beschaedigt
        val nonce = runCatching { b64.decode(u.nonce) }.getOrNull()?.takeIf { it.size == NONCE_BYTES } ?: return Ergebnis.Beschaedigt
        val chiffrat = runCatching { b64.decode(u.chiffrat) }.getOrNull()?.takeIf { it.size >= 16 } ?: return Ergebnis.Beschaedigt
        val klar = Krypto.entschluesseln(schluessel(passwort, salz, u.runden, merken = false), nonce + chiffrat) ?: return Ergebnis.FalschesPasswort
        return Ergebnis.Klartext(klar.decodeToString())
    }
}
