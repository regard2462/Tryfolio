package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// Overall picture of all 13F filers (0.77): per security number of holders, additions and reductions compared with the previous quarter, holdings
// and the five largest holders, computed from the SEC's Form 13F Data Sets (tools/sec/form13f_gesamt.py) and shipped as
// the file copytrading/gesamt13f.json. Additions and reductions count only filers that filed in
// both quarters. Pure reading and ordering, without network.
object Gesamt13f {

    const val DATEI = "copytrading/gesamt13f.json"

    // One of the largest holders: share count, value in dollars and change of the share count in percent (null: not included in the previous quarter).
    class Halter(val name: String, val stueck: Double, val wert: Double, val aenderung: Double?)

    class Wert(
        val kuerzel: String,
        val name: String,
        val halter: Int,
        val halterVorher: Int,
        val neu: Int,
        val weg: Int,
        val auf: Int,
        val ab: Int,
        val wert: Double,
        val stueck: Double,
        // Share count of the comparison group now and in the previous quarter (converted to today's denomination)
        val stueckGruppe: Double,
        val stueckVorher: Double,
        // Value of the changes in share count in dollars (buy positive)
        val fluss: Double,
        val top: List<Halter>,
        // New listing or restructuring of the share count (spin-off): does not belong in the rankings
        val sonder: Boolean,
    ) {
        // Adders and new holders minus reducers and exits
        val netto: Int get() = auf + neu - ab - weg

        // Change of the share count in the comparison group in percent; null without a previous quarter
        val aenderung: Double? get() = if (stueckVorher > 0) (stueckGruppe / stueckVorher - 1) * 100 else null
    }

    class Datei(
        val stichtag: String,
        val vorher: String,
        val bis: String,
        val melder: Int,
        val melderVorher: Int,
        val gruppe: Int,
        val werte: Map<String, Wert>,
        // CUSIP to ticker of the securities of this file (for holdings of searched filers)
        val cusip: Map<String, String> = emptyMap(),
    )

    // Smallest number of holders for the rankings (small values fluctuate too much)
    private const val MIN_HALTER = 50

    private fun JsonObject.numberFrom(k: String): Double = (this[k] as? JsonPrimitive)?.doubleOrNull ?: 0.0
    private fun JsonObject.wholeNumber(k: String): Int = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.text(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    // Reads the file; null for broken JSON or without securities.
    fun readFrom(text: String): Datei? = runCatching {
        val o = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val aktien = o["aktien"] as? JsonObject ?: return null
        val werte = LinkedHashMap<String, Wert>()
        for ((k, e) in aktien) {
            val w = e as? JsonObject ?: continue
            val top = (w["t"] as? JsonArray).orEmpty().mapNotNull { h ->
                val a = h as? JsonArray ?: return@mapNotNull null
                val name = (a.getOrNull(0) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                Halter(
                    name, (a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: 0.0, (a.getOrNull(2) as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    (a.getOrNull(3) as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull,
                )
            }
            werte[k] = Wert(
                k, w.text("n").ifBlank { k }, w.wholeNumber("h"), w.wholeNumber("hv"), w.wholeNumber("neu"), w.wholeNumber("weg"), w.wholeNumber("auf"), w.wholeNumber("ab"),
                w.numberFrom("w"), w.numberFrom("s"), w.numberFrom("sg"), w.numberFrom("sv"), w.numberFrom("f"), top, w.wholeNumber("x") == 1,
            )
        }
        if (werte.isEmpty()) return null
        val cusip = (o["cusip"] as? JsonObject)?.mapNotNull { (c, k) -> (k as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { c to it } }?.toMap().orEmpty()
        Datei(o.text("stichtag"), o.text("vorher"), o.text("bis"), o.wholeNumber("melder"), o.wholeNumber("melderVorher"), o.wholeNumber("gruppe"), werte, cusip)
    }.getOrNull()

    // Built-in or verified later-loaded file, read once per process.
    val aktuell: Datei? by lazy { runCatching { readFrom(Daten.text(DATEI)) }.getOrNull() }

    // Value for a ticker of the app (share classes such as BRK.B are called BRK-B here).
    fun forItem(d: Datei?, symbol: String): Wert? {
        d ?: return null
        val s = symbol.trim()
        return d.werte[s] ?: d.werte[s.replace(Regex("^([A-Z0-9]+)[./]([A-KM-Z])$"), "$1-$2")]
    }

    private fun rankableEntries(d: Datei) = d.werte.values.filter { !it.sonder && it.halter >= MIN_HALTER }

    // Most bought securities: the most net buyers, on a tie the larger value flow. Only securities into which money also flowed
    // net: many small buyers with a larger outflow from fewer large funds would otherwise be "most bought".
    fun mostBoughtCard(d: Datei, anzahl: Int = 15): List<Wert> =
        rankableEntries(d).filter { it.netto > 0 && it.fluss > 0 }.sortedWith(compareByDescending<Wert> { it.netto }.thenByDescending { it.fluss }).take(anzahl)

    // Most sold securities: the most net sellers, on a tie the larger value outflow; only with an outflow.
    fun mostSold(d: Datei, anzahl: Int = 15): List<Wert> =
        rankableEntries(d).filter { it.netto < 0 && it.fluss < 0 }.sortedWith(compareBy<Wert> { it.netto }.thenBy { it.fluss }).take(anzahl)
}
