package app.tryfolio.market

import app.tryfolio.engine.NewsBranchen
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.86] Aeltere Schlagzeilen zu einer Branche oder einem Thema: eine Suche in Google News (die Quelle der App fuer Namens- und
// Stichwortsuchen) mit den Suchbegriffen des Themas, 30 Tage zurueck, in der App-Sprache. Einmal je Thema und Sprache,
// eine Stunde gemerkt; ein Fehlschlag wird zehn Minuten lang nicht wiederholt, bei 403 oder 429 sechs Stunden lang gar nicht.
// Es geht keine Angabe zur Person mit. Die Zuordnung zum Thema prueft danach NewsBranchen, nicht die Suche.
object BrancheNachrichten {
    private class Stand(val am: Long, val liste: List<Rss.Eintrag>)

    private val gemerkt = ConcurrentHashMap<String, Stand>()
    private val fehlerAm = ConcurrentHashMap<String, Long>()

    @Volatile private var gesperrtBis = 0L

    internal const val HALTBAR_MS = 3_600_000L
    internal const val FEHLER_PAUSE_MS = 600_000L
    internal const val SPERRE_MS = 6 * 3_600_000L
    private const val MAX = 100

    private val netz by lazy { MarketApi() }

    internal fun adresse(id: String, deutsch: Boolean): String? {
        val t = NewsBranchen.thema(id) ?: return null
        return Rss.googleSuche("(" + t.suche(deutsch) + ") when:30d", deutsch)
    }

    // Ob ein neuer Abruf erlaubt ist (rein, fuer den Test)
    internal fun darfHolen(jetzt: Long, letzterFehler: Long?, gesperrtBis: Long): Boolean =
        jetzt >= gesperrtBis && (letzterFehler == null || jetzt - letzterFehler >= FEHLER_PAUSE_MS)

    suspend fun holen(id: String, deutsch: Boolean, jetzt: Long = System.currentTimeMillis()): List<Rss.Eintrag> {
        val schluessel = id + "_" + (if (deutsch) "de" else "en")
        val alt = gemerkt[schluessel]
        if (alt != null && jetzt - alt.am < HALTBAR_MS) return alt.liste
        if (!darfHolen(jetzt, fehlerAm[schluessel], gesperrtBis)) return alt?.liste.orEmpty()
        val url = adresse(id, deutsch) ?: return emptyList()
        val a = try { netz.anfrage(url, max = 2_000_000) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (a == null || !a.ok) {
            fehlerAm[schluessel] = jetzt
            if (a != null && (a.code == 403 || a.code == 429)) gesperrtBis = jetzt + SPERRE_MS
            return alt?.liste.orEmpty()
        }
        val liste = withContext(Dispatchers.Default) {
            Rss.zusammen(listOf(Rss.lesen(a.text.orEmpty(), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)), jetzt, 30).take(MAX)
        }
        if (liste.isEmpty()) { fehlerAm[schluessel] = jetzt; return alt?.liste.orEmpty() }
        gemerkt[schluessel] = Stand(jetzt, liste)
        return liste
    }
}
