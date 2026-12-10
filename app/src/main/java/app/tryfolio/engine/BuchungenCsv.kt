package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// CSV aller Buchungen des Kontos mit Steuer (Datum, Art, Wert, ISIN, Bezeichnung, Stueck, Kurs, Betrag, Gebuehr, Steuer,
// einbehaltene Quellensteuer, Waehrung). Muster wie Historie078.finanzenCsv: Semikolon, Dezimalkomma und BOM auf Deutsch, sonst Komma
// und Punkt. Betrag traegt das Vorzeichen der Wirkung auf das Verrechnungskonto, Gebuehr und Steuer stehen als positive Betraege.
// Quellensteuer: Uebernommene Dividenden tragen die einbehaltene Steuer der Datei. Nur bei einer ausländischen ISIN zaehlt sie als
// Quellensteuer (die Dateien trennen sie nicht von der deutschen Steuer), sonst bleibt die Spalte leer. Das Uebungsdepot rechnet
// keine Quellensteuer.
object BuchungenCsv {

    private val DE = listOf("Datum", "Art", "Wert", "ISIN", "Bezeichnung", "Stück", "Kurs", "Betrag", "Gebühr", "Steuer", "Quellensteuer", "Währung")
    private val EN = listOf("Date", "Type", "Symbol", "ISIN", "Description", "Shares", "Price", "Amount", "Fee", "Tax", "Withholding tax", "Currency")

    // Buchungen ohne Geldwirkung (Alarme) stehen nicht in der Datei.
    private fun zaehlt(t: Transaction): Boolean = t.type != TxType.ALERT

    fun anzahl(account: Account): Int = account.transactions.count(::zaehlt)

    fun art(t: TxType, deutsch: Boolean): String = when (t) {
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

    // Einbehaltene Quellensteuer einer Buchung, soweit bekannt (sonst null)
    fun quellensteuer(t: Transaction, isin: String): Double? {
        if (t.type != TxType.DIVIDEND || !t.via.startsWith("IMPORT") || t.tax == 0.0) return null
        val land = isin.trim().uppercase().take(2)
        if (land.length < 2 || !land.all { it.isLetter() } || land == "DE") return null
        return abs(t.tax)
    }

    private fun feld(s: String, trenner: Char) =
        if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun zahl(v: Double, stellen: Int, deutsch: Boolean): String {
        if (!v.isFinite()) return ""
        val s = BigDecimal.valueOf(v).setScale(stellen, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (deutsch) s.replace('.', ',') else s
    }

    // Die Datei, aelteste Buchung zuerst. isin liefert die ISIN eines Symbols (leer, wenn unbekannt).
    fun csv(account: Account, isin: (String) -> String, deutsch: Boolean, zone: ZoneId = ZoneId.systemDefault(), bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append((if (deutsch) DE else EN).joinToString(t.toString())).append("\r\n")
        for (b in account.transactions.filter(::zaehlt).sortedBy { it.ts }) {
            val sym = b.symbol.ifBlank { b.key }
            val i = if (sym.isBlank()) "" else isin(sym)
            val qs = quellensteuer(b, i)
            sb.append(
                listOf(
                    Instant.ofEpochMilli(b.ts).atZone(zone).toLocalDate().toString(),
                    art(b.type, deutsch),
                    sym,
                    i,
                    b.title,
                    if (b.qty != 0.0) zahl(b.qty, 8, deutsch) else "",
                    if (b.price != 0.0) zahl(b.price, 4, deutsch) else "",
                    zahl(b.amount, 2, deutsch),
                    if (b.fee != 0.0) zahl(abs(b.fee), 2, deutsch) else "",
                    if (b.tax != 0.0 || b.type == TxType.TAX) zahl(if (b.type == TxType.TAX && b.tax == 0.0) abs(b.amount) else abs(b.tax), 2, deutsch) else "",
                    qs?.let { zahl(it, 2, deutsch) }.orEmpty(),
                    "EUR",
                ).joinToString(t.toString()) { feld(it, t) },
            ).append("\r\n")
        }
        return sb.toString()
    }
}
