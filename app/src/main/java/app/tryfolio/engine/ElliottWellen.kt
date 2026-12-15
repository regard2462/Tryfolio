package app.tryfolio.engine

import kotlin.math.abs

// Wellenzaehlung im erweiterten Chart: Der Nutzer setzt die Punkte selbst, die App zaehlt nichts. Hier steht nur die
// Rechnung: Einrasten auf Hoch oder Tief, Hilfslinien nach Fibonacci-Verhaeltnissen und die drei Grundregeln des Impulses.
// Punkte: 0 bis 5 (Impuls), dann A, B, C. Ein Punkt ist Zeit und Kurs, die Rechnung nutzt nur die Kurse.
object ElliottWellen {
    const val PUNKTE_MAX = 9

    // Ein Impuls hat die Punkte 0 bis 5, danach folgen A, B und C.
    const val IMPULS_PUNKTE = 6

    private val MARKEN = listOf("0", "1", "2", "3", "4", "5", "A", "B", "C")

    fun marke(index: Int): String = MARKEN.getOrElse(index) { "" }

    // Alle Punkte der Zeichnung in der Reihenfolge des Setzens.
    fun punkte(z: Zeichnung): List<ZeichenPunkt> = listOf(ZeichenPunkt(z.t1, z.p1)) + z.punkte

    // Mindestens zwei Punkte, hoechstens neun, alle mit Zeit und endlichem Kurs.
    fun gueltig(z: Zeichnung): Boolean {
        val alle = punkte(z)
        return alle.size in 2..PUNKTE_MAX && alle.all { it.t > 0 && it.p.isFinite() }
    }

    fun bauen(punkte: List<ZeichenPunkt>): Zeichnung =
        Zeichnung(ChartZeichnungen.ELLIOTT, punkte.first().t, punkte.first().p, punkte = punkte.drop(1))

    // Die Zeichnung ohne ihren letzten Punkt, null wenn weniger als zwei Punkte blieben.
    fun ohneLetzten(z: Zeichnung): Zeichnung? = punkte(z).dropLast(1).takeIf { it.size >= 2 }?.let { bauen(it) }

    // Kurs, auf den ein Tipp einrastet: das Hoch oder das Tief der Kerze, je nachdem, was dem angetippten Kurs naeher liegt.
    // Bei einer Linie (nur Schlusskurse) ist es der Schluss.
    fun einrasten(hoch: Double, tief: Double, schluss: Double, tipp: Double, nurSchluss: Boolean): Double =
        if (nurSchluss) schluss else if (abs(tipp - hoch) <= abs(tipp - tief)) hoch else tief

    // Eine Hilfslinie: Welle, fuer die sie gilt, Anteil (0,5 = 50 Prozent) und Kurs.
    data class Hilfslinie(val welle: Int, val anteil: Double, val kurs: Double)

    // Linien der naechsten Welle, passend zum Stand der Zaehlung (kurse: bisher gesetzte Punkte):
    //  nach Punkt 1: Ruecksetzer von Welle 2 mit 50 und 61,8 Prozent von Welle 1
    //  nach Punkt 2: Welle 3 mit 161,8 Prozent von Welle 1, ab Punkt 2
    //  nach Punkt 3: Ruecksetzer von Welle 4 mit 23,6 und 38,2 Prozent von Welle 3
    //  nach Punkt 4: Welle 5 mit 61,8 und 100 Prozent von Welle 1, ab Punkt 4
    // Danach und bei weniger als zwei Punkten keine.
    fun hilfslinien(kurse: List<Double>): List<Hilfslinie> {
        if (kurse.size < 2 || kurse.any { !it.isFinite() }) return emptyList()
        val w1 = kurse[1] - kurse[0]
        return when (kurse.size) {
            2 -> listOf(0.5, 0.618).map { Hilfslinie(2, it, kurse[1] - w1 * it) }
            3 -> listOf(Hilfslinie(3, 1.618, kurse[2] + w1 * 1.618))
            4 -> {
                val w3 = kurse[3] - kurse[2]
                listOf(0.236, 0.382).map { Hilfslinie(4, it, kurse[3] - w3 * it) }
            }
            5 -> listOf(0.618, 1.0).map { Hilfslinie(5, it, kurse[4] + w1 * it) }
            else -> emptyList()
        }
    }

    enum class Regel { WELLE2, WELLE3, WELLE4 }

    // Verstoesse gegen die drei Grundregeln, soweit die Punkte dafuer schon da sind. Die Richtung gibt Welle 1.
    //  Welle 2 geht nicht ueber den Anfang von Welle 1 hinaus (braucht Punkt 2)
    //  Welle 4 reicht nicht in den Bereich von Welle 1 (braucht Punkt 4)
    //  Welle 3 ist nicht die kuerzeste der Wellen 1, 3 und 5 (braucht Punkt 5)
    // Gleichstand zaehlt nicht als Verstoss.
    fun pruefen(kurse: List<Double>): List<Regel> {
        if (kurse.size < 3 || kurse.any { !it.isFinite() }) return emptyList()
        val richtung = when { kurse[1] > kurse[0] -> 1.0; kurse[1] < kurse[0] -> -1.0; else -> return emptyList() }
        val k = kurse.map { it * richtung }
        val aus = ArrayList<Regel>()
        if (k[2] < k[0]) aus += Regel.WELLE2
        if (k.size >= 6) {
            val l1 = k[1] - k[0]
            val l3 = k[3] - k[2]
            val l5 = k[5] - k[4]
            if (l3 < l1 && l3 < l5) aus += Regel.WELLE3
        }
        if (k.size >= 5 && k[4] < k[1]) aus += Regel.WELLE4
        return aus.sortedBy { it.ordinal }
    }

    // Abstand eines Tipps von der Zeichnung (Linienzug), in Bildpunkten.
    fun abstand(z: Zeichnung, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float): Float {
        val p = punkte(z).map { xVon(it.t) to yVon(it.p) }
        if (p.size == 1) return ZeichenGeometrie.abstandStrecke(px, py, p[0].first, p[0].second, p[0].first, p[0].second)
        return p.zipWithNext().minOf { (a, b) -> ZeichenGeometrie.abstandStrecke(px, py, a.first, a.second, b.first, b.second) }
    }
}
