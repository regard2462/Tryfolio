package app.tryfolio.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

// Breakthroughs in the Trends tab: the topics are in the list „Branchen und Themen“ (TrendListe.kt) and show there the
// table of a topic (BreakthroughTable): Neu (new; strictly filtered headlines), Erwartet (expected), In Entwicklung (in development) and Rueckblick
// (review) (curated, each entry with a link). Here remains the own list „Beschleunigt sich selbst“ (self-accelerating): one row per metric series,
// a tap shows the curve on a logarithmic scale; plus examples in which the development drives its own progress
// (AI designs chips and active substances). Only one row is open at a time.
@Composable
internal fun AcceleratingSection(state: AppState, inhalt: Durchbrueche.Inhalt?) {
    val b = inhalt?.beschleunigung ?: return
    val reihen = remember(b) { b.reihen.filter { r -> r.p.count { it.size >= 2 && it[1] > 0 } >= 2 } }
    if (reihen.isEmpty() && b.eintraege.isEmpty()) return
    val deutsch = I18n.lang == Lang.DE
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    val links = appLinks()
    Column(Modifier.fillMaxWidth()) {
        WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.sectionOf("durchbrueche"), Modifier.fillMaxWidth()) { SectionHeader(S.dbBeschleunigt) }
        reihen.forEach { r ->
            key(r.id) {
                val auf = offen == r.id
                Column(Modifier.fillMaxWidth().animateContentSize()) {
                    TopicRow(r.name(deutsch), null, auf) { offen = if (auf) null else r.id }
                    if (auf) Tinted { CostCurve(r, deutsch) { if (r.u.isNotEmpty()) links.openUri(r.u) } }
                }
            }
        }
        if (b.eintraege.isNotEmpty()) {
            val auf = offen == BESCHLEUNIGT
            Column(Modifier.fillMaxWidth().animateContentSize()) {
                TopicRow(S.tlBeispiele, b.eintraege.size.toString(), auf) { offen = if (auf) null else BESCHLEUNIGT }
                if (auf) Tinted {
                    b.eintraege.forEachIndexed { i, e ->
                        if (i > 0) FineDivider()
                        BreakthroughEntryRow(e, deutsch) { links.openUri(e.u) }
                    }
                }
            }
        }
        // Mandatory attribution of the freely licensed metric series (CC BY)
        val quellen = remember(b) {
            b.reihen.filter { it.lz.contains("CC BY") }.map { r ->
                val ourWorld = r.q.contains("Our World in Data")
                val name = when {
                    ourWorld -> "Our World in Data"
                    r.q.contains("Epoch AI") -> "Epoch AI"
                    r.q.contains("METR") -> "METR"
                    else -> r.q.substringBefore(",")
                }
                QuelleLink("$name (CC BY 4.0)", if (ourWorld) "https://ourworldindata.org" else r.u)
            }.distinctBy { it.name }
        }
        Spacer(Modifier.height(8.dp))
        SourcesAppendix(quellen)
    }
}

private const val BESCHLEUNIGT = "beschleunigt"

internal enum class NeuStand { LAEDT, GELADEN, FEHLT }

// Row of a metric series or of the examples: name (long names wrap), optionally a counter on the right, then the arrow.
@Composable
private fun TopicRow(name: String, zaehler: String?, offen: Boolean, onKlick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onKlick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (zaehler != null) {
            Spacer(Modifier.width(12.dp))
            Text(zaehler, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.width(8.dp))
        ExpandArrow(offen)
    }
}

// Shape of a surface that can span several entries of a list: rounded only at the ends (top, bottom)
internal fun segmentShape(r: Dp, oben: Boolean, unten: Boolean) =
    RoundedCornerShape(topStart = if (oben) r else 0.dp, topEnd = if (oben) r else 0.dp, bottomStart = if (unten) r else 0.dp, bottomEnd = if (unten) r else 0.dp)

// Indented, slightly tinted surface below a row. If the table spans several entries of a list (situation),
// every entry draws its piece: oben and unten (top and bottom) say whether the surface begins or ends here.
@Composable
internal fun Tinted(
    einzug: PaddingValues = PaddingValues(start = 28.dp, end = 20.dp), oben: Boolean = true, unten: Boolean = true, inhalt: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(einzug).padding(bottom = if (unten) 8.dp else 0.dp)
            .clip(segmentShape(12.dp, oben, unten)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.07f))
            .padding(horizontal = 14.dp).padding(top = if (oben) 4.dp else 0.dp, bottom = if (unten) 4.dp else 0.dp),
    ) { inhalt() }
}

// Indented one step further and tinted somewhat darker than the subsection row
@Composable
internal fun Indented(oben: Boolean = true, unten: Boolean = true, inhalt: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, bottom = if (unten) 8.dp else 0.dp)
            .clip(segmentShape(10.dp, oben, unten)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp).padding(top = if (oben) 2.dp else 0.dp, bottom = if (unten) 2.dp else 0.dp),
    ) { inhalt() }
}

@Composable
internal fun FineDivider() {
    SeparatorLine(Modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
}

// Last row of a table: way to another page, with an arrow to the right
@Composable
internal fun PathRow(text: String, onKlick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowClick(onClick = onKlick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// Empty row under „Neu“: if consent to Google News is missing or the source is switched off, there is the notice with a switch
// (as in the current news), otherwise „Keine neuen Durchbrüche“, „Nicht geladen“ or „Laedt“ (0.89)
@Composable
private fun NewItemsEmpty(neuStand: NeuStand, onOpen: (String) -> Unit) {
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    ausWahl.size
    if (app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) { GoogleNewsOffNote(onOpen); return }
    val leer = when (neuStand) {
        NeuStand.GELADEN -> S.dbKeineNeuen
        NeuStand.FEHLT -> S.dbNichtGeladen
        NeuStand.LAEDT -> S.trLaedt
    }
    Text(leer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
}

// Tinted table of a topic: new, expected, in development, review, path to impact, funds. Also in the situation sheet.
@Composable
internal fun BreakthroughTable(
    state: AppState,
    b: Durchbrueche.Block,
    jetzt: Long,
    deutsch: Boolean,
    neuStand: NeuStand,
    unter: String?,
    wechsel: (String) -> Unit,
    onOpen: (String) -> Unit,
    onArtikel: (MarketApi.NewsItem) -> Unit,
    onLink: (String) -> Unit,
    einzug: PaddingValues = PaddingValues(start = 28.dp, end = 20.dp),
) {
    fun relativeAgeText(zeit: Long): String = Durchbrueche.relativeAge(zeit, jetzt).let { S.dbAge(it.wert, it.einheit) }
    val inh = b.inhalt
    val erwartet = remember(b, jetzt) { b.expectedOnes(jetzt) }
    Tinted(einzug) {
        // Without new but with older reports „Zuletzt“ (most recently) takes the place of „Neu“, not nested in it (0.79)
        val nurZuletzt = b.neu.isEmpty() && b.zuletzt.isNotEmpty()
        Subsection(if (nurZuletzt) S.dbZuletzt else S.dbNeu, if (nurZuletzt) b.zuletzt.size else b.neu.size, unter == "n") { wechsel("n") }
        if (unter == "n") Indented {
            if (nurZuletzt) RecentRows(b, jetzt, onArtikel)
            else if (b.neu.isEmpty()) {
                NewItemsEmpty(neuStand, onOpen)
            }
            b.neu.forEachIndexed { i, m ->
                if (i > 0) FineDivider()
                NewsItemRow(m.titel, m.quelle, relativeAgeText(m.zeit), { onArtikel(MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle)) })
            }
        }
        if (inh != null) {
            listOf(
                Triple("e", S.dbErwartet, erwartet), Triple("w", S.dbEntwicklung, inh.w), Triple("r", S.dbRueckblick, inh.r),
            ).filter { it.third.isNotEmpty() }.forEach { (k, titel, liste) ->
                FineDivider()
                Subsection(titel, liste.size, unter == k) { wechsel(k) }
                if (unter == k) Indented {
                    liste.forEachIndexed { i, e ->
                        if (i > 0) FineDivider()
                        BreakthroughEntryRow(e, deutsch) { onLink(e.u) }
                    }
                }
            }
        }
        FineDivider()
        // Way to the topic's impact page as a table row
        PathRow(S.wnTitel) { onOpen(WIRKUNG_PRAEFIX + "durchbruch:" + b.thema.id) }
        FineDivider()
        BreakthroughFunds(state, b.thema.etfs, onOpen)
    }
}

// Without a new report but with older hits (up to one year): the reports with date below the row „Zuletzt“;
// a tap opens the article.
@Composable
private fun RecentRows(b: Durchbrueche.Block, jetzt: Long, onArtikel: (MarketApi.NewsItem) -> Unit) {
    b.zuletzt.forEachIndexed { i, m ->
        val d = Durchbrueche.dateOf(m.zeit)
        if (i > 0) FineDivider()
        NewsItemRow(
            m.titel, m.quelle, S.dbLastDate(d.jahr, d.monat, d.tag, Durchbrueche.showsDayInDate(m.zeit, jetzt)),
            { onArtikel(MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle)) },
        )
    }
}

// Row of a subsection: title (may wrap), on the right the count or a short summary, then the arrow
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Subsection(titel: String, anzahl: Int, offen: Boolean, zusammenfassung: String? = null, erklaerung: String? = null, onKlick: () -> Unit) {
    val rechts = zusammenfassung ?: anzahl.takeIf { it > 0 }?.toString()
    var info by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Tapping expands or collapses; the explanation is behind a long press on the row
    Row(
        Modifier.fillMaxWidth().combinedClickable(
            interactionSource = null, indication = Tippflaeche(ueber = 20.dp),
            onLongClick = if (erklaerung != null) ({ haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); info = true }) else null,
            onClick = onKlick,
        ).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // Tapping the title explains (no info icon), the rest of the row expands or collapses
            Text(
                titel, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f, fill = false)
                    .then(if (erklaerung != null) Modifier.textClick(0.dp, role = androidx.compose.ui.semantics.Role.Button) { info = true } else Modifier),
            )
        }
        if (rechts != null) {
            Spacer(Modifier.width(12.dp))
            Text(rechts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
        }
        ExpandArrow(offen)
    }
    if (info && erklaerung != null) MarketInfoSheet(titel, erklaerung) { info = false }
}

// A curated entry: year or status bold in front, then the text; tappable, opens the entry's link.
@Composable
private fun BreakthroughEntryRow(e: Durchbrueche.Eintrag, deutsch: Boolean, onKlick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val marke = e.markOf(deutsch).replace(' ', ' ')
    val farbe = MaterialTheme.colorScheme.primary
    val artText = S.dbKind(e.art)
    val klein = MaterialTheme.typography.labelSmall.toSpanStyle().copy(color = grau)
    val text = buildAnnotatedString {
        if (marke.isNotEmpty()) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = farbe)) { append(marke) }
            // Kind of the expected date as a small mark after the time
            if (artText.isNotEmpty()) withStyle(klein) { append("  $artText") }
            append("  ")
        }
        append(e.text(deutsch))
    }
    Row(
        Modifier.fillMaxWidth().then(if (e.u.isNotEmpty()) Modifier.rowClick(onClick = onKlick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (e.u.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            ChevronRight(color = grau.copy(alpha = 0.7f), modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// Curve of a series on a logarithmic axis, start and end value directly below
@Composable
private fun CostCurve(r: Durchbrueche.Reihe, deutsch: Boolean, onKlick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.primary
    val punkte = r.p.filter { it.size >= 2 && it[1] > 0 }
    val erst = punkte.first()
    val letzt = punkte.last()
    Column(Modifier.fillMaxWidth().rowClick(onClick = onKlick).padding(vertical = 10.dp)) {
        DotSeparatedText(r.unitLabel(deutsch) + "  " + S.dbLog + "  " + S.dbUntil(r.endYear()), style = MaterialTheme.typography.bodySmall, color = grau)
        Canvas(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(72.dp)) {
            val x0 = erst[0]
            val x1 = letzt[0].coerceAtLeast(x0 + 1.0)
            val lo = punkte.minOf { ln(it[1]) }
            val hi = punkte.maxOf { ln(it[1]) }.coerceAtLeast(lo + 0.1)
            val rand = 6.dp.toPx()
            fun positionOrValue(p: List<Double>) = Offset(
                rand + ((p[0] - x0) / (x1 - x0)).toFloat() * (size.width - 2 * rand),
                rand + (1f - ((ln(p[1]) - lo) / (hi - lo)).toFloat()) * (size.height - 2 * rand),
            )
            val ps = punkte.map { positionOrValue(it) }
            for (i in 0 until ps.size - 1) drawLine(linie, ps[i], ps[i + 1], strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            ps.forEach { drawCircle(linie, 3.dp.toPx(), it) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(erst[0].toInt().toString() + "  " + metricOf(erst[1], deutsch), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            Text(letzt[0].toInt().toString() + "  " + metricOf(letzt[1], deutsch), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
        // Halving or doubling time, calculated from the values of the series
        r.doublingTime()?.let { v ->
            Text(S.dbRate(v.faellt, v.monate), style = MaterialTheme.typography.titleSmall, color = linie, modifier = Modifier.padding(top = 6.dp))
            // How the time comes about: trend line through all points, therefore it differs from the calculation from start and end
            Text(app.tryfolio.i18n.Runde7dTexte.t("db.trend"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        }
        val warum = r.reasonText(deutsch)
        if (warum.isNotEmpty()) Text(warum, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        val hinweis = r.noteFor(deutsch)
        if (hinweis.isNotEmpty()) Text(hinweis, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
    }
}

private const val HOCH = "⁰¹²³⁴⁵⁶⁷⁸⁹"

// Number short: millions with „Mio.“, large floating point numbers as „3 × 10²³“, otherwise rounded with thousands separator
internal fun metricOf(v: Double, deutsch: Boolean): String = when {
    v >= 1e12 -> {
        val e = floor(kotlin.math.log10(v)).toInt()
        val m = v / 10.0.pow(e)
        val mant = if (kotlin.math.abs(m - m.toLong()) < 0.05) m.toLong().toString() else Fmt.num(m, 1)
        mant + " × 10" + e.toString().map { HOCH[it - '0'] }.joinToString("")
    }
    v >= 1e6 -> Fmt.num(v / 1e6, 1) + if (deutsch) " Mio." else " M"
    v >= 1000 -> Fmt.num(v, 0)
    v >= 100 -> Fmt.num(v, 0)
    v >= 10 -> Fmt.num(v, 1)
    else -> Fmt.num(v, 2)
}

// The assigned funds in one row with the day's price; a tap opens the detail page.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BreakthroughFunds(state: AppState, symbole: List<String>, onOpen: (String) -> Unit) {
    var kurse by remember(symbole) { mutableStateOf<Map<String, Quote>>(emptyMap()) }
    LaunchedEffect(symbole) { kurse = state.breakthroughQuotes(symbole) }
    // Every fund slides as a whole into the next line, never in the middle of the entry
    FlowRow(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        symbole.forEach { s ->
            Row(Modifier.textClick(0.dp) { onOpen(s) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                kurse[s]?.let { q ->
                    Spacer(Modifier.width(6.dp))
                    Text(
                        Fmt.signedPct(q.changePct, 1), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                        color = if (q.changePct >= 0) LocalSignal.current.up else LocalSignal.current.down,
                    )
                }
            }
        }
    }
}
