package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.InsiderBetraege
import app.tryfolio.engine.ListenKern
import app.tryfolio.i18n.S
import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.Investegate
import app.tryfolio.market.NasdaqNordic
import app.tryfolio.market.Politik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Insider transactions of a stock from the registers of further countries (Sweden, France, Netherlands, United Kingdom,
// Switzerland, India, Hong Kong, Australia, Nordics, Baltics, Czechia, Luxembourg, Italy, Cyprus and Hungary):
// insider trend and the latest transactions. Europe and Switzerland come from the country snapshots, the other countries
// are fetched per stock (Australia and India only via import, Hong Kong only as a link). For Canadian stocks there is
// only a link to SEDI. United Kingdom via Investegate and Nordics/Baltics via Nasdaq Nordic.
@Composable
// zeile: the card sits in the sheet behind a 90-day line and shows its trend first.
internal fun EuInsiderCard(
    state: AppState, symbol: String, isin: String, name: String = "", merker: SeitenMerker? = null, zeile: Boolean = false, onCluster: (() -> Unit)? = null,
) {
    val alle by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    // Since 5.91 also Sri Lanka, Oman and imported countries (via suffix or ISIN)
    val boerse = remember(symbol, isin) { InsiderWelt.placeOffset(symbol, isin) }
    // Until this loading ends the placeholder is shown; after that the content or, without transactions, really nothing
    var geladen by remembered<Boolean>(merker, "eu/$symbol/$isin/geladen") { false }
    LaunchedEffect(symbol, isin) {
        // Already loaded (page memo): do not fetch again when scrolling back
        if (geladen) return@LaunchedEffect
        try {
            if (boerse != null) {
                runCatching { state.loadWorldInsiders(symbol, isin) }
                return@LaunchedEffect
            }
            if (isin.length != 12) return@LaunchedEffect
            // MAR forms imported by the user (since 5.91) are in the country of the ISIN
            isin.take(2).uppercase().takeIf { it !in EuInsider.LAENDER }?.let { runCatching { state.loadEuInsiders(it, netz = false) } }
            // Only reload the register of the ISIN's country; without a known country check all without network (fewer flow updates)
            // Domicile first (InsiderBehoerde): also for an ISIN of a registry location or a depositary receipt
            val land0 = EuInsider.countryForIsin(isin)
                ?: app.tryfolio.market.InsiderBehoerde.domicileCountry(symbol, isin, app.tryfolio.market.Catalog.countryOfSymbol(symbol), app.tryfolio.market.Gleif.countryOf(isin))
                    ?.takeIf { it in EuInsider.LAENDER || it == "GB" }
            for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
                val d = runCatching { state.loadEuInsiders(land, netz = false) }.getOrNull() ?: continue
                if (land0 == land || d.geschaefte.any { it.isin == isin }) runCatching { state.loadEuInsiders(land) }
            }
        } finally {
            // Calls cancelled by the key change must not set the new flag prematurely
            if (isActive) geladen = true
        }
    }
    // Exchanges whose filings can only be viewed in the browser (5.92)
    val nurBrowser = remember(symbol, isin) { InsiderWelt.browserOnlyLink(symbol, isin) }
    // Country and transactions: fetched per stock or from a register that lists the stock (with several, the one with the
    // most). Computed off the main thread because the counting goes across all countries (5.93); symbol and ISIN
    // in the result briefly prevent data of the previous security when switching, bereit marks the end of the computation
    // Last result from the memo: when scrolling back the card is there immediately, the computation runs behind it
    val ergMerker = remembered(merker, "eu/$symbol/$isin/erg") { EuErgebnis("", "", emptyList(), symbol, isin) }
    val erg by produceState(ergMerker.value, alle, welt, symbol, isin) {
        value = withContext(Dispatchers.Default) {
            val r = welt[symbol]?.let { (l, liste) -> Triple(l, "", liste.sortedByDescending { it.d }) }
                ?: alle.values.filter { isin.isNotEmpty() }.maxByOrNull { l -> l.geschaefte.count { it.isin == isin } }
                    ?.let { l -> Triple(l.land, l.stand, l.geschaefte.filter { it.isin == isin }) }
                ?: Triple("", "", emptyList())
            EuErgebnis(r.first, r.second, r.third, symbol, isin, bereit = true)
        }
        ergMerker.value = value
    }
    val gueltig = erg.symbol == symbol && erg.isin == isin && erg.bereit
    val (land, stand, eigen) = if (gueltig) erg else EuErgebnis("", "", emptyList(), symbol, isin)
    // Until loading and computation end nothing is shown; after that content or, without transactions, really nothing
    val geld = rememberInsiderMoney(state)
    val links = appLinks()
    val landDaten = alle[land]
    val modell = remember(gueltig, geladen, symbol, isin, land, eigen, landDaten, welt, nurBrowser, geld, boerse, zeile) {
        if (!geladen || !gueltig) return@remember null
        fun specialStage(inhalt: @Composable () -> Unit) = ListenModell("", false, null, emptyList(), kopf = inhalt)
        // Canada: snapshot from the SEDI weekly reports; if the stock is not in it, the link to SEDI remains
        if (boerse?.first == "CA" && welt[symbol]?.second.isNullOrEmpty()) return@remember specialStage { SediNote() }
        if (eigen.isEmpty()) {
            // 5.95: United Kingdom via Investegate, Nordics and Baltics via Nasdaq Nordic, Hungary as links (MNB)
            if (nurBrowser == "GB") Investegate.ticker(symbol)?.let { t -> return@remember specialStage { InvestegateCard(state, t) } }
            if (boerse?.first == "HU") {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember specialStage { MnbCard(state, firma) }
            }
            if (nurBrowser != null && nurBrowser in NasdaqNordic.LAENDER) {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember specialStage { NasdaqNordicCard(state, nurBrowser, firma) }
            }
            return@remember nurBrowser?.let { b -> specialStage { InsiderBrowserNote(b) } }
        }
        euInsiderModel(state, land, stand, eigen, landDaten, geld, links, zeile, onCluster)
    }
    if (modell != null && modell.zeilen.isNotEmpty()) NennQuellen.regulatorLink(land)?.let { ReportSources(it) }
    ModelOutput(merker, "eu", modell)
    // Buyers who according to filings still hold and are below their entry (0.78); only stocks in the trading currency
    val kurse by state.quotes.collectAsStateWithLifecycle()
    val waehrung = kurse[symbol]?.nativeCurrency.orEmpty()
    val handel = remember(eigen, symbol, waehrung) {
        eigen.filter { it.i.equals("Aktie", true) }.mapNotNull {
            app.tryfolio.engine.CopyUebersicht.insiderTrade(it.person, symbol, it.kauf, it.verkauf, it.d, it.wert, it.preis, it.w, waehrung, it.anzeigeName)
        }
    }
    InsiderEntryCard(state, symbol, "eu", handel, waehrung, merker)
}

internal fun LazyListScope.euInsiderSection(merker: SeitenMerker) {
    listSection(merker, "eu")
    listSection(merker, "eu-einstieg")
    listSection(merker, "eu-verkauft")
}

private fun euInsiderModel(
    state: AppState, land: String, stand: String, eigen: List<EuInsider.Geschaeft>, landDaten: EuInsider.Datei?, geld: InsiderGeld, links: androidx.compose.ui.platform.UriHandler,
    zeile: Boolean = false, onCluster: (() -> Unit)? = null,
): ListenModell {
    fun amountFor(v: Double, w: String) = Fmt.textWithSymbol(Fmt.compact(v), Derivatives.currencySymbol(w))
    fun dayOf(iso: String) = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    // One-year period (since 5.93); if it contains no filing, the latest filings remain
    val ab = InsiderBetraege.fromDay(java.time.LocalDate.now())
    val imJahr = eigen.filter { it.d >= ab }
    val liste = imJahr.ifEmpty { eigen }
    val trend = EuInsider.trend(liste, ab)
    // In the sheet behind a 90-day row its trend first (same window, same counting)
    val kurz = if (zeile) EuInsider.trend(eigen, app.tryfolio.engine.Signale.insiderStartDate(null, app.tryfolio.engine.Uhr.heute())) else null
    val kaeufe = liste.filter { it.kauf }
    val verkaeufe = liste.filter { it.verkauf }
    val w = liste.firstOrNull { it.w.isNotBlank() }?.w.orEmpty()
    // Sources without a price (Oman) have no totals
    val ohneBetrag = land in InsiderWelt.NEU && liste.none { it.wert > 0 }
    fun amountsOf(l: List<EuInsider.Geschaeft>) = l.filter { it.wert > 0 }.map { geld.convertAmount(it.wert, it.w) }
    // Totals in the display currency; without the required rate in the currency of the filings
    fun totalOf(l: List<EuInsider.Geschaeft>): String {
        val b = amountsOf(l)
        val s = InsiderBetraege.totalOf(b, geld.ziel)
        val fehlt = InsiderBetraege.countWithoutRate(b, geld.ziel)
        if (s > 0 || b.isEmpty()) return Fmt.textWithSymbol(Fmt.compact(s), Derivatives.currencySymbol(geld.ziel)) + if (fehlt > 0) " " + S.vdWithoutPrice(fehlt) else ""
        val andere = b.count { it.second != w }
        return amountFor(l.filter { it.w == w }.sumOf { it.wert }, w) + if (andere > 0) " " + S.vdWithoutPrice(andere) else ""
    }
    // Without a filing within the year older ones are shown: then without a period
    val zusammen = if (ohneBetrag) null
        else if (imJahr.isEmpty()) S.vdSummaryOlder(kaeufe.size, totalOf(kaeufe), verkaeufe.size, totalOf(verkaeufe))
        else S.vdSummary(kaeufe.size, totalOf(kaeufe), verkaeufe.size, totalOf(verkaeufe))
    // First real purchases and sales; grants and the like only if there is nothing else
    val gezeigt = liste.filter { it.kauf || it.verkauf }.ifEmpty { liste }
    val zeilen = gezeigt.mapIndexed { i, g ->
        ZeilenDaten("$i") { WithDivider(i > 0) {
            // Amount in the display currency, original currency below
            val (betragText, orig) = if (g.wert > 0) geld.text(g.wert, g.w)
                else if (ohneBetrag && g.n > 0) S.f144Shares(Fmt.compact(g.n)) to null else "–" to null
            InsiderZeile(
                // Swiss filings name no names, then the role is at the top
                name = g.anzeigeName.ifBlank { S.euRole(g.r) },
                angaben = if (land == "OM") {
                    listOf(listOf(S.omShare(g.t), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString("  "))
                } else {
                    listOf(
                        // For closely associated persons the manager is already in the name
                        if (app.tryfolio.market.Nahestehend.isWarHeadline(g.p)) "" else g.fuer,
                        // The title „Nahestehende Person von ...“ (Closely associated person of ...) already names the role: below it only the transaction type
                        listOf(if (g.p.isBlank()) g.t else if (app.tryfolio.market.Nahestehend.isWarHeadline(g.p)) "" else S.euRole(g.r), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString("  "),
                    )
                },
                kauf = g.kauf,
                verkauf = g.verkauf,
                betrag = betragText,
                datum = dayOf(g.d),
                zusatz = orig,
                onClick = euInsiderLink(g)?.let { url ->
                    { runCatching { links.openUri(url) } }
                },
            )
        } }
    }
    val notiz = S.insiderNote(land, if (stand.isBlank()) "" else dayOf(stand))
    return ListenModell(
        titel = if (ListenKern.isWorthNetting(zeilen.size)) S.kernMeldungen else "",
        gross = false,
        kern = if (ohneBetrag) KernZeile(listOf(KernTeil(S.coreBuys(kaeufe.size), if (kaeufe.isNotEmpty()) 1.0 else 0.0), KernTeil(S.coreSales(verkaeufe.size), if (verkaeufe.isNotEmpty()) -1.0 else 0.0)))
        else filingsSummary(kaeufe.size, verkaeufe.size, sumOrNull(amountsOf(kaeufe), geld.ziel), sumOrNull(amountsOf(verkaeufe), geld.ziel), geld.ziel, imJahr.isNotEmpty()),
        zeilen = zeilen,
        kopf = {
            Column {
                // Oman reports holders from 5 %, not necessarily management
                SectionHeader(if (land == "OM") S.omTitel else S.vdKarteTitel)
                if (land == "OM") InfoRow(null, S.omTitel, S.omHinweis)
                landDaten?.takeIf { it.stand.isNotBlank() }?.let { InsiderDataState(it.stand, it.gapIn()) }
                InsiderTrends(kurz, trend, onCluster)
            }
        },
        vorspann = zusammen?.let { z -> { Text(z, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } },
        nachspann = {
            Text(
                notiz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        },
    )
}

// Canada: SEDI can only be queried in the browser.
@Composable
private fun SediNote() {
    val links = appLinks()
    Column {
        SectionHeader(S.vdKarteTitel)
        Text(S.euSedi, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(
            S.euSediLink, style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            modifier = Modifier.textClick(20.dp) { runCatching { links.openUri(InsiderWelt.SEDI) } }.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

// Authority link of a filing: not clickable for closely associated private persons.
internal fun euInsiderLink(g: EuInsider.Geschaeft): String? =
    g.q.takeIf { it.isNotBlank() && !app.tryfolio.market.Nahestehend.isWarHeadline(g.p) }

// Country, snapshot and transactions of a stock from the card's computation; symbol and ISIN are included so that data of the
// previous security never appears briefly when switching, bereit only after the computation.
private data class EuErgebnis(
    val land: String, val stand: String, val eigen: List<EuInsider.Geschaeft>, val symbol: String, val isin: String, val bereit: Boolean = false,
)
