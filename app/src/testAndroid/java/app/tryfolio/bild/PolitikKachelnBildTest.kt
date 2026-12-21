package app.tryfolio.bild

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import app.tryfolio.i18n.S
import org.junit.Test

/*
 * Tiles of the person page of a member of parliament (politician page, CopytradingScreen.Kennzahlen): filings and trades,
 * „Tage bis zur Meldung“ and „Spaet, > 45 Tage“, below them the asset disclosure with assets and debts.
 * Made-up person and fixed numbers (Szenen.Politik).
 */
class PolitikKachelnBildTest : BildTestBasis() {

    @Test
    fun kachelnUndVermoegenZugeklappt() {
        aufnehmen("politik_kacheln") { Szenen.Politik() }
    }

    @Test
    fun vermoegenAufgeklappt() {
        aufnehmen(
            "politik_vermoegen_auf",
            nachher = { compose.onAllNodesWithText(S.vmTitel(Szenen.vermoegen.j)).onFirst().performClick() },
        ) { Szenen.Politik() }
    }
}
