package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.i18n.Betrieb0812Texte
import app.tryfolio.market.QuartalsXbrl
import app.tryfolio.quarterlyResults
import app.tryfolio.ui.umbruch.Text
import java.time.LocalDate
import java.time.ZoneId

// [0.88] Rows in the section "Wovon sie lebt" (what it lives on): revenue per segment in the last quarter with change from the prior-year quarter, below it
// operating metrics (stores, subscribers ...), as far as the company reports them in the XBRL part of the 10-Q. The rows load when the section
// is opened; without segments and without metrics nothing is shown.

private fun amountInputText(v: Double, waehrung: String): String {
    val k = Fmt.compact(v).replace(' ', ' ')
    return if (waehrung.isBlank()) k else Fmt.textWithSymbol(k, Derivatives.currencySymbol(waehrung)).replace(' ', ' ')
}

private fun changeBetween(jetzt: Double, vorher: Double?): Double? = vorher?.takeIf { it > 0.0 }?.let { jetzt / it - 1.0 }

private fun quarterlyMetricName(n: String): String =
    Betrieb0812Texte.t("bk." + n.lowercase().replace(" ", "")).ifBlank { n }

private fun quarterPeriodText(a: QuartalsXbrl.Auswertung): String {
    val ms = runCatching { LocalDate.parse(a.stichtag).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
    return if (a.periode.startsWith("Q") && a.jahr > 0) "${a.periode} ${a.jahr}" else ms?.let { Fmt.date(it) } ?: a.stichtag
}

@Composable
internal fun QuarterlySection(state: AppState, symbol: String) {
    var erg by remember(symbol) { mutableStateOf<QuartalsXbrl.Auswertung?>(null) }
    var fertig by remember(symbol) { mutableStateOf(false) }
    // Load once more after the SEC pause has expired: if the section was empty because of the pause, it fills now
    val pausenTakt = secPauseTick()
    LaunchedEffect(symbol, pausenTakt) { erg = state.quarterlyResults(symbol)?.auswertung ?: erg; fertig = true }
    val a = erg
    if (a == null) {
        // If the SEC is paused and nothing is stored, the reason is shown where the rows would be
        if (fertig) secNoticeText(symbol)?.let { SecNoticeRow(it) }
        return
    }
    if (a.segmente.isEmpty() && a.kennzahlen.isEmpty()) return
    var info by rememberSaveable(symbol, "quartal-info") { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val stichtagMs = runCatching { LocalDate.parse(a.stichtag).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
    Row(
        Modifier.fillMaxWidth().rowClick(role = Role.Button) { info = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindBadge(Einflussverzeichnis.Art.GEMELDET)
        Spacer(Modifier.width(10.dp))
        Text(Betrieb0812Texte.t("kopf", quarterPeriodText(a)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        stichtagMs?.let { Text(Fmt.date(it), style = MaterialTheme.typography.labelSmall, color = grau.copy(alpha = 0.75f), softWrap = false) }
    }
    if (a.segmente.isNotEmpty()) {
        Text(
            Betrieb0812Texte.t(if (a.art == 1) "regionen" else "segmente"), style = MaterialTheme.typography.labelMedium, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        val basis = a.umsatz?.takeIf { it > 0.0 } ?: a.segmente.sumOf { it.w }
        a.segmente.forEachIndexed { i, s ->
            val yoy = changeBetween(s.w, s.v)
            val teile = buildList {
                add(GewinnTeil(amountInputText(s.w, a.waehrung), false))
                yoy?.let { add(GewinnTeil(Betrieb0812Texte.t("vorjahr", Fmt.signedPct(it * 100.0, 1).replace(' ', ' ')), it < 0.0)) }
            }
            BalkenZeile(app.tryfolio.engine.QuartalsNamen.segmentInsight(s.n, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE), (s.w / basis).coerceIn(0.0, 1.0), AnteilsFarben.sequenceOf(i), teile) { info = true }
        }
    }
    if (a.kennzahlen.isNotEmpty()) {
        Text(
            Betrieb0812Texte.t("betrieb"), style = MaterialTheme.typography.labelMedium, color = grau,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 2.dp),
        )
        a.kennzahlen.forEach { k ->
            val wert = if (k.w >= 1e6) Fmt.compact(k.w) else Fmt.num(k.w, 0)
            KeyValueRow(quarterlyMetricName(k.n), wert, onClick = { info = true }, hint = k.v?.let { Betrieb0812Texte.t("vorjahrWert", if (it >= 1e6) Fmt.compact(it) else Fmt.num(it, 0)) })
        }
    }
    if (info) {
        val konzern = a.umsatz?.let { u ->
            Betrieb0812Texte.t("info.konzern", amountInputText(u, a.waehrung), changeBetween(u, a.umsatzVorjahr)?.let { Fmt.signedPct(it * 100.0, 1) } ?: "–")
        }.orEmpty()
        MarketInfoSheet(Betrieb0812Texte.t("info.titel"), Betrieb0812Texte.t("info.text") + if (konzern.isNotBlank()) "\n\n$konzern" else "") { info = false }
    }
}
