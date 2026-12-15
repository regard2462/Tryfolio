package app.tryfolio.engine

import app.tryfolio.i18n.KlimaLaender084Texte
import app.tryfolio.market.KlimaLaenderApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Erweiterungspaket 2: Berichtsqualitaet (Klage-Ausgang, Dividendenreihe, Prozentumbruch, Eigenresearch, G-SIB-Branche)
// und Climate TRACE im Laenderblatt. Reine Offline-Tests, Antworten wie sie die Quelle am 26.11.2026 lieferte.
class Fassung084Paket2Test {

    // ---------------------------------------------------------------- Klage-Ausgang (BullBear)

    @Test
    fun gewonneneKlageIstKeinNegativpunkt() {
        val gewonnen = listOf(
            "Verbraucherzentralen scheitern mit Klage gegen Deutsche Bank",
            "Gericht: Sammelklage gegen Siemens abgewiesen",
            "Judge dismisses class action against Tesla",
            "Tesla wins lawsuit over Autopilot crash",
            "Lawsuit against Apple was dismissed by federal court",
            "Freispruch für Ex-Manager im Prozess um Wirecard",
        )
        for (t in gewonnen) assertFalse(t, BullBear.Thema.KLAGE in BullBear.themen(t))
    }

    @Test
    fun wiederaufgelebteOderNichtAbgewieseneKlageBleibtNegativpunkt() {
        val weiter = listOf(
            "Appeals court revives dismissed lawsuit against Boeing",
            "Lawsuit against Meta not dismissed, judge rules",
            "Motion to dismiss class action against Uber rejected",
            "Berufungsgericht lässt abgewiesene Klage gegen Bayer wieder zu: Berufung erfolgreich",
        )
        for (t in weiter) assertTrue(t, BullBear.Thema.KLAGE in BullBear.themen(t))
    }

    @Test
    fun offeneKlageBleibtNegativpunkt() {
        val offen = listOf(
            "Aktionäre reichen Sammelklage gegen Siemens ein",
            "Apple sued by customers over battery throttling",
            "Class action filed against Meta over data use",
            "Bayer verklagt von Landwirten in den USA",
        )
        for (t in offen) assertTrue(t, BullBear.Thema.KLAGE in BullBear.themen(t))
    }

    // ---------------------------------------------------------------- Dividendenreihe

    @Test
    fun nulljahreStehenAufDerZeitachse() {
        val reihe = listOf(2019 to 0.19, 2022 to 0.30, 2023 to 0.45, 2024 to 0.68, 2025 to 1.00)
        val voll = DividendenUeberblick.mitNulljahren(reihe)
        assertEquals(listOf(2019, 2020, 2021, 2022, 2023, 2024, 2025), voll.map { it.first })
        assertEquals(0.0, voll[1].second, 0.0)
        assertEquals(0.0, voll[2].second, 0.0)
        assertEquals(1.00, voll.last().second, 0.0)
        // Ohne Luecke bleibt die Reihe, ein einzelnes Jahr ebenso
        assertEquals(reihe.takeLast(4), DividendenUeberblick.mitNulljahren(reihe.takeLast(4)))
        assertEquals(listOf(2025 to 1.0), DividendenUeberblick.mitNulljahren(listOf(2025 to 1.0)))
    }

    @Test
    fun stetigerAnstiegIstKeineSonderdividende() {
        // 0,20 bis 1,00 mit jeweils mindestens 33 % Plus: ein Trend, keine Spitze
        assertNull(DividendenUeberblick.spitzenJahr(listOf(2021 to 0.20, 2022 to 0.30, 2023 to 0.45, 2024 to 0.68, 2025 to 1.00)))
        // Verdoppelung Jahr um Jahr ist ebenfalls ein Trend, obwohl die letzte Zahl mehr als das 2,5fache des Medians ist
        assertNull(DividendenUeberblick.spitzenJahr(listOf(2021 to 0.10, 2022 to 0.20, 2023 to 0.40, 2024 to 0.80, 2025 to 1.60)))
    }

    @Test
    fun einmaligeSpitzeWirdGenannt() {
        assertEquals(2025, DividendenUeberblick.spitzenJahr(listOf(2021 to 1.0, 2022 to 1.0, 2023 to 1.0, 2024 to 1.0, 2025 to 3.0)))
        assertEquals(2023, DividendenUeberblick.spitzenJahr(listOf(2021 to 1.0, 2022 to 1.1, 2023 to 4.0, 2024 to 1.2, 2025 to 1.3)))
        // Weniger als vier Jahre: keine Aussage
        assertNull(DividendenUeberblick.spitzenJahr(listOf(2023 to 1.0, 2024 to 1.0, 2025 to 5.0)))
    }

    // ---------------------------------------------------------------- Prozentzeichen im Umbruch

    @Test
    fun prozentzeichenBleibtBeiSeinerZahl() {
        val satz = "(Ausschuettung 30 %)"
        val bis30 = ExportSchrift.breite("(Ausschuettung 30", 8.3f, false)
        val ganz = ExportSchrift.breite(satz, 8.3f, false)
        val zeilen = ExportSchrift.umbrechen(satz, 8.3f, false, (bis30 + ganz) / 2f)
        assertTrue(zeilen.toString(), zeilen.none { it.startsWith("%") })
        assertEquals(listOf("(Ausschuettung", "30 %)"), zeilen)
        // Euro-Zeichen ebenso
        val euro = ExportSchrift.umbrechen("Dividende 1,20 € je Aktie", 8.3f, false, ExportSchrift.breite("Dividende 1,20", 8.3f, false) + 1f)
        assertTrue(euro.toString(), euro.none { it.startsWith("€") })
        // Ein Wort ohne vorangehende Zahl bleibt, wo es ist
        assertEquals(listOf("Anteil", "%"), ExportSchrift.umbrechen("Anteil %", 8.3f, false, ExportSchrift.breite("Anteil", 8.3f, false) + 0.1f))
    }

    // ---------------------------------------------------------------- Eigenresearch einer Bank

    @Test
    fun eigenResearchUeberFremdeFliegtBeiBankenRaus() {
        val b = "Banks - Regional"
        assertTrue(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank Research stuft Sanofi auf Kaufen", "Deutsche Bank AG", b))
        assertTrue(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank hebt Kursziel für Coca-Cola Europacific", "Deutsche Bank", b))
        assertTrue(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank Research raises S&P 500 price target", "Deutsche Bank", b))
        assertTrue(ExportHilfen.eigenResearchUeberFremde("Sanofi: Deutsche Bank hebt Kursziel auf 120 Euro", "Deutsche Bank", b))
        // Eigene Meldungen bleiben: Zahlen, Gewinnziel, Stufung der Bank selbst, Urteil anderer Häuser über die Bank
        assertFalse(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank: JPMorgan hebt Kursziel auf 36 Euro", "Deutsche Bank", b))
        assertFalse(ExportHilfen.eigenResearchUeberFremde("JPMorgan hebt Kursziel für Deutsche Bank", "Deutsche Bank", b))
        assertFalse(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank hebt Gewinnziel für 2026 an", "Deutsche Bank", b))
        assertFalse(ExportHilfen.eigenResearchUeberFremde("Deutsche Bank steigert Gewinn im dritten Quartal", "Deutsche Bank", b))
        assertFalse(ExportHilfen.eigenResearchUeberFremde("Analysten stufen Deutsche Bank hoch, Kursziel 36 Euro", "Deutsche Bank", b))
        // Keine Bank: nie
        assertFalse(ExportHilfen.eigenResearchUeberFremde("Apple Research stuft Sanofi auf Kaufen", "Apple", "Consumer Electronics"))
    }

    @Test
    fun nachrichtenAuswahlLaesstEigenresearchWeg() {
        val jetzt = 1_800_000_000_000L
        val liste = listOf(
            ExportHilfen.Meldung("Deutsche Bank Research stuft Sanofi auf Kaufen", "Quelle", jetzt - 86_400_000L),
            ExportHilfen.Meldung("Deutsche Bank steigert Gewinn im dritten Quartal deutlich", "Quelle", jetzt - 2 * 86_400_000L),
        )
        val ohne = ExportHilfen.nachrichten(liste, "Deutsche Bank AG", "DBK.DE", jetzt, branche = "Banks - Regional").behalten.map { it.titel }
        assertEquals(listOf("Deutsche Bank steigert Gewinn im dritten Quartal deutlich"), ohne)
    }

    // ---------------------------------------------------------------- G-SIB-Branche

    @Test
    fun globaleGrossbankenSindKeineRegionalbanken() {
        assertEquals("Banks - Diversified", ExportHilfen.branche("DBK.DE", "Banks - Regional"))
        assertEquals("Banks - Diversified", ExportHilfen.branche("ubsg.sw", "Banks - Regional"))
        assertEquals("Banks - Regional", ExportHilfen.branche("CBK.DE", "Banks - Regional"))
        assertEquals("Banks - Regional", ExportHilfen.branche("FRME", "Banks - Regional"))
        assertEquals("Banks - Diversified", ExportHilfen.branche("JPM", "Banks - Diversified"))
        assertEquals("Software - Application", ExportHilfen.branche("DBK.DE", "Software - Application"))
    }

    // ---------------------------------------------------------------- Climate TRACE

    private val DEU = """[{"country":"DEU","continent":"null","rank":13,"previousRank":13,"assetCount":null,"emissions":{"co2":629224766.8682443,"ch4":2071538.6683856302,"n2o":124374.4157726417,"co2e_100yr":730568444.2101866,"co2e_20yr":850387232.874312},"worldEmissions":{"co2":43134863158.9767,"ch4":355905712.7920804,"n2o":8614735.61624737,"co2e_100yr":57301082773.79605,"co2e_20yr":77446880892.08728},"emissionsChange":{"co2":0,"ch4":0,"n2o":0,"co2e_100yr":0,"co2e_20yr":0}}]"""
    private val NUR_SUMME = """{"country":"all","continent":"all","rank":null,"previousRank":null,"assetCount":null,"emissions":{"co2":43134863158.9767,"co2e_100yr":57301082773.79605},"worldEmissions":{"co2e_100yr":57301082773.79605}}"""
    private val VIELE = """[{"country":"CHN","rank":1,"emissions":{"co2e_100yr":17180624434.546925},"worldEmissions":{"co2e_100yr":57301082773.79605}},{"country":"DEU","rank":13,"emissions":{"co2e_100yr":730568444.2101866},"worldEmissions":{"co2e_100yr":57301082773.79605}}]"""

    @Test
    fun climateTraceAdresseNenntLandUndJahr() {
        assertEquals(
            "https://api.climatetrace.org/v6/country/emissions?since=2025&to=2025&countries=DEU",
            KlimaLaenderApi.climateTraceAdresse(" deu ", 2025),
        )
    }

    @Test
    fun climateTraceParserLiestMengeRangUndRechnetAnteil() {
        val d = KlimaLaenderApi.parseClimateTrace(DEU, "deu", 2024)
        assertNotNull(d)
        assertEquals("DEU", d!!.iso3)
        assertEquals(2024, d.jahr)
        assertEquals(730.568, d.co2eMegatonnen, 0.001)
        assertEquals(13, d.rang)
        assertEquals(1.275, d.weltAnteilProzent!!, 0.001)
        assertEquals(57301.083, d.weltMegatonnen!!, 0.001)
        // Aus einer Liste mit mehreren Laendern kommt das gefragte
        val c = KlimaLaenderApi.parseClimateTrace(VIELE, "CHN", 2024)!!
        assertEquals(1, c.rang)
        assertEquals(29.98, c.weltAnteilProzent!!, 0.01)
        assertEquals(730.568, KlimaLaenderApi.parseClimateTrace(VIELE, "DEU", 2024)!!.co2eMegatonnen, 0.001)
    }

    @Test
    fun climateTraceParserNimmtNichtsAnDemWasKeinLandIst() {
        assertNull(KlimaLaenderApi.parseClimateTrace(NUR_SUMME, "DEU", 2024))
        assertNull(KlimaLaenderApi.parseClimateTrace("[$NUR_SUMME]", "DEU", 2024))
        assertNull(KlimaLaenderApi.parseClimateTrace(DEU, "FRA", 2024))
        assertNull(KlimaLaenderApi.parseClimateTrace("[]", "DEU", 2024))
        assertNull(KlimaLaenderApi.parseClimateTrace("kein json", "DEU", 2024))
        // Menge null oder 0: keine Angabe, nie eine Null im Blatt
        assertNull(KlimaLaenderApi.parseClimateTrace("""[{"country":"DEU","rank":13,"emissions":{"co2e_100yr":0},"worldEmissions":{"co2e_100yr":57301082773.79}}]""", "DEU", 2024))
        assertNull(KlimaLaenderApi.parseClimateTrace("""[{"country":"DEU","rank":13,"emissions":{"co2e_100yr":null}}]""", "DEU", 2024))
        // Ohne Weltsumme und ohne Rang bleibt die Menge, der Rest ist null
        val d = KlimaLaenderApi.parseClimateTrace("""[{"country":"DEU","rank":null,"emissions":{"co2e_100yr":730568444.2}}]""", "DEU", 2024)!!
        assertNull(d.rang)
        assertNull(d.weltAnteilProzent)
    }

    @Test
    fun angefangenesJahrWirdUebersprungen() {
        fun ct(jahr: Int, welt: Double?) = KlimaLaenderApi.ClimateTraceLand("DEU", jahr, 700.0, 13, 1.2, welt)
        // 2026 hat erst einen Teil der Monate (Weltsumme 31 000 gegen 57 379): es gilt 2025
        assertEquals(2025, KlimaLaenderApi.ctJahrWaehlen(listOf(ct(2026, 31_000.0), ct(2025, 57_379.2), ct(2024, 57_301.1)))!!.jahr)
        // Volles Jahr, auch wenn es knapp unter dem Vorjahr liegt (Rückgang unter fünf Prozent)
        assertEquals(2025, KlimaLaenderApi.ctJahrWaehlen(listOf(ct(2025, 55_000.0), ct(2024, 57_301.1)))!!.jahr)
        // Ohne Vorjahr oder ohne Weltsumme gilt das jüngste
        assertEquals(2025, KlimaLaenderApi.ctJahrWaehlen(listOf(ct(2025, 10_000.0)))!!.jahr)
        assertEquals(2025, KlimaLaenderApi.ctJahrWaehlen(listOf(ct(2025, null), ct(2024, 57_301.1)))!!.jahr)
        // Lücke im Vorjahr: kein Vergleich möglich
        assertEquals(2026, KlimaLaenderApi.ctJahrWaehlen(listOf(ct(2026, 31_000.0), ct(2024, 57_301.1)))!!.jahr)
        assertNull(KlimaLaenderApi.ctJahrWaehlen(emptyList()))
    }

    @Test
    fun climateTraceAlleinGenuegtFuerDasBlatt() {
        val ct = KlimaLaenderApi.parseClimateTrace(DEU, "DEU", 2024)
        assertTrue(KlimaLaenderApi.KlimaLandDaten("DEU", null, null, null, ct).vorhanden)
        assertFalse(KlimaLaenderApi.KlimaLandDaten("DEU", null, null, null, null).vorhanden)
    }

    @Test
    fun climateTraceTexteStehenInBeidenSprachen() {
        val de = KlimaLaender084Texte.schluessel(true)
        val en = KlimaLaender084Texte.schluessel(false)
        assertEquals(de, en)
        for (k in listOf("ct.kopf", "ct.co2e", "ct.einheit", "ct.rang", "ct.anteil", "ct.hinweis")) {
            assertTrue(k, k in de)
            assertTrue(KlimaLaender084Texte.text(true, k, "2024").isNotBlank())
            assertTrue(KlimaLaender084Texte.text(false, k, "2024").isNotBlank())
        }
        assertTrue(KlimaLaender084Texte.text(true, "ct.kopf", "2024").contains("2024"))
    }
}
