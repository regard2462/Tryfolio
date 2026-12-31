package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// CSV of all bookings of the account with tax (date, type, value, ISIN, name, shares, price, amount, fee, tax,
// withheld withholding tax, currency). Pattern as Historie078.financialsCsv: semicolon, decimal comma and BOM in German, otherwise comma
// and dot. Amount carries the sign of the effect on the settlement account, fee and tax are positive amounts.
// Withholding tax: imported dividends carry the withheld tax of the file. Only for a foreign ISIN does it count as
// foreign withholding tax (the files do not separate it from German tax), otherwise the column stays empty. The practice portfolio computes
// no foreign withholding tax.
object BuchungenCsv {

    private val DE = listOf("Datum", "Art", "Wert", "ISIN", "Bezeichnung", "Stück", "Kurs", "Betrag", "Gebühr", "Steuer", "Quellensteuer", "Währung")
    private val EN = listOf("Date", "Type", "Symbol", "ISIN", "Description", "Shares", "Price", "Amount", "Fee", "Tax", "Withholding tax", "Currency")

    // Bookings without a money effect (alerts) are not in the file.
    private fun countsMetric(t: Transaction): Boolean = t.type != TxType.ALERT

    fun countOf(account: Account): Int = account.transactions.count(::countsMetric)

    fun kindFor(t: TxType, deutsch: Boolean): String = when (t) {
        TxType.DEPOSIT -> if (deutsch) "Einzahlung" else "Deposit"
        TxType.WITHDRAWAL -> if (deutsch) "Auszahlung" else "Withdrawal"
        TxType.BUY -> if (deutsch) "Kauf" else "Buy"
        TxType.SELL -> if (deutsch) "Verkauf" else "Sell"
        TxType.FEE -> if (deutsch) "Gebühr" else "Fee"
        TxType.INTEREST -> if (deutsch) "Zinsen" else "Interest"
        TxType.KNOCKOUT -> if (deutsch) "Knock-out" else "Knock-out"
        TxType.EXPIRY -> if (deutsch) "Verfall" else "Expiry"
        TxType.DIVIDEND -> if (deutsch) "Dividende" else "Dividend"
        TxType.TAX -> if (deutsch) "Steuer" else "Tax"
        TxType.ALERT -> if (deutsch) "Alarm" else "Alert"
        TxType.PLAN -> if (deutsch) "Sparplan" else "Savings plan"
        TxType.BET -> if (deutsch) "Wette" else "Bet"
        TxType.SPLIT -> if (deutsch) "Aktiensplit" else "Stock split"
        TxType.CFD -> "CFD"
    }

    // Withholding tax retained for a booking, if known (otherwise null)
    fun withholdingTax(t: Transaction, isin: String): Double? {
        if (t.type != TxType.DIVIDEND || !t.via.startsWith("IMPORT") || t.tax == 0.0) return null
        val land = isin.trim().uppercase().take(2)
        if (land.length < 2 || !land.all { it.isLetter() } || land == "DE") return null
        return abs(t.tax)
    }

    private fun fieldOf(s: String, trenner: Char) =
        if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun numberFrom(v: Double, stellen: Int, deutsch: Boolean): String {
        if (!v.isFinite()) return ""
        val s = BigDecimal.valueOf(v).setScale(stellen, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (deutsch) s.replace('.', ',') else s
    }

    // The file, oldest booking first. isin returns the ISIN of a symbol (empty if unknown).
    fun csv(account: Account, isin: (String) -> String, deutsch: Boolean, zone: ZoneId = ZoneId.systemDefault(), bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append((if (deutsch) DE else EN).joinToString(t.toString())).append("\r\n")
        for (b in account.transactions.filter(::countsMetric).sortedBy { it.ts }) {
            val sym = b.symbol.ifBlank { b.key }
            val i = if (sym.isBlank()) "" else isin(sym)
            val qs = withholdingTax(b, i)
            sb.append(
                listOf(
                    Instant.ofEpochMilli(b.ts).atZone(zone).toLocalDate().toString(),
                    kindFor(b.type, deutsch),
                    sym,
                    i,
                    b.title,
                    if (b.qty != 0.0) numberFrom(b.qty, 8, deutsch) else "",
                    if (b.price != 0.0) numberFrom(b.price, 4, deutsch) else "",
                    numberFrom(b.amount, 2, deutsch),
                    if (b.fee != 0.0) numberFrom(abs(b.fee), 2, deutsch) else "",
                    if (b.tax != 0.0 || b.type == TxType.TAX) numberFrom(if (b.type == TxType.TAX && b.tax == 0.0) abs(b.amount) else abs(b.tax), 2, deutsch) else "",
                    qs?.let { numberFrom(it, 2, deutsch) }.orEmpty(),
                    "EUR",
                ).joinToString(t.toString()) { fieldOf(it, t) },
            ).append("\r\n")
        }
        return sb.toString()
    }
}
