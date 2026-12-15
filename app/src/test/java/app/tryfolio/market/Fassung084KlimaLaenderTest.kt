package app.tryfolio.market

import app.tryfolio.i18n.KlimaLaender084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Reine Offline-Unit-Tests fuer B18 (Klimawandel-Laenderansicht, OFFEN-Fassung mit CCKP + Weltbank CC BY 4.0).
// Kein Netz im Test: realistische JSON-Fixtures fuer CCKP v1 und Weltbank-Indikatoren v2.
class Fassung084KlimaLaenderTest {

    @Test
    fun cckpAdresseHatElfFelderUndKorrekteParameter() {
        val url = KlimaLaenderApi.cckpAdresse(
            iso3Liste = "deu",
            variable = "tas",
            zeitraum = KlimaLaenderApi.Zeitraum.ENDE,
            szenario = KlimaLaenderApi.Szenario.SSP585,
            perzentil = "p90",
        )
        assertEquals(
            "https://cckpapi.worldbank.org/cckp/v1/cmip6-x0.25_climatology_tas_anomaly_annual_2080-2099_p90_ssp585_ensemble_all_mean/DEU?_format=json",
            url,
        )
        val spez = url.substringAfter("/cckp/v1/").substringBefore("/")
        assertEquals(11, spez.split("_").size)
    }

    @Test
    fun cckpParserLiestAnomalienUndIgnoriertLueckenOderFehler() {
        val fixture = """
            {
              "metadata": { "status": "success" },
              "data": {
                "DEU": { "2040-07": 1.34 },
                "AFG": { "2040-07": 5.83 },
                "IND": { "2040-07": 3.41 },
                "XKX": { "2040-07": null },
                "INVALID": { "2040-07": 2.0 }
              }
            }
        """.trimIndent()

        val werte = KlimaLaenderApi.parseCckpAnomalie(fixture)
        assertEquals(3, werte.size)
        assertEquals(1.34, werte["DEU"]!!, 0.001)
        assertEquals(5.83, werte["AFG"]!!, 0.001)
        assertEquals(3.41, werte["IND"]!!, 0.001)
        assertNull(werte["XKX"])

        assertEquals(1.34, KlimaLaenderApi.parseCckpWertFuerLand(fixture, "deu")!!, 0.001)
        assertNull(KlimaLaenderApi.parseCckpWertFuerLand(fixture, "XKX"))

        val fehlerJson = """{"metadata":{"status":"error"},"data":{"DEU":{"2040-07":1.34}}}"""
        assertTrue(KlimaLaenderApi.parseCckpAnomalie(fehlerJson).isEmpty())
        assertTrue(KlimaLaenderApi.parseCckpAnomalie("kein json").isEmpty())
    }

    @Test
    fun cckpParserUnterstuetztMehrvariablenEbene() {
        val multiFixture = """
            {
              "metadata": { "status": "success" },
              "data": {
                "tas": {
                  "IND": { "2080-07": 4.25 }
                },
                "hd35": {
                  "IND": { "2080-07": 75.84 }
                }
              }
            }
        """.trimIndent()
        assertEquals(4.25, KlimaLaenderApi.parseCckpWertFuerLand(multiFixture, "IND", "tas")!!, 0.001)
        assertEquals(75.84, KlimaLaenderApi.parseCckpWertFuerLand(multiFixture, "IND", "hd35")!!, 0.001)
    }

    @Test
    fun weltbankParserLiestIndikatorenUndVerwirftNullUndLeereCodes() {
        val wbFixture = """
            [
              { "page": 1, "pages": 1, "per_page": 400, "total": 5, "lastupdated": "2026-11-11" },
              [
                { "indicator": { "id": "EN.GHG.CO2.PC.CE.AR5" }, "country": { "id": "DE" }, "countryiso3code": "DEU", "date": "2024", "value": 7.12 },
                { "indicator": { "id": "EN.GHG.CO2.PC.CE.AR5" }, "country": { "id": "DE" }, "countryiso3code": "DEU", "date": "2022", "value": 7.91 },
                { "indicator": { "id": "EN.GHG.CO2.PC.CE.AR5" }, "country": { "id": "AF" }, "countryiso3code": "AFG", "date": "2024", "value": 0.283 },
                { "indicator": { "id": "EN.GHG.CO2.PC.CE.AR5" }, "country": { "id": "XX" }, "countryiso3code": "", "date": "2024", "value": 9.9 },
                { "indicator": { "id": "EN.GHG.CO2.PC.CE.AR5" }, "country": { "id": "ZZ" }, "countryiso3code": "XKX", "date": "2024", "value": null }
              ]
            ]
        """.trimIndent()

        val werte = KlimaLaenderApi.parseWeltbankIndikator(wbFixture)
        assertEquals(2, werte.size)
        assertEquals(7.12, werte["DEU"]!!.wert, 0.001)
        assertEquals(2024, werte["DEU"]!!.jahr)
        assertEquals(0.283, werte["AFG"]!!.wert, 0.001)
        assertNull(werte["XKX"])
        assertTrue(KlimaLaenderApi.parseWeltbankIndikator("[]").isEmpty())
    }

    @Test
    fun expositionsIndexBerechnetNiedrigHochUndNormiertOhneNullsetzung() {
        val niedrigCckp = KlimaLaenderApi.CckpLandStand(
            iso3 = "NOR",
            szenario = KlimaLaenderApi.Szenario.SSP126,
            zeitraum = KlimaLaenderApi.Zeitraum.MITTE,
            erwaermungGrad = KlimaLaenderApi.CckpSpanne(median = 0.9, p10 = 0.5, p90 = 1.4),
            heisseTage35 = 0.2,
        )
        val niedrigWb = KlimaLaenderApi.WbKlimaProfil(
            iso3 = "NOR",
            kuesteUnter5mPct = KlimaLaenderApi.WbWert(1.2, 2015),
            landwirtschaftBipPct = KlimaLaenderApi.WbWert(1.6, 2025),
            wasserstressPct = KlimaLaenderApi.WbWert(0.8, 2022),
            co2IntensitaetBip = KlimaLaenderApi.WbWert(0.11, 2024),
            rohstoffrentenPct = KlimaLaenderApi.WbWert(5.0, 2021),
        )
        val expNiedrig = KlimaLaenderApi.berechneExpositionsIndex(niedrigCckp, niedrigWb)
        assertNotNull(expNiedrig)
        assertEquals(KlimaLaenderApi.ExpositionsStufe.NIEDRIG, expNiedrig!!.stufe)
        assertEquals(7, expNiedrig.genutzteFaktoren)
        assertTrue(expNiedrig.punktzahl < 25.0)

        val hochCckp = KlimaLaenderApi.CckpLandStand(
            iso3 = "IND",
            szenario = KlimaLaenderApi.Szenario.SSP585,
            zeitraum = KlimaLaenderApi.Zeitraum.ENDE,
            erwaermungGrad = KlimaLaenderApi.CckpSpanne(median = 4.6, p10 = 3.5, p90 = 6.0),
            heisseTage35 = 75.8,
        )
        val hochWb = KlimaLaenderApi.WbKlimaProfil(
            iso3 = "IND",
            kuesteUnter5mPct = KlimaLaenderApi.WbWert(18.0, 2015),
            landwirtschaftBipPct = KlimaLaenderApi.WbWert(24.0, 2025),
            wasserstressPct = KlimaLaenderApi.WbWert(85.0, 2022),
            co2IntensitaetBip = KlimaLaenderApi.WbWert(1.05, 2024),
            rohstoffrentenPct = KlimaLaenderApi.WbWert(18.0, 2021),
        )
        val expHoch = KlimaLaenderApi.berechneExpositionsIndex(hochCckp, hochWb)
        assertNotNull(expHoch)
        assertEquals(KlimaLaenderApi.ExpositionsStufe.HOCH, expHoch!!.stufe)
        assertTrue(expHoch.punktzahl >= 70.0)

        // Fehlende Faktoren duerfen nie als 0 gezaehlt werden: nur 2 hohe Faktoren -> immer noch hoch
        val teilExp = KlimaLaenderApi.berechneExpositionsIndex(hochCckp, null)
        assertNotNull(teilExp)
        assertEquals(2, teilExp!!.genutzteFaktoren)
        assertEquals(KlimaLaenderApi.ExpositionsStufe.HOCH, teilExp.stufe)
        assertNull(teilExp.uebergang)

        // Nur 1 Faktor -> zu wenig fuer einen Index
        val zuWenig = KlimaLaenderApi.berechneExpositionsIndex(
            KlimaLaenderApi.CckpLandStand(
                iso3 = "DEU",
                szenario = KlimaLaenderApi.Szenario.SSP245,
                zeitraum = KlimaLaenderApi.Zeitraum.MITTE,
                erwaermungGrad = KlimaLaenderApi.CckpSpanne(median = 1.5),
            ),
            null,
        )
        assertNull(zuWenig)
    }

    @Test
    fun texteSindZweisprachigVollstaendigUndOhneGesperrteQuellen() {
        val deKeys = KlimaLaender084Texte.schluessel(deutsch = true)
        val enKeys = KlimaLaender084Texte.schluessel(deutsch = false)
        assertEquals(deKeys, enKeys)
        assertTrue(deKeys.size >= 25)

        val gesperrt = listOf("ND-GAIN", "INFORM", "EM-DAT", "Climate Watch", "Swiss Re", "Swiss-Re")
        for (k in deKeys) {
            val de = KlimaLaender084Texte.text(true, k)
            val en = KlimaLaender084Texte.text(false, k)
            assertTrue("Leerer DE-Text fuer $k", de.isNotBlank())
            assertTrue("Leerer EN-Text fuer $k", en.isNotBlank())
            for (wort in gesperrt) {
                assertFalse("Gesperrte Quelle $wort in DE/$k", de.contains(wort, ignoreCase = true))
                assertFalse("Gesperrte Quelle $wort in EN/$k", en.contains(wort, ignoreCase = true))
            }
        }
        assertTrue(KlimaLaender084Texte.text(true, "quelle").contains("Weltbank CCKP / World Bank (CC BY 4.0)"))
        assertTrue(KlimaLaender084Texte.text(true, "bip.hinweis").contains("Kotz"))
    }
}
