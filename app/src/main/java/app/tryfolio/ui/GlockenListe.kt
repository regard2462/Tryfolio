package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Settings
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.engine.Wertglocke
import app.tryfolio.i18n.S
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import app.tryfolio.market.Rss

// All bells in one list (part of the Notifications page): securities with a line of the active kinds, then
// persons from copytrading. A tap opens the security's sheet or the person's page, the bell switches off.
internal fun LazyListScope.bellList(
    state: AppState,
    alarme: List<PriceAlert>,
    personen: List<String>,
    stand: app.tryfolio.market.CopyRepository.Stand,
    oeffnen: (String) -> Unit,
    finder: List<app.tryfolio.FinderAlarm> = emptyList(),
    finderAus: (app.tryfolio.FinderAlarm) -> Unit = {},
    wertBlatt: (String, String) -> Unit,
) {
    val werte = Wertglocke.valuesOf(alarme)
    item(key = "glocken-kopf", contentType = "kopf") { SectionHeader(S.glockeListe) }
    if (werte.isEmpty() && personen.isEmpty() && finder.isEmpty()) item(key = "glocken-leer", contentType = "leer") { EmptyHint(S.glockeLeer) }
    items(werte.size, key = { "w-" + werte[it].first }, contentType = { "wert" }) { i ->
        val (symbol, name) = werte[i]
        WithDivider(i > 0) { SecurityBellRow(state, symbol, name, alarme.filter { it.symbol == symbol }) { wertBlatt(symbol, name) } }
    }
    items(personen.size, key = { "g-" + personen[it] }, contentType = { "person" }) { i ->
        val key = personen[i]
        val (name, gruppe) = bellDisplayName(state, key, stand.meldungen)
        WithDivider(i > 0 || werte.isNotEmpty()) { Row(
            Modifier.fillMaxWidth().clickable { oeffnen(bellRoute(key)) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PersonPicture(Fotos.von(state, key, stand.meldungen.firstOrNull { "k:" + it.person == key }?.wahlkreis), name, size = 38)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(gruppe, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BellButton(state, key, name)
        } }
    }
    // Alarms of the stock finder: preset and market; a tap opens the finder with both
    items(finder.size, key = { "a-" + finder[it].universum + "-" + finder[it].vorlage }, contentType = { "finder" }) { i ->
        val a = finder[i]
        WithDivider(i > 0 || werte.isNotEmpty() || personen.isNotEmpty()) { Row(
            Modifier.fillMaxWidth().clickable { openFinderAlert(a); oeffnen(AKTIENFINDER_ROUTE) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(finderAlertName(a), style = MaterialTheme.typography.titleSmall)
                DotSeparatedText(finderAlertLine(a))
            }
            IconButton(onClick = { finderAus(a) }) {
                Icon(Icons.Filled.NotificationsActive, S.glockeAus, tint = MaterialTheme.colorScheme.onSurface)
            }
        } }
    }
    item(key = "glocken-neu", contentType = "aktion") { ActionLineWide(S.copyBellsAdd) { oeffnen(CopyRouten.START) } }
}

@Composable
private fun SecurityBellRow(state: AppState, symbol: String, name: String, mine: List<PriceAlert>, onClick: () -> Unit) {
    val zeile = remember(mine) {
        Wertglocke.summaryOf(
            mine, { S.bellKindShort(it) },
            { l -> if (l.size == 1) S.bellMarkShort(Fmt.priceEuro(l[0])) else S.bellMarksShort(l.size) },
            { S.bellMovementShort(Fmt.pct(it, 1)) },
            { S.bellMore(it) },
            { n -> if (n == 1) app.tryfolio.i18n.AlarmNachbesserung0812Texte.t("marke.kurz") else app.tryfolio.i18n.AlarmNachbesserung0812Texte.t("marke.kurz.n", n.toString()) },
        )
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InstrumentLogo(state, symbol, name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(name, style = MaterialTheme.typography.titleSmall)
            Text(zeile, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { state.turnBellOff(symbol) }) {
            Icon(Icons.Filled.NotificationsActive, S.glockeAus, tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

// Name and kind of the check for a key.
private fun bellDisplayName(state: AppState, key: String, meldungen: List<Kongress.Meldung>): Pair<String, String> {
    val rest = key.substringAfter(':')
    return when (key.substringBefore(':')) {
        "k" -> (meldungen.firstOrNull { it.person == rest }?.name ?: rest.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}".trim() }) to S.copyBellHouse
        "n" -> (state.senat?.meldungen?.filter { it.person == rest }?.maxByOrNull { Politik.dayOf(it.eingang) }?.name ?: rest.replace('|', ' ')) to S.copyBellSenate
        "r" -> (state.regierung?.personen?.firstOrNull { it.id == rest }?.name ?: rest) to S.copyBellGovernment
        "i" -> (state.investorById(rest)?.name ?: rest) to S.copyBellInvestor
        else -> key to ""
    }
}

private fun bellRoute(key: String): String {
    val rest = key.substringAfter(':')
    return when (key.substringBefore(':')) {
        "k" -> CopyRouten.personOf(rest)
        "n" -> CopyRouten.senator(rest)
        "r" -> CopyRouten.parseGovernment(rest)
        else -> CopyRouten.investor(rest)
    }
}

// Own feeds and individual sources from which headlines are reported; depending on the level of the news notifications.
@Composable
internal fun NewsNotifySelection(state: AppState, settings: Settings) {
    val feeds = remember(settings.newsFeedKategorien) { state.customNewsFeeds(settings) }
    when (settings.newsMitteilung) {
        app.tryfolio.data.MITTEILUNG_EIGENE, app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE -> {
            if (feeds.isEmpty()) Text(S.feedOhneFeeds, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            else feeds.forEach { f -> ToggleRow(f.name, f.melden, hint = S.feedMelden) { state.setFeedNotify(f.kennung, it) } }
        }
        app.tryfolio.data.MITTEILUNG_QUELLEN -> {
            IntermediateHeading(S.feedMeldeQuellen)
            val meldeQuellen = remember(settings.newsMeldeQuellen) { EigenerFeed.notifySources(settings.newsMeldeQuellen) }
            // Without a selected source no notification comes: the note is shown, plus a button for all sources (899)
            if (meldeQuellen.isEmpty()) Text(app.tryfolio.i18n.Runde8aTexte.t("mq.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            Text(
                app.tryfolio.i18n.Runde8aTexte.t("mq.alle"), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).textClick(8.dp) {
                    state.activeNewsSources(settings).forEach { q -> if (q.schluessel !in meldeQuellen) state.toggleNotifySource(q.schluessel, true) }
                }.padding(8.dp),
            )
            state.activeNewsSources(settings).groupBy { it.anbieter }.forEach { (a, liste) ->
                IntermediateHeading(S.newsProvider(a))
                liste.forEach { q ->
                    CheckboxRow(q.name, if (a == Rss.Anbieter.EIGENE) Rss.domain(q.adresse) else S.newsCategory(q.kategorie), q.schluessel in meldeQuellen) { state.toggleNotifySource(q.schluessel, it) }
                }
            }
        }
    }
}
