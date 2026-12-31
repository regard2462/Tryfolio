package app.tryfolio.engine

// Prepares the collection of licences for display: titles are recognised,
// hard line breaks of the fixed-wrapped texts are loosened.
object Lizenztext {

    data class Absatz(val text: String, val titel: Boolean)

    // Path under assets
    const val DATEI = "lizenzen/THIRD_PARTY_LICENSES.txt"

    // Bullet lists and copyright lines start a line of their own
    private val neuZeile = Regex("^(?:[-*+] |[0-9]+[.)] |[A-Za-z][.)] |\\([0-9A-Za-z]{1,3}\\) )")

    fun paragraphsOf(roh: String): List<Absatz> {
        val ergebnis = mutableListOf<Absatz>()
        var block = mutableListOf<String>()
        for (zeile in roh.replace("\r", "").split("\n")) {
            if (zeile.isBlank()) {
                ergebnis.addAll(processLicenseBlock(block))
                block = mutableListOf()
            } else {
                block.add(zeile)
            }
        }
        ergebnis.addAll(processLicenseBlock(block))
        return ergebnis
    }

    // Turns a block without blank lines into paragraphs; rules yield titles
    private fun processLicenseBlock(zeilen: List<String>): List<Absatz> {
        if (zeilen.isEmpty()) return emptyList()
        if (zeilen.size >= 3 && isEqualsLine(zeilen.first()) && isEqualsLine(zeilen.last())) {
            val text = zeilen.subList(1, zeilen.size - 1).joinToString("\n") { it.trim() }
            return if (text.isBlank()) emptyList() else listOf(Absatz(text, true))
        }
        val teile = mutableListOf<Absatz>()
        var puffer = mutableListOf<String>()
        fun flushParagraph() {
            if (puffer.isNotEmpty()) {
                teile.add(Absatz(tidyUp(mergeEntries(puffer)), false))
                puffer = mutableListOf()
            }
        }
        for (zeile in zeilen) {
            if (isRuleLine(zeile)) {
                if (puffer.isNotEmpty()) {
                    val titel = puffer.removeAt(puffer.size - 1).trim()
                    flushParagraph()
                    teile.add(Absatz(titel, true))
                }
            } else {
                puffer.add(zeile)
            }
        }
        flushParagraph()
        return teile
    }

    private fun isRuleLine(zeile: String): Boolean = isEqualsLine(zeile) || isDashLine(zeile)

    private fun isEqualsLine(zeile: String): Boolean {
        val t = zeile.trim()
        return t.length >= 3 && t.all { it == '=' }
    }

    private fun isDashLine(zeile: String): Boolean {
        val t = zeile.trim()
        return t.length >= 3 && t.all { it == '-' }
    }

    // Joins wrapped lines as long as it is running text
    private fun mergeEntries(zeilen: List<String>): String {
        val ergebnis = mutableListOf<String>()
        var aktuell = zeilen.first().trim()
        for (i in 1 until zeilen.size) {
            val naechste = zeilen[i].trim()
            if (aktuell.length >= 50 && !startsNewLine(naechste)) {
                aktuell += " " + naechste
            } else {
                ergebnis.add(aktuell)
                aktuell = naechste
            }
        }
        ergebnis.add(aktuell)
        return ergebnis.joinToString("\n")
    }

    // Markdown leftovers of the source texts (bold, links, line break) are set as text (round 8b, 946): "**Origin**" becomes
    // "Origin", "[README.ijg](README.ijg)" "README.ijg", "[Name](https://...)" "Name (https://...)", "<br>" is dropped.
    // Rows of asterisks and lines like "pngj/**" stay, because only a word between two double asterisks counts as bold.
    private val fett = Regex("\\*\\*([A-Za-z][^*\\n]*?)\\*\\*")
    private val verweis = Regex("\\[([^\\]\\n]+)\\]\\(([^)\\s]+)\\)")
    private val umbruch = Regex("<br\\s*/?>")

    internal fun tidyUp(text: String): String {
        if ('*' !in text && "](" !in text && "<br" !in text) return text
        return text
            .replace(fett) { it.groupValues[1] }
            .replace(verweis) { if (it.groupValues[1] == it.groupValues[2]) it.groupValues[1] else it.groupValues[1] + " (" + it.groupValues[2] + ")" }
            .replace(umbruch, "")
            .split("\n").joinToString("\n") { it.trimEnd() }
    }

    enum class Paket { ANDROID, DESKTOP, IOS }

    private const val TITEL_ANDROID = "Android app"
    private const val TITEL_DESKTOP = "Desktop app (Windows, Linux, macOS)"
    private const val TITEL_IOS = "iOS app"
    private const val TITEL_SKIKO = "Inside the Skiko native library (desktop and iOS)"

    // The libraries per package: the package only shows its own list (Android without desktop, iOS and Skiko), the licence texts stay
    // complete. uebersetzen delivers the text in the display language for a paragraph or title, or null (round 8b, 945).
    fun paragraphsForPackage(absaetze: List<Absatz>, paket: Paket, uebersetzen: (String) -> String? = { null }): List<Absatz> {
        val aus = ArrayList<Absatz>(absaetze.size)
        var weg = false
        for (a in absaetze) {
            if (a.titel) {
                weg = when (a.text) {
                    TITEL_ANDROID -> paket != Paket.ANDROID
                    TITEL_DESKTOP -> paket != Paket.DESKTOP
                    TITEL_IOS -> paket != Paket.IOS
                    TITEL_SKIKO -> paket == Paket.ANDROID
                    else -> false
                }
            }
            if (!weg) aus += Absatz(uebersetzen(a.text) ?: a.text, a.titel)
        }
        return aus
    }

    private fun startsNewLine(zeile: String): Boolean =
        zeile.startsWith("Copyright") || neuZeile.containsMatchIn(zeile)
}
