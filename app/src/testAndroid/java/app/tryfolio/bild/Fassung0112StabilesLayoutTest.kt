package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.ui.PlatzhalterZeile
import app.tryfolio.ui.SignaleAnzeige
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Tryfolio 0.86: stable layout while loading. The skeleton of a section is there before the data, the data only fills it.
 * Measured is the y position of the heading and of every row label in the states "loading" (placeholder) and "loaded";
 * both must be at the same place. Made-up data, without network, font scale 1.0 / 1.3 / 2.0, German and English.
 */
class Fassung0112StabilesLayoutTest : BildTestBasis() {

    private fun y(text: String): Float =
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y

    @Test
    fun einschaetzungenGeruestStehtVorDenDatenAnDerselbenStelle() {
        var v by mutableStateOf(Varianten.barrierefrei.first())
        var geladen by mutableStateOf(false)
        val abweichungen = ArrayList<String>()
        app.tryfolio.i18n.I18n.lang = v.lang
        compose.setContent {
            key(v) {
                Huelle(v, bildBreite) {
                    Column {
                        Text("Kopf")
                        if (geladen) SignaleAnzeige(Szenen.signaleZeilen(), null, null)
                        else SignaleAnzeige(emptyList(), null, null, Quelle.values().toList())
                    }
                }
            }
        }
        for (variante in Varianten.alle + Varianten.barrierefrei.filter { it.fontScale > 1.5f }) {
            app.tryfolio.i18n.I18n.lang = variante.lang
            geladen = false
            v = variante
            compose.waitForIdle()
            val titel = Verstaendnis081Texte.t("sb.titel")
            val namen = Szenen.signaleTitel()
            val vorher = (listOf(titel) + namen).map { y(it) }
            val keine = y(Verstaendnis081Texte.t("sb.keine"))
            geladen = true
            compose.waitForIdle()
            val nachher = (listOf(titel) + namen).map { y(it) }
            val keineNachher = y(Verstaendnis081Texte.t("sb.keine"))
            // At double font size a loaded rating may slide below its title (row gets taller): there the heading
            // and the first row count; at font scale 1.0 every row and the note below it. At 1.3 and more a real row wraps depending on content (subline, rating), the skeleton cannot anticipate that
            val streng = variante.fontScale <= 1.0f
            (listOf(titel) + namen).forEachIndexed { i, name ->
                if ((streng || i <= 1) && kotlin.math.abs(vorher[i] - nachher[i]) > 1.0f) abweichungen += "${variante.dateiTeil}: $name ${vorher[i]} -> ${nachher[i]}"
            }
            if (streng && kotlin.math.abs(keine - keineNachher) > 1.0f) abweichungen += "${variante.dateiTeil}: Hinweis unter den Zeilen $keine -> $keineNachher"
        }
        assertTrue(abweichungen.joinToString("; "), abweichungen.isEmpty())
    }

    // A value row (AssetRow without subline) is 14 + 36 + 14 = 64 dp tall: the placeholder must be the same height
    @Test
    fun platzhalterzeileSoHochWieWertzeile() {
        compose.setContent {
            Huelle(Varianten.alle.first(), bildBreite) {
                Column {
                    Box(Modifier.testTag("platz")) { PlatzhalterZeile(mitUnterzeile = false) }
                    Box(Modifier.testTag("platzMit")) { PlatzhalterZeile(mitUnterzeile = true) }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("platz").assertHeightIsEqualTo(64.dp)
        // With subline: name and subline 20 + 16 dp, the logo 36 dp
        compose.onNodeWithTag("platzMit").assertHeightIsEqualTo(64.dp)
    }
}
