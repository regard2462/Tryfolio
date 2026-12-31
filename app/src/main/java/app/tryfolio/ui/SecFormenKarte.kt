package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.ListenKern
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.market.SecFormen
import kotlinx.coroutines.isActive

/// On the page of a US stock (since 5.91): announced sales per Form 144 and major shareholders per
// Schedule 13D/13G. Fetched only with a contact address under Zugaenge, as with Form 4. The card loads and computes,
// the rows come as entries of the page (insiderSections, majorShareholderSections).
@Composable
// mitHaltern: with the major shareholders (on the page they are under „Grosse Halter“ (large holders), in the sheets they are omitted).
internal fun SecFormsCard(state: AppState, symbol: String, merker: SeitenMerker? = null, mitHaltern: Boolean = true, firma: String = "") {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    var geladen by remembered<Boolean>(merker, "secformen/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        // Once per page: do not ask again when scrolling back
        if (geladen) return@LaunchedEffect
        try { runCatching { state.loadSecForms(symbol) } } finally { if (isActive) geladen = true }
    }
    val s = alle[symbol]
    // Amounts in the display currency as for the insider filings
    val geld = rememberInsiderMoney(state)
    val modelle = remember(s, geld, firma, I18n.lang) { if (s == null) Triple(null, null, null) else secFormListModels(s, geld, firma) }
    ModelOutput(merker, "f144", modelle.first)
    ModelOutput(merker, "f13", modelle.second?.takeIf { mitHaltern })
    ModelOutput(merker, "fnpx", modelle.third)
}

private fun npxText(de: String, en: String): String = if (I18n.lang == Lang.DE) de else en

private fun secFormListModels(s: SecFormen.Stand, geld: InsiderGeld, firma: String = ""): Triple<ListenModell?, ListenModell?, ListenModell?> {
    val ab = java.time.LocalDate.now().minusDays(90).toString()
    val verkaeufe = SecFormen.announcedSales(s, ab)
    // Filings of the company itself (as filer about other companies) are not major shareholders of this company (round 9a, 2017)
    val halter = SecFormen.majorShareholders(s).filter { firma.isBlank() || !app.tryfolio.engine.Runde9a.isOwnCompany(it.name, firma) }
    fun dollar(v: Double) = geld.text(v, "USD").first
    fun dayOf(iso: String) = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    val m144 = if (verkaeufe.isEmpty()) null else {
        val summe = verkaeufe.sumOf { it.wert }
        ListenModell(
            titel = S.f144Titel,
            gross = true,
            kern = KernZeile(listOf(KernTeil(if (summe > 0) "${verkaeufe.size}  ${dollar(summe)}" else "${verkaeufe.size}", if (summe > 0) -1.0 else 0.0), KernTeil("Form 144"))),
            zeilen = verkaeufe.mapIndexed { i, v ->
                ZeilenDaten("$i") {
                    WithDivider(i > 0) {
                        InsiderZeile(
                            name = v.p,
                            angaben = listOfNotNull(v.rolle.ifBlank { null }?.let { app.tryfolio.engine.InsiderAnzeige.titleOf(it, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) }, S.f144Shares(Fmt.compact(v.n))),
                            kauf = false,
                            verkauf = v.wert > 0,
                            betrag = if (v.wert > 0) dollar(v.wert) else "–",
                            datum = S.f144Planned(dayOf(v.tag.ifBlank { v.gemeldet })),
                        )
                    }
                }
            },
            info = S.f144Hinweis,
        )
    }
    val m13 = if (halter.isEmpty()) null else ListenModell(
        titel = S.f13Titel,
        gross = true,
        kern = KernZeile(listOf(KernTeil(S.coreLargeTrades(halter.size, Fmt.pct(ListenKern.totalOf(halter.map { it.anteil }), 1))))),
        zeilen = halter.mapIndexed { i, h -> ZeilenDaten("$i") { WithDivider(i > 0) { MajorShareholderRow(h, ::dayOf) } } },
        info = S.f13Hinweis + if (halter.any { it.absicht.isNotEmpty() && it.absicht != "-" }) "\n\n" + app.tryfolio.i18n.Welle1SecTexte.t("absicht.info") else "",
    )
    val npx = s.npx?.takeIf { it.anzahl > 0 }
    val mNpx = if (npx == null) null else {
        val anzahlText = if (npx.anzahl == 1) npxText("1 Meldung", "1 filing") else npxText("${npx.anzahl} Meldungen", "${npx.anzahl} filings")
        val datumText = npx.letztesDatum.takeIf { it.isNotBlank() }?.let { npxText("Stand ${dayOf(it)}", "Latest ${dayOf(it)}") }
        val zeilen = npx.eintraege.mapIndexed { i, e ->
            ZeilenDaten("npx-$i") {
                WithDivider(i > 0) { NpxRow(e, ::dayOf) }
            }
        }
        ListenModell(
            titel = npxText("Abstimmungsverhalten (Form N-PX)", "Proxy voting (Form N-PX)"),
            gross = true,
            kern = KernZeile(listOfNotNull(KernTeil(anzahlText), datumText?.let { KernTeil(it) })),
            zeilen = zeilen,
            immerZu = true,
            info = npxText(
                "Mit Form N-PX melden Fonds und institutionelle Verwalter bei der SEC jährlich ihr Abstimmungsverhalten auf Hauptversammlungen. Ein Tipp auf eine Zeile öffnet die Originalmeldung bei SEC EDGAR.",
                "With Form N-PX, funds and institutional managers report their annual proxy voting record to the SEC. Tapping a row opens the original filing on SEC EDGAR.",
            ),
        )
    }
    return Triple(m144, m13, mNpx)
}

@Composable
private fun NpxRow(e: SecFormen.NpxEintrag, tag: (String) -> String) {
    val uri = LocalUriHandler.current
    val klick = if (e.link.isNotBlank()) Modifier.clickable { runCatching { uri.openUri(e.link) } } else Modifier
    Row(Modifier.fillMaxWidth().then(klick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(e.form, style = MaterialTheme.typography.titleSmall)
            val unter = listOfNotNull(
                e.berichtsDatum.takeIf { it.isNotBlank() }?.let { npxText("Berichtszeitraum ${tag(it)}", "Report date ${tag(it)}") },
                if (e.link.isNotBlank()) "SEC EDGAR" else null,
            ).joinToString("  ")
            if (unter.isNotBlank()) {
                DotSeparatedText(unter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(tag(e.eingang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MajorShareholderRow(h: SecFormen.Halter, tag: (String) -> String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            NameText(h.name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(
                listOfNotNull(
                    if (h.aktiv) S.f13Aktiv else S.f13Passiv,
                    h.absicht.takeIf { it.isNotEmpty() && it != "-" }?.let { app.tryfolio.i18n.Welle1SecTexte.t("absicht.$it") },
                    tag(h.tag.ifBlank { h.gemeldet }).ifBlank { null },
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (h.absichtText.isNotBlank()) Text(h.absichtText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.pct(h.anteil, 1), style = MaterialTheme.typography.titleSmall)
            if (h.n > 0) Text(S.f144Shares(Fmt.compact(h.n)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
