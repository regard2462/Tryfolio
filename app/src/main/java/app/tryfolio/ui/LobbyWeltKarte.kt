package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.i18n.S
import app.tryfolio.market.LobbyWelt

// Lobbying in Europe (since 5.9): per register one row with the reported annual expenditure; a tap shows
// full-time positions, topics and the link to the entry. Only if the company is in one of the registers. If the
// page has the topic „Politik und Behoerden“ (politics and authorities; US stocks), the lobbying is there as one expandable row below
// lobbying in the USA; otherwise as its own section.
@Composable
internal fun LobbyWorldCard(state: AppState, symbol: String, merker: SeitenMerker? = null) {
    var eintraege by remembered<List<LobbyWelt.Eintrag>>(merker, "lobby/eintraege") { emptyList() }
    var geladen by remembered(merker, "lobby/geladen") { false }
    LaunchedEffect(symbol) {
        // Already read (page's memo): fetch nothing anew when scrolling back
        if (geladen) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val d = state.behoerden.lobbyWelt
            eintraege = d?.firmen?.get(symbol).orEmpty().sortedBy { LobbyWelt.REIHENFOLGE.indexOf(it.l) }
        }
        geladen = true
    }
    if (eintraege.isEmpty()) {
        ModelOutput(merker, "lobby", null)
        return
    }
    val uri = appLinks()
    val offen = remembered(merker, "lobby/offen") { emptySet<String>() }
    ReportSources(*eintraege.map { it.l }.distinct().mapNotNull { l ->
        when (l) {
            "EU" -> QuelleLink("EU Transparency Register", "https://transparency-register.europa.eu")
            "DE" -> QuelleLink("Lobbyregister Bundestag", "https://www.lobbyregister.bundestag.de")
            "FR" -> QuelleLink("HATVP (Licence Ouverte)", "https://www.hatvp.fr")
            else -> null
        }
    }.toTypedArray())
    val beiBehoerden = merker?.zustand<ListenModell?>("modell/beh") { null }?.value != null
    val modell = remember(eintraege, merker, beiBehoerden) { if (beiBehoerden) lobbyRowModel(eintraege, offen, uri) else lobbyListModel(eintraege, offen, uri) }
    ModelOutput(merker, "lobby", modell)
}

internal fun LazyListScope.lobbySection(merker: SeitenMerker) {
    listSection(merker, "lobby")
}

private fun amountFor(v: Long) = Fmt.textWithSymbol(Fmt.compact(v.toDouble()), Derivatives.currencySymbol("EUR"))

// Reported annual expenditure of a register: range, lower bound or dash.
private fun lobbySpendText(e: LobbyWelt.Eintrag): String = when {
    e.von != null && e.bis != null -> LobbyWelt.spreadOf(amountFor(e.von), amountFor(e.bis)) ?: S.lwRange(amountFor(e.von), amountFor(e.bis))
    e.von != null -> S.lwFrom(amountFor(e.von))
    else -> "–"
}

// Details of a register entry: name, reporting year, full-time positions, activities, topics and the link.
@Composable
private fun RegisterDetails(e: LobbyWelt.Eintrag, uri: androidx.compose.ui.platform.UriHandler) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeilen = listOfNotNull(
        e.n.takeIf { it.isNotBlank() },
        e.j.takeIf { it.contains('/') }?.let { j ->
            fun dayOf(iso: String) = app.tryfolio.market.Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
            S.lwYearRange(dayOf(j.substringBefore('/')), dayOf(j.substringAfter('/')))
        },
        e.fte?.let { S.lwFte(Fmt.num(it, 1)) },
        e.taetigkeiten?.let { S.lwActivities(it) },
        e.themen.takeIf { it.isNotEmpty() }?.let { S.lwTopics(it.take(6).joinToString(", ")) },
    )
    zeilen.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp)) }
    if (e.q.isNotBlank()) {
        Text(
            S.lwEintrag, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.padding(top = 4.dp).textClick(0.dp) { runCatching { uri.openUri(e.q) } },
        )
    }
}

// A row in the „Politik und Behoerden“ topic, built like its rows: label, annual expenditure of the first
// register, expanded per register the expenditure with the details.
private fun lobbyRowModel(eintraege: List<LobbyWelt.Eintrag>, offen: androidx.compose.runtime.MutableState<Set<String>>, uri: androidx.compose.ui.platform.UriHandler): ListenModell =
    ListenModell(
        titel = "", gross = true, kern = null, immerOffen = true,
        zeilen = listOf(ZeilenDaten("europa") {
            val auf = "europa" in offen.value
            Column(Modifier.fillMaxWidth().clickable { offen.value = if (auf) offen.value - "europa" else offen.value + "europa" }.padding(horizontal = 20.dp, vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.lwTitel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(lobbySpendText(eintraege.first()), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(6.dp))
                    ExpandArrow(auf)
                }
                if (auf) Column(Modifier.padding(top = 4.dp)) {
                    eintraege.forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(S.lwRegister(e.l), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(12.dp))
                            Text(lobbySpendText(e), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                        }
                        RegisterDetails(e, uri)
                    }
                    NoteInfo(S.lwHinweis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }),
    )

private fun lobbyListModel(eintraege: List<LobbyWelt.Eintrag>, offen: androidx.compose.runtime.MutableState<Set<String>>, uri: androidx.compose.ui.platform.UriHandler): ListenModell {
    return ListenModell(
        titel = S.lwTitel, gross = true, kern = null, immerOffen = true, info = S.lwHinweis,
        zeilen = eintraege.mapIndexed { zi, e ->
            ZeilenDaten(e.l) {
                val grau = MaterialTheme.colorScheme.onSurfaceVariant
                val auf = e.l in offen.value
                WithDivider(zi > 0) { Column(Modifier.fillMaxWidth().clickable { offen.value = if (e.l in offen.value) offen.value - e.l else offen.value + e.l }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    // Register on the left, amount on the right in the same row; the amount does not wrap
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(S.lwRegister(e.l), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text(lobbySpendText(e), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(8.dp))
                        ExpandArrow(auf)
                    }
                    if (auf) RegisterDetails(e, uri)
                } }
            }
        },
    )
}
