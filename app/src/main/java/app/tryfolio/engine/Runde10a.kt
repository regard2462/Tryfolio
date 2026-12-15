package app.tryfolio.engine

import java.time.LocalDate
import java.time.ZoneOffset

// Reine Rechnung der Korrekturen aus Runde 10, Teil a (Wertpapierseite, erweiterter Chart, Rohstoffe, Copytrading, News).
// Ohne Oberflaeche, damit sie ohne Netz und Geraet testbar ist.
object Runde10a {

    // Datum JJJJ-MM-TT als Mittag UTC (so bleibt der Kalendertag in jeder Zeitzone gleich); auch vor 1970. Null bei unlesbarem Datum.
    fun isoTagMittag(iso: String): Long? =
        runCatching { LocalDate.parse(iso.trim()).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()

    // Suchbegriffe fuer Meldungen zu einer Kryptowaehrung: Name ohne Waehrungszusatz (Bitcoin USD, Bitcoin) und das
    // Kuerzel mit Dollarzeichen (BTC aus BTC-USD). Yahoo liefert unter dem Kuerzel auch Devisenmeldungen.
    fun kryptoBegriffe(name: String, symbol: String): List<String> {
        val basis = name.replace(Regex("(?i)\\s*[-/]?\\s*(usd|eur|usdt|chf|gbp)\\s*$"), "").trim()
        val kuerzel = symbol.substringBefore('-').substringBefore('/').uppercase()
        return listOfNotNull(
            basis.takeIf { it.length >= 3 },
            ("$" + kuerzel).takeIf { kuerzel.length >= 3 && kuerzel.all { c -> c.isLetter() } },
        ).distinct()
    }

    // Linien eines Indikators unter dem Chart, die einen Namen bekommen: Nummer der Linie im Ergebnis und Textschluessel
    private val UNTEN: Map<String, List<Pair<Int, String>>> = mapOf(
        "adx" to listOf(0 to "ind.adx", 1 to "ind.plusDi", 2 to "ind.minusDi"),
        "aroon" to listOf(0 to "ind.aroonAuf", 1 to "ind.aroonAb"),
        "macd" to listOf(1 to "ind.macd", 2 to "ind.signal"),
        "stoch" to listOf(0 to "ind.stochK", 1 to "ind.stochD"),
    )

    // Linien eines Indikators auf dem Kurschart, die einzeln benannt werden (die uebrigen tragen den Namen des Indikators)
    private val KURS: Map<String, List<Pair<Int, String>>> = mapOf(
        "ichimoku" to listOf(0 to "ind.tenkan", 1 to "ind.kijun", 2 to "ind.spanA", 3 to "ind.spanB"),
    )

    // Ein Handelsplatz, dessen letzter Kurs mehr als drei Tage hinter dem frischesten Platz liegt (Platz ohne Handel oder ohne Abruf)
    fun veraltet(zeit: Long, neuste: Long): Boolean = zeit > 0 && neuste > 0 && neuste - zeit > 3L * 86_400_000L

    // Aenderung einer Kachel der Heatmap: ohne Kurs null. Ein Kurs genau auf dem Schluss von gestern, dessen Boersenzeit unbekannt
    // oder aelter als anderthalb Tage ist, ist kein Handel von heute (Platzhalter), sondern "kein Kurs" und kein "0,0 %".
    fun heatAenderung(q: app.tryfolio.data.Quote?, jetzt: Long = System.currentTimeMillis()): Double? {
        if (q == null || q.prevClose <= 0) return null
        val p = q.sitzungPct
        if (p == 0.0 && (q.marketTime <= 0L || jetzt - q.marketTime > 36L * 3_600_000L)) return null
        // Vor der Eroeffnung ohne Schluss davor (die Aenderung ist dann nur der Platzhalter 0): kein Kurs von heute, kein "0,0 %"
        if (p == 0.0 && (q.marketState.equals("PRE", true) || q.marketState.equals("PREPRE", true))) return null
        // Ohne Handel heute (kein Umsatz, oder Hoch und Tief gleich, weil nur ein Preis da ist) ist 0,0 % der Platzhalter, nicht eine Bewegung:
        // dieselbe Aktie stand so mit 0,0 % in einer Karte und +2,3 % in der anderen (Samsung)
        if (p == 0.0 && (q.volume <= 0.0 || (q.dayHigh > 0.0 && q.dayHigh == q.dayLow))) return null
        return p
    }

    private val THESAURIEREND = Regex("(?i)\\b(acc|accumulating|accumulation|thesaurierend|thes)\\b")

    // Ob der Name eines Fonds einen thesaurierenden ETF ausweist (Acc, Accumulating, thesaurierend)
    fun thesauriert(name: String): Boolean = THESAURIEREND.containsMatchIn(name)

    // Abstand des Modellwerts zum Kurs, bezogen auf den Kurs, aus der Sicherheitsmarge (Wert minus Kurs, geteilt durch den Wert):
    // Marge -1,66 heisst Kurs = 2,66 mal Wert, der Wert liegt 62 % unter dem Kurs. Null bei Marge ab 1.
    fun wertGegenKurs(marge: Double): Double? = if (marge.isFinite() && marge < 1.0) marge / (1.0 - marge) else null

    // Obere Kante zweier Beschriftungen am rechten Rand eines Diagramms: jede mittig zu ihrem Linienende (mitteA, mitteB), die
    // Hoehen hA und hB. Beruehren sie sich, ruecken sie um ihre gemeinsame Mitte auseinander (mit Abstand luecke); danach bleibt
    // das Paar im Bild (hoehe), ohne dass sich beide beim Anstossen am Rand wieder ueberlagern.
    fun beschriftungOrte(mitteA: Float, hA: Float, mitteB: Float, hB: Float, hoehe: Float, luecke: Float): Pair<Float, Float> {
        val aOben = mitteA <= mitteB
        val h1 = if (aOben) hA else hB
        val h2 = if (aOben) hB else hA
        var y1 = (if (aOben) mitteA else mitteB) - h1 / 2
        var y2 = (if (aOben) mitteB else mitteA) - h2 / 2
        if (y2 < y1 + h1 + luecke) {
            val gesamt = h1 + luecke + h2
            val mitte = ((y1 + h1 / 2) + (y2 + h2 / 2)) / 2
            y1 = mitte - gesamt / 2
            y2 = y1 + h1 + luecke
        }
        val ende = y2 + h2
        if (ende > hoehe) { val d = ende - hoehe; y1 -= d; y2 -= d }
        if (y1 < 0f) { y2 -= y1; y1 = 0f }
        return if (aOben) y1 to y2 else y2 to y1
    }

    // Abkuerzungen in den Namen von Optionsstrategie-Fonds der Meldungen (Opt Incm Strtgy), die ausgeschrieben werden
    private val FONDS = mapOf("OPT" to "Option", "OPTN" to "Option", "INCM" to "Income", "STRTGY" to "Strategy", "STRG" to "Strategy")

    fun fondsAbkuerzungen(name: String): String = name.split(' ').joinToString(" ") { w -> FONDS[w.uppercase().trimEnd('.')] ?: w }

    // Name einer Quelle ohne den Anbieter vorn, wenn die Gruppe ihn schon als Ueberschrift traegt:
    // "tagesschau.de / Maerkte" unter "tagesschau" wird "Maerkte".
    fun ohneAnbieter(name: String, gruppe: String): String {
        val i = name.indexOf(" / ")
        if (i <= 0) return name
        val vor = name.substring(0, i).lowercase().removeSuffix(".de").removeSuffix(".com")
        val g = gruppe.lowercase()
        return if (g.isNotBlank() && (vor == g || vor.startsWith(g) || g.startsWith(vor))) name.substring(i + 3) else name
    }

    // Bewegte sich ein Wert deutlich staerker als sein Markt (mehr als anderthalbmal plus ein halber Prozentpunkt)?
    fun staerkerAlsMarkt(prozent: Double, markt: Double): Boolean = kotlin.math.abs(prozent) > kotlin.math.abs(markt) * 1.5 + 0.5

    fun untenNamen(key: String): List<Pair<Int, String>>? = UNTEN[key]

    fun kursNamen(key: String): List<Pair<Int, String>>? = KURS[key]
}
