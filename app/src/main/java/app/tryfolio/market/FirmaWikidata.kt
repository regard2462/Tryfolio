package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.73] Angaben zu einer Firma aus Wikidata (CC0): Mitarbeiterzahl mit Jahr (P1128), Gruendung (P571), Sitz (P159),
// Eigentuemer (P127) und Muttergesellschaft (P749), Website (P856). Gesucht wird nach dem Namen; ein Treffer zaehlt nur, wenn
// der Eintrag wie eine Firma aussieht (keine Person, mindestens eine Firmenangabe). Fehlende Angaben bleiben leer.
object FirmaWikidata {
    @Serializable
    data class Angaben(
        val mitarbeiter: Long? = null, val mitarbeiterJahr: Int? = null, val gegruendet: Int? = null,
        val sitz: String = "", val eigentuemer: String = "", val mutter: String = "", val website: String = "",
        val kennung: String = "",
    ) {
        val leer: Boolean get() = mitarbeiter == null && gegruendet == null && sitz.isBlank() && eigentuemer.isBlank() && mutter.isBlank() && website.isBlank()
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Rohangaben ohne Beschriftung: Verweise auf andere Eintraege stehen noch als Kennung
    class Roh(val kennung: String, val mitarbeiter: Long?, val jahr: Int?, val gegruendet: Int?, val sitz: String?, val eigentuemer: String?, val mutter: String?, val website: String)

    private val FIRMA_HINWEISE = listOf("P1128", "P452", "P414", "P159", "P749", "P127", "P2139", "P571")

    fun suchAdresse(name: String, sprache: String, enc: (String) -> String) =
        "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(name)}&language=$sprache&uselang=$sprache&limit=5&format=json&type=item"

    fun eintraegeAdresse(ids: List<String>, props: String, sprachen: String? = null) =
        "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${ids.joinToString("|")}&props=$props" +
            (sprachen?.let { "&languages=$it" } ?: "") + "&format=json"

    // Kennungen der Suchtreffer in Trefferreihenfolge
    fun treffer(antwort: String): List<String> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["search"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull }
    }.getOrDefault(emptyList())

    private fun wertDaten(anspruch: JsonObject?, prop: String): List<JsonObject> =
        ((anspruch?.get(prop) as? JsonArray).orEmpty()).mapNotNull { it as? JsonObject }

    private fun datenwert(c: JsonObject): JsonObject? = (c["mainsnak"] as? JsonObject)?.get("datavalue")?.let { (it as? JsonObject)?.get("value") as? JsonObject }

    private fun verweis(anspruch: JsonObject?, prop: String): String? =
        wertDaten(anspruch, prop).firstNotNullOfOrNull { datenwert(it)?.get("id")?.jsonPrimitive?.contentOrNull }

    // "+1998-09-04T00:00:00Z" -> 1998; nur ein Jahr gespeichert
    internal fun jahr(zeit: String?): Int? = zeit?.let { Regex("^[+-]?(\\d{1,4})").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    // Antwort von wbgetentities (props=claims): erster Eintrag, der wie eine Firma aussieht
    fun ersteFirma(antwort: String, reihenfolge: List<String>): Roh? = runCatching {
        val eintraege = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject
        for (id in reihenfolge) {
            val e = eintraege[id] as? JsonObject ?: continue
            val a = e["claims"] as? JsonObject ?: continue
            firmaAus(id, a)?.let { return@runCatching it }
        }
        null
    }.getOrNull()

    // Eigenschaften, die die Firmenpruefung und die Angaben brauchen (einzeln geholt, siehe WikidataAnspruch)
    internal val FIRMA_EIGENSCHAFTEN = listOf("P31") + FIRMA_HINWEISE + listOf("P856")

    // Angaben einer Firma aus den Aussagen eines Eintrags; null, wenn der Eintrag keine Firma ist
    internal fun firmaAus(id: String, a: JsonObject): Roh? {
        // Menschen sind keine Firmen
        if (wertDaten(a, "P31").any { datenwert(it)?.get("id")?.jsonPrimitive?.contentOrNull == "Q5" }) return null
        if (FIRMA_HINWEISE.none { a.containsKey(it) }) return null
        // Mitarbeiter: der Wert mit dem juengsten Stichtag (P585), sonst der letzte genannte
        val ma = wertDaten(a, "P1128").mapNotNull { c ->
            val v = datenwert(c)?.get("amount")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
            val q = (c["qualifiers"] as? JsonObject)?.get("P585") as? JsonArray
            val z = q?.firstOrNull()?.let { (it as? JsonObject)?.get("datavalue") }?.let { ((it as? JsonObject)?.get("value") as? JsonObject)?.get("time")?.jsonPrimitive?.contentOrNull }
            Triple(v, jahr(z), z.orEmpty())
        }
        val neuester = ma.maxByOrNull { it.third } ?: ma.lastOrNull()
        val gegruendet = wertDaten(a, "P571").firstNotNullOfOrNull { jahr(datenwert(it)?.get("time")?.jsonPrimitive?.contentOrNull) }
        val web = besteWebseite(wertDaten(a, "P856"))
        return Roh(id, neuester?.first, neuester?.second, gegruendet, verweis(a, "P159"), verweis(a, "P127"), verweis(a, "P749"), web)
    }

    // Beschriftungen (props=labels) zu Kennungen, in der gewuenschten Sprache, sonst Englisch
    fun beschriftungen(antwort: String, sprache: String): Map<String, String> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject.mapNotNull { (id, e) ->
            val l = (e as? JsonObject)?.get("labels") as? JsonObject ?: return@mapNotNull null
            val t = ((l[sprache] ?: l["en"]) as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            id to t
        }.toMap()
    }.getOrDefault(emptyMap())

    // Ein Staat ist keine Muttergesellschaft ("Deutschland" bei der Deutschen Bahn): er steht schon als Eigentuemer da
    private fun istStaat(name: String): Boolean =
        name.isNotBlank() && app.tryfolio.engine.Regionen.LAENDER.any { it.de.equals(name, true) || it.en.equals(name, true) }

    fun zusammen(r: Roh, namen: Map<String, String>): Angaben {
        val mutter = r.mutter?.let { namen[it] }.orEmpty().takeIf { !istStaat(it) }.orEmpty()
        return brauchbar(Angaben(
            r.mitarbeiter, r.jahr, r.gegruendet, r.sitz?.let { namen[it] }.orEmpty(), r.eigentuemer?.let { namen[it] }.orEmpty(),
            mutter, r.website, r.kennung,
        ), java.time.LocalDate.now().year)
    }

    private val GENERISCH = setOf("com", "org", "net", "io", "eu", "info", "int")

    // Arten von Eintraegen, die ein Gebaeude sind (Bahntower, Hochhaus, Burg): als Sitz zaehlt dann der Ort, in dem es steht
    private val GEBAEUDE = setOf("Q41176", "Q11303", "Q811979", "Q13402009", "Q1021645", "Q12518", "Q2087181", "Q16560", "Q23413", "Q57831", "Q3947")

    // Antwort von wbgetentities (props=claims) zum Sitz: ist er ein Gebaeude, die Kennung des Orts (P131), sonst null
    internal fun sitzOrt(antwort: String, sitz: String): String? = runCatching {
        val a = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject[sitz]?.let { (it as? JsonObject)?.get("claims") as? JsonObject } ?: return null
        sitzOrtAus(a)
    }.getOrNull()

    // Wie sitzOrt, aus den Aussagen des Sitzes
    internal fun sitzOrtAus(a: JsonObject): String? {
        val arten = wertDaten(a, "P31").mapNotNull { datenwert(it)?.get("id")?.jsonPrimitive?.contentOrNull }
        if (arten.none { it in GEBAEUDE }) return null
        return verweis(a, "P131")
    }

    // Beste Webseite (P856): Rang "preferred" zuerst, veraltete und beendete Angaben nie, Angaben fuer ein bestimmtes Land oder eine
    // Sprache (Qualifikatoren P407, P1001, P3005) nach den allgemeinen, Adressen mit Landesendung (co.uk, .de) nach denen mit
    // allgemeiner Endung; sonst die erste. Leer ohne brauchbare Angabe.
    internal fun besteWebseite(angaben: List<JsonObject>): String {
        class Kandidat(val url: String, val index: Int, val rang: Int, val speziell: Int, val land: Int)
        val k = angaben.withIndex().mapNotNull { (i, c) ->
            val rang = (c["rank"] as? JsonPrimitive)?.contentOrNull
            if (rang == "deprecated") return@mapNotNull null
            val q = c["qualifiers"] as? JsonObject
            if (q?.containsKey("P582") == true) return@mapNotNull null
            val url = ((c["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return@mapNotNull null
            val speziell = if (q != null && listOf("P407", "P1001", "P3005").any { q.containsKey(it) }) 1 else 0
            val endung = Browserkennung.hostVon(url).substringAfterLast('.')
            Kandidat(url, i, if (rang == "preferred") 0 else 1, speziell, if (endung in GENERISCH) 0 else 1)
        }
        return k.minWithOrNull(compareBy<Kandidat>({ it.rang }, { it.speziell }, { it.land }, { it.index }))?.url.orEmpty()
    }

    // Schwache oder unmoegliche Angaben nicht zeigen: Mitarbeiterzahl unter eins, ueber fuenf Millionen oder aelter als vier Jahre
    // (ohne Stand bleibt sie, mit Jahr steht der Stand dabei), Gruendung in der Zukunft oder vor 1400
    fun brauchbar(a: Angaben, jahrJetzt: Int): Angaben {
        val ma = a.mitarbeiter?.takeIf { it in 1L..5_000_000L && (a.mitarbeiterJahr == null || a.mitarbeiterJahr >= jahrJetzt - 4) }
        return a.copy(mitarbeiter = ma, mitarbeiterJahr = if (ma == null) null else a.mitarbeiterJahr, gegruendet = a.gegruendet?.takeIf { it in 1400..jahrJetzt })
    }

    // Ganzer Weg: Suche, Eintraege der Treffer, Beschriftungen der Verweise. get liefert den Antworttext oder null.
    suspend fun laden(name: String, sprache: String, enc: (String) -> String, get: suspend (String) -> String?): Angaben? {
        // Ohne Antwort (kein Netz) ist das ein Fehlschlag, kein "nichts gefunden": der Aufrufer speichert ihn nicht
        val ids = (get(suchAdresse(name, sprache, enc)) ?: error("Wikidata nicht erreichbar")).let { treffer(it) }.take(5)
        if (ids.isEmpty()) return null
        // Ein Treffer nach dem anderen und nur die gebrauchten Aussagen (nie die vollen Eintraege von fuenf Treffern auf einmal)
        var gefunden: Roh? = null
        for (id in ids) {
            val claims = WikidataAnspruch.laden(id, FIRMA_EIGENSCHAFTEN, 0L, get) ?: error("Wikidata nicht erreichbar")
            gefunden = firmaAus(id, claims)
            if (gefunden != null) break
        }
        var roh: Roh = gefunden ?: return null
        // Sitz ist ein Gebaeude (etwa ein Hochhaus): stattdessen der Ort, in dem es steht
        roh.sitz?.let { sid ->
            val ort = WikidataAnspruch.laden(sid, listOf("P31", "P131"), 0L, get)?.let { sitzOrtAus(it) }
            if (ort != null) roh = Roh(roh.kennung, roh.mitarbeiter, roh.jahr, roh.gegruendet, ort, roh.eigentuemer, roh.mutter, roh.website)
        }
        val verweise = listOfNotNull(roh.sitz, roh.eigentuemer, roh.mutter).distinct()
        val namen = if (verweise.isEmpty()) emptyMap() else get(eintraegeAdresse(verweise, "labels", "$sprache|en"))?.let { beschriftungen(it, sprache) }.orEmpty()
        return zusammen(roh, namen).takeIf { !it.leer }
    }
}
