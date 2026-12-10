package app.tryfolio.engine

// Runde 13, Teil b: Zahlen, die sich widersprechen, und Rest der Nachtests. Reine Rechnung, ohne Netz testbar.
object Runde13b {

    // Gewinn je Aktie der letzten zwoelf Monate gegen den erwarteten (1605): Liegt er mehr als 2,4 mal ueber der Erwartung und
    // ergibt ein KGV unter 5, ist die Zahl der Quelle nicht belastbar (Stueckelung, Einmalposten, falsche Aktienzahl). KGV,
    // Kurs-Buchwert und Gewinn je Aktie bleiben dann leer, statt einen Wert wie KGV 3 zu zeigen.
    fun trailingUnbrauchbar(epsLetzte: Double?, epsErwartet: Double?, kgv: Double?): Boolean {
        val l = epsLetzte ?: return false
        val e = epsErwartet ?: return false
        val k = kgv ?: return false
        return l.isFinite() && e.isFinite() && k.isFinite() && l > 0.0 && e > 0.0 && k > 0.0 && k < 5.0 && l >= e * 2.4
    }

    // Sammelkennzahlen eines Werts ohne die unbrauchbaren Felder. Eine Dividende ueber dem erwarteten Gewinn je Aktie fliegt mit
    // raus, wenn der Gewinn der letzten zwoelf Monate schon unbrauchbar ist (sonst stuende der Wert ganz oben in der Dividenden-Sortierung).
    fun kennzahlenBereinigt(k: Map<String, Double>): Map<String, Double> {
        if (!trailingUnbrauchbar(k["epsTrailingTwelveMonths"], k["epsForward"], k["trailingPE"])) return k
        val m = k.toMutableMap()
        for (f in listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths", "bookValue")) m.remove(f)
        val rate = k["trailingAnnualDividendRate"]
        val erwartet = k["epsForward"]
        if (rate != null && erwartet != null && rate > erwartet) m.remove("trailingAnnualDividendYield")
        return m
    }

    // Faktorzerlegung nicht belastbar (1520): Das Modell erklaert weniger als ein Viertel der Schwankung, eine Ladung liegt ueber 3
    // (die USA-Werte liegen zwischen -1 und +1) oder eine Spanne ist weiter als 6 Einheiten. Dann zeigt die Seite keine Zahlen.
    fun faktorUnbrauchbar(r2: Double, ladungen: List<Double>, breiten: List<Double>): Boolean =
        !r2.isFinite() || r2 < 0.25 || ladungen.any { !it.isFinite() || kotlin.math.abs(it) > 3.0 } || breiten.any { !it.isFinite() || it > 6.0 }

    // Wert der heutigen Mischung, zurueckgerechnet (1501): Stueckzahl je Position aus ihrem heutigen Wert und dem letzten Kurs,
    // gehalten ueber den ganzen Zeitraum. Ein Tag zaehlt, wenn mindestens die Haelfte der Positionen dort einen Kurs hat (Krypto am
    // Wochenende allein macht keinen Handelstag); fehlt ein Kurs, gilt der letzte davor. Beginn: der spaeteste erste Kurs.
    fun mischungReihe(reihen: List<List<Pair<Long, Double>>>, werte: List<Double>, von: Long): List<Pair<Long, Double>> {
        class Teil(val t: LongArray, val kurs: DoubleArray, val stueck: Double)
        val teile = reihen.indices.mapNotNull { i ->
            // je Tag der letzte Kurs (Boersen schliessen zu verschiedenen Uhrzeiten)
            val s = reihen[i].filter { it.second.isFinite() && it.second > 0.0 }.sortedBy { it.first }
                .groupBy { Math.floorDiv(it.first, 86_400_000L) }.map { (d, l) -> d to l.last().second }.sortedBy { it.first }
            val wert = werte.getOrNull(i) ?: return@mapNotNull null
            if (s.isEmpty() || !(wert > 0.0)) null
            else Teil(LongArray(s.size) { s[it].first }, DoubleArray(s.size) { s[it].second }, wert / s.last().second)
        }
        if (teile.size < 2) return emptyList()
        val start = maxOf(Math.floorDiv(von, 86_400_000L), teile.maxOf { it.t.first() })
        val zaehler = HashMap<Long, Int>()
        for (t in teile) for (x in t.t) if (x >= start) zaehler[x] = (zaehler[x] ?: 0) + 1
        val noetig = (teile.size + 1) / 2
        val tage = zaehler.filter { it.value >= noetig }.keys.sorted()
        fun kursAm(t: Teil, x: Long): Double {
            val i = java.util.Arrays.binarySearch(t.t, x).let { if (it >= 0) it else (-it - 2).coerceAtLeast(0) }
            return t.kurs[i]
        }
        return tage.map { x -> (x * 86_400_000L) to teile.sumOf { it.stueck * kursAm(it, x) } }
    }
}
