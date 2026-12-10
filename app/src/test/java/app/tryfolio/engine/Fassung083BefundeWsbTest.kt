package app.tryfolio.engine

import app.tryfolio.engine.Investorenbriefe.Fundstelle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Gezielte Pruefungen zu den WSB-Befunden (0.83): keine verbliebenen Info-Symbole in den 4 bereinigten UI-Dateien,
// keine „Uhrzeit noch nicht bekannt“-Zeile bei bereits gemeldeten Quartalen und Deduplizierung doppelter Fondsbriefe.
class Fassung083BefundeWsbTest {

    private fun uiDatei(name: String): File? = listOf(
        File("src/main/java/app/tryfolio/ui/$name"),
        File("app/src/main/java/app/tryfolio/ui/$name"),
    ).firstOrNull { it.exists() }

    // ------------------------------------------------------------ Befund 1: keine aktiven (i)-Icons mehr

    @Test
    fun vierBereinigteUiDateienOhneInfoIcon() {
        val dateien = listOf(
            "LageTabelle.kt",
            "NewsThemenUi.kt",
            "SpannungsBlatt.kt",
            "UnsicherheitKarte.kt",
        )
        for (name in dateien) {
            val datei = uiDatei(name) ?: continue
            val inhalt = datei.readText()
            assertFalse("$name enthaelt noch Icons.Outlined.Info", inhalt.contains("Icons.Outlined.Info"))
            assertFalse("$name enthaelt noch outlined.Info-Import", inhalt.contains("material.icons.outlined.Info"))
        }
    }

    // ------------------------------------------------------------ Befund 2: QuartalsUeberblick ohne „Uhrzeit noch nicht bekannt“ bei gemeldeten Quartalen

    @Test
    fun gemeldetesQuartalZeigtKeineUnbekannteUhrzeit() {
        val offen = Zahlenzeit.Uhrzeit(Zahlenzeit.Art.OFFEN)
        val genauLeer = Zahlenzeit.Uhrzeit(Zahlenzeit.Art.GENAU, von = null)
        val genauMitZeit = Zahlenzeit.Uhrzeit(Zahlenzeit.Art.GENAU, von = 1_795_000_000_000L)
        val nachBoerse = Zahlenzeit.Uhrzeit(Zahlenzeit.Art.NACH, von = 1_795_000_000_000L)

        // Bereits gemeldet: unbekannte Uhrzeit ausblenden, bekannte Uhrzeit bleibt sichtbar
        assertFalse(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = true, u = offen))
        assertFalse(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = true, u = genauLeer))
        assertTrue(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = true, u = genauMitZeit))
        assertTrue(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = true, u = nachBoerse))

        // Noch nicht gemeldet: auch unbekannte Uhrzeit bleibt sichtbar
        assertTrue(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = false, u = offen))
        assertTrue(Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon = false, u = nachBoerse))

        val datei = uiDatei("QuartalsUeberblick.kt") ?: return
        val inhalt = datei.readText()
        assertTrue(inhalt.contains("Zahlenzeit.zeigeUhrzeitZeile(gemeldetSchon, uhr)"))
    }

    // ------------------------------------------------------------ Befund 3: Deduplizierung doppelter Investorenbriefe je Fonds + Quartal

    private fun fundstelle(
        absender: String,
        name: String,
        link: String,
        quartal: String = "Q3 2026",
        schluessel: Int = 20263,
        richtung: Int = 1,
        nennungen: Int = 1,
        eigen: String = "",
        auszug: String = "Nvidia bleibt ein zentraler Treiber im Quartal.",
    ) = Fundstelle(
        absender = absender,
        name = name,
        link = link,
        quartal = quartal,
        schluessel = schluessel,
        auszug = auszug,
        richtung = richtung,
        eigen = eigen,
        nennungen = nennungen,
    )

    @Test
    fun dedupliziertDoppelteFondsImSelbenQuartal() {
        val eingabe = listOf(
            fundstelle(
                absender = "brown",
                name = "Brown Advisory",
                link = "https://info.brownadvisory.com/us-quarterly-commentary-large-cap-growth-strategy",
                richtung = -1,
                nennungen = 1,
            ),
            fundstelle(
                absender = "brown",
                name = "Brown Advisory",
                link = "https://info.brownadvisory.com/us-quarterly-commentary-large-cap-sustainable-growth-strategy",
                richtung = 1,
                nennungen = 3,
                eigen = "HAELT",
            ),
            fundstelle(
                absender = "polen",
                name = "Polen Capital",
                link = "https://www.polencapital.com/perspectives/focus-growth-commentary",
                richtung = 1,
                nennungen = 2,
            ),
            fundstelle(
                absender = "polen",
                name = "Polen Capital",
                link = "https://www.polencapital.com/perspectives/global-growth-commentary",
                richtung = -1,
                nennungen = 1,
            ),
        )

        val erg = Investorenbriefe.aktuelle(eingabe, LocalDate.of(2026, 11, 24))
        assertEquals(2, erg.size)
        assertEquals(listOf("Brown Advisory", "Polen Capital"), erg.map { it.name })
        // Behaelt jeweils den aussagekraeftigeren Eintrag (mehr Nennungen)
        assertEquals(1, erg.first { it.name == "Brown Advisory" }.richtung)
        assertEquals(1, erg.first { it.name == "Polen Capital" }.richtung)
    }

    @Test
    fun gleicherFondsInVerschiedenenQuartalenBleibtErhalten() {
        val eingabe = listOf(
            fundstelle("brown", "Brown Advisory", "https://info.brownadvisory.com/q3", "Q3 2026", 20263, richtung = 1),
            fundstelle("brown", "Brown Advisory", "https://info.brownadvisory.com/q2", "Q2 2026", 20262, richtung = -1),
        )
        val erg = Investorenbriefe.aktuelle(eingabe, LocalDate.of(2026, 11, 24))
        assertEquals(2, erg.size)
        assertEquals(listOf(20263, 20262), erg.map { it.schluessel })
    }
}
