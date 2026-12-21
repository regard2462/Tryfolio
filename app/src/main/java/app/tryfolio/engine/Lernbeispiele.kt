package app.tryfolio.engine

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToLong

// Today's values of a real stock for the example line below the metric lessons of the finance knowledge section. The web app
// reads them under WEB_PFAD; as long as nothing is computed (no network), the app delivers an empty response and the lesson
// shows no line. Per metric the first stock that has the value counts (portfolio, then watchlist, then large index stocks).
object Lernbeispiele {

    const val WEB_PFAD = "finanzwissen/data/beispiele.json"

    // Large index stocks if portfolio and watchlist yield nothing
    val ERSATZ = listOf("AAPL", "MSFT", "KO")

    // Metrics of a stock; missing values are null. Shares in percent.
    class Aktie(
        val name: String, val kgv: Double?, val dividende: Double?, val schwankung: Double?, val beta: Double?, val marge: Double?,
    )

    @Volatile private var stand: ByteArray? = null

    fun setzen(b: ByteArray?) { stand = b }

    // Response for the web view; without values an empty object
    fun fuerWebansicht(): ByteArray = stand ?: "{}".encodeToByteArray()

    private fun rund(v: Double, stellen: Int): Double {
        var f = 1.0
        repeat(stellen) { f *= 10.0 }
        return (v * f).roundToLong() / f
    }

    private fun gut(v: Double?, auchNegativ: Boolean = false): Double? =
        v?.takeIf { it.isFinite() && (auchNegativ || it > 0.0) && abs(it) < 1e6 }

    // JSON with per metric {name, wert} from the first stock of the order that has the value; null if no metric is available
    fun zusammenstellen(aktien: List<Aktie>): ByteArray? {
        val felder = listOf(
            Triple("pe", 1) { a: Aktie -> gut(a.kgv) },
            Triple("div", 2) { a: Aktie -> gut(a.dividende) },
            Triple("vol", 1) { a: Aktie -> gut(a.schwankung) },
            Triple("beta", 2) { a: Aktie -> gut(a.beta, auchNegativ = true) },
            Triple("marge", 1) { a: Aktie -> gut(a.marge, auchNegativ = true) },
        )
        var treffer = 0
        val o = buildJsonObject {
            for ((schluessel, stellen, wert) in felder) {
                val a = aktien.firstOrNull { it.name.isNotBlank() && wert(it) != null } ?: continue
                treffer++
                put(schluessel, buildJsonObject {
                    put("name", a.name)
                    put("wert", rund(wert(a)!!, stellen))
                })
            }
        }
        return if (treffer == 0) null else o.toString().encodeToByteArray()
    }
}
