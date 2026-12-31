package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.HistorieJst
import app.tryfolio.engine.HistorieRechner
import app.tryfolio.engine.Regionen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S

// [0.78] Historical assumptions in the calculators (wealth accumulation, withdrawal plan): choice „Eigene“ (Own), „Historisch Welt“ (Historical World)
// and
// „Historisch <Land der Einstellungen>“ (Historical <country from settings>). With a historical choice, instead of the sliders for return and volatility
// the computed values are shown with period and the range across all periods of the chosen length; plus the choice between
// random and historical sequences.

// World and the country from the settings (null if the source has no stock returns for the country); zitat: citation and license
// of the source, as it requires them
internal class HistBasen(val welt: HistorieRechner.Basis?, val land: HistorieRechner.Basis?, val landName: String, val zitat: String) {
    fun basisOf(wahl: Int): HistorieRechner.Basis? = when (wahl) { 1 -> welt; 2 -> land; else -> null }
    fun name(b: HistorieRechner.Basis): String = if (b.kennung == HistorieRechner.WELT) S.hrWeltName else landName
}

@Composable
internal fun rememberHistBases(state: AppState): HistBasen? {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var st by remember { mutableStateOf(HistorieLader.storedValue()) }
    LaunchedEffect(Unit) { HistorieLader.levelsOf { st = it } }
    val d: HistorieJst.Datei = st?.jst ?: return null
    return remember(d, settings.land, I18n.locale) {
        val code = settings.land.ifBlank { "DE" }
        HistBasen(
            HistorieRechner.worldBasis(d), HistorieRechner.A3[code]?.let { HistorieRechner.countryOf(d, it) },
            Regionen.countryOf(code).name(I18n.locale.language == "de"), sourcesText(d),
        ).takeIf { it.welt != null || it.land != null }
    }
}

// Choice of assumptions: 0 own sliders, 1 World, 2 country. While the data is missing, a loading line is shown.
@Composable
internal fun HistAssumptionChoice(b: HistBasen?, wahl: Int, onWahl: (Int) -> Unit) {
    if (b == null) {
        LbNote(S.hrAnnahmen + ": " + S.histLaedt)
        return
    }
    val optionen = listOfNotNull(S.hrEigene to 0, b.welt?.let { S.hrWelt to 1 }, b.land?.let { S.hrCountry(b.landName) to 2 })
    // Boxes of equal width on one line, names wrap at word boundaries
    ToolGrid(S.hrAnnahmen, optionen, wahl, spalten = optionen.size, innen = 4.dp, onSelect = onWahl)
}

// Computed values instead of the sliders: return and volatility with period, worst and best period of `jahre`
// years, and the choice of the histories if there are enough start years.
@Composable
internal fun HistAssumptionRows(b: HistBasen, basis: HistorieRechner.Basis, jahre: Int, folgen: Boolean, onFolgen: (Boolean) -> Unit) {
    val signal = LocalSignal.current
    val k = remember(basis) { HistorieRechner.metricsFor(basis) }
    val band = remember(basis, jahre) { HistorieRechner.outcomeRange(basis, jahre) }
    KeyValueRow(S.hrRendite, Fmt.signedPct(k.rendite, 1), hint = S.hrRange(b.name(basis), k.erstes, k.letztes))
    KeyValueRow(S.toolVolatility, Fmt.pct(k.schwankung, 0))
    if (band != null && band.faelle >= HistorieRechner.MIN_FAELLE) {
        KeyValueRow(
            S.hrWorst(jahre), Fmt.signedPct(band.schlecht.rendite, 1), if (band.schlecht.rendite >= 0) signal.up else signal.down,
            hint = S.hrPeriodReal(band.schlecht.von, band.schlecht.bis),
        )
        KeyValueRow(
            S.hrBest(jahre), Fmt.signedPct(band.best.rendite, 1), if (band.best.rendite >= 0) signal.up else signal.down,
            hint = S.hrPeriodReal(band.best.von, band.best.bis),
        )
        ToolChoice(S.hrVerlaeufe, listOf(S.hrZufall to false, S.hrFolgen to true), folgen, onFolgen)
    }
}

// Note below the result: where the numbers come from and what they cannot do
internal fun histNote(b: HistBasen, basis: HistorieRechner.Basis, folgen: HistFolgen?, zusatz: String = ""): String {
    val welt = if (basis.kennung == HistorieRechner.WELT) " " + S.hrWorldInfo(basis.laender) else ""
    val kopf = if (folgen != null) S.hrNoteSequence(b.name(basis), folgen.ersterStart, folgen.letzterStart, folgen.jahre)
    else S.hrNoteRandom(b.name(basis), basis.erstes, basis.letztes)
    return kopf + welt + (if (zusatz.isEmpty()) "" else " $zusatz") + " " + S.hrNoteEnde + "\n\n" + b.zitat
}

// First and last start year and the length of the sequences (years)
internal class HistFolgen(val ersterStart: Int, val letzterStart: Int, val jahre: Int)

// Source of the historical returns with license, for the appendix at the end of the calculator
internal fun histSource(): QuelleLink = LaenderQuellen.jst().let { (n, u) -> requiredSource(n, u) ?: QuelleLink(n, u) }
