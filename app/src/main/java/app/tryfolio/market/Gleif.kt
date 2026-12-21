package app.tryfolio.market

import app.tryfolio.engine.Schrift
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Corporate parent of a company from the register of legal entity identifiers (GLEIF, api.gleif.org, without a key,
// CC0): via the ISIN to the LEI of the security, then the record of the ultimate (otherwise the direct) parent. If a
// company reports no parent or names an exception reason, there is nothing to show.
object Gleif {
    const val BASIS = "https://api.gleif.org/api/v1"

    fun leiSuche(isin: String) = "$BASIS/lei-records?filter%5Bisin%5D=$isin"

    class Satz(val lei: String, val name: String, val land: String, val direkt: String?, val oberste: String?)

    @Serializable
    class Mutter(val lei: String, val name: String, val land: String)

    // mutter null: no parent reported; abgerufen in ms
    @Serializable
    class Eintrag(val abgerufen: Long = 0L, val isin: String = "", val mutter: Mutter? = null, val land: String = "")

    @Serializable
    class Datei(val werte: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    // Country of domicile per ISIN, as far as already loaded (company reports, group loader); readable without a fetch for assigning the insider filings
    private val laender = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun landMerken(isin: String, land: String) {
        val l = land.trim().uppercase()
        if (isin.length == 12 && l.length == 2) laender[isin.uppercase()] = l
    }

    fun land(isin: String): String = laender[isin.uppercase()].orEmpty()

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // [0.80] Name for display, Latin: the legal name if it is written in Latin script. Otherwise the transliteration (preferred,
    // then automatic ASCII transliteration) or the name in Latin script from the other names (alternative legal name,
    // trading name); without one the legal name stays. entity: the field "entity" of a record.
    fun anzeigeName(entity: JsonObject): String? {
        val recht = entity["legalName"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: return null
        if (Schrift.istLateinisch(recht)) return recht
        fun namen(feld: String): List<Pair<String, String>> = (entity[feld] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val n = o["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && Schrift.istLateinisch(it) } ?: return@mapNotNull null
            n to o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        val umschrift = namen("transliteratedOtherNames")
        val weitere = namen("otherNames")
        fun art(l: List<Pair<String, String>>, t: String) = l.firstOrNull { it.second == t }?.first
        return art(umschrift, "PREFERRED_ASCII_TRANSLITERATED_LEGAL_NAME")
            ?: art(weitere, "ALTERNATIVE_LANGUAGE_LEGAL_NAME")
            ?: art(umschrift, "AUTO_ASCII_TRANSLITERATED_LEGAL_NAME")
            ?: umschrift.firstOrNull { it.second.contains("TRANSLITERATED") }?.first
            ?: art(umschrift, "TRADING_OR_OPERATING_NAME") ?: art(weitere, "TRADING_OR_OPERATING_NAME")
            ?: recht
    }

    private fun satz(o: JsonObject): Satz? {
        val a = o["attributes"]?.jsonObject ?: return null
        val lei = a["lei"]?.jsonPrimitive?.contentOrNull ?: o["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val e = a["entity"]?.jsonObject ?: return null
        val name = anzeigeName(e) ?: return null
        val land = e["legalAddress"]?.jsonObject?.get("country")?.jsonPrimitive?.contentOrNull.orEmpty()
        val rel = o["relationships"]?.jsonObject
        fun link(k: String) = rel?.get(k)?.jsonObject?.get("links")?.jsonObject?.get("lei-record")?.jsonPrimitive?.contentOrNull
        return Satz(lei, name, land, link("direct-parent"), link("ultimate-parent"))
    }

    // First record of an answer: list (search) or single record (parent)
    fun satzLesen(text: String): Satz? = runCatching {
        val d: JsonElement = json.parseToJsonElement(text).jsonObject["data"] ?: return null
        val o = if (d is kotlinx.serialization.json.JsonArray) d.firstOrNull()?.jsonObject else d.jsonObject
        o?.let { satz(it) }
    }.getOrNull()

    // Parent that differs from the security itself
    fun mutterVon(eigen: Satz, mutter: Satz?): Mutter? {
        if (mutter == null || mutter.lei == eigen.lei) return null
        if (SecBericht.nameKern(mutter.name) == SecBericht.nameKern(eigen.name)) return null
        return Mutter(mutter.lei, mutter.name, mutter.land)
    }
}
