package app.tryfolio.engine

import java.util.concurrent.ConcurrentHashMap

// [0.90] Merkt, bei welchen Werten ein Yahoo-Feld auch nach allen Ersatzketten (Historie078.umsatzKette, ebitdaKette) leer ankam. Der Datenstand
// (Profil, Erweitert) zeigt eine Zeile dazu, damit eine stille Aenderung bei Yahoo auffaellt (am 15.12.2026 waren TotalRevenue und EBITDA leer und
// fielen nur durch eine Probe auf). Nur im Arbeitsspeicher.
object YahooLuecken {
    private val je = ConcurrentHashMap<String, MutableSet<String>>()

    // Setzt den Stand eines Werts: felder sind die jetzt leeren Felder (leer: der Wert hat keine Luecke mehr)
    fun melden(symbol: String, felder: Collection<String>) {
        je.keys.forEach { f -> je[f]?.remove(symbol) }
        felder.forEach { f -> je.getOrPut(f) { ConcurrentHashMap.newKeySet() }.add(symbol) }
    }

    // Feld und Zahl der Werte mit Luecke, nach Zahl absteigend
    fun stand(): List<Pair<String, Int>> = je.entries.map { it.key to it.value.size }.filter { it.second > 0 }.sortedByDescending { it.second }

    fun leeren() { je.clear() }
}
