package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.Runde17xTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Korrekturrunde 17, Umsetzer X: zweiter Leserbericht zu den Exporten (Aktie, ETF, Krypto, CSV, JSON).
class Fassung081X2Test {

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    private fun jahre(): List<Qualitaet.Jahr> = (2022..2025).mapIndexed { i, y ->
        Qualitaet.Jahr(
            ende = "$y-12-31", waehrung = "USD", umsatz = 300e9 + i * 30e9, nettogewinn = 80e9 + i * 8e9, bilanzsumme = 350e9, verbindlichkeiten = 280e9,
            cashflow = 100e9, freierCashflow = 90e9, bruttogewinn = 150e9, umlaufvermoegen = 140e9, kurzfristSchulden = 120e9, langfristSchulden = 100e9, aktien = 15e9,
        )
    }

    private val BESCHREIBUNG = "Das Unternehmen entwickelt, fertigt und verkauft Smartphones, Computer, Tablets und Zubehör und bietet dazu Software und Dienste an. " +
        "Die Produkte werden über eigene Läden, Online-Shops und Händler verkauft. Die Firma sitzt in Kalifornien und beschäftigt weltweit viele Menschen. "

    // Fixture nach dem Muster des Leserberichts (Apple): Kurs ueber allen acht Modellwerten, Waage mit Punkten, viele Kapitel
    internal fun apfel(beschreibungen: Int = 3): ExportDaten {
        val modelle = listOf(
            "Ertragswert ohne Wachstum" to 100.69, "Peter Lynch (PEGY)" to 120.0, "DCF" to 240.09, "Graham-Zahl" to 250.0, "Dividendenmodell (Gordon)" to 260.0,
            "Residualeinkommen" to 280.0, "KGV gegen Branche" to 307.38, "KGV gegen eigene Historie" to 320.81,
        )
        val kurs = 353.6
        val d = ExportDaten(
            symbol = "AAPL", name = "Apple", waehrung = "USD", kurs = kurs, aenderung = 0.48, stand = "19.11.2026 01:41 (UTC+1)",
            kursStand = "Kurs von 18.11.2026 16:00 (UTC-5), NasdaqGS",
            kurve = List(250) { 250.0 + it * 0.4 } + kurs, kurveZeit = List(251) { 1_760_000_000_000L + it * 86_400_000L }, kurveVon = "18.11.2025", kurveBis = "18.11.2026",
            sektor = "Technologie", branche = "Unterhaltungselektronik", land = "Vereinigte Staaten", mitarbeiter = 166000,
            beschreibung = BESCHREIBUNG.repeat(beschreibungen), beschreibungWikipedia = true,
            jahre = jahre(), jahreWaehrung = "USD",
            piotroski = Qualitaet.Piotroski("2025", "2024", Qualitaet.Punkt.entries.mapIndexed { i, p -> Qualitaet.Pruefung(p, i % 3 != 0) }),
            altman = Qualitaet.Altman(13.04, Qualitaet.Zone.SICHER, 1.0, 1.0, 1.0, 1.0, 1.0),
            multiplikatoren = ExportDaten.Multiplikatoren(
                kgv = 39.2, kgvErwartet = 33.0, kbv = 55.0, kuv = 10.0, evEbitda = 28.0, boersenwert = 5.12e12, unternehmenswert = 5.2e12, gewinnJeAktie = 9.01, brancheKgv = 19.8,
            ),
            modelle = modelle.map { (n, v) -> ExportDaten.ModellZeile(n, ExportFormat.preis(v, true) + " USD", "Gewinn je Aktie 9,01 USD", ExportFormat.prozentKlug((v - kurs) / v * 100.0, true, true), v) },
            urteil = ExportDaten.Urteil(
                "Halten", 268.7, -0.316, "Kurs über allen Modellwerten", "Methode", "173,46 bis 308,35 USD", "USD", Bewertungsmodelle.Einstufung.HALTEN,
                herleitung = listOf("Grundschwellen: Kaufen ab +25 %, Verkaufen unter -25 %.", "Die Waage +45 senkt beide Schwellen um 6,9 Punkte."),
                grenzen = listOf("Rechnung auf Annahmen, keine Prognose."), grenzeKurz = "Die Einordnung sagt nichts über die Zukunft.",
                spanneAlle = "100,69 bis 320,81 USD", grund = "Warum Halten: Die Sicherheitsmarge -31,6 % liegt zwischen den Schwellen -31,9 % und +18,1 %.", anzahl = 8,
                warnung = "Die Modelle sind uneinig: Der höchste Wert ist das 3,2-Fache des niedrigsten.",
            ),
            analysten = ExportDaten.Analysten(39, 2.2, 250.0, 297.0, 350.0),
            dividende = DividendenUeberblick.Werte(0.3, 0.97, 5.0, 15.0, null, null, listOf(2018 to 0.6, 2019 to 0.7, 2020 to 0.8, 2021 to 0.85, 2022 to 0.9, 2023 to 0.95, 2024 to 1.0, 2025 to 1.03), 8, 5.0, null),
            insider = (1..20).map { ExportDaten.InsiderZeile("2026-0${1 + it % 9}-1${it % 9}", "Jennifer Newstead", "General Counsel", false, 1.2e6 * it, "USD") },
            insiderQuellen = listOf("sec"),
            halter = listOf(ExportDaten.Halter("Hasso Plattner Foundation", 6.6, "2022-06-21"), ExportDaten.Halter("Anteilseigner B", 3.1, "2025-01-02")),
            historie = listOf(
                ExportDaten.Historie("KGV", List(8) { 30.0 + it }, 33.2, 39.2, "2023", "2026"),
                ExportDaten.Historie("KUV", List(8) { 8.0 + it * 0.2 }, 9.0, 10.0, "2023", "2026"),
            ),
            landRisiko = ExportDaten.LandDaten("Vereinigte Staaten", 53.0, listOf("BASIS" to 72.0, "SANKTIONEN_EU" to -10.0, "STRUKTUR" to -9.0), listOf("Präsidialrepublik, Bundesstaat", "Präsident mit Amtszeit von vier Jahren")),
            konzern = ExportDaten.KonzernDaten("Apple Inc.", listOf("Timothy D. Cook" to "CEO (Vorstandsvorsitz)", "Jennifer Newstead" to "Chefjurist"), 38, 19, null),
            szenarien = ExportDaten.SzenarienDaten(
                listOf(ExportDaten.SzenarioZeile("Zinsen plus 1 Prozentpunkt", -0.05, -0.02), ExportDaten.SzenarioZeile("Ölpreis plus 20 %", -0.03, 0.01)),
                listOf(ExportDaten.Krise("Dotcom-Blase", "24.03.2000 bis 09.10.2002", -0.3, -0.45), ExportDaten.Krise("Finanzkrise", "09.10.2007 bis 09.03.2009", -0.5, -0.55)),
                1.2, listOf(ExportDaten.Ereignis("Blockade von Taiwan", true, "braucht Halbleiter"), ExportDaten.Ereignis("Sperrung der Straße von Hormus", false, "")),
            ),
            markt = ExportDaten.MarktDaten("S&P 500", 0.107, 0.05, 24.6, 5.07, 0.318, List(60) { 100.0 + it }, List(60) { 100.0 + it * 0.5 }, "18.11.2026"),
            nachrichten = (1..8).map { ExportDaten.Nachricht("Apple meldet Meldung Nummer $it zum Geschäft", "Quelle", "1$it.11.2026") },
            nachrichtenGesamt = 18,
            waage = ExportDaten.WaageDaten(
                45,
                listOf(
                    ExportDaten.WaagePunkt(true, 1.5, "Das Umsatzwachstum liegt bei 10 % pro Jahr"), ExportDaten.WaagePunkt(true, 1.0, "Die Nettokasse beträgt 50 Mrd. USD"),
                    ExportDaten.WaagePunkt(true, 1.5, "Der freie Cashflow ist positiv"), ExportDaten.WaagePunkt(false, 0.5, "Insider verkaufen"),
                    ExportDaten.WaagePunkt(false, 1.0, "Die Bewertung ist hoch"),
                ),
            ),
        )
        d.quellen = listOf("Yahoo Finance" to "Daten des Anbieters", "Wikipedia" to "CC BY-SA 4.0")
        d.luecken = listOf("LEITUNG" to "Leitung: Die Quellen nennen keine Personen.", "BETA" to "Beta: nicht verfügbar.")
        return d
    }

    // Fixture nach dem Muster des Leserberichts (Volkswagen): zwei Modelle, Buchwert und Branchen-KGV unplausibel
    private fun vw(): ExportDaten = ExportDaten(
        symbol = "VOW3.DE", name = "Volkswagen Vz.", waehrung = "EUR", kurs = 65.16, stand = "19.11.2026 01:41 (UTC+1)", kursStand = "Kurs von 18.11.2026 17:35 (UTC+1), XETRA",
        kurve = List(250) { 70.0 - it * 0.02 } + 65.16, kurveVon = "18.11.2025", kurveBis = "18.11.2026",
        jahre = jahre(), jahreWaehrung = "EUR",
        multiplikatoren = ExportDaten.Multiplikatoren(kgv = 30.9, kbv = 0.2, evEbitda = 9.0, boersenwert = 32.7e9, gewinnJeAktie = 2.11, brancheKgv = 16.3),
        modelle = listOf(ExportDaten.ModellZeile("DCF", "216,02 EUR", "Gewinn je Aktie 2,11 EUR", "+70 %", 216.02), ExportDaten.ModellZeile("Graham-Zahl", "251,89 EUR", "Buchwert je Aktie 984,72 EUR", "+74 %", 251.89)),
        urteil = ExportDaten.Urteil(
            "", 233.95, 0.72, "", "Methode", "216,02 bis 251,89 EUR", "EUR", null, grund = "Keine Einstufung: Nur 2 Modelle haben einen Wert, ein Urteil braucht mindestens 3. Die Werte zeigen nur eine Spanne.",
            spanneAlle = "216,02 bis 251,89 EUR", anzahl = 2,
        ),
        keineEinstufung = "nur 2 Modelle haben einen Wert, ein Urteil braucht mindestens 3",
        dividende = DividendenUeberblick.Werte(8.1, 5.26, null, 249.0, null, null, listOf(2022 to 26.6, 2023 to 3.96, 2024 to 9.06), 0, null, null),
    ).also { it.quellen = listOf("Yahoo Finance" to "Daten des Anbieters") }

    // ---------------------------------------------------------------- Regeln der Einstufung

    @Test fun zweiModelleTragenKeinUrteil() {
        assertFalse(Runde17x.tragfaehig(2))
        // [0.90, dritte Runde] auch drei Modelle tragen kein Urteil: Mindestzahl vier
        assertFalse(Runde17x.tragfaehig(3))
        assertTrue(Runde17x.tragfaehig(4))
        val k = texte(ExportBericht.kurzuebersicht(vw(), true).first())
        assertTrue(k.any { it.startsWith("Keine Einstufung: nur 2 Modelle") })
        assertFalse(k.contains("Kaufen"))
        assertFalse(k.contains("Unterbewertet"))
    }

    @Test fun unplausibleEingabenDerModelleFallenWeg() {
        // Volkswagen: 984,72 je Aktie mal 502 Mio. Aktien (Boersenwert durch Kurs) gegen 206 Mrd. EUR Eigenkapital
        assertFalse(Runde17x.buchwertOk(984.72, 32.72e9 / 65.16, 206e9))
        assertTrue(Runde17x.buchwertOk(410.0, 32.72e9 / 65.16, 206e9))
        assertTrue(Runde17x.buchwertOk(5.0, null, 74e9))
        assertNull(Runde17x.brancheKgvOk(119.6))
        assertNull(Runde17x.brancheKgvOk(2.0))
        assertEquals(34.3, Runde17x.brancheKgvOk(34.3)!!, 1e-9)
        assertEquals(206e9, Runde17x.eigenkapital(listOf(Qualitaet.Jahr("2025-12-31", bilanzsumme = 644.47e9, verbindlichkeiten = 438.47e9)))!!, 1e6)
    }

    @Test fun kursUeberAllenWertenUndStreuung() {
        assertEquals(1, Runde17x.lage(353.6, listOf(100.0, 320.0)))
        assertEquals(-1, Runde17x.lage(50.0, listOf(100.0, 320.0)))
        assertEquals(0, Runde17x.lage(200.0, listOf(100.0, 320.0)))
        assertNull(Runde17x.lage(null, listOf(100.0)))
        assertEquals(3.2, Runde17x.streuung(listOf(100.0, 320.0))!!, 1e-9)
        val k = texte(ExportBericht.kurzuebersicht(apfel(), true).first())
        assertTrue(k.contains("Kurs über allen Modellwerten"))
        assertTrue(k.any { it.startsWith("Die Modelle sind uneinig") })
    }

    @Test fun margeMitEinerNachkommastelleUndEinerRundung() {
        assertEquals("-31,6 %", ExportFormat.anteilKlug(-0.316, true, true))
        assertEquals("+25 %", ExportFormat.prozentKlug(25.0, true, true))
        assertEquals("-31.9%", ExportFormat.prozentKlug(-31.9, false, true))
    }

    // ---------------------------------------------------------------- Waage

    @Test fun waageZeigtPunkteMitGewichtUndSumme() {
        val alle = ExportBericht.bericht(apfel(), true).flatMap { texte(it) }
        assertTrue(alle.contains(ExportTexte.text(true, "waage.titel")))
        assertTrue(alle.contains("Das Umsatzwachstum liegt bei 10 % pro Jahr"))
        // dafuer 1,5 + 1,0 + 1,5 = 4,0; dagegen 0,5 + 1,0 = 1,5; (4 minus 1,5) durch 5,5 = +45
        assertTrue(alle.contains("Summe dafür") && alle.contains("4,0"))
        assertTrue(alle.any { it.startsWith("Waage = (4,0 minus 1,5) geteilt durch (4,0 plus 1,5) = +45, aus 5 Punkten") })
        assertEquals(45, Runde17x.waageWert(4.0, 1.5))
    }

    // ---------------------------------------------------------------- Zahlen aus einer Quelle, Datum

    @Test fun datumOhneUhrzeit() {
        assertEquals("18 Nov 2026", ExportBericht.datumTeil("18 Nov 2026 19:14 (UTC+1)"))
        assertEquals("18.11.2026", ExportBericht.datumTeil("18.11.2026 19:14 (UTC+1)"))
    }

    @Test fun abweichendeKennzahlImKapitelBekommtEinenHinweis() {
        val d = apfel()
        val mit = ExportDaten(
            symbol = d.symbol, name = d.name, waehrung = "USD", kurs = 353.6, stand = d.stand, kurve = d.kurve, multiplikatoren = d.multiplikatoren,
            historie = listOf(ExportDaten.Historie("EV_EBITDA", List(8) { 3.0 + it * 0.1 }, 3.4, 3.1, "2023", "2026", kapitelWert = 9.0)),
        )
        mit.quellen = d.quellen
        val t = ExportBericht.bericht(mit, true).flatMap { texte(it) }
        assertTrue(t.any { it.startsWith("EV/EBITDA: Das Kapitel Bewertung nennt 9,0×") })
    }

    @Test fun kennzahlenOhneWertStehenMitHinweis() {
        val d = ExportDaten(
            symbol = "ML.PA", name = "Michelin", waehrung = "EUR", kurs = 32.22, stand = "19.11.2026 01:41 (UTC+1)", kurve = List(60) { 30.0 + it * 0.04 },
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 14.3),
        )
        d.quellen = listOf("Yahoo Finance" to "Daten")
        val t = texte(ExportBericht.kurzuebersicht(d, true).first())
        assertTrue(t.any { it.startsWith("Nicht verfügbar: KGV erwartet, KBV, KUV, EV/EBITDA") })
    }

    // ---------------------------------------------------------------- Layout

    private fun letzteInhaltszeile(s: ExportSeite): SeitenText? =
        s.befehle.filterIsInstance<SeitenText>().filter { it.y < ExportBericht.HOEHE - 52f }.maxByOrNull { it.y }

    @Test fun keineUeberschriftAllein() {
        for (de in listOf(true, false)) {
            for (n in 0..30 step 2) {
                val seiten = ExportBericht.bericht(apfel(n), de)
                seiten.drop(1).forEachIndexed { i, s ->
                    val z = letzteInhaltszeile(s) ?: return@forEachIndexed
                    // Ueberschriften: Kapitel 14 pt fett, Unterkapitel 9,5 pt fett
                    assertFalse("Seite ${i + 2}, $n Beschreibungen, de=$de: Ueberschrift am Seitenende: ${z.text}", z.fett && (z.groesse == 14f || z.groesse == 9.5f))
                }
            }
        }
    }

    @Test fun verzeichnisNenntDieSeiteMitDemInhalt() {
        for (n in listOf(0, 6, 12, 18, 24)) {
            val seiten = ExportBericht.bericht(apfel(n), true)
            val zwei = seiten[1].befehle.filterIsInstance<SeitenText>()
            val inhaltY = zwei.first { it.text == ExportTexte.text(true, "kap.inhalt") }.y
            val rechts = zwei.filter { it.aus == SeitenAusrichtung.RECHTS && it.fett && it.groesse == 8.6f && it.y > inhaltY && it.text.toIntOrNull() != null }.sortedBy { it.y }
            val reihe = ArrayList<SeitenText>()
            for (r in rechts) { if (reihe.isEmpty() || kotlin.math.abs(r.y - reihe.last().y - 12.5f) < 0.02f) reihe += r else break }
            val links = reihe.map { r -> zwei.first { it.aus == SeitenAusrichtung.LINKS && kotlin.math.abs(it.y - r.y) < 0.02f && it.groesse == 8.6f }.text }
            links.zip(reihe).drop(1).forEach { (titel, r) ->
                val s = seiten[r.text.toInt() - 1]
                // die Ueberschrift steht auf der genannten Seite und nicht ganz unten (dann folgt der Inhalt auf der naechsten)
                val kopf = s.befehle.filterIsInstance<SeitenText>().first { it.text == titel && it.groesse == 14f }
                assertTrue("$titel steht auf Seite ${r.text} zu weit unten", kopf.y < ExportBericht.HOEHE - 140f)
            }
        }
    }

    @Test fun modelleKastenWiederholtDieKurzfassungNicht() {
        val seiten = ExportBericht.bericht(apfel(), true)
        val ab2 = seiten.drop(1).flatMap { texte(it) }
        // Seite 1 zeigt den Kasten mit Spanne und Kursziel, ab Seite 2 steht die Zahlen nicht noch einmal
        assertTrue(texte(seiten[0]).contains(ExportTexte.text(true, "urteil.kursziel")))
        assertFalse(ab2.contains(ExportTexte.text(true, "urteil.kursziel")))
        assertFalse(ab2.contains(ExportTexte.text(true, "urteil.alle", listOf("8"))))
        // die Tabelle der Modelle traegt eine Ueberschrift fuer die Marge und die Formel dazu
        assertTrue(ab2.contains(ExportTexte.text(true, "modelle.wert")))
        assertTrue(ab2.any { it.startsWith("Marge je Modell = (Modellwert minus Kurs) geteilt durch Modellwert") })
    }

    @Test fun glossarNenntDieBegriffeDerModelle() {
        val alle = ExportBericht.bericht(apfel().let { d ->
            ExportDaten(
                symbol = d.symbol, name = d.name, waehrung = "USD", kurs = 353.6, stand = d.stand, kurve = d.kurve, multiplikatoren = d.multiplikatoren, altman = d.altman,
                modelle = listOf(
                    ExportDaten.ModellZeile("DCF", "1 USD", "", "", 1.0), ExportDaten.ModellZeile("Ertragswert ohne Wachstum", "1 USD", "", "", 1.0),
                    ExportDaten.ModellZeile("Peter Lynch (PEGY)", "1 USD", "", "", 1.0), ExportDaten.ModellZeile("EV/EBIT gegen eigene Historie", "1 USD", "", "", 1.0),
                ),
            ).also { it.quellen = d.quellen }
        }, true).flatMap { texte(it) }
        for (k in listOf("Diskontsatz:", "Dauerwachstum:", "Ertragswert ohne Wachstum:", "PEGY:", "EV/EBIT:")) assertTrue(k, alle.any { it.startsWith(k) })
        assertTrue(alle.any { it.startsWith("Altman Z-Score") && it.contains("2,99") && it.contains("1,81") })
    }

    // ---------------------------------------------------------------- Nachrichten, Insider, Halter, Namen

    private fun m(titel: String, tageZurueck: Int = 3) = ExportHilfen.Meldung(titel, "Quelle", 1_800_000_000_000L - tageZurueck * 86_400_000L)

    @Test fun nachrichtenOhneRestaurantfuehrerBeiMichelin() {
        val liste = listOf(
            m("Kulinarik im Stanglwirt: 14 Michelin-Sterne"), m("MICHELIN Key Hotels 2026 ausgezeichnet"), m("Nach dem Michelin-Stern: Porte Neuf in Detmold"),
            m("Michelin kündigt neue Reifenwerke in Indien an"), m("Michelin hebt Prognose für den Umsatz an"),
        )
        val a = ExportHilfen.nachrichten(liste, "Michelin", "ML.PA", 1_800_000_000_000L + 86_400_000L, branche = "Auto Parts")
        assertEquals(listOf("Michelin kündigt neue Reifenwerke in Indien an", "Michelin hebt Prognose für den Umsatz an").sorted(), a.behalten.map { it.titel }.sorted())
        // Ein Restaurantbetreiber behaelt solche Meldungen
        val r = ExportHilfen.nachrichten(listOf(m("Neue Michelin-Sterne fuer das Haus")), "Michelin Gastro Holding", "MGH", 1_800_000_000_000L + 86_400_000L, branche = "Restaurants")
        assertEquals(1, r.behalten.size)
    }

    @Test fun insiderMeldungInNachrichtenErkannt() {
        assertTrue(Runde17x.nenntInsiderGeschaeft("Insider kauft für 1,1 Mio. US-Dollar weitere Aktien von Hallador Energy"))
        assertTrue(Runde17x.nenntInsiderGeschaeft("Director buys 50,000 shares"))
        assertFalse(Runde17x.nenntInsiderGeschaeft("Hallador meldet Quartalszahlen"))
    }

    @Test fun haltergruppenMitGleichemAnteilWerdenEine() {
        val g = Runde17x.halterGruppen(listOf(Triple("Kiesling, A.", 53.4, "2025-04-07"), Triple("Kiesling, B.", 53.4, "2025-04-07"), Triple("Piech, C.", 53.4, "2025-04-07"), Triple("Land Niedersachsen", 20.0, "2025-04-07")))
        assertEquals(2, g.size)
        assertEquals(3, g[0].anzahl)
        assertEquals(1, g[1].anzahl)
    }

    @Test fun positionenAlphabetZusammen() {
        assertEquals("Alphabet", Runde17x.firmenKurzname("Alphabet Inc Class A"))
        assertEquals("Eli Lilly", Runde17x.firmenKurzname("Eli Lilly and Co"))
        assertEquals("Apple", Runde17x.firmenKurzname("Apple Inc"))
        val z = Runde17x.positionenZusammen(listOf("Apple Inc" to 0.056, "Alphabet Inc Class A" to 0.018, "Alphabet Inc Class C" to 0.014, "Microsoft Corp" to 0.045))
        assertEquals(listOf("Apple", "Microsoft", "Alphabet"), z.map { it.first })
        assertEquals(0.032, z.last().second, 1e-9)
    }

    @Test fun luckenNennenTeilluckenMitGrund() {
        val d = apfel()
        val t = ExportBericht.bericht(d, true).flatMap { texte(it) }
        assertTrue(t.contains(ExportTexte.text(true, "kap.luecken")))
        assertTrue(t.any { it.contains("Leitung: Die Quellen nennen keine Personen") })
    }

    // ---------------------------------------------------------------- Texte

    @Test fun neueTexteInBeidenSprachenGleichUndOhneGedankenstrich() {
        assertEquals(Runde17xTexte.schluessel(true), Runde17xTexte.schluessel(false))
        for (de in listOf(true, false)) for ((k, v) in Runde17xTexte.alle(de)) {
            assertFalse("$k enthaelt einen Gedankenstrich", v.contains('—') || v.contains(" – "))
            assertTrue("$k leer", v.isNotBlank())
            assertEquals("Platzhalter $k", (0..4).filter { Runde17xTexte.alle(true)[k]!!.contains("{$it}") }, (0..4).filter { Runde17xTexte.alle(false)[k]!!.contains("{$it}") })
        }
        // ExportTexte.text faellt auf die neue Datei zurueck
        assertEquals("Kurs über allen Modellwerten", ExportTexte.text(true, "urteil.ueberAlle"))
        assertEquals("Price above all model values", ExportTexte.text(false, "urteil.ueberAlle"))
    }

    // ---------------------------------------------------------------- CSV

    @Test fun csvFehlendeWerteSindLeerUndAusreisserAuch() {
        fun daten(sym: String, kgv: Double?, erw: Double?, div: Double?) = Aktienfinder.Ergebnis(
            Aktienfinder.Daten(sym, sym, "US", "Software", kgv = kgv, kgvErwartet = erw, dividende = div, boersenwert = 1e9, mitDetails = true),
            50.0, emptyMap(), Aktienfinder.Einordnung.FAIR, emptyList(), 1.0, emptyMap(),
        )
        val jetzt = 1_800_000_000_000L
        // Dividende fehlt: leer (die Suche zaehlt sie als 0); eine echte 0 bleibt
        assertNull(FinderExport.wert(daten("A", 15.0, 12.0, null).daten, Feld.DIVIDENDE, jetzt))
        assertEquals(0.0, FinderExport.wert(daten("B", 15.0, 12.0, 0.0).daten, Feld.DIVIDENDE, jetzt)!!, 1e-9)
        // KGV unter 1 (0,09), erwartetes KGV unter 2 und unter 15 % des KGV
        assertNull(FinderExport.wert(daten("C", 0.09, null, null).daten, Feld.KGV, jetzt))
        assertNull(FinderExport.wert(daten("D", 49.12, 1.15, null).daten, Feld.KGV_ERWARTET, jetzt))
        assertNull(FinderExport.wert(daten("E", 30.94, 3.33, null).daten, Feld.KGV_ERWARTET, jetzt))
        assertEquals(12.0, FinderExport.wert(daten("F", 15.0, 12.0, null).daten, Feld.KGV_ERWARTET, jetzt)!!, 1e-9)
        // Die Spaltenueberschrift erklaert die Punktzahl
        assertTrue(app.tryfolio.i18n.De.afCsvSpalten.last().contains("Schnitt aus Bewertung"))
        assertTrue(app.tryfolio.i18n.En.afCsvSpalten.last().contains("average of valuation"))
    }

    // ---------------------------------------------------------------- Sichtkontrolle: PDFs fuer die Bilder (nur wenn der Ordner existiert)

    @Test fun pdfsFuerDieSichtkontrolle() {
        val ziel = System.getenv("TRYFOLIO_SICHTORDNER")?.let { File(it) } ?: return
        if (!ziel.isDirectory) return
        fun schreiben(name: String, seiten: List<ExportSeite>) { File(ziel, "$name.pdf").writeBytes(ExportPdf.schreiben(seiten, name)) }
        schreiben("kurz-aapl-de", ExportBericht.kurzuebersicht(apfel(), true))
        schreiben("kurz-aapl-en", ExportBericht.kurzuebersicht(apfel(), false))
        schreiben("bericht-aapl-de", ExportBericht.bericht(apfel(), true))
        schreiben("bericht-aapl-en", ExportBericht.bericht(apfel(), false))
        schreiben("bericht-aapl-de-lang", ExportBericht.bericht(apfel(22), true))
        schreiben("kurz-vw-de", ExportBericht.kurzuebersicht(vw(), true))
        schreiben("bericht-vw-de", ExportBericht.bericht(vw(), true))
        val etf = ExportDaten(
            symbol = "EUNL.DE", name = "iShares Core MSCI World", waehrung = "EUR", kurs = 127.11, aenderung = 0.4, stand = "19.11.2026 01:41 (UTC+1)",
            kursStand = "Kurs von 18.11.2026 17:35 (UTC+1), XETRA", kurve = List(250) { 110.0 + it * 0.07 } + 127.11, kurveVon = "18.11.2025", kurveBis = "18.11.2026", branche = "ETF",
            kennzahlen = listOf("Laufende Kosten (TER) pro Jahr" to "0,20 %", "Rendite 1 Jahr (Kurs, ohne Ausschüttungen)" to "+15,8 %", "Schwankung 1 Jahr (auf ein Jahr gerechnet)" to "11,2 %"),
            kennzahlenTitel = "Kennzahlen des Fonds", kennzahlenHinweise = listOf("Schwankung: Streuung der Tagesrenditen des letzten Jahres, auf ein Jahr hochgerechnet."),
            balkenListen = listOf(
                ExportDaten.BalkenListe("Branchen", listOf("Technologie" to 0.306, "Finanzen" to 0.16, "Übrige" to 0.169), "Balken relativ zum größten Eintrag der Liste."),
                ExportDaten.BalkenListe("Größte Positionen", listOf("Apple" to 0.056, "Alphabet" to 0.032), "Top ten zusammen: 21,0 %. Balken relativ zum größten Eintrag der Liste."),
            ),
        )
        etf.quellen = listOf("Yahoo Finance" to "Daten")
        schreiben("kurz-etf-de", ExportBericht.kurzuebersicht(etf, true))
    }

}
