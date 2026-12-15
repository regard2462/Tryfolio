package app.tryfolio.bild

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.tryfolio.ui.Ebene
import app.tryfolio.ui.LocalEbene
import app.tryfolio.ui.ModalBottomSheet
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.WiederkehrBlatt
import org.junit.Test

/*
 * Rueckkehr der Blaetter. Ein Blatt, aus dem eine Seite geoeffnet wird (Laenderblatt der Standorte, Kantenblatt der
 * Verflechtungen), schliesst sich und steht nach dem Zurueck wieder da. Ein Blatt, aus dem ein weiteres Blatt kommt
 * (Werkzeug und Kaufmaske, Sammelblatt und Artikel, Quellen und Feed-Editor), bleibt darunter stehen.
 */
@OptIn(ExperimentalMaterial3Api::class)
class WiederkehrBlattBildTest : BildTestBasis() {

    private fun weiter() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    @Test fun blattKommtNachDerSeiteWieder() {
        var frei by mutableStateOf(true)
        var offen by mutableStateOf(true)
        compose.setContent {
            TryfolioTheme(dark = false) {
                val ebene = remember { Ebene(frei = { frei }, aufgedeckt = { false }, bilder = mutableStateMapOf()) }
                CompositionLocalProvider(LocalEbene provides ebene) {
                    if (offen) WiederkehrBlatt("test") { w ->
                        ModalBottomSheet(onDismissRequest = { w.vergessen(); offen = false }) {
                            Text("Blattinhalt")
                            Text("Aktie oeffnen", Modifier.clickable { w.verlassen(); frei = false })
                        }
                    }
                }
            }
        }
        weiter()
        compose.onNodeWithText("Blattinhalt").assertIsDisplayed()
        compose.onNodeWithText("Aktie oeffnen").performClick()
        weiter()
        compose.onNodeWithText("Blattinhalt").assertDoesNotExist()
        // Die Seite ist wieder frei: das Blatt steht da
        frei = true
        weiter()
        compose.onNodeWithText("Blattinhalt").assertIsDisplayed()
    }

    @Test fun zweitesBlattLiegtUeberDemErstenUndLaesstEsStehen() {
        var oben by mutableStateOf(false)
        compose.setContent {
            TryfolioTheme(dark = false) {
                ModalBottomSheet(onDismissRequest = {}) {
                    Column {
                        Text("Unteres Blatt")
                        Text("Weiteres oeffnen", Modifier.clickable { oben = true })
                    }
                }
                if (oben) ModalBottomSheet(onDismissRequest = { oben = false }) { Text("Oberes Blatt") }
            }
        }
        weiter()
        compose.onNodeWithText("Weiteres oeffnen").performClick()
        weiter()
        compose.onNodeWithText("Oberes Blatt").assertIsDisplayed()
        oben = false
        weiter()
        compose.onNodeWithText("Unteres Blatt").assertIsDisplayed()
    }
}
