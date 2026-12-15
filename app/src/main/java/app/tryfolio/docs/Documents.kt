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

// Abrechnungen, Kontoauszuege und Jahressteuerbescheinigung, nur als Text in der App, ohne Dateien.
object Documents {

    // Bezeichnung der Steuerzeile: in Deutschland die Kapitalertragsteuer mit Soli, sonst schlicht Steuer
    private fun steuerZeile(): String =
        if (Steuerland.aktiv().istDe) S.docTax else SteuerTexte.text(I18n.lang == app.tryfolio.data.Lang.DE, "begriff")


    // Zeilen sind Paare aus Bezeichnung und Wert, totals markiert Summenzeilen.
    data class Document(val title: String, val subtitle: String, val lines: List<Pair<String, String>>, val totals: Set<String> = emptySet())

    fun hasDocument(tx: Transaction): Boolean = if (tx.tag == "TRANSFER_IN") false else when (tx.type) {
        TxType.BUY, TxType.SELL, TxType.DIVIDEND, TxType.INTEREST, TxType.KNOCKOUT, TxType.EXPIRY,
        TxType.DEPOSIT, TxType.WITHDRAWAL -> true
        else -> false
    }

    fun title(tx: Transaction): String = S.docTitle(tx.type)

    // Kontostand ausblenden: Geldbeträge der Belege stehen als Punkte da (898); Zahlen ohne Währungszeichen (Stück, Nummer) bleiben.
    fun verdeckt(d: Document, symbol: String): Document {
        fun betrag(v: String) = v.any { it.isDigit() } && (v.contains(symbol) || v.any { it in "€$£¥₹₩₽" })
        return d.copy(lines = d.lines.map { (k, v) -> k to if (betrag(v)) "•••• $symbol" else v })
    }

    private fun rund2(v: Double): Double = Math.round(v * 100.0) / 100.0

    // Bezeichnung einer Buchung in Kontoauszug und Abrechnungsliste: bei Kauf und Verkauf mit Richtung, bei Derivaten mit dem
    // Basiswert (892): "Kauf Tesla Call 380,00 $" statt "Call 380,00 $" mit dem Vorzeichen als einzigem Hinweis.
    fun posten(tx: Transaction): String {
        val basis = S.txTitle(tx.tag, tx.title).ifBlank { S.txLabel(tx.type) }
        val d = tx.derivative
        val mitBasiswert = if (d != null && d.underlyingName.isNotBlank() && !basis.contains(d.underlyingName)) d.underlyingName + " " + basis else basis
        if (tx.tag == "TRANSFER_IN" || (tx.tag != "BUY" && tx.tag != "SELL" && tx.tag != "SELL_OPEN" && tx.tag != "BUY_CLOSE")) return mitBasiswert
        val richtung = if (tx.verkaufteOption) S.shGeschaeft(tx.type == TxType.SELL) else if (tx.type == TxType.BUY) app.tryfolio.i18n.Runde8aTexte.t("dk.kauf") else app.tryfolio.i18n.Runde8aTexte.t("dk.verkauf")
        return "$richtung $mitBasiswert"
    }

    // Gesamtbetrag aus den gezeigten, gerundeten Teilen, damit Kurswert plus Pauschale genau die Belastung ergibt (893);
    // weicht die Summe um mehr als Rundung ab, gilt der gebuchte Betrag.
    internal fun sichtbareSumme(kauf: Boolean, tx: Transaction): Double {
        val gebucht = tx.amount - tx.fee
        val kw = rund2(tx.qty * tx.price)
        val summe = if (kauf) -(kw + rund2(tx.fee)) else kw - rund2(tx.tax) - rund2(tx.fee)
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
            out += S.importPrice to Fmt.priceEuroAm(tx.price, tx.ts)
            out += S.importCostBasis to Fmt.euroAm(tx.qty * tx.price, tx.ts)
            out += S.importDate to Fmt.date(tx.ts)
            out += S.docCredit to S.docNoCashFlow
            return out
        }
        when (tx.type) {
            TxType.BUY, TxType.SELL -> {
                // Verkaufte Optionen: Verkauf zur Eroeffnung und Rueckkauf (0.77)
                out += S.docTradeType to when {
                    tx.verkaufteOption -> S.shGeschaeft(tx.type == TxType.SELL)
                    tx.type == TxType.BUY -> S.buy
                    else -> S.sell
                }
                out += S.security to tx.title
                // Staatsanleihen tragen eine interne Kennung: sie steht nicht als Kürzel da (893)
                if (tx.symbol.isNotBlank() && !app.tryfolio.market.Symbols.istAnleihe(tx.symbol)) out += S.docSymbol to tx.symbol
                out += S.piecesLabel to Fmt.qty(tx.qty)
                out += S.docExecutionPrice to Fmt.priceEuroAm(tx.price, tx.ts)
                out += S.docMarketValue to Fmt.euroAm(tx.qty * tx.price, tx.ts)
                if (tx.fee > 0) out += S.fee to Fmt.euroAm(-tx.fee, tx.ts)
                if (tx.schliesst) out += S.docRealized to Fmt.signedEuro(app.tryfolio.engine.VerkaufTagKurs.realisiert(tx))
                if (tx.tax != 0.0 && (tx.type == TxType.SELL || tx.verkaufteOption)) out += steuerZeile() to Fmt.euroAm(-tx.tax, tx.ts)
                out += S.venue to S.docVenueValue
                out += if (tx.type == TxType.BUY) S.docDebit to Fmt.euroAm(if (tx.verkaufteOption) tx.amount - tx.fee else sichtbareSumme(true, tx), tx.ts)
                else S.docCredit to Fmt.euroAm(if (tx.verkaufteOption) tx.amount - tx.fee else sichtbareSumme(false, tx), tx.ts)
            }
            TxType.DIVIDEND -> {
                out += S.security to tx.title
                out += S.piecesLabel to Fmt.qty(tx.qty)
                out += S.docDividendPerShare to Fmt.priceEuroAm(tx.price, tx.ts)
                out += S.docGross to Fmt.euroAm(tx.amount + tx.tax, tx.ts)
                if (tx.tax > 0) out += steuerZeile() to Fmt.euroAm(-tx.tax, tx.ts)
                out += S.docCredit to Fmt.euroAm(tx.amount, tx.ts)
            }
            TxType.INTEREST -> {
                out += S.widgetZeitraum to S.docUntil(Fmt.date(tx.ts))
                out += S.docInterestGross to Fmt.euroAm(tx.amount + tx.tax, tx.ts)
                if (tx.tax > 0) out += steuerZeile() to Fmt.euroAm(-tx.tax, tx.ts)
                out += S.docCredit to Fmt.euroAm(tx.amount, tx.ts)
            }
            TxType.KNOCKOUT, TxType.EXPIRY -> {
                out += S.product to tx.title
                out += S.piecesLabel to Fmt.qty(tx.qty)
                // Verkaufte Option: der Verkaeufer zahlt den inneren Wert, eine Steuererstattung mindert die Belastung
                out += (if (tx.verkaufteOption) S.shAusgleichJeStueck else S.docRefundPerPiece) to Fmt.priceEuroAm(tx.price, tx.ts)
                if (tx.realized != 0.0) out += S.docRealized to Fmt.signedEuro(app.tryfolio.engine.VerkaufTagKurs.realisiert(tx))
                if (tx.tax > 0 || (tx.verkaufteOption && tx.tax != 0.0)) out += steuerZeile() to Fmt.euroAm(-tx.tax, tx.ts)
                out += (if (tx.amount < 0) S.docDebit else S.docCredit) to Fmt.euroAm(tx.amount, tx.ts)
            }
            TxType.DEPOSIT -> out += S.docCredit to Fmt.euroAm(tx.amount, tx.ts)
            TxType.WITHDRAWAL -> {
                out += S.docDebit to Fmt.euroAm(tx.amount, tx.ts)
                out += S.docRecipient to S.referenceAccount
            }
            else -> {}
        }
        if (tx.note.isNotBlank() && tx.type != TxType.FEE && tx.type != TxType.PLAN) out += S.notiz to tx.note
        return out
    }

    fun settlement(tx: Transaction, owner: String): Document =
        Document(title(tx), "${tx.title.ifBlank { S.txTitle(tx.tag, tx.title) }}  ${Fmt.dateTime(tx.ts)}", lines(tx, owner), setOf(S.docCredit, S.docDebit))

    // Alle Buchungen eines Monats mit Anfangs- und Endsaldo.
    fun statement(account: Account, year: Int, month: Int, owner: String): Document {
        val zone = java.time.ZoneId.systemDefault()
        fun ym(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(zone).let { it.year * 100 + it.monthValue }
        val key = year * 100 + month
        val sorted = account.transactions.sortedBy { it.ts }
        val before = sorted.filter { ym(it.ts) < key }.sumOf { it.amount }
        val inMonth = sorted.filter { ym(it.ts) == key }
        val out = mutableListOf<Pair<String, String>>()
        // [0.90] Jede Buchung mit dem Kurs ihres Tages, der Saldo mit dem Kurs des Tages, fuer den er gilt (Ende des Vormonats,
        // Monatsende; im laufenden Monat der Kurs von heute). In einer Fremdwaehrung ergibt sich so die Kursveraenderung des Guthabens
        // als Unterschied zwischen Anfangssaldo plus Buchungen und Endsaldo.
        val anfangTag = java.time.YearMonth.of(year, month).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val endeTag = java.time.YearMonth.of(year, month).plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        out += S.docOpening to Fmt.euroAm(before, anfangTag)
        for (t in inMonth) {
            if (t.amount == 0.0) continue
            val title = posten(t)
            out += "${Fmt.date(t.ts)}  $title" to Fmt.euroAm(t.amount, t.ts)
        }
        out += S.docClosing to Fmt.euroAm(before + inMonth.sumOf { it.amount }, endeTag)
        val label = Fmt.monthYear(java.time.YearMonth.of(year, month))
        return Document(S.statementTitle(label), owner.ifBlank { S.docNoTaxEffect }, out, setOf(S.docOpening, S.docClosing))
    }

    fun taxCertificate(account: Account, year: Int, allowance: Double, owner: String): Document {
        val zone = java.time.ZoneId.systemDefault()
        val inYear = account.transactions.filter { java.time.Instant.ofEpochMilli(it.ts).atZone(zone).year == year }
        // Verkaufte Optionen stehen eigens: Praemien bei Zufluss, Rueckkauf und Ausgleich bei Verfall als negative Ertraege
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
                // Die Jahressteuerbescheinigung gibt es nur fuer Deutschland und steht in Euro
                S.docRealizedGains to Fmt.signedEuroFest(gainsSell),
                if (inYear.any { it.verkaufteOption }) S.shStillhalterErtraege to Fmt.signedEuroFest(stillhalter) else null,
                S.docDividendsGross to Fmt.euroFest(dividends),
                S.docInterestGross to Fmt.euroFest(interest),
                S.allowanceTitle to Fmt.euroFest(allowance),
                S.docAllowanceUsed to Fmt.euroFest(if (t.year == year) t.allowanceUsed else 0.0),
                if (t.year == year) S.docLossPotStocks to Fmt.euroFest(t.lossPotStocks) else null,
                if (t.year == year) S.docLossPotGeneral to Fmt.euroFest(t.lossPotGeneral) else null,
                S.docTaxWithheld to Fmt.euroFest(taxPaid),
                S.taxRate to Fmt.pct(Tax.RATE * 100, 3),
            ),
            setOf(S.docTaxWithheld),
        )
    }
}
