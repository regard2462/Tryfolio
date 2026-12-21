package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S

// Collapsed section with core statement (0.77): when closed there is one line with a summary (count, sum,
// direction) and an arrow, the state is remembered per page. Long lists come as individual entries of the LazyColumn
// (listSection), short ones as one column (KeySection).

// One part of the core statement; richtung != 0 draws the triangle before it. umgekehrt: rising is bad (short sales).
internal class KernTeil(val text: String, val richtung: Double = 0.0, val umgekehrt: Boolean = false)

// Core statement: parts side by side on one line, below it a further detail in small type.
internal class KernZeile(val teile: List<KernTeil>, val unten: KernTeil? = null)

@Composable
private fun KeyPartView(t: KernTeil, style: TextStyle) {
    val signal = LocalSignal.current
    val farbe = if (t.richtung == 0.0) MaterialTheme.colorScheme.onSurface
    else signal.forChange(if (t.umgekehrt) -t.richtung else t.richtung)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (t.richtung != 0.0) {
            DirectionTriangle(t.richtung, width = 9.dp, color = farbe)
            Spacer(Modifier.width(5.dp))
        }
        // Wrap only if the part alone is wider than the line (long names in the core statement), otherwise it stays on one line
        Text(t.text, style = style, color = farbe)
    }
}

// Parts side by side with „ · “ between them; if a part no longer fits on the line, it starts entirely on the next one, without a
// separator dot at the line edge. A single value never wraps.
@Composable
private fun DotFlow(teile: List<KernTeil>, style: TextStyle, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Layout(
        content = {
            teile.forEachIndexed { i, t ->
                if (i > 0) Text(PUNKT, style = style, color = grau, maxLines = 1, softWrap = false)
                KeyPartView(t, style)
            }
        },
        modifier = modifier,
    ) { messbar, c ->
        // At most as wide as the line: a part that does not fit on its own wraps within itself instead of running over the edge
        val lose = Constraints(maxWidth = if (c.hasBoundedWidth) c.maxWidth else Constraints.Infinity)
        val p = messbar.map { it.measure(lose) }
        val breite = if (c.hasBoundedWidth) c.maxWidth else p.sumOf { it.width }
        // Per line: list of the indices in p (parts and the dots before them)
        val zeilen = ArrayList<MutableList<Int>>()
        var x = 0
        teile.indices.forEach { i ->
            val ti = if (i == 0) 0 else 2 * i
            val w = p[ti].width
            if (i == 0) { zeilen.add(mutableListOf(ti)); x = w; return@forEach }
            val sep = p[ti - 1].width
            if (x + sep + w <= breite) { zeilen.last().add(ti - 1); zeilen.last().add(ti); x += sep + w }
            else { zeilen.add(mutableListOf(ti)); x = w }
        }
        val hoehen = zeilen.map { z -> z.maxOf { p[it].height } }
        val weite = zeilen.maxOf { z -> z.sumOf { p[it].width } }.coerceAtMost(breite)
        layout(weite, hoehen.sum()) {
            var y = 0
            zeilen.forEachIndexed { zi, z ->
                var xx = 0
                z.forEach { k -> p[k].placeRelative(xx, y + (hoehen[zi] - p[k].height) / 2); xx += p[k].width }
                y += hoehen[zi]
            }
        }
    }
}

// Header: title, below it the core statement, on the right the arrow. Values never wrap, whole parts move to the next line.
@Composable
internal fun KeySectionHeader(titel: String, kern: KernZeile?, offen: Boolean, gross: Boolean = true, onInfo: (() -> Unit)? = null, onGrafik: (() -> Unit)? = null, titelStil: androidx.compose.ui.text.TextStyle? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 20.dp).padding(top = if (gross) 22.dp else 8.dp, bottom = if (gross) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val titelMod = Modifier.weight(1f, fill = false).let { m ->
                    if (onInfo != null) m.clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = S.infoErklaerung, onClick = onInfo) else m
                }
                Text(titel, style = titelStil ?: if (gross) largeHeadingStyle() else smallHeadingStyle(), modifier = titelMod)
                // Org chart as a graphic: icon next to the title
                if (onGrafik != null) Icon(
                    Icons.Outlined.AccountTree, app.tryfolio.i18n.OrgGrafikTexte.t("icon"), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp).clickable(interactionSource = null, indication = Tippflaeche(TippForm.KREIS), role = Role.Button, onClick = onGrafik).padding(6.dp).size(18.dp),
                )
            }
            if (kern != null) {
                DotFlow(kern.teile, MaterialTheme.typography.bodyMedium, Modifier.padding(top = 2.dp))
                // Lower detail: several values joined with „ · “ move to the next line as a whole
                kern.unten?.let { u ->
                    val stuecke = u.text.split(PUNKT).filter { it.isNotBlank() }
                    val teile = if (stuecke.size <= 1) listOf(u) else stuecke.mapIndexed { i, s -> KernTeil(s, if (i == 0) u.richtung else 0.0, u.umgekehrt) }
                    DotFlow(teile, MaterialTheme.typography.bodySmall, Modifier.padding(top = 1.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        ExpandArrow(offen)
    }
}

// Short list in one column: when closed only the header. If expanding is not worthwhile (lohnt = false), the
// content is shown right away, with a simple heading and without an arrow.
@Composable
internal fun KeySection(
    titel: String,
    kern: KernZeile?,
    merker: SeitenMerker?,
    schluessel: String,
    gross: Boolean = true,
    lohnt: Boolean = true,
    inhalt: @Composable ColumnScope.() -> Unit,
) {
    // Without the page's memo the state survives scrolling out of view (rememberSaveable)
    val lokal = rememberSaveable(schluessel) { mutableStateOf(false) }
    val zustand = merker?.zustand<Boolean>("kern/$schluessel") { false } ?: lokal
    var offen by zustand
    if (!lohnt) {
        if (gross) SectionHeader(titel) else IntermediateHeading(titel)
        Column { inhalt() }
        return
    }
    KeySectionHeader(titel, kern, offen, gross) { offen = !offen }
    if (offen) Column { inhalt() }
}

// Core statement of a list of filings: number of buys and sells with triangle, below it the net. Sums only if
// all amounts are available in the display currency (null otherwise).
// jahr: the sums cover twelve months; the period is shown with the net so it is not missing next to a 90-day row.
internal fun filingsSummary(kaeufe: Int, verkaeufe: Int, kauf: Double?, verkauf: Double?, ziel: String, jahr: Boolean = false): KernZeile {
    val teile = listOf(
        KernTeil(S.coreBuys(kaeufe), if (kaeufe > 0) 1.0 else 0.0),
        KernTeil(S.coreSales(verkaeufe), if (verkaeufe > 0) -1.0 else 0.0),
    )
    val netto = app.tryfolio.engine.ListenKern.netPositions(kauf, verkauf)
    val unten = if (netto != null && kaeufe + verkaeufe > 0) KernTeil(
        S.coreNet(Fmt.textWithSymbol(Fmt.compact(kotlin.math.abs(netto)), app.tryfolio.engine.Derivatives.currencySymbol(ziel))) +
            (if (jahr) " " + app.tryfolio.i18n.Runde20Texte.t("netto.jahr") else ""),
        app.tryfolio.engine.ListenKern.directionOf(netto).toDouble(),
    ) else null
    return KernZeile(teile, unten)
}

// Sum of the converted amounts, only if none remained in a foreign currency without a rate.
internal fun sumOrNull(betraege: List<Pair<Double, String>>, ziel: String): Double? =
    if (app.tryfolio.engine.InsiderBetraege.countWithoutRate(betraege, ziel) > 0) null
    else app.tryfolio.engine.InsiderBetraege.totalOf(betraege, ziel)

// One row of a long list: key for the LazyColumn and the prepared content.
internal class ZeilenDaten(val key: String, val inhalt: @Composable () -> Unit)

// Section made of prepared rows. kopf is always there (heading, trend), vorspann and nachspann only
// when expanded. immerZu: short lists also stay closed.
internal class ListenModell(
    val titel: String,
    val gross: Boolean,
    val kern: KernZeile?,
    val zeilen: List<ZeilenDaten>,
    val kopf: (@Composable () -> Unit)? = null,
    val vorspann: (@Composable () -> Unit)? = null,
    val nachspann: (@Composable () -> Unit)? = null,
    val immerZu: Boolean = false,
    // Without core line: the rows are always there (sections that expand each row themselves)
    val immerOffen: Boolean = false,
    // Explanation behind the info icon on the title instead of as open text above the rows
    val info: String? = null,
    // Long press on the heading creates the widget for this section (only with both details)
    val widgetState: app.tryfolio.AppState? = null,
    val widget: app.tryfolio.data.WidgetVorgabe.Vorgabe? = null,
    // This many rows are shown first; if there are more, „Alle n“ follows at the end to expand
    val kappe: Int = LISTEN_SICHTBAR,
    // When expanding via the core line: starts fetches that should only run when open (regardless of whether the loading
    // card is currently in view)
    val beimOeffnen: (() -> Unit)? = null,
    // Org chart: icon "Als Grafik" (as graphic) in the header, a tap opens the graphic
    val grafik: (() -> Unit)? = null,
    // Timelines: expanded, the rows continue without interruption, „Weniger“ (less) is at the end of the list
    val schlussPfeil: Boolean = false,
) {
    val erste: List<ZeilenDaten> get() = zeilen.take(kappe)
    val rest: List<ZeilenDaten> get() = zeilen.drop(kappe)
}

// Everything this area adds as entries of the list is in the level of the subcategories (LocalUnterkategorie):
// for the cards under an expanded top category, without each card having to know about it.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class UnterkategorieScope(private val d: LazyListScope) : LazyListScope by d {
    override fun item(key: Any?, contentType: Any?, content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit) {
        d.item(key, contentType) {
            val s = this
            androidx.compose.runtime.CompositionLocalProvider(LocalUnterkategorie provides true) { s.content() }
        }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.(index: Int) -> Unit) {
        d.items(count, key, contentType) { i ->
            val s = this
            androidx.compose.runtime.CompositionLocalProvider(LocalUnterkategorie provides true) { s.itemContent(i) }
        }
    }
}

// Default: how many rows of a long list are visible at first
internal const val LISTEN_SICHTBAR = 30

// „Alle n“ arrow below a truncated list
@Composable
private fun ShowAllRow(offen: Boolean, gesamt: Int, onClick: () -> Unit) {
    ListArrow(offen, label = if (offen) S.less else S.bbAll(gesamt), onClick = onClick)
}

// Heading of the model, with the long press for the widget, if the model has one.
@Composable
private fun ModelWidget(m: ListenModell, inhalt: @Composable () -> Unit) {
    val s = m.widgetState
    val w = m.widget
    if (s != null && w != null) WidgetLongPress(s, w, Modifier.fillMaxWidth(), inhalt) else inhalt()
}

// Simple title row of a model (without core line); tapping explains if it has an explanation
@Composable
private fun ModelTitle(m: ListenModell) {
    val info = m.info
    val kopf: @Composable () -> Unit = { if (m.gross) SectionHeader(m.titel) else IntermediateHeading(m.titel) }
    if (info == null) { kopf(); return }
    var offen by rememberSheetOpen("KernAbschnitt:offen#1")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = true }, verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { kopf() }
    }
    if (offen) MarketInfoSheet(m.titel, info) { offen = false }
}

// Core line of a model; the explanation is behind the info icon on the title
@Composable
private fun ModelSummary(m: ListenModell, offen: Boolean, onClick: () -> Unit) {
    val info = m.info
    var infoOffen by remember { mutableStateOf(false) }
    KeySectionHeader(m.titel, m.kern, offen, m.gross, onInfo = if (info != null) ({ infoOffen = true }) else null, onGrafik = m.grafik, onClick = onClick)
    if (infoOffen && info != null) MarketInfoSheet(m.titel, info) { infoOffen = false }
}

// Passes a card's finished model to the page (memo); the LazyColumn reads it and builds one entry per row from it.
// The card itself draws nothing.
// The card's entry stays pinned: it is at the top of the section and would otherwise already be discarded when tapping
// further down (show all, expand), and the model would then only be rebuilt when the header comes back into view.
@Composable
internal fun ReportModel(merker: SeitenMerker?, schluessel: String, modell: ListenModell?) {
    if (merker == null) return
    val behaelter = androidx.compose.ui.layout.LocalPinnableContainer.current
    androidx.compose.runtime.DisposableEffect(behaelter) {
        val griff = behaelter?.pin()
        onDispose { griff?.release() }
    }
    val ziel = merker.zustand<ListenModell?>("modell/$schluessel") { null }
    SideEffect { if (ziel.value !== modell) ziel.value = modell }
}

// Entries of a model in the LazyColumn: header, core line with arrow, when expanded the preamble, one entry per row
// (key, contentType) and the trailer. Nothing without a model.
internal fun LazyListScope.listSection(merker: SeitenMerker, id: String, schluessel: String = id) {
    val m = merker.zustand<ListenModell?>("modell/$schluessel") { null }.value ?: return
    m.kopf?.let { k -> item(key = "$id-kopf", contentType = "kern-kopf") { k() } }
    val lohnt = !m.immerOffen && (m.immerZu || app.tryfolio.engine.ListenKern.isWorthNetting(m.zeilen.size))
    val offen = merker.zustand<Boolean>("kern/$id") { false }
    val sichtbar = !lohnt || offen.value
    if (lohnt) {
        val istOffen = offen.value
        item(key = "$id-kern", contentType = "kern-kopf") { ModelWidget(m) { ModelSummary(m, istOffen) { offen.value = !offen.value; if (offen.value) m.beimOeffnen?.invoke() } } }
    } else if (m.titel.isNotBlank()) {
        item(key = "$id-titel", contentType = "kern-titel") { ModelWidget(m) { ModelTitle(m) } }
    }
    if (!sichtbar) return
    m.vorspann?.let { v -> item(key = "$id-vor", contentType = "kern-text") { v() } }
    items(m.erste, key = { "$id-${it.key}" }, contentType = { "kern-zeile" }) { it.inhalt() }
    if (m.rest.isNotEmpty()) {
        val alle = merker.zustand<Boolean>("alle/$id") { false }
        val istAlle = alle.value
        if (m.schlussPfeil && istAlle) {
            items(m.rest, key = { "$id-${it.key}" }, contentType = { "kern-zeile" }) { it.inhalt() }
            item(key = "$id-alle", contentType = "pfeil") { ShowAllRow(istAlle, m.zeilen.size) { alle.value = !alle.value } }
        } else {
            item(key = "$id-alle", contentType = "pfeil") { ShowAllRow(istAlle, m.zeilen.size) { alle.value = !alle.value } }
            if (istAlle) items(m.rest, key = { "$id-${it.key}" }, contentType = { "kern-zeile" }) { it.inhalt() }
        }
    }
    m.nachspann?.let { n -> item(key = "$id-nach", contentType = "kern-text") { n() } }
}

// The same model in one column, for places without a LazyColumn (sheets, boxes).
@Composable
internal fun ModelColumn(m: ListenModell?, id: String) {
    if (m == null) return
    var offen by remember(id) { mutableStateOf(false) }
    m.kopf?.invoke()
    val lohnt = !m.immerOffen && (m.immerZu || app.tryfolio.engine.ListenKern.isWorthNetting(m.zeilen.size))
    if (lohnt) ModelWidget(m) { ModelSummary(m, offen) { offen = !offen } }
    else if (m.titel.isNotBlank()) ModelWidget(m) { ModelTitle(m) }
    if (!lohnt || offen) {
        m.vorspann?.invoke()
        m.erste.forEach { it.inhalt() }
        if (m.rest.isNotEmpty()) {
            var alle by remember(id) { mutableStateOf(false) }
            if (m.schlussPfeil && alle) {
                m.rest.forEach { it.inhalt() }
                ShowAllRow(alle, m.zeilen.size) { alle = !alle }
            } else {
                ShowAllRow(alle, m.zeilen.size) { alle = !alle }
                if (alle) m.rest.forEach { it.inhalt() }
            }
        }
        m.nachspann?.invoke()
    }
}

// On the security page (with memo) the card gives the model to the LazyColumn, otherwise it draws it itself.
@Composable
internal fun ModelOutput(merker: SeitenMerker?, id: String, modell: ListenModell?) {
    if (merker == null) ModelColumn(modell, id) else ReportModel(merker, id, modell)
}
