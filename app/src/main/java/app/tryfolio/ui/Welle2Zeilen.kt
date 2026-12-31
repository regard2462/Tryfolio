package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Ansteckung
import app.tryfolio.engine.SignalHaeufung
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Welle2Texte
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.Bafin
import app.tryfolio.market.EuInsider
import app.tryfolio.market.SecFormen
import app.tryfolio.market.SecInsider
import app.tryfolio.ui.umbruch.Text
import java.time.LocalDate

// [0.88 wave 2] Rows of the signal accumulation (pros and cons) and of the warning signs at partners (interconnections). The calculation is in
// engine/SignalHaeufung.kt and engine/Ansteckung.kt; here are the collecting of the signals from the states of the page and the rows.

private fun dayOf(s: String?): Long? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)).toEpochDay() }.getOrNull() }

// Insider transactions within the window: one entry per person, day and direction (like the markers in the chart), day of the filing. Source order as for the
// markers: SEC, then BaFin, then the registers of further countries.
internal fun clusterInsiders(
    symbol: String, isin: String, sec: SecInsider.Datei?, bafin: Bafin.Datei?, eu: Map<String, EuInsider.Datei>,
    welt: Map<String, Pair<String, List<EuInsider.Geschaeft>>>,
): List<SignalHaeufung.Signal> {
    val s = sec?.geschaefte?.filter { it.k.equals(symbol, true) }.orEmpty()
    val b = bafin?.eigengeschaefte?.filter { (isin.isNotBlank() && it.isin == isin) || it.k == symbol }.orEmpty()
    val w = welt[symbol]?.second ?: eu.values.map { d -> d.geschaefte.filter { isin.isNotBlank() && it.isin == isin } }.maxByOrNull { it.size }.orEmpty()
    fun signalsOf(l: List<Triple<Long?, Boolean, String>>) = l.filter { it.first != null }.distinct()
        .map { SignalHaeufung.Signal(SignalHaeufung.Gruppe.INSIDER, if (it.second) 1 else -1, it.first!!) }
    return when {
        s.isNotEmpty() -> signalsOf(s.filter { it.wert >= ChartEreignisseQuellen.MIN_WERT_SEC }.map { Triple(dayOf(it.f) ?: dayOf(it.d), it.kauf, it.p + it.d) })
        b.isNotEmpty() -> signalsOf(b.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }.map { Triple(dayOf(it.v) ?: dayOf(it.d), it.kauf, it.p + it.d) })
        w.isNotEmpty() -> signalsOf(w.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && it.wert > 0 && it.n >= 10 }.map { Triple(dayOf(it.v) ?: dayOf(it.d), it.kauf, it.p + it.d) })
        else -> emptyList()
    }
}

// All signals of the sources that the page already has (no fetch of its own)
internal fun clusterSignals(
    symbol: String, isin: String, sec: SecInsider.Datei?, bafin: Bafin.Datei?, eu: Map<String, EuInsider.Datei>,
    welt: Map<String, Pair<String, List<EuInsider.Geschaeft>>>, achtk: AchtKAbruf.Ergebnis?, stufen: app.tryfolio.engine.Signale.Stufen?,
    formen: SecFormen.Stand?, gegenlauf: List<app.tryfolio.engine.HausGegenlauf.Fall>, leerStufe: Int?, leerFallend: Boolean, heute: Long,
    rueckkaufRendite: Double = 0.0,
): List<SignalHaeufung.Signal> {
    val aus = ArrayList<SignalHaeufung.Signal>()
    aus += clusterInsiders(symbol, isin, sec, bafin, eu, welt)
    achtk?.warnzeichen?.let { aus += SignalHaeufung.eightKSignals(it) }
    SignalHaeufung.buybackSignal(rueckkaufRendite, heute)?.let { aus += it }
    stufen?.let { SignalHaeufung.ratingChangeSignal(it.hoch, it.ab, heute) }?.let { aus += it }
    // 13D: initial filings of major shareholders on the security itself (amendment filings say nothing about the direction)
    val eigeneCik = achtk?.cik?.trimStart('0')
    formen?.halter.orEmpty().filter { it.aktiv && !it.aenderung && (eigeneCik == null || it.emittentCik.isBlank() || it.emittentCik.trimStart('0') == eigeneCik) }
        .forEach { h -> (dayOf(h.gemeldet) ?: dayOf(h.tag))?.let { aus += SignalHaeufung.Signal(SignalHaeufung.Gruppe.GROSSHALTER, 1, it) } }
    gegenlauf.forEach { f ->
        aus += SignalHaeufung.Signal(SignalHaeufung.Gruppe.HAUS_GEGENLAUF, if (f.kauft) -1 else 1, SignalHaeufung.counterMoveDay(f.zeit, f.stichtag))
    }
    if (leerStufe != null) SignalHaeufung.shortInterestSignal(leerStufe, leerFallend, heute)?.let { aus += it }
    return aus
}

// One row with the badge and the list of sources; a tap shows or hides the explanation.
@Composable
internal fun ClusterRow(h: SignalHaeufung.Ergebnis, info: MutableState<Boolean>) {
    val signal = LocalSignal.current
    val farbe = if (h.richtung > 0) signal.up else signal.down
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable { info.value = !info.value }.padding(horizontal = 20.dp, vertical = 8.dp)) {
        WrappingRow(Modifier.fillMaxWidth(), minAbstand = 12.dp) {
            Text(Welle2Texte.t(if (h.stufe == SignalHaeufung.Stufe.STARK) "h.titelStark" else "h.titel"), style = smallHeadingStyle())
            Text(Welle2Texte.t(if (h.richtung > 0) "h.dafuer" else "h.dagegen", h.quellen.toString()), style = smallHeadingStyle(), color = farbe)
        }
        (h.teile + h.gegen).forEach { t ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                DirectionTriangle(t.richtung.toDouble(), Modifier.padding(top = 6.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    Welle2Texte.quelle(t.gruppe.name, t.richtung > 0) + if (t.anzahl > 1 && !t.aktuell) " (${t.anzahl})" else "",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    if (t.aktuell) Welle2Texte.t("h.aktuell") else Fmt.date(t.juengster * 86_400_000L),
                    style = MaterialTheme.typography.bodyMedium, color = grau,
                )
            }
        }
        Text(Welle2Texte.t("h.unter"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 6.dp))
        if (info.value) Text(Welle2Texte.t("h.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
    }
}

// Warning signs at partners: per partner name and link, below it reason and day of the filing; a tap opens the stock.
@Composable
internal fun ContagionRows(
    treffer: List<Ansteckung.Treffer>, geprueft: Int, gesamt: Int, info: MutableState<Boolean>, onOpen: (String) -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            Welle2Texte.t("a.titel"), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().clickable { info.value = !info.value }.heightIn(min = 40.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        )
        treffer.forEachIndexed { i, t ->
            WithDivider(i > 0) {
                Column(Modifier.fillMaxWidth().clickable { onOpen(t.partner.symbol) }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(
                        Welle2Texte.t("a.zeile", t.partner.name, Welle2Texte.t("a.bezug." + t.partner.bezug.name)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    // Each reason once, with the most recent day
                    t.warnungen.groupBy { it.art }.entries.sortedByDescending { e -> e.value.maxOf { it.tag } }.forEach { (art, l) ->
                        Text(
                            Welle2Texte.t("a.grund", S.achtKind(art), Fmt.date(l.maxOf { it.tag } * 86_400_000L)),
                            style = MaterialTheme.typography.bodySmall, color = grau,
                        )
                    }
                }
            }
        }
        if (geprueft < gesamt) Text(
            Welle2Texte.t("a.geprueft", geprueft.toString(), gesamt.toString()), style = MaterialTheme.typography.labelMedium, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (info.value) Text(Welle2Texte.t("a.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}
