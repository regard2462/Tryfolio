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
import app.tryfolio.market.rethrowCancellation

// CIK the app already knows (memoized 8-K result, insider filings); without a fetch, null for securities outside the SEC.
internal fun AppState.knownCik(symbol: String): String? {
    AchtKAbruf.remembered(symbol)?.cik?.takeIf { it.isNotBlank() }?.let { return it }
    return sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.trimStart('0')?.takeIf { it.isNotBlank() }
}

// Rows below a stock's events: investor relations page (or company website) and for US securities the SEC filings. Both
// open in the browser. Without an address in the company's data nothing is shown.
@Composable
internal fun EventLinks(state: AppState, symbol: String, profile: MarketApi.Profile?) {
    // Crypto, commodities and indices have no quarterly broadcast by a company: no button to the company website
    if (app.tryfolio.market.Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.STOCK && app.tryfolio.market.Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.ETF) return
    val cik = remember(symbol) { state.knownCik(symbol) }
    // [0.86] If the company's source names no investor relations page, the website additionally comes from Wikidata (P856); the entry is memoized for 30 days
    val ohneSeite = profile != null && profile.irWebsite.isBlank()
    var wikidata by remember(symbol) { mutableStateOf<String?>(null) }
    LaunchedEffect(symbol, ohneSeite) {
        // Without a known name no search: the ticker alone could hit a different company
        val firma = app.tryfolio.market.Symbols.find(symbol)?.name?.takeIf { it.isNotBlank() }
        if (ohneSeite && firma != null) wikidata = rethrowCancellation { state.companyWikidata(firma) }.getOrNull()?.website?.takeIf { it.isNotBlank() }
    }
    val links = remember(symbol, profile?.irWebsite, profile?.website, cik, wikidata) { EreignisLink.links(profile?.irWebsite, profile?.website, cik, wikidata) }
    if (links.isEmpty()) return
    val uri = externalLinks()
    links.forEach { l ->
        NavRow(
            Runde6Texte.t(when (l.art) { EreignisLink.Art.IR -> "ev.ir"; EreignisLink.Art.FIRMA -> "ev.firma"; EreignisLink.Art.SEC -> "ev.sec" }),
            l.host,
        ) { uri.openUri(l.adresse) }
    }
}
