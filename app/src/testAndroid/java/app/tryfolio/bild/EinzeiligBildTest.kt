package app.tryfolio.bild

import org.junit.Test

/*
 * Ohne Bild: Absicherung der Dauerregeln (Werte und Beschriftungen brechen nicht um, nichts wird abgeschnitten) bei 360 dp Breite
 * und Schriftgroesse 1,3. Geprueft wird je Text, dass er in einer Zeile steht und nicht breiter ist als sein Feld:
 *  - Kacheln der Personenseite und Vermoegensmeldung: Werte und Beschriftungen
 *  - Einschaetzungen im Ueberblick: Einstufungen (Werte) und Titel (Beschriftungen) je Zeile
 *  - Leiste der Wertpapierseite: Beschriftungen der Knoepfe
 * Gepruft wird in Deutsch und Englisch, hell und dunkel, bei 1,0 und 1,3.
 *
 * Werte sind streng: jeder Umbruch ist ein Fehler. Bei den Beschriftungen steht unten, was beim Einrichten der Tests (29.11.2026)
 * schon mehrzeilig war (Befunde der Sichtpruefung, siehe Bericht). Die Tests scheitern bei jedem neuen Befund und auch, wenn ein
 * bekannter Befund behoben ist; dann den Eintrag streichen. So bleibt die Absicherung scharf, ohne dass die Liste veraltet.
 */
class EinzeiligBildTest : BildTestBasis() {

    // Bei Schriftgroesse 1,3 bricht die Beschriftung zwischen ganzen Woertern um (30.11.2026 bewusst so entschieden: Werte bleiben
    // einzeilig, Woerter werden nie getrennt; Beschriftung() sorgt dafuer). Bei 1,0 steht jede Beschriftung in einer Zeile.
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
