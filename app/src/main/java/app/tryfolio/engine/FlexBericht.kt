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
        fun zahl(vararg namen: String): Double? = get(*namen).replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private val TAG = Regex("""<([A-Za-z][A-Za-z0-9_.-]*)((?:\s+[A-Za-z_:][A-Za-z0-9_.:-]*\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*/?>""")
    private val ATTRIBUT = Regex("""([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val ZEICHEN = Regex("""&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[a-z]{2,4});""")

    // resolve character references: the five named ones and numbers.
    internal fun klartext(s: String): String = if ('&' !in s) s else ZEICHEN.replace(s) { m ->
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
    internal fun elemente(xml: String): Sequence<Element> = TAG.findAllSparsam(xml).map { m ->
        val attribute = HashMap<String, String>()
        for (a in ATTRIBUT.findAll(m.groupValues[2])) attribute[a.groupValues[1].lowercase()] = klartext(a.groupValues[2].ifEmpty { a.groupValues[3] })
        Element(m.groupValues[1], attribute)
    }

    // text of a simple element such as <Status>Success</Status>.
    internal fun inhalt(xml: String, name: String): String =
        Regex("<$name(?:\\s[^>]*)?>([^<]*)</$name>").find(xml)?.groupValues?.get(1)?.let(::klartext)?.trim().orEmpty()

    // ------------------------------------------------------------ Response of the service

    // response to the request for a report, or error message on pickup.
    data class Antwort(val ok: Boolean, val referenz: String, val adresse: String, val fehler: Int)

    // null if the text is not such a response (then it is the report itself or unusable).
    fun antwort(xml: String): Antwort? {
        if ("<FlexStatementResponse" !in xml) return null
        val status = inhalt(xml, "Status")
        val code = inhalt(xml, "ErrorCode").toIntOrNull() ?: 0
        val referenz = inhalt(xml, "ReferenceCode")
        return Antwort(status.equals("Success", true) && code == 0 && referenz.isNotBlank(), referenz, inhalt(xml, "Url"), code)
    }

    enum class Fehlerart { WARTEN, TOKEN_ABGELAUFEN, TOKEN_UNGUELTIG, ABFRAGE, ADRESSE_GESPERRT, ZU_VIELE, DIENST_AUS, SONST }

    // error numbers of the service (version 3). WARTEN: the same fetch succeeds shortly after.
    fun fehlerart(code: Int): Fehlerart = when (code) {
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
        val schluessel: String get() = if (BrokerExport.istIsin(isin)) isin.uppercase() else symbol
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
        fun inEuro(waehrung: String, fx: Double?): Double? = when {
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
            return b.sumOf { z -> z.ende * (inEuro(z.waehrung, null) ?: return null) }
        }
    }

    // date and time of the report: 20240201, 20240201;041431, 2024-02-01 04:14:31. 0 if nothing matches.
    internal fun zeit(s: String): Long {
        val m = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:[;, T]+(\d{2}):?(\d{2}):?(\d{2}))?""").find(s.trim()) ?: return 0L
        val g = m.groupValues
        return BrokerExport.zeit("${g[1]}-${g[2]}-${g[3]}", if (g[4].isNotEmpty()) "${g[4]}:${g[5]}:${g[6]}" else "")
    }

    private fun papier(e: Element): Papier {
        val klasse = e["assetCategory", "assetClass"].uppercase()
        return Papier(
            klasse = klasse, symbol = e["symbol"], isin = e["isin"].ifBlank { if (e["securityIDType"].equals("ISIN", true)) e["securityID"] else "" },
            name = e["description"], waehrung = e["currency", "currencyPrimary"].uppercase(), kennung = e["conid"],
            multiplikator = e.zahl("multiplier")?.takeIf { it > 0 } ?: 1.0,
            basispreis = e.zahl("strike"), verfall = zeit(e["expiry"]), putCall = e["putCall"].uppercase().take(1), basiswert = e["underlyingSymbol"],
        )
    }

    // null if the text is not a Flex report.
    fun lesen(xml: String): Bericht? {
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

        fun geschaeft(e: Element, kennung: String): Geschaeft? {
            val stueck = e.zahl("quantity")?.takeIf { it != 0.0 } ?: return null
            val t = zeit(e["dateTime", "tradeDate", "reportDate"])
            if (t == 0L) return null
            val seite = e["buySell", "buy/sell"].uppercase()
            val menge = if (seite.startsWith("SELL")) -kotlin.math.abs(stueck) else if (seite.startsWith("BUY")) kotlin.math.abs(stueck) else stueck
            return Geschaeft(papier(e), t, menge, e.zahl("tradePrice"), e.zahl("proceeds"), e.zahl("ibCommission") ?: 0.0, e["ibCommissionCurrency"].uppercase(),
                e.zahl("taxes") ?: 0.0, e.zahl("fxRateToBase"), kennung)
        }

        for (e in elemente(xml)) {
            when (e.name) {
                "FlexStatement" -> {
                    zeit(e["fromDate"]).takeIf { it > 0 }?.let { von = if (von == 0L) it else minOf(von, it) }
                    bis = maxOf(bis, zeit(e["toDate"]))
                    erzeugt = maxOf(erzeugt, zeit(e["whenGenerated"]))
                }
                "AccountInformation" -> if (basis.isBlank()) basis = e["currency"].uppercase()
                "OpenPositions" -> if (positionen == null) positionen = ArrayList()
                "OpenPosition" -> {
                    val stueck = e.zahl("position") ?: continue
                    if (stueck == 0.0) continue
                    val p = Position(papier(e), stueck, e.zahl("costBasisPrice", "openPrice"), e.zahl("costBasisMoney"), e.zahl("markPrice"), e.zahl("fxRateToBase"), zeit(e["openDateTime"]))
                    if (e["levelOfDetail"].uppercase() == "LOT") posten += p else zusammen += p
                }
                "Trades" -> if (geschaefte == null) geschaefte = ArrayList()
                "Trade" -> {
                    val ebene = e["levelOfDetail"].uppercase()
                    if (ebene.isNotBlank() && ebene != "EXECUTION") continue
                    val id = e["tradeID"].ifBlank { e["transactionID"] }.ifBlank { e["ibExecID"] }
                    geschaeft(e, if (id.isBlank()) "" else "t$id")?.let { (geschaefte ?: ArrayList<Geschaeft>().also { l -> geschaefte = l }) += it }
                }
                "Order" -> geschaeft(e, e["ibOrderID"].let { if (it.isBlank()) "" else "o$it" })?.let { auftraege += it }
                "CashTransactions" -> if (geld == null) geld = ArrayList()
                "CashTransaction" -> {
                    if (e["levelOfDetail"].uppercase() == "SUMMARY") continue
                    val betrag = e.zahl("amount") ?: continue
                    val t = zeit(e["dateTime", "settleDate", "reportDate"])
                    if (t == 0L || betrag == 0.0) continue
                    val p = papier(e).takeIf { it.symbol.isNotBlank() || it.isin.isNotBlank() }
                    val id = e["transactionID"]
                    (geld ?: ArrayList<Geld>().also { l -> geld = l }) += Geld(e["type"], t, betrag, e["currency", "currencyPrimary"].uppercase(), e.zahl("fxRateToBase"), p, e["description"], if (id.isBlank()) "" else "c$id")
                }
                "CashReport" -> if (bargeld == null) bargeld = ArrayList()
                "CashReportCurrency" -> {
                    val ende = e.zahl("endingCash") ?: continue
                    val w = e["currency", "currencyPrimary"].uppercase()
                    (bargeld ?: ArrayList<Bargeld>().also { l -> bargeld = l }) += Bargeld(w, e.zahl("startingCash"), ende, w == "BASE_SUMMARY")
                }
                "ConversionRate" -> {
                    val k = e.zahl("rate")?.takeIf { it > 0 } ?: continue
                    kurse += Kurs(e["fromCurrency"].uppercase(), e["toCurrency"].uppercase(), k, zeit(e["reportDate"]))
                }
            }
        }
        // positions: the summarized row per security; if there are only individual purchase lots, their sum.
        val pos = positionen?.also { ziel ->
            val gesehen = HashSet<String>()
            fun k(p: Papier) = p.kennung.ifBlank { p.klasse + "|" + p.schluessel + "|" + p.name }
            zusammen.groupBy { k(it.papier) }.forEach { (key, gruppe) -> gesehen += key; ziel += summe(gruppe) }
            posten.groupBy { k(it.papier) }.forEach { (key, gruppe) -> if (key !in gesehen) ziel += summe(gruppe) }
        }
        // trades: individual executions; if the query names only orders, these.
        val trades = geschaefte?.let { g -> if (g.isEmpty() && auftraege.isNotEmpty()) auftraege else g }
        if (pos == null && trades == null && geld == null && bargeld == null && bis == 0L) return null
        return Bericht(basis, von, bis, erzeugt, pos, trades?.sortedBy { it.zeit }, geld?.sortedBy { it.zeit }, bargeld, kurse)
    }

    private fun summe(g: List<Position>): Position {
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
    fun zeilen(b: Bericht, bericht: BrokerExport.Bericht, nicht: MutableList<Offen> = ArrayList()): List<Zeile> {
        val aus = ArrayList<Zeile>()
        val gesehen = HashMap<String, Int>()
        // without an ID in the report: ID from the content, identical rows numbered consecutively.
        fun kennung(eigene: String, vararg inhalt: Any?): String {
            val k = eigene.ifBlank { "h" + inhalt.joinToString("|").let { s -> ((s.hashCode().toLong() shl 32) xor (s.reversed().hashCode().toLong() and 0xffffffffL)).toULong().toString(16) } }
            val n = gesehen.getOrPut(k) { 0 }
            gesehen[k] = n + 1
            return if (n == 0) k else "$k-$n"
        }
        fun euro(waehrung: String, fx: Double?): Double = b.inEuro(waehrung, fx) ?: run { bericht.ohneWechselkurs++; 1.0 }

        for (g in b.geschaefte.orEmpty()) {
            val p = g.papier
            if (p.klasse == "CASH") continue
            if (!p.abbildbar && p.zeilenKlasse != "DERIVATIVE") { nicht += Offen(p.anzeige, g.stueck); continue }
            if (p.schluessel.isBlank()) { bericht.nicht(listOf(p.anzeige, g.stueck.toString())); continue }
            val k = euro(p.waehrung, g.fx)
            val wert = (g.erloes ?: (-(g.preis ?: 0.0) * g.stueck * p.multiplikator)) * k
            if (wert == 0.0 && g.preis == null) { bericht.nicht(listOf(p.anzeige, g.stueck.toString())); continue }
            val kg = if (g.gebuehrWaehrung.isBlank() || g.gebuehrWaehrung == p.waehrung) k else b.inEuro(g.gebuehrWaehrung, null) ?: k
            val id = kennung(g.kennung, g.zeit, p.schluessel, g.stueck, g.preis, g.erloes)
            aus += Zeile(g.zeit, "TRADING", if (g.stueck > 0) "BUY" else "SELL", p.zeilenKlasse, p.anzeige, p.zeilenSymbol,
                g.stueck, kotlin.math.abs(wert / g.stueck), wert, -kotlin.math.abs(g.gebuehr * kg), -kotlin.math.abs(g.steuer * k), "", id)
        }
        for (c in b.geld.orEmpty()) {
            val art = c.art.lowercase()
            val betrag = c.betrag * euro(c.waehrung, c.fx)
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
            val id = kennung(c.kennung, c.zeit, c.art, symbol, c.betrag)
            val mitPapier = typ == "TAX" || typ == "DIVIDEND"
            aus += Zeile(c.zeit, "CASH", typ, if (mitPapier) klasse else "", if (typ == "DEPOSIT" || typ == "WITHDRAWAL") "" else name, if (mitPapier) symbol else "",
                null, null, betrag, 0.0, 0.0, "", id)
        }
        return aus.sortedBy { it.zeit }
    }
}
