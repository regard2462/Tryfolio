package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Boersenlinks
import app.tryfolio.i18n.S
import app.tryfolio.market.GlobusIndizes
import app.tryfolio.market.IndexSelbst
import app.tryfolio.market.IndexStand
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

// [Globus Boersen 0.73] Line of the benchmark index in the country sheet: name and daily change, grey with the date if outdated,
// for countries without a price factually "Keine Boerse" (No exchange) or "Kein frei abrufbarer Index" (No freely available index);
// countries with self-fetch offer loading there.
@Composable
internal fun IndexZeile(state: AppState, a2: String, index: GlobusIndizes.Index?, stand: IndexStand.Wert?, onInfo: (Pair<String, String>) -> Unit) {
    val signal = LocalSignal.current
    val stumm by state.globusStumm.collectAsStateWithLifecycle()
    val quelleStumm = a2 in stumm
    val heute = remember { LocalDate.now() }
    val frisch = stand != null && IndexStand.frisch(stand, heute)
    val selbst = IndexSelbst.fuer(a2)
    val ausSelbst = stand?.quelle?.startsWith("selbst:") == true
    if (index == null && selbst == null) {
        if (a2 in IndexStand.OHNE_BOERSE) LbZeile(S.lbBoerseLabel, S.lbKeineBoerse)
        else {
            // If the country has an exchange page, a tap on the line opens it (like "Kurse an der ..." (Prices at ...) for the companies)
            val link = Boersenlinks.fuer(a2)
            val uri = appLinks()
            LbZeile(S.lbKeinIndexLabel, S.lbKeinIndex, null, link?.let { l -> { runCatching { uri.openUri(l.adresse) }; Unit } })
        }
        return
    }
    // The index the value shown comes from
    val gewaehlt: GlobusIndizes.Index? = when {
        stand == null -> index
        stand.quelle.startsWith("yahoo") -> GlobusIndizes.NACH_LAND[a2]
        stand.quelle.startsWith("direkt:") -> app.tryfolio.market.BoersenDirekt.QUELLEN.firstOrNull { "direkt:" + it.id == stand.quelle }?.let { GlobusIndizes.Index(it.id, it.index) }
        else -> null
    }
    val info: Pair<String, String>?
    val label: String
    if (gewaehlt != null) {
        label = when {
            gewaehlt.etf -> S.lbEtfLabel(gewaehlt.symbol)
            gewaehlt.laenderIndex -> S.lbLaenderIndexLabel(gewaehlt.name)
            else -> S.lbIndexLabel(gewaehlt.name)
        }
        info = label to when {
            gewaehlt.etf -> S.globusIndexEtf(gewaehlt.name)
            gewaehlt.laenderIndex -> S.lbLaenderIndexInfo(gewaehlt.name)
            else -> S.lbIndexInfo(gewaehlt.name)
        }
    } else if (selbst != null) {
        label = S.lbIndexSelbstLabel(selbst.index)
        info = label to S.lbIndexSelbstInfo(selbst.index)
    } else {
        LbZeile(S.lbKeinIndexLabel, S.lbKeinIndex)
        return
    }
    val farbe = if (stand != null && frisch) (if (stand.prozent >= 0) signal.up else signal.down) else MaterialTheme.colorScheme.onSurfaceVariant
    LbZeile(label, stand?.let { Fmt.signedPct(it.prozent) } ?: "–", farbe) { onInfo(info) }
    if (stand != null && !frisch) {
        val ms = stand.kursDatum.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        LbZeile(S.lbStandVom, Fmt.date(ms))
    }
    // Source repeatedly without a response and no fresh value: say once briefly what the cause may be
    if (quelleStumm && !frisch) LbHinweis(S.lbIndexQuelleStumm)
    // Self-fetch: only offer where there is no fresh value from Yahoo or direct fetch
    if (selbst != null && (stand == null || ausSelbst || !frisch)) {
        val uri = appLinks()
        val scope = rememberCoroutineScope()
        var offen by remember(a2) { mutableStateOf(false) }
        val imBrowser = app.tryfolio.plattform.quellenImBrowser()
        Text(
            S.lbIndexSelbstOeffnen, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable { if (imBrowser) offen = true else runCatching { uri.openUri(selbst.adresse) } }.padding(horizontal = 20.dp, vertical = 10.dp),
        )
        if (offen) SelbstSeite(
            Boersenlinks.Link(selbst.name, selbst.adresse), onZu = { offen = false },
            onSeite = { html ->
                offen = false
                scope.launch { state.showToast(if (state.indexSelbstUebernehmen(selbst.id, html)) S.globusIndexSelbstFertig else S.globusIndexSelbstLeer) }
            },
        )
    }
}
