package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Regeln fuer einzelne Feeds: was von einem Eintrag angezeigt wird und wie dicht ein Host gefragt werden darf.
// arXiv: nur Titel und Link zur Abstract-Seite, hoechstens eine Anfrage je drei Sekunden und Host.
// Eigene Feeds: Titel, gekuerzter Anriss und Link, nie der ganze Beitrag; zwei Sekunden Pause je Host.
object FeedAnzeige {
    const val ARXIV_PRAEFIX = "arxiv-"
    const val ARXIV_ABSTAND_MS = 3_000L
    const val EIGENE_ABSTAND_MS = 2_000L

    // Quellen, die nur Titel und Link zeigen (kein Anriss, kein Abruf der Seite fuer einen Anriss)
    fun nurTitel(q: Rss.Quelle): Boolean = q.schluessel.startsWith(ARXIV_PRAEFIX)

    // Kleinster Abstand zwischen zwei Anfragen an denselben Host, 0 ohne Pause
    fun pauseMs(q: Rss.Quelle): Long = when {
        nurTitel(q) -> ARXIV_ABSTAND_MS
        q.anbieter == Rss.Anbieter.EIGENE -> EIGENE_ABSTAND_MS
        else -> 0L
    }

    private fun ohneText(e: Rss.Eintrag): Rss.Eintrag = e.copy(zusammenfassung = "", zusammenfassungGekuerzt = false, absaetze = emptyList())

    // Eintraege einer Quelle fuer die Anzeige zurichten
    fun bearbeitet(q: Rss.Quelle, liste: List<Rss.Eintrag>): List<Rss.Eintrag> = when {
        nurTitel(q) -> liste.map { ohneText(it) }
        q.anbieter == Rss.Anbieter.EIGENE -> liste.map { Rss.anrissKurz(it.copy(absaetze = emptyList())) }
        q.schluessel in RssQuellen0812.ANRISS_KURZ -> liste.map { Rss.anrissKurz(it.copy(absaetze = emptyList())) }
        else -> liste
    }
}

// Pause je Host: Anfragen an denselben Host halten den Abstand ein, auch wenn mehrere gleichzeitig warten. Nach einem
// Fehlschlag ruht der Host eine Weile.
class HostPause(private val uhr: () -> Long = { System.currentTimeMillis() }) {
    private val frei = HashMap<String, Long>()
    private val ruhtBis = HashMap<String, Long>()
    private val sperre = Mutex()

    // Wartezeit in Millisekunden bis zum eigenen Platz; der Platz ist damit belegt
    internal suspend fun reservieren(host: String, abstandMs: Long): Long {
        if (abstandMs <= 0L || host.isEmpty()) return 0L
        return sperre.withLock {
            val jetzt = uhr()
            val start = maxOf(jetzt, frei[host] ?: 0L)
            frei[host] = start + abstandMs
            start - jetzt
        }
    }

    suspend fun warten(host: String, abstandMs: Long) {
        val w = reservieren(host, abstandMs)
        if (w > 0L) delay(w)
    }

    suspend fun ruht(host: String): Boolean = sperre.withLock { (ruhtBis[host] ?: 0L) > uhr() }

    suspend fun fehlgeschlagen(host: String, minuten: Long = RUHE_MIN) {
        sperre.withLock { ruhtBis[host] = uhr() + minuten * 60_000L }
    }

    companion object {
        const val RUHE_MIN = 15L

        // Rechner einer Adresse in Kleinbuchstaben, ohne Port
        fun host(url: String): String =
            url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').lowercase()
    }
}
