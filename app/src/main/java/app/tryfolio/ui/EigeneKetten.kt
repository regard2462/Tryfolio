package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.ImportKern
import app.tryfolio.engine.ImportOptionen
import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte

// Own historical option chains (engine/ImportOptionen.kt) in the options section of the security page: one row with
// the days of the file, a tap opens the sheet with the chain per day and expiry. Without an imported chain nothing is shown.
private const val TAG_MS = 86_400_000L

private fun dateOf(tag: Long) = Fmt.date(tag * TAG_MS + TAG_MS / 2)

@Composable
internal fun OwnChains(symbol: String, kopf: Boolean) {
    val importStand by EigeneImporte.stand.collectAsStateWithLifecycle()
    val a = remember(symbol, importStand) { ImportOptionen.optionArchive(symbol) }
    var offen by rememberSaveable(symbol) { mutableStateOf(false) }
    if (a == null || a.kontrakte.isEmpty()) return
    if (kopf) SectionHeader(app.tryfolio.i18n.S.opTitel)
    val tage = a.tage
    NavRow(ImportTexte.t("opt.titel"), ImportTexte.t("opt.zeile", tage.size.toString(), dateOf(tage.last()), dateOf(tage.first()))) { offen = true }
    if (offen) OwnChainsSheet(a) { offen = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OwnChainsSheet(a: ImportOptionen.Archiv, onDismiss: () -> Unit) {
    var tag by rememberSaveable(a.symbol) { mutableLongStateOf(a.tage.first()) }
    var verfallWahl by rememberSaveable(a.symbol, tag) { mutableLongStateOf(0L) }
    val kette = remember(a, tag) { a.chainOf(tag) }
    val verfaelle = remember(kette) { kette.map { it.verfall }.distinct().sorted() }
    val verfall = if (verfallWahl in verfaelle) verfallWahl else verfaelle.firstOrNull() ?: 0L
    val spot = a.kurse[tag]
    val zeilen = remember(kette, verfall) {
        kette.filter { it.verfall == verfall }.groupBy { it.strike }.toSortedMap().map { (s, l) -> Triple(s, l.firstOrNull { it.call }, l.firstOrNull { !it.call }) }
    }
    val signal = LocalSignal.current
    // A common scrollbar so that the table's header and rows move together
    val hs = rememberScrollState()
    val naechster = remember(zeilen, spot) { if (spot == null) null else zeilen.minByOrNull { Math.abs(it.first - spot) }?.first }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "kopf", contentType = "kopf") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(ImportTexte.t("opt.titel"), style = MaterialTheme.typography.headlineSmall)
                    Text(a.symbol + PUNKT + ImportTexte.t("opt.quelle"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "tage", contentType = "chips") {
                Column {
                    IntermediateHeading(ImportTexte.t("opt.tag"))
                    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        items(a.tage.take(60), key = { "t-$it" }, contentType = { "chip" }) { t -> Chip(dateOf(t), t == tag) { tag = t } }
                    }
                }
            }
            if (verfaelle.isEmpty()) item(key = "leer", contentType = "text") {
                Text(ImportTexte.t("opt.keine"), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                item(key = "kennzahlen", contentType = "kennzahlen") {
                    Column(Modifier.padding(top = 8.dp)) {
                        spot?.let { KeyValueRow(ImportTexte.t("opt.kurs"), Fmt.num(it, 2)) }
                        ImportOptionen.putCall(kette)?.let { KeyValueRow(ImportTexte.t("opt.putCall"), Fmt.num(it, 2)) }
                        spot?.let { s -> ImportOptionen.atTheMoneyIv(kette, s)?.let { KeyValueRow(ImportTexte.t("opt.iv"), Fmt.pct(it * 100.0, 1)) } }
                    }
                }
                item(key = "verfaelle", contentType = "chips") {
                    Column {
                        IntermediateHeading(ImportTexte.t("opt.verfall"))
                        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            items(verfaelle, key = { "v-$it" }, contentType = { "chip" }) { v -> Chip(dateOf(v), v == verfall) { verfallWahl = v } }
                        }
                    }
                }
                item(key = "tabellenkopf", contentType = "tabelle") {
                    Column(Modifier.padding(top = 14.dp).horizontalScroll(hs).padding(horizontal = 20.dp)) {
                        Row {
                            Spalte(ImportTexte.t("opt.calls"), BREIT * 3, true, signal.up)
                            Spalte(ImportTexte.t("opt.strike"), 84.dp, true, MaterialTheme.colorScheme.onSurface)
                            Spalte(ImportTexte.t("opt.puts"), BREIT * 3, true, signal.down)
                        }
                        Row {
                            Spalte(ImportTexte.t("opt.geldBrief"), BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte(ImportTexte.t("opt.offen"), BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte("IV", BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte("", 84.dp, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte(ImportTexte.t("opt.geldBrief"), BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte(ImportTexte.t("opt.offen"), BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                            Spalte("IV", BREIT, false, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(zeilen, key = { "s-${it.first}" }, contentType = { "strike" }) { (s, c, p) ->
                    Row(Modifier.horizontalScroll(hs).padding(horizontal = 20.dp)) {
                        val fett = if (s == naechster) FontWeight.Bold else FontWeight.Normal
                        Spalte(c?.let { gb(it) }.orEmpty(), BREIT, false, signal.up, fett)
                        Spalte(c?.let { Fmt.num(it.offen.toDouble(), 0) }.orEmpty(), BREIT, false, signal.up, fett)
                        Spalte(c?.takeIf { it.iv > 0 }?.let { Fmt.pct(it.iv * 100.0, 1) }.orEmpty(), BREIT, false, signal.up, fett)
                        Spalte(Fmt.num(s, 2), 84.dp, false, MaterialTheme.colorScheme.onSurface, FontWeight.SemiBold)
                        Spalte(p?.let { gb(it) }.orEmpty(), BREIT, false, signal.down, fett)
                        Spalte(p?.let { Fmt.num(it.offen.toDouble(), 0) }.orEmpty(), BREIT, false, signal.down, fett)
                        Spalte(p?.takeIf { it.iv > 0 }?.let { Fmt.pct(it.iv * 100.0, 1) }.orEmpty(), BREIT, false, signal.down, fett)
                    }
                }
            }
            item(key = "ende", contentType = "ende") { Spacer(Modifier.height(40.dp)) }
        }
    }
}

private val BREIT = 104.dp

private fun gb(k: ImportOptionen.Kontrakt): String = when {
    k.bid > 0 && k.ask > 0 -> Fmt.num(k.bid, 2) + " / " + Fmt.num(k.ask, 2)
    k.letzter > 0 -> Fmt.num(k.letzter, 2)
    else -> ""
}

@Composable
private fun Spalte(text: String, breite: Dp, kopf: Boolean, farbe: androidx.compose.ui.graphics.Color, gewicht: FontWeight = FontWeight.Normal) {
    Text(
        text, style = if (kopf) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, color = farbe, fontWeight = gewicht,
        maxLines = 1, softWrap = false, modifier = Modifier.width(breite).padding(vertical = 4.dp),
    )
}
