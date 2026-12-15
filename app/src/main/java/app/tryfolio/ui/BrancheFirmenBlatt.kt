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

// [0.86] Blatt zur Zeile „Firmen in der Branche (USA)“ der Karte KGV gegen die Branche: die Firmen der Damodaran-Branche mit
// Name und Kuerzel, nach Name sortiert. Die angezeigte Aktie (Stelle aktuell, -1 ohne Treffer) ist hervorgehoben, die Liste steht bei ihr. Antippen oeffnet die
// Wertpapierseite, wenn das Kuerzel an einer US-Boerse gilt; die uebrigen Zeilen bleiben ohne Pfeil.
// Weichen die Zahl der Karte und die Laenge der Liste ab, nennt ein Hinweis beide Staende.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrancheFirmenBlatt(
    branche: String,
    firmen: List<DamodaranFirmen.Firma>,
    aktuell: Int,
    abgleich: DamodaranFirmen.Abgleich,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        BrancheFirmenInhalt(branche, firmen, aktuell, abgleich, onOpen, onDismiss)
    }
}

// Inhalt des Blatts, getrennt vom Fenster, damit Bildtests ihn ohne Blatt zeigen koennen
@Composable
internal fun BrancheFirmenInhalt(
    branche: String,
    firmen: List<DamodaranFirmen.Firma>,
    aktuell: Int,
    abgleich: DamodaranFirmen.Abgleich,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Mit etwas Platz darueber, damit die hervorgehobene Zeile nicht am oberen Rand klebt. Der Kopf mit Zahl und Stand
    // steht ueber der Liste und rollt nicht mit.
    val liste = rememberLazyListState(initialFirstVisibleItemIndex = if (aktuell >= 0) (aktuell - 2).coerceAtLeast(0) else 0)
    RollstandHalten(liste)
    Column(modifier.fillMaxWidth()) {
        Kopf(branche, abgleich)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = liste, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(firmen, key = { i, _ -> i }, contentType = { _, _ -> "firma" }) { i, f ->
                val ziel = f.symbol
                FirmaZeile(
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
        Text(langeText("b.firmen"), style = MaterialTheme.typography.headlineSmall)
        Text(branche, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        Text(
            langeText("b.firmen.zahl", Fmt.num(a.listeZahl.toDouble(), 0), a.listeJahr.toString()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!a.gleich) {
            Text(
                langeText("b.firmen.abw", Fmt.num(a.karteZahl.toDouble(), 0), a.karteJahr.toString(), Fmt.num(a.listeZahl.toDouble(), 0), a.listeJahr.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// Name links (bricht um, wird nie abgeschnitten), Kuerzel rechts in einer Zeile, Pfeil nur bei oeffnenbarer Firma.
// Die angezeigte Aktie traegt eine Hinterlegung in der Farbe ihrer Linie im Diagramm und halbfette Schrift.
@Composable
private fun FirmaZeile(f: DamodaranFirmen.Firma, aktuell: Boolean, onClick: (() -> Unit)?) {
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
