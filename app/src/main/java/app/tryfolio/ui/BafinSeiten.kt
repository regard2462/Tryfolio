package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.InsiderBetraege
import app.tryfolio.engine.ListenKern
import app.tryfolio.i18n.S
import app.tryfolio.market.Bafin
import app.tryfolio.market.Politik
import kotlinx.coroutines.isActive

// Directors' dealings of management and supervisory board members of German issuers and major voting rights holdings from
// the BaFin databases (since 5.5, see market/Bafin.kt).

// Amount of a filing or company: euros as everywhere, other currencies with their symbol.
internal fun bafinBetrag(v: Double, w: String): String =
    if (w.isBlank() || w == "EUR") Fmt.compactEuro(v) else Fmt.mitSymbol(Fmt.compact(v), Derivatives.currencySymbol(w))

private fun tag(iso: String): String = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

// „Insider“ tab in copytrading: insider transactions on US exchanges (SEC). The German filings are on the
// page of the respective stock.
@Composable
internal fun VorstaendeListe(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    // 5.95: Director dealings of the United Kingdom via Investegate
    var igOffen by rememberBlattOffen("BafinSeiten:igOffen#1")
    VorstaendeUsa(state, liste, oeffnen) {
        Column {
            NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.uebersicht("INSIDER")) }
            NavRow(S.q5IgAlleTitel, S.q5IgAlleUnter) { igOffen = true }
        }
    }
    if (igOffen) InvestegateListeBlatt(state, onDismiss = { igOffen = false })
}

// A filing as a table row: layout like InsiderZeile, left the company (or with mitFirma = false the person), person,
// role and type, right amount and date, below that the original amount.
@Composable
private fun MeldungZeile(state: AppState, g: Bafin.Geschaeft, mitFirma: Boolean, geld: InsiderGeld = rememberInsiderGeld(state), onClick: (() -> Unit)? = null) {
    val (betrag, orig) = g.vol?.let { geld.text(it, g.w.ifBlank { "EUR" }) } ?: ("–" to null)
    InsiderZeile(
        name = if (mitFirma) g.e else g.anzeigeName,
        // For closely associated persons the role is already in the title
        angaben = listOfNotNull(g.anzeigeName.takeIf { mitFirma && g.p.isNotBlank() },
            listOf(if (app.tryfolio.market.Nahestehend.ist(g.p)) "" else S.vdRolle(g.r), S.vdArt(g.art)).filter { it.isNotBlank() }.joinToString("  ")),
        kauf = g.kauf,
        verkauf = g.verkauf,
        betrag = betrag,
        datum = tag(g.d),
        zusatz = orig,
        vorne = if (mitFirma) {
            { InstrumentLogo(state, g.k ?: g.isin, g.e, size = 36) }
        } else null,
        onClick = onClick,
    )
}

// Amount with the same drawn direction triangle as in the portfolio (ChangeValue); without a direction just the text.
@Composable
internal fun RichtungsBetrag(kauf: Boolean, verkauf: Boolean, text: String, style: TextStyle = MaterialTheme.typography.titleSmall) {
    when {
        kauf -> ChangeValue(1.0, text, style = style, nullAusText = false)
        verkauf -> ChangeValue(-1.0, text, style = style, nullAusText = false)
        // Amounts stay on one line
        else -> Text(text, style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// Row of an insider list (0.68), same layout everywhere: left the name and directly below it the details (person,
// role and type, holding), right the amount and below it the date. Both columns are top-aligned, values stay on one line.
// zusatz: original amount if converted; in front: company logo.
@Composable
internal fun InsiderZeile(
    name: String,
    angaben: List<String>,
    kauf: Boolean,
    verkauf: Boolean,
    betrag: String,
    datum: String,
    zusatz: String? = null,
    vorne: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    // Rows with numbers below the row across the full width (0.77) so that no value wraps
    unten: List<String> = emptyList(),
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val klein = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            if (vorne != null) {
                vorne()
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                // SEC filings write names in capital letters: consistently mixed case (round 8b, 985)
                NamenText(app.tryfolio.engine.Runde8bLogik.personName(name), style = MaterialTheme.typography.titleSmall)
                angaben.filter { it.isNotBlank() }.forEach { PunktText(it, style = klein, color = grau) }
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                RichtungsBetrag(kauf, verkauf, betrag, MaterialTheme.typography.titleSmall)
                if (datum.isNotBlank()) Text(datum, style = klein, color = grau, maxLines = 1, softWrap = false)
                zusatz?.let { Text(it, style = klein, color = grau, maxLines = 1, softWrap = false) }
            }
        }
        val zeilen = unten.filter { it.isNotBlank() }
        if (zeilen.isNotEmpty()) Column(Modifier.padding(start = if (vorne != null) 48.dp else 0.dp)) {
            zeilen.forEach { PunktText(it, style = klein, color = grau) }
        }
    }
}

@Composable
internal fun trendFarbe(wert: Int): androidx.compose.ui.graphics.Color {
    val signal = LocalSignal.current
    return when {
        wert > 15 -> signal.up
        wert < -15 -> signal.down
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

// Insider trend at a glance: bar from selling to buying, persons per role, cluster buy, explanation.
// titel names the period of the calculation; onCluster leads from the cluster buy note to „Wirkt das?“.
@Composable
internal fun InsiderTrendBlock(t: app.tryfolio.engine.InsiderTrend.Ergebnis, titel: String = S.itTitel, onCluster: (() -> Unit)? = null, mitText: Boolean = true) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(S.itStufe(t.stufe.ordinal), style = MaterialTheme.typography.titleSmall, color = trendFarbe(t.wert), maxLines = 1, softWrap = false)
        }
        // Share of the weighted buyers green on the left, sellers red on the right
        val plus = ((t.wert + 100) / 200f).coerceIn(0f, 1f)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))) {
            if (plus > 0f) Box(Modifier.weight(plus).fillMaxHeight().background(signal.up))
            if (plus < 1f) Box(Modifier.weight(1f - plus).fillMaxHeight().background(signal.down))
        }
        Text(S.itAnzahl(t.kaeufer, t.verkaeufer), style = MaterialTheme.typography.bodyMedium)
        if (t.cluster) {
            Row(
                Modifier.fillMaxWidth().then(if (onCluster != null) Modifier.zeilenKlick(onClick = onCluster) else Modifier).padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.itCluster, style = MaterialTheme.typography.bodySmall, color = signal.up, modifier = Modifier.weight(1f))
                if (onCluster != null) {
                    Spacer(Modifier.width(8.dp))
                    ChevronRight()
                }
            }
        }
        // First a sentence in simple words; who traded how and how it is calculated is behind „mehr“
        val rollen = t.nachRolle.entries.joinToString(" ") { (rolle, kv) -> S.itRolleZeile(S.itRolle(rolle.ordinal), kv.first, kv.second) + "." }
        if (mitText) AufklappText(
            listOf(S.itSatz(t.stufe.ordinal), rollen, S.itHinweis).filter { it.isNotBlank() }.joinToString("\n\n"),
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// Trend of the tapped row (90 days) first, below it the longer view (12 months) if it says something different.
@Composable
internal fun InsiderTrends(kurz: app.tryfolio.engine.InsiderTrend.Ergebnis?, lang: app.tryfolio.engine.InsiderTrend.Ergebnis?, onCluster: (() -> Unit)?) {
    kurz?.let { InsiderTrendBlock(it, S.itTitelTage(app.tryfolio.engine.Signale.INSIDER_TAGE), onCluster) }
    // The twelve months are only shown if they say something different from the 90 days; the explanatory text appears once (2542d)
    lang?.takeIf { it != kurz && (kurz == null || it.stufe != kurz.stufe || kotlin.math.abs(it.wert - kurz.wert) >= 15) }?.let { InsiderTrendBlock(it, onCluster = onCluster, mitText = kurz == null) }
}

/// On a stock's page: management's dealings (twelve months) and major shareholders, only with data. The card
// loads and calculates; the rows come as page entries (insiderAbschnitte, grossaktionaerAbschnitte).
@Composable
// zeile: the card is in the sheet behind a 90-day row and shows its trend first. mitGross: with the
// major shareholders (on the page they are under „Grosse Halter“, in the sheets they are omitted).
internal fun BafinKarte(
    state: AppState, symbol: String, isin: String, name: String, merker: SeitenMerker? = null,
    zeile: Boolean = false, mitGross: Boolean = true, onCluster: (() -> Unit)? = null,
) {
    val daten by state.bafin.collectAsStateWithLifecycle()
    var fertig by gemerkt<Boolean>(merker, "bafin/$symbol/fertig") { false }
    LaunchedEffect(Unit) {
        // Once per page: when scrolling back the state is already there
        if (fertig) return@LaunchedEffect
        runCatching { state.bafinLaden(netz = false) }
        if (isin.isNotBlank() && !isin.startsWith("US")) runCatching { state.bafinLaden(isin = isin) }
        fertig = true
    }
    val geld = rememberInsiderGeld(state)
    val d = daten
    val modelle = remember(d, isin, symbol, name, geld, zeile, mitGross) {
        if (d == null) null to null else bafinModelle(state, d, isin, symbol, name, geld, zeile, onCluster).let { if (mitGross) it else it.first to null }
    }
    if (modelle.first != null || modelle.second != null) QuellenMelden(NennQuellen.BAFIN)
    ModellAusgabe(merker, "bafin-eigen", modelle.first)
    // Buyers who according to filings still hold and are below their entry (0.78); only stocks in the trading currency
    val kurse by state.quotes.collectAsStateWithLifecycle()
    val waehrung = kurse[symbol]?.nativeCurrency.orEmpty()
    val handel = remember(d, isin, symbol, waehrung) {
        d?.eigengeschaefte.orEmpty().filter { ((isin.isNotBlank() && it.isin == isin) || it.k == symbol) && it.i.equals("Aktie", true) }.mapNotNull {
            app.tryfolio.engine.CopyUebersicht.insiderGeschaeft(it.person, symbol, it.kauf, it.verkauf, it.d, it.vol, it.preis, it.w.ifBlank { "EUR" }, waehrung, it.anzeigeName)
        }
    }
    InsiderEinstiegKarte(state, symbol, "bafin", handel, waehrung, merker)
    ModellAusgabe(merker, "bafin-gross", modelle.second)
}

private fun bafinModelle(
    state: AppState, d: Bafin.Datei, isin: String, symbol: String, name: String, geld: InsiderGeld, zeile: Boolean, onCluster: (() -> Unit)?,
): Pair<ListenModell?, ListenModell?> {
    val eigen = d.eigengeschaefte.filter { (isin.isNotBlank() && it.isin == isin) || it.k == symbol }
    val anteile = Bafin.anteileAn(name, d.stimmrechte)
    var meldungen: ListenModell? = null
    if (eigen.isNotEmpty()) {
        // One-year period (since 5.93); if it contains no filing, the latest filings remain
        val ab = InsiderBetraege.abTag(java.time.LocalDate.now())
        val imJahr = eigen.filter { it.d >= ab }
        val liste = imJahr.ifEmpty { eigen }
        val trend = Bafin.trend(liste, ab)
        // In the sheet behind a 90-day row its trend first (same window, same counting)
        val kurz = if (zeile) Bafin.trend(eigen, app.tryfolio.engine.Signale.insiderAb(null, app.tryfolio.engine.Uhr.heute())) else null
        val kaeufe = liste.filter { it.kauf }
        val verkaeufe = liste.filter { it.verkauf }
        val w = liste.firstOrNull { it.w.isNotBlank() }?.w.orEmpty()
        fun betraege(l: List<Bafin.Geschaeft>) = l.mapNotNull { g -> g.vol?.let { geld.umrechnen(it, g.w.ifBlank { "EUR" }) } }
        // Totals in the display currency; without the required rate in the currency of the filings
        fun summe(l: List<Bafin.Geschaeft>): String {
            val b = betraege(l)
            val s = InsiderBetraege.summe(b, geld.ziel)
            val fehlt = InsiderBetraege.ohneKurs(b, geld.ziel)
            if (s > 0 || b.isEmpty()) return Fmt.mitSymbol(Fmt.compact(s), Derivatives.currencySymbol(geld.ziel)) + if (fehlt > 0) " " + S.vdOhneKurs(fehlt) else ""
            val andere = b.count { it.second != w && it.second.isNotBlank() }
            return bafinBetrag(l.filter { it.w == w || it.w.isBlank() }.sumOf { it.vol ?: 0.0 }, w) + if (andere > 0) " " + S.vdOhneKurs(andere) else ""
        }
        // Without a filing within the year older ones are shown: then without a period
        val zusammen = if (imJahr.isEmpty()) S.vdZusammenfassungAelter(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
            else S.vdZusammenfassung(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
        // Purchases, sales and transactions with an amount; filings without an amount and without a purchase or sale (stock programs, grants
        // at 0) are only shown if there is nothing else
        val gezeigt = liste.filter { it.kauf || it.verkauf || (it.vol ?: 0.0) > 0.0 }.ifEmpty { liste }
        val zeilen = gezeigt.mapIndexed { i, g -> ZeilenDaten("$i") { MitTrenner(i > 0) { MeldungZeile(state, g, mitFirma = false, geld = geld) } } }
        meldungen = ListenModell(
            titel = if (ListenKern.lohnt(zeilen.size)) S.kernMeldungen else "",
            gross = false,
            kern = meldungsKern(kaeufe.size, verkaeufe.size, summeOderNull(betraege(kaeufe), geld.ziel), summeOderNull(betraege(verkaeufe), geld.ziel), geld.ziel, imJahr.isNotEmpty()),
            zeilen = zeilen,
            kopf = {
                Column {
                    SectionHeader(S.vdKarteTitel)
                    InsiderStand(d.stand, d.luecke())
                    InsiderTrends(kurz, trend, onCluster)
                }
            },
            vorspann = { Text(zusammen, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) },
        )
    }
    var gross: ListenModell? = null
    if (anteile.isNotEmpty()) {
        val zeilen = anteile.mapIndexed { i, a -> ZeilenDaten("$i") { MitTrenner(i > 0) { AktionaerZeile(a) } } }
        gross = ListenModell(
            titel = S.grTitel,
            gross = true,
            kern = KernZeile(listOf(KernTeil(S.kernGross(anteile.size, Fmt.pct(ListenKern.summe(anteile.map { it.gesamt }), 1))))),
            zeilen = zeilen,
            info = S.grHinweis,
        )
    }
    return meldungen to gross
}

@Composable
private fun AktionaerZeile(a: Bafin.Anteil) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            NamenText(a.m, style = MaterialTheme.typography.titleSmall)
            PunktText(
                listOf(a.ml, tag(a.d)).filter { it.isNotBlank() }.joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(Fmt.pct(a.gesamt), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
    }
}

