package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss

// Reiter „News“ einer Watchlist (25.11.2026): Schlagzeile mit den genannten Werten der Liste als farbige Kuerzel (Farbe nach
// Tagesbewegung), darunter Zeit und Quelle. Der Name der Schlagzeile bricht um, nie abgeschnitten. Der Tipp oeffnet dasselbe
// Blatt wie im News-Reiter.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun WatchlistNewsZeile(
    state: AppState, e: Rss.Eintrag, werte: List<String>, kurse: Map<String, Quote>, gemerkt: Set<String>, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val istGemerkt = e.id in gemerkt
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (werte.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (s in werte) {
                    val pct = kurse[s]?.takeIf { it.prevClose > 0 }?.changePct
                    val farbe = when { pct == null -> MaterialTheme.colorScheme.onSurfaceVariant; pct > 0 -> signal.up; pct < 0 -> signal.down; else -> signal.neutral }
                    Text(
                        listOfNotNull(kurzName(s, kurse[s]?.name.orEmpty()), pct?.let { Fmt.signedPct(it, 1) }).joinToString(" "),
                        style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
                    )
                }
            }
            Text(e.titel, style = MaterialTheme.typography.titleSmall.schlagzeile(), lineHeight = 22.sp)
            PunktText(
                listOfNotNull(e.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) }, e.quellenText.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!Rss.nurAnsicht(e)) IconButton(onClick = { state.newsMerken(e) }) {
            Icon(
                if (istGemerkt) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (istGemerkt) S.newsUnsave else S.newsSave,
                tint = if (istGemerkt) signal.link else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
