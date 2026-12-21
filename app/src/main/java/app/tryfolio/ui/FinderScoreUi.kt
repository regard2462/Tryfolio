package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Beneish
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.FinderScores
import app.tryfolio.engine.Wertsuche
import app.tryfolio.finderSingleStock
import app.tryfolio.i18n.FinderScoreTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.delay
import kotlin.math.abs

// The further scores of a stock as text pieces for one line: Altman with zone, Beneish, Levermann, distance to the fair value of the
// valuation models. mitPiotroski: also the F-score (in the result row it is already in the balance sheet line).
// mitWaage: also the level of the balance (only with loaded profile); in the result row it is already in the metric line.
internal fun finderScoreValues(d: Aktienfinder.Daten, mitPiotroski: Boolean, mitWaage: Boolean = false): List<String> {
    val sc = d.scores
    return listOfNotNull(
        d.fScore?.takeIf { mitPiotroski && it in 0.0..9.0 }?.let { FinderScoreTexte.t("wert.PIOTROSKI", Fmt.num(it, 0)) },
        sc.altmanZ?.takeIf { it.isFinite() && d.zone != null }?.let { FinderScoreTexte.t("wert.ALTMAN", Fmt.num(it, 1), S.qsZone(d.zone!!.name)) },
        sc.beneish?.takeIf { it.isFinite() && FinderScores.canWarn(d) }?.let { FinderScoreTexte.t("wert.BENEISH", Fmt.num(it, 2)) },
        sc.bewertung?.levermann?.let { FinderScoreTexte.t("wert.LEVERMANN", scorePointsText(it)) },
        // [0.90] Montier C only as a warning (from threshold), Altman EM outside the USA next to Z''
        sc.cScore?.takeIf { it.auffaellig && FinderScores.canWarn(d) }?.let { FinderScoreTexte.t("wert.C_SCORE", it.punkte.toString(), it.geprueft.toString()) },
        sc.altmanEm?.let { FinderScoreTexte.t("wert.ALTMAN_EM", Fmt.num(it.z, 1), S.qsZone(it.zone.name)) },
        sc.bewertung?.marge?.takeIf { it.isFinite() }?.let { m ->
            FinderScoreTexte.t(if (m >= 0) "wert.MODELLE.unter" else "wert.MODELLE.ueber", Fmt.pct(abs(m), 0)) +
                (if (sc.bewertung?.vereinfacht == true) " " + FinderScoreTexte.t("wert.MODELLE.vereinfacht") else "")
        },
        if (mitWaage) finderBalanceText(d) else null,
    )
}

// Level of the balance from the finder data, with the same level texts as the security page; null without profile.
internal fun finderBalanceText(d: Aktienfinder.Daten): String? =
    BullBear.scaleFromFinderData(d, System.currentTimeMillis())?.let { FinderScoreTexte.t("wert.WAAGE", S.bbLevel(it.stufe.ordinal)) }

// Text of the sort order by a score for the extra line of a result row.
internal fun finderScoreSortText(d: Aktienfinder.Daten, art: FinderScores.Art): String? {
    if (FinderScores.sortValue(d, art) == null) return null
    if (art == FinderScores.Art.WAAGE) return finderBalanceText(d)
    // [0.90] The new scores name their value themselves (not via the start of the text)
    val sc = d.scores
    when (art) {
        FinderScores.Art.C_SCORE -> return sc.cScore?.let { FinderScoreTexte.t("wert.C_SCORE", it.punkte.toString(), it.geprueft.toString()) }
        FinderScores.Art.G_SCORE -> return sc.gScore?.let { FinderScoreTexte.t("wert.G_SCORE", it.punkte.toString(), it.geprueft.toString()) }
        FinderScores.Art.QMJ -> return sc.qmj?.let { FinderScoreTexte.t("wert.QMJ", Fmt.num(it, 0)) }
        FinderScores.Art.GROSS_PROFIT -> return d.werte[app.tryfolio.engine.FinderVorlagen.Feld.GP_BILANZ]?.let { FinderScoreTexte.t("wert.GROSS_PROFIT", Fmt.pct(it, 0)) }
        else -> {}
    }
    return finderScoreValues(d, true).firstOrNull { w ->
        when (art) {
            FinderScores.Art.PIOTROSKI -> w.startsWith("Piotroski")
            FinderScores.Art.ALTMAN -> w.startsWith("Altman")
            FinderScores.Art.BENEISH -> w.startsWith("Beneish")
            FinderScores.Art.LEVERMANN -> w.startsWith("Levermann")
            FinderScores.Art.MODELLE -> w.startsWith("Kurs") || w.startsWith("Price")
            else -> false
        }
    }
}

// Subtle warning sign below the name: the app's symbol and the names of the warning scores. Tapping expands the explanation.
@Composable
internal fun FinderWarningRow(e: Aktienfinder.Ergebnis) {
    if (e.warnungen.isEmpty()) return
    var auf by remember(e.symbol) { mutableStateOf(false) }
    val warn = LocalSignal.current.warn
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = 48.dp).clickable { auf = !auf },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrafficLightDot(AmpelZeichen.ACHTUNG, warn, Modifier.padding(end = 8.dp))
            Text(
                FinderScoreTexte.t("warn.zeile", e.warnungen.joinToString(", ") { FinderScoreTexte.t("warn." + it.name) }),
                style = MaterialTheme.typography.labelMedium, color = warn,
            )
        }
        if (auf) e.warnungen.forEach { w ->
            val d = e.daten
            val text = when (w) {
                FinderScores.Warnung.ALTMAN -> FinderScoreTexte.t("warn.ALTMAN.text")
                FinderScores.Warnung.BENEISH -> FinderScoreTexte.t("warn.BENEISH.text", Fmt.num(d.scores.beneish ?: 0.0, 2), Fmt.num(Beneish.SCHWELLE, 2))
                FinderScores.Warnung.PIOTROSKI -> FinderScoreTexte.t("warn.PIOTROSKI.text", Fmt.num(d.fScore ?: 0.0, 0))
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (auf && e.abzug > 0) Text(
            FinderScoreTexte.t("abzug.zeile", Fmt.num(e.gesamt, 0), Fmt.num(e.roh, 0), Fmt.num(e.abzug, 0)),
            style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

// Search for a single stock: name, ticker or ISIN (same recognition and search as the app's search), also outside the
// chosen market. Shows score, warning signs and individual scores, measured against the market's list (bezug).
@Composable
internal fun FinderSingleSearch(
    state: AppState, daten: List<Aktienfinder.Daten>, gewichte: Map<Aktienfinder.Bereich, Double>, bezug: String, onOpen: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var gewaehlt by remember { mutableStateOf<Pair<String, String>?>(null) }
    var einzel by remember { mutableStateOf<Aktienfinder.Daten?>(null) }
    var laedt by remember { mutableStateOf(false) }
    var gesucht by remember { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(text) {
        val q = text.trim()
        gesucht = false
        if (q.length < 2) { treffer = emptyList(); return@LaunchedEffect }
        val e = Wertsuche.evaluate(q)
        val lokal = Symbols.search(q).filter { it.type == AssetType.STOCK }.map { it.symbol to it.name }.take(6)
        treffer = lokal
        val netz = e.art == Wertsuche.Art.ISIN || e.art == Wertsuche.Art.WKN || (e.art == Wertsuche.Art.TEXT && q.length >= 2)
        if (netz) {
            delay(400)
            val land = state.settingsFlow.value.land
            val hits = rethrowCancellation {
                when (e.art) {
                    Wertsuche.Art.ISIN -> state.market.identifierSearch(e.kennung, false, land)
                    Wertsuche.Art.WKN -> state.market.identifierSearch(e.kennung, true, land)
                    else -> state.market.search(Wertsuche.networkTerm(q))
                }
            }.getOrNull().orEmpty().filter { it.type.equals("EQUITY", ignoreCase = true) }.map { it.symbol to it.name }
            treffer = (lokal + hits).distinctBy { it.first }.take(8)
        }
        gesucht = true
    }
    LaunchedEffect(gewaehlt) {
        val g = gewaehlt ?: return@LaunchedEffect
        einzel = null
        laedt = true
        val stock = Catalog.loaded()?.aktien?.firstOrNull { it.s == g.first } ?: Catalog.Stock(g.first, g.second)
        einzel = rethrowCancellation { state.finderSingleStock(stock) }.getOrNull()
        laedt = false
    }

    OutlinedTextField(
        value = text, onValueChange = { text = it; gewaehlt = null }, singleLine = true,
        label = { Text(FinderScoreTexte.t("such.titel"), style = MaterialTheme.typography.bodyMedium) },
        placeholder = { Text(FinderScoreTexte.t("such.platzhalter"), style = MaterialTheme.typography.bodyMedium) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp),
    )
    val g = gewaehlt
    if (g == null) {
        treffer.forEachIndexed { i, (s, n) ->
            if (i > 0) SeparatorLine(Modifier.padding(horizontal = 20.dp))
            Column(Modifier.fillMaxWidth().clickable { gewaehlt = s to n }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                NameText(n, style = MaterialTheme.typography.bodyMedium)
                Text(s, style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }
        if (gesucht && treffer.isEmpty() && text.trim().length >= 2) Text(
            FinderScoreTexte.t("such.keine"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )
        return
    }
    if (laedt) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp))
        Text(FinderScoreTexte.t("such.laedt"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        return
    }
    val d = einzel
    val e = remember(daten, d, gewichte) { d?.let { FinderScores.singleOf(daten, it, gewichte) } }
    if (d == null || e == null) {
        Text(FinderScoreTexte.t("such.keineDaten"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                Text(Fmt.num(e.gesamt, 0), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(d.name.ifBlank { g.second }, style = MaterialTheme.typography.titleSmall)
                DotSeparatedRow(listOfNotNull(S.afClassification(e.einordnung.name), d.branche.takeIf { it.isNotBlank() }?.let { S.industryName(it) }), color = grau)
            }
        }
        Spacer(Modifier.size(8.dp))
        val werte = finderScoreValues(d, true, mitWaage = true)
        if (werte.isNotEmpty()) DotSeparatedRow(werte, color = grau)
        if (e.warnungen.isEmpty()) Text(FinderScoreTexte.t("such.keineWarnung"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 4.dp))
        else FinderWarningRow(e)
        Text(FinderScoreTexte.t("such.bezug", bezug), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        Text(
            S.afZurAktie, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
            modifier = Modifier.clickable { onOpen(d.symbol) }.heightIn(min = 48.dp).padding(vertical = 12.dp),
        )
    }
    // Factor grades and dividend grades of the searched stock in the sheet
    FactorGradesRow(state, d.symbol, d.name.ifBlank { g.second })
}
