package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.OrgInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Logikrunde 0.90 Teil B: deutsche Feiertagsnamen, feste Feiertage fuer Indien und Myanmar, Bereinigung des Boersenwerts von Indien,
// Plausibilitaet der Kursreihen.
class Fassung090BLogikTest {

    private fun feiertag(name: String) = LaenderZusatz.Feiertag(LocalDate.of(2026, 12, 25), name, name)

    @Test fun feiertageAufDeutschMitRueckfallAufEnglisch() {
        assertEquals("Weihnachtstag", LaenderZusatz.feiertagName(feiertag("Christmas Day"), "US", true))
        assertEquals("Martin-Luther-King-Tag", LaenderZusatz.feiertagName(feiertag("Martin Luther King, Jr. Day"), "US", true))
        assertEquals("Neujahr", LaenderZusatz.feiertagName(feiertag("New Year's Day"), "BR", true))
        assertEquals("Neujahr", LaenderZusatz.feiertagName(feiertag("New Year’s Day"), "BR", true))
        assertEquals("Karfreitag", LaenderZusatz.feiertagName(feiertag("Good Friday"), "AR", true))
        // Unbekannter Name bleibt englisch, englische Sprache bleibt englisch
        assertEquals("Day of Something Rare", LaenderZusatz.feiertagName(feiertag("Day of Something Rare"), "AR", true))
        assertEquals("Christmas Day", LaenderZusatz.feiertagName(feiertag("Christmas Day"), "US", false))
        // Lokaler Name bei deutschsprachigen Laendern
        assertEquals("Weihnachten", LaenderZusatz.feiertagName(LaenderZusatz.Feiertag(LocalDate.of(2026, 12, 25), "Christmas Day", "Weihnachten"), "CH", true))
    }

    @Test fun feiertageMitTagUndVoraussichtlichemDatum() {
        assertEquals("Fest des Fastenbrechens (erster Tag, voraussichtlich)", FeiertagNamen.deutsch("Eid al-Fitr First Day (Tentative Date)"))
        assertEquals("Opferfest (zweiter Tag)", FeiertagNamen.deutsch("Eid al-Adha Second Day"))
        assertEquals("Neujahr (voraussichtlich)", FeiertagNamen.deutsch("New Year's Day (Tentative Date)"))
        assertEquals(null, FeiertagNamen.deutsch("Unbekannter Tag First Day"))
    }

    @Test fun festeFeiertageFuerIndienUndMyanmar() {
        // 2026 ohne amtliche Liste: nur feste Termine, 2027 mit amtlicher Liste (Indien: Personalministerium, Myanmar: Staatsanzeiger)
        val indien = FeiertagNamen.naechsteFeste("IN", LocalDate.of(2026, 12, 15))
        assertEquals(listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 26), LocalDate.of(2027, 3, 10)), indien.map { it.datum })
        assertTrue(indien[0].fest && !indien[0].amtlich && indien[1].amtlich && !indien[1].fest)
        assertEquals("Tag der Republik", LaenderZusatz.feiertagName(indien[1], "IN", true))
        assertEquals("Fest des Fastenbrechens", LaenderZusatz.feiertagName(indien[2], "IN", true))
        val myanmar = FeiertagNamen.naechsteFeste("MM", LocalDate.of(2026, 12, 26))
        assertEquals(listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 8)), myanmar.map { it.datum })
        // Heute zaehlt mit, Laender ohne Liste bleiben leer
        assertEquals(LocalDate.of(2026, 12, 25), FeiertagNamen.naechsteFeste("IN", LocalDate.of(2026, 12, 25)).first().datum)
        assertTrue(FeiertagNamen.naechsteFeste("DE", LocalDate.of(2026, 12, 15)).isEmpty())
        assertTrue(FeiertagNamen.hatFeste("MM") && !FeiertagNamen.hatFeste("US"))
        // Ab 2028 gelten wieder nur feste Termine
        assertTrue(FeiertagNamen.naechsteFeste("IN", LocalDate.of(2028, 1, 2)).all { it.fest })
    }

    @Test fun amtlicheListeIndien2027EnthaeltGandhiUndDiwali() {
        val ganz = FeiertagNamen.naechsteFeste("IN", LocalDate.of(2027, 1, 1), 40).filter { it.datum.year == 2027 }
        assertEquals(16, ganz.size)
        assertEquals(LocalDate.of(2027, 10, 2), ganz.first { it.lokal == "Gandhis Geburtstag" }.datum)
        assertEquals(LocalDate.of(2027, 10, 29), ganz.first { it.lokal == "Diwali" }.datum)
        assertEquals(LocalDate.of(2027, 3, 23), ganz.first { it.lokal == "Holi" }.datum)
    }

    @Test fun boersenwertIndiensWirdNichtDoppeltGezaehlt() {
        fun reihe(k: String) = Weltbank.Reihe(k, 0L, mapOf("IND" to Weltbank.Wert(2025, 10.0), "DEU" to Weltbank.Wert(2025, 10.0)))
        assertEquals(5.0, Weltbank.bereinigt(reihe("CM.MKT.LCAP.CD")).werte.getValue("IND").wert, 1e-9)
        assertEquals(5.0, Weltbank.bereinigt(reihe("CM.MKT.LCAP.GD.ZS")).werte.getValue("IND").wert, 1e-9)
        assertEquals(10.0, Weltbank.bereinigt(reihe("CM.MKT.LCAP.CD")).werte.getValue("DEU").wert, 1e-9)
        assertFalse("IND" in Weltbank.bereinigt(reihe("CM.MKT.LDOM.NO")).werte)
        assertTrue("DEU" in Weltbank.bereinigt(reihe("CM.MKT.LDOM.NO")).werte)
        assertEquals(10.0, Weltbank.bereinigt(reihe("NY.GDP.MKTP.CD")).werte.getValue("IND").wert, 1e-9)
    }

    private fun kerzen(werte: List<Double>) = werte.mapIndexed { i, w -> Candle(i * 86_400_000L, w, w, w, w) }

    @Test fun kursreiheMitAusreisserIstNichtPlausibel() {
        val sauber = kerzen(List(120) { 650.0 + it * 0.1 })
        assertTrue(LaenderMarkt.plausibel(sauber))
        assertTrue(LaenderMarkt.plausibel(kerzen(List(120) { 100.0 * (1 + it / 60.0) })))
        val mitAusreisser = kerzen(List(120) { if (it == 60) 63.0 else 650.0 })
        assertFalse(LaenderMarkt.plausibel(mitAusreisser))
        assertTrue(LaenderMarkt.plausibel(null))
        assertTrue(LaenderMarkt.plausibel(kerzen(listOf(1.0, 900.0))))
    }

    @Test fun parteiMitKuerzelFindetDenArtikelOhneKuerzel() {
        val a = OrgInfo.Anfrage("Christlich Demokratische Union (CDU)", OrgGrafik.InfoArt.INSTITUTION, "Deutschland", "Germany", landA2 = "DE")
        assertEquals("Christlich Demokratische Union", OrgInfo.ohneKuerzel(a.name))
        assertEquals("Max Muster", OrgInfo.ohneKuerzel("Max Muster"))
        assertEquals(listOf("Christlich Demokratische Union Deutschland", "Christlich Demokratische Union", "Christlich Demokratische Union (CDU)"), OrgInfo.suchbegriffe(a, "de"))
        val treffer = listOf(
            OrgInfo.Treffer("Christlich Demokratische Union Deutschlands", "Christlich_Demokratische_Union_Deutschlands", "Partei in Deutschland"),
            OrgInfo.Treffer("Christlich Demokratische Union", "Christlich_Demokratische_Union", "Begriffsklärung"),
        )
        assertEquals("Christlich Demokratische Union Deutschlands", OrgInfo.waehle(treffer.take(1), a, "de")?.titel)
    }
}
