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
import app.tryfolio.risikoWarnungen
import app.tryfolio.rueckkauf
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

// Detailseite eines Hebelprodukts. Ein ausgeknocktes Produkt zeigt das Ereignis oben als Karte.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DerivativeScreen(
    state: AppState,
    id: String,
    onBack: () -> Unit,
    onOpenUnderlying: () -> Unit = {},
    // Seit 0.77: ein anderes Bein derselben Strategie oeffnen.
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
    // Ein Kurs des Basiswerts auf der ganzen Seite: in der Anzeigewaehrung wie oben im Kopf, nur sonst in der Handelswaehrung (9a, 2009)
    val basiswertKurs = Fmt.price(spot)
    val knockedOut = d.isKnockedOut
    val tradable = Derivatives.tradable(d, now) && !knockedOut
    // Der Preis eines Produkts wird aus dem Kurs des Basiswerts gerechnet: ohne aktuellen Kurs des Basiswerts kein Kauf zum alten Preis
    val handelJetzt by rememberHandelJetzt()
    val handelKursDa = app.tryfolio.engine.Runde12.handelbar(q, handelJetzt)

    // Ausgeknockt: zuerst der Tag des Knock-outs (die Woche, wenn er nicht heute war), sonst der Monat
    val koHeute = knockedOut && MarketHours.dayStart(d.knockedOutAt) == MarketHours.dayStart(now)
    var range by rememberSaveable { mutableStateOf(if (!knockedOut) Range.M1 else if (koHeute) Range.D1 else Range.W1) }
    var series by remember(d.id) { mutableStateOf(Series(emptyList())) }
    var scrub by remember { mutableStateOf<Candle?>(null) }
    // Aus dem Optionsrechner geoeffnet: Kaufblatt mit vorbelegter Stueckzahl
    val startMenge = remember(d.id) { state.kaufMengeNehmen(d.id) }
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
        // Der Kurs des Basiswerts bleibt frisch, solange die Seite offen ist (sonst ware Kaufen nach fuenf Minuten grau)
        while (true) {
            kotlinx.coroutines.delay(45_000L)
            if (state.imVordergrund) runCatching { state.market.refreshOne(d.underlying, 30_000L) }
        }
    }

    val candles = series.candles
    val domain = dayAxis(range, series.dayStart, series.dayEnd, candles, System.currentTimeMillis())
    val reference = candles.firstOrNull()?.close ?: price
    val isin = Derivatives.isinFor(d)

    // Nach unten wischen schliesst die Seite, sobald der Inhalt oben steht (auch an der Kopfzeile)
    val rollen = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    Scaffold(
        modifier = Modifier.sheetDismiss(dismiss) { rollen.value == 0 },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // Eigene Kopfzeile statt TopAppBar: der Produktname bricht um und wird nie abgeschnitten
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(d.underlyingName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // [0.84] Auf die Watchlist: Plus oder Haken wie bei Wertpapieren; Faktor-Zertifikate nicht (siehe Watchlisten.beobachtbar)
                if (app.tryfolio.engine.Watchlisten.beobachtbar(d)) {
                    val beobachtet = app.tryfolio.engine.Watchlisten.hebelBeobachtet(account, d.id)
                    val mehrere = account.weitereListen.isNotEmpty()
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .clickable { state.hebelWatchTippen(d) }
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
                // Eine Boersenoption aus dem Optionsrechner ist kein Optionsschein (Bankprodukt)
                Text(if (d.ivKontrakt) app.tryfolio.i18n.Runde8cTexte.t("derivat.option") else S.productKind(kindKey(d)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FollowsScrub {
                    val selected = scrub
                    val shown = selected?.close ?: price
                    val diff = shown - reference
                    val diffPct = if (reference > 0) diff / reference * 100.0 else 0.0
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Fmt.price(shown), style = MaterialTheme.typography.displayMedium, modifier = Modifier.waehrungWechsel(state))
                        Spacer(Modifier.width(12.dp))
                        if (!knockedOut) ChangeValue(
                            change = diff,
                            text = if (absoluteChange) Fmt.money(kotlin.math.abs(diff)) else Fmt.pct(kotlin.math.abs(diffPct)),
                            colored = false,
                            style = MaterialTheme.typography.titleSmall,
                            triangleWidth = 10.dp,
                            modifier = Modifier.textKlick(8.dp) { absoluteChange = !absoluteChange }.padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }
                    // Unter dem Kurs: beim Ziehen durch den Chart Datum und Uhrzeit des Punkts,
                    // sonst Hebel bzw. Delta oder der Knock-out-Hinweis
                    Text(
                        selected?.let { Fmt.dateTime(it.t) }
                            ?: if (knockedOut) S.knockedOut else S.leverageValue(Fmt.num(lev, 2) + "×"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (knockedOut && selected == null) signal.down else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Nach einem Knock-out zeigt der Chart den Tag bis zum Knock-out (siehe DerivatVerlauf);
            // Faktor-Zertifikate haben einen modellierten Verlauf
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
            // Kein Satz "Verlauf berechnet aus dem Basiswert" mehr (22.11.)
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

            // Verkaufte Option: Praemie, Rueckkaufpreis und Bindung; Beine einer Strategie darunter (0.77)
            if (position != null && position.position.verkauft) StillhalterAbschnitt(account, position, state.bidAsk(d.underlying, d).second)
            else if (position != null) {
                SectionHeader(S.yourPosition)
                KeyValueRow(S.quantity, "${Fmt.qty(position.qty)} ${S.pieces}")
                KeyValueRow(S.avgPrice, Fmt.price(position.position.avgPrice * app.tryfolio.engine.KaufTagKurs.faktor(position.position)))
                KeyValueRow(S.value, Fmt.money(position.value))
                KeyValueRow(
                    S.result,
                    "${Fmt.signedMoney(position.profit)}  ${Fmt.signedPct(position.profitPct)}",
                    valueColor = signal.forChange(position.profit),
                )
                if (knockedOut) KeyValueRow(S.docRefundPerPiece, Fmt.price(Pricing.KO_RESIDUAL))
            }
            if (position != null && position.position.verkauft) RollHelferAbschnitt(state, account, position, onGerollt = onBack)
            if (position != null) StillhalterGruppe(state, account, valuation, d.id, onOpen = onOpenDerivative, onGeschlossen = onBack)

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
            // [0.88] Selbst eingegebenes Produkt eines Emittenten: Emittent und Kennzeichnung des gerechneten Kurses
            if (d.eigeneIsin.isNotBlank()) {
                if (d.issuer.isNotBlank()) KeyValueRow(app.tryfolio.i18n.EigenesHebel0912Texte.t("emittent.zeile"), d.issuer)
                KeyValueRow(app.tryfolio.i18n.EigenesHebel0912Texte.t("kurs.zeile"), app.tryfolio.i18n.EigenesHebel0912Texte.t("berechnet"))
            }
            // Der Hebel steht unter dem Kurs; hier nur, wenn dort der Knock-out-Hinweis steht
            if (!d.kind.isFactor && knockedOut) KeyValueRow(S.leverage, "${Fmt.num(lev, 2)}×")

            if (d.kind.isKnockout) {
                KeyValueRow(S.strikePrice, schwelleAnzeige(d.strike, d.ccy, locale))
                val dist = Pricing.distanceToBarrier(d, spot, fx)
                KeyValueRow(S.knockOut, schwelleAnzeige(d.barrier, d.ccy, locale))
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
                KeyValueRow(S.strikePrice, schwelleAnzeige(d.strike, d.ccy, locale))
                KeyValueRow(S.underlyingPrice, basiswertKurs)
                KeyValueRow(S.maturity, Fmt.date(d.expiry))
                val restDays = ((d.expiry - now) / 86_400_000L).coerceAtLeast(0)
                KeyValueRow(S.remainingDays, S.days(restDays))
                KeyValueRow(if (Derivatives.modellVol(d)) S.modellVol else S.impliedVol, Fmt.pct(d.vol * 100))
                val inner = Pricing.intrinsic(d, spot, fx)
                InfoWertZeile(S.intrinsicValue, Fmt.price(inner), S.intrinsicValue, r2("opt.innerer"))
                InfoWertZeile(S.timeValue, Fmt.price((price - inner).coerceAtLeast(0.0)), S.timeValue, r2("opt.zeitwert"))
                InfoWertZeile(S.premium, Fmt.pct(Pricing.premiumPct(d, spot, now, fx, rate), 2), S.premium, r2("opt.aufgeld"))
                // Mit Position zum Einstand, wie der Optionsrechner; sonst zum Preis jetzt
                val be = Derivatives.gewinnschwelle(d, position?.position?.avgPrice?.takeIf { it > 0 } ?: price, fx)
                InfoWertZeile(S.breakEven, schwelleAnzeige(be, d.ccy, locale), S.breakEven, if (d.kind == app.tryfolio.data.DerivativeKind.PUT) app.tryfolio.i18n.Runde9aTexte.t("opt.schwelle.put") else r2("opt.schwelle"))
                greeks?.let {
                    SectionHeader(S.sensitivities)
                    val put = d.kind == app.tryfolio.data.DerivativeKind.PUT
                    InfoWertZeile(S.delta, app.tryfolio.engine.Runde9a.zahlMitMinus(it.delta, 3, locale), S.delta, app.tryfolio.i18n.Runde9aTexte.t(if (put) "opt.delta.put" else "opt.delta"))
                    // Gamma je Einheit des Basiswerts in dessen Waehrung (die Rechnung laeuft je Euro)
                    InfoWertZeile(S.gamma, app.tryfolio.engine.Runde9a.zahlMitMinus(app.tryfolio.engine.Runde9a.gammaJeBasiswert(it.gamma, fx), 4, locale), S.gamma, app.tryfolio.i18n.Runde9aTexte.t("opt.gamma"))
                    InfoWertZeile(S.vega, Fmt.price(it.vega), S.vega, app.tryfolio.i18n.Runde9aTexte.t("opt.vega"))
                    InfoWertZeile(S.theta, Fmt.price(it.theta), S.theta, app.tryfolio.i18n.Runde9aTexte.t("opt.theta"))
                }
            }

            KeyValueRow(S.currency, Fmt.anzeigeWaehrung)
            KeyValueRow(S.ratio, ratioText(d.ratio))

            // Risiko und Modellverlauf: eine Kernzeile, der Rest hinter dem Info-Symbol
            HinweisInfo(riskText(d) + " " + if (d.kind.isFactor) S.noFactorHistory else S.modelledHistory, modifier = Modifier.padding(vertical = 16.dp))
            Spacer(Modifier.height(if (!handelKursDa && !knockedOut && tradable) 158.dp else 110.dp))
        }

        // Der Sperrsatz braucht eigenen Platz: mit ihm steht die Leiste auf Hintergrund
        val sperrSatz = !handelKursDa && !knockedOut && tradable
        Box(Modifier.align(Alignment.BottomCenter).then(if (sperrSatz) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) {
          Column {
            if (sperrSatz) Text(
                handelSperreText(null, state.market.ohneVerbindung()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (position != null && knockedOut) {
                    // Ausgeknockt: statt Kaufen und Verkaufen die sofortige Ausbuchung (sonst automatisch nach zwei Tagen)
                    FloatingPill(label = S.settleNow, filled = true, modifier = Modifier.weight(1f)) { if (state.settleNow(d.id)) onBack() }
                } else if (position != null && position.position.verkauft) {
                    // Verkaufte Option: nur der Rueckkauf zum Briefkurs
                    var fragen by remember { mutableStateOf(false) }
                    FloatingPill(label = S.shZurueckkaufen, filled = true, enabled = price > 0 && spot > 0 && tradable && handelKursDa, modifier = Modifier.weight(1f)) { fragen = true }
                    if (fragen) StillhalterBestaetigen(S.shZurueckkaufen, { fragen = false }) { fragen = false; if (state.rueckkauf(d.id)) onBack() }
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
            price = state.bidAskAktuell(d.underlying, d).let { if (side == Side.BUY) it.second else it.first },
            side = side,
            cash = account.frei.coerceAtLeast(0.0),
            reserviert = account.reserved,
            gebundenGeld = account.gebunden,
            ownedQty = position?.qty ?: 0.0,
            allowFractional = false,
            derivative = d,
            // Der Gegenwert wird mit dem genauen Kurs gerechnet: vier Stellen, damit Stueck mal Kurs aufgeht
            kursText = { p: Double -> Fmt.priceStellen(Fmt.anzeige(p), Fmt.symbol, 4) },
            startMenge = if (side == Side.BUY) startMenge else 0,
            marketOpen = state.marketOpen(d.underlying, d),
            hoursHint = hoursLabel(MarketHours.status(null, true)),
            oeffnetUm = oeffnungsZeit(MarketHours.status(null, true)),
            kursDa = { state.kursAktuell(d.underlying) },
            onDismiss = { sheet = null },
            onMarket = { qty, note ->
                if (side == Side.BUY) state.buy(d.id, title, d.underlying, qty, d, note) else state.sell(d.id, qty, note)
            },
            onLimit = { qty, limit, type, validity, note, trail ->
                state.placeOrder(d.id, title, d.underlying, side, type, qty, limit, d, validity, note, trail)
            },
            // Eigene Depotregeln (seit 5.91): Hebelprodukt, Positionsgroesse, Guthaben
            regelWarnungen = { betrag, _ -> state.kaufWarnungen(d.id, betrag, 0.0, hebel = true).map { theseVerstossText(it) } },
            // Risikoregeln (0.78): ohne Stopp gelten hier die Tagesregeln
            risikoWarnungen = { kurs, stueck, stopp, ziel -> state.risikoWarnungen(kurs, stueck, stopp, ziel).map { risikoVerstossText(it) } },
            onGekauft = { _, bruch -> state.theseNachKauf(d.underlying, null, bruch) },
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
