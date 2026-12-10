package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Dauerregel: Kein Info-Symbol (i) an Kennzahlen, Zeilen und Titeln. Das Antippen der Zeile oder des Titels selbst
// erklaert. Diese Regel ist juenger als die frueheren Hinweise "Erklaerung hinter das Info-Symbol" und geht vor.
// Bestehende Stellen stehen in der Ausnahmeliste, je Datei hoechstens so viele wie heute. Neue Stellen sind rot.
class DauerregelnInfoSymbolTest {

    // Datei und erlaubte Zahl der Verwendungen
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

    private fun verwendungen(datei: String): List<Int> {
        val q = DauerregelnHilfe.quelle(datei)
        val zeilen = verwendung.findAll(q.lex.code).map { q.lex.zeilenNr[it.range.first] }.toMutableList()
        // Mit Einfuhr als Info benutzt: nackter Name ausserhalb der Einfuhrzeilen
        if (einfuhr.containsMatchIn(q.inhalt)) {
            zeilen += nacktesInfo.findAll(q.lex.code).map { q.lex.zeilenNr[it.range.first] }
                .filter { z -> !q.inhalt.lines()[z - 1].trimStart().startsWith("import ") }
        }
        return zeilen.distinct()
    }

    @Test
    fun keinInfoSymbolAusserInDerAusnahmeliste() {
        val dateien = DauerregelnHilfe.uiDateien()
        DauerregelnHilfe.pruefeAnzahl("ui-Dateien", dateien.size, 300)
        val zuViele = ArrayList<String>()
        for (d in dateien) {
            val z = verwendungen(d)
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
    fun keinInfoZeichenInTexten() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.anzeigeLiterale()) { DauerregelnHilfe.hatInfoZeichen(it.text) }
        assertTrue("Dauerregel verletzt [info-zeichen]: Info-Zeichen (i) als Textzeichen in einem Text: $funde", funde.isEmpty())
    }

    @Test
    fun ausnahmelisteHatNurExistierendeDateien() {
        for (d in ausnahmen.keys) assertTrue("Ausnahme ohne Datei: $d, bitte aus der Liste nehmen", java.io.File(DauerregelnHilfe.quellen(), d).isFile)
    }

    @Test
    fun suchtestErkenntVerwendungUndLaesstKommentareUndTexteAus() {
        val probe = "// Icons.Outlined.Info im Kommentar\nval t = \"Icons.Outlined.Info im Text\"\nval a = Icons.Outlined.Info\nval b = androidx.compose.material.icons.Icons.Filled.Info\n"
        val l = DauerregelnHilfe.lex(probe, "probe.kt")
        val n = verwendung.findAll(l.code).count()
        assertEquals(2, n)
        assertTrue(DauerregelnHilfe.hatInfoZeichen("a ⓘ b"))
        assertTrue(!DauerregelnHilfe.hatInfoZeichen("Info"))
    }
}
