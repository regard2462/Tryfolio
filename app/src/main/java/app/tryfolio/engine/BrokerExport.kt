package app.tryfolio.engine

import app.tryfolio.engine.TradeRepublicImport.Zeile

// CSV exports from brokers, recognized by the header row and translated into rows of the Trade Republic import.
// Signs: stueck positive on a buy, betrag without fee and tax negative on a buy, gebuehr and steuer negative.
// The file is only read, none of it leaves the device.
object BrokerExport {

    // ungeprueft: the layout of the file is not verified against a real export, the preview points this out.
    enum class Format(val anzeige: String, val praefix: String, val ungeprueft: Boolean = false) {
        TRADE_REPUBLIC("Trade Republic", "tr"),
        SCALABLE("Scalable Capital", "sc"),
        TRADING212("Trading 212", "t212"),
        DEGIRO("DEGIRO", "dg", ungeprueft = true),
        DEGIRO_KONTO("DEGIRO", "dgk"),
        IBKR("Interactive Brokers", "ib"),
        REVOLUT("Revolut", "rv"),
        ING("ING", "ing", ungeprueft = true),
        FLATEX("flatex", "fx", ungeprueft = true),
        BITPANDA("Bitpanda", "bp"),
        // [0.84] Trade history (trades export), columns per Kraken help, checked without a real export
        KRAKEN("Kraken", "kr", ungeprueft = true),
        // [0.84] See sections at the end of the file for sources of the columns
        PORTFOLIO_PERFORMANCE("Portfolio Performance", "pp"),
        PARQET("Parqet", "pq", ungeprueft = true),
        VORLAGE("Finanzfluss/extraETF-Vorlage", "csv"),
    }

    val namen: List<String> get() = Format.entries.map { it.anzeige }.distinct()

    // Header row in lowercase, without byte order mark and quotation marks.
    internal fun headerOf(text: String): String =
        text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().lowercase().replace("\"", "")

    // Some exports have a few lines of preamble before the header row.
    private fun beginningOf(text: String): List<String> =
        text.trimStart('\uFEFF').lineSequence().take(20).map { it.lowercase().replace("\"", "") }.toList()

    // null if the format is unknown.
    fun recognize(text: String): Format? {
        if (TradeRepublicImport.recognize(text)) return Format.TRADE_REPUBLIC
        val k = headerOf(text)
        fun hasEntry(vararg w: String) = w.all { it in k }
        val a = beginningOf(text)
        fun zeile(vararg w: String) = a.any { z -> w.all { it in z } }
        return when {
            hasEntry("status", "reference", "assettype", "isin", "shares", "amount") -> Format.SCALABLE
            k.startsWith("action,") && hasEntry("no. of shares", "isin") -> Format.TRADING212
            hasEntry("isin") && (hasEntry("order id") || hasEntry("order-id")) && (hasEntry("local value") || hasEntry("lokal") || hasEntry("lokale waarde")) -> Format.DEGIRO
            (hasEntry("value date") || hasEntry("valutadatum")) && (hasEntry("description") || hasEntry("beschreibung") || hasEntry("omschrijving")) && (hasEntry("change") || hasEntry("änderung") || hasEntry("mutatie")) -> Format.DEGIRO_KONTO
            zeile("currencyprimary") || zeile("clientaccountid") || zeile("buy/sell", "tradeprice") -> Format.IBKR
            hasEntry("ticker", "type", "quantity", "price per share", "total amount") -> Format.REVOLUT
            zeile("orderart", "isin", "ausführungskurs") -> Format.ING
            zeile("buchtag", "isin", "nominal", "buchungsinformationen") -> Format.FLATEX
            zeile("transaction id", "transaction type", "amount fiat", "amount asset") -> Format.BITPANDA
            hasEntry("txid", "ordertxid", "pair", "vol", "cost") -> Format.KRAKEN
            // CSV formats with column names (order irrelevant), checked after the others so they do not displace them
            else -> detectByColumns(text)
        }
    }

    // Number in German (1.234,56) or English (1,234.56) notation, also with currency or percent.
    // If only one separator occurs, deutsch decides whether it is the decimal comma.
    internal fun numberFrom(roh: String, deutsch: Boolean): Double? {
        var s = roh.trim().replace("\u00A0", "").replace(" ", "").replace("'", "")
        if (s.isEmpty()) return null
        val minus = s.startsWith("-") || s.startsWith("(") && s.endsWith(")") || s.endsWith("-")
        s = s.filter { it.isDigit() || it == '.' || it == ',' }
        if (s.isEmpty() || s.none { it.isDigit() }) return null
        val punkt = s.lastIndexOf('.'); val komma = s.lastIndexOf(',')
        s = when {
            punkt >= 0 && komma >= 0 -> if (komma > punkt) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            komma >= 0 -> if (deutsch || s.count { it == ',' } == 1 && s.length - komma - 1 != 3) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            punkt >= 0 && deutsch && s.count { it == '.' } > 1 -> s.replace(".", "")
            else -> s
        }
        val w = s.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        return if (minus) -w else w
    }

    // Days since 1.1.1970 (proleptic Gregorian calendar).
    private fun daysOf(j: Int, m: Int, t: Int): Long {
        val y = if (m <= 2) j - 1 else j
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + t - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    // Milliseconds from 2025-01-31, 31.01.2025, 31-01-2025 or 31/01/2025, with or without time, also ISO with T and Z.
    // Without a time, 12 o'clock applies, local time is treated like UTC. 0 if nothing matches.
    // [Memory] Create the patterns once: zeit() is called for every row of every table, every Regex() is a small compilation
    private val ZEIT_ISO = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""")
    private val ZEIT_EU = Regex("""^(\d{1,2})[./-](\d{1,2})[./-](\d{4})""")
    private val ZEIT_UHR = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val ZEIT_VERSATZ = Regex("""^[0-9.,]*\s*([+-])(\d{2}):?(\d{2})""")

    internal fun timeOf(datum: String, uhrzeit: String = ""): Long {
        val s = datum.trim()
        val iso = ZEIT_ISO.find(s)
        val eu = ZEIT_EU.find(s)
        val (j, m, t) = when {
            iso != null -> iso.groupValues.drop(1).map { it.toInt() }
            eu != null -> eu.groupValues.drop(1).map { it.toInt() }.let { listOf(it[2], it[1], it[0]) }
            else -> return 0L
        }
        if (m !in 1..12 || t !in 1..31) return 0L
        val rest = s.substring((iso ?: eu)!!.range.last + 1) + " " + uhrzeit
        val u = ZEIT_UHR.find(rest)
        val ms = if (u == null) 12 * 3_600_000L else
            (u.groupValues[1].toLong() * 3600 + u.groupValues[2].toLong() * 60 + (u.groupValues[3].toLongOrNull() ?: 0L)) * 1000L
        // Time zone offset after the time (2022-07-02T08:53:13+02:00): convert to UTC
        val versatz = if (u == null) null else ZEIT_VERSATZ.find(rest.substring(u.range.last + 1))
        val vms = versatz?.let { v -> (v.groupValues[2].toLong() * 60 + v.groupValues[3].toLong()) * 60_000L * (if (v.groupValues[1] == "-") -1 else 1) } ?: 0L
        return daysOf(j, m, t) * 86_400_000L + ms - vms
    }

    // Index of the first column whose header equals one of namen, ignoring upper and lower case.
    internal class Spalten(kopf: List<String>) {
        private val k = kopf.map { it.trim().trimStart('\uFEFF').lowercase() }
        fun idx(vararg namen: String): Int = namen.firstNotNullOfOrNull { n -> k.indexOf(n.lowercase()).takeIf { it >= 0 } } ?: -1
        fun containsAny(vararg namen: String): Int = namen.firstNotNullOfOrNull { n -> k.indexOfFirst { n.lowercase() in it }.takeIf { it >= 0 } } ?: -1
    }

    internal fun List<String>.fieldOf(i: Int): String = if (i in indices) this[i].trim() else ""

    // Semicolon, tab or comma, depending on which occurs most often in the header row.
    internal fun detectDelimiter(text: String): Char {
        val k = text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return listOf(';', '\t', ',').maxBy { c -> k.count { it == c } }
    }

    // What could not be imported when reading: rows with an unknown booking type, without a date or without the
    // necessary numbers. Deliberately ignored rows (orders not executed, continuation lines of long names) do not count.
    class Bericht {
        var ungelesen = 0
        val beispiele = ArrayList<String>()
        // Rows in foreign currency without an exchange rate: the amount is taken over unchanged.
        var ohneWechselkurs = 0

        fun nicht(r: List<String>): Zeile? {
            ungelesen++
            if (beispiele.size < 3) beispiele += r.map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString(" ").take(110)
            return null
        }
    }

    // Oldest row first.
    fun readFrom(format: Format, text: String): List<Zeile> = parseWithReport(format, text).first

    fun parseWithReport(format: Format, text: String): Pair<List<Zeile>, Bericht> {
        val b = Bericht()
        val z = when (format) {
            Format.TRADE_REPUBLIC -> TradeRepublicImport.readFrom(text)
            Format.SCALABLE -> scalable(text, b)
            Format.TRADING212 -> trading212(text, b)
            Format.DEGIRO -> degiro(text, b)
            Format.DEGIRO_KONTO -> degiroAccount(text, b)
            Format.IBKR -> ibkr(text, b)
            Format.REVOLUT -> revolut(text, b)
            Format.ING -> withDeposits(ing(text, b))
            Format.FLATEX -> withDeposits(flatex(text, b))
            Format.BITPANDA -> bitpanda(text, b)
            Format.KRAKEN -> withDeposits(kraken(text, b))
            Format.PORTFOLIO_PERFORMANCE -> withDeposits(portfolioPerformance(text, b))
            Format.PARQET -> withDeposits(parqet(text, b))
            Format.VORLAGE -> withDeposits(templateOf(text, b))
        }.sortedBy { it.zeit }
        // Id from the content of the booking instead of from the raw line: the same transaction keeps its id when a later
        // export reorders columns or adds new ones. Trade Republic and Bitpanda supply their own ids.
        if (format == Format.TRADE_REPUBLIC || format == Format.BITPANDA) return z to b
        val kennung = Kennungen()
        return z.map { it.copy(id = kennung(listOf(it.zeit.toString(), it.typ, it.symbol, it.stueck.toString(), it.preis.toString(), it.betrag.toString(), it.gebuehr.toString(), it.steuer.toString()))) } to b
    }

    // Id from the content: the same booking in two merged files counts only once,
    // identical rows within one file are numbered.
    private class Kennungen {
        private val gesehen = HashMap<String, Int>()
        operator fun invoke(r: List<String>): String {
            val s = r.joinToString("\u0001") { it.trim() }
            val h = (s.hashCode().toLong() shl 32) xor (s.reversed().hashCode().toLong() and 0xffffffffL)
            val k = h.toULong().toString(16)
            val n = gesehen.getOrPut(k) { 0 }
            gesehen[k] = n + 1
            return if (n == 0) k else "$k-$n"
        }
    }

    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    fun looksLikeIsin(s: String): Boolean = ISIN.matches(s.trim().uppercase())

    private fun zeile(
        zeit: Long, typ: String, name: String = "", symbol: String = "", stueck: Double? = null, preis: Double? = null,
        betrag: Double = 0.0, gebuehr: Double = 0.0, steuer: Double = 0.0, id: String, klasse: String = if (symbol.isBlank()) "" else "STOCK",
        text: String = "",
    ) = Zeile(zeit, if (stueck != null) "TRADING" else "CASH", typ, klasse, name, symbol.trim(), stueck, preis, betrag, gebuehr, steuer, text, id)

    // The first row that istKopf matches, and everything below it.
    private fun tableOf(text: String, trenner: Char = detectDelimiter(text), istKopf: (List<String>) -> Boolean = { true }): Pair<Spalten, List<List<String>>>? {
        val alle = TradeRepublicImport.csv(text, trenner)
        val i = alle.indexOfFirst { r -> istKopf(r.map { it.trim().lowercase() }) }
        if (i < 0) return null
        return Spalten(alle[i]) to alle.drop(i + 1)
    }

    // Exports with orders only: a computed deposit equal to the lowest balance is added at the front,
    // so that the balance does not fall below zero.
    private fun withDeposits(z: List<Zeile>): List<Zeile> {
        if (z.isEmpty()) return z
        var geld = 0.0
        var tiefst = 0.0
        for (r in z.sortedBy { it.zeit }) { geld += r.betrag + r.gebuehr + r.steuer; tiefst = minOf(tiefst, geld) }
        if (tiefst >= -0.005) return z
        val erst = z.minOf { it.zeit }
        return listOf(zeile(erst - 1, "DEPOSIT", name = "Einzahlung (aus den Orders errechnet)", betrag = Math.round(-tiefst * 100) / 100.0, id = "einzahlung")) + z
    }

    // ------------------------------------------------------------ Scalable Capital

    // Broker > Transaktionen > Export:
    // date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency.
    private fun scalable(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ';') { "assettype" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date"); val iZeit = s.idx("time"); val iStatus = s.idx("status"); val iRef = s.idx("reference")
        val iName = s.idx("description"); val iTyp = s.idx("type"); val iIsin = s.idx("isin"); val iStueck = s.idx("shares")
        val iPreis = s.idx("price"); val iBetrag = s.idx("amount"); val iGeb = s.idx("fee"); val iSteuer = s.idx("tax")
        return daten.mapIndexedNotNull { n, r ->
            if (!r.fieldOf(iStatus).equals("executed", true)) return@mapIndexedNotNull null
            val zeit = timeOf(r.fieldOf(iDat), r.fieldOf(iZeit))
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val typ = r.fieldOf(iTyp).lowercase()
            val stueck = numberFrom(r.fieldOf(iStueck), true) ?: 0.0
            val betrag = numberFrom(r.fieldOf(iBetrag), true) ?: 0.0
            val gebuehr = -kotlin.math.abs(numberFrom(r.fieldOf(iGeb), true) ?: 0.0)
            val steuer = -(numberFrom(r.fieldOf(iSteuer), true) ?: 0.0)
            val id = kennung(r)
            val name = r.fieldOf(iName); val isin = r.fieldOf(iIsin)
            when {
                typ == "buy" || typ == "savings plan" -> if (stueck == 0.0) b.nicht(r) else
                    zeile(zeit, "BUY", name, isin, kotlin.math.abs(stueck), numberFrom(r.fieldOf(iPreis), true), -kotlin.math.abs(betrag), gebuehr, steuer, id)
                typ == "sell" -> if (stueck == 0.0) b.nicht(r) else
                    zeile(zeit, "SELL", name, isin, -kotlin.math.abs(stueck), numberFrom(r.fieldOf(iPreis), true), kotlin.math.abs(betrag), gebuehr, steuer, id)
                typ == "distribution" -> zeile(zeit, "DIVIDEND", name, isin, betrag = betrag, gebuehr = gebuehr, steuer = steuer, id = id)
                typ == "interest" -> zeile(zeit, "INTEREST", name, betrag = betrag, steuer = steuer, id = id)
                typ == "deposit" -> zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(betrag), id = id)
                typ == "withdrawal" -> zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(betrag), id = id)
                typ == "fee" -> zeile(zeit, "FEE", name, betrag = -kotlin.math.abs(betrag), id = id)
                typ.startsWith("tax") -> zeile(zeit, "TAX", name, betrag = betrag, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ Trading 212

    // Verlauf > Export (history; CSV, English columns, columns depend on period): Action, Time, ISIN, Ticker, Name,
    // No. of shares, Price / share, Total (in account currency, without sign on buy and sell, with fees),
    // plus fee columns with their own currency column. Dividends net.
    private fun trading212(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') { it.firstOrNull() == "action" } ?: return emptyList()
        val kennung = Kennungen()
        val kopf = TradeRepublicImport.csv(text, ',').first().map { it.trim().lowercase() }
        val iAkt = s.idx("action"); val iZeit = s.containsAny("time"); val iIsin = s.idx("isin"); val iTicker = s.idx("ticker")
        val iName = s.idx("name"); val iStueck = s.idx("no. of shares"); val iTotal = s.idx("total").takeIf { it >= 0 } ?: kopf.indexOfFirst { it.startsWith("total (") }
        val iTotalW = s.idx("currency (total)")
        val gebuehren = listOf("transaction fee", "finra fee", "stamp duty", "stamp duty reserve tax", "french transaction tax", "currency conversion fee", "deposit fee", "charge amount")
        val gebSpalten = kopf.indices.filter { i -> val h = kopf[i]; gebuehren.any { h == it || h.startsWith("$it (") } }
        return daten.mapIndexedNotNull { n, r ->
            val akt = r.fieldOf(iAkt).lowercase()
            val zeit = timeOf(r.fieldOf(iZeit))
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val total = numberFrom(r.fieldOf(iTotal), false) ?: 0.0
            val waehrung = r.fieldOf(iTotalW)
            val geb = gebSpalten.sumOf { i ->
                val w = kopf.indexOf("currency (${kopf[i]})").let { r.fieldOf(it) }
                if (w.isBlank() || waehrung.isBlank() || w.equals(waehrung, true)) numberFrom(r.fieldOf(i), false)?.let { kotlin.math.abs(it) } ?: 0.0 else 0.0
            }
            val isin = r.fieldOf(iIsin).ifBlank { r.fieldOf(iTicker) }
            val name = r.fieldOf(iName)
            val stueck = numberFrom(r.fieldOf(iStueck), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val id = kennung(r)
            when {
                akt.endsWith(" buy") || akt == "buy" -> if (stueck == 0.0) b.nicht(r) else {
                    val wert = kotlin.math.abs(total) - geb
                    zeile(zeit, "BUY", name, isin, stueck, wert / stueck, -wert, -geb, id = id)
                }
                akt.endsWith(" sell") || akt == "sell" -> if (stueck == 0.0) b.nicht(r) else {
                    val wert = kotlin.math.abs(total) + geb
                    zeile(zeit, "SELL", name, isin, -stueck, wert / stueck, wert, -geb, id = id)
                }
                akt.startsWith("dividend") -> {
                    // „Total“ is the amount after withholding tax; if that is in the same currency, it belongs to the booking.
                    val qs = kopf.indexOf("withholding tax").takeIf { it >= 0 }?.let { i ->
                        val w = r.fieldOf(kopf.indexOf("currency (withholding tax)"))
                        if (w.isNotBlank() && w.equals(waehrung, true)) numberFrom(r.fieldOf(i), false)?.let { kotlin.math.abs(it) } else null
                    } ?: 0.0
                    zeile(zeit, "DIVIDEND", name, isin, betrag = total + qs, steuer = -qs, id = id)
                }
                akt == "deposit" -> zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(total), gebuehr = -geb, id = id)
                akt == "withdrawal" -> zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(total), id = id)
                "interest" in akt -> zeile(zeit, "INTEREST", "Zinsen", betrag = total, id = id)
                akt == "spending cashback" -> zeile(zeit, "CASHBACK", "Cashback", betrag = total, id = id)
                akt.startsWith("card ") || akt == "result adjustment" -> if (total == 0.0) null else zeile(zeit, if (total > 0) "DEPOSIT" else "WITHDRAWAL", akt, betrag = total, id = id)
                // Stock split: the rows state the whole position before and after, the cost basis moves along.
                akt == "stock split close" -> zeile(zeit, "EXCHANGE", name, isin, -stueck, id = id)
                akt == "stock split open" -> zeile(zeit, "EXCHANGE", name, isin, stueck, id = id)
                akt == "new card cost" || akt == "card fee" -> if (total == 0.0) null else zeile(zeit, "FEE", akt, betrag = -kotlin.math.abs(total), id = id)
                // Pure currency exchanges change only the split of currencies, not the wealth.
                akt.startsWith("currency conversion") -> null
                akt == "transfer in" || akt == "stock distribution" || akt == "custom stock distribution" || akt == "spin off" ->
                    if (stueck == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_IN", name, isin, stueck, 0.0, id = id)
                akt == "transfer out" -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, isin, -stueck, 0.0, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ DEGIRO

    // Column after header i: in DEGIRO the currency or amount is there without a name of its own.
    private fun nach(i: Int) = if (i >= 0) i + 1 else -1

    // Posteingang > Transaktionen (Transactions.csv): Datum, Uhrzeit, Produkt, ISIN, Anzahl (sale negative),
    // Kurs, Wert EUR, Gebuehren, Gesamt.
    private fun degiro(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date", "datum"); val iZeit = s.idx("time", "uhrzeit", "tijd"); val iName = s.idx("product", "produkt")
        val iIsin = s.idx("isin"); val iStueck = s.idx("quantity", "anzahl", "aantal")
        val iWert = s.idx("value eur", "wert eur", "wert in eur", "waarde eur", "value", "wert", "waarde")
        val iGeb = s.containsAny("transaction and/or", "transaktionsgebühren", "transaktionskosten", "transaktionsgebuhren", "transactiekosten", "transaction costs")
        val iFx = s.containsAny("autofx")
        val iGesamt = s.idx("total eur", "gesamt eur", "gesamt in eur", "totaal eur", "total", "gesamt", "totaal")
        val iOrder = s.idx("order id", "order-id")
        val englisch = s.idx("date") >= 0
        return daten.mapIndexedNotNull { n, r ->
            val zeit = timeOf(r.fieldOf(iDat), r.fieldOf(iZeit))
            // Long product names wrap into a continuation line without a date
            if (zeit == 0L) return@mapIndexedNotNull if (r.count { it.isNotBlank() } >= 4) b.nicht(r) else null
            fun z(i: Int) = numberFrom(r.fieldOf(i), !englisch)
            val stueck = z(iStueck) ?: return@mapIndexedNotNull b.nicht(r)
            if (stueck == 0.0) return@mapIndexedNotNull b.nicht(r)
            val geb = -(kotlin.math.abs(z(iGeb) ?: 0.0) + kotlin.math.abs(z(iFx) ?: 0.0))
            val wert = z(iWert) ?: z(iGesamt)?.let { it - geb } ?: return@mapIndexedNotNull b.nicht(r)
            val order = r.fieldOf(iOrder).ifBlank { r.lastOrNull { Regex("^[0-9a-f]{8}-[0-9a-f-]{27}$").matches(it.trim()) }.orEmpty().trim() }
            zeile(zeit, if (stueck > 0) "BUY" else "SELL", r.fieldOf(iName), r.fieldOf(iIsin), stueck, kotlin.math.abs(wert / stueck),
                if (stueck > 0) -kotlin.math.abs(wert) else kotlin.math.abs(wert), geb, id = kennung(r))
        }
    }

    // Posteingang > Kontoauszug (Account.csv): dividends, taxes, interest, deposits and withdrawals, fees in euro.
    // Buys and sells are in the transaction export. A dividend in foreign currency counts with the
    // euro amount of the following currency exchange.
    private fun degiroAccount(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date", "datum"); val iZeit = s.idx("time", "uhrzeit", "tijd"); val iName = s.idx("product", "produkt")
        val iIsin = s.idx("isin"); val iText = s.idx("description", "beschreibung", "omschrijving")
        val iW = s.idx("change", "änderung", "anderung", "mutatie"); val iBetrag = nach(iW)
        val englisch = s.idx("date") >= 0
        // Dividends in foreign currency waiting for their currency exchange: name, ISIN, day
        val offen = ArrayList<Triple<String, String, Long>>()
        val aus = ArrayList<Zeile>()
        daten.forEachIndexed { n, r ->
            val zeit = timeOf(r.fieldOf(iDat), r.fieldOf(iZeit))
            if (zeit == 0L) { if (r.count { it.isNotBlank() } >= 4) b.nicht(r); return@forEachIndexed }
            val t = r.fieldOf(iText).lowercase()
            val waehrung = r.fieldOf(iW).uppercase()
            val betrag = numberFrom(r.fieldOf(iBetrag), !englisch) ?: return@forEachIndexed
            val name = r.fieldOf(iName); val isin = r.fieldOf(iIsin)
            val id = kennung(r)
            fun hasEntry(vararg w: String) = w.any { it in t }
            val steuer = hasEntry("dividend tax", "dividendensteuer", "dividendbelasting", "quellensteuer", "impôts sur dividende", "impuesto", "imposto", "imposte")
            val dividende = !steuer && hasEntry("dividend", "ausschüttung", "ausschuttung", "distribution", "uitkering")
            val wechsel = hasEntry("fx credit", "fx debit", "fx-gutschrift", "fx-belastung", "währungswechsel", "wahrungswechsel", "valuta creditering", "valuta debitering", "cambio de divisa", "de divisa", "de devise", "cambio valuta")
            if (waehrung != "EUR") {
                if (dividende || steuer) {
                    val tag = zeit / 86_400_000L
                    if (offen.none { it.second == isin && it.third == tag }) offen += Triple(name, isin, tag)
                }
                return@forEachIndexed
            }
            when {
                wechsel -> {
                    // Euro side of the exchange of a dividend in foreign currency (up to 5 days later)
                    val tag = zeit / 86_400_000L
                    val d = offen.firstOrNull { tag - it.third in 0..5 }
                    if (d != null && betrag != 0.0) {
                        offen.remove(d)
                        aus += zeile(zeit, "DIVIDEND", d.first, d.second, betrag = betrag, id = id)
                    }
                }
                hasEntry("buy ", "sell ", "kauf ", "verkauf ", "koop ", "verkoop ", "transaction and/or", "transaktionsgebühr", "transaktionsgebuhr", "transactiekosten",
                    "cash sweep", "geldmarktfonds", "money market", "fonds mon", "fondos monet", "fundos monet", "reservation", "reservierung", "interne", "internal", "aktiensplit", "split",
                    "compra ", "venta ", "venda ", "achat ", "vente ", "acquisto ", "vendita ", "comiss", "comision", "courtage", "frais de transaction", "commissioni", "courtesy") -> Unit
                steuer -> aus += zeile(zeit, "TAX", name, isin, betrag = betrag, id = id)
                dividende -> aus += zeile(zeit, "DIVIDEND", name, isin, betrag = betrag, id = id)
                hasEntry("interest", "zinsen", "rente", "juros", "intereses", "intérêts", "interessi") -> aus += zeile(zeit, "INTEREST", r.fieldOf(iText), betrag = betrag, id = id)
                hasEntry("withdrawal", "auszahlung", "terugstorting", "opname", "retirada", "retrait", "prelievo") -> aus += zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(betrag), id = id)
                hasEntry("deposit", "einzahlung", "storting", "depósito", "dépôt", "deposito", "ingreso") -> aus += zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(betrag), id = id)
                hasEntry("fee", "gebühr", "gebuhr", "kosten", "einrichtung", "connection") && betrag != 0.0 -> aus += zeile(zeit, "FEE", r.fieldOf(iText), betrag = betrag, id = id)
                // Everything else with an amount in euro (transfers, special texts) is unknown and is reported
                betrag != 0.0 && t.isNotBlank() -> b.nicht(r)
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Interactive Brokers

    // Flex Query as CSV with the sections Trades and Cash Transactions, each with its own header row,
    // optionally with HEADER and DATA in front. Amounts converted to euro with FXRateToBase.
    private fun ibkr(text: String, b: Bericht): List<Zeile> {
        val alle = TradeRepublicImport.csv(text, ',')
        val kennung = Kennungen()
        val aus = ArrayList<Zeile>()
        var kopf: Spalten? = null
        var namen: List<String> = emptyList()
        alle.forEachIndexed { n, roh ->
            var r = roh
            val art = r.firstOrNull()?.trim()?.uppercase()
            if (art == "HEADER" || art == "DATA") r = r.drop(2)
            val klein = r.map { it.trim().lowercase() }
            if (art == "HEADER" || art != "DATA" && ("currencyprimary" in klein || "clientaccountid" in klein || "buy/sell" in klein || "type" in klein && "amount" in klein)) {
                kopf = Spalten(r); namen = klein; return@forEachIndexed
            }
            val s = kopf ?: return@forEachIndexed
            fun f(vararg k: String) = r.fieldOf(s.idx(*k))
            fun z(vararg k: String) = numberFrom(f(*k), false)
            val fxZeile = z("fxratetobase")?.takeIf { it > 0 }
            val fx = fxZeile ?: 1.0
            val zeit = timeOf(f("datetime", "tradedate", "settledate", "date", "reportdate").let(::ibDate))
            if (zeit == 0L) { b.nicht(r); return@forEachIndexed }
            val waehrung = f("currencyprimary", "currency").uppercase()
            if (fxZeile == null && waehrung.isNotBlank() && waehrung != "EUR") b.ohneWechselkurs++
            val isin = f("isin").ifBlank { f("symbol") }
            val name = f("description").ifBlank { f("symbol") }
            // Without ISIN, symbol and description it is not a security (currency trade)
            if ("buy/sell" in namen && isin.isBlank() && name.isBlank()) { b.nicht(r); return@forEachIndexed }
            val id = kennung(r)
            if ("buy/sell" in namen) {
                val seite = f("buy/sell").uppercase()
                if ("(CA" in seite) { b.nicht(r); return@forEachIndexed }
                val ebene = f("levelofdetail").uppercase()
                if (ebene.isNotBlank() && ebene != "EXECUTION") return@forEachIndexed
                val klasse = f("assetclass").uppercase()
                if (klasse.isNotBlank() && klasse != "STK" && klasse != "FUND") { b.nicht(r); return@forEachIndexed }
                val stueck = z("quantity") ?: run { b.nicht(r); return@forEachIndexed }
                if (stueck == 0.0) { b.nicht(r); return@forEachIndexed }
                val wert = (z("proceeds") ?: (-(z("tradeprice") ?: 0.0) * stueck)) * fx
                val geb = -kotlin.math.abs((z("ibcommission") ?: 0.0) * fx)
                val steuer = -kotlin.math.abs((z("taxes") ?: 0.0) * fx)
                aus += zeile(zeit, if (stueck > 0) "BUY" else "SELL", name, isin, stueck, kotlin.math.abs(wert / stueck), wert, geb, steuer, id)
            } else if ("type" in namen && "amount" in namen) {
                val typ = f("type").lowercase()
                val betrag = (z("amount") ?: run { b.nicht(r); return@forEachIndexed }) * fx
                if (betrag == 0.0) return@forEachIndexed
                aus += when {
                    "withholding" in typ -> zeile(zeit, "TAX", name, isin, betrag = betrag, id = id)
                    "dividend" in typ -> zeile(zeit, "DIVIDEND", name, isin, betrag = betrag, id = id)
                    "interest" in typ -> zeile(zeit, "INTEREST", name, betrag = betrag, id = id)
                    "deposit" in typ || "withdrawal" in typ -> zeile(zeit, if (betrag > 0) "DEPOSIT" else "WITHDRAWAL", betrag = betrag, id = id)
                    "fee" in typ || "commission" in typ -> zeile(zeit, "FEE", name, betrag = betrag, id = id)
                    else -> { b.nicht(r); return@forEachIndexed }
                }
            }
        }
        return aus
    }

    // IBKR also writes dates as 20240201 and 20240201;041431.
    private fun ibDate(s: String): String {
        val m = Regex("""^(\d{4})(\d{2})(\d{2})(?:[;, T]+(\d{2}):?(\d{2}):?(\d{2}))?""").find(s.trim()) ?: return s
        val g = m.groupValues
        return "${g[1]}-${g[2]}-${g[3]}" + if (g[4].isNotEmpty()) " ${g[4]}:${g[5]}:${g[6]}" else ""
    }

    // ------------------------------------------------------------ Revolut

    // Invest > Dokumente > Kontoauszug (CSV): Date, Ticker, Type, Quantity, Price per share, Total Amount, Currency,
    // FX Rate. Without ISIN, amounts with currency signs, converted with the row's rate in units per euro.
    private fun revolut(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date"); val iTicker = s.idx("ticker"); val iTyp = s.idx("type"); val iStueck = s.idx("quantity")
        val iPreis = s.idx("price per share"); val iTotal = s.idx("total amount"); val iW = s.idx("currency"); val iFx = s.idx("fx rate")
        return daten.mapIndexedNotNull { n, r ->
            val datum = r.fieldOf(iDat)
            // Old files: 31/01/2023 12:00:00
            val zeit = timeOf(datum)
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val w = r.fieldOf(iW).uppercase()
            val fx = numberFrom(r.fieldOf(iFx), false)?.takeIf { it > 0 && w != "EUR" } ?: 1.0
            if (w.isNotBlank() && w != "EUR" && numberFrom(r.fieldOf(iFx), false)?.takeIf { it > 0 } == null && r.fieldOf(iTyp).uppercase().let { it.startsWith("BUY") || it.startsWith("SELL") }) b.ohneWechselkurs++
            fun eur(i: Int) = numberFrom(r.fieldOf(i), false)?.let { it / fx }
            val typ = r.fieldOf(iTyp).uppercase()
            val ticker = r.fieldOf(iTicker)
            val stueck = numberFrom(r.fieldOf(iStueck), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val total = eur(iTotal) ?: 0.0
            val id = kennung(r)
            when {
                typ.startsWith("BUY") -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "BUY", ticker, ticker, stueck, kotlin.math.abs(total) / stueck, -kotlin.math.abs(total), id = id)
                typ.startsWith("SELL") -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "SELL", ticker, ticker, -stueck, kotlin.math.abs(total) / stueck, kotlin.math.abs(total), id = id)
                typ.startsWith("DIVIDEND TAX") -> zeile(zeit, "TAX", ticker, ticker, betrag = total, id = id)
                typ.startsWith("DIVIDEND") -> zeile(zeit, "DIVIDEND", ticker, ticker, betrag = total, id = id)
                typ == "CASH TOP-UP" -> zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(total), id = id)
                typ == "CASH WITHDRAWAL" -> zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(total), id = id)
                typ.startsWith("CUSTODY") -> zeile(zeit, "FEE", "Verwahrentgelt", betrag = if ("REVERSAL" in typ) kotlin.math.abs(total) else -kotlin.math.abs(total), id = id)
                typ == "STOCK SPLIT" -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "SPLIT", ticker, ticker, numberFrom(r.fieldOf(iStueck), false), 0.0, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ ING

    // Ordermanager > Ausgefuehrte Orders (executed orders, CSV): Orderart (Kauf, Verkauf), Ausfuehrungsdatum, ISIN, Wertpapiername,
    // Stueck, Ausfuehrungskurs, Status. Without fees.
    private fun ing(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ';') { "orderart" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iArt = s.idx("orderart"); val iDat = s.idx("ausführungsdatum", "ausfuhrungsdatum"); val iNr = s.idx("ordernummer")
        val iIsin = s.idx("isin"); val iName = s.idx("wertpapiername"); val iStueck = s.idx("stück/nominale", "stuck/nominale", "stück", "stueck")
        val iKurs = s.idx("ausführungskurs", "ausfuhrungskurs"); val iStatus = s.idx("status")
        return daten.mapIndexedNotNull { n, r ->
            if (iStatus >= 0 && !r.fieldOf(iStatus).lowercase().startsWith("ausgef")) return@mapIndexedNotNull null
            val zeit = timeOf(r.fieldOf(iDat)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            val stueck = numberFrom(r.fieldOf(iStueck), true)?.let { kotlin.math.abs(it) } ?: return@mapIndexedNotNull b.nicht(r)
            val kurs = numberFrom(r.fieldOf(iKurs), true) ?: return@mapIndexedNotNull b.nicht(r)
            val id = kennung(r)
            when (r.fieldOf(iArt).lowercase()) {
                "kauf" -> zeile(zeit, "BUY", r.fieldOf(iName), r.fieldOf(iIsin), stueck, kurs, -stueck * kurs, id = id)
                "verkauf" -> zeile(zeit, "SELL", r.fieldOf(iName), r.fieldOf(iIsin), -stueck, kurs, stueck * kurs, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ flatex

    // Depotumsaetze (CSV): Buchtag, ISIN, Bezeichnung, Nominal (sale negative), Buchungsinformationen, Kurs.
    // Without fees.
    private fun flatex(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ';') { "buchtag" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("buchtag"); val iIsin = s.idx("isin"); val iName = s.idx("bezeichnung"); val iNom = s.idx("nominal", "nominale")
        val iText = s.idx("buchungsinformationen"); val iNr = s.idx("ta-nr.", "ta-nr"); val iKurs = s.idx("kurs")
        return daten.mapIndexedNotNull { n, r ->
            val zeit = timeOf(r.fieldOf(iDat)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            val stueck = numberFrom(r.fieldOf(iNom), true) ?: return@mapIndexedNotNull b.nicht(r)
            if (stueck == 0.0) return@mapIndexedNotNull b.nicht(r)
            val kurs = numberFrom(r.fieldOf(iKurs), true) ?: 0.0
            val t = r.fieldOf(iText).lowercase()
            val id = kennung(r)
            val name = r.fieldOf(iName); val isin = r.fieldOf(iIsin)
            when {
                "kauf" in t && "verkauf" !in t -> zeile(zeit, "BUY", name, isin, kotlin.math.abs(stueck), kurs, -kotlin.math.abs(stueck) * kurs, id = id)
                "verkauf" in t -> zeile(zeit, "SELL", name, isin, -kotlin.math.abs(stueck), kurs, kotlin.math.abs(stueck) * kurs, id = id)
                // Deposits in kind, custody changes, corporate actions: shares without money
                else -> zeile(zeit, if (stueck > 0) "TRANSFER_IN" else "TRANSFER_OUT", name, isin, stueck, 0.0, id = id)
            }
        }
    }

    // ------------------------------------------------------------ Bitpanda

    // Verlauf > Export (CSV, a few lines of preamble): Transaction ID, Timestamp, Transaction Type, Amount Fiat, Fiat,
    // Amount Asset, Asset, Asset class, Fee, Fee asset. Read are crypto, deposits and withdrawals in euro.
    private fun bitpanda(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') { "transaction id" in it && "amount fiat" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iId = s.idx("transaction id"); val iZeit = s.idx("timestamp"); val iTyp = s.idx("transaction type")
        val iFiat = s.idx("amount fiat"); val iFiatW = s.idx("fiat"); val iMenge = s.idx("amount asset"); val iAsset = s.idx("asset")
        val iKlasse = s.idx("asset class"); val iGeb = s.idx("fee"); val iGebW = s.idx("fee asset")
        return daten.mapIndexedNotNull { n, r ->
            val zeit = timeOf(r.fieldOf(iZeit)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            if (!r.fieldOf(iFiatW).equals("EUR", true)) return@mapIndexedNotNull b.nicht(r)
            val typ = r.fieldOf(iTyp).lowercase()
            val fiat = numberFrom(r.fieldOf(iFiat), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val menge = numberFrom(r.fieldOf(iMenge), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val asset = r.fieldOf(iAsset).uppercase()
            val krypto = r.fieldOf(iKlasse).lowercase().startsWith("crypto")
            val geb = if (r.fieldOf(iGebW).equals("EUR", true)) -kotlin.math.abs(numberFrom(r.fieldOf(iGeb), false) ?: 0.0) else 0.0
            val id = r.fieldOf(iId).ifBlank { kennung(r) }
            when {
                typ == "deposit" && (asset == "EUR" || !krypto) && r.fieldOf(iKlasse).equals("fiat", true) -> zeile(zeit, "DEPOSIT", betrag = fiat, gebuehr = geb, id = id)
                typ == "withdrawal" && r.fieldOf(iKlasse).equals("fiat", true) -> zeile(zeit, "WITHDRAWAL", betrag = -fiat, gebuehr = geb, id = id)
                !krypto || menge == 0.0 -> b.nicht(r)
                typ == "buy" -> zeile(zeit, "BUY", asset, asset, menge, fiat / menge, -fiat, geb, id = id, klasse = "CRYPTO")
                typ == "sell" -> zeile(zeit, "SELL", asset, asset, -menge, fiat / menge, fiat, geb, id = id, klasse = "CRYPTO")
                typ == "rewards" || typ == "reward" -> zeile(zeit, "REWARD", asset, asset, menge, 0.0, id = id, klasse = "CRYPTO")
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ Kraken (trade history, 0.84)
    //
    // Columns per Kraken help "How to interpret trades history fields" (support.kraken.com, checked 2026-11-27):
    // txid, ordertxid, pair, time, type, ordertype, price, cost, fee, vol, margin, misc, ledgers. cost and fee are in the
    // quote currency, vol in the base currency, cost is price times quantity without fee. Only pairs against euro are read
    // (XBTEUR, XXBTZEUR); other quotes and margin trades count as not read. No real export was available.
    private fun kraken(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text, ',') { "txid" in it && "pair" in it && "vol" in it } ?: return emptyList()
        val iId = s.idx("txid"); val iPaar = s.idx("pair"); val iZeit = s.idx("time"); val iTyp = s.idx("type")
        val iKurs = s.idx("price"); val iKosten = s.idx("cost"); val iGeb = s.idx("fee"); val iMenge = s.idx("vol"); val iMargin = s.idx("margin")
        return daten.mapNotNull { r ->
            val zeit = timeOf(r.fieldOf(iZeit)).takeIf { it > 0 } ?: return@mapNotNull b.nicht(r)
            val paar = r.fieldOf(iPaar).uppercase()
            val basis = krakenBase(paar) ?: return@mapNotNull b.nicht(r)
            if ((numberFrom(r.fieldOf(iMargin), false) ?: 0.0) != 0.0) return@mapNotNull b.nicht(r)
            val menge = numberFrom(r.fieldOf(iMenge), false)?.let { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: return@mapNotNull b.nicht(r)
            val kosten = numberFrom(r.fieldOf(iKosten), false)?.let { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: return@mapNotNull b.nicht(r)
            val geb = -kotlin.math.abs(numberFrom(r.fieldOf(iGeb), false) ?: 0.0)
            val id = r.fieldOf(iId).ifBlank { return@mapNotNull b.nicht(r) }
            when (r.fieldOf(iTyp).lowercase()) {
                "buy" -> zeile(zeit, "BUY", basis, basis, menge, kosten / menge, -kosten, geb, id = id, klasse = "CRYPTO")
                "sell" -> zeile(zeit, "SELL", basis, basis, -menge, kosten / menge, kosten, geb, id = id, klasse = "CRYPTO")
                else -> b.nicht(r)
            }
        }
    }

    // Code of the base currency of a euro pair (XXBTZEUR, XBTEUR, ETHEUR), otherwise null
    internal fun krakenBase(paar: String): String? {
        val p = paar.trim().uppercase()
        val b = when {
            p.endsWith("ZEUR") && p.length == 8 -> p.dropLast(4)
            p.endsWith("EUR") && p.length >= 6 -> p.dropLast(3)
            else -> return null
        }.let { if (it.length == 4 && it.startsWith("X")) it.drop(1) else it }
        if (b.length !in 2..6 || !b.all { it.isLetterOrDigit() }) return null
        return when (b) { "XBT" -> "BTC"; "XDG" -> "DOGE"; else -> b }
    }

    // ------------------------------------------------------------ CSV formats by column names (0.84)
    //
    // Sources of the column lists, all checked on 2026-11-27:
    // - Finanzfluss/extraETF template: https://www.finanzfluss.de/copilot/hilfe/csv-import/ (columns Datum, ISIN, Name, Typ,
    //   Transaktion, Preis, Anzahl, Gebuehren, Steuern, Waehrung, Wechselkurs; UTF-8, semicolon, date TT.MM.JJJJ) and its
    //   sample file (German numbers, Transaktion Kauf/Verkauf/Dividende, Typ Aktie). For extraETF, the search result page
    //   support.extraetf.com (import from CSV) names Datum, ISIN, Name, Transaktion, Preis, Anzahl, Gebuehren, Steuern, Wechselkurs with the values
    //   Kauf, Verkauf, Dividende, Kupon, Einbuchung, Ausbuchung; the page itself was not retrievable (403), so the real
    //   extraETF export is not verified. The template is therefore recognized by the core columns.
    // - Parqet: https://faq.parqet.com/de/articles/870989 (import: type, date or datetime, identifier/isin/wkn, price, shares,
    //   tax, fee, optional amount, currency, assetType, fxrate, time; types Buy, Sell, Dividend, Interest, TransferIn, TransferOut, Cost)
    //   and https://parqet.com/en/blog/export (export: datetime, date, time, price, shares, amount, tax, fee, realizedgains, type, broker,
    //   isin, wkn, originalcurrency, currency, fxrate, holding, holdingname, holdingnickname, exchange, avgholdingperiod).
    //   Layout also after tresor-import (AGPL-3.0, github.com/tresorone/tresor-import, src/apps/generic/csv). No real export was available.
    // - Portfolio Performance: column names after the sample files of tresor-import (tests/apps/portfolioPerformance, AGPL-3.0):
    //   Datum, Typ, Wert, Buchungswaehrung, Bruttobetrag, Waehrung Bruttobetrag, Wechselkurs, Gebuehren, Steuern, Stueck, ISIN, WKN,
    //   Ticker-Symbol, Wertpapiername, Notiz, English Date, Type, Value, Transaction Currency, Gross Amount, Currency Gross Amount,
    //   Exchange Rate, Fees, Taxes, Shares, Ticker Symbol, Security Name, Note. Looked at, but no code taken over
    //   (Portfolio Performance is under the EPL).

    // Column names of the header row, lowercase, without quotation marks and byte order mark.
    private fun csvHeaderFields(text: String): List<String> {
        val zeile = text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return TradeRepublicImport.csv(zeile, detectDelimiter(text)).firstOrNull().orEmpty().map { it.trim().trimStart('\uFEFF').lowercase() }
    }

    private fun detectByColumns(text: String): Format? {
        val f = csvHeaderFields(text).toSet()
        fun allOf(vararg w: String) = w.all { it in f }
        fun hasAnyColumn(vararg w: String) = w.any { it in f }
        return when {
            (allOf("datum", "typ", "wert", "steuern", "isin") && hasAnyColumn("stück", "stueck", "stuck")) ||
                allOf("date", "type", "value", "taxes", "shares", "isin") -> Format.PORTFOLIO_PERFORMANCE
            hasAnyColumn("datetime", "date") && allOf("type", "tax", "fee") && hasAnyColumn("isin", "identifier", "wkn", "holding") &&
                (allOf("price", "shares") || allOf("amount", "holding")) -> Format.PARQET
            allOf("datum", "isin", "transaktion", "preis", "anzahl") -> Format.VORLAGE
            else -> null
        }
    }

    // Number with comma or dot as decimal separator; a single dot before exactly three digits counts as a thousands dot
    // if tausender is set (Portfolio Performance writes 1.000 for a thousand shares).
    private fun parseGermanNumber(roh: String, tausender: Boolean = false): Double? {
        val t = roh.trim()
        return numberFrom(if (tausender && Regex("""^-?\d{1,3}(\.\d{3})+$""").matches(t)) t.replace(".", "") else t, true)
    }

    // Finanzfluss/extraETF template: Datum, ISIN, Name, Typ, Transaktion, Preis (per share), Anzahl, Gebuehren, Steuern
    // (both positive), Waehrung, Wechselkurs. For dividends, Preis holds the amount per share. Currencies other than euro:
    // assumption units per euro, as in the other formats; the source does not state the meaning of the exchange rate.
    private fun templateOf(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text) { "transaktion" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("datum"); val iIsin = s.idx("isin"); val iName = s.idx("name"); val iTyp = s.idx("typ")
        val iArt = s.idx("transaktion"); val iPreis = s.idx("preis"); val iAnz = s.idx("anzahl")
        val iGeb = s.idx("gebühren", "gebuehren", "gebuhren"); val iSt = s.idx("steuern")
        val iW = s.idx("währung", "waehrung", "wahrung"); val iFx = s.idx("wechselkurs")
        return daten.mapNotNull { r ->
            val zeit = timeOf(r.fieldOf(iDat))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val isin = r.fieldOf(iIsin); val name = r.fieldOf(iName)
            if (isin.isBlank() && name.isBlank()) return@mapNotNull b.nicht(r)
            val w = r.fieldOf(iW).uppercase()
            val kurs = parseGermanNumber(r.fieldOf(iFx))?.takeIf { it > 0 }
            val fremd = w.isNotBlank() && w != "EUR"
            val f = if (fremd && kurs != null) 1.0 / kurs else 1.0
            val preis = parseGermanNumber(r.fieldOf(iPreis))?.let { kotlin.math.abs(it) * f }
            val anz = parseGermanNumber(r.fieldOf(iAnz))?.let { kotlin.math.abs(it) }
            val geb = -kotlin.math.abs(parseGermanNumber(r.fieldOf(iGeb)) ?: 0.0) * f
            val steuer = -kotlin.math.abs(parseGermanNumber(r.fieldOf(iSt)) ?: 0.0) * f
            val typ = r.fieldOf(iTyp).lowercase()
            val klasse = when {
                "krypto" in typ || "crypto" in typ -> "CRYPTO"
                "etf" in typ || "fonds" in typ || "fund" in typ -> "FUND"
                else -> "STOCK"
            }
            val id = kennung(r)
            val z: Zeile? = when (r.fieldOf(iArt).lowercase()) {
                "kauf", "buy", "sparplan" ->
                    if (preis == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "BUY", name, isin, anz, preis, -preis * anz, geb, steuer, id, klasse)
                "verkauf", "sell" ->
                    if (preis == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "SELL", name, isin, -anz, preis, preis * anz, geb, steuer, id, klasse)
                // Dividend and coupon: amount per share times quantity, without a quantity the amount itself
                "dividende", "dividend", "kupon", "coupon" ->
                    if (preis == null) b.nicht(r) else zeile(zeit, "DIVIDEND", name, isin, betrag = preis * (anz ?: 1.0), gebuehr = geb, steuer = steuer, id = id, klasse = klasse)
                "einbuchung" ->
                    if (anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "EINLIEFERUNG", name, isin, anz, preis ?: 0.0, 0.0, geb, steuer, id, klasse)
                "ausbuchung" ->
                    if (anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, isin, -anz, 0.0, 0.0, geb, steuer, id, klasse)
                else -> b.nicht(r)
            }
            if (z != null && fremd && kurs == null) b.ohneWechselkurs++
            z
        }
    }

    // Parqet import and export: semicolon, date as date, datetime (ISO) or date with time; shares always positive,
    // tax and fee positive. Empty currency counts as euro. Splits appear in the export without a known form and are reported.
    // Cash holdings (assetType Cash): Buy as deposit, Sell as withdrawal, Cost as fee; the mapping is derived from the
    // instructions, not verified against a file.
    private fun parqet(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text) { "type" in it && "tax" in it && "fee" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDt = s.idx("datetime"); val iDat = s.idx("date"); val iUhr = s.idx("time"); val iPreis = s.idx("price"); val iAnz = s.idx("shares")
        val iBetrag = s.idx("amount"); val iSt = s.idx("tax"); val iGeb = s.idx("fee"); val iTyp = s.idx("type")
        val iIsin = s.idx("isin"); val iKenn = s.idx("identifier"); val iWkn = s.idx("wkn"); val iName = s.idx("holdingname", "holdingnickname")
        val iW = s.idx("currency"); val iFx = s.idx("fxrate"); val iArt = s.idx("assettype")
        return daten.mapNotNull { r ->
            val zeit = timeOf(r.fieldOf(iDt).ifBlank { r.fieldOf(iDat) }, r.fieldOf(iUhr))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val kenn = r.fieldOf(iIsin).ifBlank { r.fieldOf(iKenn) }.ifBlank { r.fieldOf(iWkn) }
            val name = r.fieldOf(iName).ifBlank { kenn }
            val w = r.fieldOf(iW).uppercase()
            val kurs = parseGermanNumber(r.fieldOf(iFx))?.takeIf { it > 0 }
            val fremd = w.isNotBlank() && w != "EUR"
            val f = if (fremd && kurs != null) 1.0 / kurs else 1.0
            val preis = parseGermanNumber(r.fieldOf(iPreis))?.let { kotlin.math.abs(it) * f }
            val anz = parseGermanNumber(r.fieldOf(iAnz))?.let { kotlin.math.abs(it) }
            // Total amount: price times shares, otherwise the column amount
            val wert = (if (preis != null && anz != null) preis * anz else parseGermanNumber(r.fieldOf(iBetrag))?.let { kotlin.math.abs(it) * f })
            val geb = -kotlin.math.abs(parseGermanNumber(r.fieldOf(iGeb)) ?: 0.0) * f
            val steuer = -kotlin.math.abs(parseGermanNumber(r.fieldOf(iSt)) ?: 0.0) * f
            val typ = r.fieldOf(iTyp).lowercase()
            val art = r.fieldOf(iArt).lowercase()
            val bar = art == "cash" || (art.isBlank() && kenn.isBlank() && wert != null)
            val krypto = art == "crypto"
            val id = kennung(r)
            val z: Zeile? = when {
                bar -> when {
                    wert == null -> b.nicht(r)
                    typ == "buy" -> zeile(zeit, "DEPOSIT", betrag = wert, gebuehr = geb, id = id)
                    typ == "sell" -> zeile(zeit, "WITHDRAWAL", betrag = -wert, gebuehr = geb, id = id)
                    typ == "interest" -> zeile(zeit, "INTEREST", name, betrag = wert, steuer = steuer, id = id)
                    typ == "cost" -> zeile(zeit, "FEE", name, betrag = -(wert + kotlin.math.abs(geb + steuer)), id = id)
                    else -> b.nicht(r)
                }
                kenn.isBlank() -> b.nicht(r)
                else -> {
                    val klasse = if (krypto) "CRYPTO" else "STOCK"
                    when (typ) {
                        "buy" -> if (wert == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "BUY", name, kenn, anz, wert / anz, -wert, geb, steuer, id, klasse)
                        "sell" -> if (wert == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "SELL", name, kenn, -anz, wert / anz, wert, geb, steuer, id, klasse)
                        "dividend" -> if (wert == null) b.nicht(r) else zeile(zeit, "DIVIDEND", name, kenn, betrag = wert, gebuehr = geb, steuer = steuer, id = id, klasse = klasse)
                        "interest" -> if (wert == null) b.nicht(r) else zeile(zeit, "INTEREST", name, betrag = wert, steuer = steuer, id = id)
                        "transferin" -> if (anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "EINLIEFERUNG", name, kenn, anz, preis ?: 0.0, 0.0, geb, steuer, id, klasse)
                        "transferout" -> if (anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, kenn, -anz, 0.0, 0.0, geb, steuer, id, klasse)
                        else -> b.nicht(r)
                    }
                }
            }
            if (z != null && fremd && kurs == null) b.ohneWechselkurs++
            z
        }
    }

    // Portfolio Performance, Datei > Exportieren > Konto- oder Depotumsaetze (German or English column names, semicolon,
    // date 2020-06-17T09:38, numbers with comma). Wert is the amount with fees and taxes: on a buy subtract them,
    // on a sell add them, for a dividend it is net. Buy and sell without shares are the cash side of a securities trade
    // in the account export and are listed with shares in the portfolio export; they do not count. Names of the types other than the nine from the
    // sample files (interest, fees, taxes and their refunds) are known from the UI of Portfolio Performance,
    // but not verified in the local sources.
    private fun portfolioPerformance(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tableOf(text) { ("datum" in it || "date" in it) && ("typ" in it || "type" in it) && ("wert" in it || "value" in it) } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("datum", "date"); val iTyp = s.idx("typ", "type"); val iWert = s.idx("wert", "value")
        val iW = s.idx("buchungswährung", "buchungswaehrung", "transaction currency"); val iGeb = s.idx("gebühren", "gebuehren", "fees")
        val iSt = s.idx("steuern", "taxes"); val iAnz = s.idx("stück", "stueck", "stuck", "shares")
        val iIsin = s.idx("isin"); val iWkn = s.idx("wkn"); val iTicker = s.idx("ticker-symbol", "ticker symbol")
        val iName = s.idx("wertpapiername", "security name")
        return daten.mapNotNull { r ->
            val zeit = timeOf(r.fieldOf(iDat))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val typ = r.fieldOf(iTyp).lowercase()
            val wert = parseGermanNumber(r.fieldOf(iWert), true)?.let { kotlin.math.abs(it) } ?: return@mapNotNull b.nicht(r)
            val geb = kotlin.math.abs(parseGermanNumber(r.fieldOf(iGeb), true) ?: 0.0)
            val st = kotlin.math.abs(parseGermanNumber(r.fieldOf(iSt), true) ?: 0.0)
            val anz = parseGermanNumber(r.fieldOf(iAnz), true)?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            val symbol = r.fieldOf(iIsin).ifBlank { r.fieldOf(iWkn) }.ifBlank { r.fieldOf(iTicker) }
            val name = r.fieldOf(iName).ifBlank { symbol }
            val w = r.fieldOf(iW).uppercase()
            val id = kennung(r)
            val z: Zeile? = when (typ) {
                "kauf", "buy" -> if (anz == null) null else {
                    val netto = wert - geb - st
                    zeile(zeit, "BUY", name, symbol, anz, netto / anz, -netto, -geb, -st, id)
                }
                "verkauf", "sell" -> if (anz == null) null else {
                    val brutto = wert + geb + st
                    zeile(zeit, "SELL", name, symbol, -anz, brutto / anz, brutto, -geb, -st, id)
                }
                // Dividend: Wert is net, gross = Wert + Steuern + Gebuehren
                "dividende", "dividend" -> zeile(zeit, "DIVIDEND", name, symbol, betrag = wert + geb + st, gebuehr = -geb, steuer = -st, id = id)
                "einlage", "deposit" -> zeile(zeit, "DEPOSIT", betrag = wert, id = id)
                "entnahme", "removal" -> zeile(zeit, "WITHDRAWAL", betrag = -wert, id = id)
                "einlieferung", "delivery (inbound)" ->
                    if (anz == null) b.nicht(r) else zeile(zeit, "EINLIEFERUNG", name, symbol, anz, (wert - geb - st) / anz, 0.0, -geb, 0.0, id)
                "auslieferung", "delivery (outbound)" ->
                    if (anz == null) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, symbol, -anz, 0.0, 0.0, -geb, 0.0, id)
                // Transfer with shares moves securities, without shares money between own accounts
                "umbuchung (eingang)", "transfer (inbound)" ->
                    if (anz != null) zeile(zeit, "EINLIEFERUNG", name, symbol, anz, (wert - geb - st) / anz, 0.0, -geb, 0.0, id) else zeile(zeit, "DEPOSIT", betrag = wert, id = id)
                "umbuchung (ausgang)", "transfer (outbound)" ->
                    if (anz != null) zeile(zeit, "TRANSFER_OUT", name, symbol, -anz, 0.0, 0.0, -geb, 0.0, id) else zeile(zeit, "WITHDRAWAL", betrag = -wert, id = id)
                "zinsen", "interest" -> zeile(zeit, "INTEREST", name, betrag = wert, steuer = -st, id = id)
                "zinsbelastung", "interest charge" -> zeile(zeit, "INTEREST", name, betrag = -wert, id = id)
                "gebühren", "gebuehren", "fees" -> zeile(zeit, "FEE", name, betrag = -wert, id = id)
                "gebührenerstattung", "gebuehrenerstattung", "fees refund" -> zeile(zeit, "FEE", name, betrag = wert, id = id)
                "steuern", "taxes" -> zeile(zeit, "TAX", name, betrag = -wert, id = id)
                "steuerrückerstattung", "steuerrueckerstattung", "tax refund" -> zeile(zeit, "TAX", name, betrag = wert, id = id)
                else -> b.nicht(r)
            }
            // Cash side of a securities trade in the account export: no error, the booking is in the portfolio export
            if (z == null && (typ == "kauf" || typ == "buy" || typ == "verkauf" || typ == "sell") && anz == null) return@mapNotNull null
            if (z == null && typ in setOf("kauf", "buy", "verkauf", "sell")) return@mapNotNull b.nicht(r)
            if (z != null && w.isNotBlank() && w != "EUR") b.ohneWechselkurs++
            z
        }
    }
}
