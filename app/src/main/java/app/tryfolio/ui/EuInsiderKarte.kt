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
internal fun EuInsiderKarte(
    state: AppState, symbol: String, isin: String, name: String = "", merker: SeitenMerker? = null, zeile: Boolean = false, onCluster: (() -> Unit)? = null,
) {
    val alle by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    // Since 5.91 also Sri Lanka, Oman and imported countries (via suffix or ISIN)
    val boerse = remember(symbol, isin) { InsiderWelt.ort(symbol, isin) }
    // Until this loading ends the placeholder is shown; after that the content or, without transactions, really nothing
    var geladen by gemerkt<Boolean>(merker, "eu/$symbol/$isin/geladen") { false }
    LaunchedEffect(symbol, isin) {
        // Already loaded (page memo): do not fetch again when scrolling back
        if (geladen) return@LaunchedEffect
        try {
            if (boerse != null) {
                runCatching { state.weltLaden(symbol, isin) }
                return@LaunchedEffect
            }
            if (isin.length != 12) return@LaunchedEffect
            // MAR forms imported by the user (since 5.91) are in the country of the ISIN
            isin.take(2).uppercase().takeIf { it !in EuInsider.LAENDER }?.let { runCatching { state.euLaden(it, netz = false) } }
            // Only reload the register of the ISIN's country; without a known country check all without network (fewer flow updates)
            // Domicile first (InsiderBehoerde): also for an ISIN of a registry location or a depositary receipt
            val land0 = EuInsider.landFuerIsin(isin)
                ?: app.tryfolio.market.InsiderBehoerde.sitzland(symbol, isin, app.tryfolio.market.Catalog.landVon(symbol), app.tryfolio.market.Gleif.land(isin))
                    ?.takeIf { it in EuInsider.LAENDER || it == "GB" }
            for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
                val d = runCatching { state.euLaden(land, netz = false) }.getOrNull() ?: continue
                if (land0 == land || d.geschaefte.any { it.isin == isin }) runCatching { state.euLaden(land) }
            }
        } finally {
            // Calls cancelled by the key change must not set the new flag prematurely
            if (isActive) geladen = true
        }
    }
    // Exchanges whose filings can only be viewed in the browser (5.92)
    val nurBrowser = remember(symbol, isin) { InsiderWelt.nurBrowser(symbol, isin) }
    // Country and transactions: fetched per stock or from a register that lists the stock (with several, the one with the
    // most). Computed off the main thread because the counting goes across all countries (5.93); symbol and ISIN
    // in the result briefly prevent data of the previous security when switching, bereit marks the end of the computation
    // Last result from the memo: when scrolling back the card is there immediately, the computation runs behind it
    val ergMerker = gemerkt(merker, "eu/$symbol/$isin/erg") { EuErgebnis("", "", emptyList(), symbol, isin) }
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
    val geld = rememberInsiderGeld(state)
    val links = appLinks()
    val landDaten = alle[land]
    val modell = remember(gueltig, geladen, symbol, isin, land, eigen, landDaten, welt, nurBrowser, geld, boerse, zeile) {
        if (!geladen || !gueltig) return@remember null
        fun sonder(inhalt: @Composable () -> Unit) = ListenModell("", false, null, emptyList(), kopf = inhalt)
        // Canada: snapshot from the SEDI weekly reports; if the stock is not in it, the link to SEDI remains
        if (boerse?.first == "CA" && welt[symbol]?.second.isNullOrEmpty()) return@remember sonder { SediHinweis() }
        if (eigen.isEmpty()) {
            // 5.95: United Kingdom via Investegate, Nordics and Baltics via Nasdaq Nordic, Hungary as links (MNB)
            if (nurBrowser == "GB") Investegate.ticker(symbol)?.let { t -> return@remember sonder { InvestegateKarte(state, t) } }
            if (boerse?.first == "HU") {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember sonder { MnbKarte(state, firma) }
            }
            if (nurBrowser != null && nurBrowser in NasdaqNordic.LAENDER) {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember sonder { NasdaqNordicKarte(state, nurBrowser, firma) }
            }
            return@remember nurBrowser?.let { b -> sonder { InsiderBrowserHinweis(b) } }
        }
        euModell(state, land, stand, eigen, landDaten, geld, links, zeile, onCluster)
    }
    if (modell != null && modell.zeilen.isNotEmpty()) NennQuellen.aufsicht(land)?.let { QuellenMelden(it) }
    ModellAusgabe(merker, "eu", modell)
    // Buyers who according to filings still hold and are below their entry (0.78); only stocks in the trading currency
    val kurse by state.quotes.collectAsStateWithLifecycle()
    val waehrung = kurse[symbol]?.nativeCurrency.orEmpty()
    val handel = remember(eigen, symbol, waehrung) {
        eigen.filter { it.i.equals("Aktie", true) }.mapNotNull {
            app.tryfolio.engine.CopyUebersicht.insiderGeschaeft(it.person, symbol, it.kauf, it.verkauf, it.d, it.wert, it.preis, it.w, waehrung, it.anzeigeName)
        }
    }
    InsiderEinstiegKarte(state, symbol, "eu", handel, waehrung, merker)
}

internal fun LazyListScope.euInsiderAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "eu")
    listenAbschnitt(merker, "eu-einstieg")
    listenAbschnitt(merker, "eu-verkauft")
}

private fun euModell(
    state: AppState, land: String, stand: String, eigen: List<EuInsider.Geschaeft>, landDaten: EuInsider.Datei?, geld: InsiderGeld, links: androidx.compose.ui.platform.UriHandler,
    zeile: Boolean = false, onCluster: (() -> Unit)? = null,
): ListenModell {
    fun betrag(v: Double, w: String) = Fmt.mitSymbol(Fmt.compact(v), Derivatives.currencySymbol(w))
    fun tag(iso: String) = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    // One-year period (since 5.93); if it contains no filing, the latest filings remain
    val ab = InsiderBetraege.abTag(java.time.LocalDate.now())
    val imJahr = eigen.filter { it.d >= ab }
    val liste = imJahr.ifEmpty { eigen }
    val trend = EuInsider.trend(liste, ab)
    // In the sheet behind a 90-day row its trend first (same window, same counting)
    val kurz = if (zeile) EuInsider.trend(eigen, app.tryfolio.engine.Signale.insiderAb(null, app.tryfolio.engine.Uhr.heute())) else null
    val kaeufe = liste.filter { it.kauf }
    val verkaeufe = liste.filter { it.verkauf }
    val w = liste.firstOrNull { it.w.isNotBlank() }?.w.orEmpty()
    // Sources without a price (Oman) have no totals
    val ohneBetrag = land in InsiderWelt.NEU && liste.none { it.wert > 0 }
    fun betraege(l: List<EuInsider.Geschaeft>) = l.filter { it.wert > 0 }.map { geld.umrechnen(it.wert, it.w) }
    // Totals in the display currency; without the required rate in the currency of the filings
    fun summe(l: List<EuInsider.Geschaeft>): String {
        val b = betraege(l)
        val s = InsiderBetraege.summe(b, geld.ziel)
        val fehlt = InsiderBetraege.ohneKurs(b, geld.ziel)
        if (s > 0 || b.isEmpty()) return Fmt.mitSymbol(Fmt.compact(s), Derivatives.currencySymbol(geld.ziel)) + if (fehlt > 0) " " + S.vdOhneKurs(fehlt) else ""
        val andere = b.count { it.second != w }
        return betrag(l.filter { it.w == w }.sumOf { it.wert }, w) + if (andere > 0) " " + S.vdOhneKurs(andere) else ""
    }
    // Without a filing within the year older ones are shown: then without a period
    val zusammen = if (ohneBetrag) null
        else if (imJahr.isEmpty()) S.vdZusammenfassungAelter(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
        else S.vdZusammenfassung(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
    // First real purchases and sales; grants and the like only if there is nothing else
    val gezeigt = liste.filter { it.kauf || it.verkauf }.ifEmpty { liste }
    val zeilen = gezeigt.mapIndexed { i, g ->
        ZeilenDaten("$i") { MitTrenner(i > 0) {
            // Amount in the display currency, original currency below
            val (betragText, orig) = if (g.wert > 0) geld.text(g.wert, g.w)
                else if (ohneBetrag && g.n > 0) S.f144Stueck(Fmt.compact(g.n)) to null else "–" to null
            InsiderZeile(
                // Swiss filings name no names, then the role is at the top
                name = g.anzeigeName.ifBlank { S.euRolle(g.r) },
                angaben = if (land == "OM") {
                    listOf(listOf(S.omAnteil(g.t), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString("  "))
                } else {
                    listOf(
                        // For closely associated persons the manager is already in the name
                        if (app.tryfolio.market.Nahestehend.ist(g.p)) "" else g.fuer,
                        // The title „Nahestehende Person von ...“ (Closely associated person of ...) already names the role: below it only the transaction type
                        listOf(if (g.p.isBlank()) g.t else if (app.tryfolio.market.Nahestehend.ist(g.p)) "" else S.euRolle(g.r), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString("  "),
                    )
                },
                kauf = g.kauf,
                verkauf = g.verkauf,
                betrag = betragText,
                datum = tag(g.d),
                zusatz = orig,
                onClick = euInsiderLink(g)?.let { url ->
                    { runCatching { links.openUri(url) } }
                },
            )
        } }
    }
    val notiz = S.insiderNotiz(land, if (stand.isBlank()) "" else tag(stand))
    return ListenModell(
        titel = if (ListenKern.lohnt(zeilen.size)) S.kernMeldungen else "",
        gross = false,
        kern = if (ohneBetrag) KernZeile(listOf(KernTeil(S.kernKaeufe(kaeufe.size), if (kaeufe.isNotEmpty()) 1.0 else 0.0), KernTeil(S.kernVerkaeufe(verkaeufe.size), if (verkaeufe.isNotEmpty()) -1.0 else 0.0)))
        else meldungsKern(kaeufe.size, verkaeufe.size, summeOderNull(betraege(kaeufe), geld.ziel), summeOderNull(betraege(verkaeufe), geld.ziel), geld.ziel, imJahr.isNotEmpty()),
        zeilen = zeilen,
        kopf = {
            Column {
                // Oman reports holders from 5 %, not necessarily management
                SectionHeader(if (land == "OM") S.omTitel else S.vdKarteTitel)
                if (land == "OM") InfoZeile(null, S.omTitel, S.omHinweis)
                landDaten?.takeIf { it.stand.isNotBlank() }?.let { InsiderStand(it.stand, it.luecke()) }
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
private fun SediHinweis() {
    val links = appLinks()
    Column {
        SectionHeader(S.vdKarteTitel)
        Text(S.euSedi, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(
            S.euSediLink, style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(20.dp) { runCatching { links.openUri(InsiderWelt.SEDI) } }.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

// Authority link of a filing: not clickable for closely associated private persons.
internal fun euInsiderLink(g: EuInsider.Geschaeft): String? =
    g.q.takeIf { it.isNotBlank() && !app.tryfolio.market.Nahestehend.ist(g.p) }

// Country, snapshot and transactions of a stock from the card's computation; symbol and ISIN are included so that data of the
// previous security never appears briefly when switching, bereit only after the computation.
private data class EuErgebnis(
    val land: String, val stand: String, val eigen: List<EuInsider.Geschaeft>, val symbol: String, val isin: String, val bereit: Boolean = false,
)
