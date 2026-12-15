package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

// Gompertz-Ueberlebenskurve ab Startalter auf Basis der Destatis-Fernlebenserwartung e65
// (Periodentafel: Maenner 18,0 / Frauen 21,1 / Gemischt 19,55 Jahre ab Alter 65).
// Keine Fremddatei noetig: Modalalter m wird aus e65 und Streuung b bestimmt.
object Lebensdauer {

    enum class Geschlecht { MAENNER, FRAUEN, GEMISCHT }

    const val E65_MAENNER = 18.0
    const val E65_FRAUEN = 21.1
    const val E65_GEMISCHT = 19.55
    const val STREUUNG_B = 9.5
    const val MAX_ALTER = 120

    private val modalAlter: Map<Geschlecht, Double> = Geschlecht.entries.associateWith { g ->
        kalibriereModalAlter(e65(g), STREUUNG_B)
    }

    fun e65(g: Geschlecht): Double = when (g) {
        Geschlecht.MAENNER -> E65_MAENNER
        Geschlecht.FRAUEN -> E65_FRAUEN
        Geschlecht.GEMISCHT -> E65_GEMISCHT
    }

    fun modalAlter(g: Geschlecht): Double = modalAlter.getValue(g)

    // Ueberlebenswahrscheinlichkeit von `startAlter` bis `zielAlter` nach Gompertz:
    // S(x + t | x) = exp(-exp((x - m) / b) * (exp(t / b) - 1))
    private fun ueberlebenMitM(startAlter: Double, zielAlter: Double, m: Double, b: Double): Double {
        if (zielAlter <= startAlter) return 1.0
        val t = zielAlter - startAlter
        val exponent = -exp((startAlter - m) / b) * (exp(t / b) - 1.0)
        return if (exponent < -700.0) 0.0 else exp(exponent).coerceIn(0.0, 1.0)
    }

    // Numerische Integration (Mittelpunktregel, 4 Schritte je Jahr) fuer die verbleibende Lebenserwartung ab `alter`
    private fun erwartungMitM(alter: Double, m: Double, b: Double): Double {
        val schritteProJahr = 4
        val h = 1.0 / schritteProJahr
        val jahre = max(0, MAX_ALTER - alter.toInt())
        var summe = 0.0
        for (i in 0 until jahre * schritteProJahr) {
            val t = (i + 0.5) * h
            summe += ueberlebenMitM(alter, alter + t, m, b) * h
        }
        return summe
    }

    private fun kalibriereModalAlter(zielE65: Double, b: Double): Double {
        var lo = 65.0
        var hi = 115.0
        repeat(50) {
            val mid = (lo + hi) / 2.0
            if (erwartungMitM(65.0, mid, b) < zielE65) lo = mid else hi = mid
        }
        return (lo + hi) / 2.0
    }

    // Wahrscheinlichkeit, ausgehend von `startAlter` das `zielAlter` zu erreichen
    fun ueberleben(startAlter: Int, zielAlter: Int, geschlecht: Geschlecht): Double =
        ueberlebenMitM(startAlter.toDouble(), zielAlter.toDouble(), modalAlter(geschlecht), STREUUNG_B)

    // Wahrscheinlichkeit, im Jahr `jahrIndex` (ab 0, also zwischen startAlter + jahrIndex und startAlter + jahrIndex + 1) zu sterben,
    // bedingt auf Leben zu `startAlter`
    fun sterbewahrscheinlichkeitImJahr(startAlter: Int, jahrIndex: Int, geschlecht: Geschlecht): Double {
        if (jahrIndex < 0) return 0.0
        val s0 = ueberleben(startAlter, startAlter + jahrIndex, geschlecht)
        val s1 = ueberleben(startAlter, startAlter + jahrIndex + 1, geschlecht)
        return max(0.0, s0 - s1)
    }

    // Verbleibende Lebenserwartung ab `alter` in Jahren
    fun restLebenserwartung(alter: Int, geschlecht: Geschlecht): Double =
        erwartungMitM(alter.toDouble(), modalAlter(geschlecht), STREUUNG_B)

    // Sterbewahrscheinlichkeits-gewichtete Erfolgsquote:
    // reichtJeJahr[k] ist der Anteil der Verlaeufe, in denen das Geld mindestens bis Ende Jahr k + 1 reicht.
    // Wer im Jahr k stirbt, braucht nur, dass das Geld bis Jahr k + 1 reicht; wer ueber das Planungsende hinaus lebt,
    // wird mit dem Endwert reichtJeJahr.last() gewichtet.
    fun sterbegewichteteQuote(reichtJeJahr: DoubleArray, startAlter: Int, geschlecht: Geschlecht): Double {
        if (reichtJeJahr.isEmpty()) return 0.0
        val n = reichtJeJahr.size
        var gewichteteSumme = 0.0
        for (k in 0 until n) {
            val d = sterbewahrscheinlichkeitImJahr(startAlter, k, geschlecht)
            gewichteteSumme += d * reichtJeJahr[k].coerceIn(0.0, 1.0)
        }
        val ueberlebtEnde = ueberleben(startAlter, startAlter + n, geschlecht)
        gewichteteSumme += ueberlebtEnde * reichtJeJahr[n - 1].coerceIn(0.0, 1.0)
        return min(1.0, max(0.0, gewichteteSumme))
    }
}
