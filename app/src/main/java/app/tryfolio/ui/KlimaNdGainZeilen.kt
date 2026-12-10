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
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.84] ND-GAIN im Klimablatt der Laender: Gesamtwert mit Rang, Verwundbarkeit, Bereitschaft und Veraenderung gegenueber dem
// Jahr vor zehn Jahren. Die Daten holt das Geraet von der Quelle und speichert sie (AppState.ndGain); die Zeilen erscheinen
// nur fuer Laender mit Wert, erst aus dem gespeicherten Stand, dann mit dem frisch geholten.
@Composable
internal fun KlimaNdGainZeilen(state: AppState, land: GlobusLand) {
    var gefunden by remember(land.a3) { mutableStateOf<Triple<LaenderNdGain.Datei, LaenderNdGain.Eintrag, LaenderNdGain.Platz?>?>(null) }
    LaunchedEffect(land.a3) {
        for (netz in listOf(false, true)) {
            val d = ohneAbbruch { state.ndGain.laden(netz) }.getOrNull() ?: continue
            gefunden = withContext(Dispatchers.Default) {
                LaenderNdGain.fuer(d, land.a3)?.let { Triple(d, it, LaenderNdGain.platz(d, land.a3)) }
            }
        }
    }
    val (datei, e, platz) = gefunden ?: return
    val signal = LocalSignal.current
    LbUnterkopf(LaenderIndizes084Texte.t("ndgain.kopf"))
    LbZeile(
        LaenderIndizes084Texte.t("ndgain.gesamt"), Fmt.num(e.gesamt, 1) + " (" + datei.jahr + ")",
        if (e.gesamt >= 60.0) signal.up else if (e.gesamt < 45.0) signal.down else null,
    )
    platz?.let { LbZeile(LaenderIndizes084Texte.t("ndgain.rang"), LaenderIndizes084Texte.t("ndgain.rangWert", it.rang.toString(), it.von.toString())) }
    // Verwundbarkeit: niedriger ist besser
    LbZeile(
        LaenderIndizes084Texte.t("ndgain.verwundbarkeit"), Fmt.num(e.verwundbarkeit, 1),
        if (e.verwundbarkeit >= 50.0) signal.down else if (e.verwundbarkeit < 35.0) signal.up else null,
    )
    LbZeile(
        LaenderIndizes084Texte.t("ndgain.bereitschaft"), Fmt.num(e.bereitschaft, 1),
        if (e.bereitschaft >= 60.0) signal.up else if (e.bereitschaft < 35.0) signal.down else null,
    )
    LaenderNdGain.aenderung(e)?.let { LbZeile(LaenderIndizes084Texte.t("ndgain.aenderung", datei.vor.toString()), Fmt.signedPunkte(it, 1)) }
    LbHinweis(LaenderIndizes084Texte.t("ndgain.hinweis"))
    QuellenLeiste(listOf(LaenderIndizes084Texte.t("quelle.ndgain") to LaenderNdGain.SEITE))
}
