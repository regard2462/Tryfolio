package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.ListenKern
import app.tryfolio.engine.RedditAuswertung
import app.tryfolio.engine.TrendsErklaerung
import app.tryfolio.engine.Trendverlauf
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

// State of a security in one source on Reddit: today according to ApeWisdom, week to year from the history.
private class RedditStand(
    val quelle: String,
    val live: MarketApi.Erwaehnung?,
    val woche: Int,
    // The seven days before, for the change versus the previous week
    val vorwoche: Int,
    val monat: Int,
    val jahr: Int,
    val spitze: Pair<Long, Int>?,
    // Mentions of the last 30 days, oldest first.
    val balken: List<Int>,
    // First bar with data (before that the app was not yet recording).
    val bekanntAb: Int,
)

private const val TAG_MS = 86_400_000L

private fun redditState(a: Trendverlauf.Archiv, quelle: String, liste: List<MarketApi.Erwaehnung>, symbol: String, name: String): RedditStand? {
    val namen = a.namen + liste.associate { Trendverlauf.normal(it.ticker) to it.name }
    // The app counts the German subreddits itself, under the app's ticker
    val k = if (quelle == RedditAuswertung.QUELLE) Trendverlauf.normal(symbol) else Trendverlauf.tickerForName(symbol, name, namen) ?: return null
    val live = liste.firstOrNull { Trendverlauf.normal(it.ticker) == k }
    val heute = Trendverlauf.dayOf(System.currentTimeMillis())
    val jahr = Trendverlauf.seriesOf(a, quelle, k, REDDIT_ZEITEN.last(), heute)
    if (live == null && jahr.all { it <= 0 }) return null
    val seit = Trendverlauf.seit(a, quelle) ?: heute
    return RedditStand(
        quelle = quelle,
        live = live,
        woche = jahr.takeLast(7).sum(),
        vorwoche = jahr.takeLast(14).take(7).sum(),
        monat = jahr.takeLast(30).sum(),
        jahr = jahr.sum(),
        spitze = Trendverlauf.topOf(a, quelle, k, REDDIT_ZEITEN.last(), heute),
        balken = jahr.takeLast(30),
        bekanntAb = (seit - (heute - 29)).toInt().coerceAtLeast(0),
    )
}

/// One source of the trends as a table row: name, history and change versus the previous week in the first line, the
// metric below; what does not fit is in the detail after expanding the row.
private class TrendZeileDaten(
    val id: String,
    val name: String,
    val kennzahl: String,
    val prozent: Double?,
    val verlauf: List<Int> = emptyList(),
    val detail: (@Composable () -> Unit)? = null,
)

// Trends on the page of a security, before the tools: how often it is discussed on Reddit (per source,
// only if it occurs there), whether it is currently in demand at Yahoo Finance and how often its Wikipedia article is
// read. Hacker News only for tech securities. Without data nothing appears. Collapsed the key statement is shown; the card
// loads and computes, the rows come as entries of the page (assetTrendsSection).
@Composable
internal fun AssetTrends(state: AppState, symbol: String, name: String, type: AssetType, sektor: String?, merker: SeitenMerker? = null) {
    if (type != AssetType.STOCK && type != AssetType.ETF && type != AssetType.CRYPTO) return
    var reddit by remembered<List<RedditStand>>(merker, "trends/$symbol/reddit") { emptyList() }
    var wiki by remembered<AppState.WikiInteresse?>(merker, "trends/$symbol/wiki") { null }
    var yahoo by remembered<Boolean>(merker, "trends/$symbol/yahoo") { false }
    var seit by remembered<Long?>(merker, "trends/$symbol/seit") { null }
    // Reddit posts on the security: with own access via Reddit, otherwise via Arctic Shift; gekappt: the search has reached its upper limit
    var beitraege by remembered<List<RedditAuswertung.Beitrag>?>(merker, "trends/$symbol/beitraege") { null }
    var gekappt by remembered<Boolean>(merker, "trends/$symbol/gekappt") { false }
    // Hacker News (only for tech securities) and Mastodon as open signals, only for stocks
    var netz by remembered<app.tryfolio.market.Ersatzabrufe.Netz?>(merker, "trends/$symbol/netz") { null }
    // Bluesky with own app password (since 5.92), only for stocks
    var bsky by remembered<app.tryfolio.engine.WeitereQuellen.BlueskyWoche?>(merker, "trends/$symbol/bsky") { null }
    // Loaded only after all fetches: the card changes its height once instead of with every partial result (5.93)
    var geladen by remembered<Boolean>(merker, "trends/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        // Already loaded (page memo): do not fetch again when scrolling back
        if (geladen) return@LaunchedEffect
        val arbeit: suspend () -> Unit = {
            try {
                kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    coroutineScope {
                        launch { wiki = runCatching { state.wikiInterestFor(symbol) }.getOrNull() }
                        launch { yahoo = runCatching { state.yahooTrends().any { it.symbol == symbol } && symbol !in state.trendAusCoinGecko }.getOrDefault(false) }
                        launch {
                            beitraege = runCatching { state.redditPosts(symbol, name) }.getOrNull()
                            gekappt = runCatching { state.areRedditPostsCapped(symbol) }.getOrDefault(false)
                        }
                        if (type == AssetType.STOCK) launch { netz = runCatching { state.webMentions(name) }.getOrNull() }
                        if (type == AssetType.STOCK) launch { bsky = runCatching { state.blueskyWeek(name) }.getOrNull() }
                        val quellen = (if (type == AssetType.CRYPTO) listOf("all-crypto") else listOf("all-stocks", "wallstreetbets")) +
                            listOfNotNull(RedditAuswertung.QUELLE.takeIf { state.isRedditActive() })
                        val listen = quellen.map { q -> async { q to runCatching { state.redditTrends(q) }.getOrDefault(emptyList()) } }.awaitAll()
                        // Read only after the fetches: they write today into the history
                        val archiv = state.trendArchive()
                        reddit = listen.mapNotNull { (q, l) -> redditState(archiv, q, l, symbol, name) }
                        seit = quellen.mapNotNull { Trendverlauf.seit(archiv, it) }.minOrNull()
                    }
                }
            } finally {
                geladen = true
            }
        }
        if (merker?.bereich != null) merker.startOnce("trends/$symbol/abruf", arbeit) else arbeit()
    }
    val uri = appLinks()
    val modell = remember(geladen, reddit, wiki, yahoo, seit, beitraege, gekappt, netz, bsky, symbol, sektor, type) {
        // No placeholder before loading (5.95): the card appears once, when everything is there.
        if (!geladen) null else trendsListModel(merker, symbol, type, sektor, reddit, wiki, yahoo, seit, beitraege, gekappt, netz, bsky, uri)
    }
    ModelOutput(merker, "trends", modell)
}

internal fun LazyListScope.assetTrendsSection(merker: SeitenMerker) {
    listSection(merker, "trends")
}

private fun trendsListModel(
    merker: SeitenMerker?, symbol: String, type: AssetType, sektor: String?,
    reddit: List<RedditStand>, w: AppState.WikiInteresse?, yahoo: Boolean, seit: Long?,
    bl: List<RedditAuswertung.Beitrag>?, bgekappt: Boolean, netz: app.tryfolio.market.Ersatzabrufe.Netz?,
    bs: app.tryfolio.engine.WeitereQuellen.BlueskyWoche?, uri: androidx.compose.ui.platform.UriHandler,
): ListenModell? {
    val hn = netz?.hn?.takeIf { TrendsErklaerung.shouldShowHackerNews(sektor, it.woche, it.schnittVorher) }
    val masto = netz?.mastodon?.takeIf { l -> l.sumOf { it.beitraege } > 0 }
    if (reddit.isEmpty() && w == null && !yahoo && bl.isNullOrEmpty() && hn == null && masto == null && bs == null) return null
    val heute = Trendverlauf.dayOf(System.currentTimeMillis())
    val zeilen = ArrayList<TrendZeileDaten>()
    val quellen = ArrayList<ListenKern.TrendQuelle>()
    for (r in reddit) {
        val label = redditFilter(true).firstOrNull { it.first == r.quelle }?.second?.invoke() ?: r.quelle
        // Rank change as a drawn triangle as in the portfolio (positive: better than 24 hours ago)
        val rangAenderung = r.live?.let { e -> e.rangVorher?.takeIf { it > 0 }?.let { it - e.rang } }
        // Month and year only if the recording reaches that far, otherwise „seit“ (since) (the history only reaches back as far
        // as the app has been recording)
        val seitTag = seit?.takeIf { heute - it < 364 }?.let { Fmt.dayMonthNum(it * TAG_MS) }
        val detail = listOfNotNull(
            r.live?.let { e ->
                val delta = e.erwaehnungenVorher?.takeIf { it > 0 }?.let { (e.erwaehnungen.toDouble() / it - 1) * 100 }
                S.trTodayShort(e.rang, delta?.let { (if (it >= 0) "+" else "−") + Fmt.pct(abs(it), 0) })
            } ?: S.trWertHeuteNicht,
            // If the recording only reaches back a few days, week and year would be the same number: then it is shown once
            if (seitTag != null && r.jahr == r.woche) app.tryfolio.i18n.Runde9aTexte.t("tr.nurWoche", Fmt.num(r.woche.toDouble(), 0), seitTag)
            else S.trTotalsShort(
                Fmt.num(r.woche.toDouble(), 0),
                Fmt.num(r.monat.toDouble(), 0).takeIf { seit == null || heute - seit >= 30 },
                Fmt.num(r.jahr.toDouble(), 0),
                seitTag,
                r.spitze?.let { (t, n) -> Fmt.num(n.toDouble(), 0) to Fmt.dayMonthNum(t * TAG_MS) },
            ),
        )
        val prozent = ListenKern.percentOf(r.woche.toDouble(), r.vorwoche.toDouble())
        zeilen.add(
            TrendZeileDaten("reddit-${r.quelle}", "Reddit  $label", S.trMetricExpected(r.woche), prozent, r.balken) {
                Column {
                    detail.forEach { DotSeparatedText(it) }
                    if (rangAenderung != null && rangAenderung != 0) ChangeValue(rangAenderung.toDouble(), S.trRankChange(abs(rangAenderung), rangAenderung > 0), style = MaterialTheme.typography.bodySmall)
                }
            },
        )
        // Reddit first, the strongest source by mentions of the week
        quellen.add(ListenKern.TrendQuelle(0, prozent, 1_000_000.0 + r.woche, "Reddit"))
    }
    if (!bl.isNullOrEmpty()) {
        val st = RedditAuswertung.moodOf(bl)
        // History of the last 30 days and change versus the previous week from the posts; with a truncated search older ones are missing, then no change
        val reihe = RedditAuswertung.dailyMentionSeries(bl, System.currentTimeMillis())
        val aenderung = if (bgekappt) null else RedditAuswertung.weeklyChange(reihe)
        zeilen.add(
            TrendZeileDaten("beitraege", S.trRedditBeitraege, if (bgekappt) S.trRedditCountAtLeast(bl.size) else S.trRedditCount(bl.size), aenderung, reihe) {
                RedditPostsDetail(bl, S.trRedditSentiment(st.steigend, st.fallend, st.offen), uri)
            },
        )
    }
    if (yahoo) zeilen.add(TrendZeileDaten("yahoo", "Yahoo Finance", S.trYahooKurz, null) { DotSeparatedText(S.trWertYahooText) })
    if (w != null) {
        val beschriftung = barLabels(w.aufrufe.size, heute - 1)
        zeilen.add(
            TrendZeileDaten("wiki", S.trWiki, S.trWikiPerDay(Fmt.num(w.wert.proTag, 0)), w.wert.veraenderung, w.aufrufe) {
                MentionBars(w.aufrufe, beschriftung = beschriftung)
            },
        )
        quellen.add(ListenKern.TrendQuelle(1, w.wert.veraenderung, 0.5, S.trWiki))
    }
    if (hn != null) {
        zeilen.add(TrendZeileDaten("hn", S.ersHnTitel, S.trMetricPosts(hn.woche), hn.veraenderung) {
            DotSeparatedText(S.ersHnLine(hn.woche, Fmt.num(hn.schnittVorher, if (hn.schnittVorher < 10) 1 else 0)))
        })
        quellen.add(ListenKern.TrendQuelle(0, hn.veraenderung, hn.woche.toDouble(), S.ersHnTitel))
    }
    if (masto != null) {
        val summe = masto.sumOf { it.beitraege }
        val beschriftung = barLabels(masto.size, heute)
        zeilen.add(TrendZeileDaten("mastodon", S.ersMastodonTitle(netz?.hashtag.orEmpty()), S.ersMastodonShort(summe), null, masto.map { it.beitraege }) {
            MentionBars(masto.map { it.beitraege }, beschriftung = beschriftung)
        })
        quellen.add(ListenKern.TrendQuelle(0, null, summe.toDouble()))
    }
    if (bs != null) {
        zeilen.add(TrendZeileDaten("bluesky", S.wqBskyTitel, S.trMetricPosts(bs.woche), blueskyChange(bs)) { DotSeparatedText(S.wqBskyLine(bs.woche, bs.vorwoche, bs.gekappt)) })
        quellen.add(ListenKern.TrendQuelle(0, blueskyChange(bs), bs.woche.toDouble(), S.wqBskyTitel))
    }
    val k = ListenKern.trend(quellen)
    val kern = k?.let {
        if (it.prozent != null) KernZeile(listOf(KernTeil(S.coreTrend(Fmt.pct(abs(it.prozent), 0), it.einheit).let { t -> if (it.name.isBlank() || it.quellen < 2) t else app.tryfolio.i18n.Runde9aTexte.t("tr.kernQuelle", t, it.name) }, if (abs(it.prozent) < 0.5) 0.0 else if (it.prozent > 0) 1.0 else -1.0)))
        else KernZeile(listOf(KernTeil(
            // Without a change, the state of the strongest source counts instead of the number of sources
            reddit.maxByOrNull { r -> r.woche }?.let { S.trMetricExpected(it.woche) }
                ?: hn?.let { S.trMetricPosts(it.woche) } ?: bs?.let { S.trMetricPosts(it.woche) }
                ?: masto?.let { m -> S.ersMastodonShort(m.sumOf { it.beitraege }) }
                ?: w?.let { S.trWikiPerDay(Fmt.num(it.wert.proTag, 0)) }
                ?: (if (yahoo) S.trYahooKurz else S.coreTrendSources(zeilen.size)),
        )))
    }
    // Where the numbers come from, only on request; one sentence per visible row (5.97)
    val teile = TrendsErklaerung.partsOf(
        TrendsErklaerung.Sichtbar(
            redditApewisdom = reddit.any { it.quelle != RedditAuswertung.QUELLE },
            redditDeutsch = reddit.any { it.quelle == RedditAuswertung.QUELLE },
            redditBeitraege = !bl.isNullOrEmpty(), yahoo = yahoo, wikipedia = w != null,
            hackerNews = hn != null, mastodon = masto != null, bluesky = bs != null,
        ),
    )
    val erklaerung = TrendsErklaerung.text(teile) { t ->
        when (t) {
            TrendsErklaerung.Teil.REDDIT -> S.trErkReddit
            TrendsErklaerung.Teil.REDDIT_DEUTSCH -> S.trErkRedditDeutsch
            TrendsErklaerung.Teil.VERLAUF -> S.trExplainHistory(seit?.let { Fmt.date(it * TAG_MS) })
            TrendsErklaerung.Teil.BEITRAEGE -> S.trErkBeitraege
            TrendsErklaerung.Teil.YAHOO -> S.trErkYahoo
            TrendsErklaerung.Teil.WIKIPEDIA -> S.trErkWiki
            TrendsErklaerung.Teil.HACKER_NEWS -> S.trErkHn
            TrendsErklaerung.Teil.MASTODON -> S.trExplainMastodon(netz?.hashtag.orEmpty())
            TrendsErklaerung.Teil.BLUESKY -> S.trErkBluesky
            TrendsErklaerung.Teil.NAMEN -> S.ersNetzHinweis
        }
    }
    return ListenModell(
        titel = S.trendsTitel,
        gross = true,
        kern = kern,
        zeilen = zeilen.mapIndexed { zi, z -> ZeilenDaten(z.id) { WithDivider(zi > 0) { TrendTableRow(merker, symbol, z) } } },
        immerZu = true,
        nachspann = {
            Column {
                // X and Stocktwits allow no free fetches, only the link into the browser (5.92)
                if (type == AssetType.STOCK) SocialLinks(symbol)
                if (teile.isNotEmpty()) ExpandableExplanation(erklaerung, Modifier.padding(bottom = 6.dp), titel = S.aufZahlenHerkunft)
            }
        },
    )
}

// Row of the table: name, small history and change (triangle with percent) at the top, the metric below. With detail
// a tap expands the particulars; the state is kept per page.
@Composable
private fun TrendTableRow(merker: SeitenMerker?, symbol: String, z: TrendZeileDaten) {
    var auf by remembered<Boolean>(merker, "trends/$symbol/auf/${z.id}") { false }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().then(if (z.detail != null) Modifier.clickable { auf = !auf } else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(z.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (z.verlauf.size >= 2 && z.verlauf.any { it > 0 }) {
                Spacer(Modifier.width(10.dp))
                MiniVerlauf(z.verlauf, Modifier.width(56.dp).height(22.dp))
            }
            if (z.prozent != null) {
                Spacer(Modifier.width(12.dp))
                ChangeValue(z.prozent, Fmt.pct(abs(z.prozent), 0), style = MaterialTheme.typography.titleSmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(z.kennzahl, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
            if (z.detail != null) ExpandArrow(auf)
        }
        if (auf && z.detail != null) Column(Modifier.padding(top = 6.dp)) { z.detail.invoke() }
    }
}

// Small history as a line over the values, without axes and labels.
@Composable
private fun MiniVerlauf(werte: List<Int>, modifier: Modifier) {
    val farbe = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val hoch = werte.max().coerceAtLeast(1).toFloat()
        val schritt = size.width / (werte.size - 1)
        val pfad = Path()
        werte.forEachIndexed { i, v ->
            val x = i * schritt
            val y = size.height - v / hoch * size.height
            if (i == 0) pfad.moveTo(x, y) else pfad.lineTo(x, y)
        }
        drawPath(pfad, farbe, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// The latest Reddit posts on a security: sentiment by simple word rules, below it the posts with subreddit,
// points, comments and age; a tap opens the post at Reddit.
@Composable
private fun RedditPostsDetail(liste: List<RedditAuswertung.Beitrag>, stimmung: String, uri: androidx.compose.ui.platform.UriHandler) {
    var alle by remember(liste) { mutableStateOf(false) }
    Column {
        DotSeparatedText(stimmung)
        for (b in liste.take(if (alle) 15 else 4)) {
            Column(Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(b.link) } }.padding(vertical = 8.dp)) {
                Text(b.titel, style = MaterialTheme.typography.bodyMedium)
                DotSeparatedText(
                    listOf("r/" + b.sub, S.trRedditScore(b.punkte, b.kommentare), Fmt.relative(b.zeit)).joinToString("  "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (liste.size > 4) ListArrow(alle, label = if (alle) null else S.bbAll(minOf(liste.size, 15))) { alle = !alle }
    }
}
