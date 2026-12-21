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

// Gray line "Englische Wikipedia" (English Wikipedia) below an excerpt that comes from the English fallback (only in the German app).
@Composable
internal fun WikiSprachHinweis(sprache: String?, modifier: Modifier = Modifier) {
    val t = WikiSprache0812Texte.hinweis(I18n.lang == Lang.DE, sprache) ?: return
    Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(top = 2.dp))
}
