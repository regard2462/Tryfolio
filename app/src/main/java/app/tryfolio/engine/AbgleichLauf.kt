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

// Sync between devices via a folder chosen by the person (Syncthing, Nextcloud, iCloud Drive ...), without an own server
// and without network code in the app (0.88). Every device writes an encrypted file tryfolio-sync-<kennung>.tfsync and reads the files
// of the others. The password is kept in the vault, never in plain text in a file.

// Access to the chosen folder (Android: document tree, desktop: directory). Errors are reported as an exception.
interface AbgleichOrdner {
    class Datei(val name: String, val geaendert: Long)

    fun listedFiles(): List<Datei>

    // null if the file is missing
    fun readFrom(name: String): ByteArray?

    // Replaces the file in one step, as far as the folder allows; no half file is left behind
    fun writeOut(name: String, bytes: ByteArray)
}

// Folder in the file system (desktop and tests). Writing goes through SichereDatei: first a neighboring file, then renamed.
class DateiOrdner(private val ordner: File) : AbgleichOrdner {
    override fun listedFiles(): List<AbgleichOrdner.Datei> {
        val liste = ordner.listFiles() ?: throw java.io.IOException("folder not readable")
        return liste.filter { it.isFile }.map { AbgleichOrdner.Datei(it.name, it.lastModified()) }
    }

    override fun readFrom(name: String): ByteArray? {
        val f = File(ordner, name)
        return if (f.exists()) f.readBytes() else null
    }

    override fun writeOut(name: String, bytes: ByteArray) {
        ordner.mkdirs()
        SichereDatei(File(ordner, name)).writeOut(bytes)
    }
}

// What the sync needs from the device: its own state for writing and merging in a foreign state.
interface AbgleichGeraet {
    // The portfolio is locked and encrypted: read nothing, write nothing
    val gesperrt: Boolean

    // Own state with identifier and name of the device
    suspend fun stateOf(geraetId: String, geraetName: String): Backup.Payload

    // Merge in the state of another device. einstellungen: also adopt its settings (they have changed there);
    // erstmals: first file of this device (replace own settings only if nothing is set up here yet).
    suspend fun mergeForeignPayload(fremd: Backup.Payload, einstellungen: Boolean, erstmals: Boolean): Einarbeitung

    // Metric of the settings of a state (changes when something about the settings was changed there)
    fun settingsHash(p: Backup.Payload): Int
}

// geaendert: number of portfolios in which something changed; konflikte: names of the portfolios without a common booking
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

        fun fileNameFor(geraetId: String) = VORSILBE + geraetId + ENDUNG

        // Identifier from a file name; null if the name does not belong to the sync
        fun deviceIdFrom(name: String): String? {
            if (!name.startsWith(VORSILBE) || !name.endsWith(ENDUNG)) return null
            val id = name.substring(VORSILBE.length, name.length - ENDUNG.length)
            return id.takeIf { it.length in 4..32 && it.all { c -> c in 'a'..'z' || c in '0'..'9' } }
        }

        fun newDeviceId(): String = Krypto.randomValue(5).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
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
    private var konfig: Konfig = readSyncConfig()
    // Content of the last written file (without timestamp), so that an unchanged state does not produce a new file
    private var geschrieben: Int? = null

    private val _stand = MutableStateFlow(showIt(null, false))
    val stand: StateFlow<AbgleichStand> = _stand.asStateFlow()

    val eingerichtet: Boolean get() = konfig.verweis.isNotBlank()

    private fun readSyncConfig(): Konfig =
        runCatching { json.decodeFromString(Konfig.serializer(), konfigDatei.readFrom().decodeToString()) }.getOrDefault(Konfig())

    private fun saveSyncConfig() {
        runCatching { konfigDatei.writeOut(json.encodeToString(Konfig.serializer(), konfig).encodeToByteArray()) }
    }

    private fun showIt(fehler: AbgleichFehler?, laeuft: Boolean) = AbgleichStand(
        eingerichtet = konfig.verweis.isNotBlank(), anzeige = konfig.anzeige, geraetName = konfig.geraetName,
        letzter = konfig.letzter, letztesGeraet = konfig.letztesGeraet, andere = konfig.andere, fehler = fehler, laeuft = laeuft,
    )

    private fun reportIt(fehler: AbgleichFehler?, laeuft: Boolean = false) { _stand.value = showIt(fehler, laeuft) }

    // Set folder and password and sync right away. false if the password did not get into the vault.
    suspend fun setUp(verweis: String, anzeige: String, passwort: String, geraetName: String): Boolean = sperre.withLock {
        if (passwort.length < PASSWORT_MIN || verweis.isBlank()) return@withLock false
        val altesPasswort = runCatching { tresor.readFrom(TRESOR_NAME) }.getOrNull()
        val ok = runCatching { tresor.writeOut(TRESOR_NAME, passwort) }.isSuccess &&
            runCatching { tresor.readFrom(TRESOR_NAME) }.getOrNull() == TresorLesen.Wert(passwort)
        if (!ok) { reportIt(AbgleichFehler(AbgleichFehler.Art.TRESOR)); return@withLock false }
        BackupHuelle.forgetAll()
        konfig = konfig.copy(
            verweis = verweis, anzeige = anzeige, geraetName = geraetName.trim().take(40),
            geraetId = konfig.geraetId.ifBlank { newDeviceId() },
            // A different folder or a new password starts from scratch: all files are read anew
            gesehen = if (verweis == konfig.verweis && altesPasswort == TresorLesen.Wert(passwort)) konfig.gesehen else emptyMap(),
        )
        geschrieben = null
        saveSyncConfig()
        reportIt(null)
        true
    }

    // End the sync: password and setting removed. The files in the folder stay, they belong to the person.
    suspend fun endIt() = sperre.withLock {
        runCatching { tresor.writeOut(TRESOR_NAME, null) }
        BackupHuelle.forgetAll()
        konfig = Konfig(geraetId = konfig.geraetId)
        geschrieben = null
        saveSyncConfig()
        reportIt(null)
    }

    // Name and identifier of the own device (for display)
    val geraetKennung: String get() = konfig.geraetId

    // Read and merge the files of the other devices, then write the own state.
    suspend fun reconcile() = runSync(lesen = true, schreiben = true)

    // Write only the own state (after a change, when leaving the app).
    suspend fun writeOut() = runSync(lesen = false, schreiben = true)

    private suspend fun runSync(lesen: Boolean, schreiben: Boolean) {
        if (!eingerichtet) return
        sperre.withLock {
            if (!eingerichtet) return@withLock
            if (geraet.gesperrt) { reportIt(AbgleichFehler(AbgleichFehler.Art.GESPERRT)); return@withLock }
            // When only writing, a message from reading stays (wrong password, conflict) until a read resolves it
            val vorher = _stand.value.fehler?.takeIf { !lesen }
            reportIt(vorher, laeuft = true)
            val fehler = try {
                withContext(Dispatchers.IO) { syncProcedure(lesen, schreiben) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                reportIt(vorher)
                throw e
            } catch (e: Exception) {
                AbgleichFehler(AbgleichFehler.Art.FEHLER)
            }
            reportIt(fehler ?: vorher)
        }
    }

    private suspend fun syncProcedure(lesen: Boolean, schreiben: Boolean): AbgleichFehler? {
        val passwort = when (val t = runCatching { tresor.readFrom(TRESOR_NAME) }.getOrDefault(TresorLesen.Fehler)) {
            is TresorLesen.Wert -> t.text
            else -> return AbgleichFehler(AbgleichFehler.Art.TRESOR)
        }
        val ordner = ordnerOeffnen(konfig.verweis) ?: return AbgleichFehler(AbgleichFehler.Art.ORDNER)
        val eigene = konfig.geraetId
        var fehler: AbgleichFehler? = null
        if (lesen) {
            val dateien = try { ordner.listedFiles() } catch (e: Exception) { return AbgleichFehler(AbgleichFehler.Art.ORDNER) }
            val fremde = dateien.mapNotNull { d -> deviceIdFrom(d.name)?.takeIf { it != eigene }?.let { it to d } }
            var unvollstaendig = 0
            for ((id, d) in fremde) {
                val bekannt = konfig.gesehen[id]
                val bytes = runCatching { ordner.readFrom(d.name) }.getOrNull()
                if (bytes == null || bytes.size > MAX_BYTES) { unvollstaendig++; continue }
                val text = bytes.decodeToString()
                val klar = when (val e = BackupHuelle.openResource(text, passwort)) {
                    is BackupHuelle.Ergebnis.Klartext -> e.text
                    // Wrong password: this file stays unread and the message stands; the other files are still read
                    BackupHuelle.Ergebnis.FalschesPasswort -> { fehler = AbgleichFehler(AbgleichFehler.Art.PASSWORT, id); continue }
                    // A file that is still being synchronized is incomplete: again later
                    else -> { unvollstaendig++; continue }
                }
                val p = (Backup.parse(klar) as? Backup.Outcome.Ok)?.payload ?: run { unvollstaendig++; null } ?: continue
                if (bekannt != null && p.exportedAt <= bekannt.exportedAt) continue
                val kennzahl = geraet.settingsHash(p)
                val erg = geraet.mergeForeignPayload(p, einstellungen = bekannt == null || bekannt.einstellungen != kennzahl, erstmals = bekannt == null)
                val name = p.geraetName.ifBlank { id }
                if (erg.konflikte.isNotEmpty()) {
                    // Do not remember as seen: the message stays until the conflict is resolved
                    fehler = AbgleichFehler(AbgleichFehler.Art.KONFLIKT, erg.konflikte.joinToString(", ") + " (" + name + ")")
                } else {
                    konfig = konfig.copy(gesehen = konfig.gesehen + (id to Gesehen(p.exportedAt, kennzahl)))
                }
                if (erg.geaendert > 0 || konfig.letztesGeraet.isBlank()) konfig = konfig.copy(letzter = jetzt(), letztesGeraet = name)
            }
            if (fehler == null && unvollstaendig > 0) fehler = AbgleichFehler(AbgleichFehler.Art.UNVOLLSTAENDIG, unvollstaendig.toString())
            konfig = konfig.copy(andere = fremde.size)
            if (fehler?.art != AbgleichFehler.Art.PASSWORT) konfig = konfig.copy(letzter = jetzt())
            saveSyncConfig()
        }
        if (schreiben) {
            val name = fileNameFor(eigene)
            val p = geraet.stateOf(eigene, konfig.geraetName)
            // Timestamp not included: only changed content is written
            val inhalt = Backup.hashWithoutTime(p)
            val fehlt = runCatching { ordner.listedFiles().none { it.name == name } }.getOrDefault(true)
            if (geschrieben != inhalt || fehlt) {
                val text = Backup.payloadToText(p)
                val verpackt = BackupHuelle.encrypt(text, passwort, festesSalz = true)
                    ?: return AbgleichFehler(AbgleichFehler.Art.FEHLER)
                try { ordner.writeOut(name, verpackt.encodeToByteArray()) } catch (e: Exception) { return AbgleichFehler(AbgleichFehler.Art.ORDNER) }
                geschrieben = inhalt
            }
        }
        return fehler
    }
}
