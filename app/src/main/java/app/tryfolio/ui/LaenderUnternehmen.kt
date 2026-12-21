package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.launch

// Start of the address up to the end of the host, for the source line of exchanges with their own fetch
private fun originOf(adresse: String): String {
    val i = adresse.indexOf("://")
    if (i < 0) return adresse
    val j = adresse.indexOf('/', i + 3)
    return (if (j < 0) adresse else adresse.substring(0, j)) + "/"
}

// Sections companies (treemap, list, industries) and Wikipedia in the country sheet. The country data is in the country section.
@Composable
internal fun CountryCompanies(state: AppState, land: GlobusLand, onOpen: (String) -> Unit) {
    val a2 = land.a2
    if (a2.isEmpty()) return
    // [0.78] The remembered state is there immediately: when the sheet comes back after a stock page, the section has its
    // full height right away and the page stays in place
    var wiki by remember(land) { mutableStateOf(state.cachedGlobeWiki(a2)) }
    var firmen by remember(land) { mutableStateOf(state.cachedGlobeCompanies(a2)) }
    var firmenGeladen by remember(land) { mutableStateOf(firmen != null) }
    // Counter: after a taken-over page (self-fetch) the companies are read anew
    var neuLaden by remember(land) { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(land) {
        rethrowCancellation { state.globeWiki(a2) }.getOrNull()?.let { wiki = it }
    }
    androidx.compose.runtime.LaunchedEffect(land, neuLaden) {
        val neu = rethrowCancellation { state.globeCompanies(a2) }
        if (neu.isSuccess || firmen == null) firmen = neu.getOrNull()
        firmenGeladen = true
    }
    CompaniesBlock(state, land, firmen, firmenGeladen, onOpen, onSelbst = { neuLaden++ })
    WikiBlock(wiki)
}

// Extract from the Wikipedia article on the economy, expandable; plus read more and the country article. Wikipedia requires the licence statement.
@Composable
private fun WikiBlock(w: AppState.GlobusWiki?) {
    if (w == null) return
    var artikel by remember(w) { mutableStateOf<Pair<String, String>?>(null) }
    val mitText = w.text.isNotBlank() && w.artikel.isNotBlank()
    val mitLand = w.landArtikel.isNotBlank() && w.landTitel.isNotBlank()
    if (!mitText && !mitLand) return
    // [0.78] Without an economy article and without an economy section there is only the link to the country article
    CountrySection(S.globusWikiTitel, "wiki", startOffen = false) {
        if (mitText) {
            LbParagraph(w.text)
            Text(
                S.globusWeiterlesen, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable { artikel = w.titel to w.artikel }.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        if (mitLand) Text(
            S.globusCountryArticle(w.landTitel), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable { artikel = w.landTitel to w.landArtikel }.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        // The extract is abridged: title, licence with link and note on the abridgement
        if (mitText) ReportWikiSources(w.artikel, w.titel)
    }
    artikel?.let { (titel, adresse) ->
        NewsSheet(
            MarketApi.NewsItem(title = titel, link = adresse, published = 0L, source = "Wikipedia"),
            onDismiss = { artikel = null }, actionsTop = true, wikipedia = true,
        )
    }
}

// Largest companies: treemap of the listed ones (area market capitalisation, colour daily change), below it the list and the industries
// as a ring; the unlisted and further companies are expandable.
@Composable
private fun CompaniesBlock(state: AppState, land: GlobusLand, f: AppState.GlobusFirmen?, geladen: Boolean, onOpen: (String) -> Unit, onSelbst: () -> Unit) {
    val a2 = land.a2
    val alle = remember(a2) { state.globePrivateCompanies(a2) }
    val privat = remember(alle) { alle.filter { it.geprueft } }
    val weitere = remember(alle) { alle.filterNot { it.geprueft } }
    val hat = remember(a2) { state.hasGlobeCompanies(a2) }
    val zeilen = f?.zeilen.orEmpty()
    if (zeilen.isEmpty() && privat.isEmpty() && weitere.isEmpty() && (geladen || !hat) && app.tryfolio.engine.Boersenlinks.forItem(a2) == null) return
    var info by remember(a2) { mutableStateOf<Pair<String, String>?>(null) }
    var firma by remember(a2) { mutableStateOf<FirmaDaten?>(null) }
    var mehr by rememberSheetState("firmen.mehr") { false }
    // [0.73] Company without a stock page: sheet with the details; Russian companies show price and history of the Moscow Exchange.
    // With a Yahoo ticker the tap stays on the stock page.
    fun openCompanySheet(name: String, branche: String, boerse: String, staat: Boolean, wert: Double?, jahr: Int?, kontext: String) {
        firma = FirmaDaten(name, branche, boerse, staat, wert, jahr, land, kontext)
    }
    CountrySection(S.globusUnternehmenTitel, "firmen") {
        if (zeilen.isNotEmpty() || (!geladen && hat)) {
            val t = S.globusBoersennotiert
            Text(
                t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable { info = t to S.globusInfoGelistet }.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (zeilen.isEmpty()) Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            val mitWert = zeilen.filter { (it.boersenwert ?: 0.0) > 0.0 }
            if (mitWert.size >= 3 && f?.ohneWerte != true) {
                // Each company once (LaenderFirmen.rangliste); the tile gives the full name or the ticker, never a part of it
                val oeffnen by androidx.compose.runtime.rememberUpdatedState(onOpen)
                val kacheln = remember(mitWert) {
                    mitWert.map { z ->
                        val k = z.kandidat
                        FirmaKachel(HeatmapBeschriftung.companyTicker(k.symbol, k.kennung), k.name, z.boersenwert ?: 0.0, z.aenderung, z.kgv) {
                            val ziel = k.symbol.ifBlank { app.tryfolio.market.KursQuellen.symbolForCountry(a2, k.kennung).orEmpty() }
                            if (ziel.isNotBlank()) oeffnen(ziel)
                            else openCompanySheet(k.name, k.branche, k.boerse, k.staat, z.boersenwert, z.jahr, S.globusFirmaKeinVerlauf)
                        }
                    }
                }
                CompanyTreemap(kacheln)
                // The heatmap's legend itself names area and colour; only the third line (P/E) needs a sentence
                if (mitWert.any { HeatmapBeschriftung.validPe(it.kgv) != null }) LbNote(app.tryfolio.i18n.DiagrammTexte.t("tm.kgv"))
            }
            val sichtbar = if (mehr) zeilen else zeilen.take(5)
            // The common year of the market values is stated once above, on the row only a differing one
            val hauptJahr = remember(zeilen) { zeilen.filter { it.boersenwert != null }.mapNotNull { it.jahr }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key }
            if (hauptJahr != null) LbNote(S.globusMarketCapYear(hauptJahr))
            for ((zi, z) in sichtbar.withIndex()) {
                val k = z.kandidat
                CompanyRow(k.name, k.branche, k.staat, z.boersenwert, z.aenderung, {
                    val ziel = k.symbol.ifBlank { app.tryfolio.market.KursQuellen.symbolForCountry(a2, k.kennung).orEmpty() }
                    if (ziel.isNotBlank()) onOpen(ziel)
                    else openCompanySheet(k.name, k.branche, k.boerse, k.staat, z.boersenwert, z.jahr, S.globusFirmaKeinVerlauf)
                }, k.boerse, z.jahr?.takeIf { it != hauptJahr }, trenner = zi > 0)
            }
            if (zeilen.size > 5) ListArrow(mehr, label = if (mehr) S.less else S.bbAll(zeilen.size)) { mehr = !mehr }
            if (f?.ohneWerte == true) LbNote(S.globusFirmenOhneWerte)
        }
        // Self-loaded page with only one total value
        f?.gesamt?.let { (wert, quelle) -> LbParagraph(S.globusMarketCapTotal(Fmt.compactMoney(wert), quelle)) }
        // Exchanges without their own fetch: the price or market page for humans in the built-in browser, like the row of the Federal Foreign Office
        // With self-fetch (only where the app has its own browser) the page opens in the app's browser, the person then takes it over.
        app.tryfolio.engine.Boersenlinks.forItem(a2)?.let { l ->
            val uri = appLinks()
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var offen by remember(a2) { mutableStateOf(false) }
            val imBrowser = l.selbst && app.tryfolio.plattform.sourcesInBrowser()
            Text(
                S.globusExchangePrices(l.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable { if (imBrowser) offen = true else runCatching { uri.openUri(l.adresse) } }.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            if (offen) InAppPage(
                l, onZu = { offen = false },
                onSeite = { html ->
                    offen = false
                    scope.launch {
                        val n = state.adoptScrapedGlobePage(a2, html)
                        state.showToast(if (n < 0) S.globusSelbstLeer else S.globusSelfLoadDone(n))
                        if (n >= 0) onSelbst()
                    }
                },
            )
        }
        // Industries: share of the largest industries in the market capitalisation of the covered companies as a ring
        f?.branchen?.takeIf { it.isNotEmpty() }?.let { b ->
            CountrySection(S.globusBranchenTitel, "branchen", tief = true) {
                val rest = 100.0 - b.sumOf { it.anteil * 100 }
                val teile = b.mapIndexed { i, a ->
                    RingTeil(S.industryName(a.branche), a.anteil * 100, Kategorie.colorFor(i), Fmt.pct(a.anteil * 100, 1)) {
                        info = S.industryName(a.branche) to S.globusInfoSectors(f.branchenFirmen)
                    }
                }.toMutableList()
                if (rest >= 2.0) teile += RingTeil(S.lbUebrige, rest, MaterialTheme.colorScheme.outlineVariant, Fmt.pct(rest, 1))
                RingChart(teile)
            }
        }
        if (privat.isNotEmpty()) CountrySection(S.globusNichtBoersennotiert, "firmen-privat", startOffen = false, tief = true) {
            for ((zi, p) in privat.withIndex()) CompanyRow(p.name, p.branche, p.staat, null, null, { openCompanySheet(p.name, p.branche, "", p.staat, null, null, S.globusInfoNichtGelistet) }, trenner = zi > 0)
            LbNote(S.globusInfoNichtGelistet)
        }
        if (weitere.isNotEmpty()) CountrySection(S.globusWeitereFirmen, "firmen-weitere", startOffen = false, tief = true) {
            for ((zi, p) in weitere.withIndex()) CompanyRow(p.name, p.branche, false, null, null, { openCompanySheet(p.name, p.branche, "", false, null, null, S.globusInfoWeitere) }, trenner = zi > 0)
            LbNote(S.globusInfoWeitere)
        }
        val quellen = ArrayList<Pair<String, String>>()
        if (f?.yahoo == true) quellen += LaenderQuellen.yahooFeedUrl()
        if (f?.moex == true) quellen += S.boerseMoskau to "https://www.moex.com/"
        f?.quellen?.forEach { q ->
            val bf = app.tryfolio.engine.Boersenfeeds
            val url = bf.sourcesBelongingTo(a2).firstOrNull { it.name == q }?.adresse ?: when (q) {
                bf.DHAKA_NAME -> "https://www.dse.com.bd/"
                bf.CHITTAGONG_NAME -> "https://www.cse.com.bd/"
                else -> app.tryfolio.engine.Boersenlinks.forItem(a2)?.adresse
            }
            if (url != null) quellen += q to originOf(url)
        }
        if (f?.wikidata == true) quellen += LaenderQuellen.wikipediaOf()
        if (f?.wikidata == true || privat.isNotEmpty() || weitere.isNotEmpty() || zeilen.isNotEmpty()) quellen += LaenderQuellen.wikidata()
        SourceBar(quellen.distinctBy { it.first })
    }
    info?.let { (t, x) -> MarketInfoSheet(t, x) { info = null } }
    firma?.let { CompanyInfoSheet(state, it) { firma = null } }
}

// One company: name, below it exchange, industry and state company; on the right market capitalisation and daily change at the height of the first
// line. Name and addition are shown in full and wrap if space is short. Without onClick not tappable.
@Composable
private fun CompanyRow(name: String, branche: String, staat: Boolean, wert: Double?, aenderung: Double?, onClick: (() -> Unit)?, boerse: String = "", jahr: Int? = null, trenner: Boolean = false) {
    val signal = LocalSignal.current
    val zusatz = listOfNotNull(boerse.takeIf { it.isNotBlank() }, branche.takeIf { it.isNotBlank() }?.let { S.industryName(it) }, S.globusStaatsfirma.takeIf { staat }).joinToString(", ")
    // Name and addition are shown in full and wrap as needed; the value stays on the right at the height of the first line
    WithDivider(trenner) { Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (zusatz.isNotEmpty()) Text(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (wert != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.compactMoney(wert) + (jahr?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                if (aenderung != null) Text(
                    Fmt.signedPct(aenderung), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                    color = if (aenderung >= 0) signal.up else signal.down,
                )
            }
        }
    } }
}

// Page of an exchange in the app's browser (self-fetch): the person operates the page themselves, including any check by the page, and then taps
// "Seite uebernehmen" (take over page); the app reads the loaded HTML. Nothing is solved automatically or loaded in the background.
@Composable
internal fun InAppPage(l: app.tryfolio.engine.Boersenlinks.Link, onZu: () -> Unit, onSeite: (String) -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onZu,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                ScreenHeader(l.name, null, onBack = onZu)
                Text(S.globusSelbstHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                app.tryfolio.plattform.SourcesBrowser(
                    l.adresse, listOf("html"), "", Modifier.weight(1f).fillMaxWidth(),
                    onDatei = { _, daten -> onSeite(daten.toString(Charsets.UTF_8)) },
                    onFehler = onZu,
                    onSchliessen = onZu,
                )
            }
        }
    }
}
