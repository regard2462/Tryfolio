package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.docs.Documents
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// [0.90] Zaehlung der Verkaufsbilanz, Steuer-Uebersicht, Kapitalbilanz, Sankey, Wertpapierbilanz, Risikoregeln und Abrechnung mit dem
// Kurs des jeweiligen Tages (Anzeige in Dollar). Die Euro-Anzeige bleibt unveraendert.
class Fassung090TageskursAuswertungTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun kerze(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Tag 0 bis 4: 1,20; Tag 5 bis 10 (heute): 1,05. Wer am Anfang kauft und danach verkauft, verliert in Dollar den Kursvorteil.
    private val fallend = (0L..10L).map { kerze(it, if (it < 5) 1.20 else 1.05) }

    // Tag 0 bis 4: 1,05; Tag 5 bis 9: 1,10; Tag 10 (heute): 1,15
    private val steigend = (0L..10L).map { kerze(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    @Before fun vorbereiten() { I18n.lang = Lang.EN }

    @After fun zurueck() {
        KaufTagKurs.leeren(); VerkaufTagKurs.quelle = { emptyList() }
        Fmt.stufe = 0; Fmt.usdJeEuro = 0.0; Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun usd(verlauf: List<Candle>, heute: Double, txs: List<Transaction>) {
        Fmt.stufe = 0; Fmt.basis = "USD"; Fmt.basisJeEuro = heute; Fmt.usdJeEuro = heute
        KaufTagKurs.setzen("USD", verlauf)
        KaufTagKurs.anzeige = { Fmt.anzeigeWaehrung to Fmt.anzeigeJeEuro }
        VerkaufTagKurs.quelle = { txs }
    }

    private fun kauf(id: String, tage: Long, qty: Double, preis: Double, sym: String = "SAP.DE") = Transaction(
        id = id, ts = t0 + tage * tag + 3_600_000L, type = TxType.BUY, title = sym, amount = -qty * preis, qty = qty, price = preis,
        symbol = sym, key = sym, tag = "BUY",
    )

    private fun verkauf(id: String, tage: Long, qty: Double, preis: Double, realisiert: Double, sym: String = "SAP.DE", steuer: Double = 0.0, gebuehr: Double = 0.0) = Transaction(
        id = id, ts = t0 + tage * tag + 3_600_000L, type = TxType.SELL, title = sym, amount = qty * preis - steuer, qty = qty, price = preis,
        symbol = sym, key = sym, tag = "SELL", realized = realisiert, tax = steuer, fee = gebuehr,
    )

    // Fuenf Verkaeufe mit Gewinn in Euro (je 10 mal 5), die in Dollar im Verlust enden: gekauft bei 1,20, verkauft bei 1,05
    private fun fuenfVerkaeufe(): List<Transaction> =
        (1..5).flatMap { i -> listOf(kauf("k$i", 2, 10.0, 100.0), verkauf("v$i", 7, 10.0, 105.0, 50.0)) }

    @Test fun zaehlungRichtetSichNachDemDollarErgebnis() {
        val txs = fuenfVerkaeufe()
        // Euro: fuenf Gewinner
        VerkaufTagKurs.quelle = { txs }
        val euro = Verkaufsbilanz.auswerten(txs)!!
        assertEquals(5, euro.anzahl); assertEquals(5, euro.gewinne)
        assertEquals(1.0, euro.trefferquote, 0.0)
        // Dollar: 10 x 105 x 1,05 = 1102,50 gegen 10 x 100 x 1,20 = 1200 ergibt -97,50 je Verkauf
        usd(fallend, 1.05, txs)
        val dollar = Verkaufsbilanz.auswerten(txs)!!
        assertEquals(5, dollar.anzahl); assertEquals(0, dollar.gewinne)
        assertEquals(0.0, dollar.trefferquote, 0.0)
        Verkaufsbilanz.ergebnisse(txs).forEach { assertEquals(-97.5, it * 1.05, 1e-6) }
    }

    @Test fun geschaeftsauswertungUndSankeyZaehlenInDollar() {
        val txs = fuenfVerkaeufe()
        usd(fallend, 1.05, txs)
        val g = Geschaeftsauswertung.geschaefte(txs, emptyList())
        assertEquals(5, g.size)
        g.forEach { assertEquals(-97.5, it.euro * 1.05, 1e-6); assertTrue(Verkaufsbilanz.verlust(it.euro)) }
        assertEquals(5, Geschaeftsauswertung.auswerten(txs, emptyList())!!.verlustserie)
        val s = Sankey.verkaeufe(txs, t0, t0 + 20 * tag)
        assertTrue(s.knoten.any { it.id == Sankey.NETTO_MINUS })
        assertFalse(s.knoten.any { it.id == Sankey.NETTO_PLUS })
        assertEquals(5 * 97.5, s.fluesse.first { it.von == Sankey.ERGEBNIS }.wert * 1.05, 1e-6)
        // Euro: Gewinn
        KaufTagKurs.leeren(); VerkaufTagKurs.quelle = { txs }
        assertEquals(0, Geschaeftsauswertung.geschaefte(txs, emptyList()).count { Verkaufsbilanz.verlust(it.euro) })
        assertTrue(Sankey.verkaeufe(txs, t0, t0 + 20 * tag).knoten.any { it.id == Sankey.NETTO_PLUS })
    }

    @Test fun risikoregelTagesverlustNachDollarErgebnis() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 105.0, 50.0)
        usd(fallend, 1.05, listOf(k, v))
        val heute = Risikoregeln.tagesStand(listOf(k, v), t0 + 7 * tag + 7_200_000L, java.time.ZoneOffset.UTC)
        assertEquals(97.5, heute.verlust * 1.05, 1e-6)
        KaufTagKurs.leeren()
        assertEquals(0.0, Risikoregeln.tagesStand(listOf(k, v), t0 + 7 * tag + 7_200_000L, java.time.ZoneOffset.UTC).verlust, 0.0)
    }

    @Test fun gewinneDerSteuerUebersichtZaehlenNurGewinneInDollar() {
        // Verkauf A: Gewinn in Euro und in Dollar (gekauft 1,05, verkauft 1,10); Verkauf B: Gewinn nur in Euro
        val kA = kauf("kA", 2, 10.0, 100.0, "AAA"); val vA = verkauf("vA", 7, 10.0, 110.0, 100.0, "AAA")
        val txs = listOf(kA, vA)
        usd(steigend, 1.15, txs)
        // Dollar-Gewinn 160 statt Euro-Gewinn 100 mal heute 1,15 = 115: Gebucht 100 Euro, Anzeige 160/1,15 Euro-Aequivalent
        val anzeige = VerkaufTagKurs.gewinneAnzeige(100.0, txs) { true }
        assertEquals(160.0, anzeige * 1.15, 1e-6)
        // Filter aus: nichts zaehlt mit, die gebuchte Zeile bleibt
        assertEquals(100.0, VerkaufTagKurs.gewinneAnzeige(100.0, txs) { false }, 0.0)

        // Gewinn in Euro, Verlust in Dollar (fallender Kurs): die Zeile zaehlt nichts
        val kB = kauf("kB", 2, 10.0, 100.0, "BBB"); val vB = verkauf("vB", 7, 10.0, 105.0, 50.0, "BBB")
        usd(fallend, 1.05, listOf(kB, vB))
        assertEquals(0.0, VerkaufTagKurs.gewinneAnzeige(50.0, listOf(kB, vB)) { true }, 1e-9)

        // Verlust in Euro, Verlust in Dollar: unveraendert null (Verluste stehen im Topf, nicht in der Zeile)
        val kC = kauf("kC", 2, 10.0, 100.0, "CCC"); val vC = verkauf("vC", 7, 10.0, 90.0, -100.0, "CCC")
        usd(fallend, 1.05, listOf(kC, vC))
        assertEquals(0.0, VerkaufTagKurs.gewinneAnzeige(0.0, listOf(kC, vC)) { true }, 1e-9)

        // Euro-Anzeige: nichts ueberlagert
        KaufTagKurs.leeren(); VerkaufTagKurs.quelle = { txs }
        assertEquals(100.0, VerkaufTagKurs.gewinneAnzeige(100.0, txs) { true }, 0.0)
    }

    @Test fun verlusttopfInDollarAusDemDollarErgebnis() {
        // Verlust in Euro -100, in Dollar 10 * 90 * 1,05 - 10 * 100 * 1,20 = -255 (Kauf bei 1,20, Verkauf bei 1,05, heute 1,05)
        val kC = kauf("kC", 2, 10.0, 100.0, "CCC"); val vC = verkauf("vC", 7, 10.0, 90.0, -100.0, "CCC")
        val nurVerlust = listOf(kC, vC)
        usd(fallend, 1.05, nurVerlust)
        assertEquals(255.0, VerkaufTagKurs.topfAnzeige(100.0, nurVerlust) { true } * 1.05, 1e-6)
        // Der Topf des Vorjahres bleibt darunter: gebucht 150 (50 Vortrag plus 100) ergibt 50 plus 255 Dollar
        assertEquals(50.0 * 1.05 + 255.0, VerkaufTagKurs.topfAnzeige(150.0, nurVerlust) { true } * 1.05, 1e-6)
        // Filter aus: nichts zaehlt mit, die gebuchte Zeile bleibt
        assertEquals(100.0, VerkaufTagKurs.topfAnzeige(100.0, nurVerlust) { false }, 0.0)

        // Danach ein Gewinn: Euro +300 (Topf 0), Dollar 10 * 130 * 1,05 - 1200 = 165 verrechnet den Topf von 255 auf 90
        val kD = kauf("kD", 2, 10.0, 100.0, "DDD"); val vD = verkauf("vD", 8, 10.0, 130.0, 300.0, "DDD")
        val beide = listOf(kC, vC, kD, vD)
        usd(fallend, 1.05, beide)
        assertEquals(90.0, VerkaufTagKurs.topfAnzeige(0.0, beide) { true } * 1.05, 1e-6)

        // Euro-Anzeige: nichts ueberlagert
        KaufTagKurs.leeren(); VerkaufTagKurs.quelle = { beide }
        assertEquals(100.0, VerkaufTagKurs.topfAnzeige(100.0, nurVerlust) { true }, 0.0)
        assertEquals(0.0, VerkaufTagKurs.topfAnzeige(0.0, beide) { true }, 0.0)
    }

    @Test fun steuernUndErtraegeMitKursDesBuchungstags() {
        val v1 = verkauf("v1", 2, 10.0, 110.0, 100.0, steuer = 10.0)   // Kurs 1,05
        val v2 = verkauf("v2", 7, 10.0, 110.0, 100.0, steuer = 20.0)   // Kurs 1,10
        val txs = listOf(v1, v2)
        usd(steigend, 1.15, txs)
        assertEquals(10.0 * 1.05 + 20.0 * 1.10, VerkaufTagKurs.steuernAnzeige(txs) { true } * 1.15, 1e-6)
        assertEquals(20.0 * 1.10, VerkaufTagKurs.steuernAnzeige(txs) { it > t0 + 5 * tag } * 1.15, 1e-6)
        val d1 = Transaction("d1", t0 + 2 * tag + 1000, TxType.DIVIDEND, "X", amount = 80.0, tax = 20.0, symbol = "X", key = "X")
        val d2 = Transaction("d2", t0 + 7 * tag + 1000, TxType.DIVIDEND, "X", amount = 100.0, tax = 0.0, symbol = "X", key = "X")
        // Brutto 100 und 100: mittlerer Faktor (1,05 + 1,10) / 2 durch heute 1,15; gebucht 150 Euro
        assertEquals(150.0 * (1.05 + 1.10) / 2.0, VerkaufTagKurs.ertraegeAnzeige(150.0, listOf(d1, d2)) { true } * 1.15, 1e-6)
        KaufTagKurs.leeren()
        assertEquals(150.0, VerkaufTagKurs.ertraegeAnzeige(150.0, listOf(d1, d2)) { true }, 0.0)
        assertEquals(30.0, VerkaufTagKurs.steuernAnzeige(txs) { true }, 0.0)
    }

    @Test fun kapitalbilanzMitKursenDerTage() {
        val einzahlung = Transaction("e", t0 + 2 * tag, TxType.DEPOSIT, "", amount = 1000.0, tag = "DEPOSIT")
        usd(fallend, 1.05, listOf(einzahlung))
        // Gebucht 1000 Euro bei 1,20 sind 1200 Dollar; heute liegen 1000 Euro Guthaben bei 1,05 als 1050 Dollar da: -150 reiner Kursverlust
        val b = Performanceanalyse.bilanz(listOf(einzahlung), t0, t0 + 10 * tag, 0.0, 1000.0)
        assertEquals(1200.0, b.einlagen * 1.05, 1e-6)
        assertEquals(1050.0, b.ende * 1.05, 1e-6)
        assertEquals(-150.0, b.kursgewinne * 1.05, 1e-6)
        assertEquals(-150.0, b.absolut * 1.05, 1e-6)
        // Das Geldfluss-Diagramm bleibt im Gleichgewicht: links 1200, rechts Endwert 1050 plus Kursverlust 150
        val s = Sankey.depot(b)
        val links = s.fluesse.filter { f -> s.knoten.first { it.id == f.von }.spalte == 0 }.sumOf { it.wert }
        val rechts = s.fluesse.filter { f -> s.knoten.first { it.id == f.nach }.spalte == 2 }.sumOf { it.wert }
        assertEquals(links, rechts, 1e-9)
        // Euro: wie bisher
        KaufTagKurs.leeren()
        val e = Performanceanalyse.bilanz(listOf(einzahlung), t0, t0 + 10 * tag, 0.0, 1000.0)
        assertEquals(1000.0, e.einlagen, 0.0); assertEquals(1000.0, e.ende, 0.0); assertEquals(0.0, e.kursgewinne, 0.0)
    }

    @Test fun wertpapierbilanzMitKursenDerTage() {
        val d = Depotzerlegung.TAG
        val e = Transaction("e", 0 * d + 10 * 3_600_000L, TxType.DEPOSIT, "", amount = 1000.0)
        val k = Transaction("k", 1 * d + 10 * 3_600_000L, TxType.BUY, "AAA", amount = -500.0, qty = 10.0, price = 50.0, symbol = "AAA", key = "AAA", tag = "BUY")
        val txs = listOf(e, k)
        val kurse = listOf(0.0, 50.0, 52.0, 55.0)
        fun stueck(t: Long) = if (t >= 1 * d) 10.0 else 0.0
        val zufluesse = txs.filter { Depotzerlegung.imDepot(it.type) }.groupBy { it.posKey to Depotzerlegung.tagBeginn(it.ts) }
            .mapValues { (_, l) -> l.sumOf { Depotzerlegung.fluss(it) } }
        val tage = Depotzerlegung.tage(1 * d, 3 * d, listOf("AAA"), zufluesse) { _, t -> stueck(t) * kurse[(t / d).toInt().coerceAtMost(3)] }
        // Verlauf Tag 0 bis 3 mit 1,20 bis Tag 1, danach 1,05; Tag 3 ist der letzte, dort gilt heute (1,05)
        val verlauf = (0L..3L).map { Candle(it * d, if (it < 2) 1.20 else 1.05, 0.0, 0.0, if (it < 2) 1.20 else 1.05) }
        usd(verlauf.map { it.copy(t = it.t) }, 1.05, txs)
        val ergebnis = Wertpapierbilanz.berechnen(tage, txs, mapOf("AAA" to "Alpha"), mapOf("AAA" to "AAA"), setOf("AAA"), 1 * d + 5 * 3_600_000L, 3 * d + 5 * 3_600_000L)
        val z = ergebnis.zeilen.single()
        // Kauf 500 Euro bei 1,20 = 600 Dollar, Wert am Ende 550 Euro bei 1,05 = 577,50 Dollar: -22,50 (in Euro waeren es +50)
        assertEquals(-22.5, z.unrealisiert * 1.05, 1e-6)
        // Die Kapitalbilanz bucht zusaetzlich die Kursveraenderung des Guthabens (500 Euro: 600 gegen 525 Dollar)
        val b = Performanceanalyse.bilanz(txs, 0L, 3 * d + 5 * 3_600_000L, 0.0, 1050.0)
        assertEquals(-97.5, b.absolut * 1.05, 1e-6)
        assertEquals(-22.5 + -75.0, b.absolut * 1.05, 1e-6)
        // Euro: Summe gleich Kapitalbilanz
        KaufTagKurs.leeren()
        val eu = Wertpapierbilanz.berechnen(tage, txs, mapOf("AAA" to "Alpha"), mapOf("AAA" to "AAA"), setOf("AAA"), 1 * d + 5 * 3_600_000L, 3 * d + 5 * 3_600_000L)
        assertEquals(50.0, eu.zeilen.single().unrealisiert, 1e-9)
        assertEquals(50.0, Performanceanalyse.bilanz(txs, 0L, 3 * d + 5 * 3_600_000L, 0.0, 1050.0).absolut, 1e-9)
    }

    @Test fun abrechnungMitKursDesBuchungstags() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0, steuer = 10.0, gebuehr = 1.0)
        usd(steigend, 1.15, listOf(k, v))
        val zeilen = Documents.lines(v, "Alex").map { it.second }
        // Kurswert 1100 Euro bei 1,10 (Verkaufstag), nicht bei 1,15 (heute)
        assertTrue(zeilen.toString(), zeilen.contains(Fmt.moneyIn(1210.0, "$")))
        assertFalse(zeilen.contains(Fmt.moneyIn(1265.0, "$")))
        // Ausfuehrungskurs 110 Euro bei 1,10 = 121 Dollar; Gebuehr und Steuer mit demselben Kurs
        assertTrue(zeilen.contains(Fmt.moneyIn(121.0, "$")))
        assertTrue(zeilen.contains(Fmt.moneyIn(-1.1, "$")))
        assertTrue(zeilen.contains(Fmt.moneyIn(-11.0, "$")))
        // Gutschrift: 1100 - 10 - 1 = 1089 Euro bei 1,10
        assertTrue(zeilen.contains(Fmt.moneyIn(1089.0 * 1.10, "$")))
        // Realisiertes Ergebnis nach beiden Kursen: 1100 x 1,10 - 1000 x 1,05 = 160
        assertTrue(zeilen.contains("+" + Fmt.moneyIn(160.0, "$")))
        // Einzahlung am Tag 2 zu 1,05
        val dep = Transaction("d", t0 + 2 * tag, TxType.DEPOSIT, "", amount = 1000.0, tag = "DEPOSIT")
        assertTrue(Documents.lines(dep, "").map { it.second }.contains(Fmt.moneyIn(1050.0, "$")))
        // Kontoauszug: die Buchung steht mit dem Kurs ihres Tages
        val kontoStand = app.tryfolio.data.Account(transactions = listOf(dep))
        val monat = java.time.Instant.ofEpochMilli(dep.ts).atZone(java.time.ZoneId.systemDefault())
        val auszug = Documents.statement(kontoStand, monat.year, monat.monthValue, "")
        assertTrue(auszug.lines.toString(), auszug.lines.any { it.second == Fmt.moneyIn(1050.0, "$") })
        assertNotNull(auszug)
        // Euro: wie gebucht
        KaufTagKurs.leeren(); Fmt.stufe = 0; Fmt.basis = "EUR"; Fmt.usdJeEuro = 0.0
        assertTrue(Documents.lines(v, "Alex").map { it.second }.contains(Fmt.money(1100.0)))
    }
}
