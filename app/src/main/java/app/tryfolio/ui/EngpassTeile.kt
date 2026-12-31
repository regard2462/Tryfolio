package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.Sanktionen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi

// [chokepoints] Parts shared by the sheet of a chokepoint, the sheet of a tension area and the world situation.

@Composable
internal fun DependencySectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp))
}

// Securities to tap (name from the catalogue); tickers without a catalogue entry are dropped.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SecuritiesList(symbole: List<String>, onOpen: (String) -> Unit) {
    val deutsch = I18n.locale.language == "de"
    val werte = remember(symbole, deutsch) {
        val k = Catalog.get()
        val namen = HashMap<String, String>()
        k.aktien.forEach { namen[it.s] = it.n }
        k.etfs.forEach { namen[it.s] = it.n }
        k.basiswerte.forEach { namen[it.s] = if (deutsch) it.nameDe else it.nameEn }
        symbole.mapNotNull { s -> namen[s]?.let { s to it } }
    }
    if (werte.isEmpty()) return
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((s, n) in werte) Text(
            n, style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            modifier = Modifier.textClick(0.dp) { onOpen(s) }.padding(vertical = 6.dp),
        )
    }
}

// Rows „Land, EU und USA“ for states under sanctions regimes (bundled lists of the EU and the USA). Empty if none is affected.
@Composable
internal fun SanctionRows(laender: List<String>, karte: GlobusKarte?, sl: Sanktionen.Liste?, onInfo: (Pair<String, String>) -> Unit) {
    if (sl == null || karte == null) return
    val deutsch = I18n.locale.language == "de"
    val rows = laender.mapNotNull { a3 ->
        val l = karte.landByA3(a3) ?: return@mapNotNull null
        val eu = sl.eu[l.a2].orEmpty()
        val us = sl.us[l.a2].orEmpty()
        if (eu.isEmpty() && us.isEmpty()) null else Triple(l.name(deutsch), eu.map { if (deutsch) it.de else it.en }, us)
    }
    if (rows.isEmpty()) return
    DependencySectionHeader(S.engSanktionen)
    for ((name, eu, us) in rows) {
        val wer = listOfNotNull(if (eu.isNotEmpty()) "EU" else null, if (us.isNotEmpty()) S.engUsa else null).joinToString(", ")
        KeyValueRow(name, wer, onClick = { onInfo(name to S.engSanctionInfo(eu.joinToString(" / "), us.joinToString(" / "))) })
    }
}

// Headlines: a tap opens the article as in the news. Without consent to Google News (or with the source switched off)
// instead of emptiness there is the same notice with a switch as in the current news (0.89).
@Composable
internal fun HeadlineList(meldungen: List<LaenderZusatz.Meldung>, oeffnen: ((String) -> Unit)? = null, onArtikel: (MarketApi.NewsItem) -> Unit) {
    // If the user changes a switch or gives consent, the spot is redrawn
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    ausWahl.size
    if (meldungen.isEmpty()) {
        if (app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) {
            DependencySectionHeader(S.engSchlagzeilen)
            GoogleNewsOffNote(oeffnen, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        }
        return
    }
    DependencySectionHeader(S.engSchlagzeilen)
    meldungen.forEachIndexed { i, m ->
        if (i > 0) SeparatorLine()
        NewsItemRow(
            m.titel, m.quelle, m.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) }.orEmpty(),
            { onArtikel(MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle)) },
            innen = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}
