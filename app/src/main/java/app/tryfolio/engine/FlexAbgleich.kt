package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.engine.TradeRepublicImport.Zeile
import kotlin.math.abs

// Reconciliation of the portfolio with a Flex report (FlexBericht). First the trades and cash movements of the report are
// added as bookings (already known ones only once), then the holdings are adjusted to the report's open positions:
// missing units as a transfer in at the report's cost basis, surplus ones as a transfer out of the portfolio. Surplus is
// only what comes from a Flex report or is listed in the report with fewer units; everything else in the portfolio stays.
// The result is a proposal, booking happens only after confirmation.
object FlexAbgleich {
    const val QUELLE = "Interactive Brokers"
    const val PRAEFIX = "ibf"
    private const val VIA = "IMPORT_IBF"
    private const val EPS = 1e-6

    enum class Art { NEU, GEAENDERT, ENTFAELLT }

    data class Unterschied(val art: Art, val key: String, val name: String, val vorher: Double, val nachher: Double)

    data class Plan(
        // portfolio on which the proposal computes, and portfolio after applying it.
        val basis: Account,
        val konto: Account,
        val unterschiede: List<Unterschied>,
        // new bookings and rows of the report that are already in the portfolio.
        val buchungen: Int,
        val bekannt: Int,
        // computed deposit so that the balance does not fall below zero; 0 = none.
        val einzahlung: Double,
        // in the report but not representable in the portfolio or without ticker: name and units.
        val offen: List<FlexBericht.Offen>,
        val ohneKauf: Set<String>,
        val ungelesen: Int,
        val ohneWechselkurs: Int,
        // cash per report in euros, for display only.
        val bargeld: Double?,
        val von: Long,
        val bis: Long,
        // the report names no open positions: bookings only, no reconciliation of holdings.
        val ohnePositionen: Boolean,
    ) {
        val leer: Boolean get() = unterschiede.isEmpty() && buchungen == 0
    }

    // keys under which the app searches tickers: ISIN or exchange ticker with currency, for crypto the ticker.
    data class Gesucht(val schluessel: String, val klasse: String, val waehrung: String)

    fun wantedInstruments(b: FlexBericht.Bericht): List<Gesucht> {
        val papiere = b.positionen.orEmpty().map { it.papier } + b.geschaefte.orEmpty().map { it.papier } + b.geld.orEmpty().mapNotNull { it.papier }
        return papiere.filter { it.abbildbar && it.zeilenSymbol.isNotBlank() }.map { Gesucht(it.zeilenSymbol, it.zeilenKlasse, it.waehrung) }.distinctBy { it.schluessel to it.klasse }
    }

    // kuerzel: key of the security (Papier.zeilenSymbol) to the app's ticker; what is missing counts as not assigned.
    fun planOf(b: FlexBericht.Bericht, kuerzel: Map<String, String>, depot: Account, jetzt: Long): Plan {
        val lese = BrokerExport.Bericht()
        val offen = ArrayList<FlexBericht.Offen>()
        val alle = FlexBericht.linesFor(b, lese, offen)
        val ids = depot.transactions.mapTo(HashSet()) { it.id }
        fun knownFor(z: Zeile) = "$PRAEFIX-${z.id}" in ids || "$PRAEFIX-${z.id}-g" in ids
        val neu = alle.filterNot { knownFor(it) }
        val stichzeit = (if (b.erzeugt > 0) b.erzeugt else if (b.bis > 0) b.bis + 43_199_000L else jetzt).coerceAtMost(jetzt)

        var karte = kuerzel
        var zeilen = neu
        // without new rows the portfolio stays untouched
        fun runOnce() = if (zeilen.isEmpty()) TradeRepublicImport.Ergebnis(depot, QUELLE, emptyList(), emptySet(), 0, 0L, 0L)
            else TradeRepublicImport.accountOf(zeilen, karte, depot, jetzt, QUELLE, PRAEFIX, vorhanden = depot)
        fun flexTicker(symbol: String, klasse: String) = kuerzel[if (klasse == "CRYPTO") TradeRepublicImport.cryptoTicker(symbol) else symbol]
        var erg = runOnce()

        // target per app ticker from the open positions
        class Soll(var stueck: Double = 0.0, var kosten: Double? = 0.0, var name: String = "", var seit: Long = 0L, var kurs: Double? = null)
        val soll = LinkedHashMap<String, Soll>()
        for (p in b.positionen.orEmpty()) {
            val app = if (p.papier.abbildbar && p.stueck > 0) flexTicker(p.papier.zeilenSymbol, p.papier.zeilenKlasse) else null
            if (app == null) { offen += FlexBericht.Offen(p.papier.anzeige, p.stueck); continue }
            val k = b.amountInEuro(p.papier.waehrung, p.fx)
            val s = soll.getOrPut(app) { Soll() }
            s.stueck += p.stueck
            val kosten = (p.einstand ?: p.einstandJeStueck?.let { it * p.stueck })?.let { e -> k?.let { e * it } }
            s.kosten = if (kosten != null && s.kosten != null) (s.kosten ?: 0.0) + kosten else null
            s.name = s.name.ifBlank { p.papier.anzeige }
            if (p.eroeffnet > 0) s.seit = if (s.seit == 0L) p.eroeffnet else minOf(s.seit, p.eroeffnet)
            if (s.kurs == null) s.kurs = p.kurs?.let { m -> k?.let { m * it } }
        }

        fun holdingOf(a: Account, key: String) = a.positions.firstOrNull { it.key == key && it.derivative == null }?.qty ?: 0.0
        val zu = ArrayList<Pair<String, Double>>()
        if (b.positionen != null) {
            // Zeile.symbol under which a ticker already occurs in the rows, so that the holding is not kept twice
            val schluesselJe = HashMap<String, Zeile>()
            for (z in neu) if (z.symbol.isNotBlank() && (z.klasse == "STOCK" || z.klasse == "FUND" || z.klasse == "CRYPTO")) flexTicker(z.symbol, z.klasse)?.let { schluesselJe.getOrPut(it) { z } }
            val ab = ArrayList<Zeile>()
            fun removePosition(key: String, name: String, menge: Double) {
                val vorlage = schluesselJe[key]
                val symbol = vorlage?.symbol ?: key
                if (vorlage == null) karte = karte + (key to key)
                ab += Zeile(stichzeit, "TRADING", "TRANSFER_OUT", vorlage?.klasse ?: "STOCK", name, symbol, -menge, null, 0.0, 0.0, 0.0, "", "k$jetzt-$key")
            }
            val vonHier = (depot.transactions + erg.konto.transactions).filter { it.via == VIA }.flatMapTo(HashSet()) { listOf(it.key, it.symbol) }
            for (p in erg.konto.positions) {
                if (p.derivative != null) continue
                val s = soll[p.key]
                if (s != null) { if (p.qty - s.stueck > EPS) removePosition(p.key, p.name, p.qty - s.stueck) }
                else if (p.key in vonHier) removePosition(p.key, p.name, p.qty)
            }
            if (ab.isNotEmpty()) { zeilen = neu + ab; erg = runOnce() }
            for ((key, s) in soll) { val d = s.stueck - holdingOf(erg.konto, key); if (d > EPS) zu += key to d }
        }

        // no negative balance: if earlier deposits are missing from the report, a computed one is added
        var einzahlung = 0.0
        if (erg.konto.cash < -0.005) {
            einzahlung = kotlin.math.ceil(-erg.konto.cash * 100.0 - 1e-6) / 100.0
            val erst = (zeilen.minOfOrNull { it.zeit } ?: stichzeit) - 1000L
            zeilen = zeilen + Zeile(erst, "CASH", "DEPOSIT", "", "", "", null, null, einzahlung, 0.0, 0.0, "", "e$jetzt")
            erg = runOnce()
        }

        // missing units as a transfer without cash flow, so that the report's cost basis results
        var konto = erg.konto
        for ((key, menge) in zu) {
            val s = soll.getValue(key)
            val alt = konto.positions.firstOrNull { it.key == key }
            val rest = s.kosten?.let { (it - (alt?.invested ?: 0.0)) / menge }?.takeIf { it.isFinite() && it > 0 }
            val preis = rest ?: s.kosten?.let { it / s.stueck }?.takeIf { it.isFinite() && it > 0 } ?: s.kurs?.takeIf { it > 0 }
            val wann = (if (s.seit > 0) s.seit else stichzeit).coerceAtMost(jetzt)
            val r = if (preis == null) null else Trading.importPosition(konto, key, s.name.ifBlank { key }, menge, preis, wann, jetzt)
            if (r == null || !r.ok) { offen += FlexBericht.Offen(s.name.ifBlank { key }, menge); continue }
            val vorher = konto.transactions.mapTo(HashSet()) { it.id }
            konto = r.account.copy(transactions = r.account.transactions.map { if (it.id !in vorher) it.copy(via = VIA) else it })
        }

        val unterschiede = accountDifferences(depot, konto)
        return Plan(
            basis = depot, konto = konto, unterschiede = unterschiede,
            buchungen = (konto.transactions.size - depot.transactions.size).coerceAtLeast(0), bekannt = alle.size - neu.size,
            einzahlung = einzahlung, offen = (offen + erg.ohneKurs.map { FlexBericht.Offen(it.first, it.second) }).distinct(), ohneKauf = erg.ohneKauf,
            ungelesen = lese.ungelesen, ohneWechselkurs = lese.ohneWechselkurs, bargeld = b.bargeldEuro, von = b.von, bis = b.bis,
            ohnePositionen = b.positionen == null,
        )
    }

    // stocks, funds and crypto before and after: new, with a different share count, gone.
    fun accountDifferences(vorher: Account, nachher: Account): List<Unterschied> {
        val alt = vorher.positions.filter { it.derivative == null }.associateBy { it.key }
        val neu = nachher.positions.filter { it.derivative == null }.associateBy { it.key }
        val aus = ArrayList<Unterschied>()
        for ((k, p) in neu) {
            val a = alt[k]
            if (a == null) aus += Unterschied(Art.NEU, k, p.name, 0.0, p.qty)
            else if (abs(a.qty - p.qty) > EPS) aus += Unterschied(Art.GEAENDERT, k, p.name, a.qty, p.qty)
        }
        for ((k, a) in alt) if (k !in neu) aus += Unterschied(Art.ENTFAELLT, k, a.name, a.qty, 0.0)
        return aus.sortedWith(compareBy({ it.art.ordinal }, { it.name.lowercase() }))
    }
}
