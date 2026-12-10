package app.tryfolio.engine

import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.ChartExportTexte
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.OffenlegungTexte
import app.tryfolio.i18n.Runde17xTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// Kopf der Kurzuebersicht: die rechte Kursspalte laeuft nie in den linken Hinweis. Englische Ausgabe: keine deutschen Woerter in den Texten.
class Fassung0112KopfSprachTest {

    private val deutsch = Regex(
        "\\b(Halten|Kaufen|Verkaufen|Ertragswert|Bewertung|Modellwert|Gewinn|Umsatz|Aktie|Aktien|Kurs|Kurse|Quelle|Quellen|Spanne|und|oder|nicht|mit|ohne|für|über|der|die|das|von|zum|zur|auf|aus|bis|Jahr|Jahre)\\b|[äöüßÄÖÜ]",
    )

    private fun ohneEigennamen(t: String) = t.replace(Regex("\\{\\d\\}"), "")

    @Test fun englischeTexteEnthaltenKeinDeutsch() {
        val treffer = ArrayList<String>()
        fun pruefe(name: String, alle: Map<String, String>) {
            for ((k, v) in alle) deutsch.find(ohneEigennamen(v))?.let { treffer += "$name.$k: ${it.value} in $v" }
        }
        pruefe("ExportTexte", ExportTexte.alle(false))
        pruefe("ChartExportTexte", ChartExportTexte.alle(false))
        pruefe("Runde17x", Runde17xTexte.alle(false))
        pruefe("Bewertung", BewertungsmodelleTexte.schluessel(false).associateWith { BewertungsmodelleTexte.text(false, it) })
        pruefe("Offenlegung", OffenlegungTexte.schluessel(false).associateWith { OffenlegungTexte.text(false, it) })
        assertTrue(treffer.joinToString("\n"), treffer.isEmpty())
    }

    private fun daten(boerse: String, de: Boolean) = ExportDaten(
        symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 123.45, aenderung = -0.8, stand = "14.11.2026 12:00 (UTC+10:30)",
        kursStand = (if (de) "Kurs von " else "Price from ") + "14.11.2026 11:58 (UTC+10:30), $boerse", eurJeEinheit = 0.9,
        kurve = List(250) { 100.0 + it * 0.2 }, kurveVon = "14.11.2025", kurveBis = "13.11.2026",
    )

    private fun ueberlappt(a: SeitenText, b: SeitenText): Boolean {
        fun kante(t: SeitenText): Pair<Float, Float> {
            val w = ExportSchrift.breite(t.text, t.groesse, t.fett)
            return when (t.aus) {
                SeitenAusrichtung.RECHTS -> (t.x - w) to t.x
                SeitenAusrichtung.MITTE -> (t.x - w / 2) to (t.x + w / 2)
                else -> t.x to (t.x + w)
            }
        }
        val (a1, a2) = kante(a); val (b1, b2) = kante(b)
        val vertikal = abs(a.y - b.y) < minOf(a.groesse, b.groesse) * 1.1f
        return vertikal && a1 < b2 && b1 < a2
    }

    @Test fun kopfMitLangemBoersennamenUeberlapptNicht() {
        val boersen = listOf("London Stock Exchange (International Order Book)", "Börse Frankfurt (Xetra)", "NYSE", "Nasdaq Stockholm, Handelsplatz mit sehr langem Namen (Zusatz)")
        for (de in listOf(true, false)) for (b in boersen) for (seite in ExportBericht.kurzuebersicht(daten(b, de), de) + ExportBericht.bericht(daten(b, de), de).take(1)) {
            val kopf = seite.befehle.filterIsInstance<SeitenText>().filter { it.y < 95f }
            for (i in kopf.indices) for (j in i + 1 until kopf.size) {
                assertTrue("de=$de $b: '${kopf[i].text}' gegen '${kopf[j].text}'", !ueberlappt(kopf[i], kopf[j]))
            }
        }
    }

    @Test fun kursstandBleibtEineZeile() {
        for (de in listOf(true, false)) {
            val d = daten("London Stock Exchange (International Order Book)", de)
            val seite = ExportBericht.kurzuebersicht(d, de).first()
            assertEquals(1, seite.befehle.filterIsInstance<SeitenText>().count { it.text == ExportSchrift.bereinigen(d.kursStand) })
        }
    }
}
