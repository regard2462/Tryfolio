package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.ReportAnswer
import app.tryfolio.ReportState
import app.tryfolio.data.Lang
import app.tryfolio.data.OwnCheck
import app.tryfolio.engine.OwnChecks
import app.tryfolio.engine.ReportReading
import app.tryfolio.i18n.ReportReadingTexts
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.reportReading
import kotlinx.coroutines.launch
import java.time.LocalDate

// What the numbers do not show, below the overall picture: per topic a question for the reader, what the filings say about it and a tick for "checked by yourself".
// The filings are read only when the section is expanded.

private fun rr(key: String, vararg w: String) = ReportReadingTexts.t(key, *w)

@Composable
internal fun ReportReadingSection(
    state: AppState, symbol: String, name: String, insiderShare: Double?, checks: List<OwnCheck>, usStock: Boolean,
    merker: SeitenMerker, onOpenRoute: (String) -> Unit,
) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var open by rememberSaveable("report-reading/$symbol") { mutableStateOf(false) }
    var answer by remembered<ReportAnswer?>(merker, "report-reading/answer") { null }
    LaunchedEffect(symbol, open, usStock, settings.secKontakt) {
        val done = answer
        if (!open || done?.state == ReportState.DONE && !done.incomplete || done?.state == ReportState.NOT_US && !usStock) return@LaunchedEffect
        answer = null
        answer = state.reportReading(symbol, name, usStock) { part -> answer = part }
    }
    val valid = OwnChecks.valid(checks, answer?.report.orEmpty())
    ExpandHeader(rr("title"), if (valid.isEmpty()) rr("sub") else rr("sub.checked", valid.size.toString()), open) { open = !open }
    if (!open) return

    // Translation of the quotes, only with the reader's own key and only on request
    val target = if (settings.sprache == Lang.DE) "DE" else null
    val translated = remember(symbol) { mutableStateMapOf<String, String>() }
    var translating by remember(symbol) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val quotes = answer?.let { ReportReading.findings(it.sources, LocalDate.now(), insiderShare) }.orEmpty().flatMap { it.quotes }
    val translate: (() -> Unit)? = if (target == null || settings.keyDeepl.isBlank() || quotes.all { it in translated }) null else ({
        if (!translating) {
            translating = true
            scope.launch {
                try {
                    for (q in quotes) if (q !in translated) translated[q] = (state.cachedTranslatedDescription(q, target) ?: state.translateDescription(q, target)) ?: break
                } finally { translating = false }
            }
        }
    })
    ReportReadingContent(
        answer, insiderShare, valid, LocalDate.now(), { translated[it] ?: it }, translate, { onOpenRoute("zugaenge") },
    ) { topic, on -> state.setOwnCheck(symbol, topic, on, answer?.report.orEmpty()) }
}

@Composable
internal fun ReportReadingContent(
    answer: ReportAnswer?, insiderShare: Double?, checked: Set<ReportReading.Topic>, today: LocalDate, quote: (String) -> String, onTranslate: (() -> Unit)?, onAccess: () -> Unit,
    onCheck: (ReportReading.Topic, Boolean) -> Unit,
) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val side = Modifier.padding(horizontal = 20.dp)
    val small = MaterialTheme.typography.bodySmall
    val status = answer?.state ?: ReportState.LOADING
    val findings = remember(answer, today, insiderShare) { answer?.let { ReportReading.findings(it.sources, today, insiderShare) }.orEmpty() }
    Column(Modifier.fillMaxWidth()) {
        when (status) {
            ReportState.LOADING -> Text(rr("loading"), style = small, color = grey, modifier = side)
            ReportState.NO_CONTACT -> { Text(rr("contact"), style = MaterialTheme.typography.bodyMedium, modifier = side); ActionLineWide(S.zgTitle, onClick = onAccess) }
            ReportState.NOT_US -> Text(rr("foreign"), style = small, color = grey, modifier = side)
            ReportState.FAILED -> Text(rr("failed"), style = small, color = grey, modifier = side)
            ReportState.DONE -> if (answer?.incomplete == true) Text(rr("failed"), style = small, color = grey, modifier = side)
        }
        ReportReading.Topic.entries.forEach { topic ->
            Text(rr("t." + topic.name), style = smallHeadingStyle(), modifier = side.padding(top = 16.dp, bottom = 2.dp))
            Text(rr("q." + topic.name), style = MaterialTheme.typography.bodyMedium, color = grey, modifier = side)
            val own = findings.filter { it.topic == topic }
            own.forEach { FindingRow(it, quote) }
            // Reported as missing only once everything has been read
            if (own.isEmpty() && status == ReportState.DONE && answer?.incomplete == false) Text(rr("nothing"), style = small, color = grey, modifier = side.padding(top = 6.dp))
            Row(
                Modifier.fillMaxWidth().toggleable(topic in checked, role = Role.Checkbox) { onCheck(topic, it) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = topic in checked, onCheckedChange = null)
                Spacer(Modifier.width(10.dp))
                Text(rr("check"), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (onTranslate != null) ActionLineWide(rr("translate"), onClick = onTranslate)
        val address = answer?.address.orEmpty()
        val uri = externalLinks()
        if (address.isNotBlank()) ActionLineWide(rr("open")) { runCatching { uri.openUri(address) } }
        val report = answer?.report.orEmpty()
        if (report.isNotBlank()) Text(rr("source", dayText(report)) + " " + rr("check.note"), style = small, color = grey, modifier = side.padding(top = 8.dp))
        Spacer(Modifier.height(8.dp))
    }
}

private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

@Composable
private fun FindingRow(f: ReportReading.Finding, quote: (String) -> String) {
    val uri = externalLinks()
    val alert = f.weight == ReportReading.Weight.ALERT
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        if (alert) Text(rr("alert"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.warn)
        Text(findingText(f), style = MaterialTheme.typography.bodyMedium)
        f.quotes.forEach {
            Text(quote(it), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        }
        f.links.forEach { (day, address) ->
            Text(
                rr("filing", dayText(day)), style = MaterialTheme.typography.bodyMedium, textDecoration = if (address.isBlank()) null else TextDecoration.Underline,
                modifier = Modifier.padding(start = 12.dp).then(if (address.isBlank()) Modifier else Modifier.clickable { runCatching { uri.openUri(address) } }).padding(vertical = 6.dp),
            )
        }
    }
}

// Text of a finding with its values; one place for the formats of all keys
internal fun findingText(f: ReportReading.Finding): String {
    val v = f.values
    fun num(i: Int) = v[i] as Double
    // Pay and backlog are reported in dollars
    fun dollars(i: Int) = Fmt.textWithSymbol(Fmt.compact(num(i)), "$")
    return when (f.key) {
        "segment" -> rr(f.key, v[0].toString(), Fmt.pct(num(1), 0))
        "competitors" -> rr(f.key, v[0].toString())
        "pay" -> rr(f.key, v[0].toString(), dollars(1))
        "pay.both", "pay.against" -> rr(f.key, v[0].toString(), dollars(1), Fmt.signedPct(num(2), 0), Fmt.signedPct(num(3), 0))
        "stake" -> rr(f.key, Fmt.pct(num(0), if (num(0) < 5.0) 1 else 0))
        "customer" -> rr(f.key, Fmt.pct(num(0), 0))
        "customer.name" -> rr(f.key, Fmt.pct(num(0), 0), v[1].toString())
        "customers" -> rr(f.key, v[0].toString(), Fmt.pct(num(1), 0))
        "backlog" -> rr(f.key, dollars(0))
        "backlog.change" -> rr(f.key, dollars(0), Fmt.signedPct(num(1), 0))
        "new.all", "new.n", "case.all", "case.n" -> rr(f.key, v[0].toString())
        else -> rr(f.key)
    }
}
