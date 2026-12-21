package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.ui.LadeGeruest
import app.tryfolio.ui.PlatzhalterZeile
import app.tryfolio.ui.SignaleAnzeige
import org.junit.Test

/*
 * Tryfolio 0.86: state "security page loading". Assessments with label and placeholder chips, below them the skeletons
 * of the data-dependent sections and the placeholder rows of a list. SignaleBildTest shows the counterpart "loaded".
 * Made-up texts, without network, German and English, light and dark, font scale 1.0 and 1.3.
 */
class Fassung0112LaedtBildTest : BildTestBasis() {

    @Test
    fun wertpapierseiteLaedt() {
        aufnehmen("seite_laedt", Varianten.alle) {
            Column {
                SignaleAnzeige(emptyList(), null, null, Quelle.values().toList())
                LadeGeruest("a", "Bewertung nach Modellen", 120.dp, frist = Long.MAX_VALUE) { }
                LadeGeruest("b", "Ereignisse", 150.dp, frist = Long.MAX_VALUE) { }
                Text("Größte Bewegungen")
                repeat(3) { PlatzhalterZeile(trenner = it > 0, mitUnterzeile = false) }
            }
        }
    }
}
