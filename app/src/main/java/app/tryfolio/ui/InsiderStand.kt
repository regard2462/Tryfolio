package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Luecke
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik

private val LADEZEILE_ABSTAND = 20.dp

// Short line while the first load of the insider filings is running.
@Composable
internal fun InsiderLoadingRow() {
    Text(
        S.loading, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = LADEZEILE_ABSTAND, vertical = 4.dp),
    )
}

// State of a snapshot of filings on the device: "Daten bis TT.MM.JJJJ" (Data until DD.MM.YYYY) and, if the app could not catch up
// the period since that date, the gap in between. Without a readable date nothing. laedt = true puts "Wird geladen ..." (Loading ...) in front.
@Composable
internal fun InsiderDataState(stand: String, luecke: Luecke.Spanne?, laedt: Boolean = false) {
    val a = remember(stand, luecke) { Luecke.displayOf(stand, luecke) }
    if (a == null) { if (laedt) InsiderLoadingRow(); return }
    fun dayOf(iso: String) = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    Column {
        if (laedt) InsiderLoadingRow()
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(S.insAsOf(dayOf(a.bis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            a.luecke?.let { Text(S.insGap(dayOf(it.von), dayOf(it.bis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
