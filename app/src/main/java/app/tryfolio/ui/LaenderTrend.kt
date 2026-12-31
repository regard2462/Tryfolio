package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Boersenzeiten
import app.tryfolio.engine.Fruehindikator
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Imf
import app.tryfolio.engine.Konjunkturphase
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.rethrowCancellation
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

// [Globe trend and layers] Month "2026-09" as "09/2026"
internal fun trendMonthLabel(m: String): String = if (m.length >= 7) m.substring(5, 7) + "/" + m.substring(0, 4) else m

// Trend section in the country sheet: OECD leading indicator and business cycle phase, economic sentiment (EU), stock market now and
// comparison with a second country. Since 0.70 the growth curve is a bar chart in the economy section.
@Composable
internal fun CountryTrend(state: AppState, land: GlobusLand, imf: Imf.Datensatz?, jahr: Int) {
    var cli by remember { mutableStateOf(state.storedLeadingIndicator()) }
    // [0.90] The phase is only shown once the leading indicator has been fetched or is stored: otherwise the sheet first shows the phase from
    // IMF growth and then jumps to the OECD one
    var cliFertig by remember { mutableStateOf(cli != null) }
    var esi by rememberSheetState("trend.esi") { null as Fruehindikator.Datensatz? }
    var karte by rememberSheetState("trend.karte") { null as GlobusKarte? }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    var waehlen by remember { mutableStateOf(false) }
    var vergleich by rememberSheetState("trend.vergleich") { null as GlobusLand? }

    LaunchedEffect(land.a3) {
        rethrowCancellation { state.leadingIndicatorData() }.getOrNull()?.let { cli = it }
        cliFertig = true
        // [Jank] What was already fetched stays when scrolling back
        if (esi == null) esi = rethrowCancellation { state.esiData() }.getOrNull()
        if (karte == null) karte = rethrowCancellation { state.globeMap() }.getOrNull()
    }

    val signal = LocalSignal.current
    val monat = remember { YearMonth.now() }
    val jetzt = remember(land.a3) { Instant.now() }
    val de = I18n.locale.language == "de"
    val phaseFarbe = { p: Fruehindikator.Phase? ->
        Color(GlobusFarbe.phase(p, signal.up.toArgb(), signal.down.toArgb(), Kategorie.ocker.toArgb()))
    }

    // [Jank] Recompute derivations only when their inputs change (not on every build while scrolling)
    val cliReihe = remember(cli, land.a3, monat) { Fruehindikator.currentOne(cli?.laender?.get(land.a3), monat) }
    val phaseErg = remember(cli, cliFertig, imf, land.a3, monat, jahr) { if (cliFertig) Konjunkturphase.von(cli, imf, land.a3, monat, jahr) else null }
    val phase = phaseErg?.phase
    val esiReihe = remember(esi, land.a2, monat) { Fruehindikator.currentOne(esi?.laender?.get(land.a2), monat) }
    val handel = Boersenzeiten.NACH_LAND[land.a2]
    val status = remember(land.a2, jetzt) { Boersenzeiten.status(land.a2, jetzt) }
    val hatVergleich = remember(imf, land.a3, jahr) { imf != null && !Imf.countryOf(imf, land.a3, jahr).leer }
    if (cliReihe == null && phase == null && esiReihe == null && handel == null && !hatVergleich) return

    CountrySection(S.trendTitel, "trend") {
        if (cliReihe != null) {
            val l = cliReihe.last()
            LbRow(S.trendFrueh, Fmt.num(l.wert, 1) + " (" + trendMonthLabel(l.monat) + ")") { info = S.trendFrueh to S.trendFruehInfo }
        }
        if (phase != null && phaseErg != null) {
            LbRow(S.trendPhaseLabel, S.trendPhase(phase), phaseFarbe(phase)) { info = S.trendPhaseLabel to S.trendPhaseInfo }
            LbNote(if (phaseErg.ausCli) S.trendPhaseCli(trendMonthLabel(phaseErg.monat.orEmpty())) else S.trendPhaseImf(phaseErg.jahr))
        }
        if (esiReihe != null) {
            val l = esiReihe.last()
            LbRow(S.trendEsi, Fmt.num(l.wert, 1) + " (" + trendMonthLabel(l.monat) + ")") { info = S.trendEsi to S.trendEsiInfo }
        }
        if (handel != null && status != null) {
            val zeit = Boersenzeiten.shortForm(status.wechsel, ZoneId.systemDefault(), jetzt, I18n.locale)
            // The time applies on the device (not at the exchange): this is stated
            val text = (if (status.offen) S.trendOpenUntil(zeit) else S.trendOpens(zeit)) + " " + app.tryfolio.i18n.Runde7dTexte.t("trend.geraet")
            LbRow(
                S.trendBoerse, text, if (status.offen) signal.up else null,
            ) { info = S.trendBoerse to S.trendExchangeInfo(handel.name, Boersenzeiten.sessionTimesText(handel, if (de) "und" else "and", if (de) "bis" else "to"), handel.zone.id) }
            if (Boersenzeiten.isShortenedDay(land.a2, jetzt.atZone(handel.zone).toLocalDate())) LbNote(S.trendVerkuerzt)
        }
        if (hatVergleich) {
            LbRow(S.trendVergleichen, vergleich?.name(de) ?: S.trendLandWaehlen) { waehlen = true }
            val v = vergleich
            if (v != null && imf != null) ComparisonGrid(land, v, imf, jahr, cli, monat)
        }
        val quellen = ArrayList<Pair<String, String>>()
        if (imf != null) quellen += LaenderQuellen.imfOf(land.a3)
        if (cliReihe != null || phaseErg?.ausCli == true) quellen += LaenderQuellen.oecd()
        if (esiReihe != null) quellen += LaenderQuellen.eurostat()
        SourceBar(quellen)
    }

    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    val k = karte
    if (waehlen && k != null && imf != null) CountryPicker(k, imf, land) { vergleich = it; waehlen = false }
}

// Key for alphabetical order: without umlauts and accents
private fun sortKey(name: String): String =
    name.lowercase().replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
        .replace("é", "e").replace("è", "e").replace("ç", "c").replace("ô", "o").replace("í", "i").replace("ã", "a").replace("å", "a")

// List of countries with IMF data, alphabetical, with a search field.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountryPicker(karte: GlobusKarte, imf: Imf.Datensatz, aktuell: GlobusLand, onWahl: (GlobusLand?) -> Unit) {
    val de = I18n.locale.language == "de"
    var suche by remember { mutableStateOf("") }
    val alle = remember(karte, imf, de) {
        val codes = Imf.countryCodes(imf)
        karte.laender.filter { it.a3 in codes && it.a3 != aktuell.a3 }.sortedBy { sortKey(it.name(de)) }
    }
    val treffer = remember(alle, suche) {
        val q = sortKey(suche.trim())
        if (q.isEmpty()) alle else alle.filter { sortKey(it.name(de)).contains(q) }
    }
    ModalBottomSheet(
        onDismissRequest = { onWahl(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(S.trendLandWaehlen, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            OutlinedTextField(
                value = suche, onValueChange = { suche = it }, singleLine = true, label = { Text(S.trendSuche) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                itemsIndexed(treffer, key = { _, it -> it.a3 }) { zi, l ->
                    WithDivider(zi > 0) { Text(
                        l.name(de), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onWahl(l) }.padding(horizontal = 20.dp, vertical = 12.dp),
                    ) }
                }
            }
        }
    }
}

// Two-column table of the IMF values of both countries and of the business cycle phase.
@Composable
private fun ComparisonGrid(a: GlobusLand, b: GlobusLand, imf: Imf.Datensatz, jahr: Int, cli: Fruehindikator.Datensatz?, monat: YearMonth) {
    val de = I18n.locale.language == "de"
    val x = Imf.countryOf(imf, a.a3, jahr)
    val y = Imf.countryOf(imf, b.a3, jahr)
    fun pct(v: Double?) = v?.let { Fmt.pct(it, 1) }
    fun significantDigits(v: Double?) = v?.let { Fmt.signedPct(it, 1) }
    fun ph(code: String) = Konjunkturphase.von(cli, imf, code, monat, jahr)?.let { S.trendPhase(it.phase) }
    val zeilen = listOf(
        Triple(S.globusGrowthYear(jahr), significantDigits(x.wachstum), significantDigits(y.wachstum)),
        Triple(S.globusGrowthYear(jahr + 1), significantDigits(x.wachstumNaechstes), significantDigits(y.wachstumNaechstes)),
        Triple(S.globusInflationYear(jahr), pct(x.inflation), pct(y.inflation)),
        Triple(S.globusArbeitslos, pct(x.arbeitslosigkeit), pct(y.arbeitslosigkeit)),
        Triple(S.globusSchulden, pct(x.schulden), pct(y.schulden)),
        Triple(S.globusLeistung, significantDigits(x.leistungsbilanz), significantDigits(y.leistungsbilanz)),
        Triple(S.trendPhaseLabel, ph(a.a3), ph(b.a3)),
    ).plus(comparePurchasingPower(a, b, imf, jahr)).filter { it.second != null || it.third != null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(S.trendVergleich, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1.15f))
            Text(a.name(de), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            Text(b.name(de), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        for ((label, wa, wb) in zeilen) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1.15f))
                Text(wa ?: "–", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                Text(wb ?: "–", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    ComparisonConversion(a, b, imf, jahr)
}
