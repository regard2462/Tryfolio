package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Standing rule: no info icon (i) on metrics, rows and titles. Tapping the row or the title itself
// explains. This rule is newer than the earlier note "explanation behind the info icon" and takes precedence.
// Existing places are in the exception list, per file at most as many as today. New places are red.
class DauerregelnInfoSymbolTest {

    // File and allowed number of uses
    private val ausnahmen = mapOf(
        "ui/KernAbschnitt.kt" to 1,
        "ui/Durchbrueche.kt" to 1,
        "ui/LageTabelle.kt" to 1,
        "ui/NewsThemenUi.kt" to 1,
        "ui/PhasenzaehlerKarte.kt" to 1,
        "ui/RisikoAnzeige.kt" to 1,
        "ui/SpannungsBlatt.kt" to 1,
        "ui/UnsicherheitKarte.kt" to 1,
        "ui/VerflechtungenScreen.kt" to 1,
    )

    // Icons.Outlined.Info, Icons.Filled.Info, Icons.Default.Info, Icons.Rounded.Info, Icons.AutoMirrored...Info
    private val verwendung = Regex("""\bIcons\s*\.\s*[A-Za-z.]*Info\w*""")
    private val einfuhr = Regex("""(?m)^\s*import\s+androidx\.compose\.material\.icons\.[\w.]*\.Info\w*\s*$""")
    private val nacktesInfo = Regex("""(?<![\w.])Info\b""")

    private fun infoSymbolUsages(datei: String): List<Int> {
        val q = DauerregelnHilfe.quelle(datei)
        val zeilen = verwendung.findAll(q.lex.code).map { q.lex.zeilenNr[it.range.first] }.toMutableList()
        // Used with an import as Info: bare name outside the import lines
        if (einfuhr.containsMatchIn(q.inhalt)) {
            zeilen += nacktesInfo.findAll(q.lex.code).map { q.lex.zeilenNr[it.range.first] }
                .filter { z -> !q.inhalt.lines()[z - 1].trimStart().startsWith("import ") }
        }
        return zeilen.distinct()
    }

    @Test
    fun noInfoIconOutsideExceptionList() {
        val dateien = DauerregelnHilfe.uiSourceFiles()
        DauerregelnHilfe.checkFindingCount("ui-Dateien", dateien.size, 300)
        val zuViele = ArrayList<String>()
        for (d in dateien) {
            val z = infoSymbolUsages(d)
            val erlaubt = ausnahmen[d] ?: 0
            if (z.size > erlaubt) zuViele += "$d Zeilen $z (erlaubt $erlaubt)"
        }
        if (zuViele.isNotEmpty()) {
            fail(
                "Dauerregel verletzt [info-symbol]: Kein Info-Symbol (Icons.*.Info), die Zeile oder der Titel selbst " +
                    "oeffnet die Erklaerung. Neue Stellen ausser der Ausnahmeliste: $zuViele"
            )
        }
    }

    @Test
    fun noInfoCharacterInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.displayLiterals()) { DauerregelnHilfe.hasInfoCharacter(it.text) }
        assertTrue("Dauerregel verletzt [info-zeichen]: Info-Zeichen (i) als Textzeichen in einem Text: $funde", funde.isEmpty())
    }

    @Test
    fun exceptionListHasOnlyExistingFiles() {
        for (d in ausnahmen.keys) assertTrue("Ausnahme ohne Datei: $d, bitte aus der Liste nehmen", java.io.File(DauerregelnHilfe.sourcesOf(), d).isFile)
    }

    @Test
    fun scannerDetectsUsageAndSkipsCommentsAndTexts() {
        val probe = "// Icons.Outlined.Info im Kommentar\nval t = \"Icons.Outlined.Info im Text\"\nval a = Icons.Outlined.Info\nval b = androidx.compose.material.icons.Icons.Filled.Info\n"
        val l = DauerregelnHilfe.lex(probe, "probe.kt")
        val n = verwendung.findAll(l.code).count()
        assertEquals(2, n)
        assertTrue(DauerregelnHilfe.hasInfoCharacter("a ⓘ b"))
        assertTrue(!DauerregelnHilfe.hasInfoCharacter("Info"))
    }
}
