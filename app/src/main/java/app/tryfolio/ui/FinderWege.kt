package app.tryfolio.ui

import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Marktmacht
import app.tryfolio.engine.FinderBranchen
import app.tryfolio.engine.Vorschlagsdepot
import app.tryfolio.i18n.S
import kotlin.math.abs

// Market power, discovery per sector and suggested portfolio in the stock finder (0.77).

// Reasons for market power in keywords, strongest first; only components that clearly deviate from 50.
internal fun marktmachtTexte(bg: Marktmacht.Ergebnis): List<Pair<Boolean, String>> {
    val a = bg.angaben
    return bg.teile.entries.sortedByDescending { abs(it.value - 50.0) }.filter { abs(it.value - 50.0) >= MARKTMACHT_MINDEST }.mapNotNull { (teil, p) ->
        val gut = p > 50.0
        val text = when (teil) {
            Marktmacht.Teil.STELLUNG -> a.stellung?.let { s ->
                S.mmGrund("STELLUNG", gut, Fmt.pct(s.anteil, if (s.anteil < 10.0) 1 else 0), s.rang.toString(), "")
            }
            Marktmacht.Teil.PREISMACHT -> if (a.marge != null && a.branchenMarge != null) {
                S.mmGrund(
                    if (a.brutto) "PREIS_BRUTTO" else "PREIS_BETRIEB", gut, Fmt.pct(a.marge, 0), Fmt.pct(a.branchenMarge, 0),
                    if (a.jahre >= 2) S.mmJahre(a.jahreUeber, a.jahre) else "",
                )
            } else null
            Marktmacht.Teil.BESTAENDIGKEIT -> a.renditeMin?.let { S.mmGrund("BESTAENDIG", gut, Fmt.pct(it, 0), a.renditeJahre.toString(), "") }
        }
        text?.let { gut to it }
    }
}

private const val MARKTMACHT_MINDEST = 12.0

// Color of the level: high green, medium in text color, low muted (low market power is not a loss signal).
@Composable
private fun stufeFarbe(s: Marktmacht.Stufe) = when (s) {
    Marktmacht.Stufe.HOCH -> LocalSignal.current.up
    Marktmacht.Stufe.MITTEL -> MaterialTheme.colorScheme.onSurface
    Marktmacht.Stufe.GERING -> MaterialTheme.colorScheme.onSurfaceVariant
}

// Line on the security page under opportunities and risks: level, reasons in keywords, one sentence on the term.
@Composable
internal fun MarktmachtZeile(bg: Marktmacht.Ergebnis) {
    val stufe = bg.stufe ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // The explanation of the term is behind the info icon, a tap on the line shows it
    var info by rememberBlattOffen("FinderWege:info#1")
    Column(Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(S.mmTitel, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(S.mmStufe(stufe.name), style = MaterialTheme.typography.titleSmall, color = stufeFarbe(stufe), maxLines = 1, softWrap = false)
        }
        marktmachtTexte(bg).forEach { (_, t) -> Text(t, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp)) }
    }
    if (info) MarktInfoBlatt(S.mmTitel, S.mmErklaerung) { info = false }
}

// Block in the expanded line of the stock finder: level and reasons like the other reasons.
@Composable
internal fun MarktmachtBlock(bg: Marktmacht.Ergebnis) {
    val stufe = bg.stufe ?: return
    Column(Modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Text(S.mmKurz(S.mmStufe(stufe.name)), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = stufeFarbe(stufe))
        marktmachtTexte(bg).forEach { (gut, t) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                AmpelPunkt(
                    if (gut) AmpelZeichen.GUT else AmpelZeichen.ACHTUNG, if (gut) LocalSignal.current.up else LocalSignal.current.warn,
                    Modifier.padding(end = 8.dp),
                )
                Text(t, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// A security in the paths Sectors and Suggested portfolio: score, name, market power and classification, the strongest reason;
// on the right optionally a figure (weight). A tap opens the security page.
@Composable
private fun WertZeile(e: Aktienfinder.Ergebnis, onOpen: (String) -> Unit, grund: List<String>, rechts: String? = null, mitLand: Boolean = true, waage: Int? = null, depot: Boolean = false, mitBranche: Boolean = true) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val d = e.daten
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(d.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            Text(Fmt.num(e.gesamt, 0), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleSmall)
            // In the portfolio two short grey lines, the reasons are on the security page
            if (depot) {
                PunktZeile(listOfNotNull(d.marktmacht?.stufe?.let { S.mmKurz(S.mmStufe(it.name)) }, S.industryName(d.branche)), color = grau)
                val zweite = listOfNotNull(S.countryLabel(d.land).takeIf { mitLand }, waage?.let { S.afWaage(it) })
                if (zweite.isNotEmpty()) PunktZeile(zweite, color = grau)
            } else PunktZeile(
                listOfNotNull(
                    d.marktmacht?.stufe?.let { S.mmKurz(S.mmStufe(it.name)) }, S.industryName(d.branche).takeIf { mitBranche }, S.countryLabel(d.land).takeIf { mitLand },
                    waage?.let { S.afWaage(it) },
                ),
                color = grau,
            )
            if (grund.isNotEmpty()) PunktZeile(grund, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
        if (rechts != null) {
            Spacer(Modifier.width(8.dp))
            Text(rechts, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
    }
}

// Path „Branchen“ (Sectors): per sector the best securities by total score; a tap on the sector shows its ranking.
@Composable
internal fun FinderBranchenAnsicht(state: AppState, ergebnisse: List<Aktienfinder.Ergebnis>, onOpen: (String) -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val gruppen = remember(ergebnisse) { FinderBranchen.gruppen(ergebnisse) }
    var gewaehlt by remember { mutableStateOf<String?>(null) }
    var branchen by remember { mutableIntStateOf(8) }
    var werte by remember(gewaehlt) { mutableIntStateOf(20) }
    fun name(b: String) = if (b == FinderBranchen.SAMMEL) S.fbrSammel else S.industryName(b)
    val g = gewaehlt?.let { k -> gruppen.firstOrNull { it.branche == k } }
    if (g == null) {
        PunktText(S.fbrZahl(gruppen.size), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 0.dp))
        // [UI-18] Sorting logic of the list
        Text(app.tryfolio.i18n.Ui2911Texte.t("fbr.sortierung"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
        gruppen.take(branchen).forEach { gr ->
            WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.branche(gr.branche), Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().clickable { gewaehlt = gr.branche }.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name(gr.branche), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(S.fbrWerte(gr.werte.size), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(8.dp))
                    ChevronRight()
                }
            }
            gr.werte.take(3).forEachIndexed { i, e -> if (i > 0) Trennlinie(); WertZeile(e, onOpen, listOfNotNull(FinderBranchen.grund(e)?.let { grundText(it) }), mitLand = true, mitBranche = gr.branche == FinderBranchen.SAMMEL) }
        }
        if (gruppen.size > branchen) ActionLineWide(S.afMehrZeigen(minOf(8, gruppen.size - branchen))) { branchen += 8 }
    } else {
        ActionLineWide(S.fbrAlle) { gewaehlt = null }
        WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.branche(g.branche), Modifier.fillMaxWidth()) {
            Text(name(g.branche), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
        }
        PunktText(S.fbrWerte(g.werte.size), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
        g.werte.take(werte).forEachIndexed { i, e -> if (i > 0) Trennlinie(); WertZeile(e, onOpen, listOfNotNull(FinderBranchen.grund(e)?.let { grundText(it) }), mitBranche = g.branche == FinderBranchen.SAMMEL) }
        if (g.werte.size > werte) ActionLineWide(S.afMehrZeigen(minOf(20, g.werte.size - werte))) { werte += 20 }
    }
}

// Path „Vorschlagsdepot“ (Suggested portfolio): key message, split by sector and country, below it the securities with weight and reasons.
@Composable
internal fun FinderVorschlagAnsicht(state: AppState, ergebnisse: List<Aktienfinder.Ergebnis>, onOpen: (String) -> Unit, stand: Long = 0L) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val depot = remember(ergebnisse) { Vorschlagsdepot.zusammenstellen(ergebnisse) }
    var nachbilden by rememberBlattOffen("FinderWege:nachbilden#1")
    if (depot.eintraege.isEmpty()) {
        EmptyHint(S.vsdLeer)
        return
    }
    WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.vorschlagsdepot(), Modifier.fillMaxWidth()) {
        PunktZeile(
            listOf(S.vsdWerte(depot.eintraege.size), S.vsdSektoren(depot.sektoren.size), S.vsdLaender(depot.laender.size)),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp),
        )
    }
    // Fixed color per sector, the countries in a calm uniform color
    val einheitsFarbe = AnteilsFarben.folge(0)
    Zwischenkopf(S.vsdSektorKopf, Modifier.padding(top = 8.dp))
    // [0.81] Whole percentages that add up to 100 (previously 101 % was shown there because of rounding)
    val sektorProzent = app.tryfolio.engine.Runde4Logik.auf100(depot.sektoren.map { it.second })
    BalkenListe(depot.sektoren.mapIndexed { i, (s, a) -> BalkenZeile(S.vsdSektor(s.name), a.toFloat(), Fmt.pct(sektorProzent[i].toDouble(), 0), AnteilsFarben.folge(s.ordinal)) })
    Zwischenkopf(S.vsdLandKopf, Modifier.padding(top = 4.dp))
    val laenderProzent = app.tryfolio.engine.Runde4Logik.auf100(depot.laender.map { it.second })
    BalkenListe(depot.laender.mapIndexed { i, (c, a) -> BalkenZeile(S.countryLabel(c), a.toFloat(), Fmt.pct(laenderProzent[i].toDouble(), 0), einheitsFarbe) })
    // List of positions, on the right the label of the weight column
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
        Zwischenkopf(S.vsdPositionen, Modifier.weight(1f))
        Text(
            S.vsdGewicht, style = MaterialTheme.typography.labelSmall, color = grau,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 20.dp, bottom = 5.dp),
        )
    }
    depot.eintraege.forEachIndexed { i, z -> if (i > 0) Trennlinie(); WertZeile(z.ergebnis, onOpen, emptyList(), rechts = Fmt.pct(z.gewicht * 100.0, 1), mitLand = depot.laender.size > 1, waage = z.waage, depot = true) }
    ActionLineWide(S.vsdNachbilden) { nachbilden = true }
    StuecklisteGewichte(state, depot.eintraege.map { Triple(it.ergebnis.symbol, it.ergebnis.daten.name, it.gewicht) }, onOpen)
    // Selection rules behind the info icon
    InfoZeile(
        S.vsdAuswahlKopf, S.vsdAuswahlKopf,
        S.vsdAuswahl(
            Vorschlagsdepot.MIN_PUNKTE.toInt(), Vorschlagsdepot.MINDEST_BEREICH.toInt(), Vorschlagsdepot.JE_BRANCHE, Vorschlagsdepot.JE_SEKTOR,
            Vorschlagsdepot.JE_LAND, (Vorschlagsdepot.DECKEL * 100).toInt(),
        ).joinToString("\n") { STICHPUNKT + it },
        Modifier.padding(top = 4.dp),
    )
    OffenlegungZeile(stand)
    if (nachbilden) NachbildenBlatt(
        state = state, titel = S.vsdTitel, mitAnzahl = false, notiz = S.vsdTitel,
        gewichte = { _ -> depot.eintraege.map { it.ergebnis.symbol to it.gewicht } }, onDismiss = { nachbilden = false },
    )
}
