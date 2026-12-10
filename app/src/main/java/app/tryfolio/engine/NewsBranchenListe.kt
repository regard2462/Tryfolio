package app.tryfolio.engine

import app.tryfolio.market.Rss
import java.util.concurrent.ConcurrentHashMap

// [0.86] Schlagzeilen nach Branche oder Thema: Zuordnung je Meldung (einmal gerechnet und gemerkt), Zaehlung fuer die Zeile
// "Nachrichten" in den Trends und Filter fuer die Nachrichtenseite. Die Zuordnung selbst steht in NewsBranchen.
object NewsBranchenListe {

    private val bekannt = ConcurrentHashMap<String, Set<String>>()
    private const val MAX_GEMERKT = 20000

    // Themen einer Meldung; gerechnet wird nur einmal je Meldung (Kennung, Titel, Anriss und Wertliste bestimmen das Ergebnis)
    fun themen(e: Rss.Eintrag, w: NewsBranchen.Werte = NewsBranchen.werte): Set<String> {
        val k = System.identityHashCode(w).toString() + "|" + e.id + "|" + e.titel
        bekannt[k]?.let { return it }
        val t = NewsBranchen.themen(e.titel, e.zusammenfassung, w)
        if (bekannt.size > MAX_GEMERKT) bekannt.clear()
        bekannt[k] = t
        return t
    }

    // Wie "Alle" in den Nachrichten: keine Briefe und Blogs, von Trump nur Beitraege mit Bedeutung fuer Wirtschaft und Maerkte
    fun inAlle(e: Rss.Eintrag): Boolean =
        Rss.Kategorie.BRIEFE !in e.kategorien && Rss.Kategorie.BLOGS !in e.kategorien &&
            (Rss.Kategorie.TRUMP !in e.kategorien || e.themen.isNotEmpty())

    // Meldungen mit dem Thema (Reihenfolge bleibt)
    fun eintraege(liste: List<Rss.Eintrag>, id: String, w: NewsBranchen.Werte = NewsBranchen.werte): List<Rss.Eintrag> =
        liste.filter { id in themen(it, w) }

    // Nur die neuesten Meldungen werden gezaehlt: das Rechnen soll auch bei tausenden Schlagzeilen den Rest der App nicht ausbremsen
    const val MAX_ZAEHLUNG = 1500

    private val NICHT_BUCHSTABE = Regex("[^\\p{L}\\p{N}]+")

    // Gleiche Meldung aus mehreren Feeds: gleicher Titel ohne Satzzeichen und Grossschreibung
    private fun titelSchluessel(e: Rss.Eintrag) = e.titel.lowercase().replace(NICHT_BUCHSTABE, " ").trim()

    // Die zu zaehlenden Meldungen: neueste zuerst, hoechstens MAX_ZAEHLUNG, wie unter "Alle" gefiltert
    fun zuZaehlen(liste: List<Rss.Eintrag>): List<Rss.Eintrag> =
        Rss.drittel(liste.filter { inAlle(it) }).sortedByDescending { it.zeit }.take(MAX_ZAEHLUNG)

    // Schluessel des Nachrichtenstands: Anzahl und neuester Zeitstempel. Die Zaehlung wird je Stand einmal gerechnet und gemerkt.
    fun standSchluessel(liste: List<Rss.Eintrag>): Long = liste.size * 1_000_003L + (liste.maxOfOrNull { it.zeit } ?: 0L)

    @Volatile private var gezaehlt: Pair<Long, Map<String, Int>>? = null

    fun gemerkteZaehlung(schluessel: Long): Map<String, Int>? = gezaehlt?.takeIf { it.first == schluessel }?.second

    fun zaehlungMerken(schluessel: Long, z: Map<String, Int>) { gezaehlt = schluessel to z }

    // Zahl je Thema aus fertigen Zuordnungen; gleiche Titel zaehlen einmal
    fun zaehlenAus(zuordnung: List<Pair<Rss.Eintrag, Set<String>>>): Map<String, Int> {
        val je = HashMap<String, HashSet<String>>()
        for ((e, ids) in zuordnung) { val k = titelSchluessel(e); for (id in ids) je.getOrPut(id) { HashSet() }.add(k) }
        return je.mapValues { it.value.size }
    }

    // Zahl der Schlagzeilen je Thema (ohne Pausen zwischen den Meldungen, fuer Tests und kleine Listen)
    fun zaehlen(liste: List<Rss.Eintrag>, w: NewsBranchen.Werte = NewsBranchen.werte): Map<String, Int> =
        zaehlenAus(zuZaehlen(liste).map { it to themen(it, w) })
}
