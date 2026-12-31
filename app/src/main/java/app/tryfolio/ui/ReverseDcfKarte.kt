package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import kotlin.math.roundToInt

// Median P/E of a security's sector from the prices of the catalog stocks of the same sector; null without enough securities.
internal suspend fun sectorPe(state: AppState, symbol: String): Double? {
    val katalog = Catalog.get()
    val branche = katalog.aktien.firstOrNull { it.s == symbol }?.i?.takeIf { it.isNotBlank() } ?: return null
    val andere = katalog.aktien.filter { it.i == branche && it.s != symbol }.map { it.s }.take(80)
    if (andere.size < 5) return null
    val kurse = runCatching { state.market.snapshot(andere) }.getOrDefault(emptyMap())
    return ReverseDcf.sectorPe(kurse.values.map { it.peRatio })
}

// Reverse DCF with the valuation numbers of a stock: which earnings growth over ten years is in today's P/E,
// with selectable return expectation and selectable P/E at the end. With a loss (no positive P/E) it is left out.
@Composable
fun ReverseDcfCard(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kgvSchnitt: Double? = null) {
    val p = profile ?: return
    val kgv = pagePeRatio(p, quote) ?: return
    // With an earnings peak the valuation row of the page also computes with the P/E on average earnings
    val kgvRechnung = kgvSchnitt ?: kgv
    if (p.eps < 0) return
    var branche by remember(symbol) { mutableStateOf<Double?>(null) }
    var brancheGeladen by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) { branche = sectorPe(state, symbol); brancheGeladen = true }
    var rendite by rememberSaveable(symbol) { mutableFloatStateOf(8f) }
    // Target P/E: 0 = not yet chosen, then sector average or 15
    var ziel by rememberSaveable(symbol) { mutableFloatStateOf(0f) }
    val brancheRund = branche?.let { it.roundToInt().coerceIn(8, 35).toFloat() }
    val zielKgv = if (ziel > 0f) ziel else app.tryfolio.engine.Bewertungsblick.targetPe(branche).toFloat()
    val e = ReverseDcf.growthOf(kgvRechnung, rendite.toDouble(), zielKgv.toDouble(), dividendenrendite = p.dividendYield) ?: return

    SectionHeader(S.rdTitel)
    val satz = if (e.ausserhalb) S.rdSentenceEdge(Fmt.pct(e.wachstum, 0), e.wachstum > 0) else S.rdSentence(Fmt.pct(e.wachstum, 1))
    Text(satz, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    Text(S.rdPeNow(Fmt.num(kgv, 2) + "×"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp))
    if (kgvSchnitt != null) {
        Text(Korrektur081Texte.t("rd.schnitt", Fmt.num(kgvSchnitt, 2) + "×"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
    }
    SliderRow(S.rdRendite, Fmt.pct(rendite.toDouble(), 1), rendite, 6f..12f, 0.5f) { rendite = it }
    SliderRow(S.rdZielKgv, Fmt.num(zielKgv.toDouble(), 0) + "×", zielKgv, 8f..35f, 1f) { ziel = it }
    if (brancheGeladen) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("15×", zielKgv == 15f) { ziel = 15f }
            brancheRund?.let { b -> Chip(S.rdSector(Fmt.num(b.toDouble(), 0) + "×"), zielKgv == b) { ziel = b } }
        }
    }
    // For comparison: past earnings growth (annual earnings) and the analysts' expectation (expected against
    // current P/E, the price cancels out)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    ReverseDcf.pastGrowth(p.yearly.map { it.earnings })?.let { g ->
        Text(S.rdSoFar(Fmt.signedPct(g, 1), p.yearly.size - 1), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
        // [0.90] A starting year far below the others (Salesforce 0,2 Mrd. to 7,5 Mrd.: 230 % per year) turns past growth into a recovery
        if (app.tryfolio.engine.LynchTyp.isStartYearWeak(p.yearly.map { it.earnings })) {
            Text(
                app.tryfolio.i18n.Fassung090Befunde2Texte.t("rd.basisjahr", p.yearly.first().label.take(4)), style = MaterialTheme.typography.bodySmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp),
            )
        }
    }
    p.forwardPe.takeIf { it > 0 }?.let { f ->
        Text(S.rdAnalysts(Fmt.signedPct((kgv / f - 1.0) * 100.0, 1)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
    }
    // [0812] Scenarios: base with the analysts' expectation (otherwise past growth), bear and bull one standard deviation of past growth below and above
    val erwartetWachstum = p.forwardPe.takeIf { it > 0 }?.let { (kgv / it - 1.0) * 100.0 }
    // [0.90] One-year expectation and dispersion of a few years do not run on for ten years: base and range are limited (Szenario.begrenzt)
    val basisRoh = erwartetWachstum ?: ReverseDcf.pastGrowth(p.yearly.map { it.earnings })
    val streuungRoh = app.tryfolio.engine.Szenario.rangeFromDispersion(p.yearly.map { it.earnings })
    val begrenzt = if (basisRoh != null && streuungRoh != null) app.tryfolio.engine.Szenario.limited(basisRoh, streuungRoh) else null
    val basisWachstum = begrenzt?.first
    val streuung = begrenzt?.second
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    if (basisWachstum != null && streuung != null) {
        val sz = app.tryfolio.engine.Szenario.calculateIt(kgvRechnung, zielKgv.toDouble(), app.tryfolio.engine.Bewertungsblick.JAHRE, basisWachstum, streuung, rendite.toDouble(), p.dividendYield)
        if (sz != null) {
            // [0.90] Like all prices of the sheet, the maximum price is in the display currency
            val hoechst = quote?.takeIf { it.nativePrice > 0 }?.let { q ->
                SeitenWaehrung(Fmt.anzeigeWaehrung, fx).priceFor(q.nativePrice * sz.hoechstFaktor, q.nativeCurrency)
            }
            ScenarioRows(sz, rendite.toDouble(), hoechst)
        }
    }
    NoteInfo(S.rdHinweis)
}
