package app.tryfolio.market

import app.tryfolio.engine.KiForen

// Posts from the AI forums for the tile „KI-Foren“. With own Reddit access via Reddit's interface (OAuth),
// otherwise and as fallback via the archive Arctic Shift. Per forum at most five (Reddit) or three pages (archive, per page
// about 470 KB) of 100 posts. If a source does not answer, it gives up for the rest of the run, without a second attempt.
class KiForenAbruf(private val reddit: RedditApi, private val arctic: ArcticShiftApi) {

    // fehlend: forums without response.
    class Stand(val abrufe: List<KiForen.SubAbruf>, val fehlend: List<String>)

    suspend fun loadFrom(id: String, secret: String, jetzt: Long): Stand {
        val bis = jetzt - KiForen.TAGE * KiForen.TAG
        val abrufe = ArrayList<KiForen.SubAbruf>()
        var redditAus = id.isBlank()
        for (sub in KiForen.SUBS) {
            val ueberReddit = if (redditAus) null else reddit.fetchNewPostsUntil(sub, bis, id, secret, maxSeiten = SEITEN_REDDIT)
                ?.let { KiForen.SubAbruf(sub, it.beitraege, !it.vollstaendig) }
            if (ueberReddit == null) redditAus = true
            val a = ueberReddit ?: arctic.latestNews(sub, bis, jetzt, SEITEN_ARCHIV)?.let { KiForen.SubAbruf(sub, it.beitraege, it.gekappt) }
            if (a != null) abrufe.add(a)
        }
        return Stand(abrufe, KiForen.SUBS.filter { s -> abrufe.none { it.sub == s } })
    }

    companion object {
        const val SEITEN_REDDIT = 5
        const val SEITEN_ARCHIV = 3
    }
}
