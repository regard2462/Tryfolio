package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.engine.EreignisLink
import app.tryfolio.i18n.Runde6Texte
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch

// CIK, die die App schon kennt (gemerktes 8-K-Ergebnis, Insidermeldungen); ohne Abruf, null bei Werten ausserhalb der SEC.
internal fun AppState.bekannteCik(symbol: String): String? {
    AchtKAbruf.gemerkt(symbol)?.cik?.takeIf { it.isNotBlank() }?.let { return it }
    return sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.trimStart('0')?.takeIf { it.isNotBlank() }
}

// Zeilen unter den Terminen einer Aktie: Investor-Relations-Seite (oder Firmenwebseite) und bei US-Werten die SEC-Meldungen. Beide
// oeffnen im Browser. Ohne Adresse in den Daten der Firma steht nichts da.
@Composable
internal fun EreignisLinks(state: AppState, symbol: String, profile: MarketApi.Profile?) {
    // Krypto, Rohstoffe und Indizes haben keine Quartalsuebertragung einer Firma: kein Knopf zur Firmenwebseite
    if (app.tryfolio.market.Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.STOCK && app.tryfolio.market.Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.ETF) return
    val cik = remember(symbol) { state.bekannteCik(symbol) }
    // [0.86] Nennt die Quelle der Firma keine Investor-Relations-Seite, kommt die Webseite zusaetzlich aus Wikidata (P856); der Eintrag ist 30 Tage gemerkt
    val ohneSeite = profile != null && profile.irWebsite.isBlank()
    var wikidata by remember(symbol) { mutableStateOf<String?>(null) }
    LaunchedEffect(symbol, ohneSeite) {
        // Ohne bekannten Namen keine Suche: das Kuerzel allein koennte eine andere Firma treffen
        val firma = app.tryfolio.market.Symbols.find(symbol)?.name?.takeIf { it.isNotBlank() }
        if (ohneSeite && firma != null) wikidata = ohneAbbruch { state.firmaWikidata(firma) }.getOrNull()?.website?.takeIf { it.isNotBlank() }
    }
    val links = remember(symbol, profile?.irWebsite, profile?.website, cik, wikidata) { EreignisLink.links(profile?.irWebsite, profile?.website, cik, wikidata) }
    if (links.isEmpty()) return
    val uri = externeLinks()
    links.forEach { l ->
        NavRow(
            Runde6Texte.t(when (l.art) { EreignisLink.Art.IR -> "ev.ir"; EreignisLink.Art.FIRMA -> "ev.firma"; EreignisLink.Art.SEC -> "ev.sec" }),
            l.host,
        ) { uri.openUri(l.adresse) }
    }
}
