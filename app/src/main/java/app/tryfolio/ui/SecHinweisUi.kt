package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.SecHinweis
import app.tryfolio.ui.umbruch.Text

// Eine Zeile dort, wo sonst Zeilen aus SEC-Daten stehen, wenn die App die SEC gerade nicht fragt (market/SecHinweis.kt):
// "SEC gerade nicht erreichbar, nächster Versuch 21:30". Null, wenn der Wert keine SEC-Berichte hat oder keine Pause laeuft.
internal fun secHinweisText(symbol: String, jetzt: Long = System.currentTimeMillis()): String? {
    if (!SecHinweis.moeglich(symbol)) return null
    val bis = SecHinweis.ruhtBis(jetzt).takeIf { it > 0L } ?: return null
    return Sec0712Texte.t("ruht", Fmt.time(bis))
}

@Composable
internal fun SecHinweisZeile(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
