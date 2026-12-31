package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.ui.SheetSnapshotFrame
import app.tryfolio.ui.NewsFeedSheet
import org.junit.Test

/*
 * Tryfolio 0.86: sheet of a custom feed in the news with two made-up accesses. Each access has rename and
 * remove, below them is the field for a new address. The sheet is a window of its own and cannot be
 * drawn here, SheetSnapshotFrame is its shape. Without network, all data made up.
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
    fun feedSheetWithTwoAccesses() {
        val app = AppSzenen.createExport()
        try {
            val befunde = ArrayList<String>()
            capture(
                "blatt_news_feed_eigene", Varianten.seiten, befunde = befunde, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000,
            ) {
                Box(Modifier.fillMaxWidth().height(900.dp)) { NewsFeedSheet(app.state, feed, {}, {}, alsBlatt = false) }
            }
            finishAccessibilityRun("Seite_blatt_news_feed_eigene", emptyList(), befunde, false)
        } finally {
            app.closeIt()
        }
    }
}
