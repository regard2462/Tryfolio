package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import app.tryfolio.data.Backup
import app.tryfolio.plattform.rememberTextSaver
import app.tryfolio.plattform.BackButtonHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Adds a security bought elsewhere with purchase date, share count and purchase price to the portfolio.
// No money flows. History and result compute from the purchase date.
@Composable
fun ImportScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    var symbol by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val chosen = symbol
    var daten by rememberSaveable { mutableStateOf(false) }
    if (daten) {
        BackButtonHandler { daten = false }
        ImportArea(state, onBack = { daten = false })
    } else if (chosen == null) {
        ImportSearch(state, onBack, onDaten = { daten = true }) { s, n -> symbol = s; name = n }
    } else {
        BackButtonHandler { symbol = null }
        ImportForm(state, chosen, name, onChange = { symbol = null }, onDone = { onBack(); onOpen(chosen) })
    }
}

// Step 1: choose security

@Composable
private fun ImportSearch(state: AppState, onBack: () -> Unit, onDaten: () -> Unit, onPick: (String, String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var remote by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }
    val local = remember(query) { Symbols.search(query).filter { it.type.directlyTradable } }

    // For what the network search is finished: until then "lädt" (loading) is shown, after that hits, "Meintest du" (Did you mean) or "Keine Treffer" (No hits) (886)
    var fertigFuer by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        remote = emptyList()
        if (!app.tryfolio.engine.Wertsuche.shouldSearchOnline(query.trim())) { fertigFuer = query.trim(); return@LaunchedEffect }
        try {
            delay(350)
            val known = local.map { it.symbol }.toSet()
            remote = state.market.search(query.trim()).distinctBy { it.symbol }
                .filter { it.symbol !in known && Symbols.typeOf(it.symbol).directlyTradable }.take(12)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { remote = emptyList() }
        fertigFuer = query.trim()
    }
    val sucht = app.tryfolio.engine.Wertsuche.shouldSearchOnline(query.trim()) && fertigFuer != query.trim()
    val aehnlich = remember(query, local.isEmpty()) {
        if (local.isEmpty() && query.trim().length >= 2) app.tryfolio.engine.Runde2Logik.fuzzyMatches(query.trim(), Symbols.allOf().map { it.symbol to it.name }).filter { Symbols.typeOf(it.first).directlyTradable } else emptyList()
    }

    // Whole portfolio from a portfolio file or the backup.
    val portfolioImport = rememberPortfolioImport(state)
    // Same path as in the profile: with user data and the choice whether to encrypt
    val portfolioExport = rememberExportWithChoice(state) { text, ok ->
        state.showToast(if (ok) state.exportMessage(text.length / 1024 + 1) else S.exportFailed)
    }

    // Swipe away downwards as soon as the list is at the top.
    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().sheetDismiss(dismiss) { !liste.canScrollBackward },
        state = liste,
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(S.importPosition, style = MaterialTheme.typography.headlineLarge)
                Text(
                    S.importIntro, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, modifier = Modifier.width(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(S.importSearchHint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (query.isBlank()) {
            item {
                SectionHeader(S.importFileSection)
                NavRow(S.importPortfolioJson, "") { portfolioImport() }
                NavRow(app.tryfolio.i18n.ImportTexte.t("titel"), app.tryfolio.i18n.ImportTexte.t("einleitung")) { onDaten() }
                NavRow(S.exportPortfolioJson, S.exportNotizen) { portfolioExport() }
            }
            item { SectionHeader(S.popular) }
            itemsIndexed(Symbols.popular.filter { app.tryfolio.engine.Runde8aLogik.isPopularForCountry(it.symbol, app.tryfolio.engine.Regionen.aktuell) }, key = { _, it -> "pop-" + it.symbol }) { zi, inst ->
                AssetRow(symbol = inst.symbol, name = inst.name, subtitle = inst.symbol, trenner = zi > 0) { onPick(inst.symbol, inst.name) }
            }
        } else {
            // [0.90] An exact ticker hit of the network search is placed above the catalog (e.g. GLD)
            val genauNetz = remote.filter { app.tryfolio.engine.Wertsuche.isExactMatch(query, it.symbol) }
            val netzRest = remote - genauNetz.toSet()
            itemsIndexed(genauNetz, key = { _, it -> "gen-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, hit ->
                AssetRow(symbol = hit.symbol, name = hit.name, subtitle = listOf(hit.symbol, hit.exchange).filter { it.isNotBlank() }.joinToString("  "), trenner = zi > 0) {
                    onPick(hit.symbol, hit.name)
                }
            }
            itemsIndexed(local, key = { _, it -> "loc-" + it.symbol }) { zi, inst ->
                AssetRow(symbol = inst.symbol, name = inst.name, subtitle = inst.symbol, trenner = zi > 0 || genauNetz.isNotEmpty()) { onPick(inst.symbol, inst.name) }
            }
            itemsIndexed(netzRest, key = { _, it -> "rem-" + it.symbol }) { zi, hit ->
                AssetRow(symbol = hit.symbol, name = hit.name, subtitle = listOf(hit.symbol, hit.exchange).filter { it.isNotBlank() }.joinToString("  "), trenner = zi > 0 || local.isNotEmpty() || genauNetz.isNotEmpty()) {
                    onPick(hit.symbol, hit.name)
                }
            }
            if (app.tryfolio.market.SecRueckfall.isFromCoinGecko(remote)) item(key = "coingecko") { CoinGeckoAttribution() }
            if (local.isEmpty() && remote.isEmpty() && !sucht && aehnlich.isNotEmpty()) {
                item(key = "kopf-aehnlich") { SectionHeader(app.tryfolio.i18n.Runde2Texte.t("su.meintest")) }
                itemsIndexed(aehnlich, key = { _, v -> "aehnlich-" + v.first }) { zi, v ->
                    AssetRow(symbol = v.first, name = v.second, subtitle = v.first, trenner = zi > 0) { onPick(v.first, v.second) }
                }
            }
            if (local.isEmpty() && remote.isEmpty() && aehnlich.isEmpty() || (sucht && local.isEmpty() && remote.isEmpty())) {
                item(key = "leer") { EmptyHint(if (sucht) S.loading else S.noResults) }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Step 2: purchase date, share count, purchase price

private enum class ImportField { QTY, PRICE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportForm(state: AppState, symbol: String, name: String, onChange: () -> Unit, onDone: () -> Unit) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    LaunchedEffect(symbol) { state.market.track(listOf(symbol)) }

    val today = remember { LocalDate.now() }
    var dayEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var qtyInput by rememberSaveable { mutableStateOf("") }
    var priceInput by rememberSaveable { mutableStateOf("") }
    var priceTouched by rememberSaveable { mutableStateOf(false) }
    var field by rememberSaveable { mutableStateOf(ImportField.QTY) }
    var showPicker by remember { mutableStateOf(false) }
    var close by remember { mutableStateOf<Candle?>(null) }
    var closeLoaded by remember { mutableStateOf(false) }

    val day = LocalDate.ofEpochDay(dayEpoch)
    // Time of the booking: noon of the purchase date, today at most now.
    val purchasedAt = minOf(day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), System.currentTimeMillis())
    val dayStart = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    // [0.90] Rate with which the security's display computes: if it is quoted in the display currency, the listing's own rate
    // (like the position detail), otherwise that of the display currency. Booking and suggestion take exactly that one.
    val quote = quotes[symbol]
    val nativKurs = app.tryfolio.engine.KaufTagKurs.nativeUnitPrice(
        Fmt.anzeigeWaehrung, quote?.nativeCurrency.orEmpty(), if (quote != null && quote.price > 0) quote.nativePrice / quote.price else 0.0,
    )
    val heuteKurs = nativKurs ?: Fmt.anzeigeJeEuro
    // Closing price (euros) of the purchase day in the display currency as a number, as the line below names it
    fun suggestedAmount(euro: Double): Double = Fmt.purchasePriceToInput(euro, purchasedAt, heuteKurs, nativKurs != null)
    fun suggestionFor(euro: Double): String { val z = suggestedAmount(euro); return toInput(z, if (z < 1) 4 else 2) }

    LaunchedEffect(symbol, dayEpoch) {
        closeLoaded = false
        // The suggestion of the previous day no longer applies; without a closing price the field stays empty
        close = null
        if (!priceTouched) priceInput = ""
        close = state.closeOn(symbol, dayStart)
        closeLoaded = true
        val c = close
        if (c != null && !priceTouched) priceInput = suggestionFor(c.close)
    }
    // [0.90] If the exchange rate history arrives only now, a not yet typed suggestion adjusts to the rate of the purchase day
    LaunchedEffect(Fmt.kaufkursStand, Fmt.anzeigeWaehrung, nativKurs) {
        val c = close
        if (c != null && !priceTouched) priceInput = suggestionFor(c.close)
    }

    val qty = parseAmount(qtyInput)
    // The purchase price is typed in the display currency, imported in euros at the rate of the purchase day [0.90]
    val price = Fmt.purchasePriceFromInput(parseAmount(priceInput), purchasedAt, heuteKurs)
    val current = quotes[symbol]?.price?.takeIf { it.isFinite() && it > 0 }
    // Purchase value as the display shows it afterwards: typed price times shares in the display currency, as a euro amount of today
    val cost = Fmt.eurosFromInput(qty * parseAmount(priceInput))
    val valueNow = current?.let { qty * it }
    val ready = qty > 0 && price > 0

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onChange) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
            }
            Text(S.importPosition, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(10.dp))
            AssetRow(
                symbol = symbol, name = name,
                subtitle = listOfNotNull(symbol, current?.let { Fmt.priceEuro(it) }).joinToString("  "),
                rightPlain = S.change, onClick = onChange,
            )

            Row(
                Modifier.fillMaxWidth().clickable { showPicker = true }.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(S.importDate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.date(purchasedAt), style = MaterialTheme.typography.titleMedium)
                }
                Text(S.change, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                ChevronRight()
            }

            // Tapping selects the field, the numeric keypad appears below.
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                InputBox(S.toolShares, displayAmount(qtyInput), active = field == ImportField.QTY, modifier = Modifier.weight(1f)) { field = ImportField.QTY }
                Spacer(Modifier.width(12.dp))
                InputBox(S.importPrice, Fmt.inputCurrencyText(displayAmount(priceInput)), active = field == ImportField.PRICE, modifier = Modifier.weight(1f)) { field = ImportField.PRICE }
            }
            val c = close
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        c != null -> S.importCloseOn(Fmt.date(c.t), Fmt.price(suggestedAmount(c.close) / Fmt.anzeigeJeEuro))
                        closeLoaded -> S.importNoClose
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                // The button only appears if the typed price deviates from the closing price, compared as displayed (887)
                if (c != null && suggestionFor(c.close) != priceInput) {
                    Text(
                        S.importUseClose, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.textClick(10.dp) {
                            priceInput = suggestionFor(c.close); priceTouched = true
                        }.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            KeyValueRow(S.importCostBasis, Fmt.parseEuroAmount(cost))
            if (valueNow != null) {
                KeyValueRow(S.importValueToday, Fmt.parseEuroAmount(valueNow))
                val diff = valueNow - cost
                val pct = if (cost > 0) diff / cost * 100.0 else 0.0
                KeyValueRow(
                    S.importResult,
                    if (ready) Fmt.signedEuro(diff) + "  " + (if (pct >= 0) "+" else "−") + Fmt.pct(abs(pct)) else "–",
                    valueColor = if (!ready) null else LocalSignal.current.forChange(diff),
                )
            }
            Text(
                S.importDividendNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Keypad(allowDecimal = true, onDigit = { dgt ->
                if (field == ImportField.QTY) qtyInput = appendDigit(qtyInput, dgt, 6)
                else { priceInput = appendDigit(priceInput, dgt, 4); priceTouched = true }
            }, onBackspace = {
                if (field == ImportField.QTY) qtyInput = qtyInput.dropLast(1)
                else { priceInput = priceInput.dropLast(1); priceTouched = true }
            })
            Spacer(Modifier.height(10.dp))
            FloatingPill(label = S.importConfirm, enabled = ready, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                if (state.importPosition(symbol, name, qty, price, purchasedAt)) onDone()
            }
        }
    }

    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = 1980..today.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= today
                override fun isSelectableYear(year: Int): Boolean = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        if (picked <= today) { dayEpoch = picked.toEpochDay(); priceTouched = false }
                    }
                    showPicker = false
                }) { Text(S.apply) }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text(S.cancel) } },
        ) { DatePicker(state = pickerState, showModeToggle = false) }
    }
}

@Composable
private fun InputBox(label: String, value: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.field))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = if (active) 1.5.dp else 0.dp,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(Radius.field),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
    }
}
