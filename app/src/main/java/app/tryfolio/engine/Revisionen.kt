package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

// [0.83] Schaetzungsrevisionen: Entwicklung der Analysten-Gewinnschaetzung (EPS) fuer das laufende (0y) und das naechste
// Jahr (+1y) vor 90, 60, 30 und 7 Tagen und heute, dazu die Zahl der Aufwaerts- und Abwaertsrevisionen der letzten 7 und
// 30 Tage. Quelle: Yahoo quoteSummary, Modul earningsTrend (epsTrend, epsRevisions). Rein rechnend, ohne Netz.
// Fehlende Werte bleiben null: Yahoo schreibt "{}" fuer "keine Angabe", "{raw: 0}" ist eine echte Null.
object Revisionen {

    // Unter diesem Anteil (in Prozent) der Gewinnschaetzung von vor 90 Tagen gilt sie als unveraendert
    const val UNVERAENDERT_PROZENT = 0.5

    // Groessere Prozentzahlen sagen bei einer Schaetzung nahe null nichts mehr aus: es bleibt bei der Richtung
    const val MAX_PROZENT = 999.0

    @Serializable
    data class Eingabe(
        val periode: String,
        // Ende des Geschaeftsjahrs als Text (2027-09-30), leer ohne Angabe
        val jahrEnde: String = "",
        val waehrung: String = "",
        val analysten: Int? = null,
        val heute: Double? = null, val vor7: Double? = null, val vor30: Double? = null, val vor60: Double? = null, val vor90: Double? = null,
        val hoch7: Int? = null, val hoch30: Int? = null, val runter7: Int? = null, val runter30: Int? = null,
    )

    enum class Richtung { STEIGEND, FALLEND, UNVERAENDERT }

    // verlauf: (Tage zurueck, Gewinnschaetzung), aelteste zuerst, nur vorhandene Punkte; null bei weniger als zwei
    class Zeile(
        val periode: String, val jahr: Int?, val waehrung: String, val analysten: Int?,
        val richtung: Richtung?, val prozent90: Double?, val verlauf: List<Pair<Int, Double>>,
        val hoch7: Int?, val runter7: Int?, val hoch30: Int?, val runter30: Int?,
    ) {
        val laufendesJahr: Boolean get() = periode == "0y"
    }

    // Richtung und Prozent ueber 90 Tage. Der Nenner ist der Betrag der Schaetzung von vor 90 Tagen, damit eine
    // Verlustschaetzung, die kleiner wird, als Anstieg gilt (-2,00 auf -1,00 ist plus 50 Prozent).
    fun richtung(heute: Double?, vor90: Double?): Pair<Richtung, Double?>? {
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

    // null, wenn weder eine Richtung noch eine Revision vorliegt (dann erscheint nichts)
    fun auswerten(e: Eingabe): Zeile? {
        val r = richtung(e.heute, e.vor90)
        val punkte = listOf(90 to e.vor90, 60 to e.vor60, 30 to e.vor30, 7 to e.vor7, 0 to e.heute)
            .mapNotNull { (t, v) -> v?.takeIf { it.isFinite() }?.let { t to it } }
        // Eine Zaehlung gilt nur, wenn beide Seiten (hoch und runter) da sind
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

    // Laufendes Jahr zuerst, dann das naechste; Perioden ohne Daten fehlen
    fun alle(eingaben: List<Eingabe>): List<Zeile> =
        listOf("0y", "+1y").mapNotNull { p -> eingaben.firstOrNull { it.periode == p }?.let { auswerten(it) } }

    private fun zahl(o: JsonObject?, key: String): Double? = ((o?.get(key) as? JsonObject)?.get("raw") as? JsonPrimitive)?.doubleOrNull

    private fun text(o: JsonObject?, key: String): String =
        (o?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    // Liest quoteSummary.result[0].earningsTrend.trend; nur die Perioden 0y und +1y
    fun lesen(trend: JsonArray?): List<Eingabe> = trend.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val periode = text(o, "period").takeIf { it == "0y" || it == "+1y" } ?: return@mapNotNull null
        val eps = o["epsTrend"] as? JsonObject
        val rev = o["epsRevisions"] as? JsonObject
        // Yahoo schreibt downLast7Days mit grossem D, die anderen drei klein
        Eingabe(
            periode = periode,
            jahrEnde = text(o, "endDate"),
            waehrung = text(eps, "epsTrendCurrency").ifBlank { text(rev, "epsRevisionsCurrency") },
            analysten = zahl(o["earningsEstimate"] as? JsonObject, "numberOfAnalysts")?.toInt(),
            heute = zahl(eps, "current"), vor7 = zahl(eps, "7daysAgo"), vor30 = zahl(eps, "30daysAgo"),
            vor60 = zahl(eps, "60daysAgo"), vor90 = zahl(eps, "90daysAgo"),
            hoch7 = zahl(rev, "upLast7days")?.toInt(), hoch30 = zahl(rev, "upLast30days")?.toInt(),
            runter7 = zahl(rev, "downLast7Days")?.toInt(), runter30 = zahl(rev, "downLast30days")?.toInt(),
        )
    }
}
