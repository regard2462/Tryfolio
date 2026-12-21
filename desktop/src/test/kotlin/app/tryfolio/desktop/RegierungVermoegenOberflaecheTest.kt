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
    fun vermoegenRegierung() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("regierungvermoegen")
        val direkt = da(S.copyTitle)
        val kachel = if (direkt) S.copyTitle else S.more
        rolleZu(kachel, S.investments)
        kachelZeigen(kachel)
        if (!direkt) { tippe(S.more); assertTrue(warteText(S.copyTitle, ms = 5_000)) }
        tippe(S.copyTitle)
        assertTrue("Copytrading", warteText(S.copyLatestTrades, ms = 60_000))
        tippe(S.copyGovernment)
        warte(120_000) { da(S.ogeTitel) }
        // The list reads the asset disclosures little by little, top ones first; the row contains non-breaking spaces
        val ueber = S.rgVermoegen(S.copyOver("")).trim().replace(' ', Char(0xA0))
        val gefunden = warte(900_000) { onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().size >= 4 }
        notiere("Vermoegen in der Liste: $gefunden, Zeilen " + onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().size)
        zeit(3000)
        foto("p9-1-regierung-vermoegen")
        // Page of the first person with wealth below the President
        val name = onAllNodesWithText(ueber, substring = true).fetchSemanticsNodes().drop(1).firstNotNullOfOrNull { n ->
            listOf("Michael Kratsios", "Scott Kupor", "Kevin Warsh", "Eric Ueland", "Sean McMaster", "Stephen Miller", "Lee Zeldin", "Arjun Mody").firstOrNull { da(it) }
        } ?: "Michael Kratsios"
        tippe(name)
        val zeile = warte(180_000) { da(S.ogeVmTitel("J", 2026)) || da(S.ogeVmTitel("A", 2025)) || da(S.ogeVmTitel("A", 2026)) }
        notiere("Vermoegenszeile bei $name: $zeile")
        listOf(S.ogeVmTitel("J", 2026), S.ogeVmTitel("A", 2025), S.ogeVmTitel("A", 2026)).firstOrNull { da(it) }?.let { tippe(it) }
        zeit(1500)
        notiere("PDF-Zeile: " + da(S.pdfKurz))
        foto("p9-2-person-vermoegen")
        notiere("fertig")
        c.beenden()
    }
}
