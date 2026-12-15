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

// Marker der Wertpapierseite: Beim Aufklappen holt die Seite die Insider-Meldungen des Werts nach, wie es das Thema „Insider“
// im Hintergrund tut (SEC, BaFin, Register weiterer Laender). Ohne diesen Abruf zeigte die Zeile nur, was schon auf dem Geraet
// lag, und die Marker widersprachen dem Blatt dahinter. Gibt true zurueck, solange der Abruf laeuft. Je Wert einmal.
@Composable
internal fun markerNachladen(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean, offen: Boolean, aktiv: Boolean): Boolean {
    var laedt by remember(symbol, isin) { mutableStateOf(false) }
    var erledigt by remember(symbol, isin) { mutableStateOf(false) }
    LaunchedEffect(symbol, isin, offen, aktiv) {
        if (!offen || !aktiv || erledigt) return@LaunchedEffect
        laedt = true
        try {
            // [0.90] Derselbe Abruf wie beim Aufruf der Seite (InsiderNetzStand): hoechstens INSIDER_FRIST_MS, je Wert einmal
            InsiderNetzStand.sichern(symbol + "|" + isin) { insiderNachladen(state, symbol, isin, usWert, euInsider) }
        } finally {
            erledigt = true
            laedt = false
        }
    }
    return laedt
}

internal suspend fun insiderNachladen(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean) {
    // US-Meldungen, auch unter Auslandsnotierung (.DE, .F ...): die SEC kennt sie unter dem US-Kuerzel
    val usKuerzel = state.usKuerzel(symbol, isin)
    if (usWert || usKuerzel != null) runCatching { state.secLaden(symbol = usKuerzel ?: symbol) }
    runCatching { state.bafinLaden(netz = false) }
    if (isin.isNotBlank() && !isin.startsWith("US")) runCatching { state.bafinLaden(isin = isin) }
    if (!euInsider) return
    val boerse = InsiderWelt.ort(symbol, isin)
    if (boerse != null) {
        runCatching { state.weltLaden(symbol, isin) }
        return
    }
    if (isin.length != 12) return
    val land0 = EuInsider.landFuerIsin(isin)
        ?: app.tryfolio.market.InsiderBehoerde.sitzland(symbol, isin, app.tryfolio.market.Catalog.landVon(symbol), app.tryfolio.market.Gleif.land(isin))
            ?.takeIf { it in EuInsider.LAENDER || it == "GB" }
    for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
        val d = runCatching { state.euLaden(land, netz = false) }.getOrNull() ?: continue
        if (land0 == land || d.geschaefte.any { it.isin == isin }) runCatching { state.euLaden(land) }
    }
}
