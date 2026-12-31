package app.tryfolio.engine

// Logic of the image preview (ui/BildVorschau.kt) used by all image exports of the app: first preview, then download, only then
// share. Nothing here accesses Android, desktop or iOS.

// What the preview is currently showing
sealed interface BildVorschauZustand {
    // The finished image, not yet saved
    data object Vorschau : BildVorschauZustand

    // Saved; ort is where the file is (empty if the system names no location)
    data class Gespeichert(val dateiname: String, val ort: String) : BildVorschauZustand

    // Saving failed; the download can be repeated
    data object Fehler : BildVorschauZustand
}

// What appears in the same place after saving: on Android and iOS share, on desktop the folder
enum class BildWeiter { TEILEN, IM_ORDNER }

// What the platform provides (plattform/BildAblage.kt): speichern asks for the destination with the file name, weiter shares the last
// saved file or shows it in the folder
// teilen: share the image without saving first (since 0.84, only where the platform can do it, otherwise null)
class BildAblage(val speichern: (dateiname: String) -> Unit, val weiter: () -> Unit, val art: BildWeiter, val teilen: ((dateiname: String) -> Unit)? = null)

object BildVorschauLogik {
    val anfang: BildVorschauZustand = BildVorschauZustand.Vorschau

    // ort null means saving failed
    fun stateAfterSave(dateiname: String, ort: String?): BildVorschauZustand =
        if (ort == null) BildVorschauZustand.Fehler else BildVorschauZustand.Gespeichert(dateiname, ort.trim())

    // Sharing only exists once the file is saved
    fun isContinueVisible(z: BildVorschauZustand): Boolean = z is BildVorschauZustand.Gespeichert

    fun isDownloadVisible(z: BildVorschauZustand): Boolean = z !is BildVorschauZustand.Gespeichert

    fun isErrorVisible(z: BildVorschauZustand): Boolean = z is BildVorschauZustand.Fehler

    // The line below the image after saving: the location, otherwise the file name
    fun storageLine(z: BildVorschauZustand.Gespeichert): String = z.ort.ifBlank { z.dateiname }

    // File name from base and extension: only characters every file system accepts; the extension appears exactly once at the end
    fun fileNameFor(basis: String, endung: String): String {
        val e = endung.trim().trimStart('.').lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "png" }
        var b = basis.trim()
        if (b.lowercase().endsWith(".$e")) b = b.dropLast(e.length + 1)
        b = b.map { if (it.isLetterOrDigit() || it == '-' || it == '_' || it == '.') it else '-' }.joinToString("")
            .replace(Regex("-{2,}"), "-").trim('-', '.')
        return (b.ifEmpty { "bild" }) + "." + e
    }

    // Location from the document id of the Android file dialog: "primary:Download/x.png" becomes "Download/x.png". Other providers
    // ("msf:123", cloud storage) give no readable location, then the file name stays below the image
    fun locationFromDocumentId(id: String?): String {
        if (id.isNullOrBlank() || !id.startsWith("primary:")) return ""
        return id.removePrefix("primary:").trim('/')
    }
}
