package app.tryfolio.bild

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import app.tryfolio.i18n.S
import org.junit.Test

/*
 * Kacheln der Personenseite eines Abgeordneten (Politiker-Seite, CopytradingScreen.Kennzahlen): Meldungen und Geschaefte,
 * „Tage bis zur Meldung“ und „Spaet, > 45 Tage“, darunter die Vermoegensmeldung mit Vermoegenswerten und Schulden.
 * Erfundene Person und feste Zahlen (Szenen.Politik).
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
