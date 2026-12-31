package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Derivative
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.Validity
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.engine.Anlagethese
import app.tryfolio.engine.AtrAbstand
import app.tryfolio.engine.Risikoregeln
import app.tryfolio.engine.Runde2Logik
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.Runde4Texte
import app.tryfolio.i18n.Runde15Texte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.S
import androidx.compose.foundation.verticalScroll as grundScroll
import app.tryfolio.i18n.Verstaendnis081Texte
import kotlin.math.floor

private enum class TradeStep { INPUT, REVIEW }
private enum class Editing { AMOUNT, LIMIT, TRAIL, ZIEL }

// Order form in two steps: first amount or share count, order type and, for limit and stop, the validity,
// then the overview with equivalent value, external cost flat fee, trading venue and, for leveraged products, product costs and
// risk warning. Outside trading hours market orders are blocked.
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TradeSheet(
    title: String,
    subtitle: String,
    price: Double,
    side: Side,
    cash: Double,
    ownedQty: Double,
    allowFractional: Boolean,
    derivative: Derivative?,
    startMenge: Int = 0,
    marketOpen: Boolean = true,
    hoursHint: String = "",
    // [0.81] Price without a running quote (close only, from a fallback source): explicit note in the ticket, empty = running price
    kursHinweis: String = "",
    // Time of the next opening in the exchange's local time (empty = unknown), for the sentence on the limit order
    oeffnetUm: String = "",
    // Unit of the quantity instead of „Stk.“, such as the currency of a currency pair („USD“); null = units
    einheit: String? = null,
    // Price of the row above and ask/bid price; for a currency pair the exchange rate instead of euros per unit
    kursText: (Double) -> String = { Fmt.priceEuro(it) },
    // Last remembered price with its date (full sentence) if there is no fresh price; empty = nothing remembered
    kursAlt: String = "",
    // Is the price valid now (real clock, the same rule as on the page: Trading.isQuoteFresh)? The sheet asks again when drawing, every few
    // seconds and on submit; a price that was fresh on opening also ages while the sheet is open
    kursDa: () -> Boolean = { true },
    allowOrders: Boolean = true,
    onDismiss: () -> Unit,
    onMarket: (qty: Double, note: String) -> Boolean,
    onLimit: (qty: Double, limit: Double, type: OrderType, validity: Validity, note: String, trailPct: Double) -> Boolean,
    // Since 5.91: investment thesis on purchase (theseErlaubt) and warnings of one's own portfolio rules. regelWarnungen gets
    // equivalent value and cap from the thesis; onGekauft reports the thesis after a purchase and whether a rule was violated.
    theseErlaubt: Boolean = false,
    regelWarnungen: (gegenwert: Double, obergrenze: Double) -> List<String> = { _, _ -> emptyList() },
    onGekauft: (these: Anlagethese.Eingabe?, regelbruch: Boolean) -> Unit = { _, _ -> },
    // Since 0.77: shares covering sold calls; they cannot be sold.
    gebunden: Double = 0.0,
    // [0.81] Balance that open buy orders reserve and sold options tie up: explains the gap between balance and Verfuegbar (available)
    reserviert: Double = 0.0,
    gebundenGeld: Double = 0.0,
    // Since 0.78: share count prefilled (also fractions) and stop price which, after a market purchase, is placed as a
    // stop sell over the same units (from the position size); ATR over 20 days in percent of the
    // price for the distance of a trailing stop (0 = unknown); stop sell with linked target (null = without).
    startStueck: Double = 0.0,
    stoppDanach: Double = 0.0,
    onStoppDanach: (qty: Double) -> Unit = {},
    atrPct: Double = 0.0,
    onStoppMitZiel: ((qty: Double, stopp: Double, ziel: Double, validity: Validity, note: String) -> Boolean)? = null,
    // Since 0.78: target for the stop after the purchase (0 = without) and warnings of one's own risk rules on price, share count,
    // stop and target of the purchase (0 = not set).
    zielDanach: Double = 0.0,
    risikoWarnungen: (kurs: Double, stueck: Double, stopp: Double, ziel: Double) -> List<String> = { _, _, _, _ -> emptyList() },
    // Before/after rows in the overview (share of portfolio, return, industry, country, on a sale gain and tax): state of the portfolio
    // and key and symbol of the position (for a leveraged product the product identifier and underlying); null = without these rows
    vorschauState: app.tryfolio.AppState? = null,
    vorschauKey: String = "",
    vorschauSymbol: String = "",
) {
    val verkaeuflich = (ownedQty - gebunden).coerceAtLeast(0.0)
    val tickJetzt by produceState(System.currentTimeMillis()) { while (true) { kotlinx.coroutines.delay(2_000L); value = System.currentTimeMillis() } }
    val kursOk = remember(tickJetzt, price) { kursDa() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = MaterialTheme.colorScheme.onSurface

    var step by rememberSaveable { mutableStateOf(TradeStep.INPUT) }
    // If the exchange is closed and orders are possible, limit is preselected (at market price nothing works then); the quantity comes first
    val limitStart = !marketOpen && allowOrders
    var byAmount by rememberSaveable { mutableStateOf(side == Side.BUY && allowFractional && startStueck <= 0 && !limitStart) }
    var input by rememberSaveable {
        mutableStateOf(
            if (startStueck > 0) Runde2Logik.amountText(startStueck)
            else if (startMenge > 0) startMenge.toString() else "",
        )
    }
    var zielInput by rememberSaveable { mutableStateOf("") }
    var orderType by rememberSaveable { mutableStateOf(if (limitStart) OrderType.LIMIT else OrderType.MARKET) }
    var validity by rememberSaveable { mutableStateOf(Validity.DAY) }
    var limitInput by rememberSaveable { mutableStateOf("") }
    var trailInput by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(Editing.AMOUNT) }
    // „Alles“ sells the exact holding; the field shows the rounded quantity
    var alles by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var submitError by remember { mutableStateOf<String?>(null) }
    // Investment thesis (since 5.91): reason to buy, exit, cap in percent, review date in months (0 = none)
    var theseOffen by rememberSaveable { mutableStateOf(false) }
    var grund by rememberSaveable { mutableStateOf("") }
    var ausstieg by rememberSaveable { mutableStateOf("") }
    var obergrenze by rememberSaveable { mutableStateOf(0.0) }
    var pruefMonate by rememberSaveable { mutableStateOf(3) }

    // Amounts are typed in the display currency; limit, stop, target and amount go into the calculation in euros
    val jeEuro = Fmt.anzeigeJeEuro
    val limitValue = Fmt.eurosFromInput(parseAmount(limitInput))
    val trailValue = parseAmount(trailInput)
    val zielValue = Fmt.eurosFromInput(parseAmount(zielInput))
    // [7b] Currency pair in the display currency of the foreign currency: the typed amount is exactly this quantity (1.000 $ = 1.000 USD);
    // the euro equivalent follows the pair's rate, not the display rate (otherwise the quantity deviates by the spread)
    val paarInEinheit = einheit != null && Fmt.anzeigeWaehrung == einheit
    val qty = remember(input, byAmount, price, allowFractional, jeEuro, alles, verkaeuflich, paarInEinheit) {
        val v = parseAmount(input)
        when {
            alles && !byAmount && side == Side.SELL -> verkaeuflich
            price <= 0 -> 0.0
            byAmount && paarInEinheit -> v
            byAmount -> Fmt.eurosFromInput(v).let { e -> if (allowFractional) e / price else floor(e / price) }
            else -> v
        }
    }
    // Quantity in units, for a currency pair as an amount of the foreign currency with two decimal places
    fun quantityText(q: Double): String = if (einheit != null) Fmt.num(q, 2) else Fmt.qty(q)
    val isTrailing = orderType == OrderType.TRAILING_STOP
    val initialStop = if (isTrailing && trailValue > 0) (if (side == Side.SELL) price * (1 - trailValue / 100) else price * (1 + trailValue / 100)) else 0.0
    val estimate = if ((orderType == OrderType.LIMIT || orderType == OrderType.STOP) && limitValue > 0) limitValue else if (isTrailing && initialStop > 0) initialStop else price
    val total = qty * estimate
    val enough = if (side == Side.BUY) total + 1.0 <= cash + 1e-9
        else qty <= verkaeuflich + 1e-9 && cash + total >= 1.0
    // A stop on the wrong side of the price would trigger immediately: sell only below, buy only above.
    val stopOk = orderType != OrderType.STOP || !(limitValue > 0) || (if (side == Side.SELL) limitValue < price else limitValue > price)
    val limitOk = when (orderType) {
        OrderType.MARKET -> true
        OrderType.TRAILING_STOP -> trailValue.isFinite() && trailValue > 0 && trailValue <= 50
        else -> limitValue.isFinite() && limitValue > 0 && stopOk
    }
    // Limit far on the unfavorable side: buy clearly above the ask price, sell clearly below the bid price
    val limitAbw = if (orderType == OrderType.LIMIT && kursOk) Runde2Logik.limitDeviation(side == Side.BUY, limitValue, price) else null
    val limitWartet = if (orderType == OrderType.LIMIT && kursOk) Runde2Logik.pendingLimitGap(side == Side.BUY, limitValue, price) else null
    val quantityOk = qty.isFinite() && qty > 0 && (allowFractional || qty == floor(qty))
    val hoursOk = marketOpen || orderType != OrderType.MARKET
    // Target: limit sell above the price, linked to the stop sell; empty = without target
    val zielMoeglich = side == Side.SELL && orderType == OrderType.STOP && onStoppMitZiel != null
    val mitZiel = zielMoeglich && zielValue.isFinite() && zielValue > 0
    val zielOk = !mitZiel || zielValue > price
    // A stop after the purchase exists only at market price: only then are the units in the portfolio
    val mitStoppDanach = side == Side.BUY && orderType == OrderType.MARKET && stoppDanach > 0 && stoppDanach < price
    val mitZielDanach = mitStoppDanach && zielDanach > price
    // Reward to risk: on a purchase with stop and target afterwards, on a stop sell with target against the current price
    val chanceRisiko = when {
        mitZielDanach -> Risikoregeln.rewardRiskRatio(price, stoppDanach, zielDanach)
        mitZiel && zielOk -> Risikoregeln.rewardRiskRatio(price, limitValue, zielValue)
        else -> null
    }
    fun allWarnings(): List<String> = if (side != Side.BUY) emptyList() else
        regelWarnungen(total, if (theseOffen) obergrenze else 0.0) +
            risikoWarnungen(estimate, qty, if (mitStoppDanach) stoppDanach else 0.0, if (mitZielDanach) zielDanach else 0.0)
    val canContinue = quantityOk && price.isFinite() && price > 0 && total.isFinite() && enough && limitOk && hoursOk && zielOk && (kursOk || orderType == OrderType.LIMIT)

    fun selectType(type: OrderType) {
        if (type != OrderType.MARKET && byAmount) { byAmount = false; input = "" }
        orderType = type
        // Without a quantity, type the quantity first: otherwise the large number is the price although the quantity is missing
        editing = when {
            type == OrderType.MARKET || !(qty > 0 && qty.isFinite()) -> Editing.AMOUNT
            type == OrderType.TRAILING_STOP -> Editing.TRAIL
            else -> Editing.LIMIT
        }
    }

    val sideLabel = if (side == Side.BUY) S.buy else S.sell

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        dragHandle = null,
    ) {
        // The button „Weiter“ with notes is fixed below the scrolling part: it stays in view, and the number pad does not
        // shift when a note on the limit appears (878)
        var fuss: (@Composable () -> Unit)? = null
        Column(Modifier.imePadding()) {
        Column(Modifier.weight(1f, fill = false).then(Modifier.grundScroll(rememberScrollState())).padding(horizontal = 20.dp).padding(top = 18.dp, bottom = if (step == TradeStep.INPUT) 8.dp else 24.dp)) {

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (step == TradeStep.REVIEW) S.overview else sideLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NameText(title, style = MaterialTheme.typography.titleMedium)
                    DotSeparatedText(subtitle)
                    if (price <= 0) Text(
                        app.tryfolio.i18n.Runde10cTexte.t(if (kursAlt.isNotBlank()) "tk.ohneKursStand" else "tk.ohneKurs", kursAlt),
                        style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn, modifier = Modifier.padding(top = 2.dp),
                    )
                    if (kursHinweis.isNotBlank()) Text(kursHinweis, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn, modifier = Modifier.padding(top = 2.dp))
                }
                Text(if (price > 0) kursText(price) else "–", style = MaterialTheme.typography.titleMedium)
            }

            Spacer(Modifier.height(20.dp))

            if (step == TradeStep.INPUT) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = when (editing) {
                            Editing.LIMIT -> Fmt.inputCurrencyText(displayAmount(limitInput))
                            Editing.TRAIL -> displayAmount(trailInput) + " %"
                            Editing.ZIEL -> Fmt.inputCurrencyText(displayAmount(zielInput))
                            Editing.AMOUNT -> if (byAmount) Fmt.inputCurrencyText(displayAmount(input)) else (input.ifEmpty { "0" }) + " " + (einheit ?: S.pieces)
                        },
                        style = MaterialTheme.typography.displayLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                // While entering limit, stop or distance the quantity stays visible; a tap switches back to it
                if (editing != Editing.AMOUNT) {
                    Text(
                        Verstaendnis081Texte.t("tk.menge", if (qty > 0 && qty.isFinite()) quantityText(qty) else "0"),
                        modifier = Modifier.fillMaxWidth().clickable { byAmount = false; editing = Editing.AMOUNT }.padding(top = 6.dp, bottom = 2.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (price <= 0 && editing == Editing.AMOUNT) "" else when (editing) {
                        Editing.LIMIT -> if (orderType == OrderType.STOP) S.enterStop else S.enterLimit
                        Editing.TRAIL -> S.enterTrail
                        Editing.ZIEL -> S.st("zl.eingeben")
                        Editing.AMOUNT -> if (byAmount) (if (einheit != null) (if (paarInEinheit) Runde7bTexte.t("d.fxKostet", Fmt.fixedEuro(total)) else Runde2Texte.t("fx.entspricht", quantityText(qty), einheit)) else S.corresponds(Fmt.qty(qty))) else S.correspondsAmount(Fmt.parseEuroAmount(total))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Currency pair: what is exchanged
                if (einheit != null) Text(
                    Runde2Texte.t(if (side == Side.BUY) "fx.tauschKauf" else "fx.tauschVerkauf", einheit),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Units for derivatives: what one unit refers to (not for factor products, whose ratio is read differently)
                if (derivative != null && !derivative.kind.isFactor && derivative.ratio > 0) {
                    Text(
                        ratioText(derivative.ratio).let { r -> if (r == "1") app.tryfolio.i18n.Runde9aTexte.t("dv.stueck1") else app.tryfolio.i18n.Runde9aTexte.t("dv.stueck", r) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (allowFractional && orderType == OrderType.MARKET) {
                        Chip(S.amount, byAmount && editing == Editing.AMOUNT, accent) { if (!byAmount) input = ""; alles = false; byAmount = true; editing = Editing.AMOUNT; submitError = null }
                    }
                    Chip(S.shares, !byAmount && editing == Editing.AMOUNT, accent) { if (byAmount) input = ""; alles = false; byAmount = false; editing = Editing.AMOUNT; submitError = null }
                    Spacer(Modifier.weight(1f))
                    if (side == Side.SELL && verkaeuflich > 0) {
                        Chip(S.everything, false, accent) {
                            byAmount = false; editing = Editing.AMOUNT
                            input = Runde2Logik.amountText(verkaeuflich); alles = true
                        }
                    }
                }

                if (allowOrders) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.horizontalMouseScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(S.market, orderType == OrderType.MARKET, accent) { selectType(OrderType.MARKET) }
                        Chip(S.limit, orderType == OrderType.LIMIT, accent) { selectType(OrderType.LIMIT) }
                        Chip(S.stop, orderType == OrderType.STOP, accent) { selectType(OrderType.STOP) }
                        Chip(S.trailingStop, isTrailing, accent) { selectType(OrderType.TRAILING_STOP) }
                    }
                }

                if (orderType != OrderType.MARKET) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.chip))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { editing = if (isTrailing) Editing.TRAIL else Editing.LIMIT }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when (orderType) { OrderType.LIMIT -> S.limitPrice; OrderType.STOP -> S.stopPrice; else -> S.trailDistance },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        DotSeparatedText(
                            if (isTrailing) (if (trailValue > 0) Fmt.pct(trailValue) else S.setValue)
                            else (if (limitValue > 0) Fmt.priceEuro(limitValue) else S.setValue),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (editing != Editing.AMOUNT) accent else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (isTrailing && trailValue > 0) KeyValueRow(S.initialStop, Fmt.priceEuro(initialStop))
                    if (isTrailing) {
                        // Prefill the distance from the ATR; the order stays in percent
                        val stufen = AtrAbstand.FAKTOREN.mapNotNull { f -> AtrAbstand.gapOf(atrPct, f, AtrAbstand.MAX_PROZENT)?.let { f to it } }
                        if (stufen.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                stufen.forEach { (f, abstand) ->
                                    Chip(S.st("atr.mal", listOf(f.toString())), kotlin.math.abs(trailValue - abstand) < 0.005, accent) {
                                        trailInput = AtrAbstand.inputFor(abstand); editing = Editing.TRAIL; submitError = null
                                    }
                                }
                            }
                        }
                    }
                    if (zielMoeglich) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.chip))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { editing = Editing.ZIEL }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(S.st("zl.ziel"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            DotSeparatedText(if (mitZiel) Fmt.priceEuro(zielValue) else S.setValue, style = MaterialTheme.typography.bodyMedium, color = accent)
                        }
                        if (!zielOk) Text(
                            S.st("zl.falsch"),
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        chanceRisiko?.let { v -> RewardRiskRow(v, Modifier.padding(top = 6.dp)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(S.validity, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Validity.entries.forEach { v -> Chip(S.validityLabel(v), validity == v, accent) { validity = v } }
                    }
                    if (!stopOk) Text(
                        S.error("INVALID_STOP", ""),
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (!marketOpen) {
                    Text(
                        hoursHint.ifBlank { S.closed },
                        modifier = Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (orderType == OrderType.MARKET) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Why only limit works and when the order runs
                    if (allowOrders) Text(
                        if (oeffnetUm.isBlank()) Runde2Texte.t("tk.zuOhne") else Runde2Texte.t("tk.zu", oeffnetUm),
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (allowOrders && derivative != null) Text(
                        Runde2Texte.t("tk.zuDerivat"),
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(14.dp))
                KeyValueRow(if (side == Side.BUY) S.askPrice else S.bidPrice, if (price > 0) kursText(price) else "–")
                if (side == Side.BUY) KeyValueRow(
                    S.available, Fmt.parseEuroAmount(cash),
                    hint = listOfNotNull(
                        if (reserviert > 0.005) app.tryfolio.i18n.Runde4Texte.t("tr.reserviert", Fmt.parseEuroAmount(reserviert)) else null,
                        if (gebundenGeld > 0.005) S.shTiedUpLine(Fmt.parseEuroAmount(gebundenGeld)) else null,
                    ).joinToString(PUNKT).ifEmpty { null },
                )
                else KeyValueRow(S.inDepot, "${quantityText(ownedQty)} ${einheit ?: S.pieces}")

                if (!enough && qty > 0) {
                    Text(
                        if (side == Side.BUY) S.notEnoughCash
                        else if (qty > ownedQty + 1e-9) S.notEnoughShares
                        else if (qty > verkaeuflich + 1e-9) S.shSharesTiedUp(Fmt.qty(gebunden))
                        else S.notEnoughForFee,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // If the button is gray because something is missing, it says here what (balance, holdings, times and stops report themselves)
                val fehlt: String? = when {
                    canContinue -> null
                    price <= 0 || (!kursOk && orderType != OrderType.LIMIT) -> app.tryfolio.i18n.Runde10cTexte.t("tk.ohneKurs")
                    !quantityOk -> Verstaendnis081Texte.t(if (qty > 0 && qty.isFinite() && !allowFractional) "tk.ganze" else "tk.mengeFehlt")
                    !hoursOk && allowOrders -> Verstaendnis081Texte.t("tk.nurLimit")
                    !limitOk && orderType == OrderType.TRAILING_STOP -> Verstaendnis081Texte.t("tk.trailFehlt")
                    !limitOk && stopOk -> Verstaendnis081Texte.t(if (orderType == OrderType.STOP) "tk.stoppFehlt" else "tk.limitFehlt")
                    else -> null
                }
                fuss = {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 24.dp)) {
                        // Number pad in the fixed footer: always stays fully visible with note lines below
                        Column(Modifier.padding(bottom = 10.dp)) {
                            Keypad(
                                allowDecimal = editing != Editing.AMOUNT || allowFractional,
                                onDigit = { d ->
                                    submitError = null
                                    if (editing == Editing.AMOUNT) alles = false
                                    when (editing) {
                                        Editing.LIMIT -> limitInput = appendDigit(limitInput, d, 4)
                                        Editing.TRAIL -> trailInput = appendDigit(trailInput, d, 2)
                                        Editing.ZIEL -> zielInput = appendDigit(zielInput, d, 4)
                                        Editing.AMOUNT -> input = appendDigit(input, d, 4)
                                    }
                                },
                                onBackspace = {
                                    if (editing == Editing.AMOUNT) alles = false
                                    when (editing) {
                                        Editing.LIMIT -> limitInput = limitInput.dropLast(1)
                                        Editing.TRAIL -> trailInput = trailInput.dropLast(1)
                                        Editing.ZIEL -> zielInput = zielInput.dropLast(1)
                                        Editing.AMOUNT -> input = input.dropLast(1)
                                    }
                                },
                            )
                        }
                        // Limit without a current price: allowed, but without a warning about the price and with the note on when it will be checked
                        if (!kursOk && orderType == OrderType.LIMIT) Text(
                            Runde15Texte.t("lim.ohneKurs"), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (orderType != OrderType.MARKET) {
                            limitAbw?.let { LimitWarningRow(side == Side.BUY, it, Modifier.padding(bottom = 6.dp)) }
                            limitWartet?.let { LimitPendingRow(side == Side.BUY, it, Fmt.priceEuro(limitValue), Modifier.padding(bottom = 6.dp)) }
                        }
                        if (fehlt != null) Text(
                            fehlt, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FloatingPill(label = S.next, enabled = canContinue, modifier = Modifier.fillMaxWidth()) { step = TradeStep.REVIEW }
                    }
                }
            } else {
                // Overview
                Text(
                    if (einheit != null) "${quantityText(qty)} $einheit" else if (orderType == OrderType.MARKET) Fmt.parseEuroAmount(total) else "${Fmt.qty(qty)} ${S.pieces}",
                    style = MaterialTheme.typography.displayMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                KeyValueRow(S.tradeType, if (einheit != null) sideLabel else S.tradeTypeValue(sideLabel, orderType))
                // [0.81] Currency pair: say what is exchanged (what you get, what you give for it, at what rate) instead of "Anzahl 999,85 USD"
                KeyValueRow(
                    when {
                        einheit == null -> S.piecesLabel
                        side == Side.BUY -> Runde4Texte.t("fx.erhaeltst")
                        else -> Runde4Texte.t("fx.gibstAb")
                    },
                    quantityText(qty) + (einheit?.let { " $it" } ?: ""),
                )
                when (orderType) {
                    OrderType.MARKET -> KeyValueRow(if (side == Side.BUY) S.askPrice else S.bidPrice, kursText(price))
                    OrderType.LIMIT -> KeyValueRow(S.limitPrice, Fmt.priceEuro(limitValue))
                    OrderType.STOP -> { KeyValueRow(S.stopPrice, Fmt.priceEuro(limitValue)); if (mitZiel) KeyValueRow(S.st("zl.ziel"), Fmt.priceEuro(zielValue)) }
                    OrderType.TRAILING_STOP -> { KeyValueRow(S.trailDistance, Fmt.pct(trailValue)); KeyValueRow(S.initialStop, Fmt.priceEuro(initialStop)) }
                }
                if (mitStoppDanach) KeyValueRow(S.st("op.stoppDanach"), Fmt.priceEuro(stoppDanach))
                if (mitZielDanach) KeyValueRow(S.ri("zielDanach"), Fmt.priceEuro(zielDanach))
                chanceRisiko?.let { v ->
                    KeyValueRow(S.ri("crv"), Fmt.num(v, 1), hint = Risikoregeln.breakEvenHitRate(v)?.let { S.ri("quote", listOf(Fmt.pct(it * 100.0, 0))) })
                }
                if (einheit != null) KeyValueRow(
                    Runde4Texte.t(if (side == Side.BUY) "fx.zahlst" else "fx.bekommst"), Fmt.fixedEuro(total),
                    // In a different display currency, what the amount is there is shown next to it
                    // (not in the pair's foreign currency: a second amount deviating by the spread would be shown there)
                    hint = if (Fmt.anzeigeWaehrung != "EUR" && !paarInEinheit) Fmt.parseEuroAmount(total) else null,
                )
                else KeyValueRow(
                    if (orderType == OrderType.MARKET) S.counterValue else S.estCounterValue, Fmt.parseEuroAmount(total),
                    // At best price executes at the price at the moment of execution, which can differ from the preview price
                    hint = if (orderType == OrderType.MARKET) (if (derivative != null && (derivative.kind.isKnockout || derivative.kind.isFactor)) app.tryfolio.i18n.Runde9aTexte.t("bestens.hebel") else app.tryfolio.i18n.Runde6Texte.t("bestens.abw")) else null,
                )
                // [0.81] The fixed flat fee as a share of the equivalent value; the trading venue says what best price means
                KeyValueRow(S.fee, Fmt.parseEuroAmount(1.0), hint = app.tryfolio.engine.Rest081Logik.feeShare(1.0, total)?.let {
                    // Under 0.01 % it would otherwise show "0,00 %": then "unter 0,01 %"
                    if (app.tryfolio.engine.Rest081Logik.isShareSmall(it)) app.tryfolio.i18n.Leistung0912Texte.t("fee.klein", Fmt.pct(app.tryfolio.engine.Rest081Logik.ANTEIL_KLEIN, 2))
                    else app.tryfolio.i18n.Rest081Texte.t("fee.hint", Fmt.pct(it, if (it < 1.0) 2 else 1))
                })
                KeyValueRow(S.venue, S.bestPrice, hint = app.tryfolio.i18n.Rest081Texte.t("venue.hint"))
                if (side == Side.SELL && einheit == null) KeyValueRow(app.tryfolio.i18n.Runde6Texte.t("fifo.zeile"), app.tryfolio.i18n.Runde6Texte.t("fifo.wert"), hint = app.tryfolio.i18n.Runde6Texte.t("fifo.hint"))
                if (orderType != OrderType.MARKET) KeyValueRow(S.validity, S.validityLabel(validity))
                if (derivative != null) {
                    val productCost = when {
                        derivative.kind.isKnockout -> 2.5
                        derivative.kind.isFactor -> 1.5 + kotlin.math.abs(derivative.factor) * 0.1
                        else -> 1.0
                    }
                    KeyValueRow(S.productCosts, Fmt.pct(productCost))
                    Text(
                        if (side == Side.BUY) S.derivativeRisk else app.tryfolio.i18n.Runde6Texte.t("risiko.verkauf"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
                // On a sale no balance afterwards is shown: the tax on the gain is only incurred at execution
                if (side == Side.BUY) KeyValueRow(S.cashAfter, Fmt.parseEuroAmount(cash - total - 1.0))
                // Before/after: share of portfolio, return, industry and country, on a sale gain and tax (without a step, just rows)
                if (vorschauState != null && vorschauKey.isNotBlank()) OrderPreviewRows(
                    vorschauState, vorschauKey, title, vorschauSymbol.ifBlank { vorschauKey }, derivative != null, side == Side.BUY,
                    qty, estimate, total, orderType == OrderType.MARKET, price,
                )
                if (!kursOk && orderType == OrderType.LIMIT) Text(
                    Runde15Texte.t("lim.ohneKurs"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                limitAbw?.let { LimitWarningRow(side == Side.BUY, it, Modifier.padding(top = 8.dp)) }
                limitWartet?.let { LimitPendingRow(side == Side.BUY, it, Fmt.priceEuro(limitValue), Modifier.padding(top = 8.dp)) }
                // Own rules: only a warning, the order stays possible
                val warnungen = allWarnings()
                if (warnungen.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(Radius.chip))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f)).padding(12.dp),
                    ) {
                        Text(S.thRegelWarnung, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        warnungen.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
                if (side == Side.BUY && theseErlaubt) {
                    Text(
                        if (theseOffen) S.thTitel else S.thHinzufuegen,
                        style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.link,
                        modifier = Modifier.padding(top = 12.dp).textButton { theseOffen = !theseOffen },
                    )
                    if (theseOffen) {
                        val feld = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedBorderColor = LocalSignal.current.rand,
                        )
                        OutlinedTextField(
                            value = grund, onValueChange = { grund = it.take(500) }, placeholder = { Text(S.thGrund) },
                            maxLines = 4, shape = RoundedCornerShape(Radius.field), colors = feld, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                        OutlinedTextField(
                            value = ausstieg, onValueChange = { ausstieg = it.take(300) }, placeholder = { Text(S.thAusstieg) },
                            maxLines = 3, shape = RoundedCornerShape(Radius.field), colors = feld, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                        Text(S.thObergrenze, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0.0, 5.0, 10.0, 20.0, 30.0).forEach { g ->
                                Chip(if (g == 0.0) S.none else Fmt.pct(g, 0), obergrenze == g, accent) { obergrenze = g }
                            }
                        }
                        Text(S.thPruefen, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 3, 6, 12, 0).forEach { m ->
                                Chip(if (m == 0) S.thKeinTermin else S.thMonths(m), pruefMonate == m, accent) { pruefMonate = m }
                            }
                        }
                        if (pruefMonate > 0) {
                            Text(S.thCheckOn(Fmt.date(Anlagethese.suggestionFor(System.currentTimeMillis(), pruefMonate))), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    placeholder = { Text(S.notePlaceholder) },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.field),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedBorderColor = LocalSignal.current.rand,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                // The buttons are fixed below the scrolling part: with an open investment thesis they would otherwise stay cut off at the bottom (round 8b, 964)
                fuss = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp)) {
                submitError?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FloatingPill(label = S.back, filled = false, modifier = Modifier.weight(1f)) { step = TradeStep.INPUT }
                    FloatingPill(
                        label = if (orderType != OrderType.MARKET) S.placeOrder else sideLabel,
                        enabled = canContinue,
                        modifier = Modifier.weight(1f),
                    ) {
                        val these = if (side == Side.BUY && theseErlaubt && theseOffen && (grund.isNotBlank() || ausstieg.isNotBlank() || obergrenze > 0)) {
                            Anlagethese.Eingabe(grund, ausstieg, obergrenze, if (pruefMonate > 0) Anlagethese.suggestionFor(System.currentTimeMillis(), pruefMonate) else 0L)
                        } else null
                        // Without an own note the reason to buy is in the trading journal
                        val notiz = note.trim().ifEmpty { these?.grund?.trim()?.take(120).orEmpty() }
                        val bruch = allWarnings().isNotEmpty()
                        // On submit the clock of now applies: a price that has aged since opening carries no order except a limit
                        if (orderType != OrderType.LIMIT && !kursDa()) { submitError = Runde15Texte.t("ticket.keinKurs"); return@FloatingPill }
                        val success = if (orderType == OrderType.MARKET) onMarket(qty, notiz)
                        else if (mitZiel && onStoppMitZiel != null) onStoppMitZiel(qty, limitValue, zielValue, validity, notiz)
                        else onLimit(qty, limitValue, orderType, validity, notiz, trailValue)
                        if (success && side == Side.BUY) onGekauft(these, bruch)
                        if (success && mitStoppDanach) onStoppDanach(qty)
                        if (success) onDismiss()
                        else submitError = S.orderNotExecuted
                    }
                }
                }
                }
            }
        }
        fuss?.invoke()
        }
    }
}

// Reward to risk with the hit rate from which gains and losses break even (0.78).
@Composable
internal fun RewardRiskRow(verhaeltnis: Double, modifier: Modifier = Modifier) {
    val quote = Risikoregeln.breakEvenHitRate(verhaeltnis) ?: return
    DotSeparatedText(S.ri("crvZeile", listOf(Fmt.num(verhaeltnis, 1), Fmt.pct(quote * 100.0, 0))), modifier = modifier)
}

// Warning line for a limit far from the price (0.81): buy above the ask price, sell below the bid price.
@Composable
internal fun LimitWarningRow(kauf: Boolean, prozent: Double, modifier: Modifier = Modifier) {
    Text(
        Runde2Texte.t(if (kauf) "tk.limitHoch" else "tk.limitTief", Fmt.pct(prozent, 1)),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f)).padding(12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

// Limit far on the passive side: not an error, but the order only runs once the price reaches the limit
@Composable
internal fun LimitPendingRow(kauf: Boolean, prozent: Double, limit: String, modifier: Modifier = Modifier) {
    Text(
        Runde2Texte.t(if (kauf) "tk.limitWartetKauf" else "tk.limitWartetVerkauf", Fmt.pct(prozent, 1), limit),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
