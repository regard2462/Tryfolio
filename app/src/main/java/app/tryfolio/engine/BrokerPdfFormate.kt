package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Abrechnung
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import java.time.LocalDate

// Fixed layouts of the securities trade confirmations of individual brokers (buy and sell only, local, without network).
// Each function returns null as soon as the document is not a buy or sell (dividend, tax, account statement, portfolio statement)
// or a value was not read reliably. Wrong amounts are worse than not recognized.
// The layouts of the brokers Flatex, Consorsbank, DAB, onvista, Baader Bank and Smartbroker follow observations from
// tresor-import (AGPL-3.0, https://github.com/tresorone/tresor-import), the logic is newly written in Kotlin.
internal object BrokerPdfFormate {

    // Number in German notation without sign
    internal const val NUM = """(?:\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+(?:,\d+)?)"""
    internal const val WAEHR = """(?-i:[A-Z]{3})(?![A-Za-z])"""
    internal val ISIN = Regex("""\b([A-Z]{2}[A-Z0-9]{9}\d)\b""")
    internal val DATUM = Regex("""\b([0-3]?\d)\.([01]?\d)\.((?:19|20)\d{2})\b""")

    // Intermediate result of a layout before validation
    internal class Roh(
        val richtung: Richtung,
        val isin: String,
        val name: String,
        val stueck: Double,
        val kurs: Double?,
        val kursW: String?,
        val brutto: Double?,
        val bruttoW: String?,
        val datum: LocalDate,
        val gebuehr: Double = 0.0,
        val gebuehrFremd: Map<String, Double> = emptyMap(),
        val steuer: Double = 0.0,
    )

    // Text in the form in which all layouts search: lines and a flat version with single spaces
    internal class Doc(text: String) {
        val zeilen: List<String> = text.lines().map { it.trim().replace(Regex("""[ \t ]+"""), " ") }.filter { it.isNotEmpty() }
        val flach: String = zeilen.joinToString(" ")
        val klein: String = flach.lowercase()
    }

    // English documents write 1,234.56: swap the separators between digits, dates remain.
    private val ZAHLENTEIL = Regex("""\d{1,2}\.\d{1,2}\.\d{2,4}|\d+(?:[.,]\d+)+""")
    private val DATUMSTEIL = Regex("""\d{1,2}\.\d{1,2}\.\d{4}""")
    private val LEERZEICHEN_TAUSENDER = Regex("""(?<![\d,.])(\d{1,3}) (\d{3},\d{2})\b""")

    fun germanNumbers(flach0: String): String = englishToGerman(LEERZEICHEN_TAUSENDER.replaceSparingly(flach0) { it.groupValues[1] + it.groupValues[2] })

    // Like germanNumbers, but without the merging of "2 103,60" (French thousands marks), which would grab wrongly on table rows with
    // quantity and price one after the other
    fun englishToGerman(flach: String): String {
        val englisch = Regex("""\d\.\d{2}\s?(?:EUR|USD|CHF|GBP)\b|\d,\d{3}\.\d""").containsMatchIn(flach) &&
            !Regex("""\d,\d{2}\s?(?:EUR|USD|CHF|GBP)\b""").containsMatchIn(flach)
        if (!englisch) return flach
        return ZAHLENTEIL.replaceSparingly(flach) { m ->
            if (DATUMSTEIL.matches(m.value)) m.value
            else m.value.map { c -> if (c == '.') ',' else if (c == ',') '.' else c }.joinToString("")
        }
    }

    fun numberFrom(s: String): Double? = BrokerPdfImport.parsePdfAmount(s.trim().trimEnd('-', '+').trimStart('+'))

    fun dateOf(s: String): LocalDate? {
        val m = DATUM.find(s) ?: return null
        return runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
    }

    // First match as a date after a pattern (group 1 is the date)
    internal fun dateAfter(f: String, muster: Regex): LocalDate? = muster.find(f)?.let { dateOf(it.groupValues[1]) }

    // Allow only currency codes that occur as such
    internal fun w(s: String?): String? = s?.uppercase()?.takeIf { it.length == 3 }

    fun lies(broker: Broker, d: Doc): Abrechnung? = when (broker) {
        Broker.TRADE_REPUBLIC -> tradeRepublic(d)
        Broker.SCALABLE -> scalable(d) ?: baader(d, Broker.SCALABLE)
        Broker.ING -> ing(d)
        Broker.DKB -> dkb(d)
        Broker.POSTBANK -> dkb(d, Broker.POSTBANK)
        Broker.DEUTSCHE_BANK -> deutscheBank(d)
        Broker.COMDIRECT -> comdirect(d)
        Broker.CONSORS -> consors(d)
        Broker.FLATEX -> flatex(d)
        Broker.DAB, Broker.ONVISTA, Broker.SMARTBROKER -> stockCategory(d, broker) ?: baader(d, broker)
        // S Broker also prints in the layout of DKB ("Wertpapier Abrechnung Kauf")
        Broker.SBROKER -> stockCategory(d, broker) ?: baader(d, broker) ?: dkb(d, broker)
        Broker.BAADER -> baader(d, broker) ?: stockCategory(d, broker)
        // 1822direkt prints in the layout of DKB ("Wertpapier Abrechnung Kauf") or of the DAB group
        Broker.DIREKT1822 -> baader(d, broker) ?: stockCategory(d, broker) ?: dkb(d, broker)
        in BrokerPdfFormateWeitere.NEUE -> BrokerPdfFormateWeitere.lies(broker, d)
        else -> null
    }

    // ------------------------------------------------------------------ Several confirmations in one text

    // Line with which a single document begins per broker. From this line on the layout finds everything needed (direction, security,
    // date, price, items). They are the same anchors at which the layouts report several documents as ambiguous.
    private fun receiptStart(broker: Broker): Regex? = when (broker) {
        Broker.TRADE_REPUBLIC -> Regex("""^(?:WERTPAPIERABRECHNUNG|SECURITIES SETTLEMENT)\b""", RegexOption.IGNORE_CASE)
        Broker.SCALABLE -> Regex("""^(?:Wertpapierabrechnung|Contract note)\b""", RegexOption.IGNORE_CASE)
        Broker.ING -> Regex("""^Wertpapierabrechnung\s+(?:Kauf|Verkauf|Bezug|Verk\.)""")
        Broker.DEUTSCHE_BANK -> Regex("""^Abrechnung:\s*(?:Kauf|Verkauf) von Wertpapieren""")
        Broker.DKB, Broker.POSTBANK -> Regex("""^Wertpapier\s*Abrechnung\s+(?:Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)""")
        Broker.COMDIRECT -> Regex("""ABRECHNUNG VOM\s+\d{2}\.\d{2}\.\d{4}""", RegexOption.IGNORE_CASE)
        Broker.CONSORS -> Regex("""^(?:WERTPAPIERABRECHNUNG|ORDERABRECHNUNG)\b""")
        Broker.FLATEX -> Regex("""^Nr\.\s*\d+(?:/\d+)?\s+(?:Kauf|Verkauf)\s""")
        Broker.DAB, Broker.ONVISTA, Broker.SMARTBROKER, Broker.SBROKER, Broker.BAADER, Broker.DIREKT1822 ->
            Regex("""Wir haben für Sie (?:gekauft|verkauft)|^Wertpapierabrechnung\s*:\s*(?:Kauf|Verkauf)""")
        else -> null
    }

    private val COMDIRECT_KERN = Regex("""^Wertpapier(?:kauf|verkauf)""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    // Splits the text into the individual documents (per document the lines from its beginning to the beginning of the next).
    // Null if the text contains at most one document: then the single layout applies as before.
    fun partsOf(broker: Broker, d: Doc): List<String>? {
        if (broker in BrokerPdfFormateWeitere.NEUE) return BrokerPdfFormateWeitere.partsOf(broker, d)
        val re = receiptStart(broker) ?: return null
        val starts = d.zeilen.indices.filter { re.containsMatchIn(d.zeilen[it]) }
        if (starts.size < 2) return null
        val roh = starts.mapIndexed { i, s ->
            d.zeilen.subList(s, if (i + 1 < starts.size) starts[i + 1] else d.zeilen.size).joinToString("\n")
        }
        // A header without document content is not a document of its own but repeats the title. Depending on the layout, the first title comes
        // before the content (Scalable, Baader: the part belongs to the next document) or the following page repeats the header after the
        // content (all others: the part belongs to the previous document).
        val vorwaerts = broker == Broker.SCALABLE || broker == Broker.BAADER || broker == Broker.DIREKT1822 || broker == Broker.DAB ||
            broker == Broker.ONVISTA || broker == Broker.SMARTBROKER || broker == Broker.SBROKER
        val kern = if (broker == Broker.COMDIRECT) COMDIRECT_KERN else ISIN
        val teile = ArrayList<String>()
        var offen = ""
        for (t in roh) {
            val hat = kern.containsMatchIn(t)
            when {
                hat -> { teile += if (offen.isEmpty()) t else offen + "\n" + t; offen = "" }
                vorwaerts -> offen = if (offen.isEmpty()) t else offen + "\n" + t
                teile.isNotEmpty() -> teile[teile.size - 1] = teile.last() + "\n" + t
                else -> offen = t
            }
        }
        if (offen.isNotEmpty()) { if (teile.isEmpty()) teile += offen else teile[teile.size - 1] = teile.last() + "\n" + offen }
        return if (teile.size < 2) null else teile
    }

    // Titles and keywords of documents that are not a buy or sell
    private val KEIN_GESCHAEFT = Regex(
        """dividende|ertragsgutschrift|ertragsthesaurierung|zinsabrechnung|kontoauszug|depotauszug|vorabpauschale|rechnungsabschluss|steuerabrechnung|steuerkorrektur|steuererstattung|steuermitteilung|tilgung|rückzahlung|fälligkeit|kapitalerhöhung|kapitalherabsetzung|umtausch|spin-off|bezugsrecht|aktiensplit|aktienteilung|verschmelzung|übertrag|einlieferung|auslieferung|ex-ante|kosteninformation|jahressteuerbescheinigung|finanzreport|verwahrentgelt|erträgnisaufstellung|verlustverrechnung|zinsen|ausbuchung|einbuchung""",
        RegexOption.IGNORE_CASE,
    )

    // True if the text reports a non-trade. Looks only at the header (first lines), because footers of the confirmations
    // may contain such words.
    fun isNotATrade(d: Doc): Boolean = KEIN_GESCHAEFT.containsMatchIn(d.zeilen.take(25).joinToString(" "))

    // ------------------------------------------------------------------ Items (fees and taxes)

    private const val GEBUEHR_LABEL =
        """Fremdkostenzuschlag|Abwicklungskostenpauschale|External cost surcharge|Order fees|Abwicklungspauschale|Fremde Spesen|Eigene Spesen|Fremdspesen|Auslandsspesen|Gebühr Kundenweisung|Orderprovision|Provision|Ordergebühren?|Orderentgelt|Transaktionsentgelt|Handelsentgelt|Handelsplatzgebühr|Börsenplatzabhäng\. Entgelt|Börsenplatzentgelt|Börsenplatzgebühr|Börsengebühr|Maklercourtage|Maklergebühr|Courtage|Variables? Transaktionsentgelte?|Abwicklungskosten|Abwickl\.entgelt Clearstream|Grundgebühr|Ausgabegebühr|Handelsplatzentgelt|Mindermengenzuschlag(?: Finanzen\.net)?|Variable Börsenspesen|Fixe Börsenspesen|Abwicklungsgebühr|Abwicklungsentgelt|Übertragungs-/Liefergebühr|Liefergebühr|Clearstream Gebühr|Handelsgebühr|Tradinggebühr|Regulierung|Schlussnoten|Sonstige Spesen|Sonstige Kosten|Entgelt|Gebühren?"""

    private const val STEUER_LABEL =
        """Financial transaction taxes?|Kapitalertragsteuer|Kapitalertragssteuer|Zinssteuer|Capital gains tax|Solidarity surcharge|Solidaritätszuschlag|Kirchensteuer|Finanztransaktionssteuer|Quellensteuer|Einbehaltene Steuer|Einbehaltene Kapitalertragsteuer|Stempelsteuer|Börsenumsatzsteuer|Transaktionssteuer"""

    // Amount after a label: first amount after the label (currency before or after), sign before or after
    private val POSTEN_BETRAG = """\s*:?\s*(?:$NUM\s*%\s*(?:(?:vom Kurswert|auf\s*(?:$WAEHR\s*)?$NUM\s*(?:$WAEHR)?)\s*)?)?(?:($WAEHR)\s*)?([-+]?)\s*($NUM)(-?)\s*($WAEHR)?"""

    class Summen(val gebuehr: Double, val fremd: Map<String, Double>, val steuer: Double)

    // Sums fees and taxes from the text window. Each label counts once (total lines replace single lines).
    // Tax: paid positive, refunded negative. The sign "-" counts as a deduction.
    fun itemOf(
        fenster: String,
        steuernLesen: Boolean = true,
        abzugOhneVorzeichen: Boolean = false,
        plusIstZahlung: Boolean = false,
        labels: String = GEBUEHR_LABEL,
    ): Summen {
        var geb = 0.0
        val fremd = LinkedHashMap<String, Double>()
        val gesehen = HashSet<String>()
        val re = Regex("""(?<![\p{L}])(?:Gesamt\s*)?($labels)(?: Börse| Ausland)?(?![\p{L}])$POSTEN_BETRAG""", RegexOption.IGNORE_CASE)
        for (m in re.findAll(fenster)) {
            val key = m.groupValues[1].lowercase()
            if (!gesehen.add(key)) continue
            val v = numberFrom(m.groupValues[4]) ?: continue
            if (v > 2000.0) continue
            val cur = (m.groupValues[2].ifBlank { m.groupValues[6] }).uppercase()
            if (cur.isBlank() || cur == "EUR") geb += v else fremd[cur] = (fremd[cur] ?: 0.0) + v
        }
        var steuer = 0.0
        if (steuernLesen) {
            val st = Regex("""(?<![\p{L}])($STEUER_LABEL)(?![\p{L}])$POSTEN_BETRAG""", RegexOption.IGNORE_CASE)
            val gesehenSt = HashSet<String>()
            for (m in st.findAll(fenster)) {
                val key = m.groupValues[1].lowercase()
                if (!gesehenSt.add(key)) continue
                val v = numberFrom(m.groupValues[4]) ?: continue
                val cur = (m.groupValues[2].ifBlank { m.groupValues[6] }).uppercase()
                if (cur.isNotBlank() && cur != "EUR") continue
                // Sign: "-" before or after means deducted, i.e. paid
                val abgezogen = m.groupValues[3] == "-" || m.groupValues[5] == "-" || (abzugOhneVorzeichen && m.groupValues[3] != "+") || (plusIstZahlung && m.groupValues[3] == "+")
                steuer +=if (abgezogen) v else -v
            }
        }
        return Summen(geb, fremd, steuer)
    }

    // ------------------------------------------------------------------ Completion

    // Checks an intermediate result and builds the confirmation. Price and amount in different currencies: the amount applies.
    internal fun finishedState(broker: Broker, r: Roh): Abrechnung? {
        if (!(r.stueck > 0.0) || r.stueck > 1e9) return null
        var kurs = r.kurs
        var waehrung = r.kursW ?: r.bruttoW ?: "EUR"
        var brutto = r.brutto
        if (kurs != null && brutto != null && r.kursW != null && r.bruttoW != null && r.kursW != r.bruttoW) {
            kurs = null
        }
        if (kurs == null) {
            if (brutto == null || brutto <= 0.0) return null
            kurs = brutto / r.stueck
            waehrung = r.bruttoW ?: "EUR"
        } else if (brutto != null) {
            val p = r.stueck * kurs
            if (kotlin.math.abs(p - brutto) > maxOf(0.06, 0.004 * brutto)) return null
        }
        if (!(kurs > 0.0)) return null
        if (brutto != null && brutto <= 0.0) brutto = null
        return Abrechnung(
            broker = broker, richtung = r.richtung, isin = r.isin, name = r.name.ifBlank { r.isin },
            stueck = r.stueck, kurs = kurs, gebuehr = r.gebuehr, datum = r.datum, waehrung = waehrung,
            gebuehrFremd = r.gebuehrFremd, steuer = r.steuer, brutto = brutto,
        )
    }

    // First ISIN in the window
    internal fun isinInText(s: String): String? = ISIN.find(s)?.groupValues?.get(1)

    internal fun sanitized(s: String): String = s.replace(Regex("""\s+"""), " ").trim(' ', '-', ':', '|')

    // ------------------------------------------------------------------ Trade Republic

    fun tradeRepublic(d: Doc): Abrechnung? {
        val f = germanNumbers(d.flach)
        if (!Regex("""WERTPAPIERABRECHNUNG|SECURITIES SETTLEMENT""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
        // Direction and time: "Market-Order Kauf am 13.05.2019, um 12:14 Uhr" or "Sparplanausführung am 02.10.2024"
        val rm = Regex("""\b(Kauf|Verkauf|Buy|Sell)\s+(?:am|on)\s+(\d{2}\.\d{2}\.\d{4})""", RegexOption.IGNORE_CASE).find(f)
        val richtung: Richtung
        val datum: LocalDate
        if (rm != null) {
            richtung = if (rm.groupValues[1].lowercase() in listOf("kauf", "buy")) Richtung.KAUF else Richtung.VERKAUF
            datum = dateOf(rm.groupValues[2]) ?: return null
        } else {
            val sm = Regex("""(?:Sparplanausf(?:ü|ue)hrung|[\p{L}-]*Ausf(?:ü|ue)hrung(?: (?:von|der) [\p{L} ]{3,30}?)?)\s+am\s+(\d{2}\.\d{2}\.\d{4})|(?:Savings plan execution|Execution of [\p{L} ]{3,30}?)\s+on\s+(\d{2}\.\d{2}\.\d{4})""", RegexOption.IGNORE_CASE).find(f) ?: return null
            richtung = Richtung.KAUF
            datum = dateOf(sm.groupValues[1].ifBlank { sm.groupValues[2] }) ?: return null
        }
        // Position: "<Name> 1 Stk. 24,045 EUR 24,05 EUR" or bond "1.253,51 USD 92,41 % 996,70 EUR"
        val kopfRe = Regex("""POSITION\s+(?:ANZAHL|NOMINALE|QUANTITY|NOMINAL)\s+(?:[A-ZÄÖÜ]+\s+){1,2}?(?:BETRAG|AMOUNT)\b""", RegexOption.IGNORE_CASE)
        if (occursMultipleTimes(f, kopfRe) || Regex("""\bKorrektur des Belegs|\bStorno""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
        val kopf = kopfRe.find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val ende = Regex("""\b(?:GESAMT|TOTAL)\b""").find(rest)?.range?.first ?: rest.length
        val pos = rest.substring(0, ende)
        val stueck: Double
        val kurs: Double?
        val kursW: String?
        val brutto: Double
        val bruttoW: String
        val name: String
        val stk = Regex("""($NUM)\s*(?:Stk\.|pcs\.?)\s*($NUM)\s*($WAEHR)\s*($NUM)\s*($WAEHR)""", RegexOption.IGNORE_CASE).find(pos)
        if (stk != null) {
            stueck = numberFrom(stk.groupValues[1]) ?: return null
            kurs = numberFrom(stk.groupValues[2])
            kursW = stk.groupValues[3]
            brutto = numberFrom(stk.groupValues[4]) ?: return null
            bruttoW = stk.groupValues[5]
            name = sanitized(pos.substring(0, stk.range.first))
        } else {
            val bond = Regex("""($NUM)\s*($WAEHR)\s*($NUM)\s*%\s*($NUM)\s*($WAEHR)""").find(pos) ?: return null
            stueck = numberFrom(bond.groupValues[1]) ?: return null
            kurs = null
            kursW = null
            brutto = numberFrom(bond.groupValues[4]) ?: return null
            bruttoW = bond.groupValues[5]
            name = sanitized(pos.substring(0, bond.range.first))
        }
        val isin = isinInText(pos) ?: Regex("""ISIN:?\s*([A-Z0-9]{12})""").find(f)?.groupValues?.get(1) ?: return null
        // Abrechnung to Buchung: fees and taxes
        val ab = Regex("""\bABRECHNUNG\b|\bBILLING\b""").find(rest)
        val fenster = if (ab != null) {
            val s = rest.substring(ab.range.last + 1)
            val e = Regex("""\bBUCHUNG\b|\bBOOKING\b""").find(s)?.range?.first ?: s.length
            s.substring(0, e)
        } else ""
        val sum = itemOf(fenster)
        return finishedState(
            Broker.TRADE_REPUBLIC,
            Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum.gebuehr, sum.fremd, sum.steuer),
        )
    }

    // ------------------------------------------------------------------ Scalable Capital

    fun scalable(d: Doc): Abrechnung? {
        val f = germanNumbers(d.flach)
        if (!Regex("""Wertpapierabrechnung|Contract note""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
        val zeileRe = Regex("""\b(Kauf|Verkauf|Sparplan(?:ausführung)?|Buy|Sell|Savings plan)\s+(.+?)\s+($NUM)\s*(?:Stk\.|pcs?\.?)\s*($NUM)\s*($WAEHR)\s*($NUM)\s*($WAEHR)""")
        if (occursMultipleTimes(f, zeileRe) || isCancellation(d)) return null
        val zeile = zeileRe.find(f) ?: return null
        val richtung = if (zeile.groupValues[1] in listOf("Verkauf", "Sell")) Richtung.VERKAUF else Richtung.KAUF
        val isin = isinInText(f.substring(zeile.range.last)) ?: return null
        val datum = dateAfter(f, Regex("""(?:Ausführung|Execution)\s+(\d{2}\.\d{2}\.\d{4})""")) ?: dateAfter(f, Regex("""(?:Datum|Date)\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = f.substring(zeile.range.last, minOf(f.length, zeile.range.last + 700)).substringBefore("Der Betrag wird").substringBefore("The amount will be")
        var sum = itemOf(fen, abzugOhneVorzeichen = true, plusIstZahlung = true)
        if (sum.gebuehr == 0.0) {
            // Layout with the amount before the label: "+0,99 Ordergebühren EUR"
            val v = Regex("""\+?($NUM)\s+(?:Ordergebühren?|Order fees)\s+EUR""").find(fen)?.let { numberFrom(it.groupValues[1]) }
            if (v != null) sum = Summen(v, sum.fremd, sum.steuer)
        }
        val endb = Regex("""(?:Total|Belastung|Gutschrift|Debit|Credit)\s+($NUM)\s*EUR""").find(fen)?.let { numberFrom(it.groupValues[1]) }
        return simpleStatement(
            Broker.SCALABLE, richtung, isin, sanitized(zeile.groupValues[2]), numberFrom(zeile.groupValues[3]) ?: return null,
            numberFrom(zeile.groupValues[4]), zeile.groupValues[5], numberFrom(zeile.groupValues[6]), zeile.groupValues[7],
            datum, sum, endb, f,
        )
    }

    // ------------------------------------------------------------------ shared helpers for the further layouts

    internal fun directionFromWord(wort: String): Richtung? = when (wort.lowercase()) {
        "kauf", "buy", "bezug", "ausgabe", "gekauft", "kauf aus sparplan" -> Richtung.KAUF
        "verkauf", "sell", "verk.", "rücknahme", "verkauft" -> Richtung.VERKAUF
        else -> null
    }

    // Text from the first match of von up to the match of bis (or end)
    internal fun windowOf(f: String, von: Regex, bis: Regex?): String {
        val a = von.find(f) ?: return ""
        val s = f.substring(a.range.last + 1)
        val e = bis?.find(s)?.range?.first ?: s.length
        return s.substring(0, e)
    }

    // More than one document in the text (several securities in one file): ambiguous, so do not read
    internal fun occursMultipleTimes(f: String, re: Regex): Boolean = re.findAllSparingly(f).count() > 1

    internal fun isCancellation(d: Doc): Boolean = Regex("""\bStorno\b""", RegexOption.IGNORE_CASE).containsMatchIn(d.zeilen.take(20).joinToString(" "))

    // On a buy, the market value sometimes already contains the fee (savings plans): amount debited equals market value despite a fee.
    // Then market value minus fee is the value of the securities, otherwise the fee would be deducted twice.
    private fun isFeeIncluded(richtung: Richtung, brutto: Double?, bruttoW: String?, sum: Summen, endbetrag: Double?): Double? {
        if (richtung != Richtung.KAUF || brutto == null || endbetrag == null || bruttoW != "EUR") return null
        if (sum.gebuehr <= 0.0 || sum.fremd.isNotEmpty()) return null
        val ohne = kotlin.math.abs(endbetrag - brutto) <= 0.02
        val mit = kotlin.math.abs(endbetrag - (brutto + sum.gebuehr + sum.steuer)) <= 0.02
        return if (ohne && !mit) brutto - sum.gebuehr else null
    }

    internal val ZINS = Regex("""St(?:ü|ue)ckzins|Zinsbetrag|Zinsen für|Marchzins|accrued""", RegexOption.IGNORE_CASE)

    // Reconciliation with the final amount in euro: market value -/+ costs = final amount. If items recognized in the text are missing
    // (each broker names them differently), the difference counts as a fee. Taxes remain only if they fit in.
    private fun matchUp(richtung: Richtung, brutto: Double?, bruttoW: String?, sum: Summen, endbetrag: Double?, flach: String): Summen {
        if (endbetrag == null || brutto == null || bruttoW != "EUR" || sum.fremd.isNotEmpty()) return sum
        if (ZINS.containsMatchIn(flach)) return sum
        val neben = if (richtung == Richtung.KAUF) endbetrag - brutto else brutto - endbetrag
        if (neben < -0.005) return sum
        val rest = neben - (sum.gebuehr + sum.steuer)
        if (kotlin.math.abs(rest) <= 0.02) return sum
        // If something is missing in the text: on a buy it is a fee, on a sell usually tax
        if (rest > 0.0) {
            return if (richtung == Richtung.KAUF) Summen(sum.gebuehr + rest, sum.fremd, sum.steuer)
            else Summen(sum.gebuehr, sum.fremd, sum.steuer + rest)
        }
        // Read too much: first cut the tax, then the fee
        return when {
            sum.steuer + rest >= -0.005 -> Summen(sum.gebuehr, sum.fremd, maxOf(0.0, sum.steuer + rest))
            sum.gebuehr + rest >= -0.005 -> Summen(maxOf(0.0, sum.gebuehr + rest), sum.fremd, sum.steuer)
            else -> sum
        }
    }

    internal fun simpleStatement(
        broker: Broker, richtung: Richtung, isin: String, name: String, stueck: Double,
        kurs: Double?, kursW: String?, brutto: Double?, bruttoW: String?, datum: LocalDate, sum0: Summen,
        endbetrag: Double? = null, flach: String = "",
    ): Abrechnung? {
        val sum = matchUp(richtung, brutto, bruttoW, sum0, endbetrag, flach)
        return finishedState(broker, Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum.gebuehr, sum.fremd, sum.steuer))
    }

    // ------------------------------------------------------------------ ING

    fun ing(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""Wertpapierabrechnung\s+(?:Kauf|Verkauf|Bezug|Verk\.)"""))) return null
        val titel = Regex("""Wertpapierabrechnung\s+(Kauf|Verkauf|Bezug|Verk\.)""").find(f) ?: return null
        val richtung = directionFromWord(titel.groupValues[1]) ?: return null
        val isin = Regex("""ISIN\s*\(WKN\)\s*([A-Z]{2}[A-Z0-9]{9}\d)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung\s+(.+?)\s+(?:Nominale|Kurs)\b""").find(f)?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        val nom = Regex("""Nominale\s+(?:(?:Stück|$WAEHR)\s+($NUM)|($NUM)\s+Stück)""").find(f) ?: return null
        val stueck = numberFrom(nom.groupValues[1].ifBlank { nom.groupValues[2] }) ?: return null
        val km = Regex("""\bKurs(?:\s*\([^)]*\))?\s+(?:($WAEHR)\s+)?($NUM)(?:\s*(%|$WAEHR))?""").find(f) ?: return null
        var kurs = numberFrom(km.groupValues[2])
        val kursW = km.groupValues[1].ifBlank { km.groupValues[3].takeIf { it.length == 3 } ?: "EUR" }
        val prozent = km.groupValues[3] == "%"
        val kw = Regex("""Kurswert\s+($WAEHR)\s+($NUM)""").find(f)
        var brutto = kw?.let { numberFrom(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        // Rebate (reduction of the front-end load for savings plans) lowers the market value
        val rabatt = Regex("""Rabatt\s+($WAEHR)\s*-\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[2]) }
        if (rabatt != null && brutto != null) {
            brutto -= rabatt
            kurs = null
        }
        if (prozent) kurs = null
        val datum = dateAfter(f, Regex("""(?:Ausführungstag|Schlusstag)(?:\s*/\s*-zeit)?\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = windowOf(f, Regex("""Kurswert\s+$WAEHR\s+$NUM"""), Regex("""Endbetrag|Abrechnungs-IBAN"""))
        val endb = Regex("""Endbetrag zu Ihren (?:Gunsten|Lasten)\s+$WAEHR\s+($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) }
        val sum = itemOf(fen, abzugOhneVorzeichen = true)
        return simpleStatement(Broker.ING, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ DKB

    // Postbank prints the same confirmation as DKB (title "Wertpapier Abrechnung Kauf"), hence the same layout.
    fun dkb(d: Doc, broker: Broker = Broker.DKB): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""Wertpapier\s*Abrechnung\s+(?:Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)"""))) return null
        val titel = Regex("""Wertpapier\s*Abrechnung\s+(Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)""").find(f) ?: return null
        val richtung = when (titel.groupValues[1].substringBefore(' ')) {
            "Kauf", "Ausgabe" -> Richtung.KAUF
            else -> Richtung.VERKAUF
        }
        // Line: "Stück 20 AMC ENTERTAINMENT ... US00165C1045 (A1W90H)" or bond "EUR 2.000,00 8,75 % NAME DE000A1HLTD2 (A1HLTD)"
        val kopf = Regex("""Nominale\s+Wertpapierbezeichnung\s+ISIN\s*\(WKN\)""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val z = Regex("""^\s*(Stück|STK|[A-Z]{3})\s+($NUM)\s+(.+?)\s+([A-Z]{2}[A-Z0-9]{9}\d)\s*\(""").find(rest) ?: return null
        val stueck = numberFrom(z.groupValues[2]) ?: return null
        val isin = z.groupValues[4]
        val name = sanitized(z.groupValues[3].replace(Regex("""^\d+(?:,\d+)?\s*%\s*"""), ""))
        val km = Regex("""Ausführungskurs\s+($NUM)\s*(%|$WAEHR)""").find(f) ?: return null
        val prozent = km.groupValues[2] == "%"
        val kursW = if (prozent) null else km.groupValues[2]
        val kw = Regex("""Kurswert\s+($NUM)-?\s*($WAEHR)""").find(f)
        val brutto = kw?.let { numberFrom(it.groupValues[1]) }
        val bruttoW = kw?.groupValues?.get(2)
        val datum = dateAfter(f, Regex("""Schlusstag(?:/-Zeit)?\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = windowOf(f, Regex("""Kurswert\s+$NUM-?\s*$WAEHR"""), Regex("""Ausmachender Betrag"""))
        val endb = Regex("""Ausmachender Betrag\s+(?:($NUM)-?\s*$WAEHR|$WAEHR\s+($NUM)-?)""").find(f)?.let { numberFrom(it.groupValues[1].ifBlank { it.groupValues[2] }) }
        val sum = itemOf(fen)
        return simpleStatement(broker, richtung, isin, name, stueck, if (prozent) null else numberFrom(km.groupValues[1]), kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Comdirect

    fun comdirect(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""Wertpapier-Bezeichnung\s+WPKNR/ISIN"""))) return null
        val t = Regex("""ABRECHNUNG VOM\s+\d{2}\.\d{2}\.\d{4}.{0,40}?Wertpapier(kauf|verkauf)""", RegexOption.IGNORE_CASE).find(f) ?: return null
        val richtung = if (t.groupValues[1].lowercase() == "kauf") Richtung.KAUF else Richtung.VERKAUF
        val datum = dateAfter(f, Regex("""Geschäftstag\s*:\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val kopf = Regex("""Wertpapier-Bezeichnung\s+WPKNR/ISIN""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val isin = isinInText(rest) ?: return null
        val name = sanitized(rest.substring(0, rest.indexOf(isin)).replace(Regex("""\s[A-Z0-9]{6}\s"""), " "))
        // Partial executions: lines "St. 96 EUR 124,345 EUR 11.937,12", often plus "Summe St. 120 EUR 124,345 EUR 14.921,40"
        val fuellung = Regex("""St\.\s+($NUM)\s+($WAEHR)\s+($NUM)\s+($WAEHR)\s+($NUM)""")
        val summeZ = Regex("""Summe\s+St\.\s+($NUM)\s+($WAEHR)\s+($NUM)\s+($WAEHR)\s+($NUM)""").find(rest)
        val fills = fuellung.findAllSparingly(rest).filter { !it.value.startsWith("Summe") }.toList()
        val stueck: Double
        var kurs: Double? = null
        var kursW: String? = null
        var brutto: Double? = null
        var bruttoW: String? = null
        if (summeZ != null) {
            stueck = numberFrom(summeZ.groupValues[1]) ?: return null
            kurs = numberFrom(summeZ.groupValues[3])
            kursW = summeZ.groupValues[2]
            brutto = numberFrom(summeZ.groupValues[5])
            bruttoW = summeZ.groupValues[4]
        } else if (fills.isNotEmpty()) {
            if (fills.map { it.groupValues[4] }.toSet().size != 1) return null
            stueck = fills.sumOf { numberFrom(it.groupValues[1]) ?: return null }
            brutto = fills.sumOf { numberFrom(it.groupValues[5]) ?: return null }
            bruttoW = fills.first().groupValues[4]
        } else {
            val q = Regex("""St\.\s+($NUM)\s+($WAEHR)\s+($NUM)""").find(rest)
            val nom = Regex("""Nennwert\s+.*?($WAEHR)\s+($NUM)\s+.*?Zum\s+\S+\s+von\s+($NUM)\s*%""").find(rest)
            if (q != null) {
                stueck = numberFrom(q.groupValues[1]) ?: return null
                kurs = numberFrom(q.groupValues[3])
                kursW = q.groupValues[2]
            } else if (nom != null) {
                stueck = numberFrom(nom.groupValues[2]) ?: return null
            } else return null
            val kw = Regex("""(?<![\p{L}])(?:Gesamt)?kurswert\s*:\s*($WAEHR)\s*($NUM)""", RegexOption.IGNORE_CASE).findAllSparingly(rest).toList()
                .let { l -> l.firstOrNull { it.value.startsWith("Gesamt", ignoreCase = true) } ?: l.firstOrNull() }
            brutto = kw?.let { numberFrom(it.groupValues[2]) }
            bruttoW = kw?.groupValues?.get(1)
        }
        val fen = windowOf(rest, Regex("""(?:Eigene Entgelte|(?<![\p{L}])(?:Gesamt)?kurswert\s*:\s*$WAEHR\s*$NUM)""", RegexOption.IGNORE_CASE), Regex("""Verrechnung über Konto|Verwahrungs-Art|Ermittlung der Steuerbasis|IBAN\s+Valuta"""))
        var sum = itemOf(fen, steuernLesen = false)
        // "Summe Entgelte" replaces the individual items
        Regex("""Summe Entgelte\s*:\s*($WAEHR)\s*($NUM)""").find(fen)?.let { m ->
            if (m.groupValues[1] == "EUR") sum = Summen(numberFrom(m.groupValues[2]) ?: sum.gebuehr, emptyMap(), sum.steuer)
        }
        val endb = Regex("""EUR\s+\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(rest)?.let { numberFrom(it.groupValues[1]) }
        return simpleStatement(Broker.COMDIRECT, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Consorsbank

    fun consors(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""(?:WERTPAPIERABRECHNUNG|ORDERABRECHNUNG)\s+(?:KAUF|VERKAUF)\s+AM"""))) return null
        val t = Regex("""(?:WERTPAPIERABRECHNUNG|ORDERABRECHNUNG)\s+(KAUF|VERKAUF)\s+AM\s+(\d{2}\.\d{2}\.\d{4})""").find(f) ?: return null
        val richtung = directionFromWord(t.groupValues[1]) ?: return null
        val datum = dateOf(t.groupValues[2]) ?: return null
        val kopf = Regex("""(?:Wertpapier|Bezeichnung)\s+WKN\s+ISIN""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val z = Regex("""^\s*(.+?)\s+([A-Z0-9]{6})\s+([A-Z]{2}[A-Z0-9]{9}\d)\s+Einheit\s+Umsatz(?:\s+[\p{L}]+)*?\s+(ST|$WAEHR)\s+($NUM)""").find(rest) ?: return null
        val isin = z.groupValues[3]
        val stueck = numberFrom(z.groupValues[5]) ?: return null
        val km = Regex("""(?:\bKurs|Preis pro Anteil)\s+($NUM)\s*(%|$WAEHR)?""").find(rest)
        val prozent = km?.groupValues?.get(2) == "%"
        val kursW = km?.groupValues?.get(2)?.takeIf { it.length == 3 }
        val kw = Regex("""(?:Kurswert|Nettoinventarwert)\s+(?:($WAEHR)\s+($NUM)|($NUM)\s+($WAEHR))""").find(rest)
        val brutto = kw?.let { numberFrom(it.groupValues[2].ifBlank { it.groupValues[3] }) }
        val bruttoW = kw?.let { it.groupValues[1].ifBlank { it.groupValues[4] } }
        val kurs = if (prozent || km == null) null else numberFrom(km.groupValues[1])
        val fen = windowOf(rest, Regex("""(?:Kurswert|Nettoinventarwert)\s+(?:$WAEHR\s+$NUM|$NUM\s+$WAEHR)"""), Regex("""Wert\s+\d{2}\.\d{2}\.\d{4}|zulasten Konto|zugunsten Konto"""))
        val sum = itemOf(fen, steuernLesen = false)
        val endb = (Regex("""Wert\s+\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(rest) ?: Regex("""(?:zulasten|zugunsten) Konto-Nr\.\s+\S+(?:\s+\d+)?\s+($NUM)\s*EUR""", RegexOption.IGNORE_CASE).find(rest))
            ?.let { numberFrom(it.groupValues[1]) }
        return simpleStatement(Broker.CONSORS, richtung, isin, sanitized(z.groupValues[1]), stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ DAB, onvista, Smartbroker (layout "Gattungsbezeichnung")

    fun stockCategory(d: Doc, broker: Broker): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""Wir haben für Sie (?:gekauft|verkauft)"""))) return null
        val wm = Regex("""Wir haben für Sie (gekauft|verkauft)""").find(f)
        val richtung = (if (wm != null) directionFromWord(wm.groupValues[1]) else directionFromWord(Regex("""Wertpapierabrechnung\s*:?\s+(Kauf|Verkauf)""", RegexOption.IGNORE_CASE).find(f)?.groupValues?.get(1) ?: return null)) ?: return null
        // PP form: "Gattungsbezeichnung ISIN <Name> <ISIN>"; tresor form: "Gattungsbezeichnung <Name> ISIN <ISIN>"
        val g2 = Regex("""Gattungsbezeichnung\s+((?:(?!ISIN).)+?)\s+ISIN\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)
        val g1 = Regex("""Gattungsbezeichnung\s+(?:[\p{L}.\- ]*?)ISIN\s+(.+?)\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)
        val g = g2 ?: g1 ?: return null
        val isin = g.groupValues[2]
        val name = sanitized(g.groupValues[1])
        val ab = f.substring(g.range.last)
        val qs = Regex("""Nominal\s+(?:Kurs\s+)?(STK|[A-Z]{3})\s+($NUM)\s+(?:Kurs\s+)?(?:($WAEHR)\s+)?($NUM)\s*(%)?""").find(ab) ?: return null
        val stueck = numberFrom(qs.groupValues[2]) ?: return null
        val prozent = qs.groupValues[5] == "%"
        val kursW = qs.groupValues[3].ifBlank { if (qs.groupValues[1] == "STK") null else qs.groupValues[1] }
        val kurs = if (prozent) null else numberFrom(qs.groupValues[4])
        val kw = Regex("""Kurswert\s+($WAEHR)\s+($NUM)""").find(ab)
        val brutto = kw?.let { numberFrom(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        val datum = dateAfter(ab, Regex("""Handelstag\s+(\d{2}\.\d{2}\.\d{4})""")) ?: dateAfter(ab, Regex("""Schlusstag\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = windowOf(ab, Regex("""Kurswert\s+$WAEHR\s+$NUM-?"""), Regex("""Wert\s+Konto-Nr\.|Betrag zu Ihren"""))
        val sum = itemOf(fen, steuernLesen = false)
        val endb = Regex("""Betrag zu Ihren (?:Lasten|Gunsten)\s+\d{2}\.\d{2}\.\d{4}\s+\d+\s+(?:\S+\s+$NUM\s+)?$WAEHR\s+($NUM)""").find(ab)?.let { numberFrom(it.groupValues[1]) }
        val netto = isFeeIncluded(richtung, brutto, bruttoW, sum, endb)
        return if (netto != null) simpleStatement(broker, richtung, isin, name, stueck, null, null, netto, bruttoW, datum, sum, endb, f)
        else simpleStatement(broker, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Baader Bank (also Scalable Capital wealth management, old)

    fun baader(d: Doc, broker: Broker): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || occursMultipleTimes(f, Regex("""Nominale\s+ISIN:"""))) return null
        val t = Regex("""Wertpapierabrechnung\s*:\s*(Kauf|Verkauf)""").find(f) ?: return null
        val richtung = directionFromWord(t.groupValues[1]) ?: return null
        val z = Regex("""Nominale\s+ISIN:\s*([A-Z]{2}[A-Z0-9]{9}\d)\s+WKN:\s*\S+\s+Kurs\s+(STK|$WAEHR)\s+($NUM)\s+(.+?)\s+($WAEHR)\s+($NUM)""").find(f)
        val b = Regex("""Nominale\s+ISIN:\s*([A-Z]{2}[A-Z0-9]{9}\d)\s+WKN:\s*\S+\s+Kurs\s+($WAEHR)\s+($NUM)\s+$NUM\s*%\s+$NUM\s*%""").find(f)
        val isin: String
        val stueck: Double
        var kurs: Double? = null
        var kursW: String? = null
        val name: String
        if (z != null) {
            isin = z.groupValues[1]
            stueck = numberFrom(z.groupValues[3]) ?: return null
            kurs = numberFrom(z.groupValues[6])
            kursW = z.groupValues[5]
            name = sanitized(z.groupValues[4])
        } else if (b != null) {
            isin = b.groupValues[1]
            stueck = numberFrom(b.groupValues[3]) ?: return null
            name = isin
        } else return null
        val kw = Regex("""Kurswert\s+(?:Umrechnungskurs\s+\S+:\s*$NUM\s+)?($WAEHR)\s+($NUM)""").find(f)
        val brutto = kw?.let { numberFrom(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        val datum = dateAfter(f, Regex("""Handelsdatum\s+Handelsuhrzeit\s+(\d{2}\.\d{2}\.\d{4})""")) ?: dateAfter(f, Regex("""Auftragsdatum:\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = windowOf(f, Regex("""Kurswert\s+(?:Umrechnungskurs\s+\S+:\s*$NUM\s+)?$WAEHR\s+$NUM"""), Regex("""Zu Lasten Konto|Zu Gunsten Konto|Die Wertpapiere"""))
        val sum = itemOf(fen, steuernLesen = false)
        val endb = Regex("""Zu (?:Lasten|Gunsten) Konto\s+\S+\s+Valuta:\s*\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) }
        return simpleStatement(broker, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Deutsche Bank (private and business customers, maxblue)

    // Layout "Abrechnung: Kauf von Wertpapieren": header with WKN, nominal in shares, price in euro, below it items up to Belastung/Gutschrift.
    // Read only in euro with shares. The items (commission, exchange costs, taxes) come from the lines between market value and
    // Belastung/Gutschrift, and market value, items and amount of the booking must add up, otherwise the document counts as not read.
    fun deutscheBank(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        val t = Regex("""Abrechnung:\s*(Kauf|Verkauf) von Wertpapieren""").find(f) ?: return null
        val richtung = directionFromWord(t.groupValues[1]) ?: return null
        val isin = Regex("""\bISIN\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung Seite\s+\d+\s+\d+\s+\d+\s+(.+?)\s+WKN\s""").find(f)?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        val stueck = Regex("""Nominal\s+ST\s+($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kurs = Regex("""\bKurs\s+EUR\s+($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val datum = dateAfter(f, Regex("""Schlusstag/-zeit\s+\S+\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val kwIdx = d.zeilen.indexOfFirst { it.startsWith("Kurswert EUR ") }
        if (kwIdx < 0) return null
        val brutto = Regex("""^Kurswert EUR ($NUM)$""").find(d.zeilen[kwIdx])?.let { numberFrom(it.groupValues[1]) } ?: return null
        val endIdx = (kwIdx + 1 until d.zeilen.size).firstOrNull { d.zeilen[it] == "Belastung" || d.zeilen[it] == "Gutschrift" } ?: return null
        val endbetrag = Regex("""mit Wertstellung(?: \d{2}\.\d{2}\.\d{4})? EUR ($NUM)(?: \d{2}\.\d{2}\.\d{4})?$""").find(d.zeilen.getOrElse(endIdx + 1) { "" })?.let { numberFrom(it.groupValues[1]) } ?: return null
        var gebuehr = 0.0
        var steuer = 0.0
        val posten = Regex("""^(.+?) EUR (-?$NUM)$""")
        for (z in d.zeilen.subList(kwIdx + 1, endIdx)) {
            val m = posten.find(z) ?: return null
            val v = numberFrom(m.groupValues[2].removePrefix("-"))?.let { kotlin.math.abs(it) } ?: return null
            val neg = m.groupValues[2].startsWith("-")
            if (Regex("""steuer|Solidarit""", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[1])) steuer += if (neg) v else -v else gebuehr += v
        }
        val erwartet = if (richtung == Richtung.KAUF) brutto + gebuehr + steuer else brutto - gebuehr - steuer
        if (kotlin.math.abs(erwartet - endbetrag) > 0.02) return null
        return finishedState(Broker.DEUTSCHE_BANK, Roh(richtung, isin, name, stueck, kurs, "EUR", brutto, "EUR", datum, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Flatex

    fun flatex(d: Doc): Abrechnung? {
        val f = d.flach
        val bloecke = Regex("""Nr\.\s*\d+(?:/\d+)?\s+(?:Kauf|Verkauf)\s""").findAllSparingly(f).toList()
        if (bloecke.size != 1 || isCancellation(d)) return null
        val t = Regex("""Nr\.\s*\d+(?:/\d+)?\s+(Kauf|Verkauf)\s+(.+?)\s+\(([A-Z]{2}[A-Z0-9]{9}\d)(?:/[A-Z0-9]+)?\)""").find(f) ?: return null
        val richtung = directionFromWord(t.groupValues[1]) ?: return null
        val isin = t.groupValues[3]
        val ab = f.substring(t.range.last)
        val sm = Regex("""davon ausgef\.\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab)
            ?: Regex("""Ausgeführt\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab)
            ?: Regex("""Ordervolumen\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab) ?: return null
        val stueck = numberFrom(sm.groupValues[1]) ?: return null
        val km = Regex("""\bKurs\s*:?\s*($NUM)\s*(%|$WAEHR)""").find(ab)
        val prozent = km?.groupValues?.get(2) == "%"
        val kw = Regex("""Kurswert\s*:?\s*(?:($WAEHR)\s+($NUM)|($NUM)\s*($WAEHR))""").find(ab)
        val brutto = kw?.let { numberFrom(it.groupValues[2].ifBlank { it.groupValues[3] }) }
        val bruttoW = kw?.let { it.groupValues[1].ifBlank { it.groupValues[4] } }
        val datum = dateAfter(f, Regex("""Schlusstag\s*:?\s*(\d{2}\.\d{2}\.\d{4})""")) ?: dateAfter(f, Regex("""Handelstag\s*:?\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = ab.substringBefore("Enthalten sind folgende Gebühren").substringBefore("Seite ")
        val sum = itemOf(fen, steuernLesen = false, labels = "Provision|Eigene Spesen|Fremde Spesen")
        return simpleStatement(
            Broker.FLATEX, richtung, isin, sanitized(t.groupValues[2]), stueck,
            if (prozent || km == null) null else numberFrom(km.groupValues[1]), km?.groupValues?.get(2)?.takeIf { it.length == 3 },
            brutto, bruttoW, datum, sum,
            Regex("""Endbetrag\s*:?\s*-?($NUM)\s*EUR""").find(ab)?.let { numberFrom(it.groupValues[1]) }, f,
        )
    }
}
