package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Sektor- und Branchenseiten von Yahoo: die gewichtigsten Firmen, die Unterbranchen und die groessten Fonds.
object YahooBranche {
    data class Eintrag(val symbol: String, val name: String, val gewicht: Double?, val bewertung: String = "")
    data class Unter(val schluessel: String, val name: String, val gewicht: Double?)
    data class Blatt(val name: String, val firmen: List<Eintrag>, val unter: List<Unter>, val etfs: List<Eintrag>, val fonds: List<Eintrag>)

    // Yahoo schreibt die Schluessel klein mit Bindestrich: "Financial Services" -> financial-services,
    // "Software - Infrastructure" -> software-infrastructure, "Oil & Gas E&P" -> oil-gas-e&p wird zu oil-gas-ep.
    fun schluessel(name: String): String =
        name.trim().lowercase().replace("& ", "").replace("- ", "").replace(", ", " ").replace("&", "").replace(Regex("\\s+"), "-")

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    private fun JsonElement?.zahl(): Double? = when (this) {
        is JsonObject -> this["raw"].zahl()
        is JsonPrimitive -> doubleOrNull
        else -> null
    }

    private fun eintraege(a: JsonElement?): List<Eintrag> = (a as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        val s = o["symbol"].text().takeIf { it.isNotBlank() } ?: return@mapNotNull null
        Eintrag(s, o["name"].text().ifBlank { s }, o["marketWeight"].zahl(), o["rating"].text())
    }

    // Abgeschnittene oder ausgeschriebene Anteilsklassen-Endungen entfernen (z. B. "Fidelity Advisor OTC Fund - Cla",
    // "Fidelity Advisor OTC Fund - Class A", "Vanguard Tech Fund Admiral Shares"), damit derselbe Fonds nicht mehrfach erscheint.
    private val ANTEILSKLASSE = Regex(
        """(?:\s*[-–]\s*(?:Cla\w*|Class\b.*|Inst\w*.*|Adv\w*.*|Inv\w*.*|Ret\w*.*|Shs\b.*|Shares\b.*|Tr\b.*|Ser\w*.*|Adm\w*.*|[A-Z]\d?\b.*)|\s+(?:(?:[A-Z]\s+)?Class\b.*|(?:Admiral|Institutional|Investor|Advisor|Retail|Service)\s+Shares\b.*|Instl\b.*)|\s*[-–]\s*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun fondsBasisName(name: String): String {
        val bereinigt = name.trim().replace(ANTEILSKLASSE, "").trim().trimEnd('-', '–', ',').trim()
        return bereinigt.ifEmpty { name.trim() }
    }

    fun fondsDeduplizieren(liste: List<Eintrag>): List<Eintrag> =
        liste.map { it.copy(name = fondsBasisName(it.name)) }.distinctBy { it.name.lowercase() }

    fun lesen(body: String, json: Json = Json { ignoreUnknownKeys = true }): Blatt? = runCatching {
        val d = json.parseToJsonElement(body).jsonObject["data"].obj() ?: return null
        val unter = (d["industries"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val k = o["key"].text().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Unter(k, o["name"].text().ifBlank { k }, o["marketWeight"].zahl())
        }
        // Branchenseiten nennen ihre Firmen unter topCompanies nicht, sondern unter topPerformingCompanies
        val firmen = eintraege(d["topCompanies"]).ifEmpty { eintraege(d["topPerformingCompanies"]) }
        Blatt(d["name"].text(), firmen, unter, eintraege(d["topETFs"]), fondsDeduplizieren(eintraege(d["topMutualFunds"])))
    }.getOrNull()?.takeIf { it.firmen.isNotEmpty() || it.unter.isNotEmpty() }
}
