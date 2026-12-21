package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Plausibility rules for renewed data files, the same as in the update run tools/aktualisieren.py
// (plausibel, zeilen, stand_von, alter_tage). Same test vectors in Fassung083DatenstandTest and tools/test_aktualisieren.py.
// A new file replaces the old one only if it is a JSON object, has all required fields, has enough rows, does not have more than
// 30 percent fewer rows and is not below half the bytes, and its date is not older than the previous one.
object DatenPlausibel {
    const val GRENZE_ZEILEN = 0.30
    const val GRENZE_BYTES = 0.50
    private val STAND_FELDER = listOf("stand", "Stand", "asOf", "stichtag")
    private val STAND_MUSTER = Regex("^\\d{4}-\\d{2}(-\\d{2})?$")
    private val json = Json { isLenient = false }

    fun asObject(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    // Sum of the lengths of all lists and objects at the top level, at least 1, 0 without an object.
    fun linesFor(o: JsonObject?): Int {
        if (o == null) return 0
        val n = o.values.sumOf { (it as? JsonArray)?.size ?: (it as? JsonObject)?.size ?: 0 }
        return if (n > 0) n else 1
    }

    // Date YYYY-MM-DD from the first filled date field, YYYY-MM becomes the first of the month, otherwise empty.
    fun asOfDateOf(o: JsonObject?): String {
        if (o == null) return ""
        for (k in STAND_FELDER) {
            val v = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
            if (STAND_MUSTER.matches(v)) return if (v.length == 10) v else "$v-01"
        }
        return ""
    }

    // Age in days, null for an unreadable date.
    fun ageInDays(stand: String, heute: LocalDate): Int? =
        runCatching { ChronoUnit.DAYS.between(LocalDate.parse(stand.take(10)), heute).toInt() }.getOrNull()

    // null: plausible, otherwise the reason. altBytes and neuBytes are the file sizes in bytes (alt 0: no old file).
    fun verify(alt: String?, neu: String, minZeilen: Int = 1, pflicht: List<String> = emptyList(), altBytes: Int = alt?.length ?: 0, neuBytes: Int = neu.length): String? {
        val o = asObject(neu) ?: return "kein JSON-Objekt"
        val fehlt = pflicht.filter { it !in o }
        if (fehlt.isNotEmpty()) return "Pflichtfeld fehlt: " + fehlt.joinToString(", ")
        val n = linesFor(o)
        if (n < minZeilen) return "nur $n Zeilen, mindestens $minZeilen erwartet"
        if (alt != null) {
            val a = asObject(alt)
            if (a != null) {
                val na = linesFor(a)
                if (na > 0 && n < na * (1 - GRENZE_ZEILEN)) return "Zeilen von $na auf $n gefallen"
                val sa = asOfDateOf(a)
                val sn = asOfDateOf(o)
                if (sa.isNotEmpty() && sn.isEmpty()) return "Stand fehlt"
                if (sa.isNotEmpty() && sn.isNotEmpty() && sn < sa) return "Stand $sn ist aelter als vorher ($sa)"
            }
            if (altBytes > 0 && neuBytes < altBytes * GRENZE_BYTES) return "Groesse unter 50 Prozent"
        }
        return null
    }

    // Deadline in days after which an automatically renewable file counts as too old: at least 14, otherwise the source's cycle.
    fun maxAgeDays(turnusTage: Int): Int = maxOf(14, if (turnusTage > 0) turnusTage else 91)

    fun isTooOld(stand: String, turnusTage: Int, heute: LocalDate): Boolean {
        val a = ageInDays(stand, heute) ?: return true
        return a > maxAgeDays(turnusTage)
    }
}
