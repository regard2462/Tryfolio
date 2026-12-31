package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.snapshots.Snapshot
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Trendverlauf
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import app.tryfolio.engine.Verlaufsdarstellung
import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.layout.widthIn

// Tab „Trends“ of the Markets page: industries and themes in one list (TrendListe.kt) with history per industry,
// sector rotation, „Beschleunigt sich selbst“ (accelerating by itself), what is in demand at Yahoo Finance and which
// securities are mentioned most on Reddit and 4chan /biz/ (ApeWisdom). Week, month and year for the mentions come from the history that the app records itself.
@Composable
internal fun TrendsPage(
    state: AppState,
    onOpen: (String) -> Unit,
    // Selection and scroll position of the page.
    lage: TrendsLage = remember { TrendsLage() },
    // Only the real page writes back its scroll position, the image underneath does not.
    merken: Boolean = true,
    // Fear & Greed and early warning signals at the top; on the Markets page they are in their own tab
    mitStimmung: Boolean = true,
    // Target from outside: „durchbrueche“ (start of the list Branchen und Themen) or „durchbrueche:thema“ (row of the theme)
    startAbschnitt: String? = null,
    // Open news of an industry or a theme (identifier of the row)
    onNews: (String) -> Unit = {},
) {
    var alleYahoo by lage::alleYahoo
    var yahoo by remember { mutableStateOf<List<Quote>?>(null) }
    // Reddit: all sources at once, so that the neighboring page is already there when swiping
    var reddit by remember { mutableStateOf<Map<String, List<MarketApi.Erwaehnung>>>(emptyMap()) }
    var archiv by remember { mutableStateOf<Trendverlauf.Archiv?>(null) }
    // With your own Reddit access the German subreddits are added as a further page
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val filter = remember(state.isRedditActive(einstellungen)) { redditFilter(state.isRedditActive(einstellungen)) }
    var rotation by remember { mutableStateOf<Branchentrends.Rotation?>(null) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { yahoo = state.yahooTrends() }
            launch { rotation = runCatching { state.sectorRotation() }.getOrNull() }
        }
    }
    // Industries and themes: one period as with the chart (1T to 1J) for industries and baskets
    var branchenZeitraum by lage::branchenZeitraum
    val trend = rememberTrendList(state, branchenZeitraum)
    val trendZustand = remember { TrendListeZustand() }
    LaunchedEffect(filter) {
        coroutineScope {
            filter.forEach { (q, _) ->
                launch {
                    val l = state.redditTrends(q)
                    // Read only after the fetch: the fetch writes today into the history
                    archiv = state.trendArchive()
                    reddit = reddit + (q to l)
                }
            }
        }
    }

    // Reddit sources as pages of a pager as in copytrading: the whole page follows the finger, the pill glides
    // along. Read the remembered page only at the start.
    val redditPager = rememberPagerState(initialPage = Snapshot.withoutReadObservation { lage.redditSeite }.coerceIn(0, filter.size - 1)) { filter.size }
    val redditScope = rememberCoroutineScope()
    if (merken) LaunchedEffect(redditPager) {
        snapshotFlow { redditPager.currentPage }.collect { lage.redditSeite = it }
    }
    var redditZeit by lage::redditZeit
    var redditAlle by remember(redditZeit) { mutableStateOf(false) }
    val heute = Trendverlauf.dayOf(System.currentTimeMillis())
    val redditJe = remember(filter, reddit, archiv, redditZeit, redditAlle, heute) {
        filter.map { (q, _) -> redditData(q, REDDIT_ZEITEN[redditZeit], reddit[q], archiv, redditAlle, heute, if (q == app.tryfolio.engine.RedditAuswertung.QUELLE) { sym, name -> state.redditDeHours(sym, name) } else null, state.redditDeAbdeckung) }
    }
    // Read the initial position without observation, otherwise every scroll step rebuilds the whole page.
    val liste = rememberListScrolledPast({ lage.index }, { lage.versatz })
    if (merken && startAbschnitt != null) LaunchedEffect(trend.geladen) {
        if (trend.geladen) {
            val thema = startAbschnitt.substringAfter(':', "").ifBlank { null }
            // „reddit“: header of the Reddit list (reference from sentiment)
            liste.scrollToKey(if (startAbschnitt == "reddit") "reddit-kopf" else thema?.let { trendZustand.themeForTrend(it) } ?: TREND_KOPF)
        }
    }
    if (merken) LaunchedEffect(liste) {
        snapshotFlow { liste.firstVisibleItemIndex to liste.firstVisibleItemScrollOffset }.collect { (i, v) -> lage.index = i; lage.versatz = v }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        // Fear & Greed and Reddit sentiment
        if (mitStimmung) item(key = "stimmung") { SentimentSection(state, onOpen) }
        trendListSection(state, trend, trendZustand, branchenZeitraum, { branchenZeitraum = it }, onOpen, onNews)
        rotation?.let { r -> item(key = "rotation") { RotationCard(r) } }
        item(key = "beschleunigt") { AcceleratingSection(state, trend.inhalt) }

        item(key = "yahoo-kopf") { SectionHeader(S.trYahoo) }
        val yl = yahoo
        when {
            yl == null -> item(key = "yahoo-laedt") { EmptyHint(S.trLaedt) }
            yl.isEmpty() -> item(key = "yahoo-leer") { EmptyHint(S.heatmapLeer) }
            else -> itemsIndexed(yl.take(if (alleYahoo) yl.size else 10), key = { _, it -> "y-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, q ->
                AssetRow(
                    state = state, trenner = zi > 0,
                    symbol = q.symbol,
                    name = app.tryfolio.engine.Runde10c.yahooShortName(displayName(q.symbol, q.name)),
                    subtitle = q.symbol + "  " + Fmt.quotePriceText(q),
                    change = q.changePct,
                    changeText = Fmt.pct(abs(q.changePct)),
                    onClick = { onOpen(q.symbol) },
                )
            }
        }
        if (yl != null && app.tryfolio.market.SecRueckfall.showsCoinGecko(yl.take(if (alleYahoo) yl.size else 10).map { it.symbol }, state.trendAusCoinGecko)) item(key = "yahoo-coingecko") { CoinGeckoAttribution() }
        if ((yl?.size ?: 0) > 10) item(key = "yahoo-mehr") { ListArrow(alleYahoo, label = if (alleYahoo) null else S.bbAll(yl?.size ?: 0)) { alleYahoo = !alleYahoo } }

        item(key = "reddit-kopf") {
            // Methodology behind the info icon; only what was not reached stays visible (see below)
            val deMethodik = if (filter.size > REDDIT_FILTER.size) " " + S.trRedditDeHinweis + (state.redditDeAbdeckung?.let { " " + S.trRedditDeCoverage(it) } ?: "") else ""
            MarketInfoHeader(S.trReddit, S.trRedditHinweis + deMethodik)
            TrackingTabs(
                filter.size, pager = redditPager, titel = { filter[it].second() },
                modifier = Modifier.padding(vertical = 4.dp),
            ) { i -> redditScope.launch { redditPager.animateScrollToPage(i) } }
            // Period of the mentions in the timeline as with the chart
            TimeBar(REDDIT_ZEITEN.map { S.trRedditPeriod(it) }, selected = redditZeit, onSelect = { redditZeit = it },
                modifier = Modifier.padding(horizontal = 12.dp))
        }
        // The Reddit sources are pages of a pager: each page has its own rows and row heights and snaps fully into place when
        // swiping. The pager passes nothing on to the outer tabs at the edge as long as the same gesture is running.
        item(key = "reddit-seiten", contentType = "reddit-seiten") {
            // Arrow as long as the list is shortened or expanded at length
            val redditPfeil: (RedditDaten?) -> Boolean = { d -> d != null && (d.mehr || (redditAlle && d.zeilen.size > REDDIT_KURZ)) }
            val richtung = LocalWischRichtung.current
            HorizontalPager(
                state = redditPager, verticalAlignment = Alignment.Top,
                userScrollEnabled = richtung?.senkrecht != true,
                key = { filter.getOrNull(it)?.first ?: it },
                modifier = Modifier.fillMaxWidth().confineInnerPager().animateContentSize(),
            ) { q ->
                val d = redditJe.getOrNull(q)
                Column(Modifier.fillMaxWidth()) {
                    if (d != null) {
                        RedditStand(d)
                        d.zeilen.forEachIndexed { k, z -> key(k) { WithDivider(k > 0) { RedditRow(state, z, onOpen) } } }
                        if (redditPfeil(d)) ListArrow(redditAlle, label = if (redditAlle) null else S.bbAll(d.gesamt)) { redditAlle = !redditAlle }
                    }
                }
            }
        }
        // Missing subreddits of the German count are only known after the fetch
        item(key = "reddit-hinweis") {
            if (filter.size > REDDIT_FILTER.size) state.redditDeFehlt.takeIf { it.isNotEmpty() }?.let { fehlt ->
                Hinweis(S.trRedditDeMissing(fehlt.joinToString(", ") { sub -> "r/$sub" }))
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
    }
    TrendListSheets(trend, trendZustand)
}

// Reddit rows in the shortened list
private const val REDDIT_KURZ = 15

private class RedditDaten(val hinweis: String?, val leer: String?, val zeilen: List<RedditEintrag>, val mehr: Boolean, val gesamt: Int = 0)

private class RedditEintrag(
    val symbol: String,
    val name: String,
    val untertitel: String,
    val rangAenderung: Int = 0,
    val aenderung: Double?,
    val aenderungText: String?,
    val rechts: String?,
    val rechtsKlein: String,
    val balken: List<Int>?,
    val beschriftung: List<String?>,
    val bekanntAb: Int,
    // Time axis of the bars: start of the first bar, width of one bar (milliseconds) and period in days for the price
    val balkenStart: Long = 0L,
    val balkenBreite: Long = TAG_MS,
    val kursTage: Int = 1,
)

// One source on Reddit: for 24 hours the list from ApeWisdom with rank and change, otherwise the ranking from the
// history with bars per day (year: per week) and the day on which the security was discussed most.
private fun redditData(
    quelle: String, tage: Int, liste: List<MarketApi.Erwaehnung>?, a: Trendverlauf.Archiv?, alle: Boolean, heute: Long,
    stunden: ((String, String) -> List<Int>?)? = null, abdeckung: Int? = null,
): RedditDaten {
    val krypto = quelle == "all-crypto"
    // Cryptocurrencies appear at ApeWisdom as „BTC.X“, in the app as „BTC-EUR“; 4chan mixes stocks and crypto
    val symbolFuer = { k: String -> if (krypto || k.trim().uppercase().endsWith(".X")) Trendverlauf.normal(k) + "-EUR" else k }
    val zahl = if (alle) 50 else REDDIT_KURZ
    val jetztMs = System.currentTimeMillis()
    if (tage == 1) {
        if (liste == null) return RedditDaten(null, S.trLaedt, emptyList(), false)
        if (liste.isEmpty()) return RedditDaten(null, S.trRedditKeine, emptyList(), false)
        val zeilen = liste.take(zahl).map { e ->
            // Change of mentions compared with 24 hours ago; „neu“ (new) only with a known previous value of 0, without a previous value nothing
            val vorher = e.erwaehnungenVorher?.takeIf { it > 0 }
            val delta = vorher?.let { (e.erwaehnungen.toDouble() / it - 1) * 100 }
            val kuerzel = Trendverlauf.normal(e.ticker)
            RedditEintrag(
                symbol = symbolFuer(e.ticker),
                name = e.name.ifBlank { kuerzel },
                untertitel = S.trRank(e.rang, kuerzel),
                rangAenderung = e.rangVorher?.takeIf { it > 0 }?.let { it - e.rang } ?: 0,
                aenderung = delta,
                aenderungText = delta?.let { Fmt.pct(abs(it), 0) },
                rechts = if (e.erwaehnungenVorher == 0) S.copyNew else null,
                rechtsKlein = S.trMentions(e.erwaehnungen),
                // Mentions per hour from the posts read; where the posts do not cover 24 hours, the
                // earlier hours are unknown
                balken = stunden?.invoke(e.ticker, e.name)?.takeIf { l -> l.any { it > 0 } }, beschriftung = hourLabels(),
                bekanntAb = (24 - (abdeckung ?: 24)).coerceAtLeast(0),
                balkenStart = jetztMs - 24 * 3_600_000L, balkenBreite = 3_600_000L, kursTage = 1,
            )
        }
        return RedditDaten(null, null, zeilen, liste.size > zahl, minOf(liste.size, 50))
    }
    if (a == null) return RedditDaten(null, S.trLaedt, emptyList(), false)
    val seit = Trendverlauf.seit(a, quelle)
    // Note as long as the history is shorter than the period
    val hinweis = if (seit == null || heute - seit + 1 < tage) S.trHistorySince(seit?.let { Fmt.date(it * TAG_MS) }) else null
    val rangliste = Trendverlauf.rankingOf(a, quelle, tage, heute)
    if (rangliste.isEmpty()) return RedditDaten(hinweis, if (liste?.isEmpty() == true) S.trRedditKeine else S.heatmapLeer, emptyList(), false)
    val woche = tage > 60
    // The name from the 24-hour list also applies to the long periods, otherwise SPY there is named like the tokenized .X paper
    val listeNamen = liste.orEmpty().filter { !it.ticker.trim().uppercase().endsWith(".X") && it.name.isNotBlank() }
        .associate { Trendverlauf.normal(it.ticker) to it.name }
    // Unknown days (before the first fetch) only as a dash
    val bekannt = (seit ?: heute).let { s -> if (woche) ((s - (heute - tage + 1)) / 7).toInt() else (s - (heute - tage + 1)).toInt() }.coerceAtLeast(0)
    var beschriftung: List<String?>? = null
    val zeilen = rangliste.take(zahl).mapIndexed { i, (k, summe) ->
        val delta = app.tryfolio.engine.RedditVorperiode.changeOf(a, quelle, k, tage, heute)
        val spitze = Trendverlauf.topOf(a, quelle, k, tage, heute)
        val reihe = Trendverlauf.seriesOf(a, quelle, k, tage, heute)
        val balken = if (woche) Trendverlauf.bundle(reihe, 7) else reihe
        val spitzeText = spitze?.let { (t, _) ->
            if (woche) S.trPeakWeek(Fmt.dayMonth(maxOf(weekStartDay(t, heute, tage), seit ?: Long.MIN_VALUE) * TAG_MS)) else S.trPeak(Fmt.dayMonth(t * TAG_MS))
        }
        val b = beschriftung ?: barLabels(balken.size, heute, woche).also { beschriftung = it }
        RedditEintrag(
            symbol = symbolFuer(k),
            name = listeNamen[k] ?: a.namen[k]?.ifBlank { null } ?: k,
            untertitel = listOfNotNull(S.trRank(i + 1, k), spitzeText).joinToString("  "),
            aenderung = delta, aenderungText = delta?.let { Fmt.pct(abs(it), 0) },
            // With the change versus the previous period, it is on the right, the number of mentions below it
            rechts = if (delta != null) null else Fmt.num(summe.toDouble(), 0),
            rechtsKlein = if (delta != null) S.trMentions(summe) else S.trErwaehnungenKurz,
            balken = balken, beschriftung = b, bekanntAb = bekannt,
            balkenStart = (heute - balken.size * (if (woche) 7L else 1L) + 1) * TAG_MS, balkenBreite = (if (woche) 7L else 1L) * TAG_MS, kursTage = tage,
        )
    }
    return RedditDaten(hinweis, null, zeilen, rangliste.size > zahl, minOf(rangliste.size, 50))
}

@Composable
private fun RedditStand(d: RedditDaten) {
    Column(Modifier.fillMaxWidth()) {
        d.hinweis?.let { Hinweis(it) }
        d.leer?.let { EmptyHint(it) }
        // The reference of the percentage and the rank is stated in the page, not only behind the info icon
        if (d.leer == null) Text(app.tryfolio.i18n.Runde10cTexte.t("rd.basis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    }
}

@Composable
private fun RedditRow(state: AppState, e: RedditEintrag, onOpen: (String) -> Unit) {
    // Rows with bars expand (price and mentions on one time axis); without bars the tap opens the security
    var offen by remember(e.symbol, e.kursTage) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        AssetRow(
            symbol = e.symbol,
            name = e.name,
            subtitle = e.untertitel,
            subtitleRang = e.rangAenderung,
            change = e.aenderung,
            changeText = e.aenderungText,
            rightPlain = e.rechts,
            rightCaption = e.rechtsKlein,
            onClick = { if (e.balken == null) onOpen(e.symbol) else offen = !offen },
        )
        e.balken?.let { b ->
            if (offen) PriceAndMentions(state, e, b) { onOpen(e.symbol) }
            else MentionBars(
                b, beschriftung = e.beschriftung, bekanntAb = e.bekanntAb,
                modifier = Modifier.padding(start = 70.dp, end = 20.dp).padding(bottom = 10.dp),
            )
        }
    }
}

// Expanded row of a security: mentions as bars and the price as a line on a shared time axis, so that
// one can see whether the chatter came before or after the price movement. The price is only loaded on expanding (one query
// via the cached price path); until then the bars stand alone. Tapping or dragging reads off time, price and
// mentions of the position.
@Composable
private fun PriceAndMentions(state: AppState, e: RedditEintrag, balken: List<Int>, onOpen: () -> Unit) {
    val start = e.balkenStart
    val ende = start + balken.size * e.balkenBreite
    val range = remember(e.kursTage) { Verlaufsdarstellung.rangeForDays(if (e.kursTage <= 1) 2 else e.kursTage) }
    var kerzen by remember(e.symbol, range) { mutableStateOf<List<Candle>?>(null) }
    LaunchedEffect(e.symbol, range) {
        val k = runCatching { state.candles(e.symbol, range) }.getOrDefault(emptyList())
        currentCoroutineContext().ensureActive()
        kerzen = k
    }
    val kurs = remember(kerzen, start, ende) {
        kerzen.orEmpty().filter { it.t in start..ende && it.close.isFinite() && it.close > 0 }.sortedBy { it.t }.map { it.t to it.close }
    }
    val stunden = e.balkenBreite < TAG_MS
    val zeitText = { t: Long -> if (stunden) Fmt.time(t) else Fmt.dayMonth(t) }
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val balkenFarbe = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    // Price line by direction over the whole period
    val signalFarben = LocalSignal.current
    val linie = when {
        kurs.size < 2 -> MaterialTheme.colorScheme.onSurface
        kurs.last().second > kurs.first().second -> signalFarben.up
        kurs.last().second < kurs.first().second -> signalFarben.down
        else -> MaterialTheme.colorScheme.onSurface
    }
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    var gewaehlt by remember(kurs, balken) { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 20.dp).padding(bottom = 8.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).fingerScrub(start, ende) { p, groesse ->
                gewaehlt = p?.let { (it.x / groesse.width).coerceIn(0f, 1f) }
            },
        ) {
            val oben = 16.dp.toPx()
            val hoehe = size.height - oben
            fun x(t: Long) = (t - start).toFloat() / (ende - start) * size.width
            val max = balken.maxOrNull()?.coerceAtLeast(1) ?: 1
            val platz = size.width / balken.size
            val breite = (platz * 0.7f).coerceAtMost(14.dp.toPx())
            balken.forEachIndexed { i, w ->
                if (i < e.bekanntAb || w <= 0) return@forEachIndexed
                val h = (hoehe * 0.42f * w / max).coerceAtLeast(2.dp.toPx())
                drawRoundRect(balkenFarbe, Offset(platz * i + platz / 2 - breite / 2, size.height - h), Size(breite, h), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            }
            if (kurs.size >= 2) {
                val lo = kurs.minOf { it.second }
                val hi = kurs.maxOf { it.second }.let { if (it - lo < 1e-9) lo + 1 else it }
                // The price gets the upper three fifths so that it does not cover the bars
                fun y(v: Double) = oben + hoehe * 0.55f * (1f - ((v - lo) / (hi - lo)).toFloat())
                val pfad = Path()
                kurs.forEachIndexed { i, (t, v) -> if (i == 0) pfad.moveTo(x(t), y(v)) else pfad.lineTo(x(t), y(v)) }
                drawPath(pfad, linie, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
                // Highest and lowest price at the left edge
                for ((v, istHoch) in listOf(hi to true, lo to false)) {
                    val m = messer.measure(Fmt.parseEuroAmount(v, 2), klein.copy(color = schrift))
                    val ty = if (istHoch) y(v) - m.size.height - 1.dp.toPx() else y(v) + 1.dp.toPx()
                    drawText(m, topLeft = Offset(0f, ty.coerceAtLeast(oben)))
                }
            }
            gewaehlt?.let { f ->
                val t = start + (f * (ende - start)).toLong()
                val px = f * size.width
                drawLine(schrift, Offset(px, oben), Offset(px, size.height), strokeWidth = 1f)
                val ki = Verlaufsdarstellung.nextOne(kurs.map { it.first }, t)
                val kw = ki?.let { kurs[it].second }
                val n = Verlaufsdarstellung.bucketOf(t, start, e.balkenBreite, balken.size)?.let { balken[it] } ?: 0
                val text = S.trPriceReading(zeitText(t), kw?.let { Fmt.parseEuroAmount(it, 2) } ?: "–", n)
                val m = messer.measure(text, klein.copy(color = schrift))
                drawText(m, topLeft = Offset((px - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), 0f))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(zeitText(start), style = klein, color = schrift, modifier = Modifier.weight(1f))
            if (kerzen == null) Text(S.trLaedt, style = klein, color = schrift)
            else Text(zeitText(ende - 1), style = klein, color = schrift)
        }
        LegendBar(
            listOfNotNull(
                LegendeEintrag(DiagrammTexte.t("tr.erw"), balkenFarbe, LegendeForm.FLAECHE),
                if (kurs.size >= 2) LegendeEintrag(DiagrammTexte.t("tr.kurs"), linie, LegendeForm.LINIE) else null,
            ),
            Modifier.padding(top = 2.dp),
        )
        Text(S.trZumWert, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(0.dp, onClick = onOpen).padding(vertical = 8.dp))
    }
}

// First day of the week block that tag lies in (blocks as in Trendverlauf.buendeln, the most recent ends today).
private fun weekStartDay(tag: Long, heute: Long, tage: Int): Long {
    val von = heute - tage + 1
    val rest = tage % 7
    if (rest > 0 && tag < von + rest) return von
    return von + rest + (tag - von - rest) / 7 * 7
}

// Labels below the 24 hourly bars: every sixth hour with the time, the most recent bar ends now.
private fun hourLabels(jetzt: Long = System.currentTimeMillis()): List<String?> = List(24) { i ->
    if (i % 6 == 0) Fmt.time(jetzt - (24 - i) * 3_600_000L).substringBefore(':') else null
}

// Labels below the bars: for up to seven days every weekday, for 30 or 60 days every seventh
// or fourteenth day counted from the most recent, for the year (weeks) January, April, July and October. heute: most recent day.
internal fun barLabels(anzahl: Int, heute: Long, wochen: Boolean = false): List<String?> {
    val sprache = app.tryfolio.i18n.I18n.locale
    fun dateOf(tag: Long) = java.time.LocalDate.ofEpochDay(tag)
    if (wochen) {
        // Blocks as in Trendverlauf.buendeln: the most recent ends today
        val start = heute - anzahl * 7L + 1
        var vorher = -1
        return List(anzahl) { j ->
            val d = dateOf(start + j * 7L)
            val m = d.monthValue
            val text = if (m != vorher && m in setOf(1, 4, 7, 10) && vorher != -1) {
                d.month.getDisplayName(java.time.format.TextStyle.SHORT, sprache).removeSuffix(".")
            } else null
            vorher = m
            text
        }
    }
    if (anzahl <= 7) {
        return List(anzahl) { i ->
            dateOf(heute - anzahl + 1 + i).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, sprache).removeSuffix(".")
        }
    }
    val abstand = if (anzahl > 40) 14 else 7
    return List(anzahl) { i ->
        val zurueck = anzahl - 1 - i
        if (zurueck % abstand == 0) Fmt.dayMonth((heute - zurueck) * TAG_MS).removeSuffix(".") else null
    }
}

// Mentions as bars, oldest on the left, below them beschriftung (days or months, see barLabels).
// The highest bar is highlighted and carries its number; values before bekanntAb are unknown (the app was not yet
// recording) and are only drawn as a fine baseline.
@Composable
internal fun MentionBars(werte: List<Int>, beschriftung: List<String?>, modifier: Modifier = Modifier, bekanntAb: Int = 0) {
    if (werte.isEmpty()) return
    val hoch = MaterialTheme.colorScheme.primary
    val normal = hoch.copy(alpha = 0.35f)
    val leer = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val klein = MaterialTheme.typography.labelSmall
    // Form the styles once: in drawing, every label creates a new TextStyle that misses the text cache
    val stilHoch = remember(klein, hoch) { klein.copy(color = hoch) }
    val stilGrau = remember(klein, schrift) { klein.copy(color = schrift) }
    val messer = rememberTextMeasurer()
    val max = werte.max()
    val spitze = if (max > 0) werte.indexOf(max) else -1
    // Own layer: when scrolling, the finished graphic is moved instead of redrawn
    Canvas(modifier.fillMaxWidth().height(66.dp).graphicsLayer()) {
        val n = werte.size
        // Room at the top for the peak number so that it does not protrude into the rows above (5.94)
        val oben = 18.dp.toPx()
        val unten = 16.dp.toPx()
        val flaeche = size.height - oben - unten
        // Few values (about seven days) stand on the left at a fixed width instead of being spread across the whole row
        val platz = minOf(size.width / n, 34.dp.toPx())
        val breite = (platz * 0.62f).coerceAtMost(12.dp.toPx()).coerceAtLeast(1f)
        val grund = 1.dp.toPx()
        werte.forEachIndexed { i, w ->
            val mitte = platz * i + platz / 2
            val bekannt = i >= bekanntAb && w > 0
            val h = if (bekannt) (flaeche * w / max).coerceAtLeast(2.dp.toPx()) else grund
            drawRoundRect(
                if (!bekannt) leer else if (i == spitze) hoch else normal,
                Offset(mitte - breite / 2, oben + flaeche - h), Size(breite, h), CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            fun text(s: String, y: Float, farbe: Color) {
                val m = messer.measure(s, if (farbe == hoch) stilHoch else stilGrau)
                val x = (mitte - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f))
                drawText(m, topLeft = Offset(x, y))
            }
            if (i == spitze) text(Fmt.num(w.toDouble(), 0), (oben + flaeche - h - 16.dp.toPx()).coerceAtLeast(0f), hoch)
            beschriftung.getOrNull(i)?.let { text(it, size.height - unten + 2.dp.toPx(), schrift) }
        }
    }
}

private const val TAG_MS = 86_400_000L

@Stable
class TrendsLage {
    var branchenZeitraum by mutableIntStateOf(1)
    var alleYahoo by mutableStateOf(false)
    var redditSeite by mutableIntStateOf(0)
    var redditZeit by mutableIntStateOf(0)
    var index by mutableIntStateOf(0)
    var versatz by mutableIntStateOf(0)
}

// Periods for Reddit: 24 hours (live), week, month, year (52 weeks).
internal val REDDIT_ZEITEN = listOf(1, 7, 30, 364)

// Filter for ApeWisdom: all stock subreddits, only r/wallstreetbets, crypto, 4chan /biz/ (since 5.92).
internal val REDDIT_FILTER: List<Pair<String, () -> String>> = listOf(
    "all-stocks" to { S.stocks },
    "wallstreetbets" to { "r/wallstreetbets" },
    "all-crypto" to { S.crypto },
    "4chan" to { "4chan /biz/" },
)

// The filters for the trends; with your own Reddit access also the German subreddits, counted by the app.
internal fun redditFilter(deutsch: Boolean): List<Pair<String, () -> String>> =
    if (deutsch) REDDIT_FILTER + (app.tryfolio.engine.RedditAuswertung.QUELLE to { S.trFilterDeutsch }) else REDDIT_FILTER

@Composable
private fun Hinweis(text: String) {
    ExpandableText(text, Modifier.padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 14.dp))
}

// History of an industry as a portfolio (since 5.92): what 1,000 euros would have become in the selected period, as a line.
// The resolution follows the period (day 2 minutes, week 15 minutes, month 30 minutes, longer daily); for the day the
// previous close is the reference. A tap on the row below opens the ETF.
@Composable
internal fun IndustryPortfolio(
    state: AppState, symbol: String, taeglich: List<Candle>, tage: Int, fondsgroesse: Double?,
    einzug: PaddingValues = PaddingValues(start = 70.dp, end = 20.dp), onEtf: () -> Unit,
) {
    val range = remember(tage) { Verlaufsdarstellung.rangeForDays(tage) }
    var serie by remember(symbol, range) { mutableStateOf<List<Candle>?>(null) }
    LaunchedEffect(symbol, range) {
        val k = runCatching { state.candles(symbol, range) }.getOrDefault(emptyList())
        currentCoroutineContext().ensureActive()
        serie = k
    }
    val verlauf = remember(serie, taeglich, tage) {
        val k = serie
        if (k != null && k.size >= 2) {
            // The same reference price as the row's percentage, otherwise „Aus 1.000 € waeren …“ contradicts the row
            val bezug = Branchentrends.benchmarkRatio(taeglich, tage)?.let { k.maxBy { c -> c.t }.close * it }
            Verlaufsdarstellung.historyOf(k, Verlaufsdarstellung.startOf(k, tage), bezug)
        } else Branchentrends.portfolioOf(taeglich, tage)
    }
    Column(Modifier.fillMaxWidth().padding(einzug).padding(bottom = 8.dp)) {
        if (serie == null) {
            Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (verlauf.size >= 2) {
            // The start amount is a round amount in the display currency (not 1,000 euros converted); the series computes with 1,000
            val start = Verlaufsdarstellung.startAmount(Fmt.anzeigeJeEuro)
            val faktor = start / 1000.0
            val zeit = { t: Long -> if (tage <= 1) Fmt.time(t) else if (tage <= 31) Fmt.dayMonth(t) + " " + Fmt.time(t) else Fmt.dayMonth(t) + " " + java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).year }
            Text(
                DiagrammTexte.t("bd.titel", Fmt.rounded(start, 0)) + " " + Fmt.rounded(verlauf.last().second * faktor, 0), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp),
            )
            // Time range, last value and the line at 1,000 are in the history itself
            FreeHistoryChart(verlauf, 1000.0, wertText = { Fmt.rounded(it * faktor, 0) }, zeitText = zeit, ohneLuecken = true, schwelleGrund = MaterialTheme.colorScheme.background)
        }
        // ETF behind the industry: ticker and fund size
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(symbol, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
            fondsgroesse?.let {
                Text(S.stMarktwert + " " + Fmt.compactDollar(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
        Text(S.trZumEtf, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(0.dp, onClick = onEtf).padding(vertical = 8.dp))
    }
}

// Sector rotation (since 5.92): from which industries money flows out, into which it flows, and the presumed reason.
@Composable
private fun RotationCard(r: Branchentrends.Rotation) {
    val deutsch = I18n.lang == Lang.DE
    // With the strength over the last month against the average of all industries, so that the row can be verified
    fun namesOf(l: List<Branchentrends.Branche>) = l.joinToString(", ") { b ->
        (if (deutsch) b.de else b.en) + (r.staerke[b.symbol]?.let { " " + app.tryfolio.i18n.Runde7dTexte.t("rot.pkt", (if (it >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(it), 1)) } ?: "")
    }
    var erklaerung by rememberSheetOpen("Trends:erklaerung#1")
    val schnittText = if (r.schnitt.isNaN()) "" else (if (r.schnitt >= 0) "+" else "\u2212") + Fmt.num(kotlin.math.abs(r.schnitt), 1) + " %"
    val infoText = S.rotInfo + "\n\n" + app.tryfolio.i18n.Runde7dTexte.t("rot.info") + "\n\n" + (if (deutsch)
        "Zwei verschiedene Zahlen:\n\u2022 Die Trendliste zeigt die Kursänderung der Branche im gewählten Zeitraum, etwa Halbleiter \u221212,7 % in 30 Tagen\n" +
            "\u2022 Hier steht der Abstand zum Schnitt aller Branchen in Prozentpunkten (Pkt.)\n\u2022 Beispiel: Fällt der Schnitt aller Branchen um 3,5 % und Halbleiter um 12,7 %, liegt Halbleiter 9,2 Pkt. hinter dem Schnitt" +
            (if (schnittText.isEmpty()) "" else "\n\nDer Schnitt aller Branchen liegt aktuell bei $schnittText.")
    else
        "Two different numbers:\n\u2022 The trends list shows the price change of the industry over the chosen period, for example semiconductors \u221212.7% in 30 days\n" +
            "\u2022 Here you see the gap to the average of all industries in percentage points (pts)\n\u2022 Example: if the average of all industries falls 3.5% and semiconductors fall 12.7%, semiconductors trail the average by 9.2 pts" +
            (if (schnittText.isEmpty()) "" else "\n\nThe average of all industries is currently $schnittText."))
    if (erklaerung) MarketInfoSheet(S.rotTitel, infoText) { erklaerung = false }
    Column(Modifier.fillMaxWidth()) {
        MarketInfoHeader(S.rotTitel, infoText)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(Radius.card))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { erklaerung = true }.padding(16.dp),
        ) {
            if (r.staerke.size >= 6) RotationGraphic(r, deutsch)
            if (r.nach.isEmpty() && r.aus.isEmpty()) {
                Text(S.rotKeine, style = MaterialTheme.typography.bodyMedium)
            } else {
                // The key statement is the two rows; the presumed reason is small below
                // The period is in the row: the card measures 30 days, the list below it the selected period
                Text(app.tryfolio.i18n.Runde10cTexte.t("rot.basis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                if (r.aus.isNotEmpty()) RotationRow(S.rotAus, namesOf(r.aus), LocalSignal.current.down, oben = false)
                if (r.nach.isNotEmpty()) RotationRow(S.rotNach, namesOf(r.nach), LocalSignal.current.up, oben = r.aus.isNotEmpty())
                if (r.grund != Branchentrends.Grund.UNKLAR) {
                    Text(S.redReason(r.grund.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

// Label with a fixed distance to the industries, the industries wrap in their own column.
@Composable
private fun RotationRow(titel: String, namen: String, farbe: Color, oben: Boolean = true) {
    Row(Modifier.padding(top = if (oben) 8.dp else 0.dp)) {
        Text(titel, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline().widthIn(min = 56.dp))
        Spacer(Modifier.width(16.dp))
        Text(namen, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alignByBaseline().weight(1f))
    }
}

// All industries at a glance: bars from the average to the right (grown against the average, green) or left
// (shrunk, red), stronger the larger the distance, in front a dot in the color of the industry kind.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RotationGraphic(r: Branchentrends.Rotation, deutsch: Boolean) {
    val signal = LocalSignal.current
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val achse = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    fun rotationKindColor(a: Branchentrends.Art) = when (a) {
        Branchentrends.Art.DEFENSIV -> Color(0xFF4F9DDE)
        Branchentrends.Art.ZYKLISCH -> Color(0xFFF2A33A)
        Branchentrends.Art.WACHSTUM -> Color(0xFFB57BEE)
        Branchentrends.Art.ROHSTOFF -> Color(0xFFC9A227)
        Branchentrends.Art.ZINS -> Color(0xFF2EC4A6)
    }
    fun relationKindName(a: Branchentrends.Art) = when (a) {
        Branchentrends.Art.DEFENSIV -> if (deutsch) "Defensiv" else "Defensive"
        Branchentrends.Art.ZYKLISCH -> if (deutsch) "Zyklisch" else "Cyclical"
        Branchentrends.Art.WACHSTUM -> if (deutsch) "Wachstum" else "Growth"
        Branchentrends.Art.ROHSTOFF -> if (deutsch) "Rohstoffe" else "Commodities"
        Branchentrends.Art.ZINS -> if (deutsch) "Zinsnah" else "Rate-sensitive"
    }
    val zeilen = Branchentrends.BRANCHEN.mapNotNull { b -> r.staerke[b.symbol]?.let { b to it } }.sortedByDescending { it.second }
    val max = zeilen.maxOf { kotlin.math.abs(it.second) }.coerceAtLeast(0.5)
    val schnitt = r.schnitt
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Text(
            if (deutsch) "Gewachsen oder geschrumpft gegen den Schnitt aller Branchen, 30 Tage" else "Grown or shrunk against the average of all industries, 30 days",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp),
        )
        for ((b, v) in zeilen) {
            val farbe = (if (v >= 0) signal.up else signal.down).copy(alpha = (0.45 + 0.55 * kotlin.math.abs(v) / max).toFloat())
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(8.dp)) { drawCircle(rotationKindColor(b.art)) }
                    Spacer(Modifier.width(8.dp))
                    Text(if (deutsch) b.de else b.en, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    if (!schnitt.isNaN()) {
                        val abs = v + schnitt
                        Text((if (abs >= 0) "+" else "\u2212") + Fmt.num(kotlin.math.abs(abs), 1) + " %", style = MaterialTheme.typography.labelLarge, color = farbe, maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        (if (v >= 0) "+" else "\u2212") + Fmt.num(kotlin.math.abs(v), 1) + " " + (if (deutsch) "Pkt." else "pts"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                    )
                }
                Canvas(Modifier.fillMaxWidth().padding(top = 3.dp).height(7.dp)) {
                    val rr = CornerRadius(size.height / 2)
                    drawRoundRect(bahn, cornerRadius = rr)
                    val mitte = size.width / 2
                    val laenge = (mitte * (kotlin.math.abs(v) / max)).toFloat().coerceAtLeast(size.height)
                    val x0 = if (v >= 0) mitte else mitte - laenge
                    drawRoundRect(farbe, Offset(x0, 0f), Size(laenge, size.height), rr)
                    drawLine(achse, Offset(mitte, -1.dp.toPx()), Offset(mitte, size.height + 1.dp.toPx()), strokeWidth = 1.5.dp.toPx())
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (a in Branchentrends.Art.values()) Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(7.dp)) { drawCircle(rotationKindColor(a)) }
                Spacer(Modifier.width(4.dp))
                Text(relationKindName(a), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}
