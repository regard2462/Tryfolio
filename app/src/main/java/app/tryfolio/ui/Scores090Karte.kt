package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Scores090
import app.tryfolio.i18n.Scores090Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.umbruch.Text

// [0.90] Further rows of balance sheet quality: gross profitability, Altman EM (only outside the USA, next to Z'') and Montier C-score.
// Mohanram G exists only in the stock finder, because it needs the sector medians of a whole market. Calculation in engine/Scores090.kt.
private val US_NAMEN = setOf("united states", "usa", "us", "united states of america")

@Composable
internal fun Scores090Rows(symbol: String, jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile) {
    val letztes = jahre.lastOrNull() ?: return
    val jahr = letztes.ende.take(4)
    val gp = remember(jahre) { Scores090.grossProfitability(letztes) }
    val ausserUs = p.country.isNotBlank() && p.country.trim().lowercase() !in US_NAMEN
    val em = remember(jahre, ausserUs) { if (ausserUs && Qualitaet.modelVariant(p.sector, p.industry) != null) Scores090.altmanEm(letztes) else null }
    val c = remember(jahre) { Scores090.MontierC.computeFrom(jahre) }
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    gp?.let { KeyValueRow(Scores090Texte.t("k.gp.titel"), Fmt.pct(it * 100.0, 0), hint = Scores090Texte.t("k.gp.hint", jahr), titel = true) }
    em?.let {
        KeyValueRow(
            Scores090Texte.t("k.em.titel"), Fmt.num(it.z, 2) + "  " + S.qsZone(it.zone.name),
            valueColor = when (it.zone) { Qualitaet.Zone.SICHER -> signal.up; Qualitaet.Zone.GEFAEHRDET -> signal.down; else -> null },
            hint = Scores090Texte.t("k.em.hint", jahr), titel = true,
        )
    }
    // [0.90] If a score is missing, the row says why (no silent disappearance): Montier C with fewer than five checkable signals, Beneish without depreciation
    if (c == null) KeyValueRow(Scores090Texte.t("k.c.titel"), "–", hint = Scores090Texte.t("k.c.fehlt"), titel = true)
    if (remember(jahre) { app.tryfolio.engine.Beneish.computeFrom(jahre) } == null) KeyValueRow(Scores090Texte.t("k.m.titel"), "–", hint = Scores090Texte.t("k.m.fehlt"), titel = true)
    c?.let { r ->
        var offen by rememberSaveable(symbol, "c090") { mutableStateOf(false) }
        KeyValueRow(
            Scores090Texte.t("k.c.titel"), Scores090Texte.t("k.c.wert", r.punkte.toString(), r.geprueft.toString()),
            valueColor = if (r.auffaellig) signal.down else null, onClick = { offen = !offen },
            hint = Scores090Texte.t("k.c.hint", Scores090.MontierC.AUFFAELLIG_AB.toString(), Scores090Texte.t(if (r.auffaellig) "q.c.auffaellig" else "q.c.unauffaellig")),
            titel = true,
        )
        if (offen) Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            r.signale.forEach { (s, v) ->
                Text(
                    Scores090Texte.t("k.c.s." + s.name) + ": " + Scores090Texte.t(when (v) { true -> "k.c.JA"; false -> "k.c.NEIN"; null -> "k.c.NULL" }),
                    style = MaterialTheme.typography.bodySmall, color = if (v == true) signal.down else grau, modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            Text(Scores090Texte.t("k.c.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
