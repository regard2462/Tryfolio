package app.tryfolio.engine

import org.junit.Assert.assertTrue
import org.junit.Test

// [30.11.] Fusszeile mit Offenlegungstext (nur offene Fassung): Der Text bleibt auf der Seite, auch mit langem Kursstand und in beiden Sprachen.
class Fassung3011FussTest {

    private fun daten(kursStand: String) = ExportDaten(
        symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 123.45, aenderung = -0.8, stand = "14.11.2026 12:00 (UTC+1)",
        kursStand = kursStand, kurve = List(250) { 100.0 + it * 0.2 }, kurveVon = "14.11.2025", kurveBis = "13.11.2026",
        modelle = listOf(ExportDaten.ModellZeile("Ertragswert", "130 USD", "Rendite 8 %", "+5 %")),
        urteil = ExportDaten.Urteil("Halten", 130.0, 0.05, "Bewertung nahe am Modellwert", "Mittel aus drei Modellen", "110 bis 150 USD"),
    )

    @Test fun offenlegungBleibtAufDerSeite() {
        val lang = "Kurs von 14.11.2026 11:58 (UTC+1), NYSE, Nasdaq und weitere Handelsplaetze mit sehr langer Beschriftung der Quelle des Kurses"
        for (de in listOf(true, false)) for (stand in listOf("", "Kurs von 14.11.2026 11:58 (UTC+1), NYSE", lang)) {
            val seiten = ExportBericht.kurzuebersicht(daten(stand), de) + ExportBericht.bericht(daten(stand), de)
            for (s in seiten) for (t in s.befehle.filterIsInstance<SeitenText>()) {
                assertTrue("Text ragt aus der Seite: ${t.text.take(40)} y=${t.y}", t.y + t.groesse <= ExportBericht.HOEHE - 8f)
            }
        }
    }
}
