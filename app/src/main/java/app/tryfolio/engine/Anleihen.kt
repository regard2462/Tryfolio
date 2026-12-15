package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.market.Symbols
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToInt

// Staatsanleihen als Position (0.80). Die App gibt sie selbst nach dem Vorbild echter Anleihen aus (wie die Hebelprodukte)
// und bewertet sie taeglich aus den Zinskurven von Marktkurven (US-Finanzministerium, EZB AAA-Euroraum, Bundesbank).
// Ein Stueck hat 1.000 Nennwert in der Waehrung des Ausstellers. Die Kennung traegt alles, was die Anleihe ausmacht:
// BOND:AUSSTELLER:LAUFZEIT:AUSGABETAG:KUPON (Kupon in Tausendstel Prozent). Eine Anleihe entsteht beim Kauf mit dem Kupon der
// Kurve des Tages, die Zinstage der Kupons laufen ab dem Kaufdatum; wer am selben Tag nachkauft, stockt dieselbe auf.
// Die Kurse sind der volle Preis (Kurs plus Stueckzinsen), damit das Gesamtvermoegen zwischen den Kupons nicht springt.
object Anleihen {

    // Nennwert je Stueck in der Waehrung des Ausstellers
    const val NENNWERT = 1000.0

    enum class Aussteller(
        val code: String,
        // Laendercode fuer die Steuerregeln (Befreiung nach Aussteller)
        val land: String,
        val waehrung: String,
        val laufzeiten: List<Int>,
        val zahlungenJeJahr: Int,
        // Spanne zwischen Geld und Brief in Prozentpunkten vom Nennwert; je Seite die Haelfte
        val spanne: Double,
        // Kuponschritt in Prozentpunkten: US 1/8, sonst 0,1
        val kuponSchritt: Double,
        val de: String,
        val en: String,
        // Tageskurve (true) oder Monatswert der Rendite zehnjaehriger Anleihen (false, flache Kurve, nur die zehnjaehrige Ausgabe)
        val taeglich: Boolean = true,
        // Nennwert je Stueck in der Waehrung des Ausstellers (Yen und Forint in Hunderttausend, damit ein Stueck nicht Cent kostet)
        val nennwert: Double = NENNWERT,
    ) {
        DE("DE", "DE", "EUR", listOf(2, 5, 7, 10, 15, 30), 1, 0.05, 0.1, "Bundesanleihe", "German Federal Bond"),
        US("US", "US", "USD", listOf(2, 3, 5, 7, 10, 20, 30), 2, 0.03, 0.125, "US Treasury", "US Treasury"),
        EU("EU", "EU", "EUR", listOf(2, 5, 10, 30), 1, 0.08, 0.1, "Euroraum-Staatsanleihe AAA", "Euro area government bond AAA"),

        // Tageskurven weiterer Notenbanken (0.82) und Schweizer Zinskurve der SNB (0.84); Laufzeiten innerhalb der Stuetzstellen
        GB("GB", "GB", "GBP", listOf(5, 10, 20), 2, 0.05, 0.125, "Britische Staatsanleihe (Gilt)", "UK government bond (Gilt)"),
        CA("CA", "CA", "CAD", listOf(2, 3, 5, 7, 10), 2, 0.05, 0.25, "Kanadische Staatsanleihe", "Canadian government bond"),
        JP("JP", "JP", "JPY", listOf(2, 5, 10, 20, 30), 2, 0.05, 0.1, "Japanische Staatsanleihe", "Japanese government bond", nennwert = 100_000.0),
        NO("NO", "NO", "NOK", listOf(3, 5, 7, 10), 1, 0.08, 0.25, "Norwegische Staatsanleihe", "Norwegian government bond"),
        CH("CH", "CH", "CHF", listOf(1, 2, 3, 4, 5, 7, 10, 20, 30), 1, 0.05, 0.1, "Schweizer Staatsanleihe (Eidgenosse)", "Swiss government bond"),

        // Monatswerte der EZB (Rendite zehnjaehriger Staatsanleihen je Land); Namen aus dem Landesnamen
        AT("AT", "AT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        BE("BE", "BE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        BG("BG", "BG", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        HR("HR", "HR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        CY("CY", "CY", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        EE("EE", "EE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        FI("FI", "FI", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        FR("FR", "FR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        GR("GR", "GR", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        IE("IE", "IE", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        IT("IT", "IT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LV("LV", "LV", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LT("LT", "LT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        LU("LU", "LU", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        MT("MT", "MT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        NL("NL", "NL", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        PT("PT", "PT", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        SK("SK", "SK", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        SI("SI", "SI", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        ES("ES", "ES", "EUR", ZEHN_LISTE, 1, 0.1, 0.1, "", "", false),
        CZ("CZ", "CZ", "CZK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        DK("DK", "DK", "DKK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        HU("HU", "HU", "HUF", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false, nennwert = 100_000.0),
        PL("PL", "PL", "PLN", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false),
        SE("SE", "SE", "SEK", ZEHN_LISTE, 1, 0.15, 0.1, "", "", false);

        // Land des Ausstellers (Anzeigename) fuer Monatswerte; Tageskurven tragen ihren eigenen Namen
        fun name(deutsch: Boolean): String {
            val fest = if (deutsch) de else en
            if (fest.isNotEmpty()) return fest
            val n = landName(deutsch)
            return if (deutsch) "Staatsanleihe $n" else "$n government bond"
        }

        // Land allein, fuer Listen und Beschriftungen
        fun landName(deutsch: Boolean): String =
            java.util.Locale("", land).getDisplayCountry(if (deutsch) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)

        // Gruppe in der Anleihenliste: Tageskurven je Land, alle Monatswerte zusammen
        val gruppe: String get() = if (taeglich) "BOND_$code" else GRUPPE_MONAT

        // Ob der Aussteller seit 0.82 dazugehoert (nicht einer der drei ersten)
        val zusatz: Boolean get() = this != DE && this != US && this != EU
    }

    const val GRUPPE_MONAT = "BOND_MONAT"

    fun aussteller(code: String): Aussteller? = Aussteller.entries.firstOrNull { it.code == code }

    // Eine Anleihe; kuponMilli ist der Kupon in Tausendstel Prozent (4,125 % = 4125)
    data class Anleihe(val aussteller: Aussteller, val laufzeit: Int, val ausgabe: LocalDate, val kuponMilli: Int) {
        val kupon: Double get() = kuponMilli / 1000.0
        val faelligkeit: LocalDate get() = ausgabe.plusYears(laufzeit.toLong())
        val id: String get() = Symbols.ANLEIHE_PRAEFIX + "${aussteller.code}:$laufzeit:${ausgabe.year}${"%02d".format(ausgabe.monthValue)}${"%02d".format(ausgabe.dayOfMonth)}:$kuponMilli"

        // Kupontermine: jedes Jahr bzw. halbjaehrlich ab dem Ausgabetag, der letzte ist die Faelligkeit
        val kupons: List<LocalDate> get() {
            val monate = 12 / aussteller.zahlungenJeJahr
            return (1..laufzeit * aussteller.zahlungenJeJahr).map { ausgabe.plusMonths((it * monate).toLong()) }
        }
    }

    fun parse(id: String): Anleihe? {
        if (!Symbols.istAnleihe(id)) return null
        val t = id.removePrefix(Symbols.ANLEIHE_PRAEFIX).split(':')
        if (t.size != 4) return null
        val a = aussteller(t[0]) ?: return null
        val laufzeit = t[1].toIntOrNull()?.takeIf { it in a.laufzeiten } ?: return null
        val tag = t[2].takeIf { it.length == 8 }?.let { runCatching { LocalDate.of(it.substring(0, 4).toInt(), it.substring(4, 6).toInt(), it.substring(6, 8).toInt()) }.getOrNull() } ?: return null
        val kupon = t[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return Anleihe(a, laufzeit, tag, kupon)
    }

    // Kupon aus der Rendite: auf den Schritt des Ausstellers gerundet, nie unter null
    fun rundeKupon(rendite: Double, a: Aussteller): Double = (Math.round(rendite / a.kuponSchritt) * a.kuponSchritt).coerceAtLeast(0.0)

    fun neu(a: Aussteller, laufzeit: Int, tag: LocalDate, rendite: Double): Anleihe =
        Anleihe(a, laufzeit, tag, (rundeKupon(rendite, a) * 1000.0).roundToInt())

    // Rendite der Kurve zur Restlaufzeit in Prozent: linear zwischen den Kurvenpunkten, ausserhalb der erste bzw. letzte
    // Wert. Die Bundesbank-Kurve kommt als Zinssaetze fester Laufzeiten, keine Svensson-Parameter, darum gilt auch dort die
    // Interpolation.
    fun rendite(k: Marktkurven.Kurve, restTage: Int): Double {
        val p = k.punkte.sortedBy { it.tage }
        if (p.isEmpty()) return 0.0
        if (restTage <= p.first().tage) return p.first().wert
        if (restTage >= p.last().tage) return p.last().wert
        val hi = p.indexOfFirst { it.tage >= restTage }
        val a = p[hi - 1]
        val b = p[hi]
        return a.wert + (b.wert - a.wert) * (restTage - a.tage).toDouble() / (b.tage - a.tage)
    }

    // heute (Tage seit 1970): bei den Ausstellern seit 0.82 gilt eine zu alte Kurve als fehlend (Tageskurve 10 Tage, Monatswert
    // 100 Tage ab dem Ersten des Monats), damit eine stehengebliebene Quelle keine Kurse vortaeuscht
    fun kurve(z: Marktkurven.Zinskurven?, a: Aussteller, heute: Long? = null): Marktkurven.Kurve? = when (a) {
        // Fehlt die Tageskurve der Bundesbank, gilt der Monatswert der zehnjaehrigen Bundesanleihe (EZB) als flache Kurve
        Aussteller.DE -> z?.deutschland?.heute ?: z?.laender?.get("DE")?.takeUnless {
            heute != null && Marktkurven.veraltet(it, heute, Marktkurven.ALTER_MONAT)
        }?.heute
        Aussteller.US -> z?.usa?.heute
        Aussteller.EU -> z?.euro?.heute
        else -> z?.laender?.get(a.code)?.takeUnless {
            heute != null && Marktkurven.veraltet(it, heute, Marktkurven.maxAlter(a.code, a.taeglich))
        }?.heute
    }

    // Preis in Prozent vom Nennwert: Kurs (clean) und Stueckzinsen. Barwert der restlichen Zahlungen mit der Rendite;
    // ganze Zahlungsperioden bis zur Faelligkeit plus der Bruchteil bis zum naechsten Kupon (Zinstage act/act in der
    // laufenden Periode). Beim Kupon gleich der Rendite ist der Preis am Ausgabetag genau 100.
    class Preis(val kurs: Double, val stueckzinsen: Double) {
        val voll: Double get() = kurs + stueckzinsen
    }

    fun preis(a: Anleihe, tag: LocalDate, rendite: Double): Preis {
        val k = a.kupons
        val idx = k.indexOfFirst { it.isAfter(tag) }
        if (idx < 0) return Preis(100.0, 0.0)
        val f = a.aussteller.zahlungenJeJahr
        val vorher = if (idx == 0) a.ausgabe else k[idx - 1]
        val periode = ChronoUnit.DAYS.between(vorher, k[idx]).toDouble()
        val w = if (periode > 0) ChronoUnit.DAYS.between(tag, k[idx]).toDouble() / periode else 1.0
        val c = a.kupon / f
        val yp = rendite / 100.0 / f
        val n = k.size - idx
        var pv = 0.0
        for (j in 0 until n) pv += c / (1.0 + yp).pow(w + j)
        pv += 100.0 / (1.0 + yp).pow(w + n - 1)
        val auf = c * (1.0 - w)
        return Preis(pv - auf, auf)
    }

    // Alles zu einer Anleihe an einem Tag, fuer die Detailseite
    class Stand(
        val rendite: Double,
        val preis: Preis,
        val restTage: Int,
        // Modifizierte Duration: Preisaenderung in Prozent je Prozentpunkt Rendite
        val duration: Double,
        // Preisaenderung in Prozent, wenn die Rendite um einen Prozentpunkt steigt
        val anstieg: Double,
        val naechsterKupon: LocalDate?,
        // Konvexitaet in Jahren im Quadrat (0.88): zweite Ableitung des Preises nach der Rendite durch den Preis
        val konvexitaet: Double = 0.0,
    )

    // Konvexitaet aus dem Preis bei Rendite minus, plus und gleich y (Schritt 0,1 Prozentpunkte, Rendite als Dezimalzahl):
    // (P(y+h) + P(y-h) - 2 P(y)) / (P(y) h^2)
    fun konvexitaet(f: (Double) -> Double, y: Double): Double {
        val p = f(y)
        if (p <= 0) return 0.0
        val h = 0.1
        val dez = h / 100.0
        return (f(y + h) + f(y - h) - 2.0 * p) / (p * dez * dez)
    }

    // G-Spread in Prozentpunkten (0.88): Rendite der Anleihe minus Staatsrendite gleicher Restlaufzeit, linear auf der Kurve.
    // Null ohne Kurve oder wenn die Restlaufzeit ausserhalb der Kurvenpunkte liegt (kein Vergleich durch Fortschreiben).
    fun gSpread(rendite: Double, restTage: Int, kurve: Marktkurven.Kurve?): Double? {
        val p = kurve?.punkte?.sortedBy { it.tage } ?: return null
        if (p.size < 2 || restTage < p.first().tage || restTage > p.last().tage) return null
        return rendite - rendite(kurve, restTage)
    }

    // Staatskurve zur Waehrung einer Anleihe: Kennung der Kurve (fuer den Namen) und ihre juengste Kurve; null ohne frische
    // Kurve. Euro gegen die Bundesbank-Kurve (Bundeswertpapiere), die Monatswerte der EZB sind eine flache Linie und zaehlen nicht.
    fun staatskurve(z: Marktkurven.Zinskurven?, waehrung: String, heute: Long): Pair<String, Marktkurven.Kurve>? {
        z ?: return null
        val (code, v) = when (waehrung.uppercase()) {
            "USD" -> "US" to z.usa
            "EUR" -> "DE" to z.deutschland
            "GBP" -> "GB" to z.laender["GB"]
            "CHF" -> "CH" to z.laender["CH"]
            "CAD" -> "CA" to z.laender["CA"]
            "JPY" -> "JP" to z.laender["JP"]
            "NOK" -> "NO" to z.laender["NO"]
            else -> return null
        }
        if (v == null || Marktkurven.veraltet(v, heute, Marktkurven.ALTER_TAEGLICH)) return null
        return code to v.heute
    }

    fun stand(a: Anleihe, tag: LocalDate, k: Marktkurven.Kurve): Stand {
        val rest = ChronoUnit.DAYS.between(tag, a.faelligkeit).toInt().coerceAtLeast(0)
        val y = rendite(k, rest)
        val p = preis(a, tag, y)
        val auf = preis(a, tag, y + 0.01).voll
        val ab = preis(a, tag, y - 0.01).voll
        val dauer = if (p.voll > 0) (ab - auf) / (2.0 * p.voll * 0.0001) else 0.0
        val plus = if (p.voll > 0) (preis(a, tag, y + 1.0).voll / p.voll - 1.0) * 100.0 else 0.0
        val konvex = konvexitaet({ r -> preis(a, tag, r).voll }, y)
        return Stand(y, p, rest, dauer, plus, a.kupons.firstOrNull { it.isAfter(tag) }, konvex)
    }

    // Euro je Einheit der Waehrung des Ausstellers; usdJeEuro: Dollar je Euro (0 = unbekannt)
    fun euroJe(a: Aussteller, usdJeEuro: Double): Double = euroJe(a, mapOf("USD" to usdJeEuro))

    // Mit allen Kursen: Einheiten der Fremdwaehrung je Euro (0 oder fehlend = unbekannt)
    fun euroJe(a: Aussteller, fx: Map<String, Double>): Double =
        if (a.waehrung == "EUR") 1.0 else (fx[a.waehrung]?.takeIf { it > 0 && it.isFinite() }?.let { 1.0 / it } ?: 0.0)

    // Halbe Spanne in Euro je Stueck; Geld = Mittel minus, Brief = Mittel plus
    fun halbeSpanne(a: Aussteller, euroJe: Double): Double = a.spanne / 100.0 * a.nennwert * euroJe / 2.0

    // Kurs fuer die Bewertung und den Handel: voller Preis je Stueck in Euro; null ohne Kurve oder Wechselkurs
    fun quote(a: Anleihe, tag: LocalDate, z: Marktkurven.Zinskurven?, usdJeEuro: Double, jetzt: Long, deutsch: Boolean = true): Quote? =
        quote(a, tag, z, mapOf("USD" to usdJeEuro), jetzt, deutsch)

    fun quote(a: Anleihe, tag: LocalDate, z: Marktkurven.Zinskurven?, kurse: Map<String, Double>, jetzt: Long, deutsch: Boolean = true): Quote? {
        val k = kurve(z, a.aussteller, tag.toEpochDay()) ?: return null
        val fx = euroJe(a.aussteller, kurse)
        if (fx <= 0) return null
        val p = stand(a, tag, k).preis.voll / 100.0 * a.aussteller.nennwert
        return Quote(
            symbol = a.id, name = anzeigeName(a, deutsch), price = p * fx, nativePrice = p, currency = "EUR",
            nativeCurrency = a.aussteller.waehrung, exchange = "TRYFOLIO", marketState = "REGULAR", updatedAt = jetzt, marketTime = jetzt,
        )
    }

    class Angebot(val anleihe: Anleihe, val rendite: Double)

    // Heute ausgegebene Anleihen je Aussteller und Laufzeit; Aussteller ohne Kurve fehlen
    fun angebot(z: Marktkurven.Zinskurven?, tag: LocalDate): List<Angebot> = Aussteller.entries.flatMap { a ->
        val k = kurve(z, a, tag.toEpochDay()) ?: return@flatMap emptyList()
        a.laufzeiten.map { l ->
            val y = rendite(k, l * 365)
            Angebot(neu(a, l, tag, y), y)
        }
    }

    // Kurse aller Anleihen im Depot und der heutigen Ausgaben, nach Kennung
    fun kurse(account: Account, z: Marktkurven.Zinskurven?, usdJeEuro: Double, jetzt: Long, deutsch: Boolean = true): Map<String, Quote> =
        kurse(account, z, mapOf("USD" to usdJeEuro), jetzt, deutsch)

    fun kurse(account: Account, z: Marktkurven.Zinskurven?, fx: Map<String, Double>, jetzt: Long, deutsch: Boolean = true): Map<String, Quote> {
        if (z == null) return emptyMap()
        val tag = heute(jetzt)
        val ids = LinkedHashSet<String>()
        account.positions.forEach { if (Symbols.istAnleihe(it.symbol)) ids += it.symbol }
        angebot(z, tag).forEach { ids += it.anleihe.id }
        val out = HashMap<String, Quote>()
        for (id in ids) {
            val a = parse(id) ?: continue
            quote(a, tag, z, fx, jetzt, deutsch)?.let { out[id] = it }
        }
        return out
    }

    fun heute(jetzt: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))

    fun hatAnleihen(account: Account): Boolean =
        account.positions.any { Symbols.istAnleihe(it.symbol) } || account.transactions.any { Symbols.istAnleihe(it.posKey) }

    // Namen: „Bundesanleihe 10 Jahre 2,60 % 2036“
    fun anzeigeName(a: Anleihe, deutsch: Boolean): String =
        a.aussteller.name(deutsch) + " " + (if (deutsch) "${a.laufzeit} Jahre" else "${a.laufzeit} years") +
            " " + kuponText(a.kuponMilli, deutsch) + " % " + a.faelligkeit.year

    fun anzeigeName(id: String, deutsch: Boolean): String? = parse(id)?.let { anzeigeName(it, deutsch) }

    // Name in Listen ohne Kupon: der Kupon folgt der Rendite des Tages und aendert sich, wenn die Kurve frisch geladen ist.
    // Rendite und Kupon stehen in der Unterzeile.
    fun listenName(a: Anleihe, deutsch: Boolean): String =
        a.aussteller.name(deutsch) + " " + (if (deutsch) "${a.laufzeit} Jahre" else "${a.laufzeit} years") + " " + a.faelligkeit.year

    fun kuponText(milli: Int, deutsch: Boolean): String {
        val s = String.format(java.util.Locale.ROOT, "%.3f", milli / 1000.0).let { if (it.endsWith("0")) it.dropLast(1) else it }
        return if (deutsch) s.replace('.', ',') else s
    }

    // Steuer

    // Kupons und Kursgewinne laufen ueber Tax und Steuerland: Kupon wie Zinsen (ERTRAG), Verkaufsgewinn einschliesslich der
    // Stueckzinsen im Preis wie ein Kursgewinn. Je Land mit den Anleihefeldern von Steuerland (frei nach Art oder Aussteller).
    // Quellensteuer faellt nicht an (US: Portfolio-Interest-Ausnahme fuer Auslaender). Die Haltedauer zaehlt nicht.
    fun verkaufSteuer(state: TaxState, key: String, gewinn: Double, allowance: Double, now: Long): Tax.Result {
        val a = parse(key)
        val regel = Steuerland.aktiv()
        if (a != null && Steuerland.anleiheKursFrei(regel, a.aussteller.land)) return Tax.Result(Tax.forYear(state, now, regel), 0.0, gewinn)
        return Tax.apply(state, gewinn, Tax.Kind.GENERAL, allowance, now, Steuerland.mitSatz(regel, regel.e.anleiheKursSatz))
    }

    // Buchungen

    private const val TAG_MS = 86_400_000L

    // Kupons bis heute gutschreiben und faellige Anleihen zu 100 % zurueckzahlen. Der Kupon geht an den Bestand am Vorabend des
    // Termins, auch wenn er inzwischen verkauft ist; jede Buchung entsteht einmal (Kennung mit Anleihe und Termin). Fehlt der
    // Wechselkurs (US), wartet die Buchung bis zum naechsten Lauf. Dollar werden zum heutigen Kurs umgerechnet.
    fun fortschreiben(account: Account, now: Long, usdJeEuro: Double, allowance: Double): Account =
        fortschreiben(account, now, mapOf("USD" to usdJeEuro), allowance)

    fun fortschreiben(account: Account, now: Long, fxKurse: Map<String, Double>, allowance: Double): Account {
        if (!hatAnleihen(account)) return account
        var acc = account
        val heute = heute(now)
        val bekannt = acc.transactions.asSequence().filter { it.type == TxType.DIVIDEND && it.tag == "COUPON" }.map { it.id }.toHashSet()
        val kennungen = LinkedHashSet<String>()
        account.positions.forEach { if (Symbols.istAnleihe(it.key)) kennungen += it.key }
        account.transactions.forEach { if (Symbols.istAnleihe(it.posKey)) kennungen += it.posKey }
        for (key in kennungen) {
            val a = parse(key) ?: continue
            val fx = euroJe(a.aussteller, fxKurse)
            if (fx <= 0) continue
            val regel = Steuerland.aktiv()
            val frei = Steuerland.anleiheKuponFrei(regel, a.aussteller.land)
            val jeStueck = a.aussteller.nennwert * a.kupon / 100.0 / a.aussteller.zahlungenJeJahr * fx
            for (d in a.kupons.filter { !it.isAfter(heute) }) {
                val id = "kup-$key-${d.toEpochDay()}"
                if (id in bekannt) continue
                val tagStart = d.toEpochDay() * TAG_MS
                val bestand = Trading.holdingsAt(acc, tagStart - 1)[key] ?: continue
                val qty = bestand.qty
                val brutto = Math.round(qty * jeStueck * 100.0) / 100.0
                bekannt += id
                if (brutto < 0.01) continue
                val ts = tagStart + TAG_MS / 2
                val wann = if (Tax.yearOf(ts) >= acc.tax.year) ts else now
                val steuer = if (frei) Tax.Result(acc.tax, 0.0, brutto) else Tax.apply(acc.tax, brutto, Tax.Kind.ERTRAG, allowance, wann, Steuerland.mitErtragSatz(regel, regel.e.anleiheKuponSatz))
                val tx = Transaction(
                    id = id, ts = ts, type = TxType.DIVIDEND, title = bestand.name, amount = brutto - steuer.tax, qty = qty, price = jeStueck,
                    symbol = bestand.symbol, tax = steuer.tax, key = key, tag = "COUPON",
                )
                acc = acc.copy(cash = acc.cash + brutto - steuer.tax, tax = steuer.state, transactions = Trading.kuerzen(acc.transactions + tx))
            }
            if (!a.faelligkeit.isAfter(heute)) {
                val aktuell = acc.positions.firstOrNull { it.key == key } ?: continue
                val ts = a.faelligkeit.toEpochDay() * TAG_MS + TAG_MS / 2
                val wann = if (Tax.yearOf(ts) >= acc.tax.year) ts else now
                val r = Trading.sell(acc, key, aktuell.qty, a.aussteller.nennwert * fx, now = wann, fee = 0.0, allowance = allowance)
                if (!r.ok) continue
                // Die Rueckzahlung ist eine Faelligkeit, kein Verkauf
                val letzte = r.account.transactions.indexOfLast { it.type == TxType.SELL && it.key == key }
                acc = if (letzte < 0) r.account else r.account.copy(transactions = r.account.transactions.mapIndexed { i, t ->
                    if (i == letzte) t.copy(ts = ts, type = TxType.EXPIRY, tag = "BOND_MATURITY") else t
                })
            }
        }
        return acc
    }
}

private val ZEHN_LISTE = listOf(10)
