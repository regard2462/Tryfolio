package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.market.WikiArtikel
import app.tryfolio.ui.WikiArticleContent
import org.junit.Test

/*
 * Tryfolio 0.86: sheet of the Wikipedia article (a sheet of its own instead of expanding in the security page): article with subheadings,
 * source appendix and "Im Browser lesen" (read in browser), while loading, after a load error. Content without a window, made-up article, without network.
 */
class WikiBlatt0112BildTest : BildTestBasis() {

    private val auszug = "Die Beispiel AG ist ein erfundenes, börsennotiertes Unternehmen mit Sitz in Musterstadt. Sie betreibt einen weltweiten " +
        "Onlinehandel, stellt Werkzeuge her und bietet Rechenleistung für Firmenkunden an. Gegründet wurde sie 1901 in einer Garage, heute " +
        "beschäftigt sie rund viertausend Mitarbeiter an dreißig Standorten in vielen Ländern der Erde. Der Umsatz stammt etwa zur Hälfte aus dem Handel."
    private val artikel = WikiArtikel.Artikel(
        "de", "Beispiel AG",
        listOf(
            WikiArtikel.Abschnitt(0, "", listOf(auszug, "Der Name geht auf den Gründer Erika Muster zurück.")),
            WikiArtikel.Abschnitt(1, "Geschichte", listOf("Gegründet wurde das Unternehmen im Jahr 1901 in einer Garage. In den folgenden Jahrzehnten wuchs der Betrieb stetig und eröffnete weitere Werke.")),
            WikiArtikel.Abschnitt(2, "Nachkriegszeit", listOf("Nach dem Krieg baute die Firma ein zweites Werk und stellte neue Maschinen auf, die den Absatz verdoppelten.")),
            WikiArtikel.Abschnitt(1, "Produkte", listOf("Werkzeuge, Rechenleistung und ein Onlineportal für Handwerker bilden die drei Säulen des Angebots.")),
        ),
    )
    private val url = "https://de.wikipedia.org/wiki/Beispiel_AG"


    private fun wikiSheetScene(name: String, ergebnis: WikiArtikel.Ergebnis?, haengt: Boolean = false) {
        capture(name, Varianten.seiten.take(1) + Varianten.seiten.filter { it.fontScale == 2.0f } + Varianten.seiten.filter { it.lang.code == "en" }, stabil = false) { _ ->
            Column {
                Box(Modifier.height(1100.dp)) {
                    WikiArticleContent(
                        url = url,
                        laden = { _, _ -> if (haengt) kotlinx.coroutines.awaitCancellation() else ergebnis ?: WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ) },
                        onBrowser = {},
                    )
                }
            }
        }
    }

    @Test fun wikiArticleSourceLink() = wikiSheetScene("WikiBlatt0112Artikel", WikiArtikel.Ergebnis(artikel, WikiArtikel.Fehler.KEINER))

    @Test fun isRefreshRunning() = wikiSheetScene("WikiBlatt0112Laedt", null, haengt = true)

    @Test fun fehler() = wikiSheetScene("WikiBlatt0112Fehler", WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ))
}
