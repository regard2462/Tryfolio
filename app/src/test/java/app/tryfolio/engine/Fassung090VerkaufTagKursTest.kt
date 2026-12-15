package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Valuation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.90] Verkaufserloes, realisierter Gewinn, Einzahlungen und Dividenden mit dem Wechselkurs des jeweiligen Tages (Anzeige in Dollar).
class Fassung090VerkaufTagKursTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun kerze(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Tag 0 bis 4: 1,05; Tag 5 bis 9: 1,10; Tag 10 (heute): 1,15
    private val verlauf = (0L..10L).map { kerze(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    @After fun zurueck() { KaufTagKurs.leeren(); VerkaufTagKurs.quelle = { emptyList() } }

    private fun usd(txs: List<Transaction>) {
        KaufTagKurs.setzen("USD", verlauf)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        VerkaufTagKurs.quelle = { txs }
    }

    private fun kauf(id: String, tage: Long, qty: Double, preis: Double) = Transaction(
        id = id, ts = if (tage < 0) 0L else t0 + tage * tag, type = TxType.BUY, title = "SAP", amount = -qty * preis, qty = qty, price = preis,
        symbol = "SAP.DE", key = "SAP.DE", tag = "BUY",
    )

    private fun verkauf(id: String, tage: Long, qty: Double, preis: Double, realisiert: Double) = Transaction(
        id = id, ts = t0 + tage * tag, type = TxType.SELL, title = "SAP", amount = qty * preis, qty = qty, price = preis,
        symbol = "SAP.DE", key = "SAP.DE", tag = "SELL", realized = realisiert,
    )

    @Test fun gewinnEnthaeltWaehrungseffekt() {
        // Gekauft Tag 2 zu 100 (Kurs 1,05), verkauft Tag 7 zu 110 (Kurs 1,10): Euro-Gewinn 100
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        // Dollar: 1100 x 1,10 minus 1000 x 1,05 = 160 (Euro-Gewinn mal heutiger Kurs waere 115)
        assertEquals(160.0, VerkaufTagKurs.realisiert(v) * 1.15, 1e-6)
        assertEquals(1210.0, VerkaufTagKurs.erloes(v) * 1.15, 1e-6)
        assertEquals(1050.0, VerkaufTagKurs.kosten(v)!! * 1.15, 1e-6)
        assertEquals(160.0 - 115.0, VerkaufTagKurs.effekt(v) * 1.15, 1e-6)
    }

    @Test fun teilverkaufNachFifo() {
        val k1 = kauf("k1", 1, 10.0, 100.0)
        val k2 = kauf("k2", 6, 10.0, 120.0)
        // 15 Stueck zu 130: FIFO nimmt 10 aus Posten 1 und 5 aus Posten 2, Euro-Gewinn 1950 - (1000 + 600) = 350
        val v = verkauf("v", 8, 15.0, 130.0, 350.0)
        usd(listOf(k1, k2, v))
        assertEquals(15.0 * 130.0 * 1.10 - (10.0 * 100.0 * 1.05 + 5.0 * 120.0 * 1.10), VerkaufTagKurs.realisiert(v) * 1.15, 1e-6)
        // Rest: 5 Stueck aus Posten 2 zu 120, danach zweiter Verkauf am Tag 9 zu 140 mit Kaufwert 5 x 120 x 1,10
        val v2 = verkauf("v2", 9, 5.0, 140.0, 100.0)
        usd(listOf(k1, k2, v, v2))
        assertEquals(5.0 * 140.0 * 1.10 - 5.0 * 120.0 * 1.10, VerkaufTagKurs.realisiert(v2) * 1.15, 1e-6)
    }

    @Test fun euroAnzeigeUnveraendert() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0)
        KaufTagKurs.setzen("USD", verlauf)
        VerkaufTagKurs.quelle = { listOf(k, v) }
        assertEquals(100.0, VerkaufTagKurs.realisiert(v), 0.0)
        assertEquals(1100.0, VerkaufTagKurs.erloes(v), 0.0)
        assertEquals(null, VerkaufTagKurs.kosten(v))
    }

    @Test fun fehlendesDatumNimmtKursVonHeute() {
        // Kauf ohne Datum: Kaufwert zum Kurs von heute (1,15), Verkauf am Tag 7 mit 1,10
        val k = kauf("k", -1, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        assertEquals(1100.0 * 1.10 - 1000.0 * 1.15, VerkaufTagKurs.realisiert(v) * 1.15, 1e-6)
        // Verkauf ohne Buchung der Posten (gekuerzt): gebuchter Euro-Wert
        val ohne = verkauf("o", 7, 10.0, 110.0, 100.0)
        usd(listOf(ohne))
        assertEquals(100.0, VerkaufTagKurs.realisiert(ohne), 0.0)
    }

    @Test fun ohneVerlaufGiltKursVonHeute() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        VerkaufTagKurs.quelle = { listOf(k, v) }
        assertEquals(100.0, VerkaufTagKurs.realisiert(v), 0.0)
    }

    @Test fun verkaufHeuteNimmtKursVonHeute() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 10, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        assertEquals(1100.0 * 1.15 - 1000.0 * 1.05, VerkaufTagKurs.realisiert(v) * 1.15, 1e-6)
    }

    @Test fun einzahlungMitKursVomBuchungstag() {
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        // Einzahlung am Tag 2 zu 1,05; heute 1,15; das Geld liegt unveraendert als Guthaben da
        usd(listOf(dep))
        val v = Valuation(cash = 1000.0, deposited = 1000.0, buchungen = listOf(dep), eingezahlt = 1000.0)
        assertEquals(1050.0, v.depositedAnzeige * 1.15, 1e-6)
        // Dollar: 1000 Euro sind heute 1150 Dollar, eingezahlt 1050 Dollar, Ergebnis 100
        assertEquals(100.0, v.profit * 1.15, 1e-6)
        assertEquals(100.0 / 1050.0 * 100.0, v.profitPct, 1e-6)
        // Euro-Anzeige: kein Ergebnis
        KaufTagKurs.anzeige = { "EUR" to 1.0 }
        assertEquals(0.0, v.profit, 1e-9)
    }

    @Test fun einzahlungBei108HeuteBei115() {
        val eigen = (0L..10L).map { kerze(it, if (it < 5) 1.08 else if (it < 10) 1.10 else 1.15) }
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        KaufTagKurs.setzen("USD", eigen)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val v = Valuation(cash = 1000.0, deposited = 1000.0, buchungen = listOf(dep), eingezahlt = 1000.0)
        assertEquals(70.0, v.profit * 1.15, 1e-6)
    }

    @Test fun auszahlungMitKursVomBuchungstagUndRestMitHeute() {
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        val wd = Transaction(id = "w", ts = t0 + 7 * tag, type = TxType.WITHDRAWAL, title = "", amount = -200.0, tag = "WITHDRAWAL")
        KaufTagKurs.setzen("USD", verlauf)
        // Eingezahlt 1500 (500 ohne Buchung: Kurs von heute), ausgezahlt 200 am Tag 7 (1,10)
        val z = VerkaufTagKurs.zahlungen(listOf(dep, wd), 1500.0, 0.0, 200.0, "USD", 1.15)
        assertEquals(1050.0 + 500.0 * 1.15, z.eingezahlt * 1.15, 1e-6)
        assertEquals(220.0, z.ausgezahlt * 1.15, 1e-6)
        // Buchungen groesser als die Summe (gekuerzt oder zusammengefuehrt): alles mit Kurs von heute
        val z2 = VerkaufTagKurs.zahlungen(listOf(dep), 500.0, 0.0, 0.0, "USD", 1.15)
        assertEquals(500.0, z2.eingezahlt, 1e-9)
    }

    @Test fun dividendeMitKursVomGutschrifttag() {
        val d = Transaction(id = "x", ts = t0 + 7 * tag, type = TxType.DIVIDEND, title = "SAP", amount = 100.0, symbol = "SAP.DE", tag = "DIVIDEND")
        usd(listOf(d))
        assertEquals(1.10 / 1.15, VerkaufTagKurs.dividendenFaktor(d), 1e-9)
        assertEquals(100.0 * 1.10, TradeCalendar.dividende(d).netto * 1.15, 1e-6)
        KaufTagKurs.anzeige = { "EUR" to 1.0 }
        assertEquals(1.0, VerkaufTagKurs.dividendenFaktor(d), 0.0)
    }

    @Test fun handelskalenderZeigtDenKursEffekt() {
        val k = kauf("k", 2, 10.0, 100.0)
        val v = verkauf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        val t = TradeCalendar.trade(v)
        assertEquals(160.0, t.realisiert * 1.15, 1e-6)
        assertEquals(1050.0, t.einsatz * 1.15, 1e-6)
        assertTrue(t.prozent > 0.0)
    }
}
