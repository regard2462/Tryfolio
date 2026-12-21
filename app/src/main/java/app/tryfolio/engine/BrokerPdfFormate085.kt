package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfFormate.Doc
import app.tryfolio.engine.BrokerPdfFormate.NUM
import app.tryfolio.engine.BrokerPdfFormate.WAEHR
import app.tryfolio.engine.BrokerPdfFormate.dateOf
import app.tryfolio.engine.BrokerPdfFormate.sanitized
import app.tryfolio.engine.BrokerPdfFormate.isCancellation
import app.tryfolio.engine.BrokerPdfFormate.numberFrom
import app.tryfolio.engine.BrokerPdfImport.Abrechnung
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import java.time.LocalDate

// Additional local broker PDF formats (0.85):
// Finanzen.net Zero, Traders Place, Smartbroker+ (modern Baader Bank documents) as well as
// Interactive Brokers Activity Statement PDF.
internal object BrokerPdfFormate085 {

    private const val ISINRE = """[A-Z]{2}[A-Z0-9]{9}\d"""

    val NEUE_085: Set<Broker> = setOf(
        Broker.FINANZEN_ZERO,
        Broker.TRADERS_PLACE,
        Broker.SMARTBROKER_PLUS,
        Broker.INTERACTIVE_BROKERS,
    )

    fun recognizeBroker(text: String): Broker? {
        val t = text.lowercase()
        return when {
            t.contains("finanzen.net zero") || t.contains("finanzen.net-zero") -> Broker.FINANZEN_ZERO
            t.contains("traders place") -> Broker.TRADERS_PLACE
            t.contains("smartbroker+") || t.contains("smartbroker plus") -> Broker.SMARTBROKER_PLUS
            isIbkr(text) -> Broker.INTERACTIVE_BROKERS
            else -> null
        }
    }

    fun lies(broker: Broker, d: Doc): Abrechnung? = when (broker) {
        Broker.FINANZEN_ZERO, Broker.TRADERS_PLACE, Broker.SMARTBROKER_PLUS -> baaderNeo(broker, d)
        Broker.INTERACTIVE_BROKERS -> allIbkr(d).let { g -> if (g.abrechnungen.size == 1 && g.nichtErkannt == 0) g.abrechnungen[0] else null }
        else -> null
    }

    // Modern Baader Bank layout for Finanzen.net Zero, Traders Place and Smartbroker+:
    // "Wertpapierabrechnung: Kauf" / "Verkauf", ISIN, "Nominale Stk. <n>", "Kurs <w> <p>",
    // "Kurswert <w> <brutto>", optional Provision/Entgelt/Steuern, "Zu Ihren Lasten/Gunsten <w> <betrag>".
    private fun baaderNeo(broker: Broker, d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        // The direction is in the heading. "Zu Ihren Lasten" also occurs on sales (fees), so it only applies if
        // the heading is missing and exactly one of the two phrases is in the text.
        val kaufKopf = Regex("""(?i)Wertpapierabrechnung[:\s]+(?:Kauf|Sparplan)""").containsMatchIn(f)
        val verkaufKopf = Regex("""(?i)Wertpapierabrechnung[:\s]+Verkauf""").containsMatchIn(f)
        val lasten = Regex("""(?i)\bZu Ihren Lasten\b""").containsMatchIn(f)
        val gunsten = Regex("""(?i)\bZu Ihren Gunsten\b""").containsMatchIn(f)
        val richtung = when {
            verkaufKopf && !kaufKopf -> Richtung.VERKAUF
            kaufKopf && !verkaufKopf -> Richtung.KAUF
            !kaufKopf && !verkaufKopf && lasten && !gunsten -> Richtung.KAUF
            !kaufKopf && !verkaufKopf && gunsten && !lasten -> Richtung.VERKAUF
            else -> return null
        }
        val isin = Regex("""(?i)\bISIN[:\s]+($ISINRE)\b""").find(f)?.groupValues?.get(1)
            ?: Regex("""\b($ISINRE)\b""").find(f)?.groupValues?.get(1) ?: return null
        val stueck = Regex("""(?i)(?:Nominale\s+)?(?:Stk\.?|Stück)\s+($NUM)""").find(f)?.groupValues?.get(1)?.let { numberFrom(it) }
            ?: return null
        if (stueck <= 0.0) return null

        val kursMatch = Regex("""(?i)\bKurs\s+($WAEHR)?\s*($NUM)\s*($WAEHR)?""").find(f) ?: return null
        val kurs = numberFrom(kursMatch.groupValues[2]) ?: return null
        val waehrung = kursMatch.groupValues[1].ifBlank { kursMatch.groupValues[3] }.ifBlank { "EUR" }

        val bruttoMatch = Regex("""(?i)\bKurswert\s+($WAEHR)?\s*($NUM)\s*($WAEHR)?""").find(f)
        val brutto = bruttoMatch?.groupValues?.get(2)?.let { numberFrom(it) } ?: (stueck * kurs)

        // Only a labeled trade date counts, never the first date in the text (that is often the print date)
        val datumText = Regex("""(?i)(?:Handelsdatum|Handelstag|Ausführungstag|Schlusstag|Geschäftstag)[:\s]+(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1)
            ?: return null
        val tag = dateOf(datumText) ?: return null

        val gebuehr = Regex("""(?i)(?:Provision|Ordergebühr|Fremde Spesen|Handelsplatzgebühr|Mindermengenzuschlag)\s+(?:EUR\s+)?($NUM)""")
            .findAllSparingly(f).mapNotNull { numberFrom(it.groupValues[1]) }.sum()
        val steuer = Regex("""(?i)(?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer)\s+(?:EUR\s+)?($NUM)""")
            .findAllSparingly(f).mapNotNull { numberFrom(it.groupValues[1]) }.sum()

        val gesamtFormel = if (richtung == Richtung.KAUF) "Zu Ihren Lasten" else "Zu Ihren Gunsten"
        val gesamtMatch = Regex("""(?i)$gesamtFormel[^0-9]{0,40}(?:EUR\s+)?($NUM)""").find(f)
        if (gesamtMatch != null) {
            val betrag = numberFrom(gesamtMatch.groupValues[1]) ?: return null
            if (waehrung == "EUR" && !BrokerPdfFormateWeitere.addsUp(richtung, brutto, gebuehr, steuer, betrag)) return null
        }

        val name = d.zeilen.firstOrNull { z ->
            val t = z.trim()
            t.length in 3..80 && !t.contains(isin) &&
                (d.zeilen.getOrNull(d.zeilen.indexOf(z) + 1)?.contains(isin) == true ||
                    d.zeilen.getOrNull(d.zeilen.indexOf(z) - 1)?.contains("Wertpapierbezeichnung", ignoreCase = true) == true)
        }?.let { sanitized(it) } ?: isin

        return Abrechnung(
            broker = broker,
            richtung = richtung,
            isin = isin,
            name = name,
            stueck = stueck,
            kurs = kurs,
            gebuehr = gebuehr,
            datum = tag,
            waehrung = waehrung,
            steuer = steuer,
            brutto = brutto,
        )
    }

    // Interactive Brokers: Activity Statement and Trade Confirmation as PDF. Read by the column headings of the table
    // (Quantity, T. Price or Price, Proceeds, T. Amount, Notional Value, Comm/Fee, Comm/Tax, Comm, Fee), not by fixed
    // positions. Layout (numbers in the example are invented):
    //   Trades
    //   Symbol Date/Time Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
    //   Stocks
    //   USD
    //   AAPL 2026-11-18, 15:32:10 5 225.40 226.10 -1,127.00 -1.05 1,128.05 0.00 3.50 O
    //   Total AAPL 5 -1,127.00 -1.05 1,128.05 0.00 3.50
    // The header row is before or after the asset class line, the currency on a line of its own below it. A PDF may distribute cells over
    // separate lines (account and symbol, date, time, numbers); therefore the lines are read as words, the line with the
    // date starts a trade. The Trade Confirmation carries a summary line per order (exchange "-") and below it the partial executions;
    // only the summary line is counted. A line with the code Ca (cancelled) cancels the equal counter line. A buy has a positive
    // quantity. Several trades give several confirmations. The ISIN is in the section "Financial Instrument Information"; if missing,
    // the symbol applies. Currencies, options, futures and bonds are not read.
    private val IBKR_ABSCHNITT_AKTIEN = setOf("stocks", "etfs", "funds")
    private val IBKR_ABSCHNITT_ANDERE = setOf(
        "forex", "equity and index options", "options", "futures", "futures options", "bonds", "warrants", "cfds", "treasury bills",
        "structured products", "crypto", "commodities", "mutual funds", "trades", "transactions", "financial instrument information",
        "open positions", "dividends", "withholding tax", "interest", "transfers", "deposits & withdrawals", "fees", "corporate actions",
        "cash report", "net asset value", "change in nav", "codes", "notes/legal notes", "forex balances", "trade confirmation report",
        "mark-to-market performance summary", "realized & unrealized performance summary", "change in dividend accruals",
        "interest accruals", "commission details", "account information", "cash transfers", "securities lent",
        "unbundled commission details", "borrow fee details", "fee details",
    )
    private val IBKR_SPALTE = Regex("""T\. Price|C\. Price|Price|Proceeds|T\. Amount|Notional Value|Comm/Fee|Comm/Tax|Comm|Fee|Basis|Realized P/L|FIFO P/L|MTM P/L|MTM Amount""")
    private val IBKR_ZAHL = Regex("""^-?\d[\d,]*(?:\.\d+)?$""")
    private val IBKR_DATUM = Regex("""^(\d{4})-(\d{2})-(\d{2}),?$""")
    private val IBKR_DATUM_OHNE_KOMMA = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val IBKR_DATUMTEIL = Regex("""^\d{4}-\d{2}-$""")
    private val IBKR_TAGTEIL = Regex("""^\d{2},?$""")
    private val IBKR_ZEIT = Regex("""^\d{2}:\d{2}:\d{2}$""")
    private val IBKR_KONTO = Regex("""^[A-Z]{1,2}(?:\d{6,8}|X{6,8})$""")
    private val IBKR_CODE = Regex("""^[A-Za-z]{1,3}(?:;[A-Za-z]{1,3})*$""")
    private val IBKR_WAEHRUNG = Regex("""^[A-Z]{3}$""")

    private class IbkrWort(val t: String, val z: Int)

    fun isIbkr(text: String): Boolean {
        val t = text.lowercase()
        return "interactive brokers" in t &&
            ("activity statement" in t || "trade confirmation" in t || ("quantity" in t && "price" in t && "date/time" in t))
    }

    internal fun allIbkr(d: Doc): BrokerPdfImport.Gelesen {
        if (isCancellation(d)) return BrokerPdfImport.Gelesen(emptyList(), 0)
        // ISIN per symbol from the lines with an ISIN (the first word is the symbol)
        val isinJeSymbol = HashMap<String, String>()
        for (z in d.zeilen) {
            val m = Regex("""\b($ISINRE)\b""").find(z) ?: continue
            val sym = z.substringBefore(' ').takeIf { it.isNotBlank() && it != m.groupValues[1] } ?: continue
            isinJeSymbol.putIfAbsent(sym, m.groupValues[1])
        }
        // Words with line number; a date that the PDF splits at the end of a line ("2008-07-" and "10,") is joined
        val worte = ArrayList<IbkrWort>()
        for ((i, z) in d.zeilen.withIndex()) for (w in z.split(' ')) {
            if (w.isEmpty()) continue
            val letztes = worte.lastOrNull()
            if (letztes != null && IBKR_DATUMTEIL.matches(letztes.t) && IBKR_TAGTEIL.matches(w)) worte[worte.size - 1] = IbkrWort(letztes.t + w, letztes.z)
            else worte += IbkrWort(w, i)
        }
        val ersteJeZeile = HashMap<Int, Int>()
        for ((k, w) in worte.withIndex()) ersteJeZeile.putIfAbsent(w.z, k)

        val aus = ArrayList<Abrechnung>()
        val schluessel = ArrayList<String>()
        var nichtErkannt = 0
        var imAktienAbschnitt = false
        var spalten: List<String>? = null
        var waehrungErste = false
        var waehrung: String? = null
        var summenSymbol: String? = null
        var summenRest = 0.0
        var bis = -1
        for ((i, z) in d.zeilen.withIndex()) {
            if (i <= bis) continue
            val klein = z.lowercase()
            if (klein in IBKR_ABSCHNITT_AKTIEN) { imAktienAbschnitt = true; waehrung = null; continue }
            if (klein in IBKR_ABSCHNITT_ANDERE) { imAktienAbschnitt = false; spalten = null; waehrung = null; continue }
            if (z.contains("Quantity") && z.contains("Price")) {
                // Only the trade table counts; other tables with quantity and price (positions, performance, lots) end here
                val handel = z.contains("T. Price") || (z.contains("Comm") && (z.contains("Proceeds") || z.contains("Notional Value") || z.contains("T. Amount")))
                spalten = if (handel) listOf("Quantity") + IBKR_SPALTE.findAll(z.substringAfter("Quantity")).map { it.value }.toList() else null
                waehrungErste = z.startsWith("Currency")
                continue
            }
            val sp = spalten
            if (!imAktienAbschnitt || sp == null) continue
            if (IBKR_WAEHRUNG.matches(z)) { waehrung = z; continue }
            if (klein.startsWith("total") || klein.startsWith("gesamt")) { summenSymbol = null; continue }
            val start = ersteJeZeile[i] ?: continue
            // Line with date: the trade starts there; account and symbol are before it, with distributed cells on the line before
            val td = (start until worte.size).firstOrNull { worte[it].z == i && IBKR_DATUM.matches(worte[it].t) } ?: continue
            var vor = worte.subList(start, td).map { it.t }
            if (vor.isEmpty() && start > 0) {
                val zeileDavor = worte[start - 1].z
                vor = worte.filter { it.z == zeileDavor }.map { it.t }
            }
            if (vor.size >= 2 && IBKR_KONTO.matches(vor.first())) vor = vor.drop(1)
            var tw = waehrung
            if (waehrungErste && vor.size >= 2 && IBKR_WAEHRUNG.matches(vor.first())) { tw = vor.first(); waehrung = tw; vor = vor.drop(1) }
            val symbol = vor.joinToString(" ").trim()
            val dm = IBKR_DATUM.find(worte[td].t)!!
            val tag = runCatching { LocalDate.of(dm.groupValues[1].toInt(), dm.groupValues[2].toInt(), dm.groupValues[3].toInt()) }.getOrNull()
            var p = td + 1
            var zeit = ""
            if (p < worte.size && IBKR_ZEIT.matches(worte[p].t)) { zeit = worte[p].t; p++ }
            if (p < worte.size && IBKR_DATUM_OHNE_KOMMA.matches(worte[p].t)) p++
            var boerse = ""
            if (p < worte.size && !IBKR_ZAHL.matches(worte[p].t) && worte[p].t != "BUY" && worte[p].t != "SELL") { boerse = worte[p].t; p++ }
            var art = ""
            if (p < worte.size && (worte[p].t == "BUY" || worte[p].t == "SELL")) { art = worte[p].t; p++ }
            val zahlen = ArrayList<Double>()
            var letzteZeile = i
            while (p < worte.size && zahlen.size < sp.size && IBKR_ZAHL.matches(worte[p].t)) {
                zahlen += worte[p].t.replace(",", "").toDouble(); letzteZeile = worte[p].z; p++
            }
            // A line with a date but without numbers (print date, description) is not a trade
            if (zahlen.isEmpty()) continue
            var code = ""
            if (p < worte.size && worte[p].z == letzteZeile && IBKR_CODE.matches(worte[p].t)) code = worte[p].t
            bis = letzteZeile
            val wert = HashMap<String, Double>()
            for ((k, n) in sp.withIndex()) if (k < zahlen.size && n !in wert) wert[n] = zahlen[k]
            val qty = wert["Quantity"]
            val kurs = wert["T. Price"] ?: wert["Price"]
            val erloesSpalte = listOf("Proceeds", "T. Amount", "Notional Value").firstOrNull { it in wert }
            val w = tw
            if (tag == null || w == null || qty == null || kurs == null || qty == 0.0 || kurs <= 0.0 || symbol.isEmpty()) { nichtErkannt++; continue }
            val zeilenSchluessel = "$symbol|${worte[td].t}|$zeit"
            val stueck = kotlin.math.abs(qty)
            // Partial executions of an order are below the summary line (exchange "-") and do not count twice: they are skipped
            // until their quantities reach that of the summary line. A single execution without a summary line counts.
            if (boerse != "" && boerse != "-" && summenSymbol == symbol && stueck <= summenRest + 1e-9) { summenRest -= stueck; continue }
            if (boerse == "-") { summenSymbol = symbol; summenRest = stueck } else summenSymbol = null
            val brutto = stueck * kurs
            if ((art == "BUY" && qty < 0.0) || (art == "SELL" && qty > 0.0)) { nichtErkannt++; continue }
            val erloes = erloesSpalte?.let { wert[it] }
            if (erloes != null) {
                // Proceeds and Notional Value have the opposite sign of the quantity, T. Amount the same; the amount fits the price
                val gleich = erloesSpalte == "T. Amount"
                val vorzeichenOk = erloes == 0.0 || ((erloes < 0.0) == (qty > 0.0)) != gleich
                val passt = vorzeichenOk && kotlin.math.abs(kotlin.math.abs(erloes) - brutto) <= maxOf(0.02, brutto * 0.005)
                if (!passt) { nichtErkannt++; continue }
            }
            val gebuehr = listOf("Comm/Fee", "Comm/Tax", "Comm", "Fee").sumOf { kotlin.math.abs(wert[it] ?: 0.0) }
            val isin = isinJeSymbol[symbol] ?: symbol
            if (code.split(';').contains("Ca")) {
                // Cancellation: cancels the earlier line with the same symbol, time, price and quantity in the opposite direction
                val k = schluessel.lastIndexOf("$zeilenSchluessel|$kurs|$stueck|${qty < 0.0}")
                if (k >= 0) { aus.removeAt(k); schluessel.removeAt(k) } else nichtErkannt++
                continue
            }
            schluessel += "$zeilenSchluessel|$kurs|$stueck|${qty > 0.0}"
            aus += Abrechnung(
                broker = Broker.INTERACTIVE_BROKERS,
                richtung = if (qty > 0.0) Richtung.KAUF else Richtung.VERKAUF,
                isin = isin,
                name = symbol,
                stueck = stueck,
                kurs = kurs,
                gebuehr = if (w == "EUR") gebuehr else 0.0,
                gebuehrFremd = if (w != "EUR" && gebuehr > 0.0) mapOf(w to gebuehr) else emptyMap(),
                datum = tag,
                waehrung = w,
                brutto = erloes?.let { kotlin.math.abs(it) } ?: brutto,
            )
        }
        return BrokerPdfImport.Gelesen(aus, nichtErkannt)
    }
}
