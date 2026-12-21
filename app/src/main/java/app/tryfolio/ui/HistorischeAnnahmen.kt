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
    fun basis(wahl: Int): HistorieRechner.Basis? = when (wahl) { 1 -> welt; 2 -> land; else -> null }
    fun name(b: HistorieRechner.Basis): String = if (b.kennung == HistorieRechner.WELT) S.hrWeltName else landName
}

@Composable
internal fun rememberHistBasen(state: AppState): HistBasen? {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var st by remember { mutableStateOf(HistorieLader.gespeichert()) }
    LaunchedEffect(Unit) { HistorieLader.stufen { st = it } }
    val d: HistorieJst.Datei = st?.jst ?: return null
    return remember(d, settings.land, I18n.locale) {
        val code = settings.land.ifBlank { "DE" }
        HistBasen(
            HistorieRechner.welt(d), HistorieRechner.A3[code]?.let { HistorieRechner.land(d, it) },
            Regionen.land(code).name(I18n.locale.language == "de"), quellenText(d),
        ).takeIf { it.welt != null || it.land != null }
    }
}

// Choice of assumptions: 0 own sliders, 1 World, 2 country. While the data is missing, a loading line is shown.
@Composable
internal fun HistAnnahmenWahl(b: HistBasen?, wahl: Int, onWahl: (Int) -> Unit) {
    if (b == null) {
        LbHinweis(S.hrAnnahmen + ": " + S.histLaedt)
        return
    }
    val optionen = listOfNotNull(S.hrEigene to 0, b.welt?.let { S.hrWelt to 1 }, b.land?.let { S.hrLand(b.landName) to 2 })
    // Boxes of equal width on one line, names wrap at word boundaries
    ToolFelder(S.hrAnnahmen, optionen, wahl, spalten = optionen.size, innen = 4.dp, onSelect = onWahl)
}

// Computed values instead of the sliders: return and volatility with period, worst and best period of `jahre`
// years, and the choice of the histories if there are enough start years.
@Composable
internal fun HistAnnahmenZeilen(b: HistBasen, basis: HistorieRechner.Basis, jahre: Int, folgen: Boolean, onFolgen: (Boolean) -> Unit) {
    val signal = LocalSignal.current
    val k = remember(basis) { HistorieRechner.kennzahlen(basis) }
    val band = remember(basis, jahre) { HistorieRechner.bandbreite(basis, jahre) }
    KeyValueRow(S.hrRendite, Fmt.signedPct(k.rendite, 1), hint = S.hrSpanne(b.name(basis), k.erstes, k.letztes))
    KeyValueRow(S.toolVolatility, Fmt.pct(k.schwankung, 0))
    if (band != null && band.faelle >= HistorieRechner.MIN_FAELLE) {
        KeyValueRow(
            S.hrSchlecht(jahre), Fmt.signedPct(band.schlecht.rendite, 1), if (band.schlecht.rendite >= 0) signal.up else signal.down,
            hint = S.hrZeitraumReal(band.schlecht.von, band.schlecht.bis),
        )
        KeyValueRow(
            S.hrBest(jahre), Fmt.signedPct(band.best.rendite, 1), if (band.best.rendite >= 0) signal.up else signal.down,
            hint = S.hrZeitraumReal(band.best.von, band.best.bis),
        )
        ToolChoice(S.hrVerlaeufe, listOf(S.hrZufall to false, S.hrFolgen to true), folgen, onFolgen)
    }
}

// Note below the result: where the numbers come from and what they cannot do
internal fun histNote(b: HistBasen, basis: HistorieRechner.Basis, folgen: HistFolgen?, zusatz: String = ""): String {
    val welt = if (basis.kennung == HistorieRechner.WELT) " " + S.hrWeltInfo(basis.laender) else ""
    val kopf = if (folgen != null) S.hrNoteFolgen(b.name(basis), folgen.ersterStart, folgen.letzterStart, folgen.jahre)
    else S.hrNoteZufall(b.name(basis), basis.erstes, basis.letztes)
    return kopf + welt + (if (zusatz.isEmpty()) "" else " $zusatz") + " " + S.hrNoteEnde + "\n\n" + b.zitat
}

// First and last start year and the length of the sequences (years)
internal class HistFolgen(val ersterStart: Int, val letzterStart: Int, val jahre: Int)

// Source of the historical returns with license, for the appendix at the end of the calculator
internal fun histQuelle(): QuelleLink = LaenderQuellen.jst().let { (n, u) -> pflichtQuelle(n, u) ?: QuelleLink(n, u) }
