package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderNdGain
import app.tryfolio.i18n.LaenderIndizes084Texte
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.84] ND-GAIN in the countries' climate sheet: overall value with rank, vulnerability, readiness and change compared with the
// year ten years before. The device fetches the data from the source and stores it (AppState.ndGain); the rows appear
// only for countries with a value, first from the stored state, then with the freshly fetched one.
@Composable
internal fun ClimateNdGainRows(state: AppState, land: GlobusLand) {
    var gefunden by remember(land.a3) { mutableStateOf<Triple<LaenderNdGain.Datei, LaenderNdGain.Eintrag, LaenderNdGain.Platz?>?>(null) }
    LaunchedEffect(land.a3) {
        for (netz in listOf(false, true)) {
            val d = rethrowCancellation { state.ndGain.loadFrom(netz) }.getOrNull() ?: continue
            gefunden = withContext(Dispatchers.Default) {
                LaenderNdGain.forItem(d, land.a3)?.let { Triple(d, it, LaenderNdGain.placeFor(d, land.a3)) }
            }
        }
    }
    val (datei, e, platz) = gefunden ?: return
    val signal = LocalSignal.current
    LbSubHeader(LaenderIndizes084Texte.t("ndgain.kopf"))
    LbRow(
        LaenderIndizes084Texte.t("ndgain.gesamt"), Fmt.num(e.gesamt, 1) + " (" + datei.jahr + ")",
        if (e.gesamt >= 60.0) signal.up else if (e.gesamt < 45.0) signal.down else null,
    )
    platz?.let { LbRow(LaenderIndizes084Texte.t("ndgain.rang"), LaenderIndizes084Texte.t("ndgain.rangWert", it.rang.toString(), it.von.toString())) }
    // Vulnerability: lower is better
    LbRow(
        LaenderIndizes084Texte.t("ndgain.verwundbarkeit"), Fmt.num(e.verwundbarkeit, 1),
        if (e.verwundbarkeit >= 50.0) signal.down else if (e.verwundbarkeit < 35.0) signal.up else null,
    )
    LbRow(
        LaenderIndizes084Texte.t("ndgain.bereitschaft"), Fmt.num(e.bereitschaft, 1),
        if (e.bereitschaft >= 60.0) signal.up else if (e.bereitschaft < 35.0) signal.down else null,
    )
    LaenderNdGain.changeOf(e)?.let { LbRow(LaenderIndizes084Texte.t("ndgain.aenderung", datei.vor.toString()), Fmt.signedPoints(it, 1)) }
    LbNote(LaenderIndizes084Texte.t("ndgain.hinweis"))
    SourceBar(listOf(LaenderIndizes084Texte.t("quelle.ndgain") to LaenderNdGain.SEITE))
}
