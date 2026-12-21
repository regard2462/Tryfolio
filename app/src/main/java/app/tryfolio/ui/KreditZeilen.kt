package app.tryfolio.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.Ideen0712Texte
import app.tryfolio.i18n.S

// Spread per rating class (0.88) in the expanded high-yield spread of the early warning: one row per class,
// tapping explains the class (no info icon).
@Composable
internal fun KreditZeilen(zeilen: List<Pair<String, Double>>) {
    var info by remember { mutableStateOf<String?>(null) }
    info?.let { k -> MarktInfoBlatt(Ideen0712Texte.t("kr.$k"), Ideen0712Texte.t("kr.info.$k")) { info = null } }
    for ((k, w) in zeilen) {
        // The row brings its own side margin, the drawing block already has one: widen to the block width
        Box(
            Modifier.layout { m, c ->
                val extra = 40.dp.roundToPx()
                val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
                layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
            },
        ) { KeyValueRow(Ideen0712Texte.t("kr.$k"), Fmt.num(w, 2) + " " + S.fwPunkte, onClick = { info = k }) }
    }
}
