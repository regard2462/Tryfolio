package app.tryfolio.engine

import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Armed conflicts according to the UCDP/PRIO Armed Conflict Dataset (CC BY 4.0), bundled in assets/globus/konflikte.json:
// {"jahr": 2025, "v": "26.1", "k": {"MMR": [["Government of Myanmar (Burma)", "KNU", 1], ...]}}. Key ISO alpha-3.
object Konflikte {
    const val DATEI = "globus/konflikte.json"

    // stufe: 1 = 25 to 999 battle deaths in the year, 2 = from 1000
    class Konflikt(val seiteA: String, val seiteB: String, val stufe: Int)
    class Stand(val jahr: Int, val version: String, val nachLand: Map<String, List<Konflikt>>)

    fun readFrom(text: String): Stand? = runCatching {
        val w = Laenderrisiken.json.parseToJsonElement(text).jsonObject
        val k = w["k"]!!.jsonObject.mapValues { (_, v) ->
            v.jsonArray.map { e ->
                val a = e.jsonArray
                Konflikt(a[0].jsonPrimitive.content, a[1].jsonPrimitive.content, a[2].jsonPrimitive.intOrNull ?: 1)
            }
        }
        Stand(w["jahr"]!!.jsonPrimitive.int, w["v"]?.jsonPrimitive?.content.orEmpty(), k)
    }.getOrNull()

    // [0.90] Yemen: the UCDP data list the Houthis, who have held Sanaa since 2015, as "Government of Yemen (North Yemen)" and the
    // internationally recognised government (Presidential Council) as "Forces of the Presidential Leadership Council". "Yemen against
    // Presidential Council" and "USA against Yemen" read like a war against the state. Source: ucdp.uu.se/conflict/230, /16099, /16470.
    private val JEMEN_SEITEN: Map<String, Pair<String, String>> = mapOf(
        "Government of Yemen (North Yemen)" to ("Huthi-Regierung in Sanaa" to "Houthi government in Sanaa"),
        "Forces of the Presidential Leadership Council" to ("Truppen des Präsidialrats (anerkannte Regierung)" to "Presidential Leadership Council forces (recognised government)"),
        "STC" to ("Südlicher Übergangsrat (STC)" to "Southern Transitional Council (STC)"),
    )

    // Heavier ones first
    fun forItem(s: Stand, land: GlobusLand): List<Konflikt> = s.nachLand[land.a3].orEmpty().sortedByDescending { it.stufe }

    // [Globe overview 0.73] Conflicts that take place in the country or in which the country is attacked. If a country is only
    // one of several governments on the attacking side (operation in a foreign country, e.g. USA and United Kingdom in
    // Yemen), the conflict is not attributed to it; the data list it under every participating country.
    fun conflictsInCountry(s: Stand, land: GlobusLand): List<Konflikt> {
        val eigene = Laenderrisiken.keyOf(land).toSet()
        return forItem(s, land).filterNot { k ->
            val regierungen = governmentSides(k.seiteA)
            regierungen.size >= 2 && regierungen.any { Laenderrisiken.norm(it) in eigene || Laenderrisiken.norm(it.substringBefore('(')) in eigene }
        }
    }

    // "Government of A, Government of B" yields [A, B]; sides without a government (groups) yield an empty list.
    private fun governmentSides(seite: String): List<String> =
        if (!seite.startsWith("Government of ")) emptyList()
        else seite.removePrefix("Government of ").split(", Government of ").map { it.trim() }

    // "Government of X" becomes "Regierung X" (de) or stays (en); short forms of the groups stay as they are.
    fun pageFor(text: String, deutsch: Boolean): String =
        if (deutsch) text.replace("Government of ", "Regierung ") else text

    // [Country sheet 0.70] Side of a conflict in the app language and short: "Government of Russia (Soviet Union)" becomes
    // "Russland" (country name of the map), unknown governments "Regierung X"; groups stay as they are.
    fun displayConflictSide(text: String, karte: GlobusKarte?, deutsch: Boolean): String {
        JEMEN_SEITEN[text]?.let { return if (deutsch) it.first else it.second }
        // Several governments on one side ("Government of A, Government of B"): each individually, joined with "und"
        if (text.contains(", Government of ")) {
            return text.split(", ").map { displayConflictSide(it.trim(), karte, deutsch) }.joinToString(if (deutsch) " und " else " and ")
        }
        val rest = text.removePrefix("Government of ").trim()
        if (rest == text) return text
        val ohneKlammer = rest.substringBefore('(').trim()
        val gesucht = setOf(Laenderrisiken.norm(rest), Laenderrisiken.norm(ohneKlammer))
        val land = karte?.laender?.firstOrNull { l -> Laenderrisiken.keyOf(l).any { it in gesucht } }
        if (land != null) return land.name(deutsch)
        return (if (deutsch) "Regierung " else "") + ohneKlammer.let { n -> if (deutsch) n.replace("United States of America", "USA").replace("United Kingdom", "Vereinigtes Königreich") else n }
    }
}
