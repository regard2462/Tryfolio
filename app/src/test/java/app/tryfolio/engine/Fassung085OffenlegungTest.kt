package app.tryfolio.engine

import app.tryfolio.i18n.OffenlegungTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// disclosure text: bilingual, with times, in the footer of every page with a model value, not on pages without.
class Fassung085OffenlegungTest {

    private fun jahr(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        bruttogewinn = 400.0 * f, umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0,
    )

    private fun mitModell() = ExportDaten(
        symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 123.45, aenderung = -0.8, stand = "14.11.2026 12:00 (UTC+1)",
        kursStand = "Kurs von 14.11.2026 11:58 (UTC+1), NYSE", kurve = List(250) { 100.0 + it * 0.2 }, kurveVon = "14.11.2025", kurveBis = "13.11.2026",
        modelle = listOf(ExportDaten.ModellZeile("Ertragswert", "130 USD", "Rendite 8 %", "+5 %")),
        urteil = ExportDaten.Urteil("Halten", 130.0, 0.05, "Bewertung nahe am Modellwert", "Mittel aus drei Modellen", "110 bis 150 USD"),
    )

    private fun ohneModell() = ExportDaten(symbol = "TST", name = "T", stand = "14.11.2026 12:00 (UTC+1)", kurve = List(250) { 100.0 + it * 0.2 }, jahre = listOf(jahr("2024-12-31", 1.0)))

    private fun fuss(s: ExportSeite): String =
        s.befehle.filterIsInstance<SeitenText>().filter { it.y > ExportBericht.HOEHE - 66f }.sortedBy { it.y }.joinToString(" ") { it.text }

    @Test fun beideSprachenHabenDieselbenSchluessel() {
        assertEquals(OffenlegungTexte.schluessel(true), OffenlegungTexte.schluessel(false))
    }

    @Test fun textNenntErstellerZeitpunkteUndKonflikte() {
        val de = OffenlegungTexte.ganz(true, "Kursstand 14.11.2026 11:58", "14.11.2026 12:00")
        assertTrue(de.contains("App Tryfolio (quelloffen)") && de.contains("rein rechnerisch"))
        assertTrue(de.contains("Kursstand 14.11.2026 11:58, berechnet 14.11.2026 12:00."))
        assertTrue(de.contains("Annahmen") && de.contains("Interessenkonflikte"))
        val en = OffenlegungTexte.ganz(false, "Price as of 14.11.2026 11:58", "14.11.2026 12:00")
        assertTrue(en.contains("Tryfolio app (open source)") && en.contains("Price as of 14.11.2026 11:58, calculated 14.11.2026 12:00."))
        assertTrue(OffenlegungTexte.ganz(true, "", "14.11.2026 12:00").contains("Berechnet 14.11.2026 12:00."))
    }

    @Test fun fussJederSeiteMitModellTraegtDenText() {
        for (de in listOf(true, false)) {
            val erwartet = OffenlegungTexte.ganz(de, "Kurs von 14.11.2026 11:58 (UTC+1), NYSE", "14.11.2026 12:00 (UTC+1)")
            val seiten = ExportBericht.kurzuebersicht(mitModell(), de) + ExportBericht.bericht(mitModell(), de)
            for (s in seiten) assertTrue(fuss(s).contains(erwartet.substringAfter(". ").take(40)) && fuss(s).contains("14.11.2026 12:00 (UTC+1)."))
        }
    }

    @Test fun seitenOhneModellTragenIhnNicht() {
        for (s in ExportBericht.bericht(ohneModell(), true)) assertFalse(fuss(s).contains("Interessenkonflikte"))
    }

    @Test fun textNenntEntwicklerUndGithubNameOhneZusatzzeileImFuss() {
        for (de in listOf(true, false)) {
            val neu = OffenlegungTexte.ganz(de, "Kurs von 14.11.2026 11:58 (UTC+1), NYSE", "14.11.2026 12:00 (UTC+1)")
            assertTrue(neu.contains("regard2462"))
            assertTrue(neu.contains(if (de) "Entwickler" else "developer"))
            val alt = neu.replace(if (de) "Entwickler regard2462 (GitHub), " else "developer regard2462 (GitHub), ", "")
            val g = 6.6f
            fun n(t: String) = ExportSchrift.umbrechen(ExportSchrift.bereinigen(t), g, false, ExportBericht.INNEN).size
            assertTrue("${n(neu)} gegen ${n(alt)}", n(neu) <= n(alt))
        }
    }

    @Test fun fussTextPasstInHoechstensVierZeilen() {
        val kurse = listOf(
            true to "Kurs von 14.11.2026 11:58 (UTC+1), Börse Frankfurt (Xetra)", true to "Kurs von 14.11.2026 11:58 (UTC+10:30), Nasdaq Stockholm",
            true to "", false to "Price from 14.11.2026 11:58 (UTC+1), London Stock Exchange (International Order Book)", false to "Price from 14.11.2026 11:58 (UTC+10:30), Nasdaq Stockholm",
            false to "",
        )
        for ((de, kurs) in kurse) {
            val kursText = if (kurs.isBlank()) "" else OffenlegungTexte.text(de, "kursstand", kurs.substringAfter(" ").substringBefore(", ").substringAfter(" "))
            for (k in listOf(kurs, kursText)) {
                val text = OffenlegungTexte.ganz(de, k, "14.11.2026 12:00 (UTC+10:30)")
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(text), 6.6f, false, ExportBericht.INNEN)
                assertTrue("${zeilen.size} Zeilen: $text", zeilen.size <= 4)
                assertTrue(text.contains(if (de) "Interessenkonflikte" else "Conflicts of interest"))
            }
        }
    }
}
