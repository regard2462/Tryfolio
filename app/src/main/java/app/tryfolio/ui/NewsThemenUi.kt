package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.NewsThemen
import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NewsThemenTexte
import app.tryfolio.market.Rss
import java.util.concurrent.ConcurrentHashMap

// Topic tags of the news (0.81): assessment per item (engine/NewsThemen), small tags on the row and a filter
// via one pill per topic in the news pill row.

// Computed results are kept: the assessment of an item is pure and does not change.
internal object NewsThemenCache {
    private val bekannt = ConcurrentHashMap<String, List<Thema>>()

    fun von(e: Rss.Eintrag): List<Thema> {
        val k = e.id + "|" + e.titel
        bekannt[k]?.let { return it }
        // Posts of the president: tags only with market relevance (TruthNews.themen), regulation defined more narrowly
        val t = if (Rss.Kategorie.TRUMP in e.kategorien) {
            if (e.themen.isEmpty()) emptyList() else NewsThemen.topicsOf(e.titel, e.zusammenfassung, trump = true)
        } else NewsThemen.topicsOf(e.titel, e.zusammenfassung)
        // Blogs and letters additionally carry the Analyses tag (source, not text)
        val aus = if (Rss.Kategorie.BLOGS in e.kategorien || Rss.Kategorie.BRIEFE in e.kategorien) t.take(1) + Thema.ANALYSEN else t
        if (bekannt.size > 5000) bekannt.clear()
        bekannt[k] = aus
        return t
    }
}

// Only items with the selected topic; null = all.
internal fun newsTopicFilter(liste: List<Rss.Eintrag>, thema: Thema?): List<Rss.Eintrag> =
    if (thema == null) liste else liste.filter { thema in NewsThemenCache.von(it) }

internal fun topicFrom(name: String?): Thema? = name?.let { n -> Thema.entries.firstOrNull { it.name == n } }

private fun inGerman() = I18n.lang == Lang.DE

// Small tags below the headline; a tap selects the topic as a filter (or removes it).
@Composable
internal fun NewsTopicTags(themen: List<Thema>, gewaehlt: Thema?, onTipp: (Thema) -> Unit, modifier: Modifier = Modifier) {
    if (themen.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        themen.forEach { t ->
            val an = t == gewaehlt
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            val farbe = if (an) MaterialTheme.colorScheme.onSurface else grau
            Text(
                NewsThemenTexte.markOf(inGerman(), t), style = MaterialTheme.typography.labelSmall, color = farbe, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { onTipp(t) }
                    .background(farbe.copy(alpha = if (an) 0.20f else 0.12f)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

// Pills of the pill row (0.88): one pill per topic of the list, most frequent first; a tap filters, a second removes.
@Composable
internal fun NewsTopicPills(themen: List<Thema>, wahl: Thema?, onWahl: (Thema?) -> Unit) {
    themen.forEach { t -> Chip(NewsThemenTexte.markOf(inGerman(), t), active = wahl == t) { onWahl(if (wahl == t) null else t) } }
}

// Switch row with explanation in the sheet: tapping the text explains, the switch toggles.
@Composable
internal fun ToggleRowWithInfo(label: String, checked: Boolean, info: String, hint: String? = null, onChange: (Boolean) -> Unit) {
    var offen by rememberSheetOpen("NewsThemenUi:offen#2")
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }
                .padding(end = 12.dp),
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(
            checked = checked,
            modifier = Modifier.tradeDescription(label),
            onCheckedChange = onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                uncheckedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
        )
    }
    if (offen) MarketInfoSheet(label, info) { offen = false }
}
