package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.EtfProdukteLauf
import app.tryfolio.data.Lang
import app.tryfolio.engine.EtfProdukte
import app.tryfolio.i18n.EtfProdukteTexte
import app.tryfolio.i18n.I18n

// Universe "ETF-Produkte" (ETF products) in the stock finder: the ETFs themselves, filtered by expense ratio, fund volume, leverage, provider and distribution,
// with search by name, ticker and index. EtfProdukteLauf collects the data in the background (engine/EtfProdukte.kt computes).

internal fun etfProductText(key: String, vararg w: String): String = EtfProdukteTexte.t(key, *w)

// Selection stays until the program ends
internal object EtfProdukteWahl {
    var kosten by mutableStateOf<Double?>(null)
    var volumen by mutableStateOf<Double?>(null)
    var hebel by mutableStateOf(EtfProdukte.HebelWahl.ALLE)
    var anbieter by mutableStateOf("")
    var aus by mutableStateOf(EtfProdukte.AusWahl.ALLE)
    var sortierung by mutableStateOf(EtfProdukte.Sortierung.KOSTEN)
    var suche by mutableStateOf("")
    var zeigen by mutableIntStateOf(30)
}

// Volume in millions as text: 1,400,000 million are 1.4 trillion, 783,000 million are 783 billion.
internal fun etfVolumeText(mio: Double): String = when {
    mio >= 1_000_000.0 -> etfProductText("bio", Fmt.num(mio / 1_000_000.0, 1))
    mio >= 1_000.0 -> etfProductText("mrd", Fmt.num(mio / 1_000.0, if (mio >= 10_000.0) 0 else 1))
    else -> etfProductText("mio", Fmt.num(mio, 0))
}

@Composable
internal fun EtfProductSearch(state: AppState, onOpen: (String) -> Unit) {
    val w = EtfProdukteWahl
    val s by EtfProdukteLauf.zustand.collectAsState()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var info by rememberSheetOpen("EtfProdukteUi:info#1")
    LaunchedEffect(Unit) { EtfProdukteLauf.startUp(state) }

    val anbieter = remember(s.produkte) { EtfProdukte.providerList(s.produkte, 8) }
    val filter = EtfProdukte.Filter(
        w.kosten, w.volumen, w.hebel, if (w.anbieter.isEmpty()) emptySet() else setOf(w.anbieter), w.aus, w.suche,
    )
    val treffer = remember(s.produkte, w.kosten, w.volumen, w.hebel, w.anbieter, w.aus, w.suche, w.sortierung) {
        EtfProdukte.filterItems(s.produkte, filter, w.sortierung)
    }
    val mitKosten = remember(s.produkte) { s.produkte.count { it.kosten != null } }

    // Header: number of matches, how many data points are already there, loading status
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        if (s.produkte.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        } else {
            Text(etfProductText("kopf", Fmt.num(treffer.size.toDouble(), 0), Fmt.num(s.produkte.size.toDouble(), 0)), style = MaterialTheme.typography.bodySmall)
            Text(etfProductText("kosten.bekannt", Fmt.num(mitKosten.toDouble(), 0)), style = MaterialTheme.typography.labelSmall, color = grau)
        }
        if (s.laeuft && s.gesamt > 0) {
            LinearProgressIndicator(progress = { s.geladen.toFloat() / s.gesamt }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(etfProductText("laedt", Fmt.num(s.geladen.toDouble(), 0), Fmt.num(s.gesamt.toDouble(), 0)), style = MaterialTheme.typography.labelSmall, color = grau)
        }
        if (s.gesperrt) Text(etfProductText("gesperrt"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        else if (s.yahooAus) Text(etfProductText("aus"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
    }

    OutlinedTextField(
        value = w.suche, onValueChange = { w.suche = it; w.zeigen = 30 }, singleLine = true,
        placeholder = { Text(etfProductText("suche"), style = MaterialTheme.typography.bodyMedium) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp),
    )

    val alle = etfProductText("alle")
    ToolChoice(etfProductText("kosten"), listOf(alle to null) + listOf(0.10, 0.20, 0.50, 1.0).map { etfProductText("kosten.bis", Fmt.pct(it, 2)) to it }, w.kosten) { w.kosten = it; w.zeigen = 30 }
    ToolChoice(etfProductText("volumen"), listOf(alle to null) + listOf(100.0, 1_000.0, 10_000.0, 100_000.0).map { etfProductText("volumen.ab", etfVolumeText(it)) to it }, w.volumen) { w.volumen = it; w.zeigen = 30 }
    ToolChoice(
        etfProductText("hebel"),
        listOf(
            alle to EtfProdukte.HebelWahl.ALLE, etfProductText("hebel.ohne") to EtfProdukte.HebelWahl.OHNE,
            etfProductText("hebel.gehebelt") to EtfProdukte.HebelWahl.GEHEBELT, etfProductText("hebel.invers") to EtfProdukte.HebelWahl.INVERS,
        ),
        w.hebel,
    ) { w.hebel = it; w.zeigen = 30 }
    ToolChoice(etfProductText("anbieter"), listOf(alle to "") + anbieter.map { it.second to it.first }, w.anbieter) { w.anbieter = it; w.zeigen = 30 }
    ToolChoice(
        etfProductText("ausschuettung"),
        listOf(alle to EtfProdukte.AusWahl.ALLE, etfProductText("aus.ausschuettend") to EtfProdukte.AusWahl.AUSSCHUETTEND, etfProductText("aus.thesaurierend") to EtfProdukte.AusWahl.THESAURIEREND),
        w.aus,
    ) { w.aus = it; w.zeigen = 30 }
    ToolChoice(
        etfProductText("sortierung"),
        listOf(
            etfProductText("sort.kosten") to EtfProdukte.Sortierung.KOSTEN, etfProductText("sort.volumen") to EtfProdukte.Sortierung.VOLUMEN, etfProductText("sort.name") to EtfProdukte.Sortierung.NAME,
        ),
        w.sortierung,
    ) { w.sortierung = it }

    if (treffer.isEmpty() && s.produkte.isNotEmpty()) Text(etfProductText("leer"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(20.dp))
    val de = I18n.lang == Lang.DE
    treffer.take(w.zeigen).forEachIndexed { i, p ->
        if (i > 0) SeparatorLine(Modifier.padding(horizontal = 20.dp))
        Row(Modifier.fillMaxWidth().clickable { onOpen(p.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                NameText(p.name, style = MaterialTheme.typography.bodyMedium)
                val zeile = listOfNotNull(
                    p.symbol, p.anbieter.takeIf { it.isNotBlank() },
                    EtfProdukte.kindText(p.art, p.faktor, de).takeIf { p.art != EtfProdukte.Art.NORMAL }, p.index?.let { etfProductText("index", it) },
                ).joinToString("  ")
                Text(zeile, style = MaterialTheme.typography.labelSmall, color = grau)
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(p.kosten?.let { Fmt.pct(it, 2) } ?: "–", style = MaterialTheme.typography.bodyMedium, softWrap = false)
                Text(p.volumenMio?.let { if (p.volumenGanz) etfProductText("vol.ganz", etfVolumeText(it)) else etfVolumeText(it) } ?: "–", style = MaterialTheme.typography.labelSmall, color = grau, softWrap = false)
            }
        }
    }
    val rest = treffer.size - w.zeigen
    if (rest > 0) Text(
        etfProductText("mehr", Fmt.num(minOf(rest, 30).toDouble(), 0)), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clickable { w.zeigen += 30 }.padding(horizontal = 20.dp, vertical = 14.dp),
    )
    if (!s.laeuft && !s.gesperrt && !s.yahooAus && s.produkte.isNotEmpty() && mitKosten < s.produkte.size) Text(
        etfProductText("weiter"), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clickable { EtfProdukteLauf.startUp(state) }.padding(horizontal = 20.dp, vertical = 14.dp),
    )
    Text(
        etfProductText("quelle", s.secStand) + (s.zusatzQuelle?.let { " " + etfProductText("zusatz", it.first) } ?: ""),
        style = MaterialTheme.typography.labelSmall, color = grau,
        modifier = Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 12.dp),
    )
    s.zusatzQuelle?.let { q -> SourcesAppendix(listOf(QuelleLink(q.first, q.second))) }
    if (info) MarketInfoSheet(etfProductText("info.titel"), etfProductText("info")) { info = false }
}
