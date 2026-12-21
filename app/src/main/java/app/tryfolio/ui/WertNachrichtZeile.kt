package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.WertNachrichten
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss

// News on the page of a security: row with bookmarking as in the News tab; the tap opens the same sheet as there
// (ArticleSheet, with assessment).

// Identifiers of the bookmarked headlines.
@Composable
internal fun rememberSavedNews(state: AppState): Set<String> {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    return remember(settings.newsGemerkt) { state.savedNews(settings).mapTo(HashSet()) { it.id } }
}

@Composable
internal fun AssetNewsRow(state: AppState, n: MarketApi.NewsItem, gemerkt: Set<String>, onClick: () -> Unit) {
    val e = remember(n) { WertNachrichten.entryFor(n) }
    val istGemerkt = e.id in gemerkt
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(n.title, style = MaterialTheme.typography.titleSmall.priceHeadline(), lineHeight = 22.sp)
            DotSeparatedText(
                listOfNotNull(n.published.takeIf { it > 0 }?.let { Fmt.relative(it) }, n.source.takeIf { it.isNotBlank() }).joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!Rss.isViewOnly(e)) IconButton(onClick = { state.saveNewsItem(e) }) {
            Icon(
                if (istGemerkt) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (istGemerkt) S.newsUnsave else S.newsSave,
                tint = if (istGemerkt) LocalSignal.current.link else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
