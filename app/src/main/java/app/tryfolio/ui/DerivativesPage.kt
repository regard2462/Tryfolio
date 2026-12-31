package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.lerp
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Derivative
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isLong
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Pricing
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.Symbols
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class DerivTab { KNOCKOUT, WARRANT, FACTOR }

// Derivatives of an underlying: tabs for knock-outs, warrants and factors to swipe, filter pills,
// sortable columns and the selector at the bottom edge (leverage, delta or factor). An opened product lies
// above this page; swiped away downwards you are back here. The accent color comes from the underlying's logo.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DerivativesPage(
    state: AppState,
    symbol: String,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
    // Direction on opening: long (default) or short, for example from the long/short bar of the security page.
    initialLong: Boolean = true,
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val instrument = Symbols.find(symbol)
    val q = quotes[symbol]
    // Crypto: the app's name instead of the source's „Ethereum EUR“ (870)
    val name = (if (Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.CRYPTO) instrument?.name?.ifBlank { null } else null)
        ?: q?.name?.ifBlank { null } ?: instrument?.name ?: symbol
    val spot = q?.price ?: 0.0
    val spotNative = q?.nativePrice ?: 0.0
    val ccy = q?.nativeCurrency ?: "EUR"
    val fx = q?.fx ?: 1.0
    val rate = state.riskFree
    val accent = LogoColors.colors[symbol] ?: MaterialTheme.colorScheme.onSurface
    val accentIsCustom = LogoColors.colors[symbol] != null

    val pager = rememberPagerState { DerivTab.entries.size }
    val scope = rememberCoroutineScope()
    var long by rememberSaveable { mutableStateOf(initialLong) }
    // Per tab own sorting and own selector
    var ascending by rememberSaveable { mutableStateOf(listOf(true, true, true)) }
    // Warrants: 0 close to the price (default), 1 delta ascending, 2 delta descending
    var warrantSort by rememberSaveable { mutableStateOf(0) }
    var leverage by rememberSaveable { mutableStateOf(0) }
    var factor by rememberSaveable { mutableStateOf(0) }
    var deltaMin by rememberSaveable { mutableStateOf(0.0) }
    // Sorting by the additional columns per tab: 0 none, 1 second line left, 2 strike price or knock-out, 3 price
    var zweitSpalte by rememberSaveable { mutableStateOf(listOf(0, 0, 0)) }
    var zweitAuf by rememberSaveable { mutableStateOf(listOf(true, true, true)) }
    var customFaktorDialog by remember { mutableStateOf(false) }
    var customDialog by remember { mutableStateOf(false) }
    var custom by remember(symbol) { mutableStateOf<Derivative?>(null) }
    var vol by remember(symbol) { mutableStateOf(Derivatives.defaultVol(Symbols.typeOf(symbol))) }
    // Filters for warrants
    var strikeMin by rememberSaveable(symbol) { mutableStateOf(0.0) }
    var strikeMax by rememberSaveable(symbol) { mutableStateOf(0.0) }
    var expiryFrom by rememberSaveable(symbol) { mutableStateOf(0L) }
    var expiryTo by rememberSaveable(symbol) { mutableStateOf(0L) }
    var strikeSheet by remember { mutableStateOf(false) }
    var maturitySheet by rememberSheetOpen("DerivativesPage:maturitySheet#1")
    var optionsrechner by rememberSheetOpen("DerivativesPage:optionsrechner#1")
    var eigenesProdukt by rememberSheetOpen("DerivativesPage:eigenesProdukt#1")

    LaunchedEffect(symbol) { vol = state.volatilityFor(symbol) }

    // All products of a tab (before the filters).
    @Composable
    fun allOf(tab: DerivTab): List<Derivative> {
        val now = System.currentTimeMillis()
        val liste = remember(symbol, spotNative, spot, tab, long, vol, q?.prevClose) {
            if (spot <= 0 || spotNative <= 0) emptyList() else when (tab) {
                DerivTab.KNOCKOUT -> Derivatives.knockouts(symbol, name, spotNative, ccy, long, now = now)
                DerivTab.FACTOR -> Derivatives.factors(symbol, name, spot, now = now, vortag = q?.prevClose ?: 0.0).filter { if (long) it.factor > 0 else it.factor < 0 }
                DerivTab.WARRANT -> Derivatives.warrants(symbol, name, spotNative, ccy, vol, long, now)
            }
        }
        LaunchedEffect(liste) { state.registerDerivatives(liste) }
        return liste
    }

    // Metric per product: leverage, delta or factor
    fun measure(d: Derivative): Double {
        val now = System.currentTimeMillis()
        return when {
            d.kind.isFactor -> abs(d.factor)
            d.kind.isKnockout -> Pricing.leverage(d, spot, now, fx, rate)
            else -> Pricing.greeks(d, spot, now, fx, rate)?.delta ?: 0.0
        }
    }

    val listen = remember { List(DerivTab.entries.size) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val warrantsAll = allOf(DerivTab.WARRANT)
    val strikeAll = remember(warrantsAll) { warrantsAll.map { it.strike } }
    val strikeStep = Derivatives.strikeStep(spotNative)
    // Hit count in the sheets: applies to the combination with the other filters (round 9a, 2003)
    fun matchesIgnoringStrike(d: Derivative) = app.tryfolio.engine.Runde9a.isDeltaRelevant(measure(d), deltaMin) &&
        (expiryFrom <= 0 || d.expiry >= expiryFrom) && (expiryTo <= 0 || d.expiry <= expiryTo + 86_400_000L)
    fun matchesIgnoringMaturity(d: Derivative) = app.tryfolio.engine.Runde9a.isDeltaRelevant(measure(d), deltaMin) &&
        (strikeMin <= 0 || d.strike >= strikeMin - 1e-9) && (strikeMax <= 0 || d.strike <= strikeMax + 1e-9)
    val strikeAktiv = strikeAll.isNotEmpty() && strikeMin > 0 && (strikeMin > strikeAll.min() + 1e-9 || strikeMax < strikeAll.max() - 1e-9)
    val fristAktiv = expiryFrom > 0 || expiryTo > 0
    LaunchedEffect(strikeAll) {
        if (strikeAll.isNotEmpty() && strikeMin == 0.0) { strikeMin = strikeAll.min(); strikeMax = strikeAll.max() }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { !listen[pager.currentPage].canScrollBackward },
    ) {
        ScreenHeader(S.derivatives, "$name  ${if (spot > 0) Fmt.price(spot) else "–"}", onBack)
        val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, DerivTab.entries.size - 1f)
        Row(
            Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            listOf(S.knockOuts, S.warrants, S.factors).forEachIndexed { i, label ->
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    color = lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.onSurface, (1f - abs(pos - i)).coerceIn(0f, 1f)),
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.textButton { scope.launch { pager.animateScrollToPage(i) } },
                )
            }
        }
        HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize().mouseSwipe(pager)) { seite ->
            val tab = DerivTab.entries[seite]
            val all = if (tab == DerivTab.WARRANT) warrantsAll else allOf(tab)
            val auf = ascending[seite]
            val shown = remember(all, leverage, factor, deltaMin, auf, warrantSort, spot, strikeMin, strikeMax, expiryFrom, expiryTo, custom, long, zweitSpalte, zweitAuf) {
                val list = all.map { it to measure(it) }
                    .filter { (d, m) ->
                        when (tab) {
                            DerivTab.KNOCKOUT -> leverage == 0 || m >= leverage - 0.5
                            DerivTab.FACTOR -> factor == 0 || m >= factor - 0.5
                            // Practically worthless warrants (delta below 0,005) do not lead the list
                            DerivTab.WARRANT -> app.tryfolio.engine.Runde9a.isDeltaRelevant(m, deltaMin) &&
                                (strikeMin <= 0 || d.strike >= strikeMin - 1e-9) && (strikeMax <= 0 || d.strike <= strikeMax + 1e-9) &&
                                (expiryFrom <= 0 || d.expiry >= expiryFrom) && (expiryTo <= 0 || d.expiry <= expiryTo + 86_400_000L)
                        }
                    }
                    .let {
                        if (tab == DerivTab.WARRANT) when (warrantSort) {
                            0 -> app.tryfolio.engine.DerivateListe.closeTo(it, spotNative, { d -> d.strike }, { d -> d.expiry })
                            1 -> it.sortedBy { (_, m) -> m }
                            else -> it.sortedByDescending { (_, m) -> m }
                        } else it.sortedBy { (_, m) -> m }.let { s -> if (auf) s else s.reversed() }
                    }
                    .let { l ->
                        val zk = zweitSpalte[seite]
                        if (zk == 0) l else {
                            val jetzt = System.currentTimeMillis()
                            app.tryfolio.engine.Runde9a.sortRows(
                                l, when (zk) { 1 -> app.tryfolio.engine.Runde9a.Spalte.ZWEIT; 2 -> app.tryfolio.engine.Runde9a.Spalte.SCHWELLE; else -> app.tryfolio.engine.Runde9a.Spalte.PREIS }, zweitAuf[seite],
                                zweit = { d -> if (d.kind.isKnockout) Pricing.distanceToBarrier(d, spot, fx) else d.expiry.toDouble() },
                                schwelle = { d -> if (d.kind.isKnockout) d.barrier else d.strike },
                                preis = { d -> Pricing.price(d, spot, jetzt, fx, rate) },
                            )
                        }
                    }
                val c = custom
                if (c != null && tab == DerivTab.KNOCKOUT && (c.kind.isLong == long)) listOf(c to measure(c)) + list else list
            }
            val listState = listen[seite]
            when (tab) {
                DerivTab.KNOCKOUT -> LaunchedEffect(leverage, long, custom) { listState.scrollToItem(0) }
                DerivTab.FACTOR -> LaunchedEffect(factor, long) { listState.scrollToItem(0) }
                DerivTab.WARRANT -> LaunchedEffect(deltaMin, long) { listState.scrollToItem(0) }
            }

            Box(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Call/long green, put/short red as elsewhere in the app
                            val sig = LocalSignal.current
                            if (tab == DerivTab.WARRANT) {
                                FilterPill(S.call, active = long, accent = sig.up) { long = true }
                                FilterPill(S.put, active = !long, accent = sig.down) { long = false }
                                FilterPill(S.strikePrice, active = strikeAktiv, chevron = true) { strikeSheet = true }
                                FilterPill(S.maturity, active = fristAktiv, chevron = true) { maturitySheet = true }
                            } else {
                                FilterPill(S.long, active = long, accent = sig.up) { long = true }
                                FilterPill(S.short, active = !long, accent = sig.down) { long = false }
                            }
                        }
                    }

                    if (tab == DerivTab.WARRANT && state.market.isOptionsCandidate(symbol)) item { NavRow(S.orKarte) { optionsrechner = true } }

                    // [0.88] Real product by ISIN from the key information document, in all three tabs
                    item(key = "eigenes-produkt") { NavRow(app.tryfolio.i18n.EigenesHebel0912Texte.t("zeile"), app.tryfolio.i18n.EigenesHebel0912Texte.t("zeile.sub")) { eigenesProdukt = true } }

                    // No explanatory text and no warning above the list (22.11.)

                    item {
                        // Header line as in 0.80: on the left the sorting by leverage (delta, factor), on the right only the barrier
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier
                                    .textClick(4.dp) {
                                        zweitSpalte = zweitSpalte.toMutableList().also { it[seite] = 0 }
                                        if (tab == DerivTab.WARRANT) warrantSort = (warrantSort + 1) % 3
                                        else ascending = ascending.toMutableList().also { it[seite] = !it[seite] }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(when (tab) { DerivTab.FACTOR -> S.factor; DerivTab.WARRANT -> if (warrantSort == 0 || false) Verstaendnis081Texte.t(if (app.tryfolio.engine.DerivateListe.isDistanceOnly(shown, spotNative, { d -> d.strike })) "dv.nachAbstand" else "dv.amGeld") else S.delta; else -> S.leverage }, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.width(6.dp))
                                if (tab == DerivTab.WARRANT && warrantSort == 0) SortIndicator(false, true) else SortArrow(if (tab == DerivTab.WARRANT) warrantSort == 1 else auf)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                when (tab) { DerivTab.KNOCKOUT -> S.knockOut; DerivTab.FACTOR -> app.tryfolio.i18n.DiagrammTexte.t("dv.preis"); else -> S.strikePrice },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (shown.isEmpty()) {
                        item { EmptyHint(if (spot <= 0) (if (state.market.isOffline()) app.tryfolio.i18n.Runde12Texte.t("leer.netz") else S.noPriceForProduct) else S.noProductForFilter) }
                    } else {
                        itemsIndexed(shown, key = { _, e -> e.first.id }, contentType = { _, _ -> "produkt" }) { i, (d, m) ->
                            if (i > 0) SeparatorLine()
                            DerivativeRow(d, m, spot, fx, rate, tab, isCustom = d.id == custom?.id) { onPick(d.id) }
                        }
                    }

                    item { Spacer(Modifier.height(150.dp)) }
                }

                // Selector at the bottom edge
                when (tab) {
                    DerivTab.KNOCKOUT -> Stepper(
                        text = if (leverage <= 0) S.allLeverages else "$leverage×",
                        minusEnabled = leverage > 0, plusEnabled = leverage < Derivatives.MAX_LEVERAGE,
                        accent = accent,
                        onMinus = { leverage = (leverage - 1).coerceAtLeast(0) }, onPlus = { leverage = (leverage + 1).coerceAtMost(Derivatives.MAX_LEVERAGE) },
                        onTap = { customDialog = true },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    DerivTab.FACTOR -> Stepper(
                        text = if (factor <= 0) S.allFactors else "$factor×",
                        minusEnabled = factor > 0, plusEnabled = factor < Derivatives.MAX_FACTOR,
                        accent = accent,
                        // From „alle“ (all) it goes to the smallest factor, not to 1 (there is no product there)
                        onMinus = { factor = if (factor <= Derivatives.MIN_FACTOR) 0 else factor - 1 },
                        onPlus = { factor = app.tryfolio.engine.Runde9a.nextFactor(factor, Derivatives.MIN_FACTOR, Derivatives.MAX_FACTOR) },
                        onTap = { customFaktorDialog = true },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    DerivTab.WARRANT -> Stepper(
                        text = app.tryfolio.engine.Runde9a.numberWithMinus(if (long) deltaMin else -deltaMin, 2, I18n.locale),
                        // Call: delta runs from 0 to 1 (plus active); put: from 0 to -1 (minus active)
                        minusEnabled = if (long) deltaMin > 0 else deltaMin < 0.999,
                        plusEnabled = if (long) deltaMin < 0.999 else deltaMin > 0,
                        accent = accent,
                        onMinus = { deltaMin = if (long) (deltaMin - 0.05).coerceAtLeast(0.0) else (deltaMin + 0.05).coerceAtMost(1.0) },
                        onPlus = { deltaMin = if (long) (deltaMin + 0.05).coerceAtMost(1.0) else (deltaMin - 0.05).coerceAtLeast(0.0) },
                        onTap = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                        hint = S.deltaFilter,
                    )
                }
            }
        }
    }

    if (customFaktorDialog) {
        NumberInputDialog(
            titel = app.tryfolio.i18n.Runde9aTexte.t("faktor.titel"), bereich = app.tryfolio.i18n.Runde9aTexte.t("faktor.bereich", Derivatives.MIN_FACTOR.toString(), Derivatives.MAX_FACTOR.toString()),
            min = Derivatives.MIN_FACTOR.toDouble(), max = Derivatives.MAX_FACTOR.toDouble(), ganz = true,
            onDismiss = { customFaktorDialog = false },
            onConfirm = { f -> customFaktorDialog = false; factor = f?.roundToInt()?.coerceIn(Derivatives.MIN_FACTOR, Derivatives.MAX_FACTOR) ?: 0 },
        )
    }
    if (customDialog) {
        NumberInputDialog(
            titel = S.customLeverage, bereich = app.tryfolio.i18n.Runde9aTexte.t("hebel.bereich", Derivatives.MIN_LEVERAGE.toString(), Fmt.num(Derivatives.MAX_CUSTOM_LEVERAGE.toDouble(), 0)),
            min = Derivatives.MIN_LEVERAGE.toDouble(), max = Derivatives.MAX_CUSTOM_LEVERAGE.toDouble(), ganz = false,
            onDismiss = { customDialog = false },
            onConfirm = { lev ->
                customDialog = false
                if (lev == null) { leverage = 0; custom = null }
                else {
                    val whole = lev == lev.roundToInt().toDouble()
                    // Whole numbers up to 200 filter the list, otherwise an own product is issued
                    if (whole && lev <= Derivatives.MAX_LEVERAGE) { leverage = lev.roundToInt(); custom = null }
                    else { custom = state.customKnockout(symbol, long, lev); leverage = 0 }
                }
            },
        )
    }

    if (strikeSheet && strikeAll.isNotEmpty()) {
        StrikeFilterSheet(
            min = strikeMin, max = strikeMax, step = strikeStep, ccy = ccy,
            bounds = strikeAll.min() to strikeAll.max(),
            count = { lo, hi -> warrantsAll.count { it.strike >= lo - 1e-9 && it.strike <= hi + 1e-9 && matchesIgnoringStrike(it) } },
            onDismiss = { strikeSheet = false },
            onApply = { lo, hi -> strikeMin = lo; strikeMax = hi; strikeSheet = false },
        )
    }
    if (eigenesProdukt) CustomProductSheet(state, symbol, name, vol, long, onDismiss = { eigenesProdukt = false }, onDerivat = { id -> eigenesProdukt = false; onPick(id) })
    if (optionsrechner) OptionsCalculatorSheet(state, symbol, onDismiss = { optionsrechner = false }, onDerivat = onPick)
    if (maturitySheet) {
        MaturityFilterSheet(
            from = expiryFrom, to = expiryTo,
            count = { lo, hi -> warrantsAll.count { (lo <= 0 || it.expiry >= lo) && (hi <= 0 || it.expiry <= hi + 86_400_000L) && matchesIgnoringMaturity(it) } },
            onDismiss = { maturitySheet = false },
            onApply = { lo, hi -> expiryFrom = lo; expiryTo = hi; maturitySheet = false },
        )
    }
}

@Composable
private fun SortArrow(ascending: Boolean) {
    DirectionTriangle(if (ascending) 1.0 else -1.0, color = MaterialTheme.colorScheme.onSurface)
}

// Marker on a sortable column: active as a triangle in text color, otherwise pale (shows that the column is tappable).
@Composable
private fun SortIndicator(aktiv: Boolean, aufsteigend: Boolean) {
    if (aktiv) SortArrow(aufsteigend)
    else DirectionTriangle(1.0, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
}

// Selector at the bottom: minus, display field (tappable) and plus in the underlying's accent color.
@Composable
private fun Stepper(
    text: String,
    minusEnabled: Boolean,
    plusEnabled: Boolean,
    accent: Color,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StepButton(accent = accent, enabled = minusEnabled, onClick = onMinus) { MinusGlyph(color = if (minusEnabled) contentColorOn(accent) else accent.copy(alpha = 0.5f)) }
            Box(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(Radius.field))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onTap),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            StepButton(accent = accent, enabled = plusEnabled, onClick = onPlus) { PlusGlyph(color = if (plusEnabled) contentColorOn(accent) else accent.copy(alpha = 0.5f)) }
        }
    }
}

@Composable
private fun StepButton(accent: Color, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(width = 64.dp, height = 56.dp)
            .clip(RoundedCornerShape(Radius.field))
            .background(if (enabled) accent else accent.copy(alpha = 0.22f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// Own number for the bars (leverage, factor): with the range below the field; empty removes the filter.
@Composable
private fun NumberInputDialog(titel: String, bereich: String, min: Double, max: Double, ganz: Boolean, onDismiss: () -> Unit, onConfirm: (Double?) -> Unit) {
    var text by remember { mutableStateOf("") }
    val parsed = parseAmountText(text)
    val valid = text.isBlank() || (parsed != null && parsed >= min && parsed <= max && (!ganz || parsed == parsed.roundToInt().toDouble()))
    fun confirm() { if (text.isBlank()) onConfirm(null) else if (valid) onConfirm(parsed) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.card),
        title = { Text(titel, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() || (!ganz && (it == ',' || it == '.')) }.take(6) },
                    singleLine = true,
                    isError = !valid,
                    shape = RoundedCornerShape(Radius.field),
                    suffix = { Text("×") },
                    placeholder = { Text(bereich) },
                    supportingText = { Text(bereich) },
                    keyboardOptions = KeyboardOptions(keyboardType = if (ganz) KeyboardType.Number else KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { confirm() }) { Text(S.apply) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

// Strike price: minimum and maximum strike with plus/minus, result count, apply.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StrikeFilterSheet(
    min: Double, max: Double, step: Double, ccy: String, bounds: Pair<Double, Double>,
    count: (Double, Double) -> Int, onDismiss: () -> Unit, onApply: (Double, Double) -> Unit,
) {
    var lo by remember { mutableStateOf(if (min > 0) min else bounds.first) }
    var hi by remember { mutableStateOf(if (max > 0) max else bounds.second) }
    val n = count(lo, hi)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.sheet),
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(S.strikePrice, style = MaterialTheme.typography.headlineSmall)
            Text(S.resultsCount(n), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            StrikeStepper(S.minStrike, lo, ccy, minusEnabled = lo > bounds.first + 1e-9, plusEnabled = lo + step <= hi + 1e-9,
                onMinus = { lo = (lo - step).coerceAtLeast(bounds.first) }, onPlus = { lo = (lo + step).coerceAtMost(hi) })
            Spacer(Modifier.height(24.dp))
            StrikeStepper(S.maxStrike, hi, ccy, minusEnabled = hi - step >= lo - 1e-9, plusEnabled = hi < bounds.second - 1e-9,
                onMinus = { hi = (hi - step).coerceAtLeast(lo) }, onPlus = { hi = (hi + step).coerceAtMost(bounds.second) })
            Spacer(Modifier.height(28.dp))
            Row { Spacer(Modifier.weight(1f)); FloatingPill(label = S.apply, enabled = n > 0) { onApply(lo, hi) } }
        }
    }
}

@Composable
private fun StrikeStepper(title: String, value: Double, ccy: String, minusEnabled: Boolean, plusEnabled: Boolean, onMinus: () -> Unit, onPlus: () -> Unit) {
    val accent = MaterialTheme.colorScheme.onSurface
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StepButton(accent = accent, enabled = minusEnabled, onClick = onMinus) { MinusGlyph(color = if (minusEnabled) contentColorOn(accent) else accent.copy(alpha = 0.5f)) }
        Text(Derivatives.money(value, ccy, I18n.locale), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton(accent = accent, enabled = plusEnabled, onClick = onPlus) { PlusGlyph(color = if (plusEnabled) contentColorOn(accent) else accent.copy(alpha = 0.5f)) }
    }
}

// Maturity: start date and end date.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaturityFilterSheet(from: Long, to: Long, count: (Long, Long) -> Int, onDismiss: () -> Unit, onApply: (Long, Long) -> Unit) {
    var lo by remember { mutableStateOf(from) }
    var hi by remember { mutableStateOf(to) }
    var picking by remember { mutableStateOf<Int?>(null) }
    val n = count(lo, hi)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.sheet),
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(S.maturity, style = MaterialTheme.typography.headlineSmall)
            Text(S.resultsCount(n), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            DateField(S.startDateFilter, lo) { picking = 0 }
            Spacer(Modifier.height(18.dp))
            DateField(S.endDateFilter, hi) { picking = 1 }
            Spacer(Modifier.height(28.dp))
            Row {
                Text(S.none, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.textClick(12.dp) { lo = 0L; hi = 0L }.padding(12.dp))
                Spacer(Modifier.weight(1f))
                FloatingPill(label = S.apply, enabled = n > 0) { onApply(lo, hi) }
            }
        }
    }
    picking?.let { which ->
        val st = rememberDatePickerState(initialSelectedDateMillis = (if (which == 0) lo else hi).takeIf { it > 0 } ?: System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = { TextButton(onClick = { st.selectedDateMillis?.let { ms -> val (a, b) = app.tryfolio.engine.Runde9a.dateRangeLimits(lo, hi, which == 0, ms); lo = a; hi = b }; picking = null }) { Text(S.apply) } },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(S.cancel) } },
        ) { DatePicker(state = st, showModeToggle = false) }
    }
}

@Composable
private fun DateField(label: String, value: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (value > 0) Fmt.date(value) else "–", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun DerivativeRow(d: Derivative, m: Double, spot: Double, fx: Double, rate: Double, tab: DerivTab, isCustom: Boolean, onClick: () -> Unit) {
    val now = System.currentTimeMillis()
    val price = Pricing.price(d, spot, now, fx, rate)
    val dist = Pricing.distanceToBarrier(d, spot, fx)
    val locale = I18n.locale

    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                when (tab) {
                    DerivTab.WARRANT -> app.tryfolio.engine.Runde9a.numberWithMinus(m, 2, locale)
                    DerivTab.FACTOR -> "${Fmt.num(m, 0)}×"
                    else -> "${Fmt.num(m, 2)}×"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            // The product type is in the tab and is not repeated per row
            val zusatz = when (tab) {
                DerivTab.KNOCKOUT -> (if (isCustom) S.leverageOwn + "  " else "") + S.distance(Fmt.pct(dist, 2))
                DerivTab.FACTOR -> ""
                DerivTab.WARRANT -> Fmt.shortDate(d.expiry)
            }
            if (zusatz.isNotEmpty()) DotSeparatedText(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (tab == DerivTab.FACTOR) {
                Text(Fmt.price(price), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
            } else {
                Text(
                    when (tab) {
                        DerivTab.KNOCKOUT -> thresholdDisplay(d.barrier, d.ccy, locale)
                        else -> thresholdDisplay(d.strike, d.ccy, locale)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(Fmt.price(price), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// Knock-out barrier and strike in the display currency like the price next to it (870); without a currency rate in their own.
internal fun thresholdDisplay(v: Double, ccy: String, locale: java.util.Locale): String {
    val je = Fmt.perEuro(ccy)
    return if (je > 0 && v.isFinite()) Fmt.price(v / je) else Derivatives.money(v, ccy, locale)
}
