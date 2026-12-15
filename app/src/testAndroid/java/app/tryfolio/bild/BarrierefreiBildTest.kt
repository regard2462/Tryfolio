package app.tryfolio.bild

import androidx.compose.runtime.Composable
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Runde7bTexte
import org.junit.Test

/*
 * Barrierefreiheit und Darstellung der kleinen Szenen ohne Referenzbild (die Bilder liegen bei den Bildtests der Szenen).
 * Geprueft wird in Deutsch und Englisch, hell und dunkel, bei Schriftgroesse 1,0 und 2,0 (WCAG 1.4.4, 200 Prozent):
 *   Zielgroesse (A11Y-ZIEL-24, A11Y-ZIEL-48), Beschriftung (A11Y-NAME), Kontrast aus Pixeln (A11Y-KONTRAST, A11Y-KONTRAST-SYMBOL),
 *   Abschneiden (TXT-ABSCHNEIDEN), Wort mitten getrennt (TXT-WORTBRUCH), einzelnes Zeichen in der letzten Zeile (TXT-WAISE).
 * Die Messungen stehen in BarrierefreiPruefer.kt, die Regeln in den Designregeln des Projekts.
 *
 * Bekannte Befunde stehen in app/src/test/resources/barrierefrei-bekannt.txt. Der Test scheitert bei jedem neuen Befund und
 * ebenso, wenn ein bekannter behoben ist (dann die Zeile streichen). Die Bilder der Lauefe liegen unter app/build/a11y/<Szene>/,
 * die Befunde mit Einzelheiten unter app/build/a11y/befunde/<Test>.txt.
 */
class BarrierefreiBildTest : BildTestBasis() {

    private fun lauf(name: String, szene: String, mitUrteilen: Boolean = false, inhalt: @Composable () -> Unit) {
        val gefunden = ArrayList<String>()
        pruefen(varianten = Varianten.barrierefrei, inhalt = { inhalt() }) { v ->
            gefunden += barrierefreiheit(szene, v)
            if (mitUrteilen) gefunden += hinweisKeineAnlageberatung(szene, v)
            pruefBildSpeichern(szene, v)
        }
        barrierefreiAbschliessen(name, listOf(szene), gefunden)
    }

    @Test
    fun politikKachelnUndVermoegen() = lauf("BarrierefreiPolitik", "politik") { Szenen.Politik() }

    @Test
    fun einschaetzungenImUeberblick() = lauf("BarrierefreiSignale", "signale", mitUrteilen = true) { Szenen.Signale() }

    @Test
    fun einschaetzungenMitSondersatz() {
        val sonder = Widerspruch.Sonder(
            arten = setOf(Widerspruch.Art.VERLUSTJAHR), jahr = 2024, letzter = -120.0, median = 300.0, unterMedian = 1.4,
            abschreibungen = true, betriebsgewinn = true, vorjahre = 5,
        )
        lauf("BarrierefreiSignaleSonder", "signale_sonder", mitUrteilen = true) { Szenen.Signale(sonder, Runde7bTexte.t("a.hinweis.ohneModelle")) }
    }

    @Test
    fun leisteDerWertpapierseite() = lauf("BarrierefreiLeiste", "leiste") { Szenen.LeisteAlle() }
}
