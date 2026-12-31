package app.tryfolio.ui

import app.tryfolio.AppState
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.plattform.mouseSwipe
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.data.AssetType
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import androidx.compose.ui.layout.layout

// Emblem with the initials as a placeholder for a company logo.
@Composable
fun InstrumentAvatar(
    symbol: String,
    name: String,
    size: Int = 36,
    farbig: Boolean = LogoAnzeige.farbig,
    rund: Boolean = LogoAnzeige.rund,
    beschriftung: String? = null,
    // Icon instead of the letters (industries and topics); null: letters
    bild: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    // Bonds carry their country's flag instead of the initials
    val flaggenLand = remember(symbol) { if (Symbols.isBondSymbol(symbol)) app.tryfolio.engine.Anleihen.parse(symbol)?.aussteller?.land?.takeIf { flagCode(it) != null } else app.tryfolio.engine.IndexLogos.countryOf(symbol)?.takeIf { flagCode(it) != null } }
    // Drawn flag instead of emoji: calm, the same in all Android versions and in the app's style
    if (flaggenLand != null && beschriftung == null) {
        RoundCountryFlag(flaggenLand, size.dp)
        return
    }
    val flagge: String? = null
    // Worldwide indices (MSCI World) have no country: globe symbol instead of the letters
    val welt = remember(symbol) { app.tryfolio.engine.IndexLogos.isWorldwide(symbol) }
    // Commodities (futures contracts, commodity ETCs without a loaded logo): drawn symbol, ingot with element symbol (0.89)
    val rohstoff = remember(symbol, bild, beschriftung) { if (bild == null && beschriftung == null) app.tryfolio.engine.RohstoffSymbol.kindFor(symbol) else null }
    val bildWahl = bild ?: rohstoff?.let { RohstoffBilder.pictureOf(it) } ?: if (beschriftung == null && welt) Icons.Filled.Public else null
    val element = rohstoff?.let { app.tryfolio.engine.RohstoffSymbol.elementSymbol(it) }
    val label = beschriftung ?: flagge ?: remember(symbol, name) { initials(symbol, name) }
    // Black and white: area in text color (black, white in dark mode), letters in page color
    // The palette depends on the design: with the design in the key the circle does not stay in the old tone after a change (919)
    val dunkel = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue < 1.5f }
    val bg = if (farbig) remember(symbol, Kategorie.sepia, rohstoff, dunkel) { rohstoff?.let { Color(app.tryfolio.engine.RohstoffSymbol.colorFor(it, dunkel)) } ?: colorFor(symbol) } else MaterialTheme.colorScheme.onSurface
    val schrift = if (farbig) contentColorOn(bg) else MaterialTheme.colorScheme.surface
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size * app.tryfolio.engine.LogoDarstellung.cornerFraction(rund)).dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (bildWahl != null && element != null) {
            // Ingot: the element symbol is in the background color on the base
            Box(Modifier.size((size * 0.72f).dp), contentAlignment = Alignment.Center) {
                Icon(bildWahl, contentDescription = null, tint = schrift, modifier = Modifier.size((size * 0.72f).dp))
                Text(
                    element, color = bg, fontSize = (size * 0.22f).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.offset(y = (size * 0.72f * 0.1f).dp),
                )
            }
        } else if (bildWahl != null) Icon(bildWahl, contentDescription = null, tint = schrift, modifier = Modifier.size((size * 0.66f).dp))
        else Text(
            label,
            color = schrift,
            fontSize = (size * (if (flagge != null && beschriftung == null) 0.5 else 0.36)).sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

internal fun initials(symbol: String, name: String): String = app.tryfolio.engine.Initialen.von(symbol, name)

// Initials of a list of names without duplicates (see Initialen.eindeutig). The key is the name.
internal fun uniqueInitials(namen: List<String>): Map<String, String> = app.tryfolio.engine.Initialen.makeUnique(namen)

// Color from the common category palette, without green and red.
internal fun colorFor(symbol: String): Color {
    var h = 0
    for (c in symbol) h = h * 31 + c.code
    return Kategorie.colorFor(h)
}

// Metric with a drawn direction triangle in front.
@Composable
fun MetricValue(
    change: Double,
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    colored: Boolean = true,
) {
    ChangeValue(change = change, text = text, modifier = modifier, style = style, colored = colored)
}

// Top spacing of the section titles. A page sets it smaller for the section that begins directly below a
// button row (CloseSection); otherwise the same applies everywhere.
val LocalAbschnittOben = androidx.compose.runtime.compositionLocalOf { 28.dp }

// Heading level (0.81): under an expanded top category (Unternehmen, Hintergrund on the
// security page) the subcategories (Standorte, Geschichte, Insider ...) are in a smaller font so that the level
// is recognizable. It is set via UnterkategorieScope (KernAbschnitt.kt); SectionHeader and KeySectionHeader read it.
val LocalUnterkategorie = androidx.compose.runtime.compositionLocalOf { false }

// Sets the subcategory level for normal Compose blocks (sheets, columns under top categories).
@Composable
fun SubcategoryContent(inhalt: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalUnterkategorie provides true, content = inhalt)
}

// Large heading: title of a top category or a section of the top level; one step smaller below that.
@Composable
fun largeHeadingStyle(): androidx.compose.ui.text.TextStyle =
    if (LocalUnterkategorie.current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge

// Small heading (intermediate header, KeySectionHeader with gross = false): one step smaller still within a subcategory.
@Composable
fun smallHeadingStyle(): androidx.compose.ui.text.TextStyle =
    if (LocalUnterkategorie.current) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall

// Distance between a button row and the title of the section directly below.
val ABSCHNITT_OBEN_NAH = 12.dp

// Distance below a section title directly followed by a subheading; the latter then has no
// top spacing of its own (Zwischenkopf with oben = 0) so that the two spacings do not add up.
val TITEL_VOR_ZWISCHENKOPF = 8.dp

// Content whose section titles move closer to the element above when nah is set. The content stays
// the same on switching, only the spacing changes.
@Composable
fun CloseSection(nah: Boolean, inhalt: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalAbschnittOben provides if (nah) ABSCHNITT_OBEN_NAH else 28.dp, content = inhalt)
}

// Section header; tapping the heading opens the explanation in the sheet behind it.
@Composable
fun SectionHeaderWithInfo(title: String, infoTitel: String, info: String) {
    var offen by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }) {
        SectionHeader(title)
    }
    if (offen) MarketInfoSheet(infoTitel, info) { offen = false }
}

@Composable
fun SectionHeader(
    title: String,
    chevron: Boolean = false,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    unten: Dp = 12.dp,
    // false: no downward arrow if a tap only switches to the next choice (no selection menu)
    trailingPfeil: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp)
            .padding(top = LocalAbschnittOben.current, bottom = unten),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = largeHeadingStyle())
        if (chevron) {
            Spacer(Modifier.width(7.dp))
            ChevronRight(height = PfeilGroesse.KOPF)
        }
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .then(if (onTrailingClick != null) Modifier.textClick(8.dp, onClick = onTrailingClick) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    trailing,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (trailingPfeil) {
                    Spacer(Modifier.width(6.dp))
                    ChevronDown(width = 10.dp)
                }
            }
        }
    }
}

// rightCaption is a small line below the metric. A tap on the metric switches to the next display.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AssetRow(
    symbol: String,
    name: String,
    subtitle: String? = null,
    change: Double? = null,
    changeText: String? = null,
    rightPlain: String? = null,
    showAvatar: Boolean = true,
    subtitleColor: Color? = null,
    subtitleLines: Int = 1,
    // Rank change before the subline: drawn triangle with number (positive: better)
    subtitleRang: Int = 0,
    rightCaption: String? = null,
    // Addition below the row across the full width next to the text edge (parts separated by a dot, no break within a word, the right column
    // takes no width from the name)
    zusatz: String? = null,
    onValueClick: (() -> Unit)? = null,
    state: AppState? = null,
    // Subline in an expanded group (such as stocks of a theme basket): indented to the text edge of the
    // group row, smaller logo and smaller font (0.79)
    eingerueckt: Boolean = false,
    // Divider above the row (from the second row of a section), follows the Trennlinien (dividers) setting (0.80)
    trenner: Boolean = false,
    onClick: () -> Unit,
) {
    // With state: long press opens the menu with watchlist and widget, a tap still opens the security
    var menue by remember { mutableStateOf(false) }
    val nameStil = if (eingerueckt) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall
    val wertStil = if (eingerueckt) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column {
    if (trenner) SeparatorLine()
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onLongClick = if (state != null) ({ haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); menue = true }) else null,
                onClick = onClick,
            )
            .padding(
                start = if (eingerueckt) 70.dp else 20.dp, end = if (onValueClick != null) 10.dp else 20.dp,
                top = if (eingerueckt) 9.dp else 14.dp, bottom = if (zusatz != null) 2.dp else if (eingerueckt) 9.dp else 14.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showAvatar) {
            if (eingerueckt) InstrumentLogo(symbol, name, size = 30) else InstrumentLogo(symbol, name)
            Spacer(Modifier.width(if (eingerueckt) 12.dp else 14.dp))
        }
        Column(Modifier.weight(1f)) {
            // Name on one line, at full size and without ellipsis, overlong names sensibly shortened
            NameText(name, style = nameStil)
            if (!subtitle.isNullOrBlank()) {
                if (subtitleRang != 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    ChangeValue(subtitleRang.toDouble(), kotlin.math.abs(subtitleRang).toString(), style = MaterialTheme.typography.bodySmall, triangleWidth = 8.dp, nullAusText = false)
                    Spacer(Modifier.width(8.dp))
                    DotSeparatedText(subtitle, color = subtitleColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
                } else DotSeparatedText(subtitle, color = subtitleColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (menue && state != null) StockMenu(state, symbol, true) { menue = false }
        Spacer(Modifier.width(10.dp))
        // With a subline the tap area belongs around both lines so that value and date are level with name and price.
        // It then gets no padding above and below, otherwise the row becomes taller than without a date (5.98).
        val mitUnterzeile = rightCaption != null
        val valueModifier = if (onValueClick != null)
            Modifier.textClick(10.dp, voll = mitUnterzeile, onClick = onValueClick)
                .padding(horizontal = 10.dp, vertical = if (mitUnterzeile) 0.dp else 8.dp)
        else Modifier
        Column(if (mitUnterzeile) valueModifier else Modifier, horizontalAlignment = Alignment.End) {
            val m = if (mitUnterzeile) Modifier else valueModifier
            when {
                changeText != null && change != null -> MetricValue(change, changeText, modifier = m, style = wertStil)
                rightPlain != null -> Text(rightPlain, style = wertStil, modifier = m)
            }
            if (rightCaption != null) {
                Text(
                    rightCaption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
    if (zusatz != null) DotSeparatedText(
        zusatz,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(
            start = (if (eingerueckt) 70 else 20).dp + (if (!showAvatar) 0.dp else if (eingerueckt) 42.dp else 50.dp),
            end = 20.dp, bottom = if (eingerueckt) 9.dp else 14.dp,
        ),
    )
    }
}

// Menu after long press on a security: toggle watchlist, create single-security widget (only where widgets exist).
@Composable
fun StockMenu(state: AppState, symbol: String, offen: Boolean, zu: () -> Unit) {
    androidx.compose.material3.DropdownMenu(
        expanded = offen, onDismissRequest = zu, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        DropdownMenuItem(
            text = { Text(if (state.mehrereWatchlisten) S.wllWaehlen else if (state.isWatched(symbol)) S.removeFromWatchlist else S.addToWatchlist) },
            onClick = { zu(); state.tapWatch(symbol) },
        )
        if (state.widgetAnheftbar) DropdownMenuItem(
            text = { Text(S.alsWidget) },
            onClick = { zu(); state.pinAsWidget(symbol) },
        )
    }
}

// Menu after long press on a category (tile on the home page, tab in Maerkte): create a widget for it. Same
// operation as for a security (StockMenu); art from WidgetKarten.ANLEGBAR.
@Composable
fun CategoryMenu(
    state: AppState, art: String, offen: Boolean, einstellung: Map<String, String> = emptyMap(),
    versatz: androidx.compose.ui.unit.DpOffset = androidx.compose.ui.unit.DpOffset(0.dp, 0.dp), zu: () -> Unit,
) {
    androidx.compose.material3.DropdownMenu(
        expanded = offen, onDismissRequest = zu, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, offset = versatz,
    ) {
        DropdownMenuItem(
            text = { Text(S.alsWidget) },
            onClick = { zu(); state.pinAsCategoryWidget(art, einstellung) },
        )
    }
}

// Menu for a widget preset (WidgetVorgabe): kind together with the preset of the place that was pressed.
@Composable
fun CategoryMenu(
    state: AppState, vorgabe: app.tryfolio.data.WidgetVorgabe.Vorgabe, offen: Boolean,
    versatz: androidx.compose.ui.unit.DpOffset = androidx.compose.ui.unit.DpOffset(0.dp, 0.dp), zu: () -> Unit,
) = CategoryMenu(state, vorgabe.art, offen, vorgabe.einstellung, versatz, zu)

// Long press on an area (heading, section, row without its own tap) creates the matching widget (Android only).
// Without widget support or without a preset the area stays as it is.
@Composable
fun WidgetLongPress(
    state: AppState, vorgabe: app.tryfolio.data.WidgetVorgabe.Vorgabe?, modifier: Modifier = Modifier, inhalt: @Composable () -> Unit,
) {
    // Column: content made of several parts (header with arrow and title) is stacked vertically instead of overlapping
    if (vorgabe == null || !state.widgetAnheftbar) { Column(modifier) { inhalt() }; return }
    var menue by remember { mutableStateOf(false) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    // The menu is at the pressed spot, not at the left edge of the whole row
    var druck by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var hoehe by remember { mutableStateOf(0) }
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    Box(
        modifier.onSizeChanged { hoehe = it.height }.longPressForWidget { p ->
            haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            druck = p
            menue = true
        },
    ) {
        Column { inhalt() }
        CategoryMenu(
            state, vorgabe, menue,
            with(dichte) { androidx.compose.ui.unit.DpOffset(druck.x.toDp(), (druck.y - hoehe).toDp()) },
        ) { menue = false }
    }
}

// Detects a long press already in the first pass of the pointer events, so also over children with their own tap (pills,
// rows). Short taps and swipes pass to the child untouched; only after the long press are the remaining events
// of the gesture consumed so that the child does not additionally register a tap.
fun Modifier.longPressForWidget(onLong: (androidx.compose.ui.geometry.Offset) -> Unit): Modifier = pointerInput(Unit) {
    while (true) {
        awaitPointerEventScope {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val lang = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var abgebrochen = false
                while (!abgebrochen) {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull { change -> change.id == down.id }
                    if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) abgebrochen = true
                }
                false
            }
            if (lang == null) {
                onLong(down.position)
                do {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    ev.changes.forEach { change -> change.consume() }
                } while (ev.changes.any { change -> change.pressed })
            }
        }
    }
}

// Long press on tabs of a bar: one state for haptics and the menu of the pressed tab. langDruecken and
// menue go to TrackingTabs; vorgabe delivers the preset per tab (null: no widget).
class ReiterWidgetMenue(
    val state: AppState, private val haptik: androidx.compose.ui.hapticfeedback.HapticFeedback,
    private val vorgabe: (Int) -> app.tryfolio.data.WidgetVorgabe.Vorgabe?,
) {
    var offen by mutableStateOf<Int?>(null)

    // For TrackingTabs.langDruecken: only on Android and only for tabs with a preset.
    val langDruecken: ((Int) -> Unit)?
        get() = if (!state.widgetAnheftbar) null else { i ->
            if (vorgabe(i) != null) { haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); offen = i }
        }

    // For TrackingTabs.menue.
    @Composable
    fun openTabMenu(i: Int) {
        val v = vorgabe(i) ?: return
        CategoryMenu(state, v, offen == i) { offen = null }
    }
}

@Composable
fun rememberTabWidgetMenu(state: AppState, vorgabe: (Int) -> app.tryfolio.data.WidgetVorgabe.Vorgabe?): ReiterWidgetMenue {
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    val aktuell = androidx.compose.runtime.rememberUpdatedState(vorgabe)
    return remember(state, haptik) { ReiterWidgetMenue(state, haptik) { aktuell.value(it) } }
}

// Row with label and value, optionally tappable, for example to copy the ISIN. If both fit side by side, they are
// on one line. Otherwise the whole value moves right-aligned below the label instead of sharing the width with it
// and wrapping in the middle of the amount (5.94). Only a value that alone is wider than the row wraps at
// spaces; number and unit are held together by the non-breaking space.
@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color? = null, onClick: (() -> Unit)? = null, hint: String? = null, titel: Boolean = false) {
    val rohLabel = label
    @Suppress("NAME_SHADOWING") val label = remember(label) { KlammerUmbruch.rowsForDisplay(label) }
    val stil = MaterialTheme.typography.bodyMedium
    // [R26] titel: the label is the title of the row (white, semibold), the note the secondary detail (grey, at most two lines)
    val labelStil = if (titel) stil.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else stil
    val labelFarbe = if (titel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val abstand = with(dichte) { 12.dp.roundToPx() }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        val breite = constraints.maxWidth
        val (art, wertPasst, labelText) = remember(label, value, breite, stil, labelStil) {
            // [scrolling] Widths memoized per text and font (TextBreiten in Einzeilig.kt): when the row comes back into view while scrolling, it is not measured again
            fun w(t: String, s: androidx.compose.ui.text.TextStyle = stil) = TextBreiten.breadthOf(messer, t, s, dichte)
            val wert = w(value)
            // Longest indivisible word (non-breaking spaces and parenthesized groups count as one word). If it is wider than the
            // whole row, the parenthesized group stays unbound so that wrapping between words is possible.
            fun wordFor(t: String) = t.split(' ').maxOf { w(it, labelStil) }
            var text = label
            var laengstes = wordFor(label)
            if (laengstes > breite && rohLabel != label) { text = rohLabel; laengstes = wordFor(rohLabel) }
            Triple(app.tryfolio.engine.ZeilenLayout.kindFor(w(text, labelStil), wert, breite, abstand, laengstes), wert <= breite, text)
        }
        // If the label wraps, the value is on the right level with its first line
        val nebeneinander = art != app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER
        val wertText = @Composable { m: Modifier ->
            Text(
                value,
                style = stil,
                color = valueColor ?: MaterialTheme.colorScheme.onSurface,
                // A sentence that does not fit on one line is left-aligned below the label like body text
                // Likewise a sentence of at least four words without digits, even if it fits on one line
                textAlign = if (art == app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER &&
                    (!wertPasst || (value.count { it == ' ' } >= 3 && value.none { it.isDigit() }))
                ) TextAlign.Start else TextAlign.End,
                softWrap = !wertPasst,
                maxLines = if (wertPasst) 1 else Int.MAX_VALUE,
                modifier = m,
            )
        }
        if (nebeneinander) {
            Row(verticalAlignment = if (art == app.tryfolio.engine.ZeilenLayout.Art.NEBEN) Alignment.CenterVertically else Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(labelText, style = labelStil, color = labelFarbe)
                    if (hint != null) DotSeparatedText(hint, maxZeilen = if (titel) 2 else Int.MAX_VALUE)
                }
                Spacer(Modifier.width(12.dp))
                wertText(Modifier)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Text(labelText, style = labelStil, color = labelFarbe)
                if (hint != null) DotSeparatedText(hint, maxZeilen = if (titel) 2 else Int.MAX_VALUE)
                wertText(Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
    }
}

// Tile in the quick access row below the chart.
@Composable
fun QuickTile(title: String, value: String?, plus: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier
            // Longer titles make the tile wider instead of taller
            .widthIn(min = 150.dp)
            .clip(RoundedCornerShape(Radius.tile))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        if (plus) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                PlusGlyph(size = 14.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 2.dp)
            }
        } else {
            // Same height as the plus button so that all tiles of the row are equally tall
            Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) {
                Text(value.orEmpty(), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

// Tile in the grid of the home page: title left, on the right the number or a plus for empty lists.
// With state and widget (kind from WidgetKarten.ANLEGBAR) a long press offers the widget for the tile (Android only).
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CompactTile(
    title: String, value: String?, plus: Boolean = false, modifier: Modifier = Modifier,
    state: AppState? = null, widget: String? = null, onClick: () -> Unit,
) {
    var menue by remember { mutableStateOf(false) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    val mitWidget = state != null && widget != null && state.widgetAnheftbar
    Row(
        modifier
            .clip(RoundedCornerShape(Radius.tile))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(
                onLongClick = if (mitWidget) ({ haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); menue = true }) else null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mitWidget && state != null && widget != null) CategoryMenu(state, widget, menue) { menue = false }
        Beschriftung(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        when {
            plus -> Box(Modifier.padding(start = 6.dp)) { PlusGlyph(size = 14.dp, color = MaterialTheme.colorScheme.onSurfaceVariant, stroke = 2.dp) }
            !value.isNullOrBlank() -> Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

// The position is read only at the first composition and not observed. Otherwise updating it while scrolling
// would trigger a recomposition of the whole page per frame.
@Composable
fun rememberListScrolledPast(index: () -> Int, versatz: () -> Int): androidx.compose.foundation.lazy.LazyListState =
    androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { androidx.compose.foundation.lazy.LazyListState(index(), versatz()) }
    }

@Composable
fun EmptyHint(text: String, aktion: Pair<String, () -> Unit>? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (aktion != null) Spacer(Modifier.height(12.dp))
        if (aktion != null) FilterPill(aktion.first, onClick = aktion.second)
    }
}

fun typeLabel(type: AssetType): String = S.typeLabel(type)

fun displayName(symbol: String, fallback: String = ""): String =
    Symbols.find(symbol)?.name ?: fallback.ifBlank { symbol }

// Metrics page by page, horizontally swipeable: every swipe snaps to the next column, dots
// below show the page. Empty entries are dropped so that no gaps arise. A tap on a metric
// explains it in simple words (S.metricExplanation); aktion provides an additional
// button in the window for individual rows (such as „ISIN kopieren“). Rows without an explanation call onRowClick directly.
@Composable
fun StatPages(
    pages: List<List<Pair<String, String>>>,
    onRowClick: ((String) -> Unit)? = null,
    aktion: (String) -> Pair<String, () -> Unit>? = { null },
    // Rows with an explanation carry a visible info icon after the label
    infoSymbol: Boolean = false,
) {
    val filled = pages.filter { it.isNotEmpty() }
    if (filled.isEmpty()) return
    var offen by remember { mutableStateOf<Pair<String, String>?>(null) }
    // Explanation of the row: the fixed explanation of the metric, plus the addition for exactly this value (calculation path of an estimate)
    fun explanationOf(label: String, wert: String): String? {
        val basis = KennzahlHinweise.fallbackFor(label, wert) ?: S.metricExplanation(label)
        val zusatz = KennzahlHinweise.extrasOf(label, wert)
        return if (basis != null && zusatz != null) basis + "\n\n" + zusatz else basis ?: zusatz
    }
    fun onMetricTap(label: String, wert: String) {
        if (explanationOf(label, wert) != null) offen = label to wert else onRowClick?.invoke(label)
    }
    val klickbar = onRowClick != null || filled.flatten().any { explanationOf(it.first, it.second) != null }
    val pager = androidx.compose.foundation.pager.rememberPagerState { filled.size }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Somewhat narrower than the screen so that the next page peeks out
            val pageWidth = if (filled.size > 1) maxWidth - 36.dp else maxWidth
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                pageSize = androidx.compose.foundation.pager.PageSize.Fixed(pageWidth),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().mouseSwipe(pager),
            ) { i ->
                Column(Modifier.width(pageWidth)) {
                    filled[i].forEach { (label, value) ->
                        val unter = KennzahlHinweise.unter(label, value)
                        if (infoSymbol && explanationOf(label, value) != null) InfoMetricRow(label, value, unter) { onMetricTap(label, value) }
                        else KeyValueRow(label, value, onClick = if (klickbar) ({ onMetricTap(label, value) }) else null, hint = unter)
                    }
                }
            }
        }
        if (filled.size > 1) {
            // Dots for the pages, the current one strong
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.Center) {
                repeat(filled.size) { i ->
                    Box(
                        Modifier.padding(horizontal = 3.dp).size(6.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (i == pager.currentPage) MaterialTheme.colorScheme.onSurface else LocalSignal.current.rand),
                    )
                }
            }
        }
    }
    offen?.let { (label, wert) ->
        val extra = aktion(label)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { offen = null },
            title = { Text(label) },
            text = { BulletText(explanationOf(label, wert).orEmpty(), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { offen = null }) { Text(S.ok) } },
            dismissButton = extra?.let { (text, tun) -> { TextButton(onClick = { tun(); offen = null }) { Text(text) } } },
        )
    }
}

// Metric row with info icon after the label: the label wraps, the value stays on one line on the right.
@Composable
private fun InfoMetricRow(label: String, value: String, unter: String? = null, onClick: () -> Unit) {
    val stil = MaterialTheme.typography.bodyMedium
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (unter != null) Text(unter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(value, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
}

fun statPages(rows: List<Pair<String, String>?>, perPage: Int = 4): List<List<Pair<String, String>>> =
    rows.filterNotNull().chunked(perPage)

// Uniform style of the selection chips (Chip, BpsRow, SegmentRow, FilterPill, filters in Entdecken, periods of
// the statistics): active filled, otherwise on surfaceContainerHigh, at least 48 dp high so that they are easy to tap.
@Composable
fun selectionChipBackground(active: Boolean, fill: Color = MaterialTheme.colorScheme.onSurface): Color =
    if (active) fill else MaterialTheme.colorScheme.surfaceContainerHigh

// Text matching the area: on the filled base color the page color, on own colors black or white.
@Composable
fun selectionChipTextColor(active: Boolean, fill: Color = MaterialTheme.colorScheme.onSurface): Color = when {
    !active -> MaterialTheme.colorScheme.onSurface
    fill == MaterialTheme.colorScheme.onSurface -> MaterialTheme.colorScheme.surface
    else -> contentColorOn(fill)
}

@Composable
fun Modifier.selectionChip(
    active: Boolean,
    fill: Color = MaterialTheme.colorScheme.onSurface,
    horizontal: androidx.compose.ui.unit.Dp = 16.dp,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = this
    .heightIn(min = 48.dp)
    .clip(RoundedCornerShape(Radius.chip))
    .background(selectionChipBackground(active, fill))
    .clickable(role = role, onClick = onClick)
    .padding(horizontal = horizontal, vertical = 10.dp)

@Composable
fun Chip(label: String, active: Boolean, accent: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Box(Modifier.selectionChip(active, accent, onClick = onClick), contentAlignment = Alignment.Center) {
        // Selection pill stays on one line, a line break would look wrong
        Text(label, style = MaterialTheme.typography.labelLarge, color = selectionChipTextColor(active, accent), maxLines = 1, softWrap = false)
    }
}

@Composable
fun NavRow(title: String, subtitle: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle.isNotBlank()) DotSeparatedText(subtitle, modifier = Modifier.padding(end = 56.dp))
        }
        ChevronRight()
    }
}

// Row as a switch: tapping toggles, screen readers read text, switch role and state from the row.
internal fun Modifier.androidx_toggleable(an: Boolean, onChange: (Boolean) -> Unit): Modifier =
    this.then(Modifier.toggleable(value = an, role = Role.Switch, onValueChange = onChange))

// Own colors: with the scheme's default colors thumb, track and border in the off state would be
// equally grey and the thumb invisible.
@Composable
fun ToggleRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().androidx_toggleable(checked, onChange).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize(),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

// Row of selection pills: each pill slides into the next line as a whole, none is cut off at the edge (round 10a)
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(modifier: Modifier = Modifier, vertical: androidx.compose.ui.unit.Dp = 4.dp, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = vertical),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BpsRow(options: List<Int>, current: Int, suffix: String = "", labels: List<String>? = null, onPick: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, v ->
            val active = current == v
            Box(Modifier.selectionChip(active) { onPick(v) }, contentAlignment = Alignment.Center) {
                Text(labels?.getOrNull(i) ?: "$v$suffix", style = MaterialTheme.typography.labelLarge, color = selectionChipTextColor(active))
            }
        }
    }
}

@Composable
fun SegmentRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    // With a large system font the parts slide into fewer columns, a word never breaks in the middle
    AdaptiveGrid(options.size, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), abstandX = 8.dp, abstandY = 8.dp) {
        options.forEachIndexed { i, label ->
            val active = i == selected
            // Narrow padding so that three or four parts fit side by side
            Box(
                Modifier.selectionChip(active, horizontal = 8.dp) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = selectionChipTextColor(active), textAlign = TextAlign.Center)
            }
        }
    }
}

// Source attribution below cards and lists, uniform for the whole app (0.68): small grey line „Quelle · Nasdaq“,
// tappable with a small arrow at the end; the link opens via LocalUriHandler, i.e. in the app's viewer (AppLinks).
@Composable
fun SourceLine(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.then(if (onClick != null) Modifier.textClick(20.dp, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(sourcesText(text), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f, fill = false))
        if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            ChevronRight(color = grau.copy(alpha = 0.7f))
        }
    }
}

// „Quelle: Nasdaq“ becomes „Quelle · Nasdaq“: a single word before the first colon (up to 12 characters) counts as a
// label. Other text stays as it is.
fun sourcesText(text: String): String {
    val i = text.indexOf(": ")
    if (i <= 0 || i > 12) return text
    val wort = text.substring(0, i)
    if (wort.any { it.isWhitespace() || it.isDigit() }) return text
    return wort + PUNKT + text.substring(i + 2)
}

// Separator between short details in subtitles and second lines.
const val PUNKT = "  "

// Short details with two spaces (PUNKT) in between. Wrapping happens only between the parts so that no detail is torn apart mid-word or
// between number and unit; the separator is dropped at the end of a line. A part that alone is wider than
// the line wraps within itself. maxZeilen limits the lines, what no longer fits is dropped. The parts come as a list, nothing
// is split here: free text such as names is its own part and may contain double spaces.
@Composable
fun DotSeparatedRow(
    teile: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxZeilen: Int = Int.MAX_VALUE,
    flaeche: Color = areaOf(),
) {
    val liste = teile.filter { it.isNotBlank() }.map { KlammerUmbruch.rowsForDisplay(it) }
    if (liste.isEmpty()) return
    if (liste.size == 1) {
        Text(liste[0], modifier = modifier, style = style, color = color)
        return
    }
    androidx.compose.ui.layout.Layout(
        content = {
            liste.forEach { Text(it, style = style, color = color) }
            repeat(liste.size - 1) { Text(PUNKT, style = style, color = color, maxLines = 1, softWrap = false) }
        },
        modifier = modifier,
    ) { messbar, c ->
        val breite = c.maxWidth
        val frei = c.copy(minWidth = 0, minHeight = 0)
        val teil = messbar.take(liste.size).map { it.measure(frei) }
        val punkt = messbar.drop(liste.size).map { it.measure(frei) }
        // Form lines: per line the indices of the parts
        val zeilen = ArrayList<MutableList<Int>>()
        var x = 0
        teil.forEachIndexed { i, p ->
            val mitPunkt = x + (punkt.getOrNull(i - 1)?.width ?: 0) + p.width
            if (zeilen.isEmpty() || (breite != androidx.compose.ui.unit.Constraints.Infinity && mitPunkt > breite)) {
                zeilen += mutableListOf(i); x = p.width
            } else {
                zeilen.last() += i; x = mitPunkt
            }
        }
        val sichtbar = zeilen.take(maxZeilen.coerceAtLeast(1))
        val hoehen = sichtbar.map { z -> z.maxOf { teil[it].height } }
        val weite = sichtbar.maxOf { z -> z.sumOf { teil[it].width } + z.drop(1).sumOf { punkt[it - 1].width } }
        val w = if (breite == androidx.compose.ui.unit.Constraints.Infinity) weite else weite.coerceIn(c.minWidth, breite)
        layout(w, hoehen.sum().coerceAtLeast(c.minHeight)) {
            var y = 0
            sichtbar.forEachIndexed { zi, z ->
                var px = 0
                z.forEachIndexed { k, i ->
                    if (k > 0) { punkt[i - 1].placeRelative(px, y); px += punkt[i - 1].width }
                    teil[i].placeRelative(px, y); px += teil[i].width
                }
                y += hoehen[zi]
            }
        }
    }
}

// A subtitle whose parts are joined with PUNKT (two spaces), as DotSeparatedRow. It is split at every
// double space: clean names and other free text beforehand with KlammerUmbruch.singleSpaced or pass the parts as a list
// to DotSeparatedRow.
@Composable
fun DotSeparatedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxZeilen: Int = Int.MAX_VALUE,
    flaeche: Color = areaOf(),
) = DotSeparatedRow(remember(text) { text.split(PUNKT) }, modifier, style, color, maxZeilen, flaeche)

// Click area of a text button: 10 dp wider on each side than the text, the confirmation is the rounded field
// from Tippflaeche.kt. In the layout the button occupies only the width of the text, the area protrudes sideways.
internal fun Modifier.textButton(vertikal: Dp = 6.dp, onClick: () -> Unit): Modifier = this
    .layout { messbar, grenzen ->
        val rand = TEXTKNOPF_RAND.roundToPx()
        val weit = if (grenzen.hasBoundedWidth) grenzen.copy(maxWidth = grenzen.maxWidth + 2 * rand) else grenzen
        val p = messbar.measure(weit)
        layout((p.width - 2 * rand).coerceAtLeast(0), p.height) { p.place(-rand, 0) }
    }
    .textClick(TEXTKNOPF_RAND, role = Role.Button, onClick = onClick).padding(horizontal = TEXTKNOPF_RAND, vertical = vertikal)

private val TEXTKNOPF_RAND = 10.dp

// Subheading within a section (below SectionHeader), one step smaller within subcategories.
@Composable
fun IntermediateHeading(text: String, modifier: Modifier = Modifier, oben: Dp = 12.dp) {
    Text(text, style = smallHeadingStyle(), modifier = modifier.padding(start = 20.dp, end = 20.dp, top = oben, bottom = 4.dp))
}

// Traffic light sign as its own shape (5.94) so that the level is recognizable without color and without looking it up: green circle with
// check mark (good), yellow warning triangle with exclamation mark (caution), red circle with cross (critical), grey circle with i
// (note). Drawn instead of as a text character so that it stays sharp even when small.
@Composable
fun TrafficLightDot(zeichen: String, farbe: Color, modifier: Modifier = Modifier) {
    val groesse = AMPEL_GROESSE
    val strich = contentColorOn(farbe)
    val beschreibung = when (zeichen) {
        AmpelZeichen.GUT -> S.ampelGut; AmpelZeichen.ACHTUNG -> S.ampelAchtung; AmpelZeichen.KRITISCH -> S.ampelKritisch; else -> S.ampelHinweis
    }
    androidx.compose.foundation.Canvas(modifier.size(groesse).semantics { contentDescription = beschreibung }) {
        val w = size.width
        val d = w * 0.12f
        val stift = androidx.compose.ui.graphics.drawscope.Stroke(width = d, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(w * x, w * y)
        when (zeichen) {
            AmpelZeichen.ACHTUNG -> {
                // Warning triangle with rounded corners
                val dreieck = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.5f, w * 0.07f); lineTo(w * 0.97f, w * 0.9f); lineTo(w * 0.03f, w * 0.9f); close() }
                drawPath(dreieck, farbe)
                drawPath(dreieck, farbe, style = androidx.compose.ui.graphics.drawscope.Stroke(width = d, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawLine(strich, p(0.5f, 0.38f), p(0.5f, 0.6f), strokeWidth = d, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(strich, radius = d * 0.62f, center = p(0.5f, 0.76f))
            }
            AmpelZeichen.GUT -> {
                drawCircle(farbe)
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.28f, w * 0.52f); lineTo(w * 0.44f, w * 0.68f); lineTo(w * 0.73f, w * 0.36f) }, strich, style = stift)
            }
            AmpelZeichen.KRITISCH -> {
                drawCircle(farbe)
                drawLine(strich, p(0.33f, 0.33f), p(0.67f, 0.67f), strokeWidth = d, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(strich, p(0.67f, 0.33f), p(0.33f, 0.67f), strokeWidth = d, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            else -> {
                // Neutral: circle with a horizontal line (no i, no judgment)
                drawCircle(farbe)
                drawLine(strich, p(0.3f, 0.5f), p(0.7f, 0.5f), strokeWidth = d * 1.2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

// Keys of the traffic light levels; TrafficLightDot draws check mark, warning triangle, cross and line for them. There is no text character for it.
object AmpelZeichen {
    const val GUT = "gut"
    const val ACHTUNG = "achtung"
    const val KRITISCH = "kritisch"
    const val HINWEIS = "hinweis"
}

// A traffic light sign is the same size everywhere.
val AMPEL_GROESSE = 18.dp

// Subscription ratio in the usual notation: 10 warrants per underlying gives 0,1.
fun ratioText(ratio: Double): String =
    if (ratio <= 0) "–" else Fmt.num(1.0 / ratio, 3).trimEnd('0').trimEnd(Fmt.decimalSep)

@Composable
fun OptionRow(title: String, subtitle: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle.isNotBlank()) DotSeparatedText(subtitle)
        }
        if (selected) CheckMark(size = 17.dp)
    }
}

@Composable
fun ActionLine(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!danger) ChevronRight()
    }
}

@Composable
fun ActionLineWide(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!danger) ChevronRight()
    }
}

@Composable
@Suppress("ModifierParameter") // handle applies only to the header line with the arrow, not to the whole header
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    handle: Modifier = Modifier,
) {
    // handle makes the header line the grip by which the page can be swiped away downwards
    Row(Modifier.fillMaxWidth().then(handle).padding(start = 8.dp, top = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
    Text(title, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp), style = MaterialTheme.typography.headlineLarge)
    if (subtitle != null) {
        DotSeparatedText(subtitle, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}

// Tapping the amount switches the display between euros and US dollars.
fun Modifier.currencySwitch(state: AppState): Modifier = this
    .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = S.switchCurrency) { state.toggleCurrency() }

// Tapping the amount with its own action, on the security page euro, dollar and home currency.
fun Modifier.currencySwitch(onClick: () -> Unit): Modifier = this
    .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = S.switchCurrency, onClick = onClick)

// Catches horizontal swipes that an inner area leaves over at the edge so that a swipe page above does not
// page further (families in the strategy lab, wide Sankey diagram in the financials).
internal val WischenBehalten = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(
        consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
    ) = androidx.compose.ui.geometry.Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) =
        androidx.compose.ui.unit.Velocity(available.x, 0f)
}

// Like WischenBehalten for horizontally scrolling rows (tabs, chips, tiles): what the row leaves over at the edge
// stays with it, otherwise a swipe page behind moves along as soon as the row is at the end. If the row fits entirely
// on screen, the swipe goes to the page as before.
class ZeileBehaelt(private val state: androidx.compose.foundation.ScrollState) : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(
        consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
    ) = if (state.maxValue > 0) androidx.compose.ui.geometry.Offset(available.x, 0f) else androidx.compose.ui.geometry.Offset.Zero

    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) =
        if (state.maxValue > 0) androidx.compose.ui.unit.Velocity(available.x, 0f) else androidx.compose.ui.unit.Velocity.Zero
}

// Addition to the explanation of a metric row that belongs only to a specific value (calculation path of the estimated P/E, origin of
// supplemented values). The page of a security sets it at composition; it applies to rows with exactly this label and this value.
internal object KennzahlHinweise {
    private val texte = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun keyOf(label: String, wert: String) = label + "|" + wert

    fun setTo(label: String, wert: String, text: String) {
        if (texte.size > 40) texte.clear()
        texte[keyOf(label, wert)] = text
    }

    fun extrasOf(label: String, wert: String): String? = texte[keyOf(label, wert)]

    // Explanation that replaces the metric's fixed one (ETF: dividend yield, crypto: market capitalization, volume, venue)
    private val ersatz = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun replaceInfoRow(label: String, wert: String, text: String) {
        if (ersatz.size > 40) ersatz.clear()
        ersatz[keyOf(label, wert)] = text
    }

    fun fallbackFor(label: String, wert: String): String? = ersatz[keyOf(label, wert)]

    // Short note below the label of a metric row (share count: only one share class counted); applies to exactly this label and this value
    private val unterText = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun setRowSubtitle(label: String, wert: String, text: String) {
        if (unterText.size > 40) unterText.clear()
        unterText[keyOf(label, wert)] = text
    }

    fun unter(label: String, wert: String): String? = unterText[keyOf(label, wert)]
}

// Horizontal swiping changes the month of a calendar: to the left the next, to the right the previous one (round 10a)
fun Modifier.swipeMonths(vor: (() -> Unit)?, zurueck: (() -> Unit)?): Modifier =
    this.pointerInput(vor == null, zurueck == null) {
        var summe = 0f
        detectHorizontalDragGestures(
            onDragStart = { summe = 0f },
            onDragEnd = { if (summe < -MONAT_SCHWELLE) vor?.invoke() else if (summe > MONAT_SCHWELLE) zurueck?.invoke(); summe = 0f },
            onDragCancel = { summe = 0f },
        ) { _, dx -> summe += dx }
    }

private const val MONAT_SCHWELLE = 90f
