package app.tryfolio.engine

// [0.88 Welle 3] Rueckblick der Signale (Idee 20): Wie oft lief der Kurs eines Werts nach einem frueheren Signal (Insiderkauf, Hoch- oder
// Warnzeichen aus einer 8-K) in die Richtung des Signals? Die Urteile der Analysten misst schon Analystenbilanz (gegen den Index, je Haus). Gemessen ab dem Tag der Meldung, drei und sechs Monate
// spaeter (91 und 182 Kalendertage, Schluss des ersten Handelstags ab dem Stichtag). Zum Vergleich: der Anteil aller Tage der Reihe, an denen der
// Kurs im selben Zeitraum in dieselbe Richtung lief. Nur Zahlen, keine Wertung; ab MIN_FAELLE Faellen. Ohne Netz.
object SignalTrefferquote {

    const val MIN_FAELLE = 3

    // Signale naeher als diese Tage beieinander zaehlen einmal (das erste)
    const val ABSTAND_TAGE = 30

    // Kalendertage bis zur Messung, zusammen mit der Zahl der Monate fuer die Anzeige
    val HORIZONTE: List<Pair<Int, Int>> = listOf(3 to 91, 6 to 182)

    enum class Art { INSIDER_KAUF, INSIDER_VERKAUF, ACHTK }

    // tag: Tag seit 1970 der Meldung, richtung: +1 steigende Kurse erwartet, -1 fallende
    class Ereignis(val tag: Long, val richtung: Int)

    // faelle: messbare Signale, treffer: davon in Richtung des Signals, vergleich: Anteil aller Tage in dieselbe Richtung (null ohne Tage)
    class Messung(val art: Art, val richtung: Int, val monate: Int, val faelle: Int, val treffer: Int, val vergleich: Double?) {
        val zeigen: Boolean get() = faelle >= MIN_FAELLE
    }

    // Erste Meldung je Abstand: aufsteigend nach Tag, spaetere innerhalb von ABSTAND_TAGE entfallen
    fun entzerren(liste: List<Ereignis>): List<Ereignis> {
        val aus = ArrayList<Ereignis>()
        for (e in liste.sortedBy { it.tag }) if (aus.isEmpty() || e.tag - aus.last().tag >= ABSTAND_TAGE) aus += e
        return aus
    }

    // reihe: (Tag seit 1970, Schlusskurs), aufsteigend; Kurse ueber null. null, wenn die Reihe zu kurz ist.
    fun messen(art: Art, richtung: Int, ereignisse: List<Ereignis>, reihe: List<Pair<Long, Double>>, monate: Int, tage: Int): Messung? {
        if (reihe.size < 2 || richtung == 0) return null
        val tageListe = LongArray(reihe.size) { reihe[it].first }
        val kurs = DoubleArray(reihe.size) { reihe[it].second }
        val letzter = tageListe.last()
        // Erster Index mit Tag >= t (Binaersuche), reihe.size ohne
        fun ab(t: Long): Int {
            var lo = 0; var hi = tageListe.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (tageListe[m] < t) lo = m + 1 else hi = m }
            return lo
        }
        fun lief(i: Int): Boolean? {
            val j = ab(tageListe[i] + tage)
            if (j >= tageListe.size || tageListe[i] + tage > letzter || kurs[i] <= 0.0) return null
            val r = kurs[j] / kurs[i] - 1.0
            return if (richtung > 0) r > 0.0 else r < 0.0
        }
        var faelle = 0; var treffer = 0
        for (e in entzerren(ereignisse.filter { it.richtung == richtung })) {
            val i = ab(e.tag)
            if (i >= tageListe.size) continue
            lief(i)?.let { faelle++; if (it) treffer++ }
        }
        var alle = 0; var davon = 0
        for (i in tageListe.indices) lief(i)?.let { alle++; if (it) davon++ }
        return Messung(art, richtung, monate, faelle, treffer, if (alle > 0) davon.toDouble() / alle else null)
    }

    // Beide Horizonte je Art, nur Messungen mit genug Faellen
    fun alle(art: Art, richtung: Int, ereignisse: List<Ereignis>, reihe: List<Pair<Long, Double>>): List<Messung> =
        HORIZONTE.mapNotNull { (m, t) -> messen(art, richtung, ereignisse, reihe, m, t)?.takeIf { it.zeigen } }
}
