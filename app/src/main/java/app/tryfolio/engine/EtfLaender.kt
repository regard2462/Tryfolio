package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [Globus Depot 0.70] Country shares of ETFs by the index they replicate (assets/globus/etf-laender.json, MSCI
// factsheets and index providers, rounded). Yahoo only names the ten largest positions without country, hence the index route.
object EtfLaender {
    // w: index key to country (alpha-2) and percent; welt: weights of the world index (MSCI ACWI) for comparison
    class Daten(val w: Map<String, Map<String, Double>>, val welt: Map<String, Double>) {
        // Shares (sum 1) of the index; null without an entry
        fun distributionOf(schluessel: String?): Map<String, Double>? =
            w[schluessel]?.takeIf { it.isNotEmpty() }?.let { m -> val s = m.values.sum(); m.mapValues { it.value / s } }
        val weltAnteile: Map<String, Double> get() = welt.mapValues { it.value / welt.values.sum().coerceAtLeast(1e-9) }
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): Daten = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        fun cardOf(e: kotlinx.serialization.json.JsonElement?) =
            e?.jsonObject?.mapValues { (_, v) -> v.jsonPrimitive.doubleOrNull ?: 0.0 } ?: emptyMap()
        Daten(o["w"]!!.jsonObject.mapValues { (_, v) -> cardOf(v) }, cardOf(o["welt"]))
    }.getOrDefault(Daten(emptyMap(), emptyMap()))

    private val OHNE_LAND = setOf("STAATSANLEIHEN", "UNTERNEHMENSANLEIHEN", "GELDMARKT", "ROHSTOFFE")
    private val BREIT = setOf("SEKTORUEBERGREIFEND", "SMALL_CAPS", "MID_CAPS", "")
    private val OHNE_EIN_LAND = Regex("\\bex[ -]?(us|usa|u\\.s\\.|japan|china|uk|europe|emu|eurozone)\\b|excluding|ohne usa")

    // Index key of an ETF: catalog index, otherwise by name, region and industry; null if no country can be derived
    // (worldwide sector funds, gold, money market, bonds).
    fun keyOf(name: String, index: String?, region: String?, branche: String?, daten: Daten): String? {
        if (index != null && index in daten.w) return index
        val n = name.lowercase()
        val b = branche.orEmpty()
        // Funds "ex US", "ex Japan" and similar replicate an index without this country: no matching key
        if (OHNE_EIN_LAND.containsMatchIn(n)) return null
        if (b in OHNE_LAND) return when {
            region == "NORDAMERIKA" && n.contains("treasury") -> "SP500"
            region == "DEUTSCHLAND" -> "DAX"
            else -> null
        }
        return when {
            "pacific ex japan" in n -> "PACXJP"
            "emerging" in n || Regex("\\bem\\b").containsMatchIn(n) -> if (b in BREIT) "MSCIEM" else null
            "japan" in n -> "JP"
            "china" in n -> "CN"
            "india" in n -> "IN"
            "swiss" in n -> "CH"
            ("world" in n || "acwi" in n || "all country" in n || "all-world" in n) && b in BREIT ->
                if ("acwi" in n || "all-world" in n || "all country" in n) "MSCIACWI" else "MSCIWORLD"
            // Canada and Mexico are in the region North America but do not replicate the US index
            region == "NORDAMERIKA" -> if (Regex("canad|mexic").containsMatchIn(n)) null else "SP500"
            region == "DEUTSCHLAND" -> "DAX"
            region == "EUROPA" && b in BREIT -> "MSCIEUROPE"
            region == "SCHWELLENLAENDER" && b in BREIT -> "MSCIEM"
            else -> null
        }
    }
}
