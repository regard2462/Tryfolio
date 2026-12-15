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
import app.tryfolio.ui.oeffnetWann
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Test

/*
 * 0.87: Statuszeile unter dem Kurs bei Handybreite 412 dp und normaler Schrift in einer Zeile, auch im laengsten Fall
 * ("Xetra Frankfurt öffnet Donnerstag 9:00"). Gleiche Schrift und Farbe wie in InstrumentScreen (bodySmall, onSurfaceVariant).
 */
class Statuszeile087BildTest : BildTestBasis() {

    private fun zeilen(l: Lang): List<String> {
        I18n.lang = l
        return listOf(
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", oeffnetWann(false, true, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", oeffnetWann(false, false, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.heimatZu", "Xetra Frankfurt", oeffnetWann(true, false, DayOfWeek.THURSDAY, "9:00")),
            Runde8bTexte.t("h.boerse", oeffnetWann(false, false, DayOfWeek.WEDNESDAY, "9:30")),
        )
    }

    @Test
    fun statuszeileEinzeilig() {
        aufnehmen(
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
                zeilen(v.lang).forEachIndexed { i, t ->
                    Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("zeile$i").padding(top = 2.dp))
                }
            }
        }
    }
}
