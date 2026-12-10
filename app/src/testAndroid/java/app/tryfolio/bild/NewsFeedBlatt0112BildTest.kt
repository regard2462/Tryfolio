package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.ui.BlattBildRahmen
import app.tryfolio.ui.NewsFeedBlatt
import org.junit.Test

/*
 * Tryfolio 0.86: Blatt eines eigenen Feeds in den Nachrichten mit zwei erfundenen Zugaengen. Jeder Zugang hat Umbenennen und
 * Entfernen, darunter steht das Feld fuer eine neue Adresse. Das Blatt ist ein eigenes Fenster und laesst sich hier nicht
 * zeichnen, BlattBildRahmen ist seine Form. Ohne Netz, alle Daten erfunden.
 */
class NewsFeedBlatt0112BildTest : BildTestBasis() {

    private val feed = EigenerFeed.Feed(
        kennung = "bild1",
        name = "Meine Lesezeichen",
        quellen = emptyList(),
        zugaenge = listOf(
            EigenerFeed.Zugang("Beispiel Wochenblatt", "https://beispiel-wochenblatt.test/feeds/wirtschaft/aktuell.xml"),
            EigenerFeed.Zugang("Erfundener Newsletter zu Anleihen und Zinsen", "https://beispiel-newsletter.test/feed"),
        ),
        melden = true,
    )

    @Test
    fun feedBlattMitZweiZugaengen() {
        val app = AppSzenen.erzeugen()
        try {
            val befunde = ArrayList<String>()
            aufnehmen(
                "blatt_news_feed_eigene", Varianten.seiten, befunde = befunde, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000,
            ) {
                Box(Modifier.fillMaxWidth().height(900.dp)) { NewsFeedBlatt(app.state, feed, {}, {}, alsBlatt = false) }
            }
            barrierefreiAbschliessen("Seite_blatt_news_feed_eigene", emptyList(), befunde, false)
        } finally {
            app.schliessen()
        }
    }
}
