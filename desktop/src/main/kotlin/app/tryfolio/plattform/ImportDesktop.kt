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

// Desktop side of the import of own files: ZSTD for Parquet (pure Java library) and files that are dragged onto the
// window. The file dialog (Dateiwahl.kt) is the second way.
object ImportDesktop {
    // Largest file accepted by dragging
    private const val MAX_BYTES = 200L * 1024 * 1024

    fun installZstd() {
        ParquetKompression.zstd = { d, n ->
            val aus = ByteArray(n)
            val k = io.airlift.compress.zstd.ZstdDecompressor().decompress(d, 0, d.size, aus, 0, n)
            if (k == n) aus else aus.copyOf(k)
        }
    }

    // Reads the files and passes them to the open import area; return value: number of accepted files (0 without an open area)
    fun importDroppedFiles(dateien: List<File>): Int {
        var n = 0
        for (f in dateien) {
            if (!f.isFile) continue
            if (f.length() > MAX_BYTES) {
                // Too large for memory: only the import of the transcripts takes such files, via a source
                if (ImportAblage.beiGrosseAblage != null) runCatching { DateiQuelle(f) }.getOrNull()?.let { if (ImportAblage.storeLargeFile(f.name, it)) n++ else it.closeIt() }
                continue
            }
            val daten = runCatching { f.readBytes() }.getOrNull() ?: continue
            if (ImportAblage.putAway(f.name, daten)) n++
        }
        return n
    }

    // The window accepts files: they are dropped via importDroppedFiles
    fun registerDropTarget(fenster: Component) {
        fenster.dropTarget = DropTarget(fenster, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
            override fun drop(e: DropTargetDropEvent) {
                try {
                    e.acceptDrop(DnDConstants.ACTION_COPY)
                    @Suppress("UNCHECKED_CAST")
                    val l = e.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                    importDroppedFiles(l)
                    e.dropComplete(true)
                } catch (_: Exception) {
                    e.dropComplete(false)
                }
            }
        })
    }
}
