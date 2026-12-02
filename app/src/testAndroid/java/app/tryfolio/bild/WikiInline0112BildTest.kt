package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.market.WikiArtikel
import app.tryfolio.ui.BeschreibungInline
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Tryfolio 0.86: Abschnitt Informationen der Wertpapierseite, Stufe 1 (Auszug mit Pfeil), Stufe 2 (ganzer Auszug mit "Ganzen Artikel lesen" und "Wikipedia"),
 * Stufe 3 (ganzer Artikel mit Link am Ende, beim Laden, nach Ladefehler). Erfundener Artikel, ohne Netz.
 */
class WikiInline0112BildTest : BildTestBasis() {

    private val auszug = "Die Beispiel AG ist ein erfundenes, börsennotiertes Unternehmen mit Sitz in Musterstadt. Sie betreibt einen weltweiten " +
        "Onlinehandel, stellt Werkzeuge her und bietet Rechenleistung für Firmenkunden an. Gegründet wurde sie 1901 in einer Garage, heute " +
        "beschäftigt sie rund viertausend Mitarbeiter an dreißig Standorten in vielen Ländern der Erde. Der Umsatz stammt etwa zur Hälfte aus dem Handel."
    private val artikel = WikiArtikel.Artikel(
        "de", "Beispiel AG",
        listOf(
            WikiArtikel.Abschnitt(0, "", listOf(auszug, "Der Name geht auf den Gründer Erika Muster zurück.")),
            WikiArtikel.Abschnitt(1, "Geschichte", listOf("Gegründet wurde das Unternehmen im Jahr 1901 in einer Garage. In den folgenden Jahrzehnten wuchs der Betrieb stetig und eröffnete weitere Werke.")),
            WikiArtikel.Abschnitt(2, "Nachkriegszeit", listOf("Nach dem Krieg baute die Firma ein zweites Werk und stellte neue Maschinen auf, die den Absatz verdoppelten.")),
            WikiArtikel.Abschnitt(1, "Produkte", listOf("Werkzeuge, Rechenleistung und ein Onlineportal für Handwerker bilden die drei Säulen des Angebots.")),
        ),
    )
    private val url = "https://de.wikipedia.org/wiki/Beispiel_AG"

    private val kurz = "Die Beispiel AG ist ein erfundenes Unternehmen aus Musterstadt."

    private fun szene(name: String, offen: Boolean, ganz: Boolean, ergebnis: WikiArtikel.Ergebnis?, text: String = auszug, haengt: Boolean = false) {
        aufnehmen(name, Varianten.seiten.take(1) + Varianten.seiten.filter { it.fontScale == 2.0f } + Varianten.seiten.filter { it.lang.code == "en" }, stabil = false) { v ->
            Column {
                SectionHeader(if (v.lang.code == "en") "Information" else "Informationen")
                BeschreibungInline(
                    auszug = text, offen = offen, ganz = ganz, artikelUrl = url, artikelZeigen = true,
                    laden = { _, _ -> if (haengt) kotlinx.coroutines.awaitCancellation() else ergebnis ?: WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ) },
                    onUmschalten = {}, onGanz = {},
                )
            }
        }
    }

    @Test fun stufe1Zu() = szene("WikiInline0112Zu", false, false, null)

    @Test fun stufe1ZuKurz() = szene("WikiInline0112ZuKurz", false, false, null, kurz)

    @Test fun stufe2Auszug() = szene("WikiInline0112Auszug", true, false, null)

    @Test fun stufe3Artikel() = szene("WikiInline0112Artikel", true, true, WikiArtikel.Ergebnis(artikel, WikiArtikel.Fehler.KEINER))

    @Test fun stufe3Laedt() = szene("WikiInline0112Laedt", true, true, null, haengt = true)

    @Test fun stufe3Fehler() = szene("WikiInline0112Fehler", true, true, WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ))
}
