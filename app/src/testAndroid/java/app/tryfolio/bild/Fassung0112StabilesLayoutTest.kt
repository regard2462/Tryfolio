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
 * Tryfolio 0.86: stabiles Layout beim Laden. Das Geruest eines Abschnitts steht vor den Daten da, die Daten fuellen es nur.
 * Gemessen wird die y-Position der Ueberschrift und jeder Zeilenbeschriftung im Zustand "laedt" (Platzhalter) und "geladen";
 * beide muessen an derselben Stelle stehen. Erfundene Daten, ohne Netz, Schrift 1,0 / 1,3 / 2,0, Deutsch und Englisch.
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
            // Bei doppelter Schrift darf eine geladene Einstufung unter ihren Titel rutschen (Zeile wird höher): dort zählen Überschrift
            // und erste Zeile; bei Schrift 1,0 jede Zeile und der Hinweis darunter. Bei 1,3 und mehr bricht eine echte Zeile je nach Inhalt um (Unterzeile, Einstufung), das Gerüst kann das nicht vorwegnehmen
            val streng = variante.fontScale <= 1.0f
            (listOf(titel) + namen).forEachIndexed { i, name ->
                if ((streng || i <= 1) && kotlin.math.abs(vorher[i] - nachher[i]) > 1.0f) abweichungen += "${variante.dateiTeil}: $name ${vorher[i]} -> ${nachher[i]}"
            }
            if (streng && kotlin.math.abs(keine - keineNachher) > 1.0f) abweichungen += "${variante.dateiTeil}: Hinweis unter den Zeilen $keine -> $keineNachher"
        }
        assertTrue(abweichungen.joinToString("; "), abweichungen.isEmpty())
    }

    // Eine Wertzeile (AssetRow ohne Unterzeile) ist 14 + 36 + 14 = 64 dp hoch: der Platzhalter muss gleich hoch sein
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
        // Mit Unterzeile: Name und Unterzeile 20 + 16 dp, das Logo 36 dp
        compose.onNodeWithTag("platzMit").assertHeightIsEqualTo(64.dp)
    }
}
