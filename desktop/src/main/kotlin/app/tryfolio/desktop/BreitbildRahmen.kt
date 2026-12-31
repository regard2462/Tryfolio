package app.tryfolio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.ui.AKTIENFINDER_ROUTE
import app.tryfolio.ui.MAERKTE_ROUTE
import app.tryfolio.ui.PROFIL_ERWEITERT
import app.tryfolio.ui.BreitAnspruch
import app.tryfolio.ui.PortfolioSwitcherDialog
import app.tryfolio.ui.LocalBreitAnspruch
import app.tryfolio.ui.LocalFensterBreite
import app.tryfolio.ui.LocalSeitenleiste

// Responsive desktop frame (0.85):
// Below 860 dp the familiar compact phone view is kept.
// From a window width of 860 dp a fixed navigation bar appears on the left for quick direct switching
// with Strg+K search and portfolio switcher next to the main area. In both cases the content is at the same place in the tree,
// only the sidebar is shown or hidden: when the window width changes, page stack and inputs are preserved.
// From a content width of 1200 dp, pages with many sections (security page) split into two columns (ui/BreitSpalten.kt).
// The sidebar replaces controls of the start page (portfolio switcher), which are then omitted (LocalSeitenleiste).
private val SEITENLEISTE_BREITE = 220.dp

@Composable
internal fun DesktopWidescreenFrame(
    state: AppState,
    onSucheOeffnen: () -> Unit,
    inhalt: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val breit = maxWidth >= 860.dp
        val verzeichnis by state.store.depotVerzeichnis.collectAsState()
        var depotsOffen by remember { mutableStateOf(false) }
        val anspruch = remember { BreitAnspruch() }
        // Content width next to the sidebar; pages with two columns (from 1200 dp) register in `anspruch` and
        // then get more than the reading width, all other pages stay at 760 dp.
        val inhaltBreite = if (breit) maxWidth - SEITENLEISTE_BREITE - 1.dp else maxWidth

        Row(Modifier.fillMaxSize()) {
            if (breit) {
                Sidebar(
                    state = state,
                    aktivesDepot = verzeichnis.eintraege.firstOrNull { it.id == verzeichnis.aktiv }?.name
                        ?: Ausbau085Texte.t("depot.haupt"),
                    onSucheOeffnen = onSucheOeffnen,
                    onDepotsOeffnen = { depotsOffen = true },
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Box(
                Modifier.weight(1f).fillMaxHeight(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val obergrenze = if (anspruch.anzahl > 0) 1480.dp else 760.dp
                Box(Modifier.fillMaxHeight().then(if (breit) Modifier.widthIn(max = obergrenze) else Modifier).fillMaxWidth()) {
                    CompositionLocalProvider(
                        LocalSeitenleiste provides breit,
                        LocalFensterBreite provides (if (breit) inhaltBreite else 0.dp),
                        LocalBreitAnspruch provides anspruch,
                    ) { inhalt() }
                }
            }
        }

        if (breit && depotsOffen) {
            PortfolioSwitcherDialog(state) { depotsOffen = false }
        }
    }
}

@Composable
private fun Sidebar(
    state: AppState,
    aktivesDepot: String,
    onSucheOeffnen: () -> Unit,
    onDepotsOeffnen: () -> Unit,
) {
    Column(
        Modifier
            .width(SEITENLEISTE_BREITE)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text("Tryfolio", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 8.dp))
        Spacer(Modifier.height(10.dp))

        // Quick search button (Strg+K)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onSucheOeffnen() }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                Kuerzel.shortcutLabel(Os.aktuell, Ausbau085Texte.t("desktop.sucheKurz")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
        // Portfolio switcher
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable { onDepotsOeffnen() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column {
                Text(
                    Ausbau085Texte.t("depot.aktuell"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    aktivesDepot,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        val ziele = listOf(
            Ausbau085Texte.t("desktop.navDepot") to "depot",
            Ausbau085Texte.t("desktop.navMaerkte") to MAERKTE_ROUTE,
            Ausbau085Texte.t("desktop.navFinder") to AKTIENFINDER_ROUTE,
            Ausbau085Texte.t("desktop.navNews") to "news",
            Ausbau085Texte.t("desktop.navCopy") to "copytrading",
            Ausbau085Texte.t("desktop.navWissen") to "knowledge",
            Ausbau085Texte.t("desktop.navSteuern") to "tax",
            Ausbau085Texte.t("desktop.navAnalyse") to "analytics",
            Ausbau085Texte.t("desktop.navEinstellungen") to PROFIL_ERWEITERT,
        )
        for ((label, route) in ziele) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { state.jumpToRoute(route) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
