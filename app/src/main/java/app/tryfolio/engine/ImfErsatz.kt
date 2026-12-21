package app.tryfolio.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [Globe overall picture 0.73] Fallback chain behind the IMF series: if the IMF does not carry a series for a country or territory,
// the most recent value applies 1. of the World Bank (development indicators, one bulk fetch per metric), 2. of the United Nations
// and 3. of the CIA World Factbook. UN and Factbook are kept as a small dated file in assets/globus/ersatz.json:
// {"stand": "2026-11-09", "w": {"CUB": {"NGDP_RPCH": [2022, 1.8, "UN"], ...}, ...}}. Values older than MAX_ALTER years
// do not count. The result is attached to the IMF data set as Datensatz.ersatz; all places read it via Imf.wert.
object ImfErsatz {
    const val DATEI = "globus/ersatz.json"

    // Identifier in the IMF data set -> identifier of the World Bank and factor to the unit of the IMF series
    // (GDP in billions of dollars, population in millions)
    val WELTBANK: Map<String, Pair<String, Double>> = linkedMapOf(
        Imf.WACHSTUM to ("NY.GDP.MKTP.KD.ZG" to 1.0),
        Imf.INFLATION to ("FP.CPI.TOTL.ZG" to 1.0),
        Imf.ARBEITSLOS to ("SL.UEM.TOTL.ZS" to 1.0),
        Imf.SCHULDEN to ("GC.DOD.TOTL.GD.ZS" to 1.0),
        Imf.HAUSHALT to ("GC.NLD.TOTL.GD.ZS" to 1.0),
        Imf.LEISTUNG to ("BN.CAB.XOKA.GD.ZS" to 1.0),
        Imf.BIP_KOPF_KKP to ("NY.GDP.PCAP.PP.CD" to 1.0),
        Imf.BIP_KOPF to ("NY.GDP.PCAP.CD" to 1.0),
        Imf.BIP to ("NY.GDP.MKTP.CD" to 1e-9),
        Imf.BEVOELKERUNG to ("SP.POP.TOTL" to 1e-6),
    )

    val WELTBANK_KENNUNGEN: List<String> get() = WELTBANK.values.map { it.first }

    // Country (alpha-3) -> identifier -> value from the bundled file; empty for a foreign format
    class Datei(val stand: String, val werte: Map<String, Map<String, Imf.ErsatzWert>>)

    fun parseDataFile(text: String): Datei? = runCatching {
        val w = Laenderrisiken.json.parseToJsonElement(text).jsonObject
        val aus = (w["w"] as JsonObject).mapValues { (_, je) ->
            (je as JsonObject).mapValues { (_, a) ->
                val z: JsonArray = a.jsonArray
                Imf.ErsatzWert(z[0].jsonPrimitive.intOrNull!!, z[1].jsonPrimitive.doubleOrNull!!, z[2].jsonPrimitive.content)
            }
        }
        Datei(w["stand"]?.jsonPrimitive?.content.orEmpty(), aus)
    }.getOrNull()

    // Puts substitute values onto the IMF data set: only for series that the IMF does not carry for the country, or only from long past
    // years (no value from today - MAX_ALTER on), only for countries of the
    // map (laender) and only from years from today - MAX_ALTER on. The World Bank takes precedence, then the file (UN comes before Factbook there).
    fun applyTo(d: Imf.Datensatz, laender: Set<String>, wb: Map<String, Weltbank.Reihe?>, datei: Datei?, heute: Int): Imf.Datensatz {
        val grenze = heute - Imf.MAX_ALTER
        val aus = LinkedHashMap<String, MutableMap<String, Imf.ErsatzWert>>()
        fun setValueOf(kennung: String, land: String, e: Imf.ErsatzWert) {
            if (land !in laender || e.jahr < grenze || e.jahr > heute || !e.wert.isFinite()) return
            if (d.werte[kennung]?.get(land)?.keys?.any { it >= grenze } == true) return
            aus.getOrPut(kennung) { LinkedHashMap() }.putIfAbsent(land, e)
        }
        for ((kennung, wbk) in WELTBANK) {
            val reihe = wb[wbk.first] ?: continue
            for ((land, w) in reihe.werte) setValueOf(kennung, land, Imf.ErsatzWert(w.jahr, w.wert * wbk.second, "WB"))
        }
        datei?.werte?.forEach { (land, je) -> je.forEach { (kennung, e) -> setValueOf(kennung, land, e) } }
        return d.copy(ersatz = aus)
    }
}
