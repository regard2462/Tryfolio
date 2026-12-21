package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.SavingsPlan
import app.tryfolio.engine.SparplanVorgabe
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private enum class PlanStep { AMOUNT, REVIEW }

// What is currently expanded in the overview for editing.
private enum class PlanWahl { TAG, UHRZEIT }

// Create a savings plan in two steps: amount and interval, then the overview with a prefilled day (2.)
// and automatic time; both can be changed there, then Create.
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlanSheet(state: AppState, symbol: String, name: String, onDismiss: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(PlanStep.AMOUNT) }
    var input by rememberSaveable { mutableStateOf("") }
    var interval by rememberSaveable { mutableStateOf(PlanInterval.MONTHLY) }
    var day by rememberSaveable { mutableStateOf(SparplanVorgabe.TAG) }
    var uhrzeit by rememberSaveable { mutableStateOf(SparplanVorgabe.UHRZEIT) }
    var wahl by rememberSaveable { mutableStateOf<PlanWahl?>(null) }
    // Reinvest dividends: save only on creation, null means still untouched
    var wiederanlage by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // The savings rate is typed in the display currency; amount is the euro amount of the plan
    val amount = Fmt.eurosFromInput(parseAmount(input))
    val valid = amount >= 1.0 && amount <= 10_000.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InstrumentLogo(state, symbol, name, size = 36)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(S.savingsPlan, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NameText(name, style = MaterialTheme.typography.titleMedium)
                }
            }
            Spacer(Modifier.height(22.dp))

            when (step) {
                PlanStep.AMOUNT -> {
                    AmountText(Fmt.inputCurrencyText(displayAmount(input)), style = MaterialTheme.typography.displayLarge, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(25.0, 50.0, 100.0, 250.0).forEach { v ->
                            val aktiv = parseAmount(input) == v
                            Box(
                                Modifier.weight(1f).selectionChip(aktiv, horizontal = 4.dp) { input = v.toInt().toString() },
                                contentAlignment = Alignment.Center,
                            ) { Text(Fmt.rounded(v, 0), style = MaterialTheme.typography.labelLarge, color = selectionChipTextColor(aktiv)) }
                        }
                    }
                    // Interval right here, as a swipeable row
                    Text(S.interval, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                    // Wrap instead of cutting off at the edge (882)
                    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlanInterval.entries.forEach { i -> Chip(S.intervalLabel(i), interval == i) { interval = i } }
                    }
                    Spacer(Modifier.height(12.dp))
                    Keypad(allowDecimal = true, onDigit = { input = appendDigit(input, it) }, onBackspace = { input = input.dropLast(1) })
                    Spacer(Modifier.height(18.dp))
                    FloatingPill(label = S.next, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                        // A day that does not exist for the new interval falls back to the default
                        day = SparplanVorgabe.validDayFor(interval, day)
                        wahl = null
                        step = PlanStep.REVIEW
                    }
                }
                PlanStep.REVIEW -> {
                    val preview = SavingsPlan("preview", symbol, name, amount, day, createdAt = System.currentTimeMillis(), interval = interval, uhrzeit = uhrzeit)
                    val next = Trading.nextExecution(preview, System.currentTimeMillis())
                    val tage = SparplanVorgabe.daysOf(interval)
                    Text(S.overview, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow(S.savingsRate, Fmt.parseEuroAmount(amount), onClick = { step = PlanStep.AMOUNT })
                    KeyValueRow(S.interval, S.intervalLabel(interval), onClick = { step = PlanStep.AMOUNT })
                    if (tage.isNotEmpty()) {
                        KeyValueRow(S.executionDay, S.onDay(day), onClick = { wahl = if (wahl == PlanWahl.TAG) null else PlanWahl.TAG })
                        if (wahl == PlanWahl.TAG) tage.forEach { t ->
                            val titel = when (t) {
                                2 -> S.startOfMonth
                                16 -> S.midOfMonth
                                else -> S.onDay(t).replaceFirstChar { it.uppercase() }
                            }
                            OptionRow(titel, if (t == 2 || t == 16) S.onDay(t) else "", selected = day == t) { day = t; wahl = null }
                        }
                    }
                    if (interval == PlanInterval.BIWEEKLY) KeyValueRow(S.executionDays, S.intervalBiweeklyDays)
                    KeyValueRow(S.planUhrzeit, planTimeText(uhrzeit), onClick = { wahl = if (wahl == PlanWahl.UHRZEIT) null else PlanWahl.UHRZEIT })
                    if (wahl == PlanWahl.UHRZEIT) {
                        TimeOfDayChoice(uhrzeit) { uhrzeit = it; wahl = null }
                        Spacer(Modifier.height(8.dp))
                    }
                    KeyValueRow(S.firstExecution, if (next <= 0) "–" else if (uhrzeit >= 0) Fmt.dateTime(next) else Fmt.date(next))
                    KeyValueRow(S.fee, Fmt.parseEuroAmount(0.0))
                    KeyValueRow(S.paymentMethod, S.cashAccount)
                    // Deposits extrapolated, without a price assumption (882)
                    val jeJahr = amount * app.tryfolio.engine.Runde8aLogik.depositsPerYear(interval)
                    KeyValueRow(app.tryfolio.i18n.Runde8aTexte.t("pl.proJahr"), Fmt.parseEuroAmount(jeJahr))
                    KeyValueRow(app.tryfolio.i18n.Runde8aTexte.t("pl.zehn"), Fmt.parseEuroAmount(jeJahr * 10))
                    ReinvestmentRow(state, symbol, wiederanlage) { wiederanlage = it }
                    // Explanation behind the info icon; the sheet already has a 20 dp margin
                    NoteInfo(S.planNote, modifier = Modifier.offset(x = (-20).dp))
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloatingPill(label = S.back, filled = false, modifier = Modifier.weight(1f)) { step = PlanStep.AMOUNT }
                        FloatingPill(label = S.create, modifier = Modifier.weight(1f)) {
                            if (state.addPlan(symbol, name, amount, day, interval, uhrzeit)) {
                                wiederanlage?.let { state.setReinvest(symbol, it) }
                                onDismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

// Manage a savings plan: savings rate, interval, pause, delete.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagePlanSheet(state: AppState, plan: SavingsPlan, onDismiss: () -> Unit) {
    var editAmount by remember { mutableStateOf(false) }
    var editInterval by remember { mutableStateOf(false) }
    var editUhrzeit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    val next = Trading.nextExecution(plan, System.currentTimeMillis())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InstrumentLogo(state, plan.symbol, plan.name, size = 36)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(S.managePlan, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NameText(plan.name, style = MaterialTheme.typography.titleMedium)
                }
            }
            Spacer(Modifier.height(14.dp))
            when {
                editAmount -> {
                    AmountText(Fmt.inputCurrencyText(displayAmount(input)), style = MaterialTheme.typography.displayLarge, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    Keypad(allowDecimal = true, onDigit = { input = appendDigit(input, it) }, onBackspace = { input = input.dropLast(1) })
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloatingPill(label = S.cancel, filled = false, modifier = Modifier.weight(1f)) { editAmount = false }
                        FloatingPill(label = S.save, enabled = Fmt.eurosFromInput(parseAmount(input)) in 1.0..10_000.0, modifier = Modifier.weight(1f)) {
                            state.updatePlan(plan.id, amount = Fmt.eurosFromInput(parseAmount(input))); editAmount = false
                        }
                    }
                }
                editUhrzeit -> {
                    TimeOfDayChoice(plan.uhrzeit) { state.updatePlan(plan.id, uhrzeit = it); editUhrzeit = false }
                    Spacer(Modifier.height(12.dp))
                    FloatingPill(label = S.cancel, filled = false, modifier = Modifier.fillMaxWidth()) { editUhrzeit = false }
                }
                editInterval -> {
                    PlanInterval.entries.forEach { i ->
                        OptionRow(S.intervalLabel(i), "", selected = plan.interval == i) { state.updatePlan(plan.id, interval = i); editInterval = false }
                    }
                    Spacer(Modifier.height(12.dp))
                    FloatingPill(label = S.cancel, filled = false, modifier = Modifier.fillMaxWidth()) { editInterval = false }
                }
                else -> {
                    KeyValueRow(S.savingsRate, Fmt.parseEuroAmount(plan.amount))
                    KeyValueRow(S.interval, S.intervalLabel(plan.interval))
                    if (plan.interval == PlanInterval.MONTHLY || plan.interval == PlanInterval.QUARTERLY) KeyValueRow(S.executionDay, S.onDay(plan.dayOfMonth))
                    KeyValueRow(S.status, if (plan.paused) S.paused else S.active)
                    KeyValueRow(S.planUhrzeit, planTimeText(plan.uhrzeit))
                    KeyValueRow(S.nextExecution, if (next <= 0) "–" else if (plan.uhrzeit >= 0) Fmt.dateTime(next) else Fmt.date(next))
                    KeyValueRow(S.executions, plan.executions.toString())
                    KeyValueRow(S.investedSoFar, Fmt.parseEuroAmount(plan.invested))
                    if (plan.lastFailed > 0) KeyValueRow(S.lastFailure, Fmt.date(plan.lastFailed), valueColor = MaterialTheme.colorScheme.error)
                    ReinvestmentRow(state, plan.symbol)
                    Spacer(Modifier.height(10.dp))
                    ActionLine(S.changeRate) { input = app.tryfolio.engine.Runde8aLogik.inputDefault(Fmt.eurosToInput(plan.amount)); editAmount = true }
                    ActionLine(S.changeInterval) { editInterval = true }
                    ActionLine(S.planUhrzeitAendern) { editUhrzeit = true }
                    ActionLine(if (plan.paused) S.resume else S.pause) { state.updatePlan(plan.id, paused = !plan.paused) }
                    ActionLine(S.delete, danger = true) { confirmDelete = true }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.deletePlanTitle) },
            text = { Text(app.tryfolio.i18n.Runde8aTexte.t("pl.loeschen", plan.name, Fmt.parseEuroAmount(plan.amount), S.intervalLabel(plan.interval).lowercase())) },
            confirmButton = { TextButton(onClick = { state.removePlan(plan.id); confirmDelete = false; onDismiss() }) { Text(S.delete) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(S.cancel) } },
        )
    }
}

// Monthly total of the running savings plans.
internal fun monthlyPlanTotal(plans: List<SavingsPlan>): Double = plans.filter { !it.paused }.sumOf { p ->
    when (p.interval) {
        PlanInterval.WEEKLY -> p.amount * 52 / 12
        PlanInterval.BIWEEKLY -> p.amount * 2
        PlanInterval.MONTHLY -> p.amount
        PlanInterval.QUARTERLY -> p.amount / 3
    }
}

// „Sparplaene“ (savings plans) tab of the Orders page: list of all savings plans, the button leads to choosing a security.
@Composable
internal fun PlansPage(state: AppState, liste: LazyListState, onSearch: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    var manage by remember { mutableStateOf<SavingsPlan?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxWidth(), state = liste) {
            item {
                TabNote(if (account.plans.isEmpty()) S.noPlans else S.perMonthPlans(Fmt.parseEuroAmount(monthlyPlanTotal(account.plans), 0), account.plans.size))
                Spacer(Modifier.height(8.dp))
            }
            itemsIndexed(account.plans, key = { _, p -> p.id }) { zeile, plan ->
                val next = Trading.nextExecution(plan, System.currentTimeMillis())
                Column {
                if (zeile > 0) SeparatorLine()
                Row(
                    Modifier.fillMaxWidth().clickable { manage = plan }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InstrumentLogo(state, plan.symbol, plan.name, size = 40)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        NameText(plan.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (plan.paused) "${S.paused}  ${S.intervalLabel(plan.interval)}" else "${S.intervalLabel(plan.interval)}  ${S.nextOn(if (next <= 0) "–" else Fmt.dayMonth(next) + if (plan.uhrzeit >= 0) ", " + planTimeText(plan.uhrzeit) else "")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.parseEuroAmount(plan.amount, 0), style = MaterialTheme.typography.titleSmall)
                        Text(S.investedAmount(Fmt.parseEuroAmount(plan.invested, 0)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
        FloatingPill(
            label = S.createPlan,
            plus = true,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            onClick = onSearch,
        )
    }
    manage?.let { ManagePlanSheet(state, account.plans.firstOrNull { p -> p.id == it.id } ?: it, onDismiss = { manage = null }) }
}

// Selectable times for savings plans, in minutes after midnight.
private val PLAN_UHRZEITEN = listOf(8, 9, 10, 12, 14, 16, 18, 20).map { it * 60 }

// Time of a savings plan, e.g. „10:00 Uhr“; without a time „Automatisch“ (automatic).
fun planTimeText(minuten: Int): String =
    if (minuten !in 0 until 24 * 60) S.planUhrzeitAuto
    else S.planTimeValue((minuten / 60).toString().padStart(2, '0') + ":" + (minuten % 60).toString().padStart(2, '0'))

// Automatic or a fixed time, plus the note on when it is executed.
@Composable
private fun TimeOfDayChoice(gewaehlt: Int, onWahl: (Int) -> Unit) {
    OptionRow(S.planUhrzeitAuto, S.planUhrzeitAutoText, selected = gewaehlt !in 0 until 24 * 60) { onWahl(-1) }
    Spacer(Modifier.height(8.dp))
    PLAN_UHRZEITEN.chunked(4).forEach { reihe ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            reihe.forEach { m ->
                val aktiv = m == gewaehlt
                Box(Modifier.weight(1f).selectionChip(aktiv, horizontal = 4.dp) { onWahl(m) }, contentAlignment = Alignment.Center) {
                    Text((m / 60).toString().padStart(2, '0') + ":00", style = MaterialTheme.typography.labelMedium, color = selectionChipTextColor(aktiv))
                }
            }
        }
    }
    NoteInfo(S.planUhrzeitHinweis, modifier = Modifier.padding(top = 6.dp).offset(x = (-20).dp))
}
