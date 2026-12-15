package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// [0.82] Umsatzanteil einer Firma unter den nach Boersenwert groessten boersennotierten Firmen ihrer Branche (Aktienbericht).
// Eine Naeherung, kein Marktanteil: Die Firmenliste ist die Branchenseite von Yahoo (YahooBranche), der Umsatz je Firma
// das letzte Geschaeftsjahr aus ws/fundamentals-timeseries (annualTotalRevenue). Gerechnet wird nur mit Firmen, die in
// derselben Berichtswaehrung melden wie die Firma selbst, und mit mindestens drei Firmen.
// Geprueft am 22.11.2026 an Halbleitern, Banken, Pharma, Software, Autos und Oel: Yahoo lieferte Liste und Umsatz je Firma,
// die Anteile summieren sich auf 100 % und passen zu den bekannten Groessen. SEC-XBRL (frames) deckt nur US-Firmen und je Firma
// verschiedene Felder ab und wird nicht verwendet.
object UmsatzAnteil {
    // Hoechstens so viele fremde Firmen werden fuer die Rechnung abgerufen (zusammen mit der Firma selbst also hoechstens zehn Abrufe)
    const val MAX_ANDERE = 7
    const val MAX_ABRUFE = 10
    const val MIN_FIRMEN = 3
    const val MAX_ZEILEN = 5
    // Ein Geschaeftsjahr, das mehr als so viele Monate vor dem juengsten der Gruppe endet, ist zu alt zum Vergleichen
    private const val MAX_ABSTAND_MONATE = 14

    data class Firma(val symbol: String, val name: String, val umsatz: Double, val waehrung: String, val ende: String)

    data class Zeile(val name: String, val anteil: Double, val selbst: Boolean)

    // zeilen: bis zu fuenf Firmen (die Firma selbst immer dabei), uebrige: Zahl der weiteren Firmen der Rechnung mit ihrem Anteil
    // firmen: Zahl der Firmen der Rechnung; von und bis: frueheste und spaeteste Jahresabschlussmonate (yyyy-MM)
    data class Ergebnis(
        val zeilen: List<Zeile>, val uebrige: Int, val uebrigeAnteil: Double, val firmen: Int, val waehrung: String, val von: String, val bis: String,
    )

    private fun JsonElement?.zahl(): Double? = when (this) {
        is JsonObject -> this["raw"].zahl()
        is JsonPrimitive -> doubleOrNull
        else -> null
    }

    // Letzter Jahresumsatz aus der Antwort von ws/fundamentals-timeseries (type=annualTotalRevenue); null ohne Wert oder Waehrung
    fun umsatz(body: String, symbol: String, name: String, json: Json = Json { ignoreUnknownKeys = true }): Firma? = runCatching {
        val result = json.parseToJsonElement(body).jsonObject["timeseries"]?.jsonObject?.get("result") as? JsonArray ?: return null
        // Der Gesamtumsatz geht vor; fehlt er (Yahoo führt ihn bei manchen Werten leer, etwa Apple), gilt der operative Umsatz
        fun reiheVon(typ: String) = result.firstNotNullOfOrNull { (it as? JsonObject)?.get(typ) as? JsonArray }?.takeIf { it.isNotEmpty() }
        val reihe = reiheVon("annualTotalRevenue") ?: reiheVon("annualOperatingRevenue") ?: return null
        var best: Firma? = null
        for (e in reihe) {
            val o = e as? JsonObject ?: continue
            val v = o["reportedValue"].zahl()?.takeIf { it > 0.0 } ?: continue
            val ende = (o["asOfDate"] as? JsonPrimitive)?.content.orEmpty()
            val w = (o["currencyCode"] as? JsonPrimitive)?.content.orEmpty()
            if (ende.length < 7 || w.isBlank()) continue
            if (best == null || ende > best.ende) best = Firma(symbol, name, v, w, ende)
        }
        best
    }.getOrNull()

    // Firmen der Branchenseite, die abgerufen werden sollen: nach Gewicht, ohne die Firma selbst
    fun kandidaten(blatt: YahooBranche.Blatt, symbol: String): List<YahooBranche.Eintrag> =
        blatt.firmen.filter { !it.symbol.equals(symbol, true) }.sortedByDescending { it.gewicht ?: -1.0 }.take(MAX_ABRUFE - 1)

    private fun monate(ende: String): Int = (ende.take(4).toIntOrNull() ?: 0) * 12 + (ende.drop(5).take(2).toIntOrNull() ?: 0)

    // Grenzen, ab denen der Block nichts mehr sagt: die Firma allein hat mehr als 70 %, die uebrigen zusammen weniger als 10 %, oder weniger als
    // drei Firmen der Gruppe (die Firma mitgezaehlt) haben mindestens 2 % (Apple mit "100 %" neben zwei Kleinfirmen)
    const val MAX_ANTEIL_SELBST = 0.70
    const val MIN_ANTEIL_REST = 0.10
    const val MIN_ANTEIL_FIRMA = 0.02
    const val MIN_GROSSE_FIRMEN = 3

    // selbst: Anteil der Firma, alle: Anteile aller Firmen der Rechnung (die Firma eingeschlossen), jeweils als Bruch
    fun aussagekraeftig(selbst: Double, alle: List<Double>): Boolean {
        if (selbst > MAX_ANTEIL_SELBST) return false
        if (1.0 - selbst < MIN_ANTEIL_REST) return false
        return alle.count { it >= MIN_ANTEIL_FIRMA } >= MIN_GROSSE_FIRMEN
    }

    // Rechnung: selbst und die anderen Firmen derselben Berichtswaehrung. null mit weniger als drei Firmen oder wenn der Block nichts sagt (aussagekraeftig).
    // Zwei Gattungen derselben Firma (gleicher Umsatz im gleichen Jahr) zaehlen einmal.
    fun berechnen(selbst: Firma, andere: List<Firma>): Ergebnis? {
        val gleich = andere.filter { it.waehrung == selbst.waehrung && it.symbol != selbst.symbol }
        val juengst = (gleich.map { monate(it.ende) } + monate(selbst.ende)).max()
        val alle = ArrayList<Firma>()
        alle += selbst
        for (f in gleich) {
            if (juengst - monate(f.ende) > MAX_ABSTAND_MONATE) continue
            if (alle.any { it.umsatz == f.umsatz && it.ende == f.ende }) continue
            if (alle.size > MAX_ANDERE) break
            alle += f
        }
        if (monate(selbst.ende) < juengst - MAX_ABSTAND_MONATE) return null
        if (alle.size < MIN_FIRMEN) return null
        val summe = alle.sumOf { it.umsatz }
        if (summe <= 0.0) return null
        if (!aussagekraeftig(selbst.umsatz / summe, alle.map { it.umsatz / summe })) return null
        val sortiert = alle.sortedByDescending { it.umsatz }
        val gezeigt = (listOf(selbst) + sortiert.filter { it !== selbst }.take(MAX_ZEILEN - 1)).sortedByDescending { it.umsatz }
        val rest = alle.filter { f -> gezeigt.none { it === f } }
        val enden = alle.map { it.ende.take(7) }.sorted()
        return Ergebnis(
            zeilen = gezeigt.map { Zeile(it.name, it.umsatz / summe, it === selbst) },
            uebrige = rest.size, uebrigeAnteil = rest.sumOf { it.umsatz } / summe,
            firmen = alle.size, waehrung = selbst.waehrung, von = enden.first(), bis = enden.last(),
        )
    }
}
