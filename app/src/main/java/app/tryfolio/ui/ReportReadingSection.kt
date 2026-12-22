package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.ReportAnswer
import app.tryfolio.ReportState
import app.tryfolio.data.Lang
import app.tryfolio.engine.ReportReading
import app.tryfolio.i18n.ReportReadingTexts
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Politik
import app.tryfolio.reportReading
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

// What the numbers do not show, below the overall picture: warning signs first, then per topic one quote from the annual report (further ones on tap)
// and short rows with a value.
// The filings are read only when the section is expanded.

private fun rr(key: String, vararg w: String) = ReportReadingTexts.t(key, *w)

@Composable
internal fun ReportReadingSection(
    state: AppState, symbol: String, name: String, profile: MarketApi.Profile?, description: AppState.Beschreibung, usStock: Boolean,
    merker: SeitenMerker, onOpenRoute: (String) -> Unit,
) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var open by rememberSaveable("report-reading/$symbol") { mutableStateOf(false) }
    var answer by remembered<ReportAnswer?>(merker, "report-reading/answer") { null }
    LaunchedEffect(symbol, open, usStock, settings.secKontakt) {
        val done = answer
        if (!open || done?.state == ReportState.DONE && !done.incomplete || done?.state == ReportState.NO_REPORT) return@LaunchedEffect
        answer = null
        answer = state.reportReading(symbol, name, usStock) { part -> answer = part }
    }
    ExpandHeader(rr("title"), rr("sub"), open) { open = !open }
    if (!open) return

    val own = ReportReading.Profile(description.text, description.wikipedia, profile?.chief.orEmpty(), profile?.mehr?.insider)
    // Translation of the quotes, only with the reader's own key and only on request
    val target = if (settings.sprache == Lang.DE) "DE" else null
    val translated = remember(symbol) { mutableStateMapOf<String, String>() }
    var translating by remember(symbol) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val quotes = ReportReading.sections(answer?.sources ?: ReportReading.Sources(), own, LocalDate.now()).flatMap { it.quotes }.filter { it.origin != "from.wikipedia" }.map { it.text }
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
    val investorPage = profile?.let { it.irWebsite.ifBlank { it.website } }.orEmpty()
    ReportReadingContent(answer, own, LocalDate.now(), investorPage, { translated[it] ?: it }, translate) { onOpenRoute("zugaenge") }
}

@Composable
internal fun ReportReadingContent(
    answer: ReportAnswer?, profile: ReportReading.Profile, today: LocalDate, investorPage: String, quote: (String) -> String, onTranslate: (() -> Unit)?, onAccess: () -> Unit,
) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val side = Modifier.padding(horizontal = 20.dp)
    val small = MaterialTheme.typography.bodySmall
    val status = answer?.state ?: ReportState.LOADING
    val uri = externalLinks()
    val sections = remember(answer, today, profile.description, profile.chief, profile.insiderShare) { ReportReading.sections(answer?.sources ?: ReportReading.Sources(), profile, today) }
    val report = answer?.report.orEmpty()
    val address = answer?.address.orEmpty()
    Column(Modifier.fillMaxWidth()) {
        val alerts = sections.flatMap { it.facts }.filter { it.alert }
        if (alerts.isNotEmpty()) AlertList(alerts)
        sections.forEach { TopicBlock(it, quote) }
        Spacer(Modifier.height(16.dp))
        val note = when {
            status == ReportState.LOADING -> rr("loading")
            status == ReportState.NO_CONTACT -> rr("contact")
            status == ReportState.NO_REPORT -> rr("noreport")
            status == ReportState.FAILED || answer?.incomplete == true -> rr("failed")
            // Reported as missing only once everything has been read
            else -> sections.filter { it.empty }.joinToString(", ") { rr("t." + it.topic.name) }.let { if (it.isEmpty()) "" else rr("missing", it) }
        }
        if (note.isNotEmpty()) Text(note, style = small, color = grey, modifier = side)
        if (report.isNotBlank()) Text(rr("source", dayText(report)), style = small, color = grey, modifier = side)
        if (status == ReportState.NO_CONTACT) ActionLineWide(S.zgTitle, onClick = onAccess)
        if (onTranslate != null) ActionLineWide(rr("translate"), onClick = onTranslate)
        if (address.isNotBlank()) ActionLineWide(rr("open")) { runCatching { uri.openUri(address) } }
        else if (status == ReportState.NO_REPORT && investorPage.startsWith("http")) ActionLineWide(rr("ir")) { runCatching { uri.openUri(investorPage) } }
        Spacer(Modifier.height(8.dp))
    }
}

private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

// Warning signs of all topics together, drawn like the points of the overall picture
@Composable
private fun AlertList(alerts: List<ReportReading.Fact>) {
    val uri = externalLinks()
    Row(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp)) { RatingPill(if (alerts.size == 1) rr("alerts1") else rr("alerts", alerts.size.toString()), LocalSignal.current.warn) }
    alerts.forEach { f ->
        val (title, hint) = alertText(f)
        Row(
            Modifier.fillMaxWidth().then(if (f.link.isBlank()) Modifier else Modifier.rowClick { runCatching { uri.openUri(f.link) } }).padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DirectionTriangle(-1.0, Modifier.align(Alignment.Top).padding(top = 6.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (f.link.isNotBlank()) ChevronRight()
        }
    }
}

@Composable
private fun TopicBlock(s: ReportReading.Section, quote: (String) -> String) {
    val facts = s.facts.filter { !it.alert }
    if (facts.isEmpty() && s.quotes.isEmpty()) return
    Text(rr("t." + s.topic.name), style = smallHeadingStyle(), modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 4.dp))
    if (s.quotes.isNotEmpty()) QuoteTile(s, quote)
    facts.forEach { f ->
        val r = factRow(f)
        if (r.share != null) ShareBar(r.title, r.value, r.share, Kategorie.blau, zusatz = r.hint) else FactLine(r)
    }
}

// Name with a small addition, on the right the value and its change
@Composable
private fun FactLine(r: FactRow) {
    val signal = LocalSignal.current
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.bodyMedium)
            if (r.hint.isNotBlank()) Text(r.hint, style = MaterialTheme.typography.bodySmall, color = grey)
        }
        if (r.value.isNotBlank()) Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
            Text(r.value, style = MaterialTheme.typography.bodyMedium, softWrap = false)
            r.change?.let {
                // More orders are good news, more pay is neither good nor bad
                val color = if (!r.judged) grey else if (it >= 0.5) signal.up else if (it <= -0.5) signal.down else grey
                Text(Fmt.signedPct(it, 0), style = MaterialTheme.typography.labelMedium, color = color, softWrap = false)
            }
        }
    }
}

// The company's own words on a tile: one quote, a tap shows the others
@Composable
private fun QuoteTile(s: ReportReading.Section, quote: (String) -> String) {
    var all by rememberSaveable(s.topic.name) { mutableStateOf(false) }
    val more = s.quotes.size - 1
    val small = MaterialTheme.typography.bodySmall
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (more > 0) Modifier.clickable { all = !all } else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (s.new) Text(rr("new"), style = MaterialTheme.typography.labelMedium, color = grey)
        (if (all) s.quotes else s.quotes.take(1)).forEach { q ->
            Column {
                Text(rr("quoted", quote(q.text)), style = MaterialTheme.typography.bodyMedium)
                if (q.origin.isNotEmpty()) Text(rr(q.origin), style = small, color = grey, modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (more > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (all) rr("less") else if (more == 1) rr("more1") else rr("more", more.toString()), style = small, color = grey, modifier = Modifier.weight(1f))
            ExpandArrow(all)
        }
    }
}

// share: 0 to 1, drawn as a bar; change in percent, judged: a rise is good and a fall is bad
internal class FactRow(val title: String, val hint: String, val value: String, val change: Double? = null, val judged: Boolean = false, val share: Double? = null)

// Pay and backlog are reported in dollars
private fun dollars(v: Any) = Fmt.textWithSymbol(Fmt.compact(v as Double), "$")

private fun percent(v: Any) = Fmt.pct(v as Double, if (v < 5.0) 1 else 0)

// Title and line below a warning sign; one place for all keys
internal fun alertText(f: ReportReading.Fact): Pair<String, String> {
    val v = f.values
    val title = "a." + f.key
    return when (f.key) {
        "pay.stock" -> rr(title) to rr("a.pay.stock.sub", v[0].toString(), Fmt.signedPct(v[1] as Double, 0))
        "customer" -> rr(title, percent(v[0])) to (v.getOrNull(1)?.toString() ?: rr("inreport"))
        "backlog" -> rr(title, Fmt.pct(abs(v[1] as Double), 0)) to dollars(v[0])
        "doubt", "weakness" -> rr(title) to rr("inreport")
        else -> rr(title) to rr("filed", dayText(v[0].toString()))
    }
}

internal fun factRow(f: ReportReading.Fact): FactRow {
    val v = f.values
    val name = "f." + f.key
    fun share(title: String, hint: String, value: Any) = FactRow(title, hint, percent(value), share = value as Double / 100.0)
    return when (f.key) {
        "segment" -> share(v[0].toString(), rr(name), v[1])
        "competitors" -> FactRow(rr(name), v[0].toString(), "")
        "chief" -> FactRow(v[0].toString(), rr(name), "")
        "pay" -> FactRow(rr(name), v[0].toString(), dollars(v[1]), v.getOrNull(2) as Double?)
        "stake" -> FactRow(rr(name), "", percent(v[0]))
        "customer" -> share(v.getOrNull(1)?.toString() ?: rr(name), if (v.size > 1) rr(name) else rr("ofrevenue"), v[0])
        "customers" -> share(rr(name, v[0].toString()), rr("ofrevenue"), v[1])
        "backlog" -> FactRow(rr(name), rr("f.backlog.sub"), dollars(v[0]), v.getOrNull(1) as Double?, judged = true)
        else -> FactRow(rr(name), rr("inreport"), v[0].toString())
    }
}
