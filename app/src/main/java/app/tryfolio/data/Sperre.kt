package app.tryfolio.data

import app.tryfolio.plattform.Krypto
import app.tryfolio.plattform.SichereDatei
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

// App-Sperre. Die Depotdaten sind mit einem zufaelligen Datenschluessel (256 Bit) verschluesselt. Dieser liegt
// hier mit AES-256-GCM verpackt unter einem Schluessel aus PIN oder Passwort (PBKDF2-HMAC-SHA256, RUNDEN Runden).
// PIN oder Passwort werden nirgends gespeichert. Ohne sperre.json ist die App nicht gesperrt.
@OptIn(ExperimentalEncodingApi::class)
class Sperre(dir: File) {

    @Serializable
    private data class Inhalt(
        @SerialName("v") val v: Int = 1, @SerialName("art") val art: String, @SerialName("salz") val salz: String, @SerialName("runden") val runden: Int, @SerialName("schluessel") val schluessel: String,
        // Fehlversuche seit dem letzten Erfolg und Ende der Wartezeit (ms).
        @SerialName("fehlversuche") val fehlversuche: Int = 0, @SerialName("wartenBis") val wartenBis: Long = 0L,
    )

    companion object {
        // Kostet beim Entsperren einen Bruchteil einer Sekunde und macht Raten teuer.
        const val RUNDEN = 310_000
        const val PIN = "pin"
        const val PASSWORT = "passwort"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val pfad = File(dir, "sperre.json")
    private val datei = SichereDatei(pfad)
    // Zweite Ausfertigung: Ohne den verpackten Datenschluessel sind die verschluesselten Depots verloren. Sie gilt, wenn sperre.json
    // beschaedigt ist oder fehlt.
    private val kopiePfad = File(dir, "sperre.kopie.json")
    private val kopie = SichereDatei(kopiePfad)

    @Volatile private var inhalt: Inhalt? = lesen(pfad, datei) ?: lesen(kopiePfad, kopie)

    private fun lesen(pfad: File, datei: SichereDatei): Inhalt? =
        if (!pfad.exists()) null else runCatching { json.decodeFromString<Inhalt>(datei.lesen().toString(Charsets.UTF_8)) }.getOrNull()

    // Eine Kopie mit altem Geheimnis darf nicht liegen bleiben: misslingt das Schreiben, wird sie geloescht
    private fun kopieSchreiben(i: Inhalt) {
        val bytes = json.encodeToString(Inhalt.serializer(), i).toByteArray(Charsets.UTF_8)
        runCatching { kopie.schreiben(bytes) }.onFailure { runCatching { kopiePfad.delete() } }
    }

    val aktiv: Boolean get() = inhalt != null

    // PIN oder PASSWORT; null ohne Sperre.
    val art: String? get() = inhalt?.art

    // null bei falschem Geheimnis. Rechnet merklich, nicht im UI-Thread aufrufen.
    fun oeffnen(geheimnis: String): ByteArray? {
        val i = inhalt ?: return null
        val kek = Krypto.ableiten(geheimnis, Base64.decode(i.salz), i.runden)
        val k = Krypto.entschluesseln(kek, Base64.decode(i.schluessel))?.takeIf { it.size == 32 }
        // Sperren von frueher haben noch keine Kopie
        if (k != null && !kopiePfad.exists()) kopieSchreiben(i)
        return k
    }

    // Einrichten oder aendern: verpackt den Datenschluessel neu.
    fun setzen(geheimnis: String, art: String, datenschluessel: ByteArray) {
        val salz = Krypto.zufall(16)
        val kek = Krypto.ableiten(geheimnis, salz, RUNDEN)
        val neu = Inhalt(1, art, Base64.encode(salz), RUNDEN, Base64.encode(Krypto.verschluesseln(kek, datenschluessel)))
        datei.schreiben(json.encodeToString(Inhalt.serializer(), neu).toByteArray(Charsets.UTF_8))
        inhalt = neu
        kopieSchreiben(neu)
    }

    val fehlversuche: Int get() = inhalt?.fehlversuche ?: 0
    val wartenBis: Long get() = inhalt?.wartenBis ?: 0L

    // Fehlversuche und Wartezeit festhalten, damit sie einen Neustart ueberstehen.
    fun fehlversucheMerken(anzahl: Int, wartenBis: Long) {
        val i = inhalt ?: return
        if (i.fehlversuche == anzahl && i.wartenBis == wartenBis) return
        val neu = i.copy(fehlversuche = anzahl, wartenBis = wartenBis)
        runCatching { datei.schreiben(json.encodeToString(Inhalt.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        inhalt = neu
    }

    fun entfernen() {
        runCatching { pfad.delete() }
        runCatching { kopiePfad.delete() }
        inhalt = null
    }
}
