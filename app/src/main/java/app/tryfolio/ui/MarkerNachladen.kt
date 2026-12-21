package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderWelt

// Markers of the security page: on expanding, the page fetches the security's insider filings, as the „Insider“ topic does
// in the background (SEC, BaFin, registers of further countries). Without this fetch the row only showed what was already on
// the device, and the markers contradicted the sheet behind it. Returns true while the fetch is running. Once per security.
@Composable
internal fun reloadMarkers(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean, offen: Boolean, aktiv: Boolean): Boolean {
    var laedt by remember(symbol, isin) { mutableStateOf(false) }
    var erledigt by remember(symbol, isin) { mutableStateOf(false) }
    LaunchedEffect(symbol, isin, offen, aktiv) {
        if (!offen || !aktiv || erledigt) return@LaunchedEffect
        laedt = true
        try {
            // [0.90] The same fetch as on opening the page (InsiderNetzStand): at most INSIDER_FRIST_MS, once per security
            InsiderNetzStand.backUp(symbol + "|" + isin) { reloadInsiderData(state, symbol, isin, usWert, euInsider) }
        } finally {
            erledigt = true
            laedt = false
        }
    }
    return laedt
}

internal suspend fun reloadInsiderData(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean) {
    // US filings, also under a foreign listing (.DE, .F ...): the SEC knows them under the US ticker
    val usKuerzel = state.usTicker(symbol, isin)
    if (usWert || usKuerzel != null) runCatching { state.loadSecInsiders(symbol = usKuerzel ?: symbol) }
    runCatching { state.loadBafin(netz = false) }
    if (isin.isNotBlank() && !isin.startsWith("US")) runCatching { state.loadBafin(isin = isin) }
    if (!euInsider) return
    val boerse = InsiderWelt.placeOffset(symbol, isin)
    if (boerse != null) {
        runCatching { state.loadWorldInsiders(symbol, isin) }
        return
    }
    if (isin.length != 12) return
    val land0 = EuInsider.countryForIsin(isin)
        ?: app.tryfolio.market.InsiderBehoerde.domicileCountry(symbol, isin, app.tryfolio.market.Catalog.countryOfSymbol(symbol), app.tryfolio.market.Gleif.countryOf(isin))
            ?.takeIf { it in EuInsider.LAENDER || it == "GB" }
    for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
        val d = runCatching { state.loadEuInsiders(land, netz = false) }.getOrNull() ?: continue
        if (land0 == land || d.geschaefte.any { it.isin == isin }) runCatching { state.loadEuInsiders(land) }
    }
}
