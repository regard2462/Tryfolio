package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Enso
import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.rethrowCancellation
import kotlin.math.abs

// [Engpaesse] World situation below the layer „Engpaesse“ (bottlenecks): ENSO (NOAA) and the tension areas. Expandable; the data is
// only loaded when the box is open.
@Composable
internal fun WorldSituationBox(state: AppState, onOpen: (String) -> Unit) {
    var offen by rememberSaveable { mutableStateOf(true) }
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.weltlageTitel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        ExpandArrow(offen)
    }
    if (!offen) return
    EnsoSection(state, onOpen)
    TensionSection(state, onOpen)
    UncertaintySection()
    SourcesAppendix(
        listOf(
            QuelleLink("IWF PortWatch", "https://portwatch.imf.org/"), QuelleLink("GDELT", "https://www.gdeltproject.org/"),
            QuelleLink("Geopolitical Risk Index (CC BY), Caldara und Iacoviello", "https://www.matteoiacoviello.com/gpr.htm"),
            QuelleLink("Economic Policy Uncertainty (CC BY 4.0), Baker, Bloom und Davis", "https://www.policyuncertainty.com/"),
        ),
    )
}

private fun signOf(v: Double): String = (if (v > 0) "+" else if (v < 0) "−" else "") + Fmt.num(abs(v), 2)

@Composable
private fun EnsoSection(state: AppState, onOpen: (String) -> Unit) {
    var status by remember { mutableStateOf<Enso.Status?>(null) }
    var index by remember { mutableStateOf<Enso.Index?>(null) }
    var fertig by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) {
        status = rethrowCancellation { state.ensoStatus() }.getOrNull()
        index = rethrowCancellation { state.ensoIndex() }.getOrNull()
        fertig = true
    }
    if (!fertig) {
        Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        return
    }
    val letzter = index?.punkte?.lastOrNull()
    if (status == null && letzter == null) return
    IntermediateHeading(S.ensoTitel)
    status?.let { st ->
        KeyValueRow(S.ensoStatus, S.ensoStateText(st.zustand), onClick = { info = S.ensoStatus to S.ensoStatusInfo })
    }
    if (letzter != null) {
        KeyValueRow(S.ensoIndex, signOf(letzter.wert) + " (" + ensoSeason(letzter.saison) + " " + letzter.jahr + ")", onClick = { info = S.ensoIndex to S.ensoIndexInfo })
        KeyValueRow(S.ensoStaerke, S.ensoStrengthText(Enso.strengthOf(letzter.wert)), onClick = { info = S.ensoStaerke to S.ensoStaerkeInfo })
        val punkte = index?.punkte.orEmpty()
        if (punkte.size >= 6) {
            IndexLine(punkte.map { it.wert }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp).height(64.dp))
            EdgeLabelRow(
                ensoSeason(punkte.first().saison) + " " + punkte.first().jahr, ensoSeason(punkte.last().saison) + " " + punkte.last().jahr,
                Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
        }
    }
    KeyValueRow(S.ensoFolgenNino, "", onClick = { info = S.ensoFolgenNino to S.ensoFolgenNinoInfo })
    KeyValueRow(S.ensoFolgenNina, "", onClick = { info = S.ensoFolgenNina to S.ensoFolgenNinaInfo })
    SecuritiesList(Enso.WERTE, onOpen)
    NavRow(S.wnTitel, S.abhWirkungUnter) { onOpen(WIRKUNG_PRAEFIX + "klima:enso") }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

// Three-month values of the index: zero line, dashed the thresholds of plus and minus 0.5 degrees
@Composable
private fun IndexLine(werte: List<Double>, modifier: Modifier) {
    val farbe = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.outline
    val signal = LocalSignal.current
    val messer = rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(modifier) {
        val hi = maxOf(werte.max(), 1.0)
        val lo = minOf(werte.min(), -1.0)
        fun y(v: Double) = size.height * (1f - ((v - lo) / (hi - lo)).toFloat())
        fun x(i: Int) = size.width * i / (werte.size - 1)
        // Warm phase (El Nino) above the upper threshold, cold one (La Nina) below the lower one, lightly tinted
        drawRect(signal.warn.copy(alpha = 0.14f), Offset(0f, 0f), Size(size.width, y(Enso.SCHWELLE)))
        drawRect(signal.link.copy(alpha = 0.14f), Offset(0f, y(-Enso.SCHWELLE)), Size(size.width, size.height - y(-Enso.SCHWELLE)))
        drawLine(grau, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.2f * density)
        for (s in listOf(Enso.SCHWELLE, -Enso.SCHWELLE)) drawLine(grau, Offset(0f, y(s)), Offset(size.width, y(s)), strokeWidth = 1f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        // Numbers at the left edge above their line; the names of the phases on the right in the areas
        for (s in listOf(Enso.SCHWELLE, 0.0, -Enso.SCHWELLE)) {
            val t = messer.measure(if (s == 0.0) "0" else signedNumber(s, 1), zahlStil)
            drawText(t, topLeft = Offset(0f, (y(s) - t.size.height).coerceAtLeast(0f)))
        }
        for ((name, oben) in listOf(DiagrammTexte.t("enso.nino") to true, DiagrammTexte.t("enso.nina") to false)) {
            val t = messer.measure(name, zahlStil)
            val platz = if (oben) y(Enso.SCHWELLE) else size.height - y(-Enso.SCHWELLE)
            if (platz >= t.size.height) drawText(t, topLeft = Offset(size.width - t.size.width, if (oben) 0f else size.height - t.size.height))
        }
        val p = Path()
        werte.forEachIndexed { i, v -> if (i == 0) p.moveTo(x(i), y(v)) else p.lineTo(x(i), y(v)) }
        drawPath(p, farbe, style = Stroke(width = 2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// [UI-24] Three-month abbreviation of the ENSO index as a month span: ASO becomes "Aug bis Okt" (EN "Aug to Oct").
internal fun ensoSeason(code: String): String {
    val mitte = listOf("DJF", "JFM", "FMA", "MAM", "AMJ", "MJJ", "JJA", "JAS", "ASO", "SON", "OND", "NDJ").indexOf(code)
    if (mitte < 0) return code
    val loc = app.tryfolio.i18n.I18n.locale
    fun m(i: Int) = java.time.Month.of(Math.floorMod(i, 12) + 1).getDisplayName(java.time.format.TextStyle.SHORT, loc).trimEnd('.')
    return m(mitte - 1) + (if (loc.language == "de") " bis " else " to ") + m(mitte + 1)
}
