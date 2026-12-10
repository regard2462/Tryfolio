package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.InputStream

// Speicherschutz fuer Abrufe aus Wikidata und andere grosse Antworten. Der ganze Eintrag einer grossen Firma (Special:EntityData,
// wbgetentities mit props=claims) ist viele Megabyte gross; als Text und als JSON-Baum belegt er ein Mehrfaches davon. Mehrere
// solche Abrufe gleichzeitig fuellten den Speicher (OutOfMemoryError beim Oeffnen von "Konzern und Leitung"). Darum holt die App
// nur die gebrauchten Aussagen einzeln (wbgetclaims, je Eigenschaft einige Kilobyte) und nacheinander.
object WikidataAnspruch {
    // Groesste Antwort einer einzelnen Eigenschaft
    const val MAX_BYTES = 1_500_000

    fun adresse(id: String, prop: String) = "https://www.wikidata.org/w/api.php?action=wbgetclaims&entity=$id&property=$prop&format=json"

    private val json = Json { ignoreUnknownKeys = true }

    // Die "claims" einer wbgetclaims-Antwort; null, wenn der Text kein JSON dieser Form ist
    internal fun claimsAus(text: String?): JsonObject? = runCatching {
        text?.let { json.parseToJsonElement(it) as? JsonObject }?.get("claims") as? JsonObject
    }.getOrNull()

    // Antworten mehrerer Eigenschaften zu einem claims-Objekt; null, wenn keine Antwort lesbar war
    fun zusammenlegen(antworten: List<String?>): JsonObject? {
        val aus = LinkedHashMap<String, JsonElement>()
        var lesbar = false
        for (a in antworten) {
            val c = claimsAus(a) ?: continue
            lesbar = true
            for ((k, v) in c) if (v is JsonArray && v.isNotEmpty()) aus[k] = v
        }
        return if (lesbar) JsonObject(aus) else null
    }

    // Die genannten Eigenschaften eines Eintrags, nacheinander geholt. hole liefert den Antworttext oder null.
    suspend fun laden(id: String, props: List<String>, pauseMs: Long = 0L, hole: suspend (String) -> String?): JsonObject? {
        val texte = ArrayList<String?>()
        for (p in props) {
            texte += runCatching { hole(adresse(id, p)) }.getOrNull()
            if (pauseMs > 0) delay(pauseMs)
        }
        return zusammenlegen(texte)
    }

    // Hat der Eintrag eine Aussage zu prop (etwa P570, Sterbedatum)? null, wenn die Antwort nicht lesbar war
    fun hatAussage(text: String?, prop: String): Boolean? = claimsAus(text)?.let { (it[prop] as? JsonArray)?.isNotEmpty() == true }

    // Nur ein schwerer Abruf zur Zeit (Eintraege mit allen Aussagen von Staaten, Staedten, Firmen)
    val sperre = Mutex()
}

// Antworten mit hartem Limit: Strom lesen, ohne mehr als max Bytes im Speicher zu halten
object Antwortgrenze {
    // Hoechstens max Bytes; mehr wird nicht gelesen. Liefert die gelesenen Bytes.
    fun lesenBis(s: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(max, 32_768).coerceAtLeast(16))
        val buf = ByteArray(16_384)
        while (out.size() < max) {
            val n = s.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // Wie lesenBis, aber null, wenn der Strom mehr als max Bytes enthaelt: eine abgeschnittene Antwort ist kein gueltiges JSON und
    // wird nie weiterverarbeitet. Gelesen werden dabei hoechstens max + 1 Bytes.
    fun lesenOderNull(s: InputStream, max: Int): ByteArray? = lesenBis(s, max + 1).takeIf { it.size <= max }
}
