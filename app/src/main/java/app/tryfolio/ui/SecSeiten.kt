package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.rememberScrollState
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.InsiderBetraege
import app.tryfolio.engine.InsiderFilter
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.ListenKern
import app.tryfolio.engine.Signale
import app.tryfolio.data.Quote
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.isActive

// Insider trades on US exchanges (SEC Form 4, since 5.6): list in the „Vorstände“ (management) tab and card on the stock page.

private fun dollar(v: Double): String = Fmt.mitSymbol(Fmt.compact(v), "$")

private fun tagUs(iso: String): String = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

@Composable
internal fun VorstaendeUsa(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit, kopf: @Composable () -> Unit) {
    val daten by state.sec.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var laedt by remember { mutableStateOf(daten == null) }
    LaunchedEffect(Unit) { runCatching { state.secLaden() }; laedt = false }
    katalogBereit()
    // Filters (since 5.92): direction in the bar, everything else in the sheet behind „Filter“
    var auswahl by remember { mutableStateOf(InsiderFilter.Auswahl()) }
    var blatt by rememberBlattOffen("SecSeiten:blatt#1")
    val alle = daten?.geschaefte.orEmpty()
    val heute = remember { java.time.LocalDate.now().toString() }
    val ab = remember { java.time.LocalDate.now().minusDays(90).toString() }
    val trends = remember(alle) { alle.filter { it.d >= ab }.groupBy { it.k }.mapValues { (_, g) -> SecInsider.trend(g, ab) } }
    val cluster = remember(trends) { trends.filterValues { it?.cluster == true }.keys }
    val gefiltert = remember(alle, auswahl, cluster) {
        InsiderFilter.filtern(alle, auswahl, heute, ::insiderBranche, ::insiderLand, cluster)
    }
    // Companies from the filtered filings, direction excluded, so that buyers and sellers are shown together
    val firmenBasis = remember(alle, auswahl, cluster) {
        InsiderFilter.filtern(alle, auswahl.copy(richtung = InsiderFilter.Richtung.ALLE), heute, ::insiderBranche, ::insiderLand, cluster)
    }
    val firmenAlle = remember(firmenBasis) { SecInsider.firmen(firmenBasis, ab, nurLeitung = true) }
    // Trend per company from the same filings as the list (0.77), so that label and sum match
    val trendsGezeigt = remember(firmenBasis) { firmenBasis.filter { it.d >= ab }.groupBy { it.k }.mapValues { (_, g) -> SecInsider.trend(g, ab) } }
    val ohneKontakt = SecInsider.kennung(settings.secKontakt) == null
    // Prices and market values of the shown companies (0.76) for „seit Geschaeft“ (since trade) and „vom Marktwert“ (of market value)
    val gezeigt = remember(gefiltert) { gefiltert.take(300) }
    var kurse by remember { mutableStateOf<Map<String, Quote>>(emptyMap()) }
    // The companies of the rankings belong to it: their market value checks whether the sum is credible
    val symbole = remember(gezeigt, firmenAlle) { (gezeigt.map { it.k } + firmenAlle.take(10).map { it.kuerzel } + firmenAlle.sortedBy { it.netto }.take(5).map { it.kuerzel }).distinct() }
    LaunchedEffect(symbole) { kurse = runCatching { state.market.snapshot(symbole) }.getOrDefault(emptyMap()) }
    // [0.81] Companies whose purchase or sale sum is above their market value are not in the rankings (the filing itself stays in the list with the note)
    val firmen = remember(firmenAlle, kurse) {
        firmenAlle.filter { f ->
            val mw = Signale.dollar(kurse[f.kuerzel])?.marktwert
            !SecInsider.unplausibel(f.kaeufe, mw) && !SecInsider.unplausibel(f.verkaeufe, mw)
        }
    }
    val planAnteil = remember(gefiltert) { Signale.planAnteil(gefiltert) }
    // Once for the whole list instead of per row (5.94): new rows during fast scrolling stay light
    val geld = rememberInsiderGeld(state)
    // Rare purchases of the last 30 days, computed in the background (0.77)
    val selten = rememberSelten(daten)
    var seltenOffen by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "kopf", contentType = "kopf") { kopf() }
        daten?.let { d -> item(key = "stand", contentType = "stand") { InsiderStand(d.stand, d.luecke(), d.nachholVon.isNotEmpty()) } }
        item(key = "hinweis", contentType = "hinweis") { HinweisInfo(S.usHinweis) }
        if (ohneKontakt) item(key = "kontakt", contentType = "kontakt") {
            Text(
                S.usOhneKontakt, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                modifier = Modifier.textKlick(20.dp) { oeffnen("zugaenge") }.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        if (alle.isNotEmpty()) item(key = "filter") {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(InsiderFilter.Richtung.ALLE to S.all, InsiderFilter.Richtung.KAEUFE to S.vdKaeufe, InsiderFilter.Richtung.VERKAEUFE to S.vdVerkaeufe).forEach { (r, titel) ->
                    Chip(titel, active = auswahl.richtung == r) { auswahl = auswahl.copy(richtung = r) }
                }
                Chip(S.ifNurFuehrung, active = app.tryfolio.engine.InsiderFuehrung.aktiv(auswahl.rollen)) {
                    auswahl = auswahl.copy(rollen = if (app.tryfolio.engine.InsiderFuehrung.aktiv(auswahl.rollen)) emptySet() else app.tryfolio.engine.InsiderFuehrung.ROLLEN)
                }
                Chip(if (auswahl.aktiv > 0) S.ifFilterZahl(auswahl.aktiv) else S.filterTitle, active = auswahl.aktiv > 0) { blatt = true }
            }
        }
        if (laedt && alle.isEmpty()) item { CopyLade() }
        val kaeufer = if (auswahl.richtung == InsiderFilter.Richtung.VERKAEUFE) emptyList() else firmen.filter { it.netto > 0 }.take(10)
        val verkaeufer = if (auswahl.richtung == InsiderFilter.Richtung.KAEUFE) emptyList() else firmen.filter { it.netto < 0 }.sortedBy { it.netto }.take(5)
        if (kaeufer.isNotEmpty()) {
            item(key = "uk-kopf") { SectionHeader(if (auswahl.tage in 1..89) app.tryfolio.i18n.Runde9aTexte.t("ins.meistTage", auswahl.tage.toString()) else S.vdMeistgekauft) }
            itemsIndexed(kaeufer, key = { _, it -> "uk-" + it.kuerzel }, contentType = { _, _ -> "firma" }) { zi, f -> MitTrenner(zi > 0) { UsFirmaZeile(state, f, trendsGezeigt[f.kuerzel]) { oeffnen("instrument/" + f.kuerzel) } } }
            // Briefly explain cluster buying on its first appearance on the page
            if (kaeufer.any { trendsGezeigt[it.kuerzel]?.cluster == true }) item(key = "uk-cluster", contentType = "kern-text") {
                Row(Modifier.fillMaxWidth().clickable { oeffnen(CopyRouten.WIRKT_DAS) }.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(S.itCluster, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    AufklappPfeil(false)
                }
            }
        }
        if (verkaeufer.isNotEmpty()) {
            item(key = "uv-kopf") { SectionHeader(S.vdMeistverkauft) }
            itemsIndexed(verkaeufer, key = { _, it -> "uv-" + it.kuerzel }, contentType = { _, _ -> "firma" }) { zi, f -> MitTrenner(zi > 0) { UsFirmaZeile(state, f, trendsGezeigt[f.kuerzel]) { oeffnen("instrument/" + f.kuerzel) } } }
        }
        if (planAnteil != null && !auswahl.ohnePlan) item(key = "plan", contentType = "plan") { KeyValueRow(S.usPlanLabel, Fmt.pct(planAnteil * 100, 0)) }
        item(key = "konvergenz", contentType = "nav") {
            WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.konvergenz(), Modifier.fillMaxWidth()) { NavRow(S.konTitel, S.kvNav) { oeffnen(CopyRouten.KONVERGENZ) } }
        }
        item(key = "wirkt-das", contentType = "nav") { NavRow(S.wdTitel, S.wdNav) { oeffnen(CopyRouten.WIRKT_DAS) } }
        seltenAbschnitt(state, selten, seltenOffen, { seltenOffen = !seltenOffen }, oeffnen, ladeLaeuft = daten?.nachholVon.orEmpty().isNotEmpty())
        if (alle.isNotEmpty()) {
            item(key = "un-kopf") { SectionHeader(if (auswahl.aktiv > 0 || auswahl.richtung != InsiderFilter.Richtung.ALLE) S.ifTreffer(gefiltert.size) else S.vdNeueste) }
            itemsIndexed(gezeigt, key = { _, it -> "um-" + it.a + it.kauf }, contentType = { _, _ -> "meldung" }) { zi, g -> MitTrenner(zi > 0) { UsMeldungZeile(state, g, mitFirma = true, geld = geld, kurs = kurse[g.k]) { oeffnen("instrument/" + g.k) } } }
            if (gefiltert.isEmpty()) item { EmptyHint(S.ifKeine, S.resetFilters to { auswahl = InsiderFilter.Auswahl() }) }
        }
        if (!laedt && alle.isEmpty() && daten?.nachholVon.orEmpty().isEmpty()) item { EmptyHint(S.vdLeer) }
        item { Spacer(Modifier.height(40.dp)) }
    }
    if (blatt) InsiderFilterBlatt(alle, auswahl, onChange = { auswahl = it }, onDismiss = { blatt = false })
}

// Sector and country of a US ticker per the app's catalog; null if the security is not in the catalog.
private fun insiderBranche(k: String): String? = app.tryfolio.market.Catalog.industryOf(k)

private fun insiderLand(k: String): String? =
    app.tryfolio.market.Catalog.loaded()?.aktien?.firstOrNull { it.s == k }?.c?.takeIf { it.isNotBlank() }

// Group of chips in the filter sheet with subheading.
@Composable
private fun FilterGruppe(titel: String, inhalt: @Composable () -> Unit) {
    Zwischenkopf(titel, Modifier.padding(top = 8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { inhalt() }
}

// Sheet with all filters except direction: role, size, period, sector, country, cluster, without sale plans.
// Sectors and countries only as far as they occur in the filings.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun InsiderFilterBlatt(alle: List<SecInsider.Geschaeft>, auswahl: InsiderFilter.Auswahl, onChange: (InsiderFilter.Auswahl) -> Unit, onDismiss: () -> Unit) {
    val branchen = remember(alle) { InsiderFilter.haeufigste(alle, ::insiderBranche) }
    val laender = remember(alle) { InsiderFilter.haeufigste(alle) { k -> insiderLand(k) ?: "US" } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.filterTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            FilterGruppe(S.ifRolle) {
                Chip(S.all, active = auswahl.rollen.isEmpty()) { onChange(auswahl.copy(rollen = emptySet())) }
                InsiderTrend.Rolle.entries.forEach { r ->
                    Chip(S.itRolle(r.ordinal), active = r in auswahl.rollen) {
                        onChange(auswahl.copy(rollen = if (r in auswahl.rollen) auswahl.rollen - r else auswahl.rollen + r))
                    }
                }
            }
            FilterGruppe(S.ifGroesse) {
                InsiderFilter.GROESSEN.forEach { g ->
                    Chip(if (g <= 0) S.all else S.ifAb(dollar(g)), active = auswahl.mindestens == g) { onChange(auswahl.copy(mindestens = g)) }
                }
            }
            FilterGruppe(S.widgetZeitraum) {
                InsiderFilter.ZEITRAEUME.forEach { t ->
                    Chip(S.ifTage(t), active = auswahl.tage == t) { onChange(auswahl.copy(tage = t)) }
                }
            }
            if (branchen.size > 1) FilterGruppe(S.industry) {
                Chip(S.all, active = auswahl.branche == null) { onChange(auswahl.copy(branche = null)) }
                branchen.forEach { b -> Chip(S.industryName(b), active = auswahl.branche == b) { onChange(auswahl.copy(branche = b)) } }
            }
            if (laender.size > 1) FilterGruppe(S.country) {
                Chip(S.all, active = auswahl.land == null) { onChange(auswahl.copy(land = null)) }
                laender.forEach { l -> Chip(S.countryLabel(l), active = auswahl.land == l) { onChange(auswahl.copy(land = l)) } }
            }
            FilterGruppe(S.ifMehr) {
                Chip(S.itClusterKurz, active = auswahl.nurCluster) { onChange(auswahl.copy(nurCluster = !auswahl.nurCluster)) }
                Chip(S.ifOhnePlan, active = auswahl.ohnePlan) { onChange(auswahl.copy(ohnePlan = !auswahl.ohnePlan)) }
            }
            Text(
                S.ifHinweis + " " + S.itCluster + " " + app.tryfolio.i18n.Nachrichten0812Texte.t("insider.fenster"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            if (auswahl.aktiv > 0) ActionLineWide(S.resetFilters) { onChange(InsiderFilter.Auswahl(richtung = auswahl.richtung)) }
        }
    }
}

@Composable
private fun UsFirmaZeile(state: AppState, f: SecInsider.Firma, trend: app.tryfolio.engine.InsiderTrend.Ergebnis?, onClick: () -> Unit) {
    val signal = LocalSignal.current
    // Amount in the display currency as on the security's page; without an exchange rate in dollars
    val geld = rememberInsiderGeld(state)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        InstrumentLogo(state, f.kuerzel, f.name, size = 36)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            NamenText(f.name, style = MaterialTheme.typography.titleSmall)
            PunktText(f.kuerzel + "  " + S.vdAnzahl(f.anzahlKaeufe, f.anzahlVerkaeufe), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            trend?.let { t ->
                // The level counts people, the amount on the right dollars. If the two point in different directions (one
                // major shareholder buys, two executives sell), the people are shown instead of the level (0.77).
                val gegen = t.wert != 0 && f.netto != 0.0 && (t.wert > 0) != (f.netto > 0)
                if (gegen) PunktText(S.sgInsiderWert(t.kaeufer, t.verkaeufer), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else PunktText(S.itStufe(t.stufe.ordinal) + if (t.cluster) "  " + S.itClusterKurz else "", style = MaterialTheme.typography.labelSmall, color = trendFarbe(t.wert))
            }
        }
        Text((if (f.netto > 0) "+" else "−") + geld.text(kotlin.math.abs(f.netto), "USD").first, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, color = if (f.netto > 0) signal.up else signal.down)
    }
}

// A filing as a table row: layout like InsiderZeile, on the left company, person, role and holdings, on the right amount and
// date. Buy or sell is shown by the triangle at the amount, a planned purchase is with the role.
@Composable
private fun UsMeldungZeile(state: AppState, g: SecInsider.Geschaeft, mitFirma: Boolean, geld: InsiderGeld = rememberInsiderGeld(state), kurs: Quote? = null, onClick: (() -> Unit)? = null) {
    val (betragText, orig) = geld.text(g.wert, "USD")
    // Holdings afterwards and how much they changed: makes visible whether someone moves a few percent or almost everything
    val bestand = g.nach?.let { nach ->
        val vor = g.vor
        val aenderung = if (vor != null && vor > 0) Fmt.signedPct((nach - vor) / vor * 100, 0) else null
        S.usBestandDanach(Fmt.num(Math.round(nach).toDouble(), 0), aenderung)
    }
    // Price change since the trade and share of the amount in the market value (only for dollar listings)
    val dollar = Signale.dollar(kurs)
    val seit = dollar?.let { Signale.seitKauf(g.preis, it.kurs) }?.let { S.usSeitKauf(Fmt.signedPct(it * 100, 1)) }
    val anteil = dollar?.let { Signale.vomMarktwert(g.wert, it.marktwert) }?.let { S.usVomMarktwert(Fmt.pct(it * 100, if (it < 0.001) 3 else 2)) }
    // [0.81] Amount above the company's market value or beyond any order of magnitude: figure from the filing, not a sum
    val unplausibel = SecInsider.unplausibel(g.wert, dollar?.marktwert)
    InsiderZeile(
        name = if (mitFirma) g.e else app.tryfolio.engine.InsiderAnzeige.person(g.p),
        angaben = listOfNotNull(
            g.p.takeIf { mitFirma && it.isNotBlank() }?.let { app.tryfolio.engine.InsiderAnzeige.person(it) },
            app.tryfolio.engine.InsiderAnzeige.titelOderRolle(g.t, S.usRolle(g.r), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) + if (g.plan) "  " + app.tryfolio.i18n.Marker0212Texte.t("insider.plan") else "",
        ),
        unten = listOfNotNull(bestand, listOfNotNull(seit, anteil.takeIf { !unplausibel }).joinToString("  ").takeIf { it.isNotBlank() }),
        kauf = g.kauf,
        verkauf = !g.kauf,
        betrag = if (unplausibel) app.tryfolio.i18n.Runde4Texte.t("in.unplausibel") else betragText,
        datum = tagUs(g.d),
        zusatz = if (unplausibel) null else orig,
        vorne = if (mitFirma) {
            { InstrumentLogo(state, g.k, g.e, size = 36) }
        } else null,
        onClick = onClick,
    )
}

/// How much the insiders hold directly per their last filing, valued at the latest reported price: the five
// largest holdings and the sum.
@Composable
private fun BestandZeile(b: SecInsider.Bestand, kurs: Double, geld: InsiderGeld) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            NamenText(app.tryfolio.engine.InsiderAnzeige.person(b.person), style = MaterialTheme.typography.bodyMedium)
            Text(
                app.tryfolio.engine.InsiderAnzeige.titelOderRolle(b.titel, S.usRolle(b.rolle), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(if (kurs > 0) geld.text(b.stueck * kurs, "USD").first else S.usStueck(Fmt.qty(Math.round(b.stueck).toDouble())), style = MaterialTheme.typography.bodyMedium)
            if (kurs > 0) Text(S.usStueck(Fmt.compact(b.stueck)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun bestaendeModell(eigen: List<SecInsider.Geschaeft>, geld: InsiderGeld): ListenModell? {
    // Amounts in the display currency; without an exchange rate in dollars
    fun dollar(v: Double) = geld.text(v, "USD").first
    val bestaende = SecInsider.bestaende(eigen)
    val kurs = eigen.firstOrNull { it.preis > 0 }?.preis ?: 0.0
    if (bestaende.isEmpty()) return null
    val summe = bestaende.sumOf { it.stueck } * kurs
    val text = listOfNotNull(if (kurs > 0) S.usBestaendeSumme(dollar(summe), bestaende.size) else null, S.usBestaendeHinweis).joinToString(" ")
    return ListenModell(
        titel = S.usBestaendeTitel,
        gross = false,
        kern = KernZeile(listOfNotNull(if (kurs > 0) KernTeil(dollar(summe)) else null, KernTeil(S.kernPersonen(bestaende.size)))),
        zeilen = bestaende.take(5).mapIndexed { i, b -> ZeilenDaten("$i") { MitTrenner(i > 0) { BestandZeile(b, kurs, geld) } } },
        nachspann = { AufklappText(text, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) },
    )
}

// On the page of a US stock: insider trend and the management's trades from twelve months. With a contact address
// the page fetches new filings of this security afterwards. The card loads and computes, the rows come as entries of the
// page (secAbschnitte).
@Composable
// zeile: the card sits in the sheet behind a 90-day line and shows its trend first.
internal fun SecKarte(state: AppState, symbol: String, merker: SeitenMerker? = null, zeile: Boolean = false, onCluster: (() -> Unit)? = null) {
    val daten by state.sec.collectAsStateWithLifecycle()
    val geld = rememberInsiderGeld(state)
    var geladen by gemerkt<Boolean>(merker, "sec/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        // Once per page: do not ask the SEC again when scrolling back
        if (geladen) return@LaunchedEffect
        val arbeit: suspend () -> Unit = {
            try {
                kotlinx.coroutines.withTimeoutOrNull(12_000L) { runCatching { state.secLaden(symbol = symbol) } }
            } finally {
                geladen = true
            }
        }
        if (merker?.bereich != null) merker.starte("sec/$symbol/abruf", arbeit) else arbeit()
    }
    val kurse by state.quotes.collectAsStateWithLifecycle()
    val kurs = kurse[symbol]
    val d = daten
    val modelle = remember(d, symbol, kurs, geld, zeile) {
        val eigen = d?.geschaefte?.filter { it.k.equals(symbol, true) }.orEmpty()
        if (d == null || eigen.isEmpty()) null to null else secModell(state, d, eigen, geld, kurs, zeile, onCluster) to bestaendeModell(eigen, geld)
    }
    ModellAusgabe(merker, "sec-eigen", modelle.first)
    // Open-market buyers (code P) who per filings still hold and are below their entry (0.78)
    val handel = remember(d, symbol) {
        app.tryfolio.engine.CopyUebersicht.ausInsidern(d?.geschaefte?.filter { it.k.equals(symbol, true) }.orEmpty()) { symbol }.first
    }
    InsiderEinstiegKarte(state, symbol, "sec", handel, "USD", merker)
    ModellAusgabe(merker, "sec-best", modelle.second)
}

internal fun LazyListScope.secAbschnitte(merker: SeitenMerker) {
    listenAbschnitt(merker, "sec-eigen")
    listenAbschnitt(merker, "sec-einstieg")
    listenAbschnitt(merker, "sec-verkauft")
    listenAbschnitt(merker, "sec-best")
}

private fun secModell(
    state: AppState, d: SecInsider.Datei, eigen: List<SecInsider.Geschaeft>, geld: InsiderGeld, kurs: Quote?, zeile: Boolean = false, onCluster: (() -> Unit)? = null,
): ListenModell {
    // One-year period (since 5.93); if it contains no filing, the latest filings remain
    val ab = InsiderBetraege.abTag(java.time.LocalDate.now())
    val imJahr = eigen.filter { it.d >= ab }
    val liste = imJahr.ifEmpty { eigen }
    val trend = SecInsider.trend(liste, ab)
    // In the sheet behind a 90-day row its trend first (same window, same counting)
    val kurz = if (zeile) SecInsider.trend(eigen, Signale.insiderAb(null, app.tryfolio.engine.Uhr.heute())) else null
    val kaeufe = liste.filter { it.kauf }
    val verkaeufe = liste.filter { !it.kauf }
    fun betraege(l: List<SecInsider.Geschaeft>) = l.filter { it.wert > 0 }.map { geld.umrechnen(it.wert, "USD") }
    // Sums in the display currency; without an exchange rate in dollars
    fun summe(l: List<SecInsider.Geschaeft>): String {
        val b = betraege(l)
        val s = InsiderBetraege.summe(b, geld.ziel)
        val fehlt = InsiderBetraege.ohneKurs(b, geld.ziel)
        if (s > 0 || b.isEmpty()) return Fmt.mitSymbol(Fmt.compact(s), Derivatives.currencySymbol(geld.ziel)) + if (fehlt > 0) " " + S.vdOhneKurs(fehlt) else ""
        return dollar(l.sumOf { it.wert })
    }
    // Without a filing within the year older ones are shown: then without a period
    val zusammen = if (imJahr.isEmpty()) S.vdZusammenfassungAelter(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
        else S.vdZusammenfassung(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
    val plan = Signale.planAnteil(liste)
    val selten = seltenFuerWert(d, eigen)
    val zeilen = liste.mapIndexed { i, g -> ZeilenDaten("$i") { MitTrenner(i > 0) { UsMeldungZeile(state, g, mitFirma = false, geld = geld, kurs = kurs); ErstMarke(state, g.k, g) } } }
    return ListenModell(
        titel = if (ListenKern.lohnt(zeilen.size)) S.kernMeldungen else "",
        gross = false,
        kern = meldungsKern(kaeufe.size, verkaeufe.size, summeOderNull(betraege(kaeufe), geld.ziel), summeOderNull(betraege(verkaeufe), geld.ziel), geld.ziel, imJahr.isNotEmpty()),
        zeilen = zeilen,
        kopf = {
            Column {
                SectionHeader(S.vdKarteTitel)
                // Status of this security: day its filings were last read (SEC list or Nasdaq)
                val (standWert, lueckeWert) = d.standFuer(eigen.firstOrNull()?.k.orEmpty())
                InsiderStand(standWert, lueckeWert)
                SeltenKern(selten)
                InsiderTrends(kurz, trend, onCluster)
            }
        },
        vorspann = {
            Column {
                Text(zusammen, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                plan?.let { KeyValueRow(S.usPlanLabel, Fmt.pct(it * 100, 0)) }
                SecErstKaeuferZeilen(state, eigen.firstOrNull()?.k.orEmpty(), eigen.firstOrNull()?.e.orEmpty(), eigen)
            }
        },
    )
}
