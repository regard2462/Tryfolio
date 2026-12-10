package app.tryfolio.engine

import app.tryfolio.engine.QuellenAbweichung.SecWert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 07.12.2026: Abweichungsmarke, wenn ein Import von FMP oder EODHD vom SEC-Wert derselben Periode abweicht. Ohne Netz mit erfundenen Zahlen.
class Fassung0712AbweichungTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    private fun fund(vararg p: ImportFundamental.Periode, waehrung: String = "USD", quelle: String = "Financial Modeling Prep") =
        ImportFundamental.Fund("ABC", waehrung, quelle, p.toList())

    private fun jahr(ende: String, vararg w: Pair<String, Double>) = ImportFundamental.Periode(tag(ende), true, w.toMap())
    private fun quartal(ende: String, vararg w: Pair<String, Double>) = ImportFundamental.Periode(tag(ende), false, w.toMap())

    private fun fluss(feld: String, wert: Double, von: String, bis: String, eingereicht: String, form: String = "10-K", accn: String = "0000000000-24-000001") =
        SecWert(feld, wert, "USD", FaktQuelle(form, tag(von), tag(bis), tag(eingereicht), accn))

    private fun bestand(feld: String, wert: Double, stichtag: String, eingereicht: String, form: String = "10-K") =
        SecWert(feld, wert, "USD", FaktQuelle(form, null, tag(stichtag), tag(eingereicht), "0000000000-24-000002"))

    private val secJahr = fluss("umsatz", 100.0, "2023-01-01", "2023-12-31", "2024-02-10")

    @Test fun schwelleFuenfProzent() {
        // Genau 5 % abweichend: keine Marke; ab 5,1 % ja, in beide Richtungen
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 105.0)), listOf(secJahr)).isEmpty())
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 95.0)), listOf(secJahr)).isEmpty())
        val hoch = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 105.1)), listOf(secJahr)).single()
        assertEquals(5.1, hoch.prozent, 1e-9)
        assertEquals(100.0, hoch.sec, 0.0)
        assertEquals(105.1, hoch.eigen, 0.0)
        assertTrue(hoch.jahr)
        assertEquals(tag("2023-12-31"), hoch.ende)
        val tief = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 94.0)), listOf(secJahr)).single()
        assertEquals(-6.0, tief.prozent, 1e-9)
    }

    @Test fun vorzeichenUndNull() {
        val dreh = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to -50.0)), listOf(secJahr)).single()
        assertEquals(-150.0, dreh.prozent, 1e-9)
        // SEC-Wert 0: kein Verhaeltnis, keine Marke
        val null0 = fluss("umsatz", 0.0, "2023-01-01", "2023-12-31", "2024-02-10")
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 10.0)), listOf(null0)).isEmpty())
        // Verlust gegen Verlust: Prozent bezieht sich auf den Betrag
        val verlust = fluss("gewinn", -200.0, "2023-01-01", "2023-12-31", "2024-02-10")
        val v = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "gewinn" to -150.0)), listOf(verlust)).single()
        assertEquals(25.0, v.prozent, 1e-9)
    }

    @Test fun quartalGegenZeitraumSeitJahresbeginn() {
        // Die SEC meldet zum 30.06. nur 181 Tage (Halbjahr): kein Partner fuer ein Quartal, keine Marke
        val halbjahr = fluss("umsatz", 250.0, "2024-01-01", "2024-06-30", "2024-08-01", "10-Q")
        assertTrue(QuellenAbweichung.vergleichen(fund(quartal("2024-06-30", "umsatz" to 100.0)), listOf(halbjahr)).isEmpty())
        // Mit dem Quartal (91 Tage) daneben gilt dieses
        val q2 = fluss("umsatz", 120.0, "2024-04-01", "2024-06-30", "2024-08-01", "10-Q")
        val a = QuellenAbweichung.vergleichen(fund(quartal("2024-06-30", "umsatz" to 100.0)), listOf(halbjahr, q2)).single()
        assertFalse(a.jahr)
        assertEquals(120.0, a.sec, 0.0)
        assertEquals(-100.0 / 6, a.prozent, 1e-9)
        // Ein Jahresimport findet keinen Partner in einem Quartal
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2024-06-30", "umsatz" to 100.0)), listOf(q2)).isEmpty())
    }

    @Test fun einheitMussGleichSein() {
        val abw = jahr("2023-12-31", "umsatz" to 150.0)
        assertEquals(1, QuellenAbweichung.vergleichen(fund(abw), listOf(secJahr)).size)
        assertTrue(QuellenAbweichung.vergleichen(fund(abw, waehrung = "EUR"), listOf(secJahr)).isEmpty())
        assertTrue(QuellenAbweichung.vergleichen(fund(abw, waehrung = ""), listOf(secJahr)).isEmpty())
        // SEC-Wert in anderer Einheit zaehlt nicht
        val euro = SecWert("umsatz", 100.0, "EUR", secJahr.q)
        assertTrue(QuellenAbweichung.vergleichen(fund(abw), listOf(euro)).isEmpty())
        assertEquals(1, QuellenAbweichung.vergleichen(fund(abw, waehrung = "usd"), listOf(secJahr)).size)
    }

    @Test fun nurAnbieterMitSchluessel() {
        val abw = jahr("2023-12-31", "umsatz" to 150.0)
        for (n in listOf("Financial Modeling Prep", "FMP", "EODHD")) assertEquals(n, 1, QuellenAbweichung.vergleichen(fund(abw, quelle = n), listOf(secJahr)).size)
        assertTrue(QuellenAbweichung.vergleichen(fund(abw, quelle = "Datei"), listOf(secJahr)).isEmpty())
        assertEquals("EODHD", QuellenAbweichung.vergleichen(fund(abw, quelle = "EODHD"), listOf(secJahr)).single().anbieter)
    }

    @Test fun neufassungDerPeriode() {
        // Erst 100 gemeldet, ein Jahr spaeter als Vergleichswert 110 (Neufassung). Der Import trifft die neue Fassung: keine Marke
        val neu = fluss("umsatz", 110.0, "2023-01-01", "2023-12-31", "2025-02-12", accn = "0000000000-25-000001")
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 110.0)), listOf(secJahr, neu)).isEmpty())
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 100.0)), listOf(neu, secJahr)).isEmpty())
        // Der Import trifft keine: verglichen wird mit der zuerst eingereichten Fassung, der Hinweis auf die Neufassung steht dabei
        val a = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 130.0)), listOf(neu, secJahr)).single()
        assertEquals(100.0, a.sec, 0.0)
        assertTrue(a.neugefasst)
        assertEquals("0000000000-24-000001", a.q.accn)
        assertEquals(QuellenAbweichung.FASSUNG, XbrlFassung.Regel.ZUERST)
        // Ohne Neufassung kein Hinweis
        assertFalse(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 130.0)), listOf(secJahr)).single().neugefasst)
    }

    @Test fun fehlendePeriodeOhneMarke() {
        val a = jahr("2023-12-31", "umsatz" to 150.0)
        // Keine SEC-Zahl zu diesem Feld oder dieser Periode
        assertTrue(QuellenAbweichung.vergleichen(fund(a), emptyList()).isEmpty())
        assertTrue(QuellenAbweichung.vergleichen(fund(a), listOf(fluss("umsatz", 100.0, "2022-01-01", "2022-12-31", "2023-02-10"))).isEmpty())
        assertTrue(QuellenAbweichung.vergleichen(fund(a), listOf(fluss("gewinn", 100.0, "2023-01-01", "2023-12-31", "2024-02-10"))).isEmpty())
        // Berichtstag bis fuenf Tage neben dem Ende der SEC-Periode zaehlt (EODHD nennt den Monatsletzten), sechs nicht
        val sep = fluss("umsatz", 100.0, "2023-09-24", "2024-09-28", "2024-11-01")
        assertEquals(1, QuellenAbweichung.vergleichen(fund(jahr("2024-09-30", "umsatz" to 150.0)), listOf(sep)).size)
        assertEquals(1, QuellenAbweichung.vergleichen(fund(jahr("2024-10-03", "umsatz" to 150.0)), listOf(sep)).size)
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2024-10-04", "umsatz" to 150.0)), listOf(sep)).isEmpty())
    }

    @Test fun juengstePeriodeMitPartnerEntscheidet() {
        // Die neueste Periode des Imports hat keinen Partner (noch nicht bei der SEC): die davor wird verglichen
        val f = fund(jahr("2024-12-31", "umsatz" to 500.0), jahr("2023-12-31", "umsatz" to 150.0))
        val a = QuellenAbweichung.vergleichen(f, listOf(secJahr)).single()
        assertEquals(tag("2023-12-31"), a.ende)
        // Ist die juengste Periode mit Partner in Ordnung, steht keine Marke, auch wenn eine aeltere abwich
        val sec24 = fluss("umsatz", 500.0, "2024-01-01", "2024-12-31", "2025-02-10")
        assertTrue(QuellenAbweichung.vergleichen(f, listOf(secJahr, sec24)).isEmpty())
    }

    @Test fun bestandAmStichtag() {
        val f = fund(jahr("2023-12-31", "aktiva" to 1_300.0), quartal("2024-03-31", "kasse" to 40.0))
        val sec = listOf(bestand("aktiva", 1_000.0, "2023-12-31", "2024-02-10"), bestand("kasse", 40.5, "2024-03-31", "2024-05-02", "10-Q"))
        val a = QuellenAbweichung.vergleichen(f, sec)
        assertEquals(1, a.size)
        assertEquals("aktiva", a.single().feld)
        assertEquals(30.0, a.single().prozent, 1e-9)
        // Ein Fluss ohne Anfangstag taugt nicht fuer einen Bestand und ein Bestand nicht fuer einen Fluss
        assertTrue(QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 150.0)), listOf(bestand("umsatz", 100.0, "2023-12-31", "2024-02-10"))).isEmpty())
    }

    @Test fun felderOhneEindeutigenBegriffBleibenWeg() {
        // EBITDA, Schulden und freier Cashflow stehen nicht in der Liste
        val schluessel = QuellenAbweichung.FELDER.map { it.schluessel }
        for (x in listOf("ebitda", "schulden", "fcf", "eps")) assertFalse(x, x in schluessel)
        assertTrue(schluessel.all { it in ImportFundamental.FELDER })
        val f = fund(jahr("2023-12-31", "ebitda" to 150.0, "eps" to 9.0))
        assertTrue(QuellenAbweichung.vergleichen(f, listOf(fluss("ebitda", 100.0, "2023-01-01", "2023-12-31", "2024-02-10"))).isEmpty())
    }

    // ------------------------------------------------------------ companyfacts lesen

    private val facts = """
        {"cik":1,"facts":{"us-gaap":{
          "Revenues":{"units":{"USD":[
            {"start":"2023-01-01","end":"2023-12-31","val":100,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"},
            {"start":"2023-10-01","end":"2023-12-31","val":28,"accn":"0000000001-24-000001","form":"8-K","filed":"2024-02-10"}
          ]}},
          "RevenueFromContractWithCustomerExcludingAssessedTax":{"units":{"USD":[
            {"start":"2023-01-01","end":"2023-12-31","val":999,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"},
            {"start":"2022-01-01","end":"2022-12-31","val":80,"accn":"0000000001-23-000001","form":"10-K","filed":"2023-02-10"},
            {"start":"2024-04-01","end":"2024-06-30","val":27,"accn":"0000000001-24-000009","form":"10-Q","filed":"2024-08-01"}
          ]}},
          "Assets":{"units":{"USD":[{"end":"2023-12-31","val":500,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"}]}},
          "StockholdersEquity":{"units":{"EUR":[{"end":"2023-12-31","val":5,"accn":"x","form":"10-K","filed":"2024-02-10"}]}}
        }}}
    """.trimIndent()

    @Test fun secLesenNimmtBerichteUndVorrangDerBegriffe() {
        val l = QuellenAbweichung.secLesen(facts)
        val umsatz = l.filter { it.feld == "umsatz" }
        // 8-K zaehlt nicht; der zweite Begriff liefert nur Perioden, die der erste nicht kennt (nicht die 999 fuer 2023)
        assertEquals(setOf(100.0, 80.0, 27.0), umsatz.map { it.wert }.toSet())
        assertEquals(3, umsatz.size)
        assertEquals("10-Q", umsatz.single { it.wert == 27.0 }.q.form)
        assertEquals(1, l.count { it.feld == "aktiva" })
        assertNull(l.firstOrNull { it.feld == "aktiva" }?.q?.beginn)
        // Einheit EUR wird nicht gelesen
        assertEquals(0, l.count { it.feld == "eigenkapital" })
        assertTrue(QuellenAbweichung.secLesen("kein json").isEmpty())
        assertTrue(QuellenAbweichung.secLesen("{\"facts\":{}}").isEmpty())
    }

    @Test fun vonDerDateiBisZurMarke() {
        val sec = QuellenAbweichung.secLesen(facts)
        val a = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 120.0, "aktiva" to 505.0)), sec)
        assertEquals(1, a.size)
        val x = a.single()
        assertEquals("umsatz", x.feld)
        assertEquals(100.0, x.sec, 0.0)
        assertEquals(20.0, x.prozent, 1e-9)
        assertNotNull(x.q.adresse("1"))
        assertEquals("10-K", x.q.form)
    }

    @Test fun anbieterErkennung() {
        assertTrue(QuellenAbweichung.anbieterMitSchluessel("Financial Modeling Prep"))
        assertTrue(QuellenAbweichung.anbieterMitSchluessel("EODHD"))
        assertTrue(QuellenAbweichung.anbieterMitSchluessel("FMP"))
        assertFalse(QuellenAbweichung.anbieterMitSchluessel("Datei"))
        assertFalse(QuellenAbweichung.anbieterMitSchluessel(""))
    }

    @Test fun markeNurAnDerZeileMitDemImportWert() {
        val sec = QuellenAbweichung.secLesen(facts)
        val liste = QuellenAbweichung.vergleichen(fund(jahr("2023-12-31", "umsatz" to 120.0)), sec)
        val ende = tag("2023-12-31")
        // Zeile zeigt den Wert des Imports, Jahresseite, richtiger Berichtstag: Marke
        assertNotNull(QuellenAbweichung.fuerAnzeige(liste, "umsatz", true, ende, 120.0))
        assertNotNull(QuellenAbweichung.fuerAnzeige(liste, "umsatz", true, ende + 3, 120.4))
        // Die Seite hat den Wert mit dem Jahresabschluss abgeglichen und zeigt eine andere Zahl: keine Marke
        assertNull(QuellenAbweichung.fuerAnzeige(liste, "umsatz", true, ende, 101.0))
        // Quartalsseite, anderes Feld, anderer Berichtstag: keine Marke
        assertNull(QuellenAbweichung.fuerAnzeige(liste, "umsatz", false, ende, 120.0))
        assertNull(QuellenAbweichung.fuerAnzeige(liste, "gewinn", true, ende, 120.0))
        assertNull(QuellenAbweichung.fuerAnzeige(liste, "umsatz", true, ende - 40, 120.0))
    }
}
