package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.engine.Historie078.Fakt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86: Fassung der XBRL-Werte (zuerst oder zuletzt berichtet), Wechsel des Umsatzbegriffs 2018, Quelle je Wert, IFRS (ifrs-full) und
// der Verlauf des Bewertungsbands auf Wochenraster. Alle Zahlen und Firmen sind erfunden.
class Fassung086XbrlQuelleTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()
    private fun ms(s: String) = tag(s) * 86_400_000L

    // ------------------------------------------------------------ Hilfen fuer companyfacts und companyconcept

    private fun eintrag(start: String?, end: String, v: Double, filed: String, form: String, accn: String, fp: String = "FY") =
        "{" + (if (start != null) "\"start\":\"$start\"," else "") + "\"end\":\"$end\",\"val\":$v,\"accn\":\"$accn\",\"fy\":2020,\"fp\":\"$fp\",\"form\":\"$form\",\"filed\":\"$filed\"}"

    private fun konzept(einheit: String, vararg e: String) = "\"units\":{\"$einheit\":[${e.joinToString(",")}]}"

    private fun concept(einheit: String, vararg e: String) = "{" + konzept(einheit, *e) + "}"

    private fun fakten(namensraum: String, begriffe: Map<String, String>, name: String = "Testfirma AG") =
        "{\"entityName\":\"$name\",\"facts\":{\"$namensraum\":{" + begriffe.entries.joinToString(",") { "\"${it.key}\":{${it.value}}" } + "}}}"

    // ------------------------------------------------------------ Fassung: zuerst gegen zuletzt

    @Test fun jeNimmtZuerstOderZuletztBerichtet() {
        data class E(val k: String, val v: Double, val t: Long)
        val l = listOf(E("a", 100.0, 10), E("a", 105.0, 30), E("b", 7.0, 5))
        val zuerst = XbrlFassung.je(l, XbrlFassung.Regel.ZUERST, { it.k }) { it.t }
        val zuletzt = XbrlFassung.je(l, XbrlFassung.Regel.ZULETZT, { it.k }) { it.t }
        assertEquals(100.0, zuerst.getValue("a").v, 0.0)
        assertEquals(105.0, zuletzt.getValue("a").v, 0.0)
        assertEquals(7.0, zuerst.getValue("b").v, 0.0)
        // Gleicher Einreichungstag: ZUERST behaelt den ersten, ZULETZT nimmt den spaeteren der Liste
        val gleich = listOf(E("a", 1.0, 10), E("a", 2.0, 10))
        assertEquals(1.0, XbrlFassung.je(gleich, XbrlFassung.Regel.ZUERST, { it.k }) { it.t }.getValue("a").v, 0.0)
        assertEquals(2.0, XbrlFassung.je(gleich, XbrlFassung.Regel.ZULETZT, { it.k }) { it.t }.getValue("a").v, 0.0)
    }

    @Test fun fuellenLaesstDenErstenVorrangUndFuelltLuecken() {
        val neu = mapOf(2018 to "n18", 2019 to "n19")
        val alt = mapOf(2016 to "a16", 2017 to "a17", 2018 to "a18")
        val m = XbrlFassung.fuellen(neu, alt)
        assertEquals(listOf(2018, 2019, 2016, 2017), m.keys.toList())
        assertEquals("n18", m[2018])
        assertEquals("a16", m[2016])
    }

    @Test fun rueckblickNimmtDenErstenBerichtswertDerVerlaufDenLetzten() {
        // Dasselbe Geschaeftsjahr 2019: im 10-K 2019 mit 100, im 10-K 2020 als Vergleichswert korrigiert auf 105
        val liste = arrayOf(
            eintrag("2019-01-01", "2019-12-31", 100.0, "2020-02-10", "10-K", "A1"),
            eintrag("2020-01-01", "2020-12-31", 120.0, "2021-02-10", "10-K", "A2"),
            eintrag("2019-01-01", "2019-12-31", 105.0, "2021-02-10", "10-K", "A2"),
        )
        val text = fakten("us-gaap", mapOf("Revenues" to konzept("USD", *liste)))
        val (name, abschluesse) = FinderRueckblick.ausFakten(text)!!
        assertEquals("Testfirma AG", name)
        val a2019 = abschluesse.first { it.ende == "2019-12-31" }
        assertEquals(100.0, a2019.felder.getValue(FinderRueckblick.Feld.UMSATZ).wert, 0.0)
        assertEquals(tag("2020-02-10"), a2019.felder.getValue(FinderRueckblick.Feld.UMSATZ).bekannt)
        // Der Bewertungsverlauf liest dieselbe Meldung mit dem zuletzt berichteten Wert
        val f = Historie078.faktenLesen(concept("USD", *liste), "USD")
        assertEquals(105.0, f.first { it.ende == tag("2019-12-31") }.wert, 0.0)
        assertEquals("A2", f.first { it.ende == tag("2019-12-31") }.accn)
        assertEquals("10-K", f.first { it.ende == tag("2019-12-31") }.form)
        assertEquals(XbrlFassung.Regel.ZUERST, FinderRueckblick.FASSUNG)
        assertEquals(XbrlFassung.Regel.ZULETZT, Historie078.FASSUNG)
    }

    // ------------------------------------------------------------ Wechsel des Umsatzbegriffs 2018

    private fun jahr(v: Double, j: Int, filed: String, accn: String) = Fakt(tag("$j-01-01"), tag("$j-12-31"), v, tag(filed), "10-K", "FY", accn)
    private fun ytd(v: Double, j: Int, bis: String, filed: String, accn: String) = Fakt(tag("$j-01-01"), tag("$j-$bis"), v, tag(filed), "10-Q", "Q", accn)

    private val alterBegriff = listOf(
        jahr(900.0, 2016, "2017-02-20", "B16"), jahr(1000.0, 2017, "2018-02-20", "B17"),
        ytd(230.0, 2017, "03-31", "2017-05-01", "Q117"), ytd(480.0, 2017, "06-30", "2017-08-01", "Q217"), ytd(740.0, 2017, "09-30", "2017-11-01", "Q317"),
    )

    // Neuer Begriff ab 2018: das Vorjahr 2017 steht nur als Jahreswert da (1020, im 10-K 2018 angepasst), die Quartale 2017 fehlen
    private val neuerBegriff = listOf(
        jahr(1020.0, 2017, "2019-02-20", "N17"), jahr(1200.0, 2018, "2019-02-20", "N18"),
        ytd(290.0, 2018, "03-31", "2018-05-01", "Q118"), ytd(600.0, 2018, "06-30", "2018-08-01", "Q218"), ytd(920.0, 2018, "09-30", "2018-11-01", "Q318"),
    )

    @Test fun umsatzReiheLaeuftUeberDenBegriffswechselOhneLuecke() {
        // Alter Weg: TTM je Begriff, danach gemischt. An den drei Quartalsenden 2018 fehlt das Vorjahresquartal im neuen Begriff.
        val altWeg = Historie078.zusammen(Historie078.ttm(neuerBegriff), Historie078.ttm(alterBegriff)).map { it.tag }
        assertFalse(tag("2018-03-31") in altWeg)
        assertFalse(tag("2018-09-30") in altWeg)
        // Neuer Weg: erst die Fakten beider Begriffe zusammen (neuer Begriff hat Vorrang), dann die TTM
        val ttm = Historie078.ttm(Historie078.faktenZusammen(neuerBegriff, alterBegriff))
        val je = ttm.associate { it.tag to it.wert }
        // Ein Punkt je Periodenende, keine Doppelzaehlung
        assertEquals(ttm.size, ttm.map { it.tag }.distinct().size)
        // Jahr 2017 steht in beiden Begriffen: der neue (1020) gilt, nicht die Summe
        assertEquals(1020.0, je.getValue(tag("2017-12-31")), 1e-9)
        // 2018 bis 31.3.: Jahr 2017 plus Quartal 2018 minus Quartal 2017 (alter Begriff)
        assertEquals(1020.0 + 290.0 - 230.0, je.getValue(tag("2018-03-31")), 1e-9)
        assertEquals(1020.0 + 600.0 - 480.0, je.getValue(tag("2018-06-30")), 1e-9)
        assertEquals(1020.0 + 920.0 - 740.0, je.getValue(tag("2018-09-30")), 1e-9)
        assertEquals(1200.0, je.getValue(tag("2018-12-31")), 1e-9)
        // Lueckenlos: alle fuenf Periodenenden von Ende 2017 bis Ende 2018
        for (e in listOf("2017-12-31", "2018-03-31", "2018-06-30", "2018-09-30", "2018-12-31")) assertTrue(e, tag(e) in je)
    }

    @Test fun kapitalverwendungFuelltUmsatzLueckenAusDemAltenBegriff() {
        fun p(beginn: String, ende: String, w: Double, konto: String, eingang: String) = Kapitalverwendung.Punkt(beginn, ende, w, "10-K", eingang, konto)
        val m = HashMap<String, List<Kapitalverwendung.Punkt>>()
        m["SalesRevenueNet"] = listOf(
            p("2016-01-01", "2016-12-31", 1000.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 1100.0, "S17", "2018-02-01"),
        )
        m["Revenues"] = listOf(p("2018-01-01", "2018-12-31", 1300.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 1400.0, "R19", "2020-02-01"))
        m["ShareBasedCompensation"] = listOf(
            p("2016-01-01", "2016-12-31", 50.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 55.0, "S17", "2018-02-01"),
            p("2018-01-01", "2018-12-31", 65.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 70.0, "R19", "2020-02-01"),
        )
        m[Kapitalverwendung.BETRIEB] = listOf(
            p("2016-01-01", "2016-12-31", 200.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 210.0, "S17", "2018-02-01"),
            p("2018-01-01", "2018-12-31", 220.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 230.0, "R19", "2020-02-01"),
        )
        val e = Kapitalverwendung.rechnen(m)!!
        val j2016 = e.jahre.first { it.ende == "2016-12-31" }
        // 50 / 1000 = 5 %: der alte Begriff liefert das Jahr, das der neue nicht hat
        assertEquals(5.0, j2016.verguetungAnteil!!, 1e-9)
        assertEquals(5.0, e.jahre.first { it.ende == "2019-12-31" }.verguetungAnteil!!, 1e-9)
        assertEquals("S16", j2016.quellen.getValue("umsatz").accn)
    }

    // ------------------------------------------------------------ Quelle je Wert

    @Test fun quelleNenntPeriodeUndBautDenLink() {
        fun q(start: String?, ende: String) = FaktQuelle("10-Q", start?.let { tag(it) }, tag(ende), tag("2026-10-31"), "0000320193-26-000123")
        assertEquals(FaktQuelle.Periode.QUARTAL, q("2026-07-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.HALBJAHR, q("2026-01-01", "2026-06-30").periode)
        assertEquals(FaktQuelle.Periode.NEUN_MONATE, q("2026-01-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.JAHR, q("2025-10-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.STICHTAG, q(null, "2026-09-30").periode)
        assertEquals("https://www.sec.gov/Archives/edgar/data/320193/000032019326000123/0000320193-26-000123-index.htm", q(null, "2026-09-30").adresse("0000320193"))
        assertNull(q(null, "2026-09-30").adresse(""))
        assertNull(FaktQuelle("10-K", null, 1L, 1L, "").adresse("1"))
    }

    // ------------------------------------------------------------ Rechnungslegung

    @Test fun rechnungslegungNachNamensraumNichtNachFormular() {
        val us = fakten("us-gaap", mapOf("Assets" to konzept("USD", eintrag(null, "2025-12-31", 5.0, "2026-02-01", "20-F", "X1"))))
        // Ein 20-F-Bericht kann nach US-GAAP gehen: der Namensraum entscheidet
        assertEquals(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.ausFakten(us))
        val ifrs = fakten("ifrs-full", mapOf("Assets" to konzept("EUR", eintrag(null, "2025-12-31", 5.0, "2026-02-01", "20-F", "X1"))))
        assertEquals(Rechnungslegung.Standard.IFRS, Rechnungslegung.ausFakten(ifrs))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.ausFakten("{\"facts\":{\"dei\":{}}}"))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.ausFakten("kein json"))
        assertEquals(Rechnungslegung.Standard.IFRS, Rechnungslegung.ausProben(false, true))
        assertEquals(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.ausProben(true, false))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.ausProben(false, false))
        assertTrue(Rechnungslegung.gemischt(listOf(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.Standard.IFRS, Rechnungslegung.Standard.UNBEKANNT)))
        assertFalse(Rechnungslegung.gemischt(listOf(Rechnungslegung.Standard.IFRS, Rechnungslegung.Standard.UNBEKANNT)))
    }

    // ------------------------------------------------------------ ifrs-full in den drei Lesern

    private fun ifrsFakten(waehrung: String): String {
        fun fy(j: Int, v: Double, filed: String, accn: String) = eintrag("$j-01-01", "$j-12-31", v, filed, "20-F", accn)
        return fakten(
            "ifrs-full",
            mapOf(
                "Revenue" to konzept(waehrung, fy(2023, 25_000.0, "2024-02-20", "I23"), fy(2024, 28_000.0, "2025-02-20", "I24")),
                "ProfitLoss" to konzept(waehrung, fy(2023, 6_000.0, "2024-02-20", "I23"), fy(2024, 7_000.0, "2025-02-20", "I24")),
                "CashFlowsFromUsedInOperatingActivities" to konzept(waehrung, fy(2023, 8_000.0, "2024-02-20", "I23"), fy(2024, 9_000.0, "2025-02-20", "I24")),
                "PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities" to konzept(waehrung, fy(2023, 2_000.0, "2024-02-20", "I23"), fy(2024, 2_500.0, "2025-02-20", "I24")),
                "PaymentsToAcquireOrRedeemEntitysShares" to konzept(waehrung, fy(2023, 1_000.0, "2024-02-20", "I23"), fy(2024, 1_200.0, "2025-02-20", "I24")),
                "AdjustmentsForSharebasedPayments" to konzept(waehrung, fy(2023, 300.0, "2024-02-20", "I23"), fy(2024, 350.0, "2025-02-20", "I24")),
                "AdjustedWeightedAverageShares" to konzept("shares", fy(2023, 400e6, "2025-02-20", "I24"), fy(2024, 396e6, "2025-02-20", "I24")),
                "DilutedEarningsLossPerShare" to konzept("$waehrung/shares", fy(2023, 15.0, "2024-02-20", "I23"), fy(2024, 17.7, "2025-02-20", "I24")),
            ),
        )
    }

    @Test fun kapitalverwendungLiestIfrsInDerBerichtswaehrung() {
        val g = Kapitalverwendung.lesenMitStandard(ifrsFakten("EUR"))!!
        assertEquals(Rechnungslegung.Standard.IFRS, g.standard)
        assertEquals("EUR", g.waehrung)
        val e = Kapitalverwendung.rechnen(g, "0000937966")!!
        assertEquals("EUR", e.waehrung)
        assertEquals("0000937966", e.cik)
        val j = e.jahre.last()
        assertEquals("2024-12-31", j.ende)
        // 9000 minus 2500
        assertEquals(6_500.0, j.fcf!!, 1e-9)
        // 396 / 400 - 1 = -1 %
        assertEquals(-1.0, j.aktienPct!!, 1e-6)
        assertEquals(1_200.0, j.rueckkauf!!, 1e-9)
        assertEquals(350.0 / 28_000.0 * 100.0, j.verguetungAnteil!!, 1e-9)
        // Formular 20-F und Einreichung stehen an den Zahlen
        val q = j.quellen.getValue("betrieb")
        assertEquals("20-F", q.form)
        assertEquals("I24", q.accn)
        assertEquals(FaktQuelle.Periode.JAHR, q.periode)
        assertTrue(q.adresse(e.cik)!!.endsWith("/I24/I24-index.htm"))
        // Rueckzahlungen nach Jahren gibt es in IFRS nicht
        assertNull(e.faelligkeit)
    }

    @Test fun kapitalverwendungUsGaapBleibtInDollarUndAusUs10K() {
        val text = fakten(
            "us-gaap",
            mapOf(
                "NetCashProvidedByUsedInOperatingActivities" to konzept(
                    "USD", eintrag("2023-01-01", "2023-12-31", 100.0, "2024-02-01", "10-K", "U23"), eintrag("2024-01-01", "2024-12-31", 120.0, "2025-02-01", "10-K", "U24"),
                ),
                "PaymentsToAcquirePropertyPlantAndEquipment" to konzept(
                    "USD", eintrag("2023-01-01", "2023-12-31", 10.0, "2024-02-01", "10-K", "U23"), eintrag("2024-01-01", "2024-12-31", 12.0, "2025-02-01", "10-K", "U24"),
                ),
            ),
        )
        val g = Kapitalverwendung.lesenMitStandard(text)!!
        assertEquals(Rechnungslegung.Standard.US_GAAP, g.standard)
        assertEquals("USD", g.waehrung)
        assertEquals(108.0, Kapitalverwendung.rechnen(g)!!.jahre.last().fcf!!, 1e-9)
        // Nur Jahresberichte: ein 10-Q-Wert zaehlt nicht
        val nurQuartal = fakten("us-gaap", mapOf("NetCashProvidedByUsedInOperatingActivities" to konzept("USD", eintrag("2024-01-01", "2024-03-31", 5.0, "2024-05-01", "10-Q", "Q1"))))
        assertNull(Kapitalverwendung.lesenMitStandard(nurQuartal))
    }

    @Test fun rueckblickLiestIfrsInDollarNichtInEuro() {
        val dollar = FinderRueckblick.ausFakten(ifrsFakten("USD"))!!.second
        assertEquals(setOf("2023-12-31", "2024-12-31"), dollar.map { it.ende }.toSet())
        val a = dollar.first { it.ende == "2024-12-31" }
        assertEquals(28_000.0, a.felder.getValue(FinderRueckblick.Feld.UMSATZ).wert, 0.0)
        assertEquals(7_000.0, a.felder.getValue(FinderRueckblick.Feld.NETTOGEWINN).wert, 0.0)
        assertEquals(9_000.0, a.felder.getValue(FinderRueckblick.Feld.CASHFLOW).wert, 0.0)
        assertEquals(17.7, a.felder.getValue(FinderRueckblick.Feld.EPS).wert, 1e-9)
        // Euro-Zahlen gegen Dollar-Kurse ergaeben falsche Verhaeltnisse: sie bleiben draussen
        assertTrue(FinderRueckblick.ausFakten(ifrsFakten("EUR"))!!.second.isEmpty())
    }

    @Test fun bewertungsReiheLiestIfrsUndMeldetStandardUndQuelle() {
        val aufrufe = ArrayList<String>()
        fun fy(j: Int, v: Double, filed: String) = Fakt(tag("$j-01-01"), tag("$j-12-31"), v, tag(filed), "20-F", "FY", "ACC$j")
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            aufrufe += "$ns/$begriff"
            if (ns != "ifrs-full") emptyList()
            else when (begriff) {
                "DilutedEarningsLossPerShare" -> listOf(fy(2022, 4.0, "2023-02-15"), fy(2023, 5.0, "2024-02-15"))
                "Revenue" -> listOf(fy(2022, 900.0, "2023-02-15"), fy(2023, 1000.0, "2024-02-15"))
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.secAufbauen(lesen, emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.IFRS, e.standard)
        // Erst US-GAAP gefragt, dann IFRS
        assertTrue(aufrufe.indexOf("us-gaap/EarningsPerShareDiluted") in 0 until aufrufe.indexOf("ifrs-full/DilutedEarningsLossPerShare"))
        assertEquals(2, e.basen.size)
        assertEquals(5.0, e.basen.last().eps!!, 0.0)
        assertEquals(1000.0, e.basen.last().umsatz!!, 0.0)
        assertEquals(tag("2024-02-15"), e.basen.last().bekannt)
        assertEquals("20-F", e.quellen.getValue("eps").form)
        assertEquals("ACC2023", e.quellen.getValue("eps").accn)
        // Keine Daten in beiden Namensraeumen: null
        assertNull(runBlocking { Historie078.secAufbauen({ _, _, _ -> emptyList() }, emptyList()) })
    }

    @Test fun bewertungsReiheNimmtUsGaapVorIfrs() {
        fun fy(j: Int, v: Double) = Fakt(tag("$j-01-01"), tag("$j-12-31"), v, tag("${j + 1}-02-10"), "10-K", "FY", "G$j")
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns == "us-gaap" && begriff == "EarningsPerShareDiluted") listOf(fy(2023, 3.0)) else emptyList()
        }
        val e = runBlocking { Historie078.secAufbauen(lesen, emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.US_GAAP, e.standard)
        assertNotNull(e.quellen["eps"])
    }

    // ------------------------------------------------------------ Wochenraster, rollierend, Ausreisser

    // Zehn Quartale 31.3.2021 bis 30.6.2023, Gewinn je Aktie 5, am 31.3.2022 nur 1,6 (Sonderabschreibung); bekannt 30 Tage nach dem Ende
    private val enden = listOf("2021-03-31", "2021-06-30", "2021-09-30", "2021-12-31", "2022-03-31", "2022-06-30", "2022-09-30", "2022-12-31", "2023-03-31", "2023-06-30")
    private val basen = enden.map { e -> Basis(tag(e), if (e == "2022-03-31") 1.6 else 5.0, null, null, null, null, null, null, tag(e) + 30) }
    private val ausreisserTag = tag("2022-03-31")

    private fun kurse(): List<Candle> {
        var t = tag("2021-01-01")
        val bis = tag("2023-12-31")
        val aus = ArrayList<Candle>()
        while (t <= bis) { aus += Candle(t * 86_400_000L, 100.0, 100.0, 100.0, 100.0); t++ }
        return aus
    }

    @Test fun rasterGiltErstAbDemTagDerVeroeffentlichung() {
        val k = kurse()
        assertEquals(tag("2021-03-31"), Historie078.basisZum(basen, tag("2021-05-01"))!!.tag)
        // Am 30.4.2021 ist die Basis vom 31.3. noch nicht bekannt (bekannt ab 30.4.), davor gilt keine
        assertNull(Historie078.basisZum(basen, tag("2021-04-29")))
        assertEquals(tag("2021-03-31"), Historie078.basisZum(basen, tag("2021-04-30"))!!.tag)
        assertEquals(tag("2021-03-31"), Historie078.basisZum(basen, tag("2021-07-29"))!!.tag)
        assertEquals(tag("2021-06-30"), Historie078.basisZum(basen, tag("2021-07-30"))!!.tag)
        val r = Historie078.raster(Art.KGV, basen, k, 1.0)
        assertTrue(r.size > 100)
        // Wochenabstand
        assertTrue(r.zipWithNext().all { (a, b) -> b.tag - a.tag == 7L })
        // Ohne Vorausschau: kein Punkt vor dem ersten Einreichungstag
        assertTrue(r.first().tag >= tag("2021-04-30"))
        // Gewinn 5 bei Kurs 100: KGV 20, in den Wochen der Sonderabschreibung 62,5
        assertEquals(20.0, r.first().wert, 1e-9)
        assertEquals(62.5, r.filter { it.stichtag == ausreisserTag }.map { it.wert }.distinct().single(), 1e-9)
        // Der letzte Punkt ist der letzte Handelstag
        assertEquals(tag("2023-12-31"), r.last().tag)
    }

    @Test fun rasterLetzterPunktNimmtDieNeuesteBasisAuchVorDemMeldeverzug() {
        val k = kurse()
        // Neueste Basis vom 15.12.2023 ohne Einreichungstag: der Meldeverzug laesse sie erst 2024 gelten, der letzte Punkt nimmt sie trotzdem
        val neu = basen + Basis(tag("2023-12-15"), 10.0, null, null, null, null, null, null)
        val r = Historie078.raster(Art.KGV, neu, k, 1.0)
        assertEquals(tag("2023-12-15"), r.last().stichtag)
        assertEquals(10.0, r.last().wert, 1e-9)
        // Eine Woche davor gilt noch die Basis vom 30.6.2023
        assertEquals(tag("2023-06-30"), r[r.size - 2].stichtag)
    }

    @Test fun ausgeschlosseneStichtageBleibenOhnePunkt() {
        val k = kurse()
        val voll = Historie078.raster(Art.KGV, basen, k, 1.0)
        val ohne = Historie078.raster(Art.KGV, basen, k, 1.0, setOf(ausreisserTag))
        assertTrue(voll.any { it.stichtag == ausreisserTag })
        assertTrue(ohne.none { it.stichtag == ausreisserTag })
        assertEquals(voll.count { it.stichtag != ausreisserTag }, ohne.size)
    }

    @Test fun ausreisserWerdenGefundenUndSpanneRechnetOhneSie() {
        val k = kurse()
        val reihe = Historie078.reihe(Art.KGV, basen, k, 1.0)
        val a = Historie078.ausreisser(reihe)
        assertEquals(listOf(ausreisserTag), a.map { it.tag })
        // Zu wenige Stichtage: keine Aussage
        assertTrue(Historie078.ausreisser(reihe.take(5)).isEmpty())
        val mit = Historie078.verlauf(Art.KGV, basen, k, 1.0, 100.0, 20.0)!!
        val ohne = Historie078.verlauf(Art.KGV, basen, k, 1.0, 100.0, 20.0, setOf(ausreisserTag))!!
        assertEquals(62.5, mit.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.median, 1e-9)
        assertEquals(mit.spanne!!.n - 1, ohne.spanne!!.n)
        assertEquals(listOf(ausreisserTag), ohne.ausgeblendet)
        assertTrue(mit.ausgeblendet.isEmpty())
        // Auffaellige Stichtage bleiben auch ausgeblendet in der Liste (zum Wiedereinblenden)
        assertEquals(listOf(ausreisserTag), ohne.auffaellig.map { it.tag })
    }

    @Test fun rollierendGlaettetDieWochenreihe() {
        val k = kurse()
        val r = Historie078.raster(Art.KGV, basen, k, 1.0)
        val roll = Historie078.rollend(r)
        assertTrue(roll.size <= r.size && roll.size >= r.size - Historie078.ROLLEND_PUNKTE)
        assertTrue(roll.maxOf { it.wert } < r.maxOf { it.wert })
        // Konstante Reihe bleibt konstant
        val flach = (0 until 40).map { Historie078.RasterPunkt(it * 7L, 20.0, 1L) }
        assertTrue(Historie078.rollend(flach).all { kotlin.math.abs(it.wert - 20.0) < 1e-9 })
        // Mittel der letzten 26: ein Sprung am Ende wirkt zu 1/26
        val sprung = flach + Historie078.RasterPunkt(40 * 7L, 46.0, 1L)
        assertEquals(20.0 + 26.0 / 26.0, Historie078.rollend(sprung).last().wert, 1e-9)
    }

    @Test fun blendetManDenJuengstenStichtagAusRechnetHeuteMitDemDavor() {
        val k = kurse()
        val juengst = basen.last().tag
        val v = Historie078.verlauf(Art.KGV, basen, k, 1.0, 100.0, 20.0, setOf(juengst))!!
        // Der Stichtag davor hat Gewinn 5 (KGV 20), heute bleibt 20 und stammt aus ihm
        assertEquals(20.0, v.spanne!!.heute, 1e-9)
        val b = basen.dropLast(1) + Basis(juengst, 2.0, null, null, null, null, null, null, juengst + 30)
        val alle = Historie078.verlauf(Art.KGV, b, k, 1.0, 100.0, 50.0)!!
        val ohne = Historie078.verlauf(Art.KGV, b, k, 1.0, 100.0, 50.0, setOf(juengst))!!
        assertEquals(50.0, alle.spanne!!.heute, 1e-9)
        assertEquals(20.0, ohne.spanne!!.heute, 1e-9)
    }
}
