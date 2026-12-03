package app.tryfolio.market

import app.tryfolio.engine.KiForen

// Beitraege der KI-Foren fuer die Kachel „KI-Foren“. Mit eigenem Reddit-Zugang ueber die Schnittstelle von Reddit (OAuth),
// sonst und als Rueckfall ueber das Archiv Arctic Shift. Je Forum hoechstens fuenf (Reddit) oder drei Seiten (Archiv, je Seite
// rund 470 KB) zu 100 Beitraegen. Antwortet eine Quelle nicht, gibt sie fuer den Rest des Laufs auf, ohne zweiten Versuch.
class KiForenAbruf(private val reddit: RedditApi, private val arctic: ArcticShiftApi) {

    // fehlend: Foren ohne Antwort.
    class Stand(val abrufe: List<KiForen.SubAbruf>, val fehlend: List<String>)

    suspend fun laden(id: String, secret: String, jetzt: Long): Stand {
        val bis = jetzt - KiForen.TAGE * KiForen.TAG
        val abrufe = ArrayList<KiForen.SubAbruf>()
        var redditAus = id.isBlank()
        for (sub in KiForen.SUBS) {
            val ueberReddit = if (redditAus) null else reddit.neueBis(sub, bis, id, secret, maxSeiten = SEITEN_REDDIT)
                ?.let { KiForen.SubAbruf(sub, it.beitraege, !it.vollstaendig) }
            if (ueberReddit == null) redditAus = true
            val a = ueberReddit ?: arctic.neueste(sub, bis, jetzt, SEITEN_ARCHIV)?.let { KiForen.SubAbruf(sub, it.beitraege, it.gekappt) }
            if (a != null) abrufe.add(a)
        }
        return Stand(abrufe, KiForen.SUBS.filter { s -> abrufe.none { it.sub == s } })
    }

    companion object {
        const val SEITEN_REDDIT = 5
        const val SEITEN_ARCHIV = 3
    }
}
