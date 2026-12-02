package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Plausibilitaetsregeln fuer erneuerte Datendateien, dieselben wie im Aktualisierungs-Lauf tools/aktualisieren.py
// (plausibel, zeilen, stand_von, alter_tage). Gleiche Testvektoren in Fassung083DatenstandTest und tools/test_aktualisieren.py.
// Eine neue Datei ersetzt die alte nur, wenn sie ein JSON-Objekt ist, alle Pflichtfelder hat, genug Zeilen hat, nicht um mehr als
// 30 Prozent weniger Zeilen und nicht unter der Haelfte der Bytes liegt und ihr Stand nicht aelter ist als der vorherige.
object DatenPlausibel {
    const val GRENZE_ZEILEN = 0.30
    const val GRENZE_BYTES = 0.50
    private val STAND_FELDER = listOf("stand", "Stand", "asOf", "stichtag")
    private val STAND_MUSTER = Regex("^\\d{4}-\\d{2}(-\\d{2})?$")
    private val json = Json { isLenient = false }

    fun objekt(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    // Summe der Laengen aller Listen und Objekte auf oberster Ebene, mindestens 1, 0 ohne Objekt.
    fun zeilen(o: JsonObject?): Int {
        if (o == null) return 0
        val n = o.values.sumOf { (it as? JsonArray)?.size ?: (it as? JsonObject)?.size ?: 0 }
        return if (n > 0) n else 1
    }

    // Stand JJJJ-MM-TT aus dem ersten gefuellten Standfeld, JJJJ-MM wird zum Ersten des Monats, sonst leer.
    fun standVon(o: JsonObject?): String {
        if (o == null) return ""
        for (k in STAND_FELDER) {
            val v = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
            if (STAND_MUSTER.matches(v)) return if (v.length == 10) v else "$v-01"
        }
        return ""
    }

    // Alter in Tagen, null bei unlesbarem Stand.
    fun alterTage(stand: String, heute: LocalDate): Int? =
        runCatching { ChronoUnit.DAYS.between(LocalDate.parse(stand.take(10)), heute).toInt() }.getOrNull()

    // null: plausibel, sonst der Grund. altBytes und neuBytes sind die Dateigroessen in Bytes (alt 0: keine alte Datei).
    fun pruefen(alt: String?, neu: String, minZeilen: Int = 1, pflicht: List<String> = emptyList(), altBytes: Int = alt?.length ?: 0, neuBytes: Int = neu.length): String? {
        val o = objekt(neu) ?: return "kein JSON-Objekt"
        val fehlt = pflicht.filter { it !in o }
        if (fehlt.isNotEmpty()) return "Pflichtfeld fehlt: " + fehlt.joinToString(", ")
        val n = zeilen(o)
        if (n < minZeilen) return "nur $n Zeilen, mindestens $minZeilen erwartet"
        if (alt != null) {
            val a = objekt(alt)
            if (a != null) {
                val na = zeilen(a)
                if (na > 0 && n < na * (1 - GRENZE_ZEILEN)) return "Zeilen von $na auf $n gefallen"
                val sa = standVon(a)
                val sn = standVon(o)
                if (sa.isNotEmpty() && sn.isEmpty()) return "Stand fehlt"
                if (sa.isNotEmpty() && sn.isNotEmpty() && sn < sa) return "Stand $sn ist aelter als vorher ($sa)"
            }
            if (altBytes > 0 && neuBytes < altBytes * GRENZE_BYTES) return "Groesse unter 50 Prozent"
        }
        return null
    }

    // Frist in Tagen, nach der eine automatisch erneuerbare Datei als zu alt gilt: mindestens 14, sonst der Turnus der Quelle.
    fun frist(turnusTage: Int): Int = maxOf(14, if (turnusTage > 0) turnusTage else 91)

    fun zuAlt(stand: String, turnusTage: Int, heute: LocalDate): Boolean {
        val a = alterTage(stand, heute) ?: return true
        return a > frist(turnusTage)
    }
}
