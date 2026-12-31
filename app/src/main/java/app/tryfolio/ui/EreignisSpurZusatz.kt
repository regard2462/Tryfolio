package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.engine.ChartEreignisseZusatz
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.ChartEreignisTexte

import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.AchtK
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.market.TruthArchiv
import app.tryfolio.market.TruthNews
import app.tryfolio.market.Wichtig
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0.88, Nr. 13] The additional markers in the chart: important headlines, posts by the President that name the company, and dates
// (quarterly results, ex-dividend date, dividend payment, annual general meeting). Each part has its own time limit and is silently
// dropped if it fails; the selection itself is in engine/ChartEreignisseZusatz.kt. Called only by the chart
// (rememberChartEvents), never by the page's jump explainer.

private const val NEWS_FRIST_MS = 10_000L
private const val TRUMP_FRIST_MS = 14_000L
private const val HV_FRIST_MS = 10_000L
private const val TRUMP_SEITEN = 4

// Headlines count as markers from this number of points below the threshold for important filings: ordinary filings on a stock rarely
// reach the threshold itself, without markers the track would stay empty. At most one per day.
private const val NEWS_ABSTAND_SCHWELLE = 2

private fun marketDayMillis(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(MarketHours.zone).toLocalDate().toEpochDay()

internal suspend fun extraEvents(
    state: AppState, symbol: String, usWert: Boolean, profile: MarketApi.Profile?, cik: String?, kennung: String?,
): List<Ereignis> {
    val aus = ArrayList<Ereignis>()
    aus += runCatching { headlineMarkers(state, symbol) }.getOrDefault(emptyList())
    aus += runCatching { trumpMarkers(state, symbol) }.getOrDefault(emptyList())
    aus += runCatching { dateMarkers(profile) }.getOrDefault(emptyList())
    if (usWert && cik != null && kennung != null) aus += runCatching { annualMeetings(cik, kennung) }.getOrDefault(emptyList())
    return aus
}

// Headlines of the page (the same as the news, in the app's memory) from the threshold for important filings
private suspend fun headlineMarkers(state: AppState, symbol: String): List<Ereignis> {
    val news = withTimeoutOrNull(NEWS_FRIST_MS) { state.newsFor(symbol, state.newsSearchName(symbol)) }.orEmpty()
    // The company's name counts like a security in the portfolio: a filing that names it gets the points of filings on own securities
    val eigene = Wichtig.portfolioSearchTerms(listOf(state.newsSearchName(symbol, symbol)), listOf(symbol))
    val meldungen = news.filter { it.published > 0L }.map { n ->
        val punkte = Wichtig.assess(Rss.Eintrag(titel = n.title, link = n.link, zeit = n.published, zusammenfassung = n.summary, quelle = n.source), eigene).punkte
        ChartEreignisseZusatz.Meldung(newYorkEpochDay(n.published), newYorkHourOf(n.published), n.title, n.source, n.link.takeIf { it.isNotBlank() }, punkte)
    }
    return ChartEreignisseZusatz.messagesFor(meldungen, Wichtig.SCHWELLE - NEWS_ABSTAND_SCHWELLE, ChartEreignisTexte.t("news"))
}

// Posts by the President from the archive (the newest pages, which TruthScreen also loads) that name the company
private suspend fun trumpMarkers(state: AppState, symbol: String): List<Ereignis> {
    val beitraege = truthPosts(state)
    if (beitraege.isEmpty()) return emptyList()
    val name = Symbols.find(symbol)?.name
    val kuerzel = ChartEreignisseZusatz.tickerForPosts(symbol)
    val firmen = TruthNews.companiesOf()
    return ChartEreignisseZusatz.trumpPosts(
        beitraege.map { ChartEreignisseZusatz.Beitrag(newYorkEpochDay(it.zeit), newYorkHourOf(it.zeit), it.text, it.link) },
        ChartEreignisTexte.t("trump"), ChartEreignisTexte.t("quelleTruth"),
        nennt = { text -> ChartEreignisseZusatz.mentionsCompany(text, name, kuerzel, firmen) },
    )
}

// The newest posts of the archive (up to TRUMP_SEITEN pages of 100, with a pause), without deleted ones. Empty without a response. Same source
// as TruthScreen; the pages stay in the CopyRepository's memory for five minutes.
internal suspend fun truthPosts(state: AppState): List<TruthArchiv.Beitrag> {
    val repo = state.copy ?: return emptyList()
    return withTimeoutOrNull(TRUMP_FRIST_MS) {
        var alle = repo.truth() ?: return@withTimeoutOrNull emptyList()
        for (i in 1 until TRUMP_SEITEN) {
            val tag = Math.floorDiv(alle.minOf { it.zeit }, 86_400_000L)
            delay(400)
            val mehr = repo.truth(LocalDate.ofEpochDay(tag).toString()) ?: break
            val neu = TruthArchiv.joinTogether(alle, mehr)
            if (neu.size == alle.size) break
            alle = neu
        }
        alle
    }.orEmpty().filter { !it.geloescht }
}

// Dates from the profile: next quarterly results, next ex-dividend date (Yahoo only delivers future ones) and the payment date
private fun dateMarkers(profile: MarketApi.Profile?): List<Ereignis> {
    profile ?: return emptyList()
    val jetzt = System.currentTimeMillis()
    val aus = ArrayList<Ereignis>()
    if (profile.earningsDate > jetzt) {
        val schaetzung = profile.quartal?.geschaetzt == true
        aus += Ereignis(marketDayMillis(profile.earningsDate), Art.TERMIN, ChartEreignisTexte.t(if (schaetzung) "terminZahlenSchaetzung" else "terminZahlen"), "", "Yahoo Finance")
    }
    if (profile.exDividendDate > jetzt) aus += Ereignis(marketDayMillis(profile.exDividendDate), Art.TERMIN, ChartEreignisTexte.t("terminEx"), "", "Yahoo Finance")
    if (profile.dividendDate > 0L) aus += Ereignis(marketDayMillis(profile.dividendDate), Art.TERMIN, ChartEreignisTexte.t("terminZahlung"), "", "Yahoo Finance")
    return aus
}

// Annual general meetings: 8-K with Item 5.07 (results of the votes), the date the filing was received. The SEC's list is remembered
// for twelve hours; if the SEC refuses (403, 429), there is no fetch.
private val hvStand = ConcurrentHashMap<String, Pair<Long, List<AchtK.Meldung>>>()
private val hvApi by lazy { MarketApi() }

private suspend fun annualMeetings(cik: String, kennung: String): List<Ereignis> {
    val schluessel = cik.trimStart('0')
    val jetzt = System.currentTimeMillis()
    val liste = hvStand[schluessel]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.second ?: run {
        if (AbrufAblage.isBlocked("q:sec")) return emptyList()
        val a = withTimeoutOrNull(HV_FRIST_MS) { runCatching { hvApi.buildRequest(AchtK.submissionsUrl(schluessel), mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 3_000_000) }.getOrNull() }
        val l = if (a != null && a.ok) AchtK.messagesOf(a.text.orEmpty()) else return emptyList()
        hvStand[schluessel] = jetzt to l
        l
    }
    return liste.filter { it.form == "8-K" && "5.07" in it.items }.mapNotNull { m ->
        val t = runCatching { LocalDate.parse(m.eingang.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        Ereignis(t, Art.TERMIN, ChartEreignisTexte.t("terminHv"), "", "SEC", if (m.datei.isBlank()) null else SecInsider.filingArchiveUrl(schluessel, m.accession, m.datei))
    }
}
