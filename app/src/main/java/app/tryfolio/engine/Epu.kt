package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// Economic policy uncertainty (Economic Policy Uncertainty, Baker, Bloom and Davis, CC BY 4.0): share of the
// newspaper articles of a month that mention economy, policy and uncertainty. Plus the index of news about
// stock market volatility (EMV). indikatoren/epu.json (tools/daten/epu.py).
//
// Interface for other evaluations: lesen(text) returns us (from 1900), gl (global, from 1997) and emv (from 1985).
object Epu {

    const val DATEI = "indikatoren/epu.json"
    const val SEITE = "https://www.policyuncertainty.com/"

    // History and rank of the display begin in January 1985 (from then on there is also the index of stock market news)
    val AB: Int = Monatsreihe.monthOf(1985, 1)

    class Datei(val stand: String, val us: Monatsreihe, val gl: Monatsreihe, val emv: Monatsreihe, val zitat: List<String>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val z = w["zitat"] as? JsonObject
        val zitat = listOf("us", "gl", "emv").map { k -> (z?.get(k) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null }
        val us = Monatsreihe.readFrom(w["us"] as? JsonObject) ?: return null
        val gl = Monatsreihe.readFrom(w["gl"] as? JsonObject) ?: return null
        val emv = Monatsreihe.readFrom(w["emv"] as? JsonObject) ?: return null
        if (us.werte.size < 120 || gl.werte.size < 60 || emv.werte.size < 60) null else Datei(stand, us, gl, emv, zitat)
    }.getOrNull()

    // Rank of the last value against the series since `ab` (month); for the USA from 1985, like the history of the display
    fun situationOf(r: Monatsreihe, ab: Int = r.von): Gpr.Lage? {
        val (m, v) = r.lastValueOf() ?: return null
        val p = MonatsreiheRechnung.percentileOf(r, v, ab) ?: return null
        val seit = run {
            var x = m - 1
            var gefunden: Int? = null
            while (x >= maxOf(ab, r.von)) {
                val y = r.valueFor(x)
                if (y != null && y >= v) { gefunden = x; break }
                x--
            }
            gefunden
        }
        return Gpr.Lage(m, v, p, MonatsreiheRechnung.levelOf(p), seit)
    }
}
