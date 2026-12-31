package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.tryfolio.engine.WissenQuellen
import app.tryfolio.market.MarketApi

// Source from a lesson of the financial knowledge (0.68), opened like a news item in the NewsSheet. Whether the text is there
// right away or the page with „Nur Text anzeigen“ (show text only) loads first is decided there solely by Rss.isTextAllowed(link).
@Composable
fun KnowledgeSourceSheet(link: String, titel: String, onDismiss: () -> Unit) {
    val item = remember(link, titel) {
        MarketApi.NewsItem(
            title = titel.ifBlank { WissenQuellen.fundProvider(link) },
            link = link,
            published = 0L,
            source = WissenQuellen.fundProvider(link),
        )
    }
    NewsSheet(item, onDismiss, actionsTop = true)
}
