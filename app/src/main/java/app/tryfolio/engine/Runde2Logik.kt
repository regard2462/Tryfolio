package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.round

// Reine Rechnung zu den Korrekturen der zweiten Testrunde (0.81): Limit-Warnung, Mengenrundung, Schwelle der
// Kennzahlen im Depotverlauf, unscharfe Suche und Reihenfolge der Suchtreffer. Ohne Netz und ohne Oberflaeche.
object Runde2Logik {

    // ------------------------------------------------------------ Limit-Order

    // Ab dieser Abweichung vom Brief- oder Geldkurs warnt das Ticket vor dem Absenden (Prozent).
    const val LIMIT_WARN_PROZENT = 5.0

    // Abweichung eines Limits in Prozent, wenn es weit auf der ungünstigen Seite liegt: ein Kauf deutlich ueber dem
    // Briefkurs oder ein Verkauf deutlich unter dem Geldkurs. Sonst null.
    fun limitAbweichung(kauf: Boolean, limit: Double, kurs: Double): Double? {
        if (!limit.isFinite() || !kurs.isFinite() || limit <= 0 || kurs <= 0) return null
        val p = if (kauf) (limit / kurs - 1.0) * 100.0 else (1.0 - limit / kurs) * 100.0
        return p.takeIf { it >= LIMIT_WARN_PROZENT }
    }

    // Abweichung eines Limits in Prozent auf der anderen Seite: ein Kauf-Limit deutlich unter dem Briefkurs oder ein
    // Verkaufs-Limit deutlich ueber dem Geldkurs. Harmlos, aber die Order laeuft erst, wenn der Kurs das Limit erreicht.
    fun limitWartet(kauf: Boolean, limit: Double, kurs: Double): Double? {
        if (!limit.isFinite() || !kurs.isFinite() || limit <= 0 || kurs <= 0) return null
        val p = if (kauf) (1.0 - limit / kurs) * 100.0 else (limit / kurs - 1.0) * 100.0
        return p.takeIf { it >= LIMIT_WARN_PROZENT }
    }

    // ------------------------------------------------------------ Mengen

    // Stellen nach dem Komma, wie Fmt.qty: ab 1 vier, darunter so viele, dass vier gueltige Stellen bleiben (hoechstens zehn).
    fun mengeStellen(v: Double): Int =
        if (abs(v) >= 1.0) 4 else maxOf(4, 3 - floor(log10(abs(v))).toInt()).coerceAtMost(10)

    // Menge als Eingabetext mit Komma, gerundet auf sinnvolle Stellen und ohne Endnullen.
    fun mengeText(v: Double): String {
        if (!v.isFinite() || v <= 0) return ""
        val stellen = mengeStellen(v)
        var f = 1L
        repeat(stellen) { f *= 10L }
        val ziffern = round(v * f).toLong()
        val ganz = ziffern / f
        val rest = (ziffern % f).toString().padStart(stellen, '0').trimEnd('0')
        return if (rest.isEmpty()) ganz.toString() else "$ganz,$rest"
    }

    // ------------------------------------------------------------ Kennzahlen im Depotverlauf

    // Erst ab so vielen Tagen Verlauf sind Schwankung und Risikokennzahlen aussagekraeftig.
    const val MIN_TAGE_KENNZAHL = 20

    fun spanneTage(punkte: List<Pair<Long, Double>>): Double =
        if (punkte.size < 2) 0.0 else (punkte.last().first - punkte.first().first) / 86_400_000.0

    fun kennzahlGenug(punkte: List<Pair<Long, Double>>): Boolean = spanneTage(punkte) >= MIN_TAGE_KENNZAHL

    // ------------------------------------------------------------ Suche

    // Abstand zweier Woerter mit Einfuegen, Loeschen, Ersetzen und Vertauschen benachbarter Zeichen.
    fun abstand(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val k = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + k)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[a.length][b.length]
    }

    private fun woerter(s: String): List<String> =
        Wertsuche.faltenOhne(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    // Namen aus namen (Symbol, Name), die einem Wort der Frage aehneln: Tippfehler bis zu einem Zeichen (Woerter bis
    // fuenf Zeichen) oder zwei Zeichen (laenger). Wort ab vier Zeichen. Genaue Treffer eines Worts zaehlen mit, damit
    // aus „Tesla Motors“ der Name „Tesla“ wird. Beste zuerst, hoechstens max, ohne Doppelte.
    fun unscharf(frage: String, namen: List<Pair<String, String>>, max: Int = 3): List<Pair<String, String>> {
        val fw = woerter(frage).filter { it.length >= 4 }
        if (fw.isEmpty()) return emptyList()
        val treffer = ArrayList<Triple<Pair<String, String>, Int, Int>>()
        for (e in namen) {
            var beste = Int.MAX_VALUE
            for (n in woerter(e.second)) {
                if (n.length < 3) continue
                for (w in fw) {
                    val tol = if (w.length <= 5) 1 else 2
                    val d = abstand(w, n)
                    if (d <= tol && d < n.length) beste = minOf(beste, d)
                }
            }
            if (beste != Int.MAX_VALUE) treffer += Triple(e, beste, e.second.length)
        }
        return treffer.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }.distinctBy { it.second }.take(max)
    }

    // Bekannte US-ETFs, die nicht im Katalog stehen: ein genaues Kuerzel findet sie zuerst.
    val BEKANNTE_ETFS: List<Pair<String, String>> = listOf(
        "SPY" to "SPDR S&P 500 ETF Trust",
        "QQQ" to "Invesco QQQ Trust",
        "DIA" to "SPDR Dow Jones Industrial Average ETF Trust",
        "IWM" to "iShares Russell 2000 ETF",
        "VOO" to "Vanguard S&P 500 ETF",
        "VTI" to "Vanguard Total Stock Market ETF",
        "GLD" to "SPDR Gold Shares",
        "SLV" to "iShares Silver Trust",
        "TLT" to "iShares 20+ Year Treasury Bond ETF",
    )

    fun bekannterEtf(frage: String): Pair<String, String>? {
        val q = frage.trim().uppercase()
        return BEKANNTE_ETFS.firstOrNull { it.first == q }
    }

    // Beliebtheit der Gegenwaehrung bei Paaren mit dem Euro
    private val WAEHRUNGS_RANG = listOf("USD", "GBP", "CHF", "JPY", "CNY", "CAD", "AUD", "SEK", "NOK", "DKK", "PLN")

    private fun paarRang(symbol: String): Int? {
        val paar = symbol.substringBefore('=').uppercase()
        if (!symbol.uppercase().endsWith("=X") || paar.length != 6) return null
        val a = paar.take(3)
        val b = paar.drop(3)
        val gegen = if (a == "EUR") b else if (b == "EUR") a else return null
        return WAEHRUNGS_RANG.indexOf(gegen).let { if (it < 0) WAEHRUNGS_RANG.size else it }
    }

    // „EUR“ zeigt EUR/USD zuerst, dann nach Bedeutung: die Paare mit dem Euro stehen geordnet an der Stelle des
    // ersten Paars, alle anderen Treffer behalten ihre Reihenfolge.
    fun <T> ordneWaehrungen(frage: String, liste: List<T>, symbol: (T) -> String): List<T> {
        val q = frage.trim().uppercase()
        if (q.length != 3 || q.any { it !in 'A'..'Z' }) return liste
        val paare = liste.filter { paarRang(symbol(it)) != null }
        if (paare.size < 2) return liste
        val geordnet = paare.sortedBy { paarRang(symbol(it)) }
        val erste = liste.indexOfFirst { paarRang(symbol(it)) != null }
        val rest = liste.filter { paarRang(symbol(it)) == null }
        return rest.take(erste) + geordnet + rest.drop(erste)
    }

    // ------------------------------------------------------------ Anleihen in der Suche

    class AnleiheFrage(val aussteller: Set<String>, val laufzeit: Int?)

    private val ANLEIHE_WOERTER = setOf(
        "treasury", "treasuries", "anleihe", "anleihen", "staatsanleihe", "staatsanleihen", "bundesanleihe", "bundesanleihen",
        "bond", "bonds", "bund", "bunds",
    )
    private val AUSSTELLER_WOERTER = mapOf(
        "us" to "US", "usa" to "US", "treasury" to "US", "treasuries" to "US",
        "bund" to "DE", "bunds" to "DE", "bundesanleihe" to "DE", "bundesanleihen" to "DE", "de" to "DE", "deutschland" to "DE",
        "eu" to "EU", "euro" to "EU", "euroraum" to "EU",
        "uk" to "GB", "gilt" to "GB", "gilts" to "GB", "grossbritannien" to "GB", "england" to "GB",
    ) + Anleihen.Aussteller.entries.filter { it.zusatz }.flatMap { a ->
        // Landesname deutsch und englisch (nur einteilige Namen), dazu die Waehrung
        listOf(true, false).map { Wertsuche.faltenOhne(a.landName(it)) }.filter { it.isNotEmpty() && ' ' !in it }.map { it to a.code }
    }.toMap()
    private val FUELLWOERTER = setOf("jahre", "jahr", "year", "years", "yr", "government", "staat", "der", "die", "und")

    // Ob die Eingabe nach einer Staatsanleihe fragt („Treasury“, „Bundesanleihe“, „Anleihe“, „US 10Y“), mit Aussteller
    // und Laufzeit, wenn sie genannt sind. Sonst null.
    fun anleiheFrage(frage: String): AnleiheFrage? {
        val w = woerter(frage)
        if (w.isEmpty()) return null
        val jahre = w.mapNotNull { Regex("^(\\d{1,2})y$").find(it)?.groupValues?.get(1)?.toIntOrNull() }.firstOrNull()
            ?: w.mapNotNull { it.toIntOrNull() }.firstOrNull { it in 1..40 }
        val aussteller = w.mapNotNull { AUSSTELLER_WOERTER[it] }.toSet()
        val ausloeser = w.any { it in ANLEIHE_WOERTER } || (w.any { Regex("^\\d{1,2}y$").matches(it) } && aussteller.isNotEmpty())
        if (!ausloeser) return null
        // Jedes Wort muss zur Anleihe gehoeren, sonst ist es ein anderer Name
        val bekannt = w.all { it in ANLEIHE_WOERTER || it in AUSSTELLER_WOERTER || it in FUELLWOERTER || it.toIntOrNull() != null || Regex("^\\d{1,2}y$").matches(it) }
        if (!bekannt) return null
        return AnleiheFrage(aussteller, jahre)
    }

    // ------------------------------------------------------------ Datumsangaben in Marktnamen

    private val MONATE_EN = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    )
    private val DATUM_EN = Regex(
        "\\b(January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept|Sep|Oct|Nov|Dec)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,\\s*(\\d{4}))?\\b",
    )

    // Englische Datumsangaben in einem Markttitel („December 31, 2027“, „Apr 1, 2027“, „March 15“) als deutsches Datum („31.12.2027“, „15.03.“).
    fun datumDeutsch(text: String): String = DATUM_EN.replace(text) { m ->
        val monat = MONATE_EN.indexOfFirst { it.startsWith(m.groupValues[1].lowercase().take(3)) } + 1
        val tag = m.groupValues[2].toInt()
        val jahr = m.groupValues[3]
        "%02d.%02d.".format(tag, monat) + jahr
    }

    // ------------------------------------------------------------ Devisenpaare

    // Waehrung, die ein Paar mit dem Euro als Menge liefert („EURUSD=X“ gibt „USD“); sonst null.
    fun devisenWaehrung(symbol: String): String? {
        val s = symbol.uppercase()
        if (!s.endsWith("=X") || s.length != 8 || !s.startsWith("EUR")) return null
        return s.substring(3, 6).takeIf { w -> w.all { it in 'A'..'Z' } }
    }
}
