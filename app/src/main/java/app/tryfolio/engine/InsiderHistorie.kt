package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

// Condensed buying history per company (from older Form 345 data sets of the SEC, without persons). Per ticker only what
// InsiderSeltenheit needs: number of buys, the chain of record buys and the chain of weeks with at least three
// buyers, each newest first with increasing magnitude. Without an entry for a ticker, the behaviour without history applies.
class InsiderHistorie(val von: String, val bis: String, val firmen: Map<String, Firma>) {

    // tag: days since 1970; wert: dollars (buys) or number of buyers (weeks)
    class Eintrag(val tag: Long, val wert: Double)

    class Firma(val n: Int, val kaeufe: List<Eintrag>, val wochen: List<Eintrag>) {
        // Last buy of the history, null without a buy
        val letzter: Eintrag? get() = kaeufe.firstOrNull()

        // Largest buy of the history, 0 without a buy
        val groesster: Double get() = kaeufe.lastOrNull()?.wert ?: 0.0

        // Last buy with at least the amount
        fun lastWithAmount(betrag: Double): Eintrag? = kaeufe.firstOrNull { it.wert >= betrag }

        // Last week with at least that many buyers
        fun lastWeekWith(kaeufer: Int): Eintrag? = wochen.firstOrNull { it.wert >= kaeufer }
    }

    val jahr: Int get() = von.take(4).toIntOrNull() ?: 0

    companion object {
        private fun dayOf(nr: Int): Long = LocalDate.of(nr / 10000, nr / 100 % 100, nr % 100).toEpochDay()

        private fun listEntries(a: JsonArray): List<Eintrag> = a.map { e ->
            val p = e.jsonArray
            Eintrag(dayOf(p[0].jsonPrimitive.intOrNull ?: error("Tag")), p[1].jsonPrimitive.doubleOrNull ?: error("Wert"))
        }

        // null for unreadable text or without a period
        fun readFrom(text: String): InsiderHistorie? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            val von = o["von"]?.jsonPrimitive?.content.orEmpty()
            val bis = o["bis"]?.jsonPrimitive?.content.orEmpty()
            if (von.isBlank() || bis.isBlank()) return@runCatching null
            val firmen = (o["firmen"] as? JsonObject).orEmpty().mapValues { (_, v) ->
                val a = v.jsonArray
                Firma(a[0].jsonPrimitive.intOrNull ?: 0, listEntries(a[1].jsonArray), listEntries(a[2].jsonArray))
            }
            InsiderHistorie(von, bis, firmen)
        }.getOrNull()
    }
}
