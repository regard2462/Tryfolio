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
 * Tryfolio 0.86: Zustand "Wertpapierseite lädt". Einschätzungen mit Beschriftung und Platzhalter-Chips, darunter die Gerüste
 * der datenabhängigen Abschnitte und die Platzhalterzeilen einer Liste. Das Gegenstück "geladen" zeigt SignaleBildTest.
 * Erfundene Texte, ohne Netz, Deutsch und Englisch, hell und dunkel, Schrift 1,0 und 1,3.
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
