package app.tryfolio.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Szenarien
import app.tryfolio.engine.Waehrungsschock
import app.tryfolio.i18n.S
import app.tryfolio.catalogStockPicture
import app.tryfolio.market.Symbols
import app.tryfolio.scenarioMeasurements
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// [Szenarien 0.74] "What if": calculation examples for the portfolio alongside the crash test. Calculation scenarios show a
// range from measured price sensitivities, events only the affected positions. The calculation is in
// engine/Szenarien, the measurements in SzenarienLader.

private const val SKALA_MIN = 0.05
private const val BEITRAEGE = 5

// Selected levels per scenario as "OEL=60.0;ZINS=2.0" (survives rotating the device)
private fun parseSteps(t: String): Map<String, Double> =
    t.split(';').mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { v -> v[1].toDoubleOrNull()?.let { v[0] to it } } }.toMap()

private fun writeShockLevels(m: Map<String, Double>): String = m.entries.joinToString(";") { it.key + "=" + it.value }

private fun shockText(s: Szenarien.Szenario, v: Double): String = if (s.punkte) S.szPoints(v.roundToInt()) else Fmt.signedPct(v, 0)

// "-2 % bis -5 %": whole percentages; if both ends round to the same, decimals are added
private fun rangeSpanText(von: Double, bis: Double, stellen: Int = 0): String {
    val (a, b) = Szenarien.displayOrder(von, bis)
    // Under one percent with one decimal: from 0.07 to 0.31 it otherwise became „0 % bis +1 %“
    var d = if (stellen == 0 && kotlin.math.abs(a) < 0.01 && kotlin.math.abs(b) < 0.01) 1 else stellen
    while (d < 2 && Fmt.signedPct(a * 100, d) == Fmt.signedPct(b * 100, d)) d++
    return S.szRange(Fmt.signedPct(a * 100, d), Fmt.signedPct(b * 100, d))
}

@Composable
internal fun ScenarioTool(state: AppState, onOpen: (String) -> Unit, zumWaehrungsschock: (() -> Unit)? = null) {
    val valuation = portfolioValuation(state)
    val signal = LocalSignal.current
    val items = valuation.positions.filter { it.value > 0 }
    MarketInfoHeader(S.szTitel, S.szInfo)
    if (items.isEmpty()) { ToolNote(S.ptNoPositions); return }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val heim = Waehrungsschock.code(LocalFremdesDepot.current?.heim ?: app.tryfolio.engine.Regionen.homeCurrency())
    val direkt = items.filter { !it.position.isDerivative }
    val symbole = remember(direkt.map { it.position.symbol to it.value }) {
        direkt.groupBy { it.position.symbol }.mapValues { (_, l) -> l.sumOf { it.value } }.entries.sortedByDescending { it.value }.map { it.key }
    }
    val schluessel = symbole.joinToString("|")
    var fortschritt by remember { mutableStateOf(0 to 0) }
    var messungen by remember { mutableStateOf<Map<String, Szenarien.Messung>?>(null) }
    LaunchedEffect(schluessel) {
        messungen = null
        messungen = state.scenarioMeasurements(symbole) { a, b -> fortschritt = a to b }
    }
    val etf by produceState<Map<String, Map<String, Double>>?>(null, schluessel) {
        value = app.tryfolio.market.rethrowCancellation { state.etfCountries(items) }.getOrNull()?.first ?: emptyMap()
    }
    val gemessen = messungen
    val verteilung = etf
    if (gemessen == null || verteilung == null) {
        EmptyState(if (fortschritt.second > 0) S.szProgress(fortschritt.first, fortschritt.second) else S.toolLoading)
        return
    }
    val posten = remember(items, quotes, verteilung, heim) {
        items.map { vp ->
            val s = vp.position.symbol
            val waehrung = app.tryfolio.engine.Runde9bLogik.currencyDistribution(s, quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR", heim) { k -> verteilung[k] }
            Szenarien.Posten(s, vp.position.name, vp.value, messbar = !vp.position.isDerivative, waehrung = waehrung)
        }
    }
    var wahlText by rememberSaveable { mutableStateOf("") }
    val wahl = remember(wahlText) { parseSteps(wahlText) }
    fun valueFor(s: Szenarien.Szenario) = Szenarien.clampValue(s, wahl[s.name] ?: s.standard)
    val zeilen = remember(posten, gemessen, wahl) {
        Szenarien.Szenario.entries.map { s -> Szenarien.calculateIt(s, Szenarien.clampValue(s, wahl[s.name] ?: s.standard), posten, gemessen) }
    }
    val skala = max(SKALA_MIN, zeilen.filter { it.belegt > 0.0 }.maxOfOrNull { max(abs(it.von), abs(it.bis)) } ?: 0.0)
    zeilen.forEach { z ->
        if (z.szenario.berechenbar) {
            SzenarioZeile(
                z, skala, signal.up, signal.down, onOpen,
                onStufe = { v -> wahlText = writeShockLevels(wahl + (z.szenario.name to v)) },
            )
        } else {
            val b = remember(posten, gemessen, heim, z.szenario) { Szenarien.affectedHoldings(z.szenario, posten, gemessen, heim) }
            // For the dollar the pure conversion is shown, as the currency shock in the crash test computes it
            val gewaehlt = valueFor(z.szenario)
            val umrechnung = if (z.szenario == Szenarien.Szenario.DOLLAR) remember(posten, heim, gewaehlt) { Szenarien.dollarConversionEffect(posten, heim, gewaehlt) } else null
            if (b != null) NoNumberRow(
                S.szName(z.szenario.name, shockText(z.szenario, gewaehlt)), b, onOpen,
                // The selected shock also goes into the crash test's currency shock (with home currency dollar)
                wert = umrechnung,
                verweis = if (umrechnung != null && zumWaehrungsschock != null) ({
                    if (Waehrungsschock.code(heim) == "USD" && gewaehlt != 0.0) waehrungWunsch = (gewaehlt > 0) to abs(gewaehlt).toFloat().coerceIn(5f, 30f)
                    zumWaehrungsschock.invoke()
                }) else null,
                steuerung = { ValuePicker(z.szenario, gewaehlt) { v -> wahlText = writeShockLevels(wahl + (z.szenario.name to v)) } },
            ) { x ->
                listOfNotNull(
                    // With the factor: „lief bisher gegen den Dollar“ instead of „lief bisher gegen“
                    app.tryfolio.i18n.Runde9bTexte.t("rich." + z.szenario.name + "." + x.richtung).ifBlank { S.szDirection(x.richtung) }.takeIf { it.isNotBlank() },
                    // If the dollar is home, the share is the one in foreign currency: the same word as in the crash test
                    (if (Waehrungsschock.code(heim) == "USD") S.ptFxLine(Fmt.pct(x.dollar * 100, 0)) else S.szDollarShare(Fmt.pct(x.dollar * 100, 0))).takeIf { x.dollar >= 0.005 },
                )
            }
        }
    }

    // Events without a number
    val total = items.sumOf { it.value }
    // Catalog matching of the positions off the main thread and only when the holdings change (not on every price tick)
    val bestandSchluessel = direkt.groupBy { it.position.symbol }.entries.joinToString("|") { (s, l) ->
        s + "=" + (if (total > 0) Math.round(l.sumOf { it.value } / total * 10_000.0) else 0L)
    }
    val bestandErgebnis by produceState<List<Bestand>?>(null, bestandSchluessel) {
        val roh = direkt.groupBy { it.position.symbol }.map { (s, l) -> Triple(s, l.first().position.name, l.sumOf { it.value }) }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            roh.map { (s, n, v) -> Bestand(catalogStockPicture(s, n), n, if (total > 0) v / total else 0.0) }
        }
    }
    val bestand = bestandErgebnis
    IntermediateHeading(S.szEreignisse, Modifier.padding(top = 12.dp))
    val index = remember { Einflussverzeichnis.geladen }
    val heute = remember { LocalDate.now().toEpochDay() }
    if (bestand == null) EmptyState(S.toolLoading) else Szenarien.Ereignis.entries.forEach { e ->
        NoNumberRow(S.szEvent(e.name), remember(bestand, e) { Szenarien.eventOf(e, index, bestand, heute) }, onOpen) { b ->
            listOf(if (b.rohstoffe.isNotEmpty()) S.szNeeds(b.rohstoffe.joinToString(", ") { it.name(isGermanUi()) }) else app.tryfolio.engine.Runde14z.listProofLabel(b.beleg, isGermanUi()) ?: b.beleg)
        }
    }
    // Sold options count with their amount towards the derivatives not computed
    val alle = valuation.positions.sumOf { abs(it.value) }
    val derivate = if (alle > 0) valuation.positions.filter { it.position.isDerivative }.sumOf { abs(it.value) } / alle else 0.0
    if (derivate > 0.0005) EmptyState(S.szDerivatives(Fmt.pct(derivate * 100, 0)))
}

@Composable
private fun SzenarioZeile(
    z: Szenarien.Zeile, skala: Double, auf: Color, ab: Color, onOpen: (String) -> Unit, onStufe: (Double) -> Unit,
) {
    var offen by rememberSaveable("sz-" + z.szenario.name) { mutableStateOf(false) }
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val belegt = z.belegt > 0.0005
    val farbe = when {
        !belegt -> sv
        z.von >= 0.0 -> auf
        z.bis <= 0.0 -> ab
        else -> sv
    }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S.szName(z.szenario.name, shockText(z.szenario, z.schock)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (belegt) rangeSpanText(z.von, z.bis, 1) else S.szKeinBeleg, style = MaterialTheme.typography.bodyMedium, color = farbe,
                    textAlign = TextAlign.End, maxLines = 1, softWrap = false,
                )
                ExpandArrow(offen, Modifier.padding(start = 10.dp))
            }
            Spacer(Modifier.height(6.dp))
            ValuationRangeBar(if (belegt) z.von else null, z.bis, skala, farbe)
            Text(
                S.szEvidenced(Fmt.pct(z.belegt * 100, 0)), style = MaterialTheme.typography.labelSmall, color = sv,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (offen) {
            ValuePicker(z.szenario, z.schock, onStufe)
            if (z.beitraege.isEmpty()) {
                EmptyState(S.szKeineBelegten)
            } else {
                IntermediateHeading(S.szGroessteBeitraege)
                var alleBeitraege by rememberSaveable("szb-" + z.szenario.name) { mutableStateOf(false) }
                (if (alleBeitraege) z.beitraege else z.beitraege.take(BEITRAEGE)).forEach { b ->
                    // On the right is the effect on the position, below it the weighted contribution to the portfolio (the row above
                    // names the sum of the contributions)
                    WorldRow(
                        b.posten.name, if (b.gewicht > 0.0) rangeSpanText(b.von / b.gewicht, b.bis / b.gewicht, 1) else rangeSpanText(b.von, b.bis, 1),
                        listOf(S.szShare(Fmt.pct(b.gewicht * 100, 1)) + "  " + app.tryfolio.i18n.Runde9bTexte.t("sz.beitrag", rangeSpanText(b.von, b.bis, 1))),
                        onClick = { onOpen(b.posten.symbol) },
                    )
                }
                if (z.beitraege.size > BEITRAEGE) ListArrow(alleBeitraege, label = if (alleBeitraege) null else S.bbAll(z.beitraege.size)) { alleBeitraege = !alleBeitraege }
            }
        }
    }
}

// Presets as a selection and a slider for an own value within the limits of the scenario
@Composable
private fun ValuePicker(s: Szenarien.Szenario, wert: Double, onWert: (Double) -> Unit) {
    if (s.stufen.size > 1) ToolChoice(null, s.stufen.map { shockText(s, it) to it }, wert, onWert)
    SliderRow(S.szEigenerWert, shockText(s, wert), wert.toFloat(), s.min.toFloat()..s.max.toFloat(), s.schritt.toFloat()) { onWert(Szenarien.clampValue(s, it.toDouble())) }
}

// Narrow bar around the zero line: von to bis (share of the portfolio) on a shared scale; without von only the track
@Composable
private fun ValuationRangeBar(von: Double?, bis: Double, skala: Double, farbe: Color) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    val null_ = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(spur, cornerRadius = r)
        val mitte = size.width / 2f
        if (von != null) {
            fun x(v: Double) = (mitte + (v / skala).coerceIn(-1.0, 1.0).toFloat() * mitte)
            val a = minOf(x(von), x(bis))
            val b = maxOf(x(von), x(bis))
            val breite = (b - a).coerceAtLeast(size.height)
            val links = ((a + b) / 2f - breite / 2f).coerceIn(0f, size.width - breite)
            drawRoundRect(farbe, topLeft = Offset(links, 0f), size = Size(breite, size.height), cornerRadius = r)
        }
        drawRect(null_, topLeft = Offset(mitte - 0.5.dp.toPx(), 0f), size = Size(1.dp.toPx(), size.height))
    }
}

// Row without a number (event or non-computable scenario): on the right "nicht berechenbar", below it the portfolio share of the
// affected positions; expanded the positions with their details. wert: for the dollar the pure conversion
// (share of the portfolio) instead of "nicht berechenbar", verweis leads, expanded, to the currency shock in the crash test.
@Composable
private fun NoNumberRow(
    titel: String, z: Szenarien.EreignisZeile, onOpen: (String) -> Unit, wert: Double? = null, verweis: (() -> Unit)? = null,
    steuerung: (@Composable () -> Unit)? = null,
    einzelheiten: (Szenarien.Betroffen) -> List<String>,
) {
    var offen by rememberSaveable("sz-" + z.kennung) { mutableStateOf(false) }
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val treffer = z.betroffen.isNotEmpty()
    // Without positions, slider and reference there is nothing to expand: no arrow, no tap
    val aufklappbar = treffer || steuerung != null || verweis != null
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().then(if (aufklappbar) Modifier.clickable(role = Role.Button) { offen = !offen } else Modifier).padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (wert != null) Fmt.signedPct(wert * 100, 1) + " " + S.dp("sz.umrechnung") else S.szNichtBerechenbar, style = MaterialTheme.typography.bodyMedium,
                    color = if (wert != null) LocalSignal.current.forChange(wert) else sv, maxLines = 1, softWrap = false,
                )
                if (aufklappbar) ExpandArrow(offen, Modifier.padding(start = 10.dp))
            }
            Text(
                if (treffer) S.szAffects(Fmt.pct(z.anteil * 100, 0)) else S.szKeinTreffer,
                style = MaterialTheme.typography.labelSmall, color = sv, modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (offen && steuerung != null) steuerung()
        if (offen && verweis != null) NavRow(S.dp("sz.crash"), S.dp("sz.crashUnter"), verweis)
        // [0.75] Expired assessments (einfluss.json without a new version) are shown instead of the list silently getting shorter
        z.abgelaufen?.let { (n, bis) -> WorldRow(S.abhAbgelaufen, n.toString(), listOf(S.abhExpiredNote(Fmt.date(bis * 86_400_000L)))) }
        if (offen && treffer) {
            IntermediateHeading(S.szBetroffenePositionen)
            z.betroffen.forEach { b ->
                WorldRow(
                    b.name, Fmt.pct(b.gewicht * 100, 1), einzelheiten(b).filter { it.isNotBlank() },
                    b.beleg.takeIf { it.isNotBlank() }?.let { kindAsOfText(b.art, null) }, onClick = { onOpen(b.symbol) },
                )
            }
        }
    }
}
