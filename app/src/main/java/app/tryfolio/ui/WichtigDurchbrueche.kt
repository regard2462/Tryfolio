package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.WichtigThemen
import app.tryfolio.i18n.S
import app.tryfolio.i18n.WichtigTexte
import app.tryfolio.market.Rss

// Subcategory „Durchbrüche“ (breakthroughs) in the tab „Wichtigste“ (most important) of the news (0.79): one row with the summary (news items and
// topics) and the arrow. Expanded, the topics follow as in Maerkte, Trends, each again collapsed with a number; within them
// the news items (a tap opens the article) and the way to the topic. Every row is its own entry of the list.
internal fun LazyListScope.importantBreakthroughs(
    teil: WichtigThemen.DurchbruchTeil,
    deutsch: Boolean,
    jetzt: Long,
    offen: Boolean,
    gruppe: String?,
    onOffen: () -> Unit,
    onGruppe: (String) -> Unit,
    onArtikel: (Rss.Eintrag) -> Unit,
    onThema: (String) -> Unit,
) {
    item(key = "wd-kopf", contentType = "wd-kopf") {
        Row(
            Modifier.fillMaxWidth().rowClick(onClick = onOffen).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.dbTitel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                WichtigTexte.breakthroughsOf(deutsch, teil.anzahl, teil.themen), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(8.dp))
            ExpandArrow(offen)
        }
    }
    if (offen) teil.gruppen.forEach { g ->
        val id = g.thema.id
        val auf = gruppe == id
        item(key = "wd-g-$id", contentType = "wd-gruppe") {
            Column(Modifier.fillMaxWidth()) {
                SeparatorLine()
                Row(
                    Modifier.fillMaxWidth().rowClick(onClick = { onGruppe(id) }).padding(start = 36.dp, end = 20.dp).padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(g.thema.name(deutsch), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(S.dbNewCount(g.meldungen.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(8.dp))
                    ExpandArrow(auf)
                }
            }
        }
        if (auf) {
            g.meldungen.forEach { m ->
                item(key = "wd-m-$id-${m.link}", contentType = "wd-meldung") {
                    val alter = Durchbrueche.relativeAge(m.zeit, jetzt)
                    Column(
                        Modifier.fillMaxWidth()
                            .rowClick(onClick = { onArtikel(WichtigThemen.toFeedEntry(m)) })
                            .padding(start = 36.dp, end = 20.dp).padding(vertical = 8.dp),
                    ) {
                        Text(m.titel, style = MaterialTheme.typography.bodyMedium.priceHeadline())
                        DotSeparatedText(
                            listOfNotNull(m.quelle.takeIf { it.isNotBlank() }, S.dbAge(alter.wert, alter.einheit)).joinToString("  "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "wd-w-$id", contentType = "wd-weg") {
                Row(
                    Modifier.fillMaxWidth().rowClick(onClick = { onThema(id) }).padding(start = 36.dp, end = 20.dp).padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(WichtigTexte.onTopicText(deutsch), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    ChevronRight()
                }
            }
        }
    }
    item(key = "wd-ende", contentType = "wd-ende") { SeparatorLine() }
}
