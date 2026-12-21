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

// A row where otherwise rows from SEC data would be, when the app is not asking the SEC at the moment (market/SecHinweis.kt):
// "SEC gerade nicht erreichbar, nächster Versuch 21:30". Null if the security has no SEC reports or no pause is running.
internal fun secNoticeText(symbol: String, jetzt: Long = System.currentTimeMillis()): String? {
    if (!SecHinweis.isRulePossible(symbol)) return null
    val bis = SecHinweis.pausedUntil(jetzt).takeIf { it > 0L } ?: return null
    return Sec0712Texte.t("ruht", Fmt.time(bis))
}

// Counter that counts up once when the SEC pause expires (only while a pause is running at drawing time). Whoever reads it is then
// redrawn: the hint row disappears, and sections that stayed empty because of the pause can reload (as key of a LaunchedEffect).
@Composable
internal fun secPauseTick(jetzt: () -> Long = System::currentTimeMillis): Int {
    var n by remember { mutableIntStateOf(0) }
    val bis = SecHinweis.pausedUntil(jetzt())
    LaunchedEffect(bis, n) {
        if (bis > 0L) {
            delay((bis - jetzt()).coerceAtLeast(0L) + 500L)
            n++
        }
    }
    return n
}

// secNoticeText that disappears by itself after the pause expires
@Composable
internal fun activeSecNotice(symbol: String): String? {
    secPauseTick()
    return secNoticeText(symbol)
}

@Composable
internal fun SecNoticeRow(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
