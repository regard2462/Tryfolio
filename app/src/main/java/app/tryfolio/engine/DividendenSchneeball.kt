package app.tryfolio.engine

import kotlin.math.min
import kotlin.math.pow

// [0.88] Dividenden in 5, 10 und 20 Jahren: Fortschreibung der erwarteten Jahresdividende je Wert mit seinem Dividendenwachstum.
// Reine Rechnung, keine Kursprognose. Annahmen, die die Anzeige offen nennt:
//  - Wachstum je Wert wie in den letzten Jahren (wachstum, Prozent im Jahr), nach oben auf WACHSTUM_MAX begrenzt, nach unten auf
//    WACHSTUM_MIN. Liegt die Ausschuettungsquote ueber QUOTE_HOCH, waechst die Dividende nicht schneller als der Gewinn
//    (Gewinnwachstum), ohne Angabe dazu gar nicht.
//  - Mit Wiederanlage: der nach Steuern angelegte Anteil der Dividende (anlageAnteil) kauft Stuecke desselben Werts zu einem Kurs,
//    der wie die Dividende waechst (die Rendite auf den Kurs bleibt gleich). Ohne Wiederanlage bleibt die Stueckzahl.
//  - Alle Betraege vor Steuern (wie die Renditezeilen im Dividendenkalender); die Rendite bezieht sich auf den heutigen Kaufpreis.
object DividendenSchneeball {

    const val WACHSTUM_MAX = 15.0
    const val WACHSTUM_MIN = -10.0
    const val QUOTE_HOCH = 80.0

    // jahresDividende: erwartete Dividende der naechsten zwoelf Monate (Bestand, brutto). wert: heutiger Marktwert des Bestands.
    // wachstum, quote, gewinnWachstum in Prozent, null bei fehlender Angabe.
    class Wert(
        val jahresDividende: Double, val wert: Double, val wachstum: Double?, val quote: Double?, val gewinnWachstum: Double?,
    )

    // Wachstum im Jahr in Prozent nach den Regeln oben; zweiter Teil: ob eine Regel es begrenzt hat
    fun wachstumGedeckelt(wachstum: Double?, quote: Double?, gewinnWachstum: Double?): Pair<Double, Boolean> {
        val roh = wachstum?.takeIf { it.isFinite() } ?: 0.0
        var g = roh.coerceIn(WACHSTUM_MIN, WACHSTUM_MAX)
        if (quote != null && quote.isFinite() && quote > QUOTE_HOCH) {
            val grenze = gewinnWachstum?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            g = min(g, grenze)
        }
        return g to (g != roh)
    }

    // Jahresdividende des zwoelf-Monats-Fensters, das n Jahre nach heute beginnt (n = 0: die erwartete Dividende heute)
    class Punkt(val jahre: Int, val ohneWiederanlage: Double, val mitWiederanlage: Double)

    class Ergebnis(val punkte: List<Punkt>, val heute: Double, val begrenzt: Int, val werte: Int)

    // anlageAnteil: Anteil der Brutto-Dividende, der wieder angelegt wird (Netto durch Brutto, 1 ohne Steuer)
    fun rechnen(werte: List<Wert>, jahre: List<Int>, anlageAnteil: Double = 1.0): Ergebnis? {
        val ok = werte.filter { it.jahresDividende > 0.0 && it.jahresDividende.isFinite() }
        if (ok.isEmpty()) return null
        val f = anlageAnteil.coerceIn(0.0, 1.0)
        var begrenzt = 0
        val je = ok.map { w ->
            val (g, b) = wachstumGedeckelt(w.wachstum, w.quote, w.gewinnWachstum)
            if (b) begrenzt++
            g / 100.0 to w
        }
        val punkte = jahre.map { n ->
            var ohne = 0.0
            var mit = 0.0
            for ((g, w) in je) {
                val wachs = (1.0 + g).pow(n)
                ohne += w.jahresDividende * wachs
                // Rendite auf den mitwachsenden Kurs bleibt y0: Stueckzahl mal (1 + f * y0 / (1 + g)) je Jahr
                val y0 = if (w.wert > 0.0) w.jahresDividende / w.wert else 0.0
                val stueck = (1.0 + f * y0 / (1.0 + g)).pow(n)
                mit += w.jahresDividende * wachs * stueck
            }
            Punkt(n, ohne, mit)
        }
        return Ergebnis(punkte, ok.sumOf { it.jahresDividende }, begrenzt, ok.size)
    }

    // Rendite auf den heutigen Kaufpreis in Prozent; null ohne Kaufpreis
    fun renditeAufKaufpreis(dividende: Double, kaufpreis: Double): Double? =
        if (kaufpreis > 0.0 && dividende.isFinite()) dividende / kaufpreis * 100.0 else null
}
