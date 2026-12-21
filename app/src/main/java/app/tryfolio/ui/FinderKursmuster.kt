package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import app.tryfolio.AppState
import app.tryfolio.KursScanLauf
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.KursScan
import app.tryfolio.engine.KursScan.Muster
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalMouseScroll

// View „Kursmuster“ (Price patterns) in the stock finder (0.78): scan of the largest liquid securities of the chosen market, plus portfolio and
// watchlist, for five patterns on daily closing prices. Per pattern the hits with metric, price and daily change and
// a line on how things went after the pattern in the last year.

// Choice of the view; kept as long as the app runs.
private object KursmusterWahl {
    var muster by mutableStateOf(Muster.HOCH20)
    var minKurs by mutableDoubleStateOf(KursScan.MIN_KURS)
    var minVolumen by mutableDoubleStateOf(KursScan.MIN_VOLUMEN)
}

private fun compactSpacing(t: String) = t.replace(Regex("[.,]0(?=\\D|$)"), "")

private fun priceFilterLabel(v: Double) = if (v <= 0) S.km("kursJeder") else S.km("kursAb", listOf(Fmt.parseEuroAmount(v, 0)))

private fun volumeFilterLabel(v: Double) = if (v <= 0) S.km("volumenJedes") else S.km("volumenAb", listOf(compactSpacing(Fmt.compact(v))))

// Metric of a hit in words.
internal fun pricePatternValue(m: Muster, t: KursScan.Treffer): String = when (m) {
    Muster.HOCH20, Muster.UEBER_SCHNITT20 -> S.km("zahl." + m.name, listOf(Fmt.pct(t.kennzahl, 1)))
    Muster.FLAGGE -> S.km("zahl." + m.name, listOf(Fmt.pct(t.kennzahl, 0), Fmt.pct(t.zusatz ?: 0.0, 1)))
    Muster.RSI_UEBERVERKAUFT, Muster.RSI_UMKEHR -> S.km("zahl." + m.name, listOf(Fmt.num(t.kennzahl, 0)))
}

@Composable
internal fun FinderPricePatternView(state: AppState, universum: String, daten: List<Aktienfinder.Daten>, onOpen: (String) -> Unit) {
    val w = KursmusterWahl
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val lauf by KursScanLauf.zustand.collectAsState()
    LaunchedEffect(universum) { KursScanLauf.readFrom(state, universum) }
    val meins = lauf.universum == universum
    val stand = if (meins) lauf.stand else null
    // The filter of the shown result is in the pills
    LaunchedEffect(stand?.zeit) { stand?.let { w.minKurs = it.minKurs; w.minVolumen = it.minVolumen } }
    var zeigen by remember(universum, w.muster) { mutableIntStateOf(20) }

    Row(
        Modifier.horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MenuPill(priceFilterLabel(w.minKurs), w.minKurs > 0, KursScan.KURS_STUFEN.map { priceFilterLabel(it) }, KursScan.KURS_STUFEN.indexOf(w.minKurs)) {
            w.minKurs = KursScan.KURS_STUFEN[it]
        }
        MenuPill(volumeFilterLabel(w.minVolumen), w.minVolumen > 0, KursScan.VOLUMEN_STUFEN.map { volumeFilterLabel(it) }, KursScan.VOLUMEN_STUFEN.indexOf(w.minVolumen)) {
            w.minVolumen = KursScan.VOLUMEN_STUFEN[it]
        }
    }

    if (lauf.laeuft) {
        val anteil = if (lauf.gesamt > 0) lauf.fertig.toFloat() / lauf.gesamt else 0f
        LinearProgressIndicator(progress = { anteil }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
        Text(
            S.km("laedt", listOf(Fmt.num(lauf.fertig.toDouble(), 0), Fmt.num(lauf.gesamt.toDouble(), 0))),
            style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    } else {
        if (meins && lauf.ohneAntwort) EmptyHint(S.km("ohneAntwort"))
        Spacer(Modifier.height(8.dp))
        ActionLineWide(S.km(if (stand == null) "suchen" else "neu")) { KursScanLauf.startUp(state, universum, daten, w.minKurs, w.minVolumen) }
    }

    if (stand != null) {
        val jeMuster = remember(stand) { Muster.entries.associateWith { m -> KursScan.sortiert(m, stand.forItem(m)) } }
        val werte = remember(stand) { stand.treffer.map { it.symbol }.distinct().size }
        Text(
            S.km("kern", listOf(Fmt.num(werte.toDouble(), 0), Fmt.num(stand.geprueft.toDouble(), 0))),
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp),
        )
        DotSeparatedText(
            listOfNotNull(S.afAsOf(Fmt.relative(stand.zeit)), stand.ohneKurse.takeIf { it > 0 }?.let { S.km("ohneKurse", listOf(it.toString())) }).joinToString("  "),
            style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp),
        )
        Row(
            Modifier.horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Muster.entries.forEach { m ->
                Chip(S.km("muster." + m.name) + " " + Fmt.num(jeMuster.getValue(m).size.toDouble(), 0), active = w.muster == m) { w.muster = m }
            }
        }
        val m = w.muster
        Text(S.km("regel." + m.name), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
        stand.patternRecordFor(m)?.let { b ->
            // Return after the pattern versus all securities as two bars, scale the larger amount
            val signal = LocalSignal.current
            val hoechste = maxOf(abs(b.mittel), abs(b.markt)).takeIf { it > 0 } ?: 1.0
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
                Text(S.km("rueck.titel", listOf(Fmt.num(b.faelle.toDouble(), 0))), style = MaterialTheme.typography.bodySmall, color = grau)
                SituationBarRow(S.km("rueck.muster"), Fmt.signedPct(b.mittel, 1), abs(b.mittel) / hoechste, signal.forChange(b.mittel), null)
                SituationBarRow(S.km("rueck.alle"), Fmt.signedPct(b.markt, 1), abs(b.markt) / hoechste, Kategorie.blau, null)
            }
        }
        val liste = jeMuster.getValue(m)
        if (liste.isEmpty()) EmptyHint(S.km("keine"))
        liste.take(zeigen).forEachIndexed { i, t -> if (i > 0) SeparatorLine(); PatternRow(t, m, onOpen) }
        if (liste.size > zeigen) ActionLineWide(S.km("mehr", listOf(minOf(20, liste.size - zeigen).toString()))) { zeigen += 20 }
        else if (zeigen > 20) ActionLineWide(S.km("weniger")) { zeigen = 20 }
    }
    NoteInfo(S.km("erklaerung", listOf(KursScan.HOECHSTENS.toString())), kurz = infoNoteText("hist"), modifier = Modifier.padding(top = 8.dp))
}

// A hit: name and metric of the pattern, on the right price and daily change. A tap opens the security page.
@Composable
private fun PatternRow(t: KursScan.Treffer, m: Muster, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(t.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.name, style = MaterialTheme.typography.titleSmall)
            Text(pricePatternValue(m, t), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            t.kurs?.let { Text(Fmt.priceEuro(it), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false) }
            t.tag?.let { ChangeValue(it, Fmt.pct(abs(it), 2), style = MaterialTheme.typography.bodySmall) }
        }
    }
}
