package app.tryfolio.engine

import app.tryfolio.data.Backup
import app.tryfolio.data.BackupHuelle
import app.tryfolio.data.TresorLesen
import app.tryfolio.data.TresorSpeicher
import app.tryfolio.plattform.Krypto
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// Abgleich zwischen Geraeten ueber einen Ordner, den die Person waehlt (Syncthing, Nextcloud, iCloud Drive ...), ohne eigenen Server
// und ohne Netzcode der App (0.88). Jedes Geraet schreibt eine verschluesselte Datei tryfolio-sync-<kennung>.tfsync und liest die Dateien
// der anderen. Das Passwort liegt im Tresor, nie im Klartext in einer Datei.

// Zugriff auf den gewaehlten Ordner (Android: Dokumentbaum, Desktop: Verzeichnis). Fehler werden als Ausnahme gemeldet.
interface AbgleichOrdner {
    class Datei(val name: String, val geaendert: Long)

    fun dateien(): List<Datei>

    // null, wenn die Datei fehlt
    fun lesen(name: String): ByteArray?

    // Ersetzt die Datei in einem Schritt, soweit der Ordner das erlaubt; eine halbe Datei bleibt nicht liegen
    fun schreiben(name: String, bytes: ByteArray)
}

// Ordner im Dateisystem (Desktop und Tests). Geschrieben wird ueber SichereDatei: erst eine Nachbardatei, dann umbenannt.
class DateiOrdner(private val ordner: File) : AbgleichOrdner {
    override fun dateien(): List<AbgleichOrdner.Datei> {
        val liste = ordner.listFiles() ?: throw java.io.IOException("folder not readable")
        return liste.filter { it.isFile }.map { AbgleichOrdner.Datei(it.name, it.lastModified()) }
    }

    override fun lesen(name: String): ByteArray? {
        val f = File(ordner, name)
        return if (f.exists()) f.readBytes() else null
    }

    override fun schreiben(name: String, bytes: ByteArray) {
        ordner.mkdirs()
        SichereDatei(File(ordner, name)).schreiben(bytes)
    }
}

// Was der Abgleich vom Geraet braucht: den eigenen Stand zum Schreiben und das Einarbeiten eines fremden Stands.
interface AbgleichGeraet {
    // Das Depot ist verschluesselt gesperrt: nichts lesen, nichts schreiben
    val gesperrt: Boolean

    // Eigener Stand mit Kennung und Name des Geraets
    suspend fun stand(geraetId: String, geraetName: String): Backup.Payload

    // Stand eines anderen Geraets einarbeiten. einstellungen: auch dessen Einstellungen uebernehmen (sie haben sich dort geaendert);
    // erstmals: erste Datei dieses Geraets (eigene Einstellungen nur ersetzen, wenn hier noch nichts eingerichtet ist).
    suspend fun einarbeiten(fremd: Backup.Payload, einstellungen: Boolean, erstmals: Boolean): Einarbeitung

    // Kennzahl der Einstellungen eines Stands (aendert sich, wenn dort etwas an den Einstellungen geaendert wurde)
    fun einstellungsKennzahl(p: Backup.Payload): Int
}

// geaendert: Zahl der Depots, in denen sich etwas geaendert hat; konflikte: Namen der Depots ohne gemeinsame Buchung
data class Einarbeitung(val geaendert: Int, val konflikte: List<String>)

data class AbgleichFehler(val art: Art, val detail: String = "") {
    enum class Art { PASSWORT, ORDNER, KONFLIKT, GESPERRT, TRESOR, UNVOLLSTAENDIG, FEHLER }
}

data class AbgleichStand(
    val eingerichtet: Boolean = false,
    val anzeige: String = "",
    val geraetName: String = "",
    val letzter: Long = 0L,
    val letztesGeraet: String = "",
    val andere: Int = 0,
    val fehler: AbgleichFehler? = null,
    val laeuft: Boolean = false,
)

class AbgleichLauf(
    private val geraet: AbgleichGeraet,
    private val konfigDatei: SichereDatei,
    private val tresor: TresorSpeicher,
    private val ordnerOeffnen: (verweis: String) -> AbgleichOrdner?,
    private val jetzt: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        const val VORSILBE = "tryfolio-sync-"
        const val ENDUNG = ".tfsync"
        const val TRESOR_NAME = "abgleich_passwort"
        const val PASSWORT_MIN = 8
        private const val MAX_BYTES = 256L * 1024 * 1024

        fun dateiname(geraetId: String) = VORSILBE + geraetId + ENDUNG

        // Kennung aus einem Dateinamen; null, wenn der Name nicht zum Abgleich gehoert
        fun geraetIdVon(name: String): String? {
            if (!name.startsWith(VORSILBE) || !name.endsWith(ENDUNG)) return null
            val id = name.substring(VORSILBE.length, name.length - ENDUNG.length)
            return id.takeIf { it.length in 4..32 && it.all { c -> c in 'a'..'z' || c in '0'..'9' } }
        }

        fun neueKennung(): String = Krypto.zufall(5).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    @Serializable
    private data class Gesehen(@SerialName("exportedAt") val exportedAt: Long = 0L, @SerialName("einstellungen") val einstellungen: Int = 0)

    @Serializable
    private data class Konfig(
        @SerialName("verweis") val verweis: String = "",
        @SerialName("anzeige") val anzeige: String = "",
        @SerialName("geraetId") val geraetId: String = "",
        @SerialName("geraetName") val geraetName: String = "",
        @SerialName("letzter") val letzter: Long = 0L,
        @SerialName("letztesGeraet") val letztesGeraet: String = "",
        @SerialName("andere") val andere: Int = 0,
        @SerialName("gesehen") val gesehen: Map<String, Gesehen> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sperre = Mutex()
    private var konfig: Konfig = lesenKonfig()
    // Inhalt der zuletzt geschriebenen Datei (ohne Zeitstempel), damit ein unveraenderter Stand keine neue Datei erzeugt
    private var geschrieben: Int? = null

    private val _stand = MutableStateFlow(zeigen(null, false))
    val stand: StateFlow<AbgleichStand> = _stand.asStateFlow()

    val eingerichtet: Boolean get() = konfig.verweis.isNotBlank()

    private fun lesenKonfig(): Konfig =
        runCatching { json.decodeFromString(Konfig.serializer(), konfigDatei.lesen().decodeToString()) }.getOrDefault(Konfig())

    private fun speichernKonfig() {
        runCatching { konfigDatei.schreiben(json.encodeToString(Konfig.serializer(), konfig).encodeToByteArray()) }
    }

    private fun zeigen(fehler: AbgleichFehler?, laeuft: Boolean) = AbgleichStand(
        eingerichtet = konfig.verweis.isNotBlank(), anzeige = konfig.anzeige, geraetName = konfig.geraetName,
        letzter = konfig.letzter, letztesGeraet = konfig.letztesGeraet, andere = konfig.andere, fehler = fehler, laeuft = laeuft,
    )

    private fun melden(fehler: AbgleichFehler?, laeuft: Boolean = false) { _stand.value = zeigen(fehler, laeuft) }

    // Ordner und Passwort festlegen und gleich abgleichen. false, wenn das Passwort nicht in den Tresor kam.
    suspend fun einrichten(verweis: String, anzeige: String, passwort: String, geraetName: String): Boolean = sperre.withLock {
        if (passwort.length < PASSWORT_MIN || verweis.isBlank()) return@withLock false
        val altesPasswort = runCatching { tresor.lesen(TRESOR_NAME) }.getOrNull()
        val ok = runCatching { tresor.schreiben(TRESOR_NAME, passwort) }.isSuccess &&
            runCatching { tresor.lesen(TRESOR_NAME) }.getOrNull() == TresorLesen.Wert(passwort)
        if (!ok) { melden(AbgleichFehler(AbgleichFehler.Art.TRESOR)); return@withLock false }
        BackupHuelle.vergessen()
        konfig = konfig.copy(
            verweis = verweis, anzeige = anzeige, geraetName = geraetName.trim().take(40),
            geraetId = konfig.geraetId.ifBlank { neueKennung() },
            // Ein anderer Ordner oder ein neues Passwort beginnt von vorn: alle Dateien werden neu gelesen
            gesehen = if (verweis == konfig.verweis && altesPasswort == TresorLesen.Wert(passwort)) konfig.gesehen else emptyMap(),
        )
        geschrieben = null
        speichernKonfig()
        melden(null)
        true
    }

    // Abgleich beenden: Passwort und Einstellung weg. Die Dateien im Ordner bleiben, sie gehoeren der Person.
    suspend fun beenden() = sperre.withLock {
        runCatching { tresor.schreiben(TRESOR_NAME, null) }
        BackupHuelle.vergessen()
        konfig = Konfig(geraetId = konfig.geraetId)
        geschrieben = null
        speichernKonfig()
        melden(null)
    }

    // Namen und Kennung des eigenen Geraets (fuer die Anzeige)
    val geraetKennung: String get() = konfig.geraetId

    // Dateien der anderen Geraete lesen und einarbeiten, danach den eigenen Stand schreiben.
    suspend fun abgleichen() = laufen(lesen = true, schreiben = true)

    // Nur den eigenen Stand schreiben (nach einer Aenderung, beim Verlassen der App).
    suspend fun schreiben() = laufen(lesen = false, schreiben = true)

    private suspend fun laufen(lesen: Boolean, schreiben: Boolean) {
        if (!eingerichtet) return
        sperre.withLock {
            if (!eingerichtet) return@withLock
            if (geraet.gesperrt) { melden(AbgleichFehler(AbgleichFehler.Art.GESPERRT)); return@withLock }
            // Beim reinen Schreiben bleibt eine Meldung vom Lesen stehen (falsches Passwort, Konflikt), bis ein Lesen sie loest
            val vorher = _stand.value.fehler?.takeIf { !lesen }
            melden(vorher, laeuft = true)
            val fehler = try {
                withContext(Dispatchers.IO) { ablauf(lesen, schreiben) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                melden(vorher)
                throw e
            } catch (e: Exception) {
                AbgleichFehler(AbgleichFehler.Art.FEHLER)
            }
            melden(fehler ?: vorher)
        }
    }

    private suspend fun ablauf(lesen: Boolean, schreiben: Boolean): AbgleichFehler? {
        val passwort = when (val t = runCatching { tresor.lesen(TRESOR_NAME) }.getOrDefault(TresorLesen.Fehler)) {
            is TresorLesen.Wert -> t.text
            else -> return AbgleichFehler(AbgleichFehler.Art.TRESOR)
        }
        val ordner = ordnerOeffnen(konfig.verweis) ?: return AbgleichFehler(AbgleichFehler.Art.ORDNER)
        val eigene = konfig.geraetId
        var fehler: AbgleichFehler? = null
        if (lesen) {
            val dateien = try { ordner.dateien() } catch (e: Exception) { return AbgleichFehler(AbgleichFehler.Art.ORDNER) }
            val fremde = dateien.mapNotNull { d -> geraetIdVon(d.name)?.takeIf { it != eigene }?.let { it to d } }
            var unvollstaendig = 0
            for ((id, d) in fremde) {
                val bekannt = konfig.gesehen[id]
                val bytes = runCatching { ordner.lesen(d.name) }.getOrNull()
                if (bytes == null || bytes.size > MAX_BYTES) { unvollstaendig++; continue }
                val text = bytes.decodeToString()
                val klar = when (val e = BackupHuelle.oeffnen(text, passwort)) {
                    is BackupHuelle.Ergebnis.Klartext -> e.text
                    // Falsches Passwort: diese Datei bleibt ungelesen und die Meldung steht; die anderen Dateien werden weiter gelesen
                    BackupHuelle.Ergebnis.FalschesPasswort -> { fehler = AbgleichFehler(AbgleichFehler.Art.PASSWORT, id); continue }
                    // Eine Datei, die noch synchronisiert wird, ist unvollstaendig: spaeter wieder
                    else -> { unvollstaendig++; continue }
                }
                val p = (Backup.parse(klar) as? Backup.Outcome.Ok)?.payload ?: run { unvollstaendig++; null } ?: continue
                if (bekannt != null && p.exportedAt <= bekannt.exportedAt) continue
                val kennzahl = geraet.einstellungsKennzahl(p)
                val erg = geraet.einarbeiten(p, einstellungen = bekannt == null || bekannt.einstellungen != kennzahl, erstmals = bekannt == null)
                val name = p.geraetName.ifBlank { id }
                if (erg.konflikte.isNotEmpty()) {
                    // Nicht als gesehen merken: die Meldung bleibt, bis der Konflikt behoben ist
                    fehler = AbgleichFehler(AbgleichFehler.Art.KONFLIKT, erg.konflikte.joinToString(", ") + " (" + name + ")")
                } else {
                    konfig = konfig.copy(gesehen = konfig.gesehen + (id to Gesehen(p.exportedAt, kennzahl)))
                }
                if (erg.geaendert > 0 || konfig.letztesGeraet.isBlank()) konfig = konfig.copy(letzter = jetzt(), letztesGeraet = name)
            }
            if (fehler == null && unvollstaendig > 0) fehler = AbgleichFehler(AbgleichFehler.Art.UNVOLLSTAENDIG, unvollstaendig.toString())
            konfig = konfig.copy(andere = fremde.size)
            if (fehler?.art != AbgleichFehler.Art.PASSWORT) konfig = konfig.copy(letzter = jetzt())
            speichernKonfig()
        }
        if (schreiben) {
            val name = dateiname(eigene)
            val p = geraet.stand(eigene, konfig.geraetName)
            // Zeitstempel nicht mitgezaehlt: nur ein geaenderter Inhalt wird geschrieben
            val inhalt = Backup.hashOhneZeit(p)
            val fehlt = runCatching { ordner.dateien().none { it.name == name } }.getOrDefault(true)
            if (geschrieben != inhalt || fehlt) {
                val text = Backup.alsText(p)
                val verpackt = BackupHuelle.verschluesseln(text, passwort, festesSalz = true)
                    ?: return AbgleichFehler(AbgleichFehler.Art.FEHLER)
                try { ordner.schreiben(name, verpackt.encodeToByteArray()) } catch (e: Exception) { return AbgleichFehler(AbgleichFehler.Art.ORDNER) }
                geschrieben = inhalt
            }
        }
        return fehler
    }
}
