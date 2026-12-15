package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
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

// Zaehler, der einmal hochzaehlt, wenn die Pause der SEC ablaeuft (nur, solange beim Zeichnen eine Pause laeuft). Wer ihn liest, wird danach neu
// gezeichnet: die Hinweiszeile verschwindet, und Abschnitte, die wegen der Pause leer blieben, koennen neu laden (als Schluessel eines LaunchedEffect).
@Composable
internal fun secPauseTakt(jetzt: () -> Long = System::currentTimeMillis): Int {
    var n by remember { mutableIntStateOf(0) }
    val bis = SecHinweis.ruhtBis(jetzt())
    LaunchedEffect(bis, n) {
        if (bis > 0L) {
            delay((bis - jetzt()).coerceAtLeast(0L) + 500L)
            n++
        }
    }
    return n
}

// secHinweisText, der nach Ablauf der Pause von selbst verschwindet
@Composable
internal fun secHinweisLaufend(symbol: String): String? {
    secPauseTakt()
    return secHinweisText(symbol)
}

@Composable
internal fun SecHinweisZeile(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
