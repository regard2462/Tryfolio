package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import app.tryfolio.data.Lang
import app.tryfolio.engine.FaktQuelle
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.i18n.Basis0712Texte
import app.tryfolio.i18n.S
import app.tryfolio.ui.GrowthRow
import app.tryfolio.ui.SectionHeader
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Test
import java.time.LocalDate

/*
 * Tryfolio 0.88: deviation mark on a metric of the financials when the import with the user's own key deviates from the SEC value.
 * Made-up numbers and a made-up filing instead of fetches (no key, no SEC contact address, no network). Shows a row with
 * the mark, expanded with both values and the source, and a row without the mark next to it. German and English, light and dark.
 */
class Abweichung0712BildTest : BildTestBasis() {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    private val abweichung = QuellenAbweichung.Abweichung(
        feld = "umsatz", ende = dayOf("2024-09-28"), jahr = true, eigen = 428_000_000_000.0, sec = 391_035_000_000.0,
        prozent = (428_000_000_000.0 - 391_035_000_000.0) / 391_035_000_000.0 * 100.0, einheit = "USD", anbieter = "Financial Modeling Prep",
        q = FaktQuelle("10-K", dayOf("2023-10-01"), dayOf("2024-09-28"), dayOf("2024-11-01"), "0000000000-24-000001"), neugefasst = false,
    )

    private val umr = SeitenWaehrung("USD", emptyMap())

    @Test
    fun checkMarkerClosed() {
        capture("Abweichung0712Zu", Varianten.seiten, bildFuer = { it in Varianten.seitenMitBild }, stabil = true) { v ->
            Column {
                SectionHeader(S.income)
                GrowthRow(
                    S.revenue, 428_000_000_000.0, 0.031 * 100, "USD", umr, S.metricExplanation(S.revenue) ?: S.finExplanation(S.revenue),
                    400_000_000_000.0, abweichung = abweichung, cik = "1",
                )
                GrowthRow(S.grossProfit, 180_000_000_000.0, 5.0, "USD", umr, S.metricExplanation(S.grossProfit) ?: S.finExplanation(S.grossProfit), 171_000_000_000.0)
            }
        }
    }

    @Test
    fun checkMarkerOpen() {
        val erwartet = ArrayList<String>()
        capture(
            "Abweichung0712Auf", Varianten.seiten, bildFuer = { it in Varianten.seitenMitBild }, stabil = true,
            nachher = { v ->
                compose.onAllNodesWithText(S.revenue)[0].performClick()
                compose.waitForIdle()
                val de = v.lang == Lang.DE
                val titel = Basis0712Texte.text(de, "abw.eigen")
                if (compose.onAllNodesWithText(titel).fetchSemanticsNodes().isEmpty()) erwartet += "Zeile Eigener Import fehlt ${v.dateiTeil}"
            },
        ) { v ->
            Column {
                SectionHeader(S.income)
                GrowthRow(
                    S.revenue, 428_000_000_000.0, 0.031 * 100, "USD", umr, S.metricExplanation(S.revenue) ?: S.finExplanation(S.revenue),
                    400_000_000_000.0, abweichung = abweichung, cik = "1",
                )
                GrowthRow(S.grossProfit, 180_000_000_000.0, 5.0, "USD", umr, S.metricExplanation(S.grossProfit) ?: S.finExplanation(S.grossProfit), 171_000_000_000.0)
            }
        }
        org.junit.Assert.assertTrue(erwartet.joinToString(), erwartet.isEmpty())
    }
}
