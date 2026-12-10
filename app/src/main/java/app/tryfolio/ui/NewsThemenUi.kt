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

// Themen-Marken der Nachrichten (0.81): Einordnung je Meldung (engine/NewsThemen), kleine Marken an der Zeile und ein Filter
// ueber Pillen je Thema in der Pillenzeile der Nachrichten.

// Gerechnetes bleibt erhalten: die Einordnung einer Meldung ist rein und aendert sich nicht.
internal object NewsThemenCache {
    private val bekannt = ConcurrentHashMap<String, List<Thema>>()

    fun von(e: Rss.Eintrag): List<Thema> {
        val k = e.id + "|" + e.titel
        bekannt[k]?.let { return it }
        // Beitraege des Praesidenten: Marken nur bei Marktbezug (TruthNews.themen), Regulierung enger gefasst
        val t = if (Rss.Kategorie.TRUMP in e.kategorien) {
            if (e.themen.isEmpty()) emptyList() else NewsThemen.themen(e.titel, e.zusammenfassung, trump = true)
        } else NewsThemen.themen(e.titel, e.zusammenfassung)
        // Blogs und Briefe tragen zusaetzlich die Marke Analysen (Quelle, nicht Text)
        val aus = if (Rss.Kategorie.BLOGS in e.kategorien || Rss.Kategorie.BRIEFE in e.kategorien) t.take(1) + Thema.ANALYSEN else t
        if (bekannt.size > 5000) bekannt.clear()
        bekannt[k] = aus
        return t
    }
}

// Nur Meldungen mit dem gewaehlten Thema; null = alle.
internal fun newsThemaFilter(liste: List<Rss.Eintrag>, thema: Thema?): List<Rss.Eintrag> =
    if (thema == null) liste else liste.filter { thema in NewsThemenCache.von(it) }

internal fun themaVon(name: String?): Thema? = name?.let { n -> Thema.entries.firstOrNull { it.name == n } }

private fun deutsch() = I18n.lang == Lang.DE

// Kleine Marken unter der Schlagzeile; ein Tipp waehlt das Thema als Filter (oder hebt es auf).
@Composable
internal fun NewsThemenMarken(themen: List<Thema>, gewaehlt: Thema?, onTipp: (Thema) -> Unit, modifier: Modifier = Modifier) {
    if (themen.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        themen.forEach { t ->
            val an = t == gewaehlt
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            val farbe = if (an) MaterialTheme.colorScheme.onSurface else grau
            Text(
                NewsThemenTexte.marke(deutsch(), t), style = MaterialTheme.typography.labelSmall, color = farbe, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { onTipp(t) }
                    .background(farbe.copy(alpha = if (an) 0.20f else 0.12f)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

// Pillen der Pillenzeile (0.88): je Thema der Liste eine Pille, die haeufigsten vorn; ein Tipp filtert, ein zweiter hebt auf.
@Composable
internal fun NewsThemenPillen(themen: List<Thema>, wahl: Thema?, onWahl: (Thema?) -> Unit) {
    themen.forEach { t -> Chip(NewsThemenTexte.marke(deutsch(), t), active = wahl == t) { onWahl(if (wahl == t) null else t) } }
}

// Schalterzeile mit Erklaerung im Blatt: Antippen des Texts erklaert, der Schalter schaltet um.
@Composable
internal fun ToggleRowMitInfo(label: String, checked: Boolean, info: String, hint: String? = null, onChange: (Boolean) -> Unit) {
    var offen by rememberBlattOffen("NewsThemenUi:offen#2")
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
            modifier = Modifier.beschreibung(label),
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
    if (offen) MarktInfoBlatt(label, info) { offen = false }
}
