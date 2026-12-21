package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.riskWarnings
import app.tryfolio.buyBackOption
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.data.Side
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.Pricing
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.r2
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Detail page of a leveraged product. A knocked-out product shows the event at the top as a card.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DerivativeScreen(
    state: AppState,
    id: String,
    onBack: () -> Unit,
    onOpenUnderlying: () -> Unit = {},
    // Since 0.77: open another leg of the same strategy.
    onOpenDerivative: (String) -> Unit = {},
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val clipboard = LocalClipboardManager.current
    val locale = I18n.locale

    val d = remember(id, account.positions, account.hebelAlle) { state.findDerivative(id) }
    if (d == null) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
            TopAppBar(title = { Text(S.derivative) }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
            })
        }) {
            Box(Modifier.padding(it).fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Text(S.productUnavailable, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    val q = quotes[d.underlying]
    val spot = q?.price ?: 0.0
    val fx = q?.fx ?: 1.0
    val rate = state.riskFree
    val now = System.currentTimeMillis()
    val price = Pricing.price(d, spot, now, fx, rate)
    val lev = Pricing.leverage(d, spot, now, fx, rate)
    val greeks = Pricing.greeks(d, spot, now, fx, rate)
    val position = valuation.positions.firstOrNull { it.position.key == d.id }
    val title = Derivatives.label(d, locale)
    val underlyingChange = q?.changePct ?: 0.0
    // A price of the underlying across the whole page: in the display currency as at the top in the header, only otherwise in the trading currency (9a, 2009)
    val basiswertKurs = Fmt.price(spot)
    val knockedOut = d.isKnockedOut
    val tradable = Derivatives.tradable(d, now) && !knockedOut
    // A product's price is calculated from the underlying's price: without a current underlying price no purchase at the old price
    val handelJetzt by rememberTradingNow()
    val handelKursDa = app.tryfolio.engine.Runde12.isTradableQuote(q, handelJetzt)

    // Knocked out: first the day of the knock-out (the week if it was not today), otherwise the month
    val koHeute = knockedOut && MarketHours.dayStart(d.knockedOutAt) == MarketHours.dayStart(now)
    var range by rememberSaveable { mutableStateOf(if (!knockedOut) Range.M1 else if (koHeute) Range.D1 else Range.W1) }
    var series by remember(d.id) { mutableStateOf(Series(emptyList())) }
    var scrub by remember { mutableStateOf<Candle?>(null) }
    // Opened from the options calculator: buy sheet with prefilled unit count
    val startMenge = remember(d.id) { state.takeBuyQuantity(d.id) }
    var sheet by remember { mutableStateOf<Side?>(if (startMenge > 0) Side.BUY else null) }
    var absoluteChange by rememberSaveable { mutableStateOf(false) }

    var serieLaedt by remember(d.id) { mutableStateOf(true) }
    LaunchedEffect(d.id, range) {
        series = Series(emptyList()); scrub = null; serieLaedt = true
        series = state.derivativeSeries(d, range)
        serieLaedt = false
    }
    LaunchedEffect(d.underlying) {
        state.market.track(listOf(d.underlying))
        // The underlying's price stays fresh as long as the page is open (otherwise buying would be greyed out after five minutes)
        while (true) {
            kotlinx.coroutines.delay(45_000L)
            if (state.imVordergrund) runCatching { state.market.refreshOne(d.underlying, 30_000L) }
        }
    }

    val candles = series.candles
    val domain = dayAxis(range, series.dayStart, series.dayEnd, candles, System.currentTimeMillis())
    val reference = candles.firstOrNull()?.close ?: price
    val isin = Derivatives.isinFor(d)

    // Swiping down closes the page as soon as the content is at the top (also on the header line)
    val rollen = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    Scaffold(
        modifier = Modifier.sheetDismiss(dismiss) { rollen.value == 0 },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // Own header line instead of TopAppBar: the product name wraps and is never cut off
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(d.underlyingName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // [0.84] Add to watchlist: plus or check mark as with securities; factor certificates not (see Watchlisten.beobachtbar)
                if (app.tryfolio.engine.Watchlisten.isWatchable(d)) {
                    val beobachtet = app.tryfolio.engine.Watchlisten.isDerivativeWatched(account, d.id)
                    val mehrere = account.weitereListen.isNotEmpty()
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .clickable { state.tapDerivativeWatch(d) }
                            .semantics { contentDescription = if (mehrere) S.wllWaehlen else if (beobachtet) S.removeFromWatchlist else S.addToWatchlist },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (beobachtet) CheckMark(size = 15.dp)
                            else PlusGlyph(size = 15.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 2.dp)
                        }
                    }
                }
            }
        },
    ) { padding ->
      Box(Modifier.padding(padding).fillMaxSize()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rollen)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                // An exchange-traded option from the options calculator is not a warrant (bank product)
                Text(if (d.ivKontrakt) app.tryfolio.i18n.Runde8cTexte.t("derivat.option") else S.productKind(kindKey(d)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FollowsScrub {
                    val selected = scrub
                    val shown = selected?.close ?: price
                    val diff = shown - reference
                    val diffPct = if (reference > 0) diff / reference * 100.0 else 0.0
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Fmt.price(shown), style = MaterialTheme.typography.displayMedium, modifier = Modifier.currencySwitch(state))
                        Spacer(Modifier.width(12.dp))
                        if (!knockedOut) ChangeValue(
                            change = diff,
                            text = if (absoluteChange) Fmt.money(kotlin.math.abs(diff)) else Fmt.pct(kotlin.math.abs(diffPct)),
                            colored = false,
                            style = MaterialTheme.typography.titleSmall,
                            triangleWidth = 10.dp,
                            modifier = Modifier.textClick(8.dp) { absoluteChange = !absoluteChange }.padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }
                    // Below the price: while dragging through the chart date and time of the point,
                    // otherwise leverage or delta or the knock-out notice
                    Text(
                        selected?.let { Fmt.dateTime(it.t) }
                            ?: if (knockedOut) S.knockedOut else S.leverageValue(Fmt.num(lev, 2) + "×"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (knockedOut && selected == null) signal.down else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // After a knock-out the chart shows the day up to the knock-out (see DerivatVerlauf);
            // factor certificates have a modeled history
            RangeSelector(
                ranges = Range.entries,
                selected = range,
                onSelect = { range = it; scrub = null },
                modifier = Modifier.padding(horizontal = 12.dp).padding(top = 16.dp, bottom = 4.dp),
            )
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                PriceChart(candles = candles, modifier = Modifier.fillMaxWidth().height(200.dp), laedt = serieLaedt, onScrub = { scrub = it }, domain = domain, preisText = { Fmt.price(it) }, mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0)
                FollowsScrub {
                    ChartCrosshair(candles = candles, selected = scrub, color = signal.line, modifier = Modifier.fillMaxWidth().height(200.dp), domain = domain, mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0)
                }
            }
            // No more sentence "history calculated from the underlying" (22.11.)
            if (knockedOut) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                        .background(signal.down.copy(alpha = 0.14f)).padding(18.dp),
                ) {
                    Text(S.knockedOutBanner, style = MaterialTheme.typography.titleMedium, color = signal.down)
                    Spacer(Modifier.height(6.dp))
                    Text(S.knockedOutSince(Fmt.dateTime(d.knockedOutAt), Fmt.price(maxOf(Pricing.KO_RESIDUAL, d.restwert))), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(S.koAutoSettle(Fmt.date(d.knockedOutAt + Trading.KO_SETTLE_MS)), style = MaterialTheme.typography.bodyMedium)
                }
            }

            // Sold option: premium, buyback price and margin tie-up; legs of a strategy below (0.77)
            if (position != null && position.position.verkauft) OptionWriterSection(account, position, state.bidAsk(d.underlying, d).second)
            else if (position != null) {
                SectionHeader(S.yourPosition)
                KeyValueRow(S.quantity, "${Fmt.qty(position.qty)} ${S.pieces}")
                KeyValueRow(S.avgPrice, Fmt.price(position.position.avgPrice * app.tryfolio.engine.KaufTagKurs.factorOf(position.position)))
                KeyValueRow(S.value, Fmt.money(position.value))
                KeyValueRow(
                    S.result,
                    "${Fmt.signedMoney(position.profit)}  ${Fmt.signedPct(position.profitPct)}",
                    valueColor = signal.forChange(position.profit),
                )
                if (knockedOut) KeyValueRow(S.docRefundPerPiece, Fmt.price(Pricing.KO_RESIDUAL))
            }
            if (position != null && position.position.verkauft) RollHelperSection(state, account, position, onGerollt = onBack)
            if (position != null) OptionWriterGroup(state, account, valuation, d.id, onOpen = onOpenDerivative, onGeschlossen = onBack)

            SectionHeader(S.underlying)
            AssetRow(
                symbol = d.underlying,
                name = d.underlyingName,
                subtitle = Fmt.price(spot),
                change = underlyingChange,
                changeText = Fmt.pct(kotlin.math.abs(underlyingChange)),
                onClick = onOpenUnderlying,
            )

            val (geld, brief) = state.bidAsk(d.underlying, d)
            SectionHeader(S.keyStats)
            StatPages(
                statPages(
                    listOf(
                        S.bid to Fmt.price(geld),
                        S.ask to Fmt.price(brief),
                        S.strategy to Derivatives.strategy(d),
                    )
                )
            )

            SectionHeader(S.productInfo)
            KeyValueRow(S.isin, isin, onClick = { clipboard.setText(AnnotatedString(isin)); state.showToast(S.isinCopied) })
            // [0.88] Self-entered product of an issuer: issuer and marking of the calculated price
            if (d.eigeneIsin.isNotBlank()) {
                if (d.issuer.isNotBlank()) KeyValueRow(app.tryfolio.i18n.EigenesHebel0912Texte.t("emittent.zeile"), d.issuer)
                KeyValueRow(app.tryfolio.i18n.EigenesHebel0912Texte.t("kurs.zeile"), app.tryfolio.i18n.EigenesHebel0912Texte.t("berechnet"))
            }
            // The leverage is below the price; here only if the knock-out notice is there
            if (!d.kind.isFactor && knockedOut) KeyValueRow(S.leverage, "${Fmt.num(lev, 2)}×")

            if (d.kind.isKnockout) {
                KeyValueRow(S.strikePrice, thresholdDisplay(d.strike, d.ccy, locale))
                val dist = Pricing.distanceToBarrier(d, spot, fx)
                KeyValueRow(S.knockOut, thresholdDisplay(d.barrier, d.ccy, locale))
                KeyValueRow(S.distanceToBarrier, Fmt.pct(dist, 2), valueColor = if (dist < 5) signal.warn else null)
                KeyValueRow(S.underlyingPrice, basiswertKurs)
                KeyValueRow(S.maturity, S.openEnd)
            }
            if (d.kind.isFactor) {
                KeyValueRow(S.factor, "${Fmt.num(d.factor, 0)}×")
                KeyValueRow(S.referencePrice, Fmt.price(d.factorRef))
                KeyValueRow(S.underlyingPrice, Fmt.price(spot))
                KeyValueRow(S.maturity, S.openEnd)
            }
            if (d.kind.isOption) {
                KeyValueRow(S.strikePrice, thresholdDisplay(d.strike, d.ccy, locale))
                KeyValueRow(S.underlyingPrice, basiswertKurs)
                KeyValueRow(S.maturity, Fmt.date(d.expiry))
                val restDays = ((d.expiry - now) / 86_400_000L).coerceAtLeast(0)
                KeyValueRow(S.remainingDays, S.days(restDays))
                KeyValueRow(if (Derivatives.usesModelVol(d)) S.modellVol else S.impliedVol, Fmt.pct(d.vol * 100))
                val inner = Pricing.intrinsic(d, spot, fx)
                InfoValueRow(S.intrinsicValue, Fmt.price(inner), S.intrinsicValue, r2("opt.innerer"))
                InfoValueRow(S.timeValue, Fmt.price((price - inner).coerceAtLeast(0.0)), S.timeValue, r2("opt.zeitwert"))
                InfoValueRow(S.premium, Fmt.pct(Pricing.premiumPct(d, spot, now, fx, rate), 2), S.premium, r2("opt.aufgeld"))
                // With a position, to the cost basis, like the options calculator; otherwise at the price now
                val be = Derivatives.breakEvenPrice(d, position?.position?.avgPrice?.takeIf { it > 0 } ?: price, fx)
                InfoValueRow(S.breakEven, thresholdDisplay(be, d.ccy, locale), S.breakEven, if (d.kind == app.tryfolio.data.DerivativeKind.PUT) app.tryfolio.i18n.Runde9aTexte.t("opt.schwelle.put") else r2("opt.schwelle"))
                greeks?.let {
                    SectionHeader(S.sensitivities)
                    val put = d.kind == app.tryfolio.data.DerivativeKind.PUT
                    InfoValueRow(S.delta, app.tryfolio.engine.Runde9a.numberWithMinus(it.delta, 3, locale), S.delta, app.tryfolio.i18n.Runde9aTexte.t(if (put) "opt.delta.put" else "opt.delta"))
                    // Gamma per unit of the underlying in its currency (the calculation runs per euro)
                    InfoValueRow(S.gamma, app.tryfolio.engine.Runde9a.numberWithMinus(app.tryfolio.engine.Runde9a.gammaPerUnderlying(it.gamma, fx), 4, locale), S.gamma, app.tryfolio.i18n.Runde9aTexte.t("opt.gamma"))
                    InfoValueRow(S.vega, Fmt.price(it.vega), S.vega, app.tryfolio.i18n.Runde9aTexte.t("opt.vega"))
                    InfoValueRow(S.theta, Fmt.price(it.theta), S.theta, app.tryfolio.i18n.Runde9aTexte.t("opt.theta"))
                }
            }

            KeyValueRow(S.currency, Fmt.anzeigeWaehrung)
            KeyValueRow(S.ratio, ratioText(d.ratio))

            // Risk and model history: one core line, the rest behind the info icon
            NoteInfo(riskText(d) + " " + if (d.kind.isFactor) S.noFactorHistory else S.modelledHistory, modifier = Modifier.padding(vertical = 16.dp))
            Spacer(Modifier.height(if (!handelKursDa && !knockedOut && tradable) 158.dp else 110.dp))
        }

        // The lock sentence needs its own space: with it the bar is on a background
        val sperrSatz = !handelKursDa && !knockedOut && tradable
        Box(Modifier.align(Alignment.BottomCenter).then(if (sperrSatz) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) {
          Column {
            if (sperrSatz) Text(
                tradingBlockedText(null, state.market.isOffline()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (position != null && knockedOut) {
                    // Knocked out: instead of buy and sell the immediate booking out (otherwise automatically after two days)
                    FloatingPill(label = S.settleNow, filled = true, modifier = Modifier.weight(1f)) { if (state.settleNow(d.id)) onBack() }
                } else if (position != null && position.position.verkauft) {
                    // Sold option: only the buyback at the ask price
                    var fragen by remember { mutableStateOf(false) }
                    FloatingPill(label = S.shZurueckkaufen, filled = true, enabled = price > 0 && spot > 0 && tradable && handelKursDa, modifier = Modifier.weight(1f)) { fragen = true }
                    if (fragen) OptionWriterConfirm(S.shZurueckkaufen, { fragen = false }) { fragen = false; if (state.buyBackOption(d.id)) onBack() }
                } else if (!d.verkauft) {
                    if (position != null) {
                        FloatingPill(label = S.sell, filled = false, modifier = Modifier.weight(1f)) { sheet = Side.SELL }
                    }
                    FloatingPill(label = S.buy, plus = true, filled = true, enabled = price > 0 && spot > 0 && tradable && handelKursDa, modifier = Modifier.weight(1f)) { sheet = Side.BUY }
                }
            }
          }
        }
      }
    }

    sheet?.let { side ->
        TradeSheet(
            title = title,
            subtitle = d.underlyingName,
            price = state.currentBidAsk(d.underlying, d).let { if (side == Side.BUY) it.second else it.first },
            side = side,
            cash = account.frei.coerceAtLeast(0.0),
            reserviert = account.reserved,
            gebundenGeld = account.gebunden,
            ownedQty = position?.qty ?: 0.0,
            allowFractional = false,
            derivative = d,
            // The countervalue is calculated with the exact price: four decimals so that units times price adds up
            kursText = { p: Double -> Fmt.priceWithDecimals(Fmt.displayOf(p), Fmt.symbol, 4) },
            startMenge = if (side == Side.BUY) startMenge else 0,
            marketOpen = state.marketOpen(d.underlying, d),
            hoursHint = hoursLabel(MarketHours.status(null, true)),
            oeffnetUm = openingTimeText(MarketHours.status(null, true)),
            kursDa = { state.isQuoteCurrent(d.underlying) },
            onDismiss = { sheet = null },
            onMarket = { qty, note ->
                if (side == Side.BUY) state.buy(d.id, title, d.underlying, qty, d, note) else state.sell(d.id, qty, note)
            },
            onLimit = { qty, limit, type, validity, note, trail ->
                state.placeOrder(d.id, title, d.underlying, side, type, qty, limit, d, validity, note, trail)
            },
            // Own portfolio rules (since 5.91): leveraged product, position size, balance
            regelWarnungen = { betrag, _ -> state.buyWarnings(d.id, betrag, 0.0, hebel = true).map { thesisViolationText(it) } },
            // Risk rules (0.78): without a stop the daily rules apply here
            risikoWarnungen = { kurs, stueck, stopp, ziel -> state.riskWarnings(kurs, stueck, stopp, ziel).map { riskViolationText(it) } },
            onGekauft = { _, bruch -> state.thesisAfterBuy(d.underlying, null, bruch) },
            vorschauState = state, vorschauKey = d.id, vorschauSymbol = d.underlying,
        )
    }
}

fun kindKey(d: app.tryfolio.data.Derivative): String = when {
    d.kind.isKnockout -> "TURBO"
    d.kind.isFactor -> "FACTOR"
    else -> "WARRANT"
}

private fun riskText(d: app.tryfolio.data.Derivative): String = when {
    d.kind.isKnockout -> S.riskKnockout
    d.kind.isFactor -> S.riskFactor
    else -> S.riskWarrant
}
