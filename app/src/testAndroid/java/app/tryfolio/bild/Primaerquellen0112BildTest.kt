package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.PrimaerTexte
import app.tryfolio.market.Primaerquellen
import app.tryfolio.secVolltext
import app.tryfolio.ui.BlattBildRahmen
import app.tryfolio.ui.PrimaerquellenInhalt
import app.tryfolio.ui.primaerSucher
import org.junit.After
import org.junit.Test

/*
 * Tryfolio 0.86: Stichwortsuche in den SEC-Meldungen im Blatt der Quartalszahlen, mit erfundenen Antworten statt des Abrufs.
 * Stichwort eintippen und Suchen antippen, dann steht das Ergebnis da. Ohne Netz.
 */
class Primaerquellen0112BildTest : BildTestBasis() {

    @After
    fun zuruecksetzen() {
        primaerSucher = { s, c, w -> s.secVolltext(c, w) }
    }

    private fun t(form: String, datum: String, titel: String, adresse: String, ausschnitt: String = "") = Primaerquellen.Treffer(form, datum, titel, adresse, ausschnitt)

    private fun blatt(szene: String, antwort: Primaerquellen.Ergebnis, wort: String = "supply chain") {
        primaerSucher = { _, _, _ -> antwort }
        val app = AppSzenen.erzeugen()
        try {
            val befunde = ArrayList<String>()
            aufnehmen(
                szene, Varianten.seiten, befunde = befunde, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000,
                nachher = {
                    compose.onNode(hasSetTextAction(), useUnmergedTree = true).performTextInput(wort)
                    compose.onNodeWithText(PrimaerTexte.t("pq.suchen"), useUnmergedTree = true).performClick()
                    compose.waitForIdle()
                },
            ) {
                Box(Modifier.fillMaxWidth().height(900.dp)) { BlattBildRahmen { PrimaerquellenInhalt(app.state, "Beispiel AG", "BSP", "1234567") } }
            }
            barrierefreiAbschliessen("Seite_$szene", emptyList(), befunde, false)
        } finally {
            app.schliessen()
        }
    }

    @Test
    fun treffer() {
        val liste = listOf(
            t("10-K", "2026-02-12", "Annual report", "https://www.sec.gov/Archives/edgar/data/1234567/1/a.htm"),
            t("8-K", "2026-05-02", "Press release of the first quarter with a long title that wraps at word boundaries", "https://www.sec.gov/Archives/edgar/data/1234567/2/b.htm"),
            t("10-Q", "2025-11-05", "bsp-20250930.htm", "https://www.sec.gov/Archives/edgar/data/1234567/3/c.htm"),
            t("8-K", "2025-08-01", "EXHIBIT 99.1", "https://www.sec.gov/Archives/edgar/data/1234567/4/d.htm"),
        )
        blatt("blatt_primaerquellen_treffer", Primaerquellen.Ergebnis(Primaerquellen.Status.OK, 200, Primaerquellen.Seite(liste, 34)))
    }

    @Test
    fun ohneTreffer() {
        blatt("blatt_primaerquellen_leer", Primaerquellen.Ergebnis(Primaerquellen.Status.OK, 200, Primaerquellen.Seite(emptyList(), 0)), "zzzxq")
    }

    @Test
    fun gesperrt() {
        blatt("blatt_primaerquellen_403", Primaerquellen.Ergebnis(Primaerquellen.Status.GESPERRT, 403))
    }
}
