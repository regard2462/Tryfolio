package app.tryfolio

import app.tryfolio.engine.ExportBericht
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.engine.Kapitalverwendung.Punkt
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SeitenText
import app.tryfolio.i18n.Kapital083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.83: Kapitalverwendung und Schuldenfaelligkeiten aus den SEC-Jahresberichten. Feste Beispielzahlen (Apple, NVIDIA, AT&T aus den
// companyfacts vom 23.11.2026, gekuerzt), Rechenwege von Hand.
class Fassung083KapitalTest {

    private fun fluss(ende: String, wert: Double, konto: String, eingang: String, beginn: String = (ende.take(4).toInt() - 1).toString() + ende.drop(4)) =
        Punkt(beginn, ende, wert, "10-K", eingang, konto)

    private fun stand(ende: String, wert: Double, konto: String, eingang: String) = Punkt("", ende, wert, "10-K", eingang, konto)

    // Apple, Geschaeftsjahre bis 2024-09-28 und 2025-09-27 (Milliarden als volle Zahlen)
    private fun apple(): HashMap<String, List<Punkt>> {
        val a = "A"; val b = "B"
        fun f(n: String, w24: Double, w25: Double) = listOf(fluss("2024-09-28", w24, a, "2025-10-31"), fluss("2025-09-27", w25, b, "2026-10-30"))
        val m = HashMap<String, List<Punkt>>()
        m[Kapitalverwendung.AKTIEN] = listOf(
            fluss("2023-09-30", 15_812_547_000.0, a, "2025-10-31"), fluss("2024-09-28", 15_408_095_000.0, a, "2025-10-31"),
            fluss("2024-09-28", 15_408_095_000.0, b, "2026-10-30"), fluss("2025-09-27", 15_004_697_000.0, b, "2026-10-30"),
        )
        m["PaymentsForRepurchaseOfCommonStock"] = f("", 94_949e6, 90_711e6)
        m["ShareBasedCompensation"] = f("", 11_688e6, 12_863e6)
        m["RevenueFromContractWithCustomerExcludingAssessedTax"] = f("", 391_035e6, 416_161e6)
        m[Kapitalverwendung.BETRIEB] = f("", 118_254e6, 111_482e6)
        m["PaymentsToAcquirePropertyPlantAndEquipment"] = f("", 9_447e6, 12_715e6)
        m[Kapitalverwendung.KASSE] = listOf(stand("2025-09-27", 35_934e6, b, "2026-10-30"))
        m["MarketableSecuritiesCurrent"] = listOf(stand("2025-09-27", 18_763e6, b, "2026-10-30"))
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val faellig = listOf(12_393e6, 10_078e6, 9_300e6, 5_235e6, 4_972e6)
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEachIndexed { i, s -> m[p + s] = listOf(stand("2025-09-27", faellig[i], b, "2026-10-30")) }
        m[p + "AfterYearFive"] = listOf(stand("2025-09-27", 49_303e6, b, "2026-10-30"))
        return m
    }

    @Test fun appleRechnetJedenPosten() {
        val e = Kapitalverwendung.rechnen(apple())!!
        val j = e.jahre.last()
        assertEquals("2025-09-27", j.ende)
        // 15.004.697 / 15.408.095 - 1 = -2,618 %
        assertEquals(-2.618, j.aktienPct!!, 0.001)
        assertEquals(15_004_697_000.0, j.aktien!!, 1.0)
        assertEquals(90_711e6, j.rueckkauf!!, 1.0)
        // 12.863 / 416.161 = 3,091 %
        assertEquals(3.091, j.verguetungAnteil!!, 0.001)
        // FCF = 111.482 - 12.715 = 98.767, nach Verguetung 85.904
        assertEquals(98_767e6, j.fcf!!, 1.0)
        assertEquals(85_904e6, j.fcfNachVerguetung!!, 1.0)
        // zwei Jahre Kette: (15.004.697 / 15.812.547) - 1 = -5,109 %, Rueckkaeufe im Schnitt (94.949 + 90.711) / 2 = 92.830
        val s = e.satz!!
        assertEquals(2, s.jahreAktien)
        assertEquals(-5.109, s.aktienPct!!, 0.001)
        assertEquals(92_830e6, s.rueckkaufSchnitt!!, 1.0)
    }

    @Test fun faelligkeitenUndDeckungApple() {
        val f = Kapitalverwendung.rechnen(apple())!!.faelligkeit!!
        assertEquals("2025-09-27", f.ende)
        assertEquals(listOf(12_393e6, 10_078e6, 9_300e6, 5_235e6, 4_972e6), f.jahre)
        assertEquals(41_978e6, f.summe, 1.0)
        assertEquals(49_303e6, f.danach!!, 1.0)
        // Kasse 35.934 + 18.763 = 54.697, FCF 98.767 -> Mittel 153.464, faellig in 2 Jahren 22.471 -> 6,830
        assertEquals(54_697e6, f.kasse!!, 1.0)
        assertEquals(22_471e6, f.faellig2, 1.0)
        assertEquals(153_464e6 / 22_471e6, f.deckung!!, 1e-9)
    }

    // NVIDIA: Aktienteilung 10:1 im Juni 2024. Die Meldung vom Februar 2024 nennt 2.494 / 2.507 / 2.535 Mio., die vom Februar 2025
    // 24.804 / 24.940 / 25.070 Mio. Ein Vergleich quer durch die Meldungen ergaebe fast +900 %.
    @Test fun aktienteilungWirdNichtZurVeraenderung() {
        val n = listOf(
            fluss("2022-01-30", 2_535e6, "M24", "2024-02-21"), fluss("2023-01-29", 2_507e6, "M24", "2024-02-21"), fluss("2024-01-28", 2_494e6, "M24", "2024-02-21"),
            fluss("2023-01-29", 25_070e6, "M25", "2025-02-26"), fluss("2024-01-28", 24_940e6, "M25", "2025-02-26"), fluss("2025-01-26", 24_804e6, "M25", "2025-02-26"),
        )
        val k = Kapitalverwendung.aktienKette(n)!!
        assertEquals(3, k.jahre)
        assertEquals(listOf("2025-01-26", "2024-01-28", "2023-01-29", "2022-01-30"), k.enden)
        // Schritte: 24.804/24.940, 24.940/25.070 (Meldung 2025), 2.507/2.535 (Meldung 2024)
        assertEquals(24_804.0 / 24_940.0, k.faktor.getValue("2025-01-26"), 1e-12)
        assertEquals(24_940.0 / 25_070.0, k.faktor.getValue("2024-01-28"), 1e-12)
        assertEquals(2_507.0 / 2_535.0, k.faktor.getValue("2023-01-29"), 1e-12)
        // 0,994547 * 0,994814 * 0,988955 = 0,97844 -> -2,16 %
        assertEquals(-2.156, (k.gesamt - 1.0) * 100.0, 0.005)
        // 2022 auf die Basis nach der Teilung: 25.070 / (2.507 / 2.535) = 25.350
        assertEquals(25_350e6, k.wert.getValue("2022-01-30"), 1e6)
        assertTrue(k.gesamt > 0.9 && k.gesamt < 1.0)
    }

    @Test fun luckeImJahrUnterbrichtDieKette() {
        // 2025 und 2024 in einer Meldung, 2023 fehlt, 2022 allein
        val n = listOf(
            fluss("2024-01-28", 100.0, "X", "2025-03-01"), fluss("2025-01-26", 90.0, "X", "2025-03-01"),
            fluss("2022-01-30", 120.0, "Y", "2023-03-01"),
        )
        val k = Kapitalverwendung.aktienKette(n)!!
        assertEquals(1, k.jahre)
        assertEquals(-10.0, (k.gesamt - 1.0) * 100.0, 1e-9)
        // eine Kette mit nur einem Schritt gibt keinen Satz zur Aktienzahl
        val r = hashMapOf(Kapitalverwendung.AKTIEN to n)
        assertNull(Kapitalverwendung.rechnen(r)!!.satz)
    }

    @Test fun keineRueckkaeufeKeinSatzTeil() {
        val r = apple()
        r.remove("PaymentsForRepurchaseOfCommonStock")
        val e = Kapitalverwendung.rechnen(r)!!
        assertNull(e.jahre.last().rueckkauf)
        assertNull(e.satz!!.rueckkaufSchnitt)
        assertNotNull(e.satz!!.aktienPct)
        assertEquals("Aktienzahl in 2 Jahren −5 %", Kapital083Texte.satz(true, e.satz!!, { "−5 %" }, { "x" }))
        // gemeldete Nullen: kein Schnitt ueber null
        r["PaymentsForRepurchaseOfCommonStock"] = listOf(
            fluss("2024-09-28", 0.0, "A", "2025-10-31"), fluss("2025-09-27", 0.0, "B", "2026-10-30"),
        )
        assertNull(Kapitalverwendung.rechnen(r)!!.satz!!.rueckkaufSchnitt)
        assertEquals(0.0, Kapitalverwendung.rechnen(r)!!.jahre.last().rueckkauf!!, 0.0)
    }

    @Test fun nurRueckkaeufeOhneAktienkette() {
        val r = hashMapOf(
            "PaymentsForRepurchaseOfCommonStock" to listOf(
                fluss("2023-12-31", 10e9, "A", "2024-02-01"), fluss("2024-12-31", 14e9, "B", "2025-02-01"), fluss("2025-12-31", 12e9, "C", "2026-02-01"),
            ),
        )
        val s = Kapitalverwendung.rechnen(r)!!.satz!!
        assertNull(s.aktienPct)
        assertEquals(3, s.jahreRueck)
        assertEquals(12e9, s.rueckkaufSchnitt!!, 1.0)
        assertEquals("Rückkäufe 12 je Jahr in 3 Jahren", Kapital083Texte.satz(true, s, { it.toString() }, { "12" }))
    }

    @Test fun alterBegriffWirdNichtGewaehlt() {
        // Umsatz: der alte Begriff endet 2018, der neue laeuft
        val r = hashMapOf(
            "Revenues" to listOf(fluss("2018-09-29", 265e9, "O", "2018-11-05")),
            "RevenueFromContractWithCustomerExcludingAssessedTax" to listOf(fluss("2025-09-27", 416e9, "N", "2026-10-30")),
            "ShareBasedCompensation" to listOf(fluss("2025-09-27", 12.8e9, "N", "2026-10-30")),
        )
        val j = Kapitalverwendung.rechnen(r)!!.jahre.last()
        assertEquals(12.8 / 416.0 * 100.0, j.verguetungAnteil!!, 1e-9)
    }

    @Test fun ersatzbegriffeFuerVerguetungUndInvestition() {
        // AT&T: Verguetung nur als Aufwand, Investitionen als ProductiveAssets, Free Cashflow 40.284 - 20.842
        val r = hashMapOf(
            "AllocatedShareBasedCompensationExpense" to listOf(fluss("2025-12-31", 536e6, "T", "2026-02-09")),
            Kapitalverwendung.BETRIEB to listOf(fluss("2025-12-31", 40_284e6, "T", "2026-02-09")),
            "PaymentsToAcquireProductiveAssets" to listOf(fluss("2025-12-31", 20_842e6, "T", "2026-02-09")),
            "Revenues" to listOf(fluss("2025-12-31", 125_648e6, "T", "2026-02-09")),
        )
        val j = Kapitalverwendung.rechnen(r)!!.jahre.last()
        assertEquals(19_442e6, j.fcf!!, 1.0)
        assertEquals(18_906e6, j.fcfNachVerguetung!!, 1.0)
        assertEquals(536.0 / 125_648.0 * 100.0, j.verguetungAnteil!!, 1e-9)
    }

    @Test fun faelligkeitGrenzfaelle() {
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val namen = listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive")
        fun satz(w: List<Double?>, konto: String = "K") = HashMap<String, List<Punkt>>().also { m ->
            namen.forEachIndexed { i, n -> w[i]?.let { v -> m[p + n] = listOf(stand("2025-12-31", v, konto, "2026-02-09")) } }
            m[Kapitalverwendung.BETRIEB] = listOf(fluss("2025-12-31", 10e9, "K", "2026-02-09"))
            m["PaymentsToAcquirePropertyPlantAndEquipment"] = listOf(fluss("2025-12-31", 4e9, "K", "2026-02-09"))
            m[Kapitalverwendung.KASSE] = listOf(stand("2025-12-31", 2e9, "K", "2026-02-09"))
        }
        // vollstaendig
        val f = Kapitalverwendung.rechnen(satz(listOf(1e9, 2e9, 3e9, 4e9, 5e9)))!!.faelligkeit!!
        // Mittel 2 + 6 = 8, faellig 3 -> 2,667
        assertEquals(8e9 / 3e9, f.deckung!!, 1e-9)
        // ein fehlender Posten ist keine Null: keine Faelligkeiten
        assertNull(Kapitalverwendung.rechnen(satz(listOf(1e9, null, 3e9, 4e9, 5e9)))!!.faelligkeit)
        // nichts faellig in zwei Jahren: keine Deckung, Summe der fuenf Jahre bleibt
        val n = Kapitalverwendung.rechnen(satz(listOf(0.0, 0.0, 3e9, 4e9, 5e9)))!!.faelligkeit!!
        assertNull(n.deckung)
        assertEquals(0.0, n.faellig2, 0.0)
        assertEquals(12e9, n.summe, 1.0)
        // keine Schulden: alles null
        assertNull(Kapitalverwendung.rechnen(satz(listOf(0.0, 0.0, 0.0, 0.0, 0.0)))!!.faelligkeit)
        // Posten aus verschiedenen Meldungen gelten nicht als ein Satz
        val gemischt = satz(listOf(1e9, 2e9, 3e9, 4e9, 5e9))
        gemischt[p + "InYearThree"] = listOf(stand("2025-12-31", 3e9, "ANDERE", "2026-02-09"))
        assertNull(Kapitalverwendung.rechnen(gemischt)!!.faelligkeit)
    }

    @Test fun negativerFreierCashflowUndKnappeKasse() {
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val m = HashMap<String, List<Punkt>>()
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEach { m[p + it] = listOf(stand("2025-12-31", 5e9, "K", "2026-02-09")) }
        m[Kapitalverwendung.BETRIEB] = listOf(fluss("2025-12-31", 1e9, "K", "2026-02-09"))
        m["PaymentsToAcquirePropertyPlantAndEquipment"] = listOf(fluss("2025-12-31", 6e9, "K", "2026-02-09"))
        m[Kapitalverwendung.KASSE] = listOf(stand("2025-12-31", 3e9, "K", "2026-02-09"))
        val e = Kapitalverwendung.rechnen(m)!!
        assertEquals(-5e9, e.jahre.last().fcf!!, 1.0)
        // Kasse 3 plus FCF -5 = -2: Deckung 0, nie negativ
        assertEquals(0.0, e.faelligkeit!!.deckung!!, 0.0)
        // Kasse 12 plus -5 = 7 gegen 10: 0,7
        m[Kapitalverwendung.KASSE] = listOf(stand("2025-12-31", 12e9, "K", "2026-02-09"))
        assertEquals(0.7, Kapitalverwendung.rechnen(m)!!.faelligkeit!!.deckung!!, 1e-9)
    }

    @Test fun kurzfristigeAnlagenNurMitStichtag() {
        val m = HashMap(apple())
        // Anlagen werden gemeldet, fehlen aber am Stichtag: Kasse unbekannt, keine Deckung, Faelligkeiten bleiben
        m["MarketableSecuritiesCurrent"] = listOf(stand("2024-09-28", 35_228e6, "A", "2025-10-31"))
        val f = Kapitalverwendung.rechnen(m)!!.faelligkeit!!
        assertNull(f.kasse)
        assertNull(f.deckung)
        assertEquals(41_978e6, f.summe, 1.0)
        // alte Anlagen (Jahre zurueck) zaehlen nicht als Pflicht
        m["MarketableSecuritiesCurrent"] = listOf(stand("2014-09-27", 1e9, "Z", "2015-10-31"))
        assertEquals(35_934e6, Kapitalverwendung.rechnen(m)!!.faelligkeit!!.kasse!!, 1.0)
    }

    @Test fun veralteteFaelligkeitenEntfallen() {
        val m = HashMap(apple())
        // Der Jahresabschluss der Faelligkeiten liegt ein Jahr vor dem letzten Geschaeftsjahr
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEach { m[p + it] = listOf(stand("2024-09-28", 1e9, "A", "2025-10-31")) }
        assertNull(Kapitalverwendung.rechnen(m)!!.faelligkeit)
    }

    @Test fun negativesEigenkapitalStoertNichts() {
        // Eigenkapital ist keine Eingabe der Rechnung: auch mit hohen Rueckkaeufen und negativem Eigenkapital rechnen alle Zeilen
        val m = apple()
        m["StockholdersEquity"] = listOf(stand("2025-09-27", -5_000e6, "B", "2026-10-30"))
        val e = Kapitalverwendung.rechnen(m)!!
        assertNotNull(e.jahre.last().fcfNachVerguetung)
        assertNotNull(e.faelligkeit!!.deckung)
    }

    @Test fun ohneDatenKeinErgebnis() {
        assertNull(Kapitalverwendung.rechnen(emptyMap()))
        assertNull(Kapitalverwendung.lesen("kein json"))
        assertNull(Kapitalverwendung.lesen("""{"facts":{"dei":{}}}"""))
    }

    @Test fun lesenNimmtNurJahresberichte() {
        val text = """{"facts":{"us-gaap":{"ShareBasedCompensation":{"units":{"USD":[
            {"start":"2024-10-01","end":"2025-09-27","val":12863000000,"accn":"B","fy":2025,"fp":"FY","form":"10-K","filed":"2025-10-31"},
            {"start":"2025-06-29","end":"2025-09-27","val":3000000000,"accn":"C","fy":2025,"fp":"Q3","form":"10-Q","filed":"2025-08-01"}]}}}}}"""
        val r = Kapitalverwendung.lesen(text)!!
        assertEquals(1, r.getValue("ShareBasedCompensation").size)
        assertEquals(12_863e6, r.getValue("ShareBasedCompensation")[0].wert, 1.0)
    }

    // ---- Anzeige: Abgleich mit dem Free Cashflow der Seite, Banken

    @Test fun abgleichMitDerSeite() {
        val e = Kapitalverwendung.rechnen(apple())!!
        // Seite nennt 98.800 (0,03 % Abweichung): bleibt
        val ok = Kapitalverwendung.anzeige(e, false) { 98_800e6 }!!
        assertNotNull(ok.jahre.last().fcfNachVerguetung)
        assertNotNull(ok.faelligkeit!!.deckung)
        // Seite nennt 80.000 (23 %): Zeilen mit Free Cashflow entfallen, Aktienzahl und Verguetung bleiben
        val weg = Kapitalverwendung.anzeige(e, false) { 80_000e6 }!!
        assertNull(weg.jahre.last().fcfNachVerguetung)
        assertNull(weg.faelligkeit!!.deckung)
        assertNotNull(weg.jahre.last().verguetungAnteil)
        // genau fuenf Prozent gilt noch
        assertTrue(Kapitalverwendung.fcfPasst(105.0, 100.0))
        assertFalse(Kapitalverwendung.fcfPasst(105.1, 100.0))
        assertTrue(Kapitalverwendung.fcfPasst(1.0, null))
    }

    @Test fun banken() {
        val e = Kapitalverwendung.anzeige(Kapitalverwendung.rechnen(apple())!!, true) { null }!!
        assertNull(e.jahre.last().fcf)
        assertNull(e.faelligkeit!!.deckung)
        assertNull(e.faelligkeit!!.kasse)
        assertNotNull(e.jahre.last().aktienPct)
    }

    // ---- Texte

    @Test fun textePassenZusammen() {
        assertEquals(Kapital083Texte.schluessel(true), Kapital083Texte.schluessel(false))
        for (de in listOf(true, false)) Kapital083Texte.schluessel(de).forEach { k ->
            val t = Kapital083Texte.text(de, k, "a", "b", "c")
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains("{0}") || t.contains("{1}") || t.contains("{2}"))
        }
        val s = Kapitalverwendung.Satz(5, -8.0, 5, 12e9)
        assertEquals("Aktienzahl in 5 Jahren −8 %, Rückkäufe 12 Mrd. $ je Jahr", Kapital083Texte.satz(true, s, { "−8 %" }, { "12 Mrd. $" }))
        assertEquals("Share count −8% over 5 years, buybacks 12 bn $ a year", Kapital083Texte.satz(false, s, { "−8%" }, { "12 bn $" }))
        assertNull(Kapital083Texte.satz(true, Kapitalverwendung.Satz(0, null, 0, null), { "" }, { "" }))
    }

    // ---- Bericht, Kapitel Bilanz

    private fun daten(k: Kapitalverwendung.Ergebnis?, jahre: List<Qualitaet.Jahr> = emptyList(), w: String = "USD") = ExportDaten(
        symbol = "TST", name = "Test", stand = "23.11.2026 00:00 (UTC)", sektor = "Technologie", branche = "Hardware", land = "USA", waehrung = w,
        jahre = jahre, kapital = k,
    )

    private fun texte(d: ExportDaten, de: Boolean): List<String> =
        ExportBericht.bericht(d, de).flatMap { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    @Test fun berichtMitKapitalHatZeilen() {
        val k = Kapitalverwendung.rechnen(apple())!!
        for (de in listOf(true, false)) {
            val t = texte(daten(k), de)
            assertTrue("Titel $de", t.any { it == Kapital083Texte.text(de, "p.titel") })
            assertTrue("Satz $de", t.any { it.contains(if (de) "Aktienzahl in 2 Jahren" else "Share count") })
            assertTrue("Verguetung $de", t.any { it == Kapital083Texte.text(de, "p.verg") })
            assertTrue("Faelligkeit $de", t.any { it == Kapital083Texte.text(de, "p.faellig") })
            assertTrue("Deckung $de", t.any { it == Kapital083Texte.text(de, "p.faellig.deckung") })
            assertTrue("Quelle $de", t.any { it.startsWith(Kapital083Texte.text(de, "p.quelle", "").take(12)) })
        }
    }

    @Test fun berichtOhneKapitalHatKeineZeilen() {
        val t = texte(daten(null, listOf(Qualitaet.Jahr(ende = "2025-09-27", umsatz = 1e9, nettogewinn = 1e8))), true)
        assertFalse(t.any { it == Kapital083Texte.text(true, "p.titel") || it == Kapital083Texte.text(true, "p.faellig") })
    }

    @Test fun berichtOhneDollarOhneKapital() {
        val d = daten(Kapitalverwendung.rechnen(apple())!!, w = "EUR")
        assertFalse(texte(d, true).any { it == Kapital083Texte.text(true, "p.titel") })
    }
}
