package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.KursNachZahlen
import app.tryfolio.engine.KurszielVerlauf
import app.tryfolio.engine.ListenAuswahl
import app.tryfolio.engine.Szenario
import app.tryfolio.engine.Trendregime
import app.tryfolio.i18n.MarktDaten0812Texte as T
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.ui.umbruch.Text

// Rows from the round of 08.12.2026, all in existing sections: price reaction after results, price target history, scenarios
// below the reverse DCF, trend regime in the indicator sheet, IPO filters.

// Row with label and value; a tap shows the explanation below.
@Composable
internal fun ExplainableValue(label: String, wert: String, farbe: Color?, info: String) {
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        KeyValueRow(label, wert, valueColor = farbe, onClick = { offen = !offen })
        if (offen) Text(
            info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
}

// Is the main source Yahoo currently pausing after a refusal (too many fetches)? The pause is on the device (AbrufAblage).
internal fun isSourceBrieflyPaused(): Boolean = app.tryfolio.engine.AnzeigeZustand.errorKind(
    ohneNetz = false, quelleAus = false,
    pausiert = app.tryfolio.engine.Quellenbuendel.blockKeysFor("yahoo", listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com"))
        .any { app.tryfolio.market.AbrufAblage.isBlocked(it) },
) == app.tryfolio.engine.AnzeigeZustand.Fehlerart.PAUSIERT

// Age as text: just now, N min ago, N h ago, yesterday, N days ago
internal fun relativeAgeLabel(alterMs: Long): String {
    val r = app.tryfolio.engine.AnzeigeZustand.relativeToMean(alterMs)
    return when (r.alter) {
        app.tryfolio.engine.AnzeigeZustand.Alter.GERADE -> T.t("rel.gerade")
        app.tryfolio.engine.AnzeigeZustand.Alter.MINUTEN -> T.t("rel.min", r.einheit.toString())
        app.tryfolio.engine.AnzeigeZustand.Alter.STUNDEN -> T.t("rel.std", r.einheit.toString())
        app.tryfolio.engine.AnzeigeZustand.Alter.GESTERN -> T.t("rel.gestern")
        app.tryfolio.engine.AnzeigeZustand.Alter.TAGE -> T.t("rel.tage", r.einheit.toString())
    }
}

@Composable
private fun successRateColor(p: Double): Color? = if (p > 0.0) LocalSignal.current.up else if (p < 0.0) LocalSignal.current.down else null

// Opening gap, 7 and 30 days after the reaction, plus revenue versus the year-earlier quarter
@Composable
internal fun PriceAfterEarningsRows(f: KursNachZahlen.Folge?, umsatzVorjahr: Double?, secHinweis: String? = null) {
    val info = T.t("kz.info")
    f?.luecke?.let { ExplainableValue(T.t("kz.luecke"), Fmt.signedPct(it, 1), successRateColor(it), info) }
    f?.tag7?.let { ExplainableValue(T.t("kz.tag7"), Fmt.signedPct(it, 1), successRateColor(it), info) }
    f?.tag30?.let { ExplainableValue(T.t("kz.tag30"), Fmt.signedPct(it, 1), successRateColor(it), info) }
    umsatzVorjahr?.let { KeyValueRow(T.t("kz.umsatz"), Fmt.signedPct(it, 1), valueColor = successRateColor(it)) }
    if (umsatzVorjahr == null && secHinweis != null) SecNoticeRow(secHinweis)
}

// Mean price target of the firms today and 3, 6 and 12 months ago
@Composable
internal fun TargetHistoryRows(staende: List<KurszielVerlauf.Stand>, preis: (Double) -> String) {
    if (staende.size < 2) return
    val info = T.t("ziel.info")
    staende.forEach { s ->
        Column(Modifier.fillMaxWidth()) {
            KeyValueRow(
                if (s.monateZurueck == 0) T.t("ziel.heute") else T.t("ziel.vor", s.monateZurueck.toString()),
                preis(s.mittel), hint = T.t("ziel.haeuser", s.anzahl.toString()),
            )
        }
    }
    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

// Three cases and maximum price below the reverse DCF
@Composable
internal fun ScenarioRows(e: Szenario.Ergebnis, rendite: Double, hoechstPreis: String?) {
    Text(
        T.t("sz.titel"), style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
    )
    val info = T.t("sz.info", Fmt.num(e.spanne, 1))
    listOf("sz.bear" to e.bear, "sz.base" to e.base, "sz.bull" to e.bull).forEach { (k, f) ->
        ExplainableValue(T.t(k, Fmt.pct(f.wachstum, 1)), T.t("sz.wert", Fmt.signedPct(f.rendite, 1)), successRateColor(f.rendite), info)
    }
    if (hoechstPreis != null) ExplainableValue(T.t("sz.hoechst", Fmt.pct(rendite, 1)), hoechstPreis, null, info)
    // Legal notice only where the version carries it (otherwise the key is missing)
    T.t("sz.recht").takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    }
}

// Trend regime in one row at the top of the indicator sheet
@Composable
internal fun TrendRegimeRow(r: Trendregime.Regime) {
    val farbe = when (Trendregime.directionOf(r)) { 1 -> LocalSignal.current.up; -1 -> LocalSignal.current.down; else -> null }
    ExplainableValue(T.t("tr.titel"), T.t("tr." + r.name), farbe, T.t("tr.info"))
}

// Filter bar of the IPOs: deal size and type as pills
@Composable
internal fun IpoFilterBar(
    groesse: ListenAuswahl.Groesse, typ: ListenAuswahl.Typ, onGroesse: (ListenAuswahl.Groesse) -> Unit, onTyp: (ListenAuswahl.Typ) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ListenAuswahl.Groesse.entries.forEach { g ->
            Chip(T.t(when (g) { ListenAuswahl.Groesse.ALLE -> "ipo.alle"; ListenAuswahl.Groesse.AB_100 -> "ipo.g100"; ListenAuswahl.Groesse.AB_500 -> "ipo.g500"; ListenAuswahl.Groesse.AB_1000 -> "ipo.g1000" }), groesse == g) { onGroesse(g) }
        }
        ListenAuswahl.Typ.entries.filter { it != ListenAuswahl.Typ.ALLE }.forEach { t ->
            Chip(T.t(if (t == ListenAuswahl.Typ.OHNE_SPAC) "ipo.ohneSpac" else "ipo.nurSpac"), typ == t) { onTyp(if (typ == t) ListenAuswahl.Typ.ALLE else t) }
        }
    }
}
