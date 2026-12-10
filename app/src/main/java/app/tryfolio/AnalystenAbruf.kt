package app.tryfolio

import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// Analystenurteile einer Aktie mit Trefferbilanz (5.92). quelle ist die Notierung, von der die Urteile stammen,
// indexName der Vergleichsindex der Bilanz (null ohne Index oder ohne Urteilsverlauf).
data class AnalystenDaten(
    val verlauf: MarketApi.Analystenverlauf,
    val bilanz: Analystenbilanz.Ergebnis?,
    val indexName: String?,
    val quelle: String,
    // Abrufzeitpunkt
    val stand: Long = System.currentTimeMillis(),
)

private val analystenSpeicher = ConcurrentHashMap<String, Pair<Long, AnalystenDaten>>()

// Urteilsverlauf allein (ohne Trefferbilanz) mit der Notierung, von der er stammt; zwoelf Stunden gemerkt. Die Waage (Gegenlauf der Haeuser)
// braucht nur die Urteile und muss nicht auf die Bilanz warten (Kurse, Vergleichsindex, Rechnung). Die Bilanz holt denselben Verlauf von hier,
// ein Abruf je Aktie. Die Sperre haelt gleichzeitige Aufrufer zusammen: der zweite findet den Verlauf schon vor.
private val verlaufSpeicher = ConcurrentHashMap<String, Pair<Long, Pair<String, MarketApi.Analystenverlauf>>>()
private val verlaufSperre = kotlinx.coroutines.sync.Mutex()

suspend fun AppState.analystenVerlauf(symbol: String): Pair<String, MarketApi.Analystenverlauf>? {
    fun frisch() = verlaufSpeicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
    analystenSpeicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second?.let { return it.quelle to it.verlauf }
    frisch()?.let { return it }
    return verlaufSperre.withLock {
        frisch()?.let { return@withLock it }
        val kandidaten = listOf(symbol) + (Gleichwerte.familien.value[symbol].orEmpty() - symbol).take(3)
        var bestes: Pair<String, MarketApi.Analystenverlauf>? = null
        for (s in kandidaten) {
            // rang:analysten:yahoo
            val v = runCatching { market.analysten(s) }.getOrNull() ?: continue
            if (bestes == null || v.urteile.size > bestes.second.urteile.size) bestes = s to v
            if (v.urteile.isNotEmpty()) break
        }
        bestes?.also { verlaufSpeicher[symbol] = System.currentTimeMillis() to it }
    }
}

// Schon geholte Analystendaten ohne neuen Abruf, etwa fuer den Aktienfinder; null, solange keine da sind.
fun analystenGemerkt(symbol: String): AnalystenDaten? = analystenSpeicher[symbol]?.second

// Zwoelf Stunden zwischengespeichert. Fuehrt Yahoo den Verlauf nur bei einer anderen Notierung derselben Aktie (meist
// beim Heimatplatz), kommen Urteile und Kurse von dort. land: Sitzland laut Profil fuer den Vergleichsindex.
suspend fun AppState.analystenDaten(symbol: String, land: String?): AnalystenDaten? {
    val jetzt = System.currentTimeMillis()
    analystenSpeicher[symbol]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return it.second }
    val (quelle, verlauf) = analystenVerlauf(symbol) ?: return analystenSpeicher[symbol]?.second
    var indexName: String? = null
    val bilanz = if (verlauf.urteile.isEmpty()) null else {
        val kurse = dailyCloses(quelle)
        val idx = Aktienkennzahlen.index(quelle, land)
        val index = idx?.let { dailyCloses(it.first).takeIf { k -> k.size > 60 } }
        if (index != null) indexName = idx.second
        val kurs = quotes.value[quelle]?.nativePrice ?: 0.0
        if (kurse.size < 60) null
        else withContext(Dispatchers.Default) { Analystenbilanz.auswerten(verlauf.urteile, kurse, index, kurs, jetzt) }
    }
    val aus = AnalystenDaten(verlauf, bilanz, indexName, quelle)
    // Fehlen nur die Kurse fuer die Bilanz (Abruf gescheitert), wird das Ergebnis nicht gemerkt: der naechste Aufruf holt sie neu
    if (bilanz != null || verlauf.urteile.isEmpty()) analystenSpeicher[symbol] = jetzt to aus
    return aus
}
