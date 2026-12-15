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
import app.tryfolio.finderEinzel
import app.tryfolio.i18n.FinderScoreTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.delay
import kotlin.math.abs

// Die weiteren Scores einer Aktie als Textstuecke fuer eine Zeile: Altman mit Zone, Beneish, Levermann, Abstand zum Fairwert der
// Bewertungsmodelle. mitPiotroski: auch der F-Score (in der Trefferzeile steht er schon in der Bilanzzeile).
// mitWaage: auch die Stufe der Waage (nur mit geladenem Profil); in der Trefferzeile steht sie schon in der Kennzeile.
internal fun finderScoreWerte(d: Aktienfinder.Daten, mitPiotroski: Boolean, mitWaage: Boolean = false): List<String> {
    val sc = d.scores
    return listOfNotNull(
        d.fScore?.takeIf { mitPiotroski && it in 0.0..9.0 }?.let { FinderScoreTexte.t("wert.PIOTROSKI", Fmt.num(it, 0)) },
        sc.altmanZ?.takeIf { it.isFinite() && d.zone != null }?.let { FinderScoreTexte.t("wert.ALTMAN", Fmt.num(it, 1), S.qsZone(d.zone!!.name)) },
        sc.beneish?.takeIf { it.isFinite() && FinderScores.warnbar(d) }?.let { FinderScoreTexte.t("wert.BENEISH", Fmt.num(it, 2)) },
        sc.bewertung?.levermann?.let { FinderScoreTexte.t("wert.LEVERMANN", punkteText(it)) },
        // [0.90] Montier C nur als Warnung (ab Schwelle), Altman EM ausserhalb der USA neben Z''
        sc.cScore?.takeIf { it.auffaellig && FinderScores.warnbar(d) }?.let { FinderScoreTexte.t("wert.C_SCORE", it.punkte.toString(), it.geprueft.toString()) },
        sc.altmanEm?.let { FinderScoreTexte.t("wert.ALTMAN_EM", Fmt.num(it.z, 1), S.qsZone(it.zone.name)) },
        sc.bewertung?.marge?.takeIf { it.isFinite() }?.let { m ->
            FinderScoreTexte.t(if (m >= 0) "wert.MODELLE.unter" else "wert.MODELLE.ueber", Fmt.pct(abs(m), 0)) +
                (if (sc.bewertung?.vereinfacht == true) " " + FinderScoreTexte.t("wert.MODELLE.vereinfacht") else "")
        },
        if (mitWaage) finderWaageText(d) else null,
    )
}

// Stufe der Waage aus den Finder-Daten, mit denselben Stufentexten wie die Wertpapierseite; null ohne Profil.
internal fun finderWaageText(d: Aktienfinder.Daten): String? =
    BullBear.ausFinderDaten(d, System.currentTimeMillis())?.let { FinderScoreTexte.t("wert.WAAGE", S.bbStufe(it.stufe.ordinal)) }

// Text der Sortierung nach einem Score fuer die Zusatzzeile einer Trefferzeile.
internal fun finderScoreSortText(d: Aktienfinder.Daten, art: FinderScores.Art): String? {
    if (FinderScores.sortWert(d, art) == null) return null
    if (art == FinderScores.Art.WAAGE) return finderWaageText(d)
    // [0.90] Die neuen Scores nennen ihren Wert selbst (nicht ueber den Anfang des Texts)
    val sc = d.scores
    when (art) {
        FinderScores.Art.C_SCORE -> return sc.cScore?.let { FinderScoreTexte.t("wert.C_SCORE", it.punkte.toString(), it.geprueft.toString()) }
        FinderScores.Art.G_SCORE -> return sc.gScore?.let { FinderScoreTexte.t("wert.G_SCORE", it.punkte.toString(), it.geprueft.toString()) }
        FinderScores.Art.QMJ -> return sc.qmj?.let { FinderScoreTexte.t("wert.QMJ", Fmt.num(it, 0)) }
        FinderScores.Art.GROSS_PROFIT -> return d.werte[app.tryfolio.engine.FinderVorlagen.Feld.GP_BILANZ]?.let { FinderScoreTexte.t("wert.GROSS_PROFIT", Fmt.pct(it, 0)) }
        else -> {}
    }
    return finderScoreWerte(d, true).firstOrNull { w ->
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

// Dezentes Warnzeichen unter dem Namen: Zeichen der App und die Namen der warnenden Scores. Antippen klappt die Erklaerung auf.
@Composable
internal fun FinderWarnZeile(e: Aktienfinder.Ergebnis) {
    if (e.warnungen.isEmpty()) return
    var auf by remember(e.symbol) { mutableStateOf(false) }
    val warn = LocalSignal.current.warn
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = 48.dp).clickable { auf = !auf },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AmpelPunkt(AmpelZeichen.ACHTUNG, warn, Modifier.padding(end = 8.dp))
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

// Suche nach einer einzelnen Aktie: Name, Kuerzel oder ISIN (dieselbe Erkennung und Suche wie die Suche der App), auch ausserhalb des
// gewaehlten Markts. Zeigt Punktzahl, Warnzeichen und Einzelscores, gemessen an der Liste des Markts (bezug).
@Composable
internal fun FinderEinzelSuche(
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
        val e = Wertsuche.auswerten(q)
        val lokal = Symbols.search(q).filter { it.type == AssetType.STOCK }.map { it.symbol to it.name }.take(6)
        treffer = lokal
        val netz = e.art == Wertsuche.Art.ISIN || e.art == Wertsuche.Art.WKN || (e.art == Wertsuche.Art.TEXT && q.length >= 2)
        if (netz) {
            delay(400)
            val land = state.settingsFlow.value.land
            val hits = ohneAbbruch {
                when (e.art) {
                    Wertsuche.Art.ISIN -> state.market.kennungSuche(e.kennung, false, land)
                    Wertsuche.Art.WKN -> state.market.kennungSuche(e.kennung, true, land)
                    else -> state.market.search(Wertsuche.netzBegriff(q))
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
        einzel = ohneAbbruch { state.finderEinzel(stock) }.getOrNull()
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
            if (i > 0) Trennlinie(Modifier.padding(horizontal = 20.dp))
            Column(Modifier.fillMaxWidth().clickable { gewaehlt = s to n }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                NamenText(n, style = MaterialTheme.typography.bodyMedium)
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
    val e = remember(daten, d, gewichte) { d?.let { FinderScores.einzeln(daten, it, gewichte) } }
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
                PunktZeile(listOfNotNull(S.afEinordnung(e.einordnung.name), d.branche.takeIf { it.isNotBlank() }?.let { S.industryName(it) }), color = grau)
            }
        }
        Spacer(Modifier.size(8.dp))
        val werte = finderScoreWerte(d, true, mitWaage = true)
        if (werte.isNotEmpty()) PunktZeile(werte, color = grau)
        if (e.warnungen.isEmpty()) Text(FinderScoreTexte.t("such.keineWarnung"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 4.dp))
        else FinderWarnZeile(e)
        Text(FinderScoreTexte.t("such.bezug", bezug), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        Text(
            S.afZurAktie, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
            modifier = Modifier.clickable { onOpen(d.symbol) }.heightIn(min = 48.dp).padding(vertical = 12.dp),
        )
    }
    // Faktornoten und Dividendennoten der gesuchten Aktie im Blatt
    FaktornotenZeile(state, d.symbol, d.name.ifBlank { g.second })
}
