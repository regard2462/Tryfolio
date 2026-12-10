package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Arzneimittel-Lieferengpaesse und Krypto-Governance:
// 1. openFDA Drug Shortages (CC0, ohne Schluessel, 1.000 Abrufe am Tag je IP): Engpaesse je Hersteller. Die Abfrage nutzt das
//    Feld company_name (openFDA kennt keine Suche ohne Feldnamen).
// 2. DefiLlama Hacks (ohne Schluessel): Sicherheitsvorfaelle in Krypto-Protokollen, Betrag in Dollar, Zeit in Unix-Sekunden.
// 3. Snapshot Hub (GraphQL, ohne Schluessel): Abstimmungen eines DAO. Der Raumname (zum Beispiel „aavedao.eth“) kommt vom
//    Aufrufer, einen Standardraum gibt es nicht.
object GesundheitKryptoApi {

    const val FDA_QUELLE = "U.S. Food and Drug Administration, openFDA Drug Shortages"
    const val HACKS_QUELLE = "DefiLlama, Hacks"
    const val SNAPSHOT_QUELLE = "Snapshot"

    const val HACKS_ADRESSE = "https://api.llama.fi/hacks"
    const val SNAPSHOT_ADRESSE = "https://hub.snapshot.org/graphql"

    private const val CACHE_MS = 6L * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // status: Current (laufender Engpass), To Be Discontinued, Resolved. datum im Format JJJJ-MM-TT (die FDA liefert MM/TT/JJJJ).
    data class Engpass(val wirkstoff: String, val status: String, val firma: String, val datum: String?, val grund: String?) {
        val laufend: Boolean get() = status.equals("Current", ignoreCase = true)
    }

    data class Vorfall(val name: String, val datum: String, val schadenUsd: Double?, val art: String, val ketten: List<String>, val bruecke: Boolean)

    data class Abstimmung(val id: String, val raum: String, val titel: String, val status: String, val stimmen: Int)

    // MM/TT/JJJJ nach JJJJ-MM-TT; alles andere bleibt null.
    internal fun fdaDatum(roh: String?): String? {
        val t = roh?.trim().orEmpty().split('/')
        if (t.size != 3) return null
        val m = t[0].toIntOrNull() ?: return null
        val d = t[1].toIntOrNull() ?: return null
        val j = t[2].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31 || j !in 1900..2200) return null
        return "%04d-%02d-%02d".format(j, m, d)
    }

    fun parseEngpaesse(text: String): List<Engpass> = runCatching {
        val arr = json.parseToJsonElement(text).jsonObject["results"] as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun f(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            val wirkstoff = f("generic_name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Engpass(wirkstoff, f("status").orEmpty(), f("company_name").orEmpty(), fdaDatum(f("update_date")), f("shortage_reason")?.takeIf { it.isNotBlank() })
        }
    }.getOrDefault(emptyList())

    // Firmenname in Anfuehrungszeichen als Suchwert; Anfuehrungszeichen und Backslashes im Namen fallen weg.
    fun engpassAdresse(firma: String, limit: Int = 100): String? {
        val n = firma.replace("\"", " ").replace("\\", " ").trim()
        if (n.length < 3) return null
        return "https://api.fda.gov/drug/shortages.json?search=" + java.net.URLEncoder.encode("company_name:\"$n\"", "UTF-8") + "&limit=" + limit.coerceIn(1, 1000)
    }

    // Nur die Eintraege, deren Herstellername zur Firma passt (Fda.passt kennt Toechter wie Hospira bei Pfizer).
    fun nurFirma(liste: List<Engpass>, firma: String): List<Engpass> {
        val namen = Fda.namen(firma)
        return liste.filter { Fda.passt(it.firma, namen) }
    }

    fun parseHacks(text: String): List<Vorfall> = runCatching {
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sek = o["date"]?.jsonPrimitive?.let { it.contentOrNull?.toDoubleOrNull() }?.toLong() ?: return@mapNotNull null
            val ketten = when (val c = o["chain"]) {
                is JsonArray -> c.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> listOfNotNull(c.contentOrNull)
                else -> emptyList()
            }
            Vorfall(
                name = name,
                datum = java.time.Instant.ofEpochSecond(sek).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString(),
                schadenUsd = o["amount"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 },
                art = o["classification"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ketten = ketten,
                bruecke = (o["bridgeHack"] as? JsonPrimitive)?.contentOrNull == "true",
            )
        }.sortedByDescending { it.datum }
    }.getOrDefault(emptyList())

    // Die juengsten Vorfaelle, bei gleichem Datum der groessere Schaden zuerst.
    fun juengsteVorfaelle(liste: List<Vorfall>, n: Int = 10): List<Vorfall> =
        liste.sortedWith(compareByDescending<Vorfall> { it.datum }.thenByDescending { it.schadenUsd ?: 0.0 }).take(n)

    // Summe der bekannten Schaeden seit einem Datum (JJJJ-MM-TT, Textvergleich genuegt im ISO-Format).
    fun schadenSeit(liste: List<Vorfall>, seit: String): Double = liste.filter { it.datum >= seit }.sumOf { it.schadenUsd ?: 0.0 }

    private val RAUM = Regex("^[A-Za-z0-9._-]{3,64}$")
    fun raumGueltig(raum: String): Boolean = RAUM.matches(raum.trim())

    // GraphQL-Anfrage mit Variablen im Koerper; der Raum geht nie in den Anfragetext selbst.
    fun snapshotAnfrage(raum: String, limit: Int = 10): String? {
        val r = raum.trim()
        if (!raumGueltig(r)) return null
        val query = "query(\$raum: String!, \$n: Int!) { proposals(first: \$n, where: { space_in: [\$raum] }, orderBy: \"created\", orderDirection: desc) { id title state votes space { id } } }"
        val o = JsonObject(mapOf(
            "query" to JsonPrimitive(query),
            "variables" to JsonObject(mapOf("raum" to JsonPrimitive(r), "n" to JsonPrimitive(limit.coerceIn(1, 50)))),
        ))
        return o.toString()
    }

    fun parseAbstimmungen(text: String): List<Abstimmung> = runCatching {
        val props = ((json.parseToJsonElement(text).jsonObject["data"] as? JsonObject)?.get("proposals")) as? JsonArray ?: return emptyList()
        props.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            Abstimmung(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                raum = (o["space"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty(),
                titel = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                status = o["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                stimmen = o["votes"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }.getOrDefault(emptyList())

    private class Eintrag<T>(val zeit: Long, val wert: T)
    private val engpassCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<List<Engpass>>>()
    @Volatile private var hacksCache: Eintrag<List<Vorfall>>? = null
    private val abstimmungCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<List<Abstimmung>>>()

    suspend fun engpaesseLaden(firma: String): List<Engpass> {
        val url = engpassAdresse(firma) ?: return emptyList()
        val jetzt = System.currentTimeMillis()
        engpassCache[url]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val text = runCatching { api.anfrage(url, kopf, max = 1_500_000) }.getOrNull()
        // Keine Treffer meldet openFDA mit 404; das ist ein leeres Ergebnis, kein Fehler
        if (text != null && text.code == 404) { engpassCache[url] = Eintrag(jetzt, emptyList()); return emptyList() }
        val liste = text?.takeIf { it.ok }?.text?.let(::parseEngpaesse)?.let { nurFirma(it, firma) }
        if (liste != null) engpassCache[url] = Eintrag(jetzt, liste)
        return liste ?: engpassCache[url]?.wert.orEmpty()
    }

    suspend fun hacksLaden(): List<Vorfall> {
        val jetzt = System.currentTimeMillis()
        hacksCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val liste = runCatching { api.anfrage(HACKS_ADRESSE, kopf, max = 3_000_000).takeIf { it.ok }?.text }.getOrNull()?.let(::parseHacks).orEmpty()
        if (liste.isNotEmpty()) hacksCache = Eintrag(jetzt, liste)
        return liste.ifEmpty { hacksCache?.wert.orEmpty() }
    }

    suspend fun abstimmungenLaden(raum: String, limit: Int = 10): List<Abstimmung> {
        val body = snapshotAnfrage(raum, limit) ?: return emptyList()
        val jetzt = System.currentTimeMillis()
        abstimmungCache[body]?.takeIf { jetzt - it.zeit < 30L * 60_000L }?.let { return it.wert }
        val liste = runCatching { api.anfrage(SNAPSHOT_ADRESSE, kopf, json = body, max = 400_000).takeIf { it.ok }?.text }.getOrNull()?.let(::parseAbstimmungen)
        if (liste != null) abstimmungCache[body] = Eintrag(jetzt, liste)
        return liste ?: abstimmungCache[body]?.wert.orEmpty()
    }
}
