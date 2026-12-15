package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.market.EtfRueckwaertsAbruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.UsLiquiditaetApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset

// [0.85] Umfassende Offline-Tests fuer alle 9 Rechen-/Parser-Bugfixes, die Einordnungskriterien-Korrekturen
// (FairesKgv, Altman Buyback-Bluechips, BullBear, Aktienfinder) sowie die Top-5 neuen Bewertungsmodelle
// (EV/FCF + FCF-Reverse-DCF, ROIC-WACC/EVA, REIT P/FFO & AFFO, Dividend H-Model + TSY, Rule of 40 + Ohlson O-Score
// + Bank-Buchwert-Thesaurierung im Residualeinkommen).
class Fassung085RechenUndModelleTest {

    private fun ms(iso: String): Long = LocalDate.parse(iso).toEpochDay() * 86_400_000L
    private fun kerze(iso: String, close: Double) = Candle(ms(iso), close, close, close, close)

    // ---------------------------------------------------------------- B1: Split-Doppelbereinigung

    @Test
    fun b1_splitBereinigtesYahooEpsWirdNichtDoppeltGeteilt() {
        // 10:1 Split am 2024-10-01. Yahoo meldet 2023 aktien unbereinigt (50 Mio., heute 500 Mio.),
        // nettogewinn = 1 Mrd., gewinnJeAktie = 2.0 (bereits auf 500 Mio. Aktien splitbereinigt!).
        val split = Splits.Split(ms("2024-10-01"), 10.0, 1.0)
        val j2023 = Qualitaet.Jahr(
            ende = "2023-12-31", waehrung = "USD",
            nettogewinn = 1_000_000_000.0, aktien = 50_000_000.0, gewinnJeAktie = 2.0,
        )
        val j2024 = Qualitaet.Jahr(
            ende = "2024-12-31", waehrung = "USD",
            nettogewinn = 1_250_000_000.0, aktien = 500_000_000.0, gewinnJeAktie = 2.5,
        )
        val reihe = GewinnSchnitt.reihe(listOf(j2023, j2024), listOf(split), 500_000_000.0)
        assertEquals(2.0, reihe[0].wert, 1e-9)
        assertEquals(2.5, reihe[1].wert, 1e-9)

        // Ist gewinnJeAktie dagegen unbereinigt (20.0 = 1 Mrd. / 50 Mio.), wird es korrekt auf 2.0 geteilt.
        val unbereinigt = j2023.copy(gewinnJeAktie = 20.0)
        val reihe2 = GewinnSchnitt.reihe(listOf(unbereinigt, j2024), listOf(split), 500_000_000.0)
        assertEquals(2.0, reihe2[0].wert, 1e-9)

        // Bewertungsbaender: weder Doppelbereinigung beim EPS noch fehlendes * f beim Fallback aktienAusgegeben
        val jOhneAktien = Qualitaet.Jahr(
            ende = "2022-12-31", waehrung = "USD",
            nettogewinn = 1_000_000_000.0, aktien = null, aktienAusgegeben = 50_000_000.0,
            gewinnJeAktie = 2.0, umsatz = 10_000_000_000.0,
        )
        val kurse = (0 until 60).map { i ->
            val d = LocalDate.of(2023, 4, 1).plusDays(i.toLong() * 5)
            Candle(d.toEpochDay() * 86_400_000L, 40.0, 40.0, 40.0, 40.0)
        }
        val basen = Historie078.basenAusJahren(listOf(jOhneAktien, j2024), listOf(split), 500_000_000.0)
        // KGV = 40 / 2.0 = 20 (nicht 40 / 0.2 = 200!)
        val kgv = Historie078.raster(Historie078.Art.KGV, basen, kurse, 1.0).map { it.wert }
        assertTrue(kgv.isNotEmpty())
        kgv.forEach { assertEquals(20.0, it, 1e-6) }
        // KUV = (40 * 500 Mio.) / 10 Mrd. = 2.0 (mit * f auf aktienAusgegeben, nicht 0.2!)
        val kuv = Historie078.raster(Historie078.Art.KUV, basen, kurse, 1.0).map { it.wert }
        assertTrue(kuv.isNotEmpty())
        kuv.forEach { assertEquals(2.0, it, 1e-6) }
    }

    // ---------------------------------------------------------------- B2: Performanceanalyse Dietz & Negativ-Sprung

    @Test
    fun b2_mehrfachFluesseAmIntervallendeUndNegativerExtremsprung() {
        val h = 3_600_000L
        val d0 = 0L
        val d1 = 24 * h
        val d2 = 48 * h
        val zone = ZoneOffset.UTC
        // Zwei zeitgleiche Mitternachts-Uebernahmen am selben Tag t1 = d0:
        // Nenner darf nicht 0 werden und Starttag darf nicht aus der Kette fallen.
        val b = listOf(
            Transaction("t1", d0, TxType.BUY, "A", amount = 0.0, qty = 5.0, price = 100.0, symbol = "A", key = "A", tag = "TRANSFER_IN"),
            Transaction("t2", d0, TxType.BUY, "B", amount = 0.0, qty = 5.0, price = 100.0, symbol = "B", key = "B", tag = "TRANSFER_IN"),
        )
        val reihe = listOf(d0 to 1000.0, d1 to 1100.0, d2 to 1100.0)
        val erg = Performanceanalyse.berechnen(reihe, b, 0.0, d0 - h, d2, zone)!!
        assertEquals(0.10, erg.ttwror, 1e-9)
        assertFalse(erg.unsicher)
        assertNull(erg.kettenStart)

        // Zwei zeitgleiche Einzahlungen am selben Kurstag t1 im laufenden Depot: kein kuenstlicher TWR-Sprung
        val b2 = listOf(
            Transaction("e0", d0, TxType.DEPOSIT, "E0", amount = 1000.0),
            Transaction("k0", d0, TxType.BUY, "A", amount = -1000.0, qty = 10.0, price = 100.0, symbol = "A", key = "A"),
            Transaction("e1", d1, TxType.DEPOSIT, "E1", amount = 500.0),
            Transaction("e2", d1, TxType.DEPOSIT, "E2", amount = 500.0),
            Transaction("k1", d1, TxType.BUY, "A", amount = -1000.0, qty = 10.0, price = 100.0, symbol = "A", key = "A"),
        )
        val reihe2 = listOf(d0 to 1000.0, d1 to 2000.0, d2 to 2200.0)
        val erg2 = Performanceanalyse.berechnen(reihe2, b2, 0.0, d0 - h, d2, zone)!!
        assertEquals(0.10, erg2.ttwror, 1e-9)
        assertFalse(erg2.unsicher)

        // Negativer Extremsprung (r <= -1.0): als unsicher markiert und Index bleibt > 0
        val bNeg = listOf(
            Transaction("e0", d0, TxType.DEPOSIT, "E0", amount = 1000.0),
            Transaction("k0", d0, TxType.BUY, "A", amount = -1000.0, qty = 10.0, price = 100.0, symbol = "A", key = "A"),
            Transaction("e1", d1 + h, TxType.DEPOSIT, "E1", amount = 1500.0),
            Transaction("k1", d1 + 2 * h, TxType.BUY, "A", amount = -1500.0, qty = 15.0, price = 100.0, symbol = "A", key = "A"),
        )
        // Wert faellt trotz Einlage auf 0 (gewinn = 0 - 1000 - 1500 = -2500 -> r = -1.0)
        val reiheNeg = listOf(d0 to 1000.0, d1 + 12 * h to 0.0, d2 to 0.0)
        val ergNeg = Performanceanalyse.berechnen(reiheNeg, bNeg, 0.0, d0 - h, d2, zone)!!
        assertTrue(ergNeg.unsicher)
        assertFalse(ergNeg.risikoZahlenSichtbar)
        assertTrue(ergNeg.kurve.all { it.second > -100.0 })
    }

    // ---------------------------------------------------------------- B3 & B4: Broker-PDF-Fixes

    @Test
    fun b3_b4_brokerPdfRobustheitUndVolksbankMitBonusUndGebuehr() {
        // B3: Volksbank-Kaufbeleg mit Kurswert 1000, Provision 15, Kundenbonifikation 5 -> Ausmachender Betrag 1010
        val vrText = """
            Volksbank eG
            Wertpapier Abrechnung Kauf
            Schlusstag/-Zeit 15.03.2026 10:00:00
            Nominale Wertpapierbezeichnung ISIN (WKN)
            Stück 10 MUSTER FONDS DE0008404005 (840400)
            Ausführungskurs 100,00 EUR
            Kurswert 1.000,00- EUR
            Provision 15,00- EUR
            Kundenbonifikation 5,00 EUR
            Ausmachender Betrag 1.010,00- EUR
        """.trimIndent()
        val vr = BrokerPdfImport.parseText(vrText)
        assertNotNull("Volksbank-Beleg mit Gebuehr + Bonus muss gelesen werden", vr)
        assertEquals(BrokerPdfImport.Broker.VOLKSBANK, vr!!.broker)
        assertEquals(995.0, vr.brutto!!, 1e-6)
        assertEquals(15.0, vr.gebuehr, 1e-6)
        assertEquals(99.5, vr.kurs, 1e-6)

        // B4.1: Flate-Check prueft nur eigenerKopf, nicht vorherigen Stream
        val pdfFake = ("1 0 obj << /Filter /FlateDecode >> stream\n\nendstream endobj\n" +
            "2 0 obj << /Length 40 >> stream\nBT (Hallo Welt) Tj ET\nendstream endobj").toByteArray(Charsets.ISO_8859_1)
        assertTrue(BrokerPdfImport.extrahiereText(pdfFake).contains("Hallo Welt"))

        // B4.2: Ungueltiges Datum bei Degiro & Peaks wirft keine DateTimeParseException
        val degiroBadDate = "DEGIRO 31-02-2026 10:00 APPLE US0378331005 XET 1 EUR 100,00 EUR -100,00 EUR -100,00 EUR -1,00 EUR -101,00"
        assertNull(BrokerPdfImport.parseText(degiroBadDate))
        val peaksBadDate = "Peaks Deine Transaktionen in dieser Periode Datum Zeit Typ Fonds ISIN Nummer 31-02-2026 10:00 Kauf Welt IE00B4L5Y983 XET 100 10 100 1.000"
        assertNull(BrokerPdfImport.parseText(peaksBadDate))

        // B4.3: Verdrehte Blockreihenfolge bei Tradegate / Targobank wirft keine StringIndexOutOfBoundsException
        val tgVerdreht = "Tradegate AG Wertpapierhandelsbank Wertpapierabrechnung Orderart Kauf ISIN DE0008404005 Wertpapier Allianz Verwahrart GS Stück ausgeführt 10 Ausführungskurs 100,00 EUR Handelstag/-zeit 15.03.2026 Ausmachender Betrag 1.000,00 EUR Kurswert 1.000,00 EUR"
        assertNull(BrokerPdfImport.parseText(tgVerdreht))
        val targoVerdreht = "Targobank Effektenabrechnung Transaktionstyp Kauf Stück 10 Wertpapier Allianz WKN / ISIN 840400 / DE0008404005 Schlusstag 15.03.2026 Kurs 100,00 EUR Belastung Ihres Kontos mit Wertstellung zum 17. März 2026 Konto-Nr. 12345 1.000,00 EUR Kurswert 1.000,00 EUR"
        assertNull(BrokerPdfImport.parseText(targoVerdreht))

        // B4.4: Peaks deutsche Tausender-Ganzzahl 1.000 -> 1000.0 (und 0.125 bleibt 0.125)
        val peaks1000 = "Peaks Deine Transaktionen in dieser Periode Datum Zeit Typ Fonds ISIN Nummer 15-03-2026 10:00 Kauf Welt IE00B4L5Y983 XET 100 10 100 1.000"
        val pk = BrokerPdfImport.parseText(peaks1000)
        assertNotNull(pk)
        assertEquals(1000.0, pk!!.brutto!!, 1e-6)
        assertEquals(10.0, pk.stueck, 1e-6)
        val peaksSmall = "Peaks Deine Transaktionen in dieser Periode Datum Zeit Typ Fonds ISIN Nummer 15-03-2026 10:00 Kauf Welt IE00B4L5Y983 XET 100 0.125 80 10"
        val pk2 = BrokerPdfImport.parseText(peaksSmall)
        assertNotNull(pk2)
        assertEquals(0.125, pk2!!.stueck, 1e-9)
    }

    // ---------------------------------------------------------------- B5: FinderTop20Ansicht

    @Test
    fun b5_finderTop20OhneKurseNichtLiveUndLaufzeitFallback() {
        val st = FinderTop20.Stichtag(
            t = "2020-01-31", kauf = "2020-02-03", ph = "C", soll = 500, gem = 450, bew = 440, ana = 95,
            dat = listOf(90, 80, 95, 100), k = listOf("AAA"), p = listOf(700), b = listOf(70, 80, 50, 65),
            r = listOf(0.50, 0.20, 0.15),
        )
        val ohneKurse = FinderTop20.Datei(
            FinderTop20.Kopf(
                stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18",
                gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
                vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"),
                vergleichEnde = emptyMap(), kostenKauf = 10.0, phasen = mapOf("C" to 0.85),
                werte = emptyMap(),
            ),
            listOf(st),
        )
        // Bei ohneKurse-Datei darf istLive trotz vorhandenem Live-Kurs fuer ^SP500TR nicht true liefern
        val kurse = mapOf("^SP500TR" to 12000.0)
        assertFalse(FinderTop20Ansicht.istLive(ohneKurse, kurse))
        assertEquals("2026-11-23", FinderTop20Ansicht.wirksamesEnde(ohneKurse, kurse, LocalDate.of(2026, 11, 29).toEpochDay()))

        // laufzeit(): fehlt ^SP500TR, faellt spx auf gespeichertes s.r[1] + 1.0 zurueck
        val tKauf = FinderTop20Ansicht.ms(st.kaufTag)
        val tBis = FinderTop20Ansicht.ms(LocalDate.parse("2026-11-23").toEpochDay())
        val tHeute = FinderTop20Ansicht.ms(LocalDate.parse("2026-11-28").toEpochDay())
        val lauf = FinderTop20Ansicht.laufzeit(
            ohneKurse,
            st,
            mapOf("AAA" to listOf(tKauf to 100.0, tBis to 150.0, tHeute to 165.0), "^SP500TR" to null),
        )
        assertNotNull(lauf)
        assertEquals(1.20, lauf!!.heute.spx!!, 1e-9)
        assertNotNull(lauf.zeilen.first().differenz)
        assertEquals(1.65 - 1.20, lauf.zeilen.first().differenz!!, 1e-9)
    }

    // ---------------------------------------------------------------- B6: EtfRueckwaertsAbruf & EtfRueckwaerts

    @Test
    fun b6_etfRueckwaertsZustandNachNeustartUndSymmetrischerSymbolAbgleich() {
        val ordner = Files.createTempDirectory("etf085").toFile()
        try {
            EtfRueckwaertsAbruf.zuruecksetzen()
            EtfRueckwaertsAbruf.starten(ordner)
            var uhr = 1_700_000_000_000L
            // Zwei ETFs des geladenen Katalogs, damit der Fortschritt nach dem Neustart unabhaengig von der Testreihenfolge stimmt
            val etfs = app.tryfolio.market.Catalog.get().etfs.take(2).map { it.s to (it.a + " " + it.n).trim() }
                .takeIf { it.size == 2 } ?: listOf("SPY" to "SPDR S&P 500", "QQQ" to "Invesco QQQ")
            runBlocking {
                EtfRueckwaertsAbruf.laden(
                    abruf = { sym ->
                        if (sym == etfs[0].first) MarketApi.EtfTop(200, listOf("BRK.B" to 2.1, "AAPL" to 7.0))
                        else MarketApi.EtfTop(429, emptyList())
                    },
                    etfs = etfs,
                    erlaubt = { true },
                    pause = 0L,
                    jetzt = { uhr },
                )
            }
            assertTrue(EtfRueckwaertsAbruf.zustand.value.gesperrt)

            // App-Neustart waehrend aktiver 24h-Sperre: _zustand muss sofort gesperrt = true spiegeln
            EtfRueckwaertsAbruf.zuruecksetzen()
            EtfRueckwaertsAbruf.starten(ordner, jetzt = { uhr + 60_000L })
            assertTrue(EtfRueckwaertsAbruf.zustand.value.gesperrt)
            assertTrue(EtfRueckwaertsAbruf.zustand.value.fertig >= 1)

            // Auch wenn laden() waehrend Sperre aufgerufen wird, bleibt gesperrt = true mit korrektem Fortschritt
            val neu = runBlocking {
                EtfRueckwaertsAbruf.laden(
                    abruf = { MarketApi.EtfTop(200, emptyList()) },
                    etfs = etfs,
                    erlaubt = { true },
                    pause = 0L,
                    jetzt = { uhr + 120_000L },
                )
            }
            assertEquals(0, neu)
            assertTrue(EtfRueckwaertsAbruf.zustand.value.gesperrt)
            assertEquals(1, EtfRueckwaertsAbruf.zustand.value.fertig)
            assertEquals(2, EtfRueckwaertsAbruf.zustand.value.gesamt)

            // Symmetrischer Abgleich: BRK.B gespeichert, gesucht mit BRK-B (und umgekehrt)
            val d = EtfRueckwaertsAbruf.daten()!!
            assertEquals(1, EtfRueckwaerts.finden(d, "BRK-B").size)
            assertEquals(1, EtfRueckwaerts.finden(d, "BRK.B").size)
        } finally {
            EtfRueckwaertsAbruf.zuruecksetzen()
            ordner.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- B7: UsLiquiditaetApi

    @Test
    fun b7_ticOhneSpaltenverschiebungUndTipsUndWochenendRrp() {
        // TIC Table 5 mit leerer Zelle in Monat 2 (Index 2): Index 12 (Vorjahr) darf nicht verrutschen!
        val monate = (0..12).map { i -> "2025-%02d".format(12 - (i % 12)) }
        val kopf = "Country\t" + monate.joinToString("\t")
        val werte = listOf("1000.0", "980.0", "", "950.0", "940.0", "930.0", "920.0", "910.0", "900.0", "890.0", "880.0", "870.0", "800.0")
        val zeile = "Japan\t" + werte.joinToString("\t")
        val tic = UsLiquiditaetApi.ticLesen("$kopf\n$zeile\nGrand Total\t5000.0")!!
        val jp = tic.top.single()
        assertEquals(1000.0, jp.bestandMrd, 1e-9)
        assertEquals(20.0, jp.aenderungMonatMrd!!, 1e-9)
        assertEquals(200.0, jp.aenderungJahrMrd!!, 1e-9)

        // TreasuryDirect: securityType = "TIPS" wird nicht weggefiltert und klar als TIPS gekennzeichnet
        val tdJson = """[
            {"securityType":"Note","securityTerm":"10-Year","issueDate":"2026-10-15","bidToCoverRatio":"2.5","highYield":"4.2","offeringAmount":"40000000000"},
            {"securityType":"TIPS","securityTerm":"5-Year","issueDate":"2026-10-20","bidToCoverRatio":"2.4","highYield":"1.8","offeringAmount":"20000000000"}
        ]"""
        val auktionen = UsLiquiditaetApi.auktionenLesen(tdJson, limit = 5)
        assertEquals(2, auktionen.size)
        assertTrue(auktionen.any { it.typ == "TIPS" && it.laufzeit.contains("TIPS") })

        // NY Fed RRP: 3-Tage-Wochenend-Overnight (ohne term-Feld) wird anerkannt
        val rrpJson = """{"repo":{"operations":[
            {"operationDate":"2026-10-23","operationType":"Reverse Repo","termCalenderDays":"3","totalAmtAccepted":"150000000000"},
            {"operationDate":"2026-10-22","operationType":"Reverse Repo","termCalenderDays":"1","totalAmtAccepted":"120000000000"}
        ]}}"""
        val rrp = UsLiquiditaetApi.rrpLesen(rrpJson)!!
        assertEquals("2026-10-23", rrp.datum)
        assertEquals(150.0, rrp.volumenMrd, 1e-9)
        assertEquals(30.0, rrp.aenderungMrd!!, 1e-9)
    }

    // ---------------------------------------------------------------- B8: WarnRueckblick

    @Test
    fun b8_warnRueckblickUeberstehtNullTagespunkt() {
        val start = LocalDate.of(2020, 1, 1).toEpochDay()
        val n = 200
        val serieTage = LongArray(n) { start + it }
        val serieKurs = DoubleArray(n) { 100.0 + it * 0.5 }
        // Einzelner fehlerhafter 0.0-Tageswert zwischen zwei Stuetzstellen
        serieKurs[75] = 0.0
        val zinsTage = LongArray(n) { start + it }
        val zins = DoubleArray(n) { 3.0 }
        val tage = listOf(start.toInt(), (start + 63).toInt(), (start + 126).toInt(), (start + 199).toInt())
        val kurve = WarnRueckblick.strategieKurve(tage, serieTage, serieKurs, zinsTage, zins, emptyList(), 10.0)
        assertNotNull("Strategiekurve darf bei einzelnem 0.0-Zwischenpunkt nicht abbrechen", kurve)
        assertEquals(tage.size, kurve!!.size)
        assertTrue(kurve.all { it.isFinite() && it > 0.0 })
    }

    // ---------------------------------------------------------------- B9: Entnahmeplan

    @Test
    fun b9_entnahmeplanBuchtRentenNachAufbrauchUndBeiNullStartvermoegen() {
        val folge = Entnahmeplan.Folge(DoubleArray(10) { 0.0 }, DoubleArray(10) { 0.0 }, DoubleArray(10) { 0.0 })
        val rente = Entnahmeplan.Einkunft("Rente", betragJahr = 12_000.0, abAlter = 65, inflationsangepasst = true)
        val plan = Entnahmeplan.Plan(
            vermoegen = 20_000.0, entnahme = 24_000.0, jahre = 10, aktienanteil = 0.5, kosten = 0.0,
            startAlter = 65, einkuenfte = listOf(rente),
        )
        val lauf = Entnahmeplan.lauf(plan, folge)
        assertNotNull("Depot laeuft im 2. Jahr leer", lauf.leerIm)
        // Auch in allen Folgejahren nach Depot-Aufbrauch fliessen die 12.000 EUR Rente weiter in ent[k]
        for (k in (lauf.leerIm!! + 1) until 10) {
            assertEquals(12_000.0, lauf.entnahmen[k], 1e-6)
        }
        val erg = Entnahmeplan.auswerten(listOf(folge), plan)!!
        assertTrue("entMin darf nicht auf 0 fallen, sondern mindestens 12.000 sein", erg.entMin >= 12_000.0 - 1e-6)

        // hoechsteEntnahme bei vermoegen == 0.0 mit laufender Rente -> 12.000 statt 0
        val planNull = plan.copy(vermoegen = 0.0)
        val maxEnt = Entnahmeplan.hoechsteEntnahme(listOf(folge), planNull, 1.0)!!
        assertEquals(12_000.0, maxEnt, 1.0)
    }

    // ---------------------------------------------------------------- Kriterien: FairesKgv, Altman, BullBear, Aktienfinder

    @Test
    fun kriterien_fairesKgvWachstumsbereinigtUndDynamischeObergrenze() {
        // Perfekt stetiges +25 %-Wachstum darf nicht als instabil bestraft werden
        val wachser = listOf(100.0, 125.0, 156.25, 195.3125, 244.140625)
        val (stabil, vk) = FairesKgv.stabilitaet(wachser)!!
        assertEquals(2.0, stabil, 1e-9)
        assertTrue("Residuen-Schwankung nahe 0: $vk", vk!! < 0.01)

        // Qualitaetswachser erhaelt ein faires KGV deutlich ueber der alten starren 18,2-Grenze
        val erg = FairesKgv.berechne(wachser, marktmacht = 90.0, umsatzrendite = 25.0, ekRendite = 25.0)!!
        assertTrue("Wachser faires KGV ${erg.fair} > 25", erg.fair > 25.0)
        assertTrue("Wachser faires KGV ${erg.fair} <= 35", erg.fair <= FairesKgv.OBERGRENZE_MAX + 1e-9)

        // Schrumpfende Gewinne werden NICHT als stabil belohnt
        val schrumpfer = listOf(200.0, 140.0, 80.0, 40.0)
        val (stabilSchrumpf, _) = FairesKgv.stabilitaet(schrumpfer)!!
        assertTrue("Schrumpfer darf nicht Stabilitaet 2.0 erhalten", stabilSchrumpf < 2.0)
    }

    @Test
    fun kriterien_altmanBuybackBluechipKeinPleiteAlarm() {
        // McDonald's-/Starbucks-Profil: negatives Buch-EK (ta < tl), starkes EBIT, hoher FCF, Zinsdeckung > 5
        val bluechip = Qualitaet.Jahr(
            ende = "2025-12-31", waehrung = "USD",
            bilanzsumme = 55_000.0, verbindlichkeiten = 60_000.0,
            betriebskapital = 1_000.0, gewinnruecklagen = 50_000.0,
            ebit = 11_000.0, zinsaufwand = 1_200.0, freierCashflow = 7_500.0,
            nettogewinn = 8_500.0, cashflow = 9_500.0,
        )
        // Z'' waere unter 1,1 wenn WC stark negativ waere -> hier extra WC = -15_000 fuer Z'' < 1,1
        val bluechipTief = bluechip.copy(betriebskapital = -15_000.0, gewinnruecklagen = -10_000.0)
        val a = Qualitaet.altman(bluechipTief, 200_000.0, Qualitaet.Fassung.ANDERE)!!
        assertTrue("Roher Z'' liegt unter 1,1: ${a.z}", a.z < 1.1)
        assertEquals("Buyback-Bluechip darf nicht GEFAEHRDET (ROT) sein", Qualitaet.Zone.GRAU, a.zone)

        // Wirklich angeschlagene Firma (negativer FCF, Zinsdeckung < 2): bleibt GEFAEHRDET!
        val krisenFirma = bluechipTief.copy(ebit = 1_000.0, zinsaufwand = 1_500.0, freierCashflow = -2_000.0)
        val aKrise = Qualitaet.altman(krisenFirma, 5_000.0, Qualitaet.Fassung.ANDERE)!!
        assertEquals(Qualitaet.Zone.GEFAEHRDET, aKrise.zone)
    }

    @Test
    fun kriterien_bullBearVerfehltUndFdaRueckrufDifferenziert() {
        val jetzt = ms("2026-10-01")
        // VERFEHLT unterdrueckt Thema.WARNUNG
        val fVerfehlt = BullBear.Fakten(
            ergebnisse = listOf(1.0 to 1.2, 1.0 to 1.3, 1.1 to 1.2),
        )
        val schlagWarnung = listOf(BullBear.Schlagzeile("Firm misses analysts estimates and cuts guidance", jetzt, "1"))
        val pVerfehlt = BullBear.auswerten(fVerfehlt, schlagWarnung, jetzt)
        assertTrue(pVerfehlt.any { it.kennzahl == BullBear.Kennzahl.VERFEHLT })
        assertFalse("Thema.WARNUNG muss bei VERFEHLT entfallen", pVerfehlt.any { it.thema == BullBear.Thema.WARNUNG })

        // FDA_RUECKRUF entfernt FDA-Medikamentenrueckruf, laesst aber Cyberangriff unter Thema.RUECKRUF stehen
        val fFda = BullBear.Fakten(fdaRueckrufe = 1)
        val schlagFdaUndCyber = listOf(
            BullBear.Schlagzeile("FDA Class I recall for contaminated drug batch", jetzt, "1"),
            BullBear.Schlagzeile("Company hit by major data breach and cyberattack", jetzt, "2"),
        )
        val pFda = BullBear.auswerten(fFda, schlagFdaUndCyber, jetzt)
        assertTrue(pFda.any { it.kennzahl == BullBear.Kennzahl.FDA_RUECKRUF })
        val rueckrufPunkt = pFda.firstOrNull { it.thema == BullBear.Thema.RUECKRUF }
        assertNotNull("Cyberangriff darf durch FDA_RUECKRUF nicht verschluckt werden", rueckrufPunkt)
        assertEquals(1, rueckrufPunkt!!.belege.size)
        assertTrue(rueckrufPunkt.belege.first().titel.contains("cyberattack"))
    }

    @Test
    fun kriterien_aktienfinderBankenFcfUndDoppelzaehlung() {
        val banken = (1..6).map { i ->
            Aktienfinder.Daten(
                "BK$i", "Bank $i", branche = "BANKEN",
                kgv = 8.0 + i, kbv = 0.8 + i * 0.1, kuv = 3.0, evEbitda = 10.0,
                freierCashflow = 500.0, boersenwert = 10_000.0,
            )
        }
        val tech = (1..6).map { i ->
            Aktienfinder.Daten(
                "TC$i", "Tech $i", branche = "SOFTWARE",
                kgv = 25.0 + i, kbv = 5.0, kuv = 6.0, evEbitda = 18.0,
                freierCashflow = 800.0, boersenwert = 10_000.0, // 8 % FCF-Rendite -> 80 Punkte
                marge = 30.0, eigenkapitalRendite = 25.0,
            )
        }
        val erg = Aktienfinder.bewerten(banken + tech).associateBy { it.symbol }
        val bank = erg.getValue("BK1")
        assertNull("Banken erhalten kein KUV", bank.kennzahlen[Aktienfinder.Kennzahl.KUV])
        assertNull("Banken erhalten kein EV/EBITDA", bank.kennzahlen[Aktienfinder.Kennzahl.EV_EBITDA])
        assertNull("Banken erhalten keine FCF-Rendite", bank.kennzahlen[Aktienfinder.Kennzahl.FCF_RENDITE])

        val software = erg.getValue("TC1")
        assertNotNull("Tech erhaelt FCF-Rendite im Bewertungsbereich", software.kennzahlen[Aktienfinder.Kennzahl.FCF_RENDITE])
        assertEquals(80.0, software.kennzahlen[Aktienfinder.Kennzahl.FCF_RENDITE]!!, 1e-9)

        // Doppelzaehlung QUALITAET vs. MARKTMACHT: mit Marktmacht-Preismacht zaehlt MARGE in QUALITAET nur halb
        val basisQ = Aktienfinder.Daten("Q1", "Q1", branche = "SOFTWARE", kgv = 20.0, marge = 40.0, gewinn = 10.0, gewinnErwartet = 10.0)
        val mitMm = basisQ.copy(
            symbol = "Q2",
            marktmacht = Marktmacht.Ergebnis(
                90.0, Marktmacht.Stufe.HOCH,
                mapOf(Marktmacht.Teil.PREISMACHT to 90.0),
                Marktmacht.Angaben(marge = 40.0, branchenMarge = 20.0, jahre = 3, jahreUeber = 3),
            ),
        )
        val qErg = Aktienfinder.bewerten(listOf(basisQ, mitMm)).associateBy { it.symbol }
        // Q1: MARGE (100, gew 1.0) + WACHSTUM (50, gew 1.0) + neutral BILANZ (50, gew 3.0) -> (100+50+150)/5 = 60.0
        // Q2: MARGE (100, gew 0.5) + WACHSTUM (50, gew 1.0) + neutral BILANZ (50, gew 3.0) -> (50+50+150)/4.5 = 55.56
        assertTrue(qErg.getValue("Q2").bereiche[Aktienfinder.Bereich.QUALITAET]!! < qErg.getValue("Q1").bereiche[Aktienfinder.Bereich.QUALITAET]!!)
    }

    // ---------------------------------------------------------------- Top-5 Neue Bewertungsmodelle (0.85)

    @Test
    fun modell1_evFcfHistorieEntityFcfUndReverseDcf() {
        val kurse = listOf(kerze("2022-12-31", 80.0), kerze("2023-12-31", 100.0), kerze("2024-12-31", 120.0))
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 400.0, umsatz = 2000.0, ebit = 500.0, freierCashflow = 400.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 480.0, umsatz = 2400.0, ebit = 600.0, freierCashflow = 500.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 576.0, umsatz = 2880.0, ebit = 720.0, freierCashflow = 625.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 2500.0, steuersatz = 0.2),
        )
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 130.0, kgv = 22.0, verlust = false,
            jahre = jahre, aktien = 100.0, kasse = 2500.0, schulden = 500.0, ekRendite = 25.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, kursHistorie = kurse,
        )
        val evFcf = Bewertungsmodelle085.evFcfHistorie(e)
        assertTrue(evFcf.anwendbar)
        assertTrue(evFcf.wertJeAktie!! > 100.0)

        // Entity-FCF mit 20 EUR Nettokasse je Aktie > mit 20 EUR Nettoschulden je Aktie (bei gleichem WACC exakt +40)
        val waccFest = Bewertungsmodelle085.wacc(e)
        val mitKasse = Bewertungsmodelle085.fcfYieldBewertung(e, waccFest)
        val mitSchuld = Bewertungsmodelle085.fcfYieldBewertung(
            Bewertungsmodelle.Eingabe(
                gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 130.0, kgv = 22.0, verlust = false,
                jahre = jahre, aktien = 100.0, kasse = 0.0, schulden = 2000.0, ekRendite = 25.0, buchwertJeAktie = null,
                dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
                anleihezins = 4.0, lynch = null,
            ),
            waccFest,
        )
        assertTrue(mitKasse.anwendbar && mitSchuld.anwendbar)
        assertTrue("Nettokasse hebt Entity-FCF-Wert", mitKasse.wertJeAktie!! > mitSchuld.wertJeAktie!! + 30.0)

        // Entity-FCF-Reverse-DCF
        val rev = Bewertungsmodelle085.fcfReverseDcf(e)!!
        assertFalse(rev.ausserhalb)
        assertTrue(rev.fcfYieldEv > 0.0)
        assertTrue(rev.evFcf > 0.0)
        assertTrue(rev.implizitesWachstum in -10.0..30.0)
    }

    @Test
    fun modell2_roicWaccSpreadUndEvaMitLaenderpraemie() {
        val j = Qualitaet.Jahr(
            ende = "2024-12-31", ebit = 400.0, steuersatz = 0.25, investiertesKapital = 1000.0,
            gesamtschulden = 200.0, zinsaufwand = 10.0, kasse = 300.0, aktien = 100.0,
        )
        val eUs = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 30.0, kgv = 15.0, verlust = false,
            jahre = listOf(j), aktien = 100.0, kasse = 300.0, schulden = 200.0, ekRendite = 25.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, laenderPraemie = 0.0,
        )
        val eEm = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 30.0, kgv = 15.0, verlust = false,
            jahre = listOf(j), aktien = 100.0, kasse = 300.0, schulden = 200.0, ekRendite = 25.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, laenderPraemie = 4.0,
        )
        val evaUs = Bewertungsmodelle085.evaAnalyse(eUs)!!
        val evaEm = Bewertungsmodelle085.evaAnalyse(eEm)!!
        assertEquals(30.0, evaUs.roic, 1e-9)
        assertTrue(evaUs.wertschaffend)
        assertTrue("Laenderpraemie hebt WACC", evaEm.wacc > evaUs.wacc + 2.0)

        val wertUs = Bewertungsmodelle085.evaBewertung(eUs)
        val wertEm = Bewertungsmodelle085.evaBewertung(eEm)
        assertTrue(wertUs.anwendbar && wertEm.anwendbar)
        assertTrue("Hoehere Laenderpraemie senkt EVA-Fair-Value", wertUs.wertJeAktie!! > wertEm.wertJeAktie!!)
        assertEquals("DEU", Bewertungsmodelle085.landZuIso3("Germany"))
        assertEquals("USA", Bewertungsmodelle085.landZuIso3("United States"))
    }

    @Test
    fun modell3_reitPFfoUndAffoErsetzenStandardDcf() {
        // [0.90] Sechs Jahre: ein Historienmodell mit weniger Jahren zaehlt nicht in die Spanne (Bewertungsrouter.HISTORIE_JAHRE_MIN)
        val kurse = listOf(kerze("2019-12-31", 36.0), kerze("2020-12-31", 40.0), kerze("2021-12-31", 42.0), kerze("2022-12-31", 45.0), kerze("2023-12-31", 50.0), kerze("2024-12-31", 55.0))
        val reitJahre = listOf(
            Qualitaet.Jahr("2019-12-31", nettogewinn = 90.0, abschreibungen = 180.0, capex = -450.0, dividenden = 195.0, freierCashflow = -120.0, aktien = 100.0, bilanzsumme = 4600.0, verbindlichkeiten = 2300.0),
            Qualitaet.Jahr("2020-12-31", nettogewinn = 92.0, abschreibungen = 185.0, capex = -470.0, dividenden = 200.0, freierCashflow = -130.0, aktien = 100.0, bilanzsumme = 4700.0, verbindlichkeiten = 2350.0),
            Qualitaet.Jahr("2021-12-31", nettogewinn = 96.0, abschreibungen = 190.0, capex = -480.0, dividenden = 205.0, freierCashflow = -140.0, aktien = 100.0, bilanzsumme = 4800.0, verbindlichkeiten = 2400.0),
            Qualitaet.Jahr("2022-12-31", nettogewinn = 100.0, abschreibungen = 200.0, capex = -500.0, dividenden = 210.0, freierCashflow = -150.0, aktien = 100.0, bilanzsumme = 5000.0, verbindlichkeiten = 2500.0),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 110.0, abschreibungen = 210.0, capex = -600.0, dividenden = 225.0, freierCashflow = -200.0, aktien = 100.0, bilanzsumme = 5200.0, verbindlichkeiten = 2600.0),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 120.0, abschreibungen = 220.0, capex = -550.0, dividenden = 240.0, freierCashflow = -180.0, aktien = 100.0, bilanzsumme = 5400.0, verbindlichkeiten = 2700.0),
        )
        // FFO 2024 = 120 + 220 = 340 -> 3.40/Aktie; AFFO = 340 - min(550, 0.25*340) = 255 -> 2.55/Aktie
        assertEquals(340.0, Bewertungsmodelle085.ffo(reitJahre.last())!!, 1e-9)
        assertEquals(255.0, Bewertungsmodelle085.affo(reitJahre.last())!!, 1e-9)
        assertEquals(240.0 / 340.0 * 100.0, Bewertungsmodelle085.reitFfoQuote(reitJahre.last())!!, 1e-9)

        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.REIT, kurs = 52.0, kgv = 40.0, verlust = false,
            jahre = reitJahre, aktien = 100.0, kasse = 100.0, schulden = 2000.0, ekRendite = 5.0, buchwertJeAktie = null,
            dividendenrendite = 4.5, ausschuettung = 200.0, dividendenrendite5J = 4.2, beta = 0.8, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, kursHistorie = kurse,
        )
        val pFfo = Bewertungsmodelle085.reitPFfo(e)
        val affo = Bewertungsmodelle085.reitAffo(e)
        assertTrue(pFfo.anwendbar && affo.anwendbar)
        assertTrue("P/FFO Fair Value plausibel: ${pFfo.wertJeAktie}", pFfo.wertJeAktie!! in 40.0..70.0)
        assertTrue("AFFO Fair Value plausibel: ${affo.wertJeAktie}", affo.wertJeAktie!! in 25.0..90.0)

        // Gesamtspanne fuer REIT funktioniert sauber trotz negativem Standard-FCF!
        val basis = Bewertungsmodelle.alle(e)
        val erw = Bewertungsmodelle085.alle(e)
        val gesamt = Bewertungsmodelle085.gesamtMitErweiterung(basis, erw, Bewertungsmodelle.Gattung.REIT, 52.0)
        assertNotNull("REIT erhaelt durch P/FFO, AFFO & H-Model eine tragfaehige Gesamtspanne", gesamt)
        assertTrue(gesamt!!.anzahl >= 4)
    }

    @Test
    fun modell4_dividendHModelUndTotalShareholderYield() {
        // Dividendenwachser: Dividende steigt um 10 % p.a. (200 -> 220 -> 242 -> 266.2 bei 100 Aktien) + 300 Rueckkauf
        val jahre = listOf(
            Qualitaet.Jahr("2021-12-31", nettogewinn = 600.0, dividenden = 200.0, rueckkauf = 200.0, aktien = 100.0),
            Qualitaet.Jahr("2022-12-31", nettogewinn = 660.0, dividenden = 220.0, rueckkauf = 250.0, aktien = 100.0),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 726.0, dividenden = 242.0, rueckkauf = 280.0, aktien = 100.0),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 800.0, dividenden = 266.2, rueckkauf = 300.0, aktien = 100.0),
        )
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 12.5, verlust = false,
            jahre = jahre, aktien = 100.0, kasse = 500.0, schulden = 200.0, ekRendite = 20.0, buchwertJeAktie = null,
            dividendenrendite = 2.662, ausschuettung = 35.0, dividendenrendite5J = 2.5, beta = 1.0, risikofrei = 4.0,
            anleihezins = 4.0, lynch = null, dividendeJeAktie = 2.662,
        )
        val gordon = Bewertungsmodelle.gordon(e)
        val hModel = Bewertungsmodelle085.dividendHModel(e)
        assertTrue(gordon.anwendbar && hModel.anwendbar)
        // H-Model: r = 9.0 %, gL = 2.5 %, gS = 10.0 %, H = 5:
        // V = 2.662 * (1.025 + 5 * 0.075) / 0.065 = 2.662 * 1.40 / 0.065 = 57.335
        // Gordon (g capped 4 %): 2.662 * 1.04 / 0.05 = 55.37
        assertTrue("H-Model hebt 4%-Gordon-Deckel fuer Dividendenwachser auf", hModel.wertJeAktie!! > gordon.wertJeAktie!!)

        val tsy = Bewertungsmodelle085.shareholderYield(e)!!
        assertEquals(2.662, tsy.dividendenRendite, 1e-3)
        assertEquals(3.0, tsy.rueckkaufRendite, 1e-3)
        assertEquals(5.662, tsy.gesamtRendite, 1e-3)
        assertEquals(10.0, tsy.dividendenWachstum!!, 0.2)
        assertEquals(12.662, tsy.chowder!!, 0.2)
    }

    @Test
    fun modell5_ruleOf40OhlsonUndBankResidualThesaurierung() {
        // 5A: Rule of 40 fuer Software/SaaS (+28 % Umsatzwachstum + 22 % FCF-Marge = 50 -> STARK)
        val saasJahre = listOf(
            Qualitaet.Jahr("2023-12-31", umsatz = 1000.0, freierCashflow = 180.0, aktien = 100.0, gesamtschulden = 100.0, kasse = 500.0),
            Qualitaet.Jahr("2024-12-31", umsatz = 1280.0, freierCashflow = 281.6, aktien = 100.0, gesamtschulden = 100.0, kasse = 600.0),
        )
        val eSaas = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 45.0, verlust = false,
            jahre = saasJahre, aktien = 100.0, kasse = 600.0, schulden = 100.0, ekRendite = 20.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.2, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, sektor = "Technology", branche = "Software - Application",
        )
        val r40 = Bewertungsmodelle085.ruleOf40(eSaas)!!
        assertEquals(50.0, r40.punktzahl, 1e-6)
        assertEquals(Bewertungsmodelle085.RuleOf40Stufe.STARK, r40.stufe)
        assertEquals(8.0, r40.fairesEvUmsatz, 1e-6)
        val r40Bew = Bewertungsmodelle085.ruleOf40Bewertung(eSaas)
        assertTrue(r40Bew.anwendbar)
        assertEquals((8.0 * 1280.0 - 100.0 + 600.0) / 100.0, r40Bew.wertJeAktie!!, 1e-6)

        // Nicht-SaaS erhaelt kein Rule of 40
        val keinSaas = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 15.0, verlust = false,
            jahre = saasJahre, aktien = 100.0, kasse = 600.0, schulden = 100.0, ekRendite = 20.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, sektor = "Industrials", branche = "Specialty Industrial Machinery",
        )
        assertNull(Bewertungsmodelle085.ruleOf40(keinSaas))
        assertEquals(Bewertungsmodelle085.Grund.KEIN_SAAS, Bewertungsmodelle085.ruleOf40Bewertung(keinSaas).grund)

        // 5B: Ohlson O-Score: Buyback-Bluechip mit negativem EK ist SICHER; Verlust-Krisenkonzern ist GEFAEHRDET
        val mcdPrev = Qualitaet.Jahr("2024-12-31", nettogewinn = 8.0e9, bilanzsumme = 54.0e9, verbindlichkeiten = 59.0e9, umlaufvermoegen = 5.0e9, kurzfristSchulden = 4.0e9, cashflow = 9.0e9)
        val mcdNow = Qualitaet.Jahr("2025-12-31", nettogewinn = 8.5e9, bilanzsumme = 55.0e9, verbindlichkeiten = 60.0e9, umlaufvermoegen = 5.0e9, kurzfristSchulden = 4.0e9, cashflow = 9.5e9)
        val oMcd = Bewertungsmodelle085.ohlsonOScore(listOf(mcdPrev, mcdNow))!!
        assertTrue(oMcd.negativesEigenkapital)
        assertEquals(Bewertungsmodelle085.OhlsonZone.SICHER, oMcd.zone)
        assertTrue(oMcd.wahrscheinlichkeit < 0.10)

        val krisePrev = Qualitaet.Jahr("2024-12-31", nettogewinn = -60e6, bilanzsumme = 500e6, verbindlichkeiten = 600e6, umlaufvermoegen = 90e6, kurzfristSchulden = 180e6, cashflow = -50e6)
        val kriseNow = Qualitaet.Jahr("2025-12-31", nettogewinn = -120e6, bilanzsumme = 500e6, verbindlichkeiten = 650e6, umlaufvermoegen = 80e6, kurzfristSchulden = 200e6, cashflow = -80e6)
        val oKrise = Bewertungsmodelle085.ohlsonOScore(listOf(krisePrev, kriseNow))!!
        assertEquals(Bewertungsmodelle085.OhlsonZone.GEFAEHRDET, oKrise.zone)
        assertTrue(oKrise.wahrscheinlichkeit > 0.59)

        // 5C: Bank-RESIDUAL mit Buchwert-Thesaurierung (2-Phasen Excess Return)
        val bankJahre = listOf(
            Qualitaet.Jahr("2023-12-31", nettogewinn = 150.0, bilanzsumme = 10_000.0, verbindlichkeiten = 9_000.0, aktien = 100.0),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 160.0, bilanzsumme = 10_000.0, verbindlichkeiten = 9_000.0, aktien = 100.0),
        )
        val bankThesauriert = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.BANK, kurs = 15.0, kgv = 10.0, verlust = false,
            jahre = bankJahre, aktien = 100.0, kasse = null, schulden = null, ekRendite = 15.5, buchwertJeAktie = null,
            dividendenrendite = 3.0, ausschuettung = 30.0, dividendenrendite5J = 3.0, beta = 1.0, risikofrei = 4.0,
            anleihezins = 4.0, lynch = null,
        )
        val bankVollAus = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.BANK, kurs = 15.0, kgv = 10.0, verlust = false,
            jahre = bankJahre, aktien = 100.0, kasse = null, schulden = null, ekRendite = 15.5, buchwertJeAktie = null,
            dividendenrendite = 3.0, ausschuettung = 100.0, dividendenrendite5J = 3.0, beta = 1.0, risikofrei = 4.0,
            anleihezins = 4.0, lynch = null,
        )
        val wThes = Bewertungsmodelle.residualeinkommen(bankThesauriert).wertJeAktie!!
        val wVoll = Bewertungsmodelle.residualeinkommen(bankVollAus).wertJeAktie!!
        assertTrue("Thesaurierende profitable Bank (${wThes}) muss hoeher bewertet werden als bei 100 % Ausschuettung (${wVoll})", wThes > wVoll)
        assertTrue(wThes > 10.0) // ueber Buchwert 10
    }

    // ---------------------------------------------------------------- Texte & Zweisprachigkeit (0.85)

    @Test
    fun texte085VollstaendigZweisprachigUndDauerregelnKonform() {
        val de = Bewertungsmodelle085Texte.schluessel(true)
        val en = Bewertungsmodelle085Texte.schluessel(false)
        assertEquals(de, en)
        assertTrue(de.isNotEmpty())
        for (lang in listOf(true, false)) {
            val k = Bewertungsmodelle085Texte.schluessel(lang)
            Bewertungsmodelle085.Modell.entries.forEach { m ->
                assertTrue("m.${m.name}", "m.${m.name}" in k)
                assertTrue("e.${m.name}", "e.${m.name}" in k)
                assertTrue("r.${m.name}", "r.${m.name}" in k)
                assertTrue("q.${m.name}", "q.${m.name}" in k)
            }
            Bewertungsmodelle085.Art.entries.forEach { assertTrue("a.${it.name}", "a.${it.name}" in k) }
            Bewertungsmodelle085.Grund.entries.forEach { assertTrue("g.${it.name}", "g.${it.name}" in k) }
            k.forEach { key ->
                val txt = Bewertungsmodelle085Texte.text(lang, key)
                assertTrue("Leer: $key", txt.isNotBlank())
                assertFalse("Kein Geviertstrich/Semikolon in $key", txt.contains('—') || txt.contains(';') || txt.contains("(i)"))
            }
        }
    }
}
