package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.FinanzAnalyse084.AnsichtModus
import app.tryfolio.engine.FinanzAnalyse084.DupontJahr
import app.tryfolio.i18n.Finanz084Texte
import app.tryfolio.i18n.S

// [0.84] UI building blocks in the financials sheet: mode switch (absolute, %, YoY) and DuPont decomposition of return on equity.
// The historical valuation bands are shown since 0.86 by the card "Bewertung gegen die eigene Geschichte" (Valuation against own history) (Historie078Karten).
// Android and desktop compatible (no Android-specific APIs).

private fun t084(key: String, vararg w: String): String = Finanz084Texte.t(key, *w)

private fun prozentText(v: Double, stellen: Int = 1): String = Fmt.pct(v, stellen).replace('-', '−')

// ------------------------------------------------------------ Mode switch (absolute / % / YoY)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FinanzModusLeiste(
    modus: AnsichtModus,
    onModus: (AnsichtModus) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChipPill(
            label = t084("modus.absolut"),
            selected = modus == AnsichtModus.ABSOLUT,
            dropdown = false,
        ) { onModus(AnsichtModus.ABSOLUT) }
        FilterChipPill(
            label = t084("modus.common"),
            selected = modus == AnsichtModus.COMMON_SIZE,
            dropdown = false,
        ) { onModus(AnsichtModus.COMMON_SIZE) }
        FilterChipPill(
            label = t084("modus.yoy"),
            selected = modus == AnsichtModus.YOY,
            dropdown = false,
        ) { onModus(AnsichtModus.YOY) }
    }
}

// ------------------------------------------------------------ DuPont decomposition (ROE)

@Composable
internal fun DupontAbschnitt(jahre: List<DupontJahr>) {
    val letzte = jahre.lastOrNull() ?: return
    var offenFeld by rememberSaveable("dupont084-feld") { mutableStateOf<String?>(null) }
    var verlaufOffen by rememberSaveable("dupont084-verlauf") { mutableStateOf(false) }

    SectionHeader(t084("dupont.titel"))

    // Latest fiscal year: ROE and the three decomposed factors, each tappable for explanation
    DupontZeile(
        label = t084("dupont.roe"),
        wert = prozentText(letzte.roePct, 1),
        hint = t084("dupont.jahr", letzte.jahr),
        offen = offenFeld == "roe",
        erklaerung = t084("dupont.erkl.roe"),
        onToggle = { offenFeld = if (offenFeld == "roe") null else "roe" },
    )
    DupontZeile(
        label = t084("dupont.marge"),
        wert = prozentText(letzte.nettomargePct, 1),
        hint = null,
        offen = offenFeld == "marge",
        erklaerung = t084("dupont.erkl.marge"),
        onToggle = { offenFeld = if (offenFeld == "marge") null else "marge" },
    )
    DupontZeile(
        label = t084("dupont.umschlag"),
        wert = Fmt.num(letzte.kapitalumschlag, 2) + "×",
        hint = null,
        offen = offenFeld == "umschlag",
        erklaerung = t084("dupont.erkl.umschlag"),
        onToggle = { offenFeld = if (offenFeld == "umschlag") null else "umschlag" },
    )
    DupontZeile(
        label = t084("dupont.hebel"),
        wert = Fmt.num(letzte.finanzhebel, 2) + "×",
        hint = null,
        offen = offenFeld == "hebel",
        erklaerung = t084("dupont.erkl.hebel"),
        onToggle = { offenFeld = if (offenFeld == "hebel") null else "hebel" },
    )

    if (jahre.size >= 2) {
        AufklappZeile(t084("dupont.verlauf", jahre.size.toString()), "", verlaufOffen) {
            verlaufOffen = !verlaufOffen
        }
        if (verlaufOffen) {
            FinTabelle(
                kopf = listOf(
                    Kopf(S.finJahr),
                    Kopf(t084("dupont.kopf.marge"), erklaerung = t084("dupont.erkl.marge")),
                    Kopf(t084("dupont.kopf.umschlag"), erklaerung = t084("dupont.erkl.umschlag")),
                    Kopf(t084("dupont.kopf.hebel"), erklaerung = t084("dupont.erkl.hebel")),
                    Kopf(t084("dupont.kopf.roe"), erklaerung = t084("dupont.erkl.roe")),
                ),
                zeilen = jahre.reversed().map { j ->
                    j.jahr to listOf(
                        Zelle(prozentText(j.nettomargePct, 1)),
                        Zelle(Fmt.num(j.kapitalumschlag, 2) + "×"),
                        Zelle(Fmt.num(j.finanzhebel, 2) + "×"),
                        Zelle(prozentText(j.roePct, 1)),
                    )
                },
            )
        }
    }
}

@Composable
private fun DupontZeile(
    label: String,
    wert: String,
    hint: String?,
    offen: Boolean,
    erklaerung: String,
    onToggle: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (hint != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    wert,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else {
            KeyValueRow(label, wert, onClick = onToggle)
        }
        if (offen) {
            StichpunktText(
                erklaerung,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            )
        }
    }
}
