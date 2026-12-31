package app.tryfolio.docs

import app.tryfolio.data.Account
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Steuerland
import app.tryfolio.engine.Tax
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.SteuerTexte
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt

// Trade confirmations, account statements and annual tax certificate, only as text in the app, without files.
object Documents {

    // Label of the tax row: in Germany the capital gains tax with Soli, otherwise simply tax
    private fun taxLine(): String =
        if (Steuerland.activeOnes().istDe) S.docTax else SteuerTexte.text(I18n.lang == app.tryfolio.data.Lang.DE, "begriff")


    // Rows are pairs of label and value, totals marks sum rows.
    data class Document(val title: String, val subtitle: String, val lines: List<Pair<String, String>>, val totals: Set<String> = emptySet())

    fun hasDocument(tx: Transaction): Boolean = if (tx.tag == "TRANSFER_IN") false else when (tx.type) {
        TxType.BUY, TxType.SELL, TxType.DIVIDEND, TxType.INTEREST, TxType.KNOCKOUT, TxType.EXPIRY,
        TxType.DEPOSIT, TxType.WITHDRAWAL -> true
        else -> false
    }

    fun title(tx: Transaction): String = S.docTitle(tx.type)

    // Hide account balance: monetary amounts of the documents appear as dots (898); numbers without currency sign (shares, number) stay.
    fun maskedDocument(d: Document, symbol: String): Document {
        fun amountFor(v: String) = v.any { it.isDigit() } && (v.contains(symbol) || v.any { it in "€$£¥₹₩₽" })
        return d.copy(lines = d.lines.map { (k, v) -> k to if (amountFor(v)) "•••• $symbol" else v })
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    // Label of a booking in account statement and confirmation list: for purchase and sale with direction, for derivatives with the
    // underlying (892): "Kauf Tesla Call 380,00 $" instead of "Call 380,00 $" with the sign as the only hint.
    fun itemOf(tx: Transaction): String {
        val basis = S.txTitle(tx.tag, tx.title).ifBlank { S.txLabel(tx.type) }
        val d = tx.derivative
        val mitBasiswert = if (d != null && d.underlyingName.isNotBlank() && !basis.contains(d.underlyingName)) d.underlyingName + " " + basis else basis
        if (tx.tag == "TRANSFER_IN" || (tx.tag != "BUY" && tx.tag != "SELL" && tx.tag != "SELL_OPEN" && tx.tag != "BUY_CLOSE")) return mitBasiswert
        val richtung = if (tx.verkaufteOption) S.shTrade(tx.type == TxType.SELL) else if (tx.type == TxType.BUY) app.tryfolio.i18n.Runde8aTexte.t("dk.kauf") else app.tryfolio.i18n.Runde8aTexte.t("dk.verkauf")
        return "$richtung $mitBasiswert"
    }

    // Total amount from the shown, rounded parts, so that market value plus flat fee gives exactly the charge (893);
    // if the sum differs by more than rounding, the booked amount applies.
    internal fun visibleTotal(kauf: Boolean, tx: Transaction): Double {
        val gebucht = tx.amount - tx.fee
        val kw = round2(tx.qty * tx.price)
        val summe = if (kauf) -(kw + round2(tx.fee)) else kw - round2(tx.tax) - round2(tx.fee)
        return if (kotlin.math.abs(summe - gebucht) <= 0.015) summe else gebucht
    }

    fun lines(tx: Transaction, owner: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        out += S.docCustomer to owner.ifBlank { S.docNoTaxEffect }
        out += S.docDate to Fmt.dateTime(tx.ts)
        out += S.docNumber to tx.id.takeLast(12).uppercase()
        if (tx.tag == "TRANSFER_IN") {
            out += S.docTradeType to S.docTransferIn
            out += S.security to tx.title
            if (tx.symbol.isNotBlank()) out += S.docSymbol to tx.symbol
            out += S.piecesLabel to Fmt.qty(tx.qty)
            out += S.importPrice to Fmt.priceAtTradeDay(tx.price, tx.ts)
            out += S.importCostBasis to Fmt.moneyAtTradeDay(tx.qty * tx.price, tx.ts)
            out += S.importDate to Fmt.date(tx.ts)
            out += S.docCredit to S.docNoCashFlow
            return out
        }
        when (tx.type) {
            TxType.BUY, TxType.SELL -> {
                // Sold options: sale to open and buyback (0.77)
                out += S.docTradeType to when {
                    tx.verkaufteOption -> S.shTrade(tx.type == TxType.SELL)
                    tx.type == TxType.BUY -> S.buy
                    else -> S.sell
                }
                out += S.security to tx.title
                // Government bonds carry an internal identifier: it is not shown as a symbol (893)
                if (tx.symbol.isNotBlank() && !app.tryfolio.market.Symbols.isBondSymbol(tx.symbol)) out += S.docSymbol to tx.symbol
                out += S.piecesLabel to Fmt.qty(tx.qty)
                out += S.docExecutionPrice to Fmt.priceAtTradeDay(tx.price, tx.ts)
                out += S.docMarketValue to Fmt.moneyAtTradeDay(tx.qty * tx.price, tx.ts)
                if (tx.fee > 0) out += S.fee to Fmt.moneyAtTradeDay(-tx.fee, tx.ts)
                if (tx.schliesst) out += S.docRealized to Fmt.signedEuro(app.tryfolio.engine.VerkaufTagKurs.realizedVolatility(tx))
                if (tx.tax != 0.0 && (tx.type == TxType.SELL || tx.verkaufteOption)) out += taxLine() to Fmt.moneyAtTradeDay(-tx.tax, tx.ts)
                out += S.venue to S.docVenueValue
                out += if (tx.type == TxType.BUY) S.docDebit to Fmt.moneyAtTradeDay(if (tx.verkaufteOption) tx.amount - tx.fee else visibleTotal(true, tx), tx.ts)
                else S.docCredit to Fmt.moneyAtTradeDay(if (tx.verkaufteOption) tx.amount - tx.fee else visibleTotal(false, tx), tx.ts)
            }
            TxType.DIVIDEND -> {
                out += S.security to tx.title
                out += S.piecesLabel to Fmt.qty(tx.qty)
                out += S.docDividendPerShare to Fmt.priceAtTradeDay(tx.price, tx.ts)
                out += S.docGross to Fmt.moneyAtTradeDay(tx.amount + tx.tax, tx.ts)
                if (tx.tax > 0) out += taxLine() to Fmt.moneyAtTradeDay(-tx.tax, tx.ts)
                out += S.docCredit to Fmt.moneyAtTradeDay(tx.amount, tx.ts)
            }
            TxType.INTEREST -> {
                out += S.widgetZeitraum to S.docUntil(Fmt.date(tx.ts))
                out += S.docInterestGross to Fmt.moneyAtTradeDay(tx.amount + tx.tax, tx.ts)
                if (tx.tax > 0) out += taxLine() to Fmt.moneyAtTradeDay(-tx.tax, tx.ts)
                out += S.docCredit to Fmt.moneyAtTradeDay(tx.amount, tx.ts)
            }
            TxType.KNOCKOUT, TxType.EXPIRY -> {
                out += S.product to tx.title
                out += S.piecesLabel to Fmt.qty(tx.qty)
                // Sold option: the seller pays the intrinsic value, a tax refund reduces the charge
                out += (if (tx.verkaufteOption) S.shAusgleichJeStueck else S.docRefundPerPiece) to Fmt.priceAtTradeDay(tx.price, tx.ts)
                if (tx.realized != 0.0) out += S.docRealized to Fmt.signedEuro(app.tryfolio.engine.VerkaufTagKurs.realizedVolatility(tx))
                if (tx.tax > 0 || (tx.verkaufteOption && tx.tax != 0.0)) out += taxLine() to Fmt.moneyAtTradeDay(-tx.tax, tx.ts)
                out += (if (tx.amount < 0) S.docDebit else S.docCredit) to Fmt.moneyAtTradeDay(tx.amount, tx.ts)
            }
            TxType.DEPOSIT -> out += S.docCredit to Fmt.moneyAtTradeDay(tx.amount, tx.ts)
            TxType.WITHDRAWAL -> {
                out += S.docDebit to Fmt.moneyAtTradeDay(tx.amount, tx.ts)
                out += S.docRecipient to S.referenceAccount
            }
            else -> {}
        }
        if (tx.note.isNotBlank() && tx.type != TxType.FEE && tx.type != TxType.PLAN) out += S.notiz to tx.note
        return out
    }

    fun settlement(tx: Transaction, owner: String): Document =
        Document(title(tx), "${tx.title.ifBlank { S.txTitle(tx.tag, tx.title) }}  ${Fmt.dateTime(tx.ts)}", lines(tx, owner), setOf(S.docCredit, S.docDebit))

    // All bookings of a month with opening and closing balance.
    fun statement(account: Account, year: Int, month: Int, owner: String): Document {
        val zone = java.time.ZoneId.systemDefault()
        fun ym(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(zone).let { it.year * 100 + it.monthValue }
        val key = year * 100 + month
        val sorted = account.transactions.sortedBy { it.ts }
        val before = sorted.filter { ym(it.ts) < key }.sumOf { it.amount }
        val inMonth = sorted.filter { ym(it.ts) == key }
        val out = mutableListOf<Pair<String, String>>()
        // [0.90] Every booking with the rate of its day, the balance with the rate of the day it applies to (end of the previous month,
        // month end; in the current month today's rate). In a foreign currency the exchange rate change of the cash balance thus shows
        // as the difference between opening balance plus bookings and closing balance.
        val anfangTag = java.time.YearMonth.of(year, month).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val endeTag = java.time.YearMonth.of(year, month).plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        out += S.docOpening to Fmt.moneyAtTradeDay(before, anfangTag)
        for (t in inMonth) {
            if (t.amount == 0.0) continue
            val title = itemOf(t)
            out += "${Fmt.date(t.ts)}  $title" to Fmt.moneyAtTradeDay(t.amount, t.ts)
        }
        out += S.docClosing to Fmt.moneyAtTradeDay(before + inMonth.sumOf { it.amount }, endeTag)
        val label = Fmt.monthYear(java.time.YearMonth.of(year, month))
        return Document(S.statementTitle(label), owner.ifBlank { S.docNoTaxEffect }, out, setOf(S.docOpening, S.docClosing))
    }

    fun taxCertificate(account: Account, year: Int, allowance: Double, owner: String): Document {
        val zone = java.time.ZoneId.systemDefault()
        val inYear = account.transactions.filter { java.time.Instant.ofEpochMilli(it.ts).atZone(zone).year == year }
        // Sold options are shown separately: premiums on inflow, buyback and settlement at expiry as negative income
        val gainsSell = inYear.filter { it.schliesst && !it.verkaufteOption }.sumOf { it.realized }
        val stillhalter = inYear.filter { it.verkaufteOption }.sumOf { -it.bestandsDelta * it.price }
        val dividends = inYear.filter { it.type == TxType.DIVIDEND }.sumOf { it.amount + it.tax }
        val interest = inYear.filter { it.type == TxType.INTEREST }.sumOf { it.amount + it.tax }
        val taxPaid = inYear.sumOf { it.tax }
        val t: TaxState = account.tax
        return Document(
            S.taxCertificateTitle(year), owner.ifBlank { S.docNoTaxEffect },
            listOfNotNull(
                S.docTaxYear to year.toString(),
                // The annual tax certificate exists only for Germany and is in euros
                S.docRealizedGains to Fmt.fixedSignedEuro(gainsSell),
                if (inYear.any { it.verkaufteOption }) S.shStillhalterErtraege to Fmt.fixedSignedEuro(stillhalter) else null,
                S.docDividendsGross to Fmt.fixedEuro(dividends),
                S.docInterestGross to Fmt.fixedEuro(interest),
                S.allowanceTitle to Fmt.fixedEuro(allowance),
                S.docAllowanceUsed to Fmt.fixedEuro(if (t.year == year) t.allowanceUsed else 0.0),
                if (t.year == year) S.docLossPotStocks to Fmt.fixedEuro(t.lossPotStocks) else null,
                if (t.year == year) S.docLossPotGeneral to Fmt.fixedEuro(t.lossPotGeneral) else null,
                S.docTaxWithheld to Fmt.fixedEuro(taxPaid),
                S.taxRate to Fmt.pct(Tax.RATE * 100, 3),
            ),
            setOf(S.docTaxWithheld),
        )
    }
}
