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

// Kurze Zeile, solange die erste Ladung der Insider-Meldungen laeuft.
@Composable
internal fun InsiderLadezeile() {
    Text(
        S.loading, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = LADEZEILE_ABSTAND, vertical = 4.dp),
    )
}

// Stand einer Momentaufnahme von Meldungen auf dem Geraet: "Daten bis TT.MM.JJJJ" und, wenn die App den Zeitraum seit dem
// Stand nicht nachholen konnte, die Luecke dazwischen. Ohne lesbaren Stand nichts. laedt = true setzt "Wird geladen ..." davor.
@Composable
internal fun InsiderStand(stand: String, luecke: Luecke.Spanne?, laedt: Boolean = false) {
    val a = remember(stand, luecke) { Luecke.anzeige(stand, luecke) }
    if (a == null) { if (laedt) InsiderLadezeile(); return }
    fun tag(iso: String) = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    Column {
        if (laedt) InsiderLadezeile()
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(S.insStand(tag(a.bis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            a.luecke?.let { Text(S.insLuecke(tag(it.von), tag(it.bis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
