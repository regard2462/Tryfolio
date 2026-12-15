package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.FinderEtfLauf
import app.tryfolio.data.AssetType
import app.tryfolio.engine.FinderEtf
import app.tryfolio.i18n.EtfAnbieterTexte
import app.tryfolio.i18n.FinderEtfTexte
import app.tryfolio.i18n.Runde4Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Grundmenge des Aktienfinders: der Katalog (Markt als Reiter) oder die Bestaende eines ETFs. Mit einem ETF steht ein Chip
// "ETF: Name" statt der Marktreiter; Antippen des Namens waehlt einen anderen ETF, das X fuehrt zum Katalog zurueck.
@Composable
internal fun FinderGrundmenge(
    state: AppState, etf: FinderEtf.Etf?, onWahl: (String, String) -> Unit, onEntfernen: () -> Unit,
    produkte: Boolean = false, onProdukte: (Boolean) -> Unit = {},
) {
    var blatt by rememberBlattOffen("FinderEtfUi:blatt#1")
    Text(FinderEtfTexte.t("grund"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp))
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (etf == null) {
            Chip(FinderEtfTexte.t("katalog"), active = !produkte) { onProdukte(false) }
            Chip(FinderEtfTexte.t("etf"), active = false) { onProdukte(false); blatt = true }
            Chip(app.tryfolio.i18n.EtfProdukteTexte.t("chip"), active = produkte) { onProdukte(true) }
        } else {
            Chip(FinderEtfTexte.t("katalog"), active = false) { onProdukte(false); onEntfernen() }
            val schrift = auswahlChipSchrift(true)
            Row(
                Modifier.weight(1f, fill = false).auswahlChip(true, horizontal = 16.dp) { blatt = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(FinderEtfTexte.t("chip", etf.name), style = MaterialTheme.typography.labelLarge, color = schrift, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Filled.Close, FinderEtfTexte.t("entfernen"), tint = schrift,
                    modifier = Modifier.size(20.dp).clickable(onClick = onEntfernen),
                )
            }
            Chip(app.tryfolio.i18n.EtfProdukteTexte.t("chip"), active = false) { onProdukte(true) }
        }
    }
    if (blatt) FinderEtfWahlBlatt(state, onDismiss = { blatt = false }) { s, n -> blatt = false; onWahl(s, n) }
}

// Auswahl des ETFs: ETFs aus Depot und Watchlist, Suche im Katalog und bei Yahoo, ein eingetipptes Kuerzel direkt.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FinderEtfWahlBlatt(state: AppState, onDismiss: () -> Unit, onWahl: (String, String) -> Unit) {
    var suche by remember { mutableStateOf("") }
    var katalog by remember { mutableStateOf<List<Catalog.Etf>>(emptyList()) }
    var gefunden by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) { katalog = withContext(Dispatchers.IO) { runCatching { Catalog.get().etfs }.getOrDefault(emptyList()) } }
    LaunchedEffect(suche) {
        gefunden = emptyList()
        val q = suche.trim()
        if (q.length < 2) return@LaunchedEffect
        delay(450)
        gefunden = ohneAbbruch { state.market.search(q) }.getOrNull().orEmpty()
            .filter { it.type.equals("ETF", ignoreCase = true) }.map { it.symbol to it.name }.take(10)
    }
    val depot = remember {
        state.account.value.positions.filter { !it.isDerivative && (it.artOderNull == AssetType.ETF || Symbols.find(it.symbol)?.type == AssetType.ETF) }
            .map { it.symbol to it.name }.distinctBy { it.first }
    }
    val watch = remember {
        state.account.value.watchlist.filter { Symbols.find(it)?.type == AssetType.ETF }.map { it to (Symbols.find(it)?.name ?: it) }
            .filter { w -> depot.none { it.first == w.first } }
    }
    val q = suche.trim().lowercase()
    val treffer = remember(katalog, gefunden, q, depot, watch) {
        val bekannt = (depot + watch).map { it.first }.toSet()
        val imKatalog = if (q.isEmpty()) katalog.take(12).map { it.s to it.n } else katalog.filter {
            it.s.lowercase().contains(q) || it.n.lowercase().contains(q) || it.isin.lowercase().contains(q)
        }.take(12).map { it.s to it.n }
        (imKatalog + gefunden).distinctBy { it.first }.filter { q.isNotEmpty() || it.first !in bekannt }
    }
    val direkt = remember(suche, treffer) {
        val roh = suche.trim().uppercase()
        val gueltig = roh.length in 1..12 && roh.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        roh.takeIf { gueltig && treffer.none { t -> t.first.equals(roh, ignoreCase = true) } }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(FinderEtfTexte.t("blatt.titel"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp))
            OutlinedTextField(
                value = suche, onValueChange = { suche = it }, singleLine = true,
                placeholder = { Text(FinderEtfTexte.t("blatt.suche"), style = MaterialTheme.typography.bodyMedium) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            )
            @Composable
            fun abschnitt(titel: String, liste: List<Pair<String, String>>) {
                if (liste.isEmpty()) return
                Text(titel, style = MaterialTheme.typography.labelLarge, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 4.dp))
                liste.forEachIndexed { i, (s, n) ->
                    if (i > 0) Trennlinie(Modifier.padding(horizontal = 20.dp))
                    Column(Modifier.fillMaxWidth().clickable { onWahl(s, n) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        NamenText(n, style = MaterialTheme.typography.bodyMedium)
                        Text(s, style = MaterialTheme.typography.labelSmall, color = grau)
                    }
                }
            }
            if (q.isEmpty()) {
                abschnitt(FinderEtfTexte.t("blatt.depot"), depot)
                abschnitt(FinderEtfTexte.t("blatt.watch"), watch)
                abschnitt(FinderEtfTexte.t("blatt.katalog"), treffer)
            } else {
                abschnitt(FinderEtfTexte.t("blatt.treffer"), treffer)
                if (direkt != null) {
                    Text(
                        FinderEtfTexte.t("blatt.direkt", direkt), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().clickable { onWahl(direkt, Symbols.find(direkt)?.name ?: direkt) }.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                } else if (treffer.isEmpty()) {
                    Text(FinderEtfTexte.t("blatt.leer"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
                }
            }
        }
    }
}

private fun etfAnteilProzent(x: Double): String = Fmt.pct(x, if (x < 1.0) 2 else 1)

private fun standTag(iso: String): String = runCatching {
    Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
}.getOrDefault(iso)

// Anteil eines Titels am ETF fuer die Trefferzeile des Finders.
internal fun finderEtfAnteilText(anteil: Double): String = FinderEtfTexte.t("anteil", etfAnteilProzent(anteil))

// Ladestand der Bestandsliste: Fortschritt der Zuordnung oder der Hinweis, dass es keine Liste gibt. true, solange etwas geladen wird.
@Composable
internal fun FinderEtfLadeStand(stand: FinderEtfLauf.Stand?, onNeu: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    when (stand?.phase) {
        FinderEtfLauf.Phase.KEINER -> EmptyHint(FinderEtfTexte.t("keiner"), app.tryfolio.i18n.S.erneutVersuchen to onNeu)
        FinderEtfLauf.Phase.BESTAND, FinderEtfLauf.Phase.ZUORDNEN, null -> {
            val fertig = stand != null && stand.zuordnen > 0
            if (fertig) LinearProgressIndicator(progress = { stand!!.zugeordnet.toFloat() / stand.zuordnen }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            Text(
                if (fertig) FinderEtfTexte.t("laedt.zuordnen", stand!!.zugeordnet.toString(), stand.zuordnen.toString()) else FinderEtfTexte.t("laedt.bestand"),
                style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        FinderEtfLauf.Phase.FERTIG -> {}
    }
}

// Kopf der Liste: wie viele Aktien bewertbar sind, Quelle und Stand der Bestandsliste.
@Composable
internal fun FinderEtfKopf(stand: FinderEtfLauf.Stand, onWeitere: () -> Unit = {}) {
    val a = stand.abbildung ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val tag = stand.stand?.let { standTag(it) }
    val anbieter = stand.herkunft?.anbieter
    val zwilling = stand.herkunft?.zwilling
    val quelle = when {
        tag != null && anbieter != null -> EtfAnbieterTexte.t("hm.standAnbieter", anbieter.anzeige, tag)
        tag != null && zwilling != null ->
            EtfAnbieterTexte.t("hm.standNaeherung", zwilling.ticker, tag, EtfAnbieterTexte.t(if (zwilling.gleicherIndex) "hm.indexGleich" else "hm.indexAehnlich"))
        tag != null -> Runde4Texte.t("hm.standNport", tag)
        stand.nurZehn -> FinderEtfTexte.t("kopf.zehn")
        else -> null
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        Text(
            if (a.fehlend.isEmpty()) FinderEtfTexte.t("kopf.alle", a.aktien.size.toString())
            else FinderEtfTexte.t("kopf", a.aktien.size.toString(), a.gesamt.toString(), a.fehlend.size.toString(), etfAnteilProzent(a.fehlAnteil)),
            style = MaterialTheme.typography.bodySmall,
        )
        if (quelle != null) Text(quelle, style = MaterialTheme.typography.labelSmall, color = grau)
        Text(FinderEtfTexte.t("kopf.punkte"), style = MaterialTheme.typography.labelSmall, color = grau)
        // Die Zuordnung endet nach einer gedrosselten Portion; der Rest wartet auf diesen Tipp
        if (stand.weitere > 0) Text(
            FinderEtfTexte.t("weitere", stand.weitere.toString()), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().clickable(onClick = onWeitere).padding(vertical = 10.dp),
        )
    }
}

// Titel ohne Kuerzel mit Kennzahlen: stehen nicht in der Liste, aber mit Anteil am Ende (nichts wird stillschweigend weggelassen).
@Composable
internal fun FinderEtfFehlt(a: FinderEtf.Abbildung) {
    if (a.fehlend.isEmpty()) return
    var offen by rememberSaveable { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(FinderEtfTexte.t("fehlt.titel", a.fehlend.size.toString(), etfAnteilProzent(a.fehlAnteil)), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        AufklappPfeil(offen)
    }
    if (!offen) return
    Text(FinderEtfTexte.t("fehlt.grund"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    val gezeigt = a.fehlend.take(MAX_FEHLT)
    gezeigt.forEach { f ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
            NamenText(f.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(12.dp))
            Text(etfAnteilProzent(f.anteil), style = MaterialTheme.typography.bodyMedium, color = grau, maxLines = 1, softWrap = false)
        }
    }
    val rest = a.fehlend.drop(MAX_FEHLT)
    if (rest.isNotEmpty()) Text(
        FinderEtfTexte.t("fehlt.rest", rest.size.toString(), etfAnteilProzent(rest.sumOf { it.anteil })), style = MaterialTheme.typography.labelSmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
    Spacer(Modifier.height(4.dp))
}

private const val MAX_FEHLT = 40
