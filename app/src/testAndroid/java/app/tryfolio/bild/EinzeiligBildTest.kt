package app.tryfolio.bild

import org.junit.Test

/*
 * Without an image: safeguard for the standing rules (values and labels do not wrap, nothing is cut off) at 360 dp width
 * and font scale 1.3. For each text it is checked that it is on one line and not wider than its box:
 *  - Tiles of the person page and asset disclosure: values and labels
 *  - Assessments in the overview: ratings (values) and titles (labels) per row
 *  - Bar of the security page: labels of the buttons
 * Checked in German and English, light and dark, at 1.0 and 1.3.
 *
 * Values are strict: every wrap is an error. For the labels it is noted below what was already multi-line when the tests were set up
 * (29.11.2026) (findings of the visual inspection, see report). The tests fail on every new finding and also when a
 * known finding is fixed; then delete the entry. This keeps the safeguard sharp without the list going out of date.
 */
class EinzeiligBildTest : BildTestBasis() {

    // At font scale 1.3 the label wraps between whole words (deliberately decided this way on 30.11.2026: values stay
    // single-line, words are never split; Beschriftung() takes care of it). At 1.0 every label is on one line.
    private val kachelBeschriftungenBekannt = setOf(
        "Kacheln de_130: Käufe (geschätzt)",
        "Kacheln de_130: Verkäufe (geschätzt)",
        "Kacheln de_130: Tage bis zur Meldung",
        "Kacheln de_130: Geschäfte, 90 Tage",
        "Kacheln de_130: Volumen, 90 Tage",
    )

    private fun sammeln(inhalt: @androidx.compose.runtime.Composable () -> Unit, texte: () -> List<String>, wo: String): List<String> {
        val gefunden = ArrayList<String>()
        pruefen(inhalt = { inhalt() }, pruefung = { v -> gefunden += einzeilig(texte(), wo, v) })
        return gefunden
    }

    @Test
    fun kachelWerteBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Politik() }, { Szenen.kachelWerte() }, "Kacheln"))
    }

    @Test
    fun kachelBeschriftungenBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Politik() }, { Szenen.kachelBeschriftungen() }, "Kacheln"), kachelBeschriftungenBekannt)
    }

    @Test
    fun vermoegenWerteBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Politik() }, { Szenen.vermoegenWerte() }, "Vermoegen"))
    }

    @Test
    fun vermoegenBeschriftungenBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Politik() }, { Szenen.vermoegenBeschriftungen() }, "Vermoegen"))
    }

    @Test
    fun einschaetzungenWerteBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Signale() }, { Szenen.signalePillen() }, "Einschaetzungen"))
    }

    @Test
    fun einschaetzungenTitelBleibenEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.Signale() }, { Szenen.signaleTitel() }, "Einschaetzungen"))
    }

    @Test
    fun leisteBleibtEinzeilig() {
        befundeAbgleichen(sammeln({ Szenen.LeisteAlle() }, { Szenen.leisteTexte }, "Leiste"))
    }
}
