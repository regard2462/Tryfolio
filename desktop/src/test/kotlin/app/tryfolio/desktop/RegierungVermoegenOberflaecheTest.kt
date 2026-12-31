package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Wealth of the further government members (version 5.92) without a window: list of the government with office on its own
// line and „Vermoegen ueber …“ (wealth over …), page of a person with the wealth row expanded. Real data from the network;
// images and sequence (regierungvermoegen.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class RegierungVermoegenOberflaecheTest : RundgangBasis("regierungvermoegen.txt") {

    @Test
    fun governmentWealth() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("regierungvermoegen")
        val direkt = da(S.copyTitle)
        val kachel = if (direkt) S.copyTitle else S.more
        scrollToNode(kachel, S.investments)
        showTile(kachel)
        if (!direkt) { tapText(S.more); assertTrue(awaitText(S.copyTitle, ms = 5_000)) }
        tapText(S.copyTitle)
        assertTrue("Copytrading", awaitText(S.copyLatestTrades, ms = 60_000))
        tapText(S.copyGovernment)
        sleepMillis(120_000) { da(S.ogeTitel) }
        // The list reads the asset disclosures little by little, top ones first; the row contains non-breaking spaces
        val ueber = S.rgWealth(S.copyOver("")).trim().replace(' ', Char(0xA0))
        val gefunden = sleepMillis(900_000) { onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().size >= 4 }
        jotDown("Vermoegen in der Liste: $gefunden, Zeilen " + onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().size)
        timeOf(3000)
        takeShot("p9-1-regierung-vermoegen")
        // Page of the first person with wealth below the President
        val name = onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().drop(1).firstNotNullOfOrNull { n ->
            listOf("Michael Kratsios", "Scott Kupor", "Kevin Warsh", "Eric Ueland", "Sean McMaster", "Stephen Miller", "Lee Zeldin", "Arjun Mody").firstOrNull { da(it) }
        } ?: "Michael Kratsios"
        tapText(name)
        val zeile = sleepMillis(180_000) { da(S.ogeVmTitle("J", 2026)) || da(S.ogeVmTitle("A", 2025)) || da(S.ogeVmTitle("A", 2026)) }
        jotDown("Vermoegenszeile bei $name: $zeile")
        listOf(S.ogeVmTitle("J", 2026), S.ogeVmTitle("A", 2025), S.ogeVmTitle("A", 2026)).firstOrNull { da(it) }?.let { tapText(it) }
        timeOf(1500)
        jotDown("PDF-Zeile: " + da(S.pdfKurz))
        takeShot("p9-2-person-vermoegen")
        jotDown("fertig")
        c.endIt()
    }
}
