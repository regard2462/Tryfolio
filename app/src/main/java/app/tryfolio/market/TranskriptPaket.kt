package app.tryfolio.market

import app.tryfolio.engine.ImportKern
import app.tryfolio.engine.ImportTranskriptHf
import app.tryfolio.engine.ParquetFehler
import app.tryfolio.engine.ParquetQuelle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

// Transcripts of earnings calls: the texts are neither in the project archive nor in the app. The user downloads the file
// stock_earning_call_transcripts.parquet of the dataset defeatbeta/yahoo-finance-data from Hugging Face themselves (link in the card) and
// imports it (card in the manual and quarterly sheet, import section). The app reads the file row group by row group (engine/
// ImportTranskriptHf), keeps the latest quarters of about 550 securities (around 20 MB) and stores them in the app storage under transkripte/,
// one file <KUERZEL>.json.gz per security, plus stand.txt. The large file can then be deleted. The output is created in a
// side folder and replaces the old state only at the end; cancellation and errors leave an existing state untouched. The file stand.txt is
// the marker: without it the package counts as not present. Nothing is stored under daten/, which Daten.aufraeumen empties at start.
object TranskriptPaket {
    // File page of the dataset on Hugging Face (link of the card, opens in the browser; the app does not fetch it)
    const val DATEISEITE = "https://huggingface.co/datasets/defeatbeta/yahoo-finance-data/blob/main/data/US/stock_earning_call_transcripts.parquet"

    private const val ORDNER = "transkripte"
    private const val NEU = "transkripte.neu"
    private const val MARKE = "stand.txt"

    enum class Fehler { DATEI, KOMPRESSION, SPEICHER }

    sealed interface Zustand {
        object Fehlt : Zustand
        // gelesen and gesamt in bytes of the file
        class Laedt(val gelesen: Long, val gesamt: Long) : Zustand
        class Da(val stand: String, val bytes: Long) : Zustand
        class Misslungen(val art: Fehler) : Zustand
    }

    // Result of an import for the message: number of securities and transcripts; null on error or cancellation
    class Importiert(val werte: Int, val transkripte: Int)

    private val TAG = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

    private val _zustand = MutableStateFlow<Zustand>(Zustand.Fehlt)
    val zustand: StateFlow<Zustand> = _zustand.asStateFlow()

    @Volatile private var wurzel: File? = null
    @Volatile private var da = false
    private val laeuft = AtomicBoolean(false)

    // Once at app start: remember the folder, remove remnants of a cancelled import, read the state from disk.
    fun startUp(datenOrdner: File) {
        wurzel = datenOrdner
        runCatching { File(datenOrdner, NEU).deleteRecursively() }
        _zustand.value = stateFromDisk()
    }

    private fun stateFromDisk(): Zustand {
        val z = readDiskState()
        da = z is Zustand.Da
        return z
    }

    private fun readDiskState(): Zustand {
        val o = wurzel?.let { File(it, ORDNER) } ?: return Zustand.Fehlt
        val stand = runCatching { File(o, MARKE).readText().trim() }.getOrDefault("")
        if (!TAG.matches(stand)) return Zustand.Fehlt
        val bytes = runCatching { o.listFiles()?.filter { it.name.endsWith(".json.gz") }?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)
        return Zustand.Da(stand, bytes)
    }

    // Content of a file of the loaded package (e.g. "BRKB.json.gz" or "stand.txt"); null without a package or without the file.
    fun fileOf(name: String): ByteArray? {
        if (!da) return null
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        val f = File(File(wurzel ?: return null, ORDNER), name)
        return runCatching { if (f.exists()) f.readBytes() else null }.getOrNull()
    }

    // Import of the chosen file. At most one run at a time. Returns the numbers if the new state is there afterwards, otherwise null
    // (error in the state, an existing state stays). Cancellation of the coroutine leaves the old state in place.
    suspend fun importieren(
        quelle: ParquetQuelle,
        heute: String = ImportKern.dayText(System.currentTimeMillis() / 86_400_000L),
        universum: Set<String>? = ImportTranskriptHf.universeReturn(),
    ): Importiert? {
        val ordner = wurzel ?: return null
        if (!laeuft.compareAndSet(false, true)) return null
        val neu = File(ordner, NEU)
        val alt = File(ordner, ORDNER)
        try {
            _zustand.value = Zustand.Laedt(0, quelle.laenge)
            neu.deleteRecursively()
            val erg = try {
                val datei = ImportTranskriptHf.recognize(quelle) ?: run { failedResult(Fehler.DATEI); return null }
                ImportTranskriptHf.importieren(datei, neu, heute, universum) { g, ges -> _zustand.value = Zustand.Laedt(g, ges) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ParquetFehler) {
                neu.deleteRecursively()
                failedResult(if (e.art == "kompression") Fehler.KOMPRESSION else Fehler.DATEI)
                return null
            } catch (e: IOException) {
                neu.deleteRecursively()
                failedResult(Fehler.SPEICHER)
                return null
            } catch (e: OutOfMemoryError) {
                neu.deleteRecursively()
                failedResult(Fehler.SPEICHER)
                return null
            } catch (e: Exception) {
                neu.deleteRecursively()
                failedResult(Fehler.DATEI)
                return null
            }
            val getauscht = runCatching { alt.deleteRecursively(); neu.renameTo(alt) }.getOrDefault(false)
            if (!getauscht) { runCatching { neu.deleteRecursively() }; failedResult(Fehler.SPEICHER); return null }
            _zustand.value = stateFromDisk()
            return if (_zustand.value is Zustand.Da) Importiert(erg.werte, erg.transkripte) else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { neu.deleteRecursively() }
            _zustand.value = stateFromDisk()
            throw e
        } finally {
            laeuft.set(false)
        }
    }

    // An error during import. An already imported state stays valid and visible in the state.
    private fun failedResult(art: Fehler): Boolean {
        _zustand.value = if (da) stateFromDisk() else Zustand.Misslungen(art)
        return false
    }

    // Remove the loaded package from the device.
    fun deleteItem() {
        if (laeuft.get()) return
        runCatching { wurzel?.let { File(it, ORDNER).deleteRecursively(); File(it, NEU).deleteRecursively() } }
        da = false
        _zustand.value = Zustand.Fehlt
    }

    // Only for tests: forget state and folder.
    internal fun resetForTest(ordner: File?) {
        wurzel = ordner
        laeuft.set(false)
        _zustand.value = if (ordner == null) Zustand.Fehlt else stateFromDisk()
    }
}
