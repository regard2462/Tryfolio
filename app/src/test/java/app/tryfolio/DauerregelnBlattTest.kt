package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregel: Karten und Blaetter reichen immer bis an den unteren Bildschirmrand, auch hinter die Gesten- oder
// Navigationsleiste, ohne Streifen. Den Abstand zur Leiste haelt der Inhalt selbst (Innenabstand am Ende des Rollbereichs),
// nie ein Rand um den Rollbereich, in dem die letzte Zeile abgeschnitten wird.
// Umsetzung: ui/BlattRahmen.kt (ModalBottomSheet, BlattInhaltRahmen) und ui/BlattScroll.kt (verticalScroll, LazyColumn).
// Jede Datei der Oberflaeche ruft diese Funktionen und fuehrt die Einfuhr der Compose-Fassungen nicht (ausser mit festem Fuss).
class DauerregelnBlattTest {

    // Blatt mit festem Fuss unter dem Rollbereich: Rollbereich und Fuss stehen im Rand der Navigationsleiste, der Rollbereich
    // nutzt die Compose-Fassung unter anderem Namen
    private val festerFuss = setOf("ui/TradeSheet.kt", "ui/EigenesProduktBlatt.kt")

    private val einfuhr = Regex("""(?m)^import\s+androidx\.compose\.foundation\.(verticalScroll|lazy\.LazyColumn)\s*$""")
    private val eigenesInset = Regex("""\.(navigationBarsPadding|systemBarsPadding|safeDrawingPadding|safeContentPadding)\s*\(|WindowInsets\.(navigationBars|systemBars)\b|\.windowInsetsPadding\s*\(""")

    private fun blattDateien(): List<String> =
        DauerregelnHilfe.uiDateien().filter { it != "ui/BlattRahmen.kt" && it != "ui/BlattScroll.kt" && DauerregelnHilfe.quelle(it).lex.code.contains("ModalBottomSheet(") }

    @Test
    fun blattDateienRollenUeberBlattScroll() {
        DauerregelnHilfe.pruefeAnzahl("Blattdateien", blattDateien().size, 40)
        // Alle Dateien der Oberflaeche: Auch ein Rollbereich, der in einer Hilfsdatei steht, kann in einem Blatt liegen
        val funde = DauerregelnHilfe.uiDateien().filter { it !in festerFuss && it != "ui/BlattScroll.kt" }.flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            einfuhr.findAll(q.inhalt).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }
        DauerregelnHilfe.pruefe(
            "blatt-eigener-scroll",
            "Dateien der Oberflaeche rufen verticalScroll und LazyColumn aus ui/BlattScroll.kt (keine Einfuhr aus Compose), sonst endet der Rollbereich in einem Blatt vor dem unteren Bildschirmrand",
            funde,
        )
    }

    @Test
    fun blattDateienHaltenKeinEigenesUntenInset() {
        val funde = blattDateien().flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            eigenesInset.findAll(q.lex.code).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }
        DauerregelnHilfe.pruefe(
            "blatt-eigenes-inset",
            "Kein navigationBarsPadding, systemBarsPadding oder windowInsetsPadding im Blatt: Das Inset steht doppelt und schneidet unten einen Streifen ab. Abstand kommt aus LocalBlattUnten",
            funde,
        )
    }

    @Test
    fun blattRahmenGibtUntenNurDieTastaturAn() {
        val q = DauerregelnHilfe.quelle("ui/BlattRahmen.kt").lex.code
        val start = q.indexOf("fun einsaetzeRollend")
        assertTrue("einsaetzeRollend fehlt", start > 0)
        val ende = q.indexOf("val LUFT_UNTEN", start)
        val rumpf = q.substring(start, ende)
        assertTrue("Rollende Blaetter: unten nur die Tastatur", rumpf.contains("WindowInsets.ime.only(WindowInsetsSides.Bottom)"))
        assertTrue("Rollende Blaetter: Navigationsleiste nicht als Rand", !rumpf.contains("navigationBars") && !rumpf.contains("safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)"))
        // Das Blatt bleibt ueber die gemeinsame Huelle: Material wird nur dort gerufen
        assertEquals(1, Regex("""androidx\.compose\.material3\.ModalBottomSheet\(""").findAll(q).count())
    }

    @Test
    fun blattScrollHaeltDenAbstandImRollbereich() {
        val q = DauerregelnHilfe.quelle("ui/BlattScroll.kt").lex.code
        assertTrue("verticalScroll: Abstand nach dem Rollen", Regex("""grundVerticalScroll\([^)]*\)\.blattUnten\(\)""").containsMatchIn(q))
        assertTrue("LazyColumn: Abstand im contentPadding", q.contains("calculateBottomPadding() + unten"))
        assertTrue("Rollbereich meldet sich beim Blatt", q.contains("spur?.rollt = true"))
    }

    @Test
    fun suchtestErkenntEigenesInset() {
        assertTrue(eigenesInset.containsMatchIn("Column(Modifier.navigationBarsPadding())"))
        assertTrue(eigenesInset.containsMatchIn("x.windowInsetsPadding(WindowInsets.ime)"))
        assertTrue(einfuhr.containsMatchIn("import androidx.compose.foundation.verticalScroll\n"))
        assertTrue(!einfuhr.containsMatchIn("import androidx.compose.foundation.verticalScroll as grundScroll\n"))
    }
}
