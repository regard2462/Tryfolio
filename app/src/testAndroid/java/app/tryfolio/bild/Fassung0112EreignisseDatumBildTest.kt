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
 * Tryfolio 0.86: date box of the event rows (events). Shows all twelve months in German and English at font scale 1.0, 1.3 and
 * 2.0. It is checked that every abbreviation and every day is on one line and not wider than its box. Without network, fixed
 * days (noon, time zone Europe/Berlin).
 */
class Fassung0112EreignisseDatumBildTest : BildTestBasis() {

    private val varianten = buildList {
        for (f in listOf(1.0f, 1.3f, 2.0f)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, false, f))
    }

    private fun noonMillis(monat: Int, tag: Int): Long =
        LocalDate.of(2026, monat, tag).atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()

    private val gruen = Bewertungsblick.Ueberraschung(Ampel.GRUEN, 30.1)
    private val rot = Bewertungsblick.Ueberraschung(Ampel.ROT, -117.0, prozentSinnvoll = false)

    private fun numberTitles() = if (app.tryfolio.i18n.I18n.lang == Lang.DE) "Geschäftszahlen" else "Earnings"

    @Composable
    private fun MoverScene() {
        Column {
            for (m in 1..12) {
                val tag = intArrayOf(2, 28, 31, 15, 1, 30, 7, 19, 29, 9, 11, 24)[m - 1]
                when (m) {
                    3 -> EventRow(numberTitles(), noonMillis(m, tag), subtitle = "31.03.2026  −0,0846 €, erwartet 0,4154 €", ueberraschung = rot, unterschied = "−0,50 €")
                    9 -> EventRow(numberTitles(), noonMillis(m, tag), subtitle = "30.09.2026  −0,0846 €, erwartet −0,1210 €", ueberraschung = gruen)
                    else -> EventRow("Termin", noonMillis(m, tag), subtitle = "Zeile $m")
                }
            }
        }
    }

    @Test
    fun allMonthsAreFullyVisible() {
        // Abbreviations and days appear on one line and without overflow in every variant
        val gefunden = ArrayList<String>()
        val tage = listOf("02", "28", "31", "15", "01", "30", "07", "19", "29", "09", "11", "24")
        capture("ereignisse_datumsfeld", varianten, nachher = { v ->
            gefunden += fitsOneLine(DatumKuerzel.allOf(v.lang == Lang.DE), "Datumsfeld", v)
            gefunden += fitsOneLine(tage, "Datumstag", v)
            // The title never breaks in the middle of a word: it is on one line, even next to the value on the right
            gefunden += fitsOneLine(listOf(if (v.lang == Lang.DE) "Geschäftszahlen" else "Earnings"), "Ereignistitel", v)
        }) { MoverScene() }
        reconcileFindings(gefunden)
    }
}
