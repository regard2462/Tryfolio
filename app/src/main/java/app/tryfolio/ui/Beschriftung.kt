package app.tryfolio.ui

import androidx.compose.material3.LocalTextStyle
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign

// Labels in tiles, grids and table headers (5.96): wrap only between words, never in the middle of a word.
// Stages: 0 text with non-breaking spaces, 1 raw text if stage 0 tears a word apart; never hyphenation.
// Only the final stage is drawn.
@Composable
fun Beschriftung(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) {
    var stufe by remember(text) { mutableStateOf(0) }
    var fertig by remember(text) { mutableStateOf(false) }
    // Width for which the stage applies; with a different width the check starts over
    val fuerBreite = remember(text) { IntArray(1) { -1 } }
    val inhalt = remember(text, stufe) { if (stufe == 0) beschriftungsText(text) else text }
    Text(
        inhalt,
        modifier = modifier.drawWithContent { if (fertig) drawContent() },
        style = style.copy(
            hyphens = Hyphens.None,
            lineBreak = LineBreak.Heading,
        ),
        color = color,
        textAlign = textAlign,
        onTextLayout = { r ->
            val breite = r.layoutInput.constraints.maxWidth
            var pruefen = !fertig
            if (breite != fuerBreite[0]) {
                fuerBreite[0] = breite
                fertig = false
                // With a higher stage a new layout with stage 0 follows, the check happens there
                pruefen = stufe == 0
                stufe = 0
            }
            if (pruefen) {
                val imWort = (0 until r.lineCount - 1).any { i ->
                    val e = r.getLineEnd(i)
                    e in 1 until inhalt.length && inhalt[e - 1].isLetterOrDigit() && inhalt[e].isLetterOrDigit()
                }
                // Without non-breaking spaces stage 1 equals stage 0, then it stays at stage 0,
                // otherwise nothing would change and there would be no new layout
                if (imWort && stufe == 0 && inhalt != text) stufe = 1 else fertig = true
            }
        },
    )
}

private val ZAHL_UND_WORT = Regex("([0-9]) (?=[A-Za-zÄÖÜäöüß])")

// Non-breaking spaces keep number and unit („12 Monate“) as well as „S&P 500“ together when wrapping.
internal fun beschriftungsText(text: String): String =
    text
        .replace(ZAHL_UND_WORT, "\$1\u00A0")
        .replace("S&P 500", "S&P\u00A0500")
