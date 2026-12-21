package app.tryfolio.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

// Show digits with a thousands separator, the field still holds only the digit string ("10000" appears as "10.000").

// Digit string with trenner before every group of three from the right
internal fun tausenderGruppiert(ziffern: String, trenner: Char): String {
    val n = ziffern.length
    val sb = StringBuilder(n + n / 3)
    ziffern.forEachIndexed { i, c ->
        if (i > 0 && (n - i) % 3 == 0) sb.append(trenner)
        sb.append(c)
    }
    return sb.toString()
}

// Cursor positions between digit string and grouped display
internal class TausenderAbbildung(private val n: Int, private val angezeigt: String, private val trenner: Char) : OffsetMapping {
    override fun originalToTransformed(offset: Int): Int {
        val o = offset.coerceIn(0, n)
        var trennerDavor = 0
        for (i in 1 until o) if ((n - i) % 3 == 0) trennerDavor++
        return o + trennerDavor
    }

    override fun transformedToOriginal(offset: Int): Int {
        val t = offset.coerceIn(0, angezeigt.length)
        return t - angezeigt.take(t).count { it == trenner }
    }
}

internal class TausenderTransformation(private val trenner: Char) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val ziffern = text.text
        val angezeigt = tausenderGruppiert(ziffern, trenner)
        return TransformedText(AnnotatedString(angezeigt), TausenderAbbildung(ziffern.length, angezeigt, trenner))
    }
}

// Separator of the selected language, as Fmt.num sets it
internal fun tausenderTrenner(): Char = Fmt.num(1000.0, 0).first { !it.isDigit() }
