package app.tryfolio.engine

// Logik der Bildvorschau (ui/BildVorschau.kt), die alle Bildexporte der App nutzen: erst Vorschau, dann Herunterladen, erst danach
// Teilen. Nichts hier greift auf Android, Desktop oder iOS zu.

// Was die Vorschau gerade zeigt
sealed interface BildVorschauZustand {
    // Das fertige Bild, noch nicht gespeichert
    data object Vorschau : BildVorschauZustand

    // Gespeichert; ort ist, wo die Datei liegt (leer, wenn das System keinen Ort nennt)
    data class Gespeichert(val dateiname: String, val ort: String) : BildVorschauZustand

    // Speichern misslungen; das Herunterladen bleibt wiederholbar
    data object Fehler : BildVorschauZustand
}

// Was nach dem Speichern an derselben Stelle steht: auf Android und iOS Teilen, am Desktop der Ordner
enum class BildWeiter { TEILEN, IM_ORDNER }

// Was die Plattform liefert (plattform/BildAblage.kt): speichern fragt mit dem Dateinamen nach dem Ziel, weiter teilt die zuletzt
// gespeicherte Datei oder zeigt sie im Ordner
// teilen: das Bild ohne vorheriges Speichern teilen (seit 0.84, nur wo die Plattform es kann, sonst null)
class BildAblage(val speichern: (dateiname: String) -> Unit, val weiter: () -> Unit, val art: BildWeiter, val teilen: ((dateiname: String) -> Unit)? = null)

object BildVorschauLogik {
    val anfang: BildVorschauZustand = BildVorschauZustand.Vorschau

    // ort null heißt Speichern misslungen
    fun nachSpeichern(dateiname: String, ort: String?): BildVorschauZustand =
        if (ort == null) BildVorschauZustand.Fehler else BildVorschauZustand.Gespeichert(dateiname, ort.trim())

    // Teilen gibt es erst, wenn die Datei gespeichert ist
    fun weiterSichtbar(z: BildVorschauZustand): Boolean = z is BildVorschauZustand.Gespeichert

    fun herunterladenSichtbar(z: BildVorschauZustand): Boolean = z !is BildVorschauZustand.Gespeichert

    fun fehlerSichtbar(z: BildVorschauZustand): Boolean = z is BildVorschauZustand.Fehler

    // Die Zeile unter dem Bild nach dem Speichern: der Ort, sonst der Dateiname
    fun ablageZeile(z: BildVorschauZustand.Gespeichert): String = z.ort.ifBlank { z.dateiname }

    // Dateiname aus Basis und Endung: nur Zeichen, die jedes Dateisystem annimmt; die Endung steht genau einmal am Ende
    fun dateiname(basis: String, endung: String): String {
        val e = endung.trim().trimStart('.').lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "png" }
        var b = basis.trim()
        if (b.lowercase().endsWith(".$e")) b = b.dropLast(e.length + 1)
        b = b.map { if (it.isLetterOrDigit() || it == '-' || it == '_' || it == '.') it else '-' }.joinToString("")
            .replace(Regex("-{2,}"), "-").trim('-', '.')
        return (b.ifEmpty { "bild" }) + "." + e
    }

    // Ort aus der Dokumentkennung des Android-Dateidialogs: "primary:Download/x.png" wird "Download/x.png". Andere Anbieter
    // ("msf:123", Cloud-Speicher) liefern keinen lesbaren Ort, dann bleibt der Dateiname unter dem Bild
    fun ortAusDokumentId(id: String?): String {
        if (id.isNullOrBlank() || !id.startsWith("primary:")) return ""
        return id.removePrefix("primary:").trim('/')
    }
}
