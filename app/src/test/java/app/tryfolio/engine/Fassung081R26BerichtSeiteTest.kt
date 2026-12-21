package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.Runde17xTexte
import app.tryfolio.market.BerichtText
import app.tryfolio.market.SecBericht
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// round 26: business model, risks, current events, revenue countries, status of the management, euro value of the target, calculation of the earnings value, page layout.
class Fassung081R26BerichtSeiteTest {

    private fun yearFor(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0, zinsaufwand = 20.0 * f, gesamtschulden = 500.0 * f,
        kurzfristFinanzschulden = 50.0,
    )

    private fun allOf(d: ExportDaten, de: Boolean = true) = ExportBericht.reportOf(d, de).flatMap { it.befehle.filterIsInstance<SeitenText>() }.map { it.text }

    private fun fullValue(): ExportDaten = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = 100.0, aenderung = -2.0, stand = "22.11.2026 12:00", jahreWaehrung = "USD", eurJeEinheit = 0.9,
        beschreibung = "Testfirma baut Geräte.",
        jahre = listOf(yearFor("2024-01-31", 1.0), yearFor("2025-01-31", 1.5), yearFor("2026-01-31", 2.0)),
        multiplikatoren = ExportDaten.Multiplikatoren(kgv = 20.0, kuv = 8.4, gewinnJeAktie = 5.0),
        analysten = ExportDaten.Analysten(20, 2.0, 80.0, 120.0, 150.0),
        umsatzBericht = SecBericht.Auswertung(
            form = "10-K", jahr = 2026,
            segmente = listOf(SecBericht.Posten("Compute And Networking", 0.9), SecBericht.Posten("Graphics", 0.1)), segmenteStatus = 0,
            regionen = listOf(SecBericht.Posten("US", 0.5, l = "US", k = 3), SecBericht.Posten("TW", 0.2, l = "TW", k = 3)), regionenStatus = 0,
            kunden = listOf(SecBericht.Posten("Customer A", 0.22, k = 1, nr = "A"), SecBericht.Posten("Customer B", 0.15, k = 1, nr = "B")),
        ),
        firmentext = BerichtText.Firmentext(
            form = "10-K", eingang = "2026-02-26",
            geschaeft = listOf("Testfirma designs chips for data centers worldwide.", "Revenue comes from product sales."),
            segmente = listOf("Compute And Networking" to "Our Compute & Networking segment includes our data center platforms."),
            risiken = listOf("Export controls could limit our sales to China and other markets.", "We depend on a small number of customers for most of our revenue."),
            wettbewerber = listOf("AMD", "Intel"),
        ),
        aktuell = ExportDaten.Aktuell(
            zeilen = listOf("Umsatz, 3. Quartal 2025" to "57,00 Mrd. USD, +62 % zum Vorjahresquartal"),
            absaetze = listOf("Kurs seit der Meldung vom 17.11.2026: -20 %."),
            nachrichten = listOf(ExportDaten.Nachricht("Analyst stuft Testfirma ab", "Quelle", "20.11.2026")),
            quellen = "Quellen des Blocks.",
        ),
        umsatzLaender = listOf(ExportDaten.UmsatzLand("Taiwan", 0.2, 53.0, 2026)),
        konzern = ExportDaten.KonzernDaten("Testfirma Inc.", listOf("Jane Doe" to "Vorstandsvorsitzende"), 0, 0, null, stand = "22.11.2026", quelle = "Wikidata und SEC"),
        fuehrungswechsel = "Ex-Chef Max Muster wirbt für neue Firma",
        modellNotizen = listOf("Ertragswert ohne Wachstum: Gewinn je Aktie 3,78 USD geteilt durch Kapitalkosten 8 % ergibt 47,25 USD."),
        modelle = listOf(ExportDaten.ModellZeile("Ertragswert ohne Wachstum", "49,72 USD", "Kapitalkosten 8,0 %", "", 49.72), ExportDaten.ModellZeile("DCF", "150 USD", "", "", 150.0)),
    )

    @Test fun newSectionsAreInTheReport() {
        for (de in listOf(true, false)) {
            val t = allOf(fullValue(), de)
            for (k in listOf("akt.titel", "akt.nachrichten", "gm.titel", "gm.segmente", "ri.titel", "land.umsatz")) assertTrue(k, t.any { it.startsWith(ExportTexte.text(de, k).take(25)) })
            assertTrue(t.contains("Umsatz, 3. Quartal 2025"))
            assertTrue(t.any { it.contains("Analyst stuft Testfirma ab") })
            assertTrue(t.any { it.contains("Testfirma designs chips for data centers worldwide.") })
            assertTrue(t.any { it.contains("Our Compute & Networking segment includes") })
            assertTrue(t.any { it.contains("Export controls could limit our sales") })
            assertTrue(t.any { it.contains("AMD, Intel") })
            // customer concentration as a sentence, the bars of the major customers are dropped
            assertTrue(t.any { it.contains(ExportAktuell.customerSentence(fullValue().umsatzBericht!!, de)!!.take(30)) })
            assertFalse(t.contains(ExportTexte.text(de, "ub.kunden", listOf("2026"))))
            // revenue country with rating
            assertTrue(t.contains(ExportTexte.text(de, "land.umsatzZeile", listOf("Taiwan", ExportFormat.shareOf(0.2, 0, de)))))
            assertTrue(t.contains(ExportTexte.text(de, "land.punkteWert", listOf("53"))))
        }
    }

    @Test fun noDataNoPlaceholdersAndNoSections() {
        val d = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = 100.0, stand = "22.11.2026 12:00", beschreibung = "Nur eine Beschreibung.")
        val t = allOf(d)
        for (k in listOf("akt.titel", "gm.titel", "ri.titel", "land.umsatz", "konzern.wechsel")) assertFalse(k, t.any { it.startsWith(ExportTexte.text(true, k).take(20)) })
        assertEquals(listOf(ExportKapitel.GESCHAEFT, ExportKapitel.QUELLEN), ExportBericht.exportChapters(d.let { ExportDaten("T", "T", beschreibung = "x", kurve = List(5) { 1.0 }) }))
        // the current block alone or revenue countries alone are enough for the chapter
        assertTrue(ExportKapitel.GESCHAEFT in ExportBericht.exportChapters(ExportDaten("T", "T", aktuell = ExportDaten.Aktuell(emptyList(), listOf("x"), emptyList(), ""))))
        assertTrue(ExportKapitel.LAND in ExportBericht.exportChapters(ExportDaten("T", "T", umsatzLaender = listOf(ExportDaten.UmsatzLand("Taiwan", 0.2, 50.0, 2026)))))
    }

    @Test fun customerBarsStayWithoutSentence() {
        val u = SecBericht.Auswertung(form = "10-K", jahr = 2026, segmente = listOf(SecBericht.Posten("A", 1.0)), segmenteStatus = 0)
        val d = fullValue().let { ExportDaten(it.symbol, it.name, waehrung = "USD", kurs = 100.0, stand = it.stand, umsatzBericht = u, beschreibung = "x") }
        val t = allOf(d)
        assertTrue(t.any { it.startsWith(ExportTexte.text(true, "ub.quelleOhneKunden").take(40)) })
        assertFalse(t.any { it.contains("Kunden und Namen") })
    }

    @Test fun managementStatesDateAndLeadershipChange() {
        for (de in listOf(true, false)) {
            val t = allOf(fullValue(), de)
            assertTrue(t.any { it.startsWith(ExportTexte.text(de, "konzern.leitungStand", listOf("22.11.2026", if (de) "Wikidata und SEC" else "Wikidata und SEC")).take(60)) })
            assertTrue(t.any { it.startsWith(ExportTexte.text(de, "konzern.wechsel", listOf("")).take(50)) })
            assertTrue(t.any { it.contains("Ex-Chef Max Muster") })
            val kurz = ExportBericht.shortOverview(fullValue(), de).first().befehle.filterIsInstance<SeitenText>().map { it.text }
            assertTrue(kurz.any { it.startsWith(ExportTexte.text(de, "konzern.wechselKurz").take(30)) })
        }
        val ohne = allOf(fullValue().let { v -> ExportDaten(v.symbol, v.name, waehrung = "USD", kurs = 100.0, stand = v.stand, konzern = ExportDaten.KonzernDaten("Testfirma Inc.", listOf("Jane Doe" to "Vorstandsvorsitzende"), 0, 0, null, stand = "22.11.2026")) })
        assertFalse(ohne.any { it.startsWith("Besetzung prüfen") })
        // without naming sources a neutral wording is shown, never a fixed source
        assertTrue(ohne.any { it.startsWith("Besetzung der Leitung laut den Quellen der App, Stand der Abfrage 22.11.2026") })
    }

    @Test fun euroTargetValueAndExchangeRateOnceOnSummary() {
        for (de in listOf(true, false)) {
            val t = ExportBericht.shortOverview(fullValue(), de).first().befehle.filterIsInstance<SeitenText>().map { it.text }
            val fx = ExportTexte.text(de, "fx.kurs", listOf("USD", ExportFormat.numberFrom(0.9, 4, de)))
            assertEquals(1, t.count { it == fx })
            // target and euro value in one line (cleaned: ~ instead of the sign for approximately)
            val ziel = ExportFormat.priceFor(120.0, de) + " USD (~ " + ExportFormat.priceFor(108.0, de) + " EUR)"
            assertTrue(t.joinToString("|"), t.contains(ziel))
        }
        // a target in euros gets no euro value
        val eur = ExportDaten("T", "T", waehrung = "EUR", kurs = 100.0, aenderung = 1.0, stand = "x", eurJeEinheit = 1.0, analysten = ExportDaten.Analysten(10, 2.0, 80.0, 120.0, 150.0))
        assertFalse(ExportBericht.shortOverview(eur, true).first().befehle.filterIsInstance<SeitenText>().any { it.text.contains("Wechselkurs") })
    }

    @Test fun earningsValueCalculationAndPeriods() {
        val t = allOf(fullValue())
        assertTrue(t.any { it.startsWith("Ertragswert ohne Wachstum: Gewinn je Aktie 3,78 USD") })
        assertTrue(ExportTexte.text(true, "gl.Ertragswert").contains("Kasse minus Finanzschulden"))
        assertTrue(ExportTexte.text(false, "gl.Ertragswert").contains("cash minus financial debt"))
        // period of the average interest rate and of the earnings growth so far
        assertTrue(t.any { it.startsWith("Berücksichtigte Schulden ") && it.contains("Gesamtschulden von") })
        assertTrue(ExportTexte.text(true, "div.rendite").contains("12 Monate"))
    }

    @Test fun newTextsInBothLanguagesWithoutForbiddenCharacters() {
        val de = Runde17xTexte.allOf(true)
        val en = Runde17xTexte.allOf(false)
        assertEquals(de.keys, en.keys)
        for (k in de.keys) {
            assertEquals(k, Regex("\\{\\d\\}").findAll(de.getValue(k)).map { it.value }.toSet(), Regex("\\{\\d\\}").findAll(en.getValue(k)).map { it.value }.toSet())
            for (v in listOf(de.getValue(k), en.getValue(k))) {
                assertFalse(k, v.contains('–') || v.contains('—') || v.contains(';') || v.contains('?'))
                assertTrue(k, v.isNotBlank())
            }
        }
        for (k in listOf("akt.titel", "gm.titel", "ri.titel", "land.umsatz", "konzern.wechsel", "fx.kurs", "modelle.epvPlus", "bilanz.zinsPosten", "kund.satz10")) assertTrue(k, k in de)
    }

    @Test fun footnotesAreDarkerAndLarger() {
        val seiten = ExportBericht.reportOf(fullValue(), true)
        val fuss = seiten.last().befehle.filterIsInstance<SeitenText>().first { it.text == ExportTexte.text(true, "fuss.keineNur") }
        assertEquals(ExportFarbe.NOTIZ, fuss.farbe)
        assertTrue(fuss.groesse >= 7.4f)
        val notizen = seiten.flatMap { it.befehle.filterIsInstance<SeitenText>() }.filter { it.text.startsWith("Quellen des Blocks") }
        assertTrue(notizen.isNotEmpty() && notizen.all { it.farbe == ExportFarbe.NOTIZ && it.groesse >= 7.8f })
        // contrast against the background better than with the old gray
        fun brightness(c: Int) = (0.2126 * ((c shr 16) and 255) + 0.7152 * ((c shr 8) and 255) + 0.0722 * (c and 255))
        assertTrue(brightness(ExportFarbe.NOTIZ) < brightness(ExportFarbe.GRAU))
    }

    @Test fun sourcesStayOnOnePageIfTheyFit() {
        val d = fullValue().let { v ->
            ExportDaten(v.symbol, v.name, waehrung = "USD", kurs = 100.0, stand = v.stand, beschreibung = "x", kurve = List(5) { 1.0 }).also { r ->
                r.quellen = (1..10).map { "Quelle $it" to "Lizenz $it" }
            }
        }
        val seiten = ExportBericht.reportOf(d, true)
        val mitQuellen = seiten.filter { s -> s.befehle.filterIsInstance<SeitenText>().any { it.text.startsWith("Quelle ") } }
        assertEquals(1, mitQuellen.size)
    }
}
