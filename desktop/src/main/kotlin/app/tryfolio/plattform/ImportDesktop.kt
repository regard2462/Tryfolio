package app.tryfolio.plattform

import app.tryfolio.engine.ParquetKompression
import app.tryfolio.ui.ImportAblage
import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File

// Desktop-Seite des Imports eigener Dateien: ZSTD fuer Parquet (reine Java-Bibliothek) und Dateien, die auf das
// Fenster gezogen werden. Der Dateidialog (Dateiwahl.kt) ist der zweite Weg.
object ImportDesktop {
    // Groesste Datei, die per Ziehen angenommen wird
    private const val MAX_BYTES = 200L * 1024 * 1024

    fun zstdInstallieren() {
        ParquetKompression.zstd = { d, n ->
            val aus = ByteArray(n)
            val k = io.airlift.compress.zstd.ZstdDecompressor().decompress(d, 0, d.size, aus, 0, n)
            if (k == n) aus else aus.copyOf(k)
        }
    }

    // Liest die Dateien und gibt sie an den offenen Importbereich; Rueckgabe: Zahl der angenommenen Dateien (0 ohne offenen Bereich)
    fun dateienAblegen(dateien: List<File>): Int {
        var n = 0
        for (f in dateien) {
            if (!f.isFile) continue
            if (f.length() > MAX_BYTES) {
                // Zu gross fuer den Speicher: nur der Import der Transkripte nimmt solche Dateien, ueber eine Quelle
                if (ImportAblage.beiGrosseAblage != null) runCatching { DateiQuelle(f) }.getOrNull()?.let { if (ImportAblage.grosseAblegen(f.name, it)) n++ else it.schliessen() }
                continue
            }
            val daten = runCatching { f.readBytes() }.getOrNull() ?: continue
            if (ImportAblage.ablegen(f.name, daten)) n++
        }
        return n
    }

    // Das Fenster nimmt Dateien an: abgelegt werden sie ueber dateienAblegen
    fun ablageAnmelden(fenster: Component) {
        fenster.dropTarget = DropTarget(fenster, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
            override fun drop(e: DropTargetDropEvent) {
                try {
                    e.acceptDrop(DnDConstants.ACTION_COPY)
                    @Suppress("UNCHECKED_CAST")
                    val l = e.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                    dateienAblegen(l)
                    e.dropComplete(true)
                } catch (_: Exception) {
                    e.dropComplete(false)
                }
            }
        })
    }
}
