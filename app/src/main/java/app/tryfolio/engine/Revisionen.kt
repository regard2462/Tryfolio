package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

// [0.83] Estimate revisions: development of the analysts' earnings estimate (EPS) for the current (0y) and next
// year (+1y) 90, 60, 30 and 7 days ago and today, plus the number of upward and downward revisions of the last 7 and
// 30 days. Source: Yahoo quoteSummary, module earningsTrend (epsTrend, epsRevisions). Purely computational, no network.
// Missing values stay null: Yahoo writes "{}" for "not available", "{raw: 0}" is a real zero.
object Revisionen {

    // Below this share (in percent) of the earnings estimate from 90 days ago it counts as unchanged
    const val UNVERAENDERT_PROZENT = 0.5

    // Larger percentages no longer mean anything for an estimate near zero: only the direction remains
    const val MAX_PROZENT = 999.0

    @Serializable
    data class Eingabe(
        val periode: String,
        // End of the fiscal year as text (2027-09-30), empty if not given
        val jahrEnde: String = "",
        val waehrung: String = "",
        val analysten: Int? = null,
        val heute: Double? = null, val vor7: Double? = null, val vor30: Double? = null, val vor60: Double? = null, val vor90: Double? = null,
        val hoch7: Int? = null, val hoch30: Int? = null, val runter7: Int? = null, val runter30: Int? = null,
    )

    enum class Richtung { STEIGEND, FALLEND, UNVERAENDERT }

    // verlauf: (days back, earnings estimate), oldest first, only existing points; null with fewer than two
    class Zeile(
        val periode: String, val jahr: Int?, val waehrung: String, val analysten: Int?,
        val richtung: Richtung?, val prozent90: Double?, val verlauf: List<Pair<Int, Double>>,
        val hoch7: Int?, val runter7: Int?, val hoch30: Int?, val runter30: Int?,
    ) {
        val laufendesJahr: Boolean get() = periode == "0y"
    }

    // Direction and percent over 90 days. The denominator is the absolute value of the estimate from 90 days ago, so that a
    // loss estimate that gets smaller counts as a rise (-2,00 to -1,00 is plus 50 percent).
    fun directionOf(heute: Double?, vor90: Double?): Pair<Richtung, Double?>? {
        if (heute == null || vor90 == null || !heute.isFinite() || !vor90.isFinite()) return null
        val diff = heute - vor90
        if (abs(vor90) < 1e-9) {
            return when {
                abs(diff) < 1e-9 -> Richtung.UNVERAENDERT to 0.0
                diff > 0 -> Richtung.STEIGEND to null
                else -> Richtung.FALLEND to null
            }
        }
        val p = diff / abs(vor90) * 100.0
        val r = when {
            abs(p) < UNVERAENDERT_PROZENT -> Richtung.UNVERAENDERT
            p > 0 -> Richtung.STEIGEND
            else -> Richtung.FALLEND
        }
        return r to p.takeIf { abs(it) <= MAX_PROZENT }
    }

    // null if there is neither a direction nor a revision (then nothing appears)
    fun evaluate(e: Eingabe): Zeile? {
        val r = directionOf(e.heute, e.vor90)
        val punkte = listOf(90 to e.vor90, 60 to e.vor60, 30 to e.vor30, 7 to e.vor7, 0 to e.heute)
            .mapNotNull { (t, v) -> v?.takeIf { it.isFinite() }?.let { t to it } }
        // A count only applies if both sides (up and down) are there
        val z7 = if (e.hoch7 != null && e.runter7 != null) e.hoch7 to e.runter7 else null
        val z30 = if (e.hoch30 != null && e.runter30 != null) e.hoch30 to e.runter30 else null
        val bewegung = (z7?.let { it.first + it.second } ?: 0) + (z30?.let { it.first + it.second } ?: 0)
        if (r == null && bewegung == 0) return null
        val jahr = e.jahrEnde.take(4).toIntOrNull()
        return Zeile(
            e.periode, jahr, e.waehrung, e.analysten, r?.first, r?.second, if (punkte.size >= 2) punkte else emptyList(),
            z7?.first, z7?.second, z30?.first, z30?.second,
        )
    }

    // Current year first, then the next; periods without data are missing
    fun allOf(eingaben: List<Eingabe>): List<Zeile> =
        listOf("0y", "+1y").mapNotNull { p -> eingaben.firstOrNull { it.periode == p }?.let { evaluate(it) } }

    private fun numberFrom(o: JsonObject?, key: String): Double? = ((o?.get(key) as? JsonObject)?.get("raw") as? JsonPrimitive)?.doubleOrNull

    private fun text(o: JsonObject?, key: String): String =
        (o?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    // Reads quoteSummary.result[0].earningsTrend.trend; only the periods 0y and +1y
    fun readFrom(trend: JsonArray?): List<Eingabe> = trend.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val periode = text(o, "period").takeIf { it == "0y" || it == "+1y" } ?: return@mapNotNull null
        val eps = o["epsTrend"] as? JsonObject
        val rev = o["epsRevisions"] as? JsonObject
        // Yahoo writes downLast7Days with a capital D, the other three lowercase
        Eingabe(
            periode = periode,
            jahrEnde = text(o, "endDate"),
            waehrung = text(eps, "epsTrendCurrency").ifBlank { text(rev, "epsRevisionsCurrency") },
            analysten = numberFrom(o["earningsEstimate"] as? JsonObject, "numberOfAnalysts")?.toInt(),
            heute = numberFrom(eps, "current"), vor7 = numberFrom(eps, "7daysAgo"), vor30 = numberFrom(eps, "30daysAgo"),
            vor60 = numberFrom(eps, "60daysAgo"), vor90 = numberFrom(eps, "90daysAgo"),
            hoch7 = numberFrom(rev, "upLast7days")?.toInt(), hoch30 = numberFrom(rev, "upLast30days")?.toInt(),
            runter7 = numberFrom(rev, "downLast7Days")?.toInt(), runter30 = numberFrom(rev, "downLast30days")?.toInt(),
        )
    }
}
