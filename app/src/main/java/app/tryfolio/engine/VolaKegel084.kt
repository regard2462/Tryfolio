package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Options-Volatilitaetskegel (Volatility Cone, 0.84): annualisierte realisierte Volatilitaet aus taeglichen
// Schlusskursen (Log-Renditen, Faktor sqrt(252)) ueber die Fenster 10, 20, 30, 60, 90 und 126 Handelstage.
// Je Fenster werden Minimum, 25.-Perzentil, Median, 75.-Perzentil, Maximum und aktueller Wert berechnet und
// mit der aktuellen ATM-IV verglichen. Reine Rechnung ohne Netz.
object VolaKegel084 {

    val FENSTER = listOf(10, 20, 30, 60, 90, 126)
    private const val HANDELSTAGE_JAHR = 252.0
    private const val KALENDERTAGE_JAHR = 365.0

    enum class Lage { NIEDRIG, NORMAL, HOCH }

    // Ein Fenster des Volatilitaetskegels; alle Volatilitaeten als Dezimalzahl (0.25 = 25 Prozent).
    data class Band(
        val fenster: Int,
        val min: Double,
        val p25: Double,
        val median: Double,
        val p75: Double,
        val max: Double,
        val aktuell: Double,
        val iv: Double? = null,
        val beobachtungen: Int = 0,
    ) {
        fun lage(wert: Double): Lage = when {
            wert < p25 -> Lage.NIEDRIG
            wert > p75 -> Lage.HOCH
            else -> Lage.NORMAL
        }
    }

    data class Ergebnis(
        val baender: List<Band>,
        val tageBasis: Int,
        val atmIv30: Double?,
        val einstufung: Lage?,
    )

    // Berechnet den Volatilitaetskegel aus taeglichen Schlusskursen.
    // atmIv30: aktuelle 30-Tage-ATM-IV (optional).
    // ivStruktur: Liste von (Kalendertage bis Verfall, ATM-IV) aus der Optionskette (optional).
    // Gibt null zurueck, wenn weniger als zwei Fenster berechnet werden koennen.
    fun berechnen(
        dailyCloses: List<Double>,
        atmIv30: Double? = null,
        ivStruktur: List<Pair<Int, Double>> = emptyList(),
    ): Ergebnis? {
        val gueltig = dailyCloses.filter { it.isFinite() && it > 0.0 }
        if (gueltig.size < 21) return null
        val renditen = DoubleArray(gueltig.size - 1) { i -> ln(gueltig[i + 1] / gueltig[i]) }
        val sauberStruktur = ivStruktur
            .filter { (t, iv) -> t >= 2 && iv.isFinite() && iv in 0.01..5.0 }
            .sortedBy { it.first }
        val sauberIv30 = atmIv30?.takeIf { it.isFinite() && it in 0.01..5.0 }
        val jahresFaktor = sqrt(HANDELSTAGE_JAHR)

        val baender = ArrayList<Band>()
        for (w in FENSTER) {
            if (renditen.size < w) continue
            val anzahl = renditen.size - w + 1
            val werte = DoubleArray(anzahl)
            for (start in 0 until anzahl) {
                var sum = 0.0
                for (j in start until start + w) sum += renditen[j]
                val mittel = sum / w
                var sq = 0.0
                for (j in start until start + w) {
                    val d = renditen[j] - mittel
                    sq += d * d
                }
                val std = sqrt((sq / (w - 1)).coerceAtLeast(0.0))
                werte[start] = std * jahresFaktor
            }
            val aktuell = werte[anzahl - 1]
            val sortiert = werte.sorted()
            val iv = ivFuerFenster(w, sauberStruktur, sauberIv30)
            baender.add(
                Band(
                    fenster = w,
                    min = sortiert.first(),
                    p25 = perzentil(sortiert, 0.25),
                    median = perzentil(sortiert, 0.50),
                    p75 = perzentil(sortiert, 0.75),
                    max = sortiert.last(),
                    aktuell = aktuell,
                    iv = iv,
                    beobachtungen = anzahl,
                ),
            )
        }
        if (baender.size < 2) return null

        val referenz = baender.firstOrNull { it.fenster == 20 } ?: baender.firstOrNull { it.fenster == 30 } ?: baender.first()
        val vergleichswert = referenz.iv ?: sauberIv30
        val einstufung = vergleichswert?.let { referenz.lage(it) }

        return Ergebnis(
            baender = baender,
            tageBasis = gueltig.size,
            atmIv30 = sauberIv30,
            einstufung = einstufung,
        )
    }

    // Lineare Perzentil-Interpolation ueber eine aufsteigend sortierte Liste.
    internal fun perzentil(sortiert: List<Double>, p: Double): Double {
        if (sortiert.isEmpty()) return 0.0
        if (sortiert.size == 1) return sortiert[0]
        val pos = p.coerceIn(0.0, 1.0) * (sortiert.size - 1)
        val lo = floor(pos).toInt()
        val hi = ceil(pos).toInt()
        return if (lo == hi) sortiert[lo] else sortiert[lo] + (sortiert[hi] - sortiert[lo]) * (pos - lo)
    }

    // Interpoliert die ATM-IV fuer ein Handelsfenster w (umgerechnet in Kalendertage) linear in der Gesamtvarianz.
    private fun ivFuerFenster(w: Int, struktur: List<Pair<Int, Double>>, iv30: Double?): Double? {
        val zielTage = (w * KALENDERTAGE_JAHR / HANDELSTAGE_JAHR).roundToInt()
        if (struktur.isNotEmpty()) {
            val unter = struktur.filter { it.first <= zielTage }.maxByOrNull { it.first }
            val ueber = struktur.filter { it.first >= zielTage }.minByOrNull { it.first }
            if (unter != null && ueber != null) {
                if (unter.first == ueber.first) return unter.second
                val wa = unter.second * unter.second * unter.first
                val wb = ueber.second * ueber.second * ueber.first
                val varGesamt = wa + (wb - wa) * (zielTage - unter.first).toDouble() / (ueber.first - unter.first)
                return sqrt((varGesamt / zielTage).coerceAtLeast(0.0))
            }
            val naechster = struktur.minByOrNull { abs(it.first - zielTage) }
            val toleranz = maxOf(10, (zielTage * 0.25).roundToInt())
            if (naechster != null && abs(naechster.first - zielTage) <= toleranz) {
                return naechster.second
            }
        }
        // 20 Handelstage entsprechen rund 30 Kalendertagen (IV30)
        return if (w == 20) iv30 else null
    }
}
