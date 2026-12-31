package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.AuslandStrom
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// 6-K and 20-F of foreign issuers in the event stream of the warning signs (market/AuslandStrom.kt): the rows are in the list of the
// 8-K warning signs of the security. Loading happens when the background is opened, only with contact details; the result stays remembered for twelve hours.
@Composable
internal fun foreignFlowModel(state: AppState, symbol: String, merker: SeitenMerker?): ListenModell? {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val sec by state.sec.collectAsStateWithLifecycle()
    var erg by remembered<AuslandStrom.Ergebnis?>(merker, "ausland/erg") { AuslandStrom.remembered(symbol) }
    var geladen by remembered(merker, "ausland/geladen") { false }
    LaunchedEffect(symbol, settings.secKontakt) {
        if (geladen) return@LaunchedEffect
        val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@LaunchedEffect
        try {
            val cik = sec?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null } ?: runCatching { state.ipoCik(symbol) }.getOrNull()
            if (cik != null) {
                erg = withContext(Dispatchers.Default) {
                    val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "ausland_gelesen.json")) }.getOrNull()
                    runCatching { AuslandStrom.loadFrom(symbol, cik, kennung, LocalDate.now(ZoneOffset.UTC), datei) }.getOrNull()
                } ?: erg
            }
        } finally {
            if (isActive) geladen = true
        }
    }
    val uri = LocalUriHandler.current
    return remember(erg) { erg?.takeIf { it.zeilen.isNotEmpty() }?.let { foreignHoldingsModel(it, uri) } }
}

// If the security also has 8-K warning signs, the rows of the 6-K and 20-F are below them in the same list.
internal fun combineForeignWithWarnings(warn: ListenModell?, ausland: ListenModell?, warnAnzahl: Int = 0): ListenModell? = when {
    ausland == null -> warn
    warn == null -> ausland
    else -> ListenModell(
        // The title counts the 6-K rows too
        titel = app.tryfolio.i18n.S.achtWarnTitle(warnAnzahl + ausland.zeilen.size), gross = warn.gross, kern = warn.kern, zeilen = warn.zeilen + ausland.zeilen,
        info = warn.info, widgetState = warn.widgetState, widget = warn.widget, immerOffen = true,
    )
}

private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

private fun foreignHoldingsModel(erg: AuslandStrom.Ergebnis, uri: androidx.compose.ui.platform.UriHandler): ListenModell {
    val liste = erg.zeilen
    val arten = liste.flatMap { AuslandStrom.kindsOfEntry(it) }.distinct().sortedBy { it.ordinal }
    return ListenModell(
        titel = Sec0712Texte.t("ausl.titel", liste.size.toString()), gross = true, kern = null,
        info = Sec0712Texte.t("ausl.info"), immerOffen = true,
        zeilen = liste.mapIndexed { zi, e ->
            ZeilenDaten("ausland-" + e.accession) { WithDivider(zi > 0) {
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { runCatching { uri.openUri(SecInsider.filingArchiveUrl(erg.cik, e.accession, e.datei)) } }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        AuslandStrom.kindsOfEntry(e).joinToString(", ") { Sec0712Texte.t("ausl.art." + it.name) },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (AuslandStrom.isSevere(e)) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface,
                    )
                    DotSeparatedRow(listOf(e.form, dayText(e.tag)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } }
        },
    )
}
