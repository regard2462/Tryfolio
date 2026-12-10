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

/// Auf der Seite einer US-Aktie (seit 5.91): angekuendigte Verkaeufe nach Form 144 und Grossaktionaere nach
// Schedule 13D/13G. Geholt wird nur mit Kontaktadresse unter Zugaenge, wie bei Form 4. Die Karte laedt und rechnet,
// die Zeilen kommen als Eintraege der Seite (insiderAbschnitte, grossaktionaerAbschnitte).
@Composable
// mitHaltern: mit den Grossaktionaeren (auf der Seite stehen sie unter „Grosse Halter“, in den Blaettern entfallen sie).
internal fun SecFormenKarte(state: AppState, symbol: String, merker: SeitenMerker? = null, mitHaltern: Boolean = true, firma: String = "") {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    var geladen by gemerkt<Boolean>(merker, "secformen/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        // Einmal je Seite: beim Zurueckscrollen nicht erneut nachfragen
        if (geladen) return@LaunchedEffect
        try { runCatching { state.secFormenLaden(symbol) } } finally { if (isActive) geladen = true }
    }
    val s = alle[symbol]
    // Betraege in der Anzeigewaehrung wie bei den Insidermeldungen
    val geld = rememberInsiderGeld(state)
    val modelle = remember(s, geld, firma, I18n.lang) { if (s == null) Triple(null, null, null) else secFormenModelle(s, geld, firma) }
    ModellAusgabe(merker, "f144", modelle.first)
    ModellAusgabe(merker, "f13", modelle.second?.takeIf { mitHaltern })
    ModellAusgabe(merker, "fnpx", modelle.third)
}

private fun npxText(de: String, en: String): String = if (I18n.lang == Lang.DE) de else en

private fun secFormenModelle(s: SecFormen.Stand, geld: InsiderGeld, firma: String = ""): Triple<ListenModell?, ListenModell?, ListenModell?> {
    val ab = java.time.LocalDate.now().minusDays(90).toString()
    val verkaeufe = SecFormen.angekuendigt(s, ab)
    // Meldungen der Firma selbst (als Melderin ueber andere Firmen) sind keine Grossaktionaere dieser Firma (Runde 9a, 2017)
    val halter = SecFormen.grossaktionaere(s).filter { firma.isBlank() || !app.tryfolio.engine.Runde9a.istEigeneFirma(it.name, firma) }
    fun dollar(v: Double) = geld.text(v, "USD").first
    fun tag(iso: String) = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    val m144 = if (verkaeufe.isEmpty()) null else {
        val summe = verkaeufe.sumOf { it.wert }
        ListenModell(
            titel = S.f144Titel,
            gross = true,
            kern = KernZeile(listOf(KernTeil(if (summe > 0) "${verkaeufe.size}  ${dollar(summe)}" else "${verkaeufe.size}", if (summe > 0) -1.0 else 0.0), KernTeil("Form 144"))),
            zeilen = verkaeufe.mapIndexed { i, v ->
                ZeilenDaten("$i") {
                    MitTrenner(i > 0) {
                        InsiderZeile(
                            name = v.p,
                            angaben = listOfNotNull(v.rolle.ifBlank { null }?.let { app.tryfolio.engine.InsiderAnzeige.titel(it, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) }, S.f144Stueck(Fmt.compact(v.n))),
                            kauf = false,
                            verkauf = v.wert > 0,
                            betrag = if (v.wert > 0) dollar(v.wert) else "–",
                            datum = S.f144Geplant(tag(v.tag.ifBlank { v.gemeldet })),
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
        kern = KernZeile(listOf(KernTeil(S.kernGross(halter.size, Fmt.pct(ListenKern.groesster(halter.map { it.anteil }) ?: 0.0, 1))))),
        zeilen = halter.mapIndexed { i, h -> ZeilenDaten("$i") { MitTrenner(i > 0) { GrossaktionaerZeile(h, ::tag) } } },
        info = S.f13Hinweis + if (halter.any { it.absicht.isNotEmpty() && it.absicht != "-" }) "\n\n" + app.tryfolio.i18n.Welle1SecTexte.t("absicht.info") else "",
    )
    val npx = s.npx?.takeIf { it.anzahl > 0 }
    val mNpx = if (npx == null) null else {
        val anzahlText = if (npx.anzahl == 1) npxText("1 Meldung", "1 filing") else npxText("${npx.anzahl} Meldungen", "${npx.anzahl} filings")
        val datumText = npx.letztesDatum.takeIf { it.isNotBlank() }?.let { npxText("Stand ${tag(it)}", "Latest ${tag(it)}") }
        val zeilen = npx.eintraege.mapIndexed { i, e ->
            ZeilenDaten("npx-$i") {
                MitTrenner(i > 0) { NpxZeile(e, ::tag) }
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
private fun NpxZeile(e: SecFormen.NpxEintrag, tag: (String) -> String) {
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
                PunktText(unter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(tag(e.eingang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GrossaktionaerZeile(h: SecFormen.Halter, tag: (String) -> String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            NamenText(h.name, style = MaterialTheme.typography.titleSmall)
            PunktText(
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
            if (h.n > 0) Text(S.f144Stueck(Fmt.compact(h.n)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
