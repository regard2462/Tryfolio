package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Behoerden
import app.tryfolio.market.BehoerdenRepository
import app.tryfolio.market.Catalog
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import androidx.compose.foundation.lazy.LazyListScope

// US stock according to the catalogue or, if the catalogue does not know it, a ticker without an exchange suffix with a dollar price.
internal fun isUsStock(symbol: String, waehrung: String?): Boolean {
    Catalog.loaded()?.aktien?.firstOrNull { it.s == symbol }?.let { return it.c == "US" }
    return !symbol.contains('.') && !symbol.startsWith("^") && waehrung == "USD"
}

// Section „Politik und Behoerden“ (politics and government agencies) on the page of a US stock: lobbying, laws,
// campaign contributions. Every row expands. Layoffs, patents and emissions are in their own components
// (FirmaEntlassungenKarte, FirmaPatenteKarte, FirmaEmissionenKarte). Who from Congress
// trades the security is under „Wer handelt den Wert“, short sales in a separate card (5.91).
@Composable
internal fun AgenciesCard(state: AppState, symbol: String, name: String, oeffnen: (String) -> Unit, merker: SeitenMerker? = null, industrie: String = "") {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val repo = state.behoerden
    val uri = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Read the bundled files (lobbying, all congressional filings) in the background: the first
    // time that is a few megabytes, on the main thread the page stuttered
    // Everything in the page's memo: when scrolling back nothing is read or fetched again
    var lobbyingGeladen by remembered<Behoerden.Lobbying?>(merker, "beh/lobbying") { null }
    var lobbyStand by remembered(merker, "beh/lobbyStand") { "" }
    var dateienGelesen by remembered(merker, "beh/dateien") { false }
    LaunchedEffect(symbol) {
        if (dateienGelesen) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            lobbyingGeladen = repo.lobbying?.firmen?.get(symbol)
            lobbyStand = repo.lobbying?.stand.orEmpty()
        }
        dateienGelesen = true
    }
    var spenden by remembered<BehoerdenRepository.Spenden?>(merker, "beh/spenden") { null }
    var spendenGeladen by remembered(merker, "beh/spendenGeladen") { false }
    val offenZustand = remembered(merker, "beh/offen") { emptySet<String>() }
    val offen by offenZustand
    val katalogName = remember(symbol, name) { Catalog.loaded()?.aktien?.firstOrNull { it.s == symbol }?.n ?: name }
    val suchname = remember(katalogName) { Behoerden.stemOf(katalogName) }
    // With an own key immediately, with the shared test key only on expanding
    val spendenLaden = settings.keyFec.isNotBlank() || "spenden" in offen
    LaunchedEffect(symbol, spendenLaden) {
        if (!spendenLaden || spendenGeladen) return@LaunchedEffect
        spenden = repo.donationsFor(suchname, settings.keyFec)
        spendenGeladen = true
    }

    @Composable
    fun Zeile(schluessel: String, titel: String, wert: String, inhalt: @Composable () -> Unit) {
        val auf = schluessel in offenZustand.value
        Column(Modifier.fillMaxWidth().clickable { offenZustand.value = if (auf) offenZustand.value - schluessel else offenZustand.value + schluessel }.padding(horizontal = 20.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(wert, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(6.dp))
                ExpandArrow(auf)
            }
            if (auf) Column(Modifier.padding(top = 4.dp)) { inhalt() }
        }
    }

    @Composable
    fun SmallText(text: String, link: String? = null, onClick: (() -> Unit)? = null) {
        val m = when {
            link != null -> Modifier.textClick(0.dp) { runCatching { uri.openUri(link) } }
            onClick != null -> Modifier.textClick(0.dp, onClick = onClick)
            else -> Modifier
        }
        DotSeparatedText(
            text, style = MaterialTheme.typography.bodySmall,
            color = if (link != null || onClick != null) LocalSignal.current.link else grau,
            modifier = m.padding(vertical = 2.dp),
        )
    }

    val praesidial = presidentialForSecurity(symbol, name, industrie, merker)
    val lobbying = lobbyingGeladen
    val hatEtwas = lobbying != null
    if (!hatEtwas && praesidial.isEmpty() && settings.keyFec.isBlank()) {
        ModelOutput(merker, "beh", null)
        return
    }
    val rows = ArrayList<ZeilenDaten>()
    // Notes on the sources and limits of the data are stated once behind the info icon at the section header
    val hinweise = ArrayList<String>()

    if (lobbying != null && lobbying.quartale.isNotEmpty()) {
        val letztes = lobbying.quartale.last()
        hinweise.add(S.bhLobbyingNote(Politik.dayOf(lobbyStand).takeIf { it > 0 }?.let { Fmt.date(it) } ?: lobbyStand))
        rows.add(ZeilenDaten("lobbying") { Zeile("lobbying", S.bhLobbying, S.bhPerQuarter(Fmt.compactDollar(letztes.b.toDouble()))) {
            lobbying.quartale.takeLast(6).reversed().forEach { q ->
                SmallText(S.bhQuarter(q.q, q.j, Fmt.compactDollar(q.b.toDouble()), q.f))
            }
            if (lobbying.themen.isNotEmpty()) SmallText(S.bhTopics(lobbying.themen.take(6).joinToString(", ") { S.bhTopic(it.c) }))
            lobbying.beispiele.firstOrNull()?.let { ExpandableText(S.bhQuote(it), Modifier.padding(vertical = 2.dp)) }
        } })
    }

    if (lobbying?.gesetze?.isNotEmpty() == true) {
        rows.add(ZeilenDaten("gesetze") { Zeile("gesetze", S.bwGesetze, S.bhBillsValue(lobbying.gesetze.size, 0)) {
            val jahr = lobbying.quartale.lastOrNull()?.j ?: app.tryfolio.engine.Uhr.heute().year
            lobbying.gesetze.forEach { g -> SmallText(S.bhBill(g.c, g.n), link = Behoerden.billUrl(g.c, jahr)) }
        } })
    }

    if (settings.keyFec.isNotBlank() || hatEtwas) {
        val s = spenden
        val wert = when {
            s?.summen != null -> S.bhDonationsValue(Fmt.compactDollar(s.summen.anKandidaten), s.zyklus)
            spendenGeladen -> "–"
            else -> ""
        }
        val gesperrt = spendenGeladen && s == null && repo.fecGesperrt
        hinweise.add(S.bhDonationsNote(settings.keyFec.isBlank()))
        if (!(spendenGeladen && s == null) || gesperrt) rows.add(ZeilenDaten("spenden") { Zeile("spenden", S.bhSpenden, wert) {
            when {
                s == null && !spendenGeladen -> SmallText(S.loading)
                gesperrt -> SmallText(S.bhSpendenLimit)
                s == null -> SmallText(S.bhKeinPac)
                else -> {
                    SmallText(s.pac.name)
                    s.summen?.let { SmallText(S.bhPacTotals(s.zyklus, Fmt.compactDollar(it.einnahmen), Fmt.compactDollar(it.anKandidaten))) }
                    s.empfaenger.forEach { (n, b) -> SmallText("$n  ${Fmt.compactDollar(b)}") }
                }
            }
        } })
    }

    if (praesidial.isNotEmpty()) {
        rows.add(ZeilenDaten("praesidial") { Zeile("praesidial", S.pdTitel, S.pdCount(praesidial.size)) {
            praesidial.forEach { (d, genannt) ->
                SmallText(presidentialMeta(d, genannt))
                SmallText(d.titel, link = d.adresse)
            }
        } })
    }
    ModelOutput(merker, "beh", ListenModell(titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true, kopf = { AgenciesHeader(hinweise) }))
}

internal fun LazyListScope.agenciesSection(merker: SeitenMerker) {
    listSection(merker, "beh")
}

// Header of the section; the notes on the source and limits of the data are behind the info icon
@Composable
private fun AgenciesHeader(hinweise: List<String>) {
    if (hinweise.isEmpty()) SectionHeader(S.bhTitel) else SectionHeaderWithInfo(S.bhTitel, S.bhTitel, hinweise.joinToString("\n\n"))
}
