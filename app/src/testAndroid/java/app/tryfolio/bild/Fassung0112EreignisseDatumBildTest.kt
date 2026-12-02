package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.tryfolio.data.Lang
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.DatumKuerzel
import app.tryfolio.ui.EventRow
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/*
 * Tryfolio 0.86: Datumsfeld der Terminzeilen (Ereignisse). Zeigt alle zwoelf Monate in Deutsch und Englisch bei Schrift 1,0, 1,3 und
 * 2,0. Geprueft wird, dass jedes Kuerzel und jeder Tag in einer Zeile steht und nicht breiter ist als sein Feld. Ohne Netz, feste
 * Tage (Mittag, Zeitzone Europe/Berlin).
 */
class Fassung0112EreignisseDatumBildTest : BildTestBasis() {

    private val varianten = buildList {
        for (f in listOf(1.0f, 1.3f, 2.0f)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, false, f))
    }

    private fun mittag(monat: Int, tag: Int): Long =
        LocalDate.of(2026, monat, tag).atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()

    private val gruen = Bewertungsblick.Ueberraschung(Ampel.GRUEN, 30.1)
    private val rot = Bewertungsblick.Ueberraschung(Ampel.ROT, -117.0, prozentSinnvoll = false)

    private fun titelZahlen() = if (app.tryfolio.i18n.I18n.lang == Lang.DE) "Geschäftszahlen" else "Earnings"

    @Composable
    private fun Szene() {
        Column {
            for (m in 1..12) {
                val tag = intArrayOf(2, 28, 31, 15, 1, 30, 7, 19, 29, 9, 11, 24)[m - 1]
                when (m) {
                    3 -> EventRow(titelZahlen(), mittag(m, tag), subtitle = "31.03.2026 · −0,0846 €, erwartet 0,4154 €", ueberraschung = rot, unterschied = "−0,50 €")
                    9 -> EventRow(titelZahlen(), mittag(m, tag), subtitle = "30.09.2026 · −0,0846 €, erwartet −0,1210 €", ueberraschung = gruen)
                    else -> EventRow("Termin", mittag(m, tag), subtitle = "Zeile $m")
                }
            }
        }
    }

    @Test
    fun alleMonateSindVollstaendigSichtbar() {
        // Kuerzel und Tage stehen je Variante einzeilig und ohne Ueberlauf da
        val gefunden = ArrayList<String>()
        val tage = listOf("02", "28", "31", "15", "01", "30", "07", "19", "29", "09", "11", "24")
        aufnehmen("ereignisse_datumsfeld", varianten, nachher = { v ->
            gefunden += einzeilig(DatumKuerzel.alle(v.lang == Lang.DE), "Datumsfeld", v)
            gefunden += einzeilig(tage, "Datumstag", v)
            // Der Titel bricht nie mitten im Wort: er steht in einer Zeile, auch neben dem Wert rechts
            gefunden += einzeilig(listOf(if (v.lang == Lang.DE) "Geschäftszahlen" else "Earnings"), "Ereignistitel", v)
        }) { Szene() }
        befundeAbgleichen(gefunden)
    }
}
