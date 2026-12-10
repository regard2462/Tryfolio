package app.tryfolio.market

// [0.88] Eine Stelle fuer den Sprachrueckfall bei Wikipedia: ist die App deutsch und es gibt keinen deutschen Artikel, gilt der
// englische. Reine Logik ohne Netz (Reihenfolge, Titel aus Wikidata-Sitelinks, Adressen, Kodierung) und eine Schleife, die die
// Sprachen nacheinander versucht. Nur eine bestaetigt fehlende Seite (404, "missing", kein Sitelink, Begriffsklaerung, leerer
// Text) fuehrt zur naechsten Sprache; ohne Antwort (kein Netz, 403, 429, Serverfehler) gibt es keinen zweiten Abruf und nichts
// wird als "fehlt" gemerkt. Englische App: nur Englisch, wo der Aufrufer nichts anderes verlangt.
object WikiRueckfall {
    // DA: Artikel vorhanden, FEHLT: bestaetigt kein Artikel, UNBEKANNT: keine brauchbare Antwort
    enum class Stand { DA, FEHLT, UNBEKANNT }

    // Antwort eines Versuchs: Stand und, bei DA, der Wert (Auszug, Seite ...)
    class Versuch<out T : Any>(val stand: Stand, val wert: T? = null) {
        companion object {
            fun <T : Any> da(wert: T): Versuch<T> = Versuch(Stand.DA, wert)
            val fehlt: Versuch<Nothing> = Versuch(Stand.FEHLT)
            val unbekannt: Versuch<Nothing> = Versuch(Stand.UNBEKANNT)
        }
    }

    sealed class Wahl<out T : Any> {
        // Artikel in dieser Sprache gefunden; rueckfall: nicht die erste Sprache der Reihe
        class Gefunden<T : Any>(val sprache: String, val wert: T, val rueckfall: Boolean) : Wahl<T>()
        // In allen Sprachen der Reihe bestaetigt kein Artikel (darf gemerkt werden)
        object Nichts : Wahl<Nothing>()
        // Eine Antwort fehlte: kein Rueckfall, nichts merken
        object Unbekannt : Wahl<Nothing>()
    }

    // Sprachen in der Reihenfolge des Versuchs. Deutsch: de, dann en. Englisch: en; mit gegenrichtung danach de.
    fun reihe(deutsch: Boolean, gegenrichtung: Boolean = false): List<String> =
        if (deutsch) listOf("de", "en") else if (gegenrichtung) listOf("en", "de") else listOf("en")

    // Titel der Sprache aus den Sitelinks eines Wikidata-Eintrags (Schluessel "dewiki", "enwiki")
    fun sitelink(seiten: Map<String, String>, sprache: String): String? = seiten[sprache + "wiki"]?.takeIf { it.isNotBlank() }

    // Erste Sprache der Reihe mit Sitelink: (Sprache, Titel); null ohne Sitelink in allen Sprachen der Reihe
    fun ausSitelinks(seiten: Map<String, String>, reihe: List<String>): Pair<String, String>? =
        reihe.firstNotNullOfOrNull { l -> sitelink(seiten, l)?.let { l to it } }

    // Versucht die Sprachen der Reihe nacheinander (hoechstens ein Abruf je Sprache, nie ein zweiter nach UNBEKANNT)
    suspend fun <T : Any> waehle(reihe: List<String>, versuch: suspend (String) -> Versuch<T>): Wahl<T> {
        for ((i, l) in reihe.withIndex()) {
            val v = versuch(l)
            when (v.stand) {
                Stand.DA -> return v.wert?.let { Wahl.Gefunden(l, it, i > 0) } ?: Wahl.Nichts
                Stand.FEHLT -> continue
                Stand.UNBEKANNT -> return Wahl.Unbekannt
            }
        }
        return Wahl.Nichts
    }

    // Titel fuer die Adresse: Leerzeichen als Unterstrich, UTF-8 prozentkodiert (Leerzeichen nie als Plus)
    fun kodiert(titel: String): String =
        java.net.URLEncoder.encode(titel.trim().replace(' ', '_'), "UTF-8").replace("+", "%20")

    // Adresse des Artikels (die Seite, die der Nutzer im Browser oeffnet)
    fun artikelAdresse(sprache: String, titel: String): String = "https://$sprache.wikipedia.org/wiki/" + kodiert(titel)

    // Kurzfassung ueber die REST-Schnittstelle der Wikipedia
    fun kurzfassungAdresse(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/api/rest_v1/page/summary/" + kodiert(titel)

    // Stand einer Antwort der Kurzfassung nach HTTP-Status: 200 mit Text DA, 404 und 410 FEHLT, alles andere UNBEKANNT
    fun standVonStatus(code: Int, hatText: Boolean): Stand = when {
        code in 200..299 -> if (hatText) Stand.DA else Stand.UNBEKANNT
        code == 404 || code == 410 -> Stand.FEHLT
        else -> Stand.UNBEKANNT
    }

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

    // Antwort der Kurzfassung: Text (ohne Lautschrift) und Zeitpunkt der letzten Bearbeitung in Millisekunden (0 ohne Angabe);
    // null bei Begriffsklaerung, leerem Text oder unlesbarer Antwort
    fun kurzfassung(antwort: String): Pair<String, Long>? {
        val wurzel = runCatching { json.parseToJsonElement(antwort) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        fun feld(k: String) = (wurzel[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        if (feld("type") == "disambiguation") return null
        val text = feld("extract")?.let { app.tryfolio.engine.Lautschrift.ohne(it) }?.takeIf { it.isNotBlank() } ?: return null
        val stand = runCatching { java.time.Instant.parse(feld("timestamp").orEmpty()).toEpochMilli() }.getOrDefault(0L)
        return text to stand
    }
}
