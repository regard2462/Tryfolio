package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.WikiSprache0812Texte
import app.tryfolio.ui.umbruch.Text

// Graue Zeile "Englische Wikipedia" unter einem Auszug, der aus dem englischen Rueckfall stammt (nur in der deutschen App).
@Composable
internal fun WikiSprachHinweis(sprache: String?, modifier: Modifier = Modifier) {
    val t = WikiSprache0812Texte.hinweis(I18n.lang == Lang.DE, sprache) ?: return
    Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(top = 2.dp))
}
