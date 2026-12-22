package app.tryfolio

import kotlin.math.abs
import app.tryfolio.data.Account
import app.tryfolio.data.Appearance
import app.tryfolio.data.AssetType
import app.tryfolio.data.Backup
import app.tryfolio.data.Candle
import app.tryfolio.data.CompanyInfo
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.isLong
import app.tryfolio.data.isOption
import app.tryfolio.data.Lang
import app.tryfolio.data.Metric
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Position
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Series
import app.tryfolio.data.Settings
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.Side
import app.tryfolio.data.Store
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.AlarmAktionen
import app.tryfolio.engine.AlarmBezug
import app.tryfolio.engine.AlarmEinstellung
import app.tryfolio.engine.AlarmHaken
import app.tryfolio.engine.AlarmRadar
import app.tryfolio.engine.KalenderTermine
import app.tryfolio.engine.SigmaAlarm
import app.tryfolio.engine.TerminErinnerungen
import app.tryfolio.engine.Wertglocke
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.data.Validity
import app.tryfolio.data.Valuation
import app.tryfolio.data.WatchMetric
import app.tryfolio.engine.DerivatVerlauf
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.engine.Err
import app.tryfolio.engine.Lautschrift
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.Pricing
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.engine.Ticks
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Watchlisten
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.plattform.Tresor
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.CopyRepository
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.plattform.Notifier
import app.tryfolio.market.Rss
import app.tryfolio.market.Symbols
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.abbreviatedName
import app.tryfolio.ui.positionDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

// Link between account, prices and UI: continuously revalues the portfolio, executes
// due orders and savings plans, updates factor certificates, books interest and
// dividends, checks price alerts, settles knock-outs and provides the trading functions.
class AppState(
    val store: Store,
    val market: MarketRepository,
    val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val notifier: Notifier? = null,
    // News feeds; if not specified an own one that uses the same price source.
    val news: NewsRepository = NewsRepository(MarketApi()),
    // Copytrading: filings of representatives and investors; stores its data in the app's folder.
    val copy: CopyRepository? = null,
    // Prediction Markets: Polymarket and Kalshi.
    val prognose: app.tryfolio.market.PrognoseRepository = app.tryfolio.market.PrognoseRepository(MarketApi()),
    // Translation of the Prediction Markets with DeepL.
    val uebersetzer: app.tryfolio.market.Uebersetzer = app.tryfolio.market.Uebersetzer(MarketApi(), news.kontingent, null),
) {

    // The app-wide scope for background jobs that outlast the screen (such as the stock finder).
    internal val hintergrundScope: CoroutineScope get() = scope

    // Fetch quotas of the services with an own key.
    val kontingent: app.tryfolio.market.Abrufkontingent get() = news.kontingent

    // Reddit API with an own key: posts on a security and mentions in German subreddits.
    val reddit: app.tryfolio.market.RedditApi by lazy { app.tryfolio.market.RedditApi(MarketApi(), news.kontingent) }

    // Government data on US companies: lobbying, contracts, short sales, donations, layoffs, patents.
    val behoerden: app.tryfolio.market.BehoerdenRepository by lazy { app.tryfolio.market.BehoerdenRepository(MarketApi(), news.kontingent) }

    // Open US registers per company: clinical studies, vehicle and product recalls.
    val register: app.tryfolio.market.RegisterAbruf by lazy { app.tryfolio.market.RegisterAbruf(MarketApi()) }

    // Random salt for the identifiers of related persons (Nahestehend), stored only on the device.
    private fun identifierSalt(): String {
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "kennung.salz"))
        runCatching { datei.readFrom().toString(Charsets.UTF_8).trim() }.getOrNull()?.takeIf { it.length >= 32 }?.let { return it }
        val neu = app.tryfolio.market.Nahestehend.newSalt()
        runCatching { datei.writeOut(neu.toByteArray(Charsets.UTF_8)) }
        return neu
    }

    init {
        app.tryfolio.market.Nahestehend.setSalt(identifierSalt())
        app.tryfolio.ui.PmTexte.karte.putAll(uebersetzer.knownFor())
        // Company data for the logos of all lists and remembered listings of the same stock
        app.tryfolio.ui.Logos.firmen = store.companies
        app.tryfolio.ui.Logos.konto = store.account
        app.tryfolio.ui.Logos.loadLogoFamilies()
        app.tryfolio.ui.Logos.familieSuchen = { s, n -> searchShareFamily(s, n) }
        app.tryfolio.ui.Logos.sucher = { s, n ->
            // Only for securities in the portfolio, on the watchlist, with an opened security page or loaded master data, never for every search hit
            val konto = store.account.value
            val erlaubt = konto.watchlist.contains(s) || konto.positions.any { it.symbol == s } || app.tryfolio.ui.Logos.wasLogoOpened(s) || companies.value[s] != null
            if (erlaubt) app.tryfolio.ui.LogoSuche.suchen(market, s, n, companies.value[s]) { companyInfoFor(s, n) }
            erlaubt
        }
    }

    val account: StateFlow<Account> = store.account
    // Yield curves for the government bonds of the position (0.80), set by yieldCurves()
    private val zinsStand = MutableStateFlow<app.tryfolio.engine.Marktkurven.Zinskurven?>(null)

    // Prices of the bonds in the portfolio and of today's issues, anew every minute from the yield curves
    private val anleihenKurse: StateFlow<Map<String, Quote>> = combine(
        store.account, zinsStand, market.fxKurse,
        kotlinx.coroutines.flow.flow { while (true) { emit(System.currentTimeMillis()); delay(60_000L) } },
    ) { acc, z, fx, jetzt -> app.tryfolio.engine.Anleihen.pricesOf(acc, z, fx, jetzt, I18n.lang == Lang.DE) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val anleihenZinsen: StateFlow<app.tryfolio.engine.Marktkurven.Zinskurven?> get() = zinsStand

    // Exchange prices plus bond prices
    private val kgvSperre = MutableStateFlow<Map<String, Double>>(emptyMap())
    val quotes: StateFlow<Map<String, Quote>> = combine(market.quotes, anleihenKurse, kgvSperre) { m, b, sperre ->
        val voll = if (b.isEmpty()) m else m + b
        if (sperre.isEmpty()) voll else voll.toMutableMap().also { aus ->
            for ((s, kgv) in sperre) aus[s]?.takeIf { it.peRatio != kgv }?.let { aus[s] = it.copy(peRatio = kgv) }
        }
    }.stateIn(scope, SharingStarted.Eagerly, market.quotes.value)
    val companies: StateFlow<Map<String, CompanyInfo>> = store.companies

    val settingsFlow: StateFlow<Settings> =
        settings.flow.catch { emit(Settings()) }.stateIn(scope, SharingStarted.Eagerly, Settings())

    // 5 U.S.C. 13107 (since 5.94): fetches from House, Senate and government only after the one-time confirmation
    @Volatile private var ok13107Stand = false

    init {
        // [0.86] Name terms of the loaded stocks with country and currency: Wichtig.trifft does not assign news of a company of the same name elsewhere
        scope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val gesehen = HashSet<String>()
            quotes.collect { m ->
                for ((s, q) in m) {
                    if (q.name.isBlank() || !gesehen.add(s + "|" + q.nativeCurrency + "|" + q.name)) continue
                    runCatching {
                        if (Symbols.typeOf(s) != AssetType.STOCK) return@runCatching
                        val k = app.tryfolio.engine.NewsZuordnung.isInContext(q.name, s, isinFor(s), listOf(q.nativeCurrency)) ?: return@runCatching
                        app.tryfolio.market.Wichtig.portfolioSearchTerms(listOf(q.name), emptyList()).firstOrNull()?.let { app.tryfolio.engine.NewsZuordnung.registerTerm(it, k) }
                    }
                }
            }
        }
        prognose.metaculusToken = { settingsFlow.value.keyMetaculus }
        market.setUpQuoteFallback({ settingsFlow.value.keyMassive }, news.kontingent, { settingsFlow.value.keyTiingo }, { settingsFlow.value.keyTwelveData }, { settingsFlow.value.keyFinnhub })
        app.tryfolio.market.EigeneKurse.setUp(java.io.File(store.ordner, "kursdateien"))
        // [0.86] Record daily closing prices of the securities in portfolio and watchlist locally (market/Kursspur.kt), clean up after 90 days without reference
        app.tryfolio.market.Kursspur.setUp(java.io.File(store.ordner, app.tryfolio.market.Kursspur.ORDNER))
        // [0.87] Intraday candles in the same folder (name prefix "intra-")
        app.tryfolio.market.Intradayspur.setUp(java.io.File(store.ordner, app.tryfolio.market.Kursspur.ORDNER))
        app.tryfolio.market.Kursspur.erlaubt = { s ->
            val k = app.tryfolio.market.Symbolabbild.canonicalCycleKey(s)
            account.value.let { a ->
                a.positions.any { !it.isDerivative && app.tryfolio.market.Symbolabbild.canonicalCycleKey(it.symbol) == k } ||
                    a.watchlist.any { app.tryfolio.market.Symbolabbild.canonicalCycleKey(it) == k }
            }
        }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val a = kotlinx.coroutines.withTimeoutOrNull(120_000L) { account.first { it.positions.isNotEmpty() || it.watchlist.isNotEmpty() } } ?: return@launch
            val behalten = (a.positions.map { it.symbol } + a.watchlist).map { app.tryfolio.market.Symbolabbild.canonicalCycleKey(it) }.toSet()
            runCatching { app.tryfolio.market.Kursspur.cleanUp(behalten) }
            runCatching { app.tryfolio.market.Intradayspur.cleanUp(behalten) }
        }
        app.tryfolio.market.EigeneImporte.setUp(java.io.File(store.ordner, "importe"))
        app.tryfolio.market.EtfAnbieterAbruf.ordner = java.io.File(store.ordner, "etf-anbieter")
        // [0.84] Cache logos permanently: set up the disk, clean up, fetch the logos of the lists in advance
        app.tryfolio.ui.LogoAblage.setUp(store.ordner)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.tryfolio.ui.LogoAblage.platte?.cleanUp() } }
        scope.launch {
            var zuletzt = emptyList<String>()
            account.collect { acc ->
                val s = (acc.positions.filter { !it.isDerivative }.map { it.symbol } + acc.watchlist).distinct()
                if (s != zuletzt) {
                    zuletzt = s
                    kotlinx.coroutines.delay(8_000)
                    runCatching { app.tryfolio.ui.Logos.preloadFinder(s.map { it to companies.value[it] }) }
                }
            }
        }
        copy?.freigabe13107 = { ok13107Stand }
        scope.launch { settingsFlow.collect { ok13107Stand = it.ok13107 } }
        scope.launch { settingsFlow.collect { app.tryfolio.market.Browserkennung.secKontakt = it.secKontakt } }
        // [0.81] Individual data sources turned off (page Datenquellen); the source bundle keeps priority
        scope.launch { settingsFlow.collect { app.tryfolio.engine.Quellenwahl.setTo(app.tryfolio.engine.Quellenwahl.readFrom(it.datenquellenAus)) } }
        // Consent to sources with an unofficial interface: without it these sources stay off (one truth in the settings)
        scope.launch { settingsFlow.collect { app.tryfolio.engine.Quellenwahl.setConsents(app.tryfolio.engine.Quellenwahl.readFrom(it.quellenZustimmung)) } }
        app.tryfolio.engine.Quellenwahl.zustimmungSpeichern = { neu ->
            scope.launch {
                // Whoever consents thereby turns the source on: an earlier off switch in datenquellenAus is removed
                settings.update { it.copy(
                    quellenZustimmung = app.tryfolio.engine.Quellenwahl.text(neu),
                    datenquellenAus = app.tryfolio.engine.Quellenwahl.text(app.tryfolio.engine.Quellenwahl.readFrom(it.datenquellenAus) - neu),
                ) }
                runCatching { market.refresh() }
                // Newly enabled news source (Google News): fetch headlines again right away, otherwise its tab stays empty
                if (news.stand.value.geladenAm > 0L) runCatching { loadNews(neu = true) }
            }
        }
        // Switches in the note "Quelle ist aus" go the same way as the Datenquellen page
        app.tryfolio.engine.Quellenwahl.nutzerSchalten = { k, an -> toggleDataSource(k, an) }
        scope.launch { settingsFlow.collect {
            app.tryfolio.ui.LogoAnzeige.farbig = it.logosFarbig
            app.tryfolio.ui.LogoAnzeige.rund = it.logoRund
            app.tryfolio.ui.LogoAnzeige.trennlinien = it.trennlinien
            app.tryfolio.ui.LogoAnzeige.hintergrundEntfernen = it.logoHintergrundEntfernen
        } }
    }

    // Switch per data source in Profil > Datenquellen. What the source bundle blocks cannot be turned on.
    fun toggleDataSource(schluessel: String, an: Boolean) {
        if (an && !app.tryfolio.engine.Quellenwahl.canEnable(schluessel)) return
        // Turning off withdraws the consent; turning on happens only after a confirmed note (ConsentDialog)
        if (app.tryfolio.engine.Quellenwahl.needsConsent(schluessel)) {
            app.tryfolio.engine.Quellenwahl.recordConsent(schluessel, an)
            return
        }
        scope.launch {
            settings.update { it.copy(datenquellenAus = app.tryfolio.engine.Quellenwahl.text(app.tryfolio.engine.Quellenwahl.toggledSet(app.tryfolio.engine.Quellenwahl.readFrom(it.datenquellenAus), schluessel, an))) }
            // Fetch prices and lists again immediately with the remaining sources
            runCatching { market.refresh() }
            if (an && news.stand.value.geladenAm > 0L) runCatching { loadNews(neu = true) }
        }
    }

    // The one-time note on the sources with consent has been shown
    fun markSourceNoteSeen() {
        scope.launch { settings.update { it.copy(quellenHinweisGesehen = true) } }
    }

    suspend fun confirm13107() {
        settings.update { it.copy(ok13107 = true) }
        ok13107Stand = true
        scope.launch { runCatching { copy?.investorDirectory(neu = true) } }
    }

    // Investegate (5.95): fetches only after the one-time confirmation as a private investor
    @Volatile private var okInvestegateStand = false

    init {
        scope.launch { settingsFlow.collect { okInvestegateStand = it.okInvestegate } }
    }

    fun setImportantNewsEnglish(an: Boolean) {
        scope.launch { settings.update { it.copy(newsWichtigEnglisch = an) } }
    }

    fun setImportantNewsColored(an: Boolean) {
        scope.launch { settings.update { it.copy(newsWichtigFarbig = an) } }
    }

    // Only English sources: reload afterwards, so that the headlines of the others disappear immediately.
    fun setNewsEnglishOnly(an: Boolean) {
        scope.launch {
            settings.update { it.copy(newsNurEnglisch = an) }
            runCatching { loadNews() }
        }
    }

    suspend fun confirmInvestegate() {
        settings.update { it.copy(okInvestegate = true) }
        okInvestegateStand = true
    }

    init {
        scope.launch {
            // Country, currency and trading hours: apply immediately, also for orders in the background
            settingsFlow.map { s -> listOf(s.land, s.handelszeiten, s.handelVon, s.handelBis) }.distinctUntilChanged().collect {
                val s = settingsFlow.value
                MarketHours.einstellen(s.land, s.handelszeiten, s.handelVon, s.handelBis)
                app.tryfolio.engine.Regionen.aktuell = s.land.ifBlank { app.tryfolio.engine.Regionen.DE.code }
            }
        }
        scope.launch {
            // Tax of the country including own rate, allowances in foreign currency according to the exchange rates of the display
            app.tryfolio.engine.Steuerland.fx = { w -> Fmt.perEuro(w) }
            settingsFlow.map { it.land to it.steuerSatz }.distinctUntilChanged().collect { (l, satz) ->
                app.tryfolio.engine.Steuerland.einstellen(l, satz)
            }
        }
        scope.launch {
            settingsFlow.map { it.waehrung to it.waehrungJeEuro }.distinctUntilChanged().collect { (w, kurs) ->
                if (Fmt.basis != w) { Fmt.basis = w; Fmt.basisJeEuro = 0.0 }
                if (Fmt.basisJeEuro <= 0) Fmt.basisJeEuro = market.fxKurse.value[w]?.takeIf { it > 0 } ?: kurs.takeIf { it > 0 } ?: if (w == "EUR") 1.0 else 0.0
                if (w != "EUR" && w != "USD" && kurs <= 0) runCatching { market.dollarRate() }
            }
        }
        scope.launch {
            // Fresh exchange rates: rate of the chosen currency for the display, the last one remembered for the next start
            market.fxKurse.collect { m ->
                val w = settingsFlow.value.waehrung
                val k = if (w == "EUR") 1.0 else m[w] ?: return@collect
                if (k <= 0) return@collect
                if (Fmt.basis == w && (Fmt.basisJeEuro <= 0 || abs(k / Fmt.basisJeEuro - 1) >= 0.001)) Fmt.basisJeEuro = k
                m["USD"]?.takeIf { it > 0 && Fmt.usdJeEuro <= 0 }?.let { Fmt.usdJeEuro = it }
                if (w != "EUR" && abs(settingsFlow.value.waehrungJeEuro / k - 1) > 0.002) runCatching { settings.update { it.copy(waehrungJeEuro = k) } }
            }
        }
        scope.launch {
            // [0.90] Purchase value with the exchange rate of the purchase day: load the history of the pair of the display currency (once per currency,
            // again after ten minutes on failure); until then today's rate applies as before.
            app.tryfolio.engine.KaufTagKurs.anzeige = { Fmt.kaufkursStand.let { Fmt.anzeigeWaehrung to Fmt.anzeigeJeEuro } }
            // [0.90] Bookings for sale proceeds and profit at the rate of the sale day (always the current state)
            app.tryfolio.engine.VerkaufTagKurs.quelle = { store.account.value.transactions }
            androidx.compose.runtime.snapshotFlow { Fmt.anzeigeWaehrung }.distinctUntilChanged().collectLatest { w ->
                while (w != "EUR" && !app.tryfolio.engine.KaufTagKurs.hasEntry(w)) {
                    val verlauf = runCatching { market.historyOfExchangeRate(w) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
                    if (verlauf.size >= 2) {
                        app.tryfolio.engine.KaufTagKurs.setTo(w, verlauf)
                        Fmt.kaufkursStand = app.tryfolio.engine.KaufTagKurs.stand
                    } else delay(600_000L)
                }
            }
        }
        // In init instead of start(): the widget worker (without start(), offline) thus also knows level and last dollar rate
        scope.launch {
            // Level of the display (chosen currency, dollar, euro) and last known dollar rate from the settings
            settingsFlow.map { it.anzeigeStufe to it.usdJeEuro }.distinctUntilChanged().collect { (stufe, kurs) ->
                Fmt.stufe = stufe
                if (Fmt.usdJeEuro <= 0 && kurs > 0) Fmt.usdJeEuro = kurs
            }
        }
        scope.launch {
            // Fresh dollar rate; the last one is remembered for the next start
            market.usdJeEuro.collect { k ->
                if (k > 0) {
                    // The display only jumps at a change of 0.1 %: cash page, portfolio header and "Eingezahlt" thus show the same number for minutes
                    if (Fmt.usdJeEuro <= 0 || abs(k / Fmt.usdJeEuro - 1) >= 0.001) Fmt.usdJeEuro = k
                    if (abs(settingsFlow.value.usdJeEuro - k) > 1e-4) runCatching { settings.update { it.copy(usdJeEuro = k) } }
                }
            }
        }
    }

    // ------------------------------------------------------------ Widgets

    // Page that a tap on a widget should open; the UI opens it as soon as the app is unlocked
    private val _sprungziel = MutableStateFlow<String?>(null)
    val sprungziel: StateFlow<String?> = _sprungziel.asStateFlow()

    // Only known targets (app.tryfolio.data.WidgetZiel.pruefen); everything else is discarded.
    fun jumpTo(ziel: String?) {
        app.tryfolio.data.WidgetZiel.verify(ziel)?.let { _sprungziel.value = it }
    }

    // Direct jump within the app (e.g. desktop quick search Ctrl+K).
    fun jumpToRoute(route: String) {
        if (route.isNotBlank()) _sprungziel.value = route
    }

    fun consumeJumpTarget() { _sprungziel.value = null }

    // Securities for the widget „Werte“ with the watchlist as source: the selected ones, otherwise the whole watchlist
    // (the list in the widget scrolls since 5.4).
    fun allWidgetSymbols(): List<String> {
        val wl = account.value.watchlist
        val gewaehlt = settingsFlow.value.widgetWerte.split(',').map { it.trim() }.filter { it.isNotEmpty() && it in wl }
        return gewaehlt.ifEmpty { wl }
    }

    // Single security for widgets without an own choice: the first of the watchlist, otherwise the largest stock in the portfolio.
    internal fun defaultSingleWidgetSymbol(): String =
        account.value.watchlist.firstOrNull()
            ?: account.value.positions.filter { !it.isDerivative }.maxByOrNull { it.invested }?.symbol.orEmpty()

    // Single securities that are on the home screen, and the default security (only with a single-security widget).
    private fun widgetStockSymbols(arten: Set<String> = app.tryfolio.plattform.Widgets.kindsOf()): List<String> =
        if (app.tryfolio.plattform.Widgets.ART_EINZEL !in arten) emptyList()
        else (app.tryfolio.plattform.Widgets.singleWidgetSymbols() + defaultSingleWidgetSymbol()).filter { it.isNotBlank() }.distinct().take(12)

    // For selection in the single-security widget: positions (without derivatives) and watchlist.
    fun singleWidgetChoices(): List<Pair<String, String>> {
        val acc = account.value
        val q = quotes.value
        val symbole = (acc.positions.filter { !it.isDerivative }.map { it.symbol } + acc.watchlist).distinct()
        return symbole.map { it to abbreviatedName(it, q[it]?.name ?: acc.positions.firstOrNull { p -> p.symbol == it }?.name.orEmpty()) }
    }

    // Intraday histories and expected dividends for the widgets, reloaded in the background
    @Volatile private var widgetKurven: Map<String, List<Double>> = emptyMap()
    @Volatile private var widgetKurvenAm = 0L
    @Volatile private var widgetDividenden: List<app.tryfolio.engine.PortfolioTools.ExpectedDividend>? = null
    // Prices for the widget „Märkte“, at most every five minutes
    @Volatile private var widgetMaerkte: Map<String, Quote> = emptyMap()
    @Volatile private var widgetDividendenAm = 0L
    @Volatile private var widgetDividendenBestand = ""
    // Sentiment barometer and headlines on the positions (symbol, name, news item), since 5.4
    @Volatile private var widgetStimmung: Stimmungen? = null
    // Overall sentiment for the widget (5.95): time of calculation and value, state additionally on the device
    @Volatile private var widgetGesamt: Pair<Long, Double>? = null
    // Since 0.77: worries and put/call for widgets that choose them
    @Volatile private var widgetSorgen: app.tryfolio.engine.Stimmungsbarometer.Barometer? = null
    @Volatile private var widgetPutCall: app.tryfolio.engine.WeitereQuellen.PutCall? = null
    @Volatile private var widgetNews: List<Triple<String, String, app.tryfolio.market.MarketApi.NewsItem>>? = null
    @Volatile private var widgetNewsAm = 0L
    @Volatile private var widgetNewsBestand = ""
    // Most important headlines for the news widget (5.94), new at most every 30 minutes
    @Volatile private var widgetWichtig: List<Rss.Eintrag>? = null
    @Volatile private var widgetWichtigAm = 0L
    // Category per headline of the most important ones (label in the row of the widget)
    @Volatile private var widgetWichtigKat: Map<String, app.tryfolio.engine.WichtigThemen.Kat> = emptyMap()
    // Since 0.68: headlines per content of the news widgets except NEWS_DEPOT, plus the contents when loading
    @Volatile private var widgetNewsListen: Map<String, List<Rss.Eintrag>>? = null
    @Volatile private var widgetNewsListenArten: Set<String> = emptySet()
    @Volatile private var widgetNewsEnglisch = false
    private val widgetLadeLock = kotlinx.coroutines.sync.Mutex()
    // Heatmaps of the widgets (0.68) per key with load time and holdings (portfolio, watchlist): for the day at most every
    // 30 minutes, longer periods every three hours, immediately on changed holdings
    @Volatile private var widgetHeatmaps: Map<String, Triple<Long, String, List<HeatmapWert>>> = emptyMap()

    // Holdings for the expected dividends: stocks and ETFs without derivatives, as in the dividend calendar.
    private fun widgetDividendHoldings(): List<Position> = account.value.positions.filter {
        !it.isDerivative && Symbols.typeOf(it.symbol).let { t -> t == AssetType.STOCK || t == AssetType.ETF }
    }

    // Load intraday histories (portfolio and single securities, at most every five minutes or on a new selection) and expected
    // dividends (every six hours or on changed holdings) for the widgets. With app lock nothing.
    private suspend fun loadWidgetExtras() = widgetLadeLock.withLock {
        if (store.sperre.aktiv || store.gesperrt.value) return@withLock
        val arten = app.tryfolio.plattform.Widgets.kindsOf()
        if (arten.isEmpty()) return@withLock
        val jetzt = System.currentTimeMillis()
        // Sparklines of the values widgets (0.88): the histories of the shown securities are added to those of the single securities
        val spark = if (app.tryfolio.plattform.Widgets.ART_WERTE in arten && app.tryfolio.plattform.Widgets.isSparklineOn())
            (allWidgetSymbols() + app.tryfolio.plattform.Widgets.listWidgetSymbols()).distinct().take(10) else emptyList()
        val einzel = (widgetStockSymbols(arten) + spark).distinct()
        val depot = app.tryfolio.plattform.Widgets.ART_DEPOT in arten && account.value.positions.isNotEmpty()
        // Histories of the portfolio widgets: today always, since the start of the year and since purchase only if a widget shows them
        val zeiten = if (depot) app.tryfolio.plattform.Widgets.portfolioPeriods() else emptySet()
        val depotKurven = listOfNotNull(
            WIDGET_DEPOT,
            WIDGET_DEPOT_JAHR.takeIf { app.tryfolio.data.WidgetDaten.ZEIT_JAHR in zeiten },
            WIDGET_DEPOT_KAUF.takeIf { app.tryfolio.data.WidgetDaten.ZEIT_KAUF in zeiten },
        ).takeIf { depot }.orEmpty()
        val fehlt = !widgetKurven.keys.containsAll(einzel + depotKurven)
        if ((depot || einzel.isNotEmpty()) && (jetzt - widgetKurvenAm > 5 * 60_000L || fehlt)) {
            val k = HashMap<String, List<Double>>()
            if (depot) {
                runCatching { portfolioSeries(Range.D1).candles.map { it.close } }.getOrNull()
                    ?.let { k[WIDGET_DEPOT] = app.tryfolio.data.WidgetZiel.thinOut(it) }
                if (WIDGET_DEPOT_JAHR in depotKurven) {
                    val heute = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
                    val jahrStart = heute.withDayOfYear(1)
                    val jahr = runCatching { portfolioBetween(jahrStart.toEpochDay(), heute.toEpochDay()).candles.map { it.close } }.getOrNull().orEmpty()
                        .takeIf { it.size >= 2 }
                        // Without a history of the year (too few candles): the history since the first purchase, as far as it is within the year
                        ?: runCatching {
                            val von = jahrStart.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                            portfolioSeries(Range.MAX).candles.filter { it.t >= von }.map { it.close }
                        }.getOrNull()
                    jahr?.takeIf { it.size >= 2 }?.let { k[WIDGET_DEPOT_JAHR] = app.tryfolio.data.WidgetZiel.thinOut(it) }
                }
                if (WIDGET_DEPOT_KAUF in depotKurven) {
                    runCatching { portfolioSeries(Range.MAX).candles.map { it.close } }.getOrNull()
                        ?.let { k[WIDGET_DEPOT_KAUF] = app.tryfolio.data.WidgetZiel.thinOut(it) }
                }
            }
            for (sym in einzel) {
                runCatching { market.series(sym, Range.D1).candles.map { it.close } }.getOrNull()
                    ?.let { k[sym] = app.tryfolio.data.WidgetZiel.thinOut(it) }
            }
            widgetKurven = k
            widgetKurvenAm = jetzt
        }
        if (app.tryfolio.plattform.Widgets.ART_MAERKTE in arten) {
            runCatching { market.snapshot(WIDGET_MAERKTE.map { it.first }, 5 * 60_000L) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { widgetMaerkte = it }
        }
        if (app.tryfolio.plattform.Widgets.ART_STIMMUNG in arten) {
            runCatching { marketMoods() }.getOrNull()?.let { widgetStimmung = it }
            val w = app.tryfolio.plattform.Widgets
            // Overall sentiment only if a widget shows it or if it stands in for CNN for US stocks
            if (w.isBarometerChosen(app.tryfolio.data.WidgetDaten.STIMMUNG_GESAMT) ||
                (widgetStimmung?.cnn == null && w.isBarometerChosen(app.tryfolio.data.WidgetDaten.STIMMUNG_AKTIEN))) runCatching { loadWidgetTotals() }
            // Worries and put/call only if a widget shows them (selection or "Alle"); the other barometers come from marketMoods()
            if (w.isBarometerChosen(app.tryfolio.data.WidgetDaten.STIMMUNG_SORGEN)) runCatching { worryBarometer() }.getOrNull()?.let { widgetSorgen = it }
            if (w.isBarometerChosen(app.tryfolio.data.WidgetDaten.STIMMUNG_PUTCALL)) putCall()?.let { widgetPutCall = it }
        }
        if (app.tryfolio.plattform.Widgets.ART_NEWS in arten) {
            // Headlines of the six largest positions without derivatives, at most every 30 minutes or on new holdings
            val positionen = account.value.positions.filter { !it.isDerivative && !it.isKnockedOut }.sortedByDescending { it.invested }.take(6)
            val sprache = settingsFlow.value.sprache.code
            val schluessel = positionen.joinToString("|") { it.symbol } + "|" + sprache
            if (schluessel != widgetNewsBestand || jetzt - widgetNewsAm > 30 * 60_000L || widgetNews == null) {
                // The same headlines as on the security page (Yahoo and Google), fetched staggered
                val alle = positionen.chunked(app.tryfolio.engine.WertNachrichten.symbolsPerGroup(6)).flatMap { gruppe ->
                    coroutineScope {
                        gruppe.map { p ->
                            async {
                                runCatching { newsFor(p.symbol, newsSearchName(p.symbol, p.name)) }.getOrDefault(emptyList()).map { Triple(p.symbol, abbreviatedName(p.symbol, p.name), it) }
                            }
                        }.awaitAll().flatten()
                    }
                }
                widgetNews = alle
                    .filterNot { Rss.isHeadlineOnly(it.third.link, it.third.source) || Rss.isReaderModeBlocked(it.third.link, it.third.source) }
                    .distinctBy { it.third.title.trim().lowercase() }.sortedByDescending { it.third.published }.take(20)
                widgetNewsAm = jetzt
                widgetNewsBestand = schluessel
            }
            // Most important, all headlines and own feeds (5.94, 0.68): load the feeds once, at most every
            // 30 minutes or if a widget shows a different content
            val newsArten = app.tryfolio.plattform.Widgets.newsKinds() - app.tryfolio.data.WidgetDaten.NEWS_DEPOT
            val nurEnglisch = settingsFlow.value.wichtigNurEnglisch
            if (newsArten.isNotEmpty() && (widgetNewsListen == null || newsArten != widgetNewsListenArten || nurEnglisch != widgetNewsEnglisch ||
                    jetzt - widgetWichtigAm > 30 * 60_000L)) {
                val s = settingsFlow.value
                runCatching { news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf = Rss.NUR_ANSICHT, nurEnglisch = s.nurEnglischeQuellen)) }
                // laden does not throw without network; loaded means: some source (also the cache) has delivered something
                val geladen = news.stand.value.eintraege.isNotEmpty()
                val eintraege = news.stand.value.eintraege.filter { it.zeit in 1..(jetzt + 5 * 60_000L) && jetzt - it.zeit < 2 * 86_400_000L && !Rss.isViewOnly(it) }
                val listen = HashMap<String, List<Rss.Eintrag>>()
                if (app.tryfolio.data.WidgetDaten.NEWS_WICHTIG in newsArten) {
                    // the same selection as the tab „Wichtigste“, one headline per story
                    val konto = account.value
                    val depot = app.tryfolio.market.Wichtig.portfolioSearchTerms(
                        konto.positions.map { it.name } + konto.watchlist.mapNotNull { Symbols.find(it)?.name },
                        konto.positions.map { it.symbol } + konto.watchlist,
                    )
                    // Topics alternating between categories, as in the tab (engine/WichtigThemen)
                    val themen = withContext(Dispatchers.Default) { app.tryfolio.engine.WichtigThemen.topicsOf(eintraege, depot, nurEnglisch).take(20) }
                    widgetWichtigKat = themen.associate { it.kopf.id to it.kat }
                    listen[app.tryfolio.data.WidgetDaten.NEWS_WICHTIG] = themen.map { it.kopf }
                }
                val quellen = activeNewsSources(s)
                val feeds = customNewsFeeds(s)
                for (art in newsArten) {
                    val liste = when {
                        art == app.tryfolio.data.WidgetDaten.NEWS_ALLE -> eintraege
                        art == app.tryfolio.data.WidgetDaten.NEWS_GEMERKT -> savedNews(s)
                        art.startsWith(app.tryfolio.data.WidgetDaten.NEWS_ANBIETER) ->
                            runCatching { Rss.Anbieter.valueOf(art.removePrefix(app.tryfolio.data.WidgetDaten.NEWS_ANBIETER)) }.getOrNull()
                                ?.let { a -> Rss.filter(eintraege, a, quellen.filterNot { EigenerFeed.isCustomAccess(it) }) }
                        art.startsWith(app.tryfolio.data.WidgetDaten.NEWS_FEED) ->
                            feeds.firstOrNull { app.tryfolio.data.WidgetDaten.newsFeed(it.kennung) == art }?.let { EigenerFeed.listEntries(eintraege, it, quellen) }
                        else -> null
                    } ?: continue
                    listen[art] = liste.sortedByDescending { it.zeit }.distinctBy { it.titel.trim().lowercase() }.take(20)
                }
                // Without network and without an old state try again at the next refresh
                if (geladen || eintraege.isNotEmpty()) {
                    widgetWichtig = listen[app.tryfolio.data.WidgetDaten.NEWS_WICHTIG]
                    widgetNewsListen = listen
                    widgetNewsListenArten = newsArten
                    widgetNewsEnglisch = nurEnglisch
                    widgetWichtigAm = jetzt
                }
            }
        }
        if (app.tryfolio.plattform.Widgets.ART_HEATMAP in arten) runCatching { loadWidgetHeatmaps(jetzt) }
        // Globe (stock market every 30 minutes, IMF data one day)
        if (app.tryfolio.plattform.Widgets.ART_GLOBUS in arten) runCatching { loadWidgetGlobe(jetzt) }
        // Cards of the category widgets (0.73): per kind with its own deadline, from the fetches cached anyway
        runCatching { loadWidgetCards(app.tryfolio.plattform.Widgets.cardKeys(), jetzt) }.onFailure { if (it is CancellationException) throw it }
        if (app.tryfolio.plattform.Widgets.ART_DIVIDENDEN !in arten) return@withLock
        val bestaende = widgetDividendHoldings()
        val schluessel = bestaende.joinToString("|") { "${it.key}:${it.qty}" }
        if (schluessel != widgetDividendenBestand || jetzt - widgetDividendenAm > 6 * 3_600_000L) {
            val quellen = coroutineScope {
                bestaende.map { p ->
                    async {
                        // With announced ex-date and payment date as in the dividend calendar
                        app.tryfolio.ui.dividendSource(this@AppState, p.key, abbreviatedName(p.symbol, p.name), p.symbol, p.qty)
                    }
                }.awaitAll()
            }
            widgetDividenden = app.tryfolio.engine.PortfolioTools.expectedDividends(quellen, jetzt)
            widgetDividendenAm = jetzt
            widgetDividendenBestand = schluessel
        }
    }

    // Values of the globe widget (0.69) per coloring and country (alpha-3), only for the colorings that a widget shows.
    @Volatile private var widgetGlobus: Map<String, Map<String, Double>> = emptyMap()
    @Volatile private var widgetGlobusAm = 0L

    private suspend fun loadWidgetGlobe(jetzt: Long) {
        val modi = app.tryfolio.plattform.Widgets.globeModes()
        val karte = globeMap() ?: return
        val boerse = app.tryfolio.engine.GlobusModus.BOERSE.name
        val neu = HashMap(widgetGlobus)
        fun rounded(w: Double) = kotlin.math.round(w * 100) / 100
        if (boerse in modi && (boerse !in neu || jetzt - widgetGlobusAm > 25 * 60_000L)) {
            val indizes = runCatching { globeIndices(warteDirekt = true) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyMap())
            if (indizes.isNotEmpty()) {
                neu[boerse] = indizes.mapNotNull { (a2, w) -> karte.landByA2(a2)?.let { it.a3 to rounded(w) } }.toMap()
                widgetGlobusAm = jetzt
            }
        }
        if (modi.any { it != boerse }) {
            val d = runCatching { imfData() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: storedImf()
            if (d != null) {
                val jahr = java.time.LocalDate.now().year
                for (m in listOf(app.tryfolio.engine.GlobusModus.WACHSTUM, app.tryfolio.engine.GlobusModus.AUSBLICK, app.tryfolio.engine.GlobusModus.INFLATION)) {
                    if (m.name !in modi) continue
                    neu[m.name] = karte.laender.mapNotNull { l ->
                        val z = app.tryfolio.engine.Imf.countryOf(d, l.a3, jahr)
                        val w = when (m) {
                            app.tryfolio.engine.GlobusModus.WACHSTUM -> z.wachstum
                            app.tryfolio.engine.GlobusModus.AUSBLICK -> z.ausblick
                            else -> z.inflation
                        }
                        w?.takeIf { it.isFinite() }?.let { l.a3 to rounded(it) }
                    }.toMap()
                }
            }
        }
        widgetGlobus = neu
    }

    // Heatmaps for the widgets (0.68): only sources and periods that a widget shows. A heatmap is reloaded
    // if it is older than its deadline or the holdings have changed; without an answer the old one stays. Empty is a
    // result for portfolio and watchlist, an error for market and indices.
    private suspend fun loadWidgetHeatmaps(jetzt: Long) {
        val alt = widgetHeatmaps
        val neu = HashMap<String, Triple<Long, String, List<HeatmapWert>>>()
        for ((quelle, zeitraum) in app.tryfolio.plattform.Widgets.heatmapSelection()) {
            val schluessel = app.tryfolio.data.WidgetDaten.heatmapKey(quelle, zeitraum)
            val vorher = alt[schluessel]
            // One minute of slack, so that the check every 30 minutes refreshes the daily heatmap every time
            val frist = (if (zeitraum == 0) 30 * 60_000L else 3 * 3_600_000L) - 60_000L
            val eigen = quelle == HeatmapQuelle.DEPOT || quelle == HeatmapQuelle.WATCHLIST
            val bestand = when (quelle) {
                HeatmapQuelle.DEPOT -> account.value.positions.filter { !it.isDerivative }.map { it.symbol }.distinct().sorted().joinToString(",")
                HeatmapQuelle.WATCHLIST -> account.value.watchlist.sorted().joinToString(",")
                else -> ""
            }
            if (vorher != null && vorher.second == bestand && jetzt - vorher.first < frist) { neu[schluessel] = vorher; continue }
            val tage = app.tryfolio.engine.Branchentrends.ZEITRAEUME.getOrElse(zeitraum) { 1 }
            val werte = runCatching { heatmapFor(quelle, tage) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            when {
                werte != null && (eigen || werte.isNotEmpty() || vorher == null) -> neu[schluessel] = Triple(jetzt, bestand, werte)
                vorher != null -> neu[schluessel] = vorher
            }
        }
        widgetHeatmaps = neu
    }

    // Heatmaps for WidgetDaten: shares instead of amounts (also for the portfolio), title from source and period.
    private fun widgetHeatmapData(): Map<String, app.tryfolio.data.WidgetHeatmap> = widgetHeatmaps.mapValues { (schluessel, eintrag) ->
        val quelle = schluessel.substringBefore('|')
        val zeitraum = schluessel.substringAfter('|').toIntOrNull()?.coerceIn(0, 5) ?: 0
        val werte = eintrag.third
        val summe = werte.sumOf { w -> w.gewicht.takeIf { it.isFinite() && it > 0 } ?: 0.0 }.takeIf { it > 0 } ?: 1.0
        app.tryfolio.data.WidgetHeatmap(
            titel = app.tryfolio.ui.heatmapSourceTitle(quelle) + "  " + S.rangeCaption(app.tryfolio.ui.HEATMAP_ZEITRAEUME[zeitraum]),
            kacheln = werte.map { w ->
                app.tryfolio.data.WidgetKachel(
                    // In the widget the shortest label: for number symbols the first word of the name
                    app.tryfolio.engine.HeatmapBeschriftung.candidatesFor(w.symbol, w.name).lastOrNull().orEmpty(),
                    (w.gewicht.takeIf { it.isFinite() && it > 0 } ?: 0.0) / summe, w.aenderung?.takeIf { it.isFinite() },
                    w.aenderung?.takeIf { it.isFinite() }?.let { Fmt.signedPct(it, 2) }.orEmpty(),
                    w.aenderung?.takeIf { it.isFinite() }?.let { Fmt.signedPct(it, 1) }.orEmpty(),
                )
            },
            voll = app.tryfolio.engine.HeatmapBeschriftung.VOLL_PROZENT.getOrElse(zeitraum) { 3.0 },
            ziel = app.tryfolio.data.WidgetZiel.heatmapFor(quelle, zeitraum),
            hinweis = when (quelle) {
                HeatmapQuelle.DEPOT -> S.widgetKeinePositionen
                HeatmapQuelle.WATCHLIST -> S.widgetLeer
                else -> S.heatmapLeer
            },
        )
    }

    // Content of the widgets, fully formatted; with app lock without amounts; null as long as prices are missing (otherwise 0 would be shown).
    fun buildWidgetData(): app.tryfolio.data.WidgetDaten? {
        val titel = app.tryfolio.data.WidgetDaten(
            titelDepot = S.portfolio, titelWerte = S.widgetWerte, titelBestand = S.widgetBestand, titelMover = S.widgetMover,
            titelDividenden = S.widgetDividenden, schnell = listOf(S.search, S.orders, S.maerkteTitel, S.news),
            schnellNamen = widgetQuickNames(),
            titelMaerkte = S.maerkteTitel,
        )
        if (store.sperre.aktiv || store.gesperrt.value) {
            if (store.sperre.aktiv) forgetWidgetCards()
            return titel.copy(hinweis = S.widgetGesperrt, gesperrt = true)
        }
        val s = settingsFlow.value
        val q = quotes.value
        val acc = account.value
        if (acc.positions.any { !it.isKnockedOut && (q[it.symbol]?.price ?: 0.0) <= 0 }) return null
        val v = Trading.value(acc, q, rate = (s.interestPct / 100.0).coerceIn(0.0, 0.2))
        val verdeckt = s.hideBalances
        val tag = v.dayChange
        val basis = v.securities - tag
        val pct = if (basis > 0) tag / basis * 100 else 0.0
        val kurven = widgetKurven

        // Daily change per unit as amount (since 5.4 for „Betrag statt Prozent“)
        // Index levels are points, not an amount of money (round 8b, 932): without currency sign, in the currency of the index
        fun isIndexSymbol(sym: String) = Symbols.typeOf(sym) == app.tryfolio.data.AssetType.INDEX
        fun perShareAmount(sym: String, k: Quote): String = when {
            k.prevClose <= 0 -> ""
            isIndexSymbol(sym) -> app.tryfolio.engine.Runde8bLogik.indexPoints(k.price - k.prevClose, k.price, k.nativePrice).let { (if (it > 0.004) "+" else "") + Fmt.num(it, 2) }
            else -> Fmt.signedMoney(k.price - k.prevClose)
        }
        fun widgetPriceText(sym: String, k: Quote): String =
            if (isIndexSymbol(sym)) Fmt.num(app.tryfolio.engine.Runde8bLogik.indexPoints(k.price, k.price, k.nativePrice), 2) else Fmt.price(k.price)
        val sparAn = app.tryfolio.plattform.Widgets.isSparklineOn()
        fun valueFor(sym: String): app.tryfolio.data.WidgetWert? {
            val k = q[sym]?.takeIf { it.price > 0 } ?: return null
            return app.tryfolio.data.WidgetWert(
                abbreviatedName(sym, k.name), widgetPriceText(sym, k), Fmt.signedPct(k.changePct), k.changePct >= 0,
                app.tryfolio.data.WidgetZiel.instrumentLink(sym), betrag = perShareAmount(sym, k), pct = k.changePct,
                kurve = if (sparAn) kurven[sym].orEmpty() else emptyList(),
                boersenwert = k.marketCap.takeIf { it > 0 && Symbols.typeOf(sym) == app.tryfolio.data.AssetType.STOCK }
                    ?.let { Fmt.textWithSymbol(Fmt.compact(Fmt.displayOf(it)), Fmt.symbol) }.orEmpty(),
                marke = sessionMarker(k),
            )
        }
        fun zeile(p: app.tryfolio.data.ValuedPosition, rechts: String) = app.tryfolio.data.WidgetWert(
            if (p.position.isDerivative) app.tryfolio.ui.positionDisplayName(p.position) else abbreviatedName(p.position.symbol, p.position.name), rechts,
            Fmt.signedPct(p.dayChangePct), p.dayChangePct >= 0,
            if (p.position.isDerivative) app.tryfolio.data.WidgetZiel.derivativeOf(p.key) else app.tryfolio.data.WidgetZiel.instrumentLink(p.position.symbol),
            // Per unit from the holder's perspective: for sold options with reversed sign
            betrag = if (p.prevPrice > 0) Fmt.signedMoney((p.price - p.prevPrice) * (if (p.position.verkauft) -1 else 1)) else "", pct = p.dayChangePct,
        )

        val werte = allWidgetSymbols().mapNotNull { valueFor(it) }
        // Sold options count with their negative value
        val aktiv = v.positions.filter { !it.position.isKnockedOut && it.value != 0.0 }
        val bestand = aktiv.sortedByDescending { it.value }.map { zeile(it, Fmt.price(it.price)) }
        // Top & Flop: positions with previous-day price, by daily change in percent
        val bewegt = aktiv.filter { it.prevPrice > 0 }
        val rechts: (app.tryfolio.data.ValuedPosition) -> String = { if (verdeckt) "" else Fmt.signedMoney(it.dayChange) }
        val gewinner = bewegt.filter { it.dayChangePct > 0.0 }.sortedByDescending { it.dayChangePct }.take(3).map { zeile(it, rechts(it)) }
        val verlierer = bewegt.filter { it.dayChangePct < 0.0 }.sortedBy { it.dayChangePct }.take(3).map { zeile(it, rechts(it)) }
        val einzel = widgetStockSymbols().mapNotNull { sym -> valueFor(sym)?.let { sym to it.copy(kurve = kurven[sym].orEmpty()) } }.toMap()
        // Dividends: received in the current year (bookings), expected in the next twelve months
        val zone = java.time.ZoneId.systemDefault()
        val jahr = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).year
        val erhalten = acc.transactions.filter { it.type == TxType.DIVIDEND && java.time.Instant.ofEpochMilli(it.ts).atZone(zone).year == jahr }.sumOf { it.amount }
        // Expected on the payment date and after taxes as in the dividend calendar and the trading calendar (Dividendenerwartung)
        val erwartet = widgetDividenden?.let { app.tryfolio.engine.Dividendenerwartung.forAccount(it, acc.tax, s.allowance, System.currentTimeMillis()) }
        val betrag: (Double) -> String = { if (verdeckt) "•••• " + Fmt.symbol else Fmt.money(it) }
        val divHinweis = when {
            widgetDividendHoldings().isEmpty() -> S.widgetDivKeinBestand
            erwartet == null -> S.toolLoading
            erwartet.isEmpty() -> S.widgetDivKeine
            else -> ""
        }
        return titel.copy(
            stand = S.widgetAsOf(Fmt.time(System.currentTimeMillis())),
            hinweis = if (werte.isEmpty()) S.widgetLeer else "",
            depotWert = if (verdeckt) "•••• " + Fmt.symbol else Fmt.money(v.securities),
            depotWertKurz = if (verdeckt) "•••• " + Fmt.symbol else Fmt.money(v.securities, 0),
            depotAenderung = (if (verdeckt) "" else Fmt.signedMoney(tag) + "  ") + Fmt.signedPct(pct),
            depotHoch = tag >= 0,
            werte = werte,
            depotKurve = if (acc.positions.isEmpty()) emptyList() else kurven[WIDGET_DEPOT].orEmpty(),
            bestand = bestand,
            bestandHinweis = if (bestand.isEmpty()) S.widgetKeinePositionen else "",
            einzel = einzel,
            einzelStandard = defaultSingleWidgetSymbol(),
            gewinner = gewinner,
            verlierer = verlierer,
            moverHinweis = when {
                aktiv.isEmpty() -> S.widgetKeinePositionen
                gewinner.isEmpty() && verlierer.isEmpty() -> S.widgetMoverRuhig
                else -> ""
            },
            divErhaltenText = S.widgetDivReceived(jahr),
            divErhalten = betrag(erhalten),
            divErwartetText = S.widgetDivErwartet,
            divErwartet = erwartet?.let { l -> betrag(l.sumOf { it.netto }) } ?: "–",
            divNaechste = erwartet.orEmpty().take(4).map { e ->
                app.tryfolio.data.WidgetWert("${Fmt.dayMonth(e.zahltag)}  ${e.name}", betrag(e.netto), "", true)
            },
            divHinweis = divHinweis,
            maerkte = WIDGET_MAERKTE.mapNotNull { (sym, name) ->
                val k = (widgetMaerkte[sym] ?: q[sym])?.takeIf { it.price > 0 } ?: return@mapNotNull null
                app.tryfolio.data.WidgetWert(name, widgetPriceText(sym, k), Fmt.signedPct(k.changePct), k.changePct >= 0,
                    app.tryfolio.data.WidgetZiel.instrumentLink(sym), betrag = perShareAmount(sym, k), pct = k.changePct)
            },
            depotZeitraeume = widgetPeriodReturns(aktiv, tag, pct, verdeckt, acc.positions.isNotEmpty()),
            listenWerte = app.tryfolio.plattform.Widgets.listWidgetSymbols().mapNotNull { sym -> valueFor(sym)?.let { sym to it } }.toMap(),
            titelStimmung = S.widgetStimmung,
            stimmung = widgetSentiments(),
            titelNews = S.widgetNewsTitel,
            news = widgetNews.orEmpty().map { (sym, name, n) ->
                app.tryfolio.data.WidgetNachricht(
                    n.title, listOfNotNull(name, n.published.takeIf { it > 0 }?.let { Fmt.relative(it) }).joinToString("  "),
                    app.tryfolio.data.WidgetZiel.instrumentLink(sym),
                )
            },
            newsHinweis = when {
                acc.positions.none { !it.isDerivative } -> S.widgetKeinePositionen
                widgetNews == null -> S.toolLoading
                else -> S.widgetNewsKeine
            },
            titelNewsWichtig = S.widgetNewsWichtigTitel,
            newsWichtig = widgetWichtig.orEmpty().map { e ->
                app.tryfolio.data.WidgetNachricht(
                    e.titel, listOfNotNull(
                        widgetWichtigKat[e.id]?.let { app.tryfolio.i18n.WichtigTexte.categoryOf(settingsFlow.value.sprache == Lang.DE, it) },
                        e.quelle.ifBlank { null }, e.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) },
                    ).joinToString("  "),
                    app.tryfolio.data.WidgetZiel.messageFor(e.id),
                )
            },
            newsWichtigHinweis = if (widgetWichtig == null) S.toolLoading else S.widgetNewsWichtigKeine,
            newsListen = widgetNewsListen.orEmpty().filterKeys { it != app.tryfolio.data.WidgetDaten.NEWS_WICHTIG }.mapValues { (_, l) ->
                l.map { e ->
                    app.tryfolio.data.WidgetNachricht(
                        e.titel, listOfNotNull(e.quelle.ifBlank { null }, e.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) }).joinToString("  "),
                        app.tryfolio.data.WidgetZiel.messageFor(e.id),
                    )
                }
            },
            newsListenTitel = buildMap {
                put(app.tryfolio.data.WidgetDaten.NEWS_ALLE, S.widgetNewsAlleTitel)
                put(app.tryfolio.data.WidgetDaten.NEWS_GEMERKT, S.newsProvider(Rss.Anbieter.GEMERKT))
                Rss.Anbieter.entries.forEach { put(app.tryfolio.data.WidgetDaten.newsProvider(it.name), S.newsProvider(it)) }
                customNewsFeeds().forEach { put(app.tryfolio.data.WidgetDaten.newsFeed(it.kennung), it.name) }
            },
            newsListenLaedt = S.toolLoading,
            newsListenKeine = S.widgetNewsListeKeine,
            heatmaps = widgetHeatmapData(),
            heatmapHinweis = S.toolLoading,
            globus = widgetGlobus,
            globusTitel = mapOf(
                "BOERSE" to S.globusBoerse, "WACHSTUM" to S.globusWachstum, "AUSBLICK" to S.globusAusblick, "INFLATION" to S.globusInflation,
            ),
            karten = storedWidgetCards() + accountWidgetCards() + widgetCardsFromAccount(acc, v, verdeckt, System.currentTimeMillis(), cachedDrawdown(acc), s.kategorien, q, etfLaenderEigen),
            kartenHinweis = S.trLaedt,
        )
    }

    // Label per target of the quick access (5.94).
    private fun widgetQuickNames(): Map<String, String> = mapOf(
        "search" to S.search, "orders" to S.orders, "maerkte" to S.maerkteTitel, "news" to S.news, "heatmap" to S.heatmap,
        "activity" to S.activity, "plans" to S.plans, "rueckblick" to S.rbTitel, "depotverlauf" to S.widgetSchnellVerlauf,
    )

    // Portfolio in the widget per period: today (daily change), since the start of the year (portfolio curve as in the app, without cash flows)
    // and since purchase (value of the open positions against their cost basis). Without history the annual value is missing.
    private fun widgetPeriodReturns(
        aktiv: List<app.tryfolio.data.ValuedPosition>, tag: Double, tagPct: Double, verdeckt: Boolean, mitKurve: Boolean,
    ): Map<String, app.tryfolio.data.WidgetZeitraum> {
        val kurven = widgetKurven
        fun amountFor(v: Double) = if (verdeckt) "" else Fmt.signedMoney(v)
        val m = HashMap<String, app.tryfolio.data.WidgetZeitraum>()
        m[app.tryfolio.data.WidgetDaten.ZEIT_HEUTE] = app.tryfolio.data.WidgetZeitraum(
            S.today, amountFor(tag), Fmt.signedPct(tagPct), tag >= 0, if (mitKurve) kurven[WIDGET_DEPOT].orEmpty() else emptyList(),
        )
        kurven[WIDGET_DEPOT_JAHR]?.takeIf { mitKurve && it.size >= 2 && it.first() > 0 }?.let { k ->
            val d = k.last() - k.first()
            m[app.tryfolio.data.WidgetDaten.ZEIT_JAHR] = app.tryfolio.data.WidgetZeitraum(S.widgetZeitJahr, amountFor(d), Fmt.signedPct((k.last() / k.first() - 1) * 100), d >= 0, k)
        }
        val einstand = aktiv.sumOf { it.invested }
        if (einstand > 0) {
            val d = aktiv.sumOf { it.value } - einstand
            m[app.tryfolio.data.WidgetDaten.ZEIT_KAUF] = app.tryfolio.data.WidgetZeitraum(
                S.widgetZeitKauf, amountFor(d), Fmt.signedPct(d / einstand * 100), d >= 0, kurven[WIDGET_DEPOT_KAUF].orEmpty(),
            )
        }
        return m
    }

    // Overall sentiment for the widget (5.95) on the device, the process often ends between two runs
    private val widgetGesamtDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "gesamtstimmung.txt")) }

    // Ten minutes pause between two calculation attempts, even if no value comes
    @Volatile private var widgetGesamtVersuch = 0L

    // Fetch overall sentiment for the widget (5.95): read the state from the device, recompute only if older than three hours
    private suspend fun loadWidgetTotals() {
        val jetzt = System.currentTimeMillis()
        widgetGesamt?.takeIf { jetzt - it.first < 3 * 3_600_000L }?.let { return }
        if (widgetGesamt == null) {
            // Content of the file: zeitMs;wert
            val inhalt = withContext(Dispatchers.IO) { runCatching { widgetGesamtDatei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
            val teile = inhalt?.split(';')
            val zeit = teile?.getOrNull(0)?.trim()?.toLongOrNull()
            val wert = teile?.getOrNull(1)?.trim()?.toDoubleOrNull()
            if (zeit != null && wert != null) {
                widgetGesamt = zeit to wert
                if (jetzt - zeit < 3 * 3_600_000L) return
            }
        }
        if (jetzt - widgetGesamtVersuch < 600_000L) return
        widgetGesamtVersuch = jetzt
        val geladen = runCatching { overallSentimentWithDate(mitBreite = false) }.getOrNull() ?: return
        val (stand, e) = geladen
        val altStand = widgetGesamt?.first
        // An old value gets no new time, the file then keeps its state
        if (jetzt - stand >= 3 * 3_600_000L || (altStand != null && altStand >= stand)) return
        widgetGesamt = stand to e.wert
        withContext(Dispatchers.IO) { runCatching { widgetGesamtDatei.writeOut((stand.toString() + ";" + e.wert).toByteArray(Charsets.UTF_8)) } }
    }

    // Sentiment barometer for the widget (5.95): stocks (CNN, otherwise the overall sentiment, otherwise the own index),
    // crypto (alternative.me), the overall sentiment and since 0.77 all further barometers of the app as an own selection. art chooses label and provider.
    // Values older than 24 hours are left out.
    private fun widgetSentiments(): Map<String, app.tryfolio.data.WidgetStimmung> {
        val s = widgetStimmung
        val g = widgetGesamt?.takeIf { System.currentTimeMillis() - it.first < 24 * 3_600_000L }
        val sorgen = widgetSorgen ?: s?.sorgen
        val putCall = widgetPutCall?.let { app.tryfolio.engine.Stimmungsbarometer.putCallBarometer(it) }
        if (s == null && g == null && sorgen == null && putCall == null) return emptyMap()
        fun entryFor(art: String, wert: Double, stufe: app.tryfolio.engine.Stimmungsbarometer.Stufe): app.tryfolio.data.WidgetStimmung =
            app.tryfolio.data.WidgetStimmung(S.sbTile(art), kotlin.math.round(wert).toInt().coerceIn(0, 100), S.sbLevel(stufe.ordinal), stufe.ordinal, S.sbProvider(art))
        // Kind, value and level belong together, so that barometer and overall sentiment are treated the same
        val aktien = s?.cnn?.let { Triple("cnn", it.wert, it.stufe) } ?: g?.let { Triple("gesamt", it.second, app.tryfolio.engine.Stimmungsbarometer.levelOf(it.second)) } ?: s?.aktien?.let { Triple("aktien", it.wert, it.stufe) }
        val aus = LinkedHashMap<String, app.tryfolio.data.WidgetStimmung>()
        g?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_GESAMT] = entryFor("gesamt", it.second, app.tryfolio.engine.Stimmungsbarometer.levelOf(it.second)) }
        aktien?.let { (art, wert, stufe) -> aus[app.tryfolio.data.WidgetDaten.STIMMUNG_AKTIEN] = entryFor(art, wert, stufe) }
        s?.aaii?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_AAII] = entryFor("aaii", it.barometer.wert, it.barometer.stufe) }
        s?.krypto?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_KRYPTO] = entryFor("krypto", it.wert, it.stufe) }
        s?.wsb?.takeIf { it.lage?.unklar != true }?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_WSB] = entryFor("wsb", it.barometer.wert, it.barometer.stufe) }
        sorgen?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_SORGEN] = entryFor("sorgen", it.wert, it.stufe) }
        s?.vix?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_VIX] = entryFor("vix", it.wert, it.stufe) }
        s?.sicher?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_SICHER] = entryFor("sicher", it.wert, it.stufe) }
        putCall?.let { aus[app.tryfolio.data.WidgetDaten.STIMMUNG_PUTCALL] = entryFor("putcall", it.wert, it.stufe) }
        return aus
    }

    // Securities of the widget „Märkte“ with the name shown in the widget.
    private val WIDGET_MAERKTE = listOf(
        "^GDAXI" to "DAX", "^GSPC" to "S&P 500", "^NDX" to "Nasdaq 100", "^STOXX50E" to "Euro Stoxx 50", "GC=F" to "Gold", "BTC-EUR" to "Bitcoin",
    )

    // Redraw widgets when the content is complete (also when placing a widget).
    // [0.80] As long as the app is in front, nobody sees the widgets: then draw nothing, pause() draws on leaving with the
    // newest state. Drawing all widgets (globe, cards) otherwise took computing time and memory in the middle of scrolling.
    fun pushWidgets() {
        if (!app.tryfolio.plattform.Widgets.verfuegbar) return
        if (foreground) return
        runCatching { buildWidgetData()?.let { app.tryfolio.plattform.Widgets.refreshIt(it) } }
    }

    // When placing or configuring a widget: reload intraday histories and dividends (if old) and redraw;
    // if the app is not running in the foreground, fetch the prices first too.
    fun reloadWidgets() {
        if (!app.tryfolio.plattform.Widgets.verfuegbar) return
        scope.launch {
            if (!foreground) runCatching { refreshWidgets() }
            else {
                runCatching { loadWidgetExtras() }
                pushWidgets()
            }
        }
    }

    // For the check in the background: fetch prices of the positions and widget securities, then redraw the widgets.
    suspend fun refreshWidgets() {
        if (!store.sperre.aktiv && !store.gesperrt.value) {
            market.track(account.value.positions.map { it.symbol } + allWidgetSymbols() + widgetStockSymbols() + app.tryfolio.plattform.Widgets.listWidgetSymbols())
            runCatching { market.refresh() }
            runCatching { loadWidgetExtras() }
        }
        pushWidgets()
    }

    // ------------------------------------------------------------ App lock

    // The UI is locked: at startup with a configured lock and after one minute in the background.
    private val _gesperrt = MutableStateFlow(store.sperre.aktiv || store.schluesselVerloren)
    val gesperrt: StateFlow<Boolean> = _gesperrt.asStateFlow()
    private val _sperrArt = MutableStateFlow(store.sperre.art)

    // PIN (app.tryfolio.data.Sperre.PIN) or password; null without lock.
    val sperrArt: StateFlow<String?> = _sperrArt.asStateFlow()
    @Volatile private var fehlversuche = store.sperre.fehlversuche
    @Volatile private var wartenBis = store.sperre.wartenBis
    @Volatile private var imHintergrundSeit = 0L

    // Wait this much longer (ms) before the next input is checked.
    fun lockWaitTime(): Long = (wartenBis - System.currentTimeMillis()).coerceAtLeast(0)

    // Unlock with PIN or password; null on success, otherwise the message. From the fifth failed attempt the waiting time grows.
    suspend fun unlockApp(geheimnis: String): String? {
        val warten = lockWaitTime()
        if (warten > 0) return S.lockWait((warten + 999) / 1000)
        val k = withContext(Dispatchers.Default) { runCatching { store.sperre.openResource(geheimnis) }.getOrNull() }
        if (k == null) {
            fehlversuche++
            if (fehlversuche >= 5) wartenBis = System.currentTimeMillis() + 30_000L * (1L shl minOf(fehlversuche - 5, 5))
            store.sperre.recordFailedAttempts(fehlversuche, wartenBis)
            return S.lockWrong(fehlversuche)
        }
        if (!store.unlockApp(k)) return S.sperreDatenFehlen
        fehlversuche = 0
        wartenBis = 0L
        store.sperre.recordFailedAttempts(0, 0L)
        // Read reviews again now, decrypted
        _rueckblicke.value = null
        _gesperrt.value = false
        syncTracked()
        scope.launch { runCatching { cleanUpVault() } }
        scope.launch { runCatching { flex.onAppStart() } }
        pushWidgets()
        return null
    }

    // Turn on lock: wrap the data key, then save the account encrypted.
    suspend fun setUpLock(geheimnis: String, art: String): String? {
        if (!app.tryfolio.plattform.Krypto.verfuegbar) return S.sperreNurApp
        if (store.gesperrt.value) return S.sperreDatenFehlen
        val k = store.datenschluessel ?: app.tryfolio.plattform.Krypto.randomValue(32)
        try {
            withContext(Dispatchers.Default) { store.sperre.setTo(geheimnis, art, k) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { return S.exportFailed }
        if (!store.protect(k)) {
            // Nothing was half encrypted: remove the just created lock again (it did not exist before)
            store.sperre.removeEntry()
            return app.tryfolio.i18n.Ausbau085Texte.t("sperre.einrichtenFehler")
        }
        runCatching { repackReviews() }
        _sperrArt.value = art
        pushWidgets()
        _toast.value = S.sperreEingerichtet
        return null
    }

    // Change PIN or password: only the data key is wrapped anew.
    suspend fun changeLock(alt: String, neu: String, art: String): String? {
        val k = withContext(Dispatchers.Default) { runCatching { store.sperre.openResource(alt) }.getOrNull() } ?: return S.lockWrong(0)
        try {
            withContext(Dispatchers.Default) { store.sperre.setTo(neu, art, k) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { return S.exportFailed }
        _sperrArt.value = art
        _toast.value = S.sperreGeaendert
        return null
    }

    // Write pending changes immediately (desktop when closing).
    suspend fun backUp() = store.backUp()

    // Turn off lock: first save unencrypted, then delete the lock.
    suspend fun disableLock(geheimnis: String): String? {
        withContext(Dispatchers.Default) { runCatching { store.sperre.openResource(geheimnis) }.getOrNull() } ?: return S.lockWrong(0)
        if (!store.removeProtection()) return S.sperreSchreibFehler
        runCatching { repackReviews() }
        store.sperre.removeEntry()
        _sperrArt.value = null
        pushWidgets()
        _toast.value = S.sperreAusgeschaltet
        return null
    }

    // PIN forgotten: delete encrypted data, new practice portfolio, lock off.
    suspend fun resetLock() {
        store.discardStore()
        store.sperre.removeEntry()
        _sperrArt.value = null
        fehlversuche = 0
        wartenBis = 0L
        _gesperrt.value = false
        syncTracked()
    }

    // End of setup: book initial balance in euros, remember name, country, currency and trading hours.
    fun setUp(e: app.tryfolio.ui.Einrichtung) {
        reset(e.kapitalEuro, announce = false)
        scope.launch {
            // A PIN entry in the settings is deleted here.
            // After setting up a new installation the quick guide follows once.
            settings.update {
                it.copy(
                    onboarded = true, ownerName = e.name, guidePending = true, land = e.land, waehrung = e.waehrung,
                    waehrungJeEuro = rateForCurrencyChange(it.waehrung, it.waehrungJeEuro, e.waehrung, market.fxKurse.value, erzwingeNeu = true),
                    handelszeiten = e.handelszeiten, handelVon = e.handelVon, handelBis = e.handelBis, anzeigeStufe = 0,
                )
            }
        }
    }

    // Set country, currency and trading hours (setup and profile).
    fun setRegion(land: String, waehrung: String, handelszeiten: String, von: Int, bis: Int) {
        scope.launch {
            // The own tax rate belongs to the country: a change resets it to the standard
            settings.update {
                it.copy(
                    land = land, waehrung = waehrung,
                    waehrungJeEuro = rateForCurrencyChange(it.waehrung, it.waehrungJeEuro, waehrung, market.fxKurse.value),
                    handelszeiten = handelszeiten, handelVon = von, handelBis = bis,
                    steuerSatz = if (it.land.ifBlank { "DE" } == land.ifBlank { "DE" }) it.steuerSatz else -1.0,
                )
            }
            if (waehrung != "EUR") runCatching { market.dollarRate() }
        }
    }

    // Own tax rate in percent for the income-dependent rates of the country; null = standard of the country.
    fun setTaxRate(prozent: Double?) {
        scope.launch { settings.update { it.copy(steuerSatz = prozent?.takeIf { p -> p.isFinite() && p in 0.0..100.0 } ?: -1.0) } }
    }

    // Risk-free interest rate for the valuation of warrants: the deposit rate.
    val riskFree: Double get() = (settingsFlow.value.interestPct / 100.0).coerceIn(0.0, 0.2)

    // Current prices of open bets per bet; without an entry the stored price applies.
    private val _wettKurse = MutableStateFlow<Map<String, Double>>(emptyMap())
    val wettKurse: StateFlow<Map<String, Double>> = _wettKurse.asStateFlow()

    val valuation: StateFlow<Valuation> =
        combine(store.account, quotes, market.altKurse, settingsFlow, _wettKurse) { acc, frisch, alt, s, wk ->
            // Until the fresh price is there, the stored one from the last start counts (0.80), never the cost basis. The fresh one
            // applies as soon as it has a valid price (options deliver quotes without a price on weekends).
            val q = if (alt.isEmpty()) frisch else {
                fun validated(x: app.tryfolio.data.Quote?) = x?.price?.let { it.isFinite() && it > 0 } == true
                alt.mapValues { it.value.quote } + frisch.filter { (k, f) -> validated(f) || !validated(alt[k]?.quote) }
            }
            Trading.value(acc, q, rate = (s.interestPct / 100.0).coerceIn(0.0, 0.2))
                .copy(wetten = acc.wetten.filter { it.offen }.sumOf { it.anteile * (wk[it.id] ?: it.kurs) })
        }.stateIn(scope, SharingStarted.Eagerly, Valuation())

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast

    fun clearToast() { _toast.value = null }

    // Switch the display to the next currency, in the order of the setting (Fmt.stufen; default: chosen,
    // US dollar, euro, the chosen one again). Without a rate it is loaded first; if that fails, the currency is
    // skipped.
    fun toggleCurrency() {
        scope.launch {
            val stufen = Fmt.stufen
            var n = (Fmt.stufe + 1) % stufen.size
            if (stufen[n] == "USD" && Fmt.usdJeEuro <= 0) {
                val k = runCatching { market.dollarRate() }.getOrNull()
                if (k != null) Fmt.usdJeEuro = k else { _toast.value = S.usdUnavailable; n = (n + 1) % stufen.size }
            } else if (Fmt.perEuro(stufen[n]) <= 0) {
                runCatching { market.dollarRate() }
                Fmt.kurse = market.fxKurse.value
                if (Fmt.perEuro(stufen[n]) <= 0) n = (n + 1) % stufen.size
            }
            stepCurrency(n)
        }
    }

    // Set and remember the level of the display (0 = chosen currency).
    fun stepCurrency(n: Int) {
        Fmt.stufe = n
        val kurs = Fmt.usdJeEuro
        scope.launch { settings.update { it.copy(anzeigeStufe = n, anzeigeUsd = Fmt.stufen.getOrNull(n) == "USD", usdJeEuro = if (kurs > 0) kurs else it.usdJeEuro) } }
    }

    // 5.92: currencies on tapping and all exchange rates for the display
    init {
        scope.launch {
            settingsFlow.map { it.waehrungFolge }.distinctUntilChanged().collect {
                Fmt.folge = app.tryfolio.engine.Waehrungsfolge.readFrom(it)
            }
        }
        scope.launch { market.fxKurse.collect { Fmt.kurse = it } }
    }

    // Save own sequence; the display jumps to the first level of the new sequence.
    fun setCurrencyOrder(folge: List<String>) {
        val text = app.tryfolio.engine.Waehrungsfolge.writeOut(folge)
        Fmt.folge = app.tryfolio.engine.Waehrungsfolge.readFrom(text)
        Fmt.stufe = 0
        scope.launch {
            settings.update { it.copy(waehrungFolge = text, anzeigeStufe = 0) }
            if (Fmt.stufen.any { Fmt.perEuro(it) <= 0 }) runCatching { market.dollarRate() }
        }
    }

    // New chosen currency: in an own sequence it comes to the front if missing; it is displayed immediately.
    fun setMainCurrency(waehrung: String) {
        val s = settingsFlow.value
        val folge = app.tryfolio.engine.Waehrungsfolge.withBaseCurrency(app.tryfolio.engine.Waehrungsfolge.readFrom(s.waehrungFolge), waehrung)
        val stufe = app.tryfolio.engine.Waehrungsfolge.levelsOf(folge, waehrung).indexOf(waehrung).coerceAtLeast(0)
        setRegion(s.land.ifBlank { app.tryfolio.engine.Regionen.DE.code }, waehrung, s.handelszeiten, s.handelVon, s.handelBis)
        Fmt.folge = folge
        Fmt.stufe = stufe
        scope.launch { settings.update { it.copy(waehrungFolge = app.tryfolio.engine.Waehrungsfolge.writeOut(folge), anzeigeStufe = stufe) } }
    }

    // Change country in the profile: the main currency follows the country as long as it was that of the previous country.
    fun changeCountry(neu: String) {
        val s = settingsFlow.value
        val waehrung = app.tryfolio.engine.Landwechsel.currencyOf(s.land, neu, s.waehrung)
        if (waehrung == s.waehrung) { setRegion(neu, s.waehrung, s.handelszeiten, s.handelVon, s.handelBis); return }
        val folge = app.tryfolio.engine.Waehrungsfolge.withBaseCurrency(app.tryfolio.engine.Waehrungsfolge.readFrom(s.waehrungFolge), waehrung)
        val stufe = app.tryfolio.engine.Waehrungsfolge.levelsOf(folge, waehrung).indexOf(waehrung).coerceAtLeast(0)
        setRegion(neu, waehrung, s.handelszeiten, s.handelVon, s.handelBis)
        Fmt.folge = folge
        Fmt.stufe = stufe
        scope.launch { settings.update { it.copy(waehrungFolge = app.tryfolio.engine.Waehrungsfolge.writeOut(folge), anzeigeStufe = stufe) } }
    }

    // 5.92: reinvest dividends of a position (true/false) or follow the setting (null).
    fun setReinvest(symbol: String, an: Boolean?) {
        store.update { a -> a.copy(wiederanlage = if (an == null) a.wiederanlage - symbol else a.wiederanlage + (symbol to an)) }
    }

    fun showToast(msg: String) { _toast.value = msg }

    private val started = AtomicBoolean(false)
    @Volatile private var foreground = false
    val imVordergrund: Boolean get() = foreground

    // Live stream (Finnhub): foreground and open security pages (the last opened first in the selection)
    private val stromVordergrund = MutableStateFlow(false)
    private val stromSeiten = MutableStateFlow<List<String>>(emptyList())

    fun openStreamPage(symbol: String) { stromSeiten.update { it + symbol } }
    fun closeStreamPage(symbol: String) {
        stromSeiten.update { l -> l.lastIndexOf(symbol).let { i -> if (i < 0) l else l.filterIndexed { j, _ -> j != i } } }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        // Source bundle and health counter of the data sources (since 5.92)
        app.tryfolio.market.Quellen.startUp(store.ordner, scope)
        // Remove a data bundle previously fetched from the network: the bundled files apply
        app.tryfolio.market.Daten.cleanUp(store.ordner)
        // Transcripts: only read the state on the device, importing happens only with the user's file (importTranscriptFile)
        app.tryfolio.market.TranskriptPaket.startUp(store.ordner)
        // Reverse search "In welchen ETFs": the stored state of the self-fetched positions
        app.tryfolio.market.EtfRueckwaertsAbruf.startUp(store.ordner)
        // Data maintenance: keep holdings and insiders up to date by itself (only after startup, in the foreground, at most one run
        // every 30 minutes; the waiting times per investor and security are in engine/Datenstand13f and engine/Datenstand)
        scope.launch {
            delay(app.tryfolio.engine.Datenstand.START_VERZOEGERUNG_MS * 2)
            while (isActive) {
                if (foreground) runCatching { maintainData() }
                delay(30 * 60_000L)
            }
        }
        // Last state of the forecast lists for immediate display on opening
        prognose.ordner = java.io.File(store.ordner, "prognose")
        syncTracked()
        // If the account file was not readable at startup (Store.rereadAccount), the account comes only later: then update prices, and without
        // a data key show the lock screen with its way out
        if (store.error.value == "LOAD_BLOCKED") scope.launch {
            store.error.first { it != "LOAD_BLOCKED" }
            if (store.schluesselVerloren) _gesperrt.value = true
            syncTracked()
        }
        // Live stream: only with a key, in the foreground and with visible securities (open page, portfolio, watchlist)
        scope.launch {
            combine(settingsFlow.map { it.keyFinnhub.trim() }.distinctUntilChanged(), stromVordergrund, stromSeiten, store.account) { k, v, seiten, acc ->
                Triple(k, v, app.tryfolio.market.FinnhubStrom.selectItems(seiten, acc.positions.filter { !it.isDerivative }.map { it.symbol }, acc.watchlist))
            }.collect { (k, v, abos) -> market.strom.setTo(k, v, abos) }
        }
        // Yahoo stream: only with a switch (off by default), in the foreground and with visible securities
        scope.launch {
            combine(settingsFlow.map { it.yahooStrom }.distinctUntilChanged(), stromVordergrund, stromSeiten, store.account) { an, v, seiten, acc ->
                Triple(an, v, app.tryfolio.market.YahooStrom.selectItems(seiten, acc.positions.filter { !it.isDerivative }.map { it.symbol }, acc.watchlist, { market.dataSymbol(it) }))
            }.collect { (an, v, abos) -> market.yahooStrom.setTo(an, v, abos) }
        }
        scope.launch {
            while (isActive) {
                if (foreground) runCatching { tick() }
                delay(5_000)
            }
        }
        scope.launch {
            store.account.collect { acc ->
                syncTracked()
                // Compute the largest drawdown from the curve, so that the widget knows it too
                val jetzt = System.currentTimeMillis()
                if (acc.positions.isNotEmpty() && (cachedDrawdown(acc) == null || jetzt - rueckgangAm > 30 * 60_000L) && jetzt - rueckgangVersuch > 600_000L) {
                    rueckgangVersuch = jetzt
                    scope.launch { runCatching { maxPortfolioDrawdown() } }
                }
            }
        }
        // Widgets on the home screen: the app reloads intraday histories and dividends if they are old. Drawing happens
        // only on leaving the app (pause): as long as it is in front, nobody sees the widgets, and drawing all widgets
        // (globe, cards) every 30 seconds cost so much computing time and memory that the pages stuttered when scrolling
        scope.launch {
            while (isActive) {
                if (foreground) runCatching { loadWidgetExtras() }
                delay(30_000)
            }
        }
        scope.launch { runCatching { cleanUpVault() } }
        scope.launch { runCatching { migrateKeys() }; runCatching { prefillSecContact() } }
        scope.launch { runCatching { backfillInsiders() } }
        scope.launch { runCatching { flex.onAppStart() } }
        scope.launch {
            settingsFlow.map { it.refreshSeconds }.distinctUntilChanged().collect { seconds ->
                if (foreground) market.startPolling(seconds * 1000L)
            }
        }
        // A click on a notification with a target (daily review) opens the page (desktop; Android carries the target itself)
        notifier?.beiZiel = { jumpTo(it) }
        scope.launch {
            settingsFlow.map { it.notifications }.distinctUntilChanged().collect { notifier?.enabled = it }
        }
        scope.launch {
            settingsFlow.map { app.tryfolio.engine.Mitteilungsarten.blockedChannels(it) }.distinctUntilChanged().collect { notifier?.gesperrt = it }
        }
        scope.launch {
            settingsFlow.map { it.leserWerbeSperre }.distinctUntilChanged().collect { app.tryfolio.engine.LeserWerbeSperre.aktiv = it }
        }
        scope.launch {
            settingsFlow.map { it.alarmEinst }.distinctUntilChanged().collect { AlarmHaken.einst = AlarmEinstellung.readFrom(it) }
        }
        app.tryfolio.engine.LeseHintergrundHaken.speichern = { art -> scope.launch { settings.update { it.copy(leseHintergrund = art.kennung) } } }
        scope.launch {
            settingsFlow.map { it.leseHintergrund }.distinctUntilChanged().collect { app.tryfolio.engine.LeseHintergrundHaken.wahl = app.tryfolio.engine.LeseHintergrund.readFrom(it) }
        }
        scope.launch {
            settingsFlow.map { it.sprache }.distinctUntilChanged().collect { lang ->
                I18n.lang = lang
                notifier?.refreshChannelNames()
            }
        }
        scope.launch {
            // Headlines for the card „News“ (number of new ones) and notifications: at startup and every five minutes in the foreground
            while (isActive) {
                if (foreground) runCatching { loadNews(ohneAbruf = Rss.NUR_ANSICHT); notifyNews(); notifyStockNews() }
                // Daily review in the evening
                if (foreground) runCatching { checkReview() }
                if (foreground) runCatching { checkWorldNews() }
                delay(5 * 60_000L)
            }
        }
        scope.launch {
            // Daily review at the chosen time, also in the background while the app is running
            settingsFlow.map { it.tagesrueckblick to it.rueckblickMinute }.distinctUntilChanged().collectLatest { (an, ab) ->
                if (!an) return@collectLatest
                while (true) {
                    val ziel = app.tryfolio.engine.Tagesrueckblick.nextReviewRun(System.currentTimeMillis(), ab)
                    // Wait in short steps, so that it is correct after a sleep state
                    while (System.currentTimeMillis() < ziel) delay(minOf(60_000L, ziel - System.currentTimeMillis()))
                    for (versuch in 0 until 6) {
                        runCatching { checkReview() }
                        if (app.tryfolio.engine.Tagesrueckblick.dueOnes(System.currentTimeMillis(), loadDailyReviews(), ab = ab, maerkte = reviewMarkets()) == null) break
                        delay(10 * 60_000L)
                    }
                }
            }
        }
        scope.launch {
            // Copytrading: new filings of followed representatives and investors, at startup and every six hours
            delay(20_000)
            while (isActive) {
                if (foreground) {
                    runCatching { checkCopyTrades() }
                    delay(CopyRepository.VERZEICHNIS_MS)
                } else delay(60_000L)
            }
        }
        scope.launch {
            // New version of the app: once a day; check every hour whether the query is due
            delay(30_000)
            while (isActive) {
                if (foreground) runCatching { checkForUpdate() }
                delay(60 * 60_000L)
            }
        }
        scope.launch {
            // Prediction Markets: prices and resolution of open bets, at startup and every five minutes
            delay(15_000)
            while (isActive) {
                if (foreground && store.account.value.wetten.any { it.offen }) runCatching { checkBets() }
                delay(5 * 60_000L)
            }
        }
        scope.launch {
            // Reload company data (website, logo) of the portfolio securities and the watchlist, so that even never opened
            // securities show their logo in the lists; one after another and spaced
            delay(25_000)
            val a = store.account.value
            val werte = (a.positions.map { it.symbol to it.name } + a.watchlist.map { it to (Symbols.find(it)?.name ?: it) })
                .distinctBy { it.first }.filter { (s, _) -> store.companies.value[s] == null && Symbols.typeOf(s) == AssetType.STOCK }
            for ((s, n) in werte.take(40)) {
                if (!isActive) break
                if (foreground) runCatching { companyInfoFor(s, n) }
                delay(1_500)
            }
            // Delayed German listings in the portfolio and on the watchlist: look for equivalent listings with real-time
            // prices, so that price and intraday chart do not lag a quarter of an hour behind
            val verzoegert = (a.positions.map { it.symbol to it.name } + a.watchlist.map { it to (Symbols.find(it)?.name ?: it) })
                .distinctBy { it.first }.filter { (s, _) -> app.tryfolio.market.Zweitnotiz.isDelayedSymbol(s) && Symbols.typeOf(s) == AssetType.STOCK }
            for ((s, n) in verzoegert.take(40)) {
                if (!isActive) break
                if (foreground) runCatching { findShareFamily(s, quotes.value[s]?.name?.takeIf { it.isNotBlank() } ?: n) }
            }
        }
        scope.launch {
            // Reload the ECB deposit rate once a day
            while (isActive) {
                if (foreground) runCatching { refreshEcb() }
                delay(6 * 3_600_000L)
            }
        }
    }

    // [0.88] Sync via a folder (engine/AbgleichLauf.kt): read on resume and every ten minutes, write after changes and on
    // leaving. Without a configured folder none of this does anything.
    val abgleich: app.tryfolio.engine.AbgleichLauf by lazy {
        app.tryfolio.engine.AbgleichLauf(
            AbgleichGeraetAppState(this),
            app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "abgleich.json")),
            app.tryfolio.data.PlattformTresor,
            { verweis -> app.tryfolio.plattform.AbgleichPlattform.openResource(verweis) },
        )
    }

    suspend fun writeSync() { if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar && abgleich.eingerichtet) abgleich.writeOut() }

    init {
        if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar) {
            scope.launch {
                account.collectLatest {
                    delay(20_000)
                    if (abgleich.eingerichtet) withContext(kotlinx.coroutines.NonCancellable) { runCatching { abgleich.writeOut() } }
                }
            }
            scope.launch {
                while (isActive) {
                    delay(10 * 60_000L)
                    if (foreground && abgleich.eingerichtet) runCatching { abgleich.reconcile() }
                }
            }
        }
    }

    fun resume() {
        foreground = true
        if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar) scope.launch { if (abgleich.eingerichtet) runCatching { abgleich.reconcile() } }
        stromVordergrund.value = true
        // App lock: lock again after one minute in the background (the data stays decrypted in memory)
        val weg = imHintergrundSeit
        if (store.sperre.aktiv && weg > 0 && System.currentTimeMillis() - weg > SPERRE_NACH_MS) _gesperrt.value = true
        market.startPolling(settingsFlow.value.refreshSeconds * 1000L)
        // At startup the app is not yet in the foreground when the daily loop starts
        scope.launch { runCatching { refreshEcb() } }
        // Now read again the keys that were not readable with a locked device, and take over old plain texts
        scope.launch { runCatching { settings.reloadVault(); migrateKeys() } }
    }

    fun pause() {
        foreground = false
        if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar) scope.launch { if (abgleich.eingerichtet) runCatching { abgleich.writeOut() } }
        stromVordergrund.value = false
        // Draw in the background, not in the main thread when leaving the app
        scope.launch { pushWidgets() }
        imHintergrundSeit = System.currentTimeMillis()
        market.stopPolling()
        // Store the last state of the prices immediately, so that the next start shows it
        market.onAppPause()
    }

    // Price alerts with the app closed (Android, about every 30 minutes with the news): only if alerts are
    // set, with the prices of a batch query (at most one minute old). In the foreground the ticker checks.
    suspend fun alertsInBackground() {
        if (foreground || store.gesperrt.value) return
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.notifications || s.broker.isNotBlank()) return
        val einst = AlarmEinstellung.readFrom(s.alarmEinst)
        val radar = if (einst.radarAn) account.value.watchlist.filter { !Symbols.isBondSymbol(it) } else emptyList()
        val symbole = (account.value.alerts.map { it.symbol }.filter { it.isNotBlank() } + radar).distinct()
        I18n.lang = s.sprache
        deliverQuietAlerts()
        if (symbole.isEmpty()) { checkReminders(System.currentTimeMillis(), takt = false); return }
        val q = runCatching { market.snapshot(symbole, 60_000L) }.getOrDefault(emptyMap())
        if (q.isEmpty()) { checkReminders(System.currentTimeMillis(), takt = false); return }
        val jetzt = System.currentTimeMillis()
        var vorher: Account? = null
        var nachher: Account? = null
        store.update { acc ->
            vorher = acc
            Trading.checkAlerts(acc, q, jetzt, einst).first.also { nachher = it }
        }
        val v = vorher
        val n = nachher
        if (v != null && n != null) announce(v, n)
        checkAlertKinds(jetzt, q, takt = false)
        checkRadar(jetzt, q, takt = false)
        checkReminders(jetzt, takt = false)
    }

    // Further alert types (0.76): average, volume, ex-date, insider purchase. At most every two minutes, with the
    // candles and the profile from the cache; without a notification the booking stays untouched.
    private var alarmartenZuletzt = 0L
    private val alarmartenLaeuft = java.util.concurrent.atomic.AtomicBoolean(false)
    private val insiderAlarmAbruf = ConcurrentHashMap<String, Long>()

    private suspend fun checkAlertKinds(now: Long, q: Map<String, Quote>, takt: Boolean = true) {
        val liste = account.value.alerts.filter { app.tryfolio.engine.Alarmarten.isKindAlert(it) && it.art != app.tryfolio.engine.Alarmarten.NEWS }
        if (liste.isEmpty() || q.isEmpty()) return
        if (takt && now - alarmartenZuletzt < 120_000L) return
        if (!alarmartenLaeuft.compareAndSet(false, true)) return
        try {
            alarmartenZuletzt = now
            val heute = Trading.tradingDay(now)
            val ergebnisse = HashMap<String, app.tryfolio.engine.Alarmarten.Ergebnis>()
            val einst = alertPrefs()
            for (a in liste) {
                if (app.tryfolio.engine.AlarmAktionen.isSilenced(a, einst, now)) continue
                val quote = q[a.symbol]?.takeIf { Trading.isQuoteFresh(it, now) } ?: continue
                val daten = runCatching { alertData(a, quote, now, heute) }.getOrNull() ?: continue
                ergebnisse[a.id] = app.tryfolio.engine.Alarmarten.verify(a, daten)
            }
            if (ergebnisse.isEmpty()) return
            var vorher: Account? = null
            var nachher: Account? = null
            store.update { acc ->
                vorher = acc
                Trading.reportAlertKinds(acc, ergebnisse, q, now).first.also { nachher = it }
            }
            val v = vorher
            val n = nachher
            if (v != null && n != null) announce(v, n)
        } finally {
            alarmartenLaeuft.set(false)
        }
    }

    // ------------------------------------------------------------ Radar, reminders and actions of the notification (0.88)

    private fun alertPrefs(): AlarmEinstellung = AlarmEinstellung.readFrom(settingsFlow.value.alarmEinst)

    // With the app closed, settingsFlow may still carry the state from startup: then the stored one applies
    private suspend fun freshAlertPrefs(): AlarmEinstellung =
        runCatching { AlarmEinstellung.readFrom(settings.flow.first().alarmEinst) }.getOrElse { alertPrefs() }

    private suspend fun changeAlertPrefs(f: (AlarmEinstellung) -> AlarmEinstellung) {
        settings.update { it.copy(alarmEinst = f(AlarmEinstellung.readFrom(it.alarmEinst)).encodeText()) }
    }

    private var radarZuletzt = 0L
    private val radarLaeuft = AtomicBoolean(false)

    // Radar of the watchlist: securities of the watchlist without an own sigma alert that reach the thresholds of the chosen level today.
    // First the percent threshold on the price, only for the hits candles for the usual fluctuation. Once per security and trading day.
    private suspend fun checkRadar(now: Long, q: Map<String, Quote>, takt: Boolean = true) {
        if (store.gesperrt.value || q.isEmpty()) return
        val e = freshAlertPrefs()
        if (!e.radarAn) return
        if (takt && now - radarZuletzt < 120_000L) return
        if (!radarLaeuft.compareAndSet(false, true)) return
        try {
            radarZuletzt = now
            val heute = Trading.tradingDay(now)
            val konto = account.value
            val eigene = konto.alerts.filter { it.art == app.tryfolio.engine.Alarmarten.SIGMA }.map { it.symbol }.toSet()
            val gemeldet = konto.transactions.filter { it.tag == "ALERT_RADAR" && Trading.tradingDay(it.ts) == heute }.map { it.symbol }.toSet()
            val kandidaten = konto.watchlist.distinct().filter { it !in eigene && it !in gemeldet && !Symbols.isBondSymbol(it) && !e.isResting(it, now) }.mapNotNull { sym ->
                val k = q[sym]?.takeIf {
                    Trading.isQuoteFresh(it, now) && it.prevClose > 0 && it.marketTime > 0 && Trading.tradingDay(it.marketTime) == heute
                } ?: return@mapNotNull null
                AlarmRadar.Kandidat(sym, app.tryfolio.ui.abbreviatedName(sym, k.name), k.changePct, k.price)
            }
            val treffer = AlarmRadar.prefilter(kandidaten, e.radarStufe).mapNotNull { k ->
                val schluesse = runCatching { market.candles(k.symbol, Range.Y1) }.getOrDefault(emptyList())
                    .filter { Trading.tradingDay(it.t) < heute }.map { it.close }
                AlarmRadar.matchFor(k, SigmaAlarm.dispersionOf(schluesse), e.radarStufe)
            }
            if (treffer.isEmpty()) return
            val buchungen = treffer.map { t ->
                Transaction(
                    id = Trading.newId("alert", now), ts = now, type = TxType.ALERT, title = t.name, symbol = t.symbol, price = t.kurs,
                    extra = t.aenderungPct, tag = "ALERT_RADAR",
                    subtitle = String.format(java.util.Locale.ROOT, "%.1f", t.vielfaches),
                )
            }
            var vorher: Account? = null
            var nachher: Account? = null
            store.update { acc ->
                vorher = acc
                Trading.bookNotifications(acc, buchungen).also { nachher = it }
            }
            val v = vorher
            val n = nachher
            if (v != null && n != null) announce(v, n)
        } finally {
            radarLaeuft.set(false)
        }
    }

    private var erinnerungZuletzt = 0L
    private val erinnerungLaeuft = AtomicBoolean(false)

    // Reminders of IPOs (pricing today, from 100 million dollars) and macro dates (Fed, ECB, US inflation) at the
    // chosen time. Every reminder comes once; AlarmEinstellung.erinnert remembers keys.
    private suspend fun checkReminders(now: Long, takt: Boolean = true) {
        if (store.gesperrt.value) return
        val e = freshAlertPrefs()
        if (!e.ipoErinnerung && !e.makroErinnerung) return
        if (takt && now - erinnerungZuletzt < 10 * 60_000L) return
        if (!erinnerungLaeuft.compareAndSet(false, true)) return
        try {
            erinnerungZuletzt = now
            val lokal = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
            val minute = lokal.hour * 60 + lokal.minute
            val heute = lokal.toLocalDate()
            val deu = I18n.lang == Lang.DE
            val buchungen = ArrayList<Transaction>()
            val schluessel = ArrayList<String>()
            for (m in TerminErinnerungen.macroOf(KalenderTermine.MAKRO, heute, now, minute, e)) {
                schluessel += m.schluessel
                buchungen += Transaction(
                    id = Trading.newId("alert", now), ts = now, type = TxType.ALERT, tag = "ALERT_MAKRO",
                    title = AlarmRadar0812Texte.text(deu, "makro." + m.art.name.lowercase()),
                    subtitle = m.zeitpunkt?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime().toString().take(5) }.orEmpty(),
                )
            }
            if (e.ipoErinnerung && minute >= e.erinnerungMin) {
                val angebote = app.tryfolio.market.rethrowCancellation { ipoCalendar() }.getOrNull().orEmpty()
                for (i in TerminErinnerungen.upcomingIpos(angebote, heute.toEpochDay(), minute, e)) {
                    schluessel += i.schluessel
                    buchungen += Transaction(
                        id = Trading.newId("alert", now), ts = now, type = TxType.ALERT, tag = "ALERT_IPO", symbol = i.angebot.symbol.orEmpty(),
                        title = i.angebot.name, subtitle = i.angebot.preis.orEmpty(),
                    )
                }
            }
            if (buchungen.isEmpty()) return
            changeAlertPrefs { x -> schluessel.fold(x) { a, k -> a.markReminded(k) } }
            var vorher: Account? = null
            var nachher: Account? = null
            store.update { acc ->
                vorher = acc
                Trading.bookNotifications(acc, buchungen).also { nachher = it }
            }
            val v = vorher
            val n = nachher
            if (v != null && n != null) announce(v, n)
        } finally {
            erinnerungLaeuft.set(false)
        }
    }

    // Actions of the notification (Android): snooze security for two hours, mute, pause type, re-arm price alert
    suspend fun snoozeAlert(symbol: String, minuten: Int = AlarmEinstellung.ZURUECK_MIN) =
        changeAlertPrefs { it.snoozed(symbol, System.currentTimeMillis(), minuten) }

    suspend fun muteAlert(symbol: String) = changeAlertPrefs { it.silenced(symbol, System.currentTimeMillis()) }

    suspend fun unmuteAlert(symbol: String) = changeAlertPrefs { it.unmuted(symbol) }

    fun pauseAlert(symbol: String, art: String, pause: Boolean) {
        store.update { it.copy(alerts = AlarmAktionen.pauseAlerts(it.alerts, symbol, art, pause)) }
    }

    // New price alert 5 percent further in the reported direction; false if it already exists
    fun rearmLevel(symbol: String, name: String, marke: Double, ueber: Boolean): Boolean {
        if (symbol.isBlank() || !marke.isFinite() || marke <= 0) return false
        val neu = AlarmAktionen.newAlertLevel(marke, ueber)
        val now = System.currentTimeMillis()
        val kurs = quotes.value[symbol]?.price ?: 0.0
        var gesetzt = false
        store.update { acc ->
            if (acc.alerts.any { it.symbol == symbol && it.art.isEmpty() && it.tagesProzent <= 0 && kotlin.math.abs(it.target - neu) < 1e-9 }) acc
            else {
                gesetzt = true
                // The reported, triggered mark is absorbed into the new one
                val rest = acc.alerts.filterNot { it.symbol == symbol && it.art.isEmpty() && it.tagesProzent <= 0 && it.ausgeloestAm > 0L && kotlin.math.abs(it.target - marke) < 1e-9 }
                acc.copy(alerts = rest + PriceAlert(Trading.newId("alert", now), symbol, name, neu, above = ueber, createdAt = now, referencePrice = kurs))
            }
        }
        return gesetzt
    }

    // Re-arm a triggered price mark (sheet of the bell); false if the price is already beyond the mark, because then
    // it would report again immediately (the sheet says so below the marks)
    fun armLevel(id: String): Boolean {
        val a = account.value.alerts.firstOrNull { it.id == id && it.ausgeloestAm > 0L } ?: return false
        val kurs = quotes.value[a.symbol]?.price ?: 0.0
        if (kurs > 0 && (if (a.above) kurs >= a.target else kurs <= a.target)) return false
        val now = System.currentTimeMillis()
        store.update { acc -> acc.copy(alerts = acc.alerts.map { if (it.id == id) it.copy(ausgeloestAm = 0L, createdAt = now, referencePrice = kurs) else it }) }
        return true
    }

    // „Auch in der Ruhezeit melden“ for all alerts of a security
    fun setTimeCritical(symbol: String, an: Boolean) {
        store.update { it.copy(alerts = AlarmAktionen.setTimeCritical(it.alerts, symbol, an)) }
    }

    // Set the threshold of the unusual move of a security to a level (turns the type on if missing)
    fun setSigmaLevel(symbol: String, name: String, stufe: SigmaAlarm.Stufe) {
        if (symbol.isBlank()) return
        val now = System.currentTimeMillis()
        val kurs = quotes.value[symbol]?.price ?: 0.0
        store.update { acc ->
            val da = acc.alerts.any { it.symbol == symbol && it.art == app.tryfolio.engine.Alarmarten.SIGMA }
            if (da) acc.copy(alerts = acc.alerts.map {
                if (it.symbol == symbol && it.art == app.tryfolio.engine.Alarmarten.SIGMA) it.copy(tagesProzent = stufe.prozent, sigma = stufe.sigma) else it
            })
            else acc.copy(alerts = acc.alerts + PriceAlert(
                Trading.newId("alert", now), symbol, name, 0.0, above = true, createdAt = now, referencePrice = kurs,
                art = app.tryfolio.engine.Alarmarten.SIGMA, tagesProzent = stufe.prozent, sigma = stufe.sigma,
                zeitkritisch = AlarmAktionen.isTimeCritical(acc.alerts, symbol),
            ))
        }
    }

    // Cool-down time (minutes, 0 = once per day) of the daily move or unusual move of a security
    fun setCooldown(symbol: String, art: String, minuten: Int) {
        store.update { acc ->
            acc.copy(alerts = acc.alerts.map {
                if (it.symbol == symbol && Wertglocke.kindOf(it) == art && it.abkuehlMin != minuten) it.copy(abkuehlMin = minuten) else it
            })
        }
    }

    // Reference of an alert notification for channel and actions (Android)
    private fun alertReferenceFor(t: Transaction): AlarmBezug? {
        if (t.symbol.isBlank()) return null
        val art = AlarmAktionen.kindForTag(t.tag)
        val alarme = account.value.alerts
        val hat = art == AlarmAktionen.RADAR || alarme.any { it.symbol == t.symbol && Wertglocke.kindOf(it) == art }
        val aktionen = if (AlarmHaken.verfuegbar) AlarmAktionen.alertActions(art).filter { it != AlarmAktionen.Aktion.PAUSE || hat } else emptyList()
        return AlarmBezug(t.symbol, t.title, art, t.extra, t.tag == "ALERT_ABOVE", AlarmAktionen.isTimeCritical(alarme, t.symbol), aktionen)
    }

    // Notification on radar, unusual move, IPO and macro date
    private fun customNotification(n: Notifier, t: Transaction) {
        val deu = I18n.lang == Lang.DE
        val text = AlarmRadar0812Texte.bookingText(deu, t.tag, Fmt.signedPct(t.extra), t.subtitle, Fmt.priceEuro(t.price)).orEmpty()
        when (t.tag) {
            "ALERT_SIGMA", "ALERT_RADAR" -> n.notify(Notifier.CHANNEL_ALERTS, t.title, text, ziel = app.tryfolio.data.WidgetZiel.instrumentLink(t.symbol), alarm = alertReferenceFor(t))
            "ALERT_IPO" -> n.notify(Notifier.CHANNEL_ALERTS, t.title, text, ziel = "discover/ipos")
            else -> n.notify(Notifier.CHANNEL_ALERTS, t.title, text, ziel = "discover/economy")
        }
    }

    // Fetches for analysts and 8-K warning signs: after an attempt (also a failed one) again in 30 minutes at the earliest
    private val artAbruf = ConcurrentHashMap<String, Long>()

    private fun isFetchAllowed(a: PriceAlert, now: Long): Boolean {
        val k = a.art + "|" + a.symbol
        if (now - (artAbruf[k] ?: 0L) < 30 * 60_000L) return false
        artAbruf[k] = now
        return true
    }

    private suspend fun alertData(a: PriceAlert, quote: Quote, now: Long, heute: Long): app.tryfolio.engine.Alarmarten.Daten {
        var schnitt: Double? = null
        var normal: Double? = null
        var exTag: Long? = null
        var insider = emptyList<app.tryfolio.market.SecInsider.Geschaeft>()
        var quartalTag: Long? = null
        var analyst: List<app.tryfolio.engine.Analystenbilanz.Urteil>? = null
        var achtK: List<String>? = null
        var regelLage: app.tryfolio.engine.RegelGlocke.Lage? = null
        var streuung: Double? = null
        // Rule of the strategy test: at most once per trading day and security, from the cached daily candles
        // (up to ten years); today's candle does not count yet
        if (app.tryfolio.engine.RegelGlocke.isKindAlert(a.art) && a.gemeldetAm != heute && isFetchAllowed(a, now)) {
            app.tryfolio.engine.RegelGlocke.ruleOf(a.art)?.let { r ->
                val kerzen = dailyCloses(a.symbol).filter { Trading.tradingDay(it.t) < heute }
                regelLage = withContext(Dispatchers.Default) { app.tryfolio.engine.RegelGlocke.situationOf(kerzen, r) }
            }
        }
        // Keyword alert of the full-text alarm: one request per keyword and trading day
        var volltext: List<app.tryfolio.market.Volltextwecker.Treffer>? = null
        if (app.tryfolio.market.Volltextwecker.isKindAlert(a.art) && a.gemeldetAm != heute && isFetchAllowed(a, now)) {
            volltext = fullTextHits(a)
        }
        when (a.art) {
            app.tryfolio.engine.Alarmarten.SCHNITT, app.tryfolio.engine.Alarmarten.VOLUMEN -> {
                // Completed days: today's candle does not count yet
                val kerzen = market.candles(a.symbol, Range.Y1).filter { Trading.tradingDay(it.t) < heute }
                schnitt = app.tryfolio.engine.Alarmarten.averageFor(kerzen.map { it.close })
                normal = app.tryfolio.engine.Alarmarten.normalVolume(kerzen)
            }
            // Unusual move: usual daily fluctuation from the completed daily candles of the last year
            app.tryfolio.engine.Alarmarten.SIGMA ->
                streuung = SigmaAlarm.dispersionOf(market.candles(a.symbol, Range.Y1).filter { Trading.tradingDay(it.t) < heute }.map { it.close })
            app.tryfolio.engine.Alarmarten.EXDIV ->
                exTag = profileFor(a.symbol)?.exDividendDate?.takeIf { it > 0 }?.let { it / 86_400_000L }
            app.tryfolio.engine.Alarmarten.INSIDER, app.tryfolio.engine.Alarmarten.INSIDER_VK -> {
                if (settingsFlow.value.secKontakt.isNotBlank() && now - (insiderAlarmAbruf[a.symbol] ?: 0L) > 30 * 60_000L) {
                    insiderAlarmAbruf[a.symbol] = now
                    runCatching { loadSecInsiders(symbol = a.symbol) }
                }
                insider = _sec.value?.geschaefte.orEmpty()
            }
            // Quarterly figures: date from the profile in the cache, like the ex-date
            app.tryfolio.engine.Alarmarten.QUARTAL ->
                quartalTag = profileFor(a.symbol)?.earningsDate?.takeIf { it > 0 }?.let { it / 86_400_000L }
            // Analyst ratings and 8-K warning signs: at most once per trading day and security (gemeldetAm is the day of the
            // last check), the fetches additionally have their own caches
            app.tryfolio.engine.Alarmarten.ANALYST -> if (a.gemeldetAm != heute && isFetchAllowed(a, now)) {
                analyst = runCatching { market.analystSituation(a.symbol) }.getOrNull()?.urteile
            }
            app.tryfolio.engine.Alarmarten.ACHTK -> if (a.gemeldetAm != heute && isFetchAllowed(a, now)) {
                val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt)
                if (kennung != null && app.tryfolio.ui.isUsStock(a.symbol, quote.nativeCurrency)) {
                    val cik = _sec.value?.geschaefte?.firstOrNull { it.k.equals(a.symbol, true) }?.c?.ifBlank { null }
                    achtK = runCatching { app.tryfolio.market.AchtKAbruf.loadFrom(a.symbol, kennung, cik, java.time.LocalDate.now(java.time.ZoneOffset.UTC)) }.getOrNull()
                        ?.warnzeichen?.filter { app.tryfolio.market.AchtK.countsMetric(it) && !it.art.neu }?.map { it.tag + "|" + it.accession }
                }
            }
        }
        return app.tryfolio.engine.Alarmarten.Daten(
            kurs = quote.price, volumen = quote.volume, schnitt50 = schnitt, normalVolumen = normal, exTag = exTag, insider = insider,
            heute = heute, land = app.tryfolio.engine.Alarmarten.countryOf(a.symbol),
            aktuell = quote.marketTime > 0 && Trading.tradingDay(quote.marketTime) == heute,
            hoch52 = quote.weekHigh52, tief52 = quote.weekLow52, tagesHoch = quote.dayHigh, tagesTief = quote.dayLow,
            quartalTag = quartalTag, analyst = analyst, achtK = achtK, regelLage = regelLage, volltext = volltext, jetzt = now,
            streuung = streuung, aenderungPct = quote.changePct, erinnerungMin = alertPrefs().erinnerungMin,
        )
    }

    private fun syncTracked() {
        val acc = account.value
        val symbols = buildSet {
            addAll(acc.positions.map { it.symbol })
            addAll(acc.watchlist)
            addAll(acc.hebelAlle.map { it.underlying })
            addAll(acc.orders.filter { it.status == OrderStatus.OPEN }.map { it.symbol })
            addAll(acc.plans.map { it.symbol })
            addAll(acc.alerts.map { it.symbol })
            addAll(anderePlanSymbole)
            addAll(Symbols.defaultWatchlist)
        }
        market.track(symbols)
    }

    // ------------------------------------------------------------ ECB rate

    suspend fun refreshEcb(force: Boolean = false) {
        val s = settingsFlow.value
        if (!force && s.ecbBps > 0 && System.currentTimeMillis() - s.ecbFetchedAt < 20 * 3_600_000L) return
        val r = market.ecbRate() ?: return
        val bps = kotlin.math.round(r.ratePct * 100).toInt()
        settings.update { it.copy(ecbBps = bps, ecbFetchedAt = System.currentTimeMillis(), ecbSince = r.since) }
    }

    // ------------------------------------------------------------ Ticker

    private val dividendCache = ConcurrentHashMap<String, Pair<Long, List<MarketApi.DividendEvent>>>()

    // Time of the last fetch of the yield curves for bonds in the portfolio
    @Volatile private var anleihenAbruf = 0L

    // [3011] Savings plans of the inactive portfolios: last run and their symbols (for the prices)
    @Volatile private var andereDepotsAbruf = 0L
    @Volatile private var anderePlanSymbole: Set<String> = emptySet()

    // Runs every few seconds: orders, knock-outs, savings plans, interest, dividends, alerts, history.
    private suspend fun tick() {
        // Encrypted and not yet unlocked: book nothing, count nothing further
        if (store.gesperrt.value) return
        // As long as broker is filled (cleanup at startup still open), the practice portfolio does not book.
        if (settingsFlow.value.broker.isNotBlank()) return
        val q = quotes.value
        if (q.isEmpty()) return
        // The kind of a security (stock, fund) comes from the catalog; orders and sales need it from the beginning.
        if (app.tryfolio.market.Catalog.loaded() == null) withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }
        val now = System.currentTimeMillis()
        val s = settingsFlow.value
        val today = now / 86_400_000L
        val sp = Trading.Spread(s.spreadStockBps.toDouble(), s.spreadDerivativeBps.toDouble())
        val rate = riskFree
        val dividends = collectDividends(now)
        val splits = collectSplits(now)
        // Daily closes for days without a running app (factor day change, knock-out, expiry of warrants)
        val schluesse = Trading.neededCloses(account.value, now).associateWith { dailyCloses(it) }.filterValues { it.isNotEmpty() }
        // After a pause, replay the missed time with candles. Without a fresh price (no network) this waits, and the
        // ticker books neither deposit nor orders nor savings plans meanwhile.
        val netz = q.values.any { !Symbols.isBondSymbol(it.symbol) && Trading.isQuoteFresh(it, now) }
        val pause = app.tryfolio.engine.Nachholen.isNeeded(account.value, now)
        val nachhol = if (pause && netz) catchUpData(account.value, now, q) else null
        val wartet = pause && !netz

        // Load yield curves of the bonds in the portfolio and refresh every six hours (yieldCurves() itself holds 24 hours)
        if (app.tryfolio.engine.Anleihen.hasBonds(account.value) && (zinsStand.value == null || now - anleihenAbruf > 6 * 3_600_000L)) {
            anleihenAbruf = now
            scope.launch { runCatching { yieldCurves() } }
        }

        val before = account.value
        store.update { acc ->
            val lastDay = acc.lastMaintainDay.takeIf { it > 0 } ?: s.lastMaintainDay
            val lastInterest = acc.lastInterestDay.takeIf { it > 0 } ?: s.lastInterestDay
            var a = acc
            for ((sym, liste) in splits) for (sp in liste) {
                a = app.tryfolio.engine.Splits.applyTo(a, sym, q[sym]?.name ?: sym, sp, Trading.newId("tx", now))
            }
            a = Trading.redetermineAssetType(a)
            // Before maintain: leveraged products still carry the state of the last run
            if (nachhol != null && a.letzterLauf == nachhol.seit) {
                a = app.tryfolio.engine.Nachholen.executePlan(a, nachhol.seit, now, nachhol.reihen, sp, s.allowance, rate, nachhol.fx, kostenbasis = s.kostenbasisMethode)
            }
            a = Trading.maintain(a, q, now, lastDay in 1 until today, allowance = s.allowance, rate = rate, schluesse = schluesse, spread = sp, kostenbasis = s.kostenbasisMethode)
            // Knock-out of observed leveraged products (0.84)
            a = Watchlisten.maintainLeverageProducts(a, q, now)
            // Expired warrants stay on the list with a note for a few trading days, then they go
            a = Watchlisten.removeExpired(a, now)
            // Coupons and redemptions of government bonds
            a = app.tryfolio.engine.Anleihen.rollForward(a, now, market.fxKurse.value, s.allowance)
            // Open CFDs from old states (CFDs no longer exist) are closed out
            a = app.tryfolio.engine.Cfd.settleCfds(a, q, now)
            if (!wartet) {
                // Monthly deposit before orders and savings plans, so that the money is available on the same day
                a = app.tryfolio.engine.Einzahlplaene.executePlan(a, now)
                a = Trading.runOrders(a, q, now, sp, allowance = s.allowance, rate = rate, kostenbasis = s.kostenbasisMethode)
                a = Trading.runPlans(a, q, now, sp)
            }
            if (lastInterest in 1 until today) {
                a = Trading.accrueInterest(a, s.interestPct, (today - lastInterest).toInt())
                // Credit on the first run in a new month
                if (monthKey(lastInterest * 86_400_000L) < monthKey(now)) {
                    a = Trading.creditInterest(a, s.interestPct, now, s.allowance)
                }
            }
            if (dividends.isNotEmpty()) a = Trading.bookDividends(a, dividends, now, s.allowance, wiederanlageGlobal = s.divWiederanlage)
            a = Trading.reinvestDividends(a, q, now, sp, s.divWiederanlage)
            val (withAlerts, _) = Trading.checkAlerts(a, q, now, alertPrefs())
            a = Trading.backfillWatchMeta(withAlerts, q, now)
            // Save marker and balance together, so that no interest is booked twice after a restart.
            a = a.copy(lastMaintainDay = today, lastInterestDay = today)
            // Last run with fresh prices, remembered at most once per minute
            if (a.letzterLauf == 0L || (netz && now - a.letzterLauf >= 60_000L)) a = a.copy(letzterLauf = now)
            val hasAllQuotes = a.positions.all { p -> p.isKnockedOut || Trading.isQuoteFresh(q[p.symbol], now) }
            if (hasAllQuotes) a = Trading.snapshot(a, Trading.value(a, q, now, rate).total, now)
            a
        }
        // [3011] Savings plans of the other portfolios, at most once per minute; their prices are fetched by syncTracked via the remembered symbols
        if (!wartet && now - andereDepotsAbruf >= 60_000L) {
            andereDepotsAbruf = now
            // The monthly deposit runs before the savings plans as in the active portfolio, otherwise a plan without balance books failures
            val symbole = runCatching {
                store.updateOtherPortfolios { Trading.runBackgroundPlans(it, q, now, sp) }
            }.getOrNull()
            if (symbole != null && symbole != anderePlanSymbole) { anderePlanSymbole = symbole; syncTracked() }
        }
        rememberVanished(before, account.value)
        announce(before, account.value)
        remindTheses(now)
        checkAlertKinds(now, q)
        checkRadar(now, q)
        checkReminders(now)
        deliverQuietAlerts()
    }

    private class Nachhol(val seit: Long, val reihen: Map<String, app.tryfolio.engine.Nachholen.Reihe>, val fx: Map<String, Double>)

    // Candles since the last run for the securities with an open order or running savings plan, one fetch per security. A security
    // with a split in the pause or without information on it is left out: limit and share count would otherwise not match the
    // prices. Stocks and funds at the exchange rate of the respective day, underlyings of leveraged products at today's, because
    // strike and barrier are converted with it.
    private suspend fun catchUpData(acc: Account, now: Long, q: Map<String, Quote>): Nachhol {
        val seit = acc.letzterLauf
        val intervall = app.tryfolio.engine.Nachholen.intervalOf(seit, now)
        val hebel = acc.orders.filter { it.status == OrderStatus.OPEN && it.derivative != null }.mapTo(HashSet()) { it.symbol }
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
        val reihen = coroutineScope {
            app.tryfolio.engine.Nachholen.allSymbols(acc).map { sym ->
                async {
                    gleichzeitig.withPermit {
                        val splits = splitCache[sym]?.takeIf { it.first >= now - 24 * 3_600_000L }?.second
                            ?: (try { market.splits(sym) } catch (e: CancellationException) { throw e } catch (_: Exception) { null })?.also { splitCache[sym] = now to it }
                            ?: return@withPermit null
                        if (splits.any { it.t > seit - 86_400_000L && it.t <= now }) return@withPermit null
                        val roh = try { market.candlesInRange(sym, seit, now, intervall) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                        if (roh.isEmpty()) return@withPermit null
                        val kerzen = if (sym in hebel) roh
                            else try { market.withHistoricalRates(sym, roh) } catch (e: CancellationException) { throw e } catch (_: Exception) { roh }
                        sym to app.tryfolio.engine.Nachholen.Reihe(kerzen, app.tryfolio.engine.Nachholen.areDailyCandles(kerzen, intervall))
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }
        return Nachhol(seit, reihen, q.mapValues { it.value.fx })
    }

    // Addition to the notification on a booking that stems from the time without a running app: when it was executed.
    private fun caughtUpAt(ts: Long): String =
        if (ts in 1 until System.currentTimeMillis() - app.tryfolio.engine.Nachholen.MIN_LUECKE_MS) " " + S.nhOn(Fmt.dateTime(ts)) else ""

    // Products that have left the portfolio (sale, redemption) stay known to the detail page;
    // otherwise it would no longer find the product.
    private fun rememberVanished(before: Account, after: Account) {
        if (before === after) return
        val bleibt = after.positions.mapTo(HashSet()) { it.key }
        before.positions.forEach { p -> if (p.key !in bleibt) p.derivative?.let { derivativeRegistry[it.id] = it } }
    }

    private val splitCache = ConcurrentHashMap<String, Pair<Long, List<app.tryfolio.engine.Splits.Split>>>()

    private val etfCache = ConcurrentHashMap<String, Pair<Long, app.tryfolio.engine.Durchschau.Bestand?>>()

    // Holdings of an ETF for the look-through, fetched at most once a day per fund. No answer (null) is remembered for only
    // 30 minutes, an error not at all, a cancellation passes through.
    // rang:etf_bestand:yahoo
    suspend fun etfHoldings(symbol: String): app.tryfolio.engine.Durchschau.Bestand? {
        val jetzt = System.currentTimeMillis()
        etfCache[symbol]?.takeIf { jetzt - it.first < if (it.second == null) 30 * 60_000L else 24 * 3_600_000L }?.let { return it.second }
        val b = try { market.etfHoldings(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            return etfCache[symbol]?.second
        }
        etfCache[symbol] = jetzt to b
        b?.ter?.let { rememberTer(symbol, it, jetzt) }
        return b
    }

    // Name of the fund for the search in the filing: the name from the price, otherwise the catalog name, otherwise a price fetch
    private suspend fun fundDisplayName(symbol: String): String {
        val q = quotes.value[symbol]?.name.orEmpty()
        if (q.isNotBlank() && q != symbol) return q
        app.tryfolio.market.Symbols.find(symbol)?.name?.takeIf { it.isNotBlank() && it != symbol }?.let { return it }
        return breakthroughQuotes(listOf(symbol))[symbol]?.name?.takeIf { it != symbol }.orEmpty()
    }

    // Prices in batches of 40 symbols (Yahoo does not deliver a request with several hundred symbols completely)
    // Only batch queries: if a security was missing, a single fetch per security used to run one after another (with 300 securities for minutes and with
    // blocks at Yahoo as a result). If only a few are missing, they are fetched individually.
    private suspend fun batchedQuotes(symbole: List<String>): Map<String, app.tryfolio.data.Quote> {
        val aus = HashMap<String, app.tryfolio.data.Quote>()
        for (stapel in symbole.distinct().chunked(40)) {
            val got = breakthroughQuotes(stapel, nurSammel = true)
            aus.putAll(got)
            val fehlt = stapel.filter { it !in got }
            if (got.isNotEmpty() && fehlt.size in 1..4) aus.putAll(breakthroughQuotes(fehlt))
        }
        return aus
    }

    // ISIN and provider of an ETF from catalog, securities list and company data (empty without information)
    private suspend fun etfIdentifiers(symbol: String): Pair<String, String> {
        val katalog = runCatching { withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() } }.getOrNull()
        val e = katalog?.etfs?.firstOrNull { it.s == symbol }
        val isin = e?.isin.orEmpty().ifBlank { Symbols.find(symbol)?.isin.orEmpty() }.ifBlank { companies.value[symbol]?.isin.orEmpty() }
        return isin to e?.a.orEmpty()
    }

    // [3011] Replication of an ETF from the provider data: true physical, false swap, null without information (export of the short overview)
    suspend fun etfReplication(symbol: String): Boolean? {
        val (isin, katalogAnbieter) = etfIdentifiers(symbol)
        if (!app.tryfolio.engine.EtfAnbieterBestand.looksLikeIsin(isin)) return null
        val name = fundDisplayName(symbol)
        val anbieter = app.tryfolio.engine.EtfAnbieterBestand.recognize(name, katalogAnbieter)
        val liste = if (anbieter != null) try { market.etfProviderHoldings(isin, name, katalogAnbieter) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { null } else null
        return app.tryfolio.engine.EtfAnbieterBestand.isPhysicalReplication(name, isin, anbieter, liste != null)
    }

    // [0.81] Complete holdings of a US ETF for the heatmap (N-PORT of the SEC): stocks with weight, names to symbols of the app (only where
    // the name matches exactly one stock), daily change for the largest 300 with symbol in batched price queries, the rest without
    // price. The filing comes via the fund list, otherwise via the name of the fund. null for other funds, without a filing or without an answer.
    // What the name does not match, resolveEtfNport resolves via the ISIN.
    suspend fun etfNport(symbol: String): app.tryfolio.engine.NportBestand.Anzeige? = withContext(Dispatchers.Default) {
        // rang:etf_bestand:sec
        // US funds: N-PORT filing. Funds outside the USA: list of the provider (iShares, SPDR, Invesco, Amundi), otherwise the filing
        // of the US twin as an approximation (EtfZwillinge); without either null, and the heatmap stays with the ten largest positions.
        var herkunft: app.tryfolio.engine.EtfAnbieterBestand.Herkunft? = null
        val e = if (app.tryfolio.engine.NportBestand.usTicker(symbol)) market.nportBestand(symbol, fundDisplayName(symbol)) ?: return@withContext null
        else {
            val (isin, katalogAnbieter) = etfIdentifiers(symbol)
            val anbieter = try { market.etfProviderHoldings(isin, fundDisplayName(symbol), katalogAnbieter) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { null }
            val vomAnbieter = anbieter?.takeIf { app.tryfolio.engine.NportBestand.stocksOf(it.resultOf()).size >= 2 }
            if (vomAnbieter != null) {
                herkunft = app.tryfolio.engine.EtfAnbieterBestand.Herkunft(vomAnbieter.anbieter, null)
                vomAnbieter.resultOf()
            } else {
                val zwilling = app.tryfolio.engine.EtfZwillinge.findMatch(isin, symbol) ?: return@withContext null
                val us = market.nportBestand(zwilling.ticker, "") ?: return@withContext null
                herkunft = app.tryfolio.engine.EtfAnbieterBestand.Herkunft(null, zwilling)
                us
            }
        }
        val aktien = app.tryfolio.engine.NportBestand.stocksOf(e)
        if (aktien.size < 2) return@withContext null
        val katalog = withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }.aktien
        val symbole = mapNamesToSymbols(aktien.map { it.name }, katalog)
        // Symbols per position via ISIN (also from the CUSIP), share class in the name and name; the prices apply to these symbols
        val ohneKurs = app.tryfolio.engine.NportBestand.holdingComponents(e, symbole, emptyMap())
        val kurse = batchedQuotes(ohneKurs.take(300).map { it.symbol }.filter { it.isNotBlank() })
        val aenderung = kurse.mapValues { (_, q) -> q.takeIf { it.prevClose > 0 }?.sitzungPct }
        app.tryfolio.engine.NportBestand.Anzeige(
            ohneKurs.map { k -> if (k.symbol.isBlank()) k else k.copy(aenderung = aenderung[k.symbol]) }, e.stand, herkunft, e.verliehen.takeIf { herkunft == null },
        )
    }

    private val heatmapKuerzel = ConcurrentHashMap<String, Pair<Long, String>>()
    // Name for the ISIN from the Yahoo search (shortname or longname): titles without a catalog entry carry this name in the stock finder
    // instead of the capital letters of the SEC filing
    val isinNamen = ConcurrentHashMap<String, String>()

    // Symbol of the stock for an ISIN (search at Yahoo, otherwise OpenFIGI); null without a tradable security. Hits apply for one day, „keiner“
    // 30 minutes, an error not at all.
    suspend fun symbolForIsin(isin: String, neuVersuch: Boolean = false): String? {
        if (isin.length != 12) return null
        app.tryfolio.engine.NportBestand.shareClassSuffix(isin)?.let { return it }
        val jetzt = System.currentTimeMillis()
        if (neuVersuch) heatmapKuerzel[isin]?.takeIf { it.second.isEmpty() }?.let { heatmapKuerzel.remove(isin, it) }
        // An empty answer may be a block or a network error: "keiner" only applies for two minutes, otherwise tiles stayed gray for half an hour
        heatmapKuerzel[isin]?.takeIf { jetzt - it.first < if (it.second.isEmpty()) 2 * 60_000L else 24 * 3_600_000L }?.let { return it.second.ifEmpty { null } }
        val treffer = try { market.identifierSearch(isin, false, isin.take(2)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return null }
        val hit = treffer.firstOrNull { it.type.equals("EQUITY", true) }
        val s = hit?.symbol.orEmpty()
        if (hit != null && hit.name.isNotBlank()) isinNamen[isin] = hit.name
        heatmapKuerzel[isin] = jetzt to s
        return s.ifEmpty { null }
    }

    // Symbol for a position without symbol: via the ISIN, otherwise via the name (only a hit whose name is equal)
    suspend fun symbolForPosition(isin: String, name: String): String? {
        symbolForIsin(isin)?.let { return it }
        if (name.isBlank()) return null
        val treffer = try { market.search(name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return null }
        return treffer.firstOrNull { it.type.equals("EQUITY", true) && app.tryfolio.market.Gleichwerte.namesMatch(name, it.name) }?.symbol
    }

    // Second step of the heatmap: resolve the largest positions without symbol (the name matched none or several stocks, such as share classes A and C
    // or securities abroad) via the ISIN and provide them with a price. At most 60 searches, five at a time.
    // Three concurrent searches instead of five (Yahoo blocked at that volume, the searches came back empty and the tiles
    // stayed gray). What the first pass did not find gets a second one after a pause, then the search via the name follows
    // as when tapping; names with share class (Alphabet A and C) never via the name, there only the ISIN applies. Runs on Default.
    suspend fun resolveEtfNport(a: app.tryfolio.engine.NportBestand.Anzeige, hoechstens: Int = 60): app.tryfolio.engine.NportBestand.Anzeige = withContext(Dispatchers.Default) {
        val offen = a.komponenten.filter { it.symbol.isBlank() && it.isin.length == 12 }.take(hoechstens)
        if (offen.isEmpty()) return@withContext a
        val platz = kotlinx.coroutines.sync.Semaphore(3)
        val gefunden = HashMap<String, String>()
        var rest = offen
        for (versuch in 0 until 2) {
            if (rest.isEmpty()) break
            if (versuch > 0) delay(2_500)
            val neu = coroutineScope {
                rest.map { k -> async { platz.withPermit { k.isin to symbolForIsin(k.isin, neuVersuch = versuch > 0) } } }.awaitAll()
            }
            neu.forEach { (i, s) -> if (s != null) gefunden[i] = s }
            rest = rest.filter { it.isin !in gefunden }
        }
        val ohneGattung = rest.filter { !app.tryfolio.engine.Muster.re("\\s[A-Z]$").containsMatchIn(it.name) }.take(20)
        if (ohneGattung.isNotEmpty()) {
            coroutineScope {
                ohneGattung.map { k -> async { platz.withPermit { k.isin to symbolForPosition(k.isin, k.name) } } }.awaitAll()
            }.forEach { (i, s) -> if (s != null) gefunden[i] = s }
        }
        if (gefunden.isEmpty()) return@withContext a
        val kurse = batchedQuotes(gefunden.values.toList())
        val aenderung = kurse.mapValues { (_, q) -> q.takeIf { it.prevClose > 0 }?.sitzungPct }
        app.tryfolio.engine.NportBestand.Anzeige(
            a.komponenten.map { k ->
                val s = if (k.symbol.isBlank()) gefunden[k.isin] else null
                if (s == null) k else k.copy(symbol = s, aenderung = aenderung[s])
            },
            a.stand, a.herkunft, a.verliehen,
        )
    }

    // Ongoing costs per fund over time (5.94), so that an increase is noticed; in ter-verlauf.json.
    private val terJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val terListe = kotlinx.serialization.builtins.MapSerializer(
        kotlinx.serialization.serializer<String>(), app.tryfolio.engine.DepotCheck.TerStand.serializer(),
    )
    private val terStaende: MutableMap<String, app.tryfolio.engine.DepotCheck.TerStand> by lazy {
        runCatching {
            terJson.decodeFromString(terListe, app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "ter-verlauf.json")).readFrom().toString(Charsets.UTF_8))
        }.getOrDefault(emptyMap()).toMutableMap()
    }

    // Previous TER of a fund, if it has risen in the last year.
    fun previousTer(symbol: String): Double? = synchronized(terStaende) {
        app.tryfolio.engine.DepotCheck.risenTerFrom(terStaende[symbol], System.currentTimeMillis())
    }

    private val terSchreibLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun rememberTer(symbol: String, ter: Double, jetzt: Long) {
        val (alt, neu) = synchronized(terStaende) {
            val a = terStaende[symbol]
            val n = app.tryfolio.engine.DepotCheck.syncTer(a, ter, jetzt)
            if (n != a) terStaende[symbol] = n
            a to n
        }
        if (neu == alt) return
        // Copy and write under one lock, so that an older state does not overwrite a newer one
        terSchreibLock.withLock {
            val kopie = synchronized(terStaende) { terStaende.toMap() }
            withContext(Dispatchers.IO) {
                runCatching { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "ter-verlauf.json")).writeOut(terJson.encodeToString(terListe, kopie).toByteArray()) }
            }
        }
        // Notification only on an increase and only for funds in the portfolio
        val vorher = neu.vorher ?: return
        if (neu.ter <= vorher || !settingsFlow.value.notifications) return
        val position = account.value.positions.firstOrNull { it.symbol == symbol && !it.isDerivative } ?: return
        notifier?.notify(
            Notifier.CHANNEL_ALERTS, S.terTeurerTitel,
            withQuoteLine(S.terPricierText(position.name, Fmt.pct(vorher, 2), Fmt.pct(neu.ter, 2)), quoteLine(symbol)),
        )
    }

    // How much of the portfolio is in individual companies, directly and via the held ETFs.
    suspend fun portfolioLookThrough(): List<app.tryfolio.engine.Durchschau.Wirkung> {
        val pos = valuation.value.positions.filter { !it.position.isDerivative && it.value > 0 }
        val summe = pos.sumOf { it.value }
        if (summe <= 0) return emptyList()
        val gewichte = pos.groupBy { it.position.symbol }.mapValues { (_, l) -> l.sumOf { it.value } / summe }
        val etfs = gewichte.keys.filter { Symbols.typeOf(it) == app.tryfolio.data.AssetType.ETF }
        val bestaende = etfs.mapNotNull { s -> etfHoldings(s)?.let { s to it } }.toMap()
        return app.tryfolio.engine.Durchschau.lookThroughImpact(gewichte, bestaende, pos.associate { it.position.symbol to it.position.name })
    }

    // [globe portfolio 0.70] Headquarters, country of operation and exchange of the stocks in the portfolio (level Mein Depot).
    // Result per security cached for 30 days in herkunft.json; profiles (Yahoo) only for securities where the headquarters alone is not enough.
    private val herkunftDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "herkunft.json")) }
    private val herkunftListe = kotlinx.serialization.builtins.MapSerializer(
        kotlinx.serialization.serializer<String>(), app.tryfolio.engine.Taetigkeit.Eintrag.serializer(),
    )
    private val herkunftSpeicher: MutableMap<String, app.tryfolio.engine.Taetigkeit.Eintrag> by lazy {
        runCatching { terJson.decodeFromString(herkunftListe, herkunftDatei.readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyMap()).toMutableMap()
    }

    // [0.73] Own choice of the country per stock; land null or empty restores the automatic mapping.
    fun chooseOrigin(symbol: String, land: String?) {
        store.update { it.copy(herkunftWahl = if (land.isNullOrBlank()) it.herkunftWahl - symbol else it.herkunftWahl + (symbol to land)) }
    }

    // Profile fetches that failed are not repeated for one hour
    private val herkunftFehlAm = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // positionen: for the tools with a third-party portfolio (persons) its holdings, otherwise the own portfolio.
    suspend fun portfolioOrigin(positionen: List<app.tryfolio.data.ValuedPosition> = valuation.value.positions): Map<String, app.tryfolio.engine.Taetigkeit.Herkunft> {
        val T = app.tryfolio.engine.Taetigkeit
        val dateiText = app.tryfolio.market.Daten.text("globus/taetigkeit.json")
        val datei = withContext(Dispatchers.Default) { T.parseOriginFile(dateiText) }
        val zentralen = withContext(Dispatchers.Default) { T.parseHeadquarters(dateiText) }
        val wahl = account.value.herkunftWahl
        val symbole = positionen.filter { it.value > 0 && Symbols.typeOf(it.position.symbol) == app.tryfolio.data.AssetType.STOCK }
            .map { it.position.symbol }.distinct()
        if (symbole.isEmpty()) return emptyMap()
        val katalog = withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }
        val karte = globeMap() ?: return emptyMap()
        val namen = app.tryfolio.engine.Taetigkeit.Namen(karte.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 })
        val jetzt = System.currentTimeMillis()
        var geaendert = false
        val aus = HashMap<String, app.tryfolio.engine.Taetigkeit.Herkunft>()
        for (s in symbole) {
            val k = katalog.aktien.firstOrNull { it.s == s }
            val e = synchronized(herkunftSpeicher) { herkunftSpeicher[s] }?.takeIf { jetzt - it.z < 30 * 86_400_000L }
            if (e != null) { aus[s] = T.refineOrigin(app.tryfolio.engine.Taetigkeit.Herkunft(e.s, e.t, T.exchangeOf(s)), s, datei, wahl[s], zentralen); continue }
            val katSitz = k?.c?.takeIf { it.isNotBlank() } ?: if (app.tryfolio.market.KursQuellen.isExternalSymbol(s)) T.exchangeOf(s) else null
            // Catalog security with fixed headquarters and without commodity reference: no profile needed
            val ressourceKat = T.isResourceBusiness(null, k?.i)
            val brauchtProfil = (katSitz == null || katSitz in T.HOLDING_SITZE || ressourceKat) && s !in datei && s !in zentralen && s !in wahl
            val versuch = brauchtProfil && jetzt - (herkunftFehlAm[s] ?: 0L) > 3_600_000L
            val p = if (versuch) profileFor(s) else null
            if (p == null && brauchtProfil) {
                if (versuch) herkunftFehlAm[s] = jetzt
                aus[s] = T.refineOrigin(app.tryfolio.engine.Taetigkeit.Herkunft(katSitz, null, T.exchangeOf(s)), s, datei, wahl[s], zentralen)
                continue
            }
            val sitz = katSitz ?: p?.country?.let { namen.code(it) }
            val roh = T.originOf(sitz, s, p?.description.orEmpty(), T.isResourceBusiness(p?.sector, k?.i), namen)
            aus[s] = T.refineOrigin(roh, s, datei, wahl[s], zentralen)
            synchronized(herkunftSpeicher) { herkunftSpeicher[s] = app.tryfolio.engine.Taetigkeit.Eintrag(roh.sitz, roh.taetig, jetzt) }
            geaendert = true
        }
        if (geaendert) withContext(Dispatchers.IO) {
            runCatching { herkunftDatei.writeOut(terJson.encodeToString(herkunftListe, synchronized(herkunftSpeicher) { herkunftSpeicher.toMap() }).toByteArray()) }
        }
        return aus
    }

    // [globe portfolio 0.70] Countries of the ETFs in the portfolio: distribution per ETF symbol (by index) and world index for comparison
    // positionen: as with portfolioOrigin the holdings of a third-party portfolio, otherwise the own one.
    suspend fun etfCountries(positionen: List<app.tryfolio.data.ValuedPosition> = valuation.value.positions): Pair<Map<String, Map<String, Double>>, Map<String, Double>> {
        val E = app.tryfolio.engine.EtfLaender
        val daten = withContext(Dispatchers.Default) { E.readFrom(app.tryfolio.market.Daten.text("globus/etf-laender.json")) }
        val katalog = withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }
        val je = HashMap<String, Map<String, Double>>()
        for (p in positionen) {
            val s = p.position.symbol
            if (Symbols.typeOf(s) != app.tryfolio.data.AssetType.ETF || s in je) continue
            val c = katalog.etfs.firstOrNull { it.s == s }
            val key = E.keyOf(c?.n ?: p.position.name, c?.x, c?.r, c?.i, daten)
            daten.distributionOf(key)?.let { je[s] = it }
        }
        if (positionen === valuation.value.positions) etfLaenderEigen = je
        return je to daten.weltAnteile
    }

    // Countries of the funds of the own portfolio from the last call, for the widget of the portfolio check (without fetch).
    @Volatile
    internal var etfLaenderEigen: Map<String, Map<String, Double>> = emptyMap()

    // Stock splits of all securities that something depends on (stocks, underlyings of derivatives, open orders, alerts,
    // watchlist), queried at most once a day per security, three securities per tick. Only splits not yet booked.
    private suspend fun collectSplits(now: Long): Map<String, List<app.tryfolio.engine.Splits.Split>> {
        val acc = account.value
        val symbols = (acc.positions.map { it.derivative?.underlying ?: it.symbol } +
            acc.orders.filter { it.status == OrderStatus.OPEN }.map { it.derivative?.underlying ?: it.symbol } +
            acc.alerts.map { it.symbol } + acc.watchlist + acc.hebelAlle.map { it.underlying }).filter { it.isNotBlank() }.distinct()
        if (symbols.isEmpty()) return emptyMap()
        val stale = symbols.filter { (splitCache[it]?.first ?: 0L) < now - 24 * 3_600_000L }.take(3)
        for (sym in stale) {
            val list = runCatching { market.splits(sym) }.getOrNull() ?: continue
            splitCache[sym] = now to list
        }
        return symbols.associateWith { sym ->
            splitCache[sym]?.second.orEmpty().filter { it.t <= now && !app.tryfolio.engine.Splits.isSplitBooked(acc, sym, it) }
        }.filterValues { it.isNotEmpty() }
    }

    // Dividend dates of the held securities, queried at most every twelve hours per security.
    private suspend fun collectDividends(now: Long): List<Trading.Dividend> {
        val symbols = account.value.positions.filter { it.derivative == null }.map { it.symbol }.distinct()
        if (symbols.isEmpty()) return emptyList()
        val stale = symbols.filter { s -> dividendCache[s]?.let { isDividendStale(it, now) } ?: true }.take(3)
        for (sym in stale) {
            // An error is not remembered (the next tick tries again), a cancellation passes through
            val list = try { market.dividends(sym) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { continue }
            dividendCache[sym] = now to list
        }
        return symbols.flatMap { sym -> dividendCache[sym]?.second.orEmpty().map { Trading.Dividend(sym, it.exDate, it.amount) } }
    }

    // Price line for notifications on exactly one security: price and change today from the price the app has anyway
    // (no fetch). Without a fresh price or previous-day close null; nurVeraenderung if the price is already in the text.
    private fun quoteLine(symbol: String, bezeichnung: String? = null, nurVeraenderung: Boolean = false, q: Quote? = quotes.value[symbol]): String? {
        val d = quoteFigures(q) ?: return null
        val deu = I18n.lang == Lang.DE
        return if (nurVeraenderung) app.tryfolio.engine.Kursmeldung.changeOnlyLine(d.second, deu, S.orHeute)
        else app.tryfolio.engine.Kursmeldung.percentLine(Fmt.displayOf(d.first), d.second, Fmt.symbol, deu, S.orHeute, bezeichnung)
    }

    // Price (euros) and change of today (percent, as the news list shows it); null if the price is missing,
    // has no previous-day close or there is no movement today yet. The line says "heute": the movement of the last
    // session would be wrong there.
    private fun quoteFigures(q: Quote?, jetzt: Long = System.currentTimeMillis()): Pair<Double, Double>? {
        if (q == null || !(q.price > 0.0) || !(q.prevClose > 0.0)) return null
        val heute = q.todayPct(jetzt) ?: return null
        return q.price to heute
    }

    // For derivatives the line belongs to the underlying and names it
    private fun underlyingSymbol(t: app.tryfolio.data.Transaction): String? = if (t.key.isNotEmpty() && t.key != t.symbol) app.tryfolio.ui.abbreviatedName(t.symbol, "") else null

    private fun withQuoteLine(text: String, zeile: String?): String = if (zeile == null) text else text + "\n" + zeile

    // Stocks from the catalog for mapping headline to security (same detection as the news list)
    private val newsKatalog by lazy { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }

    // Price line for a headline: one named security with name, price and change, several (at most three) as
    // symbol with change. If the price is missing, it is reloaded once per security (cached fetch of the app).
    private suspend fun newsQuoteLine(titel: String): String? {
        val firmen = runCatching { app.tryfolio.engine.NachrichtEinordnung.companiesIn(titel, newsKatalog, 3) }.getOrNull().orEmpty()
        if (firmen.isEmpty()) return null
        val jetzt = System.currentTimeMillis()
        val daten = firmen.mapNotNull { (sym, name) ->
            var q = quotes.value[sym]
            if (q == null || jetzt - q.updatedAt > 600_000L) {
                q = runCatching { kotlinx.coroutines.withTimeoutOrNull(8_000L) { market.refreshOne(sym) } }.getOrNull() ?: q
            }
            quoteFigures(q, jetzt)?.let { Triple(sym, name, it) }
        }
        val deu = I18n.lang == Lang.DE
        val k = app.tryfolio.engine.Kursmeldung
        return when (daten.size) {
            0 -> null
            1 -> daten[0].let { (sym, name, d) -> k.percentLine(Fmt.displayOf(d.first), d.second, Fmt.symbol, deu, S.orHeute, app.tryfolio.ui.abbreviatedName(sym, name)) }
            else -> k.multiStockLine(daten.map { (sym, _, d) -> sym to d.second }, deu)
        }
    }

    // New hits of a finder alert as a notification (5.94); a tap opens the stock finder.
    fun notifyFinderAlert(titel: String, text: String) {
        if (!settingsFlow.value.notifications) return
        notifier?.notify(Notifier.CHANNEL_ALERTS, titel, text, ziel = "aktienfinder")
    }

    // Alerts among the new bookings that arrive silently in the quiet period (except of securities with „zeitkritisch“): the setting
    // remembers their ids, after the end of the quiet period deliverQuietAlerts summarizes them in one notification
    private fun rememberQuietAlerts(frisch: List<Transaction>, konto: Account) {
        val alarme = frisch.filter { it.type == TxType.ALERT }
        if (alarme.isEmpty()) return
        val e = alertPrefs()
        val lokal = java.time.LocalTime.now()
        val leise = alarme.filter { app.tryfolio.engine.RuheBuendel.isMuted(e, lokal.hour * 60 + lokal.minute, AlarmAktionen.isTimeCritical(konto.alerts, it.symbol)) }
        if (leise.isNotEmpty()) scope.launch { changeAlertPrefs { x -> leise.fold(x) { a, t -> a.deferred(t.id) } } }
    }

    // Short text of an alert booking (as in the single notification), for the joint notification after the quiet period
    private fun alertMessage(t: Transaction, deu: Boolean): String =
        if (t.tag in EIGENE_ALARM_TAGS) AlarmRadar0812Texte.bookingText(deu, t.tag, Fmt.signedPct(t.extra), t.subtitle, Fmt.priceEuro(t.price)).orEmpty()
        else when (t.tag) {
            in NEUE_ALARM_TAGS -> S.alertNewText(t.tag, if (t.tag in app.tryfolio.engine.Alarmarten.TEXT_TAGS) t.subtitle else Fmt.alertExtra(t.tag, t.extra), Fmt.priceEuro(t.price))
            "ALERT_MOVE" -> S.notifAlertMoveText(Fmt.signedPct(t.extra), Fmt.priceEuro(t.price))
            "ALERT_SMA_UP", "ALERT_SMA_DOWN", "ALERT_VOLUME", "ALERT_EXDIV", "ALERT_INSIDER" -> S.alertKindText(t.tag, Fmt.alertExtra(t.tag, t.extra), Fmt.priceEuro(t.price))
            else -> S.notifAlertText(Fmt.priceEuro(t.price), Fmt.priceEuro(t.extra))
        }

    private val ruheNachmeldenLaeuft = AtomicBoolean(false)

    // After the end of the quiet period: the held-back alerts as one joint notification (from ticker and background run)
    private suspend fun deliverQuietAlerts() {
        if (!ruheNachmeldenLaeuft.compareAndSet(false, true)) return
        try {
            val e = freshAlertPrefs()
            val lokal = java.time.LocalTime.now()
            if (!app.tryfolio.engine.RuheBuendel.dueOnes(e, lokal.hour * 60 + lokal.minute)) return
            val ids = e.aufgeschoben.toHashSet()
            val buchungen = account.value.transactions.filter { it.id in ids && it.type == TxType.ALERT }.sortedBy { it.ts }
            // Remove only the reported ids: what was added meanwhile stays noted
            changeAlertPrefs { it.deliveredLater(ids) }
            val n = notifier ?: return
            if (buchungen.isEmpty() || !settingsFlow.value.notifications) return
            val deu = I18n.lang == Lang.DE
            val tx = app.tryfolio.i18n.AlarmNachbesserung0812Texte
            val zeilen = buchungen.map { app.tryfolio.engine.RuheBuendel.zeile(it.title, alertMessage(it, deu)) }
            n.notify(
                Notifier.CHANNEL_ALERTS,
                if (buchungen.size == 1) tx.text(deu, "ruhe.titel.eins") else tx.text(deu, "ruhe.titel.n", buchungen.size.toString()),
                app.tryfolio.engine.RuheBuendel.text(zeilen) { tx.text(deu, "ruhe.mehr", it.toString()) },
                ziel = "activity",
            )
        } finally {
            ruheNachmeldenLaeuft.set(false)
        }
    }

    // What has happened between two account states, as a system notification.
    private fun announce(before: Account, after: Account) {
        val n = notifier ?: return
        if (before === after) return
        val beforeTx = before.transactions.map { it.id }.toHashSet()
        val fresh = after.transactions.filter { it.id !in beforeTx }
        // Quiet period: alerts arrive silently (Notifier), the setting remembers their bookings for the joint notification afterwards
        rememberQuietAlerts(fresh, after)
        // Several radar notifications of one run go out as one notification
        val radarNeu = fresh.filter { it.type == TxType.ALERT && it.tag == "ALERT_RADAR" }
        val radarSammel = AlarmRadar.bundle(radarNeu.size, alertPrefs().radarBuendel)
        for (t in fresh) {
            when (t.type) {
                TxType.DIVIDEND -> n.notify(Notifier.CHANNEL_CASH, S.calLegendReceived, withQuoteLine(S.notifDividendText(t.title, Fmt.parseEuroAmount(t.amount)), quoteLine(t.symbol)))
                TxType.INTEREST -> n.notify(Notifier.CHANNEL_CASH, S.notifInterest, S.notifInterestText(Fmt.parseEuroAmount(t.amount)))
                TxType.KNOCKOUT -> n.notify(Notifier.CHANNEL_TRADES, S.notifKnockoutSettled, withQuoteLine(S.notifKnockoutSettledText(t.title, Fmt.parseEuroAmount(t.amount)), quoteLine(t.symbol, underlyingSymbol(t))))
                TxType.EXPIRY -> n.notify(Notifier.CHANNEL_TRADES, S.maturity, withQuoteLine(
                    if (t.verkaufteOption) S.shExpiryText(t.title, Fmt.parseEuroAmount(-t.amount), t.amount == 0.0) else S.notifExpiryText(t.title, Fmt.parseEuroAmount(t.amount)),
                    quoteLine(t.symbol, underlyingSymbol(t)),
                ))
                TxType.ALERT -> if (t.tag in EIGENE_ALARM_TAGS) { if (!(radarSammel && t.tag == "ALERT_RADAR")) customNotification(n, t) } else n.notify(Notifier.CHANNEL_ALERTS, if (t.tag in NEUE_ALARM_TAGS) t.title else S.notifAlert(t.title),
                    when (t.tag) {
                        in NEUE_ALARM_TAGS -> withQuoteLine(
                            S.alertNewText(t.tag, if (t.tag in app.tryfolio.engine.Alarmarten.TEXT_TAGS) t.subtitle else Fmt.alertExtra(t.tag, t.extra), Fmt.priceEuro(t.price)),
                            quoteLine(t.symbol, nurVeraenderung = true),
                        )
                        "ALERT_MOVE" -> S.notifAlertMoveText(Fmt.signedPct(t.extra), Fmt.priceEuro(t.price))
                        // The price is already in the text, only today's change is added
                        "ALERT_SMA_UP", "ALERT_SMA_DOWN", "ALERT_VOLUME", "ALERT_EXDIV", "ALERT_INSIDER" ->
                            withQuoteLine(S.alertKindText(t.tag, Fmt.alertExtra(t.tag, t.extra), Fmt.priceEuro(t.price)), quoteLine(t.symbol, nurVeraenderung = true))
                        else -> withQuoteLine(S.notifAlertText(Fmt.priceEuro(t.price), Fmt.priceEuro(t.extra)), quoteLine(t.symbol, nurVeraenderung = true))
                    }, alarm = alertReferenceFor(t))
                TxType.PLAN -> if (t.tag == "PLAN_FAILED") n.notify(Notifier.CHANNEL_TRADES, S.notifPlanFailed, withQuoteLine(S.notifPlanFailedText(t.title) + caughtUpAt(t.ts), quoteLine(t.symbol)))
                TxType.DEPOSIT -> if (t.via == "PLAN") n.notify(Notifier.CHANNEL_CASH, S.ezMitteilung, S.ezNotificationText(Fmt.parseEuroAmount(t.amount)))
                TxType.BUY -> if (t.via == "PLAN") n.notify(Notifier.CHANNEL_TRADES, S.notifPlanDone, withQuoteLine(S.notifPlanDoneText(t.title, Fmt.parseEuroAmount(-t.amount)) + caughtUpAt(t.ts), quoteLine(t.symbol, underlyingSymbol(t))))
                TxType.BET -> if (t.tag == "BET_WIN" || t.tag == "BET_LOSS" || t.tag == "BET_SETTLE") {
                    n.notify(Notifier.CHANNEL_TRADES, S.pmNotifTitle(t.tag), S.pmNotifText(t.title, Fmt.parseEuroAmount(t.amount)))
                }
                else -> {}
            }
        }
        if (radarSammel) {
            val deu = I18n.lang == Lang.DE
            val zeilen = radarNeu.sortedByDescending { kotlin.math.abs(it.extra) }.joinToString("\n") {
                AlarmRadar0812Texte.text(deu, "radars.zeile", it.title, Fmt.signedPct(it.extra), AlarmRadar0812Texte.numberFrom(deu, it.subtitle))
            }
            n.notify(Notifier.CHANNEL_ALERTS, AlarmRadar0812Texte.text(deu, "radars.titel", radarNeu.size.toString()), zeilen)
        }
        // Freshly knocked-out products
        val koBefore = before.positions.filter { it.isKnockedOut }.map { it.key }.toSet()
        after.positions.filter { it.isKnockedOut && it.key !in koBefore }.forEach { p ->
            n.notify(Notifier.CHANNEL_TRADES, S.knockOut, withQuoteLine(S.notifKnockoutText(p.name), quoteLine(p.symbol, app.tryfolio.ui.abbreviatedName(p.symbol, ""))))
        }
        val filledBefore = before.orders.filter { it.status == OrderStatus.FILLED }.map { it.id }.toSet()
        after.orders.filter { it.status == OrderStatus.FILLED && it.id !in filledBefore }.forEach { o ->
            n.notify(Notifier.CHANNEL_TRADES, S.notifOrder, S.notifOrderText(if (o.side == Side.BUY) S.buy else S.sell, Fmt.qty(o.qty), o.name, Fmt.priceEuro(o.executedPrice)) + caughtUpAt(o.executedAt) +
                (quoteLine(o.symbol, if (o.key != o.symbol) app.tryfolio.ui.abbreviatedName(o.symbol, "") else null, nurVeraenderung = o.key == o.symbol)?.let { "\n" + it } ?: ""))
        }
    }

    private fun monthKey(ts: Long): Int =
        java.time.Instant.ofEpochMilli(ts).atZone(MarketHours.zone).let { it.year * 12 + it.monthValue }

    // ------------------------------------------------------------ Copytrading

    // Well-known investors with their 13F filings (bundled).
    private val investorenBuendel: List<Investoren.Investor> by lazy {
        runCatching { Investoren.readFrom(app.tryfolio.market.Daten.text("copytrading/investoren.json")) }.getOrDefault(emptyList())
    }

    // States fetched from the SEC by the app itself (data maintenance, see maintainInvestors), stored on the device. Per investor the
    // newer state applies; on a tie the signed bundle (Datenstand13f.juengerer).
    private val investorenSelbstDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "investoren-selbst.json")) }
    private val _investorenSelbst by lazy {
        MutableStateFlow(
            app.tryfolio.engine.Datenstand13f.tidyUp(
                investorenBuendel,
                runCatching { app.tryfolio.market.Edgar13f.readFrom(investorenSelbstDatei.readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyList()).associateBy { it.id },
            ),
        )
    }
    private val _investorenFluss by lazy { MutableStateFlow(app.tryfolio.engine.Datenstand13f.joinTogether(investorenBuendel, _investorenSelbst.value)) }

    // List of investors with the newest state; changes when the app has fetched a newer state.
    val investorenFluss: StateFlow<List<Investoren.Investor>> get() = _investorenFluss
    val investoren: List<Investoren.Investor> get() = _investorenFluss.value

    // Searched 13F filers [0.77]: selection from EDGAR, stored on the device (at most 30).
    private val melderDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "melder13f.json")) }
    private val _melder13f by lazy {
        MutableStateFlow(runCatching { app.tryfolio.market.Edgar13f.readFrom(melderDatei.readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyList()))
    }
    val melder13f: StateFlow<List<Investoren.Investor>> get() = _melder13f

    // Investor from the bundled list or from the searched filers.
    fun investorById(id: String): Investoren.Investor? = investoren.firstOrNull { it.id == id } ?: _melder13f.value.firstOrNull { it.id == id }

    // CUSIP to symbol from the overall 13F picture and the bundled holdings (these take precedence); only safe
    // mappings, otherwise the position stays without symbol.
    private val cusipKuerzel: Map<String, String> by lazy {
        app.tryfolio.market.Gesamt13f.aktuell?.cusip.orEmpty() +
            investoren.flatMap { it.quartale.flatMap { q -> q.positionen } }.filter { !it.kuerzel.isNullOrBlank() && it.cusip.isNotBlank() }.associate { it.cusip to it.kuerzel!! }
    }

    enum class SucheStatus { OK, OHNE_KONTAKT, FEHLER }
    data class Suche13f(val treffer: List<app.tryfolio.market.Edgar13f.Melder>, val status: SucheStatus)

    private val secTaktLock = kotlinx.coroutines.sync.Mutex()
    private var secTaktLetzter = 0L

    // At most five fetches per second at the SEC.
    private suspend fun secThrottle() = secTaktLock.withLock {
        val warte = 220L - (System.currentTimeMillis() - secTaktLetzter)
        if (warte > 0) delay(warte)
        secTaktLetzter = System.currentTimeMillis()
    }

    // Filers of 13F-HR by name (full-text search of the SEC, last 500 days).
    suspend fun searchFilers(name: String): Suche13f = withContext(Dispatchers.Default) {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt)
            ?: return@withContext Suche13f(emptyList(), SucheStatus.OHNE_KONTAKT)
        val heute = app.tryfolio.engine.Uhr.heute()
        secThrottle()
        val a = runCatching {
            secNetz.buildRequest(app.tryfolio.market.Edgar13f.searchUrl(name, heute.minusDays(500).toString(), heute.toString()), mapOf("User-Agent" to kennung), max = 3_000_000)
        }.getOrNull()
        if (a == null || !a.ok) Suche13f(emptyList(), SucheStatus.FEHLER) else Suche13f(app.tryfolio.market.Edgar13f.matchFor(a.text.orEmpty(), wort = name), SucheStatus.OK)
    }

    // Read and save the two newest 13F-HR of a filer; returns the id of the investor, null on errors.
    // The same evaluation as the maintenance of the bundled investors (Pflege13f, Edgar13f.tabelle).
    suspend fun load13fFiler(melder: app.tryfolio.market.Edgar13f.Melder): String? = withContext(Dispatchers.Default) {
        if (app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) == null) return@withContext null
        val inv = maintenance13fWith(null).createNew(melder.cik, melder.name) ?: return@withContext null
        _melder13f.update { alt -> (alt.filterNot { it.id == inv.id } + inv).takeLast(30) }
        withContext(Dispatchers.IO) { runCatching { melderDatei.writeOut(app.tryfolio.market.Edgar13f.writeOut(_melder13f.value).toByteArray(Charsets.UTF_8)) } }
        inv.id
    }

    // Common pace of all 13F fetches (at most two per second)
    private val pflegeTakt = app.tryfolio.engine.Datenstand13f.Takt()

    // Fetcher for 13F with the user's identifier; without a contact address under Zugaenge it never delivers a fetch.
    private fun maintenance13fWith(kennungVorgabe: String?): app.tryfolio.market.Pflege13f {
        val kennung = kennungVorgabe ?: app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt).orEmpty()
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        return app.tryfolio.market.Pflege13f(
            holen = { url, max ->
                if (kennung.isEmpty()) app.tryfolio.market.Daten.Abruf(0, null)
                else secNetz.buildRequest(url, kopf, max = max).let { app.tryfolio.market.Daten.Abruf(it.code, it.text) }
            },
            kuerzel = { cusipKuerzel[it] },
            takt = pflegeTakt,
        )
    }

    // [0.88] Fetcher for the holdings of large research houses (Haus13f): SEC identifier from the settings, stored under haus13f in the app's folder, common
    // pace of all 13F fetches. Without a contact address under Zugaenge null (then no fetch).
    fun house13fFetcher(): app.tryfolio.market.Haus13f? {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return null
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val ordner = java.io.File(store.ordner, "haus13f")
        val ablage = object : app.tryfolio.market.Haus13f.Ablage {
            private fun fileOf(k: String) = java.io.File(ordner, k.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".txt")
            override fun readFrom(schluessel: String): String? = runCatching { app.tryfolio.plattform.SichereDatei(fileOf(schluessel)).readFrom().toString(Charsets.UTF_8) }.getOrNull()
            override fun writeOut(schluessel: String, text: String) { runCatching { app.tryfolio.plattform.SichereDatei(fileOf(schluessel)).writeOut(text.toByteArray(Charsets.UTF_8)) } }
        }
        return app.tryfolio.market.Haus13f(
            holen = { url, max -> secNetz.buildRequest(url, kopf, max = max).let { app.tryfolio.market.Daten.Abruf(it.code, it.text) } },
            strom = { url, lesen -> secNetz.streamOf(url, kopf, lesen) },
            ablage = ablage, takt = pflegeTakt,
        )
    }

    // ------------------------------------------------------------ Data maintenance (0.81): keep holdings and insiders up to date by itself

    data class Pflege13fStand(val lauf: Long = 0L, val laeuft: Boolean = false, val ohneKontakt: Boolean = false)

    private val _pflege13f = MutableStateFlow(Pflege13fStand())

    // State of the holdings maintenance for the page Datenstand: time of the last run, whether one is running, whether the contact address is missing.
    val pflege13f: StateFlow<Pflege13fStand> = _pflege13f.asStateFlow()

    private val pflegeSperre = kotlinx.coroutines.sync.Mutex()
    private val pflegeDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "pflege13f.txt")) }
    private val pflegeMerk by lazy {
        java.util.concurrent.atomic.AtomicReference(app.tryfolio.engine.Datenstand13f.parseNotes(runCatching { pflegeDatei.readFrom().toString(Charsets.UTF_8) }.getOrNull()))
    }

    // Check the investors' holdings at the SEC when the filing deadline of the quarter has passed and the state is older: opened and
    // followed ones immediately, the others staggered, each investor at most once a day. Without a contact address under Zugaenge no fetch.
    // On rejection (403, 429) or without network the run ends.
    suspend fun maintainInvestors(geoeffnet: String? = null, erzwingen: Boolean = false) = withContext(Dispatchers.Default) {
        pflegeSperre.withLock {
            val s = settingsFlow.value
            val kennung = app.tryfolio.market.SecInsider.identifierOf(s.secKontakt)
            _pflege13f.update { it.copy(ohneKontakt = kennung == null) }
            if (kennung == null) return@withLock
            val ds = app.tryfolio.engine.Datenstand13f
            val jetzt = app.tryfolio.engine.Uhr.nowValue()
            val heute = app.tryfolio.engine.Uhr.heute()
            val merk = pflegeMerk.get()
            val gef = followedPeople(s).filter { it.startsWith("i:") }.map { it.removePrefix("i:") }.toSet()
            val plan = ds.planOf(investoren.map { app.tryfolio.engine.Datenstand13f.Fonds(it.id, it.aktuell?.stichtag) }, gef, geoeffnet, merk.geprueft, heute, ds.dueReferenceDate(jetzt), erzwingen)
            if (plan.alle.isEmpty()) {
                _pflege13f.update { it.copy(lauf = jetzt) }
                return@withLock
            }
            _pflege13f.update { it.copy(laeuft = true) }
            try {
                val pflege = maintenance13fWith(kennung)
                val geprueft = LinkedHashMap(merk.geprueft)
                for (id in plan.alle) {
                    val bisher = investoren.firstOrNull { it.id == id } ?: continue
                    when (val r = pflege.refreshIt(bisher)) {
                        is app.tryfolio.market.Pflege13f.Ergebnis.Neu -> {
                            _investorenSelbst.update { it + (id to r.investor) }
                            _investorenFluss.value = ds.joinTogether(investorenBuendel, _investorenSelbst.value)
                            _secNeuer.update { it - id }
                            withContext(Dispatchers.IO) {
                                runCatching { investorenSelbstDatei.writeOut(app.tryfolio.market.Edgar13f.writeOut(_investorenSelbst.value.values.toList()).toByteArray(Charsets.UTF_8)) }
                            }
                        }
                        is app.tryfolio.market.Pflege13f.Ergebnis.Misslungen ->
                            if (r.lage == app.tryfolio.market.Pflege13f.Lage.KEIN_NETZ || r.lage == app.tryfolio.market.Pflege13f.Lage.GESPERRT) break
                        app.tryfolio.market.Pflege13f.Ergebnis.Aktuell -> {}
                    }
                    geprueft[id] = heute.toString()
                    val m = app.tryfolio.engine.Datenstand13f.Merk(jetzt, geprueft)
                    pflegeMerk.set(m)
                    withContext(Dispatchers.IO) { runCatching { pflegeDatei.writeOut(ds.notesText(m).toByteArray(Charsets.UTF_8)) } }
                    if (id !in plan.sofort) delay(ds.PAUSE_ANLEGER_MS)
                }
                _pflege13f.update { it.copy(lauf = jetzt) }
            } finally {
                _pflege13f.update { it.copy(laeuft = false) }
            }
        }
    }

    // A page of an investor was opened: if their state is outdated and not yet checked today, look it up at the SEC immediately.
    fun openInvestor(id: String) {
        if (investoren.none { it.id == id }) return
        scope.launch { runCatching { maintainInvestors(geoeffnet = id) } }
    }

    // Insiders (Form 4): daily fetch of the SEC since the state (loadSecInsiders fetches at most every six hours) and the filings of the
    // followed and held US stocks that have not been read today; at most eight per run, one after another with a pause.
    // loadSecInsiders continues to compute state and gap. Without a contact address under Zugaenge it stays with the Nasdaq fallback on opening.
    private val insiderVersuch = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun maintainInsiders() {
        if (app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) == null) return
        runCatching { loadSecInsiders() }
        val konto = store.account.value
        val kandidaten = konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist
        val usWerte = kandidaten.filter { app.tryfolio.ui.isUsStock(it, null) }
        val standJe = _sec.value?.standJe.orEmpty().mapValues { it.value.stand }
        val jetzt = System.currentTimeMillis()
        val heute = app.tryfolio.engine.Uhr.heute().toString()
        for (w in app.tryfolio.engine.Datenstand.insiderStocks(usWerte, standJe, heute)) {
            if (jetzt - (insiderVersuch[w] ?: 0L) < 6 * 3_600_000L) continue
            insiderVersuch[w] = jetzt
            runCatching { loadSecInsiders(symbol = w) }
            delay(2_000)
        }
    }

    // One run of data maintenance: holdings and insiders; with erzwingen (button Jetzt pruefen) without the waiting time of the
    // investors not followed.
    suspend fun maintainData(erzwingen: Boolean = false) {
        runCatching { maintainInvestors(erzwingen = erzwingen) }
        runCatching { maintainInsiders() }
    }

    // Time of the last check per group that the app maintains itself (page Datenstand).
    fun dataDatesChecked(): Map<app.tryfolio.engine.Datenstand.Gruppe, Long> {
        val m = LinkedHashMap<app.tryfolio.engine.Datenstand.Gruppe, Long>()
        maxOf(_pflege13f.value.lauf, pflegeMerk.get().lauf).takeIf { it > 0 }?.let { m[app.tryfolio.engine.Datenstand.Gruppe.INVESTOREN] = it }
        _sec.value?.abgerufen?.takeIf { it > 0 }?.let { m[app.tryfolio.engine.Datenstand.Gruppe.INSIDER] = it }
        return m
    }

    // Self-fetched states per group (date YYYY-MM-DD) for the page Datenstand: investor filings and insider state.
    fun selfFetchedDataDates(): Map<app.tryfolio.engine.Datenstand.Gruppe, String> {
        val m = LinkedHashMap<app.tryfolio.engine.Datenstand.Gruppe, String>()
        val inv = _investorenSelbst.value.values.mapNotNull { it.aktuell?.eingereicht?.takeIf { s -> s.length == 10 } }.maxOrNull()
        if (inv != null) m[app.tryfolio.engine.Datenstand.Gruppe.INVESTOREN] = inv
        val sec = _sec.value?.takeIf { it.abgerufen > 0 }?.stand?.takeIf { it.length == 10 }
        if (sec != null) m[app.tryfolio.engine.Datenstand.Gruppe.INSIDER] = sec
        return m
    }

    private val senatMitgebracht: app.tryfolio.market.Politik.SenatDatei? by lazy {
        runCatching { app.tryfolio.market.Politik.senatorHit(app.tryfolio.market.Daten.text("copytrading/senat.json")) }.getOrNull()
    }

    // Senate: the bundled state (assets/copytrading/senat.json); tools/aktualisieren.py keeps it up to date when building.
    val senat: app.tryfolio.market.Politik.SenatDatei? get() = senatMitgebracht

    // Trades of the president and holdings of the vice president.
    val regierung: app.tryfolio.market.Politik.RDatei? by lazy {
        runCatching { app.tryfolio.market.Politik.parseGovernment(app.tryfolio.market.Daten.text("copytrading/regierung.json")) }.getOrNull()
    }

    // Filings at the OGE that are still missing in the bundled state, per person (since 5.9). Checked on
    // opening the page at most once a day and with a bell in the background.
    private val _regierungNeu = MutableStateFlow<Map<String, List<app.tryfolio.market.Politik.OgeMeldung>>>(emptyMap())
    val regierungNeu: StateFlow<Map<String, List<app.tryfolio.market.Politik.OgeMeldung>>> = _regierungNeu.asStateFlow()
    private val regierungZeit = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun checkGovernmentFilings(id: String, erzwingen: Boolean = false): List<app.tryfolio.market.Politik.OgeMeldung>? {
        val jetzt = System.currentTimeMillis()
        if (!ok13107Stand || (!erzwingen && jetzt - (regierungZeit[id] ?: 0L) < 24 * 3_600_000L)) return _regierungNeu.value[id]
        val p = regierung?.personen?.firstOrNull { it.id == id } ?: return null
        val teile = p.name.trim().split(' ')
        val oge = withContext(Dispatchers.IO) {
            runCatching { (copy ?: return@runCatching null).ogeFilings(teile.last(), teile.first()) }.getOrNull()
        } ?: return null
        regierungZeit[id] = jetzt
        val neu = app.tryfolio.market.Politik.newOgeFilings(oge, p)
        _regierungNeu.value = _regierungNeu.value + (id to neu)
        return neu
    }

    // Precomputed history of the president.
    val praesident: app.tryfolio.market.Praesident.Datei? by lazy {
        runCatching { app.tryfolio.market.Praesident.readFrom(app.tryfolio.plattform.Plattform.asset("copytrading/praesident.json").decodeToString()) }.getOrNull()
    }

    val bilder: app.tryfolio.market.Personenbilder? by lazy {
        runCatching { app.tryfolio.market.Personenbilder.readFrom(app.tryfolio.plattform.Plattform.asset("copytrading/bilder.json").decodeToString()) }.getOrNull()
    }

    // Members of Congress (engine/KongressBestand.kt): the bundled state copytrading/kongress.json. When building,
    // tools/aktualisieren.py (stage kongress) fetches the list anew, whoever is missing there is listed under the former ones.
    private val kongressMitgebracht: app.tryfolio.engine.KongressBestand.Bestand? by lazy {
        runCatching { app.tryfolio.engine.KongressBestand.readFrom(app.tryfolio.market.Daten.text("copytrading/kongress.json")) }.getOrNull()
    }

    fun congressMembers(): app.tryfolio.engine.KongressBestand.Bestand? = kongressMitgebracht

    // Directory of the holdings, built once.
    private val kongressVerzeichnisMerk: app.tryfolio.engine.KongressBestand.Verzeichnis? by lazy {
        kongressMitgebracht?.let { app.tryfolio.engine.KongressBestand.Verzeichnis(it) }
    }

    fun congressDirectory(): app.tryfolio.engine.KongressBestand.Verzeichnis? = kongressVerzeichnisMerk

    // All filings of the House of Representatives since 2024 (bundled or from the data bundle).
    val haus: app.tryfolio.market.HausDaten.Stand? by lazy {
        runCatching { app.tryfolio.market.HausDaten.readFrom(app.tryfolio.market.Daten.text("copytrading/haus.json")) }.getOrNull()
    }

    // Copytrading and the security pages use the bundled filings instead of loading them again
    init {
        copy?.mitgeliefert = { id -> haus?.geschaefte?.get(id) }
        copy?.bundledFilings = { haus?.meldungen.orEmpty() }
    }

    // Read once and remember on the device all filings of the House of Representatives of the last twelve months that are neither bundled nor already
    // read. fortschritt reports read and total.
    data class Lesestand(val gelesen: Int, val gesamt: Int, val fertig: Boolean)

    private val _meldungenStand = MutableStateFlow<Lesestand?>(null)
    val meldungenStand: StateFlow<Lesestand?> = _meldungenStand.asStateFlow()

    // Transcripts: import the file stock_earning_call_transcripts.parquet chosen by the user (card in guide and quarter sheet,
    // import area). Keeps running in the app's background even if the screen is changed; otherwise never.
    private var transkriptImportJob: kotlinx.coroutines.Job? = null

    // Checks whether the file contains the transcripts of the dataset and then starts the import. Otherwise it calls oppositeEnd() (the file belongs
    // to another import) or, if the source is no longer needed, nothing. The source is closed after the import.
    fun importTranscriptFile(quelle: app.tryfolio.engine.ParquetQuelle, andere: (app.tryfolio.engine.ParquetQuelle) -> Unit) {
        if (transkriptImportJob?.isActive == true) { quelle.closeIt(); showToast(S.transkriptLaeuft); return }
        transkriptImportJob = scope.launch(Dispatchers.IO) {
            val erkannt = runCatching { app.tryfolio.engine.ImportTranskriptHf.recognize(quelle) }
            if (erkannt.getOrNull() == null && erkannt.exceptionOrNull() == null) { andere(quelle); return@launch }
            if (erkannt.exceptionOrNull() != null) { quelle.closeIt(); showToast(S.transkriptFehlerPaket); return@launch }
            try {
                val erg = app.tryfolio.market.TranskriptPaket.importieren(quelle)
                if (erg != null) showToast(S.transcriptDone(erg.werte, erg.transkripte))
            } finally {
                quelle.closeIt()
            }
        }
    }

    fun cancelTranscriptImport() {
        transkriptImportJob?.cancel()
    }

    fun deleteTranscriptPack() {
        scope.launch(Dispatchers.IO) { app.tryfolio.market.TranskriptPaket.deleteItem() }
    }

    // Starts reading in the background of the app; keeps running when the guide is closed.
    fun startReadingAllFilings() {
        if (_meldungenStand.value?.fertig == false) return
        _meldungenStand.value = Lesestand(0, 0, false)
        scope.launch {
            runCatching { readAllFilings { a, b -> _meldungenStand.value = Lesestand(a, b, false) } }
            val s = _meldungenStand.value
            _meldungenStand.value = Lesestand(s?.gelesen ?: 0, s?.gesamt ?: 0, true)
        }
    }

    // Filings of the last twelve months that are neither bundled nor already read.
    private suspend fun unreadFilings(r: app.tryfolio.market.CopyRepository): List<app.tryfolio.market.Kongress.Meldung> {
        val jetzt = System.currentTimeMillis()
        return r.stand.value.meldungen.filter { it.elektronisch && it.datum >= jetzt - 365L * 86_400_000L && r.remembered(it) == null }
    }

    // Number of still unread filings without network; null as long as the directory was never loaded.
    suspend fun openFilingCount(): Int? {
        val r = copy ?: return null
        if (r.stand.value.meldungen.isEmpty()) return null
        return unreadFilings(r).size
    }

    suspend fun readAllFilings(fortschritt: (Int, Int) -> Unit) {
        val r = copy ?: return
        runCatching { r.investorDirectory() }
        val offen = unreadFilings(r)
        var fertig = 0
        fortschritt(0, offen.size)
        offen.chunked(12).forEach { teil ->
            runCatching { r.tradesOf(teil) }
            fertig += teil.size
            fortschritt(fertig, offen.size)
        }
    }

    // Wealth according to the newest annual filing per representative, key as in Kongress.Meldung.person.
    val vermoegen: Map<String, app.tryfolio.market.Vermoegen.E> by lazy {
        runCatching { app.tryfolio.market.Vermoegen.readFrom(app.tryfolio.market.Daten.text("copytrading/vermoegen.json")) }
            .getOrNull()?.personen?.associateBy { it.person }.orEmpty()
    }

    // Trades of all representatives and senators with prices, for „Kongress kauft“ and the ranking. Once loaded
    // it stays in memory for six hours.
    data class KongressDaten(
        val handel: List<app.tryfolio.engine.KongressAuswertung.Handel>,
        val kurse: Map<String, app.tryfolio.engine.KongressAuswertung.Kurse>,
        val index: app.tryfolio.engine.KongressAuswertung.Kurse?,
        val am: Long,
    )

    private val kongressLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var kongressGemerkt: KongressDaten? = null

    fun readyCongressData(): KongressDaten? = kongressGemerkt?.takeIf { System.currentTimeMillis() - it.am < 6 * 3_600_000L }

    @Volatile private var kongressHandelGemerkt: Pair<Long, List<app.tryfolio.engine.KongressAuswertung.Handel>>? = null

    // Only the trades, without prices (0.76): for evaluations that need no prices. Six hours in memory.
    suspend fun tradesOfCongress(): List<app.tryfolio.engine.KongressAuswertung.Handel> = kongressLock.withLock {
        readyCongressData()?.let { return@withLock it.handel }
        kongressHandelGemerkt?.takeIf { System.currentTimeMillis() - it.first < 6 * 3_600_000L }?.let { return@withLock it.second }
        val l = loadCongressTrades()
        kongressHandelGemerkt = System.currentTimeMillis() to l
        l
    }

    private suspend fun loadCongressTrades(): List<app.tryfolio.engine.KongressAuswertung.Handel> {
        val handel = ArrayList<app.tryfolio.engine.KongressAuswertung.Handel>()
        fun addToIt(person: String, name: String, gruppe: Char, gemeldet: Long, g: app.tryfolio.market.Kongress.Geschaeft) {
            val k = g.kuerzel ?: return
            if (g.typ != "ST" || !(g.kauf || g.verkauf) || g.mitte <= 0) return
            handel += app.tryfolio.engine.KongressAuswertung.Handel(person, name, gruppe, app.tryfolio.ui.CopyRouten.symbolFor(k), g.kauf, g.datum, gemeldet.takeIf { it > 0 } ?: g.gemeldet, g.mitte, g.inhaber)
        }
        val h = haus
        val bekannt = HashSet<String>()
        h?.meldungen?.forEach { m ->
            bekannt += m.docId
            val g = h.geschaefte[m.docId] ?: copy?.papier?.tradesOf(m.docId) ?: return@forEach
            g.forEach { addToIt("k:" + m.person, m.name, 'H', m.datum, it) }
        }
        // Newer filings from the app's directory, at most 150
        copy?.let { r ->
            runCatching { r.investorDirectory() }
            val neu = r.stand.value.meldungen.filter { it.docId !in bekannt && r.isReadable(it) }.take(150)
            runCatching { r.tradesOf(neu) }.getOrDefault(emptyList()).forEach { (m, g) -> g?.forEach { addToIt("k:" + m.person, m.name, 'H', m.datum, it) } }
        }
        senat?.meldungen?.forEach { sm ->
            if (sm.papier) return@forEach
            val t = app.tryfolio.market.Politik.dayOf(sm.eingang)
            sm.geschaefte.forEach { addToIt("n:" + sm.person, sm.name, 'S', t, app.tryfolio.market.Politik.businessOf(it, t)) }
        }
        return handel
    }

    suspend fun loadCongressData(fortschritt: (Float) -> Unit): KongressDaten? = kongressLock.withLock {
        readyCongressData()?.let { return@withLock it }
        val handel = kongressHandelGemerkt?.takeIf { System.currentTimeMillis() - it.first < 6 * 3_600_000L }?.second ?: loadCongressTrades()
        fortschritt(0.1f)
        // Daily closing prices (as with „Unter Einstiegskurs“, bundled and cached on the device), per stock
        // from the earliest purchase on
        val bedarf = HashMap<String, Long>()
        for (x in handel) if (x.kauf) listOf(x.datum, x.gemeldet).filter { it > 0 }.minOrNull()?.let { bedarf.merge(x.symbol, it) { a, b -> minOf(a, b) } }
        bedarf["^GSPC"] = bedarf.values.minOrNull() ?: System.currentTimeMillis()
        val kurse = app.tryfolio.ui.CopyKurse.loadFrom(this, bedarf) { fortschritt(0.1f + 0.9f * it) }.kurse
        val d = KongressDaten(handel, kurse.filterKeys { it != "^GSPC" }, kurse["^GSPC"], System.currentTimeMillis())
        // If the benchmark index or most prices are missing (network gone), the evaluation applies only to this display
        val da = d.kurse.count { !it.value.leer }
        if (d.index?.leer == false && da * 2 >= bedarf.size - 1) kongressGemerkt = d
        d
    }

    // Last computed ranking on the device (since 5.92), so that the page shows something immediately.
    private val ranglisteDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "rangliste.json")) }

    fun storedRanking(): Pair<Long, List<app.tryfolio.engine.KongressAuswertung.Rang>>? =
        runCatching { app.tryfolio.engine.RanglisteSpeicher.readFrom(ranglisteDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()

    fun saveRanking(am: Long, raenge: List<app.tryfolio.engine.KongressAuswertung.Rang>) {
        runCatching { ranglisteDatei.writeOut(app.tryfolio.engine.RanglisteSpeicher.writeOut(am, raenge).toByteArray(Charsets.UTF_8)) }
    }

    // Portfolio histories of the investors from all 13F filings of the last five years.
    val verlaeufe: app.tryfolio.market.Portfolioverlauf.Datei by lazy {
        runCatching { app.tryfolio.market.Portfolioverlauf.readFrom(app.tryfolio.plattform.Plattform.asset("copytrading/verlauf.json").decodeToString()) }
            .getOrDefault(app.tryfolio.market.Portfolioverlauf.Datei(0L, emptyMap()))
    }

    // Newer 13F filings at the SEC per investor (id to reporting date and filing date), as soon as the app has seen them.
    private val _secNeuer = MutableStateFlow<Map<String, Pair<String, String>>>(emptyMap())
    val secNeuer: StateFlow<Map<String, Pair<String, String>>> = _secNeuer.asStateFlow()

    fun followedPeople(s: Settings = settingsFlow.value): Set<String> = s.copyGefolgt.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    private fun seenMarkers(s: Settings): Map<String, String> = s.copyGesehen.lines().mapNotNull { z ->
        val t = z.split('\t'); if (t.size == 2 && t[0].isNotBlank()) t[0] to t[1] else null
    }.toMap()

    private fun seenMarkersText(m: Map<String, String>) = m.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}\t${it.value}" }

    // State from which new filings count: newest filing of the person or reporting date of the investor.
    private fun currentMarker(key: String): String? = when {
        // The bundled list can be older than what the user has already seen, so it sets no state
        key.startsWith("k:") -> copy?.stand?.value?.takeIf { !it.bundled }?.meldungen?.filter { it.person == key.removePrefix("k:") }?.maxByOrNull { it.datum }?.docId
        key.startsWith("i:") -> investorById(key.removePrefix("i:"))?.let { inv -> _secNeuer.value[inv.id]?.first ?: inv.aktuell?.stichtag }
        key.startsWith("n:") -> latestSenateFiling(key.removePrefix("n:"))?.id
        else -> null
    }

    // Newest Senate filing of a person (bundled or from the mirror).
    private fun latestSenateFiling(person: String) =
        senat?.meldungen?.filter { it.person == person }?.maxByOrNull { app.tryfolio.market.Politik.dayOf(it.eingang) }

    // Persons with a bell: notifications on new filings.
    fun bellKeys(s: Settings = settingsFlow.value): Set<String> = s.copyGlocke.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    // Turn the bell for a person on or off; from now on only newer filings count.
    fun setBell(key: String, an: Boolean) {
        scope.launch {
            // If the directory is still empty (shortly after startup), load it first: otherwise the initial state is missing and the first check remembers it silently
            if (an && key.startsWith("k:") && currentMarker(key) == null) runCatching { copy?.investorDirectory() }
            settings.update { s ->
                val g = bellKeys(s).toMutableSet()
                val ges = seenMarkers(s).toMutableMap()
                if (an) { g += key; currentMarker(key)?.let { ges[key] = it } } else { g -= key; if (key !in followedPeople(s)) ges -= key }
                s.copy(copyGlocke = g.sorted().joinToString("\n"), copyGesehen = seenMarkersText(ges), copyGlockeUebernommen = true)
            }
        }
    }

    private val copyPruefLock = kotlinx.coroutines.sync.Mutex()
    // Number of persons whose check in the last run of checkCopyTrades ended with an error (the background service then repeats).
    @Volatile var copyFehler: Int = 0
        private set
    private val updatePruefLock = kotlinx.coroutines.sync.Mutex()
    private val updateApi by lazy { MarketApi() }

    // Follow or unfollow a person (k:<Schluessel>) or an investor (i:<id>).
    fun setFollowing(key: String, an: Boolean) {
        scope.launch {
            settings.update { s ->
                val g = followedPeople(s).toMutableSet()
                val ges = seenMarkers(s).toMutableMap()
                if (an) { g += key; currentMarker(key)?.let { ges[key] = it } } else { g -= key; ges -= key }
                s.copy(copyGefolgt = g.sorted().joinToString("\n"), copyGesehen = seenMarkersText(ges))
            }
        }
    }

    // ------------------------------------------------------------ Prediction Markets

    // Place a practice bet: betrag euros on side seite of market m at the ask price.
    suspend fun buyBet(e: app.tryfolio.market.Prognose.Ereignis, m: app.tryfolio.market.Prognose.Markt, seite: Int, betrag: Double): Boolean {
        val s = m.seiten.getOrNull(seite) ?: return false
        // Buy only at a fresh price of an open market; otherwise reject
        val frisch = runCatching { prognose.marketOf(m.quelle, m.id) }.getOrNull()
        val (frischerKurs, kaufFehler) = app.tryfolio.engine.Wetten.quoteForPurchase(frisch, seite)
        if (kaufFehler != null || frischerKurs == null) {
            _toast.value = S.pmError(kaufFehler?.name ?: "")
            return false
        }
        val kurs = frischerKurs
        val jetzt = System.currentTimeMillis()
        val vorlage = app.tryfolio.data.Wette(
            id = Trading.newId("pm", jetzt), quelle = m.quelle.name, markt = m.id, ereignis = e.id, titel = e.titel,
            frage = if (e.binaer) "" else m.titel, seite = seite, seitenName = s.name, anteile = 0.0, einstand = 0.0,
            kurs = kurs, kursAm = jetzt, eroeffnet = jetzt, ende = m.ende, token = s.token, serie = m.serie, bild = e.bild,
        )
        var erg: app.tryfolio.engine.Wetten.Ergebnis? = null
        store.update { acc -> app.tryfolio.engine.Wetten.kaufen(acc, vorlage, betrag, kurs, jetzt, Trading.newId("tx", jetzt)).also { erg = it }.account }
        val r = erg ?: return false
        if (r.ok) {
            r.wette?.let { w -> _wettKurse.update { it + (w.id to (frisch?.seiten?.getOrNull(seite)?.preis ?: s.preis)) } }
            _toast.value = S.pmBought(Fmt.parseEuroAmount(betrag), app.tryfolio.ui.pmSide(s.name))
        } else {
            _toast.value = S.pmError(r.fehler?.name ?: "")
        }
        return r.ok
    }

    // Fresh bid and mid price of the bet side for the sell dialog; with a resolved market twice the
    // payout per share. null if the market is not reachable.
    suspend fun betOffer(id: String): Pair<Double, Double>? {
        val w = store.account.value.wetten.firstOrNull { it.id == id && it.offen } ?: return null
        val quelle = runCatching { app.tryfolio.market.Prognose.Quelle.valueOf(w.quelle) }.getOrNull() ?: return null
        val m = runCatching { prognose.marketOf(quelle, w.markt) }.getOrNull() ?: return null
        m.auszahlung?.let { a -> val je = if (w.seite == 0) a else 1.0 - a; return je to je }
        val s = m.seiten.getOrNull(w.seite) ?: return null
        return s.verkauf to s.preis
    }

    // Sell all shares of an open bet at the current bid price; if the market is already resolved, it is paid out.
    // Without a fresh price nothing is sold.
    suspend fun sellBet(id: String): Boolean {
        val w = store.account.value.wetten.firstOrNull { it.id == id && it.offen } ?: return false
        val quelle = runCatching { app.tryfolio.market.Prognose.Quelle.valueOf(w.quelle) }.getOrNull() ?: return false
        val m = runCatching { prognose.marketOf(quelle, w.markt) }.getOrNull()
        if (m == null || (m.auszahlung == null && m.seiten.getOrNull(w.seite) == null)) {
            _toast.value = S.pmError("NETZ")
            return false
        }
        val jetzt = System.currentTimeMillis()
        val auszahlung = m.auszahlung
        var erg: app.tryfolio.engine.Wetten.Ergebnis? = null
        if (auszahlung != null) {
            val je = if (w.seite == 0) auszahlung else 1.0 - auszahlung
            store.update { acc -> app.tryfolio.engine.Wetten.resolveUrl(acc, id, je, jetzt, Trading.newId("tx", jetzt)).also { erg = it }.account }
        } else {
            val kurs = m.seiten[w.seite].verkauf
            store.update { acc -> app.tryfolio.engine.Wetten.verkaufen(acc, id, kurs, jetzt, Trading.newId("tx", jetzt)).also { erg = it }.account }
        }
        val r = erg ?: return false
        _toast.value = if (r.ok) S.pmSold(Fmt.parseEuroAmount(r.wette?.erloes ?: 0.0)) else S.pmError(r.fehler?.name ?: "")
        return r.ok
    }

    // Update prices of open bets and pay out resolved markets.
    suspend fun checkBets() {
        val offen = store.account.value.wetten.filter { it.offen }
        if (offen.isEmpty()) return
        val kurse = HashMap<String, Double>()
        for (w in offen) {
            val quelle = runCatching { app.tryfolio.market.Prognose.Quelle.valueOf(w.quelle) }.getOrNull() ?: continue
            val m = runCatching { prognose.marketOf(quelle, w.markt) }.getOrNull() ?: continue
            val auszahlung = m.auszahlung
            if (auszahlung != null) {
                val je = if (w.seite == 0) auszahlung else 1.0 - auszahlung
                val jetzt = System.currentTimeMillis()
                var vorher: Account? = null
                var nachher: Account? = null
                store.update { acc ->
                    vorher = acc
                    app.tryfolio.engine.Wetten.resolveUrl(acc, w.id, je, jetzt, Trading.newId("tx", jetzt)).account.also { nachher = it }
                }
                // Report won or lost (the ticker does not see this booking)
                val v = vorher
                val n = nachher
                if (v != null && n != null) announce(v, n)
            } else {
                m.seiten.getOrNull(w.seite)?.preis?.let { kurse[w.id] = it }
            }
        }
        if (kurse.isNotEmpty()) {
            _wettKurse.update { it + kurse }
            val jetzt = System.currentTimeMillis()
            store.update { acc -> app.tryfolio.engine.Wetten.setBetPrices(acc, kurse, jetzt) }
        }
    }

    // Check and report new filings of the persons with a bell, also in the background (Android every six hours):
    // House of Representatives via the Clerk's directory, investors via the SEC, the president via the
    // list of filings on whitehouse.gov, senators via the bundled state and the open mirror.
    suspend fun checkCopyTrades() = copyPruefLock.withLock {
        // In the background the state of the settings is not yet loaded: read directly
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.notifications) return@withLock
        ok13107Stand = s.ok13107
        I18n.lang = s.sprache
        val folge = bellKeys(s)
        if (folge.isEmpty()) return@withLock
        val repo = copy ?: return@withLock
        val ges = seenMarkers(s).toMutableMap()
        if (folge.any { it.startsWith("k:") }) runCatching { repo.investorDirectory() }
        copyFehler = 0
        for (key in folge) {
            try {
                if (key.startsWith("k:")) {
                    // Without the current index nothing is new: an older bundled filing would otherwise be reported as new
                    if (repo.stand.value.bundled) continue
                    val person = key.removePrefix("k:")
                    // Newest first; on the same day the id decides, so that the order stays stable
                    val liste = app.tryfolio.market.Kongress.newestFirst(repo.stand.value.meldungen.filter { it.person == person })
                    val neueste = liste.firstOrNull() ?: continue
                    val alt = ges[key]
                    if (alt == null) { ges[key] = neueste.docId; continue }
                    if (alt == neueste.docId) continue
                    // Everything before the last seen filing is new; if it is no longer in the directory (only current and
                    // previous year), only the newest counts as new
                    val neu = app.tryfolio.market.Kongress.newFilingsSince(liste, alt)
                    for (m in neu.reversed()) {
                        val g = repo.tradesOf(m).orEmpty()
                        val text = if (g.isEmpty()) S.copyNotifPaper else S.copyNotifTrades(g.size, g.take(3).joinToString(", ") { (if (it.kauf) S.vdKaeufe1 else if (it.verkauf) S.copySell else S.copyExchange) + " " + (it.kuerzel ?: it.wert) })
                        notifier?.notify(Notifier.CHANNEL_COPY, S.copyNotifTitle(m.name), withQuoteLine(text, g.singleOrNull()?.kuerzel?.let { quoteLine(it) }))
                    }
                    ges[key] = neueste.docId
                } else if (key.startsWith("i:")) {
                    val inv = investorById(key.removePrefix("i:")) ?: continue
                    val kennung = app.tryfolio.market.SecInsider.identifierOf(s.secKontakt) ?: continue
                    val sec = runCatching { repo.latestSecFiling(inv.cik, kennung) }.getOrNull() ?: continue
                    val bekannt = inv.aktuell?.stichtag ?: ""
                    if (sec.first > bekannt) _secNeuer.update { it + (inv.id to sec) }
                    val alt = ges[key] ?: bekannt
                    if (sec.first > alt) {
                        notifier?.notify(Notifier.CHANNEL_COPY, S.copyNotifTitle(inv.name), S.copyNotif13f(Fmt.date(isoEpochDay(sec.first)), Fmt.date(isoEpochDay(sec.second))))
                        ges[key] = sec.first
                    }
                } else if (key.startsWith("n:")) {
                    // Senate: new filings come via the open mirror or with the version of the app
                    val person = key.removePrefix("n:")
                    val neueste = latestSenateFiling(person) ?: continue
                    val alt = ges[key]
                    if (alt == null) { ges[key] = neueste.id; continue }
                    if (alt == neueste.id) continue
                    val altTag = senat?.meldungen?.firstOrNull { it.id == alt }?.let { app.tryfolio.market.Politik.dayOf(it.eingang) } ?: 0L
                    val neu = senat?.meldungen.orEmpty().filter { it.person == person && app.tryfolio.market.Politik.dayOf(it.eingang) > altTag }
                    val g = neu.flatMap { m -> m.geschaefte.map { app.tryfolio.market.Politik.businessOf(it, app.tryfolio.market.Politik.dayOf(m.eingang)) } }
                    if (neu.isNotEmpty()) {
                        val text = if (g.isEmpty()) S.copyNotifPaper else S.copyNotifTrades(g.size, g.take(3).joinToString(", ") { (if (it.kauf) S.vdKaeufe1 else if (it.verkauf) S.copySell else S.copyExchange) + " " + (it.kuerzel ?: it.wert) })
                        notifier?.notify(Notifier.CHANNEL_COPY, S.copyNotifTitle(neueste.name), withQuoteLine(text, g.singleOrNull()?.kuerzel?.let { quoteLine(it) }))
                    }
                    ges[key] = neueste.id
                } else if (key.startsWith("r:")) {
                    // Government: new transaction reports and annual reports appear first at the OGE (since 5.9),
                    // the id of the newest file is remembered
                    val p = regierung?.personen?.firstOrNull { it.id == key.removePrefix("r:") } ?: continue
                    val neu = checkGovernmentFilings(p.id, erzwingen = true) ?: continue
                    val neueste = neu.firstOrNull()?.let { app.tryfolio.market.Politik.ogeId(it.pdf) } ?: "-"
                    val alt = ges[key]
                    if (alt != null && alt != neueste && neu.isNotEmpty()) {
                        val seit = neu.takeWhile { app.tryfolio.market.Politik.ogeId(it.pdf) != alt }
                        notifier?.notify(Notifier.CHANNEL_COPY, S.copyNotifTitle(p.name), S.copyNotifOge(seit.size.coerceAtLeast(1)))
                    }
                    ges[key] = neueste
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An error with one person must not block the others and must not discard the remembered states
                copyFehler++
            }
        }
        // Write back only the changed entries: whoever sets or deletes a bell during the check loses nothing
        val ursprung = seenMarkers(s)
        settings.update { st ->
            val jetzt = seenMarkers(st).toMutableMap()
            val gueltig = bellKeys(st) + followedPeople(st)
            for ((k, v) in ges) if (ursprung[k] != v && k in gueltig) jetzt[k] = v
            st.copy(copyGesehen = seenMarkersText(jetzt))
        }
    }

    // New version of the app: asks GitHub at most once a day (after an error again after one
    // hour), remembers a newer version for the profile and reports every new version once. Android calls this
    // also with the app closed; in the browser there is nothing to update.
    suspend fun checkForUpdate() = updatePruefLock.withLock {
        if (!app.tryfolio.plattform.Plattform.aktualisierbar) return@withLock
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        // If the note is off, the app does not ask at all
        if (!s.updateHinweis) return@withLock
        val jetzt = System.currentTimeMillis()
        if (!app.tryfolio.market.Aktualisierung.dueOnes(jetzt, s.updateGeprueft, s.updateOk)) return@withLock
        val abfrage = app.tryfolio.market.Aktualisierung.queryLatestVersion(updateApi)
        if (abfrage == null) {
            settings.update { it.copy(updateGeprueft = jetzt, updateOk = false) }
            return@withLock
        }
        val e = app.tryfolio.market.Aktualisierung.evaluate(
            abfrage.neu, app.tryfolio.market.Aktualisierung.FASSUNG, s.updateGemeldet, s.updateHinweis && s.notifications,
        )
        if (e.melden) notifier?.notify(Notifier.CHANNEL_UPDATES, S.updNotifTitle, S.updNotifText(e.fassung), e.link)
        settings.update {
            it.copy(
                updateGeprueft = jetzt, updateOk = true, updateFassung = e.fassung, updateLink = e.link,
                updateGemeldet = if (e.melden) e.fassung else it.updateGemeldet,
            )
        }
    }

    private fun isoEpochDay(s: String): Long = runCatching { java.time.LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

    // Result of nachbilden: bought immediately, placed as limit order, skipped without price.
    data class Nachbildung(val gekauft: Int, val orders: Int, val ohneKurs: List<String>)

    // Replicate a portfolio: distribute betrag euros according to gewichte (symbol to share, sum 1) across the securities.
    // If the trading venue is open, the app buys immediately at the current price; otherwise it places a limit buy order 2 %
    // above the last price that is executed at the next open. Every purchase costs the usual fee.
    suspend fun replicatePortfolio(gewichte: List<Pair<String, Double>>, betrag: Double, notiz: String): Nachbildung {
        val now = System.currentTimeMillis()
        market.track(gewichte.map { it.first })
        var gekauft = 0
        var orders = 0
        val orderIds = ArrayList<String>()
        val ohne = ArrayList<String>()
        for ((symbol, w) in gewichte) {
            val q = runCatching { market.refreshOne(symbol) }.getOrNull() ?: quotes.value[symbol]
            val name = app.tryfolio.ui.CopyRouten.catalogNameOf(symbol) ?: q?.name?.takeIf { it.isNotBlank() } ?: symbol
            if (q == null || !(q.price > 0)) { ohne += symbol; continue }
            val price = Trading.tradePrice(symbol, null, quotes.value + (symbol to q), now, spread, true, riskFree)
            if (!(price > 0)) { ohne += symbol; continue }
            val qty = Math.floor(betrag * w / price * 1e4) / 1e4
            if (qty <= 0) { ohne += symbol; continue }
            if (marketOpen(symbol, null) && Trading.isQuoteFresh(q, now)) {
                var ok = false
                store.update { acc ->
                    val r = Trading.buy(acc, symbol, name, symbol, qty, price, note = notiz)
                    ok = r.ok
                    r.account
                }
                if (ok) gekauft++ else ohne += symbol
            } else {
                val order = Order(
                    id = Trading.newId("ord", now + orders), key = symbol, name = name, symbol = symbol,
                    side = Side.BUY, type = OrderType.LIMIT, qty = qty, limitPrice = Math.round(price * 1.02 * 100) / 100.0,
                    createdAt = now, validity = Validity.GTC, note = notiz,
                )
                if (Trading.orderError(order) == null) { store.update { Trading.placeOrder(it, order) }; orders++; orderIds += order.id } else ohne += symbol
            }
        }
        // A limit order 2 % above the price is usually executed immediately: wait briefly and report what really happened
        if (orderIds.isNotEmpty()) {
            kotlinx.coroutines.delay(2_500L)
            val schon = orderIds.count { id -> account.value.orders.firstOrNull { it.id == id }?.status.let { it == OrderStatus.FILLED } }
            gekauft += schon
            orders -= schon
        }
        _toast.value = S.copyDone(gekauft, orders)
        return Nachbildung(gekauft, orders, ohne)
    }

    // Savings plans according to the weights of a strategy: monatlich euros per month, split, on day tag.
    fun createSavingsPlans(gewichte: List<Pair<String, Double>>, monatlich: Double, tag: Int): Int {
        var n = 0
        for ((symbol, w) in gewichte) {
            val betrag = Math.round(monatlich * w * 100) / 100.0
            if (betrag < 1.0) continue
            if (addPlan(symbol, app.tryfolio.ui.CopyRouten.catalogNameOf(symbol) ?: symbol, betrag, tag)) n++
        }
        _toast.value = S.copyPlansDone(n)
        return n
    }

    // ------------------------------------------------------------ News

    // Sources for the news page: the enabled fixed ones and all own feeds, plus the accesses of the own feeds (5.96).
    fun activeNewsSources(s: Settings = settingsFlow.value): List<Rss.Quelle> {
        val aus = s.quellenAus
        // Only English sources (0.78): fixed sources of other languages are dropped, own feeds and accesses stay
        val nurEn = s.nurEnglischeQuellen
        val feste = Rss.onlyEnglishSources(Rss.builtInSources(s.sprache == Lang.DE), nurEn).filter { it.schluessel !in aus && Rss.isReadableHere(it) }
        val eigene = s.eigeneFeeds.map { (name, url) -> Rss.eigene(name, url) }
        val mitSchluessel = Rss.onlyEnglishSources(Rss.keyedSources(s.keyGuardian, s.keyFinnhub, s.keyAlphaVantage), nurEn).filter { it.schluessel !in aus }
        val basis = feste + mitSchluessel + eigene
        return basis + EigenerFeed.sourcesOf(customNewsFeeds(s), basis)
    }

    // Text of a Guardian article via the Content API; null without key or quota.
    suspend fun guardianArticle(link: String) = news.guardianArticle(link, settingsFlow.value.keyGuardian)

    // Set the key of a service: guardian, finnhub, alphavantage, deepl, reddit and reddit_secret.
    fun setApiKey(dienst: String, wert: String) {
        // New Bluesky access (5.92): discard old session and message
        if (dienst == app.tryfolio.ui.BSKY_HANDLE || dienst == app.tryfolio.ui.BSKY_PASSWORT) weitere.forgetBluesky()
        scope.launch {
            settings.update { s ->
                when (dienst) {
                    app.tryfolio.market.Abrufkontingent.GUARDIAN -> s.copy(keyGuardian = wert.trim())
                    app.tryfolio.market.Abrufkontingent.FINNHUB -> s.copy(keyFinnhub = wert.trim())
                    app.tryfolio.market.Abrufkontingent.ALPHAVANTAGE -> s.copy(keyAlphaVantage = wert.trim())
                    app.tryfolio.market.Abrufkontingent.DEEPL -> s.copy(keyDeepl = wert.trim())
                    app.tryfolio.market.Abrufkontingent.FEC -> s.copy(keyFec = wert.trim())
                    app.tryfolio.market.Abrufkontingent.USPTO -> s.copy(keyUspto = wert.trim())
                    app.tryfolio.market.Abrufkontingent.DOL -> s.copy(keyDol = wert.trim())
                    app.tryfolio.market.Abrufkontingent.REDDIT -> s.copy(keyRedditId = wert.trim())
                    app.tryfolio.ui.REDDIT_SECRET -> s.copy(keyRedditSecret = wert.trim())
                    app.tryfolio.ui.AGSI_SCHLUESSEL -> s.copy(keyAgsi = wert.trim())
                    // OpenDART: only a key in the form of the service (40 hexadecimal characters), otherwise the old value stays
                    app.tryfolio.ui.DART_SCHLUESSEL -> s.copy(keyDart = wert.trim().takeIf { it.isEmpty() || app.tryfolio.market.InsiderWelt.isValidDartKey(it) } ?: s.keyDart)
                    // Only the characters of a token, otherwise the old value stays
                    app.tryfolio.market.Abrufkontingent.ENTSOE -> s.copy(keyEntsoe = wert.trim().takeIf { it.isEmpty() || app.tryfolio.engine.StromMarkt.isTokenValid(it) } ?: s.keyEntsoe)
                    // Only the characters of a token, otherwise the old value stays
                    app.tryfolio.ui.METACULUS_TOKEN -> s.copy(keyMetaculus = wert.trim().takeIf { it.isEmpty() || app.tryfolio.market.PrognoseWeitere.isTokenValid(it) } ?: s.keyMetaculus)
                    // 5.92 Further sources: only a valid handle and only an app password, never another password
                    app.tryfolio.market.Abrufkontingent.COURTLISTENER -> s.copy(keyCourtListener = wert.trim())
                    app.tryfolio.market.Abrufkontingent.FINRA -> s.copy(keyFinraId = wert.trim())
                    app.tryfolio.ui.FINRA_SECRET -> s.copy(keyFinraSecret = wert.trim())
                    // [0.77] Explainer assistant: provider, base address (only a usable one), model and key
                    app.tryfolio.ui.ERK_ANBIETER -> s.copy(erklaererAnbieter = if (wert == app.tryfolio.engine.Erklaerer.OPENAI) wert else app.tryfolio.engine.Erklaerer.ANTHROPIC)
                    app.tryfolio.ui.ERK_ADRESSE -> s.copy(erklaererAdresse = wert.trim().takeIf { it.isEmpty() || app.tryfolio.engine.Erklaerer.baseAddress(it) != null } ?: s.erklaererAdresse)
                    app.tryfolio.ui.ERK_MODELL -> s.copy(erklaererModell = wert.trim().take(80))
                    app.tryfolio.ui.ERK_SCHLUESSEL -> s.copy(keyErklaerer = wert.trim())
                    // [0.78] Flex report: only values in the form the fetch accepts
                    app.tryfolio.ui.FLEX_TOKEN -> if (wert.isBlank() || app.tryfolio.engine.FlexAbruf.isTokenValid(wert)) s.copy(flexToken = wert.trim()) else s
                    app.tryfolio.ui.FLEX_ABFRAGE -> if (wert.isBlank() || app.tryfolio.engine.FlexAbruf.isQueryNumberValid(wert)) s.copy(flexAbfrage = wert.trim()) else s
                    app.tryfolio.market.Abrufkontingent.EODHD -> s.copy(keyEodhd = wert.trim())
                    app.tryfolio.ui.FMP_SCHLUESSEL -> s.copy(keyFmp = wert.trim())
                    app.tryfolio.market.Abrufkontingent.MASSIVE -> s.copy(keyMassive = wert.trim())
                    app.tryfolio.market.Abrufkontingent.TIINGO -> s.copy(keyTiingo = wert.trim())
                    app.tryfolio.market.Abrufkontingent.TWELVEDATA -> s.copy(keyTwelveData = wert.trim())
                    app.tryfolio.ui.BSKY_HANDLE -> s.copy(bskyHandle = wert.trim().let { app.tryfolio.engine.WeitereQuellen.cleanedHandle(it) ?: if (it.isEmpty()) "" else s.bskyHandle })
                    app.tryfolio.ui.BSKY_PASSWORT -> s.copy(bskyAppPasswort = wert.trim().takeIf { it.isEmpty() || app.tryfolio.engine.WeitereQuellen.isAppPasswordValid(it) } ?: s.bskyAppPasswort)
                    // Only a valid public address is saved, never a private key
                    app.tryfolio.ui.SEC_KONTAKT -> s.copy(secKontakt = wert.trim().takeIf { it.isEmpty() || app.tryfolio.market.SecInsider.identifierOf(it) != null } ?: s.secKontakt)
                    app.tryfolio.ui.POLY_ADRESSE -> s.copy(polyAdresse = wert.trim().takeIf { it.isEmpty() || app.tryfolio.market.Prognose.isValidWalletAddress(it) }?.lowercase() ?: s.polyAdresse)
                    else -> s
                }
            }
        }
    }

    // Fetch and save fundamental data with the own key of FMP or EODHD. The key goes only to that
    // one provider and appears in no message; the call names only the type of error.
    suspend fun fetchFundamentals(anbieter: String, symbol: String, schluessel: String? = null): String {
        val a = runCatching { app.tryfolio.engine.ImportFundamental.fundamentalAdapter(anbieter) }.getOrNull() ?: return "antwort"
        val s = settingsFlow.value
        val key = schluessel?.trim()?.takeIf { it.isNotEmpty() } ?: if (anbieter == "eodhd") s.keyEodhd else s.keyFmp
        val r = app.tryfolio.engine.ImportFundamental.fetchData(a, symbol.trim().uppercase(), key) { url ->
            val x = try { stimmungNetz.buildRequest(url, mapOf("Accept" to "application/json")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            app.tryfolio.engine.ImportFundamental.Antwort(x?.code ?: 0, x?.text)
        }
        return when (r) {
            is app.tryfolio.engine.ImportFundamental.Abruf.Fehler -> r.art
            is app.tryfolio.engine.ImportFundamental.Abruf.Ok -> if (app.tryfolio.engine.ImportFundamental.saveFinding(r.fund)) "ok:" + r.fund.perioden.size else "antwort"
        }
    }

    // [0.77] Explainer assistant: chosen provider with key; the button "Erklaeren" is only there if the choice is complete.
    fun explainerConfig(s: app.tryfolio.data.Settings = settingsFlow.value) =
        app.tryfolio.engine.Erklaerer.Einstellung(s.erklaererAnbieter, s.erklaererAdresse, s.erklaererModell, s.keyErklaerer)

    private val erklaerNetz by lazy { MarketApi() }

    // One round of the explainer conversation. The key goes only to the chosen provider and appears in no message.
    suspend fun explainMessages(nachrichten: List<app.tryfolio.engine.Erklaerer.Nachricht>): app.tryfolio.engine.Erklaerer.Ergebnis {
        val s = settingsFlow.value
        return app.tryfolio.engine.Erklaerer.askModel(
            { a ->
                val r = erklaerNetz.buildRequest(a.url, a.kopf, json = a.json, methode = "POST", max = 400_000, lesezeitS = 90)
                app.tryfolio.engine.Erklaerer.Roh(r.code, r.text)
            },
            explainerConfig(s), s.sprache == Lang.DE, nachrichten,
        )
    }

    // Translate market content of the Prediction Markets into German: only with German UI and with
    // a DeepL key. Texts the dictionary already knows (such as Yes and No) cost no characters.
    suspend fun translatePmTexts(texte: Collection<String>) {
        val s = settingsFlow.value
        app.tryfolio.ui.PmTexte.aktiv = s.sprache == Lang.DE && s.keyDeepl.isNotBlank()
        if (!app.tryfolio.ui.PmTexte.aktiv) return
        val offen = texte.filter { t -> t.isNotBlank() && t !in app.tryfolio.ui.PmTexte.karte && !app.tryfolio.ui.pmIsFixedTerm(t) }
        if (offen.isEmpty()) return
        val neu = runCatching { uebersetzer.inGerman(offen, s.keyDeepl) }.getOrDefault(emptyMap())
        if (neu.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { app.tryfolio.ui.PmTexte.karte.putAll(neu) }
    }

    // Translate the description of a security with DeepL (ziel "DE" or "EN-US"); null without key or on errors.
    fun cachedTranslatedDescription(text: String, ziel: String): String? = uebersetzer.remembered(text, ziel)

    suspend fun translateDescription(text: String, ziel: String): String? =
        runCatching { uebersetzer.translateText(text, ziel, settingsFlow.value.keyDeepl) }.getOrNull()

    // Load headlines; neu queries all feeds again.
    suspend fun loadNews(neu: Boolean = false, ohneAbruf: Set<String> = emptySet()) {
        val s = settingsFlow.value
        news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf, s.nurEnglischeQuellen), neu)
    }

    private val newsMeldeLock = kotlinx.coroutines.sync.Mutex()

    // Set notifications for new headlines: app.tryfolio.data.MITTEILUNG_WICHTIGE, _ALLE or _AUS.
    fun setNewsNotification(stufe: String) {
        scope.launch { settings.update { it.copy(newsMitteilung = stufe) } }
    }

    // Ids of the already reported headlines with the time of the notification, remembered for 24 hours (per line time, tab,
    // id); null if there is no file yet.
    private val newsGemeldetDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "news-gemeldet.txt")) }

    private fun readNotifiedNews(now: Long): Map<String, Long>? {
        val roh = runCatching { newsGemeldetDatei.readFrom() }.getOrNull() ?: return null
        val klar = runCatching { store.unwrapData(roh) }.getOrNull() ?: return null
        return klar.toString(Charsets.UTF_8).lines().mapNotNull { z ->
            val t = z.split('\t', limit = 2)
            val zeit = t.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            if (t.size < 2 || t[1].isBlank() || now - zeit > 86_400_000L) null else t[1] to zeit
        }.toMap()
    }

    private fun writeNotifiedNews(m: Map<String, Long>) {
        if (store.isLockedFor(runCatching { newsGemeldetDatei.readFrom() }.getOrNull())) return
        val text = m.entries.sortedBy { it.value }.takeLast(3000).joinToString("\n") { "${it.value}\t" + it.key.replace('\t', ' ').replace('\n', ' ') }
        runCatching { newsGemeldetDatei.writeOut(store.wrapData(text.toByteArray(Charsets.UTF_8))) }
    }

    // Report new headlines: all or only the important ones that the news page also marks (same points,
    // bonus for securities from portfolio and watchlist). New is what appeared after the last notification and the last opening of the
    // news page, at most twelve hours old; the first time only the state is remembered. More than
    // three at once come as one collective notification. laden: fetch feeds first (with the app closed).
    suspend fun notifyNews(laden: Boolean = false) = newsMeldeLock.withLock {
        // In the background the state of the settings is not yet loaded: read directly
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.notifications || s.newsMitteilung == app.tryfolio.data.MITTEILUNG_AUS) return@withLock
        if (laden) { news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf = Rss.NUR_ANSICHT, nurEnglisch = s.nurEnglischeQuellen)); newsGeladenAm = System.currentTimeMillis() }
        val eintraege = news.stand.value.eintraege.filter { it.zeit > 0 && !Rss.isViewOnly(it) }
        if (eintraege.isEmpty()) return@withLock
        val now = System.currentTimeMillis()
        val juengste = eintraege.maxOf { it.zeit }.coerceAtMost(now)
        // New is what has never been reported: feeds load at different times, a late delivered item with
        // an older time must not disappear behind the time of the last reported one
        var bekannt = readNotifiedNews(now)
        if (bekannt == null) {
            // First run: what is present counts as reported; with a mark from earlier versions only what appeared up to it
            val grenze = if (s.newsGemeldetBis <= 0L) Long.MAX_VALUE else s.newsGemeldetBis
            bekannt = eintraege.filter { it.zeit <= grenze }.associate { it.id to now }
            writeNotifiedNews(bekannt)
            if (s.newsGemeldetBis <= 0L) {
                settings.update { it.copy(newsGemeldetBis = juengste) }
                return@withLock
            }
        }
        val frisch = Rss.toNotify(eintraege, s.newsGelesenBis, now, schon = bekannt.keys)
        if (frisch.isEmpty()) return@withLock
        writeNotifiedNews(bekannt + frisch.associate { it.id to now })
        settings.update { it.copy(newsGemeldetBis = maxOf(it.newsGemeldetBis, frisch.maxOf { e -> e.zeit }.coerceAtMost(now))) }
        // Selection according to the level (5.96): important, all, own feeds with or without important ones, chosen sources
        val stufe = s.newsMitteilung
        val wichtige = if (!EigenerFeed.needsImportantSet(stufe)) emptySet() else {
            val konto = account.value
            val depot = app.tryfolio.market.Wichtig.portfolioSearchTerms(
                konto.positions.map { it.name } + konto.watchlist.mapNotNull { Symbols.find(it)?.name },
                konto.positions.map { it.symbol } + konto.watchlist,
            )
            Rss.selectImportantNews(eintraege, depot, s.wichtigNurEnglisch)
        }
        // What a bell „wichtige Meldungen“ reports right afterwards on a security does not come again via the
        // news channel. Only if the bells really report.
        val glockenTitel = if (s.mitteilungAlarme && s.broker.isBlank() && !store.gesperrt.value) {
            bellNewsResults(s, eintraege, now).values.filter { it.gemeldet }.map { it.text }
        } else emptyList()
        val melden = app.tryfolio.engine.Wertglocke.withoutBellNews(
            EigenerFeed.toNotify(frisch, stufe, wichtige, customNewsFeeds(s), activeNewsSources(s), EigenerFeed.notifySources(s.newsMeldeQuellen)), glockenTitel,
        )
        // The same story only once (5.94): neither twice in this round nor if it has already been reported
        // in another wording in the last 24 hours
        val vorher = s.newsGemeldeteTitel.lines().mapNotNull { z ->
            val t = z.split('\t', limit = 2)
            val zeit = t.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            if (now - zeit > 86_400_000L) null else zeit to t.getOrElse(1) { "" }
        }
        val neu = ArrayList<Rss.Eintrag>()
        for (e in melden) {
            if (vorher.any { app.tryfolio.market.Wichtig.isSameStory(it.second, e.titel) }) continue
            if (neu.any { app.tryfolio.market.Wichtig.isSameStory(it.titel, e.titel) }) continue
            neu += e
        }
        if (neu.isEmpty()) return@withLock
        settings.update { st ->
            st.copy(newsGemeldeteTitel = (vorher.map { "${it.first}\t${it.second}" } + neu.map { "$now\t" + it.titel.replace('\t', ' ').replace('\n', ' ') })
                .takeLast(60).joinToString("\n"))
        }
        val n = notifier ?: return@withLock
        // With the app closed the language is not yet fixed
        I18n.lang = s.sprache
        // A tap opens the news item in the app
        if (neu.size <= 3) neu.forEach { e ->
            n.notify(Notifier.CHANNEL_NEWS, e.quelle.ifBlank { S.news }, withQuoteLine(e.titel, newsQuoteLine(e.titel)), null, app.tryfolio.data.WidgetZiel.messageFor(e.id))
        } else {
            // All headlines are stored under a mark in memory, the notification carries only the mark (newest first)
            val marke = app.tryfolio.engine.SammelMitteilung.markOf(now, s.newsSammel)
            settings.update { st -> st.copy(newsSammel = app.tryfolio.engine.SammelMitteilung.addLogEntry(st.newsSammel, marke, neu.reversed(), now)) }
            val zeilen = newsDigestLines(neu.takeLast(3).reversed().map { it.titel })
            // Collapsed only the first line, in short form (percent stays visible at the end)
            n.notify(Notifier.CHANNEL_NEWS, S.newsNotifMany(neu.size),
                zeilen.first.joinToString("\n") { "• $it" }, null, app.tryfolio.data.WidgetZiel.digestLink(marke), kurz = zeilen.second?.let { "• $it" })
        }
    }

    // Headlines of the collective notification with today's change of the first assigned security (like the price line of the
    // single notification). Prices from the app's memory, outdated ones reloaded once per security; without security or price only the title.
    private suspend fun newsDigestLines(titel: List<String>): Pair<List<String>, String?> {
        val zuordnung = titel.associateWith { t ->
            runCatching { app.tryfolio.engine.NachrichtEinordnung.companiesIn(t, newsKatalog, 1) }.getOrNull().orEmpty().firstOrNull()?.first
        }
        val jetzt = System.currentTimeMillis()
        val prozente = coroutineScope {
            zuordnung.values.filterNotNull().distinct().map { sym ->
                async {
                    var q = quotes.value[sym]
                    if (q == null || jetzt - q.updatedAt > 600_000L) {
                        q = runCatching { kotlinx.coroutines.withTimeoutOrNull(8_000L) { market.refreshOne(sym) } }.getOrNull() ?: q
                    }
                    sym to quoteFigures(q, jetzt)?.second
                }
            }.awaitAll().toMap()
        }
        val deu = I18n.lang == Lang.DE
        val voll = app.tryfolio.engine.Kursmeldung.headlineList(titel, deu, { zuordnung[it] }, { prozente[it] })
        val kurz = app.tryfolio.engine.Kursmeldung.headlineList(titel.take(1), deu, { zuordnung[it] }, { prozente[it] }, app.tryfolio.engine.Kursmeldung.ZEILE_KURZ).firstOrNull()
        return voll to kurz
    }

    @Volatile private var newsGeladenAm = 0L

    // Bell per security, type "wichtige Meldungen": the headlines that the news page rates as important and that name the
    // security. Uses the loaded headlines, without an alert of this type it fetches no feeds. laden: fetch feeds first
    // (with the app closed), at most every two minutes. Every alert reports each story once.
    suspend fun notifyStockNews(laden: Boolean = false) = newsMeldeLock.withLock {
        val alarme = account.value.alerts.filter { it.art == app.tryfolio.engine.Alarmarten.NEWS }
        if (alarme.isEmpty()) return@withLock
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.notifications || s.broker.isNotBlank() || store.gesperrt.value) return@withLock
        val jetzt = System.currentTimeMillis()
        if (laden && jetzt - newsGeladenAm > 120_000L) {
            news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf = Rss.NUR_ANSICHT, nurEnglisch = s.nurEnglischeQuellen))
            newsGeladenAm = System.currentTimeMillis()
        }
        val eintraege = news.stand.value.eintraege.filter { it.zeit > 0 && !Rss.isViewOnly(it) }
        if (eintraege.isEmpty()) return@withLock
        val ergebnisse = bellNewsResults(s, eintraege, jetzt)
        if (ergebnisse.isEmpty()) return@withLock
        I18n.lang = s.sprache
        var vorher: Account? = null
        var nachher: Account? = null
        store.update { acc ->
            vorher = acc
            Trading.reportAlertKinds(acc, ergebnisse, quotes.value, jetzt).first.also { nachher = it }
        }
        val v = vorher
        val n = nachher
        if (v != null && n != null) announce(v, n)
    }

    // Check of the bells „wichtige Meldungen“ against the loaded headlines: per alert with hits the result.
    // notifyNews uses it in order not to report the same news item additionally via the news channel.
    private suspend fun bellNewsResults(s: Settings, eintraege: List<Rss.Eintrag>, jetzt: Long): Map<String, app.tryfolio.engine.Alarmarten.Ergebnis> {
        val konto = account.value
        val alarme = konto.alerts.filter { it.art == app.tryfolio.engine.Alarmarten.NEWS }
        if (alarme.isEmpty()) return emptyMap()
        val depot = app.tryfolio.market.Wichtig.portfolioSearchTerms(
            konto.positions.map { it.name } + konto.watchlist.mapNotNull { Symbols.find(it)?.name } + alarme.map { it.name },
            konto.positions.map { it.symbol } + konto.watchlist + alarme.map { it.symbol },
        )
        val wichtige = withContext(Dispatchers.Default) { Rss.selectImportantNews(eintraege, depot, s.wichtigNurEnglisch) }
        val ergebnisse = HashMap<String, app.tryfolio.engine.Alarmarten.Ergebnis>()
        val heute = Trading.tradingDay(jetzt)
        for (a in alarme) {
            val begriffe = app.tryfolio.market.Wichtig.portfolioSearchTerms(listOf(a.name), listOf(a.symbol))
            val treffer = app.tryfolio.engine.Wertglocke.newsHits(eintraege, wichtige, begriffe, jetzt)
            if (treffer.isEmpty()) continue
            val daten = app.tryfolio.engine.Alarmarten.Daten(
                kurs = 0.0, volumen = 0.0, schnitt50 = null, normalVolumen = null, exTag = null, insider = emptyList(),
                heute = heute, land = "", aktuell = false, news = treffer,
            )
            ergebnisse[a.id] = app.tryfolio.engine.Alarmarten.verify(a, daten)
        }
        return ergebnisse
    }

    // News page opened: everything up to now counts as read.
    fun markNewsRead(bis: Long = System.currentTimeMillis()) {
        scope.launch { settings.update { it.copy(newsGelesenBis = bis) } }
    }

    // Bookmarked headlines (newest bookmark first).
    // All headlines of a collective notification; empty if the mark is unknown or expired
    fun readNewsDigest(marke: String): List<Rss.Eintrag> =
        if (app.tryfolio.engine.SammelMitteilung.isMarkerValid(marke)) app.tryfolio.engine.SammelMitteilung.readFrom(settingsFlow.value.newsSammel, marke) else emptyList()

    fun savedNews(s: Settings = settingsFlow.value): List<Rss.Eintrag> = Rss.validCachedNews(Rss.parseCachedNews(s.newsGemerkt), System.currentTimeMillis())

    // Bookmark a headline or remove the bookmark.
    fun saveNewsItem(e: Rss.Eintrag) {
        if (Rss.isViewOnly(e)) return
        scope.launch { settings.update { s -> s.copy(newsGemerkt = Rss.serializeCachedNews(Rss.toggleIt(Rss.validCachedNews(Rss.parseCachedNews(s.newsGemerkt), System.currentTimeMillis()), e))) } }
    }

    // Search history (0.68): security opened from search, remove single entry, delete all.
    fun rememberSearch(symbol: String, name: String) {
        scope.launch { settings.update { s -> s.copy(suchverlauf = app.tryfolio.engine.Suchverlauf.text(app.tryfolio.engine.Suchverlauf.rememberUnlessOff(s.suchverlaufAus, app.tryfolio.engine.Suchverlauf.readFrom(s.suchverlauf), symbol, name, System.currentTimeMillis()))) } }
    }

    // History completely off or on again; when turning off, the existing history is deleted.
    fun setSearchHistoryOff(aus: Boolean) {
        scope.launch { settings.update { s -> s.copy(suchverlaufAus = aus, suchverlauf = app.tryfolio.engine.Suchverlauf.historyAfterToggle(aus, s.suchverlauf)) } }
    }

    fun removeSearchEntry(symbol: String) {
        scope.launch { settings.update { s -> s.copy(suchverlauf = app.tryfolio.engine.Suchverlauf.text(app.tryfolio.engine.Suchverlauf.removeEntry(app.tryfolio.engine.Suchverlauf.readFrom(s.suchverlauf), symbol))) } }
    }

    fun clearSearchHistory() {
        scope.launch { settings.update { s -> s.copy(suchverlauf = "") } }
    }

    // Show or hide a marking of the trading calendar; the selection stays saved.
    fun toggleCalendarKind(art: app.tryfolio.engine.TradeCalendar.Art, an: Boolean) {
        scope.launch { settings.update { s -> s.copy(kalenderAus = app.tryfolio.engine.TradeCalendar.Art.toggleKind(s.kalenderAus, art, an)) } }
    }

    // Turn a fixed source (or „depot“) on or off.
    fun toggleNewsSource(schluessel: String, an: Boolean) {
        scope.launch {
            settings.update { s ->
                s.copy(newsAus = Rss.toggleKind(s.newsAus, schluessel, an))
            }
            runCatching { loadNews() }
        }
    }

    // Remove an address previously entered in the source sheet; new own feeds are created only in the feed sheet.
    fun removeNewsFeed(url: String) {
        scope.launch {
            settings.update { s -> s.copy(newsEigene = s.eigeneFeeds.filter { it.second != url }.joinToString("\n") { "${it.first}\t${it.second}" }) }
            runCatching { loadNews() }
        }
    }

    // 5.96 Feed: own feeds as categories of the news page
    fun customNewsFeeds(s: Settings = settingsFlow.value): List<EigenerFeed.Feed> = EigenerFeed.readFrom(s.newsFeedKategorien)

    // Create or change own feed (same id), then reload.
    fun saveNewsFeed(feed: EigenerFeed.Feed) { scope.launch { settings.update { s -> s.copy(newsFeedKategorien = EigenerFeed.text(EigenerFeed.persist(EigenerFeed.readFrom(s.newsFeedKategorien), feed))) }; runCatching { loadNews() } } }

    // Delete own feed, then reload.
    fun deleteNewsFeed(kennung: String) { scope.launch { settings.update { s -> s.copy(newsFeedKategorien = EigenerFeed.text(EigenerFeed.removeEntry(EigenerFeed.readFrom(s.newsFeedKategorien), kennung))) }; runCatching { loadNews() } } }

    // Check the access of an own feed (fetch with the app's identifier).
    suspend fun checkNewsAccess(adresse: String): NewsRepository.Pruefung = news.checkFeed(adresse)

    // Select or deselect a source for notifications with MITTEILUNG_QUELLEN (5.96).
    fun toggleNotifySource(schluessel: String, an: Boolean) {
        scope.launch {
            settings.update { s ->
                val alt = EigenerFeed.notifySources(s.newsMeldeQuellen)
                s.copy(newsMeldeQuellen = EigenerFeed.notifySourcesText(if (an) alt + schluessel else alt - schluessel))
            }
        }
    }

    // Notifications for an own feed on or off (5.96).
    fun setFeedNotify(kennung: String, an: Boolean) {
        scope.launch {
            settings.update { s -> s.copy(newsFeedKategorien = EigenerFeed.text(EigenerFeed.readFrom(s.newsFeedKategorien).map { if (it.kennung == kennung) it.copy(melden = an) else it })) }
        }
    }

    // ------------------------------------------------------------ Trading

    val spread: Trading.Spread
        get() = settingsFlow.value.let {
            Trading.Spread(it.spreadStockBps.toDouble(), it.spreadDerivativeBps.toDouble())
        }

    // Mid price (for display and portfolio valuation).
    fun priceOf(key: String, symbol: String, derivative: Derivative?): Double =
        Trading.priceOf(key, symbol, derivative, quotes.value, System.currentTimeMillis(), riskFree)

    // Bid and ask price of a lot.
    fun bidAsk(symbol: String, derivative: Derivative? = null): Pair<Double, Double> {
        val now = System.currentTimeMillis()
        return Trading.tradePrice(symbol, derivative, quotes.value, now, spread, false, riskFree) to
            Trading.tradePrice(symbol, derivative, quotes.value, now, spread, true, riskFree)
    }

    // Bid and ask for a ticket: only with a current price of the underlying (Runde12.handelbar), otherwise 0. A remembered or
    // old price yields no price, also not for derivatives whose price is computed from the underlying.
    fun currentBidAsk(symbol: String, derivative: Derivative? = null): Pair<Double, Double> =
        if (isQuoteCurrent(symbol)) bidAsk(symbol, derivative) else 0.0 to 0.0

    // Does the security (for derivatives the underlying) have a current price? Applies to every order.
    fun isQuoteCurrent(symbol: String): Boolean = app.tryfolio.engine.Runde12.isTradableQuote(quotes.value[symbol], System.currentTimeMillis())

    fun marketOpen(symbol: String, derivative: Derivative?): Boolean =
        MarketHours.isOpen(Symbols.typeOf(symbol), derivative != null)

    private fun errorText(code: String?, extra: Double = 0.0): String? =
        code?.let { S.error(it, if (extra != 0.0) Fmt.parseEuroAmount(extra) else "") }

    fun buy(key: String, name: String, symbol: String, qty: Double, derivative: Derivative? = null, note: String = ""): Boolean {
        if (!isQuoteCurrent(symbol)) {
            _toast.value = S.refreshFirst; return false
        }
        if (!marketOpen(symbol, derivative)) {
            _toast.value = S.marketClosedOrders; return false
        }
        val price = Trading.tradePrice(symbol, derivative, quotes.value, System.currentTimeMillis(), spread, true, riskFree)
        var msg: String? = null
        var success = false
        store.update { acc ->
            val r = Trading.buy(acc, key, name, symbol, qty, price, derivative, note = note)
            success = r.ok
            // [0.81] Currency pair: what was exchanged for what, with the rate; otherwise the units message
            val waehrung = if (derivative == null) app.tryfolio.engine.Runde2Logik.forexCurrency(symbol) else null
            msg = errorText(r.error, r.extra) ?: if (waehrung != null) {
                app.tryfolio.i18n.Runde4Texte.t("fx.getauscht", Fmt.fixedEuro(qty * price), Fmt.num(qty, 2) + " " + waehrung, Fmt.exchangeRateText(symbol, price))
            } else S.buyDone(Fmt.qty(qty), if (derivative == null) Fmt.exchangeRateText(symbol, price) else Fmt.priceEuro(price))
            r.account
        }
        _toast.value = msg
        return success
    }

    // Options calculator: provide the price of the underlying, null without price.
    suspend fun quoteFor(symbol: String): Quote? {
        quotes.value[symbol]?.takeIf { Trading.isQuoteFresh(it, System.currentTimeMillis()) }?.let { return it }
        runCatching { market.track(listOf(symbol)); market.refreshOne(symbol) }
        return quotes.value[symbol]
    }

    // Prefilled unit count for the buy side of a warrant from the options calculator, retrievable once.
    private val kaufMengen = ConcurrentHashMap<String, Int>()
    fun rememberBuyQuantity(id: String, stueck: Int) { kaufMengen[id] = stueck }
    fun takeBuyQuantity(id: String): Int = kaufMengen.remove(id) ?: 0

    // qty: units, sold options negative.
    class KaufTeil(val key: String, val name: String, val symbol: String, val qty: Double, val derivative: Derivative?)

    // Calculate a sale without booking: same price, same fee, same tax logic as
    // a real sale. Returns the booking that would arise, or null.
    // kursVorgabe > 0: price of the order (limit or stop) instead of the market price, e.g. for the preview in the order sheet
    fun previewSell(key: String, qty: Double, kursVorgabe: Double = 0.0): app.tryfolio.data.Transaction? {
        val acc = account.value
        val pos = acc.positions.firstOrNull { it.key == key } ?: return null
        val now = System.currentTimeMillis()
        val price = if (kursVorgabe > 0.0 && kursVorgabe.isFinite()) kursVorgabe else Trading.tradePrice(pos.symbol, pos.derivative, quotes.value, now, spread, false, riskFree)
        if (!price.isFinite() || price <= 0) return null
        val r = Trading.sell(acc, key, qty, price, now = now, allowance = settingsFlow.value.allowance, kostenbasis = settingsFlow.value.kostenbasisMethode)
        return if (r.ok) r.account.transactions.lastOrNull { it.type == TxType.SELL } else null
    }

    fun sell(key: String, qty: Double, note: String = ""): Boolean {
        val pos = account.value.positions.firstOrNull { it.key == key } ?: run {
            _toast.value = S.error("NOT_IN_DEPOT", ""); return false
        }
        if (!isQuoteCurrent(pos.symbol)) {
            _toast.value = S.refreshFirst; return false
        }
        if (!marketOpen(pos.symbol, pos.derivative)) {
            _toast.value = S.marketClosedOrders; return false
        }
        val price = Trading.tradePrice(pos.symbol, pos.derivative, quotes.value, System.currentTimeMillis(), spread, false, riskFree)
        var msg: String? = null
        var success = false
        // The product stays known to the detail page, even if the position disappears with the sale
        pos.derivative?.let { derivativeRegistry[it.id] = it }
        store.update { acc ->
            val r = Trading.sell(acc, key, qty, price, allowance = settingsFlow.value.allowance, note = note, kostenbasis = settingsFlow.value.kostenbasisMethode)
            success = r.ok
            val waehrung = if (pos.derivative == null) app.tryfolio.engine.Runde2Logik.forexCurrency(pos.symbol) else null
            msg = errorText(r.error, r.extra) ?: if (waehrung != null) {
                app.tryfolio.i18n.Runde4Texte.t("fx.getauscht", Fmt.num(qty, 2) + " " + waehrung, Fmt.fixedEuro(qty * price), Fmt.exchangeRateText(pos.symbol, price))
            } else S.sellDone(Fmt.qty(qty), if (pos.derivative == null) Fmt.exchangeRateText(pos.symbol, price) else Fmt.priceEuro(price))
            r.account
        }
        _toast.value = msg
        return success
    }

    // Book out a knocked-out product immediately: credit the residual value instead of waiting two days.
    fun settleNow(key: String): Boolean {
        val pos = account.value.positions.firstOrNull { it.key == key } ?: run {
            _toast.value = S.error("NOT_IN_DEPOT", ""); return false
        }
        pos.derivative?.let { derivativeRegistry[it.id] = it }
        var msg: String? = null
        var success = false
        store.update { acc ->
            val r = Trading.settle(acc, key, quotes.value, allowance = settingsFlow.value.allowance, kostenbasis = settingsFlow.value.kostenbasisMethode)
            success = r.ok
            // Residual value with all digits (0,003000 €), as an amount with two digits it would show 0,00 €
            msg = errorText(r.error, r.extra) ?: S.settledNow(Fmt.priceEuro(Pricing.KO_RESIDUAL * pos.qty))
            r.account
        }
        _toast.value = msg
        return success
    }

    fun placeOrder(
        key: String, name: String, symbol: String, side: Side, type: OrderType,
        qty: Double, limitPrice: Double, derivative: Derivative? = null,
        validity: Validity = Validity.GTC, note: String = "", trailPct: Double = 0.0,
    ): Boolean {
        val now = System.currentTimeMillis()
        var order = Order(
            id = Trading.newId("ord", now), key = key, name = name, symbol = symbol,
            side = side, type = type, qty = qty, limitPrice = limitPrice,
            createdAt = now, derivative = derivative, validity = validity, note = note, trailPct = trailPct,
        )
        // Stop and trailing stop compute with the price now: without a current price no order on an old price
        if ((type == OrderType.STOP || type == OrderType.TRAILING_STOP) && !isQuoteCurrent(symbol)) { _toast.value = S.refreshFirst; return false }
        if (type == OrderType.TRAILING_STOP) {
            val current = priceOf(key, symbol, derivative)
            if (current <= 0) { _toast.value = S.refreshFirst; return false }
            order = Trading.trailingStop(order, current)
        }
        val kurs = if (type == OrderType.STOP) priceOf(key, symbol, derivative) else 0.0
        Trading.orderError(order, kurs)?.let { _toast.value = S.error(it, ""); return false }
        // Limit and stop price stay as they were typed in the display currency (3308: 300,00 $ later became 300,28 $)
        if (type == OrderType.LIMIT || type == OrderType.STOP) {
            val anz = Fmt.eurosToInput(limitPrice)
            if (anz.isFinite() && anz > 0) order = order.copy(limitAnzeige = Math.round(anz * 10_000.0) / 10_000.0, limitWaehrung = Fmt.anzeigeWaehrung)
        }
        store.update { Trading.placeOrder(it, order) }
        // As after a market buy with quantity and price, so that the confirmation says something
        val detail = Fmt.qty(qty) + " × " + Fmt.priceEuro(limitPrice)
        // [0.81] Where the order stands and whether something happens before the market opens
        val wohin = app.tryfolio.i18n.Runde4Texte.t(if (marketOpen(symbol, derivative)) "ord.hinweisOffen" else "ord.hinweisZu")
        // Without a current price the order is placed without a check against the price; it is checked and executed only with a price
        val ohneKurs = if (type == OrderType.LIMIT && !isQuoteCurrent(symbol)) " " + app.tryfolio.i18n.Runde15Texte.t("lim.ohneKurs") else ""
        _toast.value = when (type) {
            OrderType.LIMIT -> S.limitPlaced + ": " + detail + ". " + wohin + ohneKurs
            OrderType.TRAILING_STOP -> S.trailingPlaced
            else -> S.stopPlaced + ": " + detail + ". " + wohin
        }
        return true
    }

    // Stop sale with profit target: two linked orders, the execution of one cancels the other (OrderPaar).
    fun placeStopWithTarget(
        key: String, name: String, symbol: String, qty: Double, stopp: Double, ziel: Double, derivative: Derivative? = null,
        validity: Validity = Validity.GTC, note: String = "",
    ): Boolean {
        val now = System.currentTimeMillis()
        val a = Order(
            id = Trading.newId("ord", now), key = key, name = name, symbol = symbol, side = Side.SELL, type = OrderType.STOP,
            qty = qty, limitPrice = stopp, createdAt = now, derivative = derivative, validity = validity, note = note,
        )
        val b = a.copy(id = a.id + "-z", type = OrderType.LIMIT, limitPrice = ziel)
        if (!isQuoteCurrent(symbol)) { _toast.value = S.refreshFirst; return false }
        app.tryfolio.engine.OrderPaar.fehler(a, b, priceOf(key, symbol, derivative))?.let { _toast.value = S.error(it, ""); return false }
        store.update { app.tryfolio.engine.OrderPaar.createEntry(it, a, b) }
        _toast.value = S.stopPlaced
        return true
    }

    fun cancelOrder(id: String) {
        // A thesis that was entered with this buy order no longer applies after cancellation (round 8b, 965)
        store.update { acc -> acc.orders.firstOrNull { it.id == id }?.let { o -> app.tryfolio.engine.Runde8bLogik.thesisAfterCancel(Trading.cancelOrder(acc, id), o) } ?: Trading.cancelOrder(acc, id) }
        _toast.value = S.orderCancelled
    }

    // Change open order: unit count, limit or stop price (euros), trailing distance and validity.
    fun modifyOrder(id: String, qty: Double, limitPrice: Double, trailPct: Double, validity: Validity): Boolean {
        val alt = account.value.orders.firstOrNull { it.id == id && it.status == OrderStatus.OPEN }
            ?: run { _toast.value = S.error(Err.ORDER_CLOSED, ""); return false }
        if (alt.type == OrderType.STOP && !isQuoteCurrent(alt.symbol)) { _toast.value = S.refreshFirst; return false }
        var msg: String? = null
        var ok = false
        store.update { acc ->
            val kurs = if (alt.type == OrderType.STOP) priceOf(alt.key, alt.symbol, alt.derivative) else 0.0
            val r = Trading.modifyOrder(acc, id, qty, limitPrice, trailPct, validity, System.currentTimeMillis(), kurs)
            ok = r.ok
            msg = errorText(r.error, r.extra) ?: S.orderGeaendert
            // New price: remember again as it was typed in the display currency
            if (r.ok && (alt.type == OrderType.LIMIT || alt.type == OrderType.STOP) && limitPrice != alt.limitPrice) {
                val anz = Fmt.eurosToInput(limitPrice)
                if (anz.isFinite() && anz > 0) return@update r.account.copy(orders = r.account.orders.map {
                    if (it.id == id) it.copy(limitAnzeige = Math.round(anz * 10_000.0) / 10_000.0, limitWaehrung = Fmt.anzeigeWaehrung) else it
                })
            }
            r.account
        }
        _toast.value = msg
        return ok
    }

    // Which watchlist is open in the sheet; new securities go there on simple toggling.
    private val _watchAktiv = MutableStateFlow(0)
    val watchAktiv: StateFlow<Int> = _watchAktiv
    fun setActiveWatchlist(i: Int) { _watchAktiv.value = i.coerceIn(0, account.value.weitereListen.size) }

    // Symbol for which the list selection is open (null = closed).
    private val _watchWahl = MutableStateFlow<String?>(null)
    val watchWahl: StateFlow<String?> = _watchWahl
    fun closeWatchPicker() { _watchWahl.value = null }

    fun toggleWatch(symbol: String) {
        val watched = symbol in account.value.watchlist
        val price = quotes.value[symbol]?.price ?: 0.0
        val liste = watchAktiv.value
        store.update { acc ->
            if (watched) Trading.unwatch(acc, symbol) else Trading.watch(acc, symbol, price, System.currentTimeMillis(), liste)
        }
        _toast.value = if (watched) S.watchRemoved else S.watchAdded
    }

    // Star or plus: with one list toggle as before, with several show the list selection.
    fun tapWatch(symbol: String) {
        if (account.value.weitereListen.isEmpty()) toggleWatch(symbol) else _watchWahl.value = symbol
    }

    fun chooseWatchlists(symbol: String, wahl: Set<Int>) {
        if (Derivatives.isDerivativeId(symbol)) { findDerivative(symbol)?.let { chooseDerivativeLists(it, wahl) } ?: run { _watchWahl.value = null }; return }
        val price = quotes.value[symbol]?.price ?: 0.0
        // The message names the lists the security was added to or removed from (885)
        val namen = account.value.watchlisten.map { it.name }
        val vorher = Watchlisten.listsContaining(account.value, symbol)
        store.update { Watchlisten.pickFrom(it, symbol, price, System.currentTimeMillis(), wahl) }
        _watchWahl.value = null
        val (dazu, weg) = app.tryfolio.engine.Runde8aLogik.listMembershipChange(namen, vorher, wahl)
        _toast.value = app.tryfolio.engine.Runde8aLogik.watchChangeMessage(dazu, weg) ?: if (wahl.isEmpty()) S.watchRemoved else S.watchAdded
    }

    fun newWatchlist(name: String) {
        if (name.isBlank()) return
        store.update { Watchlisten.createNew(it, name) }
        _watchAktiv.value = account.value.weitereListen.size
    }

    // New watchlist with these securities (for example the top 20 of the stock finder), the view switches to it
    // [0.82] With gewichte (percent per symbol) the list carries its weights, without it stays equally weighted.
    fun watchlistFromSymbols(name: String, symbole: List<String>, gewichte: Map<String, Double> = emptyMap()) {
        val n = name.trim()
        val liste = symbole.distinct()
        if (n.isEmpty() || liste.isEmpty()) return
        val jetzt = System.currentTimeMillis()
        val kurse = quotes.value
        val g = Watchlisten.normalizeWeights(liste, gewichte)
        store.update { acc ->
            var a = Watchlisten.createNew(acc, n)
            val i = a.watchlisten.size - 1
            liste.forEach { s -> a = Trading.watch(a, s, kurse[s]?.price ?: 0.0, jetzt, i) }
            if (g.isNotEmpty()) a = Watchlisten.setWeights(a, i, g)
            a
        }
        _watchAktiv.value = account.value.weitereListen.size
        _toast.value = app.tryfolio.i18n.Runde24Texte.t("tw.fertig", n, liste.size.toString())
    }

    fun renameWatchlist(i: Int, name: String) { store.update { Watchlisten.renameEntry(it, i, name) } }

    fun deleteWatchlist(i: Int) {
        val kennung = account.value.watchlisten.getOrNull(i)?.id.orEmpty()
        store.update { Watchlisten.deleteItem(it, i) }
        // The view depends on the id of the list, not on its position: only the entry of the deleted list is removed
        if (kennung.isNotBlank()) scope.launch { settings.update { it.copy(watchAnsicht = app.tryfolio.engine.WatchAnsicht.removeEntry(it.watchAnsicht, kennung)) } }
        _watchAktiv.value = _watchAktiv.value.coerceIn(0, account.value.weitereListen.size)
    }

    fun isWatched(symbol: String): Boolean = symbol in account.value.watchlist

    // [0.84] Leveraged products on the watchlist: with one list toggle, with several show the list selection.
    fun isDerivativeWatched(id: String): Boolean = Watchlisten.isDerivativeWatched(account.value, id)

    fun tapDerivativeWatch(d: Derivative) {
        if (!Watchlisten.isWatchable(d)) return
        derivativeRegistry[d.id] = derivativeRegistry[d.id] ?: d
        if (account.value.weitereListen.isNotEmpty()) { _watchWahl.value = d.id; return }
        val beobachtet = isDerivativeWatched(d.id)
        val preis = derivativePrice(d)
        store.update { acc -> if (beobachtet) Watchlisten.removeLeverageProduct(acc, d.id) else Watchlisten.addLeverageProduct(acc, d, preis, System.currentTimeMillis(), watchAktiv.value) }
        _toast.value = if (beobachtet) S.watchRemoved else S.watchAdded
    }

    // Price of the product in euros now, 0 without a price of the underlying.
    fun derivativePrice(d: Derivative): Double = Trading.priceOf(d.id, d.underlying, d, quotes.value, System.currentTimeMillis(), riskFree)

    private fun chooseDerivativeLists(d: Derivative, wahl: Set<Int>) {
        val namen = account.value.watchlisten.map { it.name }
        val vorher = Watchlisten.listsContaining(account.value, d.id)
        val preis = derivativePrice(d)
        store.update { Watchlisten.chooseDerivativeLists(it, d, preis, System.currentTimeMillis(), wahl) }
        _watchWahl.value = null
        val (dazu, weg) = app.tryfolio.engine.Runde8aLogik.listMembershipChange(namen, vorher, wahl)
        _toast.value = app.tryfolio.engine.Runde8aLogik.watchChangeMessage(dazu, weg) ?: if (wahl.isEmpty()) S.watchRemoved else S.watchAdded
    }
    val mehrereWatchlisten: Boolean get() = account.value.weitereListen.isNotEmpty()

    // Long press on a security: create single-security widget with this security (Android only).
    val widgetAnheftbar: Boolean get() = app.tryfolio.plattform.Widgets.verfuegbar
    fun pinAsWidget(symbol: String): Boolean = app.tryfolio.plattform.Widgets.pinSingleStock(symbol).also { if (!it) _toast.value = S.widgetManual(S.widgetEinzelName) }

    // Long press on a category: create the widget for it (art from WidgetKarten.ANLEGBAR). If the home screen cannot
    // do that, the message says the way via the home screen; the overview of the widgets is under Profile.
    // einstellung: preset of the widget (WidgetVorgabe), e.g. the tab on which the long press took place.
    fun pinAsCategoryWidget(art: String, einstellung: Map<String, String> = emptyMap()): Boolean =
        app.tryfolio.plattform.Widgets.pinWidget(art, einstellung).also { if (!it) _toast.value = S.widgetManual(app.tryfolio.data.WidgetKarten.titleOf(art)) }

    fun cycleMetric() { scope.launch { settings.update { it.copy(metric = it.metric.next) } } }
    fun setMetric(m: Metric) { scope.launch { settings.update { it.copy(metric = m) } } }
    // Next metric of the watchlist; „seit erstem Hinzufuegen“ only if a security was added again.
    fun cycleWatchMetric() {
        val acc = account.value
        val mitErstem = acc.watchlist.any { acc.watchMeta[it]?.wiederAufgenommen == true }
        scope.launch { settings.update { it.copy(watchMetric = it.watchMetric.next(mitErstem)) } }
    }
    // View of a watchlist (metric on the right, layout); the entries of the other lists come from the list unchanged
    // liste is the position, saving happens under the fixed id of the list. sortierung: name of the sort type („“ = standard).
    fun setWatchView(
        liste: Int, kennzahl: app.tryfolio.engine.WatchAnsicht.Kennzahl? = null, layout: app.tryfolio.engine.WatchAnsicht.Layout? = null,
        sortierung: String? = null,
    ) {
        persistWatchIds()
        val id = account.value.watchlisten.getOrNull(liste)?.id?.takeIf { it.isNotBlank() } ?: return
        scope.launch {
            settings.update {
                val alt = app.tryfolio.engine.WatchAnsicht.von(it.watchAnsicht, id)
                it.copy(watchAnsicht = app.tryfolio.engine.WatchAnsicht.setTo(it.watchAnsicht, id, alt.copy(kennzahl = kennzahl ?: alt.kennzahl, layout = layout ?: alt.layout, sortierung = sortierung ?: alt.sortierung)))
            }
        }
    }

    // Every list gets its fixed id; views from the time when they still depended on the position move to the id.
    // From the UI when opening the watchlist, before the first save of a view.
    fun persistWatchIds() {
        store.update { Watchlisten.assignIds(it) }
        val ids = account.value.watchlisten.map { it.id }
        if (ids.any { it.isBlank() }) return
        if (!app.tryfolio.engine.WatchAnsicht.hasOldEntries(settingsFlow.value.watchAnsicht)) return
        scope.launch { settings.update { if (!app.tryfolio.engine.WatchAnsicht.hasOldEntries(it.watchAnsicht)) it else it.copy(watchAnsicht = app.tryfolio.engine.WatchAnsicht.migrate(it.watchAnsicht, ids)) } }
    }

    // Own order of a watchlist after dragging; only if it is exactly the same securities
    fun reorderWatchlist(liste: Int, symbole: List<String>) {
        store.update { acc ->
            val alt = acc.watchlisten.getOrNull(liste)?.symbole ?: return@update acc
            if (alt.toSet() != symbole.toSet() || alt.size != symbole.size) acc else Watchlisten.setValueOf(acc, liste, symbole)
        }
    }

    fun setWatchMetric(m: WatchMetric) { scope.launch { settings.update { it.copy(watchMetric = m) } } }
    // Choose a fixed language; with auto the app follows the system again.
    fun setLanguage(l: Lang, auto: Boolean = false) {
        I18n.lang = if (auto) Lang.system() else l
        scope.launch { settings.update { it.copy(language = l, languageAuto = auto) } }
    }
    fun setAppearance(a: Appearance) { scope.launch { settings.update { it.copy(appearance = a) } } }
    fun setLogosColored(farbig: Boolean) {
        app.tryfolio.ui.LogoAnzeige.farbig = farbig
        scope.launch { settings.update { it.copy(logosFarbig = farbig) } }
    }
    fun setLogoRound(rund: Boolean) {
        app.tryfolio.ui.LogoAnzeige.rund = rund
        scope.launch { settings.update { it.copy(logoRund = rund) } }
    }
    fun setRemoveLogoBackground(entfernen: Boolean) {
        app.tryfolio.ui.LogoAnzeige.hintergrundEntfernen = entfernen
        scope.launch { settings.update { it.copy(logoHintergrundEntfernen = entfernen) } }
    }
    fun setDividers(an: Boolean) {
        app.tryfolio.ui.LogoAnzeige.trennlinien = an
        scope.launch { settings.update { it.copy(trennlinien = an) } }
    }

    // ------------------------------------------------------------ Cash

    fun deposit(amount: Double) {
        if (!amount.isFinite() || amount <= 0) { _toast.value = S.invalidAmount; return }
        store.update { Trading.deposit(it, amount) }
        _toast.value = S.depositedToast(Fmt.parseEuroAmount(amount))
    }

    fun withdraw(amount: Double): Boolean {
        var ok = false
        var msg: String? = null
        store.update { acc ->
            val r = Trading.withdraw(acc, amount)
            ok = r.ok
            msg = errorText(r.error, r.extra) ?: S.withdrawnToast(Fmt.parseEuroAmount(amount))
            r.account
        }
        _toast.value = msg
        return ok
    }

    // Available for withdrawals: balance minus reserved amounts of open buy orders.
    fun withdrawable(): Double = account.value.frei.coerceAtLeast(0.0)

    // ------------------------------------------------------------ Savings plans

    fun addPlan(symbol: String, name: String, amount: Double, day: Int, interval: PlanInterval = PlanInterval.MONTHLY, uhrzeit: Int = -1): Boolean {
        if (!amount.isFinite() || amount < 1.0 || amount > 10_000.0 || day !in 1..31 || symbol.isBlank()) {
            _toast.value = S.invalidPlan; return false
        }
        val now = System.currentTimeMillis()
        store.update {
            it.copy(plans = it.plans + SavingsPlan(Trading.newId("plan", now), symbol, name, amount, day, createdAt = now, interval = interval,
                uhrzeit = uhrzeit.takeIf { u -> u in 0 until 24 * 60 } ?: -1))
        }
        _toast.value = S.planCreated
        return true
    }

    fun updatePlan(id: String, amount: Double? = null, interval: PlanInterval? = null, day: Int? = null, paused: Boolean? = null, uhrzeit: Int? = null) {
        store.update { acc ->
            acc.copy(plans = acc.plans.map { p ->
                if (p.id != id) p else p.copy(
                    amount = amount ?: p.amount,
                    interval = interval ?: p.interval,
                    dayOfMonth = day ?: p.dayOfMonth,
                    paused = paused ?: p.paused,
                    uhrzeit = uhrzeit?.let { u -> if (u in 0 until 24 * 60) u else -1 } ?: p.uhrzeit,
                ).let { neu -> if (p.paused && !neu.paused) Trading.resumePlan(neu, System.currentTimeMillis()) else neu }
            })
        }
        _toast.value = when {
            paused == true -> S.planPaused
            paused == false -> S.planResumed
            else -> S.planChanged
        }
    }

    fun removePlan(id: String) {
        store.update { it.copy(plans = it.plans.filter { p -> p.id != id }) }
        _toast.value = S.planDeleted
    }

    // ------------------------------------------------------------ Price alerts

    fun addAlert(symbol: String, name: String, target: Double): Boolean {
        val price = quotes.value[symbol]?.price ?: 0.0
        if (!target.isFinite() || target <= 0 || price <= 0) { _toast.value = S.invalidPrice; return false }
        if (kotlin.math.abs(target - price) < 1e-9) { _toast.value = S.targetEqualsPrice; return false }
        val now = System.currentTimeMillis()
        store.update {
            it.copy(alerts = it.alerts + PriceAlert(Trading.newId("alert", now), symbol, name, target, above = target > price, createdAt = now, referencePrice = price))
        }
        _toast.value = S.alertSet
        return true
    }

    // Alert on the daily move: reports as soon as the price moves by at least prozent in one day.
    fun addMoveAlert(symbol: String, name: String, prozent: Double): Boolean {
        if (!prozent.isFinite() || prozent < 0.5 || prozent > 50) { _toast.value = S.alertMoveUngueltig; return false }
        val now = System.currentTimeMillis()
        val price = quotes.value[symbol]?.price ?: 0.0
        store.update {
            it.copy(alerts = it.alerts + PriceAlert(Trading.newId("alert", now), symbol, name, 0.0, above = true, createdAt = now,
                referencePrice = price, tagesProzent = prozent))
        }
        _toast.value = S.alertSet
        return true
    }

    // Alert of a further type (see Alarmarten); only one per security and type.
    fun addKindAlert(symbol: String, name: String, art: String): Boolean {
        if (art !in app.tryfolio.engine.Alarmarten.ALLE) return false
        if (account.value.alerts.any { it.symbol == symbol && it.art == art }) { _toast.value = S.alertSet; return true }
        val now = System.currentTimeMillis()
        val price = quotes.value[symbol]?.price ?: 0.0
        store.update {
            it.copy(alerts = it.alerts + PriceAlert(Trading.newId("alert", now), symbol, name, 0.0, above = true, createdAt = now, referencePrice = price, art = art))
        }
        _toast.value = S.alertSet
        return true
    }

    fun removeAlert(id: String) {
        store.update { it.copy(alerts = it.alerts.filter { a -> a.id != id }) }
    }

    // Bell per security: turn types (Alarmarten.ALLE, Wertglocke.BEWEGUNG) on or off, in one booking and without a note.
    fun setStockAlertKinds(symbol: String, name: String, arten: Collection<String>, an: Boolean) {
        if (symbol.isBlank() || arten.isEmpty()) return
        val now = System.currentTimeMillis()
        val kurs = quotes.value[symbol]?.price ?: 0.0
        store.update { acc ->
            var n = 0
            acc.copy(alerts = app.tryfolio.engine.Wertglocke.toggleBellAlerts(acc.alerts, symbol, arten, an) { art ->
                PriceAlert(
                    Trading.newId("alert", now) + "-" + n++, symbol, name, 0.0, above = true, createdAt = now, referencePrice = kurs,
                    art = art.takeIf { it != app.tryfolio.engine.Wertglocke.BEWEGUNG }.orEmpty(),
                    tagesProzent = when (art) {
                        app.tryfolio.engine.Wertglocke.BEWEGUNG -> app.tryfolio.engine.Wertglocke.BEWEGUNG_STANDARD
                        app.tryfolio.engine.Alarmarten.SIGMA -> SigmaAlarm.Stufe.AUSGEWOGEN.prozent
                        else -> 0.0
                    },
                    sigma = if (art == app.tryfolio.engine.Alarmarten.SIGMA) SigmaAlarm.Stufe.AUSGEWOGEN.sigma else 0.0,
                    zeitkritisch = AlarmAktionen.isTimeCritical(acc.alerts, symbol),
                )
            })
        }
    }

    // Set the threshold of the daily move of a security (turns the type on if missing).
    fun setMoveAlert(symbol: String, name: String, prozent: Double) {
        if (symbol.isBlank() || !prozent.isFinite() || prozent < 0.5 || prozent > 50) return
        val now = System.currentTimeMillis()
        val kurs = quotes.value[symbol]?.price ?: 0.0
        store.update { acc ->
            acc.copy(alerts = app.tryfolio.engine.Wertglocke.setMoveAlert(acc.alerts, symbol, prozent) {
                PriceAlert(Trading.newId("alert", now), symbol, name, 0.0, above = true, createdAt = now, referencePrice = kurs)
            })
        }
    }

    // Set or change a reminder for a date of the events (Alarmarten.QUARTAL or EXDIV) with lead time in days.
    fun setEventReminder(symbol: String, name: String, art: String, vorlaufTage: Int) {
        if (symbol.isBlank() || !app.tryfolio.engine.Terminerinnerung.isDateAlertKind(art)) return
        val now = System.currentTimeMillis()
        val kurs = quotes.value[symbol]?.price ?: 0.0
        store.update { acc ->
            acc.copy(alerts = app.tryfolio.engine.Terminerinnerung.setTo(acc.alerts, symbol, art, vorlaufTage) {
                PriceAlert(Trading.newId("alert", now), symbol, name, 0.0, above = true, createdAt = now, referencePrice = kurs, art = art)
            })
        }
    }

    // Remove the reminder for a date.
    fun removeEventReminder(symbol: String, art: String) {
        store.update { it.copy(alerts = app.tryfolio.engine.Terminerinnerung.removeEntry(it.alerts, symbol, art)) }
    }

    // Remove all alerts of a security (bell off).
    fun turnBellOff(symbol: String) {
        store.update { it.copy(alerts = it.alerts.filter { a -> a.symbol != symbol }) }
    }

    // ------------------------------------------------------------ BaFin: directors' dealings and voting rights (since 5.5)

    private val bafinDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "bafin.json")) }
    private val bafinLock = kotlinx.coroutines.sync.Mutex()
    private val bafinRundeLock = kotlinx.coroutines.sync.Mutex()
    private val bafinNetz by lazy { MarketApi() }
    private val _bafin = MutableStateFlow<app.tryfolio.market.Bafin.Datei?>(null)

    // State stored on the device and fetched by the app itself; null as long as not loaded.
    val bafin: StateFlow<app.tryfolio.market.Bafin.Datei?> = _bafin.asStateFlow()

    // Directors' dealings count for twelve months, as in the BaFin database. Kept somewhat longer, because the card
    // shows one year since 5.93 and the state is computed in UTC.
    private fun bafinSinceDay(): String = app.tryfolio.engine.Uhr.heute().minusDays(400).toString()

    private fun bafinState(): app.tryfolio.market.Bafin.Datei {
        _bafin.value?.let { return it }
        val eigen = runCatching { app.tryfolio.market.Bafin.readFrom(bafinDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
            ?: app.tryfolio.market.Bafin.Datei()
        val d = eigen.copy(eigengeschaefte = app.tryfolio.market.Bafin.mergeTrades(emptyList(), eigen.eigengeschaefte, bafinSinceDay()))
        _bafin.value = d
        return d
    }

    // Sources that rest until the next start after several failures (backfillInsiders): number of consecutive failures
    private val nachholFehler = ConcurrentHashMap<String, Int>()

    // Load state; with netz at most every twelve hours (neu: immediately) catch up the filings of the last month at BaFin.
    // Without a state the first fetch gets the twelve months in stages (each call one stage, backfillInsiders keeps calling) until
    // nachholVon is empty. The voting rights shares come at most once a day. With netz = false only load the state.
    // Computation (merging, filtering, reading the answers) off the main thread, so that the page does not stutter while loading (0.68);
    // the state is locked only briefly, the fetch itself runs under bafinRundeLock.
    // With isin additionally the filings of this issuer of the last twelve months (at most every twelve hours per ISIN),
    // so that an opened stock does not wait for the catching up of all persons.
    suspend fun loadBafin(neu: Boolean = false, netz: Boolean = true, isin: String = ""): app.tryfolio.market.Bafin.Datei = withContext(Dispatchers.Default) {
        val d = bafinLock.withLock { withContext(Dispatchers.IO) { bafinState() } }
        if (!netz) return@withContext d
        bafinRundeLock.withLock {
            val akt = bafinLock.withLock { _bafin.value ?: d }
            val jetzt = System.currentTimeMillis()
            val nachholen = akt.nachholVon.isNotEmpty() || (akt.abgerufen == 0L && akt.eigengeschaefte.isEmpty())
            val faellig = if (nachholen) jetzt - akt.abgerufen >= 3_000L else neu || jetzt - akt.abgerufen >= 12 * 3_600_000L
            val srFaellig = jetzt - akt.stimmrechteAbgerufen >= 24 * 3_600_000L
            val isinFaellig = isin.isNotBlank() && jetzt - (bafinIsinZeit[isin] ?: 0L) >= 12 * 3_600_000L
            if (!faellig && !srFaellig && !isinFaellig) return@withLock akt
            var n = akt
            if (isinFaellig) {
                val e = runCatching { fetchBafinByIsin(n, isin) }.getOrNull()
                if (e != null) { n = e; bafinIsinZeit[isin] = jetzt }
            }
            if (faellig) {
                val etappe = runCatching { bafinStage(n) }.getOrNull()
                app.tryfolio.market.Quellen.contentParsed("bafin", etappe != null)
                nachholFehler.merge("bafin", if (etappe == null) 1 else 0) { alt, neuer -> if (neuer == 0) 0 else alt + neuer }
                if (etappe != null) n = etappe
            }
            if (srFaellig) {
                val roh = runCatching { bafinNetz.fileOf(app.tryfolio.market.Bafin.STIMMRECHTE_ADRESSE, max = 12_000_000) }.getOrNull()
                val liste = roh?.let { r -> withContext(Dispatchers.Default) { app.tryfolio.market.Bafin.parseVotingRights(r) } }.orEmpty()
                // Without an answer the previous state remains, the next attempt follows after three hours
                n = if (liste.isEmpty()) n.copy(stimmrechteAbgerufen = jetzt - 21 * 3_600_000L) else n.copy(stimmrechte = liste, stimmrechteAbgerufen = jetzt)
            }
            if (n === akt) return@withLock akt
            bafinLock.withLock { _bafin.value = n }
            withContext(Dispatchers.IO) { runCatching { bafinDatei.writeOut(app.tryfolio.market.Bafin.writeOut(n).toByteArray(Charsets.UTF_8)) } }
            n
        }
    }

    private val bafinIsinZeit = ConcurrentHashMap<String, Long>()

    // Fetch pages of the persons and, for new filings, the details: at most grenze fetches, one after another with a short pause.
    // Returns the filings and the ids that remained open.
    private suspend fun fetchBafinFilings(
        d: app.tryfolio.market.Bafin.Datei, personen: List<String>, grenze: Int, seite: suspend (String) -> String?,
    ): Pair<List<app.tryfolio.market.Bafin.Geschaeft>, List<String>> {
        val bekannt = d.eigengeschaefte.associateBy { it.id }
        var offen = personen
        var abrufe = 0
        // Persons without an answer (network gone, throttling) remain open; after three failures in a row the stage ends
        val ausgefallen = ArrayList<String>()
        var inFolge = 0
        val aus = ArrayList<app.tryfolio.market.Bafin.Geschaeft>()
        while (offen.isNotEmpty() && abrufe < grenze && inFolge < 3) {
            val p = offen.first()
            offen = offen.drop(1)
            abrufe++
            val html = seite(app.tryfolio.market.Bafin.bafinPersonUrl(p))
            if (html == null) { ausgefallen += p; inFolge++; continue }
            inFolge = 0
            for ((emittent, g) in app.tryfolio.market.Bafin.messagesOf(html, p)) {
                val alt = bekannt[g.id]
                aus += if (alt?.vol != null) g.copy(k = alt.k, preis = alt.preis, vol = alt.vol, w = alt.w)
                else { abrufe++; seite(app.tryfolio.market.Bafin.bafinDetailUrl(emittent, g.id))?.let { app.tryfolio.market.Bafin.parseTradeDetails(it, g) } ?: g }
            }
        }
        return aus to offen + ausgefallen
    }

    // Filings of an issuer of the last twelve months: search pages for the ISIN, then the persons whose filings are still missing.
    // null if the search does not answer.
    private suspend fun fetchBafinByIsin(d: app.tryfolio.market.Bafin.Datei, isin: String): app.tryfolio.market.Bafin.Datei? {
        val kopf = mapOf("Accept" to "text/html")
        // 404: the page does not exist (any more), that is an answer
        suspend fun pageFor(url: String): String? { delay(250); return bafinNetz.buildRequest(url, kopf).let { if (it.code == 404) "" else it.takeIf { a -> a.ok }?.text } }
        val erste = pageFor(app.tryfolio.market.Bafin.searchUrl(1, app.tryfolio.market.Bafin.ZEITRAUM_ALLE, isin)) ?: return null
        val personen = LinkedHashSet(app.tryfolio.market.Bafin.personsOf(erste))
        for (s in 2..app.tryfolio.market.Bafin.lastPageNumber(erste, 10)) {
            pageFor(app.tryfolio.market.Bafin.searchUrl(s, app.tryfolio.market.Bafin.ZEITRAUM_ALLE, isin))?.let { personen += app.tryfolio.market.Bafin.personsOf(it) }
        }
        // Filings without volume arrived without their details and are fetched again
        val bekannteKennungen = d.eigengeschaefte.filter { it.vol != null }.mapTo(HashSet()) { it.pid }
        val (aus, _) = fetchBafinFilings(d, personen.filter { it !in bekannteKennungen }, 80, ::pageFor)
        return d.copy(eigengeschaefte = app.tryfolio.market.Bafin.mergeTrades(d.eigengeschaefte, aus, bafinSinceDay()))
    }

    // One stage: the first time remember the ids of all persons of the last twelve months (newest first), otherwise the
    // persons with filings in the last month; then fetch from this list the pages of the persons and, for new filings, the
    // details, at most ETAPPE fetches. What remains open is in offen. One after another with a short pause, the database
    // has no interface for bulk fetches. null if the search does not answer.
    private suspend fun bafinStage(d: app.tryfolio.market.Bafin.Datei): app.tryfolio.market.Bafin.Datei? {
        val etappe = 70
        val kopf = mapOf("Accept" to "text/html")
        // 404: the page does not exist (any more), that is an answer
        suspend fun pageFor(url: String): String? { delay(250); return bafinNetz.buildRequest(url, kopf).let { if (it.code == 404) "" else it.takeIf { a -> a.ok }?.text } }
        val heute = app.tryfolio.engine.Uhr.heute()
        // Filings without volume arrived without their details and are fetched again
        val bekannteKennungen = d.eigengeschaefte.filter { it.vol != null }.mapTo(HashSet()) { it.pid }
        var offen = d.offen
        var nachholVon = d.nachholVon
        if (offen.isEmpty()) {
            val alles = nachholVon.isEmpty() && d.abgerufen == 0L && d.eigengeschaefte.isEmpty()
            val zeitraum = if (alles) app.tryfolio.market.Bafin.ZEITRAUM_ALLE else app.tryfolio.market.Bafin.ZEITRAUM_MONAT
            val erste = pageFor(app.tryfolio.market.Bafin.searchUrl(1, zeitraum)) ?: return null
            val personen = LinkedHashSet(app.tryfolio.market.Bafin.personsOf(erste))
            for (s in 2..app.tryfolio.market.Bafin.lastPageNumber(erste, if (alles) 150 else 50)) {
                pageFor(app.tryfolio.market.Bafin.searchUrl(s, zeitraum))?.let { personen += app.tryfolio.market.Bafin.personsOf(it) }
            }
            offen = personen.filter { it !in bekannteKennungen }
            nachholVon = heute.minusDays(if (alles) 365 else 31).toString()
        }
        val (aus, rest) = fetchBafinFilings(d, offen, etappe, ::pageFor)
        offen = rest
        val liste = app.tryfolio.market.Bafin.mergeTrades(d.eigengeschaefte, aus, bafinSinceDay())
        val jetzt = System.currentTimeMillis()
        if (offen.isNotEmpty()) return d.copy(eigengeschaefte = liste, offen = offen, nachholVon = nachholVon, abgerufen = jetzt)
        // Done: the state reaches up to today. The period begins on day nachholVon; if the previous state lies before it, a gap remains.
        val (neuStand, luecke) = app.tryfolio.engine.Luecke.rangeAfterFetch(d.stand, d.gapIn(), nachholVon, heute.toString())
        return d.copy(
            eigengeschaefte = liste, offen = emptyList(), nachholVon = "", stand = maxOf(d.stand, neuStand), abgerufen = jetzt,
            lueckeVon = luecke?.von.orEmpty(), lueckeBis = luecke?.bis.orEmpty(),
        )
    }

    private val isinSymbole = ConcurrentHashMap<String, String>()

    // Exchange symbol for an ISIN: known, from catalog and company data, otherwise Yahoo search (German listing first).
    // If Yahoo does not know the ISIN (such as some ADRs), the id search maps it via OpenFIGI.
    suspend fun lookupSymbolByIsin(isin: String, bekannt: String? = null): String? {
        bekannt?.takeIf { it.isNotBlank() }?.let { return it }
        if (isin.isBlank()) return null
        isinSymbole[isin]?.let { return it }
        // A WKN (six characters) does not go into the free Yahoo search: there "716460" (SAP) hits an identically
        // named Taiwan symbol 716460.TWO. It is mapped directly via the id search (OpenFIGI).
        val istWkn = isin.length == 6
        // German securities: ISIN = DE000 + WKN + check digit. Thus catalog and ISIN search also work for the WKN.
        val wknIsin = if (istWkn) app.tryfolio.engine.BrokerPdfImport.isinFromWkn(isin) else null
        fun fitsTo(i: String) = i == isin || (wknIsin != null && i == wknIsin)
        val s = app.tryfolio.engine.IsinKatalog.symbolForExchange(wknIsin ?: isin)
            ?: Symbols.all.firstOrNull { fitsTo(it.isin) }?.symbol
            ?: companies.value.values.firstOrNull { fitsTo(it.isin) }?.symbol
            ?: (if (istWkn && wknIsin == null) emptyList() else runCatching { market.searchYahoo(wknIsin ?: isin) }.getOrDefault(emptyList())).let { h ->
                h.firstOrNull { it.symbol.endsWith(".DE") } ?: h.firstOrNull { it.symbol.endsWith(".F") } ?: h.firstOrNull()
            }?.symbol
            // Commerzbank documents name only the WKN (six characters): then it is searched as a WKN
            // The WKN is a German identifier (documents of German banks): German trading venues first, independent of residence
            ?: runCatching { market.identifierSearch(isin, istWkn, if (istWkn) "DE" else settingsFlow.value.land) }.onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList()).firstOrNull()?.symbol
        s?.let { isinSymbole[isin] = it }
        return s
    }

    // ------------------------------------------------------------ FDA: approvals and recalls (since 5.9)

    private val _fda = MutableStateFlow<Map<String, app.tryfolio.market.Fda.Ergebnis>>(emptyMap())

    // Per symbol the last fetched approvals and recalls of the last twelve months.
    val fda: StateFlow<Map<String, app.tryfolio.market.Fda.Ergebnis>> = _fda.asStateFlow()

    // Approvals and recalls of a company, at most once a day per symbol (up to ten small fetches).
    suspend fun loadFda(symbol: String, firma: String): app.tryfolio.market.Fda.Ergebnis? {
        val jetzt = System.currentTimeMillis()
        _fda.value[symbol]?.takeIf { jetzt - it.abgerufen < 24 * 3_600_000L }?.let { return it }
        val namen = app.tryfolio.market.Fda.namesOf(firma).filter { it.isNotBlank() }
        if (namen.isEmpty()) return null
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val von = heute.minusDays(365).toString()
        val bis = heute.toString()
        val netz = MarketApi()
        suspend fun text(url: String) = runCatching { netz.buildRequest(url).let { if (it.code == 404) "{}" else it.takeIf { a -> a.ok }?.text } }.getOrNull()
        val e = coroutineScope {
            val zul = namen.map { it.substringBefore(' ') }.distinct().take(4).map { wort ->
                async { text(app.tryfolio.market.Fda.approvalUrl(wort, von, bis))?.let { app.tryfolio.market.Fda.parseApprovals(it, namen, von, bis) } }
            }
            val rr = namen.take(3).flatMap { n -> listOf(false, true).map { g -> async { text(app.tryfolio.market.Fda.recallUrl(g, n, von, bis))?.let { app.tryfolio.market.Fda.parseRecalls(it, namen, g) } } } }
            val z = zul.awaitAll()
            val r = rr.awaitAll()
            // Without a single answer remember nothing, so that it is tried again later
            if (z.all { it == null } && r.all { it == null }) null
            else (z.any { it == null } || r.any { it == null }).let { luecke -> app.tryfolio.market.Fda.Ergebnis(
                z.filterNotNull().flatten().distinctBy { it.marke.ifBlank { it.nummer } + it.tag + it.art }.sortedByDescending { it.tag },
                r.filterNotNull().flatten().distinctBy { it.nummer }.sortedByDescending { it.tag },
                // If a query failed, the result applies only for ten minutes
                if (luecke) jetzt - 24 * 3_600_000L + 600_000L else jetzt,
            ) }
        } ?: return _fda.value[symbol]
        _fda.value = _fda.value + (symbol to e)
        return e
    }

    // ------------------------------------------------------------ Short positions per country (FR since 5.8, SE and GB since 5.9)

    private fun shortPositionFile(land: String) = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "leerpositionen_${land.lowercase()}.json"))
    private val lpLock = kotlinx.coroutines.sync.Mutex()
    private val lpNetz by lazy { MarketApi() }
    private val _leerpositionen = MutableStateFlow<Map<String, app.tryfolio.market.Leerpositionen.Datei>>(emptyMap())

    // Per country the bundled or last fetched state, the newer one wins; empty as long as nothing is loaded.
    val leerpositionen: StateFlow<Map<String, app.tryfolio.market.Leerpositionen.Datei>> = _leerpositionen.asStateFlow()

    private fun shortPositionState(land: String): app.tryfolio.market.Leerpositionen.Datei {
        _leerpositionen.value[land]?.let { return it }
        val beigelegt = runCatching { app.tryfolio.market.Leerpositionen.readFrom(app.tryfolio.plattform.Plattform.asset("copytrading/leerpositionen_${land.lowercase()}.json").decodeToString()) }.getOrNull()
            ?: app.tryfolio.market.Leerpositionen.Datei(land = land)
        val eigen = runCatching { app.tryfolio.market.Leerpositionen.readFrom(shortPositionFile(land).readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        val d = (if (eigen != null && eigen.stand >= beigelegt.stand) eigen else beigelegt.copy(abgerufen = eigen?.abgerufen ?: 0L)).copy(land = land)
        _leerpositionen.value = _leerpositionen.value + (land to d)
        return d
    }

    // Load the state of a country and fetch anew at most once a day: France the whole list of the AMF (a few MB),
    // Sweden the open positions of the FI, the United Kingdom the current and the earlier aggregate list of the FCA.
    suspend fun loadShortPositions(land: String, netz: Boolean = true): app.tryfolio.market.Leerpositionen.Datei = lpLock.withLock {
        val d = withContext(Dispatchers.IO) { shortPositionState(land) }
        val jetzt = System.currentTimeMillis()
        if (!netz || jetzt - d.abgerufen < 24 * 3_600_000L) return@withLock d
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val titel: Map<String, app.tryfolio.market.Leerpositionen.Titel> = when (land) {
            "FR" -> runCatching { lpNetz.fileOf(app.tryfolio.market.Leerpositionen.ADRESSE, max = 40_000_000) }.getOrNull()
                ?.let { withContext(Dispatchers.Default) { app.tryfolio.market.Leerpositionen.evaluate(it.decodeToString(), heute) } }.orEmpty()
            "NO" -> runCatching { lpNetz.fileOf(app.tryfolio.market.Leerpositionen.NO_AKTUELL, max = 8_000_000) }.getOrNull()
                ?.let { roh -> withContext(Dispatchers.Default) { app.tryfolio.market.Leerpositionen.parseNorwayShorts(roh.decodeToString(), heute) } }.orEmpty()
            "SE" -> runCatching { lpNetz.fileOf(app.tryfolio.market.Leerpositionen.FI_AKTUELL, max = 10_000_000) }.getOrNull()
                ?.let { roh -> withContext(Dispatchers.Default) { app.tryfolio.market.Leerpositionen.currentFinnishShorts(roh).takeIf { it.isNotEmpty() }?.let { app.tryfolio.market.Leerpositionen.rollForward(d.titel, it, heute) } } }.orEmpty()
            else -> emptyMap()
        }
        // Without an answer the fetch does not count as done: the next attempt follows after three hours instead of only the next day
        val n = if (titel.isEmpty()) d.copy(abgerufen = jetzt - 21 * 3_600_000L) else app.tryfolio.market.Leerpositionen.Datei(stand = heute.toString(), titel = titel, abgerufen = jetzt, land = land)
        _leerpositionen.value = _leerpositionen.value + (land to n)
        withContext(Dispatchers.IO) { runCatching { shortPositionFile(land).writeOut(app.tryfolio.market.Leerpositionen.writeOut(n).toByteArray(Charsets.UTF_8)) } }
        n
    }

    // ------------------------------------------------------------ Insider trades of further countries (SE since 5.8, others since 5.9)

    private fun euInsiderFile(land: String) = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "insider_${land.lowercase()}.json"))
    private val euLock = kotlinx.coroutines.sync.Mutex()
    private val euRundeLock = kotlinx.coroutines.sync.Mutex()
    private val euNetz by lazy { MarketApi() }
    private val _euInsider = MutableStateFlow<Map<String, app.tryfolio.market.EuInsider.Datei>>(emptyMap())

    // Per country the state stored on the device and fetched by the app itself; empty as long as nothing is loaded.
    val euInsider: StateFlow<Map<String, app.tryfolio.market.EuInsider.Datei>> = _euInsider.asStateFlow()

    private fun euInsiderState(land: String): app.tryfolio.market.EuInsider.Datei {
        _euInsider.value[land]?.let { return it }
        val gelesenRoh = runCatching { app.tryfolio.market.EuInsider.readFrom(euInsiderFile(land).readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        // The pre-release of 0.80 read „of the“ as a name for Novo Nordisk: discard such entries and fetch the filings anew
        val eigen = gelesenRoh?.let { e ->
            val falsch = e.geschaefte.filter { it.p.trim().equals("of the", ignoreCase = true) }
            if (falsch.isEmpty()) e
            else {
                val ids = falsch.mapTo(HashSet()) { it.id }
                e.copy(geschaefte = e.geschaefte - falsch.toSet(), gelesen = e.gelesen.filter { it !in ids }, je = emptyMap())
            }
        } ?: app.tryfolio.market.EuInsider.Datei(land = land)
        val d = eigen.copy(land = land, geschaefte = app.tryfolio.market.EuInsider.mergeTrades(emptyList(), eigen.geschaefte, secSinceDay()))
        _euInsider.value = _euInsider.value + (land to d)
        return d
    }

    // Period that the first fetch of a country catches up: Sweden and Switzerland one year (one fetch per month), France and
    // the Netherlands half a year (one fetch per filing, in stages).
    private fun euBackfillDays(land: String): Long = if (land == "FR" || land == "NL") 180L else 365L

    // Filings per stage in France and the Netherlands when a longer period has to be caught up.
    private val euEtappe = 60

    // Sweden: the export of the FI, in sections of 31 days, so that it stays small.
    private suspend fun fetchSwedenInsiders(von: java.time.LocalDate, heute: java.time.LocalDate): List<app.tryfolio.market.EuInsider.Geschaeft>? {
        val aus = ArrayList<app.tryfolio.market.EuInsider.Geschaeft>()
        var tag = von
        while (!tag.isAfter(heute)) {
            val bis = minOf(tag.plusDays(30), heute)
            val roh = euNetz.fileOf(app.tryfolio.market.EuInsider.exportUrl(tag.toString(), bis.toString())) ?: return null
            aus += withContext(Dispatchers.Default) { app.tryfolio.market.EuInsider.parseSwedishTrades(app.tryfolio.market.EuInsider.text(roh)) }
            tag = bis.plusDays(1)
            if (!tag.isAfter(heute)) delay(300)
        }
        return aus
    }

    // New filings of a country since von; null if the source was not reachable.
    private suspend fun refreshEuInsiders(land: String, d: app.tryfolio.market.EuInsider.Datei, von: java.time.LocalDate, heute: java.time.LocalDate, etappen: Boolean): List<app.tryfolio.market.EuInsider.Geschaeft>? {
        val q = app.tryfolio.market.InsiderQuellen.networkOf(euNetz)
        val bekannt = d.gelesen.toHashSet()
        val max = if (etappen) euEtappe else 150
        return runCatching {
            when (land) {
                "SE" -> fetchSwedenInsiders(von, heute)
                "FR" -> app.tryfolio.market.InsiderQuellen.fetchAmfTrades(q, von.toString(), heute.toString(), bekannt, max = max)
                "NL" -> app.tryfolio.market.InsiderQuellen.fetchAfmTrades(q, von.toString(), bekannt, max = max)
                "CH" -> app.tryfolio.market.InsiderWelt.fetchSixTrades(q, von.toString(), heute.toString())
                else -> null
            }
        }.getOrNull()
    }

    // Whether something still has to be caught up for a country: never fetched, stages open or the state is more than 60 days old.
    private fun needsEuBackfill(d: app.tryfolio.market.EuInsider.Datei): Boolean {
        if (d.nachholVon.isNotEmpty() || d.abgerufen == 0L) return true
        val stand = runCatching { java.time.LocalDate.parse(d.stand) }.getOrNull() ?: return true
        return stand.isBefore(app.tryfolio.engine.Uhr.heute().minusDays(60))
    }

    // Load the state of a country and at most every twelve hours catch up the filings since the state. Without a state or with a
    // state older than 60 days the fetch gets the period of euBackfillDays days (France, Netherlands: in stages, each
    // call one stage, backfillInsiders keeps calling) until nachholVon is empty.
    // Computation (merging, filtering, reading the answers) off the main thread, so that the page does not stutter while loading (0.68);
    // the state is locked only briefly, the fetch itself runs under euRundeLock.
    suspend fun loadEuInsiders(land: String, netz: Boolean = true): app.tryfolio.market.EuInsider.Datei = withContext(Dispatchers.Default) {
        val d = euLock.withLock { withContext(Dispatchers.IO) { euInsiderState(land) } }
        if (!netz) return@withContext d
        euRundeLock.withLock {
            val akt = euLock.withLock { euInsiderState(land) }
            val jetzt = System.currentTimeMillis()
            val heute = app.tryfolio.engine.Uhr.heute()
            val nachholen = akt.nachholVon.isNotEmpty()
            if (jetzt - akt.abgerufen < (if (nachholen) 3_000L else 12 * 3_600_000L)) return@withLock akt
            val horizont = heute.minusDays(euBackfillDays(land))
            val von = if (nachholen) runCatching { java.time.LocalDate.parse(akt.nachholVon) }.getOrNull() ?: horizont
                else runCatching { java.time.LocalDate.parse(akt.stand).minusDays(3) }.getOrNull()?.let { maxOf(it, horizont) } ?: horizont
            val etappen = nachholen || von.isBefore(heute.minusDays(60))
            val frisch = refreshEuInsiders(land, akt, von, heute, etappen)
            // Answer of the source readable or not (page Datenquellen: last fetched validly)
            app.tryfolio.market.Quellen.contentParsed("insider-" + land.lowercase(), frisch != null)
            nachholFehler.merge("eu-$land", if (frisch == null) 1 else 0) { alt, neuer -> if (neuer == 0) 0 else alt + neuer }
            // Without an answer a stored state waits twelve hours; without a state and in stages the next attempt follows immediately
            if (frisch == null) return@withLock if (nachholen || akt.abgerufen == 0L) akt
                else euLock.withLock { akt.copy(abgerufen = jetzt).also { _euInsider.value = _euInsider.value + (land to it) } }
            euLock.withLock {
                // In the meantime a single query or an import may have changed the state
                val jetzige = withContext(Dispatchers.IO) { euInsiderState(land) }
                val liste = app.tryfolio.market.EuInsider.mergeTrades(jetzige.geschaefte, frisch.filter { it.isin.isNotEmpty() }, secSinceDay())
                val neueIds = frisch.map { it.id }.filter { it.isNotEmpty() }
                val gelesen = (jetzige.gelesen + neueIds).distinct().takeLast(30_000)
                val unvollstaendig = etappen && (land == "FR" || land == "NL") && neueIds.distinct().size >= euEtappe
                val n = if (unvollstaendig) jetzige.copy(geschaefte = liste, abgerufen = jetzt, gelesen = gelesen, nachholVon = von.toString())
                else {
                    // The fetch covers from von until today; if the state lies further back, a gap remains
                    val (neuStand, luecke) = app.tryfolio.engine.Luecke.rangeAfterFetch(jetzige.stand, jetzige.gapIn(), von.toString(), heute.toString())
                    jetzige.copy(
                        geschaefte = liste, stand = maxOf(jetzige.stand, neuStand), abgerufen = jetzt, gelesen = gelesen,
                        lueckeVon = luecke?.von.orEmpty(), lueckeBis = luecke?.bis.orEmpty(), nachholVon = "",
                    )
                }
                _euInsider.value = _euInsider.value + (land to n)
                withContext(Dispatchers.IO) { runCatching { euInsiderFile(land).writeOut(app.tryfolio.market.EuInsider.writeOut(n).toByteArray(Charsets.UTF_8)) } }
                n
            }
        }
    }

    // ------------------------------------------------------------ Insider trades per stock: India and Hong Kong (since 5.9), Australia only via import

    private val _weltInsider = MutableStateFlow<Map<String, Pair<String, List<app.tryfolio.market.EuInsider.Geschaeft>>>>(emptyMap())
    private val weltZeit = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Per symbol country and trades: from the filings stored on the device (imported by the user or fetched per stock);
    // new ones are fetched at most every twelve hours and, after an import, only since its state.
    val weltInsider: StateFlow<Map<String, Pair<String, List<app.tryfolio.market.EuInsider.Geschaeft>>>> = _weltInsider.asStateFlow()

    // Take over register data downloaded by the user (BSE, Consob, converted SEDI reports); they stay
    // on the device. Returns the message for the note.
    suspend fun registerImport(daten: ByteArray): String {
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        return when (val e = withContext(Dispatchers.Default) { app.tryfolio.market.RegisterImport.recognize(daten, heute) }) {
            is app.tryfolio.market.RegisterImport.Ergebnis.Insider -> euLock.withLock {
                val akt = withContext(Dispatchers.IO) { euInsiderState(e.land) }
                val n = akt.copy(
                    geschaefte = app.tryfolio.market.EuInsider.mergeTrades(akt.geschaefte, e.geschaefte, secSinceDay()),
                    stand = maxOf(akt.stand, e.stand), land = e.land,
                )
                _euInsider.value = _euInsider.value + (e.land to n)
                weltZeit.clear()
                withContext(Dispatchers.IO) { runCatching { euInsiderFile(e.land).writeOut(app.tryfolio.market.EuInsider.writeOut(n).toByteArray(Charsets.UTF_8)) } }
                S.imInsider(e.geschaefte.size, e.land)
            }
            is app.tryfolio.market.RegisterImport.Ergebnis.Leer -> lpLock.withLock {
                val neu = e.datei.copy(abgerufen = System.currentTimeMillis())
                // Bundesanzeiger: a list of the current positions continues the existing history, a file with
                // earlier filings replaces only the stocks it contains
                val d = if (neu.land != "DE") neu else {
                    val akt = withContext(Dispatchers.IO) { shortPositionState("DE") }
                    val offen = e.offen
                    if (offen != null) neu.copy(titel = app.tryfolio.market.Leerpositionen.rollForward(neu.titel + akt.titel, offen, heute), stand = maxOf(akt.stand, neu.stand))
                    else neu.copy(titel = akt.titel + neu.titel, stand = maxOf(akt.stand, neu.stand))
                }
                _leerpositionen.value = _leerpositionen.value + (d.land to d)
                withContext(Dispatchers.IO) { runCatching { shortPositionFile(d.land).writeOut(app.tryfolio.market.Leerpositionen.writeOut(d).toByteArray(Charsets.UTF_8)) } }
                S.imShort(d.titel.size, d.land)
            }
            // FCA (5.94): current and earlier list as a self-downloaded CSV; both stay stored raw, so that the
            // last loaded version of each list is evaluated together
            is app.tryfolio.market.RegisterImport.Ergebnis.Fca -> lpLock.withLock {
                val datei = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, if (e.historisch) "fca-historisch.csv" else "fca-aktuell.csv"))
                val andere = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, if (e.historisch) "fca-aktuell.csv" else "fca-historisch.csv"))
                withContext(Dispatchers.IO) { runCatching { datei.writeOut(e.text.toByteArray(Charsets.UTF_8)) } }
                val zweite = withContext(Dispatchers.IO) { runCatching { andere.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
                val aktuell = if (e.historisch) zweite.orEmpty() else e.text
                val historisch = if (e.historisch) e.text else zweite
                val titel = withContext(Dispatchers.Default) { app.tryfolio.market.Leerpositionen.evaluateFca(aktuell, historisch, heute) }
                val d = app.tryfolio.market.Leerpositionen.Datei(stand = heute.toString(), titel = titel, abgerufen = System.currentTimeMillis(), land = "GB")
                _leerpositionen.value = _leerpositionen.value + ("GB" to d)
                withContext(Dispatchers.IO) { runCatching { shortPositionFile("GB").writeOut(app.tryfolio.market.Leerpositionen.writeOut(d).toByteArray(Charsets.UTF_8)) } }
                S.imShort(d.titel.size, "GB")
            }
            is app.tryfolio.market.RegisterImport.Ergebnis.Unbekannt -> if (e.pdf) S.imPdf else S.imUnbekannt
        }
    }

    // Computation (merging, filtering, reading the answers) off the main thread, so that the page does not stutter while loading (0.68)
    suspend fun loadWorldInsiders(symbol: String, isin: String) = withContext(Dispatchers.Default) { computeWorldInsiders(symbol, isin) }

    private suspend fun computeWorldInsiders(symbol: String, isin: String) {
        // Chain of the authorities: home state first, then the exchange suffix; the first with filings applies
        val kandidaten = app.tryfolio.market.InsiderWelt.candidatesFor(symbol, isin)
        if (kandidaten.isEmpty()) return
        val firma = runCatching { profileFor(symbol)?.longName }.getOrNull().orEmpty()
        fun eigene(d: app.tryfolio.market.EuInsider.Datei, land: String, code: String) =
            d.geschaefte.filter { app.tryfolio.market.InsiderWelt.fitsTo(it, land, code, isin, firma) }
        var gespeichert: Pair<String, List<app.tryfolio.market.EuInsider.Geschaeft>>? = null
        for ((land, code) in kandidaten) {
            val d = euLock.withLock { withContext(Dispatchers.IO) { euInsiderState(land) } }
            val l = eigene(d, land, code)
            if (l.isNotEmpty()) { gespeichert = land to l; break }
        }
        _weltInsider.update { it + (symbol to (gespeichert ?: (kandidaten.first().first to emptyList()))) }
        val jetzt = System.currentTimeMillis()
        if (jetzt - (weltZeit[symbol] ?: 0L) < 12 * 3_600_000L) return
        weltZeit[symbol] = jetzt
        var erreicht = false
        for ((land, code) in kandidaten) {
            val l = fetchWorldCountry(symbol, isin, firma, land, code) { d -> eigene(d, land, code) } ?: continue
            erreicht = true
            if (l.isNotEmpty()) {
                _weltInsider.update { it + (symbol to (land to l)) }
                break
            }
        }
        if (!erreicht) weltZeit.remove(symbol)
    }

    // Fetch and save new filings of an authority for the stock; null if the source was not reachable,
    // otherwise the filings of the stock from the country state.
    private suspend fun fetchWorldCountry(
        symbol: String, isin: String, firma: String, land: String, code: String,
        eigene: (app.tryfolio.market.EuInsider.Datei) -> List<app.tryfolio.market.EuInsider.Geschaeft>,
    ): List<app.tryfolio.market.EuInsider.Geschaeft>? {
        val d = euLock.withLock { withContext(Dispatchers.IO) { euInsiderState(land) } }
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        // Europe (since 5.91): the first time one year, afterwards since the last fetch of this stock minus three days
        val europa = land in app.tryfolio.market.InsiderEuropa.LAENDER
        val ab = runCatching { java.time.LocalDate.parse(if (europa) d.je[symbol].orEmpty() else d.stand).minusDays(3) }.getOrNull()
        val e = withContext(Dispatchers.IO) {
            val netz = app.tryfolio.market.InsiderQuellen.networkOf(MarketApi())
            if (europa) runCatching { app.tryfolio.market.InsiderEuropa.fetchOrGet(netz, land, code, isin, firma, heute, ab, d.gelesen.toHashSet()) }.getOrNull()?.let { land to it }
            else runCatching { app.tryfolio.market.InsiderWelt.fetchCountryTrades(netz, land, code, isin, firma, heute, ab, settingsFlow.value.keyDart) }.getOrNull()
        } ?: return null
        // The same trade may be reported on NSE and BSE: person, day, quantity and type equal counts as duplicate
        // Without names (Brazil reports only the corporate body) the id of the row distinguishes
        fun tradeDedupKey(g: app.tryfolio.market.EuInsider.Geschaeft) = "${if (app.tryfolio.market.Nahestehend.isWarHeadline(g.p)) g.person else app.tryfolio.market.InsiderWelt.name(g.p)}|${g.d}|${g.n}|${g.art}" + if (g.p.isBlank()) "|${g.id}" else ""
        val n = euLock.withLock {
            val akt = withContext(Dispatchers.IO) { euInsiderState(land) }
            val bekannt = akt.geschaefte.map { tradeDedupKey(it) }.toHashSet()
            // Oman names no trading day: the id recognizes the same row in a later fetch
            val ids = akt.geschaefte.mapTo(HashSet()) { it.id }
            val neu = e.second.filter { tradeDedupKey(it) !in bekannt && (it.id.isEmpty() || it.id !in ids) }.distinctBy { if (it.d.isEmpty()) it.id else tradeDedupKey(it) }
            val n = akt.copy(
                geschaefte = app.tryfolio.market.EuInsider.mergeTrades(akt.geschaefte, neu, secSinceDay()),
                gelesen = (akt.gelesen + e.second.map { it.id }.filter { it.isNotEmpty() }).distinct().takeLast(30_000),
                je = if (europa) akt.je + (symbol to heute.toString()) else akt.je,
            )
            _euInsider.value = _euInsider.value + (land to n)
            withContext(Dispatchers.IO) {
                runCatching { euInsiderFile(land).writeOut(app.tryfolio.market.EuInsider.writeOut(n).toByteArray(Charsets.UTF_8)) }
            }
            n
        }
        return eigene(n)
    }

    // US symbol of a US security with a foreign suffix (AAPL.DE, AAPL.F ...), otherwise null; the SEC knows it under this symbol
    fun usTicker(symbol: String, isin: String): String? = app.tryfolio.market.InsiderBehoerde.usTicker(
        symbol, isin, market.optionsListing(symbol), app.tryfolio.market.Catalog.countryOfSymbol(symbol), app.tryfolio.market.Gleif.countryOf(isin),
    )

    // ------------------------------------------------------------ SEC: insider trades on US exchanges (since 5.6)

    private val secDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "sec.json")) }
    private val secLock = kotlinx.coroutines.sync.Mutex()
    private val secNetz by lazy { MarketApi() }
    private val _sec = MutableStateFlow<app.tryfolio.market.SecInsider.Datei?>(null)

    // Bundled state, merged with self-fetched filings; null as long as not loaded.
    val sec: StateFlow<app.tryfolio.market.SecInsider.Datei?> = _sec.asStateFlow()

    // US filings count for 18 months, like the bundled datasets.
    private fun secSinceDay(): String = app.tryfolio.engine.Uhr.heute().minusDays(550).toString()

    private fun secInsiderState(): app.tryfolio.market.SecInsider.Datei {
        _sec.value?.let { return it }
        val eigen = runCatching { app.tryfolio.market.SecInsider.readFrom(secDatei.readFrom()) }.getOrNull() ?: app.tryfolio.market.SecInsider.Datei()
        // Without a loaded quarter and with an identifier the first load (nachholVon, only in memory) runs until it is finished or rests.
        val erst = eigen.quartale.isEmpty() && (nachholFehler["sec"] ?: 0) < 3 && app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) != null
        val d = eigen.copy(
            geschaefte = app.tryfolio.market.SecInsider.mergeTrades(emptyList(), eigen.geschaefte, secSinceDay()),
            nachholVon = if (erst) app.tryfolio.market.SecQuartal.earliestQuarterStart(java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))).toString() else "",
        )
        _sec.value = d
        return d
    }

    // Load state; with a contact address under Zugaenge at most every six hours (neu: immediately) catch up the newest
    // Form 4 filings of the SEC, with symbol additionally the filings of this security.
    // Only the state on the device (bundled and last saved), without fetch: for the bull and bear case,
    // as long as the Hintergrund section of the security page is closed (5.91).
    suspend fun secWithoutNetwork() { secLock.withLock { withContext(Dispatchers.IO) { secInsiderState() } } }

    private val secIpoLock = kotlinx.coroutines.sync.Mutex()
    private var secIpoCache: Pair<Long, List<app.tryfolio.market.SecIpo.Eintrag>>? = null

    // New stock market prospectuses and pricings of the last five trading days from the daily index of the SEC;
    // empty without contact address, cached for three hours.
    suspend fun secIpos(): List<app.tryfolio.market.SecIpo.Eintrag> = secIpoLock.withLock {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withLock emptyList()
        val jetzt = System.currentTimeMillis()
        secIpoCache?.takeIf { jetzt - it.first < 3 * 3_600_000L }?.let { return@withLock it.second }
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val alle = mutableListOf<app.tryfolio.market.SecIpo.Eintrag>()
        var geholt = 0
        for (tag in app.tryfolio.market.SecInsider.recentTradingDays(heute, 5)) {
            delay(150)
            val t = runCatching { secNetz.buildRequest(app.tryfolio.market.SecInsider.dailyIndexUrl(tag), kopf).takeIf { it.ok }?.text }.getOrNull() ?: continue
            geholt++
            alle += app.tryfolio.market.SecIpo.readFrom(t)
        }
        val liste = alle.distinctBy { it.datei }.sortedWith(compareByDescending<app.tryfolio.market.SecIpo.Eintrag> { it.tag }.thenBy { it.name })
        if (geholt > 0) secIpoCache = jetzt to liste
        liste
    }

    // ------------------------------------------------------------ Calendars of Nasdaq (5.95), keyless

    // Fetches with a cache per address, pause after errors and minimum spacing
    private val nasdaqAbruf by lazy { app.tryfolio.market.NasdaqAbruf({ stimmungNetz.buildRequest(it, app.tryfolio.market.NasdaqKalender.KOPF) }, sperre = app.tryfolio.market.AbrufAblage, leerPauseMs = 20_000L) }

    // true as long as no request goes to Nasdaq after errors
    fun isNasdaqPaused(): Boolean = nasdaqAbruf.isPaused()

    // Greeks of Nasdaq (0.78): own fetcher, so that a failure does not pause the calendars
    private val nasdaqGriechenAbruf by lazy { app.tryfolio.market.NasdaqAbruf({ stimmungNetz.buildRequest(it, app.tryfolio.market.NasdaqKalender.KOPF) }, sperre = app.tryfolio.market.AbrufAblage) }

    // Gamma per contract for the expiries of the chain with open interest (at most six fetches, cached for 30 minutes);
    // empty without an answer. The US listing counts if the chain runs through it.
    suspend fun nasdaqGammas(
        symbol: String, kontrakte: List<app.tryfolio.engine.Optionsanalyse.Kontrakt>,
    ): Map<app.tryfolio.engine.NasdaqGriechen.Schluessel, Double> {
        val ticker = (market.optionsListing(symbol) ?: symbol).takeIf { it.isNotBlank() && it.none { c -> c == '.' || c == '-' || c == '^' || c == '=' } }
            ?: return emptyMap()
        val etf = app.tryfolio.market.Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.ETF
        val jetztS = System.currentTimeMillis() / 1000
        val verfaelle = kontrakte.filter { it.offen > 0 && it.verfall > jetztS - 86_400L }.map { it.verfall }.distinct().sorted().take(6)
        val aus = HashMap<app.tryfolio.engine.NasdaqGriechen.Schluessel, Double>()
        for (v in verfaelle) {
            val m = app.tryfolio.market.rethrowCancellation {
                nasdaqGriechenAbruf.fetchOrGet(
                    app.tryfolio.engine.NasdaqGriechen.addressFrom(ticker, etf, v),
                    { _ -> 30 * 60_000L },
                    { t -> app.tryfolio.engine.NasdaqGriechen.readFrom(t, v) },
                )
            }.getOrNull() ?: continue
            aus += m
        }
        return aus
    }

    // IPOs of Nasdaq: following month, this one and the two previous months, one fetch per month, merged at the end;
    // null if no month was readable
    suspend fun nasdaqIpos(): List<app.tryfolio.market.IpoKalender.Angebot>? {
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val listen = app.tryfolio.engine.IpoUebersicht.fetchMonths(heute).mapNotNull { monat ->
            nasdaqAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.ipoCalendarUrl(monat),
                { _ -> app.tryfolio.market.NasdaqKalender.MONAT_HALTBAR_MS },
                app.tryfolio.market.NasdaqKalender::parseIpoStudy,
            )
        }
        if (listen.isEmpty()) return null
        return app.tryfolio.market.IpoKalender.joinTogether(listen.flatten())
    }

    // Dividends (ex-date) per day; empty on weekends without fetch
    suspend fun nasdaqDividends(tage: List<java.time.LocalDate>): Map<java.time.LocalDate, List<app.tryfolio.market.NasdaqKalender.Dividende>?> =
        tage.associateWith { tag ->
            if (tag.dayOfWeek == java.time.DayOfWeek.SATURDAY || tag.dayOfWeek == java.time.DayOfWeek.SUNDAY) emptyList()
            else nasdaqAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.dividendsUrl(tag),
                { ab -> app.tryfolio.market.NasdaqKalender.cacheLifetimeMs(tag, ab) },
                app.tryfolio.market.NasdaqKalender::parseDividendEvents,
            )
        }

    // Last earnings dates of a US security with day, earnings and expectation (0.76); null without an answer
    suspend fun nasdaqSurprise(symbol: String): List<app.tryfolio.market.NasdaqKalender.Ueberraschung>? {
        if ('.' in symbol) return null
        return nasdaqAbruf.fetchOrGet(
            app.tryfolio.market.NasdaqKalender.surpriseUrl(symbol),
            { app.tryfolio.market.NasdaqKalender.UEBERRASCHUNG_HALTBAR_MS },
            app.tryfolio.market.NasdaqKalender::parseSurprises,
        )
    }

    // Candles and option chain for putting the move on the earnings into context (0.76), remembered per security
    private val zahlenKerzenCache = ConcurrentHashMap<String, Pair<Long, List<Candle>>>()
    suspend fun earningsCandles(symbol: String): List<Candle> {
        val jetzt = System.currentTimeMillis()
        zahlenKerzenCache[symbol]?.takeIf { jetzt - it.first < 6 * 3_600_000L }?.let { return it.second }
        val l = runCatching { market.periodFor(symbol, jetzt - 1000L * 86_400_000L, jetzt).candles }.getOrDefault(emptyList())
        if (l.isNotEmpty()) zahlenKerzenCache[symbol] = jetzt to l
        return l
    }

    // Economic dates per day, also on weekends (holidays); the endpoint delivers the dates of the previous day,
    // hence fetch with T+1
    suspend fun nasdaqEconomy(tage: List<java.time.LocalDate>): Map<java.time.LocalDate, List<app.tryfolio.market.NasdaqKalender.Wirtschaftstermin>?> =
        tage.associateWith { tag ->
            nasdaqAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.economicCalendarUrl(tag),
                { ab -> app.tryfolio.market.NasdaqKalender.cacheLifetimeMs(tag, ab) },
            ) { text ->
                app.tryfolio.market.NasdaqKalender.parseEconomicEvents(text, tag)
            }
        }

    // [chain of effects]
    // Statements on the economic releases of the last two trading days (and the current one); dates come from the
    // cache of the Nasdaq fetches. Empty without releases.
    suspend fun impactStatements(): List<app.tryfolio.engine.Wirkungskette.Aussage> {
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val tage = ArrayList<java.time.LocalDate>()
        var t = heute
        while (tage.size < 2) {
            if (t.dayOfWeek != java.time.DayOfWeek.SATURDAY && t.dayOfWeek != java.time.DayOfWeek.SUNDAY) tage += t
            t = t.minusDays(1)
        }
        // Monday in Asia begins on Sunday evening in New York: dates from Japan and China are listed under the Sunday
        val sonntage = tage.filter { it.dayOfWeek == java.time.DayOfWeek.MONDAY }.map { it.minusDays(1) } +
            listOfNotNull(heute.takeIf { it.dayOfWeek == java.time.DayOfWeek.SUNDAY })
        val liste = nasdaqEconomy(tage + sonntage)
        return app.tryfolio.engine.Wirkungskette.statementsOf(liste.entries.associate { it.key.toEpochDay() to it.value.orEmpty() })
    }

    // Statement of a single day (daily review); only for days of the last ten days
    suspend fun impactStatementsOfDay(tag: java.time.LocalDate): List<app.tryfolio.engine.Wirkungskette.Aussage> {
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        if (tag.isAfter(heute) || tag.isBefore(heute.minusDays(10)) ||
            tag.dayOfWeek == java.time.DayOfWeek.SATURDAY || tag.dayOfWeek == java.time.DayOfWeek.SUNDAY) return emptyList()
        val liste = nasdaqEconomy(listOf(tag))[tag].orEmpty()
        return app.tryfolio.engine.Wirkungskette.statementsOf(mapOf(tag.toEpochDay() to liste))
    }

    @Volatile private var wirkungKurseCache: Triple<Long, Set<String>, Map<String, List<app.tryfolio.data.Candle>>>? = null

    // Daily closes for the cross-check: symbols of the regions plus the interest rate futures, remembered for 15 minutes
    suspend fun impactPrices(regionen: Set<app.tryfolio.engine.Wirkungskette.Region>): Map<String, List<app.tryfolio.data.Candle>> {
        val we = app.tryfolio.engine.Wirkungskette
        val now = System.currentTimeMillis()
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val noetig = regionen.flatMap { we.allSymbols(it) }.toSet() +
            (if (app.tryfolio.engine.Wirkungskette.Region.US in regionen) we.rateContracts(heute.year, heute.monthValue) else emptyList())
        wirkungKurseCache?.takeIf { now - it.first < 15 * 60_000L && it.second.containsAll(noetig) }?.let { return it.third }
        val neu = HashMap<String, List<app.tryfolio.data.Candle>>()
        for (gruppe in noetig.toList().chunked(20)) neu.putAll(closingPrices(gruppe, "1mo"))
        if (neu.isNotEmpty()) wirkungKurseCache = Triple(now, noetig, neu)
        return neu.ifEmpty { wirkungKurseCache?.third.orEmpty() }
    }

    // future splits (list independent of the query day)
    suspend fun nasdaqSplits(): List<app.tryfolio.market.NasdaqKalender.Split>? {
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        return nasdaqAbruf.fetchOrGet(
            app.tryfolio.market.NasdaqKalender.splitsUrl(heute),
            { _ -> app.tryfolio.market.NasdaqKalender.MONAT_HALTBAR_MS },
            app.tryfolio.market.NasdaqKalender::parseSplits,
        )
    }

    // Quarterly figures of Nasdaq per day; empty on weekends without fetch
    private suspend fun nasdaqEarnings(tage: List<java.time.LocalDate>): Map<java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>?> =
        tage.associateWith { tag ->
            if (tag.dayOfWeek == java.time.DayOfWeek.SATURDAY || tag.dayOfWeek == java.time.DayOfWeek.SUNDAY) emptyList()
            else nasdaqAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.earningsCalendarUrl(tag),
                { ab -> app.tryfolio.market.NasdaqKalender.cacheLifetimeMs(tag, ab) },
            ) { text ->
                app.tryfolio.market.NasdaqKalender.parseEarningsCalendar(text, tag)
            }
        }

    // ------------------------------------------------------------ IPOs

    // IPOs (5.95): Nasdaq keyless as main source, supplemented by Finnhub with the user's key;
    // null only if both deliver nothing. Answers stored for six hours, fetched when opening the view.
    private val ipoLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var ipoCache: Pair<Long, List<app.tryfolio.market.IpoKalender.Angebot>>? = null
    private val kalenderKopf = mapOf("Accept" to "application/json")

    // Calendar of Finnhub with the user's key: 75 days back to 60 ahead in one fetch, stored for six
    // hours. Null without key or if nothing has ever arrived.
    private suspend fun finnhubIpos(neu: Boolean): List<app.tryfolio.market.IpoKalender.Angebot>? = ipoLock.withLock {
        val schluessel = settingsFlow.value.keyFinnhub.trim().ifEmpty { null } ?: return@withLock null
        val jetzt = System.currentTimeMillis()
        ipoCache?.takeIf { !neu && jetzt - it.first < 6 * 3_600_000L }?.let { return@withLock it.second }
        val kontingent = news.kontingent
        if (!kontingent.allowed(app.tryfolio.market.Abrufkontingent.FINNHUB)) return@withLock ipoCache?.second
        kontingent.bookEntry(app.tryfolio.market.Abrufkontingent.FINNHUB)
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val a = app.tryfolio.market.rethrowCancellation {
            stimmungNetz.buildRequest(app.tryfolio.market.IpoKalender.finnhubIpoUrl(heute.minusDays(75), heute.plusDays(60)), kalenderKopf + app.tryfolio.market.FinnhubKurse.headerOf(schluessel))
        }.getOrNull()
        val liste = a?.takeIf { it.ok }?.text?.let(app.tryfolio.market.IpoKalender::parseFinnhubIpos) ?: return@withLock ipoCache?.second
        ipoCache = jetzt to liste
        liste
    }

    // merge both sources per offering
    suspend fun ipoCalendar(neu: Boolean = false): List<app.tryfolio.market.IpoKalender.Angebot>? =
        app.tryfolio.market.NasdaqKalender.mergeIpos(
            app.tryfolio.market.rethrowCancellation { nasdaqIpos() }.getOrNull(),
            app.tryfolio.market.rethrowCancellation { finnhubIpos(neu) }.getOrNull(),
        )

    // CIK of an offering with a symbol from the symbol list of the SEC (only with contact address), for the prospectuses.
    suspend fun ipoCik(symbol: String?): String? {
        val s = symbol?.takeIf { it.isNotBlank() } ?: return null
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return null
        val t = secKuerzel ?: runCatching {
            secNetz.buildRequest(app.tryfolio.market.SecFormen.KUERZEL, mapOf("User-Agent" to kennung, "Accept" to "*/*")).takeIf { it.ok }?.text
        }.getOrNull()?.also { secKuerzel = it }
        return t?.let { app.tryfolio.market.SecFormen.cikFromTickers(it, s) }
    }

    // Provider of the earnings calendar according to the keys under Zugaenge; null without key.
    fun earningsProvider(): String? = settingsFlow.value.let { app.tryfolio.market.Quartalszahlen.fundProvider(it.keyFinnhub, it.keyAlphaVantage) }

    // Quarterly figures per trading day (5.95): Nasdaq keyless as the basis (one fetch per day), supplemented with
    // Finnhub or Alpha Vantage with the user's key, mixed per symbol. Without an answer null per day.
    private val zahlenLock = kotlinx.coroutines.sync.Mutex()
    private val zahlenWochen = java.util.concurrent.ConcurrentHashMap<Pair<java.time.LocalDate, java.time.LocalDate>, Triple<Long, java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>>>()
    @Volatile private var zahlenAlpha: Pair<Long, List<app.tryfolio.market.Quartalszahlen.Termin>>? = null

    // Key provider: Finnhub with one fetch for all days (future and today's stored for six hours,
    // past ones for one day, if fetched after their end), alternatively Alpha Vantage with a CSV for three months
    // (stored for twelve hours, only today and later, past days stay null).
    private suspend fun quarterlyDatesWithKey(tage: List<java.time.LocalDate>, neu: Boolean = false): Map<java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>?> =
        zahlenLock.withLock {
            val leer = tage.associateWith { null as List<app.tryfolio.market.Quartalszahlen.Termin>? }
            if (tage.isEmpty()) return@withLock leer
            val qz = app.tryfolio.market.Quartalszahlen
            val ko = app.tryfolio.market.Abrufkontingent
            val s = settingsFlow.value
            val jetzt = System.currentTimeMillis()
            val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
            val von = tage.min()
            val bis = tage.max()
            fun distributeByDay(l: List<app.tryfolio.market.Quartalszahlen.Termin>, ab: java.time.LocalDate = von) =
                tage.associateWith { t -> if (t < ab) null else l.filter { it.tag == t.toEpochDay() }.distinctBy { it.symbol } }
            s.keyFinnhub.trim().ifEmpty { null }?.let { k ->
                val alt = zahlenWochen[von to bis]
                val frisch = alt?.takeIf { (am, abruftag, _) ->
                    !neu && when {
                        bis >= heute -> jetzt - am < 6 * 3_600_000L
                        abruftag > bis -> jetzt - am < 24 * 3_600_000L
                        else -> false
                    }
                }
                val l = frisch?.third ?: run {
                    if (!news.kontingent.allowed(ko.FINNHUB)) null else {
                        news.kontingent.bookEntry(ko.FINNHUB)
                        app.tryfolio.market.rethrowCancellation { stimmungNetz.buildRequest(qz.finnhubIpoUrl(von, bis), kalenderKopf + app.tryfolio.market.FinnhubKurse.headerOf(k)) }.getOrNull()
                            ?.takeIf { it.ok }?.text?.let(qz::parseFinnhubIpos)?.also { zahlenWochen[von to bis] = Triple(jetzt, heute, it) }
                    }
                } ?: alt?.third
                if (l != null) return@withLock distributeByDay(l)
            }
            s.keyAlphaVantage.trim().ifEmpty { null }?.let { k ->
                if (bis < heute) return@withLock leer
                val alt = zahlenAlpha
                val l = alt?.takeIf { !neu && jetzt - it.first < 12 * 3_600_000L }?.second ?: run {
                    if (!news.kontingent.allowed(ko.ALPHAVANTAGE)) null else {
                        news.kontingent.bookEntry(ko.ALPHAVANTAGE)
                        app.tryfolio.market.rethrowCancellation { stimmungNetz.buildRequest(qz.alphaVantageCalendarUrl(k), mapOf("Accept" to "text/csv")) }.getOrNull()
                            ?.takeIf { it.ok }?.text?.let(qz::parseAlphaCalendar)?.also { zahlenAlpha = jetzt to it }
                    }
                } ?: alt?.second
                if (l != null) return@withLock distributeByDay(l, heute)
            }
            leer
        }

    // Mix Nasdaq and the key providers per day; without both null per day
    // Order of the sources for dates (a mix, not a chain): the earnings date per security comes from Yahoo's price fetch
    // (ownEarningsDates), the weekly calendar from Nasdaq, with a key also Finnhub, alternatively Alpha Vantage.
    // rang:termine:yahoo
    // rang:termine:nasdaq
    // rang:termine:finnhub
    // rang:termine:alphavantage
    suspend fun quarterlyDates(tage: List<java.time.LocalDate>, neu: Boolean = false): Map<java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>?> {
        if (tage.isEmpty()) return emptyMap()
        val nasdaq = app.tryfolio.market.rethrowCancellation { nasdaqEarnings(tage) }.getOrNull()
        val schluessel = app.tryfolio.market.rethrowCancellation { quarterlyDatesWithKey(tage, neu) }.getOrNull()
        return tage.associateWith { tag ->
            app.tryfolio.market.NasdaqKalender.mergeEarningsDates(nasdaq?.get(tag), schluessel?.get(tag))
        }
    }

    // Dates of the stocks from portfolio and watchlist that the earnings calendar does not list (securities outside the USA,
    // without key all), from the date in the price fetch; only days from tage. Date and time according to the clock of the home exchange including
    // daylight saving time on the day of the date; for an unknown exchange according to today's offset and without a time. If Yahoo gives the
    // day only as an estimate, the time stays open; otherwise the exact time is remembered (except midnight).
    suspend fun ownEarningsDates(tage: List<java.time.LocalDate>, bekannt: Set<String>): List<app.tryfolio.market.Quartalszahlen.Termin> {
        val konto = account.value
        val namen = konto.positions.filter { !it.isDerivative }.associate { it.symbol to it.name }
        val symbole = (namen.keys + konto.watchlist).distinct()
            .filter { it !in bekannt && Symbols.typeOf(it) == app.tryfolio.data.AssetType.STOCK }
        if (symbole.isEmpty() || tage.isEmpty()) return emptyList()
        val werte = metricsFor(symbole, listOf("earningsTimestamp", "earningsTimestampStart", "gmtOffSetMilliseconds", "isEarningsDateEstimate"))
        val erlaubt = tage.map { it.toEpochDay() }.toSet()
        return werte.mapNotNull { (s, k) ->
            val sek = listOfNotNull(k["earningsTimestamp"], k["earningsTimestampStart"]).filter { it > 0 }.minOrNull() ?: return@mapNotNull null
            val zeitpunkt = java.time.Instant.ofEpochMilli((sek * 1000).toLong())
            val platz = app.tryfolio.market.Quartalszahlen.placeFor(s)
            val ort = if (platz != null) zeitpunkt.atZone(platz.zone).toLocalDateTime()
            else zeitpunkt.plusMillis((k["gmtOffSetMilliseconds"] ?: 0.0).toLong()).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
            val tag = ort.toLocalDate().toEpochDay()
            if (tag !in erlaubt) return@mapNotNull null
            val geschaetzt = k["isEarningsDateEstimate"] == 1.0
            val zeit = if (geschaetzt) app.tryfolio.market.Quartalszahlen.Zeit.OFFEN
            else platz?.let { app.tryfolio.market.Quartalszahlen.releaseTimeFrom(ort.toLocalTime(), it.oeffnet, it.schliesst) }
                ?: app.tryfolio.market.Quartalszahlen.Zeit.OFFEN
            app.tryfolio.market.Quartalszahlen.Termin(
                symbol = s,
                name = Symbols.find(s)?.name ?: namen[s] ?: s,
                tag = tag,
                zeit = zeit,
                eigen = true,
                zeitpunkt = zeitpunkt.toEpochMilli().takeIf { platz != null && zeit != app.tryfolio.market.Quartalszahlen.Zeit.OFFEN },
                geschaetzt = geschaetzt,
            )
        }
    }

    // Prospectuses of a company at the SEC (list of filings); null without a contact address under Zugaenge.
    suspend fun ipoDocuments(cik: String): List<app.tryfolio.market.IpoKalender.Dokument>? {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return null
        val a = runCatching {
            secNetz.buildRequest(app.tryfolio.market.IpoKalender.submissionsUrlFor(cik), mapOf("User-Agent" to kennung, "Accept" to "application/json"))
        }.getOrNull()
        return a?.takeIf { it.ok }?.text?.let { app.tryfolio.market.IpoKalender.parseIpoDocuments(cik, it) }.orEmpty()
    }

    // CIK of an offering without symbol via the company search of the SEC by name; only with exactly one hit with a
    // matching name. One day in memory per name, also the failure.
    private val ipoCikJeName = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    suspend fun ipoCikByName(name: String, gleich: (String) -> Boolean): String? {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return null
        val jetzt = System.currentTimeMillis()
        ipoCikJeName[name]?.takeIf { jetzt - it.first < 24 * 3_600_000L }?.let { return it.second.ifEmpty { null } }
        delay(300)
        val a = runCatching {
            secNetz.buildRequest(app.tryfolio.market.IpoKalender.companySearchUrl(name), mapOf("User-Agent" to kennung, "Accept" to "application/atom+xml, */*"), max = 400_000)
        }.getOrNull()?.takeIf { it.ok }?.text ?: return null
        val cik = app.tryfolio.market.IpoKalender.cikFromSearch(a, gleich)
        ipoCikJeName[name] = jetzt to cik.orEmpty()
        return cik
    }

    // Excerpt from the prospectus (shareholders, banks, lock-up period): one fetch of the document, one day in memory per
    // document. null without contact address, without prospectus or without answer.
    private val ipoProspekte = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.engine.IpoProspekt.Auszug>>()
    private val ipoProspektLock = kotlinx.coroutines.sync.Mutex()

    suspend fun ipoProspectus(doks: List<app.tryfolio.market.IpoKalender.Dokument>): app.tryfolio.engine.IpoProspekt.Auszug? = ipoProspektLock.withLock {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withLock null
        val dok = app.tryfolio.engine.IpoProspekt.choiceOf(doks) ?: return@withLock null
        val jetzt = System.currentTimeMillis()
        ipoProspekte[dok.link]?.takeIf { jetzt - it.first < 24 * 3_600_000L }?.let { return@withLock it.second }
        delay(300)
        // Read as a stream: prospectuses are up to over 15 MB large and the sections sought are far back.
        // Only the found passages stay in memory.
        val html = runCatching {
            secNetz.streamOf(dok.link, mapOf("User-Agent" to kennung, "Accept" to "text/html, */*")) { app.tryfolio.engine.IpoProspekt.densify(it) }
        }.getOrNull() ?: return@withLock null
        val aus = withContext(Dispatchers.Default) { app.tryfolio.engine.IpoProspekt.readFrom(html) }
        ipoProspekte[dok.link] = jetzt to aus
        aus
    }

    // Price of other IPOs after the start: calendar months of Nasdaq two years back (own fetcher, so that
    // a failure does not pause the calendar) and daily prices per symbol. Per type (shell company or not)
    // twelve hours in memory; empty without data.
    private val nasdaqRueckblickAbruf by lazy { app.tryfolio.market.NasdaqAbruf({ stimmungNetz.buildRequest(it, app.tryfolio.market.NasdaqKalender.KOPF) }, sperre = app.tryfolio.market.AbrufAblage) }
    private val ipoVerlaeufe = java.util.concurrent.ConcurrentHashMap<Boolean, Pair<Long, List<app.tryfolio.engine.IpoBlatt.Frist>>>()
    private val ipoVerlaufLock = kotlinx.coroutines.sync.Mutex()

    // Calendar of IPOs with the months from the third previous month back to monate before today (for the list of
    // lock-up periods, IpoSperrfristAbruf.kt); the older months stay in memory for 30 days.
    suspend fun pastIpoCalendar(monate: Int): List<app.tryfolio.market.IpoKalender.Angebot> {
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val neu = app.tryfolio.market.rethrowCancellation { nasdaqIpos() }.getOrNull().orEmpty()
        val alt = app.tryfolio.engine.IpoUebersicht.reviewMonths(heute, monate).mapNotNull { monat ->
            nasdaqRueckblickAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.ipoCalendarUrl(monat),
                { _ -> 30 * 24 * 3_600_000L },
                app.tryfolio.market.NasdaqKalender::parseIpoStudy,
            )
        }.flatten()
        return app.tryfolio.market.IpoKalender.joinTogether(neu + alt)
    }

    suspend fun ipoTimeline(spac: Boolean): List<app.tryfolio.engine.IpoBlatt.Frist> = ipoVerlaufLock.withLock {
        val jetzt = System.currentTimeMillis()
        ipoVerlaeufe[spac]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return@withLock it.second }
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val heuteTag = heute.toEpochDay()
        val neu = app.tryfolio.market.rethrowCancellation { nasdaqIpos() }.getOrNull().orEmpty()
        val alt = app.tryfolio.engine.IpoUebersicht.reviewMonths(heute).mapNotNull { monat ->
            nasdaqRueckblickAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqKalender.ipoCalendarUrl(monat),
                { _ -> 30 * 24 * 3_600_000L },
                app.tryfolio.market.NasdaqKalender::parseIpoStudy,
            )
        }.flatten()
        val gestartet = app.tryfolio.market.IpoKalender.joinTogether(neu + alt).filter {
            it.status == app.tryfolio.market.IpoKalender.Status.PREIS && it.spac == spac && it.symbol != null && it.tag != null &&
                it.tag <= heuteTag - app.tryfolio.engine.IpoBlatt.FRISTEN.first() && (it.preisZahl ?: 0.0) > 0
        }.distinctBy { it.symbol }
        if (gestartet.size < app.tryfolio.engine.IpoBlatt.MIN_VERLAUF) return@withLock emptyList()
        val kerzen = HashMap<String, List<Candle>>()
        for (teil in gestartet.mapNotNull { it.symbol }.chunked(20)) {
            delay(150)
            kerzen += closingPrices(teil, "2y")
        }
        val aus = withContext(Dispatchers.Default) {
            app.tryfolio.engine.IpoBlatt.historyOf(
                gestartet.map { app.tryfolio.engine.IpoBlatt.Gestartet(it.tag!!, it.preisZahl!!, kerzen[it.symbol].orEmpty()) }, heuteTag,
            )
        }
        if (aus.isNotEmpty()) ipoVerlaeufe[spac] = jetzt to aus
        aus
    }

    // Press release on the figures (0.78): last 8-K with Item 2.02 including the previous quarter, 12 hours in memory per stock.
    // status: OHNE_KONTAKT (no contact address under Zugaenge), KEIN_SEC, KEINE (no release found), OK.
    class ZahlenMitteilung(
        val status: Status, val tag: String = "", val link: String = "",
        val jetzt: app.tryfolio.engine.Zahlenmitteilung.Mitteilung? = null,
        val vorher: app.tryfolio.engine.Zahlenmitteilung.Mitteilung? = null,
    ) { enum class Status { OHNE_KONTAKT, KEIN_SEC, KEINE, OK } }

    private val zahlenMitteilungen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ZahlenMitteilung>>()
    private val zahlenMitteilungLock = kotlinx.coroutines.sync.Mutex()

    suspend fun resultsAnnouncement(symbol: String): ZahlenMitteilung = zahlenMitteilungLock.withLock {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt)
            ?: return@withLock ZahlenMitteilung(ZahlenMitteilung.Status.OHNE_KONTAKT)
        val jetzt = System.currentTimeMillis()
        zahlenMitteilungen[symbol]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return@withLock it.second }
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        suspend fun text(url: String, max: Int): String? {
            delay(300)
            return runCatching { secNetz.buildRequest(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()
        }
        val cik = ipoCik(symbol) ?: return@withLock ZahlenMitteilung(ZahlenMitteilung.Status.KEIN_SEC)
        val subs = text(app.tryfolio.market.IpoKalender.submissionsUrlFor(cik), 4_000_000)
            ?: return@withLock ZahlenMitteilung(ZahlenMitteilung.Status.KEINE)
        val liste = app.tryfolio.engine.Zahlenmitteilung.filingsOf(subs)
        suspend fun readFrom(e: app.tryfolio.engine.Zahlenmitteilung.Einreichung): Pair<String, app.tryfolio.engine.Zahlenmitteilung.Mitteilung>? {
            val index = text(app.tryfolio.market.SecInsider.filingDirectoryUrl(cik, e.acc), 1_000_000) ?: return null
            val datei = app.tryfolio.engine.Zahlenmitteilung.exhibitFileName(index) ?: return null
            val adresse = app.tryfolio.market.SecInsider.filingArchiveUrl(cik, e.acc, datei)
            val html = text(adresse, 3_000_000) ?: return null
            return adresse to app.tryfolio.engine.Zahlenmitteilung.readFrom(html)
        }
        val neu = liste.firstOrNull()?.let { e -> readFrom(e)?.let { e to it } }
            ?: return@withLock ZahlenMitteilung(ZahlenMitteilung.Status.KEINE)
        val vorher = liste.getOrNull(1)?.let { readFrom(it)?.second }
        val aus = ZahlenMitteilung(ZahlenMitteilung.Status.OK, neu.first.tag, neu.second.first, neu.second.second, vorher)
        zahlenMitteilungen[symbol] = jetzt to aus
        aus
    }

    // Computation (merging, filtering, reading the answers) off the main thread, so that the page does not stutter while loading (0.68)
    suspend fun loadSecInsiders(neu: Boolean = false, symbol: String? = null, netz: Boolean = true): app.tryfolio.market.SecInsider.Datei = withContext(Dispatchers.Default) { secLock.withLock {
        val d = withContext(Dispatchers.IO) { secInsiderState() }
        if (!netz) return@withLock d
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt)
            ?: return@withLock if (symbol != null) addNasdaqInsiders(d, symbol) else d
        val jetzt = System.currentTimeMillis()
        // secDailyStage fills the days since the end of the quarter for all issuers; this fetch reads the daily index only for the own
        // securities only as long as no quarter is loaded and the way via the quarters rests.
        val allgemein = (neu || jetzt - d.abgerufen > 6 * 3_600_000L) && d.quartale.isEmpty() && (nachholFehler["sec"] ?: 0) >= 3
        if (!allgemein && symbol == null) return@withLock d
        val abruf = runCatching { fetchSecInsiders(d, kennung, allgemein, symbol) }.getOrNull()
        // A daily fetch without one readable daily index counts as not read
        if (allgemein) app.tryfolio.market.Quellen.contentParsed("sec", abruf?.abdeckung != null)
        // If the SEC does not answer readably, the Nasdaq fallback steps in for the opened security
        if (abruf == null || (symbol != null && !abruf.symbolGelesen && abruf.abdeckung == null)) return@withLock if (symbol != null) addNasdaqInsiders(d, symbol) else d
        val frisch = abruf.aus
        val abdeckung = abruf.abdeckung
        val heute = app.tryfolio.engine.Uhr.heute().toString()
        // State of the opened security: day on which the SEC list of its filings was read
        val standJe = if (symbol != null && abruf.symbolGelesen) d.standJe + (symbol.trim().uppercase() to app.tryfolio.market.SecInsider.Nq(heute)) else d.standJe
        if (frisch.isEmpty() && !allgemein && standJe == d.standJe) return@withLock d
        val liste = app.tryfolio.market.SecInsider.mergeTrades(d.geschaefte, frisch, secSinceDay())
        // State and gap only after a daily fetch: abdeckung is the oldest, bis the newest day it has covered
        val (neuStand, luecke) = if (allgemein && abdeckung != null) app.tryfolio.engine.Luecke.rangeAfterFetch(d.stand, d.gapIn(), abdeckung, abruf.bis ?: heute) else d.stand to d.gapIn()
        val n = d.copy(
            geschaefte = liste, stand = if (allgemein && abdeckung != null) maxOf(d.stand, neuStand) else d.stand,
            abgerufen = if (allgemein) jetzt else d.abgerufen, lueckeVon = luecke?.von.orEmpty(), lueckeBis = luecke?.bis.orEmpty(), standJe = standJe,
        )
        _sec.value = n
        withContext(Dispatchers.IO) {
            runCatching { secDatei.writeOut(app.tryfolio.market.SecInsider.encodeFileBytes(n.copy(nachholVon = ""))) }
        }
        n
    }
    }

    // Time (ms) of the last save of the state: long stages do not rewrite the file at every step.
    private var secGeschrieben = 0L

    private suspend fun saveSecInsiders(n: app.tryfolio.market.SecInsider.Datei) {
        secGeschrieben = System.currentTimeMillis()
        withContext(Dispatchers.IO) { runCatching { secDatei.writeOut(app.tryfolio.market.SecInsider.encodeFileBytes(n.copy(nachholVon = ""))) } }
    }

    private fun secHeaders(kennung: String) = mapOf("User-Agent" to kennung, "Accept" to "*/*")

    // Failure when loading the quarters; after the third in a row the way rests until the next start, the loading line disappears.
    private suspend fun secQuarterFailed() {
        val n = nachholFehler.merge("sec", 1) { alt, neuer -> alt + neuer } ?: 1
        if (n >= 3) secLock.withLock { _sec.value = _sec.value?.copy(nachholVon = "") }
    }

    // Loads missing quarterly datasets of the SEC (Insider Transactions Data Sets): the first time the last and the second-to-last
    // completed quarter, afterwards every newly appearing one, each quarter once. The address of the ZIP file is on the page of the
    // SEC; the fetches carry the app's identifier and run at the SEC pace. Reading and computation outside secLock, the state
    // is locked only for merging. true if the app has done work and the next call should continue.
    private suspend fun loadSecQuarters(): Boolean {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return false
        val d0 = withContext(Dispatchers.IO) { secWithoutNetwork(); _sec.value } ?: app.tryfolio.market.SecInsider.Datei()
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        val jetzt = System.currentTimeMillis()
        if (!app.tryfolio.market.SecQuartal.isCheckDue(d0.quartale, d0.quartalPruefung, jetzt, heute)) return false
        secThrottle()
        val seite = app.tryfolio.market.rethrowCancellation { secNetz.buildRequest(app.tryfolio.market.SecQuartal.SEITE, secHeaders(kennung), max = 2_000_000) }.getOrNull()
        val liste = if (seite != null && seite.ok) app.tryfolio.market.SecQuartal.listedFiles(seite.text.orEmpty()) else emptyMap()
        if (liste.isEmpty()) { secQuarterFailed(); return true }
        val faellig = app.tryfolio.market.SecQuartal.dueOnes(d0.quartale, liste)
        if (faellig.isEmpty()) {
            nachholFehler["sec"] = 0
            secLock.withLock {
                val n = (_sec.value ?: d0).copy(quartalPruefung = jetzt, nachholVon = "")
                _sec.value = n
                saveSecInsiders(n)
            }
            return false
        }
        for ((q, url) in faellig) {
            secThrottle()
            val zip = app.tryfolio.market.rethrowCancellation { secNetz.fileOf(url, app.tryfolio.market.SecQuartal.MAX_ZIP, secHeaders(kennung)) }.getOrNull()
            val neu = zip?.let { z -> withContext(Dispatchers.Default) { runCatching { app.tryfolio.market.SecQuartal.readFrom(z) }.getOrNull() } }
            if (neu == null) { secQuarterFailed(); return true }
            secLock.withLock {
                val a = _sec.value ?: d0
                val ende = q.ende.toString()
                val erstes = a.quartale.isEmpty()
                // The first quarter sets the state anew: older states covered only individual issuers
                val stand = if (erstes) ende else maxOf(a.stand, ende)
                val n = a.copy(
                    geschaefte = app.tryfolio.market.SecInsider.mergeTrades(a.geschaefte, neu, secSinceDay()),
                    quartale = a.quartale + q.name, quartalPruefung = jetzt, abgerufen = jetzt, stand = stand,
                    lueckeVon = if (erstes) "" else a.lueckeVon, lueckeBis = if (erstes) "" else a.lueckeBis,
                    tagCursor = if (erstes || (a.tagCursor.isNotBlank() && a.tagCursor <= ende)) "" else a.tagCursor,
                    tagPos = if (erstes || (a.tagCursor.isNotBlank() && a.tagCursor <= ende)) 0 else a.tagPos,
                    nachholVon = if (q == faellig.last().first) "" else a.nachholVon,
                )
                _sec.value = n
                saveSecInsiders(n)
            }
        }
        nachholFehler["sec"] = 0
        return true
    }

    private val secFueller by lazy {
        app.tryfolio.market.SecTagesFueller(
            holen = { url ->
                val k = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt)
                if (k == null) MarketApi.Antwort(0, null) else { secThrottle(); secNetz.buildRequest(url, secHeaders(k)) }
            },
            weiter = { foreground },
        )
    }

    // One stage of filling up the days since the end of the quarter with the filings of all issuers (at most 100 filings, two
    // fetches per filing at the SEC pace). Day and position in the daily index are in the state, the next stage continues there;
    // a rejection (403, 429) ends the way until the next start. true if the next call should continue.
    private suspend fun secDailyStage(): Boolean {
        if (app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) == null) return false
        val d = withContext(Dispatchers.IO) { secWithoutNetwork(); _sec.value } ?: return false
        if (d.quartale.isEmpty()) return false
        val gestern = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")).minusDays(1)
        val start = d.tagCursor.ifBlank { secFueller.startDayAfter(d.stand) } ?: return false
        if (runCatching { java.time.LocalDate.parse(start).isAfter(gestern) }.getOrDefault(true)) return false
        val bekannt = withContext(Dispatchers.Default) { d.geschaefte.mapTo(HashSet()) { it.a } }
        val e = secFueller.fillStage(start, if (d.tagCursor.isBlank()) 0 else d.tagPos, gestern, bekannt, 100)
        val jetzt = System.currentTimeMillis()
        secLock.withLock {
            val a = _sec.value ?: d
            val n = a.copy(
                geschaefte = if (e.geschaefte.isEmpty()) a.geschaefte else withContext(Dispatchers.Default) { app.tryfolio.market.SecInsider.mergeTrades(a.geschaefte, e.geschaefte, secSinceDay()) },
                stand = e.fertigBis?.let { maxOf(a.stand, it) } ?: a.stand, tagCursor = e.tag, tagPos = e.pos, abgerufen = jetzt,
            )
            _sec.value = n
            if (e.fertigBis != null || jetzt - secGeschrieben > 5 * 60_000L) saveSecInsiders(n)
        }
        when (e.lage) {
            app.tryfolio.market.SecTagesFueller.Lage.GESPERRT -> nachholFehler["sec"] = 3
            app.tryfolio.market.SecTagesFueller.Lage.FEHLER -> nachholFehler.merge("sec", 1) { alt, neuer -> alt + neuer }
            else -> nachholFehler["sec"] = 0
        }
        return e.lage == app.tryfolio.market.SecTagesFueller.Lage.WEITER || e.lage == app.tryfolio.market.SecTagesFueller.Lage.FEHLER
    }

    // Own fetcher for the insider filings of Nasdaq, so that a failure does not pause the calendars
    private val nasdaqInsiderAbruf by lazy { app.tryfolio.market.NasdaqAbruf({ stimmungNetz.buildRequest(it, app.tryfolio.market.NasdaqKalender.KOPF) }, sperre = app.tryfolio.market.AbrufAblage) }

    // Keyless fallback (0.79) for a US security if the SEC is not queried (no contact address) or delivered
    // nothing: purchases and sales from Nasdaq from the state of the existing filings, merged with them; the page shows the
    // new state per symbol. Without an answer everything stays as it was. Call only under secLock.
    private suspend fun addNasdaqInsiders(d: app.tryfolio.market.SecInsider.Datei, symbol: String): app.tryfolio.market.SecInsider.Datei {
        val ticker = symbol.trim().uppercase()
        if (!app.tryfolio.market.NasdaqInsider.isFetchable(ticker)) return d
        val antwort = runCatching {
            nasdaqInsiderAbruf.fetchOrGet(
                app.tryfolio.market.NasdaqInsider.addressFrom(ticker),
                { _ -> app.tryfolio.market.NasdaqInsider.HALTBAR_MS },
                app.tryfolio.market.NasdaqInsider::readFrom,
            )
        }.getOrNull() ?: return d
        val heute = app.tryfolio.engine.Uhr.heute().toString()
        val vorhanden = d.geschaefte.firstOrNull { it.k.equals(ticker, true) }
        val ab = app.tryfolio.market.NasdaqInsider.fromDay(d.stand, d.gapIn())
        val erg = app.tryfolio.market.NasdaqInsider.evaluate(antwort, ticker, vorhanden?.e.orEmpty(), vorhanden?.c.orEmpty(), ab)
        val liste = app.tryfolio.market.SecInsider.mergeTrades(d.geschaefte, erg.geschaefte, secSinceDay())
        val stand = app.tryfolio.market.SecInsider.Nq(heute, erg.lueckeVon, erg.lueckeBis)
        if (liste == d.geschaefte && d.standJe[ticker] == stand) return d
        val n = d.copy(geschaefte = liste, standJe = d.standJe + (ticker to stand))
        _sec.value = n
        withContext(Dispatchers.IO) {
            runCatching { secDatei.writeOut(app.tryfolio.market.SecInsider.encodeFileBytes(n.copy(nachholVon = ""))) }
        }
        return n
    }

    // Result of a fetch: filings, oldest and newest day covered by the daily fetch (null without daily fetch) and whether the
    // issuer's list was read.
    private class SecAbruf(
        val aus: List<app.tryfolio.market.SecInsider.Geschaeft>, val abdeckung: String?, val bis: String?, val symbolGelesen: Boolean,
    )

    // CIKs of the US securities from portfolio and watchlist (at most 60) from the symbol list of the SEC.
    private suspend fun secOwnCiks(text: suspend (String) -> String?): Set<String> {
        val acc = account.value
        val symbole = (acc.positions.filter { !it.isDerivative }.map { it.symbol } + acc.watchlist).distinct().filter { Regex("[A-Z]{1,5}").matches(it) }.take(60)
        if (symbole.isEmpty()) return emptySet()
        val liste = secKuerzel ?: text(app.tryfolio.market.SecFormen.KUERZEL)?.also { secKuerzel = it } ?: return emptySet()
        return symbole.mapNotNull { app.tryfolio.market.SecFormen.cikFromTickers(liste, it) }.mapTo(HashSet()) { it.trimStart('0') }
    }

    // Newest filings (daily indexes) and, with symbol, the filings of this security from its list at data.sec.gov.
    // Only unknown filings, one after another with a pause (the SEC allows ten fetches per second). Daily indexes from old to new,
    // only issuers that the app needs (SecInsider.wantedCiks), at most ABRUF_BUDGET filings per fetch: the state advances
    // day by day, an index with 1,700 lines no longer blocks it.
    private suspend fun fetchSecInsiders(d: app.tryfolio.market.SecInsider.Datei, kennung: String, allgemein: Boolean, symbol: String?): SecAbruf {
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        suspend fun text(url: String): String? { delay(150); return secNetz.buildRequest(url, kopf).takeIf { it.ok }?.text }
        val bekannt = d.geschaefte.mapTo(HashSet()) { it.a }
        val offen = LinkedHashMap<String, String>()
        var abdeckung: String? = null
        var bis: String? = null
        var symbolGelesen = false
        if (allgemein) {
            // Daily indexes of the last trading days: three, with an old state up to 40 (since the state). If the newest is missing
            // (404, day still open), continue; if an older one is missing, the coverage ends before it.
            val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
            // Without a state the last 40 trading days (about eight weeks)
            val seit = runCatching { (heute.toEpochDay() - java.time.LocalDate.parse(d.stand).toEpochDay()).toInt() }.getOrDefault(56)
            val tage = app.tryfolio.market.SecInsider.recentTradingDays(heute, (seit * 5 / 7 + 3).coerceIn(3, 40)).reversed()
            // Sought are the issuers with purchases in the state and the US securities from portfolio and watchlist
            val eigene = secOwnCiks(::text)
            val gesucht = app.tryfolio.market.SecInsider.wantedCiks(d.geschaefte, symbol, app.tryfolio.engine.Uhr.heute().toString()) + eigene
            val lauf = app.tryfolio.market.SecInsider.Vorlauf()
            for ((i, tag) in tage.withIndex()) {
                val idx = text(app.tryfolio.market.SecInsider.dailyIndexUrl(tag))
                if (idx == null) { if (i == tage.lastIndex) continue else break }
                if (!lauf.dayOf(tag.toString(), app.tryfolio.market.SecInsider.parseDailyIndex(idx), gesucht, bekannt)) break
            }
            offen.putAll(lauf.abrufen)
            abdeckung = lauf.ab
            bis = lauf.bis
            // If the SEC delivers not a single daily index (403 or outage), the substitute way reads the list of filings per
            // issuer at data.sec.gov: the opened security, portfolio and watchlist, then the issuers with purchases. That covers no
            // whole day, so abdeckung and bis stay empty and the state does not advance.
            if (lauf.bis == null) {
                val symbolCik = symbol?.let { s -> d.geschaefte.firstOrNull { it.k.equals(s, true) }?.c?.takeIf { it.isNotBlank() } ?: ipoCik(s) }
                val abTag = runCatching { java.time.LocalDate.parse(d.stand).toString() }.getOrDefault(heute.minusDays(30).toString())
                for (cik in app.tryfolio.market.SecInsider.fallbackOrder(symbolCik, eigene, gesucht)) {
                    val j = text("https://data.sec.gov/submissions/CIK" + cik.padStart(10, '0') + ".json") ?: break
                    app.tryfolio.market.SecInsider.form4Accessions(j, abTag).forEach { if (it !in bekannt) offen[it] = cik }
                }
            }
        }
        if (symbol != null) {
            val cik = d.geschaefte.firstOrNull { it.k.equals(symbol, true) }?.c?.takeIf { it.isNotBlank() } ?: ipoCik(symbol)
            if (!cik.isNullOrBlank()) {
                text("https://data.sec.gov/submissions/CIK" + cik.padStart(10, '0') + ".json")?.let { j ->
                    val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(j).jsonObject }.getOrNull()
                    val r = o?.get("filings")?.jsonObject?.get("recent")?.jsonObject
                    val formen = r?.get("form")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    val nummern = r?.get("accessionNumber")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    if (r != null) symbolGelesen = true
                    formen.indices.filter { formen[it] == "4" }.take(40).forEach { i -> nummern.getOrNull(i)?.let { if (it !in bekannt) offen[it] = cik } }
                }
            }
        }
        val aus = ArrayList<app.tryfolio.market.SecInsider.Geschaeft>()
        for ((a, cik) in offen.entries.take(app.tryfolio.market.SecInsider.ABRUF_BUDGET + 40)) {
            val index = text(app.tryfolio.market.SecInsider.filingDirectoryUrl(cik, a)) ?: continue
            val datei = app.tryfolio.market.SecInsider.xmlFileName(index) ?: continue
            val xml = text(app.tryfolio.market.SecInsider.filingArchiveUrl(cik, a, datei)) ?: continue
            aus += app.tryfolio.market.SecInsider.parseForm4(xml, a)
        }
        return SecAbruf(aus, abdeckung, bis, symbolGelesen)
    }

    // ------------------------------------------------------------ SEC: Form 144 and Schedule 13D/13G per stock (since 5.91)

    private val secFormenDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "sec_formen.json")) }
    private val secFormenLock = kotlinx.coroutines.sync.Mutex()
    private val _secFormen = MutableStateFlow<Map<String, app.tryfolio.market.SecFormen.Stand>>(emptyMap())
    @Volatile private var secFormenGeladen = false
    @Volatile private var secKuerzel: String? = null

    // Per symbol announced sales and major shareholders, stored on the device.
    val secFormen: StateFlow<Map<String, app.tryfolio.market.SecFormen.Stand>> = _secFormen.asStateFlow()

    // With a contact address under Zugaenge at most every twelve hours per stock: list of the issuer's filings,
    // then only unread Form 144 (120 days, at most 15) and Schedule 13D/13G (three years, at most 20).
    // Computation (merging, filtering, reading the answers) off the main thread, so that the page does not stutter while loading (0.68)
    suspend fun loadSecForms(symbol: String) = withContext(Dispatchers.Default) { secFormenLock.withLock {
        if (!secFormenGeladen) {
            secFormenGeladen = true
            withContext(Dispatchers.IO) { runCatching { app.tryfolio.market.SecFormen.readFrom(secFormenDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
                ?.let { _secFormen.value = it.werte + _secFormen.value }
        }
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withLock
        val alt = _secFormen.value[symbol] ?: app.tryfolio.market.SecFormen.Stand()
        val jetzt = System.currentTimeMillis()
        if (jetzt - alt.abgerufen < 12 * 3_600_000L) return@withLock
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        suspend fun text(url: String): String? { delay(150); return runCatching { secNetz.buildRequest(url, kopf).takeIf { it.ok }?.text }.getOrNull() }
        val cik = withContext(Dispatchers.IO) { secInsiderState() }.geschaefte.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
            ?: (secKuerzel ?: text(app.tryfolio.market.SecFormen.KUERZEL)?.also { secKuerzel = it })?.let { app.tryfolio.market.SecFormen.cikFromTickers(it, symbol) }
            ?: return@withLock
        val subText = text(app.tryfolio.market.SecFormen.submissionsUrl(cik)) ?: return@withLock
        val liste = app.tryfolio.market.SecFormen.listEntries(subText)
        val npx = app.tryfolio.market.SecFormen.npxFromSubmissions(subText, cik)
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        // Filings of Schedule 13D and 13G that were read before 0.88 do not know the issuer yet: read once anew
        // [0.88 wave 1] 13D without a read intention (Item 4) likewise read once anew
        val ohneEmittent = alt.halter.filter { it.emittentCik.isEmpty() || (it.aktiv && it.absicht.isEmpty()) }.map { it.a }.toSet()
        val bekannt = alt.gelesen.toHashSet().apply { removeAll(ohneEmittent) }
        val f144 = liste.filter { it.form.startsWith("144") && it.eingang >= heute.minusDays(120).toString() && it.accession !in bekannt }.take(15)
        val f13 = liste.filter { it.form.startsWith("SCHEDULE 13") && it.eingang >= heute.minusDays(1100).toString() && it.accession !in bekannt }.take(20)
        // [0.88] Form 3 (initial filing of new insiders): newest filings of the last year, at most twelve per fetch
        val f3 = liste.filter { it.form == "3" && it.eingang >= heute.minusDays(365).toString() && it.accession !in bekannt }.take(app.tryfolio.market.SecErst.DOKUMENTE_JE_ABRUF)
        val verkaeufe = ArrayList<app.tryfolio.market.SecFormen.Verkauf>()
        val halter = ArrayList<app.tryfolio.market.SecFormen.Halter>()
        val erst = ArrayList<app.tryfolio.market.SecFormen.Erst>()
        val gelesen = ArrayList<String>()
        for (e in f144 + f13 + f3) {
            val xml = text(app.tryfolio.market.SecInsider.filingArchiveUrl(cik, e.accession, e.datei)) ?: continue
            gelesen += e.accession
            withContext(Dispatchers.Default) {
                if (e.form.startsWith("144")) verkaeufe += app.tryfolio.market.SecFormen.parseForm144(xml, e.accession, e.eingang)
                else if (e.form == "3") erst += app.tryfolio.market.SecErst.parseForm3(xml, e.accession, e.eingang)
                else halter += app.tryfolio.market.SecFormen.readSchedule13(xml, e.form, e.accession, e.eingang)
            }
        }
        val grenze = heute.minusDays(365).toString()
        val n = app.tryfolio.market.SecFormen.Stand(
            abgerufen = jetzt,
            verkaeufe = (alt.verkaeufe + verkaeufe).filter { it.gemeldet >= grenze || it.tag >= grenze },
            halter = alt.halter.filter { it.a !in ohneEmittent } + halter,
            gelesen = (alt.gelesen + gelesen).distinct().takeLast(600),
            npx = npx ?: alt.npx,
            erst = (alt.erst + erst).filter { it.tag >= grenze }.distinctBy { it.a + "|" + it.cik + "|" + it.p },
        )
        _secFormen.value = _secFormen.value + (symbol to n)
        withContext(Dispatchers.IO) {
            runCatching { secFormenDatei.writeOut(app.tryfolio.market.SecFormen.writeOut(app.tryfolio.market.SecFormen.Datei(_secFormen.value)).toByteArray(Charsets.UTF_8)) }
        }
    }
    }

    // ------------------------------------------------------------ What investors write (5.92, market/Briefabrufe.kt)

    private val briefNetz by lazy { app.tryfolio.market.Briefabrufe(MarketApi(), store.ordner) }

    // Letters of the senders; due ones are caught up, otherwise the state on the device.
    suspend fun investorLetters(netz: Boolean = true): List<app.tryfolio.engine.Investorenbriefe.Brief> =
        runCatching { if (netz) briefNetz.fetchLetters() else briefNetz.storedValue() }.getOrDefault(emptyList())

    // Passages in fund reports at the SEC; only with a contact address under Zugaenge, otherwise nothing.
    suspend fun secInvestorLetters(symbol: String, name: String): List<app.tryfolio.engine.Investorenbriefe.Fundstelle> {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return emptyList()
        return runCatching { briefNetz.sec(symbol, name, kennung) }.getOrDefault(emptyList())
    }

    // Segments, regions and major customers from the newest annual report at the SEC as well as the parent company from GLEIF
    // (0.74, market/Firmenberichte.kt); stored per security on the device, fetch only when opening the card.
    val firmenberichte: app.tryfolio.market.Firmenberichte by lazy { newCompanyReports() }

    // ------------------------------------------------------------ Government: further members via OGE and White House (since 5.91)

    private val ogeDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "regierung_oge.json")) }
    private val ogeLock = kotlinx.coroutines.sync.Mutex()
    private val ogeNetz by lazy { MarketApi() }
    private val _ogeRegierung = MutableStateFlow<app.tryfolio.market.RegierungOge.Datei?>(null)

    // Persons with linked 278-T and their read trades; only on the device, for own use.
    val ogeRegierung: StateFlow<app.tryfolio.market.RegierungOge.Datei?> = _ogeRegierung.asStateFlow()

    private fun ogeState(): app.tryfolio.market.RegierungOge.Datei {
        _ogeRegierung.value?.let { return it }
        val d = runCatching { app.tryfolio.market.RegierungOge.readFrom(ogeDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
            ?: app.tryfolio.market.RegierungOge.Datei()
        _ogeRegierung.value = d
        return d
    }

    // List anew at most once a day (pages of the OGE with 100 each, the page of the White House), then unread
    // PDFs one after another with a pause: with id all of this person, otherwise the 25 newest. Without netz only the state. Since 5.92
    // also the financial disclosures (278e) of the persons of the list.
    suspend fun loadOge(id: String? = null, netz: Boolean = true): app.tryfolio.market.RegierungOge.Datei = ogeLock.withLock {
        var d = withContext(Dispatchers.IO) { ogeState() }
        if (!netz) return@withLock d
        val jetzt = System.currentTimeMillis()
        var geaendert = false
        var whSeite: String? = null
        if (jetzt - d.abgerufen > 24 * 3_600_000L) {
            val eintraege = ArrayList<app.tryfolio.market.RegierungOge.Eintrag>()
            var erreicht = false
            var start = 0
            while (start < 1000) {
                val text = runCatching { ogeNetz.buildRequest(app.tryfolio.market.RegierungOge.ogeListUrl(start)).takeIf { it.ok }?.text }.getOrNull() ?: break
                val (gesamt, liste) = app.tryfolio.market.RegierungOge.parseOgeList(text)
                erreicht = true
                eintraege += liste
                start += 100
                if (start >= gesamt) break
                delay(300)
            }
            whSeite = runCatching { ogeNetz.buildRequest(app.tryfolio.market.RegierungOge.WEISSES_HAUS, mapOf("Accept" to "text/html")).takeIf { it.ok }?.text }.getOrNull()
            whSeite?.let { erreicht = true; eintraege += app.tryfolio.market.RegierungOge.parseWhiteHouseFilings(it) }
            if (erreicht) { d = app.tryfolio.market.RegierungOge.mergeForeignPayload(d, eintraege, jetzt); geaendert = true }
        }
        // Financial disclosures (since 5.92): linked 278e of the OGE and the White House, likewise at most once a day
        if (d.personen.isNotEmpty() && jetzt - d.vAbgerufen > 24 * 3_600_000L) {
            val vListe = ArrayList<app.tryfolio.market.RegierungOge.VEintrag>()
            var erreicht = false
            for (begriff in app.tryfolio.market.RegierungOge.findOgeAssetReports(java.time.LocalDate.now().year)) {
                var start = 0
                while (start < 500) {
                    delay(300)
                    val text = runCatching { ogeNetz.buildRequest(app.tryfolio.market.RegierungOge.ogeSearchUrl(begriff, start)).takeIf { it.ok }?.text }.getOrNull() ?: break
                    val (gesamt, liste) = app.tryfolio.market.RegierungOge.parseOgeAssetList(text)
                    erreicht = true
                    vListe += liste
                    start += 100
                    if (start >= gesamt) break
                }
            }
            (whSeite ?: runCatching { ogeNetz.buildRequest(app.tryfolio.market.RegierungOge.WEISSES_HAUS, mapOf("Accept" to "text/html")).takeIf { it.ok }?.text }.getOrNull())
                ?.let { erreicht = true; vListe += app.tryfolio.market.RegierungOge.parseWhiteHouseAssets(it) }
            if (erreicht) {
                d = app.tryfolio.market.RegierungOge.mergeAssetEntries(d, vListe).copy(vAbgerufen = jetzt)
                geaendert = true
            }
        }
        val offen = d.personen.filter { id == null || it.id == id }.flatMap { p -> p.meldungen.filter { !it.gelesen }.map { p.id to it } }
            .sortedByDescending { it.second.tag }.take(if (id != null) 40 else 25)
        // Two filings at once instead of one after another (the list needed 40 seconds until figures were there); entered in order
        val gelesen = coroutineScope {
            val tor = kotlinx.coroutines.sync.Semaphore(2)
            offen.map { (pid, m) ->
                async {
                    tor.withPermit {
                        delay(150)
                        val roh = runCatching { ogeNetz.fileOf(m.pdf, 8_000_000) }.getOrNull() ?: return@withPermit null
                        Triple(pid, m, withContext(Dispatchers.Default) { app.tryfolio.market.RegierungOge.parseTradeReport(app.tryfolio.market.PdfText.linesFor(roh)) })
                    }
                }
            }.awaitAll()
        }
        for (r in gelesen) {
            if (r == null) continue
            d = app.tryfolio.market.RegierungOge.enterInto(d, r.first, r.second.pdf, r.third)
            geaendert = true
        }
        if (geaendert) _ogeRegierung.value = d
        // Read the newest financial disclosure per person (if it is empty or scanned, the next older one); in the list
        // at most 12 per call in the order of the list, on the page of a person up to three
        repeat(if (id != null) 3 else 1) {
            val vOffen = d.personen.filter { id == null || it.id == id }
                .mapNotNull { p -> app.tryfolio.market.RegierungOge.pendingAssetFiling(p)?.let { p.id to it } }
                .take(if (id != null) 1 else 12)
            val gelesenV = coroutineScope {
                val tor = kotlinx.coroutines.sync.Semaphore(2)
                vOffen.map { (pid, m) ->
                    async {
                        tor.withPermit {
                            delay(150)
                            val roh = runCatching { ogeNetz.fileOf(m.pdf, 16_000_000) }.getOrNull() ?: return@withPermit null
                            Triple(pid, m, withContext(Dispatchers.Default) { app.tryfolio.market.RegierungOge.parseAssetReport(app.tryfolio.market.PdfText.linesFor(roh)) })
                        }
                    }
                }.awaitAll()
            }
            for (r in gelesenV) {
                if (r == null) continue
                d = app.tryfolio.market.RegierungOge.recordAssetReport(d, r.first, r.second.pdf, r.third)
                geaendert = true
            }
        }
        _ogeRegierung.value = d
        if (geaendert) withContext(Dispatchers.IO) {
            runCatching { ogeDatei.writeOut(app.tryfolio.market.RegierungOge.writeOut(d).toByteArray(Charsets.UTF_8)) }
        }
        d
    }

    // ------------------------------------------------------------ Notes

    // Set a note on a security; empty deletes it.
    fun setStockNote(symbol: String, text: String) {
        val t = text.trim().take(app.tryfolio.data.NOTIZ_MAX)
        store.update { it.copy(notizen = if (t.isEmpty()) it.notizen - symbol else it.notizen + (symbol to t)) }
    }

    // Tick a topic of the annual report as checked by hand, or take the tick back. report: filing date of the report, "" if unknown
    fun setOwnCheck(symbol: String, topic: app.tryfolio.engine.ReportReading.Topic, on: Boolean, report: String) {
        val day = java.time.LocalDate.now().toString()
        store.update { it.copy(ownChecks = app.tryfolio.engine.OwnChecks.toggle(it.ownChecks, symbol, topic, on, day, report)) }
    }

    // ------------------------------------------------------------ Investment thesis and own rules (since 5.91)

    // After a purchase or a buy order: save the thesis (reason for buying into the note of the security) and count.
    fun thesisAfterBuy(symbol: String, eingabe: app.tryfolio.engine.Anlagethese.Eingabe?, regelbruch: Boolean) {
        val now = System.currentTimeMillis()
        store.update { acc ->
            var a = acc
            if (eingabe != null) {
                val grund = eingabe.grund.trim()
                if (grund.isNotEmpty()) {
                    val alt = a.notizen[symbol].orEmpty()
                    val neu = if (alt.isBlank()) grund else if (alt.contains(grund)) alt else "$alt\n\n$grund"
                    a = a.copy(notizen = a.notizen + (symbol to neu.take(app.tryfolio.data.NOTIZ_MAX)))
                }
                val t = app.tryfolio.data.These(
                    ausstieg = eingabe.ausstieg.trim().take(500), obergrenze = eingabe.obergrenze, pruefAm = eingabe.pruefAm, seit = now,
                    grund = grund,
                )
                a = a.copy(thesen = a.thesen + (symbol to t))
            }
            val z = a.theseZaehler
            a.copy(theseZaehler = z.copy(
                kaeufe = z.kaeufe + 1,
                mitThese = z.mitThese + if (eingabe != null) 1 else 0,
                regelbrueche = z.regelbrueche + if (regelbruch) 1 else 0,
            ))
        }
    }

    // „Grund gilt noch“: next review date in three months.
    fun confirmThesis(symbol: String) {
        val now = System.currentTimeMillis()
        store.update { a ->
            val t = a.thesen[symbol] ?: return@update a
            a.copy(
                thesen = a.thesen + (symbol to app.tryfolio.engine.Anlagethese.confirmNow(t, now)),
                theseZaehler = a.theseZaehler.copy(bestaetigt = a.theseZaehler.bestaetigt + 1),
            )
        }
        _toast.value = S.thBestaetigtToast
    }

    // „Verkaufen erwaegen“: counted; the date rests until it is confirmed or the thesis is removed.
    fun markThesisConsidered(symbol: String) {
        store.update { a ->
            if (symbol !in a.thesen) a
            else a.copy(theseZaehler = a.theseZaehler.copy(erwogen = a.theseZaehler.erwogen + 1))
        }
    }

    fun removeThesis(symbol: String) {
        store.update { it.copy(thesen = it.thesen - symbol) }
    }

    fun setPortfolioRules(r: app.tryfolio.data.DepotRegeln) {
        store.update { it.copy(depotRegeln = r) }
    }

    // Warnings of the own rules on a purchase of betrag euros; for derivatives key is the product id.
    fun buyWarnings(key: String, betrag: Double, obergrenze: Double, hebel: Boolean): List<app.tryfolio.engine.Anlagethese.Befund> {
        val acc = account.value
        if (!acc.depotRegeln.aktiv && obergrenze <= 0) return emptyList()
        val v = valuation.value
        val position = v.positions.filter { it.key == key }.sumOf { it.value }
        return app.tryfolio.engine.Anlagethese.checkPurchase(acc.depotRegeln, obergrenze, v.securities + v.cash, v.cash, position, betrag, hebel)
    }

    // Reminds once per review date of held securities with a thesis; a tap opens the security.
    private fun remindTheses(now: Long) {
        val acc = account.value
        if (acc.thesen.isEmpty()) return
        val gehalten = acc.positions.filter { !it.isDerivative }.mapTo(HashSet()) { it.symbol }
        val faellig = app.tryfolio.engine.Anlagethese.dueOnes(acc.thesen, gehalten, now)
        if (faellig.isEmpty()) return
        store.update { a -> a.copy(thesen = a.thesen.mapValues { (s, t) -> if (s in faellig) t.copy(gemeldetAm = now) else t }) }
        val n = notifier ?: return
        faellig.forEach { s ->
            val name = acc.positions.firstOrNull { it.symbol == s && !it.isDerivative }?.name ?: s
            n.notify(Notifier.CHANNEL_ALERTS, S.thFrage, withQuoteLine(S.thNotification(name), quoteLine(s)), ziel = app.tryfolio.data.WidgetZiel.instrumentLink(s))
        }
    }

    // ------------------------------------------------------------ Monthly deposit (since 5.91)

    // Create or change; only in the practice portfolio.
    fun setDepositPlan(betrag: Double, tag: Int): Boolean {
        if (!betrag.isFinite() || betrag <= 0) { _toast.value = S.invalidAmount; return false }
        val now = System.currentTimeMillis()
        store.update { a ->
            val alt = a.einzahlplan
            a.copy(einzahlplan = if (alt == null) app.tryfolio.engine.Einzahlplaene.createNew(betrag, tag, now)
                else app.tryfolio.engine.Einzahlplaene.editPlan(alt, betrag, tag, now))
        }
        _toast.value = S.ezGespeichert
        return true
    }

    fun pauseDepositPlan(pausiert: Boolean) {
        val now = System.currentTimeMillis()
        store.update { a ->
            val p = a.einzahlplan ?: return@update a
            a.copy(einzahlplan = if (pausiert) p.copy(pausiert = true) else app.tryfolio.engine.Einzahlplaene.resumePlan(p, now))
        }
    }

    fun deleteDepositPlan() {
        store.update { it.copy(einzahlplan = null) }
    }

    // ------------------------------------------------------------ Account

    // New portfolio; announce = false during setup, there is nothing to reset there.
    fun reset(capital: Double = Trading.START_CASH, announce: Boolean = true) {
        store.reset(capital)
        if (announce) _toast.value = S.accountReset
    }

    // Read an export of a broker: convert rows and assign a Yahoo symbol to every security (catalog of the app,
    // otherwise Yahoo search for the ISIN, German listing preferred; crypto as BTC-EUR). Returns a preview
    // without changing anything; null if the format is unknown or the file has no rows.
    suspend fun readBrokerExport(text: String): app.tryfolio.engine.TradeRepublicImport.Ergebnis? {
        val tr = app.tryfolio.engine.TradeRepublicImport
        val format = app.tryfolio.engine.BrokerExport.recognize(text) ?: return null
        val (zeilen, bericht) = withContext(Dispatchers.Default) { app.tryfolio.engine.BrokerExport.parseWithReport(format, text) }
        // A file without a readable row is an error, even if it was recognized
        if (zeilen.isEmpty()) return null
        val katalog = Symbols.all.filter { it.isin.isNotBlank() }.associate { it.isin to it.symbol }
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(6)
        val kuerzel = coroutineScope {
            tr.needsMapping(zeilen).map { (k, klasse) ->
                async {
                    gleichzeitig.withPermit {
                        val s = if (klasse == "CRYPTO") "$k-EUR".takeIf { c -> runCatching { market.snapshot(listOf(c))[c]?.price ?: 0.0 }.getOrDefault(0.0) > 0 }
                        // Exchange symbol instead of ISIN (Revolut, partly IBKR and Trading 212):
                        // the symbol itself if it has a price
                        else if (!app.tryfolio.engine.BrokerExport.looksLikeIsin(k)) k.uppercase().takeIf { c -> runCatching { market.snapshot(listOf(c))[c]?.price ?: 0.0 }.getOrDefault(0.0) > 0 }
                            ?: runCatching { market.searchYahoo(k) }.getOrDefault(emptyList()).firstOrNull { it.symbol.substringBefore('.').equals(k, true) }?.symbol
                        else katalog[k] ?: lookupSymbolByIsin(k)
                        s?.let { k to it }
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }
        return withContext(Dispatchers.Default) {
            tr.previewOf(zeilen, kuerzel, account.value, System.currentTimeMillis(), format.anzeige, format.praefix)
                .copy(ungelesen = bericht.ungelesen, ungelesenBeispiele = bericht.beispiele.toList(), ohneWechselkurs = bericht.ohneWechselkurs, ungeprueft = format.ungeprueft)
        }
    }

    // Read local PDFs with one or more securities statements of a German broker (brokers see BrokerPdfImport.Broker).
    // Reliably read documents go into the preview, documents of the text that are not reliably read are listed next to them as unread (the preview reports them without examples).
    // A PDF without one reliably read document yields null.
    suspend fun readBrokerPdf(pdf: ByteArray): app.tryfolio.engine.TradeRepublicImport.Ergebnis? = readBrokerPdf(listOf(pdf))

    // Several PDFs at once (Android and desktop): all documents go into one preview, the same file twice counts once.
    // unlesbar: chosen files that could not be read in, they count as not read.
    suspend fun readBrokerPdf(pdfs: List<ByteArray>, unlesbar: Int = 0): app.tryfolio.engine.TradeRepublicImport.Ergebnis? {
        val tr = app.tryfolio.engine.TradeRepublicImport
        val imp = app.tryfolio.engine.BrokerPdfImport
        val gelesen = withContext(Dispatchers.Default) { imp.parseMultiplePdfs(pdfs) }.let { it.copy(nichtErkannt = it.nichtErkannt + unlesbar) }
        val erste = gelesen.abrechnungen.firstOrNull() ?: return null
        // A preview applies to one broker: documents of another broker in the same PDF count as not read
        val abrechnungen = gelesen.abrechnungen.filter { it.broker == erste.broker }
        val offen = gelesen.nichtErkannt + (gelesen.abrechnungen.size - abrechnungen.size)
        val kurse = market.fxKurse.value
        // Identical ids in one file (two identical partial executions) get a number, so that no booking is dropped
        val gesehen = HashMap<String, Int>()
        val zeilen = abrechnungen.map { a ->
            val z = imp.toImportRow(a, kurse)
            val n = (gesehen[z.id] ?: 0) + 1
            gesehen[z.id] = n
            if (n == 1) z else z.copy(id = "${z.id}-$n")
        }
        val katalog = Symbols.all.filter { it.isin.isNotBlank() }.associate { it.isin to it.symbol }
        val kuerzel = abrechnungen.map { it.isin }.distinct().mapNotNull { isin -> (katalog[isin] ?: lookupSymbolByIsin(isin))?.let { isin to it } }.toMap()
        return withContext(Dispatchers.Default) {
            tr.previewOf(zeilen, kuerzel, account.value, System.currentTimeMillis(), erste.broker.anzeige, erste.broker.praefix)
                .copy(
                    ohneWechselkurs = abrechnungen.count { imp.isRateMissing(it, kurse) },
                    ungelesen = offen,
                )
        }
    }

    // Take over a read broker export: replaces the portfolio or is added to the current one.
    fun applyBrokerImport(e: app.tryfolio.engine.TradeRepublicImport.Ergebnis, zusammenfuehren: Boolean) {
        var alt = store.account.value
        var neu = e.konto
        if (zusammenfuehren) {
            // Computed against the state of now, not that of the preview: order, dividend or savings plan in between would otherwise be lost
            var gedeckt = true
            store.update { jetzt ->
                val ergaenzung = if (e.ergaenzung == null) null else e.neuRechnen?.invoke(jetzt)?.ergaenzung ?: e.ergaenzung
                alt = jetzt
                neu = ergaenzung ?: app.tryfolio.engine.Zusammenfuehren.mergedAccounts(jetzt, e.konto)
                // Sold options stay covered: no merging that gives away tied shares
                gedeckt = StillhalterDepot.areSharesCovered(neu)
                if (gedeckt) neu else jetzt
            }
            if (!gedeckt) { _toast.value = S.error(Err.GEBUNDEN, ""); return }
        } else {
            if (!StillhalterDepot.areSharesCovered(neu)) { _toast.value = S.error(Err.GEBUNDEN, ""); return }
            store.replace(neu)
        }
        partsCache.clear()
        syncTracked()
        _toast.value = S.trImported(e.quelle, if (zusammenfuehren) neu.transactions.size - alt.transactions.size else e.konto.transactions.size)
    }

    // [0.78] Reconciliation with the Flex report of Interactive Brokers (FlexLauf)
    val flex by lazy { FlexLauf(this, scope) }

    // Book a confirmed proposal of a reconciliation.
    internal fun applySyncedAccount(neu: Account): Boolean {
        if (!StillhalterDepot.areSharesCovered(neu)) { _toast.value = S.error(Err.GEBUNDEN, ""); return false }
        store.replace(neu)
        partsCache.clear()
        syncTracked()
        return true
    }

    // Backup with all portfolios: account is the main portfolio, the others are under weitereDepots (backups before 0.85 know only
    // the main portfolio). A portfolio that cannot be read is missing.
    // [3011] Names of the portfolios that the last export could not read
    @Volatile private var exportUnlesbar: List<String> = emptyList()

    // Message after an export: size, for unreadable portfolios additionally the warning with the names
    fun exportMessage(kb: Int): String =
        S.exportDone(kb) + exportUnlesbar.takeIf { it.isNotEmpty() }?.let { "\n" + app.tryfolio.i18n.Offene3011Texte.t("ex.depotsFehlen", it.joinToString(", ")) }.orEmpty()

    // With user data (finder filters and alerts, followed persons, own imports); hence suspend
    suspend fun exportJson(): String {
        val nutzerdaten = collectUserData()
        val (alle, fehlen) = store.allAccountsChecked()
        exportUnlesbar = fehlen
        val haupt = alle.firstOrNull { it.first.id == app.tryfolio.data.DepotVerwaltung085.HAUPT_ID }
        val weitere = alle.filter { it.first.id != app.tryfolio.data.DepotVerwaltung085.HAUPT_ID }
            .map { (e, k) -> Backup.DepotSicherung(e.id, e.name, k) }
        return Backup.export(
            haupt?.second ?: account.value, settingsFlow.value, companies = companies.value,
            weitere = weitere, hauptName = haupt?.first?.name.orEmpty(), nutzerdaten = nutzerdaten,
        )
    }

    // Take over a portfolio from a file; returns an error message or null. zusammenfuehren: the
    // file is added to the current portfolio, the settings stay; otherwise it replaces the portfolio.
    // Company data from a backup: logos only from Wikimedia, addresses only https, so that no tracking pixels get in.
    internal fun sanitizedCompany(c: CompanyInfo) = c.copy(
        logoUrl = c.logoUrl.takeIf { it.startsWith("https://upload.wikimedia.org/") || it.startsWith("https://commons.wikimedia.org/") } ?: "",
        website = c.website.takeIf { it.startsWith("https://") } ?: "",
    )

    // [0.88] Take over settings from a backup (import and sync via a folder)
    // mitSteuerId: only when reading in an old file (the sync never reconciles the tax ID)
    internal suspend fun applyPortableSettings(ps: Backup.PortableSettings, mitSteuerId: Boolean = true) {
        settings.update { s ->
            s.copy(
                ownerName = ps.ownerName.ifBlank { s.ownerName },
                interestBps = ps.interestBps,
                interestAuto = ps.interestAuto,
                spreadStockBps = ps.spreadStockBps,
                spreadDerivativeBps = ps.spreadDerivativeBps,
                allowance = ps.allowance,
                taxId = if (mitSteuerId) ps.taxId.ifBlank { s.taxId } else s.taxId,
                land = ps.land.ifBlank { s.land },
                steuerSatz = if (ps.land.isBlank()) s.steuerSatz else ps.steuerSatz,
                kategorien = ps.kategorien.ifBlank { s.kategorien },
                chartZeichnungen = ps.chartZeichnungen.ifBlank { s.chartZeichnungen },
                metric = runCatching { Metric.valueOf(ps.metric) }.getOrDefault(s.metric),
                language = runCatching { Lang.valueOf(ps.language) }.getOrDefault(s.language),
                kostenbasis = ps.kostenbasis.takeIf { k -> runCatching { app.tryfolio.engine.KostenbasisMethode.valueOf(k) }.isSuccess } ?: s.kostenbasis,
                waehrung = ps.waehrung.ifBlank { s.waehrung },
                waehrungJeEuro = rateForCurrencyChange(s.waehrung, s.waehrungJeEuro, ps.waehrung.ifBlank { s.waehrung }, market.fxKurse.value),
                divWiederanlage = ps.divWiederanlage ?: s.divWiederanlage,
                // Own feeds: every address is checked again when read in, invalid ones are dropped
                newsFeedKategorien = ps.newsFeeds.takeIf { f -> f.isNotBlank() }?.let { f -> EigenerFeed.text(EigenerFeed.readFrom(f)) } ?: s.newsFeedKategorien,
            )
        }
    }

    suspend fun importJson(text: String, zusammenfuehren: Boolean = false): String? {
        val parsed = Backup.parse(text)
        return when (parsed) {
            is Backup.Outcome.Error -> S.importError(parsed.code, parsed.extra)
            is Backup.Outcome.Ok -> {
                val p = parsed.payload
                // If not all portfolios of the backup fit, do not even start: a half import would leave overwritten portfolios behind
                val vorhanden = store.depotVerzeichnis.value.eintraege.map { it.id }
                val ids = (p.weitereDepots.map { app.tryfolio.data.DepotVerwaltung085.safeId(it.id) } + if (p.weitereDepots.isEmpty()) emptyList() else listOf(app.tryfolio.data.DepotVerwaltung085.HAUPT_ID)).distinct()
                if ((vorhanden + ids).distinct().size > app.tryfolio.data.DepotVerwaltung085.MAX_DEPOTS) return app.tryfolio.i18n.Ausbau085Texte.t("depot.importFehler")
                if (zusammenfuehren) {
                    val mehrere = p.hauptName.isNotBlank() || p.weitereDepots.isNotEmpty()
                    if (mehrere && app.tryfolio.data.DepotVerwaltung085.HAUPT_ID in vorhanden) {
                        // Backup from 0.85 on: its main portfolio belongs to the main portfolio, not to the one that is currently open
                        val erg = store.updatePortfolio(app.tryfolio.data.DepotVerwaltung085.HAUPT_ID) { app.tryfolio.engine.Zusammenfuehren.mergedAccounts(it, p.account) }
                        if (erg == Store.Fortgeschrieben.FEHLER) return app.tryfolio.i18n.Ausbau085Texte.t("depot.importFehler")
                    } else store.replace(app.tryfolio.engine.Zusammenfuehren.mergedAccounts(store.account.value, p.account))
                    partsCache.clear()
                    // Further portfolios of the backup are added if their id does not exist yet (existing ones stay untouched)
                    for (w in p.weitereDepots) {
                        if (!store.putPortfolio(app.tryfolio.data.DepotVerwaltung085.safeId(w.id), w.name, w.account, nurNeu = true)) {
                            return app.tryfolio.i18n.Ausbau085Texte.t("depot.importFehler")
                        }
                    }
                    p.companies.values.forEach { if (companies.value[it.symbol] == null) store.putCompany(sanitizedCompany(it)) }
                    applyUserData(p.nutzerdaten)
                    _toast.value = S.depotMerged
                    return null
                }
                if (p.hauptName.isNotBlank() || p.weitereDepots.isNotEmpty()) {
                    // Backup from 0.85 on: every portfolio returns under its id (main portfolio and all others)
                    val hauptOk = store.putPortfolio(app.tryfolio.data.DepotVerwaltung085.HAUPT_ID, p.hauptName.ifBlank { app.tryfolio.i18n.Ausbau085Texte.t("depot.haupt") }, p.account)
                    val weitereOk = p.weitereDepots.all { w -> store.putPortfolio(app.tryfolio.data.DepotVerwaltung085.safeId(w.id), w.name, w.account) }
                    if (!hauptOk || !weitereOk) return app.tryfolio.i18n.Ausbau085Texte.t("depot.importFehler")
                } else {
                    // Older backup: it contains a single portfolio and replaces the active one
                    store.replace(p.account)
                }
                portfolioSwitched()
                p.companies.values.forEach { store.putCompany(sanitizedCompany(it)) }
                applyPortableSettings(p.settings)
                applyUserData(p.nutzerdaten)
                _toast.value = S.depotImported
                null
            }
        }
    }

    // ------------------------------------------------------------ Derivatives

    // The leveraged products are generated from the respective current price. So that the detail page finds a
    // product again by its id, the generated products are remembered here.
    // Products in the portfolio take precedence, because they carry their own state (factor certificates).
    private val derivativeRegistry = ConcurrentHashMap<String, Derivative>()

    // Warrant for a reported option: same underlying, call or put, strike and expiry. Returns
    // the id for the derivatives page, null without a price of the underlying.
    suspend fun derivativeForOption(symbol: String, call: Boolean, strike: Double, verfallTag: Long): String? {
        runCatching { market.track(listOf(symbol)); market.refreshOne(symbol) }
        val q = quotes.value[symbol] ?: return null
        val spot = q.nativePrice.takeIf { it > 0 } ?: return null
        val name = q.name.ifBlank { Symbols.find(symbol)?.name ?: symbol }
        val d = Derivatives.warrantFor(symbol, name, spot, q.nativeCurrency.ifBlank { "USD" }, volatilityFor(symbol), call, strike, verfallTag)
        registerDerivatives(listOf(d))
        return d.id
    }

    fun registerDerivatives(list: List<Derivative>) {
        list.forEach { derivativeRegistry[it.id] = it }
    }

    // Known are products in the portfolio, in orders, on watchlists (they survive the restart) and those generated since startup.
    fun findDerivative(id: String): Derivative? =
        account.value.positions.firstOrNull { it.key == id }?.derivative
            ?: account.value.orders.firstOrNull { it.key == id }?.derivative
            ?: Watchlisten.findLeverageProduct(account.value, id) ?: derivativeRegistry[id]

    // Known product for an app ISIN (ZZTRY...), otherwise null. The ISIN is a hash value of the id and not reversible,
    // so only products that the app knows are found (see findDerivative and those generated since startup).
    fun derivativeByIsin(isin: String): Derivative? {
        // [0.88] Also the ISIN of a self-entered product of an issuer (see EigenesHebelprodukt)
        if (!Derivatives.isAppIsin(isin) && !app.tryfolio.engine.EigenesHebelprodukt.isValidIsin(isin)) return null
        val acc = account.value
        return (acc.positions.mapNotNull { it.derivative } + acc.orders.mapNotNull { it.derivative } + acc.hebelAlle + derivativeRegistry.values)
            .firstOrNull { Derivatives.isinFor(it) == isin }
    }

    // Issue a knock-out anew with a freely chosen leverage and remember it.
    fun customKnockout(symbol: String, long: Boolean, leverage: Double): Derivative? {
        val q = quotes.value[symbol] ?: return null
        if (q.nativePrice <= 0) return null
        val d = Derivatives.knockout(symbol, q.name.ifBlank { Symbols.name(symbol) }, q.nativePrice, q.nativeCurrency, long, leverage)
        derivativeRegistry[d.id] = d
        return d
    }

    // Master data and headlines, loaded once per security
    private val profileCache = ConcurrentHashMap<String, MarketApi.Profile>()
    // Time of the fetch per remembered profile
    private val profilAm = ConcurrentHashMap<String, Long>()
    private val PROFIL_FRIST_MS = 12 * 3_600_000L
    private val halterCache = ConcurrentHashMap<String, app.tryfolio.market.Halter.Daten>()
    private val newsCache = ConcurrentHashMap<String, Pair<Long, List<MarketApi.NewsItem>>>()
    private val NEWS_FRIST_MS = 30 * 60_000L
    private val newsKurz = ConcurrentHashMap<String, Pair<Long, List<MarketApi.NewsItem>>>()
    private val companyLock = ConcurrentHashMap<String, Boolean>()

    private val standJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }

    // Master data and metrics from memory without fetch: from this session (frisch), otherwise from the last start (alt).
    // The profile with the own fundamental data (import or fetch), also the remembered one that the page shows first
    private fun withOwnFigures(symbol: String, p: MarketApi.Profile): MarketApi.Profile = addEsef(symbol, app.tryfolio.engine.ImportFundamental.applyTo(symbol, p) ?: p)

    // [0.88 wave 3] ESEF statements (filings.xbrl.org) of European companies: state per security in memory, fetched in the background if Yahoo
    // leaves revenue, earnings, equity or debt empty and the security page is open (calculation and license in market/EsefRueckfall.kt)
    private val esefStand = ConcurrentHashMap<String, app.tryfolio.market.EsefRueckfall.Stand>()
    private val esefLaeuft = ConcurrentHashMap.newKeySet<String>()

    private fun cachedEsef(symbol: String): app.tryfolio.market.EsefRueckfall.Stand? =
        esefStand[symbol] ?: market.storedData("esef|$symbol")?.wert?.let { app.tryfolio.market.EsefRueckfall.readFrom(it) }?.also { esefStand[symbol] = it }

    private fun addEsef(symbol: String, p: MarketApi.Profile): MarketApi.Profile {
        if (!app.tryfolio.market.EsefRueckfall.gapIn(p) || !app.tryfolio.market.EsefRueckfall.isEuropeanIsin(isinFor(symbol))) return p
        return cachedEsef(symbol)?.let { app.tryfolio.market.EsefRueckfall.supplement(p, it) } ?: p
    }

    // When loading a profile only the stored state, never a fetch: finder and comparisons also load the profile in loops
    private fun esefSupplemented(symbol: String, p: MarketApi.Profile?): MarketApi.Profile? = p?.let { addEsef(symbol, it) }

    // Fetch of the ESEF statements only from the open security page: at most one run per security, stored for 14 days (3 days for an empty result).
    // Returns the supplemented profile if the fetch brought new fields, otherwise null.
    suspend fun esefForPage(symbol: String): MarketApi.Profile? {
        val p = profileCache[symbol] ?: return null
        if (Symbols.typeOf(symbol) != AssetType.STOCK || !app.tryfolio.market.EsefRueckfall.gapIn(p)) return null
        val isin = isinFor(symbol)
        if (!app.tryfolio.market.EsefRueckfall.isEuropeanIsin(isin)) return null
        val stand = cachedEsef(symbol)
        val frist = if (stand?.leer == true) app.tryfolio.market.EsefRueckfall.LEER_MS else app.tryfolio.market.EsefRueckfall.GUELTIG_MS
        if (stand != null && System.currentTimeMillis() - stand.abgerufen < frist) return null
        if (!esefLaeuft.add(symbol)) return null
        try {
            val neu = withContext(Dispatchers.IO) { runCatching { market.esefStatements(isin) }.getOrNull() } ?: return null
            esefStand[symbol] = neu
            runCatching { market.storeData("esef|$symbol", app.tryfolio.market.EsefRueckfall.writeOut(neu)) }
            val q = app.tryfolio.market.EsefRueckfall.supplement(p, neu)
            if (q === p) return null
            profileCache[symbol] = q
            return app.tryfolio.engine.ImportFundamental.applyTo(symbol, plausibleProfile(symbol, q))
        } finally { esefLaeuft.remove(symbol) }
    }

    suspend fun storedProfile(symbol: String): app.tryfolio.market.StandRegel.Gespeichert<MarketApi.Profile>? {
        profileCache[symbol]?.let { return app.tryfolio.market.StandRegel.Gespeichert(withOwnFigures(symbol, plausibleProfile(symbol, it)), System.currentTimeMillis(), true) }
        return withContext(Dispatchers.IO) {
            val e = market.storedData("profil|$symbol") ?: return@withContext null
            runCatching { standJson.decodeFromString<MarketApi.Profile>(e.wert) }.getOrNull()
                ?.let { app.tryfolio.market.StandRegel.Gespeichert(withOwnFigures(symbol, plausibleProfile(symbol, it)), e.t, false) }
        }
    }

    // Implausible per-share figures (earnings far above the expectation, P/E below 5) are also removed from a remembered
    // profile; the expectation may come from the price fetch (epsForward)
    // The totals (market cap, net income, equity) also check the per-share figures. If a profile is blocked,
    // its computed (or empty) P/E also applies in the price fetch, which many displays read as fallback (kgvSperre in quotes)
    private fun plausibleProfile(symbol: String, p: MarketApi.Profile): MarketApi.Profile {
        val q = quotes.value[symbol]
        val b = app.tryfolio.market.ProfilPlausibel.reconcileFiscalYears(app.tryfolio.market.ProfilPlausibel.cleaned(
            p, q?.epsErwartet?.takeIf { it > 0.0 },
            kurs = q?.nativePrice, boersenwert = app.tryfolio.engine.ExchangeRates.nativeMarketValue(q, market.fxKurse.value), handelsWaehrung = q?.nativeCurrency,
            aktie = Symbols.typeOf(symbol) == AssetType.STOCK,
            kgvKurs = market.quotes.value[symbol]?.peRatio,
        ), abschlussCache[symbol]?.second)
        if (b.jeAktieGesperrt || b.kgvAbgeglichen) { if (kgvSperre.value[symbol] != b.trailingPe) kgvSperre.update { it + (symbol to b.trailingPe) } }
        else if (symbol in kgvSperre.value) kgvSperre.update { it - symbol }
        return b
    }

    // Pull to refresh on the security page: fetch the profile anew; if the fetch fails, the remembered one stays
    suspend fun reloadProfile(symbol: String): MarketApi.Profile? {
        val alt = profileCache.remove(symbol)
        val neu = profileFor(symbol)
        if (neu == null && alt != null) { profileCache[symbol] = alt; return plausibleProfile(symbol, alt) }
        return neu
    }

    suspend fun profileFor(symbol: String): MarketApi.Profile? {
        // Ask again after twelve hours (dates for earnings and ex-date change), without an answer the remembered one still applies
        val gemerkt = profileCache[symbol]
        val alter = System.currentTimeMillis() - (profilAm[symbol] ?: 0L)
        if (gemerkt != null && (profilAm[symbol] == null || alter < PROFIL_FRIST_MS)) return app.tryfolio.engine.ImportFundamental.applyTo(symbol, plausibleProfile(symbol, gemerkt))
        // rang:profil:yahoo
        val roh = runCatching { market.profile(symbol) }.getOrNull()
        if (roh == null && gemerkt != null) {
            profilAm[symbol] = System.currentTimeMillis() - PROFIL_FRIST_MS + 10 * 60_000L
            return app.tryfolio.engine.ImportFundamental.applyTo(symbol, plausibleProfile(symbol, gemerkt))
        }
        val ersatz = if (roh == null || hasProfileGaps(roh)) runCatching { profileFromPeers(symbol, roh) }.getOrNull() ?: roh else roh
        // [0.81] If Yahoo leaves the core figures empty, the app computes them from the SEC statements (only empty fields, with their origin)
        // rang:profil:sec
        val p0 = runCatching { secSupplemented(symbol, ersatz) }.getOrNull() ?: ersatz
        // [0.88 wave 3] If Yahoo leaves revenue, earnings, equity or debt empty for a European company, they come from the ESEF statements
        val p1 = runCatching { esefSupplemented(symbol, p0) }.getOrNull() ?: p0
        // [08.12.] If analysts or earnings history are still missing, a lean query asks only financialData and earningsHistory
        val p = runCatching { yahooModulesSupplemented(symbol, p1) }.getOrNull() ?: p1
        // If the revenue series jumps, the annual financial statements come before the profile is remembered (plausibleProfile reconciles with it)
        if (p != null && app.tryfolio.market.ProfilPlausibel.hasRevenueJump(p)) runCatching { annualStatementsOrNull(symbol) }
        // Own fundamental data (import or fetch with an own key) takes precedence, also without a profile of the price source
        p ?: return app.tryfolio.engine.ImportFundamental.applyTo(symbol, null)
        runCatching { rememberEarningsDay(symbol, p) }
        // If Yahoo did not answer, p is only a stopgap from the statements: show it, but neither remember it nor write it over the full profile
        if (roh == null) return app.tryfolio.engine.ImportFundamental.applyTo(symbol, plausibleProfile(symbol, p))
        profileCache[symbol] = p
        profilAm[symbol] = System.currentTimeMillis()
        runCatching { market.storeData("profil|$symbol", standJson.encodeToString(p)) }
        return app.tryfolio.engine.ImportFundamental.applyTo(symbol, plausibleProfile(symbol, p))
    }

    // Days (since 1970, local time of the home exchange) on which business figures of a security outside the USA appeared. The earnings calendar
    // of Nasdaq knows only US securities; for others the app remembers the confirmed date as soon as the source jumps to the next one.
    fun cachedEarningsDays(symbol: String): List<Long> =
        market.storedData("zahlentage|$symbol")?.wert?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()

    // Earnings days of a security outside the USA, if a Finnhub key is set: the calendar of Finnhub via the US symbol
    // (ADR or OTC) of the last 130 days, the result is remembered. Without key, without US symbol, without hit or with
    // missing access (free plan) the remembered days remain. At most one fetch every six hours per security.
    private val zahlentageAbruf = ConcurrentHashMap<String, Long>()

    suspend fun earningsDays(symbol: String): List<Long> {
        val gemerkt = cachedEarningsDays(symbol)
        if ('.' !in symbol) return gemerkt
        val schluessel = settingsFlow.value.keyFinnhub.trim().ifEmpty { null } ?: return gemerkt
        val jetzt = System.currentTimeMillis()
        if (jetzt - (zahlentageAbruf[symbol] ?: 0L) < 6 * 3_600_000L) return gemerkt
        zahlentageAbruf[symbol] = jetzt
        val qz = app.tryfolio.market.Quartalszahlen
        val kandidaten = ((app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty()).filter { '.' !in it && '-' !in it && '=' !in it && !it.startsWith("^") } +
            listOfNotNull(market.optionsListing(symbol))).distinct().take(2)
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York"))
        for (us in kandidaten) {
            if (!news.kontingent.allowed(app.tryfolio.market.Abrufkontingent.FINNHUB)) break
            news.kontingent.bookEntry(app.tryfolio.market.Abrufkontingent.FINNHUB)
            val tage = app.tryfolio.market.rethrowCancellation {
                stimmungNetz.buildRequest(qz.finnhubSymbolCalendarUrl(us, heute.minusDays(130), heute), kalenderKopf + app.tryfolio.market.FinnhubKurse.headerOf(schluessel))
            }.getOrNull()?.takeIf { it.ok }?.text?.let { qz.parseFinnhubDays(it, symbol) }.orEmpty()
            if (tage.isNotEmpty()) {
                val alle = (gemerkt + tage).distinct().sorted().takeLast(12)
                market.storeData("zahlentage|$symbol", alle.joinToString(","))
                return alle
            }
        }
        return gemerkt
    }

    private fun rememberEarningsDay(symbol: String, neu: MarketApi.Profile) {
        if ('.' !in symbol) return
        val alt = market.storedData("profil|$symbol")?.wert?.let { runCatching { standJson.decodeFromString<MarketApi.Profile>(it) }.getOrNull() } ?: return
        val jetzt = System.currentTimeMillis()
        // The old, confirmed date is behind us and the source now names a different one: the figures have been published
        if (alt.earningsDate <= 0L || alt.earningsDate > jetzt || alt.quartal?.geschaetzt == true || neu.earningsDate == alt.earningsDate) return
        val zone = app.tryfolio.market.Quartalszahlen.placeFor(symbol)?.zone ?: java.time.ZoneOffset.UTC
        val tag = java.time.Instant.ofEpochMilli(alt.earningsDate).atZone(zone).toLocalDate().toEpochDay()
        val bisher = cachedEarningsDays(symbol)
        if (tag in bisher) return
        market.storeData("zahlentage|$symbol", (bisher + tag).sorted().takeLast(12).joinToString(","))
    }

    // Today's metrics of a real stock for the example lines of the financial knowledge: portfolio, then watchlist, then large
    // index securities. Without network the state stays empty and the lessons show no line.
    suspend fun loadLearningExamples() {
        val konto = account.value
        val kandidaten = (konto.positions.filter { it.derivative == null }.map { it.symbol } + konto.watchlist + app.tryfolio.engine.Lernbeispiele.ERSATZ)
            .distinct().filter { app.tryfolio.market.Symbols.typeOf(it) == app.tryfolio.data.AssetType.STOCK }.take(6)
        val aktien = ArrayList<app.tryfolio.engine.Lernbeispiele.Aktie>()
        for ((i, s) in kandidaten.withIndex()) {
            val p = profileFor(s) ?: continue
            val kgv = app.tryfolio.engine.Bewertungsblick.priceEarningsOrNull(p.trailingPe, quotes.value[s]?.peRatio)
            val vol = if (i < 3) measuredVolatility(s)?.times(100.0) else null
            aktien += app.tryfolio.engine.Lernbeispiele.Aktie(
                p.shortName.ifBlank { p.longName }, kgv, p.dividendYield, vol, p.beta.takeIf { it != 0.0 },
                p.profitMargin.takeIf { it != 0.0 },
            )
        }
        app.tryfolio.engine.Lernbeispiele.setTo(app.tryfolio.engine.Lernbeispiele.assembleExamples(aktien))
    }

    // Largest institutional holders, loaded once per security (5.93); a missed answer is not remembered
    suspend fun holdersFor(symbol: String): app.tryfolio.market.Halter.Daten? {
        halterCache[symbol]?.let { return it }
        val d = runCatching { market.holdersOf(symbol) }.getOrNull() ?: runCatching { holdersInFilings(symbol) }.getOrNull() ?: return null
        halterCache[symbol] = d
        return d
    }

    // Metrics from the SEC statements if Yahoo leaves at least three of the six core fields empty. Only US symbols with a price in
    // US dollars; without a contact address at the SEC or without an answer the profile stays as it is.
    private suspend fun secSupplemented(symbol: String, p: MarketApi.Profile?): MarketApi.Profile? {
        if (app.tryfolio.market.SecRueckfall.emptyFieldCount(p) < app.tryfolio.market.SecRueckfall.MIN_LEER) return p
        if (!app.tryfolio.market.SecRueckfall.US_KUERZEL.matches(symbol) || Symbols.typeOf(symbol) != AssetType.STOCK) return p
        val q = quotes.value[symbol] ?: runCatching { market.snapshot(listOf(symbol))[symbol] }.getOrNull() ?: return p
        if (q.nativeCurrency != "USD" || q.nativePrice <= 0.0) return p
        val r = market.secCalculation(symbol, q.nativePrice) ?: return p
        return app.tryfolio.market.SecRueckfall.supplement(p ?: MarketApi.Profile(), r)
    }

    private fun lacksAnalysts(p: MarketApi.Profile) = p.analystCount == 0 && p.targetPrice <= 0

    // Fallback (08.12.2026): analysts (price targets, rating, number) and earnings history from the Yahoo modules financialData and earningsHistory,
    // if the full profile left them empty or did not come at all. Only stocks, at most once per session per security; only empty fields are filled.
    private val schlankVersucht: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private suspend fun yahooModulesSupplemented(symbol: String, p: MarketApi.Profile?): MarketApi.Profile? {
        if (Symbols.typeOf(symbol) != AssetType.STOCK) return p
        // Without a profile it stays that way (no remembered stub profile that would later displace the full fetch)
        if (p == null) return null
        val brauchtAnalysten = lacksAnalysts(p)
        val brauchtGewinn = p.epsHistory.isEmpty()
        if (!brauchtAnalysten && !brauchtGewinn) return p
        if (!schlankVersucht.add(symbol)) return p
        val s = market.leanProfile(symbol) ?: return p
        return p.copy(
            financialCurrency = p.financialCurrency.ifBlank { s.financialCurrency },
            targetPrice = if (brauchtAnalysten && s.targetPrice > 0) s.targetPrice else p.targetPrice,
            targetLow = if (brauchtAnalysten && s.targetPrice > 0) s.targetLow else p.targetLow,
            targetHigh = if (brauchtAnalysten && s.targetPrice > 0) s.targetHigh else p.targetHigh,
            recommendation = if (brauchtAnalysten && s.recommendation.isNotBlank()) s.recommendation else p.recommendation,
            recommendationMean = if (brauchtAnalysten && s.recommendationMean > 0) s.recommendationMean else p.recommendationMean,
            analystCount = if (brauchtAnalysten && s.analystCount > 0) s.analystCount else p.analystCount,
            analystenStand = if (brauchtAnalysten && s.analystCount > 0) s.analystenStand else p.analystenStand,
            epsHistory = if (brauchtGewinn && s.epsHistory.isNotEmpty()) s.epsHistory else p.epsHistory,
            quartal = if (p.quartal?.verlauf.isNullOrEmpty() && s.quartal?.verlauf?.isNotEmpty() == true) {
                p.quartal?.copy(verlauf = s.quartal.verlauf) ?: s.quartal
            } else p.quartal,
        )
    }
    private fun hasProfileGaps(p: MarketApi.Profile) = lacksAnalysts(p) || (p.yearly.isEmpty() && p.revenue <= 0) || p.description.isBlank()

    // Fill in missing details in the profile of symbol from another listing of the same stock: Yahoo
    // often keeps analyst ratings, financials and description only at the home exchange, e.g. at NOVO-B.CO, not at
    // other listings of Novo Nordisk. The price target is converted into the currency of this listing.
    private suspend fun profileFromPeers(symbol: String, eigen: MarketApi.Profile?): MarketApi.Profile? {
        val name = quotes.value[symbol]?.name?.takeIf { it.isNotBlank() } ?: Symbols.name(symbol)
        val andere = (findShareFamily(symbol, name) - symbol).toList()
        if (andere.isEmpty()) return null
        val kurse = market.snapshot(andere + symbol)
        val eigenQ = quotes.value[symbol] ?: kurse[symbol]
        val fx = market.fxKurse.value
        var bestes: Pair<MarketApi.Profile, Double?>? = null
        // [0.81] The profiles of the other listings are fetched at the same time, not one after another
        val geholt = coroutineScope {
            andere.take(5).map { m -> async { m to (profileCache[m] ?: runCatching { market.profile(m) }.getOrNull()) } }.awaitAll()
        }
        for ((m, geladen) in geholt) {
            val mp = geladen ?: continue
            profileCache.putIfAbsent(m, mp)
            profilAm.putIfAbsent(m, System.currentTimeMillis())
            val mq = kurse[m]
            val faktor = if (mq != null && eigenQ != null) {
                val von = app.tryfolio.engine.ExchangeRates.rate(mq.nativeCurrency, fx)
                val nach = app.tryfolio.engine.ExchangeRates.rate(eigenQ.nativeCurrency, fx)
                if (von != null && nach != null) nach / von else null
            } else null
            // the listing with the most estimates (mostly the home exchange), convertible before non-convertible
            val besser = bestes == null || (faktor != null && bestes.second == null) ||
                ((faktor != null) == (bestes.second != null) && mp.analystCount > bestes.first.analystCount)
            if (besser) bestes = mp to faktor
        }
        val (mp, faktor) = bestes ?: return null
        return adoptProfile(eigen, mp, faktor)
    }

    // Headlines on a security: Yahoo by symbol, with a name also Google News (5.94), newest first, without duplicates.
    // Headlines from memory without fetch; same session = frisch, last start = alt.
    suspend fun storedNews(symbol: String, name: String = ""): app.tryfolio.market.StandRegel.Gespeichert<List<MarketApi.NewsItem>>? {
        val key = "$symbol|${settingsFlow.value.sprache.code}|$name"
        newsCache[key]?.let { (t, liste) -> return app.tryfolio.market.StandRegel.Gespeichert(liste, t, System.currentTimeMillis() - t < NEWS_FRIST_MS) }
        newsKurz[key]?.let { (t, liste) -> if (System.currentTimeMillis() - t < 10 * 60_000L) return app.tryfolio.market.StandRegel.Gespeichert(liste, t, true) }
        return withContext(Dispatchers.IO) {
            val e = market.storedData("news|$key") ?: return@withContext null
            runCatching { standJson.decodeFromString<List<MarketApi.NewsItem>>(e.wert) }.getOrNull()?.let { l -> assignedNews(l, newsContext(symbol, name)) }?.takeIf { it.isNotEmpty() }
                ?.let { app.tryfolio.market.StandRegel.Gespeichert(it, e.t, false) }
        }
    }

    // [0.86] Country, currencies and ambiguity of the name of a stock for assigning news (NewsZuordnung); null for other types
    private fun newsContext(symbol: String, name: String): app.tryfolio.engine.NewsZuordnung.Kontext? {
        if (name.isBlank() || Symbols.typeOf(symbol) != AssetType.STOCK) return null
        val isin = isinFor(symbol)
        val familie = app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty() + symbol
        val mehrdeutig = app.tryfolio.engine.NewsZuordnung.isAmbiguousName(name, symbol, isin, Symbols.allOf())
        return app.tryfolio.engine.NewsZuordnung.isInContext(name, symbol, isin, familie.map { quotes.value[it]?.nativeCurrency }, mehrdeutig)
    }

    // News from the name search (Google News) only counts with an unambiguous feature if the name is ambiguous
    private fun assignedNews(liste: List<MarketApi.NewsItem>, k: app.tryfolio.engine.NewsZuordnung.Kontext?): List<MarketApi.NewsItem> =
        if (k == null) liste else liste.filter { app.tryfolio.engine.NewsZuordnung.fitsTo(it.title, it.summary, k, ausSuche = "news.google." in it.link) }

    // Name for the Google search on a security, as on the security page: catalog name, otherwise the one passed in
    fun newsSearchName(symbol: String, ersatz: String = ""): String = app.tryfolio.market.Symbols.find(symbol)?.name ?: ersatz

    suspend fun newsFor(symbol: String, name: String = ""): List<MarketApi.NewsItem> {
        val sprache = settingsFlow.value.sprache.code
        val key = "$symbol|$sprache|$name"
        val gemerkt = newsCache[key]
        if (gemerkt != null && System.currentTimeMillis() - gemerkt.first < NEWS_FRIST_MS) return gemerkt.second
        newsKurz[key]?.let { (t, liste) -> if (System.currentTimeMillis() - t < 10 * 60_000L) return liste }
        fun <T> rethrowCancellation(r: Result<T>): Result<T> = r.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        val (yahoo, google) = coroutineScope {
            // rang:nachrichten:yahoo
            val y = async { rethrowCancellation(runCatching { market.news(symbol, sprache) }).getOrDefault(emptyList()) }
            // rang:nachrichten:googlenews
            // Commodities: the name alone („Gold“) matches companies, people and wine; so the search also names the market
            val suchName = if (Symbols.typeOf(symbol) == AssetType.COMMODITY && name.isNotBlank()) name + (if (sprache == "de") " Preis" else " price") else name
            val g = async { if (name.isBlank()) emptyList() else rethrowCancellation(runCatching { market.googleNewsReason(suchName, sprache) }).getOrDefault(emptyList()) }
            val ya = y.await()
            // [0.81] Without Yahoo news, the SEC's 8-K filings are added for US stocks (silently omitted without a contact address)
            // rang:nachrichten:sec
            val a = if (ya.isEmpty() && Symbols.typeOf(symbol) == AssetType.STOCK && app.tryfolio.market.SecRueckfall.US_KUERZEL.matches(symbol))
                rethrowCancellation(runCatching { market.eightKNews(symbol, sprache == "de") }).getOrDefault(emptyList()) else emptyList()
            ya to (g.await() + a)
        }
        // Yahoo also delivers round-up articles on many securities under one symbol; for stocks only news items that name the security remain
        val begriffe = if ((Symbols.typeOf(symbol) == AssetType.STOCK || Symbols.typeOf(symbol) == AssetType.ETF) && name.isNotBlank()) app.tryfolio.market.Wichtig.portfolioSearchTerms(listOf(name), listOf(symbol))
        // Under the symbol of a cryptocurrency Yahoo also delivers forex news: only items with name or symbol remain
        else if (Symbols.typeOf(symbol) == AssetType.CRYPTO && name.isNotBlank()) app.tryfolio.engine.Runde10a.cryptoSearchTerms(name, symbol)
        else emptyList()
        val yahooBezogen = if (Symbols.typeOf(symbol) == AssetType.COMMODITY && name.isNotBlank()) yahoo.filter { app.tryfolio.engine.WertNachrichten.isCommodityRelated(it.title, it.summary, app.tryfolio.engine.WertNachrichten.commodityTerms(symbol, name)) }
            else yahoo.filter { app.tryfolio.engine.WertNachrichten.isRelatedTo(it.title, it.summary, begriffe) && app.tryfolio.engine.WertNachrichten.isCompanyNews(it.title, it.summary, name, symbol, false) }
        // If the company is named like an everyday word (Whirlpool), a Google hit also only counts with a reference to the company
        val googleBezogen = if (Symbols.typeOf(symbol) == AssetType.COMMODITY && name.isNotBlank()) google.filter { app.tryfolio.engine.WertNachrichten.isCommodityRelated(it.title, it.summary, app.tryfolio.engine.WertNachrichten.commodityTerms(symbol, name)) }
            else if (begriffe.any { app.tryfolio.market.Wichtig.isEverydayName(it) }) google.filter { app.tryfolio.engine.WertNachrichten.isRelatedTo(it.title, it.summary, begriffe) && app.tryfolio.engine.WertNachrichten.isCompanyNews(it.title, it.summary, name, symbol, true) }
            else if (Symbols.typeOf(symbol) == AssetType.STOCK && name.isNotBlank()) google.filter { app.tryfolio.engine.WertNachrichten.isCompanyNews(it.title, it.summary, name, symbol, true) } else google
        // [0.86] Companies of the same name elsewhere (US company in dollars, Swedish one in kronor): check legal form, currency and ambiguity of the name
        val zuordnung = newsContext(symbol, name)
        // [0.86] Sister companies with the same start of the name, place names, price pages and advertising are dropped, marginal news is at the back
        val eigeneNamen = if (Symbols.typeOf(symbol) == AssetType.STOCK) begriffe.filter { !it.startsWith("$") } else emptyList()
        val fremdeNamen = if (eigeneNamen.isEmpty()) emptyList() else app.tryfolio.engine.NewsBezug.nameExtensions(eigeneNamen, Symbols.allOf().filter { it.type == AssetType.STOCK }.map { it.name })
        fun relevantNewsOnly(l: List<MarketApi.NewsItem>) = if (Symbols.typeOf(symbol) == AssetType.COMMODITY) l else l.filter { !app.tryfolio.engine.NewsBezug.shouldExclude(it.title, it.summary, eigeneNamen, fremdeNamen) }
        val n = app.tryfolio.engine.WertNachrichten.joinTogether(
            relevantNewsOnly(assignedNews(yahooBezogen, zuordnung)), relevantNewsOnly(assignedNews(googleBezogen, zuordnung)), { it.title }, { it.published },
            rang = { app.tryfolio.engine.NewsBezug.rankOf(it.title, eigeneNamen) },
        )
        // Without any answer the last state remains
        if (n.isEmpty() && gemerkt != null) return gemerkt.second
        // Complete results stay for half an hour, incomplete ones ten minutes, empty ones not at all (offline)
        if (n.isNotEmpty()) runCatching { market.storeData("news|$key", standJson.encodeToString(n)) }
        if (yahoo.isNotEmpty() && (name.isBlank() || google.isNotEmpty())) newsCache[key] = System.currentTimeMillis() to n
        else if (n.isNotEmpty()) newsKurz[key] = System.currentTimeMillis() to n
        return n
    }

    private val familieSchlange = kotlinx.coroutines.sync.Mutex()
    @Volatile private var familieLetzte = 0L

    // Look for other listings of the same stock if a security has no logo: Yahoo search for the name,
    // plus the prices; only hits with the same name and a matching euro price count as equal (Gleichwerte).
    // One after another with spacing; an unsuccessful search is only repeated after 14 days.
    private fun searchShareFamily(symbol: String, name: String) {
        scope.launch { if (foreground) findShareFamily(symbol, name) }
    }

    // Known or newly searched listings of the same stock (with symbol itself).
    suspend fun findShareFamily(symbol: String, name: String): Set<String> {
        app.tryfolio.market.Gleichwerte.familien.value[symbol]?.let { return it }
        if (Symbols.typeOf(symbol) != AssetType.STOCK || name.isBlank() || name == symbol) return setOf(symbol)
        val heute = System.currentTimeMillis() / 86_400_000L
        app.tryfolio.ui.Logos.wantedInstruments(symbol)?.let { if (heute - it < 14) return setOf(symbol) }
        familieSchlange.withLock {
            app.tryfolio.market.Gleichwerte.familien.value[symbol]?.let { return it }
            // [0.81] Keep the spacing between two searches before the fetch, not after it: whoever asks does not wait for the pause afterwards
            val pause = familieLetzte + 1_000L - System.currentTimeMillis()
            if (pause > 0) delay(pause)
            runCatching {
                val begriff = app.tryfolio.market.Zweitnotiz.searchTerm(name).ifBlank { return@runCatching }
                val treffer = market.search(begriff).filter { it.name.isNotBlank() }.map { it.symbol to it.name }
                val alle = (treffer + (symbol to name)).distinctBy { it.first }.take(20)
                if (alle.size < 2) return@runCatching
                val kurse = market.snapshot(alle.map { it.first })
                val gruppen = app.tryfolio.market.Gleichwerte.groupsOf(alle) { kurse[it]?.price }
                gruppen.forEach { app.tryfolio.market.Gleichwerte.connectStream(it) }
                // [0.86] If the search hits a company with the same base name in another country, the name is ambiguous
                val eigenerStamm = app.tryfolio.market.Gleichwerte.stemOf(name)
                if (treffer.any { (s, n) -> s != symbol && app.tryfolio.market.Gleichwerte.stemOf(n) == eigenerStamm && app.tryfolio.engine.NewsZuordnung.isDifferentCompany(name, symbol, n, s) }) app.tryfolio.engine.NewsZuordnung.cacheAmbiguous(eigenerStamm)
                if (gruppen.none { symbol in it }) app.tryfolio.ui.Logos.rememberSearched(symbol, heute)
            }
            familieLetzte = System.currentTimeMillis()
        }
        return app.tryfolio.market.Gleichwerte.familien.value[symbol] ?: setOf(symbol)
    }

    // Master data from Wikidata/Wikipedia: once per security, then stored. Failed attempts are not
    // repeated for one week.
    suspend fun companyInfoFor(symbol: String, name: String): CompanyInfo? {
        val known = companies.value[symbol]
        val now = System.currentTimeMillis()
        // Master data from before ARTIKEL_SEIT does not know the address of its Wikipedia article: reload once
        val ohneArtikel = known != null && !known.missing && known.articleDe.isBlank() && known.articleEn.isBlank() &&
            (known.descriptionDe.isNotBlank() || known.descriptionEn.isNotBlank()) && known.fetchedAt < ARTIKEL_SEIT
        // Stored without an entry before WIKI_SEIT: back then a rejected fetch (429) also counted as "nothing found"
        val fehlgeschlagen = known != null && known.missing && known.fetchedAt < WIKI_SEIT
        // Article known, description missing (summary did not arrive): again after six hours
        val unvollstaendig = known != null && !known.missing && now - known.fetchedAt > 6 * 3_600_000L &&
            ((known.articleDe.isNotBlank() && known.descriptionDe.isBlank()) || (known.articleEn.isNotBlank() && known.descriptionEn.isBlank()))
        if (known != null && !ohneArtikel && !fehlgeschlagen && !unvollstaendig && (!known.missing || now - known.fetchedAt < 7 * 86_400_000L)) return known
        // After a fetch without an answer rest (5 minutes, then 30 minutes, 2 and 12 hours), also after a restart of the app;
        // likewise as long as Wikimedia has rejected the fetch. The stored description stays visible during that time.
        val sperreSchluessel = "firma:$symbol"
        if (app.tryfolio.market.AbrufAblage.isBlocked(sperreSchluessel) ||
            app.tryfolio.market.AbrufAblage.isBlocked(app.tryfolio.market.MarketApi.WIKI_SPERRE)) return known
        if (Symbols.typeOf(symbol) != AssetType.STOCK) return known
        if (companyLock.putIfAbsent(symbol, true) != null) return known
        try {
            val curated = Symbols.find(symbol)?.isin.orEmpty()
            val info = runCatching { market.companyInfo(symbol, name, curated.ifBlank { known?.isin.orEmpty() }) }.getOrNull()
            if (info == null) { app.tryfolio.market.AbrufAblage.rejectionOf(sperreSchluessel, 0); return known }
            app.tryfolio.market.AbrufAblage.markSuccess(sperreSchluessel)
            // Curated ISIN takes precedence; existing content (description, article) stays if the new fetch does not deliver it
            val neu = if (curated.isNotBlank()) info.copy(isin = curated) else info
            val merged = app.tryfolio.engine.Abrufgedaechtnis.keepCompanyInfo(neu, known)
            store.putCompany(merged)
            return merged
        } finally {
            companyLock.remove(symbol)
        }
    }

    // ISIN of a security: the bundled ISIN of the catalog stock (Wikidata, checked per security) before the curated one, otherwise from the master data.
    fun isinFor(symbol: String): String =
        app.tryfolio.engine.IsinKatalog.forItem(symbol).ifEmpty { Symbols.find(symbol)?.isin?.takeIf { it.isNotBlank() } ?: companies.value[symbol]?.isin.orEmpty() }

    // Description of a security: text, whether it comes from Wikipedia, the address of the article (empty without) and the language
    // of the text ("de" or "en"; the profile description of the price source is English).
    data class Beschreibung(val text: String, val wikipedia: Boolean, val artikel: String = "", val sprache: String = "en", val stand: Long = 0L)

    // All stored Wikipedia descriptions of a security (English and German, without duplicates); empty without master data
    fun descriptionsFor(symbol: String): String = descriptionsOf(companies.value[symbol])

    private fun descriptionsOf(info: CompanyInfo?): String =
        listOfNotNull(info?.descriptionEn, info?.descriptionDe).filter { it.isNotBlank() }.distinct().joinToString(" ")

    // Description in the chosen language. German: German Wikipedia, otherwise English Wikipedia, otherwise the
    // profile description. English: English Wikipedia, otherwise the profile description, otherwise the German Wikipedia.
    fun descriptionFor(symbol: String, profile: MarketApi.Profile?): Beschreibung {
        val info = companies.value[symbol]
        val de = settingsFlow.value.sprache == Lang.DE
        val deWiki = info?.descriptionDe?.takeIf { it.isNotBlank() }?.let { Beschreibung(app.tryfolio.engine.BeschreibungMarktwert.withoutMarketValue(Lautschrift.withoutFilter(it)), true, info?.articleDe.orEmpty(), "de", info?.standDe ?: 0L) }
        val enWiki = info?.descriptionEn?.takeIf { it.isNotBlank() }?.let { Beschreibung(app.tryfolio.engine.BeschreibungMarktwert.withoutMarketValue(Lautschrift.withoutFilter(it)), true, info?.articleEn.orEmpty(), "en", info?.standEn ?: 0L) }
        val profil = profile?.description.orEmpty().takeIf { it.isNotBlank() }?.let { Beschreibung(app.tryfolio.engine.BeschreibungMarktwert.withoutMarketValue(it), false, "", "en") }
        return (if (de) deWiki ?: enWiki ?: profil else enWiki ?: profil ?: deWiki) ?: Beschreibung("", false)
    }

    private val volCache = ConcurrentHashMap<String, Double>()

    suspend fun volatilityFor(symbol: String): Double {
        volCache[symbol]?.let { return it }
        val type = Symbols.typeOf(symbol)
        val fallback = Derivatives.defaultVol(type)
        val candles = market.candles(symbol, Range.Y1)
        // Too few prices (network gone): the substitute value applies only to this call
        val v = Pricing.historicalVol(candles.map { it.close }, Double.NaN, tradingDaysPerYear(type))
        if (!v.isFinite()) return fallback
        volCache[symbol] = v
        return v
    }

    // Volatility in the last year only from real prices, without substitute value; null with too little data.
    suspend fun measuredVolatility(symbol: String): Double? {
        val type = Symbols.typeOf(symbol)
        val candles = market.candles(symbol, Range.Y1)
        return Pricing.historicalVol(candles.map { it.close }, Double.NaN, tradingDaysPerYear(type)).takeIf { it.isFinite() }
    }

    private fun tradingDaysPerYear(type: app.tryfolio.data.AssetType): Double =
        if (type == app.tryfolio.data.AssetType.CRYPTO) 365.0 else 252.0

    suspend fun series(symbol: String, range: Range, vorab: ((Series) -> Unit)? = null): Series = market.series(symbol, range, vorab)

    suspend fun candles(symbol: String, range: Range): List<Candle> = market.candles(symbol, range)

    // The heatmap shows this many stocks for the whole market; smaller ones would only be slivers.
    internal val MARKT_KACHELN = 500

    // A security of the heatmap: weight for the area, daily change in percent (null = no price), sector.
    // kgv: price-earnings ratio from the same batch query, null without information or with a loss
    data class HeatmapWert(val symbol: String, val name: String, val gewicht: Double, val aenderung: Double?, val branche: String, val region: String = "", val kgv: Double? = null)

    // Securities for the heatmap. quelle: "MARKT" (the MARKT_KACHELN largest stocks of the catalog worldwide),
    // "DEPOT" (area by position value), "WATCHLIST" (all the same size) or an index key of the catalog such as
    // "DAX" (area by market cap). Prices from the batch query.
    suspend fun heatmapFor(quelle: String): List<HeatmapWert> {
        val branche = { s: String -> app.tryfolio.market.Catalog.industryOf(s).orEmpty() }
        val region = { s: String -> heatmapRegion(s) }
        return when (quelle) {
            HeatmapQuelle.DEPOT -> {
                val pos = valuation.value.positions.filter { !it.position.isDerivative && it.value > 0 }
                val q = market.snapshot(pos.map { it.position.symbol }, 2 * 60_000L)
                deduplicateHeatmap(pos.groupBy { it.position.symbol }.map { (s, liste) ->
                    val p = liste.first().position
                    HeatmapWert(
                        s, p.name.ifBlank { s }, liste.sumOf { it.value },
                        // A currency pair counts as in the portfolio view from the perspective of the position (value in euros), not as the rate of the pair:
                        // otherwise EUR/USD showed +0.16 % in the portfolio view and -0.18 % in the heatmap. Without a previous-day price no change.
                        if (app.tryfolio.engine.Devisen.isForexPair(s)) liste.first().takeIf { it.prevPrice > 0 }?.dayChangePct
                        else q[s]?.takeIf { it.prevClose > 0 }?.changePct,
                        branche(s), region(s), q[s]?.peRatio?.takeIf { it > 0 },
                    )
                }, q, summieren = true)
            }
            HeatmapQuelle.WATCHLIST -> {
                val syms = account.value.watchlist
                val q = market.snapshot(syms, 2 * 60_000L)
                deduplicateHeatmap(syms.map { s -> HeatmapWert(s, Symbols.find(s)?.name ?: q[s]?.name?.ifBlank { null } ?: s, 1.0, app.tryfolio.engine.Runde10a.heatmapChange(q[s]), branche(s), region(s), q[s]?.peRatio?.takeIf { it > 0 }) }, q, summieren = false)
            }
            else -> {
                val alle = app.tryfolio.market.Catalog.get().aktien
                val mitglieder = if (quelle == HeatmapQuelle.MARKT) alle else alle.filter { quelle in it.x }
                val q = market.snapshot(mitglieder.map { it.s }, 2 * 60_000L)
                val werte = deduplicateHeatmap(mitglieder.mapNotNull { m ->
                    val k = q[m.s]?.takeIf { it.marketCap > 0 } ?: return@mapNotNull null
                    HeatmapWert(m.s, m.n, k.marketCap, app.tryfolio.engine.Runde10a.heatmapChange(k), m.i, app.tryfolio.market.Region.ofCountry(m.c), k.peRatio.takeIf { it > 0 })
                }, q, summieren = false)
                if (quelle == HeatmapQuelle.MARKT) werte.sortedByDescending { it.gewicht }.take(MARKT_KACHELN) else werte
            }
        }
    }

    // The same company only once (5.94), for all sources: two listings such as SK Hynix in Seoul and as SKHY on
    // Nasdaq or Novo Nordisk in Copenhagen and as an ADR, two share classes such as Alphabet A and C. Detected according to
    // GleicheFirma.zusammenfuehren (name stem, ISIN, identifier, short name with nearly the same market cap), so that
    // other companies of the same name remain. The main listing remains; in the portfolio both positions count together.
    private fun deduplicateHeatmap(werte: List<HeatmapWert>, q: Map<String, app.tryfolio.data.Quote>, summieren: Boolean): List<HeatmapWert> {
        if (werte.size < 2) return werte
        val gf = app.tryfolio.engine.GleicheFirma
        val laender = app.tryfolio.market.Catalog.get().aktien.associate { it.s to it.c.ifBlank { null } }
        val notierungen = werte.map { app.tryfolio.engine.GleicheFirma.Notierung(it.symbol, it.name, laender[it.symbol], q[it.symbol]?.marketCap, q[it.symbol]?.price, isin = isinFor(it.symbol)) }
        return gf.mergeEntries(notierungen).map { f ->
            if (f.mitglieder.size == 1) return@map werte[f.haupt]
            if (summieren) werte[f.haupt].copy(gewicht = f.mitglieder.sumOf { werte[it].gewicht }) else werte[f.haupt]
        }
    }

    // World region of a security for the heatmap: stocks by country of domicile in the catalog, ETFs by their investment region, otherwise
    // by the exchange suffix (no suffix US, .DE Germany); crypto is its own group.
    private fun heatmapRegion(s: String): String {
        val k = app.tryfolio.market.Catalog.get()
        k.aktien.firstOrNull { it.s == s }?.c?.takeIf { it.isNotBlank() }?.let { return app.tryfolio.market.Region.ofCountry(it) }
        k.etfs.firstOrNull { it.s == s }?.r?.takeIf { it.isNotBlank() }?.let { return it }
        val typ = app.tryfolio.market.Symbols.typeOf(s)
        return when {
            typ == app.tryfolio.data.AssetType.CRYPTO -> "KRYPTO"
            s.endsWith(".DE") || s.endsWith(".F") -> "DEUTSCHLAND"
            !s.contains('.') && !s.contains('-') && !s.startsWith("^") -> "NORDAMERIKA"
            else -> "GLOBAL"
        }
    }

    // Price history of a security over a freely chosen period: whole days vonTag through bisTag.
    suspend fun periodFor(symbol: String, vonTag: Long, bisTag: Long): Series {
        val (von, bis) = app.tryfolio.engine.Zeitraum.boundsOf(vonTag, bisTag, System.currentTimeMillis())
        return market.periodFor(symbol, von, bis)
    }

    // Daily closing prices 1999 to 2016 (EUR at today's rate), for the crises before 2016 in the crash test.
    suspend fun longHistory(symbol: String): List<Candle> = runCatching { market.earlyDaily(symbol) }.getOrDefault(emptyList())

    // [0.72] Monthly closing prices since the end of 2014 (trading currency), for the savings plan review.
    suspend fun monthlyPrices(symbol: String): List<Candle> = runCatching { market.monthlyPrices(symbol) }.getOrDefault(emptyList())

    // Daily closing prices in trading currency over six years, empty without data.
    suspend fun nativePrices(symbol: String): List<Candle> = runCatching { market.dailyNative(symbol) }.getOrDefault(emptyList())

    // Daily closing prices for up to 20 securities in one request.
    suspend fun closingPrices(symbols: List<String>, range: String, interval: String = "1d"): Map<String, List<Candle>> =
        runCatching { market.closingPrices(symbols, range, interval) }.getOrDefault(emptyMap())

    // Metrics for the portfolio finder, one request per 100 symbols.
    suspend fun metricsFor(symbols: List<String>, zusatz: List<String> = emptyList()): Map<String, Map<String, Double>> {
        val aus = HashMap<String, Map<String, Double>>()
        for (t in symbols.chunked(100)) {
            runCatching { market.metricsFor(t, zusatz) }.getOrNull()?.let { aus.putAll(it) }
            // If the first batch fetch returned nothing and the connection is gone, neither the other groups nor the
            // per-security completion follow (up to 20 profile fetches per group, each one running into the timeout): return at once
            // Likewise with Yahoo switched off: the batch fetch only asks Yahoo, the per-security completion would run for minutes for nothing
            if (app.tryfolio.engine.Runde12.shouldAbortMetrics(aus.isEmpty(), market.isOffline(), !app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.YAHOO), symbols.size, app.tryfolio.engine.KennzahlLuecken.HOECHSTENS)) return aus
        }
        // [0.81] If core metrics are missing, the same chain as on the security page fills them (profile, calculation from SEC filings): at most 20 per list
        val luecken = symbols.distinct().filter { Symbols.typeOf(it) == AssetType.STOCK && app.tryfolio.engine.KennzahlLuecken.gapIn(aus[it]) }
            .take(app.tryfolio.engine.KennzahlLuecken.HOECHSTENS)
        if (luecken.isNotEmpty()) {
            val platz = kotlinx.coroutines.sync.Semaphore(4)
            coroutineScope {
                luecken.map { s -> async { platz.withPermit { s to runCatching { profileFor(s) }.getOrNull() } } }.awaitAll()
            }.forEach { (s, p) ->
                p ?: return@forEach
                aus[s] = app.tryfolio.engine.KennzahlLuecken.supplemented(aus[s], p.trailingPe, p.priceToBook, p.eps, p.dividendYield)
            }
        }
        return aus
    }

    private val kennzahlCache = ConcurrentHashMap<String, Pair<Long, Pair<app.tryfolio.engine.Aktienkennzahlen.Ergebnis?, String?>>>()

    // Return and risk of a security (app.tryfolio.engine.Aktienkennzahlen) with the name of the
    // benchmark index; cached for six hours. The daily prices are converted at today's rate, so the
    // returns match those in the trading currency.
    suspend fun stockMetrics(symbol: String, land: String?): Pair<app.tryfolio.engine.Aktienkennzahlen.Ergebnis?, String?> {
        val now = System.currentTimeMillis()
        kennzahlCache[symbol]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val idx = app.tryfolio.engine.Aktienkennzahlen.index(symbol, land)
        // The security as total return (dividends reinvested), the benchmark index as price index for beta and correlation
        val kurse = dailyTotalReturn(symbol)
        val index = idx?.let { dailyCloses(it.first).takeIf { k -> k.size > 60 } }
        val e = app.tryfolio.engine.Aktienkennzahlen.calculate(kurse, index)
        val aus = e to idx?.second?.takeIf { index != null }
        if (e != null) kennzahlCache[symbol] = now to aus
        return aus
    }

    // 5.91 balance sheet quality, metric comparison, purchasing power

    private val abschlussCache = ConcurrentHashMap<String, Pair<Long, List<app.tryfolio.engine.Qualitaet.Jahr>>>()

    // Annual financial statements of a security for Piotroski and Altman, cached for twelve hours. If Yahoo carries them
    // only for the home listing, they come from a known other listing of the same stock. Empty without data.
    suspend fun annualStatements(symbol: String): List<app.tryfolio.engine.Qualitaet.Jahr> = annualStatementsOrNull(symbol).orEmpty()

    private val guvCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.engine.Sankey.Guv>>()

    // Income statement of the latest fiscal year for the Sankey diagram (5.94), stored for twelve hours.
    suspend fun incomeStatementFlow(symbol: String): app.tryfolio.engine.Sankey.Guv? {
        val now = System.currentTimeMillis()
        guvCache[symbol]?.takeIf { now - it.first < 12 * 3_600_000L }?.let { return it.second }
        val text = runCatching { market.annualStatements(market.dataSymbol(symbol), app.tryfolio.engine.Sankey.GUV_FELDER) }.getOrNull()
            ?: return guvCache[symbol]?.second
        val g = withContext(Dispatchers.Default) { app.tryfolio.engine.Sankey.parseIncomeStatement(text) } ?: return guvCache[symbol]?.second
        guvCache[symbol] = now to g
        return g
    }

    // Like jahresabschluesse, but null if no response came (network, source paused); empty if Yahoo carries none.
    suspend fun annualStatementsOrNull(symbol: String): List<app.tryfolio.engine.Qualitaet.Jahr>? {
        val now = System.currentTimeMillis()
        abschlussCache[symbol]?.takeIf { now - it.first < 12 * 3_600_000L }?.let { return it.second }
        // [0.81] One fetch per security: signals, models, Levermann and metrics all ask at the same time when the page opens; they wait
        // for the same fetch, which keeps running in the app scope (even if the page is left beforehand)
        val neu = scope.async(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { loadAnnualStatements(symbol) } finally { abschlussFlug.remove(symbol) }
        }
        val laufend = abschlussFlug.putIfAbsent(symbol, neu)
        if (laufend == null) neu.start() else neu.cancel()
        return (laufend ?: neu).await()
    }

    // Fetch in the app scope (like abschlussFlug), not started yet
    internal fun <T> inAppScope(block: suspend () -> T): kotlinx.coroutines.Deferred<T> =
        scope.async(Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) { block() }

    private val abschlussFlug = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<app.tryfolio.engine.Qualitaet.Jahr>?>>()

    private suspend fun loadAnnualStatements(symbol: String): List<app.tryfolio.engine.Qualitaet.Jahr>? {
        val now = System.currentTimeMillis()
        val q = app.tryfolio.engine.Qualitaet
        val kandidaten = listOf(symbol) + (app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty() - symbol).take(3)
        var jahre: List<app.tryfolio.engine.Qualitaet.Jahr>? = null
        for (s in kandidaten) {
            // rang:abschluesse:yahoo
            val text = runCatching { market.annualStatements(market.dataSymbol(s), q.FELDER) }.getOrNull() ?: continue
            val j = withContext(Dispatchers.Default) { q.readFrom(text) }
            if (jahre == null || j.size >= 2) jahre = j
            if (j.size >= 2) break
        }
        val aus = jahre ?: return abschlussCache[symbol]?.second
        abschlussCache[symbol] = now to aus
        return aus
    }

    private val aehnlichCache = ConcurrentHashMap<String, List<String>>()

    // Similar securities according to Yahoo for the metric comparison, loaded once per session.
    suspend fun similarStocks(symbol: String): List<String> {
        aehnlichCache[symbol]?.let { return it }
        val l = runCatching { market.similarStocks(market.dataSymbol(symbol)) }.getOrDefault(emptyList())
        if (l.isNotEmpty()) aehnlichCache[symbol] = l
        return l
    }

    // Globe (0.69): outlines from the asset, IMF economic data (stored for one day in imf-weo.json, without network the
    // last state) and the benchmark indices per country. Everything only when the tab is opened.
    @Volatile private var globusKarteStand: app.tryfolio.engine.GlobusKarte? = null

    // Already read map, without reading (null before the first globeMap())
    fun knownGlobeMap(): app.tryfolio.engine.GlobusKarte? = globusKarteStand

    suspend fun globeMap(): app.tryfolio.engine.GlobusKarte? {
        globusKarteStand?.let { return it }
        val k = withContext(Dispatchers.Default) {
            app.tryfolio.engine.GlobusLesen.readFrom(app.tryfolio.plattform.Plattform.asset("globus/laender.json").decodeToString())
        }
        globusKarteStand = k
        return k
    }

    private val imfDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "imf-weo.json")) }
    private val imfLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var imfStand: app.tryfolio.engine.Imf.Datensatz? = null
    @Volatile private var imfFehlerAm = 0L
    @Volatile private var imfFehlschlaege = 0

    // State of the last fetch (null as long as nothing was ever loaded).
    fun storedImf(): app.tryfolio.engine.Imf.Datensatz? = imfStand?.let { applyImfFallback(it) }

    // [Globus Gesamtbild 0.73] IMF data with a fallback chain (World Bank, UN, Factbook) for series the IMF does not carry
    // for a country. Access is the same for all places; whatever from the World Bank fetches is already in memory is included.
    suspend fun imfData(erzwingen: Boolean = false): app.tryfolio.engine.Imf.Datensatz? = rawImfData(erzwingen)?.let { applyImfFallback(it) }

    // Like imfData, first fetches the World Bank series of the fallback chain (each stored for one week, without network the last state).
    suspend fun fullImfData(erzwingen: Boolean = false): app.tryfolio.engine.Imf.Datensatz? {
        val roh = rawImfData(erzwingen) ?: return null
        runCatching { worldBankMany(app.tryfolio.engine.ImfErsatz.WELTBANK_KENNUNGEN) }.onFailure { if (it is CancellationException) throw it }
        ersatzVersion++
        return applyImfFallback(roh)
    }

    @Volatile private var ersatzVersion = 0
    @Volatile private var ersatzMerk: Triple<app.tryfolio.engine.Imf.Datensatz, Int, app.tryfolio.engine.Imf.Datensatz>? = null
    private val ersatzDatei by lazy {
        runCatching { app.tryfolio.engine.ImfErsatz.parseDataFile(app.tryfolio.market.Daten.text(app.tryfolio.engine.ImfErsatz.DATEI)) }.getOrNull()
    }

    private fun applyImfFallback(d: app.tryfolio.engine.Imf.Datensatz): app.tryfolio.engine.Imf.Datensatz {
        ersatzMerk?.let { if (it.first === d && it.second == ersatzVersion) return it.third }
        val laender = globusKarteStand?.laender?.mapTo(HashSet()) { it.a3 } ?: return d
        val er = app.tryfolio.engine.ImfErsatz
        val neu = er.applyTo(d, laender, er.WELTBANK_KENNUNGEN.associateWith { weltbankStand[it] }, ersatzDatei, java.time.LocalDate.now().year)
        ersatzMerk = Triple(d, ersatzVersion, neu)
        return neu
    }

    private suspend fun rawImfData(erzwingen: Boolean = false): app.tryfolio.engine.Imf.Datensatz? = imfLock.withLock {
        val imf = app.tryfolio.engine.Imf
        val jetzt = System.currentTimeMillis()
        val alt = imfStand ?: withContext(Dispatchers.IO) {
            runCatching { imf.parseStoredState(imfDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        }
        imfStand = alt
        val pause = if (erzwingen) 10_000L else imf.retryDelay(imfFehlschlaege)
        val erneuern = imf.isOutdated(alt, jetzt) || (alt != null && imf.isDatasetIncomplete(alt))
        if (!erneuern || (imfFehlschlaege > 0 && jetzt - imfFehlerAm < pause)) return@withLock alt
        val karte = globeMap() ?: return@withLock alt
        val codes = karte.laender.mapTo(HashSet()) { it.a3 }
        val text = runCatching { stimmungNetz.buildRequest(imf.ADRESSE, max = 8_000_000).takeIf { it.ok }?.text }.getOrNull()
        val neu = text?.let { t -> withContext(Dispatchers.Default) { imf.readFrom(t, jetzt, codes) } }
        if (neu == null) { imfFehlerAm = jetzt; imfFehlschlaege++; return@withLock alt }
        // If a series is missing in the response, retry sooner than after one day
        if (imf.isDatasetIncomplete(neu)) { imfFehlerAm = jetzt; imfFehlschlaege++ } else imfFehlschlaege = 0
        imfStand = neu
        withContext(Dispatchers.IO) { runCatching { imfDatei.writeOut(imf.writeOut(neu).toByteArray(Charsets.UTF_8)) } }
        neu
    }

    // [Globus Boersen 0.73] State of the benchmark index per country (alpha-2 code) with origin and price date: Yahoo immediately, the direct
    // exchanges are loaded afterwards in the background (IndexLader); the cache also keeps old states with their date.
    private val indexLader by lazy {
        val datei = app.tryfolio.plattform.SichereDatei(
            java.io.File(java.io.File(store.ordner, "globus-markt").apply { mkdirs() }, "index-stand.txt"),
        )
        app.tryfolio.market.IndexLader(
            scope = scope,
            heute = { java.time.LocalDate.now() },
            jetzt = { System.currentTimeMillis() },
            lesen = { withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() } },
            schreiben = { t -> withContext(Dispatchers.IO) { datei.writeOut(t.toByteArray(Charsets.UTF_8)) } },
            holen = { q ->
                stimmungNetz.buildRequest(
                    q.url, mapOf("Accept" to "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8"),
                    formular = q.formular, max = q.max, json = q.json,
                ).takeIf { it.ok }?.text
            },
        )
    }

    // Valid state per country, completed continuously; the UI only colors what is fresh (IndexStand.frisch)
    val globusStaende: StateFlow<Map<String, app.tryfolio.market.IndexStand.Wert>> get() = indexLader.staende

    // Countries whose exchange did not respond several times (network filter, VPN, outage)
    val globusStumm: StateFlow<Set<String>> get() = indexLader.stumm

    // Daily change of the benchmark index per country in percent, fresh values only; countries without a fresh price are missing.
    suspend fun globeIndices(warteDirekt: Boolean = false): Map<String, Double> {
        val gi = app.tryfolio.market.GlobusIndizes
        indexLader.loadFrom()
        val kurse = runCatching { kotlinx.coroutines.withTimeoutOrNull(25_000L) { market.rawQuotes(gi.SYMBOLE) } ?: emptyMap() }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyMap())
        val jetzt = System.currentTimeMillis()
        val heute = java.time.LocalDate.now()
        val yahoo = gi.NACH_LAND.mapNotNull { (land, idx) ->
            val k = kurse[idx.symbol] ?: return@mapNotNull null
            val tag = if (k.marketTime > 0) java.time.Instant.ofEpochMilli(k.marketTime).atZone(java.time.ZoneOffset.UTC).toLocalDate().takeIf { !it.isAfter(heute) } ?: heute else heute
            app.tryfolio.market.IndexStand.Wert(land, if (idx.etf) "yahoo-etf" else "yahoo", k.sitzungPct, k.regularPrice.takeIf { it > 0 } ?: k.price, tag, jetzt)
        }
        indexLader.enterInto(yahoo)
        indexLader.triggerRefresh()
        // The widget waits (at most 30 s) for the direct exchanges; the layer shows immediately and fills in afterwards
        if (warteDirekt) kotlinx.coroutines.withTimeoutOrNull(30_000L) { indexLader.pendingJob()?.join() }
        return indexLader.percentagesOf()
    }

    // [Globus Boersen 0.73] Self-fetch of an index: the person loaded the page in the app's browser and adopts it.
    // Returns false if the page shows no readable index value.
    suspend fun adoptScrapedIndex(id: String, html: String): Boolean {
        val q = app.tryfolio.market.IndexSelbst.QUELLEN.firstOrNull { it.id == id } ?: return false
        val w = withContext(Dispatchers.Default) {
            app.tryfolio.market.IndexSelbst.readFrom(q, html, System.currentTimeMillis(), java.time.LocalDate.now())
        } ?: return false
        indexLader.enterInto(listOf(w))
        return true
    }

    // Globe country sheet (0.69): a separate block per section.
    // Shared: one World Bank metric for all countries, stored for one week in weltbank/<kennung>.json, without network
    // the last state. quelle 2 = development indicators, 3 = governance indicators.
    // One lock per identifier: different series load at the same time, the same series only once.
    private val weltbankSperren = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val weltbankParallel = kotlinx.coroutines.sync.Semaphore(6)
    private val weltbankStand = ConcurrentHashMap<String, app.tryfolio.engine.Weltbank.Reihe>()
    private val weltbankFehlerAm = ConcurrentHashMap<String, Long>()

    // Several series at once, at most six fetches at the same time.
    suspend fun worldBankMany(kennungen: Collection<String>, quelle: Int = 2): Map<String, app.tryfolio.engine.Weltbank.Reihe?> =
        kotlinx.coroutines.coroutineScope {
            kennungen.distinct().map { k ->
                async { k to runCatching { worldBankSeries(k, quelle) }.onFailure { if (it is CancellationException) throw it }.getOrNull() }
            }.map { it.await() }.toMap()
        }

    // [0.90] The series stays stored as the World Bank delivers it; the display gets it cleaned up (India: NSE and BSE counted twice)
    suspend fun worldBankSeries(kennung: String, quelle: Int = 2): app.tryfolio.engine.Weltbank.Reihe? =
        rawWorldBankSeries(kennung, quelle)?.let { app.tryfolio.engine.Weltbank.cleaned(it) }

    private suspend fun rawWorldBankSeries(kennung: String, quelle: Int = 2): app.tryfolio.engine.Weltbank.Reihe? = weltbankSperren.getOrPut(kennung) { kotlinx.coroutines.sync.Mutex() }.withLock {
        val wb = app.tryfolio.engine.Weltbank
        val jetzt = System.currentTimeMillis()
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "weltbank").apply { mkdirs() }, kennung.replace(Regex("[^A-Za-z0-9._]"), "_") + ".json"))
        val alt = weltbankStand[kennung] ?: withContext(Dispatchers.IO) { runCatching { wb.parseStoredState(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        if (alt != null) weltbankStand[kennung] = alt
        if (!wb.isOutdated(alt, jetzt) || jetzt - (weltbankFehlerAm[kennung] ?: 0L) < 3_600_000L) return@withLock alt
        // A cancellation (sheet or section left, section scrolled out of view) is not an error: it is passed further up
        // and does not block the series for an hour (wb.frisch)
        val neu = wb.freshOne(
            kennung, jetzt, weltbankFehlerAm,
            // [0.90] With priority, past the host gate: otherwise hanging series (response only after 20 s or never) occupied all three slots
            // and the remaining series of the country sheet waited behind them; the six slots of weltbankParallel still limit
            holen = { weltbankParallel.withPermit { kotlinx.coroutines.withContext(app.tryfolio.market.AbrufVorrangMarke) { stimmungNetz.buildRequest(wb.addressFrom(kennung, quelle), max = 4_000_000).takeIf { it.ok }?.text } } },
            lesen = { t -> withContext(Dispatchers.Default) { wb.readFrom(kennung, t, jetzt) } },
        ) ?: return@withLock alt
        weltbankStand[kennung] = neu
        // A fetched state is stored even if the page has been left in the meantime
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { runCatching { datei.writeOut(wb.writeOut(neu).toByteArray(Charsets.UTF_8)) } }
        neu
    }

    // [Globus Wirtschaft]
    private val marktFehlerAm = ConcurrentHashMap<String, Long>()

    // Short-term interest rate of the trading currency over time for the leverage simulator (daily values of the last eleven years, stored
    // for one day): overnight rate in dollars (FRED) and euros (FRED, ECB), otherwise or without a response the BIS
    // policy rate. Day since 1970 and percent per year per change; empty without a response and without an earlier state.
    // abJahr: earlier start of the series (crises ten years ago); stored under its own key.
    suspend fun financingRate(waehrung: String, abJahr: Int? = null): app.tryfolio.engine.HebelSimulator.Zinsdaten {
        val h = app.tryfolio.engine.HebelSimulator
        val ab = abJahr ?: (java.time.LocalDate.now(java.time.ZoneOffset.UTC).year - 11)
        suspend fun fetchOrGet(q: app.tryfolio.engine.HebelSimulator.Zinsquelle): List<Pair<Long, Double>> =
            runCatching { globeMarketText(if (abJahr == null) q.schluessel else q.schluessel + "-" + abJahr, q.adresse(ab), 24 * 3_600_000L, 2_000_000, q::trimDown) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()?.let(h::parseRates).orEmpty()
        val folge = h.overnightRateSources(waehrung)
        val tagesgeld = folge.map { it to fetchOrGet(it) }.filter { it.second.isNotEmpty() }
        // Only with the latest series in the sequence: a discontinued series alone would run up to today with its last value
        if (tagesgeld.isNotEmpty() && tagesgeld.last().first === folge.last()) return app.tryfolio.engine.HebelSimulator.Zinsdaten(h.chainSeries(tagesgeld.map { it.second }), tagesgeld.map { it.first })
        val leit = h.policyRateSource(waehrung) ?: return app.tryfolio.engine.HebelSimulator.Zinsdaten(emptyList(), emptyList())
        val reihe = fetchOrGet(leit)
        return app.tryfolio.engine.HebelSimulator.Zinsdaten(reihe, if (reihe.isEmpty()) emptyList() else listOf(leit))
    }

    // Total return of a security in trading currency since the start of its listing (leverage simulator, crises); empty without prices.
    suspend fun leveragePrices(symbol: String, mitDividenden: Boolean = true): List<Candle> =
        runCatching { market.leveragePrices(symbol, mitDividenden) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())

    // Conversion of the value history from the trading currency into the display currency (leverage simulator): reihe = value of one unit of the
    // trading currency in the display currency per day, empty if same currency. fehlt: an exchange rate could not be fetched, then
    // the calculation in the trading currency applies. quellen: the attribution of the ECB rates if it supplied the series.
    class HebelUmrechnung(val reihe: List<Pair<Long, Double>>, val quellen: List<app.tryfolio.engine.HebelSimulator.Zinsquelle>, val fehlt: Boolean)

    suspend fun leverageFxConversion(handel: String, anzeige: String, abJahr: Int = 1999): HebelUmrechnung {
        val h = app.tryfolio.engine.HebelSimulator
        val a = app.tryfolio.engine.ExchangeRates.majorCurrency(handel)
        val b = app.tryfolio.engine.ExchangeRates.majorCurrency(anzeige)
        if (a == b) return HebelUmrechnung(emptyList(), emptyList(), false)
        val quellen = ArrayList<app.tryfolio.engine.HebelSimulator.Zinsquelle>()
        // Units per euro, day since 1970; the euro itself is the series null. First the ECB (since 1999), otherwise the history of the pair at Yahoo.
        suspend fun seriesOf(w: String): List<Pair<Long, Double>>? {
            if (w == "EUR") return emptyList()
            val q = h.ecbRateSource(w)
            val ezb = runCatching { globeMarketText(q.schluessel + "-" + abJahr, q.adresse(abJahr), 24 * 3_600_000L, 2_000_000, q::trimDown) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()?.let(h::parseRates).orEmpty()
            if (ezb.size >= 2) { quellen += q; return ezb }
            val yahoo = runCatching { market.historyOfExchangeRate(w) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            return yahoo.map { app.tryfolio.engine.KaufTagKurs.tradingDay(it.t) to it.close }.takeIf { it.size >= 2 }
        }
        val rh = seriesOf(a)
        val ra = seriesOf(b)
        if (rh == null || ra == null) return HebelUmrechnung(emptyList(), emptyList(), true)
        val tage = h.conversionSeries(rh.takeIf { it.isNotEmpty() }, ra.takeIf { it.isNotEmpty() })
        return if (tage.isEmpty()) HebelUmrechnung(emptyList(), emptyList(), true) else HebelUmrechnung(tage, quellen.distinctBy { it.schluessel }, false)
    }

    // Text of a free source, stored truncated and reused for gueltigMs; without network the last state.
    internal suspend fun globeMarketText(
        schluessel: String, url: String, gueltigMs: Long, max: Int = 1_000_000, kuerzen: (String) -> String?,
    ): String? {
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus-markt").apply { mkdirs() }, "$schluessel.txt"))
        // FRED forbids storing and caching: no state on the device, a previously stored one is removed
        if (app.tryfolio.engine.FredRegeln.isFred(url)) {
            withContext(Dispatchers.IO) { runCatching { java.io.File(java.io.File(store.ordner, "globus-markt"), "$schluessel.txt").delete() } }
            val text = runCatching {
                app.tryfolio.market.FredAbruf.geteilt(url) { stimmungNetz.buildRequest(url, mapOf("Accept" to "*/*"), max = max).takeIf { it.ok }?.text }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            return text?.let { t -> withContext(Dispatchers.Default) { kuerzen(t) } }
        }
        val jetzt = System.currentTimeMillis()
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val stand = gespeichert?.substringBefore('\n')?.toLongOrNull()
        val inhalt = if (stand != null) gespeichert.substringAfter('\n', "") else null
        if (stand != null && jetzt >= stand && jetzt - stand < gueltigMs) return inhalt
        if (jetzt - (marktFehlerAm[schluessel] ?: 0L) < 3_600_000L) return inhalt
        val text = runCatching { stimmungNetz.buildRequest(url, mapOf("Accept" to "*/*"), max = max).takeIf { it.ok }?.text }
            .onFailure { if (it is CancellationException) throw it }.getOrNull()
        val klein = text?.let { t -> withContext(Dispatchers.Default) { kuerzen(t) } }
        if (klein == null) { marktFehlerAm[schluessel] = jetzt; return inhalt }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut("$jetzt\n$klein".toByteArray(Charsets.UTF_8)) } }
        return klein
    }

    // Economic structure of a country (ISO alpha-3) from the World Bank series; missing values are missing.
    suspend fun globeStructure(a3: String): app.tryfolio.engine.LaenderMarkt.Struktur {
        val werte = LinkedHashMap<app.tryfolio.engine.LaenderMarkt.Kennzahl, app.tryfolio.engine.Weltbank.Wert>()
        val ueblich = HashMap<app.tryfolio.engine.LaenderMarkt.Kennzahl, Int?>()
        val liste = app.tryfolio.engine.LaenderMarkt.STRUKTUR + app.tryfolio.engine.LaenderMarkt.ZINS_WELTBANK
        val reihen = worldBankMany(liste.map { it.weltbank!! })
        for (k in liste) {
            val r = reihen[k.weltbank!!] ?: continue
            r.werte[a3]?.let { werte[k] = it }
            ueblich[k] = app.tryfolio.engine.LaenderMarkt.usualYear(r)
        }
        return app.tryfolio.engine.LaenderMarkt.Struktur(werte, ueblich)
    }

    // Fed rate projections: a meeting newer than the known one, from the Federal Reserve's page. The
    // meeting calendar is stored for one day, a read page for one year; null without a new meeting or without a response.
    suspend fun newFedDots(bekannt: java.time.LocalDate): app.tryfolio.engine.FedPunkte.Sitzung? {
        val fp = app.tryfolio.engine.FedPunkte
        val name = globeMarketText("fed-kalender", fp.KALENDER, 24 * 3_600_000L) { fp.latestProjectionPage(it)?.second } ?: return null
        val tag = fp.dayFromIso(name)?.takeIf { it > bekannt } ?: return null
        val text = globeMarketText("fed-punkte-$tag", fp.BASIS + name, 365L * 24 * 3_600_000L) { seite ->
            fp.parseProjectionPage(seite, tag)?.let { fp.writeOut(tag.toString(), listOf(it)) }
        } ?: return null
        return fp.readFrom(text)?.sitzungen?.firstOrNull()
    }

    // Daily values of the policy rate of a BIS area since the end of the bundled series (stored for one day); null without a response.
    suspend fun globePolicyRateDays(gebiet: String, reihe: app.tryfolio.engine.Leitzins.Reihe): List<Pair<java.time.LocalDate, Double>>? {
        val lz = app.tryfolio.engine.Leitzins
        return globeMarketText("bis-tage-$gebiet-${reihe.bis}", lz.addressFrom(gebiet, reihe), 24 * 3_600_000L, 400_000) { lz.shortenRateDays(it, gebiet) }
            ?.let { lz.parseRateDays(it, gebiet) }?.takeIf { it.isNotEmpty() }
    }

    // Market of a country: policy rate (BIS, stored for one day), ten-year yield, currency and country ETF.
    suspend fun globeMarket(a2: String): app.tryfolio.engine.LaenderMarkt.Markt = kotlinx.coroutines.coroutineScope {
        val tag = 24 * 3_600_000L
        suspend fun <T> safely(block: suspend () -> T?): T? = runCatching { block() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        val zins = async {
            safely {
                globeMarketText("bis-leitzins", app.tryfolio.engine.LaenderMarkt.BIS_ADRESSE, tag, 200_000) { t -> t.takeIf { app.tryfolio.engine.LaenderMarkt.parseRates(it).isNotEmpty() } }
                    ?.let { app.tryfolio.engine.LaenderMarkt.interestRateFor(a2, app.tryfolio.engine.LaenderMarkt.parseRates(it)) }
            }
        }
        val rendite = async {
            safely<Pair<app.tryfolio.engine.LaenderMarkt.Kennzahl, app.tryfolio.engine.LaenderMarkt.Rendite>> {
                when {
                    a2 == "US" -> market.rawQuotes(listOf("^TNX"))["^TNX"]?.price?.takeIf { it > 0 && it < 30 }
                        ?.let { app.tryfolio.engine.LaenderMarkt.Kennzahl.RENDITE_USA to app.tryfolio.engine.LaenderMarkt.Rendite(null, it) }
                    a2 in app.tryfolio.engine.LaenderMarkt.EURO -> globeMarketText("ezb-rendite", app.tryfolio.engine.LaenderMarkt.EZB_ADRESSE, tag, 400_000, app.tryfolio.engine.LaenderMarkt::shortenEcbCsv)
                        ?.let { app.tryfolio.engine.LaenderMarkt.parseEcbIndex(it)[a2] }?.let { app.tryfolio.engine.LaenderMarkt.Kennzahl.RENDITE_EZB to it }
                    a2 in app.tryfolio.engine.LaenderMarkt.FRED_LAENDER -> globeMarketText("fred-$a2", app.tryfolio.engine.LaenderMarkt.fredUrl(a2, java.time.LocalDate.now().minusMonths(18)), tag, 200_000, app.tryfolio.engine.LaenderMarkt::shortenFredCsv)
                        ?.let { app.tryfolio.engine.LaenderMarkt.parseFredSeries(it) }
                        ?.takeIf { it.monat != null && it.monat >= java.time.YearMonth.now().minusMonths(app.tryfolio.engine.LaenderMarkt.FRED_MAX_MONATE) }
                        ?.let { app.tryfolio.engine.LaenderMarkt.Kennzahl.RENDITE_FRED to it }
                    else -> null
                }
            }
        }
        // Currency against the user's home currency (as in "Wert der Waehrung"), calculated from the euro rates of both
        val lm = app.tryfolio.engine.LaenderMarkt
        val landCode = lm.currencyCodeFor(a2)
        val gegen = lm.comparisonCode(landCode, lm.currencyCodeFor(app.tryfolio.engine.Regionen.aktuell))
        val waehrungen = if (gegen == null) emptyList() else listOfNotNull(landCode, gegen).filter { it != "EUR" }
        val etfs = app.tryfolio.engine.LaenderMarkt.ETF[a2].orEmpty()
        val symbole = waehrungen.map { lm.indexPriceSymbol(it) } + etfs.map { it.symbol }
        val reihen = async { if (symbole.isEmpty()) emptyMap() else safely { closingPrices(symbole, "1y") }.orEmpty() }
        val tagesKurse = async { if (etfs.isEmpty()) emptyMap() else safely { market.rawQuotes(etfs.map { it.symbol }) }.orEmpty() }
        val r = reihen.await()
        val q = tagesKurse.await()
        // If one of the required series is missing, there is no rate
        val kurse = if (gegen == null || waehrungen.any { r[lm.indexPriceSymbol(it)] == null || !lm.isPlausible(r[lm.indexPriceSymbol(it)]) }) emptyList()
        else lm.crossRate(landCode?.takeIf { it != "EUR" }?.let { r[lm.indexPriceSymbol(it)] }, gegen.takeIf { it != "EUR" }?.let { r[lm.indexPriceSymbol(it)] })
        app.tryfolio.engine.LaenderMarkt.Markt(
            zins = zins.await(),
            rendite = rendite.await(),
            kurs = kurse.lastOrNull()?.second,
            kursJahr = lm.crossRateChange(kurse),
            gegen = gegen ?: landCode ?: "EUR",
            etfs = etfs.mapNotNull { e ->
                val tg = q[e.symbol]?.sitzungPct
                val jr = r[e.symbol]?.let { app.tryfolio.engine.LaenderMarkt.priceChange(it) }
                if (tg == null && jr == null) null else app.tryfolio.engine.LaenderMarkt.EtfStand(e, tg, jr)
            },
        )
    }

    // [Globe trend and layers]

    // Leading indicator (OECD CLI) per country: DBnomics, additionally FRED if the state is old; stored for one day in globus-cli.json.
    private val cliDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "globus-cli.json")) }
    private val cliLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var cliStand: app.tryfolio.engine.Fruehindikator.Datensatz? = null
    @Volatile private var cliFehlerAm = 0L
    @Volatile private var cliFredFehlerAm = 0L

    fun storedLeadingIndicator(): app.tryfolio.engine.Fruehindikator.Datensatz? = cliStand

    suspend fun leadingIndicatorData(): app.tryfolio.engine.Fruehindikator.Datensatz? = cliLock.withLock {
        val fi = app.tryfolio.engine.Fruehindikator
        val jetzt = System.currentTimeMillis()
        val alt = cliStand ?: withContext(Dispatchers.IO) {
            runCatching { fi.parseStoredState(cliDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        }
        cliStand = alt
        val monat = java.time.YearMonth.now(java.time.ZoneOffset.UTC)
        // [Speicher] The big fetch of the OECD numbers (DBnomics, JSON with all countries) is valid for one day and is stored, even if FRED still has
        // newer months. Only the FRED values (terms: do not store) are added fresh on every call and never stay lying around.
        // Previously nothing at all stayed stored then, and every opening of the globe fetched and read both sources again.
        var basis = alt
        if (fi.isOutdated(alt, jetzt) && jetzt - cliFehlerAm >= 3_600_000L) {
            val karte = globeMap() ?: return@withLock alt
            val codes = karte.laender.mapTo(HashSet()) { it.a3 }
            val db = runCatching { stimmungNetz.buildRequest(fi.DBNOMICS_ADRESSE, max = 4_000_000).takeIf { it.ok }?.text }.getOrNull()
                ?.let { t -> withContext(Dispatchers.Default) { fi.parseDbnomics(t, codes) } }
            if (db != null) {
                val neu = app.tryfolio.engine.Fruehindikator.Datensatz(jetzt, db)
                basis = neu
                cliStand = neu
                withContext(Dispatchers.IO) { runCatching { cliDatei.writeOut(fi.writeOut(neu).toByteArray(Charsets.UTF_8)) } }
            }
        }
        var laender = basis?.laender
        var ausFred = false
        if ((laender == null || !fi.freshOne(laender, monat)) && jetzt - cliFredFehlerAm >= 3_600_000L && (laender != null || jetzt - cliFehlerAm >= 3_600_000L)) {
            val fred = runCatching { app.tryfolio.market.FredAbruf.geteilt(fi.fredUrl()) { stimmungNetz.buildRequest(fi.fredUrl(), mapOf("Accept" to "text/csv"), max = 3_000_000).takeIf { it.ok }?.text } }.getOrNull()
                ?.let { t -> withContext(Dispatchers.Default) { fi.parseFredByCountry(t) } }
            if (fred == null) cliFredFehlerAm = jetzt
            else {
                ausFred = true
                laender = if (laender == null) fred else fi.joinTogether(laender, fred)
            }
        }
        if (laender == null) { cliFehlerAm = jetzt; return@withLock alt }
        // With values from FRED the state stays neither in memory nor on the device
        if (ausFred) return@withLock app.tryfolio.engine.Fruehindikator.Datensatz(jetzt, laender)
        basis
    }

    // Economic sentiment (ESI) of the EU countries, Eurostat; stored for one day in globus-esi.json. Key: alpha-2.
    private val esiDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "globus-esi.json")) }
    private val esiLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var esiStand: app.tryfolio.engine.Fruehindikator.Datensatz? = null
    @Volatile private var esiFehlerAm = 0L

    suspend fun esiData(): app.tryfolio.engine.Fruehindikator.Datensatz? = esiLock.withLock {
        val fi = app.tryfolio.engine.Fruehindikator
        val jetzt = System.currentTimeMillis()
        val alt = esiStand ?: withContext(Dispatchers.IO) {
            runCatching { fi.parseStoredState(esiDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        }
        esiStand = alt
        if (!fi.isOutdated(alt, jetzt) || jetzt - esiFehlerAm < 3_600_000L) return@withLock alt
        val von = java.time.YearMonth.now(java.time.ZoneOffset.UTC).minusMonths(5)
        val laender = runCatching { stimmungNetz.buildRequest(fi.esiUrl(von), max = 1_000_000).takeIf { it.ok }?.text }.getOrNull()
            ?.let { t -> withContext(Dispatchers.Default) { fi.parseEsi(t) } }
        if (laender == null) { esiFehlerAm = jetzt; return@withLock alt }
        val neu = app.tryfolio.engine.Fruehindikator.Datensatz(jetzt, laender)
        esiStand = neu
        withContext(Dispatchers.IO) { runCatching { esiDatei.writeOut(fi.writeOut(neu).toByteArray(Charsets.UTF_8)) } }
        neu
    }

    // US recession signs from FRED (yield curve, Sahm rule, probability). FRED forbids storing and
    // caching: fetched anew on every call, nothing in memory and nothing on the device (an earlier file is
    // removed). After a failure the fetch rests for one hour.
    @Volatile private var rezFehlerAm = 0L

    fun storedRecession(): app.tryfolio.engine.WeltRezession.Daten? = null

    suspend fun recessionData(): app.tryfolio.engine.WeltRezession.Daten? = app.tryfolio.market.FredAbruf.geteilt("rezession") {
        val wr = app.tryfolio.engine.WeltRezession
        val jetzt = System.currentTimeMillis()
        withContext(Dispatchers.IO) { runCatching { java.io.File(store.ordner, "globus-rezession.json").delete() } }
        if (jetzt - rezFehlerAm < 3_600_000L) return@geteilt null
        val von = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusYears(1)
        suspend fun seriesOf(id: String) = runCatching { stimmungNetz.buildRequest(wr.addressFrom(id, von), mapOf("Accept" to "text/csv")).takeIf { it.ok }?.text?.let(wr::lastValueOf) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        val neu = wr.joinTogether(app.tryfolio.engine.WeltRezession.Daten(jetzt, seriesOf(wr.ZINSKURVE), seriesOf(wr.SAHM), seriesOf(wr.WAHRSCHEINLICHKEIT)), null)
        if (neu.leer) { rezFehlerAm = jetzt; return@geteilt null }
        neu
    }

    // [Globus Risiken]

    // Fetches for the risks section: one file per source risiken/<name>.json ("<Abrufzeit in ms>\n<Inhalt>"), the content is the
    // already read state. Without network or on errors the last state; after a failure again only after fehlerPauseMs.
    private val risikoLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val risikoFehlerAm = ConcurrentHashMap<String, Long>()
    private val risikoBuendelStand = ConcurrentHashMap<String, Any>()

    private suspend fun <T : Any> fetchRiskDataset(
        name: String, gueltigMs: Long, adresse: String, max: Int, ser: kotlinx.serialization.KSerializer<T>,
        fehlerPauseMs: Long = 3_600_000L, kopf: Map<String, String> = emptyMap(), lesen: (String, Long) -> T?,
    ): T? = risikoLocks.getOrPut(name) { kotlinx.coroutines.sync.Mutex() }.withLock {
        val ls = app.tryfolio.engine.Laenderrisiken
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "risiken").apply { mkdirs() }, "$name.json"))
        val jetzt = System.currentTimeMillis()
        val alt = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val zeit = alt?.substringBefore('\n')?.toLongOrNull()
        val altStand = if (alt != null && zeit != null) ls.readFrom(ser, alt.substringAfter('\n')) else null
        if (altStand != null && zeit != null && jetzt >= zeit && jetzt - zeit < gueltigMs) return@withLock altStand
        if (jetzt - (risikoFehlerAm[name] ?: 0L) < fehlerPauseMs) return@withLock altStand
        val text = runCatching { stimmungNetz.buildRequest(adresse, kopf, max = max).takeIf { it.ok }?.text }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        val neu = text?.let { t -> withContext(Dispatchers.Default) { lesen(t, jetzt) } }
        // Response there but not readable: format change at the source (DRIFT) and the content does not count as freshly fetched
        if (text != null) app.tryfolio.market.Quellen.contentParsed("risiko-$name", neu != null)
        if (text != null && neu == null) app.tryfolio.engine.Quellenbuendel.sourceForHost(adresse.substringAfter("://").substringBefore('/'))?.let { app.tryfolio.market.Quellen.recordSchemaDrift(it) }
        if (neu == null) { risikoFehlerAm[name] = jetzt; return@withLock altStand }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(("$jetzt\n" + ls.writeOut(ser, neu)).toByteArray(Charsets.UTF_8)) } }
        neu
    }

    suspend fun usTravelAdvice() = fetchRiskDataset(
        "us-reisehinweise", app.tryfolio.engine.Reisehinweise.US_GUELTIG_MS, app.tryfolio.engine.Reisehinweise.US_ADRESSE, 2_000_000,
        app.tryfolio.engine.Reisehinweise.UsStand.serializer(), lesen = app.tryfolio.engine.Reisehinweise::parseUsAdvisory,
    )

    // Auswaertiges Amt (German Foreign Office): one attempt per day. If the interface answers with the bot check, it stays with the link (null).
    suspend fun aaTravelAdvice() = fetchRiskDataset(
        "aa-reisewarnungen", app.tryfolio.engine.Reisehinweise.US_GUELTIG_MS, app.tryfolio.engine.Reisehinweise.AA_ADRESSE, 2_000_000,
        app.tryfolio.engine.Reisehinweise.AaStand.serializer(), fehlerPauseMs = 24 * 3_600_000L, lesen = app.tryfolio.engine.Reisehinweise::parseAaAdvisory,
    )

    suspend fun openSanctionsData() = fetchRiskDataset(
        "opensanctions", app.tryfolio.engine.Sanktionen.OS_GUELTIG_MS, app.tryfolio.engine.Sanktionen.OS_ADRESSE, 1_000_000,
        app.tryfolio.engine.Sanktionen.OsStand.serializer(), lesen = app.tryfolio.engine.Sanktionen::parseSanctions,
    )

    suspend fun creditRatingsData() = fetchRiskDataset(
        "kreditratings", app.tryfolio.engine.Kreditratings.GUELTIG_MS, app.tryfolio.engine.Kreditratings.ADRESSE, 3_000_000,
        app.tryfolio.engine.Kreditratings.Stand.serializer(),
    ) { t, jetzt -> app.tryfolio.engine.Kreditratings.wikitext(t)?.let { app.tryfolio.engine.Kreditratings.readFrom(it, jetzt) } }

    suspend fun disasterData() = fetchRiskDataset(
        "gdacs", app.tryfolio.engine.Katastrophen.GUELTIG_MS, app.tryfolio.engine.Katastrophen.ADRESSE, 2_000_000,
        app.tryfolio.engine.Katastrophen.Stand.serializer(), lesen = app.tryfolio.engine.Katastrophen::readFrom,
    )

    suspend fun electionData() = fetchRiskDataset(
        "wahlen", app.tryfolio.engine.Wahlen.GUELTIG_MS, app.tryfolio.engine.Wahlen.ADRESSE, 3_000_000,
        app.tryfolio.engine.Wahlen.Stand.serializer(),
    ) { t, jetzt -> app.tryfolio.engine.Kreditratings.wikitext(t)?.let { app.tryfolio.engine.Wahlen.readFrom(it, jetzt) } }

    // Bundled files (assets/globus), read once.
    suspend fun sanctionsList(): app.tryfolio.engine.Sanktionen.Liste? = riskBundleFile("sanktionen.json") { app.tryfolio.engine.Sanktionen.parseSanctionList(it) }
    suspend fun conflictState(): app.tryfolio.engine.Konflikte.Stand? = riskBundleFile("konflikte.json") { app.tryfolio.engine.Konflikte.readFrom(it) }

    // [Globus Gesamtbild 0.73] Numbers of the overall picture that do not come from the IMF, per country (alpha-3): life expectancy and
    // governance (World Bank, each stored for one week), conflicts and sanctions (bundled), US
    // travel advisories (stored for one day). First the bundled part is there, then the rest is added; without network the last
    // stored state of the sources applies. `zwischen` reports every intermediate state.
    @Volatile private var gesamtZusatzStand: Map<String, app.tryfolio.engine.GlobusGesamt.Zusatz>? = null
    @Volatile private var gesamtZusatzUm = 0L

    fun storedGlobeExtras(): Map<String, app.tryfolio.engine.GlobusGesamt.Zusatz>? = gesamtZusatzStand

    suspend fun globeExtras(zwischen: (Map<String, app.tryfolio.engine.GlobusGesamt.Zusatz>) -> Unit = {}): Map<String, app.tryfolio.engine.GlobusGesamt.Zusatz> {
        val ge = app.tryfolio.engine.GlobusGesamt
        val jetzt = System.currentTimeMillis()
        gesamtZusatzStand?.let { if (jetzt - gesamtZusatzUm < 12 * 3_600_000L && jetzt >= gesamtZusatzUm) { zwischen(it); return it } }
        val karte = globeMap() ?: return gesamtZusatzStand.orEmpty()
        val konflikte = conflictState()
        val sanktionen = sanctionsList()
        val laender = karte.laender.map { it.a3 }.distinct().mapNotNull { karte.landByA3(it) }
        fun buildFrom(
            wgi: Map<String, app.tryfolio.engine.Weltbank.Reihe?>, leben: app.tryfolio.engine.Weltbank.Reihe?,
            us: app.tryfolio.engine.Reisehinweise.UsStand?,
        ): Map<String, app.tryfolio.engine.GlobusGesamt.Zusatz> = laender.associate { l ->
            val perz = LinkedHashMap<String, Double>()
            for (k in app.tryfolio.engine.Laenderrisiken.WGI) {
                wgi[app.tryfolio.engine.Laenderrisiken.wgiId(k)]?.let { r ->
                    app.tryfolio.engine.Laenderrisiken.percentileOf(r, l.a3)?.let { perz[k] = it.perzentil.toDouble() }
                }
            }
            l.a3 to ge.extrasOf(
                leben?.werte?.get(l.a3)?.wert, perz,
                konflikte?.let { app.tryfolio.engine.Konflikte.conflictsInCountry(it, l).maxOfOrNull { k -> k.stufe } ?: 0 },
                sanktionen?.let { s -> l.a2.takeIf { it.isNotEmpty() }?.let { s.eu[it]?.size } ?: 0 },
                sanktionen?.let { s -> l.a2.takeIf { it.isNotEmpty() }?.let { s.us[it]?.size } ?: 0 },
                us?.let { app.tryfolio.engine.Reisehinweise.usAdvisoryLevel(it, l) },
                konflikte?.let { k ->
                    val im = app.tryfolio.engine.Konflikte.conflictsInCountry(k, l).toSet()
                    app.tryfolio.engine.Konflikte.forItem(k, l).count { it !in im }
                } ?: 0,
            )
        }
        // First the bundled part, if nothing is there yet
        if (gesamtZusatzStand == null) {
            val vorab = withContext(Dispatchers.Default) { buildFrom(emptyMap(), null, null) }
            gesamtZusatzStand = vorab
            zwischen(vorab)
        }
        val wb = app.tryfolio.engine.Laenderrisiken.WGI.map { app.tryfolio.engine.Laenderrisiken.wgiId(it) }
        val (wgi, leben, us) = kotlinx.coroutines.coroutineScope {
            val a = async { worldBankMany(wb, quelle = 3) }
            val b = async { runCatching { worldBankSeries("SP.DYN.LE00.IN") }.onFailure { if (it is CancellationException) throw it }.getOrNull() }
            val c = async { runCatching { usTravelAdvice() }.onFailure { if (it is CancellationException) throw it }.getOrNull() }
            Triple(a.await(), b.await(), c.await())
        }
        val fertig = withContext(Dispatchers.Default) { buildFrom(wgi, leben, us) }
        gesamtZusatzStand = fertig
        // If a part is missing, the next call goes to the sources again
        if (wgi.values.any { it != null } && leben != null && us != null) gesamtZusatzUm = jetzt
        zwischen(fertig)
        return fertig
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> riskBundleFile(datei: String, lesen: (String) -> T?): T? {
        risikoBuendelStand[datei]?.let { return it as T }
        val x = withContext(Dispatchers.Default) { runCatching { lesen(app.tryfolio.market.Daten.text("globus/$datei")) }.getOrNull() }
        if (x != null) risikoBuendelStand[datei] = x
        return x
    }

    // [Globus Unternehmen]
    // Country data, Wikipedia excerpt and largest companies of a country (country sheet). Bundled: assets/globus/
    // laenderdaten.json, wiki-wirtschaft.json, firmen.json, firmen-privat.json. Live: Wikipedia summary (stored
    // for one week) and market capitalizations (15 minutes).
    private val globusJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val globusAssets = ConcurrentHashMap<String, String>()
    private fun globeAsset(name: String): String = globusAssets.getOrPut(name) {
        runCatching { app.tryfolio.market.Daten.text("globus/$name") }.getOrDefault("")
    }

    private val globusBuendel by lazy { app.tryfolio.engine.LaenderFirmen.companyBundle(globeAsset("firmen.json")) }
    private val globusStaat by lazy { app.tryfolio.engine.LaenderFirmen.stateOwnedSymbols(globeAsset("firmen.json")) }
    private val globusPrivat by lazy { app.tryfolio.engine.LaenderFirmen.privateCompanies(globeAsset("firmen-privat.json")) }

    // Country data (reference date, entry of the country) in the app's language; null without an entry.
    // [Ruckeln] The file is read once per language: sections that newly come into view while scrolling call this on every
    // entry; reading all countries does not belong on the main thread.
    private val globusLaenderdatenStand = ConcurrentHashMap<Boolean, app.tryfolio.engine.LaenderDaten.Datei>()

    fun globeCountryData(a2: String): Pair<String, app.tryfolio.engine.LaenderDaten.Eintrag>? {
        val deutsch = settingsFlow.value.sprache == Lang.DE
        val roh = globusLaenderdatenStand[deutsch]
            ?: app.tryfolio.engine.LaenderDaten.readFrom(globeAsset("laenderdaten.json"), deutsch)?.also { globusLaenderdatenStand[deutsch] = it }
            ?: return null
        val e = roh.laender[a2] ?: return null
        // The aging (date suffix for persons) depends on the time of day and applies per entry: convert only the one entry
        val d = app.tryfolio.engine.LaenderDaten.agedContent(app.tryfolio.engine.LaenderDaten.Datei(roh.stand, mapOf(a2 to e)), deutsch, app.tryfolio.engine.Uhr.nowValue())
        return d.laender[a2]?.let { d.stand to it }
    }

    // Wikipedia excerpt on a country's economy: title of the article, excerpt (truncated to about 600 characters), address of the
    // article and address of the country article; null without a title or without a response and without a stored state.
    @kotlinx.serialization.Serializable
    data class GlobusWiki(val titel: String, val text: String, val artikel: String, val landTitel: String, val landArtikel: String)

    private val globusWikiStand = ConcurrentHashMap<String, Pair<Long, GlobusWiki?>>()

    // [0.78] Order: own economy article in the app's language, otherwise the economy section of the
    // country article, otherwise no text (then only the link to the country article remains). If the economy article redirects
    // to the country article, it counts as missing.
    // [0.88] German and nothing German found: the same order once more with the English articles
    // (economy article, then the Economy section of the country article). Without a response (no network, 403, 429) no fallback.
    suspend fun globeWiki(a2: String): GlobusWiki? {
        val ld = app.tryfolio.engine.LaenderDaten
        val deutsch = settingsFlow.value.sprache == Lang.DE
        val asset = globeAsset("wiki-wirtschaft.json")
        val titel = ld.parseOwnWikiTitle(asset, a2, deutsch) ?: return null
        // Fallback only with English titles (a German country article would already have been read in the first stage)
        val englisch = if (deutsch) ld.parseOwnWikiTitle(asset, a2, false)?.let { e -> e.copy(land = e.land?.takeIf { it.sprache == "en" }) } else null
        val land = titel.land
        if (titel.wirtschaft == null && land == null && englisch?.wirtschaft == null && englisch?.land == null) return null
        // d2_: since 0.88 with English fallback, stored empty states of the German version no longer count
        val schluessel = (if (deutsch) "d2_" else "e_") + a2
        val jetzt = System.currentTimeMillis()
        globusWikiStand[schluessel]?.takeIf { jetzt - it.first < ld.GUELTIG_MS }?.let { return it.second }
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "wikiw_$schluessel.json"))
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val alt = gespeichert?.let { g -> runCatching { globusJson.decodeFromString(GlobusWikiSpeicher.serializer(), g) }.getOrNull() }
        if (alt != null && jetzt - alt.abgerufen < ld.GUELTIG_MS) return alt.wiki.also { globusWikiStand[schluessel] = alt.abgerufen to it }
        val landTitel = land?.titel.orEmpty()
        val landArtikel = land?.let { ld.countryArticleUrl(it.sprache, it.titel) }.orEmpty()
        // One stage: economy article, otherwise section of the country article. At most one fetch per page.
        // Result: the text, Nichts (confirmed none) or Abbruch (no response: old state, store nothing)
        class Stufe(val wiki: GlobusWiki?, val abbruch: Boolean)
        suspend fun levelOf(t: app.tryfolio.engine.LaenderDaten.WikiTitel): Stufe {
            val l = t.land
            var neu: GlobusWiki? = null
            t.wirtschaft?.let { w ->
                val antwort = runCatching { stimmungNetz.buildRequest(ld.extractUrl(w.sprache, w.titel), max = 400_000) }.getOrNull()
                // Without a connection the old state stays; a missing page (404) leads to the section of the country article
                if (antwort == null || antwort.code == 0 || antwort.code >= 500 || antwort.code == 429 || antwort.code == 403) return Stufe(null, true)
                val text = antwort.text?.takeIf { antwort.ok }
                // An error page instead of the data does not replace the old state
                if (app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(text)) return Stufe(null, true)
                val auszug = text?.let { ld.excerptOf(it) }
                if (auszug != null && ld.isEconomyArticle(ld.extractTitle(text), w.titel, l?.titel)) {
                    neu = GlobusWiki(w.titel, ld.trimDown(auszug.text, 600), auszug.adresse.ifBlank { ld.countryArticleUrl(w.sprache, w.titel) }, landTitel, landArtikel)
                }
            }
            if (neu == null && l != null) {
                val antwort = runCatching { stimmungNetz.buildRequest(ld.articleTextUrl(l.sprache, l.titel), max = 2_000_000) }.getOrNull()
                if (antwort == null || !(antwort.ok || antwort.code == 404)) return Stufe(null, true)
                val a = antwort.text?.takeIf { antwort.ok }?.let { ld.pageFor(it) }?.let { s -> ld.sectionOf(s.text, listOfNotNull(s.abschnitt) + ld.economySectionNames(l.sprache)) }
                if (a != null) neu = GlobusWiki(l.titel, ld.trimDown(a.text, 600), ld.sectionUrl(l.sprache, l.titel, a.kopf), landTitel, landArtikel)
            }
            return Stufe(neu, false)
        }
        var gefunden = levelOf(titel)
        if (gefunden.abbruch) return alt?.wiki
        if (gefunden.wiki == null && englisch != null && (englisch.wirtschaft != null || englisch.land != null)) {
            val en = levelOf(englisch)
            if (en.abbruch) return alt?.wiki
            // The link to the country article stays that of the app language (is there even without text)
            gefunden = en
        }
        val ergebnis = gefunden.wiki ?: GlobusWiki("", "", "", landTitel, landArtikel)
        globusWikiStand[schluessel] = jetzt to ergebnis
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(globusJson.encodeToString(GlobusWikiSpeicher.serializer(), GlobusWikiSpeicher(jetzt, ergebnis)).toByteArray(Charsets.UTF_8)) } }
        return ergebnis
    }

    @kotlinx.serialization.Serializable
    private class GlobusWikiSpeicher(val abgerufen: Long, val wiki: GlobusWiki)

    // Listed companies of a country: ranking (ten largest by market capitalization in euros), the sector shares and whether the
    // market capitalizations are missing (then the order of the bundle is shown). Prices cached for 15 minutes.
    data class GlobusFirmen(
        val zeilen: List<app.tryfolio.engine.LaenderFirmen.Zeile>,
        val branchen: List<app.tryfolio.engine.LaenderFirmen.Anteil>?,
        val branchenFirmen: Int,
        val ohneWerte: Boolean,
        // Exchanges whose pages the values of the displayed rows come from (source line)
        val quellen: List<String> = emptyList(),
        // Where the displayed values come from: Yahoo Finance, Moscow Exchange, Wikidata/Wikipedia (value with year)
        val yahoo: Boolean = false,
        val moex: Boolean = false,
        val wikidata: Boolean = false,
        // Total market capitalization of the exchange in euros and name of the exchange, if the self-loaded page shows only a total value
        val gesamt: Pair<Double, String>? = null,
    )

    private val globusFirmenStand = ConcurrentHashMap<String, Pair<Long, GlobusFirmen>>()

    // [0.78] Last loaded state without fetching (even older than the time limit), so that a returning sheet is complete at once
    fun cachedGlobeCompanies(a2: String): GlobusFirmen? = globusFirmenStand[a2]?.second

    fun cachedGlobeWiki(a2: String): GlobusWiki? = globusWikiStand[(if (settingsFlow.value.sprache == Lang.DE) "d2_" else "e_") + a2]?.second

    suspend fun globeCompanies(a2: String): GlobusFirmen? {
        val jetzt = System.currentTimeMillis()
        globusFirmenStand[a2]?.takeIf { jetzt - it.first < 15 * 60_000L }?.let { return it.second }
        val lf = app.tryfolio.engine.LaenderFirmen
        val kandidaten = withContext(Dispatchers.Default) {
            lf.candidatesFor(a2, globusBuendel[a2].orEmpty(), app.tryfolio.market.Catalog.get().aktien, globusStaat).take(600)
        }
        val bf = app.tryfolio.engine.Boersenfeeds
        if (kandidaten.isEmpty() && bf.sourcesBelongingTo(a2).isEmpty()) return null
        val q = runCatching { market.snapshot(kandidaten.map { it.symbol }.filter { it.isNotBlank() }, 15 * 60_000L) }.getOrDefault(emptyMap())
        val kurse = HashMap<String, app.tryfolio.engine.LaenderFirmen.Kurs>()
        for (k in kandidaten) q[k.symbol]?.takeIf { it.marketCap > 0 }?.let { kurse[k.schluessel] = app.tryfolio.engine.LaenderFirmen.Kurs(it.marketCap, it.takeIf { x -> x.prevClose > 0 }?.sitzungPct, kgv = it.peRatio.takeIf { x -> x > 0 }) }
        // Companies without a Yahoo symbol: market capitalization from the Moscow Exchange (live), otherwise from Wikidata with year, in euros
        val ohneKuerzel = kandidaten.filter { it.symbol.isBlank() }
        // Where the value of a row comes from (keys of the price list): name of the exchange, "moex" for the Moscow Exchange
        val kurseQuelle = HashMap<String, String>()
        if (ohneKuerzel.isNotEmpty()) {
            val moex = if (ohneKuerzel.any { it.kennung.isNotBlank() && !it.kennung.contains(':') }) globeMoex() else null
            val kurseFx = globeFx(ohneKuerzel.mapNotNull { it.waehrung.takeIf { w -> w.isNotBlank() } }.toSet() + (if (moex != null) setOf(app.tryfolio.engine.Moex.WAEHRUNG) else emptySet()))
            for (k in ohneKuerzel) {
                val live = moex?.get(k.kennung)?.takeIf { k.kennung.isNotBlank() && !k.kennung.contains(':') }
                val eur = if (live != null) kurseFx[app.tryfolio.engine.Moex.WAEHRUNG]?.let { r -> live / r }?.let { it to null as Int? }
                else if (k.wert > 0 && k.waehrung.isNotBlank()) kurseFx[k.waehrung]?.let { r -> (k.wert / r) to (k.jahr.takeIf { it > 0 }) } else null
                if (eur != null && eur.first.isFinite() && eur.first > 0) {
                    kurse[k.schluessel] = app.tryfolio.engine.LaenderFirmen.Kurs(eur.first, null, eur.second)
                    if (live != null) kurseQuelle[k.schluessel] = "moex" else if (a2 == "MT" && eur.second == null) kurseQuelle[k.schluessel] = "Malta Stock Exchange"
                }
            }
        }
        // Exchanges with their own page: Colombo, Karachi, Casablanca, BRVM, Uganda, Zagreb, Ljubljana, Vietnam (HOSE, HNX, UPCoM), Cyprus, Trinidad,
        // Baku, Lima, Kazakhstan (one fetch per day or several in succession), Dhaka and Chittagong (per company page)
        val extras = ArrayList<app.tryfolio.engine.LaenderFirmen.Kandidat>()
        val neu = ArrayList<Triple<app.tryfolio.engine.Boersenfeeds.Notierung, Double, String>>()
        suspend fun processExchangeFeed(feed: List<app.tryfolio.engine.Boersenfeeds.Notierung>, quelle: String) {
            val fxF = globeFx(feed.map { it.waehrung }.toSet())
            for (n in feed) {
                val eur = fxF[n.waehrung]?.let { r -> n.wert / r } ?: continue
                val k = kandidaten.firstOrNull { bf.fitsTo(it.kennung, it.name, n) }
                if (k == null) { neu += Triple(n, eur, quelle); continue }
                if (k.schluessel in kurse && kurse[k.schluessel]?.jahr == null) continue
                kurse[k.schluessel] = app.tryfolio.engine.LaenderFirmen.Kurs(eur, null)
                kurseQuelle[k.schluessel] = quelle
            }
        }
        for (feedQuelle in bf.sourcesBelongingTo(a2)) {
            val feed = globeExchangeFeed(feedQuelle, kandidaten)?.filter { it.land == a2 }.orEmpty()
            if (feed.isNotEmpty()) processExchangeFeed(feed, feedQuelle.name)
        }
        // Self-fetch: pages the person opened and adopted themselves in the app's browser (valid for one week)
        val selbstLink = app.tryfolio.engine.Boersenlinks.scrapeLinkFor(a2)
        var gesamt: Pair<Double, String>? = null
        if (selbstLink != null) scrapedGlobeState(a2)?.let { s ->
            val fxS = globeFx(setOf(s.waehrung) + s.firmen.map { it.waehrung })
            if (s.firmen.isNotEmpty()) processExchangeFeed(s.firmen.filter { it.land == a2 }, selbstLink.name)
            val g = s.gesamt
            if (g != null && s.firmen.isEmpty()) fxS[s.waehrung]?.let { r -> gesamt = (g / r) to selbstLink.name }
        }
        for ((n, eur, fq) in neu.sortedByDescending { it.second }.take(12)) {
            val k = app.tryfolio.engine.LaenderFirmen.Kandidat("", bf.prettifyName(n.name), n.branche, false, fq)
            extras += k
            kurse[k.schluessel] = app.tryfolio.engine.LaenderFirmen.Kurs(eur, null)
            kurseQuelle[k.schluessel] = fq
        }
        if (a2 == "BD") {
            val bd = globeBangladesh(kandidaten)
            if (bd.isNotEmpty()) {
                val r = globeFx(setOf(bf.WAEHRUNG_BD))[bf.WAEHRUNG_BD]
                if (r != null) for (k in kandidaten) bd[k.kennung]?.let { v -> kurse[k.schluessel] = app.tryfolio.engine.LaenderFirmen.Kurs(v / r, null) }
                for (k in kandidaten) if (bd[k.kennung] != null) kurseQuelle[k.schluessel] = if (k.kennung.startsWith("CSE:")) bf.CHITTAGONG_NAME else bf.DHAKA_NAME
            }
        }
        // Malta: bundled monthly (as of month end), see kurseQuelle in the first loop
        val alle = kandidaten + extras
        val e = withContext(Dispatchers.Default) {
            val isin = alle.mapNotNull { k -> k.symbol.takeIf { it.isNotBlank() }?.let { s -> isinFor(s).takeIf { it.isNotBlank() }?.let { s to it } } }.toMap()
            val zeilen = lf.rankingOf(a2, alle, kurse, isin = isin)
            val branchen = lf.sectorsOf(a2, alle, kurse, isin)
            // Source line only from the displayed rows: exchanges, Yahoo, Moscow Exchange, Wikidata
            val mit = zeilen.filter { it.boersenwert != null }
            val quellen = mit.mapNotNull { kurseQuelle[it.kandidat.schluessel]?.takeIf { s -> s != "moex" } }.distinct()
            GlobusFirmen(
                zeilen, branchen, alle.count { (kurse[it.schluessel]?.boersenwert ?: 0.0) > 0.0 }, kurse.isEmpty(), quellen,
                yahoo = mit.any { it.kandidat.symbol.isNotBlank() },
                moex = mit.any { kurseQuelle[it.kandidat.schluessel] == "moex" },
                wikidata = mit.any { it.jahr != null },
                gesamt = gesamt,
            )
        }
        // Do not cache without network, so that the next attempt asks again
        if (q.isNotEmpty() || kandidaten.none { it.symbol.isNotBlank() }) globusFirmenStand[a2] = jetzt to e
        return e
    }

    // Exchange rates (units per euro) for the given ISO codes: those of the price query, missing ones as Yahoo pairs EURxxx=X, stored for one hour.
    private val globusFxStand = ConcurrentHashMap<String, Pair<Long, Double>>()

    private suspend fun globeFx(codes: Set<String>): Map<String, Double> {
        val jetzt = System.currentTimeMillis()
        val aus = HashMap<String, Double>()
        aus["EUR"] = 1.0
        val basis = market.fxKurse.value
        val fehlt = ArrayList<String>()
        for (c in codes) {
            if (c == "XOF" || c == "XAF") { aus[c] = 655.957; continue }
            val r = app.tryfolio.engine.ExchangeRates.rate(c, basis) ?: globusFxStand[c]?.takeIf { jetzt - it.first < 3_600_000L }?.second
            if (r != null) aus[c] = r else fehlt += c
        }
        if (fehlt.isNotEmpty()) runCatching { market.rawQuotes(fehlt.map { "EUR$it=X" }, 60 * 60_000L) }.getOrNull()?.forEach { (sym, k) ->
            val c = sym.removePrefix("EUR").removeSuffix("=X")
            if (k.price.isFinite() && k.price > 0) { aus[c] = k.price; globusFxStand[c] = jetzt to k.price }
        }
        return aus
    }

    // Self-fetch of an exchange page: the person loaded the page in the app's browser (and solved a check themselves) and adopts it;
    // the SeitenLeser reads the table or total value, the result is kept for one week in globus/selbst_<land>.txt. Returns: number of companies read,
    // -1 without any value (neither companies nor total value).
    suspend fun adoptScrapedGlobePage(a2: String, html: String): Int {
        val link = app.tryfolio.engine.Boersenlinks.scrapeLinkFor(a2) ?: return -1
        val e = withContext(Dispatchers.Default) {
            app.tryfolio.engine.SeitenLeser.readFrom(html, a2, link.waehrung, "SELBST")
        }
        if (e.firmen.isEmpty() && e.gesamt == null) return -1
        val jetzt = System.currentTimeMillis()
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "selbst_$a2.txt"))
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(app.tryfolio.engine.SeitenLeser.persist(jetzt, e).toByteArray(Charsets.UTF_8)) } }
        globusFirmenStand.remove(a2)
        return e.firmen.size
    }

    private suspend fun scrapedGlobeState(a2: String): app.tryfolio.engine.SeitenLeser.Ergebnis? {
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "selbst_$a2.txt"))
        val text = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() } ?: return null
        val (zeit, e) = app.tryfolio.engine.SeitenLeser.loadFrom(text) ?: return null
        return e.takeIf { System.currentTimeMillis() - zeit < app.tryfolio.engine.Boersenlinks.SELBST_GUELTIG_MS }
    }

    // Market capitalizations from the Moscow Exchange (ISS, without login): one fetch for all stocks, stored for one day in globus/moex.txt
    // (first line timestamp, then the response); without network the last state.
    @Volatile private var globusMoexStand: Pair<Long, Map<String, Double>>? = null

    // [0.78] Name of a company with a symbol of a further price source ("MOEX:GAZP") from the company list of the country sheet;
    // null for every other symbol. Is there even if the price source does not respond.
    fun companyListName(symbol: String): String? {
        val (_, kennung) = app.tryfolio.market.KursQuellen.partsOf(symbol) ?: return null
        return globusBuendel.entries.firstNotNullOfOrNull { (a2, liste) ->
            liste.firstOrNull { it.kennung == kennung && app.tryfolio.market.KursQuellen.symbolForCountry(a2, it.kennung) == symbol }?.name
        }
    }

    // [0.73] Search in the company list of the country sheet: companies with a symbol at a further price source (Russian companies on the
    // Moscow Exchange) that the exchange query does not find with Latin names.
    fun searchCompanyList(text: String): List<app.tryfolio.market.MarketApi.SearchHit> {
        val q = text.trim()
        if (q.length < 2) return emptyList()
        return globusBuendel.flatMap { (a2, liste) ->
            liste.mapNotNull { k ->
                val symbol = app.tryfolio.market.KursQuellen.symbolForCountry(a2, k.kennung) ?: return@mapNotNull null
                if (!k.name.contains(q, ignoreCase = true) && !k.kennung.equals(q, ignoreCase = true)) return@mapNotNull null
                app.tryfolio.market.MarketApi.SearchHit(symbol, k.name, "EQUITY", S.boerseMoskau, "", S.industryName(k.branche).takeIf { k.branche.isNotBlank() }.orEmpty())
            }
        }.distinctBy { it.symbol }.take(6)
    }

    // [0.73] Company details from Wikidata per name, stored for 30 days in globus/firma_wd.json (also "nothing found").
    @kotlinx.serialization.Serializable
    class FirmaWdEintrag(val z: Long = 0L, val a: app.tryfolio.market.FirmaWikidata.Angaben? = null)

    private val firmaWdStand = ConcurrentHashMap<String, FirmaWdEintrag>()
    private val firmaWdLock = kotlinx.coroutines.sync.Mutex()
    private val firmaWdDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "firma_wd.json")) }
    private val firmaWdListe = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), FirmaWdEintrag.serializer())

    suspend fun companyWikidata(name: String): app.tryfolio.market.FirmaWikidata.Angaben? = firmaWdLock.withLock {
        val jetzt = System.currentTimeMillis()
        if (firmaWdStand.isEmpty()) {
            val g = withContext(Dispatchers.IO) { runCatching { firmaWdDatei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
            g?.let { runCatching { globusJson.decodeFromString(firmaWdListe, it) }.getOrNull() }?.let { firmaWdStand.putAll(it) }
        }
        val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
        // v2: headquarters as a place instead of a building, state not as parent company (older remembered states no longer apply)
        val schluessel = "v2|$sprache|$name"
        firmaWdStand[schluessel]?.takeIf { jetzt - it.z < 30 * 86_400_000L }?.let { return@withLock it.a }
        // A failure (no network) is not stored; "nothing found" is
        val netz = runCatching { market.companyWikidata(name, sprache) }
        if (netz.isFailure) return@withLock null
        firmaWdStand[schluessel] = FirmaWdEintrag(jetzt, netz.getOrNull())
        withContext(Dispatchers.IO) { runCatching { firmaWdDatei.writeOut(globusJson.encodeToString(firmaWdListe, firmaWdStand.toMap()).toByteArray()) } }
        netz.getOrNull()
    }

    // Wikipedia excerpt on a company by its name: article in the app's language, for German without a German article the English one
    // (market/WikiRueckfall.kt). sprache and artikel say where the text comes from (source appendix). One fetch per name and language in memory.
    class FirmaAuszug(val text: String, val sprache: String, val artikel: String)

    private val firmaAuszugStand = ConcurrentHashMap<String, FirmaAuszug>()
    private val firmaAuszugLeer = FirmaAuszug("", "", "")

    suspend fun companyExtract(name: String): FirmaAuszug? {
        val deutsch = settingsFlow.value.sprache == Lang.DE
        val schluessel = (if (deutsch) "de|" else "en|") + name
        firmaAuszugStand[schluessel]?.let { return it.takeIf { a -> a.text.isNotEmpty() } }
        val wahl = app.tryfolio.market.WikiRueckfall.chooseValue(app.tryfolio.market.WikiRueckfall.seriesOf(deutsch)) { l ->
            val v = runCatching { market.wikiExcerptWithDate(l, name) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                ?: return@chooseValue app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
            // Redirects and disambiguations deliver short or generic texts: only an excerpt that names the name
            val gut = v.wert?.first?.takeIf { it.length >= 60 && it.contains(name.substringBefore(' '), ignoreCase = true) }
            when (v.stand) {
                app.tryfolio.market.WikiRueckfall.Stand.DA ->
                    if (gut != null) app.tryfolio.market.WikiRueckfall.Versuch.da(gut) else app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                app.tryfolio.market.WikiRueckfall.Stand.FEHLT -> app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                app.tryfolio.market.WikiRueckfall.Stand.UNBEKANNT -> app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
            }
        }
        return when (wahl) {
            is app.tryfolio.market.WikiRueckfall.Wahl.Gefunden -> FirmaAuszug(wahl.wert, wahl.sprache, app.tryfolio.market.WikiRueckfall.countryArticleUrl(wahl.sprache, name))
                .also { firmaAuszugStand[schluessel] = it }
            is app.tryfolio.market.WikiRueckfall.Wahl.Nichts -> { firmaAuszugStand[schluessel] = firmaAuszugLeer; null }
            // Without a response remember nothing: the next call asks again
            else -> null
        }
    }

    private suspend fun globeMoex(): Map<String, Double>? {
        val mx = app.tryfolio.engine.Moex
        val jetzt = System.currentTimeMillis()
        globusMoexStand?.takeIf { jetzt - it.first < mx.GUELTIG_MS }?.let { return it.second }
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "moex.txt"))
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val zeit = gespeichert?.substringBefore('\n')?.toLongOrNull()
        val alt = gespeichert?.substringAfter('\n', "")?.takeIf { zeit != null && it.isNotBlank() }?.let { mx.readFrom(it) }?.takeIf { it.isNotEmpty() }
        if (alt != null && zeit != null && jetzt - zeit < mx.GUELTIG_MS) return alt.also { globusMoexStand = zeit to it }
        val text = runCatching { stimmungNetz.buildRequest(mx.ADRESSE, max = 2_000_000).takeIf { it.ok }?.text }.getOrNull()
        val neu = text?.let { mx.readFrom(it) }?.takeIf { it.isNotEmpty() }
        if (neu == null) return alt
        globusMoexStand = jetzt to neu
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(("$jetzt\n" + text).toByteArray(Charsets.UTF_8)) } }
        return neu
    }

    // Daily fetch of an exchange page: one fetch (or several in succession for multi-step sources), stored for one day in globus/feed_<id>.txt
    // (timestamp, semicolon, quotes), without network the last state. Concurrent fetches of the same source share a lock.
    // If a multi-step source is only partly loaded (Lima), the state is valid for only 15 minutes.
    private val globusFeedStand = ConcurrentHashMap<String, Pair<Long, List<app.tryfolio.engine.Boersenfeeds.Notierung>>>()
    private val globusFeedLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    private suspend fun globeExchangeFeed(
        q: app.tryfolio.engine.Boersenfeeds.Quelle, kandidaten: List<app.tryfolio.engine.LaenderFirmen.Kandidat> = emptyList(),
    ): List<app.tryfolio.engine.Boersenfeeds.Notierung>? = globusFeedLocks.getOrPut(q.id) { kotlinx.coroutines.sync.Mutex() }.withLock {
        val bf = app.tryfolio.engine.Boersenfeeds
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val jetzt = System.currentTimeMillis()
        val tag = 24 * 3_600_000L
        globusFeedStand[q.id]?.takeIf { jetzt - it.first < tag }?.let { return@withLock it.second }
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "feed_" + q.id + ".txt"))
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val zeit = gespeichert?.substringBefore(';')?.toLongOrNull()
        val alt = gespeichert?.takeIf { zeit != null }?.substringAfter(';')?.let { bf.loadFrom(it) }?.takeIf { it.isNotEmpty() }
        if (alt != null && zeit != null && jetzt - zeit < tag) { globusFeedStand[q.id] = zeit to alt; return@withLock alt }
        var vollstaendig = true
        val neu = if (q.mehrstufig) {
            val r = when (q.id) {
                bm.ZAGREB.id, bm.LJUBLJANA.id -> globeZseLjse(q)
                bm.HOSE.id -> globeHose()
                bm.HNX.id, bm.UPCOM.id -> globeHanoi(q)
                bm.LIMA.id -> globeLima(kandidaten)
                else -> null
            }
            vollstaendig = r?.second ?: true
            r?.first?.takeIf { it.isNotEmpty() }
        } else {
            val kopf = if (q.html) mapOf("Accept" to "text/html") else emptyMap()
            val text = runCatching { stimmungNetz.buildRequest(q.adresse, kopf = kopf, max = 4_000_000, methode = if (q.post) "POST" else null).takeIf { it.ok }?.text }.getOrNull()
            text?.let { t ->
                withContext(Dispatchers.Default) {
                    when (q.id) {
                        bf.COLOMBO.id -> bf.colombo(t)
                        bf.KARATSCHI.id -> bf.karachi(t)
                        bf.CASABLANCA.id -> bf.casablanca(t)
                        bf.BRVM.id -> bf.brvm(t)
                        bf.UGANDA.id -> bf.uganda(t)
                        bm.ZYPERN.id -> bm.cyprus(t)
                        bm.TRINIDAD.id -> bm.trinidad(t)
                        bm.BAKU.id -> bm.baku(t)
                        bm.KASE.id -> bm.kase(t)
                        else -> emptyList()
                    }
                }
            }?.takeIf { it.isNotEmpty() }
        }
        if (neu == null) return@withLock alt
        val stand = if (vollstaendig) jetzt else jetzt - tag + 15 * 60_000L
        globusFeedStand[q.id] = stand to neu
        withContext(Dispatchers.IO) { runCatching { datei.writeOut((stand.toString() + ";" + bf.persist(neu)).toByteArray(Charsets.UTF_8)) } }
        neu
    }

    // Single fetch of an exchange for the multi-step sources; null without network or on errors
    private suspend fun globeRequest(
        url: String, kopf: Map<String, String> = emptyMap(), formular: List<Pair<String, String>>? = null, methode: String? = null,
        json: String? = null, max: Int = 4_000_000,
    ): String? = runCatching { stimmungNetz.buildRequest(url, kopf = kopf, formular = formular, max = max, methode = methode, json = json).takeIf { it.ok }?.text }.getOrNull()

    // Share counts of an exchange, stored for one month in globus/aktien_<id>.txt (first line timestamp); without network the last state
    private suspend fun globeShareCounts(id: String, hole: suspend () -> List<app.tryfolio.engine.BoersenfeedsMehr.Aktie>?): List<app.tryfolio.engine.BoersenfeedsMehr.Aktie>? {
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val jetzt = System.currentTimeMillis()
        val monat = 30 * 24 * 3_600_000L
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "aktien_$id.txt"))
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        val zeit = gespeichert?.substringBefore('\n')?.toLongOrNull()
        val alt = gespeichert?.substringAfter('\n', "")?.takeIf { zeit != null }?.let { bm.deserializeShares(it) }?.takeIf { it.isNotEmpty() }
        if (alt != null && zeit != null && jetzt - zeit < monat) return alt
        val neu = hole()?.takeIf { it.isNotEmpty() } ?: return alt
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(("$jetzt\n" + bm.serializeShares(neu)).toByteArray(Charsets.UTF_8)) } }
        return neu
    }

    // Zagreb and Ljubljana: share count (securities, one month) times closing price (price-list). The last trading day and the one before, so that
    // stocks without trading on the last day are not missing; a day without a list (weekend, holiday) is skipped.
    private suspend fun globeZseLjse(q: app.tryfolio.engine.Boersenfeeds.Quelle): Pair<List<app.tryfolio.engine.Boersenfeeds.Notierung>, Boolean>? {
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val zagreb = q.id == bm.ZAGREB.id
        val aktien = globeShareCounts(q.id) { globeRequest(if (zagreb) bm.zseSecurities() else bm.ljseSecurities(), max = 3_000_000)?.let { bm.zseStocks(it) } } ?: return null
        var tag = java.time.LocalDate.now(java.time.ZoneId.of(if (zagreb) "Europe/Zagreb" else "Europe/Ljubljana"))
        val preise = HashMap<String, Double>()
        var gefunden = 0
        var versuche = 0
        while (gefunden < 2 && versuche < 8) {
            val p = globeRequest(if (zagreb) bm.zsePriceList(tag.toString()) else bm.ljsePriceList(tag.toString()), max = 1_000_000)?.let { bm.zsePrices(it) }.orEmpty()
            if (p.isNotEmpty()) { for ((k, v) in p) preise.putIfAbsent(k, v); gefunden++ }
            tag = tag.minusDays(1)
            versuche++
        }
        return bm.timesShareCount(aktien, preise, if (zagreb) "ZSE" else "LJSE", "EUR", if (zagreb) "HR" else "SI") to true
    }

    // Ho Chi Minh City: share count (nine pages, one month) times closing price of the last trading day (quote-report); fetches in succession
    private suspend fun globeHose(): Pair<List<app.tryfolio.engine.Boersenfeeds.Notierung>, Boolean>? {
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val aktien = globeShareCounts(bm.HOSE.id) {
            val aus = ArrayList<app.tryfolio.engine.BoersenfeedsMehr.Aktie>()
            var ganz = false
            for (seite in 1..15) {
                val t = globeRequest(bm.hoseStocksUrl(seite), max = 1_000_000) ?: break
                val n = bm.hosePageSize(t)
                aus += bm.hoseStocks(t)
                if (n < 50) { ganz = n > 0 || seite > 1; break }
                delay(500)
            }
            aus.takeIf { ganz }
        } ?: return null
        var tag = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
        var preise = emptyMap<String, Double>()
        for (versuch in 0 until 6) {
            preise = globeRequest(bm.hosePricesUrl(tag.toString()), methode = "POST", max = 2_000_000)?.let { bm.hosePrices(it) }.orEmpty()
            if (preise.isNotEmpty()) break
            tag = tag.minusDays(1)
            delay(500)
        }
        return bm.timesShareCount(aktien, preise, "HOSE", "VND", "VN") to true
    }

    // Hanoi (HNX) and UPCoM: issuer list with share count (one month) and prices in eight fetches by initial letter, one second pause
    private suspend fun globeHanoi(q: app.tryfolio.engine.Boersenfeeds.Quelle): Pair<List<app.tryfolio.engine.Boersenfeeds.Notierung>, Boolean>? {
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val hnx = q.id == bm.HNX.id
        val ajax = mapOf("X-Requested-With" to "XMLHttpRequest")
        val aktien = globeShareCounts(q.id) {
            globeRequest(if (hnx) bm.HNX_AKTIEN else bm.UPCOM_AKTIEN, kopf = ajax, formular = bm.hnxForm(if (hnx) "" else "UC"), max = 3_000_000)?.let { bm.hnxStocks(it) }
        } ?: return null
        val kurse = ArrayList<app.tryfolio.engine.BoersenfeedsMehr.HnxKurs>()
        var ganz = true
        for ((i, b) in bm.HNX_BUCHSTABEN.withIndex()) {
            if (i > 0) delay(1000)
            val t = globeRequest(bm.HNX_KURSE, kopf = ajax, formular = bm.hnxPriceForm(if (hnx) "LIS" else "UPC", b), max = 2_000_000)
            if (t == null) { ganz = false; continue }
            kurse += bm.hnxPrices(t)
        }
        return bm.hnxTimesShareCount(aktien, kurse, if (hnx) "HNX" else "UPCOM", "VN") to ganz
    }

    // Lima: prices once (stock-quote/market), share count per issuer (issuers/<Code>, one second pause, at most 15 per call, the candidates
    // of the country first, then liquid segments by trading volume); the issuers are kept for one month in globus/emittenten_bvl.txt (first line start).
    // Second value: all issuers with a price are covered.
    private val globusLimaLimit = 15

    private suspend fun globeLima(kandidaten: List<app.tryfolio.engine.LaenderFirmen.Kandidat>): Pair<List<app.tryfolio.engine.Boersenfeeds.Notierung>, Boolean>? {
        val bm = app.tryfolio.engine.BoersenfeedsMehr
        val kurse = globeRequest(bm.LIMA_KURSE, methode = "POST", json = "{}", max = 3_000_000)?.let { bm.peruPrices(it) }.orEmpty()
        val jetzt = System.currentTimeMillis()
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "emittenten_bvl.txt"))
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }
        var beginn = gespeichert?.substringBefore('\n')?.toLongOrNull()
        var emitt: Map<String, app.tryfolio.engine.BoersenfeedsMehr.PeruEmittent> =
            gespeichert?.substringAfter('\n', "")?.takeIf { beginn != null }?.let { bm.deserializeIssuers(it) }.orEmpty()
        if (beginn == null || jetzt - beginn > 30 * 24 * 3_600_000L) { beginn = jetzt; if (kurse.isNotEmpty()) emitt = emptyMap() }
        if (kurse.isEmpty()) return bm.peruStocks(emptyList(), emitt) to true
        val kennungen = kandidaten.map { it.kennung }.toSet()
        val umsatz = kurse.groupBy { it.firma }.mapValues { (_, l) -> l.sumOf { it.umsatz } }
        val liquide = kurse.groupBy { it.firma }.mapValues { (_, l) -> l.any { it.segment != "RV2" } }
        val offen = umsatz.keys.filter { it !in emitt }
            .sortedWith(compareByDescending<String> { "BVL:$it" in kennungen }.thenByDescending { liquide[it] == true }.thenByDescending { umsatz[it] ?: 0.0 })
        val neu = emitt.toMutableMap()
        var geholt = 0
        for (f in offen.take(globusLimaLimit)) {
            if (geholt > 0) delay(1000)
            val e = globeRequest(bm.limaIssuerUrl(f), max = 3_000_000)?.let { bm.peruIssuer(it) }
            geholt++
            if (e != null) neu[f] = e
        }
        if (geholt > 0) withContext(Dispatchers.IO) { runCatching { datei.writeOut(("$beginn\n" + bm.serializeIssuers(neu)).toByteArray(Charsets.UTF_8)) } }
        return bm.peruStocks(kurse, neu) to (offen.size <= globusLimaLimit)
    }

    // Dhaka and Chittagong: one fetch per company page, only for the first ten companies with a symbol ("DSE:ACI", "CSE:ICB") and only if
    // the stored value is older than one day; in succession with a pause, stored in globus/bd.txt (symbol, taka, timestamp).
    private val globusBdLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun globeBangladesh(kandidaten: List<app.tryfolio.engine.LaenderFirmen.Kandidat>): Map<String, Double> = globusBdLock.withLock {
        val bf = app.tryfolio.engine.Boersenfeeds
        val jetzt = System.currentTimeMillis()
        val tag = 24 * 3_600_000L
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(java.io.File(store.ordner, "globus").apply { mkdirs() }, "bd.txt"))
        val stand = HashMap<String, Pair<Double, Long>>()
        withContext(Dispatchers.IO) { runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull() }?.lines()?.forEach { z ->
            val f = z.split(';')
            if (f.size == 3) stand[f[0]] = (f[1].toDoubleOrNull() ?: return@forEach) to (f[2].toLongOrNull() ?: return@forEach)
        }
        var geaendert = false
        for (k in kandidaten.filter { it.kennung.startsWith("DSE:") || it.kennung.startsWith("CSE:") }.take(10)) {
            if (stand[k.kennung]?.let { jetzt - it.second < tag } == true) continue
            val code = k.kennung.substringAfter(':')
            val adr = if (k.kennung.startsWith("DSE:")) bf.dhakaUrl(code) else bf.chittagongUrl(code)
            val t = runCatching { stimmungNetz.buildRequest(adr, kopf = mapOf("Accept" to "text/html"), max = 4_000_000).takeIf { it.ok }?.text }.getOrNull()
            val v = t?.let { if (k.kennung.startsWith("DSE:")) bf.dhaka(it) else bf.chittagong(it) }
            if (v != null) { stand[k.kennung] = v to jetzt; geaendert = true }
            delay(400)
        }
        if (geaendert) withContext(Dispatchers.IO) { runCatching { datei.writeOut(stand.entries.joinToString(System.lineSeparator()) { it.key + ";" + it.value.first.toLong() + ";" + it.value.second }.toByteArray(Charsets.UTF_8)) } }
        stand.filter { (_, v) -> jetzt - v.second < 7 * tag }.mapValues { it.value.first }
    }

    // Unlisted companies of a country (checked by hand) with the reference date of the file.
    fun globePrivateCompanies(a2: String): List<app.tryfolio.engine.LaenderFirmen.Privat> =
        globusPrivat[a2].orEmpty()

    // Are there candidates for the country (catalog or bundle)? Decides whether the section is already there while loading.
    fun hasGlobeCompanies(a2: String): Boolean =
        globusBuendel[a2]?.isNotEmpty() == true || app.tryfolio.market.Catalog.get().aktien.any { it.c == a2 } || app.tryfolio.engine.Boersenfeeds.sourcesBelongingTo(a2).isNotEmpty()

    fun globePrivateDate(): String =
        Regex("\"stand\":\"([^\"]*)\"").find(globeAsset("firmen-privat.json"))?.groupValues?.get(1).orEmpty()

    // [Globus Mehr]
    // Bundled file (profile), read once from the asset.
    @Volatile private var mehrSteckbrief: Map<String, app.tryfolio.engine.LaenderZusatz.Steckbrief>? = null

    // Data that the device fetches from the source and stores in the app's folder (trade per country, ND-GAIN, JODI)
    private val laufzeitNetz by lazy { MarketApi() }
    val ndGain by lazy { app.tryfolio.market.NdGainAbruf.Lader(java.io.File(store.ordner, "ndgain"), laufzeitNetz) { isLargeFetchAllowed() } }
    val jodi by lazy { app.tryfolio.market.JodiAbruf.Lader(java.io.File(store.ordner, "jodi"), laufzeitNetz) { isLargeFetchAllowed() } }
    private val handelLader by lazy { app.tryfolio.market.HandelAbruf.Lader(java.io.File(store.ordner, "handel"), laufzeitNetz) }
    // Country returns since 1870 (Jorda-Schularick-Taylor): the displays get the state via HistorieJstAbruf.lader
    private val tiLader = app.tryfolio.market.TiKorruptionAbruf.Lader(java.io.File(store.ordner, "ti")) { laufzeitNetz }
        .also { app.tryfolio.market.TiKorruptionAbruf.lader = it }
    private val jstLader = app.tryfolio.market.HistorieJstAbruf.Lader(java.io.File(store.ordner, "jst")) { laufzeitNetz }
        .also { app.tryfolio.market.HistorieJstAbruf.lader = it }

    // Exports of a country by goods and buyers (UN Comtrade); netz = false only reads the stored state
    suspend fun globeTrade(a3: String, netz: Boolean = true): app.tryfolio.engine.LaenderZusatz.Handel? = handelLader.loadFrom(a3, netz && isLargeFetchAllowed())

    suspend fun globeFactSheets(): Map<String, app.tryfolio.engine.LaenderZusatz.Steckbrief> = mehrSteckbrief ?: withContext(Dispatchers.Default) {
        app.tryfolio.engine.LaenderZusatz.parseCountryFacts(runCatching { app.tryfolio.market.Daten.text("globus/steckbrief.json") }.getOrDefault(""))
    }.also { mehrSteckbrief = it }

    private val mehrOrdner by lazy { java.io.File(store.ordner, "globus-mehr").apply { mkdirs() } }
    private val mehrFehlerAm = ConcurrentHashMap<String, Long>()

    // Next public holidays (Nager.Date), stored for one day, without network the last state.
    // Countries without data (404) remember "[]".
    suspend fun globeHolidays(a2: String): List<app.tryfolio.engine.LaenderZusatz.Feiertag> {
        val lm = app.tryfolio.engine.LaenderZusatz
        val jetzt = System.currentTimeMillis()
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, "feiertage_" + a2.replace(Regex("[^A-Za-z]"), "_") + ".json"))
        val alt = withContext(Dispatchers.IO) { runCatching { lm.parseRawSnapshot(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        var roh = alt
        if (alt == null || !lm.validated(alt.abgerufen, jetzt, lm.FEIERTAGE_MS)) {
            val schluessel = "feiertage$a2"
            if (jetzt - (mehrFehlerAm[schluessel] ?: 0L) >= 3_600_000L) {
                val a = runCatching { stimmungNetz.buildRequest("https://date.nager.at/api/v3/NextPublicHolidays/$a2", max = 300_000) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                val text = when {
                    a == null -> null
                    a.ok -> a.text
                    a.code == 404 || a.code == 204 -> "[]"
                    else -> null
                }
                if (text == null) mehrFehlerAm[schluessel] = jetzt
                else {
                    roh = app.tryfolio.engine.LaenderZusatz.Roh(jetzt, text)
                    withContext(Dispatchers.IO) { runCatching { datei.writeOut(lm.serializeRawSnapshot(roh!!).toByteArray(Charsets.UTF_8)) } }
                }
            }
        }
        // [0.90] Countries Nager.Date does not carry (India, Myanmar): fixed dates
        val heute = java.time.LocalDate.now()
        return roh?.let { lm.holidayList(it.text, heute) }.orEmpty().ifEmpty { app.tryfolio.engine.FeiertagNamen.nextFestivals(a2, heute) }
    }

    // The latest headlines on the country (Google News search for country name and economy in the app language), stored for 30 minutes,
    // without network the last state. Only title, link, time and publisher.
    suspend fun globeNewsItems(a2: String, landName: String): List<app.tryfolio.engine.LaenderZusatz.Meldung> {
        val lm = app.tryfolio.engine.LaenderZusatz
        val jetzt = System.currentTimeMillis()
        val deutsch = settingsFlow.value.sprache.code == "de"
        val schluessel = "meldungen${a2}_${if (deutsch) "de" else "en"}"
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, schluessel.replace(Regex("[^A-Za-z_]"), "_") + ".json"))
        val alt = withContext(Dispatchers.IO) { runCatching { lm.parseCountryNews(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        if (alt != null && lm.validated(alt.abgerufen, jetzt, lm.MELDUNGEN_MS)) return alt.liste
        if (jetzt - (mehrFehlerAm[schluessel] ?: 0L) < 600_000L) return alt?.liste.orEmpty()
        val text = runCatching {
            stimmungNetz.buildRequest(app.tryfolio.market.Rss.googleNewsSearchUrl(lm.searchTerm(landName, deutsch), deutsch), max = 2_000_000).takeIf { it.ok }?.text
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        val neu = text?.let { t ->
            withContext(Dispatchers.Default) {
                lm.latestNews(lm.fittingOnes(app.tryfolio.market.Rss.readFrom(t, "Google News", app.tryfolio.market.Rss.Kategorie.KONJUNKTUR, google = true).map {
                    app.tryfolio.engine.LaenderZusatz.Meldung(it.titel, it.link, it.zeit, it.herausgeber)
                }, landName, a2))
            }
        }
        if (neu == null || neu.isEmpty()) { if (!app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) mehrFehlerAm[schluessel] = jetzt; return alt?.liste.orEmpty() }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(lm.serializeCountryNews(app.tryfolio.engine.LaenderZusatz.Meldungen(jetzt, neu)).toByteArray(Charsets.UTF_8)) } }
        return neu
    }

    // [Durchbrueche]
    private val durchbruecheSpeicher = ConcurrentHashMap<String, app.tryfolio.engine.Durchbrueche.Stand>()
    private val durchbruecheFehlerAm = ConcurrentHashMap<String, Long>()
    private val durchbruecheOhneGoogle = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val durchbruecheSperre = kotlinx.coroutines.sync.Mutex()
    private val durchbruecheParallel = kotlinx.coroutines.sync.Semaphore(3)

    // Last state in memory, so that the view does not start empty when it becomes visible again.
    fun breakthroughState(): List<app.tryfolio.engine.Durchbrueche.Meldung>? =
        durchbruecheSpeicher[if (settingsFlow.value.sprache.code == "de") "de" else "en"]?.liste

    // Update of the breakthroughs in the background: the situation view shows the last state and does not wait for the many fetches.
    fun breakthroughsInBackground() { scope.launch { runCatching { breakthroughsOf() } } }

    // Breakthroughs per topic: Google News search per topic (in German additionally English) and four science feeds, at most
    // three fetches at the same time, stored for one hour, without network the last state. Only title, link, time and publisher.
    suspend fun breakthroughsOf(): List<app.tryfolio.engine.Durchbrueche.Meldung>? {
        val db = app.tryfolio.engine.Durchbrueche
        val deutsch = settingsFlow.value.sprache.code == "de"
        val schluessel = if (deutsch) "de" else "en"
        return durchbruecheSperre.withLock {
            val jetzt = System.currentTimeMillis()
            val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, "durchbrueche3_$schluessel.json"))
            val alt = durchbruecheSpeicher[schluessel]
                ?: withContext(Dispatchers.IO) { runCatching { db.parseStoredState(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }?.also { durchbruecheSpeicher[schluessel] = it }
            // A state that was created without Google News (feeds only) no longer applies once the source is allowed again
            val googleAus = app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()
            if (alt != null && db.validated(alt.abgerufen, jetzt) && !(schluessel in durchbruecheOhneGoogle && !googleAus)) return@withLock alt.liste
            if (jetzt - (durchbruecheFehlerAm[schluessel] ?: 0L) < 600_000L) return@withLock alt?.liste
            val kopf = mapOf("Accept" to "application/rss+xml, application/xml, text/xml, */*")
            val rss = app.tryfolio.market.Rss
            suspend fun fetchOrGet(url: String): String? = durchbruecheParallel.withPermit {
                runCatching { stimmungNetz.buildRequest(url, kopf, max = 2_000_000).takeIf { it.ok }?.text }
                    .onFailure { if (it is CancellationException) throw it }.getOrNull()
            }
            val gescheitert = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            var antworten = 0
            val rohe = kotlinx.coroutines.coroutineScope {
                val suchen = db.THEMEN.flatMap { t ->
                    (if (deutsch) listOf(true, false) else listOf(false)).map { sprache ->
                        async {
                            val text = fetchOrGet(rss.googleNewsSearchUrl(db.searchTerm(t, sprache), sprache))
                            if (text == null) { gescheitert += t.id; emptyList() } else {
                                synchronized(this@AppState) { antworten++ }
                                withContext(Dispatchers.Default) {
                                    rss.readFrom(text, "Google News", app.tryfolio.market.Rss.Kategorie.UNTERNEHMEN, google = true).map { app.tryfolio.engine.Durchbrueche.Roh(t.id, it.titel, it.link, it.zeit, it.herausgeber) }
                                }
                            }
                        }
                    }
                }
                val feeds = db.FEEDS.map { f ->
                    async {
                        val text = fetchOrGet(f.adresse) ?: return@async emptyList()
                        synchronized(this@AppState) { antworten++ }
                        withContext(Dispatchers.Default) {
                            rss.readFrom(text, f.name, app.tryfolio.market.Rss.Kategorie.UNTERNEHMEN).map { app.tryfolio.engine.Durchbrueche.Roh(null, it.titel, it.link, it.zeit, f.name) }
                        }
                    }
                }
                (suchen + feeds).flatMap { it.await() }
            }
            if (antworten == 0) { if (!googleAus) durchbruecheFehlerAm[schluessel] = jetzt; return@withLock alt?.liste }
            val frisch = withContext(Dispatchers.Default) { db.filterItems(rohe, jetzt) }
            // Topics without a new report additionally query the wide search (one year); its older hits appear as „Zuletzt“
            val weite = kotlinx.coroutines.coroutineScope {
                db.topicsWithoutNew(frisch).filter { it.id !in gescheitert }.flatMap { t ->
                    (if (deutsch) listOf(true, false) else listOf(false)).map { sprache ->
                        async {
                            val text = fetchOrGet(rss.googleNewsSearchUrl(db.broadSearchTerm(t, sprache), sprache)) ?: return@async emptyList()
                            withContext(Dispatchers.Default) {
                                rss.readFrom(text, "Google News", app.tryfolio.market.Rss.Kategorie.UNTERNEHMEN, google = true).map { app.tryfolio.engine.Durchbrueche.Roh(t.id, it.titel, it.link, it.zeit, it.herausgeber) }
                            }
                        }
                    }
                }.flatMap { it.await() }
            }
            val aelter = withContext(Dispatchers.Default) { db.olderItems(weite, jetzt, frisch) }
            val neu = (frisch + aelter).sortedByDescending { it.zeit }
            // Topics where a search failed keep their last reports in addition to the new ones
            val liste = db.mergeEntries(neu, alt?.liste.orEmpty(), gescheitert, jetzt)
            val stand = app.tryfolio.engine.Durchbrueche.Stand(jetzt, liste)
            if (googleAus) durchbruecheOhneGoogle += schluessel else durchbruecheOhneGoogle -= schluessel
            durchbruecheSpeicher[schluessel] = stand
            withContext(Dispatchers.IO) { runCatching { datei.writeOut(db.writeOut(stand).toByteArray(Charsets.UTF_8)) } }
            liste
        }
    }

    // [Durchbrueche 0.70]
    // Curated content (assets/durchbrueche/inhalt.json), read once.
    private var durchbruecheInhaltStand: app.tryfolio.engine.Durchbrueche.Inhalt? = null
    fun knownBreakthroughContent(): app.tryfolio.engine.Durchbrueche.Inhalt? = durchbruecheInhaltStand

    suspend fun breakthroughContent(): app.tryfolio.engine.Durchbrueche.Inhalt? {
        durchbruecheInhaltStand?.let { return it }
        val x = withContext(Dispatchers.Default) {
            runCatching { app.tryfolio.engine.Durchbrueche.parseContent(app.tryfolio.market.Daten.text(app.tryfolio.engine.Durchbrueche.INHALT_DATEI)) }.getOrNull()
        }
        if (x != null) durchbruecheInhaltStand = x
        return x
    }

    // Daily prices of the funds of an opened topic, cached for five minutes; missing values are missing.
    suspend fun breakthroughQuotes(symbole: List<String>, nurSammel: Boolean = false): Map<String, Quote> = runCatching { market.rawQuotes(symbole, nurSammel = nurSammel) }
        .onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyMap())
    // [Engpaesse]
    // Transits at the chokepoints of maritime trade (IMF PortWatch, stored for one day), ENSO (NOAA, one week) and
    // headlines per chokepoint (Google News, one hour). Fetched only once the layer or the box is visible;
    // without network or on errors the last state.
    private val engpassOrdner by lazy { java.io.File(store.ordner, "risiken").apply { mkdirs() } }

    // Stored state without network (for the first display)
    suspend fun storedChokepoints(): app.tryfolio.engine.Engpaesse.Uebersicht? = withContext(Dispatchers.IO) {
        runCatching {
            app.tryfolio.engine.Laenderrisiken.readFrom(
                app.tryfolio.engine.Engpaesse.Uebersicht.serializer(),
                app.tryfolio.plattform.SichereDatei(java.io.File(engpassOrdner, "engpass-uebersicht.json")).readFrom().toString(Charsets.UTF_8),
            )
        }.getOrNull()
    }

    // Two fetches: the last days of all chokepoints, then the previous-year window around their latest day. If the
    // previous year is missing (the service limits fetches), the state stays without comparison and is retried after 30 minutes.
    suspend fun chokepointOverview(): app.tryfolio.engine.Engpaesse.Uebersicht? = risikoLocks.getOrPut("engpass-uebersicht") { kotlinx.coroutines.sync.Mutex() }.withLock {
        val e = app.tryfolio.engine.Engpaesse
        val jetzt = System.currentTimeMillis()
        val alt = storedChokepoints()
        if (alt != null && jetzt >= alt.abgerufen && jetzt - alt.abgerufen < e.GUELTIG_MS) return@withLock alt
        if (jetzt - (risikoFehlerAm["engpass-uebersicht"] ?: 0L) < 1_800_000L) return@withLock alt
        suspend fun fetchOrGet(adresse: String) = runCatching { stimmungNetz.buildRequest(adresse, max = 3_000_000).takeIf { it.ok }?.text }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            ?.let { t -> withContext(Dispatchers.Default) { e.readFrom(t) } }
        val neu = fetchOrGet(e.latestUrl(java.time.LocalDate.now(java.time.ZoneOffset.UTC)))
        val letzter = neu?.maxOfOrNull { it.tag.t }
        val vorjahr = if (letzter != null) fetchOrGet(e.previousYearUrl(letzter)) else null
        val stand = neu?.let { n -> withContext(Dispatchers.Default) { e.overviewOf(n, vorjahr, if (vorjahr == null) jetzt - e.GUELTIG_MS + 1_800_000L else jetzt) } }
        if (stand == null) { risikoFehlerAm["engpass-uebersicht"] = jetzt; return@withLock alt }
        if (vorjahr == null && alt != null && alt.lage.values.any { it.vn != null }) { risikoFehlerAm["engpass-uebersicht"] = jetzt; return@withLock alt }
        withContext(Dispatchers.IO) {
            runCatching {
                app.tryfolio.plattform.SichereDatei(java.io.File(engpassOrdner, "engpass-uebersicht.json"))
                    .writeOut(app.tryfolio.engine.Laenderrisiken.writeOut(app.tryfolio.engine.Engpaesse.Uebersicht.serializer(), stand).toByteArray(Charsets.UTF_8))
            }
        }
        stand
    }

    // One year of transits of one chokepoint
    suspend fun chokepointHistory(id: String): app.tryfolio.engine.Engpaesse.Verlauf? = fetchRiskDataset(
        "engpass-$id".replace(Regex("[^A-Za-z0-9-]"), "_"), app.tryfolio.engine.Engpaesse.GUELTIG_MS,
        app.tryfolio.engine.Engpaesse.historyUrl(id, java.time.LocalDate.now(java.time.ZoneOffset.UTC)), 2_000_000,
        app.tryfolio.engine.Engpaesse.Verlauf.serializer(), fehlerPauseMs = 1_800_000L,
    ) { t, jetzt -> app.tryfolio.engine.Engpaesse.readFrom(t)?.let { app.tryfolio.engine.Engpaesse.historyOf(it, id, jetzt) } }

    suspend fun ensoStatus() = fetchRiskDataset(
        "enso-status", app.tryfolio.engine.Enso.GUELTIG_MS, app.tryfolio.engine.Enso.ADRESSE_STATUS, 1_000_000,
        app.tryfolio.engine.Enso.Status.serializer(), lesen = app.tryfolio.engine.Enso::parseEnsoStatus,
    )

    // [0.84] One climate series (NAO, AO, PDO, drought, Kaub water level ...), one file per source risiken/klima-<Schluessel>.json
    suspend fun climateSeries(q: app.tryfolio.engine.Klima084.Quelle): app.tryfolio.engine.Klima084.Reihe? = fetchRiskDataset(
        "klima-" + q.schluessel, q.gueltigMs, q.adresse(java.time.LocalDate.now(java.time.ZoneOffset.UTC)), q.max,
        app.tryfolio.engine.Klima084.Reihe.serializer(), lesen = q.lesen,
    )

    // All climate series at the same time, each with its own error tolerance (a missing source is only missing in the card)
    suspend fun allClimateSeries(): Map<String, app.tryfolio.engine.Klima084.Reihe> = kotlinx.coroutines.coroutineScope {
        // Per server in succession (polite), different servers at the same time
        val je = app.tryfolio.engine.Klima084.QUELLEN.groupBy { it.adresse(java.time.LocalDate.now(java.time.ZoneOffset.UTC)).substringAfter("://").substringBefore('/') }
        je.values.map { gruppe ->
            async { gruppe.mapNotNull { q -> runCatching { climateSeries(q) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { q.schluessel to it } } }
        }.awaitAll().flatten().toMap()
    }

    suspend fun ensoIndex() = fetchRiskDataset(
        "enso-index", app.tryfolio.engine.Enso.GUELTIG_MS, app.tryfolio.engine.Enso.ADRESSE_INDEX, 1_000_000,
        app.tryfolio.engine.Enso.Index.serializer(), lesen = app.tryfolio.engine.Enso::parseEnsoIndex,
    )

    // Tension areas: density of reporting per region (GDELT), stored for six hours. GDELT allows one request per five
    // seconds, so the fetches run in succession; the UI calls up the areas one after another and shows each one
    // as soon as it is there.
    private val gdeltSperre = kotlinx.coroutines.sync.Mutex()
    @Volatile private var gdeltLetzter = 0L

    // Stored value of a tension area without a fetch; null if none is there or older than two days
    fun storedTension(id: String): app.tryfolio.engine.Spannungen.Wert? {
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(engpassOrdner, "spannung-$id.json"))
        val w = runCatching { app.tryfolio.engine.Laenderrisiken.readFrom(app.tryfolio.engine.Spannungen.Wert.serializer(), datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() ?: return null
        return w.takeIf { System.currentTimeMillis() - it.abgerufen < 2 * 86_400_000L }
    }

    suspend fun tensionValue(g: app.tryfolio.engine.Spannungen.Gebiet): app.tryfolio.engine.Spannungen.Wert? = gdeltSperre.withLock {
        val sp = app.tryfolio.engine.Spannungen
        val name = "spannung-" + g.id
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(engpassOrdner, "$name.json"))
        val jetzt = System.currentTimeMillis()
        val alt = withContext(Dispatchers.IO) {
            runCatching { app.tryfolio.engine.Laenderrisiken.readFrom(app.tryfolio.engine.Spannungen.Wert.serializer(), datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        }
        if (alt != null && jetzt >= alt.abgerufen && jetzt - alt.abgerufen < sp.GUELTIG_MS) return@withLock alt
        if (jetzt - (risikoFehlerAm[name] ?: 0L) < 900_000L) return@withLock alt
        val warte = sp.ABSTAND_MS - (System.currentTimeMillis() - gdeltLetzter)
        if (warte > 0) kotlinx.coroutines.delay(warte)
        val text = runCatching { stimmungNetz.buildRequest(sp.addressFrom(g), max = 1_000_000).takeIf { it.ok }?.text }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        gdeltLetzter = System.currentTimeMillis()
        val neu = text?.let { t -> withContext(Dispatchers.Default) { sp.readFrom(t)?.let { sp.assess(g.id, it, jetzt) } } }
        if (neu == null) { risikoFehlerAm[name] = jetzt; return@withLock alt }
        withContext(Dispatchers.IO) {
            runCatching { datei.writeOut(app.tryfolio.engine.Laenderrisiken.writeOut(app.tryfolio.engine.Spannungen.Wert.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        }
        neu
    }

    // Tone of the reports about a company (GDELT, mode timelinetone): stored for six hours, in succession with the same
    // five-second spacing as the tension areas. One fetch per company; on errors the old state applies.
    suspend fun companyTone(symbol: String, suche: String): app.tryfolio.engine.Ton.Wert? = gdeltSperre.withLock {
        val t = app.tryfolio.engine.Ton
        val name = "ton-" + symbol.replace(Regex("[^A-Za-z0-9_]"), "_")
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(engpassOrdner, "$name.json"))
        val jetzt = System.currentTimeMillis()
        val alt = withContext(Dispatchers.IO) {
            runCatching { app.tryfolio.engine.Laenderrisiken.readFrom(app.tryfolio.engine.Ton.Wert.serializer(), datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()
        }
        if (alt != null && jetzt >= alt.abgerufen && jetzt - alt.abgerufen < t.GUELTIG_MS) return@withLock alt
        if (jetzt - (risikoFehlerAm[name] ?: 0L) < 900_000L) return@withLock alt
        val warte = app.tryfolio.engine.Spannungen.ABSTAND_MS - (System.currentTimeMillis() - gdeltLetzter)
        if (warte > 0) kotlinx.coroutines.delay(warte)
        val text = runCatching { stimmungNetz.buildRequest(t.addressFrom(suche), max = 1_000_000).takeIf { it.ok }?.text }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        gdeltLetzter = System.currentTimeMillis()
        val tage = text?.let { x -> withContext(Dispatchers.Default) { t.readFrom(x) } }
        val neu = tage?.takeIf { it.size >= t.MIND_DAVOR + t.MIND_NEU }?.let { t.valueFor(it, jetzt) }
        if (neu == null) { risikoFehlerAm[name] = jetzt; return@withLock alt }
        withContext(Dispatchers.IO) {
            runCatching { datei.writeOut(app.tryfolio.engine.Laenderrisiken.writeOut(app.tryfolio.engine.Ton.Wert.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        }
        neu
    }

    // Headlines on a chokepoint: Google News search in the app language, stored for one hour, only title, link, time
    // and publisher.
    suspend fun chokepointNews(id: String, begriff: String, deutschAbruf: Boolean? = null): List<app.tryfolio.engine.LaenderZusatz.Meldung> {
        val lm = app.tryfolio.engine.LaenderZusatz
        val jetzt = System.currentTimeMillis()
        val deutsch = deutschAbruf ?: (settingsFlow.value.sprache.code == "de")
        val schluessel = "engpass${id}_${if (deutsch) "de" else "en"}"
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, schluessel.replace(Regex("[^A-Za-z0-9_]"), "_") + ".json"))
        val alt = withContext(Dispatchers.IO) { runCatching { lm.parseCountryNews(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        if (alt != null && lm.validated(alt.abgerufen, jetzt, 3_600_000L)) return alt.liste
        if (jetzt - (mehrFehlerAm[schluessel] ?: 0L) < 600_000L) return alt?.liste.orEmpty()
        val text = runCatching {
            stimmungNetz.buildRequest(app.tryfolio.market.Rss.googleNewsSearchUrl(begriff, deutsch), max = 2_000_000).takeIf { it.ok }?.text
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        val neu = text?.let { t ->
            withContext(Dispatchers.Default) {
                lm.latestNews(app.tryfolio.market.Rss.readFrom(t, "Google News", app.tryfolio.market.Rss.Kategorie.KONJUNKTUR, google = true).map {
                    app.tryfolio.engine.LaenderZusatz.Meldung(it.titel, it.link, it.zeit, it.herausgeber)
                })
            }
        }
        if (neu == null || neu.isEmpty()) { if (!app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) mehrFehlerAm[schluessel] = jetzt; return alt?.liste.orEmpty() }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(lm.serializeCountryNews(app.tryfolio.engine.LaenderZusatz.Meldungen(jetzt, neu)).toByteArray(Charsets.UTF_8)) } }
        return neu
    }

    // Current news on a topic of the situation view or a conflict (ThemaNachrichten): as with the breakthroughs the Google
    // News search with a time window, stored for one hour (chokepointNews); in a German UI additionally the English search.
    // At most six, newest first. Empty if nothing came and nothing is stored.
    suspend fun topicNews(kennung: String, de: String, en: String): List<app.tryfolio.engine.LaenderZusatz.Meldung> {
        val deutsch = settingsFlow.value.sprache.code == "de"
        val id = app.tryfolio.engine.ThemaNachrichten.widgetPrefs(kennung)
        val deutsche = if (deutsch) chokepointNews(id, de, true) else emptyList()
        // Same search in both languages (conflicts without a title in the other language): only one fetch
        val englische = if (deutsch && de == en) emptyList() else chokepointNews(id, en, false)
        return app.tryfolio.engine.LaenderZusatz.latestNews(deutsche + englische, 6)
    }

    // Older headlines of one kind (figures, analyst, takeover, capital measure) up to 30 days back: Google News search
    // for the keywords of the kind in four time slices, stored for one hour, without network the last state.
    suspend fun newsArchive(art: app.tryfolio.engine.NachrichtArt.Art): List<Rss.Eintrag> {
        val nl = app.tryfolio.engine.NachrichtenListe
        val lm = app.tryfolio.engine.LaenderZusatz
        val jetzt = System.currentTimeMillis()
        val deutsch = settingsFlow.value.sprache.code == "de"
        val schluessel = "archiv${art.name}_${if (deutsch) "de" else "en"}"
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, schluessel.replace(Regex("[^A-Za-z_]"), "_") + ".json"))
        val alt = withContext(Dispatchers.IO) { runCatching { lm.parseCountryNews(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        if (alt != null && lm.validated(alt.abgerufen, jetzt, 3_600_000L)) return nl.archiveEntries(alt.liste, art, jetzt)
        if (jetzt - (mehrFehlerAm[schluessel] ?: 0L) < 600_000L) return alt?.let { nl.archiveEntries(it.liste, art, jetzt) }.orEmpty()
        val gelesen = ArrayList<app.tryfolio.engine.LaenderZusatz.Meldung>()
        for (adresse in nl.archiveUrls(art, deutsch, java.time.LocalDate.now())) {
            val text = runCatching { stimmungNetz.buildRequest(adresse, max = 2_000_000).takeIf { it.ok }?.text }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: continue
            withContext(Dispatchers.Default) {
                Rss.readFrom(text, "Google News", Rss.Kategorie.UNTERNEHMEN, google = true).forEach { gelesen += nl.toCountryNews(it) }
            }
            kotlinx.coroutines.delay(300)
        }
        val liste = nl.archiveEntries(gelesen, art, jetzt)
        if (liste.isEmpty()) { if (!app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) mehrFehlerAm[schluessel] = jetzt; return alt?.let { nl.archiveEntries(it.liste, art, jetzt) }.orEmpty() }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(lm.serializeCountryNews(app.tryfolio.engine.LaenderZusatz.Meldungen(jetzt, liste.map { nl.toCountryNews(it) })).toByteArray(Charsets.UTF_8)) } }
        return liste
    }

    // Latest report on an IPO: Google News search for company name and IPO in the app language, only
    // headlines that name the company; stored for one hour, without network the last state. null without a hit.
    suspend fun ipoReportItem(name: String): app.tryfolio.engine.LaenderZusatz.Meldung? {
        val iu = app.tryfolio.engine.IpoUebersicht
        val lm = app.tryfolio.engine.LaenderZusatz
        val kern = iu.companyCore(name)
        if (kern.length < 3) return null
        val jetzt = System.currentTimeMillis()
        val deutsch = settingsFlow.value.sprache.code == "de"
        val schluessel = "ipobericht_" + kern.lowercase().replace(Regex("[^a-z0-9]"), "_") + "_" + kern.lowercase().hashCode().toUInt() + "_" + (if (deutsch) "de" else "en")
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(mehrOrdner, schluessel + ".json"))
        val alt = withContext(Dispatchers.IO) { runCatching { lm.parseCountryNews(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
        if (alt != null && lm.validated(alt.abgerufen, jetzt, iu.BERICHT_HALTBAR_MS)) return iu.newestRows(alt.liste, name)
        if (jetzt - (mehrFehlerAm[schluessel] ?: 0L) < 600_000L) return alt?.let { iu.newestRows(it.liste, name) }
        val text = runCatching {
            stimmungNetz.buildRequest(Rss.googleNewsSearchUrl(iu.nameSearchText(name), deutsch), max = 2_000_000).takeIf { it.ok }?.text
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        if (text == null) { if (!app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) mehrFehlerAm[schluessel] = jetzt; return alt?.let { iu.newestRows(it.liste, name) } }
        val liste = withContext(Dispatchers.Default) {
            Rss.readFrom(text, "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)
                .map { app.tryfolio.engine.LaenderZusatz.Meldung(it.titel, it.link, it.zeit, it.herausgeber) }
                .filter { iu.doesNameMatch(it.titel, name) }
                .sortedByDescending { it.zeit }.take(10)
        }
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(lm.serializeCountryNews(app.tryfolio.engine.LaenderZusatz.Meldungen(jetzt, liste)).toByteArray(Charsets.UTF_8)) } }
        return iu.newestRows(liste, name)
    }


    // News per security from the portfolio (those of the security page, Yahoo and Google), the 20 largest positions without
    // derivatives, stored for 30 minutes. At most four fetches at once, so two securities per group.
    suspend fun portfolioNews(): List<Rss.Eintrag> {
        val positionen = account.value.positions.filter { !it.isDerivative && !it.isKnockedOut }.sortedByDescending { it.invested }.take(20)
        return stocksNews(positionen.map { it.symbol to it.name })
    }

    // News per security of a watchlist as for the portfolio: the 20 securities with the largest market capitalization (without a figure in list order)
    suspend fun watchlistNews(symbole: List<String>): List<Rss.Eintrag> {
        val kurse = quotes.value
        val auswahl = symbole.withIndex().sortedWith(compareByDescending<IndexedValue<String>> { kurse[it.value]?.marketCap ?: 0.0 }.thenBy { it.index })
            .take(20).map { it.value }
        return stocksNews(auswahl.map { it to (kurse[it]?.name.orEmpty()) })
    }

    private val werteNewsCaches = ConcurrentHashMap<String, Pair<Long, List<Rss.Eintrag>>>()

    private suspend fun stocksNews(werte: List<Pair<String, String>>): List<Rss.Eintrag> {
        if (werte.isEmpty()) return emptyList()
        val sprache = settingsFlow.value.sprache.code
        val schluessel = werte.joinToString("|") { it.first } + "|" + sprache
        val jetzt = System.currentTimeMillis()
        werteNewsCaches[schluessel]?.takeIf { jetzt - it.first < 30 * 60_000L }?.let { return it.second }
        val alle = werte.chunked(app.tryfolio.engine.WertNachrichten.symbolsPerGroup()).flatMap { gruppe ->
            coroutineScope {
                gruppe.map { p -> async { runCatching { newsFor(p.first, newsSearchName(p.first, p.second)) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
            }
        }
        val liste = alle.map { app.tryfolio.engine.WertNachrichten.entryFor(it) }
        if (liste.isNotEmpty()) {
            if (werteNewsCaches.size >= 12) werteNewsCaches.keys.firstOrNull()?.let { werteNewsCaches.remove(it) }
            werteNewsCaches[schluessel] = jetzt to liste
        }
        return liste
    }

    private var redditCache: Pair<Long, List<MarketApi.Erwaehnung>>? = null
    private var branchenCache: Pair<Long, Map<String, List<Candle>>>? = null

    private val redditCaches = ConcurrentHashMap<String, Pair<Long, List<MarketApi.Erwaehnung>>>()

    fun isRedditActive(s: app.tryfolio.data.Settings = settingsFlow.value): Boolean = s.keyRedditId.isNotBlank()

    private val redditBeitragCache = ConcurrentHashMap<String, Pair<Long, List<app.tryfolio.engine.RedditAuswertung.Beitrag>>>()

    // Whether the search for a security reached its upper limit (then older posts are missing), per security.
    private val redditBeitragGekappt = ConcurrentHashMap<String, Boolean>()
    fun areRedditPostsCapped(symbol: String): Boolean = redditBeitragGekappt[symbol] == true

    // Arctic Shift: Reddit archive without a key, fallback for the row „Reddit-Beitraege“ when no own access is entered.
    private val arctic: app.tryfolio.market.ArcticShiftApi by lazy { app.tryfolio.market.ArcticShiftApi(MarketApi(), news.kontingent) }

    // Latest Reddit posts on a security: search for symbol and name in the
    // German and some English stock-market subreddits over the last month, cached for 15 minutes. With own
    // Reddit access via its interface, otherwise via Arctic Shift (one fetch per subreddit, cached
    // for 30 minutes). null without a response.
    suspend fun redditPosts(symbol: String, name: String): List<app.tryfolio.engine.RedditAuswertung.Beitrag>? {
        val s = settingsFlow.value
        val now = System.currentTimeMillis()
        val ra = app.tryfolio.engine.RedditAuswertung
        // Only posts that name the security; the search also finds partial words
        val k = app.tryfolio.engine.RedditAuswertung.Sucher(app.tryfolio.engine.RedditAuswertung.Kandidat(symbol, name))
        if (!isRedditActive(s)) {
            val schluessel = "$symbol|arctic"
            redditBeitragCache[schluessel]?.takeIf { now - it.first < 30 * 60_000L }?.let { return it.second }
            val erg = arctic.suche(ra.DEUTSCHE_SUBS + ra.ENGLISCHE_SUBS, app.tryfolio.market.ArcticShiftApi.searchQuery(symbol, name))
                ?: return redditBeitragCache[schluessel]?.second
            val liste = withContext(Dispatchers.Default) { erg.beitraege.filter { k.isFoundIn(it.titel + "\n" + it.text) }.distinctBy { it.id }.sortedByDescending { it.zeit } }
            redditBeitragGekappt[symbol] = erg.gekappt
            redditBeitragCache[schluessel] = now to liste
            return liste
        }
        redditBeitragCache[symbol]?.takeIf { now - it.first < 15 * 60_000L }?.let { return it.second }
        val url = app.tryfolio.market.RedditApi.searchUrl(ra.DEUTSCHE_SUBS + ra.ENGLISCHE_SUBS, app.tryfolio.market.RedditApi.searchQuery(symbol, name))
        val roh = reddit.listOfItems(url, s.keyRedditId, s.keyRedditSecret) ?: return redditBeitragCache[symbol]?.second
        val liste = withContext(Dispatchers.Default) { roh.filter { k.isFoundIn(it.titel + "\n" + it.text) }.sortedByDescending { it.zeit } }
        redditBeitragGekappt[symbol] = roh.size >= 50
        redditBeitragCache[symbol] = now to liste
        return liste
    }

    // Most recently read posts of the German subreddits.
    @Volatile private var redditDeutschBeitraege: List<app.tryfolio.engine.RedditAuswertung.Beitrag> = emptyList()

    // All sentiment barometers; null where the source does not respond.
    // aktien: own fear-greed index (5.94); cnn: Fear & Greed by CNN.
    data class Stimmungen(
        val aktien: app.tryfolio.engine.Stimmungsbarometer.Barometer?,
        val krypto: app.tryfolio.engine.Stimmungsbarometer.Barometer?,
        val wsb: app.tryfolio.engine.Stimmungsbarometer.RedditBarometer?,
        // Worries on Wikipedia (since 5.92).
        val sorgen: app.tryfolio.engine.Stimmungsbarometer.Barometer? = null,
        // Volatility of the VIX compared with the last year (since 5.93).
        val vix: app.tryfolio.engine.Stimmungsbarometer.Barometer? = null,
        // Safe havens: stocks against government bonds (since 5.93).
        val sicher: app.tryfolio.engine.Stimmungsbarometer.Barometer? = null,
        val cnn: app.tryfolio.engine.Stimmungsbarometer.Barometer? = null,
        // AAII survey among US private investors.
        val aaii: app.tryfolio.engine.Stimmungsbarometer.AaiiBarometer? = null,
    ) {
        // For widget and bubbles: CNN, otherwise the own index
        val aktienBarometer get() = cnn ?: aktien
    }

    private val stimmungNetz by lazy { MarketApi() }

    // Whole Wikipedia article as text for the expanded Informationen section of the security page (market/WikiArtikel.kt)
    // [0.88] If the German article is missing or too short (LEER), the English one comes: title via the language link, otherwise the same title.
    // Without a response (network, 403, 429) no fallback. Artikel.sprache says which language was read.
    suspend fun fetchWikiSummary(sprache: String, titel: String): app.tryfolio.market.WikiArtikel.Ergebnis {
        val W = app.tryfolio.market.WikiArtikel
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        val gesperrt = { app.tryfolio.market.AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE) }
        val holen: suspend (String) -> app.tryfolio.market.MarketApi.Antwort = { stimmungNetz.buildRequest(it, max = 3_000_000) }
        val erst = W.loadFrom(sprache, titel, enc, gesperrt, holen)
        if (sprache != "de" || erst.artikel != null || erst.fehler != app.tryfolio.market.WikiArtikel.Fehler.LEER || gesperrt()) return erst
        val link = holen(W.englishTitleUrl("de", titel, enc))
        if (link.code == 429 || link.code == 403) return erst
        val enTitel = (if (link.ok) W.parseEnglishTitle(link.text.orEmpty()) else null) ?: titel
        val en = W.loadFrom("en", enTitel, enc, gesperrt, holen)
        return if (en.artikel != null) en else erst
    }

    // Early signals from public data (5.92): oil and gas stocks, initial jobless claims, air passengers, drought, with own
    // key the EU gas storage. Loads only the sources of the requested keys.
    private val fruehNetz by lazy { app.tryfolio.market.FruehSignale(stimmungNetz) }
    suspend fun earlySignals(schluessel: Collection<String>, neu: Boolean = false): Map<String, app.tryfolio.engine.Fruehindikatoren.Signal> =
        fruehNetz.signalsOf(schluessel, settingsFlow.value.keyAgsi, neu)

    // Whether the early signals are already priced in (5.92), per key; getreide: symbol for the drought.
    suspend fun earlyPricedIn(schluessel: Collection<String>, getreide: String? = null, neu: Boolean = false): Map<String, app.tryfolio.engine.Fruehindikatoren.ImPreis> =
        fruehNetz.pricedInSignals(schluessel, settingsFlow.value.keyAgsi, getreide, neu)

    // Electricity in Europe: day-ahead prices per country with the own ENTSO-E token (without a token from Energy-Charts, where free),
    // generation and consumption in Germany from SMARD without a key. Both are kept as last fetched in the folder "strom" (market/StromAbruf.kt).
    private val stromNetz by lazy { app.tryfolio.market.StromAbruf(stimmungNetz, java.io.File(store.ordner, "strom"), kontingent) }
    fun savedPowerPrices(a2: String) = stromNetz.storedPowerPrices(a2, ec = !app.tryfolio.engine.StromMarkt.isTokenValid(settingsFlow.value.keyEntsoe))
    fun storedPowerGeneration() = stromNetz.storedGeneration()
    suspend fun powerPrices(a2: String, neu: Boolean = false) = stromNetz.pricesFor(a2, settingsFlow.value.keyEntsoe, neu)
    suspend fun electricityGeneration(neu: Boolean = false) = stromNetz.powerGeneration(neu)

    @Volatile private var stimmungCache: Pair<Long, Stimmungen>? = null
    // Shared VIX history for marketMoods() and earlyWarning(), so that both always show the same state
    @Volatile private var vixVerlaufCache: Pair<Long, List<Pair<Long, Double>>>? = null

    // Fear & Greed by CNN and own fear-greed index (stocks), alternative.me (crypto), AAII survey, the sentiment on
    // r/wallstreetbets (Tradestie), safe havens and volatility; cached for 30 minutes. A service that does not
    // respond keeps its last value.
    suspend fun marketMoods(neu: Boolean = false): Stimmungen {
        val now = System.currentTimeMillis()
        stimmungCache?.takeIf { !neu && now - it.first < 30 * 60_000L }?.let { return it.second }
        val sb = app.tryfolio.engine.Stimmungsbarometer
        val alt = stimmungCache?.second
        val s = coroutineScope {
            // Prices for index, safe havens and volatility in one fetch (Yahoo), plus the financial stress from FRED
            val kurse = async {
                runCatching { market.closingPrices(listOf("^GSPC", "IEF", "^VIX", "RSP", "SPY"), "2y") }.getOrDefault(emptyMap())
                    .mapValues { (_, l) -> l.map { it.t to it.close } }
            }
            val stress = async {
                runCatching {
                    val adresse = app.tryfolio.engine.Fruehwarnung.stressUrl(java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusYears(2))
                    app.tryfolio.market.FredAbruf.geteilt(adresse) { stimmungNetz.buildRequest(adresse, mapOf("Accept" to "text/csv")) }
                        .takeIf { it.ok }?.text?.let(app.tryfolio.engine.Fruehindikatoren::parseFredSeries)?.map { (tag, w) -> tag * 86_400_000L to w }
                }.getOrNull().orEmpty()
            }
            val aktien = async {
                val k = kurse.await()
                val g = k["^GSPC"].orEmpty()
                sb.fearGreed(mapOf(
                    "momentum" to sb.rankSeries(sb.distanceToAverageSeries(g), gier = true),
                    "breite" to sb.rankSeries(sb.leadSeries(k["RSP"].orEmpty(), k["SPY"].orEmpty()), gier = true),
                    "vix" to sb.rankSeries(k["^VIX"].orEmpty(), gier = false),
                    "stress" to sb.rankSeries(stress.await(), gier = false, fenster = 52, mindestens = 52),
                    "sicher" to sb.rankSeries(sb.leadSeries(g, k["IEF"].orEmpty()), gier = true),
                ))
            }
            // CNN without Referer; if the interface delivers nothing this way, the value stays empty
            val cnn = async {
                stimmungNetz.buildRequest(sb.CNN, mapOf("User-Agent" to MarketApi.BROWSER_UA)).text?.let(sb::parseCnn)
            }
            val aaii = async {
                val frisch = stimmungNetz.buildRequest(app.tryfolio.engine.Fruehwarnung.AAII, mapOf("Accept" to "text/html")).text
                    ?.let { app.tryfolio.engine.Fruehwarnung.parseAaiiSurvey(it, now) }.orEmpty()
                // If the page does not respond, the remembered state of the last weeks applies (up to 28 days old)
                if (frisch.isNotEmpty()) { AaiiSpeicher.writeOut(store.ordner, frisch); sb.aaiiBarometer(frisch) }
                else sb.aaiiBarometer(AaiiSpeicher.readFrom(store.ordner, now))
            }
            val krypto = async { stimmungNetz.buildRequest(sb.cryptoMoodUrl(app.tryfolio.engine.KryptoArchiv.fetchLimit(now))).text?.let(sb::parseCryptoMood) }
            val wsb = async {
                // Today and the days before (0.84), with 2 s spacing; a day without a response is simply missing
                val heute = Math.floorDiv(now, 86_400_000L)
                val tage = ArrayList<List<app.tryfolio.engine.Stimmungsbarometer.WsbWert>>()
                for (i in 0 until sb.WSB_TAGE) {
                    if (i > 0) kotlinx.coroutines.delay(2_000)
                    stimmungNetz.buildRequest(sb.wsbUrl(heute - i)).text?.let(sb::parseWsb)?.let { tage += it }
                }
                if (tage.isEmpty()) return@async null
                val roh = sb.mergeWsbDays(tage)
                // Words out, share classes of a company combined (5.94)
                val werte = sb.cleanedWsb(roh) { t -> app.tryfolio.market.Symbols.find(t)?.name }
                // Prices of the most discussed securities for the change over five trading days (since 5.93), since 5.94 for
                // all securities that can appear in the three lists
                val gezeigt = werte.take(25).map { it.ticker }
                // Range "1mo" as for the heatmap; schlusskurse omits securities without a response individually; one query takes at most 20 securities
                val kurse = if (gezeigt.isEmpty()) emptyMap() else runCatching {
                    val alle = HashMap<String, List<app.tryfolio.data.Candle>>()
                    for (gruppe in gezeigt.chunked(20)) alle.putAll(market.closingPrices(gruppe, "1mo"))
                    alle
                }.getOrDefault(emptyMap())
                // Keys in upper case like the tickers from parseWsb
                val aenderungen = kurse.mapNotNull { (t, l) -> sb.changeOf(l.map { it.t to it.close })?.let { t.uppercase() to it } }.toMap()
                sb.wsbMood(werte, aenderungen, tage.size, now)
            }
            // Safe havens: S&P 500 against US government bonds (IEF) from Yahoo (since 5.93)
            val sicher = async { kurse.await().let { k -> sb.safeHavenBarometer(k["^GSPC"].orEmpty(), k["IEF"].orEmpty()) } }
            // Volatility barometer from Yahoo's VIX (since 5.93); take over the same state into fruehwarnCache
            val vix = async {
                kurse.await()["^VIX"]?.takeIf { it.isNotEmpty() }?.let { vixReihe ->
                    vixVerlaufCache = now to vixReihe
                    val fw = app.tryfolio.engine.Fruehwarnung
                    fw.vixSignal(vixReihe)?.let { neuVix ->
                        fruehwarnCache?.let { (t, l) -> fruehwarnCache = t to (l.filterNot { it.schluessel == fw.VIX } + neuVix) }
                    }
                    sb.vixBarometer(vixReihe)
                }
            }
            Stimmungen(
                runCatching { aktien.await() }.getOrNull() ?: alt?.aktien,
                runCatching { krypto.await() }.getOrNull() ?: alt?.krypto,
                runCatching { wsb.await() }.getOrNull() ?: alt?.wsb,
                vix = runCatching { vix.await() }.getOrNull() ?: alt?.vix,
                sicher = runCatching { sicher.await() }.getOrNull() ?: alt?.sicher,
                cnn = runCatching { cnn.await() }.getOrNull() ?: alt?.cnn,
                aaii = runCatching { aaii.await() }.getOrNull() ?: alt?.aaii,
            )
        }
        if (s.aktien != null || s.krypto != null || s.wsb != null || s.vix != null || s.sicher != null || s.cnn != null || s.aaii != null) stimmungCache = now to s
        return s
    }

    @Volatile private var fruehwarnCache: Pair<Long, List<app.tryfolio.engine.Fruehwarnung.Zeichen>>? = null

    // Early warning signs: US yield curve from the US Treasury (this and the previous year), BLS unemployment
    // rate for the Sahm rule, VIX, VIX3M, S&P 500 and DAX from Yahoo; cached for six hours. Signs without
    // data are missing.
    @Volatile private var positionCache: Pair<Long, List<app.tryfolio.engine.Positionierung.Lage>>? = null

    // Fetches of individual positioning markets, valid for twelve hours and only for the same key set
    @Volatile private var positionTeilCache: Pair<Long, Pair<Set<String>, List<app.tryfolio.engine.Positionierung.Lage>>>? = null

    // Positioning of large speculators on the futures markets (CFTC, weekly), cached for twelve hours.
    // nur: if set, only these markets are needed; a fresh full set is filtered, otherwise a
    // separate cache fills, positionCache stays untouched.
    suspend fun positioningData(neu: Boolean = false, nur: Set<String>? = null): List<app.tryfolio.engine.Positionierung.Lage> {
        val now = System.currentTimeMillis()
        if (nur == null) {
            positionCache?.takeIf { !neu && now - it.first < 12 * 3_600_000L }?.let { return it.second }
        } else {
            positionCache?.takeIf { !neu && now - it.first < 12 * 3_600_000L }?.let { return it.second.filter { l -> l.schluessel in nur } }
            positionTeilCache?.takeIf { !neu && now - it.first < 12 * 3_600_000L && it.second.first == nur }?.let { return it.second.second }
        }
        // Since 0.78: archive from the data bundle and only the new weeks in one query (HistorieAbruf.kt)
        val liste = loadPositioning(nur)
        if (liste.isNotEmpty()) {
            if (nur == null) positionCache = now to liste
            else positionTeilCache = now to (nur to liste)
        }
        val alt = if (nur == null) positionCache?.second else positionTeilCache?.second?.second
        return liste.ifEmpty { alt.orEmpty() }
    }

    @Volatile private var phasenCache: Pair<Long, List<app.tryfolio.engine.Marktphase.Phase>>? = null

    // Bull or bear market of the major indices from ten years of daily closing prices, cached for six hours.
    suspend fun marketPhase(neu: Boolean = false): List<app.tryfolio.engine.Marktphase.Phase> {
        val now = System.currentTimeMillis()
        phasenCache?.takeIf { !neu && now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val symbole = app.tryfolio.engine.Marktphase.INDIZES.map { it.second }
        val kurse = runCatching { market.closingPrices(symbole, "10y") }.getOrDefault(emptyMap())
            .takeIf { it.size >= symbole.size / 2 } ?: runCatching { market.closingPrices(symbole, "5y") }.getOrDefault(emptyMap())
        val liste = app.tryfolio.engine.Marktphase.INDIZES.mapNotNull { (k, s) -> kurse[s]?.let { l -> app.tryfolio.engine.Marktphase.phase(k, l.map { it.t to it.close }) } }
        if (liste.isNotEmpty()) phasenCache = now to liste
        return liste.ifEmpty { phasenCache?.second.orEmpty() }
    }

    @Volatile private var branchenPhasenCache: Pair<Long, Map<String, List<app.tryfolio.engine.Marktphase.Phase>>>? = null

    // Bull or bear market of the sectors (since 0.84): per region from Branchenphase.REGIONEN (USA, Europe, Global, Japan,
    // Canada) one query with ten years of daily closing prices (fallback five years), cached for six hours.
    // The key of the result is Branchenphase.Region.schluessel.
    suspend fun sectorPhase(neu: Boolean = false): Map<String, List<app.tryfolio.engine.Marktphase.Phase>> {
        val now = System.currentTimeMillis()
        branchenPhasenCache?.takeIf { !neu && now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val bp = app.tryfolio.engine.Branchenphase
        suspend fun region(liste: List<app.tryfolio.engine.Branchenphase.Eintrag>): List<app.tryfolio.engine.Marktphase.Phase> {
            val symbole = liste.map { it.symbol }
            val kurse = runCatching { market.closingPrices(symbole, "10y") }.getOrDefault(emptyMap())
                .takeIf { it.size >= symbole.size / 2 } ?: runCatching { market.closingPrices(symbole, "5y") }.getOrDefault(emptyMap())
            return bp.phasesOf(liste, kurse.mapValues { (_, l) -> l.map { it.t to it.close } })
        }
        val neuErgebnis = LinkedHashMap<String, List<app.tryfolio.engine.Marktphase.Phase>>()
        for (r in bp.REGIONEN) neuErgebnis[r.schluessel] = region(r.liste)
        if (neuErgebnis.values.any { it.isNotEmpty() }) {
            branchenPhasenCache = now to neuErgebnis
            return neuErgebnis
        }
        return branchenPhasenCache?.second ?: neuErgebnis
    }

    // Early warning signs of the last fetch, without reloading
    fun knownEarlyWarnings(): List<app.tryfolio.engine.Fruehwarnung.Zeichen> = fruehwarnCache?.second.orEmpty()

    suspend fun earlyWarning(neu: Boolean = false): List<app.tryfolio.engine.Fruehwarnung.Zeichen> {
        val now = System.currentTimeMillis()
        val fw = app.tryfolio.engine.Fruehwarnung
        // FRED forbids caching: stress and high yield are fetched anew on every call, the cache
        // only keeps the signs of other sources
        fruehwarnCache?.takeIf { !neu && now - it.first < 6 * 3_600_000L }?.let { c ->
            val fred = fredWarningSigns(fw)
            return fw.ALLE.mapNotNull { s -> c.second.firstOrNull { it.schluessel == s } ?: fred.firstOrNull { it.schluessel == s } }
        }
        val jahr = fw.yearAndMonth(now).first
        val zeichen = coroutineScope {
            val kurve = async { treasurySeries(jahr, neu) }
            val arbeit = async {
                val ko = app.tryfolio.market.Abrufkontingent
                if (!kontingent.allowed(ko.BLS)) emptyList() else {
                    kontingent.bookEntry(ko.BLS)
                    stimmungNetz.buildRequest(fw.BLS).text?.let(fw::parseBls).orEmpty()
                }
            }
            val kurse = async { runCatching { market.closingPrices(listOf("^VIX", "^VIX3M", "^GSPC", "^GDAXI"), "2y") }.getOrDefault(emptyMap()) }
            val fredZeichen = async { fredWarningSigns(fw) }
            val k = kurse.await().mapValues { (_, l) -> l.map { it.t to it.close } }
            val vixReihe = (if (!neu) vixVerlaufCache?.takeIf { now - it.first < 30 * 60_000L }?.second else null)
                ?: k["^VIX"]?.takeIf { it.isNotEmpty() }?.also { reihe ->
                    vixVerlaufCache = now to reihe
                    app.tryfolio.engine.Stimmungsbarometer.vixBarometer(reihe)?.let { baro ->
                        stimmungCache?.let { (t, s) -> stimmungCache = t to s.copy(vix = baro) }
                    }
                }
            listOfNotNull(
                runCatching { fw.yieldCurveSignal(kurve.await()) }.getOrNull(),
                runCatching { fw.sahmSignal(arbeit.await())?.copy(abgerufen = now) }.getOrNull(),
                vixReihe?.let(fw::vixSignal),
                vixReihe?.let { v -> k["^VIX3M"]?.let { fw.vixStructureSignal(v, it) } },
                vixReihe?.let { v -> k["^GSPC"]?.let { fw.vixGapSignal(v, it) } },
                k["^GSPC"]?.let { fw.trend(fw.TREND_SP500, it) },
                k["^GDAXI"]?.let { fw.trend(fw.TREND_DAX, it) },
            ) + fredZeichen.await()
        }
        // What is missing this time stays from the last fetch
        val alt = fruehwarnCache?.second.orEmpty()
        val zusammen = fw.ALLE.mapNotNull { s -> zeichen.firstOrNull { it.schluessel == s } ?: alt.firstOrNull { it.schluessel == s } }
        if (zusammen.isNotEmpty()) fruehwarnCache = now to zusammen.filter { it.schluessel !in FRED_WARNZEICHEN }
        return zusammen
    }

    // Warning signs from FRED series (financial stress, high-yield spread): only for the duration of the call, never stored
    private val FRED_WARNZEICHEN = setOf(app.tryfolio.engine.Fruehwarnung.STRESS, app.tryfolio.engine.Fruehwarnung.HOCHZINS)

    private suspend fun fredWarningSigns(fw: app.tryfolio.engine.Fruehwarnung): List<app.tryfolio.engine.Fruehwarnung.Zeichen> = coroutineScope {
        val von = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusYears(2)
        suspend fun seriesOf(adresse: String): List<Pair<Long, Double>> = runCatching {
            app.tryfolio.market.FredAbruf.geteilt(adresse) { stimmungNetz.buildRequest(adresse, mapOf("Accept" to "text/csv")) }
                .takeIf { it.ok }?.text?.let(app.tryfolio.engine.Fruehindikatoren::parseFredSeries)?.map { (tag, w) -> tag * 86_400_000L to w }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull().orEmpty()
        val stress = async { seriesOf(fw.stressUrl(von)) }
        val hochzins = async { seriesOf(fw.highYieldUrl(von)) }
        // Spread per rating class (AAA, BBB, CCC) for the rows in the high-yield sign: only the last value, two weeks fetched
        val kredit = app.tryfolio.engine.KreditSpreads
        val ab = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(14)
        val zusatz = kredit.ZUSATZ.map { (_, id) -> id to async { kredit.lastValueOf(seriesOf(kredit.addressFrom(id, ab))) } }
        listOfNotNull(
            runCatching { fw.financialStressSignal(stress.await()) }.getOrNull(),
            runCatching {
                fw.highYieldSignal(hochzins.await())?.let { h ->
                    h.copy(zeilen = kredit.linesFor(h.wert, zusatz.mapNotNull { (id, d) -> d.await()?.let { id to it } }.toMap()))
                }
            }.getOrNull(),
        )
    }

    // ------------------------------------------------------------ 5.91 Market curves and price chart

    private val treasuryLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var treasuryCache: Pair<Long, List<String>>? = null

    // CSV of the US Treasury for this and the two previous years (the yield curve rule looks back
    // 18 months), shared for early warning signs and yield curve; cached for six hours.
    // [Speicher] The read series (rate spread per day) stays with the texts as long as these are valid: the Treasury allows it, and
    // every call of the early warning (globe, sentiment, review) otherwise reread three years of table line by line.
    @Volatile private var treasuryReiheMerk: Pair<List<String>, List<Pair<Long, Double>>>? = null

    private suspend fun treasurySeries(jahr: Int, neu: Boolean): List<Pair<Long, Double>> {
        val texte = treasuryTexts(jahr, neu)
        treasuryReiheMerk?.let { if (it.first === texte) return it.second }
        val reihe = withContext(Dispatchers.Default) { texte.flatMap(app.tryfolio.engine.Fruehwarnung::parseTreasuryCsv).sortedBy { it.first } }
        treasuryReiheMerk = texte to reihe
        return reihe
    }

    private suspend fun treasuryTexts(jahr: Int, neu: Boolean = false): List<String> = treasuryLock.withLock {
        val now = System.currentTimeMillis()
        treasuryCache?.takeIf { !neu && now - it.first < 6 * 3_600_000L }?.let { return@withLock it.second }
        val fw = app.tryfolio.engine.Fruehwarnung
        val texte = coroutineScope {
            listOf(jahr - 2, jahr - 1, jahr).map { j -> async { runCatching { stimmungNetz.buildRequest(fw.treasuryUrl(j), mapOf("Accept" to "text/csv")).takeIf { it.ok }?.text }.getOrNull() } }.awaitAll()
        }
        val voll = texte.filterNotNull()
        if (texte.all { it != null }) treasuryCache = now to voll
        // If the current year is missing, the last curve of the previous year would be "today's": then the last complete state applies. In the first
        // days of January the new year has no trading day yet, there the previous year's curve is correct.
        val laufendesFehlt = texte.last() == null && java.time.LocalDate.now(java.time.ZoneOffset.UTC).dayOfYear > 7
        if (laufendesFehlt || voll.isEmpty()) treasuryCache?.second.orEmpty() else voll
    }

    private val zinsDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "zinskurven.json")) }
    private val zinsLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var zinsCache: app.tryfolio.engine.Marktkurven.Zinskurven? = null
    @Volatile private var bundesbankVersuch = 0L
    @Volatile private var laenderVersuch = 0L
    // If a daily curve was missing in the last fetch (timeout at startup), it is asked for again after five minutes
    @Volatile private var laenderLuecke = false

    // Yield curves of the USA (the same query as the early warning signs) and of the euro area (ECB, one query for all
    // maturities over 400 days), each today, a month ago and a year ago. Fetched anew at most once a day;
    // if one side is missing, its last state stays and the next call tries again. If only the Bundesbank is missing,
    // it alone is fetched afterwards, at most once per hour.
    suspend fun yieldCurves(neu: Boolean = false): app.tryfolio.engine.Marktkurven.Zinskurven = zinsLock.withLock {
        val mk = app.tryfolio.engine.Marktkurven
        val alt = zinsCache ?: withContext(Dispatchers.IO) { runCatching { mk.readFrom(zinsDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() }
            ?.also { zinsCache = it }
        val now = System.currentTimeMillis()
        val frisch = if (!neu && alt != null && alt.usa != null && alt.euro != null && now - alt.abgerufen < 24 * 3_600_000L) alt else null
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        // Further countries (0.82): missing or too old curves, fetched afterwards at most once per hour; on a new day all of them
        val laenderAlt = alt?.laender.orEmpty()
        val fehlt = mk.TAEGLICH.filter { mk.isOutdated(laenderAlt[it], heute.toEpochDay(), mk.maxCurveAge(it, true)) }.toSet() +
            (if (app.tryfolio.engine.Anleihen.Aussteller.entries.any { !it.taeglich && mk.isOutdated(laenderAlt[it.code], heute.toEpochDay(), mk.ALTER_MONAT) }) setOf("MONAT") else emptySet())
        val laenderDran = now - laenderVersuch >= (if (laenderLuecke) 300_000L else 3_600_000L) && (frisch == null || fehlt.isNotEmpty())
        val bundesbankDran = frisch == null || (frisch.deutschland == null && now - bundesbankVersuch >= 3_600_000L)
        if (frisch != null && !bundesbankDran && !laenderDran) return@withLock frisch.also { zinsStand.value = it }
        if (bundesbankDran) bundesbankVersuch = now
        if (laenderDran) laenderVersuch = now
        val (usa, euro) = if (frisch != null) null to null else coroutineScope {
            val u = async { runCatching { treasuryTexts(heute.year, neu).let { t -> withContext(Dispatchers.Default) { mk.comparisonOf(t.flatMap(mk::treasuryCurves)) } } }.getOrNull() }
            val e = async {
                runCatching {
                    stimmungNetz.buildRequest(mk.ecbCurveUrl(heute.minusDays(400).toString()), mapOf("Accept" to "text/csv")).takeIf { it.ok }?.text
                        ?.let { t -> withContext(Dispatchers.Default) { mk.comparisonOf(mk.ecbCurves(t)) } }
                }.getOrNull()
            }
            u.await() to e.await()
        }
        // German government securities (5.94): statistics of the Deutsche Bundesbank, also 400 days
        val deutschland = if (!bundesbankDran) null else runCatching {
            stimmungNetz.buildRequest(mk.bundesbankUrl(heute.minusDays(400).toString()), mapOf("Accept" to "text/csv")).takeIf { it.ok }?.text
                ?.let { t -> withContext(Dispatchers.Default) { mk.comparisonOf(mk.bundesbankCurves(t)) } }
        }.getOrNull()
        val weitere = if (laenderDran) countryCurves(if (frisch == null) mk.TAEGLICH.toSet() + "MONAT" else fehlt, heute) else emptyMap()
        if (laenderDran) laenderLuecke = mk.TAEGLICH.any { it !in weitere && mk.isOutdated(laenderAlt[it], heute.toEpochDay(), mk.maxCurveAge(it, true)) }
        val z = app.tryfolio.engine.Marktkurven.Zinskurven(
            if (usa != null && euro != null) now else alt?.abgerufen ?: 0L, usa ?: alt?.usa, euro ?: alt?.euro, deutschland ?: alt?.deutschland,
            laenderAlt + weitere,
        )
        zinsCache = z
        zinsStand.value = z
        if (usa != null || euro != null || deutschland != null || weitere.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { zinsDatei.writeOut(mk.writeOut(z).toByteArray(Charsets.UTF_8)) } }
        z
    }

    // Curves of further countries (0.82), a separate fetch per source; what fails or is too old stays out (the old state stays).
    // codes: daily curves (GB, CA, JP, NO) and "MONAT" for the ECB monthly values of all other countries in one fetch.
    private suspend fun countryCurves(codes: Set<String>, heute: java.time.LocalDate): Map<String, app.tryfolio.engine.Marktkurven.Vergleich> = coroutineScope {
        val mk = app.tryfolio.engine.Marktkurven
        val ab = heute.minusDays(30)
        suspend fun getOrFetch(url: String, accept: String): String? = runCatching { stimmungNetz.buildRequest(url, mapOf("Accept" to accept)).takeIf { it.ok }?.text }.getOrNull()
        fun dayOf(code: String, wert: app.tryfolio.engine.Marktkurven.Vergleich?) =
            wert?.takeUnless { mk.isOutdated(it, heute.toEpochDay(), mk.maxCurveAge(code, true)) }?.let { code to it }
        val tage = listOf(
            "GB" to async { if ("GB" in codes) getOrFetch(mk.boeUrl(ab), "text/csv")?.let { t -> mk.todayComparison(mk.boeCurves(t)) } else null },
            "CA" to async { if ("CA" in codes) getOrFetch(mk.bocUrl(ab), "application/json")?.let { t -> mk.todayComparison(mk.bocCurves(t)) } else null },
            "JP" to async { if ("JP" in codes) getOrFetch(mk.JP_ADRESSE, "text/csv")?.let { t -> mk.todayComparison(mk.jpCurves(t)) } else null },
            "NO" to async { if ("NO" in codes) getOrFetch(mk.norgesBankUrl(ab), "text/csv")?.let { t -> mk.todayComparison(mk.norgesBankCurves(t)) } else null },
            "CH" to async { if ("CH" in codes) app.tryfolio.market.SnbZinskurveApi.loadFrom(stimmungNetz) else null },
        )
        val monat = async {
            if ("MONAT" !in codes) emptyMap() else getOrFetch(mk.EZB_MONAT_ADRESSE, "text/csv")?.let { t ->
                val l = app.tryfolio.engine.LaenderMarkt.parseEcbIndex(t)
                // Germany (10-year Bund, monthly value) is additionally under "DE": fallback if the Bundesbank curve is missing
                app.tryfolio.engine.Anleihen.Aussteller.entries.filter { !it.taeglich || it == app.tryfolio.engine.Anleihen.Aussteller.DE }.mapNotNull { a ->
                    l[a.code]?.let { mk.monthlyCurve(it) }?.takeUnless { mk.isOutdated(it, heute.toEpochDay(), mk.ALTER_MONAT) }?.let { a.code to it }
                }.toMap()
            }.orEmpty()
        }
        tage.mapNotNull { (c, d) -> dayOf(c, d.await()) }.toMap() + monat.await()
    }

    // Yield curve of Sweden (Riksbank) or Brazil (Tesouro Nacional) for the market curves, in working memory only (0.88)
    suspend fun extraYieldCurve(code: String, neu: Boolean = false): app.tryfolio.engine.Marktkurven.Vergleich? =
        app.tryfolio.market.ZusatzKurvenApi.loadFrom(stimmungNetz, code, neu)

    // US dollar liquidity, US Treasury auctions and top foreign creditors (F9-1)
    suspend fun usLiquidity(neu: Boolean = false): app.tryfolio.market.UsLiquiditaetApi.Stand? =
        app.tryfolio.market.UsLiquiditaetApi.loadFrom(stimmungNetz, neu)

    // US federal debt (Debt to the Penny), the last 30 days, ascending; empty without a response
    suspend fun usDebt(): List<app.tryfolio.market.MakroKreditApi.SchuldenPunkt> =
        app.tryfolio.market.MakroKreditApi.loadDebt()

    @Volatile private var vixKurvenCache: Pair<Long, Pair<app.tryfolio.engine.Marktkurven.Kurve, app.tryfolio.engine.Marktkurven.Kurve?>>? = null

    // VIX curve from one day to one year (Yahoo), today and a month ago; cached for 30 minutes.
    suspend fun vixCurves(neu: Boolean = false): Pair<app.tryfolio.engine.Marktkurven.Kurve, app.tryfolio.engine.Marktkurven.Kurve?>? {
        val now = System.currentTimeMillis()
        vixKurvenCache?.takeIf { !neu && now - it.first < 30 * 60_000L }?.let { return it.second }
        val mk = app.tryfolio.engine.Marktkurven
        val kurse = runCatching { market.closingPrices(mk.VIX_INDIZES.map { it.first }, "3mo") }.getOrDefault(emptyMap())
        val k = mk.vixCurves(kurse.mapValues { (_, l) -> l.map { it.t to it.close } })
        if (k != null) vixKurvenCache = now to k
        return k ?: vixKurvenCache?.second
    }

    // ------------------------------------------------------------ 5.92 Markets: outlook, bubbles, heatmap period

    private val wikiLock = kotlinx.coroutines.sync.Mutex()
    private val wikiReihenCache = ConcurrentHashMap<String, Pair<Long, List<Int>>>()
    @Volatile private var wikiLetzte = 0L

    // Daily views of English Wikipedia articles over one year, cached for twelve hours per article.
    // Wikimedia limits requests strictly: in succession with a pause, an empty result keeps the last state.
    private suspend fun wikiViewSeries(artikel: List<String>): Map<String, List<Int>> = wikiLock.withLock {
        val now = System.currentTimeMillis()
        val aus = HashMap<String, List<Int>>()
        for (a in artikel) {
            val alt = wikiReihenCache[a]
            if (alt != null && now - alt.first < 12 * 3_600_000L) { aus[a] = alt.second; continue }
            val warten = wikiLetzte + 1_500L - System.currentTimeMillis()
            if (warten > 0) kotlinx.coroutines.delay(warten)
            wikiLetzte = System.currentTimeMillis()
            val neu = runCatching { stimmungNetz.wikiPageViews("en", a, 365) }.getOrDefault(emptyList())
            if (neu.size >= 60) { wikiReihenCache[a] = now to neu; aus[a] = neu } else alt?.let { aus[a] = it.second }
        }
        aus
    }

    @Volatile private var sorgenCache: Pair<Long, app.tryfolio.engine.Stimmungsbarometer.Barometer>? = null

    // Worry barometer from Wikipedia (recession, stock market crash), cached for twelve hours; null without data.
    suspend fun worryBarometer(): app.tryfolio.engine.Stimmungsbarometer.Barometer? {
        val now = System.currentTimeMillis()
        sorgenCache?.takeIf { now - it.first < 12 * 3_600_000L }?.let { return it.second }
        val sb = app.tryfolio.engine.Stimmungsbarometer
        val reihen = wikiViewSeries(sb.SORGEN_ARTIKEL)
        // The series end yesterday (Wikimedia is delayed by about one day)
        val b = sb.worriesOf(sb.SORGEN_ARTIKEL.mapNotNull { reihen[it] }, (now / 86_400_000L - 1) * 86_400_000L)
        if (b != null) sorgenCache = now to b
        return b ?: sorgenCache?.second
    }

    @Volatile private var zinsErwartungCache: Pair<Long, app.tryfolio.engine.Zinserwartung.Erwartung>? = null

    // Expected US policy rate from the Fed funds futures (Yahoo) for a good year, cached for 30 minutes.
    suspend fun rateExpectation(): app.tryfolio.engine.Zinserwartung.Erwartung? {
        val now = System.currentTimeMillis()
        zinsErwartungCache?.takeIf { now - it.first < 30 * 60_000L }?.let { return it.second }
        val ze = app.tryfolio.engine.Zinserwartung
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val k = ze.futuresContracts(heute.year, heute.monthValue)
        val kurse = closingPrices(k.map { it.symbol }, "5d").mapValues { (_, l) -> l.lastOrNull()?.close ?: Double.NaN }
        val e = ze.expectationOf(ze.pathFor(k, kurse))
        if (e != null) zinsErwartungCache = now to e
        return e ?: zinsErwartungCache?.second
    }

    // One topic of „Was der Markt erwartet“ with the chosen event at Polymarket.
    data class Erwartet(val thema: app.tryfolio.market.Markterwartung.Thema, val ereignis: app.tryfolio.market.Prognose.Ereignis)

    @Volatile private var erwartetCache: Pair<Long, List<Erwartet>>? = null

    // What the market expects on rates, recession, inflation, oil, Middle East and elections: one search per topic at Polymarket,
    // at most three at the same time; cached for 15 minutes. Topics without a matching event are missing.
    suspend fun marketExpectations(): List<Erwartet> {
        val now = System.currentTimeMillis()
        erwartetCache?.takeIf { now - it.first < 15 * 60_000L }?.let { return it.second }
        val me = app.tryfolio.market.Markterwartung
        val aus = ArrayList<Erwartet>()
        for (gruppe in me.THEMEN.chunked(3)) {
            val treffer = coroutineScope {
                gruppe.map { t ->
                    async {
                        runCatching { prognose.suche(app.tryfolio.market.Prognose.Quelle.POLYMARKET, t.suche) }.getOrNull()
                            ?.let { me.pickFrom(t, it, now) }?.let { Erwartet(t, it) }
                    }
                }.awaitAll()
            }
            aus += treffer.filterNotNull()
        }
        if (aus.isNotEmpty()) erwartetCache = now to aus
        return aus.ifEmpty { erwartetCache?.second.orEmpty() }
    }

    // Bubble detector: measures and sectors, state of the query, year of the GDP (for the Buffett indicator).
    // verlaeufe: time series per measure, as far as the source delivers it, as (time in ms, value) for the card.
    data class BlasenLage(
        val indikatoren: List<app.tryfolio.engine.Blasen.Indikator>,
        val sektoren: List<app.tryfolio.engine.Blasen.Sektor>,
        val bipJahr: Int?,
        val stand: Long,
        val verlaeufe: Map<String, List<Pair<Long, Double>>> = emptyMap(),
    )

    @Volatile private var blasenCache: Pair<Long, BlasenLage>? = null
    // Year, start of quarter (day since 1970, only from FRED) and dollars
    @Volatile private var bipCache: Pair<Long, Triple<Int, Long?, Double>>? = null

    // All measures of the bubble detector, cached for six hours. What does not respond is missing.
    suspend fun bubbleSituation(neu: Boolean = false): BlasenLage {
        val now = System.currentTimeMillis()
        blasenCache?.takeIf { !neu && now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val bl = app.tryfolio.engine.Blasen
        val bt = app.tryfolio.engine.Branchentrends
        // One share class per company: Alphabet, Fox and News Corp are in the catalog with two symbols, Yahoo gives the
        // market capitalization of the whole company for both
        val sp500 = runCatching {
            val aktien = app.tryfolio.market.Catalog.get().aktien.filter { "SP500" in it.x }
            bl.onePerCompany(aktien.map { it.s }, aktien.associate { it.s to it.n }, aktien.associate { it.s to it.c })
        }.getOrDefault(emptyList())
        val lage = coroutineScope {
            val quotes = async { runCatching { market.snapshot(listOf("SPY", "^W5000", "^TNX"), 10 * 60_000L) }.getOrDefault(emptyMap()) }
            val jahr = async { closingPrices(listOf("SPY", "RSP", "IPO"), "1y") }
            val phasen = async { runCatching { marketPhase() }.getOrDefault(emptyList()) }
            val stimmung = async { runCatching { marketMoods() }.getOrNull() }
            val mitglieder = async { runCatching { market.snapshot(sp500, 10 * 60_000L) }.getOrDefault(emptyMap()) }
            val gewinne = async { metricsFor(sp500) }
            val branchen = async { runCatching { sectorPrices() }.getOrDefault(emptyMap()) }
            // FRED (GDP) is not stored; the cache only keeps the value of the second source
            val bip = async {
                runCatching {
                    val adresse = app.tryfolio.engine.Ersatzquellen.fredUrl("GDP", java.time.LocalDate.now().minusYears(2))
                    app.tryfolio.market.FredAbruf.geteilt(adresse) { stimmungNetz.buildRequest(adresse) }
                        .takeIf { it.ok }?.text?.let(bl::parseFredGdp)?.let { (t, d) -> Triple(java.time.LocalDate.ofEpochDay(t).year, t as Long?, d) }
                }.getOrNull()
                    ?: bipCache?.takeIf { now - it.first < 7 * 86_400_000L }?.second
                    ?: runCatching {
                        stimmungNetz.buildRequest(bl.BIP).takeIf { it.ok }?.text?.let(bl::parseGdp)?.let { Triple(it.first, null, it.second) }
                    }.getOrNull()?.also { bipCache = now to it }
                    ?: bipCache?.second
            }
            val blase = async { wikiViewSeries(listOf(bl.BLASEN_ARTIKEL))[bl.BLASEN_ARTIKEL] }
            // Fallback sources (since 5.92): Shiller P/E and margin loans
            val cape = async { runCatching { ersatzNetz.cape() }.getOrNull() }
            val margin = async { runCatching { ersatzNetz.margin() }.getOrNull() }
            val q = quotes.await()
            val j = jahr.await()
            val pe = q["SPY"]?.peRatio?.takeIf { it > 0 }
            val m = mitglieder.await()
            val k = gewinne.await()
            val b = bip.await()
            val werte = sp500.mapNotNull { s ->
                val qq = m[s] ?: return@mapNotNull null
                val kk = k[s] ?: return@mapNotNull null
                app.tryfolio.engine.Blasen.Gewinne(qq.marketCap, qq.price, kk["epsTrailingTwelveMonths"] ?: return@mapNotNull null, kk["epsForward"] ?: return@mapNotNull null)
            }
            val liste = listOfNotNull(
                bl.cape(cape.await()),
                bl.margin(margin.await()),
                bl.priceEarningsOrNull(pe),
                bl.buffett(q["^W5000"]?.let { it.nativePrice.takeIf { p -> p > 0 } ?: it.price }, b?.third, b?.second),
                bl.trend(phasen.await().firstOrNull { it.schluessel == "sp500" }?.zur200),
                bl.concentrationIndicator(sp500.mapNotNull { m[it]?.marketCap }),
                bl.ipo(j["IPO"]?.let { bt.changeBetween(it, 365) }),
                bl.moodOf(stimmung.await()?.aktienBarometer?.wert),
                blase.await()?.let { bl.mentionIndicator(it) },
                bl.profitOf(bl.aggregateEarningsGrowth(werte)),
                bl.premiumOf(pe, q["^TNX"]?.let { it.nativePrice.takeIf { p -> p > 0 } ?: it.price }),
                bl.breadthOf(j["SPY"]?.let { bt.changeBetween(it, 365) }, j["RSP"]?.let { bt.changeBetween(it, 365) }),
            )
            val br = branchen.await()
            val sektoren = bt.BRANCHEN.mapNotNull { x -> br[x.symbol]?.let { bl.sectorBubble(x.symbol, it) } }.sortedByDescending { it.hitze }
            // Histories for the card per measure: CAPE since 1881, margin growth per quarter, sentiment one year
            val tagMs = 86_400_000L
            val verlaeufe = mapOf(
                bl.CAPE to cape.await()?.reihe?.map { it.first * tagMs to it.second }.orEmpty(),
                bl.MARGIN to margin.await()?.verlauf?.map { it.first * tagMs to it.second }.orEmpty(),
                bl.STIMMUNG to stimmung.await()?.aktienBarometer?.verlauf.orEmpty(),
            ).filterValues { it.size >= 2 }
            BlasenLage(liste, sektoren, b?.first, now, verlaeufe)
        }
        if (lage.indikatoren.size >= 3) blasenCache = now to lage
        return if (lage.indikatoren.isEmpty()) blasenCache?.second ?: lage else lage
    }

    // Bottom signs (0.78) from the measures of the bubble detector (P/E, yield spread), the S&P 500 of the market phases and
    // the closing price of the VIX. What is missing is missing.
    suspend fun bottomSigns(lage: BlasenLage): List<app.tryfolio.engine.Boden.Zeichen> {
        val bl = app.tryfolio.engine.Blasen
        val index = runCatching { marketPhase() }.getOrDefault(emptyList()).firstOrNull { it.schluessel == "sp500" }?.verlauf.orEmpty()
        // VIX: the same closing price as in the early warning sign; without closing prices the current price
        val vix = fruehwarnCache?.second?.firstOrNull { it.schluessel == app.tryfolio.engine.Fruehwarnung.VIX }?.wert
            ?: runCatching { market.closingPrices(listOf("^VIX"), "2y") }.getOrDefault(emptyMap())["^VIX"]?.lastOrNull()?.close?.takeIf { it > 0 }
            ?: runCatching { market.snapshot(listOf("^VIX"), 10 * 60_000L) }.getOrDefault(emptyMap())["^VIX"]
                ?.let { it.nativePrice.takeIf { p -> p > 0 } ?: it.price }
        return app.tryfolio.engine.Boden.signsOf(
            lage.indikatoren.firstOrNull { it.schluessel == bl.KGV }?.wert, lage.indikatoren.firstOrNull { it.schluessel == bl.PRAEMIE }?.wert, index, vix,
        )
    }

    // Consumer prices of the euro area per month (HICP, ECB data portal), from the same fetch and storage as for the
    // four-indicator; empty without data.
    suspend fun euroConsumerPrices(): List<app.tryfolio.engine.Kaufkraft.Monat> {
        val v = app.tryfolio.engine.Vierer
        val text = globeMarketText("vierer-hvpi", app.tryfolio.engine.Kaufkraft.EZB, 24 * 3_600_000L) { t ->
            app.tryfolio.engine.Kaufkraft.parseEcbIndex(t).takeIf { it.size >= 36 }?.let(v::serializeIndex)
        } ?: return emptyList()
        return text.lines().mapNotNull { z ->
            val f = z.split(',')
            val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Kaufkraft.Monat(f[0].trim(), w)
        }.filter { Regex("""\d{4}-\d{2}""").matches(it.m) }.sortedBy { it.m }
    }

    // US consumer prices per month (CPI-U seasonally adjusted, FRED CPIAUCSL), without storage (FRED forbids it, globeMarketText);
    // the view keeps the result as long as it is open. Empty without data.
    suspend fun usConsumerPrices(): List<app.tryfolio.engine.Kaufkraft.Monat> {
        val text = globeMarketText("gesamtrendite-cpi", app.tryfolio.engine.Kaufkraft.FRED_USA, 24 * 3_600_000L, 2_000_000) { t ->
            app.tryfolio.engine.Kaufkraft.parseFredSeries(t).takeIf { it.size >= 36 }?.joinToString("\n") { "${it.m},${it.w}" }
        } ?: return emptyList()
        return text.lines().mapNotNull { z ->
            val f = z.split(',')
            val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Kaufkraft.Monat(f[0].trim(), w)
        }.filter { Regex("""\d{4}-\d{2}""").matches(it.m) }.sortedBy { it.m }
    }

    @Volatile private var viererCache: Pair<Long, app.tryfolio.engine.Vierer.Ergebnis>? = null

    // Four-indicator (0.78): deposit rate and consumer prices of the euro area from the ECB data portal (each once a day,
    // stored truncated) and dollars per euro from ten years of daily closing prices; cached for six hours.
    suspend fun quartetSignal(): app.tryfolio.engine.Vierer.Ergebnis? {
        val now = System.currentTimeMillis()
        viererCache?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val v = app.tryfolio.engine.Vierer
        val e = coroutineScope {
            val zins = async {
                globeMarketText("vierer-zins", v.ZINS_ADRESSE, 24 * 3_600_000L, 2_000_000) { t -> v.parseRates(t).takeIf { it.size >= 2 }?.let(v::serializeSteps) }
            }
            val preise = async {
                globeMarketText("vierer-hvpi", app.tryfolio.engine.Kaufkraft.EZB, 24 * 3_600_000L) { t ->
                    app.tryfolio.engine.Kaufkraft.parseEcbIndex(t).takeIf { it.size >= 36 }?.let(v::serializeIndex)
                }
            }
            val kurse = async { closingPrices(listOf(v.EURUSD), "10y")[v.EURUSD].orEmpty().filter { it.close > 0 }.map { app.tryfolio.engine.KaufTagKurs.tradingDay(it.t) to it.close } }
            val stufen = zins.await()?.let(v::parseSteps).orEmpty()
            val index = preise.await()?.let(v::parseEnsoIndex).orEmpty()
            val k = kurse.await()
            if (stufen.size < 2 || index.isEmpty() || k.isEmpty()) null
            else withContext(Dispatchers.Default) { v.calculateIt(stufen, index, k, Math.floorDiv(now, 86_400_000L)) }
        }
        if (e != null) viererCache = now to e
        return e ?: viererCache?.second
    }

    // Fallback sources (since 5.92, market/Ersatzabrufe.kt): supply chains, freight, rail and semiconductors for the outlook,
    // mentions on Hacker News and Mastodon for the page of a security, CAPE and margin loans for the bubbles.
    private val ersatzNetz by lazy { app.tryfolio.market.Ersatzabrufe(stimmungNetz) }

    suspend fun fallbackSignals(neu: Boolean = false): Map<String, app.tryfolio.engine.Ersatzquellen.Signal> =
        runCatching { ersatzNetz.signalsOf(neu) }.getOrDefault(emptyMap())

    suspend fun webMentions(name: String): app.tryfolio.market.Ersatzabrufe.Netz? =
        runCatching { ersatzNetz.networkOf(name) }.getOrNull()

    // Further sources (since 5.92, market/WeitereAbrufe.kt): container freight, US railroads and
    // semiconductor revenue without a key, federal judges with own CourtListener token, Bluesky with own app password.
    val weitere by lazy { app.tryfolio.market.WeitereAbrufe(stimmungNetz) { kontingent } }

    // Background of the cryptocurrencies (0.78, market/KryptoAbrufe.kt): funding rate, open interest, stablecoins,
    // locked capital; without a key, in working memory only.
    val krypto by lazy { app.tryfolio.market.KryptoAbrufe(stimmungNetz) }

    // Disclosed interests from the register of the British House of Commons (0.78, market/UkRegisterAbruf.kt)
    val ukRegister by lazy { app.tryfolio.market.UkRegisterAbruf(stimmungNetz) }

    // Warehouse stocks of the LME: monthly files on the device, fetched only when the place is opened.
    val lmeLager by lazy { app.tryfolio.market.LmeLagerAbruf(MarketApi(), java.io.File(store.ordner, "lme")) }

    suspend fun lmeStockState(): app.tryfolio.market.LmeLagerAbruf.Ergebnis? =
        try { lmeLager.loadFrom() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    // Warehouse stocks of the COMEX: files the person downloaded and opened themselves, per metal in the folder comex.
    val comexLager by lazy { app.tryfolio.market.ComexLagerAbruf(java.io.File(store.ordner, "comex")) }

    suspend fun comexStockState(): app.tryfolio.engine.ComexLager.Stand? =
        try { app.tryfolio.engine.ComexLager.evaluate(comexLager.loadFrom()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    suspend fun putCall(): app.tryfolio.engine.WeitereQuellen.PutCall? = runCatching { weitere.putCall() }.getOrNull()

    // Archive of the put/call ratio of equity options (Cboe), in working memory only
    suspend fun putCallArchive(): app.tryfolio.engine.PutCallRueckblick.Archiv? = runCatching { weitere.putCallArchive() }.getOrNull()

    // Cboe VX futures curve (5.95) for the sheet of the market curves
    suspend fun vxCurve(): app.tryfolio.engine.VxKurve.Stand? =
        try { weitere.vx() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    // ------------------------------------------------------------ 5.95 Sources

    // Director dealings and voting rights notifications from the United Kingdom via Investegate: fetches only after the
    // one-time confirmation as a private investor, results in working memory only, after a failure ten
    // minutes pause per source. investegateFirmen stores all filings of the company page.
    private val investegateLock = kotlinx.coroutines.sync.Mutex()
    private var investegateVersuch = 0L
    private var investegateLetzter = 0L
    private val investegateSeiten = HashMap<Int, Pair<Long, List<app.tryfolio.market.Investegate.Meldung>>>()
    private val investegateFirmen = LinkedHashMap<String, Pair<Long, List<app.tryfolio.market.Investegate.Meldung>>>()
    private val investegateBoegen = LinkedHashMap<String, Pair<Long, app.tryfolio.market.Investegate.Bogen>>()
    private val investegateTr1Speicher = LinkedHashMap<String, Pair<Long, app.tryfolio.market.Tr1.Meldung?>>()

    // Fetches a page from Investegate; only ok responses, otherwise pause and null. Between two fetches there is
    // at least one second of spacing.
    private suspend fun fetchInvestegate(url: String): String? {
        if (System.currentTimeMillis() - investegateVersuch < 600_000L) return null
        val rest = 1_000L - (System.currentTimeMillis() - investegateLetzter)
        if (rest > 0) kotlinx.coroutines.delay(rest)
        investegateLetzter = System.currentTimeMillis()
        val a = try { stimmungNetz.buildRequest(url, mapOf("Accept" to "text/html")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (a == null || !a.ok) { investegateVersuch = System.currentTimeMillis(); return null }
        return a.text
    }

    // Overview of director dealings, pages 1 to 3, cached for 15 minutes per page
    suspend fun investegateList(seite: Int): List<app.tryfolio.market.Investegate.Meldung>? = investegateLock.withLock {
        val ig = app.tryfolio.market.Investegate
        if (!okInvestegateStand || seite !in 1..3) return@withLock null
        val jetzt = System.currentTimeMillis()
        investegateSeiten[seite]?.takeIf { jetzt - it.first < 15 * 60_000L }?.let { return@withLock it.second }
        val html = fetchInvestegate(ig.listingsUrl(seite)) ?: return@withLock investegateSeiten[seite]?.second
        val liste = runCatching { ig.parseSanctionList(html) }.getOrNull()
        if (liste == null) {
            investegateVersuch = System.currentTimeMillis()
            return@withLock investegateSeiten[seite]?.second
        }
        investegateSeiten[seite] = jetzt to liste
        liste
    }

    // All filings of a company page, cached for 30 minutes per symbol, at most 30 symbols (oldest
    // dropped). No lock of its own, use only within the Investegate lock.
    private suspend fun allInvestegateForCompany(kuerzel: String): List<app.tryfolio.market.Investegate.Meldung>? {
        val ig = app.tryfolio.market.Investegate
        val jetzt = System.currentTimeMillis()
        investegateFirmen[kuerzel]?.takeIf { jetzt - it.first < 30 * 60_000L }?.let { return it.second }
        val html = fetchInvestegate(ig.companyPageUrl(kuerzel)) ?: return investegateFirmen[kuerzel]?.second
        val liste = runCatching { ig.parseAllCompanyFilings(html, kuerzel) }.getOrNull()
        if (liste == null) {
            investegateVersuch = System.currentTimeMillis()
            return investegateFirmen[kuerzel]?.second
        }
        investegateFirmen[kuerzel] = jetzt to liste
        while (investegateFirmen.size > 30) investegateFirmen.remove(investegateFirmen.keys.first())
        return liste
    }

    // Dealing filings of a company from all filings of the company page
    suspend fun investegateCompany(kuerzel: String): List<app.tryfolio.market.Investegate.Meldung>? = investegateLock.withLock {
        val ig = app.tryfolio.market.Investegate
        if (!okInvestegateStand) return@withLock null
        allInvestegateForCompany(kuerzel)?.filter { ig.isDealing(it.titel) }
    }

    // Voting rights notifications (TR-1) of a company from all filings of the company page, newest first
    suspend fun investegateVotingRights(kuerzel: String): List<app.tryfolio.market.Tr1.Eintrag>? = investegateLock.withLock {
        if (!okInvestegateStand) return@withLock null
        allInvestegateForCompany(kuerzel)
            ?.filter { app.tryfolio.market.Tr1.isVotingRightsNotice(it.titel) }
            ?.sortedByDescending { it.zeit }
            ?.map { app.tryfolio.market.Tr1.Eintrag(it.zeit, it.titel, it.quelle, it.link) }
    }

    // One filing as a sheet, only links from Investegate itself, cached for 60 minutes, at most 20
    suspend fun investegateNotice(link: String): app.tryfolio.market.Investegate.Bogen? = investegateLock.withLock {
        val ig = app.tryfolio.market.Investegate
        if (!okInvestegateStand || !link.startsWith(ig.BASIS + "/announcement/")) return@withLock null
        val jetzt = System.currentTimeMillis()
        investegateBoegen[link]?.takeIf { jetzt - it.first < 60 * 60_000L }?.let { return@withLock it.second }
        val html = fetchInvestegate(link) ?: return@withLock investegateBoegen[link]?.second
        val bogen = runCatching { ig.parseDealingForm(html) }.getOrNull()
        if (bogen == null) {
            investegateVersuch = System.currentTimeMillis()
            return@withLock investegateBoegen[link]?.second
        }
        investegateBoegen[link] = jetzt to bogen
        while (investegateBoegen.size > 20) investegateBoegen.remove(investegateBoegen.keys.first())
        bogen
    }

    // A TR-1 form as a read filing, only links from Investegate itself, only with confirmation, cached
    // for 60 minutes, at most 20 entries like the sheets (oldest dropped). An unreadable form stays stored
    // as null. The fetch also stores the sheet for the filing's sheet view.
    suspend fun investegateTr1(link: String): app.tryfolio.market.Tr1.Meldung? = investegateLock.withLock {
        val ig = app.tryfolio.market.Investegate
        if (!okInvestegateStand || !link.startsWith(ig.BASIS + "/announcement/")) return@withLock null
        val jetzt = System.currentTimeMillis()
        investegateTr1Speicher[link]?.takeIf { jetzt - it.first < 60 * 60_000L }?.let { return@withLock it.second }
        val html = fetchInvestegate(link) ?: return@withLock null
        // Reading outside the main thread
        val (bogenNeu, meldung) = withContext(Dispatchers.Default) {
            runCatching { ig.parseDealingForm(html) }.getOrNull() to runCatching { app.tryfolio.market.Tr1.readFrom(html) }.getOrNull()
        }
        bogenNeu?.let { bogen ->
            investegateBoegen[link] = jetzt to bogen
            while (investegateBoegen.size > 20) investegateBoegen.remove(investegateBoegen.keys.first())
        }
        investegateTr1Speicher[link] = jetzt to meldung
        while (investegateTr1Speicher.size > 20) investegateTr1Speicher.remove(investegateTr1Speicher.keys.first())
        meldung
    }

    // Managers' transactions of the Nasdaq Nordic countries (Denmark, Finland, Iceland, Baltics): last 365 days per
    // company, cached for 60 minutes, after a failure ten minutes pause
    private val nordicLock = kotlinx.coroutines.sync.Mutex()
    private var nordicVersuch = 0L
    private val nordicSpeicher = HashMap<String, Pair<Long, List<app.tryfolio.market.NasdaqNordic.Meldung>>>()

    suspend fun nordicFilings(land: String, name: String): List<app.tryfolio.market.NasdaqNordic.Meldung>? = nordicLock.withLock {
        val nn = app.tryfolio.market.NasdaqNordic
        val jetzt = System.currentTimeMillis()
        val schluessel = "$land|$name"
        nordicSpeicher[schluessel]?.takeIf { jetzt - it.first < 60 * 60_000L }?.let { return@withLock it.second }
        val alt = nordicSpeicher[schluessel]?.second
        if (jetzt - nordicVersuch < 600_000L) return@withLock alt
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin"))
        val url = nn.addressFrom(land, name, heute.minusDays(365), heute) ?: return@withLock alt
        val antwort = try { stimmungNetz.buildRequest(url, mapOf("Accept" to "application/json")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        val liste = antwort?.takeIf { it.ok }?.text?.let { text -> nn.readFrom(text) }
        if (liste == null) {
            nordicVersuch = jetzt
            return@withLock alt
        }
        val treffer = liste.filter { nn.fitsTo(it, name) }
        nordicSpeicher[schluessel] = jetzt to treffer
        treffer
    }

    // Filings of the MNB (Hungary) per company as links, last 365 days, cached for 60 minutes, after a
    // failure ten minutes pause. Only the hit list is fetched.
    private val mnbLock = kotlinx.coroutines.sync.Mutex()
    private var mnbVersuch = 0L
    private val mnbSpeicher = HashMap<String, Pair<Long, List<app.tryfolio.market.InsiderEuropa.MnbMeldung>>>()

    suspend fun mnbFilings(name: String): List<app.tryfolio.market.InsiderEuropa.MnbMeldung>? = mnbLock.withLock {
        val jetzt = System.currentTimeMillis()
        mnbSpeicher[name]?.takeIf { jetzt - it.first < 60 * 60_000L }?.let { return@withLock it.second }
        val alt = mnbSpeicher[name]?.second
        if (jetzt - mnbVersuch < 600_000L) return@withLock alt
        val von = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Budapest")).minusDays(365).toString()
        val liste = withContext(Dispatchers.IO) {
            val netz = app.tryfolio.market.InsiderQuellen.networkOf(MarketApi())
            try { app.tryfolio.market.InsiderEuropa.mnbFilings(netz, name, von) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        }
        if (liste == null) {
            mnbVersuch = jetzt
            return@withLock alt
        }
        mnbSpeicher[name] = jetzt to liste
        liste
    }

    // News from EODHD with own key, one fetch costs 5 of the 20 calls per day; the result stays
    // in working memory for one hour, reopening costs no quota. The key only goes to EODHD.
    private val eodhdLock = kotlinx.coroutines.sync.Mutex()
    private var eodhdVersuch = 0L
    private val eodhdSpeicher = HashMap<String, Pair<Long, app.tryfolio.market.NachrichtenApis.Ergebnis>>()

    suspend fun eodhdNews(symbol: String): app.tryfolio.market.NachrichtenApis.Ergebnis? = eodhdLock.withLock {
        val api = app.tryfolio.market.NachrichtenApis
        val ko = app.tryfolio.market.Abrufkontingent
        val schluessel = settingsFlow.value.keyEodhd.trim()
        val ticker = api.eodhdTicker(symbol)
        if (schluessel.isEmpty() || ticker == null) return@withLock null
        val jetzt = System.currentTimeMillis()
        eodhdSpeicher[ticker]?.takeIf { jetzt - it.first < 60 * 60_000L }?.let { return@withLock it.second }
        if (!news.kontingent.allowed(ko.EODHD, ko.EODHD_KOSTEN)) return@withLock app.tryfolio.market.NachrichtenApis.Ergebnis(emptyList(), NewsRepository.LIMIT)
        if (jetzt - eodhdVersuch < 600_000L) return@withLock null
        val antwort = try { stimmungNetz.buildRequest(api.eodhdUrl(ticker, schluessel), mapOf("Accept" to "application/json")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        // Booked only on a response
        if (api.isEodhdCharged(antwort)) news.kontingent.bookEntry(ko.EODHD, ko.EODHD_KOSTEN)
        val text = antwort?.text ?: run { eodhdVersuch = jetzt; return@withLock null }
        val ergebnis = runCatching { api.parseEodhd(text) }.getOrNull()?.takeIf { it.meldung != "?" } ?: run { eodhdVersuch = jetzt; return@withLock null }
        if (antwort.ok) {
            eodhdSpeicher[ticker] = jetzt to ergebnis
        } else {
            eodhdVersuch = jetzt
        }
        ergebnis
    }

    // ------------------------------------------------------------ 5.95 Overall sentiment

    // Time of the last successful UMCSENT fetch, for the FRED citation with retrieval date
    @Volatile var umichAbruf = 0L
        private set

    // Expiry per key in days, default seven days; Z.1 values are up to about 250 days old before the next release comes
    private val ZUSATZ_TAGE = mapOf("breite200" to 3L, "hochtief" to 3L, "vvix" to 7L, "move" to 7L, "umich" to 100L, "margin" to 280L)

    // Cache, computation pause and lock per caller, UI and widget separate
    private class ZusatzStand {
        @Volatile var cache: Pair<Long, Map<String, app.tryfolio.engine.Gesamtstimmung.Wert>>? = null
        @Volatile var versuch = 0L
        val sperre = kotlinx.coroutines.sync.Mutex()
    }

    private val zusatzOberflaeche = ZusatzStand()
    private val zusatzWidget = ZusatzStand()

    // Removes values whose expiry has passed
    private fun freshExtraValues(m: Map<String, app.tryfolio.engine.Gesamtstimmung.Wert>): Map<String, app.tryfolio.engine.Gesamtstimmung.Wert> =
        m.filter { (s, w) -> System.currentTimeMillis() - w.stand <= (ZUSATZ_TAGE[s] ?: 7L) * 86_400_000L }

    // Components from FRED series: FRED forbids caching, they come fresh on every call
    private val FRED_ZUSATZ = setOf("umich", "margin")

    private suspend fun fredSentimentExtras(): Map<String, app.tryfolio.engine.Gesamtstimmung.Wert> = coroutineScope {
        val gs = app.tryfolio.engine.Gesamtstimmung
        val umichRoh = async {
            runCatching {
                val adresse = app.tryfolio.engine.Ersatzquellen.fredUrl("UMCSENT", java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusYears(11))
                app.tryfolio.market.FredAbruf.geteilt(adresse) { stimmungNetz.buildRequest(adresse, mapOf("Accept" to "text/csv")) }
                    .takeIf { it.ok }?.text?.let(app.tryfolio.engine.Fruehindikatoren::parseFredSeries)?.map { (tag, w) -> tag * 86_400_000L to w }
            }.getOrNull().orEmpty()
        }
        val marginWert = async { runCatching { ersatzNetz.margin() }.getOrNull()?.let(gs::margin) }
        val aus = HashMap<String, app.tryfolio.engine.Gesamtstimmung.Wert>()
        gs.moodFromSeries(umichRoh.await(), gier = true, fenster = 120, mindestens = 36)?.let { aus["umich"] = it }
        marginWert.await()?.let { aus["margin"] = it }
        val gefiltert = freshExtraValues(aus)
        if ("umich" in gefiltert) umichAbruf = System.currentTimeMillis()
        gefiltert
    }

    // Further components of the overall sentiment, cached for one hour; what does not respond keeps its last value
    suspend fun sentimentExtras(neu: Boolean = false, mitBreite: Boolean = true): Map<String, app.tryfolio.engine.Gesamtstimmung.Wert> {
        val eigener = if (mitBreite) zusatzOberflaeche else zusatzWidget
        val anderer = if (mitBreite) zusatzWidget else zusatzOberflaeche
        return eigener.sperre.withLock {
            val gs = app.tryfolio.engine.Gesamtstimmung
            val alt = eigener.cache
            if (!neu && alt != null && System.currentTimeMillis() - alt.first < 3_600_000L) return@withLock freshExtraValues(alt.second) + fredSentimentExtras()
            if (!neu && System.currentTimeMillis() - eigener.versuch < 600_000L) return@withLock freshExtraValues(alt?.second.orEmpty()) + fredSentimentExtras()
            val frisch = HashMap<String, app.tryfolio.engine.Gesamtstimmung.Wert>()
            coroutineScope {
                val kurse = async { runCatching { closingPrices(listOf("^VVIX", "^MOVE"), "2y") }.getOrDefault(emptyMap()) }
                val kennz = async {
                    runCatching {
                        // Metrics from the stock finder's cache, with reloading only for mitBreite
                        val sp500 = app.tryfolio.market.Catalog.get().aktien.filter { "SP500" in it.x }.map { it.s }
                        val (k, kStand) = sp500Metrics(sp500, holen = mitBreite)
                        Triple(k, kStand, sp500.size)
                    }.getOrNull()
                }
                val fredW = async { fredSentimentExtras() }
                val k = kurse.await()
                k["^VVIX"]?.map { it.t to it.close }?.let { gs.moodFromSeries(it, gier = false, fenster = 260, mindestens = 100) }?.let { frisch["vvix"] = it }
                k["^MOVE"]?.map { it.t to it.close }?.let { gs.moodFromSeries(it, gier = false, fenster = 260, mindestens = 100) }?.let { frisch["move"] = it }
                // The state of the breadth is the oldest timestamp of the metrics used
                kennz.await()?.let { (kennwerte, kStand, groesse) ->
                    val b = gs.breadthOf(kennwerte.values.mapNotNull { f -> f["regularMarketPrice"]?.let { app.tryfolio.engine.Gesamtstimmung.Kurslage(it, f["twoHundredDayAverage"], f["fiftyTwoWeekHigh"], f["fiftyTwoWeekLow"]) } })
                    val min = maxOf(100, (groesse * 0.9).toInt())
                    gs.breadth200(b, kStand, min)?.let { frisch["breite200"] = it }
                    gs.highLowBreadth(b, kStand, min)?.let { frisch["hochtief"] = it }
                }
                frisch.putAll(fredW.await())
            }
            val frischGefiltert = freshExtraValues(frisch)
            // Both caches form the basis, per key the newer state applies, fresh values win
            val grundlage = HashMap(freshExtraValues(anderer.cache?.second.orEmpty()))
            for ((s, w) in freshExtraValues(alt?.second.orEmpty())) if (grundlage[s]?.let { it.stand > w.stand } != true) grundlage[s] = w
            val ergebnis: Map<String, app.tryfolio.engine.Gesamtstimmung.Wert> = grundlage + frischGefiltert
            // FRED values (consumer sentiment, margin loans) do not stay in memory, they are fetched per call
            if (frischGefiltert.isNotEmpty()) eigener.cache = System.currentTimeMillis() to ergebnis.filterKeys { it !in FRED_ZUSATZ }
            else {
                // Without a new value only trim, the timestamp of the cache stays
                eigener.versuch = System.currentTimeMillis()
                if (alt != null) eigener.cache = alt.first to freshExtraValues(alt.second)
            }
            ergebnis
        }
    }

    // Overall sentiment from already loaded parts; only computes and loads nothing (for the UI)
    fun overallSentimentFrom(st: Stimmungen?, zeichen: List<app.tryfolio.engine.Fruehwarnung.Zeichen>, cot: List<app.tryfolio.engine.Positionierung.Lage>, zusatz: Map<String, app.tryfolio.engine.Gesamtstimmung.Wert>): app.tryfolio.engine.Gesamtstimmung.Ergebnis? {
        val gs = app.tryfolio.engine.Gesamtstimmung
        return gs.calculateIt(gs.moodInputs(st?.cnn, st?.aktien, st?.vix, st?.sicher, st?.aaii?.barometer, st?.krypto, st?.wsb, st?.sorgen, zeichen, cot, zusatz))
    }

    @Volatile private var gesamtCache: Pair<Long, app.tryfolio.engine.Gesamtstimmung.Ergebnis>? = null

    private val gesamtLock = kotlinx.coroutines.sync.Mutex()

    // Cache of the overall sentiment without market breadth, only for the widget
    @Volatile private var gesamtCacheWidget: Pair<Long, app.tryfolio.engine.Gesamtstimmung.Ergebnis>? = null

    private val gesamtLockWidget = kotlinx.coroutines.sync.Mutex()

    // Overall sentiment with all fetches (also for the widget), cached for 30 minutes, otherwise last state
    suspend fun overallSentiment(neu: Boolean = false, mitBreite: Boolean = true): app.tryfolio.engine.Gesamtstimmung.Ergebnis? = overallSentimentWithDate(neu, mitBreite)?.second

    // Overall sentiment with the time of its computation, so that an old value is not stamped anew
    suspend fun overallSentimentWithDate(neu: Boolean = false, mitBreite: Boolean = true): Pair<Long, app.tryfolio.engine.Gesamtstimmung.Ergebnis>? = (if (mitBreite) gesamtLock else gesamtLockWidget).withLock {
        val alt = if (mitBreite) gesamtCache else gesamtCacheWidget
        if (!neu && alt != null && System.currentTimeMillis() - alt.first < 1_800_000L) return@withLock alt
        val ergebnis = coroutineScope {
            val st = async { runCatching { marketMoods(neu) }.getOrNull() }
            val sorgen = async { runCatching { worryBarometer() }.getOrNull() }
            val zeichen = async { runCatching { earlyWarning(neu) }.getOrNull() }
            val cot = async { runCatching { positioningData(neu, nur = setOf("sp500", "nasdaq")) }.getOrNull() }
            val zusatz = async { runCatching { sentimentExtras(neu, mitBreite) }.getOrNull() }
            overallSentimentFrom(st.await()?.let { s -> sorgen.await()?.let { s.copy(sorgen = it) } ?: s }, zeichen.await().orEmpty(), cot.await().orEmpty(), zusatz.await().orEmpty())
        }
        if (ergebnis != null) {
            val eintrag = System.currentTimeMillis() to ergebnis
            if (mitBreite) gesamtCache = eintrag else gesamtCacheWidget = eintrag
            eintrag
        } else alt
    }

    data class WeitereSignale(
        val wci: app.tryfolio.engine.WeitereQuellen.Wci?,
        val bahn: app.tryfolio.engine.WeitereQuellen.Bahnwoche?,
        val halbleiter: app.tryfolio.engine.WeitereQuellen.Halbleiter?,
    )

    suspend fun moreSignals(): WeitereSignale = kotlinx.coroutines.coroutineScope {
        val w = async { runCatching { weitere.fetchWci() }.getOrNull() }
        val b = async { runCatching { weitere.fetchRailWeek() }.getOrNull() }
        val h = async { runCatching { weitere.fetchSemiconductors() }.getOrNull() }
        WeitereSignale(w.await(), b.await(), h.await())
    }

    suspend fun fetchJudge(): app.tryfolio.market.WeitereAbrufe.Richter? =
        runCatching { weitere.fetchJudge(settingsFlow.value.keyCourtListener) }.getOrNull()

    fun isBlueskyActive(s: app.tryfolio.data.Settings = settingsFlow.value): Boolean =
        app.tryfolio.engine.WeitereQuellen.cleanedHandle(s.bskyHandle) != null && app.tryfolio.engine.WeitereQuellen.isAppPasswordValid(s.bskyAppPasswort)

    suspend fun blueskyWeek(name: String): app.tryfolio.engine.WeitereQuellen.BlueskyWoche? {
        val s = settingsFlow.value
        if (!isBlueskyActive(s)) return null
        return runCatching { weitere.blueskyWeek(s.bskyHandle, s.bskyAppPasswort, name) }.getOrNull()
    }

    @Volatile private var rotationCache: Pair<Long, app.tryfolio.engine.Branchentrends.Rotation?>? = null

    // Sector rotation from the sector prices, plus VIX and interest rates over one month; remembered for 15 minutes like the prices.
    suspend fun sectorRotation(): app.tryfolio.engine.Branchentrends.Rotation? {
        val now = System.currentTimeMillis()
        rotationCache?.takeIf { now - it.first < 15 * 60_000L }?.let { return it.second }
        val bt = app.tryfolio.engine.Branchentrends
        val k = sectorPrices()
        fun monthOf(s: String): Double? = k[s]?.filter { it.close.isFinite() }?.sortedBy { it.t }?.let { l ->
            val ende = l.lastOrNull() ?: return@let null
            val start = l.lastOrNull { it.t <= ende.t - 30 * 86_400_000L } ?: return@let null
            ende.close - start.close
        }
        val r = bt.computeRotation(k, monthOf("^VIX"), monthOf("^TNX"))
        if (k.isNotEmpty()) rotationCache = now to r
        return r
    }

    private val heatmapZeitCache = ConcurrentHashMap<String, Pair<Long, Map<String, Double>>>()

    // Change in percent over tage for many securities from daily closing prices: one query per 20, four at the same time;
    // cached for 30 minutes.
    private suspend fun periodChanges(symbole: List<String>, tage: Int): Map<String, Double> {
        if (symbole.isEmpty()) return emptyMap()
        val schluessel = "$tage|" + symbole.sorted().joinToString(",").hashCode()
        val now = System.currentTimeMillis()
        heatmapZeitCache[schluessel]?.takeIf { now - it.first < 30 * 60_000L }?.let { return it.second }
        val bereich = when { tage <= 7 -> "1mo"; tage <= 30 -> "3mo"; tage <= 91 -> "6mo"; else -> "1y" }
        val aus = HashMap<String, Double>()
        for (gruppe in symbole.distinct().chunked(20).chunked(4)) {
            val teile = coroutineScope { gruppe.map { c -> async { closingPrices(c, bereich) } }.awaitAll() }
            for (t in teile) for ((s, k) in t) app.tryfolio.engine.Branchentrends.changeBetween(k, tage)?.let { aus[s] = it }
        }
        if (aus.isNotEmpty()) heatmapZeitCache[schluessel] = now to aus
        return aus
    }

    @Volatile private var yahooBewegungCache: Pair<Long, List<String>>? = null

    // The 25 largest gainers and losers of the day each on the US market according to Yahoo, cached for 15 minutes.
    suspend fun yahooMovers(): List<String> {
        val now = System.currentTimeMillis()
        yahooBewegungCache?.takeIf { now - it.first < 15 * 60_000L }?.let { return it.second }
        val l = coroutineScope {
            val hoch = async { runCatching { market.screener("day_gainers") }.getOrDefault(emptyList()) }
            val runter = async { runCatching { market.screener("day_losers") }.getOrDefault(emptyList()) }
            (hoch.await() + runter.await()).distinct().filterNot { it.startsWith("^") }
        }
        if (l.isNotEmpty()) yahooBewegungCache = now to l
        return l.ifEmpty { yahooBewegungCache?.second.orEmpty() }
    }

    // Heatmap over a longer period: tiles like heatmapFor(quelle), color by the change over tage.
    suspend fun heatmapFor(quelle: String, tage: Int): List<HeatmapWert> {
        val heute = heatmapFor(quelle)
        if (tage <= 1 || heute.isEmpty()) return heute
        val aenderung = periodChanges(heute.map { it.symbol }, tage)
        return heute.map { it.copy(aenderung = aenderung[it.symbol]) }
    }

    // Switches in the price chart of the security page: own marks and lines (on by default), expected price range
    // (off by default). Apply to all securities until the app is closed.
    val chartEigeneMarken = MutableStateFlow(true)
    val chartKursspanne = MutableStateFlow(false)

    private val sigmaCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<Double, app.tryfolio.engine.Kursspanne.Quelle>>>()

    // Expected price range over 30 days from kurs: sigma from the implied volatility for 30 days (IV30 of the
    // option chain, the same value as in the sheet „Optionen“), otherwise from the last 60 trading days. Sigma cached
    // for one hour.
    suspend fun priceRange(symbol: String, kurs: Double): app.tryfolio.engine.Kursspanne.Spanne? {
        val ks = app.tryfolio.engine.Kursspanne
        val now = System.currentTimeMillis()
        val wahl = sigmaCache[symbol]?.takeIf { now - it.first < 3_600_000L }?.second ?: run {
            val iv = runCatching {
                market.optionChain(symbol)?.let { (k, l) -> app.tryfolio.engine.Optionsanalyse.evaluate(k, l).iv30 }
            }.getOrNull()
            ks.chooseSigma(iv, null) ?: ks.chooseSigma(null, ks.historicalSigma(dailyCloses(symbol).map { it.close }, tageProJahr = ks.tradingDaysPerYear(Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.CRYPTO)))
        }?.also { sigmaCache[symbol] = now to it } ?: return null
        return ks.spreadOf(kurs, wahl.first, wahl.second)
    }

    // Securities that are counted in the German subreddits: catalog, portfolio and watchlist.
    private fun redditCandidates(): List<app.tryfolio.engine.RedditAuswertung.Kandidat> {
        val ra = app.tryfolio.engine.RedditAuswertung
        val katalog = Symbols.allOf().filter { it.type == AssetType.STOCK || it.type == AssetType.ETF || it.type == AssetType.CRYPTO }
            .map { app.tryfolio.engine.RedditAuswertung.Kandidat(it.symbol, it.name) }
        val a = account.value
        val eigene = a.positions.map { app.tryfolio.engine.RedditAuswertung.Kandidat(it.symbol, it.name) } +
            a.watchlist.map { w -> app.tryfolio.engine.RedditAuswertung.Kandidat(w, Symbols.find(w)?.name ?: w) }
        return (eigene + katalog).filter { !it.symbol.startsWith("^") && !it.symbol.contains('=') }.distinctBy { it.symbol }
    }

    // Most recently read posts per subreddit, cached separately, so that a loud subreddit does not crowd out
    // the others and each is fetched only as often as necessary.
    private val redditSubCache = ConcurrentHashMap<String, Pair<Long, app.tryfolio.market.RedditApi.Verlauf>>()

    // Hours that the German subreddits covered without gaps at the last count, if it was less than 24;
    // otherwise null. Plus the subreddits that were not reachable then.
    @Volatile var redditDeAbdeckung: Int? = null
        private set
    // Tile „KI-Foren“ in the sentiment view (market/KiForenAbruf.kt), cached for three hours; without posts the
    // last state is shown, without a state null.
    class KiForenStand(val ergebnis: app.tryfolio.engine.KiForen.Ergebnis, val fehlend: List<String>)

    @Volatile private var kiForenCache: Pair<Long, KiForenStand>? = null
    private val kiForenAbruf by lazy { app.tryfolio.market.KiForenAbruf(reddit, arctic) }

    suspend fun aiForums(neu: Boolean = false): KiForenStand? {
        val jetzt = System.currentTimeMillis()
        kiForenCache?.takeIf { !neu && jetzt - it.first < 3 * 3_600_000L }?.let { return it.second }
        val s = settingsFlow.value
        val stand = kiForenAbruf.loadFrom(s.keyRedditId, s.keyRedditSecret, jetzt)
        val erg = withContext(Dispatchers.Default) { app.tryfolio.engine.KiForen.evaluate(stand.abrufe, jetzt) }
            ?: return kiForenCache?.second
        val neuer = KiForenStand(erg, stand.fehlend)
        // If forums are missing, the state is valid for only a quarter of an hour
        kiForenCache = (if (stand.fehlend.isEmpty()) jetzt else jetzt - 2 * 3_600_000L - 45 * 60_000L) to neuer
        return neuer
    }

    @Volatile var redditDeFehlt: List<String> = emptyList()
        private set

    private val redditVorstandDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "redditvorstand.json")) }
    private val redditVorstandLock = kotlinx.coroutines.sync.Mutex()

    private fun readRedditBoard(): app.tryfolio.engine.RedditVorstand.Vorstand = runCatching {
        trendJson.decodeFromString(app.tryfolio.engine.RedditVorstand.Vorstand.serializer(), redditVorstandDatei.readFrom().toString(Charsets.UTF_8))
    }.getOrNull() ?: app.tryfolio.engine.RedditVorstand.Vorstand()

    // Posts of a subreddit from the last two days (cached for 15 minutes). Without a new response a
    // fetch from at most one hour ago applies.
    private suspend fun redditSub(sub: String, jetzt: Long, s: app.tryfolio.data.Settings): app.tryfolio.market.RedditApi.Verlauf? {
        redditSubCache[sub]?.takeIf { jetzt - it.first < 15 * 60_000L }?.let { return it.second }
        val v = reddit.fetchNewPostsUntil(sub, jetzt - 2 * 86_400_000L, s.keyRedditId, s.keyRedditSecret, maxSeiten = 10)
        if (v != null) { redditSubCache[sub] = jetzt to v; return v }
        return redditSubCache[sub]?.takeIf { jetzt - it.first < 3_600_000L }?.second
    }

    // Ranking of the German stock-market subreddits: the posts of the last 24 hours from
    // r/wallstreetbetsGER, r/mauerstrassenwetten, r/Aktien and r/Finanzen, read page by page per subreddit,
    // counting which securities are mentioned in them. If for a loud subreddit the interface does not reach 24 hours
    // back, the actual period is in redditDeAbdeckung. The change compared with the 24 hours before
    // comes from the posts or from the stored state of yesterday.
    // In the format of ApeWisdom, so that history and display are the same.
    private suspend fun germanRedditMentions(): List<MarketApi.Erwaehnung> {
        val s = settingsFlow.value
        if (!isRedditActive(s)) return emptyList()
        val ra = app.tryfolio.engine.RedditAuswertung
        val jetzt = System.currentTimeMillis()
        val gelesen = ArrayList<Pair<String, app.tryfolio.market.RedditApi.Verlauf>>()
        for (sub in ra.DEUTSCHE_SUBS) redditSub(sub, jetzt, s)?.let { gelesen += sub to it }
        redditDeFehlt = ra.DEUTSCHE_SUBS.filter { sub -> gelesen.none { it.first == sub } }
        if (gelesen.isEmpty()) return emptyList()
        val beitraege = gelesen.flatMap { it.second.beitraege }
        redditDeutschBeitraege = beitraege
        // Start of the period that all subreddits cover without gaps; null if every list has been read back to 48 hours or
        // to its end
        val beginn = gelesen.filter { !it.second.vollstaendig }.maxOfOrNull { it.second.aeltesteMs ?: jetzt }
        val tag = 86_400_000L
        val voll24 = beginn == null || beginn <= jetzt - tag
        redditDeAbdeckung = if (voll24) null else ((jetzt - beginn!!) / 3_600_000L).toInt()
        val vollstaendig = voll24 && redditDeFehlt.isEmpty()
        val direkt = vollstaendig && beginn == null
        val vorstand = if (vollstaendig && !direkt) redditVorstandLock.withLock { app.tryfolio.engine.RedditVorstand.beforeState(readRedditBoard(), jetzt) } else null
        val kandidaten = redditCandidates()
        val gezaehlt = withContext(Dispatchers.Default) { ra.countThem(beitraege, kandidaten, jetzt, vorstand, direkt) }
        if (vollstaendig) redditVorstandLock.withLock {
            val neu = app.tryfolio.engine.RedditVorstand.rememberIt(readRedditBoard(), jetzt, gezaehlt.associate { it.symbol to it.erwaehnungen })
            redditVorstandDatei.writeOut(trendJson.encodeToString(app.tryfolio.engine.RedditVorstand.Vorstand.serializer(), neu).toByteArray(Charsets.UTF_8))
        }
        return gezaehlt.mapIndexed { i, z -> MarketApi.Erwaehnung(i + 1, z.symbol, z.name, z.erwaehnungen, z.punkte, null, z.vorher) }
    }

    // Mentions of a security per hour of the last 24 hours (oldest first) from the most recently read posts of the
    // German subreddits; null as long as none are read.
    fun redditDeHours(symbol: String, name: String): List<Int>? {
        val beitraege = redditDeutschBeitraege.takeIf { it.isNotEmpty() } ?: return null
        val sucher = app.tryfolio.engine.RedditAuswertung.Sucher(app.tryfolio.engine.RedditAuswertung.Kandidat(symbol, name))
        val zeiten = beitraege.distinctBy { it.id }.filter { sucher.isFoundIn(it.titel + "\n" + it.text) }.map { it.zeit }
        return app.tryfolio.engine.Verlaufsdarstellung.bucketIndices(zeiten, System.currentTimeMillis(), 24, 3_600_000L)
    }

    // Most mentioned securities on Reddit according to ApeWisdom, cached for 20 minutes; empty without a response.
    // filter: all-stocks, wallstreetbets, stocks, investing, all-crypto and others (https://apewisdom.io/api/).
    // Under RedditAuswertung.QUELLE the app with own Reddit access counts the German subreddits itself.
    suspend fun redditTrends(filter: String = "all-stocks", neu: Boolean = false): List<MarketApi.Erwaehnung> {
        val now = System.currentTimeMillis()
        redditCaches[filter]?.takeIf { !neu && now - it.first < 20 * 60_000L }?.let { return it.second }
        val liste = if (filter == app.tryfolio.engine.RedditAuswertung.QUELLE) runCatching { germanRedditMentions() }.getOrDefault(emptyList())
            else runCatching { market.apeWisdom(filter) }.getOrDefault(emptyList())
        if (liste.isNotEmpty()) {
            redditCaches[filter] = now to liste
            if (filter == app.tryfolio.engine.RedditAuswertung.QUELLE) scope.launch { runCatching { notifyRedditTrends(liste) } }
            runCatching { recordTrend(filter, liste, now) }
        }
        return liste.ifEmpty { redditCaches[filter]?.second.orEmpty() }
    }

    // History of Reddit mentions: ApeWisdom only gives 24 hours, the app records them per day
    private val trendDatei by lazy { app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "trends.json")) }
    private val trendJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val trendLock = kotlinx.coroutines.sync.Mutex()
    private val _trendArchiv = MutableStateFlow<app.tryfolio.engine.Trendverlauf.Archiv?>(null)

    // The recorded history (read from the file on first access); empty as long as nothing is recorded.
    suspend fun trendArchive(): app.tryfolio.engine.Trendverlauf.Archiv = trendLock.withLock { loadTrendArchive() }

    private fun loadTrendArchive(): app.tryfolio.engine.Trendverlauf.Archiv =
        _trendArchiv.value ?: (runCatching {
            trendJson.decodeFromString(app.tryfolio.engine.Trendverlauf.Archiv.serializer(), trendDatei.readFrom().toString(Charsets.UTF_8))
        }.getOrNull() ?: app.tryfolio.engine.Trendverlauf.Archiv()).also { _trendArchiv.value = it }

    private suspend fun recordTrend(filter: String, liste: List<MarketApi.Erwaehnung>, jetzt: Long) = trendLock.withLock {
        val neu = app.tryfolio.engine.Trendverlauf.enterInto(
            loadTrendArchive(), filter, app.tryfolio.engine.Trendverlauf.dayOf(jetzt),
            liste.map { app.tryfolio.engine.Trendverlauf.Messung(it.ticker, it.name, it.erwaehnungen, it.erwaehnungenVorher) }, jetzt,
        )
        _trendArchiv.value = neu
        trendDatei.writeOut(trendJson.encodeToString(app.tryfolio.engine.Trendverlauf.Archiv.serializer(), neu).toByteArray(Charsets.UTF_8))
    }

    // Daily and weekly review: in the evening of every trading day, collected in rueckblicke.json
    // [0.85] One file per portfolio (main portfolio: rueckblicke.json), so that the reviews of several portfolios do not mix.
    private val rueckblickDatei get() = app.tryfolio.plattform.SichereDatei(
        app.tryfolio.data.DepotVerwaltung085.reviewFile(store.ordner, store.depotVerzeichnis.value.aktiv),
    )

    // [0.85] After switching or restoring the active portfolio: discard derived states, reread the reviews of the new
    // portfolio, point price subscriptions and widgets to the new portfolio.
    fun portfolioSwitched() {
        partsCache.clear()
        _rueckblicke.value = null
        syncTracked()
        pushWidgets()
    }
    private val rueckblickLock = kotlinx.coroutines.sync.Mutex()
    private val _rueckblicke = MutableStateFlow<app.tryfolio.engine.Tagesrueckblick.Archiv?>(null)

    // The collected reviews, newest first; null as long as they are not read (loadDailyReviews).
    val rueckblicke: StateFlow<app.tryfolio.engine.Tagesrueckblick.Archiv?> = _rueckblicke.asStateFlow()

    suspend fun loadDailyReviews(): app.tryfolio.engine.Tagesrueckblick.Archiv = rueckblickLock.withLock { reviewArchive() }

    private fun reviewArchive(): app.tryfolio.engine.Tagesrueckblick.Archiv {
        _rueckblicke.value?.let { return it }
        val roh = runCatching { rueckblickDatei.readFrom() }.getOrNull()
        // Encrypted and still locked: show empty, remember nothing, write nothing
        if (store.isLockedFor(roh)) return app.tryfolio.engine.Tagesrueckblick.Archiv()
        val a = roh?.let { r ->
            runCatching { trendJson.decodeFromString(app.tryfolio.engine.Tagesrueckblick.Archiv.serializer(), store.unwrapData(r)!!.toString(Charsets.UTF_8)) }.getOrNull()
        } ?: app.tryfolio.engine.Tagesrueckblick.Archiv()
        _rueckblicke.value = a
        return a
    }

    private fun saveReviewArchive(a: app.tryfolio.engine.Tagesrueckblick.Archiv) {
        if (store.isLockedFor(runCatching { rueckblickDatei.readFrom() }.getOrNull())) return
        _rueckblicke.value = a
        rueckblickDatei.writeOut(store.wrapData(trendJson.encodeToString(app.tryfolio.engine.Tagesrueckblick.Archiv.serializer(), a).toByteArray(Charsets.UTF_8)))
    }

    // After switching the lock on or off, rewrite the reviews in the matching format.
    private suspend fun repackReviews() = rueckblickLock.withLock { saveReviewArchive(reviewArchive()) }

    // Markets of the positions in the portfolio (without positions the US exchange): after their close the review is final.
    private fun reviewMarkets(): List<String> = app.tryfolio.engine.Tagesrueckblick.marketsOfPositions(
        account.value.positions.filter { !it.isDerivative && it.qty > 0 }.map { it.symbol },
    )

    // If a review is due (weekdays from the chosen time, in the morning for the previous day), it is created, collected
    // and notified, on Fridays plus the weekly review. In the foreground every five minutes, in the background with the
    // news.
    suspend fun checkReview() {
        // Morning report and week preview (off by default) run with the same check
        runCatching { checkReports(notifier) }
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.tagesrueckblick || store.gesperrt.value) return
        val jetzt = System.currentTimeMillis()
        val tr = app.tryfolio.engine.Tagesrueckblick
        val maerkte = reviewMarkets()
        // Before the markets close the review counts as provisional and is replaced afterwards, without a second notification
        var ersetzt = false
        val depot = store.depotVerzeichnis.value.aktiv
        val r = rueckblickLock.withLock {
            val tag = tr.dueOnes(jetzt, reviewArchive(), ab = s.rueckblickMinute, maerkte = maerkte) ?: return
            val vorher = reviewArchive().tage.firstOrNull { it.tag == tag }
            val r = buildReview(tag, jetzt, vorlaeufig = tr.shouldScheduleProvisional(jetzt, tag, maerkte), s) ?: return
            // Portfolio switched in the meantime: the review does not belong in the archive of the new one
            if (store.depotVerzeichnis.value.aktiv != depot) return
            ersetzt = vorher != null && vorher.vorlaeufig && vorher.erstellt >= tr.scheduledTime(tag, s.rueckblickMinute)
            saveReviewArchive(tr.enterInto(reviewArchive(), r))
            r
        }
        if (!s.notifications || !s.rueckblickMitteilung) return
        val n = notifier ?: return
        I18n.lang = s.sprache
        if (!ersetzt) n.notify(Notifier.CHANNEL_RUECKBLICK, S.rbMitteilungTitel(Fmt.dayMonth(app.tryfolio.engine.Tagesrueckblick.startOf(r.tag))), reviewSummary(r, runCatching { eveningExtras(r) }.getOrDefault(emptyList())), ziel = "rueckblick")
        // The weekly summary only comes with the final Friday
        if (!r.vorlaeufig && app.tryfolio.engine.Tagesrueckblick.isFriday(r.tag)) {
            val montag = app.tryfolio.engine.Tagesrueckblick.mondayOf(r.tag)
            val w = app.tryfolio.engine.Tagesrueckblick.groupByWeek(reviewArchive()).firstOrNull { it.montag == montag } ?: return
            n.notify(
                Notifier.CHANNEL_RUECKBLICK,
                S.rbWochenTitel(Fmt.dayMonth(app.tryfolio.engine.Tagesrueckblick.startOf(w.montag)), Fmt.dayMonth(app.tryfolio.engine.Tagesrueckblick.startOf(w.freitag))),
                weekSummary(w), ziel = "rueckblick",
            )
        }
    }

    // [0.73] Notification "Betrifft dein Depot": at most one per day, only for events that affect the named securities in the portfolio
    // (WeltMeldung). Chokepoints come from memory or the cached fetch, tension areas only from
    // memory.
    suspend fun checkWorldNews() {
        val s = settingsFlow.value
        val n = notifier ?: return
        if (!s.mitteilungWelt || !s.notifications || store.gesperrt.value) return
        val engine = app.tryfolio.engine.WeltMeldung
        val jetzt = System.currentTimeMillis()
        val heute = jetzt / 86_400_000L
        val datei = app.tryfolio.plattform.SichereDatei(java.io.File(store.ordner, "welt-mitteilung.json"))
        val gemerkt = withContext(Dispatchers.IO) { runCatching { engine.readFrom(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() } ?: app.tryfolio.engine.WeltMeldung.Gemerkt()
        if (gemerkt.tag == heute) return
        val (depot, _) = impactHoldings()
        if (depot.isEmpty()) return
        val u = runCatching { storedChokepoints() }.getOrNull() ?: runCatching { chokepointOverview() }.getOrNull()
        val spannungen = storedTensions()
        val m = engine.pickFrom(app.tryfolio.engine.Einflussverzeichnis.geladen, engine.eventList(u, spannungen), depot, gemerkt, heute) ?: return
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(engine.writeOut(engine.rememberIt(gemerkt, m, heute)).toByteArray(Charsets.UTF_8)) } }
        I18n.lang = s.sprache
        val kennung = m.ereignis.groesse.substringAfter(':')
        val was = if (m.ereignis.typ == app.tryfolio.engine.Einflussverzeichnis.Typ.ENGPASS)
            S.mtWorldBottleneck(S.engName(kennung), Fmt.signedPct(m.ereignis.wert, 0))
        else S.mtWorldTension(S.spName(kennung), Fmt.num(m.ereignis.wert, 1))
        n.notify(Notifier.CHANNEL_WELT, S.mtWelt, S.mtWorldText(was, S.mtWorldValues(m.namen, m.rest)), ziel = "wirkung/" + m.ereignis.groesse)
    }

    // Create today's review now (by hand); before the chosen time it counts as provisional and is then replaced.
    suspend fun createReviewNow(): Boolean {
        val s = settingsFlow.value
        val jetzt = System.currentTimeMillis()
        val depot = store.depotVerzeichnis.value.aktiv
        return rueckblickLock.withLock {
            val vorlaeufig = app.tryfolio.engine.Tagesrueckblick.isProvisional(jetzt, s.rueckblickMinute)
            val r = buildReview(app.tryfolio.engine.Tagesrueckblick.dayOf(jetzt), jetzt, vorlaeufig, s) ?: return@withLock false
            if (store.depotVerzeichnis.value.aktiv != depot) return@withLock false
            saveReviewArchive(app.tryfolio.engine.Tagesrueckblick.enterInto(reviewArchive(), r))
            true
        }
    }

    // Review of a day for the trading calendar: the stored one, otherwise for a past trading day one created
    // after the fact, which stays in the archive. Null if no prices are reachable for it.
    suspend fun reviewForDay(tag: Long): app.tryfolio.engine.Tagesrueckblick.Rueckblick? {
        loadDailyReviews().tage.firstOrNull { it.tag == tag }?.let { return it }
        val depot = store.depotVerzeichnis.value.aktiv
        return rueckblickLock.withLock {
            reviewArchive().tage.firstOrNull { it.tag == tag }?.let { return@withLock it }
            val r = reviewRetroactively(tag) ?: return@withLock null
            if (store.depotVerzeichnis.value.aktiv != depot) return@withLock null
            saveReviewArchive(app.tryfolio.engine.Tagesrueckblick.enterInto(reviewArchive(), r))
            r
        }
    }

    // Stock splits of the securities from imported portfolios (import), whose bookings before the split still carry the old share count.
    // Fetched only for symbols with import bookings before today, cached for one day; without network it stays
    // with what is already remembered.
    private suspend fun importSplits(konto: Account): Map<String, List<app.tryfolio.engine.Splits.Split>> {
        val jetzt = System.currentTimeMillis()
        val heute = jetzt / 86_400_000L * 86_400_000L
        val symbole = konto.transactions
            .filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.via.startsWith("IMPORT") && it.ts < heute && it.symbol.isNotBlank() && !it.symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS) }
            .map { it.symbol }.distinct()
        val fehlend = symbole.filter { (splitCache[it]?.first ?: 0L) < jetzt - 24 * 3_600_000L }
        if (fehlend.isNotEmpty()) {
            val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
            coroutineScope {
                fehlend.map { sym -> async { gleichzeitig.withPermit { runCatching { market.splits(sym) }.getOrNull()?.let { splitCache[sym] = jetzt to it } } } }.awaitAll()
            }
        }
        return symbole.associateWith { splitCache[it]?.second.orEmpty() }.filterValues { it.isNotEmpty() }
    }

    // Split lists for filings with price and share count in the unit of their day (copytrading): cached for one day per
    // symbol, four fetches at the same time; everything known also goes to SplitFaktoren. Without network the
    // state stays as it is.
    // Already fetched splits of a security without a fetch (events in the chart); null as long as none are there.
    fun cachedSplits(symbol: String): List<app.tryfolio.engine.Splits.Split>? = splitCache[symbol]?.second

    suspend fun fetchSplits(symbole: Collection<String>) {
        val jetzt = System.currentTimeMillis()
        val alle = symbole.filter { it.isNotBlank() }.distinct()
        for (sym in alle) splitCache[sym]?.let { app.tryfolio.engine.SplitFaktoren.setTo(sym, it.second) }
        val fehlend = alle.filter { (splitCache[it]?.first ?: 0L) < jetzt - 24 * 3_600_000L }
        if (fehlend.isEmpty()) return
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
        coroutineScope {
            fehlend.map { sym ->
                async {
                    gleichzeitig.withPermit {
                        runCatching { market.splits(sym) }.getOrNull()?.let {
                            splitCache[sym] = jetzt to it
                            app.tryfolio.engine.SplitFaktoren.setTo(sym, it)
                        }
                    }
                }
            }.awaitAll()
        }
    }

    // Past prices do not change: remembered for six hours, per symbol and period.
    private val tagesKurseCache = ConcurrentHashMap<String, Pair<Long, List<Candle>>>()

    // Daily closing prices of several symbols, only the missing ones are fetched (20 per request).
    private suspend fun batchedDailyPrices(symbole: List<String>, zeitraum: String): Map<String, List<Candle>> {
        val jetzt = System.currentTimeMillis()
        val aus = HashMap<String, List<Candle>>()
        val fehlend = symbole.distinct().filter { sym ->
            val c = tagesKurseCache["$sym|$zeitraum"]?.takeIf { jetzt - it.first < 6 * 3_600_000L }
            if (c != null) aus[sym] = c.second
            c == null
        }
        for (gruppe in fehlend.chunked(20)) {
            val antwort = runCatching { market.closingPrices(gruppe, zeitraum) }.getOrDefault(emptyMap())
            for ((sym, kerzen) in antwort) { tagesKurseCache["$sym|$zeitraum"] = jetzt to kerzen; aus[sym] = kerzen }
        }
        return aus
    }

    // Review for a past day: holdings from the bookings, daily changes from daily prices, markets and
    // sectors from the index prices, headlines only as far as they are still available locally. Computed off the UI thread.
    private suspend fun reviewRetroactively(tag: Long): app.tryfolio.engine.Tagesrueckblick.Rueckblick? {
        val tr = app.tryfolio.engine.Tagesrueckblick
        val jetzt = System.currentTimeMillis()
        if (tag >= tr.dayOf(jetzt)) return null
        val zeitraum = tr.fetchRange(tag, jetzt) ?: return null
        val konto = account.value
        val splits = importSplits(konto)
        val bestand = withContext(Dispatchers.Default) { tr.holdingsOnDay(konto, tag, splits = splits) }
        val indizes = tr.MAERKTE.map { it.third } + app.tryfolio.engine.Branchentrends.BRANCHEN.map { it.symbol }
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
        val (marktKurse, kurse) = coroutineScope {
            val m = async { batchedDailyPrices(indizes, zeitraum) }
            val k = bestand.map { b -> async { gleichzeitig.withPermit { b.symbol to dailyCloses(b.symbol) } } }.awaitAll().toMap()
            m.await() to k
        }
        val s = settingsFlow.value
        runCatching { news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf = Rss.NUR_ANSICHT, nurEnglisch = s.nurEnglischeQuellen)) }
        val nachrichten = news.stand.value.eintraege.filter { !Rss.isViewOnly(it) }
        return withContext(Dispatchers.Default) { tr.reviewForPastDay(tag, jetzt, bestand, kurse, marktKurse, nachrichten, nurEnglisch = s.wichtigNurEnglisch) }
    }

    // Collect data of the day: markets and portfolio from the batch query, headlines of the feeds and per moved security.
    private suspend fun buildReview(tag: Long, jetzt: Long, vorlaeufig: Boolean, s: Settings): app.tryfolio.engine.Tagesrueckblick.Rueckblick? {
        val tr = app.tryfolio.engine.Tagesrueckblick
        runCatching { news.loadFrom(NewsRepository.Auftrag(activeNewsSources(s), s.sprache == Lang.DE, ohneAbruf = Rss.NUR_ANSICHT, nurEnglisch = s.nurEnglischeQuellen)) }
        val konto = account.value
        val einfach = konto.positions.filter { !it.isDerivative && it.qty > 0 }
        val branchenEtfs = app.tryfolio.engine.Branchentrends.BRANCHEN.map { it.symbol }
        val q = runCatching {
            market.snapshot((tr.MAERKTE.map { it.third } + einfach.map { it.symbol } + branchenEtfs + konto.watchlist).distinct(), 10 * 60_000L)
        }.getOrDefault(emptyMap())
        // Only today's movement: before trading starts the index otherwise showed the change of the last session (901)
        // Provisional: only today's movement; markets without a price from today are missing (otherwise the last session is shown).
        fun reviewMove(k: Quote): Double? = if (vorlaeufig) k.todayPct(jetzt) else k.takeIf { it.prevClose > 0 }?.changePct
        val markt = tr.MAERKTE.mapNotNull { (k, _, sym) -> q[sym]?.let { reviewMove(it) }?.let { app.tryfolio.engine.Tagesrueckblick.Markt(k, it) } }
        // Without prices (no network) no review; the next attempt comes with the next check
        if (markt.isEmpty()) return null
        // All valued positions of the home page (stocks, ETFs, crypto, currencies, bonds, derivatives, also short sales),
        // with the same prices and the same daily change as the home page; before, securities without a price in the fresh fetch were missing (3401)
        val positionen = valuation.value.positions.filter { it.qty != 0.0 && it.price.isFinite() }.groupBy { vp ->
            if (vp.position.isDerivative) vp.key else vp.position.symbol
        }.map { (sym, l) ->
            val vp = l.first()
            val name = vp.position.name.ifBlank { q[sym]?.name?.ifBlank { null } ?: sym }
            val begriffe = if (vp.position.isDerivative) app.tryfolio.market.Wichtig.portfolioSearchTerms(listOf(name), emptyList())
                else app.tryfolio.market.Wichtig.portfolioSearchTerms(listOf(name), listOf(sym))
            app.tryfolio.engine.Tagesrueckblick.Position(sym, name, l.sumOf { it.value }, l.sumOf { it.dayChange }, begriffe, q[sym]?.marketTime ?: 0L)
        }
        // Sectors of the day, large stocks on the market (like the heatmap) and the watchlist
        val branchen = branchenEtfs.mapNotNull { sym -> q[sym]?.let { reviewMove(it) }?.let { app.tryfolio.engine.Tagesrueckblick.Markt(sym, it) } }
        val marktwerte = runCatching { heatmapFor(HeatmapQuelle.MARKT) }.getOrDefault(emptyList())
            .mapNotNull { w -> w.aenderung?.let { app.tryfolio.engine.Tagesrueckblick.Spitze(w.symbol, w.name, it) } }
        val merkliste = konto.watchlist.mapNotNull { sym ->
            val k = q[sym]?.takeIf { it.prevClose > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Tagesrueckblick.Spitze(sym, app.tryfolio.market.Symbols.find(sym)?.name ?: k.name.ifBlank { sym }, k.changePct)
        }
        // News per security for the strongest movements in the portfolio, the leaders on the market and the watchlist
        val beweger = positionen.filter { kotlin.math.abs(it.prozent) >= tr.MIN_PROZENT }.sortedByDescending { kotlin.math.abs(it.aenderung) }.take(tr.BEWEGUNGEN)
            .map { it.symbol }.filter { s -> einfach.any { it.symbol == s } }
        val spitzen = tr.topDailyMovers(marktwerte, hoch = true) + tr.topDailyMovers(marktwerte, hoch = false) +
            tr.watchlistSelection(merkliste, positionen.map { it.symbol }.toSet())
        val eigene = kotlinx.coroutines.coroutineScope {
            (beweger + spitzen.map { it.symbol }).distinct().map { sym ->
                async {
                    sym to runCatching { newsFor(sym) }.getOrDefault(emptyList()).map { n ->
                        Rss.Eintrag(n.title, n.link, n.published, n.summary, herausgeber = n.source, quelle = n.source)
                    }
                }
            }.awaitAll().toMap()
        }
        // The same daily change as on the home page (2562: review said -1.3 %, the home page -0.5 %)
        val bew = valuation.value
        val vorgabe = if (bew.positions.isNotEmpty() && bew.securities > 0 && positionen.isNotEmpty()) bew.dayChange to bew.dayChangePct else null
        return tr.buildOverview(tag, jetzt, markt, positionen, news.stand.value.eintraege.filter { !Rss.isViewOnly(it) }, eigene, vorlaeufig,
            branchen = branchen, marktwerte = marktwerte, merkliste = merkliste, nurEnglisch = settingsFlow.value.wichtigNurEnglisch, depotVorgabe = vorgabe,
            sigmen = runCatching { reviewSigmas(positionen) }.getOrDefault(emptyMap()))
    }

    // Short version for the notification: the summary of the day, plus the most important headline.
    private fun reviewSummary(r: app.tryfolio.engine.Tagesrueckblick.Rueckblick, zusatz: List<String> = emptyList()): String {
        val zeilen = mutableListOf(app.tryfolio.ui.reviewConclusion(r, branchen = false))
        zeilen += zusatz
        r.bewegungen.firstOrNull()?.grund?.let { zeilen += S.rbWahrscheinlichKurz(it.titel).replaceFirstChar { c -> c.uppercase() } }
        r.nachrichten.firstOrNull()?.let { if (r.bewegungen.firstOrNull()?.grund?.titel != it.titel) zeilen += "• " + it.titel }
        return zeilen.filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun weekSummary(w: app.tryfolio.engine.Tagesrueckblick.Woche): String = app.tryfolio.ui.weeklyConclusion(w, branchen = false)

    // The sources of the trends on Reddit (ApeWisdom filters): all stock subreddits, r/wallstreetbets, crypto.
    val trendQuellen = listOf("all-stocks", "wallstreetbets", "all-crypto")

    // In the background (about every 30 minutes with the news): keep writing the history, at most every six
    // hours per source and only if the trends have already been opened once (then a history exists).
    suspend fun recordTrends() {
        val a = trendArchive()
        if (a.tage.isEmpty()) return
        val jetzt = System.currentTimeMillis()
        for (q in trendQuellen) if (jetzt - (a.abgerufen[q] ?: 0L) > 6 * 3_600_000L) runCatching { redditTrends(q, neu = true) }
        // German subreddits with own access: every two hours, plus the notice about own securities that are discussed a lot
        val q = app.tryfolio.engine.RedditAuswertung.QUELLE
        if (isRedditActive() && jetzt - (a.abgerufen[q] ?: 0L) > 2 * 3_600_000L) runCatching { redditTrends(q, neu = true) }
    }

    // Notification when a security from portfolio or watchlist is suddenly discussed a lot in the German subreddits:
    // at least 5 mentions in 24 hours and at least three times as many as in the 24 hours before;
    // at most once per day per security.
    suspend fun notifyRedditTrends(liste: List<MarketApi.Erwaehnung>) {
        val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
        if (!s.notifications || liste.isEmpty()) return
        val n = notifier ?: return
        val konto = account.value
        val eigene = (konto.positions.map { it.symbol } + konto.watchlist).map { app.tryfolio.engine.Trendverlauf.normal(it) }.toSet()
        val heute = app.tryfolio.engine.Trendverlauf.dayOf(System.currentTimeMillis())
        val schon = s.redditGemeldet.split(',').filter { it.endsWith(":$heute") }.map { it.substringBefore(':') }.toSet()
        val melden = liste.filter { e ->
            val k = app.tryfolio.engine.Trendverlauf.normal(e.ticker)
            val vorher = e.erwaehnungenVorher
            k in eigene && k !in schon && vorher != null && e.erwaehnungen >= 5 && e.erwaehnungen >= 3 * maxOf(vorher, 1)
        }
        if (melden.isEmpty()) return
        settings.update { it.copy(redditGemeldet = (schon + melden.map { e -> app.tryfolio.engine.Trendverlauf.normal(e.ticker) }).joinToString(",") { k -> "$k:$heute" }) }
        I18n.lang = s.sprache
        val eigeneSymbole = (konto.positions.map { it.symbol } + konto.watchlist).associateBy { app.tryfolio.engine.Trendverlauf.normal(it) }
        for (e in melden.take(3)) n.notify(Notifier.CHANNEL_NEWS, S.redditAlertTitle(e.name.ifBlank { e.ticker }), withQuoteLine(S.redditAlertText(e.erwaehnungen, e.erwaehnungenVorher ?: 0), eigeneSymbole[app.tryfolio.engine.Trendverlauf.normal(e.ticker)]?.let { quoteLine(it) }), null, app.tryfolio.data.WidgetZiel.instrumentLink(e.ticker))
    }

    private var yahooTrendCache: Pair<Long, List<Quote>>? = null

    // Symbols of the trend list that come from CoinGecko; empty as long as Yahoo delivers the list
    @Volatile var trendAusCoinGecko: Set<String> = emptySet()
        private set

    // Securities currently in demand on Yahoo Finance: the most viewed of the own region and the USA, plus
    // the most traded US stocks; with price. Cached for 15 minutes.
    suspend fun yahooTrends(): List<Quote> {
        val now = System.currentTimeMillis()
        yahooTrendCache?.takeIf { now - it.first < 15 * 60_000L }?.let { return it.second }
        val region = settingsFlow.value.land.ifBlank { "DE" }.uppercase()
        val symbole = coroutineScope {
            val eigene = async { if (region != "US") runCatching { market.trending(region) }.getOrDefault(emptyList()) else emptyList() }
            val us = async { runCatching { market.trending("US") }.getOrDefault(emptyList()) }
            val aktiv = async { runCatching { market.screener("most_actives") }.getOrDefault(emptyList()) }
            (eigene.await() + us.await() + aktiv.await().take(10)).distinct().filterNot { it.startsWith("^") }.take(30)
        }
        // [0.81] If Yahoo's trend list is empty: trending coins (CoinGecko) and most read company articles of Wikipedia
        val alle = symbole.ifEmpty { runCatching { market.trendFallback(if (settingsFlow.value.sprache == Lang.DE) "de" else "en") }.getOrDefault(emptyList()) }
        if (alle.isEmpty()) return yahooTrendCache?.second.orEmpty()
        trendAusCoinGecko = if (symbole.isEmpty()) market.coinGeckoTrendSymbols() else emptySet()
        val kurse = runCatching { market.snapshot(alle) }.getOrDefault(emptyMap())
        val liste = alle.mapNotNull { kurse[it] }
        if (liste.isNotEmpty()) yahooTrendCache = now to liste
        return liste
    }

    // Interest in a security on Wikipedia: average and change, plus the views per day (oldest first).
    data class WikiInteresse(val wert: app.tryfolio.engine.Interesse.Wert, val aufrufe: List<Int>)

    private val wikiCache = ConcurrentHashMap<String, Pair<Long, WikiInteresse?>>()

    // Interest in a security on Wikipedia: views of the last seven days against
    // the four weeks before, without bots. Null without a known article or without data; cached for six hours.
    suspend fun wikiInterestFor(symbol: String): WikiInteresse? {
        val now = System.currentTimeMillis()
        wikiCache[symbol]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return it.second }
        val info = companies.value[symbol] ?: return null
        val (sprache, url) = when {
            info.articleEn.isNotBlank() -> "en" to info.articleEn
            info.articleDe.isNotBlank() -> "de" to info.articleDe
            else -> return null
        }
        val artikel = url.substringAfter("/wiki/", "").takeIf { it.isNotBlank() } ?: return null
        val aufrufe = runCatching { market.wikiPageViews(sprache, artikel) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val aus = app.tryfolio.engine.Interesse.calculate(aufrufe)?.let { WikiInteresse(it, aufrufe) }
        wikiCache[symbol] = now to aus
        return aus
    }

    // Daily closing prices of the sector ETFs (engine.Branchentrends) over one year, for up to six months;
    // cached for 15 minutes.
    suspend fun sectorPrices(neu: Boolean = false): Map<String, List<Candle>> {
        val now = System.currentTimeMillis()
        branchenCache?.takeIf { !neu && now - it.first < 15 * 60_000L }?.let { return it.second }
        val aus = HashMap<String, List<Candle>>()
        // Plus VIX and ten-year US yield for the sector rotation, in the same fetch
        (app.tryfolio.engine.Branchentrends.BRANCHEN.map { it.symbol } + listOf("^VIX", "^TNX")).chunked(20).forEach { aus.putAll(closingPrices(it, "1y")) }
        if (aus.isNotEmpty()) branchenCache = now to aus
        return aus.ifEmpty { branchenCache?.second.orEmpty() }
    }

    // Daily closing prices over up to ten years (EUR), empty without data.
    suspend fun dailyCloses(symbol: String): List<Candle> = runCatching { market.daily(symbol) }.getOrDefault(emptyList())

    // Like dailyCloses, but as value of the position: a currency holding is foreign currency against euro, its euro value is 1 / rate.
    // The series of the pair is therefore inverted, otherwise crash test, risk and correlation would have the wrong direction.
    suspend fun positionPrices(symbol: String): List<Candle> = invertedForexIfNeeded(symbol, dailyCloses(symbol))

    suspend fun positionHistory(symbol: String): List<Candle> = invertedForexIfNeeded(symbol, longHistory(symbol))

    // Total return instead of price (dividends reinvested on the ex-date, engine/Gesamtrendite): same period and same currency
    // as dailyCloses, longHistory and nativePrices, but an index from the first price. For return, volatility, drawdown,
    // beta and correlation over time. Where a price, high or low is needed (stop, cost basis, metrics per price), it stays with the price series.
    suspend fun dailyTotalReturn(symbol: String): List<Candle> =
        runCatching { market.dailyTotalReturn(symbol) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())

    suspend fun longHistoryTotalReturn(symbol: String): List<Candle> =
        runCatching { market.earlyTotalReturn(symbol) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())

    suspend fun nativeTotalReturnPrices(symbol: String): List<Candle> =
        runCatching { market.nativeTotalReturn(symbol) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())

    // Like positionPrices and positionHistory, as total return (currency pairs pay nothing, they are only inverted).
    suspend fun positionTotalReturn(symbol: String): List<Candle> = invertedForexIfNeeded(symbol, dailyTotalReturn(symbol))

    suspend fun positionTotalReturnHistory(symbol: String): List<Candle> = invertedForexIfNeeded(symbol, longHistoryTotalReturn(symbol))

    private fun invertedForexIfNeeded(symbol: String, kerzen: List<Candle>): List<Candle> =
        if (app.tryfolio.engine.Devisen.isForexPair(symbol)) app.tryfolio.engine.Devisen.invertedCandles(kerzen) else kerzen

    // All daily prices since the start of the listing (trading currency), empty without data.
    suspend fun fullPriceHistory(symbol: String): List<Candle> = runCatching { market.fullPriceHistory(symbol) }.getOrDefault(emptyList())

    // Dividend dates of a security (ex-dates, EUR per share) of the last year. Like dividendPastPayments: an empty
    // response is remembered for only 30 minutes, an error not at all, a cancellation (page left) passes through.
    // leerNeu: a remembered empty response then does not apply (the events sheet asks once more, a short outage of the source
    // otherwise made all dividends be missing for half an hour).
    suspend fun dividendsFor(symbol: String, leerNeu: Boolean = false): List<MarketApi.DividendEvent> {
        val now = System.currentTimeMillis()
        dividendCache[symbol]?.takeIf { !isDividendStale(it, now) && !(leerNeu && it.second.isEmpty()) }?.let { return it.second }
        val list = try { market.dividends(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            return dividendCache[symbol]?.second.orEmpty()
        }
        dividendCache[symbol] = now to list
        return list
    }

    // Remembered dividends are stale: after twelve hours, an empty response already after 30 minutes.
    private fun isDividendStale(e: Pair<Long, List<MarketApi.DividendEvent>>, now: Long): Boolean =
        now - e.first >= if (e.second.isEmpty()) 30 * 60_000L else 12 * 3_600_000L

    // [0.75] Dividends of the last two years for the forecast (tool, calendar, widget): enough lead to recognize an
    // ex-date that falls later this year than in the previous year (PortfolioTools.expectedDividends). Remembered like
    // dividendsFor.
    private val dividendPrognoseCache = ConcurrentHashMap<String, Pair<Long, List<MarketApi.DividendEvent>>>()
    suspend fun dividendForecast(symbol: String): List<MarketApi.DividendEvent> {
        val now = System.currentTimeMillis()
        dividendPrognoseCache[symbol]?.takeIf { !isDividendStale(it, now) }?.let { return it.second }
        val list = try { market.dividends(symbol, "2y") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            return dividendPrognoseCache[symbol]?.second.orEmpty()
        }
        dividendPrognoseCache[symbol] = now to list
        return list
    }

    // Dividends of the last ten years (EUR per share at today's rate) for the compact dividend view, remembered for 12 hours.
    private val dividendVerlaufCache = ConcurrentHashMap<String, Pair<Long, List<MarketApi.DividendEvent>>>()
    suspend fun dividendPastPayments(symbol: String): List<MarketApi.DividendEvent> {
        val now = System.currentTimeMillis()
        // Remember empty responses for only 30 minutes, then a new attempt
        dividendVerlaufCache[symbol]?.let { (zeit, liste) ->
            if (now - zeit < if (liste.isEmpty()) 30 * 60_000L else 12 * 3_600_000L) return liste
        }
        // A cancellation (page left) is not remembered as an empty response
        val list = try { market.dividendHistory(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        // An empty response does not replace a good list; the next attempt in half an hour
        dividendVerlaufCache[symbol]?.second?.takeIf { list.isEmpty() && it.isNotEmpty() }?.let { alt ->
            dividendVerlaufCache[symbol] = now - 12 * 3_600_000L + 30 * 60_000L to alt
            return alt
        }
        dividendVerlaufCache[symbol] = now to list
        return list
    }

    // Price history of a derivative from the history of the underlying (see DerivatVerlauf). A knocked-out product
    // shows the day up to the knock-out; factor certificates are modeled from the daily returns of the underlying backwards
    // from today's price.
    suspend fun derivativeSeries(d: Derivative, range: Range): Series {
        val base = market.series(d.underlying, range)
        if (base.candles.isEmpty()) return Series(emptyList())
        val q = quotes.value[d.underlying]
        val fx = q?.fx ?: 1.0
        val rate = riskFree
        // The modeled history of a factor certificate or warrant applies to the whole period, both have
        // no barrier. A knock-out begins after the last touch of its barrier (before that it would have been knocked out).
        val faktor = d.kind == DerivativeKind.FACTOR_LONG || d.kind == DerivativeKind.FACTOR_SHORT
        val candles = if (faktor || d.kind.isOption) base.candles else {
            val schwelle = Pricing.barrierEur(d, fx)
            val bis = if (d.isKnockedOut) d.knockedOutAt else Long.MAX_VALUE
            val letzte = base.candles.indexOfLast { c -> c.t < bis && if (d.kind.isLong) c.close <= schwelle else c.close >= schwelle }
            base.candles.drop(letzte + 1)
        }
        val out = if (faktor) {
            val heute = if (q != null && q.price > 0) Pricing.price(d, q.price, System.currentTimeMillis(), fx, rate) else 0.0
            // The day chart does not know the previous close from the candles; it comes from the quote
            val vortag = if (range == Range.D1) (q?.prevClose ?: 0.0) else 0.0
            DerivatVerlauf.factorOf(d, candles, heute, MarketHours.zone, vortag, rate)
        } else DerivatVerlauf.valuedCandles(d, candles, fx, rate)
        return base.copy(candles = out)
    }

    // ------------------------------------------------------------ Portfolio history

    // History of the portfolio: curve, share of the time axis before the first purchase, trading window of the day.
    data class PortfolioSeries(val candles: List<Candle>, val startFraction: Float = 0f, val dayStart: Long = 0L, val dayEnd: Long = 0L)

    // Last stored portfolio curve of a period for exactly these holdings (holdingsKey of the home page); null without a state.
    suspend fun storedPortfolioCurve(range: Range, holdingsKey: String): PortfolioSeries? = withContext(Dispatchers.IO) {
        runCatching { market.storedPortfolioCurve(range, holdingsKey.hashCode().toString()) }.getOrNull()
            ?.let { PortfolioSeries(it.candles, 0f, it.dayStart, it.dayEnd) }
    }

    fun rememberPortfolioCurve(range: Range, holdingsKey: String, serie: PortfolioSeries) {
        if (serie.candles.size < 2) return
        scope.launch(Dispatchers.IO) {
            runCatching { market.rememberPortfolioCurve(range, holdingsKey.hashCode().toString(), app.tryfolio.data.Series(serie.candles, serie.dayStart, serie.dayEnd)) }
        }
    }

    // Building blocks of the portfolio curve: the raw history (sum of units x price, jumps on purchases) and the
    // cash movements of the period (time, amount; purchase positive). source is the resolution of the prices.
    data class PortfolioParts(val raw: PortfolioSeries, val flows: List<Pair<Long, Double>>, val source: Range)

    private val partsCache = ConcurrentHashMap<String, Pair<Long, PortfolioParts>>()

    // History of the portfolio from real prices and the actual holdings at every point of the time grid:
    // sum(units x price), the holdings reconstructed from the bookings. The curve starts with the first purchase.
    // Sold securities count for the time in which they were held; cash does not count. A purchase does not
    // make the curve jump, a sale does not make it crash: each point is supplemented with the later net inflows,
    // the curve ends at today's value and starts at the net invested amount.
    suspend fun portfolioSeries(range: Range): PortfolioSeries {
        val parts = portfolioParts(range) ?: return PortfolioSeries(emptyList())
        return withContext(Dispatchers.Default) { parts.raw.copy(candles = Trading.flowNeutral(parts.raw.candles, parts.flows)) }
    }

    // Portfolio curve over a freely chosen period: the history of the next larger fixed period,
    // cut to the days vonTag through bisTag. The curve ends at the value on the last day; later purchases and
    // sales do not count.
    suspend fun portfolioBetween(vonTag: Long, bisTag: Long): PortfolioSeries {
        val now = System.currentTimeMillis()
        val (von, bis) = app.tryfolio.engine.Zeitraum.boundsOf(vonTag, bisTag, now)
        val parts = portfolioParts(app.tryfolio.engine.Zeitraum.coarseRange(von, now)) ?: return PortfolioSeries(emptyList())
        return withContext(Dispatchers.Default) {
            val roh = parts.raw.candles.filter { it.t in von..bis }
            if (roh.size < 2) PortfolioSeries(emptyList())
            else PortfolioSeries(Trading.flowNeutral(roh, parts.flows.filter { it.first <= bis }))
        }
    }

    // Resolution of the prices for a period: "Max" depends on the age of the portfolio.
    private fun sourceRange(range: Range, first: Long, now: Long): Range {
        // "Max" means since the first purchase: resolution by the age of the portfolio, so that the curve fills the
        // whole width instead of ending as a stroke at the right edge.
        val age = if (first > 0) now - first else 0L
        return if (range != Range.MAX) range else when {
            age <= 2L * 86_400_000L -> Range.D1
            age <= 8L * 86_400_000L -> Range.W1
            age <= 35L * 86_400_000L -> Range.M1
            age <= 370L * 86_400_000L -> Range.Y1
            else -> Range.MAX
        }
    }

    // Price series of a comparison security in the same resolution as the portfolio curve of the period (EUR).
    suspend fun benchmarkSeries(symbol: String, range: Range): List<Candle> {
        val now = System.currentTimeMillis()
        val source = sourceRange(range, Trading.firstPurchase(account.value), now)
        return runCatching { market.series(symbol, source).candles }.getOrDefault(emptyList())
    }

    // Raw history and cash movements of the period; null if no history can be formed.
    suspend fun portfolioParts(range: Range): PortfolioParts? = coroutineScope {
        val acc = account.value
        val now = System.currentTimeMillis()
        val first = Trading.firstPurchase(acc)
        val source = sourceRange(range, first, now)
        val rangeStart = when (range) {
            Range.D1 -> MarketHours.dayStart(now)
            Range.W1 -> now - 7L * 86_400_000L
            Range.M1 -> now - 31L * 86_400_000L
            Range.M3 -> now - 92L * 86_400_000L
            Range.M6 -> now - 183L * 86_400_000L
            Range.Y1 -> now - 366L * 86_400_000L
            Range.MAX -> first
        }
        // All keys that were held in the period: today's positions plus bookings in the period
        val held = LinkedHashMap<String, Position>()
        acc.positions.forEach { held[it.key] = it }
        // Sold derivatives count too: with their product if the bookings carry it, otherwise at the trade price.
        val produkte = Trading.derivativeProducts(acc)
        acc.transactions.filter { it.ts >= rangeStart && app.tryfolio.engine.Depotzerlegung.affectsPortfolio(it.type) }.forEach { t ->
            val key = t.posKey
            if (key.isNotBlank() && key !in held) {
                val derivat = t.key.isNotBlank() && t.key != t.symbol
                held[key] = Position(key, t.title, t.symbol.ifBlank { key }, 0.0, t.price, t.ts, if (derivat) produkte[key] else null)
            }
        }
        if (held.isEmpty()) return@coroutineScope null
        val ohneProdukt = held.values.filter { (it.key != it.symbol || Symbols.isBondSymbol(it.symbol)) && it.derivative == null }.mapTo(HashSet()) { it.key }

        val fingerprint = held.keys.joinToString("|") + "#" + acc.transactions.size + "#" + acc.positions.joinToString("|") { "${it.key}:${it.qty}" } + "#" + range.name
        partsCache[fingerprint]?.let { (ts, data) ->
            if (now - ts < CACHE_TTL_MS && data.raw.candles.isNotEmpty()) return@coroutineScope data
        }

        // Imported securities without a price (Trade Republic) count at the trade price; Yahoo does not know them
        val symbols = held.values.map { it.symbol }.distinct().filterNot { it.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS) || Symbols.isBondSymbol(it) }
        val geladen: MutableMap<String, Series> = symbols
            .map { sym -> async { sym to market.series(sym, source) } }
            .awaitAll().toMap().toMutableMap()
        // A fetch that delivered nothing (network error) is repeated once before the whole history is dropped
        for (sym in symbols.filter { geladen[it]?.candles.isNullOrEmpty() }) geladen[sym] = market.series(sym, source)
        val histories: Map<String, Series> = geladen
            .map { (sym, series) -> sym to (if (range == Range.MAX && first > 0) series.copy(candles = series.candles.filter { it.t >= first - 86_400_000L }) else series) }
            .filter { it.second.candles.size >= 2 }
            .toMap()
        // Securities with only one price (fresh issue) run along at their trade price instead of discarding the history
        val einKurs = geladen.filter { (sym, s) -> s.candles.size == 1 && sym !in histories }.keys
        held.values.filter { it.symbol in einKurs && it.derivative == null }.forEach { ohneProdukt += it.key }
        // Without history for a security held today nothing reliable can be shown
        if (acc.positions.any { it.symbol !in histories && it.key !in ohneProdukt && !it.isKnockedOut }) return@coroutineScope null
        // Euro series at the exchange rate of the respective day: this way curve, cost basis of the position and return fit together.
        // Leveraged products stay at today's rate, their strike is also converted at it.
        val historisch: Map<String, Series> = histories.mapValues { (sym, s) -> market.withHistoricalRates(sym, s, source) }

        // Many points: computed off the UI thread. Intraday only the portfolio window counts (weekdays 8 to
        // 22 o'clock), the day chart is thinned to five minutes.
        val liveQuotes = quotes.value
        val rate = riskFree
        val fremdSplits = importSplits(acc)
        val raw = withContext(Dispatchers.Default) {
            val reihe = valueSeries(acc, held.values.toList(), histories, MAX_POINTS, liveQuotes, rate, from = if (range == Range.MAX) first else 0L,
                fenster = source.intraday, ohneProdukt = ohneProdukt, splits = fremdSplits, historisch = historisch)
            if (source == Range.D1) reihe.copy(candles = Ticks.thinOut(reihe.candles, TAGES_RASTER_MS)) else reihe
        }
        // Cash flows of all securities of the curve; knock-out and expiry pay out the remainder, otherwise the
        // payout amount of a warrant would drop out of the curve as a loss on the expiry day
        val flows = acc.transactions
            .filter { app.tryfolio.engine.Depotzerlegung.affectsPortfolio(it.type) && it.ts <= now }
            .filter { t -> held[t.posKey]?.let { it.symbol in histories || it.key in ohneProdukt } == true }
            .map { it.ts to app.tryfolio.engine.Depotzerlegung.flowOf(it) }
        val result = if (raw.dayStart > 0L) PortfolioParts(raw, flows, source) else {
            // Without a portfolio window (only prices outside, such as crypto on the weekend): day axis from the trading windows
            // that fit their prices; a series for which Yahoo already reports the next day at night would otherwise stretch the
            // axis over two days and the line would end in the middle
            val fenster = histories.values.filter { it.fensterPasst }
            val dayStart = fenster.minOfOrNull { it.dayStart } ?: 0L
            val dayEnd = fenster.maxOfOrNull { it.dayEnd } ?: 0L
            PortfolioParts(raw.copy(dayStart = dayStart, dayEnd = dayEnd), flows, source)
        }
        if (result.raw.candles.size >= 2) partsCache[fingerprint] = now to result
        result
    }

    @Volatile private var rueckgangMerk: Pair<String, Double>? = null
    // Time of the calculation: the drawdown also grows without a new booking if prices fall
    @Volatile private var rueckgangAm = 0L
    @Volatile private var rueckgangVersuch = 0L

    // The last computed largest drawdown for this account (percent, negative); null as long as it is not computed.
    fun cachedDrawdown(acc: Account): Double? = rueckgangMerk?.takeIf { it.first == app.tryfolio.engine.Rueckgang.keyOf(acc) }?.second

    // Largest drawdown of the portfolio for analytics and widget: the value from portfolio performance in the Max period
    // (the same value series, the same calculation). Without prices it stays with the recorded history.
    // Now only from the one curve: if it is missing (no network, prices not there yet), the result is null and the display shows
    // a dash. The recorded history briefly showed -2.57 %, the curve then -12.32 %: two calculations of the same metric.
    suspend fun maxPortfolioDrawdown(): Double? {
        val acc = account.value
        val schluessel = app.tryfolio.engine.Rueckgang.keyOf(acc)
        val jetzt = System.currentTimeMillis()
        val gemerkt = rueckgangMerk?.takeIf { it.first == schluessel }?.second
        if (gemerkt != null && jetzt - rueckgangAm < 30 * 60_000L) return gemerkt
        val werte = runCatching { app.tryfolio.ui.portfolioValueSeries(this, valuation.value) }.getOrDefault(emptyList())
        val kurve = withContext(Dispatchers.Default) { runCatching { app.tryfolio.engine.Rueckgang.drawdownFromCurve(werte, acc, jetzt) }.getOrNull() }
        // Without a curve (no network) do not remember, so that the next call tries it again
        if (kurve == null) return gemerkt
        rueckgangMerk = schluessel to kurve
        rueckgangAm = jetzt
        return kurve
    }

    // Euro per unit of a product's currency from the exchange rates. For sold products the price
    // of their underlying is often not loaded; without this fallback, strikes in dollars or kronor counted as euros.
    private fun eurosPerUnit(ccy: String): Double =
        app.tryfolio.engine.ExchangeRates.rate(ccy, market.fxKurse.value)?.let { 1.0 / it } ?: 1.0

    // Values the holdings along all points in time of the involved series. Securities whose series starts later
    // or ends earlier run along with their first or last price, so that differing trading hours
    // do not tear the curve apart. With fenster only points in the portfolio window count (weekdays 8 to 22 o'clock,
    // MarketHours.DEPOT); the day axis is then the portfolio window of the last trading day. If that leaves fewer than
    // two points, all points in time count.
    private fun valueSeries(
        account: Account,
        held: List<Position>,
        histories: Map<String, Series>,
        maxPoints: Int,
        liveQuotes: Map<String, Quote>,
        rate: Double,
        from: Long = 0L,
        to: Long = Long.MAX_VALUE,
        cashConst: Double = 0.0,
        fenster: Boolean = false,
        ohneProdukt: Set<String> = emptySet(),
        splits: Map<String, List<app.tryfolio.engine.Splits.Split>> = emptyMap(),
        // Series at the exchange rate of back then for securities without leverage; if an entry is missing, the series from histories applies.
        historisch: Map<String, Series> = emptyMap(),
    ): PortfolioSeries {
        // Derivatives whose product the app no longer knows: units at the last trade price
        val handelspreise = if (ohneProdukt.isEmpty()) emptyMap() else app.tryfolio.engine.Depotzerlegung.tradePrices(account)
        val alle = histories.values.flatMap { series -> series.candles.map { it.t } }
            .filter { it in from..to }
            .distinct()
            .sorted()
        val imFenster = if (fenster) alle.filter { MarketHours.isInPortfolioWindow(it) } else emptyList()
        val gefenstert = imFenster.size >= 2
        val stamps = if (gefenstert) imFenster else alle
        if (stamps.size < 2) return PortfolioSeries(emptyList())
        val (tagStart, tagEnde) = if (gefenstert) MarketHours.portfolioWindow(stamps.last()) else 0L to 0L
        val step = (stamps.size + maxPoints - 1) / maxPoints
        val grid = if (step <= 1) stamps else stamps.filterIndexed { i, _ -> i % step == 0 || i == stamps.lastIndex }

        val cursors = HashMap<String, Int>(histories.size)
        val out = ArrayList<Candle>(grid.size)
        var firstIndex = -1
        // The holdings change only with bookings: they are rebuilt only if there is a booking since the last
        // grid point, instead of for every one of the many points.
        val bookings = account.transactions.map { it.ts }.sorted()
        var nextBooking = 0
        var holdings: Map<String, Position> = emptyMap()
        var stueckOhneProdukt: Map<String, Double> = emptyMap()
        for ((gi, t) in grid.withIndex()) {
            var booked = gi == 0
            while (nextBooking < bookings.size && bookings[nextBooking] <= t) { nextBooking++; booked = true }
            if (booked) {
                holdings = Trading.holdingsAt(account, t, splits)
                if (ohneProdukt.isNotEmpty()) stueckOhneProdukt = app.tryfolio.engine.Depotzerlegung.holdingOf(account, t, splits)
            }
            var value = cashConst
            var usable = true
            var any = false
            for (p in held) {
                if (p.key in ohneProdukt) {
                    val stueck = stueckOhneProdukt[p.key] ?: continue
                    val preis = app.tryfolio.engine.Depotzerlegung.priceUpTo(handelspreise[p.key], t) ?: continue
                    value += stueck * preis
                    any = true
                    continue
                }
                val q = holdings[p.key] ?: continue
                // Currency holding: the series is exchange rate divided by today's rate, the value per unit is euro divided by exchange rate.
                // It stays at today's rate (no daily rate), otherwise it would be flat and the value withdrawn from the rate.
                val paar = p.derivative == null && app.tryfolio.engine.Devisen.isForexPair(p.symbol)
                val series = (if (p.derivative == null && !paar) historisch[p.symbol] else null)?.candles ?: histories[p.symbol]?.candles
                if (series == null) { continue }
                var i = cursors[p.symbol] ?: 0
                while (i + 1 < series.size && series[i + 1].t <= t) i++
                cursors[p.symbol] = i
                val spot = series[i].close
                if (spot <= 0.0) { usable = false; break }
                val d = p.derivative
                val unit = when {
                    paar -> app.tryfolio.engine.Devisen.unitValue(
                        spot, liveQuotes[p.symbol]?.nativePrice?.takeIf { it > 0 }
                            ?: app.tryfolio.engine.ExchangeRates.rate(app.tryfolio.engine.Devisen.currencyOf(p.symbol), market.fxKurse.value) ?: 0.0,
                    ).also { if (it <= 0.0) usable = false }
                    d == null -> spot
                    d.isKnockedOut && t >= d.knockedOutAt -> Pricing.KO_RESIDUAL
                    else -> Pricing.price(d.copy(knockedOutAt = 0L), spot, t, liveQuotes[p.symbol]?.fx ?: eurosPerUnit(d.ccy), rate)
                }
                value += q.qty * unit
                any = true
            }
            if (!usable || !value.isFinite()) continue
            if (!any && cashConst == 0.0) continue
            if (firstIndex < 0) firstIndex = gi
            out += Candle(t, value, value, value, value)
        }
        val start = if (firstIndex <= 0 || grid.size < 2) 0f else firstIndex.toFloat() / (grid.size - 1).toFloat()
        return PortfolioSeries(out, start, tagStart, tagEnde)
    }

    // ------------------------------------------------------------ Portfolio history: where gains and losses come from

    // Result per day and position since the first purchase. namen and symbole per portfolio key; geschaetzt: derivatives
    // whose product the app no longer knows, or securities without prices. They are in the portfolio at their
    // trade price until sold, their result accrues on the day of sale.
    data class Zerlegung(
        val tage: List<app.tryfolio.engine.Depotzerlegung.Tag>,
        val namen: Map<String, String>,
        val symbole: Map<String, String>,
        val derivate: Set<String>,
        val geschaetzt: Set<String>,
        val imDepot: Set<String>,
    )

    private var zerlegungCache: Pair<String, Pair<Long, Zerlegung>>? = null

    suspend fun portfolioBreakdown(): Zerlegung? = coroutineScope {
        val acc = account.value
        val first = Trading.firstPurchase(acc).takeIf { it > 0 } ?: return@coroutineScope null
        val now = System.currentTimeMillis()
        val fingerprint = "${acc.transactions.size}#${acc.transactions.lastOrNull()?.id}#" + acc.positions.joinToString("|") { "${it.key}:${it.qty}" }
        zerlegungCache?.takeIf { it.first == fingerprint && now - it.second.first < 5 * 60_000L }?.let { return@coroutineScope it.second.second }

        // All securities that were ever in the portfolio: today's positions and all traded keys
        val produkte = Trading.derivativeProducts(acc)
        val info = LinkedHashMap<String, Position>()
        acc.positions.forEach { info[it.key] = it }
        for (t in acc.transactions) {
            if (t.type != TxType.BUY && t.type != TxType.SELL && t.type != TxType.KNOCKOUT && t.type != TxType.EXPIRY) continue
            val k = t.posKey
            if (k.isBlank() || k in info) continue
            val derivat = t.key.isNotBlank() && t.key != t.symbol
            info[k] = Position(k, t.title, t.symbol.ifBlank { k }, 0.0, t.price, t.ts, if (derivat) produkte[k] else null)
        }
        val ohneProdukt = info.values.filter { (it.key != it.symbol || Symbols.isBondSymbol(it.symbol)) && it.derivative == null }.map { it.key }.toSet()
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(6)
        val kurse = info.values.filter { it.key !in ohneProdukt }.map { it.symbol }.distinct()
            .map { s -> async { gleichzeitig.acquire(); try { s to dailyCloses(s) } finally { gleichzeitig.release() } } }
            .awaitAll().filter { it.second.isNotEmpty() }.toMap()
        val geschaetzt = ohneProdukt + info.values.filter { it.key !in ohneProdukt && it.symbol !in kurse }.map { it.key }
        // Euro series at the exchange rate of the respective day (only for securities without leverage), as in the portfolio curve
        val kurseDamals = kurse.mapValues { (sym, k) -> market.withHistoricalRates(sym, k) }
        val fremdSplits = importSplits(acc)
        val liveQuotes = quotes.value
        val rate = riskFree

        val ergebnis = withContext(Dispatchers.Default) {
            val zufluesse = app.tryfolio.engine.Depotzerlegung.inflows(acc)
            val preise = app.tryfolio.engine.Depotzerlegung.tradePrices(acc)
            val buchungen = acc.transactions.map { it.ts }.sorted()
            var naechste = 0
            var bestand: Map<String, Double> = emptyMap()
            var bestandTag = Long.MIN_VALUE
            val heuteTag = app.tryfolio.engine.Depotzerlegung.utcDayStart(now)
            val tage = app.tryfolio.engine.Depotzerlegung.daysOf(first, now, info.keys, zufluesse) { k, tag ->
                val ende = tag + app.tryfolio.engine.Depotzerlegung.TAG - 1
                if (tag != bestandTag) {
                    // Rebuild the holdings only if something was booked since the last day
                    var gebucht = bestandTag == Long.MIN_VALUE
                    while (naechste < buchungen.size && buchungen[naechste] <= ende) { naechste++; gebucht = true }
                    if (gebucht) bestand = app.tryfolio.engine.Depotzerlegung.holdingOf(acc, ende, fremdSplits)
                    bestandTag = tag
                }
                val stueck = bestand[k] ?: return@daysOf 0.0
                val p = info[k] ?: return@daysOf 0.0
                val handel = { app.tryfolio.engine.Depotzerlegung.priceUpTo(preise[k], ende)?.let { stueck * it } }
                if (k in geschaetzt) return@daysOf handel()
                val d = p.derivative
                // Today the live price counts as in the portfolio valuation (0.77), otherwise „Je Wertpapier“ does not match the capital balance
                if (tag == heuteTag) {
                    val live = Trading.priceOf(k, p.symbol, d, liveQuotes, now, rate)
                    if (live > 0 && live.isFinite()) return@daysOf stueck * live
                }
                val spot = priceAt((if (d == null) kurseDamals else kurse)[p.symbol].orEmpty(), ende)?.close?.takeIf { it > 0 } ?: return@daysOf handel()
                val einheit = when {
                    d == null -> spot
                    d.isKnockedOut && ende >= d.knockedOutAt -> Pricing.KO_RESIDUAL
                    else -> Pricing.price(d.copy(knockedOutAt = 0L), spot, ende, liveQuotes[p.symbol]?.fx ?: eurosPerUnit(d.ccy), rate)
                }
                (stueck * einheit).takeIf { it.isFinite() }
            }
            Zerlegung(
                tage = tage,
                // Sold options with underlying, Verkauft and expiry as in positions and on the home page
                namen = info.mapValues { positionDisplayName(it.value) },
                symbole = info.mapValues { it.value.symbol },
                derivate = info.values.filter { it.key != it.symbol }.map { it.key }.toSet(),
                geschaetzt = geschaetzt,
                imDepot = acc.positions.map { it.key }.toSet(),
            )
        }
        zerlegungCache = fingerprint to (now to ergebnis)
        ergebnis
    }

    // ------------------------------------------------------------ Import position

    // Daily closing price on or before ts; null if the history only starts after that.
    fun priceAt(daily: List<Candle>, ts: Long): Candle? {
        if (daily.isEmpty()) return null
        var lo = 0; var hi = daily.size - 1; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (daily[mid].t <= ts) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (best >= 0) daily[best] else null
    }

    // Closing price in EUR on a calendar day (or on the last trading day before it); null without history.
    suspend fun closeOn(symbol: String, day: Long): Candle? {
        val daily = runCatching { market.daily(symbol) }.getOrDefault(emptyList())
        if (daily.isEmpty() || day < daily.first().t - 4 * 86_400_000L) return null
        return priceAt(daily, day + 86_400_000L - 1)
    }

    // Take a security with share count, purchase price and purchase date into the portfolio. No cash flow;
    // history and result are computed from the purchase date.
    fun importPosition(symbol: String, name: String, qty: Double, price: Double, purchasedAt: Long): Boolean {
        var ok = false
        var msg: String? = null
        store.update { acc ->
            val r = Trading.importPosition(acc, symbol, name, qty, price, purchasedAt)
            ok = r.ok
            msg = errorText(r.error, r.extra) ?: S.importDone(Fmt.qty(qty), name)
            r.account
        }
        if (ok) partsCache.clear()
        _toast.value = msg
        return ok
    }

    // ------------------------------------------------------------ Cleanup at startup

    // Delete known vault names and empty a portfolio image in the settings (broker): back to the fresh
    // practice portfolio, watchlist and alerts stay. The app also deletes the vault names without an entry in the
    // settings, so that leftovers disappear when broker has already been emptied.
    private suspend fun cleanUpVault() {
        if (store.gesperrt.value) return
        if (Tresor.verfuegbar) app.tryfolio.engine.TresorBereinigung.allVaultNames().forEach { runCatching { Tresor.writeOut(it, null) } }
        val s = settings.flow.first()
        if (s.broker.isBlank()) return
        val alt = account.value
        store.replace(Trading.fresh().copy(ersteListe = alt.ersteListe, ersteListeName = alt.ersteListeName, ersteListeGewichte = alt.ersteListeGewichte, ersteListeHebel = alt.ersteListeHebel, ersteListeId = alt.ersteListeId, weitereListen = alt.weitereListen, watchMeta = alt.watchMeta, alerts = alt.alerts))
        settings.update { it.copy(broker = "") }
        syncTracked()
    }

    // [Sicherheit 0.71] Once at startup: move API keys, app password and tax ID from the settings file into
    // the vault; writing removes the plain text. Without an available vault everything stays as before.
    private suspend fun migrateKeys() {
        if (!Tresor.verfuegbar || store.gesperrt.value) return
        settings.update { it }
    }

    // Without an own contact address for the SEC enter a random address once (SecInsider.randomContact).
    private suspend fun prefillSecContact() {
        if (settingsFlow.value.secKontaktErzeugt) return
        settings.update {
            if (it.secKontaktErzeugt) it
            else if (it.secKontakt.isBlank()) it.copy(secKontakt = app.tryfolio.market.SecInsider.randomContact(), secKontaktErzeugt = true)
            else it.copy(secKontaktErzeugt = true)
        }
    }

    // Fetches the insider filings on the device as long as BaFin, a country or the US filings of the own securities are not yet
    // loaded: one stage after another with a pause, only while the app is visible. A source that fails to respond three times
    // in a row rests until the next start.
    private suspend fun backfillInsiders() {
        delay(20_000)
        val secVersucht = HashSet<String>()
        var runden = 0
        while (runden++ < 2_000) {
            if (!foreground) { delay(30_000); continue }
            var gearbeitet = false
            val jetzt = System.currentTimeMillis()
            // A source that throws an error does not hold up the others
            suspend fun quelle(lauf: suspend () -> Boolean) {
                try { if (lauf()) gearbeitet = true } catch (e: Exception) { if (e is CancellationException) throw e }
            }
            quelle {
                val b = loadBafin(netz = false)
                val offen = (b.nachholVon.isNotEmpty() || (b.abgerufen == 0L && b.eigengeschaefte.isEmpty())) && (nachholFehler["bafin"] ?: 0) < 3
                if (offen) loadBafin()
                offen
            }
            for (land in app.tryfolio.market.EuInsider.LAENDER) quelle {
                val d = loadEuInsiders(land, netz = false)
                val offen = (d.nachholVon.isNotEmpty() || (needsEuBackfill(d) && jetzt - d.abgerufen >= 12 * 3_600_000L)) && (nachholFehler["eu-$land"] ?: 0) < 3
                if (offen) loadEuInsiders(land)
                offen
            }
            if (settingsFlow.value.secKontakt.isNotBlank()) quelle {
                val s = withContext(Dispatchers.IO) { secWithoutNetwork(); _sec.value } ?: app.tryfolio.market.SecInsider.Datei()
                var getan = false
                // Quarterly data sets of the SEC, then the days since the end of the quarter for all issuers; if this way rests after three
                // failures, the previous fetch of the daily directories gets the first filings
                if ((nachholFehler["sec"] ?: 0) < 3) { if (loadSecQuarters() || secDailyStage()) getan = true }
                else if (s.geschaefte.isEmpty() && s.abgerufen == 0L && secVersucht.add("*")) { loadSecInsiders(); getan = true }
                val acc = account.value
                val eigene = (acc.positions.filter { !it.isDerivative }.map { it.symbol } + acc.watchlist).distinct()
                    .filter { Regex("[A-Z]{1,5}").matches(it) && it !in s.standJe && secVersucht.add(it) }.take(1)
                for (symbol in eigene) { loadSecInsiders(symbol = symbol); getan = true }
                getan
            }
            if (!gearbeitet) return
            delay(5_000)
        }
    }

    internal companion object {
        // [0.84 B12 Nr. 2] On a currency change no old exchange rate may remain for the new currency.
        internal fun rateForCurrencyChange(
            bisherigeWaehrung: String,
            bisherigerKurs: Double,
            neueWaehrung: String,
            fxKurse: Map<String, Double>,
            erzwingeNeu: Boolean = false,
        ): Double = fxKurse[neueWaehrung]?.takeIf { it.isFinite() && it > 0.0 }
            ?: if (!erzwingeNeu && bisherigeWaehrung == neueWaehrung) bisherigerKurs else 0.0

        // [0.84 B12 Nr. 10] Profile takeover from another listing of the same stock:
        // With eigen == null, dividendRate, currentPrice and the per-share/price target fields in mehr
        // are in the trading currency of the other listing and must be converted with faktor (or emptied without faktor).
        internal fun adoptProfile(eigen: MarketApi.Profile?, mp: MarketApi.Profile, faktor: Double?): MarketApi.Profile {
            val f = faktor?.takeIf { it.isFinite() && it > 0.0 }
            var p = eigen ?: mp.copy(
                targetPrice = 0.0, targetLow = 0.0, targetHigh = 0.0,
                recommendation = "", recommendationMean = 0.0, analystCount = 0,
                dividendRate = if (f != null) mp.dividendRate * f else 0.0,
                currentPrice = if (f != null) mp.currentPrice * f else 0.0,
                mehr = mp.mehr.copy(
                    kurszielMedian = if (f != null) mp.mehr.kurszielMedian * f else 0.0,
                    buchwertJeAktie = if (f != null) mp.mehr.buchwertJeAktie * f else 0.0,
                ),
            )
            if ((p.analystCount == 0 && p.targetPrice <= 0) && !(mp.analystCount == 0 && mp.targetPrice <= 0) && f != null) {
                p = p.copy(
                    recommendation = mp.recommendation, recommendationMean = mp.recommendationMean, analystCount = mp.analystCount, analystenStand = mp.analystenStand,
                    targetPrice = mp.targetPrice * f, targetLow = mp.targetLow * f, targetHigh = mp.targetHigh * f,
                    mehr = if (p.mehr.kurszielMedian <= 0.0 && mp.mehr.kurszielMedian > 0.0) {
                        p.mehr.copy(kurszielMedian = mp.mehr.kurszielMedian * f)
                    } else p.mehr,
                )
            }
            if (p.yearly.isEmpty() && p.revenue <= 0 && (mp.yearly.isNotEmpty() || mp.revenue > 0)) {
                p = p.copy(
                    financialCurrency = mp.financialCurrency, yearly = mp.yearly, quarterly = mp.quarterly, revenue = mp.revenue,
                    ebitda = mp.ebitda, netIncome = mp.netIncome, revenueGrowth = mp.revenueGrowth, earningsGrowth = mp.earningsGrowth,
                    grossMargin = mp.grossMargin, operatingMargin = mp.operatingMargin, profitMargin = mp.profitMargin,
                )
            }
            if (p.description.isBlank() && mp.description.isNotBlank()) {
                p = p.copy(
                    description = mp.description, sector = p.sector.ifBlank { mp.sector }, industry = p.industry.ifBlank { mp.industry },
                    country = p.country.ifBlank { mp.country }, website = p.website.ifBlank { mp.website },
                    employees = if (p.employees > 0) p.employees else mp.employees,
                )
            }
            if (p.earningsDate <= 0 && mp.earningsDate > 0) p = p.copy(earningsDate = mp.earningsDate)
            return p
        }

        // Bell entries per security (alert types since 0.77)
        // Notifications from radar, unusual movement, IPOs and macro dates (own texts, AlarmRadar0812Texte)
        private val EIGENE_ALARM_TAGS = setOf("ALERT_SIGMA", "ALERT_RADAR", "ALERT_IPO", "ALERT_MAKRO")

        private val NEUE_ALARM_TAGS = setOf(
            "ALERT_NEWS", "ALERT_INSIDER_SELL", "ALERT_HIGH52", "ALERT_LOW52", "ALERT_ANALYST_UP", "ALERT_ANALYST_DOWN", "ALERT_EARNINGS", "ALERT_8K",
            app.tryfolio.engine.RegelGlocke.TAG_KAUF, app.tryfolio.engine.RegelGlocke.TAG_VERKAUF,
        )

        // Price histories change slowly; the live point is appended separately anyway.
        private const val CACHE_TTL_MS = 60_000L

        // Key of the portfolio history among the day histories of the widgets.
        private const val WIDGET_DEPOT = "@depot"
        private const val WIDGET_DEPOT_JAHR = "@depot-jahr"
        private const val WIDGET_DEPOT_KAUF = "@depot-kauf"

        // This long the app may be in the background before the app lock applies again.
        private const val SPERRE_NACH_MS = 60_000L

        // Upper limit of the points of a portfolio curve. When dragging with a finger every point is a stop;
        // week and month chart thus keep every price of the source.
        private const val MAX_POINTS = 1500

        // Grid of the day chart of the portfolio curve: one point every five minutes.
        private const val TAGES_RASTER_MS = 5 * 60_000L

        // Master data loaded before this time does not know the address of its Wikipedia article.
        private val ARTIKEL_SEIT: Long = java.time.LocalDate.of(2026, 10, 7).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        // Whoever was previously stored as "without Wikipedia entry" is searched once again.
        private val WIKI_SEIT: Long = java.time.LocalDate.of(2026, 11, 13).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }
}

// Sources of the heatmap other than the index keys of the catalog.
object HeatmapQuelle {
    // The whole stock market: the largest stocks of the catalog worldwide, default of the heatmap.
    const val MARKT = "MARKT"
    const val DEPOT = "DEPOT"
    const val WATCHLIST = "WATCHLIST"
}
