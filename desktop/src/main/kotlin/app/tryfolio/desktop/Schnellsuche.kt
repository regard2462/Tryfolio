package app.tryfolio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Symbols
import app.tryfolio.ui.AKTIENFINDER_ROUTE
import app.tryfolio.ui.MAERKTE_ROUTE
import app.tryfolio.ui.PROFIL_ERWEITERT
import app.tryfolio.ui.Radius

internal data class BefehlEintrag(
    val titel: String,
    val untertitel: String,
    val route: String,
    val kategorie: String,
    val suchworte: String = "",
)

// Kompakte Desktop-Schnellsuche (Strg+K / Cmd+K) fuer Wertpapiere und App-Bereiche.
@Composable
internal fun DesktopSchnellsuche(
    state: AppState,
    onClose: () -> Unit,
) {
    val deutsch = I18n.lang == Lang.DE
    val account by state.account.collectAsState()
    var eingabe by remember { mutableStateOf("") }
    var aktivIndex by remember { mutableIntStateOf(0) }
    val fokus = remember { FocusRequester() }

    val bereiche = remember(deutsch) {
        val bereichKat = if (deutsch) "Bereich" else "Section"
        listOf(
            BefehlEintrag(
                if (deutsch) "Depot" else "Portfolio",
                if (deutsch) "Startseite und Bestände" else "Home and holdings",
                "depot",
                bereichKat,
                "depot portfolio start home kasse cash",
            ),
            BefehlEintrag(
                if (deutsch) "Märkte" else "Markets",
                if (deutsch) "Indizes, Trends und Weltlage" else "Indices, trends and macro",
                MAERKTE_ROUTE,
                bereichKat,
                "maerkte märkte markets indizes globus",
            ),
            BefehlEintrag(
                if (deutsch) "Aktienfinder" else "Stock Finder",
                if (deutsch) "Bewertung, Filter und Quadrant" else "Valuation, filters and quadrant",
                AKTIENFINDER_ROUTE,
                bereichKat,
                "aktienfinder screener finder quadrant radar",
            ),
            BefehlEintrag(
                if (deutsch) "Nachrichten" else "News",
                if (deutsch) "Schlagzeilen und eigene Feeds" else "Headlines and custom feeds",
                "news",
                bereichKat,
                "nachrichten news schlagzeilen feeds",
            ),
            BefehlEintrag(
                if (deutsch) "Einstellungen" else "Settings",
                if (deutsch) "Profil, Währung, Handel und Konto" else "Profile, currency, trading and account",
                PROFIL_ERWEITERT,
                bereichKat,
                "einstellungen settings profil konto zinsen",
            ),
            BefehlEintrag(
                if (deutsch) "Steuern" else "Taxes",
                if (deutsch) "Freibetrag, Töpfe und Kostenbasis" else "Allowance, loss pots and cost basis",
                "tax",
                bereichKat,
                "steuern tax fifo lifo hifo kostenbasis freistellungsauftrag",
            ),
            BefehlEintrag(
                if (deutsch) "Depot-Import" else "Import Portfolio",
                if (deutsch) "CSV, Broker-PDF oder Sicherung" else "CSV, broker PDF or backup",
                "import",
                bereichKat,
                "import pdf csv broker depot uebernehmen",
            ),
            BefehlEintrag(
                if (deutsch) "Analyse" else "Analytics",
                if (deutsch) "Werkzeuge und Auswertungen" else "Tools and analytics",
                "analytics",
                bereichKat,
                "analyse analytics werkzeuge tools performance",
            ),
        )
    }

    val treffer = remember(eingabe, bereiche, account.positions, deutsch) {
        val q = eingabe.trim().lowercase()
        val bereichTreffer = if (q.isEmpty()) bereiche
        else bereiche.filter { b ->
            q in b.titel.lowercase() || q in b.untertitel.lowercase() || q in b.suchworte
        }

        val depotKat = if (deutsch) "Im Depot" else "In depot"
        val wertKat = if (deutsch) "Wertpapier" else "Security"

        val depotTreffer = if (q.isEmpty()) {
            account.positions.filter { it.derivative == null }.take(4).map { p ->
                BefehlEintrag(p.name, p.symbol, "instrument/${p.symbol}", depotKat)
            }
        } else {
            account.positions.filter { p ->
                p.derivative == null && (q in p.symbol.lowercase() || q in p.name.lowercase())
            }.take(6).map { p ->
                BefehlEintrag(p.name, p.symbol, "instrument/${p.symbol}", depotKat)
            }
        }

        val schon = depotTreffer.map { it.route }.toSet()
        val katalogTreffer = if (q.length >= 1) {
            Symbols.search(eingabe.trim())
                .filter { "instrument/${it.symbol}" !in schon }
                .take(10)
                .map { inst ->
                    BefehlEintrag(inst.name, inst.symbol, "instrument/${inst.symbol}", wertKat)
                }
        } else {
            emptyList()
        }

        depotTreffer + bereichTreffer + katalogTreffer
    }

    LaunchedEffect(Unit) { fokus.requestFocus() }
    LaunchedEffect(treffer.size) {
        if (aktivIndex >= treffer.size) aktivIndex = (treffer.size - 1).coerceAtLeast(0)
    }

    fun ausfuehren(eintrag: BefehlEintrag) {
        onClose()
        state.springeDirekt(eintrag.route)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onClose() }
            .padding(horizontal = 18.dp, vertical = 48.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                // Klick-Senke: Klicks auf die Box erreichen den Hintergrund nicht und schliessen die Suche nicht
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Escape -> { onClose(); true }
                        Key.DirectionDown -> {
                            if (treffer.isNotEmpty()) aktivIndex = (aktivIndex + 1) % treffer.size
                            true
                        }
                        Key.DirectionUp -> {
                            if (treffer.isNotEmpty()) aktivIndex = (aktivIndex - 1 + treffer.size) % treffer.size
                            true
                        }
                        Key.Enter -> {
                            treffer.getOrNull(aktivIndex)?.let { ausfuehren(it) }
                            true
                        }
                        else -> false
                    }
                },
            shape = RoundedCornerShape(Radius.card),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (eingabe.isEmpty()) {
                            Text(
                                app.tryfolio.i18n.Ausbau085Texte.t("desktop.suchePlatzhalter"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = eingabe,
                            onValueChange = { eingabe = it; aktivIndex = 0 },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.merge(
                                MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.fillMaxWidth().focusRequester(fokus),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "ESC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (treffer.isEmpty()) {
                    Text(
                        if (deutsch) "Keine Treffer" else "No results",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        itemsIndexed(treffer, key = { idx, it -> "${it.route}-$idx" }) { idx, item ->
                            val aktiv = idx == aktivIndex
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (aktiv) MaterialTheme.colorScheme.surfaceContainerHighest
                                        else Color.Transparent,
                                    )
                                    .clickable { ausfuehren(item) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.titel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        item.untertitel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    item.kategorie,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
