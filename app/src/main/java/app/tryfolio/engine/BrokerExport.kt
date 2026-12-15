package app.tryfolio.engine

import app.tryfolio.engine.TradeRepublicImport.Zeile

// CSV-Exporte von Brokern, an der Kopfzeile erkannt und in Zeilen des Trade-Republic-Imports uebersetzt.
// Vorzeichen: stueck bei Kauf positiv, betrag ohne Gebuehr und Steuer bei Kauf negativ, gebuehr und steuer negativ.
// Die Datei wird nur gelesen, nichts davon verlaesst das Geraet.
object BrokerExport {

    // ungeprueft: der Aufbau der Datei ist nicht an einem echten Export belegt, die Vorschau weist darauf hin.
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
        // [0.84] Handelsverlauf (Trades-Export), Spalten laut Kraken-Hilfe, ohne echten Export geprueft
        KRAKEN("Kraken", "kr", ungeprueft = true),
        // [0.84] Siehe Abschnitte am Dateiende fuer Quellen der Spalten
        PORTFOLIO_PERFORMANCE("Portfolio Performance", "pp"),
        PARQET("Parqet", "pq", ungeprueft = true),
        VORLAGE("Finanzfluss/extraETF-Vorlage", "csv"),
    }

    val namen: List<String> get() = Format.entries.map { it.anzeige }.distinct()

    // Kopfzeile in Kleinbuchstaben, ohne Byte-Order-Mark und Anfuehrungszeichen.
    internal fun kopf(text: String): String =
        text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().lowercase().replace("\"", "")

    // Manche Exporte haben vor der Kopfzeile einige Zeilen Vorspann.
    private fun anfang(text: String): List<String> =
        text.trimStart('\uFEFF').lineSequence().take(20).map { it.lowercase().replace("\"", "") }.toList()

    // null, wenn das Format unbekannt ist.
    fun erkennen(text: String): Format? {
        if (TradeRepublicImport.erkennen(text)) return Format.TRADE_REPUBLIC
        val k = kopf(text)
        fun hat(vararg w: String) = w.all { it in k }
        val a = anfang(text)
        fun zeile(vararg w: String) = a.any { z -> w.all { it in z } }
        return when {
            hat("status", "reference", "assettype", "isin", "shares", "amount") -> Format.SCALABLE
            k.startsWith("action,") && hat("no. of shares", "isin") -> Format.TRADING212
            hat("isin") && (hat("order id") || hat("order-id")) && (hat("local value") || hat("lokal") || hat("lokale waarde")) -> Format.DEGIRO
            (hat("value date") || hat("valutadatum")) && (hat("description") || hat("beschreibung") || hat("omschrijving")) && (hat("change") || hat("änderung") || hat("mutatie")) -> Format.DEGIRO_KONTO
            zeile("currencyprimary") || zeile("clientaccountid") || zeile("buy/sell", "tradeprice") -> Format.IBKR
            hat("ticker", "type", "quantity", "price per share", "total amount") -> Format.REVOLUT
            zeile("orderart", "isin", "ausführungskurs") -> Format.ING
            zeile("buchtag", "isin", "nominal", "buchungsinformationen") -> Format.FLATEX
            zeile("transaction id", "transaction type", "amount fiat", "amount asset") -> Format.BITPANDA
            hat("txid", "ordertxid", "pair", "vol", "cost") -> Format.KRAKEN
            // CSV-Formate mit Spaltennamen (Reihenfolge egal), nach den uebrigen geprueft, damit sie diese nicht verdraengen
            else -> erkennenSpalten(text)
        }
    }

    // Zahl in deutscher (1.234,56) oder englischer (1,234.56) Schreibweise, auch mit Waehrung oder Prozent.
    // Kommt nur ein Trenner vor, entscheidet deutsch, ob er das Komma ist.
    internal fun zahl(roh: String, deutsch: Boolean): Double? {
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

    // Tage seit dem 1.1.1970 (proleptischer gregorianischer Kalender).
    private fun tage(j: Int, m: Int, t: Int): Long {
        val y = if (m <= 2) j - 1 else j
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + t - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    // Millisekunden aus 2025-01-31, 31.01.2025, 31-01-2025 oder 31/01/2025, mit oder ohne Uhrzeit, auch ISO mit T und Z.
    // Ohne Uhrzeit gilt 12 Uhr, Ortszeit wird wie UTC behandelt. 0, wenn nichts passt.
    // [Speicher] Die Muster einmal anlegen: zeit() wird je Zeile jeder Tabelle gerufen, jedes Regex() ist eine kleine Uebersetzung
    private val ZEIT_ISO = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""")
    private val ZEIT_EU = Regex("""^(\d{1,2})[./-](\d{1,2})[./-](\d{4})""")
    private val ZEIT_UHR = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val ZEIT_VERSATZ = Regex("""^[0-9.,]*\s*([+-])(\d{2}):?(\d{2})""")

    internal fun zeit(datum: String, uhrzeit: String = ""): Long {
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
        // Zeitzonenversatz hinter der Uhrzeit (2022-07-02T08:53:13+02:00): auf UTC umrechnen
        val versatz = if (u == null) null else ZEIT_VERSATZ.find(rest.substring(u.range.last + 1))
        val vms = versatz?.let { v -> (v.groupValues[2].toLong() * 60 + v.groupValues[3].toLong()) * 60_000L * (if (v.groupValues[1] == "-") -1 else 1) } ?: 0L
        return tage(j, m, t) * 86_400_000L + ms - vms
    }

    // Index der ersten Spalte, deren Kopf einem der namen gleicht, ohne Unterschied in Gross- und Kleinschreibung.
    internal class Spalten(kopf: List<String>) {
        private val k = kopf.map { it.trim().trimStart('\uFEFF').lowercase() }
        fun idx(vararg namen: String): Int = namen.firstNotNullOfOrNull { n -> k.indexOf(n.lowercase()).takeIf { it >= 0 } } ?: -1
        fun enthaelt(vararg namen: String): Int = namen.firstNotNullOfOrNull { n -> k.indexOfFirst { n.lowercase() in it }.takeIf { it >= 0 } } ?: -1
    }

    internal fun List<String>.feld(i: Int): String = if (i in indices) this[i].trim() else ""

    // Semikolon, Tabulator oder Komma, je nachdem, was in der Kopfzeile am haeufigsten vorkommt.
    internal fun trenner(text: String): Char {
        val k = text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return listOf(';', '\t', ',').maxBy { c -> k.count { it == c } }
    }

    // Was beim Lesen nicht uebernommen werden konnte: Zeilen mit unbekannter Buchungsart, ohne Datum oder ohne die
    // noetigen Zahlen. Bewusst ignorierte Zeilen (nicht ausgefuehrte Orders, Folgezeilen langer Namen) zaehlen nicht.
    class Bericht {
        var ungelesen = 0
        val beispiele = ArrayList<String>()
        // Zeilen in Fremdwaehrung ohne Wechselkurs: der Betrag ist unveraendert uebernommen.
        var ohneWechselkurs = 0

        fun nicht(r: List<String>): Zeile? {
            ungelesen++
            if (beispiele.size < 3) beispiele += r.map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString(" ").take(110)
            return null
        }
    }

    // Aelteste Zeile zuerst.
    fun lesen(format: Format, text: String): List<Zeile> = lesenMitBericht(format, text).first

    fun lesenMitBericht(format: Format, text: String): Pair<List<Zeile>, Bericht> {
        val b = Bericht()
        val z = when (format) {
            Format.TRADE_REPUBLIC -> TradeRepublicImport.lesen(text)
            Format.SCALABLE -> scalable(text, b)
            Format.TRADING212 -> trading212(text, b)
            Format.DEGIRO -> degiro(text, b)
            Format.DEGIRO_KONTO -> degiroKonto(text, b)
            Format.IBKR -> ibkr(text, b)
            Format.REVOLUT -> revolut(text, b)
            Format.ING -> mitEinzahlung(ing(text, b))
            Format.FLATEX -> mitEinzahlung(flatex(text, b))
            Format.BITPANDA -> bitpanda(text, b)
            Format.KRAKEN -> mitEinzahlung(kraken(text, b))
            Format.PORTFOLIO_PERFORMANCE -> mitEinzahlung(portfolioPerformance(text, b))
            Format.PARQET -> mitEinzahlung(parqet(text, b))
            Format.VORLAGE -> mitEinzahlung(vorlage(text, b))
        }.sortedBy { it.zeit }
        // Kennung aus dem Inhalt der Buchung statt aus der Rohzeile: derselbe Vorgang behaelt seine Kennung, wenn ein spaeterer
        // Export Spalten umstellt oder neue dazunimmt. Trade Republic und Bitpanda liefern eigene Kennungen mit.
        if (format == Format.TRADE_REPUBLIC || format == Format.BITPANDA) return z to b
        val kennung = Kennungen()
        return z.map { it.copy(id = kennung(listOf(it.zeit.toString(), it.typ, it.symbol, it.stueck.toString(), it.preis.toString(), it.betrag.toString(), it.gebuehr.toString(), it.steuer.toString()))) } to b
    }

    // Kennung aus dem Inhalt: dieselbe Buchung in zwei zusammengefuehrten Dateien zaehlt nur einmal,
    // gleiche Zeilen in einer Datei werden durchgezaehlt.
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

    fun istIsin(s: String): Boolean = ISIN.matches(s.trim().uppercase())

    private fun zeile(
        zeit: Long, typ: String, name: String = "", symbol: String = "", stueck: Double? = null, preis: Double? = null,
        betrag: Double = 0.0, gebuehr: Double = 0.0, steuer: Double = 0.0, id: String, klasse: String = if (symbol.isBlank()) "" else "STOCK",
        text: String = "",
    ) = Zeile(zeit, if (stueck != null) "TRADING" else "CASH", typ, klasse, name, symbol.trim(), stueck, preis, betrag, gebuehr, steuer, text, id)

    // Die erste Zeile, auf die istKopf passt, und alles darunter.
    private fun tabelle(text: String, trenner: Char = trenner(text), istKopf: (List<String>) -> Boolean = { true }): Pair<Spalten, List<List<String>>>? {
        val alle = TradeRepublicImport.csv(text, trenner)
        val i = alle.indexOfFirst { r -> istKopf(r.map { it.trim().lowercase() }) }
        if (i < 0) return null
        return Spalten(alle[i]) to alle.drop(i + 1)
    }

    // Exporte nur mit Orders: vorne kommt eine errechnete Einzahlung in Hoehe des tiefsten Guthabens dazu,
    // damit das Guthaben nicht unter null faellt.
    private fun mitEinzahlung(z: List<Zeile>): List<Zeile> {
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
        val (s, daten) = tabelle(text, ';') { "assettype" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date"); val iZeit = s.idx("time"); val iStatus = s.idx("status"); val iRef = s.idx("reference")
        val iName = s.idx("description"); val iTyp = s.idx("type"); val iIsin = s.idx("isin"); val iStueck = s.idx("shares")
        val iPreis = s.idx("price"); val iBetrag = s.idx("amount"); val iGeb = s.idx("fee"); val iSteuer = s.idx("tax")
        return daten.mapIndexedNotNull { n, r ->
            if (!r.feld(iStatus).equals("executed", true)) return@mapIndexedNotNull null
            val zeit = zeit(r.feld(iDat), r.feld(iZeit))
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val typ = r.feld(iTyp).lowercase()
            val stueck = zahl(r.feld(iStueck), true) ?: 0.0
            val betrag = zahl(r.feld(iBetrag), true) ?: 0.0
            val gebuehr = -kotlin.math.abs(zahl(r.feld(iGeb), true) ?: 0.0)
            val steuer = -(zahl(r.feld(iSteuer), true) ?: 0.0)
            val id = kennung(r)
            val name = r.feld(iName); val isin = r.feld(iIsin)
            when {
                typ == "buy" || typ == "savings plan" -> if (stueck == 0.0) b.nicht(r) else
                    zeile(zeit, "BUY", name, isin, kotlin.math.abs(stueck), zahl(r.feld(iPreis), true), -kotlin.math.abs(betrag), gebuehr, steuer, id)
                typ == "sell" -> if (stueck == 0.0) b.nicht(r) else
                    zeile(zeit, "SELL", name, isin, -kotlin.math.abs(stueck), zahl(r.feld(iPreis), true), kotlin.math.abs(betrag), gebuehr, steuer, id)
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

    // Verlauf > Export (CSV, englische Spalten, Spalten je nach Zeitraum): Action, Time, ISIN, Ticker, Name,
    // No. of shares, Price / share, Total (in der Kontowaehrung, bei Kauf und Verkauf ohne Vorzeichen, mit Gebuehren),
    // dazu Gebuehrenspalten mit eigener Waehrungsspalte. Dividenden netto.
    private fun trading212(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') { it.firstOrNull() == "action" } ?: return emptyList()
        val kennung = Kennungen()
        val kopf = TradeRepublicImport.csv(text, ',').first().map { it.trim().lowercase() }
        val iAkt = s.idx("action"); val iZeit = s.enthaelt("time"); val iIsin = s.idx("isin"); val iTicker = s.idx("ticker")
        val iName = s.idx("name"); val iStueck = s.idx("no. of shares"); val iTotal = s.idx("total").takeIf { it >= 0 } ?: kopf.indexOfFirst { it.startsWith("total (") }
        val iTotalW = s.idx("currency (total)")
        val gebuehren = listOf("transaction fee", "finra fee", "stamp duty", "stamp duty reserve tax", "french transaction tax", "currency conversion fee", "deposit fee", "charge amount")
        val gebSpalten = kopf.indices.filter { i -> val h = kopf[i]; gebuehren.any { h == it || h.startsWith("$it (") } }
        return daten.mapIndexedNotNull { n, r ->
            val akt = r.feld(iAkt).lowercase()
            val zeit = zeit(r.feld(iZeit))
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val total = zahl(r.feld(iTotal), false) ?: 0.0
            val waehrung = r.feld(iTotalW)
            val geb = gebSpalten.sumOf { i ->
                val w = kopf.indexOf("currency (${kopf[i]})").let { r.feld(it) }
                if (w.isBlank() || waehrung.isBlank() || w.equals(waehrung, true)) zahl(r.feld(i), false)?.let { kotlin.math.abs(it) } ?: 0.0 else 0.0
            }
            val isin = r.feld(iIsin).ifBlank { r.feld(iTicker) }
            val name = r.feld(iName)
            val stueck = zahl(r.feld(iStueck), false)?.let { kotlin.math.abs(it) } ?: 0.0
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
                    // „Total“ ist der Betrag nach Quellensteuer; steht diese in derselben Waehrung, gehoert sie zur Buchung.
                    val qs = kopf.indexOf("withholding tax").takeIf { it >= 0 }?.let { i ->
                        val w = r.feld(kopf.indexOf("currency (withholding tax)"))
                        if (w.isNotBlank() && w.equals(waehrung, true)) zahl(r.feld(i), false)?.let { kotlin.math.abs(it) } else null
                    } ?: 0.0
                    zeile(zeit, "DIVIDEND", name, isin, betrag = total + qs, steuer = -qs, id = id)
                }
                akt == "deposit" -> zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(total), gebuehr = -geb, id = id)
                akt == "withdrawal" -> zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(total), id = id)
                "interest" in akt -> zeile(zeit, "INTEREST", "Zinsen", betrag = total, id = id)
                akt == "spending cashback" -> zeile(zeit, "CASHBACK", "Cashback", betrag = total, id = id)
                akt.startsWith("card ") || akt == "result adjustment" -> if (total == 0.0) null else zeile(zeit, if (total > 0) "DEPOSIT" else "WITHDRAWAL", akt, betrag = total, id = id)
                // Aktiensplit: die Zeilen nennen die ganze Position vorher und nachher, der Einstand geht mit.
                akt == "stock split close" -> zeile(zeit, "EXCHANGE", name, isin, -stueck, id = id)
                akt == "stock split open" -> zeile(zeit, "EXCHANGE", name, isin, stueck, id = id)
                akt == "new card cost" || akt == "card fee" -> if (total == 0.0) null else zeile(zeit, "FEE", akt, betrag = -kotlin.math.abs(total), id = id)
                // Reine Waehrungswechsel aendern nur die Aufteilung der Waehrungen, nicht das Vermoegen.
                akt.startsWith("currency conversion") -> null
                akt == "transfer in" || akt == "stock distribution" || akt == "custom stock distribution" || akt == "spin off" ->
                    if (stueck == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_IN", name, isin, stueck, 0.0, id = id)
                akt == "transfer out" -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, isin, -stueck, 0.0, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ DEGIRO

    // Spalte nach dem Kopf i: Bei DEGIRO steht dort ohne eigenen Namen die Waehrung oder der Betrag.
    private fun nach(i: Int) = if (i >= 0) i + 1 else -1

    // Posteingang > Transaktionen (Transactions.csv): Datum, Uhrzeit, Produkt, ISIN, Anzahl (Verkauf negativ),
    // Kurs, Wert EUR, Gebuehren, Gesamt.
    private fun degiro(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date", "datum"); val iZeit = s.idx("time", "uhrzeit", "tijd"); val iName = s.idx("product", "produkt")
        val iIsin = s.idx("isin"); val iStueck = s.idx("quantity", "anzahl", "aantal")
        val iWert = s.idx("value eur", "wert eur", "wert in eur", "waarde eur", "value", "wert", "waarde")
        val iGeb = s.enthaelt("transaction and/or", "transaktionsgebühren", "transaktionskosten", "transaktionsgebuhren", "transactiekosten", "transaction costs")
        val iFx = s.enthaelt("autofx")
        val iGesamt = s.idx("total eur", "gesamt eur", "gesamt in eur", "totaal eur", "total", "gesamt", "totaal")
        val iOrder = s.idx("order id", "order-id")
        val englisch = s.idx("date") >= 0
        return daten.mapIndexedNotNull { n, r ->
            val zeit = zeit(r.feld(iDat), r.feld(iZeit))
            // Lange Produktnamen brechen in eine Folgezeile ohne Datum um
            if (zeit == 0L) return@mapIndexedNotNull if (r.count { it.isNotBlank() } >= 4) b.nicht(r) else null
            fun z(i: Int) = zahl(r.feld(i), !englisch)
            val stueck = z(iStueck) ?: return@mapIndexedNotNull b.nicht(r)
            if (stueck == 0.0) return@mapIndexedNotNull b.nicht(r)
            val geb = -(kotlin.math.abs(z(iGeb) ?: 0.0) + kotlin.math.abs(z(iFx) ?: 0.0))
            val wert = z(iWert) ?: z(iGesamt)?.let { it - geb } ?: return@mapIndexedNotNull b.nicht(r)
            val order = r.feld(iOrder).ifBlank { r.lastOrNull { Regex("^[0-9a-f]{8}-[0-9a-f-]{27}$").matches(it.trim()) }.orEmpty().trim() }
            zeile(zeit, if (stueck > 0) "BUY" else "SELL", r.feld(iName), r.feld(iIsin), stueck, kotlin.math.abs(wert / stueck),
                if (stueck > 0) -kotlin.math.abs(wert) else kotlin.math.abs(wert), geb, id = kennung(r))
        }
    }

    // Posteingang > Kontoauszug (Account.csv): Dividenden, Steuern, Zinsen, Ein- und Auszahlungen, Gebuehren in Euro.
    // Kaeufe und Verkaeufe stehen im Transaktionsexport. Eine Dividende in fremder Waehrung zaehlt mit dem
    // Euro-Betrag des folgenden Waehrungswechsels.
    private fun degiroKonto(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date", "datum"); val iZeit = s.idx("time", "uhrzeit", "tijd"); val iName = s.idx("product", "produkt")
        val iIsin = s.idx("isin"); val iText = s.idx("description", "beschreibung", "omschrijving")
        val iW = s.idx("change", "änderung", "anderung", "mutatie"); val iBetrag = nach(iW)
        val englisch = s.idx("date") >= 0
        // Dividenden in fremder Waehrung, die auf ihren Waehrungswechsel warten: Name, ISIN, Tag
        val offen = ArrayList<Triple<String, String, Long>>()
        val aus = ArrayList<Zeile>()
        daten.forEachIndexed { n, r ->
            val zeit = zeit(r.feld(iDat), r.feld(iZeit))
            if (zeit == 0L) { if (r.count { it.isNotBlank() } >= 4) b.nicht(r); return@forEachIndexed }
            val t = r.feld(iText).lowercase()
            val waehrung = r.feld(iW).uppercase()
            val betrag = zahl(r.feld(iBetrag), !englisch) ?: return@forEachIndexed
            val name = r.feld(iName); val isin = r.feld(iIsin)
            val id = kennung(r)
            fun hat(vararg w: String) = w.any { it in t }
            val steuer = hat("dividend tax", "dividendensteuer", "dividendbelasting", "quellensteuer", "impôts sur dividende", "impuesto", "imposto", "imposte")
            val dividende = !steuer && hat("dividend", "ausschüttung", "ausschuttung", "distribution", "uitkering")
            val wechsel = hat("fx credit", "fx debit", "fx-gutschrift", "fx-belastung", "währungswechsel", "wahrungswechsel", "valuta creditering", "valuta debitering", "cambio de divisa", "de divisa", "de devise", "cambio valuta")
            if (waehrung != "EUR") {
                if (dividende || steuer) {
                    val tag = zeit / 86_400_000L
                    if (offen.none { it.second == isin && it.third == tag }) offen += Triple(name, isin, tag)
                }
                return@forEachIndexed
            }
            when {
                wechsel -> {
                    // Euro-Seite des Wechsels einer Dividende in fremder Waehrung (bis 5 Tage spaeter)
                    val tag = zeit / 86_400_000L
                    val d = offen.firstOrNull { tag - it.third in 0..5 }
                    if (d != null && betrag != 0.0) {
                        offen.remove(d)
                        aus += zeile(zeit, "DIVIDEND", d.first, d.second, betrag = betrag, id = id)
                    }
                }
                hat("buy ", "sell ", "kauf ", "verkauf ", "koop ", "verkoop ", "transaction and/or", "transaktionsgebühr", "transaktionsgebuhr", "transactiekosten",
                    "cash sweep", "geldmarktfonds", "money market", "fonds mon", "fondos monet", "fundos monet", "reservation", "reservierung", "interne", "internal", "aktiensplit", "split",
                    "compra ", "venta ", "venda ", "achat ", "vente ", "acquisto ", "vendita ", "comiss", "comision", "courtage", "frais de transaction", "commissioni", "courtesy") -> Unit
                steuer -> aus += zeile(zeit, "TAX", name, isin, betrag = betrag, id = id)
                dividende -> aus += zeile(zeit, "DIVIDEND", name, isin, betrag = betrag, id = id)
                hat("interest", "zinsen", "rente", "juros", "intereses", "intérêts", "interessi") -> aus += zeile(zeit, "INTEREST", r.feld(iText), betrag = betrag, id = id)
                hat("withdrawal", "auszahlung", "terugstorting", "opname", "retirada", "retrait", "prelievo") -> aus += zeile(zeit, "WITHDRAWAL", betrag = -kotlin.math.abs(betrag), id = id)
                hat("deposit", "einzahlung", "storting", "depósito", "dépôt", "deposito", "ingreso") -> aus += zeile(zeit, "DEPOSIT", betrag = kotlin.math.abs(betrag), id = id)
                hat("fee", "gebühr", "gebuhr", "kosten", "einrichtung", "connection") && betrag != 0.0 -> aus += zeile(zeit, "FEE", r.feld(iText), betrag = betrag, id = id)
                // Alles andere mit Betrag in Euro (Umbuchungen, Sondertexte) ist unbekannt und wird gemeldet
                betrag != 0.0 && t.isNotBlank() -> b.nicht(r)
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Interactive Brokers

    // Flex Query als CSV mit den Abschnitten Trades und Cash Transactions, jeder mit eigener Kopfzeile,
    // wahlweise mit HEADER und DATA davor. Betraege mit FXRateToBase in Euro umgerechnet.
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
            fun f(vararg k: String) = r.feld(s.idx(*k))
            fun z(vararg k: String) = zahl(f(*k), false)
            val fxZeile = z("fxratetobase")?.takeIf { it > 0 }
            val fx = fxZeile ?: 1.0
            val zeit = zeit(f("datetime", "tradedate", "settledate", "date", "reportdate").let(::ibDatum))
            if (zeit == 0L) { b.nicht(r); return@forEachIndexed }
            val waehrung = f("currencyprimary", "currency").uppercase()
            if (fxZeile == null && waehrung.isNotBlank() && waehrung != "EUR") b.ohneWechselkurs++
            val isin = f("isin").ifBlank { f("symbol") }
            val name = f("description").ifBlank { f("symbol") }
            // Ohne ISIN, Symbol und Beschreibung ist es kein Wertpapier (Devisengeschaeft)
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

    // IBKR schreibt Daten auch als 20240201 und 20240201;041431.
    private fun ibDatum(s: String): String {
        val m = Regex("""^(\d{4})(\d{2})(\d{2})(?:[;, T]+(\d{2}):?(\d{2}):?(\d{2}))?""").find(s.trim()) ?: return s
        val g = m.groupValues
        return "${g[1]}-${g[2]}-${g[3]}" + if (g[4].isNotEmpty()) " ${g[4]}:${g[5]}:${g[6]}" else ""
    }

    // ------------------------------------------------------------ Revolut

    // Invest > Dokumente > Kontoauszug (CSV): Date, Ticker, Type, Quantity, Price per share, Total Amount, Currency,
    // FX Rate. Ohne ISIN, Betraege mit Waehrungszeichen, umgerechnet mit dem Kurs der Zeile in Einheiten je Euro.
    private fun revolut(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("date"); val iTicker = s.idx("ticker"); val iTyp = s.idx("type"); val iStueck = s.idx("quantity")
        val iPreis = s.idx("price per share"); val iTotal = s.idx("total amount"); val iW = s.idx("currency"); val iFx = s.idx("fx rate")
        return daten.mapIndexedNotNull { n, r ->
            val datum = r.feld(iDat)
            // Alte Dateien: 31/01/2023 12:00:00
            val zeit = zeit(datum)
            if (zeit == 0L) return@mapIndexedNotNull b.nicht(r)
            val w = r.feld(iW).uppercase()
            val fx = zahl(r.feld(iFx), false)?.takeIf { it > 0 && w != "EUR" } ?: 1.0
            if (w.isNotBlank() && w != "EUR" && zahl(r.feld(iFx), false)?.takeIf { it > 0 } == null && r.feld(iTyp).uppercase().let { it.startsWith("BUY") || it.startsWith("SELL") }) b.ohneWechselkurs++
            fun eur(i: Int) = zahl(r.feld(i), false)?.let { it / fx }
            val typ = r.feld(iTyp).uppercase()
            val ticker = r.feld(iTicker)
            val stueck = zahl(r.feld(iStueck), false)?.let { kotlin.math.abs(it) } ?: 0.0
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
                typ == "STOCK SPLIT" -> if (stueck == 0.0) b.nicht(r) else zeile(zeit, "SPLIT", ticker, ticker, zahl(r.feld(iStueck), false), 0.0, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ ING

    // Ordermanager > Ausgefuehrte Orders (CSV): Orderart (Kauf, Verkauf), Ausfuehrungsdatum, ISIN, Wertpapiername,
    // Stueck, Ausfuehrungskurs, Status. Ohne Gebuehren.
    private fun ing(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ';') { "orderart" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iArt = s.idx("orderart"); val iDat = s.idx("ausführungsdatum", "ausfuhrungsdatum"); val iNr = s.idx("ordernummer")
        val iIsin = s.idx("isin"); val iName = s.idx("wertpapiername"); val iStueck = s.idx("stück/nominale", "stuck/nominale", "stück", "stueck")
        val iKurs = s.idx("ausführungskurs", "ausfuhrungskurs"); val iStatus = s.idx("status")
        return daten.mapIndexedNotNull { n, r ->
            if (iStatus >= 0 && !r.feld(iStatus).lowercase().startsWith("ausgef")) return@mapIndexedNotNull null
            val zeit = zeit(r.feld(iDat)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            val stueck = zahl(r.feld(iStueck), true)?.let { kotlin.math.abs(it) } ?: return@mapIndexedNotNull b.nicht(r)
            val kurs = zahl(r.feld(iKurs), true) ?: return@mapIndexedNotNull b.nicht(r)
            val id = kennung(r)
            when (r.feld(iArt).lowercase()) {
                "kauf" -> zeile(zeit, "BUY", r.feld(iName), r.feld(iIsin), stueck, kurs, -stueck * kurs, id = id)
                "verkauf" -> zeile(zeit, "SELL", r.feld(iName), r.feld(iIsin), -stueck, kurs, stueck * kurs, id = id)
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ flatex

    // Depotumsaetze (CSV): Buchtag, ISIN, Bezeichnung, Nominal (Verkauf negativ), Buchungsinformationen, Kurs.
    // Ohne Gebuehren.
    private fun flatex(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ';') { "buchtag" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("buchtag"); val iIsin = s.idx("isin"); val iName = s.idx("bezeichnung"); val iNom = s.idx("nominal", "nominale")
        val iText = s.idx("buchungsinformationen"); val iNr = s.idx("ta-nr.", "ta-nr"); val iKurs = s.idx("kurs")
        return daten.mapIndexedNotNull { n, r ->
            val zeit = zeit(r.feld(iDat)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            val stueck = zahl(r.feld(iNom), true) ?: return@mapIndexedNotNull b.nicht(r)
            if (stueck == 0.0) return@mapIndexedNotNull b.nicht(r)
            val kurs = zahl(r.feld(iKurs), true) ?: 0.0
            val t = r.feld(iText).lowercase()
            val id = kennung(r)
            val name = r.feld(iName); val isin = r.feld(iIsin)
            when {
                "kauf" in t && "verkauf" !in t -> zeile(zeit, "BUY", name, isin, kotlin.math.abs(stueck), kurs, -kotlin.math.abs(stueck) * kurs, id = id)
                "verkauf" in t -> zeile(zeit, "SELL", name, isin, -kotlin.math.abs(stueck), kurs, kotlin.math.abs(stueck) * kurs, id = id)
                // Einlieferungen, Lagerstellenwechsel, Kapitalmassnahmen: Stueck ohne Geld
                else -> zeile(zeit, if (stueck > 0) "TRANSFER_IN" else "TRANSFER_OUT", name, isin, stueck, 0.0, id = id)
            }
        }
    }

    // ------------------------------------------------------------ Bitpanda

    // Verlauf > Export (CSV, einige Zeilen Vorspann): Transaction ID, Timestamp, Transaction Type, Amount Fiat, Fiat,
    // Amount Asset, Asset, Asset class, Fee, Fee asset. Gelesen werden Krypto, Ein- und Auszahlungen in Euro.
    private fun bitpanda(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') { "transaction id" in it && "amount fiat" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iId = s.idx("transaction id"); val iZeit = s.idx("timestamp"); val iTyp = s.idx("transaction type")
        val iFiat = s.idx("amount fiat"); val iFiatW = s.idx("fiat"); val iMenge = s.idx("amount asset"); val iAsset = s.idx("asset")
        val iKlasse = s.idx("asset class"); val iGeb = s.idx("fee"); val iGebW = s.idx("fee asset")
        return daten.mapIndexedNotNull { n, r ->
            val zeit = zeit(r.feld(iZeit)).takeIf { it > 0 } ?: return@mapIndexedNotNull b.nicht(r)
            if (!r.feld(iFiatW).equals("EUR", true)) return@mapIndexedNotNull b.nicht(r)
            val typ = r.feld(iTyp).lowercase()
            val fiat = zahl(r.feld(iFiat), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val menge = zahl(r.feld(iMenge), false)?.let { kotlin.math.abs(it) } ?: 0.0
            val asset = r.feld(iAsset).uppercase()
            val krypto = r.feld(iKlasse).lowercase().startsWith("crypto")
            val geb = if (r.feld(iGebW).equals("EUR", true)) -kotlin.math.abs(zahl(r.feld(iGeb), false) ?: 0.0) else 0.0
            val id = r.feld(iId).ifBlank { kennung(r) }
            when {
                typ == "deposit" && (asset == "EUR" || !krypto) && r.feld(iKlasse).equals("fiat", true) -> zeile(zeit, "DEPOSIT", betrag = fiat, gebuehr = geb, id = id)
                typ == "withdrawal" && r.feld(iKlasse).equals("fiat", true) -> zeile(zeit, "WITHDRAWAL", betrag = -fiat, gebuehr = geb, id = id)
                !krypto || menge == 0.0 -> b.nicht(r)
                typ == "buy" -> zeile(zeit, "BUY", asset, asset, menge, fiat / menge, -fiat, geb, id = id, klasse = "CRYPTO")
                typ == "sell" -> zeile(zeit, "SELL", asset, asset, -menge, fiat / menge, fiat, geb, id = id, klasse = "CRYPTO")
                typ == "rewards" || typ == "reward" -> zeile(zeit, "REWARD", asset, asset, menge, 0.0, id = id, klasse = "CRYPTO")
                else -> b.nicht(r)
            }
        }
    }

    // ------------------------------------------------------------ Kraken (Handelsverlauf, 0.84)
    //
    // Spalten laut Kraken-Hilfe "How to interpret trades history fields" (support.kraken.com, 2026-11-27 geprueft):
    // txid, ordertxid, pair, time, type, ordertype, price, cost, fee, vol, margin, misc, ledgers. cost und fee stehen in der
    // Notierungswaehrung, vol in der Basiswaehrung, cost ist Kurs mal Menge ohne Gebuehr. Gelesen werden nur Paare gegen Euro
    // (XBTEUR, XXBTZEUR); andere Quoten und Margin-Geschaefte zaehlen als nicht gelesen. Ein echter Export lag nicht vor.
    private fun kraken(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text, ',') { "txid" in it && "pair" in it && "vol" in it } ?: return emptyList()
        val iId = s.idx("txid"); val iPaar = s.idx("pair"); val iZeit = s.idx("time"); val iTyp = s.idx("type")
        val iKurs = s.idx("price"); val iKosten = s.idx("cost"); val iGeb = s.idx("fee"); val iMenge = s.idx("vol"); val iMargin = s.idx("margin")
        return daten.mapNotNull { r ->
            val zeit = zeit(r.feld(iZeit)).takeIf { it > 0 } ?: return@mapNotNull b.nicht(r)
            val paar = r.feld(iPaar).uppercase()
            val basis = krakenBasis(paar) ?: return@mapNotNull b.nicht(r)
            if ((zahl(r.feld(iMargin), false) ?: 0.0) != 0.0) return@mapNotNull b.nicht(r)
            val menge = zahl(r.feld(iMenge), false)?.let { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: return@mapNotNull b.nicht(r)
            val kosten = zahl(r.feld(iKosten), false)?.let { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: return@mapNotNull b.nicht(r)
            val geb = -kotlin.math.abs(zahl(r.feld(iGeb), false) ?: 0.0)
            val id = r.feld(iId).ifBlank { return@mapNotNull b.nicht(r) }
            when (r.feld(iTyp).lowercase()) {
                "buy" -> zeile(zeit, "BUY", basis, basis, menge, kosten / menge, -kosten, geb, id = id, klasse = "CRYPTO")
                "sell" -> zeile(zeit, "SELL", basis, basis, -menge, kosten / menge, kosten, geb, id = id, klasse = "CRYPTO")
                else -> b.nicht(r)
            }
        }
    }

    // Kuerzel der Basiswaehrung eines Euro-Paars (XXBTZEUR, XBTEUR, ETHEUR), sonst null
    internal fun krakenBasis(paar: String): String? {
        val p = paar.trim().uppercase()
        val b = when {
            p.endsWith("ZEUR") && p.length == 8 -> p.dropLast(4)
            p.endsWith("EUR") && p.length >= 6 -> p.dropLast(3)
            else -> return null
        }.let { if (it.length == 4 && it.startsWith("X")) it.drop(1) else it }
        if (b.length !in 2..6 || !b.all { it.isLetterOrDigit() }) return null
        return when (b) { "XBT" -> "BTC"; "XDG" -> "DOGE"; else -> b }
    }

    // ------------------------------------------------------------ CSV-Formate nach Spaltennamen (0.84)
    //
    // Quellen der Spaltenlisten, alle am 2026-11-27 geprueft:
    // - Finanzfluss/extraETF-Vorlage: https://www.finanzfluss.de/copilot/hilfe/csv-import/ (Spalten Datum, ISIN, Name, Typ,
    //   Transaktion, Preis, Anzahl, Gebuehren, Steuern, Waehrung, Wechselkurs; UTF-8, Semikolon, Datum TT.MM.JJJJ) und deren
    //   Beispieldatei (deutsche Zahlen, Transaktion Kauf/Verkauf/Dividende, Typ Aktie). Fuer extraETF nennt die Suchtrefferseite
    //   support.extraetf.com (Import aus CSV) Datum, ISIN, Name, Transaktion, Preis, Anzahl, Gebuehren, Steuern, Wechselkurs mit den Werten
    //   Kauf, Verkauf, Dividende, Kupon, Einbuchung, Ausbuchung; die Seite selbst war nicht abrufbar (403), der echte
    //   extraETF-Export ist daher nicht belegt. Die Vorlage wird deshalb ueber die Kernspalten erkannt.
    // - Parqet: https://faq.parqet.com/de/articles/870989 (Import: type, date oder datetime, identifier/isin/wkn, price, shares,
    //   tax, fee, optional amount, currency, assetType, fxrate, time; Typen Buy, Sell, Dividend, Interest, TransferIn, TransferOut, Cost)
    //   und https://parqet.com/en/blog/export (Export: datetime, date, time, price, shares, amount, tax, fee, realizedgains, type, broker,
    //   isin, wkn, originalcurrency, currency, fxrate, holding, holdingname, holdingnickname, exchange, avgholdingperiod).
    //   Aufbau ausserdem nach tresor-import (AGPL-3.0, github.com/tresorone/tresor-import, src/apps/generic/csv). Ein echter Export lag nicht vor.
    // - Portfolio Performance: Spaltennamen nach den Beispieldateien von tresor-import (tests/apps/portfolioPerformance, AGPL-3.0):
    //   Datum, Typ, Wert, Buchungswaehrung, Bruttobetrag, Waehrung Bruttobetrag, Wechselkurs, Gebuehren, Steuern, Stueck, ISIN, WKN,
    //   Ticker-Symbol, Wertpapiername, Notiz, englisch Date, Type, Value, Transaction Currency, Gross Amount, Currency Gross Amount,
    //   Exchange Rate, Fees, Taxes, Shares, Ticker Symbol, Security Name, Note. Eingesehen, aber kein Code uebernommen
    //   (Portfolio Performance steht unter der EPL).

    // Spaltennamen der Kopfzeile, klein, ohne Anfuehrungszeichen und Byte-Order-Mark.
    private fun kopfFelder(text: String): List<String> {
        val zeile = text.trimStart('\uFEFF').lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return TradeRepublicImport.csv(zeile, trenner(text)).firstOrNull().orEmpty().map { it.trim().trimStart('\uFEFF').lowercase() }
    }

    private fun erkennenSpalten(text: String): Format? {
        val f = kopfFelder(text).toSet()
        fun alle(vararg w: String) = w.all { it in f }
        fun eins(vararg w: String) = w.any { it in f }
        return when {
            (alle("datum", "typ", "wert", "steuern", "isin") && eins("stück", "stueck", "stuck")) ||
                alle("date", "type", "value", "taxes", "shares", "isin") -> Format.PORTFOLIO_PERFORMANCE
            eins("datetime", "date") && alle("type", "tax", "fee") && eins("isin", "identifier", "wkn", "holding") &&
                (alle("price", "shares") || alle("amount", "holding")) -> Format.PARQET
            alle("datum", "isin", "transaktion", "preis", "anzahl") -> Format.VORLAGE
            else -> null
        }
    }

    // Zahl mit Komma oder Punkt als Dezimaltrenner; ein einzelner Punkt vor genau drei Ziffern gilt als Tausenderpunkt,
    // wenn tausender gesetzt ist (Portfolio Performance schreibt 1.000 fuer tausend Stueck).
    private fun zahlDe(roh: String, tausender: Boolean = false): Double? {
        val t = roh.trim()
        return zahl(if (tausender && Regex("""^-?\d{1,3}(\.\d{3})+$""").matches(t)) t.replace(".", "") else t, true)
    }

    // Finanzfluss/extraETF-Vorlage: Datum, ISIN, Name, Typ, Transaktion, Preis (je Stueck), Anzahl, Gebuehren, Steuern
    // (beide positiv), Waehrung, Wechselkurs. Bei Dividenden steht der Betrag je Stueck im Preis. Waehrungen ausser Euro:
    // Annahme Einheiten je Euro, wie bei den uebrigen Formaten; die Bedeutung des Wechselkurses nennt die Quelle nicht.
    private fun vorlage(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text) { "transaktion" in it && "isin" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("datum"); val iIsin = s.idx("isin"); val iName = s.idx("name"); val iTyp = s.idx("typ")
        val iArt = s.idx("transaktion"); val iPreis = s.idx("preis"); val iAnz = s.idx("anzahl")
        val iGeb = s.idx("gebühren", "gebuehren", "gebuhren"); val iSt = s.idx("steuern")
        val iW = s.idx("währung", "waehrung", "wahrung"); val iFx = s.idx("wechselkurs")
        return daten.mapNotNull { r ->
            val zeit = zeit(r.feld(iDat))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val isin = r.feld(iIsin); val name = r.feld(iName)
            if (isin.isBlank() && name.isBlank()) return@mapNotNull b.nicht(r)
            val w = r.feld(iW).uppercase()
            val kurs = zahlDe(r.feld(iFx))?.takeIf { it > 0 }
            val fremd = w.isNotBlank() && w != "EUR"
            val f = if (fremd && kurs != null) 1.0 / kurs else 1.0
            val preis = zahlDe(r.feld(iPreis))?.let { kotlin.math.abs(it) * f }
            val anz = zahlDe(r.feld(iAnz))?.let { kotlin.math.abs(it) }
            val geb = -kotlin.math.abs(zahlDe(r.feld(iGeb)) ?: 0.0) * f
            val steuer = -kotlin.math.abs(zahlDe(r.feld(iSt)) ?: 0.0) * f
            val typ = r.feld(iTyp).lowercase()
            val klasse = when {
                "krypto" in typ || "crypto" in typ -> "CRYPTO"
                "etf" in typ || "fonds" in typ || "fund" in typ -> "FUND"
                else -> "STOCK"
            }
            val id = kennung(r)
            val z: Zeile? = when (r.feld(iArt).lowercase()) {
                "kauf", "buy", "sparplan" ->
                    if (preis == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "BUY", name, isin, anz, preis, -preis * anz, geb, steuer, id, klasse)
                "verkauf", "sell" ->
                    if (preis == null || anz == null || anz == 0.0) b.nicht(r) else zeile(zeit, "SELL", name, isin, -anz, preis, preis * anz, geb, steuer, id, klasse)
                // Dividende und Kupon: Betrag je Stueck mal Anzahl, ohne Anzahl der Betrag selbst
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

    // Parqet-Import und -Export: Semikolon, Datum als date, datetime (ISO) oder date mit time; shares immer positiv,
    // tax und fee positiv. Waehrung leer gilt als Euro. Splits stehen im Export ohne bekannte Form und werden gemeldet.
    // Cash-Holdings (assetType Cash): Buy als Einzahlung, Sell als Auszahlung, Cost als Gebuehr; die Zuordnung ist aus der
    // Anleitung abgeleitet, nicht an einer Datei belegt.
    private fun parqet(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text) { "type" in it && "tax" in it && "fee" in it } ?: return emptyList()
        val kennung = Kennungen()
        val iDt = s.idx("datetime"); val iDat = s.idx("date"); val iUhr = s.idx("time"); val iPreis = s.idx("price"); val iAnz = s.idx("shares")
        val iBetrag = s.idx("amount"); val iSt = s.idx("tax"); val iGeb = s.idx("fee"); val iTyp = s.idx("type")
        val iIsin = s.idx("isin"); val iKenn = s.idx("identifier"); val iWkn = s.idx("wkn"); val iName = s.idx("holdingname", "holdingnickname")
        val iW = s.idx("currency"); val iFx = s.idx("fxrate"); val iArt = s.idx("assettype")
        return daten.mapNotNull { r ->
            val zeit = zeit(r.feld(iDt).ifBlank { r.feld(iDat) }, r.feld(iUhr))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val kenn = r.feld(iIsin).ifBlank { r.feld(iKenn) }.ifBlank { r.feld(iWkn) }
            val name = r.feld(iName).ifBlank { kenn }
            val w = r.feld(iW).uppercase()
            val kurs = zahlDe(r.feld(iFx))?.takeIf { it > 0 }
            val fremd = w.isNotBlank() && w != "EUR"
            val f = if (fremd && kurs != null) 1.0 / kurs else 1.0
            val preis = zahlDe(r.feld(iPreis))?.let { kotlin.math.abs(it) * f }
            val anz = zahlDe(r.feld(iAnz))?.let { kotlin.math.abs(it) }
            // Gesamtbetrag: Preis mal Stueck, sonst die Spalte amount
            val wert = (if (preis != null && anz != null) preis * anz else zahlDe(r.feld(iBetrag))?.let { kotlin.math.abs(it) * f })
            val geb = -kotlin.math.abs(zahlDe(r.feld(iGeb)) ?: 0.0) * f
            val steuer = -kotlin.math.abs(zahlDe(r.feld(iSt)) ?: 0.0) * f
            val typ = r.feld(iTyp).lowercase()
            val art = r.feld(iArt).lowercase()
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

    // Portfolio Performance, Datei > Exportieren > Konto- oder Depotumsaetze (deutsche oder englische Spaltennamen, Semikolon,
    // Datum 2020-06-17T09:38, Zahlen mit Komma). Wert ist der Betrag mit Gebuehren und Steuern: bei Kauf davon abziehen,
    // bei Verkauf dazurechnen, bei Dividende ist er netto. Kauf und Verkauf ohne Stueck sind die Geldseite eines Wertpapiergeschaefts
    // im Kontoexport und stehen mit Stueck im Depotexport; sie zaehlen nicht. Bezeichnungen der Arten ausser den neun aus den
    // Beispieldateien (Zinsen, Gebuehren, Steuern und ihre Erstattungen) sind aus der Oberflaeche von Portfolio Performance bekannt,
    // aber in den lokalen Quellen nicht belegt.
    private fun portfolioPerformance(text: String, b: Bericht): List<Zeile> {
        val (s, daten) = tabelle(text) { ("datum" in it || "date" in it) && ("typ" in it || "type" in it) && ("wert" in it || "value" in it) } ?: return emptyList()
        val kennung = Kennungen()
        val iDat = s.idx("datum", "date"); val iTyp = s.idx("typ", "type"); val iWert = s.idx("wert", "value")
        val iW = s.idx("buchungswährung", "buchungswaehrung", "transaction currency"); val iGeb = s.idx("gebühren", "gebuehren", "fees")
        val iSt = s.idx("steuern", "taxes"); val iAnz = s.idx("stück", "stueck", "stuck", "shares")
        val iIsin = s.idx("isin"); val iWkn = s.idx("wkn"); val iTicker = s.idx("ticker-symbol", "ticker symbol")
        val iName = s.idx("wertpapiername", "security name")
        return daten.mapNotNull { r ->
            val zeit = zeit(r.feld(iDat))
            if (zeit == 0L) return@mapNotNull b.nicht(r)
            val typ = r.feld(iTyp).lowercase()
            val wert = zahlDe(r.feld(iWert), true)?.let { kotlin.math.abs(it) } ?: return@mapNotNull b.nicht(r)
            val geb = kotlin.math.abs(zahlDe(r.feld(iGeb), true) ?: 0.0)
            val st = kotlin.math.abs(zahlDe(r.feld(iSt), true) ?: 0.0)
            val anz = zahlDe(r.feld(iAnz), true)?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            val symbol = r.feld(iIsin).ifBlank { r.feld(iWkn) }.ifBlank { r.feld(iTicker) }
            val name = r.feld(iName).ifBlank { symbol }
            val w = r.feld(iW).uppercase()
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
                // Dividende: Wert ist netto, brutto = Wert + Steuern + Gebuehren
                "dividende", "dividend" -> zeile(zeit, "DIVIDEND", name, symbol, betrag = wert + geb + st, gebuehr = -geb, steuer = -st, id = id)
                "einlage", "deposit" -> zeile(zeit, "DEPOSIT", betrag = wert, id = id)
                "entnahme", "removal" -> zeile(zeit, "WITHDRAWAL", betrag = -wert, id = id)
                "einlieferung", "delivery (inbound)" ->
                    if (anz == null) b.nicht(r) else zeile(zeit, "EINLIEFERUNG", name, symbol, anz, (wert - geb - st) / anz, 0.0, -geb, 0.0, id)
                "auslieferung", "delivery (outbound)" ->
                    if (anz == null) b.nicht(r) else zeile(zeit, "TRANSFER_OUT", name, symbol, -anz, 0.0, 0.0, -geb, 0.0, id)
                // Umbuchung mit Stueck verschiebt Wertpapiere, ohne Stueck Geld zwischen eigenen Konten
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
            // Geldseite eines Wertpapiergeschaefts im Kontoexport: kein Fehler, die Buchung steht im Depotexport
            if (z == null && (typ == "kauf" || typ == "buy" || typ == "verkauf" || typ == "sell") && anz == null) return@mapNotNull null
            if (z == null && typ in setOf("kauf", "buy", "verkauf", "sell")) return@mapNotNull b.nicht(r)
            if (z != null && w.isNotBlank() && w != "EUR") b.ohneWechselkurs++
            z
        }
    }
}
