package app.tryfolio.market

import app.tryfolio.engine.Liveblog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Abruf der Liveblogs zu Kriegen (0.89). Geladen wird erst, wenn die Zeile „Liveblog“ aufgeklappt ist (ZDFheute) oder die Quelle
// angetippt wird (grosse Seiten); Blog-Verweise (Guardian, Al Jazeera) laden beim Aufklappen der Kachel. Zwischenspeicher im Speicher: 20 Minuten, nach einem Fehler 5 Minuten bis zum naechsten Versuch;
// bis dahin bleibt der letzte Stand sichtbar. Leise: Fehler ergeben null, keine Meldung. Die Anfragen laufen durch MarketApi
// (Browserkennung, Takt je Host), die Zuordnung der Quellen je Fassung steht in LiveblogFassung.
internal object LiveblogAbruf {
    private const val GUELTIG_MS = 20 * 60_000L
    private const val FEHLER_MS = 5 * 60_000L
    private const val KANAL_MS = 6 * 3_600_000L

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()

    private class Stand(val am: Long, val liste: List<Liveblog.Eintrag>?, val fehler: Boolean)

    private val speicher = HashMap<String, Stand>()
    private val kanaele = HashMap<String, Pair<Long, String>>()

    // Eintraege der Quelle; null, wenn nichts geladen werden konnte und nichts gespeichert ist
    suspend fun hole(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? = sperre.withLock {
        val alt = speicher[q.id]
        if (alt != null && jetzt - alt.am < (if (alt.fehler) FEHLER_MS else GUELTIG_MS)) return@withLock alt.liste
        val neu = try {
            LiveblogFassung.laden(q)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (neu == null || neu.isEmpty()) {
            speicher[q.id] = Stand(jetzt, alt?.liste, true)
            alt?.liste
        } else {
            speicher[q.id] = Stand(jetzt, neu, false)
            neu
        }
    }

    // Seite oder Schnittstelle laden; Status 404 mit Inhalt gilt nur, wenn bestehen (SPA-Seiten melden 404 mit voller Seite)
    suspend fun text(url: String, max: Int, accept: String, auchWennFehlt: Boolean = false): String? {
        val a = api.anfrage(url, mapOf("Accept" to accept), max = max)
        return a.text?.takeIf { a.ok || (auchWennFehlt && a.code == 404) }
    }

    const val HTML = "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8"
    const val JSON = "application/json"
    const val XML = "application/xml, text/xml;q=0.9, */*;q=0.8"
    const val RSS = "application/rss+xml, application/xml;q=0.9, */*;q=0.8"

    // ZDFheute: die Kennung des Blogs steht im HTML der Blogseite (Themenblogs wechseln); ist die Seite nicht lesbar oder fuehrt die
    // gemerkte Kennung ins Leere, gilt die feste Kennung der Quelle. Dann die Eintraege der JSON-Schnittstelle.
    suspend fun zdf(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? {
        val gemerkt = kanaele[q.id]?.takeIf { jetzt - it.first < KANAL_MS }?.second
        val versuche = ArrayList<String>()
        if (gemerkt != null) versuche += gemerkt
        else {
            val seite = text(q.adresse, 1_500_000, HTML)
            val kanal = seite?.let { Liveblog.zdfKanal(it) }
            if (kanal != null) { kanaele[q.id] = jetzt to kanal; versuche += kanal }
        }
        if (q.kanalFest.isNotBlank() && q.kanalFest !in versuche) versuche += q.kanalFest
        for (kanal in versuche) {
            val antwort = text(Liveblog.zdfAdresse(kanal), 1_500_000, JSON) ?: continue
            val liste = Liveblog.zdfLesen(antwort, q, LiveblogFassung.ANRISS)
            if (liste.isNotEmpty()) return liste
        }
        kanaele.remove(q.id)
        return null
    }

    // The Guardian: Themen-Feeds der Quelle, Blogs des Tages (Liveblog.guardianLesen); null, wenn kein Feed ladbar war
    suspend fun guardian(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? {
        val muster = Regex(q.muster)
        val listen = (listOf(q.adresse) + q.weitere).mapNotNull { url -> text(url, 2_000_000, RSS)?.let { Liveblog.guardianLesen(it, jetzt, muster) } }
        return if (listen.isEmpty()) null else Liveblog.guardianZusammen(listen, q.bevorzugt.takeIf { it.isNotBlank() }?.let { Regex(it) })
    }
}
