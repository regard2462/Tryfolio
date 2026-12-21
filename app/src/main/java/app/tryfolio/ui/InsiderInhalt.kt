package app.tryfolio.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.tryfolio.AppState
import app.tryfolio.engine.Signale
import app.tryfolio.i18n.S

// Content of the insider topic of a stock, once for all three entry points: the sheet behind the signals line, the sheet
// behind the item in „Chancen und Risiken“ (Opportunities and risks) and the topic in the background. Same order everywhere: filings
// (BaFin, registers of further countries, SEC with holdings), „Im Preis?“ on the most recent insider purchase, announced
// sales, compensation. With a memo (background) the cards hand their lines to the page's list
// (insiderAbschnitte), without a memo they draw in the sheet themselves. zeile: the sheet hangs off a 90-day line and
// shows its trend first, below it the twelve months. Major shareholders are only on the page, there under
// „Grosse Halter“ (Large holders) (grossaktionaerAbschnitte).
@Composable
internal fun InsiderInhalt(
    state: AppState, symbol: String, isin: String, name: String, usWert: Boolean, euInsider: Boolean,
    oeffnen: (String) -> Unit, merker: SeitenMerker? = null, zeile: Boolean = false,
) {
    val wirktDas = { oeffnen(CopyRouten.WIRKT_DAS) }
    // US securities under a foreign suffix (.DE, .F, .MI ...): the SEC knows them under the US ticker
    val usKuerzel = remember(symbol, isin) { state.usKuerzel(symbol, isin) }
    val sec = usWert || usKuerzel != null
    val secSymbol = usKuerzel ?: symbol
    BafinKarte(state, symbol, isin, name, merker = merker, zeile = zeile, mitGross = merker != null, onCluster = wirktDas)
    if (euInsider) EuInsiderKarte(state, symbol, isin, name, merker = merker, zeile = zeile, onCluster = wirktDas)
    if (sec) SecKarte(state, secSymbol, merker = merker, zeile = zeile, onCluster = wirktDas)
    if (merker == null) InsiderImPreis(state, symbol, isin, oeffnen = oeffnen)
    if (sec) {
        SecFormenKarte(state, secSymbol, merker = merker, mitHaltern = merker != null, firma = name)
        VerguetungKarte(state, secSymbol, merker = merker)
    }
}

// The lines of the insider topic in the page's list, in the order of InsiderInhalt.
internal fun LazyListScope.insiderAbschnitte(
    merker: SeitenMerker, state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean, oeffnen: (String) -> Unit,
) {
    listenAbschnitt(merker, "bafin-eigen")
    listenAbschnitt(merker, "bafin-einstieg")
    listenAbschnitt(merker, "bafin-verkauft")
    if (euInsider) euInsiderAbschnitt(merker)
    val sec = usWert || state.usKuerzel(symbol, isin) != null
    if (sec) secAbschnitte(merker)
    item(key = "insider-impreis", contentType = "impreis") { InsiderImPreis(state, symbol, isin, oeffnen = oeffnen) }
    if (sec) {
        listenAbschnitt(merker, "f144")
        listenAbschnitt(merker, "fnpx")
        verguetungAbschnitt(merker)
    }
}

// Major shareholders from the BaFin voting rights filings and from Schedule 13D/13G, in the topic „Grosse Halter“.
internal fun LazyListScope.grossaktionaerAbschnitte(merker: SeitenMerker, usWert: Boolean) {
    listenAbschnitt(merker, "bafin-gross")
    if (usWert) listenAbschnitt(merker, "f13")
}

// Sheet behind the insider line of the signals and the insider item in „Chancen und Risiken“.
@Composable
internal fun InsiderBlatt(
    state: AppState, symbol: String, isin: String, name: String, usWert: Boolean, euInsider: Boolean, oeffnen: (String) -> Unit, onDismiss: () -> Unit,
) {
    DetailBlatt(S.bwThema("FUEHRUNG"), name, onDismiss) {
        InsiderInhalt(state, symbol, isin, name, usWert, euInsider, oeffnen, zeile = true)
    }
}

// Sheet behind the Congress line of the signals and the Congress item in „Chancen und Risiken“: first the number of the
// line (90 days by the day of the filing, House and Senate), below it all groups over twelve months.
@Composable
internal fun KongressBlatt(
    state: AppState, symbol: String, name: String, usWert: Boolean, zeile: Signale.Kongress?, oeffnen: (String) -> Unit, onDismiss: () -> Unit,
) {
    DetailBlatt(S.copyWhoTitle, name, onDismiss) {
        zeile?.let { KeyValueRow(S.sgKongress, S.sgKaeufeVerkaeufe(it.kaeufe, it.verkaeufe)) }
        HandelndeAbschnitt(state, symbol, oeffnen, usWert = usWert, imBlatt = true)
    }
}
