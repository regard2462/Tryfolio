package app.tryfolio.engine

import app.tryfolio.engine.TradeRepublicImport.Zeile

// Flex report from Interactive Brokers as XML (Activity Flex Query, Flex Web Service version 3): open positions,
// trades, cash movements, cash and exchange rates. Pure functions without network. Account numbers are not read.
// The structure follows the service's description; it is not verified against a real report.
object FlexBericht {

    // ------------------------------------------------------------ XML

    // an element with its attributes (names in lowercase). The report carries all values in attributes.
    class Element(val name: String, private val attribute: Map<String, String>) {
        operator fun get(vararg namen: String): String = namen.firstNotNullOfOrNull { attribute[it.lowercase()]?.takeIf { v -> v.isNotBlank() } }?.trim().orEmpty()
        fun numberFrom(vararg namen: String): Double? = get(*namen).replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private val TAG = Regex("""<([A-Za-z][A-Za-z0-9_.-]*)((?:\s+[A-Za-z_:][A-Za-z0-9_.:-]*\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*/?>""")
    private val ATTRIBUT = Regex("""([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val ZEICHEN = Regex("""&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[a-z]{2,4});""")

    // resolve character references: the five named ones and numbers.
    internal fun toPlainText(s: String): String = if ('&' !in s) s else ZEICHEN.replace(s) { m ->
        when (val v = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (v.startsWith("#x")) v.drop(2).toIntOrNull(16) else if (v.startsWith("#")) v.drop(1).toIntOrNull() else null
                if (code != null && code in 0x20..0xFFFF) code.toChar().toString() else m.value
            }
        }
    }

    // all opening elements in the order of the text.
    internal fun xmlElements(xml: String): Sequence<Element> = TAG.findAllSparingly(xml).map { m ->
        val attribute = HashMap<String, String>()
        for (a in ATTRIBUT.findAll(m.groupValues[2])) attribute[a.groupValues[1].lowercase()] = toPlainText(a.groupValues[2].ifEmpty { a.groupValues[3] })
        Element(m.groupValues[1], attribute)
    }

    // text of a simple element such as <Status>Success</Status>.
    internal fun contentOf(xml: String, name: String): String =
        Regex("<$name(?:\\s[^>]*)?>([^<]*)</$name>").find(xml)?.groupValues?.get(1)?.let(::toPlainText)?.trim().orEmpty()

    // ------------------------------------------------------------ Response of the service

    // response to the request for a report, or error message on pickup.
    data class Antwort(val ok: Boolean, val referenz: String, val adresse: String, val fehler: Int)

    // null if the text is not such a response (then it is the report itself or unusable).
    fun answerFor(xml: String): Antwort? {
        if ("<FlexStatementResponse" !in xml) return null
        val status = contentOf(xml, "Status")
        val code = contentOf(xml, "ErrorCode").toIntOrNull() ?: 0
        val referenz = contentOf(xml, "ReferenceCode")
        return Antwort(status.equals("Success", true) && code == 0 && referenz.isNotBlank(), referenz, contentOf(xml, "Url"), code)
    }

    enum class Fehlerart { WARTEN, TOKEN_ABGELAUFEN, TOKEN_UNGUELTIG, ABFRAGE, ADRESSE_GESPERRT, ZU_VIELE, DIENST_AUS, SONST }

    // error numbers of the service (version 3). WARTEN: the same fetch succeeds shortly after.
    fun errorKind(code: Int): Fehlerart = when (code) {
        1001, 1004, 1005, 1006, 1007, 1008, 1009, 1019, 1021 -> Fehlerart.WARTEN
        1012 -> Fehlerart.TOKEN_ABGELAUFEN
        1015 -> Fehlerart.TOKEN_UNGUELTIG
        1010, 1014 -> Fehlerart.ABFRAGE
        1013 -> Fehlerart.ADRESSE_GESPERRT
        1018 -> Fehlerart.ZU_VIELE
        1011 -> Fehlerart.DIENST_AUS
        else -> Fehlerart.SONST
    }

    // ------------------------------------------------------------ Content

    // klasse as in the report: STK, FUND, OPT, FOP, FUT, WAR, IOPT, BOND, CASH, CRYPTO, CFD.
    data class Papier(
        val klasse: String,
        val symbol: String,
        val isin: String,
        val name: String,
        val waehrung: String,
        val kennung: String = "",
        val multiplikator: Double = 1.0,
        // options only: strike, expiry (ms), "P" or "C", ticker of the underlying.
        val basispreis: Double? = null,
        val verfall: Long = 0L,
        val putCall: String = "",
        val basiswert: String = "",
    ) {
        val option: Boolean get() = klasse == "OPT" || klasse == "FOP"
        // the app searches for the ticker under this key: ISIN, otherwise the exchange ticker.
        val schluessel: String get() = if (BrokerExport.looksLikeIsin(isin)) isin.uppercase() else symbol
        // the portfolio represents stocks, funds and crypto.
        val abbildbar: Boolean get() = klasse == "STK" || klasse == "FUND" || klasse == "CRYPTO"
        val zeilenKlasse: String get() = when (klasse) { "FUND" -> "FUND"; "CRYPTO" -> "CRYPTO"; "WAR", "IOPT" -> "DERIVATIVE"; else -> "STOCK" }
        val anzeige: String get() = name.ifBlank { symbol }
        // ID of the security in the rows of the import.
        val zeilenSymbol: String get() = if (klasse == "CRYPTO") symbol.substringBefore('.') else schluessel
    }

    // stueck negative: sold position. einstand and kurs in the security's currency, fx converts into the base currency.
    data class Position(val papier: Papier, val stueck: Double, val einstandJeStueck: Double?, val einstand: Double?, val kurs: Double?, val fx: Double?, val eroeffnet: Long)

    // stueck positive for a purchase; erloes with sign (purchase negative), gebuehr and steuer as in the report.
    data class Geschaeft(
        val papier: Papier, val zeit: Long, val stueck: Double, val preis: Double?, val erloes: Double?, val gebuehr: Double, val gebuehrWaehrung: String,
        val steuer: Double, val fx: Double?, val kennung: String,
    )

    data class Geld(val art: String, val zeit: Long, val betrag: Double, val waehrung: String, val fx: Double?, val papier: Papier?, val text: String, val kennung: String)

    // cash per currency at the end of the period; summe = true is the row in base currency across all currencies.
    data class Bargeld(val waehrung: String, val anfang: Double?, val ende: Double, val summe: Boolean)

    // units of nach per unit of von on the day.
    data class Kurs(val von: String, val nach: String, val kurs: Double, val tag: Long)

    // sections missing from the query are null; an empty section is an empty list.
    data class Bericht(
        val basis: String,
        val von: Long,
        val bis: Long,
        val erzeugt: Long,
        val positionen: List<Position>?,
        val geschaefte: List<Geschaeft>?,
        val geld: List<Geld>?,
        val bargeld: List<Bargeld>?,
        val kurse: List<Kurs>,
    ) {
        // euros per unit of the base currency; null if the report does not give the rate.
        val basisInEuro: Double? get() = when {
            basis == "EUR" -> 1.0
            // without the section with the base currency the rate stays open
            basis.isBlank() -> null
            else -> kurse.filter { it.von == "EUR" && it.nach == basis && it.kurs > 0 }.maxByOrNull { it.tag }?.let { 1.0 / it.kurs }
                ?: kurse.filter { it.von == basis && it.nach == "EUR" && it.kurs > 0 }.maxByOrNull { it.tag }?.kurs
        }

        // euros per unit of the currency of a row with its rate to the base currency.
        fun amountInEuro(waehrung: String, fx: Double?): Double? = when {
            waehrung == "EUR" -> 1.0
            waehrung == basis -> basisInEuro
            fx != null && fx > 0 -> basisInEuro?.let { it * fx }
            else -> null
        }

        // cash across all currencies in euros; null without the section or without rate.
        val bargeldEuro: Double? get() {
            val b = bargeld ?: return null
            b.firstOrNull { it.summe }?.let { s -> return basisInEuro?.let { s.ende * it } }
            if (b.isEmpty()) return null
            return b.sumOf { z -> z.ende * (amountInEuro(z.waehrung, null) ?: return null) }
        }
    }

    // date and time of the report: 20240201, 20240201;041431, 2024-02-01 04:14:31. 0 if nothing matches.
    internal fun timeOf(s: String): Long {
        val m = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:[;, T]+(\d{2}):?(\d{2}):?(\d{2}))?""").find(s.trim()) ?: return 0L
        val g = m.groupValues
        return BrokerExport.timeOf("${g[1]}-${g[2]}-${g[3]}", if (g[4].isNotEmpty()) "${g[4]}:${g[5]}:${g[6]}" else "")
    }

    private fun instrumentFromElement(e: Element): Papier {
        val klasse = e["assetCategory", "assetClass"].uppercase()
        return Papier(
            klasse = klasse, symbol = e["symbol"], isin = e["isin"].ifBlank { if (e["securityIDType"].equals("ISIN", true)) e["securityID"] else "" },
            name = e["description"], waehrung = e["currency", "currencyPrimary"].uppercase(), kennung = e["conid"],
            multiplikator = e.numberFrom("multiplier")?.takeIf { it > 0 } ?: 1.0,
            basispreis = e.numberFrom("strike"), verfall = timeOf(e["expiry"]), putCall = e["putCall"].uppercase().take(1), basiswert = e["underlyingSymbol"],
        )
    }

    // null if the text is not a Flex report.
    fun readFrom(xml: String): Bericht? {
        if ("<FlexQueryResponse" !in xml && "<FlexStatement " !in xml) return null
        var basis = ""
        var von = 0L
        var bis = 0L
        var erzeugt = 0L
        var positionen: ArrayList<Position>? = null
        val zusammen = ArrayList<Position>()
        val posten = ArrayList<Position>()
        var geschaefte: ArrayList<Geschaeft>? = null
        val auftraege = ArrayList<Geschaeft>()
        var geld: ArrayList<Geld>? = null
        var bargeld: ArrayList<Bargeld>? = null
        val kurse = ArrayList<Kurs>()

        fun businessOf(e: Element, kennung: String): Geschaeft? {
            val stueck = e.numberFrom("quantity")?.takeIf { it != 0.0 } ?: return null
            val t = timeOf(e["dateTime", "tradeDate", "reportDate"])
            if (t == 0L) return null
            val seite = e["buySell", "buy/sell"].uppercase()
            val menge = if (seite.startsWith("SELL")) -kotlin.math.abs(stueck) else if (seite.startsWith("BUY")) kotlin.math.abs(stueck) else stueck
            return Geschaeft(instrumentFromElement(e), t, menge, e.numberFrom("tradePrice"), e.numberFrom("proceeds"), e.numberFrom("ibCommission") ?: 0.0, e["ibCommissionCurrency"].uppercase(),
                e.numberFrom("taxes") ?: 0.0, e.numberFrom("fxRateToBase"), kennung)
        }

        for (e in xmlElements(xml)) {
            when (e.name) {
                "FlexStatement" -> {
                    timeOf(e["fromDate"]).takeIf { it > 0 }?.let { von = if (von == 0L) it else minOf(von, it) }
                    bis = maxOf(bis, timeOf(e["toDate"]))
                    erzeugt = maxOf(erzeugt, timeOf(e["whenGenerated"]))
                }
                "AccountInformation" -> if (basis.isBlank()) basis = e["currency"].uppercase()
                "OpenPositions" -> if (positionen == null) positionen = ArrayList()
                "OpenPosition" -> {
                    val stueck = e.numberFrom("position") ?: continue
                    if (stueck == 0.0) continue
                    val p = Position(instrumentFromElement(e), stueck, e.numberFrom("costBasisPrice", "openPrice"), e.numberFrom("costBasisMoney"), e.numberFrom("markPrice"), e.numberFrom("fxRateToBase"), timeOf(e["openDateTime"]))
                    if (e["levelOfDetail"].uppercase() == "LOT") posten += p else zusammen += p
                }
                "Trades" -> if (geschaefte == null) geschaefte = ArrayList()
                "Trade" -> {
                    val ebene = e["levelOfDetail"].uppercase()
                    if (ebene.isNotBlank() && ebene != "EXECUTION") continue
                    val id = e["tradeID"].ifBlank { e["transactionID"] }.ifBlank { e["ibExecID"] }
                    businessOf(e, if (id.isBlank()) "" else "t$id")?.let { (geschaefte ?: ArrayList<Geschaeft>().also { l -> geschaefte = l }) += it }
                }
                "Order" -> businessOf(e, e["ibOrderID"].let { if (it.isBlank()) "" else "o$it" })?.let { auftraege += it }
                "CashTransactions" -> if (geld == null) geld = ArrayList()
                "CashTransaction" -> {
                    if (e["levelOfDetail"].uppercase() == "SUMMARY") continue
                    val betrag = e.numberFrom("amount") ?: continue
                    val t = timeOf(e["dateTime", "settleDate", "reportDate"])
                    if (t == 0L || betrag == 0.0) continue
                    val p = instrumentFromElement(e).takeIf { it.symbol.isNotBlank() || it.isin.isNotBlank() }
                    val id = e["transactionID"]
                    (geld ?: ArrayList<Geld>().also { l -> geld = l }) += Geld(e["type"], t, betrag, e["currency", "currencyPrimary"].uppercase(), e.numberFrom("fxRateToBase"), p, e["description"], if (id.isBlank()) "" else "c$id")
                }
                "CashReport" -> if (bargeld == null) bargeld = ArrayList()
                "CashReportCurrency" -> {
                    val ende = e.numberFrom("endingCash") ?: continue
                    val w = e["currency", "currencyPrimary"].uppercase()
                    (bargeld ?: ArrayList<Bargeld>().also { l -> bargeld = l }) += Bargeld(w, e.numberFrom("startingCash"), ende, w == "BASE_SUMMARY")
                }
                "ConversionRate" -> {
                    val k = e.numberFrom("rate")?.takeIf { it > 0 } ?: continue
                    kurse += Kurs(e["fromCurrency"].uppercase(), e["toCurrency"].uppercase(), k, timeOf(e["reportDate"]))
                }
            }
        }
        // positions: the summarized row per security; if there are only individual purchase lots, their sum.
        val pos = positionen?.also { ziel ->
            val gesehen = HashSet<String>()
            fun k(p: Papier) = p.kennung.ifBlank { p.klasse + "|" + p.schluessel + "|" + p.name }
            zusammen.groupBy { k(it.papier) }.forEach { (key, gruppe) -> gesehen += key; ziel += totalOf(gruppe) }
            posten.groupBy { k(it.papier) }.forEach { (key, gruppe) -> if (key !in gesehen) ziel += totalOf(gruppe) }
        }
        // trades: individual executions; if the query names only orders, these.
        val trades = geschaefte?.let { g -> if (g.isEmpty() && auftraege.isNotEmpty()) auftraege else g }
        if (pos == null && trades == null && geld == null && bargeld == null && bis == 0L) return null
        return Bericht(basis, von, bis, erzeugt, pos, trades?.sortedBy { it.zeit }, geld?.sortedBy { it.zeit }, bargeld, kurse)
    }

    private fun totalOf(g: List<Position>): Position {
        if (g.size == 1) return g[0]
        val stueck = g.sumOf { it.stueck }
        val einstand = if (g.all { it.einstand != null }) g.sumOf { it.einstand ?: 0.0 }
            else if (g.all { it.einstandJeStueck != null }) g.sumOf { (it.einstandJeStueck ?: 0.0) * it.stueck * it.papier.multiplikator } else null
        val je = if (einstand != null && stueck != 0.0) einstand / (stueck * g[0].papier.multiplikator) else null
        return g[0].copy(stueck = stueck, einstand = einstand, einstandJeStueck = je, eroeffnet = g.map { it.eroeffnet }.filter { it > 0 }.minOrNull() ?: 0L)
    }

    // ------------------------------------------------------------ Bookings

    // what the report names but the portfolio does not keep (options, futures, bonds): name and units.
    data class Offen(val name: String, val stueck: Double)

    // trades and cash movements as rows of the import, amounts in euros. Signs as in BrokerExport.
    // nicht: trades in securities the portfolio does not keep. Currency trades are dropped without notice.
    fun linesFor(b: Bericht, bericht: BrokerExport.Bericht, nicht: MutableList<Offen> = ArrayList()): List<Zeile> {
        val aus = ArrayList<Zeile>()
        val gesehen = HashMap<String, Int>()
        // without an ID in the report: ID from the content, identical rows numbered consecutively.
        fun identifierOf(eigene: String, vararg inhalt: Any?): String {
            val k = eigene.ifBlank { "h" + inhalt.joinToString("|").let { s -> ((s.hashCode().toLong() shl 32) xor (s.reversed().hashCode().toLong() and 0xffffffffL)).toULong().toString(16) } }
            val n = gesehen.getOrPut(k) { 0 }
            gesehen[k] = n + 1
            return if (n == 0) k else "$k-$n"
        }
        fun parseEuroAmount(waehrung: String, fx: Double?): Double = b.amountInEuro(waehrung, fx) ?: run { bericht.ohneWechselkurs++; 1.0 }

        for (g in b.geschaefte.orEmpty()) {
            val p = g.papier
            if (p.klasse == "CASH") continue
            if (!p.abbildbar && p.zeilenKlasse != "DERIVATIVE") { nicht += Offen(p.anzeige, g.stueck); continue }
            if (p.schluessel.isBlank()) { bericht.nicht(listOf(p.anzeige, g.stueck.toString())); continue }
            val k = parseEuroAmount(p.waehrung, g.fx)
            val wert = (g.erloes ?: (-(g.preis ?: 0.0) * g.stueck * p.multiplikator)) * k
            if (wert == 0.0 && g.preis == null) { bericht.nicht(listOf(p.anzeige, g.stueck.toString())); continue }
            val kg = if (g.gebuehrWaehrung.isBlank() || g.gebuehrWaehrung == p.waehrung) k else b.amountInEuro(g.gebuehrWaehrung, null) ?: k
            val id = identifierOf(g.kennung, g.zeit, p.schluessel, g.stueck, g.preis, g.erloes)
            aus += Zeile(g.zeit, "TRADING", if (g.stueck > 0) "BUY" else "SELL", p.zeilenKlasse, p.anzeige, p.zeilenSymbol,
                g.stueck, kotlin.math.abs(wert / g.stueck), wert, -kotlin.math.abs(g.gebuehr * kg), -kotlin.math.abs(g.steuer * k), "", id)
        }
        for (c in b.geld.orEmpty()) {
            val art = c.art.lowercase()
            val betrag = c.betrag * parseEuroAmount(c.waehrung, c.fx)
            val p = c.papier
            val name = p?.anzeige ?: c.text
            val symbol = p?.zeilenSymbol.orEmpty()
            val klasse = if (p == null) "" else p.zeilenKlasse
            val typ = when {
                "withholding" in art -> "TAX"
                "dividend" in art -> "DIVIDEND"
                "interest" in art -> "INTEREST"
                "deposit" in art || "withdrawal" in art -> if (betrag > 0) "DEPOSIT" else "WITHDRAWAL"
                "fee" in art || "commission" in art -> "FEE"
                else -> { bericht.nicht(listOf(c.art, c.text)); continue }
            }
            val id = identifierOf(c.kennung, c.zeit, c.art, symbol, c.betrag)
            val mitPapier = typ == "TAX" || typ == "DIVIDEND"
            aus += Zeile(c.zeit, "CASH", typ, if (mitPapier) klasse else "", if (typ == "DEPOSIT" || typ == "WITHDRAWAL") "" else name, if (mitPapier) symbol else "",
                null, null, betrag, 0.0, 0.0, "", id)
        }
        return aus.sortedBy { it.zeit }
    }
}
