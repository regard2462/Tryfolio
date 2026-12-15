package app.tryfolio

import app.tryfolio.data.Candle
import app.tryfolio.engine.ExportBericht
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.ExportSchluss
import app.tryfolio.engine.ExportSchrift
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.ExportZeit
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.engine.SeitenText
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.Bafin
import app.tryfolio.ui.ExportBauer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

// [0.83] Fehler der exportierten Berichte (Pruefung der Kurzuebersichten): Schlusskurse ohne den aktuellen Kurs, einheitliche Zeitangaben,
// Waehrungsschreibweise, Singular, Abstand zum Jahreshoch, Fusszeile ohne Einstufung.
class Fassung083ExportFixTest {
    private val tag = 86_400_000L

    // 2026-11-20 (Freitag) 14:30 UTC; Kerzen in Tagesabstand
    private val freitag = 20_777L * tag + 14 * 3_600_000L + 30 * 60_000L

    private fun kerzen(vararg c: Double): List<Candle> = c.mapIndexed { i, v -> Candle(freitag - (c.size - 1 - i) * tag, v, v, v, v) }

    // ---- Schlusskurs gegen aktuell

    @Test fun laufenderHandelMachtDenLetztenPunktZumAktuellen() {
        val k = kerzen(100.0, 110.0, 120.0)
        // Handelstag laeuft: heutiger Kurs ersetzt die laufende Tageskerze, ist aber kein Schlusskurs
        val r = ExportSchluss.reihe(k, 90.0, freitag + 3_600_000L, "REGULAR", freitag + 3_600_000L)
        assertTrue(r.letzterAktuell)
        assertEquals(listOf(100.0, 110.0, 90.0), r.kerzen.map { it.close })
        assertEquals(listOf(100.0, 110.0), r.schluss.map { it.close })
    }

    @Test fun abgeschlossenerHandelstagIstEinSchlusskurs() {
        val k = kerzen(100.0, 110.0, 120.0)
        val r = ExportSchluss.reihe(k, 121.0, freitag + 3_600_000L, "CLOSED", freitag + 3_600_000L)
        assertFalse(r.letzterAktuell)
        assertEquals(121.0, r.schluss.last().close, 0.0)
        // Gleicher Kurs wie die Kerze, aber der Handel laeuft noch: noch kein Schlusskurs
        assertTrue(ExportSchluss.reihe(k, 120.0, freitag + 3_600_000L, "REGULAR", freitag + 3_600_000L).letzterAktuell)
        assertFalse(ExportSchluss.reihe(k, 120.0, freitag + 3_600_000L, "POSTPOST", freitag + 3_600_000L).letzterAktuell)
    }

    @Test fun vorboerseNachWochenendeHaengtDenAktuellenKursAn() {
        val k = kerzen(100.0, 110.0, 125.53)
        val montag = freitag + 3 * tag - 7 * 3_600_000L
        val r = ExportSchluss.reihe(k, 135.03, montag, "PRE", montag + 600_000L)
        assertTrue(r.letzterAktuell)
        assertEquals(4, r.kerzen.size)
        assertEquals(135.03, r.kerzen.last().close, 0.0)
        // Der Schlusskurs bis zum letzten abgeschlossenen Handelstag bleibt der Freitag
        assertEquals(125.53, r.schluss.last().close, 0.0)
        assertEquals(3, r.schluss.size)
    }

    @Test fun nachboerseLaesstDenRegulaerenSchlussStehen() {
        val k = kerzen(100.0, 110.0, 120.0)
        val r = ExportSchluss.reihe(k, 123.0, freitag + 6 * 3_600_000L, "POST", freitag + 6 * 3_600_000L)
        assertTrue(r.letzterAktuell)
        assertEquals(listOf(100.0, 110.0, 120.0), r.schluss.map { it.close })
        assertEquals(123.0, r.kerzen.last().close, 0.0)
    }

    @Test fun alterKursIstKeinLaufenderKurs() {
        val k = kerzen(100.0, 110.0, 120.0)
        // 20 Stunden alt: kann nicht der Stand eines noch laufenden Handelstags sein, auch wenn die Quelle REGULAR meldete
        val r = ExportSchluss.reihe(k, 121.0, freitag, "REGULAR", freitag + 20 * 3_600_000L)
        assertFalse(r.letzterAktuell)
        // Ohne Kurs gilt die Reihe, wie sie ist
        assertFalse(ExportSchluss.reihe(k, null, 0L, "", freitag).letzterAktuell)
    }

    @Test fun hochUndTiefZaehlenNurSchlusskurse() {
        // BBAI: der Kurs der Vorboerse (1,56) ist nicht der tiefste Schlusskurs
        val k = kerzen(2.0, 3.0, 1.9, 2.1)
        val r = ExportSchluss.reihe(k, 1.56, freitag + 3 * tag - 7 * 3_600_000L, "PRE", freitag + 3 * tag)
        val sp = ExportSchluss.spanne(r.schluss.map { it.close })!!
        assertEquals(1.9, sp.tief, 0.0)
        assertEquals(3.0, sp.hoch, 0.0)
        assertEquals(2, sp.iTief)
        // Mit dem aktuellen Kurs in der Liste waere das Tief 1,56
        assertEquals(1.56, ExportSchluss.spanne(r.kerzen.map { it.close })!!.tief, 0.0)
    }

    @Test fun kurzuebersichtNenntAktuellUndNimmtIhnNichtInHochTief() {
        val d = ExportDaten(
            symbol = "TST", name = "T", waehrung = "USD", kurs = 1.56, stand = "23.11.2026 12:00 (UTC)",
            kurve = listOf(2.0, 3.0, 1.9, 1.56), kurveZeit = List(4) { freitag + it * tag }, kurveVon = "17.11.2026", kurveBis = "23.11.2026", kurveAktuell = true,
        )
        val t = texte(ExportBericht.kurzuebersicht(d, true).first())
        assertTrue(t.any { it.startsWith("23.11.2026, aktuell: 1,56") })
        val ht = t.first { it.startsWith("Höchster Schlusskurs") }
        assertTrue(ht, ht.contains("tiefster 1,90 USD"))
        // Ohne das Kennzeichen steht der letzte Punkt als Schlusskurs
        val ohne = texte(ExportBericht.kurzuebersicht(d.copyAktuell(false), true).first())
        assertFalse(ohne.any { it.contains("aktuell:") })
        assertTrue(ohne.first { it.startsWith("Höchster Schlusskurs") }.contains("tiefster 1,56 USD"))
    }

    // ---- Abstand zum Jahreshoch

    @Test fun abstandZumHochNutztDenHoechstenSchlusskurs() {
        // NVDA: 239,24 Hoch, 135,03 Kurs: 43,6 %, nicht die 45 % des Tageshochs der Quelle
        val a = ExportSchluss.abstandZumHoch(listOf(186.52, 239.24, 125.53), 135.03)!!
        assertEquals(-0.4356, a, 0.0001)
        assertEquals("44 %", app.tryfolio.engine.ExportFormat.anteil(-a, 0, true))
        // UMI: 39,1 % statt 40 %
        assertEquals(-0.391, ExportSchluss.abstandZumHoch(listOf(100.0), 60.9)!!, 0.0001)
        assertEquals(null, ExportSchluss.abstandZumHoch(emptyList(), 60.9))
    }

    @Test fun rueckgangVomHochZaehltDenAktuellenKursNichtAlsHoch() {
        val d = ExportDaten(symbol = "T", name = "T", kurs = 150.0, kurve = listOf(100.0, 200.0, 150.0, 210.0), kurveAktuell = true)
        // Hoch ist 200 (der Kurs 210 ist aktuell, kein Schlusskurs): der Kurs liegt ueber dem Hoch, kein Rueckgang
        assertTrue(ExportBericht.rueckgangVomHoch(d)!! > 0.0)
        val d2 = ExportDaten(symbol = "T", name = "T", kurs = 150.0, kurve = listOf(100.0, 200.0, 150.0), kurveAktuell = true)
        assertEquals(-0.25, ExportBericht.rueckgangVomHoch(d2)!!, 1e-9)
    }

    // ---- Zeitzonen

    @Test fun standNenntOrtszeitUndUtc() {
        val ms = 1_795_420_560_000L // 2026-11-23 07:56 UTC
        assertEquals("23.11.2026 02:56 (UTC-5), 07:56 UTC", ExportZeit.stand(ms, ZoneId.of("America/New_York"), true))
        assertEquals("23.11.2026 08:56 (UTC+1), 07:56 UTC", ExportZeit.stand(ms, ZoneId.of("Europe/Berlin"), true))
        assertEquals("23 Nov 2026 07:56 (UTC)", ExportZeit.stand(ms, ZoneId.of("UTC"), false))
        // UTC-Tag weicht ab: das Datum steht bei der UTC-Zeit
        assertEquals("22.11.2026 20:56 (UTC-5), 23.11.2026 01:56 UTC", ExportZeit.stand(ms - 6 * 3_600_000L, ZoneId.of("America/New_York"), true))
        assertEquals("23.11.2026 02:40 (UTC-5)", ExportZeit.uhr(ms - 16 * 60_000L, ZoneId.of("America/New_York"), true))
        // Das Datum des Standes bleibt lesbar (Abruf-Datum des Berichts)
        assertEquals("23.11.2026", ExportBericht.datumTeil(ExportZeit.stand(ms, ZoneId.of("America/New_York"), true)))
    }

    // ---- Waehrung und Schreibweise

    @Test fun kursZielNenntDasKuerzelStattDesZeichens() {
        assertEquals("Analysten sehen Luft nach oben: Kursziel 3,50 USD (+124 %), 3 Einschätzungen",
            ExportBauer.waehrungKuerzel("Analysten sehen Luft nach oben: Kursziel 3,50 $ (+124 %), 3 Einschätzungen", "USD"))
        assertEquals("Kursziel 243,54 EUR (+33 %)", ExportBauer.waehrungKuerzel("Kursziel 243,54 € (+33 %)", "EUR"))
        assertEquals("Kursziel 243,54 EUR (+33 %)", ExportBauer.waehrungKuerzel("Kursziel 243,54 € (+33 %)", "EUR"))
        // Unbekanntes bleibt
        assertEquals("Kursziel 12 p", ExportBauer.waehrungKuerzel("Kursziel 12 p", "GBp"))
    }

    @Test fun insiderSummenStehenMitKuerzelHinterDerZahl() {
        val d = ExportDaten(symbol = "T", name = "T", insider = listOf(ExportDaten.InsiderZeile("2026-10-02", "A B", "CFO", false, 126.05e6, "USD")))
        val z = ExportBericht.insiderZahlen(d, true)
        assertEquals("126,05 Mio. USD", z.groessterVerkauf)
    }

    @Test fun gemeinfreiStehtEinheitlichKlein() {
        for (de in listOf(true, false)) {
            val klein = ExportTexte.text(de, "lic.gemeinfrei")
            assertEquals(klein, klein.lowercase())
        }
    }

    // ---- Singular

    @Test fun einTreffer() {
        assertEquals("Das einzige Modell", ExportBericht.modelleAlleText(1, true))
        assertEquals("Alle 3 Modelle", ExportBericht.modelleAlleText(3, true))
        assertEquals("The only model", ExportBericht.modelleAlleText(1, false))
        assertEquals("Nur 1 Analyst, der Mittelwert ist wenig belastbar.", ExportBericht.einzahl(true, "an.wenige", 1))
        assertEquals("Nur 3 Analysten, der Mittelwert ist wenig belastbar.", ExportBericht.einzahl(true, "an.wenige", 3))
        assertEquals("Keine Einstufung: Nur 1 Modell hat einen Wert, ein Urteil braucht mindestens 3. Die Werte zeigen nur eine Spanne.", ExportBericht.einzahl(true, "urteil.zuWenig", 1, "3"))
        assertEquals("Keine Einstufung: Nur 2 Modelle haben einen Wert, ein Urteil braucht mindestens 3. Die Werte zeigen nur eine Spanne.", ExportBericht.einzahl(true, "urteil.zuWenig", 2, "3"))
        assertEquals("only 1 model has a value, a rating needs at least 3", ExportBericht.einzahl(false, "urteil.zuWenigKurz", 1, "3"))
    }

    // ---- Fusszeile

    @Test fun fusszeileNenntEinstufungenNurMitEinstufung() {
        val ohne = ExportDaten(symbol = "BTC-EUR", name = "Bitcoin", waehrung = "EUR", kurs = 55_649.0, kurve = listOf(73_483.0, 55_649.0), kennzahlen = listOf("A" to "1"))
        assertFalse(ExportBericht.hatEinstufung(ohne))
        val seiteOhne = ExportBericht.kurzuebersicht(ohne, true).first()
        assertTrue(texte(seiteOhne).contains("Keine Anlageberatung."))
        assertFalse(texte(seiteOhne).any { it.contains("Einstufungen sind") })
        val mit = ExportDaten(
            symbol = "T", name = "T", waehrung = "USD", kurs = 10.0,
            urteil = ExportDaten.Urteil("Halten", 10.0, 0.0, "Fair", "Mittel", "9 bis 11 USD"),
        )
        assertTrue(ExportBericht.hatEinstufung(mit))
        assertTrue(texte(ExportBericht.kurzuebersicht(mit, true).first()).contains(ExportTexte.text(true, "fuss.keine")))
        assertTrue(ExportTexte.text(false, "fuss.keineNur").contains("Not investment advice"))
    }

    // ---- B2-Export-Fixes (Befunde 1 bis 8)

    @Test fun bilanzWaageLegendeBleibtInDerKartenbreite() {
        val jahr = Qualitaet.Jahr(
            ende = "2025-12-31", bilanzsumme = 100e9, verbindlichkeiten = 60e9,
            umlaufvermoegen = 45e9, kurzfristSchulden = 34e9,
        )
        val d = ExportDaten(symbol = "NVDA", name = "Nvidia", waehrung = "USD", jahre = listOf(jahr), jahreWaehrung = "USD")
        val seite = ExportBericht.kurzuebersicht(d, true).first()
        val kartenRechts = ExportBericht.RAND + (ExportBericht.INNEN - 12f) / 2f - 9f
        val legende = seite.befehle.filterIsInstance<SeitenText>().filter {
            it.text.contains("Verbindlichkeiten") || it.text.contains("Eigenkapital") || it.text.contains("Umlaufvermögen")
        }
        assertTrue(legende.isNotEmpty())
        for (st in legende) {
            val rechts = st.x + ExportSchrift.breite(st.text, st.groesse, st.fett)
            assertTrue("Ueberlauf bei '${st.text}': $rechts > $kartenRechts", rechts <= kartenRechts + 0.5f)
        }
    }

    @Test fun bankBilanzAbstandNachBalkengrafik() {
        val jahre = listOf(
            Qualitaet.Jahr(ende = "2022-12-31", umsatz = 128e9, nettogewinn = 37e9, bilanzsumme = 3600e9, verbindlichkeiten = 3300e9),
            Qualitaet.Jahr(ende = "2023-12-31", umsatz = 158e9, nettogewinn = 49e9, bilanzsumme = 3800e9, verbindlichkeiten = 3500e9),
            Qualitaet.Jahr(ende = "2024-12-31", umsatz = 177e9, nettogewinn = 58e9, bilanzsumme = 4000e9, verbindlichkeiten = 3650e9),
        )
        val d = ExportDaten(symbol = "JPM", name = "JPMorgan Chase", waehrung = "USD", sektor = "Financial Services", branche = "Banks - Diversified", jahre = jahre)
        val seiten = ExportBericht.bericht(d, true)
        val pioLabel = ExportTexte.text(true, "bilanz.pioAltmanGruppe")
        val seite = seiten.first { s -> s.befehle.filterIsInstance<SeitenText>().any { it.text == pioLabel } }
        val befehle = seite.befehle.filterIsInstance<SeitenText>()
        val jahr2022 = befehle.first { it.text == "2022" && it.aus == SeitenAusrichtung.MITTE }
        val pio = befehle.first { it.text == pioLabel }
        assertTrue("Zu wenig Abstand: ${pio.y - jahr2022.y}", pio.y - jahr2022.y >= 14f)
    }

    @Test fun eigenkapitalquoteStehtVorZinsFussnoten() {
        val jahre = listOf(
            Qualitaet.Jahr(
                ende = "2024-12-31", umsatz = 10e9, nettogewinn = 1e9, bilanzsumme = 20e9,
                verbindlichkeiten = 12e9, gesamtschulden = 5e9, zinsaufwand = 250e6,
            ),
        )
        val d = ExportDaten(symbol = "UMI.BR", name = "Umicore", waehrung = "EUR", jahre = jahre, jahreWaehrung = "EUR")
        val seiten = ExportBericht.bericht(d, true)
        val quoteLabel = ExportTexte.text(true, "bilanz.quote")
        val quotePos = seiten.withIndex().firstNotNullOf { (pi, s) ->
            s.befehle.filterIsInstance<SeitenText>().firstOrNull { it.text == quoteLabel }?.let { pi to it.y }
        }
        // Anfang der Zinssatz-Zeile aus den Texten, damit eine Umformulierung den Test nicht bricht
        val zinsAnfang = ExportTexte.text(true, "bilanz.zinssatz").substringBefore("{0}").trim()
        val zinsPos = seiten.withIndex().firstNotNullOf { (pi, s) ->
            s.befehle.filterIsInstance<SeitenText>().firstOrNull { it.text.contains(zinsAnfang) }?.let { pi to it.y }
        }
        assertTrue(quotePos.first < zinsPos.first || (quotePos.first == zinsPos.first && quotePos.second < zinsPos.second))
    }

    @Test fun berichtKurzfassungBrauchtKeineZusaetzlicheKopfhoehe() {
        val d = ExportDaten(
            symbol = "TSLA", name = "Tesla, Inc.", branche = "Autohersteller", waehrung = "USD",
            kurs = 250.0, aenderung = 1.5, stand = "23.11.2026 12:00 (UTC)",
            kurve = listOf(200.0, 250.0), kurveVon = "23.11.2025", kurveBis = "23.11.2026",
        )
        val kurzSeite = ExportBericht.kurzuebersicht(d, true).first()
        val berichtSeite = ExportBericht.bericht(d, true).first()
        val chartTitel = ExportTexte.text(true, "kurz.chartSchluss")
        val kurzY = kurzSeite.befehle.filterIsInstance<SeitenText>().first { it.text == chartTitel }.y
        val berichtY = berichtSeite.befehle.filterIsInstance<SeitenText>().first { it.text == chartTitel }.y
        assertEquals(kurzY, berichtY, 0.01f)
        assertTrue(texte(berichtSeite).any { it.contains(ExportTexte.text(true, "kurz.kurzfassung")) })
    }

    @Test fun negativesGewinnwachstumLoestKeinSchwachesBasisjahrAus() {
        val fallend = listOf(
            Qualitaet.Jahr(ende = "2022-12-31", nettogewinn = 100e9),
            Qualitaet.Jahr(ende = "2023-12-31", nettogewinn = 60e9),
            Qualitaet.Jahr(ende = "2024-12-31", nettogewinn = 40e9),
            Qualitaet.Jahr(ende = "2025-12-31", nettogewinn = 25e9),
        )
        val dFall = ExportDaten(
            symbol = "TSLA", name = "Tesla", waehrung = "USD",
            jahre = fallend, multiplikatoren = ExportDaten.Multiplikatoren(kgv = 40.0),
        )
        val alleFall = ExportBericht.bericht(dFall, true).flatMap { texte(it) }.joinToString(" ")
        assertFalse(alleFall.contains("schwachen Basisjahr"))
        val steigend = listOf(
            Qualitaet.Jahr(ende = "2022-12-31", nettogewinn = 10e9),
            Qualitaet.Jahr(ende = "2023-12-31", nettogewinn = 20e9),
            Qualitaet.Jahr(ende = "2024-12-31", nettogewinn = 40e9),
            Qualitaet.Jahr(ende = "2025-12-31", nettogewinn = 80e9),
        )
        val dSteig = ExportDaten(
            symbol = "NVDA", name = "Nvidia", waehrung = "USD",
            jahre = steigend, multiplikatoren = ExportDaten.Multiplikatoren(kgv = 40.0),
        )
        val alleSteig = ExportBericht.bericht(dSteig, true).flatMap { texte(it) }.joinToString(" ")
        assertTrue(alleSteig.contains("schwachen Basisjahr"))
    }

    @Test fun kgvPasstZuKursUndLtmEpsBeiGleicherWaehrung() {
        assertEquals(45.01, ExportBauer.konsistentesKgv(135.03, 3.0, "USD", "USD", 41.8)!!, 0.001)
        // Abweichende Waehrung (auch GBp gegen GBP) bleibt beim Anbieter-KGV
        assertEquals(41.8, ExportBauer.konsistentesKgv(135.03, 3.0, "EUR", "USD", 41.8)!!, 0.001)
        assertEquals(15.2, ExportBauer.konsistentesKgv(1500.0, 1.0, "GBp", "GBP", 15.2)!!, 0.001)
        // Negatives EPS bleibt beim Anbieter-KGV
        assertEquals(null, ExportBauer.konsistentesKgv(100.0, -2.0, "USD", "USD", null))
    }

    @Test fun bafinAbrufFaelltAufLokalenBestandZurueck() = runBlocking {
        val lokalDatei = Bafin.Datei(stand = "2026-11-20", eigengeschaefte = emptyList(), stimmrechte = emptyList())
        // Fehler im Netzabruf: faellt auf lokal() zurueck
        val beiFehler = ExportBauer.bafinFuerExport(
            mitNetz = true,
            laden = { netz -> if (netz) error("netz") else lokalDatei },
            lokal = { lokalDatei },
        )
        assertEquals(lokalDatei, beiFehler)
        // Zeitueberschreitung im Netzabruf: faellt auf laden(false) zurueck, wenn lokal() leer ist
        val beiTimeout = ExportBauer.bafinFuerExport(
            mitNetz = true,
            laden = { netz ->
                if (netz) {
                    delay(200L)
                    null
                } else lokalDatei
            },
            lokal = { null },
            zeitgrenzeMs = 20L,
        )
        assertEquals(lokalDatei, beiTimeout)
    }

    @Test fun marktChartNutztSchlusskursDatumStattAktuellenKurs() {
        val d = ExportDaten(
            symbol = "SAP.DE", name = "SAP", waehrung = "EUR", kurs = 215.0,
            kurve = listOf(200.0, 210.0, 215.0),
            kurveZeit = listOf(freitag - 2 * tag, freitag, freitag + 3 * tag),
            kurveVon = "18.11.2026", kurveBis = "23.11.2026", kurveAktuell = true,
            markt = ExportDaten.MarktDaten(
                index = "DAX", stand = "20.11.2026", indexRendite = 0.1, abstand200 = 0.05,
                vix = 15.0, zins = 4.0, aktieRendite = 0.05, aktieVon = "18.11.2026", indexVon = "18.11.2026",
                verlaufAktie = listOf(100.0, 105.0), verlaufIndex = listOf(100.0, 110.0),
            ),
        )
        val seiten = ExportBericht.bericht(d, true)
        val marktSeite = seiten.first { s -> texte(s).contains(ExportTexte.text(true, "kap.markt")) }
        val marktTexte = texte(marktSeite)
        assertTrue(marktTexte.contains("20.11.2026"))
        assertFalse(marktTexte.contains("23.11.2026"))
    }

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    private fun ExportDaten.copyAktuell(a: Boolean) = ExportDaten(
        symbol = symbol, name = name, waehrung = waehrung, kurs = kurs, stand = stand, kurve = kurve, kurveZeit = kurveZeit, kurveVon = kurveVon, kurveBis = kurveBis,
        kurveAktuell = a,
    )
}
