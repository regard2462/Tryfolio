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

// Transkripte der Telefonkonferenzen: Die Texte sind weder im Projektarchiv noch in der App. Der Nutzer laedt die Datei
// stock_earning_call_transcripts.parquet des Datensatzes defeatbeta/yahoo-finance-data selbst von Hugging Face (Link in der Karte) und
// importiert sie (Karte in Anleitung und Quartalsblatt, Importbereich). Die App liest die Datei Zeilengruppe fuer Gruppe (engine/
// ImportTranskriptHf), behaelt die juengsten Quartale von etwa 550 Werten (um 20 MB) und legt sie im App-Speicher unter transkripte/ ab,
// je Wert eine Datei <KUERZEL>.json.gz, dazu stand.txt. Die grosse Datei kann danach geloescht werden. Die Ausgabe entsteht in einem
// Nebenordner und ersetzt den alten Stand erst am Ende; Abbruch und Fehler lassen einen vorhandenen Stand unberuehrt. Die Datei stand.txt ist
// die Marke: ohne sie gilt das Paket als nicht da. Gespeichert wird nicht unter daten/, das Daten.aufraeumen beim Start leert.
object TranskriptPaket {
    // Dateiseite des Datensatzes bei Hugging Face (Link der Karte, oeffnet im Browser; die App ruft sie nicht ab)
    const val DATEISEITE = "https://huggingface.co/datasets/defeatbeta/yahoo-finance-data/blob/main/data/US/stock_earning_call_transcripts.parquet"

    private const val ORDNER = "transkripte"
    private const val NEU = "transkripte.neu"
    private const val MARKE = "stand.txt"

    enum class Fehler { DATEI, KOMPRESSION, SPEICHER }

    sealed interface Zustand {
        object Fehlt : Zustand
        // gelesen und gesamt in Bytes der Datei
        class Laedt(val gelesen: Long, val gesamt: Long) : Zustand
        class Da(val stand: String, val bytes: Long) : Zustand
        class Misslungen(val art: Fehler) : Zustand
    }

    // Ergebnis eines Imports fuer die Meldung: Zahl der Werte und Transkripte; null bei Fehler oder Abbruch
    class Importiert(val werte: Int, val transkripte: Int)

    private val TAG = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

    private val _zustand = MutableStateFlow<Zustand>(Zustand.Fehlt)
    val zustand: StateFlow<Zustand> = _zustand.asStateFlow()

    @Volatile private var wurzel: File? = null
    @Volatile private var da = false
    private val laeuft = AtomicBoolean(false)

    // Einmal beim Start der App: Ordner merken, Reste eines abgebrochenen Imports entfernen, Zustand von der Platte lesen.
    fun starten(datenOrdner: File) {
        wurzel = datenOrdner
        runCatching { File(datenOrdner, NEU).deleteRecursively() }
        _zustand.value = vonPlatte()
    }

    private fun vonPlatte(): Zustand {
        val z = platteLesen()
        da = z is Zustand.Da
        return z
    }

    private fun platteLesen(): Zustand {
        val o = wurzel?.let { File(it, ORDNER) } ?: return Zustand.Fehlt
        val stand = runCatching { File(o, MARKE).readText().trim() }.getOrDefault("")
        if (!TAG.matches(stand)) return Zustand.Fehlt
        val bytes = runCatching { o.listFiles()?.filter { it.name.endsWith(".json.gz") }?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)
        return Zustand.Da(stand, bytes)
    }

    // Inhalt einer Datei des geladenen Pakets (etwa "BRKB.json.gz" oder "stand.txt"); null ohne Paket oder ohne die Datei.
    fun datei(name: String): ByteArray? {
        if (!da) return null
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        val f = File(File(wurzel ?: return null, ORDNER), name)
        return runCatching { if (f.exists()) f.readBytes() else null }.getOrNull()
    }

    // Import der gewaehlten Datei. Hoechstens ein Lauf zugleich. Gibt die Zahlen zurueck, wenn der neue Stand danach da ist, sonst null
    // (Fehler im Zustand, ein vorhandener Stand bleibt). Abbruch der Coroutine laesst den alten Stand stehen.
    suspend fun importieren(
        quelle: ParquetQuelle,
        heute: String = ImportKern.tagText(System.currentTimeMillis() / 86_400_000L),
        universum: Set<String>? = ImportTranskriptHf.universum(),
    ): Importiert? {
        val ordner = wurzel ?: return null
        if (!laeuft.compareAndSet(false, true)) return null
        val neu = File(ordner, NEU)
        val alt = File(ordner, ORDNER)
        try {
            _zustand.value = Zustand.Laedt(0, quelle.laenge)
            neu.deleteRecursively()
            val erg = try {
                val datei = ImportTranskriptHf.erkennen(quelle) ?: run { misslungen(Fehler.DATEI); return null }
                ImportTranskriptHf.importieren(datei, neu, heute, universum) { g, ges -> _zustand.value = Zustand.Laedt(g, ges) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ParquetFehler) {
                neu.deleteRecursively()
                misslungen(if (e.art == "kompression") Fehler.KOMPRESSION else Fehler.DATEI)
                return null
            } catch (e: IOException) {
                neu.deleteRecursively()
                misslungen(Fehler.SPEICHER)
                return null
            } catch (e: OutOfMemoryError) {
                neu.deleteRecursively()
                misslungen(Fehler.SPEICHER)
                return null
            } catch (e: Exception) {
                neu.deleteRecursively()
                misslungen(Fehler.DATEI)
                return null
            }
            val getauscht = runCatching { alt.deleteRecursively(); neu.renameTo(alt) }.getOrDefault(false)
            if (!getauscht) { runCatching { neu.deleteRecursively() }; misslungen(Fehler.SPEICHER); return null }
            _zustand.value = vonPlatte()
            return if (_zustand.value is Zustand.Da) Importiert(erg.werte, erg.transkripte) else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { neu.deleteRecursively() }
            _zustand.value = vonPlatte()
            throw e
        } finally {
            laeuft.set(false)
        }
    }

    // Ein Fehler beim Import. Ein schon importierter Stand bleibt gueltig und im Zustand sichtbar.
    private fun misslungen(art: Fehler): Boolean {
        _zustand.value = if (da) vonPlatte() else Zustand.Misslungen(art)
        return false
    }

    // Das geladene Paket vom Geraet entfernen.
    fun loeschen() {
        if (laeuft.get()) return
        runCatching { wurzel?.let { File(it, ORDNER).deleteRecursively(); File(it, NEU).deleteRecursively() } }
        da = false
        _zustand.value = Zustand.Fehlt
    }

    // Nur fuer Tests: Zustand und Ordner vergessen.
    internal fun fuerTest(ordner: File?) {
        wurzel = ordner
        laeuft.set(false)
        _zustand.value = if (ordner == null) Zustand.Fehlt else vonPlatte()
    }
}
