package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Yahoo's sector and industry pages: the heaviest-weighted companies, the sub-industries and the largest funds.
object YahooBranche {
    data class Eintrag(val symbol: String, val name: String, val gewicht: Double?, val bewertung: String = "")
    data class Unter(val schluessel: String, val name: String, val gewicht: Double?)
    data class Blatt(val name: String, val firmen: List<Eintrag>, val unter: List<Unter>, val etfs: List<Eintrag>, val fonds: List<Eintrag>)

    // Yahoo writes the keys in lower case with hyphens: "Financial Services" -> financial-services,
    // "Software - Infrastructure" -> software-infrastructure, "Oil & Gas E&P" -> oil-gas-e&p becomes oil-gas-ep.
    fun keyOf(name: String): String =
        name.trim().lowercase().replace("& ", "").replace("- ", "").replace(", ", " ").replace("&", "").replace(Regex("\\s+"), "-")

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    private fun JsonElement?.numberFrom(): Double? = when (this) {
        is JsonObject -> this["raw"].numberFrom()
        is JsonPrimitive -> doubleOrNull
        else -> null
    }

    private fun listEntries(a: JsonElement?): List<Eintrag> = (a as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        val s = o["symbol"].text().takeIf { it.isNotBlank() } ?: return@mapNotNull null
        Eintrag(s, o["name"].text().ifBlank { s }, o["marketWeight"].numberFrom(), o["rating"].text())
    }

    // Remove truncated or spelled-out share class suffixes (e.g. "Fidelity Advisor OTC Fund - Cla",
    // "Fidelity Advisor OTC Fund - Class A", "Vanguard Tech Fund Admiral Shares"), so that the same fund does not appear several times.
    private val ANTEILSKLASSE = Regex(
        """(?:\s*[-–]\s*(?:Cla\w*|Class\b.*|Inst\w*.*|Adv\w*.*|Inv\w*.*|Ret\w*.*|Shs\b.*|Shares\b.*|Tr\b.*|Ser\w*.*|Adm\w*.*|[A-Z]\d?\b.*)|\s+(?:(?:[A-Z]\s+)?Class\b.*|(?:Admiral|Institutional|Investor|Advisor|Retail|Service)\s+Shares\b.*|Instl\b.*)|\s*[-–]\s*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun fundBaseName(name: String): String {
        val bereinigt = name.trim().replace(ANTEILSKLASSE, "").trim().trimEnd('-', '–', ',').trim()
        return bereinigt.ifEmpty { name.trim() }
    }

    fun dedupeFunds(liste: List<Eintrag>): List<Eintrag> =
        liste.map { it.copy(name = fundBaseName(it.name)) }.distinctBy { it.name.lowercase() }

    fun readFrom(body: String, json: Json = Json { ignoreUnknownKeys = true }): Blatt? = runCatching {
        val d = json.parseToJsonElement(body).jsonObject["data"].obj() ?: return null
        val unter = (d["industries"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val k = o["key"].text().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Unter(k, o["name"].text().ifBlank { k }, o["marketWeight"].numberFrom())
        }
        // Industry pages do not list their companies under topCompanies, but under topPerformingCompanies
        val firmen = listEntries(d["topCompanies"]).ifEmpty { listEntries(d["topPerformingCompanies"]) }
        Blatt(d["name"].text(), firmen, unter, listEntries(d["topETFs"]), dedupeFunds(listEntries(d["topMutualFunds"])))
    }.getOrNull()?.takeIf { it.firmen.isNotEmpty() || it.unter.isNotEmpty() }
}
