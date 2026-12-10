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
 * Tryfolio 0.88: Abweichungsmarke an einer Kennzahl der Finanzen, wenn der Import mit eigenem Schluessel vom SEC-Wert abweicht.
 * Erfundene Zahlen und eine erfundene Meldung statt der Abrufe (kein Schluessel, keine SEC-Kontaktadresse, kein Netz). Zeigt Zeile mit
 * Marke, aufgeklappt mit beiden Werten und der Quelle, und eine Zeile ohne Marke daneben. Deutsch und Englisch, hell und dunkel.
 */
class Abweichung0712BildTest : BildTestBasis() {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    private val abweichung = QuellenAbweichung.Abweichung(
        feld = "umsatz", ende = tag("2024-09-28"), jahr = true, eigen = 428_000_000_000.0, sec = 391_035_000_000.0,
        prozent = (428_000_000_000.0 - 391_035_000_000.0) / 391_035_000_000.0 * 100.0, einheit = "USD", anbieter = "Financial Modeling Prep",
        q = FaktQuelle("10-K", tag("2023-10-01"), tag("2024-09-28"), tag("2024-11-01"), "0000000000-24-000001"), neugefasst = false,
    )

    private val umr = SeitenWaehrung("USD", emptyMap())

    @Test
    fun markeZu() {
        aufnehmen("Abweichung0712Zu", Varianten.seiten, bildFuer = { it in Varianten.seitenMitBild }, stabil = true) { v ->
            Column {
                SectionHeader(S.income)
                GrowthRow(
                    S.revenue, 428_000_000_000.0, 0.031 * 100, "USD", umr, S.kennzahlErklaerung(S.revenue) ?: S.finErklaerung(S.revenue),
                    400_000_000_000.0, abweichung = abweichung, cik = "1",
                )
                GrowthRow(S.grossProfit, 180_000_000_000.0, 5.0, "USD", umr, S.kennzahlErklaerung(S.grossProfit) ?: S.finErklaerung(S.grossProfit), 171_000_000_000.0)
            }
        }
    }

    @Test
    fun markeAuf() {
        val erwartet = ArrayList<String>()
        aufnehmen(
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
                    S.revenue, 428_000_000_000.0, 0.031 * 100, "USD", umr, S.kennzahlErklaerung(S.revenue) ?: S.finErklaerung(S.revenue),
                    400_000_000_000.0, abweichung = abweichung, cik = "1",
                )
                GrowthRow(S.grossProfit, 180_000_000_000.0, 5.0, "USD", umr, S.kennzahlErklaerung(S.grossProfit) ?: S.finErklaerung(S.grossProfit), 171_000_000_000.0)
            }
        }
        org.junit.Assert.assertTrue(erwartet.joinToString(), erwartet.isEmpty())
    }
}
