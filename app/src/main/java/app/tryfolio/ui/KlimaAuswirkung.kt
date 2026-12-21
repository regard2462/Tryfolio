package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Enso
import app.tryfolio.engine.Klima084
import app.tryfolio.engine.Lagebild
import app.tryfolio.i18n.Klima084Texte
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

// [0.84] Climate in the situation: indicators with value, scale or history (ClimateNewContent) and for each active signal the effect on
// markets and countries (ClimateEffects). Figures from the fetches, impact paths from studies and authorities with strength of
// the evidence, lag and source, where a reaction can be measured the measurement from the price series.

private fun kz(a: Lagebild.Aussage, s: String) = a.kennzahlen.firstOrNull { it.schluessel == s }

private fun situationValueText(k: Lagebild.Kennzahl, v: Double) = lbValueText(Lagebild.Kennzahl(k.schluessel, k.einheit, v))

private fun shortDayLabel(iso: String): String = runCatching { Fmt.date(LocalDate.parse(iso).toEpochDay() * 86_400_000L + 43_200_000L) }.getOrDefault(iso)

// Indicators under ENSO and disasters: per indicator a row with value, below it scale, bar or history. A tap opens the table.
@Composable
internal fun ClimateNewContent(a: Lagebild.Aussage, z: LageZiele) {
    val signal = LocalSignal.current
    val primary = MaterialTheme.colorScheme.primary
    val tabelle = z.sectionOf(Lagebild.Thema.KLIMA, "KLIMA_WERTE")
    for (art in Klima084.ARTEN) {
        val k = kz(a, art.kennzahl) ?: continue
        val stufe = Lagebild.levelOf(k)
        val farbe = if (stufe == 0) MaterialTheme.colorScheme.onSurface else marketPowerColor(stufe)
        Spacer(Modifier.height(8.dp))
        SituationValue(S.lbName(k.schluessel, "").trim(), lbValueText(k), farbe, onClick = tabelle)
        val skalenFarbe = if (stufe == 0) primary else farbe
        when (art.schluessel) {
            "NAO", "AO", "PDO", "NINO12", "NATL" -> {
                SituationScale(k.wert, k.vorher, -art.skala, art.skala, 0.0, null, skalenFarbe, onClick = tabelle)
                SituationRingText(k.vorher?.let { S.lbPrevious(situationValueText(k, it)) })
            }
            "DUERRE" -> {
                SituationBar(k.wert / 100.0, skalenFarbe, marke = Klima084.SCHWELLE_DUERRE / 100.0)
                SituationRingText(null, S.lbElevatedFrom(Fmt.pct(Klima084.SCHWELLE_DUERRE, 0)), signal.warn)
                k.vorher?.let { SituationRingText(S.lbPriorYear(Fmt.pct(it, 1))) }
            }
            "KAUB" -> {
                val p = k.posten
                if (p.size >= 2) {
                    val x = p.indices.map { it.toDouble() }
                    SituationHistory(
                        x, p.map { it.wert }, p.indices.map { i -> if (i == p.lastIndex) lbValueText(k) else "" },
                        p.indices.map { i -> if (i == 0 || i == p.lastIndex) shortDayLabel(p[i].name) else "" }, skalenFarbe,
                        hilfslinien = listOf(
                            LageHilfslinie(Klima084.KAUB_HALB, signal.warn, Fmt.num(Klima084.KAUB_HALB, 0)),
                            LageHilfslinie(Klima084.KAUB_VIERTEL, signal.down, Fmt.num(Klima084.KAUB_VIERTEL, 0)),
                        ),
                        onClick = tabelle,
                    )
                }
            }
        }
    }
    ClimateEffects(a, z)
}

// "Was das fuer Maerkte heisst" (what this means for markets): per active signal a group with markets (rises, falls, mixed) and the countries
@Composable
internal fun ClimateEffects(a: Lagebild.Aussage, z: LageZiele) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val phase = Enso.phase(kz(a, "ENSO_ZUSTAND")?.zusatz)
    val monat = remember { LocalDate.now().monthValue }
    val aktiv = remember(a, phase, monat) { Klima084.activeChains(a.kennzahlen, phase, monat) }
    Spacer(Modifier.height(14.dp))
    Text(Klima084Texte.t("h.auswirkung"), style = MaterialTheme.typography.titleSmall)
    if (aktiv.isEmpty()) Text(Klima084Texte.t("h.keins"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
    for (s in aktiv) SignalBlock(s, phase, z)
    Text(Klima084Texte.t("h.hinweis"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

private fun signalThresholdText(signal: String): String = when (signal) {
    "DUERRE_US" -> Fmt.pct(Klima084.SCHWELLE_DUERRE, 0)
    "KAUB_NIEDRIG" -> Fmt.num(Klima084.KAUB_HALB, 0)
    else -> ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalBlock(signal: String, phase: Int, z: LageZiele) {
    val farben = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(Klima084Texte.t("s.$signal"), style = MaterialTheme.typography.titleSmall, color = farben.warn)
        Text(Klima084Texte.t("g.$signal", signalThresholdText(signal)), style = MaterialTheme.typography.bodySmall, color = grau)
        val ketten = Klima084.causalChains(signal)
        for ((r, titel) in listOf(1 to "h.steigt", -1 to "h.faellt", 0 to "h.gemischt")) {
            val teil = ketten.filter { it.richtung == r }
            if (teil.isEmpty()) continue
            Text(
                Klima084Texte.t(titel), style = MaterialTheme.typography.labelMedium,
                color = when (r) { 1 -> farben.up; -1 -> farben.down; else -> grau }, modifier = Modifier.padding(top = 8.dp),
            )
            for (k in teil) ChainRow(k, phase, z)
        }
        Klima084.LAENDER.firstOrNull { it.signal == signal }?.let { l ->
            for ((liste, titel, farbe) in listOf(Triple(l.gewinner, "h.gewinner", farben.up), Triple(l.verlierer, "h.verlierer", farben.down))) {
                if (liste.isEmpty()) continue
                Text(Klima084Texte.t(titel), style = MaterialTheme.typography.labelMedium, color = farbe, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (c in liste) Text(
                        z.countryNameOf(c), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.rowClick(onClick = z.countryOf(c)).padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

private fun evidenceText(e: Klima084.Evidenz) = Klima084Texte.t("ev." + e.name)

// Path of the chain: the texts of the Enso list stay where they already are (S.ensoEffectReason), new paths are in Klima084Texte
private fun chainPathText(k: Klima084.Kette, phase: Int): String {
    val eigen = Klima084Texte.t("w.${k.signal}.${k.markt}")
    if (eigen.isNotEmpty()) return eigen
    return if (k.signal.startsWith("ENSO")) S.ensoEffectReason(if (k.signal == "ENSO_NINO") 1 else -1, k.markt) else ""
}

@Composable
private fun ChainRow(k: Klima084.Kette, phase: Int, z: LageZiele) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var auf by rememberSaveable(k.signal, k.markt) { mutableStateOf(false) }
    val beleg = Klima084.BELEGE[k.quelle]?.first.orEmpty()
    Column(Modifier.fillMaxWidth().rowClick(onClick = { auf = !auf }).padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Klima084Texte.t("m." + k.markt), style = MaterialTheme.typography.bodyMedium)
                Text(Klima084Texte.t("ev.titel") + " " + evidenceText(k.evidenz), style = MaterialTheme.typography.labelSmall, color = grau)
            }
            ChangeValue(
                k.richtung.toDouble(), Klima084Texte.t(if (k.richtung > 0) "h.steigt" else if (k.richtung < 0) "h.faellt" else "h.gemischt"),
                style = MaterialTheme.typography.labelLarge, nullAusText = false,
            )
        }
        if (auf) {
            chainPathText(k, phase).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
            Text(Klima084Texte.t("h.verzug") + ": " + Klima084Texte.t("v." + k.verzug), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
            if (beleg.isNotEmpty()) Text(Klima084Texte.t("h.beleg") + ": " + beleg, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
            if (k.symbol != null && k.signal.startsWith("ENSO")) MeasurementRows(k, z)
        }
    }
}

// Result of the measurement for a chain (null: still being computed or no data)
private class MessErgebnis(val messung: Klima084.Messung?, val urteil: Klima084.Urteil)

@Composable
private fun MeasurementRows(k: Klima084.Kette, z: LageZiele) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farben = LocalSignal.current
    val state = z.state
    val e by produceState<MessErgebnis?>(null, k.signal, k.symbol) {
        value = if (state == null) null else withContext(Dispatchers.Default) { measureUp(state, k) }
    }
    val r = e
    Text(Klima084Texte.t("h.messung"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
    if (r == null) { Text(Klima084Texte.t("ms.laedt"), style = MaterialTheme.typography.bodySmall, color = grau); return }
    val m = r.messung
    if (m != null && m.n >= 1) {
        Text(
            Klima084Texte.t("ms.kopf", m.vonJahr.toString(), m.n.toString(), m.horizont.toString(), Fmt.signedPct(m.mittel, 1)),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            Klima084Texte.t("ms.zeile", m.positiv.toString(), m.n.toString(), Fmt.signedPct(m.min, 0), Fmt.signedPct(m.max, 0), Fmt.signedPct(m.basis, 1)),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
    }
    val f: Color = when (r.urteil) {
        Klima084.Urteil.BESTAETIGT -> MaterialTheme.colorScheme.primary
        Klima084.Urteil.WIDERSPRICHT -> farben.warn
        else -> grau
    }
    Text(Klima084Texte.t("ms." + r.urteil.name), style = MaterialTheme.typography.labelMedium, color = f, modifier = Modifier.padding(top = 2.dp))
    Text(Klima084Texte.t("ms.erk", HORIZONT.toString(), Klima084.RONI_MIND.toString()), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 2.dp))
}

private const val HORIZONT = 12

// Events from the RONI index (start of an El Nino or La Nina), return of the price series afterwards
private suspend fun measureUp(state: AppState, k: Klima084.Kette): MessErgebnis {
    val richtung = if (k.signal == "ENSO_NINO") 1 else -1
    val index = runCatching { state.ensoIndex() }.getOrNull()?.lang.orEmpty()
    val kerzen = runCatching { state.totalReturnHistory(k.symbol.orEmpty()) }.getOrDefault(emptyList()).filter { it.close.isFinite() && it.close > 0 }
    if (index.isEmpty() || kerzen.size < 100) return MessErgebnis(null, Klima084.Urteil.ZU_WENIG)
    val enden = Klima084.monthEndValues(LongArray(kerzen.size) { Math.floorDiv(kerzen[it].t, 86_400_000L) }, DoubleArray(kerzen.size) { kerzen[it].close })
    val starts = Klima084.eventList(Klima084.ensoMonths(index), richtung, Enso.SCHWELLE, Klima084.RONI_MIND)
    val m = Klima084.measureUp(starts, enden, HORIZONT)
    return MessErgebnis(m, Klima084.verdictOf(m, k.richtung))
}
