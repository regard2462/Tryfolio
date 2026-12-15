package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// Mit und ohne Wiederanlage der Dividenden (0.81), rueckblickend und hypothetisch: Jede erhaltene Dividende (netto) kauft zum
// Schlusskurs ihres Tages weitere Stuecke derselben Aktie, die spaeter selbst Dividenden bringen. Ohne Wiederanlage bleibt
// das Geld als Guthaben. Der Bestand ohne die Dividenden ist in beiden Faellen gleich und faellt heraus: gerechnet wird nur
// der Unterschied. Nicht gezaehlt werden Dividenden, die die App schon wirklich wieder angelegt hat (sie stecken im
// Bestand), Positionen mit Aktienteilung (Stueckzahl und Kurs passen nicht zusammen) und Positionen, die nicht mehr im
// Depot liegen.
object Wiederanlage {

    // Ein Punkt der Differenz: Wert der zusaetzlichen Stuecke abzueglich der Dividenden als Guthaben, in Euro.
    class Ergebnis(
        val ohne: Double,          // Dividenden als Guthaben (Summe, netto)
        val mit: Double,           // Wert der zusaetzlichen Stuecke heute
        val verlauf: List<Pair<Long, Double>>,
        val positionen: Int,
        val ausgelassen: Int,
    ) {
        val unterschied: Double get() = mit - ohne
        // Unterschied in Prozent der Dividenden
        val aufschlag: Double? get() = if (ohne > 0) unterschied / ohne else null
    }

    // Kurs am oder vor t (reihe aufsteigend), null davor.
    internal fun kursAm(reihe: List<Pair<Long, Double>>, t: Long): Double? {
        var lo = 0
        var hi = reihe.size - 1
        var r = -1
        while (lo <= hi) {
            val m = (lo + hi) / 2
            if (reihe[m].first <= t) { r = m; lo = m + 1 } else hi = m - 1
        }
        return if (r >= 0) reihe[r].second else null
    }

    private class Ereignis(val ts: Long, val netto: Double, val stueck: Double)

    // gehalten: Positionsschluessel im Depot. kurse: Tagesschlusskurse (Zeit, Euro) je Symbol, aufsteigend. jetzt: heutiger
    // Kurs je Symbol. schritte: Punkte des Verlaufs zwischen erster Dividende und heute.
    fun rechnen(
        txs: List<Transaction>, gehalten: Set<String>, kurse: Map<String, List<Pair<Long, Double>>>, jetzt: Map<String, Double>,
        heute: Long, schritte: Int = 24,
    ): Ergebnis? {
        val mitTeilung = txs.filter { it.type == TxType.SPLIT }.map { it.posKey }.toSet()
        var ausgelassen = 0
        val je = LinkedHashMap<String, List<Ereignis>>()
        val symbol = HashMap<String, String>()
        val dividenden = txs.filter { it.type == TxType.DIVIDEND && it.via != Trading.WIEDERANLAGE && it.amount > 0 && it.qty > 0 }
        for ((key, l) in dividenden.groupBy { it.posKey }) {
            val s = l.first().symbol.ifBlank { key }
            val ok = key in gehalten && key !in mitTeilung && !kurse[s].isNullOrEmpty() && (jetzt[s] ?: 0.0) > 0
            if (!ok) { ausgelassen++; continue }
            je[key] = l.sortedBy { it.ts }.map { Ereignis(it.ts, it.amount, it.qty) }
            symbol[key] = s
        }
        if (je.isEmpty()) return null
        val erste = je.values.minOf { l -> l.first().ts }

        // Stand zum Zeitpunkt t: Wert der zusaetzlichen Stuecke zum Kurs von t und Summe der Dividenden bis t
        fun stand(t: Long, preis: (String) -> Double?): Pair<Double, Double>? {
            var mit = 0.0
            var ohne = 0.0
            for ((key, l) in je) {
                val reihe = kurse.getValue(symbol.getValue(key))
                var extra = 0.0
                for (e in l) {
                    if (e.ts > t) break
                    val netto = e.netto + extra * (e.netto / e.stueck)
                    val p = kursAm(reihe, e.ts) ?: continue
                    extra += netto / p
                    ohne += e.netto
                }
                val p = preis(symbol.getValue(key)) ?: return null
                mit += extra * p
            }
            return mit to ohne
        }

        val ende = stand(heute) { jetzt[it] } ?: return null
        val punkte = ArrayList<Pair<Long, Double>>()
        val n = schritte.coerceAtLeast(2)
        for (i in 0..n) {
            val t = erste + (heute - erste) * i / n
            val s = stand(t) { kursAm(kurse.getValue(it), t) } ?: continue
            punkte += t to (s.first - s.second)
        }
        punkte += heute to (ende.first - ende.second)
        return Ergebnis(ende.second, ende.first, punkte, je.size, ausgelassen)
    }
}
