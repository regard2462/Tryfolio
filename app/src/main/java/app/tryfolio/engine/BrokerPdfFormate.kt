package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Abrechnung
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import java.time.LocalDate

// Feste Layouts der Wertpapierabrechnungen einzelner Broker (nur Kauf und Verkauf, lokal, ohne Netz).
// Jede Funktion liefert null, sobald das Dokument kein Kauf oder Verkauf ist (Dividende, Steuer, Kontoauszug, Depotauszug)
// oder ein Wert nicht sicher gelesen wurde. Falsche Betraege sind schlimmer als nicht erkannt.
// Die Layouts der Broker Flatex, Consorsbank, DAB, onvista, Baader Bank und Smartbroker folgen Beobachtungen aus
// tresor-import (AGPL-3.0, https://github.com/tresorone/tresor-import), die Logik ist neu in Kotlin geschrieben.
internal object BrokerPdfFormate {

    // Zahl in deutscher Schreibweise ohne Vorzeichen
    internal const val NUM = """(?:\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+(?:,\d+)?)"""
    internal const val WAEHR = """(?-i:[A-Z]{3})(?![A-Za-z])"""
    internal val ISIN = Regex("""\b([A-Z]{2}[A-Z0-9]{9}\d)\b""")
    internal val DATUM = Regex("""\b([0-3]?\d)\.([01]?\d)\.((?:19|20)\d{2})\b""")

    // Zwischenergebnis eines Layouts vor der Pruefung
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

    // Text in der Form, in der alle Layouts suchen: Zeilen und eine flache Fassung mit einfachen Leerzeichen
    internal class Doc(text: String) {
        val zeilen: List<String> = text.lines().map { it.trim().replace(Regex("""[ \t ]+"""), " ") }.filter { it.isNotEmpty() }
        val flach: String = zeilen.joinToString(" ")
        val klein: String = flach.lowercase()
    }

    // Englische Dokumente schreiben 1,234.56: Trenner zwischen Ziffern vertauschen, Datumsangaben bleiben.
    private val ZAHLENTEIL = Regex("""\d{1,2}\.\d{1,2}\.\d{2,4}|\d+(?:[.,]\d+)+""")
    private val DATUMSTEIL = Regex("""\d{1,2}\.\d{1,2}\.\d{4}""")
    private val LEERZEICHEN_TAUSENDER = Regex("""(?<![\d,.])(\d{1,3}) (\d{3},\d{2})\b""")

    fun deutscheZahlen(flach0: String): String = englischNachDeutsch(LEERZEICHEN_TAUSENDER.replaceSparsam(flach0) { it.groupValues[1] + it.groupValues[2] })

    // Wie deutscheZahlen, aber ohne die Zusammenfassung "2 103,60" (franzoesische Tausenderzeichen), die bei Tabellenzeilen mit Anzahl
    // und Kurs hintereinander falsch zugriffe
    fun englischNachDeutsch(flach: String): String {
        val englisch = Regex("""\d\.\d{2}\s?(?:EUR|USD|CHF|GBP)\b|\d,\d{3}\.\d""").containsMatchIn(flach) &&
            !Regex("""\d,\d{2}\s?(?:EUR|USD|CHF|GBP)\b""").containsMatchIn(flach)
        if (!englisch) return flach
        return ZAHLENTEIL.replaceSparsam(flach) { m ->
            if (DATUMSTEIL.matches(m.value)) m.value
            else m.value.map { c -> if (c == '.') ',' else if (c == ',') '.' else c }.joinToString("")
        }
    }

    fun zahl(s: String): Double? = BrokerPdfImport.parseZahl(s.trim().trimEnd('-', '+').trimStart('+'))

    fun datum(s: String): LocalDate? {
        val m = DATUM.find(s) ?: return null
        return runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
    }

    // Erster Treffer als Datum hinter einem Muster (Gruppe 1 ist das Datum)
    internal fun datumNach(f: String, muster: Regex): LocalDate? = muster.find(f)?.let { datum(it.groupValues[1]) }

    // Nur Waehrungskuerzel zulassen, die als solche vorkommen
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
        Broker.DAB, Broker.ONVISTA, Broker.SMARTBROKER -> gattung(d, broker) ?: baader(d, broker)
        // S Broker druckt auch im Layout der DKB ("Wertpapier Abrechnung Kauf")
        Broker.SBROKER -> gattung(d, broker) ?: baader(d, broker) ?: dkb(d, broker)
        Broker.BAADER -> baader(d, broker) ?: gattung(d, broker)
        // 1822direkt druckt im Layout der DKB ("Wertpapier Abrechnung Kauf") oder der DAB-Gruppe
        Broker.DIREKT1822 -> baader(d, broker) ?: gattung(d, broker) ?: dkb(d, broker)
        in BrokerPdfFormateWeitere.NEUE -> BrokerPdfFormateWeitere.lies(broker, d)
        else -> null
    }

    // ------------------------------------------------------------------ Mehrere Abrechnungen in einem Text

    // Zeile, mit der ein einzelner Beleg je Broker beginnt. Ab dieser Zeile findet das Layout alles Noetige (Richtung, Papier,
    // Datum, Kurs, Posten). Es sind dieselben Anker, bei denen die Layouts mehrere Belege als nicht eindeutig melden.
    private fun belegStart(broker: Broker): Regex? = when (broker) {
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

    // Zerlegt den Text in die einzelnen Belege (je Beleg die Zeilen von seinem Anfang bis zum Anfang des naechsten).
    // Null, wenn der Text hoechstens einen Beleg enthaelt: dann gilt das Einzel-Layout wie bisher.
    fun teile(broker: Broker, d: Doc): List<String>? {
        if (broker in BrokerPdfFormateWeitere.NEUE) return BrokerPdfFormateWeitere.teile(broker, d)
        val re = belegStart(broker) ?: return null
        val starts = d.zeilen.indices.filter { re.containsMatchIn(d.zeilen[it]) }
        if (starts.size < 2) return null
        val roh = starts.mapIndexed { i, s ->
            d.zeilen.subList(s, if (i + 1 < starts.size) starts[i + 1] else d.zeilen.size).joinToString("\n")
        }
        // Ein Kopf ohne Inhalt des Belegs ist kein eigener Beleg, sondern wiederholt den Titel. Je nach Layout steht der erste Titel
        // vor dem Inhalt (Scalable, Baader: Teil gehoert zum naechsten Beleg) oder die Folgeseite wiederholt den Kopf nach dem
        // Inhalt (alle anderen: Teil gehoert zum vorigen Beleg).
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

    // Titel und Stichworte von Dokumenten, die kein Kauf oder Verkauf sind
    private val KEIN_GESCHAEFT = Regex(
        """dividende|ertragsgutschrift|ertragsthesaurierung|zinsabrechnung|kontoauszug|depotauszug|vorabpauschale|rechnungsabschluss|steuerabrechnung|steuerkorrektur|steuererstattung|steuermitteilung|tilgung|rückzahlung|fälligkeit|kapitalerhöhung|kapitalherabsetzung|umtausch|spin-off|bezugsrecht|aktiensplit|aktienteilung|verschmelzung|übertrag|einlieferung|auslieferung|ex-ante|kosteninformation|jahressteuerbescheinigung|finanzreport|verwahrentgelt|erträgnisaufstellung|verlustverrechnung|zinsen|ausbuchung|einbuchung""",
        RegexOption.IGNORE_CASE,
    )

    // Wahr, wenn der Text ein Nicht-Geschaeft meldet. Betrachtet nur den Kopf (erste Zeilen), weil Fusstexte der Abrechnungen
    // solche Woerter enthalten koennen.
    fun istKeinGeschaeft(d: Doc): Boolean = KEIN_GESCHAEFT.containsMatchIn(d.zeilen.take(25).joinToString(" "))

    // ------------------------------------------------------------------ Posten (Gebuehren und Steuern)

    private const val GEBUEHR_LABEL =
        """Fremdkostenzuschlag|Abwicklungskostenpauschale|External cost surcharge|Order fees|Abwicklungspauschale|Fremde Spesen|Eigene Spesen|Fremdspesen|Auslandsspesen|Gebühr Kundenweisung|Orderprovision|Provision|Ordergebühren?|Orderentgelt|Transaktionsentgelt|Handelsentgelt|Handelsplatzgebühr|Börsenplatzabhäng\. Entgelt|Börsenplatzentgelt|Börsenplatzgebühr|Börsengebühr|Maklercourtage|Maklergebühr|Courtage|Variables? Transaktionsentgelte?|Abwicklungskosten|Abwickl\.entgelt Clearstream|Grundgebühr|Ausgabegebühr|Handelsplatzentgelt|Mindermengenzuschlag(?: Finanzen\.net)?|Variable Börsenspesen|Fixe Börsenspesen|Abwicklungsgebühr|Abwicklungsentgelt|Übertragungs-/Liefergebühr|Liefergebühr|Clearstream Gebühr|Handelsgebühr|Tradinggebühr|Regulierung|Schlussnoten|Sonstige Spesen|Sonstige Kosten|Entgelt|Gebühren?"""

    private const val STEUER_LABEL =
        """Financial transaction taxes?|Kapitalertragsteuer|Kapitalertragssteuer|Zinssteuer|Capital gains tax|Solidarity surcharge|Solidaritätszuschlag|Kirchensteuer|Finanztransaktionssteuer|Quellensteuer|Einbehaltene Steuer|Einbehaltene Kapitalertragsteuer|Stempelsteuer|Börsenumsatzsteuer|Transaktionssteuer"""

    // Betrag hinter einem Etikett: erster Betrag nach dem Etikett (Waehrung davor oder dahinter), Vorzeichen davor oder dahinter
    private val POSTEN_BETRAG = """\s*:?\s*(?:$NUM\s*%\s*(?:(?:vom Kurswert|auf\s*(?:$WAEHR\s*)?$NUM\s*(?:$WAEHR)?)\s*)?)?(?:($WAEHR)\s*)?([-+]?)\s*($NUM)(-?)\s*($WAEHR)?"""

    class Summen(val gebuehr: Double, val fremd: Map<String, Double>, val steuer: Double)

    // Summiert Gebuehren und Steuern aus dem Textfenster. Jedes Etikett zaehlt einmal (Gesamt-Zeilen ersetzen Einzelzeilen).
    // Steuer: gezahlt positiv, erstattet negativ. Vorzeichen "-" gilt als Abzug.
    fun posten(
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
            val v = zahl(m.groupValues[4]) ?: continue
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
                val v = zahl(m.groupValues[4]) ?: continue
                val cur = (m.groupValues[2].ifBlank { m.groupValues[6] }).uppercase()
                if (cur.isNotBlank() && cur != "EUR") continue
                // Vorzeichen: "-" davor oder dahinter heisst abgezogen, also gezahlt
                val abgezogen = m.groupValues[3] == "-" || m.groupValues[5] == "-" || (abzugOhneVorzeichen && m.groupValues[3] != "+") || (plusIstZahlung && m.groupValues[3] == "+")
                steuer +=if (abgezogen) v else -v
            }
        }
        return Summen(geb, fremd, steuer)
    }

    // ------------------------------------------------------------------ Abschluss

    // Prueft ein Zwischenergebnis und baut die Abrechnung. Kurs und Betrag in verschiedenen Waehrungen: der Betrag gilt.
    internal fun fertig(broker: Broker, r: Roh): Abrechnung? {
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

    // Erste ISIN im Fenster
    internal fun isinIn(s: String): String? = ISIN.find(s)?.groupValues?.get(1)

    internal fun sauber(s: String): String = s.replace(Regex("""\s+"""), " ").trim(' ', '-', ':', '|')

    // ------------------------------------------------------------------ Trade Republic

    fun tradeRepublic(d: Doc): Abrechnung? {
        val f = deutscheZahlen(d.flach)
        if (!Regex("""WERTPAPIERABRECHNUNG|SECURITIES SETTLEMENT""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
        // Richtung und Zeitpunkt: "Market-Order Kauf am 13.05.2019, um 12:14 Uhr" oder "Sparplanausführung am 02.10.2024"
        val rm = Regex("""\b(Kauf|Verkauf|Buy|Sell)\s+(?:am|on)\s+(\d{2}\.\d{2}\.\d{4})""", RegexOption.IGNORE_CASE).find(f)
        val richtung: Richtung
        val datum: LocalDate
        if (rm != null) {
            richtung = if (rm.groupValues[1].lowercase() in listOf("kauf", "buy")) Richtung.KAUF else Richtung.VERKAUF
            datum = datum(rm.groupValues[2]) ?: return null
        } else {
            val sm = Regex("""(?:Sparplanausf(?:ü|ue)hrung|[\p{L}-]*Ausf(?:ü|ue)hrung(?: (?:von|der) [\p{L} ]{3,30}?)?)\s+am\s+(\d{2}\.\d{2}\.\d{4})|(?:Savings plan execution|Execution of [\p{L} ]{3,30}?)\s+on\s+(\d{2}\.\d{2}\.\d{4})""", RegexOption.IGNORE_CASE).find(f) ?: return null
            richtung = Richtung.KAUF
            datum = datum(sm.groupValues[1].ifBlank { sm.groupValues[2] }) ?: return null
        }
        // Position: "<Name> 1 Stk. 24,045 EUR 24,05 EUR" oder Anleihe "1.253,51 USD 92,41 % 996,70 EUR"
        val kopfRe = Regex("""POSITION\s+(?:ANZAHL|NOMINALE|QUANTITY|NOMINAL)\s+(?:[A-ZÄÖÜ]+\s+){1,2}?(?:BETRAG|AMOUNT)\b""", RegexOption.IGNORE_CASE)
        if (mehrfach(f, kopfRe) || Regex("""\bKorrektur des Belegs|\bStorno""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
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
            stueck = zahl(stk.groupValues[1]) ?: return null
            kurs = zahl(stk.groupValues[2])
            kursW = stk.groupValues[3]
            brutto = zahl(stk.groupValues[4]) ?: return null
            bruttoW = stk.groupValues[5]
            name = sauber(pos.substring(0, stk.range.first))
        } else {
            val bond = Regex("""($NUM)\s*($WAEHR)\s*($NUM)\s*%\s*($NUM)\s*($WAEHR)""").find(pos) ?: return null
            stueck = zahl(bond.groupValues[1]) ?: return null
            kurs = null
            kursW = null
            brutto = zahl(bond.groupValues[4]) ?: return null
            bruttoW = bond.groupValues[5]
            name = sauber(pos.substring(0, bond.range.first))
        }
        val isin = isinIn(pos) ?: Regex("""ISIN:?\s*([A-Z0-9]{12})""").find(f)?.groupValues?.get(1) ?: return null
        // Abrechnung bis Buchung: Gebuehren und Steuern
        val ab = Regex("""\bABRECHNUNG\b|\bBILLING\b""").find(rest)
        val fenster = if (ab != null) {
            val s = rest.substring(ab.range.last + 1)
            val e = Regex("""\bBUCHUNG\b|\bBOOKING\b""").find(s)?.range?.first ?: s.length
            s.substring(0, e)
        } else ""
        val sum = posten(fenster)
        return fertig(
            Broker.TRADE_REPUBLIC,
            Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum.gebuehr, sum.fremd, sum.steuer),
        )
    }

    // ------------------------------------------------------------------ Scalable Capital

    fun scalable(d: Doc): Abrechnung? {
        val f = deutscheZahlen(d.flach)
        if (!Regex("""Wertpapierabrechnung|Contract note""", RegexOption.IGNORE_CASE).containsMatchIn(f)) return null
        val zeileRe = Regex("""\b(Kauf|Verkauf|Sparplan(?:ausführung)?|Buy|Sell|Savings plan)\s+(.+?)\s+($NUM)\s*(?:Stk\.|pcs?\.?)\s*($NUM)\s*($WAEHR)\s*($NUM)\s*($WAEHR)""")
        if (mehrfach(f, zeileRe) || storno(d)) return null
        val zeile = zeileRe.find(f) ?: return null
        val richtung = if (zeile.groupValues[1] in listOf("Verkauf", "Sell")) Richtung.VERKAUF else Richtung.KAUF
        val isin = isinIn(f.substring(zeile.range.last)) ?: return null
        val datum = datumNach(f, Regex("""(?:Ausführung|Execution)\s+(\d{2}\.\d{2}\.\d{4})""")) ?: datumNach(f, Regex("""(?:Datum|Date)\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = f.substring(zeile.range.last, minOf(f.length, zeile.range.last + 700)).substringBefore("Der Betrag wird").substringBefore("The amount will be")
        var sum = posten(fen, abzugOhneVorzeichen = true, plusIstZahlung = true)
        if (sum.gebuehr == 0.0) {
            // Layout mit Betrag vor dem Etikett: "+0,99 Ordergebühren EUR"
            val v = Regex("""\+?($NUM)\s+(?:Ordergebühren?|Order fees)\s+EUR""").find(fen)?.let { zahl(it.groupValues[1]) }
            if (v != null) sum = Summen(v, sum.fremd, sum.steuer)
        }
        val endb = Regex("""(?:Total|Belastung|Gutschrift|Debit|Credit)\s+($NUM)\s*EUR""").find(fen)?.let { zahl(it.groupValues[1]) }
        return einfach(
            Broker.SCALABLE, richtung, isin, sauber(zeile.groupValues[2]), zahl(zeile.groupValues[3]) ?: return null,
            zahl(zeile.groupValues[4]), zeile.groupValues[5], zahl(zeile.groupValues[6]), zeile.groupValues[7],
            datum, sum, endb, f,
        )
    }

    // ------------------------------------------------------------------ gemeinsame Hilfen fuer die weiteren Layouts

    internal fun dir(wort: String): Richtung? = when (wort.lowercase()) {
        "kauf", "buy", "bezug", "ausgabe", "gekauft", "kauf aus sparplan" -> Richtung.KAUF
        "verkauf", "sell", "verk.", "rücknahme", "verkauft" -> Richtung.VERKAUF
        else -> null
    }

    // Text ab dem ersten Treffer von von bis zum Treffer von bis (oder Ende)
    internal fun fenster(f: String, von: Regex, bis: Regex?): String {
        val a = von.find(f) ?: return ""
        val s = f.substring(a.range.last + 1)
        val e = bis?.find(s)?.range?.first ?: s.length
        return s.substring(0, e)
    }

    // Mehr als ein Beleg im Text (mehrere Papiere in einer Datei): nicht eindeutig, also nicht lesen
    internal fun mehrfach(f: String, re: Regex): Boolean = re.findAllSparsam(f).count() > 1

    internal fun storno(d: Doc): Boolean = Regex("""\bStorno\b""", RegexOption.IGNORE_CASE).containsMatchIn(d.zeilen.take(20).joinToString(" "))

    // Beim Kauf enthaelt der Kurswert manchmal die Gebuehr schon (Sparplaene): Betrag zu Lasten gleich Kurswert trotz Gebuehr.
    // Dann ist der Kurswert abzueglich Gebuehr der Wert der Papiere, sonst wuerde die Gebuehr doppelt abgezogen.
    private fun gebuehrEnthalten(richtung: Richtung, brutto: Double?, bruttoW: String?, sum: Summen, endbetrag: Double?): Double? {
        if (richtung != Richtung.KAUF || brutto == null || endbetrag == null || bruttoW != "EUR") return null
        if (sum.gebuehr <= 0.0 || sum.fremd.isNotEmpty()) return null
        val ohne = kotlin.math.abs(endbetrag - brutto) <= 0.02
        val mit = kotlin.math.abs(endbetrag - (brutto + sum.gebuehr + sum.steuer)) <= 0.02
        return if (ohne && !mit) brutto - sum.gebuehr else null
    }

    internal val ZINS = Regex("""St(?:ü|ue)ckzins|Zinsbetrag|Zinsen für|Marchzins|accrued""", RegexOption.IGNORE_CASE)

    // Abgleich mit dem Endbetrag in Euro: Kurswert -/+ Nebenkosten = Endbetrag. Fehlen im Text erkannte Posten
    // (jeder Broker nennt sie anders), gilt der Unterschied als Gebuehr. Steuern bleiben nur, wenn sie hineinpassen.
    private fun abgleich(richtung: Richtung, brutto: Double?, bruttoW: String?, sum: Summen, endbetrag: Double?, flach: String): Summen {
        if (endbetrag == null || brutto == null || bruttoW != "EUR" || sum.fremd.isNotEmpty()) return sum
        if (ZINS.containsMatchIn(flach)) return sum
        val neben = if (richtung == Richtung.KAUF) endbetrag - brutto else brutto - endbetrag
        if (neben < -0.005) return sum
        val rest = neben - (sum.gebuehr + sum.steuer)
        if (kotlin.math.abs(rest) <= 0.02) return sum
        // Fehlt etwas im Text: beim Kauf ist es Gebuehr, beim Verkauf meist Steuer
        if (rest > 0.0) {
            return if (richtung == Richtung.KAUF) Summen(sum.gebuehr + rest, sum.fremd, sum.steuer)
            else Summen(sum.gebuehr, sum.fremd, sum.steuer + rest)
        }
        // Zu viel gelesen: zuerst die Steuer kuerzen, dann die Gebuehr
        return when {
            sum.steuer + rest >= -0.005 -> Summen(sum.gebuehr, sum.fremd, maxOf(0.0, sum.steuer + rest))
            sum.gebuehr + rest >= -0.005 -> Summen(maxOf(0.0, sum.gebuehr + rest), sum.fremd, sum.steuer)
            else -> sum
        }
    }

    internal fun einfach(
        broker: Broker, richtung: Richtung, isin: String, name: String, stueck: Double,
        kurs: Double?, kursW: String?, brutto: Double?, bruttoW: String?, datum: LocalDate, sum0: Summen,
        endbetrag: Double? = null, flach: String = "",
    ): Abrechnung? {
        val sum = abgleich(richtung, brutto, bruttoW, sum0, endbetrag, flach)
        return fertig(broker, Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum.gebuehr, sum.fremd, sum.steuer))
    }

    // ------------------------------------------------------------------ ING

    fun ing(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""Wertpapierabrechnung\s+(?:Kauf|Verkauf|Bezug|Verk\.)"""))) return null
        val titel = Regex("""Wertpapierabrechnung\s+(Kauf|Verkauf|Bezug|Verk\.)""").find(f) ?: return null
        val richtung = dir(titel.groupValues[1]) ?: return null
        val isin = Regex("""ISIN\s*\(WKN\)\s*([A-Z]{2}[A-Z0-9]{9}\d)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung\s+(.+?)\s+(?:Nominale|Kurs)\b""").find(f)?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        val nom = Regex("""Nominale\s+(?:(?:Stück|$WAEHR)\s+($NUM)|($NUM)\s+Stück)""").find(f) ?: return null
        val stueck = zahl(nom.groupValues[1].ifBlank { nom.groupValues[2] }) ?: return null
        val km = Regex("""\bKurs(?:\s*\([^)]*\))?\s+(?:($WAEHR)\s+)?($NUM)(?:\s*(%|$WAEHR))?""").find(f) ?: return null
        var kurs = zahl(km.groupValues[2])
        val kursW = km.groupValues[1].ifBlank { km.groupValues[3].takeIf { it.length == 3 } ?: "EUR" }
        val prozent = km.groupValues[3] == "%"
        val kw = Regex("""Kurswert\s+($WAEHR)\s+($NUM)""").find(f)
        var brutto = kw?.let { zahl(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        // Rabatt (Ausgabeaufschlag-Nachlass bei Sparplaenen) mindert den Kurswert
        val rabatt = Regex("""Rabatt\s+($WAEHR)\s*-\s*($NUM)""").find(f)?.let { zahl(it.groupValues[2]) }
        if (rabatt != null && brutto != null) {
            brutto -= rabatt
            kurs = null
        }
        if (prozent) kurs = null
        val datum = datumNach(f, Regex("""(?:Ausführungstag|Schlusstag)(?:\s*/\s*-zeit)?\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = fenster(f, Regex("""Kurswert\s+$WAEHR\s+$NUM"""), Regex("""Endbetrag|Abrechnungs-IBAN"""))
        val endb = Regex("""Endbetrag zu Ihren (?:Gunsten|Lasten)\s+$WAEHR\s+($NUM)""").find(f)?.let { zahl(it.groupValues[1]) }
        val sum = posten(fen, abzugOhneVorzeichen = true)
        return einfach(Broker.ING, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ DKB

    // Postbank druckt dieselbe Abrechnung wie die DKB (Titel "Wertpapier Abrechnung Kauf"), daher dasselbe Layout.
    fun dkb(d: Doc, broker: Broker = Broker.DKB): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""Wertpapier\s*Abrechnung\s+(?:Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)"""))) return null
        val titel = Regex("""Wertpapier\s*Abrechnung\s+(Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)""").find(f) ?: return null
        val richtung = when (titel.groupValues[1].substringBefore(' ')) {
            "Kauf", "Ausgabe" -> Richtung.KAUF
            else -> Richtung.VERKAUF
        }
        // Zeile: "Stück 20 AMC ENTERTAINMENT ... US00165C1045 (A1W90H)" oder Anleihe "EUR 2.000,00 8,75 % NAME DE000A1HLTD2 (A1HLTD)"
        val kopf = Regex("""Nominale\s+Wertpapierbezeichnung\s+ISIN\s*\(WKN\)""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val z = Regex("""^\s*(Stück|STK|[A-Z]{3})\s+($NUM)\s+(.+?)\s+([A-Z]{2}[A-Z0-9]{9}\d)\s*\(""").find(rest) ?: return null
        val stueck = zahl(z.groupValues[2]) ?: return null
        val isin = z.groupValues[4]
        val name = sauber(z.groupValues[3].replace(Regex("""^\d+(?:,\d+)?\s*%\s*"""), ""))
        val km = Regex("""Ausführungskurs\s+($NUM)\s*(%|$WAEHR)""").find(f) ?: return null
        val prozent = km.groupValues[2] == "%"
        val kursW = if (prozent) null else km.groupValues[2]
        val kw = Regex("""Kurswert\s+($NUM)-?\s*($WAEHR)""").find(f)
        val brutto = kw?.let { zahl(it.groupValues[1]) }
        val bruttoW = kw?.groupValues?.get(2)
        val datum = datumNach(f, Regex("""Schlusstag(?:/-Zeit)?\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = fenster(f, Regex("""Kurswert\s+$NUM-?\s*$WAEHR"""), Regex("""Ausmachender Betrag"""))
        val endb = Regex("""Ausmachender Betrag\s+(?:($NUM)-?\s*$WAEHR|$WAEHR\s+($NUM)-?)""").find(f)?.let { zahl(it.groupValues[1].ifBlank { it.groupValues[2] }) }
        val sum = posten(fen)
        return einfach(broker, richtung, isin, name, stueck, if (prozent) null else zahl(km.groupValues[1]), kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Comdirect

    fun comdirect(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""Wertpapier-Bezeichnung\s+WPKNR/ISIN"""))) return null
        val t = Regex("""ABRECHNUNG VOM\s+\d{2}\.\d{2}\.\d{4}.{0,40}?Wertpapier(kauf|verkauf)""", RegexOption.IGNORE_CASE).find(f) ?: return null
        val richtung = if (t.groupValues[1].lowercase() == "kauf") Richtung.KAUF else Richtung.VERKAUF
        val datum = datumNach(f, Regex("""Geschäftstag\s*:\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val kopf = Regex("""Wertpapier-Bezeichnung\s+WPKNR/ISIN""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val isin = isinIn(rest) ?: return null
        val name = sauber(rest.substring(0, rest.indexOf(isin)).replace(Regex("""\s[A-Z0-9]{6}\s"""), " "))
        // Teilausfuehrungen: Zeilen "St. 96 EUR 124,345 EUR 11.937,12", dazu oft "Summe St. 120 EUR 124,345 EUR 14.921,40"
        val fuellung = Regex("""St\.\s+($NUM)\s+($WAEHR)\s+($NUM)\s+($WAEHR)\s+($NUM)""")
        val summeZ = Regex("""Summe\s+St\.\s+($NUM)\s+($WAEHR)\s+($NUM)\s+($WAEHR)\s+($NUM)""").find(rest)
        val fills = fuellung.findAllSparsam(rest).filter { !it.value.startsWith("Summe") }.toList()
        val stueck: Double
        var kurs: Double? = null
        var kursW: String? = null
        var brutto: Double? = null
        var bruttoW: String? = null
        if (summeZ != null) {
            stueck = zahl(summeZ.groupValues[1]) ?: return null
            kurs = zahl(summeZ.groupValues[3])
            kursW = summeZ.groupValues[2]
            brutto = zahl(summeZ.groupValues[5])
            bruttoW = summeZ.groupValues[4]
        } else if (fills.isNotEmpty()) {
            if (fills.map { it.groupValues[4] }.toSet().size != 1) return null
            stueck = fills.sumOf { zahl(it.groupValues[1]) ?: return null }
            brutto = fills.sumOf { zahl(it.groupValues[5]) ?: return null }
            bruttoW = fills.first().groupValues[4]
        } else {
            val q = Regex("""St\.\s+($NUM)\s+($WAEHR)\s+($NUM)""").find(rest)
            val nom = Regex("""Nennwert\s+.*?($WAEHR)\s+($NUM)\s+.*?Zum\s+\S+\s+von\s+($NUM)\s*%""").find(rest)
            if (q != null) {
                stueck = zahl(q.groupValues[1]) ?: return null
                kurs = zahl(q.groupValues[3])
                kursW = q.groupValues[2]
            } else if (nom != null) {
                stueck = zahl(nom.groupValues[2]) ?: return null
            } else return null
            val kw = Regex("""(?<![\p{L}])(?:Gesamt)?kurswert\s*:\s*($WAEHR)\s*($NUM)""", RegexOption.IGNORE_CASE).findAllSparsam(rest).toList()
                .let { l -> l.firstOrNull { it.value.startsWith("Gesamt", ignoreCase = true) } ?: l.firstOrNull() }
            brutto = kw?.let { zahl(it.groupValues[2]) }
            bruttoW = kw?.groupValues?.get(1)
        }
        val fen = fenster(rest, Regex("""(?:Eigene Entgelte|(?<![\p{L}])(?:Gesamt)?kurswert\s*:\s*$WAEHR\s*$NUM)""", RegexOption.IGNORE_CASE), Regex("""Verrechnung über Konto|Verwahrungs-Art|Ermittlung der Steuerbasis|IBAN\s+Valuta"""))
        var sum = posten(fen, steuernLesen = false)
        // "Summe Entgelte" ersetzt die Einzelposten
        Regex("""Summe Entgelte\s*:\s*($WAEHR)\s*($NUM)""").find(fen)?.let { m ->
            if (m.groupValues[1] == "EUR") sum = Summen(zahl(m.groupValues[2]) ?: sum.gebuehr, emptyMap(), sum.steuer)
        }
        val endb = Regex("""EUR\s+\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(rest)?.let { zahl(it.groupValues[1]) }
        return einfach(Broker.COMDIRECT, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Consorsbank

    fun consors(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""(?:WERTPAPIERABRECHNUNG|ORDERABRECHNUNG)\s+(?:KAUF|VERKAUF)\s+AM"""))) return null
        val t = Regex("""(?:WERTPAPIERABRECHNUNG|ORDERABRECHNUNG)\s+(KAUF|VERKAUF)\s+AM\s+(\d{2}\.\d{2}\.\d{4})""").find(f) ?: return null
        val richtung = dir(t.groupValues[1]) ?: return null
        val datum = datum(t.groupValues[2]) ?: return null
        val kopf = Regex("""(?:Wertpapier|Bezeichnung)\s+WKN\s+ISIN""").find(f) ?: return null
        val rest = f.substring(kopf.range.last + 1)
        val z = Regex("""^\s*(.+?)\s+([A-Z0-9]{6})\s+([A-Z]{2}[A-Z0-9]{9}\d)\s+Einheit\s+Umsatz(?:\s+[\p{L}]+)*?\s+(ST|$WAEHR)\s+($NUM)""").find(rest) ?: return null
        val isin = z.groupValues[3]
        val stueck = zahl(z.groupValues[5]) ?: return null
        val km = Regex("""(?:\bKurs|Preis pro Anteil)\s+($NUM)\s*(%|$WAEHR)?""").find(rest)
        val prozent = km?.groupValues?.get(2) == "%"
        val kursW = km?.groupValues?.get(2)?.takeIf { it.length == 3 }
        val kw = Regex("""(?:Kurswert|Nettoinventarwert)\s+(?:($WAEHR)\s+($NUM)|($NUM)\s+($WAEHR))""").find(rest)
        val brutto = kw?.let { zahl(it.groupValues[2].ifBlank { it.groupValues[3] }) }
        val bruttoW = kw?.let { it.groupValues[1].ifBlank { it.groupValues[4] } }
        val kurs = if (prozent || km == null) null else zahl(km.groupValues[1])
        val fen = fenster(rest, Regex("""(?:Kurswert|Nettoinventarwert)\s+(?:$WAEHR\s+$NUM|$NUM\s+$WAEHR)"""), Regex("""Wert\s+\d{2}\.\d{2}\.\d{4}|zulasten Konto|zugunsten Konto"""))
        val sum = posten(fen, steuernLesen = false)
        val endb = (Regex("""Wert\s+\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(rest) ?: Regex("""(?:zulasten|zugunsten) Konto-Nr\.\s+\S+(?:\s+\d+)?\s+($NUM)\s*EUR""", RegexOption.IGNORE_CASE).find(rest))
            ?.let { zahl(it.groupValues[1]) }
        return einfach(Broker.CONSORS, richtung, isin, sauber(z.groupValues[1]), stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ DAB, onvista, Smartbroker (Layout "Gattungsbezeichnung")

    fun gattung(d: Doc, broker: Broker): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""Wir haben für Sie (?:gekauft|verkauft)"""))) return null
        val wm = Regex("""Wir haben für Sie (gekauft|verkauft)""").find(f)
        val richtung = (if (wm != null) dir(wm.groupValues[1]) else dir(Regex("""Wertpapierabrechnung\s*:?\s+(Kauf|Verkauf)""", RegexOption.IGNORE_CASE).find(f)?.groupValues?.get(1) ?: return null)) ?: return null
        // PP-Form: "Gattungsbezeichnung ISIN <Name> <ISIN>"; tresor-Form: "Gattungsbezeichnung <Name> ISIN <ISIN>"
        val g2 = Regex("""Gattungsbezeichnung\s+((?:(?!ISIN).)+?)\s+ISIN\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)
        val g1 = Regex("""Gattungsbezeichnung\s+(?:[\p{L}.\- ]*?)ISIN\s+(.+?)\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)
        val g = g2 ?: g1 ?: return null
        val isin = g.groupValues[2]
        val name = sauber(g.groupValues[1])
        val ab = f.substring(g.range.last)
        val qs = Regex("""Nominal\s+(?:Kurs\s+)?(STK|[A-Z]{3})\s+($NUM)\s+(?:Kurs\s+)?(?:($WAEHR)\s+)?($NUM)\s*(%)?""").find(ab) ?: return null
        val stueck = zahl(qs.groupValues[2]) ?: return null
        val prozent = qs.groupValues[5] == "%"
        val kursW = qs.groupValues[3].ifBlank { if (qs.groupValues[1] == "STK") null else qs.groupValues[1] }
        val kurs = if (prozent) null else zahl(qs.groupValues[4])
        val kw = Regex("""Kurswert\s+($WAEHR)\s+($NUM)""").find(ab)
        val brutto = kw?.let { zahl(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        val datum = datumNach(ab, Regex("""Handelstag\s+(\d{2}\.\d{2}\.\d{4})""")) ?: datumNach(ab, Regex("""Schlusstag\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = fenster(ab, Regex("""Kurswert\s+$WAEHR\s+$NUM-?"""), Regex("""Wert\s+Konto-Nr\.|Betrag zu Ihren"""))
        val sum = posten(fen, steuernLesen = false)
        val endb = Regex("""Betrag zu Ihren (?:Lasten|Gunsten)\s+\d{2}\.\d{2}\.\d{4}\s+\d+\s+(?:\S+\s+$NUM\s+)?$WAEHR\s+($NUM)""").find(ab)?.let { zahl(it.groupValues[1]) }
        val netto = gebuehrEnthalten(richtung, brutto, bruttoW, sum, endb)
        return if (netto != null) einfach(broker, richtung, isin, name, stueck, null, null, netto, bruttoW, datum, sum, endb, f)
        else einfach(broker, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Baader Bank (auch Scalable Capital Vermoegensverwaltung alt)

    fun baader(d: Doc, broker: Broker): Abrechnung? {
        val f = d.flach
        if (storno(d) || mehrfach(f, Regex("""Nominale\s+ISIN:"""))) return null
        val t = Regex("""Wertpapierabrechnung\s*:\s*(Kauf|Verkauf)""").find(f) ?: return null
        val richtung = dir(t.groupValues[1]) ?: return null
        val z = Regex("""Nominale\s+ISIN:\s*([A-Z]{2}[A-Z0-9]{9}\d)\s+WKN:\s*\S+\s+Kurs\s+(STK|$WAEHR)\s+($NUM)\s+(.+?)\s+($WAEHR)\s+($NUM)""").find(f)
        val b = Regex("""Nominale\s+ISIN:\s*([A-Z]{2}[A-Z0-9]{9}\d)\s+WKN:\s*\S+\s+Kurs\s+($WAEHR)\s+($NUM)\s+$NUM\s*%\s+$NUM\s*%""").find(f)
        val isin: String
        val stueck: Double
        var kurs: Double? = null
        var kursW: String? = null
        val name: String
        if (z != null) {
            isin = z.groupValues[1]
            stueck = zahl(z.groupValues[3]) ?: return null
            kurs = zahl(z.groupValues[6])
            kursW = z.groupValues[5]
            name = sauber(z.groupValues[4])
        } else if (b != null) {
            isin = b.groupValues[1]
            stueck = zahl(b.groupValues[3]) ?: return null
            name = isin
        } else return null
        val kw = Regex("""Kurswert\s+(?:Umrechnungskurs\s+\S+:\s*$NUM\s+)?($WAEHR)\s+($NUM)""").find(f)
        val brutto = kw?.let { zahl(it.groupValues[2]) }
        val bruttoW = kw?.groupValues?.get(1)
        val datum = datumNach(f, Regex("""Handelsdatum\s+Handelsuhrzeit\s+(\d{2}\.\d{2}\.\d{4})""")) ?: datumNach(f, Regex("""Auftragsdatum:\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = fenster(f, Regex("""Kurswert\s+(?:Umrechnungskurs\s+\S+:\s*$NUM\s+)?$WAEHR\s+$NUM"""), Regex("""Zu Lasten Konto|Zu Gunsten Konto|Die Wertpapiere"""))
        val sum = posten(fen, steuernLesen = false)
        val endb = Regex("""Zu (?:Lasten|Gunsten) Konto\s+\S+\s+Valuta:\s*\d{2}\.\d{2}\.\d{4}\s+EUR\s+($NUM)""").find(f)?.let { zahl(it.groupValues[1]) }
        return einfach(broker, richtung, isin, name, stueck, kurs, kursW, brutto, bruttoW, datum, sum, endb, f)
    }

    // ------------------------------------------------------------------ Deutsche Bank (Privat- und Geschaeftskunden, maxblue)

    // Layout "Abrechnung: Kauf von Wertpapieren": Kopf mit WKN, Nominal in Stueck, Kurs in Euro, darunter Posten bis Belastung/Gutschrift.
    // Gelesen wird nur in Euro mit Stueck. Die Posten (Provision, Boersenkosten, Steuern) kommen aus den Zeilen zwischen Kurswert und
    // Belastung/Gutschrift, und Kurswert, Posten und Betrag der Buchung muessen aufgehen, sonst gilt der Beleg als nicht gelesen.
    fun deutscheBank(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        val t = Regex("""Abrechnung:\s*(Kauf|Verkauf) von Wertpapieren""").find(f) ?: return null
        val richtung = dir(t.groupValues[1]) ?: return null
        val isin = Regex("""\bISIN\s+([A-Z]{2}[A-Z0-9]{9}\d)\b""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung Seite\s+\d+\s+\d+\s+\d+\s+(.+?)\s+WKN\s""").find(f)?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        val stueck = Regex("""Nominal\s+ST\s+($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kurs = Regex("""\bKurs\s+EUR\s+($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val datum = datumNach(f, Regex("""Schlusstag/-zeit\s+\S+\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val kwIdx = d.zeilen.indexOfFirst { it.startsWith("Kurswert EUR ") }
        if (kwIdx < 0) return null
        val brutto = Regex("""^Kurswert EUR ($NUM)$""").find(d.zeilen[kwIdx])?.let { zahl(it.groupValues[1]) } ?: return null
        val endIdx = (kwIdx + 1 until d.zeilen.size).firstOrNull { d.zeilen[it] == "Belastung" || d.zeilen[it] == "Gutschrift" } ?: return null
        val endbetrag = Regex("""mit Wertstellung(?: \d{2}\.\d{2}\.\d{4})? EUR ($NUM)(?: \d{2}\.\d{2}\.\d{4})?$""").find(d.zeilen.getOrElse(endIdx + 1) { "" })?.let { zahl(it.groupValues[1]) } ?: return null
        var gebuehr = 0.0
        var steuer = 0.0
        val posten = Regex("""^(.+?) EUR (-?$NUM)$""")
        for (z in d.zeilen.subList(kwIdx + 1, endIdx)) {
            val m = posten.find(z) ?: return null
            val v = zahl(m.groupValues[2].removePrefix("-"))?.let { kotlin.math.abs(it) } ?: return null
            val neg = m.groupValues[2].startsWith("-")
            if (Regex("""steuer|Solidarit""", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[1])) steuer += if (neg) v else -v else gebuehr += v
        }
        val erwartet = if (richtung == Richtung.KAUF) brutto + gebuehr + steuer else brutto - gebuehr - steuer
        if (kotlin.math.abs(erwartet - endbetrag) > 0.02) return null
        return fertig(Broker.DEUTSCHE_BANK, Roh(richtung, isin, name, stueck, kurs, "EUR", brutto, "EUR", datum, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Flatex

    fun flatex(d: Doc): Abrechnung? {
        val f = d.flach
        val bloecke = Regex("""Nr\.\s*\d+(?:/\d+)?\s+(?:Kauf|Verkauf)\s""").findAllSparsam(f).toList()
        if (bloecke.size != 1 || storno(d)) return null
        val t = Regex("""Nr\.\s*\d+(?:/\d+)?\s+(Kauf|Verkauf)\s+(.+?)\s+\(([A-Z]{2}[A-Z0-9]{9}\d)(?:/[A-Z0-9]+)?\)""").find(f) ?: return null
        val richtung = dir(t.groupValues[1]) ?: return null
        val isin = t.groupValues[3]
        val ab = f.substring(t.range.last)
        val sm = Regex("""davon ausgef\.\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab)
            ?: Regex("""Ausgeführt\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab)
            ?: Regex("""Ordervolumen\s*:?\s*($NUM)\s*(?:St\.|$WAEHR)""").find(ab) ?: return null
        val stueck = zahl(sm.groupValues[1]) ?: return null
        val km = Regex("""\bKurs\s*:?\s*($NUM)\s*(%|$WAEHR)""").find(ab)
        val prozent = km?.groupValues?.get(2) == "%"
        val kw = Regex("""Kurswert\s*:?\s*(?:($WAEHR)\s+($NUM)|($NUM)\s*($WAEHR))""").find(ab)
        val brutto = kw?.let { zahl(it.groupValues[2].ifBlank { it.groupValues[3] }) }
        val bruttoW = kw?.let { it.groupValues[1].ifBlank { it.groupValues[4] } }
        val datum = datumNach(f, Regex("""Schlusstag\s*:?\s*(\d{2}\.\d{2}\.\d{4})""")) ?: datumNach(f, Regex("""Handelstag\s*:?\s*(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val fen = ab.substringBefore("Enthalten sind folgende Gebühren").substringBefore("Seite ")
        val sum = posten(fen, steuernLesen = false, labels = "Provision|Eigene Spesen|Fremde Spesen")
        return einfach(
            Broker.FLATEX, richtung, isin, sauber(t.groupValues[2]), stueck,
            if (prozent || km == null) null else zahl(km.groupValues[1]), km?.groupValues?.get(2)?.takeIf { it.length == 3 },
            brutto, bruttoW, datum, sum,
            Regex("""Endbetrag\s*:?\s*-?($NUM)\s*EUR""").find(ab)?.let { zahl(it.groupValues[1]) }, f,
        )
    }
}
