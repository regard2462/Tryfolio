package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.data.Lang
import app.tryfolio.engine.Beneish
import app.tryfolio.engine.Derivatives
import app.tryfolio.i18n.BeneishTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SegmentQualitaet
import app.tryfolio.i18n.Qualitaet083Texte
import app.tryfolio.engine.Qualitaet.Punkt
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.engine.Widerspruch
import app.tryfolio.market.MarketApi

// Year end (2025-09-30) as the app's date.
private fun yearEndLabel(ende: String): String =
    runCatching { Fmt.date(java.time.LocalDate.parse(ende).atTime(12, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()) }.getOrDefault(ende)

// Values of a check for the justification: returns and ratios in percent, cash flow as an amount, shares as a count.
// Share counts: two different values that would look the same when rounded are shown in millions with enough digits
// that the difference is visible
private const val NBSP = '\u00A0'

internal fun shareCountText(v: Double, anderer: Double?): String {
    val grob = Fmt.compact(v)
    if (anderer == null || anderer == v || Fmt.compact(anderer) != grob || kotlin.math.abs(v) < 1e6) return grob
    val stellen = if (kotlin.math.abs(v - anderer) >= 5e4) 1 else 3
    // Unit from the short form ("Mio." or "m"): everything after the number, without the fixed space before it
    val einheit = Fmt.compact(1e6).dropWhile { it.isDigit() || it == ',' || it == '.' }.trim { it.isWhitespace() || it == NBSP }
    return Fmt.num(v / 1e6, stellen) + NBSP + einheit
}

private fun checkValueText(punkt: Punkt, v: Double?, waehrung: String, anderer: Double? = null): String? = v?.let {
    when (punkt) {
        Punkt.CASHFLOW -> Fmt.textWithSymbol(Fmt.compact(it), Derivatives.currencySymbol(waehrung))
        Punkt.KEINE_NEUEN_AKTIEN -> shareCountText(it, anderer)
        Punkt.LIQUIDITAET_STEIGT, Punkt.UMSCHLAG_STEIGT -> Fmt.num(it, 2)
        else -> Fmt.pct(it * 100, 1)
    }
}

// Piotroski F-score and Altman Z-score on the security page of a stock, without banks, insurers and
// financials. The market value for Altman comes from the price (converted to the reporting currency).
@Composable
fun QualityCard(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kopf: Boolean = true) {
    val p = profile ?: return
    if (Qualitaet.isExcludedByTemplate(p.sector, p.industry)) return
    val signal = LocalSignal.current
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    var jahre by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>?>(null) }
    LaunchedEffect(symbol) { jahre = state.annualStatements(symbol) }
    if (kopf) SectionHeader(S.qsTitel) else Spacer(Modifier.height(8.dp))
    val j = jahre ?: run { ToolNote(S.qsLaden); return }
    val (f, z) = remember(j, p, quote?.marketCap, fx) { qualityFrom(j, p, quote, fx) }
    val letztes = j.lastOrNull()
    val waehrung = letztes?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    val m = remember(j) { Beneish.computeFrom(j) }
    // [0.83] Earnings quality: cash conversion and accruals (banks and insurers are already excluded above)
    val eq = remember(j) { SegmentQualitaet.earningsQuality(j) }
    if (f == null && z == null && m == null && eq == null) { ToolNote(S.qsKeineDaten); return }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 16.dp),
    ) {
        f?.let { pi ->
            val stufe = Qualitaet.levelOf(pi)
            // Collapsed like Altman and Beneish: key number and arrow, the check items only on expanding
            var pruefOffen by rememberSaveable(symbol) { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().clickable { pruefOffen = !pruefOffen }.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(S.qsPiotroski, style = MaterialTheme.typography.titleSmall, color = grau)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    DotSeparatedText(
                        S.qsScore(pi.score, pi.geprueft) + (stufe?.let { "  " + S.qsLevel(it.name) } ?: ""),
                        style = MaterialTheme.typography.titleLarge,
                        color = when (stufe) { Qualitaet.Stufe.STARK -> signal.up; Qualitaet.Stufe.SCHWACH -> signal.down; else -> MaterialTheme.colorScheme.onSurface },
                        modifier = Modifier.weight(1f),
                    )
                    ExpandArrow(pruefOffen)
                }
                Text(
                    Verstaendnis081Texte.t("v.pio") + if (pi.geprueft < pi.pruefungen.size) " " + Verstaendnis081Texte.t("v.pio.fehlt", pi.geprueft.toString(), (pi.pruefungen.size - pi.geprueft).toString()) else "",
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
                Text(S.qsYears(yearEndLabel(pi.jahr), yearEndLabel(pi.vorjahr)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            if (pruefOffen) ProfileSheetWithDivider("piotroski", mitName = false)
            if (pruefOffen) pi.pruefungen.forEach { pr ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.width(24.dp).padding(top = 2.dp)) {
                        when (pr.erfuellt) {
                            true -> CheckMark(size = 14.dp, color = signal.up)
                            false -> CrossMark(size = 14.dp, color = signal.down)
                            null -> DotMark(size = 14.dp, color = grau)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(S.qsPoint(pr.punkt.name), style = MaterialTheme.typography.bodyMedium)
                        val jetzt = checkValueText(pr.punkt, pr.jetzt, waehrung, pr.vorher)
                        Text(
                            if (pr.erfuellt == null || jetzt == null) S.qsNichtPruefbar
                            else fixedRationale(pr.punkt.name, jetzt, checkValueText(pr.punkt, pr.vorher, waehrung, pr.jetzt)) +
                                (if (pr.punkt == Punkt.KEINE_NEUEN_AKTIEN && pr.erfuellt == true && pr.jetzt != null && pr.vorher != null && pr.jetzt > pr.vorher) "\n" + S.qsAktienSpielraum else ""),
                            style = MaterialTheme.typography.bodySmall, color = grau,
                        )
                    }
                }
            }
        }
        z?.let { a ->
            var teile by rememberSaveable(symbol) { mutableStateOf(false) }
            if (f != null) Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().clickable { teile = !teile }.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(S.qsAltman, style = MaterialTheme.typography.titleSmall, color = grau)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DotSeparatedText(
                        Fmt.num(a.z, 2) + "  " + S.qsZone(a.zone.name), style = MaterialTheme.typography.titleLarge,
                        color = when (a.zone) { Qualitaet.Zone.SICHER -> signal.up; Qualitaet.Zone.GEFAEHRDET -> signal.down; else -> MaterialTheme.colorScheme.onSurface },
                        modifier = Modifier.weight(1f),
                    )
                    ExpandArrow(teile)
                }
                Text(Verstaendnis081Texte.t("v.alt"), style = MaterialTheme.typography.bodySmall, color = grau)
                if (a.fassung == Qualitaet.Fassung.HERSTELLER) Text(S.qsAltmanYear(yearEndLabel(letztes?.quartal?.ende ?: letztes?.ende.orEmpty())) + ". " + S.qsZonen, style = MaterialTheme.typography.bodySmall, color = grau)
                else Text(S.qsAltmanYearOther(yearEndLabel(letztes?.quartal?.ende ?: letztes?.ende.orEmpty())) + ". " + S.qsZonenAndere, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            if (teile) ProfileSheetWithDivider("altman", variante = if (a.fassung == Qualitaet.Fassung.HERSTELLER) 0 else 1, mitName = false)
            if (teile) {
                (if (a.fassung == Qualitaet.Fassung.HERSTELLER) listOf("WC" to a.betriebskapital, "RE" to a.ruecklagen, "EBIT" to a.ebit, "MV" to a.boersenwert, "UMSATZ" to a.umsatz)
                else listOf("WC" to a.betriebskapital, "RE" to a.ruecklagen, "EBIT" to a.ebit, "BW" to a.boersenwert)).forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
                        Text(S.qsBuildingBlock(k), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                        Text(Fmt.num(v, 2), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        // Real estate firms: Altman Z does not fit their balance sheet, the card says so instead of silently leaving it out
        if (z == null && f != null && Widerspruch.altmanApplicability(p.sector, p.industry) == Widerspruch.AltmanGeltung.NICHT_ANWENDBAR) {
            Text(
                Widerspruch081Texte.t("a.nichtAnw"), style = MaterialTheme.typography.bodySmall, color = grau,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
            )
        }
        m?.let { b ->
            if (f != null || z != null) Spacer(Modifier.height(10.dp))
            BeneishBlock(symbol, b)
        }
        eq?.let { e ->
            if (f != null || z != null || m != null) Spacer(Modifier.height(10.dp))
            EarningsQualityRow(symbol, e)
        }
        // [0.90] Gross profitability, Altman EM (outside the USA), Montier C-score
        Scores090Rows(symbol, j, p)
    }
    ExpandableExplanation(S.qsHinweis + (if (m != null) "\n\n" + beneishText("info", beneishScoreText(Beneish.SCHWELLE)) else ""), Modifier.padding(top = 4.dp))
}

// [0.83] One row: cash conversion over the last years, below it the accruals ratio of the latest year. A tap shows
// the years and the explanation.
@Composable
private fun EarningsQualityRow(symbol: String, e: SegmentQualitaet.Ertragsqualitaet) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var offen by rememberSaveable(symbol, "eq083") { mutableStateOf(false) }
    fun t(key: String, vararg w: String) = Qualitaet083Texte.t(key, *w)
    val accr = e.accruals?.let { Fmt.signedPct(it * 100, 1) }
    val conv = e.conversion
    val label = if (conv != null) t("eq.conv") else t("eq.accr")
    val wert = if (conv != null) Fmt.pct(conv * 100, 0) else accr.orEmpty()
    val hint = when {
        conv != null && accr != null -> t("eq.accrHint", accr, e.accrualsEnde.take(4))
        conv != null -> t("eq.convHint", e.conversionJahre.toString(), e.conversionBis.take(4))
        else -> null
    }
    KeyValueRow(label, wert, onClick = { offen = !offen }, hint = hint, titel = true)
    if (offen) ProfileSheetWithDivider("accruals", rand = 20.dp)
    if (offen) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) {
            Spacer(Modifier.weight(1f))
            Text(t("eq.kopfConv"), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(84.dp))
            Text(t("eq.kopfAccr"), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(72.dp))
        }
        e.jahre.reversed().forEach { jr ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
                Text(jr.ende.take(4), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                Text(
                    jr.conversion?.let { Fmt.pct(it * 100, 0) } ?: "–", style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(84.dp),
                )
                Text(
                    jr.accruals?.let { Fmt.signedPct(it * 100, 1) } ?: "–", style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(72.dp),
                )
            }
        }
        Text(t("eq.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    }
}

internal fun beneishText(key: String, vararg w: String): String = BeneishTexte.text(I18n.lang == Lang.DE, key, w.toList())

// M-score with two decimals and the app's minus sign
internal fun beneishScoreText(v: Double): String = (if (v < 0) "−" else "") + Fmt.num(kotlin.math.abs(v), 2)

// Beneish M-score: value and classification, below it the position on the scale with the threshold as a mark; a tap shows the
// eight metrics (calculation in engine/Beneish.kt).
@Composable
private fun BeneishBlock(symbol: String, b: Beneish.Ergebnis) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = if (b.auffaellig) signal.down else MaterialTheme.colorScheme.onSurface
    var teile by rememberSaveable(symbol) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { teile = !teile }.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(beneishText("titel"), style = MaterialTheme.typography.titleSmall, color = grau)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DotSeparatedText(
                beneishScoreText(b.m) + "  " + beneishText(if (b.auffaellig) "auffaellig" else "unauffaellig"), style = MaterialTheme.typography.titleLarge,
                color = farbe, modifier = Modifier.weight(1f),
            )
            ExpandArrow(teile)
        }
        // What the level means, right below the value (the warning color never appears without the note next to it)
        Text(Verstaendnis081Texte.t(if (b.auffaellig) "v.ben.auf" else "v.ben.un"), style = MaterialTheme.typography.bodySmall, color = grau)
        Spacer(Modifier.height(6.dp))
        SituationBar(Beneish.situationOf(b.m), if (b.auffaellig) signal.down else Kategorie.blau, marke = Beneish.situationOf(Beneish.SCHWELLE))
        Spacer(Modifier.height(6.dp))
        Text(beneishText("satz", yearEndLabel(b.jahr), beneishScoreText(Beneish.SCHWELLE)), style = MaterialTheme.typography.bodySmall, color = grau)
    }
    if (teile) ProfileSheetWithDivider("beneish", mitName = false)
    if (teile) {
        Text(
            beneishText("teile"), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 2.dp),
        )
        b.teile.forEach { t ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
                Text(beneishText(t.kennzahl.name), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (t.kennzahl == Beneish.Kennzahl.TATA) Fmt.signedPct(t.wert * 100, 1) else Fmt.num(t.wert, 2),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

// Justification of a point: values stay together, wrapping only after the label and at the comma before the
// comparison value.
private fun fixedRationale(punkt: String, jetzt: String, vorher: String?): String {
    val t = S.qsReason(punkt, jetzt.replace(' ', '\u00A0'), vorher)
    val i = t.lastIndexOf(", ")
    return if (i < 0) t else t.substring(0, i + 2) + t.substring(i + 2).replace(' ', '\u00A0')
}

// Drawn cross in the style of the check mark (CheckMark): same stroke width, round ends.
@Composable
private fun CrossMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 14.dp, color: androidx.compose.ui.graphics.Color, stroke: androidx.compose.ui.unit.Dp = 2.dp) {
    androidx.compose.foundation.Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val st = stroke.toPx()
        drawLine(color, androidx.compose.ui.geometry.Offset(w * 0.18f, h * 0.18f), androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.82f), st, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(color, androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.18f), androidx.compose.ui.geometry.Offset(w * 0.18f, h * 0.82f), st, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

// Gray dot for a point that cannot be checked.
@Composable
private fun DotMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 14.dp, color: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.Canvas(modifier.size(size)) { drawCircle(color, radius = this.size.minDimension * 0.22f) }
}
