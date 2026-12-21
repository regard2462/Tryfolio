package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.DamodaranFirmen

// [0.86] Sheet for the row „Firmen in der Branche (USA)“ of the P/E-against-the-industry card: the companies of the Damodaran industry with
// name and ticker, sorted by name. The displayed stock (position aktuell, -1 without a match) is highlighted, the list is positioned at it. Tapping opens the
// security page if the ticker is valid on a US exchange; the remaining rows have no arrow.
// If the card's number and the list's length differ, a note states both dates.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IndustryCompaniesSheet(
    branche: String,
    firmen: List<DamodaranFirmen.Firma>,
    aktuell: Int,
    abgleich: DamodaranFirmen.Abgleich,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        IndustryCompaniesContent(branche, firmen, aktuell, abgleich, onOpen, onDismiss)
    }
}

// Content of the sheet, separated from the window so that screenshot tests can show it without a sheet
@Composable
internal fun IndustryCompaniesContent(
    branche: String,
    firmen: List<DamodaranFirmen.Firma>,
    aktuell: Int,
    abgleich: DamodaranFirmen.Abgleich,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // With some room above so that the highlighted row does not stick to the top edge. The header with number and date
    // is above the list and does not scroll with it.
    val liste = rememberLazyListState(initialFirstVisibleItemIndex = if (aktuell >= 0) (aktuell - 2).coerceAtLeast(0) else 0)
    KeepScrollPosition(liste)
    Column(modifier.fillMaxWidth()) {
        Kopf(branche, abgleich)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = liste, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(firmen, key = { i, _ -> i }, contentType = { _, _ -> "firma" }) { i, f ->
                val ziel = f.symbol
                CompanyRow(
                    f, i == aktuell,
                    if (ziel == null) null else if (i == aktuell) onDismiss else ({ onOpen(ziel) }),
                )
            }
        }
    }
}

@Composable
private fun Kopf(branche: String, a: DamodaranFirmen.Abgleich) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(longViewText("b.firmen"), style = MaterialTheme.typography.headlineSmall)
        Text(branche, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        Text(
            longViewText("b.firmen.zahl", Fmt.num(a.listeZahl.toDouble(), 0), a.listeJahr.toString()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!a.gleich) {
            Text(
                longViewText("b.firmen.abw", Fmt.num(a.karteZahl.toDouble(), 0), a.karteJahr.toString(), Fmt.num(a.listeZahl.toDouble(), 0), a.listeJahr.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// Name on the left (wraps, is never cut off), ticker on the right in one line, arrow only for an openable company.
// The displayed stock has a highlight in the color of its line in the chart and semibold text.
@Composable
private fun CompanyRow(f: DamodaranFirmen.Firma, aktuell: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (aktuell) Modifier.background(Kategorie.ocker.copy(alpha = 0.18f)) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .semantics { selected = aktuell },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            f.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            fontWeight = if (aktuell) FontWeight.SemiBold else null,
        )
        Spacer(Modifier.width(12.dp))
        Text(f.kuerzel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        if (onClick != null) ChevronRight() else Spacer(Modifier.width(PfeilGroesse.ZEILE * 0.62f))
    }
}
