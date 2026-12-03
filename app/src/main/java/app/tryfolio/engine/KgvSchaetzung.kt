package app.tryfolio.engine

// Geschaetztes erwartetes KGV, wo Yahoo keines liefert. Nur aus Zahlen, die die App schon hat: Gewinn je Aktie der letzten zwoelf
// Monate, Erwartungen der Analysten (Gewinn je Aktie, Gewinnwachstum, Umsatzwachstum) und die Jahresgewinne. Der erste Weg, der
// eine Zahl ergibt, gilt:
//  1. Erwarteter Gewinn je Aktie laut Analysten: Kurs geteilt durch diesen Gewinn
//  2. Gewinn der letzten zwoelf Monate mal (1 plus erwartetes Gewinnwachstum der Analysten)
//  3. Gewinn der letzten zwoelf Monate mal (1 plus mittleres Wachstum der Jahresgewinne), Median ueber die Jahre
//  4. Umsatz mal (1 plus erwartetes Umsatzwachstum) mal Nettomarge, geteilt durch die Aktienzahl
// Das Wachstum wird auf plus 40 und minus 40 Prozent im Jahr begrenzt (Deckel), das Ergebnis auf ein KGV bis 150. 0 heisst in allen
// Eingaben "keine Angabe". Ein Verlust (Gewinn nicht positiv) ergibt keine Schaetzung.
object KgvSchaetzung {
    enum class Weg { ANALYSTENGEWINN, ANALYSTENWACHSTUM, EIGENER_TREND, UMSATZ_MARGE }

    const val DECKEL = 40.0
    const val MAX_KGV = 150.0

    // Alle Betraege in derselben Waehrung wie der Kurs, Wachstum und Marge in Prozent. jahresGewinne: Nettogewinne der letzten
    // Geschaeftsjahre, aelteste zuerst. wachstumJahr und wachstumFolgejahr: erwartetes Gewinnwachstum der Analysten fuer das laufende
    // und das naechste Geschaeftsjahr.
    class Eingabe(
        val kurs: Double,
        val gewinnJeAktie: Double = 0.0,
        val gewinnErwartet: Double = 0.0,
        val wachstumJahr: Double = 0.0,
        val wachstumFolgejahr: Double = 0.0,
        val jahresGewinne: List<Double> = emptyList(),
        val umsatz: Double = 0.0,
        val umsatzWachstum: Double = 0.0,
        val nettomarge: Double = 0.0,
        val aktien: Double = 0.0,
    )

    // wachstum: das angewandte Wachstum in Prozent (nach dem Deckel), gedeckelt: der Deckel hat gegriffen, jahre: Zahl der
    // Wachstumsraten, aus denen der Median stammt (nur bei Weg EIGENER_TREND)
    class Ergebnis(
        val weg: Weg, val kgv: Double, val kurs: Double, val gewinnJetzt: Double?, val gewinnErwartet: Double,
        val wachstum: Double? = null, val gedeckelt: Boolean = false, val jahre: Int = 0,
        val umsatz: Double? = null, val marge: Double? = null, val aktien: Double? = null,
    )

    private fun deckeln(g: Double): Pair<Double, Boolean> = g.coerceIn(-DECKEL, DECKEL).let { it to (it != g) }

    private fun fertig(weg: Weg, kurs: Double, eps: Double, bau: (Double) -> Ergebnis): Ergebnis? {
        if (!(eps > 0.0) || !eps.isFinite()) return null
        val kgv = kurs / eps
        if (!kgv.isFinite() || kgv <= 0.0 || kgv > MAX_KGV) return null
        return bau(kgv)
    }

    // Median einer Liste
    internal fun median(l: List<Double>): Double {
        val s = l.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    // Wachstumsraten in Prozent zwischen aufeinanderfolgenden Jahren; nur Paare mit positivem Vorjahr
    internal fun wachstumsraten(gewinne: List<Double>): List<Double> =
        gewinne.zipWithNext().filter { it.first > 0.0 && it.second.isFinite() }.map { (a, b) -> (b / a - 1.0) * 100.0 }

    fun schaetzen(e: Eingabe): Ergebnis? {
        if (!(e.kurs > 0.0) || !e.kurs.isFinite()) return null
        val eps = e.gewinnJeAktie.takeIf { it > 0.0 }

        // 1. Gewinn je Aktie laut Analysten
        if (e.gewinnErwartet > 0.0) {
            fertig(Weg.ANALYSTENGEWINN, e.kurs, e.gewinnErwartet) { Ergebnis(Weg.ANALYSTENGEWINN, it, e.kurs, eps, e.gewinnErwartet) }?.let { return it }
        }
        // 2. Gewinnwachstum der Analysten: Mittel aus laufendem und naechstem Geschaeftsjahr, soweit genannt
        val erwartungen = listOf(e.wachstumJahr, e.wachstumFolgejahr).filter { it != 0.0 && it.isFinite() }
        if (eps != null && erwartungen.isNotEmpty()) {
            val (g, d) = deckeln(erwartungen.average())
            val neu = eps * (1.0 + g / 100.0)
            fertig(Weg.ANALYSTENWACHSTUM, e.kurs, neu) { Ergebnis(Weg.ANALYSTENWACHSTUM, it, e.kurs, eps, neu, g, d) }?.let { return it }
        }
        // 3. Eigener Trend: Median der Wachstumsraten der Jahresgewinne, mindestens zwei Raten aus drei Jahren
        if (eps != null) {
            val raten = wachstumsraten(e.jahresGewinne)
            if (raten.size >= 2) {
                val (g, d) = deckeln(median(raten))
                val neu = eps * (1.0 + g / 100.0)
                fertig(Weg.EIGENER_TREND, e.kurs, neu) { Ergebnis(Weg.EIGENER_TREND, it, e.kurs, eps, neu, g, d, raten.size) }?.let { return it }
            }
        }
        // 4. Umsatz mal Marge: nur mit erwartetem Umsatzwachstum, sonst waere es der Gewinn von heute
        if (e.umsatz > 0.0 && e.nettomarge > 0.0 && e.aktien > 0.0 && e.umsatzWachstum != 0.0) {
            val (g, d) = deckeln(e.umsatzWachstum)
            val neu = e.umsatz * (1.0 + g / 100.0) * e.nettomarge / 100.0 / e.aktien
            fertig(Weg.UMSATZ_MARGE, e.kurs, neu) { Ergebnis(Weg.UMSATZ_MARGE, it, e.kurs, eps, neu, g, d, 0, e.umsatz, e.nettomarge, e.aktien) }?.let { return it }
        }
        return null
    }
}
