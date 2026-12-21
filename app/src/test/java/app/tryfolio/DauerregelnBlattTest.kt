package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Standing rule: cards and sheets always reach to the bottom edge of the screen, also behind the gesture or
// navigation bar, without a strip. The content itself keeps the distance to the bar (padding at the end of the scroll area),
// never a margin around the scroll area in which the last line is cut off.
// Implementation: ui/BlattRahmen.kt (ModalBottomSheet, SheetContentFrame) and ui/BlattScroll.kt (verticalScroll, LazyColumn).
// Every UI file calls these functions and does not carry the import of the Compose versions (except with a fixed footer).
class DauerregelnBlattTest {

    // Sheet with a fixed footer below the scroll area: scroll area and footer are inside the navigation bar margin, the scroll area
    // uses the Compose version under a different name
    private val festerFuss = setOf("ui/TradeSheet.kt", "ui/EigenesProduktBlatt.kt")

    private val einfuhr = Regex("""(?m)^import\s+androidx\.compose\.foundation\.(verticalScroll|lazy\.LazyColumn)\s*$""")
    private val eigenesInset = Regex("""\.(navigationBarsPadding|systemBarsPadding|safeDrawingPadding|safeContentPadding)\s*\(|WindowInsets\.(navigationBars|systemBars)\b|\.windowInsetsPadding\s*\(""")

    private fun sheetFiles(): List<String> =
        DauerregelnHilfe.uiSourceFiles().filter { it != "ui/BlattRahmen.kt" && it != "ui/BlattScroll.kt" && DauerregelnHilfe.quelle(it).lex.code.contains("ModalBottomSheet(") }

    @Test
    fun sheetFilesScrollViaSheetScroll() {
        DauerregelnHilfe.checkFindingCount("Blattdateien", sheetFiles().size, 40)
        // All UI files: a scroll area located in a helper file can also lie in a sheet
        val funde = DauerregelnHilfe.uiSourceFiles().filter { it !in festerFuss && it != "ui/BlattScroll.kt" }.flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            einfuhr.findAll(q.inhalt).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }
        DauerregelnHilfe.checkIt(
            "blatt-eigener-scroll",
            "Dateien der Oberflaeche rufen verticalScroll und LazyColumn aus ui/BlattScroll.kt (keine Einfuhr aus Compose), sonst endet der Rollbereich in einem Blatt vor dem unteren Bildschirmrand",
            funde,
        )
    }

    @Test
    fun sheetFilesKeepNoOwnBottomInset() {
        val funde = sheetFiles().flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            eigenesInset.findAll(q.lex.code).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }
        DauerregelnHilfe.checkIt(
            "blatt-eigenes-inset",
            "Kein navigationBarsPadding, systemBarsPadding oder windowInsetsPadding im Blatt: Das Inset steht doppelt und schneidet unten einen Streifen ab. Abstand kommt aus LocalBlattUnten",
            funde,
        )
    }

    @Test
    fun sheetFrameAddsOnlyKeyboardAtBottom() {
        val q = DauerregelnHilfe.quelle("ui/BlattRahmen.kt").lex.code
        val start = q.indexOf("fun scrollingSheetInsets")
        assertTrue("scrollingSheetInsets fehlt", start > 0)
        val ende = q.indexOf("val LUFT_UNTEN", start)
        val rumpf = q.substring(start, ende)
        assertTrue("Rollende Blaetter: unten nur die Tastatur", rumpf.contains("WindowInsets.ime.only(WindowInsetsSides.Bottom)"))
        assertTrue("Rollende Blaetter: Navigationsleiste nicht als Rand", !rumpf.contains("navigationBars") && !rumpf.contains("safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)"))
        // The sheet stays behind the common wrapper: Material is only called there
        assertEquals(1, Regex("""androidx\.compose\.material3\.ModalBottomSheet\(""").findAll(q).count())
    }

    @Test
    fun sheetScrollKeepsPaddingInsideScrollArea() {
        val q = DauerregelnHilfe.quelle("ui/BlattScroll.kt").lex.code
        assertTrue("verticalScroll: Abstand nach dem Rollen", Regex("""grundVerticalScroll\([^)]*\)\.sheetBottomPadding\(\)""").containsMatchIn(q))
        assertTrue("LazyColumn: Abstand im contentPadding", q.contains("calculateBottomPadding() + unten"))
        assertTrue("Rollbereich meldet sich beim Blatt", q.contains("spur?.rollt = true"))
    }

    @Test
    fun scannerDetectsCustomInset() {
        assertTrue(eigenesInset.containsMatchIn("Column(Modifier.navigationBarsPadding())"))
        assertTrue(eigenesInset.containsMatchIn("x.windowInsetsPadding(WindowInsets.ime)"))
        assertTrue(einfuhr.containsMatchIn("import androidx.compose.foundation.verticalScroll\n"))
        assertTrue(!einfuhr.containsMatchIn("import androidx.compose.foundation.verticalScroll as grundScroll\n"))
    }
}
