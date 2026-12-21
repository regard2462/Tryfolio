package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Alter
import app.tryfolio.engine.EtfRueckwaerts
import app.tryfolio.i18n.S
import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EtfRueckwaertsAbruf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Which ETFs hold the stock: one line per ETF with the stock's weight and bar, the largest weight first, collapsed
// from the fifth line („Alle n“, All n), a tap opens the ETF. Without matches the card is omitted. The lines come as
// items of the page (etfRueckwaertsAbschnitt).
@Composable
internal fun EtfRueckwaertsKarte(state: app.tryfolio.AppState, symbol: String, merker: SeitenMerker? = null, onOpenEtf: (String) -> Unit) {
    var daten by gemerkt<EtfRueckwaerts.Daten?>(merker, "etfrw/daten") { null }
    // Read again when an import is added or deleted and when the app has loaded further ETFs
    val importStand by app.tryfolio.market.EigeneImporte.stand.collectAsState()
    val geladen by EtfRueckwaertsAbruf.version.collectAsState()
    val lauf by EtfRueckwaertsAbruf.zustand.collectAsState()
    // The app fetches the positions itself (only with Yahoo Finance enabled), in the background and at most once a week
    LaunchedEffect(Unit) { EtfRueckwaertsAbruf.anstossen(state.market) }
    LaunchedEffect(importStand, geladen) {
        daten = withContext(Dispatchers.Default) { EtfRueckwaerts.aktuell() }
    }
    var mehr by gemerkt(merker, "etfrw/mehr/$symbol") { false }
    val d = daten
    val treffer = remember(d, symbol) { d?.let { EtfRueckwaerts.finden(it, symbol) }.orEmpty() }
    val modell = remember(d, treffer, mehr, lauf) {
        when {
            d != null && treffer.isNotEmpty() -> etfRueckwaertsModell(d, treffer, mehr, { mehr = !mehr }, onOpenEtf)
            // Until the positions are loaded: short loading state instead of an empty card
            lauf.laeuft -> ladeModell(lauf)
            else -> null
        }
    }
    ModellAusgabe(merker, "etfrw", modell)
}

private fun ladeModell(z: EtfRueckwaertsAbruf.Zustand): ListenModell = ListenModell(
    titel = ImportTexte.t("etf.titelLaedt"),
    gross = true,
    kern = null,
    zeilen = listOf(ZeilenDaten("laedt") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                ImportTexte.t("etf.laedt", z.fertig.toString(), z.gesamt.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.material3.LinearProgressIndicator(
                progress = { if (z.gesamt > 0) (z.fertig.toFloat() / z.gesamt).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }),
    immerOffen = true,
)

internal fun LazyListScope.etfRueckwaertsAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "etfrw")
}

private const val SICHTBAR = 4

private fun etfRueckwaertsModell(d: EtfRueckwaerts.Daten, treffer: List<EtfRueckwaerts.Treffer>, mehr: Boolean, umschalten: () -> Unit, onOpenEtf: (String) -> Unit): ListenModell {
    val spitze = treffer.first().gewicht
    val zeilen = ArrayList<ZeilenDaten>()
    treffer.take(if (mehr) treffer.size else SICHTBAR).forEachIndexed { i, t ->
        zeilen.add(ZeilenDaten("e-${t.etf}") { MitTrenner(i > 0) { EtfRueckwaertsZeile(t, spitze) { if (app.tryfolio.market.Symbols.find(t.etf) != null) onOpenEtf(t.etf) } } })
    }
    if (treffer.size > SICHTBAR) zeilen.add(ZeilenDaten("mehr") { ListenPfeil(mehr, label = if (mehr) S.less else "${S.all} ${treffer.size}", onClick = umschalten) })
    // Only if the source delivers the largest positions per ETF is that shown as a label
    val etikett = if (d.tiefe > 0) S.erEtikett(d.tiefe, Alter.tag(d.stand)?.let { Fmt.date(it * 86_400_000L) }.orEmpty()) else null
    return ListenModell(
        titel = S.erTitel(treffer.size),
        gross = true,
        kern = null,
        zeilen = zeilen,
        immerOffen = true,
        nachspann = etikett?.let { e ->
            {
                Text(
                    e, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 14.dp),
                )
            }
        },
    )
}

// Name of the ETF on the left (may run into the second line), bar and weight in fixed columns on the right
@Composable
private fun EtfRueckwaertsZeile(t: EtfRueckwaerts.Treffer, spitze: Double, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(t.name, style = MaterialTheme.typography.bodyMedium)
            if (t.eigen) Text(app.tryfolio.i18n.ImportTexte.t("etf.eigen"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.width(64.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(
                Modifier.fillMaxWidth(app.tryfolio.engine.Blattaufbau.balkenAnteil(t.gewicht).coerceAtLeast(0.03f)).fillMaxHeight()
                    .background(AnteilsFarben.folge(0)),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            Fmt.pct(t.gewicht, 1), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false,
            textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 52.dp),
        )
    }
}
