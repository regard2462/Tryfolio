package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Product recalls of the US consumer protection agency CPSC (saferproducts.gov, recall interface, without key)
// for manufacturers of consumer goods. For newer recalls the manufacturer field is often empty; the company then appears only
// in the title („Peloton Recalls ..."). The app therefore searches the manufacturer field and the title and checks every hit
// against the company name. Retail chains (field Retailers) do not count.
object Produktrueckrufe {
    const val BASIS = "https://www.saferproducts.gov/RestWebServices/Recall"

    private val branche = Regex(
        "household|personal products|furnishing|appliance|leisure|toy|recreational|apparel manufacturing|footwear|consumer electronics|tools|lawn|housewares",
        RegexOption.IGNORE_CASE,
    )

    // Whether a stock's industry belongs to the consumer goods the CPSC covers (Yahoo industry).
    fun betroffen(industrie: String): Boolean = branche.containsMatchIn(industrie)

    data class Rueckruf(val id: String, val tag: String, val titel: String, val produkt: String, val gefahr: String, val adresse: String)

    private val ALIAS = mapOf(
        "MATTEL" to listOf("FISHER PRICE"),
        "NEWELL BRANDS" to listOf("GRACO", "SUNBEAM", "CROCK POT", "YANKEE CANDLE"),
        "STANLEY BLACK AND DECKER" to listOf("DEWALT", "BLACK AND DECKER", "CRAFTSMAN"),
        "WHIRLPOOL" to listOf("KITCHENAID", "MAYTAG", "JENN AIR"),
    )

    fun namen(firma: String): List<String> = RegisterName.namen(firma, ALIAS)

    // Search terms for manufacturer and title: the first word of each name, for a short first word the first two (without
    // „AND“, because the agency writes „&“).
    fun suchbegriffe(namen: List<String>): List<String> = namen.map { n ->
        val w = n.split(' ')
        if (w[0].length >= 4) w[0] else w.filter { it != "AND" }.take(2).joinToString(" ")
    }.distinct()

    private fun begriff(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    fun herstellerAdresse(suche: String, seit: String) = "$BASIS?format=json&RecallDateStart=$seit&Manufacturer=${begriff(suche)}"

    fun titelAdresse(suche: String, seit: String) = "$BASIS?format=json&RecallDateStart=$seit&RecallTitle=${begriff(suche)}"

    private fun JsonObject.text(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    private fun namenAus(o: JsonObject, feld: String): List<String> =
        o[feld]?.let { runCatching { it.jsonArray.map { x -> x.jsonObject.text("Name") } }.getOrNull() }.orEmpty()

    // Company name without „, of <Ort>“; „a division of X“ stays, RegisterName.passt recognizes the parent.
    fun bereinigt(name: String): String = name.substringBefore(", of ").substringBefore("\n").trim()

    private val TITEL_FIRMA = Regex("^(.*?)\\s+(?:Voluntarily\\s+)?(?:Recalls?|Recalled|Announces?)\\b")

    // Company name before „Recalls“ in the title; empty if the title is structured differently.
    fun titelFirma(titel: String): String = TITEL_FIRMA.find(titel.trim())?.groupValues?.get(1)?.trim().orEmpty()

    // Title names the company: equal, or the company in the title is the start of the name („Peloton“ for „Peloton Interactive“).
    private fun titelPasst(titel: String, namen: List<String>): Boolean {
        val t = Fda.normal(titelFirma(titel))
        if (t.length < 4) return false
        return namen.any { it == t || (t.length >= 5 && it.startsWith("$t ")) }
    }

    // Hazard in keywords: the part of the title after „Due to“, otherwise the first sentence of the hazard text.
    fun gefahr(titel: String, gefahrText: String): String {
        val i = titel.indexOf(" Due to ", ignoreCase = true)
        if (i >= 0) return titel.substring(i + 8).trim()
        return gefahrText.trim().substringBefore(". ").take(120)
    }

    // Recalls from a response that match the company and were published since the reference date.
    fun lesen(text: String, namen: List<String>, seit: String): List<Rueckruf> {
        val liste = runCatching { Json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return emptyList()
        return liste.mapNotNull { e ->
            val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
            val tag = o.text("RecallDate").take(10)
            if (tag < seit) return@mapNotNull null
            val titel = o.text("Title")
            val firmen = (namenAus(o, "Manufacturers") + namenAus(o, "Importers")).map { bereinigt(it) }
            if (firmen.none { RegisterName.passt(it, namen) } && !titelPasst(titel, namen)) return@mapNotNull null
            val p = o["Products"]?.let { runCatching { it.jsonArray.firstOrNull()?.jsonObject }.getOrNull() }
            val gefahrText = o["Hazards"]?.let { runCatching { it.jsonArray.firstOrNull()?.jsonObject?.text("Name") }.getOrNull() }.orEmpty()
            Rueckruf(
                o.text("RecallID").ifBlank { o.text("RecallNumber") }, tag, titel, p?.text("Name").orEmpty().ifBlank { titel },
                gefahr(titel, gefahrText), o.text("URL"),
            )
        }
    }
}
