package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Bookings for Portfolio Performance (https://www.portfolio-performance.info) as a CSV file for File > Import >
// CSV files with the type „Kontoumsätze“ (account transactions). Columns and booking types are named as in Portfolio Performance (German or
// English like the app), so that the import recognizes them without mapping. German with semicolon and decimal comma, English
// with comma and decimal point, as Portfolio Performance suggests there.
// Deposits, withdrawals and bets become deposits and removals; bets have no security. The fee of an
// order is its own booking at the same time in the app and is here in „Gebühren“ (fees); „Wert“ (value) is the amount on the
// account. Knock-out and expiry are sales at residual value, also at zero. Taken-over positions (import without money)
// become deposit and purchase at cost basis, so that holdings and account are correct. Portfolio Performance recognizes the security by
// ISIN and Yahoo ticker; derivatives have no ISIN and appear with their name. Sold options (0.77) appear as
// sale to open with negative holdings, buyback and expiry as purchase; taxes on them as their own row.
object PortfolioPerformance {

    private val SPALTEN_DE = listOf("Datum", "Uhrzeit", "Typ", "Wert", "Buchungswährung", "Stück", "ISIN", "Ticker-Symbol", "Wertpapiername", "Gebühren", "Steuern", "Notiz")
    private val SPALTEN_EN = listOf("Date", "Time", "Type", "Value", "Transaction Currency", "Shares", "ISIN", "Ticker Symbol", "Security Name", "Fees", "Taxes", "Note")

    private enum class Typ(val de: String, val en: String) {
        EINLAGE("Einlage", "Deposit"),
        ENTNAHME("Entnahme", "Withdrawal"),
        KAUF("Kauf", "Buy"),
        VERKAUF("Verkauf", "Sell"),
        DIVIDENDE("Dividende", "Dividend"),
        ZINSEN("Zinsen", "Interest"),
        GEBUEHREN("Gebühren", "Fees"),
        ZINSBELASTUNG("Zinsbelastung", "Interest Charge"),
        GEBUEHRENERSTATTUNG("Gebührenerstattung", "Fees Refund"),
        STEUERN("Steuern", "Taxes"),
        STEUERERSTATTUNG("Steuerrückerstattung", "Tax Refund"),
    }

    private class Zeile(
        val ts: Long, val typ: Typ, val wert: Double, val stueck: Double? = null, val isin: String = "", val ticker: String = "",
        val name: String = "", val gebuehr: Double = 0.0, val steuer: Double = 0.0, val notiz: String = "",
        // Type of the booking for the note: WETTE, CFD, WAEHRUNG or "D|Art|Basiswert|Kuerzel" for a leveraged product (empty: none)
        val art: String = "",
    )

    // Note before the note field, so that the row is readable without knowing the app (the columns of the import stay as they are)
    private fun noteWith(z: Zeile, deutsch: Boolean): String {
        val vorn = when {
            z.art == "WETTE" -> if (deutsch) "Wette auf einem Vorhersagemarkt (Einsatz als Entnahme, Auszahlung als Einlage, offener Wert nicht enthalten)" else "Bet on a prediction market (stake as withdrawal, payout as deposit, open value not included)"
            z.art == "CFD" -> "CFD"
            z.art == "WAEHRUNG" -> if (deutsch) "Währungspaar (Devisen), Wert in EUR" else "Currency pair (forex), value in EUR"
            z.art.startsWith("D|") -> {
                val teile = z.art.split('|')
                val art = when (teile.getOrNull(1)) {
                    "KO_LONG" -> if (deutsch) "Knock-out Long" else "Knock-out long"
                    "KO_SHORT" -> if (deutsch) "Knock-out Short" else "Knock-out short"
                    "FACTOR_LONG" -> if (deutsch) "Faktor-Zertifikat Long" else "Factor certificate long"
                    "FACTOR_SHORT" -> if (deutsch) "Faktor-Zertifikat Short" else "Factor certificate short"
                    "CALL" -> if (deutsch) "Optionsschein Call" else "Warrant call"
                    "PUT" -> if (deutsch) "Optionsschein Put" else "Warrant put"
                    else -> if (deutsch) "Hebelprodukt" else "Leveraged product"
                }
                val basis = listOf(teile.getOrNull(2).orEmpty(), teile.getOrNull(3).orEmpty().takeIf { it.isNotBlank() }?.let { "($it)" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
                art + (if (basis.isBlank()) "" else (if (deutsch) " auf " else " on ") + basis)
            }
            else -> ""
        }
        return listOf(vorn, z.notiz).filter { it.isNotBlank() }.joinToString(": ")
    }

    // Number of rows csv would write for account (without header row).
    fun countOf(account: Account): Int = linesFor(account, { "" }).size

    // The CSV file. isin delivers the ISIN of a symbol (empty if unknown); deutsch selects columns, booking types
    // and number format; zone the time zone for date and time; bom sets a UTF-8 BOM at the start of the file (default in German for Excel).
    fun csv(account: Account, isin: (String) -> String, deutsch: Boolean, zone: ZoneId = ZoneId.systemDefault(), bom: Boolean = deutsch): String {
        val trenner = if (deutsch) ';' else ','
        fun fieldOf(s: String): String =
            if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        fun numberFrom(v: Double, stellen: Int): String {
            val s = java.math.BigDecimal.valueOf(v).setScale(stellen, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            return if (deutsch) s.replace('.', ',') else s
        }
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append((if (deutsch) SPALTEN_DE else SPALTEN_EN).joinToString(trenner.toString())).append("\r\n")
        for (z in linesFor(account, isin)) {
            val zeit = Instant.ofEpochMilli(z.ts).atZone(zone)
            sb.append(listOf(
                zeit.toLocalDate().toString(),
                zeit.hour.toString().padStart(2, '0') + ":" + zeit.minute.toString().padStart(2, '0'),
                if (deutsch) z.typ.de else z.typ.en,
                numberFrom(abs(z.wert), 2),
                "EUR",
                z.stueck?.let { numberFrom(abs(it), 8) }.orEmpty(),
                z.isin,
                z.ticker,
                z.name,
                if (z.gebuehr != 0.0) numberFrom(abs(z.gebuehr), 2) else "",
                if (z.steuer != 0.0) numberFrom(abs(z.steuer), 2) else "",
                noteWith(z, deutsch),
            ).joinToString(trenner.toString()) { fieldOf(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun linesFor(account: Account, isin: (String) -> String): List<Zeile> {
        val txs = account.transactions.sortedBy { it.ts }
        // Fees belong to the order at the same time (the symbol is in its note)
        val gebuehren = HashMap<String, Transaction>()
        txs.filter { it.type == TxType.FEE && it.note.isNotBlank() }.forEach { gebuehren.putIfAbsent("${it.ts}|${it.note}", it) }
        val verbraucht = HashSet<String>()
        // Fees at the time of a trade that name no symbol or a different one (imports name the ISIN or the broker's
        // ticker): belong to the order if there is only one trade at that time.
        val handelJeZeit = txs.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.qty > 0 }.groupBy { it.ts }
        val gebuehrenJeZeit = txs.filter { it.type == TxType.FEE && it.amount != 0.0 }.groupBy { it.ts }
        fun feeFor(t: Transaction): Double {
            for (k in listOf("${t.ts}|${t.key}", "${t.ts}|${t.symbol}", "${t.ts}|${isin(t.symbol)}")) {
                val f = gebuehren[k] ?: continue
                if (verbraucht.add(f.id)) return abs(f.amount)
            }
            if (handelJeZeit[t.ts]?.size == 1) {
                val f = gebuehrenJeZeit[t.ts]?.singleOrNull()
                if (f != null && f.id !in verbraucht && f.note.isNotBlank() && verbraucht.add(f.id)) return abs(f.amount)
            }
            return 0.0
        }
        fun kindOf(t: Transaction): String = when {
            t.derivative != null -> "D|" + t.derivative.kind.name + "|" + t.derivative.underlyingName + "|" + t.derivative.underlying
            t.symbol.endsWith("=X") -> "WAEHRUNG"
            else -> ""
        }
        fun securityIdentity(t: Transaction): Triple<String, String, String> {
            val derivat = t.derivative != null || (t.key.isNotBlank() && t.key != t.symbol)
            val ohneKurs = t.symbol.startsWith(TradeRepublicImport.OHNE_KURS)
            val name = t.title.ifBlank { t.symbol }
            if (derivat || ohneKurs) return Triple("", "", name)
            return Triple(isin(t.symbol), t.symbol, name)
        }

        // Tax of a booking as its own row (buyback and expiry of sold options), null without tax.
        fun taxLine(t: Transaction, name: String): Zeile? =
            if (abs(t.tax) < 0.005) null else Zeile(t.ts, if (t.tax < 0) Typ.STEUERERSTATTUNG else Typ.STEUERN, -t.tax, notiz = name)

        val aus = ArrayList<Zeile>()
        for (t in txs) {
            when (t.type) {
                TxType.DEPOSIT -> if (t.amount != 0.0) aus += Zeile(t.ts, Typ.EINLAGE, t.amount, notiz = t.note)
                TxType.WITHDRAWAL -> if (t.amount != 0.0) aus += Zeile(t.ts, Typ.ENTNAHME, t.amount, notiz = t.note)
                TxType.BET -> if (t.amount != 0.0) aus += Zeile(t.ts, if (t.amount > 0) Typ.EINLAGE else Typ.ENTNAHME, t.amount, notiz = listOf(t.title, t.subtitle).filter { it.isNotBlank() }.joinToString("  "), art = "WETTE")
                // CFD results and financing like bets: external cash flow, the holding is not in the CSV
                TxType.CFD -> if (t.amount != 0.0) aus += Zeile(t.ts, if (t.amount > 0) Typ.EINLAGE else Typ.ENTNAHME, t.amount, notiz = t.title, art = "CFD")
                TxType.BUY -> {
                    if (t.qty <= 0) continue
                    val (i, ticker, name) = securityIdentity(t)
                    if (t.verkaufteOption) {
                        // Buyback of a sold option: purchase at market value including fee, the tax refund separately
                        val g = feeFor(t)
                        aus += Zeile(t.ts, Typ.KAUF, t.qty * t.price + g, t.qty, i, ticker, name, gebuehr = g, notiz = t.note)
                        taxLine(t, name)?.let { aus += it }
                    } else if (t.tag == "TRANSFER_IN" || t.amount == 0.0) {
                        // Shares without money (transfer, split, bonus shares): without cost basis only the purchase at zero, so that the holding is correct
                        val einstand = t.qty * t.price
                        if (einstand > 0) aus += Zeile(t.ts, Typ.EINLAGE, einstand, notiz = name)
                        aus += Zeile(t.ts, Typ.KAUF, einstand, t.qty, i, ticker, name, notiz = t.note)
                    } else {
                        val g = feeFor(t)
                        aus += Zeile(t.ts, Typ.KAUF, abs(t.amount) + g, t.qty, i, ticker, name, gebuehr = g, notiz = t.note, art = kindOf(t))
                    }
                }
                TxType.SELL, TxType.KNOCKOUT, TxType.EXPIRY -> {
                    if (t.qty <= 0) continue
                    val (i, ticker, name) = securityIdentity(t)
                    if (t.verkaufteOption && t.type != TxType.SELL) {
                        // Expiry of a sold option: offsetting purchase (also at zero), so that the holding comes to zero
                        aus += Zeile(t.ts, Typ.KAUF, t.qty * t.price, t.qty, i, ticker, name, notiz = t.note)
                        taxLine(t, name)?.let { aus += it }
                        continue
                    }
                    val g = if (t.type == TxType.SELL) feeFor(t) else 0.0
                    aus += Zeile(t.ts, Typ.VERKAUF, (t.amount - g).coerceAtLeast(0.0), t.qty, i, ticker, name, gebuehr = g, steuer = t.tax, notiz = t.note, art = kindOf(t))
                }
                TxType.DIVIDEND -> {
                    if (t.amount == 0.0 && t.tax == 0.0) continue
                    val (i, ticker, name) = securityIdentity(t)
                    // Portfolio Performance knows a correction booking with a negative amount only as taxes on the security
                    if (t.amount < 0) { aus += Zeile(t.ts, Typ.STEUERN, t.amount, null, i, ticker, name, notiz = t.note); continue }
                    aus += Zeile(t.ts, Typ.DIVIDENDE, t.amount, t.qty.takeIf { it > 0 }, i, ticker, name, steuer = t.tax, notiz = t.note)
                }
                TxType.INTEREST -> if (t.amount != 0.0) aus += Zeile(t.ts, if (t.amount > 0) Typ.ZINSEN else Typ.ZINSBELASTUNG, t.amount, steuer = t.tax, notiz = t.note)
                TxType.TAX -> if (t.amount != 0.0) aus += Zeile(t.ts, if (t.amount > 0) Typ.STEUERERSTATTUNG else Typ.STEUERN, t.amount, notiz = t.title)
                TxType.FEE -> Unit
                TxType.ALERT, TxType.PLAN -> Unit
                // Portfolio Performance books splits itself (corporate action on the security), the CSV does not know them
                TxType.SPLIT -> Unit
            }
        }
        // Fees without a matching order
        txs.filter { it.type == TxType.FEE && it.amount != 0.0 && it.id !in verbraucht }.forEach { f ->
            aus += Zeile(f.ts, if (f.amount > 0) Typ.GEBUEHRENERSTATTUNG else Typ.GEBUEHREN, f.amount, notiz = f.note)
        }
        return aus.sortedBy { it.ts }
    }
}
