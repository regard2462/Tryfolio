package app.tryfolio.engine

import kotlin.math.pow

// Margin-Backtest (0.88): Ein Korb auf Kredit, Tag fuer Tag gerechnet. Modellrechnung, historisch und hypothetisch.
// Herleitung. Eigenkapital E, Vermoegen A (Wert der Wertpapiere), Kredit D, also A = E + D. Mit Hebel L und Startkapital 1 ist
// A = L und D = L - 1. Die Deckung ist q = E / A. Sinkt sie unter die Mindestdeckung m, kommt der Margin-Call.
//   Je Tag zwischen zwei Kurstagen mit g Kalendertagen: A waechst mit der Rendite des Korbs, D waechst um den Kreditzins:
//   D = D x (1 + (Zins + Aufschlag) x g / 360). Das Eigenkapital ist der Rest E = A - D.
//   Schwelle ohne Zinsen: q < m  <=>  (A - D) / A < m  <=>  A < D / (1 - m). Mit A = L x B (B = Korb seit Einstieg, 1 am Start)
//   und D = L - 1 folgt B < (L - 1) / (L x (1 - m)). Der Rueckgang vom Einstieg bis zum Call ist deshalb
//   1 - (L - 1) / (L x (1 - m)). Mit Zinsen steigt D und die Schwelle rueckt hoch: B* = D / (L x (1 - m)).
//   Ausgleich: Zahlt man x ein und tilgt damit den Kredit, gilt (E + x) / A = m, also x = m x A - E.
//   Zwangsverkauf: Verkauft der Broker s und tilgt damit den Kredit, bleibt E gleich, A und D sinken um s, und E / (A - s) = m
//   gilt bei s = A - E / m. Daraus folgt s = x / m: Der Verkauf ist das 1 / m-Fache des Nachschusses.
//   Totalverlust: Ist A <= D (E <= 0), reicht das Vermoegen nicht mehr fuer den Kredit. Das Eigenkapital ist verloren und die
//   Rechnung endet; ein Fehlbetrag ueber das Eigenkapital hinaus wird ausgewiesen, aber nicht weitergerechnet.
// Annahmen: Der Korb behaelt seine Stuecke (Index des Portfolio-Backtests mit der gewaehlten Umschichtregel, ohne Sparrate), der
// Zwangsverkauf trifft den Korb anteilig zum Schlusskurs ohne Kosten und Steuern und stellt die Deckung genau auf m. Der Zins
// kommt aus der Zinsreihe der Waehrung; Tagzaehlung wie im Hebel-Simulator: Kalendertage durch 360.
object MarginBacktest {

    private const val TAG = 86_400_000L
    private const val JAHR_TAGE = 365.25
    private const val EPS = 1e-12

    // Mindestdeckung in Prozent (Regler)
    const val DECKUNG_MIN = 5
    const val DECKUNG_MAX = 90
    const val DECKUNG_SCHRITT = 5
    const val DECKUNG_STANDARD = 25

    val HEBEL = listOf(1.0, 1.5, 2.0, 2.5, 3.0)
    const val HEBEL_STANDARD = 2.0

    // Weniger Kurstage ergeben keine Aussage
    const val MIN_PUNKTE = 21

    // Deckung am Start ohne Zinsen: 1 / L. Liegt die Mindestdeckung darueber, ist das Konto schon am ersten Tag unterdeckt.
    fun startDeckung(hebel: Double): Double = 1.0 / hebel

    fun startUnterdeckt(hebel: Double, deckung: Double): Boolean = hebel > 1.0 && deckung * hebel > 1.0 + EPS

    // Rueckgang des Korbs vom Einstieg bis zum Margin-Call, vor Zinsen, als Anteil (0,3333 = 33,3 Prozent). Null ohne Kredit (Hebel 1
    // und darunter) und bei einem Konto, das schon am Start unter der Mindestdeckung liegt.
    fun rueckgangBisCall(hebel: Double, deckung: Double): Double? {
        if (!(hebel > 1.0) || !(deckung > 0.0) || deckung >= 1.0) return null
        if (startUnterdeckt(hebel, deckung)) return null
        return 1.0 - (hebel - 1.0) / (hebel * (1.0 - deckung))
    }

    // Korbstand (1 am Start), unter dem bei Kredit d (in Einheiten des Startkapitals) der Call kommt: D / (L x (1 - m))
    fun callSchwelle(hebel: Double, deckung: Double, kredit: Double): Double = kredit / (hebel * (1.0 - deckung))

    // Nachschuss, mit dem die Deckung wieder m erreicht (Einzahlung tilgt Kredit)
    fun ausgleich(vermoegen: Double, eigen: Double, deckung: Double): Double = maxOf(0.0, deckung * vermoegen - eigen)

    // Verkauf, nach dem die Deckung wieder m erreicht (Erloes tilgt Kredit)
    fun zwangsverkauf(vermoegen: Double, eigen: Double, deckung: Double): Double = maxOf(0.0, vermoegen - eigen / deckung)

    // reihe: Zeitpunkt (ms) und Stand des Korbs (nur das Verhaeltnis zaehlt, etwa der zeitgewichtete Index), aufsteigend.
    // zinsreihe: Tag seit 1970 und Zins in Prozent pro Jahr, aufsteigend; leer = zinsFest gilt durchgehend.
    // aufschlag: Zuschlag des Brokers in Prozent pro Jahr. start: Startkapital (Eigenkapital) in Geld, die Betraege der Ausgabe
    // stehen in derselben Einheit.
    class Eingabe(
        val reihe: List<Pair<Long, Double>>, val hebel: Double, val deckung: Double, val start: Double = 1.0,
        val zinsreihe: List<Pair<Long, Double>> = emptyList(), val zinsFest: Double = HebelSimulator.ZINS_ANNAHME,
        val aufschlag: Double = HebelSimulator.AUFSCHLAG_STANDARD,
    )

    // Ein Margin-Call. verhaeltnis: Deckung vor der Abhilfe. korbSeitStart: Veraenderung des Korbs seit dem Einstieg (-0,4 = minus 40 %).
    // ausgleich und verkauf: beide Abhilfen derselben Lage. totalverlust: Das Vermoegen deckt den Kredit nicht mehr, dann gibt es
    // nur noch den Fehlbetrag (Kredit minus Vermoegen).
    class Call(
        val zeit: Long, val verhaeltnis: Double, val korbSeitStart: Double, val vermoegen: Double, val kredit: Double, val eigen: Double,
        val ausgleich: Double, val verkauf: Double, val totalverlust: Boolean, val fehlbetrag: Double,
    )

    class Ergebnis(
        val hebel: Double, val deckung: Double,
        // Zeitpunkte und Eigenkapital je Tag (Start = Startkapital); nach einem Totalverlust 0
        val zeiten: LongArray, val eigenkapital: DoubleArray,
        val calls: List<Call>,
        val totalverlustAm: Long?,
        // Summe der verkauften Betraege und der gezahlten Zinsen
        val verkauftGesamt: Double, val zinsenGesamt: Double,
        // Tiefste Deckung vor einer Abhilfe (1 ohne Kredit)
        val tiefsteDeckung: Double,
        val rendite: Double, val jahre: Double,
        // Rendite pro Jahr, null unter einem Jahr
        val cagr: Double?,
        val sharpe: Double?,
        // Groesster Rueckgang des Eigenkapitals vom Hoch, negativ (-0,35 = minus 35 Prozent)
        val rueckgang: Double,
        // Rueckgang des Korbs vom Einstieg bis zum Call und Mindestdeckung, vor Zinsen
        val schwelle: Double?,
        // Mittlerer Kreditzins (ohne Aufschlag) im Zeitraum, Prozent pro Jahr
        val zinsMittel: Double,
    ) {
        val ersterCall: Call? get() = calls.firstOrNull()
        val endwert: Double get() = eigenkapital.last()
    }

    private fun tag(t: Long): Long = Math.floorDiv(t, TAG)

    private fun zinsAm(reihe: List<Pair<Long, Double>>, fest: Double, tag: Long): Double {
        if (reihe.isEmpty()) return fest
        val i = reihe.binarySearchBy(tag) { it.first }.let { if (it >= 0) it else -it - 2 }
        return reihe[i.coerceAtLeast(0)].second
    }

    // Ein Kurs je Kalendertag, nur positive Kurse
    private fun bereinigt(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> =
        Risiko.taeglich(reihe.filter { it.second.isFinite() && it.second > 0.0 })

    // Null bei zu kurzer Reihe, ungueltigem Hebel (unter 1) oder ungueltiger Deckung (nicht zwischen 0 und 1) oder einem Konto,
    // das schon am Start unter der Mindestdeckung liegt.
    fun rechnen(e: Eingabe): Ergebnis? {
        val p = bereinigt(e.reihe)
        if (p.size < MIN_PUNKTE || !e.hebel.isFinite() || e.hebel < 1.0) return null
        if (!(e.deckung > 0.0) || e.deckung >= 1.0 || !(e.start > 0.0) || startUnterdeckt(e.hebel, e.deckung)) return null
        val jahre = (p.last().first - p.first().first) / (JAHR_TAGE * TAG)
        if (!(jahre > 0.0)) return null
        val n = p.size
        val eigenReihe = DoubleArray(n)
        var vermoegen = e.hebel * e.start
        var kredit = (e.hebel - 1.0) * e.start
        var korb = 1.0
        eigenReihe[0] = e.start
        var tiefste = 1.0 / e.hebel
        var verkauft = 0.0
        var zinsen = 0.0
        var zinsSumme = 0.0
        var verloren: Long? = null
        val calls = ArrayList<Call>()
        for (i in 1 until n) {
            if (verloren != null) { eigenReihe[i] = 0.0; continue }
            val g = (tag(p[i].first) - tag(p[i - 1].first)).coerceAtLeast(1L).toDouble()
            val basis = zinsAm(e.zinsreihe, e.zinsFest, tag(p[i - 1].first))
            zinsSumme += basis
            val faktor = p[i].second / p[i - 1].second
            korb *= faktor
            vermoegen *= faktor
            if (kredit > 0.0) {
                val z = kredit * (basis + e.aufschlag) / 100.0 * g / HebelSimulator.ZINS_TAGE
                kredit += z
                zinsen += z
            }
            val eigen = vermoegen - kredit
            if (kredit > 0.0 && eigen <= 0.0) {
                // Das Vermoegen deckt den Kredit nicht mehr: Totalverlust, das Eigenkapital ist weg
                calls += Call(p[i].first, 0.0, korb - 1.0, vermoegen, kredit, eigen, ausgleich(vermoegen, eigen, e.deckung), vermoegen, true, kredit - vermoegen)
                verkauft += vermoegen
                verloren = p[i].first
                tiefste = 0.0
                eigenReihe[i] = 0.0
                vermoegen = 0.0
                kredit = 0.0
                continue
            }
            val q = if (vermoegen > 0.0) eigen / vermoegen else 1.0
            if (kredit > 0.0) tiefste = minOf(tiefste, q)
            if (kredit > 0.0 && q < e.deckung - EPS) {
                val x = ausgleich(vermoegen, eigen, e.deckung)
                val s = zwangsverkauf(vermoegen, eigen, e.deckung)
                calls += Call(p[i].first, q, korb - 1.0, vermoegen, kredit, eigen, x, s, false, 0.0)
                // Der Erloes tilgt den Kredit, das Eigenkapital bleibt
                vermoegen -= s
                kredit -= s
                verkauft += s
            }
            eigenReihe[i] = vermoegen - kredit
        }
        val zeiten = LongArray(n) { p[it].first }
        val endwert = eigenReihe.last()
        val gesamt = endwert / e.start - 1.0
        val cagr = if (jahre >= 0.95) (if (endwert <= 0.0) -1.0 else (endwert / e.start).pow(1.0 / jahre) - 1.0) else null
        val zinsMittel = zinsSumme / (n - 1)
        // Sharpe: Rendite des Eigenkapitals ueber dem Zins auf Bargeld (Zinsreihe ohne Aufschlag)
        val reiheEigen = List(n) { zeiten[it] to eigenReihe[it] }
        val sharpe = Risiko.kennzahlen(reiheEigen, zinsMittel / 100.0)?.sharpe
        return Ergebnis(
            hebel = e.hebel, deckung = e.deckung, zeiten = zeiten, eigenkapital = eigenReihe, calls = calls, totalverlustAm = verloren,
            verkauftGesamt = verkauft, zinsenGesamt = zinsen, tiefsteDeckung = tiefste, rendite = gesamt, jahre = jahre, cagr = cagr,
            sharpe = sharpe, rueckgang = PortfolioBacktest.rueckgang(reiheEigen)?.tiefe ?: 0.0,
            schwelle = rueckgangBisCall(e.hebel, e.deckung), zinsMittel = zinsMittel,
        )
    }
}
