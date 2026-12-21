package app.tryfolio.engine

import app.tryfolio.engine.LaenderPolitik.Text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// [Global institutions 0.81] Info cards on UN, WHO, IMF, WTO and other institutions, bundled in
// assets/globus/institutionen.json (tools/politik/institutionen.py). Fields per card:
//   id, k short name, g group, n name, z purpose, a key statement for investors, s seat, y founding, w website,
//   l leadership {a office, n name}, t dates and reports, m members (ISO alpha-3), mn number of members.
// Texts are either plain text or {"de":..,"en":..}.
object Institutionen {
    const val DATEI = "globus/institutionen.json"

    class Leitung(val amt: Text?, val name: String?)

    class Karte(
        val id: String, val kurz: String, val gruppe: String, val name: Text, val zweck: Text, val anleger: Text, val sitz: Text?,
        val jahr: Int?, val web: String?, val leitung: Leitung?, val termine: Text?, val mitglieder: List<String>, val anzahl: Int,
    ) {
        val mitglieder3: Set<String> by lazy { mitglieder.toHashSet() }
    }

    class Quelle(val name: String, val url: String?)

    class Datei(val stand: String, val quellen: List<Quelle>, val karten: List<Karte>)

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.localizedText(): Text? = when (this) {
        is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }?.let { Text(it, it) }
        is JsonObject -> {
            val d = (this["de"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val e = (this["en"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (d.isBlank() && e.isBlank()) null else Text(d.ifBlank { e }, e.ifBlank { d })
        }
        else -> null
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    // Only addresses with https are taken over: the app opens nothing else
    private fun addressFrom(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    // A file without a card is invalid (an empty response must never replace the built-in file).
    fun readFrom(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val karten = (w["o"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["id"].str() ?: return@mapNotNull null
            val name = o["n"].localizedText() ?: return@mapNotNull null
            val zweck = o["z"].localizedText() ?: return@mapNotNull null
            val anleger = o["a"].localizedText() ?: return@mapNotNull null
            val leitung = (o["l"] as? JsonObject)?.let { l ->
                val amt = l["a"].localizedText()
                val n = l["n"].str()
                if (amt == null && n == null) null else Leitung(amt, n)
            }
            val alle = (o["m"] as? JsonArray).orEmpty().mapNotNull { it.str()?.takeIf { a -> a.length == 3 } }
            // Members that have withdrawn (the file's state may be older) no longer count
            val weg = AUSTRITTE[id].orEmpty()
            val mit = alle.filter { it !in weg }
            Karte(
                id, o["k"].str() ?: id, o["g"].str().orEmpty(), name, zweck, anleger, o["s"].localizedText(),
                (o["y"] as? JsonPrimitive)?.intOrNull, addressFrom(o["w"].str()), leitung, o["t"].localizedText(), mit,
                ((o["mn"] as? JsonPrimitive)?.intOrNull?.minus(alle.size - mit.size) ?: mit.size).coerceAtLeast(mit.size),
            )
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, addressFrom(qo["u"].str()))
        }
        if (karten.isEmpty()) null else Datei(w["stand"].str().orEmpty(), quellen, karten)
    }.getOrNull()

    // Cards in which a country (alpha-3) is a member, in the order of the file
    // The Fed is an authority and not a membership: it is not listed under "Mitglied in" (member of)
    fun cardsOfCountry(d: Datei, a3: String): List<Karte> = d.karten.filter { a3 in it.mitglieder3 && it.id != "fed" }

    // Withdrawal of the USA from the World Health Organization, effective since 22.01.2026
    private val AUSTRITTE: Map<String, Set<String>> = mapOf("who" to setOf("USA"))

    // "Leitung: Generalsekretaer Name" (leadership: secretary-general name): office and name, as far as available
    fun leadershipText(l: Leitung, deutsch: Boolean): String = listOfNotNull(l.amt?.je(deutsch), l.name).joinToString(" ")
}
