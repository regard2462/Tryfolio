package app.tryfolio.bild

import androidx.compose.runtime.Composable
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Runde7bTexte
import org.junit.Test

/*
 * Accessibility and rendering of the small scenes without a reference image (the images belong to the scenes' image tests).
 * Checked in German and English, light and dark, at font scale 1.0 and 2.0 (WCAG 1.4.4, 200 percent):
 *   target size (A11Y-ZIEL-24, A11Y-ZIEL-48), labelling (A11Y-NAME), contrast from pixels (A11Y-KONTRAST, A11Y-KONTRAST-SYMBOL),
 *   clipping (TXT-ABSCHNEIDEN), word broken in the middle (TXT-WORTBRUCH), single character in the last line (TXT-WAISE).
 * The measurements are in BarrierefreiPruefer.kt, the rules in the project's design rules.
 *
 * Known findings are listed in app/src/test/resources/barrierefrei-bekannt.txt. The test fails on every new finding and
 * likewise when a known one is fixed (then delete the line). The images of the runs are under app/build/a11y/<Szene>/,
 * the findings with details under app/build/a11y/befunde/<Test>.txt.
 */
class BarrierefreiBildTest : BildTestBasis() {

    private fun runOnce(name: String, szene: String, mitUrteilen: Boolean = false, inhalt: @Composable () -> Unit) {
        val gefunden = ArrayList<String>()
        verify(varianten = Varianten.barrierefrei, inhalt = { inhalt() }) { v ->
            gefunden += accessibilityFindings(szene, v)
            if (mitUrteilen) gefunden += noInvestmentAdviceFindings(szene, v)
            saveCheckImage(szene, v)
        }
        finishAccessibilityRun(name, listOf(szene), gefunden)
    }

    @Test
    fun politicsTilesAndNetWorth() = runOnce("BarrierefreiPolitik", "politik") { Szenen.Politik() }

    @Test
    fun assessmentsInOverview() = runOnce("BarrierefreiSignale", "signale", mitUrteilen = true) { Szenen.Signale() }

    @Test
    fun assessmentsWithSpecialSentence() {
        val sonder = Widerspruch.Sonder(
            arten = setOf(Widerspruch.Art.VERLUSTJAHR), jahr = 2024, letzter = -120.0, median = 300.0, unterMedian = 1.4,
            abschreibungen = true, betriebsgewinn = true, vorjahre = 5,
        )
        runOnce("BarrierefreiSignaleSonder", "signale_sonder", mitUrteilen = true) { Szenen.Signale(sonder, Runde7bTexte.t("a.hinweis.ohneModelle")) }
    }

    @Test
    fun securityPageBar() = runOnce("BarrierefreiLeiste", "leiste") { Szenen.AllTradeBarScenes() }
}
