package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.data.TaxState
import app.tryfolio.market.Symbols
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import kotlin.math.abs

// Transaction export of Trade Republic as CSV (app > Profil (profile) > Abrechnungen (statements) > Transaktionsexport (transaction export)).
// Columns include: category, type, symbol (ISIN, for crypto the ticker), shares with sign, price,
// amount (money effect without fee and tax), fee, tax (negative = paid), currency.
// Calculation with average cost as in the practice portfolio. The file does not leave the device.
object TradeRepublicImport {

    // Prefix for securities without a price at Yahoo, e.g. real derivatives. They are valued at the trade price.
    const val OHNE_KURS = "~"

    data class Zeile(
        val zeit: Long,
        val kategorie: String,
        val typ: String,
        val klasse: String,
        val name: String,
        val symbol: String,
        val stueck: Double?,
        val preis: Double?,
        val betrag: Double,
        val gebuehr: Double,
        val steuer: Double,
        val text: String,
        val id: String,
    )

    data class Ergebnis(
        val konto: Account,
        // Name of the broker.
        val quelle: String = "Trade Republic",
        // Not adopted into the portfolio: name and units.
        val ohneKurs: List<Pair<String, Double>>,
        // Names of sales without a preceding buy in the file, then the export is incomplete.
        val ohneKauf: Set<String>,
        val zeilen: Int,
        val von: Long,
        val bis: Long,
        // Rows that could not be read (unknown transaction type, no date), with some examples.
        val ungelesen: Int = 0,
        val ungelesenBeispiele: List<String> = emptyList(),
        // Rows in foreign currency without exchange rate whose amount is adopted unchanged.
        val ohneWechselkurs: Int = 0,
        // Rows of the file that are already in the portfolio as transactions (the same export a second time or a longer period).
        val bekannt: Int = 0,
        // The portfolio after merging, if rows of the file are already in the portfolio: only the new rows are added,
        // sales are offset against the holdings of the portfolio. Otherwise null, then Zusammenfuehren.konten merges the accounts.
        val ergaenzung: Account? = null,
        // Transactions beyond the maximum number the app holds; the oldest would be dropped at the next transaction.
        val ueberGrenze: Int = 0,
        // The structure of this file is not substantiated against a real export.
        val ungeprueft: Boolean = false,
        // Recalculates the preview for a later state of the portfolio (between preview and confirmation something may have been booked).
        val neuRechnen: ((Account) -> Ergebnis)? = null,
    )

    fun recognize(text: String): Boolean {
        val kopf = text.trimStart('\uFEFF').lineSequence().firstOrNull().orEmpty().lowercase()
        return "datetime" in kopf && "category" in kopf && "asset_class" in kopf && "shares" in kopf && "amount" in kopf
    }

    // Fields may contain double quotes, commas and line breaks.
    fun csv(text: String, trenner: Char = ','): List<List<String>> {
        val zeilen = ArrayList<List<String>>()
        var feld = StringBuilder()
        var zeile = ArrayList<String>()
        var inZitat = false
        var i = 0
        val t = text.trimStart('\uFEFF')
        while (i < t.length) {
            val c = t[i]
            when {
                inZitat && c == '"' && i + 1 < t.length && t[i + 1] == '"' -> { feld.append('"'); i++ }
                c == '"' -> inZitat = !inZitat
                !inZitat && c == trenner -> { zeile += feld.toString(); feld = StringBuilder() }
                !inZitat && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                    zeile += feld.toString(); feld = StringBuilder()
                    if (zeile.any { it.isNotEmpty() }) zeilen += zeile
                    zeile = ArrayList()
                }
                else -> feld.append(c)
            }
            i++
        }
        if (feld.isNotEmpty() || zeile.isNotEmpty()) { zeile += feld.toString(); if (zeile.any { it.isNotEmpty() }) zeilen += zeile }
        return zeilen
    }

    private fun timeOf(s: String, datum: String): Long =
        runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDate.parse(datum).toEpochDay() * 86_400_000L + 12 * 3_600_000L }.getOrDefault(0L)

    // Oldest first.
    fun readFrom(text: String): List<Zeile> {
        val alle = csv(text)
        if (alle.isEmpty()) return emptyList()
        val kopf = alle[0].map { it.trim().lowercase() }
        fun idx(n: String) = kopf.indexOf(n)
        val iZeit = idx("datetime"); val iDatum = idx("date"); val iKat = idx("category"); val iTyp = idx("type")
        val iKlasse = idx("asset_class"); val iName = idx("name"); val iSym = idx("symbol"); val iStueck = idx("shares")
        val iPreis = idx("price"); val iBetrag = idx("amount"); val iGeb = idx("fee"); val iSteuer = idx("tax")
        val iText = idx("description"); val iId = idx("transaction_id")
        fun List<String>.f(i: Int) = if (i in indices) this[i].trim() else ""
        fun numberFrom(s: String) = s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        return alle.drop(1).mapIndexed { n, r ->
            Zeile(
                zeit = timeOf(r.f(iZeit), r.f(iDatum)), kategorie = r.f(iKat).uppercase(), typ = r.f(iTyp).uppercase(),
                klasse = r.f(iKlasse).uppercase(), name = r.f(iName), symbol = r.f(iSym),
                stueck = numberFrom(r.f(iStueck)), preis = numberFrom(r.f(iPreis)), betrag = numberFrom(r.f(iBetrag)) ?: 0.0,
                gebuehr = numberFrom(r.f(iGeb)) ?: 0.0, steuer = numberFrom(r.f(iSteuer)) ?: 0.0, text = r.f(iText),
                id = r.f(iId).ifBlank { "z$n" },
            )
        }.sortedBy { it.zeit }
    }

    // „ETH“ stays, „XF000ETH0019“ becomes „ETH“, „XF00MELANIA2“ becomes „MELANIA“.
    fun cryptoTicker(symbol: String): String =
        Regex("^XF0*([A-Z]+)\\d*$").matchEntire(symbol.uppercase())?.groupValues?.get(1) ?: symbol.uppercase()

    // ISIN of stocks and funds, ticker of crypto.
    fun needsMapping(zeilen: List<Zeile>): Map<String, String> =
        zeilen.filter { it.symbol.isNotBlank() && (it.klasse == "STOCK" || it.klasse == "FUND" || it.klasse == "CRYPTO") }
            .associate { (if (it.klasse == "CRYPTO") cryptoTicker(it.symbol) else it.symbol) to it.klasse }

    // Preview for the portfolio konto: the result of the whole file and, if rows of the file are already in the portfolio
    // as transactions, the portfolio with only the new rows (ergaenzung).
    fun previewOf(zeilen: List<Zeile>, kuerzel: Map<String, String>, depot: Account, jetzt: Long, quelle: String = "Trade Republic", praefix: String = "tr"): Ergebnis {
        val voll = accountOf(zeilen, kuerzel, depot, jetzt, quelle, praefix)
        val ids = depot.transactions.mapTo(HashSet()) { it.id }
        fun knownFor(z: Zeile) = "$praefix-${z.id}" in ids || "$praefix-${z.id}-g" in ids
        val schon = zeilen.count { knownFor(it) }
        val ergaenzung = if (schon == 0) null else accountOf(zeilen.filterNot { knownFor(it) }, kuerzel, depot, jetzt, quelle, praefix, vorhanden = depot).konto
        // Largest number of transactions that can arise: the replaced or the merged portfolio
        val groesste = maxOf(voll.konto.transactions.size, ergaenzung?.transactions?.size ?: (depot.transactions.size + voll.konto.transactions.size))
        return voll.copy(neuRechnen = { d -> previewOf(zeilen, kuerzel, d, System.currentTimeMillis(), quelle, praefix) }, bekannt = schon, ergaenzung = ergaenzung, ueberGrenze = (groesste - Trading.MAX_BUCHUNGEN).coerceAtLeast(0))
    }

    // Tax pots from the adopted operations: gains and losses of the sales (FIFO, after fees and
    // partial exemption) and income run in the order of their time through the app's offsetting (stock losses
    // only against stock gains, everything else into the general pot). The tax allowance is not known from the file
    // and remains untouched. The withheld taxes of the current year come from the transactions themselves.
    // ereignisse: ((time, amount, kind), crypto gain within one year or null)
    internal fun taxPots(ereignisse: List<Pair<Triple<Long, Double, AssetType?>, Double?>>, tx: List<Transaction>, jetzt: Long): TaxState {
        var st = TaxState(year = Tax.yearOf(ereignisse.firstOrNull()?.first?.first ?: jetzt))
        for ((e, privat) in ereignisse) {
            val (ts, betrag, art) = e
            if (privat != null) {
                st = Tax.forYear(st, ts)
                st = st.copy(privateGains = st.privateGains + privat)
                continue
            }
            val kind = if (art == AssetType.STOCK) Tax.Kind.STOCK else Tax.Kind.GENERAL
            st = Tax.apply(st, betrag, kind, 0.0, ts).state
        }
        st = Tax.forYear(st, jetzt)
        val jahr = Tax.yearOf(jetzt)
        // Withheld taxes: for sales, dividends and interest in the field tax, otherwise as a tax transaction
        val gezahlt = tx.filter { Tax.yearOf(it.ts) == jahr }.sumOf { if (it.type == TxType.TAX) -it.amount else it.tax }
        return st.copy(taxPaid = maxOf(0.0, gezahlt))
    }

    // kuerzel: Yahoo ticker per ISIN or crypto ticker, without an entry the security counts as without price.
    // behalten: watchlist, alarms and saved items of the current portfolio.
    // vorhanden: the portfolio the rows are added to; then the result is the finished merged portfolio (holdings,
    // balance and transactions of the portfolio plus the rows).
    fun accountOf(zeilen: List<Zeile>, kuerzel: Map<String, String>, behalten: Account, jetzt: Long, quelle: String = "Trade Republic", praefix: String = "tr", vorhanden: Account? = null): Ergebnis {
        val via = "IMPORT_" + praefix.uppercase()
        data class Bestand(var stueck: Double = 0.0, var kosten: Double = 0.0, var name: String = "", var symbol: String = "", var seit: Long = 0L, val lots: MutableList<Lot> = ArrayList())
        val bestand = LinkedHashMap<String, Bestand>()
        val tx = ArrayList<Transaction>()
        var cash = 0.0
        var eingezahlt = 0.0
        var ausgezahlt = 0.0
        val ohneKauf = LinkedHashSet<String>()
        // Exercise (units out) and redemption (money in) of a derivative are in two rows.
        val ausuebung = HashMap<String, Int>()

        fun appSymbol(z: Zeile): String {
            if (z.symbol.isBlank()) return ""
            val k = if (z.klasse == "CRYPTO") cryptoTicker(z.symbol) else z.symbol
            return kuerzel[k] ?: (OHNE_KURS + z.symbol)
        }
        fun keyOf(z: Zeile) = z.symbol.ifBlank { z.name }

        // Holdings of the portfolio as the starting point, so that sales are calculated against the real cost basis.
        val vorBestand = HashSet<String>()
        if (vorhanden != null) {
            val schluesselJeSymbol = zeilen.filter { it.symbol.isNotBlank() }.associate { appSymbol(it) to keyOf(it) }
            for (p in vorhanden.positions) {
                if (p.derivative != null) continue
                val k = schluesselJeSymbol[p.key] ?: continue
                bestand[k] = Bestand(p.qty, p.invested, p.name, p.symbol, p.openedAt, ArrayList(Posten.von(p)))
                vorBestand += k
            }
        }

        // Events for the tax pots: time, amount after fees, kind of pot, partial exemption; crypto separately.
        class Ereignis(val ts: Long, val betrag: Double, val art: AssetType?, val quote: Double, val privat: Double? = null)
        val ereignisse = ArrayList<Ereignis>()
        fun kindOf(z: Zeile): AssetType? {
            if (z.klasse == "DERIVATIVE") return null
            if (z.klasse == "CRYPTO") return AssetType.CRYPTO
            if (z.klasse == "FUND") return AssetType.ETF
            val sym = appSymbol(z)
            return if (sym.startsWith(OHNE_KURS) || sym.isBlank()) { if (z.klasse == "FUND") AssetType.ETF else AssetType.STOCK } else Symbols.typeOf(sym)
        }
        val tauschTeile = HashMap<String, List<Lot>>()

        fun purchaseOf(z: Zeile, stueck: Double, preis: Double, betrag: Double, tag: String, eigene: List<Lot>? = null) {
            val b = bestand.getOrPut(keyOf(z)) { Bestand() }
            if (b.stueck <= 1e-12) { b.seit = z.zeit; b.lots.clear() }
            b.stueck += stueck; b.kosten += stueck * preis; b.name = z.name.ifBlank { b.name }; b.symbol = appSymbol(z)
            if (eigene != null) b.lots += eigene else b.lots += Lot(stueck, preis, z.zeit, -z.gebuehr)
            b.lots.sortBy { it.ts }
            tx += Transaction(
                id = "$praefix-" + z.id, ts = z.zeit, type = TxType.BUY, title = z.name, amount = betrag, qty = stueck, price = preis,
                symbol = b.symbol, key = keyOf(z), fee = -z.gebuehr, tag = tag, via = via,
            )
        }

        // zumEinstand: transfer and exchange, the units leave at the cost basis of the oldest lots without gain or loss.
        fun saleOf(z: Zeile, stueck: Double, preis0: Double, betrag: Double, typ: TxType, tag: String, zumEinstand: Boolean = false) {
            val b = bestand.getOrPut(keyOf(z)) { Bestand(name = z.name, symbol = appSymbol(z), seit = z.zeit) }
            // If the buy is missing in the file, the missing part counts as booked in at the sale price.
            if (stueck > b.stueck + 1e-9) {
                ohneKauf += z.name.ifBlank { z.symbol }
                val fehlt = stueck - b.stueck
                b.kosten += fehlt * preis0; b.stueck += fehlt
                b.lots += Lot(fehlt, preis0, 0L)
                b.lots.sortBy { it.ts }
            }
            // Sale by FIFO: the units bought first leave first (important for tax)
            val ab = Posten.lotRemoval(b.lots, stueck)
            val preis = if (zumEinstand) (if (stueck > 0) ab.kosten / stueck else 0.0) else preis0
            b.stueck -= stueck; b.kosten -= ab.kosten
            b.lots.clear(); b.lots += ab.rest
            if (b.stueck < 1e-9) { b.stueck = 0.0; b.kosten = 0.0; b.lots.clear() }
            tauschTeile[z.id] = ab.teile
            val ergebnis = stueck * preis - ab.kosten
            tx += Transaction(
                id = "$praefix-" + z.id, ts = z.zeit, type = typ, title = z.name.ifBlank { b.name }, amount = betrag + z.steuer, qty = stueck, price = preis,
                symbol = b.symbol.ifBlank { appSymbol(z) }, key = keyOf(z), tax = -z.steuer, realized = ergebnis,
                fee = -z.gebuehr, tag = tag, via = via, closedAt = if (typ == TxType.SELL) 0L else z.zeit,
            )
            if (tag == "SELL") {
                val art = kindOf(z)
                if (art == AssetType.CRYPTO) {
                    val kurz = ab.teile.filter { !Trading.isOverOneYear(it.ts, z.zeit) }
                    ereignisse += Ereignis(z.zeit, 0.0, art, 0.0, kurz.sumOf { it.qty * (preis - it.price) - it.fee } + z.gebuehr * (if (stueck > 0) kurz.sumOf { it.qty } / stueck else 0.0))
                } else {
                    val quote = if (art == AssetType.ETF) Trading.partialExemption(b.symbol, z.name, art) else 0.0
                    ereignisse += Ereignis(z.zeit, ergebnis - ab.gebuehren + z.gebuehr, art, quote)
                }
            }
        }

        fun feeEntry(z: Zeile) {
            if (z.gebuehr == 0.0) return
            tx += Transaction(id = "$praefix-" + z.id + "-g", ts = z.zeit, type = TxType.FEE, title = z.name.ifBlank { z.typ }, amount = z.gebuehr, tag = "FEE", note = z.symbol, via = via)
        }

        // Exchange (EXCHANGE): transfer the cost basis of the outgoing units to the new ones. The new units are processed after
        // all outgoing ones of the same day, even if they are further up in the file.
        val tausch = zeilen.filter { it.typ == "EXCHANGE" }.groupBy { it.zeit / 86_400_000L }
        val tauschEnde = tausch.mapValues { (_, g) -> g.filter { (it.stueck ?: 0.0) < 0 }.maxOfOrNull { it.zeit } ?: 0L }
        val geordnet = zeilen.sortedWith(compareBy({ z ->
            if (z.typ == "EXCHANGE" && (z.stueck ?: 0.0) > 0) maxOf(z.zeit, tauschEnde[z.zeit / 86_400_000L] ?: 0L) else z.zeit
        }, { z -> if (z.typ == "EXCHANGE" && (z.stueck ?: 0.0) > 0) 1 else 0 }))

        for (z in geordnet) {
            cash += z.betrag + z.gebuehr + z.steuer
            // Dividends, distributions and transactions of category CASH state the share count they refer to,
            // but move no units.
            val ertrag = "DIVIDEND" in z.typ || "DISTRIBUTION" in z.typ || z.kategorie == "DIVIDEND" || z.kategorie == "CASH"
            val s = if (ertrag) 0.0 else z.stueck ?: 0.0
            when {
                // Also savings plan and Saveback.
                s > 0 && z.preis != null && z.betrag < 0 -> { purchaseOf(z, s, z.preis, z.betrag, "BUY"); feeEntry(z) }
                s < 0 && z.preis != null && z.betrag >= 0 -> { saleOf(z, -s, z.preis, z.betrag, TxType.SELL, "SELL"); feeEntry(z) }
                // Exercise or maturity of a derivative: units out, the money follows with TILG.
                z.typ == "WARRANT_EXERCISE" && s < 0 -> {
                    saleOf(z, -s, 0.0, 0.0, TxType.EXPIRY, "EXPIRY_WORTHLESS")
                    ausuebung[keyOf(z)] = tx.lastIndex
                }
                z.typ == "TILG" -> {
                    val i = ausuebung.remove(keyOf(z))
                    if (i != null) {
                        val alt = tx[i]
                        val preis = if (alt.qty > 0) z.betrag / alt.qty else 0.0
                        tx[i] = alt.copy(amount = alt.amount + z.betrag + z.steuer, price = preis, realized = alt.realized + z.betrag, tag = if (z.betrag > 0) "EXPIRY" else alt.tag)
                    } else tx += Transaction(id = "$praefix-" + z.id, ts = z.zeit, type = TxType.EXPIRY, title = z.name, amount = z.betrag + z.steuer,
                        symbol = appSymbol(z), key = keyOf(z), tag = "EXPIRY", via = via, tax = -z.steuer)
                    feeEntry(z)
                }
                z.typ == "EXCHANGE" && s != 0.0 -> {
                    val gruppe = tausch[z.zeit / 86_400_000L].orEmpty()
                    if (s < 0) {
                        saleOf(z, -s, 0.0, 0.0, TxType.SELL, "EXCHANGE_OUT", zumEinstand = true)
                    } else {
                        // Cost basis of the outgoing units of the same group, distributed over the incoming ones.
                        val ab = gruppe.filter { (it.stueck ?: 0.0) < 0 }
                        val kosten = tx.filter { t -> t.tag == "EXCHANGE_OUT" && ab.any { "$praefix-" + it.id == t.id } }.sumOf { it.qty * it.price }
                        val zu = gruppe.filter { (it.stueck ?: 0.0) > 0 }.sumOf { it.stueck ?: 0.0 }
                        val preis = if (zu > 0) kosten * (s / zu) / s else 0.0
                        // The purchase lots of the outgoing units pass with their date to the new units
                        val teile = ab.flatMap { tauschTeile[it.id].orEmpty() }
                        val abMenge = teile.sumOf { it.qty }
                        val lots = if (abMenge > 0 && zu > 0) teile.map { Lot(it.qty * s / abMenge, it.price * abMenge / zu, it.ts, it.fee * s / zu) } else null
                        purchaseOf(z, s, preis, 0.0, "EXCHANGE_IN", lots)
                    }
                }
                // Delivery with cost price (Portfolio Performance, Parqet, template): units without money movement at the stated price.
                z.typ == "EINLIEFERUNG" && s > 0 -> { purchaseOf(z, s, z.preis ?: 0.0, 0.0, "CORPORATE"); feeEntry(z) }
                // Transfer to another portfolio: units leave at cost basis, without gain or loss.
                z.typ == "TRANSFER_OUT" && s < 0 -> {
                    saleOf(z, -s, 0.0, 0.0, TxType.SELL, "TRANSFER_OUT", zumEinstand = true)
                }
                // Other corporate actions such as split or bonus shares: units without money.
                s > 0 -> purchaseOf(z, s, if (z.betrag < 0) -z.betrag / s else 0.0, z.betrag, "CORPORATE")
                s < 0 -> saleOf(z, -s, if (z.betrag > 0) z.betrag / -s else 0.0, z.betrag, TxType.SELL, "CORPORATE")
                else -> {
                    val typ = when {
                        "DIVIDEND" in z.typ || "DISTRIBUTION" in z.typ || z.kategorie == "DIVIDEND" -> TxType.DIVIDEND
                        // Cashback and bonuses are income, not a deposit by the user
                        "INTEREST" in z.typ || "CASHBACK" in z.typ || "REFERRAL" in z.typ -> TxType.INTEREST
                        "TAX" in z.typ -> TxType.TAX
                        // Only tax without amount (Vorabpauschale): the money has already been debited, the transaction must be there for it
                        z.betrag == 0.0 && z.steuer != 0.0 && "FEE" !in z.typ -> TxType.TAX
                        "FEE" in z.typ && z.betrag == 0.0 -> null
                        "FEE" in z.typ -> TxType.FEE
                        z.betrag > 0 -> TxType.DEPOSIT
                        z.betrag < 0 -> TxType.WITHDRAWAL
                        else -> null
                    }
                    val wirkung = z.betrag + z.steuer
                    if (typ != null && (wirkung != 0.0 || typ == TxType.TAX && z.steuer != 0.0)) {
                        if (typ == TxType.DIVIDEND || typ == TxType.INTEREST) {
                            val art = if (typ == TxType.DIVIDEND) kindOf(z) else null
                            val quote = if (art == AssetType.ETF) Trading.partialExemption(appSymbol(z), z.name, art) else 0.0
                            if (z.betrag > 0 && art != AssetType.CRYPTO) ereignisse += Ereignis(z.zeit, z.betrag, null, quote)
                        }
                        if (typ == TxType.DEPOSIT) eingezahlt += z.betrag
                        if (typ == TxType.WITHDRAWAL) ausgezahlt += -z.betrag
                        tx += Transaction(
                            id = "$praefix-" + z.id, ts = z.zeit, type = typ, title = z.name.ifBlank { z.typ }, amount = wirkung,
                            symbol = if (typ == TxType.DIVIDEND) appSymbol(z) else "", key = if (typ == TxType.DIVIDEND) keyOf(z) else "",
                            tax = -z.steuer, qty = if (typ == TxType.DIVIDEND) (z.stueck ?: 0.0) else 0.0,
                            tag = when (typ) { TxType.DEPOSIT -> "DEPOSIT"; TxType.WITHDRAWAL -> "WITHDRAWAL"; TxType.INTEREST -> "INTEREST"; TxType.DIVIDEND -> "DIVIDEND"; TxType.FEE -> "FEE"; else -> "" },
                            via = via,
                        )
                    }
                    feeEntry(z)
                }
            }
        }

        val positionen = ArrayList<Position>()
        val ohneKurs = ArrayList<Pair<String, Double>>()
        for ((k, b) in bestand) {
            if (b.stueck <= 1e-9) continue
            if (b.symbol.isBlank() || b.symbol.startsWith(OHNE_KURS)) { ohneKurs += b.name.ifBlank { k } to b.stueck; continue }
            // After an exchange several ISINs can fall on the same ticker.
            val schonDa = positionen.indexOfFirst { it.key == b.symbol }
            if (schonDa >= 0) {
                val p = positionen[schonDa]
                val menge = p.qty + b.stueck
                positionen[schonDa] = p.copy(qty = menge, avgPrice = (p.invested + b.kosten) / menge, openedAt = minOf(p.openedAt, b.seit),
                    lots = (p.lots + b.lots).sortedBy { it.ts })
            } else positionen += Position(b.symbol, b.name, b.symbol, b.stueck, b.kosten / b.stueck, b.seit, importedAt = jetzt, lots = b.lots.toList())
        }
        // Without a price the ISIN remains the key.
        val buchungen = tx.map { t -> if (t.symbol.isNotBlank() && !t.symbol.startsWith(OHNE_KURS)) t.copy(key = t.symbol) else t }
        val konto = Account(
            cash = Math.round(cash * 100) / 100.0, deposited = eingezahlt, withdrawn = ausgezahlt, positions = positionen,
            transactions = buchungen.sortedBy { it.ts }, createdAt = zeilen.firstOrNull()?.zeit ?: jetzt,
            lastMaintainDay = jetzt / 86_400_000L, lastInterestDay = jetzt / 86_400_000L,
            tax = taxPots(ereignisse.sortedBy { it.ts }.map { Triple(it.ts, it.betrag * (1.0 - it.quote), it.art) to it.privat }, tx, jetzt),
            ersteListe = behalten.ersteListe, ersteListeName = behalten.ersteListeName, ersteListeGewichte = behalten.ersteListeGewichte, ersteListeHebel = behalten.ersteListeHebel, ersteListeId = behalten.ersteListeId, weitereListen = behalten.weitereListen, watchMeta = behalten.watchMeta, alerts = behalten.alerts,
        )
        val ergebnis = Ergebnis(konto, quelle, ohneKurs, ohneKauf, zeilen.size, zeilen.minOfOrNull { it.zeit } ?: 0L, zeilen.maxOfOrNull { it.zeit } ?: 0L)
        if (vorhanden == null) return ergebnis
        // Add to the portfolio: positions whose holdings the rows change replace the old state; otherwise everything stays.
        val pos = ArrayList(vorhanden.positions)
        for (np in positionen) {
            val i = pos.indexOfFirst { it.key == np.key }
            if (i < 0) { pos += np; continue }
            val alt = pos[i]
            if (abs(alt.qty - np.qty) < 1e-9 && abs(alt.avgPrice - np.avgPrice) < 1e-9) continue
            pos[i] = alt.copy(qty = np.qty, avgPrice = np.avgPrice, openedAt = minOf(alt.openedAt, np.openedAt), lots = np.lots)
        }
        // Fully sold positions of the portfolio disappear
        for (k in vorBestand) {
            val b = bestand[k] ?: continue
            if (b.stueck <= 1e-9) pos.removeAll { it.key == b.symbol && it.derivative == null }
        }
        val gesamt = vorhanden.copy(
            cash = Math.round((vorhanden.cash + cash) * 100) / 100.0, deposited = vorhanden.deposited + eingezahlt,
            withdrawn = vorhanden.withdrawn + ausgezahlt, positions = pos,
            transactions = (vorhanden.transactions + buchungen).sortedBy { it.ts },
            createdAt = listOf(vorhanden.createdAt, konto.createdAt).filter { it > 0 }.minOrNull() ?: 0L,
            tax = Zusammenfuehren.taxOf(vorhanden.tax, konto.tax),
        )
        return ergebnis.copy(konto = gesamt)
    }
}
