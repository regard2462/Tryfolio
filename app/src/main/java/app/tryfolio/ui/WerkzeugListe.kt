package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.i18n.S

// Tool list in Analytics: groups with a heading, per bundle a drawn icon (WerkzeugSymbole.kt),
// label and a subline with the content; a divider between the rows of a group.

// Key for the portfolio history, which is not a PortfolioTool.
internal const val WZ_VERLAUF = "VERLAUF"
// Selling options, unusual contracts and options calculator
internal val OPTIONS_WERKZEUGE_NAMEN = listOf("STILLHALTER", "AUFFAELLIG", "OPTIONS")

// An onOpen with this prefix opens a page of the stack instead of a security, such as „seite:activity/handel“.
internal const val SEITEN_PRAEFIX = "seite:"
// Activity with the filter Trading and portfolio history at the section of completed sales.
internal const val AKTIVITAET_HANDEL = "activity/handel"
internal const val DEPOTVERLAUF_VERKAEUFE = "depotverlauf/verkaeufe"

// A bundle is one row of the list: tapping opens a sheet with the tools as pages to swipe (pill row at the top).
// A bundle with one tool stays a simple row. symbol is the key in WerkzeugSymbole.kt.
internal class WerkzeugBuendel(val schluessel: String, val symbol: String, val werkzeuge: List<String>) {
    val verlauf: Boolean = werkzeuge == listOf(WZ_VERLAUF)
    val tools: List<PortfolioTool> = werkzeuge.filter { it != WZ_VERLAUF }.map { PortfolioTool.valueOf(it) }

    // Title of the row and of the sheet; seiten are the offered tools (fewer for persons than in one's own portfolio).
    fun titleOf(seiten: List<PortfolioTool> = tools): String = when {
        verlauf -> S.pvTitle
        seiten.size == 1 -> S.ptTitle(seiten[0].name)
        else -> S.dp("wb.$schluessel")
    }

    // Subline: the names of the tools, for a single tool its short description.
    fun toolListSubtitle(seiten: List<PortfolioTool> = tools): String = when {
        verlauf -> S.dvSubtitle
        seiten.size == 1 -> toolRowSubtitle(seiten[0].name)
        else -> seiten.joinToString("  ") { toolPageTitle(it) }
    }
}

// Name of a page in the pill row; the first page of the portfolio check is called Faustregeln (rules of thumb).
internal fun toolPageTitle(tool: PortfolioTool): String = if (tool == PortfolioTool.CHECK) S.ptCheckRules else S.ptTitle(tool.name)

// Groups and order: the simplest and most used first. Ten rows for 24 tools.
internal val WERKZEUG_GRUPPEN: List<Pair<() -> String, List<WerkzeugBuendel>>> = listOf(
    { S.wzGruppeDepot } to listOf(
        WerkzeugBuendel(WZ_VERLAUF, WZ_VERLAUF, listOf(WZ_VERLAUF)),
        WerkzeugBuendel("DEPOTCHECK", PortfolioTool.CHECK.name, CHECK_SEITEN.map { it.name }),
        WerkzeugBuendel("RENDITE", PortfolioTool.PERFORMANCE.name, listOf(PortfolioTool.PERFORMANCE.name, PortfolioTool.DIVIDENDS.name)),
        WerkzeugBuendel("GEWICHTUNG", PortfolioTool.GRENZE.name, listOf(PortfolioTool.GRENZE.name, PortfolioTool.FAKTOREN.name)),
    ),
    { S.wzGruppePlanen } to listOf(
        WerkzeugBuendel("SPAREN", PortfolioTool.WEALTH.name, listOf(PortfolioTool.WEALTH.name, PortfolioTool.SPARPLAN.name, PortfolioTool.WITHDRAWAL.name)),
        WerkzeugBuendel("STRATEGIEN", PortfolioTool.BACKTEST.name, listOf(PortfolioTool.BACKTEST.name, PortfolioTool.ROTATION.name, PortfolioTool.HEBEL.name)),
        WerkzeugBuendel("MAERKTE", PortfolioTool.LANGSICHT.name, listOf(PortfolioTool.LANGSICHT.name, PortfolioTool.MARKT.name, PortfolioTool.WEISHEITEN.name)),
    ),
    { S.wzGruppeFinden } to listOf(
        WerkzeugBuendel(PortfolioTool.FINDER.name, PortfolioTool.FINDER.name, listOf(PortfolioTool.FINDER.name)),
        WerkzeugBuendel("ANALYSTEN", PortfolioTool.STUFEN.name, listOf(PortfolioTool.STUFEN.name, PortfolioTool.HAEUSER.name)),
        WerkzeugBuendel("OPTIONEN", PortfolioTool.STILLHALTER.name, OPTIONS_WERKZEUGE_NAMEN),
    ),
)

// All tool keys of the list (with the portfolio history), each exactly once.
internal val WERKZEUG_SCHLUESSEL: List<String> = WERKZEUG_GRUPPEN.flatMap { g -> g.second.flatMap { it.werkzeuge } }

// The bundle in which a tool sits.
internal fun bundleOf(tool: PortfolioTool): WerkzeugBuendel? =
    WERKZEUG_GRUPPEN.firstNotNullOfOrNull { g -> g.second.firstOrNull { tool.name in it.werkzeuge } }

// Last selected page per bundle, so that a sheet is on the same page again after an opened security.
internal val letzteBuendelSeite = HashMap<String, Int>()

// A newly opened tool (list, tile, widget) starts on its own page instead of the last remembered one.
internal fun reopenBundle(werkzeug: String?) {
    val t = PortfolioTool.entries.firstOrNull { it.name == werkzeug } ?: return
    bundleOf(t)?.let { letzteBuendelSeite.remove(it.schluessel) }
}

// Rows for the tools of a person: bundles with the pages that can compute for persons (title, subline, first page).
internal fun personToolRows(): List<Triple<String, String, PortfolioTool>> =
    WERKZEUG_GRUPPEN.flatMap { it.second }.mapNotNull { b ->
        val seiten = b.tools.filter { it in PERSONEN_ERLAUBT }
        if (seiten.isEmpty() || b.tools.none { it in PERSONEN_WERKZEUGE }) null else Triple(b.titleOf(seiten), b.toolListSubtitle(seiten), seiten.first())
    }

// Subline of a single tool in the list.
internal fun toolRowSubtitle(key: String): String = S.ptSubtitle(key)

// Long press on a bundle with several tools: small menu with the tools that have a widget (Android only).
// Single tools behave as before.
@Composable
internal fun BundleWidgetLongPress(state: AppState?, buendel: WerkzeugBuendel, inhalt: @Composable () -> Unit) {
    val vorgaben = remember(buendel) { buendel.tools.mapNotNull { t -> WidgetVorgabe.toolDefault(t.name)?.let { t to it } } }
    if (state == null) { inhalt(); return }
    if (buendel.tools.size == 1) { WidgetLongPress(state, vorgaben.firstOrNull()?.second) { inhalt() }; return }
    if (vorgaben.isEmpty() || !state.widgetAnheftbar) { Column { inhalt() }; return }
    var menue by remember { mutableStateOf(false) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    // The menu is at the pressed spot, not at the left edge of the whole row
    var druck by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var hoehe by remember { mutableStateOf(0) }
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    Box(
        Modifier.onSizeChanged { hoehe = it.height }.longPressForWidget { p ->
            haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            druck = p
            menue = true
        },
    ) {
        Column { inhalt() }
        DropdownMenu(
            expanded = menue, onDismissRequest = { menue = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            offset = with(dichte) { androidx.compose.ui.unit.DpOffset(druck.x.toDp(), (druck.y - hoehe).toDp()) },
        ) {
            Text(
                S.alsWidget, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            vorgaben.forEach { (t, v) ->
                DropdownMenuItem(text = { Text(toolPageTitle(t)) }, onClick = { menue = false; state.pinAsCategoryWidget(v.art, v.einstellung) })
            }
        }
    }
}

// Row without an icon field: icon in a fixed place, next to it name and subline (both wrap), on the right the arrow.
@Composable
internal fun ToolRow(schluessel: String, titel: String, unterzeile: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { ToolIcon(schluessel) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            Text(unterzeile, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// Small group heading.
@Composable
internal fun ToolGroupHeading(titel: String) {
    Text(
        titel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 4.dp),
    )
}
