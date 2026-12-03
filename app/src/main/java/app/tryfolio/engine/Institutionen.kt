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

// [Globale Institutionen 0.81] Infokarten zu UN, WHO, IWF, WTO und weiteren Institutionen, gebuendelt in
// assets/globus/institutionen.json (tools/politik/institutionen.py). Felder je Karte:
//   id, k Kurzname, g Gruppe, n Name, z Zweck, a Kernaussage fuer Anleger, s Sitz, y Gruendung, w Webseite,
//   l Leitung {a Amt, n Name}, t Termine und Berichte, m Mitglieder (ISO alpha-3), mn Zahl der Mitglieder.
// Texte stehen als einfacher Text oder als {"de":..,"en":..}.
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

    private fun JsonElement?.txt(): Text? = when (this) {
        is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }?.let { Text(it, it) }
        is JsonObject -> {
            val d = (this["de"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val e = (this["en"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (d.isBlank() && e.isBlank()) null else Text(d.ifBlank { e }, e.ifBlank { d })
        }
        else -> null
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    // Nur Adressen mit https werden uebernommen: die App oeffnet nichts anderes
    private fun adresse(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    // Eine Datei ohne Karte ist ungueltig (eine leere Antwort darf die eingebaute Datei nie ersetzen).
    fun lesen(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val karten = (w["o"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["id"].str() ?: return@mapNotNull null
            val name = o["n"].txt() ?: return@mapNotNull null
            val zweck = o["z"].txt() ?: return@mapNotNull null
            val anleger = o["a"].txt() ?: return@mapNotNull null
            val leitung = (o["l"] as? JsonObject)?.let { l ->
                val amt = l["a"].txt()
                val n = l["n"].str()
                if (amt == null && n == null) null else Leitung(amt, n)
            }
            val alle = (o["m"] as? JsonArray).orEmpty().mapNotNull { it.str()?.takeIf { a -> a.length == 3 } }
            // Ausgetretene Mitglieder (Stand der Datei kann aelter sein) zaehlen nicht mehr
            val weg = AUSTRITTE[id].orEmpty()
            val mit = alle.filter { it !in weg }
            Karte(
                id, o["k"].str() ?: id, o["g"].str().orEmpty(), name, zweck, anleger, o["s"].txt(),
                (o["y"] as? JsonPrimitive)?.intOrNull, adresse(o["w"].str()), leitung, o["t"].txt(), mit,
                ((o["mn"] as? JsonPrimitive)?.intOrNull?.minus(alle.size - mit.size) ?: mit.size).coerceAtLeast(mit.size),
            )
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, adresse(qo["u"].str()))
        }
        if (karten.isEmpty()) null else Datei(w["stand"].str().orEmpty(), quellen, karten)
    }.getOrNull()

    // Karten, in denen ein Land (alpha-3) Mitglied ist, in der Reihenfolge der Datei
    // Die Fed ist eine Behoerde und keine Mitgliedschaft: sie steht nicht unter "Mitglied in"
    fun vonLand(d: Datei, a3: String): List<Karte> = d.karten.filter { a3 in it.mitglieder3 && it.id != "fed" }

    // Austritt der USA aus der Weltgesundheitsorganisation, wirksam seit 22.01.2026
    private val AUSTRITTE: Map<String, Set<String>> = mapOf("who" to setOf("USA"))

    // "Leitung: Generalsekretaer Name": Amt und Name, soweit vorhanden
    fun leitungText(l: Leitung, deutsch: Boolean): String = listOfNotNull(l.amt?.je(deutsch), l.name).joinToString(" ")
}
