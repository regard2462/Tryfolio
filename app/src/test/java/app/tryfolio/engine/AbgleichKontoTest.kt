package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.: Abgleich zweier Geraetestaende desselben Depots ohne doppelte Buchungen und ohne addierte Startguthaben.
class AbgleichKontoTest {
    private val t0 = 1_760_000_000_000L
    private val tag = 86_400_000L

    // Gemeinsamer Ausgangsstand beider Geraete
    private val basis = Trading.fresh(now = t0)

    private fun kauf(a: Account, symbol: String, qty: Double, preis: Double, zeit: Long) =
        Trading.buy(a, symbol, symbol, symbol, qty, preis, null, zeit).also { assertTrue(it.error.toString(), it.error == null) }.account

    private fun anzahl(a: Account, symbol: String) = a.positions.firstOrNull { it.symbol == symbol }?.qty ?: 0.0

    @Test fun zweiGeraeteMitVerschiedenenKaeufenErgebenBeides() {
        val a = kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        val b = kauf(basis, "MSFT", 2.0, 200.0, t0 + 2000)
        val ab = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(3.0, anzahl(ab, "AAPL"), 1e-9)
        assertEquals(2.0, anzahl(ab, "MSFT"), 1e-9)
        assertEquals(kauf(a, "MSFT", 2.0, 200.0, t0 + 2000).cash, ab.cash, 1e-6)
        val ba = AbgleichKonto.abgleichen(b, a)!!
        assertEquals(ab.cash, ba.cash, 1e-6)
        assertEquals(ab.positions.map { it.symbol to it.qty }.toSet(), ba.positions.map { it.symbol to it.qty }.toSet())
        // Das Eroeffnungsguthaben zaehlt nur einmal
        assertEquals(1, ab.transactions.count { it.tag == "OPENING" })
    }

    @Test fun nochmaligesEinarbeitenAendertNichts() {
        val a = kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        val b = kauf(basis, "MSFT", 2.0, 200.0, t0 + 2000)
        val ab = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(ab, AbgleichKonto.abgleichen(ab, b))
        assertEquals(ab, AbgleichKonto.abgleichen(ab, a))
        // Der Stand, den das andere Geraet nach dem Einarbeiten schreibt, bringt hier nichts Neues
        val ba = AbgleichKonto.abgleichen(b, a)!!
        assertEquals(ab.cash, AbgleichKonto.abgleichen(ab, ba)!!.cash, 1e-9)
        assertEquals(ab.transactions.size, AbgleichKonto.abgleichen(ab, ba)!!.transactions.size)
    }

    @Test fun nachholerKaufAufEinemGeraetWirdUebernommen() {
        val a = kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        val b0 = AbgleichKonto.abgleichen(basis, a)!!
        // Beide kennen den Kauf; danach kauft B dazu
        val b = kauf(b0, "AAPL", 2.0, 110.0, t0 + 5000)
        val a2 = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(5.0, anzahl(a2, "AAPL"), 1e-9)
        assertEquals(b.cash, a2.cash, 1e-6)
        assertEquals(b.positions.single().avgPrice, a2.positions.single().avgPrice, 1e-6)
    }

    @Test fun getrennEingerichteteDepotsWerdenNichtAddiert() {
        val a = kauf(Trading.fresh(now = t0), "AAPL", 3.0, 100.0, t0 + 1000)
        val b = kauf(Trading.fresh(now = t0 + 7), "MSFT", 2.0, 200.0, t0 + 2000)
        // Beide mit eigenen Buchungen und ohne gemeinsame: Konflikt
        assertNull(AbgleichKonto.abgleichen(a, b))
        assertNull(AbgleichKonto.abgleichen(b, a))
    }

    @Test fun unberuehrtesDepotUebernimmtDenStandDesAnderen() {
        val leer = Trading.fresh(now = t0 + 99)
        val b = kauf(Trading.fresh(now = t0), "MSFT", 2.0, 200.0, t0 + 2000)
        val ergebnis = AbgleichKonto.abgleichen(leer, b)!!
        assertEquals(b.cash, ergebnis.cash, 1e-9)
        assertEquals(2.0, anzahl(ergebnis, "MSFT"), 1e-9)
        assertEquals(b.transactions.map { it.id }, ergebnis.transactions.map { it.id })
        // Umgekehrt bringt ein unberuehrtes Depot kein Geld mit
        val umgekehrt = AbgleichKonto.abgleichen(b, leer)!!
        assertEquals(b.cash, umgekehrt.cash, 1e-9)
        assertEquals(1, umgekehrt.transactions.count { it.tag == "OPENING" })
    }

    @Test fun zweiUnberuehrteDepotsBleibenBeiEinemGuthaben() {
        val a = Trading.fresh(now = t0)
        val b = Trading.fresh(now = t0 + 5)
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(a.cash, e.cash, 1e-9)
    }

    @Test fun listenWerdenVereinigtOhneDuplikate() {
        val alarm1 = PriceAlert("al-1", "AAPL", "Apple", 150.0, above = true)
        val alarm2 = PriceAlert("al-2", "MSFT", "Microsoft", 300.0, above = true)
        val a = basis.copy(alerts = listOf(alarm1), ersteListe = listOf("AAPL", "SAP.DE"), notizen = mapOf("AAPL" to "Notiz A"))
        val b = basis.copy(alerts = listOf(alarm1, alarm2), ersteListe = listOf("AAPL", "MSFT"), notizen = mapOf("MSFT" to "Notiz B"))
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(listOf("al-1", "al-2"), e.alerts.map { it.id })
        assertEquals(e.watchlist.size, e.watchlist.toSet().size)
        assertTrue(e.watchlist.containsAll(listOf("AAPL", "SAP.DE", "MSFT")))
        assertEquals(setOf("AAPL", "MSFT"), e.notizen.keys)
        assertEquals(basis.cash, e.cash, 1e-9)
    }

    @Test fun zinsenDesselbenMonatsZaehlenNurEinmal() {
        // Beide Geraete buchen die Zinsen des Monats selbst, mit eigener Kennung
        val a = Trading.creditInterest(basis.copy(interestAccrued = 12.0), 2.0, t0 + 31 * tag)
        val b = Trading.creditInterest(basis.copy(interestAccrued = 12.0), 2.0, t0 + 31 * tag + 3_600_000L)
        assertTrue(a.transactions.last().id != b.transactions.last().id)
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(a.cash, e.cash, 1e-6)
        assertEquals(1, e.transactions.count { it.type == TxType.INTEREST })
        // Ein anderer Monat zaehlt dazu
        val c = Trading.creditInterest(basis.copy(interestAccrued = 8.0), 2.0, t0 + 70 * tag)
        val e2 = AbgleichKonto.abgleichen(a, c)!!
        assertEquals(2, e2.transactions.count { it.type == TxType.INTEREST })
    }

    // Derselbe Plan auf zwei Geraeten kauft fuer denselben Betrag; der Betrag (Cent) gehoert zum Schluessel
    @Test fun sparplanKaufDesselbenTagsZaehltNurEinmal() {
        val plan = SavingsPlan("p1", "AAPL", "Apple", 100.0, 2, createdAt = t0)
        val a0 = basis.copy(plans = listOf(plan))
        val a = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag, fee = 0.0, via = "PLAN").account
        val b = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 100.0, null, t0 + tag + 7_200_000L, fee = 0.0, via = "PLAN").account
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(1.0, anzahl(e, "AAPL"), 1e-9)
        assertEquals(a.cash, e.cash, 1e-6)
        // Ein weiterer Kauf an einem anderen Tag zaehlt
        val c = Trading.buy(a0, "AAPL", "Apple", "AAPL", 1.0, 101.0, null, t0 + 40 * tag, fee = 0.0, via = "PLAN").account
        assertEquals(2.0, anzahl(AbgleichKonto.abgleichen(a, c)!!, "AAPL"), 1e-9)
    }

    @Test fun eineAusgefuehrteOrderBleibtNichtOffen() {
        val order = Order("ord-1", "AAPL", "Apple", "AAPL", Side.BUY, OrderType.LIMIT, 2.0, limitPrice = 90.0, createdAt = t0)
        val beide = basis.copy(orders = listOf(order))
        // B fuehrt aus
        val b = Trading.buy(beide, "AAPL", "Apple", "AAPL", 2.0, 90.0, null, t0 + 3000).account
            .let { it.copy(orders = listOf(order.copy(status = OrderStatus.FILLED, executedAt = t0 + 3000, executedPrice = 90.0))) }
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(OrderStatus.FILLED, e.orders.single().status)
        assertEquals(2.0, anzahl(e, "AAPL"), 1e-9)
        // Auch wenn A zuerst schaut: kein zweiter Kauf, die Order ist nicht mehr offen
        val umgekehrt = AbgleichKonto.abgleichen(b, beide)!!
        assertEquals(OrderStatus.FILLED, umgekehrt.orders.single().status)
        assertEquals(2.0, anzahl(umgekehrt, "AAPL"), 1e-9)
    }

    @Test fun sparplanUebernimmtDenSpaeterenLauf() {
        val alt = SavingsPlan("p1", "AAPL", "Apple", 100.0, 2, lastRun = t0, executions = 1, invested = 100.0)
        val neu = alt.copy(lastRun = t0 + 31 * tag, executions = 2, invested = 200.0)
        val a = basis.copy(plans = listOf(alt))
        val b = basis.copy(plans = listOf(neu))
        assertEquals(2, AbgleichKonto.abgleichen(a, b)!!.plans.single().executions)
        assertEquals(2, AbgleichKonto.abgleichen(b, a)!!.plans.single().executions)
    }

    @Test fun gleicherStandBleibtGleich() {
        val a = kauf(basis, "AAPL", 3.0, 100.0, t0 + 1000)
        assertEquals(a, AbgleichKonto.abgleichen(a, a))
        assertNotNull(AbgleichKonto.abgleichen(a, a.copy()))
    }

    @Test fun fremdeBuchungOhneKennungAmGrenzwertWirdNichtNeuGebucht() {
        // Am Rand der Begrenzung fehlen hier die aeltesten Buchungen: was aelter ist, wurde gekuerzt und kommt nicht wieder
        val voll = basis.copy(transactions = List(Trading.MAX_BUCHUNGEN) { i ->
            Transaction(id = "t-$i", ts = t0 + 1_000_000L + i, type = TxType.FEE, title = "", amount = 0.0, tag = "FEE")
        })
        val alteBuchung = Transaction(id = "alt-1", ts = t0 + 10, type = TxType.DEPOSIT, title = "", amount = 500.0, tag = "DEPOSIT")
        val b = voll.copy(transactions = voll.transactions + alteBuchung)
        val e = AbgleichKonto.abgleichen(voll, b)!!
        assertEquals(voll.cash, e.cash, 1e-9)
    }

    private fun wette(id: String) = app.tryfolio.data.Wette(id, "POLYMARKET", "m1", "e1", "Titel", "Frage", 0, "Ja", 0.0, 0.0, 0.5, t0, t0)

    private fun mitWette(a: Account, betrag: Double = 10.0, zeit: Long = t0 + 1000) =
        Wetten.kaufen(a, wette("w1"), betrag, 0.5, zeit, "bet-$zeit").also { assertTrue(it.ok) }.account

    @Test fun gewonneneWetteWirdNurEinmalAusgezahlt() {
        val beide = mitWette(basis)
        val a = Wetten.aufloesen(beide, "w1", 1.0, t0 + tag, "a-win").account
        val b = Wetten.aufloesen(beide, "w1", 1.0, t0 + tag + 9_000, "b-win").account
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(basis.cash + 10.0, e.cash, 1e-9)
        assertEquals(1, e.transactions.count { it.tag == "BET_WIN" })
    }

    @Test fun aufDemAnderenGeraetVerkaufteWetteIstAuchHierZu() {
        val beide = mitWette(basis)
        val b = Wetten.verkaufen(beide, "w1", 0.75, t0 + tag, "b-sell").account
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(b.cash, e.cash, 1e-9)
        assertTrue(!e.wetten.single().offen)
        // Eine spaetere Aufloesung zahlt nicht noch einmal aus
        assertEquals(Wetten.Fehler.GESCHLOSSEN, Wetten.aufloesen(e, "w1", 1.0, t0 + 2 * tag, "x").fehler)
    }

    @Test fun aufgestockteWetteBringtIhreAnteileMit() {
        val beide = mitWette(basis)
        val b = mitWette(beide, 20.0, t0 + 5000)
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(b.wetten.single().anteile, e.wetten.single().anteile, 1e-9)
        assertEquals(b.wetten.single().einsatz, e.wetten.single().einsatz, 1e-9)
        assertEquals(b.cash, e.cash, 1e-9)
        assertEquals(e, AbgleichKonto.abgleichen(e, b))
    }

    @Test fun splitDesAnderenGeraetsGehtAuchHierAufDenBestand() {
        val beide = kauf(basis, "NVDA", 1.0, 1000.0, t0 + 1000)
        val split = Splits.Split((t0 / tag + 5) * tag, 10.0, 1.0)
        val b0 = Splits.anwenden(beide, "NVDA", "Nvidia", split, "b-split")
        // Danach verkauft B Stuecke in neuer Einheit
        val b = Trading.sell(b0, "NVDA", 4.0, 100.0, split.t + tag).also { assertNull(it.error) }.account
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(6.0, anzahl(e, "NVDA"), 1e-9)
        assertEquals(b.cash, e.cash, 1e-6)
        // Der eigene Lauf danach aendert nichts mehr
        assertEquals(6.0, anzahl(Splits.anwenden(e, "NVDA", "Nvidia", split, "a-split"), "NVDA"), 1e-9)
    }

    @Test fun splitVonBeidenGeraetenStehtNurEinmalImVerlauf() {
        val beide = kauf(basis, "NVDA", 1.0, 1000.0, t0 + 1000)
        val split = Splits.Split((t0 / tag + 5) * tag, 10.0, 1.0)
        val a = Splits.anwenden(beide, "NVDA", "Nvidia", split, "a-split")
        val b = kauf(Splits.anwenden(beide, "NVDA", "Nvidia", split, "b-split"), "AAPL", 1.0, 50.0, split.t + tag)
        val e = AbgleichKonto.abgleichen(a, b)!!
        assertEquals(10.0, anzahl(e, "NVDA"), 1e-9)
        assertEquals(1, e.transactions.count { it.type == TxType.SPLIT })
        // Zwei Sicherungen desselben Depots (Datei zusammenfuehren) ebenso
        assertEquals(1, Zusammenfuehren.konten(a, b).transactions.count { it.type == TxType.SPLIT })
    }

    @Test fun monatlicheEinzahlungLaeuftNachDemAbgleichNichtNochEinmal() {
        val plan = Einzahlplaene.neu(500.0, 1, t0)
        val beide = basis.copy(einzahlplan = plan)
        val spaeter = t0 + 40 * tag
        val b = Einzahlplaene.ausfuehren(beide, spaeter)
        assertTrue(b.cash > beide.cash)
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(b.cash, e.cash, 1e-9)
        assertEquals(b.cash, Einzahlplaene.ausfuehren(e, spaeter + 1000).cash, 1e-9)
    }

    @Test fun zinsenVonDortSindHierNichtMehrOffen() {
        val heute = t0 / tag + 31
        val beide = basis.copy(interestAccrued = 12.0, lastInterestDay = heute - 1)
        val b = Trading.creditInterest(beide, 2.0, t0 + 31 * tag).copy(lastInterestDay = heute)
        val e = AbgleichKonto.abgleichen(beide, b)!!
        assertEquals(b.cash, e.cash, 1e-9)
        assertEquals(0.0, e.interestAccrued, 1e-9)
        assertEquals(heute, e.lastInterestDay)
    }

    @Test fun steuertopfFolgtDemVerkaufDesAnderenGeraets() {
        val beide = kauf(basis, "AAPL", 10.0, 100.0, t0 + 1000)
        val b = Trading.sell(beide, "AAPL", 10.0, 180.0, t0 + tag, allowance = 1000.0).account
        assertTrue(b.tax.allowanceUsed > 0.0)
        assertEquals(b.tax, AbgleichKonto.abgleichen(beide, b)!!.tax)
        assertEquals(b.tax, AbgleichKonto.abgleichen(b, beide)!!.tax)
    }

    @Test fun orderVonBeidenGeraetenAusgefuehrtZaehltEinmal() {
        val order = Order("ord-1", "AAPL", "Apple", "AAPL", Side.BUY, OrderType.LIMIT, 2.0, limitPrice = 90.0, createdAt = t0)
        val beide = basis.copy(orders = listOf(order))
        fun aus(zeit: Long) = Trading.buy(beide, "AAPL", "Apple", "AAPL", 2.0, 90.0, null, zeit, fee = 1.0, via = Trading.VIA_ORDER).account
            .copy(orders = listOf(order.copy(status = OrderStatus.FILLED, executedAt = zeit, executedPrice = 90.0)))
        val a = aus(t0 + 3000)
        val e = AbgleichKonto.abgleichen(a, aus(t0 + 8000))!!
        assertEquals(2.0, anzahl(e, "AAPL"), 1e-9)
        assertEquals(a.cash, e.cash, 1e-9)
    }
}
