package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde8bTexte
import app.tryfolio.data.Lang
import app.tryfolio.ui.opensWhenText
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Test

/*
 * 0.87: status line below the price at a phone width of 412 dp and normal font on one line, even in the longest case
 * ("Xetra Frankfurt öffnet Donnerstag 9:00"). Same font and colour as in InstrumentScreen (bodySmall, onSurfaceVariant).
 */
class Statuszeile087BildTest : BildTestBasis() {

    private fun linesFor(l: Lang): List<String> {
        I18n.lang = l
        return listOf(
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", opensWhenText(false, true, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", opensWhenText(false, false, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", opensWhenText(true, false, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.boerse", opensWhenText(false, false, DayOfWeek.WEDNESDAY, "9:30")),
        )
    }

    @Test
    fun statusRowSingleLine() {
        capture(
            "statuszeile087", varianten = Varianten.alle.filter { it.fontScale == 1.0f }, breite = 412.dp,
            nachher = { v ->
                for (i in 0 until 4) {
                    val r = ArrayList<TextLayoutResult>()
                    compose.onNodeWithTag("zeile$i").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(r)
                    assertEquals("Zeile $i (${v.dateiTeil}) einzeilig", 1, r.first().lineCount)
                }
            },
        ) { v ->
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                linesFor(v.lang).forEachIndexed { i, t ->
                    Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("zeile$i").padding(top = 2.dp))
                }
            }
        }
    }
}
