package app.tryfolio.bild

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Range
import app.tryfolio.i18n.S
import app.tryfolio.ui.PortfolioHeaderValue
import app.tryfolio.ui.Fmt
import org.junit.Test

/*
 * Header of the start page: title bar „Portfolio | Cash“ with profile circle (in HomeScreen connected to the pager, here
 * rebuilt with the same dimensions, without the profile circle) and portfolio value with change and the line below (PortfolioHeaderValue, extracted
 * from HomeScreen). Made-up values.
 */
class HomeKopfBildTest : BildTestBasis() {

    @Composable
    private fun HomeTitleRowScene() {
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(S.portfolio, style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface), modifier = Modifier.heightIn(min = 48.dp).padding(top = 8.dp))
                Spacer(Modifier.width(16.dp))
                BasicText(S.cash, style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant), modifier = Modifier.heightIn(min = 48.dp).padding(top = 8.dp))
            }
        }
    }

    @Composable
    private fun Inhalt() {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeTitleRowScene()
            // Profit of the day
            PortfolioHeaderValue(
                wertText = Fmt.money(12480.55), aenderung = 163.2, aenderungText = Fmt.pct(1.32), aenderungFarbig = false, tippbar = true,
                untertitel = S.rangeCaption(Range.D1), onWechsel = {},
            )
            // Loss, large sum, long line below (exchange rate and data status)
            PortfolioHeaderValue(
                wertText = Fmt.money(1234567.89), aenderung = -2481.0, aenderungText = Fmt.pct(0.2), aenderungFarbig = false, tippbar = true,
                untertitel = S.rangeCaption(Range.D1) + "  " + S.fxRate("EUR", "USD", Fmt.num(1.0845, 4)) + "  " + S.rangeCaption(Range.M1),
                onWechsel = {},
            )
            // Amounts hidden
            PortfolioHeaderValue(
                wertText = "•••••• " + Fmt.symbol, aenderung = 163.2, aenderungText = "••••", aenderungFarbig = false, tippbar = true,
                untertitel = S.rangeCaption(Range.D1), onWechsel = {},
            )
        }
    }

    @Test
    fun homeHeader() {
        val befunde = ArrayList<String>()
        capture("home_kopf", befunde = befunde) { Inhalt() }
        finishAccessibilityRun("BildHomeKopf", listOf("home_kopf"), befunde)
    }
}
