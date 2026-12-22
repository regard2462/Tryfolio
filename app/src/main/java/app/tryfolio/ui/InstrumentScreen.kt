package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import app.tryfolio.engine.ChartSprung
import app.tryfolio.engine.Indikatoren
import app.tryfolio.engine.LivePunkt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.EditNote as EditNoteLeer
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.LaunchedEffect
import app.tryfolio.market.StandRegel
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.capitalAllocation
import app.tryfolio.riskWarnings
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.data.Side
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.EigeneMarken
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NachrichtenApis
import app.tryfolio.market.Symbols
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Trading status for the line below the price. While trading is running, nothing is shown there (on a shortened trading day the
// early close); when the exchange is closed it says when it opens again.
fun hoursLabel(status: MarketHours.Status, symbol: String = "", jetzt: java.time.Instant = java.time.Instant.now()): String {
    // Portfolio on one country's hours and a security of another exchange (SAP with US hours): the hours of the home exchange (round 8b, 960)
    if (symbol.isNotEmpty()) homeExchangeStatus(symbol, jetzt)?.let { h ->
        if (h.offen) return ""
        val uhr = "${h.uhr.hour}:${"%02d".format(h.uhr.minute)}"
        val morgen = !h.heute && jetzt.atZone(h.zone).dayOfWeek.plus(1) == h.wochentag
        val wann = opensWhenText(h.heute, morgen, h.wochentag, uhr)
        return app.tryfolio.i18n.Runde8bTexte.t("h.heimatZu", h.name, wann)
    }
    val w = status.window ?: return ""
    fun t(lt: java.time.LocalTime) = "${lt.hour}:${"%02d".format(lt.minute)}"
    // [7b] Trading hours are in the local time of the configured venue region (for the USA New York, not Brussels or Berlin):
    // without the local time, "9:30 Uhr" read wrongly for a security from Brussels
    val ort = MarketHours.zone.id.substringAfterLast('/').replace('_', ' ')
    fun withPlace(text: String) = text
    if (status.open) return status.kurzSchluss?.let { withPlace(S.shortTradingDay(t(it))) } ?: ""
    return withPlace(
        app.tryfolio.i18n.Runde8bTexte.t("h.boerse", opensWhenText(status.opensToday, isTomorrowGenerally(status, jetzt), status.nextOpenWeekday, t(w.open))),
    )
}

// Text "heute 9:00", "morgen 9:00" or "Montag 9:00" for the status line (Runde8bTexte, without "Uhr")
internal fun opensWhenText(heute: Boolean, morgen: Boolean, wochentag: java.time.DayOfWeek?, uhr: String): String {
    val r = app.tryfolio.i18n.Runde8bTexte
    return when {
        heute -> r.t("h.oeffnetHeute", uhr)
        morgen -> r.t("h.oeffnetMorgen", uhr)
        else -> r.t("h.oeffnetAm", wochentag?.let { S.weekday(it) } ?: "", uhr)
    }
}

// Tomorrow: the next trading start is on the day after today (zone of the trading hours, MarketHours.zone)
internal fun isTomorrowGenerally(status: MarketHours.Status, jetzt: java.time.Instant): Boolean {
    if (status.opensToday || status.nextOpen <= 0L) return false
    val naechster = java.time.Instant.ofEpochMilli(status.nextOpen).atZone(MarketHours.zone).toLocalDate()
    return naechster == jetzt.atZone(MarketHours.zone).toLocalDate().plusDays(1)
}

// Home exchange of a security with the next opening in device time: for a portfolio on country hours the exchange of another
// country, with Germany's hours (LS Exchange) every exchange except the US venues; otherwise null.
internal fun homeExchangeStatus(symbol: String, jetzt: java.time.Instant = java.time.Instant.now()): app.tryfolio.engine.Runde8bLogik.Heimat? {
    val h = app.tryfolio.engine.Runde8bLogik.homeMarketStatus(symbol, MarketHours.zeiten.land, jetzt)
        ?: if (MarketHours.zeiten === MarketHours.DEUTSCHLAND) app.tryfolio.engine.Runde8bLogik.homeStatusLs(symbol, jetzt) else null
    return h?.inDeviceZone(jetzt, java.time.ZoneId.systemDefault())
}

// Time of the next opening (exchange local time); empty when trading is running or goes around the clock.
fun openingTimeText(status: MarketHours.Status): String {
    val w = status.window ?: return ""
    if (status.open) return ""
    return "${w.open.hour}:${"%02d".format(w.open.minute)}"
}

// Opening of the security's exchange (home exchange as in the status line, otherwise the configured region), not fixed at 9:30
fun openingTimeTextFor(symbol: String, status: MarketHours.Status): String {
    homeExchangeStatus(symbol)?.let { h ->
        return if (h.offen) "" else "${h.uhr.hour}:${"%02d".format(h.uhr.minute)}"
    }
    return openingTimeText(status)
}

// Security page in wide layout: from these entries on, the content is in the right column
private val SPALTE_RECHTS_AB: Set<Any> = setOf("stand-hinweis", "archiv-stand", "kennzahlen-fehlen", "kennzahlen-luecke", "kennzahlen")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstrumentScreen(
    state: AppState,
    symbol: String,
    onBack: () -> Unit,
    onOpenDerivative: (String) -> Unit,
    onOpenRoute: (String) -> Unit = {},
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    // Price from the last launch, only for display until the fresh price is there; orders and purchases use only quote
    val altKurse by state.market.altKurse.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val companies by state.companies.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Source switches: the page redraws when the main source is turned off or on
    val ausWahlKz by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlKz.size
    val signal = LocalSignal.current
    val clipboard = LocalClipboardManager.current

    val instrument = Symbols.find(symbol)
    val type = Symbols.typeOf(symbol)
    val quote = quotes[symbol]
    val altKurs = if (quote == null) altKurse[symbol] else null
    val kursQuote = quote ?: altKurs?.quote
    // Header with only a remembered price: from today with percent and as-of time, from another day only after the fetch and without day percent
    // (reference price and percent belong to the old day), not at all while the fresh price is still coming (ChartStart.kopf)
    var kursLaedt by remember(symbol) { mutableStateOf(true) }
    val kopfZeige = if (altKurs == null) app.tryfolio.engine.ChartStart.KopfZeige.ALLES else
        app.tryfolio.engine.ChartStart.headerOf(altKurs.quote.marketTime.takeIf { it > 0 } ?: altKurs.abgerufen, System.currentTimeMillis(), MarketHours.zone, kursLaedt)
    // Short names from well-known securities and the catalogue before the long Yahoo name („Gold Dec 26“)
    // [0.78] Companies of the country list carry their name from there, even without a response from the price source
    val name = instrument?.name ?: remember(symbol) { state.companyListName(symbol) } ?: kursQuote?.name?.ifBlank { null } ?: symbol
    // Only the fresh price: buy, sell, ask and bid calculate with it, never with the stored one
    val price = quote?.price ?: 0.0
    val anzeigePreis = if (price > 0) price else if (kopfZeige != app.tryfolio.engine.ChartStart.KopfZeige.NICHTS) altKurs?.quote?.price ?: 0.0 else 0.0
    // Trading is only at a current price (the same rule as in AppState.buy); it also applies when a price of this session ages
    val handelJetzt by rememberTradingNow()
    val handelKursDa = app.tryfolio.engine.Runde12.isTradableQuote(quote, handelJetzt)
    val info = companies[symbol]
    // Tap foreign amounts to see original, dollars and euros
    val fremd = rememberMoneyDisplay(state, symbol)
    // Price, metrics and position, by tapping the price, also in the home currency
    val fxKurse by state.market.fxKurse.collectAsStateWithLifecycle()
    val heimatWaehrung = Heimatwaehrung.currencyOf(kursQuote?.nativeCurrency, fxKurse)
    var inHeimat by rememberSaveable(symbol) { mutableStateOf(false) }
    val paarFaktor = kursQuote?.takeIf { app.tryfolio.market.EzbKurse.pairOf(symbol) != null && it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0
    // An index is quoted in points: no currency symbol and no conversion
    val punkteFaktor = if (type == app.tryfolio.data.AssetType.INDEX) kursQuote?.takeIf { it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0 else 0.0
    val nativFaktor = kursQuote?.takeIf { it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0
    // [0.90] History of the home currency for the purchase value at the purchase-day rate, when the page is currently showing in it
    LaunchedEffect(heimatWaehrung, inHeimat) {
        val w = heimatWaehrung?.takeIf { inHeimat && it != "EUR" && !app.tryfolio.engine.KaufTagKurs.hasEntry(it) } ?: return@LaunchedEffect
        runCatching { state.market.historyOfExchangeRate(w) }.getOrNull()?.takeIf { it.size >= 2 }?.let {
            app.tryfolio.engine.KaufTagKurs.setTo(w, it)
            Fmt.kaufkursStand = app.tryfolio.engine.KaufTagKurs.stand
        }
    }
    val kf = KursFormat(heimatWaehrung?.takeIf { inHeimat }, heimatWaehrung?.let { ExchangeRates.rate(it, fxKurse) }, paarFaktor, punkteFaktor, nativFaktor, kursQuote?.nativeCurrency.orEmpty())
    // [0.90] Purchase value at the purchase-day rate: factor on the euro purchase value for the currency the page is currently showing
    fun purchaseFactor(p: app.tryfolio.data.Position): Double {
        Fmt.kaufkursStand
        // If the page shows the quote currency at the quote's rate (KursFormat.nativ), the purchase value uses the same rate
        kf.nativKurs?.let { return app.tryfolio.engine.KaufTagKurs.factorOf(p, Fmt.anzeigeWaehrung, it) }
        val w = heimatWaehrung?.takeIf { kf.inHeimat } ?: return app.tryfolio.engine.KaufTagKurs.factorOf(p)
        val heute = ExchangeRates.rate(w, fxKurse) ?: return 1.0
        return app.tryfolio.engine.KaufTagKurs.factorOf(p, w, heute)
    }
    // Price target in the page's currency (display currency or home currency, always the one currently shown), by tapping also in the others
    val ziel = rememberFollowingMoneyDisplay(state, "$symbol#ziel", if (kf.inHeimat) app.tryfolio.engine.Waehrungsfolge.ORIGINAL else Fmt.anzeigeWaehrung)
    val kursTippen: () -> Unit = {
        val (stufe, heimat) = Heimatwaehrung.nextAfter(Fmt.stufe, Fmt.stufen.size, heimatWaehrung != null, kf.inHeimat)
        inHeimat = heimat
        if (!heimat && stufe != Fmt.stufe) {
            if (stufe == (Fmt.stufe + 1) % Fmt.stufen.size) state.toggleCurrency() else state.stepCurrency(stufe)
        }
    }

    var range by rememberSaveable { mutableStateOf(Range.D1) }
    // [0.78] No live price (suspended, no longer traded, source only delivers the old state): the page shows the
    // last state with date, the chart ends there, buying and savings plan are blocked
    val kursZeit = kursQuote?.marketTime ?: 0L
    val veraltet = app.tryfolio.market.Kursarchiv.isOutdated(kursZeit, System.currentTimeMillis())
    var rangeGewaehlt by rememberSaveable { mutableStateOf(false) }
    // Without a live price the day chart says nothing: switch once to one year as long as nothing has been chosen
    // Price from the second price source: closing price of the last trading day, without intraday candles
    val eigeneDatei = kursQuote?.exchange == app.tryfolio.market.EigeneKurse.NAME
    val kursAnbieter = kursQuote?.exchange?.takeIf {
        it == app.tryfolio.market.MassiveKurse.NAME || it == app.tryfolio.market.TiingoKurse.NAME || it == app.tryfolio.market.TwelveDataKurse.NAME
    }
    val nurSchluss = kursAnbieter != null || eigeneDatei
    LaunchedEffect(veraltet, nurSchluss) { if ((veraltet || nurSchluss) && !rangeGewaehlt && range == Range.D1) range = Range.Y1 }
    // Custom period: whole days since 1970, 0 = a fixed period applies
    var eigenVon by rememberSaveable { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable { mutableLongStateOf(0L) }
    var zeitraumWahl by remember { mutableStateOf(false) }
    val eigen = eigenVon > 0
    // Own intraday series from an import: in 1T, 1W and 1M it applies instead of the price source, up to the last day of the file
    val intraStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val fremdReihe = remember(symbol, intraStand, range, eigen) { range.intraday && !eigen && app.tryfolio.engine.ImportIntraday.hasEntry(symbol) }
    var series by remember(symbol) { mutableStateOf(Series(emptyList())) }
    // The previously shown series while the new one is cross-fading over it (only if the new one really differs, ChartStart.wechsel)
    var ablose by remember(symbol, range) { mutableStateOf<Series?>(null) }
    var blende by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    fun applySeries(neu: Series) {
        when (app.tryfolio.engine.ChartStart.changeOver(series, neu)) {
            app.tryfolio.engine.ChartStart.Wechsel.KEINER -> {}
            app.tryfolio.engine.ChartStart.Wechsel.SOFORT -> series = neu
            app.tryfolio.engine.ChartStart.Wechsel.SANFT -> { blende = 0f; ablose = series; series = neu }
        }
    }
    LaunchedEffect(ablose) {
        if (ablose != null) {
            androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(220)) { v, _ -> blende = v }
            ablose = null
        }
    }
    var scrub by remember { mutableStateOf<Candle?>(null) }
    var vol by remember(symbol) { mutableStateOf(Derivatives.defaultVol(type)) }
    var sheet by remember { mutableStateOf<Side?>(null) }
    val seitenQuellen = remember(symbol) { SeitenQuellen() }
    var profile by remember(symbol) { mutableStateOf<MarketApi.Profile?>(null) }
    var news by remember(symbol) { mutableStateOf<List<MarketApi.NewsItem>>(emptyList()) }
    var openNews by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    // News via EODHD (5.95) with your own key
    var eodhdArtikel by remember(symbol) { mutableStateOf<MarketApi.NewsItem?>(null) }
    var eodhdText by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    var showAll by remember(symbol) { mutableStateOf(false) }
    // Master data requested: before that stocks show no substitute description, otherwise the text changes after a second
    var stammdatenFertig by remember(symbol) { mutableStateOf(false) }
    var tool by remember(symbol) { mutableStateOf<StockTool?>(null) }
    var planSheet by rememberSheetOpen("InstrumentScreen:planSheet#1")
    var alertSheet by rememberSheetOpen("InstrumentScreen:alertSheet#1")
    var notizSheet by rememberSheetOpen("InstrumentScreen:notizSheet#1")
    var eventsSheet by rememberSheetOpen("InstrumentScreen:eventsSheet#1")
    // Portfolio tool „Was waere, wenn“ (what if) from the „Abhaengigkeiten und Risiken“ (dependencies and risks) card
    var szenarienBlatt by rememberSheetOpen("InstrumentScreen:szenarienBlatt#1")
    var financialsSheet by remember { mutableStateOf(false) }
    // [R26] Sentence on the outlier year from the Finanzen row, in the sheet instead of in the row
    var finHinweis by remember { mutableStateOf<String?>(null) }
    // Strategy lab (since 5.91)
    var labor by remember(symbol) { mutableStateOf(false) }
    // Intraday review (0.78), only for stocks and ETFs with a known primary venue
    var intraday by remember(symbol) { mutableStateOf(false) }
    val intradayMoeglich = remember(symbol, type) { type.directlyTradable && type != app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.Intraday.placeFor(symbol) != null }
    var absoluteChange by rememberSaveable { mutableStateOf(false) }
    // Chart indicators as in 5.9: all ten with reading help, each can be switched on individually, daily prices over ten years as
    // the basis (5.92)
    val indikatoren = setOfNotNull(
        "sma50".takeIf { settings.indSma50 }, "sma200".takeIf { settings.indSma200 }, "bb".takeIf { settings.indBollinger },
        "rsi".takeIf { settings.indRsi }, "macd".takeIf { settings.indMacd }, "stoch".takeIf { settings.indStoch },
        "atr".takeIf { settings.indAtr }, "obv".takeIf { settings.indObv }, "ichimoku".takeIf { settings.indIchimoku },
        "sar".takeIf { settings.indSar }, "kerzen".takeIf { settings.indKerzen }, "kreuz".takeIf { settings.indKreuz },
    )
    // Collapsed: only a tap on „Indikatoren“ shows names, lines and interpretation
    var indOffen by rememberSaveable { mutableStateOf(false) }
    val indikatorScope = rememberCoroutineScope()
    fun flipIndicator(k: String) {
        indikatorScope.launch {
            state.settings.update { toggleIndicatorSetting(it, k) }
        }
    }
    var tagesreihe by remember(symbol) { mutableStateOf<List<Candle>?>(null) }
    val indGezeigt = indOffen && indikatoren.isNotEmpty()
    // The overall direction is shown even without switched-on indicators; the daily series is loaded for it on expanding
    LaunchedEffect(symbol, indOffen) { if (indOffen && tagesreihe.isNullOrEmpty()) tagesreihe = state.dailyCloses(symbol) }
    // Track record per indicator over the whole price history (since the start of the listing), computed in the background and
    // cached per security; without a long series, the ten years of the display
    var bilanzen by remember(symbol) { mutableStateOf(TrefferSpeicher.readFrom(symbol)) }
    LaunchedEffect(symbol, indGezeigt) {
        if (!indGezeigt || bilanzen != null) return@LaunchedEffect
        val r = state.fullPriceHistory(symbol).takeIf { it.size > 250 } ?: tagesreihe?.takeIf { it.isNotEmpty() } ?: state.dailyCloses(symbol)
        if (r.isNotEmpty()) bilanzen = withContext(Dispatchers.Default) { TrefferSpeicher.calculateIt(symbol, r) }
    }
    val marketOpen = state.marketOpen(symbol, null)
    // Currencies trade on their own hours (Sunday evening to Friday evening), not on the exchange's hours
    val hoursBasis = if (type == app.tryfolio.data.AssetType.CURRENCY) (if (marketOpen) "" else app.tryfolio.i18n.Runde2Texte.t("fx.zu"))
        else hoursLabel(MarketHours.status(type, false), symbol)
    // [0.81] When the exchange is closed, the line says whether the moving price is pre-market or after-hours
    val hoursText = if (hoursBasis.isNotBlank() && type != app.tryfolio.data.AssetType.CURRENCY && kursQuote?.isExtendedHours == true)
        hoursBasis + PUNKT + app.tryfolio.i18n.Rest081Texte.t(if (kursQuote.marketState.equals("PRE", true)) "kurs.vor" else "kurs.nach") else hoursBasis
    // At night (US securities, Nasdaq night price available): followed by the „Overnight“ badge with the change versus the close
    val nachtMarke = kursQuote?.takeIf { it.overnightPrice > 0 && !it.marketState.equals("PRE", true) && !it.marketState.equals("POST", true) }
        ?.let { app.tryfolio.sessionMarker(it) }.orEmpty()
    val hoursMitNacht = if (nachtMarke.isNotBlank() && hoursText.isNotBlank()) hoursText + PUNKT + nachtMarke else hoursText
    // Live stream (Finnhub, only with a key): the open page counts as one of the visible securities; „Live“ while the price comes from the stream
    androidx.compose.runtime.DisposableEffect(symbol) { state.openStreamPage(symbol); onDispose { state.closeStreamPage(symbol) } }

    // [0.81] Price takes priority over the page's secondary fetches; no second one a few seconds after the last fetch. While it is in flight,
    // the line below the stored price says „wird aktualisiert“ (updating).
    LaunchedEffect(symbol) {
        state.market.track(listOf(symbol))
        try { withContext(app.tryfolio.market.AbrufVorrangMarke) { state.market.refreshOne(symbol, 5_000L) } } finally { kursLaedt = false }
    }
    // While the page is open its price stays fresh, even if the price loop hangs (otherwise buying would be greyed out after five minutes)
    LaunchedEffect(symbol) {
        while (true) {
            delay(45_000L)
            if (state.imVordergrund) runCatching { state.market.refreshOne(symbol, 30_000L) }
        }
    }
    // Chart: first the stored state (with a timestamp if older than the time limit), then the fetch. While
    // loading there is only a placeholder; „Kein Verlauf“ (no history) only after a fetch without data.
    var serieLaedt by remember(symbol) { mutableStateOf(true) }
    var serieStand by remember(symbol) { mutableStateOf<Long?>(null) }
    // Own price file imported: reload price and chart (ui/KursDateiImport.kt)
    var kursdateiStand by remember(symbol) { mutableStateOf(0) }
    val kursdateiEinlesen = rememberPriceFileReader(state, symbol) { kursdateiStand++ }
    LaunchedEffect(kursdateiStand) { if (kursdateiStand > 0) state.market.refreshOne(symbol) }
    // The network is back after an outage: price and chart of this page come in fresh without any action
    val netzNeu by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(netzNeu) { if (netzNeu > 0) runCatching { withContext(app.tryfolio.market.AbrufVorrangMarke) { state.market.refreshOne(symbol) } } }
    LaunchedEffect(symbol, range, eigenVon, eigenBis, veraltet, kursdateiStand, netzNeu, fremdReihe, intraStand) {
        scrub = null; serieLaedt = true; serieStand = null; series = Series(emptyList())
        if (fremdReihe) {
            series = runCatching { state.series(symbol, range) }.getOrNull() ?: Series(emptyList())
            serieLaedt = false
            return@LaunchedEffect
        }
        // Without a live price the range goes back to the last state instead of to today
        val fenster = if (veraltet && eigenVon <= 0) app.tryfolio.market.Kursarchiv.windowDays(range.yahooRange, kursZeit) else null
        val gespeichert = if (eigenVon > 0 || fenster != null) null else state.market.storedSeries(symbol, range)
        // A stored day chart is only shown if it belongs to the same venue and day as the expected response (ChartStart.zeigbar):
        // otherwise the placeholder stays until the response arrives (which replaces it; without a response the old state with date remains)
        val altVerborgen = range == Range.D1 && gespeichert != null &&
            !app.tryfolio.engine.ChartStart.isDisplayable(gespeichert.wert, gespeichert.frisch, state.market.expectedExchange(symbol, range), true, System.currentTimeMillis(), MarketHours.zone)
        val aktiv = this
        StandRegel.loadFrom(gespeichert, { System.currentTimeMillis() }, {
            // [0.81] Chart takes priority over the page's secondary fetches
            withContext(app.tryfolio.market.AbrufVorrangMarke) {
                (if (eigenVon > 0) state.periodFor(symbol, eigenVon, eigenBis) else if (fenster != null) state.periodFor(symbol, fenster.first, fenster.second)
                else state.series(symbol, range) { v -> if (aktiv.isActive && app.tryfolio.engine.ChartStart.showsPreview(series, true)) { series = v; serieStand = null; serieLaedt = true } }).takeIf { it.candles.isNotEmpty() }
            }
        }) { a ->
            if (altVerborgen && a.laedt) { series = Series(emptyList()); serieStand = null; serieLaedt = true }
            else { applySeries(a.wert ?: Series(emptyList())); serieStand = if (a.alt) a.abgerufen else null; serieLaedt = a.laedt }
        }
    }
    // Day and week charts run along: in the foreground refetch every 60 s (1T) or 5 min while the security
    // is trading; in between, the price at the top continues the last candle (LivePunkt)
    // [0.83] also in pre-market and after-hours (the series' trading window is running), not only with the exchange open
    val reiheLaeuft by rememberUpdatedState(
        marketOpen || System.currentTimeMillis() - (quote?.marketTime ?: 0L) < 20 * 60_000L || kursQuote?.isExtendedHours == true ||
            app.tryfolio.engine.ChartTag.isWindowRunning(series, System.currentTimeMillis()),
    )
    LaunchedEffect(symbol, range, eigenVon, fremdReihe) {
        if (eigenVon > 0 || !range.intraday || fremdReihe) return@LaunchedEffect
        while (true) {
            delay(if (range == Range.D1) 60_000L else 5 * 60_000L)
            if (!reiheLaeuft || !state.imVordergrund) continue
            runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
        }
    }
    // [0.86] The home venue was missing from the day chart because of a network error and was fetched later: only the line is swapped, axis and height stay
    val serieNeu by state.market.serieNeu.collectAsStateWithLifecycle()
    LaunchedEffect(serieNeu) {
        if (serieNeu.second != symbol || range != Range.D1 || eigenVon > 0 || fremdReihe) return@LaunchedEffect
        runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
    }
    LaunchedEffect(symbol) { vol = state.volatilityFor(symbol) }
    // Volatility in the metrics only from measured prices, a dash without enough prices; vol with a fallback value
    // remains for the derivative prices
    var schwankungGemessen by remember(symbol) { mutableStateOf<Double?>(null) }
    LaunchedEffect(symbol) { schwankungGemessen = runCatching { state.measuredVolatility(symbol) }.getOrNull() }
    // Metrics and news: the stored state is there immediately; if no new response arrives, it stays with a timestamp
    var profilStand by remember(symbol) { mutableStateOf<Long?>(null) }
    var newsStand by remember(symbol) { mutableStateOf<Long?>(null) }
    LaunchedEffect(symbol) {
        StandRegel.loadFrom(state.storedProfile(symbol), { System.currentTimeMillis() }, { state.profileFor(symbol) }) { a ->
            a.wert?.let { profile = it }; profilStand = if (a.alt && !a.laedt) a.abgerufen else null
        }
    }
    // [0.88 wave 3] Empty fields of European companies from the ESEF filings (only here, with the page open)
    LaunchedEffect(symbol, profile != null) {
        if (profile != null) runCatching { state.esefForPage(symbol) }.getOrNull()?.let { profile = it }
    }
    // Google only searches with a real name, not with the ticker
    val googleName = instrument?.name ?: quote?.name?.ifBlank { null }.orEmpty()
    LaunchedEffect(symbol, settings.sprache, googleName) {
        StandRegel.loadFrom(state.storedNews(symbol, googleName), { System.currentTimeMillis() }, { state.newsFor(symbol, googleName).takeIf { it.isNotEmpty() } }) { a ->
            a.wert?.let { news = it }; newsStand = if (a.alt && !a.laedt) a.abgerufen else null
        }
    }
    // Opened security page: the security's logo is searched for in the background (see LogoSuche)
    androidx.compose.runtime.remember(symbol) { Logos.markLogoOpened(symbol); true }
    LaunchedEffect(symbol) { state.companyInfoFor(symbol, name); stammdatenFertig = true }

    // [0.81] The current price is attached to the curve as a provisional end point (only with the exchange open, only in ranges with intraday candles)
    val candles = remember(series, quote, range, eigen, veraltet, marketOpen, fremdReihe) {
        if (range.intraday && !eigen && !veraltet && !fremdReihe) LivePunkt.flushSentence(series, quote, System.currentTimeMillis(), offen = marketOpen, mehrtaegig = range != Range.D1) else series.candles
    }
    val now = System.currentTimeMillis()
    val tagVorbei = System.currentTimeMillis() > series.dayEnd
    val domain = if (eigen || veraltet || fremdReihe) null else remember(range, series.dayStart, series.dayEnd, candles, tagVorbei) {
        dayAxis(range, series.dayStart, series.dayEnd, candles, if (tagVorbei) System.currentTimeMillis() else 0L, symbol)
    }
    val position = valuation.positions.firstOrNull { it.position.key == symbol }
    val reference = if (range == Range.D1 && !eigen && !veraltet && !fremdReihe) (if (kopfZeige == app.tryfolio.engine.ChartStart.KopfZeige.ALLES) kursQuote?.prevClose ?: 0.0 else 0.0) else (candles.firstOrNull()?.close ?: 0.0)
    val beschreibung = state.descriptionFor(symbol, profile)
    // The English profile text appears only once it is certain that Wikipedia delivers nothing
    val description = if (beschreibung.wikipedia || info != null || stammdatenFertig || type != app.tryfolio.data.AssetType.STOCK) beschreibung.text else ""
    val fromWiki = beschreibung.wikipedia
    val isin = state.isinFor(symbol)

    // Own buys, sells and dividends as markers, orders, alerts and KO thresholds as subtle lines (since
    // 5.91); the cost basis is shown with the position
    val markenAn by state.chartEigeneMarken.collectAsStateWithLifecycle()
    val tagVon = remember { { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(MarketHours.zone).toLocalDate().toEpochDay() } }
    val eigene = remember(account, symbol, fxKurse) { EigeneMarken.forItem(account, symbol, fxKurse, tagVon) }
    // Event markers in the small chart: the same global switch and the same collection as in the advanced chart (off by default);
    // without the switch nothing is loaded and nothing is computed
    val ereignisseAn = settings.chartEreignisse
    val ereignisListe = rememberChartEvents(state, symbol, quotes[symbol]?.nativeCurrency, ereignisseAn)
    val ereignisIndex = remember(ereignisListe, candles, ereignisseAn) {
        if (!ereignisseAn || candles.size < 2) null else app.tryfolio.engine.ChartEreignisse.groupByIndex(ereignisListe, LongArray(candles.size) { tagVon(candles[it].t) })
    }
    var ereignisBlatt by remember { mutableStateOf<EreignisAuswahl?>(null) }
    ereignisBlatt?.let { EventSheet(it) { ereignisBlatt = null } }

    // Metrics (5.91): six core values on the page, all of them in the sheet. Beta appears only under „Rendite und Risiko“ (return and risk).
    val aktie = type == app.tryfolio.data.AssetType.STOCK
    // ETFs without a yield in the profile: the yield follows from the distributions of the last twelve months (as in the Dividende block)
    val etfAusschuettungen by androidx.compose.runtime.produceState<List<MarketApi.DividendEvent>?>(null, symbol, type) {
        value = if (type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.STOCK) state.dividendPastPayments(symbol) else null
    }
    val kennzahlen = run {
        val (geld, brief) = state.bidAsk(symbol)
        val q = quote
        val p = profile
        val currency = p?.financialCurrency?.ifBlank { q?.nativeCurrency.orEmpty() }.orEmpty()
        // Enterprise value and EPS in the page's currency like price and market capitalisation
        val zielWaehrung = if (kf.inHeimat) heimatWaehrung.orEmpty() else Fmt.anzeigeWaehrung
        fun toPageCurrency(wert: Double): Pair<Double, String> {
            if (currency.isBlank() || currency == zielWaehrung) return wert to currency.ifBlank { zielWaehrung }
            val von = ExchangeRates.rate(currency, fxKurse) ?: return wert to currency
            val nach = ExchangeRates.rate(zielWaehrung, fxKurse) ?: return wert to currency
            return wert / von * nach to zielWaehrung
        }
        val ev = p?.takeIf { it.enterpriseValue > 0 }?.let { toPageCurrency(it.enterpriseValue) }
            ?.let { (v, w) -> Fmt.textWithSymbol(Fmt.compact(v), Derivatives.currencySymbol(w)) }
        val kgv = pagePeRatio(p, q)?.let { "${Fmt.num(it)}×" }
        val gewinn = p?.takeIf { it.eps != 0.0 }?.let { toPageCurrency(it.eps) }?.let { (v, w) -> Fmt.price(v, Derivatives.currencySymbol(w)) }
        val dividende = p?.let {
            // Yield from dividend per share and price (as in the Dividende sheet), as long as both are in the same currency;
            // the source's yield (different reference price) only otherwise
            val ausRate = it.dividendRate.takeIf { r -> r > 0 }?.let { r ->
                val kursNativ = q?.nativePrice?.takeIf { k -> k > 0 }
                if (kursNativ != null && (it.financialCurrency.isBlank() || it.financialCurrency == q.nativeCurrency)) r / kursNativ * 100.0 else null
            }
            // [0.90] Stocks: the same yield as in the Finanzen sheet, sum of the ex-days of the last twelve months divided by the price (not the source's forward rate)
            val ausEx = if (aktie) etfAusschuettungen?.takeIf { ev -> ev.isNotEmpty() }?.let { ev ->
                app.tryfolio.engine.Analysis.dividends(ev).trailing.takeIf { t -> t > 0 }?.let { t -> q?.price?.takeIf { k -> k > 0 }?.let { k -> t / k * 100.0 } }
            } else null
            if (ausEx != null) Fmt.pct(ausEx)
            else if (ausRate != null) Fmt.pct(ausRate)
            else if (it.dividendYield > 0) Fmt.pct(it.dividendYield)
            else etfAusschuettungen?.let { ev ->
                app.tryfolio.engine.DividendenUeberblick.valuesOf(
                    ev, 0.0, 0.0, 0L, 0L, quote?.price ?: 0.0, jeAktieProfilEuro = it.dividendRate * amountInEuro(quote), land = app.tryfolio.engine.Alarmarten.countryOf(symbol),
                )?.rendite?.takeIf { r -> r > 0 }?.let { r -> Fmt.pct(r) }
            } ?: "–"
        }
        val schwankung = if (q != null) schwankungGemessen?.let { Fmt.pct(it * 100) } ?: "–" else null
        // Without a live price (archive state) the quote's fields do not belong to the chart's 52 weeks: a dash instead of a wrong range (round 8b, 994)
        val hoch = q?.takeIf { !veraltet && it.weekHigh52 > 0 }?.let { kf.priceFor(it.weekHigh52) }
        val tief = q?.takeIf { !veraltet && it.weekLow52 > 0 }?.let { kf.priceFor(it.weekLow52) }
        val boersenwert = q?.takeIf { it.marketCap > 0 }?.let { kf.compacted(it.marketCap) }
        // For crypto, volume is a trading volume in the pair's quote currency (not a unit count): the currency is shown with it
        // The volume of a cryptocurrency is in the display currency like all other amounts on the page; without a rate, in the quote currency
        val umsatz = q?.takeIf { it.volume > 0 }?.let {
            if (type == app.tryfolio.data.AssetType.CRYPTO && it.nativeCurrency.isNotBlank()) {
                val von = ExchangeRates.rate(it.nativeCurrency, fxKurse)
                val nach = ExchangeRates.rate(zielWaehrung, fxKurse)
                if (von != null && nach != null) Fmt.textWithSymbol(Fmt.compact(it.volume / von * nach), Derivatives.currencySymbol(zielWaehrung))
                else Fmt.compact(it.volume) + " " + it.nativeCurrency
            } else Fmt.compact(it.volume)
        }
        val vortag = q?.takeIf { it.prevClose > 0 }?.let { kf.priceFor(it.prevClose) }
        val ter = if (type == app.tryfolio.data.AssetType.ETF) app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }?.ter else null
        // Forward P/E and ISIN are up front with the core values (0.77)
        // [0.81] If Yahoo gives no forward P/E, the app computes an estimate from its analyst and earnings figures; the value
        // carries the suffix "geschaetzt" (estimated), the calculation is shown when the row is tapped
        val kgvSchaetzung = if (aktie) KgvSchaetzungAnzeige.forItem(p, q) else null
        val kgvErwartet = p?.let { if (it.forwardPe > 0) "${Fmt.num(it.forwardPe)}×" else if (it.forwardPe < 0) S.kgvVerlust else kgvSchaetzung?.let { e -> KgvSchaetzungAnzeige.valueFor(e) } }
        if (kgvSchaetzung != null && kgvErwartet != null && p?.forwardPe == 0.0) {
            KennzahlHinweise.setTo(S.forwardPe, kgvErwartet, KgvSchaetzungAnzeige.calculationSteps(kgvSchaetzung, q?.nativeCurrency.orEmpty()))
            KennzahlHinweise.setRowSubtitle(S.forwardPe, kgvErwartet, app.tryfolio.i18n.Bewertung086Texte.t("kz.forwardPe.hint"))
        }
        // Fields that Yahoo left empty and that are computed from the SEC filings: origin as its own row
        val herkunftSec = p?.takeIf { it.secFelder.isNotEmpty() }?.let { app.tryfolio.i18n.RueckfallTexte.t("herkunft") to app.tryfolio.i18n.RueckfallTexte.t("herkunft.wert") }
        // ESEF row likewise as its own row (otherwise the explanation would be left without a row)
        val herkunft = herkunftSec ?: p?.takeIf { it.esefFelder.isNotEmpty() }?.let { app.tryfolio.i18n.RueckfallTexte.t("herkunft") to app.tryfolio.i18n.Welle3Texte.t("esef.herkunft.wert") }
        if (herkunftSec != null) KennzahlHinweise.setTo(herkunftSec.first, herkunftSec.second, app.tryfolio.i18n.RueckfallTexte.t("herkunft.erklaerung"))
        // [0.88 wave 3] Supplemented from the ESEF filings of European companies (filings.xbrl.org)
        else if (p != null && p.esefFelder.isNotEmpty()) KennzahlHinweise.setTo(app.tryfolio.i18n.RueckfallTexte.t("herkunft"), app.tryfolio.i18n.Welle3Texte.t("esef.herkunft.wert"), app.tryfolio.i18n.Welle3Texte.t("esef.erklaerung"))
        // ETF and crypto get explanations that suit them (TER, distribution, circulating supply, venue)
        if (type == app.tryfolio.data.AssetType.ETF) {
            ter?.let { KennzahlHinweise.replaceInfoRow(S.bwTer, Fmt.pct(it, 2), app.tryfolio.i18n.Runde18Texte.t("ter")) }
            dividende?.let { KennzahlHinweise.replaceInfoRow(S.dividendYield, it, app.tryfolio.i18n.Runde18Texte.t("etfDividende")) }
        }
        if (type == app.tryfolio.data.AssetType.CRYPTO) {
            boersenwert?.let { KennzahlHinweise.replaceInfoRow(S.marketCap, it, app.tryfolio.i18n.Runde18Texte.t("kryptoWert")) }
            umsatz?.let { KennzahlHinweise.replaceInfoRow(S.volume, it, app.tryfolio.i18n.Runde18Texte.t("kryptoUmsatz")) }
            q?.exchange?.takeIf { it.isNotBlank() }?.let { KennzahlHinweise.replaceInfoRow(S.exchange, it, app.tryfolio.i18n.Runde18Texte.t("kryptoPlatz")) }
        }
        val isinZeile = if (isin.isNotBlank()) listOf(S.isin to isin) else emptyList()
        // Core values by type: stocks always laid out the same (missing ones as a dash), otherwise only the existing ones
        val kern = when (type) {
            app.tryfolio.data.AssetType.STOCK -> listOf(
                S.peRatio to (kgv ?: "–"), S.forwardPe to (kgvErwartet ?: "–"), S.dividendYield to (dividende ?: "–"),
                S.marketCap to (boersenwert ?: "–"), S.high52 to (hoch ?: "–"), S.low52 to (tief ?: "–"),
                S.volatility1y to (schwankung ?: "–"),
            ) + isinZeile
            app.tryfolio.data.AssetType.ETF -> listOfNotNull(
                ter?.let { S.bwTer to Fmt.pct(it, 2) }, dividende?.let { S.dividendYield to it }, boersenwert?.let { S.marketCap to it },
                hoch?.let { S.high52 to it }, tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it }, umsatz?.let { S.volume to it },
            ).take(if (isinZeile.isEmpty()) 6 else 5) + isinZeile
            app.tryfolio.data.AssetType.CRYPTO -> listOfNotNull(
                boersenwert?.let { S.marketCap to it }, umsatz?.let { S.volume to it }, hoch?.let { S.high52 to it },
                tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it }, vortag?.let { S.prevClose to it },
            )
            else -> listOfNotNull(
                vortag?.let { S.prevClose to it }, q?.takeIf { it.dayHigh > 0 }?.let { S.dayHigh to kf.priceFor(it.dayHigh) },
                q?.takeIf { it.dayLow > 0 }?.let { S.dayLow to kf.priceFor(it.dayLow) }, hoch?.let { S.high52 to it },
                tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it },
            )
        }
        // All metrics: for stocks the company's first, missing ones as a dash. P/E, forward P/E and EPS
        // are in the „Bewertung“ (valuation) group, the dividend yield under „Dividende“.
        val vorn = if (aktie) {
            // [0.90] Banks and insurers: enterprise value (Deutsche Bank minus 39 billion EUR) and debt are balance sheet totals for them, the row is dropped
            listOfNotNull(
                S.marketCap to (boersenwert ?: "–"),
                if (p != null && app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) null else S.enterpriseValue to (ev ?: "–"),
                S.volume to (umsatz ?: "–"),
            )
        } else emptyList()
        val einsortiert = if (aktie) {
            listOf(S.peRatio to (kgv ?: "–"), S.forwardPe to (kgvErwartet ?: "–"), S.eps to (gewinn ?: "–")) to
                listOf(S.dividendYield to (dividende ?: "–"))
        } else null
        val alle = vorn + listOf(
            ter?.let { S.bwTer to Fmt.pct(it, 2) },
            // For a pair, bid and ask are euros per unit of foreign currency; the exchange rate is their reciprocal, swap bid and ask
            if (price > 0) S.bid to (if (kf.paar && brief > 0) Fmt.pairRateText(1.0 / brief) else kf.priceFor(geld)) else null,
            if (price > 0) S.ask to (if (kf.paar && geld > 0) Fmt.pairRateText(1.0 / geld) else kf.priceFor(brief)) else null,
            if (price > 0) S.spread to Fmt.pct(spreadPct(geld, brief)) else null,
            q?.takeIf { it.open > 0 }?.let { S.openPrice to kf.priceFor(it.open) },
            q?.takeIf { it.dayHigh > 0 }?.let { S.dayHigh to kf.priceFor(it.dayHigh) },
            q?.takeIf { it.dayLow > 0 }?.let { S.dayLow to kf.priceFor(it.dayLow) },
            vortag?.let { S.prevClose to it },
            hoch?.let { S.high52 to it },
            (tief ?: if (aktie) "–" else null)?.let { S.low52 to it },
            boersenwert?.takeIf { !aktie }?.let { S.marketCap to it },
            ev?.takeIf { !aktie }?.let { S.enterpriseValue to it },
            kgv?.takeIf { !aktie }?.let { S.peRatio to it },
            kgvErwartet?.takeIf { !aktie }?.let { S.forwardPe to it },
            gewinn?.takeIf { !aktie }?.let { S.eps to it },
            dividende?.takeIf { !aktie && type != app.tryfolio.data.AssetType.CRYPTO }?.let { S.dividendYield to it },
            umsatz?.takeIf { !aktie }?.let { S.volume to it },
            q?.takeIf { it.nativeCurrency != "EUR" && !kf.paar }?.let { S.priceIn(it.nativeCurrency) to fremd.priceFor(it.nativePrice, it.nativeCurrency) },
            schwankung?.let { S.volatility1y to it },
            if (isin.isNotBlank()) S.isin to isin else null,
            S.kind to typeLabel(type),
            p?.takeIf { it.sector.isNotBlank() }?.let { S.sector to S.sectorName(it.sector) }
                ?: instrument?.takeIf { it.sector.isNotBlank() && !aktie }?.let { S.sector to S.sectorName(it.sector) },
            p?.takeIf { it.industry.isNotBlank() }?.let { S.industry to S.sectorName(it.industry) }
                ?: instrument?.takeIf { it.sector.isNotBlank() && aktie && p?.industry.isNullOrBlank() }?.let { S.industry to S.sectorName(it.sector) },
            p?.takeIf { it.country.isNotBlank() }?.let { S.country to S.countryName(it.country) },
            p?.takeIf { it.employees > 0 }?.let { S.employees to Fmt.num(it.employees.toDouble(), 0) },
            q?.takeIf { it.exchange.isNotBlank() }?.let { S.exchange to (if (it.exchange == app.tryfolio.market.EigeneKurse.NAME) app.tryfolio.i18n.KursDateiTexte.t("quelle") else app.tryfolio.engine.Handelsplatz.displayOf(it.exchange)) },
            herkunft,
        ).filterNotNull()
        Triple(kern, alle, einsortiert)
    }
    // A tap explains the metric; the price in foreign currency switches the currency directly, the ISIN can be copied from
    // the explanation window
    val kennzahlTipp: (String) -> Unit = { label -> quote?.let { if (label == S.priceIn(it.nativeCurrency)) fremd.advance(it.nativeCurrency) } }
    val kennzahlAktion: (String) -> Pair<String, () -> Unit>? = { label ->
        if (label == S.isin && isin.isNotBlank()) S.isinKopieren to {
            clipboard.setText(AnnotatedString(isin))
            state.showToast(S.isinCopied)
        } else null
    }
    var alleKennzahlen by remember { mutableStateOf(false) }
    // Amounts from the reporting currency in the currency the page is currently showing prices in (5.92)
    val seite = SeitenWaehrung(if (kf.inHeimat) heimatWaehrung.orEmpty() else Fmt.anzeigeWaehrung, fxKurse)

    // Background (5.91): register, authority and market data in a collapsed section. The cards load only
    // when expanded; the header names the topics that are relevant for this security.
    val usWert = isUsStock(symbol, quote?.nativeCurrency)
    val euInsider = aktie && (app.tryfolio.market.InsiderWelt.placeOffset(symbol, isin) != null ||
        app.tryfolio.market.InsiderWelt.browserOnlyLink(symbol, isin) != null ||
        (!usWert && isin.length == 12 && !isin.startsWith("DE")))
    // If it is known in advance that there is no insider source for this security (exchange or country of domicile without filings), the row is missing from the block from the start
    val insiderQuelle = usWert || isin.startsWith("DE") || symbol.endsWith(".DE") || app.tryfolio.market.InsiderWelt.placeOffset(symbol, isin)?.first in app.tryfolio.market.InsiderBehoerde.JE_AKTIE ||
        app.tryfolio.market.EuInsider.countryForIsin(isin) != null ||
        app.tryfolio.market.InsiderBehoerde.domicileCountry(symbol, isin, app.tryfolio.market.Catalog.countryOfSymbol(symbol), app.tryfolio.market.Gleif.countryOf(isin)) in app.tryfolio.market.InsiderBehoerde.EIGENE_KARTEN
    // Options and short sales have been under „Chancen und Risiken“ (opportunities and risks) since 5.92
    val etf = type == app.tryfolio.data.AssetType.ETF
    // State of the background cards for this security, kept while scrolling (0.68)
    val merker = remember(symbol) { SeitenMerker() }
    merker.bereich = androidx.compose.runtime.rememberCoroutineScope()
    // [0.73] Securities of further price sources (e.g. Moscow Exchange, ticker "MOEX:GAZP") have price, chart, dividends and splits
    // from the exchange; whatever needs Yahoo or US authorities (metrics, analysts, scales, background, leverage) is silently dropped
    val extern = remember(symbol) { app.tryfolio.market.KursQuellen.isExternalSymbol(symbol) }
    // Signals (0.77): a row between „Indikatoren“ and „Erweiterter Chart“ (advanced chart), closed by default
    // [0.90] Scales and insider row only compute with the network state of the insider filings (at most INSIDER_FRIST_MS), until then their placeholder is shown
    val insiderBereit = rememberInsiderReady(state, symbol, isin, usWert, euInsider, aktie && !extern)
    val signale = rememberSignals(state, symbol, isin, profile, usWert, aktie && !extern, insiderBereit)
    var sigOffen by rememberSaveable { mutableStateOf(false) }
    // When the markers are expanded, the page fetches the security's insider filings (like the Insider topic in the background)
    val markerLaedt = reloadMarkers(state, symbol, isin, usWert, euInsider, sigOffen, aktie && !extern)
    // Commodities with their own price (0.78): signals from the price, pros and cons, futures curve and options trading via the ETF
    val rohstoff = remember(symbol) { app.tryfolio.engine.Rohstoffe.keyOf(symbol)?.takeIf { app.tryfolio.engine.RohstoffWaage.groupFor(it) != null } }
    // Review and comparison expands below the chart
    var vglOffen by rememberSaveable { mutableStateOf(false) }
    // Warning signs and takeovers from the 8-Ks (0.77): in the topic only once the fetch has brought data
    val achtkWarn by merker.zustand<Boolean>("achtk/warn") { (app.tryfolio.market.AchtKAbruf.remembered(symbol)?.anzahl ?: 0) > 0 }
    val achtkDeal by merker.zustand<Boolean>("achtk/deal") { app.tryfolio.market.AchtKAbruf.remembered(symbol)?.let { it.vorgaenge.isNotEmpty() || it.ereignisse.isNotEmpty() } == true }
    val themen = if (extern) emptyList() else buildList {
        if (aktie || etf || type == app.tryfolio.data.AssetType.CRYPTO) add(HintergrundThema.TRENDS)
        // Cryptocurrencies (0.78): perpetual contracts and, for assets with their own chain, the capital locked there
        if (type == app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.KryptoHintergrund.basisOf(symbol) != null) add(HintergrundThema.FINANZIERUNG)
        if (type == app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.KryptoHintergrund.chainOf(app.tryfolio.engine.KryptoHintergrund.basisOf(symbol)) != null) add(HintergrundThema.KETTE)
        if (aktie || etf) add(HintergrundThema.HANDELNDE)
        if (aktie) add(HintergrundThema.FUEHRUNG)
        if (aktie) add(HintergrundThema.HALTER)
        if (aktie) add(HintergrundThema.STRUKTUR)
        if (aktie && app.tryfolio.market.Fda.affectedOnes(profile?.industry.orEmpty(), profile?.sector.orEmpty())) add(HintergrundThema.FDA)
        if (aktie && usWert) add(HintergrundThema.BEHOERDEN)
        if (aktie) add(HintergrundThema.LOBBY)
        if (aktie && app.tryfolio.market.Fda.affectedOnes(profile?.industry.orEmpty(), profile?.sector.orEmpty())) add(HintergrundThema.STUDIEN)
        if (aktie && app.tryfolio.market.Fahrzeugrueckrufe.affectedOnes(profile?.industry.orEmpty())) add(HintergrundThema.FAHRZEUGE)
        if (aktie && app.tryfolio.market.Produktrueckrufe.affectedOnes(profile?.industry.orEmpty())) add(HintergrundThema.PRODUKTE)
        if (aktie && usWert && app.tryfolio.market.Verbraucherbeschwerden.affectedOnes(profile?.industry.orEmpty())) add(HintergrundThema.BESCHWERDEN)
        if (aktie && usWert && achtkWarn) add(HintergrundThema.ACHTK_WARN)
        if (aktie && usWert && achtkDeal) add(HintergrundThema.ACHTK_DEAL)
    }
    var hintergrundOffen by rememberSaveable(symbol) { mutableStateOf(false) }
    // Company: locations, history, order backlog, auditor, litigation, layoffs, patents, emissions
    val unternehmen = rememberCompanyTopics(state, symbol, name, profile?.longName, aktie, usWert, extern, merker)
    val unternehmenMoeglich = rememberCompanyTopics(state, symbol, name, profile?.longName, aktie, usWert, extern, merker, pruefeLeer = false)
    var unternehmenOffen by rememberSaveable(symbol) { mutableStateOf(false) }
    // Cryptocurrencies: the background subtitle states funding rate and locked capital instead of counting topics
    val kryptoKern by androidx.compose.runtime.produceState<String?>(null, symbol, app.tryfolio.i18n.I18n.lang) {
        value = if (type == app.tryfolio.data.AssetType.CRYPTO && (HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen)) cryptoBackgroundSummary(state, symbol) else null
    }
    var alleNews by remember(symbol) { mutableStateOf(false) }
    // Sheet of a voting rights filing from Investegate (5.95)
    var igMeldung by remember(symbol) { mutableStateOf<app.tryfolio.market.Investegate.Meldung?>(null) }

    // Swiping down closes the page once the list is at the top (also on the header)
    val liste = rememberLazyListState()
    // Desktop from 1200 dp content width: two columns, the right one with its own scroll state (ui/BreitSpalten.kt)
    val zweiSpalten = isTwoColumnActive()
    val listeR = rememberLazyListState()
    val rechteSchluessel = remember { HashSet<Any>() }
    val spalteFuer: (Any) -> androidx.compose.foundation.lazy.LazyListState = { k -> if (zweiSpalten && k in rechteSchluessel) listeR else liste }
    // First entry with content below the chart: its section title moves closer to the button row. Once the chart
    // has scrolled out of view, the last one found is remembered so nothing jumps while scrolling.
    var nachChart by remember(symbol) { mutableStateOf<Any?>(null) }
    LaunchedEffect(liste, symbol) {
        androidx.compose.runtime.snapshotFlow {
            val sichtbar = liste.layoutInfo.visibleItemsInfo
            val chart = sichtbar.firstOrNull { it.key == "chart" }
            if (chart == null) null else sichtbar.firstOrNull { it.index > chart.index && it.size > 0 }?.key
        }.collect { if (it != null) nachChart = it }
    }
    // Tap on the trends row of the signals: expand background and trends and scroll there
    val trendsZeigen: () -> Unit = {
        hintergrundOffen = true
        merker.zustand<Boolean>("kern/trends") { false }.value = true
        indikatorScope.launch {
            val trendKeys = setOf("trends-kopf", "trends-kern", "trends-titel")
            val z = spalteFuer("hintergrund")
            var schritte = 0
            while (schritte++ < 80 && z.layoutInfo.visibleItemsInfo.none { it.key == "hintergrund" } && z.canScrollForward) {
                z.scrollBy(z.layoutInfo.viewportSize.height * 0.7f)
            }
            z.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "hintergrund" }?.let { z.animateScrollToItem(it.index) }
            // The trends only load once the section is in view
            repeat(40) {
                z.layoutInfo.visibleItemsInfo.firstOrNull { it.key in trendKeys }?.let { z.animateScrollToItem(it.index); return@launch }
                kotlinx.coroutines.delay(100)
            }
        }
    }
    // Tap on a row in the „Einschätzungen im Überblick“ (assessments at a glance) block: scroll to the page's entry, the models expand
    val zuAbschnitt: (String) -> Unit = { schluessel ->
        if (schluessel == "bewertung-modelle") merker.zustand<Boolean>("kern/modelle") { false }.value = true
        indikatorScope.launch {
            val z = spalteFuer(schluessel)
            var schritte = 0
            while (schritte++ < 80 && z.layoutInfo.visibleItemsInfo.none { it.key == schluessel } && z.canScrollForward) {
                z.scrollBy(z.layoutInfo.viewportSize.height * 0.7f)
            }
            z.layoutInfo.visibleItemsInfo.firstOrNull { it.key == schluessel }?.let { z.animateScrollToItem(it.index) }
        }
    }
    val abhZustand = remember(symbol) { AbhaengigkeitenZustand() }
    // The page's news list is filtered once per state of the news, not on every build of the list
    val newsListe = remember(news) { news.distinctBy { it.id } }
    val newsGemerkt = rememberSavedNews(state)
    // Export stock (short overview as image or PDF, report as PDF), ui/ExportAktie.kt
    // [0.90] The export waits for the page's scales and insider state (at most INSIDER_FRIST_MS from opening the page, scales and insiders share the same deadline), then it is complete even shortly after opening
    val waageBereitExport = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }
    val exportWartet = aktie && !extern
    val aktienExport = rememberStockExport(state, symbol, name, bereit = {
        if (exportWartet) kotlinx.coroutines.withTimeoutOrNull(INSIDER_FRIST_MS + 3_000L) { androidx.compose.runtime.snapshotFlow { waageBereitExport.value }.first { it } }
    }) {
        ExportEingang(quote, profile, news, merker.zustand<app.tryfolio.engine.BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }.value, type)
    }
    val dismiss = rememberSwipeDownDismiss(onBack)
    // At the top of the page, pulling down refreshes (price, profile, chart); the page closes only via the arrow in the header
    var neuLaedt by remember(symbol) { mutableStateOf(false) }
    val neuLaden: () -> Unit = {
        if (!neuLaedt) {
            neuLaedt = true
            indikatorScope.launch {
                try {
                    runCatching { state.market.refreshOne(symbol, 0L) }
                    runCatching { state.reloadProfile(symbol) }.getOrNull()?.let { profile = it; profilStand = null }
                    if (eigenVon <= 0 && !veraltet) runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
                } finally { neuLaedt = false }
            }
        }
    }
    Scaffold(
        // As in 0.80, on the whole sheet, not only on the header: the list sits underneath with its swipe
        modifier = Modifier.sheetDismiss(dismiss) { !liste.canScrollBackward },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { NameText(name, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) } },
                actions = {
                    // Note and price alert (5.92) as icons to the left of the plus; filled when there is a note or
                    // active alerts
                    if ((aktie || type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.CRYPTO) && !extern) Box {
                        HeaderIcon(Icons.Outlined.FileDownload, app.tryfolio.i18n.ExportTexte.t("symbol")) { aktienExport.menue.value = true }
                        StockExportMenu(aktienExport)
                    }
                    val notizDa = account.notizen[symbol].orEmpty().isNotBlank()
                    HeaderIcon(if (notizDa) Icons.Filled.EditNote else Icons.Outlined.EditNoteLeer, if (notizDa) S.notiz else S.notizHinzufuegen) { notizSheet = true }
                    val alarme = account.alerts.count { it.symbol == symbol && it.ausgeloestAm == 0L }
                    HeaderIcon(
                        if (alarme > 0) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
                        if (alarme > 0) S.bwPriceAlertCount(alarme) else S.bwPreisalarm,
                    ) { alertSheet = true }
                    val watched = symbol in account.watchlist
                    Box(
                        Modifier
                            .padding(end = 5.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { state.tapWatch(symbol) }
                            .semantics { contentDescription = if (account.weitereListen.isNotEmpty()) S.wllWaehlen else if (watched) S.removeFromWatchlist else S.addToWatchlist },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (watched) CheckMark(size = 15.dp)
                            else PlusGlyph(size = 15.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 2.dp)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
      // [0.84] The action bar sits over the list without its own surface; the list keeps space free at the bottom (request 29.11.)
      val mitLeiste = position != null || type.directlyTradable || type.devisenHandel
      Box(Modifier.padding(padding).fillMaxSize()) {
       CompositionLocalProvider(LocalSeitenQuellen provides seitenQuellen) {
        val spaltenAbstand = androidx.compose.foundation.layout.PaddingValues(bottom = if (mitLeiste) 80.dp else 0.dp)
        val inhalt: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {

            item(key = "kopf", contentType = "kopf") {
                // The value at the crosshair is only read here: while dragging only this header is rebuilt.
                val selected = scrub
                val shownPrice = selected?.close ?: anzeigePreis
                val diff = if (reference > 0) shownPrice - reference else 0.0
                val diffPct = if (reference > 0) diff / reference * 100.0 else 0.0
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        InstrumentLogo(symbol, name, size = 48, info = info)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(typeLabel(type), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            NameText(name, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (anzeigePreis > 0) kf.priceFor(shownPrice) else "–", style = MaterialTheme.typography.displayMedium,
                            modifier = Modifier.currencySwitch(kursTippen))
                        Spacer(Modifier.width(12.dp))
                        // Without a reference price (never opened, no network) a dash is shown instead of a false zero
                        if (reference > 0) ChangeValue(
                            change = diff,
                            text = if (absoluteChange) kf.changeOf(abs(diff)) else Fmt.pct(abs(diffPct)),
                            colored = false,
                            style = MaterialTheme.typography.titleSmall,
                            triangleWidth = 10.dp,
                            modifier = Modifier
                                .textClick(8.dp) { absoluteChange = !absoluteChange }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) else Text("–", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    }
                    // At the crosshair also the own trades of that day
                    val amTag = if (selected != null && markenAn) EigeneMarken.snappedToDay(eigene.marken, selected.t, tagVon) else emptyList()
                    // [0.88] Status line single-line: if "öffnet ... · vorbörslicher Kurs" does not fit on one line, the suffix is dropped
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val zeilenMesser = androidx.compose.ui.text.rememberTextMeasurer()
                    val zeilenStil = MaterialTheme.typography.bodySmall
                    val hoursEinzeilig = if (hoursMitNacht == hoursBasis) hoursMitNacht else {
                        val breite = constraints.maxWidth
                        if (zeilenMesser.measure(hoursMitNacht, zeilenStil, softWrap = false).size.width <= breite) hoursMitNacht else if (zeilenMesser.measure(hoursText, zeilenStil, softWrap = false).size.width <= breite) hoursText else hoursBasis
                    }
                    Text(
                        // No note about pre-market or after-hours trading, trading goes on all day
                        selected?.let { s ->
                            (listOf(Fmt.dateTime(s.t)) + amTag.map { S.kcMarker(it.art.name, Fmt.qty(it.stueck), kf.moneyText(it.betrag), if (kf.paar && it.kurs > 0) Fmt.pairRateText(1.0 / it.kurs) else kf.priceFor(it.kurs)) }).joinToString("  ")
                        } ?: if (eigen) dateRangeText(eigenVon, eigenBis) else if (altKurs != null && kopfZeige != app.tryfolio.engine.ChartStart.KopfZeige.NICHTS) dataStateText(altKurs.abgerufen) else hoursEinzeilig,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Tapping the as-of time of a remembered price leads to the data sources
                        modifier = (if (altKurs != null && selected == null && !eigen) Modifier.textClick(0.dp) { onOpenRoute(app.tryfolio.ui.DATENQUELLEN) } else Modifier).padding(top = 2.dp),
                    )
                    }
                    // [0.88] Why is the stock moving: on an unusual daily move, a line with the likely cause
                    if (aktie && !extern && selected == null && quote != null) MoveReasonRow(state, symbol, quote.nativeCurrency, newsListe)
                    // Neither a fresh nor a remembered price: the reason is shown, not just a dash
                    // With Yahoo switched off the cause is shown below (with a jump to the data sources), not "Gerade kein Kurs erreichbar" (no price reachable right now)
                    if (anzeigePreis <= 0 && !kursLaedt && (state.market.isOffline() || app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.YAHOO))) Text(
                        app.tryfolio.i18n.Runde10cTexte.t(if (state.market.isOffline()) "of.keineVerbindung" else "of.keinKurs"),
                        style = MaterialTheme.typography.bodySmall, color = signal.warn, modifier = Modifier.padding(top = 2.dp),
                    )
                    // [0.78] No live price: stated clearly, with the date of the last state
                    if (veraltet) {
                        Text(S.kursOhneLauf, style = MaterialTheme.typography.titleSmall, color = signal.warn, modifier = Modifier.padding(top = 8.dp))
                        Text(S.priceLastAsOf(Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (nurSchluss && !veraltet) {
                        Text(app.tryfolio.i18n.KursRueckfallTexte.t("schluss", Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                        if (!eigeneDatei) LaunchedEffect(kursAnbieter) {
                            val seite = when (kursAnbieter) {
                                app.tryfolio.market.TiingoKurse.NAME -> app.tryfolio.market.TiingoKurse.SEITE
                                app.tryfolio.market.TwelveDataKurse.NAME -> app.tryfolio.market.TwelveDataKurse.SEITE
                                else -> app.tryfolio.market.MassiveKurse.SEITE
                            }
                            seitenQuellen.reportIt(QuelleLink(kursAnbieter ?: app.tryfolio.market.MassiveKurse.NAME, seite))
                        }
                    }
                    // A switched-off source that affects this page (Kraken for crypto, ECB for currencies, Yahoo for a remembered price)
                    val ausQuellen = app.tryfolio.engine.Runde11.affectedSources(type.name, quote == null) { app.tryfolio.engine.Quellenwahl.allowed(it) }
                    if (ausQuellen.isNotEmpty()) DisabledSourcesNote(ausQuellen, onOpenRoute, Modifier.padding(top = 2.dp))
                    // Price from Finnhub (live, fallback behind Yahoo) or ECB exchange rate: origin in the source appendix
                    if (kursQuote?.exchange == app.tryfolio.market.FinnhubKurse.NAME) LaunchedEffect(Unit) {
                        seitenQuellen.reportIt(QuelleLink(app.tryfolio.market.FinnhubKurse.NAME, app.tryfolio.market.FinnhubKurse.SEITE))
                    }
                    // Price from the sources without a key (Kraken, Binance, Frankfurter): origin in the source appendix
                    val freiName = kursQuote?.exchange?.takeIf { it == app.tryfolio.market.FrankfurterKurse.NAME || app.tryfolio.market.KryptoFreiKurse.providerFor(it) != null }
                    if (freiName != null) LaunchedEffect(freiName) {
                        val anbieter = app.tryfolio.market.KryptoFreiKurse.providerFor(freiName)
                        seitenQuellen.reportIt(QuelleLink(
                            app.tryfolio.i18n.KursRueckfallTexte.t("name." + freiName.lowercase()),
                            anbieter?.seite ?: app.tryfolio.market.FrankfurterKurse.SEITE,
                        ))
                    }
                    if (kursQuote?.exchange == app.tryfolio.market.EzbKurse.NAME) LaunchedEffect(Unit) {
                        seitenQuellen.reportIt(QuelleLink(if (app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) "EZB" else "ECB", app.tryfolio.market.EzbKurse.SEITE))
                    }
                    // Prices or gaps from your own price file: origin in the source appendix
                    if (eigeneDatei || app.tryfolio.market.EigeneKurse.hasEntry(symbol)) {
                        LaunchedEffect(Unit) { seitenQuellen.reportIt(QuelleLink(app.tryfolio.i18n.KursDateiTexte.t("quelle"))) }
                    }
                    // If the price source of a Moscow security fails to respond several times, a calm note is shown once
                    if (extern && (price <= 0 || candles.isEmpty()) && state.market.isSourceUnresponsive(symbol)) Text(
                        S.kursquelleAntwortetNicht, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            item(key = "chart", contentType = "chart") {
                RangeSelector(
                    ranges = Range.entries,
                    selected = if (eigen) null else range,
                    onSelect = { range = it; rangeGewaehlt = true; eigenVon = 0L; eigenBis = 0L; scrub = null },
                    // [0.83] Gap between price block and bar and between bar and curve about 22 dp each (tab touch target 36 dp high)
                    modifier = Modifier.padding(horizontal = 8.dp),
                    mindestHoehe = 36.dp,
                    trailing = { PeriodButton(aktiv = eigen) { zeitraumWahl = true } },
                )
                val mitIndikatoren = if (eigen) eigenBis - eigenVon >= 20 else range != Range.D1 && range != Range.W1
                val ind = if (mitIndikatoren && indOffen) indikatoren else emptySet()
                val reihen = remember(tagesreihe) { tagesreihe?.let { IndikatorReihen.aus(it) } }
                val faktor = if (reihen != null && candles.isNotEmpty() && reihen.letzterKurs > 0) candles.last().close / reihen.letzterKurs else 1.0
                val dk = LocalSignal.current.dark
                val ueberlagerung = remember(candles, reihen, ind, faktor, dk) {
                    if (reihen == null) emptyList() else listOfNotNull(
                        if ("bb" in ind) Indikatoren.alignToChart(candles, reihen.bbOben, faktor) to themedIndicatorColor(BOLLINGER_FARBE, dk).copy(alpha = 0.7f) else null,
                        if ("bb" in ind) Indikatoren.alignToChart(candles, reihen.bbUnten, faktor) to themedIndicatorColor(BOLLINGER_FARBE, dk).copy(alpha = 0.7f) else null,
                        if ("sma50" in ind || "kreuz" in ind) Indikatoren.alignToChart(candles, reihen.sma50, faktor) to themedIndicatorColor(SMA50_FARBE, dk) else null,
                        if ("sma200" in ind || "kreuz" in ind) Indikatoren.alignToChart(candles, reihen.sma200, faktor) to themedIndicatorColor(SMA200_FARBE, dk) else null,
                        if ("ichimoku" in ind) Indikatoren.alignToChart(candles, reihen.ichimokuA, faktor) to themedIndicatorColor(ICHIMOKU_FARBE, dk).copy(alpha = 0.55f) else null,
                        if ("ichimoku" in ind) Indikatoren.alignToChart(candles, reihen.ichimokuB, faktor) to themedIndicatorColor(ICHIMOKU_FARBE, dk).copy(alpha = 0.55f) else null,
                        if ("ichimoku" in ind) Indikatoren.alignToChart(candles, reihen.ichimokuKijun, faktor) to themedIndicatorColor(ICHIMOKU_FARBE, dk) else null,
                    )
                }
                // Parabolic SAR as individual dots, below the price in an uptrend and above it in a downtrend; only on days
                // with a value (a line across the gaps drew long horizontal steps, round 8b, 969)
                val sarPunkte = remember(candles, reihen, ind, faktor, dk) {
                    if (reihen == null || "sar" !in ind) emptyList() else listOf(reihen.sarUnten, reihen.sarOben).map { m ->
                        app.tryfolio.engine.Runde8bLogik.alignToChartDays(candles.map { it.t }, m, faktor) to themedIndicatorColor(SAR_FARBE, dk)
                    }
                }
                val grau = MaterialTheme.colorScheme.onSurfaceVariant
                // Without cost basis (shown with the position); the chart draws orders, alerts and KO thresholds subtly
                val kursLinien = if (!markenAn) emptyList() else eigene.linien.filter { it.art != EigeneMarken.LinienArt.EINSTAND }.map { l ->
                    val farbe = when (l.art) {
                        EigeneMarken.LinienArt.EINSTAND -> grau
                        EigeneMarken.LinienArt.LIMIT -> Kategorie.colorFor(2)
                        EigeneMarken.LinienArt.ALARM -> signal.warn
                        EigeneMarken.LinienArt.STOPP, EigeneMarken.LinienArt.KO -> signal.down
                    }
                    KursLinie(l.preis, (if (l.ziel) app.tryfolio.i18n.Runde8aTexte.t("ch.ziel") else S.kcLine(l.art.name)) + " " + kf.priceFor(l.preis), farbe)
                }
                val eigeneKursMarken = if (!markenAn) emptyList() else eigene.marken.map { m ->
                    when (m.art) {
                        EigeneMarken.Art.KAUF -> KursMarke(m.t, signal.up, 1)
                        EigeneMarken.Art.VERKAUF -> KursMarke(m.t, signal.down, -1)
                        EigeneMarken.Art.DIVIDENDE -> KursMarke(m.t, grau, 0)
                    }
                }
                // Crossing of the 50- and 200-day lines as a diamond on the price: golden cross green, death cross red
                val kursMarken = if ("kreuz" in ind && reihen != null) {
                    eigeneKursMarken + reihen.kreuzungen.map { (tag, auf) -> KursMarke(tag * 86_400_000L + 43_200_000L, if (auf) signal.up else signal.down, KursMarke.KREUZ) }
                } else eigeneKursMarken
                // On the drawing area dragging only moves the cursor, the page never closes there
                val logAn = remember(range, candles) { app.tryfolio.engine.PreisSkala.isLogScaleActive(range, candles) }
                var logHinweis by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().height(210.dp).swipeLock()) {
                    // Switch to another series: the old one fades out, the new one fades in (only the price, without extras)
                    val abloeseReihe = ablose
                    if (abloeseReihe != null) {
                        val achseAlt = remember(abloeseReihe, range) { dayAxis(range, abloeseReihe.dayStart, abloeseReihe.dayEnd, abloeseReihe.candles, if (System.currentTimeMillis() > abloeseReihe.dayEnd) System.currentTimeMillis() else 0L, symbol) }
                        PriceChart(
                            candles = abloeseReihe.candles,
                            modifier = Modifier.fillMaxWidth().height(210.dp).graphicsLayer { alpha = 1f - blende },
                            baseline = if (reference > 0) reference else null,
                            domain = if (eigen || veraltet || fremdReihe) null else achseAlt,
                            padOben = 8.dp,
                            mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                            logSkala = app.tryfolio.engine.PreisSkala.isLogScaleActive(range, abloeseReihe.candles),
                        )
                    }
                    PriceChart(
                        candles = candles,
                        modifier = Modifier.fillMaxWidth().height(210.dp).graphicsLayer { alpha = if (ablose != null) blende else 1f },
                        laedt = serieLaedt,
                        baseline = if (reference > 0) reference else null,
                        onScrub = { scrub = it },
                        domain = domain,
                        overlays = ueberlagerung,
                        punkte = sarPunkte,
                        linien = kursLinien,
                        marken = kursMarken,
                        preisText = { kf.priceFor(it) },
                        padOben = 8.dp,
                        mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                        logSkala = logAn,
                        onLogTipp = { logHinweis = !logHinweis },
                        ereignisse = ereignisIndex,
                        onEreignisTipp = { idx -> ereignisBlatt = selectEvents(idx, candles.map { it.t }, ereignisIndex.orEmpty(), emptyMap()) },
                    )
                    ChartCrosshair(
                        candles = candles,
                        selected = scrub,
                        color = signal.line,
                        baseline = if (reference > 0) reference else null,
                        modifier = Modifier.fillMaxWidth().height(210.dp),
                        domain = domain,
                        overlays = ueberlagerung,
                        punkte = sarPunkte,
                        linien = kursLinien,
                        padOben = 8.dp,
                        mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                        logSkala = logAn,
                    )
                }
                // [0.86] Tap on "log." briefly explains the axis, disappears after a few seconds
                if (logAn && logHinweis) {
                    LaunchedEffect(logHinweis) { delay(7000); logHinweis = false }
                    Text(app.tryfolio.i18n.LogSkalaTexte.t("erklaer"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp))
                }
                // Stored chart: the time of its state is below the chart, not in the picture (there it lay over the all-time high, 2545)
                // If the line below the price already names the same state, it is not repeated here (3303, 3310)
                // [0.84] No "Stand" (as of) line below the chart (request 29.11.)
                serieStand?.takeIf { false }?.let {
                    val kopfStand = if (altKurs != null && scrub == null && !eigen) dataStateText(altKurs.abgerufen) else null
                    if (dataStateText(it) != kopfStand || serieLaedt) Text(dataStateText(it) + (if (serieLaedt) PUNKT + app.tryfolio.i18n.SchnellerStandTexte.t("laedt") else ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 2.dp))
                }
                // Own series from an import: say where it comes from and how far it reaches
                if (fremdReihe) app.tryfolio.engine.ImportIntraday.info(symbol)?.let { inf ->
                    Text(
                        app.tryfolio.i18n.ImportTexte.t("intra.reihe", Fmt.date(inf.bis)), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 2.dp),
                    )
                    LaunchedEffect(Unit) { seitenQuellen.reportIt(QuelleLink(app.tryfolio.i18n.ImportTexte.t("intra.quelle"))) }
                }
                // In the 1T chart with early pre-market / short day coverage show a clear time axis so the curve does not look cut off
                val frueherTag = domain != null && domain.second > domain.first && candles.size >= 2 &&
                    domain.shareOf(candles.last().t) < 0.65f
                // [0.84] No time axis below the chart (request 29.11.)
                if (false && frueherTag) {
                    PriceChartMargin(
                        candles = candles,
                        domain = domain,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
                // No prices loaded: import your own price file
                if (!serieLaedt && candles.isEmpty()) {
                    // Even without prices in the range there is a sentence, not just an empty area (round 8b, 995)
                    Text(
                        when (app.tryfolio.engine.Runde12.groundFor(state.market.isOffline(), app.tryfolio.engine.Quellenwahl.isMainSourceOff())) {
                            app.tryfolio.engine.Runde12.Grund.NETZ -> app.tryfolio.i18n.Runde10cTexte.t("of.verlaufOffline")
                            app.tryfolio.engine.Runde12.Grund.QUELLE_AUS -> app.tryfolio.i18n.Runde12Texte.t("of.verlaufAus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO))
                            app.tryfolio.engine.Runde12.Grund.UNBEKANNT -> app.tryfolio.i18n.Runde8bTexte.t("ch.leer")
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    PriceFileLink(kursdateiEinlesen)
                }
                if (ind.isNotEmpty() && reihen != null) {
                    if ("rsi" in ind) {
                        RsiPanel(
                            candles, remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.rsi) }, MaterialTheme.colorScheme.onSurface,
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, titel = S.chartIndicatorName("rsi"),
                        )
                    }
                    if ("stoch" in ind) {
                        RsiPanel(
                            candles, remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.stochK) }, themedIndicatorColor(STOCH_FARBE, dk),
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, grenzen = listOf(20.0, 80.0), titel = S.chartIndicatorName("stoch"),
                        )
                    }
                    if ("macd" in ind) {
                        MacdPanel(
                            candles,
                            remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.macd) },
                            remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.macdSignal) },
                            remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.macdHist) },
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, titel = S.chartIndicatorName("macd"),
                        )
                    }
                    if ("atr" in ind) {
                        LinePanel(
                            candles, remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.atr) }, themedIndicatorColor(ATR_FARBE, dk),
                            Modifier.fillMaxWidth().height(56.dp).padding(top = 2.dp), domain = domain, beschreibung = "ATR", titel = S.chartIndicatorName("atr"),
                            wertFormat = { Fmt.num(it, 2) },
                        )
                    }
                    if ("obv" in ind && reihen.obv.isNotEmpty()) {
                        LinePanel(
                            candles, remember(candles, reihen) { Indikatoren.alignToChart(candles, reihen.obv) }, themedIndicatorColor(OBV_FARBE, dk),
                            Modifier.fillMaxWidth().height(56.dp).padding(top = 2.dp), domain = domain, beschreibung = "OBV", titel = S.chartIndicatorName("obv"),
                            wertFormat = { Fmt.compact(it) },
                        )
                    }
                }
                // Small „Indikatoren“ button at the left below the chart; when expanded, the names of all ten follow to switch on
                // and off, on the right the way to the advanced chart. For 1T and 1W the chart draws no indicators;
                // the names are then shown dimmed with a note
                // Below the label of the buttons there is only empty touch area. As long as nothing is expanded, it does not count
                // toward the row height, so the next section follows closely; 4 dp below the label remain.
                val knopfMesser = androidx.compose.ui.text.rememberTextMeasurer()
                val knopfStil = MaterialTheme.typography.labelSmall
                val knopfDichte = androidx.compose.ui.platform.LocalDensity.current
                val knopfLeer = remember(knopfStil, knopfDichte) {
                    with(knopfDichte) { ((48.dp.roundToPx() - knopfMesser.measure("Ag", knopfStil).size.height) / 2 - 2.dp.roundToPx()).coerceAtLeast(0) }
                }
                val knopfZeileZu = !(sigOffen || vglOffen || indOffen)
                WrappingRow(
                    Modifier.fillMaxWidth()
                        .layout { messbar, grenzen ->
                            val p = messbar.measure(grenzen)
                            val weg = if (knopfZeileZu) knopfLeer else 0
                            layout(p.width, (p.height - weg).coerceAtLeast(0)) { p.place(0, 0) }
                        }
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                ) {
                    IndicatorButton(indOffen, { indOffen = !indOffen })
                    if (signale != null) { SignalsButton(state, symbol, signale, sigOffen) { sigOffen = !sigOffen } }
                    else if ((aktie && !extern) || rohstoff != null) {
                        // Without signals the button stays in its place, the row looks the same for every stock; for commodities
                        // it expands the signals from the price
                        Row(
                            Modifier.textClick(4.dp) { sigOffen = !sigOffen }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                S.sigTitel, style = MaterialTheme.typography.labelSmall, color = if (sigOffen) MaterialTheme.colorScheme.onSurface else grau,
                                fontWeight = if (sigOffen) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
                            )
                        }
                    }
                    Row(
                        Modifier.textClick(4.dp) { vglOffen = !vglOffen }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            S.rvKnopf, style = MaterialTheme.typography.labelSmall, color = if (vglOffen) MaterialTheme.colorScheme.onSurface else grau,
                            fontWeight = if (vglOffen) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
                        )
                    }
                    Row(
                        Modifier.textClick(4.dp) { onOpenRoute("chart/$symbol") }
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.chartProfi, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1)
                    }
                }
                if (sigOffen && markerLaedt) InsiderLoadingRow()
                if (sigOffen) signale?.let { SignalsList(state, symbol, isin, name, quote, profile, it, usWert, euInsider, seite, type == app.tryfolio.data.AssetType.CRYPTO, onTrends = if (HintergrundThema.TRENDS in themen) trendsZeigen else null, onOpenRoute = onOpenRoute) }
                if (sigOffen && signale == null && aktie && !extern && !markerLaedt) Text(
                    S.sigKeine, style = MaterialTheme.typography.bodySmall, color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                if (sigOffen && signale == null) rohstoff?.let { CommoditySignalList(state, symbol, it) }
                if (vglOffen) EmbeddedReview(state, symbol, name)
                if (indOffen) IndicatorNames(indikatoren, ::flipIndicator, Modifier.fillMaxWidth().padding(horizontal = 14.dp), imChart = mitIndikatoren)
                if (indGezeigt) {
                    if (reihen == null) Text(
                        S.toolLoading, style = MaterialTheme.typography.bodySmall, color = grau,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) else IndicatorReading(
                        reihen.deutungen, indikatoren, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), bilanzen = bilanzen,
                        kerzenRoute = reihen.kerzenMarke?.let { ChartSprung.patternRoute(symbol, it) }, onRoute = onOpenRoute,
                        kerzenText = reihen.kerzenMarke?.let { S.kzInChart(S.kzName(it.muster), Fmt.date(it.bisTag * 86_400_000L + 43_200_000L)) }.orEmpty(),
                    )
                }
                // Overall direction below the selected indicator
                if (indOffen) reihen?.regime?.let { TrendRegimeRow(it) }
                if (indOffen) reihen?.gesamt?.let { OverallDirection(it, Modifier.padding(horizontal = 20.dp)) }
            }

            // Indices and ETFs: heatmap of the components directly below chart and button row (area = weight, colour = daily change)
            if (type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.INDEX) {
                item(key = "komponenten-heatmap", contentType = "heatmap") {
                    ComponentHeatmap(
                        state, symbol, merker, etf = type == app.tryfolio.data.AssetType.ETF,
                        onFinder = { openFinderEtf(symbol, abbreviatedName(symbol, name)); onOpenRoute(AKTIENFINDER_ROUTE) },
                        onRoute = onOpenRoute,
                    ) { onOpenRoute("instrument/$it") }
                }
            }

            // Your position (if held) with cost basis, holding period and savings plan, below it an existing note and
            // open orders for this security. Price alert and note have been icons in the header since 5.92, the
            // savings plan without a position is again a floating button next to Buy.
            item(key = "position-aktionen") { CloseSection(nachChart == "position-aktionen") {
                if (position != null) {
                    SectionHeader(S.yourPosition)
                    val seit = position.position.openedAt.takeIf { it > 0 }
                    StatPages(
                        statPages(
                            listOf(
                                // Currency pair: what you hold and what it cost („110 USD“, „100 €“), no share count
                                *(app.tryfolio.engine.Runde2Logik.forexCurrency(symbol)?.let { w ->
                                    arrayOf(
                                        app.tryfolio.i18n.Runde2Texte.t("fx.haelst") to "${Fmt.num(position.qty, 2)} $w",
                                        // [7b] in euros, as it was exchanged: in the foreign currency there would be a second, almost identical amount next to the quantity
                                        app.tryfolio.i18n.Runde2Texte.t("fx.gezahlt") to Fmt.fixedEuro(position.qty * position.position.avgPrice),
                                        // [0.81] Rate at which it was exchanged
                                        app.tryfolio.i18n.Runde4Texte.t("fx.einstand") to Fmt.exchangeRateText(symbol, position.position.avgPrice),
                                    )
                                } ?: arrayOf(
                                    S.quantity to "${Fmt.qty(position.qty)} ${S.pieces}",
                                    S.avgPrice to kf.priceFor(position.position.avgPrice * purchaseFactor(position.position)),
                                )),
                                seit?.let { S.p1SeitKauf to Fmt.date(it) },
                                S.value to (if (app.tryfolio.engine.Runde2Logik.forexCurrency(symbol) != null) Fmt.fixedEuro(position.value) else kf.moneyText(position.value)),
                                S.result to (purchaseFactor(position.position) * position.position.invested).let { inv ->
                                    val gewinn = position.value - inv
                                    "${kf.moneyWithSign(gewinn)}  ${Fmt.signedPct(if (inv != 0.0) gewinn / kotlin.math.abs(inv) * 100.0 else 0.0)}"
                                },
                            ),
                            perPage = 5,
                        )
                    )
                    // Value and result come from the remembered price: the as-of time is shown with them
                    altKurs?.let { Text(dataStateText(it.abgerufen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
                    // [0.81] The purchase fee is not in the result, only in the balance
                    app.tryfolio.engine.Posten.von(position.position).sumOf { it.fee }.takeIf { it > 0.0 }?.let { KeyValueRow(app.tryfolio.i18n.Rest081Texte.t("pos.gebuehr"), kf.moneyText(it)) }
                    // With a held position, Sell is at the bottom instead of savings plan: the savings plan stays reachable here
                    if (type.directlyTradable && !veraltet) ActionLineWide(S.savingsPlan) { planSheet = true }
                }
                NoteRow(account.notizen[symbol].orEmpty()) { notizSheet = true }
                OpenOrdersSummary(
                    account.orders.filter { it.status == app.tryfolio.data.OrderStatus.OPEN && it.symbol == symbol && it.derivative == null },
                ) { onOpenRoute("orders") }
            } }

            // Investment thesis with review date (since 5.91)
            account.thesen[symbol]?.let { t ->
                item(key = "these") { CloseSection(nachChart == "these") { ThesisCard(state, symbol, t, gehalten = position != null) { sheet = Side.SELL } } }
            }

            // Loader of opportunities and risks without content (rows further down in opportunitiesSection); sits at the top before the
            // „Einschätzungen im Überblick“ block so the scales are already available when the block needs them (the loader draws nothing)
            if ((aktie || etf) && (!extern || profile != null)) {
                item(key = "chancen-lader", contentType = "lader") {
                    OpportunitiesAndRisks(
                        state, symbol, isin, quote, profile, news, aktie = aktie, usWert = usWert,
                        mitOptionen = usWert || aktie, seite = seite, ziel = ziel, signale = signale, merker = merker, insiderBereit = insiderBereit, onNews = { openNews = it },
                    )
                }
            }

            // The overall picture: strongest points with their evidence, largest risk, market around the company and what the price assumes
            if (aktie && !extern && profile != null) item(key = "overview", contentType = "karte") {
                CloseSection(nachChart == "overview") {
                    val stand = rememberModelState(state, symbol, quote, profile, seite, merker)
                    profile?.let { OverviewSection(state, symbol, quote, it, stand, seite, merker) { zuAbschnitt("chancen-waage") } }
                }
            }

            // What the numbers do not show: product, management, contracts and risks from the filings, read only when expanded
            if (aktie && !extern) item(key = "report-reading", contentType = "karte") {
                CloseSection(nachChart == "report-reading") {
                    ReportReadingSection(state, symbol, name, profile?.mehr?.insider, account.ownChecks[symbol].orEmpty(), usWert, merker, onOpenRoute)
                }
            }

            // Fair value at a glance: price against the model families and the analysts, and the growth the price assumes. The details stay in the models section.
            if (aktie && !extern && profile != null) item(key = "fair-value", contentType = "karte") {
                CloseSection(nachChart == "fair-value") {
                    val stand = rememberModelState(state, symbol, quote, profile, seite, merker)
                    val p = profile
                    if (stand != null && p != null) {
                        FairValueCard(stand, quote, p, seite) { zuAbschnitt("bewertung-modelle") }
                    }
                }
            }

            // [0.81] Signals: one row per source with a rating (models, analysts, Levermann, insiders, scales)
            // The scaffold is there even before the profile (rows with placeholders), the ratings follow
            if (aktie && !extern) item(key = "signale-block", contentType = "karte") {
                CloseSection(nachChart == "signale-block") {
                    SignalsBlock(state, symbol, name, quote, profile, seite, merker, signale?.insider, zuAbschnitt, insiderMoeglich = insiderQuelle, insiderBereit = insiderBereit)
                }
            }

            if (description.isNotBlank()) {
                item(key = "beschreibung") { CloseSection(nachChart == "beschreibung") {
                    // No arrow on the heading; a small arrow at the end of the truncated text shows that it
                    // expands (5.92)
                    SectionHeader(S.information, onClick = { showAll = !showAll })
                    // Foreign-language text and a DeepL key under access credentials: a button translates the text (remembered per text)
                    val appSprache = if (settings.sprache == Lang.DE) "de" else "en"
                    val ziel = if (settings.sprache == Lang.DE) "DE" else "EN-US"
                    val uebersetzbar = settings.keyDeepl.isNotBlank() && beschreibung.sprache != appSprache
                    var uebersetzt by remember(symbol, description, ziel) { mutableStateOf<String?>(state.cachedTranslatedDescription(description, ziel)) }
                    var zeigeUebersetzt by remember(symbol, description, ziel) { mutableStateOf(uebersetzt != null) }
                    var uebersetzFehler by remember(symbol, description, ziel) { mutableStateOf(false) }
                    var uebersetzLaeuft by remember(symbol, description, ziel) { mutableStateOf(false) }
                    TruncatedText(if (uebersetzbar && zeigeUebersetzt) uebersetzt ?: description else description, showAll) { showAll = !showAll }
                    if (uebersetzbar) {
                        TranslateButton(
                            when {
                                uebersetzFehler -> S.uebersetzenFehler
                                zeigeUebersetzt -> S.uebersetzenOriginal
                                else -> S.uebersetzen
                            },
                        ) {
                            if (uebersetzLaeuft) return@TranslateButton
                            if (zeigeUebersetzt) { zeigeUebersetzt = false; return@TranslateButton }
                            uebersetzFehler = false
                            if (uebersetzt != null) { zeigeUebersetzt = true; return@TranslateButton }
                            uebersetzLaeuft = true
                            indikatorScope.launch {
                                val t = state.translateDescription(description, ziel)
                                if (t == null) uebersetzFehler = true else { uebersetzt = t; zeigeUebersetzt = true }
                                uebersetzLaeuft = false
                            }
                        }
                    }
                    // Wikipedia requires attribution with title, licence (link to the licence text), link to the article and a note
                    // on the abridgement (CC BY-SA): it is in the source appendix at the end of the page
                    if (fromWiki) ReportSources(*WikiQuellen.wikiArticleSourceLink(beschreibung.artikel).toTypedArray())
                    // Full article in the app (own sheet), in the language of the text shown; the browser is at the bottom of the sheet
                    if (fromWiki && beschreibung.artikel.isNotBlank()) {
                        var artikelOffen by rememberSheetOpen("InstrumentScreen:artikelBlatt#1")
                        ActionLineWide(app.tryfolio.i18n.WikiArtikelTexte.t("lesen")) { artikelOffen = true }
                        if (artikelOffen) WikiArticleSheet(state, beschreibung.artikel) { artikelOffen = false }
                    }
                } }
            }

            // ETFs: what is inside and how much of it lands in your own portfolio
            if (type == app.tryfolio.data.AssetType.ETF) {
                item(key = "etf-durchschau-lader", contentType = "lader") { CloseSection(nachChart == "etf-durchschau-lader") { EtfLookThroughCard(state, symbol, merker, onOpenRoute) } }
                etfLookThroughSection(merker)
            }
            // Indices: components with weight, daily change and contribution to the move
            if (type == app.tryfolio.data.AssetType.INDEX) {
                item(key = "index-komponenten-lader", contentType = "lader") { CloseSection(nachChart == "index-komponenten-lader") { IndexComponentsCard(state, symbol, merker) { onOpenRoute("instrument/$it") } } }
                indexComponentsSection(merker)
            }
            // Gap to the index (0.78): filings of US index funds with the SEC; without a filing for the ticker the section is omitted
            if (type == app.tryfolio.data.AssetType.ETF) item(key = "etf-abstand") { CloseSection(nachChart == "etf-abstand") { EtfGapCard(state, symbol) } }
            // Tracking difference (5.94): cannot be computed in-house without free index returns, hence the extraETF page in the
            // app. If the gap card already shows the gap to the index from SEC data, the row is dropped.
            if (type == app.tryfolio.data.AssetType.ETF && isin.length == 12 &&
                AbstandLader.storedValue()?.let { app.tryfolio.engine.IndexAbstand.forItem(it, symbol) } == null
            ) item(key = "etf-td") {
                var tdOffen by remember(symbol) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(S.etfTdHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                    SourceLine(S.etfTdLink, onClick = { tdOffen = true })
                }
                if (tdOffen) NewsSheet(
                    MarketApi.NewsItem(title = S.etfTdLink, link = "https://extraetf.com/de/etf-profile/$isin?tab=td", published = 0L, source = "extraETF"),
                    onDismiss = { tdOffen = false }, actionsTop = true,
                )
            }

            // Commodities and commodity ETCs: what it is, what moves the price, how to invest
            app.tryfolio.engine.Rohstoffe.keyOf(symbol)?.let { k ->
                item(key = "rohstoff") { CloseSection(nachChart == "rohstoff") { CommodityCard(symbol, k) } }
            }

            // Early signals (5.92): inventories for oil and gas, drought for grain, air passengers for airlines, oil inventories for
            // oil and gas companies; empty without a matching signal
            if (!extern) item(key = "fruehsignale") { CloseSection(nachChart == "fruehsignale") { EarlySignalCard(state, symbol, profile?.industry.orEmpty(), onOpenRoute) } }
            // Commodities (0.78): for oil the world next to the US inventories, then pros and cons from measured quantities
            if (rohstoff == "OEL") {
                item(key = "oelwelt-lader", contentType = "lader") { WorldOilLoader(merker) }
                worldOilSection(merker)
            }
            // Oil and natural gas per country (production, consumption, exports, gas flaring as an estimate)
            if (rohstoff == "OEL" || rohstoff == "GAS") {
                item(key = "energiewelt-lader", contentType = "lader") { WorldEnergyLoader(merker, rohstoff!!) }
                worldEnergySection(merker, rohstoff!!)
                item(key = "jodiwelt-lader", contentType = "lader") { JodiWorldLoader(state, merker, rohstoff!!) }
                jodiWorldSection(merker, rohstoff!!)
            }
            // Central bank gold reserves per country (IMF)
            if (rohstoff == "GOLD") {
                item(key = "goldreserven-lader", contentType = "lader") { GoldReservesLoader(merker) }
                goldReservesSection(merker)
            }
            rohstoff?.let { k ->
                item(key = "rohwaage-lader", contentType = "lader") { CommodityBalanceLoader(state, symbol, k, merker) }
                commodityBalanceSection(merker)
            }

            // Valuation and metrics (5.92): core values, for stocks traffic lights for valuation, balance sheet and growth, all
            // metrics in the sheet and the comparison with similar stocks
            listOfNotNull(profilStand, newsStand).minOrNull()?.let { stand ->
                item(key = "stand-hinweis") {
                    Text(dataStateText(stand), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
            }
            // [0.78] Securities of further price sources: metrics, valuation and pros and cons from the company data at the last
            // known state, with date
            if (veraltet && aktie && profile != null) item(key = "archiv-stand") {
                Text(S.priceMetricsAsOf(Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            // Without a profile the metrics are shown as dashes: after the loading deadline a sentence says why
            if (aktie && !extern && profile == null) item(key = "kennzahlen-fehlen") { MissingMetricsNote(state, false, symbol, onOpenRoute) }
            // Yahoo switched off: the metrics come from fallback sources and are patchy, a sentence with the source says so (3301)
            val kennzahlenLuecke = aktie && !extern && profile != null && app.tryfolio.engine.Quellenwahl.isMainSourceOff()
            if (kennzahlenLuecke) item(key = "kennzahlen-luecke") { MetricGapNote(onOpenRoute) }
            if (!extern || profile != null) item(key = "kennzahlen") { CloseSection(nachChart == "kennzahlen") {
                ValuationAndMetrics(
                    state, symbol, name, quote, profile, aktie, kennzahlen.first, seite, kennzahlTipp, kennzahlAktion,
                    onAlle = { alleKennzahlen = true }, onFinanzen = { h -> finHinweis = h; financialsSheet = true },
                    onVergleich = { onOpenRoute("kennzahlvergleich/$symbol") },
                    merker = merker, luecke = kennzahlenLuecke, oeffnen = onOpenRoute,
                )
            } }

            // [0.88] Insights (under „Bewertung und Kennzahlen“ (valuation and metrics), like the order of 0.87): short sentences from existing figures, a tap shows the calculation behind them
            if (aktie && !extern && profile != null && quote != null) item(key = "einsichten", contentType = "karte") {
                CloseSection(nachChart == "einsichten") { InsightsSection(state, symbol, quote, profile, settings.secKontakt) { kf.priceFor(it) } }
            }

            // [0.81] Valuation by models: core row with range, expanded per model value, distance and assumptions
            if (aktie && !extern && profile != null) item(key = "bewertung-modelle", contentType = "karte") {
                LoadingSkeleton(symbol, bmText("titel"), 120.dp, leer = bmText("keineModelle")) { ValuationModelsSection(state, symbol, name, quote, profile, seite, merker) }
            }

            // [long situation] P/E against the P/E of the US industry (Damodaran), only with an industry mapping and positive P/E
            // [0.90] Not for banks and insurers: for them P/E against the industry is not a model (earnings fluctuate with provisions), the card gives only a number without comparison there
            if (aktie && !extern && profile != null && !app.tryfolio.engine.Qualitaet.isExcludedByTemplate(profile?.sector.orEmpty(), profile?.industry.orEmpty())) item(key = "branche-kgv", contentType = "karte") {
                val brancheKgv = app.tryfolio.engine.Bewertungsblick.priceEarningsOrNull(profile?.trailingPe, quote?.peRatio)
                if (!profile?.industry.isNullOrBlank() && (brancheKgv ?: 0.0) > 0.0) LoadingSkeleton(symbol, longViewText("b.titel"), 110.dp) {
                    IndustryPeCard(profile?.industry.orEmpty(), brancheKgv, merker, symbol, profile?.longName?.ifBlank { null } ?: name, { s -> onOpenRoute("instrument/$s") }, profile?.country.orEmpty())
                } else IndustryPeCard(profile?.industry.orEmpty(), brancheKgv, merker, symbol, profile?.longName?.ifBlank { null } ?: name, { s -> onOpenRoute("instrument/$s") }, profile?.country.orEmpty())
            }

            // [0.77] Explanation assistant: only with a stored key, sends the page's metrics without portfolio details
            if (!extern && (aktie || etf)) item(key = "erklaeren", contentType = "knopf") {
                ExplainButton(state, {
                    val q = quote
                    val nativ = (q?.nativePrice ?: 0.0) > 0
                    app.tryfolio.engine.Erklaerer.securityContext(
                        name, symbol, if (etf) "ETF" else "stock",
                        if (nativ) q?.nativePrice ?: 0.0 else q?.price ?: 0.0, if (nativ) q?.nativeCurrency.orEmpty() else q?.currency.orEmpty(),
                        q?.takeIf { it.prevClose > 0 && it.price > 0 }?.let { (it.price / it.prevClose - 1) * 100 }, profile,
                    )
                }, symbol = symbol)
            }

            // ETFs: distributions compact below the metrics (5.97), empty without distributions
            if (etf) item(key = "etf-dividende") { EtfDividend(state, symbol, profile, quote?.price ?: 0.0, amountInEuro(quote), seite, position?.takeIf { it.position.derivative == null }?.qty, merker) }

            // Opportunities and risks (5.92): analysts, sentiment from options and short sales, what speaks for and
            // against; a tap on a point opens the details
            // Loader without content, then one entry per row (model in the memo); the dialogs are at the bottom outside the list
            // [0.81] The loader comes before the valuation by models (the scales feed into its rating)
            if ((aktie || etf) && (!extern || profile != null)) {
                opportunitiesSection(merker)
            }

            // Dependencies and risks (0.73): country, commodities, influences, politics and price sensitivity; closed on opening
            if (!extern && (aktie || etf || type == app.tryfolio.data.AssetType.COMMODITY)) {
                item(key = "abhaengigkeiten-lader", contentType = "lader") {
                    DependenciesCard(state, symbol, type, profile, usWert, merker, abhZustand, onWasWaere = if (position != null) ({ reopenBundle(PortfolioTool.SCENARIO.name); szenarienBlatt = true }) else null, oeffnen = onOpenRoute)
                }
                dependenciesSection(merker)
            }

            // Interconnections (0.80): suppliers, customers, holdings, competitors, mandates, state money; no card without an edge
            if (!extern && aktie) {
                item(key = "verflechtungen-lader", contentType = "lader") {
                    LinkagesCard(state, symbol, name, type, merker, onOpenRoute)
                }
                linkagesSection(merker)
            }

            // What investors write (5.92): excerpts from fund managers' letters with an assessment of self-interest;
            // empty without a match (for US stocks only the link to the search)
            if (aktie && !extern) {
                item(key = "investorenbriefe-lader", contentType = "lader") {
                    InvestorLettersCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, usWert, onOpenRoute, merker)
                }
                investorLettersSection(merker)
            }

            // Events: next dates with expectation, latest figures against the expectation (5.92)
            // Events with figures, dates and company references exist only for companies, not for cryptocurrencies
            profile?.takeIf { type != app.tryfolio.data.AssetType.CRYPTO }?.let { p -> item(key = "ereignisse", contentType = "karte") { LoadingSkeleton(symbol, S.events, 150.dp) { EventsSection(state, symbol, p, seite, merker, name = name, onOpenSymbol = { onOpenRoute("instrument/$it") }, onOpenRoute = onOpenRoute) { eventsSheet = true } } } }

            // Prediction markets on this security: one row below the events, a tap opens the prediction sheet
            if (aktie && !extern) item(key = "prognose-wert", contentType = "zeile") { PredictionAssetRow(state, symbol, onOpenRoute) }

            // [long situation] Tone of reports about the company (GDELT): fetch within the page's scope, no card without data
            if (aktie && !extern) item(key = "ton-lader", contentType = "lader") {
                ToneCard(state, symbol, name, profile?.longName, merker)
            }

            // News: the three latest, the arrow below expands the rest on the page, thin lines in between (5.92)
            if (newsListe.isNotEmpty()) {
                item(key = "news-kopf", contentType = "kopf") { SectionHeader(S.news) }
                itemsIndexed(if (alleNews) newsListe else newsListe.take(3), key = { _, n -> n.id }, contentType = { _, _ -> "news" }) { i, n ->
                    if (i > 0) SeparatorLine()
                    AssetNewsRow(state, n, newsGemerkt) { openNews = n }
                }
                if (newsListe.size > 3) item(key = "news-mehr", contentType = "pfeil") { ListArrow(alleNews, label = if (alleNews) S.less else "${S.more} (${newsListe.size - 3})") { alleNews = !alleNews } }
            }

            // News via EODHD (5.95): own key, the section only loads when expanded
            if (settings.keyEodhd.isNotBlank() && NachrichtenApis.eodhdTicker(symbol) != null) {
                item(key = "eodhd-lader", contentType = "lader") {
                    EodhdSection(state, symbol, { n, absaetze -> eodhdArtikel = n; eodhdText = absaetze }, merker)
                }
                eodhdListSection(merker)
            }

            // Commodities (0.78): futures curve and options trading via the matching ETF
            if (rohstoff != null) item(key = "rohstoff-handel") {
                CommodityTradingCard(state, symbol, name, quote?.nativePrice ?: 0.0, quote?.nativeCurrency?.ifBlank { null } ?: "USD", merker)
            }

            // Derivatives: long/short bar from options volume, without data the pills (5.93)
            if (type.directlyTradable && !extern) item(key = "hebel") {
                LeverageCard(
                    state, symbol, mitOptionen = usWert || aktie,
                    onLong = { onOpenRoute("derivate/L/$symbol") }, onShort = { onOpenRoute("derivate/S/$symbol") },
                    // Link to the „Optionen“ sheet that hosts the dialogs of opportunities and risks
                    onOptionen = if ((aktie || etf) && state.market.isOptionsCandidate(symbol)) ({ merker.zustand<Detail?>("chancen/detail") { null }.value = Detail.OPTIONEN }) else null,
                )
            }

            // Background: collapsed, the cards load only when expanded (5.91)
            if (themen.isNotEmpty()) {
                item(key = "hintergrund") {
                    // Lobbying in Europe is a row under „Politik und Behoerden“ (politics and authorities), if this topic exists
                    val mitDaten = backgroundTopicsWithData(merker, themen)
                    // The header only gets longer, never shorter: topics that once had data remain named (round 9a, 2015)
                    val gesehen = remember(symbol) { mutableStateOf(emptySet<HintergrundThema>()) }
                    LaunchedEffect(mitDaten) { gesehen.value = gesehen.value + mitDaten }
                    // Count and topics by data only when expanded and loaded; collapsed, the same list of possible topics without a count is always shown
                    val geladenHg = hintergrundOffen && merker.isGateOpen("hintergrund") && mitDaten.isNotEmpty()
                    val genannt = if (geladenHg) jumpTargets().map { it.thema }.filter { it in gesehen.value || it in mitDaten }
                        else themen.filter { it != HintergrundThema.LOBBY || HintergrundThema.BEHOERDEN !in themen }
                    // The number of topics appears only once the cards are loaded (the same set as in the expanded content); before that only the names
                    val namenHg = genannt.map { S.bwTopic(it.name) }
                    ExpandHeader(S.bwHintergrund, kryptoKern ?: if (geladenHg) S.bwBackgroundSubtitle(namenHg) else namenHg.joinToString(", "), hintergrundOffen) { hintergrundOffen = !hintergrundOffen }
                }
                if (hintergrundOffen) run {
                    // Loading and computing of the long lists (trends, traders, insiders, holders): one entry without content, the rows
                    // follow as individual entries of the page (models in the memo)
                    item(key = "hintergrund-lader", contentType = "lader") {
                        // Trends for the security: Reddit, Yahoo Finance, Wikipedia; only with data
                        if (HintergrundThema.TRENDS in themen) AssetTrends(state, symbol, name, type, profile?.sector, merker = merker)
                        if (HintergrundThema.FINANZIERUNG in themen) CryptoFundingCard(state, symbol, merker)
                        if (HintergrundThema.KETTE in themen) CryptoChainCard(state, symbol, name, merker)
                        if (HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen) BitcoinOnChainCard(symbol, merker)
                        // Who trades the security: people from Congress, Senate and government and investors with their trades
                        if (HintergrundThema.HANDELNDE in themen) ActorsSection(state, symbol, onOpenRoute, usWert = usWert, merker = merker)
                        // British MPs with a declared holding in exactly this company (name including legal form)
                        if (HintergrundThema.HANDELNDE in themen && aktie) UkRegisterCard(state, profile?.longName?.ifBlank { null }, merker)
                        // Insiders: BaFin (Germany), registers of further countries, SEC Form 4 and Form 144/13D (USA)
                        if (HintergrundThema.FUEHRUNG in themen) InsiderContent(state, symbol, isin, name, usWert, euInsider, onOpenRoute, merker = merker)
                        // Largest institutional holders (5.93)
                        if (HintergrundThema.HALTER in themen) HoldersCard(state, symbol, quote?.nativeCurrency.orEmpty(), seite, merker = merker)
                        // Which ETFs hold the stock
                        // Owners and rights: org chart, share classes, your rights, general meeting, activists
                        if (HintergrundThema.HALTER in themen) ReverseEtfCard(state, symbol, merker) { onOpenRoute("instrument/$it") }
                        // Voting rights filings of British companies (Investegate), FDA, authorities and lobbying in Europe
                        if (HintergrundThema.HALTER in themen) app.tryfolio.market.Investegate.ticker(symbol)?.let { k -> UkVotingRightsCard(state, k, { igMeldung = it }, merker) }
                        if (HintergrundThema.FDA in themen) FdaCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker = merker)
                        if (HintergrundThema.BEHOERDEN in themen) AgenciesCard(state, symbol, name, onOpenRoute, merker, industrie = profile?.industry.orEmpty())
                        if (aktie && usWert) EightKCard(state, symbol, merker)
                        if (HintergrundThema.LOBBY in themen) LobbyWorldCard(state, symbol, merker)
                        if (HintergrundThema.STUDIEN in themen) StudiesCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.FAHRZEUGE in themen) VehicleRecallCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.PRODUKTE in themen) ProductRecallCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.BESCHWERDEN in themen) ComplaintsCard(profile?.longName?.ifBlank { null } ?: name, merker)
                    }
                    // Separate loader entries (without height) for structure and group: the cards only load when expanded and must report their
                    // model anew when the fetch is done; in the shared loader entry above it would by then usually already have been discarded
                    // from view
                    if (HintergrundThema.STRUKTUR in themen) item(key = "struktur-lader", contentType = "lader") {
                        OwnershipStructureCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, isin, position?.takeIf { it.position.derivative == null }?.qty, merker)
                    }
                    // Group and management: the company's org chart (bodies, parent, segments, subsidiaries), own loader entry as for owners and rights
                    if (HintergrundThema.STRUKTUR in themen) item(key = "konzern-lader", contentType = "lader") {
                        CorporateGroupCard(state, symbol, profile?.longName?.ifBlank { null } ?: name, onOpenRoute, merker)
                    }
                    // Gate (0.81): cards that finish later no longer push the earlier ones down. First there is a
                    // row "wird geladen" (loading), after the fetches (after three seconds at the latest) all sections in fixed order.
                    item(key = "hintergrund-tor", contentType = "lader") {
                        BlockGateLoader(merker, "hintergrund", listOf(
                            "trends/$symbol/geladen", "kyf/$symbol/geladen", "kyk/$symbol/geladen", "kybtc/$symbol/geladen", "handelnde/$symbol/geladen", "ukreg/geladen",
                            "sec/$symbol/geladen", "secformen/$symbol/geladen", "eu/$symbol/$isin/geladen", "halter/$symbol/geladen", "sr/geladen",
                            "struktur/$symbol/geladen", "konzern/$symbol/geladen", "lobby/geladen", "achtk/geladen", "vg/$symbol/geladen",
                        ))
                    }
                    if (merker.isGateOpen("hintergrund")) {
                        // Fixed, canonical order per HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE (B20)
                        // and smaller headings for all subcategories via UnterkategorieScope (B21).
                        UnterkategorieScope(this).backgroundSections(
                            merker = merker,
                            themen = themen,
                            state = state,
                            symbol = symbol,
                            isin = isin,
                            aktie = aktie,
                            usWert = usWert,
                            euInsider = euInsider,
                            onOpenRoute = onOpenRoute,
                        )
                    }
                }
            }

            // Company: collapsed, names the topics with data; each building block has its own loader entry before its rows
            companySection(
                unternehmen, unternehmenMoeglich, unternehmenOffen, { unternehmenOffen = !unternehmenOffen },
                state, symbol, profile?.longName?.ifBlank { null } ?: name, name, profile?.longName, onOpenRoute, merker,
                profil = profile,
            )

            // Tools for analysis, within it the expandable „Wie tief kann es fallen“ (how far can it fall; loads only when expanded), last
            // the strategy lab
            item(key = "werkzeuge") {
                StockToolsSection(toolsFor(type, position != null && position.position.derivative == null, profile)) { tool = it }
            }
            item(key = "rendite-risiko-lader", contentType = "lader") { RenditeRisiko(state, symbol, profile?.country, merker) }
            returnRiskSection(merker)
            item(key = "labor") { NavRow(S.slTitel, S.slUntertitel) { labor = true } }
            if (intradayMoeglich) item(key = "intraday") { NavRow(intradayTitel, intradayUnter) { intraday = true } }

            item(key = "quellen") { SourcesAppendix(seitenQuellen.liste.toList()) }
            item(key = "abstand", contentType = "abstand") {
                Spacer(Modifier.height(24.dp))
            }
        }
        if (zweiSpalten) {
            // On the left chart and assessment, on the right from the metrics on; each column scrolls on its own
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = liste, contentPadding = spaltenAbstand) {
                    SpaltenScope(this, false, SPALTE_RECHTS_AB, rechteSchluessel).inhalt()
                }
                androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listeR, contentPadding = spaltenAbstand) {
                    SpaltenScope(this, true, SPALTE_RECHTS_AB, rechteSchluessel).inhalt()
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = liste, contentPadding = spaltenAbstand, content = inhalt)
        }
       }

        // Fixed action bar below the scrollable content, so charts and metrics are not covered while scrolling
        if (mitLeiste) {
            Column(Modifier.fillMaxWidth(if (zweiSpalten) 0.5f else 1f).align(if (zweiSpalten) Alignment.BottomStart else Alignment.BottomCenter)) {
                ActionRow(
                    listOfNotNull(
                        if (position != null) S.sell to 0.dp else if (type.directlyTradable) S.savingsPlan to 0.dp else null,
                        if (type.devisenHandel) S.buy to 29.dp else null,
                    ),
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                ) { knopf ->
                    // Without a position the savings plan is next to Buy again, with a position in the position row (5.92)
                    if (position != null) {
                        FloatingPill(label = S.sell, filled = false, modifier = knopf) { sheet = Side.SELL }
                    } else if (type.directlyTradable) {
                        SavingsPlanButton(enabled = !veraltet && !(extern && price <= 0) && handelKursDa, modifier = knopf) { planSheet = true }
                    }
                    // Stocks, ETFs, crypto and since 0.80 currencies; commodities and indices only via derivatives
                    if (type.devisenHandel) {
                        FloatingPill(label = S.buy, plus = true, filled = true, enabled = price > 0 && !veraltet && handelKursDa, modifier = knopf) { sheet = Side.BUY }
                    }
                }
            }
        }
      }
    }


    // Dialogs and sheets of the cards whose rows are entries of the list
    if ((aktie || etf) && (!extern || profile != null)) OpportunityDialogs(state, merker, symbol, isin, name, quote, profile, seite, usWert, euInsider, signale?.kongress, onOpenRoute)
    if (aktie && !extern) InvestorLetterDialogs(merker)
    if (aktie && !extern) LocationsSheet(state, profile?.longName?.ifBlank { null } ?: name, onOpenRoute, merker)

    if (alertSheet) AlertsSheet(state, symbol, name, onDismiss = { alertSheet = false }, direktAlarm = true)
    if (notizSheet) NoteSheet(state, symbol, name, onDismiss = { notizSheet = false })
    if (zeitraumWahl) DateRangeDialog(eigenVon, eigenBis, onDismiss = { zeitraumWahl = false }) { von, bis ->
        eigenVon = minOf(von, bis); eigenBis = maxOf(von, bis); scrub = null; zeitraumWahl = false
    }
    // From the position size: buy form with share count, stop and target (shares, stop price, target price; target 0 = none)
    var orderVorgabe by remember(symbol) { mutableStateOf<Triple<Double, Double, Double>?>(null) }
    tool?.let { t ->
        ReturnableSheet("werkzeug-" + t.name) { w ->
            StockToolSheet(state, t, symbol, name, profile, onDismiss = { tool = null }, onSteuer = { w.leave(); onOpenRoute("tax") },
                onOrder = { stueck, stopp, ziel -> orderVorgabe = Triple(stueck, stopp, ziel); sheet = Side.BUY })
        }
    }
    if (alleKennzahlen) {
        // For stocks first the further metrics in groups, then trading and master data (5.92)
        val gruppen = profile?.takeIf { aktie }?.let { p -> additionalMetrics(state, symbol, quote, p, seite, kennzahlen.third).map { (k, z) -> S.bkGroup(k) to z } }.orEmpty()
        AllMetricsSheet(
            name, gruppen + ((if (gruppen.isEmpty()) null else S.bkGroup("HANDEL")) to kennzahlen.second), kennzahlTipp, kennzahlAktion,
            { alleKennzahlen = false },
        ) { if (aktie) EmployeesCard(symbol, profile, name) }
    }
    if (labor) StrategyLabSheet(state, symbol, name, onDismiss = { labor = false })
    if (intraday) IntradaySheet(state, symbol, name, onDismiss = { intraday = false })

    if (planSheet) PlanSheet(state, symbol, name, onDismiss = { planSheet = false })

    if (eventsSheet) EventsSheet(state, symbol, name, profile, seite, onDismiss = { eventsSheet = false })
    val szenarienRueck = rememberReturnState()
    if (szenarienBlatt) ReturnableSheet("szenarien", szenarienRueck) { PortfolioToolSheet(
        state, PortfolioTool.SCENARIO, onDismiss = { szenarienBlatt = false; szenarienRueck.forgetAll() },
        onOpen = { s -> szenarienRueck.leave(); onOpenRoute(if ('/' in s) s else "instrument/$s") }, sofort = szenarienRueck.sofort,
    ) }

    if (financialsSheet) profile?.let {
        // Income statement for the Sankey diagram only on opening (5.94)
        var guv by remember(symbol) { mutableStateOf<app.tryfolio.engine.Sankey.Guv?>(null) }
        // Balance sheet and cash flow over the years (5.94), from the same annual statements as Piotroski and Altman
        var jahre by remember(symbol) { mutableStateOf<List<app.tryfolio.engine.Qualitaet.Jahr>>(emptyList()) }
        // Compact dividend (5.97) from the dividend history and the profile data
        var dividenden by remember(symbol) { mutableStateOf<List<app.tryfolio.market.MarketApi.DividendEvent>?>(null) }
        LaunchedEffect(symbol) { guv = state.incomeStatementFlow(symbol) }
        LaunchedEffect(symbol) { jahre = state.annualStatements(symbol) }
        LaunchedEffect(symbol) { dividenden = state.dividendPastPayments(symbol) }
        // [0.83] Use of capital and debt maturities (SEC, US companies)
        var kapital by remember(symbol) { mutableStateOf<app.tryfolio.engine.Kapitalverwendung.Ergebnis?>(null) }
        LaunchedEffect(symbol) { kapital = state.capitalAllocation(symbol) }
        val divWerte = remember(dividenden, it, quote?.price) {
            dividenden?.let { ev ->
                app.tryfolio.engine.DividendenUeberblick.valuesOf(
                    ev, it.dividendYield, it.payoutRatio, it.exDividendDate, it.dividendDate, quote?.price ?: 0.0,
                    jeAktieProfilEuro = it.dividendRate * amountInEuro(quote), land = app.tryfolio.engine.Alarmarten.countryOf(symbol),
                )
            }
        }
        // [0.88] Market capitalisation in the reporting currency of the SEC amounts (null if no conversion is possible: then the yield rows are missing)
        val bwBericht = kapital?.let { k -> app.tryfolio.ui.marketCapInReportCurrency(k.waehrung, it, quote, fxKurse) }
        FinancialsSheet(name, it, seite, guv = guv, jahre = jahre, dividende = divWerte, state = state, kapital = kapital, boersenwert = bwBericht,
            stueck = position?.takeIf { p -> p.position.derivative == null }?.qty,
            zusatz = {
                finHinweis?.let { h -> Text(h, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
                HistoriesCard(state, symbol, quote, it, seite); ExportRows(state, symbol, it, jahre)
            },
            onDismiss = { financialsSheet = false })
    }

    // The same sheet as in the news tab (with assessment). From the article to another security: the sheet waits and
    // comes back after returning
    openNews?.let { n ->
        ArticleSheet(state, remember(n) { app.tryfolio.engine.WertNachrichten.entryFor(n) }, onOpen = { s -> onOpenRoute("instrument/$s") }, symbole = listOf(symbol), ohneSymbol = symbol) { openNews = null }
    }

    // News item from EODHD with the already fetched text
    val eodhdRueck = rememberReturnState()
    eodhdArtikel?.let { n -> ReturnableSheet("eodhd", eodhdRueck) { NewsSheet(n, onDismiss = { eodhdArtikel = null; eodhdRueck.forgetAll() }, text = eodhdText.ifEmpty { null }, symbole = listOf(symbol), onOpenSymbol = { s -> eodhdRueck.leave(); onOpenRoute("instrument/$s") }, ohneSymbol = symbol) } }

    // Voting rights filing from Investegate with the already fetched form
    igMeldung?.let { m -> InvestegateFilingSheet(state, m, onDismiss = { igMeldung = null }) }

    sheet?.let { side ->
        TradeSheet(
            title = name,
            subtitle = typeLabel(type),
            price = state.currentBidAsk(symbol).let { if (side == Side.BUY) it.second else it.first },
            side = side,
            cash = account.frei.coerceAtLeast(0.0),
            reserviert = account.reserved,
            gebundenGeld = account.gebunden,
            ownedQty = position?.qty ?: 0.0,
            gebunden = account.boundShares(symbol),
            allowFractional = true,
            derivative = null,
            // Currencies only at market price
            allowOrders = type != app.tryfolio.data.AssetType.CURRENCY,
            marketOpen = marketOpen,
            hoursHint = hoursBasis,
            kursHinweis = app.tryfolio.engine.Quellenrang.closingPriceSource(kursQuote?.exchange)?.let { q ->
                app.tryfolio.i18n.QuellenrangTexte.t("ticket.schluss", Fmt.date((kursQuote?.marketTime ?: 0L).takeIf { it > 0 } ?: kursQuote?.updatedAt ?: 0L), q.displayOf(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE))
            }.orEmpty(),
            oeffnetUm = openingTimeTextFor(symbol, MarketHours.status(type, false)),
            einheit = app.tryfolio.engine.Runde2Logik.forexCurrency(symbol),
            kursText = { p: Double -> Fmt.exchangeRateText(symbol, p) },
            kursAlt = if (altKurs != null) app.tryfolio.i18n.Runde10cTexte.t("tk.letzter", kf.priceFor(altKurs.quote.price), dataStateText(altKurs.abgerufen)) else "",
            kursDa = { state.isQuoteCurrent(symbol) },
            onDismiss = { sheet = null; orderVorgabe = null },
            onMarket = { qty, note -> if (side == Side.BUY) state.buy(symbol, name, symbol, qty, note = note) else state.sell(symbol, qty, note) },
            onLimit = { qty, limit, type2, validity, note, trail -> state.placeOrder(symbol, name, symbol, side, type2, qty, limit, validity = validity, note = note, trailPct = trail) },
            startStueck = if (side == Side.BUY) orderVorgabe?.first ?: 0.0 else 0.0,
            stoppDanach = if (side == Side.BUY) orderVorgabe?.second ?: 0.0 else 0.0,
            zielDanach = if (side == Side.BUY) orderVorgabe?.third ?: 0.0 else 0.0,
            // With a target above the price as a linked pair, otherwise the stop alone
            onStoppDanach = { qty ->
                orderVorgabe?.let {
                    if (it.third > state.bidAsk(symbol).second) state.placeStopWithTarget(symbol, name, symbol, qty, it.second, it.third)
                    else state.placeOrder(symbol, name, symbol, Side.SELL, app.tryfolio.data.OrderType.STOP, qty, it.second)
                }
            },
            risikoWarnungen = { kurs, stueck, stopp, ziel -> state.riskWarnings(kurs, stueck, stopp, ziel).map { riskViolationText(it) } },
            atrPct = rememberAtrPercent(state, symbol),
            onStoppMitZiel = { qty, stopp, ziel, validity, note -> state.placeStopWithTarget(symbol, name, symbol, qty, stopp, ziel, validity = validity, note = note) },
            theseErlaubt = true,
            regelWarnungen = { betrag, grenze -> state.buyWarnings(symbol, betrag, grenze, hebel = false).map { thesisViolationText(it) } },
            onGekauft = { these, bruch -> state.thesisAfterBuy(symbol, these, bruch) },
            vorschauState = state, vorschauKey = symbol, vorschauSymbol = symbol,
        )
    }
}

// Date row with date badge, as shown under "Ereignisse" (events).
@Composable
fun EventRow(
    title: String, ts: Long, subtitle: String? = null, onClick: (() -> Unit)? = null,
    // Business figures against the expectation: traffic light and deviation on the right (5.92)
    ueberraschung: app.tryfolio.engine.Bewertungsblick.Ueberraschung? = null,
    // Instead of the percentage, when it says nothing (sign change, expectation near zero): difference in the currency
    unterschied: String? = null,
    // Small bell at the date: opens the security's bell sheet; filled when the bell of this kind is on
    onGlocke: (() -> Unit)? = null,
    glockeAn: Boolean = false,
) {
    EreignisZeile(title, ts, subtitle, onClick, ueberraschung, unterschied, onGlocke, glockeAn)
}

private fun spreadPct(bid: Double, ask: Double): Double =
    if (bid > 0) (ask - bid) / ((ask + bid) / 2.0) * 100.0 else 0.0

// Conversion from the trading currency to euros from euro and trading price, 0 without a price (5.97).
private fun amountInEuro(q: app.tryfolio.data.Quote?): Double =
    q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice } ?: 0.0

// ETFs without finances: distributions as a compact section below the metrics (5.97)
@Composable
private fun EtfDividend(state: AppState, symbol: String, profile: MarketApi.Profile?, kursEuro: Double, inEuro: Double, seite: SeitenWaehrung, stueck: Double?, merker: SeitenMerker) {
    // In the page's memo: when scrolling back, the section is there immediately, without refetch and without a height jump
    var events by remembered<List<MarketApi.DividendEvent>?>(merker, "etfdiv/events") { null }
    LaunchedEffect(symbol) { if (events == null) events = state.dividendPastPayments(symbol) }
    val ev = events ?: return
    val w = app.tryfolio.engine.DividendenUeberblick.valuesOf(
        ev, profile?.dividendYield ?: 0.0, 0.0, profile?.exDividendDate ?: 0L, profile?.dividendDate ?: 0L, kursEuro,
        jeAktieProfilEuro = (profile?.dividendRate ?: 0.0) * inEuro, land = app.tryfolio.engine.Alarmarten.countryOf(symbol),
    ) ?: return
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(S.finDivTitel)
        CompactDividends(w, seite, stueck)
    }
}

// Fixed slot output for the Background area (0.84 B20): iterates strictly over
// HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE, so that no later section slides ahead of an earlier one.
// Sections still loading keep their fixed place through a compact placeholder.
private fun androidx.compose.foundation.lazy.LazyListScope.backgroundSections(
    merker: SeitenMerker,
    themen: List<HintergrundThema>,
    state: AppState,
    symbol: String,
    isin: String,
    aktie: Boolean,
    usWert: Boolean,
    euInsider: Boolean,
    onOpenRoute: (String) -> Unit,
) {
    val krypto = HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen
    val sec = usWert || state.usTicker(symbol, isin) != null
    val grossaktionaer = HintergrundThema.HALTER in themen && HintergrundThema.FUEHRUNG in themen
    val gbStimmrechte = HintergrundThema.HALTER in themen && app.tryfolio.market.Investegate.ticker(symbol) != null
    val insiderModelleDa = listOf("bafin-eigen", "eu", "sec-eigen").any { merker.zustand<ListenModell?>("modell/$it") { null }.value != null }

    for (id in HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE) {
        when (id) {
            "trends" -> if (HintergrundThema.TRENDS in themen) {
                backgroundSlotOrPlaceholder(merker, id, "trends/$symbol/geladen", S.bwTopic("TRENDS"))
            }
            "kyf" -> if (HintergrundThema.FINANZIERUNG in themen) {
                backgroundSlotOrPlaceholder(merker, id, "kyf/$symbol/geladen", S.bwTopic("FINANZIERUNG"))
            }
            "kyk" -> if (HintergrundThema.KETTE in themen) {
                backgroundSlotOrPlaceholder(merker, id, "kyk/$symbol/geladen", S.bwTopic("KETTE"))
            }
            "kybtc" -> if (krypto) {
                backgroundSlotOrPlaceholder(merker, id, "kybtc/$symbol/geladen", S.bwTopic("KETTE"))
            }
            "handelnde" -> if (HintergrundThema.HANDELNDE in themen) {
                backgroundSlotOrPlaceholder(merker, id, "handelnde/$symbol/geladen", S.bwTopic("HANDELNDE"))
            }
            "ukreg" -> if (HintergrundThema.HANDELNDE in themen && aktie) listSection(merker, id)
            "bafin-eigen", "bafin-einstieg", "bafin-verkauft" -> if (HintergrundThema.FUEHRUNG in themen) listSection(merker, id)
            "eu" -> if (HintergrundThema.FUEHRUNG in themen && euInsider) {
                if (!insiderModelleDa) backgroundSlotOrPlaceholder(merker, id, "eu/$symbol/$isin/geladen", S.bwTopic("FUEHRUNG"))
                else listSection(merker, id)
            }
            "eu-einstieg", "eu-verkauft" -> if (HintergrundThema.FUEHRUNG in themen && euInsider) listSection(merker, id)
            "sec-eigen" -> if (HintergrundThema.FUEHRUNG in themen && sec) {
                if (!insiderModelleDa && (!euInsider || merker.isLoadedOrMissing("eu/$symbol/$isin/geladen"))) {
                    backgroundSlotOrPlaceholder(merker, id, "sec/$symbol/geladen", S.bwTopic("FUEHRUNG"))
                } else {
                    listSection(merker, id)
                }
            }
            "sec-einstieg", "sec-verkauft", "sec-best" -> if (HintergrundThema.FUEHRUNG in themen && sec) listSection(merker, id)
            "insider-impreis" -> if (HintergrundThema.FUEHRUNG in themen) {
                item(key = "insider-impreis", contentType = "impreis") { InsiderPricedIn(state, symbol, isin, oeffnen = onOpenRoute) }
            }
            "f144", "fnpx", "vg" -> if (HintergrundThema.FUEHRUNG in themen && sec) listSection(merker, id)
            "halter" -> if (HintergrundThema.HALTER in themen) {
                backgroundSlotOrPlaceholder(merker, id, "halter/$symbol/geladen", S.bwTopic("HALTER"))
            }
            "bafin-gross" -> if (grossaktionaer) listSection(merker, id)
            "f13" -> if (grossaktionaer && sec) listSection(merker, id)
            "etfrw" -> if (HintergrundThema.HALTER in themen) listSection(merker, id)
            "sr" -> if (gbStimmrechte) ukVotingRightsSection(merker)
            "struktur" -> if (HintergrundThema.STRUKTUR in themen) {
                backgroundSlotOrPlaceholder(merker, id, "struktur/$symbol/geladen", S.bwTopic("STRUKTUR"))
            }
            "konzern" -> if (HintergrundThema.STRUKTUR in themen) {
                backgroundSlotOrPlaceholder(merker, id, "konzern/$symbol/geladen", S.bwTopic("STRUKTUR"))
            }
            "fda-kopf" -> if (HintergrundThema.FDA in themen) fdaSections(merker)
            "fda-zul", "fda-rueck", "fda-fuss" -> Unit
            "beh" -> if (HintergrundThema.BEHOERDEN in themen) agenciesSection(merker)
            "lobby" -> if (HintergrundThema.LOBBY in themen) {
                if (merker.zustand<ListenModell?>("modell/lobby") { null }.value != null) lobbySection(merker)
                else backgroundSlotOrPlaceholder(merker, id, "lobby/geladen", S.bwTopic("LOBBY"))
            }
            "achtk-warn" -> if (aktie && usWert) {
                backgroundSlotOrPlaceholder(merker, id, "achtk/geladen", S.bwTopic("ACHTK_WARN"))
            }
            "achtk-deal" -> if (aktie && usWert) listSection(merker, id)
            "stu-kopf", "stu-bald", "stu-fertig" -> if (HintergrundThema.STUDIEN in themen) listSection(merker, id)
            "fz-kopf", "fz-rueck", "fz-unter" -> if (HintergrundThema.FAHRZEUGE in themen) listSection(merker, id)
            "pr-liste" -> if (HintergrundThema.PRODUKTE in themen) listSection(merker, id)
            "bs-link" -> if (HintergrundThema.BESCHWERDEN in themen) listSection(merker, id)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.backgroundSlotOrPlaceholder(
    merker: SeitenMerker,
    id: String,
    ladeKey: String,
    titel: String,
) {
    val modell = merker.zustand<ListenModell?>("modell/$id") { null }.value
    if (modell != null) {
        listSection(merker, id)
    } else if (!merker.isLoadedOrMissing(ladeKey)) {
        item(key = "$id-platzhalter", contentType = "platzhalter") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 8.dp)) {
                Text(titel, style = largeHeadingStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
