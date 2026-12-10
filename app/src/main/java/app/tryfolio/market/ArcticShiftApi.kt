package app.tryfolio.market

import app.tryfolio.engine.RedditAuswertung
import app.tryfolio.engine.RedditAuswertung.Beitrag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Arctic Shift (arctic-shift.photon-reddit.com): frei zugaengliches Archiv von Reddit-Beitraegen, ohne Schluessel und
// ohne Konto. Die App nutzt es fuer die Zeile „Reddit-Beitraege“ der Trends, wenn niemand einen eigenen Reddit-Zugang
// eingetragen hat. Die Schnittstellenbeschreibung (github.com/ArthurHeitmann/arctic_shift, api/README.md) nennt keine
// Nutzungsbedingungen, nur: kostenloser Dienst, ohne Gewaehr, bei vielen Abrufen 429 mit X-RateLimit-Reset. Die App
// ruft je Wert und Subreddit einmal ab (Suche im Titel und Text, ein Monat, hoechstens 100 Treffer), nimmt ein
// eigenes Abrufkontingent, pausiert nach 429 und zeigt zu jedem Beitrag den Link zu Reddit.
class ArcticShiftApi(
    private val anfrage: suspend (url: String, kopf: Map<String, String>) -> MarketApi.Antwort,
    private val kontingent: Abrufkontingent,
) {
    constructor(api: MarketApi, kontingent: Abrufkontingent) : this({ url, kopf -> api.anfrage(url, kopf) }, kontingent)

    companion object {
        const val BASIS = "https://arctic-shift.photon-reddit.com"
        // Mehr Treffer liefert eine Suche nicht; erreicht sie die Zahl, fehlt Aelteres.
        const val LIMIT = 100

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

        // Suchwort: der Kurzname der Firma („Novo Nordisk“), sonst das Kuerzel ohne Boersenzusatz.
        fun frage(symbol: String, name: String): String {
            val kurz = RedditAuswertung.kurzname(name)
            return kurz.takeIf { it.length >= 2 } ?: symbol.substringBefore('.').substringBefore('-')
        }

        // Suche in einem Subreddit, neueste zuerst, letzte 30 Tage.
        fun suchAdresse(sub: String, frage: String): String =
            "$BASIS/api/posts/search?subreddit=${enc(sub)}&query=${enc(frage)}&after=30d&limit=$LIMIT&sort=desc"

        // Neueste Beitraege eines Subreddits; vor: nur Beitraege bis eine Sekunde nach diesem Zeitpunkt (Millisekunden), zwei
        // Seiten ueberlappen so leicht, die Kennung entfernt Doppelte.
        fun neuAdresse(sub: String, vor: Long? = null): String =
            "$BASIS/api/posts/search?subreddit=${enc(sub)}&limit=$LIMIT&sort=desc" +
                (vor?.let { "&before=" + app.tryfolio.engine.KiForen.iso(it + 1_000L) } ?: "")

        // Aeltester Zeitpunkt einer Antwort (Millisekunden), auch von aussortierten Eintraegen; null ohne Eintraege.
        fun aeltesteMs(text: String): Long? = runCatching {
            ((json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray)?.mapNotNull { e ->
                (e as? JsonObject)?.get("created_utc").text()?.toDoubleOrNull()?.let { (it * 1000).toLong() }
            }?.minOrNull()
        }.getOrNull()

        // Zahl der Eintraege einer Antwort vor dem Aussortieren.
        fun rohAnzahl(text: String): Int = runCatching { ((json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray)?.size ?: 0 }.getOrDefault(0)

        // Beitraege einer Antwort („data“ als Liste); ohne angeheftete Beitraege und ohne Beitraege ab 18. Die Schnittstelle
        // nennt keinen Permalink, der Link fuehrt ueber die Kennung zum Beitrag.
        fun beitraegeLesen(text: String): List<Beitrag>? = runCatching {
            val daten = (json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray ?: return null
            daten.mapNotNull { e ->
                val d = e as? JsonObject ?: return@mapNotNull null
                if (d["over_18"].text() == "true" || d["stickied"].text() == "true") return@mapNotNull null
                val id = d["id"].text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val titel = d["title"].text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val zeit = d["created_utc"].text()?.let { z -> z.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: runCatching { java.time.Instant.parse(z).toEpochMilli() }.getOrNull() } ?: 0L
                val permalink = d["permalink"].text()?.takeIf { it.startsWith("/") }
                Beitrag(
                    id = id,
                    titel = titel,
                    text = d["selftext"].text().orEmpty().take(2_000),
                    sub = d["subreddit"].text().orEmpty(),
                    punkte = d["score"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    kommentare = d["num_comments"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    zeit = zeit,
                    link = "https://www.reddit.com" + (permalink ?: "/comments/$id"),
                )
            }
        }.getOrNull()
    }

    // Neueste Beitraege eines Subreddits, seitenweise (je 100) zurueck bis bis (Millisekunden) oder bis zu maxSeiten Seiten.
    // gekappt: die Liste reicht nicht bis bis und ist nicht zu Ende, Aelteres fehlt.
    class Neueste(val beitraege: List<Beitrag>, val gekappt: Boolean)

    suspend fun neueste(sub: String, bis: Long, jetzt: Long = System.currentTimeMillis(), maxSeiten: Int = 5): Neueste? {
        if (jetzt < pauseBis) return null
        val alle = ArrayList<Beitrag>()
        var vor: Long? = null
        for (n in 1..maxSeiten) {
            val w = kontingent.warten(Abrufkontingent.ARCTIC)
            if (w > 0) kotlinx.coroutines.delay(w)
            // Das Kontingent (20 je Minute) bei vielen Seiten abwarten, statt Foren auszulassen; nach etwa 90 Sekunden Schluss
            var gewartet = 0
            while (!kontingent.erlaubt(Abrufkontingent.ARCTIC) && gewartet < 30) { kotlinx.coroutines.delay(3_000L); gewartet++ }
            if (!kontingent.erlaubt(Abrufkontingent.ARCTIC)) return if (n == 1) null else Neueste(alle, true)
            kontingent.buchen(Abrufkontingent.ARCTIC)
            val a = anfrage(neuAdresse(sub, vor), emptyMap())
            // 403, 429 oder eine Pruefseite: die Quelle ist fuer diesen Lauf aufgegeben, kein zweiter Versuch
            val seite = a.text?.trimStart().orEmpty()
            if (a.code == 403 || a.code == 429 || (a.ok && seite.startsWith("<"))) {
                val sekunden = a.kopf["retry-after"]?.toLongOrNull() ?: 600L
                pauseBis = System.currentTimeMillis() + sekunden.coerceIn(10L, 600L) * 1000L
                return if (n == 1) null else Neueste(alle, true)
            }
            val text = a.text?.takeIf { a.ok }
            val liste = text?.let(::beitraegeLesen)
            if (text == null || liste == null) return if (n == 1) null else Neueste(alle, true)
            alle += liste
            val roh = rohAnzahl(text)
            val aelteste = aeltesteMs(text)
            if (roh < LIMIT || aelteste == null || aelteste <= bis) return Neueste(alle, false)
            // Keine neue Seite: der Server hat before nicht beachtet
            if (vor != null && aelteste >= vor - 1_000L) return Neueste(alle, true)
            vor = aelteste
        }
        return Neueste(alle, true)
    }

    // Beitraege aus den erreichten Subreddits; gekappt: mindestens eine Suche hat die Obergrenze erreicht.
    class Ergebnis(val beitraege: List<Beitrag>, val erreicht: Int, val gekappt: Boolean)

    // Nach einem 429 pausiert die App bis zu dieser Zeit.
    @Volatile private var pauseBis = 0L

    // Fragt jedes Subreddit einmal ab; null, wenn keines geantwortet hat oder die Pause laeuft.
    suspend fun suche(subs: List<String>, frage: String, jetzt: Long = System.currentTimeMillis()): Ergebnis? {
        if (jetzt < pauseBis) return null
        val alle = ArrayList<Beitrag>()
        var erreicht = 0
        var gekappt = false
        for (sub in subs) {
            val w = kontingent.warten(Abrufkontingent.ARCTIC)
            if (w > 0) kotlinx.coroutines.delay(w)
            if (!kontingent.erlaubt(Abrufkontingent.ARCTIC)) break
            kontingent.buchen(Abrufkontingent.ARCTIC)
            val a = anfrage(suchAdresse(sub, frage), emptyMap())
            if (a.code == 429) {
                val sekunden = a.kopf["retry-after"]?.toLongOrNull() ?: 60L
                pauseBis = System.currentTimeMillis() + sekunden.coerceIn(10L, 600L) * 1000L
                break
            }
            // Eine Suche, die in einem sehr aktiven Subreddit abbricht, zaehlt nicht als erreicht
            val liste = a.text?.takeIf { a.ok }?.let(::beitraegeLesen) ?: continue
            erreicht++
            if ((a.text?.let(::rohAnzahl) ?: 0) >= LIMIT) gekappt = true
            alle += liste
        }
        return if (erreicht == 0) null else Ergebnis(alle, erreicht, gekappt)
    }
}
