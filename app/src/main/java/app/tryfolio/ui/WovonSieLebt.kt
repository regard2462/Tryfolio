package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.DepotStreuung
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.SegmentQualitaet
import app.tryfolio.i18n.Qualitaet083Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecBericht.Posten
import app.tryfolio.market.SecBericht.Status

// [Grosses Ganzes 0.74] Section "Wovon sie lebt" (what it lives on) of the card "Abhaengigkeiten und Risiken": revenue by segment, region
// and major customer from the latest annual report. Per group at most five rows with bar and share on the right, the rest
// as "Uebrige" (other); the mark "gemeldet" (reported) and the fiscal year appear once in the group header. Bar and share are in
// fixed columns. [0.76] If the breakdown is missing, there is a brief line instead of a whole subsection. The display
// only knows Firmenberichte.Ergebnis: another source (Europe, Asia) delivers the same data shape (Status.OK with
// SecBericht.Auswertung) and appears without rework; without a source it stays at one line with an explanation.

private const val MAX_ZEILEN = 5

@Composable
internal fun RevenueSources(ergebnis: Firmenberichte.Ergebnis?, namen: Map<String, Pair<String, String>>) {
    when (ergebnis?.status) {
        null -> Hinweis(S.wsGap(S.wsLaedt))
        Status.OK -> {
            val b = ergebnis?.bericht
            if (b == null) Hinweis(S.wsGap(S.wsNichtLesbar)) else Auswertung(b, namen)
        }
        Status.KEIN_SEC -> Luecke(S.wsGap(S.wsNichtVerfuegbar), S.wsInfo("KEIN_SEC"))
        Status.KEIN_BERICHT -> Luecke(S.wsGap(S.wsNichtVerfuegbar), S.wsInfo("KEIN_BERICHT"))
        Status.OHNE_KONTAKT -> Luecke(S.wsGap(S.wsOhneKontakt), S.wsInfo("OHNE_KONTAKT"))
        Status.ZU_GROSS -> Hinweis(S.wsGap(S.wsZuGross))
        Status.NICHT_LESBAR -> Hinweis(S.wsGap(S.wsNichtLesbar))
        Status.FEHLER -> Hinweis(S.wsGap(S.wsFehler))
    }
}

@Composable
private fun Auswertung(b: SecBericht.Auswertung, namen: Map<String, Pair<String, String>>) {
    val leer = b.segmente.isEmpty() && b.regionen.isEmpty() && b.kunden.isEmpty() && b.segmenteStatus == 2 && b.regionenStatus == 2
    if (leer) {
        Luecke(S.wsGap(S.wsNichtVerfuegbar), S.wsInfo("LEER"))
        return
    }
    IntermediateHeading(S.wsTitel)
    Gruppe("SEGMENTE", b.segmente, b.segmenteStatus, b.jahr, namen, mitUebrige = true, gewinn = SegmentQualitaet.topSegments(b), waehrung = b.gewinnWaehrung)
    Gruppe("REGIONEN", b.regionen, b.regionenStatus, b.jahr, namen, mitUebrige = true)
    Gruppe("KUNDEN", b.kunden, if (b.kunden.isEmpty()) 2 else 0, b.jahr, namen, mitUebrige = false)
}

// Label of an item in the app language
internal fun segmentName(p: Posten, namen: Map<String, Pair<String, String>>, gebiet: Boolean): String = when (p.k) {
    1 -> S.wsCustomer(p.nr)
    2 -> S.wsCustomerGroup(p.nr)
    3 -> countryNameOf(namen, p.l)
    4 -> S.wsSitzland
    5 -> S.wsNichtUsa
    // Segment names from the report: common English names in German (USA, Kanada, Uebriges Ausland), unknown ones stay in the original
    else -> if (gebiet) S.wsArea(p.n) else app.tryfolio.engine.QuartalsNamen.segmentInsight(p.n, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)
}

internal fun shareText(a: Double): String = (a * 100).let { Fmt.pct(it, if (it < 10) 1 else 0) }

// status: 0 present, 1 not reported unambiguously, 2 not reported (the group is then missing)
@Composable
private fun Gruppe(
    key: String, posten: List<Posten>, status: Int, jahr: Int, namen: Map<String, Pair<String, String>>, mitUebrige: Boolean,
    gewinn: SegmentQualitaet.SegmentErgebnis? = null, waehrung: String = "",
) {
    if (status == 2) return
    if (status == 1) {
        Luecke(S.wsGroup(key) + ": " + S.wsNichtEindeutig, S.wsInfo(key))
        return
    }
    GroupHeaderInfo(S.wsGroup(key), S.wsInfo(key), S.wsAsOf(jahr))
    val sichtbar: List<Triple<String, Double, DepotStreuung.Region?>> =
        if (mitUebrige && posten.size > MAX_ZEILEN) {
            posten.take(MAX_ZEILEN - 1).map { Triple(segmentName(it, namen, key == "REGIONEN"), it.w, regionOfHolding(key, it)) } +
                Triple(S.wsUebrige, posten.drop(MAX_ZEILEN - 1).sumOf { it.w }, null)
        } else posten.take(MAX_ZEILEN).map { Triple(segmentName(it, namen, key == "REGIONEN"), it.w, regionOfHolding(key, it)) }
    var gewinnInfo by rememberSheetOpen("WovonSieLebt:gewinnInfo#1")
    sichtbar.forEachIndexed { i, (name, anteil, region) ->
        val farbe = when {
            name == S.wsUebrige -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            region != null -> AnteilsFarben.region(region)
            else -> AnteilsFarben.sequenceOf(i)
        }
        // [0.83] Profit, margin and profit share of the segment in the same row, a tap explains
        val z = gewinn?.zeilen?.firstOrNull { it.name == posten.getOrNull(i)?.n && name != S.wsUebrige }
        BalkenZeile(name, anteil, farbe, unter = z?.let { earningsParts(it.gewinn, it.marge, it.anteil, waehrung) }.orEmpty(), onClick = if (z != null) ({ gewinnInfo = true }) else null)
    }
    if (gewinn?.nichtZugeordnet != null) {
        val nz = gewinn.nichtZugeordnet ?: 0.0
        UnassignedRow(earningsParts(nz, null, gewinn.nichtZugeordnetAnteil, waehrung)) { gewinnInfo = true }
    }
    if (gewinnInfo) MarketInfoSheet(Qualitaet083Texte.t("seg.titel"), Qualitaet083Texte.t("seg.info")) { gewinnInfo = false }
}

// [0.83] Parts below a segment: profit (with currency symbol if the report names the currency), margin, share of group profit.
// A loss is red. Each part stays on one line as a whole.
internal class GewinnTeil(val text: String, val verlust: Boolean)

internal fun earningsParts(gewinn: Double, marge: Double?, anteil: Double?, waehrung: String): List<GewinnTeil> = buildList {
    val betrag = Fmt.compact(gewinn)
    add(GewinnTeil(if (waehrung.isBlank()) betrag else Fmt.textWithSymbol(betrag, Derivatives.currencySymbol(waehrung)), gewinn < 0.0))
    marge?.let { add(GewinnTeil(Qualitaet083Texte.t("seg.marge", Fmt.pct(it * 100, 1)), it < 0.0)) }
    anteil?.let { add(GewinnTeil(Qualitaet083Texte.t("seg.anteil", Fmt.pct(it * 100, 0)), it < 0.0)) }
}

// Line for the part of group profit outside the segments (corporate costs, eliminations)
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnassignedRow(teile: List<GewinnTeil>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 5.dp)) {
        Text(Qualitaet083Texte.t("seg.nichtZugeordnet"), style = MaterialTheme.typography.bodyMedium)
        EarningsRowParts(teile)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EarningsRowParts(teile: List<GewinnTeil>) {
    if (teile.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        teile.forEach { t ->
            Text(
                t.text, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                color = if (t.verlust) LocalSignal.current.down else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Region of an item of the group REGIONEN (same color as in the diversification); segments and customers follow the color sequence
private fun regionOfHolding(key: String, p: Posten): DepotStreuung.Region? =
    if (key != "REGIONEN") null else AnteilsFarben.regionOfHolding(p.n, if (p.k == 3) p.l else "")

// Row with label, bar and share; bar and share are in fixed columns, long labels run onto a second line
@Composable
internal fun BalkenZeile(name: String, anteil: Double, farbe: Color, unter: List<GewinnTeil> = emptyList(), onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            EarningsRowParts(unter)
        }
        Spacer(Modifier.width(8.dp))
        Balken(anteil, farbe, Modifier.width(96.dp))
        Spacer(Modifier.width(8.dp))
        Text(shareText(anteil), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 44.dp))
    }
}

@Composable
private fun Balken(anteil: Double, farbe: Color, modifier: Modifier) {
    Box(modifier.height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().barFor(farbe))
    }
}

// Title of a group with the mark "gemeldet" and the fiscal year on the right; a tap shows the explanation
@Composable
private fun GroupHeaderInfo(titel: String, info: String, stand: String) {
    var offen by rememberSheetOpen("WovonSieLebt:offen#1")
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindBadge(Einflussverzeichnis.Art.GEMELDET)
        Spacer(Modifier.width(10.dp))
        Text(titel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(stand, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f), maxLines = 1, softWrap = false)
    }
    if (offen) MarketInfoSheet(titel, info) { offen = false }
}

// Brief line with a statement about the source; a tap shows the reason
@Composable
private fun Luecke(text: String, info: String) {
    var offen by rememberSheetOpen("WovonSieLebt:offen#2")
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (offen) MarketInfoSheet(S.wsTitel, info) { offen = false }
}

@Composable
private fun Hinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}
