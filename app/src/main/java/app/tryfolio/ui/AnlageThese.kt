package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import app.tryfolio.i18n.I18n
import app.tryfolio.data.Lang
import app.tryfolio.i18n.RisikoTexte
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.These
import app.tryfolio.engine.Anlagethese
import app.tryfolio.engine.Risikoregeln
import app.tryfolio.i18n.S

// Investment thesis and own portfolio rules (since 5.91): card on the security page, rules and evaluation in the portfolio check.

// Text on a rule violation, for the order ticket and the portfolio check.
fun thesisViolationText(b: Anlagethese.Befund): String =
    S.thViolation(b.verstoss.name, Fmt.pct(b.ist, 1), Fmt.pct(b.grenze, 0), b.name)

// Sentence on a violated risk rule (0.78), values in the unit of the rule.
fun riskViolationText(b: Risikoregeln.Befund): String = when (b.regel) {
    Risikoregeln.Regel.VERLUST_GESCHAEFT, Risikoregeln.Regel.VERLUST_TAG ->
        S.ri("verstoss." + b.regel.name, listOf(Fmt.pct(b.ist, 1), Fmt.pct(b.grenze, if (b.grenze % 1.0 == 0.0) 0 else 1)))
    Risikoregeln.Regel.GESCHAEFTE_TAG -> S.ri("verstoss." + b.regel.name, listOf(Fmt.num(b.ist, 0), Fmt.num(b.grenze, 0)))
    Risikoregeln.Regel.CHANCE_RISIKO -> S.ri("verstoss." + b.regel.name, listOf(Fmt.num(b.ist, 1), Fmt.num(b.grenze, 1)))
}

// Thesis of a security with exit, cap and review date. If the date is reached and the security is still in the portfolio,
// the question „Grund noch gueltig?“ appears there with yes (new date in three months) and „Verkaufen erwaegen“.
@Composable
fun ThesisCard(state: AppState, symbol: String, t: These, gehalten: Boolean, onVerkaufen: () -> Unit) {
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val jetzt = System.currentTimeMillis()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.thTitel, style = MaterialTheme.typography.titleSmall)
        Text(S.thSince(Fmt.date(t.seit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // The reason for buying is already in the Notiz line above, not here again (round 8b, 965)
        if (t.ausstieg.isNotBlank()) {
            Text(S.thAusstiegLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Text(t.ausstieg, style = MaterialTheme.typography.bodyMedium)
        }
        if (t.obergrenze > 0) {
            val depot = valuation.securities + valuation.cash
            val anteil = if (depot > 0) valuation.positions.filter { it.key == symbol }.sumOf { it.value } / depot * 100 else 0.0
            Text(
                S.thCeilingValue(Fmt.pct(t.obergrenze, 0), Fmt.pct(anteil, 1)), style = MaterialTheme.typography.bodyMedium,
                color = if (anteil > t.obergrenze) signal.warn else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 10.dp),
            )
        }
        if (t.pruefAm > 0) {
            Text(S.thCheckOn(Fmt.date(t.pruefAm)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        }
        if (gehalten && Anlagethese.openOnes(t, jetzt)) {
            Text(S.thFrage, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FloatingPill(label = S.pmYes, modifier = Modifier.weight(1f)) { state.confirmThesis(symbol) }
                FloatingPill(label = S.thVerkaufenErwaegen, filled = false, modifier = Modifier.weight(1f)) {
                    state.markThesisConsidered(symbol)
                    onVerkaufen()
                }
            }
        }
        Text(
            S.thEntfernen, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 10.dp).textButton(4.dp) { state.removeThesis(symbol) },
        )
    }
}

// Set own rules, state of the portfolio on them and evaluation of the theses. Only for the own portfolio.
@Composable
internal fun OwnRules(state: AppState) {
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val r = account.depotRegeln
    // Key statement as header, the rules themselves collapsed, per rule one row with value on the right and selection in the menu
    var regelnOffen by rememberSaveable { mutableStateOf(false) }
    SectionHeader(S.thRegelnTitel)
    CollapsibleHeader(
        RisikoTexte.rulesActive(I18n.lang == Lang.DE, r.anzahlAktiv), "", regelnOffen,
    ) { regelnOffen = !regelnOffen }
    if (regelnOffen) {
        ToolNote(S.thRegelnText)
        fun percentOf(v: Double) = if (v == 0.0) S.thAus else Fmt.pct(v, if (v % 1.0 == 0.0) 0 else 1)
        RuleChoiceRow(S.thRegelPosition, listOf(0.0, 10.0, 20.0, 30.0, 50.0).map { percentOf(it) to it }, r.maxPosition, 0.0) {
            state.setPortfolioRules(r.copy(maxPosition = it))
        }
        SeparatorLine()
        LabeledSwitchRow(S.thRegelHebel, r.keineHebel) { state.setPortfolioRules(r.copy(keineHebel = it)) }
        SeparatorLine()
        RuleChoiceRow(S.thRegelBargeld, listOf(0.0, 5.0, 10.0, 20.0).map { percentOf(it) to it }, r.minBargeld, 0.0) {
            state.setPortfolioRules(r.copy(minBargeld = it))
        }
        // [0.78] Risk rules: loss per trade and per day, new trades per day, reward to risk
        SeparatorLine()
        RuleChoiceRow(S.ri("regel.VERLUST_GESCHAEFT"), listOf(0.0, 0.5, 1.0, 2.0, 3.0).map { percentOf(it) to it }, r.maxVerlustGeschaeft, 0.0) {
            state.setPortfolioRules(r.copy(maxVerlustGeschaeft = it))
        }
        SeparatorLine()
        RuleChoiceRow(S.ri("regel.VERLUST_TAG"), listOf(0.0, 1.0, 2.0, 3.0, 5.0).map { percentOf(it) to it }, r.maxVerlustTag, 0.0) {
            state.setPortfolioRules(r.copy(maxVerlustTag = it))
        }
        SeparatorLine()
        RuleChoiceRow(S.ri("regel.GESCHAEFTE_TAG"), listOf(0, 1, 2, 3, 5, 10).map { (if (it == 0) S.thAus else it.toString()) to it }, r.maxGeschaefteTag, 0) {
            state.setPortfolioRules(r.copy(maxGeschaefteTag = it))
        }
        SeparatorLine()
        RuleChoiceRow(S.ri("regel.CHANCE_RISIKO"), listOf(0.0, 1.0, 1.5, 2.0, 3.0).map { (if (it == 0.0) S.thAus else Fmt.num(it, 1)) to it }, r.minChanceRisiko, 0.0) {
            state.setPortfolioRules(r.copy(minChanceRisiko = it))
        }
    }
    if (r.maxVerlustTag > 0 || r.maxGeschaefteTag > 0) {
        val depot = valuation.securities + valuation.cash
        val tag = remember(account.transactions) { Risikoregeln.todaysTradeStats(account.transactions, System.currentTimeMillis()) }
        val ueber = (r.maxGeschaefteTag > 0 && tag.geschaefte >= r.maxGeschaefteTag) ||
            (r.maxVerlustTag > 0 && depot > 0 && tag.verlust / depot * 100.0 >= r.maxVerlustTag)
        KeyValueRow(
            S.ri("heute"), S.ri("heuteWert", listOf(tag.geschaefte.toString(), if (depot > 0) Fmt.pct(tag.verlust / depot * 100.0, 1) else Fmt.parseEuroAmount(tag.verlust))),
            valueColor = if (ueber) signal.warn else null,
        )
    }
    if (r.aktiv) {
        val posten = valuation.positions.filter { it.value > 0 }.map { Anlagethese.Posten(it.position.name, it.value, it.position.isDerivative) }
        val befunde = Anlagethese.checkPortfolio(r, posten, valuation.cash)
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) {
            if (befunde.isEmpty()) Text(S.thRegelnOk, style = MaterialTheme.typography.bodyMedium, color = signal.up)
            else befunde.forEach { Text(thesisViolationText(it), style = MaterialTheme.typography.bodyMedium, color = signal.warn, modifier = Modifier.padding(bottom = 4.dp)) }
        }
    }
    val z = account.theseZaehler
    val jetzt = System.currentTimeMillis()
    // Explanation of the counting behind the info icon instead of as a paragraph
    // Heading with info icon: InfoRow wrote the title a second time above it
    SectionHeaderWithInfo(S.thAuswertung, S.thAuswertung, S.thAuswertungText)
    KeyValueRow(S.ptBuys, z.kaeufe.toString())
    KeyValueRow(S.thMitThese, if (z.kaeufe > 0) "${z.mitThese} (${Fmt.pct(z.mitThese * 100.0 / z.kaeufe, 0)})" else z.mitThese.toString())
    // Core figure as a bar, the other counters in one line
    if (z.kaeufe > 0) Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        val anteil = (z.mitThese.toFloat() / z.kaeufe).coerceIn(0f, 1f)
        if (anteil > 0f) Box(Modifier.weight(anteil).fillMaxHeight().background(AnteilsFarben.sequenceOf(0)))
        if (anteil < 1f) Spacer(Modifier.weight(1f - anteil))
    }
    DotSeparatedRow(
        S.thCountParts(z.bestaetigt, z.erwogen, z.regelbrueche, account.thesen.values.count { Anlagethese.openOnes(it, jetzt) }),
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

// Row of a rule: name on the left, current value on the right (off in grey), arrow; a tap opens the selection as a menu.
@Composable
private fun <T> RuleChoiceRow(label: String, optionen: List<Pair<String, T>>, aktuell: T, aus: T, onWaehle: (T) -> Unit) {
    var menue by remember { mutableStateOf(false) }
    val wert = optionen.firstOrNull { it.second == aktuell }?.first ?: ""
    val istAus = aktuell == aus
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { menue = true }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                wert, style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false,
                color = if (istAus) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            ChevronRight()
        }
        Box(Modifier.align(Alignment.CenterEnd)) {
            DropdownMenu(expanded = menue, onDismissRequest = { menue = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                optionen.forEach { (l, v) ->
                    DropdownMenuItem(
                        text = { Text(l) },
                        trailingIcon = if (v == aktuell) { { CheckMark(size = 15.dp) } } else null,
                        onClick = { onWaehle(v); menue = false },
                    )
                }
            }
        }
    }
}
