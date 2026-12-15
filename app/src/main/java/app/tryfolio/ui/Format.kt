package app.tryfolio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Eingabegeld
import app.tryfolio.engine.Waehrungsfolge
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// Zahlen und Daten in der Schreibweise der gewaehlten Sprache: Deutsch "1.234,56 €", "12,34 %",
// "22.09.2026"; Englisch "€1,234.56", "12.34%", "22 Sep 2026".
// Anzeigewaehrung: money, price, signedMoney und compactMoney zeigen die Betraege in der gewaehlten Waehrung
// (basis, Vorgabe Euro); ein Tipp schaltet weiter auf US-Dollar und Euro (stufen), umgerechnet mit dem aktuellen
// Kurs. Intern fuehrt die App das Geld in Euro. euro, priceEuro, signedEuro und compactEuro nehmen einen Euro-Betrag
// (Buchung, Order, Steuer, Beleg) und zeigen ihn wie money, price, signedMoney und compactMoney in der Anzeigewaehrung.
// Nur was fachlich an die Waehrung eines Landes gebunden ist (Freibetrag in Euro) nutzt euroFest, priceEuroFest,
// signedEuroFest und compactEuroFest. Eingaben stehen in der Anzeigewaehrung (eingabeSymbol) und gehen ueber
// ausEingabe zurueck in Euro.
object Fmt {
    private val loc: Locale get() = I18n.locale
    private val de: Boolean get() = loc.language == "de"

    // Dezimaltrennzeichen fuer Eingabefelder.
    val decimalSep: Char get() = if (de) ',' else '.'
    val groupSep: Char get() = if (de) '.' else ','

    // Rundet die Zahl auf digits Stellen auf null (dann kein Vorzeichen: nicht „−0,00 €“).
    private fun aufNull(v: Double, digits: Int): Boolean = v.isFinite() && Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L

    private fun withSymbol(num: String, symbol: String, negative: Boolean): String {
        val sign = if (negative) "−" else ""
        return if (de) "$sign$num $symbol" else if (symbol.length == 1) "$sign$symbol$num" else "$sign$num $symbol"
    }

    // Stufe der Anzeige in stufen: 0 = gewaehlte Waehrung.
    var stufe by mutableStateOf(0)

    // US-Dollar je Euro; 0 = noch kein Kurs.
    var usdJeEuro by mutableStateOf(0.0)

    // Gewaehlte Waehrung der Anzeige und ihr Kurs je Euro (0 = noch keiner; bis dahin Euro).
    var basis by mutableStateOf("EUR")
    var basisJeEuro by mutableStateOf(0.0)

    // Eigene Folge beim Antippen (Einstellung, seit 5.92); leer = gewaehlte Waehrung, US-Dollar, Euro, Originalwaehrung.
    var folge by mutableStateOf<List<String>>(emptyList())

    // Kurse aller geladenen Waehrungen je Euro, fuer Stufen ausser Euro, Dollar und der gewaehlten Waehrung.
    var kurse by mutableStateOf<Map<String, Double>>(emptyMap())

    // Reihenfolge beim Antippen ohne die Originalwaehrung, ohne Doppelte. Vorgabe: gewaehlte Waehrung, US-Dollar, Euro
    // (in Euro bucht die App).
    val stufen: List<String> get() = Waehrungsfolge.stufen(folge, basis)

    // Die Originalwaehrung (Heimatboerse, fremde Meldung) gehoert zur Folge und steht hinter so vielen Stufen.
    val mitOriginal: Boolean get() = Waehrungsfolge.mitOriginal(folge, basis)
    val originalNach: Int get() = Waehrungsfolge.originalNach(folge, basis)

    // Einheiten von waehrung je Euro; 0 = kein Kurs.
    fun jeEuro(waehrung: String): Double = when (waehrung) {
        "EUR" -> 1.0
        "USD" -> usdJeEuro
        basis -> basisJeEuro
        else -> kurse[waehrung]?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    }

    // [0.90] Stand des Wechselkurs-Verlaufs fuer den Kaufwert (engine/KaufTagKurs): Anzeigen rechnen neu, sobald er geladen ist.
    var kaufkursStand by mutableStateOf(0)

    // Waehrung, in der money und price gerade zeigen; fehlt ein Kurs, die naechste mit Kurs.
    val anzeigeWaehrung: String get() =
        stufen.getOrNull(stufe)?.takeIf { jeEuro(it) > 0 } ?: basis.takeIf { jeEuro(it) > 0 } ?: "EUR"

    // Angezeigt wird gerade nicht die gewaehlte Waehrung.
    val altAktiv: Boolean get() = anzeigeWaehrung != (basis.takeIf { jeEuro(it) > 0 } ?: "EUR")

    // Die naechste Stufe beim Antippen waere wieder die gewaehlte Waehrung.
    val letzteStufe: Boolean get() = stufe >= stufen.size - 1

    val inUsd: Boolean get() = anzeigeWaehrung == "USD"

    val anzeigeJeEuro: Double get() = jeEuro(anzeigeWaehrung)

    val symbol: String get() = Derivatives.currencySymbol(anzeigeWaehrung)

    // Betrag in Euro in der Anzeigewaehrung.
    fun anzeige(v: Double): Double = v * anzeigeJeEuro

    // Ein Betrag, der auf null rundet, bekommt kein Minus (aus -0,000000000001 wird kein -0,00).
    private fun negativ(v: Double, digits: Int): Boolean = v < 0 && Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) != 0L

    fun money(v: Double, digits: Int = 2): String {
        val a = anzeige(v)
        return withSymbol(String.format(loc, "%,.${digits}f", abs(a)), symbol, negativ(a, digits))
    }

    // Betrag, der schon in der Waehrung mit dem Zeichen currency vorliegt (Heimatwaehrung eines Werts).
    fun moneyIn(v: Double, currency: String, digits: Int = 2): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, negativ(v, digits))

    // Euro-Betrag (Buchung, Order, Steuer, Beleg) in der Anzeigewaehrung.
    fun euro(v: Double, digits: Int = 2): String = money(v, digits)

    // [0.90] Gebuchter Euro-Betrag vom Tag ts in der Anzeigewaehrung mit dem Kurs dieses Tages (VerkaufTagKurs.faktorAm), nicht mit dem
    // von heute. In Euro und ohne Verlauf wie euro.
    fun euroAm(v: Double, ts: Long, digits: Int = 2): String = money(v * app.tryfolio.engine.VerkaufTagKurs.faktorAm(ts), digits)

    fun signedEuroAm(v: Double, ts: Long, digits: Int = 2): String = signedEuro(v * app.tryfolio.engine.VerkaufTagKurs.faktorAm(ts), digits)

    // Kurs in Euro (Ausfuehrungskurs, Dividende je Aktie) vom Tag ts mit dem Kurs dieses Tages.
    fun priceEuroAm(v: Double, ts: Long): String = price(v * app.tryfolio.engine.VerkaufTagKurs.faktorAm(ts))

    // Immer in Euro, unabhaengig von der Anzeigewaehrung: nur fuer Betraege, die fachlich in Euro gelten (Freibetrag).
    fun euroFest(v: Double, digits: Int = 2): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), "€", negativ(v, digits))

    // Waehrungszeichen fuer Eingabefelder (Anzeigewaehrung).
    val eingabeSymbol: String get() = symbol

    // Eingetippte Zahl mit dem Zeichen der Anzeigewaehrung (festes Leerzeichen, das Zeichen steht nie allein in der Zeile).
    fun eingabeText(zahl: String): String = withSymbol(zahl, symbol, false)

    // Getippter Betrag in der Anzeigewaehrung als Euro-Betrag.
    fun ausEingabe(v: Double): Double = Eingabegeld.inEuro(v, anzeigeJeEuro)

    // Euro-Betrag als Zahl in der Anzeigewaehrung (fuer Vorbelegungen von Eingabefeldern).
    fun zurEingabe(euro: Double): Double = Eingabegeld.inAnzeige(euro, anzeigeJeEuro)

    // [0.90] Kaufpreis eines Kaufs mit Datum (Import): getippt in der Anzeigewaehrung, gebucht in Euro mit dem Kurs vom Kauftag,
    // denselben, mit dem die Anzeige den Kaufwert zurueckrechnet (engine/KaufTagKurs). Ohne Verlauf der Kurs von heute.
    // heute: Kurs je Euro, den die Anzeige des Werts verwendet (KaufTagKurs.nativKurs, sonst anzeigeJeEuro).
    fun kaufpreisAusEingabe(v: Double, kaufzeit: Long, heute: Double = anzeigeJeEuro): Double {
        kaufkursStand
        return app.tryfolio.engine.KaufTagKurs.eingabeInEuro(v, anzeigeWaehrung, heute, kaufzeit)
    }

    // Schlusskurs (Euro) eines Kaufdatums als Zahl in der Anzeigewaehrung (Vorbelegung des Preisfelds), siehe KaufTagKurs.vorschlag.
    fun kaufpreisZurEingabe(euro: Double, kaufzeit: Long, heute: Double = anzeigeJeEuro, nativ: Boolean = false): Double {
        kaufkursStand
        return app.tryfolio.engine.KaufTagKurs.vorschlag(euro, anzeigeWaehrung, heute, kaufzeit, nativ)
    }

    // Rundbetrag einer Auswahl (Schnellwahl, Beispiel): dieselbe Zahl in der Anzeigewaehrung, ohne Umrechnung.
    fun rund(v: Double, digits: Int = 0): String = moneyIn(v, symbol, digits)

    // Ohne Waehrungszeichen.
    // Negative Zahlen tragen das echte Minuszeichen (U+2212) wie alle uebrigen Fmt-Funktionen, nicht den Bindestrich.
    fun num(v: Double, digits: Int = 2): String {
        val null_ = aufNull(v, digits)
        return (if (!null_ && v < 0) "−" else "") + String.format(loc, "%,.${digits}f", if (null_) 0.0 else abs(v))
    }

    // Kurse: kleine Kurse brauchen mehr Nachkommastellen. Ohne currency ist der Kurs in Euro und wird in der
    // Anzeigewaehrung gezeigt; mit currency steht er bereits in dieser Waehrung (Heimatboerse, Kennzahlen).
    fun price(v: Double, currency: String? = null): String =
        if (currency == null) priceIn(anzeige(v), symbol) else priceIn(v, currency)

    // Kurs in Euro (Order, Alarm, Beleg) in der Anzeigewaehrung; mit einem anderen Zeichen als currency steht der Kurs
    // schon in dieser Waehrung.
    fun priceEuro(v: Double, currency: String = "€"): String = if (currency == "€") price(v) else priceIn(v, currency)

    // Kurs immer in Euro.
    fun priceEuroFest(v: Double, currency: String = "€"): String = priceIn(v, currency)

    // Limit- oder Stoppreis einer Order in der Anzeigewaehrung: die Zahl, die beim Aufgeben getippt wurde, solange die Waehrung
    // dieselbe ist und sie zum gespeicherten Preis passt (hoechstens 3 Prozent Abstand durch den Wechselkurs); sonst aus dem Euro-Preis.
    fun limitInAnzeige(o: app.tryfolio.data.Order): Double {
        if (o.limitAnzeige > 0 && o.limitWaehrung == anzeigeWaehrung && o.limitPrice > 0) {
            val euro = ausEingabe(o.limitAnzeige)
            if (abs(euro / o.limitPrice - 1.0) < 0.03) return o.limitAnzeige
        }
        return zurEingabe(o.limitPrice)
    }

    fun limitPreis(o: app.tryfolio.data.Order): String = priceIn(limitInAnzeige(o), symbol)

    private fun priceIn(v: Double, currency: String): String {
        val digits = when {
            v == 0.0 -> 2
            abs(v) >= 1 -> 2
            abs(v) >= 0.01 -> 4
            else -> 6
        }
        return withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, v < 0 && !aufNull(v, digits))
    }

    private const val NBSP = " "

    // Wechselkurs eines Waehrungspaars (Einheiten der Gegenwaehrung je Basis): kein Geldbetrag, daher ohne Waehrungszeichen
    // der Anzeige und mit vier bis fuenf Stellen (ab 10 weniger), damit kleine Bewegungen sichtbar bleiben.
    fun paarKurs(v: Double): String {
        if (!v.isFinite()) return "–"
        val digits = when {
            abs(v) >= 100 -> 2
            abs(v) >= 10 -> 3
            abs(v) >= 1 -> 4
            else -> 5
        }
        return String.format(loc, "%,.${digits}f", abs(v))
    }

    // Kurs eines Paars mit Einheit: „1 € = 1,1005 USD“
    fun paarZeile(v: Double, gegen: String): String = "1" + NBSP + "€ = " + paarKurs(v) + NBSP + gegen

    // Preis je Einheit in Euro (Buchung, Order, Marke) fuer das Wertpapier symbol: bei einem Devisenpaar der Wechselkurs
    // (Kehrwert des Euro-Preises je Fremdwaehrung), sonst der Preis in der Anzeigewaehrung.
    // ts > 0: der Preis einer Buchung vom Tag ts, mit dem Kurs dieses Tages (ein Wechselkurs-Paar bleibt wie es ist).
    fun kursJe(symbol: String, euroJeEinheit: Double, abgeleitet: Boolean = false, ts: Long = 0L): String =
        if (!abgeleitet && app.tryfolio.engine.Devisen.istPaar(symbol) && euroJeEinheit > 0.0) paarKurs(1.0 / euroJeEinheit)
        else if (ts > 0L) priceEuroAm(euroJeEinheit, ts) else priceEuro(euroJeEinheit)

    // Kurs einer Quote fuer Listen und Zeilen: Waehrungspaare als Wechselkurs der Handelswaehrung, alles andere als Preis in der
    // Anzeigewaehrung.
    fun quotePreis(q: app.tryfolio.data.Quote): String =
        if (app.tryfolio.market.EzbKurse.paar(q.symbol) != null && q.nativePrice > 0) paarKurs(q.nativePrice)
        // Ein Indexstand sind Punkte, kein Geldbetrag: ohne Waehrungszeichen und ohne Umrechnung (Runde 8b, 932)
        else if (q.symbol.startsWith("^") && q.nativePrice > 0) num(q.nativePrice, 2)
        else price(q.price)

    // Preis mit fester Zahl an Nachkommastellen, etwa eine Optionspraemie mit zwei statt vier Stellen.
    fun priceStellen(v: Double, currency: String, digits: Int): String =
        withSymbol(String.format(loc, "%,.${digits}f", abs(v)), currency, v < 0 && !aufNull(v, digits))

    // Betraege, die auf null runden, ohne Vorzeichen (nicht +0,00 € oder −0,00 €)
    fun signedMoney(v: Double): String {
        val a = anzeige(v)
        return if (abs(a) < 0.005) money(0.0) else (if (a > 0) "+" else "") + money(v)
    }

    fun signedEuro(v: Double, digits: Int = 2): String {
        val a = anzeige(v)
        return if (Math.round(abs(a) * Math.pow(10.0, digits.toDouble())) == 0L) money(0.0, digits) else (if (a > 0) "+" else "") + money(v, digits)
    }

    fun signedEuroFest(v: Double, digits: Int = 2): String =
        if (Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L) euroFest(0.0, digits) else (if (v > 0) "+" else "") + euroFest(v, digits)

    // Fertig formatierte Zahl mit Waehrungszeichen an der Stelle, die die Sprache vorsieht.
    fun mitSymbol(text: String, symbol: String): String = withSymbol(text, symbol, false)

    // Dollarbetrag (Meldungen aus den USA, Depots der Investoren, Prediction Markets) in der Anzeigewaehrung:
    // Wert und Zeichen. Ohne Wechselkurs bleibt er in Dollar.
    fun ausDollar(v: Double): Pair<Double, String> {
        val usd = usdJeEuro
        if (anzeigeWaehrung == "USD" || usd <= 0) return v to "$"
        return v / usd * anzeigeJeEuro to symbol
    }

    // Dollarbetrag in Kurzform in der Anzeigewaehrung: "18,60 Mio. €" / "$20.10 m".
    fun dollarKompakt(v: Double): String {
        val (x, s) = ausDollar(v)
        return withSymbol(compact(abs(x)), s, x < 0)
    }

    // Was auf null gerundet wird, bekommt kein Vorzeichen (kein „−0,0 %“)
    fun signedPct(v: Double, digits: Int = 2): String {
        val null_ = Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L
        return (if (null_) "" else if (v > 0) "+" else "−") + pct(abs(v), digits)
    }

    // Beitrag in Prozentpunkten der Bezugsgroesse: "+0,19 Pkt.", "-0.10 pts" (Einheit statt Prozentzeichen, damit er
    // nicht wie eine Kursaenderung aussieht).
    fun signedPunkte(v: Double, digits: Int = 2): String {
        val null_ = Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L
        val zahl = String.format(loc, "%,.${digits}f", abs(v))
        return (if (null_) "" else if (v > 0) "+" else "−") + S.indexPunkte(zahl)
    }

    // Negative Werte mit echtem Minuszeichen wie num (Achsen der Zinskurven zeigten sonst einen Bindestrich).
    fun pct(v: Double, digits: Int = 2): String = num(v, digits) + (if (de) " %" else "%")

    // Vier Nachkommastellen, unter 1 drei geltende Ziffern (0,000278 BTC bleibt 0,000278).
    fun qty(v: Double): String =
        if (abs(v - Math.round(v)) < 1e-9) Math.round(v).toString()
        else {
            val stellen = if (abs(v) >= 1.0) 4 else maxOf(4, 3 - Math.floor(Math.log10(abs(v))).toInt()).coerceAtMost(10)
            String.format(loc, "%,.${stellen}f", v).trimEnd('0').trimEnd(decimalSep)
        }

    fun compact(v: Double): String = when {
        abs(v) >= 1e12 -> String.format(loc, "%,.2f", v / 1e12) + (if (de) " Bio." else " tn")
        abs(v) >= 1e9 -> String.format(loc, "%,.2f", v / 1e9) + (if (de) " Mrd." else " bn")
        abs(v) >= 1e6 -> String.format(loc, "%,.2f", v / 1e6) + (if (de) " Mio." else " m")
        abs(v) >= 1e3 -> String.format(loc, "%,.1f", v / 1e3) + (if (de) " Tsd." else " k")
        else -> String.format(loc, "%,.0f", v)
    }

    // Kompakter Geldbetrag fuer Blasen: "78,8 Tsd. €" / "€78.8k".
    fun compactMoney(v: Double): String = compactIn(anzeige(v), symbol)

    fun compactEuro(v: Double): String = compactMoney(v)

    fun compactEuroFest(v: Double): String = compactIn(v, "€")

    private fun compactIn(v: Double, symbol: String): String {
        val a = abs(v)
        val (num, suffix) = when {
            a >= 1e9 -> String.format(loc, "%,.1f", a / 1e9) to (if (de) " Mrd." else "bn")
            a >= 1e6 -> String.format(loc, "%,.1f", a / 1e6) to (if (de) " Mio." else "m")
            a >= 1e4 -> String.format(loc, "%,.1f", a / 1e3) to (if (de) " Tsd." else "k")
            a >= 100 -> String.format(loc, "%,.0f", a) to ""
            else -> String.format(loc, "%,.2f", a) to ""
        }
        return withSymbol(num + suffix, symbol, v < 0)
    }

    private fun fmt(pattern: String) = DateTimeFormatter.ofPattern(pattern, loc)
    private fun at(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault())

    // Wert zur Meldung einer weiteren Alarmart (Alarmarten): Schnitt, Faktor, letzter Kauftag, Wert in Dollar.
    fun alertExtra(tag: String, extra: Double): String = when (tag) {
        "ALERT_SMA_UP", "ALERT_SMA_DOWN", "ALERT_HIGH52", "ALERT_LOW52" -> priceEuro(extra)
        "ALERT_8K" -> num(extra, 0)
        "ALERT_VOLUME" -> num(extra, 1) + "×"
        "ALERT_EXDIV", "ALERT_EARNINGS" -> dayMonthNum(extra.toLong() * 86_400_000L + 43_200_000L)
        else -> compact(extra) + " $"
    }

    fun date(ts: Long): String = fmt(if (de) "dd.MM.yyyy" else "d MMM yyyy").format(at(ts))
    fun time(ts: Long): String = fmt("HH:mm").format(at(ts))
    fun dateTime(ts: Long): String = fmt(if (de) "dd.MM.yyyy, HH:mm" else "d MMM yyyy, HH:mm").format(at(ts))
    // [0.81] Datum mit Uhrzeit und Angabe der Zeitzone: bei Boersenhandel in Ortszeit der Boerse, sonst mit UTC-Versatz des Geraets
    fun zeitMitZone(ts: Long, boerse: Boolean): String {
        val z = if (boerse) app.tryfolio.engine.MarketHours.zone else java.time.ZoneId.systemDefault()
        val zeit = fmt(if (de) "dd.MM.yyyy, HH:mm" else "d MMM yyyy, HH:mm").format(java.time.Instant.ofEpochMilli(ts).atZone(z))
        val zusatz = if (boerse) app.tryfolio.i18n.Rest081Texte.t("zeit.boerse")
            else app.tryfolio.engine.LaenderZusatz.utcText(z.rules.getOffset(java.time.Instant.ofEpochMilli(ts)).totalSeconds)
        return "$zeit ($zusatz)"
    }
    fun dayMonth(ts: Long): String = fmt(if (de) "dd. MMM" else "d MMM").format(at(ts))
    // Tag und Monat so kurz wie moeglich: "16.10." / "16 Oct".
    fun dayMonthNum(ts: Long): String = fmt(if (de) "dd.MM." else "d MMM").format(at(ts))
    // Wie dayMonthNum, mit Jahr, wenn der Tag nicht im laufenden Jahr liegt.
    fun dayMonthNumJahr(ts: Long, now: Long = System.currentTimeMillis()): String =
        if (at(ts).year == at(now).year) dayMonthNum(ts) else date(ts)
    fun dayOfMonth(ts: Long): String = fmt("dd").format(at(ts))
    fun monthShort(ts: Long): String = fmt("MMM").format(at(ts))
    fun monthYear(ym: YearMonth): String = ym.format(fmt("MMMM yyyy"))
    fun monthShortYear(ym: YearMonth): String = ym.format(fmt("MMM yy"))
    // Monatschip: "Sept." im laufenden Jahr, sonst "Dez. 25".
    fun monthChip(ym: YearMonth, now: YearMonth = YearMonth.now()): String =
        if (ym.year == now.year) ym.format(fmt("MMM")) else ym.format(fmt("MMM yy"))
    fun weekdayDateTime(ts: Long): String = fmt(if (de) "EEEE, dd.MM.yyyy HH:mm" else "EEEE, d MMM yyyy HH:mm").format(at(ts))
    fun shortDate(ts: Long): String = fmt(if (de) "dd. MMM yy" else "d MMM yy").format(at(ts))

    // Fuer die Achse unter dem Chart.
    fun axis(ts: Long, intraday: Boolean): String = if (intraday) time(ts) else dayMonth(ts)

    fun relative(ts: Long, now: Long = System.currentTimeMillis()): String {
        val d = now - ts
        return when {
            d < 60_000 -> S.justNow
            d < 3_600_000 -> S.minutesAgo(d / 60_000)
            d < 86_400_000 -> S.hoursAgo(d / 3_600_000)
            d < 7 * 86_400_000L -> S.daysAgo(d / 86_400_000L)
            else -> date(ts)
        }
    }

    // "in 3 Tagen", "morgen", "heute" fuer Termine.
    fun untilDay(ts: Long, now: Long = System.currentTimeMillis()): String {
        // Kalendertage in der Ortszeit (Millisekunden-Abstand / 24 h machte aus morgen 01:00 ein "heute")
        val zone = java.time.ZoneId.systemDefault()
        fun tag(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
        val days = tag(ts) - tag(now)
        return if (days < 0) date(ts) else untilDays(days)
    }

    // Abstand in Kalendertagen als Text: bis 45 Tage genau in Tagen, danach auf den nächsten ganzen Monat gerundet
    // (58 Tage sind „in 2 Monaten“, nie „in 1 Monat“).
    fun untilDays(days: Long): String = when {
        days <= 0L -> S.today.lowercase()
        days == 1L -> S.tomorrow.lowercase()
        days <= UNTIL_TAGE_MAX -> S.inDays(days)
        else -> S.inMonths((days / 30.4375).roundToLong().coerceAtLeast(2L))
    }

    const val UNTIL_TAGE_MAX = 45L
}

// Betrag oder Zahl aus einem Eingabefeld lesen, in der Schreibweise der gewaehlten Sprache (dezimal: Dezimalzeichen):
// Deutsch „1.000“ sind tausend, „1.000,50“ tausend und fuenfzig Cent, Englisch „1,000“ sind tausend. Das andere
// Zeichen allein mit ein oder zwei Stellen dahinter zaehlt als Dezimalzeichen („1.5“, „2,50“), mit genau drei Stellen
// als Tausendertrenner. Leere oder unlesbare Eingaben ergeben null.
fun betragLesen(text: String, dezimal: Char = Fmt.decimalSep): Double? {
    val s = text.filter { !it.isWhitespace() && it != '\u00A0' }
    if (s.isEmpty() || s.any { it !in '0'..'9' && it != ',' && it != '.' }) return null
    val gruppe = if (dezimal == ',') '.' else ','
    val d = s.count { it == dezimal }
    val g = s.count { it == gruppe }
    val roh: String = when {
        d > 1 -> return null
        d == 1 -> {
            if (g > 0 && s.lastIndexOf(gruppe) > s.indexOf(dezimal)) return null
            s.replace(gruppe.toString(), "").replace(dezimal, '.')
        }
        g == 0 -> s
        g == 1 -> {
            val pos = s.indexOf(gruppe)
            val nach = s.length - pos - 1
            if (nach == 3 && pos in 1..3 && !s.startsWith("0$gruppe")) s.replace(gruppe.toString(), "") else s.replace(gruppe, '.')
        }
        else -> {
            val teile = s.split(gruppe)
            if (teile.first().length !in 1..3 || teile.drop(1).any { it.length != 3 }) return null
            teile.joinToString("")
        }
    }
    return roh.toDoubleOrNull()?.takeIf { it.isFinite() }
}
