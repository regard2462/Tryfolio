package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// B28 Teil 1: Rechenfaelle zu den behobenen Befunden der Rechenmodell-Pruefung 0.84
class Fassung084B28aTest {

    // ------------------------------------------------------------ Nr. 3 PDF-Import Fremdwaehrung

    private fun dkb(kurszeile: String, extra: String = "") = BrokerPdfImport.parseText(
        listOf(
            "Deutsche Kreditbank AG",
            "Wertpapierabrechnung Kauf",
            "Ausfuehrungstag: 07.05.2026",
            "Wertpapierbezeichnung: Microsoft Corp.",
            "ISIN: US5949181045",
            "Stueck: 10",
            kurszeile,
            extra,
        ).joinToString("\n"),
    )

    @Test
    fun pdfFremdwaehrungWirdInEuroGerechnet() {
        val a = dkb("Ausfuehrungskurs: USD 200,00")!!
        assertEquals("USD", a.waehrung)
        val z = BrokerPdfImport.zuZeile(a, mapOf("USD" to 1.10))
        // 200 USD bei 1,10 USD je Euro = 181,82 EUR, 10 Stueck = 1818,18 EUR
        assertEquals(200.0 / 1.10, z.preis!!, 1e-9)
        assertEquals(-2000.0 / 1.10, z.betrag, 1e-9)
        assertFalse(BrokerPdfImport.fehlenderKurs(a, mapOf("USD" to 1.10)))
    }

    @Test
    fun pdfFremdwaehrungOhneKursMeldetFehlenden() {
        val a = dkb("Ausfuehrungskurs: USD 200,00")!!
        assertTrue(BrokerPdfImport.fehlenderKurs(a, emptyMap()))
        // ohne Kurs bleibt der Betrag unveraendert (wie bei den Dateiimporten) und wird gemeldet
        assertEquals(-2000.0, BrokerPdfImport.zuZeile(a, emptyMap()).betrag, 1e-9)
    }

    @Test
    fun pdfEuroAbrechnungBleibtUnveraendert() {
        val a = dkb("Ausfuehrungskurs: 200,00 EUR")!!
        val z = BrokerPdfImport.zuZeile(a, mapOf("USD" to 1.10))
        assertEquals(200.0, z.preis!!, 1e-9)
        assertEquals(-2000.0, z.betrag, 1e-9)
    }

    @Test
    fun pdfGebuehrInFremdwaehrungWirdUmgerechnet() {
        val a = dkb("Ausfuehrungskurs: USD 200,00", "Entgelt: USD 11,00\nFremdkostenzuschlag: 1,00 EUR")!!
        assertEquals(1.0, a.gebuehr, 1e-9)
        assertEquals(11.0, a.gebuehrFremd["USD"]!!, 1e-9)
        val z = BrokerPdfImport.zuZeile(a, mapOf("USD" to 1.10))
        assertEquals(-(1.0 + 11.0 / 1.10), z.gebuehr, 1e-9)
    }

    @Test
    fun pdfKursMusterTrifftNichtDevisenkurs() {
        // Devisenkurs steht vor dem Ausfuehrungskurs und darf nicht als Kurs gelesen werden
        val a = dkb("Devisenkurs: 1,1000\nAusfuehrungskurs: USD 200,00")!!
        assertEquals(200.0, a.kurs, 1e-9)
        assertEquals("USD", a.waehrung)
    }

    // ------------------------------------------------------------ Nr. 4 parseZahl Tausenderpunkt

    @Test
    fun parseZahlTausenderpunktOhneKomma() {
        assertEquals(1000.0, BrokerPdfImport.parseZahl("1.000")!!, 1e-9)
        assertEquals(10000.0, BrokerPdfImport.parseZahl("10.000")!!, 1e-9)
        assertEquals(1234567.0, BrokerPdfImport.parseZahl("1.234.567")!!, 1e-9)
        assertEquals(1000.5, BrokerPdfImport.parseZahl("1.000,5")!!, 1e-9)
        assertEquals(0.5, BrokerPdfImport.parseZahl("0.5")!!, 1e-9)
        assertEquals(12.25, BrokerPdfImport.parseZahl("12.25")!!, 1e-9)
        assertEquals(12.5, BrokerPdfImport.parseZahl("12,5")!!, 1e-9)
    }

    @Test
    fun pdfStueckMitTausenderpunkt() {
        val a = BrokerPdfImport.parseText(
            listOf(
                "ING-DiBa AG",
                "Wertpapierabrechnung Kauf",
                "Schlusstag: 19.01.2026",
                "Wertpapierbezeichnung: Anleihe",
                "ISIN: DE0007164600",
                "Nominale: 10.000",
                "Kurs: 10,00 EUR",
            ).joinToString("\n"),
        )!!
        assertEquals(10000.0, a.stueck, 1e-9)
        val b = BrokerPdfImport.parseText(
            listOf(
                "Trade Republic Bank GmbH",
                "Wertpapierabrechnung Kauf",
                "Datum: 14.03.2026",
                "ISIN: US0378331005",
                "1.000 Stueck",
                "Kurs: 10,00 EUR",
            ).joinToString("\n"),
        )!!
        assertEquals(1000.0, b.stueck, 1e-9)
    }

    // ------------------------------------------------------------ Nr. 2 Kostenbasis bei Orders

    private val t0 = 1_700_000_000_000L
    private val jetzt = t0 + 5L * 86_400_000L

    // Posten 10 zu 50 und 10 zu 120
    private fun kontoMitPosten(limit: Double): Account {
        val lots = listOf(Lot(qty = 10.0, price = 50.0, ts = t0), Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L))
        val pos = Position(key = "TEST", symbol = "TEST", name = "Test", qty = 20.0, avgPrice = 85.0, openedAt = t0, lots = lots)
        val o = Order("o1", "TEST", "Test", "TEST", Side.SELL, OrderType.LIMIT, 10.0, limit, createdAt = t0 + 1000L)
        return Trading.placeOrder(Account(cash = 1000.0, positions = listOf(pos)), o)
    }

    @Test
    fun limitOrderNutztKostenbasisEinstellung() {
        val quotes = mapOf("TEST" to Quote("TEST", price = 110.0, updatedAt = jetzt))
        // Ohne Geld-Brief-Spanne, sonst laege der Geldkurs knapp unter dem Limit
        val ohneSpanne = Trading.Spread(0.0, 0.0)
        val fifo = Trading.runOrders(kontoMitPosten(110.0), quotes, jetzt, spread = ohneSpanne, respectHours = false)
        val hifo = Trading.runOrders(kontoMitPosten(110.0), quotes, jetzt, spread = ohneSpanne, respectHours = false, kostenbasis = KostenbasisMethode.HIFO)
        assertEquals(OrderStatus.FILLED, hifo.orders.single().status)
        // FIFO: 1100 - 500 = 600, HIFO: 1100 - 1200 = -100
        assertEquals(600.0, fifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        assertEquals(-100.0, hifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        // Der teuerste Posten ist weg, der billige bleibt
        assertEquals(50.0, hifo.positions.single().avgPrice, 1e-6)
    }

    @Test
    fun nachgeholteOrderNutztKostenbasisEinstellung() {
        val seit = t0 + 10_000L
        val reihe = mapOf("TEST" to Nachholen.Reihe(listOf(Candle(seit + 3_600_000L, 105.0, 112.0, 104.0, 108.0))))
        val a = kontoMitPosten(110.0).copy(letzterLauf = seit)
        val hifo = Nachholen.ausfuehren(a, seit, jetzt, reihe, respectHours = false, kostenbasis = KostenbasisMethode.HIFO)
        assertEquals(OrderStatus.FILLED, hifo.orders.single().status)
        val kurs = hifo.orders.single().executedPrice
        // HIFO bucht den Posten zu 120 ab, FIFO den zu 50
        assertEquals(10.0 * kurs - 1200.0, hifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        val fifo = Nachholen.ausfuehren(a, seit, jetzt, reihe, respectHours = false)
        assertEquals(10.0 * kurs - 500.0, fifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
    }

    @Test
    fun barausgleichNutztKostenbasisEinstellung() {
        val lots = listOf(Lot(qty = 10.0, price = 50.0, ts = t0), Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L))
        val pos = Position(key = "TEST", symbol = "TEST", name = "Test", qty = 20.0, avgPrice = 85.0, openedAt = t0, lots = lots)
        val a = Account(cash = -1000.0, positions = listOf(pos))
        val hifo = StillhalterDepot.ausgleichen(a, "TEST", 110.0, jetzt, 0.0, KostenbasisMethode.HIFO)
        val fifo = StillhalterDepot.ausgleichen(a, "TEST", 110.0, jetzt, 0.0)
        val vh = hifo.transactions.filter { it.type == TxType.SELL }
        val vf = fifo.transactions.filter { it.type == TxType.SELL }
        val rh = vh.first()
        val rf = vf.first()
        // Erste Runde gleiche Menge, HIFO bucht den teuersten Posten ab, also weniger Gewinn als FIFO
        assertEquals(rf.qty, rh.qty, 1e-9)
        assertTrue(rh.realized < rf.realized)
        assertEquals(rh.qty * 110.0 - rh.qty * 120.0, rh.realized, 1e-6)
    }

    // ------------------------------------------------------------ Nr. 1 Top 20: Rendite pro Jahr bis heute statt bis Datenende

    private fun top20Stichtag(t: String, kauf: String) = FinderTop20.Stichtag(
        t = t, kauf = kauf, ph = "C", soll = 500, gem = 450, bew = 440, ana = 95, dat = listOf(90, 80, 95, 100),
        k = listOf("AAA", "BBB"), p = listOf(700, 700), b = listOf(70, 80, 50, 65, 70, 80, 50, 65),
        ik = listOf(100.0, 50.0), ks = 1000.0, km = 100.0, qp = listOf(1100, 1250), qs = listOf(1050, 1200),
    )

    private fun top20Datei(st: List<FinderTop20.Stichtag>) = FinderTop20.Datei(
        FinderTop20.Kopf(
            stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18",
            gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
            vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"),
            vergleichEnde = mapOf("spx" to FinderTop20.Ende(1200.0, 600.0, "2026-11-23"), "msci" to FinderTop20.Ende(110.0, 110.0, "2026-11-23")),
            kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85),
            werte = mapOf("AAA" to FinderTop20.Ende(150.0, 120.0, "2026-11-23"), "BBB" to FinderTop20.Ende(50.0, 40.0, "2026-11-23")),
        ),
        st,
    )

    @Test
    fun top20EndeIstHeuteNurMitLiveKurs() {
        val d = top20Datei(emptyList())
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        val live = mapOf("^SP500TR" to 660.0)
        assertEquals("2026-11-23", FinderTop20Ansicht.wirksamesEnde(d, emptyMap(), bisTag + 100))
        assertEquals("2027-03-03", FinderTop20Ansicht.wirksamesEnde(d, live, bisTag + 100))
        // Heute nicht nach dem Datenende: das Datenende bleibt
        assertEquals("2026-11-23", FinderTop20Ansicht.wirksamesEnde(d, live, bisTag - 1))
        assertTrue(FinderTop20Ansicht.istLive(d, live))
    }

    @Test
    fun top20ProJahrRechnetBisHeuteStattBisDatenende() {
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        // Kauf genau 366 Tage vor dem Datenende, Abruf 183 Tage danach: 549 Tage Haltedauer bis heute
        val s = top20Stichtag("2025-10-31", java.time.LocalDate.ofEpochDay(bisTag - 366).toString())
        val ende = java.time.LocalDate.ofEpochDay(bisTag + 183).toString()
        val h = FinderTop20Ansicht.Heute(1.30, 1.10, 1.0)
        val jahre = 549 / 365.25
        val erwartet = (Math.pow(1.30, 1.0 / jahre) - 1.0) - (Math.pow(1.10, 1.0 / jahre) - 1.0)
        assertEquals(erwartet, FinderTop20Ansicht.differenzProJahr(s, h, ende)!!, 1e-9)
        // Bis zum Datenende gerechnet waere der Wert deutlich groesser (zu kurze Haltedauer)
        val alt = FinderTop20Ansicht.differenzProJahr(s, h, "2026-11-23")!!
        assertTrue(alt > erwartet + 0.01)
    }

    @Test
    fun top20StichtagUnterEinemJahrBisDatenendeZaehltBisHeute() {
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        // 300 Tage bis zum Datenende, 400 Tage bis heute: erst mit dem wirksamen Ende gibt es eine Rendite pro Jahr
        val s = top20Stichtag("2026-01-31", java.time.LocalDate.ofEpochDay(bisTag - 300).toString())
        val h = mapOf(s.t to FinderTop20Ansicht.Heute(1.30, 1.10, 1.0))
        assertEquals(0, FinderTop20Ansicht.kern(listOf(s), h, "2026-11-23").anzahlProJahr)
        val ende = java.time.LocalDate.ofEpochDay(bisTag + 100).toString()
        assertEquals(1, FinderTop20Ansicht.kern(listOf(s), h, ende).anzahlProJahr)
    }

    // ------------------------------------------------------------ Nr. 6 Bewertungsbaender: Split-Pruefung

    private fun bandJahr(ende: String, aktien: Double, umsatz: Double = 1_000.0, gewinn: Double = 150.0) = Qualitaet.Jahr(
        ende = ende, waehrung = "USD", nettogewinn = gewinn, bilanzsumme = 2_000.0, umsatz = umsatz, verbindlichkeiten = 1_200.0,
        aktien = aktien, ebit = 200.0, abschreibungen = 50.0, gesamtschulden = 400.0, kasse = 100.0,
    )

    private fun konstanteKurse(kurs: Double): List<Candle> {
        val l = ArrayList<Candle>()
        var d = LocalDate.of(2022, 1, 1)
        while (!d.isAfter(LocalDate.of(2026, 1, 1))) {
            l += Candle(d.toEpochDay() * 86_400_000L, kurs, kurs, kurs, kurs)
            d = d.plusDays(5)
        }
        return l
    }

    private fun wochenwerte(art: Historie078.Art, jahre: List<Qualitaet.Jahr>, aktienHeute: Double, splits: List<Splits.Split> = emptyList()): List<Double> =
        Historie078.raster(art, Historie078.basenAusJahren(jahre, splits, aktienHeute), konstanteKurse(20.0), 1.0).map { it.wert }

    @Test
    fun baenderBereinigenAktienzahlUndGewinnUmSplit() {
        // 4:1 Split am 1.6.2022. Der Abschluss 2021 nennt noch 100 Aktien (vor Split), der von 2022 400. Der Kurs ist auf den Split
        // umgerechnet (konstant 20). Echt: Kurs-Umsatz-Verhaeltnis 20 * 400 / 1000 = 8, KGV 20 / (150 / 400) = 53,3 im ganzen Zeitraum.
        val jahre = listOf(bandJahr("2021-12-31", 100.0), bandJahr("2022-12-31", 400.0))
        val split = listOf(Splits.Split(LocalDate.of(2022, 6, 1).toEpochDay() * 86_400_000L, 4.0, 1.0))
        val kuv = wochenwerte(Historie078.Art.KUV, jahre, 400.0, split)
        assertTrue(kuv.isNotEmpty())
        assertEquals(8.0, kuv.min(), 1e-9)
        assertEquals(8.0, kuv.max(), 1e-9)
        val kgv = wochenwerte(Historie078.Art.KGV, jahre, 400.0, split)
        assertEquals(20.0 / (150.0 / 400.0), kgv.min(), 1e-9)
        assertEquals(20.0 / (150.0 / 400.0), kgv.max(), 1e-9)
        // Ohne Splitliste springt die Reihe beim Wechsel des Abschlusses um den Faktor 4
        val kuvOhne = wochenwerte(Historie078.Art.KUV, jahre, 400.0)
        assertEquals(2.0, kuvOhne.min(), 1e-9)
        assertEquals(8.0, kuvOhne.max(), 1e-9)
    }

    @Test
    fun baenderMitBereinigterAktienzahlBleibenUnveraendert() {
        // Beide Abschluesse nennen schon die Aktien nach dem Split: kein Eingriff
        val jahre = listOf(bandJahr("2021-12-31", 400.0), bandJahr("2022-12-31", 400.0))
        val split = listOf(Splits.Split(LocalDate.of(2022, 6, 1).toEpochDay() * 86_400_000L, 4.0, 1.0))
        val kuv = wochenwerte(Historie078.Art.KUV, jahre, 400.0, split)
        assertTrue(kuv.isNotEmpty())
        assertEquals(8.0, kuv.min(), 1e-9)
        assertEquals(8.0, kuv.max(), 1e-9)
    }

    // ------------------------------------------------------------ Nr. 5 Vorjahresquartal ohne Rueckfall auf das Vorquartal

    @Test
    fun vorjahrPeriodeOhneVorjahresquartalIstNull() {
        // Nur vier Quartale (Beschriftung 1Q2025 bis 4Q2025), Umsatz 10, 11, 10, 14: das Vorquartal waere ein falsches Plus von 40 Prozent
        val q = listOf(
            MarketApi.FinPeriod("1Q2025", 0L, 10.0, 1.0),
            MarketApi.FinPeriod("2Q2025", 0L, 11.0, 1.0),
            MarketApi.FinPeriod("3Q2025", 0L, 10.0, 1.0),
            MarketApi.FinPeriod("4Q2025", 0L, 14.0, 1.0),
        )
        assertNull(FinanzAnalyse084.vorjahrPeriode(q, quarterly = true))
        // Jahresansicht bleibt beim Vorjahr
        assertEquals("3Q2025", FinanzAnalyse084.vorjahrPeriode(q, quarterly = false)?.label)
    }

    @Test
    fun vorjahrPeriodeLiestDatumsbeschriftung() {
        fun ms(iso: String) = LocalDate.parse(iso).toEpochDay() * 86_400_000L
        val q = listOf(
            MarketApi.FinPeriod("2024-09-30", ms("2024-09-30"), 100.0, 10.0),
            MarketApi.FinPeriod("2024-12-31", ms("2024-12-31"), 110.0, 11.0),
            MarketApi.FinPeriod("2025-03-31", ms("2025-03-31"), 120.0, 12.0),
            MarketApi.FinPeriod("2025-06-30", ms("2025-06-30"), 130.0, 13.0),
            MarketApi.FinPeriod("2025-09-30", ms("2025-09-30"), 140.0, 14.0),
        )
        assertEquals("2024-09-30", FinanzAnalyse084.vorjahrPeriode(q, quarterly = true)?.label)
        // Ohne Quartal rund ein Jahr davor: null statt Vorquartal
        assertNull(FinanzAnalyse084.vorjahrPeriode(q.drop(1), quarterly = true))
    }

    // ------------------------------------------------------------ Nr. 10a PDF-Richtung bei Fusstext mit Gegenwort

    private fun abrechnungMitFuss(kopf: String, fuss: String) = BrokerPdfImport.parseText(
        listOf(
            "Scalable Capital Vermoegensverwaltung GmbH",
            kopf,
            "Handelstag: 02.04.2026",
            "Bezeichnung: iShares Core MSCI World",
            "ISIN: IE00B4L5Y983",
            "Anzahl: 25,00 Stk.",
            "Kurs: 92,15 EUR",
            "Ordergebuehr: 0,99 EUR",
            "Zeile 9", "Zeile 10", "Zeile 11", "Zeile 12", "Zeile 13", "Zeile 14", "Zeile 15", "Zeile 16",
            fuss,
        ).joinToString("\n"),
    )

    @Test
    fun richtungSparplanMitVerkaufImFusstextBleibtKauf() {
        // Im Kopf nur Sparplanausführung (kein Einzelwort Kauf), im Fußtext "Verkauf": bisher wurde daraus ein Verkauf
        val b = abrechnungMitFuss("Sparplanausführung", "Hinweis zum Verkauf: Steuerliche Behandlung bei Verkauf siehe Anlage")
        assertEquals(BrokerPdfImport.Richtung.KAUF, b!!.richtung)
    }

    @Test
    fun richtungSellImKopfMitBuyImFusstextIstVerkauf() {
        val a = abrechnungMitFuss("Order executed: Sell", "Hinweis: Buy-Orders folgen derselben Regel")
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, a!!.richtung)
    }

    @Test
    fun richtungStreitImKopfBleibtOffen() {
        assertNull(abrechnungMitFuss("Wertpapierabrechnung Kauf und Verkauf", ""))
    }

    // ------------------------------------------------------------ Nr. 12 Bewertungsbaender: aktuell nach einem Verlust

    @Test
    fun aktuellIstVeraltetWennKgvNachVerlustEndet() {
        // Abschluss 2021 mit Gewinn (gilt ab 1.3.2022), Abschluss Mitte 2025 mit Verlust (gilt ab 29.8.2025): das KGV endet dort,
        // der Kurs laeuft bis 2026 weiter. KUV laeuft weiter.
        val jahre = listOf(bandJahr("2021-12-31", 100.0), bandJahr("2025-06-30", 100.0, gewinn = -50.0))
        val basen = Historie078.basenAusJahren(jahre, emptyList(), 100.0)
        val kgv = Historie078.verlauf(Historie078.Art.KGV, basen, konstanteKurse(20.0), 1.0, 20.0, null)!!
        assertTrue(kgv.veraltet)
        val kuv = Historie078.verlauf(Historie078.Art.KUV, basen, konstanteKurse(20.0), 1.0, 20.0, null)!!
        assertFalse(kuv.veraltet)
    }

    @Test
    fun aktuellBleibtAktuellBeiGewinnAmEnde() {
        val jahre = listOf(bandJahr("2021-12-31", 100.0), bandJahr("2025-06-30", 100.0))
        val basen = Historie078.basenAusJahren(jahre, emptyList(), 100.0)
        assertFalse(Historie078.verlauf(Historie078.Art.KGV, basen, konstanteKurse(20.0), 1.0, 20.0, null)!!.veraltet)
    }

    // ------------------------------------------------------------ Nr. 7a Entnahmeplan: hoechste Entnahme mit Einkuenften

    @Test
    fun hoechsteEntnahmeMitRenteGroesserAlsDepot() {
        // Depot 20.000, Rente 24.000 im Jahr ab Alter 65, 20 Jahre ohne Rendite und Inflation. Bis 24.000 zieht das Depot nichts,
        // darueber den Rest: 20.000 / 20 = 1.000 je Jahr, die Gesamtentnahme darf also bis 25.000 steigen (nicht nur bis 20.000).
        val folge = Entnahmeplan.Folge(DoubleArray(20), DoubleArray(20), DoubleArray(20))
        val plan = Entnahmeplan.Plan(
            vermoegen = 20_000.0, entnahme = 1_000.0, jahre = 20, aktienanteil = 1.0, kosten = 0.0,
            einkuenfte = listOf(Entnahmeplan.Einkunft("Rente", 24_000.0, 65)), startAlter = 65,
        )
        val h = Entnahmeplan.hoechsteEntnahme(listOf(folge), plan, 1.0)!!
        assertEquals(25_000.0, h, 1.0)
        // Ohne Einkuenfte bleibt der Deckel beim Vermoegen: 20.000 in einem Jahr ausgegeben
        val ohne = Entnahmeplan.hoechsteEntnahme(listOf(folge), plan.copy(einkuenfte = emptyList(), jahre = 1), 1.0)!!
        assertEquals(20_000.0, ohne, 1.0)
    }

    // ------------------------------------------------------------ Nr. 8 Entnahmeplan: Vorabpauschale in Euro des Jahresendes

    @Test
    fun vorabpauschaleRechnetBasisertragInEinheitDesGewinns() {
        // 100.000 Anfang, 1 Jahr, Inflation 10 Prozent, reale Rendite 20 Prozent, keine Entnahme. Basiszins 2,5 Prozent.
        // Basisertrag in Euro des Jahresendes: 100.000 / 1,1 * 0,025 * 0,7 = 1.590,91 (nicht 1.750). Gewinn 29.090,91 deckelt nicht.
        // Teilfreistellung 30 Prozent, kein Pauschbetrag: Steuer = 0,26375 * 1.590,91 * 0,7
        val folge = Entnahmeplan.Folge(doubleArrayOf(0.20), doubleArrayOf(0.0), doubleArrayOf(0.10))
        val st = Entnahmeplan.Steuer(0.26375, 0.30, 0.0, 0.0, vorabpauschale = true, basiszins = 0.025)
        val l = Entnahmeplan.lauf(Entnahmeplan.Plan(100_000.0, 0.0, 1, 1.0, 0.0, steuer = st), folge)
        val erwartet = 0.26375 * (100_000.0 / 1.1 * 0.025 * 0.7) * 0.7
        assertEquals(erwartet, l.steuern, 1e-6)
        assertEquals(293.72, l.steuern, 0.01)
    }

    // ------------------------------------------------------------ Nr. 11 US-Liquiditaet: RRP mit mehreren Operationen je Tag

    @Test
    fun rrpNimmtOvernightOperationStattErsterZeile() {
        val json = """
            { "repo": { "operations": [
                { "operationDate": "2026-11-23", "operationType": "Reverse Repo", "term": "Term", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-23", "operationType": "Reverse Repo", "term": "Overnight", "totalAmtAccepted": 150000000000 },
                { "operationDate": "2026-11-20", "operationType": "Reverse Repo", "term": "Term", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-20", "operationType": "Reverse Repo", "term": "Overnight", "totalAmtAccepted": 200000000000 }
            ] } }
        """.trimIndent()
        val rrp = app.tryfolio.market.UsLiquiditaetApi.rrpLesen(json)!!
        assertEquals("2026-11-23", rrp.datum)
        assertEquals(150.0, rrp.volumenMrd, 1e-9)
        assertEquals(-50.0, rrp.aenderungMrd!!, 1e-9)
    }

    @Test
    fun rrpOhneLaufzeitFeldNimmtGroesstenBetragJeTag() {
        val json = """
            { "repo": { "operations": [
                { "operationDate": "2026-11-23", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-23", "totalAmtAccepted": 150000000000 }
            ] } }
        """.trimIndent()
        val rrp = app.tryfolio.market.UsLiquiditaetApi.rrpLesen(json)!!
        assertEquals(150.0, rrp.volumenMrd, 1e-9)
        assertNull(rrp.aenderungMrd)
    }

    // ------------------------------------------------------------ Nr. 14 Einheit der Bilanzposten in Beneish, DuPont und Baendern

    private val beneishVorjahr = Qualitaet.Jahr(
        ende = "2024-12-31", umsatz = 1000.0, forderungen = 100.0, bruttogewinn = 400.0, umlaufvermoegen = 500.0, sachanlagen = 300.0,
        bilanzsumme = 1000.0, abschreibungen = 50.0, vertriebVerwaltung = 200.0, langfristSchulden = 200.0, kurzfristSchulden = 200.0,
        kasse = 100.0, kurzfristFinanzschulden = 40.0, steuerschuld = 8.0,
    )
    private val beneishJahr = Qualitaet.Jahr(
        ende = "2025-12-31", umsatz = 1200.0, forderungen = 150.0, bruttogewinn = 450.0, umlaufvermoegen = 600.0, sachanlagen = 320.0,
        bilanzsumme = 1150.0, abschreibungen = 52.0, vertriebVerwaltung = 230.0, langfristSchulden = 220.0, kurzfristSchulden = 240.0,
        kasse = 110.0, kurzfristFinanzschulden = 50.0, steuerschuld = 10.0,
    )

    // Wie bei SAP: Umsatz, Bruttogewinn, Abschreibungen und Vertrieb in Euro, die Bilanz in Millionen
    private fun gemischteEinheit(j: Qualitaet.Jahr) = j.copy(
        umsatz = j.umsatz!! * 1e6, bruttogewinn = j.bruttogewinn!! * 1e6, abschreibungen = j.abschreibungen!! * 1e6,
        vertriebVerwaltung = j.vertriebVerwaltung!! * 1e6,
    )

    @Test
    fun beneishBereinigtEinheitDerBilanz() {
        val richtig = Beneish.berechne(listOf(beneishVorjahr, beneishJahr))!!
        val gemischt = Beneish.berechne(listOf(gemischteEinheit(beneishVorjahr), gemischteEinheit(beneishJahr)))!!
        assertEquals(richtig.m, gemischt.m, 1e-9)
    }

    @Test
    fun dupontBereinigtEinheitDerBilanz() {
        val j = Qualitaet.Jahr(ende = "2025-12-31", waehrung = "EUR", umsatz = 1.2e9, nettogewinn = 1.5e8, bilanzsumme = 1_000.0, verbindlichkeiten = 600.0)
        val d = FinanzAnalyse084.dupont(listOf(j)).single()
        assertEquals(1.2, d.kapitalumschlag, 1e-9)
        assertEquals(2.5, d.finanzhebel, 1e-9)
        assertEquals(12.5, d.nettomargePct, 1e-9)
    }

    // ------------------------------------------------------------ Nr. 13 FIFO sortiert nach Zeit

    @Test
    fun fifoNimmtAeltestenPostenAuchBeiUnsortierterEingabe() {
        val neu = Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L)
        val alt = Lot(qty = 10.0, price = 50.0, ts = t0)
        val ab = Posten.abgang(listOf(neu, alt), 10.0, KostenbasisMethode.FIFO)
        assertEquals(500.0, ab.kosten, 1e-9)
        assertEquals(listOf(neu), ab.rest)
        // Gleiche Zeit behaelt die Eingabereihenfolge
        val a1 = Lot(qty = 5.0, price = 10.0, ts = t0)
        val a2 = Lot(qty = 5.0, price = 20.0, ts = t0)
        assertEquals(50.0, Posten.abgang(listOf(a1, a2), 5.0, KostenbasisMethode.FIFO).kosten, 1e-9)
    }
}
